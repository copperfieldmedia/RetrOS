package org.retros.console.emulation.runtime

import android.app.ActivityManager
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.retros.console.emulation.shaders.*

@Composable internal fun NativeGameVideo(
    session: NativeSession, selection: ShaderSelection, inputWidth: Int, inputHeight: Int, aspect:Float, fps:Float, modifier: Modifier,
    retry: Int, onDisplay: (SurfaceView, Boolean) -> Unit, onMessage: (String) -> Unit
) = key(session) {
    val context = LocalContext.current.applicationContext
    val report by rememberUpdatedState(onDisplay)
    val message by rememberUpdatedState(onMessage)
    var loaded by remember { mutableStateOf<Pair<String,ShaderPreset>?>(null) }
    var rejectedId by remember { mutableStateOf<String?>(null) }
    var hadSurface by remember { mutableStateOf(false) }
    val currentId by rememberUpdatedState(selection.id)
    LaunchedEffect(selection.id,retry) {
        rejectedId = null
        message("")
        if (selection.id == "off") { loaded = null; return@LaunchedEffect }
        try {
            check(context.getSystemService(ActivityManager::class.java).deviceConfigurationInfo.reqGlEsVersion >= 0x30000) {
                "This display requires OpenGL ES 3 for shaders."
            }
            val preset = withContext(Dispatchers.IO) { ShaderLibrary.load(context,selection.id) }
            loaded = selection.id to preset
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) { rejectedId = selection.id; message("Original video active. ${e.message ?: "Could not open this preset."}") }
    }
    val active = loaded
    if (selection.id != "off" && rejectedId != selection.id && active == null && !hadSurface) {
        // A cold launch waits for its requested surface before engines create their swapchain.
        Box(modifier)
    } else if (selection.id == "off" || rejectedId == selection.id || active == null) {
        AndroidView(modifier=modifier, factory={ context ->
            SurfaceView(context).apply {
                val view=this
                val token=session.newSurfaceToken()
                val cb=object : SurfaceHolder.Callback {
                    fun bind() { if(holder.surface.isValid) {hadSurface=true;session.attachSurface(token,holder.surface);report(view,true)} }
                    override fun surfaceCreated(holder: SurfaceHolder) = bind()
                    override fun surfaceChanged(holder: SurfaceHolder, format:Int,w:Int,h:Int) = bind()
                    override fun surfaceDestroyed(holder: SurfaceHolder) {session.detachSurface(token);report(view,false)}
                }
                holder.addCallback(cb)
            }
        })
    } else {
        val profile = if (active.first == selection.id) selection else ShaderSelection(active.first)
        val timeline by session.videoTimeline.collectAsStateWithLifecycle()
        val filter = VideoFilter(active.second,profile,inputWidth,inputHeight,aspect,fps,timeline)
        AndroidView(modifier=modifier, factory={ context ->
            val token=session.newSurfaceToken()
            ShaderSurface(context,filter,
                { view, producer -> hadSurface=true;session.attachSurface(token,producer);report(view,true) },
                { view -> session.detachSurface(token);report(view,false) },
                { id, reason -> if (currentId == id) { rejectedId=id;message("Original video active. $reason") } })
        }, update={ it.configure(filter) })
    }
    Unit
}
