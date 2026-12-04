package org.retros.console.frontend

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.graphics.drawable.BitmapDrawable
import androidx.core.net.toUri
import androidx.core.graphics.get
import androidx.compose.animation.core.*
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import coil.imageLoader
import coil.request.ImageRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.retros.console.library.GameMedia
import org.retros.console.model.Game
import org.retros.console.theme.*
import java.io.File
import kotlin.math.cos

internal data class SceneTarget(val system: String, val fanart: String?=null, val cover: String?=null)
internal fun gameScene(game: Game): SceneTarget {
    val media = GameMedia.decode(game.media)
    return SceneTarget(game.systemId, media.firstOrNull { it.kind == "fanart" }?.uri,
        game.artwork.ifBlank { GameMedia.cover(media)?.uri.orEmpty() }.ifBlank { null })
}

internal class FocusedScene {
    var target by mutableStateOf<SceneTarget?>(null)
        private set
    private var owner: Any? = null
    fun select(token: Any, item: SceneTarget) { owner=token; target=item }
    fun release(token: Any) { if(owner===token) { owner=null; target=null } }
}
internal val LocalFocusedScene = staticCompositionLocalOf<FocusedScene?> { null }

@Composable internal fun FocusScene(focused: Boolean, game: Game?=null, system: String="") {
    val scene = LocalFocusedScene.current ?: return
    if (!focused || !LocalThemeSpec.current.artworkScenes) return
    val target = remember(game?.systemId,game?.media,game?.artwork,system) {
        game?.let(::gameScene) ?: SceneTarget(system)
    }
    DisposableEffect(scene,target) {
        val token=Any()
        scene.select(token,target)
        onDispose { scene.release(token) }
    }
}

private data class SceneFrame(val tint: Color,val image: ImageBitmap?=null,val fromCover: Boolean=false)

private val headerFrames = android.util.LruCache<SceneTarget, SceneFrame>(3)
private val artworkColours = android.util.LruCache<SceneTarget, Color>(64)
private fun imageModel(path: String): Any = if (path.startsWith("/")) File(path) else path.toUri()

/** Prefer a colourful midtone. Cheap box sampling also works for black-bordered covers. */
internal fun sceneTint(bitmap: Bitmap, fallback: Color): Color {
    var red=0.0; var green=0.0; var blue=0.0; var weight=0.0
    for(y in 0 until 7) for(x in 0 until 9) {
        val pixel=bitmap[(bitmap.width*(x+.5f)/9).toInt(),(bitmap.height*(y+.5f)/7).toInt()]
        val r=AndroidColor.red(pixel); val g=AndroidColor.green(pixel); val b=AndroidColor.blue(pixel)
        val hi=maxOf(r,g,b); val lo=minOf(r,g,b)
        if(hi<48 || hi-lo<24 || AndroidColor.alpha(pixel)<180) continue
        val w=(hi-lo).toDouble()*(hi-lo)
        red+=r*w;green+=g*w;blue+=b*w;weight+=w
    }
    return if(weight>0) Color((red/weight).toInt(),(green/weight).toInt(),(blue/weight).toInt()) else fallback
}

private suspend fun loadArtwork(context: android.content.Context, target: SceneTarget, header: Boolean): SceneFrame {
    val systemColour = Color(systemIdentity(target.system).backing)
    if (target.fanart == null && target.cover == null) return SceneFrame(systemColour)
    if (header) headerFrames.get(target)?.let { return it }
    artworkColours.get(target)?.let { if (!header) return SceneFrame(it) }
    return withContext(Dispatchers.IO) {
        suspend fun bitmap(path: String, width: Int, height: Int): Bitmap? {
            val request = ImageRequest.Builder(context).data(imageModel(path)).size(width, height).allowHardware(false).build()
            return (context.imageLoader.execute(request).drawable as? BitmapDrawable)?.bitmap
        }
        val fanart = if (header) target.fanart?.let { bitmap(it, 864, 486) } else null
        val plate=fanart ?: if(header)target.cover?.let {bitmap(it,480,420)} else null
        val swatch = plate ?: (target.fanart ?: target.cover)?.let { bitmap(it, 48, 48) }
        val colour = swatch?.let { sceneTint(it, systemColour) } ?: systemColour
        if (swatch != null) artworkColours.put(target, colour)
        if (plate == null) SceneFrame(colour) else {
            plate.prepareToDraw()
            SceneFrame(colour,plate.asImageBitmap(),fromCover=fanart==null).also {headerFrames.put(target,it)}
        }
    }
}

/** Only a settled selection can request artwork. The list paints a colour gradient, at any size. */
@Composable internal fun ArtworkScene(target: SceneTarget?, modifier: Modifier = Modifier, header: Boolean = false, scrolling: Boolean = false) {
    val spec = LocalThemeSpec.current
    if (!spec.artworkScenes || spec.highContrast) return
    val motion = LocalMotion.current
    val context = LocalContext.current.applicationContext
    var previous by remember { mutableStateOf<SceneFrame?>(null) }
    var current by remember { mutableStateOf<SceneFrame?>(null) }
    val mix = remember { Animatable(1f) }
    LaunchedEffect(target, scrolling, motion) {
        if (scrolling) return@LaunchedEffect
        if (!header) delay(140)
        val next = target?.let {
            if (motion.economical && !header) SceneFrame(Color(systemIdentity(it.system).backing))
            else loadArtwork(context, it, header)
        }
        if (next != current) {
            previous = if (motion.animated) current else null
            current = next
            mix.snapTo(if (motion.animated) 0f else 1f)
        }
        if (motion.animated && mix.value < 1f) mix.animateTo(1f, tween(210, easing = FastOutSlowInEasing))
        else mix.snapTo(1f)
        previous = null
    }
    if (previous == null && current == null) return

    val drift = remember { mutableFloatStateOf(0f) }
    val hasImage = current?.image != null || previous?.image != null
    if (hasImage && LocalNavigationActivity.current?.busy!=true) {
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        val windowFocused = androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused
        LaunchedEffect(motion, scrolling, lifecycle, windowFocused) {
            if (!motion.ambient || scrolling || !windowFocused) { drift.floatValue = 0f; return@LaunchedEffect }
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                var start = 0L
                while (true) {
                    withInfiniteAnimationFrameNanos { now ->
                        if (start == 0L) start = now
                        drift.floatValue = ((1.0 - cos((now - start) / 1.0e9 * .19)) * .5 * motion.amount).toFloat()
                    }
                    delay(82)
                }
            }
        }
    }
    val base = LocalTokens.current.background
    val outgoing = previous
    val incoming = current
    Spacer(modifier.clipToBounds().drawWithCache {
        val end = androidx.compose.ui.geometry.Offset(size.width, size.height * .24f)
        val start = androidx.compose.ui.geometry.Offset(0f, size.height * .78f)
        fun wash(frame: SceneFrame?) = frame?.let { Brush.linearGradient(listOf(Color.Transparent, it.tint.copy(alpha = if (header) .18f else .14f)), start, end) }
        val oldWash = wash(outgoing)
        val newWash = wash(incoming)
        val scrim = if(hasImage)Brush.horizontalGradient(0f to base.copy(alpha=.97f),.23f to base,
            .48f to base.copy(alpha=.78f),.77f to base.copy(alpha=.32f),1f to base.copy(alpha=.40f)) else null
        val bounds = IntSize(size.width.toInt(), size.height.toInt())
        fun destination(frame: SceneFrame?)=IntSize(if(frame?.fromCover==true)(bounds.width*.79f).toInt() else bounds.width,bounds.height)
        fun crop(image: ImageBitmap?,dest: IntSize): IntSize? {
            if (image == null || bounds.width == 0 || bounds.height == 0) return null
            val fit = maxOf(dest.width.toFloat() / image.width, dest.height.toFloat() / image.height)
            return IntSize((dest.width / fit).toInt().coerceIn(1, image.width), (dest.height / fit).toInt().coerceIn(1, image.height))
        }
        val oldDest=destination(outgoing);val newDest=destination(incoming)
        val oldCrop=crop(outgoing?.image,oldDest);val newCrop=crop(incoming?.image,newDest)
        onDrawBehind {
            fun drawFrame(frame: SceneFrame?, colour: Brush?, crop: IntSize?,dest: IntSize, weight: Float) {
                if (colour == null || weight <= 0f) return
                val image = frame?.image
                if (image != null && crop != null && scrim != null) {
                    val spareWidth = image.width - crop.width
                    val origin = IntOffset((spareWidth * (.65f + .08f * drift.floatValue)).toInt(),
                        ((image.height-crop.height)*(.46f+.035f*drift.floatValue)).toInt())
                    drawImage(image,srcOffset=origin,srcSize=crop,dstOffset=IntOffset(bounds.width-dest.width,0),dstSize=dest,alpha=weight)
                    drawRect(scrim, alpha = weight)
                }
                drawRect(colour, alpha = weight)
            }
            drawFrame(outgoing,oldWash,oldCrop,oldDest,1f-mix.value)
            drawFrame(incoming,newWash,newCrop,newDest,mix.value)
        }
    })
}

@Composable internal fun BrowseArtwork(focus: FocusedScene, default: SceneTarget?, scrolling: Boolean) {
    ArtworkScene(focus.target ?: default,Modifier.fillMaxSize(),scrolling=scrolling)
}
