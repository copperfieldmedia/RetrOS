package org.retros.console.frontend

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import org.retros.console.theme.consoleFocusOutline
import org.retros.console.theme.LocalTokens
import kotlin.math.abs

/** A delayed settings echo must not rewind newer controller adjustments. */
private data class SliderDraft(val value: Float,val awaiting: List<Float> = emptyList()) {
    fun sent(next: Float)=SliderDraft(next,(awaiting+next).takeLast(128))
    fun received(next: Float,tolerance: Float): SliderDraft {
        val index=awaiting.indexOfFirst {abs(it-next)<=tolerance}
        if(index<0)return SliderDraft(next) // An external reset/preset, rather than our pending write.
        val remaining=awaiting.drop(index+1)
        return if(remaining.isEmpty())SliderDraft(next) else copy(awaiting=remaining)
    }
}

/** A centre detent can split two unequal numeric spans into equal halves of the track. */
internal class CentredSliderRange(private val range: ClosedFloatingPointRange<Float>, private val centre: Float) {
    init { require(centre > range.start && centre < range.endInclusive) }
    fun position(value: Float) = if (value <= centre) .5f * (value - range.start) / (centre - range.start)
        else .5f + .5f * (value - centre) / (range.endInclusive - centre)
    fun value(position: Float) = if (position <= .5f) range.start + 2f * position * (centre - range.start)
        else centre + (2f * position - 1f) * (range.endInclusive - centre)
}

/** Left/right adjust, up/down leave. Keep Material touch and accessibility range actions. */
@Composable fun ControllerSlider(
    title: String,value: Float,onChange: (Float)->Unit,range: ClosedFloatingPointRange<Float>,
    modifier: Modifier=Modifier,increment: Float=.01f,onFinished: (()->Unit)?=null,centre: Float?=null
) {
    require(increment.isFinite() && increment>0f)
    val interactions=remember {MutableInteractionSource()}
    val focused by interactions.collectIsFocusedAsState()
    val focus=LocalFocusManager.current
    val rtl=LocalLayoutDirection.current==LayoutDirection.Rtl
    var draft by remember {mutableStateOf(SliderDraft(value))}
    var lastExternal by remember {mutableFloatStateOf(value)}
    SideEffect {if(value!=lastExternal){lastExternal=value;draft=draft.received(value,(increment*.1f).coerceAtLeast(.000001f))}}
    var changed by remember {mutableStateOf(false)}
    val finish by rememberUpdatedState(onFinished)
    fun complete() {if(changed){changed=false;finish?.invoke()}}
    val track = remember(range,centre) { centre?.let { CentredSliderRange(range,it) } }
    val shown = if(focused)draft.value else value
    val detent = LocalTokens.current.muted
    Slider(track?.position(shown) ?: shown,{position->
        val next=track?.value(position) ?: position
        draft=SliderDraft(next);onChange(next)
    },valueRange=if(track==null)range else 0f..1f,interactionSource=interactions,onValueChangeFinished=onFinished,
        modifier=modifier.then(if (track == null) Modifier else Modifier.drawWithContent {
            drawContent()
            if (abs(track.position(shown) - .5f) * size.width > 12.dp.toPx())
                drawLine(detent, center - Offset(0f, 3.dp.toPx()), center + Offset(0f, 3.dp.toPx()), 2.dp.toPx())
        }).consoleFocusOutline(focused,RoundedCornerShape(10.dp))
            .onFocusChanged {if(!it.hasFocus){complete();draft=SliderDraft(draft.value)}}
            .onPreviewKeyEvent {event ->
                when(event.key) {
                    Key.DirectionLeft,Key.DirectionRight -> {
                        if(event.type==KeyEventType.KeyDown) {
                            val direction=if((event.key==Key.DirectionRight)!=rtl)1 else -1
                            val next=(draft.value+direction*increment).coerceIn(range.start,range.endInclusive)
                            if(next!=draft.value){draft=draft.sent(next);changed=true;onChange(next)}
                        } else if(event.type==KeyEventType.KeyUp)complete()
                        true
                    }
                    Key.DirectionUp,Key.DirectionDown -> {
                        if(event.type==KeyEventType.KeyDown) {
                            complete()
                            focus.moveFocus(if(event.key==Key.DirectionUp)FocusDirection.Up else FocusDirection.Down)
                        }
                        true
                    }
                    Key.DirectionCenter,Key.Enter,Key.NumPadEnter,Key.Spacebar -> true
                    else -> false
                }
            }.semantics {
                contentDescription=title
                if(track!=null) {
                    progressBarRangeInfo=ProgressBarRangeInfo(shown,range)
                    stateDescription="${kotlin.math.round(shown * 100).toInt()}%"
                    setProgress { next -> onChange(next.coerceIn(range));true }
                }
            })
}
