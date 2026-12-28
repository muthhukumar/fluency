package com.muthukumar.fluency

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.muthukumar.fluency.data.ContentDb
import com.muthukumar.fluency.data.EnglishRepository
import com.muthukumar.fluency.data.Level
import com.muthukumar.fluency.data.PhraseKind
import com.muthukumar.fluency.data.Progress
import com.muthukumar.fluency.domain.ChoiceKind
import com.muthukumar.fluency.domain.ItemIds
import com.muthukumar.fluency.domain.Lesson
import com.muthukumar.fluency.domain.LessonBuilder
import com.muthukumar.fluency.domain.LessonRequest
import com.muthukumar.fluency.domain.LessonType
import com.muthukumar.fluency.domain.NextStep
import com.muthukumar.fluency.domain.Step
import com.muthukumar.fluency.domain.TextKit
import com.muthukumar.fluency.domain.TopicState
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import kotlin.random.Random

/** The dictionary that ships with the app. */
internal val content: ContentDb by lazy { ContentDb.at(File("src/main/assets/english.db")) }

/** A clock the test moves on by hand. */
internal class TestClock(private var now: Instant = Instant.parse("2026-01-05T09:00:00Z")) : Clock() {
    override fun getZone(): ZoneId = ZoneId.of("UTC")
    override fun withZone(zone: ZoneId?) = this
    override fun instant(): Instant = now.also { now = it.plusMillis(1) }
    fun nextDay() { now = now.plus(Duration.ofDays(1)) }
}

internal fun repository(clock: Clock = TestClock()): EnglishRepository =
    EnglishRepository(ApplicationProvider.getApplicationContext<Context>(), Dispatchers.Unconfined, clock) { content }

@RunWith(RobolectricTestRunner::class)
class CourseTest {
    private val random = Random(11)

    private fun build(progress: Progress, request: LessonRequest): Pair<Lesson, LessonBuilder>? =
        LessonBuilder(content, progress, random).let { b -> b.build(request)?.let { it to b } }

    @Test fun everyLevelHasTopicsWordsAndSentences() {
        Level.entries.forEach { l ->
            assertTrue("$l topics", content.topics.count { it.level == l.number } >= 10)
            assertTrue("$l words", content.wordIds.getValue(l.number).size > 300)
            assertTrue("$l sentences", content.sentenceIds.getValue(l.number).size >= 900)
        }
        content.topics.forEach { assertTrue("${it.id} has too few questions", content.questionIds.getValue(it.id).size >= 15) }
        PhraseKind.entries.forEach { assertTrue(content.phrases(it).size > 150) }
    }

    @Test fun aCorrectedExampleHoldsBothSentences() {
        fun text(vararg parts: String) = parts.filter { it.isNotEmpty() }.joinToString(" ")
        content.topics.forEach { t ->
            val fix = TextKit.fix(t.bad, t.good) ?: return@forEach
            assertEquals("${t.id}", t.bad, text(fix.before, fix.wrong, fix.after))
            assertEquals("${t.id}", t.good, text(fix.before, fix.right, fix.after))
        }
    }

    /** What the learner sees for every question of the course: the answer is there, once, and nothing gives it away. */
    @Test fun everyQuestionCanBeAnswered() {
        content.questionIds.values.flatten().mapNotNull(content::question).forEach { q ->
            assertTrue("${q.id}: ${q.options}", q.answer in q.options && q.options.distinct().size == q.options.size && q.options.size >= 2)
            when (q.kind.name) {
                "GAP" -> assertEquals("${q.id}: ${q.prompt}", 2, q.prompt.split(TextKit.GAP).size)
                "ERROR" -> {
                    assertEquals(q.prompt, q.options.joinToString(" "))
                    assertTrue("${q.id} shows no correction", q.note.isNotBlank() && !q.note.lineSequence().first().equals(q.prompt, true))
                }
            }
        }
    }

    @Test fun everyKindOfLessonCanBeBuiltOnTheFirstDay() {
        val progress = repository().progress.value
        LessonType.entries.filter { it != LessonType.REVIEW }.forEach { type ->
            val lesson = checkNotNull(build(progress, LessonRequest(type))) { "no $type" }.first
            assertTrue("$type has ${lesson.steps.size} steps", lesson.steps.size >= 5)
            val questions = lesson.steps.filterIsInstance<Step.Question>()
            assertEquals("$type repeats itself", questions.size, questions.map { it.itemId }.distinct().size)
            questions.filterIsInstance<Step.Choice>().forEach {
                assertTrue("$type: ${it.headline} ${it.options}", it.answer in it.options && it.options.size >= 2)
                if (it.word != null) assertEquals("${it.word.word}: ${it.options}", 4, it.options.size)
            }
        }
    }

    @Test fun practiceGetsHarderDuringARound() {
        val levels = build(repository().progress.value, LessonRequest(LessonType.VOCAB))!!.first.steps.map { (it as Step.Question).level }
        assertEquals(levels.sorted(), levels)
        assertTrue("$levels", levels.last() > levels.first())
    }

    /** The complaint that started this: the same questions kept coming back. */
    @Test fun nothingIsAskedTwiceWhileSomethingNewIsLeft() {
        val repo = repository()
        val asked = HashSet<Int>()
        repeat(12) {
            listOf(LessonType.VOCAB, LessonType.GRAMMAR, LessonType.BUILD, LessonType.DICTATION, LessonType.IDIOMS, LessonType.SOUNDS).forEach { type ->
                build(repo.progress.value, LessonRequest(type))!!.first.steps.filterIsInstance<Step.Question>().forEach { q ->
                    assertTrue("$type asked ${q.itemId} again", asked.add(q.itemId))
                    repo.recordAnswer(q, correct = true, xp = 10, retry = false)
                }
            }
        }
    }

    @Test fun aMissIsFollowedByADifferentQuestionOnTheSameTopic() {
        val (lesson, builder) = build(repository().progress.value, LessonRequest(LessonType.CHECK))!!
        val first = lesson.steps.filterIsInstance<Step.Choice>().first { it.topic != null }
        val again = builder.again(first) as Step.Choice
        assertEquals(first.topic, again.topic)
        assertTrue(again.itemId != first.itemId)
        assertTrue("not one that is still to come", lesson.steps.none { it is Step.Question && it.itemId == again.itemId })
        val word = lesson.steps.filterIsInstance<Step.Choice>().first { it.word != null }
        val wordAgain = builder.again(word) as Step.Choice
        assertEquals(word.itemId, wordAgain.itemId)
        assertTrue("same word in another form", wordAgain.kind != word.kind)
    }

    /** Walks a learner with three gaps through A1, the way the buttons on Today lead them. */
    @Test fun findsGapsClosesThemAndPassesTheLevel() {
        val clock = TestClock()
        val repo = repository(clock)
        val weak = setOf(102, 105, 110)
        val explained = HashSet<Int>()
        val states = ArrayList<NextStep>()
        for (lessonNumber in 1..12) {
            val path = repo.progress.value.path.of(1)!!
            if (path.next == NextStep.KEEP) break
            states += path.next
            val type = when (path.next) { NextStep.CHECK -> LessonType.CHECK; NextStep.TEST -> LessonType.TEST; else -> LessonType.LESSON }
            val steps = build(repo.progress.value, LessonRequest(type, level = 1))!!.first.steps.filterIsInstance<Step.Question>()
            if (type == LessonType.LESSON) assertTrue("lesson works on the gaps", steps.any { (it as? Step.Choice)?.topic?.id in weak })
            var right = 0
            steps.forEach { q ->
                val topic = (q as? Step.Choice)?.topic?.id
                // Fails a weak topic until its rule was shown once, then knows it.
                val ok = topic == null || topic !in weak || !explained.add(topic)
                if (ok) right++
                repo.recordAnswer(q, ok, xp = 10, retry = false)
            }
            if (type == LessonType.TEST) repo.finishTest(1, right, steps.size)
            if (type == LessonType.CHECK) assertEquals(weak, repo.progress.value.path.of(1)!!.gaps.map { it.topic.id }.toSet())
            clock.nextDay()
        }
        assertEquals(listOf(NextStep.CHECK, NextStep.FIX, NextStep.TEST), states)
        assertEquals(Level.A2, repo.progress.value.path.current!!.level)
        assertTrue(repo.progress.value.path.of(1)!!.topics.none { it.state == TopicState.UNTESTED || it.state == TopicState.GAP })
    }

    @Test fun aClosedGapIsTestedAgainAnotherDay() {
        val clock = TestClock()
        val repo = repository(clock)
        val check = build(repo.progress.value, LessonRequest(LessonType.CHECK, level = 1))!!.first.steps.filterIsInstance<Step.Choice>()
        val missed = check.first { it.topic != null }.topic!!.id
        check.forEach { repo.recordAnswer(it, correct = it.topic?.id != missed, xp = 10, retry = false) }
        val lesson = build(repo.progress.value, LessonRequest(LessonType.LESSON, level = 1))!!.first
        val fixes = lesson.steps.filterIsInstance<Step.Choice>().filter { it.topic?.id == missed }
        assertTrue("${fixes.size} questions on the gap", fixes.size >= 3)
        fixes.forEach { repo.recordAnswer(it, correct = true, xp = 10, retry = false) }
        fun state() = repo.progress.value.path.of(1)!!.topics.first { it.topic.id == missed }.state
        assertEquals("right on the day it was explained isn't proof", TopicState.GROWING, state())
        clock.nextDay()
        repo.reload()
        val next = build(repo.progress.value, LessonRequest(LessonType.LESSON, level = 1))!!.first
        val proof = next.steps.filterIsInstance<Step.Choice>().first { it.topic?.id == missed }
        repo.recordAnswer(proof, correct = true, xp = 10, retry = false)
        assertEquals(TopicState.SOLID, state())
    }

    @Test fun missedWordsComeBackAndKnownOnesDoNot() {
        val clock = TestClock()
        val repo = repository(clock)
        val (missed, known) = build(repo.progress.value, LessonRequest(LessonType.VOCAB))!!.first.steps.filterIsInstance<Step.Choice>()
        repo.recordAnswer(missed, correct = false, xp = 0, retry = false)
        repo.recordAnswer(known, correct = true, xp = 10, retry = false)
        assertEquals(0, repo.progress.value.reviewCount)
        clock.nextDay()
        repo.reload()
        assertEquals(listOf(missed.itemId), repo.progress.value.due.map { it.id })
        val review = build(repo.progress.value, LessonRequest(LessonType.REVIEW))!!.first
        assertEquals(listOf(missed.itemId), review.steps.filterIsInstance<Step.Question>().map { it.itemId })
        assertEquals(1, repo.progress.value.knownCount)
    }

    /** A word somebody adds is never lost: it is shown and then asked in the next lesson, until it was asked. */
    @Test fun addedWordsAreTaughtInTheNextLesson() {
        val repo = repository()
        val id = content.lookupId("zebra")!!
        repo.learn(id)
        repeat(2) {
            val steps = build(repo.progress.value, LessonRequest(LessonType.REVIEW))!!.first.steps
            assertEquals(id, (steps.first() as Step.Intro).word.id)
            assertTrue(steps.drop(1).any { it is Step.Question && it.itemId == id })
        }
        val asked = build(repo.progress.value, LessonRequest(LessonType.REVIEW))!!.first.steps.filterIsInstance<Step.Question>().single()
        repo.recordAnswer(asked, correct = true, xp = 10, retry = false)
        assertEquals(0, repo.progress.value.reviewCount)
        assertEquals(1, repo.progress.value.cards.getValue(id).box)
    }

    @Test fun phrasesAreReviewedAsPhrases() {
        val clock = TestClock()
        val repo = repository(clock)
        val phrase = build(repo.progress.value, LessonRequest(LessonType.IDIOMS))!!.first.steps.first() as Step.Choice
        repo.recordAnswer(phrase, correct = false, xp = 0, retry = false)
        clock.nextDay()
        repo.reload()
        val back = build(repo.progress.value, LessonRequest(LessonType.REVIEW))!!.first.steps.single() as Step.Choice
        assertEquals(phrase.itemId, back.itemId)
        assertTrue(back.kind == ChoiceKind.PHRASE_MEANING || back.kind == ChoiceKind.PHRASE_GAP)
        assertTrue(back.itemId > ItemIds.PHRASE)
    }

    @Test fun searchFindsWhatWasMeant() {
        fun first(q: String) = content.search(q).hits.firstOrNull()?.word
        assertEquals("walk", first("walked"))
        assertEquals("parent", first("parents"))
        assertEquals("because", first("because"))
        assertEquals("child", first("children"))
        assertEquals("both the adjective and the verb", listOf("stopped", "stop"), content.search("stopped").hits.take(2).map { it.word })
        assertTrue("not a form of even", content.search("evening").hits.none { it.word == "even" })
        val typo = content.search("recieve")
        assertTrue(typo.guessed)
        assertEquals("receive", typo.hits.first().word)
        assertTrue(content.search("wal").hits.any { it.word == "walk" })
    }

    @Test fun soundPairsDifferInSoundAndSpelling() {
        content.soundPairs.forEach { assertTrue("$it", it.a != it.b && it.ipaA != it.ipaB) }
        assertTrue(content.soundPairs.count { it.contrast == "v / w" } >= 10)
    }
}
