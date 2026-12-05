package com.retrohome.launcher

import android.view.KeyEvent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/** Steam Big Picture inspired colours for the footer & side menu (the accent still follows the perf mode). */
object Steam {
    val Bar = Color(0xEB0A0E13)
    val Menu = Color(0xF70F151D)
    val Muted = Color(0xFF8B929A)
}

val FOOTER_H = 46.dp

// =====================================================================
// Footer: MENU + button hints, drawn for the controller in use
// =====================================================================

/**
 * One footer hint: one or more glyphs ("L1 R1") and what they do. [reserve] is the longest label
 * this slot can show (e.g. "Favorite" for Favorite / Rename): the slot keeps that width, so when
 * the label changes nothing else in the footer moves.
 */
data class Hint(val glyphs: String, val label: String, val reserve: String? = null)

/**
 * Bottom bar: MENU on the left, the screen's button hints on the right (they cross-fade per screen).
 * The glyphs follow the controller you're using — Retroid "XBox" style (coloured A/B/X/Y),
 * "Standard" style (white, like the printed buttons), or an external Xbox / PlayStation pad —
 * and each glyph glows when you press that button (nothing moves).
 */
@Composable
fun FooterBar(hints: List<Hint>, onMenu: () -> Unit, modifier: Modifier = Modifier) {
    val style = rememberPadStyle()
    // Narrow screen (portrait): smaller labels and only the last three hints (the most important
    // ones: A / B / X…), so nothing runs off the edge
    val compact = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp < 600
    val shownHints = if (compact) hints.takeLast(3) else hints
    val labelSize = if (compact) 10.sp else 11.5.sp
    val labelSpacing = if (compact) 0.5.sp else 1.1.sp
    Row(
        modifier
            .fillMaxWidth()
            .height(FOOTER_H)
            .background(Brush.verticalGradient(listOf(Color(0xD60A0E13), Color(0xF50A0E13))))
            .drawBehind {
                // Hairline on top in the performance-mode accent, brightest in the middle
                drawRect(
                    Brush.horizontalGradient(
                        0f to Color.White.copy(alpha = 0.05f), 0.5f to Palette.Accent.copy(alpha = 0.55f), 1f to Color.White.copy(alpha = 0.05f),
                    ),
                    size = androidx.compose.ui.geometry.Size(size.width, 1.dp.toPx()),
                )
            }
            .padding(horizontal = if (compact) 12.dp else 22.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Tap target only (SELECT is the controller button): it must not take D-pad focus,
        // otherwise the start-up focus search can't decide where to land.
        Row(
            Modifier
                .clip(RoundedCornerShape(50))
                .pointerInput(onMenu) { detectTapGestures { onMenu() } }
                .padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BtnGlyph("≡", style)
            Spacer(Modifier.width(if (compact) 6.dp else 9.dp))
            Text("MENU", color = Color.White, fontSize = labelSize, fontWeight = FontWeight.ExtraBold, letterSpacing = labelSpacing)
        }
        Spacer(Modifier.weight(1f))
        // The whole set only cross-fades when the buttons themselves change (another screen); a
        // label changing on the same button (Favorite ↔ Rename) fades in place, nothing shifts
        AnimatedContent(
            targetState = shownHints,
            contentKey = { hs -> hs.joinToString("|") { it.glyphs } },
            transitionSpec = { textFade() },
            label = "hints",
        ) { hs ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (compact) 12.dp else 20.dp)) {
                hs.forEach { h ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        h.glyphs.split(' ').forEachIndexed { i, g ->
                            if (i > 0) Spacer(Modifier.width(4.dp))
                            BtnGlyph(g, style)
                        }
                        Spacer(Modifier.width(if (compact) 6.dp else 8.dp))
                        val labelStyle = androidx.compose.ui.text.TextStyle(
                            fontSize = labelSize, fontWeight = FontWeight.ExtraBold, letterSpacing = labelSpacing,
                        )
                        Box(contentAlignment = Alignment.CenterStart) {
                            // Invisible longest label: keeps the slot's width fixed
                            h.reserve?.let { Text(it.uppercase(), style = labelStyle, color = Color.Transparent, maxLines = 1, softWrap = false) }
                            androidx.compose.animation.Crossfade(targetState = h.label, animationSpec = tween(Motion.FAST), label = "hintLabel") { l ->
                                Text(l.uppercase(), style = labelStyle, color = Color.White.copy(alpha = 0.92f), maxLines = 1, softWrap = false)
                            }
                        }
                    }
                }
            }
        }
    }
}

// =====================================================================
// Side menu (Steam's left menu)
// =====================================================================

enum class MenuDest(val label: String, val icon: Ic) {
    HOME("Home", Ic.Home),
    LIBRARY("Library", Ic.Gamepad),
    APPS("Apps", Ic.Apps),
    STORE("Play Store", Ic.Store),
    SEARCH("Search", Ic.Search),
    SETTINGS("Settings", Ic.Settings),
    SYNC("Sync", Ic.Sync),
    CLEAN("Clean", Ic.Clean),
    MODE("Mode", Ic.Bolt),
    /** Controller page: button & stick test, circularity, button layout, stick lights. */
    CONTROLLER("Controller", Ic.Gamepad),
    /** Power button: press = sleep (screen off). */
    POWER("Sleep", Ic.Power),
    /** Power button held (or Y): choose sleep / restart / power off. */
    POWER_MENU("Power", Ic.Power),
}

/**
 * Slides in from the left over a dimmed, blurred screen. The current page has an accent bar.
 * Quick actions (sync, clean memory, performance mode) sit at the bottom as round buttons with
 * their live state. SELECT / B / tapping outside closes it.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun SideMenu(
    visible: Boolean,
    current: MenuDest,
    syncing: Boolean,
    cleaning: Boolean,
    onSelect: (MenuDest) -> Unit,
    onClose: () -> Unit,
    /** Colour the stick lights have now (null = R6DECK doesn't control them). */
    lightColor: Color? = null,
) {
    AnimatedVisibility(visible, enter = fadeIn(tween(Motion.MEDIUM)), exit = fadeOut(tween(Motion.MEDIUM))) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.42f))
                .clickable(remember { MutableInteractionSource() }, indication = null, onClick = onClose)
        )
    }
    AnimatedVisibility(
        visible,
        enter = slideInHorizontally(spring(dampingRatio = 0.9f, stiffness = 340f)) { -it } + fadeIn(tween(Motion.FAST)),
        exit = slideOutHorizontally(tween(Motion.MEDIUM, easing = Motion.easing)) { -it } + fadeOut(tween(Motion.MEDIUM)),
    ) {
        val first = remember { FocusRequester() }
        LaunchedEffect(Unit) {
            // Retry briefly: the panel may still be entering the layout
            repeat(4) {
                delay(if (it == 0) 60L else 120L)
                if (runCatching { first.requestFocus() }.isSuccess) return@LaunchedEffect
            }
        }
        Column(
            Modifier
                .fillMaxHeight()
                .width(280.dp)
                .background(Brush.horizontalGradient(listOf(Steam.Menu, Color(0xF2111822))))
                .drawBehind {
                    // Hairline on the right edge, tinted by the performance-mode accent
                    drawRect(Palette.Accent.copy(alpha = 0.35f), topLeft = androidx.compose.ui.geometry.Offset(size.width - 1.dp.toPx(), 0f),
                        size = androidx.compose.ui.geometry.Size(1.dp.toPx(), size.height))
                }
                .focusProperties { exit = { FocusRequester.Cancel } }
                .focusGroup()
                .onPreviewKeyEvent {
                    if (it.type == KeyEventType.KeyDown &&
                        (it.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_BUTTON_B || it.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_BUTTON_SELECT)
                    ) { onClose(); true } else false
                }
                .padding(top = 18.dp, bottom = FOOTER_H + 12.dp),
        ) {
            // Header: logo · name · power button (like Steam's power entry, always one step away)
            Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 16.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                R6Mark(Modifier.size(32.dp), Palette.Accent)
                Spacer(Modifier.width(11.dp))
                R6Wordmark(17.sp)
                Spacer(Modifier.weight(1f))
                PowerButton(
                    onPress = { onSelect(MenuDest.POWER) },
                    onHold = { onSelect(MenuDest.POWER_MENU) },
                )
            }
            val main = listOf(MenuDest.HOME, MenuDest.LIBRARY, MenuDest.APPS, MenuDest.STORE, MenuDest.SEARCH, MenuDest.SETTINGS)
            // D-pad between the list and the quick buttons always goes Settings ↔ Sync (the first
            // quick button), never to whichever button happens to sit below the row's middle
            val lastRow = remember { FocusRequester() }
            val firstQuick = remember { FocusRequester() }
            main.forEach { d ->
                var m: Modifier = if (d == current) Modifier.focusRequester(first) else Modifier
                if (d == main.last()) m = m.focusRequester(lastRow).focusProperties { down = firstQuick }
                MenuRow(d, selected = d == current, modifier = m) { onSelect(d) }
            }
            Spacer(Modifier.weight(1f))
            Box(Modifier.padding(horizontal = 24.dp, vertical = 8.dp).fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.08f)))
            Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                val up = Modifier.focusProperties { this.up = lastRow }
                QuickButton("Sync", up.focusRequester(firstQuick), onClick = { onSelect(MenuDest.SYNC) }) { SyncGlyph(syncing) }
                QuickButton("Clean", up, onClick = { onSelect(MenuDest.CLEAN) }) { MemoryGauge(cleaning) }
                QuickButton(currentPerfMode?.short ?: "Mode", up, onClick = { onSelect(MenuDest.MODE) }) {
                    AppIcon(Ic.Bolt, size = 19.dp, tint = Palette.Accent)
                }
                // Controller page (test, layout, stick lights); tinted like the stick lights glow now
                QuickButton("Controller", up, onClick = { onSelect(MenuDest.CONTROLLER) }) {
                    AppIcon(Ic.Gamepad, size = 20.dp, tint = lightColor ?: Color.White.copy(alpha = 0.85f))
                }
            }
        }
    }
}

/**
 * One menu row, Steam style: the selected row gets a soft filled highlight (no border, no shadow);
 * the page you're on has the accent bar on the left.
 */
@Composable
private fun MenuRow(dest: MenuDest, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val bar = animateFloatAsState(if (selected) 1f else 0f, spring(dampingRatio = 0.7f, stiffness = 400f), label = "menuBar")
    val hi = animateFloatAsState(if (focused) 1f else 0f, tween(Motion.FAST, easing = Motion.easing), label = "menuHi")
    Row(
        modifier
            .fillMaxWidth()
            .height(44.dp)
            .padding(horizontal = 10.dp)
            .quietClickable(onFocusChange = { focused = it }, onClick = onClick)
            .drawBehind {
                val r = 8.dp.toPx()
                // Selection: a soft fill that fades in
                if (hi.value > 0.01f) drawRoundRect(
                    Color.White.copy(alpha = 0.13f * hi.value),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(r, r),
                )
                // Accent bar on the current page (grows from the middle)
                val h = size.height * 0.62f * bar.value
                drawRect(Palette.Accent, topLeft = androidx.compose.ui.geometry.Offset(0f, (size.height - h) / 2), size = androidx.compose.ui.geometry.Size(3.dp.toPx(), h))
            }
            .padding(start = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val bright = selected || focused
        AppIcon(dest.icon, size = 20.dp, tint = if (bright) Color.White else Color.White.copy(alpha = 0.8f))
        Spacer(Modifier.width(16.dp))
        Text(
            dest.label, color = if (bright) Color.White else Color.White.copy(alpha = 0.8f),
            fontSize = 16.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
        )
    }
}

/**
 * Power button in the side menu header. A / tap: sleep (screen off), like a short press of the
 * power key. Hold A, long-press or Y: choose Sleep / Restart / Power off.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun PowerButton(onPress: () -> Unit, onHold: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    var longFired by remember { mutableStateOf(false) }
    // Only a press that started here counts (focus can arrive while A is still held elsewhere)
    var aDownHere by remember { mutableStateOf(false) }
    val f = animateFloatAsState(if (focused) 1f else 0f, Motion.select(focused), label = "pwrF")
    Box(
        Modifier
            .size(38.dp)
            .graphicsLayer { val s = 1f + 0.1f * f.value; scaleX = s; scaleY = s }
            .onFocusChanged {
                if (it.isFocused && !focused) Sfx.onFocusMoved()
                if (!it.isFocused) aDownHere = false
                focused = it.isFocused
            }
            .onPreviewKeyEvent { e ->
                val kc = e.nativeKeyEvent.keyCode
                val isA = kc == KeyEvent.KEYCODE_BUTTON_A || kc == KeyEvent.KEYCODE_DPAD_CENTER || kc == KeyEvent.KEYCODE_ENTER
                when {
                    // Tap A = sleep; hold A ≈ 0.7 s = options
                    isA && e.type == KeyEventType.KeyDown -> {
                        val rc = e.nativeKeyEvent.repeatCount
                        if (rc == 0) { longFired = false; aDownHere = true }
                        else if (aDownHere && !longFired && rc >= 6) { longFired = true; onHold() }
                        true
                    }
                    isA && e.type == KeyEventType.KeyUp -> {
                        if (aDownHere && !longFired) onPress()
                        longFired = false
                        aDownHere = false
                        true
                    }
                    e.type == KeyEventType.KeyDown && kc == KeyEvent.KEYCODE_BUTTON_Y -> { onHold(); true }
                    else -> false
                }
            }
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onLongClick = onHold,
                onClick = onPress,
            )
            .drawBehind {
                drawCircle(Color.White.copy(alpha = 0.07f + 0.08f * f.value))
                if (f.value > 0.01f) drawCircle(
                    Color.White.copy(alpha = f.value), radius = size.minDimension / 2 - 0.75.dp.toPx(),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx()),
                )
            },
        contentAlignment = Alignment.Center,
    ) { AppIcon(Ic.Power, size = 18.dp, tint = Color.White) }
}

/** Round quick-action button with a small label underneath (old launcher rail style). */
@Composable
private fun QuickButton(label: String, modifier: Modifier = Modifier, onClick: () -> Unit, icon: @Composable () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier
                .size(44.dp)
                .tvClickable(CircleShape, 1.1f, onClick = onClick)
                .background(Color.White.copy(alpha = 0.07f)),
            contentAlignment = Alignment.Center,
        ) { icon() }
        Spacer(Modifier.height(4.dp))
        AnimatedContent(targetState = label, transitionSpec = { textFade() }, label = "quickLabel") {
            Text(it, color = Steam.Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        }
    }
}
