package com.muthukumar.fluency.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.muthukumar.fluency.design.Sefira
import com.muthukumar.fluency.EnglishNav
import com.muthukumar.fluency.data.Accent
import com.muthukumar.fluency.data.Backup
import com.muthukumar.fluency.data.BackupState
import com.muthukumar.fluency.data.EnglishRepository
import com.muthukumar.fluency.data.Goal
import com.muthukumar.fluency.reminder.EnglishReminder
import com.muthukumar.fluency.speech.Voice
import com.muthukumar.fluency.ui.components.ChunkyButton
import com.muthukumar.fluency.ui.components.appear
import com.muthukumar.fluency.ui.components.pressable
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
fun SettingsScreen(nav: EnglishNav) {
    val context = LocalContext.current
    val repo = remember { EnglishRepository.get(context) }
    val s by repo.settings.collectAsStateWithLifecycle()
    var confirmReset by remember { mutableStateOf(false) }
    var restoring by remember { mutableStateOf<Backup?>(null) }
    /** What the last backup did, kept on screen until the next one. */
    var backupNote by remember { mutableStateOf<BackupNote?>(null) }
    val backups by repo.backupState.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val saveFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            backupNote = runCatching { repo.export(uri) }.fold(
                { BackupNote("Saved: $it.") },
                { BackupNote("Nothing was saved. ${it.message ?: "The file couldn't be written."}", failed = true) },
            )
        }
    }
    val openFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            backupNote = null
            runCatching { repo.readBackup(uri) }
                .onSuccess { restoring = it }
                .onFailure { backupNote = BackupNote("Nothing was changed. ${it.message ?: "The file couldn't be read."}", failed = true) }
        }
    }
    val notif = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        repo.updateSettings { it.copy(reminder = granted) }
        EnglishReminder.sync(context)
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = nav.back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
            Text("Settings", style = MaterialTheme.typography.headlineSmall)
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Section("Daily goal") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Goal.entries.forEach { g ->
                        Segment("${g.xp} XP", g.title, s.dailyGoal == g.xp, Modifier.weight(1f)) { repo.updateSettings { it.copy(dailyGoal = g.xp) } }
                    }
                }
                Text(
                    Goal.entries.firstOrNull { it.xp == s.dailyGoal }?.time.orEmpty(),
                    style = MaterialTheme.typography.bodySmall, color = Sefira.TextDim, modifier = Modifier.padding(top = 8.dp),
                )
            }
            Section("Accent") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Accent.entries.forEach { a ->
                        Segment(a.label, a.tag, s.accent == a, Modifier.weight(1f)) {
                            repo.updateSettings { it.copy(accent = a) }
                            Voice.get(context).configure(a, s.speechRate)
                            Voice.get(context).speak("Hello! How are you today?")
                        }
                    }
                }
                Text(
                    "The accent the app speaks with, and the one it expects from you in Speak.",
                    style = MaterialTheme.typography.bodySmall, color = Sefira.TextDim, modifier = Modifier.padding(top = 8.dp),
                )
                Spacer(Modifier.height(4.dp))
                SwitchRow("Speak automatically", "Read new words and answers aloud. Speaker buttons still work when this is off.", s.autoSpeak) { on ->
                    repo.updateSettings { it.copy(autoSpeak = on) }
                }
                Spacer(Modifier.height(10.dp))
                Text("Speaking speed  ·  ${"%.1f".format(s.speechRate)}×", style = MaterialTheme.typography.bodyMedium, color = Sefira.TextDim)
                Slider(
                    value = s.speechRate,
                    onValueChange = { v -> repo.updateSettings { it.copy(speechRate = (v * 10).toInt() / 10f) } },
                    onValueChangeFinished = {
                        Voice.get(context).configure(s.accent, s.speechRate)
                        Voice.get(context).speak("This is how fast I will speak.")
                    },
                    valueRange = 0.5f..1.5f,
                )
                Text(
                    "Uses your phone's offline text-to-speech. If words sound robotic, install a higher-quality English voice in Settings › Accessibility › Text-to-speech.",
                    style = MaterialTheme.typography.bodySmall, color = Sefira.TextMuted,
                )
            }
            Section("Reminders & feel") {
                SwitchRow("Daily reminder", "A gentle nudge if you haven't practised", s.reminder) { on ->
                    if (on && Build.VERSION.SDK_INT >= 33) notif.launch(Manifest.permission.POST_NOTIFICATIONS)
                    else { repo.updateSettings { it.copy(reminder = on) }; EnglishReminder.sync(context) }
                }
                if (s.reminder) {
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Remind me at", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                        IconButton(onClick = { repo.updateSettings { it.copy(reminderHour = (it.reminderHour + 23) % 24) }; EnglishReminder.sync(context) }) { Icon(Icons.Rounded.Remove, "Earlier") }
                        Text("%02d:00".format(s.reminderHour), style = MaterialTheme.typography.titleMedium)
                        IconButton(onClick = { repo.updateSettings { it.copy(reminderHour = (it.reminderHour + 1) % 24) }; EnglishReminder.sync(context) }) { Icon(Icons.Rounded.Add, "Later") }
                    }
                }
                SwitchRow("Haptic feedback", "Little buzzes for right and wrong answers", s.haptics) { on -> repo.updateSettings { it.copy(haptics = on) } }
            }
            Section("Your progress") {
                repo.backupPlace?.let { place ->
                    SwitchRow("Back up automatically", "When you put the app away, to $place on this phone. The last 7 days you practised are kept, even if you uninstall Fluency.", s.autoBackup, repo::setAutoBackup)
                    if (s.autoBackup) BackupLine(backups, place) { repo.backUpNow() }
                    Spacer(Modifier.height(10.dp))
                }
                Text(
                    "A backup file holds every answer, your path, reviews and saved words. Keep one outside this phone.",
                    style = MaterialTheme.typography.bodySmall, color = Sefira.TextDim,
                )
                Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Segment("Save a backup", "to a file", false, Modifier.weight(1f)) { saveFile.launch("fluency-${LocalDate.now()}.json") }
                    Segment("Load a backup", "from a file", false, Modifier.weight(1f)) { openFile.launch(arrayOf("application/json", "text/*", "application/octet-stream")) }
                }
                backupNote?.let {
                    Text(it.text, style = MaterialTheme.typography.bodySmall, color = if (it.failed) Sefira.Red else Sefira.Green, modifier = Modifier.padding(top = 10.dp))
                }
                TextButton(onClick = { confirmReset = true }, modifier = Modifier.padding(top = 4.dp)) { Text("Reset progress", color = Sefira.Red) }
            }
            Section("About") {
                Text(
                    "Everything works offline. Dictionary: Open English WordNet (CC BY 4.0) and Princeton WordNet. " +
                        "Pronunciations: CMU Pronouncing Dictionary. Example sentences: Tatoeba (CC BY 2.0 FR). " +
                        "Word frequencies: FrequencyWords / OpenSubtitles (CC BY-SA 4.0).",
                    style = MaterialTheme.typography.bodySmall, color = Sefira.TextMuted,
                )
            }
        }
    }
    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text("Reset all progress?") },
            text = {
                val copy = repo.backupPlace?.takeIf { s.autoBackup }
                Text(
                    "Your path, levels, reviews, XP and streak will be cleared. Saved words and settings stay. " +
                        if (copy != null) "A copy goes to $copy first." else "Save a backup first if you may want them back.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmReset = false
                    scope.launch {
                        backupNote = runCatching { repo.resetProgress().await() }.fold(
                            { BackupNote("Your progress was reset.") },
                            { BackupNote("Nothing was reset. ${it.message ?: "The progress couldn't be cleared."}", failed = true) },
                        )
                    }
                }) { Text("Reset", color = Sefira.Red) }
            },
            dismissButton = { TextButton(onClick = { confirmReset = false }) { Text("Cancel") } },
        )
    }
    restoring?.let { backup ->
        AlertDialog(
            onDismissRequest = { restoring = null },
            title = { Text("Load this backup?") },
            text = {
                val lost = backup.unknown
                Text(
                    "It holds ${backup.summary}. It replaces all the progress on this phone." +
                        if (lost > 0) " $lost of its words aren't in this dictionary and are left out." else "",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    restoring = null
                    scope.launch {
                        backupNote = runCatching { repo.restore(backup) }.fold(
                            { BackupNote("Loaded: ${backup.summary}.") },
                            { BackupNote("Nothing was changed. ${it.message ?: "The backup couldn't be written."}", failed = true) },
                        )
                    }
                }) { Text("Replace my progress") }
            },
            dismissButton = { TextButton(onClick = { restoring = null }) { Text("Cancel") } },
        )
    }
}

/** What the automatic backup did last, is doing, or couldn't do. */
@Composable
private fun BackupLine(b: BackupState, place: String, onRetry: () -> Unit) {
    val text = when {
        b.writing -> "Writing your progress to $place"
        b.error != null -> "The last backup didn't work. ${b.error}" + if (b.savedAt > 0) " The one from ${whenSaid(b.savedAt)} is still there." else ""
        b.savedAt == 0L -> "No backup yet. The first one is made after your first answer."
        else -> "Backed up ${whenSaid(b.savedAt)}: ${b.saved}."
    }
    val color = when { b.writing -> Sefira.TextDim; b.error != null -> Sefira.Red; b.savedAt == 0L -> Sefira.TextDim; else -> Sefira.Green }
    Text(text, style = MaterialTheme.typography.bodySmall, color = color, modifier = Modifier.padding(top = 4.dp))
    if (b.error != null && !b.writing) TextButton(onClick = onRetry) { Text("Try again") }
}

/** "today at 18:52", "yesterday at 21:10" or "3 Dec at 07:30", in the phone's own way of writing times. */
private fun whenSaid(at: Long, now: LocalDateTime = LocalDateTime.now()): String {
    val then = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).toLocalDateTime()
    val day = when (then.toLocalDate()) {
        now.toLocalDate() -> "today"
        now.toLocalDate().minusDays(1) -> "yesterday"
        else -> then.format(DateTimeFormatter.ofPattern("d MMM"))
    }
    return "$day at ${then.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))}"
}

private class BackupNote(val text: String, val failed: Boolean = false)

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Sefira.Surface).padding(16.dp)) {
        Text(title.uppercase(), style = MaterialTheme.typography.labelMedium, color = Sefira.TextMuted)
        Spacer(Modifier.height(10.dp))
        content()
    }
}

@Composable
private fun ChoiceRow(title: String, subtitle: String, selected: Boolean, onClick: () -> Unit) {
    val accent = MaterialTheme.colorScheme.primary
    val bg by animateColorAsState(if (selected) accent.copy(alpha = 0.16f) else Sefira.Surface, label = "bg")
    Row(
        Modifier.fillMaxWidth().padding(vertical = 3.dp).clip(RoundedCornerShape(16.dp)).background(bg)
            .border(if (selected) 2.dp else 1.dp, if (selected) accent else Sefira.Outline, RoundedCornerShape(16.dp))
            .pressable(onClick, pressedScale = 0.98f).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Sefira.TextDim)
        }
        Box(Modifier.size(22.dp).clip(CircleShape).border(2.dp, if (selected) accent else Sefira.OutlineStrong, CircleShape), contentAlignment = Alignment.Center) {
            if (selected) Box(Modifier.size(12.dp).clip(CircleShape).background(accent))
        }
    }
}

@Composable
private fun Segment(title: String, subtitle: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val accent = MaterialTheme.colorScheme.primary
    val bg by animateColorAsState(if (selected) accent.copy(alpha = 0.18f) else Sefira.SurfaceHigh, label = "seg")
    Column(
        modifier.clip(RoundedCornerShape(16.dp)).background(bg)
            .border(if (selected) 2.dp else 0.dp, if (selected) accent else bg, RoundedCornerShape(16.dp))
            .pressable(onClick).padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(title, style = MaterialTheme.typography.titleSmall, color = if (selected) accent else Sefira.Text)
        Text(subtitle, style = MaterialTheme.typography.labelSmall, color = Sefira.TextDim)
    }
}

@Composable
private fun SwitchRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Sefira.TextDim)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

// ====================================================================== onboarding

@Composable
fun OnboardingScreen(onDone: (goal: Int) -> Unit) {
    var page by remember { mutableIntStateOf(0) }
    var goal by remember { mutableIntStateOf(Goal.REGULAR.xp) }
    Column(Modifier.fillMaxSize().padding(24.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.Center) {
            repeat(3) { i ->
                val w by androidx.compose.animation.core.animateDpAsState(if (i == page) 28.dp else 8.dp, label = "dot")
                Box(Modifier.padding(horizontal = 3.dp).height(8.dp).width(w).clip(CircleShape)
                    .background(if (i <= page) MaterialTheme.colorScheme.primary else Sefira.SurfaceHighest))
            }
        }
        AnimatedContent(
            page,
            transitionSpec = {
                val dir = if (targetState > initialState) 1 else -1
                (slideInHorizontally(tween(380, easing = FastOutSlowInEasing)) { it / 2 * dir } + fadeIn()) togetherWith
                    (slideOutHorizontally(tween(300)) { -it / 3 * dir } + fadeOut())
            },
            modifier = Modifier.weight(1f),
            label = "onboarding",
        ) { p ->
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.Center) {
                when (p) {
                    0 -> Welcome()
                    1 -> {
                        Text("You start at A1", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.appear(0))
                        Text(
                            "Even if your English is good: gaps hide in the basics, and the higher levels stand on them.",
                            style = MaterialTheme.typography.bodyLarge, color = Sefira.TextDim, modifier = Modifier.padding(top = 6.dp, bottom = 18.dp).appear(1),
                        )
                        listOf(
                            "Check" to "One question per topic finds what you don't know yet.",
                            "Close the gaps" to "You try first. After a mistake you see the rule, then new questions on it.",
                            "Test" to "85% on questions you've never seen opens the next level, up to C2.",
                        ).forEachIndexed { i, (title, text) ->
                            Row(Modifier.padding(vertical = 8.dp).appear(i + 2)) {
                                Text("${i + 1}", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.width(32.dp))
                                Column {
                                    Text(title, style = MaterialTheme.typography.titleMedium)
                                    Text(text, style = MaterialTheme.typography.bodyMedium, color = Sefira.TextDim)
                                }
                            }
                        }
                        Text(
                            "Know a level already? Its check takes 5 minutes, and you can open any level.",
                            style = MaterialTheme.typography.bodyMedium, color = Sefira.TextDim, modifier = Modifier.padding(top = 12.dp).appear(5),
                        )
                    }
                    else -> {
                        Text("Pick a daily goal", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.appear(0))
                        Text("Small and steady wins. You can change it any time.", style = MaterialTheme.typography.bodyMedium, color = Sefira.TextDim, modifier = Modifier.padding(top = 6.dp, bottom = 18.dp).appear(1))
                        Goal.entries.forEachIndexed { i, g ->
                            Box(Modifier.appear(i + 2)) { ChoiceRow("${g.title} · ${g.xp} XP a day", g.time, goal == g.xp) { goal = g.xp } }
                        }
                    }
                }
            }
        }
        ChunkyButton(
            when (page) { 0 -> "Get started"; 1 -> "Continue"; else -> "Start learning" },
            { if (page < 2) page++ else onDone(goal) },
            Modifier.fillMaxWidth(),
        )
        if (page > 0) {
            TextButton(onClick = { page-- }, modifier = Modifier.align(Alignment.CenterHorizontally)) { Text("Back", color = Sefira.TextDim) }
        } else {
            Spacer(Modifier.height(48.dp))
        }
    }
}

@Composable
private fun Welcome() {
    val t = rememberInfiniteTransition(label = "bob")
    val bob by t.animateFloat(-6f, 6f, infiniteRepeatable(tween(1400, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "bob")
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(150.dp).offset(y = bob.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.size(150.dp).clip(RoundedCornerShape(48.dp)).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)))
            Box(Modifier.size(110.dp).clip(RoundedCornerShape(36.dp)).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
                Text("Aa", style = MaterialTheme.typography.displayMedium.copy(fontSize = 48.sp), color = Sefira.Bg)
            }
        }
        Spacer(Modifier.height(32.dp))
        Text("Better English,\na little every day", style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center, modifier = Modifier.appear(1))
        Spacer(Modifier.height(12.dp))
        Text(
            "New words, grammar, listening and speaking — in five-minute lessons. Everything works offline.",
            style = MaterialTheme.typography.bodyLarge, color = Sefira.TextDim, textAlign = TextAlign.Center, modifier = Modifier.appear(2),
        )
    }
}
