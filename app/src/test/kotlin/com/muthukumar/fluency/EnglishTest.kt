package com.muthukumar.fluency

import com.muthukumar.fluency.domain.Spelling
import com.muthukumar.fluency.domain.Srs
import com.muthukumar.fluency.domain.Stage
import com.muthukumar.fluency.domain.Streaks
import com.muthukumar.fluency.domain.TextKit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SrsTest {
    @Test fun correctAnswersPushReviewsOut() {
        var c = Srs.introduce(1, today = 100)
        c = Srs.review(c, correct = true, today = 100)
        assertEquals(1, c.box); assertEquals(101, c.due)
        c = Srs.review(c, correct = true, today = 101)
        assertEquals(2, c.box); assertEquals(103, c.due)
    }

    @Test fun oneSlipComesBackTomorrowButKeepsHalfTheProgress() {
        val c = Srs.review(Srs.known(1, 100), correct = false, today = 110)
        assertEquals(2, c.box); assertEquals(111, c.due); assertEquals(1, c.lapses)
    }

    @Test fun anAnswerMovesAWordOnceADay() {
        val c = Srs.missed(1, today = 100)
        assertEquals(1, c.box); assertEquals(101, c.due)
        assertEquals("right again on the same day", false, Srs.counts(c, correct = true, today = 100))
        assertEquals("wrong again on the same day", false, Srs.counts(c, correct = false, today = 100))
        assertEquals(true, Srs.counts(c, correct = true, today = 101))
    }

    @Test fun stages() {
        assertEquals(Stage.NEW, Srs.stage(0))
        assertEquals(Stage.LEARNING, Srs.stage(2))
        assertEquals(Stage.FAMILIAR, Srs.stage(5))
        assertEquals(Stage.MASTERED, Srs.stage(6))
    }

    @Test fun boxNeverExceedsLast() {
        var c = Srs.introduce(1, 0)
        repeat(20) { c = Srs.review(c, true, 0) }
        assertEquals(Srs.INTERVALS.lastIndex, c.box)
    }
}

class SpellingTest {
    @Test fun distanceCountsASwapAsOne() {
        assertEquals(1, Spelling.distance("recieve", "receive", 2))
        assertEquals(2, Spelling.distance("definatly", "definitely", 2))
        assertEquals(0, Spelling.distance("same", "same", 1))
        assertNull(Spelling.distance("cat", "elephant", 2))
        assertNull(Spelling.distance("abcd", "dcba", 2))
        assertEquals(2, Spelling.distance("", "ab", 2))
    }

    @Test fun baseFormsUndoRegularEndings() {
        fun has(form: String, base: String) = assertEquals("$form → $base", true, base in Spelling.baseForms(form))
        has("parties", "party"); has("stopped", "stop"); has("making", "make"); has("walked", "walk")
        has("boxes", "box"); has("happily", "happy"); has("bigger", "big"); has("nicest", "nice"); has("dogs", "dog")
        assertEquals(emptyList<String>(), Spelling.baseForms("is"))
        assertEquals(false, "glas" in Spelling.baseForms("glass"))
    }
}

class StreakTest {
    @Test fun streakSurvivesUntilMidnight() {
        assertEquals(3, Streaks.current(setOf(7, 8, 9), today = 10))
        assertEquals(4, Streaks.current(setOf(7, 8, 9, 10), today = 10))
        assertEquals(0, Streaks.current(setOf(7, 8), today = 10))
    }

    @Test fun longest() {
        assertEquals(3, Streaks.longest(setOf(1, 2, 3, 7, 8)))
        assertEquals(0, Streaks.longest(emptySet()))
    }
}

class TextKitTest {
    @Test fun gapReplacesWholeWordOnly() {
        assertEquals("I ___ the cake.", TextKit.gap("I ate the cake.", "ate"))
        assertEquals("___ is late.", TextKit.gap("Rain is late.", "rain"))
        assertNull(TextKit.gap("She decided to go.", "decide"))
        assertEquals("The ___ was cold.", TextKit.gap("The cat's food was cold.".replace("cat's food", "water"), "water"))
    }

    @Test fun spokenMatchToleratesOneMiss() {
        val m = TextKit.matchSpoken("I would like a cup of tea.", "I would like cup of tea")
        assertEquals(listOf(true, true, true, false, true, true, true), m)
    }

    @Test fun spokenMatchNormalisesNumbers() {
        assertEquals(listOf(true, true, true), TextKit.matchSpoken("I have two", "i have 2"))
    }

    @Test fun spokenMatchTreatsContractionsAsTheirWords() {
        fun all(target: String, heard: String) = TextKit.matchSpoken(target, heard).all { it }
        assertEquals(true, all("I'm sure it's late.", "I am sure it is late"))
        assertEquals(true, all("They cannot come.", "they can't come"))
        assertEquals(true, all("We will not go.", "we won't go"))
        assertEquals("possessives stay", false, all("My dog's food", "my dog is food"))
    }

    @Test fun oneResultPerWordOnScreenEvenWithHyphensAndDashes() {
        assertEquals(listOf(true, false, true, true), TextKit.matchSpoken("The well-known man left", "the well man left"))
        assertEquals(listOf(true, true, true), TextKit.matchSpoken("Wait — what?", "wait what"))
    }

    @Test fun dictationIgnoresCapitalsAndPunctuationOnly() {
        assertEquals(listOf(true, true, true), TextKit.matchTyped("Where's my hat?", "where’s my hat"))
        assertEquals(listOf(true, true, false), TextKit.matchTyped("It is raining.", "it is rainning"))
        assertEquals(listOf(false, true), TextKit.matchTyped("It's late.", "it is late"))
    }

    @Test fun aSlippedLetterIsATypoUnlessItMakesAnotherWord() {
        assertEquals(TextKit.Typed.RIGHT, TextKit.typed(" Receive ", "receive", emptySet()))
        assertEquals(TextKit.Typed.TYPO, TextKit.typed("recieve", "receive", emptySet()))
        assertEquals(TextKit.Typed.WRONG, TextKit.typed("effect", "affect", setOf("effect")))
        assertEquals("too short to be lenient", TextKit.Typed.WRONG, TextKit.typed("bat", "cat", emptySet()))
        assertEquals(TextKit.Typed.WRONG, TextKit.typed("", "receive", emptySet()))
    }

    @Test fun aMistakeIsCorrectedInOnePlace() {
        fun fix(bad: String, good: String) = TextKit.fix(bad, good)
        assertEquals(TextKit.Fix("She", "work", "works", "in a bank."), fix("She work in a bank.", "She works in a bank."))
        assertEquals("a missing word", TextKit.Fix("I", "", "am", "waiting."), fix("I waiting.", "I am waiting."))
        assertEquals("a word too many", TextKit.Fix("She can", "to", "", "swim."), fix("She can to swim.", "She can swim."))
        assertEquals("the same word twice", TextKit.Fix("He had", "", "had", "lunch."), fix("He had lunch.", "He had had lunch."))
        assertEquals("the first word", TextKit.Fix("", "This", "These", "shoes."), fix("This shoes.", "These shoes."))
        assertNull("too much differs", fix("Walking in, a snake was seen.", "Walking in, I saw a snake."))
    }

    @Test fun fillingWithNoWordLeavesACleanSentence() {
        assertEquals("I went to bed.", TextKit.fill("I went to ___ bed.", "—"))
        assertEquals("Honesty is rare.", TextKit.fill("___ honesty is rare.", "—"))
        assertEquals("I need the key.", TextKit.fill("I need ___ key.", "the"))
    }

    @Test fun shortDefinition() {
        assertEquals("Move fast", TextKit.shortDefinition("move fast; run quickly"))
        assertEquals(
            "Indicating or being or seeming to be limited in duration",
            TextKit.shortDefinition("primarily temporal sense; indicating or being or seeming to be limited in duration"),
        )
    }

    @Test fun spelling() {
        assert(TextKit.sameSpelling(" Receive ", "receive"))
    }
}
