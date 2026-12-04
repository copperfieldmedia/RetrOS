package org.retros.console.emulation.runtime

import org.junit.Assert.*
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.io.IOException
import java.nio.ByteBuffer
import android.util.AtomicFile

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],application=android.app.Application::class)
class SessionStorageTest {
    @get:Rule val folder=TemporaryFolder()
    private val romHash=digest(byteArrayOf(1,2,3,4))
    private fun portable(game: String,core: String="sameboy",version: String="1.0.5",abi: String="arm64-v8a",
        commit: String="a".repeat(40),content: String=romHash,root: File=folder.root)=
        SessionStorage(root,game,core,version,abi,commit,content)
    private fun diskSnapshot(directory: File)=directory.walkTopDown().filter {it.isFile}
        .associate {it.relativeTo(directory).invariantSeparatorsPath to digest(it.readBytes())}
    private fun assertBattery(store: SessionStorage,ram: ByteArray,rtc: ByteArray) {
        assertArrayEquals(ram,store.read("ram")!!.bytes)
        assertArrayEquals(rtc,store.read("rtc")!!.bytes)
    }
    @Test fun corruptedPrimaryRecoversPriorStateWithoutOverwritingIt() {
        val store=SessionStorage(folder.root,"game","sameboy","1.0.5")
        val first=ByteArray(1024){it.toByte()};val next=ByteArray(1024){(it+1).toByte()}
        store.write("state",first,2);store.write("state",next,2)
        val primary=store.directory.walkTopDown().first {it.name=="state-2.rsave"}
        primary.writeBytes(byteArrayOf(1,2,3))
        val restored=store.read("state",2)!!
        assertTrue(restored.fromBackup);assertArrayEquals(first,restored.bytes)
        store.write("state",next,2)
        primary.writeBytes(byteArrayOf(0))
        assertArrayEquals(first,store.read("state",2)!!.bytes)
    }
    @Test fun importsVerifyGameCoreVersionAndChecksumBeforeChangingSave() {
        val store=SessionStorage(folder.root,"a","sameboy","1.0.5")
        store.write("state",byteArrayOf(4,5,6))
        val good=store.export("state")
        val otherGame=SessionStorage(folder.root,"b","sameboy","1.0.5")
        val otherVersion=SessionStorage(folder.root,"a","sameboy","1.0.4")
        assertThrows(IllegalArgumentException::class.java){otherGame.import("state",good)}
        assertThrows(IllegalArgumentException::class.java){otherVersion.import("state",good)}
        val corrupt=good.copyOf().also {it[it.lastIndex]=(it.last()+1).toByte()}
        assertThrows(IllegalArgumentException::class.java){store.import("state",corrupt)}
        assertArrayEquals(byteArrayOf(4,5,6),store.read("state")!!.bytes)
        assertNull(otherGame.read("state"));assertNull(otherVersion.read("state"))
        val foreignAbi=SessionStorage(folder.root,"a","sameboy","1.0.5","different-abi")
        assertThrows(IllegalArgumentException::class.java){foreignAbi.import("state",good)}
    }
    @Test fun sramSurvivesVersionChangeWhileStatesStaySeparate() {
        val first=SessionStorage(folder.root,"a","sameboy","1.0.4")
        first.write("ram",byteArrayOf(7,8));first.write("state",byteArrayOf(1,2))
        val updated=SessionStorage(folder.root,"a","sameboy","1.0.5")
        assertArrayEquals(byteArrayOf(7,8),updated.read("ram")!!.bytes)
        assertNull(updated.read("state"));assertTrue(first.stateExists(0))
        assertThrows(IllegalArgumentException::class.java){updated.write("state",byteArrayOf(),0)}
    }
    @Test fun stagingReaderEnforcesExactByteBound() {
        assertArrayEquals(byteArrayOf(1,2),NativeContent.readBounded(byteArrayOf(1,2).inputStream(),2))
        assertThrows(IllegalArgumentException::class.java){NativeContent.readBounded(byteArrayOf(1,2,3).inputStream(),2)}
    }
    @Test fun replacedRomKeepsOldSavesButCannotApplyThemToDifferentContent() {
        val original=SessionStorage(folder.root,"same-library-id","sameboy","1.0.5",contentHash=digest(byteArrayOf(1)))
        original.write("ram",byteArrayOf(8,9));original.write("state",byteArrayOf(3,4))
        val replacement=SessionStorage(folder.root,"same-library-id","sameboy","1.0.5",contentHash=digest(byteArrayOf(2)))
        assertNull(replacement.read("ram"));assertNull(replacement.read("state"))
        assertThrows(IllegalArgumentException::class.java){replacement.import("state",original.export("state"))}
        assertThrows(IllegalArgumentException::class.java){replacement.import("ram",original.export("ram"))}
        assertArrayEquals(byteArrayOf(8,9),original.read("ram")!!.bytes)
        assertArrayEquals(byteArrayOf(3,4),original.read("state")!!.bytes)
    }

    @Test fun explicitStateImportRebindsSameRomToANewLibraryIdAndKeepsPriorCopy() {
        val old=portable("before-reinstall")
        val current=portable("new-library-uuid")
        old.write("state",byteArrayOf(1,3,5),4)
        current.write("state",byteArrayOf(9,8,7),4)
        current.import("state",old.export("state",4),4)
        assertArrayEquals(byteArrayOf(1,3,5),current.read("state",4)!!.bytes)
        assertArrayEquals(byteArrayOf(1,3,5),old.read("state",4)!!.bytes)
        val primary=current.directory.walkTopDown().first {it.name=="state-4.rsave"}
        primary.writeBytes(byteArrayOf(0))
        assertTrue(current.read("state",4)!!.fromBackup)
        assertArrayEquals(byteArrayOf(9,8,7),current.read("state",4)!!.bytes)
    }

    @Test fun stateRebindingStillRequiresExactCoreVersionCommitAndAbi() {
        val original=portable("old")
        original.write("state",byteArrayOf(1,2))
        val backup=original.export("state")
        for(other in listOf(portable("new-core",core="mgba"),portable("new-version",version="1.0.6"),
            portable("new-commit",commit="b".repeat(40)),portable("new-abi",abi="x86_64"),
            portable("new-rom",content=digest(byteArrayOf(9))))) {
            assertThrows(IllegalArgumentException::class.java){other.import("state",backup)}
            assertNull(other.read("state"))
        }
    }

    @Test fun internalReadsNeverRebindForeignLocalGameIdentity() {
        val original=portable("original")
        original.write("state",byteArrayOf(1,2))
        original.commitBattery(mapOf("ram" to byteArrayOf(3,4),"rtc" to byteArrayOf(5,6)))
        val foreign=portable("foreign-copy")
        val sourceState=original.directory.walkTopDown().first {it.name=="state-0.rsave"}
        val targetState=File(foreign.directory,sourceState.relativeTo(original.directory).path)
        targetState.parentFile!!.mkdirs();targetState.writeBytes(original.export("state"))
        File(foreign.directory,"battery.rsave").writeBytes(original.exportBattery())
        assertThrows(IOException::class.java){foreign.read("state")}
        assertThrows(IOException::class.java){foreign.read("ram")}
        assertThrows(IOException::class.java){foreign.read("rtc")}
    }

    @Test fun batteryBundleRebindsVerifiedContentAcrossReinstallAndCoreUpdates() {
        val old=portable("old-id",version="1.0.4",abi="x86_64",commit="b".repeat(40))
        val ram=byteArrayOf(8,9,10);val rtc=byteArrayOf(21,22)
        old.commitBattery(mapOf("ram" to ram,"rtc" to rtc))
        val current=portable("new-id")
        val before=diskSnapshot(current.directory)
        val decoded=current.decodeBattery(old.exportBattery())
        assertEquals(setOf("ram","rtc"),decoded.keys)
        assertArrayEquals(ram,decoded["ram"])
        assertArrayEquals(rtc,decoded["rtc"])
        assertEquals(before,diskSnapshot(current.directory)) // Validation is storage-free.
        current.commitBattery(decoded)
        assertBattery(current,ram,rtc)
        val another=portable("third-id")
        another.importBattery(current.exportBattery())
        assertBattery(another,ram,rtc)
        assertBattery(old,ram,rtc)
    }

    @Test fun unknownContentHashDoesNotAllowPortableBatteryOrStateRebinding() {
        val old=SessionStorage(folder.root,"old","sameboy","1.0.5")
        val current=SessionStorage(folder.root,"new","sameboy","1.0.5")
        old.commitBattery(mapOf("ram" to byteArrayOf(1),"rtc" to byteArrayOf(2)))
        old.write("state",byteArrayOf(3))
        assertThrows(IllegalArgumentException::class.java){current.importBattery(old.exportBattery())}
        assertThrows(IllegalArgumentException::class.java){current.import("ram",old.export("ram"))}
        assertThrows(IllegalArgumentException::class.java){current.import("state",old.export("state"))}
        assertNull(current.read("ram"));assertNull(current.read("rtc"));assertNull(current.read("state"))
    }

    @Test fun anotherRomOrCoreCannotChangeEitherBatteryComponent() {
        val original=portable("source")
        original.commitBattery(mapOf("ram" to byteArrayOf(1,2),"rtc" to byteArrayOf(3,4)))
        for(current in listOf(portable("other-rom",content=digest(byteArrayOf(9))),portable("other-core",core="mgba"))) {
            current.commitBattery(mapOf("ram" to byteArrayOf(8),"rtc" to byteArrayOf(9)))
            val before=diskSnapshot(current.directory)
            assertThrows(IllegalArgumentException::class.java){current.importBattery(original.exportBattery())}
            assertEquals(before,diskSnapshot(current.directory))
            assertBattery(current,byteArrayOf(8),byteArrayOf(9))
        }
    }

    @Test fun corruptSecondBatteryPayloadCannotModifyFirstOrItsPreviousCopy() {
        val incoming=portable("source")
        incoming.commitBattery(mapOf("ram" to byteArrayOf(1,2),"rtc" to byteArrayOf(3,4)))
        val current=portable("destination")
        current.commitBattery(mapOf("ram" to byteArrayOf(7),"rtc" to byteArrayOf(8)))
        current.commitBattery(mapOf("ram" to byteArrayOf(9),"rtc" to byteArrayOf(10)))
        val before=diskSnapshot(current.directory)
        val corrupted=incoming.exportBattery().also {it[it.lastIndex]=(it.last()+1).toByte()}
        assertThrows(IllegalArgumentException::class.java){current.decodeBattery(corrupted)}
        assertThrows(IllegalArgumentException::class.java){current.importBattery(corrupted)}
        assertEquals(before,diskSnapshot(current.directory))
        assertBattery(current,byteArrayOf(9),byteArrayOf(10))
    }

    @Test fun corruptCanonicalPrimaryRecoversBothComponentsFromTheSamePriorSnapshot() {
        val current=portable("local")
        current.commitBattery(mapOf("ram" to byteArrayOf(1),"rtc" to byteArrayOf(2)))
        val incoming=portable("imported")
        incoming.commitBattery(mapOf("ram" to byteArrayOf(3),"rtc" to byteArrayOf(4)))
        current.importBattery(incoming.exportBattery())
        assertBattery(current,byteArrayOf(3),byteArrayOf(4))
        File(current.directory,"battery.rsave").writeBytes(byteArrayOf(0))
        assertBattery(current,byteArrayOf(1),byteArrayOf(2))
        assertTrue(current.read("ram")!!.fromBackup);assertTrue(current.read("rtc")!!.fromBackup)
        current.commitBattery(mapOf("ram" to byteArrayOf(5),"rtc" to byteArrayOf(6)))
        File(current.directory,"battery.rsave").writeBytes(byteArrayOf(0))
        assertBattery(current,byteArrayOf(1),byteArrayOf(2)) // Corrupt primary never replaced valid previous.
    }

    @Test fun singleRegionWritesPreserveTheOtherRegionAndSnapshotsReplaceTheWholePair() {
        val current=portable("local")
        current.write("ram",byteArrayOf(1))
        current.write("rtc",byteArrayOf(2))
        current.write("ram",byteArrayOf(3))
        assertBattery(current,byteArrayOf(3),byteArrayOf(2))
        current.write("rtc",byteArrayOf(4))
        assertBattery(current,byteArrayOf(3),byteArrayOf(4))
        current.commitBattery(mapOf("ram" to byteArrayOf(5)))
        assertArrayEquals(byteArrayOf(5),current.read("ram")!!.bytes)
        assertNull(current.read("rtc"))
        File(current.directory,"battery.rsave").writeBytes(byteArrayOf(0))
        assertBattery(current,byteArrayOf(3),byteArrayOf(4))
    }

    @Test fun legacyRamAndRtcMigrateWithoutDeletingTheirFilesOrLosingThePriorPair() {
        val source=portable("same-id",root=folder.newFolder())
        source.commitBattery(mapOf("ram" to byteArrayOf(1),"rtc" to byteArrayOf(2)))
        val current=portable("same-id")
        val legacyRam=File(current.directory,"ram.rsave").apply {writeBytes(source.export("ram"))}
        val legacyRtc=File(current.directory,"rtc.rsave").apply {writeBytes(source.export("rtc"))}
        val ramBytes=legacyRam.readBytes();val rtcBytes=legacyRtc.readBytes()
        assertBattery(current,byteArrayOf(1),byteArrayOf(2))
        current.write("ram",byteArrayOf(3))
        assertBattery(current,byteArrayOf(3),byteArrayOf(2))
        assertArrayEquals(ramBytes,legacyRam.readBytes());assertArrayEquals(rtcBytes,legacyRtc.readBytes())
        File(current.directory,"battery.rsave").writeBytes(byteArrayOf(0))
        assertBattery(current,byteArrayOf(1),byteArrayOf(2))
    }

    @Test fun interruptedAtomicPairWriteCannotExposeOnlyOneImportedRegion() {
        val current=portable("local")
        current.commitBattery(mapOf("ram" to byteArrayOf(1),"rtc" to byteArrayOf(2)))
        val incoming=portable("source")
        incoming.commitBattery(mapOf("ram" to byteArrayOf(3),"rtc" to byteArrayOf(4)))
        val encoded=incoming.exportBattery()
        // Simulate process death after part of the new AtomicFile is written, before finishWrite.
        val stream=AtomicFile(File(current.directory,"battery.rsave")).startWrite()
        stream.write(encoded,0,encoded.size/2);stream.fd.sync();stream.close()
        val reopened=portable("local")
        assertBattery(reopened,byteArrayOf(1),byteArrayOf(2))
    }

    @Test fun malformedBatteryContainersAreRejectedBeforeWritingAnything() {
        val source=portable("source")
        source.commitBattery(mapOf("ram" to byteArrayOf(1),"rtc" to byteArrayOf(2)))
        val good=source.exportBattery()
        val input=DataInputStream(ByteArrayInputStream(good))
        input.readInt();input.readInt();input.readUnsignedByte()
        val firstLength=input.readInt()
        val secondKindOffset=13+firstLength
        val malformed=listOf(
            good.copyOf().also {ByteBuffer.wrap(it).putInt(0,0)},
            good.copyOf().also {ByteBuffer.wrap(it).putInt(4,3)},
            good.copyOf().also {it[8]=7},
            good.copyOf().also {it[secondKindOffset]=0},
            good.copyOf().also {ByteBuffer.wrap(it).putInt(9,Int.MAX_VALUE)},
            good.copyOf().also {ByteBuffer.wrap(it).putInt(secondKindOffset+1,-1)},
            good.copyOf(good.size-1),
            good+byteArrayOf(0)
        )
        val current=portable("current")
        current.commitBattery(mapOf("ram" to byteArrayOf(8),"rtc" to byteArrayOf(9)))
        val before=diskSnapshot(current.directory)
        for(encoded in malformed) {
            assertThrows(IllegalArgumentException::class.java){current.importBattery(encoded)}
            assertEquals(before,diskSnapshot(current.directory))
        }
        for(payloads in listOf(emptyMap(),mapOf("state" to byteArrayOf(1)),mapOf("ram" to byteArrayOf()))) {
            assertThrows(IllegalArgumentException::class.java){current.commitBattery(payloads)}
            assertEquals(before,diskSnapshot(current.directory))
        }
    }

    @Test fun batteryPayloadAndEncodedLimitsRejectBeforeChangingExistingFiles() {
        val current=portable("local")
        current.commitBattery(mapOf("ram" to byteArrayOf(1),"rtc" to byteArrayOf(2)))
        val before=diskSnapshot(current.directory)
        val tooLargeForPair=ByteArray(SessionStorage.MAX_BYTES/2+1)
        assertThrows(IllegalArgumentException::class.java) {
            current.commitBattery(mapOf("ram" to tooLargeForPair,"rtc" to tooLargeForPair))
        }
        assertThrows(IllegalArgumentException::class.java) {
            current.importBattery(ByteArray(SessionStorage.MAX_BATTERY_BYTES+1))
        }
        assertEquals(before,diskSnapshot(current.directory))
        assertBattery(current,byteArrayOf(1),byteArrayOf(2))
    }
}
