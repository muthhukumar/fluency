package com.muthukumar.fluency.ascend

import com.muthukumar.fluency.domain.ReviewLog
import com.muthukumar.fluency.domain.TestResult
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** One thing that was done. [key] never changes, so that telling it twice counts once; [facts] say what it was, not what it is worth. */
data class Done(val key: String, val kind: String, val at: Long, val facts: Map<String, Any>)

/** What [AscendDoor] tells: the answers of each day since a moment, and the level tests. */
object AscendAnswers {
    /** A day's answers are one thing that grows, so the day of [since] is always told whole. */
    fun since(reviews: List<ReviewLog>, tests: List<TestResult>, since: Long, zone: ZoneId, level: (Int) -> String): List<Done> {
        fun day(at: Long): LocalDate = Instant.ofEpochMilli(at).atZone(zone).toLocalDate()
        val first = day(since)
        val days = reviews.filter { day(it.at) >= first }.groupBy { day(it.at) }.map { (day, all) ->
            Done("answers:$day", "answers", all.maxOf { it.at }, mapOf("right" to all.count { it.correct }, "asked" to all.size))
        }
        return days + tests.filter { it.at >= since }.map { Done("test:${it.at}", "test", it.at, mapOf("title" to "the ${level(it.level)} test", "passed" to it.passed)) }
    }
}
