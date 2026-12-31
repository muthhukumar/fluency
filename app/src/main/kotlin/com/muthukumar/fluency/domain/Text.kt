package com.muthukumar.fluency.domain

/** Text helpers for exercises. Pure functions so they can be unit-tested. */
object TextKit {
    const val GAP = "___"
    /** The option for "no word belongs in the gap". */
    const val NO_WORD = "—"

    /**
     * Replaces the first whole-word occurrence of [word] in [sentence] with a gap.
     * Returns null when the exact form isn't there (e.g. "decided" for "decide"), because
     * the options would no longer fit the gap.
     */
    fun gap(sentence: String, word: String): String? {
        val re = Regex("(?<![A-Za-z'])${Regex.escape(word)}(?![A-Za-z'])", RegexOption.IGNORE_CASE)
        val m = re.find(sentence) ?: return null
        return sentence.substring(0, m.range.first) + GAP + sentence.substring(m.range.last + 1)
    }

    /** [prompt] with [answer] in its gap; "—" means nothing belongs there. */
    fun fill(prompt: String, answer: String): String {
        if (answer != NO_WORD) return prompt.replace(GAP, answer)
        return prompt.replace(GAP, "").replace(Regex(" {2,}"), " ").replace(Regex(" ([.,?!])"), "$1").trim()
            .replaceFirstChar { it.uppercase() }
    }

    /** Lower-case words without punctuation: "Don't stop!" → [don't, stop]. */
    fun words(text: String): List<String> =
        Regex("[A-Za-z0-9']+").findAll(text.replace('’', '\'')).map { it.value.lowercase().trim('\'') }
            .filter { it.isNotEmpty() }.toList()

    /** A sentence with a mistake and its correction: [wrong] goes, [right] comes in its place. Either can be empty. */
    data class Fix(val before: String, val wrong: String, val right: String, val after: String)

    /** Corrects [bad] into [good] in one place, or null when they differ too much to read as one sentence. */
    fun fix(bad: String, good: String): Fix? {
        val a = tiles(bad)
        val b = tiles(good)
        val shorter = minOf(a.size, b.size)
        val start = (0 until shorter).firstOrNull { a[it] != b[it] } ?: shorter
        val end = (0 until shorter - start).firstOrNull { a[a.lastIndex - it] != b[b.lastIndex - it] } ?: (shorter - start)
        val wrong = a.subList(start, a.size - end)
        val right = b.subList(start, b.size - end)
        if (wrong.size + right.size > MAX_FIX) return null
        fun List<String>.text() = joinToString(" ")
        return Fix(a.take(start).text(), wrong.text(), right.text(), a.takeLast(end).text())
    }

    /** Words struck out and written in, together, that a corrected sentence can carry. */
    private const val MAX_FIX = 4

    /** Tiles for the sentence builder: the sentence split on spaces, punctuation kept. */
    fun tiles(sentence: String): List<String> = sentence.trim().split(Regex("\\s+"))

    /**
     * Which of the [tiles] of [target] were heard in [heard], so one misrecognised word doesn't fail the whole
     * sentence. "I'm" and "I am" sound right either way, and so do "2" and "two".
     */
    fun matchSpoken(target: String, heard: String): List<Boolean> = matchTiles(target, heard) { w -> words(w).flatMap(::spoken) }

    /** Which of the [tiles] of [target] were typed in [typed], ignoring capitals and punctuation. */
    fun matchTyped(target: String, typed: String): List<Boolean> = matchTiles(target, typed, ::words)

    private fun matchTiles(target: String, said: String, split: (String) -> List<String>): List<Boolean> {
        val parts = tiles(target).map(split)
        val hits = align(parts.flatten(), split(said))
        var from = 0
        // A tile such as "well-known" is several words, and a lone dash is none.
        return parts.map { p -> hits.subList(from, from + p.size).all { it }.also { from += p.size } }
    }

    /** Which words of [t] are in [h] in the same order (longest common subsequence). */
    private fun align(t: List<String>, h: List<String>): List<Boolean> {
        val dp = Array(t.size + 1) { IntArray(h.size + 1) }
        for (i in t.indices.reversed()) for (j in h.indices.reversed()) {
            dp[i][j] = if (t[i] == h[j]) dp[i + 1][j + 1] + 1 else maxOf(dp[i + 1][j], dp[i][j + 1])
        }
        val hit = BooleanArray(t.size)
        var i = 0
        var j = 0
        while (i < t.size && j < h.size) {
            when {
                t[i] == h[j] -> { hit[i] = true; i++; j++ }
                dp[i + 1][j] >= dp[i][j + 1] -> i++
                else -> j++
            }
        }
        return hit.toList()
    }

    private val NUMBERS = mapOf(
        "0" to "zero", "1" to "one", "2" to "two", "3" to "three", "4" to "four", "5" to "five",
        "6" to "six", "7" to "seven", "8" to "eight", "9" to "nine", "10" to "ten",
    )

    /** A word as it is said, written out: contractions become the words they stand for. */
    private fun spoken(w: String): List<String> = when (w) {
        "ok" -> listOf("okay")
        "mr" -> listOf("mister")
        "mrs" -> listOf("missus")
        "can't", "cannot" -> listOf("can", "not")
        "won't" -> listOf("will", "not")
        "let's" -> listOf("let", "us")
        "gonna" -> listOf("going", "to")
        "wanna" -> listOf("want", "to")
        else -> SHORT.firstNotNullOfOrNull { (end, full) -> if (w.endsWith(end) && w.length > end.length) listOf(w.dropLast(end.length), full) else null }
            ?: if (w.endsWith("'s") && w.dropLast(2) in BEFORE_IS) listOf(w.dropLast(2), "is") else listOf(NUMBERS[w] ?: w)
    }

    private val SHORT = listOf("n't" to "not", "'m" to "am", "'re" to "are", "'ve" to "have", "'ll" to "will", "'d" to "would")
    /** Words after which 's is "is"; anywhere else it says whose. */
    private val BEFORE_IS = setOf("he", "she", "it", "that", "there", "here", "what", "where", "who", "how", "when")

    /** Spelling check ignoring case and surrounding spaces. */
    fun sameSpelling(a: String, b: String) = a.trim().equals(b.trim(), ignoreCase = true)

    /** How a typed word compares with the one that was asked for. */
    enum class Typed { RIGHT, TYPO, WRONG }

    /** One slipped letter in a longer word is a typo, unless it makes another real word (one of [neighbours]). */
    fun typed(text: String, word: String, neighbours: Set<String>): Typed {
        val t = text.trim().lowercase()
        val w = word.lowercase()
        return when {
            t == w -> Typed.RIGHT
            w.length >= 5 && t !in neighbours && Spelling.distance(t, w, max = 1) != null -> Typed.TYPO
            else -> Typed.WRONG
        }
    }

    /** Short, display-friendly definition: first real clause, capitalised. */
    fun shortDefinition(def: String, max: Int = 90): String {
        // WordNet sometimes puts a usage label first: "primarily temporal sense; indicating ...".
        // That label is not a meaning, so skip it and use the definition after it.
        val label = Regex("^primarily\\s+\\w+\\s+sense$", RegexOption.IGNORE_CASE)
        val clauses = def.split(';').map { it.trim() }.filter { it.isNotEmpty() }
        var d = clauses.firstOrNull { !label.matches(it) } ?: def.trim()
        if (d.length > max) d = d.take(max).substringBeforeLast(' ') + "…"
        return d.replaceFirstChar { it.uppercase() }
    }
}
