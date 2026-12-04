package org.retros.console
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.room.Room
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.retros.console.data.*
import org.retros.console.model.Game

@RunWith(RobolectricTestRunner::class) @Config(sdk=[28],manifest=Config.NONE,application=android.app.Application::class)
class LibraryRepositoryTest {
    private lateinit var db: RetrosDatabase;private lateinit var repo: LibraryRepository
    @Before fun setup() { db=Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(),RetrosDatabase::class.java).allowMainThreadQueries().build();repo=LibraryRepository(db) }
    @After fun close() {db.close()}
    private fun game(id: String,path: String,hash: String="same")=Game(id,path,"snes",uri="content://test/$path",root="root",relativePath=path,sha256=hash)
    @Test fun renamePreservesFavouriteAndOldPathCanBeReused()=runBlocking {
        repo.commitScan("root",listOf(game("initial","A")));repo.update("initial") {it.copy(favourite=true)}
        repo.commitScan("root",listOf(game("renamed","B")))
        assertEquals("initial",repo.games.value.single().id);assertTrue(repo.games.value.single().favourite)
        repo.commitScan("root",listOf(game("fresh-a","A","different"),game("fresh-b","B")))
        assertEquals(2,repo.games.value.size);assertEquals(2,repo.games.value.map {it.id}.toSet().size);assertTrue(repo.games.value.first {it.relativePath=="B"}.favourite)
    }
    @Test fun missingFilesRecoverAndOtherRootsSurvive()=runBlocking {
        repo.commitScan("root",listOf(game("a","A")));repo.commitScan("other",listOf(game("b","B").copy(root="other")))
        repo.commitScan("root",emptyList());assertTrue(repo.games.value.first {it.id=="a"}.missing);assertFalse(repo.games.value.first {it.id=="b"}.missing)
        repo.commitScan("root",listOf(game("fresh","A")));assertFalse(repo.games.value.first {it.id=="a"}.missing)
    }
    @Test fun duplicateContentDoesNotCollapseDistinctEntries()=runBlocking {repo.commitScan("root",listOf(game("a","A"),game("b","B")));assertEquals(2,repo.games.value.size)}
    @Test fun identifyingAnExistingDingooArchivePreservesHistoryAndRefreshesItsProviderAndAchievementIdentity()=runBlocking {
        val old = game("kept", "cps2/Dimahoo.7z").copy(systemId="arcade", providerId="native:mame",
            artwork="cover", favourite=true, playedMillis=1234, raHash="old", raGameId=99)
        repo.commitScan("root", listOf(old))
        repo.commitScan("root", listOf(old.copy(id="new", contentFormat="cp2", raHash="")))
        val result = repo.games.value.single()
        assertEquals("kept", result.id); assertEquals("cover", result.artwork); assertTrue(result.favourite)
        assertEquals(1234L, result.playedMillis); assertEquals("", result.providerId)
        assertEquals("", result.raHash); assertEquals(0, result.raGameId)
    }
    @Test fun folderCorrectionPreservesMetadataAndRemovesPreviouslyIndexedBios()=runBlocking {
        repo.commitScan("root",listOf(game("keep","psp/Game.iso").copy(systemId="unknown",artwork="cover",favourite=true,lastPlayed=42),game("bios","ps2_bios/Firmware.bin")))
        repo.commitScan("root",listOf(game("new","psp/Game.iso").copy(systemId="psp")))
        val current=repo.games.value.single();assertEquals("keep",current.id);assertEquals("psp",current.systemId);assertEquals("cover",current.artwork);assertTrue(current.favourite);assertEquals(42,current.lastPlayed)
        repo.update(current.id){it.copy(systemId="ps2",systemOverride=true)}
        repo.commitScan("root",listOf(game("other","psp/Game.iso").copy(systemId="psp")));assertEquals("ps2",repo.games.value.single().systemId)
    }
    @Test fun equivalentTreeRegrantKeepsGameIdentityAndMetadata()=runBlocking {
        val authority="com.android.externalstorage.documents"
        val parent=android.provider.DocumentsContract.buildTreeDocumentUri(authority,"primary:Documents")
        val old=android.provider.DocumentsContract.buildDocumentUriUsingTree(parent,"primary:Documents/RetrOS/ROMs")
        val fresh=android.provider.DocumentsContract.buildTreeDocumentUri(authority,"primary:Documents/RetrOS/ROMs")
        assertTrue(org.retros.console.library.RomFolders.sameLocation(old,fresh))
        val uri=android.provider.DocumentsContract.buildDocumentUriUsingTree(parent,"primary:Documents/RetrOS/ROMs/psp/Game.iso")
        repo.importEntry(game("kept","psp/Game.iso").copy(root=old.toString(),uri=uri.toString(),artwork="cover",favourite=true))
        repo.regrantRoot(old.toString(),fresh.toString())
        val current=repo.games.value.single();assertEquals("kept",current.id);assertEquals("cover",current.artwork);assertTrue(current.favourite);assertEquals(fresh.toString(),current.root)
        assertEquals("primary:Documents/RetrOS/ROMs",android.provider.DocumentsContract.getTreeDocumentId(android.net.Uri.parse(current.uri)))
        assertEquals("primary:Documents/RetrOS/ROMs/psp/Game.iso",android.provider.DocumentsContract.getDocumentId(android.net.Uri.parse(current.uri)))
    }
}
