package org.futo.inputmethod.latin.kbfr

import org.futo.inputmethod.latin.uix.actions.clipboard.ClipboardEntry
import org.futo.inputmethod.latin.uix.actions.clipboard.ClipboardPins
import org.futo.inputmethod.latin.uix.actions.clipboard.canPin
import org.futo.inputmethod.latin.uix.actions.clipboard.mergeImportedClipboard
import org.futo.inputmethod.latin.uix.actions.clipboard.recordClipboardCopy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ClipboardPinsTest {
    @get:Rule val folder = TemporaryFolder()

    private fun clip(text: String, pinned: Boolean = false, sensitive: Boolean = false) =
        ClipboardEntry(100L, pinned, text, null, listOf("text/plain"), sensitive = sensitive)

    private fun pinFile() = File(folder.root, "clipboard-pins.json")

    @Test
    fun reconstructsOnlyOrdinaryTextPinsInHistoryOrder() {
        val first = clip("First note\nUne autre ligne", pinned = true)
        val second = clip("Second note 😀", pinned = true)
        val unpinned = clip("Temporary note")
        val flagged = clip("Text marked by its source", pinned = true, sensitive = true)
        val otp = clip("836292", pinned = true)
        val attachment = clip("Attachment", pinned = true).copy(backingFile = "example.png")

        val file = pinFile()
        ClipboardPins(file).write(listOf(first, unpinned, flagged, second, otp, attachment))

        assertEquals(listOf(first, second), ClipboardPins(file).read())
        val saved = file.readText()
        for (entry in listOf(unpinned, flagged, otp, attachment)) {
            assertFalse(saved.contains(requireNotNull(entry.text)))
        }
    }

    @Test
    fun unpinAndDeletionRemoveSavedCopies() {
        val first = clip("Unpin this note", pinned = true)
        val second = clip("Delete this note", pinned = true)
        val third = clip("Keep this note", pinned = true)
        val file = pinFile()
        val store = ClipboardPins(file)
        store.write(listOf(first, second, third))

        val history = ClipboardPins(file).read().toMutableList()
        history[0] = first.copy(pinned = false)
        history.remove(second)
        store.write(history)
        assertEquals(listOf(third), ClipboardPins(file).read())

        store.write(history.map { it.copy(pinned = false) })
        assertTrue(ClipboardPins(file).read().isEmpty())
    }

    @Test
    fun ignoresAnUncommittedSnapshotAfterReconstruction() {
        val committed = clip("Committed pin", pinned = true)
        val interrupted = clip("Interrupted pin", pinned = true)
        val file = pinFile()
        val pending = File(folder.root, "${file.name}.new")
        ClipboardPins(file).write(listOf(committed))
        ClipboardPins(pending).write(listOf(interrupted))

        assertEquals(listOf(committed), ClipboardPins(file).read())
        assertFalse(pending.exists())
    }

    @Test
    fun sensitiveCopyRevokesPinEvenWhenHistoryIsOff() {
        val pinned = clip("Unique ordinary text", pinned = true)
        val flaggedCopy = pinned.copy(pinned = false, sensitive = true)

        for (historyEnabled in listOf(true, false)) {
            val file = pinFile()
            val store = ClipboardPins(file)
            store.write(listOf(pinned))
            val history = ClipboardPins(file).read().toMutableList()

            assertTrue(history.recordClipboardCopy(flaggedCopy, historyEnabled))
            assertEquals(if (historyEnabled) listOf(flaggedCopy) else emptyList(), history)
            store.write(history)
            assertTrue(ClipboardPins(file).read().isEmpty())
        }
    }

    @Test
    fun unflaggedRecopyCannotBePinnedWhileStillLiveSensitive() {
        val ordinary = clip("Newly classified ordinary-looking text")
        val history = mutableListOf<ClipboardEntry>()
        history.recordClipboardCopy(ordinary.copy(sensitive = true), historyEnabled = false)
        assertTrue(history.isEmpty())

        val original = ClipboardExpiry.fromTimestamp(100L, 100L, 100L)
        val recopy = expiryForClipboardCopy(200L, recognized = false, existing = null, inherited = original,
            wallTime = 200L, elapsedTime = 200L)
        history.recordClipboardCopy(ordinary.copy(sensitive = recopy != null), historyEnabled = true)
        assertTrue(history.single().sensitive)
        assertFalse(history.single().canPin())

        history.recordClipboardCopy(ordinary, historyEnabled = true)
        assertTrue(history.single().canPin())
        assertFalse(history.single().pinned)
    }

    @Test
    fun legacyImportsKeepLocalPinsAndCannotPinWhileSensitive() {
        val local = clip("Locally pinned note", pinned = true)
        val imported = clip("Imported note", pinned = true)
        val importedOtp = clip("847392", pinned = true)
        val live = clip("Sensitive copy while history was off", pinned = true)
        val incoming = listOf(local.copy(sensitive = true), imported, importedOtp, live)

        val merged = mergeImportedClipboard(listOf(local), incoming, 200L) { it == live.text }

        assertEquals(listOf(local, imported.copy(timestamp = 200L, pinned = false),
            importedOtp.copy(timestamp = 200L, pinned = false, sensitive = true)), merged)

        val file = pinFile()
        ClipboardPins(file).write(merged)
        assertEquals(listOf(local), ClipboardPins(file).read())
    }
}
