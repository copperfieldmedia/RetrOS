package org.retros.console.frontend

import android.content.res.AssetManager
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.input.key.*
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.retros.console.theme.ConsoleButton
import org.retros.console.theme.ConsoleDialog
import org.retros.console.theme.LocalTokens
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction

internal data class PackagedNotice(val group: String, val filename: String) {
    val assetPath: String get() = "notices/$group/$filename"
}

/** Only packaged notice directories and four existing application notice assets may be opened. */
internal object PackagedNotices {
    const val MAX_BYTES = 2 * 1024 * 1024
    val groups = linkedMapOf("sameboy" to "SameBoy", "sameboy_previous" to "SameBoy rollback",
        "mgba" to "mGBA", "mesen" to "Mesen", "bsnes" to "bsnes", "blastem" to "BlastEm",
        "mupen64plus-next" to "Mupen64Plus-Next", "swanstation" to "SwanStation", "dolphin" to "Dolphin", "toolchain" to "Android NDK / LLVM")
    val applicationFiles = mapOf("Apache-2.0.txt" to "Apache License 2.0", "protobuf-BSD-3-Clause.txt" to "Protocol Buffers BSD notice",
        "runtime-inventory.json" to "Runtime dependency inventory", "system-logos.json" to "System logo credits")
    private val filename = Regex("[A-Za-z0-9][A-Za-z0-9._ -]{0,159}\\.(?:txt|md)")

    suspend fun inventory(assets: AssetManager): List<PackagedNotice> = withContext(Dispatchers.IO) {
        groups.keys.flatMap { group ->
            val entries = assets.list("notices/$group").orEmpty()
            require(entries.size <= 128) { "Too many packaged notices." }
            entries.filter { it.matches(filename) }.sorted().mapNotNull { name ->
                val notice = PackagedNotice(group, name)
                // AssetManager.list can also include directories; list only actual openable files.
                if (runCatching { assets.open(notice.assetPath).use { } }.isSuccess) notice else null
            }
        }.also { require(it.size <= 512) { "Too many packaged notices." } }
    }

    suspend fun read(assets: AssetManager, path: String): String = withContext(Dispatchers.IO) {
        val parts = path.split('/')
        val application = parts.size == 2 && parts[0] == "licenses" && parts[1] in applicationFiles
        val native = parts.size == 3 && parts[0] == "notices" && parts[1] in groups && parts[2].matches(filename)
        require(application || native) { "This is not a packaged notice path." }
        if (native) require(parts[2] in assets.list("notices/${parts[1]}").orEmpty()) { "The notice is not in this APK." }
        assets.open(path).use { readBoundedNotice(it) }
    }
}

internal fun readBoundedNotice(input: InputStream, maxBytes: Int = PackagedNotices.MAX_BYTES): String {
    require(maxBytes in 1..PackagedNotices.MAX_BYTES)
    val bytes = ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        var count = input.read(buffer)
        if (count < 0) break
        if (count == 0) {
            val next = input.read()
            if (next < 0) break
            buffer[0] = next.toByte(); count = 1
        }
        require(bytes.size() + count <= maxBytes) { "The packaged notice exceeds the reader limit." }
        bytes.write(buffer, 0, count)
    }
    require(bytes.size() > 0) { "The packaged notice is empty." }
    val text = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
        .decode(ByteBuffer.wrap(bytes.toByteArray())).toString()
    require('\u0000' !in text) { "The packaged notice is not plain text." }
    return text
}

/** Every character is retained; pagination bounds Compose text layout even for the full NDK notices. */
internal fun noticePages(text: String, pageChars: Int = 8000): List<String> {
    require(pageChars in 64..32768 && text.length <= PackagedNotices.MAX_BYTES)
    if (text.isEmpty()) return listOf("")
    val pages = mutableListOf<String>()
    var start = 0
    while (start < text.length) {
        var end = (start + pageChars).coerceAtMost(text.length)
        if (end < text.length) {
            val newline = text.lastIndexOf('\n', end - 1)
            if (newline >= start + pageChars / 2) end = newline + 1
            if (Character.isHighSurrogate(text[end - 1]) && Character.isLowSurrogate(text[end])) end--
        }
        pages += text.substring(start, end)
        start = end
    }
    return pages
}

@Composable internal fun NativeNoticeBrowser(onDismiss: () -> Unit) {
    val assets = LocalContext.current.assets
    var inventory by remember { mutableStateOf<List<PackagedNotice>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }
    var group by rememberSaveable { mutableStateOf<String?>(null) }
    var path by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(assets, refresh) {
        failed = false
        runCatching { PackagedNotices.inventory(assets) }.onSuccess { inventory = it }.onFailure { failed = true }
    }
    val selected = path
    if (selected != null) {
        PackagedNoticeReader(selected, selected.substringAfterLast('/')) { path = null }
        return
    }
    val files = inventory
    if (failed || files == null || files.isEmpty()) {
        ConsoleDialog(onDismissRequest = onDismiss, title = { Text("Native component notices") }, text = {
            Text(when { failed -> "Packaged notices could not be read."; files == null -> "Reading packaged notices…"; else -> "No native notices are packaged in this build." })
        }, confirmButton = { ConsoleButton("Close", onDismiss) }, dismissButton = { if (failed) ConsoleButton("Try again", { refresh++ }) })
    } else {
        val selectedGroup = group?.takeIf { id -> files.any { it.group == id } }
        if (selectedGroup == null) SelectionDialog("Native component notices", PackagedNotices.groups.filterKeys { id -> files.any { it.group == id } }.toList(), "",
            { group = it }, onDismiss)
        else SelectionDialog("${PackagedNotices.groups[selectedGroup]} notices", files.filter { it.group == selectedGroup }.map { it.assetPath to it.filename }, "",
            { path = it }, { group = null })
    }
}

@Composable internal fun PackagedNoticeReader(assetPath: String, title: String, onBack: () -> Unit) {
    val assets = LocalContext.current.assets
    var pages by remember(assetPath) { mutableStateOf<List<String>?>(null) }
    var failed by remember(assetPath) { mutableStateOf(false) }
    var page by rememberSaveable(assetPath) { mutableIntStateOf(0) }
    var focused by remember { mutableStateOf(false) }
    var viewport by remember { mutableIntStateOf(240) }
    val scroll = rememberScrollState()
    val coroutine = rememberCoroutineScope()
    LaunchedEffect(assets, assetPath) {
        runCatching { withContext(Dispatchers.IO) { noticePages(PackagedNotices.read(assets, assetPath)) } }
            .onSuccess { pages = it }.onFailure { failed = true }
    }
    LaunchedEffect(page, assetPath) { scroll.scrollTo(0) }
    val content = pages
    val current = page.coerceIn(0, (content?.lastIndex ?: 0).coerceAtLeast(0))
    ConsoleDialog(onDismissRequest = onBack, scrollBody = false, title = { Text(title) }, text = {
        if (failed) Text("This packaged notice could not be read. Its full text is also retained in the matching source archive.")
        else if (content == null) Text("Reading notice…")
        else Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val focusManager = LocalFocusManager.current
            Text("Page ${current + 1} of ${content.size} · Focus the text and use ↑/↓ to scroll. Left/right moves to the buttons.", fontSize = 12.sp, color = LocalTokens.current.muted)
            Box(Modifier.weight(1f).fillMaxWidth().onSizeChanged { viewport = it.height }
                .border(if (focused) 2.dp else 1.dp, if (focused) LocalTokens.current.focus else LocalTokens.current.border)
                .onFocusChanged { focused = it.isFocused }
                .onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    if (event.key == Key.DirectionRight || event.key == Key.DirectionLeft) {
                        return@onPreviewKeyEvent focusManager.moveFocus(if (event.key == Key.DirectionRight) FocusDirection.Next else FocusDirection.Previous)
                    }
                    val direction = when (event.key) { Key.DirectionDown, Key.PageDown -> 1; Key.DirectionUp, Key.PageUp -> -1; else -> 0 }
                    val canMove = if (direction > 0) scroll.canScrollForward else if (direction < 0) scroll.canScrollBackward else false
                    if (!canMove) false else {
                        val step = viewport.coerceAtLeast(1) * if (event.key == Key.PageDown || event.key == Key.PageUp) .85f else .18f
                        coroutine.launch { scroll.scrollTo((scroll.value + direction * step.toInt().coerceAtLeast(1)).coerceIn(0, scroll.maxValue)) }
                        true
                    }
                }
                .verticalScroll(scroll).focusable().semantics { contentDescription = "Notice text" }.padding(10.dp)) {
                Text(content[current], fontSize = 12.sp, lineHeight = 18.sp)
            }
        }
    }, confirmButton = { ConsoleButton("Back", onBack) }, dismissButton = {
        if (content != null && content.size > 1) {
            ConsoleButton("Previous page", { page = (current - 1).coerceAtLeast(0) }, enabled = current > 0)
            ConsoleButton("Next page", { page = (current + 1).coerceAtMost(content.lastIndex) }, enabled = current < content.lastIndex)
        }
    })
}
