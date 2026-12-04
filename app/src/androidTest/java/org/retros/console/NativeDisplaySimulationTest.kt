package org.retros.console

import android.app.ActivityManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Display
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext
import org.retros.console.data.LibraryRepository
import org.retros.console.data.SettingsRepository
import org.retros.console.display.DisplayRouting
import org.retros.console.display.ExternalDisplayManager
import org.retros.console.emulation.runtime.NativeExecutionProvider
import org.retros.console.emulation.runtime.NativeGameActivity
import org.retros.console.emulator.LaunchResult
import org.retros.console.execution.GameLaunchRequest
import org.retros.console.model.Game
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs

/** Opt-in disposable-emulator experiment. Never qualifies physical output, audio or performance. */
@RunWith(AndroidJUnit4::class)
class NativeDisplaySimulationTest {
    private val instrumentation get()=InstrumentationRegistry.getInstrumentation()

    @Test fun diagnosticPixelsAndHeartbeatSurviveVirtualDisplayRecovery() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("retros.native.display.simulation")=="true")
        assumeTrue("Only an explicitly disposable emulator may run this test.",
            BuildConfig.DEBUG && Build.HARDWARE in setOf("ranchu","goldfish"))
        val context=instrumentation.targetContext
        assumeTrue("The image must support secondary-display activities.",
            context.packageManager.hasSystemFeature(PackageManager.FEATURE_ACTIVITIES_ON_SECONDARY_DISPLAYS))
        val repository=GlobalContext.get().get<SettingsRepository>()
        val library=GlobalContext.get().get<LibraryRepository>()
        val initial=runBlocking {library.refresh();repository.settings.first()}
        check(initial.folders.isEmpty() && library.games.value.all {it.demo} && (!initial.onboarded || initial.demo)) {
            "Native display simulation requires an empty or demo installation without user folders or game rows."
        }
        // A fresh disposable image has no datastore. Use ordinary app repositories to prepare
        // its demo frontend only after proving that no real library content would be changed.
        runBlocking {library.demo(true);repository.onboard(true);repository.theme(initial.theme.copy(reducedMotion=true))}
        val settings=runBlocking {repository.settings.first()}
        val tasks=context.getSystemService(ActivityManager::class.java)
        check(tasks.appTasks.none {it.taskInfo.baseIntent.component?.className==NativeGameActivity::class.java.name}) {
            "Close any existing native session before this disposable experiment."
        }
        val displays=context.getSystemService(DisplayManager::class.java)
        var virtual: VirtualDisplay?=null
        val frontend=AtomicReference<MainActivity?>()
        // Keep the library on the phone; only the provider request selects the test output.
        runBlocking {repository.option("display_output","phone")}
        try {
            // ActivityScenario.startActivitySync waits for global UI idleness without a bound.
            // Observe the real public lifecycle instead; a software-rendered frontend may stay busy.
            context.startActivity(Intent(context,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            await("resumed frontend",90_000) {onMain {resumedFrontend()?.also {frontend.set(it)}!=null}}
            val activity=requireNotNull(frontend.get())
            val owner=onMain {requireNotNull(ExternalDisplayManager.from(activity))}
            await("focused phone frontend") {onMain {
                activity.window.decorView.let {it.isShown && it.hasWindowFocus() && it.display?.displayId==Display.DEFAULT_DISPLAY}
            }}
            CapturedFrames().use {frames ->
                try {
                    val flags=DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC or
                        DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION or DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY
                    virtual=displays.createVirtualDisplay("RetrOS simulation native diagnostic",640,576,160,frames.reader.surface,flags)
                    val displayId=requireNotNull(virtual).display.displayId
                    await("public simulated output discovery") {DisplayRouting.outputs(context).any {it.id==displayId && it.simulated}}
                    val output=DisplayRouting.outputs(context).single {it.id==displayId}
                    val game=Game("retros-original-diagnostic","RetrOS Game Boy diagnostic","gb",
                        "retros-test://diagnostic",relativePath="retros-diagnostic.gb")
                    val values=settings.values+mapOf("display_output" to "external-key:${output.key}",
                        "games_follow_display" to "true","emulator_output_${context.packageName}" to "follow",
                        "native.theme" to settings.theme.json())
                    val provider=NativeExecutionProvider(context,"sameboy")
                    assertTrue("Packaged SameBoy must be ready",provider.availability(context,game,values).ready)
                    val result=runBlocking {provider.launch(activity,GameLaunchRequest(game,values))}
                    assertTrue("Real provider must dispatch: $result",result is LaunchResult.Dispatched)
                    await("native activity's real display heartbeat",120_000) {
                        onMain {owner.diagnostic().contains("nativeDisplay=$displayId;")}
                    }
                    await("original diagnostic stripes in captured native surface",120_000) {
                        frames.failure.get()?.let {throw AssertionError("ImageReader failed",it)}
                        frames.diagnostic.get()>=3 && frames.nonblack.get()>=3
                    }
                    assertPhoneOn(owner,displays)
                    assertTrue("Actual native activity must still own the captured display",
                        onMain {owner.diagnostic().contains("nativeDisplay=$displayId;")})
                    Log.i(TAG,"external display=$displayId; ${frames.summary()}; ${onMain {owner.diagnostic()}}")

                    virtual?.release();virtual=null
                    await("virtual display removal") {displays.getDisplay(displayId)==null && DisplayRouting.outputs(context).none {it.id==displayId}}
                    await("native heartbeat no longer targets removed display") {
                        onMain {!owner.diagnostic().contains("nativeDisplay=$displayId;") && owner.state.value.outputs.none {it.id==displayId}}
                    }
                    assertPhoneOn(owner,displays)
                    // Exercise the same public recovery action as the app, without reaching into :emulation.
                    onMain {owner.recoverToPhone()}
                    await("usable phone frontend after recovery",90_000) {onMain {resumedFrontend()?.let {
                        it.window.decorView.let {view->view.isShown && view.hasWindowFocus() && view.display?.displayId==Display.DEFAULT_DISPLAY}
                    }==true}}
                    val recovered=onMain {requireNotNull(resumedFrontend())}
                    val homeRequests=onMain {recovered.homeRequests.value}
                    context.startActivity(Intent(context,MainActivity::class.java).putExtra("retros.home",true)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP))
                    await("recovered frontend responds to home action") {onMain {
                        recovered.homeRequests.value>homeRequests && recovered.window.decorView.hasWindowFocus()
                    }}
                    assertPhoneOn(owner,displays)
                    Log.i(TAG,"recovered display=0; home intent handled; ${frames.summary()}; ${onMain {owner.diagnostic()}}")
                } finally {
                    Log.i(TAG,"cleanup; ${frames.summary()}; ${onMain {owner.diagnostic()}}")
                    virtual?.release();virtual=null
                    // Only this test's native task can exist: the guard rejected pre-existing sessions.
                    tasks.appTasks.filter {it.taskInfo.baseIntent.component?.className==NativeGameActivity::class.java.name}
                        .forEach {it.finishAndRemoveTask()}
                    onMain {owner.restorePhone()}
                }
            }
        } finally {
            onMain {resumedFrontend()?.finish();frontend.get()?.takeUnless {it.isDestroyed}?.finish()}
            runBlocking {repository.option("display_output",settings.values["display_output"] ?: "auto");repository.theme(initial.theme)}
        }
    }

    private fun assertPhoneOn(owner: ExternalDisplayManager,displays: DisplayManager) {
        onMain {
            assertEquals("Simulation must not request phone panel off","on",owner.state.value.phoneActive)
            assertFalse("Simulation must not attach blackout",owner.activeBlackout())
            assertTrue(owner.diagnostic().contains("desired=on;"))
        }
        assertEquals(Display.STATE_ON,displays.getDisplay(Display.DEFAULT_DISPLAY).state)
    }

    private fun resumedFrontend()=ActivityLifecycleMonitorRegistry.getInstance()
        .getActivitiesInStage(Stage.RESUMED).filterIsInstance<MainActivity>().singleOrNull()

    private fun <T> onMain(action: ()->T): T {
        if(Looper.myLooper()==Looper.getMainLooper())return action()
        val result=AtomicReference<Result<T>>()
        val done=CountDownLatch(1)
        val main=Handler(Looper.getMainLooper())
        val observation=Runnable {try {result.set(runCatching(action))} finally {done.countDown()}}
        check(main.post(observation)) {"Main thread no longer accepts observations"}
        if(!done.await(30,TimeUnit.SECONDS)) {
            main.removeCallbacks(observation)
            Log.e(TAG,"Main-thread observation timed out:\n"+Looper.getMainLooper().thread.stackTrace.joinToString("\n"))
            error("Main-thread observation timed out")
        }
        return result.get().getOrThrow()
    }

    private fun await(label: String,timeoutMs: Long=30_000,ready: ()->Boolean) {
        val deadline=SystemClock.elapsedRealtime()+timeoutMs
        while(SystemClock.elapsedRealtime()<deadline) {
            if(ready())return
            SystemClock.sleep(100)
        }
        fail("Timed out waiting for $label")
    }

    /** Drain continuously so the virtual display cannot stall on ImageReader's buffer queue. */
    private class CapturedFrames: AutoCloseable {
        private val thread=HandlerThread("RetrOS display capture").apply {start()}
        val reader=ImageReader.newInstance(640,576,PixelFormat.RGBA_8888,3)
        val total=AtomicLong()
        val nonblack=AtomicLong()
        val diagnostic=AtomicLong()
        val failure=AtomicReference<Throwable?>()
        init {reader.setOnImageAvailableListener({source ->
            try {source.acquireLatestImage()?.use {image ->
                total.incrementAndGet()
                val plane=image.planes.single();val pixels=plane.buffer
                require(plane.pixelStride>=3)
                fun luma(x: Int,y: Int): Int {
                    val offset=y*plane.rowStride+x*plane.pixelStride
                    return ((pixels.get(offset).toInt() and 255)+(pixels.get(offset+1).toInt() and 255)+
                        (pixels.get(offset+2).toInt() and 255))/3
                }
                var bright=0;var equalRows=0;var edges=0;var previous=-1
                val start=image.width/4;val end=3*image.width/4
                for(x in start until end) {
                    val upper=luma(x,2*image.height/5);val lower=luma(x,3*image.height/5)
                    if(upper>8)bright++
                    if(abs(upper-lower)<=6)equalRows++
                    if(previous>=0 && abs(upper-previous)>=20)edges++
                    previous=upper
                }
                val samples=end-start
                if(bright>=samples*3/4)nonblack.incrementAndGet()
                // The authored ROM repeats alternating columns on every scanline. Requiring many
                // matching transitions in two distant center rows rejects a menu/loading surface.
                if(bright>=samples*3/4 && equalRows>=samples*9/10 && edges>=40)diagnostic.incrementAndGet()
            }} catch(error: Exception){failure.compareAndSet(null,error)}
        },Handler(thread.looper))}
        fun summary()="captured=${total.get()}; nonblack=${nonblack.get()}; diagnosticStripes=${diagnostic.get()}"
        override fun close(){reader.setOnImageAvailableListener(null,null);thread.quitSafely();thread.join(2000);reader.close()}
    }

    companion object {private const val TAG="NativeDisplaySimulation"}
}
