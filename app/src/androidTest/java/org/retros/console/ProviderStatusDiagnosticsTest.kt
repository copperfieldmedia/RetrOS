package org.retros.console

import android.os.Bundle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext
import org.retros.console.data.CredentialVault
import org.retros.console.online.*
import java.util.concurrent.TimeUnit

/** Explicit connection probe: only field-presence, HTTP status and fixed failure
 * category leave the device. No response body, account values or URLs. */
@RunWith(AndroidJUnit4::class)
class ProviderStatusDiagnosticsTest {
    @Test fun connectionStatusOnly(): Unit=runBlocking {
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        val provider=InstrumentationRegistry.getArguments().getString("retros.diagnoseService","")
        assumeTrue(provider in setOf("thegamesdb","screenscraper"))
        fun report(message: String)=instrumentation.sendStatus(0,Bundle().apply {putString("stream","\n$message\n")})
        val vault=GlobalContext.get().get<CredentialVault>()
        val complete=Accounts.all.single {it.id==provider}.fields.all {vault.read("$provider.${it.key}").isNotBlank()}
        report("Provider=$provider fieldsComplete=$complete")
        val client=OkHttpClient.Builder().connectTimeout(15,TimeUnit.SECONDS).readTimeout(25,TimeUnit.SECONDS)
            .callTimeout(35,TimeUnit.SECONDS).followRedirects(false).followSslRedirects(false)
            .addInterceptor {chain->chain.proceed(chain.request()).also {report("Provider=$provider HTTP=${it.code}")}}.build()
        val result=runCatching {OnlineServices(WebTransport(instrumentation.targetContext,client),vault).test(provider)}
        report("Provider=$provider connected=${result.isSuccess} failureCategory=${(result.exceptionOrNull() as? ServiceException)?.reason?.name ?: "NONE_OR_UNCLASSIFIED"}")
        assertTrue("Configured provider connection failed; see status-only diagnostics",result.isSuccess)
    }
}
