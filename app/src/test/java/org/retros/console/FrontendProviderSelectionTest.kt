package org.retros.console

import org.junit.Assert.*
import org.junit.Test
import org.retros.console.execution.*
import org.retros.console.model.Game

class FrontendProviderSelectionTest {
    private val game = Game("game", "Game", "gb")
    private fun choice(id: String, installed: Boolean=true, ready: Boolean=installed) =
        ExecutionAvailability(ExecutionDescriptor(id,id,ExecutionMode.EMULATED,"",true),installed,ready=ready)

    @Test fun explicitProviderSurvivesUnavailableOrMissingAdapter() {
        val choices = listOf(choice("native:sameboy"),choice("retroarch",false))
        assertEquals("retroarch",preferredProviderId(game.copy(providerId="retroarch"),choices))
        assertEquals("removed-adapter",preferredProviderId(game.copy(providerId="removed-adapter"),choices))
        assertEquals("native:sameboy",preferredProviderId(game.copy(providerId="native:sameboy"),emptyList()))
    }

    @Test fun playedLegacyEntryKeepsExternalOrderEvenWithReadyBundledCores() {
        val choices = listOf(choice("native:sameboy"),choice("standalone"),choice("retroarch"))
        assertEquals("standalone",preferredProviderId(game.copy(lastPlayed=42),choices))
        assertEquals("retroarch",preferredProviderId(game.copy(lastPlayed=42),choices.map {
            if(it.provider.id=="standalone")it.copy(installed=false,ready=false) else it
        }))
    }

    @Test fun playedLegacyEntryRequiresSetupOrChoiceInsteadOfNativeFallback() {
        val played = game.copy(lastPlayed=42)
        assertEquals("retroarch",preferredProviderId(played,listOf(choice("native:sameboy"),choice("retroarch",ready=false))))
        assertEquals("",preferredProviderId(played,listOf(choice("native:sameboy"),choice("retroarch",false))))
        assertEquals("",preferredProviderId(played,listOf(choice("native:sameboy"))))
    }

    @Test fun dingooArchivesAutomaticallyUseTheirCompatibleCoreAfterAnOldLaunchAttempt() {
        val arcade = game.copy(systemId = "arcade", relativePath = "cps2/Game.7z", contentFormat = "cp2", lastPlayed = 42)
        val choices = listOf(choice("native:cps2"))
        for (old in listOf("", "native:mame", "retroarch")) {
            assertEquals("native:cps2", preferredProviderId(arcade.copy(providerId = old), choices))
        }
        assertEquals("", preferredProviderId(arcade, listOf(choice("native:cps2", ready = false))))
    }

    @Test fun unplayedEntryCanPreferReadyNativeButNeverAnUnreadyOrUninstalledDefault() {
        val choices = listOf(choice("native:sameboy"),choice("retroarch"))
        assertEquals("native:sameboy",preferredProviderId(game,choices))
        assertEquals("retroarch",preferredProviderId(game,choices.map {
            if(it.provider.id.startsWith("native:"))it.copy(ready=false) else it
        }))
        assertEquals("retroarch",preferredProviderId(game,listOf(choice("native:sameboy",false,true),choice("retroarch"))))
        assertEquals("",preferredProviderId(game,listOf(choice("native:sameboy",ready=false))))
    }

    @Test fun pinnedNativeEntryDoesNotSwitchSaveStoresWhenCoreIsDisabled() {
        val pinned = game.copy(lastPlayed=42,providerId="native:sameboy")
        assertEquals("native:sameboy",preferredProviderId(pinned,listOf(choice("native:sameboy",ready=false),choice("retroarch"))))
        assertEquals("native:sameboy",preferredProviderId(pinned,listOf(choice("retroarch"))))
    }
}
