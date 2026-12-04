package org.retros.console.emulation.runtime

import android.content.*
import android.database.Cursor
import android.net.Uri
import android.os.*
import org.retros.console.display.ExternalDisplayManager
import org.retros.console.display.NativeControllerFocusPolicy
import org.retros.console.emulation.settings.*
import org.retros.console.emulation.catalog.CoreSettingsLayer

internal object NativeLaunchSessions {
    data class Identity(val core: String,val game: String,val generation: Long,val created: Long=SystemClock.elapsedRealtime(),val system: String="") {
        private var observationSequence=-1L
        @Synchronized fun claimObservation(order: Long): Boolean {
            if(order<0 || order<=observationSequence)return false
            observationSequence=order;return true
        }
    }
    private val sessions=java.util.concurrent.ConcurrentHashMap<String,Identity>()
    private val generations=java.util.concurrent.atomic.AtomicLong()
    fun register(token: String,core: String,game: String,system: String=""){
        sessions.entries.removeIf {SystemClock.elapsedRealtime()-it.value.created>12*60*60*1000L}
        if(sessions.size>=4)sessions.entries.minByOrNull {it.value.created}?.let {sessions.remove(it.key)}
        sessions[token]=Identity(core,game,generations.incrementAndGet(),system=system)
    }
    fun identity(token: String)=sessions[token]
    fun activeGame(gameId: String)=sessions.values.any {it.game==gameId}
    fun activeCore(coreId: String)=sessions.values.any {it.core==coreId}
    fun end(token: String){sessions.remove(token)}
}

/** Non-exported same-UID rendezvous. Main is the only settings/display owner. */
class NativeControlProvider: ContentProvider() {
    private val main=Handler(Looper.getMainLooper())
    private val homeLink=NativeObservationLink({action->main.post {action()}},{_,_->context?.let {ExternalDisplayManager.from(it)?.ownHomeLost()}})
    private val lifetimeLink=NativeObservationLink({action->main.post {action()}},{token,failed->
        NativeLaunchSessions.end(token)
        context?.let {ExternalDisplayManager.from(it)?.nativeEnd(token,failed)}
    })
    override fun onCreate()=true
    override fun call(method: String,arg: String?,extras: Bundle?): Bundle {
        check(Binder.getCallingUid()==Process.myUid()) {"Private native session boundary"}
        if(method=="achievementCredentials" || method=="achievementToken"){
            val vault=org.retros.console.data.CredentialVault(requireNotNull(context))
            val name=vault.read("ra.username")
            if(method=="achievementCredentials")return Bundle().apply {
                putString("user",name)
                val token=vault.read("ra.token")
                putBoolean("isToken",token.isNotBlank())
                putString("secret",token.ifBlank{vault.read("ra.password")})
            }
            val data=requireNotNull(extras)
            val current=vault.read("ra.token").ifBlank{vault.read("ra.password")}
            val fresh=data.getString("token").orEmpty()
            if(name.isNotBlank() && data.getString("user")==name && data.getString("previous")==current && fresh.length in 1..4096){
                vault.write("ra.token",fresh);vault.write("ra.password","")
            }
            return Bundle.EMPTY
        }
        if(method=="homeFocus") {
            require(arg==null)
            val data=requireNotNull(extras)
            require(data.keySet()==setOf("focused","focusedAt","observedAt","sequence","lifetime"))
            val focused=data.getBoolean("focused");val focusedAt=data.getLong("focusedAt")
            val observedAt=data.getLong("observedAt");val sequence=data.getLong("sequence")
            val lifetime=requireNotNull(data.getBinder("lifetime"))
            require(focusedAt>=0 && observedAt>=focusedAt && sequence>=0)
            main.post {
                val manager=context?.let {ExternalDisplayManager.from(it)} ?: return@post
                val replaced=!homeLink.owns("home",lifetime)
                homeLink.observe("home",lifetime) {manager.ownHomeFocus(focused,focusedAt,observedAt,sequence,replaced)}
            }
            return Bundle.EMPTY
        }
        val token=requireNotNull(arg);require(Regex("[a-f0-9-]{36}").matches(token))
        val data=requireNotNull(extras)
        when(method) {
            "ownsLaunch" -> {
                require(data.keySet()==setOf("core","game"))
                val identity=NativeLaunchSessions.identity(token)
                return Bundle().apply { putBoolean("current",identity!=null && identity.core==data.getString("core") && identity.game==data.getString("game")) }
            }
            "phoneDisplay" -> {
                require(data.keySet()==setOf("action","result"))
                requireNotNull(NativeLaunchSessions.identity(token))
                val action=requireNotNull(data.getString("action"));require(action in setOf("","on","dim","off","activate"))
                @Suppress("DEPRECATION") val reply=requireNotNull(data.getParcelable<ResultReceiver>("result"))
                main.post {reply.send(1,ExternalDisplayManager.from(context!!)?.nativePhoneControls(token,action) ?: Bundle.EMPTY)}
            }
            "coreProfile", "resetCoreProfile" -> {
                val reset=method=="resetCoreProfile"
                require(data.keySet()==if(reset)setOf("version","commit") else setOf("key","value","version","commit"))
                val identity=requireNotNull(NativeLaunchSessions.identity(token))
                val core=NativeRuntime.manifest(context!!).cores.single {it.id==identity.core && it.version==data.getString("version") && it.commit==data.getString("commit")}
                val key=NativeRuntime.profileKey(core.id,CoreSettingsLayer.GAME,identity.game)
                val repository=org.koin.core.context.GlobalContext.get().get<org.retros.console.data.SettingsRepository>()
                if(reset) return kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) {
                    val remaining=repository.clearOption(key)
                    val inherited=NativeRuntime.launchOptions(core,identity.system,identity.game,remaining)
                    Bundle().apply { putString("options",org.json.JSONObject(inherited).toString()) }
                }
                val option=requireNotNull(data.getString("key"));val value=requireNotNull(data.getString("value"));core.coreOptions.validate(option,value)
                require(core.coreOptions.byKey.getValue(option).unavailableReason.isBlank())
                kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) {
                    repository.updateOption(key) {raw ->
                        val previous=NativeRuntime.profileValues(raw,core.coreOptions)
                        org.json.JSONObject().put("schema",1).put("values",org.json.JSONObject(previous+(option to value))).toString()
                    }
                }
            }
            "profile" -> {
                require(data.keySet()==setOf("scope","patch","reset") || data.keySet()==setOf("scope","patch","reset","inheritShader"))
                val identity=requireNotNull(NativeLaunchSessions.identity(token)) {"This session is no longer registered."}
                val scope=CoreSettingsLayer.valueOf(requireNotNull(data.getString("scope")))
                require(scope==CoreSettingsLayer.GAME || scope==CoreSettingsLayer.CORE)
                val patch=HostSettingsLayers.parsePatch(requireNotNull(data.getString("patch")))
                val reset=data.getBoolean("reset")
                val key=HostSettingsLayers.storageKey(identity.core,scope,if(scope==CoreSettingsLayer.GAME)identity.game else identity.core)
                kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) {
                    org.koin.core.context.GlobalContext.get().get<org.retros.console.data.SettingsRepository>().updateOption(key) {raw->
                        val previous=raw?.let(HostSettingsLayers::parsePatch) ?: HostSettingsPatch()
                        HostSettingsLayers.encodePatch(if(reset)HostSettingsPatch() else if(data.getBoolean("inheritShader"))HostSettingsLayers.resetField(previous,"videoShader") else HostSettingsLayers.merge(previous,patch))
                    }
                }
            }
            "observe" -> {
                require(data.keySet()==setOf("display","visible","lifetime","observedAt","sequence"))
                val display=data.getInt("display",-1);require(display in -1..65535)
                val visible=data.getBoolean("visible");val lifetime=requireNotNull(data.getBinder("lifetime"))
                val observedAt=data.getLong("observedAt");val sequence=data.getLong("sequence")
                main.post {
                    val now=SystemClock.elapsedRealtime()
                    if(observedAt<0 || observedAt>now || now-observedAt>2000 || sequence<0)return@post
                    val identity=NativeLaunchSessions.identity(token) ?: return@post
                    if(!identity.claimObservation(sequence))return@post
                    val manager=ExternalDisplayManager.from(context!!) ?: return@post
                    lifetimeLink.observe(token,lifetime) {
                        manager.nativeObserve(token,identity.generation,display,visible,observedAt,sequence)
                    }
                }
            }
            "recoverFocus" -> {
                require(data.keySet()==setOf("display","task","disconnectedAt","lostAt","reconnectedAt","requestedAt","lifetime","result"))
                val display=data.getInt("display",-1);require(display in 1..65535)
                val task=data.getInt("task",-1);require(task>=0)
                val request=NativeControllerFocusPolicy.Request(display,data.getLong("disconnectedAt"),data.getLong("lostAt"),data.getLong("reconnectedAt"))
                val requestedAt=data.getLong("requestedAt");val lifetime=requireNotNull(data.getBinder("lifetime"))
                @Suppress("DEPRECATION") val result=requireNotNull(data.getParcelable<ResultReceiver>("result"))
                main.post {
                    val manager=context?.let {ExternalDisplayManager.from(it)}
                    val authorization=if(NativeLaunchSessions.identity(token)!=null && lifetimeLink.owns(token,lifetime))
                        manager?.nativeControllerFocusAllowed(token,task,request,requestedAt) ?: 0L else 0L
                    result.send(if(authorization>0)1 else 0,Bundle().apply {
                        putBoolean("setupNeeded",authorization==0L && manager?.nativeControllerRecoveryEnabled()==true && !manager.state.value.controlsReady)
                        putLong("authorizedAt",SystemClock.uptimeMillis())
                        putLong("authorization",authorization)
                    })
                }
            }
            "commitFocus" -> {
                require(data.keySet()==setOf("authorization","committedAt","lifetime"))
                val authorization=data.getLong("authorization");require(authorization>0)
                val committedAt=data.getLong("committedAt");val lifetime=requireNotNull(data.getBinder("lifetime"))
                main.post {
                    if(NativeLaunchSessions.identity(token)==null || !lifetimeLink.owns(token,lifetime))return@post
                    context?.let {ExternalDisplayManager.from(it)?.nativeCommitControllerFocus(token,authorization,committedAt)}
                }
            }
            "reattachDisplay" -> {
                require(data.keySet()==setOf("task","requestedAt","lifetime","result"))
                val task=data.getInt("task",-1);require(task>=0)
                val requestedAt=data.getLong("requestedAt");val lifetime=requireNotNull(data.getBinder("lifetime"))
                @Suppress("DEPRECATION") val result=requireNotNull(data.getParcelable<ResultReceiver>("result"))
                main.post {
                    val target=if(NativeLaunchSessions.identity(token)!=null && lifetimeLink.owns(token,lifetime))
                        context?.let {ExternalDisplayManager.from(it)?.nativeReattachmentTarget(token,task,requestedAt)} ?: 0 else 0
                    result.send(target,Bundle().apply {putLong("at",SystemClock.uptimeMillis())})
                }
            }
            "end" -> {require(data.isEmpty);main.post {
                lifetimeLink.end(token)
            }}
            else -> throw IllegalArgumentException("Unsupported native session operation")
        }
        return Bundle.EMPTY
    }
    override fun query(uri: Uri,projection: Array<out String>?,selection: String?,selectionArgs: Array<out String>?,sortOrder: String?): Cursor?=throw UnsupportedOperationException()
    override fun getType(uri: Uri): String?=null
    override fun insert(uri: Uri,values: ContentValues?): Uri?=throw UnsupportedOperationException()
    override fun delete(uri: Uri,selection: String?,selectionArgs: Array<out String>?): Int=throw UnsupportedOperationException()
    override fun update(uri: Uri,values: ContentValues?,selection: String?,selectionArgs: Array<out String>?): Int=throw UnsupportedOperationException()
}

/** Main-thread lifetime handoff: establish a live death link before accepting any visibility. */
internal class NativeObservationLink(private val post: (() -> Unit) -> Unit,private val invalidate: (String,Boolean) -> Unit) {
    private class Link(val token: String,val binder: IBinder) {lateinit var death: IBinder.DeathRecipient}
    private var current: Link?=null
    fun owns(token: String,binder: IBinder)=current?.let {it.token==token && it.binder===binder && binder.isBinderAlive}==true
    fun observe(token: String,binder: IBinder,accept: () -> Boolean): Boolean {
        if(!binder.isBinderAlive){end(token,true);return false}
        val previous=current
        if(previous?.token==token && previous.binder===binder)return accept()
        val next=Link(token,binder)
        next.death=IBinder.DeathRecipient {post {if(current===next)end(token,true)}}
        try {binder.linkToDeath(next.death,0)}catch(_: Exception){unlink(next);end(token,true);return false}
        var accepted=false
        try {
            if(!binder.isBinderAlive){end(token,true);return false}
            accepted=accept()
            if(accepted){current=next;previous?.let(::unlink)}
            return accepted
        }finally {if(!accepted)unlink(next)}
    }
    fun end(token: String,failed: Boolean=false) {
        current?.takeIf {it.token==token}?.let {current=null;unlink(it)}
        invalidate(token,failed)
    }
    private fun unlink(link: Link){runCatching {link.binder.unlinkToDeath(link.death,0)}}
}

internal object NativeControlClient {
    private val worker=java.util.concurrent.Executors.newSingleThreadExecutor {task->Thread(task,"RetrOS session control").apply {isDaemon=true}}
    private val uri=Uri.parse("content://org.retros.console.nativecontrol")
    private val observations=java.util.concurrent.ConcurrentHashMap<String,Pair<Context,Bundle>>()
    private val draining=java.util.concurrent.atomic.AtomicBoolean()
    private val sequence=java.util.concurrent.atomic.AtomicLong()
    private val homePending=java.util.concurrent.atomic.AtomicReference<Pair<Context,Bundle>?>(null)
    private val homeDraining=java.util.concurrent.atomic.AtomicBoolean()
    fun phoneDisplay(context: Context,token: String,action: String="",finished: (Bundle)->Unit) {
        val data=Bundle().apply {putString("action",action);putParcelable("result",NativeResultReceiver.portable {_,result->finished(result ?: Bundle.EMPTY)})}
        worker.execute {runCatching {context.contentResolver.call(uri,"phoneDisplay",token,data)}.onFailure {Handler(Looper.getMainLooper()).post {finished(Bundle.EMPTY)}}}
    }
    fun homeFocus(context: Context,focused: Boolean,focusedAt: Long,lifetime: IBinder) {
        homePending.set(context to Bundle().apply {
            putBoolean("focused",focused);putLong("focusedAt",focusedAt);putLong("observedAt",SystemClock.uptimeMillis())
            putLong("sequence",sequence.incrementAndGet());putBinder("lifetime",lifetime)
        })
        drainHome()
    }
    private fun drainHome() {
        if(!homeDraining.compareAndSet(false,true))return
        worker.execute {
            try {while(true){val next=homePending.getAndSet(null) ?: break;runCatching {next.first.contentResolver.call(uri,"homeFocus",null,next.second)}}}
            finally {homeDraining.set(false);if(homePending.get()!=null)drainHome()}
        }
    }
    fun report(context: Context,token: String,display: Int,visible: Boolean,lifetime: IBinder) {
        val data=Bundle().apply {putInt("display",display);putBoolean("visible",visible);putBinder("lifetime",lifetime);putLong("observedAt",SystemClock.elapsedRealtime());putLong("sequence",sequence.incrementAndGet())}
        observations[token]=context.applicationContext to data
        drain()
    }
    private fun drain(){if(draining.compareAndSet(false,true))worker.execute {
        try{observations.keys.toList().forEach {token->observations.remove(token)?.let {(context,data)->runCatching {context.contentResolver.call(uri,"observe",token,data)}}}}
        finally{draining.set(false);if(observations.isNotEmpty())drain()}
    }}
    fun ownsLaunch(context:Context,token:String,core:String,game:String):Boolean {
        val request=Bundle().apply {putString("core",core);putString("game",game)}
        return context.contentResolver.call(uri,"ownsLaunch",token,request)?.getBoolean("current")==true
    }
    fun end(context: Context,token: String){observations.remove(token);worker.execute {runCatching {context.contentResolver.call(uri,"end",token,Bundle())}}}
    fun recoverFocus(context: Context,token: String,task: Int,request: NativeControllerFocusPolicy.Request,lifetime: IBinder,finished: (Long,Boolean)->Unit) {
        val data=Bundle().apply {
            putInt("display",request.display);putInt("task",task);putLong("disconnectedAt",request.disconnectedAt)
            putLong("lostAt",request.lostAt);putLong("reconnectedAt",request.reconnectedAt)
            putLong("requestedAt",SystemClock.uptimeMillis());putBinder("lifetime",lifetime)
            putParcelable("result",NativeResultReceiver.portable {code,result ->
                    val authorization=if(code==1 && result!=null && SystemClock.uptimeMillis()-result.getLong("authorizedAt") in 0..500)result.getLong("authorization") else 0L
                    finished(authorization,result?.getBoolean("setupNeeded")==true)
            })
        }
        worker.execute {
            runCatching {context.contentResolver.call(uri,"recoverFocus",token,data)}
        }
    }
    fun commitFocus(context: Context,token: String,authorization: Long,lifetime: IBinder) {
        val data=Bundle().apply {putLong("authorization",authorization);putLong("committedAt",SystemClock.uptimeMillis());putBinder("lifetime",lifetime)}
        worker.execute {runCatching {context.contentResolver.call(uri,"commitFocus",token,data)}}
    }
    fun reattachDisplay(context: Context,token: String,task: Int,lifetime: IBinder,finished: (Int)->Unit) {
        val data=Bundle().apply {
            putInt("task",task);putLong("requestedAt",SystemClock.uptimeMillis());putBinder("lifetime",lifetime)
            putParcelable("result",NativeResultReceiver.portable {code,result ->
                    finished(if(code in 1..65535 && result!=null && SystemClock.uptimeMillis()-result.getLong("at") in 0..500)code else 0)
            })
        }
        worker.execute {runCatching {
            // A coalesced phone-window observation must precede its placement request even
            // when another drain was already queued on this worker.
            observations.remove(token)?.let {(owner,observation)->owner.contentResolver.call(uri,"observe",token,observation)}
            context.contentResolver.call(uri,"reattachDisplay",token,data)
        }.onFailure {
            android.util.Log.w("RetrOSDisplay","Native relocation reply failed: ${it.javaClass.simpleName}")
            Handler(Looper.getMainLooper()).post {finished(0)}
        }}
    }
    fun profile(context: Context,token: String,scope: CoreSettingsLayer,patch: HostSettingsPatch,reset: Boolean,inheritShader:Boolean=false,finished: (Boolean)->Unit) {
        val data=Bundle().apply {putString("scope",scope.name);putString("patch",HostSettingsLayers.encodePatch(patch));putBoolean("reset",reset);if(inheritShader)putBoolean("inheritShader",true)}
        worker.execute {val success=runCatching {context.contentResolver.call(uri,"profile",token,data)}.isSuccess;Handler(Looper.getMainLooper()).post {finished(success)}}
    }
    fun coreProfile(context: Context,token: String,core: org.retros.console.emulation.catalog.CoreDescriptor,key: String,value: String,finished: (Boolean)->Unit) {
        val data=Bundle().apply {putString("key",key);putString("value",value);putString("version",core.version);putString("commit",core.commit)}
        worker.execute {val success=runCatching {context.contentResolver.call(uri,"coreProfile",token,data)}.isSuccess;Handler(Looper.getMainLooper()).post {finished(success)}}
    }
    fun resetCoreProfile(context: Context,token: String,core: org.retros.console.emulation.catalog.CoreDescriptor,finished: (Map<String,String>?)->Unit) {
        val data=Bundle().apply {putString("version",core.version);putString("commit",core.commit)}
        worker.execute {
            val inherited=runCatching {
                val reply=context.contentResolver.call(uri,"resetCoreProfile",token,data)
                val json=org.json.JSONObject(requireNotNull(reply?.getString("options")))
                json.keys().asSequence().associateWith {key->json.getString(key).also {core.coreOptions.validate(key,it)}}
            }.getOrNull()
            Handler(Looper.getMainLooper()).post {finished(inherited)}
        }
    }
}

/** Only the framework Parcelable class crosses processes; its Binder retains the local callback. */
internal object NativeResultReceiver {
    fun portable(callback: (Int,Bundle?)->Unit): ResultReceiver {
        val local=object: ResultReceiver(Handler(Looper.getMainLooper())) {
            override fun onReceiveResult(code: Int,result: Bundle?)=callback(code,result)
        }
        val parcel=android.os.Parcel.obtain()
        return try {local.writeToParcel(parcel,0);parcel.setDataPosition(0);ResultReceiver.CREATOR.createFromParcel(parcel)}
        finally {parcel.recycle()}
    }
}
