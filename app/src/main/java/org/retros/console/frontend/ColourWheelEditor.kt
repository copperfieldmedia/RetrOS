@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package org.retros.console.frontend

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.retros.console.MainActivity
import org.retros.console.input.ControllerBindings
import org.retros.console.theme.ConsoleButton
import org.retros.console.theme.LocalTokens
import org.retros.console.theme.consoleFocusOutline
import org.retros.console.theme.hexColor
import kotlin.math.roundToInt

private class WheelSelection(initial: String) {
    var placed by mutableStateOf(WheelColour.fromHex(initial))
        private set
    var draft by mutableStateOf(placed)
    private var observed = initial
    private val pending = mutableListOf<String>()

    fun receive(stored: String) {
        if (observed == stored) return
        observed = stored
        val acknowledged = pending.indexOfLast { it == stored }
        if (acknowledged >= 0) pending.subList(0, acknowledged + 1).clear()
        else {
            pending.clear()
            placed = WheelColour.fromHex(stored)
            draft = placed
        }
    }

    fun place(next: WheelColour): Boolean {
        val hex = next.hex()
        val changed = hex != placed.hex()
        draft = next
        placed = next
        if (changed) pending.add(hex)
        return changed
    }
}

@Composable
internal fun ColourWheelEditor(
    colours: List<Pair<String, String>>,
    recent: List<String> = emptyList(),
    onApply: (Int, String) -> Unit
) {
    var selected by rememberSaveable { mutableIntStateOf(0) }
    val index = selected.coerceIn(colours.indices)
    val (label, stored) = colours[index]
    val requester = remember { FocusRequester() }
    val selection = remember(label) { WheelSelection(stored) }
    SideEffect { selection.receive(stored) }
    val applyColour: (WheelColour) -> Unit = { next ->
        if (selection.place(next)) onApply(index, next.hex())
    }
    val tokens = LocalTokens.current
    val config by ControllerBindings.config.collectAsState()
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (colours.size > 1) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            colours.forEachIndexed { n, (name, hex) ->
                ConsoleButton(name, { selected = n; requester.requestFocus() },
                    modifier = Modifier.semantics { this.selected = n == index },
                    primary = n == index, swatch = hexColor(hex), compact = true)
            }
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val wheel = @Composable {
                ColourWheelField(label, selection, requester, applyColour)
            }
            val details = @Composable {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(Modifier.size(30.dp).background(selection.draft.colour(), CircleShape).border(1.dp, tokens.muted, CircleShape))
                        Column {
                            Text(label, color = tokens.text, fontWeight = FontWeight.SemiBold)
                            Text("Brightness ${(selection.draft.brightness * 100).roundToInt()}%", color = tokens.muted, fontSize = 12.sp)
                        }
                    }
                    Text("Move the left stick. Press it or ${ControllerBindings.label(config.confirm)} to apply.\nD-pad ← → brightness · ↑ ↓ leave",
                        color = tokens.muted, fontSize = 12.sp, lineHeight = 17.sp)
                    Text("Touch the disc for colour or its outer ring for brightness.", color = tokens.muted, fontSize = 12.sp, lineHeight = 17.sp)
                    if (recent.isNotEmpty()) {
                        Text("Recent colours", color = tokens.text, fontWeight = FontWeight.Medium, fontSize = 12.sp)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            recent.forEachIndexed { n, hex -> RecentSwatch(n, hex) { applyColour(WheelColour.fromHex(hex)) } }
                        }
                    }
                }
            }
            if (maxWidth >= 390.dp) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(22.dp)) {
                    wheel()
                    Box(Modifier.weight(1f)) { details() }
                }
            } else Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { wheel(); details() }
        }
    }
}

@Composable
private fun RecentSwatch(index: Int, hex: String, apply: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val muted = LocalTokens.current.muted
    val description = remember(hex) { WheelColour.fromHex(hex).description() }
    Box(Modifier.size(34.dp).consoleFocusOutline(focused, CircleShape)
        .semantics { contentDescription = "Recent colour ${index + 1}"; stateDescription = description }
        .clickable(interactionSource = source, indication = null, role = Role.Button, onClick = apply),
        contentAlignment = Alignment.Center) {
        Box(Modifier.size(22.dp).background(hexColor(hex), CircleShape).border(1.dp, muted, CircleShape))
    }
}

private const val DISC = .75f
private const val RING = .91f

@Composable
private fun ColourWheelField(
    label: String, selection: WheelSelection, requester: FocusRequester, place: (WheelColour) -> Unit
) {
    val router = (LocalActivity.current as? MainActivity)?.colourWheelStick
    val focus = LocalFocusManager.current
    val input = LocalInputModeManager.current
    var focused by remember { mutableStateOf(false) }
    var drive by remember { mutableStateOf(Offset.Zero) }
    val listener = remember(input) { { velocity: Offset ->
        if (velocity != Offset.Zero && input.inputMode != InputMode.Keyboard) input.requestInputMode(InputMode.Keyboard)
        drive = velocity
    } }
    val commit by rememberUpdatedState(place)
    val tokens = LocalTokens.current
    val border = tokens.border
    val focusInk = tokens.focus
    DisposableEffect(router, focused) {
        if (focused) router?.bind(listener)
        onDispose { router?.unbind(listener) }
    }
    LaunchedEffect(focused, drive != Offset.Zero, label) {
        if (!focused || drive == Offset.Zero) return@LaunchedEffect
        var previous = withFrameNanos { it }
        while (drive != Offset.Zero) {
            withFrameNanos { now ->
                val dt = ((now - previous) / 1_000_000_000f).coerceIn(0f, .05f)
                previous = now
                val current = selection.draft
                selection.draft = current.position(current.point + drive * dt)
            }
        }
    }
    val modifier = Modifier.size(184.dp).focusRequester(requester)
        .onFocusChanged {
            if (focused && !it.isFocused) { drive = Offset.Zero; selection.draft = selection.placed }
            focused = it.isFocused
        }
        .onPreviewKeyEvent { event ->
            val current = selection.draft
            if (event.nativeKeyEvent.keyCode == android.view.KeyEvent.KEYCODE_BUTTON_THUMBL) {
                if (event.type == KeyEventType.KeyUp) commit(current)
                return@onPreviewKeyEvent true
            }
            when (event.key) {
                Key.DirectionLeft, Key.DirectionRight -> {
                    if (event.type == KeyEventType.KeyDown)
                        selection.draft = current.shade(current.brightness + if (event.key == Key.DirectionRight) .02f else -.02f)
                    true
                }
                Key.DirectionCenter, Key.Enter, Key.NumPadEnter, Key.Spacebar -> {
                    if (event.type == KeyEventType.KeyUp) commit(current)
                    true
                }
                Key.DirectionUp, Key.DirectionDown -> {
                    if (event.type == KeyEventType.KeyDown)
                        focus.moveFocus(if (event.key == Key.DirectionUp) FocusDirection.Up else FocusDirection.Down)
                    true
                }
                else -> false
            }
        }
        .semantics {
            contentDescription = "$label wheel"
            val current = selection.draft
            stateDescription = current.description()
            onClick("Apply colour") { commit(selection.draft); true }
            customActions = listOf(
                CustomAccessibilityAction("Next hue") {
                    commit(current.position(WheelColour.unitAt(current.hue + 15f) * current.saturation.coerceAtLeast(.15f))); true
                },
                CustomAccessibilityAction("More saturated") {
                    commit(current.position(WheelColour.unitAt(current.hue) * (current.saturation + .1f))); true
                },
                CustomAccessibilityAction("Less saturated") {
                    commit(current.position(WheelColour.unitAt(current.hue) * (current.saturation - .1f).coerceAtLeast(0f))); true
                },
                CustomAccessibilityAction("Brighter") { commit(current.shade(current.brightness + .05f)); true },
                CustomAccessibilityAction("Darker") { commit(current.shade(current.brightness - .05f)); true }
            )
        }.focusable()
        .pointerInput(label) {
            awaitEachGesture {
                val down = awaitFirstDown()
                val radius = minOf(size.width, size.height) / 2f
                val centre = Offset(size.width / 2f, size.height / 2f)
                val start = (down.position - centre) / radius
                if (start.getDistance() > 1f) return@awaitEachGesture
                val outer = start.getDistance() > (DISC + RING) / 2f
                var next = selection.draft
                fun move(position: Offset) {
                    val local = (position - centre) / radius
                    next = if (outer) next.shade(WheelColour.arcValue(local)) else next.position(local / DISC)
                    selection.draft = next
                }
                down.consume()
                move(down.position)
                while (true) {
                    val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id }
                    if (change == null || change.isConsumed) { selection.draft = selection.placed; break }
                    move(change.position)
                    change.consume()
                    if (!change.pressed) { commit(next); break }
                }
            }
        }
    val hasFocus by rememberUpdatedState(focused)
    Spacer(modifier.drawWithCache {
        val radius = size.minDimension / 2f
        val center = Offset(size.width / 2f, size.height / 2f)
        val disc = radius * DISC
        val ring = radius * RING
        val arcSize = Size(ring * 2, ring * 2)
        val corner = center - Offset(ring, ring)
        val spectrum = Brush.sweepGradient(listOf(Color.Red, Color.Yellow, Color.Green, Color.Cyan,
            Color.Blue, Color.Magenta, Color.Red), center)
        val white = Brush.radialGradient(listOf(Color.White, Color.White.copy(alpha = 0f)), center, disc)
        val width = 7.dp.toPx()
        val arc = Stroke(width, cap = StrokeCap.Round)
        val edge = Stroke(width + 2.dp.toPx(), cap = StrokeCap.Round)
        val ink = Color(0xff101720)
        // Tint the cached shade gradient with the current hue without allocating an off-screen layer.
        val shade = Brush.sweepGradient(0f to Color.Black, .75f to Color.Transparent, 1f to Color.Transparent, center = center)
        onDrawBehind {
            val colour = selection.draft
            val active = hasFocus
            drawCircle(spectrum, disc)
            drawCircle(white, disc)
            drawCircle(if (active) focusInk else border, disc, style = Stroke(if (active) 2.dp.toPx() else 1.dp.toPx()))
            rotate(WheelColour.ARC_START, center) {
                drawArc(border, 0f, WheelColour.ARC_SWEEP, false, corner, arcSize, style = edge)
                drawArc(colour.colour(1f), 0f, WheelColour.ARC_SWEEP, false, corner, arcSize, style = arc)
                drawArc(shade, 0f, WheelColour.ARC_SWEEP, false, corner, arcSize, style = arc)
            }
            val thumb = center + WheelColour.unitAt(WheelColour.ARC_START + colour.brightness * WheelColour.ARC_SWEEP) * ring
            drawCircle(ink, 6.dp.toPx(), thumb)
            drawCircle(Color.White, 4.5.dp.toPx(), thumb)
            drawCircle(colour.colour(), 2.8.dp.toPx(), thumb)
            val marker = center + colour.point * disc
            val markerRadius = if (active) 9.dp.toPx() else 6.dp.toPx()
            if (active) drawCircle(ink.copy(alpha = .32f), markerRadius + 4.dp.toPx(), marker)
            drawCircle(ink, markerRadius + 1.5.dp.toPx(), marker)
            drawCircle(Color.White, markerRadius, marker)
            drawCircle(colour.colour(), markerRadius - 2.3.dp.toPx(), marker)
        }
    })
}
