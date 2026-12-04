package org.retros.console

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.withLock
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import org.retros.console.data.*
import org.retros.console.device.DeviceCapabilities
import org.retros.console.emulator.*
import org.retros.console.library.SafScanner
import org.retros.console.model.*
import org.retros.console.online.*
import org.retros.console.theme.ThemeSpec
import java.io.File

class AppViewModel(app: Application): AndroidViewModel(app), KoinComponent {
    val repository: LibraryRepository by inject()
    val settingsRepository: SettingsRepository by inject()
    val scanner: SafScanner by inject()
    val libraryMonitor: org.retros.console.library.LibraryMonitor by inject()
    val libraryFiles: org.retros.console.library.LibraryFiles by inject()
    fun importFolder(uri: Uri,system: String="unknown")=action {
        getApplication<Application>().contentResolver.takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION)
        libraryFiles.import(uri,system){libraryMonitor.request()}
    }
    fun deleteRoms(token: String,done: ()->Unit)=action {
        batchArtwork.pause()
        val count=libraryFiles.delete(token);libraryMonitor.request();notify("Deleted $count ROM files. Saves and artwork were kept.");done()
    }
    private val folderMigration by lazy {org.retros.console.library.FolderGrantMigration(
        read={settingsRepository.settings.first().values["folder_grant_migration"]?.takeIf {it.isNotBlank()}?.let {val json=org.json.JSONObject(it);json.getString("old") to json.getString("new")}},
        write={move ->settingsRepository.option("folder_grant_migration",move?.let {org.json.JSONObject().put("old",it.first).put("new",it.second).toString()}.orEmpty())},
        rows=repository::regrantRoot,settings=settingsRepository::regrantFolder
    )}
    val preparingFolders=MutableStateFlow(false)
    fun prepareRomLibrary(uri: Uri,create: Boolean,selectForReceiving: Boolean=false)=action {
        require(!transfer.state.value.running && !preparingFolders.value) {"Stop receiving before changing the managed ROM destination."}
        preparingFolders.value=true
        try {
            scanner.editSources {
            folderMigration.recover()
            batchArtwork.pause()
            val current=settingsRepository.settings.first()
            val existing=current.folders.find {org.retros.console.library.RomFolders.sameLocation(uri,Uri.parse(it.uri))}
            val updating=existing!=null && current.values["rom_library"]==existing.uri
            val nested=create && existing==null
            require(current.folders.filterNot {it==existing}.none {org.retros.console.library.RomFolders.overlaps(uri,Uri.parse(it.uri))}) {"This location overlaps a scanned folder. Use the existing folder as your ROM library instead."}
            val root=withContext(Dispatchers.IO) {
                org.retros.console.library.RomFolders.retainWriteAccess(getApplication(),uri)
                org.retros.console.library.RomFolders.prepare(getApplication(),uri,nested)
            }
            val location=if(nested)root.uri.toString() else uri.toString()
            if(existing!=null && existing.uri!=location)folderMigration.change(existing.uri,location)
            settingsRepository.romLibrary(LibraryFolder(location,if(nested)"RetrOS / ROMs" else root.name ?: "ROMs"),
                (!updating || selectForReceiving) && android.provider.DocumentsContract.getTreeDocumentId(uri).substringBefore(':') in setOf("primary","home"))
            }
            libraryMonitor.request()
            notify("ROM folders updated. Existing games were kept; empty systems stay hidden.")
        } finally {preparingFolders.value=false}
    }
    val emulators: EmulatorRegistry by inject()
    val vault: CredentialVault by inject()
    val services: OnlineServices by inject()
    val batchArtwork: BatchArtwork by inject()
    val quickMenu=MutableStateFlow(false)
    val artworkBackupStatus=MutableStateFlow("")
    val artworkBackupBusy=MutableStateFlow(false)
    private var artworkBackupJob: Job?=null
    fun cancelArtworkBackup(){artworkBackupJob?.cancel()}
    fun artworkBackup(uri: Uri,import: Boolean,replace: Boolean=false) {
        if(artworkBackupBusy.value)return
        artworkBackupBusy.value=true
        artworkBackupJob=viewModelScope.launch {
            try {
                batchArtwork.pause()
                val app=getApplication<Application>();val directory=File(app.filesDir,"artwork")
                artworkBackupStatus.value=if(import)"Checking backup…" else "Preparing artwork…"
                val result=withContext(Dispatchers.IO) {
                    if(import) {
                        val input=app.contentResolver.openInputStream(uri) ?: error("Backup unavailable")
                        val restored=input.use {ArtworkBackup.restore(it,directory,app.cacheDir,repository,replace){artworkBackupStatus.value=it}}
                        "Restored ${restored.restored} covers · kept ${restored.kept} existing · ${restored.unmatched} games not matched · ${restored.ambiguous} conflicting covers skipped."
                    }else {
                        val output=app.contentResolver.openOutputStream(uri,"wt") ?: error("Destination unavailable")
                        val count=output.use {ArtworkBackup.export(games.value,directory,it){artworkBackupStatus.value=it}}
                        "Artwork for $count games backed up."
                    }
                }
                artworkBackupStatus.value=result
            }catch(e: CancellationException){artworkBackupStatus.value="Cancelled. A partially exported file can be discarded.";throw e}
            catch(e: Exception){artworkBackupStatus.value=if(e is IllegalArgumentException)e.message ?: "Invalid backup." else "Backup could not finish. Check storage space and file access."}
            finally {artworkBackupBusy.value=false}
        }
    }
    fun collectionBackup(uri:Uri,type:String,restore:Boolean) {
        if(artworkBackupBusy.value)return
        artworkBackupBusy.value=true
        artworkBackupStatus.value=if(restore)"Checking backup…" else "Preparing backup…"
        artworkBackupJob=viewModelScope.launch { try{
            val ctx=getApplication<Application>();batchArtwork.pause()
            artworkBackupStatus.value=withContext(Dispatchers.IO){
                if(restore)ctx.contentResolver.openInputStream(uri)!!.use{CollectionBackup.restore(ctx,repository,type,it){title->artworkBackupStatus.value=title}}
                else ctx.contentResolver.openOutputStream(uri,"wt")!!.use{val n=CollectionBackup.export(ctx,repository,type,it){title->artworkBackupStatus.value=title};"$n files backed up."}
            }
        }catch(e:CancellationException){artworkBackupStatus.value="Cancelled.";throw e}
        catch(e:Exception){artworkBackupStatus.value=e.message ?: "Backup failed."}finally{artworkBackupBusy.value=false} }
    }
    fun startScrape(system: String,provider: String,replace: Boolean)=action {
        withContext(Dispatchers.IO) {services.checkArtworkCredentials(provider);batchArtwork.prepare(games.value,system,provider,replace,"screenscraper" in services.configuredArtworkProviders() && MediaScrapes.enabled(settings.value.values).isNotEmpty())}
        resumeScrape()
    }
    fun resumeScrape()=action {
        require(batchArtwork.progress.value.retryAt<=System.currentTimeMillis()) {"Wait for the provider's retry time before resuming."}
        androidx.core.content.ContextCompat.startForegroundService(getApplication(),Intent(getApplication(),ArtworkService::class.java))
    }
    fun pauseScrape()=action {batchArtwork.pause()}
    private val achievementCache: AchievementCache by inject()
    val web: WebTransport by inject()
    val device: DeviceCapabilities by inject()
    val transfer: org.retros.console.transfer.TransferServer by inject()
    val execution: org.retros.console.execution.ExecutionRegistry by inject()
    val nativeApps=MutableStateFlow<List<Pair<String,String>>>(emptyList())
    val executionChoices=MutableStateFlow<Pair<String,List<org.retros.console.execution.ExecutionAvailability>>>("" to emptyList())
    private var executionGame: Game?=null
    private var executionJob: Job?=null
    val games=repository.games.map {rows->rows.filterNot {it.missing}}.stateIn(viewModelScope,SharingStarted.Eagerly,emptyList())
    val startupError=MutableStateFlow(false)
    val settings=settingsRepository.settings.catch {startupError.value=true;emit(Settings())}.stateIn(viewModelScope,SharingStarted.Eagerly,Settings())
    val ready=MutableStateFlow(false)
    val message=MutableStateFlow<String?>(null)
    val busy=MutableStateFlow(false)
    val launching=MutableStateFlow(false)
    private var launchJob: Job?=null
    fun launch(activity: android.app.Activity,game: Game,provider: String,savedState: String?=null,result: (LaunchResult)->Unit) {
        if(launching.value)return
        launching.value=true
        launchJob=viewModelScope.launch {
            try {
                val current=settingsRepository.settings.first()
                var historyWarning: String?=null
                val outcome=org.retros.console.execution.dispatchAndRecordGameLaunch(game,provider,repository,{historyWarning=it}) {
                    execution.launch(activity,org.retros.console.execution.GameLaunchRequest(game,current.values+("native.theme" to current.theme.json())+("frontend.launchMotion" to (!current.theme.reducedMotion && !current.theme.lowPower && current.theme.motionIntensity>0f && !activity.getSystemService(android.os.PowerManager::class.java).isPowerSaveMode).toString())+(savedState?.let {mapOf("native.resume" to it)} ?: emptyMap())),provider)
                }
                if(outcome is LaunchResult.Dispatched && !provider.startsWith("native:") && !game.demo) {
                    val journal=PlaytimeJournal(File(getApplication<Application>().filesDir,"playtime"),game.id,estimated=true)
                    withContext(Dispatchers.IO){journal.active(true)};externalPlaytime=journal
                    externalPlaytimeJob?.cancel();externalPlaytimeJob=viewModelScope.launch(Dispatchers.IO) {while(isActive){delay(15000);journal.checkpoint()}}
                }
                result(outcome)
                historyWarning?.let(::notify)
            }
            catch(e: CancellationException) {throw e}
            catch(e: Exception) {notify("Launch preparation failed. Check your connection and emulator setup.")}
            finally {launching.value=false}
        }
    }
    fun cancelLaunch() {launchJob?.cancel();emulators.cores.cancel()}
    val providers=MutableStateFlow<List<ProviderAvailability>>(emptyList())
    val input=MutableStateFlow("Press a button or move a stick. Keyboard and touch remain available.")
    val connectedControllers=MutableStateFlow<List<String>>(emptyList())
    val profile=MutableStateFlow<RaProfile?>(null)
    val achievements=MutableStateFlow<AchievementProgress?>(null)
    val artworkResults=MutableStateFlow<List<ArtworkCandidate>>(emptyList())
    val raMatches=MutableStateFlow<List<Pair<Int,String>>>(emptyList())
    private var onlineJob: Job?=null
    private var artworkGeneration=0L
    private var raGeneration=0L
    init {viewModelScope.launch {AccountUpdates.changes.collect {provider->
        onlineJob?.cancelAndJoin();artworkGeneration++;raGeneration++;artworkResults.value=emptyList();raMatches.value=emptyList()
        if(provider=="ra"){profile.value=null;achievements.value=null}
    }}; viewModelScope.launch {try {
        try {folderMigration.recover()}catch(e: CancellationException){throw e}catch(_: Exception){notify("Folder access repair is pending. Re-grant the library folder to retry.")}
        repository.collectPlaytime(File(getApplication<Application>().filesDir,"playtime"));settingsRepository.settings.first();profile.value=withContext(Dispatchers.IO) {achievementCache.profile()};refreshEmulators();ready.value=true
        val config=settingsRepository.settings.first()
        val managed=config.values["rom_library"].orEmpty()
        if(managed.isNotBlank() && config.values["media_layout_v1"]!=managed) {
            try {
                val ctx=getApplication<Application>()
                withContext(Dispatchers.IO){org.retros.console.library.LibraryStorage.lock.withLock {
                    org.retros.console.library.RomFolders.ensureMediaFolders(ctx,org.retros.console.library.RomFolders.open(ctx,Uri.parse(managed)))
                }}
                settingsRepository.option("media_layout_v1",managed);libraryMonitor.request()
            } catch(e: CancellationException){throw e} catch(_: Exception){notify("Reconnect the ROM library to finish creating media folders.")}
        }
    }catch(e: CancellationException){throw e}catch(_: Exception){startupError.value=true}} }
    init {viewModelScope.launch {ready.first {it};scanner.progress.map {it.running}.distinctUntilChanged().filter {!it}.collect {
        if(ready.value)runCatching {RomAchievements.scan(getApplication(),repository,services)}
    }}}
    init {viewModelScope.launch {
        ready.first {it}
        val config=settingsRepository.settings.first()
        val root=config.values["rom_library"].orEmpty()
        if(root.isNotBlank() && config.values["public_covers_v1"]!=root){
            repository.games.first {games->games.any {it.root==root}}
            if(MediaScrapes.migrateCovers(getApplication(),repository,root))settingsRepository.option("public_covers_v1",root)
        }
    }}
    fun checkAchievementRom(game:Game)=action {notify(RomAchievements.checkGame(getApplication(),repository,services,game))}
    fun scanAchievements()=action {RomAchievements.scan(getApplication(),repository,services,true);notify(RomAchievements.status.value)}
    fun notify(text: String) { message.value=text }
    fun action(block: suspend ()->Unit) { viewModelScope.launch { try { block() } catch(e: CancellationException) { throw e } catch(e: Exception) { notify(if(e is ServiceException || e is IllegalArgumentException) e.message ?: "Please check your settings." else "The operation could not be completed. Check storage access and try again.") } } }
    fun online(block: suspend ()->Unit) {
        if(onlineJob!=null && onlineJob?.isCompleted==false) { notify("An online request is already in progress."); return }
        onlineJob=viewModelScope.launch { busy.value=true; try { block() } catch(e: CancellationException) { throw e } catch(e: Exception) { notify(if(e is ServiceException || e is IllegalArgumentException) e.message ?: "Request failed." else "The provider returned data that could not be read. Try again later.") } finally { busy.value=false } }
    }
    fun cancelOnline() { onlineJob?.cancel() }
    fun onboard(demo: Boolean) = action { repository.demo(demo); settingsRepository.onboard(demo) }
    fun guideStep(step: Int?) = action { settingsRepository.guideStep(step) }
    fun theme(value: ThemeSpec) = action { settingsRepository.theme(value) }
    fun option(key: String,value: String) = action { settingsRepository.option(key,value) }
    fun favourite(game: Game) = action { repository.update(game.id) { it.copy(favourite=!it.favourite) } }
    fun update(game: Game,change: (Game)->Game) = action { repository.update(game.id,change) }
    fun addFolder(uri: Uri,system: String="unknown") = action {
        require(!preparingFolders.value) {"Wait for ROM folders to finish."}
        scanner.editSources {
        folderMigration.recover()
        withContext(Dispatchers.IO) {
            val currentSettings=settingsRepository.settings.first()
            val current=currentSettings.folders
            val existing=current.find {org.retros.console.library.RomFolders.sameLocation(uri,Uri.parse(it.uri))}
            val managed=existing!=null && existing.uri in listOf(currentSettings.values["rom_library"],currentSettings.values["transfer_folder"])
            require(existing==null || existing.uri==uri.toString() || existing.uri!=currentSettings.values["transfer_folder"] || !transfer.state.value.running) {"Stop receiving before replacing access to its destination folder."}
            val resolver=getApplication<Application>().contentResolver
            try {resolver.takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)}
            catch(e: SecurityException){if(managed)throw e;resolver.takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION)}
            val name=DocumentFile.fromTreeUri(getApplication(),uri)?.name ?: "Game folder"
            require(!org.retros.console.library.SystemFolders.excluded(name)) {"BIOS, saves and artwork folders are not game libraries."}
            require(current.filterNot {it==existing}.none {org.retros.console.library.RomFolders.overlaps(uri,Uri.parse(it.uri))}) {"This folder overlaps one already in your library."}
            if(existing==null) settingsRepository.folders(current+LibraryFolder(uri.toString(),name,system))
            else if(existing.uri!=uri.toString()) {batchArtwork.pause();folderMigration.change(existing.uri,uri.toString())}
        }
        settingsRepository.onboard(false)
        }
        libraryMonitor.request()
        notify("Source linked. Games appear automatically while it is available.")
    }
    fun folderSystem(folder: LibraryFolder,system: String) = action {
        require(!preparingFolders.value) {"Wait for ROM folders to finish."}
        scanner.editSources {
        folderMigration.recover()
        val current=settingsRepository.settings.first()
        settingsRepository.folders(current.folders.map {if(org.retros.console.library.RomFolders.sameLocation(Uri.parse(it.uri),Uri.parse(folder.uri)))it.copy(systemId=system) else it})
        }
        libraryMonitor.request()
    }
    fun removeFolder(folder: LibraryFolder) = action {
        require(!preparingFolders.value) {"Wait for ROM folders to finish."}
        scanner.editSources {
        folderMigration.recover()
        val current=settingsRepository.settings.first()
        val actual=current.folders.find {org.retros.console.library.RomFolders.sameLocation(Uri.parse(it.uri),Uri.parse(folder.uri))} ?: return@editSources
        require(current.values["transfer_folder"]!=actual.uri || !transfer.state.value.running) {"Stop receiving before removing its destination folder."}
        repository.removeRoot(actual.uri); settingsRepository.folders(current.folders.filterNot {it.uri==actual.uri})
        val grant=org.retros.console.library.RomFolders.grant(Uri.parse(actual.uri))
        if(settingsRepository.settings.first().folders.none {org.retros.console.library.RomFolders.grant(Uri.parse(it.uri))==grant}) runCatching {getApplication<Application>().contentResolver.releasePersistableUriPermission(grant,Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)}
        if(current.values["rom_library"]==actual.uri)settingsRepository.option("rom_library","")
        if(current.values["transfer_folder"]==actual.uri)settingsRepository.option("transfer_folder","")
        }
        libraryMonitor.request()
        notify("Folder removed from the library. Source files are untouched.")
    }
    fun scan()=action {folderMigration.recover();val folders=settingsRepository.settings.first().folders;if(folders.isEmpty())notify("Add a game folder first.") else scanner.start(viewModelScope,folders)}
    fun refreshPlayHistory()=action {
        externalPlaytime?.let {withContext(Dispatchers.IO){it.checkpoint(closed=true)}};externalPlaytime=null;externalPlaytimeJob?.cancel()
        repository.collectPlaytime(File(getApplication<Application>().filesDir,"playtime"))
    }
    private var externalPlaytime: PlaytimeJournal?=null
    private var externalPlaytimeJob: Job?=null
    fun refreshEmulators() = action { providers.value=withContext(Dispatchers.IO) { emulators.availability() };executionGame?.let(::inspectExecution) }
    fun inspectExecution(game: Game) {
        executionGame=game;executionJob?.cancel()
        executionJob=viewModelScope.launch {val options=settingsRepository.settings.first().values;val choices=withContext(Dispatchers.IO) {execution.choices(game,options)};executionChoices.value=game.id to choices}
    }
    fun removeImportedGame(game: Game)=action {require(game.root=="android" || game.root.startsWith("steam:"));repository.removeEntry(game.id);notify("Removed from your library. The installed game is unchanged.")}
    fun receivingFolder(uri: Uri)=action {
        require(uri.authority=="com.android.externalstorage.documents" && android.provider.DocumentsContract.getTreeDocumentId(uri).substringBefore(':') in setOf("primary","home")) {"Choose an internal-storage ROM library folder."}
        prepareRomLibrary(uri,false,selectForReceiving=true)
    }
    fun startReceiver()=action {folderMigration.recover();require(!preparingFolders.value) {"Wait for ROM folders to finish."};require(settingsRepository.settings.first().values["transfer_folder"].orEmpty().isNotBlank()) {"Choose a receiving folder first."};androidx.core.content.ContextCompat.startForegroundService(getApplication(),Intent(getApplication(),org.retros.console.transfer.TransferService::class.java))}
    fun stopReceiver() {getApplication<Application>().stopService(Intent(getApplication(),org.retros.console.transfer.TransferService::class.java))}
    private var autoReceiveAttempted=false
    // Start once per frontend session; returning from a folder picker must not
    // restart the old destination after the user explicitly stopped receiving.
    fun autoReceive() {if(autoReceiveAttempted)return;autoReceiveAttempted=true;action {ready.first {it};val s=settingsRepository.settings.first();if(!preparingFolders.value && s.values["transfer_auto"]=="true" && s.values["transfer_folder"].orEmpty().isNotBlank())startReceiver()}}
    fun listNativeApps()=action {nativeApps.value=withContext(Dispatchers.IO) {execution.installedApps()}}
    fun addNativeApp(id: String,title: String)=action {require(nativeApps.value.any {it.first==id});repository.importEntry(Game(id="android:$id",title=title,systemId="android",uri="android-app://$id",root="android",providerId="android"));notify("Added $title to your library.")}
    fun importSteam()=online {require(settings.value.values["pc_enabled"]=="true") {"Enable the PC subsystem first."};val imported=services.steamLibrary();repository.importEntries(imported);notify("Imported ${imported.size} Steam library entries. Download and authenticate in your selected runtime.")}
    fun saveAccount(provider: String,values: Map<String,String>) = action {
        batchArtwork.pause()
        onlineJob?.cancelAndJoin()
        artworkGeneration++;raGeneration++;artworkResults.value=emptyList();raMatches.value=emptyList()
        if(provider=="ra") {profile.value=null;achievements.value=null}
        withContext(Dispatchers.IO) {if(provider=="ra"){achievementCache.clear();if(values["username"]!=vault.read("ra.username") || !values["password"].isNullOrBlank())vault.write("ra.token","")}; values.forEach { (key,value)->vault.write("$provider.$key",value) };web.clearCache() }
        notify("Account details saved securely on this device. Use Test connection to verify them.")
    }
    fun disconnect(provider: String) = action {batchArtwork.pause(); onlineJob?.cancelAndJoin(); withContext(Dispatchers.IO) { vault.clear(provider);if(provider=="ra")achievementCache.clear(); web.clearCache() }; if(provider=="ra") { profile.value=null; achievements.value=null; raMatches.value=emptyList() }; artworkResults.value=emptyList(); notify("Account disconnected and cached API responses cleared.") }
    fun testAccount(id: String) = online { notify(services.test(id)) }
    private var lastProfileAttempt=0L
    fun showAchievementProfile() {
        val snapshot=profile.value
        val now=System.currentTimeMillis()
        if(busy.value || now-lastProfileAttempt<60_000L || (snapshot!=null && snapshot.mediaVersion>=2 && now-snapshot.fetchedAt<900_000L))return
        lastProfileAttempt=now
        val generation=raGeneration
        viewModelScope.launch {
            val connected=withContext(Dispatchers.IO){vault.read("ra.username").isNotBlank() && vault.read("ra.key").isNotBlank()}
            if(connected && generation==raGeneration && !busy.value)refreshProfile()
        }
    }
    fun refreshProfile() = online {val result=services.profile(true);profile.value=result;saveAchievementSnapshot {achievementCache.save(result)}}
    fun progress(id: Int) = online { achievements.value=withContext(Dispatchers.IO) {achievementCache.progress(id)};val result=services.progress(id);achievements.value=result;saveAchievementSnapshot {achievementCache.save(result)} }
    private suspend fun saveAchievementSnapshot(save: ()->Unit) {
        try {withContext(Dispatchers.IO) {save()}}
        catch(e: CancellationException) {throw e}
        catch(e: Exception) {notify("Updated from RetroAchievements. This snapshot could not be saved for offline use.")}
    }
    fun clearGameRequests() {raGeneration++;raMatches.value=emptyList();cancelOnline()}
    fun clearArtworkResults() {artworkGeneration++;artworkResults.value=emptyList();cancelOnline()}
    fun searchRa(systemId: String) { val generation=++raGeneration;raMatches.value=emptyList();online { val results=services.raGames(systemId);if(generation==raGeneration) raMatches.value=results } }
    fun searchArtwork(provider: String,title: String,system: String) {val generation=++artworkGeneration;online { artworkResults.value=emptyList();val results=services.search(provider,title,system);if(generation==artworkGeneration) {artworkResults.value=results;if(results.isEmpty())notify("No matching games found. Try a shorter title or another provider.")} } }
    fun chooseArtwork(candidate: ArtworkCandidate) {val generation=++artworkGeneration;online {val results=services.images(candidate);if(generation==artworkGeneration) {artworkResults.value=results;if(results.none {it.imageUrl.isNotBlank()})notify("No cover images were returned for this match.")} } }
    fun fetchGameMedia(game:Game,candidate:ArtworkCandidate)=online {
        require(MediaScrapes.enabled(settingsRepository.settings.first().values).isNotEmpty()) {"Select box artwork, videos or manuals first."}
        val current=repository.games.value.firstOrNull {it.id==game.id} ?: return@online
        val added=MediaScrapes.store(getApplication(),current,candidate,null,services,web)
        if(added.isNotEmpty())repository.addMedia(mapOf(game.id to added))
        notify(if(added.isEmpty())"No additional matching media available." else "Saved ${added.size} media files for ${game.title}.")
    }
    fun applyArtwork(game: Game,candidate: ArtworkCandidate) = online {
        require(candidate.imageUrl.isNotBlank()) { "Choose a cover image first." }
        val file=File(getApplication<Application>().filesDir,"artwork").apply { mkdirs() }.resolve("${game.id}-${java.util.UUID.randomUUID()}.image")
        web.artwork(candidate.imageUrl,file)
        val media=MediaScrapes.store(getApplication(),game,candidate,file,services,web)
        repository.update(game.id) { it.copy(media=org.retros.console.library.GameMedia.encode(org.retros.console.library.GameMedia.decode(it.media)+media),artwork=file.absolutePath,artworkCredit=candidate.credit,description=candidate.description.ifBlank { it.description }) }
        if(game.artwork.isNotBlank()) withContext(Dispatchers.IO) { File(game.artwork).takeIf { it.parentFile==file.parentFile }?.delete() }
        notify("Artwork saved for ${game.title}.")
    }
    fun localArtwork(game: Game,uri: Uri) = action { withContext(Dispatchers.IO) {
        val file=File(getApplication<Application>().filesDir,"artwork").apply { mkdirs() }.resolve("${game.id}-${java.util.UUID.randomUUID()}.image")
        val data=getApplication<Application>().contentResolver.openInputStream(uri)?.use { readBounded(it,12*1024*1024) } ?: error("No image")
        val bitmap=android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds=true }
        android.graphics.BitmapFactory.decodeByteArray(data,0,data.size,bitmap)
        require(bitmap.outWidth in 1..16000 && bitmap.outHeight in 1..16000 && bitmap.outWidth.toLong()*bitmap.outHeight<=40_000_000) { "Choose a valid image, up to 16000 pixels per side and 40 megapixels." }
        file.writeBytes(data); repository.update(game.id) { it.copy(artwork=file.absolutePath,artworkCredit="User-supplied artwork") }; if(game.artwork.isNotBlank()) File(game.artwork).takeIf { it.parentFile==file.parentFile }?.delete()
    }; notify("Local artwork applied.") }
    fun importTheme(uri: Uri) = action { val text=withContext(Dispatchers.IO) { getApplication<Application>().contentResolver.openInputStream(uri)?.use { readBounded(it,32768).toString(Charsets.UTF_8) } ?: error("No theme") }; settingsRepository.theme(ThemeSpec.parse(text)); notify("Theme imported.") }
    suspend fun previewArtwork(url: String): File? = withContext(Dispatchers.IO) {
        val directory=File(getApplication<Application>().cacheDir,"artwork-preview").apply {mkdirs()}
        val id=java.security.MessageDigest.getInstance("SHA-256").digest(url.toByteArray()).joinToString("") {"%02x".format(it)}
        val file=File(directory,id)
        if(file.exists()) return@withContext file
        try { web.artwork(url,file);directory.listFiles()?.sortedBy {it.lastModified()}?.dropLast(16)?.forEach {it.delete()};file }
        catch(e: CancellationException) {throw e} catch(e: Exception) {file.delete();null}
    }
    fun export(uri: Uri,text: String) = action { withContext(Dispatchers.IO) { getApplication<Application>().contentResolver.openOutputStream(uri,"wt")?.bufferedWriter()?.use { it.write(text) } ?: error("Cannot write") }; notify("Export saved.") }
    @OptIn(coil.annotation.ExperimentalCoilApi::class)
    fun clearArtworkCache() = action {
        batchArtwork.pause();onlineJob?.cancelAndJoin();artworkGeneration++;artworkResults.value=emptyList()
        withContext(Dispatchers.IO) { web.clearCache(); coil.Coil.imageLoader(getApplication()).diskCache?.clear();File(getApplication<Application>().cacheDir,"artwork-preview").listFiles()?.filter {it.isFile}?.forEach {it.delete()} }
        notify("Download cache cleared. Selected artwork is kept.")
    }
}
