package org.retros.console.library

import org.retros.console.model.Systems
import java.util.Locale

/** Folder names are explicit platform hints; filenames are never matched as folders. */
object SystemFolders {
    fun folderName(system: String)=when(system) {
        "unknown"->"Unsorted games"
        "gb"->"Nintendo Game Boy";"gbc"->"Nintendo Game Boy Color";"gba"->"Nintendo Game Boy Advance"
        "megadrive"->"SEGA Mega Drive - Genesis";"segacd"->"SEGA Mega-CD - Sega CD"
        "pcengine"->"NEC PC Engine - TurboGrafx-16";"pcecd"->"NEC PC Engine CD"
        "psx"->"Sony PlayStation";"ps2"->"Sony PlayStation 2";"psp"->"Sony PlayStation Portable"
        "neogeo"->"SNK Neo Geo";"ngp"->"SNK Neo Geo Pocket";"switch"->"Nintendo Switch"
        else->RomFolderCatalog.labels[system] ?: Systems.byId(system).name
    }
    val systems=Systems.all.filter {it.id !in setOf("unknown","pc","android","stream")}
    private fun key(value: String)=value.lowercase(Locale.ROOT).filter {it.isLetterOrDigit()}
    private val aliases=mapOf(
        "nes" to listOf("Nintendo NES","Famicom","Nintendo Famicom","fds","Nintendo - Nintendo Entertainment System"),
        "snes" to listOf("Super Famicom","Super Nintendo Entertainment System","Nintendo SNES","Nintendo - Super Nintendo Entertainment System","sfc","snesna"),
        "gb" to listOf("Nintendo Game Boy"),
        "gbc" to listOf("Nintendo Game Boy Color"),
        "gba" to listOf("Nintendo Game Boy Advance"),
        "n3ds" to listOf("Nintendo 3DS","New Nintendo 3DS","Nintendo - Nintendo 3DS","3ds"),
        "nds" to listOf("Nintendo DS","NDS"),
        "n64" to listOf("Nintendo - Nintendo 64"),
        "virtualboy" to listOf("Nintendo Virtual Boy"),
        "gamecube" to listOf("GameCube","GCN","gc"),
        "wii" to listOf("Wii"),
        "wiiu" to listOf("Wii U","Nintendo Wii U"),
        "sg-1000" to listOf("SG1000","Sega SG-1000","Othello Multivision"),
        "mastersystem" to listOf("Sega Master System","SMS"),
        "megadrive" to listOf("Genesis","Sega Genesis","Mega Drive","Sega Mega Drive","megadrivejp"),
        "gamegear" to listOf("Sega Game Gear"),
        "segacd" to listOf("Sega CD","Mega CD","Sega Mega CD","megacd","megacdjp"),
        "32x" to listOf("Sega 32X","sega32x","sega32xjp","sega32xna"),
        "saturn" to listOf("Sega Saturn","saturnjp"),
        "dreamcast" to listOf("Sega Dreamcast"),
        "psx" to listOf("PS1","Sony PlayStation","PlayStation 1"),
        "ps2" to listOf("Sony PlayStation 2"),
        "psp" to listOf("Sony PSP","Sony PlayStation Portable"),
        "pcengine" to listOf("PC Engine","TurboGrafx 16","PCE"),
        "pcecd" to listOf("TurboGrafx CD","PC Engine CD","pcenginecd","tg-cd"),
        "neogeo" to listOf("Neo Geo","NeoGeo AES","NeoGeo MVS"),
        "ngp" to listOf("Neo Geo Pocket","Neo Geo Pocket Color","ngpc"),
        "wonderswan" to listOf("WonderSwan Color","wonderswancolor"),
        "arcade" to listOf("MAME","FBNeo","FinalBurn Neo","fba","cps","cps1","cps2","cps3"),
        "msx" to listOf("MSX2","msx1","msxturbor"),
        "lynx" to listOf("atarilynx"),
        "jaguar" to listOf("atarijaguar"),
        "spectrum" to listOf("zxspectrum")
    )
    fun system(name: String): String? {
        val value=key(RomFolderCatalog.legacy(name))
        return systems.singleOrNull {s -> (listOf(s.id,s.name,folderName(s.id))+listOfNotNull(s.shortName.takeUnless {it=="CD"})+aliases[s.id].orEmpty()).any {key(it)==value}}?.id
    }
    fun firmwareFolder(name: String): Boolean {
        val value=key(name)
        return !name.startsWith('.') && (value in setOf("bios","firmware") || Regex("(?i)(^|[ _-])bios($|[ _-])").containsMatchIn(name) ||
            (value.endsWith("bios") && system(value.removeSuffix("bios"))!=null) || (value.startsWith("bios") && system(value.removePrefix("bios"))!=null))
    }
    fun excluded(name: String): Boolean = name.startsWith('.') || name.lowercase(Locale.ROOT) in GameMedia.folders || key(name) in setOf("saves","savestates","screenshots","artwork","covers","thumbnails") || firmwareFolder(name)
    fun detect(relativePath: String,rootName: String,override: String="unknown"): String {
        if(override!="unknown" && systems.any {it.id==override})return override
        val hints=(listOf(rootName)+relativePath.replace('\\','/').split('/').dropLast(1)).mapNotNull(::system).distinct()
        return if(hints.size>1) "unknown" else hints.singleOrNull() ?: Systems.detect(relativePath)
    }
    fun conflicting(relativePath: String,rootName: String)=(listOf(rootName)+relativePath.replace('\\','/').split('/').dropLast(1)).mapNotNull(::system).distinct().size>1
}
