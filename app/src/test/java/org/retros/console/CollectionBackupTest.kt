package org.retros.console

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.retros.console.data.*
import org.retros.console.emulation.runtime.*
import org.retros.console.model.Game
import org.retros.console.online.CollectionBackup
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],application=Application::class,manifest=Config.NONE)
@org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
class CollectionBackupTest {
    @Test fun statesArePortableAndRepeatingAnImportKeepsExistingSlots()=runBlocking {
        val ctx=ApplicationProvider.getApplicationContext<Context>()
        val db=Room.inMemoryDatabaseBuilder(ctx,RetrosDatabase::class.java).build()
        val other=Room.inMemoryDatabaseBuilder(ctx,RetrosDatabase::class.java).build()
        val repo=LibraryRepository(db);val target=LibraryRepository(other)
        val hash="a".repeat(64)
        val source=Game("first","Fixture","gb",relativePath="gb/Fixture.gb",sha256=hash)
        val moved=source.copy(id="second",relativePath="Nintendo Game Boy/Renamed.gb")
        val saves=File(ctx.filesDir,"native-saves")
        fun store(g:Game)=SessionStorage(saves,g.id,"sameboy","1","arm64-v8a","revision",hash)
        try {
            val sdCopy=moved.copy(id="sd-card",root="removable")
            val otherEdition=moved.copy(id="different-content",sha256="b".repeat(64))
            repo.importEntry(source);target.importEntries(listOf(moved,sdCopy,otherEdition))
            store(source).write("state",byteArrayOf(4,5,6),2);store(source).write("state",byteArrayOf(7,8),3)
            val original=StateGallery.list(saves,source.id).first {it.slot==2}
            val png=byteArrayOf(1,2,3,4)
            val header=StateGallery.header(original.file);val thumb="preview-"+header.getString("sha256")+".png"
            File(original.file.parentFile,thumb).writeBytes(png)
            File(original.file.path+".json").writeText(org.json.JSONObject().put("schema",1).put("sha256",header.getString("sha256")).put("title","Last lap").put("savedAt",123456789L).put("preview",thumb).toString())
            val out=ByteArrayOutputStream()
            assertEquals(3,CollectionBackup.export(ctx,repo,"states",out))
            val bytes=out.toByteArray()
            val interrupted=runCatching {CollectionBackup.restore(ctx,target,"states",bytes.copyOf(bytes.size/3).inputStream())}
            assertTrue(interrupted.exceptionOrNull()?.message.orEmpty().contains("incomplete or damaged"))
            assertTrue(StateGallery.list(saves,moved.id).isEmpty())
            assertEquals("4 restored · 0 already present or in use · 0 unmatched",CollectionBackup.restore(ctx,target,"states",bytes.inputStream()))
            assertArrayEquals(byteArrayOf(4,5,6),store(moved).read("state",2)!!.bytes)
            assertArrayEquals(byteArrayOf(4,5,6),store(sdCopy).read("state",2)!!.bytes)
            assertTrue(StateGallery.list(saves,otherEdition.id).isEmpty())
            val restored=StateGallery.list(saves,moved.id).first {it.slot==2}
            assertEquals("Last lap",restored.title);assertEquals(123456789L,restored.savedAt);assertArrayEquals(png,restored.preview!!.readBytes())
            store(moved).write("state",byteArrayOf(42),2)
            assertEquals("0 restored · 4 already present or in use · 0 unmatched",CollectionBackup.restore(ctx,target,"states",bytes.inputStream()))
            assertArrayEquals(byteArrayOf(42),store(moved).read("state",2)!!.bytes)
        }finally{db.close();other.close()}
    }
    @Test fun scrapedCoversMatchDuplicateRomsAndUniqueRepackedTitlesWithoutReplacingLocalCovers()=runBlocking {
        val ctx=ApplicationProvider.getApplicationContext<Context>()
        val db=Room.inMemoryDatabaseBuilder(ctx,RetrosDatabase::class.java).build()
        val other=Room.inMemoryDatabaseBuilder(ctx,RetrosDatabase::class.java).build()
        val source=LibraryRepository(db);val target=LibraryRepository(other)
        val file=File(File(ctx.filesDir,"artwork").apply {mkdirs()},"portable-cover.png")
        val bitmap=android.graphics.Bitmap.createBitmap(4,4,android.graphics.Bitmap.Config.ARGB_8888)
        file.outputStream().use {bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()
        fun game(id:String,title:String,hash:Char)=Game(id,title,"gba",relativePath="gba/$title.gba",sha256=hash.toString().repeat(64))
        val twins=game("oppo","Example",'a');val repacked=game("source-zip","Repacked",'b')
        val ambiguous=game("one-edition","Editions",'c')
        try {
            source.importEntries(listOf(twins,repacked,ambiguous,ambiguous.copy(id="two-edition",sha256="d".repeat(64)))
                .map {it.copy(artwork=file.path,artworkCredit="Source credit")})
            target.importEntries(listOf(twins.copy(id="tablet"),twins.copy(id="sd"),game("new-package","Repacked",'e'),
                game("ambiguous","Editions",'f'),game("sequel","Example 2",'1')))
            val out=ByteArrayOutputStream();CollectionBackup.export(ctx,source,"scrapes",out)
            fun input()=out.toByteArray().inputStream()
            assertEquals("3 restored · 0 already present or in use · 2 unmatched",CollectionBackup.restore(ctx,target,"scrapes",input()))
            val applied=target.games.value.filter {it.artwork.isNotBlank()}
            assertEquals(setOf("tablet","sd","new-package"),applied.map {it.id}.toSet())
            applied.forEach {assertArrayEquals(file.readBytes(),File(it.artwork).readBytes());assertEquals("Source credit",it.artworkCredit)}
            assertEquals("0 restored · 3 already present or in use · 2 unmatched",CollectionBackup.restore(ctx,target,"scrapes",input()))
        }finally{db.close();other.close()}
    }
}
