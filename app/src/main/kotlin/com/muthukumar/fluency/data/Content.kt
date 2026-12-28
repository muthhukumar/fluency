package com.muthukumar.fluency.data

/** A word to learn, with one meaning and sentences that use it in that meaning. */
data class Word(
    val id: Int,
    val word: String,
    val ipa: String?,
    val ipaGb: String?,
    val level: Int,
    val pos: String,
    val definition: String,
    val example: String,
    /** Natural example sentences (Tatoeba). */
    val sentences: List<String>,
    /** WordNet's subject area of this meaning ("noun.food"); empty for words outside the learning list. */
    val topic: String = "",
    val synonyms: List<String> = emptyList(),
)

/** One meaning of a dictionary word. */
data class Sense(
    val pos: String,
    val definition: String,
    val examples: List<String>,
    val synonyms: List<String>,
    val antonyms: List<String>,
)

/** Full dictionary entry: every meaning, plus learning data when the word is on the list. */
data class Entry(
    val id: Int,
    val word: String,
    val ipa: String?,
    val ipaGb: String?,
    val level: Int?,
    val senses: List<Sense>,
    val sentences: List<String>,
)

/** A search hit in the dictionary. */
data class EntryHit(val id: Int, val word: String, val pos: String, val definition: String, val level: Int?)

/** What a search found. [guessed] when nothing matched and these are words with a similar spelling. */
data class SearchResult(val hits: List<EntryHit>, val guessed: Boolean = false)

/** Two words that differ in one sound, such as "vine" and "wine". */
data class SoundPair(val id: Int, val contrast: String, val a: String, val b: String, val ipaA: String, val ipaB: String)

enum class PhraseKind { IDIOM, PHRASAL }

data class Phrase(val id: Int, val kind: PhraseKind, val phrase: String, val level: Int, val meaning: String, val example: String)

/** One stop on the path: a rule, with an example that follows it and one that breaks it. */
data class Topic(val id: Int, val level: Int, val title: String, val rule: String, val good: String, val bad: String)

enum class QuestionKind {
    /** A sentence with a `___` gap. */
    GAP,
    /** Several versions of a sentence, one of them right. */
    PICK,
    /** One sentence in parts, one of them wrong. */
    ERROR,
}

data class PathQuestion(
    val id: Int,
    val topicId: Int,
    val kind: QuestionKind,
    val prompt: String,
    val answer: String,
    val options: List<String>,
    /** Why; for [QuestionKind.ERROR] the first line is the corrected sentence. */
    val note: String,
)

data class Tip(val title: String, val body: String)

data class Sentence(val id: Int, val text: String, val level: Int)

/** The six levels of the European framework, from first words to mastery. */
enum class Level(val number: Int, val title: String) {
    A1(1, "Beginner"),
    A2(2, "Elementary"),
    B1(3, "Intermediate"),
    B2(4, "Upper-intermediate"),
    C1(5, "Advanced"),
    C2(6, "Mastery");

    companion object {
        fun of(n: Int) = entries[(n - 1).coerceIn(entries.indices)]
    }
}
