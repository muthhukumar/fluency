package com.muthukumar.fluency

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.muthukumar.fluency.data.Backup
import com.muthukumar.fluency.data.Goal
import com.muthukumar.fluency.data.loadSettings
import com.muthukumar.fluency.domain.LessonBuilder
import com.muthukumar.fluency.domain.LessonRequest
import com.muthukumar.fluency.domain.LessonType
import com.muthukumar.fluency.domain.Skill
import com.muthukumar.fluency.domain.Step
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class ProgressTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    /** The database as version 1 of the app left it on the learner's phone. */
    private fun oldDatabase(fill: (android.database.sqlite.SQLiteDatabase) -> Unit) {
        val file = context.getDatabasePath("english_progress.db").apply { parentFile!!.mkdirs() }
        android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            db.execSQL("CREATE TABLE card (word_id INTEGER PRIMARY KEY, box INTEGER, due INTEGER, reps INTEGER, lapses INTEGER, added INTEGER)")
            db.execSQL("CREATE INDEX card_due ON card(due)")
            db.execSQL("CREATE TABLE day (day INTEGER PRIMARY KEY, xp INTEGER, new_words INTEGER, reviews INTEGER, correct INTEGER, answered INTEGER)")
            db.execSQL("CREATE TABLE skill (skill TEXT PRIMARY KEY, correct INTEGER, answered INTEGER)")
            db.execSQL("CREATE TABLE saved (word_id INTEGER PRIMARY KEY, added INTEGER)")
            fill(db)
            db.version = 1
        }
    }

    @Test fun updateKeepsOnlyMissedWordsInReviewAndLosesNothing() {
        val (missed, known, waiting) = listOf("abandon", "zebra", "harvest").map { content.lookupId(it)!! }
        oldDatabase { db ->
            db.execSQL("INSERT INTO card VALUES ($missed, 2, 20000, 5, 1, 19000), ($known, 3, 20000, 4, 0, 19001), ($waiting, 0, 19002, 0, 0, 19002)")
            db.execSQL("INSERT INTO day VALUES (19000, 110, 5, 3, 9, 11)")
            db.execSQL("INSERT INTO saved VALUES ($known, 5)")
        }
        val p = repository().progress.value
        assertEquals(listOf(missed), p.due.map { it.id })
        assertEquals("added but never taught", listOf(waiting), p.waiting.map { it.id })
        assertEquals("the known one won't be asked again as new", mapOf(missed to false, known to true), p.seen)
        assertEquals(110, p.totalXp)
        assertEquals(listOf(known), p.saved)
    }

    private fun answer(repo: com.muthukumar.fluency.data.EnglishRepository, type: LessonType, correct: (Int) -> Boolean) =
        LessonBuilder(content, repo.progress.value).build(LessonRequest(type))!!.steps.filterIsInstance<Step.Question>()
            .onEachIndexed { i, q -> repo.recordAnswer(q, correct(i), xp = 10, retry = false) }

    @Test fun aBackupBringsEverythingBack() = runTest {
        val repo = repository()
        answer(repo, LessonType.CHECK) { it % 3 != 0 }
        answer(repo, LessonType.IDIOMS) { it % 2 == 0 }
        repo.finishTest(1, 18, 20)
        repo.setSaved(content.lookupId("zebra")!!, true)
        repo.learn(content.lookupId("harvest")!!)
        val before = repo.progress.value
        val file = Uri.fromFile(File(context.cacheDir, "backup.json"))
        val summary = repo.export(file)
        assertEquals(before.seen.size, summary.answers)

        repo.resetProgress()
        assertEquals(0, repo.progress.value.totalXp)
        repo.restore(repo.readBackup(file))
        assertEquals(before, repo.progress.value)
    }

    @Test fun aBrokenBackupIsRefusedAndChangesNothing() = runTest {
        val repo = repository()
        answer(repo, LessonType.VOCAB) { true }
        val before = repo.progress.value
        val file = File(context.cacheDir, "bad.json")
        val good = File(context.cacheDir, "good.json").also { repo.export(Uri.fromFile(it)) }.readText()
        mapOf(
            "hello" to "This isn't a Fluency backup.",
            "{\"app\":\"other\"}" to "This isn't a Fluency backup.",
            good.dropLast(40) to "This isn't a Fluency backup.",
            good.replace("\"version\":1", "\"version\":9") to "This backup was made by a newer version of Fluency. Update the app first.",
            good.replace("\"days\"", "\"nights\"") to "This backup is damaged and can't be read.",
        ).forEach { (text, message) ->
            file.writeText(text)
            assertEquals(message, runCatching { repo.readBackup(Uri.fromFile(file)) }.exceptionOrNull()?.message)
        }
        assertEquals(before, repo.progress.value)
    }

    @Test fun aBackupFindsWordsByTextWhenTheirNumberMoved() {
        val zebra = content.lookupId("zebra")!!
        val card = """{"id":1,"text":"zebra","box":2,"due":5,"reps":3,"lapses":1,"added":1,"last":4}"""
        val gone = """{"id":999999,"text":"notaword","box":2,"due":5,"reps":3,"lapses":1,"added":1,"last":4}"""
        val json = """{"app":"com.muthukumar.fluency","version":1,"cards":[$card,$gone],"days":[],"skills":{},"saved":[],
            "reviews":[{"at":1,"id":1,"exercise":"SPELL","correct":true,"from":1,"to":2}],"ratings":[],"tests":[]}"""
        val backup = Backup.fromJson(json, content::findCard)
        assertEquals(listOf(zebra), backup.cards.map { it.id })
        assertEquals(zebra, backup.reviews.single().itemId)
        assertEquals(1, backup.unknown)
    }

    @Test fun aRetryCountsForTheTopicButNotForAccuracy() {
        val repo = repository()
        val q = LessonBuilder(content, repo.progress.value).build(LessonRequest(LessonType.CHECK))!!.steps
            .filterIsInstance<Step.Choice>().first { it.topic != null }
        repo.recordAnswer(q, correct = true, xp = 5, retry = true)
        val p = repo.progress.value
        assertTrue(p.path.of(1)!!.topics.any { it.answers.size == 1 })
        assertFalse(Skill.GRAMMAR in p.ratings)
        assertEquals(0, p.days.values.single().answered)
        assertEquals(5, p.todayXp)
    }

    @Test fun ratingsRememberWhereTheyStarted() {
        val clock = TestClock()
        val repo = repository(clock)
        answer(repo, LessonType.VOCAB) { true }
        val first = repo.progress.value.ratings.getValue(Skill.VOCABULARY).now.value
        repeat(5) { clock.nextDay(); answer(repo, LessonType.VOCAB) { true } }
        val trend = repo.progress.value.ratings.getValue(Skill.VOCABULARY)
        assertEquals(first, trend.before, 0.0001)
        assertTrue(trend.now.value > first)
        assertEquals(5L, repo.progress.value.today - trend.since)
    }

    @Test fun anOldGoalKeepsItsNameAndAsksForRealLessons() {
        val prefs = context.getSharedPreferences("english_settings", Context.MODE_PRIVATE)
        prefs.edit().putInt("goal", 100).commit()
        assertEquals(Goal.SERIOUS.xp, loadSettings(context).dailyGoal)
        repository().updateSettings { it.copy(dailyGoal = Goal.CASUAL.xp) }
        assertEquals(Goal.CASUAL.xp, loadSettings(context).dailyGoal)
    }
}
