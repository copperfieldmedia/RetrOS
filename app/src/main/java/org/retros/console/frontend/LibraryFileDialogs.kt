package org.retros.console.frontend

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.retros.console.library.DeleteRomPlan
import org.retros.console.theme.*

@Composable fun DeleteRomDialog(plan: DeleteRomPlan,cancel: ()->Unit,confirm: ()->Unit) {
    ConsoleDialog(onDismissRequest=cancel,title={Text("Delete ROM files?")},text={Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
        Text("Permanently delete ${plan.files.size} files (${android.text.format.Formatter.formatFileSize(androidx.compose.ui.platform.LocalContext.current,plan.bytes)}) from their source. This cannot be undone.")
        Column(Modifier.heightIn(max=180.dp).verticalScroll(rememberScrollState())) {plan.files.forEach {Text(it)}}
        Text("Saves, play history and artwork will stay in RetrOS."+(if(plan.keptShared>0)" ${plan.keptShared} shared disc files will be kept." else ""),color=LocalTokens.current.muted)
    }},confirmButton={ConsoleButton("Delete files",confirm)},dismissButton={
        val focus=remember {FocusRequester()}
        LaunchedEffect(Unit){repeat(3){withFrameNanos{}};focus.requestFocus()}
        ConsoleButton("Cancel",cancel,Modifier.focusRequester(focus),primary=true)
    })
}
