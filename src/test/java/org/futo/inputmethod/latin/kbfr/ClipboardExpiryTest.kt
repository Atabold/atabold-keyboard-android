package org.futo.inputmethod.latin.kbfr

import org.futo.inputmethod.latin.uix.QuickClipItem
import org.futo.inputmethod.latin.uix.QuickClipKind
import org.futo.inputmethod.latin.uix.QuickClipState
import org.futo.inputmethod.latin.uix.accessibleText
import org.futo.inputmethod.latin.uix.canActivate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipboardExpiryTest {
    private val copiedAt = 100_000L

    @Test
    fun remainingTimeIsMeasuredFromTheOriginalCopyAcrossRecreation() {
        val initial = requireNotNull(ClipboardExpiry.fromTimestamp(copiedAt, copiedAt + 1_000L, 4_000L))
        assertEquals(59_000L, initial.remaining(copiedAt + 1_000L, 4_000L))

        val reopened = requireNotNull(ClipboardExpiry.fromTimestamp(copiedAt, copiedAt + 58_000L, 61_000L))
        assertEquals(2_000L, reopened.remaining(copiedAt + 58_000L, 61_000L))
        assertEquals(0L, reopened.remaining(copiedAt + 60_000L, 63_000L))
        assertEquals(0L, ClipboardExpiry.fromTimestamp(copiedAt, copiedAt + 90_000L, 93_000L)
            ?.remaining(copiedAt + 90_000L, 93_000L))
    }

    @Test
    fun wallClockRollbackCannotExtendAnObservedLifetime() {
        val expiry = requireNotNull(ClipboardExpiry.fromTimestamp(copiedAt, copiedAt, 4_000L))
        assertEquals(1L, expiry.remaining(copiedAt - 10_000L, 63_999L))
        assertEquals(0L, expiry.remaining(copiedAt - 10_000L, 64_000L))
        assertNull(ClipboardExpiry.fromTimestamp(copiedAt, copiedAt - 10_000L, 64_000L))
        assertNull(ClipboardExpiry.fromTimestamp(null, copiedAt, 4_000L))
    }

    @Test
    fun unflaggedRecopyInheritsDeadlineWhileANewSensitiveCopyHasItsOwnDeadline() {
        val recopyTime = copiedAt + 50_000L
        val original = ClipboardExpiry.fromTimestamp(copiedAt, copiedAt, 4_000L)
        val inherited = expiryForClipboardCopy(recopyTime, recognized = false, existing = null,
            inherited = original, wallTime = recopyTime, elapsedTime = 54_000L)
        assertSame(original, inherited)
        assertEquals(10_000L, inherited?.remaining(recopyTime, 54_000L))

        val newSensitiveCopy = expiryForClipboardCopy(recopyTime, recognized = true, existing = null,
            inherited = original, wallTime = recopyTime, elapsedTime = 54_000L)
        assertEquals(60_000L, newSensitiveCopy?.remaining(recopyTime, 54_000L))
    }

    @Test
    fun onlyAVerifiableExactCopyMatchesForCleanup() {
        assertTrue(isSameClipboardCopy(copiedAt, copiedAt))
        assertFalse(isSameClipboardCopy(copiedAt, copiedAt + 1L))
        assertFalse(isSameClipboardCopy(copiedAt, null))
        assertFalse(isSameClipboardCopy(null, null))
        assertFalse(isSameClipboardCopy(0L, 0L))
    }

    @Test
    fun retainedChipRejectsActivationAtExpiryAndHidesItsAccessibleText() {
        val expiry = requireNotNull(ClipboardExpiry.fromTimestamp(copiedAt, copiedAt, 4_000L))
        val item = QuickClipItem(QuickClipKind.FullString, "123456", 0)
        val chip = QuickClipState(listOf(item), null, emptyList(), isSensitive = true,
            expiry = expiry, createdAt = copiedAt)

        assertTrue(chip.canActivate(0L, copiedAt + 59_999L, 63_999L))
        assertFalse(chip.canActivate(0L, copiedAt + 60_000L, 64_000L))
        assertFalse(chip.canActivate(copiedAt + 1L, copiedAt + 2L, 4_002L))
        assertNull(chip.accessibleText(item))
        assertEquals(item.text, chip.copy(isSensitive = false, expiry = null).accessibleText(item))
    }
}
