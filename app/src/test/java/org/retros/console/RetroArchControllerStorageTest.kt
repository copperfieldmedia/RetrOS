package org.retros.console

import android.Manifest
import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsProvider
import androidx.documentfile.provider.DocumentFile
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.retros.console.emulator.ProviderCatalog
import org.retros.console.emulator.RetroArchControllers
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowContentResolver
import org.robolectric.shadows.ShadowEnvironment
import java.io.File
import java.io.FileNotFoundException
import java.util.UUID

/** Exercises production SAF preparation against synthetic, private cache-backed files. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE, application = Application::class,
    shadows = [RetroArchControllerStorageTest.DeviceStorageEnvironment::class])
class RetroArchControllerStorageTest {
    private lateinit var context: PermissionContext
    private lateinit var storage: File
    private lateinit var documents: ProfileDocumentsProvider
    private val tree = DocumentsContract.buildTreeDocumentUri(AUTHORITY, ROOT)
    private val provider = ProviderCatalog.all.first { it.id == "retroarch" }
    private val app = ApplicationInfo().apply { packageName = PACKAGE; dataDir = DATA }
    private val options get() = mapOf("retroarch_cores_$PACKAGE" to tree.toString())

    @Before fun setup() {
        context = PermissionContext(ApplicationProvider.getApplicationContext())
        storage = File(context.cacheDir, "controller-profile-${UUID.randomUUID()}").apply { mkdirs() }
        documents = ProfileDocumentsProvider(storage, context)
        val info = installOwner(PACKAGE)
        documents.attachInfo(context, info)
        // Robolectric sends the legacy query overload directly, unlike Binder's
        // API 26+ query-arguments conversion. Delegate all real document operations.
        ShadowContentResolver.registerProviderInternal(AUTHORITY,
            LegacyQueryBridge(documents).apply { attachInfo(context, info) })
        val root = DocumentFile.fromTreeUri(context, tree)!!
        assertTrue("Fixture root must be readable", root.canRead())
        assertTrue("Fixture root must be writable", root.canWrite())
        assertEquals(PACKAGE, context.packageManager.resolveContentProvider(AUTHORITY, 0)?.packageName)
        assertEquals("Platform config paths must be Android paths, not the Windows test host",
            "/storage/emulated/0", Environment.getExternalStorageDirectory().absolutePath)
    }

    @After fun cleanup() { storage.walkBottomUp().forEach { it.delete() } }

    private fun installOwner(owner: String): ProviderInfo {
        val info = ProviderInfo().apply {
            authority = AUTHORITY; packageName = owner; exported = true; grantUriPermissions = true
            readPermission = Manifest.permission.MANAGE_DOCUMENTS
            writePermission = Manifest.permission.MANAGE_DOCUMENTS
        }
        val packages = shadowOf(context.packageManager)
        packages.removePackage("untrusted.documents")
        packages.installPackage(PackageInfo().apply {
            packageName = PACKAGE; versionName = "1.22.2_GIT"; applicationInfo = app
            providers = if (owner == PACKAGE) arrayOf(info) else emptyArray()
        })
        // installPackage correctly assigns provider ownership to its package;
        // therefore model a foreign owner as an actual different package.
        if (owner != PACKAGE) packages.installPackage(PackageInfo().apply {
            packageName = owner
            applicationInfo = ApplicationInfo().apply { packageName = owner }
            providers = arrayOf(info)
        })
        return info
    }

    private fun prepare(extra: Map<String, String> = emptyMap()): String? = runBlocking {
        // A new instance also demonstrates that recovery needs no old in-memory job.
        RetroArchControllers(context).prepare(provider, options + extra, app)
    }

    @Test fun createsOnlyPrivateProfileAndReusesItWithoutTouchingExistingCore() {
        val core = byteArrayOf(0x7f, 69, 76, 70, 1, 2, 3)
        documents.put("synthetic_libretro_android.so", core)
        assertEquals("$ROOT/${RetroArchControllers.FILE}", prepare())
        val profile = documents.text(RetroArchControllers.FILE)
        assertTrue(RetroArchControllers.owned(profile))
        assertTrue(profile.contains("input_autodetect_enable = \"true\""))
        assertEquals(1, profile.lineSequence().count { it.startsWith("#include ") })
        assertTrue(profile.contains("/Android/data/$PACKAGE/files/retroarch.cfg"))
        assertArrayEquals(core, documents.bytes("synthetic_libretro_android.so"))
        assertEquals(setOf("synthetic_libretro_android.so", RetroArchControllers.FILE), documents.names())
        val mutations = documents.mutations.toList()
        assertEquals("$ROOT/${RetroArchControllers.FILE}", prepare())
        assertEquals("Unchanged preparation must not rewrite the profile", mutations, documents.mutations)
        assertArrayEquals(core, documents.bytes("synthetic_libretro_android.so"))
    }

    @Test fun slowDisplayProfileRestoresVsyncThroughRealSafPreparation() = runBlocking {
        prepare()
        val original=documents.text(RetroArchControllers.FILE)+"video_vsync = \"true\"\naudio_latency = \"128\"\n"
        documents.put(RetroArchControllers.FILE,original.toByteArray())
        RetroArchControllers(context).prepare(provider,options,app,lowRefresh=true)
        assertTrue(documents.text(RetroArchControllers.FILE).contains("video_vsync = \"false\""))
        assertTrue(documents.text(RetroArchControllers.FILE).contains("retros_low_refresh_previous_vsync = \"true\""))
        prepare()
        val restored=documents.text(RetroArchControllers.FILE)
        assertTrue(restored.contains("video_vsync = \"true\""))
        assertTrue(restored.contains("audio_latency = \"128\""))
        assertFalse(restored.contains("retros_low_refresh_"))
        assertEquals(1,restored.lineSequence().count {it.startsWith("video_vsync")})
    }

    @Test fun unknownProfileCollisionIsNotAdoptedOrOverwritten() {
        val original = "video_smooth = \"false\"\n".toByteArray()
        documents.put(RetroArchControllers.FILE, original)
        assertThrows(IllegalArgumentException::class.java) { prepare() }
        assertArrayEquals(original, documents.bytes(RetroArchControllers.FILE))
        assertTrue(documents.mutations.isEmpty())
        assertEquals(setOf(RetroArchControllers.FILE), documents.names())
    }

    @Test fun revokedReadOrWriteGrantLeavesEveryFileUnchanged() {
        prepare()
        val original = documents.bytes(RetroArchControllers.FILE)
        val mutations = documents.mutations.toList()
        context.allowRead = false
        assertThrows(IllegalArgumentException::class.java) { prepare() }
        context.allowRead = true; context.allowWrite = false
        assertThrows(IllegalArgumentException::class.java) { prepare() }
        assertEquals(mutations, documents.mutations)
        assertArrayEquals(original, documents.bytes(RetroArchControllers.FILE))
    }

    @Test fun wrongProviderOwnerAndWrongTreeFailBeforeAnyStorageMutation() {
        installOwner("untrusted.documents")
        assertEquals("Fixture must expose the wrong owner", "untrusted.documents",
            context.packageManager.resolveContentProvider(AUTHORITY, 0)?.packageName)
        assertThrows(IllegalArgumentException::class.java) { prepare() }
        installOwner(PACKAGE)
        val parentTree = DocumentsContract.buildTreeDocumentUri(AUTHORITY, DATA)
        assertThrows(IllegalArgumentException::class.java) {
            prepare(mapOf("retroarch_cores_$PACKAGE" to parentTree.toString()))
        }
        assertTrue(documents.mutations.isEmpty())
        assertTrue(documents.names().isEmpty())
    }

    @Test fun failedCommitRetainsPreviousProfileAndNextPreparationRecoversIt() {
        prepare()
        val previous = documents.text(RetroArchControllers.FILE).replace("#include ",
            "video_smooth = \"false\"\ncustom_native_setting = \"retained\"\n#include ")
        documents.put(RetroArchControllers.FILE, previous.toByteArray())
        documents.failNextCommit = true
        val changed = mapOf("retroarch_menu_auto" to "false")
        assertThrows(IllegalArgumentException::class.java) { prepare(changed) }
        assertEquals(setOf(RetroArchControllers.BACKUP), documents.names())
        assertEquals(previous, documents.text(RetroArchControllers.BACKUP))
        assertEquals("$ROOT/${RetroArchControllers.FILE}", prepare(changed))
        val recovered = documents.text(RetroArchControllers.FILE)
        assertTrue(recovered.contains("video_smooth = \"false\""))
        assertTrue(recovered.contains("custom_native_setting = \"retained\""))
        assertFalse(recovered.contains("input_menu_toggle_gamepad_combo"))
        assertEquals(previous, documents.text(RetroArchControllers.BACKUP))
        assertTrue(documents.mutations.contains("rename:${RetroArchControllers.BACKUP}->${RetroArchControllers.FILE}"))
        assertFalse("Owned temporary file must be cleaned after failure", documents.names().any { it.endsWith(".tmp") })
    }

    @Test fun nativeSavedExtraEntriesSurviveAnActualSafReplacement() {
        prepare()
        val nativeSaved = documents.text(RetroArchControllers.FILE).replace("#include ",
            "video_smooth = \"false\"\ninput_player2_joypad_index = \"3\"\n#include ")
        documents.put(RetroArchControllers.FILE, nativeSaved.toByteArray())
        prepare(mapOf("retroarch_touch_auto" to "false"))
        val updated = documents.text(RetroArchControllers.FILE)
        assertTrue(updated.contains("video_smooth = \"false\""))
        assertTrue(updated.contains("input_player2_joypad_index = \"3\""))
        assertFalse(updated.contains("input_overlay_enable"))
        assertFalse(updated.contains("input_overlay_hide_when_gamepad_connected"))
        assertEquals(nativeSaved, documents.text(RetroArchControllers.BACKUP))
    }

    @Test fun overallOptOutNeverAccessesOrChangesThePrivateProfile() {
        documents.put(RetroArchControllers.FILE, "Unowned user data".toByteArray())
        context.allowRead = false; context.allowWrite = false
        assertNull(prepare(mapOf("retroarch_controller_setup" to "false")))
        assertTrue(documents.mutations.isEmpty())
        assertEquals("Unowned user data", documents.text(RetroArchControllers.FILE))
    }

    private class PermissionContext(base: Context) : ContextWrapper(base) {
        var allowRead = true
        var allowWrite = true
        override fun checkCallingOrSelfUriPermission(uri: Uri, modeFlags: Int): Int {
            val read = modeFlags and android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION != 0
            val write = modeFlags and android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION != 0
            return if ((!read || allowRead) && (!write || allowWrite)) PackageManager.PERMISSION_GRANTED
                else PackageManager.PERMISSION_DENIED
        }
    }

    private class ProfileDocumentsProvider(private val storage: File, private val permissions: PermissionContext) : DocumentsProvider() {
        private val files = linkedMapOf<String, File>()
        val mutations = mutableListOf<String>()
        var failNextCommit = false
        override fun onCreate() = true
        fun names() = files.keys.toSet()
        fun bytes(name: String) = files.getValue(name).readBytes()
        fun text(name: String) = String(bytes(name), Charsets.UTF_8)
        fun put(name: String, bytes: ByteArray) {
            files.getOrPut(name) { File(storage, UUID.randomUUID().toString()) }.writeBytes(bytes)
        }
        private fun name(id: String): String {
            require(id.startsWith("$ROOT/") && id.substringAfter("$ROOT/").none { it == '/' || it == '\\' })
            return id.substringAfter("$ROOT/")
        }
        private fun access(write: Boolean = false) {
            if (!permissions.allowRead || (write && !permissions.allowWrite)) throw SecurityException("Controlled revoked grant")
        }
        override fun queryRoots(projection: Array<out String>?): Cursor = MatrixCursor(projection ?: arrayOf(DocumentsContract.Root.COLUMN_ROOT_ID))
        override fun queryDocument(documentId: String, projection: Array<out String>?): Cursor {
            access()
            if (documentId != ROOT && name(documentId) !in files) throw FileNotFoundException("Fixture absent")
            return cursor(projection, listOf(documentId))
        }
        override fun queryChildDocuments(parentDocumentId: String, projection: Array<out String>?, sortOrder: String?): Cursor {
            access(); require(parentDocumentId == ROOT)
            return cursor(projection, files.keys.map { "$ROOT/$it" })
        }
        override fun isChildDocument(parentDocumentId: String, documentId: String) = parentDocumentId == ROOT && documentId.startsWith("$ROOT/")
        override fun openDocument(documentId: String, mode: String, signal: CancellationSignal?): ParcelFileDescriptor {
            access(mode != "r")
            return ParcelFileDescriptor.open(files[name(documentId)] ?: throw FileNotFoundException("Fixture absent"), ParcelFileDescriptor.parseMode(mode))
        }
        override fun createDocument(parentDocumentId: String, mimeType: String, displayName: String): String {
            access(true); require(parentDocumentId == ROOT && mimeType == "application/octet-stream")
            require(displayName !in files && '/' !in displayName && '\\' !in displayName)
            put(displayName, byteArrayOf()); mutations += "create:$displayName"
            return "$ROOT/$displayName"
        }
        override fun renameDocument(documentId: String, displayName: String): String {
            access(true)
            val from = name(documentId)
            if (failNextCommit && from.endsWith(".tmp") && displayName == RetroArchControllers.FILE) {
                failNextCommit = false; throw FileNotFoundException("Controlled commit failure")
            }
            require(displayName !in files && '/' !in displayName && '\\' !in displayName)
            files[displayName] = files.remove(from) ?: throw FileNotFoundException("Fixture absent")
            mutations += "rename:$from->$displayName"
            return "$ROOT/$displayName"
        }
        override fun deleteDocument(documentId: String) {
            access(true)
            val name = name(documentId)
            check((files.remove(name) ?: throw FileNotFoundException("Fixture absent")).delete())
            mutations += "delete:$name"
        }
        private fun cursor(projection: Array<out String>?, ids: List<String>): Cursor {
            val columns = projection ?: arrayOf("document_id", "_display_name", "mime_type", "flags", "_size")
            return MatrixCursor(columns).apply {
                ids.forEach { id -> addRow(columns.map<String, Any?> { column -> when (column) {
                    "document_id" -> id
                    "_display_name" -> if (id == ROOT) "cores" else name(id)
                    "mime_type" -> if (id == ROOT) DocumentsContract.Document.MIME_TYPE_DIR else "application/octet-stream"
                    "flags" -> DocumentsContract.Document.FLAG_SUPPORTS_WRITE or DocumentsContract.Document.FLAG_SUPPORTS_DELETE or
                        if (id == ROOT) DocumentsContract.Document.FLAG_DIR_SUPPORTS_CREATE else DocumentsContract.Document.FLAG_SUPPORTS_RENAME
                    "_size" -> if (id == ROOT) 0L else files.getValue(name(id)).length()
                    else -> null
                }}.toTypedArray()) }
            }
        }
    }

    private class LegacyQueryBridge(private val delegate: DocumentsProvider) : ContentProvider() {
        override fun onCreate() = true
        override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = delegate.query(uri, projection, Bundle(), null)
        override fun getType(uri: Uri): String? = delegate.getType(uri)
        override fun call(method: String, arg: String?, extras: Bundle?): Bundle? = delegate.call(method, arg, extras)
        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? = delegate.openFile(uri, mode)
        override fun insert(uri: Uri, values: ContentValues?): Uri? = throw UnsupportedOperationException()
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = throw UnsupportedOperationException()
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = throw UnsupportedOperationException()
    }

    /** Only the platform path is synthetic; profile bytes still use real cache files. */
    @Implements(Environment::class)
    class DeviceStorageEnvironment : ShadowEnvironment() {
        companion object {
            @Implementation(methodName = "getExternalStorageDirectory") @JvmStatic
            fun deviceStorageDirectory(): File = object : File("/storage/emulated/0") {
                override fun getAbsolutePath() = "/storage/emulated/0"
            }
        }
    }

    companion object {
        private const val PACKAGE = "com.retroarch"
        private const val AUTHORITY = "$PACKAGE.documents"
        private const val DATA = "/data/user/0/$PACKAGE"
        private const val ROOT = "$DATA/cores"
    }
}
