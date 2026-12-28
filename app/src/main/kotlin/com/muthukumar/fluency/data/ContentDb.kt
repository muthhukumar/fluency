package com.muthukumar.fluency.data

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import com.muthukumar.fluency.domain.ItemIds
import com.muthukumar.fluency.domain.Spelling
import org.json.JSONArray
import java.io.File

/**
 * The bundled, read-only English content (dictionary, learning words, sentences,
 * lessons). Shipped as `assets/english.db` and copied to app storage on first use or
 * after an app update, so it works completely offline.
 */
class ContentDb private constructor(private val db: SQLiteDatabase) {

    // ------------------------------------------------------------------ learning words

    fun word(id: Int): Word? = words(listOf(id)).firstOrNull()

    /** Any dictionary word can be learned; words outside the learning list use their first meaning. */
    fun words(ids: Collection<Int>): List<Word> {
        if (ids.isEmpty()) return emptyList()
        val byId = ids.chunked(500).flatMap { chunk ->
            db.rawQuery("$ANY_WORD WHERE w.id IN (${chunk.joinToString(",")})", null).use { it.all { toWord() } }
        }.associateBy { it.id }
        return ids.mapNotNull { byId[it] }
    }

    /** The learning words of every level, most frequent first. */
    val wordIds: Map<Int, List<Int>> by lazy {
        db.rawQuery("SELECT level, word_id FROM learn ORDER BY level, rank", null).idsByGroup()
    }

    /** The most frequent word from [level] up that isn't in [exclude]. */
    fun newWord(level: Int, exclude: Set<Int>): Word? =
        wordIds.filterKeys { it >= level }.values.asSequence().flatten().firstOrNull { it !in exclude }?.let(::word)

    /**
     * Wrong answers for [word]: same part of speech, never a synonym. With [related] they come from the same
     * subject area, so the learner has to know the word and not just its rough field; without it they come
     * from other areas, so only one of them fits a sentence.
     */
    fun distractors(word: Word, count: Int, related: Boolean): List<Word> {
        fun pick(where: String, args: Array<String>) = db.rawQuery(
            "$LEARN_WORD WHERE $where AND l.word_id != ${word.id} ORDER BY (l.topic = ?) ${if (related) "DESC" else "ASC"}, RANDOM() LIMIT ${count * 3}",
            args + word.topic,
        ).use { it.all { toWord() } }.filter { other ->
            !other.word.equals(word.word, true) && other.definition != word.definition &&
                word.synonyms.none { it.equals(other.word, true) } && other.synonyms.none { it.equals(word.word, true) }
        }
        val near = arrayOf((word.level - 1).toString(), (word.level + 1).toString())
        val same = pick("l.level BETWEEN ? AND ? AND l.pos = ?", near + word.pos)
        // Prepositions and the like have no learning words of their own kind.
        val pool = if (same.size >= count) same else same + pick("l.level BETWEEN ? AND ?", near)
        return pool.distinctBy { it.word }.distinctBy { it.definition }.take(count)
    }

    /** A stable word for each day, from [level]. */
    fun wordOfTheDay(epochDay: Long, level: Int): Word? {
        val ids = wordIds[level]?.takeIf { it.isNotEmpty() } ?: return null
        return word(ids[((epochDay * 7919L) % ids.size).toInt()])
    }

    /** Other words that sound exactly like [word] ("bare" for "bear"), including other spellings ("colour"). */
    fun soundAlikes(word: Word): List<String> {
        val ipa = word.ipa ?: return emptyList()
        return db.rawQuery("SELECT word FROM word WHERE ipa = ? AND ipa IS NOT NULL AND rank IS NOT NULL AND id != ?", arrayOf(ipa, word.id.toString()))
            .use { it.all { getString(0) } }
    }

    // ------------------------------------------------------------------ dictionary

    /**
     * Words that start with [query], after an exact match and the base form it may come from ("walked" → "walk").
     * When nothing matches, words spelled almost like it.
     */
    fun search(query: String, limit: Int = 60): SearchResult {
        val q = query.trim().lowercase().replace('’', '\'')
        if (q.isEmpty()) return SearchResult(emptyList())
        val first = lookupIds(q)
        val rest = db.rawQuery(
            "$HIT WHERE w.lower >= ? AND w.lower < ? ORDER BY w.rank IS NULL, w.rank, length(w.word), w.word LIMIT $limit",
            arrayOf(q, q + "\uFFFF"),
        ).use { it.all { toHit() } }
        val hits = (hits(first) + rest).distinctBy { it.id }.take(limit)
        if (hits.isNotEmpty() || q.length < 4) return SearchResult(hits)
        val similar = common.asSequence()
            .mapNotNull { c -> Spelling.distance(q, c.word, max = 2)?.let { it to c } }
            .sortedBy { it.first } // stable: equally close words stay in frequency order
            .take(8).map { it.second.id }.toList()
        return SearchResult(hits(similar), guessed = true)
    }

    /** Every word this can be, whatever its capitals: "left" is "left" and a form of "leave"; "studies" is "study". */
    fun lookupIds(word: String): List<Int> {
        val q = word.trim().lowercase().replace('’', '\'')
        val listed = db.rawQuery("SELECT word_id FROM form WHERE form = ?", arrayOf(q)).use { it.all { getInt(0) } }
        // Endings are only guessed at for unknown words: "evening" has nothing to do with "even".
        return (listOfNotNull(exactId(q)) + listed).distinct().ifEmpty { Spelling.baseForms(q).mapNotNull(::exactId).distinct() }
    }

    fun lookupId(word: String): Int? = lookupIds(word).firstOrNull()

    private fun exactId(q: String): Int? =
        db.rawQuery("SELECT id FROM word WHERE lower = ? ORDER BY rank IS NULL, rank LIMIT 1", arrayOf(q)).use { c ->
            if (c.moveToFirst()) c.getInt(0) else null
        }

    private fun hits(ids: List<Int>): List<EntryHit> {
        if (ids.isEmpty()) return emptyList()
        val byId = db.rawQuery("$HIT WHERE w.id IN (${ids.joinToString(",")})", null).use { it.all { toHit() } }.associateBy { it.id }
        return ids.mapNotNull { byId[it] }
    }

    /** Search hits for words the learner picked, in the given order. */
    fun entries(ids: List<Int>): List<EntryHit> = ids.chunked(500).flatMap(::hits)

    /** Everyday words by frequency, for finding what a misspelling meant. */
    private val common: List<Common> by lazy {
        db.rawQuery("SELECT id, lower FROM word WHERE rank IS NOT NULL ORDER BY rank", null).use { it.all { Common(getInt(0), getString(1)) } }
    }

    private class Common(val id: Int, val word: String)

    /** Real words one letter away from [word]: typing "effect" for "affect" is a different word, not a typo. */
    fun neighbours(word: String): Set<String> =
        common.asSequence().map { it.word }.filter { it != word && Spelling.distance(word, it, max = 1) != null }.toSet()

    fun entry(id: Int): Entry? {
        val head = db.rawQuery("SELECT id, word, ipa, ipa_gb, level FROM word WHERE id = ?", arrayOf(id.toString())).use { c ->
            if (!c.moveToFirst()) return null
            Entry(c.getInt(0), c.getString(1), c.getStringOrNull(2), c.getStringOrNull(3), if (c.isNull(4)) null else c.getInt(4), emptyList(), emptyList())
        }
        val senses = db.rawQuery(
            "SELECT pos, def, examples, synonyms, antonyms FROM sense WHERE word_id = ? ORDER BY ord",
            arrayOf(id.toString()),
        ).use { c ->
            c.all {
                Sense(getString(0), getString(1), getString(2).lines().filter { it.isNotBlank() },
                    getString(3).splitList(), getString(4).splitList())
            }
        }
        val sentences = db.rawQuery("SELECT sentences FROM learn WHERE word_id = ?", arrayOf(id.toString())).use { c ->
            if (c.moveToFirst()) c.getString(0).lines().filter { it.isNotBlank() } else emptyList()
        }
        return head.copy(senses = senses, sentences = sentences)
    }

    // ------------------------------------------------------------------ lessons

    fun phrases(kind: PhraseKind? = null): List<Phrase> {
        val where = when (kind) {
            PhraseKind.IDIOM -> "WHERE kind = 'idiom'"
            PhraseKind.PHRASAL -> "WHERE kind = 'phrasal'"
            null -> ""
        }
        return db.rawQuery("SELECT id, kind, phrase, level, meaning, example FROM idiom $where ORDER BY phrase COLLATE NOCASE", null).use { c ->
            c.all {
                val k = if (getString(1) == "idiom") PhraseKind.IDIOM else PhraseKind.PHRASAL
                Phrase(getInt(0), k, getString(2), getInt(3), getString(4), getString(5))
            }
        }
    }

    /** The path, A1 first. */
    val topics: List<Topic> by lazy {
        db.rawQuery("SELECT id, level, title, rule, good, bad FROM topic ORDER BY id", null).use { c ->
            c.all { Topic(getInt(0), getInt(1), getString(2), getString(3), getString(4), getString(5)) }
        }
    }

    /** The questions of every topic, easiest first. */
    val questionIds: Map<Int, List<Int>> by lazy {
        db.rawQuery("SELECT topic_id, id FROM question ORDER BY topic_id, ord", null).idsByGroup()
    }

    fun question(id: Int): PathQuestion? =
        db.rawQuery("SELECT id, topic_id, kind, prompt, answer, options, note FROM question WHERE id = ?", arrayOf(id.toString())).use { c ->
            if (!c.moveToFirst()) return null
            val options = JSONArray(c.getString(5)).let { a -> List(a.length()) { a.getString(it) } }
            PathQuestion(c.getInt(0), c.getInt(1), QuestionKind.valueOf(c.getString(2).uppercase()), c.getString(3), c.getString(4), options, c.getString(6))
        }

    /** Practice sentences of every level. */
    val sentenceIds: Map<Int, List<Int>> by lazy {
        db.rawQuery("SELECT level, id FROM sentence ORDER BY level, id", null).idsByGroup()
    }

    fun sentence(id: Int): Sentence? =
        db.rawQuery("SELECT id, text, level FROM sentence WHERE id = ?", arrayOf(id.toString())).use { c ->
            if (c.moveToFirst()) Sentence(c.getInt(0), c.getString(1), c.getInt(2)) else null
        }

    val soundPairs: List<SoundPair> by lazy {
        db.rawQuery("SELECT id, contrast, a, b, ipa_a, ipa_b FROM sound_pair ORDER BY id", null).use { c ->
            c.all { SoundPair(getInt(0), getString(1), getString(2), getString(3), getString(4), getString(5)) }
        }
    }

    fun tips(): List<Tip> = db.rawQuery("SELECT title, body FROM tip ORDER BY id", null).use { c ->
        c.all { Tip(getString(0), getString(1)) }
    }

    // ------------------------------------------------------------------ cards

    /** What a card is about, in words: the text that names it in a backup. */
    fun cardText(cardId: Int): String? = cardRow(cardId) { table, column, id ->
        db.rawQuery("SELECT $column FROM $table WHERE id = ?", arrayOf(id.toString())).firstString()
    }

    /** The card for [text] in this dictionary: [cardId] when it still means that, otherwise wherever the text is now. */
    fun findCard(cardId: Int, text: String): Int? {
        if (cardText(cardId) == text) return cardId
        return cardRow(cardId) { table, column, id ->
            db.rawQuery("SELECT id FROM $table WHERE $column = ? LIMIT 1", arrayOf(text)).firstString()?.let { cardId - id + it.toInt() }
        }
    }

    private inline fun <T> cardRow(cardId: Int, read: (table: String, column: String, id: Int) -> T): T =
        if (ItemIds.isWord(cardId)) read("word", "word", cardId) else read("idiom", "phrase", cardId - ItemIds.PHRASE)

    private fun Cursor.firstString(): String? = use { if (it.moveToFirst()) it.getString(0) else null }

    // ------------------------------------------------------------------ helpers

    /** Reads (group, id) rows into the IDs of each group, in order. */
    private fun Cursor.idsByGroup(): Map<Int, List<Int>> = use { c ->
        val out = LinkedHashMap<Int, ArrayList<Int>>()
        while (c.moveToNext()) out.getOrPut(c.getInt(0)) { ArrayList() } += c.getInt(1)
        out
    }

    private fun Cursor.toWord() = Word(
        id = getInt(0), word = getString(1), ipa = getStringOrNull(2), ipaGb = getStringOrNull(3),
        level = getInt(4), pos = getString(5), definition = getString(6), example = getString(7).substringBefore('\n'),
        sentences = getString(8).lines().filter { it.isNotBlank() },
        topic = getString(9), synonyms = getString(10).splitList(),
    )

    private fun Cursor.toHit() = EntryHit(getInt(0), getString(1), getString(2), getString(3), if (isNull(4)) null else getInt(4))

    companion object {
        private const val ASSET = "english.db"
        private const val LEARN_WORD =
            "SELECT l.word_id, w.word, w.ipa, w.ipa_gb, l.level, l.pos, l.def, l.example, l.sentences, l.topic, l.synonyms " +
                "FROM learn l JOIN word w ON w.id = l.word_id"
        private const val ANY_WORD =
            "SELECT w.id, w.word, w.ipa, w.ipa_gb, COALESCE(l.level, 3), COALESCE(l.pos, s.pos), COALESCE(l.def, s.def), " +
                "COALESCE(l.example, s.examples), COALESCE(l.sentences, ''), COALESCE(l.topic, ''), COALESCE(l.synonyms, s.synonyms) " +
                "FROM word w JOIN sense s ON s.word_id = w.id AND s.ord = 0 LEFT JOIN learn l ON l.word_id = w.id"
        private const val HIT =
            "SELECT w.id, w.word, COALESCE(l.pos, s.pos), COALESCE(l.def, s.def), w.level " +
                "FROM word w JOIN sense s ON s.word_id = w.id AND s.ord = 0 LEFT JOIN learn l ON l.word_id = w.id"

        @Volatile private var instance: ContentDb? = null

        /** Opens the content database, copying it out of the APK if needed. Call off the main thread. */
        fun get(context: Context): ContentDb = instance ?: synchronized(this) {
            instance ?: open(context.applicationContext).also { instance = it }
        }

        fun isReady() = instance != null

        /** Opens a database file directly. */
        internal fun at(file: File) =
            ContentDb(SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS))

        private fun open(context: Context): ContentDb {
            val file = File(context.noBackupFilesDir, ASSET)
            val prefs = context.getSharedPreferences("english_content", Context.MODE_PRIVATE)
            val stamp = runCatching {
                context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime
            }.getOrDefault(0L)
            if (!file.exists() || prefs.getLong("stamp", -1) != stamp) {
                val tmp = File(file.parentFile, "$ASSET.tmp")
                context.assets.open(ASSET).use { input -> tmp.outputStream().use { input.copyTo(it, 1 shl 16) } }
                if (!tmp.renameTo(file)) {
                    file.delete()
                    tmp.renameTo(file)
                }
                prefs.edit().putLong("stamp", stamp).apply()
            }
            return at(file)
        }
    }
}

internal fun Cursor.getStringOrNull(i: Int): String? = if (isNull(i)) null else getString(i)

internal inline fun <T> Cursor.all(read: Cursor.() -> T): List<T> {
    val out = ArrayList<T>(count.coerceAtLeast(0))
    while (moveToNext()) out += read()
    return out
}

private fun String.splitList(): List<String> = split(", ").filter { it.isNotBlank() }
