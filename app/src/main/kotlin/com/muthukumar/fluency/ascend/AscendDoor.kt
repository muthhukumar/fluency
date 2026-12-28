package com.muthukumar.fluency.ascend

import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import com.muthukumar.fluency.data.EnglishRepository
import com.muthukumar.fluency.data.Level
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.time.ZoneId

/**
 * The door Ascend uses, behind [PERMISSION]: `call("since", extras { since })` tells what was done in Fluency from that moment on.
 * What it tells is chosen by [AscendAnswers].
 */
class AscendDoor : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        // Android checks the provider permission for the usual four verbs, but not for call().
        if (context?.checkCallingPermission(PERMISSION) != PackageManager.PERMISSION_GRANTED) return notReady("Ascend may not ask Fluency.")
        if (method != "since") return null
        return try {
            val done = runBlocking { withTimeoutOrNull(4_000L) { done(extras?.getLong("since") ?: 0L) } } ?: return notReady("Fluency wasn't ready to answer.")
            Bundle().apply {
                putBoolean("ready", true)
                putString("done", JSONArray(done.map { d -> JSONObject(d.facts).put("key", d.key).put("kind", d.kind).put("at", d.at) }).toString())
            }
        } catch (e: Exception) {
            notReady("Fluency couldn't read what you did.")
        }
    }

    private suspend fun done(since: Long): List<Done>? {
        val app = context?.applicationContext ?: return null
        val (reviews, tests) = EnglishRepository.get(app).answered()
        return AscendAnswers.since(reviews, tests, since, ZoneId.systemDefault()) { Level.of(it).name }
    }

    private fun notReady(why: String): Bundle = Bundle().apply { putBoolean("ready", false); putString("why", why) }

    private companion object { const val PERMISSION = "com.muthukumar.fluency.permission.ASCEND" }
}
