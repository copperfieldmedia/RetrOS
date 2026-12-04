package org.retros.console.emulation.runtime

import android.content.Context
import java.io.File
import java.io.RandomAccessFile
import java.net.URL
import java.security.MessageDigest

/** Install defaults off the UI thread. Both Android processes can enter on a cold launch. */
internal object NativeSupplies {
    const val SPC_SHA = "69ef17c3f4ff6f44ca3d86a344360e785fb1eb0ff0f51305e46c70d594a7fb65"
    const val PATCH_SHA = "b8ab00d2d68376cc15b792d5776a150c678a2c0ea8fd896ed20492aecc6643db"
    private const val PATCH_URL = "https://raw.githubusercontent.com/ARMSX2/ARMSX2/b97f4f1e499da20c6a4e979a9340c26929ea7685/platforms/android/app/src/main/assets/resources/patches.zip"
    private var preparedFor: String?=null
    fun patchFile(context: Context)=File(context.filesDir,"native-system/armsx2/pcsx2/resources/patches.zip")

    @Synchronized fun prepare(context: Context) {
        val root=context.filesDir
        if(preparedFor==root.absolutePath)return
        val firmware=File(root,"native-firmware").apply { check(isDirectory || mkdirs()) }
        RandomAccessFile(File(root,"native-provision.lock"),"rw").use { lock ->
            lock.channel.lock().use {
                val ipl=File(firmware,"ipl.rom")
                if(!ipl.exists()) {
                    val hex=context.assets.open("native-supplies/spc700.hex").bufferedReader().use {it.readText().trim()}
                    require(hex.length==128)
                    val bytes=hex.chunked(2).map {it.toInt(16).toByte()}.toByteArray()
                    check(digest(bytes)==SPC_SHA)
                    SessionStorage.atomic(ipl,bytes)
                }
            }
        }
        preparedFor=root.absolutePath
    }

    fun dreamcast(firmware: File): File {
        val boot=File(firmware,"dc_boot.bin")
        if(boot.isFile) {
            val dc=File(firmware,"dc").apply {check(isDirectory || mkdirs())}
            val alias=File(dc,boot.name)
            if(!alias.exists() && !java.nio.file.Files.isSymbolicLink(alias.toPath()))android.system.Os.symlink(boot.absolutePath,alias.absolutePath)
        }
        return firmware
    }

    /** Legacy libctru games look here before starting audio. Preserve an existing SD installation. */
    @Synchronized fun azahar(context: Context, userDir: File) {
        val folder = File(userDir, "sdmc/3ds")
        val target = File(folder, "dspfirm.cdc")
        if (target.isFile) return
        check(folder.isDirectory || folder.mkdirs()) { "The emulated 3DS SD card is unavailable." }
        RandomAccessFile(File(userDir, ".retros-audio.lock"), "rw").use { file ->
            file.channel.lock().use {
                if (target.isFile) return
                val bytes = context.assets.open("native-supplies/opendsp.cdc").use { it.readBytes() }
                check(digest(bytes) == "9b4c323f33a9eb2207cfd5b0efa9df94ae9b30d708a3919aebb4beeedc705ff1")
                SessionStorage.atomic(target, bytes)
            }
        }
    }

    fun recommendedPatches(context: Context): Int {
        val target=patchFile(context)
        if(target.isFile)return Ps2PatchArchive.count(target)
        val connection=URL(PATCH_URL).openConnection() as javax.net.ssl.HttpsURLConnection
        connection.connectTimeout=8000;connection.readTimeout=15000
        try {
            require(connection.responseCode==200) {"The recommended PS2 patch collection is unavailable."}
            val hash=MessageDigest.getInstance("SHA-256")
            return connection.inputStream.use {stream ->
                java.security.DigestInputStream(stream,hash).use { hashed ->
                    Ps2PatchArchive.install(target,hashed,onlyIfMissing=true,verifySource={
                        require(hash.digest().joinToString("") {"%02x".format(it)}==PATCH_SHA) {"The upstream patch archive did not match its expected checksum."}
                    })
                }
            }
        } finally {connection.disconnect()}
    }
}
