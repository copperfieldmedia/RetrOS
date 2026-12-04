package org.retros.console.emulator

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.*
import org.retros.console.model.Game
import org.retros.console.model.Systems
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

data class CorePreparation(val running: Boolean=false, val message: String="")

/** The user grants only RetroArch's cores folder through its own DocumentsProvider. */
class RetroArchCores(private val context: Context) {
    private val state=MutableStateFlow(CorePreparation())
    val progress=state.asStateFlow()
    private val mutex=Mutex()
    private var worker: Job?=null
    private val http=OkHttpClient.Builder().connectTimeout(20,TimeUnit.SECONDS).readTimeout(40,TimeUnit.SECONDS)
        .callTimeout(180,TimeUnit.SECONDS).followRedirects(false).followSslRedirects(false).build()

    fun cancel() { worker?.cancel() }
    fun folderKey(provider: EmulatorProvider)="retroarch_cores_${provider.packageName}"
    fun initialFolder(provider: EmulatorProvider): Uri {
        val data=context.packageManager.getApplicationInfo(provider.packageName,0).dataDir
        return DocumentsContract.buildDocumentUri("${provider.packageName}.documents","$data/cores")
    }
    suspend fun grant(provider: EmulatorProvider, uri: Uri): String = withContext(Dispatchers.IO) {
        val app=context.packageManager.getApplicationInfo(provider.packageName,0)
        require(context.packageManager.resolveContentProvider(uri.authority.orEmpty(),0)?.packageName==provider.packageName) {"Choose RetroArch's own cores folder."}
        require(validFolder(uri,provider.packageName,app.dataDir)) {"Choose the cores folder inside ${provider.name}, not a ROM or Android/data folder."}
        context.contentResolver.takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        val folder=DocumentFile.fromTreeUri(context,uri)
        require(folder?.isDirectory==true && folder.canRead() && folder.canWrite()) {"This folder must allow reading and writing. Open RetroArch once, then select its cores folder."}
        uri.toString()
    }
    suspend fun ensure(provider: EmulatorProvider,game: Game,options: Map<String,String>,app: ApplicationInfo): Boolean = withContext(Dispatchers.IO) {
        val name=coreName(game,options)
        corePath(game,options,app.dataDir)
        val uri=options[folderKey(provider)]?.let(Uri::parse) ?: return@withContext false
        if(!validFolder(uri,provider.packageName,app.dataDir)) return@withContext false
        if(context.packageManager.resolveContentProvider(uri.authority.orEmpty(),0)?.packageName!=provider.packageName)return@withContext false
        val folder=DocumentFile.fromTreeUri(context,uri) ?: return@withContext false
        if(!folder.canRead() || !folder.canWrite()) return@withContext false
        val abi=emulatorAbi(app.nativeLibraryDir,provider.id)
        mutex.withLock {
            val existing=folder.findFile(name)
            if(existing!=null) {
                require(existing.length()>=64 && context.contentResolver.openInputStream(existing.uri)?.use {validElf(readElfHeader(it),abi)}==true) {"The installed $name core is incomplete or uses the wrong architecture. Remove it through RetroArch and retry."}
                return@withLock true
            }
            require(options["retroarch_auto_cores"]!="false") {"$name is not installed. Enable automatic core downloads in RetroArch setup, or install it in RetroArch's Core Downloader."}
            worker=currentCoroutineContext()[Job]
            state.value=CorePreparation(true,"Downloading ${name.removeSuffix("_libretro_android.so")} for RetroArch…")
            val staged=File(context.cacheDir,"core-${UUID.randomUUID()}.so")
            var temporary: DocumentFile?=null
            try {
                download(name,abi,staged)
                currentCoroutineContext().ensureActive()
                state.value=CorePreparation(true,"Installing the RetroArch core…")
                val temporaryName="retros-${UUID.randomUUID()}.tmp"
                temporary=folder.createFile("application/octet-stream",temporaryName) ?: error("Core folder is not writable")
                require(DocumentsContract.getDocumentId(temporary!!.uri)==DocumentsContract.getTreeDocumentId(uri)+"/"+temporaryName) {"Unexpected core staging location."}
                context.contentResolver.openOutputStream(temporary!!.uri,"wt")?.use { out -> staged.inputStream().use { input ->
                    val buffer=ByteArray(64*1024)
                    while(true) {currentCoroutineContext().ensureActive();val n=input.read(buffer);if(n<0)break;out.write(buffer,0,n)}
                } } ?: error("Core file could not be created")
                val expectedHash=staged.inputStream().use(::digest)
                require(context.contentResolver.openInputStream(temporary!!.uri)?.use(::digest)==expectedHash) {"The staged core did not pass its read-back check. Retry the download."}
                currentCoroutineContext().ensureActive()
                // Another installer may have completed while the download was running.
                if(folder.findFile(name)==null) {
                    runCatching {temporary!!.renameTo(name)}
                    val committed=folder.findFile(name)
                    require(committed!=null && DocumentsContract.getDocumentId(committed.uri)==DocumentsContract.getTreeDocumentId(uri)+"/"+name && committed.length()==staged.length() && context.contentResolver.openInputStream(committed.uri)?.use(::digest)==expectedHash) {"The installed core did not pass its read-back check. Retry or use RetroArch's Core Downloader."}
                    temporary=null
                }
                val installed=folder.findFile(name)
                require(installed!=null && context.contentResolver.openInputStream(installed.uri)?.use {validElf(readElfHeader(it),abi)}==true) {"The downloaded core could not be verified."}
                true
            } finally {
                withContext(NonCancellable) {runCatching {temporary?.takeIf {DocumentsContract.getDocumentId(it.uri).let {id -> id.startsWith(DocumentsContract.getTreeDocumentId(uri)+"/retros-") && id.endsWith(".tmp")}}?.delete()};staged.delete();state.value=CorePreparation();worker=null}
            }
        }
    }
    private suspend fun download(name: String,abi: String,target: File) = coroutineScope {
        val url="https://buildbot.libretro.com/nightly/android/latest/$abi/$name.zip"
        val call=http.newCall(Request.Builder().url(url).header("User-Agent","AndroidRetrOS/0.1").build())
        // Cancelling the launch also cancels a blocked socket read.
        val cancellation=launch(start=CoroutineStart.UNDISPATCHED) {try {awaitCancellation()} finally {call.cancel()} }
        try {call.execute().use {response ->
            require(response.isSuccessful) {"The official core server returned HTTP ${response.code}. Try again later or install this core in RetroArch."}
            val body=response.body ?: error("No core archive")
            require(body.contentLength()<=MAX_ARCHIVE) {"The core archive is too large."}
            // Bound both compressed input and expanded output, even without Content-Length.
            val bounded=object: java.io.FilterInputStream(body.byteStream()) {
                var count=0L
                override fun read(): Int {val n=super.read();if(n>=0){count++;require(count<=MAX_ARCHIVE)};return n}
                override fun read(b: ByteArray,off: Int,len: Int): Int {val n=super.read(b,off,len);if(n>0){count+=n;require(count<=MAX_ARCHIVE)};return n}
            }
            extract(bounded,name,abi,target) {ensureActive()}
        }} finally {cancellation.cancelAndJoin()}
    }
    companion object {
        const val MAX_ARCHIVE=64L*1024*1024
        const val MAX_CORE=128L*1024*1024
        fun corePath(game: Game,options: Map<String,String>,dataDir: String): String {
            val expected="$dataDir/cores/${coreName(game,options)}"
            val configured=options["core_${game.systemId}"].orEmpty()
            require(!configured.startsWith('/') || configured==expected) {"Use a core name, or its exact path inside this RetroArch installation's cores folder."}
            return expected
        }
        fun coreName(game: Game,options: Map<String,String>): String {
            val value=options["core_${game.systemId}"].orEmpty().ifBlank {Systems.byId(game.systemId).core.orEmpty()}
            val name=if(value.startsWith('/')) value.substringAfterLast('/') else "${value}_libretro_android.so"
            require(Regex("[A-Za-z0-9_]+_libretro_android\\.so").matches(name)) {"Choose a supported RetroArch core name."}
            return name
        }
        fun validFolder(uri: Uri,pkg: String,dataDir: String): Boolean {
            if(uri.scheme!="content" || uri.authority!="$pkg.documents" || !DocumentsContract.isTreeUri(uri))return false
            val id=runCatching {DocumentsContract.getTreeDocumentId(uri).trimEnd('/')}.getOrNull() ?: return false
            return id=="$dataDir/cores"
        }
        fun emulatorAbi(nativeDir: String,providerId: String): String = when(nativeDir.substringAfterLast('/')) {
            "arm64" -> "arm64-v8a";"arm" -> "armeabi-v7a";"x86_64" -> "x86_64";"x86" -> "x86"
            else -> when(providerId) {"retroarch64" -> "arm64-v8a";"retroarch32" -> "armeabi-v7a";else -> throw IllegalArgumentException("RetroArch's CPU architecture could not be detected. Install the core using its Core Downloader.")}
        }
        fun validElf(bytes: ByteArray,abi: String): Boolean {
            if(bytes.size<20 || !bytes.copyOfRange(0,4).contentEquals(byteArrayOf(0x7f,69,76,70)) || bytes[5].toInt()!=1 || bytes[6].toInt()!=1 || bytes[16].toInt()!=3 || bytes[17].toInt()!=0)return false
            val machine=(bytes[18].toInt() and 255) or ((bytes[19].toInt() and 255) shl 8)
            return when(abi) {"arm64-v8a" -> bytes[4].toInt()==2 && machine==183;"armeabi-v7a" -> bytes[4].toInt()==1 && machine==40;"x86_64" -> bytes[4].toInt()==2 && machine==62;"x86" -> bytes[4].toInt()==1 && machine==3;else -> false}
        }
        fun readElfHeader(input: java.io.InputStream): ByteArray {
            val bytes=ByteArray(20);var read=0
            while(read<bytes.size) {val n=input.read(bytes,read,bytes.size-read);if(n<0)break;read+=n}
            return bytes.copyOf(read)
        }
        fun digest(input: java.io.InputStream): String {
            val digest=java.security.MessageDigest.getInstance("SHA-256");val buffer=ByteArray(64*1024);var count=0L
            while(true) {val n=input.read(buffer);if(n<0)break;count+=n;require(count<=MAX_CORE);digest.update(buffer,0,n)}
            return digest.digest().joinToString("") {"%02x".format(it)}
        }
        fun extract(input: java.io.InputStream,name: String,abi: String,target: File,checkCancelled: ()->Unit={}) {
            try {ZipInputStream(input).use {zip ->
                val entry=zip.nextEntry ?: throw IllegalArgumentException("The core archive is empty.")
                require(!entry.isDirectory && entry.name==name && entry.size<=MAX_CORE) {"The official archive did not contain the expected core."}
                target.outputStream().use {out -> val buffer=ByteArray(64*1024);var count=0L
                    while(true) {checkCancelled();val n=zip.read(buffer);if(n<0)break;count+=n;require(count<=MAX_CORE) {"The core exceeds the supported size."};out.write(buffer,0,n)}
                }
                require(zip.nextEntry==null) {"Unexpected extra files in the core archive."}
                require(target.length()>=64 && target.inputStream().use {validElf(readElfHeader(it),abi)}) {"The downloaded core does not match RetroArch's CPU architecture."}
            }} catch(e: Exception) {target.delete();throw e}
        }
    }
}
