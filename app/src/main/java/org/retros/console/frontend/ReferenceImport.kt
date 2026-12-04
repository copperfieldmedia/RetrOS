package org.retros.console.frontend

import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.retros.console.theme.ConsoleButton
import org.retros.console.AppViewModel
import org.retros.console.library.GameMedia
import org.retros.console.model.Game
import java.io.File

@Composable fun ReferenceImport(vm:AppViewModel,game:Game) {
    if(!game.root.startsWith("content:"))return
    val ctx=LocalContext.current
    var kind by rememberSaveable {mutableStateOf("guide")}
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri-> if(uri!=null)vm.action {
        val media=withContext(Dispatchers.IO){
            val name=ctx.contentResolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)?.use { if(it.moveToFirst())it.getString(0)else null } ?: error("File unavailable.")
            val ext=name.substringAfterLast('.').lowercase()
            require(GameMedia.candidate("",GameMedia.directory(kind),name,uri.toString())!=null) {"Choose a PDF manual or a PDF or HTML guide."}
            val f=File.createTempFile("reference-",".tmp",ctx.cacheDir)
            try {
                ctx.contentResolver.openInputStream(uri)!!.use {input->f.outputStream().use {out->input.copyTo(out)}}
                val stem=game.relativePath.substringAfterLast('/').substringBeforeLast('.')
                val label=name.substringBeforeLast('.').replace(Regex("[^\\p{L}\\p{N} _-]"),"").take(64).trim()
                val chosen=if(label.isBlank() || label.equals(stem,true))"$stem-$kind.$ext" else "$stem--$label-$kind.$ext"
                GameMedia.publish(ctx,game,kind,f,ext,originalName=chosen)
            } finally {f.delete()}
        }
        vm.repository.update(game.id){it.copy(media=GameMedia.encode(GameMedia.decode(it.media)+media))}
        vm.notify("Reference added.")
    }}
    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
        ConsoleButton("Add manual",{kind="manual";picker.launch(arrayOf("application/pdf"))})
        ConsoleButton("Add guide",{kind="guide";picker.launch(arrayOf("application/pdf","text/html","application/xhtml+xml"))})
    }
}
