package org.retros.console

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext
import org.retros.console.data.CredentialVault
import org.retros.console.online.*
import java.util.concurrent.TimeUnit

/** One explicitly requested account check. Only fixed labels, booleans and
 * HTTP status leave the device; no credential, URL or response text is logged. */
@RunWith(AndroidJUnit4::class)
class ScreenScraperDiagnosticsTest {
    @Test fun connectionMetadataOnly() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("retros.diagnoseScreenScraper") == "true")
        val vault=GlobalContext.get().get<CredentialVault>()
        for(key in listOf("devid","devpassword","username","password")) {
            val value=vault.read("screenscraper.$key")
            println("ScreenScraper field=$key present=${value.isNotBlank()} surroundingWhitespace=${value!=value.trim()}")
        }
        val client=OkHttpClient.Builder().connectTimeout(15,TimeUnit.SECONDS)
            .readTimeout(25,TimeUnit.SECONDS).callTimeout(35,TimeUnit.SECONDS)
            .followRedirects(false).followSslRedirects(false).addInterceptor { chain ->
                val response=chain.proceed(chain.request())
                val body=response.peekBody(16*1024).string().trimStart('\uFEFF',' ','\r','\n','\t')
                val json=runCatching {JSONObject(body)}.getOrNull()
                val user=json?.optJSONObject("response")?.optJSONObject("ssuser")
                println("ScreenScraper http=${response.code} json=${json!=null} userObject=${user!=null}")
                if(user!=null) println("ScreenScraper memberMatches=${user.optString("id").equals(vault.read("screenscraper.username"),true)} zeroAllowance=${user.optInt("maxrequestsperday",-1)==0}")
                response
            }.build()
        val result=runCatching {OnlineServices(WebTransport(InstrumentationRegistry.getInstrumentation().targetContext,client),vault).test("screenscraper")}
        println("ScreenScraper connected=${result.isSuccess} failureCategory=${(result.exceptionOrNull() as? ServiceException)?.reason?.name ?: "NONE_OR_UNCLASSIFIED"}")
        assertTrue("ScreenScraper connection did not pass; see metadata-only diagnostics",result.isSuccess)
    }
}
