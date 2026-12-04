package org.retros.console

import android.content.ComponentName
import android.content.pm.ActivityInfo
import androidx.activity.ComponentActivity
import androidx.test.core.app.ApplicationProvider
import org.junit.rules.ExternalResource
import org.robolectric.Shadows.shadowOf

/**
 * Registers the empty Compose host only inside the Robolectric package manager.
 * AGP's release binary resource APK carries the production manifest even when
 * the separately merged unit-test manifest contains ui-test-manifest. The
 * distributable release must not acquire an exported test-only Activity to make
 * host tests work. Production Activity tests still use their real declarations.
 */
class ComposeActivityFixtureRule : ExternalResource() {
    override fun before() {
        val context = ApplicationProvider.getApplicationContext<android.app.Application>()
        val component = ComponentName(context, ComponentActivity::class.java)
        val packages = shadowOf(context.packageManager)
        val info = packages.addActivityIfNotPresent(component)
        packages.addOrUpdateActivity(ActivityInfo(info).apply {
            applicationInfo = context.applicationInfo
            exported = true
            enabled = true
            theme = android.R.style.Theme_Material_Light_NoActionBar
        })
    }
}
