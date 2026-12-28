package com.muthukumar.fluency.augur

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import com.muthukumar.fluency.data.Accent
import com.muthukumar.fluency.data.ContentDb
import com.muthukumar.fluency.data.EnglishRepository
import com.muthukumar.fluency.data.EnglishSettings
import com.muthukumar.fluency.data.Progress
import com.muthukumar.fluency.domain.Card
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDate
import java.time.ZoneId

/**
 * The door Augur uses: one content provider behind [PERMISSION], with everything going through [call].
 * The choosing and answer rules live in [AugurAnswers]; this only waits for the repository and makes Bundles.
 */
class AugurDoor : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        // Android checks the provider permission for the usual four verbs, but not for call().
        if (context?.checkCallingPermission(PERMISSION) != PackageManager.PERMISSION_GRANTED) return notReady()
        return try {
            when (method) {
                "word" -> wordBundle()
                "knew" -> answerBundle(arg, knew = true)
                "again" -> answerBundle(arg, knew = false)
                else -> null
            }
        } catch (e: Exception) {
            notReady()
        }
    }

    private fun wordBundle(): Bundle {
        val snap = snapshot() ?: return notReady()
        val prefs = doorPrefs(snap.app)
        val answers = AugurAnswers()
        val today = LocalDate.now().toEpochDay()
        val (picked, count) = synchronized(lock) {
            val savedId = prefs.getInt(KEY_SHOWN_ID, -1).takeIf { it >= 0 }
            val savedLevel = prefs.getInt(KEY_SHOWN_LEVEL, -1).takeIf { it >= 0 }
            val chosen = answers.choose(
                cards = snap.progress.cards,
                today = today,
                level = snap.progress.level,
                accent = snap.settings.accent,
                shownId = savedId,
                shownLevel = savedLevel,
                wordById = { snap.content.word(it) },
                nextNew = { snap.content.newWord(snap.progress.level, snap.progress.cards.keys + snap.progress.seen.keys) },
            ) ?: return@synchronized null to 0
            val chosenId = chosen.id.toInt()
            if (chosenId != savedId || snap.progress.level != savedLevel) {
                prefs.edit()
                    .putInt(KEY_SHOWN_ID, chosenId)
                    .putInt(KEY_SHOWN_LEVEL, snap.progress.level)
                    .commit()
            }
            chosen to answers.countToday(readCount(prefs), today)
        }
        picked ?: return notReady()
        return Bundle().apply {
            putBoolean("ready", true)
            putString("id", picked.id)
            putString("word", picked.word)
            putString("pos", picked.pos)
            putString("meaning", picked.meaning)
            putString("example", picked.example)
            putString("said", picked.said)
            putInt("today", count)
        }
    }

    private fun answerBundle(arg: String?, knew: Boolean): Bundle {
        val answers = AugurAnswers()
        val wordId = answers.parseId(arg) ?: return okBundle(false)
        val snap = snapshot() ?: return notReady()
        if (snap.content.word(wordId) == null) return okBundle(false)
        val today = LocalDate.now().toEpochDay()
        val saved = runBlocking {
            withTimeoutOrNull(4_000L) {
                snap.repo.applyDoorAnswer(wordId, knew, today, answers).await()
                true
            }
        } == true
        if (!saved) return okBundle(false)
        val prefs = doorPrefs(snap.app)
        synchronized(lock) {
            val next = answers.recordAnswerCount(readCount(prefs), today)
            val edit = prefs.edit()
                .putLong(KEY_DAY, next.day)
                .putInt(KEY_COUNT, next.count)
            if (prefs.getInt(KEY_SHOWN_ID, -1) == wordId) {
                edit.remove(KEY_SHOWN_ID).remove(KEY_SHOWN_LEVEL)
            }
            edit.commit()
        }
        runCatching { snap.app.contentResolver.notifyChange(WORD, null) }
        return okBundle(true)
    }

    private sealed interface Snapshot {
        data object Unavailable : Snapshot
        data class Ready(
            val app: Context,
            val repo: EnglishRepository,
            val content: ContentDb,
            val progress: Progress,
            val settings: EnglishSettings,
        ) : Snapshot
    }

    /** The repository once content is unpacked, progress is loaded and onboarding is finished. */
    private fun snapshot(): Snapshot.Ready? {
        val app = context?.applicationContext ?: return null
        val repo = runCatching { EnglishRepository.get(app) }.getOrNull() ?: return null
        return runCatching {
            runBlocking {
                withTimeoutOrNull(4_000L) {
                    combine(repo.content, repo.contentError, repo.progress, repo.settings) { c, err, p, s ->
                        when {
                            err -> Snapshot.Unavailable
                            c == null || !p.loaded -> null
                            !s.onboarded -> Snapshot.Unavailable
                            else -> Snapshot.Ready(app, repo, c, p, s)
                        }
                    }.filterNotNull().first()
                }
            }
        }.getOrNull() as? Snapshot.Ready
    }

    private fun okBundle(ok: Boolean): Bundle = Bundle().apply {
        putBoolean("ready", true)
        putBoolean("ok", ok)
    }

    private fun notReady(): Bundle = Bundle().apply { putBoolean("ready", false) }

    companion object {
        const val PERMISSION = "com.muthukumar.fluency.permission.AUGUR"
        private const val AUTHORITY = "com.muthukumar.fluency.augur"
        private val WORD: Uri = Uri.parse("content://$AUTHORITY/word")

        private const val PREFS = "augur_door"
        private const val KEY_DAY = "day"
        private const val KEY_COUNT = "count"
        private const val KEY_SHOWN_ID = "shown_id"
        private const val KEY_SHOWN_LEVEL = "shown_level"

        private val lock = Any()
        private val watchScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        private fun doorPrefs(context: Context): SharedPreferences =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

        private fun readCount(prefs: SharedPreferences): DoorCount =
            DoorCount(prefs.getLong(KEY_DAY, -1L), prefs.getInt(KEY_COUNT, 0))

        private data class WatchKey(
            val ready: Boolean,
            val level: Int,
            val accent: Accent,
            val cards: Map<Int, Card>,
            val day: Long,
            val count: Int,
        )

        /** Tells watchers when the word or today's count may have changed while the app runs. */
        fun watch(context: Context, repo: EnglishRepository) {
            val app = context.applicationContext
            val resolver = app.contentResolver
            val prefs = doorPrefs(app)
            val answers = AugurAnswers()
            watchScope.launch {
                var last: WatchKey? = null
                var published = false
                combine(repo.content, repo.progress, repo.settings, dayTicks()) { c, p, s, day ->
                    val ready = c != null && p.loaded && s.onboarded
                    WatchKey(
                        ready = ready,
                        level = p.level,
                        accent = s.accent,
                        cards = if (ready) p.cards else emptyMap(),
                        day = day,
                        count = synchronized(lock) { answers.countToday(readCount(prefs), day) },
                    )
                }.collect { key ->
                    if (published && key != last) runCatching { resolver.notifyChange(WORD, null) }
                    last = key
                    published = true
                }
            }
        }

        /** Emits now and at each midnight, so due words and today's count roll over on their own. */
        private fun dayTicks(): Flow<Long> = flow {
            while (true) {
                val zone = ZoneId.systemDefault()
                val today = LocalDate.now(zone)
                emit(today.toEpochDay())
                val nextMidnight = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
                delay((nextMidnight - System.currentTimeMillis()).coerceAtLeast(1_000L))
            }
        }
    }
}
