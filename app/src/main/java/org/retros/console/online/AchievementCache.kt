package org.retros.console.online

import org.json.JSONArray
import org.json.JSONObject
import org.retros.console.data.PrivateValueStore

/** Only typed display data enters the encrypted vault, never raw provider JSON,
 * request URLs or authentication fields. Clear on account replacement/disconnect. */
class AchievementCache(private val store: PrivateValueStore) {
    private fun achievement(j:JSONObject)=Achievement(j.getInt("id"),j.getString("title"),j.optString("description"),
        j.optInt("points"),j.optBoolean("earned"),j.optBoolean("hardcore"),AchievementMedia.badgeId(j.optString("badge")))
    private fun encode(a:Achievement)=JSONObject().put("id",a.id).put("title",a.title.take(200)).put("description",a.description.take(2000))
        .put("points",a.points).put("earned",a.earned).put("hardcore",a.hardcore).put("badge",AchievementMedia.badgeId(a.badge))
    fun profile(): RaProfile? = decode("profile") { j ->
        val games=j.getJSONArray("recent").objects().map {g->RaRecentGame(g.getInt("id"),g.getString("title"),g.optString("system"),
            AchievementMedia.gamePath(g.optString("art")),g.optInt("earned"),g.optInt("total"))}
        val awards=j.optJSONArray("awards")?.objects().orEmpty().map {a->RaUnlock(a.getInt("game"),a.optString("gameTitle"),achievement(a),a.optString("date"))}
        RaProfile(j.getString("username"),j.getInt("points"),j.getString("rank"),games,j.getInt("softcorePoints"),j.getLong("fetchedAt"),awards,j.optInt("mediaVersion",1))
    }
    fun save(profile: RaProfile) {
        val value=JSONObject().put("schema",1).put("username",profile.username.take(100)).put("points",profile.points)
            .put("rank",profile.rank.take(100)).put("softcorePoints",profile.softcorePoints).put("fetchedAt",profile.fetchedAt).put("mediaVersion",profile.mediaVersion)
            .put("recent",JSONArray().apply {profile.recent.take(20).forEach {g->put(JSONObject().put("id",g.id).put("title",g.title.take(200))
                .put("system",g.system.take(100)).put("art",AchievementMedia.gamePath(g.art)).put("earned",g.earned).put("total",g.total))}})
            .put("awards",JSONArray().apply {profile.recentAwards.take(8).forEach {a->put(encode(a.achievement).put("game",a.gameId).put("gameTitle",a.gameTitle.take(200)).put("date",a.date.take(32)))}})
        store.write("ra_cache.profile",value.toString())
    }
    fun progress(gameId: Int): AchievementProgress? = decode("progress") { j ->
        val game=j.getJSONArray("games").objects().firstOrNull {it.optInt("gameId")==gameId} ?: return@decode null
        AchievementProgress(gameId,game.getString("title"),game.getInt("earned"),game.getInt("total"),
            game.getJSONArray("achievements").objects().map(::achievement),game.getLong("fetchedAt"))
    }
    fun save(progress: AchievementProgress) {
        val prior=decode("progress") {it.getJSONArray("games").objects()} ?: emptyList()
        val retained=prior.filter {it.optInt("gameId")!=progress.gameId}
        val game=if(progress.achievements.size<=2000) JSONObject().put("gameId",progress.gameId).put("title",progress.gameTitle.take(200)).put("earned",progress.earned)
            .put("total",progress.total).put("fetchedAt",progress.fetchedAt).put("achievements",JSONArray().apply {
                progress.achievements.forEach {put(encode(it))}
            }) else null
        fun encoded(games: List<JSONObject>)=JSONObject().put("schema",1).put("games",JSONArray(games)).toString()
        // Never present an incomplete set as a complete offline snapshot. Oversized
        // sets remain online-only and do not evict other games unnecessarily.
        val candidate=game?.takeIf {encoded(listOf(it)).toByteArray(Charsets.UTF_8).size<=MAX_BYTES}
        val games=(listOfNotNull(candidate)+retained).take(16).toMutableList()
        while(games.isNotEmpty() && encoded(games).toByteArray(Charsets.UTF_8).size>MAX_BYTES) games.removeAt(games.lastIndex)
        store.write("ra_cache.progress",encoded(games))
    }
    fun clear()=store.clear("ra_cache")
    private fun <T> decode(name: String,read: (JSONObject)->T): T? = runCatching {
        val value=store.read("ra_cache.$name")
        require(value.length<=MAX_BYTES)
        val json=JSONObject(value);require(json.getInt("schema")==1);read(json)
    }.getOrNull()
    companion object {private const val MAX_BYTES=512*1024}
}
