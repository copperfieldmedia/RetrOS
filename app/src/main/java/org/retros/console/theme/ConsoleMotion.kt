package org.retros.console.theme

import android.app.ActivityManager
import android.content.Context
import android.database.ContentObserver
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import androidx.compose.animation.core.*
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.collectLatest
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.zIndex
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow

@Immutable
internal data class ConsoleMotion(val amount: Float = 0f, val economical: Boolean = false) {
    val animated get() = amount > 0f
    val ambient get() = animated && !economical
}

internal fun motionPolicy(spec: ThemeSpec, systemScale: Float, inexpensive: Boolean) = ConsoleMotion(
    if (spec.reducedMotion || spec.lowPower || systemScale <= 0f) 0f
    else spec.motionIntensity.coerceIn(0f, if (inexpensive) .5f else 1f), inexpensive || spec.lowPower
)
internal val LocalMotion = staticCompositionLocalOf { ConsoleMotion() }

/** Decorative motion yields while the user moves focus. Focus feedback always runs immediately. */
internal class NavigationActivity {
    private val input=MutableSharedFlow<Unit>(extraBufferCapacity=1,onBufferOverflow=BufferOverflow.DROP_OLDEST)
    var busy by mutableStateOf(false)
        private set
    fun moved() { input.tryEmit(Unit) }
    suspend fun observe() = input.collectLatest {
        busy=true
        delay(580)
        busy=false
    }
}
internal val LocalNavigationActivity=staticCompositionLocalOf<NavigationActivity?> {null}

@Composable internal fun rememberConsoleMotion(spec: ThemeSpec): ConsoleMotion {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    fun scale() = Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
    fun economical() = context.getSystemService(ActivityManager::class.java).isLowRamDevice ||
        context.getSystemService(PowerManager::class.java).isPowerSaveMode
    var systemScale by remember(context) { mutableFloatStateOf(scale()) }
    var constrained by remember(context) { mutableStateOf(economical()) }
    DisposableEffect(context, lifecycle) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { systemScale = scale() }
        }
        val power = object : android.content.BroadcastReceiver() {
            override fun onReceive(c: Context, intent: android.content.Intent) { constrained = economical() }
        }
        val resume = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) { systemScale = scale(); constrained = economical() }
        }
        context.contentResolver.registerContentObserver(Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE), false, observer)
        androidx.core.content.ContextCompat.registerReceiver(context, power, android.content.IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED), androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)
        lifecycle.addObserver(resume)
        onDispose { context.contentResolver.unregisterContentObserver(observer); context.unregisterReceiver(power); lifecycle.removeObserver(resume) }
    }
    return motionPolicy(spec, systemScale, constrained)
}

internal class ConsoleSounds(private val context: Context) {
    private var lastTick = -1000L
    fun play(confirm: Boolean) {
        val now = SystemClock.uptimeMillis()
        if (!confirm && now - lastTick < 80L) return
        if (Settings.System.getInt(context.contentResolver, Settings.System.SOUND_EFFECTS_ENABLED, 1) == 0) return
        lastTick = now
        context.getSystemService(AudioManager::class.java).playSoundEffect(
            if (confirm) AudioManager.FX_KEY_CLICK else AudioManager.FX_FOCUS_NAVIGATION_DOWN,
            if (confirm) .28f else .15f)
    }
}
internal val LocalSounds = staticCompositionLocalOf<ConsoleSounds?> { null }

@Composable internal fun soundedAction(action: () -> Unit): () -> Unit {
    val sounds = LocalSounds.current ?: return action
    return { sounds.play(true); action() }
}

/** The keyline appears on the first input frame. The softer light can follow without gating input. */
@Composable fun Modifier.consoleFocusOutline(focused: Boolean, shape: Shape): Modifier {
    val policy = LocalMotion.current
    val t = LocalTokens.current
    val sound = LocalSounds.current
    val navigation=LocalNavigationActivity.current
    val highContrast=LocalThemeSpec.current.highContrast
    var trailing by remember { mutableStateOf(false) }
    if (focused) {
        LaunchedEffect(Unit) { navigation?.moved();sound?.play(false); trailing = true }
    }
    if (!focused && !trailing) return this
    val light = remember { Animatable(if(focused) .82f else 0f) }
    LaunchedEffect(focused,policy.animated) {
        val end=if(focused)1f else 0f
        if(policy.animated)light.animateTo(end,tween(if(focused)135 else 80)) else light.snapTo(end)
        if(!focused)trailing=false
    }
    return drawWithCache {
        val outline = shape.createOutline(size, layoutDirection, this)
        val halo = Stroke(8.dp.toPx())
        val shoulder = Stroke(4.8.dp.toPx())
        val separation = Stroke((if(highContrast)4.6.dp else 3.1.dp).toPx())
        val edge = Stroke((if(highContrast)2.8.dp else 1.85.dp).toPx())
        val illuminated = Brush.linearGradient(listOf(lerp(t.focus,Color.White,.83f),
            lerp(t.focus,Color.White,.48f),lerp(t.focus,t.secondary,.16f)))
        onDrawWithContent {
            drawContent()
            val level = if (!policy.animated) { if(focused)1f else 0f } else if (focused) light.value.coerceAtLeast(.82f) else light.value
            if (level > 0f) {
                if(!highContrast)drawOutline(outline,t.focus.copy(alpha=.085f*level),style=halo)
                if(focused) {
                    // Only the current target owns the bright edge, even when focus changes every frame.
                    drawOutline(outline,t.focus.copy(alpha=.24f*level),style=shoulder)
                    drawOutline(outline,Color.Black.copy(alpha=.53f*level),style=separation)
                    drawOutline(outline, illuminated, alpha = level, style = edge)
                }
            }
        }
    }
}

@Composable internal fun Modifier.pressResponse(source: MutableInteractionSource): Modifier {
    val motion = LocalMotion.current
    if (!motion.animated) return this
    var response by remember(source) { mutableStateOf<Animatable<Float,AnimationVector1D>?>(null) }
    LaunchedEffect(source,motion.amount) {
        val compressed=1f-.035f*motion.amount
        source.interactions.filter {it is PressInteraction.Press || it is PressInteraction.Release || it is PressInteraction.Cancel}.collectLatest {event->
            if(event is PressInteraction.Press) {
                val scale=response ?: Animatable(1f).also {response=it}
                scale.snapTo(compressed)
            } else {
                val scale=response ?: if(event is PressInteraction.Release)Animatable(compressed).also {response=it} else return@collectLatest
                scale.animateTo(1f,spring(.77f,650f))
                response=null
            }
        }
    }
    val scale=response ?: return this
    return graphicsLayer { scaleX=scale.value;scaleY=scale.value }
}

@Composable internal fun Modifier.coverResponse(focused: Boolean,shape: Shape=androidx.compose.foundation.shape.RoundedCornerShape(LocalTokens.current.radius)): Modifier {
    val motion = LocalMotion.current
    if (!motion.animated) return this
    var settling by remember { mutableStateOf(false) }
    if (focused) SideEffect { settling = true }
    if (!focused && !settling) return this
    val lift = remember { Animatable(0f) }
    LaunchedEffect(focused,motion.amount) {
        lift.animateTo(if(focused)motion.amount else 0f,spring(.76f,430f))
        if(!focused)settling=false
    }
    return zIndex(if(focused)1f else 0f).graphicsLayer {
        val amount=lift.value
        scaleX=1f+.032f*amount;scaleY=scaleX;translationY=-2.4.dp.toPx()*amount
        this.shape=shape
        if(!motion.economical)shadowElevation=5.dp.toPx()*amount.coerceAtLeast(0f)
    }
}

@Composable internal fun Modifier.iconResponse(focused: Boolean,large: Boolean=false): Modifier {
    val motion = LocalMotion.current
    if (!motion.animated) return this
    var settling by remember { mutableStateOf(false) }
    if (focused) SideEffect { settling = true }
    if (!focused && !settling) return this
    val pose=remember { Animatable(Offset.Zero,Offset.VectorConverter) }
    val windowFocused=androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused
    val amount=motion.amount
    LaunchedEffect(focused,amount,windowFocused) {
        if(!focused) {
            pose.animateTo(Offset.Zero,spring(.91f,480f));settling=false
        } else if(!windowFocused) {
            pose.snapTo(Offset(.52f*amount,0f))
        } else {
            pose.animateTo(Offset(.52f*amount,0f),spring(.58f,250f),initialVelocity=Offset(23f*amount,-16f*amount))
            if(motion.ambient) {
                var origin=0L
                while(true) {
                    val now=withInfiniteAnimationFrameNanos {it}
                    if(origin==0L)origin=now
                    val phase=(now-origin)*1e-9*(2.0*Math.PI/3.6)
                    val wave=kotlin.math.sin(phase).toFloat()
                    pose.snapTo(Offset((.52f+.27f*wave)*amount,.5f*wave*amount))
                    // A fraction of a pixel of idle motion needs far fewer frames than the initial spring.
                    delay(75)
                }
            }
        }
    }
    return graphicsLayer {
        val position=pose.value
        scaleX=1f+(if(large).046f else .115f)*position.x;scaleY=scaleX
        translationY=-2.6.dp.toPx()*position.x
        rotationZ=(if(large)1.35f else 3.1f)*position.y
    }
}

@Composable internal fun Modifier.capsuleSize(): Modifier = if (LocalMotion.current.animated)
    animateContentSize(spring<IntSize>(.94f, 510f)) else this

/** Swap the actual page immediately. Only its render layer is animated. */
@Composable internal fun Modifier.arrival(key: Any?, stagger: Int = 0): Modifier {
    val motion = LocalMotion.current
    if (!motion.animated) return this
    var finished by remember(key,motion.amount) { mutableStateOf(false) }
    if(finished) return this
    val phase = remember(key, motion.amount) { Animatable(0f) }
    LaunchedEffect(phase) { phase.animateTo(1f, tween(185, delayMillis = stagger, easing = LinearOutSlowInEasing)); finished=true }
    return graphicsLayer {
        val remaining = (1f - phase.value) * motion.amount
        alpha = 1f - .38f * remaining
        translationY = 7.dp.toPx() * remaining
    }
}

/** Dispose the interactive menu immediately on Resume. Its last rendered frame can fade over live play. */
@Composable internal fun MenuPresence(visible: Boolean, content: @Composable () -> Unit) {
    val motion=LocalMotion.current
    if(!motion.animated || motion.economical) {
        if(visible)content()
        return
    }
    var leaving by remember {mutableStateOf(false)}
    if(!visible && !leaving)return
    val lastFrame=rememberGraphicsLayer()
    if(visible) {
        SideEffect {leaving=true}
        Box(Modifier.fillMaxSize().drawWithContent {
            lastFrame.record {this@drawWithContent.drawContent()}
            drawLayer(lastFrame)
        }) {content()}
    } else {
        val opacity=remember {Animatable(1f)}
        LaunchedEffect(Unit) {opacity.animateTo(0f,tween(105));leaving=false}
        Canvas(Modifier.fillMaxSize().graphicsLayer {alpha=opacity.value}) {drawLayer(lastFrame)}
    }
}

/** A cached glass edge and reflected light, without a per-card live backdrop filter. */
@Composable internal fun Modifier.glassSurface(shape: Shape,base: Color): Modifier {
    val t=LocalTokens.current
    val highContrast=LocalThemeSpec.current.highContrast
    return drawWithCache {
        val outline=shape.createOutline(size,layoutDirection,this)
        fun tone(tint: Color,amount: Float)=lerp(base.copy(alpha=1f),tint,amount).copy(alpha=base.alpha)
        val fill=Brush.linearGradient(0f to tone(Color.White,if(highContrast).012f else .041f),
            .46f to base,1f to tone(t.secondary,if(highContrast)0f else .021f))
        onDrawBehind {drawOutline(outline,fill)}
    }
}

@Composable internal fun Modifier.glassLight(shape: Shape, edge: Boolean=true): Modifier {
    val t = LocalTokens.current
    val contrast = LocalThemeSpec.current.highContrast
    return drawWithCache {
        val outline = shape.createOutline(size, layoutDirection, this)
        val light = Brush.linearGradient(listOf(Color.White.copy(alpha = if (contrast) .018f else .050f),
            Color.Transparent, t.secondary.copy(alpha = .023f)))
        val rim = Brush.verticalGradient(0f to Color.White.copy(alpha=.24f),.42f to Color.White.copy(alpha=.035f),1f to t.accent.copy(alpha=.09f))
        val stroke = Stroke(1.2.dp.toPx())
        onDrawWithContent { drawContent(); drawOutline(outline, light); if(edge)drawOutline(outline, rim, style = stroke) }
    }
}

@Composable internal fun Modifier.primaryFinish(shape: Shape,enabled: Boolean): Modifier {
    if(!enabled)return this
    val t=LocalTokens.current
    return drawWithCache {
        fun readable(candidate: Color)=if(contrastRatio(candidate,t.onAccent)>=4.5f)candidate else t.accent
        val fill=Brush.linearGradient(listOf(readable(lerp(t.accent,Color.White,.27f)),t.accent,readable(lerp(t.accent,t.secondary,.25f))))
        val outline=shape.createOutline(size,layoutDirection,this)
        onDrawBehind {drawOutline(outline,fill)}
    }
}
