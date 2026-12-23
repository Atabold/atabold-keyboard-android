package org.futo.inputmethod.latin.kbfr

class ClipboardExpiry private constructor(
    val copiedAt: Long,
    private val elapsedUntil: Long
) {
    fun remaining(wallTime: Long, elapsedTime: Long): Long = minOf(
        ClipboardSensitivity.SENSITIVE_TTL_MS - (wallTime - copiedAt).coerceAtLeast(0L),
        elapsedUntil - elapsedTime
    ).coerceAtLeast(0L)

    companion object {
        fun fromTimestamp(timestamp: Long?, wallTime: Long, elapsedTime: Long): ClipboardExpiry? {
            if (timestamp == null || timestamp <= 0L || timestamp > wallTime) return null
            val remaining = (ClipboardSensitivity.SENSITIVE_TTL_MS - (wallTime - timestamp))
                .coerceAtLeast(0L)
            return ClipboardExpiry(timestamp, elapsedTime + remaining)
        }
    }
}

internal fun isSameClipboardCopy(expected: Long?, actual: Long?): Boolean =
    expected != null && expected > 0L && expected == actual

internal fun expiryForClipboardCopy(
    timestamp: Long?,
    recognized: Boolean,
    existing: ClipboardExpiry?,
    inherited: ClipboardExpiry?,
    wallTime: Long,
    elapsedTime: Long
): ClipboardExpiry? = existing ?: if (recognized && timestamp != null) {
    ClipboardExpiry.fromTimestamp(timestamp, wallTime, elapsedTime)
} else inherited
