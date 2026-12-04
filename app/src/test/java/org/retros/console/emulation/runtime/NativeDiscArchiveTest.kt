package org.retros.console.emulation.runtime

import org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry
import org.apache.commons.compress.archivers.sevenz.SevenZOutputFile
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class NativeDiscArchiveTest {
    private val allowed=setOf("cue","chd","bin","img","iso","pbp","exe")
    private fun zip(vararg entries: Pair<String,ByteArray>): ByteArray=ByteArrayOutputStream().also {out->
        ZipOutputStream(out).use {z->entries.forEach {(name,bytes)->z.putNextEntry(ZipEntry(name));z.write(bytes);z.closeEntry()}}
    }.toByteArray()
    private fun folder(block: (File)->Unit) {
        val root=Files.createTempDirectory("retros-disc-archive-test").toFile()
        try{block(root)}finally{root.listFiles()?.forEach {assertTrue(it.isFile);it.delete()};root.delete()}
    }
    private fun unpack(bytes: ByteArray,dir: File,limit: Long=1024*1024)=NativeDiscArchive.unpack(ByteArrayInputStream(bytes),"zip",allowed,dir,limit)

    @Test fun singleImageHasUncompressedIdentityAndDoesNotUseArchivePaths()=folder {dir->
        val payload=ByteArray(2000){it.toByte()}
        val result=unpack(zip("game/Disc.IMG" to payload,"cover.jpg" to byteArrayOf(1)),dir)
        assertEquals("game.img",File(result.path).name)
        assertArrayEquals(payload,File(result.path).readBytes())
        assertEquals(digest(payload),result.sha256)
        assertTrue(result.bytes.isEmpty());assertTrue(dir.listFiles()!!.all {it.isFile})
    }
    @Test fun nestedCueCopiesAllTracksAndSbiAndRetainsLooseDiscHash()=folder {dir->
        val cue="FILE \"Track One.bin\" BINARY\n TRACK 01 MODE2/2352\nFILE audio/02.bin BINARY\n TRACK 02 AUDIO\n"
        val first=byteArrayOf(1,2,3);val second=byteArrayOf(4,5,6);val sbi="SBI\u0000".toByteArray()
        val result=unpack(zip("Disc/game.cue" to cue.toByteArray(),"Disc/Track One.bin" to first,"Disc/audio/02.bin" to second,"Disc/GAME.SBI" to sbi),dir)
        val staged=File(result.path).readText()
        val refs=NativeDiscContent.cueReferences(staged)
        assertArrayEquals(first,File(dir,refs[0].path).readBytes())
        assertArrayEquals(second,File(dir,refs[1].path).readBytes())
        assertArrayEquals(sbi,File(dir,"game.sbi").readBytes())
        assertEquals(digest((cue+"\nTrack One.bin:"+digest(first)+"\naudio/02.bin:"+digest(second)).toByteArray()),result.sha256)
    }
    @Test fun zipRejectsTraversalDuplicatesMissingTracksAndAmbiguousDiscs() {
        val one=byteArrayOf(1)
        val cue="FILE \"missing.bin\" BINARY\n TRACK 01 MODE2/2352\n".toByteArray()
        for(entries in listOf(arrayOf("../escape.img" to one),arrayOf("/escape.img" to one),arrayOf("C:\\escape.img" to one),
            arrayOf("game.img" to one,"GAME.IMG" to one),arrayOf("one.img" to one,"two.img" to one),arrayOf("game.cue" to cue)))folder {dir->
            assertThrows(IllegalArgumentException::class.java) {unpack(zip(*entries),dir)}
        }
    }
    @Test fun expandedLimitCountsIgnoredFilesToo()=folder {dir->
        assertThrows(IllegalArgumentException::class.java) {unpack(zip("cover.jpg" to ByteArray(100),"game.img" to ByteArray(100)),dir,150)}
    }
    @Test fun tooManyEntriesAreRejected()=folder {dir->
        assertThrows(IllegalArgumentException::class.java) {unpack(zip(*(1..257).map {"$it.txt" to byteArrayOf(1)}.toTypedArray()),dir)}
    }
    @Test fun sevenZipExtractsAnImageWithoutKeepingCompressedCopy()=folder {dir->
        val payload=ByteArray(4000){(it%251).toByte()}
        val archive=File(dir,"fixture.7z")
        SevenZOutputFile(archive).use {seven->
            val item=SevenZArchiveEntry().apply {name="Nested/Medievil.img";size=payload.size.toLong()}
            seven.putArchiveEntry(item);seven.write(payload);seven.closeArchiveEntry()
        }
        val result=archive.inputStream().use {NativeDiscArchive.unpack(it,"7z",allowed,dir,1024*1024)}
        assertEquals(digest(payload),result.sha256);assertArrayEquals(payload,File(result.path).readBytes())
        assertFalse(File(dir,"source.7z").exists())
    }
}
