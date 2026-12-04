package org.retros.console.theme

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize

private class NavigationLight {
    var bounds by mutableStateOf<Rect?>(null)
        private set
    private var owner: Any?=null
    fun place(key: Any,rect: Rect) {owner=key;bounds=rect}
    fun release(key: Any) {if(owner===key){owner=null;bounds=null}}
}
private val LocalLight=staticCompositionLocalOf<NavigationLight?> {null}

@Composable internal fun Modifier.navigationRailSurface(): Modifier {
    val t=LocalTokens.current
    return drawWithCache {
        val shade=Brush.horizontalGradient(listOf(t.background.copy(alpha=.82f),t.background.copy(alpha=.48f)))
        val seam=Brush.verticalGradient(listOf(Color.Transparent,t.muted.copy(alpha=.16f),Color.Transparent))
        onDrawBehind {
            drawRect(shade)
            drawLine(seam,Offset(size.width-.5f,0f),Offset(size.width-.5f,size.height),1.dp.toPx())
        }
    }
}

/** Put the track inside the scrollable area. Its coordinates travel with the tab row. */
@Composable internal fun NavigationLightTrack(modifier: Modifier=Modifier,content: @Composable ()->Unit) {
    val track=remember {NavigationLight()}
    val position=remember {Animatable(Rect.Zero,Rect.VectorConverter)}
    val bounds=track.bounds
    val motion=LocalMotion.current
    val tokens=LocalTokens.current
    LaunchedEffect(bounds,motion.animated) {
        if(bounds!=null) {
            if(!motion.animated || position.value==Rect.Zero)position.snapTo(bounds)
            else position.animateTo(bounds,spring(.94f,640f))
        }
    }
    Box(modifier.drawWithCache {
        val wash=Brush.horizontalGradient(listOf(tokens.focus.copy(alpha=.22f),tokens.secondary.copy(alpha=.075f)))
        val radius=CornerRadius(14.dp.toPx())
        onDrawBehind {
            if(bounds!=null) {
                val rect=if(motion.animated && position.value!=Rect.Zero)position.value else bounds
                translate(rect.left,rect.top){drawRoundRect(wash,size=rect.size,cornerRadius=radius)}
            }
        }
    }) {CompositionLocalProvider(LocalLight provides track,content=content)}
}

@Composable internal fun Modifier.navigationLight(focused: Boolean): Modifier {
    val track=LocalLight.current ?: return this
    if(!focused)return this
    val key=remember {Any()}
    DisposableEffect(track,key) {onDispose {track.release(key)}}
    return onGloballyPositioned {track.place(key,Rect(it.positionInParent(),it.size.toSize()))}
}
