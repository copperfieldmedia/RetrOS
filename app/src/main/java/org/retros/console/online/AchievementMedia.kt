package org.retros.console.online

import org.json.JSONObject

data class RaRecentGame(val id:Int,val title:String,val system:String="",val art:String="",val earned:Int=0,val total:Int=0)
data class RaUnlock(val gameId:Int,val gameTitle:String,val achievement:Achievement,val date:String)

internal object AchievementMedia {
    private const val host="https://media.retroachievements.org"
    private val image=Regex("""/Images/[A-Za-z0-9_-]+\.(?:png|jpg|jpeg|webp)""",RegexOption.IGNORE_CASE)
    private val badge=Regex("[0-9]{1,12}")
    private val badgePath=Regex("""/(?:Badge|Images)/[A-Za-z0-9_-]+\.(?:png|webp|jpg|jpeg)""",RegexOption.IGNORE_CASE)
    fun unlockedBadgeUrl(url:String):String?=url.takeIf { it.startsWith(host+"/") && badgePath.matches(it.removePrefix(host)) }
    fun gamePath(path:String)=path.takeIf {image.matches(it)}.orEmpty()
    fun cover(path:String)=gamePath(path).takeIf(String::isNotEmpty)?.let {host+it}
    fun badgeId(id:String)=id.takeIf(badge::matches).orEmpty()
    fun badge(id:String,earned:Boolean):String?=badgeId(id).takeIf(String::isNotEmpty)?.let {
        "$host/Badge/$it"+(if(earned)".png" else "_lock.png")
    }

    fun profile(j:JSONObject,username:String):RaProfile {
        val awarded=j.optJSONObject("Awarded")
        val recent=j.optJSONArray("RecentlyPlayed")?.objects().orEmpty().mapNotNull {game->
            val id=game.optInt("GameID")
            if(id<=0)return@mapNotNull null
            val counts=awarded?.optJSONObject(id.toString())
            val art=sequenceOf("ImageBoxArt","ImageIcon").map {gamePath(game.optString(it))}.firstOrNull(String::isNotEmpty).orEmpty()
            RaRecentGame(id,game.optString("Title"),game.optString("ConsoleName"),art,
                counts?.optInt("NumAchieved") ?: 0,counts?.optInt("NumPossibleAchievements") ?: 0)
        }.distinctBy {it.id}
        val recentSets=j.optJSONObject("RecentAchievements")
        val unlocks=recentSets?.keys()?.asSequence().orEmpty().flatMap {key->
            val set=recentSets?.optJSONObject(key)
            set?.keys()?.asSequence().orEmpty().mapNotNull {id->
                val a=set?.optJSONObject(id) ?: return@mapNotNull null
                if(a.optInt("ID")<=0 || a.optInt("GameID")<=0)return@mapNotNull null
                RaUnlock(a.getInt("GameID"),a.optString("GameTitle"),
                    Achievement(a.getInt("ID"),a.optString("Title"),a.optString("Description"),a.optInt("Points"),true,
                        a.optInt("HardcoreAchieved")==1,badgeId(a.optString("BadgeName"))),a.optString("DateAwarded"))
            }
        }.sortedByDescending {it.date}.distinctBy {it.achievement.id}.take(8).toList()
        return RaProfile(j.optString("User",username),j.optInt("TotalPoints"),j.optString("Rank").takeUnless {it.isBlank()||it=="null"} ?: "—",
            recent,j.optInt("TotalSoftcorePoints"),recentAwards=unlocks)
    }
}
