package org.retros.console.frontend

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.retros.console.AppViewModel
import org.retros.console.theme.*

@Composable fun ArtworkBackupScreen(vm: AppViewModel) {
    val busy by vm.artworkBackupBusy.collectAsStateWithLifecycle()
    val status by vm.artworkBackupStatus.collectAsStateWithLifecycle()
    val games by vm.games.collectAsStateWithLifecycle()
    var replace by rememberSaveable {mutableStateOf(false)}
    val export=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")){uri->if(uri!=null)vm.artworkBackup(uri,false)}
    val import=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->if(uri!=null)vm.artworkBackup(uri,true,replace)}
    var type by rememberSaveable {mutableStateOf("scrapes")}
    val saveCollection=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")){u->if(u!=null)vm.collectionBackup(u,type,false)}
    val loadCollection=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){u->if(u!=null)vm.collectionBackup(u,type,true)}
    PageScrollColumn {
        Panel(Modifier.fillMaxWidth()){
            ChoiceRow("Backup contents",listOf("Scraped media","Save states"),if(type=="states")"Save states" else "Scraped media"){type=if(it=="Save states")"states" else "scrapes"}
            Text(if(type=="states")"All native save slots, names and previews." else "Covers, box artwork, videos, manuals and guides.")
            ConsoleButton("Save backup to device",{saveCollection.launch("RetrOS-$type.zip")},enabled=!busy,primary=true)
            ConsoleButton("Restore backup",{loadCollection.launch(arrayOf("application/zip","application/octet-stream"))},enabled=!busy)
        }

        Panel(Modifier.fillMaxWidth()) {
            Eyebrow("All systems")
            Text("${games.count {!it.demo && it.artwork.isNotBlank()}} games with artwork")
            Text("One portable file with downloaded covers, descriptions and credits. Import it after scanning your games on another device.",color=LocalTokens.current.muted)
            ConsoleButton("Back up artwork",{export.launch("RetrOS-artwork-${java.time.LocalDate.now()}.zip")},enabled=!busy,primary=true)
        }
        Panel(Modifier.fillMaxWidth()) {
            SettingToggle("Replace existing artwork","Off fills missing covers and keeps your current choices.",replace){replace=it}
            ConsoleButton("Import artwork backup",{import.launch(arrayOf("application/zip","application/octet-stream"))},enabled=!busy)
            Text("Automatically matches games on this device by ROM content, then a unique system and filename or title. Different folders and compressed copies are supported. Ambiguous matches are skipped; accounts, ROMs and save states are excluded.",color=LocalTokens.current.muted)
        }
        if(busy){LinearProgressIndicator(Modifier.fillMaxWidth());ConsoleButton("Cancel",vm::cancelArtworkBackup)}
        if(status.isNotBlank())Text(status)
    }
}
