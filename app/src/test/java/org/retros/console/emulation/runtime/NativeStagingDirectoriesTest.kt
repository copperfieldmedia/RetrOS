package org.retros.console.emulation.runtime

import java.io.File
import java.io.IOException
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class NativeStagingDirectoriesTest {
    @get:Rule val temporary=TemporaryFolder()
    private fun staged(folder: File,number: Int=1,suffix: String="gb")=
        File(folder,"${"a".repeat(24)}-$number.$suffix").apply {writeBytes(byteArrayOf(1,2,3))}

    @Test fun newOwnerReclaimsOnlyRecognizedOrphanFilesAndAtomicSidecars() {
        val cache=temporary.newFolder("cache")
        val folder=File(cache,"native-content").apply {mkdirs()}
        val abandoned=listOf(staged(folder),staged(folder,2,"gb.new"),staged(folder,3,"smd.bak"))
        val unrelated=File(folder,"keep.txt").apply {writeText("Keep this file")}
        val nested=File(folder,"nested").apply {mkdirs()}
        val nestedFile=staged(nested)
        val outside=File(cache,"source.gb").apply {writeBytes(byteArrayOf(7,8,9))}
        NativeStagingDirectories().use {owner ->
            assertEquals(folder.canonicalFile,owner.directory(cache,temporary.root))
            assertTrue(abandoned.none(File::exists))
            assertEquals("Keep this file",unrelated.readText())
            assertTrue(nestedFile.isFile)
            assertArrayEquals(byteArrayOf(7,8,9),outside.readBytes())
        }
    }

    @Test fun repeatedPreparationAndCompetingOwnerCannotDeleteActiveOrPendingCopies() {
        val cache=temporary.newFolder("cache")
        NativeStagingDirectories().use {owner ->
            val folder=owner.directory(cache,temporary.root)
            val active=staged(folder)
            val pending=staged(folder,2,"gb.new")
            assertEquals(folder,owner.directory(cache,temporary.root))
            NativeStagingDirectories().use {competing ->
                assertThrows(IOException::class.java) {competing.directory(cache,temporary.root)}
            }
            assertArrayEquals(byteArrayOf(1,2,3),active.readBytes())
            assertArrayEquals(byteArrayOf(1,2,3),pending.readBytes())
        }
    }

    @Test fun releasedProcessOwnershipAllowsNextOwnerToReclaimInterruptedSession() {
        val cache=temporary.newFolder("cache")
        lateinit var active: File
        lateinit var pending: File
        NativeStagingDirectories().use {oldProcess ->
            val folder=oldProcess.directory(cache,temporary.root)
            active=staged(folder)
            pending=staged(folder,2,"gb.new")
        } // Simulate OS releasing the process's locks without running session-file cleanup.
        assertTrue(active.exists())
        assertTrue(pending.exists())
        NativeStagingDirectories().use {newProcess ->
            val folder=newProcess.directory(cache,temporary.root)
            assertFalse(active.exists())
            assertFalse(pending.exists())
            val current=staged(folder,3)
            newProcess.directory(cache,temporary.root)
            assertTrue(current.exists())
        }
    }
}
