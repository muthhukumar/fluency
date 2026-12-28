package com.muthukumar.fluency.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.muthukumar.fluency.EnglishNav
import com.muthukumar.fluency.data.EnglishRepository
import com.muthukumar.fluency.data.Level
import com.muthukumar.fluency.data.Topic
import com.muthukumar.fluency.design.Sefira
import com.muthukumar.fluency.domain.LessonRequest
import com.muthukumar.fluency.domain.LessonType
import com.muthukumar.fluency.domain.TextKit
import com.muthukumar.fluency.domain.TopicProgress
import com.muthukumar.fluency.ui.components.TopicDot
import com.muthukumar.fluency.ui.components.label
import com.muthukumar.fluency.ui.components.pressable
import com.muthukumar.fluency.ui.session.Example

/** Every rule to read, one long page for each level. It opens on the level being worked on. */
@Composable
fun RulesScreen(nav: EnglishNav) {
    val context = LocalContext.current
    val progress by remember { EnglishRepository.get(context) }.progress.collectAsStateWithLifecycle()
    var level by rememberSaveable { mutableStateOf(progress.path.current?.level ?: Level.A1) }
    // Each level keeps its own place on the page.
    val places = Level.entries.map { rememberLazyListState() }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = nav.back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
            Text("Rules", style = MaterialTheme.typography.headlineSmall)
        }
        Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            Level.entries.forEach { l ->
                val on = l == level
                Text(
                    l.name,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (on) Sefira.Bg else Sefira.TextDim,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f).clip(CircleShape)
                        .background(if (on) MaterialTheme.colorScheme.primary else Sefira.Surface)
                        .pressable({ level = l })
                        .semantics { selected = on }
                        .padding(vertical = 9.dp),
                )
            }
        }
        LazyColumn(state = places[level.ordinal], contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp)) {
            itemsIndexed(progress.path.of(level.number)?.topics.orEmpty(), key = { _, t -> t.topic.id }) { i, t ->
                if (i > 0) HorizontalDivider(color = Sefira.SurfaceHigh)
                RuleEntry(t) { nav.startLesson(LessonRequest(LessonType.GRAMMAR, topic = t.topic.id)) }
            }
        }
    }
}

@Composable
private fun RuleEntry(progress: TopicProgress, practise: () -> Unit) {
    val topic = progress.topic
    Column(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TopicDot(progress.state, Modifier.semantics { contentDescription = progress.state.label }, size = 12.dp)
            Spacer(Modifier.width(10.dp))
            Text(topic.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f).padding(vertical = 10.dp))
            Text(
                "Practise",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.pressable(practise).padding(start = 14.dp, top = 12.dp, bottom = 12.dp),
            )
        }
        Text(topic.rule, style = MaterialTheme.typography.bodyMedium, color = Sefira.TextDim, modifier = Modifier.padding(bottom = 8.dp))
        Correction(topic)
    }
}

/** The topic's mistake corrected in red pen: the wrong words struck out, the right ones written in. */
@Composable
private fun Correction(topic: Topic) {
    val fix = remember(topic) { TextKit.fix(topic.bad, topic.good) }
    if (fix == null) {
        Example(topic.good, true)
        Example(topic.bad, false)
        return
    }
    val parts = listOf(
        fix.before to SpanStyle(),
        fix.wrong to SpanStyle(color = Sefira.Rose, textDecoration = TextDecoration.LineThrough),
        fix.right to SpanStyle(color = Sefira.Green, fontWeight = FontWeight.Bold),
        fix.after to SpanStyle(),
    ).filter { (text, _) -> text.isNotEmpty() }
    Text(
        buildAnnotatedString {
            parts.forEachIndexed { i, (text, style) ->
                if (i > 0) append(' ')
                withStyle(style) { append(text) }
            }
        },
        style = MaterialTheme.typography.bodyLarge,
        // Read aloud, a corrected sentence would be neither of the two.
        modifier = Modifier.semantics { contentDescription = "Right: ${topic.good} Wrong: ${topic.bad}" },
    )
}
