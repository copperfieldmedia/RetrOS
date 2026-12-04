package org.retros.console.emulation.runtime
import org.junit.Assert.*
import org.junit.Test

class NativeUiAttachmentTest {
    @Test fun oldActivityDeferredFocusReportCannotReplaceTheNewActivityObservation() {
        val owner=NativeUiAttachment();val old=owner.attach()
        var observedDisplay=9
        val deferredOldCallback={if(owner.owns(old))observedDisplay=-1}
        val replacement=owner.attach()
        if(owner.owns(replacement))observedDisplay=12
        deferredOldCallback()
        assertEquals(12,observedDisplay);assertFalse(owner.owns(old));assertTrue(owner.owns(replacement))
    }
}
