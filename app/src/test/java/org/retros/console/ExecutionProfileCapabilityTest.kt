package org.retros.console

import android.app.Activity
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.retros.console.emulator.EmulatorRegistry
import org.retros.console.emulator.LaunchResult
import org.retros.console.execution.*
import org.retros.console.model.Game
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A recording fixture tests dispatch policy; it never starts a stream or applies a real profile. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28], manifest=Config.NONE, application=android.app.Application::class)
class ExecutionProfileCapabilityTest {
    private val context=ApplicationProvider.getApplicationContext<Context>()
    private val game=Game("stream-fixture", "Synthetic remote game", "stream", uri="fixture://host/title")
    private val fixtureResult=LaunchResult.Failure("Fixture recorded the request; no remote session exists")
    private inner class RecordingProvider(id: String, controls: Boolean=false, compatibility: Boolean=false): GameExecutionProvider {
        override val descriptor=ExecutionDescriptor(id, "Recording fixture", ExecutionMode.STREAMING, "https://example.invalid", true,
            controllerProfiles=controls, compatibilityProfiles=compatibility)
        val received=mutableListOf<GameLaunchRequest>()
        override fun supports(game: Game)=game.systemId in setOf("stream", "pc")
        override fun availability(context: Context,game: Game)=ExecutionAvailability(descriptor, true, "fixture")
        override suspend fun launch(activity: Activity,request: GameLaunchRequest): LaunchResult {received.add(request);return fixtureResult}
    }
    private fun registry(vararg providers: GameExecutionProvider)=ExecutionRegistry(context, EmulatorRegistry(context), providers.toList())

    @Test fun defaultProfilesReachAnAdapterThatDoesNotClaimCustomProfileSupport()=runBlocking {
        val provider=RecordingProvider("default-only")
        val request=GameLaunchRequest(game)
        assertEquals(fixtureResult, registry(provider).launch(Activity(), request, provider.descriptor.id))
        assertSame(request, provider.received.single())
    }

    @Test fun capabilityIsCheckedOnTheSelectedAdapterNotAnotherInstalledAdapter()=runBlocking {
        val selected=RecordingProvider("limited")
        val other=RecordingProvider("capable", controls=true, compatibility=true)
        val registry=registry(selected, other)
        val requests=listOf(GameLaunchRequest(game, controllerProfileId="controls-custom"), GameLaunchRequest(game, compatibilityProfileId="compat-custom"))
        requests.forEach {request ->
            val result=registry.launch(Activity(), request, selected.descriptor.id)
            assertTrue(result is LaunchResult.Failure)
            assertNotEquals(fixtureResult, result)
        }
        assertTrue(selected.received.isEmpty())
        assertTrue(other.received.isEmpty())
    }

    @Test fun adapterDeclaringBothCapabilitiesReceivesTheUnmodifiedProfileReferences()=runBlocking {
        val provider=RecordingProvider("capable", controls=true, compatibility=true)
        val request=GameLaunchRequest(game, options=mapOf("host" to "fixture-host"), controllerProfileId="controls-custom", compatibilityProfileId="compat-custom")
        assertEquals(fixtureResult, registry(provider).launch(Activity(), request, provider.descriptor.id))
        assertSame(request, provider.received.single())
        assertEquals("controls-custom", provider.received.single().controllerProfileId)
        assertEquals("compat-custom", provider.received.single().compatibilityProfileId)
    }

    @Test fun controllerAndCompatibilityCapabilitiesAreIndependent()=runBlocking {
        val controls=RecordingProvider("controls-only", controls=true)
        val compatibility=RecordingProvider("compatibility-only", compatibility=true)
        val registry=registry(controls, compatibility)
        val controlRequest=GameLaunchRequest(game, controllerProfileId="controls-custom")
        val compatibilityRequest=GameLaunchRequest(game, compatibilityProfileId="compat-custom")
        assertEquals(fixtureResult, registry.launch(Activity(), controlRequest, controls.descriptor.id))
        assertEquals(fixtureResult, registry.launch(Activity(), compatibilityRequest, compatibility.descriptor.id))
        val both=GameLaunchRequest(game, controllerProfileId="controls-custom", compatibilityProfileId="compat-custom")
        assertNotEquals(fixtureResult, registry.launch(Activity(), both, controls.descriptor.id))
        assertNotEquals(fixtureResult, registry.launch(Activity(), both, compatibility.descriptor.id))
        assertEquals(listOf(controlRequest), controls.received)
        assertEquals(listOf(compatibilityRequest), compatibility.received)
    }

    @Test fun declaringCapabilitiesDoesNotBypassTheOptionalPcSubsystemGate()=runBlocking {
        val provider=RecordingProvider("pc-fixture", controls=true, compatibility=true)
        val pc=game.copy(systemId="pc")
        val request=GameLaunchRequest(pc, controllerProfileId="controls-custom", compatibilityProfileId="compat-custom")
        assertNotEquals(fixtureResult, registry(provider).launch(Activity(), request, provider.descriptor.id))
        assertTrue(provider.received.isEmpty())
        assertEquals(fixtureResult, registry(provider).launch(Activity(), request.copy(options=mapOf("pc_enabled" to "true")), provider.descriptor.id))
        assertEquals(1, provider.received.size)
    }
}
