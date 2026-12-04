package org.retros.console.frontend

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.retros.console.R
import org.retros.console.model.Game
import org.retros.console.model.Systems
import org.retros.console.theme.LocalTokens
import org.retros.console.theme.*

internal data class SystemIdentity(@param:DrawableRes val logo: Int?, val backing: Long, val info: String)

// Presentation belongs to the frontend, separate from scanning and execution contracts.
// Bundled logos and their individual sources are listed in licenses/system-logos.json.
private val systemIdentities = mapOf(
    "nes" to SystemIdentity(R.drawable.system_nes, 0xFFF3DBD7, "8-bit cartridge classics. Known as the Famicom in Japan."),
    "snes" to SystemIdentity(R.drawable.system_snes, 0xFFE4DDF1, "16-bit colour and sound, with Mode 7 rotation and scaling."),
    "gb" to SystemIdentity(R.drawable.system_gb, 0xFFD8E1AD, "Pocket-sized cartridges and a distinctive monochrome screen."),
    "gbc" to SystemIdentity(R.drawable.system_gbc, 0xFFE6D9F4, "Colour handheld gaming with support for original Game Boy games."),
    "gba" to SystemIdentity(R.drawable.system_gba, 0xFFD1C5F1, "A 32-bit handheld with a wider screen and familiar cartridges."),
    "n64" to SystemIdentity(R.drawable.system_n64, 0xFFD4E8D8, "Cartridge-based 3D worlds and four built-in controller ports."),
    "n3ds" to SystemIdentity(R.drawable.system_n3ds, 0xFF9E2945, "A circle pad, a widescreen 3D display and a lower touchscreen."),
    "nds" to SystemIdentity(R.drawable.system_nds, 0xFFE2E6ED, "Dual screens, touch controls and wireless local multiplayer."),
    "virtualboy" to SystemIdentity(R.drawable.system_virtualboy, 0xFF27191E, "A tabletop stereoscopic system with red-and-black 3D visuals."),
    "gamecube" to SystemIdentity(R.drawable.system_gamecube, 0xFFC7B8EA, "Compact optical discs, four controller ports and a carry handle."),
    "wii" to SystemIdentity(R.drawable.system_wii, 0xFFE0F4FB, "Motion-controlled play built around the Wii Remote."),
    "wiiu" to SystemIdentity(R.drawable.system_wiiu, 0xFFD7F2F7, "Nintendo's 2012 console pairs the television with a touchscreen GamePad."),
    "switch" to SystemIdentity(R.drawable.system_switch, 0xFFE60012, "A hybrid handheld and home console with detachable Joy-Con controllers."),
    "mastersystem" to SystemIdentity(R.drawable.system_mastersystem, 0xFFF0D7D5, "SEGA's 8-bit cartridge console, from the Mark III family."),
    "sg-1000" to SystemIdentity(R.drawable.system_sg1000, 0xFFE6E7DF, "SEGA's first home console, released in Japan in 1983."),
    "megadrive" to SystemIdentity(R.drawable.system_megadrive, 0xFF13191A, "16-bit arcade-style action. Known as the Genesis in North America."),
    "gamegear" to SystemIdentity(R.drawable.system_gamegear, 0xFFD2E0F4, "SEGA's colour handheld, with a backlit screen."),
    "segacd" to SystemIdentity(R.drawable.system_segacd, 0xFFCBD9E9, "A Mega Drive add-on bringing CD audio and disc-based games."),
    "32x" to SystemIdentity(R.drawable.system_s32x, 0xFFF1D6BF, "A cartridge-slot expansion adding 32-bit processing to Mega Drive."),
    "saturn" to SystemIdentity(R.drawable.system_saturn, 0xFFD0DEEE, "A CD-based SEGA console built for both 2D and 3D games."),
    "dreamcast" to SystemIdentity(R.drawable.system_dreamcast, 0xFFF4DCC9, "SEGA's final home console, with GD-ROM discs and VMU memory cards."),
    "psx" to SystemIdentity(R.drawable.system_psx, 0xFFDADCE4, "Sony's original CD-based console brought 3D gaming to the living room."),
    "ps2" to SystemIdentity(R.drawable.system_ps2, 0xFFD0DDF4, "DVD-based games and films, plus a vast home-console library."),
    "psp" to SystemIdentity(R.drawable.system_psp, 0xFFCFDFE9, "Widescreen portable PlayStation gaming on UMD discs."),
    "pcengine" to SystemIdentity(R.drawable.system_pcengine, 0xFFF3DED4, "A compact HuCard console, also known as the TurboGrafx-16."),
    "pcecd" to SystemIdentity(R.drawable.system_pcengine, 0xFFEAD5DA, "The PC Engine's CD-ROM expansion, adding disc storage and CD audio."),
    "atari2600" to SystemIdentity(R.drawable.system_atari2600, 0xFFEAD0B2, "An early cartridge console with a joystick and one fire button."),
    "atari5200" to SystemIdentity(R.drawable.system_atari5200, 0xFFDAE1F4, "Atari's follow-up console, with analogue sticks and keypad controls."),
    "atari7800" to SystemIdentity(R.drawable.system_atari7800, 0xFFE6D6D4, "Arcade-inspired games, plus support for most Atari 2600 cartridges."),
    "lynx" to SystemIdentity(R.drawable.system_lynx, 0xFF292635, "A colour handheld with a backlit screen and linked multiplayer."),
    "jaguar" to SystemIdentity(R.drawable.system_jaguar, 0xFF2A1920, "Atari's final home console, with a distinctive keypad controller."),
    "neogeo" to SystemIdentity(R.drawable.system_neogeo, 0xFFF0DB9D, "SNK's arcade hardware at home, famous for fighters and large cartridges."),
    "ngp" to SystemIdentity(R.drawable.system_ngp, 0xFFD6E5F1, "SNK's pocket-sized handheld family, including Neo Geo Pocket Color."),
    "wonderswan" to SystemIdentity(R.drawable.system_wonderswan, 0xFFE2DCEB, "Bandai's handheld family, designed for horizontal or vertical play."),
    "arcade" to SystemIdentity(null, 0xFF5C2859, "Coin-operated classics from many arcade boards and manufacturers."),
    "msx" to SystemIdentity(R.drawable.system_msx, 0xFF10101C, "A shared home-computer standard, with cartridge and disk games."),
    "c64" to SystemIdentity(R.drawable.system_c64, 0xFFE9DFC9, "Commodore's 8-bit home computer, known for its SID sound chip."),
    "spectrum" to SystemIdentity(R.drawable.system_spectrum, 0xFF20232B, "Sinclair's colourful 8-bit home-computer family, with a rich tape library."),
    "android" to SystemIdentity(null, 0xFF265849, "Games installed on this device, running natively on Android."),
    "pc" to SystemIdentity(null, 0xFF244A72, "PC games launched through separately installed compatibility runtimes."),
    "stream" to SystemIdentity(null, 0xFF443A76, "Remote play through streaming providers. Games run on another device."),
    "unknown" to SystemIdentity(null, 0xFF414757, "Choose a system for these games to set up the right emulator.")
)

internal fun systemIdentity(id: String): SystemIdentity = systemIdentities[id]
    ?: SystemIdentity(null, 0xFF414757, "Browse games and choose a compatible emulator for this system.")

@Composable fun SystemsScreen(games: List<Game>, folders: () -> Unit, open: (String) -> Unit) {
    val t = LocalTokens.current
    val counts = remember(games) { games.filterNot { it.missing }.groupingBy { it.systemId }.eachCount() }
    val systems=remember(counts){Systems.all.filter {it.id in counts}}
    AdaptiveCardRows(systems,180.dp,10.dp,keyOf={it.id},empty={
        EmptyPanel("No systems yet", "Add a folder containing games.", "Manage folders", folders)
    }) {system ->
            val identity = systemIdentity(system.id)
            val source = remember { MutableInteractionSource() }
            val focused by source.collectIsFocusedAsState()
            val shape = RoundedCornerShape(t.radius)
            FocusScene(focused,system=system.id)
            Column(Modifier.coverResponse(focused,shape).pressResponse(source).consoleFocusOutline(focused,shape)
                .clip(shape).glassSurface(shape,if(focused)t.elevated else t.panel).border(1.dp,t.border.copy(alpha=.70f),shape)
                .clickable(source, null,onClick=soundedAction { open(system.id) })
                .semantics(mergeDescendants = true) { contentDescription = "Browse ${system.name} games" }) {
                Box(Modifier.fillMaxWidth().height(112.dp).background(Color(identity.backing)).padding(16.dp), contentAlignment = Alignment.Center) {
                    if (identity.logo != null) Image(painterResource(identity.logo), contentDescription = null,
                        modifier = Modifier.fillMaxSize().iconResponse(focused,large=true), contentScale = ContentScale.Fit)
                    else Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Icon(when(system.id) {
                            "android" -> Icons.Outlined.Android
                            "pc" -> Icons.Outlined.Computer
                            "stream" -> Icons.Outlined.CloudQueue
                            "arcade" -> Icons.Outlined.SportsEsports
                            else -> Icons.AutoMirrored.Outlined.HelpOutline
                        }, null, tint = Color.White, modifier = Modifier.size(42.dp))
                        Text(system.shortName.uppercase(), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    }
                }
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(system.name, color = t.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Text(listOf(system.maker, system.year).filter { it.isNotBlank() }.joinToString(" · "), color = t.accentText, fontSize = 11.sp)
                    Text(identity.info, color = t.muted, fontSize = 12.sp, lineHeight = 17.sp)
                    val count = counts[system.id] ?: 0
                    Text("$count ${if (count == 1) "game" else "games"}  →", color = t.accentText, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
    }
}
