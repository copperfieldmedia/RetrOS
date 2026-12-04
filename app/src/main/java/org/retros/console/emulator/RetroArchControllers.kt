package org.retros.console.emulator

import android.content.Context
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.provider.DocumentsContract
import android.view.InputDevice
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.retros.console.input.PhysicalControllers
import java.util.Locale
import java.util.UUID

/** A private child of the explicitly granted cores folder, never the native base config. */
class RetroArchControllers(private val context: Context) {
    private val mutex=Mutex()
    suspend fun prepare(provider: EmulatorProvider,options: Map<String,String>,app: ApplicationInfo,lowRefresh: Boolean=false): String? = mutex.withLock {
        if(options["retroarch_controller_setup"]=="false")return@withLock null
        // The native configuration contract and reservation enum are reviewed for this release.
        val version=context.packageManager.getPackageInfo(provider.packageName,0).versionName.orEmpty()
        if(!supportedVersion(version))return@withLock null
        val uri=options["retroarch_cores_${provider.packageName}"]?.let(Uri::parse) ?: return@withLock null
        require(RetroArchCores.validFolder(uri,provider.packageName,app.dataDir) &&
            context.packageManager.resolveContentProvider(uri.authority.orEmpty(),0)?.packageName==provider.packageName) {"Re-link RetroArch's cores folder to apply controller setup."}
        val folder=DocumentFile.fromTreeUri(context,uri) ?: error("RetroArch folder unavailable")
        require(folder.canRead() && folder.canWrite()) {"Re-link RetroArch's cores folder to apply controller setup."}
        val parent=DocumentsContract.getTreeDocumentId(uri)
        fun checked(file: DocumentFile,name: String): DocumentFile {
            require(file.isFile && DocumentsContract.getDocumentId(file.uri)=="$parent/$name") {"Unexpected RetroArch controller profile location."}
            return file
        }
        fun read(file: DocumentFile): String = context.contentResolver.openInputStream(file.uri)?.use {
            val bytes=ByteArray(MAX_BYTES+1);var count=0
            while(count<bytes.size) {val n=it.read(bytes,count,bytes.size-count);if(n<0)break;count+=n}
            require(count<=MAX_BYTES) {"RetroArch controller profile is too large."};String(bytes,0,count,Charsets.UTF_8)
        } ?: error("Cannot read RetroArch controller profile")
        var previous=folder.findFile(BACKUP)?.let {checked(it,BACKUP)}
        var existing=folder.findFile(FILE)?.let {checked(it,FILE)}
        // Recover an interrupted replace before calculating the next profile.
        if(existing==null && previous!=null) {
            require(owned(read(previous))) {"Unexpected RetroArch controller backup."}
            require(previous.renameTo(FILE)) {"Cannot recover RetroArch controller profile."}
            existing=folder.findFile(FILE)?.let {checked(it,FILE)} ?: error("Controller profile recovery failed")
            previous=null
        }
        val old=existing?.let(::read)
        val pads=InputDevice.getDeviceIds().asIterable().mapNotNull {id -> InputDevice.getDevice(id)?.let {
            if(PhysicalControllers.isGamepad(it.sources,it.isVirtual)) Pad(it.id,it.controllerNumber,it.vendorId,it.productId,it.name,
                it.hasKeys(*MODERN_XBOX_KEYS).all {present->present},it.motionRanges.filter {range->
                    range.isFromSource(InputDevice.SOURCE_JOYSTICK) && range.max>0 &&
                        (if(range.axis in setOf(17,18,22,23))range.min>=0 else range.min<0)
                }.map {range->range.axis}.toSet()) else null
        }}
        val base="${android.os.Environment.getExternalStorageDirectory().absolutePath}/Android/data/${provider.packageName}/files/retroarch.cfg"
        val controls=org.retros.console.input.ControllerBindings.config.value
        val nativeExit=controls.returnEnabled && org.retros.console.input.RetroArchInputPolicy.nativeExit(controls.retroArchReturn)
        val content=RetroArchDisplayTiming.merge(merge(old,base,choose(pads),options,pads.map {it.name},nativeExit),lowRefresh)
        require(content.toByteArray(Charsets.UTF_8).size<=MAX_BYTES) {"RetroArch launch profile is too large."}
        if(content!=old) {
            previous?.let {require(owned(read(it))) {"Unexpected RetroArch controller backup."};require(it.delete()) {"Cannot replace controller backup."}}
            val temporaryName="retros-controller-${UUID.randomUUID()}.tmp"
            val staged=folder.createFile("application/octet-stream",temporaryName)?.let {checked(it,temporaryName)} ?: error("Cannot create controller profile")
            try {
                context.contentResolver.openOutputStream(staged.uri,"wt")?.use {it.write(content.toByteArray(Charsets.UTF_8))} ?: error("Cannot write controller profile")
                require(read(staged)==content) {"Controller profile verification failed."}
                if(existing!=null)require(existing.renameTo(BACKUP)) {"Cannot back up controller profile."}
                require(staged.renameTo(FILE)) {"Cannot install controller profile."}
                require(folder.findFile(FILE)?.let {read(checked(it,FILE))}==content) {"Installed controller profile verification failed."}
            } finally {
                // Only our own staging file; retain the previous version for recovery.
                folder.findFile(temporaryName)?.let {checked(it,temporaryName).delete()}
            }
        }
        "$parent/$FILE"
    }
    companion object {
        const val FILE="retros-controller-v1.cfg"
        const val BACKUP="retros-controller-v1.previous.cfg"
        const val MAX_BYTES=1024*1024
        private const val MARKER="retros_controller_profile_version"
        private const val XBOX_MARKER="retros_modern_xbox_mapping"
        private const val XBOX_KEYS="retros_modern_xbox_owned_keys"
        private const val NATIVE_EXIT="retros_native_exit_profile"
        private val exitKeys=mapOf("input_quit_gamepad_combo" to "8","quit_press_twice" to "false")
        private fun exitBackup(key: String)="retros_native_exit_previous_$key"
        val MODERN_XBOX_KEYS=intArrayOf(96,97,99,100,102,103,106,107,108,109)
        private val xboxButtons=mapOf("b" to "96","a" to "97","y" to "99","x" to "100","l" to "102","r" to "103","l3" to "106","r3" to "107","select" to "109","start" to "108")
        private val xboxKeys=xboxButtons.keys.map {"input_player1_${it}_btn"}.toSet()+setOf("input_player1_r_x_plus_axis","input_player1_r_x_minus_axis","input_player1_r_y_plus_axis","input_player1_r_y_minus_axis","input_player1_l2_axis","input_player1_r2_axis")
        private val key=Regex("^\\s*([A-Za-z0-9_]+)\\s*=")
        private val ownedKeys=setOf(MARKER,"input_autodetect_enable","input_menu_toggle_gamepad_combo","android_input_disconnect_workaround",
            "input_overlay_enable","input_overlay_hide_when_gamepad_connected",
            "input_player1_device_reservation_type","input_player1_reserved_device","input_player1_joypad_index")
        data class Pad(val id: Int,val number: Int,val vendor: Int,val product: Int,val name: String,val modernXboxKeys: Boolean=false,val axes: Set<Int> = emptySet())
        fun supportedVersion(version: String)=Regex("1\\.22\\.2(?:[_+-][A-Za-z0-9._+-]+)?").matches(version)
        fun choose(pads: List<Pad>)=pads.sortedWith(compareBy<Pad> {if(it.number>0)it.number else Int.MAX_VALUE}.thenBy {it.id}).firstOrNull()
        fun reservation(pad: Pad): String {
            require(pad.vendor in 0..65535 && pad.product in 0..65535) {"Invalid controller identifier."}
            if(pad.vendor!=0 && pad.product!=0) {
                // Native menu rendering expects a label after the 9-character VID:PID.
                // 60 code points plus the VID prefix fits native's 256-byte name buffer,
                // including four-byte UTF-8 characters and the terminating NUL.
                val label=pad.name.codePoints().limit(60).toArray().joinToString("") {
                    if(it==34 || it==92 || Character.isISOControl(it)) " " else String(Character.toChars(it))
                }.trim().ifBlank {"Controller"}
                return String.format(Locale.ROOT,"%04x:%04x %s",pad.vendor,pad.product,label)
            }
            require(pad.name.isNotBlank() && pad.name.length<=160 && pad.name.toByteArray(Charsets.UTF_8).size<=255 && pad.name.none {it=='"' || it=='\\' || it.isISOControl()}) {"This controller name cannot be configured automatically. Disable automatic Player 1 setup and map it in RetroArch."}
            require(!Regex("^\\s*[0-9A-Fa-f]{1,4}:[0-9A-Fa-f]{1,4}").containsMatchIn(pad.name)) {"This controller name needs manual Player 1 setup in RetroArch."}
            return pad.name
        }
        fun owned(text: String)=text.lineSequence().count {it.trim()=="$MARKER = \"1\""}==1
        /** Preserve native saved changes; replace only keys explicitly managed by RetrOS. */
        fun merge(old: String?,base: String,pad: Pad?,options: Map<String,String>,connectedNames: List<String> = listOfNotNull(pad?.name),nativeExit: Boolean=false): String {
            require(base.startsWith('/') && base.none {it=='"' || it=='\\' || it.isISOControl()})
            require(old==null || (old.toByteArray().size<=MAX_BYTES && owned(old))) {"Controller profile already exists with an unknown format."}
            val include="#include \"$base\""
            val lines=old?.lines().orEmpty()
            require(lines.filter {it.trimStart().startsWith("#include")}.all {it.trim()==include}) {"Controller profile has custom includes. Disable automatic setup to use your original configuration."}
            val managed=linkedMapOf(MARKER to "1","input_autodetect_enable" to "true")
            val restoredExit=linkedMapOf<String,String>()
            fun value(name: String)=lines.firstOrNull {key.find(it)?.groupValues?.get(1)==name}?.substringAfter('=')?.trim()?.removeSurrounding("\"")
            val oldExit=value(NATIVE_EXIT)=="1"
            if(nativeExit || oldExit) {
                if(nativeExit)managed[NATIVE_EXIT]="1"
                exitKeys.forEach {(name,setting)->
                    val saved=if(oldExit)requireNotNull(value(exitBackup(name))) {"RetroArch exit backup is incomplete. Disable automatic setup to use your original configuration."} else value(name) ?: "inherit"
                    require(saved=="inherit" || (if(name=="quit_press_twice")saved in setOf("true","false","0","1") else Regex("[0-9]{1,3}").matches(saved))) {"Unexpected RetroArch exit setting. Disable automatic setup to keep your original configuration."}
                    if(nativeExit) {managed[name]=setting;managed[exitBackup(name)]=saved}
                    else if(saved!="inherit")restoredExit[name]=saved
                }
            }
            val oldXbox=lines.any {it.trim()=="$XBOX_MARKER = \"1\""}
            val recordedXboxKeys=lines.firstOrNull {key.find(it)?.groupValues?.get(1)==XBOX_KEYS}
                ?.substringAfter('=')?.trim()?.removeSurrounding("\"")?.split(',')?.filter {it in xboxKeys}?.toSet()
            val oldXboxKeys=if(oldXbox)recordedXboxKeys ?: xboxButtons.keys.map {"input_player1_${it}_btn"}.toSet() else emptySet()
            if(options["retroarch_xbox_auto"]!="false" && options["retroarch_player1_auto"]!="false") {
                if(pad?.let {it.vendor==0x45e && it.product==0x2e0 && it.modernXboxKeys}==true) {
                    managed[XBOX_MARKER]="1"
                    xboxButtons.forEach {(button,code)->managed["input_player1_${button}_btn"]=code}
                    if(11 in pad.axes && 14 in pad.axes) {
                        managed["input_player1_r_x_plus_axis"]="+2";managed["input_player1_r_x_minus_axis"]="-2"
                        managed["input_player1_r_y_plus_axis"]="+3";managed["input_player1_r_y_minus_axis"]="-3"
                    }
                    if(17 in pad.axes)managed["input_player1_l2_axis"]="+6" else if(23 in pad.axes)managed["input_player1_l2_axis"]="+8"
                    if(18 in pad.axes)managed["input_player1_r2_axis"]="+7" else if(22 in pad.axes)managed["input_player1_r2_axis"]="+9"
                } else if(pad==null && oldXbox) {
                    managed[XBOX_MARKER]="1"
                    lines.forEach {line->key.find(line)?.groupValues?.get(1)?.takeIf {it in oldXboxKeys}?.let {k->
                        val value=line.substringAfter('=').trim().removeSurrounding("\"")
                        if(Regex("[+-]?[0-9]{1,3}").matches(value))managed[k]=value
                    }}
                }
            }
            if(XBOX_MARKER in managed)managed[XBOX_KEYS]=managed.keys.filter {it in xboxKeys}.sorted().joinToString(",")
            // RetroArch reconnects by raw name, not hardware ID. Never merge two present names.
            managed["android_input_disconnect_workaround"]=(options["retroarch_reconnect_auto"]!="false" &&
                connectedNames.size==connectedNames.distinct().size).toString()
            if(options["retroarch_menu_auto"]!="false")managed["input_menu_toggle_gamepad_combo"]="4"
            if(options["retroarch_touch_auto"]!="false") {
                managed["input_overlay_enable"]="true";managed["input_overlay_hide_when_gamepad_connected"]="true"
            }
            if(options["retroarch_player1_auto"]!="false") {
                // Seed a valid first port. Native reallocation cannot repair a missing port 0
                // when an old P1 index duplicates P2; the VID/name reservation then moves it.
                managed["input_player1_joypad_index"]="0"
                val last=lines.firstOrNull {key.find(it)?.groupValues?.get(1)=="input_player1_reserved_device"}
                    ?.substringAfter('=')?.trim()?.removeSurrounding("\"")?.takeIf {it.isNotBlank() && it.toByteArray(Charsets.UTF_8).size<=255 && it.none {c->c=='"' || c=='\\' || c.isISOControl()}}
                val preferred=pad?.let(::reservation) ?: last
                if(preferred!=null) {managed["input_player1_device_reservation_type"]="1";managed["input_player1_reserved_device"]=preferred}
            }
            val preserved=lines.filterNot {line->val k=key.find(line)?.groupValues?.get(1)
                k in ownedKeys || k==XBOX_MARKER || k==XBOX_KEYS || k in managed || k in oldXboxKeys ||
                    k==NATIVE_EXIT || k in exitKeys.keys.map(::exitBackup) || ((oldExit || nativeExit) && k in exitKeys) || line.trim()==include
            }.joinToString("\n").trimEnd('\n')
            return buildString {
                managed.forEach {(k,v)->append("$k = \"$v\"\n")}
                if(preserved.isNotEmpty())append(preserved).append('\n')
                restoredExit.forEach {(k,v)->append("$k = \"$v\"\n")}
                append(include).append('\n')
            }.also {require(it.toByteArray().size<=MAX_BYTES) {"RetroArch controller profile is too large."}}
        }
    }
}
