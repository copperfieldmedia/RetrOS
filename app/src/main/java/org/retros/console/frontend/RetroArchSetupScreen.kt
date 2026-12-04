package org.retros.console.frontend

import android.content.Intent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.retros.console.AppViewModel
import org.retros.console.data.Settings
import org.retros.console.emulator.*
import org.retros.console.model.Game
import org.retros.console.theme.*

@Composable fun RetroArchSetupScreen(vm: AppViewModel,settings: Settings,game: Game?,providerId: String,link: ()->Unit,play: ()->Unit) {
    val context=LocalContext.current
    val provider=ProviderCatalog.all.firstOrNull {it.id==providerId} ?: return
    val linked=settings.values[vm.emulators.cores.folderKey(provider)].orEmpty().isNotBlank()
    PageLazyColumn(verticalArrangement=Arrangement.spacedBy(16.dp),contentPadding=PaddingValues(bottom=16.dp)) {
        item {Panel(Modifier.fillMaxWidth()) {
            Text("${provider.name} setup",fontWeight=FontWeight.SemiBold)
            if(game!=null)Text("${game.title} · ${runCatching {RetroArchCores.coreName(game,settings.values).removeSuffix("_libretro_android.so")}.getOrDefault("Choose a valid core in Emulators")}")
            Text("RetrOS checks the required core before opening your game and downloads it from Libretro if missing.",color=LocalTokens.current.muted)
            Text("1. Open RetroArch once and allow its storage access. Let initial setup finish, then use Main Menu → Quit RetroArch to return.",color=LocalTokens.current.muted)
            ConsoleButton("Initialise RetroArch",{runCatching {context.startActivity(context.packageManager.getLaunchIntentForPackage(provider.packageName) ?: error("Not installed"))}.onFailure {vm.notify("Install ${provider.name} first.")}})
            Text("2. Link its cores folder. In Android's picker, choose ${provider.name} → cores → Use this folder. This is a one-time Android permission.",color=LocalTokens.current.muted)
            ConsoleButton(if(linked) "Relink core folder" else "Link core folder",link,primary=!linked)
            Text(if(linked) "Core folder saved. Access is checked again when you play; relink it if Android has revoked permission." else "If your RetroArch build does not expose this folder, use its Online Updater → Core Downloader, then link a compatible build's core folder.",color=LocalTokens.current.muted)
            SettingToggle("Download missing cores","Official Libretro downloads; existing cores are kept.",settings.values["retroarch_auto_cores"]!="false") {vm.option("retroarch_auto_cores",it.toString())}
            if(game!=null)ConsoleButton("Continue to game",play,primary=true,enabled=linked)
        }}
        item {Panel(Modifier.fillMaxWidth()) {
            Text("Before returning to a game",fontWeight=FontWeight.SemiBold)
            Text("RetroArch 1.22.2 exits its old session when a different game is sent to it. Use Quit RetroArch before switching games; if it immediately returns here, press Play once more. BIOS files and emulator sign-in are configured inside RetroArch.",color=LocalTokens.current.muted)
        }}
    }
}
