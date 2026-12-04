package org.retros.console.library

import java.util.Locale

/** Folder-name snapshot of the user's F:/Roms catalogue, 13 November 2026.
 * These are storage destinations; membership does not advertise emulator support.
 */
object RomFolderCatalog {
    val labels: Map<String,String> = requireNotNull(javaClass.getResourceAsStream("/folder-labels.txt")).bufferedReader(Charsets.UTF_8).use {reader->reader.readLines().filter(String::isNotBlank).associate {line->val pair=line.split('|',limit=2);pair[0].lowercase(Locale.ROOT) to pair[1]}}
    fun label(name: String)=labels[name.lowercase(Locale.ROOT)] ?: name
    fun legacy(name: String)=labels.entries.firstOrNull {it.value.equals(name,true)}?.key ?: name
    fun sameName(a: String,b: String)=label(a).equals(label(b),true)
    val imported: List<String> = requireNotNull(javaClass.getResourceAsStream("/rom-folders.txt")) {
        "Missing shared ROM folder catalogue"
    }.bufferedReader(Charsets.UTF_8).use { it.readLines().filter(String::isNotBlank) }
    val names: List<String> = (imported.map(::label) + SystemFolders.systems.map { SystemFolders.folderName(it.id) } + listOf("BIOS", "Unsorted games"))
        .distinctBy { it.lowercase(Locale.ROOT) }
}
