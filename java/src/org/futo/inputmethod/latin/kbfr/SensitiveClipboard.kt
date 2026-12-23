package org.futo.inputmethod.latin.kbfr

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal val ClipDescription.copyTimestamp: Long?
    get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) timestamp.takeIf { it > 0L } else null

internal fun ClipboardManager.readPrimaryClip(): ClipData? = try {
    primaryClip
} catch (_: Exception) {
    null
}

internal fun ClipData.clipboardText(context: Context): String? {
    if (itemCount == 0) return null
    val item = getItemAt(0)
    if (item.uri != null && (0 until description.mimeTypeCount).none {
            description.getMimeType(it).startsWith("text/")
        }) return null
    return try {
        item.coerceToText(context)?.takeIf { it.length <= 500_000 }?.toString()
    } catch (_: Exception) {
        null
    }
}

internal fun ClipboardExpiry.remainingMs(): Long = remaining(System.currentTimeMillis(), SystemClock.elapsedRealtime())

internal suspend fun ClipboardExpiry.awaitExpiration() {
    var remaining = remainingMs()
    while (remaining > 0L) {
        delay(remaining)
        remaining = remainingMs()
    }
}

// Main thread. The expiry timer belongs to the process so closing the IME cannot cancel it.
internal object SensitiveClipboard {
    data class Observation(val sensitive: Boolean, val expiry: ClipboardExpiry?)

    private data class Copy(val timestamp: Long, val expiry: ClipboardExpiry)

    private const val TIMESTAMP = "timestamp"
    private val scope = CoroutineScope(Dispatchers.Main.immediate)
    private val liveTexts = mutableMapOf<String, ClipboardExpiry>()
    private var current: Copy? = null
    private var cleanupJob: Job? = null

    // This separate device-protected preference is excluded from both Android backup and settings export.
    private fun timestampPreferences(context: Context): SharedPreferences = context.createDeviceProtectedStorageContext()
        .getSharedPreferences("sensitive_clipboard", Context.MODE_PRIVATE)

    fun expiryForTimestamp(timestamp: Long?): ClipboardExpiry? =
        ClipboardExpiry.fromTimestamp(timestamp, System.currentTimeMillis(), SystemClock.elapsedRealtime())

    fun isLive(text: String): Boolean = liveExpiry(text) != null

    private fun liveExpiry(text: String): ClipboardExpiry? =
        liveTexts[text]?.takeIf { it.remainingMs() > 0L }

    fun trackText(text: String, expiry: ClipboardExpiry) {
        if (expiry.remainingMs() == 0L || liveTexts[text] === expiry) return
        liveTexts[text] = expiry
        scope.launch {
            expiry.awaitExpiration()
            if (liveTexts[text] === expiry) liveTexts.remove(text)
        }
    }

    fun observe(context: Context, clip: ClipData, text: String?, copiedInSensitiveField: Boolean = false,
                fromChange: Boolean = false): Observation {
        val timestamp = clip.description.copyTimestamp
        val prefs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) timestampPreferences(context) else null
        val saved = prefs?.getLong(TIMESTAMP, 0L) ?: 0L
        val previous = current?.takeIf { !text.isNullOrEmpty() && isSameClipboardCopy(it.timestamp, timestamp) }
        val direct = !text.isNullOrEmpty() && (copiedInSensitiveField || ClipboardSensitivity.looksSensitive(text) ||
            clip.description.extras?.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE, false) == true)
        val recovered = !text.isNullOrEmpty() && isSameClipboardCopy(saved, timestamp)
        val recognized = direct || recovered
        val inherited = text?.let(::liveExpiry)
        val wallTime = System.currentTimeMillis()
        val observedTimestamp = timestamp ?: wallTime.takeIf { fromChange && Build.VERSION.SDK_INT < Build.VERSION_CODES.O }
        val expiry = expiryForClipboardCopy(observedTimestamp, recognized, previous?.expiry, inherited,
            wallTime, SystemClock.elapsedRealtime())

        // Only the original OS timestamp is saved. Unflagged copies inherit their source's deadline in RAM.
        val toSave = timestamp?.takeIf { recovered || (direct && expiry?.copiedAt == it) } ?: 0L
        if (prefs != null && saved != toSave) {
            prefs.edit().apply {
                if (toSave == 0L) remove(TIMESTAMP) else putLong(TIMESTAMP, toSave)
            }.apply()
        }

        if (text != null && expiry != null) trackText(text, expiry)
        updateCurrent(context.applicationContext, timestamp, expiry)
        return Observation(recognized || previous != null || inherited != null, expiry)
    }

    private fun updateCurrent(context: Context, timestamp: Long?, expiry: ClipboardExpiry?) {
        val next = if (timestamp != null && expiry != null) Copy(timestamp, expiry) else null
        if (current != next) {
            cleanupJob?.cancel()
            current = next
            cleanupJob = next?.let { copy ->
                scope.launch {
                    copy.expiry.awaitExpiration()
                    clearIfCurrent(context, copy.timestamp)
                }
            }
        } else if (next != null && next.expiry.remainingMs() == 0L) {
            clearIfCurrent(context, next.timestamp)
        }
    }

    private fun clearIfCurrent(context: Context, timestamp: Long) {
        val manager = context.getSystemService(ClipboardManager::class.java)
        try {
            // Android has no atomic compare-and-clear. An unreadable clipboard cannot be verified.
            if (isSameClipboardCopy(timestamp, manager.primaryClipDescription?.copyTimestamp)) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    manager.clearPrimaryClip()
                } else {
                    manager.setPrimaryClip(ClipData.newPlainText("", ""))
                }
                if (!isSameClipboardCopy(timestamp, manager.primaryClipDescription?.copyTimestamp)) {
                    val prefs = timestampPreferences(context)
                    if (isSameClipboardCopy(timestamp, prefs.getLong(TIMESTAMP, 0L))) {
                        prefs.edit().remove(TIMESTAMP).apply()
                    }
                    if (current?.timestamp == timestamp) current = null
                }
            }
        } catch (_: Exception) { }
    }
}
