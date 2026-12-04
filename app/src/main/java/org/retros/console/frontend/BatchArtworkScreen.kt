package org.retros.console.frontend

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.retros.console.AppViewModel
import org.retros.console.model.*
import org.retros.console.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalLayoutApi::class)
@Composable fun BatchArtworkScreen(vm: AppViewModel,initialSystem: String,review: (Game)->Unit,accounts: ()->Unit) {
    val games by vm.games.collectAsStateWithLifecycle()
    val batch by vm.batchArtwork.progress.collectAsStateWithLifecycle()
    var system by rememberSaveable {mutableStateOf(initialSystem.ifBlank {games.firstOrNull {!it.demo && !it.missing}?.systemId.orEmpty()})}
    var provider by rememberSaveable {mutableStateOf("thegamesdb")}
    var replace by rememberSaveable {mutableStateOf(false)}
    var selectSystem by remember {mutableStateOf(false)}
    var selectProvider by remember {mutableStateOf(false)}
    var confirm by remember {mutableStateOf(false)}
    var configured by remember {mutableStateOf<List<String>>(emptyList())}
    LaunchedEffect(Unit) {configured=withContext(Dispatchers.IO) {vm.services.configuredArtworkProviders()};if(provider !in configured && configured.isNotEmpty())provider=configured.first()}
    val preferences by vm.settings.collectAsStateWithLifecycle()
    val withMedia=org.retros.console.online.MediaScrapes.enabled(preferences.values).isNotEmpty()
    val eligible=games.count {it.systemId==system && !it.demo && !it.missing && (withMedia || replace || it.artwork.isBlank())}
    val providers=listOf("thegamesdb" to "TheGamesDB","screenscraper" to "ScreenScraper","steamgriddb" to "SteamGridDB")
    PageLazyColumn(verticalArrangement=Arrangement.spacedBy(14.dp),contentPadding=PaddingValues(bottom=16.dp)) {
        item {Panel(Modifier.fillMaxWidth()) {
            ConsoleButton("System: ${Systems.byId(system).shortName}",{selectSystem=true})
            ConsoleButton(providers.first {it.first==provider}.second,{selectProvider=true})
            MediaScrapeChoices(vm)
            SettingToggle("Replace existing artwork","Off: only games without a cover are included.",replace) {replace=it}
            Text("$eligible games · Exact title and console matches apply automatically. Other matches stay available for review.",color=LocalTokens.current.muted)
            if(provider=="steamgriddb")Text("SteamGridDB does not identify consoles. Its matches require manual review.")
            if(provider !in configured)ConsoleButton("Set up account",accounts)
            ConsoleButton("Scrape system",{if(replace || batch.pending>0)confirm=true else vm.startScrape(system,provider,replace)},primary=true,enabled=eligible>0 && provider in configured && batch.status!="running")
        }}
        if(batch.id.isNotBlank())item {Panel(Modifier.fillMaxWidth()) {
            Text("${Systems.byId(batch.system).shortName} · ${providers.firstOrNull {it.first==batch.provider}?.second ?: batch.provider}")
            Text("${batch.done} / ${batch.items.size} · ${batch.items.count {it.result=="Applied"}} covers saved")
            LinearProgressIndicator(progress={if(batch.items.isEmpty())0f else batch.done.toFloat()/batch.items.size},modifier=Modifier.fillMaxWidth())
            Text(batch.message)
            if(batch.retryAt>0)Text("Retry after ${java.text.DateFormat.getDateTimeInstance().format(java.util.Date(batch.retryAt))}")
            FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                if(batch.status=="running")ConsoleButton("Pause scraping",vm::pauseScrape)
                else if(batch.pending>0)ConsoleButton("Resume scraping",vm::resumeScrape)
                ConsoleButton("Accounts",accounts)
            }
            Text("Progress survives closing RetrOS. Resume paused batches here. Provider limits and connection errors pause the queue.",color=LocalTokens.current.muted)
        }}
        items(batch.items.filter {it.result.isNotBlank() && it.result!="Applied"},key={it.id}) {item ->
            Panel(Modifier.fillMaxWidth()) {
                Text(item.title);Text(item.result,color=LocalTokens.current.muted)
                games.find {it.id==item.id}?.let {game -> ConsoleButton("Review artwork",{review(game)},Modifier.semanticsLabel("Review artwork for ${item.title}"))}
            }
        }
    }
    if(selectSystem)SelectionDialog("System",Systems.all.filter {s -> games.any {it.systemId==s.id && !it.demo && !it.missing}}.map {it.id to it.name},system,{system=it;selectSystem=false},{selectSystem=false})
    if(selectProvider)SelectionDialog("Artwork provider",providers,provider,{provider=it;selectProvider=false},{selectProvider=false})
    if(confirm)ConsoleDialog(onDismissRequest={confirm=false},title={Text("Start this batch?")},text={Text("Scrape $eligible games in ${Systems.byId(system).name}.${if(replace) " Existing covers will be replaced only for exact matches." else " Existing covers are kept."}${if(batch.pending>0) " This replaces the saved queue with ${batch.pending} games remaining." else ""}")},confirmButton={ConsoleButton("Start batch",{confirm=false;vm.startScrape(system,provider,replace)},primary=true)},dismissButton={ConsoleButton("Cancel",{confirm=false})})
}
