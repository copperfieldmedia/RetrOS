package org.retros.console.frontend

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.retros.console.theme.*

private val LocalCardFocus=compositionLocalOf {false}

@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun ActionStrip(maxItems:Int=Int.MAX_VALUE,content: @Composable FlowRowScope.() -> Unit) {
    FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp), verticalArrangement=Arrangement.spacedBy(5.dp), maxItemsInEachRow=maxItems, content=content)
}

@Composable internal fun IconAction(
    label: String, icon: ImageVector, action: () -> Unit, modifier: Modifier=Modifier,
    primary: Boolean=false, enabled: Boolean=true, selected: Boolean=false
) {
    val t=LocalTokens.current
    val source=remember { MutableInteractionSource() }
    val focus by source.collectIsFocusedAsState()
    val shape=RoundedCornerShape(11.dp)
    val fill=when { !enabled->t.background; selected||focus->t.elevated; else->t.panel }
    Surface(onClick=soundedAction(action), enabled=enabled, interactionSource=source,
        modifier=modifier.pressResponse(source).heightIn(min=44.dp).consoleFocusOutline(focus && enabled,shape)
            .then(if(primary && enabled)Modifier.primaryFinish(shape,true) else Modifier.glassSurface(shape,fill)),
        shape=shape, color=Color.Transparent,
        contentColor=when { !enabled->t.muted; primary->t.onAccent; selected->t.accentText; else->t.text },
        border=BorderStroke(1.dp,if(primary)t.onAccent.copy(alpha=.14f) else if(selected)t.accent.copy(alpha=.55f) else t.border.copy(alpha=.78f))) {
        Row(Modifier.padding(horizontal=12.dp,vertical=7.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(7.dp)) {
            Icon(icon,null,Modifier.size(18.dp).iconResponse(focus))
            Text(label,fontSize=13.sp,lineHeight=16.sp,fontWeight=FontWeight.SemiBold)
        }
    }
}

@Composable internal fun ClickCard(
    action: () -> Unit, modifier: Modifier=Modifier, selected: Boolean=false, label: String?=null,
    game: org.retros.console.model.Game?=null, content: @Composable () -> Unit
) {
    val t=LocalTokens.current
    val source=remember { MutableInteractionSource() }
    val focus by source.collectIsFocusedAsState()
    val shape=RoundedCornerShape(t.radius.coerceAtMost(15.dp))
    val semantics=if(label==null)Modifier else Modifier.semantics { contentDescription=label }
    if(game!=null)FocusScene(focus,game=game)
    Surface(onClick=soundedAction(action),interactionSource=source,modifier=modifier.then(semantics).pressResponse(source)
        .then(if(game!=null)Modifier.coverResponse(focus,shape) else Modifier).consoleFocusOutline(focus,shape)
        .glassSurface(shape,if(selected||focus)t.elevated else t.panel),
        shape=shape,color=Color.Transparent,contentColor=t.text,
        border=BorderStroke(1.dp,if(selected)t.accent.copy(alpha=.65f) else t.border.copy(alpha=.66f))) {
        CompositionLocalProvider(LocalCardFocus provides focus,content=content)
    }
}

@Composable internal fun SettingTile(title: String, detail: String, icon: ImageVector, action: () -> Unit) {
    val t=LocalTokens.current
    ClickCard(action,label="Open $title") {
        Row(Modifier.fillMaxWidth().heightIn(min=78.dp).padding(12.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            Surface(shape=RoundedCornerShape(10.dp),color=t.accent.copy(alpha=.12f)) {
                Icon(icon,null,Modifier.padding(8.dp).size(20.dp).iconResponse(LocalCardFocus.current),t.accentText)
            }
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(2.dp)) {
                Text(title,fontWeight=FontWeight.SemiBold,fontSize=15.sp,lineHeight=18.sp)
                Text(detail,color=t.muted,fontSize=12.sp,lineHeight=15.sp)
            }
        }
    }
}
