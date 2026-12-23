package org.futo.inputmethod.latin.uix.actions.clipboard

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import org.futo.inputmethod.latin.kbfr.ClipboardSensitivity
import java.io.File
import java.io.FileNotFoundException

internal fun ClipboardEntry.canPin(): Boolean =
    text != null && uri == null && backingFile == null &&
        !sensitive && !ClipboardSensitivity.looksSensitive(text)

// kbfr fork: the file has its own text-only format. Legacy settings ZIP entries never use it.
internal class ClipboardPins(private val file: File) {
    private val pendingFile = File(file.parentFile, "${file.name}.new")

    @Serializable
    private data class Pin(val text: String, val timestamp: Long)

    fun read(): List<ClipboardEntry> {
        pendingFile.delete()
        val data = try {
            file.readBytes()
        } catch (e: FileNotFoundException) {
            if (file.exists()) throw e
            return emptyList()
        }

        return Json.decodeFromString<List<Pin>>(data.decodeToString()).mapNotNull { pin ->
            ClipboardEntry(pin.timestamp, true, pin.text, null, listOf("text/plain")).takeIf { it.canPin() }
        }.distinctBy { it.text }
    }

    fun write(history: List<ClipboardEntry>) {
        val pins = history.mapNotNull { entry ->
            entry.text?.takeIf { entry.pinned && entry.canPin() }?.let {
                Pin(it, entry.timestamp)
            }
        }.distinctBy { it.text }
        val data = Json.encodeToString(pins).encodeToByteArray()
        try {
            pendingFile.outputStream().use { output ->
                output.write(data)
                output.fd.sync()
            }
            FileSystem.SYSTEM.atomicMove(pendingFile.toOkioPath(), file.toOkioPath())
        } finally {
            pendingFile.delete()
        }
    }
}

// A newly sensitive copy revokes an existing pin even while history collection is off.
internal fun MutableList<ClipboardEntry>.recordClipboardCopy(entry: ClipboardEntry, historyEnabled: Boolean): Boolean {
    if (!historyEnabled && !entry.sensitive) return false

    val hadPin = any { it.text == entry.text && it.pinned }
    removeAll { it.text == entry.text }
    if (historyEnabled) add(entry.copy(pinned = hadPin && entry.canPin()))
    return hadPin
}

internal fun mergeImportedClipboard(
    history: List<ClipboardEntry>, imported: List<ClipboardEntry>, timestamp: Long,
    isLiveSensitive: (String) -> Boolean
): List<ClipboardEntry> {
    val retained = history.filter { it.pinned }
    val retainedTexts = retained.map { it.text }.toHashSet()
    val markedSensitive = imported.filter { it.sensitive }.map { it.text }.toHashSet()
    val importedText = imported.mapNotNull { entry ->
        val text = entry.text ?: return@mapNotNull null
        if (text in retainedTexts || isLiveSensitive(text)) return@mapNotNull null

        ClipboardEntry(timestamp, false, text, null, entry.mimeTypes,
            sensitive = text in markedSensitive || ClipboardSensitivity.looksSensitive(text))
    }.distinctBy { it.text }
    return retained + importedText
}
