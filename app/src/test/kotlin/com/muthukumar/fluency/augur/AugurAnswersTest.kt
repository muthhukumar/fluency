package com.muthukumar.fluency.augur

import com.muthukumar.fluency.data.Accent
import com.muthukumar.fluency.data.Word
import com.muthukumar.fluency.domain.Card
import com.muthukumar.fluency.domain.Srs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AugurAnswersTest {
    private val answers = AugurAnswers()
    private val today = 100L

    private fun word(
        id: Int,
        text: String = "word$id",
        ipa: String? = "wɜːrd$id",
        ipaGb: String? = "wɜːd$id",
        level: Int = 2,
        pos: String = "noun",
        definition: String = "meaning $id; extra",
        example: String = "an example for $text.",
        sentences: List<String> = emptyList(),
    ) = Word(id, text, ipa, ipaGb, level, pos, definition, example, sentences)

    private fun card(wordId: Int, box: Int, due: Long, reps: Int = 1, lapses: Int = 0, added: Long = 50L) =
        Card(wordId, box, due, reps, lapses, added)

    @Test fun `picks most overdue card first, breaking ties by lower box`() {
        val words = mapOf(1 to word(1), 2 to word(2), 3 to word(3))
        val cards = mapOf(
            1 to card(1, box = 2, due = today),
            2 to card(2, box = 3, due = today - 2),
            3 to card(3, box = 1, due = today - 2),
        )
        val picked = answers.choose(
            cards = cards, today = today, level = 2, accent = Accent.US,
            shownId = null, shownLevel = null, wordById = words::get, nextNew = { word(99) },
        )
        assertEquals("3", picked?.id)
    }

    @Test fun `falls back to next new word when nothing is due`() {
        val cards = mapOf(
            1 to card(1, box = 0, due = today),
            2 to card(2, box = 2, due = today + 1),
        )
        val picked = answers.choose(
            cards = cards, today = today, level = 2, accent = Accent.US,
            shownId = null, shownLevel = null, wordById = { null }, nextNew = { word(10, "fresh") },
        )
        assertEquals("10", picked?.id)
        assertEquals("fresh", picked?.word)
    }

    @Test fun `returns null when nothing is due and no new word is left`() {
        val picked = answers.choose(
            cards = emptyMap(), today = today, level = 2, accent = Accent.US,
            shownId = null, shownLevel = null, wordById = { null }, nextNew = { null },
        )
        assertNull(picked)
    }

    @Test fun `keeps shown due word even when a more overdue card exists`() {
        val words = mapOf(1 to word(1), 2 to word(2))
        val cards = mapOf(
            1 to card(1, box = 2, due = today),
            2 to card(2, box = 1, due = today - 5),
        )
        val picked = answers.choose(
            cards = cards, today = today, level = 2, accent = Accent.US,
            shownId = 1, shownLevel = 2, wordById = words::get, nextNew = { word(99) },
        )
        assertEquals("1", picked?.id)
    }

    @Test fun `keeps shown due word even if level changes`() {
        val words = mapOf(1 to word(1))
        val cards = mapOf(1 to card(1, box = 2, due = today))
        val picked = answers.choose(
            cards = cards, today = today, level = 4, accent = Accent.US,
            shownId = 1, shownLevel = 2, wordById = words::get, nextNew = { word(99) },
        )
        assertEquals("1", picked?.id)
    }

    @Test fun `keeps shown new word until answered or level changes`() {
        val words = mapOf(1 to word(1), 2 to word(2))
        val cards = mapOf(2 to card(2, box = 1, due = today - 3))
        val kept = answers.choose(
            cards = cards, today = today, level = 2, accent = Accent.US,
            shownId = 1, shownLevel = 2, wordById = words::get, nextNew = { word(99) },
        )
        assertEquals("1", kept?.id)

        val afterLevelChange = answers.choose(
            cards = cards, today = today, level = 3, accent = Accent.US,
            shownId = 1, shownLevel = 2, wordById = words::get, nextNew = { word(99) },
        )
        assertEquals("2", afterLevelChange?.id)
    }

    @Test fun `replaces shown word once it is no longer due or gains a card`() {
        val words = mapOf(1 to word(1), 2 to word(2))
        val reviewed = mapOf(
            1 to card(1, box = 3, due = today + 4),
            2 to card(2, box = 1, due = today),
        )
        val afterReview = answers.choose(
            cards = reviewed, today = today, level = 2, accent = Accent.US,
            shownId = 1, shownLevel = 2, wordById = words::get, nextNew = { word(99) },
        )
        assertEquals("2", afterReview?.id)

        val introduced = mapOf(1 to card(1, box = 0, due = today))
        val afterIntro = answers.choose(
            cards = introduced, today = today, level = 2, accent = Accent.US,
            shownId = 1, shownLevel = 2, wordById = words::get, nextNew = { word(99) },
        )
        assertEquals("99", afterIntro?.id)
    }

    @Test fun `formats example, meaning and accent ipa`() {
        val w = word(1, text = "bright", ipa = "braɪt", ipaGb = null, example = "a bright room.", sentences = emptyList())
        val us = answers.format(w, Accent.US)
        assertEquals("Meaning 1", us.meaning)
        assertEquals("A bright room.", us.example)
        assertEquals("braɪt", us.said)

        val uk = answers.format(w, Accent.UK)
        assertEquals("", uk.said)

        val withSentence = answers.format(w.copy(example = "", sentences = listOf("It was bright.")), Accent.US)
        assertEquals("It was bright.", withSentence.example)

        val noExample = answers.format(w.copy(example = "   ", sentences = emptyList()), Accent.US)
        assertEquals("", noExample.example)
    }

    @Test fun `knew on a card reviews it as correct and counts one review`() {
        val c = card(7, box = 2, due = today - 1, reps = 3, lapses = 1)
        val action = answers.answer(7, knew = true, card = c, today = today)
        assertEquals(Srs.review(c, correct = true, today = today), action.card)
        assertEquals(1, action.reviews)
        assertEquals(0, action.newWords)
    }

    @Test fun `knew on an already reviewed card does not move its box`() {
        val c = card(7, box = 3, due = today + 4, reps = 3)
        val action = answers.answer(7, knew = true, card = c, today = today)
        assertNull(action.card)
        assertEquals(0, action.reviews)
        assertEquals(0, action.newWords)
    }

    @Test fun `knew on a new word marks it known without adding day counts`() {
        val action = answers.answer(7, knew = true, card = null, today = today)
        assertEquals(Srs.known(7, today), action.card)
        assertEquals(0, action.reviews)
        assertEquals(0, action.newWords)
    }

    @Test fun `again on a card reviews it as wrong and counts one review`() {
        val c = card(7, box = 4, due = today, reps = 5, lapses = 0)
        val action = answers.answer(7, knew = false, card = c, today = today)
        assertEquals(Srs.review(c, correct = false, today = today), action.card)
        assertEquals(1, action.reviews)
        assertEquals(0, action.newWords)
    }

    @Test fun `again on a new word introduces it and counts one new word`() {
        val action = answers.answer(7, knew = false, card = null, today = today)
        assertEquals(Srs.introduce(7, today), action.card)
        assertEquals(0, action.reviews)
        assertEquals(1, action.newWords)
    }

    @Test fun `today count increments within the day and resets the next day`() {
        val start = DoorCount(day = 100L, count = 0)
        val first = answers.recordAnswerCount(start, today = 100L)
        assertEquals(DoorCount(day = 100L, count = 1), first)
        val second = answers.recordAnswerCount(first, today = 100L)
        assertEquals(2, answers.countToday(second, today = 100L))
        assertEquals(0, answers.countToday(second, today = 101L))
        assertEquals(DoorCount(day = 101L, count = 1), answers.recordAnswerCount(second, today = 101L))
    }

    @Test fun `parseId accepts whole non-negative numbers only`() {
        assertEquals(42, answers.parseId("42"))
        assertNull(answers.parseId(null))
        assertNull(answers.parseId(""))
        assertNull(answers.parseId("abc"))
        assertNull(answers.parseId("1.5"))
        assertNull(answers.parseId("-1"))
    }
}
