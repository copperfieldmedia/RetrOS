package org.retros.console.frontend

import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.retros.console.emulation.runtime.AzaharMods
import org.retros.console.theme.ConsoleButton

@Composable internal fun AzaharPatchPanel(gameId: String) {
    val context = LocalContext.current
    val mods = remember(gameId) { AzaharMods(context.filesDir, gameId) }
    val scope = rememberCoroutineScope()
    var selected by remember(gameId) { mutableStateOf<AzaharMods.Pack?>(null) }
    var busy by remember(gameId) { mutableStateOf(false) }
    var message by remember(gameId) { mutableStateOf("") }
    LaunchedEffect(mods) { selected = withContext(Dispatchers.IO) { mods.selected() } }
    fun change(action: () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                selected = withContext(Dispatchers.IO) { action(); mods.selected() }
                message = "Applies on the next game launch."
            } catch (ex: Exception) {
                message = ex.message ?: "Could not update the patch."
            } finally { busy = false }
        }
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) change {
            val resolver = context.contentResolver
            val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            } ?: error("Could not read the patch filename.")
            resolver.openInputStream(uri)?.use { mods.install(name,it) } ?: error("Could not open the patch.")
        }
    }
    Text(selected?.let { "${it.label} · ${if (it.enabled) "Enabled" else "Disabled"}" } ?: "Game patches")
    ActionStrip {
        ConsoleButton(if (busy) "Updating…" else if (selected == null) "Import patch" else "Replace patch",
            { open.launch(arrayOf("*/*")) },enabled=!busy,compact=true)
        selected?.let { pack -> ConsoleButton(if(pack.enabled) "Disable patch" else "Enable patch",
            { change { mods.enable(!pack.enabled) } },enabled=!busy,compact=true) }
    }
    Text(message.ifEmpty { "IPS, BPS or a ZIP containing exefs, romfs or romfs_ext." })
}
