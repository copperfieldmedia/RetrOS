package org.retros.console.execution

import org.retros.console.model.Game

/** Blank providers on played entries predate bundled cores and used external save stores. */
fun preferredProviderId(game: Game, choices: List<ExecutionAvailability>): String {
    if (game.dingooCps2 && choices.none { it.provider.id == game.providerId && it.installed && it.ready } &&
        choices.any { it.provider.id == "native:cps2" && it.installed && it.ready }) return "native:cps2"
    if (game.providerId.isNotBlank()) return game.providerId
    val preserveLegacy = game.lastPlayed > 0 && !game.demo
    val eligible = if (preserveLegacy) choices.filterNot { it.provider.id.startsWith("native:") } else choices
    return eligible.firstOrNull { it.installed && it.ready }?.provider?.id
        // Let an installed legacy adapter open its existing setup flow.
        ?: eligible.firstOrNull { preserveLegacy && it.installed }?.provider?.id
        .orEmpty()
}
