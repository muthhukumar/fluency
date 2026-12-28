package com.muthukumar.fluency.domain

import com.muthukumar.fluency.data.ContentDb
import com.muthukumar.fluency.data.PathQuestion
import com.muthukumar.fluency.data.Phrase
import com.muthukumar.fluency.data.PhraseKind
import com.muthukumar.fluency.data.Progress
import com.muthukumar.fluency.data.QuestionKind
import com.muthukumar.fluency.data.Sentence
import com.muthukumar.fluency.data.SoundPair
import com.muthukumar.fluency.data.Topic
import com.muthukumar.fluency.data.Word
import kotlin.math.roundToInt
import kotlin.random.Random

/** What each answer trains. Every skill has its own rating, so practice gets harder where the learner is stronger. */
enum class Skill(val label: String) {
    VOCABULARY("Vocabulary"),
    GRAMMAR("Grammar"),
    LISTENING("Listening & spelling"),
    SENTENCES("Sentence building"),
    SPEAKING("Speaking"),
    PHRASES("Idioms & phrasal verbs"),
}

enum class ChoiceKind { WORD_TO_MEANING, MEANING_TO_WORD, FILL_GAP, TOPIC_GAP, TOPIC_PICK, TOPIC_ERROR, PHRASE_MEANING, PHRASE_GAP }

/** One screen of a lesson. */
sealed interface Step {
    val key: String

    /** A word the learner asked to learn, shown before it is tested (flip card). */
    data class Intro(val word: Word, override val key: String = "intro-${word.id}") : Step

    sealed interface Question : Step {
        val skill: Skill
        /** What is being asked (see [ItemIds]), so it isn't asked again while something new is left. */
        val itemId: Int
        /** Level 1 to 6 of what is being asked. */
        val level: Int
        /** How many answers there were to pick from; 0 when the learner makes the answer. */
        val choices: Int get() = 0
        /** False when the learner judges the answer, which says too little to move a rating. */
        val rated: Boolean get() = true
    }

    data class Choice(
        val kind: ChoiceKind,
        val title: String,
        /** Main text: a word, a phrase, a definition or a sentence containing [TextKit.GAP]. */
        val headline: String,
        val options: List<String>,
        val answer: String,
        override val skill: Skill,
        override val itemId: Int,
        override val level: Int,
        val chip: String? = null,
        val explain: String? = null,
        /** The rule behind a path question, shown after a wrong answer. */
        val topic: Topic? = null,
        /** The word or phrase behind the question, shown after a wrong answer. */
        val word: Word? = null,
        /** Spoken after answering. */
        val speak: String? = null,
        override val key: String,
    ) : Question {
        override val choices get() = options.size
    }

    /** Hear a word, type it. Words that sound the same ([alsoRight]) count too. */
    data class Spell(val word: Word, val alsoRight: Set<String>, override val key: String) : Question {
        override val skill get() = Skill.LISTENING
        override val itemId get() = word.id
        override val level get() = word.level
    }

    /** Read a meaning, type the word. [neighbours] are real words one letter away, which are not typos. */
    data class Recall(val word: Word, val gapped: String?, val neighbours: Set<String>, override val key: String) : Question {
        override val skill get() = Skill.VOCABULARY
        override val itemId get() = word.id
        override val level get() = word.level
    }

    sealed interface OnSentence : Question {
        val sentence: Sentence
        override val itemId get() = ItemIds.SENTENCE + sentence.id
        override val level get() = sentence.level
    }

    data class Build(override val sentence: Sentence, val shuffled: List<String>, override val key: String) : OnSentence {
        override val skill get() = Skill.SENTENCES
    }

    /** Hear a sentence, type all of it. */
    data class Dictate(override val sentence: Sentence, override val key: String) : OnSentence {
        override val skill get() = Skill.LISTENING
    }

    data class Speak(override val sentence: Sentence, override val key: String) : OnSentence {
        override val skill get() = Skill.SPEAKING
    }

    /** Listen, record yourself, play both. */
    data class Shadow(override val sentence: Sentence, override val key: String) : OnSentence {
        override val skill get() = Skill.SPEAKING
        override val rated get() = false
    }

    /** Which of two words that differ in one sound was it? */
    data class Sound(val pair: SoundPair, val playFirst: Boolean, override val level: Int, override val key: String) : Question {
        override val skill get() = Skill.LISTENING
        override val itemId get() = ItemIds.SOUND + pair.id
        override val choices get() = 2
        val said get() = if (playFirst) pair.a else pair.b
    }
}

enum class LessonType(val title: String, val subtitle: String) {
    CHECK("Level check", "One question per topic, to find your gaps"),
    LESSON("Lesson", "Your gaps, with new questions until they close"),
    TEST("Level test", "Pass it to open the next level"),
    REVIEW("Review", "Words and phrases you missed before"),
    VOCAB("Word quiz", "New words, harder as you go"),
    RECALL("Type the word", "From the meaning, without choices"),
    GRAMMAR("Grammar", "The topics you know least"),
    CONFUSABLES("Confusing words", "affect/effect, lend/borrow…"),
    IDIOMS("Idioms", "Sound natural, like a native"),
    PHRASAL("Phrasal verbs", "give up, figure out, put off…"),
    SPELL("Listen & spell", "Hear a word, type it"),
    DICTATION("Dictation", "Hear a sentence, type all of it"),
    SOUNDS("Similar sounds", "vine or wine? ship or sheep?"),
    BUILD("Sentence builder", "Put the words in order"),
    SPEAK("Speak", "Read aloud, get instant feedback"),
    SHADOW("Say it like this", "Record yourself and compare"),
}

/** Which lesson to build: [level] for the path, [topic] for one of its topics. */
data class LessonRequest(val type: LessonType, val level: Int? = null, val topic: Int? = null)

data class Lesson(val type: LessonType, val steps: List<Step>, val level: Int? = null, val topic: Topic? = null) {
    /** A check finds gaps and a test measures: a miss in them is explained, but not asked about again. */
    val retries get() = type != LessonType.CHECK && type != LessonType.TEST
}

/**
 * Builds one lesson from the bundled content and everything the learner has answered. Always prefers what was
 * never asked before; when that runs out, what was answered wrong, and only then what was right longest ago.
 */
class LessonBuilder(private val db: ContentDb, private val progress: Progress, private val random: Random = Random.Default) {
    private var n = 0
    private fun key(prefix: String) = "$prefix-${n++}"

    /** Items already in this lesson. */
    private val used = HashSet<Int>()
    private val age by lazy { HashMap<Int, Int>().also { m -> progress.seen.keys.forEachIndexed { i, id -> m[id] = i } } }
    private val topics by lazy { db.topics.associateBy { it.id } }

    fun build(request: LessonRequest): Lesson? {
        val level = request.level ?: progress.path.current?.level?.number ?: 1
        val steps: List<Step> = when (request.type) {
            LessonType.CHECK -> check(level)
            LessonType.LESSON -> lesson(level)
            LessonType.TEST -> test(level)
            LessonType.REVIEW -> review(REVIEWS)
            LessonType.VOCAB -> ramp(Skill.VOCABULARY, ROUND).mapNotNull { l -> newWord(l)?.let(::wordQuestion) }
            LessonType.RECALL -> ramp(Skill.VOCABULARY, ROUND).mapNotNull { l -> newWord(l, 4..12)?.let(::recall) }
            LessonType.GRAMMAR -> request.topic?.let { topicRound(it) } ?: weakestTopics(ROUND)
            LessonType.CONFUSABLES -> CONFUSING.flatMap { topicRound(it, 4) }
            LessonType.IDIOMS -> phraseRound(PhraseKind.IDIOM)
            LessonType.PHRASAL -> phraseRound(PhraseKind.PHRASAL)
            LessonType.SPELL -> ramp(Skill.LISTENING, ROUND).mapNotNull { l -> newWord(l, 4..12)?.let(::spell) }
            LessonType.DICTATION -> ramp(Skill.LISTENING, 6).mapNotNull { l -> newSentence(l)?.let(::dictate) }
            LessonType.SOUNDS -> List(ROUND) { newSound() }.filterNotNull()
            LessonType.BUILD -> ramp(Skill.SENTENCES, 8).mapNotNull { l -> newSentence(l)?.let(::build) }
            LessonType.SPEAK -> ramp(Skill.SPEAKING, 6).mapNotNull { l -> newSentence(l)?.let { Step.Speak(it, key("speak")) } }
            LessonType.SHADOW -> ramp(Skill.SPEAKING, 5).mapNotNull { l -> newSentence(l)?.let { Step.Shadow(it, key("shadow")) } }
        }
        return Lesson(request.type, steps, level, request.topic?.let(topics::get)).takeIf { steps.isNotEmpty() }
    }

    /**
     * What to ask after [step] was answered wrong, so the learner can show that the explanation landed. For a rule
     * that is a new question on the same topic, never the one whose answer was just shown.
     */
    fun again(step: Step.Question): Step.Question? = when (step) {
        is Step.Choice -> when {
            step.topic != null -> newQuestion(step.topic.id, at = 0.3)
            step.word != null -> wordQuestion(step.word, not = step.kind)
            else -> phraseQuestion(step.itemId - ItemIds.PHRASE, gap = step.kind != ChoiceKind.PHRASE_GAP)
        }
        is Step.Recall -> step.copy(key = key("recall"))
        is Step.Spell -> step.copy(key = key("spell"))
        is Step.Build -> newSentence(step.level)?.let(::build)
        is Step.Dictate -> newSentence(step.level)?.let(::dictate)
        is Step.Speak -> step.copy(key = key("speak"))
        is Step.Shadow -> step.copy(key = key("shadow"))
        is Step.Sound -> newSound(step.pair.contrast)
    }

    // ------------------------------------------------------------------ the path

    /** One question for every topic of the level that was never asked, and a few of its words. */
    private fun check(level: Int): List<Step> {
        val path = progress.path.of(level) ?: return emptyList()
        return spread(path.untested.mapNotNull { newQuestion(it.topic.id, at = 0.5) }, newWords(level, WORDS_IN_TEST).map(::wordQuestion))
    }

    /** The hardest unseen question of every topic, topped up to [TEST_QUESTIONS] from the least practised ones, plus words. */
    private fun test(level: Int): List<Step> {
        val path = progress.path.of(level) ?: return emptyList()
        val once = path.topics.sortedBy { it.state }
        val twice = (once + once).take(maxOf(TEST_QUESTIONS, once.size))
        val questions = twice.mapNotNull { newQuestion(it.topic.id, at = 1.0) }.shuffled(random)
        return spread(questions, newWords(level, WORDS_IN_TEST).map(::wordQuestion))
    }

    /** Up to three topics in turns, each from easier to harder, between what is due and a few new words. */
    private fun lesson(level: Int): List<Step> {
        val focus = progress.path.focus(level, 3)
        val rounds = if (focus.size < 3) 4 else 3
        val main = (0 until rounds).flatMap { r -> focus.mapNotNull { newQuestion(it.topic.id, at = r / (rounds - 1.0) * 0.8) } }
        val fading = progress.path.fading(level, progress.today, FADING_IN_LESSON).filter { f -> focus.none { it.topic.id == f.topic.id } }
            .mapNotNull { newQuestion(it.topic.id, at = 0.6) }
        val sentence = newSentence(level)?.let { if (random.nextBoolean()) build(it) else dictate(it) }
        val extras = review(REVIEWS_IN_LESSON) + newWords(level, NEW_WORDS).map(::wordQuestion) + fading + listOfNotNull(sentence)
        // Words to learn first: their cards come before anything asks about them.
        val (cards, asked) = extras.partition { it is Step.Intro }
        return cards + spread(main, asked)
    }

    /** What the learner missed before and is due again, after any words they asked to learn. */
    private fun review(count: Int): List<Step> {
        val waiting = progress.waiting.take(minOf(count, 3))
        val due = progress.due.take(count - waiting.size)
        val words = db.words((waiting + due).map { it.id }.filter(ItemIds::isWord)).associateBy { it.id }
        val cards = waiting.mapNotNull { words[it.id] }.map { Step.Intro(it) }
        val asked = (waiting + due).mapNotNull { card ->
            val word = words[card.id]
            if (word != null) reviewQuestion(word, card) else phraseQuestion(card.id - ItemIds.PHRASE, gap = card.reps % 2 == 0)
        }
        used += (waiting + due).map { it.id }
        return cards + asked
    }

    // ------------------------------------------------------------------ practice rounds

    /** Levels for a round of [count], easiest first: a warm-up, the learner's own level, then a stretch above it. */
    private fun ramp(skill: Skill, count: Int): List<Int> {
        val own = progress.ratings[skill]?.now?.level?.number ?: progress.path.current?.level?.number ?: 1
        val easy = count / 5
        val hard = count * 3 / 10
        return (List(easy) { own - 1 } + List(count - easy - hard) { own } + List(hard) { own + 1 }).map { it.coerceIn(1, 6) }
    }

    private fun topicRound(topicId: Int, count: Int = ROUND) = List(count) { i -> newQuestion(topicId, at = i / (count - 1.0)) }.filterNotNull()

    /** The least known topic at each step of the ramp. */
    private fun weakestTopics(count: Int): List<Step> {
        val asked = HashSet<Int>()
        return ramp(Skill.GRAMMAR, count).mapNotNull { level ->
            val topic = progress.path.of(level)?.topics.orEmpty().filter { it.topic.id !in asked }
                .minWithOrNull(compareBy({ it.state }, { it.lastAsked })) ?: return@mapNotNull null
            asked += topic.topic.id
            newQuestion(topic.topic.id, at = 0.5)
        }
    }

    private fun phraseRound(kind: PhraseKind): List<Step> {
        val byLevel = db.phrases(kind).groupBy({ it.level }, { ItemIds.PHRASE + it.id })
        return ramp(Skill.PHRASES, ROUND).mapIndexedNotNull { i, level ->
            fresh(near(byLevel, level).shuffled(random))?.let { phraseQuestion(it - ItemIds.PHRASE, gap = i % 2 == 1) }
        }
    }

    // ------------------------------------------------------------------ picking what was never asked

    /** The next of [ids] nobody has asked: failing that, one answered wrong, then the one answered right longest ago. */
    private fun fresh(ids: List<Int>): Int? {
        val left = ids.filter { it !in used }
        val pick = left.firstOrNull { it !in progress.seen }
            ?: left.minWithOrNull(compareBy({ progress.seen[it] == true }, { age[it] ?: 0 }))
        return pick?.also { used += it }
    }

    /** The IDs of [level], or of the nearest level that still has something new. */
    private fun near(byLevel: Map<Int, List<Int>>, level: Int): List<Int> =
        byLevel.keys.sortedBy { kotlin.math.abs(it - level) }.mapNotNull(byLevel::get)
            .let { all -> all.firstOrNull { ids -> ids.any { it !in used && it !in progress.seen } } ?: all.firstOrNull() }.orEmpty()

    /** A question of the topic, [at] 0 the easiest one left and 1 the hardest. */
    private fun newQuestion(topicId: Int, at: Double): Step.Choice? {
        val ids = db.questionIds[topicId].orEmpty().map { ItemIds.QUESTION + it }
        val open = ids.filter { it !in used && it !in progress.seen }
        val id = if (open.isEmpty()) fresh(ids) else open[(at * open.lastIndex).roundToInt()].also { used += it }
        val question = db.question((id ?: return null) - ItemIds.QUESTION) ?: return null
        return topics[topicId]?.let { ask(question, it) }
    }

    private fun newWord(level: Int, length: IntRange = 1..40): Word? = newWords(level, 1, length).firstOrNull()

    private fun newWords(level: Int, count: Int, length: IntRange = 1..40): List<Word> {
        val out = ArrayList<Word>(count)
        val ids = near(db.wordIds, level).shuffled(random)
        while (out.size < count) {
            // Words already in review come back on their own day, not as something new.
            val word = db.word(fresh(ids.filter { it !in progress.cards }) ?: break) ?: continue
            if (word.word.length in length) out += word
        }
        return out
    }

    private fun newSentence(level: Int): Sentence? =
        fresh(near(db.sentenceIds, level).map { ItemIds.SENTENCE + it }.shuffled(random))?.let { db.sentence(it - ItemIds.SENTENCE) }

    /** A pair for [contrast], or for the sound the learner mishears most. */
    private fun newSound(contrast: String? = null): Step.Sound? {
        val groups = db.soundPairs.groupBy { it.contrast }
        // A contrast is done once every one of its pairs was heard right.
        val open = groups.filterValues { pairs -> pairs.any { progress.seen[ItemIds.SOUND + it.id] != true && ItemIds.SOUND + it.id !in used } }
        val wanted = contrast ?: open.ifEmpty { groups }.keys.shuffled(random).maxByOrNull { c ->
            val heard = groups.getValue(c).mapNotNull { progress.seen[ItemIds.SOUND + it.id] }
            val inLesson = groups.getValue(c).count { ItemIds.SOUND + it.id in used }
            // Unheard contrasts count as half known.
            (heard.count { !it } + 1.0) / (heard.size + 2.0) - inLesson
        } ?: return null
        val pairs = groups[wanted].orEmpty()
        val id = fresh(pairs.map { ItemIds.SOUND + it.id }.shuffled(random)) ?: return null
        val level = progress.ratings[Skill.LISTENING]?.now?.level?.number ?: 2
        return Step.Sound(pairs.first { ItemIds.SOUND + it.id == id }, random.nextBoolean(), level, key("sound"))
    }

    // ------------------------------------------------------------------ question makers

    private fun ask(q: PathQuestion, topic: Topic): Step.Choice = when (q.kind) {
        QuestionKind.GAP -> topicChoice(q, topic, ChoiceKind.TOPIC_GAP, "Complete the sentence", q.options.shuffled(random), TextKit.fill(q.prompt, q.answer))
        QuestionKind.PICK -> topicChoice(q, topic, ChoiceKind.TOPIC_PICK, "Which sentence is right?", q.options.shuffled(random), q.answer)
        QuestionKind.ERROR -> topicChoice(q, topic, ChoiceKind.TOPIC_ERROR, "Which part is wrong?", q.options, q.note.lineSequence().first())
    }

    private fun topicChoice(q: PathQuestion, topic: Topic, kind: ChoiceKind, title: String, options: List<String>, right: String) = Step.Choice(
        kind, title, q.prompt, options, q.answer, Skill.GRAMMAR, ItemIds.QUESTION + q.id, topic.level,
        explain = q.note.ifBlank { null }, topic = topic, speak = right, key = key("topic"),
    )

    /** Missed words come back in a harder form each time: pick it, then type it from its meaning or its sound. */
    private fun reviewQuestion(w: Word, card: Card): Step.Question = when {
        card.box >= 2 && w.word.length in 4..12 -> if (card.reps % 2 == 0) recall(w) else spell(w)
        else -> wordQuestion(w, not = if (card.reps % 2 == 0) ChoiceKind.WORD_TO_MEANING else ChoiceKind.MEANING_TO_WORD)
    }

    private fun wordQuestion(w: Word): Step.Choice = wordQuestion(w, not = null)

    private fun wordQuestion(w: Word, not: ChoiceKind?): Step.Choice =
        listOf(ChoiceKind.WORD_TO_MEANING, ChoiceKind.MEANING_TO_WORD, ChoiceKind.FILL_GAP).filter { it != not }.shuffled(random)
            .firstNotNullOfOrNull { kind ->
                when (kind) {
                    ChoiceKind.WORD_TO_MEANING -> wordToMeaning(w)
                    ChoiceKind.MEANING_TO_WORD -> meaningToWord(w)
                    else -> fillGap(w)
                }
            } ?: wordToMeaning(w)

    private fun wordToMeaning(w: Word): Step.Choice {
        val answer = TextKit.shortDefinition(w.definition)
        val wrong = db.distractors(w, 3, related = true).map { TextKit.shortDefinition(it.definition) }
        return wordChoice(w, ChoiceKind.WORD_TO_MEANING, "What does this word mean?", w.word, wrong, answer, speak = w.word)
    }

    private fun meaningToWord(w: Word): Step.Choice {
        val wrong = db.distractors(w, 3, related = true).map { it.word }
        return wordChoice(w, ChoiceKind.MEANING_TO_WORD, "Which word matches?", TextKit.shortDefinition(w.definition, 140), wrong, w.word, speak = w.word)
    }

    private fun fillGap(w: Word): Step.Choice? {
        val (gapped, sentence) = gapFor(w) ?: return null
        val wrong = db.distractors(w, 3, related = false).map { it.word }
        return wordChoice(w, ChoiceKind.FILL_GAP, "Complete the sentence", gapped, wrong, w.word, speak = sentence)
    }

    private fun wordChoice(w: Word, kind: ChoiceKind, title: String, headline: String, wrong: List<String>, answer: String, speak: String) = Step.Choice(
        kind, title, headline, (wrong + answer).distinct().shuffled(random), answer, Skill.VOCABULARY, w.id, w.level,
        chip = w.pos.takeIf { kind != ChoiceKind.FILL_GAP }, word = w, speak = speak, key = key("word"),
    )

    private fun gapFor(w: Word): Pair<String, String>? = w.sentences.shuffled(random)
        .firstNotNullOfOrNull { s -> TextKit.gap(s, w.word)?.let { it to s } }

    private fun recall(w: Word) = Step.Recall(w, gapFor(w)?.first, db.neighbours(w.word.lowercase()), key("recall"))

    private fun spell(w: Word) = Step.Spell(w, db.soundAlikes(w).toSet(), key("spell"))

    private fun build(s: Sentence): Step.Build {
        val tiles = TextKit.tiles(s.text)
        var shuffled = tiles.shuffled(random)
        repeat(5) { if (shuffled == tiles) shuffled = tiles.shuffled(random) }
        return Step.Build(s, shuffled, key("build"))
    }

    private fun dictate(s: Sentence) = Step.Dictate(s, key("dictate"))

    private val phrases by lazy { db.phrases().associateBy { it.id } }

    /** With [gap], the phrase is missing from its example; only possible when the example uses it exactly as listed. */
    private fun phraseQuestion(id: Int, gap: Boolean): Step.Choice? {
        val p = phrases[id] ?: return null
        val others = phrases.values.filter { it.kind == p.kind && it.id != p.id && it.meaning != p.meaning }.shuffled(random)
        val gapped = TextKit.gap(p.example, p.phrase)
        val alike = others.filter { it.phrase.count(' '::equals) == p.phrase.count(' '::equals) }.take(3)
        val asGap = gap && gapped != null && alike.size == 3
        val name = if (p.kind == PhraseKind.IDIOM) "idiom" else "phrasal verb"
        val options = if (asGap) alike.map { it.phrase } + p.phrase else others.take(3).map { it.meaning.cap() } + p.meaning.cap()
        return Step.Choice(
            if (asGap) ChoiceKind.PHRASE_GAP else ChoiceKind.PHRASE_MEANING,
            if (asGap) "Complete the sentence" else "What does this $name mean?",
            if (asGap) gapped!! else p.phrase,
            options.shuffled(random), if (asGap) p.phrase else p.meaning.cap(), Skill.PHRASES, ItemIds.PHRASE + p.id, p.level,
            explain = if (asGap) "${p.phrase}: ${p.meaning}" else p.example, speak = p.example, key = key("phrase"),
        )
    }

    private fun String.cap() = replaceFirstChar { it.uppercase() }

    /** Puts [extras] evenly between the steps of [main], so one kind of question never comes in a block. */
    private fun spread(main: List<Step>, extras: List<Step>): List<Step> {
        if (extras.isEmpty()) return main
        val mixed = extras.shuffled(random)
        val out = ArrayList<Step>(main.size + mixed.size)
        var next = 0
        main.forEachIndexed { i, step ->
            out += step
            while (next < mixed.size && (next + 1) * main.size <= (i + 1) * mixed.size) out += mixed[next++]
        }
        while (next < mixed.size) out += mixed[next++]
        return out
    }

    companion object {
        const val ROUND = 10
        const val REVIEWS = 15
        private const val REVIEWS_IN_LESSON = 6
        private const val FADING_IN_LESSON = 4
        private const val NEW_WORDS = 4
        private const val WORDS_IN_TEST = 6
        private const val TEST_QUESTIONS = 20
        /** Topics about pairs that get mixed up: lend/borrow, affect/effect, economic/economical. */
        val CONFUSING = listOf(317, 414, 604)
    }
}
