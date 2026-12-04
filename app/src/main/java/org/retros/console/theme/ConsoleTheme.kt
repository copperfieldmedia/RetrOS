package org.retros.console.theme

import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlin.math.*

data class ConsoleTokens(val accent: Color,val secondary: Color,val background: Color,val panel: Color,val elevated: Color,val border: Color,val text: Color,val muted: Color,val radius: Dp,val error: Color=Color(0xFFFF9DAF),val readableSurface: Color=elevated,val focus: Color=readableColour(secondary,readableSurface)) {
    val accentText=readableColour(accent,readableSurface)
    val secondaryText=readableColour(secondary,readableSurface)
    val onAccent=contrastingInk(accent,background)
    val primaryEnd: Color = run {
        var weight=.5f
        var candidate=lerp(accent,secondary,weight)
        while(contrastRatio(candidate,onAccent)<4.5f && weight>.01f) {
            weight*=.5f
            candidate=lerp(accent,secondary,weight)
        }
        if(contrastRatio(candidate,onAccent)>=4.5f)candidate else accent
    }
}
fun contrastRatio(a: Color,b: Color): Float=(max(a.luminance(),b.luminance())+.05f)/(min(a.luminance(),b.luminance())+.05f)
fun contrastingInk(surface: Color,dark: Color=Color(0xFF07101A)): Color {
    val selected=if(contrastRatio(surface,dark)>=contrastRatio(surface,Color.White)) dark else Color.White
    return if(contrastRatio(surface,selected)>=4.5f) selected else Color.Black
}
fun readableColour(colour: Color,surface: Color): Color {
    var result=colour
    repeat(32) {
        if((result.luminance()+.05f)/(surface.luminance()+.05f)>=4.5f) return result
        val lighter=lerp(result,Color.White,.1f)
        // Packed sRGB rounding can stop changing before reaching pure white.
        if(lighter==result) return contrastingInk(surface)
        result=lighter
    }
    return contrastingInk(surface)
}
val LocalTokens=staticCompositionLocalOf { ConsoleTokens(Color.Cyan,Color.Magenta,Color.Black,Color.DarkGray,Color.DarkGray,Color.Gray,Color.White,Color.LightGray,18.dp) }
val LocalThemeSpec=staticCompositionLocalOf { ThemeSpec() }
val LocalInterfaceScale=staticCompositionLocalOf {1f}
fun hexColor(hex: String)=Color(android.graphics.Color.parseColor(hex))
@Composable fun ConsoleTheme(spec: ThemeSpec,uiScale: Float=1f,content: @Composable ()->Unit) {
    val tokens=remember(spec) {themeTokens(spec)}
    val density=LocalDensity.current
    val configuration=LocalConfiguration.current
    val scale=org.retros.console.display.effectiveInterfaceScale(uiScale,configuration.screenWidthDp,configuration.screenHeightDp)
    val context=LocalContext.current
    val motion=rememberConsoleMotion(spec)
    val navigation=remember {NavigationActivity()}
    LaunchedEffect(navigation) {navigation.observe()}
    val sounds=remember(context,spec.navigationSounds){if(spec.navigationSounds)ConsoleSounds(context.applicationContext) else null}
    CompositionLocalProvider(LocalMotion provides motion,LocalNavigationActivity provides navigation,LocalSounds provides sounds,LocalTokens provides tokens,LocalThemeSpec provides spec,LocalInterfaceScale provides scale,LocalContentColor provides tokens.text,LocalDensity provides Density(density.density*scale,density.fontScale*spec.textScale)) {
        MaterialTheme(colorScheme=darkColorScheme(primary=tokens.accentText,onPrimary=contrastingInk(tokens.accentText,tokens.background),secondary=tokens.secondaryText,onSecondary=contrastingInk(tokens.secondaryText,tokens.background),primaryContainer=tokens.elevated,onPrimaryContainer=tokens.text,secondaryContainer=tokens.elevated,onSecondaryContainer=tokens.text,surface=tokens.panel,surfaceVariant=tokens.elevated,surfaceContainer=tokens.panel,surfaceContainerHigh=tokens.elevated,surfaceContainerHighest=tokens.elevated,background=tokens.background,onBackground=tokens.text,onSurface=tokens.text,onSurfaceVariant=tokens.muted,outline=tokens.border,error=tokens.error),content={ConsoleInitialFocus(content)})
    }
}
@Composable fun AmbientBackground(modifier: Modifier=Modifier,studioContext: StudioContext=StudioContext(),pauseMotion:Boolean=false) {
    val t=LocalTokens.current; val spec=LocalThemeSpec.current
    val context=LocalContext.current
    val lifecycle=LocalLifecycleOwner.current.lifecycle
    val lowMemory=remember(context){context.getSystemService(android.app.ActivityManager::class.java).isLowRamDevice}
    val studioIcons=remember(spec.background,spec.studio,studioContext,lowMemory){if(spec.background=="studio")StudioIcons.instances(spec.studio,studioContext,lowMemory) else emptyList()}
    val studioSprites by produceState<Map<String,ImageBitmap>>(emptyMap(),studioIcons,spec.studio.glow,spec.studio.quality,lowMemory) {
        if(studioIcons.isEmpty())value=emptyMap() else {
            kotlinx.coroutines.delay(100)
            value=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default){StudioIcons.sprites(studioIcons,spec.studio.glow,if(lowMemory)"battery" else spec.studio.quality)}
        }
    }
    val frameInterval=if(spec.background=="studio")1_000_000_000L/spec.studio.fps(lowMemory) else 33_000_000L
    val motion=LocalMotion.current
    val moving=!pauseMotion && LocalNavigationActivity.current?.busy!=true && androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused && motion.ambient && (if(spec.background=="studio")spec.studio.enabled && spec.studio.speed>0 && spec.studio.pattern!="static" else spec.speed>0 && spec.background!="static")
    var seconds by remember { mutableFloatStateOf(0f) }
    val latestSpeed by rememberUpdatedState((if(spec.background=="studio")1f else spec.speed)*motion.amount)
    val glowLevel=(spec.symbolGlow*32).roundToInt()/32f
    val artwork by produceState<Pair<List<GamingSymbol>,Map<String,ImageBitmap>>>(emptyList<GamingSymbol>() to emptyMap(),spec.background,glowLevel) {
        if(spec.background=="gaming") {
            kotlinx.coroutines.delay(80) // Coalesce slider movement before preparing the next texture set.
            value=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {GamingSymbols.all to GamingSymbols.sprites(glowLevel)}
        } else value=emptyList<GamingSymbol>() to emptyMap()
    }
    val gamingIcons=remember(spec,artwork.first){GamingIcons(spec,artwork.first)}
    LaunchedEffect(moving,lifecycle,frameInterval) { if(moving) lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
        val clock=BackgroundFrameClock(frameInterval)
        while(true) withInfiniteAnimationFrameNanos {now ->
            clock.step(now)?.let {seconds+=it*(.15f+.85f*latestSpeed)}
        }
    } }
    Box(modifier.fillMaxSize().graphicsLayer {
        if(!moving && spec.background!="static" && !lowMemory)compositingStrategy=CompositingStrategy.Offscreen
    }.background(t.background)) {
        if(spec.background!="studio" && spec.background!="static") {
            Spacer(Modifier.matchParentSize().graphicsLayer().drawWithCache {
                val intensity=spec.intensity*if(spec.background=="gaming") .3f else 1f
                val upper=Brush.radialGradient(listOf(t.secondary.copy(alpha=.21f*intensity),Color.Transparent),
                    Offset(size.width*.77f,size.height*.12f),(size.width*.65f).coerceAtLeast(1f))
                val lower=Brush.radialGradient(listOf(t.accent.copy(alpha=.23f*intensity),Color.Transparent),
                    Offset(size.width*.19f,size.height*.74f),(size.width*.67f).coerceAtLeast(1f))
                onDrawBehind {drawRect(upper);drawRect(lower)}
            })
        }
        Canvas(Modifier.matchParentSize().graphicsLayer {
            // Bound overlap brightness once on the retained symbol layer.
            if(spec.background=="gaming")alpha=.30f*spec.symbolOpacity*spec.intensity
        }) {
            if(spec.background=="studio"){drawStudio(spec.studio,spec,seconds,studioIcons,studioSprites);return@Canvas}
            if(spec.background=="static") return@Canvas
            val phase=seconds*.12f
            val intensity=spec.intensity
            when(spec.background) {
                "gaming" -> drawGamingSymbols(spec,seconds,gamingIcons,artwork.second)
                "stars", "nebula" -> for(i in 0..65) { val px=((i*173.31f+phase*9)%size.width); val py=((i*i*37.73f)%size.height); drawCircle(t.text.copy(alpha=(.12f+(i%4)*.06f)*intensity),if(i%5==0) 1.7f else .8f,Offset(px,py)) }
                "prism" -> for(i in 0..5) drawLine(if(i%2==0) t.accent.copy(alpha=.09f*intensity) else t.secondary.copy(alpha=.12f*intensity),Offset(size.width*(i*.25f)+sin(phase)*40,-100f),Offset(size.width*(i*.25f)-size.height,size.height+100),35f)
                else -> for(i in 0..4) { val path=Path().apply { moveTo(size.width*.3f,-100f); cubicTo(size.width*(.3f+i*.12f),size.height*.2f,size.width*(.8f+sin(phase+i)*.1f),size.height*.5f,size.width*(1.1f+i*.05f),size.height) }; drawPath(path,t.accent.copy(alpha=.028f*intensity),style=Stroke(50f+i*20)) }
            }
        }
    }
}
@Composable fun Panel(modifier: Modifier=Modifier,content: @Composable ColumnScope.()->Unit) {
    val t=LocalTokens.current
    val shape=RoundedCornerShape(t.radius)
    Column(modifier.clip(shape).glassSurface(shape,t.panel).border(1.dp,t.border.copy(alpha=.66f),shape).padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp),content=content)
}
/** Paint the fill, border and ripple in one shape, inside the reserved touch target. */
@Composable internal fun ConsoleActionSurface(onClick: ()->Unit, modifier: Modifier, shape: Shape,
    primary: Boolean, enabled: Boolean, selected: Boolean=false, minHeight: Dp=48.dp,
    padding: PaddingValues, gap: Dp=0.dp, content: @Composable RowScope.(Boolean)->Unit) {
    val t=LocalTokens.current
    val interaction=remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val ink=when { !enabled->t.muted;primary->t.onAccent;selected->t.secondaryText;else->t.text }
    val edge=when { !enabled->t.border.copy(alpha=.40f);primary->t.onAccent.copy(alpha=.22f);selected->t.focus.copy(alpha=.65f);else->t.border.copy(alpha=.78f) }
    val fill=when { !enabled->t.background;selected||focused->t.elevated;else->t.panel }
    CompositionLocalProvider(LocalContentColor provides ink) {
        Row(modifier.minimumInteractiveComponentSize().heightIn(min=minHeight).pressResponse(interaction)
            .consoleFocusOutline(focused && enabled,shape).clip(shape)
            .then(if(primary && enabled)Modifier.primaryFinish(shape,true) else Modifier.glassSurface(shape,fill))
            .border(1.dp,edge,shape)
            .clickable(interaction,LocalIndication.current,enabled,role=Role.Button,onClick=soundedAction(onClick))
            .padding(padding),horizontalArrangement=Arrangement.spacedBy(gap,Alignment.CenterHorizontally),
            verticalAlignment=Alignment.CenterVertically) {content(focused)}
    }
}
@Composable fun ConsoleButton(label: String,onClick: ()->Unit,modifier: Modifier=Modifier,primary: Boolean=false,enabled: Boolean=true,swatch: Color?=null,compact: Boolean=false) {
    val t=LocalTokens.current
    ConsoleActionSurface(onClick,modifier,RoundedCornerShape(t.radius.coerceAtMost(14.dp)),primary,enabled,
        minHeight=if(compact)40.dp else 48.dp,padding=PaddingValues(horizontal=if(compact)10.dp else 14.dp,vertical=if(compact)4.dp else 7.dp)) {
        if(swatch!=null) {Box(Modifier.size(20.dp).background(swatch,RoundedCornerShape(5.dp)).border(1.dp,t.muted,RoundedCornerShape(5.dp)));Spacer(Modifier.width(9.dp))}
        Text(label,fontWeight=FontWeight.SemiBold,fontSize=14.sp)
    }
}
@Composable internal fun ConsoleTextAction(onClick: ()->Unit,modifier: Modifier=Modifier,
    contentPadding: PaddingValues=ButtonDefaults.TextButtonContentPadding,content: @Composable RowScope.()->Unit) {
    val source=remember {MutableInteractionSource()}
    val focused by source.collectIsFocusedAsState()
    val shape=RoundedCornerShape(12.dp)
    TextButton(soundedAction(onClick),modifier.pressResponse(source).consoleFocusOutline(focused,shape),shape=shape,
        interactionSource=source,contentPadding=contentPadding,content=content)
}
@Composable fun SectionTitle(title: String,subtitle: String?=null) {
    val t=LocalTokens.current
    Column(verticalArrangement=Arrangement.spacedBy(6.dp)) { Text(title,color=t.text,fontSize=28.sp,fontWeight=FontWeight.SemiBold,letterSpacing=(-.7).sp); if(subtitle!=null) Text(subtitle,color=t.muted,fontSize=14.sp,lineHeight=21.sp) }
}
@Composable fun Eyebrow(text: String) { Text(text.uppercase(),color=LocalTokens.current.secondaryText,fontSize=11.sp,letterSpacing=2.sp,fontWeight=FontWeight.Bold) }
