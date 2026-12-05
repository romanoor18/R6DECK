package com.retrohome.launcher

import android.view.KeyEvent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlin.math.cos
import kotlin.math.sin

/**
 * Buttons that only light up on this page (A and the D-pad still work the settings on the right,
 * SELECT / MENU still opens the side menu like everywhere else — it lights up too).
 */
private val TEST_ONLY_KEYS = setOf(
    KeyEvent.KEYCODE_BUTTON_X, KeyEvent.KEYCODE_BUTTON_Y,
    KeyEvent.KEYCODE_BUTTON_L1, KeyEvent.KEYCODE_BUTTON_R1, KeyEvent.KEYCODE_BUTTON_L2, KeyEvent.KEYCODE_BUTTON_R2,
    KeyEvent.KEYCODE_BUTTON_START,
    KeyEvent.KEYCODE_BUTTON_THUMBL, KeyEvent.KEYCODE_BUTTON_THUMBR, KeyEvent.KEYCODE_BUTTON_MODE,
)

/** Which stick the custom colour applies to. */
private enum class LightTarget(val label: String) { BOTH("Both sticks"), LEFT("Left"), RIGHT("Right") }

/**
 * Controller page: your RP6 drawn live (every button, both sticks with their circularity trace,
 * the analog triggers — the rings round the sticks glow in the stick lights' real colours), and the
 * settings beside it: button layout, what the stick lights follow, your own colour for each stick
 * (hue & saturation sliders, presets) and their brightness. Everything applies the moment you pick it.
 */
@OptIn(ExperimentalLayoutApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun ControllerScreen(
    lightMode: LightMode,
    lightColor: Color,
    lightLevel: Float,
    left: Color?,
    right: Color?,
    helper: Boolean,
    onLightMode: (LightMode) -> Unit,
    onLightColor: (Color) -> Unit,
    onLightLevel: (Float) -> Unit,
    /** Switch the RP6's Controller style (0 XBox, 1 Retro); calls back when done. */
    onSetStyle: (Int, (Boolean) -> Unit) -> Unit,
    onBack: () -> Unit,
    lightColorRight: Color = lightColor,
    split: Boolean = false,
    onLightColorRight: (Color) -> Unit = {},
    onSplit: (Boolean) -> Unit = {},
) {
    val style = rememberPadStyle()
    // While the page is on screen the sticks only draw (they don't move the selection). Only while
    // it's really in front: the moment R6DECK goes to the background everything works normally again.
    val lifecycleOwner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        fun testing(on: Boolean) { Pad.testing = on; Pad.held.clear() }
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
            when (e) {
                androidx.lifecycle.Lifecycle.Event.ON_RESUME -> testing(true)
                androidx.lifecycle.Lifecycle.Event.ON_PAUSE -> testing(false)
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs); testing(false) }
    }
    // Focus the current layout choice — also when opened by touch (leave touch mode first)
    val first = remember { FocusRequester() }
    var pageFocused by remember { mutableStateOf(false) }
    val rootView = androidx.compose.ui.platform.LocalView.current
    LaunchedEffect(pageFocused) {
        if (pageFocused) return@LaunchedEffect
        repeat(5) { attempt ->
            delay(if (attempt == 0) 120L else 180L)
            if (pageFocused) return@LaunchedEffect
            rootView.isFocusableInTouchMode = true
            if (!rootView.hasFocus()) rootView.requestFocusFromTouch()
            runCatching { first.requestFocus() }
        }
    }
    // B goes back on release, only for a press that started here
    var bDownHere by remember { mutableStateOf(false) }
    // Last button pressed (shown on the RP6's "screen")
    var lastKey by remember { mutableStateOf<String?>(null) }

    Column(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF11141B), Palette.Bg)))
            .onPreviewKeyEvent { e ->
                val kc = e.nativeKeyEvent.keyCode
                if (e.type == KeyEventType.KeyDown) keyName(kc, style)?.let { lastKey = it }
                when {
                    kc == KeyEvent.KEYCODE_BUTTON_B -> {
                        if (e.type == KeyEventType.KeyDown) bDownHere = true
                        else if (e.type == KeyEventType.KeyUp && bDownHere) { bDownHere = false; onBack() }
                        true
                    }
                    else -> kc in TEST_ONLY_KEYS
                }
            }
            .onFocusChanged { pageFocused = it.hasFocus }
            .focusProperties { enter = { first } }
            .focusGroup()
            .padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 10.dp),
    ) {
        // ---------- Header ----------
        Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .focusProperties { canFocus = false }
                    .clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null, onClick = onBack)
                    .background(Color.White.copy(alpha = 0.08f)),
                contentAlignment = Alignment.Center,
            ) { AppIcon(Ic.Back, size = 19.dp) }
            Spacer(Modifier.width(12.dp))
            Box(
                Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)).background(Brush.linearGradient(listOf(Palette.Accent, Palette.Accent.copy(alpha = .55f)))),
                contentAlignment = Alignment.Center,
            ) { AppIcon(Ic.Gamepad, size = 19.dp, tint = Color.White) }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("Controller", color = Palette.Text, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.4).sp)
                Text("Press anything to test it · roll the sticks round the edge", color = Palette.TextDim, fontSize = 10.5.sp, maxLines = 1)
            }
            Row(
                Modifier.background(Color.White.copy(alpha = 0.06f), PillShape).padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(7.dp).background(Palette.Green, CircleShape))
                Spacer(Modifier.width(7.dp))
                Text(Pad.deviceName.ifEmpty { "Retroid Pocket controls" }, color = Palette.Text, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
        }
        Spacer(Modifier.height(10.dp))

        Row(Modifier.fillMaxWidth().weight(1f)) {
            // ---------- Your RP6, live ----------
            Rp6View(style, left, right, lastKey, Modifier.weight(1f).fillMaxHeight())
            Spacer(Modifier.width(14.dp))

            // ---------- Settings ----------
            // Scrolls with the D-pad; the selected item always keeps clear of the edges
            @OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides KeepClearOfEdges) {
            Column(
                Modifier
                    .width(318.dp)
                    .fillMaxHeight()
                    .fadeEdges(top = 0.05f, bottom = 0.08f)
                    .verticalScroll(rememberScrollState())
                    .padding(top = 2.dp, bottom = 40.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // Button layout (the RP6's real Controller style)
                Card(Ic.Gamepad, "Button layout") {
                    val mode = rememberRetroidStyleMode()
                    var switchingTo by remember { mutableStateOf<Int?>(null) }
                    Segmented(
                        options = listOf("XBox", "Retro"),
                        selected = (switchingTo ?: mode).coerceIn(0, 1),
                        busy = switchingTo,
                        firstFocus = first,
                    ) { m ->
                        if (switchingTo != null || mode == m) return@Segmented
                        Sfx.play(Sfx.S.TAB)
                        switchingTo = m
                        onSetStyle(m) { switchingTo = null }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        MiniFace(style, Modifier.size(34.dp))
                        Spacer(Modifier.width(10.dp))
                        Text(
                            when {
                                switchingTo != null -> "Switching…"
                                Pad.external != null -> "External controller: ${Pad.deviceName}"
                                mode == 2 -> "Built-in controls are disconnected"
                                style == PadStyle.RETRO -> "Retro (Nintendo): A right · B bottom · X top · Y left"
                                else -> "XBox: A bottom · B right · X left · Y top"
                            },
                            color = Palette.TextDim, fontSize = 10.5.sp, lineHeight = 14.sp,
                        )
                    }
                }

                // Stick lights
                Card(Ic.Light, "Stick lights", trailing = {
                    LightDot("L", left); Spacer(Modifier.width(5.dp)); LightDot("R", right)
                }) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        LightMode.entries.forEach { m ->
                            PageChip(m.label, selected = m == lightMode) { if (m != lightMode) onLightMode(m) }
                        }
                    }
                    Spacer(Modifier.height(7.dp))
                    Text(lightMode.hint, color = Palette.TextDim, fontSize = 10.5.sp, lineHeight = 14.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }

                // Your own colour
                val custom = lightMode == LightMode.CUSTOM
                Card(Ic.Image, "Your colour", dim = !custom) {
                    var target by remember { mutableStateOf(if (split) LightTarget.LEFT else LightTarget.BOTH) }
                    Segmented(
                        options = LightTarget.entries.map { it.label },
                        selected = target.ordinal,
                    ) { i ->
                        val t = LightTarget.entries[i]
                        if (t == target) return@Segmented
                        Sfx.play(Sfx.S.TAB)
                        target = t
                        // Both → one colour again; Left / Right → each stick keeps its own
                        if (t == LightTarget.BOTH) { onSplit(false); onLightColorRight(lightColor) }
                        else if (!split) { onSplit(true); onLightColorRight(lightColor) }
                        if (!custom) onLightMode(LightMode.CUSTOM)
                    }
                    Spacer(Modifier.height(10.dp))
                    val editing = if (target == LightTarget.RIGHT) lightColorRight else lightColor
                    fun set(c: Color) {
                        when (target) {
                            LightTarget.BOTH -> { onLightColor(c); if (split) onLightColorRight(c) }
                            LightTarget.LEFT -> onLightColor(c)
                            LightTarget.RIGHT -> onLightColorRight(c)
                        }
                        if (!custom) onLightMode(LightMode.CUSTOM)
                    }
                    ColorPicker(editing, key = target.ordinal) { set(it) }
                    Spacer(Modifier.height(9.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        LIGHT_SWATCHES.forEach { c ->
                            PageSwatch(c, selected = custom && c.toArgb() == editing.toArgb()) { Sfx.play(Sfx.S.NAV); set(c) }
                        }
                    }
                }

                // Brightness
                val lit = lightMode != LightMode.SYSTEM && lightMode != LightMode.OFF
                Card(Ic.Bolt, "Brightness", dim = !lit) {
                    ValueSlider(
                        fraction = ((lightLevel - 0.1f) / 0.9f).coerceIn(0f, 1f),
                        valueText = "${(lightLevel * 100).toInt()}%",
                        track = Brush.horizontalGradient(listOf(Color.White.copy(alpha = .08f), (left ?: Palette.Accent))),
                        thumb = left ?: Palette.Accent,
                        steps = 18,
                    ) { f -> onLightLevel((0.1f + 0.9f * f).let { (it * 20).toInt() / 20f }.coerceIn(0.1f, 1f)) }
                }

                if (!helper) Text(
                    "The stick lights need the R6DECK Perf Helper (the same companion app as the performance mode).",
                    color = Palette.Gold, fontSize = 10.5.sp, lineHeight = 14.sp,
                )
            }
            }
        }
    }
}

// =====================================================================
// Settings pieces
// =====================================================================

/** A settings card: icon + title, optional things on the right, content below. */
@Composable
private fun Card(icon: Ic, title: String, dim: Boolean = false, trailing: (@Composable () -> Unit)? = null, content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Brush.verticalGradient(listOf(Color.White.copy(alpha = .065f), Color.White.copy(alpha = .03f))))
            .border(1.dp, Color.White.copy(alpha = .07f), RoundedCornerShape(16.dp))
            .padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AppIcon(icon, size = 14.dp, tint = Palette.Accent)
            Spacer(Modifier.width(7.dp))
            Text(title.uppercase(), color = Palette.TextDim, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.2.sp, modifier = Modifier.weight(1f))
            trailing?.invoke()
        }
        Spacer(Modifier.height(9.dp))
        Box(Modifier.graphicsLayer { alpha = if (dim) .55f else 1f }) { Column { content() } }
    }
}

/**
 * Two or three options in one pill, the chosen one under a white "thumb" that slides across.
 * Each option is its own button (A / tap); [busy] shows "…" on the one being applied.
 */
@Composable
private fun Segmented(options: List<String>, selected: Int, busy: Int? = null, firstFocus: FocusRequester? = null, onSelect: (Int) -> Unit) {
    BoxWithConstraints(
        Modifier.fillMaxWidth().height(34.dp).clip(PillShape).background(Color.White.copy(alpha = .07f)).padding(3.dp),
    ) {
        val w = maxWidth / options.size
        val x by animateDpAsState(w * selected, spring(dampingRatio = .8f, stiffness = 420f), label = "seg")
        Box(Modifier.offset(x = x).width(w).fillMaxHeight().clip(PillShape).background(Color.White))
        Row(Modifier.fillMaxSize()) {
            options.forEachIndexed { i, s ->
                val on = i == selected
                val col by animateColorAsState(if (on) Color.Black else Palette.Text, tween(Motion.FAST), label = "segText")
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .then(if (on && firstFocus != null) Modifier.focusRequester(firstFocus) else Modifier)
                        .tvClickable(PillShape, 1.03f) { onSelect(i) },
                    contentAlignment = Alignment.Center,
                ) { Text(if (busy == i) "$s…" else s, color = col, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1) }
            }
        }
    }
}

/**
 * Any colour: a hue strip and a saturation strip (D-pad ← → or drag), with the colour and its code.
 * [key] restarts the sliders from [color] (e.g. switching between the left and the right stick).
 */
@Composable
private fun ColorPicker(color: Color, key: Int, onColor: (Color) -> Unit) {
    val hsv = remember(key) { FloatArray(3).also { android.graphics.Color.colorToHSV(color.toArgb(), it) } }
    var hue by remember(key) { mutableFloatStateOf(hsv[0]) }
    var sat by remember(key) { mutableFloatStateOf(hsv[1]) }
    // A preset picked elsewhere moves the sliders too
    LaunchedEffect(color.toArgb()) {
        val now = FloatArray(3).also { android.graphics.Color.colorToHSV(color.toArgb(), it) }
        val mine = Color(android.graphics.Color.HSVToColor(floatArrayOf(hue, sat, 1f)))
        if (mine.toArgb() != color.toArgb()) { if (now[1] > 0.02f) hue = now[0]; sat = now[1] }
    }
    fun emit() = onColor(Color(android.graphics.Color.HSVToColor(floatArrayOf(hue, sat, 1f))))
    val pure = Color(android.graphics.Color.HSVToColor(floatArrayOf(hue, 1f, 1f)))
    val now = Color(android.graphics.Color.HSVToColor(floatArrayOf(hue, sat, 1f)))
    Row(verticalAlignment = Alignment.CenterVertically) {
        // The colour, glowing like the LED
        Box(
            Modifier.size(46.dp).drawBehind {
                drawCircle(now.copy(alpha = .25f), radius = size.minDimension / 2f)
                drawCircle(now, radius = size.minDimension / 2f * .62f)
                drawCircle(Color.White.copy(alpha = .5f), radius = size.minDimension / 2f * .62f, style = Stroke(1.5.dp.toPx()))
            },
        )
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            ValueSlider(
                fraction = hue / 360f, valueText = "Hue",
                track = Brush.horizontalGradient(HUES), thumb = pure, steps = 72, compact = true,
            ) { f -> hue = (f * 360f).coerceIn(0f, 359.9f); emit() }
            Spacer(Modifier.height(8.dp))
            ValueSlider(
                fraction = sat, valueText = "Saturation",
                track = Brush.horizontalGradient(listOf(Color.White, pure)), thumb = now, steps = 20, compact = true,
            ) { f -> sat = f; emit() }
        }
    }
    Spacer(Modifier.height(5.dp))
    Text(
        String.format("#%06X", now.toArgb() and 0xFFFFFF),
        color = Palette.TextFaint, fontSize = 10.sp, fontFamily = FontFamily.Monospace,
    )
}

private val HUES = listOf(
    Color(0xFFFF0000), Color(0xFFFFFF00), Color(0xFF00FF00), Color(0xFF00FFFF),
    Color(0xFF0000FF), Color(0xFFFF00FF), Color(0xFFFF0000),
)

/**
 * A slider you can work with the D-pad (← → move it; hold to go faster; ↑ ↓ leave it) or by
 * dragging / tapping the track. [steps] = how many D-pad presses from one end to the other.
 */
@Composable
private fun ValueSlider(
    fraction: Float, valueText: String, track: Brush, thumb: Color, steps: Int,
    compact: Boolean = false, onChange: (Float) -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    var widthPx by remember { mutableIntStateOf(1) }
    val ring by animateColorAsState(if (focused) Color.White else Color.Transparent, tween(Motion.FAST), label = "slider")
    Column {
        if (!compact) Row {
            Spacer(Modifier.weight(1f))
            Text(valueText, color = Palette.Text, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
        }
        if (!compact) Spacer(Modifier.height(5.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .height(if (compact) 18.dp else 22.dp)
                .onFocusChanged { if (it.isFocused && !focused) Sfx.onFocusMoved(); focused = it.isFocused }
                .onPreviewKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    val dir = when (e.nativeKeyEvent.keyCode) {
                        KeyEvent.KEYCODE_DPAD_LEFT -> -1; KeyEvent.KEYCODE_DPAD_RIGHT -> 1; else -> 0
                    }
                    if (dir == 0) return@onPreviewKeyEvent false
                    val fast = if (e.nativeKeyEvent.repeatCount > 4) 3 else 1
                    val next = (fraction + dir * fast / steps.toFloat()).coerceIn(0f, 1f)
                    if (next != fraction) { Sfx.play(Sfx.S.NAV); onChange(next) }
                    true
                }
                .focusable()
                .pointerInput(Unit) {
                    detectTapGestures { o -> onChange((o.x / widthPx).coerceIn(0f, 1f)) }
                }
                .pointerInput(Unit) {
                    detectHorizontalDragGestures { change, _ -> onChange((change.position.x / widthPx).coerceIn(0f, 1f)) }
                }
                .drawBehind {
                    widthPx = size.width.toInt().coerceAtLeast(1)
                    val h = size.height * .46f
                    val top = (size.height - h) / 2f
                    drawRoundRect(track, topLeft = Offset(0f, top), size = Size(size.width, h), cornerRadius = CornerRadius(h / 2f))
                    drawRoundRect(ring, topLeft = Offset(-3.dp.toPx(), top - 3.dp.toPx()), size = Size(size.width + 6.dp.toPx(), h + 6.dp.toPx()), cornerRadius = CornerRadius(h / 2f + 3.dp.toPx()), style = Stroke(1.5.dp.toPx()))
                    val r = size.height / 2f
                    val cx = (r + (size.width - 2 * r) * fraction)
                    drawCircle(Color.Black.copy(alpha = .35f), radius = r + 1.dp.toPx(), center = Offset(cx, size.height / 2f + 1.dp.toPx()))
                    drawCircle(Color.White, radius = r, center = Offset(cx, size.height / 2f))
                    drawCircle(thumb, radius = r * .62f, center = Offset(cx, size.height / 2f))
                },
        )
        if (compact) {
            Spacer(Modifier.height(2.dp))
            Text(valueText, color = Palette.TextFaint, fontSize = 9.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun PageChip(text: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val bg by animateColorAsState(if (selected) Color.White else Color.White.copy(alpha = 0.08f), tween(Motion.FAST), label = "pageChip")
    Text(
        text, color = if (selected) Color.Black else Palette.Text, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, maxLines = 1,
        modifier = modifier
            .tvClickable(PillShape, 1.06f, onClick = onClick)
            .background(bg)
            .padding(horizontal = 11.dp, vertical = 6.dp),
    )
}

@Composable
private fun PageSwatch(c: Color, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .size(22.dp)
            .tvClickable(CircleShape, 1.2f, onClick = onClick)
            .background(c)
            .border(if (selected) 2.5.dp else 0.dp, if (selected) Color.White else Color.Transparent, CircleShape),
    )
}

/** One stick light as it glows now (a dim ring when off / left to Retroid). */
@Composable
private fun LightDot(label: String, c: Color?) {
    val shown by animateColorAsState(c ?: Color.White.copy(alpha = 0.12f), tween(Motion.MEDIUM), label = "light$label")
    Box(
        Modifier.size(20.dp).background(shown, CircleShape).border(1.5.dp, Color.White.copy(alpha = 0.25f), CircleShape),
        contentAlignment = Alignment.Center,
    ) { Text(label, color = if (c != null) Color.Black.copy(alpha = 0.7f) else Palette.TextDim, fontSize = 8.sp, fontWeight = FontWeight.ExtraBold) }
}

/** The four face buttons as dots, A highlighted where it sits in this layout. */
@Composable
private fun MiniFace(style: PadStyle, modifier: Modifier) {
    Box(modifier) {
        listOf("A", "B", "X", "Y").forEach { b ->
            val align = when (spotOf(b, style)) {
                Spot.TOP -> Alignment.TopCenter; Spot.BOTTOM -> Alignment.BottomCenter
                Spot.LEFT -> Alignment.CenterStart; Spot.RIGHT -> Alignment.CenterEnd
            }
            Box(
                Modifier.align(align).size(12.dp).background(if (b == "A") Palette.Accent else Color.White.copy(alpha = .14f), CircleShape),
                contentAlignment = Alignment.Center,
            ) { Text(b, color = Color.White, fontSize = 6.5.sp, fontWeight = FontWeight.ExtraBold) }
        }
    }
}

// =====================================================================
// The RP6, live
// =====================================================================

private fun held(vararg codes: Int) = codes.any { Pad.held[it] == true }

/** Name of a button for the "last pressed" readout. */
private fun keyName(kc: Int, style: PadStyle): String? = when (kc) {
    KeyEvent.KEYCODE_BUTTON_A -> "A"; KeyEvent.KEYCODE_BUTTON_B -> "B"
    KeyEvent.KEYCODE_BUTTON_X -> "X"; KeyEvent.KEYCODE_BUTTON_Y -> "Y"
    KeyEvent.KEYCODE_BUTTON_L1 -> if (style == PadStyle.RETRO) "L" else "LB"
    KeyEvent.KEYCODE_BUTTON_R1 -> if (style == PadStyle.RETRO) "R" else "RB"
    KeyEvent.KEYCODE_BUTTON_L2 -> "L2"; KeyEvent.KEYCODE_BUTTON_R2 -> "R2"
    KeyEvent.KEYCODE_BUTTON_THUMBL -> "L3"; KeyEvent.KEYCODE_BUTTON_THUMBR -> "R3"
    KeyEvent.KEYCODE_BUTTON_START -> "START"; KeyEvent.KEYCODE_BUTTON_SELECT, KeyEvent.KEYCODE_MENU -> "SELECT"
    KeyEvent.KEYCODE_DPAD_UP -> "↑"; KeyEvent.KEYCODE_DPAD_DOWN -> "↓"
    KeyEvent.KEYCODE_DPAD_LEFT -> "←"; KeyEvent.KEYCODE_DPAD_RIGHT -> "→"
    KeyEvent.KEYCODE_BUTTON_MODE -> "HOME"
    else -> null
}

private val KeyIdle = Color.White.copy(alpha = 0.10f)
private val KeyLine = Color.White.copy(alpha = 0.22f)

/**
 * The handheld drawn front-on: body, the screen in the middle (live readouts), left stick above the
 * D-pad, face buttons above the right stick, shoulders and analog triggers on top. The rings round
 * the sticks glow in the lights' real colours. Everything reads the live input while drawing, so
 * moving a stick only repaints.
 */
@Composable
private fun Rp6View(style: PadStyle, left: Color?, right: Color?, lastKey: String?, modifier: Modifier) {
    BoxWithConstraints(modifier) {
        val w = maxWidth
        val h = maxHeight
        val shoulderH = 30.dp
        val bodyH = (h - shoulderH - 4.dp).coerceAtMost(w * 0.62f)
        val bodyTop = shoulderH
        val side = (w - w * 0.44f) / 2f          // each grip zone's width
        val screenW = w * 0.44f

        // Shoulders & triggers on top (L2 · L1 … R1 · R2)
        Row(Modifier.fillMaxWidth().height(shoulderH).padding(horizontal = 18.dp), verticalAlignment = Alignment.Bottom) {
            TriggerBar("L2", left = true, value = { Pad.lt }, key = KeyEvent.KEYCODE_BUTTON_L2)
            Spacer(Modifier.width(6.dp))
            Shoulder(if (style == PadStyle.RETRO) "L" else if (style == PadStyle.PLAYSTATION) "L1" else "LB", KeyEvent.KEYCODE_BUTTON_L1)
            Spacer(Modifier.weight(1f))
            Shoulder(if (style == PadStyle.RETRO) "R" else if (style == PadStyle.PLAYSTATION) "R1" else "RB", KeyEvent.KEYCODE_BUTTON_R1)
            Spacer(Modifier.width(6.dp))
            TriggerBar("R2", left = false, value = { Pad.rt }, key = KeyEvent.KEYCODE_BUTTON_R2)
        }

        // Body
        Canvas(Modifier.offset(y = bodyTop).fillMaxWidth().height(bodyH)) {
            val r = 30.dp.toPx()
            drawRoundRect(
                Brush.verticalGradient(listOf(Color(0xFF2B303B), Color(0xFF191D25), Color(0xFF14171E))),
                cornerRadius = CornerRadius(r),
            )
            // Soft top highlight + edge
            drawRoundRect(
                Brush.verticalGradient(listOf(Color.White.copy(alpha = .10f), Color.Transparent), endY = size.height * .4f),
                cornerRadius = CornerRadius(r),
            )
            drawRoundRect(Color.White.copy(alpha = .09f), cornerRadius = CornerRadius(r), style = Stroke(1.dp.toPx()))
        }

        // Screen (middle) with the live readouts
        Box(
            Modifier
                .offset(x = side, y = bodyTop + 14.dp)
                .width(screenW)
                .height(bodyH - 28.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Brush.verticalGradient(listOf(Color(0xFF07090D), Color(0xFF0B0E14))))
                .border(1.dp, Color.White.copy(alpha = .06f), RoundedCornerShape(12.dp))
                .padding(10.dp),
        ) {
            ScreenReadout(lastKey)
        }

        // Left grip: stick (with its light ring) above the D-pad
        val stick = (side - 22.dp).coerceIn(70.dp, 108.dp)
        Column(
            Modifier.offset(y = bodyTop + 10.dp).width(side).height(bodyH - 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            StickView(left = true, light = left, dim = stick)
            Spacer(Modifier.weight(1f))
            DpadView(Modifier.size((side * .5f).coerceIn(58.dp, 80.dp)))
            Spacer(Modifier.height(8.dp))
            SmallKey("SELECT", KeyEvent.KEYCODE_BUTTON_SELECT, KeyEvent.KEYCODE_MENU)
        }
        // Right grip: face buttons above the stick
        Column(
            Modifier.offset(x = side + screenW, y = bodyTop + 10.dp).width(side).height(bodyH - 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            FaceButtons(style, Modifier.size((side * .56f).coerceIn(70.dp, 92.dp)))
            Spacer(Modifier.weight(1f))
            StickView(left = false, light = right, dim = stick)
            Spacer(Modifier.height(4.dp))
            SmallKey("START", KeyEvent.KEYCODE_BUTTON_START)
        }
    }
}

/** On the RP6's screen: what you pressed last, the sticks' numbers and their circularity. */
@Composable
private fun ScreenReadout(lastKey: String?) {
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("LIVE INPUT", color = Palette.TextFaint, fontSize = 8.5.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.5.sp)
        Spacer(Modifier.weight(1f))
        val anyHeld = Pad.held.any { it.value }
        Text(
            lastKey ?: "—",
            color = if (anyHeld) Palette.Accent else Color.White, fontSize = 34.sp, fontWeight = FontWeight.ExtraBold,
            maxLines = 1,
        )
        Text(if (lastKey == null) "Press a button" else "Last pressed", color = Palette.TextDim, fontSize = 9.5.sp)
        Spacer(Modifier.weight(1f))
        Row(Modifier.fillMaxWidth()) {
            StickNumbers("L", left = true, modifier = Modifier.weight(1f))
            StickNumbers("R", left = false, modifier = Modifier.weight(1f))
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "Reset stick test",
            color = Palette.Text, fontSize = 10.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
            modifier = Modifier
                .tvClickable(PillShape, 1.05f) { Sfx.play(Sfx.S.NAV); Pad.resetCircularity() }
                .background(Color.White.copy(alpha = .08f))
                .padding(horizontal = 12.dp, vertical = 5.dp),
        )
    }
}

@Composable
private fun StickNumbers(label: String, left: Boolean, modifier: Modifier) {
    val x = if (left) Pad.lx else Pad.rx
    val y = if (left) Pad.ly else Pad.ry
    @Suppress("UNUSED_VARIABLE") val v = Pad.envVersion
    val env = if (left) Pad.envL else Pad.envR
    val err = Pad.circularityError(env)
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            String.format(java.util.Locale.US, "%s  %+.2f  %+.2f", label, x, y),
            color = Palette.TextDim, fontSize = 9.sp, fontFamily = FontFamily.Monospace, maxLines = 1,
        )
        val (text, color) = when {
            err != null -> "${String.format(java.util.Locale.US, "%.1f", err)}% error" to when {
                err < 5f -> Palette.Green; err < 10f -> Palette.Gold; else -> Color(0xFFFF4D6D)
            }
            Pad.coverage(env) > 0f -> "${(Pad.coverage(env) * 100).toInt()}% traced" to Palette.TextDim
            else -> "roll the edge" to Palette.TextFaint
        }
        Text(text, color = color, fontSize = 9.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

@Composable
private fun TriggerBar(label: String, left: Boolean, value: () -> Float, key: Int) {
    Box(
        Modifier
            .size(width = 82.dp, height = 20.dp)
            .drawBehind {
                val v = maxOf(value(), if (held(key)) 1f else 0f).coerceIn(0f, 1f)
                val r = CornerRadius(8.dp.toPx(), 8.dp.toPx())
                drawRoundRect(KeyIdle, cornerRadius = r)
                if (v > 0.005f) {
                    val w = size.width * v
                    drawRoundRect(Palette.Accent, topLeft = Offset(if (left) 0f else size.width - w, 0f), size = Size(w, size.height), cornerRadius = r)
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        val pct = (maxOf(value(), if (held(key)) 1f else 0f) * 100).toInt()
        Text("$label $pct%", color = Color.White, fontSize = 9.5.sp, fontWeight = FontWeight.ExtraBold, fontFamily = FontFamily.Monospace)
    }
}

@Composable
private fun Shoulder(label: String, key: Int) {
    val on = held(key)
    val bg by animateColorAsState(if (on) Palette.Accent else KeyIdle, tween(70), label = "sh")
    Box(
        Modifier.size(width = 60.dp, height = 24.dp).background(bg, RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp, bottomStart = 4.dp, bottomEnd = 4.dp)),
        contentAlignment = Alignment.Center,
    ) { Text(label, color = Color.White, fontSize = 10.5.sp, fontWeight = FontWeight.ExtraBold) }
}

@Composable
private fun SmallKey(label: String, vararg keys: Int) {
    val on = held(*keys)
    Box(
        Modifier.size(width = 54.dp, height = 18.dp).background(if (on) Palette.Accent else KeyIdle, RoundedCornerShape(9.dp)),
        contentAlignment = Alignment.Center,
    ) { Text(label, color = Color.White, fontSize = 8.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.6.sp) }
}

/** Face buttons where they really sit for the layout in use, lit while pressed. */
@Composable
private fun FaceButtons(style: PadStyle, modifier: Modifier) {
    val codes = mapOf(
        "A" to KeyEvent.KEYCODE_BUTTON_A, "B" to KeyEvent.KEYCODE_BUTTON_B,
        "X" to KeyEvent.KEYCODE_BUTTON_X, "Y" to KeyEvent.KEYCODE_BUTTON_Y,
    )
    val shown = if (style == PadStyle.PLAYSTATION) mapOf("A" to "✕", "B" to "○", "X" to "□", "Y" to "△") else codes.keys.associateWith { it }
    BoxWithConstraints(modifier) {
        val d = maxWidth * .36f
        codes.forEach { (label, code) ->
            val on = held(code)
            val bg by animateColorAsState(if (on) Palette.Accent else Color(0xFF242934), tween(70), label = "face$label")
            val align = when (spotOf(label, style)) {
                Spot.TOP -> Alignment.TopCenter
                Spot.BOTTOM -> Alignment.BottomCenter
                Spot.LEFT -> Alignment.CenterStart
                Spot.RIGHT -> Alignment.CenterEnd
            }
            Box(
                Modifier
                    .align(align)
                    .size(d)
                    .graphicsLayer { val s = if (on) .92f else 1f; scaleX = s; scaleY = s }
                    .background(bg, CircleShape)
                    .border(1.dp, if (on) Color.White.copy(alpha = 0.6f) else KeyLine, CircleShape),
                contentAlignment = Alignment.Center,
            ) { Text(shown.getValue(label), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold) }
        }
    }
}

@Composable
private fun DpadView(modifier: Modifier) {
    Canvas(modifier) {
        val up = Pad.hatY < 0 || held(KeyEvent.KEYCODE_DPAD_UP)
        val down = Pad.hatY > 0 || held(KeyEvent.KEYCODE_DPAD_DOWN)
        val leftOn = Pad.hatX < 0 || held(KeyEvent.KEYCODE_DPAD_LEFT)
        val rightOn = Pad.hatX > 0 || held(KeyEvent.KEYCODE_DPAD_RIGHT)
        val arm = size.minDimension / 3f
        val r = CornerRadius(5.dp.toPx())
        val c = center
        val idle = Color(0xFF242934)
        fun cell(dx: Int, dy: Int, on: Boolean) = drawRoundRect(
            if (on) Palette.Accent else idle,
            topLeft = Offset(c.x - arm / 2 + dx * arm, c.y - arm / 2 + dy * arm), size = Size(arm, arm), cornerRadius = r,
        )
        drawRect(idle, topLeft = Offset(c.x - arm / 2, c.y - arm / 2), size = Size(arm, arm))
        cell(0, -1, up); cell(0, 1, down); cell(-1, 0, leftOn); cell(1, 0, rightOn)
        val a = arm * 0.18f
        fun tri(p: Offset, dx: Float, dy: Float) {
            val path = Path().apply {
                moveTo(p.x + dx * a, p.y + dy * a)
                lineTo(p.x - dy * a - dx * a * 0.6f, p.y + dx * a - dy * a * 0.6f)
                lineTo(p.x + dy * a - dx * a * 0.6f, p.y - dx * a - dy * a * 0.6f)
                close()
            }
            drawPath(path, Color.White.copy(alpha = 0.7f))
        }
        tri(Offset(c.x, c.y - arm), 0f, -1f); tri(Offset(c.x, c.y + arm), 0f, 1f)
        tri(Offset(c.x - arm, c.y), -1f, 0f); tri(Offset(c.x + arm, c.y), 1f, 0f)
    }
}

/**
 * One thumbstick: the LED ring round it in the light's real colour (a soft glow), the ring a
 * perfect stick traces at full tilt, the edge this stick really traced (circularity), and the live
 * position. Lights up on L3 / R3.
 */
@Composable
private fun StickView(left: Boolean, light: Color?, dim: Dp) {
    val env = if (left) Pad.envL else Pad.envR
    val click = if (left) KeyEvent.KEYCODE_BUTTON_THUMBL else KeyEvent.KEYCODE_BUTTON_THUMBR
    val led by animateColorAsState(light ?: Color.Transparent, tween(Motion.MEDIUM), label = "led")
    Canvas(Modifier.size(dim)) {
        val x = if (left) Pad.lx else Pad.rx
        val y = if (left) Pad.ly else Pad.ry
        @Suppress("UNUSED_VARIABLE") val v = Pad.envVersion
        val pressed = held(click)
        val c = center
        val outer = size.minDimension / 2f
        // LED ring + glow
        if (led.alpha > 0.01f) {
            for (i in 0 until 4) drawCircle(led.copy(alpha = led.alpha * (0.10f - i * 0.02f)), radius = outer - i * 2.dp.toPx())
            drawCircle(led, radius = outer * .9f, style = Stroke(3.dp.toPx()))
        } else drawCircle(Color.White.copy(alpha = .10f), radius = outer * .9f, style = Stroke(2.dp.toPx()))
        // Stick well
        val ring = outer * 0.66f
        drawCircle(Brush.radialGradient(listOf(Color(0xFF0D1016), Color(0xFF1A1E27)), center = c, radius = outer * .84f), radius = outer * .84f)
        if (pressed) drawCircle(Palette.Accent.copy(alpha = 0.25f), radius = outer * .84f)
        drawLine(Color.White.copy(alpha = 0.06f), Offset(c.x - ring, c.y), Offset(c.x + ring, c.y), 1.dp.toPx())
        drawLine(Color.White.copy(alpha = 0.06f), Offset(c.x, c.y - ring), Offset(c.x, c.y + ring), 1.dp.toPx())
        drawCircle(Color.White.copy(alpha = 0.22f), radius = ring, style = Stroke(1.dp.toPx()))
        traceEdge(env, c, ring)
        // The cap at the live position
        val px = c.x + x.coerceIn(-1.3f, 1.3f) * ring
        val py = c.y + y.coerceIn(-1.3f, 1.3f) * ring
        drawLine(Color.White.copy(alpha = 0.25f), c, Offset(px, py), 1.5.dp.toPx(), StrokeCap.Round)
        val cap = outer * .26f
        drawCircle(Color.Black.copy(alpha = .35f), radius = cap, center = Offset(px, py + 2.dp.toPx()))
        drawCircle(
            Brush.radialGradient(listOf(if (pressed) Palette.Accent else Color(0xFF4A5262), if (pressed) Palette.Accent.copy(alpha = .7f) else Color(0xFF2A303B)), center = Offset(px - cap * .3f, py - cap * .3f), radius = cap * 1.4f),
            radius = cap, center = Offset(px, py),
        )
        drawCircle(Color.White.copy(alpha = .18f), radius = cap, center = Offset(px, py), style = Stroke(1.dp.toPx()))
    }
}

/** The edge the stick traced (one point per 5° direction), joined up where neighbours exist. */
private fun DrawScope.traceEdge(env: FloatArray, c: Offset, ring: Float) {
    val n = env.size
    fun point(i: Int): Offset {
        val a = (i + 0.5) / n * 2 * Math.PI - Math.PI
        val r = env[i].coerceAtMost(1.35f) * ring
        return Offset(c.x + (cos(a) * r).toFloat(), c.y + (sin(a) * r).toFloat())
    }
    val full = env.all { it > 0f }
    if (full) {
        val path = Path().apply {
            moveTo(point(0).x, point(0).y)
            for (i in 1 until n) lineTo(point(i).x, point(i).y)
            close()
        }
        drawPath(path, Palette.Accent.copy(alpha = 0.14f))
        drawPath(path, Palette.Accent, style = Stroke(2.dp.toPx()))
        return
    }
    for (i in 0 until n) {
        if (env[i] <= 0f) continue
        val j = (i + 1) % n
        if (env[j] > 0f) drawLine(Palette.Accent, point(i), point(j), 2.dp.toPx(), StrokeCap.Round)
        else drawCircle(Palette.Accent, 1.5.dp.toPx(), point(i))
    }
}
