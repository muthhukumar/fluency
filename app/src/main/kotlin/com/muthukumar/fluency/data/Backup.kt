package com.muthukumar.fluency.data

import com.muthukumar.fluency.domain.Card
import com.muthukumar.fluency.domain.DayStat
import com.muthukumar.fluency.domain.ItemIds
import com.muthukumar.fluency.domain.Rating
import com.muthukumar.fluency.domain.ReviewLog
import com.muthukumar.fluency.domain.TestResult
import org.json.JSONArray
import org.json.JSONObject

/**
 * All of the learner's progress as one JSON file they can keep. Every card carries its text next to its ID,
 * so a file still loads if the ID means something else in the dictionary it is opened with.
 */
internal data class Backup(
    val cards: List<Card>,
    val days: List<DayStat>,
    val skills: Map<String, Pair<Int, Int>>,
    val saved: List<SavedWord>,
    val reviews: List<ReviewLog>,
    val ratings: List<DayRating>,
    val tests: List<TestResult>,
    /** Cards and saved words in the file that this dictionary doesn't have. */
    val unknown: Int = 0,
) {
    val summary get() = BackupSummary(reviews.size, days.count { it.xp > 0 }, cards.count { ItemIds.isWord(it.id) }, saved.size, unknown)

    /** Nothing was learned or saved yet. */
    val isEmpty get() = reviews.isEmpty() && cards.isEmpty() && saved.isEmpty() && tests.isEmpty() && days.none { it.xp > 0 }

    fun toJson(textOf: (Int) -> String?): String = JSONObject()
        .put("app", APP)
        .put("version", VERSION)
        .put("cards", cards.toJson { c ->
            JSONObject().put("id", c.id).put("text", textOf(c.id)).put("box", c.box).put("due", c.due)
                .put("reps", c.reps).put("lapses", c.lapses).put("added", c.added).put("last", c.last)
        })
        .put("days", days.toJson { d ->
            JSONObject().put("day", d.day).put("xp", d.xp).put("newWords", d.newWords)
                .put("reviews", d.reviews).put("correct", d.correct).put("answered", d.answered)
        })
        .put("skills", JSONObject().apply {
            skills.forEach { (name, s) -> put(name, JSONObject().put("correct", s.first).put("answered", s.second)) }
        })
        .put("saved", saved.toJson { JSONObject().put("id", it.wordId).put("text", textOf(it.wordId)).put("added", it.added) })
        .put("reviews", reviews.toJson { r ->
            JSONObject().put("at", r.at).put("id", r.itemId).put("exercise", r.exercise).put("correct", r.correct)
                .put("from", r.boxBefore).put("to", r.boxAfter)
        })
        .put("ratings", ratings.toJson { r ->
            JSONObject().put("skill", r.skill).put("day", r.day).put("value", r.rating.value).put("answers", r.rating.answers)
        })
        .put("tests", tests.toJson { t -> JSONObject().put("level", t.level).put("right", t.right).put("total", t.total).put("at", t.at) })
        .toString()

    companion object {
        private const val APP = "com.muthukumar.fluency"
        private const val VERSION = 1

        /**
         * Reads a file made by [toJson]. [idOf] finds the card for a text, given the ID it had.
         * Throws [IllegalArgumentException] with a message for the learner when it isn't a usable backup.
         */
        fun fromJson(text: String, idOf: (id: Int, text: String) -> Int?): Backup {
            val root = runCatching { JSONObject(text) }.getOrNull()
            require(root != null && root.optString("app") == APP) { "This isn't a Fluency backup." }
            require(root.optInt("version") in 1..VERSION) { "This backup was made by a newer version of Fluency. Update the app first." }
            return runCatching { read(root, idOf) }.getOrElse { throw IllegalArgumentException("This backup is damaged and can't be read.", it) }
        }

        private fun read(root: JSONObject, idOf: (Int, String) -> Int?): Backup {
            val moved = HashMap<Int, Int>()
            var unknown = 0
            fun resolve(o: JSONObject): Int? {
                val id = o.getInt("id")
                return moved[id] ?: idOf(id, o.optString("text"))?.also { moved[id] = it }.also { if (it == null) unknown++ }
            }
            val cards = root.getJSONArray("cards").objects().mapNotNull { o ->
                resolve(o)?.let { Card(it, o.getInt("box"), o.getLong("due"), o.getInt("reps"), o.getInt("lapses"), o.getLong("added"), o.getLong("last")) }
            }
            val saved = root.getJSONArray("saved").objects().mapNotNull { o -> resolve(o)?.let { SavedWord(it, o.getLong("added")) } }
            val skills = root.getJSONObject("skills")
            return Backup(
                cards = cards,
                days = root.getJSONArray("days").objects().map { o ->
                    DayStat(o.getLong("day"), o.getInt("xp"), o.getInt("newWords"), o.getInt("reviews"), o.getInt("correct"), o.getInt("answered"))
                },
                skills = skills.keys().asSequence().associateWith { k -> skills.getJSONObject(k).let { it.getInt("correct") to it.getInt("answered") } },
                saved = saved,
                reviews = root.getJSONArray("reviews").objects().map { o ->
                    val id = o.getInt("id")
                    ReviewLog(o.getLong("at"), moved[id] ?: id, o.getString("exercise"), o.getBoolean("correct"), o.getInt("from"), o.getInt("to"))
                },
                ratings = root.getJSONArray("ratings").objects().map { o ->
                    DayRating(o.getString("skill"), o.getLong("day"), Rating(o.getDouble("value"), o.getInt("answers")))
                },
                tests = root.getJSONArray("tests").objects().map { o ->
                    TestResult(o.getInt("level"), o.getInt("right"), o.getInt("total"), o.getLong("at"))
                },
                unknown = unknown,
            )
        }

        private fun <T> List<T>.toJson(row: (T) -> JSONObject) = JSONArray().also { a -> forEach { a.put(row(it)) } }
        private fun JSONArray.objects() = List(length()) { getJSONObject(it) }
    }
}

/** What a backup holds, in numbers the learner recognises. */
data class BackupSummary(val answers: Int, val days: Int, val words: Int, val saved: Int, val unknown: Int = 0) {
    override fun toString() = listOf(
        count(answers, "answer"), count(days, "active day"), count(words, "word") + " in review", count(saved, "saved word"),
    ).joinToString(", ")

    private fun count(n: Int, name: String) = "$n $name${if (n == 1) "" else "s"}"
}
