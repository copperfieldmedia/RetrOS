@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package org.retros.console.frontend

import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.retros.console.data.playtimeLabel
import org.retros.console.emulation.runtime.*
import org.retros.console.model.*
import org.retros.console.theme.*

internal data class HomeCollections(val recent: List<Game>,val favourites: List<Game>,val most: List<Game>,val added: List<Game>) {
    companion object {
        fun from(games: List<Game>): HomeCollections {
            val available=games.filterNot {it.missing}
            return HomeCollections(available.filter {it.lastPlayed>0}.sortedByDescending {it.lastPlayed}.take(12),
                available.filter {it.favourite}.sortedWith(compareByDescending<Game>{it.lastPlayed}.thenBy {it.title.lowercase()}).take(12),
                available.filter {it.playedMillis>0}.sortedWith(compareByDescending<Game>{it.playedMillis}.thenByDescending {it.playCount}).take(12),
                available.sortedByDescending {it.added}.take(12))
        }
    }
}

@Composable internal fun HomeScreen(games: List<Game>,compact: Boolean,open: (Game)->Unit,
    play: (Game,SavedState?)->Unit,library: ()->Unit,favourites: ()->Unit,folders: ()->Unit) {
    val t=LocalTokens.current
    val rows=remember(games){HomeCollections.from(games)}
    val hero=rows.recent.firstOrNull() ?: rows.added.firstOrNull()
    val context=LocalContext.current
    val lifecycle=androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState().value
    val latest by key(hero?.id) {produceState<SavedState?>(null,hero?.id,hero?.lastPlayed,lifecycle) {
        value=hero?.takeUnless {it.demo}?.let {game->withContext(Dispatchers.IO){StateGallery.list(java.io.File(context.filesDir,"native-saves"),game.id).firstOrNull()}}
    }
    }
    val cores=remember {NativeRuntime.manifest(context).cores}
    val resumable=latest?.let {state->state.abi in android.os.Build.SUPPORTED_ABIS && cores.any {it.id==state.coreId && it.version==state.version && it.commit==state.commit}}==true
    PageLazyColumn(verticalArrangement=Arrangement.spacedBy(18.dp),contentPadding=PaddingValues(bottom=18.dp)) {
        if(hero!=null)item(key="hero") {
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).border(1.dp,t.border,RoundedCornerShape(24.dp))) {
                val artwork = remember(hero.systemId,hero.media,hero.artwork){gameScene(hero)}
                Box(Modifier.matchParentSize().background(t.panel))
                ArtworkScene(artwork,Modifier.matchParentSize(),header=true,scrolling=LocalPageChrome.current.scrolling?.value==true)
                FlowRow(Modifier.fillMaxWidth().padding(horizontal=if(compact)20.dp else 28.dp,vertical=24.dp),horizontalArrangement=Arrangement.spacedBy(24.dp),verticalArrangement=Arrangement.spacedBy(20.dp)) {
                    Column(Modifier.weight(1f).widthIn(min=210.dp).align(Alignment.CenterVertically),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                        Eyebrow(if(rows.recent.isNotEmpty())"Continue playing" else "From your collection")
                        Text(hero.title,color=t.text,fontSize=if(compact)30.sp else 38.sp,lineHeight=42.sp,fontWeight=FontWeight.Bold,maxLines=2,overflow=TextOverflow.Ellipsis)
                        val system=Systems.byId(hero.systemId).name
                        Text(if(hero.playedMillis>0)"$system  ·  ${playtimeLabel(hero.playedMillis)}" else system,color=t.muted,fontSize=13.sp)
                        FlowRow(horizontalArrangement=Arrangement.spacedBy(10.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                            IconAction("Play",Icons.Outlined.PlayArrow,{play(hero,null)},Modifier.widthIn(min=88.dp),primary=true)
                            ConsoleButton("Game details",{open(hero)})
                        }
                    }
                    latest?.let {state->
                        val interaction=remember{MutableInteractionSource()};val focused by interaction.collectIsFocusedAsState()
                        FocusScene(focused,game=hero)
                        val shape=RoundedCornerShape(14.dp)
                        Column(Modifier.width(if(compact)210.dp else 244.dp).coverResponse(focused,shape).pressResponse(interaction)
                            .consoleFocusOutline(focused,shape).clip(shape).glassSurface(shape,t.panel)
                            .clickable(interaction,null,enabled=resumable,onClickLabel="Continue from ${state.title}",onClick=soundedAction{play(hero,state)}).padding(8.dp),
                            verticalArrangement=Arrangement.spacedBy(6.dp)) {
                            Box(Modifier.fillMaxWidth().height(126.dp).clip(RoundedCornerShape(10.dp)).background(Color.Black),contentAlignment=Alignment.Center) {
                                if(state.preview!=null)AsyncImage(state.preview,"Latest saved snapshot for ${hero.title}",Modifier.fillMaxSize(),contentScale=ContentScale.Fit)
                                else Text("Preview unavailable",color=t.muted)
                            }
                            Text(if(resumable)"Continue from snapshot" else "Original core build required",color=t.text,fontSize=13.sp,fontWeight=FontWeight.SemiBold)
                            val date=remember(state.savedAt){java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT,java.text.DateFormat.SHORT).format(java.util.Date(state.savedAt))}
                            Text("${state.title}  ·  $date",color=t.muted,fontSize=11.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
        if(hero==null)item(key="empty"){EmptyPanel("Your collection starts here","Add your games to fill Home.","Add game folder",folders)}
        fun collection(key: String,label: String,entries: List<Game>,empty: String,more: (() ->Unit)?=null) {
            item(key="$key:title") {Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween) {
                Text(label,fontSize=21.sp,fontWeight=FontWeight.SemiBold,color=t.text)
                if(more!=null)ConsoleTextAction(more){Text("View all  →")}
            }}
            item(key=key) {if(entries.isEmpty())Text(empty,color=t.muted,fontSize=13.sp) else LazyRow(horizontalArrangement=Arrangement.spacedBy(16.dp),contentPadding=PaddingValues(horizontal=6.dp,vertical=8.dp)) {
                items(entries,key={it.id},contentType={"game"}) {game->GameTile(game,{open(game)},Modifier.width(if(compact)155.dp else 164.dp))}
            }}
        }
        if(hero!=null) {
            collection("recent","Recently played",rows.recent,"Your next game will appear here.",library)
            collection("favourites","Favourites",rows.favourites,"Favourite a game to keep it close.",favourites)
            collection("most","Most played",rows.most,"Playtime starts tracking with this update.")
            collection("added","Recently added",rows.added,"",library)
            item(key="manage"){ConsoleButton("Manage library",folders)}
        }
    }
}
