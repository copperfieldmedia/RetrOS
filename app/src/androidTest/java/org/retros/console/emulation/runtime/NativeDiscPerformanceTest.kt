package org.retros.console.emulation.runtime

import android.graphics.ImageFormat
import android.graphics.PixelFormat
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.provider.DocumentsContract
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import android.content.Intent
import android.content.ContextWrapper
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.retros.console.model.Game
import java.io.File
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** Opt-in physical test for a user-supplied disc or cartridge. Game saves are isolated. */
@RunWith(AndroidJUnit4::class)
class NativeDiscPerformanceTest {
    @Test fun measureDisc() {
        val args = InstrumentationRegistry.getArguments()
        val document = args.getString("discDocument").orEmpty()
        val id = args.getString("discCore").orEmpty()
        val cartridgeCores = setOf("sameboy", "mgba", "mesen", "bsnes", "blastem", "stella2023", "prosystem", "beetle-ngp", "gearsystem")
        val otherDiscCores = setOf("ppsspp", "flycast", "melonds-ds", "swanstation", "geolith", "eden", "armsx2", "azahar", "cemu")
        assumeTrue(document.isNotBlank() && (id in cartridgeCores || id in otherDiscCores ||
            id in setOf("play", "dolphin", "mupen64plus-next", "cps2", "mame")))
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val grant = context.contentResolver.persistedUriPermissions.first {
            it.isReadPermission && it.uri.authority == "com.android.externalstorage.documents" &&
                document.startsWith(DocumentsContract.getTreeDocumentId(it.uri).trimEnd('/') + "/")
        }
        val uri = DocumentsContract.buildDocumentUriUsingTree(grant.uri, document)
        val core = NativeRuntime.manifest(context).cores.first { it.id == id }
        val game = Game("device-performance", document.substringAfterLast('/'), core.systems.first(), uri.toString())
        context.startActivity(Intent(context,org.retros.console.MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        // The animated frontend may never report an idle UI queue.
        val foreground = CountDownLatch(1)
        Handler(Looper.getMainLooper()).post { foreground.countDown() }
        assertTrue("Foreground UI did not respond", foreground.await(10, TimeUnit.SECONDS))
        // Instrumentation owns this namespace. Reclaim interrupted test copies on the next run.
        context.cacheDir.listFiles()?.filter { it.name.matches(Regex("disc-performance-[0-9]+")) &&
            it.canonicalFile.parentFile==context.cacheDir.canonicalFile }?.forEach { it.deleteRecursively() }
        val root = kotlin.io.path.createTempDirectory(context.cacheDir.toPath(), "disc-performance-").toFile()
        val thread = HandlerThread("test-video-drain").apply { start() }
        val softwareVideo = id in cartridgeCores || id in setOf("cps2", "melonds-ds", "mame", "geolith")
        val smallWiiUSurface = id == "cemu" && args.getString("wiiuNativeSurface") == "true"
        val reader = ImageReader.newInstance(if (smallWiiUSurface) 320 else 640, if (smallWiiUSurface) 180 else 480,
            if (softwareVideo) PixelFormat.RGBA_8888 else ImageFormat.PRIVATE, 4)
        val present = AtomicInteger()
        reader.setOnImageAvailableListener({ it.acquireLatestImage()?.use { present.incrementAndGet() } }, Handler(thread.looper))
        val isolatedContext = object : ContextWrapper(context) { override fun getFilesDir() = root }
        val backend = when (id) {
            "dolphin" -> DolphinNativeBackend(context)
            "eden" -> SwitchNativeBackend(isolatedContext)
            "armsx2" -> ArmsxBackend()
            else -> JniNativeBackend
        }
        var staged: NativeContent.Staged? = null
        try {
            val extension = document.substringAfterLast('.').lowercase(Locale.ROOT)
            val content = if(id in setOf("play","dolphin"))
                NativeDiscContent.stage(context, uri, game.id, extension, grant.uri.toString(), "", File(root,"native-content").apply { mkdir() })
            else NativeContent.stage(context, uri, game.id, extension, core.contentExtensions, disc=id in otherDiscCores, arcade=id=="mame",
                rootUri=grant.uri.toString(), relativePath=document.removePrefix(DocumentsContract.getTreeDocumentId(grant.uri).trimEnd('/') + "/"))
            staged=content
            if(id=="azahar" && args.getString("hashCheck")=="true") {
                val relative=document.substringAfter(':')
                val rawHash=org.retros.console.online.RomAchievements.stagedHash(62,content.path,relative)
                assertNotNull("The decrypted test program should have a RetroAchievements hash",rawHash)
                assertEquals(rawHash,org.retros.console.online.RomAchievements.identify(context,game.copy(relativePath=relative),62))
            }
            val system = File(root, "system").apply { mkdir() }
            val firmware = File(context.filesDir, "native-firmware")
            if(id=="cemu" && extension in setOf("wux","wud") && !File(firmware,"keys.txt").exists()) {
                val bios=org.retros.console.library.RomFolders.open(context,grant.uri).findFile("BIOS")
                if(bios!=null)kotlinx.coroutines.runBlocking { NativeFirmwareFiles.importFolder(context,bios) }
            }
            for (file in core.firmware.filter { id != "eden" || extension != "nro" }) {
                val source = File(firmware,file.filename)
                if (source.isFile) source.copyTo(File(system,file.filename).also { it.parentFile!!.mkdirs() })
            }
            if(id=="ppsspp") PspAssets.prepare(context).copyRecursively(system,overwrite=true)
            if(id=="flycast") NativeSupplies.dreamcast(system)
            val options = NativeRuntime.coreOptions(core, game, emptyMap()).toMutableMap()
            val threeDsLayout = args.getString("azaharLayout")?.takeIf { id == "azahar" }
            if(threeDsLayout!=null) {
                core.coreOptions.validate("citra_layout_option",threeDsLayout)
                options["citra_layout_option"]=threeDsLayout
            }
            if (id == "cemu" && args.getString("wiiuBaseline") == "true") {
                for (key in listOf("cemu_internal_resolution","cemu_zgp_dd87e69818aaab4c","cemu_render_ahead","cemu_bc1_16bit"))
                    options[key] = core.coreOptions.byKey.getValue(key).defaultValue
            }
            if(id=="cemu") WiiUContent.system(context,system,options)
            val coreSystem = if (id == "armsx2") ArmsxAssets.prepare(isolatedContext, system) else system
            val saves = File(root,"saves").apply { mkdir() }
            if(id=="cemu") WiiUContent.prepareSaves(system,saves,core.firmware)
            val handle = backend.create(core.libraryName, coreSystem.path, saves.path)
            try {
                if (backend.needsInitialSurface) backend.surface(handle, reader.surface)
                options.forEach { (k,v) -> backend.option(handle,k,v) }
                if(id=="azahar") NativeSupplies.azahar(context, File(root,"saves/Azahar"))
                if(id=="azahar" && args.getString("patchCheck")=="true") {
                    val title=NativeCore.titleId(handle,content.path)
                    assertNotEquals("Use a title-ID-bearing homebrew cartridge for this check",0L,title)
                    val mods=AzaharMods(root,game.id)
                    mods.install("No changes.ips","PATCHEOF".byteInputStream())
                    mods.mount(File(root,"saves/Azahar"),title)
                    assertEquals("PATCHEOF",File(root,"saves/Azahar/load/mods/%016X/code.ips".format(Locale.ROOT,title)).readText())
                }
                args.getString("clock")?.let { backend.option(handle, "play_ee_clock", it) }
                args.getString("blending")?.let { backend.option(handle, "play_blending", it) }
                backend.load(handle, content.path, content.bytes)
                if (!backend.needsInitialSurface) backend.surface(handle, reader.surface)
                backend.running(handle, true)
                val checkpoint=File(context.cacheDir,"performance-check-${core.id}-${content.sha256}.state")
                val checkpointMode=args.getString("checkpoint")
                if(checkpointMode in setOf("read","advance","consume")) {
                    backend.prepareRestore(handle)
                    backend.loadState(handle,checkpoint.readBytes())
                    if(checkpointMode=="consume") assertTrue(checkpoint.delete())
                }
                val audio = ShortArray(32768)
                var hasSound = false
                var calls = 0L
                var samples = 0L
                // The older Play! adapter only returned on drawn frames. Time both builds by the
                // emulated stereo sample clock so a repeated picture cannot inflate the result.
                fun frames(info: DoubleArray) = when {
                    backend.asynchronous || id=="cemu" -> info[5].toLong()
                    id=="armsx2" -> present.get().toLong() // Its GS runs independently of the host's audio poll.
                    id=="play" -> (samples * info[3] / (2 * info[4])).toLong()
                    else -> calls
                }
                fun advance() {
                    val n = backend.frame(handle, audio)
                    assertTrue("Core ended early", n >= 0)
                    calls++
                    samples += n
                    if (!hasSound && n > 0) hasSound = (0 until n).any { audio[it].toInt() != 0 }
                    if (backend.asynchronous || id=="armsx2") SystemClock.sleep(8)
                }
                val windows = args.getString("windows")?.toInt()?.coerceIn(2,12) ?: 6
                val span = when {
                    id == "armsx2" -> 120
                    backend.asynchronous -> 300
                    else -> 240
                }
                val initialGeometry = backend.info(handle).take(2)
                var earlierWiiUPicture: IntArray? = null
                fun hasPicture(pixels: IntArray) = pixels.size > 2 && (3 until pixels.size).any { pixels[it] != pixels[2] }
                repeat(windows) { window ->
                    if(id=="azahar" && window==1 && threeDsLayout==null)backend.option(handle,"citra_layout_option","default")
                    var info = backend.info(handle)
                    val begin = frames(info)
                    val firstSample = samples
                    val start = SystemClock.elapsedRealtime()
                    val drawn = present.get()
                    while (frames(info) - begin < span) {
                        val index = frames(info).toInt()
                        val buttons=if (args.getString("noInput") == "true") 0 else if(checkpointMode=="advance") {
                            if(index in 90..105) when(args.getString("button")) {
                                "back" -> 1 shl 9
                                "none" -> 0
                                else -> 1 shl 3
                            } else 0
                        } else if(id=="azahar") {
                            // Super Haxagon maps Start to quit. A enters the game.
                            if(index>265 && index%190<8) 1 shl 8 else 0
                        } else if(id=="eden") {
                            // Plus exits the 2048 homebrew. Move tiles with the D-pad.
                            when(index % 120) { in 25..38 -> 1 shl 6; in 80..93 -> 1 shl 5; else -> 0 }
                        } else if(args.getString("inputs")=="drive") {
                            backend.analog(handle,intArrayOf(0,-20000,0,0))
                            if(index%120 in 15..85) 1 shl 0 else 0
                        } else if(index > 280 && index % 190 < 8) 1 shl 3
                            else if (index > 370 && index % 140 < 8) (1 shl 0) or (1 shl 8) else 0
                        backend.buttons(handle,buttons)
                        advance()
                        info = backend.info(handle)
                        check(SystemClock.elapsedRealtime() - start < 100000) { "Guest frame counter stalled" }
                    }
                    val elapsed = (SystemClock.elapsedRealtime() - start).coerceAtLeast(1) / 1000.0
                    if(id=="azahar" && window==1 && threeDsLayout==null) assertNotEquals("3DS screen layout did not update",initialGeometry,info.take(2))
                    if(threeDsLayout in setOf("single_screen","picture_in_picture"))assertEquals("3DS primary aspect",400.0/240,info[2],0.01)
                    Log.i("RetrOSDiscCheck", String.format(Locale.ROOT,"%s window=%d ticks/s=%.2f target=%.2f stereoSamples/s=%.0f drawn=%d clock=%s",
                        id, window + 1, (frames(info) - begin) / elapsed, info[3], (samples-firstSample) / (2*elapsed),
                        present.get() - drawn, args.getString("clock") ?: "profile"))
                    if(id=="armsx2" && info.size>=9) Log.i("RetrOSDiscCheck", "ARMSX2 engine speed=${info[7]}% internal fps=${info[8]}")
                    if (id == "cemu" && args.getString("preview") == "true" && earlierWiiUPicture == null)
                        earlierWiiUPicture = backend.preview(handle).takeIf(::hasPicture)
                }
                assertTrue("No presented video", present.get() > 5)
                if (id == "play" || id=="azahar" || args.getString("expectAudio")=="true")
                    assertTrue("No non-silent audio", hasSound)
                backend.running(handle, false)
                fun checkPreview() {
                    if (args.getString("preview") != "true") return
                    val latest = backend.preview(handle)
                    // A game can end the timing window partway through a fade or loading screen.
                    val pixels = if (id == "cemu" && !hasPicture(latest)) earlierWiiUPicture ?: latest else latest
                    if (id == "azahar" || id == "cemu")
                        assertTrue("The game preview is blank", hasPicture(pixels))
                    if (pixels.size <= 2) return
                    val bitmap = android.graphics.Bitmap.createBitmap(pixels, 2, pixels[0], pixels[0], pixels[1], android.graphics.Bitmap.Config.ARGB_8888)
                    try {
                        File(context.externalCacheDir,"retros-profile-check.png").outputStream().use {
                            check(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it))
                        }
                    } finally { bitmap.recycle() }
                }
                if ("serialize" !in core.capabilities) {
                    if (id == "cemu") checkPreview()
                    val paused = frames(backend.info(handle))
                    backend.running(handle, true)
                    val deadline = SystemClock.elapsedRealtime() + 10000
                    while (frames(backend.info(handle)) <= paused + 3 && SystemClock.elapsedRealtime() < deadline) advance()
                    assertTrue("Core did not resume", frames(backend.info(handle)) > paused + 3)
                    Log.i("RetrOSDiscCheck", "$id paused and resumed")
                    return
                }
                val state = backend.saveState(handle)
                assertTrue("Empty state", state.size > 1024)
                // The desktop verifier can inspect vm_timing.xml in Play!'s Zstandard ZIP.
                if (id=="play" && args.getString("exportTimingState")=="true")
                    SessionStorage.atomic(File(context.externalCacheDir,"retros-profile-test-state.bin"), state)
                if(checkpointMode=="write" || checkpointMode=="advance") SessionStorage.atomic(checkpoint,state)
                checkPreview()
                backend.loadState(handle, state)
                backend.running(handle, true)
                val before = frames(backend.info(handle))
                val deadline = SystemClock.elapsedRealtime() + 10000
                while (frames(backend.info(handle)) <= before + 3 && SystemClock.elapsedRealtime() < deadline) advance()
                assertTrue("Restore did not resume", frames(backend.info(handle)) > before + 3)
                Log.i("RetrOSDiscCheck", "$id restored ${state.size} bytes and advanced")
            } finally { backend.close(handle) }
        } finally {
            reader.setOnImageAvailableListener(null, null)
            thread.quitSafely()
            thread.join()
            reader.close()
            staged?.takeUnless { it.discDirectory?.parentFile?.parentFile == root }?.cleanup()
            root.deleteRecursively()
        }
    }
}
