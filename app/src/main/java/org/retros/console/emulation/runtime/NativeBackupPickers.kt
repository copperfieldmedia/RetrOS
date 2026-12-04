package org.retros.console.emulation.runtime

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import org.json.JSONObject
import org.retros.console.emulation.catalog.*

internal enum class NativeBackupOperation(val usesSlot: Boolean) {
    EXPORT_STATE(true), IMPORT_STATE(true), EXPORT_BATTERY(false), IMPORT_BATTERY(false)
}

internal data class NativeBackupRequest(val operation: NativeBackupOperation, val sessionIdentity: String, val slot: Int?) {
    init {
        require(sessionIdentity.isNotBlank() && sessionIdentity.length <= 160)
        require(if (operation.usesSlot) slot != null && slot in 0 until StateGallery.SLOT_COUNT else slot == null)
    }
    fun encode(): String = JSONObject().put("schemaVersion", 1).put("operation", operation.name).put("session", sessionIdentity)
        .put("slot", slot ?: JSONObject.NULL).toString()
    companion object {
        fun parse(raw: String): NativeBackupRequest {
            val value = boundedJsonObject(raw, 2048)
            value.only("schemaVersion", "operation", "session", "slot")
            require(value.integer("schemaVersion", 1, 1) == 1 && value.has("slot"))
            val operation = NativeBackupOperation.valueOf(value.text("operation", 24))
            val slot = if (value.isNull("slot")) null else value.integer("slot", 0, StateGallery.SLOT_COUNT-1)
            return NativeBackupRequest(operation, value.text("session", 160), slot)
        }
    }
}

internal data class NativeBackupPickerControls(
    val slot: Int, val pending: Boolean, val nextSlot: () -> Unit, val selectSlot: (Int)->Unit, val launch: (NativeBackupOperation) -> Unit
)

/** Register outside any session-generation key. Pending identity/slot and launcher keys survive recreation together. */
@Composable internal fun rememberNativeBackupPickers(
    currentSession: () -> String?,
    onResult: (NativeBackupRequest, Uri) -> Unit,
    onRejected: (String) -> Unit
): NativeBackupPickerControls {
    var slot by rememberSaveable { mutableIntStateOf(0) }
    var pendingRaw by rememberSaveable { mutableStateOf<String?>(null) }
    val sessionNow by rememberUpdatedState(currentSession)
    val deliver by rememberUpdatedState(onResult)
    val reject by rememberUpdatedState(onRejected)
    fun complete(operation: NativeBackupOperation, uri: Uri?) {
        val request = pendingRaw?.let { runCatching { NativeBackupRequest.parse(it) }.getOrNull() }
        if (request == null || request.operation != operation) {
            if (uri != null) reject("This file selection no longer has a matching backup request. No save was changed.")
            return
        }
        pendingRaw = null
        if (uri == null) return
        // Query the live owner at delivery, not a possibly stale recomposition snapshot.
        if (request.sessionIdentity != sessionNow()) {
            reject("The game session changed while the file picker was open. No save was changed; choose the backup again.")
            return
        }
        request.slot?.let { slot = it }
        deliver(request, uri)
    }
    LaunchedEffect(pendingRaw) {
        if (pendingRaw != null && runCatching { NativeBackupRequest.parse(pendingRaw!!) }.isFailure) {
            pendingRaw = null
            reject("The pending backup request could not be restored. No save was changed; choose the backup again.")
        }
    }
    val exportState = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { complete(NativeBackupOperation.EXPORT_STATE, it) }
    val importState = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { complete(NativeBackupOperation.IMPORT_STATE, it) }
    val exportBattery = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { complete(NativeBackupOperation.EXPORT_BATTERY, it) }
    val importBattery = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { complete(NativeBackupOperation.IMPORT_BATTERY, it) }
    return NativeBackupPickerControls(slot, pendingRaw != null, { slot = (slot + 1) % StateGallery.SLOT_COUNT }, {require(it in 0 until StateGallery.SLOT_COUNT);slot=it}) { operation ->
        val identity = sessionNow()
        if (identity == null) reject("The game session is no longer available for this backup operation.")
        else if (pendingRaw != null) reject("Finish or cancel the open file picker before starting another backup operation.")
        else {
            val request = NativeBackupRequest(operation, identity, if (operation.usesSlot) slot else null)
            pendingRaw = request.encode()
            runCatching {
                when (operation) {
                    NativeBackupOperation.EXPORT_STATE -> exportState.launch("retros-state-${request.slot!! + 1}.rsave")
                    NativeBackupOperation.IMPORT_STATE -> importState.launch(arrayOf("application/octet-stream", "*/*"))
                    NativeBackupOperation.EXPORT_BATTERY -> exportBattery.launch("retros-battery.rbackup")
                    NativeBackupOperation.IMPORT_BATTERY -> importBattery.launch(arrayOf("application/octet-stream", "*/*"))
                }
            }.onFailure { pendingRaw = null; reject("The file picker could not be opened. No save was changed.") }
        }
    }
}
