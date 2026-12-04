@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package org.retros.console.frontend

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import coil.request.ImageRequest
import kotlinx.coroutines.flow.first
import org.retros.console.AppViewModel
import org.retros.console.library.GameMedia
import org.retros.console.model.Game
import org.retros.console.model.Systems
import org.retros.console.online.*
import org.retros.console.theme.*
import java.io.File

@Composable private fun RaImage(url:String?,description:String?,modifier:Modifier,scale:ContentScale) {
    val context=LocalContext.current
    if(url!=null) {
        val request=remember(url,context) { ImageRequest.Builder(context).data(url)
            .setHeader("User-Agent","RetrOS/0.3 (Android)").build() }
        AsyncImage(request,description,modifier,contentScale=scale)
    }
}

@Composable internal fun AchievementBadge(badge:String,earned:Boolean,size:Int=46,imageUrl:String?=null) {
    val t=LocalTokens.current
    Box(Modifier.size(size.dp).clip(RoundedCornerShape(9.dp)).background(if(earned)t.elevated else t.background),
        contentAlignment=Alignment.Center) {
        Icon(if(earned)Icons.Outlined.EmojiEvents else Icons.Outlined.Lock,null,Modifier.size((size/2).dp),t.muted)
        RaImage(imageUrl ?: AchievementMedia.badge(badge,earned),null,Modifier.fillMaxSize(),ContentScale.Fit)
    }
}

@Composable private fun ProgressBar(earned:Int,total:Int) {
    val t=LocalTokens.current
    Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(4.dp)).background(t.border)) {
        Box(Modifier.fillMaxWidth((earned.toFloat()/total.coerceAtLeast(1)).coerceIn(0f,1f)).fillMaxHeight().background(t.accent))
    }
}

@Composable private fun GameSetCard(g:RaRecentGame,local:Game?,open:()->Unit) {
    val t=LocalTokens.current
    val localArt=remember(local?.artwork,local?.media) {
        local?.artwork?.takeIf(String::isNotBlank)?.let(::File)
            ?: local?.let {GameMedia.cover(GameMedia.decode(it.media))?.uri?.let(android.net.Uri::parse)}
    }
    var localArtFailed by remember(localArt){mutableStateOf(false)}
    ClickCard(open,label="Achievements for ${g.title}",game=local) {
        Column {
            Box(Modifier.fillMaxWidth().aspectRatio(1.6f).background(Brush.horizontalGradient(listOf(t.elevated,t.background))),contentAlignment=Alignment.Center) {
                Icon(Icons.Outlined.SportsEsports,null,Modifier.size(34.dp),t.muted)
                if(localArt!=null && !localArtFailed)AsyncImage(localArt,null,Modifier.fillMaxSize(),contentScale=ContentScale.Fit,onError={localArtFailed=true})
                else if(local!=null && AchievementMedia.cover(g.art)==null)Cover(local,Modifier.fillMaxSize(),small=true)
                else RaImage(AchievementMedia.cover(g.art),null,Modifier.fillMaxSize(),ContentScale.Fit)
            }
            Column(Modifier.fillMaxWidth().padding(horizontal=10.dp,vertical=8.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                Text(g.title,fontWeight=FontWeight.SemiBold,fontSize=14.sp,lineHeight=17.sp,minLines=2,maxLines=2,overflow=TextOverflow.Ellipsis)
                val system=g.system.ifBlank {local?.let{Systems.byId(it.systemId).shortName}.orEmpty()}
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp),verticalAlignment=Alignment.CenterVertically) {
                    if(system.isNotBlank())Text(system,Modifier.weight(1f),color=t.muted,fontSize=11.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                    if(g.total>0)Text("${g.earned} / ${g.total}",color=t.accentText,fontSize=11.sp)
                }
                if(g.total>0)ProgressBar(g.earned,g.total) else Spacer(Modifier.height(4.dp))
            }
        }
    }
}

@Composable internal fun AchievementRow(a:Achievement,gameTitle:String?=null,uniform:Boolean=false,onClick:(()->Unit)?=null) {
    val t=LocalTokens.current
    var detail by remember(a.id) {mutableStateOf(false)}
    ClickCard(onClick ?: {detail=true},Modifier.fillMaxWidth(),label="${a.title}, ${a.points} points, "+if(a.earned)"earned" else "locked") {
        Row(Modifier.padding(10.dp),horizontalArrangement=Arrangement.spacedBy(10.dp),verticalAlignment=Alignment.CenterVertically) {
            AchievementBadge(a.badge,a.earned)
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(2.dp)) {
                Text(a.title,fontWeight=FontWeight.SemiBold,fontSize=14.sp,lineHeight=17.sp,minLines=if(uniform)2 else 1,maxLines=2,overflow=TextOverflow.Ellipsis)
                Text(gameTitle ?: a.description,color=t.muted,fontSize=12.sp,lineHeight=15.sp,minLines=if(uniform)2 else 1,maxLines=2,overflow=TextOverflow.Ellipsis)
                Text("${a.points} pts  ·  "+when {a.hardcore->"Hardcore";a.earned->"Earned";else->"Locked"},color=if(a.earned)t.accentText else t.muted,fontSize=11.sp)
            }
        }
    }
    if(detail)ConsoleDialog(onDismissRequest={detail=false},title={Text(a.title)},text={
        Row(horizontalArrangement=Arrangement.spacedBy(12.dp)){AchievementBadge(a.badge,a.earned,64);Column {Text(a.description);Text("${a.points} points · "+when {a.hardcore->"Earned in hardcore";a.earned->"Earned";else->"Locked"},color=t.muted)}}
    },confirmButton={ConsoleButton("Close",{detail=false},primary=true)})
}

@Composable private fun Stat(label:String,value:String) {
    val t=LocalTokens.current
    Column { Text(value,fontSize=22.sp,lineHeight=25.sp,fontWeight=FontWeight.Bold,color=t.text);Text(label,fontSize=11.sp,color=t.muted) }
}

@Composable private fun ProfileHeader(profile:RaProfile?,scan:String,busy:Boolean,refresh:()->Unit,find:()->Unit,accounts:()->Unit) {
    val t=LocalTokens.current
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Brush.horizontalGradient(listOf(t.elevated,t.panel))).padding(14.dp),
        verticalArrangement=Arrangement.spacedBy(9.dp)) {
        FlowRow(horizontalArrangement=Arrangement.spacedBy(24.dp),verticalArrangement=Arrangement.spacedBy(8.dp),itemVerticalAlignment=Alignment.CenterVertically) {
            Row(horizontalArrangement=Arrangement.spacedBy(9.dp),verticalAlignment=Alignment.CenterVertically) {
                Icon(Icons.Outlined.EmojiEvents,null,Modifier.size(30.dp),t.accentText)
                Column {Text("RetroAchievements",color=t.accentText,fontSize=11.sp,fontWeight=FontWeight.SemiBold)
                    Text(profile?.username ?: "Achievements",fontSize=23.sp,fontWeight=FontWeight.Bold)}
            }
            if(profile!=null) {
                Stat("Hardcore points",profile.points.toString());Stat("Softcore points",profile.softcorePoints.toString())
                if(profile.rank!="—")Stat("Rank",profile.rank)
            }
        }
        ActionStrip {
            IconAction("Refresh profile",Icons.Outlined.Refresh,refresh,enabled=!busy)
            IconAction("Scan compatible ROMs",Icons.Outlined.Search,find)
            IconAction(if(profile==null)"Connect account" else "Account",Icons.Outlined.AccountCircle,accounts)
        }
        if(scan.isNotBlank())Text(scan,color=t.muted,fontSize=12.sp)
    }
}

@Composable fun AchievementsScreen(vm:AppViewModel,accounts:()->Unit) {
    val profile by vm.profile.collectAsStateWithLifecycle()
    val progress by vm.achievements.collectAsStateWithLifecycle()
    val ready by vm.ready.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val games by vm.games.collectAsStateWithLifecycle()
    val catalog=remember(games){games.asSequence().filter {it.raGameId>0 && it.raHash.isNotBlank()}.sortedByDescending {it.lastPlayed}.distinctBy {it.raGameId}.associateBy {it.raGameId}}
    var selected by rememberSaveable {mutableIntStateOf(0)}
    var selectedTitle by rememberSaveable {mutableStateOf("")}
    var filter by rememberSaveable(selected){mutableStateOf("All")}
    LaunchedEffect(ready){if(ready && selected==0)vm.showAchievementProfile()}
    fun open(id:Int,title:String){selected=id;selectedTitle=title;filter="All"}
    BackHandler(selected>0){selected=0}
    val t=LocalTokens.current
    if(selected>0) {
        val current=progress?.takeIf {it.gameId==selected}
        LaunchedEffect(selected){vm.busy.first {!it};vm.progress(selected)}
        val rows=remember(current,filter){current?.achievements.orEmpty().filter {filter=="All" || it.earned==(filter=="Earned")}}
        key(selected) {PageLazyGrid(GridCells.Adaptive(235.dp),verticalArrangement=Arrangement.spacedBy(8.dp),horizontalArrangement=Arrangement.spacedBy(9.dp)) {
            item(span={GridItemSpan(maxLineSpan)}) { Column(verticalArrangement=Arrangement.spacedBy(7.dp)) {
                ActionStrip {IconAction("All games",Icons.Outlined.ArrowBack,{selected=0});IconAction("Refresh",Icons.Outlined.Refresh,{vm.progress(selected)},enabled=!busy)}
                Text(current?.gameTitle ?: selectedTitle,fontSize=23.sp,fontWeight=FontWeight.Bold)
                if(current!=null){Text("${current.earned} of ${current.total} earned",color=t.accentText,fontSize=14.sp);ProgressBar(current.earned,current.total)
                    ActionStrip {listOf("All","Earned","Locked").forEach {k->ConsoleButton(k,{filter=k},primary=k==filter,compact=true)}}}
                else Text(if(busy)"Loading achievements…" else "No saved set. Refresh to try again.",color=t.muted)
            }}
            items(rows,key={it.id},contentType={"badge"}){AchievementRow(it,uniform=true)}
            if(current!=null && rows.isEmpty())item(span={GridItemSpan(maxLineSpan)}) {Text(if(filter=="Earned")"No achievements earned yet." else "No achievements in this view.",color=t.muted)}
        }}
        return
    }
    val p=profile
    val localGames=remember(catalog,p){val recent=p?.recent.orEmpty().map {it.id}.toSet();catalog.values.filter {it.raGameId !in recent}.take(8)}
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val width=maxWidth
        PageLazyColumn(verticalArrangement=Arrangement.spacedBy(9.dp)) {
            item(key="profile") {
                val scan by RomAchievements.status.collectAsStateWithLifecycle()
                ProfileHeader(p,scan,busy,vm::refreshProfile,vm::scanAchievements,accounts)
            }
            if(!p?.recent.isNullOrEmpty()) {
                item(key="recent-heading"){Text("Recently played",fontSize=18.sp,fontWeight=FontWeight.SemiBold)}
                cardRows(p!!.recent,width,158.dp,9.dp,"recent",{it.id.toString()}){g->
                    GameSetCard(g,catalog[g.id]){open(g.id,g.title)}
                }
            }
            if(!p?.recentAwards.isNullOrEmpty()) {
                item(key="awards-heading"){Text("Recent unlocks",fontSize=18.sp,fontWeight=FontWeight.SemiBold)}
                cardRows(p!!.recentAwards,width,235.dp,9.dp,"awards",{it.achievement.id.toString()}){u->
                    AchievementRow(u.achievement,u.gameTitle){open(u.gameId,u.gameTitle)}
                }
            }
            if(localGames.isNotEmpty()){
                item(key="library-heading"){Text("In your library",fontSize=18.sp,fontWeight=FontWeight.SemiBold)}
                cardRows(localGames,width,158.dp,9.dp,"local",{it.id}){g->
                    GameSetCard(RaRecentGame(g.raGameId,g.title),g){open(g.raGameId,g.title)}
                }
            } else if(p?.recent.isNullOrEmpty())item {Text("Scan your library to find games with achievement sets.",color=t.muted)}
        }
    }
}
