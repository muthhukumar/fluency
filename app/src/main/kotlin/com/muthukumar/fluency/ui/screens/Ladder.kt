package com.muthukumar.fluency.ui.screens

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.muthukumar.fluency.design.Sefira
import com.muthukumar.fluency.domain.LessonRequest
import com.muthukumar.fluency.domain.LessonType
import com.muthukumar.fluency.domain.LevelPath
import com.muthukumar.fluency.domain.NextStep
import com.muthukumar.fluency.domain.PathState
import com.muthukumar.fluency.domain.TestResult
import com.muthukumar.fluency.ui.components.ChunkyButton
import com.muthukumar.fluency.ui.components.TopicDots
import com.muthukumar.fluency.ui.components.TopicLegend
import com.muthukumar.fluency.ui.components.pressable

/** The path as a ladder: A1 at the bottom, C2 at the top, and one level open to work on. */
@Composable
fun Ladder(path: PathState, start: (LessonRequest) -> Unit, modifier: Modifier = Modifier) {
    val current = path.current ?: return
    // Follows the learner up the ladder until they open another level themselves.
    var picked by rememberSaveable(current.level) { mutableStateOf(current.level) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(7.dp)) {
        path.levels.asReversed().forEach { level ->
            if (level.level == picked) OpenRung(level, path, start)
            else Rung(level, above = level.level > current.level) { picked = level.level }
        }
    }
}

@Composable
private fun Rung(path: LevelPath, above: Boolean, onOpen: () -> Unit) {
    val passed = path.pass
    Row(
        Modifier
            .fillMaxWidth()
            .alpha(if (above && passed == null) 0.6f else 1f)
            .clip(RoundedCornerShape(16.dp))
            .background(Sefira.Surface)
            .background(if (passed != null) Sefira.Green.copy(alpha = 0.15f) else Sefira.Surface)
            .pressable(onOpen, pressedScale = 0.98f)
            .heightIn(min = 48.dp)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LevelName(path)
        when {
            passed != null && path.gaps.isNotEmpty() -> Text(gapCount(path.gaps.size), style = MaterialTheme.typography.bodySmall, color = Sefira.Rose)
            passed != null -> Text("Passed ${passed.percent}%", style = MaterialTheme.typography.bodySmall, color = Sefira.Green)
            else -> Text("${path.topics.size} topics", style = MaterialTheme.typography.bodySmall, color = Sefira.TextDim)
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.LevelName(path: LevelPath) {
    Text(path.level.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.widthIn(min = 34.dp))
    Text(path.level.title, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f).padding(end = 8.dp))
}

private fun gapCount(n: Int) = if (n == 1) "1 gap" else "$n gaps"

@Composable
private fun OpenRung(path: LevelPath, all: PathState, start: (LessonRequest) -> Unit) {
    val accent = MaterialTheme.colorScheme.primary
    val level = path.level.number
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Sefira.Surface)
            .border(1.dp, accent.copy(alpha = 0.4f), RoundedCornerShape(22.dp)).animateContentSize().padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            LevelName(path)
            val left = path.untested.size
            Text(
                when {
                    path.pass != null && path.gaps.isEmpty() -> "Passed ${path.pass.percent}%"
                    path.next == NextStep.CHECK && left == path.topics.size -> "$left topics"
                    path.next == NextStep.CHECK -> "$left topics to check"
                    path.gaps.isNotEmpty() -> "${gapCount(path.gaps.size)} left"
                    else -> "No gaps"
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (path.pass != null && path.gaps.isEmpty()) Sefira.Green else Sefira.TextDim,
            )
        }
        Spacer(Modifier.height(12.dp))
        TopicDots(path.topics)
        if (path.untested.size < path.topics.size) TopicLegend(Modifier.padding(top = 10.dp))
        Spacer(Modifier.height(12.dp))

        val step = nextStep(path, all)
        Text(
            buildAnnotatedString {
                append(step.before)
                withStyle(SpanStyle(color = Sefira.Text, fontWeight = FontWeight.SemiBold)) { append(step.what) }
            },
            style = MaterialTheme.typography.bodyMedium, color = Sefira.TextDim,
        )
        path.tests.lastOrNull()?.takeIf { path.pass == null }?.let {
            Text(
                "Last test: ${it.percent}%, ${TestResult.PASS_PERCENT}% passes",
                style = MaterialTheme.typography.bodySmall, color = Sefira.TextMuted, modifier = Modifier.padding(top = 2.dp),
            )
        }
        Spacer(Modifier.height(12.dp))
        ChunkyButton(step.button, { start(LessonRequest(step.type, level)) }, Modifier.fillMaxWidth())
    }
}

private class LadderStep(val before: String, val what: String, val button: String, val type: LessonType)

private fun nextStep(path: LevelPath, all: PathState): LadderStep {
    val started = path.untested.size < path.topics.size
    return when (path.next) {
        NextStep.CHECK -> LadderStep("Next: ", "find your gaps, one question per topic", if (started) "Continue the check" else "Start the check", LessonType.CHECK)
        NextStep.FIX -> LadderStep("Next: fix ", all.focus(path.level.number, 1).first().topic.title, "Continue", LessonType.LESSON)
        NextStep.TEST -> LadderStep("Next: ", "the ${path.level.name} test, all new questions", "Take the test", LessonType.TEST)
        NextStep.KEEP -> LadderStep("Keep it: ", all.focus(path.level.number, 1).first().topic.title, "Practise ${path.level.name}", LessonType.LESSON)
    }
}
