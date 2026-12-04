package org.retros.console.emulation.runtime

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.Surface
import kotlinx.coroutines.flow.MutableStateFlow
import org.retros.console.emulation.catalog.CoreDescriptor
import java.io.File
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

data class SessionStatus(
    val ready: Boolean=false,val paused: Boolean=true,val closed: Boolean=false,val error: String?=null,
    val message: String="Preparing game…",val width: Int=160,val height: Int=144,val aspect: Float=160f/144f,
    val frames: Long=0,val fps: Double=0.0,val audioUnderruns: Int=0,val sampleRate: Int=0,val targetFps: Double=60.0,val playedMillis: Long=0,val inputLayout: Int=0,
    val engineSpeedPercent: Double?=null
)

/** One owner thread serializes every core lifecycle, save and audio operation. */
internal class NativeSession(
    private val context: Context,private val core: CoreDescriptor,private val gameId: String,
    private val uri: Uri,private val extension: String,private val options: Map<String,String>,
    private val onClosed: ()->Unit,
    private val backend: NativeBackend=when(core.id){"dolphin"->DolphinNativeBackend(context);"eden"->SwitchNativeBackend(context);"armsx2"->ArmsxBackend();else->JniNativeBackend},
    private val audioFactory: (Int,Int)->NativeAudioSink={rate,latency->NativeAudio(rate,latency)},
    initialHost: org.retros.console.emulation.settings.HostSettings=org.retros.console.emulation.settings.HostSettings(),
    private val collectDiagnostics: Boolean=false,
    private val initialState: String?=null,
    private val contentRoot: String="",private val contentRelativePath: String="",private val raConsole:Int=0,private val raHash:String=""
) {
    val status=MutableStateFlow(SessionStatus())
    @Volatile var captureAudio:((ShortArray,Int)->Unit)?=null
    val captureRate get()=if(backend.asynchronous)0 else status.value.sampleRate
    val achievementStatus=MutableStateFlow("")
    val achievementNotices=AchievementNotices()
    val videoTimeline=MutableStateFlow(0)
    private var achievementClient:NativeAchievements?=null
    val savedStates=MutableStateFlow<List<SavedState>>(emptyList())
    val ps2Patches=MutableStateFlow<Ps2PatchStatus?>(null)
    fun inspectPs2Patches(change: Ps2PatchGroup?=null)=submit {operation {
        require(core.id=="armsx2")
        ps2Patches.value=Ps2PatchStatus.read(change)
    }}
    private val commands=LinkedBlockingQueue<()->Unit>()
    private val buttons=AtomicInteger()
    private val pressedEdges=AtomicInteger()
    private val analogValues=java.util.concurrent.atomic.AtomicReference(IntArray(4))
    private var handle=0L
    private var audio: NativeAudioSink?=null
    private var surface: Surface?=null
    private val nextSurface=java.util.concurrent.atomic.AtomicLong()
    private var surfaceOwner=0L
    private var foreground=false
    private var manualPause=false
    private var stopping=false
    private val preparationCancelled=java.util.concurrent.atomic.AtomicBoolean()
    private var active=false
    private var store: SessionStorage?=null
    private val expectedMemorySizes=mutableMapOf<String,Int>()
    private val guard=NativeSessionGuard(File(context.filesDir,"native-session-health"),core.id)
    private var staged: NativeContent.Staged?=null
    private var restoredPreview: IntArray?=null
    private val pointerPressEdge=java.util.concurrent.atomic.AtomicBoolean()
    private val mousePressEdge=java.util.concurrent.atomic.AtomicBoolean()
    private val pointerValues=java.util.concurrent.atomic.AtomicReference(IntArray(3))
    private val triggerValues=java.util.concurrent.atomic.AtomicReference(floatArrayOf(0f,0f))
    private var rate=48000
    private var host=initialHost
    private var frameNanos=16_742_706L
    private val pcm=ShortArray(32768)
    private val performance=NativePerformanceTotals()
    private val playtime=org.retros.console.data.PlaytimeJournal(File(context.filesDir,"playtime"),gameId)
    private val worker=Thread(::work,"RetrOS native session").apply {start()}

    private fun submit(action: ()->Unit){if(!status.value.closed && status.value.error==null)commands.offer(action)}
    fun newSurfaceToken()=nextSurface.incrementAndGet()
    fun attachSurface(token: Long,value: Surface)=submit {if(token>=surfaceOwner){surfaceOwner=token;surface=value.takeIf {it.isValid};if(handle!=0L)backend.surface(handle,surface);reconcile()}}
    fun detachSurface(token: Long)=submit {if(token==surfaceOwner && surface!=null){surface=null;reconcile();if(handle!=0L)backend.surface(handle,null)}}
    fun foreground(value: Boolean)=submit {foreground=value;if(!value)clearInput();reconcile()}
    fun pause()=submit {manualPause=true;clearInput();reconcile();capturePausedPreview()}
    fun resume()=submit {manualPause=false;reconcile()}
    private fun clearInput(){buttons.set(0);pressedEdges.set(0);analogValues.set(IntArray(4));triggerValues.set(floatArrayOf(0f,0f));pointerValues.set(IntArray(3));pointerPressEdge.set(false);mousePressEdge.set(false)}
    fun pointer(x: Float,y: Float,pressed: Boolean,mouse: Boolean=false){if(pressed)(if(mouse)mousePressEdge else pointerPressEdge).set(true);pointerValues.set(intArrayOf(if(x.isFinite())(x.coerceIn(-1f,1f)*32767).toInt() else 0,if(y.isFinite())(y.coerceIn(-1f,1f)*32767).toInt() else 0,if(!pressed)0 else if(mouse)2 else 1))}
    fun triggers(left: Float,right: Float){triggerValues.set(floatArrayOf(left,right).map {if(it.isFinite())it.coerceIn(0f,1f) else 0f}.toFloatArray())}
    fun input(value: Int){val next=value and 65535;val previous=buttons.getAndSet(next);pressedEdges.getAndUpdate {it or (next and previous.inv())}}
    fun analog(lx: Float,ly: Float,rx: Float,ry: Float) {
        analogValues.set(floatArrayOf(lx,ly,rx,ry).map {if(it.isFinite())(it.coerceIn(-1f,1f)*32767).toInt() else 0}.toIntArray())
    }
    fun configure(value: org.retros.console.emulation.settings.HostSettings)=submit {
        val latencyChanged=host.audioLatencyMs!=value.audioLatencyMs;host=value
        if(latencyChanged && audio!=null){closeAudio();audio=audioFactory(rate,value.audioLatencyMs);if(active)audio?.play()}
        audio?.volume(value.audioVolume)
        if(handle!=0L)backend.volume(handle,value.audioVolume)
    }
    private fun refreshStates(){savedStates.value=StateGallery.list(File(context.filesDir,"native-saves"),gameId).filter {it.coreId==core.id && it.version==core.version && it.commit==core.commit && it.contentHash==store?.contentHash && it.abi==store?.abi}}
    private fun saveSnapshot(slot: Int,title: String) {store!!.saveState(slot,backend.saveState(handle),restoredPreview ?: runCatching {backend.preview(handle)}.getOrDefault(intArrayOf()),title);refreshStates()}
    private fun capturePausedPreview() {
        // Keep the last rendered image before Android destroys/replaces the game surface.
        // A subsequently emulated frame, state load or reset invalidates this position.
        if(!active && handle!=0L && status.value.ready && restoredPreview==null)
            restoredPreview=runCatching {backend.preview(handle)}.getOrNull()?.takeIf {it.isNotEmpty()}
    }
    fun save(slot: Int,title: String="State ${slot+1}")=submit {operation {saveSnapshot(slot,title);message("$title saved.")}}
    fun deleteState(state: SavedState)=submit {operation {require(savedStates.value.any {it.identity==state.identity});StateGallery.delete(state);refreshStates();message("State deleted.")}}
    fun renameState(state: SavedState,title: String)=submit {operation {require(savedStates.value.any {it.identity==state.identity});StateGallery.rename(state,title);refreshStates();message("State renamed.")}}
    fun saveAndExit(onStopping: ()->Unit={},onFailed: ()->Unit={})=submit {
        operation {saveSnapshot(StateGallery.RESUME_SLOT,"Resume");stopping=true}
        Handler(Looper.getMainLooper()).post(if(stopping)onStopping else onFailed)
    }
    private fun requestedSlot(raw: String, storage: SessionStorage): Int {
        require(raw.length<=4096)
        val request=org.json.JSONObject(raw)
        require(request.getString("core")==core.id && request.getString("version")==core.version &&
            request.getString("commit")==core.commit && request.getString("abi")==storage.abi && request.getString("content")==storage.contentHash) {
            "This state needs its original core build and game content. No save was changed."
        }
        return request.getInt("slot").also {require(it in 0 until StateGallery.SLOT_COUNT)}
    }
    fun load(request: String, onComplete: ((Boolean)->Unit)?=null)=submit {
        val loaded=operation {
            val storage=requireNotNull(store)
            val slot=requestedSlot(request,storage)
            val saved=storage.read("state",slot) ?: throw IllegalArgumentException("The selected state is no longer available.")
            val previous=backend.saveState(handle)
            try {
                SafeStateRestore.load(saved.bytes,previous) {backend.loadState(handle,it);achievementClient?.reset()}
            } catch(failure: UnsafeCoreState) {
                // A partially changed core must never continue or overwrite a good save.
                status.value=status.value.copy(error="The state could not be restored safely. Return to the library and relaunch.",paused=true)
                active=false;stopping=true
                throw failure
            }
            restoredPreview=storage.previewForPayload(saved.bytes)
            videoTimeline.value++
            clearInput();audio?.pause();if(active)audio?.play()
            message(if(saved.fromBackup)"Restored the previous verified state." else "State loaded.")
        }
        if(onComplete!=null)Handler(Looper.getMainLooper()).post {onComplete(loaded)}
    }
    fun reset()=submit {operation {backend.reset(handle);achievementClient?.reset();videoTimeline.value++;restoredPreview=null;clearInput();message("Game reset.")}}
    fun threeDsStylusFocus(focused: Boolean, options: Map<String, String>) {
        if(core.id!="azahar") return
        clearInput()
        submit { operation {
            if (handle == 0L) return@operation
            fun preference(key:String) = options[key] ?: core.coreOptions.byKey.getValue(key).defaultValue
            backend.option(handle,"citra_analog_function",if(focused)"touchscreen_pointer" else preference("citra_analog_function"))
            backend.option(handle,"citra_enable_touch_pointer_timeout",if(focused)"disabled" else preference("citra_enable_touch_pointer_timeout"))
            if(preference("citra_layout_option")=="single_screen") {
                val aspect=status.value.aspect
                val bottomIsPrimary=kotlin.math.abs(aspect-4f/3)<.01f || kotlin.math.abs(aspect-8f/3)<.01f
                if(!focused || !bottomIsPrimary)backend.option(handle,"citra_layout_option",if(focused)"picture_in_picture" else "single_screen")
            }
        } }
    }
    fun coreOption(key: String,value: String)=submit {operation {
        core.coreOptions.validate(key,value)
        require(core.coreOptions.byKey.getValue(key).unavailableReason.isBlank()) {"This option is not supported by the current host."}
        require(core.coreOptions.byKey[key]?.restartRequired!=true) {"This option requires a restart. Set it in Emulation settings before launching."}
        backend.option(handle,key,value);message("Session option applied.")
    }}
    fun exit(){preparationCancelled.set(true);submit {stopping=true}}
    fun restoreCoreOptions(previous: Map<String,String>,inherited: Map<String,String>)=submit {operation {
        for(key in previous.keys + inherited.keys) {
            val definition=core.coreOptions.byKey.getValue(key)
            if(previous[key]==inherited[key] || definition.restartRequired || definition.unavailableReason.isNotEmpty())continue
            val value=inherited[key]
            if(value==null)backend.inheritOption(handle,key,definition.defaultValue)
            else { core.coreOptions.validate(key,value);backend.option(handle,key,value) }
        }
    }}
    fun exportState(slot: Int,uri: Uri)=submit {operation {
        val bytes=store!!.export("state",slot)
        context.contentResolver.openOutputStream(uri,"wt")?.use {it.write(bytes)} ?: error("Backup destination unavailable.")
        message("Save backup exported.")
    }}
    fun importState(slot: Int,uri: Uri)=submit {operation {
        val bytes=context.contentResolver.openInputStream(uri)?.use {NativeContent.readBounded(it,SessionStorage.MAX_SAVE_BYTES)} ?: error("Backup unavailable.")
        store!!.import("state",bytes,slot);refreshStates();message("Backup verified and imported. Select Load state to restore it.")
    }}
    fun exportBattery(uri: Uri)=submit {operation {
        flushMemory()
        if(backend.fileMemory)store!!.commitBattery(memorySnapshot())
        val bytes=store!!.exportBattery()
        context.contentResolver.openOutputStream(uri,"wt")?.use {it.write(bytes)} ?: error("Backup destination unavailable.")
        message(if(backend.fileMemory)"Both PS2 memory cards exported." else "Battery progress exported, including its cartridge clock where supported.")
    }}
    fun importBattery(uri: Uri)=submit {operation {
        val encoded=context.contentResolver.openInputStream(uri)?.use {NativeContent.readBounded(it,SessionStorage.MAX_BATTERY_BYTES)} ?: error("Backup unavailable.")
        val imported=store!!.decodeBattery(encoded);val previous=memorySnapshot()
        require(imported.keys==previous.keys && imported.all {(key,bytes)->bytes.size==previous.getValue(key).size}) {"This backup does not match the cartridge's save memory."}
        try {
            for((key,bytes) in imported)backend.loadMemory(handle,if(key=="ram")0 else 1,bytes)
            store!!.commitBattery(imported)
        }catch(failure: Exception) {
            try{for((key,bytes) in previous)backend.loadMemory(handle,if(key=="ram")0 else 1,bytes)}catch(_: Exception){
                status.value=status.value.copy(error="Battery restore could not recover safely. Return to the library; your previous files are retained.",paused=true);active=false;stopping=true
            }
            throw failure
        }
        message(if(backend.fileMemory)"Both PS2 memory cards restored. Load your progress in the game." else "Battery backup verified and restored. Reset the game to use its imported progress.")
    }}
    private fun message(value: String){status.value=status.value.copy(message=value)}
    private fun operation(action: ()->Unit): Boolean {
        if(stopping || status.value.error!=null)return false
        return try {
            check(handle!=0L && status.value.ready)
            action()
            true
        } catch(e: Exception) {
            message(if(e is IllegalArgumentException)e.message ?: "Invalid session operation." else "The operation failed. Existing saves were kept.")
            false
        }
    }
    private fun flushMemory() {
        check(status.value.error==null) {"The core state is unavailable."}
        val target=store ?: return
        if(backend.fileMemory){backend.flushFiles(handle);return}
        val snapshot=memorySnapshot()
        if(snapshot.isNotEmpty())target.commitBattery(snapshot)
    }
    private fun memorySnapshot(): Map<String,ByteArray> {
        val snapshot=mutableMapOf<String,ByteArray>()
        for((type,name) in listOf(0 to "ram",1 to "rtc")) {
            val bytes=backend.saveMemory(handle,type)
            if(bytes.isNotEmpty())snapshot[name]=bytes
        }
        if(expectedMemorySizes.any {(name,size)->snapshot[name]?.size!=size}) {
            val error="The cartridge save memory changed unexpectedly. Previous saves were kept. Return to the library and relaunch."
            clearInput();active=false;stopping=true
            status.value=status.value.copy(error=error,paused=true)
            throw IllegalStateException(error)
        }
        // An initially absent optional RTC is allowed; once observed, every region must persist.
        // Publish sizes only after the whole pair passes, before any caller can commit its bytes.
        expectedMemorySizes.putAll(snapshot.mapValues {it.value.size})
        return snapshot
    }
    private fun reconcile() {
        val run=handle!=0L && status.value.ready && foreground && surface?.isValid==true && !manualPause && status.value.error==null
        if(run==active)return
        active=run
        backend.running(handle,run)
        if(!run)capturePausedPreview()
        performance.active(run)
        runCatching {playtime.active(run)}
        if(run){guard.running();audio?.play()} else {
            clearInput();audio?.pause()
            if(handle!=0L && status.value.ready)operation {flushMemory();guard.complete()}
        }
        status.value=status.value.copy(paused=!run)
    }
    private fun work() {
        try {
            val content=NativeContent.stage(context,uri,gameId,extension,core.contentExtensions,core.systems.any {it in setOf("psx","ps1","ps2","gc","gamecube","psp","wii","wiiu","dreamcast","nds","n3ds","neogeo","switch")},contentRoot,contentRelativePath,arcade=core.id=="mame",onProgress=::message,cancelled=preparationCancelled::get);staged=content
            if(preparationCancelled.get())return
            val storage=SessionStorage(File(context.filesDir,"native-saves"),gameId,core.id,core.version,commit=core.commit,contentHash=content.sha256);store=storage
            val firmware=File(context.filesDir,"native-firmware").apply {check(mkdirs() || isDirectory)}
            NativeSupplies.prepare(context)
            for(required in NativeFirmwarePolicy.required(core,options,extension) { File(firmware,it).isFile }) {
                val file=File(firmware,required.filename)
                require(file.isFile && file.length() in 1..(8*1024*1024)) {"Supply ${required.filename} in Emulation → Storage & BIOS first."}
                required.sizeBytes?.let {require(file.length()==it.toLong()) {"The required firmware size does not match."}}
                if(required.sha256!=null)require(required.acceptsHash(digest(file.readBytes()))) {"The required firmware checksum does not match."}
            }
            val system=when(core.id){"cemu"->WiiUContent.system(context,firmware,options);"azahar"->File(context.filesDir,"native-3ds").apply {check(mkdirs() || isDirectory)};"ppsspp"->PspAssets.prepare(context);"armsx2"->ArmsxAssets.prepare(context,firmware);"flycast"->NativeSupplies.dreamcast(firmware);else->firmware}
            if(backend.needsInitialSurface) {
                while(surface?.isValid!=true && !preparationCancelled.get()) commands.poll(50,TimeUnit.MILLISECONDS)?.invoke()
                if(preparationCancelled.get())return
            }
            check(guard.begin()) {"This core failed repeatedly. Choose another core, or deliberately retry from recovery."}
            val saves=if(core.id=="cemu")WiiUContent.prepareSaves(firmware,File(context.filesDir,"native-wiiu-saves"),core.firmware) else storage.directory
            handle=backend.create(core.libraryName,system.absolutePath,saves.absolutePath)
            if(backend.needsInitialSurface)backend.surface(handle,surface)
            for((key,value) in options){core.coreOptions.validate(key,value);backend.option(handle,key,value)}
            if(core.id=="azahar" && backend===JniNativeBackend) {
                val parent=if(options["citra_use_libretro_save_path"]=="Azahar Default")system else storage.directory
                val userDir=File(parent,"Azahar")
                NativeSupplies.azahar(context,userDir)
                AzaharMods(context.filesDir,gameId).mount(userDir,NativeCore.titleId(handle,content.path))
            }
            backend.load(handle,content.path,content.bytes)
            if(!backend.needsInitialSurface && surface?.isValid==true)backend.surface(handle,surface)
            val sessionHash=if(raConsole>0 && raHash.isEmpty() && !NativeAchievements.credentials(context)?.getString("secret").isNullOrBlank())
                runCatching {org.retros.console.online.RomAchievements.stagedHash(raConsole,content.path,if(core.id=="cps2")File(content.path).name else contentRelativePath)}.getOrNull().orEmpty() else raHash
            if(raConsole>0 && sessionHash.isNotEmpty() && (backend===JniNativeBackend || backend is ArmsxBackend)){
                runCatching {NativeAchievements(context,handle,::submit,achievementNotices::offer){achievementStatus.value=it}.also{achievementClient=it;it.start(raConsole,sessionHash)}}
            }
            if(!backend.fileMemory)for((type,name) in listOf(0 to "ram",1 to "rtc"))storage.read(name)?.let {
                backend.loadMemory(handle,type,it.bytes)
                expectedMemorySizes[name]=it.bytes.size
            }
            val info=backend.info(handle);rate=info[4].toInt();frameNanos=(1_000_000_000.0/info[3]).toLong()
            if(!backend.asynchronous)audio=audioFactory(rate,host.audioLatencyMs)
            audio?.volume(host.audioVolume);backend.volume(handle,host.audioVolume)
            initialState?.let {raw ->
                val saved=storage.read("state",requestedSlot(raw,storage)) ?: error("The selected state is no longer available.")
                backend.prepareRestore(handle)
                backend.loadState(handle,saved.bytes)
                backend.running(handle,false)
                restoredPreview=storage.previewForPayload(saved.bytes)
            }
            refreshStates()
            status.value=SessionStatus(ready=true,message="",width=info[0].toInt(),height=info[1].toInt(),aspect=info[2].toFloat().takeIf {it.isFinite() && it>0} ?: (info[0]/info[1]).toFloat(),sampleRate=rate,targetFps=info[3])
            reconcile()
            var next=System.nanoTime();var lastReport=next;var reportedFrames=0L;var frames=0L;var lastSave=next;var lastPlaytime=next
            var nextAchievementPoll=0L
            while(!stopping) {
                var command=commands.poll(if(active)0 else 50,TimeUnit.MILLISECONDS)
                while(command!=null && !stopping && status.value.error==null){command();command=commands.poll()}
                if(stopping)break
                if(!active){next=System.nanoTime();lastReport=next;reportedFrames=frames;continue}
                backend.buttons(handle,buttons.get() or pressedEdges.getAndSet(0))
                backend.analog(handle,analogValues.get())
                triggerValues.get().let {backend.triggers(handle,it[0],it[1])}
                pointerValues.get().let {
                    backend.pointer(handle,it[0],it[1],pointerPressEdge.getAndSet(false) || it[2]==1)
                    if(core.id=="azahar" && backend===JniNativeBackend)NativeCore.mouse(handle,mousePressEdge.getAndSet(false) || it[2]==2)
                }
                val count=backend.frame(handle,pcm)
                if(count<0){stopping=true;continue}
                val current=backend.info(handle)
                if(current[4].toInt()!=rate){closeAudio();rate=current[4].toInt();if(!backend.asynchronous)audio=audioFactory(rate,host.audioLatencyMs);audio?.volume(host.audioVolume);audio?.play()}
                frameNanos=(1_000_000_000.0/current[3]).toLong()
                val aspect=current[2].toFloat().takeIf {it.isFinite() && it>0} ?: (current[0]/current[1]).toFloat()
                if(stateGeometryChanged(current,aspect) || status.value.inputLayout!=current.getOrElse(6){0.0}.toInt())status.value=status.value.copy(inputLayout=current.getOrElse(6){0.0}.toInt(),width=current[0].toInt(),height=current[1].toInt(),aspect=aspect,sampleRate=rate,targetFps=current[3])
                audio?.failure?.let {throw IllegalStateException(it)}
                captureAudio?.invoke(pcm,count)
                audio?.offer(pcm,count)
                val nextFrames=if(backend.asynchronous || core.id=="cemu")current.getOrElse(5){0.0}.toLong().coerceAtLeast(frames) else frames+1
                if(nextFrames>frames){
                    restoredPreview=null
                    if(backend is DolphinNativeBackend && raConsole>0 && sessionHash.isNotEmpty() && achievementClient==null){
                        NativeDolphin.achievementBanks(handle)?.let {banks->
                            NativeAchievements(context,-1L,::submit,achievementNotices::offer){achievementStatus.value=it}.also{achievementClient=it;it.start(raConsole,sessionHash,banks)}
                        }
                    }
                    achievementClient?.frame()
                }
                performance.frame(nextFrames-frames);frames=nextFrames;val now=System.nanoTime()
                if(achievementClient!=null && now>=nextAchievementPoll){
                    achievementClient?.poll()
                    nextAchievementPoll=now+150_000_000L
                }
                if(now-lastReport>=1_000_000_000L) {
                    val fps=current.getOrNull(8)?.takeIf { it.isFinite() && it>0 } ?: ((frames-reportedFrames)*1_000_000_000.0/(now-lastReport))
                    performance.sample(fps);performance.audio(audio?.underruns?.get() ?: 0)
                    status.value=status.value.copy(frames=frames,fps=fps,engineSpeedPercent=current.getOrNull(7)?.takeIf { it.isFinite() && it>0 },playedMillis=playtime.elapsed(),audioUnderruns=performance.underruns.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
                    lastReport=now;reportedFrames=frames
                }
                if(now-lastPlaytime>=15_000_000_000L){runCatching {playtime.checkpoint()};lastPlaytime=now}
                if(now-lastSave>=30_000_000_000L){if(host.autosave)flushMemory();guard.healthy();lastSave=now}
                next+=frameNanos
                val remaining=next-System.nanoTime()
                if(remaining>0)TimeUnit.NANOSECONDS.sleep(remaining) else if(remaining < -frameNanos*3)next=System.nanoTime()
            }
            if(status.value.error==null){flushMemory();guard.complete()}
        }catch(e: Throwable) {
            if(!(e is java.util.concurrent.CancellationException && preparationCancelled.get()))
                status.value=status.value.copy(paused=true,error=if(e is IllegalArgumentException || e is IllegalStateException)e.message?.take(240) ?: "The native session failed." else "The native session could not continue. Your saved files were kept.")
        }finally {
            active=false
            performance.active(false)
            runCatching { playtime.checkpoint(closed=true) }
            runCatching { closeAudio() }
            runCatching { achievementClient?.close() }
            achievementClient=null
            if (handle!=0L) {
                try {
                    backend.close(handle)
                    android.util.Log.i("RetrOSNative","Released core ${core.id}")
                } catch (failure: Exception) {
                    android.util.Log.e("RetrOSNative","Could not release core ${core.id}",failure)
                    status.value=status.value.copy(error="The core could not shut down cleanly.")
                } finally {
                    handle=0L
                }
            }
            staged?.let {runCatching {it.cleanup()}}
            status.value=status.value.copy(closed=true,paused=true)
            if(collectDiagnostics)runCatching {
                NativeDiagnostics(File(context.filesDir,"native-diagnostics")).record(true,performance.report(
                    NativeRuntime.HOST_VERSION,core.id,core.version,android.os.Build.SUPPORTED_ABIS.first(),android.os.Build.MODEL,
                    if(status.value.error==null)NativeDiagnosticStatus.COMPLETED else NativeDiagnosticStatus.FAILED))
            }
            Handler(Looper.getMainLooper()).post(onClosed)
        }
    }
    private fun closeAudio(){audio?.let {performance.audio(it.underruns.get());it.close()};audio=null;performance.audioReplaced()}
    private fun stateGeometryChanged(info: DoubleArray,aspect: Float)=status.value.let {it.width!=info[0].toInt() || it.height!=info[1].toInt() || it.aspect!=aspect || it.sampleRate!=rate || it.targetFps!=info[3]}
}
