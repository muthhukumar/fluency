package com.muthukumar.fluency.ui.screens

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.muthukumar.fluency.EnglishNav
import com.muthukumar.fluency.data.ContentDb
import com.muthukumar.fluency.data.EnglishRepository
import com.muthukumar.fluency.data.Level
import com.muthukumar.fluency.data.PhraseKind
import com.muthukumar.fluency.design.Sefira
import com.muthukumar.fluency.domain.ItemIds
import com.muthukumar.fluency.domain.LessonRequest
import com.muthukumar.fluency.domain.LessonType
import com.muthukumar.fluency.ui.components.Legend
import com.muthukumar.fluency.ui.components.Squares
import com.muthukumar.fluency.ui.components.TopicDot
import com.muthukumar.fluency.ui.components.label
import com.muthukumar.fluency.ui.components.pressable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A group of things the app can ask, drawn as one card of squares. */
private class Shelf(val name: String, val title: String, val ids: List<Int>, val level: Level? = null)

private class Library(val questions: List<Shelf>, val words: List<Shelf>, val rest: List<Shelf>) {
    val all = questions + words + rest
    val size = all.sumOf { it.ids.size }
}

private fun library(db: ContentDb): Library {
    val topicsOf = db.topics.groupBy { it.level }
    fun phrases(kind: PhraseKind) = db.phrases(kind).sortedBy { it.level }.map { ItemIds.PHRASE + it.id }
    return Library(
        questions = Level.entries.map { l ->
            Shelf(l.name, l.title, topicsOf[l.number].orEmpty().flatMap { db.questionIds[it.id].orEmpty() }.map { ItemIds.QUESTION + it }, l)
        },
        words = Level.entries.map { l -> Shelf(l.name, l.title, db.wordIds[l.number].orEmpty()) },
        rest = listOf(
            Shelf("Idioms", "", phrases(PhraseKind.IDIOM)),
            Shelf("Phrasal verbs", "", phrases(PhraseKind.PHRASAL)),
            Shelf("Similar sounds", "", db.soundPairs.map { ItemIds.SOUND + it.id }),
            Shelf("Sentences to build, type and say", "", Level.entries.flatMap { db.sentenceIds[it.number].orEmpty() }.map { ItemIds.SENTENCE + it }),
        ).filter { it.ids.isNotEmpty() },
    )
}

/** How much of everything in the app has come up so far, and what was right. */
@Composable
fun CoveredScreen(nav: EnglishNav) {
    val context = LocalContext.current
    val repo = remember { EnglishRepository.get(context) }
    val progress by repo.progress.collectAsStateWithLifecycle()
    val library by produceState<Library?>(null) { value = withContext(Dispatchers.IO) { library(ContentDb.get(context)) } }
    val lib = library ?: return
    // Only things that are still in the app: an answered question may have been taken out since.
    val covered = remember(lib, progress.seen) { lib.all.sumOf { s -> s.ids.count { it in progress.seen } } }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
        item {
            Column(Modifier.padding(start = 4.dp, top = 4.dp)) {
                Text("What you've covered", style = MaterialTheme.typography.headlineSmall)
                Text("%,d of %,d seen".format(covered, lib.size), style = MaterialTheme.typography.bodyMedium, color = Sefira.TextDim)
                Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Legend(Sefira.Green, "Right last time")
                    Legend(Sefira.Rose, "Wrong")
                    Legend(Sefira.SurfaceHighest, "To come")
                }
            }
        }
        shelves("QUESTIONS", lib.questions, progress.seen) { shelf -> Topics(shelf.level!!, nav) }
        shelves("WORDS", lib.words, progress.seen)
        shelves("EVERYTHING ELSE", lib.rest, progress.seen)
    }
}

private fun LazyListScope.shelves(title: String, shelves: List<Shelf>, seen: Map<Int, Boolean>, inside: (@Composable (Shelf) -> Unit)? = null) {
    item(key = title) {
        Text(title, style = MaterialTheme.typography.labelMedium, color = Sefira.TextMuted, modifier = Modifier.padding(start = 4.dp, top = 12.dp))
    }
    items(shelves, key = { "$title ${it.name}" }) { ShelfCard(it, seen, inside) }
}

@Composable
private fun ShelfCard(shelf: Shelf, seen: Map<Int, Boolean>, inside: (@Composable (Shelf) -> Unit)?) {
    val covered = remember(shelf, seen) { shelf.ids.count { it in seen } }
    // Squares of a shelf nobody has touched say nothing; they open on a tap.
    var open by rememberSaveable { mutableStateOf(false) }
    val drawn = covered > 0 || open
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Sefira.Surface)
            .pressable({ open = !open }, pressedScale = 0.99f).animateContentSize().padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(shelf.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, modifier = Modifier.widthIn(min = 30.dp))
            Text(shelf.title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(horizontal = 4.dp))
            Text("%,d of %,d".format(covered, shelf.ids.size), style = MaterialTheme.typography.bodySmall, color = Sefira.TextDim)
            if (inside != null || covered == 0) {
                Icon(
                    if (open) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, if (open) "Close" else "Open",
                    tint = Sefira.TextMuted, modifier = Modifier.padding(start = 4.dp).size(20.dp),
                )
            }
        }
        if (inside != null && open) inside(shelf)
        else if (drawn) BoxWithConstraints(Modifier.padding(top = 10.dp).fillMaxWidth()) { Squares(shelf.ids, seen, width = maxWidth) }
    }
}

/** The topics of a level, each with its own squares. */
@Composable
private fun Topics(level: Level, nav: EnglishNav) {
    val context = LocalContext.current
    val progress by remember { EnglishRepository.get(context) }.progress.collectAsStateWithLifecycle()
    val ids by produceState(emptyMap<Int, List<Int>>()) { value = withContext(Dispatchers.IO) { ContentDb.get(context).questionIds } }
    Column(Modifier.padding(top = 6.dp)) {
        progress.path.of(level.number)?.topics.orEmpty().forEach { t ->
            val mine = ids[t.topic.id].orEmpty().map { ItemIds.QUESTION + it }
            Column(
                Modifier.fillMaxWidth().pressable({ nav.startLesson(LessonRequest(LessonType.GRAMMAR, topic = t.topic.id)) }, pressedScale = 0.98f)
                    .padding(vertical = 8.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TopicDot(t.state, size = 12.dp)
                    Spacer(Modifier.width(10.dp))
                    Text(t.topic.title, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                    Text("${mine.count { it in progress.seen }} of ${mine.size}", style = MaterialTheme.typography.bodySmall, color = Sefira.TextDim)
                }
                Text(t.state.label, style = MaterialTheme.typography.labelSmall, color = Sefira.TextMuted, modifier = Modifier.padding(start = 22.dp))
                Spacer(Modifier.height(6.dp))
                BoxWithConstraints(Modifier.padding(start = 22.dp).fillMaxWidth()) { Squares(mine, progress.seen, width = maxWidth) }
            }
        }
        Text("Tap a topic to practise it.", style = MaterialTheme.typography.bodySmall, color = Sefira.TextMuted, modifier = Modifier.padding(top = 4.dp))
    }
}
