package org.retros.console.frontend

import android.graphics.Bitmap
import androidx.compose.ui.graphics.Color
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.retros.console.input.stickVelocity
import org.retros.console.library.GameMedia
import org.retros.console.library.MediaFile
import org.retros.console.model.Game
import org.retros.console.theme.ThemeSpec
import org.retros.console.theme.motionPolicy
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],application=android.app.Application::class)
class ConsoleMotionTest {
    @Test fun legacyThemesRoundTripAndRespectAndroidAndAppMotionPreferences() {
        val old=JSONObject(ThemeSpec().json()).apply {remove("motionIntensity");remove("navigationSounds");remove("artworkScenes")}
        assertEquals(ThemeSpec(),ThemeSpec.parse(old.toString()))
        val custom=ThemeSpec(motionIntensity=.4f,navigationSounds=true,artworkScenes=false)
        assertEquals(custom,ThemeSpec.parse(custom.json()))
        assertFalse(motionPolicy(custom,0f,false).animated)
        assertFalse(motionPolicy(custom.copy(reducedMotion=true),1f,false).animated)
        assertFalse(motionPolicy(custom.copy(lowPower=true),1f,false).animated)
        assertFalse(motionPolicy(custom.copy(motionIntensity=0f),1f,false).animated)
        assertFalse(motionPolicy(custom,1f,true).ambient)
        assertTrue(motionPolicy(custom,1f,false).ambient)
    }

    @Test fun gamesWithoutArtworkUseOnlyTheirSystemColourAndLateDisposalCannotClearNewFocus() {
        assertEquals(SceneTarget("n64"), gameScene(Game("one", "Example", "n64")))
        assertNotEquals(systemIdentity("n64").backing, systemIdentity("ps2").backing)
        assertEquals(systemIdentity("unknown").backing, systemIdentity("future-platform").backing)
        val scene=FocusedScene()
        val a=Any(); val b=Any()
        scene.select(a,SceneTarget("n64"));scene.select(b,SceneTarget("ps2"));scene.release(a)
        assertEquals(SceneTarget("ps2"),scene.target)
        scene.release(b);assertNull(scene.target)
    }

    @Test fun fanArtIsIndependentOfCoverAndDarkArtworkFallsBackToSystemColour() {
        val game=Game("one","Example","n64",artwork="/covers/one.webp",media=GameMedia.encode(listOf(MediaFile("fanart","one","content://art/one"))))
        assertEquals(SceneTarget("n64","content://art/one","/covers/one.webp"),gameScene(game))
        val bitmap=Bitmap.createBitmap(9,7,Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(android.graphics.Color.BLACK)
        assertEquals(Color.Cyan,sceneTint(bitmap,Color.Cyan))
        bitmap.eraseColor(android.graphics.Color.rgb(210,70,30))
        assertEquals(Color(210,70,30),sceneTint(bitmap,Color.Cyan))
        bitmap.eraseColor(android.graphics.Color.GREEN)
        assertEquals(Color.Green,sceneTint(bitmap,Color.Cyan))
    }

    @Test fun stickReleaseIsRefreshIndependentAndReversalIsImmediate() {
        fun release(hz: Int): Float {
            var velocity=1200f
            repeat(hz/10){velocity=stickVelocity(velocity,0f,1f/hz,true)}
            return velocity
        }
        assertEquals(release(60),release(120),.02f)
        assertTrue(release(60) in 100f..350f)
        assertEquals(-400f,stickVelocity(700f,-400f,1f/60f,true),0f)
        assertEquals(0f,stickVelocity(700f,0f,1f/60f,false),0f)
    }
}
