@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package org.retros.console.frontend

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.style.TextOverflow
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import org.retros.console.emulation.runtime.SavedState
import org.retros.console.emulation.runtime.StateGallery
import org.retros.console.theme.*
import java.text.DateFormat
import java.util.Date

@Composable fun SavedStatesPanel(
    states: List<SavedState>, onLoad: (SavedState)->Unit,
    onDelete: (SavedState)->Unit, onRename: (SavedState,String)->Unit,
    onSave: ((Int,String)->Unit)?=null, canLoad: (SavedState)->Boolean={true}, compact: Boolean=false,loadEnabled: Boolean=true
) {
    var action by remember {mutableStateOf<Pair<String,SavedState>?>(null)}
    var name by remember {mutableStateOf("")}
    val date=remember {DateFormat.getDateTimeInstance(DateFormat.MEDIUM,DateFormat.SHORT)}
    val gallery=rememberLazyListState()
    val mixedCompatibility=states.any { !canLoad(it) }
    val identities=states.map {it.identity}
    var previousIdentities by remember {mutableStateOf(identities.toSet())}
    LaunchedEffect(identities) {
        val added=identities.indexOfFirst {it !in previousIdentities}
        previousIdentities=identities.toSet()
        if(onSave!=null && added>=0)gallery.animateScrollToItem(added)
    }
    Column(verticalArrangement=Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween) {
            Text("Saved states · ${states.size}",style=MaterialTheme.typography.titleMedium)
            if(onSave!=null) {
                val free=(0 until StateGallery.RESUME_SLOT).firstOrNull {slot->states.none {it.slot==slot}}
                ConsoleButton("New state",{free?.let {onSave(it,"State ${it+1}")}},enabled=free!=null)
            }
        }
        if(states.isEmpty())Text("No states saved yet.",color=LocalTokens.current.muted)
        else LazyRow(state=gallery,horizontalArrangement=Arrangement.spacedBy(14.dp),contentPadding=PaddingValues(4.dp)) {
            items(states,key={it.identity}) {state ->
                Panel(Modifier.width(if(compact)240.dp else 220.dp)) {
                    @Composable fun preview(modifier: Modifier) {
                        Box(modifier.background(LocalTokens.current.background),contentAlignment=Alignment.Center) {
                            if(state.preview!=null)AsyncImage(state.preview,"Preview of ${state.title}",Modifier.fillMaxSize(),contentScale=ContentScale.Fit)
                            else Text("Preview unavailable",color=LocalTokens.current.muted,style=MaterialTheme.typography.bodySmall)
                        }
                    }
                    @Composable fun details() {
                        Text(state.title,style=MaterialTheme.typography.titleSmall,minLines=1,maxLines=1,overflow=TextOverflow.Ellipsis)
                        Text(date.format(Date(state.savedAt)),style=MaterialTheme.typography.bodySmall,color=LocalTokens.current.muted,minLines=if(compact)2 else 1,maxLines=if(compact)2 else 1,overflow=TextOverflow.Ellipsis)
                        if(!compact)Text("${state.coreId} ${state.version}",style=MaterialTheme.typography.bodySmall,color=LocalTokens.current.muted,maxLines=1,overflow=TextOverflow.Ellipsis)
                        Text(stateSize(state.sizeBytes),style=MaterialTheme.typography.bodySmall,color=LocalTokens.current.muted)
                    }
                    if(compact)Row(horizontalArrangement=Arrangement.spacedBy(14.dp),verticalAlignment=Alignment.CenterVertically) {
                        preview(Modifier.width(86.dp).height(65.dp))
                        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(5.dp)){details()}
                    } else {preview(Modifier.fillMaxWidth().height(136.dp));details()}
                    if(mixedCompatibility)Text(if(canLoad(state))"${state.coreId} · ${state.version}" else "Requires its original core build",color=LocalTokens.current.muted,style=MaterialTheme.typography.bodySmall,maxLines=1,overflow=TextOverflow.Ellipsis)
                    FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                        ConsoleButton("Load",{onLoad(state)},enabled=loadEnabled && canLoad(state))
                        ConsoleButton("Manage",{action="manage" to state})
                    }
                }
            }
        }
    }
    action?.let {(kind,state)->
        if(kind=="manage") {
            ConsoleDialog(onDismissRequest={action=null},title={Text(state.title)},text={
                Column(verticalArrangement=Arrangement.spacedBy(10.dp)) {
                    Text("${state.coreId} ${state.version} · ${stateSize(state.sizeBytes)}",style=MaterialTheme.typography.bodySmall,color=LocalTokens.current.muted)
                    ActionStrip {
                        if(onSave!=null)ConsoleButton("Replace state",{action="replace" to state},compact=true)
                        ConsoleButton("Rename",{name=state.title;action="rename" to state},compact=true)
                        ConsoleButton("Delete",{action="delete" to state},compact=true)
                    }
                }
            },confirmButton={ConsoleButton("Close",{action=null})})
        }else {
        ConsoleDialog(onDismissRequest={action=null},title={Text(when(kind){"rename"->"Rename state";"delete"->"Delete state?";else->"Replace state?"})},text={
            if(kind=="rename")org.retros.console.theme.ConsoleTextField(name,{name=it.take(80)},label={Text("Name")},singleLine=true,modifier=Modifier.consoleTextNavigation())
            else Text(if(kind=="delete")"Remove “${state.title}”? Other states and in-game saves are kept." else "Replace “${state.title}” with the current game position?")
        },confirmButton={ConsoleButton(if(kind=="rename")"Save name" else if(kind=="delete")"Delete" else "Replace",{
            when(kind){"rename"->onRename(state,name);"delete"->onDelete(state);"replace"->onSave?.invoke(state.slot,state.title)}
            action=null
        },enabled=kind!="rename" || name.isNotBlank(),primary=true)},dismissButton={ConsoleButton("Cancel",{action=null})})
        }
    }
}

private fun stateSize(bytes: Long)=if(bytes>=1024*1024)String.format(java.util.Locale.getDefault(),"%.1f MB",bytes/(1024.0*1024)) else "${(bytes+1023)/1024} KB"

@Composable internal fun rememberGameSavedStates(gameId:String,revision:Int):List<SavedState> {
    val context=LocalContext.current
    var states by remember(gameId) {mutableStateOf<List<SavedState>>(emptyList())}
    var resumed by remember(gameId) {mutableIntStateOf(0)}
    val lifecycle=androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycle,gameId) {
        val observer=androidx.lifecycle.LifecycleEventObserver {_,event->if(event==androidx.lifecycle.Lifecycle.Event.ON_RESUME)resumed++}
        lifecycle.lifecycle.addObserver(observer);onDispose {lifecycle.lifecycle.removeObserver(observer)}
    }
    LaunchedEffect(gameId,revision,resumed) {states=withContext(Dispatchers.IO){StateGallery.list(java.io.File(context.filesDir,"native-saves"),gameId)}}
    return states
}

@Composable internal fun GameSavedStates(gameId:String,states:List<SavedState>,canLoad:(SavedState)->Boolean,
    onLoad:(SavedState)->Unit,notify:(String)->Unit,refresh:()->Unit) {
    val scope=rememberCoroutineScope()
    fun edit(action: ()->Unit) {
        if(org.retros.console.emulation.runtime.NativeLaunchSessions.activeGame(gameId)){notify("Use the running game's pause menu to manage its states.");return}
        scope.launch {runCatching {withContext(Dispatchers.IO){action()}}.onFailure {notify("The state could not be changed. Please try again.")};refresh()}
    }
    if(states.isNotEmpty())Panel(Modifier.fillMaxWidth()) {
        SavedStatesPanel(states,onLoad,{state->edit {StateGallery.delete(state)}},{state,title->edit {StateGallery.rename(state,title)}},
            canLoad=canLoad,compact=true)
    }
}
