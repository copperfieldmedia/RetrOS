package org.retros.console.transfer

import android.content.Context
import android.net.Uri
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import org.json.JSONObject
import org.retros.console.data.CredentialVault
import org.retros.console.model.Systems
import java.io.*
import java.math.BigInteger
import java.net.*
import java.security.*
import java.util.*
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Semaphore
import javax.net.ssl.*
import javax.security.auth.x500.X500Principal

data class TransferState(val running: Boolean=false,val code: String="",val fingerprint: String="",val address: String="",val message: String="Choose a folder on internal storage to receive games.",val received: Long=0,val total: Long=0,val completed: Int=0)

class TransferServer(private val context: Context,private val vault: CredentialVault,private val settings: org.retros.console.data.SettingsRepository,private val management: ConsoleManagement?=null) {
    val state=MutableStateFlow(TransferState())
    private var scope: CoroutineScope?=null
    @Volatile private var generation=0L
    private var server: SSLServerSocket?=null
    private var discovery: DatagramSocket?=null
    private val sockets=ConcurrentHashMap.newKeySet<Socket>()
    private val upload=Mutex()
    private val inventoryLock=Mutex()
    @Volatile private var inventory: PhoneSnapshot?=null
    private val inventoryEpoch=java.util.concurrent.atomic.AtomicLong()
    @Volatile private var librarySession=UUID.randomUUID().toString()
    private val connections=Semaphore(4)
    private val pairing=Any()
    private val identityLock=Any()
    private var failedPairs=0
    private var pairExpires=0L
    private var currentCode=""
    private var destination: Uri?=null
    private var onComplete: (() -> Unit)?=null
    private val random=SecureRandom()
    private val pending=context.getSharedPreferences("transfer_partials",Context.MODE_PRIVATE)
    private fun rememberPartial(uri: Uri,add: Boolean) {synchronized(pending) {val values=pending.getStringSet("uris",emptySet()).orEmpty().toMutableSet();if(add) values.add(uri.toString()) else values.remove(uri.toString());pending.edit().putStringSet("uris",values).commit()}}
    private fun cleanPartials() {pending.getStringSet("uris",emptySet()).orEmpty().toList().forEach {value->runCatching {
        val uri=Uri.parse(value)
        // DocumentFile.exists() hides provider and permission errors. Only a
        // successful query or deletion is evidence that recovery is complete.
        context.contentResolver.query(uri,arrayOf(android.provider.DocumentsContract.Document.COLUMN_DISPLAY_NAME),null,null,null)?.use {cursor ->
            if(!cursor.moveToFirst()) rememberPartial(uri,false)
            else if(cursor.getString(0).startsWith(".retros-part-") && android.provider.DocumentsContract.deleteDocument(context.contentResolver,uri)) rememberPartial(uri,false)
        }
    }}}
    private fun validateDestination(folder: Uri) {
        require(folder.authority=="com.android.externalstorage.documents" && android.provider.DocumentsContract.getTreeDocumentId(folder).substringBefore(':') in setOf("primary","home"))
        require(context.contentResolver.persistedUriPermissions.any {it.uri==org.retros.console.library.RomFolders.grant(folder) && it.isReadPermission && it.isWritePermission})
        val document=org.retros.console.library.RomFolders.open(context,folder).uri
        val columns=arrayOf(android.provider.DocumentsContract.Document.COLUMN_MIME_TYPE,android.provider.DocumentsContract.Document.COLUMN_FLAGS)
        val writable=context.contentResolver.query(document,columns,null,null,null)?.use {it.moveToFirst() && it.getString(0)==android.provider.DocumentsContract.Document.MIME_TYPE_DIR && (it.getInt(1) and android.provider.DocumentsContract.Document.FLAG_DIR_SUPPORTS_CREATE)!=0} ?: false
        require(writable)
    }
    fun pairingCode()=synchronized(pairing) {failedPairs=0;pairExpires=System.currentTimeMillis()+300_000;currentCode=random.nextInt(1_000_000).toString().padStart(6,'0');state.update {it.copy(code=currentCode)}}
    fun forget() {synchronized(pairing) {vault.clear("transfer");inventory=null;inventoryEpoch.incrementAndGet();sockets.forEach {runCatching {it.close()}};if(state.value.running) pairingCode() else currentCode=""}}
    @Synchronized fun start(folder: Uri,complete: ()->Unit) {
        if(scope!=null) return
        inventory=null;inventoryEpoch.incrementAndGet()
        librarySession=UUID.randomUUID().toString()
        val ticket=++generation
        destination=folder;onComplete=complete
        val owner=CoroutineScope(SupervisorJob()+Dispatchers.IO);scope=owner
        owner.launch {
            var stage="storage permission"
            try {
                validateDestination(folder)
                cleanPartials()
                stage="secure identity"
                val (tls,fingerprint)=tls()
                currentCoroutineContext().ensureActive()
                stage="network listener"
                val socket=(tls.serverSocketFactory.createServerSocket(TransferProtocol.TLS_PORT,8) as SSLServerSocket).apply {enabledProtocols=supportedProtocols.filter {it in setOf("TLSv1.2","TLSv1.3")}.toTypedArray()}
                synchronized(this@TransferServer) {if(generation!=ticket) {socket.close();throw CancellationException()};server=socket}
                currentCoroutineContext().ensureActive()
                val addresses=NetworkInterface.getNetworkInterfaces().toList().flatMap {it.inetAddresses.toList()}.filterIsInstance<Inet4Address>().filter {!it.isLoopbackAddress}.joinToString {it.hostAddress.orEmpty()}
                synchronized(this@TransferServer) {
                    if(generation!=ticket) throw CancellationException()
                    state.update {it.copy(running=true,fingerprint=fingerprint,address=addresses,message="Ready for Windows companion. Keep both devices on the same private network.")}
                    pairingCode()
                }
                launch {discover(fingerprint,ticket)}
                while(isActive) {
                    val client=socket.accept() as SSLSocket
                    if(!connections.tryAcquire()) {client.close();continue}
                    sockets.add(client)
                    launch {try {client.soTimeout=30_000;handle(client)} catch(_: Exception) {} finally {sockets.remove(client);runCatching {client.close()};connections.release()} }
                }
            } catch(_: CancellationException) {throw CancellationException()}
            catch(e: Exception) {
                if(org.retros.console.BuildConfig.DEBUG) android.util.Log.w("RetrOSTransfer","Startup failed at $stage: ${e.javaClass.simpleName}",if(stage=="secure identity")e else null)
                synchronized(this@TransferServer) {if(generation==ticket) {stop();state.update {it.copy(message=when(stage){"storage permission"->"Receiving folder access has expired or is not writable. Choose the folder again.";"secure identity"->"Could not prepare this device's secure transfer identity. Restart the app and try again.";else->"Receiver could not open its network port. Stop another receiver and check your network."})}}}
            }
        }
    }
    @Synchronized fun stop() {
        inventory=null;inventoryEpoch.incrementAndGet()
        generation++
        scope?.cancel();scope=null
        runCatching {server?.close()};server=null
        runCatching {discovery?.close()};discovery=null
        sockets.forEach {runCatching {it.close()}}
        synchronized(pairing) {currentCode="";pairExpires=0}
        state.update {it.copy(running=false,code="",message="Receiver stopped. Paired computers can reconnect next time you enable it.")}
    }
    private fun tls(): Pair<SSLContext,String> = synchronized(identityLock) {
        val alias="retros_transfer_tls_v3"
        val store=KeyStore.getInstance("AndroidKeyStore").apply {load(null)}
        if(!store.containsAlias(alias)) {
            // Clear before persisting the replacement identity, including when
            // a process is interrupted during hardware-backed key generation.
            vault.clear("transfer")
            KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_RSA,"AndroidKeyStore").apply {
                initialize(KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_DECRYPT).setKeySize(2048)
                    // Conscrypt hashes TLS messages itself before using the key.
                    .setDigests(KeyProperties.DIGEST_NONE,KeyProperties.DIGEST_SHA256,KeyProperties.DIGEST_SHA384,KeyProperties.DIGEST_SHA512)
                    .setSignaturePaddings(KeyProperties.SIGNATURE_PADDING_RSA_PKCS1,KeyProperties.SIGNATURE_PADDING_RSA_PSS)
                    // Conscrypt applies RSA-PSS padding itself, then delegates
                    // the raw RSA private-key operation to Android Keystore.
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_RSA_PKCS1,KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setCertificateSubject(X500Principal("CN=Android RetrOS"))
                    .setCertificateSerialNumber(BigInteger(120,random))
                    .setCertificateNotBefore(Date(System.currentTimeMillis()-86400000))
                    .setCertificateNotAfter(Date(System.currentTimeMillis()+10L*365*86400000)).build())
            }.generateKeyPair()
        }
        // Select this certificate explicitly; unrelated/obsolete key aliases in
        // AndroidKeyStore must never determine the identity offered over TLS.
        val manager=object: X509ExtendedKeyManager() {
            override fun getPrivateKey(name: String?)=if(name==alias)store.getKey(alias,null) as PrivateKey else null
            override fun getCertificateChain(name: String?)=if(name==alias)arrayOf(store.getCertificate(alias) as java.security.cert.X509Certificate) else null
            override fun getServerAliases(type: String?,issuers: Array<out java.security.Principal>?)=if(type=="RSA")arrayOf(alias) else null
            override fun chooseServerAlias(type: String?,issuers: Array<out java.security.Principal>?,socket: Socket?)=getServerAliases(type,issuers)?.firstOrNull()
            override fun chooseEngineServerAlias(type: String?,issuers: Array<out java.security.Principal>?,engine: SSLEngine?)=getServerAliases(type,issuers)?.firstOrNull()
            override fun getClientAliases(type: String?,issuers: Array<out java.security.Principal>?): Array<String>?=null
            override fun chooseClientAlias(types: Array<out String>?,issuers: Array<out java.security.Principal>?,socket: Socket?): String?=null
        }
        SSLContext.getInstance("TLS").apply {init(arrayOf(manager),null,random)} to TransferProtocol.digest(store.getCertificate(alias).encoded)
    }
    private suspend fun discover(fingerprint: String,ticket: Long) {
        try {
            val udp=DatagramSocket(null).apply {reuseAddress=true;bind(InetSocketAddress(TransferProtocol.DISCOVERY_PORT));soTimeout=2000}
            synchronized(this@TransferServer) {if(generation!=ticket){udp.close();throw CancellationException()};discovery=udp}
            val buffer=ByteArray(256)
            while(currentCoroutineContext().isActive) {
                val packet=DatagramPacket(buffer,buffer.size)
                try {udp.receive(packet)} catch(_: SocketTimeoutException) {continue}
                val query=String(packet.data,0,packet.length,Charsets.US_ASCII)
                if(!Regex("RETROS_DISCOVER_1 [a-f0-9]{16}").matches(query)) continue
                val response=JSONObject().put("protocol",1).put("nonce",query.substringAfter(' ')).put("name","${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}".take(80)).put("port",TransferProtocol.TLS_PORT).put("fingerprint",fingerprint).toString().toByteArray()
                udp.send(DatagramPacket(response,response.size,packet.address,packet.port))
            }
        } catch(_: Exception) {if(generation==ticket && state.value.running) state.update {it.copy(message="Receiver ready. Automatic discovery is unavailable; enter the displayed IP address in Windows.")}}
    }
    private fun reply(socket: Socket,status: Int,message: String,extra: JSONObject=JSONObject()) {
        val bytes=extra.put("message",message).toString().toByteArray(Charsets.UTF_8)
        socket.getOutputStream().apply {write("HTTP/1.1 $status Response\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray());write(bytes);flush()}
    }
    private suspend fun handle(socket: SSLSocket) {
        try {socket.startHandshake()} catch(e: SSLException) {
            if(org.retros.console.BuildConfig.DEBUG) android.util.Log.w("RetrOSTransfer","TLS handshake failed before authentication",e)
            throw e
        }
        val input=BufferedInputStream(socket.inputStream)
        val request=try {TransferProtocol.request(input)} catch(error: Exception) {
            if(org.retros.console.BuildConfig.DEBUG) android.util.Log.w("RetrOSTransfer","Request rejected: ${error.javaClass.simpleName}; parser line ${error.stackTrace.firstOrNull {it.className==TransferProtocol::class.java.name}?.lineNumber}")
            reply(socket,400,"Invalid request.");return
        }
        if(request.method=="POST" && request.path=="/v1/pair") {
            if(request.length !in 1..1024) {reply(socket,400,"Invalid pairing request.");return}
            val bytes=ByteArray(request.length.toInt());DataInputStream(input).readFully(bytes)
            val supplied=runCatching {JSONObject(bytes.toString(Charsets.UTF_8)).optString("code")}.getOrDefault("")
            synchronized(pairing) {
                if(currentCode.isBlank() || failedPairs>=5 || System.currentTimeMillis()>pairExpires || !TransferProtocol.same(supplied,currentCode)) {failedPairs++;reply(socket,403,"Pairing code expired or incorrect. Generate a new code on Android.");return}
                val token=ByteArray(32).also(random::nextBytes).joinToString("") {"%02x".format(it)}
                vault.write("transfer.token",token);currentCode="";state.update {it.copy(code="",message="Windows companion paired. Ready to receive games.")}
                reply(socket,200,"Paired",JSONObject().put("token",token));return
            }
        }
        val token=vault.read("transfer.token")
        if(token.isBlank() || !TransferProtocol.same(request.headers["authorization"].orEmpty(),"Bearer $token")) {reply(socket,401,"Pair this computer first.");return}
        when {
            request.method=="POST" && request.path.startsWith("/v1/console/") && management!=null -> {
                if(request.length !in 2..65536){reply(socket,400,"Invalid console request.");return}
                val bytes=ByteArray(request.length.toInt());DataInputStream(input).readFully(bytes)
                try {
                    val result=management.handle(request.path.removePrefix("/v1/console/"),JSONObject(bytes.toString(Charsets.UTF_8)))
                    if(request.path.endsWith("delete/commit")){inventory=null;inventoryEpoch.incrementAndGet()}
                    reply(socket,200,result.optString("message","Complete"),result)
                }catch(e: CancellationException){throw e}
                catch(e: Exception){reply(socket,400,if(e is org.retros.console.online.ServiceException || e is IllegalArgumentException)e.message ?: "Invalid operation." else "Could not complete the operation. Check source access and connection.")}
                finally {bytes.fill(0)}
            }
            request.path in setOf("/v1/backup/scrapes","/v1/backup/states") && management!=null && request.method in setOf("GET","PUT") -> {
                val type=request.path.substringAfterLast('/')
                val tmp=File.createTempFile("companion-backup-",".zip",context.cacheDir)
                var sending=false
                try {
                    if(request.method=="GET"){
                        tmp.outputStream().use {management.backup(type,it)}
                        val output=socket.getOutputStream()
                        sending=true
                        output.write("HTTP/1.1 200 OK\r\nContent-Type: application/zip\r\nContent-Length: ${tmp.length()}\r\nConnection: close\r\n\r\n".toByteArray())
                        tmp.inputStream().use { it.copyTo(output) };output.flush()
                    }else {
                        require(request.length in 1..minOf(32L*1024*1024*1024,context.cacheDir.usableSpace))
                        var remaining=request.length;val buf=ByteArray(65536)
                        tmp.outputStream().use {out->while(remaining>0){val n=input.read(buf,0,minOf(remaining,buf.size.toLong()).toInt());require(n>0);out.write(buf,0,n);remaining-=n}}
                        val message=tmp.inputStream().use {management.restore(type,it)}
                        reply(socket,200,message)
                    }
                }catch(e:CancellationException){throw e}catch(_:Exception){if(!sending)reply(socket,400,"Backup failed. Check free space, archive type and ROM access.")}finally{tmp.delete()}
            }
            request.method=="GET" && request.path=="/v1/status" -> reply(socket,200,"Connected",statusPayload())
            request.method=="POST" && request.path=="/v1/library" && request.length==0L -> listLibrary(socket,request)
            request.method=="POST" && request.path=="/v1/scan" && request.length==0L -> {onComplete?.invoke();reply(socket,200,"Library scan requested.")}
            request.method=="POST" && request.path=="/v1/check" && request.length==0L -> checkFile(socket,request)
            request.method=="PUT" && request.path=="/v1/file" -> receive(socket,input,request)
            else -> reply(socket,404,"Unknown operation.")
        }
    }
    private suspend fun statusPayload(): JSONObject {
        val status=JSONObject().put("protocol",1).put("completed",state.value.completed).put("inventory",1).put("management",if(management!=null)1 else 0).put("librarySession","$librarySession:${inventoryEpoch.get()}")
        // Appearance is optional: slow/unavailable preferences must not break transfers.
        try {withTimeoutOrNull(1500) {settings.settings.first().theme}?.let {status.put("theme",companionPalette(it))}}
        catch(error: CancellationException) {throw error}
        catch(_: IOException) { }
        return status
    }
    private suspend fun listLibrary(socket: Socket,request: TransferProtocol.Request) {
        if(!inventoryLock.tryLock()) {reply(socket,409,"Library refresh already running. Try again.");return}
        try {
            val ticket=generation;val epoch=inventoryEpoch.get()
            val offset=request.headers["x-retros-offset"]?.let {requireNotNull(it.toIntOrNull())} ?: 0
            val supplied=request.headers["x-retros-snapshot"].orEmpty()
            val snapshot=if(supplied.isEmpty()) {
                require(offset==0)
                check(upload.tryLock()) {"A transfer is active"}
                try {PhoneInventory(context).read(destination!!).also {check(ticket==generation && epoch==inventoryEpoch.get());inventory=it}}
                finally {upload.unlock()}
            } else inventory?.takeIf {it.id==supplied && System.currentTimeMillis()-it.created in 0 until 300_000}
                ?: run {reply(socket,409,"Library snapshot expired. Refresh the phone list.");return}
            require(offset in 0..snapshot.files.size && offset%128==0)
            check(ticket==generation && epoch==inventoryEpoch.get())
            val batch=snapshot.files.subList(offset,minOf(offset+128,snapshot.files.size))
            val array=org.json.JSONArray()
            batch.forEach {array.put(JSONObject().put("path",it.path).put("size",it.size))}
            reply(socket,200,"Phone library",JSONObject().put("snapshot",snapshot.id).put("session","$librarySession:$epoch").put("created",snapshot.created)
                .put("total",snapshot.files.size).put("offset",offset).put("next",if(offset+batch.size<snapshot.files.size)offset+batch.size else -1).put("files",array))
        } catch(_: CancellationException) {throw CancellationException()}
        catch(_: Exception) {reply(socket,400,"Phone files could not be listed completely. Check folder access and refresh.")}
        finally {inventoryLock.unlock()}
    }
    private suspend fun checkFile(socket: Socket,request: TransferProtocol.Request) {
        val parts=TransferProtocol.path(request.headers["x-retros-path"].orEmpty())
        val expected=request.headers["x-retros-sha256"].orEmpty();require(Regex("[a-f0-9]{64}").matches(expected))
        var file: DocumentFile?=org.retros.console.library.RomFolders.open(context,destination!!)
        for((index,part) in parts.withIndex()) file=file?.let {org.retros.console.library.RomFolders.child(context,it,part,index==0 && parts.size>1 && TransferProtocol.useSystemAlias(part))}
        var matches=false
        if(file!=null && file.isFile) {
            val digest=MessageDigest.getInstance("SHA-256")
            context.contentResolver.openInputStream(file.uri)?.use {input->val buffer=ByteArray(256*1024);while(true) {currentCoroutineContext().ensureActive();val n=input.read(buffer);if(n<0)break;digest.update(buffer,0,n)};matches=TransferProtocol.same(expected,digest.digest().joinToString("") {"%02x".format(it)})}
        }
        reply(socket,200,"Destination checked",JSONObject().put("exists",file!=null).put("matches",matches))
    }
    private suspend fun receive(socket: Socket,input: InputStream,request: TransferProtocol.Request) {
        if(!upload.tryLock()) {reply(socket,409,"Another transfer is active. Retry when it finishes.");return}
        var storageLocked=false
        var partial: DocumentFile?=null
        try {
            try {withTimeout(30_000){org.retros.console.library.LibraryStorage.lock.lock();storageLocked=true}}
            catch(e: TimeoutCancellationException){reply(socket,409,"Library operation in progress. Retry shortly.");return}
            val parts=TransferProtocol.path(request.headers["x-retros-path"].orEmpty())
            val hash=request.headers["x-retros-sha256"].orEmpty();require(Regex("[a-f0-9]{64}").matches(hash))
            require(TransferProtocol.allowed(parts)) {"Unsupported game file type"}
            var directory=org.retros.console.library.RomFolders.open(context,destination!!)
            for((index,part) in parts.dropLast(1).withIndex()) {
                val existing=org.retros.console.library.RomFolders.child(context,directory,part,index==0 && TransferProtocol.useSystemAlias(part))
                directory=existing?.also {require(it.isDirectory)} ?: directory.createDirectory(part) ?: error("Cannot create folder")
                require(existing!=null || directory.name==part) {"Folder name changed by storage provider"}
            }
            if(org.retros.console.library.RomFolders.child(context,directory,parts.last())!=null) {reply(socket,409,"A file already exists at this destination. It was not overwritten.");return}
            partial=directory.createFile("application/octet-stream",".retros-part-${UUID.randomUUID()}") ?: error("Cannot create file")
            rememberPartial(partial.uri,true)
            state.update {it.copy(message="Receiving ${parts.last()}",received=0,total=request.length)}
            val digest=MessageDigest.getInstance("SHA-256");var remaining=request.length;var lastUpdate=0L
            context.contentResolver.openOutputStream(partial.uri,"wt")?.use { output ->
                val buffer=ByteArray(256*1024)
                while(remaining>0) {
                    currentCoroutineContext().ensureActive()
                    val read=input.read(buffer,0,minOf(remaining,buffer.size.toLong()).toInt());if(read<0) throw EOFException()
                    output.write(buffer,0,read);digest.update(buffer,0,read);remaining-=read
                    if(System.currentTimeMillis()-lastUpdate>200) {state.update {it.copy(received=request.length-remaining)};lastUpdate=System.currentTimeMillis()}
                }
                output.flush()
            } ?: error("Destination is not writable")
            val actual=digest.digest().joinToString("") {"%02x".format(it)}
            if(!TransferProtocol.same(hash,actual)) {reply(socket,422,"Checksum mismatch. Incomplete file discarded.");return}
            currentCoroutineContext().ensureActive()
            if(org.retros.console.library.RomFolders.child(context,directory,parts.last())!=null) {reply(socket,409,"Destination appeared during transfer. Existing file preserved.");return}
            val partialUri=partial.uri
            val partialName=partial.name ?: error("Partial file unavailable")
            if(partial.renameTo(parts.last())) {
                require(partial.name==parts.last()) {"Filename changed by storage provider"}
                rememberPartial(partialUri,false)
            } else {
                // Some AOSP provider versions rename successfully, then throw
                // while resolving the old document for media notification.
                // Accept only a freshly located exact-name, exact-content file.
                val finalFile=directory.findFile(parts.last()) ?: error("Provider cannot finalise file")
                require(finalFile.isFile && finalFile.length()==request.length)
                val verify=MessageDigest.getInstance("SHA-256")
                context.contentResolver.openInputStream(finalFile.uri)?.use {stream ->
                    val buffer=ByteArray(256*1024)
                    while(true) {currentCoroutineContext().ensureActive();val n=stream.read(buffer);if(n<0)break;verify.update(buffer,0,n)}
                } ?: error("Cannot verify final file")
                require(TransferProtocol.same(hash,verify.digest().joinToString("") {"%02x".format(it)}))
                val children=android.provider.DocumentsContract.buildChildDocumentsUriUsingTree(directory.uri,android.provider.DocumentsContract.getDocumentId(directory.uri))
                val names=context.contentResolver.query(children,arrayOf(android.provider.DocumentsContract.Document.COLUMN_DISPLAY_NAME),null,null,null)?.use {cursor ->buildSet<String> {while(cursor.moveToNext())add(cursor.getString(0))}} ?: error("Cannot verify final directory")
                if(partialName !in names || partial.delete())rememberPartial(partialUri,false)
            }
            partial=null
            inventory=null;inventoryEpoch.incrementAndGet()
            state.update {it.copy(message="Received and verified ${parts.last()}",received=request.length,completed=it.completed+1)}
            onComplete?.invoke()
            reply(socket,201,"Received and verified",JSONObject().put("sha256",actual))
        } catch(_: CancellationException) {throw CancellationException()} catch(e: Exception) {
            if(org.retros.console.BuildConfig.DEBUG) android.util.Log.w("RetrOSTransfer","Transfer failure: ${e.javaClass.simpleName}; app line ${e.stackTrace.firstOrNull {it.className.startsWith("org.retros.console.transfer.")}?.lineNumber}")
            runCatching {reply(socket,400,"Transfer failed. Check file type, folder permission, free space and connection.")};state.update {it.copy(message="Transfer interrupted. Retry from Windows; unfinished files stay outside the library.")}
        }
        finally {runCatching {partial?.let {if(it.delete())rememberPartial(it.uri,false)}};if(storageLocked)org.retros.console.library.LibraryStorage.lock.unlock();upload.unlock()}
    }
}
