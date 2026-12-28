package com.muthukumar.fluency.ui.session

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.TravelExplore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.muthukumar.fluency.design.Sefira
import com.muthukumar.fluency.data.EnglishRepository
import com.muthukumar.fluency.data.Level
import com.muthukumar.fluency.data.Progress
import com.muthukumar.fluency.domain.LessonRequest
import com.muthukumar.fluency.domain.LessonType
import com.muthukumar.fluency.domain.NextStep
import com.muthukumar.fluency.domain.TestResult
import com.muthukumar.fluency.domain.TopicState
import com.muthukumar.fluency.ui.components.ChunkyButton
import com.muthukumar.fluency.ui.components.Confetti
import com.muthukumar.fluency.ui.components.CountUp
import com.muthukumar.fluency.ui.components.TopicDot
import com.muthukumar.fluency.ui.components.appear
import com.muthukumar.fluency.ui.components.label

/** The end of a lesson: what it showed about the learner, and the next step on the path. */
@Composable
fun LessonComplete(result: LessonResult, before: Progress, onDone: () -> Unit, onNext: (LessonRequest) -> Unit) {
    val context = LocalContext.current
    val now by EnglishRepository.get(context).progress.collectAsStateWithLifecycle()
    var go by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { go = true }
    val trophy by animateFloatAsState(if (go) 1f else 0f, spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessLow), label = "trophy")

    val lesson = result.lesson
    val level = Level.of(lesson.level ?: now.level)
    val onPath = lesson.type == LessonType.CHECK || lesson.type == LessonType.LESSON || lesson.type == LessonType.TEST
    val test = TestResult(level.number, result.right, result.asked, 0)
    val changes = topicChanges(before, now)
    val found = changes.filter { it.now == TopicState.GAP }
    val (title, text) = when {
        result.asked == 0 -> "Nothing answered" to "No XP this time. Your path hasn't changed."
        lesson.type == LessonType.TEST && test.passed ->
            "${level.name} passed!" to if (level == Level.C2) "${test.percent}%. That was the last level." else "${test.percent}%. ${Level.of(level.number + 1).name} is open."
        lesson.type == LessonType.TEST ->
            "${test.percent}% this time" to "${level.name} needs ${TestResult.PASS_PERCENT}%. What you missed is a gap now; close it and take a test with new questions."
        lesson.type == LessonType.CHECK && found.isEmpty() -> "No gaps in ${level.name}" to "Every topic was right. Prove it in the level test."
        lesson.type == LessonType.CHECK -> "${found.size} gap${if (found.size == 1) "" else "s"} found" to "Now you know what to work on. The next lessons close them."
        result.right == result.asked -> "Flawless!" to "All ${result.asked} right the first time."
        else -> "${lesson.type.title} complete!" to "${result.asked - result.right} to learn from. Mistakes show you where to look."
    }
    val good = result.asked > 0 && test.percent >= TestResult.PASS_PERCENT

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().padding(horizontal = 24.dp).navigationBarsPadding()) {
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
            ) {
                val tint = if (good) Sefira.Amber else Sefira.Sky
                Box(
                    Modifier.size(112.dp).graphicsLayer { scaleX = trophy; scaleY = trophy; rotationZ = (1 - trophy) * -30f }
                        .clip(CircleShape).background(tint.copy(alpha = 0.18f)),
                    contentAlignment = Alignment.Center,
                ) {
                    val icon = when {
                        good -> Icons.Rounded.EmojiEvents
                        lesson.type == LessonType.CHECK -> Icons.Rounded.TravelExplore
                        else -> Icons.AutoMirrored.Rounded.TrendingUp
                    }
                    Icon(icon, null, tint = tint, modifier = Modifier.size(66.dp))
                }
                Spacer(Modifier.height(20.dp))
                Text(title, style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center, modifier = Modifier.appear(1))
                Text(
                    text, style = MaterialTheme.typography.bodyLarge, color = Sefira.TextDim, textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 6.dp).appear(2),
                )
                Spacer(Modifier.height(24.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ResultTile("XP", Sefira.Amber, Modifier.weight(1f).appear(3)) { CountUp(result.xp, MaterialTheme.typography.headlineSmall, Sefira.Text, "+") }
                    ResultTile("Right first time", Sefira.Green, Modifier.weight(1f).appear(4)) {
                        Text("${result.right} of ${result.asked}", style = MaterialTheme.typography.headlineSmall)
                    }
                }
                if (changes.isNotEmpty()) {
                    Column(
                        Modifier.padding(top = 14.dp).appear(5).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Sefira.Surface).padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) { changes.forEach { TopicChangeRow(it) } }
                }
                if (result.missed.isNotEmpty()) {
                    Column(Modifier.padding(top = 14.dp).appear(6).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Sefira.Surface).padding(16.dp)) {
                        Text("IN REVIEW FROM TOMORROW", style = MaterialTheme.typography.labelMedium, color = Sefira.TextMuted)
                        Text(result.missed.joinToString(", "), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 6.dp))
                    }
                }
            }
            val next = if (onPath && result.asked > 0) nextOnPath(now, level.number) else null
            if (next != null) {
                ChunkyButton(next.first, { onNext(next.second) }, Modifier.fillMaxWidth())
                TextButton(onClick = onDone, modifier = Modifier.align(Alignment.CenterHorizontally)) { Text("Done for now", color = Sefira.TextDim) }
            } else {
                ChunkyButton("Done", onDone, Modifier.fillMaxWidth())
                Spacer(Modifier.height(16.dp))
            }
        }
        Confetti(go && good)
    }
}

private data class TopicChange(val title: String, val was: TopicState, val now: TopicState)

/** Topics whose state this lesson changed: gaps first, then what got better. */
private fun topicChanges(before: Progress, now: Progress): List<TopicChange> {
    val was = before.path.levels.flatMap { it.topics }.associate { it.topic.id to it.state }
    return now.path.levels.flatMap { it.topics }
        .map { TopicChange(it.topic.title, was[it.topic.id] ?: TopicState.UNTESTED, it.state) }
        .filter { it.was != it.now && !(it.was == TopicState.UNTESTED && it.now == TopicState.GROWING) }
        .sortedBy { it.now }
}

@Composable
private fun TopicChangeRow(change: TopicChange) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        TopicDot(change.was)
        Icon(Icons.AutoMirrored.Rounded.ArrowForward, "became", tint = Sefira.TextMuted, modifier = Modifier.padding(horizontal = 4.dp).size(14.dp))
        TopicDot(change.now)
        Spacer(Modifier.width(12.dp))
        Text(change.title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(8.dp))
        Text(
            if (change.now == TopicState.GROWING && change.was == TopicState.GAP) "Closed" else change.now.label,
            style = MaterialTheme.typography.bodySmall, color = Sefira.TextDim,
        )
    }
}

/** The button that keeps the learner on the path, or null when there is nothing left to do in [level]. */
private fun nextOnPath(progress: Progress, level: Int): Pair<String, LessonRequest>? {
    val current = progress.path.current ?: return null
    val path = progress.path.of(level)?.takeIf { it.next != NextStep.KEEP } ?: current
    val number = path.level.number
    return when (path.next) {
        NextStep.CHECK -> "Find your gaps in ${path.level.name}" to LessonRequest(LessonType.CHECK, number)
        NextStep.FIX -> "Close a gap" to LessonRequest(LessonType.LESSON, number)
        NextStep.TEST -> "Take the ${path.level.name} test" to LessonRequest(LessonType.TEST, number)
        NextStep.KEEP -> null
    }
}

@Composable
private fun ResultTile(label: String, color: Color, modifier: Modifier, value: @Composable () -> Unit) {
    Column(
        modifier.clip(RoundedCornerShape(20.dp)).background(color.copy(alpha = 0.14f)).padding(vertical = 14.dp, horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(label.uppercase(), style = MaterialTheme.typography.labelSmall, color = color, textAlign = TextAlign.Center)
        Spacer(Modifier.height(4.dp))
        value()
    }
}

/** Microphone permission helpers for the speaking exercise. */
object MicPermission {
    fun check(context: Context) =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    @Composable
    fun rememberRequest(onResult: (Boolean) -> Unit): () -> Unit {
        val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission(), onResult)
        return { launcher.launch(Manifest.permission.RECORD_AUDIO) }
    }
}
