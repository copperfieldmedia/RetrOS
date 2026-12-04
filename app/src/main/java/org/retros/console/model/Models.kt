package org.retros.console.model

data class ConsoleSystem(val id: String, val name: String, val shortName: String, val maker: String, val extensions: Set<String>, val core: String?, val screenScraperId: Int?, val raId: Int?, val year: String)

object Systems {
    private fun s(id: String, name: String, short: String, maker: String, extensions: String, core: String?, ss: Int?, ra: Int?, year: String) = ConsoleSystem(id, name, short, maker, extensions.split(" ").filter(String::isNotEmpty).toSet(), core, ss, ra, year)
    val all = listOf(
        s("nes", "Nintendo Entertainment System", "NES", "Nintendo", "nes fds unf unif", "fceumm", 3, 7, "1983"),
        s("snes", "Super Nintendo", "SNES", "Nintendo", "sfc smc swc fig", "snes9x", 4, 3, "1990"),
        s("gb", "Game Boy", "GB", "Nintendo", "gb dmg", "gambatte", 9, 4, "1989"),
        s("gbc", "Game Boy Color", "GBC", "Nintendo", "gbc", "gambatte", 10, 6, "1998"),
        s("gba", "Game Boy Advance", "GBA", "Nintendo", "gba", "mgba", 12, 5, "2001"),
        s("n64", "Nintendo 64", "N64", "Nintendo", "n64 z64 v64", "mupen64plus_next_gles3", 14, 2, "1996"),
        s("nds", "Nintendo DS", "DS", "Nintendo", "nds", "melonds", 15, 18, "2004"),
        s("n3ds", "Nintendo 3DS", "3DS", "Nintendo", "3ds 3dsx cci cia cxi bcci bcxi zcci zcxi z3dsx axf elf app", null, 17, 62, "2011"),
        s("virtualboy", "Virtual Boy", "VB", "Nintendo", "vb vboy", "mednafen_vb", 11, 28, "1995"),
        s("gamecube", "Nintendo GameCube", "GC", "Nintendo", "gcm rvz", null, 13, 16, "2001"),
        s("wii", "Nintendo Wii", "Wii", "Nintendo", "wbfs", null, 16, 19, "2006"),
        s("wiiu", "Nintendo Wii U", "Wii U", "Nintendo", "wua wux wud rpx elf iso tmd", null, 18, null, "2012"),
        s("switch", "Nintendo Switch", "Switch", "Nintendo", "nro nsp xci", null, null, null, "2017"),
        s("mastersystem", "Master System", "SMS", "SEGA", "sms", "genesis_plus_gx", 2, 11, "1985"),
        s("sg-1000", "SEGA SG-1000", "SG-1000", "SEGA", "sg mv", "gearsystem", 109, 33, "1983"),
        s("megadrive", "Mega Drive / Genesis", "MD", "SEGA", "md gen smd", "genesis_plus_gx", 1, 1, "1988"),
        s("gamegear", "Game Gear", "GG", "SEGA", "gg", "genesis_plus_gx", 21, 15, "1990"),
        s("segacd", "Mega-CD / Sega CD", "CD", "SEGA", "", "genesis_plus_gx", 20, 9, "1991"),
        s("32x", "SEGA 32X", "32X", "SEGA", "32x", "picodrive", 19, 10, "1994"),
        s("saturn", "SEGA Saturn", "SAT", "SEGA", "", "yabause", 22, 39, "1994"),
        s("dreamcast", "Dreamcast", "DC", "SEGA", "gdi cdi", "flycast", 23, 40, "1998"),
        s("psx", "PlayStation", "PS1", "Sony", "pbp", "pcsx_rearmed", 57, 12, "1994"),
        s("ps2", "PlayStation 2", "PS2", "Sony", "iso bin chd cso isz cue elf", null, 58, 21, "2000"),
        s("psp", "PlayStation Portable", "PSP", "Sony", "cso chd", "ppsspp", 61, 41, "2004"),
        s("pcengine", "PC Engine / TurboGrafx-16", "PCE", "NEC", "pce sgx", "mednafen_supergrafx", 31, 8, "1987"),
        s("pcecd", "PC Engine CD", "PCE CD", "NEC", "", "mednafen_pce_fast", 114, 76, "1988"),
        s("atari2600", "Atari 2600", "2600", "Atari", "a26", "stella", 26, 25, "1977"),
        s("atari5200", "Atari 5200", "5200", "Atari", "a52", "atari800", 40, 50, "1982"),
        s("atari7800", "Atari 7800", "7800", "Atari", "a78", "prosystem", 41, 51, "1986"),
        s("lynx", "Atari Lynx", "LYNX", "Atari", "lnx lyx", "handy", 28, 13, "1989"),
        s("jaguar", "Atari Jaguar", "JAG", "Atari", "j64 jag prg cdi", "virtualjaguar", 27, 17, "1993"),
        s("neogeo", "Neo Geo", "NEO", "SNK", "neo", "fbneo", 142, 27, "1990"),
        s("ngp", "Neo Geo Pocket", "NGP", "SNK", "ngp ngc ngpc npc", "mednafen_ngp", 25, 14, "1998"),
        s("wonderswan", "WonderSwan", "WS", "Bandai", "ws wsc", "mednafen_wswan", 45, 53, "1999"),
        s("arcade", "Arcade", "ARC", "Various", "cp2", "fbneo", 75, 27, "1970s–"),
        s("msx", "MSX", "MSX", "Various", "mx1 mx2 dsk cas", "bluemsx", 113, 29, "1983"),
        s("c64", "Commodore 64", "C64", "Commodore", "d64 t64 prg tap crt", "vice_x64", 66, 30, "1982"),
        s("spectrum", "ZX Spectrum", "ZX", "Sinclair", "tzx tap z80 sna szx dsk", "fuse", 76, 59, "1982"),
        s("android", "Android games", "Android", "Various", "", null, null, null, ""),
        s("pc", "PC games", "PC", "Various", "", null, null, null, ""),
        s("stream", "Streaming library", "Stream", "Various", "", null, null, null, ""),
        s("unknown", "Choose a system", "?", "Unassigned", "", null, null, null, "")
    )
    fun byId(id: String) = all.firstOrNull { it.id == id } ?: all.last()
    // Shared container, disc and computer formats need the user's system choice.
    // A core may support more machines than the system entry that uses it.
    // CCD/MDS are deliberately excluded until their companion sets are parsed;
    // indexing descriptors independently would create duplicate/orphan launches.
    val ambiguous = setOf("bin", "iso", "cue", "chd", "cso", "m3u", "zip", "7z", "img", "elf", "rom", "pbp", "rvz", "dsk", "cas", "tap", "prg", "cdi")
    val knownExtensions = all.flatMap { it.extensions }.toSet() + ambiguous
    fun detect(filename: String, override: String? = null): String {
        if (override != null && override != "unknown" && all.any { it.id == override }) return override
        val ext = filename.substringAfterLast('.', "").lowercase()
        if (ext in ambiguous) return "unknown"
        val matches = all.filter { ext in it.extensions }
        return matches.singleOrNull()?.id ?: "unknown"
    }
}

data class Game(
    val id: String, val title: String, val systemId: String, val uri: String = "", val root: String = "",
    val relativePath: String = "", val size: Long = 0, val modified: Long = 0, val sha256: String = "",
    val favourite: Boolean = false, val missing: Boolean = false, val added: Long = System.currentTimeMillis(),
    val lastPlayed: Long = 0, val artwork: String = "", val artworkCredit: String = "", val description: String = "",
    val providerId: String = "", val raGameId: Int = 0, val demo: Boolean = false,
    val systemOverride: Boolean=false, val titleOverride: Boolean=false,
    val playedMillis: Long=0, val playCount: Int=0, val estimatedPlaytime: Boolean=false,
    val media: String="", val raHash: String="", val contentFormat: String=""
) {
    val dingooCps2: Boolean get() = systemId == "arcade" &&
        (contentFormat == "cp2" || relativePath.ifBlank { uri }.endsWith(".cp2", ignoreCase = true))
}

object DemoLibrary {
    val games = listOf(
        Triple("Lunar Atlas", "snes", "A quiet voyage beyond the familiar. Chart impossible worlds in this fictional sample adventure."),
        Triple("Neon Circuit", "megadrive", "Take the midnight route. A fictional arcade racer for exploring your new console."),
        Triple("Starfall", "gba", "Find your way home beneath an unfamiliar sky. Original sample metadata, no game ROM included."),
        Triple("Moss & Ember", "gbc", "A tiny forest. An enormous adventure. A fictional library sample."),
        Triple("Orbit Zero", "psx", "Signals from the edge of nowhere. A fictional science-fiction adventure."),
        Triple("Cloud Harbour", "nds", "A collection of islands above the clouds. Fictional demo entry."),
        Triple("Pocket Odyssey", "gb", "Small screen, big horizons. Fictional demo entry."),
        Triple("Afterglow", "dreamcast", "A city remembered in colour. Fictional demo entry."),
        Triple("Polar Drift", "n64", "Follow the northern lights. Fictional demo entry."),
        Triple("Crystal Run", "psp", "One more journey. Fictional demo entry."),
        Triple("Tiny Cosmos", "nes", "An entire universe in eight bits. Fictional demo entry."),
        Triple("Solar Echo", "pcengine", "A message across the stars. Fictional demo entry.")
    ).mapIndexed { i, (title, system, desc) -> Game("demo-$i", title, system, description = desc, demo = true, favourite = i == 0 || i == 3, added = 1700000000000L + i) }
}

data class LibraryFolder(val uri: String, val name: String, val systemId: String = "unknown")
data class ScanProgress(val running: Boolean = false, val visited: Int = 0, val found: Int = 0, val message: String = "Ready", val errors: List<String> = emptyList())
data class Capability(val name: String, val value: String, val provenance: String = "detected")

object DiscReferences {
    fun parse(path: String, text: String): List<String> {
        val folder = path.substringBeforeLast('/', "")
        val refs = if (path.endsWith(".m3u", true)) text.lineSequence().map(String::trim).filter { it.isNotEmpty() && !it.startsWith('#') }.toList()
        else Regex("(?im)^\\s*FILE\\s+(?:\"([^\"]+)\"|(\\S+))").findAll(text).map { it.groupValues[1].ifEmpty { it.groupValues[2] } }.toList()
        return refs.mapNotNull { ref ->
            val normalized = ref.replace('\\', '/')
            if (normalized.startsWith('/') || ':' in normalized) null else {
                val parts = mutableListOf<String>()
                var valid = true
                (if (folder.isEmpty()) normalized else "$folder/$normalized").split('/').forEach {
                    when (it) { ".", "" -> Unit; ".." -> if (parts.isEmpty()) valid = false else parts.removeAt(parts.lastIndex); else -> parts += it }
                }
                if (valid) parts.joinToString("/") else null
            }
        }
    }
}
