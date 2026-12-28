package com.muthukumar.fluency.ascend

import com.muthukumar.fluency.domain.ReviewLog
import com.muthukumar.fluency.domain.TestResult
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class AscendAnswersTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private fun at(day: Int, hour: Int) = LocalDateTime.of(2026, 12, day, hour, 0).atZone(zone).toInstant().toEpochMilli()
    private fun answer(day: Int, hour: Int, right: Boolean) = ReviewLog(at(day, hour), 1, "CHOICE", right, 0, 0)
    private fun told(since: Long, vararg r: ReviewLog, tests: List<TestResult> = emptyList()) = AscendAnswers.since(r.toList(), tests, since, zone) { "B1" }

    @Test fun `a day's answers are one thing that grows`() {
        val morning = told(at(28, 12), answer(27, 9, true), answer(28, 8, true), answer(28, 9, false))
        assertEquals(listOf(Done("answers:2026-12-28", "answers", at(28, 9), mapOf("right" to 1, "asked" to 2))), morning)
        val evening = told(at(28, 12), answer(28, 8, true), answer(28, 9, false), answer(28, 20, true))
        assertEquals(morning.single().key, evening.single().key)
        assertEquals(mapOf("right" to 2, "asked" to 3), evening.single().facts)
    }

    @Test fun `a level test is told with how it went`() {
        val t = told(at(28, 0), tests = listOf(TestResult(3, 20, 30, at(27, 10)), TestResult(3, 28, 30, at(28, 10))))
        assertEquals(listOf(mapOf("title" to "the B1 test", "passed" to true)), t.map { it.facts })
    }
}
