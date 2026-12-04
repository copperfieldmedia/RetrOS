package org.retros.console.emulation.runtime

import android.content.Context
import android.content.Intent

/** One foreground relocation attempt per public-output attachment; retained with the session owner. */
internal class NativeDisplayReattachment {
    data class Request internal constructor(val generation: Long, val at: Long, val outputs: Set<Int>)
    private var outputs = emptySet<Int>()
    private var attempted = false
    private var generation = 0L
    private var pending: Request? = null

    fun observe(available: Set<Int>) {
        val next = available.filter { it in 1..65535 }.take(64).toSet()
        if (next != outputs) {
            outputs = next
            attempted = false
            cancel()
        }
    }

    fun begin(actualDisplay: Int, safe: Boolean, now: Long): Request? {
        if (!safe || actualDisplay != 0 || outputs.isEmpty() || attempted || now < 0) return null
        attempted = true
        return Request(++generation, now, outputs.toSet()).also { pending = it }
    }

    fun consume(request: Request, target: Int, actualDisplay: Int, safe: Boolean, now: Long): Boolean {
        if (pending != request) return false
        pending = null
        return request.generation == generation && request.outputs == outputs && target in outputs &&
            actualDisplay == 0 && safe && now - request.at in 0..1500
    }

    /** Cancellation never turns a refused/abandoned request into an unbounded retry loop. */
    fun cancel() { generation++; pending = null }
}

/** Token-only intents may reuse an existing Activity; they can never create a native session. */
internal object NativeDisplayRelocation {
    private const val ACTION = "org.retros.console.action.REATTACH_NATIVE_DISPLAY"
    private const val TOKEN = "existing_native_token"
    fun intent(context: Context, token: String) = Intent(context, NativeGameActivity::class.java)
        .setAction(ACTION).putExtra(TOKEN, token).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
    fun isRequest(intent: Intent?) = intent?.action == ACTION
    fun matches(intent: Intent?, token: String) = isRequest(intent) && token.isNotEmpty() &&
        intent?.getStringExtra(TOKEN) == token && intent?.extras?.keySet() == setOf(TOKEN)
}
