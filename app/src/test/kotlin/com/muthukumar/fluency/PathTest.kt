package com.muthukumar.fluency

import com.muthukumar.fluency.data.Level
import com.muthukumar.fluency.data.Topic
import com.muthukumar.fluency.domain.LevelPath
import com.muthukumar.fluency.domain.Mastery
import com.muthukumar.fluency.domain.NextStep
import com.muthukumar.fluency.domain.PathState
import com.muthukumar.fluency.domain.Rating
import com.muthukumar.fluency.domain.TestResult
import com.muthukumar.fluency.domain.TopicAnswer
import com.muthukumar.fluency.domain.TopicProgress
import com.muthukumar.fluency.domain.TopicState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class MasteryTest {
    /** "1x2" is right on day 1, wrong on day 1, right on day 2: digits set the day, and x marks a miss on it. */
    private fun answers(text: String): List<TopicAnswer> {
        var day = 0L
        return text.map { c -> if (c == 'x') TopicAnswer(false, day) else TopicAnswer(true, c.digitToInt().toLong().also { day = it }) }
    }

    @Test fun oneMissIsAGapUntilTwoRightInARow() {
        assertEquals(TopicState.UNTESTED, Mastery.of(answers("")))
        assertEquals(TopicState.GROWING, Mastery.of(answers("1")))
        assertEquals(TopicState.GAP, Mastery.of(answers("1x")))
        assertEquals(TopicState.GAP, Mastery.of(answers("1x1")))
        assertEquals(TopicState.GROWING, Mastery.of(answers("1x11")))
    }

    @Test fun neverMissedIsSolidAfterThree() {
        assertEquals(TopicState.SOLID, Mastery.of(answers("111")))
    }

    @Test fun missedTopicMustBeRightOnALaterDayToBeSolid() {
        assertEquals(TopicState.GROWING, Mastery.of(answers("1x1111")))
        assertTrue(Mastery.unproven(answers("1x1111")))
        assertEquals(TopicState.SOLID, Mastery.of(answers("1x112")))
    }
}

class PathStateTest {
    private fun topic(id: Int, vararg answers: Boolean, day: Long = 1) =
        TopicProgress(Topic(id, id / 100, "Topic $id", "", "", ""), answers.map { TopicAnswer(it, day) })

    private fun ids(topics: List<TopicProgress>) = topics.map { it.topic.id }

    @Test fun aLevelIsCheckedThenFixedThenTested() {
        val fresh = LevelPath(Level.A1, listOf(topic(101, true), topic(102)))
        assertEquals(NextStep.CHECK, fresh.next)
        assertEquals(NextStep.FIX, LevelPath(Level.A1, listOf(topic(101, true), topic(102, false))).next)
        val ready = LevelPath(Level.A1, listOf(topic(101, true), topic(102, false, true, true)))
        assertEquals(NextStep.TEST, ready.next)
        assertEquals(NextStep.TEST, ready.copy(tests = listOf(TestResult(1, 16, 20, 5))).next)
        assertEquals(NextStep.KEEP, ready.copy(tests = listOf(TestResult(1, 17, 20, 5))).next)
    }

    @Test fun passingATestOpensTheNextLevel() {
        val a1 = LevelPath(Level.A1, listOf(topic(101, true)))
        val a2 = LevelPath(Level.A2, listOf(topic(201)))
        assertEquals(Level.A1, PathState(listOf(a1, a2)).current?.level)
        assertEquals(Level.A2, PathState(listOf(a1.copy(tests = listOf(TestResult(1, 19, 20, 5))), a2)).current?.level)
        assertNull(PathState().current)
    }

    @Test fun gapsInLowerLevelsComeFirst() {
        val a1 = LevelPath(Level.A1, listOf(topic(101, true), topic(102, true, false)), listOf(TestResult(1, 20, 20, 1)))
        val a2 = LevelPath(Level.A2, listOf(topic(201, false), topic(202, true)))
        val b1 = LevelPath(Level.B1, listOf(topic(301, false)))
        assertEquals(listOf(102, 201), ids(PathState(listOf(a1, a2, b1)).focus(level = 2, count = 3)))
    }

    @Test fun closedGapsAreTestedAgainOnALaterDayBeforeAnythingElse() {
        val path = PathState(listOf(LevelPath(Level.A1, listOf(
            topic(101, true, day = 1), topic(102, false, true, true, day = 3), topic(103, true, day = 2), topic(104, false, day = 1),
        ))))
        assertEquals(listOf(102, 101, 103), ids(path.fading(level = 1, today = 4, count = 5)))
        assertEquals("nothing on the day it was explained", listOf(101, 103), ids(path.fading(level = 1, today = 3, count = 5)))
    }
}

class RatingTest {
    @Test fun hardQuestionsSayMoreThanEasyOnes() {
        val b1 = Rating(3.5, 40)
        val hard = b1.after(correct = true, difficulty = 5, choices = 0).value - b1.value
        val easy = b1.after(correct = true, difficulty = 1, choices = 0).value - b1.value
        assertTrue("$hard should beat $easy", hard > 5 * easy && easy > 0)
        assertTrue(b1.after(correct = false, difficulty = 1, choices = 0).value < b1.after(correct = false, difficulty = 5, choices = 0).value)
    }

    @Test fun aRightGuessBetweenTwoCountsForLess() {
        val r = Rating(3.0)
        assertTrue(r.after(true, 3, choices = 2).value < r.after(true, 3, choices = 0).value)
    }

    /** A learner whose real level is 4.5 starts at A1, always gets questions of their rated level, and ends up near 4.5. */
    @Test fun findsTheRealLevel() {
        val random = Random(7)
        var r = Rating(1.0)
        repeat(150) {
            val difficulty = r.level.number
            val knows = random.nextDouble() < 1 / (1 + Math.exp(1.5 * (difficulty + 0.5 - 4.5)))
            r = r.after(knows || random.nextInt(4) == 0, difficulty, choices = 4)
        }
        assertEquals(4.5, r.value, 0.6)
    }

    @Test fun staysOnTheScale() {
        var top = Rating(6.9)
        var bottom = Rating(1.1)
        repeat(50) { top = top.after(true, 6, 0); bottom = bottom.after(false, 1, 0) }
        assertEquals(Rating.MAX, top.value, 0.0)
        assertEquals(Rating.MIN, bottom.value, 0.0)
        assertEquals(Level.C2, top.level)
    }
}
