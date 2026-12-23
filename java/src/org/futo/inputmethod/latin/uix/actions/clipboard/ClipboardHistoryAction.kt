package org.futo.inputmethod.latin.uix.actions.clipboard

import android.content.ClipboardManager
import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import androidx.collection.LruCache
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredHeightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.contentColorFor
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.lifecycle.LifecycleCoroutineScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import okio.ByteString
import okio.ByteString.Companion.encodeUtf8
import okio.ByteString.Companion.toByteString
import org.futo.inputmethod.latin.R
import org.futo.inputmethod.latin.kbfr.ClipboardExpiry
import org.futo.inputmethod.latin.kbfr.ClipboardSensitivity
import org.futo.inputmethod.latin.kbfr.KbfrState
import org.futo.inputmethod.latin.kbfr.SensitiveClipboard
import org.futo.inputmethod.latin.kbfr.awaitExpiration
import org.futo.inputmethod.latin.kbfr.clipboardText
import org.futo.inputmethod.latin.kbfr.copyTimestamp
import org.futo.inputmethod.latin.kbfr.readPrimaryClip
import org.futo.inputmethod.latin.kbfr.remainingMs
import org.futo.inputmethod.latin.settings.Settings
import org.futo.inputmethod.latin.common.Constants
import org.futo.inputmethod.latin.uix.Action
import org.futo.inputmethod.latin.uix.ActionHeaderSearch
import org.futo.inputmethod.latin.uix.ActionWindow
import org.futo.inputmethod.latin.uix.DialogRequestItem
import org.futo.inputmethod.latin.uix.PersistentActionState
import org.futo.inputmethod.latin.uix.PersistentStateInitialization
import org.futo.inputmethod.latin.uix.QuickClip
import org.futo.inputmethod.latin.uix.SettingsKey
import org.futo.inputmethod.latin.uix.actions.PasteAction
import org.futo.inputmethod.latin.uix.actions.fonttyper.SuperheroRenderer
import org.futo.inputmethod.latin.uix.getSetting
import org.futo.inputmethod.latin.uix.getSettingBlocking
import org.futo.inputmethod.latin.uix.isDirectBootUnlocked
import org.futo.inputmethod.latin.uix.setSetting
import org.futo.inputmethod.latin.uix.settings.ScrollableList
import org.futo.inputmethod.latin.uix.settings.SettingSlider
import org.futo.inputmethod.latin.uix.settings.Tip
import org.futo.inputmethod.latin.uix.settings.UserSetting
import org.futo.inputmethod.latin.uix.settings.UserSettingsMenu
import org.futo.inputmethod.latin.uix.settings.pages.ParagraphText
import org.futo.inputmethod.latin.uix.settings.pages.PaymentSurface
import org.futo.inputmethod.latin.uix.settings.pages.PaymentSurfaceHeading
import org.futo.inputmethod.latin.uix.settings.useDataStore
import org.futo.inputmethod.latin.uix.settings.useDataStoreValue
import org.futo.inputmethod.latin.uix.settings.userSettingDecorationOnly
import org.futo.inputmethod.latin.uix.settings.userSettingToggleDataStore
import org.futo.inputmethod.latin.uix.theme.Typography
import java.io.File
import java.security.SecureRandom

val ClipboardHistoryEnabled = SettingsKey(
    booleanPreferencesKey("enableClipboardHistory"),
    false
)

// kbfr fork: at most 20 items for 1 hour by default (spec 5.5, 6)
val ClipboardHistoryItemsToKeep = SettingsKey(
    intPreferencesKey("clipboard_history_items_to_keep"),
    20
)

val ClipboardHistoryTimeToKeep = SettingsKey(
    intPreferencesKey("clipboard_history_time_to_keep"),
    1
)

val ClipboardHistoryUnpinnedFileMbToKeep = SettingsKey(
    intPreferencesKey("clipboard_history_unpinned_file_mb_to_keep"),
    40
)

val ClipboardShowPinnedOnTop = SettingsKey(
    booleanPreferencesKey("clipboard_history_show_pinned_on_top"),
    false
)

val ClipboardSingleColumn = SettingsKey(
    booleanPreferencesKey("clipboard_history_single_column"),
    false
)

val ClipboardQuickClipsEnabled = SettingsKey(
    booleanPreferencesKey("clipboard_quick_clips_enabled"),
    true
)

val ClipboardSkipDeleteConfirmation = SettingsKey(
    booleanPreferencesKey("clipboard_skip_delete_confirmation"),
    false
)

val ClipboardSaveScreenshots = SettingsKey(
    booleanPreferencesKey("clipboard_save_screenshots"),
    false
)


object UriSerializer : KSerializer<Uri> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("Uri", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: Uri) {
        encoder.encodeString(value.toString())
    }

    override fun deserialize(decoder: Decoder): Uri {
        return Uri.parse(decoder.decodeString())
    }
}

@Serializable
data class ClipboardEntry(
    val timestamp: Long,
    val pinned: Boolean,

    val text: String?,

    @Serializable(with = UriSerializer::class)
    val uri: Uri?,
    val mimeTypes: List<String>,

    val backingFile: String? = null,
    val sizeMb: Float? = null,

    // kbfr fork: shown masked and removed after ClipboardSensitivity.SENSITIVE_TTL_MS (spec 5.5)
    val sensitive: Boolean = false,
)

fun ClipboardEntry.getFile(context: Context): File? =
    backingFile?.let { File(context.clipboardDir, it) }

fun ClipboardEntry.fileSizeMb(context: Context): Float? =
    sizeMb ?: getFile(context)?.let {
        if(it.isFile) {
            it.length() / (1024f * 1024f)
        } else {
            null
        }
    }

internal fun sanitizeClipboardText(text: String, maxLength: Int = 64): String {
    var result = text.replace("\n", " ")
    if(result.length > maxLength) {
        result = result.substring(0, maxLength) + "..."
    }
    return result
}

object ClipboardThumbCache {
    private val cache = LruCache<String, ImageBitmap>(20)

    fun getOrPut(path: String, lambda: () -> ImageBitmap?): ImageBitmap?
        = cache[path] ?: lambda()?.also { cache.put(path, it) }

    fun clear() {
        cache.evictAll()
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ClipboardEntryView(modifier: Modifier, clipboardEntry: ClipboardEntry, onPaste: (ClipboardEntry) -> Unit, onRemove: (ClipboardEntry) -> Unit, onPin: (ClipboardEntry) -> Unit, bitmapOverride: ImageBitmap? = null) {
    val context = LocalContext.current
    val canTogglePin = remember(clipboardEntry) { clipboardEntry.pinned || clipboardEntry.canPin() }

    val bitmap = remember(clipboardEntry) {
        if(clipboardEntry.text == null && clipboardEntry.backingFile != null) {
            val thumbnail = ClipboardUtil.thumbnailFor(File(context.clipboardDir, clipboardEntry.backingFile))
            if (thumbnail.exists() || bitmapOverride != null) {
                bitmapOverride ?: ClipboardThumbCache.getOrPut(thumbnail.name) {
                    BitmapFactory.decodeFile(thumbnail.absolutePath)?.asImageBitmap()
                }
            } else {
                null
            }
        } else {
            null
        }
    }

    val shape = RoundedCornerShape(8.dp)

    val color = if(clipboardEntry.pinned) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainer
    }

    val mainModifier = modifier
        .padding(2.dp)
        .combinedClickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = ripple(),
            enabled = true,
            onClick = { onPaste(clipboardEntry) },
            onLongClick = if(canTogglePin) { { onPin(clipboardEntry) } } else null
        ).let {
            if(bitmap != null) {
                val maxHeight = 120.dp
                it
                    .requiredHeightIn(max = maxHeight)
                    .aspectRatio(bitmap.width.toFloat() / bitmap.height.toFloat())
                    .requiredHeightIn(max = maxHeight)
                    .clip(RoundedCornerShape(8.dp))
                    .drawBehind {
                        val canvasWidth = size.width
                        val canvasHeight = size.height
                        val bitmapWidth = bitmap.width.toFloat()
                        val bitmapHeight = bitmap.height.toFloat()

                        val scale = maxOf(
                            canvasWidth / bitmapWidth,
                            canvasHeight / bitmapHeight
                        )

                        val scaledWidth = bitmapWidth * scale
                        val scaledHeight = bitmapHeight * scale

                        val offsetX = (canvasWidth - scaledWidth) / 2
                        val offsetY = (canvasHeight - scaledHeight) / 2

                        drawImage(
                            bitmap,
                            srcOffset = IntOffset.Zero,
                            srcSize = IntSize(bitmap.width, bitmap.height),
                            dstOffset = IntOffset(offsetX.toInt(), offsetY.toInt()),
                            dstSize = IntSize(scaledWidth.toInt(), scaledHeight.toInt())
                        )

                        val height = 32.dp.toPx()
                        val brush = Brush.linearGradient(
                            0.0f to color,
                            1.0f to Color.Transparent,
                            start = Offset.Zero,
                            end = Offset(0.0f, height * 2.0f)
                        )

                        drawRect(brush)
                    }
            } else {
                it
            }
        }

    Surface(
        color = if(bitmap != null) Color.Transparent else color,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = mainModifier,
        shape = shape,
    ) {
        Column {
            Row(modifier = Modifier.padding(0.dp)) {
                IconButton(onClick = {
                    onPin(clipboardEntry)
                }, modifier = Modifier.size(32.dp), enabled = canTogglePin) {
                    Icon(
                        painterResource(id = R.drawable.push_pin),
                        contentDescription = if(clipboardEntry.pinned) {
                            stringResource(R.string.action_clipboard_manager_unpin_item)
                        } else {
                            stringResource(R.string.action_clipboard_manager_pin_item)
                        },
                        tint = if(clipboardEntry.pinned) {
                            contentColorFor(color)
                        } else {
                            contentColorFor(color).copy(alpha = 0.5f)
                        },
                        modifier = Modifier.size(16.dp).rotate(
                            if(clipboardEntry.pinned) { 0f } else { 45f }
                        )
                    )
                }

                Spacer(modifier = Modifier.weight(1.0f))

                IconButton(onClick = {
                    onRemove(clipboardEntry)
                }, modifier = Modifier.size(32.dp)) {
                    Icon(
                        painterResource(id = R.drawable.close),
                        contentDescription = stringResource(R.string.action_clipboard_manager_remove_item),
                        tint = contentColorFor(color),
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            if(clipboardEntry.text != null) {
                val text = remember(clipboardEntry.text, clipboardEntry.sensitive) {
                    if(clipboardEntry.sensitive) ClipboardSensitivity.MASK else sanitizeClipboardText(clipboardEntry.text)
                }
                Text(text, modifier = Modifier.padding(8.dp, 2.dp), style = Typography.SmallMl)
            }

            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}




@Preview(showBackground = true)
@Composable
fun ClipboardEntryViewPreview() {
    val sampleText = listOf("This is an entry", "Copying text a lot", "hunter2", "https://www.example.com/forum/viewpost/1234573193.html?parameter=1234")
    LazyVerticalStaggeredGrid(
        modifier = Modifier.fillMaxWidth(),
        columns = StaggeredGridCells.Adaptive(160.dp),
        verticalItemSpacing = 4.dp,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        item {
            ClipboardEntryView(
                modifier = Modifier,
                clipboardEntry = ClipboardEntry(0L, false, null, null, listOf("image/png"), "[test]", 0.0f),
                onPin = {}, onPaste = {}, onRemove = {},
                bitmapOverride = ClipboardUtil.generateCheckerboardBitmap()
            )
        }
        items(sampleText.size) {
            ClipboardEntryView(modifier = Modifier, clipboardEntry = ClipboardEntry(0L, it % 2 == 0, sampleText[it], null, listOf()), onPin = {}, onPaste = {}, onRemove = {})
        }

        item {
            ClipboardEntryView(
                modifier = Modifier,
                clipboardEntry = ClipboardEntry(0L, false, null, null, listOf("image/png"), "[test]", 0.0f),
                onPin = {}, onPaste = {}, onRemove = {},
                bitmapOverride = ClipboardUtil.generateTestPatternBitmap()
            )
        }

        item {
            ClipboardEntryView(
                modifier = Modifier,
                clipboardEntry = ClipboardEntry(0L, false, null, null, listOf("image/png"), "[test]", 0.0f),
                onPin = {}, onPaste = {}, onRemove = {},
                bitmapOverride = SuperheroRenderer.render(LocalContext.current, "my clipboard image")?.asImageBitmap()
            )
        }

        items(sampleText.size / 2) {
            ClipboardEntryView(modifier = Modifier, clipboardEntry = ClipboardEntry(0L, it % 2 == 0, sampleText[it], null, listOf()), onPin = {}, onPaste = {}, onRemove = {})
        }

        item {
            ClipboardEntryView(
                modifier = Modifier,
                clipboardEntry = ClipboardEntry(0L, false, null, null, listOf("image/png"), "[test]", 0.0f),
                onPin = {}, onPaste = {}, onRemove = {},
                bitmapOverride = SuperheroRenderer.render(LocalContext.current, "hey")?.asImageBitmap()
            )
        }

        items(sampleText.size / 2) {
            ClipboardEntryView(modifier = Modifier, clipboardEntry = ClipboardEntry(0L, it % 2 == 0, sampleText[it], null, listOf()), onPin = {}, onPaste = {}, onRemove = {})
        }
    }
}

val DefaultClipboardEntry = ClipboardEntry(
    timestamp = 0L,
    pinned = true,
    text = "Clipboard entries will appear here",
    uri = null,
    mimeTypes = listOf()
)

const val ClipboardFileName = "clipboard.json"
val Context.clipboardFile get() = File(filesDir, ClipboardFileName)
val Context.clipboardDir get() = File(filesDir, "clipboardfiles")

// kbfr fork: saves finish in order even if the IME service is recreated while one is pending.
@OptIn(ExperimentalCoroutinesApi::class)
private val ClipboardStorageScope = CoroutineScope(Dispatchers.IO.limitedParallelism(1))

// A failed revocation must survive IME service recreation. Keep only keyed fingerprints in RAM.
private val pendingPinRevocations = mutableSetOf<ByteString>()
private val pinFingerprintKey by lazy { ByteArray(32).also { SecureRandom().nextBytes(it) }.toByteString() }
private fun pinFingerprint(text: String) = text.encodeUtf8().hmacSha256(pinFingerprintKey)
private fun ClipboardEntry.hasPinFingerprint(fingerprints: Set<ByteString>): Boolean =
    fingerprints.isNotEmpty() && text?.let { pinFingerprint(it) in fingerprints } == true

class ClipboardHistoryManager(val context: Context, val coroutineScope: LifecycleCoroutineScope) : PersistentActionState {
    val clipboardIOFailure = mutableStateOf(false)
    val pinsLoaded = mutableStateOf(false)
    val savingPins = mutableStateOf(false)

    companion object {
        internal val onClipboardImportedFlow = MutableSharedFlow<List<ClipboardEntry>>()
    }

    private val clipboardManager = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager

    // kbfr fork: only explicit ordinary text pins have their own credential-protected file.
    val clipboardHistory = mutableStateListOf<ClipboardEntry>()
    private val sensitiveEntryExpiries = mutableMapOf<String, ClipboardExpiry>()
    private val pinStore by lazy {
        check(!context.isDeviceProtectedStorage)
        ClipboardPins(File(context.noBackupFilesDir, "clipboard-pins.json"))
    }
    private val pinLoad = Mutex()
    private var pendingPinWrite: Job? = null

    private val screenshotHelper = ScreenshotHelper(context, coroutineScope, object : ScreenshotListener {
        override fun onScreenshotAdded(mime: String, uri: Uri) {
            // kbfr fork: text only, screenshots are not kept
        }

        override fun onScreenshotChange(
            uri: Uri,
            checkTrashed: suspend () -> Boolean
        ) {
            val item = clipboardHistory.find { it.uri == uri }
            if(item != null) {
                coroutineScope.launch {
                    if(checkTrashed()) {
                        withContext(Dispatchers.Main) { onRemove(item) }
                    }
                }
            }
        }
    })

    override suspend fun onDeviceUnlocked() {
        loadClipboard()
    }

    private val primaryClipChangedListener = ClipboardManager.OnPrimaryClipChangedListener {
        val clip = clipboardManager.readPrimaryClip() ?: return@OnPrimaryClipChangedListener
        val text = clip.clipboardText(context)
        val observation = SensitiveClipboard.observe(context, clip, text, copiedInSensitiveField =
            Settings.getInstance().current?.mInputAttributes?.mPrivacyPolicy?.clipboardSensitive == true,
            fromChange = true)
        if (text.isNullOrEmpty()) return@OnPrimaryClipChangedListener

        val newEntry = ClipboardEntry(
            timestamp = clip.description.copyTimestamp ?: System.currentTimeMillis(),
            pinned = false,
            text = text,
            uri = null,
            mimeTypes = List(clip.description.mimeTypeCount) { clip.description.getMimeType(it) },
            sensitive = observation.sensitive,
        )
        val expiry = observation.expiry
        val shouldRecord = context.getSettingBlocking(ClipboardHistoryEnabled) &&
            (!newEntry.sensitive || (expiry != null && expiry.remainingMs() > 0L))
        val pinChanged = clipboardHistory.recordClipboardCopy(newEntry, shouldRecord)
        if (shouldRecord && newEntry.sensitive && expiry != null) expireSensitiveClip(text, expiry)
        if(newEntry.sensitive && (pinChanged || !pinsLoaded.value || clipboardIOFailure.value)) {
            pendingPinRevocations.add(pinFingerprint(text))
            val invalidated = pendingPinRevocations.toSet()
            writePins(invalidated) { removeSensitivePins(invalidated) }
        } else if(pinChanged) {
            saveClipboard()
        }
    }

    private fun expireSensitiveClip(text: String, expiry: ClipboardExpiry) {
        if (sensitiveEntryExpiries.put(text, expiry) === expiry) return
        coroutineScope.launch {
            expiry.awaitExpiration()
            if (sensitiveEntryExpiries[text] === expiry) {
                sensitiveEntryExpiries.remove(text)
                clipboardHistory.removeAll { it.sensitive && it.text == text }
            }
        }
    }

    fun canPaste(item: ClipboardEntry): Boolean = !item.sensitive ||
        item.text?.let { (sensitiveEntryExpiries[it]?.remainingMs() ?: 0L) > 0L } == true

    init {
        clipboardManager.addPrimaryClipChangedListener(primaryClipChangedListener)
        coroutineScope.launch { loadClipboard() }
        coroutineScope.launch {
            onClipboardImportedFlow.collect {
                loadClipboard()
                onClipboardImported(it)
            }
        }
    }

    private fun onClipboardImported(imported: List<ClipboardEntry>) {
        val updated = mergeImportedClipboard(clipboardHistory, imported, System.currentTimeMillis(), SensitiveClipboard::isLive)
        clipboardHistory.clear()
        clipboardHistory.addAll(updated)
        for(entry in updated) {
            if(entry.sensitive) entry.text?.let {
                val expiry = SensitiveClipboard.expiryForTimestamp(entry.timestamp) ?: return@let
                SensitiveClipboard.trackText(it, expiry)
                expireSensitiveClip(it, expiry)
            }
        }
    }

    suspend fun pruneOldItems() = withContext(Dispatchers.Main) {
        val numHoursToKeep = context.getSetting(ClipboardHistoryTimeToKeep)
        val numItemsToKeep = context.getSetting(ClipboardHistoryItemsToKeep)
        val megabytesToKeep = context.getSetting(ClipboardHistoryUnpinnedFileMbToKeep)
        val minimumTimestamp = System.currentTimeMillis() - (numHoursToKeep * 60L * 60L * 1000L)
        clipboardHistory.removeAll {
            (!it.pinned) && (it.timestamp < minimumTimestamp)
        }

        // Remove duplicates of entries, if any appeared
        // Duplicates will have same timestamp, same text, etc
        val set = clipboardHistory.toSet()
        if(set.size < clipboardHistory.size) {
            clipboardHistory.clear()
            clipboardHistory.addAll(set)
        }

        val maxItems = numItemsToKeep
        val numUnpinnedItems = clipboardHistory.filter { !it.pinned }.size

        val numItemsToRemove = numUnpinnedItems - maxItems
        if(numItemsToRemove > 0) {
            for(i in 0 until numItemsToRemove) {
                val idx = clipboardHistory.indexOfFirst { !it.pinned }
                if(idx == -1) break
                clipboardHistory.removeAt(idx)
            }
        }

        // Remove entries with nonexistent files
        clipboardHistory.removeAll {
            it.backingFile != null && it.getFile(context).let { it == null || !it.isFile }
        }

        // Limit size
        val removalCandidates = clipboardHistory.filter { it.backingFile != null && !it.pinned }
            .sortedBy { -it.timestamp }
        val removalItems = mutableListOf<ClipboardEntry>()

        var quotaUsed = 0.0f
        for(candidate in removalCandidates) {
            val size = candidate.fileSizeMb(context)
            if(size != null) {
                quotaUsed += size
                if(quotaUsed > megabytesToKeep) removalItems.add(candidate)
            } else {
                removalItems.add(candidate)
            }
        }

        removalItems.forEach { clipboardHistory.remove(it) }

        // Remove unreferenced files
        val stillReferenced = clipboardHistory
            .mapNotNull { it.backingFile }
            .flatMap { listOf(it, ClipboardUtil.thumbnailForName(it)) }
            .toHashSet()

        context.clipboardDir.listFiles()?.forEach {
            if(!stillReferenced.contains(it.name)) {
                it.delete()
            }
        }
    }

    private fun ClipboardPins.removeSensitivePins(fingerprints: Set<ByteString>): List<ClipboardEntry> {
        val pins = read()
        val retained = pins.filterNot { it.hasPinFingerprint(fingerprints) }
        if(retained.size != pins.size) write(retained)
        return retained
    }

    private fun writePins(revocations: Set<ByteString>, operation: ClipboardPins.() -> Unit) {
        if(!context.isDirectBootUnlocked) return
        savingPins.value = true
        val write = ClipboardStorageScope.async { runCatching { pinStore.operation() } }
        pendingPinWrite = write
        coroutineScope.launch {
            val result = write.await()
            if(result.isSuccess) pendingPinRevocations.removeAll(revocations)
            if(pendingPinWrite === write) {
                clipboardIOFailure.value = result.isFailure
                savingPins.value = false
            }
        }
    }

    private fun saveClipboard() {
        if(!pinsLoaded.value) return
        val invalidated = pendingPinRevocations.toSet()
        val snapshot = clipboardHistory.filter { it.pinned && !it.hasPinFingerprint(invalidated) }
        writePins(invalidated) { write(snapshot) }
    }

    fun retryClipboard() {
        if(pinsLoaded.value) saveClipboard() else coroutineScope.launch { loadClipboard() }
    }

    fun deleteClipboard() {
        clipboardHistory.clear()
        writePins(pendingPinRevocations.toSet()) { write(emptyList()) }
        if(!pinsLoaded.value) coroutineScope.launch { loadClipboard() }
    }

    private suspend fun loadClipboard() = pinLoad.withLock {
        if(!context.isDirectBootUnlocked || pinsLoaded.value) return@withLock
        val invalidated = pendingPinRevocations.toSet()
        val restored = ClipboardStorageScope.async {
            runCatching {
                // kbfr fork: superseded files have no record of explicit local pin consent.
                listOf("", ".swap", ".backup", ".bak", ".new").forEach { suffix ->
                    File(context.filesDir, ClipboardFileName + suffix).delete()
                }
                context.clipboardDir.deleteRecursively()
                if(invalidated.isEmpty()) pinStore.read() else pinStore.removeSensitivePins(invalidated)
            }
        }.await()
        clipboardIOFailure.value = restored.isFailure
        restored.getOrNull()?.let { pins ->
            val safePins = pins.filterNot { it.hasPinFingerprint(pendingPinRevocations) }
            val savedTexts = safePins.map { it.text }.toHashSet()
            clipboardHistory.removeAll { it.text in savedTexts }
            clipboardHistory.addAll(0, safePins)
            pendingPinRevocations.removeAll(invalidated)
            pinsLoaded.value = true
        }
    }

    fun onPaste(item: ClipboardEntry) {
        val itemPos = clipboardHistory.indexOf(item)
        if(itemPos >= 0) {
            clipboardHistory[itemPos] = item.copy(timestamp = System.currentTimeMillis())
        }
    }

    fun onTogglePin(item: ClipboardEntry) {
        var itemPos = clipboardHistory.indexOf(item)
        if(!pinsLoaded.value || itemPos < 0 || (!item.pinned && !item.canPin())) return
        clipboardHistory.removeAt(itemPos)

        if(context.getSetting(ClipboardShowPinnedOnTop)) {
            // With this setting, unpinning can cause the position to dramatically change, so it's
            // better to just always reinsert into the final position which is more expected.
            // (the final position is visually the first due to reverse iteration)
            itemPos = clipboardHistory.size
        }

        clipboardHistory.add(itemPos, item.copy(
                pinned = !item.pinned,

                // Updating timestamp is necessary to prevent the following situation:
                // 1. Item is past its expiration time but not removed because it's pinned
                // 2. User unpins it (possibly by accident!)
                // 3. Item immediately gets deleted because it's past its expiration time
                timestamp = System.currentTimeMillis(),
            ))

        saveClipboard()
    }

    fun onUnpinAll() {
        val now = System.currentTimeMillis()
        clipboardHistory.indices.forEach { index ->
            val entry = clipboardHistory[index]
            if(entry.pinned) clipboardHistory[index] = entry.copy(pinned = false, timestamp = now)
        }
        saveClipboard()
    }

    fun onRemove(item: ClipboardEntry) {
        if(!clipboardHistory.remove(item)) return
        if(item.pinned) saveClipboard()
        // Clear the clipboard if the item being removed is the current one
        if(Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            // TODO: URI
            try {
                if ((item.text != null) && item.text == clipboardManager.primaryClip?.getItemAt(0)
                        ?.coerceToText(context)?.toString()
                ) {
                    clipboardManager.clearPrimaryClip()
                    QuickClip.markQuickClipDismissed()
                }
            } catch(_: Exception) { }
        }
    }

    override suspend fun cleanUp() {
        pendingPinWrite?.join()
    }

    override fun close() {
        clipboardManager.removePrimaryClipChangedListener(primaryClipChangedListener)
        screenshotHelper.onDestroy()
    }

}

fun String.toFNV1aHash(): Long {
    val fnvPrime: Long = 1099511628211L
    var hash: Long = -3750763034362895579L

    for (byte in this.toByteArray()) {
        hash = hash xor byte.toLong()
        hash *= fnvPrime
    }

    return hash
}

@OptIn(ExperimentalFoundationApi::class)
val ClipboardHistoryAction = Action(
    icon = R.drawable.clipboard_manager,
    name = R.string.action_clipboard_manager_title,
    simplePressImpl = null,
    canShowKeyboard = true,
    persistentState = { manager ->
        ClipboardHistoryManager(manager.getContext(), manager.getLifecycleScope())
    },
    altPressImpl = PasteAction.simplePressImpl,
    persistentStateInitialization = PersistentStateInitialization.OnKeyboardLoad,
    windowImpl = { manager, persistent ->
        val searching = mutableStateOf(false)
        val searchText = mutableStateOf("")
        val unlocked = !manager.isDeviceLocked()
        val clipboardHistoryManager = persistent as ClipboardHistoryManager

        manager.getLifecycleScope().launch { clipboardHistoryManager.pruneOldItems() }
        object : ActionWindow() {
            @Composable
            override fun windowName(): String {
                return stringResource(R.string.action_clipboard_manager_title)
            }

            @Composable
            override fun WindowTitleBar(rowScope: RowScope) = with(rowScope) {
                if(searching.value) {
                    ActionHeaderSearch(searchText, Modifier.weight(1.0f),
                        placeholder = stringResource(R.string.action_clipboard_manager_enter_your_search))
                    return
                }

                Text(windowName(), modifier = Modifier.align(Alignment.CenterVertically))
                Spacer(modifier = Modifier.weight(1.0f))

                val resources = LocalResources.current

                val clipboardHistory = useDataStore(ClipboardHistoryEnabled, blocking = true)
                if(!clipboardHistory.value) return

                if(unlocked && clipboardHistoryManager.pinsLoaded.value && !clipboardHistoryManager.savingPins.value
                    && !clipboardHistoryManager.clipboardIOFailure.value
                ) {
                    IconButton(onClick = {
                        searching.value = true
                    }) {
                        Icon(
                            Icons.Default.Search,
                            contentDescription = stringResource(R.string.action_clipboard_manager_search)
                        )
                    }
                    IconButton(onClick = {
                        val numUnpinnedItems =
                            clipboardHistoryManager.clipboardHistory.count { !it.pinned }
                        if (clipboardHistoryManager.clipboardHistory.isEmpty()) {
                            manager.requestDialog(
                                resources.getString(R.string.action_clipboard_manager_disable_text),
                                listOf(
                                    DialogRequestItem(resources.getString(R.string.action_clipboard_manager_cancel_action_button)) {},
                                    DialogRequestItem(resources.getString(R.string.action_clipboard_manager_disable_button)) {
                                        clipboardHistory.setValue(false)
                                    },
                                ),
                                {}
                            )
                        } else if (numUnpinnedItems == 0) {
                            manager.requestDialog(
                                resources.getString(R.string.action_clipboard_manager_unpin_all_items_text),
                                listOf(
                                    DialogRequestItem(resources.getString(R.string.action_clipboard_manager_cancel_action_button)) {},
                                    DialogRequestItem(resources.getString(R.string.action_clipboard_manager_unpin_all_items_button)) {
                                        clipboardHistoryManager.onUnpinAll()
                                    },
                                ),
                                {}
                            )
                        } else {
                            manager.requestDialog(
                                resources.getString(R.string.action_clipboard_manager_clear_unpinned_items_text),
                                listOf(
                                    DialogRequestItem(resources.getString(R.string.action_clipboard_manager_cancel_action_button)) {},
                                    DialogRequestItem(resources.getString(R.string.action_clipboard_manager_clear_unpinned_items_button)) {
                                        clipboardHistoryManager.clipboardHistory.toList().forEach {
                                            if (!it.pinned) {
                                                clipboardHistoryManager.onRemove(it)
                                            }
                                        }
                                    },
                                ),
                                {}
                            )
                        }
                    }) {
                        Icon(
                            painterResource(id = R.drawable.close),
                            contentDescription = stringResource(R.string.action_clipboard_manager_clear_clipboard)
                        )
                    }
                }
            }

            @Composable
            override fun WindowContents(keyboardShown: Boolean) {
                val view = LocalView.current
                val context = LocalContext.current
                val resources = LocalResources.current
                val clipboardHistory = useDataStore(ClipboardHistoryEnabled, blocking = true)
                if(!unlocked) {
                    ScrollableList {
                        PaymentSurface(isPrimary = true) {
                            PaymentSurfaceHeading(title = stringResource(R.string.action_clipboard_manager_error_device_locked_title))

                            ParagraphText(stringResource(R.string.action_clipboard_manager_error_device_locked_text))
                        }
                    }
                } else if(clipboardHistoryManager.savingPins.value) {
                    CircularProgressIndicator(modifier = Modifier.padding(16.dp))
                } else if(clipboardHistoryManager.clipboardIOFailure.value) {
                    ScrollableList {
                        PaymentSurface(isPrimary = true) {
                            PaymentSurfaceHeading(title = stringResource(R.string.action_clipboard_manager_error_general_title))
                            ParagraphText(stringResource(R.string.kbfr_clipboard_pins_io_error))
                            Button(onClick = {
                                clipboardHistoryManager.retryClipboard()
                            }, modifier = Modifier.fillMaxWidth()) {
                                Text(stringResource(R.string.action_clipboard_manager_retry_saving_loading))
                            }
                            Button(onClick = {
                                    manager.requestDialog(
                                        resources.getString(R.string.action_clipboard_manager_delete_corrupted_clipboard_text),
                                        listOf(
                                            DialogRequestItem(resources.getString(R.string.action_clipboard_manager_cancel_action_button)) {},
                                            DialogRequestItem(resources.getString(R.string.action_clipboard_manager_delete_corrupted_clipboard_button)) {
                                                clipboardHistory.setValue(false)
                                                clipboardHistoryManager.deleteClipboard()
                                            },
                                        ),
                                        {}
                                    )

                                }, modifier = Modifier
                                    .fillMaxWidth()
                            ) {
                                Text(resources.getString(R.string.action_clipboard_manager_delete_corrupted_clipboard_button))
                            }
                        }
                    }
                } else if(!clipboardHistoryManager.pinsLoaded.value) {
                    CircularProgressIndicator(modifier = Modifier.padding(16.dp))
                } else if(!clipboardHistory.value) {
                    ScrollableList {
                        PaymentSurface(isPrimary = true) {
                            PaymentSurfaceHeading(title = stringResource(R.string.action_clipboard_manager_error_clipboard_history_disabled_title))
                            ParagraphText(stringResource(R.string.kbfr_clipboard_history_disabled_text,
                                    context.getSetting(ClipboardHistoryItemsToKeep),
                                    context.getSetting(ClipboardHistoryTimeToKeep)
                                )
                            )
                            Button(onClick = {
                                    clipboardHistory.setValue(true)
                                }, modifier = Modifier
                                    .fillMaxWidth()
                            ) {
                                Text(stringResource(R.string.action_clipboard_manager_enable_clipboard_history_button))
                            }
                        }
                    }
                } else {
                    
                    Column(modifier = Modifier.fillMaxWidth()) {
                        val searchQuery = searchText.value
                        if(searching.value && searchQuery.isBlank()) {
                            return
                        }

                        val showPinnedOnTop = useDataStoreValue(ClipboardShowPinnedOnTop)
                        val clipboardList = run {
                            val filtered = clipboardHistoryManager.clipboardHistory.filter {
                                !searching.value
                                        // kbfr fork: searching must not reveal a masked clip
                                        || (!it.sensitive && it.text?.contains(searchQuery, ignoreCase = true) == true)
                                        || it.mimeTypes.any { mime ->
                                    mime.contains(
                                        searchQuery,
                                        ignoreCase = true
                                    )
                                }
                            }

                            val sorted = when {
                                showPinnedOnTop -> filtered.sortedBy { it.pinned }
                                else -> filtered
                            }

                            sorted
                        }

                        if(clipboardList.isEmpty() && searching.value && searchQuery.isNotEmpty() && clipboardHistoryManager.clipboardHistory.isNotEmpty()) {
                            Text(
                                stringResource(R.string.action_clipboard_manager_no_clips_found),
                                style = Typography.Body.Medium.copy(fontStyle = FontStyle.Italic),
                                color = MaterialTheme.colorScheme.outline,
                                textAlign = TextAlign.Center,
                                modifier = Modifier
                                    .padding(16.dp)
                                    .fillMaxWidth()
                            )
                            return
                        }

                        val useSingleColumn = useDataStoreValue(ClipboardSingleColumn)
                        val columns = if(useSingleColumn) {
                            StaggeredGridCells.Fixed(1)
                        } else {
                            StaggeredGridCells.Adaptive(140.dp)
                        }

                        LazyVerticalStaggeredGrid(
                            modifier = Modifier.fillMaxWidth(),
                            columns = columns,
                            verticalItemSpacing = 4.dp,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            items(clipboardList.size, key = { r_i ->
                                val i = clipboardList.size - r_i - 1
                                val entry = clipboardList[i]

                                entry.text?.let {
                                    if(it.length > 512) {
                                        // Compose really doesn't like extremely long keys, so
                                        // to avoid crashing we just provide a hash
                                        it.toFNV1aHash()
                                    } else {
                                        it
                                    }
                                } ?: entry.backingFile ?: i
                                i
                            }) { r_i ->
                                val i = clipboardList.size - r_i - 1
                                val entry = clipboardList[i]
                                ClipboardEntryView(
                                    modifier = Modifier.animateItem(),
                                    clipboardEntry = entry, onPaste = paste@{
                                        if (!clipboardHistoryManager.canPaste(it)) return@paste
                                        if(it.text != null) {
                                            manager.typeText(it.text)
                                            // kbfr fork: a sensitive clip contaminates the field (spec R3)
                                            if(it.sensitive) KbfrState.onSensitivePaste(it.text)
                                        } else if(it.backingFile != null && it.mimeTypes.isNotEmpty()) {
                                            val request = ClipboardProviderState.addRequest(
                                                ClipboardPasteRequest(
                                                    file = File(context.clipboardDir, it.backingFile),
                                                    mimeType = it.mimeTypes.first(),
                                                    expiration = System.currentTimeMillis() + 5L * 60L * 1000L
                                                )
                                            )

                                            val uri = "content://${CLIPBOARD_AUTHORITY}/clip/$request".toUri()
                                            manager.typeUri(uri, it.mimeTypes, true)
                                        }

                                        clipboardHistoryManager.onPaste(it)
                                        manager.performHapticAndAudioFeedback(Constants.CODE_OUTPUT_TEXT, view)
                                    }, onRemove = {
                                        if(context.getSetting(ClipboardSkipDeleteConfirmation) && !it.pinned) {
                                            clipboardHistoryManager.onRemove(it)
                                            manager.performHapticAndAudioFeedback(Constants.CODE_TAB, view)
                                        } else {
                                            manager.requestDialog(
                                                if(it.backingFile != null && it.text == null) {
                                                    resources.getString(R.string.action_clipboard_manager_remove_item_confirm_dialog_image)
                                                } else {
                                                    resources.getString(
                                                        R.string.action_clipboard_manager_remove_item_confirm_dialog,
                                                        if(it.sensitive) ClipboardSensitivity.MASK else sanitizeClipboardText(it.text ?: "", 24)
                                                    )
                                                },
                                                listOf(
                                                    DialogRequestItem(
                                                        resources.getString(R.string.action_clipboard_manager_cancel_action_button)
                                                    ) { },
                                                    DialogRequestItem(
                                                        resources.getString(R.string.action_clipboard_manager_remove_item)
                                                    ) {
                                                        clipboardHistoryManager.onRemove(it)
                                                        manager.performHapticAndAudioFeedback(
                                                            Constants.CODE_TAB,
                                                            view
                                                        )
                                                    }
                                                )
                                            ) { }
                                        }
                                    }, onPin = {
                                        clipboardHistoryManager.onTogglePin(it)
                                        manager.performHapticAndAudioFeedback(Constants.CODE_TAB, view)
                                    })
                            }
                        }
                    }
                }
            }
        }
    },

    settingsMenu = UserSettingsMenu(
        title = R.string.action_clipboard_manager_settings_title,
        navPath = "actions/clipboard_history",
        registerNavPath = true,
        settings = listOf(
            userSettingToggleDataStore(
                title = R.string.action_clipboard_manager_settings_show_quick_clips,
                setting = ClipboardQuickClipsEnabled
            ),

            userSettingToggleDataStore(
                title = R.string.typing_settings_enable_clipboard_history,
                setting = ClipboardHistoryEnabled
            ).copy(searchTags = R.string.typing_settings_enable_clipboard_history_tags),

            // kbfr fork: no "save images" / "save screenshots": the history keeps text only
            UserSetting(
                name = R.string.action_clipboard_manager_settings_maximum_clips,
                component = {
                    SettingSlider(
                        stringResource(R.string.action_clipboard_manager_settings_maximum_clips),
                        ClipboardHistoryItemsToKeep,
                        range = 0.0f..100.0f,
                        hardRange = 0.0f..Float.POSITIVE_INFINITY,
                        transform = { it.toInt() },
                    )
                },
                visibilityCheck = { useDataStoreValue(ClipboardHistoryEnabled) }
            ),

            UserSetting(
                name = R.string.action_clipboard_manager_settings_hours_to_keep_clips,
                component = {
                    SettingSlider(
                        stringResource(R.string.action_clipboard_manager_settings_hours_to_keep_clips),
                        ClipboardHistoryTimeToKeep,
                        range = 1.0f..336.0f,
                        hardRange = 0.0f..Float.POSITIVE_INFINITY,
                        transform = { it.toInt() },
                    )
                },
                visibilityCheck = { useDataStoreValue(ClipboardHistoryEnabled) }
            ),

            // kbfr fork: no "save sensitive clips": they are always kept masked for 60 s (spec 5.5)
            userSettingDecorationOnly { Tip(stringResource(R.string.kbfr_clipboard_pins_tip)) },
            userSettingDecorationOnly { Tip(stringResource(R.string.kbfr_sensitive_clips_fixed)) },

            userSettingToggleDataStore(
                title = R.string.action_clipboard_manager_settings_show_pinned_above_others,
                setting = ClipboardShowPinnedOnTop
            ).copy(visibilityCheck = { useDataStoreValue(ClipboardHistoryEnabled) }),

            userSettingToggleDataStore(
                title = R.string.action_clipboard_manager_settings_list_layout,
                setting = ClipboardSingleColumn
            ).copy(visibilityCheck = { useDataStoreValue(ClipboardHistoryEnabled) }),

            userSettingToggleDataStore(
                title = R.string.action_clipboard_manager_settings_skip_delete_confirmation,
                setting = ClipboardSkipDeleteConfirmation
            ).copy(visibilityCheck = { useDataStoreValue(ClipboardHistoryEnabled) }),
        )
    )
)
