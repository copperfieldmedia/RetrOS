package org.retros.console

import android.content.Context
import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.*
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.retros.console.online.*
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28],application=android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WebTransportTest {
    private val context=ApplicationProvider.getApplicationContext<Context>()
    private val endpoint="https://api.screenscraper.fr/api2/test?devpassword=fixture-secret"
    private fun client(code: Int=200,body: String="{}",headers: Map<String,String> = emptyMap(),count: AtomicInteger=AtomicInteger())=OkHttpClient.Builder().addInterceptor { chain ->
        count.incrementAndGet()
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(code).message("Fixture")
            .apply {headers.forEach { (k,v)->header(k,v)}}.body(body.toResponseBody("application/json".toMediaType())).build()
    }.build()

    @Test fun credentialBearingResponsesAreMemoryOnlyAndCleared()=runBlocking {
        val count=AtomicInteger()
        val text="""{"image":"https://api.screenscraper.fr/media?password=fixture-secret"}"""
        val transport=WebTransport(context,client(body=text,count=count))
        assertEquals(text,transport.get(endpoint,ttlSeconds=60))
        assertEquals(text,transport.get(endpoint,ttlSeconds=60));assertEquals(1,count.get())
        val diskFiles=(context.cacheDir.walkTopDown()+context.filesDir.walkTopDown()).filter {it.isFile}.toList()
        assertFalse(diskFiles.any {it.readBytes().toString(Charsets.UTF_8).contains("fixture-secret")})
        transport.clearCache();transport.get(endpoint,ttlSeconds=60);assertEquals(2,count.get())
    }
    @Test fun retryAfterStopsQueuedRequestWithoutContactingProviderAgain()=runBlocking {
        val count=AtomicInteger();val transport=WebTransport(context,client(429,headers=mapOf("Retry-After" to "300"),count=count))
        repeat(2) {assertTrue(runCatching {transport.get(endpoint)}.exceptionOrNull() is ServiceException)}
        assertEquals(1,count.get())
    }
    @Test fun screenScraperDeveloperRejectionIdentifiesCorrectFieldsWithoutResponseOrSecrets()=runBlocking {
        val failure=runCatching {WebTransport(context,client(403,body="private-server-response fixture-secret")).get(endpoint)}.exceptionOrNull() as ServiceException
        assertEquals(ServiceFailure.AUTH,failure.reason)
        assertTrue(failure.message!!.contains("HTTP 403"))
        assertTrue(failure.message!!.contains("Dev Pseudo and Password"))
        assertFalse(failure.message!!.contains("fixture-secret"))
        assertFalse(failure.message!!.contains("private-server-response"))
    }
    @Test fun screenScraperClosureIsNotMisreportedAsBadDeveloperCredentials()=runBlocking {
        val failure=runCatching {WebTransport(context,client(401)).get(endpoint)}.exceptionOrNull() as ServiceException
        assertEquals(ServiceFailure.OTHER,failure.reason)
        assertTrue(failure.message!!.contains("unavailable"))
        assertTrue(failure.message!!.contains("HTTP 401"))
    }
    @Test fun otherProviderAuthenticationErrorsDoNotMentionScreenScraperFields()=runBlocking {
        for(code in listOf(401,403)) {
            val failure=runCatching {WebTransport(context,client(code)).get("https://api.thegamesdb.net/v1/Platforms?apikey=fixture-secret")}.exceptionOrNull() as ServiceException
            assertEquals(ServiceFailure.AUTH,failure.reason)
            assertFalse(failure.message!!.contains("ScreenScraper"))
            assertFalse(failure.message!!.contains("fixture-secret"))
        }
    }
    @Test fun cancellationCancelsUnderlyingHttpCall()=runBlocking {
        val started=CompletableDeferred<Call>();val stopped=CompletableDeferred<Unit>()
        val http=OkHttpClient.Builder().addInterceptor { chain ->
            started.complete(chain.call())
            try {while(!chain.call().isCanceled()) Thread.sleep(5)} finally {stopped.complete(Unit)}
            throw java.io.IOException("fixture cancelled")
        }.build()
        val transport=WebTransport(context,http)
        val job=launch {transport.get(endpoint)}
        val call=withTimeout(5000) {started.await()}
        job.cancelAndJoin();withTimeout(5000) {stopped.await()}
        assertTrue(call.isCanceled())
    }
    @Test fun unrelatedHostsAndRedirectsCannotReceiveCredentials()=runBlocking {
        val count=AtomicInteger();val transport=WebTransport(context,client(302,headers=mapOf("Location" to "https://unrelated.example/"),count=count))
        assertTrue(runCatching {transport.get("https://unrelated.example/?key=fixture-secret")}.exceptionOrNull() is IllegalArgumentException)
        assertEquals(0,count.get())
        assertTrue(runCatching {transport.get(endpoint)}.exceptionOrNull() is ServiceException)
        assertEquals(1,count.get())
        assertTrue(runCatching {transport.artwork("https://screenscraper.fr.unrelated.example/cover",File(context.cacheDir,"bad"))}.exceptionOrNull() is IllegalArgumentException)
    }
    @Test fun malformedArtworkNeverReplacesExistingImage()=runBlocking {
        val target=File(context.cacheDir,"selected-artwork").apply {writeText("existing image")}
        val http=OkHttpClient.Builder().addInterceptor { chain -> Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("Fixture").body("not an image".toResponseBody("image/png".toMediaType())).build() }.build()
        assertTrue(runCatching {WebTransport(context,http).artwork("https://cdn.steamgriddb.com/cover.png",target)}.exceptionOrNull() is ServiceException)
        assertEquals("existing image",target.readText())
    }
    @Test fun validArtworkIsWrittenWithoutItsCredentialBearingUrl()=runBlocking {
        val output=ByteArrayOutputStream()
        Bitmap.createBitmap(2,2,Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG,100,output)
        val bytes=output.toByteArray()
        val http=OkHttpClient.Builder().addInterceptor { chain -> Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("Fixture").body(bytes.toResponseBody("image/png".toMediaType())).build() }.build()
        val target=File(context.cacheDir,"image-only")
        WebTransport(context,http).artwork("https://api.screenscraper.fr/cover?password=fixture-secret",target)
        assertArrayEquals(bytes,target.readBytes())
        assertFalse(target.readBytes().toString(Charsets.UTF_8).contains("fixture-secret"))
    }
}
