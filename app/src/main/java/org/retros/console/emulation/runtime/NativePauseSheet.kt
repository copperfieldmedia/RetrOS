package org.retros.console.emulation.runtime

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import org.retros.console.theme.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import org.retros.console.frontend.IconAction
import org.retros.console.input.ControllerScrollTarget
import org.retros.console.input.tabSwipes
import org.retros.console.theme.LocalTokens

@Composable internal fun NativePauseSheet(
    title:String, subtitle:String, ready:Boolean, tabs:List<String>, selected:String,
    choose:(String)->Unit, swipe:(Int)->Unit, tabFocusRequest:Int, resume:(()->Unit)?, initialFocus:FocusRequester,touchEdge:Dp,
    content:@Composable ColumnScope.()->Unit
) {
    val t=LocalTokens.current
    BoxWithConstraints(Modifier.fillMaxSize().tabSwipes(tabs.isNotEmpty(),swipe).background(if(ready)t.background.copy(alpha=.66f) else t.background),contentAlignment=Alignment.TopCenter) {
        val tight=maxHeight<275.dp
        val gutter=if(tight)4.dp else 12.dp
        val top=maxOf(touchEdge,if(tight)gutter else (maxHeight*.08f).coerceIn(gutter,42.dp))
        val naturalSide=maxOf(gutter,(maxWidth-708.dp)/2)
        Surface(Modifier.absolutePadding(left=maxOf(touchEdge,naturalSide),right=naturalSide,top=top,bottom=gutter).arrival(Unit).widthIn(max=708.dp).fillMaxWidth().heightIn(max=(maxHeight-top-gutter).coerceAtLeast(96.dp)),
            shape=RoundedCornerShape(18.dp),color=t.background,contentColor=t.text,border=BorderStroke(1.dp,t.border),shadowElevation=8.dp) {
            Column(Modifier.glassLight(RoundedCornerShape(18.dp))) {
                Row(Modifier.fillMaxWidth().background(Brush.horizontalGradient(listOf(t.elevated,t.panel))).padding(horizontal=14.dp,vertical=if(tight)4.dp else 8.dp),
                    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                    Icon(if(ready)Icons.Outlined.PauseCircleOutline else Icons.Outlined.SportsEsports,null,Modifier.size(28.dp),t.accentText)
                    Column(Modifier.weight(1f)) {
                        Text(title,fontWeight=FontWeight.Bold,fontSize=19.sp,lineHeight=22.sp,maxLines=if(tight)1 else 2,overflow=TextOverflow.Ellipsis)
                        Text(subtitle,fontSize=11.sp,lineHeight=14.sp,color=t.muted,maxLines=1,overflow=TextOverflow.Ellipsis)
                    }
                    if(resume!=null)IconAction("Resume",Icons.Outlined.PlayArrow,resume,Modifier.focusRequester(initialFocus),primary=true)
                }
                if(tabs.isNotEmpty()){
                    val activeTab=remember { FocusRequester() }
                    val activeBounds=remember { BringIntoViewRequester() }
                    var handledFocus by remember { mutableIntStateOf(tabFocusRequest) }
                    LaunchedEffect(selected,tabFocusRequest) {
                        if(handledFocus!=tabFocusRequest) {
                            handledFocus=tabFocusRequest
                            activeTab.requestFocus()
                        }
                        activeBounds.bringIntoView()
                    }
                    NavigationLightTrack(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal=8.dp,vertical=2.dp)) {
                    Row(horizontalArrangement=Arrangement.spacedBy(2.dp)){
                        for(tab in tabs) {
                            val active=selected==tab || (tab=="Core" && selected=="Game patches")
                            val label=when(tab){"Core"->"Core options";"Settings"->"Game settings";else->tab}
                            val source=remember {MutableInteractionSource()}
                            val focused by source.collectIsFocusedAsState()
                            Box(Modifier.navigationLight(focused)) {
                                val tabModifier=if(active)Modifier.focusRequester(activeTab).bringIntoViewRequester(activeBounds) else Modifier
                                TextButton(soundedAction {choose(tab)},contentPadding=PaddingValues(horizontal=9.dp,vertical=3.dp),modifier=tabModifier.semantics { this.selected=active }.pressResponse(source).heightIn(min=40.dp).consoleFocusOutline(focused,RoundedCornerShape(8.dp)),
                                    colors=ButtonDefaults.textButtonColors(contentColor=if(active)t.accentText else t.muted),
                                    interactionSource=source) {Text(label,fontSize=12.sp,fontWeight=if(active)FontWeight.Bold else FontWeight.Medium)}
                                if(active)HorizontalDivider(Modifier.align(Alignment.BottomCenter).width(24.dp),thickness=2.dp,color=t.accent)
                            }
                        }
                    }
                    }
                }
                HorizontalDivider(color=t.border)
                val scroll=key(selected){rememberScrollState()}
                ControllerScrollTarget(scroll)
                Column(Modifier.weight(1f,fill=false).fillMaxWidth().arrival(selected,25).verticalScroll(scroll).padding(horizontal=14.dp,vertical=if(tight)5.dp else 10.dp),
                    verticalArrangement=Arrangement.spacedBy(7.dp),content=content)
            }
        }
    }
}
