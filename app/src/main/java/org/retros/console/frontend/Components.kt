package org.retros.console.frontend

import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.EmojiEvents
import androidx.compose.material.icons.outlined.SportsEsports
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import org.retros.console.model.*
import org.retros.console.theme.*
import java.io.File
import kotlin.math.*

@Composable fun Cover(game: Game,modifier: Modifier=Modifier,hero: Boolean=false,small:Boolean=false) {
    val sources=remember(game.artwork,game.media) {
        val media=org.retros.console.library.GameMedia
        listOfNotNull(game.artwork.takeIf(String::isNotBlank),media.cover(media.decode(game.media))?.uri)
            .distinct().map {if(it.startsWith("/"))File(it) else android.net.Uri.parse(it)}
    }
    var index by remember(sources){mutableIntStateOf(0)}
    sources.getOrNull(index)?.let { source ->
        val attempt=index
        AsyncImage(source,"Cover for ${game.title}",modifier,contentScale=ContentScale.Fit,
            onError={if(index==attempt)index=attempt+1})
        return
    }
    val t=LocalTokens.current
    if(!game.demo) {
        val system=systemIdentity(game.systemId)
        val backing=Color(system.backing)
        val plate=remember(t,backing){Brush.linearGradient(listOf(lerp(t.background,backing,.19f),lerp(t.background,backing,.085f),t.background))}
        // Print the existing platform mark in two neutral tones. Its internal detail and transparent outline survive.
        val ink=remember {ColorFilter.colorMatrix(ColorMatrix(floatArrayOf(
            -.068f,-.228f,-.023f,0f,205f, -.068f,-.228f,-.023f,0f,204f,
            -.068f,-.228f,-.023f,0f,201f, 0f,0f,0f,1f,0f)))}
        Box(modifier.background(plate).semantics {contentDescription="Artwork placeholder for ${game.title}"},contentAlignment=Alignment.Center) {
            if(system.logo!=null)AsyncImage(system.logo,null,Modifier.fillMaxWidth(.65f).fillMaxHeight(.36f),colorFilter=ink,contentScale=ContentScale.Fit)
            else Icon(Icons.Outlined.SportsEsports,null,Modifier.size(30.dp),lerp(t.muted,backing,.3f))
        }
        return
    }
    val hue=abs(game.title.hashCode()%360)
    val a=Color.hsl(hue.toFloat(),.55f,.62f)
    val b=Color.hsl(((hue+48)%360).toFloat(),.46f,.35f)
    Box(modifier.background(Brush.linearGradient(listOf(b.copy(alpha=.8f),t.background,a.copy(alpha=.18f)))).semantics { contentDescription="Original sample illustration for ${game.title}" }) {
        Spacer(Modifier.fillMaxSize().drawWithCache {
            val center=Offset(size.width*.62f,size.height*.4f)
            val radius=min(size.width,size.height)*.31f
            val glow=Brush.radialGradient(listOf(a.copy(alpha=.8f),b.copy(alpha=.65f),Color.Transparent),center,(radius*1.6f).coerceAtLeast(.01f))
            val planet=Brush.linearGradient(listOf(a,b,t.background),Offset(center.x-radius,center.y-radius),Offset(center.x+radius,center.y+radius))
            val ring=Stroke(1.2f)
            val stars=Array(24){i->Offset((i*73.19f)%size.width.coerceAtLeast(1f),(i*i*31.71f)%(size.height*.7f).coerceAtLeast(1f))}
            val mountains=Path().apply { moveTo(0f,size.height*.8f); lineTo(size.width*.2f,size.height*.54f); lineTo(size.width*.45f,size.height*.83f); lineTo(size.width*.7f,size.height*.65f); lineTo(size.width,size.height*.9f); lineTo(size.width,size.height); lineTo(0f,size.height); close() }
            onDrawBehind {
                drawCircle(glow,radius*1.6f,center);drawCircle(planet,radius,center)
                drawCircle(a.copy(alpha=.5f),radius*1.2f,center,style=ring)
                stars.forEachIndexed {i,point->drawCircle(t.text.copy(alpha=.25f),if(i%4==0)1.6f else .8f,point)}
                drawPath(mountains,t.background.copy(alpha=.8f))
                for(i in 0..8){val y=size.height*(.78f+i*.033f);drawLine(a.copy(alpha=.08f),Offset(0f,y),Offset(size.width,y),1f)}
            }
        })
        if(!small)Column(Modifier.align(Alignment.BottomStart).padding(if(hero) 32.dp else 12.dp)) {
            Text(Systems.byId(game.systemId).shortName.uppercase(),color=a,fontSize=10.sp,letterSpacing=2.sp,fontWeight=FontWeight.Bold)
            if(!hero) Text(game.title,color=t.text,fontSize=23.sp,fontWeight=FontWeight.Bold,lineHeight=26.sp,maxLines=2,overflow=TextOverflow.Ellipsis)
            Text("RETROS ORIGINAL / SAMPLE",color=t.muted,fontSize=8.sp,letterSpacing=1.sp,modifier=Modifier.padding(top=8.dp))
        }
    }
}
@Composable fun GameTile(game: Game,onClick: ()->Unit,modifier: Modifier=Modifier,restoreFocus: Boolean=false) {
    val t=LocalTokens.current; val interaction=remember { MutableInteractionSource() }; val focused by interaction.collectIsFocusedAsState()
    val requester=remember {FocusRequester()}
    LaunchedEffect(restoreFocus) {if(restoreFocus) {withFrameNanos {};requester.requestFocus()} }
    FocusScene(focused,game=game)
    val shape=RoundedCornerShape(t.radius)
    val artShape=RoundedCornerShape(topStart=(t.radius-2.dp).coerceAtLeast(0.dp),topEnd=(t.radius-2.dp).coerceAtLeast(0.dp),bottomEnd=4.dp,bottomStart=4.dp)
    val mount=remember(t,game.systemId) {
        val system=Color(systemIdentity(game.systemId).backing)
        Brush.linearGradient(listOf(lerp(t.background,system,.095f),t.background,lerp(t.background,t.elevated,.34f)))
    }
    Column(modifier.focusRequester(requester).coverResponse(focused,shape).pressResponse(interaction)
        .consoleFocusOutline(focused,shape).clip(shape).glassSurface(shape,if(focused)t.elevated else t.panel)
        .border(1.dp,t.border.copy(alpha=.60f),shape)
        .clickable(interactionSource=interaction,indication=null,onClick=soundedAction(onClick)).padding(2.dp)
        .semantics(mergeDescendants=true) { contentDescription="${game.title}, ${Systems.byId(game.systemId).name}${if(game.favourite) ", favourite" else ""}${if(game.missing) ", file missing" else ""}" }) {
        Cover(game,Modifier.fillMaxWidth().aspectRatio(.92f).clip(artShape).background(mount),small=true)
        Row(Modifier.padding(horizontal=10.dp,vertical=11.dp),verticalAlignment=Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(game.title,color=t.text,fontSize=14.sp,lineHeight=17.sp,fontWeight=FontWeight.SemiBold,minLines=2,maxLines=2,overflow=TextOverflow.Ellipsis)
                val system=Systems.byId(game.systemId).shortName
                val duration=when {game.playedMillis<=0 -> "";game.playedMillis<60_000L -> "<1 min";else -> org.retros.console.data.playtimeLabel(game.playedMillis).removeSuffix(" played")}
                Text(if(game.missing)"File missing" else if(duration.isEmpty())system else "$system  ·  $duration",
                    color=if(game.missing)t.error else t.muted,fontSize=11.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
            }
            if(game.raGameId>0 && game.raHash.isNotBlank()) Icon(Icons.Outlined.EmojiEvents,"RetroAchievements supported",Modifier.size(17.dp),t.accentText)
            if(game.favourite) Text("★",color=t.accentText,fontSize=16.sp)
        }
    }
}
@OptIn(ExperimentalLayoutApi::class)
@Composable fun ChoiceRow(label: String,options: List<String>,selected: String,onSelect: (String)->Unit) {
    Column(verticalArrangement=Arrangement.spacedBy(6.dp)) {
        if(label.isNotEmpty()) Text(label,color=LocalTokens.current.muted,fontSize=13.sp)
        FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) { options.forEach { option -> ConsoleButton(option,{onSelect(option)},primary=option==selected) } }
    }
}
@Composable fun SettingToggle(title: String,description: String,value: Boolean,onChange: (Boolean)->Unit) {
    val t=LocalTokens.current
    Row(Modifier.fillMaxWidth().padding(vertical=4.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(16.dp)) {
        Column(Modifier.weight(1f)) { Text(title,color=t.text,fontSize=16.sp,fontWeight=FontWeight.Medium); Text(description,color=t.muted,fontSize=12.sp,lineHeight=18.sp) }
        ConsoleSwitch(title,value,onChange)
    }
}
@Composable internal fun ConsoleSwitch(label: String,value: Boolean,change: (Boolean)->Unit) {
    val source=remember {MutableInteractionSource()}
    val focused by source.collectIsFocusedAsState()
    Switch(value,change,Modifier.pressResponse(source).consoleFocusOutline(focused,RoundedCornerShape(18.dp))
        .semantics {contentDescription=label},interactionSource=source)
}
@Composable fun SettingSlider(title: String,value: Float,range: ClosedFloatingPointRange<Float>,onChange: (Float)->Unit,display: String="${(value*100).toInt()}%",increment: Float=.01f) {
    Column { Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) { Text(title,color=LocalTokens.current.text); Text(display,color=LocalTokens.current.accentText) }; ControllerSlider(title,value,onChange,range,increment=increment) }
}
@Composable fun EmptyPanel(title: String,detail: String,action: String?=null,onAction: ()->Unit={}) {
    Panel(Modifier.fillMaxWidth()) { SectionTitle(title,detail); if(action!=null) ConsoleButton(action,onAction,primary=true) }
}
