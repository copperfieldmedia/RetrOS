package org.retros.console.library

import android.content.Context
import org.json.JSONObject
import java.util.Locale

/** Names and parent sets from the exact MAME drivers included in the application. */
internal class ArcadeCatalog private constructor(private val sets: Map<String,Set>) {
    data class Set(val name: String,val title: String,val parent: String,val system: String,val bios: Boolean,val crcs: kotlin.collections.Set<String> = emptySet())
    fun find(filename: String)=sets[filename.substringAfterLast('/').substringBeforeLast('.').lowercase(Locale.ROOT)]
    /** Renamed archives are identified by chip checksums; tied editions require the original set name. */
    fun identify(crcs: kotlin.collections.Set<String>): Set? {
        val ranked=sets.values.filter {!it.bios && it.crcs.size>=3}.map {set->Triple(set,set.crcs.count {it in crcs},set.crcs.count {it !in crcs})}
            .filter {it.second>=3 && it.second.toDouble()/it.first.crcs.size>=.75}
            .sortedWith(compareByDescending<Triple<Set,Int,Int>> {it.second}.thenBy {it.third})
        val best=ranked.firstOrNull() ?: return null
        return best.first.takeUnless {ranked.drop(1).any {it.second==best.second && it.third==best.third}}
    }
    fun dependencies(set: Set): List<Set> {
        val result=mutableListOf<Set>();val seen=mutableSetOf(set.name);var parent=set.parent
        while(parent.isNotBlank()) {
            require(seen.add(parent) && seen.size<=16) {"Invalid arcade set dependency."}
            val next=requireNotNull(sets[parent]) {"Arcade parent is not in this build."};result+=next;parent=next.parent
        }
        return result
    }
    companion object {
        @Volatile private var instance: ArcadeCatalog?=null
        fun load(context: Context)=instance ?: synchronized(this) {
            instance ?: parse(context.assets.open("arcade-catalog.json").bufferedReader().use {it.readText()}).also {instance=it}
        }
        internal fun parse(text: String): ArcadeCatalog {
            require(text.length<=2*1024*1024);val json=JSONObject(text);require(json.getInt("schema")==1)
            val rows=json.getJSONArray("games");require(rows.length() in 1..10000)
            val sets=List(rows.length()) {index->val row=rows.getJSONObject(index)
                val checksums=row.optJSONArray("crcs")
                val crcs=if(checksums==null)emptySet() else List(checksums.length()){checksums.getString(it).lowercase(Locale.ROOT)}.toSet()
                require(crcs.size<=1024 && crcs.all {it.matches(Regex("[a-f0-9]{8}"))})
                Set(row.getString("name"),row.getString("title"),row.getString("parent"),row.getString("system"),row.getBoolean("bios"),crcs).also {
                    require(it.name.matches(Regex("[a-z0-9_]{1,40}")) && (it.parent.isEmpty() || it.parent.matches(Regex("[a-z0-9_]{1,40}"))) && it.system in setOf("arcade","neogeo") && it.title.length in 1..512)
                }
            }
            require(sets.distinctBy {it.name}.size==sets.size)
            return ArcadeCatalog(sets.associateBy {it.name}).also {catalog->sets.forEach {catalog.dependencies(it)}}
        }
    }
}
