package com.muthukumar.fluency

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.muthukumar.fluency.data.Backup
import com.muthukumar.fluency.data.BackupFolder
import com.muthukumar.fluency.data.EnglishRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
class AutoBackupTest {
    /** A folder in memory that can be full. */
    private class Folder : BackupFolder {
        val kept = sortedMapOf<String, ByteArray>()
        var full = false
        var writes = 0
        override val name = "Download/Fluency"
        override fun files() = kept.keys.toList()
        override fun write(file: String, content: ByteArray) {
            if (full) throw IOException("write failed: ENOSPC (No space left on device)")
            writes++
            kept[file] = content
        }
        override fun delete(file: String) { kept -= file }
        fun daily() = kept.keys.filter { "-before-" !in it }
        fun read(file: String) = Backup.fromJson(kept.getValue(file).decodeToString(), content::findCard)
    }

    private val folder = Folder()
    private val clock = TestClock()
    private fun start() = EnglishRepository(ApplicationProvider.getApplicationContext<Context>(), Dispatchers.Unconfined, clock, folder) { content }
    private fun word(text: String) = content.lookupId(text)!!

    @Test fun puttingTheAppAwayBacksUpWhatWasLearned() {
        val repo = start()
        repo.backUpNow()
        assertEquals("nothing learned, nothing written", 0, folder.writes)

        repo.learn(word("harvest"))
        assertTrue(repo.backupState.value.pending)
        repo.backUpNow()
        assertEquals(listOf(word("harvest")), folder.read(folder.daily().single()).cards.map { it.id })
        val state = repo.backupState.value
        assertFalse(state.pending)
        assertNull(state.error)
        assertTrue(state.saved, "1 word in review" in state.saved)

        repo.backUpNow()
        assertEquals("nothing new, nothing written", 1, folder.writes)
    }

    @Test fun oneFileADayAndTheLastSevenDays() {
        val repo = start()
        val words = listOf("harvest", "zebra", "abandon", "bear", "leave", "walk", "study", "evening", "colour")
        for (w in words) {
            repo.setSaved(word(w), true)
            repo.backUpNow()
            clock.nextDay()
        }
        assertEquals(7, folder.daily().size)
        assertEquals("the newest has everything", words.size, folder.read(folder.daily().last()).saved.size)
        assertEquals("the oldest two are gone", 3, folder.read(folder.daily().first()).saved.size)
        folder.kept["holiday.json"] = ByteArray(0)
        repeat(2) { repo.addXp(10); repo.backUpNow() }
        assertEquals("still one file for the day", folder.daily().filter { it != "holiday.json" }.size, folder.daily().filter { it != "holiday.json" }.map { it.take(18) }.distinct().size)
        assertTrue("other files are left alone", "holiday.json" in folder.kept)
    }

    @Test fun whatThePhoneCutShortIsBackedUpAtTheNextStart() {
        start().learn(word("harvest"))
        assertEquals(0, folder.writes)
        val again = start()
        assertEquals(1, folder.writes)
        assertFalse(again.backupState.value.pending)
        start()
        assertEquals("only once", 1, folder.writes)
    }

    @Test fun aFullPhoneIsSaidAndTheOldBackupStays() {
        val repo = start()
        repo.learn(word("harvest"))
        repo.backUpNow()
        val good = folder.daily()
        folder.full = true
        repo.learn(word("zebra"))
        repo.backUpNow()
        assertEquals(good, folder.daily())
        assertEquals("The phone's storage is full.", repo.backupState.value.error)
        assertTrue(repo.backupState.value.savedAt > 0)
        assertEquals("still known after a restart", "The phone's storage is full.", start().backupState.value.error)

        folder.full = false
        repo.backUpNow()
        assertNull(repo.backupState.value.error)
        assertEquals(2, folder.read(folder.daily().single()).cards.size)
    }

    @Test fun aResetKeepsACopyAndDoesNotEmptyTheBackup() = runTest {
        val repo = start()
        repo.learn(word("harvest"))
        repo.backUpNow()
        val daily = folder.daily()
        repo.resetProgress().await()
        repo.backUpNow()
        assertEquals("an empty app doesn't replace a real backup", daily, folder.daily())
        val copy = folder.kept.keys.single { it.endsWith("-before-reset.json") }
        assertEquals(listOf(word("harvest")), folder.read(copy).cards.map { it.id })
        repo.restore(folder.read(copy))
        assertEquals(listOf(word("harvest")), repo.progress.value.cards.keys.toList())
    }

    @Test fun withoutRoomForTheCopyNothingIsResetOrLoaded() = runTest {
        val repo = start()
        repo.learn(word("harvest"))
        repo.backUpNow()
        val other = folder.read(folder.daily().single())
        repo.learn(word("zebra"))
        val before = repo.progress.value
        folder.full = true
        listOf(runCatching { repo.resetProgress().await() }, runCatching { repo.restore(other) }).forEach {
            assertEquals("The copy to Download/Fluency couldn't be made first. The phone's storage is full.", it.exceptionOrNull()?.message)
        }
        assertEquals(before, repo.progress.value)
    }

    @Test fun turnedOffItWritesNothingAndTurnedOnItStartsAtOnce() = runTest {
        val repo = start()
        repo.setAutoBackup(false)
        repo.learn(word("harvest"))
        repo.backUpNow()
        repo.resetProgress().await()
        assertEquals(0, folder.writes)
        assertFalse(start().settings.value.autoBackup)
        repo.learn(word("zebra"))
        repo.setAutoBackup(true)
        assertEquals(1, folder.writes)
    }
}
