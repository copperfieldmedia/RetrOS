package org.retros.console

import android.content.Context
import android.graphics.Bitmap
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.json.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.retros.console.data.*
import org.retros.console.model.Game
import org.retros.console.online.ArtworkBackup
import java.io.*
import java.util.zip.*

@RunWith(RobolectricTestRunner::class) @Config(sdk=[35],manifest=Config.NONE,application=android.app.Application::class)
@org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
class ArtworkBackupTest {
    private lateinit var root: File
    private lateinit var db: RetrosDatabase
    private lateinit var repo: LibraryRepository
    private val game=Game("source","Example","gb",root="old",relativePath="gb/Example.gb",sha256="a".repeat(64),artworkCredit="ScreenScraper",description="Description")
    @Before fun setup(){val context=ApplicationProvider.getApplicationContext<Context>();root=File(context.cacheDir,"art-${System.nanoTime()}").apply {mkdirs()};db=Room.inMemoryDatabaseBuilder(context,RetrosDatabase::class.java).build();repo=LibraryRepository(db)}
    @After fun close(){db.close();root.deleteRecursively()}
    private fun image(): File {val dir=File(root,"source-art").apply {mkdirs()};return File(dir,"cover.image").also {file->val b=Bitmap.createBitmap(16,16,Bitmap.Config.ARGB_8888);b.eraseColor(android.graphics.Color.MAGENTA);file.outputStream().use {b.compress(Bitmap.CompressFormat.PNG,100,it)};b.recycle()}}
    private suspend fun backup(): ByteArray {val file=image();val out=ByteArrayOutputStream();ArtworkBackup.export(listOf(game.copy(artwork=file.path)),file.parentFile!!,out){};return out.toByteArray()}
    @Test fun portableArchiveRestoresArtworkCreditsAndDescriptionOnAnotherRoot()=runBlocking {
        val bytes=backup();val target=game.copy(id="destination",root="new",artworkCredit="",description="",favourite=true,playedMillis=4000)
        repo.importEntry(target)
        val result=ArtworkBackup.restore(bytes.inputStream(),File(root,"dest-art"),root,repo,false){}
        assertEquals(1,result.restored);val restored=repo.games.value.single();assertTrue(File(restored.artwork).isFile);assertEquals("ScreenScraper",restored.artworkCredit);assertEquals("Description",restored.description);assertTrue(restored.favourite);assertEquals(4000,restored.playedMillis)
        val again=ArtworkBackup.restore(bytes.inputStream(),File(root,"dest-art"),root,repo,false){};assertEquals(0,again.restored);assertEquals(1,again.kept)
    }
    @Test fun duplicateNamesAndConflictingKnownContentAreNeverGuessed() {
        val entry=ArtworkBackup.Entry("gb","Example.gb","","b".repeat(64),10,"","")
        assertTrue(ArtworkBackup.matches(entry,listOf(game.copy(relativePath="a/Example.gb"),game.copy(id="other",relativePath="b/Example.gb"))).isEmpty())
        assertTrue(ArtworkBackup.matches(entry.copy(content="c".repeat(64)),listOf(game)).isEmpty())
        assertEquals(listOf(game),ArtworkBackup.matches(entry,listOf(game)))
    }
    @Test fun crossDeviceImportFindsRenamedAndCompressedGamesAndKeepsDeviceHistory()=runBlocking {
        val bytes=backup()
        val target=game.copy(id="other-phone",root="content://usb/new-tree",relativePath="Nintendo Game Boy/Example (Europe) [!].zip",title="Example (Europe)",sha256="c".repeat(64),artworkCredit="",description="",favourite=true,playedMillis=9000)
        repo.importEntry(target)
        repo.importEntry(game.copy(id="sequel",title="Example 2",relativePath="Example 2.gb",sha256="d".repeat(64),artworkCredit=""))
        repo.importEntry(game.copy(id="different-system",systemId="gba",sha256="e".repeat(64),artworkCredit=""))
        val result=ArtworkBackup.restore(bytes.inputStream(),File(root,"portable-art"),root,repo,false){}
        assertEquals(1,result.restored)
        val received=repo.games.value.first {it.id==target.id};assertTrue(File(received.artwork).isFile);assertEquals(9000,received.playedMillis);assertTrue(received.favourite)
        assertTrue(repo.games.value.filter {it.id!=target.id}.all {it.artwork.isEmpty()})
    }
    @Test fun matchingContentWorksAcrossArbitraryNamesAndDuplicateCopies() {
        val entry=ArtworkBackup.Entry("gb","old-folder/Old.gb",game.sha256,"b".repeat(64),10,"","","Old")
        val copies=listOf(game.copy(id="one",title="Renamed",relativePath="USB/one.gb"),game.copy(id="two",title="Renamed again",relativePath="SD/two.gb"))
        assertEquals(copies,ArtworkBackup.matches(entry,copies))
    }
    @Test fun unavailableHistoryCannotStealArtworkFromAnInstalledEdition() {
        val entry=ArtworkBackup.Entry("gb","old-folder/Example.gb",game.sha256,"b".repeat(64),10,"","","Example")
        val absent=game.copy(id="unplugged",missing=true)
        val installed=game.copy(id="installed",relativePath="Nintendo Game Boy/Example.zip",sha256="c".repeat(64))
        assertEquals(listOf(installed),ArtworkBackup.matches(entry,listOf(absent,installed)))
        assertTrue(ArtworkBackup.matches(entry,listOf(absent)).isEmpty())
    }
    @Test fun titleFallbackNeverChoosesBetweenTwoLocalEditions() {
        val entry=ArtworkBackup.Entry("gb","old.zip","c".repeat(64),"b".repeat(64),10,"","","Example")
        val editions=listOf(game.copy(title="Example (USA)",relativePath="USA/Example.gb"),game.copy(id="eu",title="Example (Europe)",relativePath="EU/Example.gb",sha256="e".repeat(64)))
        assertTrue(ArtworkBackup.matches(entry,editions).isEmpty())
    }
    @Test fun conflictingCoversInOneArchiveAreNotResolvedByEntryOrder()=runBlocking {
        val first=image();val second=File(first.parentFile,"alternative.image")
        val bitmap=Bitmap.createBitmap(16,16,Bitmap.Config.ARGB_8888);bitmap.eraseColor(android.graphics.Color.GREEN)
        second.outputStream().use {bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()
        val out=ByteArrayOutputStream();ArtworkBackup.export(listOf(game.copy(artwork=first.path),game.copy(id="another-source",artwork=second.path)),first.parentFile!!,out){}
        repo.importEntry(game.copy(id="destination"))
        val result=ArtworkBackup.restore(out.toByteArray().inputStream(),File(root,"conflict-art"),root,repo,false){}
        assertEquals(0,result.restored);assertEquals(1,result.ambiguous);assertTrue(repo.games.value.single().artwork.isBlank())
    }
    @Test fun legacyVersionOneBackupsStillRestoreByRomHash()=runBlocking {
        val current=backup();val out=ByteArrayOutputStream()
        ZipInputStream(current.inputStream()).use {input->ZipOutputStream(out).use {zip->while(true){val item=input.nextEntry ?: break;var bytes=input.readBytes();if(item.name=="manifest.json"){val manifest=JSONObject(String(bytes)).put("version",1);manifest.remove("identityVersion");manifest.getJSONArray("games").getJSONObject(0).remove("title");bytes=manifest.toString().toByteArray()};zip.putNextEntry(ZipEntry(item.name));zip.write(bytes);zip.closeEntry()}}}
        repo.importEntry(game.copy(id="legacy-target",root="other",relativePath="renamed.gb"))
        assertEquals(1,ArtworkBackup.restore(out.toByteArray().inputStream(),File(root,"legacy-art"),root,repo,false){}.restored)
    }
    @Test fun unexpectedPathsAndCorruptImagesLeaveExistingCoversUntouched()=runBlocking {
        val bytes=backup();val original=image();repo.importEntry(game.copy(artwork=original.path))
        val entries=linkedMapOf<String,ByteArray>();ZipInputStream(bytes.inputStream()).use {zip->while(true){val e=zip.nextEntry ?: break;entries[e.name]=zip.readBytes()}}
        for(corrupt in listOf(false,true)) {
            val out=ByteArrayOutputStream();ZipOutputStream(out).use {zip->entries.forEach {(name,data)->zip.putNextEntry(ZipEntry(if(!corrupt && name.startsWith("images/"))"../escape" else name));zip.write(if(corrupt && name.startsWith("images/"))byteArrayOf(1,2,3) else data);zip.closeEntry()}}
            assertTrue(runCatching {ArtworkBackup.restore(out.toByteArray().inputStream(),File(root,"dest-art"),root,repo,true){}}.isFailure)
            assertEquals(original.path,repo.games.value.single().artwork);assertTrue(original.isFile)
        }
        assertFalse(File(root,"escape").exists())
    }
}
