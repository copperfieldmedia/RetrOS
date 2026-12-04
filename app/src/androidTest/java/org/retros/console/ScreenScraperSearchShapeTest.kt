package org.retros.console

import android.os.Bundle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.json.JSONArray
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext
import org.retros.console.data.CredentialVault
import org.retros.console.online.*

/** Explicit single-search diagnostic. Exports only game metadata and field
 * names; account sections, response headers and all media URLs stay private. */
@RunWith(AndroidJUnit4::class)
class ScreenScraperSearchShapeTest {
    @Test fun gameStructureOnly(): Unit=runBlocking {
        val instrument=InstrumentationRegistry.getInstrumentation()
        val args=InstrumentationRegistry.getArguments()
        assumeTrue(args.getString("retros.inspectScreenScraperShape")=="true")
        val title=args.getString("retros.searchTitle","90 Minutes European Prime Goal")
        val koin=GlobalContext.get()
        val transport=object: ApiTransport {
            override suspend fun get(url: String,headers: Map<String,String>,ttlSeconds: Long): String {
                val raw=koin.get<WebTransport>().get(url,headers,0)
                val games=JSONObject(raw).optJSONObject("response")?.optJSONArray("jeux")
                fun safeGame(game: JSONObject): JSONObject=JSONObject()
                    .put("keys",JSONArray(game.keys().asSequence().toList()))
                    .put("id",game.optString("id"))
                    .put("names",JSONArray(game.optJSONArray("noms")?.objects().orEmpty().map {JSONObject().put("region",it.optString("region")).put("text",it.optString("text"))}))
                    .put("systemId",game.optJSONObject("systeme")?.optString("id").orEmpty())
                    .put("frontCovers",JSONArray(game.optJSONArray("medias")?.objects().orEmpty().filter {it.optString("type") in listOf("box-2D","box-2D-front")}.map {JSONObject().put("type",it.optString("type")).put("region",it.optString("region"))}))
                val shape=JSONArray(games?.objects().orEmpty().map {item -> safeGame(item).apply {
                    item.optJSONObject("jeu")?.let {put("nestedGame",safeGame(it))}
                }})
                instrument.sendStatus(0,Bundle().apply {putString("stream","\nScreenScraper game shape: $shape\n")})
                return raw
            }
        }
        OnlineServices(transport,koin.get<CredentialVault>()).search("screenscraper",title,"snes")
        Unit
    }
}
