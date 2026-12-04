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

@OptIn(ExperimentalLayoutApi::class)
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
    val t=LocalTokens.current
    PageScrollColumn(verticalArrangement=Arrangement.spacedBy(16.dp)) {
        Panel(Modifier.fillMaxWidth()) {
            Eyebrow("Collection backup")
            ChoiceRow("Backup contents",listOf("Scraped media","Save states"),if(type=="states")"Save states" else "Scraped media"){type=if(it=="Save states")"states" else "scrapes"}
            Text(if(type=="states")"All native save slots, names and previews." else "Covers, box artwork, videos, manuals and guides.",color=t.muted)
            FlowRow(Modifier.padding(top=4.dp),horizontalArrangement=Arrangement.spacedBy(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                ConsoleButton("Save backup to device",{saveCollection.launch("RetrOS-$type.zip")},enabled=!busy,primary=true)
                ConsoleButton("Restore backup",{loadCollection.launch(arrayOf("application/zip","application/octet-stream"))},enabled=!busy)
            }
        }

        Panel(Modifier.fillMaxWidth()) {
            Eyebrow("Artwork backup")
            Text("${games.count {!it.demo && it.artwork.isNotBlank()}} games with artwork")
            Text("Take covers, descriptions and credits to another device. Scan its games before importing so RetrOS can match them.",color=t.muted)
            SettingToggle("Replace existing artwork","When off, import only fills missing covers.",replace){replace=it}
            FlowRow(Modifier.padding(top=4.dp),horizontalArrangement=Arrangement.spacedBy(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                ConsoleButton("Back up artwork",{export.launch("RetrOS-artwork-${java.time.LocalDate.now()}.zip")},enabled=!busy,primary=true)
                ConsoleButton("Import artwork backup",{import.launch(arrayOf("application/zip","application/octet-stream"))},enabled=!busy)
            }
        }
        if(busy || status.isNotBlank())Panel(Modifier.fillMaxWidth()) {
            if(status.isNotBlank())Text(status)
            if(busy){LinearProgressIndicator(Modifier.fillMaxWidth());ConsoleButton("Cancel",vm::cancelArtworkBackup)}
        }
    }
}
