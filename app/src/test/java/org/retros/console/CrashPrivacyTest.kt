package org.retros.console
import org.junit.Test
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.retros.console.device.CrashJournal
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28],application=android.app.Application::class)
class CrashPrivacyTest {
    @Test fun diagnosticExcludesExceptionMessagesPathsAndExternalFrames() {
        val error=IllegalStateException("password=private /storage/games/private.nes")
        error.stackTrace=arrayOf(StackTraceElement("org.retros.console.library.Scanner","scan","private.nes",42),StackTraceElement("provider.private.user","password","private-path",2))
        val report=CrashJournal.summarize(error).toString()
        assertFalse(report.contains("password"));assertFalse(report.contains("private"));assertFalse(report.contains("/storage"))
        assertTrue(report.contains("org.retros.console.library.Scanner"));assertTrue(report.contains("42"))
    }
}
