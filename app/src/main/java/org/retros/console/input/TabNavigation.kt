package org.retros.console.input

import android.view.KeyEvent
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlin.math.abs

internal fun handleTabKey(event: KeyEvent, step: (Int) -> Unit): Boolean {
    val bindings = ControllerBindings.config.value
    val direction = when (event.keyCode) {
        bindings.previous -> -1
        bindings.next -> 1
        else -> return false
    }
    if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) step(direction)
    return true
}

@Composable internal fun Modifier.tabSwipes(enabled: Boolean, step: (Int) -> Unit): Modifier {
    val currentStep by rememberUpdatedState(step)
    if (!enabled) return this
    return pointerInput(Unit) {
        var travel = 0f
        detectHorizontalDragGestures(
            onDragStart = { travel = 0f },
            onDragEnd = { if (abs(travel) > 80.dp.toPx()) currentStep(if (travel < 0) 1 else -1) }
        ) { _, dx -> travel += dx }
    }
}
