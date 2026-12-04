package org.retros.console

import android.app.Activity
import android.app.Application
import android.content.Context
import android.util.TypedValue
import android.view.ContextThemeWrapper
import android.view.WindowManager.LayoutParams
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.retros.console.theme.applyDialogDisplay

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],application=Application::class)
class StartupDisplayTest {
    @Test fun startingThemeFillsTheDisplayBeforeComposeCanCorrectInsets() {
        val context=ContextThemeWrapper(ApplicationProvider.getApplicationContext<Context>(),R.style.Theme_RetrOS)
        val attribute=TypedValue()
        assertTrue(context.theme.resolveAttribute(android.R.attr.windowLayoutInDisplayCutoutMode,attribute,true))
        assertEquals(LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS,attribute.data)
        assertTrue(context.theme.resolveAttribute(android.R.attr.windowFullscreen,attribute,true))
        assertNotEquals(0,attribute.data)
        assertTrue(context.theme.resolveAttribute(android.R.attr.windowSplashScreenBackground,attribute,true))
        assertEquals(0xFF07101A.toInt(),attribute.data)
    }
    @Test fun dialogHasItsOwnExternalCutoutPolicyAndRestoresPhoneProtection() {
        Robolectric.buildActivity(Activity::class.java).setup().use {controller ->
            val window=controller.get().window
            applyDialogDisplay(window,true)
            assertEquals(LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS,window.attributes.layoutInDisplayCutoutMode)
            applyDialogDisplay(window,false)
            assertEquals(LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT,window.attributes.layoutInDisplayCutoutMode)
        }
    }
}
