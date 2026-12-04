package org.retros.console

import org.junit.Assert.*
import org.junit.Test
import org.retros.console.library.SystemFolders

class ManagedFoldersTest {
    @Test fun ambiguousFormatsFollowFoldersAndAliases() {
        listOf("PS1/Disc/game.chd" to "psx","ps2/Game.iso" to "ps2","PSP/game.cso" to "psp","Neo Geo/game.zip" to "neogeo","Genesis/game.bin" to "megadrive").forEach {(path,system)->assertEquals(system,SystemFolders.detect(path,"Roms"))}
        assertEquals("psp",SystemFolders.detect("Game.iso","PlayStation Portable"))
    }
    @Test fun explicitOverridesWinButConflictsAndFileNamesDoNotGuess() {
        assertEquals("ps2",SystemFolders.detect("psp/game.iso","Roms","ps2"))
        assertEquals("unknown",SystemFolders.detect("psx/ps2/game.iso","Roms"))
        assertEquals("unknown",SystemFolders.detect("PS2.iso","Roms"))
        assertEquals("nes",SystemFolders.detect("game.nes","Roms"))
        assertNull(SystemFolders.system("Best PS2 games"))
        assertEquals("psx",SystemFolders.detect("PSX/Game/CD/Disc.bin","Roms"))
    }
    @Test fun firmwareAndSupportFoldersAreExcluded() {
        listOf("BIOS","ps2_bios","bios_psx","Firmware","Saves",".hidden").forEach {assertTrue(it,SystemFolders.excluded(it))}
        assertFalse(SystemFolders.excluded("Bioshock collection"))
    }
}
