package com.muthukumar.fluency.data

import android.content.Context
import android.net.Uri
import com.muthukumar.fluency.augur.AugurAnswers
import com.muthukumar.fluency.augur.AugurDoor
import com.muthukumar.fluency.domain.Card
import com.muthukumar.fluency.domain.DayStat
import com.muthukumar.fluency.domain.ItemIds
import com.muthukumar.fluency.domain.LevelPath
import com.muthukumar.fluency.domain.PathState
import com.muthukumar.fluency.domain.Rating
import com.muthukumar.fluency.domain.RatingTrend
import com.muthukumar.fluency.domain.ReviewLog
import com.muthukumar.fluency.domain.Skill
import com.muthukumar.fluency.domain.Srs
import com.muthukumar.fluency.domain.Stage
import com.muthukumar.fluency.domain.Step
import com.muthukumar.fluency.domain.Streaks
import com.muthukumar.fluency.domain.TestResult
import com.muthukumar.fluency.domain.TopicAnswer
import com.muthukumar.fluency.domain.TopicProgress
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Clock
import java.time.Instant
import java.time.LocalDate

/** The English the app speaks and listens for; [tag] is what the phone's speech engines call it. */
enum class Accent(val label: String, val tag: String) { US("American", "en-US"), UK("British", "en-GB"), INDIA("Indian", "en-IN") }

/** XP a day. A lesson of about five minutes is worth 150 to 200. */
enum class Goal(val xp: Int, val title: String, val time: String) {
    CASUAL(75, "Casual", "Half a lesson, about 3 minutes"),
    REGULAR(150, "Regular", "One lesson, about 5 minutes"),
    SERIOUS(300, "Serious", "Two lessons, about 10 minutes"),
    INTENSE(450, "Intense", "Three lessons, about 15 minutes"),
}

data class EnglishSettings(
    val onboarded: Boolean = false,
    val dailyGoal: Int = Goal.REGULAR.xp,
    val accent: Accent = Accent.US,
    val speechRate: Float = 0.9f,
    /** Read words and answers aloud on their own; the speaker buttons always work. */
    val autoSpeak: Boolean = true,
    val haptics: Boolean = true,
    val reminder: Boolean = false,
    val reminderHour: Int = 19,
    /** Keep a backup of the progress in the phone's Download folder without being asked. */
    val autoBackup: Boolean = true,
)

/** Settings can be read without constructing the repository (receivers do this on a cold process). */
fun loadSettings(context: Context): EnglishSettings {
    val prefs = context.getSharedPreferences("english_settings", Context.MODE_PRIVATE)
    return EnglishSettings(
        onboarded = prefs.getBoolean("onboarded", false),
        dailyGoal = prefs.getInt("dailyXp", 0).takeIf { it > 0 } ?: goalBefore(prefs.getInt("goal", 0)),
        accent = runCatching { Accent.valueOf(prefs.getString("accent", null) ?: "US") }.getOrDefault(Accent.US),
        speechRate = prefs.getFloat("rate", 0.9f),
        autoSpeak = prefs.getBoolean("autoSpeak", true),
        haptics = prefs.getBoolean("haptics", true),
        reminder = prefs.getBoolean("reminder", false),
        reminderHour = prefs.getInt("hour", 19),
        autoBackup = prefs.getBoolean("autoBackup", true),
    )
}

/** Goals used to be 20, 50, 100 or 150 XP, which one lesson passed. The same name now asks for its real number of lessons. */
private fun goalBefore(xp: Int) = when (xp) {
    20 -> Goal.CASUAL
    100 -> Goal.SERIOUS
    150 -> Goal.INTENSE
    else -> Goal.REGULAR
}.xp

/** Everything the screens show about the learner's progress. */
data class Progress(
    val loaded: Boolean = false,
    val today: Long = LocalDate.now().toEpochDay(),
    val todayXp: Int = 0,
    val streak: Int = 0,
    val longestStreak: Int = 0,
    val totalXp: Int = 0,
    val days: Map<Long, DayStat> = emptyMap(),
    val cards: Map<Int, Card> = emptyMap(),
    val skills: Map<String, Pair<Int, Int>> = emptyMap(),
    val saved: List<Int> = emptyList(),
    /** Everything asked so far (see [ItemIds]) with the last answer, longest ago first. */
    val seen: Map<Int, Boolean> = emptyMap(),
    val path: PathState = PathState(),
    val ratings: Map<Skill, RatingTrend> = emptyMap(),
) {
    /** Missed before and due again, most overdue first. */
    val due: List<Card> by lazy {
        cards.values.filter { it.box > 0 && it.due <= today }.sortedWith(compareBy({ it.due }, { it.box }))
    }
    /** Words the learner asked for that haven't been in a lesson yet, oldest first. */
    val waiting: List<Card> by lazy { cards.values.filter { it.box == 0 }.sortedBy { it.added } }
    val reviewCount: Int get() = due.size + waiting.size
    /** Words answered right the last time they came up. */
    val knownCount: Int by lazy { seen.count { (id, right) -> right && ItemIds.isWord(id) } }
    val doneToday: Boolean get() = todayXp > 0
    val level: Int get() = path.current?.level?.number ?: 1
    fun stageCounts(): Map<Stage, Int> = cards.values.filter { ItemIds.isWord(it.id) }.groupingBy { Srs.stage(it.box) }.eachCount()
}

/** Single source of truth for the English module. All database work happens off the main thread. */
class EnglishRepository internal constructor(
    private val context: Context,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(1),
    private val clock: Clock = Clock.systemDefaultZone(),
    backups: BackupFolder? = downloadFolder(context),
    private val openContent: () -> ContentDb = { ContentDb.get(context) },
) {
    // One writer thread keeps read-modify-write updates (cards, day totals) in order.
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val prefs = context.getSharedPreferences("english_settings", Context.MODE_PRIVATE)
    private val progressDb = ProgressDb(context)
    private val autoBackup = AutoBackup(context, backups, clock)
    /** The automatic backups: what the last one did. */
    val backupState: StateFlow<BackupState> = autoBackup.state
    /** Where automatic backups go, or null when this Android is too old for them. */
    val backupPlace: String? = autoBackup.place
    /** Waits for the learner to pause. */
    private var quiet: Job? = null

    private val _settings = MutableStateFlow(loadSettings(context))
    val settings: StateFlow<EnglishSettings> = _settings.asStateFlow()

    private val _progress = MutableStateFlow(Progress())
    val progress: StateFlow<Progress> = _progress.asStateFlow()

    private val _content = MutableStateFlow<ContentDb?>(null)
    /** The bundled content; null until it has been unpacked on first launch. */
    val content: StateFlow<ContentDb?> = _content.asStateFlow()

    private val _contentError = MutableStateFlow(false)
    val contentError: StateFlow<Boolean> = _contentError.asStateFlow()

    init { loadContent() }

    private fun loadContent() {
        scope.launch {
            _contentError.value = false
            val loaded = runCatching(openContent).getOrNull()
            // Progress first: the screens open as soon as there is content, and need to know the level by then.
            if (loaded != null) refresh(loaded)
            _content.value = loaded
            _contentError.value = loaded == null
            // What the phone cut short last time.
            if (loaded != null) backUp()
        }
    }

    /** Retries unpacking the dictionary after a failed first launch. */
    fun retryContent() { loadContent() }

    private fun today() = LocalDate.now(clock).toEpochDay()

    private fun dayOf(at: Long) = Instant.ofEpochMilli(at).atZone(clock.zone).toLocalDate().toEpochDay()

    private fun refresh(content: ContentDb? = _content.value) {
        val days = progressDb.days()
        val active = days.filter { it.xp > 0 }.map { it.day }.toSet()
        val today = today()
        _progress.value = Progress(
            loaded = true,
            today = today,
            todayXp = days.firstOrNull { it.day == today }?.xp ?: 0,
            streak = Streaks.current(active, today),
            longestStreak = Streaks.longest(active),
            totalXp = days.sumOf { it.xp },
            days = days.associateBy { it.day },
            cards = progressDb.cards().associateBy { it.id },
            skills = progressDb.skills(),
            saved = progressDb.saved().map { it.wordId },
            seen = progressDb.seen(),
            path = content?.let(::path) ?: PathState(),
            ratings = trends(progressDb.ratings(), today),
        )
    }

    private fun path(content: ContentDb): PathState {
        val topicOf = HashMap<Int, Int>()
        content.questionIds.forEach { (topic, ids) -> ids.forEach { topicOf[it] = topic } }
        val answers = progressDb.questionAnswers().groupBy { topicOf[it.questionId] }
        val tests = progressDb.tests().groupBy { it.level }
        return PathState(
            Level.entries.map { level ->
                val topics = content.topics.filter { it.level == level.number }.map { t ->
                    TopicProgress(t, answers[t.id].orEmpty().map { TopicAnswer(it.correct, dayOf(it.at)) })
                }
                LevelPath(level, topics, tests[level.number].orEmpty())
            },
        )
    }

    /** Where every skill is now, next to where it was a month ago or, before that, when it was first rated. */
    private fun trends(ratings: List<DayRating>, today: Long): Map<Skill, RatingTrend> =
        ratings.groupBy { it.skill }.mapNotNull { (name, days) ->
            val skill = Skill.entries.firstOrNull { it.name == name } ?: return@mapNotNull null
            val before = days.lastOrNull { it.day <= today - TREND_DAYS } ?: days.first()
            skill to RatingTrend(days.last().rating, before.rating.value, before.day)
        }.toMap()

    /** Re-reads progress; call when the date may have changed (e.g. app resumed). */
    fun reload() = scope.launch { refresh() }

    /** Shows what was just written, and has it backed up once things are quiet. */
    private fun changed() {
        refresh()
        autoBackup.changed()
        quiet?.cancel()
        quiet = scope.launch { delay(QUIET_MS); backUp() }
    }

    // ------------------------------------------------------------------ learning

    /** Puts a word the learner picked at the front of the next lesson. */
    fun learn(wordId: Int) = scope.launch {
        progressDb.putCards(listOf(Srs.introduce(wordId, today())))
        changed()
    }

    /** Applies an answer from the Augur door on the writer thread; completes once ProgressDb has it. */
    fun applyDoorAnswer(wordId: Int, knew: Boolean, today: Long = today(), answers: AugurAnswers = AugurAnswers()): Deferred<Unit> = scope.async {
        val action = answers.answer(wordId, knew, progressDb.card(wordId), today)
        action.card?.let { progressDb.putCards(listOf(it)) }
        if (action.newWords > 0 || action.reviews > 0) {
            progressDb.addToDay(today, newWords = action.newWords, reviews = action.reviews)
        }
        changed()
    }

    /** Takes a word out of review. */
    fun forget(id: Int) = scope.launch {
        progressDb.removeCard(id)
        changed()
    }

    /**
     * Records one answer. A miss puts the word or phrase in review and a right answer moves it further out; what
     * was right the first time never comes back. [retry] is a second chance in the same lesson: it counts for the
     * topic, but not for accuracy or the rating.
     */
    fun recordAnswer(q: Step.Question, correct: Boolean, xp: Int, retry: Boolean) = scope.launch {
        val today = today()
        val id = q.itemId
        val card = if (ItemIds.isScheduled(id)) progressDb.card(id) else null
        val moved = when {
            card != null -> if (Srs.counts(card, correct, today)) Srs.review(card, correct, today) else null
            correct || !ItemIds.isScheduled(id) -> null
            else -> Srs.missed(id, today)
        }
        moved?.let { progressDb.putCards(listOf(it)) }
        progressDb.log(ReviewLog(clock.millis(), id, exercise(q), correct, card?.box ?: 0, moved?.box ?: card?.box ?: 0))
        if (!retry && q.rated) {
            progressDb.addSkill(q.skill.name, correct)
            rate(q, correct, today)
        }
        progressDb.addToDay(
            today, xp = xp,
            newWords = if (card == null && moved != null && ItemIds.isWord(id)) 1 else 0,
            reviews = if (card != null && moved != null) 1 else 0,
            correct = if (correct && !retry) 1 else 0,
            answered = if (retry) 0 else 1,
        )
        changed()
    }

    private fun exercise(q: Step.Question) = if (q is Step.Choice) q.kind.name else q::class.java.simpleName.uppercase()

    private fun rate(q: Step.Question, correct: Boolean, today: Long) {
        val now = progressDb.ratings().lastOrNull { it.skill == q.skill.name }?.rating
            ?: Rating(_progress.value.level.toDouble())
        progressDb.putRating(DayRating(q.skill.name, today, now.after(correct, q.level, q.choices)))
    }

    /** Every answer and every level test, for Ascend's door. */
    suspend fun answered(): Pair<List<ReviewLog>, List<TestResult>> = withContext(dispatcher) { progressDb.reviews() to progressDb.tests() }

    /** Records a level test that was answered to the end. */
    fun finishTest(level: Int, right: Int, total: Int) = scope.launch {
        progressDb.putTest(TestResult(level, right, total, clock.millis()))
        changed()
    }

    fun addXp(xp: Int) = scope.launch {
        progressDb.addToDay(today(), xp = xp)
        changed()
    }

    fun setSaved(wordId: Int, saved: Boolean) = scope.launch {
        progressDb.setSaved(wordId, saved)
        changed()
    }

    /** Puts every saved word that isn't in review yet into the next lessons. */
    fun learnSaved() = scope.launch {
        val have = progressDb.cards().map { it.id }.toSet()
        progressDb.putCards(progressDb.saved().map { it.wordId }.filter { it !in have }.map { Srs.introduce(it, today()) })
        changed()
    }

    /** Clears the progress. Fails without changing anything when the copy that is kept of it can't be made. */
    fun resetProgress(): Deferred<Unit> = scope.async {
        copyBefore("reset")
        progressDb.reset()
        changed()
    }

    // ------------------------------------------------------------------ backup

    private fun backup(): Pair<Backup, String> {
        val backup = Backup(
            progressDb.cards(), progressDb.days(), progressDb.skills(), progressDb.saved(),
            progressDb.reviews(), progressDb.ratings(), progressDb.tests(),
        )
        return backup to backup.toJson(openContent()::cardText)
    }

    /** Backs up now if anything was learned since the last time; the learner has just put the app away, or asked. */
    fun backUpNow() = scope.launch { backUp() }

    private fun backUp() {
        if (settings.value.autoBackup && backupState.value.pending) autoBackup.run(::backup)
    }

    private fun copyBefore(what: String) {
        if (settings.value.autoBackup) autoBackup.copyBefore(what, ::backup)
    }

    /** Turning it on backs up what is there already. */
    fun setAutoBackup(on: Boolean) {
        updateSettings { it.copy(autoBackup = on) }
        if (on) scope.launch { autoBackup.changed(); backUp() }
    }

    /** Writes all progress to [to] and says what went in. */
    suspend fun export(to: Uri): BackupSummary = withContext(dispatcher) {
        val (backup, json) = backup()
        val out = checkNotNull(context.contentResolver.openOutputStream(to, "wt")) { "The file couldn't be opened." }
        out.bufferedWriter().use { it.write(json) }
        backup.summary
    }

    /** Reads a backup without changing anything, so the learner can see what is in it first. */
    internal suspend fun readBackup(from: Uri): Backup = withContext(dispatcher) {
        val file = checkNotNull(context.contentResolver.openInputStream(from)) { "The file couldn't be opened." }
        Backup.fromJson(file.bufferedReader().use { it.readText() }, openContent()::findCard)
    }

    /** Replaces all progress with [backup]. Fails without changing anything when the copy that is kept can't be made. */
    internal suspend fun restore(backup: Backup): Unit = withContext(dispatcher) {
        copyBefore("load")
        progressDb.replaceAll(backup)
        changed()
    }

    // ------------------------------------------------------------------ settings

    fun updateSettings(transform: (EnglishSettings) -> EnglishSettings) {
        val s = transform(_settings.value)
        _settings.value = s
        prefs.edit()
            .putBoolean("onboarded", s.onboarded)
            .putInt("dailyXp", s.dailyGoal)
            .putString("accent", s.accent.name)
            .putFloat("rate", s.speechRate)
            .putBoolean("autoSpeak", s.autoSpeak)
            .putBoolean("haptics", s.haptics)
            .putBoolean("reminder", s.reminder)
            .putInt("hour", s.reminderHour)
            .putBoolean("autoBackup", s.autoBackup)
            .apply()
    }

    companion object {
        /** How far back "since" looks when it shows how a skill has moved. */
        private const val TREND_DAYS = 30
        /** How long nothing may change before a backup is made while the app stays open. */
        private const val QUIET_MS = 60_000L

        @Volatile private var instance: EnglishRepository? = null
        fun get(context: Context): EnglishRepository {
            instance?.let { return it }
            val app = context.applicationContext
            var created: EnglishRepository? = null
            val repo = synchronized(this) {
                instance ?: EnglishRepository(app).also {
                    instance = it
                    created = it
                }
            }
            created?.let { AugurDoor.watch(app, it) }
            return repo
        }
    }
}
