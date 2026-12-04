package org.retros.console.execution

import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import org.retros.console.data.LibraryRepository
import org.retros.console.emulator.LaunchResult
import org.retros.console.model.Game

/** Record only an actual dispatch; launching another activity may immediately stop this UI. */
internal suspend fun dispatchAndRecordGameLaunch(
    game: Game,
    providerId: String,
    repository: LibraryRepository,
    onHistoryFailure: (String) -> Unit = {},
    dispatch: suspend () -> LaunchResult
): LaunchResult {
    val result = dispatch()
    when (result) {
        is LaunchResult.Dispatched -> withContext(NonCancellable) {
            try { repository.recordPlayed(game, providerId) }
            catch (_: Exception) { onHistoryFailure("Game opened, but play history and its provider preference could not be saved.") }
        }
        LaunchResult.Simulated -> if (game.demo) {
            try { repository.recordPlayed(game) }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) { onHistoryFailure("Demo opened, but its play history could not be saved.") }
        }
        else -> Unit
    }
    return result
}
