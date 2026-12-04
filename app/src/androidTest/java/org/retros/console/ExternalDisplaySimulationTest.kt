package org.retros.console

import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.media.ImageReader
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.retros.console.display.DisplayRouting
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** Opt-in public virtual displays; no capture/mirroring, power changes or runtime launch. */
@RunWith(AndroidJUnit4::class)
class ExternalDisplaySimulationTest {
    @Test fun publicPresentationHotplugKeepsStableProfileAndExcludesPhonePower() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("retros.display.simulation")=="true")
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        assumeTrue("This device does not support activities on secondary displays; virtual-display creation alone is insufficient.",
            context.packageManager.hasSystemFeature(PackageManager.FEATURE_ACTIVITIES_ON_SECONDARY_DISPLAYS))
        val manager=context.getSystemService(DisplayManager::class.java)
        val flags=DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC or DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION or DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY
        DisplayEvents(manager).use {events ->
          ImageReader.newInstance(1280,720,PixelFormat.RGBA_8888,2).use {image ->
            val first=manager.createVirtualDisplay("RetrOS simulation 720p",1280,720,160,image.surface,flags)
            val oldId=first.display.displayId
            val initial=try {
                events.await("added",oldId)
                DisplayRouting.outputs(context).single {it.id==oldId}.also {
                    assertTrue(it.simulated);assertTrue(it.modes.any {m->m.width==1280 && m.height==720})
                }
            }finally {first.release()}
            events.await("removed",oldId)
            assertFalse(DisplayRouting.outputs(context).any {it.id==oldId})
            val second=manager.createVirtualDisplay("RetrOS simulation 720p",1280,720,160,image.surface,flags)
            val replacementId=second.display.displayId
            try {
                events.await("added",replacementId)
                val replacement=DisplayRouting.outputs(context).single {it.id==replacementId}
                assertNotEquals(oldId,replacement.id);assertEquals(initial.key,replacement.key);assertTrue(replacement.simulated)
            }finally {second.release()}
            events.await("removed",replacementId)
            assertFalse(DisplayRouting.outputs(context).any {it.id==replacementId})
          }
        }
    }

    /** Creation/release and delivery of the client's display-cache invalidation are separate events. */
    private class DisplayEvents(private val manager: DisplayManager): AutoCloseable {
        private val events=LinkedBlockingQueue<Pair<String,Int>>()
        private val listener=object: DisplayManager.DisplayListener {
            override fun onDisplayAdded(id: Int){events.offer("added" to id)}
            override fun onDisplayRemoved(id: Int){events.offer("removed" to id)}
            override fun onDisplayChanged(id: Int){}
        }
        init {manager.registerDisplayListener(listener,Handler(Looper.getMainLooper()))}
        fun await(kind: String,id: Int) {
            val deadline=SystemClock.elapsedRealtime()+10_000
            while(true) {
                val remaining=deadline-SystemClock.elapsedRealtime()
                if(remaining<=0)break
                if(events.poll(remaining,TimeUnit.MILLISECONDS)==(kind to id))return
            }
            fail("No display-$kind callback for $id within 10 seconds; visible IDs: ${manager.displays.map {it.displayId}}")
        }
        override fun close(){manager.unregisterDisplayListener(listener)}
    }
}
