package com.muthukumar.fluency

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.muthukumar.fluency.data.EnglishRepository
import com.muthukumar.fluency.data.SearchResult
import com.muthukumar.fluency.design.ModuleAccent
import com.muthukumar.fluency.design.Sefira
import com.muthukumar.fluency.design.SefiraTheme
import com.muthukumar.fluency.speech.Voice
import com.muthukumar.fluency.ui.screens.HitRow
import com.muthukumar.fluency.ui.screens.WordDetailScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** "Look up in Fluency" for text selected in any app. Going back returns to that app. */
class LookupActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        val text = intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString().orEmpty().trim().trim { !it.isLetterOrDigit() }
        setContent { SefiraTheme(ModuleAccent.English.color) { Lookup(text, ::finish) } }
    }

    override fun onStop() {
        super.onStop()
        EnglishRepository.get(this).backUpNow()
    }
}

@Composable
private fun Lookup(text: String, close: () -> Unit) {
    val context = LocalContext.current
    val repo = remember { EnglishRepository.get(context) }
    val content by repo.content.collectAsStateWithLifecycle()
    val failed by repo.contentError.collectAsStateWithLifecycle()
    val settings by repo.settings.collectAsStateWithLifecycle()
    val words = remember { mutableStateListOf<Int>() }
    /** Shown when the text isn't exactly one word of the dictionary. */
    var similar by remember { mutableStateOf<SearchResult?>(null) }
    var several by remember { mutableStateOf(false) }

    LaunchedEffect(settings.accent, settings.speechRate) { Voice.get(context).configure(settings.accent, settings.speechRate) }
    LaunchedEffect(content) {
        val db = content ?: return@LaunchedEffect
        val found = withContext(Dispatchers.IO) { db.lookupIds(text) }
        if (found.size == 1) { words += found; return@LaunchedEffect }
        several = found.isNotEmpty()
        similar = withContext(Dispatchers.IO) {
            when {
                several -> SearchResult(db.entries(found))
                // A sentence was selected: offer its words one by one.
                ' ' in text -> SearchResult(db.entries(text.split(Regex("[^A-Za-z'’-]+")).filter { it.length > 1 }.mapNotNull(db::lookupId).distinct().take(40)))
                else -> db.search(text)
            }
        }
    }
    fun back() { if (words.size > 1 || (words.isNotEmpty() && similar != null)) words.removeAt(words.lastIndex) else close() }
    BackHandler(onBack = ::back)

    val nav = remember { EnglishNav(openWord = { words += it }, startLesson = {}, openRules = {}, openSettings = {}, back = ::back) }
    Surface(Modifier.fillMaxSize(), color = Sefira.Bg, contentColor = Sefira.Text) {
        Box(Modifier.safeDrawingPadding()) {
            val word = words.lastOrNull()
            if (word != null) return@Box WordDetailScreen(word, nav)
            Column {
                Row(Modifier.padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = close) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
                    Text(text.take(60), style = MaterialTheme.typography.titleLarge, maxLines = 1)
                }
                val found = similar
                val note = when {
                    failed -> "The dictionary couldn't be unpacked. Free some storage, then open Fluency."
                    content == null -> "Unpacking the dictionary"
                    found == null -> null
                    found.hits.isEmpty() -> "“${text.take(60)}” isn't in the dictionary."
                    several -> "It can be one of these:"
                    ' ' in text -> "Words in this text"
                    found.guessed -> "Not in the dictionary. Did you mean:"
                    else -> "Not a word by itself. Words that start like it:"
                }
                if (note != null) Text(note, color = Sefira.TextDim, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
                LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(found?.hits.orEmpty(), key = { it.id }) { HitRow(it, Modifier) { words += it.id } }
                }
            }
        }
    }
}
