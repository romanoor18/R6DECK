@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.retrohome.launcher

import android.view.KeyEvent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawWithContent
import kotlin.math.roundToInt
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import kotlinx.coroutines.delay
import java.io.File

/**
 * All games as a cover grid.
 * - the background softly follows the selected game
 * - the header shows the selected title, rolling in as you move
 * - the grid shows an exact number of whole rows (never a cut-off row) and snaps row by row
 */
@Composable
fun LibraryScreen(
    games: List<Game>,
    systems: List<SystemConfig>,
    onLaunch: (Game) -> Unit,
    onToggleFavorite: (Game) -> Unit,
    /** Y: the artwork editor for the selected game. */
    onEditArt: (Game) -> Unit = {},
    onBack: () -> Unit,
    /** The selection settled on this game (its art fills the background): "Screen colour" lights. */
    onSettled: (Game?) -> Unit = {},
) {
    var filter by rememberSaveable { mutableStateOf("all") }
    val sysMap = remember(systems) { systems.associateBy { it.id } }
    val filters = remember(games, systems) {
        listOf("all", "fav") + systems.filter { s -> games.any { it.systemId == s.id } }.map { it.id }
    }
    val shown = remember(games, filter) {
        games.filter {
            sysMap.containsKey(it.systemId) && when (filter) {
                "all" -> true
                "fav" -> it.favorite
                else -> it.systemId == filter
            }
        }.sortedBy { it.title.lowercase() }
    }
    val gridState = rememberLazyGridState()
    val firstFocus = remember { FocusRequester() }
    val rootView = LocalView.current
    var focusedKey by remember { mutableStateOf<String?>(null) }
    var gridFocused by remember { mutableStateOf(false) }
    val focused = shown.firstOrNull { it.key == focusedKey } ?: shown.firstOrNull()

    // Background follows the selection once it settles (fast scrolling stays light)
    var settled by remember { mutableStateOf(focused?.key) }
    LaunchedEffect(focused?.key) {
        if (settled != null) delay(180)
        settled = focused?.key
    }
    LaunchedEffect(settled) { onSettled(settled?.let { k -> shown.firstOrNull { it.key == k } }) }

    LaunchedEffect(filter) {
        gridFocused = false
        if (shown.isEmpty()) return@LaunchedEffect
        gridState.scrollToItem(0)
        repeat(5) { attempt ->
            delay(if (attempt == 0) 160L else 220L)
            if (gridFocused) return@LaunchedEffect
            rootView.isFocusableInTouchMode = true
            if (!rootView.hasFocus()) rootView.requestFocusFromTouch() // leave touch mode, like a D-pad press
            runCatching { firstFocus.requestFocus() }
        }
    }

    fun cycle(step: Int) {
        val i = filters.indexOf(filter).coerceAtLeast(0)
        filter = filters[(i + step + filters.size) % filters.size]
        Sfx.play(Sfx.S.TAB)
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Palette.Bg)
            .onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (e.nativeKeyEvent.keyCode) {
                    KeyEvent.KEYCODE_BUTTON_L1 -> { cycle(-1); true }
                    KeyEvent.KEYCODE_BUTTON_R1 -> { cycle(1); true }
                    KeyEvent.KEYCODE_BUTTON_X -> { focused?.let(onToggleFavorite); true }
                    KeyEvent.KEYCODE_BUTTON_Y -> { focused?.let { Sfx.play(Sfx.S.MODAL_SHOW); onEditArt(it) }; true }
                    else -> false
                }
            },
    ) {
        LibraryBackground(settled?.let { k -> shown.firstOrNull { it.key == k } }, sysMap)

        Column(Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 16.dp)) {
            // Header: back · title & count · selected game (rolls in)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(42.dp)
                        .tvClickable(CircleShape, 1.1f, onClick = onBack)
                        .glass(CircleShape),
                    contentAlignment = Alignment.Center,
                ) { AppIcon(Ic.Back, size = 19.dp) }
                Spacer(Modifier.width(14.dp))
                Column {
                    Text("All Games", color = Palette.Text, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.5).sp)
                    AnimatedContent(
                        targetState = shown.size,
                        transitionSpec = { textFade() },
                        label = "count",
                    ) { n -> Text("$n games  ·  L1 / R1 category  ·  X favorite", color = Palette.TextDim, fontSize = 11.sp, fontWeight = FontWeight.Medium) }
                }
                Spacer(Modifier.weight(1f))
                AnimatedContent(
                    targetState = focused,
                    contentKey = { it?.key },
                    transitionSpec = { textFade() },
                    // Anchored to the right edge: while the width changes between a short and a long
                    // title, the text never pokes out past the edge of the screen
                    contentAlignment = Alignment.TopEnd,
                    label = "focusedTitle",
                ) { g ->
                    if (g != null) {
                        val sys = sysMap[g.systemId]
                        Column(horizontalAlignment = Alignment.End, modifier = Modifier.widthIn(max = 380.dp)) {
                            Text(
                                g.title, color = Palette.Text, fontSize = 17.sp, fontWeight = FontWeight.ExtraBold,
                                maxLines = 1, overflow = TextOverflow.Ellipsis, letterSpacing = (-0.3).sp,
                            )
                            Text(
                                listOfNotNull(sys?.name, formatSize(g.sizeBytes).ifEmpty { null },
                                    timeAgo(g.lastPlayed).ifEmpty { null }?.let { "played $it" }).joinToString("  •  "),
                                color = Palette.TextDim, fontSize = 11.sp, fontWeight = FontWeight.Medium, maxLines = 1,
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(14.dp))

            // Category chips
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(filters) { f ->
                    val selected = f == filter
                    val bg = animateColorAsState(
                        if (selected) Color.White else Color.White.copy(alpha = 0.07f), tween(Motion.MEDIUM), label = "chip",
                    )
                    val fg by animateColorAsState(if (selected) Color.Black else Palette.Text, tween(Motion.MEDIUM), label = "chipFg")
                    Text(
                        when (f) { "all" -> "All"; "fav" -> "★ Favorites"; else -> sysMap[f]?.name ?: f },
                        color = fg, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .tvClickable(PillShape, glow = if (f == "all" || f == "fav") Color.White else systemColor(sysMap[f])) {
                                if (filter != f) Sfx.play(Sfx.S.TAB)
                                filter = f
                            }
                            .drawBehind { drawRect(bg.value) }
                            .padding(horizontal = 15.dp, vertical = 7.dp),
                    )
                }
            }
            Spacer(Modifier.height(14.dp))

            if (shown.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("No games here yet", color = Palette.TextDim, fontSize = 14.sp)
                }
            } else {
                // Work out columns & an exact number of whole rows for the space we have
                BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                    val gapX = 14.dp
                    val gapY = 14.dp
                    // Room around the cells inside the grid, so a selected cover that grows a little
                    // is never clipped by the grid's edges
                    val padV = 8.dp
                    val padH = 6.dp
                    val innerW = maxWidth - padH * 2
                    val cols = (((innerW + gapX) / (112.dp + gapX)).toInt()).coerceAtLeast(2)
                    val cellW = (innerW - gapX * (cols - 1)) / cols
                    val titleH = 38.dp
                    val cellH = cellW / 0.72f + 8.dp + titleH // cover · gap · title
                    val rows = (((maxHeight - padV * 2 + gapY) / (cellH + gapY)).toInt()).coerceAtLeast(1)
                    val density = androidx.compose.ui.platform.LocalDensity.current
                    // Whole pixels, exactly as the grid lays its rows out (fractional values made the lower
                    // rows look "off" by a pixel, so moving along them nudged the grid every time)
                    val pitchPx = with(density) { (cellH.roundToPx() + gapY.roundToPx()).toFloat() }
                    // Scroll by whole rows: the selected cell always comes to rest exactly on one of the
                    // row slots (cover AND title fully shown). Even when a fast press interrupts the
                    // previous scroll, it never stops half-way between two rows.
                    val rowSpec = remember(cellH, padV, rows, density) {
                        val padPx = with(density) { padV.roundToPx().toFloat() }
                        object : androidx.compose.foundation.gestures.BringIntoViewSpec {
                            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
                                val slot = ((offset - padPx) / pitchPx).roundToInt().coerceIn(0, rows - 1)
                                val d = offset - (padPx + slot * pitchPx)
                                return if (kotlin.math.abs(d) < 1.5f) 0f else d
                            }
                        }
                    }
                    // Safety net: whenever the grid comes to rest between rows (e.g. after a swipe), it
                    // glides on to the nearest whole row
                    LaunchedEffect(gridState, cols, pitchPx) {
                        androidx.compose.runtime.snapshotFlow { gridState.isScrollInProgress }.collect { moving ->
                            if (moving) return@collect
                            val first = gridState.firstVisibleItemIndex
                            val off = gridState.firstVisibleItemScrollOffset
                            if (off < 1) return@collect
                            val rowStart = first - first % cols
                            val target = if (off > pitchPx / 2) rowStart + cols else rowStart
                            runCatching { gridState.animateScrollToItem(target.coerceIn(0, (shown.size - 1).coerceAtLeast(0))) }
                        }
                    }
                    // (No edge fade while scrolling: it made the top and bottom rows blink on every row change)
                    // Covers fade in one by one only when the Library opens. Another category or rows
                    // scrolled into view are simply there: changing category moves nothing
                    val entranceOver = rememberEntranceOver(Unit)
                    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides rowSpec) {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(cols),
                        state = gridState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(cellH * rows + gapY * (rows - 1) + padV * 2)
                            .onFocusChanged { gridFocused = it.hasFocus },
                        contentPadding = PaddingValues(horizontal = padH, vertical = padV),
                        verticalArrangement = Arrangement.spacedBy(gapY),
                        horizontalArrangement = Arrangement.spacedBy(gapX),
                        flingBehavior = androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior(gridState),
                    ) {
                        itemsIndexed(shown, key = { _, g -> g.key }) { i, g ->
                            CoverCell(
                                game = g,
                                sys = sysMap[g.systemId],
                                titleHeight = titleH,
                                selected = g.key == focused?.key,
                                modifier = Modifier
                                    .animateItem()
                                    // Fade + grow from the centre only: sliding would be cut at the grid's edge
                                    .enterAnim(i, key = filter, step = 24, dy = 0.dp, skip = entranceOver)
                                    // Nothing below the last row: Down stays put (instead of the
                                    // selection jumping sideways along the row)
                                    .onPreviewKeyEvent { e ->
                                        e.type == KeyEventType.KeyDown &&
                                            e.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_DPAD_DOWN &&
                                            i / cols == (shown.size - 1) / cols
                                    }
                                    .then(if (i == 0) Modifier.focusRequester(firstFocus) else Modifier),
                                onFocus = { focusedKey = g.key },
                                onFavorite = { onToggleFavorite(g) },
                                onLaunch = { onLaunch(g) },
                            )
                        }
                    }
                    }
                }
            }
        }
    }
}

@Composable
private fun CoverCell(
    game: Game,
    sys: SystemConfig?,
    titleHeight: androidx.compose.ui.unit.Dp,
    selected: Boolean,
    modifier: Modifier,
    onFocus: () -> Unit,
    onFavorite: () -> Unit,
    onLaunch: () -> Unit,
) {
    val titleAlpha = animateFloatAsState(if (selected) 1f else 0.5f, tween(Motion.FAST), label = "titleA")
    var focused by remember { mutableStateOf(false) }
    val f = animateFloatAsState(if (focused) 1f else 0f, Motion.select(focused), label = "coverF")
    val grayPaint = remember { androidx.compose.ui.graphics.Paint() }
    val shape = RoundedCornerShape(8.dp)
    Column(modifier) {
        // Steam style: the selected cover grows a little from its centre (the grid keeps room all
        // round) with a thin light frame; the others are black & white and see-through
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(0.72f)
                .graphicsLayer {
                    val s = 1f + 0.04f * f.value
                    scaleX = s; scaleY = s
                    alpha = 0.5f + 0.5f * f.value
                }
                .quietClickable(onFocusChange = { focused = it; if (it) onFocus() }, onLongClick = onFavorite, onClick = onLaunch)
                .drawWithContent {
                    drawContent()
                    if (f.value > 0.01f) {
                        val sw = 2.dp.toPx()
                        drawRoundRect(
                            Color.White.copy(alpha = 0.95f * f.value),
                            topLeft = Offset(sw / 2, sw / 2), size = androidx.compose.ui.geometry.Size(size.width - sw, size.height - sw),
                            cornerRadius = androidx.compose.ui.geometry.CornerRadius(8.dp.toPx() - sw / 2),
                            style = androidx.compose.ui.graphics.drawscope.Stroke(sw),
                        )
                    }
                }
                .clip(shape)
                // Black & white until selected
                .drawWithContent {
                    val c = f.value
                    if (c > 0.995f) { drawContent(); return@drawWithContent }
                    grayPaint.colorFilter = androidx.compose.ui.graphics.ColorFilter.colorMatrix(
                        androidx.compose.ui.graphics.ColorMatrix().apply { setToSaturation(c) }
                    )
                    drawContext.canvas.saveLayer(androidx.compose.ui.geometry.Rect(Offset.Zero, size), grayPaint)
                    drawContent()
                    drawContext.canvas.restore()
                }
        ) {
            GameArt(game, sys, Modifier.fillMaxSize(), letterSize = 40)
            // Soft shade at the bottom so the badges read on any cover
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(0.6f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.55f))
                )
            )
            Text(
                shortName(sys), color = Color.White, fontSize = 8.5.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.6.sp,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(7.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(systemColor(sys).copy(alpha = 0.85f))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
            if (game.favorite) Box(
                Modifier.align(Alignment.TopEnd).padding(6.dp).size(22.dp)
                    .clip(CircleShape).background(Color.Black.copy(alpha = 0.55f)),
                contentAlignment = Alignment.Center,
            ) { AppIcon(Ic.StarFilled, tint = Palette.Gold, size = 13.dp) }
            if (game.isNew()) Text(
                "NEW", color = Color.White, fontSize = 8.5.sp, fontWeight = FontWeight.ExtraBold,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(7.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Palette.Accent)
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            game.title, color = Palette.Text, fontSize = 12.sp, fontWeight = FontWeight.Bold, lineHeight = 15.sp,
            maxLines = 2, overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .height(titleHeight)
                .padding(horizontal = 3.dp)
                .graphicsLayer { alpha = titleAlpha.value },
        )
    }
}

/** Soft, slowly changing background: a tiny copy of the selected cover stretched full-screen. */
@Composable
private fun LibraryBackground(game: Game?, sysMap: Map<String, SystemConfig>) {
    val ctx = LocalContext.current
    Crossfade(targetState = game, animationSpec = tween(Motion.SLOW, easing = Motion.easing), label = "libBg") { g ->
        Box(Modifier.fillMaxSize()) {
            val art = g?.fanart ?: g?.cover
            if (art != null) {
                AsyncImage(
                    model = ImageRequest.Builder(ctx).data(File(art)).size(40).build(),
                    contentDescription = null, contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().graphicsLayer { alpha = 0.45f },
                )
            } else if (g != null) {
                Box(Modifier.fillMaxSize().background(Brush.radialGradient(listOf(systemColor(sysMap[g.systemId]).copy(alpha = 0.5f), Palette.Bg))))
            }
        }
    }
    Box(
        Modifier.fillMaxSize().background(
            Brush.verticalGradient(0f to Palette.Bg.copy(alpha = 0.55f), 0.35f to Palette.Bg.copy(alpha = 0.75f), 1f to Palette.Bg.copy(alpha = 0.95f))
        )
    )
}
