package org.retros.console.emulation.runtime

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.nio.file.Files

class NativeDiscContentTest {
    @Test fun gdiPreservesQuotedTrackNamesAndRejectsAmbiguousOrEscapingDescriptors() {
        val valid="2\n1 0 4 2352 \"Track One.bin\" 0\n2 45000 0 2352 audio/track02.raw 0\n"
        assertEquals(listOf("Track One.bin","audio/track02.raw"),NativeDiscContent.gdiReferences(valid).map {it.path})
        for(invalid in listOf(valid.replace("2\n1","3\n1"),valid.replace("2 45000","1 45000"),valid.replace("audio/track02.raw","../private.bin"),valid.replace("audio/track02.raw","/private.bin"),valid.replace("audio/track02.raw","C:/private.bin"),valid.replace("2352","17"),valid.replace("audio/track02.raw","secret.apk"))) {
            assertThrows(IllegalArgumentException::class.java){NativeDiscContent.gdiReferences(invalid)}
        }
    }
    @Test fun cuePreservesTrackNamesAndAllowsSafeSubfolders() {
        val text="FILE \"Track One.bin\" BINARY\n TRACK 01 MODE2/2352\nFILE audio/02.wav WAVE\n TRACK 02 AUDIO\n"
        assertEquals(listOf("Track One.bin","audio/02.wav"),NativeDiscContent.cueReferences(text).map {it.path})
    }
    @Test fun cueRejectsTraversalAbsolutePathsAndUnparsedFileCommands() {
        for(name in listOf("../save.bin","/private.bin","C:/private.bin","sub/../private.bin"))assertThrows(IllegalArgumentException::class.java){NativeDiscContent.cueReferences("FILE \"$name\" BINARY")}
        assertThrows(IllegalArgumentException::class.java){NativeDiscContent.cueReferences("FILE \"valid.bin\" BINARY\nFILE \"broken\"")}
    }
    @Test fun streamedCopyHashesExactlyAndEnforcesTotalLimit() {
        val folder=Files.createTempDirectory("retros-disc-test").toFile()
        try {
            val data=ByteArray(600000){(it%251).toByte()}
            val file=java.io.File(folder,"disc.bin")
            val result=NativeDiscContent.copy(ByteArrayInputStream(data),file,data.size.toLong())
            assertEquals(data.size.toLong(),result.first);assertEquals(digest(data),result.second);assertArrayEquals(data,file.readBytes())
            assertThrows(IllegalArgumentException::class.java){NativeDiscContent.copy(ByteArrayInputStream(data),file,1000)}
            assertThrows(IllegalArgumentException::class.java){NativeDiscContent.copy(ByteArrayInputStream(byteArrayOf()),file)}
        }finally{folder.listFiles()?.forEach {it.delete()};folder.delete()}
    }
}
