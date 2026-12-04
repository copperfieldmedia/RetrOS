package org.retros.console.emulation.runtime

internal class UnsafeCoreState: IllegalStateException("State recovery failed.")

/** A rejected state can partially mutate a core; restore the last snapshot before continuing. */
internal object SafeStateRestore {
    fun load(requested: ByteArray, previous: ByteArray, apply: (ByteArray)->Unit) {
        try { apply(requested) } catch (failure: Exception) {
            try { apply(previous) } catch (_: Exception) { throw UnsafeCoreState() }
            throw failure
        }
    }
}
