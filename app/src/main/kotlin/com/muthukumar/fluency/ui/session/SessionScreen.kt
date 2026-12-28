package com.muthukumar.fluency.ui.session

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.muthukumar.fluency.design.Sefira
import com.muthukumar.fluency.data.EnglishRepository
import com.muthukumar.fluency.data.Topic
import com.muthukumar.fluency.data.Word
import com.muthukumar.fluency.domain.ChoiceKind
import com.muthukumar.fluency.domain.Lesson
import com.muthukumar.fluency.domain.LessonRequest
import com.muthukumar.fluency.domain.LessonType
import com.muthukumar.fluency.domain.Step
import com.muthukumar.fluency.domain.TextKit
import com.muthukumar.fluency.speech.Voice
import com.muthukumar.fluency.ui.components.ChunkyButton
import com.muthukumar.fluency.ui.components.LessonProgress
import com.muthukumar.fluency.ui.components.SpeakButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Result of an answered question, shown in the feedback panel. [note] is about this answer, such as a typo. */
data class Verdict(val step: Step.Question, val correct: Boolean, val praise: String, val note: String? = null)

/** What a finished lesson adds up to. */
data class LessonResult(val lesson: Lesson, val xp: Int, val right: Int, val asked: Int, val missed: List<String>)

private val PRAISE = listOf("Great job!", "Nice!", "Excellent!", "You got it!", "Perfect!", "Well done!", "Brilliant!")
private val NUDGE = listOf("Not quite", "Good try", "Not this time")

/** Extra questions a lesson adds at most for one topic, word or sentence, so it ends even on a bad day. */
private const val MAX_RETRIES = 4

/**
 * Runs one lesson: ask first, explain after a mistake, then ask something new about the same thing until it holds.
 * [again] finds that new question.
 */
@Composable
fun SessionScreen(lesson: Lesson, again: (Step.Question) -> Step.Question?, onClose: () -> Unit, onNext: (LessonRequest) -> Unit) {
    val context = LocalContext.current
    val repo = remember { EnglishRepository.get(context) }
    val voice = remember { Voice.get(context) }
    val haptics = LocalHapticFeedback.current
    val settings by repo.settings.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val before = remember { repo.progress.value }

    val queue = remember { mutableStateListOf<Step>().apply { addAll(lesson.steps) } }
    val retries = remember { mutableMapOf<String, Any>() }
    val missed = remember { LinkedHashSet<String>() }
    var adding by remember { mutableStateOf<Job?>(null) }
    var index by remember { mutableIntStateOf(0) }
    var verdict by remember { mutableStateOf<Verdict?>(null) }
    var xp by remember { mutableIntStateOf(0) }
    var firstTry by remember { mutableIntStateOf(0) }
    var questions by remember { mutableIntStateOf(0) }
    var combo by remember { mutableIntStateOf(0) }
    var toast by remember { mutableStateOf<Int?>(null) }
    var finished by remember { mutableStateOf(false) }
    var confirmQuit by remember { mutableStateOf(false) }

    BackHandler { if (finished) onClose() else confirmQuit = true }
    LaunchedEffect(Unit) { voice.configure(settings.accent, settings.speechRate) }

    fun advance() {
        verdict = null
        voice.stop()
        if (index + 1 < queue.size) { index++; return }
        if (questions > 0) {
            val bonus = if (firstTry == questions) 20 else 10
            xp += bonus
            repo.addXp(bonus)
            if (lesson.type == LessonType.TEST && lesson.level != null) repo.finishTest(lesson.level, firstTry, questions)
        }
        finished = true
    }

    /** The next question may still be on its way from the database; the lesson must not end before it is in. */
    fun onContinue() {
        val job = adding
        if (job == null || job.isCompleted) advance() else scope.launch { job.join(); advance() }
    }

    /** Asks about the same thing again soon, unless enough of those questions are already ahead. */
    fun followUp(step: Step.Question) {
        val about = about(step)
        val wanted = if (step is Step.Choice && step.topic != null) 2 else 1
        val ahead = queue.drop(index + 1).count { it is Step.Question && about(it) == about }
        val left = MAX_RETRIES - retries.values.count { it == about }
        val count = minOf(wanted - ahead, left)
        if (count <= 0) return
        adding = scope.launch {
            val steps = withContext(Dispatchers.IO) { List(count) { again(step) }.filterNotNull() }
            steps.forEachIndexed { i, s ->
                retries[s.key] = about
                queue.add((index + 3 + i * 3).coerceAtMost(queue.size), s)
            }
        }
    }

    fun answer(step: Step.Question, correct: Boolean, note: String? = null) {
        val isRetry = step.key in retries
        val gained = when {
            !correct -> 0
            isRetry -> 5
            else -> 10
        }
        xp += gained
        if (!isRetry) {
            questions++
            if (correct) firstTry++
        }
        repo.recordAnswer(step, correct, gained, isRetry)
        if (correct) {
            combo++
            if (combo >= 3 && combo % 3 == 0) toast = combo
            if (settings.haptics) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        } else {
            combo = 0
            if (settings.haptics) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            name(step)?.let { missed += it }
            if (lesson.retries) followUp(step)
        }
        verdict = Verdict(step, correct, if (correct) PRAISE.random() else NUDGE.random(), note)
    }

    Box(Modifier.fillMaxSize().background(Sefira.Bg)) {
        AnimatedContent(finished, transitionSpec = { fadeIn(tween(400)) togetherWith fadeOut(tween(200)) }, label = "done") { done ->
            if (done) {
                LessonComplete(LessonResult(lesson, xp, firstTry, questions, missed.toList()), before, onClose, onNext)
            } else Box(Modifier.fillMaxSize()) {
                Column(Modifier.fillMaxSize()) {
                    Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 20.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { confirmQuit = true }) { Icon(Icons.Rounded.Close, "Quit", tint = Sefira.TextDim) }
                        LessonProgress(index.toFloat() / queue.size.coerceAtLeast(1), Modifier.weight(1f))
                        val autoSpeak = repo.settings.collectAsState().value.autoSpeak
                        IconButton(onClick = {
                            voice.autoSpeak = !autoSpeak
                            repo.updateSettings { it.copy(autoSpeak = !autoSpeak) }
                        }) {
                            Icon(
                                if (autoSpeak) Icons.AutoMirrored.Rounded.VolumeUp else Icons.AutoMirrored.Rounded.VolumeOff,
                                if (autoSpeak) "Mute auto-speak" else "Unmute auto-speak",
                                tint = if (autoSpeak) Sefira.TextDim else Sefira.TextMuted,
                            )
                        }
                        Box(Modifier.size(36.dp), contentAlignment = Alignment.Center) {
                            ComboBadge(combo)
                        }
                    }
                    Box(Modifier.weight(1f)) {
                        val step = queue.getOrNull(index)
                        AnimatedContent(
                            targetState = step,
                            contentKey = { it?.key },
                            transitionSpec = {
                                (slideInHorizontally(spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow)) { it / 2 } + fadeIn()) togetherWith
                                    (slideOutHorizontally(tween(250)) { -it / 3 } + fadeOut(tween(200)))
                            },
                            label = "step",
                        ) { s ->
                            val locked = verdict != null
                            when (s) {
                                null -> Unit
                                is Step.Intro -> IntroCard(
                                    word = s.word,
                                    onLearn = ::advance,
                                    onKnown = {
                                        repo.forget(s.word.id)
                                        // Drop this word's quiz questions: no need to test what they know.
                                        val later = queue.drop(index + 1).filter { it is Step.Question && it.itemId == s.word.id }
                                        queue.removeAll(later.toSet())
                                        advance()
                                    },
                                )
                                is Step.Choice -> ChoiceStep(s, locked) { correct ->
                                    answer(s, correct)
                                    if (s.speak != null) scope.launch { delay(250); voice.say(s.speak) }
                                }
                                is Step.Spell -> SpellStep(s, locked) { answer(s, it) }
                                is Step.Recall -> RecallStep(s, locked) { typed ->
                                    answer(s, typed != TextKit.Typed.WRONG, if (typed == TextKit.Typed.TYPO) "Small typo: it's spelled “${s.word.word}”." else null)
                                    scope.launch { delay(250); voice.say(s.word.word) }
                                }
                                is Step.Build -> BuildStep(s, locked) { correct ->
                                    answer(s, correct)
                                    scope.launch { delay(200); voice.say(s.sentence.text) }
                                }
                                is Step.Dictate -> DictateStep(s, locked) { answer(s, it) }
                                is Step.Speak -> SpeakStep(s, settings.accent, locked, onSkip = ::advance) { correct, heard ->
                                    answer(s, correct, heard?.let { "We heard: “$it”" })
                                }
                                is Step.Shadow -> ShadowStep(s, locked, onSkip = ::advance) { answer(s, it) }
                                is Step.Sound -> SoundStep(s, locked) { answer(s, it) }
                            }
                        }
                        // Pop-up after a run of correct answers.
                        LaunchedEffect(toast) {
                            if (toast != null) { delay(1600); toast = null }
                        }
                        androidx.compose.animation.AnimatedVisibility(
                            visible = toast != null,
                            enter = scaleIn(spring(dampingRatio = 0.45f)) + fadeIn(),
                            exit = scaleOut() + fadeOut(),
                            modifier = Modifier.align(Alignment.TopCenter).padding(top = 8.dp),
                        ) {
                            Row(
                                Modifier.clip(CircleShape).background(Sefira.Flame).padding(horizontal = 14.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Rounded.LocalFireDepartment, null, tint = Sefira.Bg, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("${toast ?: combo} in a row!", color = Sefira.Bg, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                }
                FeedbackPanel(verdict, lesson.retries, Modifier.align(Alignment.BottomCenter), onContinue = ::onContinue)
            }
        }
    }

    if (confirmQuit) {
        AlertDialog(
            onDismissRequest = { confirmQuit = false },
            title = { Text("Leave this lesson?") },
            text = {
                Text(
                    if (lesson.type == LessonType.TEST) "A level test only counts when you finish it. Your answers so far still show up on your path."
                    else "Answers so far are saved, but you'll miss the completion bonus.",
                )
            },
            confirmButton = { TextButton(onClick = { confirmQuit = false; voice.stop(); onClose() }) { Text("Leave") } },
            dismissButton = { TextButton(onClick = { confirmQuit = false }) { Text("Keep learning") } },
        )
    }
}

/** What a question is about: its topic, or otherwise the very thing it asks. */
private fun about(step: Step.Question): Any = (step as? Step.Choice)?.topic?.id ?: when (step) {
    is Step.Sound -> step.pair.contrast
    is Step.Build -> "build"
    is Step.Dictate -> "dictate"
    else -> -step.itemId
}

/** The word or phrase of a question, for the list of what was missed. */
private fun name(step: Step.Question): String? = when (step) {
    is Step.Choice -> when {
        step.topic != null -> null
        step.word != null -> step.word.word
        else -> if (step.kind == ChoiceKind.PHRASE_GAP) step.answer else step.headline
    }
    is Step.Spell -> step.word.word
    is Step.Recall -> step.word.word
    else -> null
}

@Composable
private fun ComboBadge(combo: Int) {
    AnimatedContent(
        combo,
        transitionSpec = { (scaleIn(spring(dampingRatio = 0.4f)) + fadeIn()) togetherWith (scaleOut() + fadeOut()) },
        label = "combo",
    ) { c ->
        if (c >= 2) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.LocalFireDepartment, null, tint = Sefira.Flame, modifier = Modifier.size(18.dp))
                Text("$c", style = MaterialTheme.typography.labelLarge, color = Sefira.Flame)
            }
        }
    }
}

@Composable
private fun FeedbackPanel(verdict: Verdict?, retries: Boolean, modifier: Modifier, onContinue: () -> Unit) {
    // Keep showing the last verdict while the panel slides away.
    var last by remember { mutableStateOf(verdict) }
    if (verdict != null) last = verdict
    val window = LocalWindowInfo.current.containerDpSize.height
    AnimatedVisibility(
        visible = verdict != null,
        enter = slideInVertically(spring(dampingRatio = 0.75f, stiffness = Spring.StiffnessMediumLow)) { it } + fadeIn(),
        exit = slideOutVertically(tween(220)) { it } + fadeOut(tween(220)),
        modifier = modifier,
    ) {
        val v = last ?: return@AnimatedVisibility
        val color = if (v.correct) Sefira.Green else Sefira.Red
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                .background(Sefira.SurfaceHigh)
                .background(color.copy(alpha = 0.12f))
                .navigationBarsPadding()
                .padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(if (v.correct) Icons.Rounded.CheckCircle else Icons.Rounded.Error, null, tint = color, modifier = Modifier.size(30.dp))
                Spacer(Modifier.width(10.dp))
                Text(v.praise, style = MaterialTheme.typography.titleLarge, color = color)
            }
            Column(Modifier.heightIn(max = window * 0.42f).verticalScroll(rememberScrollState())) {
                v.note?.let { Line(it) }
                if (v.correct) RightDetail(v.step) else WrongDetail(v.step)
            }
            Spacer(Modifier.height(16.dp))
            ChunkyButton("Continue", onContinue, Modifier.fillMaxWidth(), color = color)
            if (!v.correct && retries && v.step is Step.Choice && v.step.topic != null) {
                Text(
                    "New questions on this are coming up.",
                    style = MaterialTheme.typography.bodySmall, color = Sefira.TextMuted,
                    modifier = Modifier.padding(top = 8.dp).align(Alignment.CenterHorizontally),
                )
            }
        }
    }
}

@Composable
private fun Line(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = Sefira.TextDim, modifier = Modifier.padding(top = 8.dp))
}

@Composable
private fun RightDetail(step: Step.Question) {
    when (step) {
        is Step.Choice -> when {
            step.explain != null -> Line(step.explain)
            step.word != null -> Line("${step.word.word}: ${TextKit.shortDefinition(step.word.definition)}")
        }
        is Step.Spell -> Line("${step.word.word}: ${TextKit.shortDefinition(step.word.definition)}")
        else -> Unit
    }
}

/** After a mistake: the right answer, then what there is to know about it. */
@Composable
private fun WrongDetail(step: Step.Question) {
    when (step) {
        is Step.Choice -> {
            when (step.kind) {
                ChoiceKind.TOPIC_ERROR -> Answer(step.explain?.lineSequence()?.firstOrNull().orEmpty())
                ChoiceKind.TOPIC_GAP -> Answer(TextKit.fill(step.headline, step.answer))
                else -> if (step.word == null) Answer(step.answer)
            }
            val why = if (step.kind == ChoiceKind.TOPIC_ERROR) step.explain?.lines()?.drop(1)?.joinToString("\n") else step.explain
            if (!why.isNullOrBlank()) Line(why)
            step.topic?.let { Rule(it) }
            step.word?.let { WordDetail(it) }
        }
        is Step.Spell -> WordDetail(step.word)
        is Step.Recall -> WordDetail(step.word)
        is Step.Build -> Answer(step.sentence.text)
        is Step.Sound -> Answer("It was “${step.said}”")
        is Step.Dictate, is Step.Speak, is Step.Shadow -> Unit
    }
}

@Composable
private fun Answer(text: String) {
    Text("Correct answer", style = MaterialTheme.typography.labelMedium, color = Sefira.Red, modifier = Modifier.padding(top = 10.dp))
    Text(if (text == TextKit.NO_WORD) "(no word)" else text, style = MaterialTheme.typography.titleMedium, color = Sefira.Text)
}

/** A topic's rule with one sentence that follows it and one that breaks it. */
@Composable
fun Rule(topic: Topic) {
    Column(Modifier.padding(top = 12.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Sefira.Surface).padding(14.dp)) {
        Text(topic.title, style = MaterialTheme.typography.titleSmall)
        Text(topic.rule, style = MaterialTheme.typography.bodyMedium, color = Sefira.TextDim, modifier = Modifier.padding(top = 4.dp, bottom = 8.dp))
        Example(topic.good, true)
        Example(topic.bad, false)
    }
}

@Composable
internal fun Example(text: String, right: Boolean) {
    Row(Modifier.padding(top = 4.dp)) {
        Icon(
            if (right) Icons.Rounded.Check else Icons.Rounded.Close, if (right) "Right" else "Wrong",
            tint = if (right) Sefira.Green else Sefira.Red, modifier = Modifier.padding(top = 2.dp).size(18.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun WordDetail(word: Word) {
    Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(word.word, style = MaterialTheme.typography.titleLarge)
            Text(listOfNotNull(word.ipa?.let { "/$it/" }, word.pos).joinToString("  ·  "), style = MaterialTheme.typography.bodySmall, color = Sefira.TextMuted)
        }
        SpeakButton(word.word)
    }
    Text(TextKit.shortDefinition(word.definition, 200), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 6.dp))
    word.sentences.take(2).forEach {
        Text(highlight(it, word.word), style = MaterialTheme.typography.bodyMedium, color = Sefira.TextDim, modifier = Modifier.padding(top = 6.dp))
    }
}
