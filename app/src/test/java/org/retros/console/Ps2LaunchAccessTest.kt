package org.retros.console

import android.app.Activity
import android.content.ComponentName
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.test.core.app.ApplicationProvider
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.retros.console.emulator.EmulatorRegistry
import org.retros.console.emulator.LaunchResult
import org.retros.console.model.Game
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver

/** Synthetic provider/package fixtures exercise access gates, not actual PS2 gameplay. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28],manifest=Config.NONE,application=android.app.Application::class)
@OptIn(ExperimentalCoroutinesApi::class)
class Ps2LaunchAccessTest {
    private val context=ApplicationProvider.getApplicationContext<Context>()
    private val component=ComponentName("xyz.aethersx2.android","xyz.aethersx2.android.EmulationActivity")
    private val uri=Uri.parse("content://org.retros.test.ps2.documents/Game%20%26%20Test.iso")
    private val game=Game("ps2-access","Synthetic PS2 fixture","ps2",uri=uri.toString())
    private lateinit var controller: ActivityController<Activity>
    private lateinit var fixture: File
    private var denyRead=false
    private var reads=0

    @Before fun prepare() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        controller=Robolectric.buildActivity(Activity::class.java).setup()
        fixture=File.createTempFile("ps2-access-",".fixture",context.cacheDir).apply {writeText("Synthetic, non-playable fixture")}
        val provider=object: ContentProvider() {
            override fun onCreate()=true
            override fun openFile(target: Uri,mode: String): ParcelFileDescriptor {
                assertEquals(uri,target)
                assertEquals("r",mode)
                reads++
                if(denyRead) throw SecurityException("Controlled revoked access")
                return ParcelFileDescriptor.open(fixture,ParcelFileDescriptor.MODE_READ_ONLY)
            }
            override fun query(uri: Uri,projection: Array<out String>?,selection: String?,selectionArgs: Array<out String>?,sortOrder: String?): Cursor?=null
            override fun getType(uri: Uri)="application/octet-stream"
            override fun insert(uri: Uri,values: ContentValues?): Uri?=throw UnsupportedOperationException()
            override fun update(uri: Uri,values: ContentValues?,selection: String?,selectionArgs: Array<out String>?)=throw UnsupportedOperationException()
            override fun delete(uri: Uri,selection: String?,selectionArgs: Array<out String>?)=throw UnsupportedOperationException()
        }
        provider.attachInfo(context,ProviderInfo().apply {authority=uri.authority;exported=true;grantUriPermissions=true})
        ShadowContentResolver.registerProviderInternal(uri.authority,provider)
    }

    @After fun cleanup() {
        controller.pause().stop().destroy()
        Dispatchers.resetMain()
        fixture.delete()
    }

    private fun install(exported: Boolean=true,withActivity: Boolean=true) {
        val app=ApplicationInfo().apply {
            packageName=component.packageName;enabled=true
            dataDir="/data/user/0/${component.packageName}"
            sourceDir="/data/app/fixture/base.apk"
        }
        val packages=shadowOf(context.packageManager)
        packages.installPackage(PackageInfo().apply {packageName=component.packageName;versionName="fixture";applicationInfo=app})
        if(withActivity) packages.addOrUpdateActivity(ActivityInfo().apply {
            packageName=component.packageName;name=component.className
            applicationInfo=app;enabled=true;this.exported=exported
        })
    }

    private fun launch()=runBlocking {EmulatorRegistry(context).launch(controller.get(),game,"nethersx2",emptyMap())}

    @Test fun absentRuntimeFailsBeforeReadingTheGameOrStartingAnActivity() {
        assertTrue(launch() is LaunchResult.Failure)
        assertEquals(0,reads)
        assertNull(shadowOf(controller.get()).nextStartedActivity)
    }

    @Test fun missingExpectedActivityIsRejectedEvenWhenPackageIsInstalled() {
        install(withActivity=false)
        assertTrue(launch() is LaunchResult.Failure)
        assertEquals(1,reads)
        assertNull(shadowOf(controller.get()).nextStartedActivity)
    }

    @Test fun nonExportedEmulationActivityCannotBeDispatched() {
        install(exported=false)
        assertTrue(launch() is LaunchResult.Failure)
        assertEquals(1,reads)
        assertNull(shadowOf(controller.get()).nextStartedActivity)
    }

    @Test fun revokedDocumentAccessFailsBeforeRuntimeDispatch() {
        install()
        denyRead=true
        assertTrue(launch() is LaunchResult.Failure)
        assertEquals(1,reads)
        assertNull(shadowOf(controller.get()).nextStartedActivity)
    }

    @Test fun readableDocumentAndExportedActivityDispatchOnlyTheExpectedContract() {
        install()
        assertTrue(launch() is LaunchResult.Dispatched)
        assertEquals(1,reads)
        val intent=requireNotNull(shadowOf(controller.get()).nextStartedActivity)
        assertEquals(component,intent.component)
        assertEquals(Intent.ACTION_MAIN,intent.action)
        assertEquals(setOf("bootPath"),intent.extras!!.keySet())
        assertEquals(uri.toString(),intent.getStringExtra("bootPath"))
        assertEquals(uri,intent.clipData!!.getItemAt(0).uri)
        assertEquals(Intent.FLAG_GRANT_READ_URI_PERMISSION,intent.flags)
    }
}
