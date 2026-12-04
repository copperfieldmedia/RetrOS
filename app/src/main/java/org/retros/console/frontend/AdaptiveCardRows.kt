package org.retros.console.frontend

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Cards keep controller reading order. Each row takes the height of its tallest item. */
internal fun <T> androidx.compose.foundation.lazy.LazyListScope.cardRows(
    entries:List<T>,width:Dp,minimumWidth:Dp,spacing:Dp,section:String,
    keyOf:(T)->String,card:@Composable (T)->Unit
) {
    if(entries.isEmpty())return
    val columns=((width+spacing)/(minimumWidth+spacing)).toInt().coerceAtLeast(1)
    val count=(entries.size+columns-1)/columns
    var start=0
    repeat(count){index->
        val size=entries.size/count+if(index<entries.size%count)1 else 0
        val row=entries.subList(start,start+size)
        start+=size
        item(key="$section:${keyOf(row.first())}",contentType=section) {
            val rowWidth=if(row.size==1 && columns>1)(width-spacing*(columns-1))/columns else width
            val placement=if(org.retros.console.theme.LocalMotion.current.animated)Modifier.animateItem(fadeInSpec=null,fadeOutSpec=null) else Modifier
            Row(placement.width(rowWidth).height(IntrinsicSize.Min),horizontalArrangement=Arrangement.spacedBy(spacing)) {
                for(entry in row)key(keyOf(entry)){
                    Box(Modifier.weight(1f).fillMaxHeight(),propagateMinConstraints=true){card(entry)}
                }
            }
        }
    }
}

@Composable internal fun <T> AdaptiveCardRows(
    entries:List<T>,minimumWidth:Dp,spacing:Dp,keyOf:(T)->String,
    empty:@Composable ()->Unit={},card:@Composable (T)->Unit
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val width=(maxWidth-6.dp).coerceAtLeast(1.dp)
        PageLazyColumn(verticalArrangement=Arrangement.spacedBy(spacing),contentPadding=PaddingValues(3.dp)) {
            if(entries.isEmpty())item {empty()}
            cardRows(entries,width,minimumWidth,spacing,"cards",keyOf,card)
        }
    }
}
