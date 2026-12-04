package org.retros.console.online

object AccountUpdates {
    private val events=kotlinx.coroutines.flow.MutableSharedFlow<String>(extraBufferCapacity=8)
    val changes=events as kotlinx.coroutines.flow.SharedFlow<String>
    fun changed(provider: String){events.tryEmit(provider)}
}
