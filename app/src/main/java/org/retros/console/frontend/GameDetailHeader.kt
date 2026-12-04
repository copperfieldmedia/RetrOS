package org.retros.console.frontend

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.retros.console.data.playtimeLabel
import org.retros.console.execution.ExecutionDescriptor
import org.retros.console.emulation.runtime.SavedState
import coil.compose.AsyncImage
import androidx.compose.ui.layout.ContentScale
import org.retros.console.model.Game
import org.retros.console.model.Systems
import org.retros.console.theme.*

@Composable internal fun GameSnapshotPreview(state:SavedState,modifier:Modifier,launch:()->Unit) {
    val t=LocalTokens.current
    ClickCard(launch,modifier,label="Resume snapshot, ${state.title}") {
        Box(Modifier.fillMaxSize().background(t.background)) {
            state.preview?.let { AsyncImage(it,null,Modifier.fillMaxSize(),contentScale=ContentScale.Fit) }
            Column(Modifier.align(Alignment.BottomStart).fillMaxWidth()
                .background(Brush.verticalGradient(listOf(androidx.compose.ui.graphics.Color.Transparent,androidx.compose.ui.graphics.Color.Black.copy(alpha=.9f))))
                .padding(start=8.dp,end=8.dp,top=11.dp,bottom=5.dp)) {
                Text("Resume snapshot",color=androidx.compose.ui.graphics.Color.White,fontSize=13.sp,fontWeight=FontWeight.Bold)
                val date=remember(state.savedAt){java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT,java.text.DateFormat.SHORT).format(java.util.Date(state.savedAt))}
                Text("${state.title}  ·  $date",color=androidx.compose.ui.graphics.Color.White,fontSize=10.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable internal fun GameDetailHeader(
    game: Game, provider: ExecutionDescriptor?, providerDetail: String, preview: (@Composable (Modifier)->Unit)?, editing: Boolean,
    play: () -> Unit, favourite: () -> Unit, chooseProvider: () -> Unit, options: () -> Unit,
    documentAction: (@Composable ()->Unit)?=null
) {
    val t = LocalTokens.current
    val description = remember(game.description) { decodeDescriptionEntities(game.description).trim() }
    var expanded by rememberSaveable(game.id) { mutableStateOf(false) }
    var overflows by remember(game.id,description) { mutableStateOf(false) }
    val inlineDetail=providerDetail.takeIf {provider?.id?.startsWith("native:")==true && it.length<=45}.orEmpty()
    val shape = RoundedCornerShape(t.radius)
    Surface(Modifier.fillMaxWidth(), shape=shape, color=t.panel, contentColor=t.text, border=BorderStroke(1.dp,t.border)) {
        Box(Modifier.fillMaxWidth().background(Brush.horizontalGradient(listOf(t.elevated,t.panel)))) {
            val artwork = remember(game.systemId,game.media,game.artwork){gameScene(game)}
            ArtworkScene(artwork,Modifier.matchParentSize(),header=true,scrolling=LocalPageChrome.current.scrolling?.value==true)
            if(description.isNotBlank() && (artwork.fanart!=null || artwork.cover!=null))Box(Modifier.matchParentSize().background(remember(t.background){
                Brush.verticalGradient(0f to androidx.compose.ui.graphics.Color.Transparent,.52f to androidx.compose.ui.graphics.Color.Transparent,1f to t.background.copy(alpha=.62f))
            }))
            Column(Modifier.fillMaxWidth().glassLight(shape).capsuleSize().padding(horizontal=20.dp,vertical=19.dp), verticalArrangement=Arrangement.spacedBy(16.dp)) {
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val narrow=maxWidth<540.dp
                    val inlinePreview=maxWidth>=590.dp
                    val artWidth=if(narrow)(maxWidth*.24f).coerceIn(58.dp,105.dp) else (maxWidth*.18f).coerceIn(98.dp,152.dp)
                    val previewWidth=(maxWidth*.27f).coerceIn(145.dp,258.dp)
                    val optionButton:@Composable ()->Unit={
                        IconAction(if(editing)"Close game options" else "Game options",Icons.Outlined.Tune,options,selected=editing)
                    }
                    val actions:@Composable ()->Unit={
                        ActionStrip {
                            IconAction(if(game.demo)"Try demo launch" else "Play game",Icons.Outlined.PlayArrow,play,primary=true,enabled=!game.missing)
                            if(!game.demo)IconAction(provider?.name ?: "Choose execution provider",Icons.Outlined.SportsEsports,chooseProvider)
                            optionButton()
                            ActionControl(if(game.favourite)"Remove from favourites" else "Add to favourites",
                                if(game.favourite)Icons.Outlined.Star else Icons.Outlined.StarBorder,favourite,active=game.favourite,iconOnly=true)
                            documentAction?.invoke()
                        }
                    }
                    Column(verticalArrangement=Arrangement.spacedBy(14.dp)) {
                        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.Top,horizontalArrangement=Arrangement.spacedBy(if(narrow)14.dp else 22.dp)) {
                            Cover(game,Modifier.width(artWidth).aspectRatio(.82f).clip(RoundedCornerShape(8.dp)),small=true)
                            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                                Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                                        Eyebrow(Systems.byId(game.systemId).name)
                                        Text(game.title,fontSize=if(narrow)23.sp else 30.sp,lineHeight=if(narrow)28.sp else 35.sp,letterSpacing=(-.5).sp,fontWeight=FontWeight.Bold)
                                }
                                val history=remember(game.playedMillis,game.playCount,game.estimatedPlaytime,game.demo,provider?.mode,inlineDetail) {
                                    buildList {
                                        if(game.demo)add("Fictional sample") else {
                                            add(playtimeLabel(game.playedMillis))
                                            if(game.playCount>0)add(if(game.playCount==1)"1 launch" else "${game.playCount} launches")
                                            if(inlineDetail.isNotEmpty())add(inlineDetail) else provider?.let {add(it.mode.label)}
                                            if(game.estimatedPlaytime)add("Includes emulator menus")
                                        }
                                    }.joinToString("  ·  ")
                                }
                                Text(history,color=t.muted,fontSize=12.sp,lineHeight=16.sp)
                                if(!narrow)actions()
                            }
                            if(inlinePreview)preview?.invoke(Modifier.width(previewWidth).aspectRatio(16f/9f))
                        }
                        if(narrow)actions()
                        if(!inlinePreview)preview?.invoke(Modifier.widthIn(max=280.dp).fillMaxWidth().aspectRatio(16f/9f))
                    }
                }
                if(game.missing)Text("File missing. Reconnect storage to play.",color=t.error,fontSize=13.sp)
                if(providerDetail.isNotBlank() && providerDetail!=inlineDetail)Text(providerDetail,color=t.muted,fontSize=12.sp)
                if(description.isNotBlank()) {
                    HorizontalDivider(color=t.border)
                    Row(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.Top) {
                        Text(description,Modifier.weight(1f),color=t.muted,fontSize=14.sp,lineHeight=21.sp,
                            maxLines=if(expanded)Int.MAX_VALUE else 3,overflow=TextOverflow.Ellipsis,
                            onTextLayout={if(!expanded)overflows=it.hasVisualOverflow})
                        if(overflows || expanded)ConsoleTextAction({expanded=!expanded},contentPadding=PaddingValues(horizontal=8.dp,vertical=2.dp)){
                            Text(if(expanded)"Less" else "More",color=t.accentText)
                        }
                    }
                }
            }
        }
    }
}
