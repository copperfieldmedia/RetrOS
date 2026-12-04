package org.retros.console

import android.Manifest
import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.*
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.retros.console.display.*
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowBinder

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],application=Application::class)
class DisplayBridgeTest {
    private val provider=DisplayBridgeProvider()
    private val backend=AdbPanelPowerBackend()
    private val uri=Uri.parse("content://${DisplayBridgeProvider.AUTHORITY}")
    private class Helper: Binder() {
        var alive=true
        var dieWhileLinking=false
        var response:(Parcel)->Boolean={it.writeNoException();it.writeInt(1);true}
        val recipients=mutableListOf<IBinder.DeathRecipient>()
        val calls=mutableListOf<Int?>()
        override fun isBinderAlive()=alive
        override fun linkToDeath(recipient: IBinder.DeathRecipient,flags: Int) {
            recipients+=recipient
            if(dieWhileLinking){alive=false;recipient.binderDied()}
        }
        override fun unlinkToDeath(recipient: IBinder.DeathRecipient,flags: Int)=recipients.remove(recipient)
        override fun onTransact(code: Int,data: Parcel,reply: Parcel?,flags: Int): Boolean {
            assertEquals(0,flags)
            data.enforceInterface(DisplayBridgeProtocol.DESCRIPTOR)
            val display=when(code) {
                DisplayBridgeProtocol.ON -> null
                DisplayBridgeProtocol.OFF -> data.readInt()
                else -> throw AssertionError("Unexpected command $code")
            }
            assertEquals("No extra request fields",0,data.dataAvail())
            calls+=display
            return response(requireNotNull(reply))
        }
        fun die() {alive=false;recipients.toList().forEach {it.binderDied()}}
    }
    private fun connect(helper: IBinder)=provider.call("connect",null,Bundle().apply {putBinder("bridge",helper)})
    @Before fun prepare(){DisplayBridgeConnection.clear();ShadowBinder.setCallingUid(2000)}
    @After fun cleanup(){backend.close();DisplayBridgeConnection.clear();ShadowBinder.reset()}

    @Test fun exportedRendezvousRequiresDumpAndCannotGrantUriAccess() {
        val context=ApplicationProvider.getApplicationContext<Context>()
        val info=context.packageManager.getProviderInfo(ComponentName(context,DisplayBridgeProvider::class.java),0)
        assertEquals(DisplayBridgeProvider.AUTHORITY,info.authority)
        assertTrue(info.exported);assertFalse(info.grantUriPermissions)
        assertEquals(Manifest.permission.DUMP,info.readPermission)
        assertEquals(Manifest.permission.DUMP,info.writePermission)
    }

    @Test fun onlyRootAndShellCanRegisterAndUntrustedCallsCannotReplaceTheHelper() {
        val trusted=Helper();assertTrue(connect(trusted).getBoolean("connected"))
        for(uid in listOf(1000,10000,10054)) {
            ShadowBinder.setCallingUid(uid)
            assertThrows(SecurityException::class.java){connect(Helper())}
            assertThrows(SecurityException::class.java){provider.call("other",null,null)}
            assertThrows(SecurityException::class.java){provider.query(uri,null,null,null,null)}
            assertSame(trusted,DisplayBridgeConnection.binder)
        }
        ShadowBinder.setCallingUid(0)
        val root=Helper();assertTrue(connect(root).getBoolean("connected"));assertSame(root,DisplayBridgeConnection.binder)
    }

    @Test fun rendezvousRejectsOtherMethodsMalformedBundlesAndAllDataOperations() {
        val helper=Helper();connect(helper)
        assertThrows(IllegalArgumentException::class.java){provider.call("on",null,null)}
        assertThrows(IllegalArgumentException::class.java){provider.call("connect","extra",Bundle())}
        assertThrows(IllegalArgumentException::class.java){provider.call("connect",null,Bundle())}
        assertThrows(IllegalArgumentException::class.java){provider.call("connect",null,Bundle().apply {putBinder("bridge",Helper());putString("command","OFF")})}
        assertThrows(UnsupportedOperationException::class.java){provider.query(uri,null,null,null,null)}
        assertThrows(UnsupportedOperationException::class.java){provider.getType(uri)}
        assertThrows(UnsupportedOperationException::class.java){provider.insert(uri,null)}
        assertThrows(UnsupportedOperationException::class.java){provider.update(uri,null,null,null)}
        assertThrows(UnsupportedOperationException::class.java){provider.delete(uri,null,null)}
        assertSame(helper,DisplayBridgeConnection.binder)
    }

    @Test fun reofferIsIdempotentAndOldDeathCannotEraseAReplacement() {
        val old=Helper();connect(old);val staleDeath=old.recipients.single()
        connect(old);assertEquals(1,old.recipients.size)
        val replacement=Helper();connect(replacement)
        assertTrue(old.recipients.isEmpty())
        staleDeath.binderDied();assertSame(replacement,DisplayBridgeConnection.binder)
        replacement.die();assertNull(DisplayBridgeConnection.binder)
        assertEquals(PanelPowerResult(false),backend.exchange(null))
    }

    @Test fun deathDuringRegistrationDoesNotPublishADeadHelperOrLoseTheExistingOne() {
        val current=Helper();connect(current)
        assertThrows(IllegalStateException::class.java){connect(Helper().apply {dieWhileLinking=true})}
        assertSame(current,DisplayBridgeConnection.binder)
        assertThrows(IllegalStateException::class.java){connect(Helper().apply {alive=false})}
        assertSame(current,DisplayBridgeConnection.binder)
    }

    @Test fun backendSendsOnlyFixedOnOrOffRequestsAndNeedsAnAcknowledgement() {
        assertEquals(PanelPowerResult(false),backend.exchange(null))
        val helper=Helper();connect(helper)
        assertEquals(PanelPowerResult(true),backend.exchange(null))
        assertEquals(PanelPowerResult(true,true),backend.exchange(12))
        assertEquals(listOf(null,12),helper.calls)
        assertEquals(PanelPowerResult(false),backend.exchange(0))
        assertEquals(PanelPowerResult(false),backend.exchange(-1))
        assertEquals(2,helper.calls.size)
    }

    @Test fun deniedOffDoesNotDestroyTheConnectionNeededForRestore() {
        val helper=Helper();connect(helper)
        helper.response={it.writeNoException();it.writeInt(0);true}
        assertEquals(PanelPowerResult(false),backend.exchange(12))
        helper.response={it.writeNoException();it.writeInt(1);true}
        assertEquals(PanelPowerResult(true),backend.exchange(null))
        assertEquals(listOf(12,null),helper.calls)
    }

    @Test fun incompleteExtendedInvalidOrExceptionalRepliesNeverConfirmPower() {
        val helper=Helper();connect(helper)
        val invalid=listOf<(Parcel)->Boolean>(
            {false},
            {true},
            {it.writeNoException();true},
            {it.writeNoException();it.writeInt(2);true},
            {it.writeNoException();it.writeInt(1);it.writeInt(42);true},
            {it.writeNoException();it.writeByteArray(ByteArray(1024));true},
            {it.writeException(SecurityException("Caller rejected"));true},
            {throw DeadObjectException()}
        )
        for(response in invalid) {
            helper.response=response
            assertEquals(PanelPowerResult(false),backend.exchange(null))
            assertEquals(PanelPowerResult(false),backend.exchange(12))
        }
    }
}
