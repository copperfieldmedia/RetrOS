package org.retros.console.emulation.runtime

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.currentStateAsState
import kotlinx.coroutines.delay
import org.retros.console.frontend.AchievementBadge
import org.retros.console.theme.LocalMotion
import org.retros.console.theme.LocalTokens

@Composable internal fun AchievementCapsule(notices: AchievementNotices, modifier: Modifier = Modifier) {
    val head by notices.head.collectAsStateWithLifecycle()
    val event = head ?: return
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val animated = LocalMotion.current.animated
    val opacity = remember(event) { Animatable(if (animated) 0f else 1f) }
    val readTime = when (event) {
        is AchievementNotice.Connected -> 4000L
        is AchievementNotice.Unlock -> (4500L + event.description.length * 35L).coerceAtMost(14000L)
    }
    val duration = LocalAccessibilityManager.current?.calculateRecommendedTimeoutMillis(readTime,containsIcons=true,containsText=true) ?: readTime
    LaunchedEffect(event,lifecycle,duration,animated) {
        if (lifecycle!=Lifecycle.State.RESUMED) return@LaunchedEffect
        if (animated) opacity.animateTo(1f,tween(140)) else opacity.snapTo(1f)
        delay(duration)
        if (animated) opacity.animateTo(0f,tween(150))
        notices.dismiss(event)
    }
    val t = LocalTokens.current
    val shape = RoundedCornerShape(18.dp)
    Row(modifier.widthIn(max=350.dp).graphicsLayer { alpha=opacity.value }
        .background(t.panel.copy(alpha=.97f),shape).border(1.dp,t.accent.copy(alpha=.7f),shape)
        .semantics(mergeDescendants=true) { liveRegion=LiveRegionMode.Polite }
        .padding(horizontal=12.dp,vertical=8.dp),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        if (event is AchievementNotice.Unlock) AchievementBadge(event.badge,true,42,event.imageUrl)
        else Icon(Icons.Outlined.CloudDone,null,Modifier.size(32.dp),t.accentText)
        Column {
            val label = if (event is AchievementNotice.Unlock) "Achievement unlocked · ${event.points} pts" else "RetroAchievements connected"
            Text(label,color=t.accentText,fontSize=11.sp,lineHeight=14.sp,fontWeight=FontWeight.SemiBold)
            Text(event.title,color=t.text,fontSize=15.sp,lineHeight=18.sp,fontWeight=FontWeight.Bold)
            val detail = when (event) {
                is AchievementNotice.Connected -> "${event.earned}/${event.total} earned · Softcore"
                is AchievementNotice.Unlock -> event.description
            }
            if (detail.isNotBlank()) Text(detail,color=t.secondaryText,fontSize=12.sp,lineHeight=16.sp)
        }
    }
}
