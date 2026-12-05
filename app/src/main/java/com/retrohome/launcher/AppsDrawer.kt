package com.retrohome.launcher

import android.view.KeyEvent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import kotlin.math.roundToInt
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/**
 * All apps. Slides up from the bottom; icons rise in one after another.
 * A = open · hold A or Y = options (pin, app info, uninstall) · X = pin to home · B = close.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun AppsDrawer(
    visible: Boolean,
    apps: List<AppEntry>,
    pinned: Set<String>,
    onOpen: (AppEntry) -> Unit,
    onTogglePin: (AppEntry) -> Unit,
    onAppInfo: (AppEntry) -> Unit,
    onUninstall: (AppEntry) -> Unit,
    onRename: (AppEntry, String?) -> Unit,
    onEditArt: (AppEntry) -> Unit,
    originalName: (String) -> String,
    onClose: () -> Unit,
) {
    AnimatedVisibility(visible, enter = fadeIn(tween(Motion.MEDIUM)), exit = fadeOut(tween(Motion.MEDIUM))) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.35f), Color.Black.copy(alpha = 0.8f))))
                .clickable(remember { MutableInteractionSource() }, indication = null, onClick = onClose)
        )
    }
    AnimatedVisibility(
        visible,
        enter = slideInVertically(spring(dampingRatio = 0.82f, stiffness = 260f, visibilityThreshold = IntOffset.VisibilityThreshold)) { it } +
            fadeIn(tween(Motion.MEDIUM)),
        exit = slideOutVertically(tween(Motion.MEDIUM, easing = Motion.exit)) { it } + fadeOut(tween(Motion.FAST)),
    ) {
        val firstFocus = remember { FocusRequester() }
        val lastTile = remember { FocusRequester() }
        val rootView = LocalView.current
        var optionsFor by remember { mutableStateOf<AppEntry?>(null) }
        var renameFor by remember { mutableStateOf<AppEntry?>(null) }
        var restorePkg by remember { mutableStateOf<String?>(null) } // app the options card was opened for
        val tileFocus = remember { mutableStateOf<String?>(null) }
        // After the options card closes, focus goes back to the app it was opened for
        var hadOptions by remember { mutableStateOf(false) }
        LaunchedEffect(optionsFor) {
            if (optionsFor != null) hadOptions = true
            else if (hadOptions) {
                hadOptions = false
                repeat(3) {
                    delay(40)
                    runCatching { lastTile.requestFocus() }
                }
            }
        }
        LaunchedEffect(Unit) {
            delay(Motion.MEDIUM.toLong())
            repeat(4) {
                if (tileFocus.value != null) return@LaunchedEffect
                if (!rootView.hasFocus()) rootView.requestFocusFromTouch()
                runCatching { firstFocus.requestFocus() }
                delay(160)
            }
        }
        val games = apps.filter { it.isGame }
        val others = apps.filter { !it.isGame }
        val ordered = games + others
        Box(Modifier.fillMaxSize().padding(top = 26.dp)) {
            Column(
                Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                    .background(Color(0xF00E1016))
                    // Focus stays in the drawer — except to move into the options card
                    .focusProperties { exit = { if (optionsFor != null) FocusRequester.Default else FocusRequester.Cancel } }
                    .focusGroup()
                    .onPreviewKeyEvent {
                        if (it.type == KeyEventType.KeyDown && it.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_BUTTON_B && optionsFor == null) {
                            onClose(); true
                        } else false
                    }
                    .padding(horizontal = 18.dp),
            ) {
                Box(
                    Modifier
                        .align(Alignment.CenterHorizontally)
                        .padding(top = 10.dp)
                        .size(44.dp, 4.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.25f))
                )
                Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 6.dp, top = 12.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    AppIcon(Ic.Apps, size = 22.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("All Apps", color = Palette.Text, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.4).sp)
                        Text(
                            "${games.size} Android games · ${others.size} apps · ${pinned.size} on home",
                            color = Palette.TextDim, fontSize = 11.sp, fontWeight = FontWeight.Medium,
                        )
                    }
                    Box(
                        Modifier
                            .size(38.dp)
                            .tvClickable(CircleShape, 1.1f, onClick = onClose)
                            .background(Color.White.copy(alpha = 0.08f)),
                        contentAlignment = Alignment.Center,
                    ) { AppIcon(Ic.ChevronDown, size = 20.dp) }
                }

                // Whole rows only: every tile has the same height, the grid is exactly a whole number
                // of rows tall (it ends above the footer) and scrolling always stops on whole rows —
                // no row is ever left half-visible. While it moves, the top and bottom edges fade.
                val entranceOver = rememberEntranceOver(Unit)
                val drawerGrid = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
                androidx.compose.foundation.layout.BoxWithConstraints(Modifier.weight(1f).padding(bottom = FOOTER_H).fillMaxWidth()) {
                val padV = 8.dp
                val gapV = 6.dp
                val rows = (((maxHeight - padV * 2 + gapV) / (APP_TILE_H + gapV)).toInt()).coerceAtLeast(1)
                val gridH = APP_TILE_H * rows + gapV * (rows - 1) + padV * 2
                val density = androidx.compose.ui.platform.LocalDensity.current
                // In whole pixels, exactly as the grid lays its rows out. (With fractional values the
                // bottom row was ~0.6 px "off", so every move along it nudged the grid — a blink.)
                val pitchPx = with(density) { (APP_TILE_H.roundToPx() + gapV.roundToPx()).toFloat() }
                val padPx = with(density) { padV.roundToPx().toFloat() }
                val rowSpec = remember(pitchPx, padPx, rows) {
                    @OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
                    object : androidx.compose.foundation.gestures.BringIntoViewSpec {
                        override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
                            val slot = ((offset - padPx) / pitchPx).roundToInt().coerceIn(0, rows - 1)
                            val d = offset - (padPx + slot * pitchPx)
                            return if (kotlin.math.abs(d) < 1.5f) 0f else d
                        }
                    }
                }
                // After a swipe: glide on to the nearest whole row
                LaunchedEffect(drawerGrid, pitchPx) {
                    androidx.compose.runtime.snapshotFlow { drawerGrid.isScrollInProgress }.collect { moving ->
                        if (moving) return@collect
                        val off = drawerGrid.firstVisibleItemScrollOffset
                        if (off < 1) return@collect
                        val info = drawerGrid.layoutInfo.visibleItemsInfo
                        val firstRow = info.firstOrNull()?.row ?: return@collect
                        val targetRow = if (off > pitchPx / 2) firstRow + 1 else firstRow
                        val target = info.firstOrNull { it.row == targetRow }?.index ?: return@collect
                        runCatching { drawerGrid.animateScrollToItem(target) }
                    }
                }
                // No edge fade while scrolling: it made the top and bottom rows blink on every
                // row change further down the list. Whole rows slide, nothing is cut, so none is needed.
                @OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
                androidx.compose.runtime.CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides rowSpec) {
                LazyVerticalGrid(
                    state = drawerGrid,
                    columns = GridCells.Adaptive(100.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(gridH),
                    // Room on every side so a selected tile never touches (or gets cut by) the edges
                    contentPadding = PaddingValues(start = 6.dp, end = 6.dp, top = padV, bottom = padV),
                    verticalArrangement = Arrangement.spacedBy(gapV),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    itemsIndexed(ordered, key = { _, a -> a.pkg }) { i, app ->
                        AppTile(
                            app = app,
                            pinned = app.pkg in pinned,
                            modifier = Modifier
                                .animateItem()
                                // fade + grow only: never pushed past the grid edge. Only when the
                                // drawer opens; apps scrolled into view are there at once
                                .enterAnim(i, step = 28, dy = 0.dp, skip = entranceOver)
                                // Nothing below the last row: Down stays put (instead of the
                                // selection jumping sideways along the row)
                                .onPreviewKeyEvent { e ->
                                    e.type == KeyEventType.KeyDown && e.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_DPAD_DOWN && run {
                                        val vis = drawerGrid.layoutInfo.visibleItemsInfo
                                        val last = vis.firstOrNull { it.index == ordered.size - 1 }
                                        val me = vis.firstOrNull { it.index == i }
                                        last != null && me != null && last.row == me.row
                                    }
                                }
                                .then(if (i == 0) Modifier.focusRequester(firstFocus) else Modifier)
                                .then(if (app.pkg == restorePkg) Modifier.focusRequester(lastTile) else Modifier),
                            onFocused = { tileFocus.value = app.pkg },
                            onOpen = { onOpen(app) },
                            onTogglePin = { onTogglePin(app) },
                            onOptions = { Sfx.play(Sfx.S.MODAL_SHOW); restorePkg = app.pkg; optionsFor = app },
                        )
                    }
                }
                }
                }
            }

            // ---------- Options for one app ----------
            optionsFor?.let { app ->
                AppOptions(
                    app = app,
                    pinned = app.pkg in pinned,
                    onDismiss = { Sfx.play(Sfx.S.MODAL_HIDE); optionsFor = null },
                    onOpen = { optionsFor = null; onOpen(app) },
                    onTogglePin = { onTogglePin(app); optionsFor = null },
                    onAppInfo = { optionsFor = null; onAppInfo(app) },
                    onUninstall = { optionsFor = null; onUninstall(app) },
                    onRename = { optionsFor = null; renameFor = app },
                    onEditArt = { optionsFor = null; onEditArt(app) },
                )
            }

            // ---------- Rename (your own name, also used to find artwork) ----------
            renameFor?.let { app ->
                RenameDialog(
                    app = app,
                    original = originalName(app.pkg),
                    onSave = { name -> renameFor = null; onRename(app, name) },
                    onDismiss = { Sfx.play(Sfx.S.MODAL_HIDE); renameFor = null },
                )
            }
        }
    }
}

/**
 * One app. No border, no box: the selected one is in colour with a slightly bigger icon, a bright
 * label and a small arrow underneath. All of it stays inside the tile, so nothing can be cut off.
 */
/** Every app tile has this height (label always two lines), so the grid's rows line up exactly. */
private val APP_TILE_H = 128.dp

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AppTile(
    app: AppEntry,
    pinned: Boolean,
    modifier: Modifier,
    onFocused: () -> Unit,
    onOpen: () -> Unit,
    onTogglePin: () -> Unit,
    onOptions: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    var longFired by remember { mutableStateOf(false) }
    // A was pressed down on this tile. Releasing A only opens the app then: after A on an option
    // (Pin, Edit artwork…) focus comes back here while A is still down, and its release must not
    // start the app.
    var aDownHere by remember { mutableStateOf(false) }
    val f = animateFloatAsState(if (focused) 1f else 0f, Motion.select(focused), label = "tileF")
    Column(
        modifier
            .onFocusChanged {
                if (it.isFocused && !focused) { Sfx.onFocusMoved(); onFocused() }
                if (!it.isFocused) aDownHere = false
                focused = it.isFocused
            }
            .onPreviewKeyEvent { e ->
                val kc = e.nativeKeyEvent.keyCode
                val isA = kc == KeyEvent.KEYCODE_BUTTON_A || kc == KeyEvent.KEYCODE_DPAD_CENTER || kc == KeyEvent.KEYCODE_ENTER
                when {
                    // Tap A = open; hold A ≈ 0.7 s = options
                    isA && e.type == KeyEventType.KeyDown -> {
                        val rc = e.nativeKeyEvent.repeatCount
                        if (rc == 0) { longFired = false; aDownHere = true }
                        else if (aDownHere && !longFired && rc >= 6) { longFired = true; onOptions() }
                        true
                    }
                    isA && e.type == KeyEventType.KeyUp -> {
                        if (aDownHere && !longFired) onOpen()
                        longFired = false
                        aDownHere = false
                        true
                    }
                    e.type == KeyEventType.KeyDown && kc == KeyEvent.KEYCODE_BUTTON_X -> { onTogglePin(); true }
                    e.type == KeyEventType.KeyDown && kc == KeyEvent.KEYCODE_BUTTON_Y -> { onOptions(); true }
                    else -> false
                }
            }
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onLongClick = onOptions,
                onClick = onOpen,
            )
            // The selected app gets a small arrow under its name, pointing up at it (no box). It
            // appears where it stands, in the performance-mode colour.
            .drawBehind {
                val k = f.value
                if (k > 0.01f) {
                    val w = 13.dp.toPx() * (0.6f + 0.4f * k)
                    val h = 7.dp.toPx() * (0.6f + 0.4f * k)
                    val cx = size.width / 2
                    val bottom = size.height - 1.dp.toPx()
                    val arrow = androidx.compose.ui.graphics.Path().apply {
                        moveTo(cx - w / 2, bottom)
                        lineTo(cx + w / 2, bottom)
                        lineTo(cx, bottom - h)
                        close()
                    }
                    drawPath(arrow, Palette.Accent.copy(alpha = k))
                }
            }
            .height(APP_TILE_H)
            .padding(top = 10.dp, bottom = 4.dp, start = 4.dp, end = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box {
            val icon = rememberAppIcon(app.pkg)
            val grayPaint = remember { androidx.compose.ui.graphics.Paint() }
            Box(
                Modifier
                    .size(58.dp)
                    .graphicsLayer {
                        // The other apps are black & white and see-through; the selected one is in
                        // full colour and a little bigger
                        val s = 1f + 0.08f * f.value
                        scaleX = s; scaleY = s
                        alpha = 0.5f + 0.5f * f.value
                    }
                    .drawWithContent {
                        val c = f.value
                        if (c > 0.995f) { drawContent(); return@drawWithContent }
                        grayPaint.colorFilter = androidx.compose.ui.graphics.ColorFilter.colorMatrix(
                            androidx.compose.ui.graphics.ColorMatrix().apply { setToSaturation(c) }
                        )
                        drawContext.canvas.saveLayer(androidx.compose.ui.geometry.Rect(Offset.Zero, size), grayPaint)
                        drawContent()
                        drawContext.canvas.restore()
                    },
                contentAlignment = Alignment.Center,
            ) {
                if (icon != null) Image(icon, app.label, Modifier.size(58.dp))
            }
            // Gold star = already on the home screen
            androidx.compose.animation.AnimatedVisibility(
                visible = pinned,
                enter = scaleIn(spring(dampingRatio = 0.4f, stiffness = 500f)) + fadeIn(),
                exit = scaleOut(tween(Motion.FAST)) + fadeOut(),
                modifier = Modifier.align(Alignment.TopEnd),
            ) {
                Box(
                    Modifier.size(20.dp).clip(CircleShape).background(Palette.Gold),
                    contentAlignment = Alignment.Center,
                ) { AppIcon(Ic.StarFilled, tint = Color.Black, size = 12.dp) }
            }
        }
        Spacer(Modifier.height(9.dp))
        Text(
            app.label, fontSize = 11.sp, lineHeight = 13.sp, fontWeight = FontWeight.SemiBold,
            color = Palette.Text, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
            // Always two lines tall, so every tile (and every row) has the same height
            modifier = Modifier.width(92.dp).height(27.dp).graphicsLayer { alpha = 0.5f + 0.5f * f.value },
        )
        Text(
            if (app.isGame) "GAME" else " ", color = Palette.Green, fontSize = 8.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.sp,
            modifier = Modifier.graphicsLayer { alpha = 0.5f + 0.5f * f.value },
        )
    }
}

/** Small options card for one app: open, pin / unpin, app info (to uninstall or clear data), uninstall. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun AppOptions(
    app: AppEntry,
    pinned: Boolean,
    onDismiss: () -> Unit,
    onOpen: () -> Unit,
    onTogglePin: () -> Unit,
    onAppInfo: () -> Unit,
    onUninstall: () -> Unit,
    onRename: () -> Unit,
    onEditArt: () -> Unit,
) {
    val first = remember { FocusRequester() }
    var cardFocused by remember { mutableStateOf(false) }
    LaunchedEffect(app.pkg) {
        repeat(6) {
            delay(if (it == 0) 30L else 100L)
            if (cardFocused) return@LaunchedEffect
            runCatching { first.requestFocus() }
        }
    }
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.55f))
            .clickable(remember { MutableInteractionSource() }, indication = null, onClick = onDismiss),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .width(300.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(Color(0xFF151923))
                .border(1.dp, Palette.Border, RoundedCornerShape(24.dp))
                .clickable(remember { MutableInteractionSource() }, indication = null) { }
                .onFocusChanged { cardFocused = it.hasFocus }
                .focusProperties { exit = { FocusRequester.Cancel } }
                .focusGroup()
                .onPreviewKeyEvent {
                    val kc = it.nativeKeyEvent.keyCode
                    if (it.type == KeyEventType.KeyDown && (kc == KeyEvent.KEYCODE_BUTTON_B || kc == KeyEvent.KEYCODE_BACK)) {
                        onDismiss(); true
                    } else false
                }
                .padding(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 4.dp, bottom = 12.dp)) {
                val icon = rememberAppIcon(app.pkg)
                if (icon != null) Image(icon, null, Modifier.size(40.dp))
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(app.label, color = Palette.Text, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(if (app.isGame) "Android game" else "App", color = Palette.TextDim, fontSize = 11.sp)
                }
            }
            OptionRow(Ic.Play, "Open", Modifier.focusRequester(first), onClick = onOpen)
            OptionRow(if (pinned) Ic.Close else Ic.StarFilled, if (pinned) "Remove from Home" else "Pin to Home", onClick = onTogglePin)
            OptionRow(Ic.Image, "Edit artwork", onClick = onEditArt)
            OptionRow(Ic.Tag, "Rename", onClick = onRename)
            OptionRow(Ic.Settings, "App info", onClick = onAppInfo)
            OptionRow(Ic.Close, "Uninstall", tint = Palette.Accent, onClick = onUninstall)
        }
    }
}

/**
 * Give an app your own name. It shows everywhere (home, apps, search) and SteamGridDB is searched
 * with it — e.g. call "Peanuts Native" by the game it really runs to get the right artwork.
 */
@Composable
internal fun RenameDialog(app: AppEntry, original: String, onSave: (String?) -> Unit, onDismiss: () -> Unit) {
    var text by remember(app.pkg) { mutableStateOf(app.label) }
    androidx.compose.ui.window.Dialog(
        onDismissRequest = onDismiss,
        // Our own width: the platform default is narrower and squeezed the buttons
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
    ) {
        FullScreenDialogWindow()
        Column(
            Modifier
                .width(420.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(Color(0xFF151923))
                .border(1.dp, Palette.Border, RoundedCornerShape(24.dp))
                .padding(20.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val icon = rememberAppIcon(app.pkg)
                if (icon != null) Image(icon, null, Modifier.size(40.dp))
                Spacer(Modifier.width(12.dp))
                Column {
                    Text("Rename", color = Palette.Text, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold)
                    Text("App name: $original", color = Palette.TextDim, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Spacer(Modifier.height(14.dp))
            // Keyboard opens straight away with the name selected (typing replaces it);
            // Done on the keyboard saves
            NativeTextField(
                value = text,
                onValueChange = { text = it },
                label = "Name",
                kind = FieldKind.NAME,
                maxLength = 40,
                autoEdit = true,
                selectAll = true,
                onDone = { onSave(it) },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "Shown everywhere, and used to find covers & backgrounds on SteamGridDB.",
                color = Palette.TextDim, fontSize = 11.sp,
            )
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (app.label != original) PillButton("Use app name", icon = Ic.Sync) { onSave(null) }
                Spacer(Modifier.weight(1f))
                PillButton("Cancel", onClick = onDismiss)
                PillButton("Save", primary = true, icon = Ic.Check) { onSave(text) }
            }
        }
    }
}

@Composable
private fun OptionRow(icon: Ic, label: String, modifier: Modifier = Modifier, tint: Color = Palette.Text, onClick: () -> Unit) {
    Row(
        modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp)
            .tvClickable(RoundedCornerShape(12.dp), 1.0f, onClick = onClick)
            .background(Color.White.copy(alpha = 0.04f))
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppIcon(icon, size = 16.dp, tint = tint)
        Spacer(Modifier.width(12.dp))
        Text(label, color = tint, fontSize = 13.5.sp, fontWeight = FontWeight.Bold)
    }
}

@Suppress("unused")
private val keepOffset = Offset.Zero
