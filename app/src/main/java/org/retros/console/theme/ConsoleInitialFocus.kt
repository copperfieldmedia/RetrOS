package org.retros.console.theme

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalWindowInfo

/** Acquire Compose focus without a sacrificial confirm press or activating a control. */
@Composable internal fun ConsoleInitialFocus(content: @Composable ()->Unit) {
    val manager=LocalFocusManager.current
    val input=LocalInputModeManager.current
    val window=LocalWindowInfo.current
    var focused by remember {mutableStateOf(false)}
    LaunchedEffect(window.isWindowFocused) {
        if(window.isWindowFocused) {
            // The first frame attaches lazy items; the next can request their focus.
            repeat(2){withFrameNanos {}}
            input.requestInputMode(InputMode.Keyboard)
            if(!focused)manager.moveFocus(FocusDirection.Next)
        }
    }
    Box(Modifier.onFocusChanged {focused=it.hasFocus}.focusGroup()){content()}
}
