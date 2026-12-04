package org.retros.console

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.PackageManager
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.database.AbstractCursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.CancellationSignal
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsProvider
import androidx.room.Room
import androidx.documentfile.provider.DocumentFile
import androidx.test.core.app.ApplicationProvider
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.io.InputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.async
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.retros.console.data.LibraryRepository
import org.retros.console.data.RetrosDatabase
import org.retros.console.library.SafScanner
import org.retros.console.library.RomFolders
import org.retros.console.library.RomFolderCatalog
import org.retros.console.model.LibraryFolder
import org.retros.console.model.ScanProgress
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver

/** Synthetic bytes exercise SAF and scanner behaviour; none of these fixtures are game ROMs. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE, application = Application::class)
class SafScannerTest {
    private lateinit var context: PermissionContext
    private lateinit var provider: FixtureDocumentsProvider
    private lateinit var database: RetrosDatabase
    private lateinit var repository: LibraryRepository
    private lateinit var scanner: SafScanner
    private lateinit var scope: CoroutineScope
    private val tree = DocumentsContract.buildTreeDocumentUri(AUTHORITY, ROOT)
    private val folder get() = LibraryFolder(tree.toString(), "Synthetic fixtures")

    @Before fun prepare() {
        context = PermissionContext(ApplicationProvider.getApplicationContext())
        provider = FixtureDocumentsProvider(File(context.cacheDir, "saf-fixtures").apply { mkdirs() })
        val providerInfo = ProviderInfo().apply {
            authority = AUTHORITY
            exported = true
            grantUriPermissions = true
            readPermission = Manifest.permission.MANAGE_DOCUMENTS
            writePermission = Manifest.permission.MANAGE_DOCUMENTS
        }
        provider.attachInfo(context, providerInfo)
        // Robolectric calls the provider's old query overload directly. Real API 26+
        // ContentResolver converts it to Bundle query arguments before binder dispatch.
        ShadowContentResolver.registerProviderInternal(AUTHORITY, LegacyQueryBridge(provider).apply { attachInfo(context, providerInfo) })
        database = Room.inMemoryDatabaseBuilder(context, RetrosDatabase::class.java)
            .allowMainThreadQueries().build()
        repository = LibraryRepository(database)
        scanner = SafScanner(context, repository)
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val rootDocument = DocumentFile.fromTreeUri(context, tree)!!
        context.contentResolver.query(rootDocument.uri, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID), null, null, null).use {
            assertNotNull("Fixture root query must return a cursor", it)
            assertEquals("Fixture root query must contain one row", 1, it!!.count)
        }
        assertTrue("Fixture root must exist", rootDocument.exists())
        assertTrue("Fixture root must be readable", rootDocument.canRead())
    }

    @Test fun publicScrapeBackupRestoresEachGuideAndKeepsAnExistingManual()=runBlocking {
        provider.writable=true
        val base="n64/Fixture"
        provider.file("$base.v64","fixture rom")
        val guide1="n64/guides/Fixture--Map-guide.html"
        val guide2="n64/guides/Fixture--Items-guide.html"
        val manual="n64/manuals/Fixture-manual.pdf"
        provider.file(guide1,"map");provider.file(guide2,"items");provider.file(manual,"user manual")
        val bundle="n64/guides/Fixture/index.html";val sidecar="n64/guides/Fixture/images/diagram.png"
        provider.file(bundle,"bundle");provider.file(sidecar,"diagram")
        scan()
        val data=java.io.ByteArrayOutputStream()
        val backup=org.retros.console.online.CollectionBackup
        assertEquals(5,backup.export(context,repository,"scrapes",data))
        provider.deleteDocument("$ROOT/$guide1");provider.deleteDocument("$ROOT/$guide2");provider.deleteDocument("$ROOT/$bundle");provider.deleteDocument("$ROOT/$sidecar");scan()
        val result=backup.restore(context,repository,"scrapes",data.toByteArray().inputStream())
        assertTrue(result,result.contains("4 restored"));assertEquals("diagram",provider.contents(sidecar));assertEquals("bundle",provider.contents(bundle));assertEquals("map",provider.contents(guide1));assertEquals("items",provider.contents(guide2));assertEquals("user manual",provider.contents(manual))
        scan()
        assertEquals(5,org.retros.console.library.GameMedia.decode(repository.games.value.single{!it.missing}.media).size)
    }

    @Test fun regionSpecificManualsVideoAndBoxesRemainAttachedAcrossScans()=runBlocking {
        val name="F-Zero X (U) [!]"
        provider.file("n64/$name.v64","US cartridge")
        provider.file("n64/F-Zero X (J).v64","JP cartridge")
        provider.file("n64/images/$name-boxback.png","image")
        provider.file("n64/manuals/$name-manual.pdf","manual")
        provider.file("n64/videos/$name-video.mp4","movie")
        provider.file("n64/guides/$name--Track notes-guide.html","guide")
        provider.file("n64/images/accidental.v64","never a cartridge")
        scan()
        val rows=repository.games.value.filterNot {it.missing}
        assertEquals(2,rows.size)
        val us=rows.single {it.relativePath.endsWith("$name.v64")}
        fun kinds()=org.retros.console.library.GameMedia.decode(repository.games.value.single {it.id==us.id}.media).map {it.kind}.toSet()
        assertEquals(setOf("video","manual","guide","boxback"),kinds())
        assertEquals("",rows.single {it.id!=us.id}.media)
        provider.writable=true;provider.deleteDocument("$ROOT/n64/videos/$name-video.mp4")
        scan()
        assertEquals(setOf("manual","guide","boxback"),kinds())
    }

    @After fun close() {
        runBlocking { scope.coroutineContext[Job]?.cancelAndJoin() }
        database.close()
    }

    private suspend fun scan(selectedFolder: LibraryFolder = folder): ScanProgress {
        return withTimeout(10_000) {
            // The previous completion state remains visible until the next IO
            // job starts. Join fixture-owned scan jobs rather than accepting
            // that stale state as proof that a rescan has completed.
            scope.coroutineContext[Job]!!.children.toList().forEach { it.join() }
            scanner.start(scope, listOf(selectedFolder))
            scope.coroutineContext[Job]!!.children.toList().forEach { it.join() }
            scanner.progress.value.also {
                assertFalse("The requested scan must finish",it.running)
                assertNotEquals("Ready",it.message)
            }
        }
    }

    private fun documentUri(path: String): Uri =
        DocumentsContract.buildDocumentUriUsingTree(tree, "$ROOT/$path")

    @Test fun managedRootImportsNestedBiosFoldersAndKeepsFirmwareOutOfGames()=runBlocking {
        provider.file("psp/Game.iso","psp bytes")
        provider.file("ps2/Game.chd","ps2 bytes")
        provider.file("PS1/Disc.cue","FILE \"Track.bin\" BINARY\n TRACK 01 MODE2/2352\n INDEX 01 00:00:00")
        provider.file("PS1/Track.bin","disc bytes")
        provider.file("ps2_bios/unknown.bin","unrecognised firmware")
        val firmware = "D".repeat(16384)
        provider.file("BIOS/bios/Nintendo DS/BIOS7.BIN",firmware)
        val result=scan();assertTrue(result.errors.isEmpty())
        val installed = File(context.filesDir,"native-firmware/bios7.bin")
        assertEquals(firmware,installed.readText())
        provider.file("BIOS/bios/Nintendo DS/BIOS7.BIN","E".repeat(16384))
        assertTrue(scan().errors.isEmpty())
        assertEquals(firmware,installed.readText())
        assertEquals(setOf("psx","psp","ps2"),repository.games.value.map {it.systemId}.toSet());assertEquals(3,repository.games.value.size)
    }
    private suspend fun fileManager(): org.retros.console.library.LibraryFiles {
        val settings=org.retros.console.data.SettingsRepository(context);settings.folders(listOf(folder))
        return org.retros.console.library.LibraryFiles(context,settings,repository)
    }
    private suspend fun importTarget(): Pair<org.retros.console.library.LibraryFiles,FixtureDocumentsProvider> {
        val authority="com.android.externalstorage.documents"
        val destination=DocumentsContract.buildTreeDocumentUri(authority,"primary:RetrOS/ROMs")
        val target=FixtureDocumentsProvider(File(context.cacheDir,"copy-target").apply {mkdirs()},"primary:RetrOS/ROMs","ROMs").apply {writable=true}
        val info=ProviderInfo().apply {this.authority=authority;exported=true;grantUriPermissions=true;readPermission=Manifest.permission.MANAGE_DOCUMENTS;writePermission=Manifest.permission.MANAGE_DOCUMENTS}
        target.attachInfo(context,info)
        ShadowContentResolver.registerProviderInternal(authority,LegacyQueryBridge(target).apply {attachInfo(context,info)})
        val settings=org.retros.console.data.SettingsRepository(context)
        settings.option("rom_library",destination.toString())
        return org.retros.console.library.LibraryFiles(context,settings,repository) to target
    }
    @Test fun importsDiscSetsOnceIntoReadableSystemFolderAndKeepsDifferentExistingFiles()=runBlocking {
        provider.file("psx/Disc.cue","FILE \"Track.bin\" BINARY\n TRACK 01 MODE1/2352");provider.file("psx/Track.bin","authored track")
        val (manager,target)=importTarget();manager.copy(tree,"unknown")
        assertEquals("authored track",target.contents("Sony PlayStation/Track.bin"))
        assertEquals("FILE \"Track.bin\" BINARY\n TRACK 01 MODE1/2352",target.contents("Sony PlayStation/Disc.cue"))
        val created=target.createdCount;manager.copy(tree,"unknown");assertEquals(created,target.createdCount)
        provider.file("psx/Track.bin","different data")
        assertTrue(runCatching {manager.copy(tree,"unknown")}.isFailure)
        assertEquals("authored track",target.contents("Sony PlayStation/Track.bin"))
        assertFalse(target.paths().any {it.contains(".retros-part-")})
    }
    @Test fun incompleteDiscImportDoesNotCreateAnyDestinationFiles()=runBlocking {
        provider.file("psx/Disc.cue","FILE \"Absent.bin\" BINARY\n TRACK 01 MODE1/2352")
        val (manager,target)=importTarget()
        assertTrue(runCatching {manager.copy(tree,"unknown")}.isFailure)
        assertEquals(0,target.createdCount)
    }
    @Test fun interruptedImportRecoveryRemovesOnlyJournalledUnfinishedFiles()=runBlocking {
        provider.writable=true;provider.file(".retros-part-owned","incomplete");provider.file(".retros-part-unrelated","keep")
        val journal=org.retros.console.library.ImportPartials(context)
        journal.remember(DocumentFile.fromSingleUri(context,documentUri(".retros-part-owned"))!!)
        org.retros.console.library.ImportPartials(context).recover()
        assertNull(provider.contents(".retros-part-owned"));assertEquals("keep",provider.contents(".retros-part-unrelated"))
        assertEquals("{}",context.getSharedPreferences("rom_import_partials",Context.MODE_PRIVATE).getString("files","{}"))
    }
    @Test fun recoveryKeepsCompletedFileWhenProviderRetainsItsDocumentId()=runBlocking {
        provider.writable=true;provider.file(".retros-part-owned","completed")
        val journal=org.retros.console.library.ImportPartials(context)
        journal.remember(DocumentFile.fromSingleUri(context,documentUri(".retros-part-owned"))!!)
        provider.changeDisplayName(".retros-part-owned","Completed.gb");journal.recover()
        assertEquals("completed",provider.contents(".retros-part-owned"))
        assertEquals("{}",context.getSharedPreferences("rom_import_partials",Context.MODE_PRIVATE).getString("files","{}"))
    }
    @Test fun runningGameCannotBeDeletedEvenWithAnEarlierConfirmation()=runBlocking {
        provider.writable=true;provider.file("gb/Example.gb","authored fixture");scan()
        val game=repository.games.value.single();val manager=fileManager();val plan=manager.planDelete(listOf(game.id))
        org.retros.console.emulation.runtime.NativeLaunchSessions.register("delete-fixture","sameboy",game.id)
        try {assertTrue(runCatching {manager.delete(plan.token)}.isFailure);assertEquals("authored fixture",provider.contents("gb/Example.gb"))}
        finally {org.retros.console.emulation.runtime.NativeLaunchSessions.end("delete-fixture")}
    }
    @Test fun confirmedRomDeletionKeepsSaveMetadataAndCannotReplayToken()=runBlocking {
        provider.writable=true;provider.file("gb/Example.gb","authored test cartridge");provider.file("saves/Example.sav","save data");scan()
        val game=repository.games.value.single();repository.update(game.id){it.copy(favourite=true,playedMillis=1234,artwork="retained-cover")}
        val manager=fileManager();val plan=manager.planDelete(listOf(game.id));assertEquals(1,plan.files.size)
        assertTrue(DocumentFile.fromSingleUri(context,documentUri("gb/Example.gb"))!!.exists())
        assertEquals(1,manager.delete(plan.token));assertTrue(repository.games.value.single().missing)
        assertEquals("retained-cover",repository.games.value.single().artwork);assertEquals(1234,repository.games.value.single().playedMillis)
        assertTrue(DocumentFile.fromSingleUri(context,documentUri("saves/Example.sav"))!!.exists())
        assertTrue(runCatching {manager.delete(plan.token)}.isFailure)
    }
    @Test fun deletingOneDiscKeepsSharedTracksAndOtherDisc()=runBlocking {
        provider.writable=true;provider.file("psx/First.cue","FILE \"Shared.bin\" BINARY\n TRACK 01 MODE1/2352")
        provider.file("psx/Second.cue","FILE \"Shared.bin\" BINARY\n TRACK 01 MODE1/2352");provider.file("psx/Shared.bin","shared synthetic track");scan()
        val first=repository.games.value.first {it.title=="First"};val manager=fileManager();val plan=manager.planDelete(listOf(first.id))
        assertEquals(1,plan.files.size);assertEquals(1,plan.keptShared);manager.delete(plan.token)
        assertTrue(DocumentFile.fromSingleUri(context,documentUri("psx/Second.cue"))!!.exists());assertTrue(DocumentFile.fromSingleUri(context,documentUri("psx/Shared.bin"))!!.exists())
    }
    @Test fun deletionRejectsChangedFilesBeforeRemovingAnyPartOfASet()=runBlocking {
        provider.writable=true;provider.file("psx/Disc.cue","FILE \"Track.bin\" BINARY\n TRACK 01 MODE1/2352");provider.file("psx/Track.bin","track");scan()
        val manager=fileManager();val plan=manager.planDelete(listOf(repository.games.value.single().id))
        provider.file("psx/Track.bin","a changed track that must be kept")
        assertTrue(runCatching {manager.delete(plan.token)}.isFailure)
        assertTrue(DocumentFile.fromSingleUri(context,documentUri("psx/Disc.cue"))!!.exists());assertFalse(repository.games.value.single().missing)
    }
    @Test fun newlyAddedPlaylistInvalidatesDeletionBeforeAnyTrackIsRemoved()=runBlocking {
        provider.writable=true;provider.file("psx/Disc.cue","FILE \"Track.bin\" BINARY\n TRACK 01 MODE1/2352");provider.file("psx/Track.bin","track");scan()
        val manager=fileManager();val plan=manager.planDelete(listOf(repository.games.value.single().id))
        provider.file("psx/New.cue","FILE \"Track.bin\" BINARY\n TRACK 01 MODE1/2352")
        assertTrue(runCatching {manager.delete(plan.token)}.isFailure)
        assertTrue(DocumentFile.fromSingleUri(context,documentUri("psx/Disc.cue"))!!.exists())
        assertTrue(DocumentFile.fromSingleUri(context,documentUri("psx/Track.bin"))!!.exists())
    }
    @Test fun deletionRejectsReadOnlySourcesAndEscapingDescriptors()=runBlocking {
        provider.file("psx/Disc.cue","FILE \"Track.bin\" BINARY\n TRACK 01 MODE1/2352");provider.file("psx/Track.bin","track");scan()
        val manager=fileManager();val id=repository.games.value.single().id
        assertTrue(runCatching {manager.planDelete(listOf(id))}.isFailure)
        provider.writable=true;provider.file("psx/Disc.cue","FILE \"../../outside.bin\" BINARY\n TRACK 01 MODE1/2352")
        assertTrue(runCatching {manager.planDelete(listOf(id))}.isFailure)
        assertTrue(DocumentFile.fromSingleUri(context,documentUri("psx/Track.bin"))!!.exists())
    }
    @Test fun gdiTracksAreNotSeparateGames()=runBlocking {
        provider.file("dreamcast/Disc.gdi","2\n1 0 4 2352 \"Track 1.bin\" 0\n2 45000 4 2352 Track2.bin 0")
        provider.file("dreamcast/Track 1.bin","one");provider.file("dreamcast/Track2.bin","two");scan()
        assertEquals(listOf("dreamcast/Disc.gdi"),repository.games.value.map {it.relativePath})
    }
    @Test fun arcadeSetTitlesAreReadableAndBiosZipsAreNotGames()=runBlocking {
        provider.file("neogeo/bstars.zip","authored fixture");provider.file("neogeo/neogeo.zip","authored firmware fixture")
        scan();assertEquals(1,repository.games.value.size)
        assertTrue(repository.games.value.single().title.startsWith("Baseball Stars Professional"))
    }
    @Test fun arcadeStagingPreservesZipNamesAndParentSets() {
        provider.file("arcade/sf2ceua.zip","authored child bytes");provider.file("arcade/sf2ce.zip","authored parent bytes")
        val directory=File(context.cacheDir,"native-content").apply {mkdirs()}
        val staged=org.retros.console.emulation.runtime.NativeArcadeContent.stage(context,documentUri("arcade/sf2ceua.zip"),"fixture",tree.toString(),"arcade/sf2ceua.zip",directory)
        try {
            assertEquals("sf2ceua.zip",File(staged.path).name);assertTrue(staged.bytes.isEmpty())
            assertEquals("authored child bytes",File(staged.path).readText())
            assertEquals("authored parent bytes",File(staged.discDirectory,"sf2ce.zip").readText())
            assertEquals(64,staged.sha256.length)
        }finally {staged.cleanup()}
        assertFalse(File(staged.path).exists())
    }
    @Test fun renamedArcadeArchivesRequireAnUnambiguousChipFingerprint() {
        val catalog=org.retros.console.library.ArcadeCatalog.load(context)
        val sword=catalog.find("msword.zip")!!
        assertEquals(sword,catalog.identify(sword.crcs))
        assertNull(catalog.identify(emptySet()))
        assertNull(catalog.identify(sword.crcs.take(2).toSet()))
        val edition=catalog.find("mswordu.zip")!!
        assertNull(catalog.identify(sword.crcs+edition.crcs))
    }
    @Test fun aliasLookupFailsClosedWhenProviderListingFails() {
        provider.file("Nintendo Entertainment System/Game.nes","game")
        val root=DocumentFile.fromTreeUri(context,tree)!!
        assertEquals("Nintendo Entertainment System",org.retros.console.library.RomFolders.child(context,root,"nes",true)?.name)
        provider.failChildren=true
        assertTrue(runCatching {org.retros.console.library.RomFolders.child(context,root,"nes",true)}.isFailure)
    }
    @Test fun phoneInventoryListsNestedFilesAndBiosWithoutReadingPartialOrArtworkFiles()=runBlocking {
        provider.file("snes/Game.sfc","game")
        provider.file("psx/Disc/Track.bin","disc bytes")
        provider.file("BIOS/System.bin","bios")
        provider.file("snes/.retros-part-test","unfinished")
        provider.file("artwork/Cover.png","cover")
        provider.file("snes/readme.txt","notes")
        val result=org.retros.console.transfer.PhoneInventory(context).read(tree)
        assertEquals(listOf("BIOS/System.bin","psx/Disc/Track.bin","snes/Game.sfc"),result.files.map {it.path})
        assertEquals(listOf(4L,10L,4L),result.files.map {it.size})
    }
    @Test fun phoneInventoryFailsInsteadOfPublishingPartialOrAmbiguousResults()=runBlocking {
        provider.file("snes/Game.sfc","one")
        provider.file("nes/Game.nes","two")
        assertTrue(runCatching {org.retros.console.transfer.PhoneInventory(context).read(tree,limit=1)}.isFailure)
        provider.failChildren=true
        assertTrue(runCatching {org.retros.console.transfer.PhoneInventory(context).read(tree)}.isFailure)
        provider.failChildren=false
        provider.file("SNES/Other.sfc","ambiguous")
        assertTrue(runCatching {org.retros.console.transfer.PhoneInventory(context).read(tree)}.isFailure)
    }
    @Test fun phoneInventoryCancelsABlockedProviderQuery()=runBlocking {
        provider.blockInventoryQuery=true
        assertTrue(runCatching {withTimeout(200) {org.retros.console.transfer.PhoneInventory(context).read(tree)}}.isFailure)
        assertTrue(provider.queryCancelled.await(2,TimeUnit.SECONDS))
    }
    @Test fun phoneInventoryRejectsOutsideDocumentIds()=runBlocking {
        provider.file("snes/Game.sfc","one")
        provider.outsideInventoryId=true
        assertTrue(runCatching {org.retros.console.transfer.PhoneInventory(context).read(tree)}.isFailure)
    }
    @Test fun namedDestinationsRemainDistinctWhenAliasesCoexist() {
        provider.file("nes/Keep.nes","first game")
        provider.file("famicom/Keep.nes","second game")
        val root=DocumentFile.fromTreeUri(context,tree)!!
        assertEquals("nes",RomFolders.child(context,root,"nes",true)?.name)
        assertEquals("famicom",RomFolders.child(context,root,"famicom",true)?.name)
        assertEquals("nes",RomFolders.child(context,root,"Nintendo Entertainment System",true)?.name)
        provider.file("NES/Other.nes","case collision")
        assertTrue(runCatching {RomFolders.child(context,root,"nes",true)}.isFailure)
    }
    @Test fun explicitTransferFolderDoesNotFallBackToExistingSystemAlias() {
        provider.file("nes/Keep.nes","existing game")
        val root=DocumentFile.fromTreeUri(context,tree)!!
        assertNull(RomFolders.child(context,root,"famicom",org.retros.console.transfer.TransferProtocol.useSystemAlias("famicom")))
        assertEquals("nes",RomFolders.child(context,root,"NES",org.retros.console.transfer.TransferProtocol.useSystemAlias("NES"))?.name)
    }
    @Test fun updatingDescendantLibraryRetainsItsParentTreeGrant() {
        val parent=DocumentsContract.buildTreeDocumentUri("com.android.externalstorage.documents","primary:Documents")
        val library=DocumentsContract.buildDocumentUriUsingTree(parent,"primary:Documents/RetrOS/ROMs")
        RomFolders.retainWriteAccess(context,library)
        val permission=context.contentResolver.persistedUriPermissions.single {it.uri==parent}
        assertTrue(permission.isReadPermission);assertTrue(permission.isWritePermission)
        assertFalse(context.contentResolver.persistedUriPermissions.any {it.uri==library})
        assertEquals("primary:Documents/RetrOS/ROMs",RomFolders.documentId(library))
    }
    @Test fun expandedFoldersPreserveGamesAndRepeatedSetupCreatesNothing()=runBlocking {
        provider.writable=true
        provider.file("nes/Keep.nes","existing game")
        provider.file("N64/Keep.n64","existing n64")
        val root=DocumentFile.fromTreeUri(context,tree)!!
        RomFolders.ensureFolders(context,root,RomFolderCatalog.names)
        val names=root.listFiles().map {it.name!!.lowercase()}
        assertTrue(RomFolderCatalog.imported.all {original->names.any {RomFolderCatalog.sameName(it,original)}})
        assertEquals(1,names.count {it=="n64"})
        assertEquals("existing game",context.contentResolver.openInputStream(documentUri("nes/Keep.nes"))!!.use {it.reader().readText()})
        val created=provider.createdCount
        RomFolders.ensureFolders(context,root,RomFolderCatalog.names)
        assertEquals(created,provider.createdCount)
        assertEquals("existing n64",context.contentResolver.openInputStream(documentUri("N64/Keep.n64"))!!.use {it.reader().readText()})
    }
    @Test fun folderSetupRejectsCollisionsAndUnreadableOrReadOnlyStorageBeforeCreatingAnything()=runBlocking {
        provider.writable=true
        provider.file("snes","keep this file")
        val root=DocumentFile.fromTreeUri(context,tree)!!
        assertTrue(runCatching {RomFolders.ensureFolders(context,root,listOf("new","snes"))}.isFailure)
        assertEquals(0,provider.createdCount)
        provider.failChildren=true
        assertTrue(runCatching {RomFolders.ensureFolders(context,root,listOf("new"))}.isFailure)
        provider.failChildren=false
        assertTrue(runCatching {RomFolders.ensureFolders(context,root,listOf("new","../outside"))}.isFailure)
        provider.writable=false
        assertTrue(runCatching {RomFolders.ensureFolders(context,root,listOf("new"))}.isFailure)
        assertEquals(0,provider.createdCount)
        assertEquals("keep this file",context.contentResolver.openInputStream(documentUri("snes"))!!.use {it.reader().readText()})
    }
    @Test fun interruptedFolderSetupCanContinueWithoutDuplicateDirectories()=runBlocking {
        provider.writable=true;provider.failCreateAfter=1
        val root=DocumentFile.fromTreeUri(context,tree)!!
        val names=listOf("one","two","three")
        assertTrue(runCatching {RomFolders.ensureFolders(context,root,names)}.isFailure)
        assertEquals(1,provider.createdCount)
        provider.failCreateAfter=null
        RomFolders.ensureFolders(context,root,names)
        assertEquals(3,provider.createdCount)
        assertEquals(names.toSet(),root.listFiles().map {it.name}.toSet())
    }
    @Test fun selectingBiosRootDoesNotIndexFirmware()=runBlocking {
        provider.file("ps2_bios/Firmware.bin","bios")
        val selected=LibraryFolder(DocumentsContract.buildTreeDocumentUri(AUTHORITY,"$ROOT/ps2_bios").toString(),"ps2_bios")
        val result=scan(selected)
        assertTrue(result.errors.any { it.contains("Firmware.bin") })
        assertTrue(repository.games.value.isEmpty())
    }
    @Test fun ps2FolderImportsSharedDiscFormatsOnlyWithExplicitSelection() = runBlocking {
        val formats=listOf("iso","chd","cso","elf")
        formats.forEach { provider.file("PS2 game.$it", "synthetic indexing fixture") }
        assertTrue(scan().message.startsWith("Scan complete"))
        assertEquals(formats.size,repository.games.value.size)
        assertTrue(repository.games.value.all {it.systemId=="unknown"})
        assertTrue(scan(folder.copy(systemId="ps2")).message.startsWith("Scan complete"))
        assertEquals(formats.size,repository.games.value.size)
        assertTrue(repository.games.value.all {it.systemId=="ps2"})
    }

    @Test fun auditedCartridgeAndComputerFormatsAreNotSilentlyDropped() = runBlocking {
        val cases=mapOf("unf" to "nes", "unif" to "nes", "swc" to "snes", "fig" to "snes", "dmg" to "gb", "vboy" to "virtualboy", "lyx" to "lynx", "ngpc" to "ngp", "npc" to "ngp", "crt" to "c64", "sna" to "spectrum", "szx" to "spectrum")
        cases.keys.forEach { provider.file("Game.$it", "synthetic extension fixture") }
        provider.file("Readme.txt", "Not a game")

        val result=scan()

        assertTrue(result.message, result.message.startsWith("Scan complete"))
        assertEquals(cases.size, repository.games.value.size)
        cases.forEach { (extension, system) -> assertEquals(system,repository.games.value.single {it.relativePath=="Game.$extension"}.systemId) }
    }

    @Test fun sharedDiscTapeAndProgramFormatsAreIndexedWithoutGuessingASystem() = runBlocking {
        val formats=listOf("dsk","cas","tap","prg","cdi")
        formats.forEach { provider.file("Shared.$it", "synthetic shared format") }

        scan()

        assertEquals(formats.toSet(),repository.games.value.map {it.relativePath.substringAfterLast('.')}.toSet())
        assertTrue("Extensions shared by systems must not guess a console",repository.games.value.all {it.systemId=="unknown"})
    }

    @Test fun explicitMsxFolderIndexesDiskAndCassetteFormats() = runBlocking {
        provider.file("Game.dsk", "synthetic MSX disk")
        provider.file("Game.cas", "synthetic MSX cassette")
        scan()
        assertEquals(2,repository.games.value.size)
        assertTrue(repository.games.value.all {it.systemId=="unknown"})
        // Exercise the production scan again: an explicit library-folder choice
        // must reach files that the old global extension filter discarded.
        scanner=SafScanner(context,repository)
        scan(folder.copy(systemId="msx"))
        assertEquals(setOf("Game.dsk","Game.cas"),repository.games.value.map {it.relativePath}.toSet())
        assertTrue(repository.games.value.all {it.systemId=="msx"})
    }

    @Test fun unsupportedDescriptorsDoNotBecomeDuplicateOrOrphanLaunchEntries() = runBlocking {
        provider.file("clone/Disc.ccd", "synthetic CloneCD descriptor")
        provider.file("clone/Disc.img", "synthetic image")
        provider.file("clone/Disc.sub", "synthetic subchannel data")
        provider.file("alcohol/Disc.mds", "synthetic binary MDS descriptor")
        provider.file("alcohol/Disc.mdf", "synthetic MDF data")
        provider.file("standalone.bin", "synthetic standalone binary")

        val result=scan()

        assertTrue(result.message,result.message.startsWith("Scan complete"))
        // Until descriptor-specific companion parsing is implemented, these
        // sidecars must not become separate launch targets. IMG/BIN retain
        // their previous explicit-system-selection behaviour; this does not
        // assert that a CloneCD or Alcohol set can be launched correctly.
        assertEquals(setOf("clone/Disc.img","standalone.bin"),repository.games.value.map {it.relativePath}.toSet())
        assertTrue(repository.games.value.all {it.systemId=="unknown"})
    }

    @Test fun recursivelyIndexesPlaylistButNotReferencedDiscsOrTracks() = runBlocking {
        provider.file("solo.sfc", "synthetic cartridge")
        provider.file("ambiguous.iso", "synthetic unknown disc")
        provider.file("discs/Adventure.m3u", "Disc 1.cue\nDisc 2.cue\n")
        provider.file("discs/Disc 1.cue", "FILE \"Disc 1.bin\" BINARY\n  TRACK 01 MODE1/2352\nFILE \"Audio.wav\" WAVE\n  TRACK 02 AUDIO\n")
        provider.file("discs/Disc 1.bin", "synthetic disc one")
        provider.file("discs/Audio.wav", "synthetic audio track")
        provider.file("discs/Disc 2.cue", "FILE \"Disc 2.bin\" BINARY\n  TRACK 01 MODE1/2352\n")
        provider.file("discs/Disc 2.bin", "synthetic disc two")
        provider.file("readme.txt", "This fixture is not playable content.")

        val result = scan()
        assertTrue(result.message, result.message.startsWith("Scan complete"))
        assertEquals(setOf("solo.sfc", "ambiguous.iso", "discs/Adventure.m3u"), repository.games.value.map { it.relativePath }.toSet())
        assertEquals("snes", repository.games.value.single { it.relativePath == "solo.sfc" }.systemId)
        assertEquals("unknown", repository.games.value.single { it.relativePath == "ambiguous.iso" }.systemId)
        assertEquals(3, result.found)
        assertTrue("Existing WAV tracks must not be reported missing: ${result.errors}", result.errors.isEmpty())
        assertTrue(repository.games.value.all { it.sha256.length == 64 && !it.missing })
    }

    @Test fun providerFailureKeepsThePreviousCompleteIndex() = runBlocking {
        provider.file("saved.sfc", "synthetic saved game")
        scan()
        val original = repository.games.value.single()
        repository.update(original.id) { it.copy(favourite = true) }

        provider.failChildren = true
        scanner = SafScanner(context, repository)
        val failed = scan()

        assertTrue(failed.message, failed.message.startsWith("Scan stopped"))
        assertTrue(failed.errors.isNotEmpty())
        assertEquals(original.id, repository.games.value.single().id)
        assertFalse(repository.games.value.single().missing)
        assertTrue(repository.games.value.single().favourite)
    }

    @Test fun revokedReadPermissionHidesGamesAndReconnectRestoresTheirIdentity() = runBlocking {
        provider.file("saved.sfc", "synthetic saved game")
        scan()
        val original = repository.games.value.single()

        context.readGranted = false
        scanner = SafScanner(context, repository)
        val failed = scan()

        assertTrue(failed.message, failed.message.startsWith("Scan stopped"))
        assertEquals(original.copy(missing=true), repository.games.value.single())
        context.readGranted=true;scanner=SafScanner(context,repository);scan()
        assertEquals(original,repository.games.value.single())
    }

    @Test @Config(sdk=[26]) fun opaqueDocumentIdsUseVerifiedAncestryOnAndroidEight() {
        provider.opaquePaths["opaque-game"]=listOf(ROOT,"opaque-game")
        val parent=DocumentsContract.buildDocumentUriUsingTree(tree,ROOT)
        val child=DocumentsContract.buildDocumentUriUsingTree(tree,"opaque-game")
        org.retros.console.library.LibraryStorage.validateChild(context,parent,child,"Game.gb")
        provider.opaquePaths["opaque-game"]=listOf("outside-root","opaque-game")
        assertTrue(runCatching {org.retros.console.library.LibraryStorage.validateChild(context,parent,child,"Game.gb")}.isFailure)
    }

    @Test fun unlinkWaitsForOldScanAndPreventsRecreatingItsRows() = runBlocking {
        provider.file("saved.sfc", "synthetic saved game");scan()
        provider.file("new.sfc", "synthetic new game")
        val started=CountDownLatch(1);val release=CountDownLatch(1)
        shadowOf(context.contentResolver).registerInputStreamSupplier(documentUri("new.sfc")) {BlockingInputStream(started,release)}
        scanner.start(scope,listOf(folder))
        assertTrue(started.await(5,TimeUnit.SECONDS))
        val edit=async(start=CoroutineStart.UNDISPATCHED) {
            scanner.editSources {
                assertFalse("Polling cannot restart an obsolete root while unlinking",scanner.start(scope,listOf(folder)))
                repository.removeRoot(folder.uri)
            }
        }
        assertFalse("Unlink must wait for the old read",edit.isCompleted)
        release.countDown();withTimeout(10_000){edit.await()}
        scope.coroutineContext[Job]!!.children.toList().forEach {it.join()}
        assertTrue(repository.games.value.isEmpty())
        assertTrue(scanner.start(scope,emptyList()))
    }

    @Test fun cancellationDuringHashingNeverCommitsAnIncompleteFolder() = runBlocking {
        provider.file("saved.sfc", "synthetic saved game")
        scan()
        val original = repository.games.value.single()
        provider.file("new.sfc", "synthetic new game")
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        shadowOf(context.contentResolver).registerInputStreamSupplier(documentUri("new.sfc")) {
            BlockingInputStream(started, release)
        }

        scanner = SafScanner(context, repository)
        scanner.start(scope, listOf(folder))
        try {
            assertTrue("Scanner did not reach the controlled read", started.await(5, TimeUnit.SECONDS))
            scanner.cancel()
        } finally {
            release.countDown()
        }
        val cancelled = withTimeout(10_000) {
            scanner.progress.first { !it.running && it.message.startsWith("Scan cancelled") }
        }

        assertTrue(cancelled.message.startsWith("Scan cancelled"))
        assertEquals(listOf(original), repository.games.value)
    }

    @Test fun oversizedDescriptorWithUnknownSizeFailsWithoutReplacingPriorIndex() = runBlocking {
        provider.file("saved.sfc", "synthetic saved game")
        scan()
        val original = repository.games.value.single()
        // Zero means an unknown provider-reported size; the stream still needs a hard limit.
        provider.file("oversized.m3u", "#".repeat(1024 * 1024 + 1), reportedSize = 0)
        scanner = SafScanner(context, repository)

        val failed = scan()

        assertTrue(failed.message, failed.message.startsWith("Scan stopped"))
        assertEquals(listOf(original), repository.games.value)
    }

    @Test fun hostileChildCursorIsBoundedBeforeAllocationAndPreservesPriorIndex() = runBlocking {
        provider.file("saved.sfc", "synthetic saved game")
        scan()
        val original = repository.games.value.single()
        provider.hostileChildCursor = true
        scanner = SafScanner(context, repository)

        val failed = scan()

        assertTrue(failed.message, failed.message.startsWith("Scan stopped"))
        assertTrue("Scanner must stop reading the provider cursor at its discovery limit, before accumulating arbitrary rows: ${provider.childRowsRead}", provider.childRowsRead in 1..100_001)
        assertEquals(listOf(original), repository.games.value)
    }

    @Test fun incompleteZipInspectionKeepsSystemUnknown() = runBlocking {
        // Streaming ZIP headers do not contain a reliable expanded length. The
        // inspector must bound actual expansion and avoid claiming its first entry
        // represents an archive whose remaining contents were not inspected.
        val bytes = syntheticZip(16 * 1024 * 1024 + 1)
        provider.file("large.zip", "placeholder", reportedSize = bytes.size.toLong())
        shadowOf(context.contentResolver).registerInputStreamSupplier(documentUri("large.zip")) { ByteArrayInputStream(bytes) }

        val result = scan()

        assertTrue(result.message, result.message.startsWith("Scan complete"))
        assertEquals("unknown", repository.games.value.single().systemId)
        assertFalse(repository.games.value.single().missing)
    }

    @Test fun cancellationDuringZipInspectionPreservesCompletePriorIndex() = runBlocking {
        provider.file("saved.sfc", "synthetic saved game")
        scan()
        val original = repository.games.value.single()
        val bytes = syntheticZip(64 * 1024)
        provider.file("new.zip", "placeholder", reportedSize = bytes.size.toLong())
        val opens = AtomicInteger()
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        shadowOf(context.contentResolver).registerInputStreamSupplier(documentUri("new.zip")) {
            if (opens.incrementAndGet() == 1) ByteArrayInputStream(bytes)
            else BlockingInputStream(started, release, bytes)
        }
        scanner = SafScanner(context, repository)
        scanner.start(scope, listOf(folder))
        try {
            assertTrue("Scanner did not reach archive inspection after hashing", started.await(5, TimeUnit.SECONDS))
            assertEquals(2, opens.get())
            scanner.cancel()
        } finally {
            release.countDown()
        }
        withTimeout(10_000) { scanner.progress.first { !it.running && it.message.startsWith("Scan cancelled") } }

        assertEquals(listOf(original), repository.games.value)
    }

    private fun syntheticZip(expandedBytes: Int): ByteArray {
        val output = ByteArrayOutputStream()
        ZipOutputStream(output).use { zip ->
            zip.putNextEntry(ZipEntry("first.nes"))
            val chunk = ByteArray(8192)
            var remaining = expandedBytes
            while (remaining > 0) { val count = minOf(remaining, chunk.size); zip.write(chunk, 0, count); remaining -= count }
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("second.nes"))
            zip.write("Synthetic fixture; not a playable ROM".toByteArray())
            zip.closeEntry()
        }
        return output.toByteArray()
    }

    private class PermissionContext(base: Context) : ContextWrapper(base) {
        @Volatile var readGranted = true
        override fun checkCallingOrSelfUriPermission(uri: Uri, modeFlags: Int): Int =
            if (readGranted) PackageManager.PERMISSION_GRANTED else PackageManager.PERMISSION_DENIED
    }

    private class BlockingInputStream(private val started: CountDownLatch, private val release: CountDownLatch, bytes: ByteArray = "controlled synthetic bytes".toByteArray()) : InputStream() {
        private val delegate = ByteArrayInputStream(bytes)
        private var first = true
        override fun read(): Int = delegate.read()
        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (first) {
                first = false
                started.countDown()
                check(release.await(5, TimeUnit.SECONDS)) { "Test did not release controlled read" }
            }
            return delegate.read(buffer, offset, length)
        }
    }

    private class FixtureDocumentsProvider(private val storage: File,private val rootId: String=ROOT,rootLabel: String="Synthetic fixtures") : DocumentsProvider() {
        private data class Node(val id: String, val name: String, val directory: Boolean, val file: File? = null, val reportedSize: Long? = null)
        private val nodes = linkedMapOf(rootId to Node(rootId, rootLabel, true))
        @Volatile var failChildren = false
        @Volatile var outsideInventoryId = false
        @Volatile var blockInventoryQuery = false
        val queryCancelled=CountDownLatch(1)
        @Volatile var hostileChildCursor = false
        @Volatile var childRowsRead = 0
        var writable=false
        var createdCount=0
        var failCreateAfter: Int?=null
        val opaquePaths=mutableMapOf<String,List<String>>()
        override fun onCreate() = true

        override fun createDocument(parentDocumentId: String,mimeType: String,displayName: String): String {
            if(!writable || failCreateAfter?.let {createdCount>=it}==true)throw FileNotFoundException("Controlled create failure")
            check(nodes[parentDocumentId]?.directory==true)
            val id="$parentDocumentId/$displayName"
            check(id !in nodes)
            val directory=mimeType==DocumentsContract.Document.MIME_TYPE_DIR
            nodes[id]=Node(id,displayName,directory,if(directory)null else File.createTempFile("copied-",".fixture",storage));createdCount++
            return id
        }
        override fun renameDocument(documentId: String,displayName: String): String {
            check(writable);val old=nodes[documentId] ?: throw FileNotFoundException()
            val renamed=documentId.substringBeforeLast('/')+"/"+displayName;check(renamed !in nodes)
            nodes.remove(documentId);nodes[renamed]=old.copy(id=renamed,name=displayName);return renamed
        }
        fun contents(path: String)=nodes["$rootId/$path"]?.file?.readText()
        fun changeDisplayName(path: String,name: String){val id="$rootId/$path";nodes[id]=nodes.getValue(id).copy(name=name)}
        fun paths()=nodes.keys.toList()
        override fun deleteDocument(documentId: String) {
            check(writable);val node=nodes[documentId] ?: throw FileNotFoundException();check(!node.directory)
            nodes.remove(documentId);node.file?.delete()
        }

        fun file(path: String, text: String, reportedSize: Long? = null) {
            val pieces = path.split('/')
            var parent = rootId
            pieces.dropLast(1).forEach { name ->
                parent += "/$name"
                nodes.putIfAbsent(parent, Node(parent, name, true))
            }
            val id = "$rootId/$path"
            val data = File.createTempFile("source-",".fixture",storage).apply { writeText(text) }
            nodes[id] = Node(id, pieces.last(), false, data, reportedSize)
        }

        override fun queryRoots(projection: Array<out String>?): Cursor = MatrixCursor(projection ?: arrayOf(DocumentsContract.Root.COLUMN_ROOT_ID))
        override fun queryDocument(documentId: String, projection: Array<out String>?): Cursor =
            cursor(projection, listOf(nodes[documentId] ?: throw FileNotFoundException("Fixture absent")))
        override fun queryChildDocuments(parentDocumentId: String, projection: Array<out String>?, sortOrder: String?): Cursor {
            if (failChildren) throw SecurityException("Controlled provider failure")
            if (hostileChildCursor) return object : AbstractCursor() {
                override fun getCount() = Int.MAX_VALUE
                override fun getColumnNames() = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                override fun onMove(oldPosition: Int, newPosition: Int): Boolean {
                    childRowsRead++
                    // This fixture does not itself allocate a massive matrix. A
                    // tripwire fails safely if production enumeration is unbounded.
                    check(childRowsRead <= 100_002) { "Unbounded child enumeration" }
                    return true
                }
                override fun getString(column: Int) = "$ROOT/hostile-$position"
                override fun getShort(column: Int): Short = 0
                override fun getInt(column: Int) = 0
                override fun getLong(column: Int) = 0L
                override fun getFloat(column: Int) = 0f
                override fun getDouble(column: Int) = 0.0
                override fun isNull(column: Int) = false
            }
            return cursor(projection, nodes.values.filter { it.id != rootId && it.id.substringBeforeLast('/') == parentDocumentId })
        }
        override fun isChildDocument(parentDocumentId: String, documentId: String): Boolean =
            documentId.startsWith("$parentDocumentId/") || parentDocumentId in opaquePaths[documentId].orEmpty().dropLast(1)
        override fun findDocumentPath(parentDocumentId: String?,childDocumentId: String): DocumentsContract.Path =
            DocumentsContract.Path(null,opaquePaths[childDocumentId] ?: throw FileNotFoundException())
        override fun openDocument(documentId: String, mode: String, signal: CancellationSignal?): ParcelFileDescriptor =
            ParcelFileDescriptor.open(nodes[documentId]?.file ?: throw FileNotFoundException("Fixture absent"),ParcelFileDescriptor.parseMode(mode))

        private fun cursor(projection: Array<out String>?, entries: List<Node>): Cursor {
            val columns = projection ?: arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_FLAGS,
                DocumentsContract.Document.COLUMN_SIZE,
                DocumentsContract.Document.COLUMN_LAST_MODIFIED
            )
            return MatrixCursor(columns).apply {
                entries.forEach { node ->
                    addRow(columns.map<String, Any?> { column ->
                        when (column) {
                            DocumentsContract.Document.COLUMN_DOCUMENT_ID -> if(outsideInventoryId && node.id!=ROOT) "outside/"+node.name else node.id
                            DocumentsContract.Document.COLUMN_DISPLAY_NAME -> node.name
                            DocumentsContract.Document.COLUMN_MIME_TYPE -> if (node.directory) DocumentsContract.Document.MIME_TYPE_DIR else "application/octet-stream"
                            DocumentsContract.Document.COLUMN_FLAGS -> if(!writable)0 else if(node.directory)DocumentsContract.Document.FLAG_DIR_SUPPORTS_CREATE else DocumentsContract.Document.FLAG_SUPPORTS_WRITE or DocumentsContract.Document.FLAG_SUPPORTS_DELETE
                            DocumentsContract.Document.COLUMN_SIZE -> node.reportedSize ?: node.file?.length() ?: 0L
                            DocumentsContract.Document.COLUMN_LAST_MODIFIED -> 1_700_000_000_000L
                            else -> null
                        }
                    }.toTypedArray())
                }
            }
        }
    }

    private class LegacyQueryBridge(private val delegate: DocumentsProvider) : ContentProvider() {
        override fun onCreate() = true
        override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? =
            delegate.query(uri, projection, Bundle(), null)
        override fun query(uri: Uri,projection: Array<out String>?,selection: String?,selectionArgs: Array<out String>?,sortOrder: String?,signal: CancellationSignal?): Cursor? {
            if(delegate is FixtureDocumentsProvider && delegate.blockInventoryQuery) {
                val released=CountDownLatch(1)
                signal?.setOnCancelListener {delegate.queryCancelled.countDown();released.countDown()}
                released.await(10,TimeUnit.SECONDS)
                signal?.throwIfCanceled()
            }
            return delegate.query(uri,projection,Bundle(),signal)
        }
        override fun getType(uri: Uri): String? = delegate.getType(uri)
        override fun call(method: String,arg: String?,extras: Bundle?): Bundle? = delegate.call(method,arg,extras)
        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? = delegate.openFile(uri, mode)
        override fun insert(uri: Uri, values: ContentValues?): Uri? = throw UnsupportedOperationException()
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = throw UnsupportedOperationException()
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = throw UnsupportedOperationException()
    }

    companion object {
        private const val AUTHORITY = "org.retros.console.test.documents"
        private const val ROOT = "fixture-root"
    }
}
