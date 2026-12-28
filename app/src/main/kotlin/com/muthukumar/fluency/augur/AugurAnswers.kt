package com.muthukumar.fluency.augur

import com.muthukumar.fluency.data.Accent
import com.muthukumar.fluency.data.Word
import com.muthukumar.fluency.domain.Card
import com.muthukumar.fluency.domain.ItemIds
import com.muthukumar.fluency.domain.Srs
import com.muthukumar.fluency.domain.TextKit

/** One word ready for Augur's home screen. */
data class DoorWord(
    val id: String,
    val word: String,
    val pos: String,
    val meaning: String,
    val example: String,
    val said: String,
)

/** What knew/again writes to ProgressDb: no XP so a home-screen glance never counts as a lesson day. */
data class DoorAction(
    val card: Card?,
    val newWords: Int = 0,
    val reviews: Int = 0,
)

/** Today's count of answers through the door. */
data class DoorCount(val day: Long, val count: Int)

/** The choosing behind the Augur door, with no Android types so it can be tested on the JVM. */
class AugurAnswers {

    /**
     * Picks the word to show. Keeps [shownId] while it is still valid (still due, or still new at
     * the same [level]) so home doesn't change under the learner's eyes. Otherwise picks the most
     * overdue card (same order as Progress.due), then falls back to [nextNew].
     */
    fun choose(
        cards: Map<Int, Card>,
        today: Long,
        level: Int,
        accent: Accent,
        shownId: Int?,
        shownLevel: Int?,
        wordById: (Int) -> Word?,
        nextNew: () -> Word?,
    ): DoorWord? {
        val kept = shownId?.let { id ->
            val card = cards[id]
            val stillDue = card != null && card.box > 0 && card.due <= today
            val stillNew = card == null && shownLevel == level
            if (stillDue || stillNew) wordById(id) else null
        }
        val picked = kept
            ?: dueIds(cards, today).firstNotNullOfOrNull(wordById)
            ?: nextNew()
            ?: return null
        return format(picked, accent)
    }

    /** Due word ids, most overdue first and lowest box first (same order as Progress.due). Phrases stay in the app. */
    fun dueIds(cards: Map<Int, Card>, today: Long): List<Int> =
        cards.values
            .filter { ItemIds.isWord(it.id) && it.box > 0 && it.due <= today }
            .sortedWith(compareBy({ it.due }, { it.box }))
            .map { it.id }

    /**
     * Decides what knew/again does to a card or a new word, matching the app's card and
     * newWords/reviews rules without adding XP or counting toward the streak.
     */
    fun answer(wordId: Int, knew: Boolean, card: Card?, today: Long): DoorAction = when {
        card == null && knew -> DoorAction(card = Srs.known(wordId, today))
        card == null -> DoorAction(card = Srs.introduce(wordId, today), newWords = 1)
        Srs.counts(card, knew, today) -> DoorAction(card = Srs.review(card, knew, today), reviews = 1)
        else -> DoorAction(card = null)
    }

    /** Parses a word id from the caller's arg; null when missing or not a whole number. */
    fun parseId(arg: String?): Int? = arg?.toIntOrNull()?.takeIf { it >= 0 }

    /** Number of answers recorded through this door on [today]; resets to 0 on a new day. */
    fun countToday(saved: DoorCount, today: Long): Int = if (saved.day == today) saved.count else 0

    /** Increments today's answer count, starting back at 1 when [today] is a new day. */
    fun recordAnswerCount(saved: DoorCount, today: Long): DoorCount =
        DoorCount(day = today, count = countToday(saved, today) + 1)

    fun format(word: Word, accent: Accent): DoorWord {
        val example = word.sentences.firstOrNull { it.isNotBlank() }
            ?: word.example.takeIf { it.isNotBlank() }?.replaceFirstChar { it.uppercase() }
            ?: ""
        val said = when (accent) {
            Accent.US -> word.ipa
            // Indian English follows British pronunciation.
            Accent.UK, Accent.INDIA -> word.ipaGb
        }?.takeIf { it.isNotBlank() }.orEmpty()
        return DoorWord(
            id = word.id.toString(),
            word = word.word,
            pos = word.pos,
            meaning = TextKit.shortDefinition(word.definition, 160),
            example = example,
            said = said,
        )
    }
}
