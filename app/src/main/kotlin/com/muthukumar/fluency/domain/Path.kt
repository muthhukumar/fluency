package com.muthukumar.fluency.domain

import com.muthukumar.fluency.data.Level
import com.muthukumar.fluency.data.Topic
import kotlin.math.exp

/** What the answers so far say about one topic. */
enum class TopicState { UNTESTED, GAP, GROWING, SOLID }

/** One answer to a question of a topic, and the day it was given. */
data class TopicAnswer(val correct: Boolean, val day: Long)

object Mastery {
    /** Right answers in a row, each to a question never seen before, that make a topic solid. */
    const val SOLID_RUN = 3
    /** Right answers in a row that close a gap. One could be luck. */
    const val CLOSED_RUN = 2

    /** [answers] to the topic's questions, oldest first. */
    fun of(answers: List<TopicAnswer>): TopicState {
        val run = answers.takeLastWhile { it.correct }.size
        return when {
            answers.isEmpty() -> TopicState.UNTESTED
            run < CLOSED_RUN && run < answers.size -> TopicState.GAP
            run >= SOLID_RUN && !unproven(answers) -> TopicState.SOLID
            else -> TopicState.GROWING
        }
    }

    /**
     * True when a missed topic has only been right on the day it was explained. That shows the rule was read, not
     * that it stayed: it takes a right answer on another day to know.
     */
    fun unproven(answers: List<TopicAnswer>): Boolean {
        val run = answers.takeLastWhile { it.correct }
        if (run.isEmpty() || run.size == answers.size) return false
        return run.last().day == answers[answers.size - run.size - 1].day
    }
}

data class TopicProgress(val topic: Topic, val answers: List<TopicAnswer> = emptyList()) {
    val state = Mastery.of(answers)
    val unproven = state != TopicState.GAP && Mastery.unproven(answers)
    val lastAsked = answers.lastOrNull()?.day ?: 0
}

/** One finished level test. */
data class TestResult(val level: Int, val right: Int, val total: Int, val at: Long) {
    val percent get() = if (total == 0) 0 else right * 100 / total
    val passed get() = percent >= PASS_PERCENT

    companion object { const val PASS_PERCENT = 85 }
}

/** What to do next in a level: find the gaps, close them, then prove it. */
enum class NextStep { CHECK, FIX, TEST, KEEP }

data class LevelPath(val level: Level, val topics: List<TopicProgress>, val tests: List<TestResult> = emptyList()) {
    val untested = topics.filter { it.state == TopicState.UNTESTED }
    val gaps = topics.filter { it.state == TopicState.GAP }
    /** The best test that counts; null until one is passed. */
    val pass = tests.filter { it.passed }.maxByOrNull { it.percent }
    val next = when {
        untested.isNotEmpty() && pass == null -> NextStep.CHECK
        gaps.isNotEmpty() -> NextStep.FIX
        pass == null -> NextStep.TEST
        else -> NextStep.KEEP
    }
}

/** The whole way from A1 to C2. A level opens the next one only when its test is passed. */
data class PathState(val levels: List<LevelPath> = emptyList()) {
    /** The level being worked on: the lowest one not passed yet. */
    val current: LevelPath? = levels.firstOrNull { it.pass == null } ?: levels.lastOrNull()

    fun of(level: Int): LevelPath? = levels.firstOrNull { it.level.number == level }

    /**
     * The [count] topics that need work most, up to [level]: gaps in the lowest level first, because the rest
     * is built on them. With no gaps left, the least practised topics of [level] itself.
     */
    fun focus(level: Int, count: Int): List<TopicProgress> {
        val gaps = levels.filter { it.level.number <= level }.flatMap { it.gaps }.take(count)
        if (gaps.isNotEmpty()) return gaps
        return of(level)?.topics.orEmpty().sortedWith(compareBy({ it.state }, { it.lastAsked })).take(count)
    }

    /**
     * Topics to test again before [today]: first the closed gaps that were only ever right on the day they were
     * explained, then the ones not asked for longest.
     */
    fun fading(level: Int, today: Long, count: Int): List<TopicProgress> =
        levels.filter { it.level.number <= level }.flatMap { it.topics }
            .filter { (it.state == TopicState.GROWING || it.state == TopicState.SOLID) && it.lastAsked < today }
            .sortedWith(compareBy({ !it.unproven }, { it.lastAsked })).take(count)
}

/** How good the learner is at one skill, on the scale of the levels: 1.0 is the start of A1, 3.5 the middle of B1. */
data class Rating(val value: Double, val answers: Int = 0) {
    val level get() = Level.of(value.toInt())

    /**
     * Moves toward the learner's true level like a chess rating: a right answer to a hard question lifts it a lot,
     * to an easy one hardly at all. [choices] is how many options there were, since some right answers are luck.
     */
    fun after(correct: Boolean, difficulty: Int, choices: Int): Rating {
        val luck = if (choices > 1) 1.0 / choices else 0.0
        val expected = luck + (1 - luck) / (1 + exp(1.5 * (difficulty + 0.5 - value)))
        val weight = maxOf(0.08, 0.5 / (1 + answers / 10.0))
        val moved = value + weight * ((if (correct) 1.0 else 0.0) - expected)
        return Rating(moved.coerceIn(MIN, MAX), answers + 1)
    }

    companion object {
        const val MIN = 1.0
        const val MAX = 6.99
    }
}

/** A skill's level now, and where it was on an earlier day to compare with. */
data class RatingTrend(val now: Rating, val before: Double, val since: Long)
