package com.muthukumar.fluency.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.muthukumar.fluency.domain.Card
import com.muthukumar.fluency.domain.DayStat
import com.muthukumar.fluency.domain.ItemIds
import com.muthukumar.fluency.domain.Rating
import com.muthukumar.fluency.domain.ReviewLog
import com.muthukumar.fluency.domain.TestResult

/** A word the learner bookmarked, and when (epoch millis). */
internal data class SavedWord(val wordId: Int, val added: Long)

/** A skill's rating at the end of a day. */
internal data class DayRating(val skill: String, val day: Long, val rating: Rating)

/** One answer to a path question. */
internal data class QuestionAnswer(val questionId: Int, val correct: Boolean, val at: Long)

/** The learner's own data: cards, every answer, daily activity, skills, level tests and saved words. */
internal class ProgressDb(context: Context) : SQLiteOpenHelper(context, "english_progress.db", null, 2) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE card (word_id INTEGER PRIMARY KEY, box INTEGER, due INTEGER, reps INTEGER, lapses INTEGER, added INTEGER)")
        db.execSQL("CREATE INDEX card_due ON card(due)")
        db.execSQL("CREATE TABLE day (day INTEGER PRIMARY KEY, xp INTEGER, new_words INTEGER, reviews INTEGER, correct INTEGER, answered INTEGER)")
        db.execSQL("CREATE TABLE skill (skill TEXT PRIMARY KEY, correct INTEGER, answered INTEGER)")
        db.execSQL("CREATE TABLE saved (word_id INTEGER PRIMARY KEY, added INTEGER)")
        onUpgrade(db, 1, 2)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE card ADD COLUMN last INTEGER NOT NULL DEFAULT 0")
            db.execSQL("CREATE TABLE review (id INTEGER PRIMARY KEY, at INTEGER, item_id INTEGER, exercise TEXT, correct INTEGER, box_before INTEGER, box_after INTEGER)")
            db.execSQL("CREATE INDEX review_item ON review(item_id)")
            db.execSQL("CREATE TABLE rating (skill TEXT, day INTEGER, value REAL, answers INTEGER, PRIMARY KEY (skill, day))")
            db.execSQL("CREATE TABLE test (at INTEGER PRIMARY KEY, level INTEGER, correct INTEGER, total INTEGER)")
            // Words used to come back for ever even when every answer was right. Those count as known now;
            // only the ones missed at least once stay in review.
            db.execSQL(
                "INSERT INTO review (at, item_id, exercise, correct, box_before, box_after) " +
                    "SELECT added * 86400000, word_id, 'BEFORE_PATH', lapses = 0, box, box FROM card WHERE box > 0 ORDER BY added",
            )
            db.execSQL("DELETE FROM card WHERE box > 0 AND lapses = 0")
        }
    }

    // ------------------------------------------------------------------ cards

    fun cards(): List<Card> = readableDatabase.rawQuery("SELECT $CARD FROM card", null).use { c -> c.all { toCard() } }

    fun card(id: Int): Card? =
        readableDatabase.rawQuery("SELECT $CARD FROM card WHERE word_id = ?", arrayOf(id.toString())).use { c ->
            if (c.moveToFirst()) c.toCard() else null
        }

    fun putCards(cards: Collection<Card>) = transaction { db -> cards.forEach { db.put(it) } }

    fun removeCard(id: Int) {
        writableDatabase.delete("card", "word_id = ?", arrayOf(id.toString()))
    }

    // ------------------------------------------------------------------ answers

    fun log(r: ReviewLog) = writableDatabase.put(r)

    fun reviews(): List<ReviewLog> =
        readableDatabase.rawQuery("SELECT at, item_id, exercise, correct, box_before, box_after FROM review ORDER BY id", null).use { c ->
            c.all { ReviewLog(getLong(0), getInt(1), getString(2), getInt(3) == 1, getInt(4), getInt(5)) }
        }

    /** Everything asked so far with the last answer to it, longest ago first. */
    fun seen(): Map<Int, Boolean> =
        readableDatabase.rawQuery(
            "SELECT item_id, correct FROM review WHERE id IN (SELECT MAX(id) FROM review GROUP BY item_id) ORDER BY id", null,
        ).use { c ->
            val out = LinkedHashMap<Int, Boolean>(c.count * 2)
            while (c.moveToNext()) out[c.getInt(0)] = c.getInt(1) == 1
            out
        }

    /** Every answer to a path question, oldest first. */
    fun questionAnswers(): List<QuestionAnswer> =
        readableDatabase.rawQuery(
            "SELECT item_id, correct, at FROM review WHERE item_id >= ${ItemIds.QUESTION} AND item_id < ${ItemIds.SENTENCE} ORDER BY id", null,
        ).use { c -> c.all { QuestionAnswer(getInt(0) - ItemIds.QUESTION, getInt(1) == 1, getLong(2)) } }

    // ------------------------------------------------------------------ days, skills, tests

    fun days(): List<DayStat> =
        readableDatabase.rawQuery("SELECT day, xp, new_words, reviews, correct, answered FROM day ORDER BY day", null).use { c ->
            c.all { DayStat(getLong(0), getInt(1), getInt(2), getInt(3), getInt(4), getInt(5)) }
        }

    fun addToDay(day: Long, xp: Int = 0, newWords: Int = 0, reviews: Int = 0, correct: Int = 0, answered: Int = 0) {
        // Plain UPDATE-then-INSERT: Android 8's SQLite predates UPSERT.
        val db = writableDatabase
        db.execSQL(
            "UPDATE day SET xp = xp + ?, new_words = new_words + ?, reviews = reviews + ?, correct = correct + ?, answered = answered + ? WHERE day = ?",
            arrayOf<Any>(xp, newWords, reviews, correct, answered, day),
        )
        if (changes(db) == 0) db.put(DayStat(day, xp, newWords, reviews, correct, answered))
    }

    fun skills(): Map<String, Pair<Int, Int>> =
        readableDatabase.rawQuery("SELECT skill, correct, answered FROM skill", null).use { c ->
            c.all { getString(0) to (getInt(1) to getInt(2)) }.toMap()
        }

    fun addSkill(skill: String, correct: Boolean) {
        val db = writableDatabase
        val c = if (correct) 1 else 0
        db.execSQL("UPDATE skill SET correct = correct + ?, answered = answered + 1 WHERE skill = ?", arrayOf<Any>(c, skill))
        if (changes(db) == 0) db.putSkill(skill, c, 1)
    }

    /** One rating per skill for every day it was practised, oldest first. */
    fun ratings(): List<DayRating> =
        readableDatabase.rawQuery("SELECT skill, day, value, answers FROM rating ORDER BY day", null).use { c ->
            c.all { DayRating(getString(0), getLong(1), Rating(getDouble(2), getInt(3))) }
        }

    fun putRating(r: DayRating) = writableDatabase.put(r)

    fun tests(): List<TestResult> =
        readableDatabase.rawQuery("SELECT level, correct, total, at FROM test ORDER BY at", null).use { c ->
            c.all { TestResult(getInt(0), getInt(1), getInt(2), getLong(3)) }
        }

    fun putTest(t: TestResult) = writableDatabase.put(t)

    // ------------------------------------------------------------------ saved words

    fun saved(): List<SavedWord> = readableDatabase.rawQuery("SELECT word_id, added FROM saved ORDER BY added DESC", null).use { c ->
        c.all { SavedWord(getInt(0), getLong(1)) }
    }

    fun setSaved(wordId: Int, saved: Boolean) {
        if (saved) writableDatabase.put(SavedWord(wordId, System.currentTimeMillis()))
        else writableDatabase.delete("saved", "word_id = ?", arrayOf(wordId.toString()))
    }

    // ------------------------------------------------------------------ everything at once

    fun reset() = transaction { db -> LEARNING.forEach { db.delete(it, null, null) } }

    /** Swaps everything for the contents of a backup, or changes nothing if any row fails. */
    fun replaceAll(backup: Backup) = transaction { db ->
        (LEARNING + "saved").forEach { db.delete(it, null, null) }
        backup.cards.forEach { db.put(it) }
        backup.days.forEach { db.put(it) }
        backup.skills.forEach { (skill, stat) -> db.putSkill(skill, stat.first, stat.second) }
        backup.reviews.forEach { db.put(it) }
        backup.ratings.forEach { db.put(it) }
        backup.tests.forEach { db.put(it) }
        backup.saved.forEach { db.put(it) }
    }

    private inline fun transaction(block: (SQLiteDatabase) -> Unit) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            block(db)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private fun SQLiteDatabase.put(c: Card) = replaceRow("card") {
        put("word_id", c.id); put("box", c.box); put("due", c.due)
        put("reps", c.reps); put("lapses", c.lapses); put("added", c.added); put("last", c.last)
    }

    private fun SQLiteDatabase.put(d: DayStat) = replaceRow("day") {
        put("day", d.day); put("xp", d.xp); put("new_words", d.newWords)
        put("reviews", d.reviews); put("correct", d.correct); put("answered", d.answered)
    }

    private fun SQLiteDatabase.putSkill(skill: String, correct: Int, answered: Int) = replaceRow("skill") {
        put("skill", skill); put("correct", correct); put("answered", answered)
    }

    private fun SQLiteDatabase.put(s: SavedWord) = replaceRow("saved") { put("word_id", s.wordId); put("added", s.added) }

    private fun SQLiteDatabase.put(r: ReviewLog) = replaceRow("review") {
        put("at", r.at); put("item_id", r.itemId); put("exercise", r.exercise)
        put("correct", if (r.correct) 1 else 0); put("box_before", r.boxBefore); put("box_after", r.boxAfter)
    }

    private fun SQLiteDatabase.put(r: DayRating) = replaceRow("rating") {
        put("skill", r.skill); put("day", r.day); put("value", r.rating.value); put("answers", r.rating.answers)
    }

    private fun SQLiteDatabase.put(t: TestResult) = replaceRow("test") {
        put("at", t.at); put("level", t.level); put("correct", t.right); put("total", t.total)
    }

    private inline fun SQLiteDatabase.replaceRow(table: String, fill: ContentValues.() -> Unit) {
        // insertWithOnConflict reports some failures as -1 instead of throwing; a backup must not half-load.
        check(insertWithOnConflict(table, null, ContentValues().apply(fill), SQLiteDatabase.CONFLICT_REPLACE) != -1L) { "Couldn't write to $table" }
    }

    private fun Cursor.toCard() = Card(getInt(0), getInt(1), getLong(2), getInt(3), getInt(4), getLong(5), getLong(6))

    private fun changes(db: SQLiteDatabase): Int =
        db.rawQuery("SELECT changes()", null).use { if (it.moveToFirst()) it.getInt(0) else 0 }

    private companion object {
        const val CARD = "word_id, box, due, reps, lapses, added, last"
        /** What "Reset progress" clears; saved words stay. */
        val LEARNING = listOf("card", "day", "skill", "review", "rating", "test")
    }
}
