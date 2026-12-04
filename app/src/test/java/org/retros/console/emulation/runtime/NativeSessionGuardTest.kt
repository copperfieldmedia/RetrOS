package org.retros.console.emulation.runtime

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],application=android.app.Application::class)
class NativeSessionGuardTest {
    @get:Rule val root=TemporaryFolder()
    @Test fun twoAbandonedCoreSessionsBlockUntilExplicitRetry() {
        var time=1000L
        fun guard()=NativeSessionGuard(root.root,"sameboy"){time}
        assertTrue(guard().begin());time+=1000
        assertTrue(guard().begin());time+=1000
        assertFalse(guard().begin())
        // Reading from a healthy frontend never touches the independent journal.
        assertFalse(guard().begin())
        guard().retry();assertTrue(guard().begin())
        guard().complete();assertTrue(guard().begin())
    }
    @Test fun normalPauseCompletionAndOldFailuresDoNotBecomeCrashLoops() {
        var time=1000L
        fun guard()=NativeSessionGuard(root.root,"sameboy"){time}
        repeat(5){val session=guard();assertTrue(session.begin());session.complete();time+=1000}
        assertTrue(guard().begin());time+=121000
        assertTrue(guard().begin())
        val different=NativeSessionGuard(root.root,"mgba"){time};assertTrue(different.begin())
    }
}
