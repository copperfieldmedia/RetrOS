@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package org.retros.console.frontend

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import org.retros.console.AppViewModel
import org.retros.console.model.*
import org.retros.console.online.*
import org.retros.console.theme.*

@Composable fun AccountsScreen(vm: AppViewModel) {
    var editing by remember { mutableStateOf<AccountProvider?>(null) };var disconnect by remember { mutableStateOf<AccountProvider?>(null) }
    val context=LocalContext.current
    PageLazyColumn(verticalArrangement=Arrangement.spacedBy(16.dp),contentPadding=PaddingValues(bottom=18.dp)) {
        items(Accounts.all,key={it.id}) { provider -> Panel(Modifier.fillMaxWidth()) {
            Text(provider.name,fontSize=22.sp,fontWeight=FontWeight.SemiBold)
            Text(provider.detail,color=LocalTokens.current.muted,fontSize=14.sp)
            FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                ConsoleButton("Configure",{editing=provider},primary=true,modifier=Modifier.semanticsLabel("Configure ${provider.name}"))
                ConsoleButton("Test connection",{vm.testAccount(provider.id)},modifier=Modifier.semanticsLabel("Test ${provider.name} connection"))
                ConsoleButton("Account website",{runCatching {context.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(provider.url)))}.onFailure {vm.notify("No browser is available.")} })
                if(provider.id=="screenscraper") ConsoleButton("Request app access",{runCatching {context.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("https://www.screenscraper.fr/forumsujets.php?frub=12&numpage=0")))}.onFailure {vm.notify("No browser is available.")} })
                ConsoleButton("Disconnect",{disconnect=provider},modifier=Modifier.semanticsLabel("Disconnect ${provider.name}"))
            }
        } }
        item { Panel(Modifier.fillMaxWidth()) { Text("Your credentials stay on this device",fontWeight=FontWeight.SemiBold); Text("Keys and passwords are encrypted with Android Keystore, excluded from backups and never included in theme or diagnostic exports. Provider requests use HTTPS. Do not use another application's developer credentials.",color=LocalTokens.current.muted,fontSize=13.sp); ConsoleButton("Clear cached downloads",vm::clearArtworkCache) } }
    }
    editing?.let { provider ->
        DisposableEffect(provider.id) { val window=(context as? android.app.Activity)?.window;window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);onDispose {window?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)} }
        val fields=remember(provider.id) { mutableStateMapOf<String,String>().apply { provider.fields.forEach { put(it.key,vm.vault.read("${provider.id}.${it.key}")) } } }
        var show by remember { mutableStateOf(false) }
        ConsoleDialog(onDismissRequest={editing=null},scrollBody=false,title={Text(provider.name)},text={Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            Text(if(provider.id=="screenscraper") "From your developer page: Dev Pseudo → App developer ID; Password → App developer password. DebugPassword is not used. Enter your normal website login in the last two fields. Saving does not test the connection." else "Enter credentials from your own account. Saving does not test the connection.",fontSize=13.sp)
            provider.fields.forEach { f -> org.retros.console.theme.ConsoleTextField(fields[f.key].orEmpty(),{fields[f.key]=it.take(4096)},label={Text(f.label)},singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=if(f.secret) KeyboardType.Password else KeyboardType.Text,autoCorrectEnabled=false),visualTransformation=if(f.secret && !show) PasswordVisualTransformation() else VisualTransformation.None,modifier=Modifier.consoleTextNavigation().fillMaxWidth()) }
            SettingToggle("Show credentials","Hide before sharing your screen.",show) {show=it}
        }},confirmButton={ConsoleButton("Save securely",{vm.saveAccount(provider.id,fields.toMap());editing=null},primary=true)},dismissButton={ConsoleButton("Cancel",{editing=null})})
    }
    disconnect?.let { p->ConsoleDialog(onDismissRequest={disconnect=null},title={Text("Disconnect ${p.name}?")},text={Text("Remove saved credentials and cached API responses from this device. Selected artwork stays in your library.")},confirmButton={ConsoleButton("Disconnect",{vm.disconnect(p.id);disconnect=null})},dismissButton={ConsoleButton("Cancel",{disconnect=null})}) }
}

@Composable private fun SnapshotTime(fetchedAt: Long) {
    Text("Snapshot from ${java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT,java.text.DateFormat.SHORT).format(java.util.Date(fetchedAt))} · Refresh for the latest progress",fontSize=12.sp,color=LocalTokens.current.muted)
}
@Composable fun MediaScrapeChoices(vm:AppViewModel) {
    val s by vm.settings.collectAsStateWithLifecycle()
    org.retros.console.online.MediaScrapes.choices.forEach { (key,label)->SettingToggle(label,"Save in the system media folder.",s.values["scrape_media_"+key]=="true"){vm.option("scrape_media_"+key,it.toString())} }
}
@Composable fun ArtworkScreen(vm: AppViewModel,game: Game,initialProvider: String="screenscraper") {
    DisposableEffect(game.id) {vm.clearArtworkResults();onDispose {vm.clearArtworkResults()} }
    var query by rememberSaveable(game.id) { mutableStateOf(org.retros.console.online.ArtworkMatching.searchTitle(game.title)) };var provider by rememberSaveable { mutableStateOf(initialProvider) }
    val results by vm.artworkResults.collectAsStateWithLifecycle();val busy by vm.busy.collectAsStateWithLifecycle()
    PageLazyColumn(verticalArrangement=Arrangement.spacedBy(14.dp),contentPadding=PaddingValues(bottom=16.dp)) {
        if(provider=="screenscraper") item {MediaScrapeChoices(vm)}
        item { Text("Artwork for ${game.title}",color=LocalTokens.current.muted,fontSize=14.sp) }
        item { ChoiceRow("Provider",Accounts.all.filter {it.id in setOf("screenscraper","steamgriddb","thegamesdb")}.map {it.name},Accounts.all.first {it.id==provider}.name) {name->provider=Accounts.all.first {it.name==name}.id;vm.clearArtworkResults()} }
        item { Row(horizontalArrangement=Arrangement.spacedBy(12.dp)) {org.retros.console.theme.ConsoleTextField(query,{query=it},label={Text("Game title")},singleLine=true,modifier=Modifier.consoleTextNavigation().weight(1f));ConsoleButton("Search",{vm.searchArtwork(provider,query,game.systemId)},primary=true,enabled=!busy)} }
        item { Text("Search sends this title to the selected provider. Artwork is for your personal library and remains subject to provider terms and rights holders' permissions.",color=LocalTokens.current.muted,fontSize=12.sp) }
            items(results) { candidate -> Panel(Modifier.fillMaxWidth()) {
                Row(horizontalArrangement=Arrangement.spacedBy(18.dp)) {
                    if(candidate.imageUrl.isNotBlank()) {
                        val preview by produceState<java.io.File?>(null,candidate.imageUrl) {value=vm.previewArtwork(candidate.imageUrl)}
                        if(preview!=null) AsyncImage(model=preview,contentDescription="Artwork preview for ${candidate.title}",modifier=Modifier.width(100.dp).height(140.dp),contentScale=ContentScale.Fit)
                    }
                    Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(8.dp)) { Text(candidate.title,fontSize=18.sp,fontWeight=FontWeight.SemiBold);if(candidate.system.isNotBlank())Text(candidate.system,color=LocalTokens.current.accentText,fontSize=12.sp);Text(candidate.credit,color=LocalTokens.current.muted,fontSize=12.sp); if(candidate.imageUrl.isNotBlank()) ConsoleButton("Use this artwork",{vm.applyArtwork(game,candidate)},enabled=!busy) else if(candidate.provider=="steamgriddb") ConsoleButton("View covers",{vm.chooseArtwork(candidate)},enabled=!busy) else Text("No front cover was returned for this match.",color=LocalTokens.current.muted,fontSize=12.sp)
                        if(candidate.provider=="screenscraper")ConsoleButton("Get selected media",{vm.fetchGameMedia(game,candidate)},enabled=!busy)
                    }
                }
            } }
    }
}

@Composable private fun GameMediaPanel(files:List<org.retros.console.library.MediaFile>,read:(org.retros.console.library.MediaFile)->Unit) {
    val clip=files.firstOrNull {it.kind=="video"}
    val rest=remember(files){files.filter {it.kind!="video"}.sortedBy {if(it.kind=="manual" || it.kind=="guide")0 else 1}}
    val t=LocalTokens.current
    val rail:@Composable ()->Unit={
        LazyRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            items(rest,key={it.uri}){file->
                val document=file.kind=="manual" || file.kind=="guide"
                val label=when {
                    document && rest.count {it.kind==file.kind}>1 -> file.name
                    file.kind=="manual" -> "Open manual"
                    file.kind=="guide" -> "Open guide"
                    else -> file.name
                }
                ClickCard({read(file)},Modifier.size(if(document)107.dp else 135.dp,86.dp),label=label) {
                    if(document)Column(Modifier.fillMaxSize().padding(9.dp),verticalArrangement=Arrangement.SpaceBetween) {
                        androidx.compose.material3.Icon(if(file.kind=="manual")Icons.Outlined.MenuBook else Icons.Outlined.Map,null,Modifier.size(22.dp),t.accentText)
                        Text(label,fontWeight=FontWeight.SemiBold,fontSize=12.sp,lineHeight=15.sp,maxLines=2,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    } else AsyncImage(Uri.parse(file.uri),label,Modifier.fillMaxSize(),contentScale=ContentScale.Fit)
                }
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if(clip!=null && maxWidth>=650.dp && rest.isNotEmpty()) {
            Row(horizontalArrangement=Arrangement.spacedBy(10.dp)){
                VideoPreview(clip,Modifier.weight(1f).aspectRatio(16f/9f))
                Box(Modifier.weight(1.2f)){rail()}
            }
        } else Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
            if(clip!=null)VideoPreview(clip,Modifier.fillMaxWidth().heightIn(max=240.dp).aspectRatio(16f/9f))
            if(rest.isNotEmpty())rail()
        }
    }
}

@Composable fun GameScreen(vm: AppViewModel,game: Game,back: ()->Unit,launch: (String)->Unit,artwork: ()->Unit,localArtwork: ()->Unit,launchState: (org.retros.console.emulation.runtime.SavedState)->Unit={}) {
    DisposableEffect(game.id) {vm.clearGameRequests();onDispose {vm.clearGameRequests()} }
    val executionState by vm.executionChoices.collectAsStateWithLifecycle();val progress by vm.achievements.collectAsStateWithLifecycle();val raMatches by vm.raMatches.collectAsStateWithLifecycle()
    LaunchedEffect(game) {vm.inspectExecution(game)}
    val matching=executionState.second.takeIf {executionState.first==game.id}.orEmpty()
    var chooseEmulator by remember {mutableStateOf(false)};var chooseSystem by remember {mutableStateOf(false)};var chooseRa by remember {mutableStateOf(false)}
    var customTitle by rememberSaveable(game.id) {mutableStateOf(game.title)}
    var deletePlan by remember(game.id) {mutableStateOf<org.retros.console.library.DeleteRomPlan?>(null)}
    var deleteBusy by remember {mutableStateOf(false)}
    val preferred=org.retros.console.execution.preferredProviderId(game,matching)
    val media=remember(game.media,game.artwork){
        val files=org.retros.console.library.GameMedia.decode(game.media)
        val hero=if(game.artwork.isBlank())org.retros.console.library.GameMedia.cover(files) else files.firstOrNull {it.kind=="image"}
        files.filter {it!=hero && it.kind!="guide-asset"}
    }
    var reading by remember(game.id){mutableStateOf<org.retros.console.library.MediaFile?>(null)}
    var editing by rememberSaveable(game.id){mutableStateOf(false)}
    reading?.let { MediaReader(it){reading=null} }
    var stateRevision by remember(game.id){mutableIntStateOf(0)}
    val states=if(game.demo)emptyList() else rememberGameSavedStates(game.id,stateRevision)
    val context=LocalContext.current
    val compatible=remember(states,context) {
        if(states.isEmpty())emptySet() else {
            val cores=org.retros.console.emulation.runtime.NativeRuntime.manifest(context).cores
            states.filter {s->s.abi in android.os.Build.SUPPORTED_ABIS && cores.any {it.id==s.coreId && it.version==s.version && it.commit==s.commit}}.mapTo(mutableSetOf()){it.identity}
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide=maxWidth>=830.dp
        val clip=remember(media,wide){if(wide)media.firstOrNull {it.kind=="video"} else null}
        val below=remember(media,clip){if(clip==null)media else media.filter {it.kind!="video"}}
        val singleDocument=below.singleOrNull()?.takeIf {it.kind=="manual" || it.kind=="guide"}
        val selectedProvider=matching.firstOrNull {it.provider.id==preferred}
        PageLazyColumn(verticalArrangement=Arrangement.spacedBy(16.dp),contentPadding=PaddingValues(bottom=18.dp)) {
            item(key="game-header") {
                val snapshot=states.firstOrNull {it.identity in compatible}
                val preview:(@Composable (Modifier)->Unit)?=when {
                    clip!=null -> {modifier -> VideoPreview(clip,modifier)}
                    wide && snapshot!=null -> {modifier -> GameSnapshotPreview(snapshot,modifier){launchState(snapshot)}}
                    else -> null
                }
                GameDetailHeader(game,selectedProvider?.provider,selectedProvider?.detail.orEmpty(),preview,editing,
                    play={if(preferred.isBlank() && !game.demo)chooseEmulator=true else launch(preferred)},
                    favourite={vm.favourite(game)},chooseProvider={chooseEmulator=true},options={editing=!editing},
                    documentAction=singleDocument?.let {doc -> {ConsoleButton(if(doc.kind=="manual")"Open manual" else "Open guide",{reading=doc},compact=true)}})
            }
            if(editing)item(key="game-options") {
                Panel(Modifier.fillMaxWidth().then(if(LocalMotion.current.animated)Modifier.animateItem() else Modifier)) {
                    ReferenceImport(vm,game)
                    if(game.systemId=="n3ds")AzaharPatchPanel(game.id)
                    ActionStrip {
                        if(game.systemId !in setOf("android","pc","stream"))
                            ConsoleButton("System: ${Systems.byId(game.systemId).shortName}",{chooseSystem=true},compact=true)
                        ConsoleButton("Find artwork",artwork,compact=true)
                        ConsoleButton("Choose local artwork",localArtwork,compact=true)
                        if(game.root=="android" || game.root.startsWith("steam:"))
                            ConsoleButton("Remove from library",{vm.removeImportedGame(game);back()},compact=true)
                        if(!game.demo && game.root.startsWith("content://"))
                            ConsoleButton(if(deleteBusy)"Checking ROM files…" else "Delete ROM files",{
                                deleteBusy=true
                                vm.action {try {deletePlan=vm.libraryFiles.planDelete(listOf(game.id))}finally {deleteBusy=false}}
                            },enabled=!deleteBusy,compact=true)
                    }
                    Row(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
                        ConsoleTextField(customTitle,{customTitle=it.take(200)},label={Text("Display title")},singleLine=true,modifier=Modifier.consoleTextNavigation().weight(1f))
                        ConsoleButton("Rename",{if(customTitle.isNotBlank())vm.update(game){it.copy(title=customTitle.trim(),titleOverride=true)}},compact=true)
                    }
                    if(game.artworkCredit.isNotBlank())Text("Artwork: ${game.artworkCredit}",color=LocalTokens.current.muted,fontSize=12.sp)
                }
            }
            if(singleDocument==null && below.isNotEmpty())item(key="media"){GameMediaPanel(below){reading=it}}
            if(states.isNotEmpty())item(key="states"){GameSavedStates(game.id,states,{it.identity in compatible},launchState,vm::notify){stateRevision++}}
            if(Systems.byId(game.systemId).raId!=null)item(key="game-achievements") {
                Panel(Modifier.fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
                        Text("RetroAchievements",fontSize=17.sp,fontWeight=FontWeight.SemiBold)
                        if(game.raGameId>0)Text("Set #${game.raGameId}",color=LocalTokens.current.accentText,fontSize=12.sp)
                    }
                    ActionStrip {
                        if(game.raGameId>0)ConsoleButton("Refresh progress",{vm.progress(game.raGameId)},compact=true)
                        ConsoleButton("Check this ROM",{vm.checkAchievementRom(game)},compact=true)
                        ConsoleButton("Find achievement set",{chooseRa=true;vm.searchRa(game.systemId)},compact=true)
                    }
                }
            }
            if(game.raGameId>0 && progress?.gameId==game.raGameId) {item {Column(verticalArrangement=Arrangement.spacedBy(6.dp)) {SectionTitle(progress!!.gameTitle,"${progress!!.earned} / ${progress!!.total} earned");SnapshotTime(progress!!.fetchedAt)}};items(progress!!.achievements,key={it.id}) {AchievementRow(it)} }
            if(editing && !game.demo) item {CompatibilityCard(vm,game,matching.find {it.provider.id==preferred})}
        }
    }
    if(chooseEmulator) SelectionDialog("Choose execution provider",matching.map {it.provider.id to "${it.provider.name} · ${it.provider.mode.label}${if(it.detail.isNotBlank()) " · ${it.detail}" else if(it.installed) " · Installed" else " · Not installed"}"},game.providerId,{id->vm.update(game) {it.copy(providerId=id)};chooseEmulator=false},{chooseEmulator=false})
    if(chooseSystem) SelectionDialog("Game system",Systems.all.filter {it.id !in setOf("android","pc","stream")}.map {it.id to it.name},game.systemId,{id->vm.update(game) {it.copy(systemId=id,providerId="",raGameId=0,systemOverride=true)};chooseSystem=false},{chooseSystem=false})
    if(chooseRa) SelectionDialog("Match achievement set",raMatches.map {it.first.toString() to it.second},game.raGameId.toString(),{id->vm.update(game) {it.copy(raGameId=id.toInt())};chooseRa=false;vm.achievements.value=null},{chooseRa=false})
    deletePlan?.let {plan->org.retros.console.frontend.DeleteRomDialog(plan,{deletePlan=null},{deletePlan=null;vm.deleteRoms(plan.token,back)})}
}
