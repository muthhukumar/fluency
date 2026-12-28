package com.muthukumar.fluency.data

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.time.Clock
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** Where automatic backups are kept. It only knows the files Fluency put there itself. */
internal interface BackupFolder {
    /** What the learner calls this place. */
    val name: String
    fun files(): List<String>
    /** Writes a whole new file, or leaves nothing behind and throws. */
    fun write(file: String, content: ByteArray)
    fun delete(file: String)
}

/** What the last automatic backups did, for the learner to see. */
data class BackupState(
    /** Something may have been learned that no backup holds yet. */
    val pending: Boolean = true,
    /** A backup is being written right now. */
    val writing: Boolean = false,
    /** The last backup that worked: when (epoch millis) and what is in it. */
    val savedAt: Long = 0,
    val saved: String = "",
    /** Why the newest try failed; null when it worked. */
    val error: String? = null,
)

/**
 * Backups that make themselves. Each one is a new file, read back before an older one goes, so there is always a whole
 * one. The last [DAYS] days with practice are kept, one file a day, and the last [COPIES] copies from before a reset or
 * a loaded backup. Everything here runs on the repository's writer thread.
 */
internal class AutoBackup(context: Context, private val folder: BackupFolder?, private val clock: Clock) {
    /** Not in the preferences: Android carries those to a new phone, where these files are not. */
    private val memory = File(context.noBackupFilesDir, "auto_backup.json")
    private val _state = MutableStateFlow(recall())
    val state: StateFlow<BackupState> = _state.asStateFlow()

    /** The name of the folder, or null when this Android can't keep files that outlive the app without asking. */
    val place: String? get() = folder?.name

    /** Progress changed. Remembered on disk, so that a backup the phone cut short is made at the next start. */
    fun changed() {
        if (!_state.value.pending) update { it.copy(pending = true) }
    }

    /** Backs up what [make] gives. Without any progress there is nothing to keep, and an older backup is worth more. */
    fun run(make: () -> Pair<Backup, String>) {
        val folder = folder ?: return
        _state.value = _state.value.copy(writing = true)
        try {
            val (backup, json) = make()
            if (!backup.isEmpty) {
                val name = write(folder, json, "")
                tidy(folder, newest = name)
                update { BackupState(pending = false, savedAt = clock.millis(), saved = backup.summary.toString()) }
            } else update { it.copy(pending = false, writing = false, error = null) }
        } catch (e: Exception) {
            update { it.copy(pending = true, writing = false, error = reason(e)) }
        }
    }

    /** Keeps a copy of what is about to be replaced. Throws when it can't, so that nothing is replaced without one. */
    fun copyBefore(what: String, make: () -> Pair<Backup, String>) {
        val folder = folder ?: return
        val (backup, json) = make()
        if (backup.isEmpty) return
        try {
            write(folder, json, "-before-$what")
        } catch (e: Exception) {
            throw IOException("The copy to ${folder.name} couldn't be made first. ${reason(e)}", e)
        }
        runCatching { tidy(folder, newest = null) }
    }

    private fun write(folder: BackupFolder, json: String, suffix: String): String {
        val name = "fluency-${LocalDateTime.now(clock).format(STAMP)}$suffix.json"
        folder.write(name, json.toByteArray())
        return name
    }

    /** Lets go of what is too old, and of the earlier files of [newest]'s day. */
    private fun tidy(folder: BackupFolder, newest: String?) {
        val (copies, days) = folder.files().filter { NAME.matches(it) }.sortedDescending().partition { "-before-" in it }
        val sameDay = days.filter { newest != null && it != newest && it.day == newest.day }
        val kept = (days - sameDay.toSet()).map { it.day }.distinct().take(DAYS).toSet()
        for (old in sameDay + days.filter { it.day !in kept } + copies.drop(COPIES)) runCatching { folder.delete(old) }
    }

    private val String.day get() = substring("fluency-".length, "fluency-yyyy-MM-dd".length)

    private fun reason(e: Exception): String {
        val all = generateSequence<Throwable>(e) { it.cause }.mapNotNull { it.message }.joinToString(" ")
        return if ("ENOSPC" in all || "No space left" in all) "The phone's storage is full." else e.message ?: "The file couldn't be written."
    }

    private fun update(change: (BackupState) -> BackupState) {
        val s = change(_state.value)
        _state.value = s
        val json = JSONObject().put("pending", s.pending).put("savedAt", s.savedAt).put("saved", s.saved).put("error", s.error)
        runCatching { memory.writeText(json.toString()) } // on a full phone the state on screen still says what happened
    }

    private fun recall(): BackupState = runCatching {
        val o = JSONObject(memory.readText())
        BackupState(o.getBoolean("pending"), savedAt = o.getLong("savedAt"), saved = o.getString("saved"), error = o.optString("error").ifEmpty { null })
    }.getOrDefault(BackupState())

    companion object {
        const val DAYS = 7
        const val COPIES = 3
        private val STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmmss", java.util.Locale.ROOT)
        private val NAME = Regex("""fluency-\d{4}-\d{2}-\d{2}-\d{6}(-before-[a-z]+)?\.json""")
    }
}

/** Files in Download that outlive the app need no permission since Android 10; before it there is no such place. */
internal fun downloadFolder(context: Context): BackupFolder? =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) DownloadFolder(context) else null

/** Download/Fluency. It needs no permission, and what is in it stays when Fluency is uninstalled. */
@RequiresApi(Build.VERSION_CODES.Q)
internal class DownloadFolder(context: Context) : BackupFolder {
    private val resolver = context.contentResolver
    private val files = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
    private val path = "${Environment.DIRECTORY_DOWNLOADS}/Fluency/"
    override val name = path.trimEnd('/')

    override fun files(): List<String> = resolver.query(
        files, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), "${MediaStore.MediaColumns.RELATIVE_PATH} = ?", arrayOf(path), null,
    )?.use { it.all { getString(0) } }.orEmpty()

    override fun write(file: String, content: ByteArray) {
        // Hidden from other apps until it is whole.
        val uri = resolver.insert(
            files,
            ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, file)
                put(MediaStore.MediaColumns.MIME_TYPE, "application/json")
                put(MediaStore.MediaColumns.RELATIVE_PATH, path)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            },
        ) ?: throw IOException("Android didn't let Fluency make a file in $name.")
        try {
            (resolver.openOutputStream(uri, "w") ?: throw IOException("The new file in $name couldn't be opened.")).use { it.write(content) }
            val back = resolver.openInputStream(uri)?.use { it.readBytes() }
            if (!content.contentEquals(back)) throw IOException("The new file in $name didn't read back right.")
            val shown = resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            if (shown != 1) throw IOException("The new file in $name couldn't be finished.")
        } catch (e: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            throw e
        }
    }

    override fun delete(file: String) {
        resolver.delete(files, "${MediaStore.MediaColumns.RELATIVE_PATH} = ? AND ${MediaStore.MediaColumns.DISPLAY_NAME} = ?", arrayOf(path, file))
    }
}
