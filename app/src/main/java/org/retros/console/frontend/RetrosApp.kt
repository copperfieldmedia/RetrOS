@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package org.retros.console.frontend

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import org.retros.console.input.tabSwipes
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.res.painterResource
import org.retros.console.R
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.retros.console.AppViewModel
import org.retros.console.data.Settings
import org.retros.console.emulator.*
import org.retros.console.model.*
import org.retros.console.theme.*

private val mainPages=listOf("Home" to Icons.Outlined.Home,"Library" to Icons.Outlined.GridView,"Systems" to Icons.Outlined.SportsEsports,"Achievements" to Icons.Outlined.EmojiEvents,"Settings" to Icons.Outlined.Settings)
@Composable fun RetrosApp(vm: AppViewModel) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val ready by vm.ready.collectAsStateWithLifecycle()
    val displays=rememberFrontendDisplays()
    val context=LocalContext.current
    val startupOutput=remember { org.retros.console.display.ConsoleDock.preference(context) }
    val preference=if(ready) settings.values["display_output"] ?: "auto" else startupOutput
    val target=org.retros.console.display.preferredDisplay(preference,displays.currentId,displays.external)
    var retry by remember { mutableIntStateOf(0) }
    ApplyDisplaySelection(vm,settings,displays,preference,target,retry)
    if (displays.currentId == 0 && target > 0) {
        // A transient handset activity must never compose the library, artwork
        // or animated backdrop while Android establishes the television task.
        ConsoleTheme(settings.theme) {
            Column(Modifier.fillMaxSize().background(LocalTokens.current.panel).padding(24.dp),
                verticalArrangement=Arrangement.spacedBy(8.dp,Alignment.CenterVertically)) {
                Text("RetrOS · Android settings")
                ConsoleButton("Return to TV",{retry++})
                ConsoleButton("Android settings",{(context as? Activity)?.let {
                    org.retros.console.startup.ConsoleLauncher.leave(it,Intent(android.provider.Settings.ACTION_SETTINGS))
                }})
                ConsoleButton("Use phone",{vm.option("display_output","phone")})
            }
        }
        return
    }
    ConsolePages(vm,settings,ready,displays)
}

@Composable private fun ConsolePages(vm: AppViewModel,settings: Settings,ready: Boolean,displays: FrontendDisplays) {
    val games by vm.games.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val launching by vm.launching.collectAsStateWithLifecycle()
    val quickMenu by vm.quickMenu.collectAsStateWithLifecycle()
    val controllerBindings by org.retros.console.input.ControllerBindings.config.collectAsStateWithLifecycle()
    val libraryCount=remember(games){games.count { !it.missing }}
    val sampleLibrary=remember(games){games.any { it.demo }}
    val corePreparation by vm.emulators.cores.progress.collectAsStateWithLifecycle()
    val context=LocalContext.current
    val backDispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
    val homeRequest by ((context as? org.retros.console.MainActivity)?.homeRequests ?: remember {kotlinx.coroutines.flow.MutableStateFlow(0)}).collectAsStateWithLifecycle()
    val presentationOutput=presentationDisplay(displays.currentId,displays.flags)
    val contentInsets=frontendInsets(presentationOutput,WindowInsets.safeDrawing,WindowInsets.systemBars,WindowInsets.ime)
    var page by rememberSaveable { mutableStateOf("Home") }
    var routedStartup by rememberSaveable { mutableStateOf(false) }
    var guideTarget by rememberSaveable { mutableStateOf("") }
    var guideOrigin by rememberSaveable { mutableStateOf("") }
    var guideVisit by rememberSaveable { mutableIntStateOf(0) }
    val savedGuideStep = settings.values["setup_guide_step"]?.toIntOrNull() ?: 0
    LaunchedEffect(ready) {
        if (ready && !routedStartup) {
            if (!settings.onboarded || settings.values.containsKey("setup_guide_step")) {
                page = "Setup guide"
                if (!settings.onboarded) vm.guideStep(0)
            }
            routedStartup = true
        }
    }
    var parentPage by rememberSaveable { mutableStateOf("Home") }
    var displayReturnPage by rememberSaveable { mutableStateOf("Settings") }
    var touchReturnPage by rememberSaveable { mutableStateOf("Settings") }
    var emulatorReturnPage by rememberSaveable { mutableStateOf("Settings") }
    var selectedId by rememberSaveable { mutableStateOf("") }
    var systemFilter by rememberSaveable { mutableStateOf("") }
    var onlyFavourites by rememberSaveable { mutableStateOf(false) }
    var exit by remember { mutableStateOf(false) }
    LaunchedEffect(homeRequest) {if(homeRequest>0){page="Home";exit=false}}
    var simulated by remember { mutableStateOf<Game?>(null) }
    var coreSetupProvider by rememberSaveable { mutableStateOf("retroarch") }
    var exportText by rememberSaveable { mutableStateOf("") }
    val pageState=rememberSaveableStateHolder()
    var tabScrollRequests by rememberSaveable { mutableStateOf<Map<String,Int>>(emptyMap()) }
    var sourceChoice by remember {mutableStateOf<Uri?>(null)}
    val folderPicker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) {sourceChoice=it}
    sourceChoice?.let {source->
      ConsoleTheme(settings.theme,org.retros.console.display.interfaceScale(settings.values)) {
        var system by remember(source) {mutableStateOf("unknown")}
        var chooseSystem by remember {mutableStateOf(false)}
        ConsoleDialog(onDismissRequest={sourceChoice=null},title={Text("Add game source")},text={Column(verticalArrangement=Arrangement.spacedBy(12.dp)) {
            Text("Use games from this USB drive or folder, or copy them into the device’s RetrOS ROM library.")
            Text("Linked games disappear when the source is unavailable and return when reconnected.",color=LocalTokens.current.muted)
            ConsoleButton(if(system=="unknown")"Detect systems from folders ▾" else Systems.byId(system).name+" ▾",{chooseSystem=true})
            if(settings.values["rom_library"].isNullOrBlank())Text("Create a ROM library in Folders before importing.",color=LocalTokens.current.muted)
        }},confirmButton={ConsoleButton("Use in place",{vm.addFolder(source,system);sourceChoice=null},primary=true)},dismissButton={Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            ConsoleButton("Cancel",{sourceChoice=null})
            ConsoleButton("Import to device",{vm.importFolder(source,system);sourceChoice=null},enabled=!settings.values["rom_library"].isNullOrBlank())
        }})
        if(chooseSystem)SelectionDialog("Source system",Systems.all.filter {it.id !in setOf("android","pc","stream")}.map {it.id to if(it.id=="unknown")"Detect from folders and file type" else it.name},system,{system=it;chooseSystem=false},{chooseSystem=false})
      }
    }
    var createRomLibrary by rememberSaveable {mutableStateOf(false)}
    val romLibraryPicker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) {it?.let {uri -> vm.prepareRomLibrary(uri,createRomLibrary)}}
    val receivingPicker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) {it?.let(vm::receivingFolder)}
    val themeImport=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(vm::importTheme) }
    val exportFile=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { it?.let { uri->vm.export(uri,exportText) } }
    val selected=remember(games,selectedId){games.find { it.id==selectedId }}
    fun launchRequest(candidate: String,savedState: String?,target: Game?=selected) {
        val game=target ?: return
        selectedId=game.id
        vm.launch(context as Activity,game,candidate,savedState) { result ->
            when(result) {
                LaunchResult.Simulated -> {simulated=game}
                is LaunchResult.Dispatched -> {vm.notify("Opened ${result.emulator}.");if(page=="RetroArch setup")page="Game"}
                is LaunchResult.Failure -> vm.notify(result.message)
                is LaunchResult.SetupRequired -> {coreSetupProvider=result.providerId;page="RetroArch setup"}
            }
        }
    }
    fun launchSelected(candidate: String)=launchRequest(candidate,null)
    fun launchSaved(state: org.retros.console.emulation.runtime.SavedState)=launchRequest("native:${state.coreId}",state.request())
    val corePicker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if(uri!=null) vm.action {
            val provider=ProviderCatalog.all.first {it.id==coreSetupProvider}
            val granted=vm.emulators.cores.grant(provider,uri)
            vm.settingsRepository.option(vm.emulators.cores.folderKey(provider),granted)
            vm.notify("RetroArch core folder linked. Continue to game to check and download its core.")
        }
    }
    val artPicker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if(uri!=null && selected!=null) vm.localArtwork(selected,uri) }
    val snackbar=remember { SnackbarHostState() }
    LaunchedEffect(message) { message?.let { snackbar.showSnackbar(it,withDismissAction=true,duration=SnackbarDuration.Long); if(vm.message.value==it) vm.message.value=null } }
    fun navigate(to: String) { if(to=="Display" && page!="Display")displayReturnPage=page; if(to=="Touch controls" && page!="Touch controls")touchReturnPage=page; if(to=="Emulators" && page!="Emulators")emulatorReturnPage=page;page=to }
    fun startGuide() { guideVisit++; vm.guideStep(savedGuideStep); page = "Setup guide" }
    fun finishGuide() { vm.guideStep(null); page = "Home"; guideOrigin = ""; guideTarget = "" }
    fun guideAction(to: String) { guideOrigin = page; guideTarget = to; navigate(to) }
    fun openTab(to: String) {
        guideTarget = ""
        guideOrigin = ""
        tabScrollRequests=tabScrollRequests + (to to ((tabScrollRequests[to] ?: 0)+1))
        selectedId=""
        page=to
    }
    fun openGame(game: Game) { selectedId=game.id; parentPage=page; page="Game" }
    LaunchedEffect(Unit) {for(direction in org.retros.console.input.ControllerBindings.tabs) {val current=mainPages.indexOfFirst {it.first==page}.coerceAtLeast(0);openTab(mainPages[(current+direction+mainPages.size)%mainPages.size].first)}}
    fun back() { when { page==guideTarget && guideOrigin.isNotEmpty() -> { page=guideOrigin; guideTarget=""; guideOrigin="" }; page=="Setup guide" -> finishGuide(); page=="Help" -> page="Settings"; simulated!=null -> simulated=null; page=="Game" -> page=parentPage; page=="Display" -> page=displayReturnPage; page=="Touch controls" -> page=touchReturnPage; page=="Emulators" -> page=emulatorReturnPage; page=="Artwork" -> page=if(parentPage=="Batch artwork") "Batch artwork" else "Game"; page=="RetroArch setup" -> page="Game"; page=="Batch artwork" -> page="Library"; page in listOf("Console mode","Appearance","Folders","Emulation","Accounts","Diagnostics","Controllers","Transfers","PC & Android games","About","Pause controls","Touch controls","Backups","Background Studio") -> page="Settings"; page!="Home" -> { page="Home"; systemFilter=""; onlyFavourites=false }; else -> exit=true } }
    BackHandler { back() }
    ConsoleTheme(settings.theme,org.retros.console.display.interfaceScale(settings.values)) {
        FrontendWindowSettings(settings,presentationOutput)
        val touchEdge=externalControlEdge(presentationOutput)
        val t=LocalTokens.current
        Box(Modifier.fillMaxSize()) {
            val scrolling=remember(page){mutableStateOf(false)}
            val sceneContext=remember(selected?.id,systemFilter,games){
                val recent=selected ?: games.maxByOrNull {it.lastPlayed}
                StudioContext(selected?.systemId ?: systemFilter.ifBlank {recent?.systemId.orEmpty()},recent?.title.orEmpty())
            }
            SideEffect {StudioContextState.value=sceneContext}
            val focusScene=remember(page,systemFilter){FocusedScene()}
            AmbientBackground(studioContext=sceneContext,pauseMotion=scrolling.value || quickMenu)
            if(page in listOf("Library","Systems","Achievements","Home")) BrowseArtwork(focusScene,
                if(page=="Library" && systemFilter.isNotBlank())SceneTarget(systemFilter) else null,scrolling.value)
            if(!ready || !routedStartup) Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center) { CircularProgressIndicator() }

            else BoxWithConstraints(Modifier.fillMaxSize().tabSwipes(mainPages.any {it.first==page},org.retros.console.input.ControllerBindings::stepTab)
                .windowInsetsPadding(contentInsets).padding(settings.theme.safeArea.dp)) {
                val navigationScale=androidx.compose.ui.platform.LocalDensity.current.fontScale.coerceIn(1f,2f)
                val compact=maxWidth<760.dp*navigationScale
                // A wide landscape phone can still be too short for the full rail.
                // Keep content layout responsive to width independently of navigation.
                val compactNavigation=compact || maxHeight<600.dp*navigationScale
                val density=androidx.compose.ui.platform.LocalDensity.current
                val safe=settings.theme.safeArea.dp
                val layoutDirection=androidx.compose.ui.platform.LocalLayoutDirection.current
                val extraTop=(touchEdge-safe-with(density){contentInsets.getTop(this).toDp()}).coerceAtLeast(0.dp)
                val extraLeft=(touchEdge-safe-with(density){contentInsets.getLeft(this,layoutDirection).toDp()}).coerceAtLeast(0.dp)
                val pageHeader:@Composable ()->Unit={
                    Row(Modifier.fillMaxWidth().heightIn(min=26.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween) {
                        Text("CONSOLE  /  ${page.uppercase()}",modifier=Modifier.weight(1f).padding(end=8.dp),maxLines=1,overflow=TextOverflow.Ellipsis,color=t.muted,fontSize=10.sp,letterSpacing=1.7.sp)
                        Row(horizontalArrangement=Arrangement.spacedBy(12.dp),verticalAlignment=Alignment.CenterVertically) {
                            if(sampleLibrary) Text(if(compact)"SAMPLE" else "SAMPLE LIBRARY",color=t.secondaryText,fontSize=10.sp,letterSpacing=1.sp)
                            Text("$libraryCount games",color=t.muted,fontSize=12.sp)
                        }
                    }
                }
                Column(Modifier.absolutePadding(left=extraLeft)) {
                    if(extraTop>0.dp) Row(Modifier.fillMaxWidth().height(extraTop),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                        Box(Modifier.weight(1f)){if(page!="Game")pageHeader()}
                        BatteryStatus()
                    } else if(!compactNavigation)Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.End) {BatteryStatus()}
                    if(compactNavigation) {
                        Row(Modifier.fillMaxWidth()) {
                            NavigationLightTrack(Modifier.weight(1f).horizontalScroll(rememberScrollState())) {
                                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {mainPages.forEach { (name,icon) -> NavigationItem(name,icon,page==name,true) {openTab(name)} }}
                            }
                            if(extraTop==0.dp)BatteryStatus(Modifier.align(Alignment.CenterVertically))
                            val menuSource=remember {MutableInteractionSource()}
                            val menuFocused by menuSource.collectIsFocusedAsState()
                            IconButton(soundedAction {vm.quickMenu.value=true},Modifier.size(52.dp).pressResponse(menuSource)
                                .consoleFocusOutline(menuFocused,RoundedCornerShape(14.dp)),interactionSource=menuSource) {
                                Icon(Icons.Outlined.Tune,"Quick menu",Modifier.iconResponse(menuFocused))
                            }
                        }
                        Spacer(Modifier.height(5.dp))
                    }
                    Row(Modifier.weight(1f),horizontalArrangement=Arrangement.spacedBy(if(compactNavigation) 0.dp else 24.dp)) {
                        if(!compactNavigation) Column(Modifier.width(172.dp*navigationScale).fillMaxHeight().navigationRailSurface().padding(top=10.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                            Row(Modifier.padding(start=12.dp,bottom=18.dp),verticalAlignment=Alignment.CenterVertically) { Image(painterResource(R.drawable.ic_launcher),contentDescription="RetrOS",modifier=Modifier.size(44.dp)); Spacer(Modifier.width(9.dp)); Column { Text("RetrOS",fontSize=25.sp,fontWeight=FontWeight.Bold,color=t.text,letterSpacing=(-1).sp); Text("ANDROID CONSOLE",fontSize=8.sp,color=t.muted,letterSpacing=1.5.sp) } }
                            NavigationLightTrack(Modifier.fillMaxWidth()) {
                                Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                                    mainPages.forEach { (name,icon) -> NavigationItem(name,icon,page==name || (page=="Game" && parentPage==name),false) {openTab(name)} }
                                    NavigationItem("Quick menu",Icons.Outlined.Tune,false,false) {vm.quickMenu.value=true}
                                }
                            }
                            Spacer(Modifier.weight(1f))
                            Text("●  Offline ready",color=t.accentText,fontSize=12.sp,modifier=Modifier.padding(horizontal=12.dp))
                            HorizontalDivider(color=t.border)
                            Text("v${org.retros.console.BuildConfig.VERSION_NAME}",color=t.muted,fontSize=10.sp,modifier=Modifier.padding(horizontal=12.dp,vertical=6.dp))
                        }
                        Box(Modifier.weight(1f)) {
                            CompositionLocalProvider(LocalFocusedScene provides focusScene,LocalPageChrome provides PageChrome(
                                resetRequest=tabScrollRequests[page] ?: 0, scrolling=scrolling, showHeader=page!="Game" && extraTop==0.dp,
                                header=pageHeader,
                                footer={
                            Row(Modifier.fillMaxWidth().padding(top=2.dp),horizontalArrangement=Arrangement.SpaceBetween) {
                                Text("D-pad  Navigate     ${org.retros.console.input.ControllerBindings.label(controllerBindings.confirm)} / Enter  Select     ${org.retros.console.input.ControllerBindings.label(controllerBindings.back)} / Esc  Back",color=t.muted,fontSize=12.sp,modifier=Modifier.weight(1f),maxLines=2)
                                if(page !in mainPages.map { it.first }) ConsoleTextAction({ backDispatcher?.onBackPressed() ?: back() },contentPadding=PaddingValues(0.dp),modifier=Modifier.heightIn(min=48.dp)) { Text("← Back",fontSize=11.sp) }
                            }
                                }
                            )) {
                            Box(Modifier.fillMaxSize()) {
                                // Restored rememberSaveable inputs do not distinguish separate games.
                                // Keep editors and artwork searches with their game while Library retains its own state.
                                val screenStateKey=when(page) {"Setup guide" -> "setup:$guideVisit"; "Game","Artwork" -> "$page:$selectedId";"Batch artwork" -> "$page:$systemFilter";else -> page}
                                pageState.SaveableStateProvider(screenStateKey) { Box(Modifier.fillMaxSize().arrival(screenStateKey)) { when(page) {
                                    "Home" -> HomeScreen(games,compact,::openGame,{game,state->
                                        if(state!=null)launchRequest("native:${state.coreId}",state.request(),game)
                                        else vm.action {
                                            val choices=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){vm.execution.choices(game,settings.values)}
                                            val provider=org.retros.console.execution.preferredProviderId(game,choices)
                                            if(provider.isBlank() && !game.demo)openGame(game) else launchRequest(provider,null,game)
                                        }
                                    },{systemFilter="";onlyFavourites=false;openTab("Library")},{onlyFavourites=true;openTab("Library")},{navigate("Folders")})
                                    "Library" -> LibraryScreen(games,systemFilter,onlyFavourites,{systemFilter=it},{onlyFavourites=it},::openGame,{navigate("Folders")},selectedId,{navigate("Batch artwork")})
                                    "Systems" -> SystemsScreen(games,{navigate("Folders")}) { systemFilter=it;onlyFavourites=false;openTab("Library") }
                                    "Game" -> if(selected!=null) GameScreen(vm,selected,{back()},::launchSelected,{navigate("Artwork")},{artPicker.launch(arrayOf("image/*"))},::launchSaved) else PageScrollColumn { EmptyPanel("Game unavailable","Return to your library to select another game.","Library",{openTab("Library")}) }
                                    "RetroArch setup" -> RetroArchSetupScreen(vm,settings,selected,coreSetupProvider,{
                                        runCatching {corePicker.launch(vm.emulators.cores.initialFolder(ProviderCatalog.all.first {it.id==coreSetupProvider}))}.onFailure {vm.notify("The core folder picker could not be opened. Initialise RetroArch first.")}
                                    },{launchSelected(coreSetupProvider)})
                                    "Help", "Setup guide" -> GuideScreen(page == "Setup guide",
                                        savedGuideStep,
                                        vm::guideStep, ::finishGuide, ::startGuide, ::guideAction,
                                        {createRomLibrary=true;romLibraryPicker.launch(null)}, {folderPicker.launch(null)},
                                        if (libraryCount==0 && !sampleLibrary) ({vm.onboard(true);finishGuide()}) else null)
                                    "Settings" -> SettingsScreen { navigate(it) }
                                    "Console mode" -> ConsoleModeScreen()
                                    "Emulation" -> EmulationSettingsScreen(vm,settings,::navigate)
                                    "Display" -> DisplaySettingsScreen(vm,settings,displays)
                                    "Background Studio" -> BackgroundStudioScreen(vm,settings.theme)
                                    "Appearance" -> AppearanceScreen(vm,settings.theme,{themeImport.launch(arrayOf("application/json","text/plain"))},{exportText=settings.theme.json();exportFile.launch("retros-theme.json")})
                                    "Folders" -> FoldersScreen(vm,settings,{folderPicker.launch(null)},{create,uri ->
                                        if(!create && uri!=null && settings.values["rom_library"]==uri.toString())vm.prepareRomLibrary(uri,false)
                                        else {createRomLibrary=create;romLibraryPicker.launch(uri)}
                                    })
                                    "Emulators" -> EmulatorsScreen(vm,settings)
                                    "Accounts" -> AccountsScreen(vm)
                                    "Batch artwork" -> BatchArtworkScreen(vm,systemFilter,{selectedId=it.id;parentPage="Batch artwork";navigate("Artwork")},{navigate("Accounts")})
                                    "Backups" -> ArtworkBackupScreen(vm)
                                    "Pause controls" -> PauseControlsScreen({navigate("Touch controls")})
                                    "Transfers" -> TransferScreen(vm,{receivingPicker.launch(null)})
                                    "PC & Android games" -> PcGamingScreen(vm,{navigate("Accounts")})
                                    "Achievements" -> AchievementsScreen(vm,{navigate("Accounts")})
                                    "Artwork" -> if(selected!=null) {
                                        val provider=if(parentPage=="Batch artwork")vm.batchArtwork.progress.collectAsStateWithLifecycle().value.provider else "screenscraper"
                                        ArtworkScreen(vm,selected,provider)
                                    } else PageScrollColumn { Text("Choose a game first.") }
                                    "Diagnostics" -> DiagnosticsScreen(vm,{exportText=vm.device.export();exportFile.launch("retros-compatibility.json")})
                                    "Controllers" -> ControllerSettingsScreen(vm,{navigate("Touch controls")})
                                    "Touch controls" -> TouchControlsScreen(vm)
                                    "About" -> AboutScreen()
                                } } }
                            }
                            }

                        }
                    }
                }
            }
            SnackbarHost(snackbar,Modifier.align(Alignment.BottomCenter).padding(24.dp))
            if(busy) Row(Modifier.align(Alignment.TopEnd).padding(24.dp).clip(RoundedCornerShape(14.dp)).background(t.panel).border(1.dp,t.border,RoundedCornerShape(14.dp)).padding(10.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) { CircularProgressIndicator(Modifier.size(20.dp),strokeWidth=2.dp); Text("Contacting provider…",fontSize=12.sp); ConsoleTextAction(vm::cancelOnline) { Text("Cancel") } }
            if(launching) ConsoleDialog(onDismissRequest=vm::cancelLaunch,title={Text(selected?.title ?: "Preparing game")},text={
                Column(verticalArrangement=Arrangement.spacedBy(12.dp)) {
                    selected?.let {game->
                        Box(Modifier.fillMaxWidth().height(94.dp).clip(RoundedCornerShape(12.dp)).background(t.elevated)) {
                            ArtworkScene(remember(game.id,game.media,game.artwork){gameScene(game)},Modifier.matchParentSize(),header=true)
                            Cover(game,Modifier.align(Alignment.CenterStart).padding(8.dp).width(66.dp).fillMaxHeight(),small=true)
                        }
                    }
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(corePreparation.message.ifBlank {"Checking emulator and core…"})
                }
            },confirmButton={ConsoleButton("Cancel",vm::cancelLaunch)})
            if(quickMenu && !launching && ready && settings.onboarded)QuickMenu(vm,settings,{vm.quickMenu.value=false},::navigate)
            if(exit) ConsoleDialog(onDismissRequest={exit=false},title={Text("Leave RetrOS?")},text={Column(verticalArrangement=Arrangement.spacedBy(10.dp)) {
                Text("Your library and settings are saved.")
                ConsoleButton("Android settings",{exit=false;(context as? Activity)?.let {org.retros.console.startup.ConsoleLauncher.leave(it,Intent(android.provider.Settings.ACTION_SETTINGS))}})
                ConsoleButton("Change default Home",{exit=false;(context as? Activity)?.let {org.retros.console.startup.ConsoleLauncher.leave(it,Intent(android.provider.Settings.ACTION_HOME_SETTINGS))}})
                org.retros.console.startup.ConsoleLauncher.alternatives(context).forEach {(component,label) ->ConsoleButton("Open $label",{exit=false;(context as? Activity)?.let {org.retros.console.startup.ConsoleLauncher.leave(it,org.retros.console.startup.ConsoleLauncher.alternateIntent(component,context.packageName))}})}
                ConsoleButton("Recovery",{exit=false;(context as? Activity)?.let {org.retros.console.startup.ConsoleLauncher.recovery(it)}})
            }},confirmButton={ConsoleButton("Stay",{exit=false},primary=true)})
            simulated?.let { game -> ConsoleDialog(onDismissRequest={simulated=null},title={Text("Demo session")},text={Column(verticalArrangement=Arrangement.spacedBy(14.dp)) { Cover(game,Modifier.fillMaxWidth().height(150.dp),true); Text("${game.title} is a fictional sample. This simulates launching and returning; no emulator or game is running.") }},confirmButton={ConsoleButton("Return to console",{simulated=null},primary=true)}) }
        }
    }
}

@Composable private fun NavigationItem(name: String,icon: ImageVector,selected: Boolean,compact: Boolean,onClick: ()->Unit) {
    val t=LocalTokens.current; val source=remember { MutableInteractionSource() }; val focused by source.collectIsFocusedAsState()
    val requester=remember { FocusRequester() }
    val focusManager=androidx.compose.ui.platform.LocalFocusManager.current
    val keyboard=androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val navigate=soundedAction(onClick)
    val shape=RoundedCornerShape(14.dp)
    val surface=if(selected)t.elevated.copy(alpha=if(focused).32f else .74f) else Color.Transparent
    Row(Modifier.focusRequester(requester).navigationLight(focused).pressResponse(source)
        .then(if(compact)Modifier else Modifier.fillMaxWidth()).heightIn(min=52.dp)
        .consoleFocusOutline(focused,shape).clip(shape).background(surface)
        .then(if(selected)Modifier.border(1.dp,t.focus.copy(alpha=.52f),shape) else Modifier)
        .clickable(source,null) {keyboard?.hide();focusManager.clearFocus();requester.requestFocus();navigate()}
        .padding(horizontal=14.dp,vertical=12.dp).semantics {this.selected=selected;contentDescription=name},
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        Icon(icon,null,Modifier.size(21.dp).iconResponse(focused),tint=if(selected || focused)t.secondaryText else t.muted)
        Text(name,color=if(selected || focused)t.text else t.muted,fontSize=14.sp,
            fontWeight=if(selected || focused)FontWeight.SemiBold else FontWeight.Normal,maxLines=1,overflow=TextOverflow.Ellipsis)
    }
}

@Composable private fun LibraryScreen(games: List<Game>,system: String,favourites: Boolean,onSystem: (String)->Unit,onFavourites: (Boolean)->Unit,open: (Game)->Unit,folders: ()->Unit,restoreId: String,scrape: ()->Unit) {
    var query by rememberSaveable { mutableStateOf("") }; var sort by rememberSaveable { mutableStateOf("Title") }; var layout by rememberSaveable { mutableStateOf("Grid") }; var systemDialog by remember { mutableStateOf(false) }
    val terms=remember(query){query.trim().split(Regex("\\s+")).filter {it.isNotBlank()}}
    var trophies by rememberSaveable {mutableStateOf(false)}
    val list=remember(games,system,favourites,terms,sort,trophies){games.filter { game->(!trophies || game.raGameId>0 && game.raHash.isNotBlank()) && (system.isBlank() || game.systemId==system) && (!favourites || game.favourite) && terms.all {game.title.contains(it,true)} }.let { when(sort) { "Recent" -> it.sortedByDescending { g->g.lastPlayed }; "Added" -> it.sortedByDescending { g->g.added }; else -> it.sortedBy { g->g.title.lowercase() } } }}
    val controls: @Composable ()->Unit = {
        Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
            org.retros.console.theme.ConsoleTextField(query,{query=it},label={Text("Search games")},singleLine=true,modifier=Modifier.consoleTextNavigation().fillMaxWidth(),leadingIcon={Icon(Icons.Outlined.Search,null)})
            LibraryToolbar(if(system.isBlank()) "All systems ▾" else Systems.byId(system).shortName+" ▾",favourites,sort,layout,
                {systemDialog=true},{onFavourites(!favourites)},{sort=when(sort) {"Title"->"Recent";"Recent"->"Added";else->"Title"}},
                {layout=if(layout=="Grid") "List" else "Grid"},scrape,trophies,{trophies=!trophies})
        }
    }
    val empty: @Composable ()->Unit = { EmptyPanel("No games here yet",if(query.isNotBlank()) "Try another search or clear your filters." else "Add a folder or choose a different system.","Manage folders",folders) }
    if(layout=="Grid") PageLazyGrid(GridCells.Adaptive(145.dp),verticalArrangement=Arrangement.spacedBy(10.dp),horizontalArrangement=Arrangement.spacedBy(12.dp),contentPadding=PaddingValues(6.dp),modifier=Modifier.focusGroup()) {
        item(key="library:controls",span={GridItemSpan(maxLineSpan)},contentType="controls") { controls() }
        if(list.isEmpty()) item(key="library:empty",span={GridItemSpan(maxLineSpan)}) { empty() }
        items(list,key={it.id},contentType={"game"}) { GameTile(it,{open(it)},restoreFocus=it.id==restoreId) }
    } else PageLazyColumn(verticalArrangement=Arrangement.spacedBy(8.dp),contentPadding=PaddingValues(3.dp)) {
        item(key="library:controls",contentType="controls") { controls() }
        if(list.isEmpty()) item(key="library:empty") { empty() }
        items(list,key={it.id},contentType={"game"}) {game->
            ClickCard({open(game)},label=game.title,game=game) {
                Row(Modifier.fillMaxWidth().padding(horizontal=10.dp,vertical=5.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                    Cover(game,Modifier.size(44.dp),small=true)
                    Column(Modifier.weight(1f)){
                        Text(game.title,fontWeight=FontWeight.SemiBold,maxLines=2,overflow=TextOverflow.Ellipsis)
                        Text(Systems.byId(game.systemId).name,color=LocalTokens.current.muted,fontSize=12.sp)
                    }
                    if(game.favourite)Icon(Icons.Outlined.Star,"Favourite",Modifier.size(18.dp),LocalTokens.current.accentText)
                    if(game.raGameId>0 && game.raHash.isNotBlank())Icon(Icons.Outlined.EmojiEvents,"RetroAchievements supported",Modifier.size(18.dp),LocalTokens.current.accentText)
                }
            }
        }
    }

    if(systemDialog) SelectionDialog("Choose system",listOf("" to "All systems")+Systems.all.map { it.id to it.name },system,{onSystem(it);systemDialog=false},{systemDialog=false})
}

@Composable fun SelectionDialog(title: String,choices: List<Pair<String,String>>,selected: String,onChoose: (String)->Unit,onDismiss: ()->Unit) {
    var query by remember { mutableStateOf("") }
    val scroll=rememberLazyListState()
    ConsoleDialog(onDismissRequest=onDismiss,scrollBody=false,title={Text(title)},text={org.retros.console.input.ControllerScrollTarget(scroll);Column(verticalArrangement=Arrangement.spacedBy(12.dp)) { if(choices.size>8) org.retros.console.theme.ConsoleTextField(query,{query=it},label={Text("Find an option")},singleLine=true,modifier=Modifier.consoleTextNavigation()); LazyColumn(Modifier.heightIn(max=360.dp),state=scroll,verticalArrangement=Arrangement.spacedBy(8.dp)) { items(choices.filter { it.second.contains(query,true) },key={it.first}) { (id,label)->ConsoleButton(label,{onChoose(id)},Modifier.fillMaxWidth(),primary=id==selected) } } }},confirmButton={ConsoleButton("Cancel",onDismiss)})
}


