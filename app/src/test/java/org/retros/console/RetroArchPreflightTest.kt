package org.retros.console

import android.content.*
import android.content.pm.*
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.retros.console.emulator.*
import org.retros.console.model.Game
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28],application=android.app.Application::class)
class RetroArchPreflightTest {
    private val pkg="com.retroarch"
    private val data="/data/user/0/$pkg"
    private val root="$data/cores"
    private val name="snes9x_libretro_android.so"
    private val tree=DocumentsContract.buildTreeDocumentUri("$pkg.documents",root)
    private val game=Game("g","Fixture","snes")
    private val provider=ProviderCatalog.all.first {it.id=="retroarch"}
    private var granted=true
    private val context=object: ContextWrapper(ApplicationProvider.getApplicationContext<Context>()) {
        override fun checkCallingOrSelfUriPermission(uri: Uri,modeFlags: Int)=if(granted)PackageManager.PERMISSION_GRANTED else PackageManager.PERMISSION_DENIED
    }
    private val app=ApplicationInfo().apply {packageName=pkg;dataDir=data;nativeLibraryDir="/data/app/fixture/lib/arm64"}
    private lateinit var core: File
    @Before fun prepare() {
        core=File.createTempFile("fixture-core",".so",context.cacheDir)
        val info=ProviderInfo().apply {authority="$pkg.documents";packageName=pkg;exported=true;grantUriPermissions=true}
        shadowOf(context.packageManager).installPackage(PackageInfo().apply {packageName=pkg;applicationInfo=app;providers=arrayOf(info)})
        val documents=object: ContentProvider() {
            override fun onCreate()=true
            override fun getType(uri: Uri)=if(DocumentsContract.getDocumentId(uri)==root)DocumentsContract.Document.MIME_TYPE_DIR else "application/octet-stream"
            override fun query(uri: Uri,projection: Array<out String>?,selection: String?,selectionArgs: Array<out String>?,sortOrder: String?): MatrixCursor {
                val columns=projection ?: arrayOf("document_id","_display_name","mime_type","flags","_size")
                val cursor=MatrixCursor(columns)
                val id=if(uri.pathSegments.last()=="children") "$root/$name" else DocumentsContract.getDocumentId(uri)
                cursor.addRow(columns.map {when(it) {
                    "document_id"->id;"_display_name"->if(id==root)"cores" else name
                    "mime_type"->if(id==root)DocumentsContract.Document.MIME_TYPE_DIR else "application/octet-stream"
                    "flags"->DocumentsContract.Document.FLAG_SUPPORTS_WRITE or DocumentsContract.Document.FLAG_DIR_SUPPORTS_CREATE
                    "_size"->core.length();else->null
                }}.toTypedArray<Any?>());return cursor
            }
            override fun openFile(uri: Uri,mode: String)=ParcelFileDescriptor.open(core,ParcelFileDescriptor.MODE_READ_ONLY)
            override fun insert(uri: Uri,values: ContentValues?): Uri?=null
            override fun update(uri: Uri,values: ContentValues?,selection: String?,selectionArgs: Array<out String>?)=0
            override fun delete(uri: Uri,selection: String?,selectionArgs: Array<out String>?)=0
        }
        documents.attachInfo(context,info);ShadowContentResolver.registerProviderInternal(info.authority,documents)
    }
    @After fun cleanup() {core.delete()}
    private fun header(size: Int)=ByteArray(size).apply {this[0]=0x7f;this[1]=69;this[2]=76;this[3]=70;this[4]=2;this[5]=1;this[6]=1;this[16]=3;this[18]=183.toByte()}
    private fun ensure(extra: Map<String,String> = emptyMap())=runBlocking {val cores=RetroArchCores(context);cores.ensure(provider,game,mapOf(cores.folderKey(provider) to tree.toString(),"retroarch_auto_cores" to "false")+extra,app)}
    @Test fun truncatedExistingCoreIsRejectedAndNeverModified() {
        core.writeBytes(header(20));assertThrows(IllegalArgumentException::class.java) {ensure()};assertEquals(20,core.length())
    }
    @Test fun existingCompatibleCoreIsReusedWithoutDownloading() {
        core.writeBytes(header(128));assertTrue(ensure());assertArrayEquals(header(128),core.readBytes())
    }
    @Test fun revokedGrantReturnsSetupAndInvalidConfigFailsBeforeAbsentGrant() {
        granted=false;assertFalse(ensure())
        assertThrows(IllegalArgumentException::class.java) {runBlocking {RetroArchCores(context).ensure(provider,game,mapOf("core_snes" to "../bad"),app)}}
    }
}
