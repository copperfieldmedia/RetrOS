package org.retros.console.emulation.runtime

import org.junit.Assert.*
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],application=android.app.Application::class)
class StateGalleryTest {
    @get:Rule val temp=TemporaryFolder()
    private fun store(version: String="1")=SessionStorage(temp.root,"game","sameboy",version,"arm64-v8a","a".repeat(40),digest(byteArrayOf(1)))
    @Test fun multipleStatesRetainNamesBuildsAndIndependentPayloads() {
        store().saveState(0,byteArrayOf(2),intArrayOf(),"First checkpoint")
        store().saveState(4,byteArrayOf(3),intArrayOf(),"Boss")
        store("2").saveState(0,byteArrayOf(4),intArrayOf(),"New build")
        val states=StateGallery.list(temp.root,"game")
        assertEquals(3,states.size);assertEquals(3,states.map {it.identity}.distinct().size)
        assertEquals(setOf("First checkpoint","Boss","New build"),states.map {it.title}.toSet())
        assertArrayEquals(byteArrayOf(2),store().read("state",0)!!.bytes)
        assertTrue(StateGallery.list(temp.root,"other-game").isEmpty())
    }
    @Test fun interruptedPreviewCommitCannotShowAnOlderStatesThumbnailOrName() {
        val s=store();s.saveState(0,byteArrayOf(2),intArrayOf(),"Old position")
        val entry=StateGallery.list(temp.root,"game").single()
        val h=StateGallery.header(entry.file)
        val image=File(entry.file.parentFile,"preview-${h.getString("sha256")}.png").apply {writeBytes(byteArrayOf(1))}
        val meta=org.json.JSONObject(File(entry.file.path+".json").readText()).put("preview",image.name)
        File(entry.file.path+".json").writeText(meta.toString())
        assertNotNull(StateGallery.list(temp.root,"game").single().preview)
        s.write("state",byteArrayOf(9),0) // state commit succeeded; metadata commit interrupted
        val replaced=StateGallery.list(temp.root,"game").single()
        assertNull(replaced.preview);assertEquals("State 1",replaced.title)
        assertArrayEquals(byteArrayOf(9),s.read("state",0)!!.bytes)
    }
    @Test fun renameAndDeleteNeverTouchBatteryOrAnotherSlot() {
        val s=store();s.write("ram",byteArrayOf(5));s.saveState(0,byteArrayOf(2),intArrayOf(),"One");s.saveState(1,byteArrayOf(3),intArrayOf(),"Two")
        StateGallery.rename(StateGallery.list(temp.root,"game").first {it.slot==0},"Renamed")
        assertEquals("Renamed",StateGallery.list(temp.root,"game").first {it.slot==0}.title)
        StateGallery.delete(StateGallery.list(temp.root,"game").first {it.slot==0})
        assertNull(s.read("state",0));assertArrayEquals(byteArrayOf(3),s.read("state",1)!!.bytes);assertArrayEquals(byteArrayOf(5),s.read("ram")!!.bytes)
    }
    @Test fun resumeSnapshotDoesNotOverwriteManualSlots() {
        val s=store();s.saveState(0,byteArrayOf(2),intArrayOf(),"Manual")
        s.saveState(StateGallery.RESUME_SLOT,byteArrayOf(3),intArrayOf(),"Resume")
        s.saveState(StateGallery.RESUME_SLOT,byteArrayOf(4),intArrayOf(),"Resume")
        assertEquals(2,StateGallery.list(temp.root,"game").size)
        assertArrayEquals(byteArrayOf(2),s.read("state",0)!!.bytes)
        assertArrayEquals(byteArrayOf(4),s.read("state",99)!!.bytes)
        assertThrows(IllegalArgumentException::class.java){s.write("state",byteArrayOf(4),100)}
    }
    @Test fun importedOldStatesRemainVisibleWithoutInventedPreviews() {
        val s=store();s.write("state",byteArrayOf(6),8)
        val state=StateGallery.list(temp.root,"game").single()
        assertEquals("State 9",state.title);assertNull(state.preview)
        val request=org.json.JSONObject(state.request())
        assertEquals(8,request.getInt("slot"));assertEquals(s.contentHash,request.getString("content"))
    }
    @Test fun missingPrimaryStillOffersTheRecoverablePreviousState() {
        val s=store();s.saveState(3,byteArrayOf(1),intArrayOf(),"Earlier")
        s.saveState(3,byteArrayOf(2),intArrayOf(),"Later")
        val file=StateGallery.list(temp.root,"game").single().file
        assertTrue(file.delete())
        val recovered=StateGallery.list(temp.root,"game").single()
        assertEquals(3,recovered.slot);assertTrue(s.read("state",3)!!.fromBackup)
        assertArrayEquals(byteArrayOf(1),s.read("state",3)!!.bytes)
        StateGallery.rename(recovered,"Recovered position")
        assertEquals("Recovered position",StateGallery.list(temp.root,"game").single().title)
        StateGallery.delete(recovered);assertTrue(StateGallery.list(temp.root,"game").isEmpty())
    }
}
