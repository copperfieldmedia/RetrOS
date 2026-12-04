package org.retros.console.online

import org.retros.console.model.Game
import org.retros.console.model.Systems
import java.text.Normalizer
import java.util.Locale

object ArtworkMatching {
    // Deliberately exact aliases: a sequel, different console or unknown platform
    // must never become a confident match merely because its name is similar.
    private val aliases=mapOf(
        "nes" to listOf("Nintendo Entertainment System (NES)","Nintendo NES","Famicom"),
        "snes" to listOf("Super Nintendo (SNES)","Super Nintendo Entertainment System","Nintendo SNES","Super Famicom"),
        "gb" to listOf("Nintendo Game Boy"),"gbc" to listOf("Nintendo Game Boy Color"),
        "gba" to listOf("Nintendo Game Boy Advance"),"nds" to listOf("Nintendo DS"), "n3ds" to listOf("Nintendo 3DS", "New Nintendo 3DS"),
        "virtualboy" to listOf("Nintendo Virtual Boy"),"gamecube" to listOf("Nintendo GameCube"),
        "mastersystem" to listOf("Sega Master System"),"sg-1000" to listOf("Sega SG-1000","SG-1000"),"wiiu" to listOf("Nintendo Wii U"),"megadrive" to listOf("Genesis","Sega Genesis","Sega Mega Drive","Mega Drive"),
        "gamegear" to listOf("Sega Game Gear"),"segacd" to listOf("Sega CD","Mega CD","Sega Mega CD"),
        "32x" to listOf("Sega 32X"),"saturn" to listOf("Sega Saturn"),"dreamcast" to listOf("Sega Dreamcast"),
        "psx" to listOf("Sony Playstation","Playstation 1","Sony Playstation 1"),
        "ps2" to listOf("Sony Playstation 2"),"psp" to listOf("Sony PSP","Sony Playstation Portable"),
        "pcengine" to listOf("TurboGrafx 16","NEC PC Engine","NEC TurboGrafx 16"),
        "pcecd" to listOf("TurboGrafx CD","NEC PC Engine CD","PC Engine CD-ROM2"),
        "neogeo" to listOf("SNK Neo Geo","Neo Geo AES","Neo Geo MVS"),
        "ngp" to listOf("SNK Neo Geo Pocket","Neo Geo Pocket Color","SNK Neo Geo Pocket Color"),
        "wonderswan" to listOf("Bandai WonderSwan","WonderSwan Color","Bandai WonderSwan Color"),
        "spectrum" to listOf("Sinclair ZX Spectrum"),"msx" to listOf("MSX","MSX2"),
        "pc" to listOf("PC","Microsoft Windows"),"android" to listOf("Android")
    )
    private fun letters(value: String)=Normalizer.normalize(value,Normalizer.Form.NFKD).lowercase(Locale.ROOT)
        .replace(Regex("\\p{M}+"),"").filter {it.isLetterOrDigit()}
    fun systemId(candidate: ArtworkCandidate): String {
        if(candidate.systemId.isNotBlank())return candidate.systemId.takeIf {id -> Systems.all.any {it.id==id}}.orEmpty()
        if(candidate.system.isBlank())return ""
        val value=letters(candidate.system)
        return Systems.all.filter {system -> (listOf(system.name)+aliases[system.id].orEmpty()).any {letters(it)==value}}.singleOrNull()?.id.orEmpty()
    }
    fun searchTitle(title: String): String {
        var result=title.trim()
        result=result.replace(Regex("(?i)\\s*\\[(?:SLUS|SLES|SCUS|SCES|SLPM|SLPS|ULUS|ULES|UCUS|UCES)[-_ ]?\\d{4,6}\\]\\s*")," ").trim()
        val suffix=Regex("\\s*[\\(\\[]([^()\\[\\]]+)[\\)\\]]\\s*$")
        val dumpMetadata=Regex("(?i)(pal|ntsc|19\\d{2}|20\\d{2}|atari|activision|capcom|snk|taito|konami|nintendo|sega|namco|(?:world|usa|europe|japan|asia)\\s+\\d{6}|set\\s+\\d+|NG[MH]-\\d+(?:\\s*~\\s*NG[MH]-\\d+)?)")
        val known=Regex("(?i)(usa|europe|japan|world|uk|u|e|j|jue|ju|ue|australia|canada|france|germany|spain|italy|korea|brazil|asia|en|fr|de|es|it|ja|ko|pt|nl|sv|no|da|fi|zh|rev\\s+[a-z0-9.]+|v[0-9]+(?:\\.[0-9]+)*|disc\\s+\\d+(?:\\s+of\\s+\\d+)?|disk\\s+\\d+|cd\\s*\\d+|m\\d+|!|[abfohpt]\\d*)")
        while(true) {
            val match=suffix.find(result) ?: break
            if(!match.groupValues[1].split(',').all {known.matches(it.trim()) || dumpMetadata.matches(it.trim())})break
            result=result.substring(0,match.range.first).trimEnd()
        }
        // No-Intro scene numbering and printed disc serials are not game titles.
        result=result.replace(Regex("^\\d{4,5}\\s*[-–]\\s+"),"")
        result=Regex("(?i)^(.+),\\s*(the|an|a)$").replace(result) {"${it.groupValues[2]} ${it.groupValues[1]}"}
        return result
    }
    fun queries(game: Game): List<String> {
        val title=searchTitle(game.title)
        val punctuation=title.replace(Regex("[^\\p{L}\\p{N}\\s]")," ").replace(Regex("\\s+")," ").trim()
        val words=punctuation.split(' ').filter(String::isNotBlank)
        // Broader discovery is safe only because choose() still checks the complete name and platform.
        return listOf(title,punctuation,words.take(3).joinToString(" "),words.take(2).joinToString(" "))
            .filter {it.length>=2}.distinctBy {it.lowercase(Locale.ROOT)}.take(4)
    }
    fun titleKey(title: String)=letters(searchTitle(title).replace("&"," and "))
    sealed interface Match {
        data class Selected(val candidate: ArtworkCandidate): Match
        data class Review(val reason: String): Match
        data object NoMatch: Match
        data object NoCover: Match
    }
    fun choose(game: Game,candidates: List<ArtworkCandidate>): Match {
        val title=titleKey(game.title)
        if(title.isBlank())return Match.Review("Title needs review")
        val exact=candidates.filter {it.id.isNotBlank() && (titleKey(it.title)==title || it.alternateTitles.any {alias->titleKey(alias)==title})}
        val samePlatform=exact.filter {systemId(it)==game.systemId}.distinctBy {it.provider to it.id}
        if(samePlatform.size>1)return Match.Review("More than one matching edition")
        val candidate=samePlatform.singleOrNull()
        if(candidate!=null)return if(candidate.imageUrl.isBlank()) Match.NoCover else Match.Selected(candidate)
        return if(exact.isNotEmpty()) Match.Review("Confirm the game and console") else Match.NoMatch
    }
}
