package com.muthukumar.fluency.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Abc
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.CompareArrows
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.automirrored.rounded.Notes
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Hearing
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Quiz
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.muthukumar.fluency.design.Sefira
import com.muthukumar.fluency.EnglishNav
import com.muthukumar.fluency.data.EnglishRepository
import com.muthukumar.fluency.domain.LessonRequest
import com.muthukumar.fluency.domain.LessonType
import com.muthukumar.fluency.ui.components.SoftCard
import com.muthukumar.fluency.ui.components.TopicDot
import com.muthukumar.fluency.ui.components.appear
import com.muthukumar.fluency.ui.components.pressable

data class PracticeLook(val icon: ImageVector, val color: Color)

fun practiceLook(t: LessonType): PracticeLook = when (t) {
    LessonType.CHECK, LessonType.LESSON, LessonType.TEST -> PracticeLook(Icons.Rounded.WbSunny, Sefira.Flame)
    LessonType.REVIEW -> PracticeLook(Icons.Rounded.Replay, Sefira.Sky)
    LessonType.VOCAB -> PracticeLook(Icons.Rounded.Quiz, Sefira.Amber)
    LessonType.RECALL -> PracticeLook(Icons.Rounded.Keyboard, Sefira.Coral)
    LessonType.GRAMMAR -> PracticeLook(Icons.Rounded.EditNote, Sefira.Violet)
    LessonType.CONFUSABLES -> PracticeLook(Icons.AutoMirrored.Rounded.CompareArrows, Sefira.Rose)
    LessonType.IDIOMS -> PracticeLook(Icons.Rounded.FormatQuote, Sefira.Teal)
    LessonType.PHRASAL -> PracticeLook(Icons.Rounded.Shuffle, Sefira.Lime)
    LessonType.SPELL -> PracticeLook(Icons.Rounded.Hearing, Sefira.Sky)
    LessonType.DICTATION -> PracticeLook(Icons.AutoMirrored.Rounded.Notes, Sefira.Ocean)
    LessonType.SOUNDS -> PracticeLook(Icons.Rounded.GraphicEq, Sefira.Green)
    LessonType.BUILD -> PracticeLook(Icons.Rounded.Abc, Sefira.Gold)
    LessonType.SPEAK -> PracticeLook(Icons.Rounded.Mic, Sefira.Pink)
    LessonType.SHADOW -> PracticeLook(Icons.Rounded.RecordVoiceOver, Sefira.Yellow)
}

private val MODES = listOf(
    LessonType.VOCAB, LessonType.RECALL, LessonType.GRAMMAR, LessonType.CONFUSABLES,
    LessonType.SPELL, LessonType.DICTATION, LessonType.SOUNDS, LessonType.BUILD,
    LessonType.SPEAK, LessonType.SHADOW, LessonType.IDIOMS, LessonType.PHRASAL,
)

@Composable
fun PracticeScreen(nav: EnglishNav) {
    val context = LocalContext.current
    val progress by remember { EnglishRepository.get(context) }.progress.collectAsStateWithLifecycle()
    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(span = { GridItemSpan(2) }) {
            Column(Modifier.padding(start = 4.dp, top = 4.dp, bottom = 4.dp)) {
                Text("Practice", style = MaterialTheme.typography.headlineSmall)
                Text("New questions every round, a little harder as you get better.", style = MaterialTheme.typography.bodySmall, color = Sefira.TextDim)
            }
        }
        item(span = { GridItemSpan(2) }) {
            SoftCard(Modifier.fillMaxWidth().appear(0), tint = MaterialTheme.colorScheme.primary, onClick = nav.openRules) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconBlob(Icons.AutoMirrored.Rounded.MenuBook, MaterialTheme.colorScheme.primary, 50.dp)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f).padding(end = 8.dp)) {
                        Text("Rules", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "All ${progress.path.levels.sumOf { it.topics.size }}, from A1 to C2, with examples",
                            style = MaterialTheme.typography.bodySmall, color = Sefira.TextDim,
                        )
                    }
                    Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, tint = MaterialTheme.colorScheme.primary)
                }
            }
        }
        itemsIndexed(MODES) { i, t ->
            val look = practiceLook(t)
            Column(
                Modifier
                    .appear(i)
                    .fillMaxWidth()
                    .aspectRatio(1f / LocalDensity.current.fontScale.coerceAtLeast(1f)) // larger text needs a taller card
                    .clip(RoundedCornerShape(24.dp))
                    .background(Sefira.Surface)
                    .background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(look.color.copy(alpha = 0.22f), Color.Transparent)))
                    .pressable({ nav.startLesson(LessonRequest(t)) })
                    .padding(16.dp),
            ) {
                IconBlob(look.icon, look.color, 50.dp)
                Spacer(Modifier.weight(1f))
                Text(t.title, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(2.dp))
                Text(t.subtitle, style = MaterialTheme.typography.bodySmall, color = Sefira.TextDim, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        progress.path.current?.let { current ->
            item(span = { GridItemSpan(2) }) {
                Column(Modifier.padding(top = 8.dp)) {
                    Text("${current.level.name} BY TOPIC", style = MaterialTheme.typography.labelMedium, color = Sefira.TextMuted, modifier = Modifier.padding(start = 4.dp, bottom = 10.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        current.topics.forEach { t ->
                            Row(
                                Modifier.clip(CircleShape).background(Sefira.Violet.copy(alpha = 0.14f))
                                    .pressable({ nav.startLesson(LessonRequest(LessonType.GRAMMAR, topic = t.topic.id)) })
                                    .padding(horizontal = 14.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                TopicDot(t.state, size = 10.dp)
                                Spacer(Modifier.width(8.dp))
                                Text(t.topic.title, style = MaterialTheme.typography.labelLarge, color = Sefira.Text)
                            }
                        }
                    }
                }
            }
        }
    }
}
