package com.retrohome.launcher

import android.view.KeyEvent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import kotlinx.coroutines.delay
import java.io.File
import kotlin.math.roundToInt

data class HomeActions(
    val launch: (HomeItem) -> Unit,
    val toggleFavorite: (Game) -> Unit,
    val unpin: (String) -> Unit,
    val sync: () -> Unit,
    val openDrawer: () -> Unit,
    val openLibrary: () -> Unit,
    val openSettings: () -> Unit,
    val openProfile: () -> Unit,
    val openSearch: () -> Unit,
    val cleanMemory: () -> Unit,
    val openPlayStore: () -> Unit,
    val changeMode: () -> Unit,
    /** Give an Android app your own name (also used to look up its SteamGridDB artwork). */
    val rename: (AppEntry) -> Unit = {},
    /** Artwork editor for a game or app (capsule, wide capsule, hero, logo from SteamGridDB). */
    val editArt: (HomeItem) -> Unit = {},
    /** Downloads page (Play Store installs & updates). */
    val openDownloads: () -> Unit = {},
    /** Tells the footer whether X on the selected tile means Favorite (games) or Rename (apps). */
    val onHeroApp: (Boolean) -> Unit = {},
    /** The selection settled on this item (its artwork fills the screen): "Screen colour" lights. */
    val onHeroSettled: (HomeItem?) -> Unit = {},
)

/** Every list card has the same fixed height, so the list can show an exact number of whole cards. */
private val CARD_H = 62.dp
private val CARD_GAP = 8.dp

private const val F_ALL = "all"
private const val F_FAV = "fav"
private const val F_APPS = "apps"

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun HomeScreen(
    items: List<HomeItem>,
    systems: List<SystemConfig>,
    profile: UserProfile,
    syncing: Boolean,
    cleaning: Boolean,
    island: IslandState,
    introDone: Boolean,
    focusTick: Int,
    actions: HomeActions,
    batteryPercent: Boolean = false,
) {
    var filter by rememberSaveable { mutableStateOf(F_ALL) }
    // Holding the handheld upright: the hero stacks (poster on top, info below) instead of side by side
    val config = androidx.compose.ui.platform.LocalConfiguration.current
    val portrait = config.screenHeightDp > config.screenWidthDp

    // Right rail: All (default), Favorites, each console, Android
    val filters = remember(items, systems) {
        buildList {
            add(F_ALL)
            if (items.any { it is HomeItem.GameItem && it.game.favorite }) add(F_FAV)
            systems.filter { s -> items.any { it is HomeItem.GameItem && it.game.systemId == s.id } }.forEach { add(it.id) }
            if (items.any { it is HomeItem.AppItem }) add(F_APPS)
        }
    }
    val activeFilter = if (filter in filters) filter else F_ALL

    val shown = remember(items, activeFilter) {
        when (activeFilter) {
            // All: everything, most recently played first
            F_ALL -> items
            F_FAV -> items.filter { it is HomeItem.GameItem && it.game.favorite }
            F_APPS -> items.filterIsInstance<HomeItem.AppItem>()
            else -> items.filter { it is HomeItem.GameItem && it.game.systemId == activeFilter }
        }
    }

    var heroKey by rememberSaveable { mutableStateOf<String?>(null) }
    val hero = shown.firstOrNull { it.key == heroKey } ?: shown.firstOrNull()
    val heroIndex = shown.indexOfFirst { it.key == hero?.key }.coerceAtLeast(0)
    val byKey = remember(items) { items.associateBy { it.key } }
    val heroIsApp = hero is HomeItem.AppItem
    LaunchedEffect(heroIsApp) { actions.onHeroApp(heroIsApp) }

    val mostPlayedKey = remember(items) {
        items.filterIsInstance<HomeItem.GameItem>().filter { it.game.playCount > 1 }.maxByOrNull { it.game.playCount }?.key
    }
    val recentKey = remember(items) { items.filter { it.lastUsed > 0 }.maxByOrNull { it.lastUsed }?.key }

    fun tag(item: HomeItem, long: Boolean = false): Pair<String, Color> = when {
        item is HomeItem.DealItem -> (if (long) "Play Store Sale" else item.deal.badge) to
            (if (item.deal.isFree) Palette.Green else Palette.Sale)
        item is HomeItem.AppItem -> (if (item.app.isGame) "Android Game" else "App") to Palette.Green
        item.key == recentKey -> (if (long) "Continue Playing" else "Last Played") to Color.White
        item.key == mostPlayedKey -> "Most Played" to Palette.Gold
        item is HomeItem.GameItem && item.game.isNew() -> "New" to Palette.Accent
        item is HomeItem.GameItem && item.game.favorite -> "Favorite" to Palette.Gold
        item is HomeItem.GameItem -> (if (long) item.system?.name ?: "Game" else shortName(item.system)) to systemColor(item.system)
        else -> "" to Color.White
    }

    // rowFocus sits on the game row itself, so it is always attached while the row exists (a single
    // tile can be scrolled away and disposed — pointing focus at it would crash). heroTileFocus is
    // on the selected tile and is only ever used through a guarded request.
    val rowFocus = remember { FocusRequester() }
    val heroTileFocus = remember { FocusRequester() }
    val playFocus = remember { FocusRequester() }

    // Focus the selected game; retried briefly because the list may still be laying out / scrolling
    var listFocused by remember { mutableStateOf(false) }
    val rootView = androidx.compose.ui.platform.LocalView.current
    suspend fun focusFirst() {
        repeat(5) { attempt ->
            delay(if (attempt == 0) 140L else 220L)
            if (listFocused && shown.isNotEmpty()) return
            // In touch mode the view refuses focus. A gamepad launcher leaves touch mode itself,
            // exactly like the first D-pad press would, so the very first press already acts.
            rootView.isFocusableInTouchMode = true
            if (!rootView.hasFocus()) rootView.requestFocusFromTouch()
            if (shown.isNotEmpty()) {
                if (runCatching { heroTileFocus.requestFocus() }.isFailure) runCatching { rowFocus.requestFocus() }
            } else {
                runCatching { playFocus.requestFocus() }
            }
        }
    }

    // Filter changed / order changed → back to the top, focus the first item
    LaunchedEffect(activeFilter, shown.firstOrNull()?.key, introDone) {
        heroKey = shown.firstOrNull()?.key
        listFocused = false

        if (introDone) focusFirst()
    }
    LaunchedEffect(focusTick) {
        if (focusTick == 0 || !introDone) return@LaunchedEffect
        listFocused = false
        focusFirst()
    }

    // Background & poster follow the selection only once it settles,
    // so fast D-pad scrolling never loads a stack of big images
    var settledKey by remember { mutableStateOf(hero?.key) }
    LaunchedEffect(hero?.key) {
        if (settledKey != null) delay(150)
        settledKey = hero?.key
    }
    LaunchedEffect(settledKey, byKey) { actions.onHeroSettled(settledKey?.let { byKey[it] }) }

    fun cycle(step: Int) {
        val i = filters.indexOf(activeFilter)
        filter = filters[(i + step + filters.size) % filters.size]
        Sfx.play(Sfx.S.TAB)
    }

    // Right panel (categories): pops out when you change category (L1/R1, tap) and slides away again
    // ~2.6 s after the last change, unless it has focus. It floats over the page, so nothing reflows.
    var rightOpen by remember { mutableStateOf(true) }
    var rightFocused by remember { mutableStateOf(false) }
    var rightPoke by remember { mutableIntStateOf(0) }
    LaunchedEffect(rightPoke, rightFocused, introDone) {
        if (!introDone || rightFocused) return@LaunchedEffect
        delay(2600)
        rightOpen = false
    }

    // The left panel is now the Steam-style side menu (SELECT / MENU), owned by MainActivity.

    // Height of the game row (title + capsules + name), measured: the category rail stops above it
    var rowBlockPx by remember { mutableIntStateOf(0) }
    val railBottom = if (rowBlockPx > 0 && shown.isNotEmpty()) {
        with(androidx.compose.ui.platform.LocalDensity.current) { rowBlockPx.toDp() } + 6.dp
    } else RAIL_BOTTOM

    Box(
        Modifier
            .fillMaxSize()
            .background(Palette.Bg)
            // Whenever focus enters the home screen (start-up, after touch, first D-pad press),
            // it lands on the first game tile instead of wherever the system guesses
            // Both targets are always attached when used: the row exists whenever shown isn't empty,
            // PLAY / SYNC NOW exist whenever it is
            .focusProperties { enter = { if (shown.isNotEmpty()) rowFocus else playFocus } }
            .focusGroup()
            .onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (e.nativeKeyEvent.keyCode) {
                    KeyEvent.KEYCODE_BUTTON_Y -> { actions.sync(); true }
                    KeyEvent.KEYCODE_BUTTON_X -> {
                        // Games: favourite. Android apps: the artwork editor
                        when (val h = hero) {
                            is HomeItem.GameItem -> actions.toggleFavorite(h.game)
                            is HomeItem.AppItem -> actions.editArt(h)
                            else -> Unit
                        }
                        true
                    }
                    KeyEvent.KEYCODE_BUTTON_L1 -> { cycle(-1); rightOpen = true; rightPoke++; true }
                    KeyEvent.KEYCODE_BUTTON_R1 -> { cycle(1); rightOpen = true; rightPoke++; true }
                    KeyEvent.KEYCODE_BUTTON_START -> { actions.openSettings(); true }
                    KeyEvent.KEYCODE_SEARCH -> { actions.openSearch(); true }
                    else -> false
                }
            }
    ) {
        HeroBackground(settledKey, byKey, heroIndex)
        Scrims()
        AccentGlow()

        // Bottom padding keeps the game row fully above the Steam-style footer. The page always keeps
        // room for the category rail on the right, so the rail can hide without anything reflowing.
        Box(Modifier.fillMaxSize().padding(start = 18.dp, end = 18.dp, top = 14.dp, bottom = FOOTER_H + 2.dp)) {
            // ---------- Centre ----------
            // Top bar and game row run edge to edge; only the hero part leaves room for the rail
            Column(Modifier.fillMaxSize()) {
                // Top bar: clock · dynamic island · search · RAM · performance · WiFi/battery · profile
                Row(
                    Modifier.fillMaxWidth().height(56.dp).enterAnim(1, play = introDone, dy = 0.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ClockView()
                    // Portrait: no room between the clock and the buttons, the island shows below
                    Box(Modifier.weight(1f).padding(horizontal = if (portrait) 4.dp else 12.dp), contentAlignment = Alignment.Center) {
                        if (!portrait) DynamicIsland(island)
                    }
                    val gap = if (portrait) 7.dp else 10.dp
                    TopCircle(onClick = actions.openSearch) { AppIcon(Ic.Search, size = 18.dp) }
                    Spacer(Modifier.width(gap))
                    // Downloads (Play Store): the app being downloaded with its progress; press for the page
                    DownloadButton(onClick = actions.openDownloads)
                    Spacer(Modifier.width(gap))
                    // Retroid performance mode: small round button, press to switch
                    PerfButton(onClick = actions.changeMode)
                    Spacer(Modifier.width(gap))
                    Box(Modifier.size(44.dp).glass(CircleShape), contentAlignment = Alignment.Center) {
                        StatusRing(rememberNetState(), rememberBattery(), rememberAirplaneMode(), alwaysPercent = batteryPercent)
                    }
                    Spacer(Modifier.width(gap))
                    TopCircle(onClick = actions.openProfile, pad = 3.dp) { Avatar(profile, 38) }
                }

                // Game info (tag · logo / title · details · PLAY)
                val heroInfo: @Composable (Modifier) -> Unit = { m ->
                    Column(m.enterAnim(2, play = introDone, dx = 0.dp, dy = 0.dp)) {
                        if (hero == null) {
                            EmptyHero(systems.isEmpty(), actions, playFocus)
                        } else {
                            AnimatedContent(
                                targetState = hero.key,
                                transitionSpec = { textFade() },
                                label = "heroText",
                            ) { key ->
                                val item = byKey[key] ?: hero
                                HeroText(item, tag(item, long = true), compact = !portrait)
                            }
                            Spacer(Modifier.height(if (portrait) 14.dp else 12.dp))
                            HeroButtons(hero, actions, playFocus)
                        }
                    }
                }
                // Poster (enters with a 3D turn). Never clipped while switching between box shapes
                // (PSP / NES / app icon…): the size change isn't clipped.
                val heroPoster: @Composable (Modifier) -> Unit = { m ->
                    Box(m.enterAnim(3, play = introDone, dy = 24.dp), contentAlignment = Alignment.Center) {
                        AnimatedContent(
                            // No poster when the wide artwork already fills the background
                            targetState = settledKey?.takeIf { k ->
                                when (val v = byKey[k]) {
                                    is HomeItem.GameItem -> v.game.fanart == null
                                    is HomeItem.AppItem -> v.art?.fanart == null
                                    else -> true
                                }
                            },
                            transitionSpec = {
                                fadeIn(tween(Motion.MEDIUM)).togetherWith(fadeOut(tween(Motion.FAST)))
                                    .using(androidx.compose.animation.SizeTransform(clip = false))
                            },
                            contentAlignment = Alignment.Center,
                            label = "poster",
                        ) { key -> Poster(key?.let { byKey[it] }) }
                    }
                }

                if (portrait) {
                    // Portrait: poster centred in the free space on top, the info right above the row
                    Column(Modifier.weight(1f).fillMaxWidth().padding(end = RAIL_W)) {
                        heroPoster(Modifier.weight(1f).fillMaxWidth())
                        heroInfo(Modifier.fillMaxWidth())
                        Spacer(Modifier.height(12.dp))
                    }
                } else {
                    // Steam Deck: the info sits on the game's own artwork (background); the big
                    // capsules below already show the cover, so there is no separate poster
                    Row(Modifier.weight(1f).fillMaxWidth().padding(end = RAIL_W), verticalAlignment = Alignment.CenterVertically) {
                        heroInfo(Modifier.weight(1f).padding(end = 10.dp))
                    }
                }

                // ---------- Bottom: row of game tiles ----------
                if (shown.isNotEmpty()) {
                    GameRow(
                        title = when (activeFilter) {
                            F_ALL -> "All Games"
                            F_FAV -> "Favorites"
                            F_APPS -> "Android"
                            else -> systems.firstOrNull { it.id == activeFilter }?.name ?: "Games"
                        },
                        items = shown,
                        heroIndex = heroIndex,
                        filterKey = activeFilter,
                        introDone = introDone,
                        rowFocus = rowFocus,
                        heroFocus = heroTileFocus,
                        onFocusChange = { listFocused = it },
                        onSelect = { heroKey = it.key },
                        // A / tap on a tile only selects it and moves to PLAY — games open from PLAY only
                        onLaunch = { heroKey = it.key; runCatching { playFocus.requestFocus() } },
                        tagColor = { tag(it).second },
                        // The category rail ends just above the row, whatever height the row has
                        modifier = Modifier.onSizeChanged { rowBlockPx = it.height },
                    )
                }
            }

            // Portrait: the dynamic island floats just under the top bar
            if (portrait) DynamicIsland(island, Modifier.align(Alignment.TopCenter).padding(top = 62.dp))

            // ---------- Right rail: categories (pops out on L1 / R1, hides by itself) ----------
            AnimatedVisibility(
                visible = rightOpen,
                modifier = Modifier.align(Alignment.TopEnd),
                // Fades in and out where it stands: changing category moves nothing on screen
                enter = fadeIn(tween(Motion.MEDIUM)),
                exit = fadeOut(tween(Motion.MEDIUM)),
            ) {
              // Sits between the top bar and the game row, so it never covers a tile. The dots keep a
              // comfortable size; when there are more categories than fit, the rail scrolls and always
              // follows the selected one (down and up), with faded edges hinting at more.
              Row(Modifier.fillMaxHeight().padding(top = 58.dp, bottom = railBottom).onFocusChanged { rightFocused = it.hasFocus }) {
                Spacer(Modifier.width(12.dp))
                androidx.compose.foundation.layout.BoxWithConstraints {
                  val count = filters.size.coerceAtLeast(1)
                  val dot = ((maxHeight - 12.dp - 6.dp * (count - 1)) / count).coerceIn(32.dp, 38.dp)
                  val railScroll = rememberScrollState()
                  val density = androidx.compose.ui.platform.LocalDensity.current
                  val stepPx = with(density) { (dot + 6.dp).toPx() }
                  val viewPx = with(density) { maxHeight.toPx() }
                  // Keep the selected category in view, centred when the list is longer than the rail
                  LaunchedEffect(activeFilter, rightOpen, count) {
                      val i = filters.indexOf(activeFilter).coerceAtLeast(0)
                      val target = (with(density) { 6.dp.toPx() } + i * stepPx + with(density) { dot.toPx() } / 2f - viewPx / 2f)
                          .toInt().coerceIn(0, railScroll.maxValue)
                      railScroll.animateScrollTo(target, tween(Motion.MEDIUM, easing = Motion.easing))
                  }
                  Column(
                    Modifier
                        .glass(PillShape)
                        .then(if (railScroll.maxValue > 0) Modifier.fadeEdges(top = if (railScroll.value > 0) 0.1f else 0f, bottom = if (railScroll.value < railScroll.maxValue) 0.1f else 0f) else Modifier)
                        .verticalScroll(railScroll)
                        .padding(vertical = 6.dp, horizontal = 5.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                  ) {
                    filters.forEach { f ->
                        val sys = systems.firstOrNull { it.id == f }
                        FilterDot(
                            label = when (f) { F_ALL -> "ALL"; F_FAV, F_APPS -> ""; else -> shortName(sys) },
                            icon = when (f) { F_FAV -> Ic.StarFilled; F_APPS -> Ic.Android; else -> null },
                            color = when (f) {
                                F_ALL -> Palette.Violet; F_FAV -> Color(0xFFB8860B)
                                F_APPS -> Color(0xFF138A52); else -> systemColor(sys)
                            },
                            selected = activeFilter == f,
                            dot = dot,
                        ) {
                            if (filter != f) Sfx.play(Sfx.S.TAB)
                            filter = f
                            rightPoke++
                        }
                    }
                  }
                }
              }
            }
        }

        // Invisible touch strip on the right edge (where the panel lives, above the game row):
        // tap to bring the category panel back
        if (!rightOpen) Box(
            Modifier.align(Alignment.TopEnd)
                .padding(top = 14.dp + 58.dp, bottom = FOOTER_H + 2.dp + railBottom)
                .width(22.dp).fillMaxHeight()
                .pointerInput(Unit) { detectTapGestures { rightOpen = true; rightPoke++ } }
        )
    }
}

/**
 * A side rail shown / hidden with the SELECT button. When hidden it slides out and the page widens
 * smoothly to fill the space; it can't take D-pad focus while hidden. The width animates in the
 * layout phase only, so nothing recomposes per frame.
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun SideRail(
    open: Boolean,
    alignEnd: Boolean,
    gap: Dp,
    onOpen: () -> Unit,
    allowFocusWhenHidden: Boolean = false,
    onFocusChange: (Boolean) -> Unit = {},
    content: @Composable () -> Unit,
) {
    val t = animateFloatAsState(if (open) 1f else 0f, spring(dampingRatio = 0.86f, stiffness = 220f), label = "rail")
    val dir = if (alignEnd) 1f else -1f
    Box(
        Modifier
            .fillMaxHeight()
            .layout { m, c ->
                val p = m.measure(c.copy(minWidth = 0))
                val min = 6.dp.toPx()
                val w = (min + (p.width + gap.toPx() - min) * t.value).roundToInt()
                layout(w, p.height) { p.placeRelative(if (alignEnd) w - p.width else 0, 0) }
            }
            // Hidden rail: the D-pad can't wander onto invisible buttons
            .focusProperties {
                enter = {
                    if (open || allowFocusWhenHidden) androidx.compose.ui.focus.FocusRequester.Default
                    else androidx.compose.ui.focus.FocusRequester.Cancel
                }
            }
            .onFocusChanged { onFocusChange(it.hasFocus) }
            .focusGroup()
    ) {
        Box(
            Modifier.fillMaxHeight().graphicsLayer {
                val v = t.value
                translationX = dir * (1f - v) * 72.dp.toPx()
                alpha = v
            }
        ) { content() }
        // Invisible touch strip along the screen edge (no visible marker): tap it to bring the rail back
        Box(
            Modifier
                .align(if (alignEnd) Alignment.CenterEnd else Alignment.CenterStart)
                .offset(x = if (alignEnd) 18.dp else (-18).dp)
                .size(width = 26.dp, height = 220.dp)
                .pointerInput(open) { if (!open) detectTapGestures { onOpen() } }
        )
    }
}

// ---------- Background: crossfade + slow zoom + parallax ----------
@Composable
private fun HeroBackground(key: String?, byKey: Map<String, HomeItem>, index: Int) {
    val t = rememberInfiniteTransition(label = "kenburns")
    val zoom = t.animateFloat(1.04f, 1.12f, infiniteRepeatable(tween(18_000, easing = LinearEasing), RepeatMode.Reverse), label = "zoom")
    val shift = animateFloatAsState(((index % 5) - 2) * 10f, spring(dampingRatio = 0.9f, stiffness = 60f), label = "parallax")
    val ctx = LocalContext.current
    Crossfade(targetState = key, animationSpec = tween(Motion.SLOW, easing = Motion.easing), label = "bg") { k ->
        val item = k?.let { byKey[it] }
        Box(
            Modifier.fillMaxSize().graphicsLayer {
                scaleX = zoom.value; scaleY = zoom.value
                translationX = shift.value * density
            }
        ) {
            // Soft background = a tiny decoded copy stretched to full screen. It reads as a blur
            // but costs almost nothing, unlike a full-screen blur re-rendered every frame.
            when (item) {
                is HomeItem.GameItem -> {
                    val wide = item.game.fanart
                    val art = wide ?: item.game.cover
                    if (art != null) AsyncImage(
                        model = ImageRequest.Builder(ctx).data(File(art)).apply { if (wide == null) size(48) }.build(),
                        contentDescription = null, contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize().graphicsLayer { alpha = if (wide == null) 0.7f else 1f },
                    ) else Box(Modifier.fillMaxSize().background(Brush.radialGradient(listOf(systemColor(item.system), Palette.Bg))))
                }
                is HomeItem.AppItem -> {
                    // SteamGridDB hero (sharp) or cover (soft) when found, else the icon as a soft wash
                    val wide = item.art?.fanart
                    val art = wide ?: item.art?.cover
                    if (art != null) {
                        AsyncImage(
                            model = ImageRequest.Builder(ctx).data(File(art)).apply { if (wide == null) size(48) }.build(),
                            contentDescription = null, contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize().graphicsLayer { alpha = if (wide == null) 0.7f else 1f },
                        )
                    } else {
                        val icon = rememberAppIcon(item.app.pkg, 16)
                        if (icon != null) Image(
                            icon, null, contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize().graphicsLayer { alpha = 0.5f },
                        )
                    }
                }
                is HomeItem.DealItem -> AsyncImage(
                    model = ImageRequest.Builder(ctx).data(item.deal.image).size(32).build(),
                    contentDescription = null, contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().graphicsLayer { alpha = 0.6f },
                )
                null -> {}
            }
        }
    }
}

@Composable
private fun Scrims() {
    Box(
        Modifier.fillMaxSize().background(
            Brush.horizontalGradient(
                0f to Color.Black.copy(alpha = 0.92f),
                0.42f to Color.Black.copy(alpha = 0.5f),
                0.72f to Color.Black.copy(alpha = 0.1f),
                1f to Color.Black.copy(alpha = 0.55f),
            )
        )
    )
    Box(
        Modifier.fillMaxSize().background(
            Brush.verticalGradient(
                0f to Color.Black.copy(alpha = 0.55f),
                0.22f to Color.Transparent,
                0.62f to Color.Transparent,
                1f to Color.Black.copy(alpha = 0.9f),
            )
        )
    )
}

/** Soft glow in the corners tinted by the current Retroid performance mode. */
@Composable
private fun AccentGlow() {
    Canvas(Modifier.fillMaxSize()) {
        val r1 = size.width * 0.55f
        drawCircle(
            Brush.radialGradient(listOf(Palette.Accent.copy(alpha = 0.16f), Color.Transparent), center = Offset.Zero, radius = r1),
            radius = r1, center = Offset.Zero,
        )
        val r2 = size.width * 0.45f
        val c2 = Offset(size.width, size.height)
        drawCircle(
            Brush.radialGradient(listOf(Palette.Violet.copy(alpha = 0.13f), Color.Transparent), center = c2, radius = r2),
            radius = r2, center = c2,
        )
    }
}

@Composable
private fun TagChip(text: String, color: Color, big: Boolean = false) {
    Text(
        text.uppercase(),
        color = Color.White,
        fontSize = if (big) 10.sp else 8.5.sp,
        fontWeight = FontWeight.ExtraBold,
        letterSpacing = if (big) 1.2.sp else 0.8.sp,
        maxLines = 1,
        modifier = Modifier
            .clip(PillShape)
            .background(color.copy(alpha = 0.28f))
            .border(1.dp, color.copy(alpha = 0.7f), PillShape)
            .padding(horizontal = if (big) 11.dp else 7.dp, vertical = if (big) 4.dp else 2.dp),
    )
}

@Composable
private fun HeroText(item: HomeItem, tag: Pair<String, Color>, compact: Boolean = false) {
    // compact (landscape, above the tall Steam Deck row): the tag moves next to the details line
    // and the logo / title get a little smaller, so everything fits with room to spare
    Column {
        if (!compact) {
            TagChip(tag.first, tag.second, big = true)
            Spacer(Modifier.height(12.dp))
        }
        val logo = when (item) {
            is HomeItem.GameItem -> item.game.logo
            is HomeItem.AppItem -> item.art?.logo
            else -> null
        }
        if (logo != null) {
            // Logo height kept modest so tag + logo + info + buttons always fit above the game row
            AsyncImage(
                model = File(logo), contentDescription = item.title,
                contentScale = ContentScale.Fit, alignment = Alignment.CenterStart,
                modifier = Modifier.height(if (compact) 58.dp else 76.dp).widthIn(max = 300.dp),
            )
        } else {
            Text(
                item.title,
                color = Palette.Text,
                fontSize = if (compact) 26.sp else 30.sp, lineHeight = if (compact) 30.sp else 34.sp,
                fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.8).sp,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 340.dp),
            )
        }
        Spacer(Modifier.height(if (compact) 8.dp else 10.dp))
        val meta = when (item) {
            is HomeItem.GameItem -> buildList {
                add(item.system?.name ?: "")
                formatSize(item.game.sizeBytes).takeIf { it.isNotEmpty() }?.let { add(it) }
                if (item.game.playCount > 0) add("${item.game.playCount}× played")
                timeAgo(item.game.lastPlayed).takeIf { it.isNotEmpty() }?.let { add(it) }
            }.filter { it.isNotEmpty() }.joinToString("  •  ")
            is HomeItem.AppItem -> (if (item.app.isGame) "Installed Android game" else "App on your home screen") +
                (timeAgo(item.pin.lastOpened).takeIf { it.isNotEmpty() }?.let { "  •  opened $it" } ?: "")
            is HomeItem.DealItem -> listOfNotNull(
                item.deal.oldPrice?.let { o -> "$o → ${if (item.deal.isFree) "Free" else item.deal.newPrice ?: "?"}" },
                item.deal.discount,
                item.deal.category,
            ).joinToString("  •  ")
        }
        if (compact) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TagChip(tag.first, tag.second)
                Spacer(Modifier.width(9.dp))
                Text(
                    meta, color = Palette.TextDim, fontSize = 12.sp, fontWeight = FontWeight.Medium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 380.dp),
                )
            }
        } else {
            Text(meta, color = Palette.TextDim, fontSize = 12.5.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium, modifier = Modifier.widthIn(max = 340.dp))
        }
    }
}

@Composable
private fun HeroButtons(hero: HomeItem, actions: HomeActions, playFocus: FocusRequester) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        val launch = { actions.launch(hero) }
        Row(
            Modifier
                .focusRequester(playFocus)
                .tvClickable(PillShape, 1.07f, glow = Color.White, onClick = launch)
                .background(Color.White)
                .padding(start = 8.dp, end = 20.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(26.dp).clip(CircleShape).background(Color.Black), contentAlignment = Alignment.Center) {
                AppIcon(Ic.Play, tint = Color.White, size = 13.dp)
            }
            Spacer(Modifier.width(9.dp))
            Text(
                when (hero) { is HomeItem.AppItem -> "OPEN"; is HomeItem.DealItem -> "VIEW IN PLAY STORE"; else -> "PLAY" },
                color = Color.Black, fontWeight = FontWeight.ExtraBold, fontSize = 12.5.sp, letterSpacing = 0.6.sp,
            )
        }
        Spacer(Modifier.width(14.dp))

        val second: Triple<Ic, String, () -> Unit>? = when (hero) {
            is HomeItem.GameItem -> Triple(
                if (hero.game.favorite) Ic.StarFilled else Ic.Star,
                if (hero.game.favorite) "FAVORITED" else "FAVORITE",
                { actions.toggleFavorite(hero.game) },
            )
            // Android apps: the artwork editor (rename lives inside it; pin / unpin in the Apps drawer)
            is HomeItem.AppItem -> Triple(Ic.Image, "EDIT", { actions.editArt(hero) })
            is HomeItem.DealItem -> null
        }
        if (second != null) {
            val starColor by animateColorAsState(
                if (hero is HomeItem.GameItem && hero.game.favorite) Palette.Gold else Color.White,
                tween(Motion.MEDIUM), label = "star",
            )
            val starScale = remember { Animatable(1f) }
            LaunchedEffect((hero as? HomeItem.GameItem)?.game?.favorite) {
                starScale.snapTo(0.6f)
                starScale.animateTo(1f, spring(dampingRatio = 0.35f, stiffness = 500f))
            }
            Row(
                Modifier
                    .tvClickable(PillShape, onClick = second.third)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AppIcon(second.first, tint = starColor, size = 17.dp, modifier = Modifier.graphicsLayer {
                    scaleX = starScale.value; scaleY = starScale.value
                })
                Spacer(Modifier.width(7.dp))
                Text(second.second, color = Palette.Text, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp, maxLines = 1, softWrap = false)
            }
        }
        // Games: their artwork can be edited too
        if (hero is HomeItem.GameItem) {
            Spacer(Modifier.width(4.dp))
            Row(
                Modifier
                    .tvClickable(PillShape) { actions.editArt(hero) }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AppIcon(Ic.Image, size = 17.dp)
                Spacer(Modifier.width(7.dp))
                Text("EDIT", color = Palette.Text, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp, maxLines = 1, softWrap = false)
            }
        }
    }
}

/** Centre poster: game cover / app icon / deal image, entering with a 3D turn. */
@Composable
private fun Poster(item: HomeItem?) {
    if (item == null) { Spacer(Modifier.width(1.dp)); return }
    val a = remember(item.key) { Animatable(0f) }
    LaunchedEffect(item.key) { a.animateTo(1f, spring(dampingRatio = 0.72f, stiffness = 170f)) }
    val anim = Modifier.graphicsLayer {
        val v = a.value
        rotationY = (1f - v) * -32f
        cameraDistance = 14f * density
        scaleX = 0.88f + 0.12f * v; scaleY = 0.88f + 0.12f * v
        alpha = v.coerceIn(0f, 1f)
        shadowElevation = 26.dp.toPx() * v
        shape = RoundedCornerShape(18.dp)
        clip = false
    }
    when (item) {
        is HomeItem.GameItem -> GameArt(
            item.game, item.system,
            anim
                .padding(horizontal = 6.dp)
                // Same shape as the console's real game box
                .width((172f * boxAspect(item.system?.presetKey)).coerceAtMost(220f).dp)
                .aspectRatio(boxAspect(item.system?.presetKey))
                .clip(RoundedCornerShape(18.dp))
                .border(1.dp, Palette.Border, RoundedCornerShape(18.dp)),
            letterSize = 64,
        )
        is HomeItem.DealItem -> AsyncImage(
            model = item.deal.image, contentDescription = null, contentScale = ContentScale.Crop,
            modifier = anim.padding(horizontal = 10.dp).size(150.dp).clip(RoundedCornerShape(36.dp)),
        )
        is HomeItem.AppItem -> {
            val cover = item.art?.cover
            if (cover != null) {
                // SteamGridDB cover, shaped like a game case (2:3)
                AsyncImage(
                    model = File(cover), contentDescription = item.title, contentScale = ContentScale.Crop,
                    modifier = anim
                        .padding(horizontal = 6.dp)
                        .width(115.dp)
                        .aspectRatio(2f / 3f)
                        .clip(RoundedCornerShape(18.dp))
                        .border(1.dp, Palette.Border, RoundedCornerShape(18.dp)),
                )
            } else {
                val icon = rememberAppIcon(item.app.pkg, 256)
                Box(
                    anim.padding(horizontal = 10.dp).size(150.dp).glass(RoundedCornerShape(36.dp), strong = true),
                    contentAlignment = Alignment.Center,
                ) { if (icon != null) Image(icon, null, Modifier.size(108.dp)) }
            }
        }
    }
}

@Composable
private fun EmptyHero(noSystems: Boolean, actions: HomeActions, focus: FocusRequester) {
    Column {
        Text(
            if (noSystems) "Welcome!" else "No games yet",
            color = Palette.Text, fontSize = 30.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.6).sp,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            if (noSystems) "Put your ROMs in a Roms/ folder (internal or SD card), then press Sync."
            else "Put ROMs in your configured folders, then press Sync (Y).",
            color = Palette.TextDim, fontSize = 13.sp,
        )
        Spacer(Modifier.height(16.dp))
        Text(
            "SYNC NOW",
            color = Color.Black, fontWeight = FontWeight.ExtraBold, fontSize = 12.5.sp,
            modifier = Modifier
                .focusRequester(focus)
                .tvClickable(PillShape, onClick = actions.sync)
                .background(Color.White)
                .padding(horizontal = 20.dp, vertical = 10.dp),
        )
    }
}

/** Gap between the tiles of the Home row. */
private val TILE_GAP = 12.dp
/** Rough width of one portrait (2:3) capsule; the real width fills the row with whole tiles. */
private val TILE_TARGET = 88.dp
/** Small, Steam-like corners. */
private val TILE_RADIUS = 8.dp
/** The game you played last leads the row as a wide Steam capsule, as wide as this many tiles. */
private const val WIDE_SPAN = 3

/**
 * Steam Deck row geometry, in whole pixels so every tile lands exactly on a slot: [n] portrait
 * (2:3) capsules with fixed gaps fill the row; the wide capsule covers [WIDE_SPAN] slots.
 */
private class RowGeo(val n: Int, val tile: Int, val height: Int, val gap: Int) {
    val pitch get() = tile + gap
    val wide get() = tile * WIDE_SPAN + gap * (WIDE_SPAN - 1)
    val width get() = tile * n + gap * (n - 1)
}

private fun rowGeo(widthPx: Int, density: androidx.compose.ui.unit.Density): RowGeo {
    val g = with(density) { TILE_GAP.roundToPx() }
    val target = with(density) { TILE_TARGET.roundToPx() }
    val n = ((widthPx + g).toFloat() / (target + g)).roundToInt().coerceAtLeast(WIDE_SPAN + 1)
    val tile = (widthPx - g * (n - 1)) / n
    return RowGeo(n, tile, (tile * 1.5f).roundToInt(), g)
}

/**
 * Bottom row of square game tiles (console style).
 * The row is exactly as wide as a whole number of tiles, so no tile is ever cut at the edges;
 * moving with the D-pad scrolls one whole tile, and a swipe snaps to whole tiles.
 * The focused tile lifts up with a glow (lift instead of growing, so nothing gets clipped).
 */
@Composable
private fun GameRow(
    title: String,
    items: List<HomeItem>,
    heroIndex: Int,
    filterKey: String,
    introDone: Boolean,
    rowFocus: FocusRequester,
    heroFocus: FocusRequester,
    onFocusChange: (Boolean) -> Unit,
    onSelect: (HomeItem) -> Unit,
    onLaunch: (HomeItem) -> Unit,
    tagColor: (HomeItem) -> Color,
    modifier: Modifier = Modifier,
) {
    val rowState = androidx.compose.foundation.lazy.rememberLazyListState()
    var rowFocused by remember { mutableStateOf(false) }
    // The tiles fade in one by one only the very first time the row appears (start-up). After
    // that — another category, tiles scrolling into view — they're simply there: nothing moves
    val entranceOver = rememberEntranceOver(Unit, play = introDone)
    // New category, or the order changed (e.g. you just played something): back to the start,
    // where the selection is. Without this the row stays scrolled and the selected tile is hidden.
    LaunchedEffect(filterKey, items.firstOrNull()?.key) { rowState.scrollToItem(0) }
    // Steam Deck: what you played / opened last leads the row as a wide capsule
    val wideKey = items.firstOrNull()?.takeIf { it.lastUsed > 0 && it !is HomeItem.DealItem }?.key
    val spans = remember(items, wideKey) { items.map { if (it.key == wideKey) WIDE_SPAN else 1 } }
    // Slot where each tile starts (the wide one takes WIDE_SPAN slots); last entry = all slots
    val slotStart = remember(spans) { spans.runningFold(0) { a, s -> a + s } }
    // Fades in (no rising from below: that would dip the row under the footer)
    androidx.compose.foundation.layout.BoxWithConstraints(modifier.fillMaxWidth().padding(top = 6.dp).enterAnim(5, play = introDone, dy = 0.dp)) {
      val density = androidx.compose.ui.platform.LocalDensity.current
      // Whole tiles from edge to edge: n portrait capsules with fixed gaps fill the row exactly, so
      // it runs right into the corner without ever showing a half tile
      val geo = rowGeo(constraints.maxWidth, density)
      val n = geo.n
      // The row reaches out to the screen edges (over the page margin), so a tile scrolling away
      // slides off the edge of the screen instead of being cut off inside the picture. Never more
      // than the gap, so at rest no sliver of the next tile peeks in.
      val extPx = minOf(with(density) { SCREEN_EDGE.roundToPx() }, geo.gap)
      val ext = with(density) { extPx.toDp() }
      val boxW = with(density) { (geo.width + extPx * 2).toDp() }
      val tileW = with(density) { geo.tile.toDp() }
      val wideW = with(density) { geo.wide.toDp() }
      val tileH = with(density) { geo.height.toDp() }
      val gap = with(density) { geo.gap.toDp() }
      val padPx = extPx.toFloat()
      val pitchPx = geo.pitch.toFloat()
      // Where the row may rest, in slots: a tile always starts exactly at the left edge, so the wide
      // capsule is either fully shown or fully gone — never half off the screen. When the list is
      // just a little longer than the screen, a bit of empty room at the end makes that possible.
      val hasWide = spans.firstOrNull() == WIDE_SPAN
      val totalSlots = slotStart.last()
      val extraEnd = if (hasWide && totalSlots - n in 1 until WIDE_SPAN) WIDE_SPAN - (totalSlots - n) else 0
      val maxPos = (totalSlots - n).coerceAtLeast(0) + extraEnd
      /** Resting place (slot) that shows the whole tile at [s] (covering [span] slots), closest to [cur]. */
      fun restFor(s: Int, span: Int, cur: Float): Int {
          val lo = (s + span - n).coerceAtLeast(0)
          val hi = s.coerceAtMost(maxPos)
          var best = -1
          var bestD = Float.MAX_VALUE
          for (p in lo..hi) {
              if (hasWide && p in 1 until WIDE_SPAN) continue
              val d = kotlin.math.abs(p - cur)
              if (d < bestD) { bestD = d; best = p }
          }
          return if (best >= 0) best else lo.coerceIn(0, maxPos)
      }
      /** The row's current scroll position, in slots (may be between two). */
      fun curSlots(): Float =
          (slotStart.getOrElse(rowState.firstVisibleItemIndex) { 0 } * geo.pitch + rowState.firstVisibleItemScrollOffset) / pitchPx
      // Scrolling always ends on a resting place: the selected tile comes to rest whole on screen,
      // moving the row as little as possible, so it never stops half-way between tiles — however
      // fast you press, even when a press interrupts the previous scroll
      val rowSpec = remember(padPx, pitchPx, n, slotStart, maxPos) {
          @OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
          object : androidx.compose.foundation.gestures.BringIntoViewSpec {
              override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
                  val cur = curSlots()
                  val span = ((size + geo.gap) / pitchPx).roundToInt().coerceIn(1, n)
                  val s = (cur + (offset - padPx) / pitchPx).roundToInt()
                  // Exact to the pixel (all sizes are whole pixels): a scroll that stopped a pixel
                  // short would leave a hairline of the tile before it at the edge
                  val d = (restFor(s, span, cur) - cur) * pitchPx
                  return if (kotlin.math.abs(d) < 0.5f) 0f else d
              }
          }
      }
      // Safety net: whenever the row comes to rest anywhere else (e.g. after a swipe), it glides to
      // the nearest resting place that still shows the whole selected tile
      LaunchedEffect(rowState, geo.pitch, n, heroIndex, slotStart, maxPos) {
          androidx.compose.runtime.snapshotFlow { rowState.isScrollInProgress }.collect { moving ->
              if (moving) return@collect
              val cur = curSlots()
              val p = restFor(slotStart.getOrElse(heroIndex) { 0 }, spans.getOrElse(heroIndex) { 1 }, cur)
              val delta = (p - cur) * pitchPx
              if (kotlin.math.abs(delta) >= 0.5f) runCatching { rowState.animateScrollBy(delta) }
          }
      }
      // The row is wider than the page (out to the screen edges), so it sticks out past the page
      // margin instead of being squeezed to fit
      Column(Modifier.wrapContentWidth(Alignment.Start, unbounded = true).offset(x = -ext)) {
        // Title on the left, counter on the right: they never collide while the title cross-fades
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.width(boxW).padding(start = ext + 2.dp, end = ext + 2.dp, bottom = 4.dp)) {
            AnimatedContent(
                targetState = title,
                transitionSpec = { textFade() },
                label = "rowTitle",
            ) { t ->
                Text(t.uppercase(), color = Palette.Text, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.4.sp, maxLines = 1, softWrap = false)
            }
            Spacer(Modifier.weight(1f))
            if (items.size > 1) {
                AnimatedContent(
                    targetState = heroIndex + 1,
                    transitionSpec = { textFade() },
                    label = "pos",
                ) { n -> Text("$n", color = Palette.Accent, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold) }
                Text(" / ${items.size}", color = Palette.TextFaint, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        // A fresh row per category: the old category's tiles don't animate out over the new ones
        androidx.compose.runtime.key(filterKey) {
          @OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
          androidx.compose.runtime.CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides rowSpec) {
            androidx.compose.foundation.lazy.LazyRow(
                state = rowState,
                // Tile + room all round for its little grow from the centre
                modifier = Modifier
                    .width(boxW)
                    .height(tileH + 12.dp)
                    .onFocusChanged { rowFocused = it.hasFocus; onFocusChange(it.hasFocus) }
                    // Nothing below the row (the footer isn't selectable): Down stays put instead of
                    // the selection jumping sideways
                    .onPreviewKeyEvent { e ->
                        e.type == KeyEventType.KeyDown && e.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_DPAD_DOWN
                    }
                    // The row is a focus group with its own requester: always present, so "focus the
                    // games" can never point at a tile that was scrolled away
                    .focusRequester(rowFocus)
                    .focusGroup(),
                contentPadding = PaddingValues(start = ext, end = ext + with(density) { (extraEnd * geo.pitch).toDp() }, top = 6.dp),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(gap),
                flingBehavior = androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior(rowState),
            ) {
                itemsIndexed(items, key = { _, it -> it.key }) { i, item ->
                    val wide = spans.getOrElse(i) { 1 } > 1
                    GameTile(
                        item = item,
                        wide = wide,
                        width = if (wide) wideW else tileW,
                        height = tileH,
                        selected = i == heroIndex,
                        modifier = Modifier
                            .animateItem()
                            // Fade in and grow a touch from the centre, one after another. No sliding at
                            // all: a tile moving down or sideways would be cut at the row's edges
                            .enterAnim(i, key = filterKey, play = introDone, dx = 0.dp, dy = 0.dp, step = 35, skip = entranceOver)
                            .then(if (i == heroIndex) Modifier.focusRequester(heroFocus) else Modifier),
                        onFocus = { onSelect(item) },
                        onClick = { onLaunch(item) },
                    )
                }
            }
          }
        }
        // Name of the selected game right under its tile (Steam style). It follows the tile as the
        // row moves, and never runs off the screen: near the right edge it lines up with the
        // tile's right side instead.
        val padPxInt = with(density) { ext.roundToPx() }
        val nameAlpha by animateFloatAsState(if (rowFocused) 1f else 0.55f, tween(Motion.FAST), label = "nameA")
        Box(Modifier.width(boxW).height(20.dp)) {
            androidx.compose.animation.Crossfade(
                targetState = items.getOrNull(heroIndex)?.title.orEmpty(),
                animationSpec = tween(Motion.FAST),
                label = "tileName",
            ) { name ->
                Text(
                    name,
                    color = Color.White.copy(alpha = nameAlpha), fontSize = 12.sp, fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.layout { measurable, constraints ->
                        val maxW = (constraints.maxWidth - padPxInt * 2).coerceAtLeast(0)
                        val p = measurable.measure(constraints.copy(minWidth = 0, maxWidth = maxW))
                        layout(constraints.maxWidth, p.height) {
                            val info = rowState.layoutInfo
                            val me = info.visibleItemsInfo.firstOrNull { it.index == heroIndex }
                            val tileX = if (me != null) me.offset - info.viewportStartOffset else padPxInt
                            val x = tileX.coerceIn(padPxInt, (constraints.maxWidth - padPxInt - p.width).coerceAtLeast(padPxInt))
                            p.place(x, 0)
                        }
                    },
                )
            }
        }
      }
    }
}

/**
 * One Steam Deck capsule, always the same size: a portrait (2:3) cover, or — for what you played
 * last — a wide capsule. The selected tile is in full colour, grows a little from its centre and
 * gets a thin light frame (dimmer while the focus is elsewhere, e.g. on PLAY); the others are
 * black & white and see-through. Its name shows under it (GameRow).
 */
@Composable
private fun GameTile(
    item: HomeItem,
    wide: Boolean,
    width: Dp,
    height: Dp,
    selected: Boolean,
    modifier: Modifier,
    onFocus: () -> Unit,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val f = animateFloatAsState(if (focused) 1f else 0f, Motion.select(focused), label = "tileF")
    val sel = animateFloatAsState(
        if (selected) 1f else 0f,
        if (selected) tween(Motion.MEDIUM, easing = Motion.easing) else tween(90),
        label = "tileSel",
    )
    val grayPaint = remember { androidx.compose.ui.graphics.Paint() }
    // The wide capsule grows less, so both kinds stick out about as far
    val grow = if (wide) 0.03f else 0.05f
    Box(
        modifier
            .size(width, height)
            .graphicsLayer {
                // Grows a little from its centre (the row keeps room all round). Games that aren't
                // selected are see-through, so the selected one clearly stands out
                val s = 1f + grow * f.value
                scaleX = s; scaleY = s
                alpha = 0.5f + 0.5f * maxOf(f.value, sel.value)
            }
            .quietClickable(onFocusChange = { focused = it; if (it) onFocus() }, onClick = onClick)
            // Thin light frame on the selected tile, drawn over the picture
            .drawWithContent {
                drawContent()
                val k = sel.value * (0.45f + 0.55f * f.value)
                if (k > 0.01f) {
                    val sw = 2.dp.toPx()
                    drawRoundRect(
                        Color.White.copy(alpha = 0.95f * k),
                        topLeft = Offset(sw / 2, sw / 2), size = androidx.compose.ui.geometry.Size(size.width - sw, size.height - sw),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(TILE_RADIUS.toPx() - sw / 2),
                        style = androidx.compose.ui.graphics.drawscope.Stroke(sw),
                    )
                }
            }
            .clip(RoundedCornerShape(TILE_RADIUS))
            // ...and black & white: the colour comes back as a game gets selected
            .drawWithContent {
                val c = maxOf(f.value, sel.value)
                if (c > 0.995f) { drawContent(); return@drawWithContent }
                grayPaint.colorFilter = androidx.compose.ui.graphics.ColorFilter.colorMatrix(
                    androidx.compose.ui.graphics.ColorMatrix().apply { setToSaturation(c) }
                )
                drawIntoCanvas { canvas ->
                    canvas.saveLayer(androidx.compose.ui.geometry.Rect(Offset.Zero, size), grayPaint)
                    drawContent()
                    canvas.restore()
                }
            },
    ) {
        when (item) {
            is HomeItem.GameItem -> {
                if (wide) WideGameArt(item) else PortraitGameArt(item)
                // Console badge (the wide capsule names the console in its own text when it has no art)
                Text(
                    shortName(item.system), color = Color.White, fontSize = 7.5.sp, fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(5.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(systemColor(item.system).copy(alpha = 0.9f))
                        .padding(horizontal = 4.dp, vertical = 1.dp),
                )
                if (item.game.isNew()) Box(
                    Modifier.align(Alignment.TopEnd).padding(6.dp).size(8.dp).clip(CircleShape).background(Palette.Accent)
                )
            }
            is HomeItem.AppItem -> {
                if (wide) WideAppArt(item) else PortraitAppArt(item)
                // Small app icon in the corner over real artwork, so you still recognise it at a glance
                val hasArt = if (wide) item.art?.let { it.wide ?: it.fanart ?: it.cover } != null else item.art?.cover != null
                if (hasArt) {
                    val icon = rememberAppIcon(item.app.pkg)
                    if (icon != null) Image(icon, null, Modifier.align(Alignment.BottomStart).padding(5.dp).size(18.dp).clip(RoundedCornerShape(5.dp)))
                }
            }
            is HomeItem.DealItem -> {
                AsyncImage(model = item.deal.image, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                Text(
                    item.deal.badge, color = Color.White, fontSize = 7.5.sp, fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(5.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(if (item.deal.isFree) Palette.Green else Palette.Sale)
                        .padding(horizontal = 4.dp, vertical = 1.dp),
                )
            }
        }
    }
}

// ---------- Capsule artwork (Steam Deck style) ----------

private val CapsuleBg = Color(0xFF12161D)
private val TitleShadow = androidx.compose.ui.graphics.Shadow(Color.Black.copy(alpha = 0.85f), Offset(0f, 1f), 8f)

/** A tiny copy of a picture stretched over the whole capsule: reads as a soft blur, costs nothing. */
@Composable
private fun SoftArt(data: Any, alpha: Float = 0.8f) {
    val ctx = LocalContext.current
    AsyncImage(
        model = remember(data) { ImageRequest.Builder(ctx).data(data).size(24).build() },
        contentDescription = null, contentScale = ContentScale.Crop,
        modifier = Modifier.fillMaxSize().graphicsLayer { this.alpha = alpha },
    )
}

/** App icon stretched over the capsule as a soft wash of its colours. */
@Composable
private fun SoftIcon(pkg: String) {
    val tiny = rememberAppIcon(pkg, 16)
    if (tiny != null) Image(
        tiny, null, contentScale = ContentScale.Crop,
        modifier = Modifier.fillMaxSize().graphicsLayer { alpha = 0.55f },
    )
}

/**
 * Portrait cover. Box art of any shape (square GBA boxes, wide SNES boxes…) is shown whole on a soft
 * copy of itself, never cropped; SteamGridDB covers are 2:3 and simply fill the capsule.
 */
@Composable
private fun PortraitGameArt(item: HomeItem.GameItem) {
    val cover = item.game.cover
    if (cover == null) {
        // No artwork: the console colours, the first letter and the name, like Steam's own placeholders
        Box(Modifier.fillMaxSize()) {
            GameArt(item.game, item.system, Modifier.fillMaxSize(), letterSize = 34)
            Text(
                item.title, color = Color.White, fontSize = 10.sp, lineHeight = 12.sp, fontWeight = FontWeight.Bold,
                maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                style = androidx.compose.ui.text.TextStyle(shadow = TitleShadow),
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(start = 6.dp, end = 6.dp, bottom = 22.dp),
            )
        }
        return
    }
    Box(Modifier.fillMaxSize().background(CapsuleBg)) {
        SoftArt(File(cover))
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.25f)))
        AsyncImage(model = File(cover), contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
    }
}

@Composable
private fun PortraitAppArt(item: HomeItem.AppItem) {
    val cover = item.art?.cover
    if (cover != null) {
        AsyncImage(model = File(cover), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        return
    }
    // No artwork: the icon on a wash of its own colours, with the name under it
    Box(Modifier.fillMaxSize().background(CapsuleBg)) {
        SoftIcon(item.app.pkg)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.15f), Color.Black.copy(alpha = 0.55f)))))
        Column(Modifier.fillMaxSize().padding(horizontal = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.weight(1f))
            val icon = rememberAppIcon(item.app.pkg)
            if (icon != null) Image(icon, null, Modifier.size(50.dp))
            Spacer(Modifier.height(10.dp))
            Text(
                item.title, color = Color.White, fontSize = 10.5.sp, lineHeight = 12.5.sp, fontWeight = FontWeight.Bold,
                maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier.height(26.dp),
            )
            Spacer(Modifier.weight(0.6f))
        }
    }
}

/** Wide capsule: the SteamGridDB wide grid, else the hero art with the logo, else a cover + name card. */
@Composable
private fun WideGameArt(item: HomeItem.GameItem) {
    val g = item.game
    when {
        g.wide != null -> AsyncImage(model = File(g.wide), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        g.fanart != null -> HeroCapsule(File(g.fanart), g.logo?.let { File(it) }, g.title)
        else -> WideCard(
            backdrop = {
                if (g.cover != null) SoftArt(File(g.cover))
                else Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(systemColor(item.system), Color.Black))))
            },
            art = { m ->
                Box(m.clip(RoundedCornerShape(6.dp)), contentAlignment = Alignment.Center) {
                    if (g.cover != null) AsyncImage(model = File(g.cover), contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                    else GameArt(g, item.system, Modifier.fillMaxSize(), letterSize = 34)
                }
            },
            title = g.title,
            sub = item.system?.name.orEmpty(),
        )
    }
}

@Composable
private fun WideAppArt(item: HomeItem.AppItem) {
    val a = item.art
    when {
        a?.wide != null -> AsyncImage(model = File(a.wide), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        a?.fanart != null -> HeroCapsule(File(a.fanart), a.logo?.let { File(it) }, item.title)
        else -> WideCard(
            backdrop = { if (a?.cover != null) SoftArt(File(a.cover)) else SoftIcon(item.app.pkg) },
            art = { m ->
                Box(m.clip(RoundedCornerShape(6.dp)), contentAlignment = Alignment.Center) {
                    if (a?.cover != null) {
                        AsyncImage(model = File(a.cover), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    } else {
                        val icon = rememberAppIcon(item.app.pkg, 256)
                        if (icon != null) Image(icon, null, Modifier.fillMaxSize(0.82f).aspectRatio(1f))
                    }
                }
            },
            title = item.title,
            sub = if (item.app.isGame) "Android game" else "App",
        )
    }
}

/** Hero art (wide background) with the game's logo on it — or its name when there is no logo. */
@Composable
private fun HeroCapsule(hero: File, logo: File?, title: String) {
    Box(Modifier.fillMaxSize().background(CapsuleBg)) {
        AsyncImage(model = hero, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        if (logo != null) {
            AsyncImage(
                model = logo, contentDescription = title, contentScale = ContentScale.Fit,
                modifier = Modifier.align(Alignment.Center).fillMaxWidth(0.6f).fillMaxHeight(0.52f),
            )
        } else {
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.45f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.7f))))
            Text(
                title, color = Color.White, fontSize = 17.sp, lineHeight = 20.sp, fontWeight = FontWeight.ExtraBold,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
                style = androidx.compose.ui.text.TextStyle(shadow = TitleShadow),
                modifier = Modifier.align(Alignment.BottomStart).padding(start = 12.dp, end = 12.dp, bottom = 24.dp),
            )
        }
    }
}

/** Wide card for things without wide artwork: soft backdrop, the cover / icon on the left, the name on the right. */
@Composable
private fun WideCard(
    backdrop: @Composable () -> Unit,
    art: @Composable (Modifier) -> Unit,
    title: String,
    sub: String,
) {
    Box(Modifier.fillMaxSize().background(CapsuleBg)) {
        backdrop()
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(Color.Black.copy(alpha = 0.2f), Color.Black.copy(alpha = 0.62f)))))
        Row(Modifier.fillMaxSize().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            art(Modifier.fillMaxHeight().aspectRatio(2f / 3f))
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    title, color = Color.White, fontSize = 17.sp, lineHeight = 20.sp, fontWeight = FontWeight.ExtraBold,
                    maxLines = 3, overflow = TextOverflow.Ellipsis,
                    style = androidx.compose.ui.text.TextStyle(shadow = TitleShadow),
                )
                if (sub.isNotEmpty()) {
                    Spacer(Modifier.height(5.dp))
                    Text(
                        sub.uppercase(), color = Color.White.copy(alpha = 0.7f), fontSize = 9.sp,
                        fontWeight = FontWeight.Bold, letterSpacing = 1.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/**
 * Single-card pager: a fixed, focusable frame; D-pad up/down (or a vertical swipe) slides the
 * previous / next card in. The frame never moves, so its glow and border are never clipped.
 */
@Composable
private fun CardPager(
    items: List<HomeItem>,
    index: Int,
    onIndex: (Int) -> Unit,
    tag: (HomeItem) -> Pair<String, Color>,
    focusRequester: FocusRequester,
    onFocusChange: (Boolean) -> Unit,
    onLaunch: (HomeItem) -> Unit,
    modifier: Modifier,
) {
    val i = index.coerceIn(0, items.lastIndex)
    val cur = items[i]
    var drag by remember { mutableStateOf(0f) }
    val glow = animateColorAsState(tag(cur).second, tween(Motion.MEDIUM), label = "pagerGlow")
    Box(
        modifier
            .fillMaxWidth()
            .height(CARD_H)
            .focusRequester(focusRequester)
            .onFocusChanged { onFocusChange(it.hasFocus) }
            .onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (e.nativeKeyEvent.keyCode) {
                    KeyEvent.KEYCODE_DPAD_DOWN -> { if (i < items.lastIndex) onIndex(i + 1); true }
                    KeyEvent.KEYCODE_DPAD_UP -> if (i > 0) { onIndex(i - 1); true } else false
                    else -> false
                }
            }
            .pointerInput(i, items.size) {
                detectVerticalDragGestures(
                    onDragStart = { drag = 0f },
                    onDragEnd = {
                        val t = 36.dp.toPx()
                        if (drag < -t && i < items.lastIndex) onIndex(i + 1)
                        else if (drag > t && i > 0) onIndex(i - 1)
                    },
                    onVerticalDrag = { change, d -> drag += d; change.consume() },
                )
            }
            .tvClickable(CardShape, 1.03f, glow = glow.value) { onLaunch(cur) }
            .background(Color(0xE6222631))
            .border(1.dp, Palette.Border, CardShape),
    ) {
        AnimatedContent(
            targetState = i,
            transitionSpec = {
                val down = targetState > initialState
                (slideInVertically(spring(dampingRatio = 0.82f, stiffness = 340f)) { if (down) it else -it } + fadeIn(tween(Motion.FAST)))
                    .togetherWith(slideOutVertically(tween(Motion.MEDIUM, easing = Motion.easing)) { if (down) -it else it } + fadeOut(tween(Motion.FAST)))
            },
            label = "pager",
        ) { idx ->
            val item = items.getOrNull(idx) ?: return@AnimatedContent
            val (label, color) = tag(item)
            FeedCardBody(item, label, color)
        }
    }
}

/** Card content only (thumbnail, tag, title) — the frame and focus belong to the pager. */
@Composable
private fun FeedCardBody(item: HomeItem, tag: String, tagColor: Color) {
    Row(Modifier.fillMaxSize().padding(7.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(3.dp).height(22.dp).clip(PillShape).background(tagColor))
        Spacer(Modifier.width(6.dp))
        val thumb = Modifier.size(46.dp).clip(RoundedCornerShape(12.dp))
        when (item) {
            is HomeItem.GameItem -> GameArt(item.game, item.system, thumb, letterSize = 18)
            is HomeItem.AppItem -> {
                val icon = rememberAppIcon(item.app.pkg)
                Box(thumb.background(Color(0x1AFFFFFF)), contentAlignment = Alignment.Center) {
                    if (icon != null) Image(icon, null, Modifier.size(38.dp))
                }
            }
            is HomeItem.DealItem -> AsyncImage(
                model = item.deal.image, contentDescription = null, contentScale = ContentScale.Crop, modifier = thumb,
            )
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            TagChip(tag, tagColor)
            Spacer(Modifier.height(4.dp))
            Text(
                item.title, color = Palette.Text, fontSize = 12.5.sp, fontWeight = FontWeight.Bold,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun FeedCard(
    item: HomeItem,
    tag: String,
    tagColor: Color,
    selected: Boolean,
    modifier: Modifier,
    onSelect: () -> Unit,
    onLaunch: () -> Unit,
) {
    // Both only read while drawing → selecting a card never re-lays-out or recomposes it per frame
    val bg = animateColorAsState(if (selected) Color(0xE6222631) else Palette.Glass, tween(Motion.MEDIUM), label = "bg")
    val bar = animateFloatAsState(if (selected) 1f else 0f, spring(dampingRatio = 0.6f, stiffness = 420f), label = "bar")
    Row(
        modifier
            .fillMaxWidth()
            .height(CARD_H)
            .tvClickable(CardShape, 1.03f, glow = tagColor, onFocus = onSelect) { if (selected) onLaunch() else onSelect() }
            .drawBehind { drawRect(bg.value) }
            .border(1.dp, Palette.Border, CardShape)
            .padding(7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Accent bar that grows when the card is selected
        Box(
            Modifier
                .width(3.dp)
                .height(22.dp)
                .graphicsLayer { scaleY = bar.value; alpha = bar.value }
                .clip(PillShape)
                .background(tagColor)
        )
        Spacer(Modifier.width(6.dp))
        val thumb = Modifier.size(46.dp).clip(RoundedCornerShape(12.dp))
        when (item) {
            is HomeItem.GameItem -> GameArt(item.game, item.system, thumb, letterSize = 18)
            is HomeItem.AppItem -> {
                val icon = rememberAppIcon(item.app.pkg)
                Box(thumb.background(Color(0x1AFFFFFF)), contentAlignment = Alignment.Center) {
                    if (icon != null) Image(icon, null, Modifier.size(38.dp))
                }
            }
            is HomeItem.DealItem -> AsyncImage(
                model = item.deal.image, contentDescription = null, contentScale = ContentScale.Crop, modifier = thumb,
            )
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            TagChip(tag, tagColor)
            Spacer(Modifier.height(4.dp))
            Text(
                item.title, color = Palette.Text, fontSize = 12.5.sp, fontWeight = FontWeight.Bold,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Width kept free on the right of the page for the (auto-hiding) category rail. */
private val RAIL_W = 60.dp

/** The category rail ends this far above the bottom: just above the game row (title + tiles). */
private val RAIL_BOTTOM = 152.dp

/** Room for the biggest centre poster: game box ≤ 220 dp + 12 dp padding. */
private val POSTER_SLOT = 236.dp

/** Side room in the game row: the selected tile grows 6 % (≈ 2.5 dp per side) and must stay inside. */
private val ROW_PAD = 6.dp

/** The page margin left and right: the game row reaches out over it to the screen edges. */
private val SCREEN_EDGE = 18.dp

/**
 * Retroid performance mode as a small round button: the bolt in the mode's colour, with three arc
 * segments around it for the level (Standard 1 · Performance 2 · High 3) that fill smoothly when
 * the mode changes. Press to switch; the island names the new mode.
 */
@Composable
private fun PerfButton(onClick: () -> Unit) {
    val level = when (currentPerfMode) { PerfMode.STANDARD -> 1; PerfMode.PERFORMANCE -> 2; PerfMode.HIGH -> 3; null -> 0 }
    val segs = (1..3).map { i ->
        animateFloatAsState(
            if (i <= level) 1f else 0f,
            tween(Motion.MEDIUM, delayMillis = (i - 1) * 70, easing = Motion.easing), label = "perfSeg$i",
        )
    }
    Box(
        Modifier
            .size(44.dp)
            .tvClickable(CircleShape, 1.1f, glow = Palette.Accent, onClick = onClick)
            .glass(CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(36.dp)) {
            val sw = 2.6.dp.toPx()
            val tl = Offset(sw / 2, sw / 2)
            val sz = Size(size.width - sw, size.height - sw)
            val stroke = Stroke(sw, cap = StrokeCap.Round)
            // three 100° segments with small gaps, starting at the bottom-left
            for (i in 0..2) {
                val start = 135f + i * 90f + 4f
                drawArc(Color.White.copy(alpha = 0.14f), start, 82f, false, tl, sz, style = stroke)
                val v = segs[i].value
                if (v > 0.01f) drawArc(Palette.Accent, start, 82f * v, false, tl, sz, style = stroke)
            }
        }
        AppIcon(Ic.Bolt, tint = Palette.Accent, size = 17.dp)
    }
}

/**
 * RAM in use: a ring that fills (green → gold → red) with the percentage inside.
 * Press it to close background apps (first press arms, second press cleans); while cleaning a
 * bright arc sweeps around, then the ring drains to the new value.
 */
@Composable
private fun RamButton(cleaning: Boolean, onClick: () -> Unit) {
    val usage = rememberMemoryUsage(cleaning)
    val shown = animateFloatAsState(usage, tween(1200, easing = Motion.easing), label = "ram")
    val color = animateColorAsState(
        when { usage > 0.85f -> Palette.Accent; usage > 0.65f -> Palette.Gold; else -> Palette.Green },
        tween(Motion.SLOW), label = "ramColor",
    )
    val sweep = if (cleaning) {
        rememberInfiniteTransition(label = "ramClean").animateFloat(0f, 360f, infiniteRepeatable(tween(700, easing = LinearEasing)), label = "sweep")
    } else null
    Box(
        Modifier
            .size(44.dp)
            .tvClickable(CircleShape, 1.1f, glow = Palette.Green, onClick = onClick)
            .glass(CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(36.dp)) {
            val sw = 2.6.dp.toPx()
            val tl = Offset(sw / 2, sw / 2)
            val sz = Size(size.width - sw, size.height - sw)
            val stroke = Stroke(sw, cap = StrokeCap.Round)
            drawArc(Color.White.copy(alpha = 0.14f), 0f, 360f, false, tl, sz, style = stroke)
            if (sweep != null) drawArc(Color.White, sweep.value - 90f, 100f, false, tl, sz, style = stroke)
            else drawArc(color.value, -90f, 360f * shown.value, false, tl, sz, style = stroke)
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                if (usage > 0f) "${(usage * 100).roundToInt()}" else "–",
                color = Palette.Text, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, softWrap = false,
            )
            Text("RAM", color = Palette.TextDim, fontSize = 6.5.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.4.sp, maxLines = 1, softWrap = false)
        }
    }
}

/** Round glass button for the top bar (all three top-right items share this size). */
@Composable
private fun TopCircle(onClick: () -> Unit, pad: Dp = 0.dp, content: @Composable () -> Unit) {
    Box(
        Modifier
            .size(44.dp)
            .tvClickable(CircleShape, 1.1f, onClick = onClick)
            .glass(CircleShape)
            .padding(pad),
        contentAlignment = Alignment.Center,
    ) { content() }
}

@Composable
private fun FilterDot(label: String, icon: Ic?, color: Color, selected: Boolean, dot: Dp = 38.dp, onClick: () -> Unit) {
    val ring = animateColorAsState(if (selected) Color.White else Color.Transparent, tween(Motion.MEDIUM), label = "dot")
    // Calm size change, no bounce: changing category shouldn't make anything jump
    val s = animateFloatAsState(if (selected) 1f else 0.86f, tween(Motion.FAST, easing = Motion.easing), label = "dotS")
    Box(
        Modifier
            .size(dot)
            .graphicsLayer { scaleX = s.value; scaleY = s.value }
            .drawBehind {
                drawCircle(ring.value, radius = size.minDimension / 2 - 1.dp.toPx(), style = Stroke(2.dp.toPx()))
            }
            .padding(3.dp)
            .tvClickable(CircleShape, 1.12f, glow = color, onClick = onClick)
            .background(Brush.linearGradient(listOf(color, color.copy(alpha = 0.6f)))),
        contentAlignment = Alignment.Center,
    ) {
        if (icon != null) AppIcon(icon, tint = Color.White, size = 15.dp)
        else Text(label, color = Color.White, fontSize = 8.5.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
    }
}

/** Sync icon that spins only while syncing (no animation clock running when idle). */
@Composable
fun SyncGlyph(syncing: Boolean) {
    if (syncing) {
        val t = rememberInfiniteTransition(label = "spin")
        val rot = t.animateFloat(0f, 360f, infiniteRepeatable(tween(850, easing = LinearEasing)), label = "rot")
        AppIcon(Ic.Sync, size = 20.dp, modifier = Modifier.graphicsLayer { rotationZ = rot.value })
    } else {
        AppIcon(Ic.Sync, size = 20.dp)
    }
}

/**
 * Clean-memory button: a ring showing RAM usage with sparkles inside.
 * While cleaning, a bright arc sweeps around and the sparkles pulse; afterwards the ring drains smoothly.
 */
@Composable
fun MemoryGauge(cleaning: Boolean) {
    val usage = rememberMemoryUsage(cleaning)
    val shown = animateFloatAsState(usage, tween(1200, easing = Motion.easing), label = "mem")
    val color = animateColorAsState(
        when { usage > 0.85f -> Palette.Accent; usage > 0.65f -> Palette.Gold; else -> Palette.Green },
        tween(Motion.SLOW), label = "memColor",
    )
    val sweep = if (cleaning) {
        rememberInfiniteTransition(label = "clean").animateFloat(0f, 360f, infiniteRepeatable(tween(700, easing = LinearEasing)), label = "sweep")
    } else null
    val pulse = if (cleaning) {
        rememberInfiniteTransition(label = "pulse").animateFloat(0.8f, 1.15f, infiniteRepeatable(tween(420), RepeatMode.Reverse), label = "p")
    } else null
    Box(contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(24.dp)) {
            val sw = 2.2.dp.toPx()
            val tl = Offset(sw / 2, sw / 2)
            val sz = Size(size.width - sw, size.height - sw)
            val stroke = Stroke(sw, cap = StrokeCap.Round)
            drawArc(Color.White.copy(alpha = 0.15f), 0f, 360f, false, tl, sz, style = stroke)
            if (sweep != null) drawArc(Color.White, sweep.value - 90f, 100f, false, tl, sz, style = stroke)
            else drawArc(color.value, -90f, 360f * shown.value, false, tl, sz, style = stroke)
        }
        AppIcon(
            Ic.Clean, size = 11.dp, tint = Palette.Text,
            modifier = Modifier.graphicsLayer { val p = pulse?.value ?: 1f; scaleX = p; scaleY = p },
        )
    }
}

@Composable
fun Avatar(profile: UserProfile, sizeDp: Int) {
    Box(
        Modifier
            .size(sizeDp.dp)
            .clip(CircleShape)
            .background(Brush.linearGradient(listOf(Palette.Accent, Palette.Violet))),
        contentAlignment = Alignment.Center,
    ) {
        if (profile.photo != null) {
            AsyncImage(model = File(profile.photo), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Text(
                profile.name.take(1).uppercase(),
                color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = (sizeDp * 0.42f).sp,
            )
        }
    }
}
