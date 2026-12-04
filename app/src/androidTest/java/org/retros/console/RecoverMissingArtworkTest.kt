package org.retros.console

import android.os.Bundle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext
import org.retros.console.data.LibraryRepository
import org.retros.console.online.*
import org.retros.console.data.CredentialVault
import org.json.JSONArray
import org.json.JSONObject
import kotlinx.coroutines.delay
import android.util.AtomicFile
import java.io.File
import java.util.UUID
import android.net.Uri
import org.retros.console.model.Game
import org.retros.console.model.Systems
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.security.MessageDigest
import java.util.zip.CRC32
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import java.util.zip.ZipEntry
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

/** Explicit recovery tool: only missing, app-owned covers previously attributed
 * to TheGamesDB. A fixed private manifest survives a change of artwork provider.
 * Run after private account entry, with direct instrumentation;
 * never use the connected Gradle runner on a populated development device. */
@RunWith(AndroidJUnit4::class)
class RecoverMissingArtworkTest {
    @Test fun restorePreviouslyMatchedMissingCovers() {
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        assumeTrue(InstrumentationRegistry.getArguments().getString("retros.recoverArtwork")=="true")
        val expected=InstrumentationRegistry.getArguments().getString("retros.expectedRecoveryCovers")?.toIntOrNull()
        require(expected!=null && expected in 1..1000) {"Supply the audited expected cover count."}
        val provider=InstrumentationRegistry.getArguments().getString("retros.recoveryProvider","thegamesdb")
        require(provider in setOf("thegamesdb","screenscraper"))
        val context=instrumentation.targetContext
        val directory=File(context.filesDir,"artwork").canonicalFile
        val koin=GlobalContext.get()
        val library=koin.get<LibraryRepository>()
        val web=koin.get<WebTransport>()
        val quota=RecoveryQuotaTransport(web,provider=="screenscraper")
        val services=OnlineServices(quota,koin.get<CredentialVault>())
        val backend=LibraryScrapeBackend(context,library,services,web)
        val manifest=File(context.filesDir,"artwork-recovery-targets.json")
        val reviewFile=File(context.filesDir,"artwork-recovery-review.json")
        val progressFile=File(context.filesDir,"artwork-recovery-progress.json")
        val reviews=JSONArray()
        val manualFile=File(context.filesDir,"artwork-recovery-selections.json")
        val manual=if(InstrumentationRegistry.getArguments().getString("retros.reviewedSelections")=="true") {
            val selections=JSONArray(manualFile.readText()).objects()
            require(selections.map {it.getString("id")}.distinct().size==selections.size) {"Duplicate reviewed targets are not allowed"}
            require(selections.all {it.getString("provider")==provider}) {"Reviewed selections must use the same provider"}
            selections.associateBy {it.getString("id")}
        } else emptyMap()
        var recovered=0
        var reviewed=0
        var missingAtStart=0
        fun progress(phase: String) {saveJson(progressFile,JSONObject().put("phase",phase).put("targets",expected).put("missingAtStart",missingAtStart).put("restoredThisRun",recovered).put("reviewThisRun",reviewed).put("localCovers",expected-missingAtStart+recovered).toString())}
        try {runBlocking {
            library.refresh()
            val before=library.games.value.map {it.id}.toSet()
            val metadata=library.games.value.associate {it.id to it.copy(artwork="",artworkCredit="")}
            val initial=library.games.value.filter {
                it.artwork.isNotBlank() && it.artworkCredit=="TheGamesDB community" && !it.demo && !it.missing &&
                    File(it.artwork).canonicalFile.parentFile==directory
            }
            if(!manifest.exists()) {
                assertEquals("Audited artwork recovery target count",expected,initial.size)
                saveJson(manifest,JSONArray(initial.map {it.id}).toString())
            }
            val ids=JSONArray(manifest.readText()).let {array -> List(array.length()) {array.getString(it)}.toSet()}
            assertEquals("Fixed audited manifest count",expected,ids.size)
            assertTrue("Reviewed selections belong to audited targets",ids.containsAll(manual.keys))
            val targets=library.games.value.filter {it.id in ids}
            assertEquals("Audited artwork recovery target count",expected,targets.size)
            assertTrue("Targets remain app-owned real game covers",targets.all {it.artwork.isNotBlank() && !it.demo && !it.missing && File(it.artwork).canonicalFile.parentFile==directory})
            val targetIds=targets.map {it.id}.toSet()
            val missing=targets.filter {!File(it.artwork).isFile || File(it.artwork).length()==0L}
            missingAtStart=missing.size
            progress("checking_account")
            saveJson(reviewFile,reviews.toString())
            services.test(provider)
            if(provider=="screenscraper")quota.requireAllowance()
            instrumentation.sendStatus(0,Bundle().apply {putString("stream","\nRecovery allowance: ${quota.summary()}\n")})
            val batch="recovery-${UUID.randomUUID()}"
            for(game in missing) {
                progress("searching")
                val selected=manual[game.id]
                if(selected!=null) {
                    assertEquals("Reviewed target title unchanged",selected.getString("title"),game.title)
                    assertEquals("Reviewed target system unchanged",selected.getString("system"),game.systemId)
                }
                val matches=services.search(provider,selected?.getString("query") ?: ArtworkMatching.searchTitle(game.title),game.systemId)
                var choice: ArtworkMatching.Match=if(selected==null)ArtworkMatching.choose(game,matches) else {
                    val candidate=matches.singleOrNull {it.id==selected.getString("candidateId") && it.title==selected.getString("candidateTitle") && it.systemId==game.systemId && it.imageUrl.isNotBlank()}
                    assertNotNull("Reviewed provider identity/title/platform/cover still match",candidate)
                    ArtworkMatching.Match.Selected(candidate!!)
                }
                if(choice !is ArtworkMatching.Match.Selected && provider=="screenscraper" && InstrumentationRegistry.getArguments().getString("retros.hashRecovery")=="true") {
                    romMatchedCover(game,context,quota,koin.get<CredentialVault>())?.let {choice=ArtworkMatching.Match.Selected(it)}
                }
                when(val match=choice) {
                    is ArtworkMatching.Match.Selected -> {
                        quota.beforeRequest() // Artwork also consumes provider allowance.
                        if(backend.apply(game,match.candidate.copy(description=""),batch))recovered++ else {
                            reviewed++
                            reviews.put(JSONObject().put("id",game.id).put("title",game.title).put("system",game.systemId).put("reason","Entry changed during recovery").put("candidates",JSONArray()))
                            saveJson(reviewFile,reviews.toString())
                        }
                    }
                    else -> {
                        reviewed++ // Never accept a weaker match merely to finish recovery.
                        reviews.put(JSONObject().put("id",game.id).put("title",game.title).put("system",game.systemId)
                            .put("reason",when(match){is ArtworkMatching.Match.Review->match.reason;ArtworkMatching.Match.NoCover->"No cover";else->"No exact match"})
                            .put("candidates",JSONArray(matches.map {JSONObject().put("id",it.id).put("title",it.title).put("alternateTitles",JSONArray(it.alternateTitles.toList())).put("system",it.systemId).put("hasCover",it.imageUrl.isNotBlank())})))
                        saveJson(reviewFile,reviews.toString())
                    }
                }
                progress("running")
                if((recovered+reviewed)%10==0)instrumentation.sendStatus(0,Bundle().apply {
                    putString("stream","\nArtwork recovery: $recovered restored, $reviewed need review, ${missing.size} total.\n")
                })
            }
            library.refresh()
            progress(if(reviewed>0) "review_needed" else "validating")
            assertEquals("Library identity retained during cover recovery",before,library.games.value.map {it.id}.toSet())
            assertTrue("All non-artwork library metadata retained",metadata==library.games.value.associate {it.id to it.copy(artwork="",artworkCredit="")})
            assertEquals("Some missing covers need manual match review",0,reviewed)
            assertEquals("All requested missing covers restored",missing.size,recovered)
            val final=library.games.value.filter {it.id in targetIds}
            assertEquals("All audited artwork targets remain",expected,final.size)
            assertTrue("All audited covers have nonempty local files",final.all {File(it.artwork).isFile && File(it.artwork).length()>0})
            progress("complete")
            instrumentation.sendStatus(0,Bundle().apply {putString("stream","\nArtwork recovery complete: $recovered restored this run; all $expected audited covers present.\n")})
        }}catch(failure: AssertionError){throw failure}
        catch(failure: Exception) {
            progress("paused")
            val reason=(failure as? ServiceException)?.reason?.name ?: failure.javaClass.simpleName
            fail("Artwork recovery paused after $recovered restored ($reason). Saved covers remain; credentials/URLs are not logged.")
        }
    }
    private fun saveJson(file: File,text: String) {
        val atomic=AtomicFile(file);val output=atomic.startWrite()
        try {output.write(text.toByteArray());atomic.finishWrite(output)}catch(e: Exception){atomic.failWrite(output);throw e}
    }
    /** Recovery-only fallback for small SNES ROMs, including single-ROM ZIPs. A provider
     * filename/title guess is insufficient: both returned hashes and byte size
     * must match the actual local ROM, and the console must also match. */
    private suspend fun romMatchedCover(game: Game,context: android.content.Context,http: ApiTransport,vault: CredentialVault): ArtworkCandidate? {
        if(game.systemId!="snes" || game.size !in 1..32*1024*1024L || game.relativePath.substringAfterLast('.').lowercase() !in setOf("sfc","smc","swc","fig","zip"))return null
        val bytes=context.contentResolver.openInputStream(Uri.parse(game.uri))?.use {readBounded(it,32*1024*1024)} ?: return null
        if(bytes.size.toLong()!=game.size)return null
        val content=singleRom(game.relativePath,bytes) ?: return null
        for(rom in romVariants(content.second)) {
            fun digest(kind: String)=MessageDigest.getInstance(kind).digest(rom).joinToString(""){"%02x".format(it)}
            val sha1=digest("SHA-1");val md5=digest("MD5");val crc=CRC32().apply {update(rom)}.value.toString(16).padStart(8,'0')
            val params=mapOf("devid" to vault.read("screenscraper.devid"),"devpassword" to vault.read("screenscraper.devpassword"),"ssid" to vault.read("screenscraper.username"),"sspassword" to vault.read("screenscraper.password"),"softname" to "AndroidRetrOS","output" to "json","systemeid" to Systems.byId(game.systemId).screenScraperId.toString(),"romtype" to "rom","romnom" to content.first,"romtaille" to rom.size.toString(),"sha1" to sha1,"md5" to md5,"crc" to crc)
            val url="https://api.screenscraper.fr/api2/jeuInfos.php".toHttpUrl().newBuilder().apply {params.forEach {(k,v)->addQueryParameter(k,v)}}.build().toString()
            val raw=try {http.get(url)}catch(e: ServiceException){if(e.reason==ServiceFailure.NOT_FOUND)continue else throw e}
            val response=JSONObject(raw).optJSONObject("response") ?: continue
            val found=response.optJSONObject("jeu") ?: continue
            if(!verifiedRom(found,rom.size.toLong(),sha1,md5))continue
            val parser=OnlineServices(object: ApiTransport {override suspend fun get(url: String,headers: Map<String,String>,ttlSeconds: Long)=JSONObject().put("response",JSONObject().put("jeux",JSONArray().put(found))).toString()},vault)
            val candidate=parser.search("screenscraper",game.title,game.systemId).singleOrNull {it.id==found.optString("id") && it.systemId==game.systemId && it.imageUrl.isNotBlank()}
            if(candidate!=null)return candidate
        }
        return null
    }
    private fun singleRom(filename: String,bytes: ByteArray): Pair<String,ByteArray>? {
        fun base(name: String)=name.replace('\\','/').substringAfterLast('/')
        val extensions=setOf("sfc","smc","swc","fig")
        if(filename.substringAfterLast('.').lowercase() in extensions)return base(filename) to bytes
        if(!filename.endsWith(".zip",true))return null
        var result: Pair<String,ByteArray>?=null
        var total=0
        ZipInputStream(ByteArrayInputStream(bytes)).use {zip ->
            var count=0
            while(true) {
                val entry=zip.nextEntry ?: break
                if(++count>128)return null
                val data=readBounded(zip,32*1024*1024-total);total+=data.size
                if(entry.isDirectory)continue
                if(entry.name.substringAfterLast('.').lowercase() in extensions) {
                    if(result!=null || data.isEmpty())return null
                    result=base(entry.name) to data
                }
            }
        }
        return result
    }
    private fun romVariants(bytes: ByteArray)=if(bytes.size>512 && bytes.size%1024==512)listOf(bytes,bytes.copyOfRange(512,bytes.size)) else listOf(bytes)
    private fun verifiedRom(game: JSONObject,size: Long,sha1: String,md5: String): Boolean {
        if(size<=0 || game.optBoolean("notgame") || game.optJSONObject("systeme")?.optString("id")!="4" || game.optString("id").isBlank())return false
        fun evidence(value: Any?,depth: Int=0): Boolean {
            if(depth>3)return false
            return when(value) {
                is JSONObject -> (value.optLong("romsize",-1)==size && value.optString("romsha1").equals(sha1,true) && value.optString("rommd5").equals(md5,true)) || value.keys().asSequence().any {evidence(value.opt(it),depth+1)}
                is JSONArray -> (0 until value.length()).any {evidence(value.opt(it),depth+1)}
                else -> false
            }
        }
        return evidence(game.opt("rom")) || evidence(game.opt("roms"))
    }
    @Test fun fingerprintEvidenceRequiresOneWholeMatchingRomAndCorrectPlatform() {
        fun record(sha1: String="sha",md5: String="md5",size: Long=1024)=JSONObject().put("romsha1",sha1).put("rommd5",md5).put("romsize",size)
        fun game(records: JSONArray=JSONArray().put(record()),system: String="4")=JSONObject().put("id","9").put("systeme",JSONObject().put("id",system)).put("roms",records)
        assertTrue(verifiedRom(game(),1024,"sha","md5"))
        assertFalse(verifiedRom(game(),1024,"wrong","md5"))
        assertFalse(verifiedRom(game(),1024,"sha","wrong"))
        assertFalse(verifiedRom(game(),2048,"sha","md5"))
        assertFalse(verifiedRom(game(system="3"),1024,"sha","md5"))
        assertFalse(verifiedRom(game().put("notgame",true),1024,"sha","md5"))
        assertFalse(verifiedRom(game(JSONArray().put(record(md5="wrong")).put(record(sha1="wrong"))),1024,"sha","md5"))
        assertFalse(verifiedRom(game(),0,"sha","md5"))
        val payload=ByteArray(1024){1};val variants=romVariants(ByteArray(512)+payload)
        assertEquals(2,variants.size);assertArrayEquals(payload,variants.last())
        fun hash(bytes: ByteArray,kind: String)=MessageDigest.getInstance(kind).digest(bytes).joinToString(""){"%02x".format(it)}
        val sha=hash(payload,"SHA-1");val md5=hash(payload,"MD5")
        val found=game(JSONArray().put(record(sha,md5,payload.size.toLong())))
        assertTrue(verifiedRom(found,variants.last().size.toLong(),hash(variants.last(),"SHA-1"),hash(variants.last(),"MD5")))
        assertFalse(verifiedRom(found,variants.first().size.toLong(),hash(variants.first(),"SHA-1"),hash(variants.first(),"MD5")))
        assertEquals(1,romVariants(ByteArray(512)).size)
    }
    @Test fun zipIdentityUsesOneBoundedRomWithoutExtractingPaths() {
        fun zipped(entries: List<Pair<String,ByteArray>>): ByteArray {
            val output=ByteArrayOutputStream()
            ZipOutputStream(output).use {zip->entries.forEach {(name,bytes)->zip.putNextEntry(ZipEntry(name));zip.write(bytes);zip.closeEntry()}}
            return output.toByteArray()
        }
        val payload=ByteArray(1024){7}
        val single=singleRom("Fixture.zip",zipped(listOf("readme.txt" to byteArrayOf(1),"folder/Fixture.sfc" to payload)))!!
        assertEquals("Fixture.sfc",single.first);assertArrayEquals(payload,single.second)
        assertNull(singleRom("Fixture.zip",zipped(listOf("One.sfc" to payload,"Two.smc" to payload))))
        assertNull(singleRom("Fixture.zip",zipped(listOf("readme.txt" to payload))))
        assertThrows(ServiceException::class.java) {singleRom("Fixture.zip",zipped(listOf("Large.sfc" to ByteArray(32*1024*1024+1))))}
        assertThrows(ServiceException::class.java) {singleRom("Fixture.zip",zipped(listOf("folder/" to ByteArray(32*1024*1024+1))))}
        assertThrows(ServiceException::class.java) {singleRom("Fixture.zip",zipped(listOf("one.txt" to ByteArray(17*1024*1024),"two.txt" to ByteArray(17*1024*1024))))}
        assertNull(singleRom("Fixture.zip",zipped(List(128){"note-$it.txt" to byteArrayOf(1)}+listOf("Late.sfc" to payload))))
    }
    /** Sequential recovery honours the allowance returned by ssuserInfos. No
     * credential-bearing response or media URL is persisted. */
    private class RecoveryQuotaTransport(private val web: ApiTransport,private val screenScraper: Boolean): ApiTransport {
        private var allowanceKnown=false
        private var remaining=Long.MAX_VALUE
        private var gap=0L
        private var next=0L
        fun summary()=if(screenScraper) "minimum request gap ${gap}ms; remaining daily requests $remaining" else "provider throttling enabled"
        fun requireAllowance() {check(allowanceKnown && remaining>0) {"ScreenScraper allowance unavailable or exhausted"}}
        suspend fun beforeRequest() {
            if(!screenScraper)return
            if(remaining<=0)throw ServiceException("ScreenScraper daily allowance exhausted.",ServiceFailure.RATE_LIMIT)
            val wait=next-android.os.SystemClock.elapsedRealtime();if(wait>0)delay(wait)
            next=android.os.SystemClock.elapsedRealtime()+gap
            if(remaining<Long.MAX_VALUE)remaining--
        }
        override suspend fun get(url: String,headers: Map<String,String>,ttlSeconds: Long): String {
            beforeRequest()
            val text=web.get(url,headers,0)
            if(screenScraper)JSONObject(text).optJSONObject("response")?.optJSONObject("ssuser")?.let {user ->
                val perMinute=user.optLong("maxrequestspermin",-1)
                val perDay=user.optLong("maxrequestsperday",-1)
                val used=user.optLong("requeststoday",-1)
                if(perMinute>0 && perDay>0 && used>=0) {
                    gap=maxOf(gap,(60_000+perMinute-1)/perMinute+100)
                    remaining=minOf(remaining,(perDay-used).coerceAtLeast(0));allowanceKnown=true
                    next=maxOf(next,android.os.SystemClock.elapsedRealtime()+gap)
                }
            }
            return text
        }
    }
}
