package com.muthukumar.fluency.domain

/**
 * A word or phrase to come back to, because the learner missed it or asked for it. [box] grows with every
 * correct recall (Leitner system); box 0 is waiting to be taught. [id] is explained at [ItemIds].
 */
data class Card(
    val id: Int,
    val box: Int,
    val due: Long,
    val reps: Int = 0,
    val lapses: Int = 0,
    val added: Long,
    /** Day of the last answer that moved this card; 0 when it was never answered. */
    val last: Long = 0,
)

/**
 * One number for everything the app can ask, so it can remember what was asked before. Words use their
 * dictionary ID; the others sit above their own base. The IDs are permanent: tools/content.py and
 * tools/build_english_db.py never reuse or move one.
 */
object ItemIds {
    const val PHRASE = 10_000_000
    const val QUESTION = 20_000_000
    const val SENTENCE = 30_000_000
    const val SOUND = 40_000_000

    fun isWord(id: Int) = id < PHRASE
    fun isQuestion(id: Int) = id in QUESTION until SENTENCE
    /** Words and phrases come back until they stick. Questions and sentences don't: a new one is asked instead. */
    fun isScheduled(id: Int) = id < QUESTION
}

enum class Stage(val label: String) { NEW("Up next"), LEARNING("Learning"), FAMILIAR("Familiar"), MASTERED("Mastered") }

/** Spaced repetition: each correct answer pushes the next review further out. */
object Srs {
    /** Days until the next review after reaching each box. */
    val INTERVALS = intArrayOf(0, 1, 2, 4, 8, 16, 35, 75, 150)
    const val MASTERED_BOX = 6
    /** Box for words the learner says they already know: checked again in a couple of weeks. */
    const val KNOWN_BOX = 5

    fun introduce(id: Int, today: Long) = Card(id, box = 0, due = today, added = today)

    /** The card for something just answered wrong for the first time. */
    fun missed(id: Int, today: Long) = review(introduce(id, today), correct = false, today)

    /** The check is spread over nine days, so sorting many words at once doesn't make them all due together. */
    fun known(id: Int, today: Long) =
        Card(id, box = KNOWN_BOX, due = today + INTERVALS[KNOWN_BOX] + id % 9 - 4, added = today)

    /** Whether an answer moves the card: once when it is due, and at most one lapse a day. */
    fun counts(card: Card, correct: Boolean, today: Long) =
        card.box == 0 || card.due <= today || (!correct && card.last != today)

    fun review(card: Card, correct: Boolean, today: Long): Card =
        if (correct) {
            val box = (card.box + 1).coerceAtMost(INTERVALS.lastIndex)
            card.copy(box = box, due = today + INTERVALS[box], reps = card.reps + 1, last = today)
        } else {
            // Forgotten: see it again tomorrow. Half the progress stays, so one slip doesn't erase months.
            card.copy(box = (card.box / 2).coerceAtLeast(1), due = today + 1, reps = card.reps + 1, lapses = card.lapses + 1, last = today)
        }

    fun stage(box: Int) = when {
        box <= 0 -> Stage.NEW
        box <= 2 -> Stage.LEARNING
        box < MASTERED_BOX -> Stage.FAMILIAR
        else -> Stage.MASTERED
    }
}

/** Day-by-day activity. */
data class DayStat(val day: Long, val xp: Int, val newWords: Int, val reviews: Int, val correct: Int, val answered: Int)

/** One answer as it happened. The log is what the app has asked so far, so nothing is asked twice while something new is left. */
data class ReviewLog(val at: Long, val itemId: Int, val exercise: String, val correct: Boolean, val boxBefore: Int, val boxAfter: Int)

object Streaks {
    /** Consecutive active days ending today — or yesterday, so the streak survives until midnight. */
    fun current(activeDays: Set<Long>, today: Long): Int {
        var d = if (today in activeDays) today else today - 1
        var n = 0
        while (d in activeDays) { n++; d-- }
        return n
    }

    fun longest(activeDays: Set<Long>): Int {
        var best = 0
        var run = 0
        var prev = Long.MIN_VALUE
        for (d in activeDays.sorted()) {
            run = if (d == prev + 1) run + 1 else 1
            best = maxOf(best, run)
            prev = d
        }
        return best
    }
}
