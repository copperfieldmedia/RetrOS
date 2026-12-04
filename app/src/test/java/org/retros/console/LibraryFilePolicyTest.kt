package org.retros.console

import org.junit.Assert.*
import org.junit.Test
import org.retros.console.library.*
import org.retros.console.model.Game
import org.retros.console.online.*
import org.retros.console.transfer.RemoteSettings

class LibraryFilePolicyTest {
    @Test fun descriptorsKeepInternalRelativePathsAndRejectEscapeOrProtectedFiles() {
        assertEquals(listOf("psx/Tracks/one.bin"),DiscSet.references("psx/Discs/game.cue","FILE \"../Tracks/one.bin\" BINARY"))
        assertEquals(listOf("dc/Track 1.bin","dc/Track2.raw"),DiscSet.references("dc/Game.gdi","\uFEFF2\n1 0 4 2352 \"Track 1.bin\" 0\n2 45000 0 2352 Track2.raw 0"))
        for(ref in listOf("../../outside.bin","/absolute.bin","C:/file.bin","../BIOS/firmware.bin","../artwork/cover.bin","note.txt"))assertThrows(IllegalArgumentException::class.java){DiscSet.references("psx/Game.cue","FILE \"$ref\" BINARY")}
        assertThrows(IllegalArgumentException::class.java){DiscSet.references("game.gdi","2\n1 0 4 2352 track.bin 0")}
    }
    @Test fun sourcePathsNeverPermitTraversalOrAmbiguousNames() {
        for(path in listOf("../file.gb","/file.gb","x//game.gb","x/./game.gb","x\\game.gb","content:game.gb","x/\u0000.gb"))assertThrows(IllegalArgumentException::class.java){LibraryStorage.parts(path)}
        assertEquals(listOf("Game Boy","Example.gb"),LibraryStorage.parts("Game Boy/Example.gb"))
    }
    @Test fun readableNamesAndLegacyFoldersResolveToTheSameConsole() {
        for(id in listOf("gb","gba","ps2","megadrive","dreamcast","ngp","atari7800"))assertEquals(id,SystemFolders.system(SystemFolders.folderName(id)))
        assertEquals("arcade",SystemFolders.system("Capcom Play System II"));assertEquals("ngp",SystemFolders.system("SNK Neo Geo Pocket Color"))
        assertTrue(RomFolderCatalog.sameName("PS2","Sony PlayStation 2"));assertFalse(RomFolderCatalog.sameName("nes","famicom"))
    }
    @Test fun sceneNumbersSerialsAndDumpTagsAreCleanedWithoutRemovingMeaningfulTitles() {
        assertEquals("The Legend of Zelda",ArtworkMatching.searchTitle("0123 - Legend of Zelda, The (USA) (En,Fr) [!]"))
        assertEquals("Alien Trilogy",ArtworkMatching.searchTitle("Alien Trilogy (USA) [SLUS-00007]"))
        assertEquals("Game (Hack)",ArtworkMatching.searchTitle("Game (Hack) (USA)"))
        assertEquals("Ms Pac-Man",ArtworkMatching.searchTitle("Ms Pac-Man (PAL) (Atari) (1987)"))
        assertEquals("Super Street Fighter II",ArtworkMatching.searchTitle("Super Street Fighter II (World 931005)"))
        assertEquals("NAM-1975",ArtworkMatching.searchTitle("NAM-1975 (NGM-001 ~ NGH-001)"))
        val game=Game("g","F-Zero X (Europe)","n64")
        assertEquals(listOf("F-Zero X","F Zero X","F Zero"),ArtworkMatching.queries(game))
        assertEquals(ArtworkMatching.Match.NoMatch,ArtworkMatching.choose(game,listOf(ArtworkCandidate("2","F-Zero","thegamesdb","cover",systemId="n64"))))
    }
    @Test fun companionCannotWriteArbitraryStorageOrSecuritySettings() {
        assertTrue(RemoteSettings.valid("keep_awake","true"));assertTrue(RemoteSettings.valid("screen_brightness",".5"))
        for((key,value) in listOf("transfer.token" to "secret","rom_library" to "content://outside","screen_brightness" to "NaN","screen_brightness" to "2","keep_awake" to "yes"))assertFalse(RemoteSettings.valid(key,value))
    }
}
