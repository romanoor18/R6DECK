package com.retrohome.launcher

import android.view.KeyEvent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** What the artwork editor edits: one game or app. */
data class ArtTarget(
    /** Key in the custom-art store ("a:<package>" / "g:<system>|<path>"). */
    val key: String,
    /** Shown, and searched on SteamGridDB. */
    val name: String,
    val isApp: Boolean,
    /** Apps: the package (for its icon). */
    val pkg: String?,
    /** The automatic artwork (what shows when you haven't picked anything). */
    val auto: Map<ArtSlot, String?>,
)

/** Tabs, as on the Steam Deck: the four kinds of artwork, then MANAGE (null). */
private val TABS: List<ArtSlot?> = listOf(ArtSlot.CAPSULE, ArtSlot.WIDE, ArtSlot.HERO, ArtSlot.LOGO, null)

private class AssetList {
    val items = mutableStateListOf<SteamGridDb.Asset>()
    var page by mutableIntStateOf(0)
    var loading by mutableStateOf(false)
    var end by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
}

/**
 * Artwork editor (Steam Deck style): pick the capsule, wide capsule, hero and logo for one game or
 * app from everything SteamGridDB has for it — or a picture from your gallery — L1 / R1 switches
 * the tab, A puts the picture on, X takes one from the gallery, Y searches another game on
 * SteamGridDB, B goes back. MANAGE shows what's on now, with "automatic" and "hide".
 */
@Composable
fun ArtEditorScreen(
    target: ArtTarget,
    custom: CustomArt?,
    apiKey: String,
    /** URL of the picture being downloaded right now (shows a spinner on it). */
    applying: String?,
    onApply: (ArtSlot, SteamGridDb.Asset) -> Unit,
    onGallery: (ArtSlot) -> Unit,
    onAuto: (ArtSlot) -> Unit,
    onHide: (ArtSlot) -> Unit,
    onGame: (Int, String) -> Unit,
    onRename: (() -> Unit)?,
    onBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val style = rememberPadStyle()
    var tab by remember(target.key) { mutableIntStateOf(0) }
    var showSearch by remember { mutableStateOf(false) }
    // Something has focus from the start (also opened by touch, also offline with an empty grid);
    // the grid takes it over as soon as its pictures are there
    val headerFocus = remember { FocusRequester() }
    val rootView = androidx.compose.ui.platform.LocalView.current
    LaunchedEffect(target.key) {
        delay(120)
        rootView.isFocusableInTouchMode = true
        if (!rootView.hasFocus()) rootView.requestFocusFromTouch()
        runCatching { headerFocus.requestFocus() }
    }

    // ---- Which SteamGridDB game: your choice, else the same match the automatic lookup makes ----
    var game by remember(target.key) {
        mutableStateOf(custom?.takeIf { it.sgdbId != 0 }?.let { it.sgdbId to (it.sgdbName ?: target.name) })
    }
    var gameStatus by remember(target.key) { mutableStateOf("") }
    LaunchedEffect(target.key) {
        if (game != null) return@LaunchedEffect
        if (apiKey.isBlank()) { gameStatus = "Set a SteamGridDB API key in Settings"; return@LaunchedEffect }
        gameStatus = "Looking it up on SteamGridDB…"
        gameStatus = try {
            val g = withContext(Dispatchers.IO) { ArtFetcher.bestGame(SteamGridDb(apiKey), target.name, target.isApp) }
            game = g
            if (g == null) "Not found on SteamGridDB — press Y to search" else ""
        } catch (e: SteamGridDb.NetworkError) {
            "No internet — SteamGridDB needs a connection"
        } catch (e: SteamGridDb.AuthError) {
            "Invalid SteamGridDB API key"
        } catch (e: Exception) {
            "Couldn't reach SteamGridDB"
        }
    }

    // ---- The pictures of each tab, page by page ----
    val lists = remember(game?.first) { ArtSlot.entries.associateWith { AssetList() } }
    fun loadMore(slot: ArtSlot) {
        val l = lists.getValue(slot)
        val g = game ?: return
        if (l.loading || l.end) return
        l.loading = true
        l.error = null
        scope.launch {
            try {
                val page = withContext(Dispatchers.IO) { SteamGridDb(apiKey).assets(slot, g.first, l.page) }
                l.items.addAll(page.filter { a -> l.items.none { it.id == a.id } })
                l.page++
                if (page.isEmpty()) l.end = true
            } catch (e: SteamGridDb.NetworkError) {
                l.error = "No internet"
            } catch (e: SteamGridDb.AuthError) {
                l.error = "Invalid SteamGridDB API key"
            } catch (e: Exception) {
                l.error = "Couldn't load from SteamGridDB"
            } finally {
                l.loading = false
            }
        }
    }
    LaunchedEffect(game?.first, tab) {
        val slot = TABS[tab] ?: return@LaunchedEffect
        val l = lists.getValue(slot)
        if (l.items.isEmpty() && !l.end) loadMore(slot)
    }

    fun switchTab(step: Int) {
        tab = (tab + step + TABS.size) % TABS.size
        Sfx.play(Sfx.S.TAB)
    }

    // A tab with nothing to select (still loading, nothing found) must not leave the page without
    // focus — L1 / R1 / B would stop working — so the Search button takes it then
    var anyFocus by remember { mutableStateOf(false) }
    LaunchedEffect(tab, showSearch) {
        repeat(3) {
            delay(350)
            if (!anyFocus && !showSearch) runCatching { headerFocus.requestFocus() }
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .onFocusChanged { anyFocus = it.hasFocus }
            .onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (e.nativeKeyEvent.keyCode) {
                    KeyEvent.KEYCODE_BUTTON_L1 -> { switchTab(-1); true }
                    KeyEvent.KEYCODE_BUTTON_R1 -> { switchTab(1); true }
                    KeyEvent.KEYCODE_BUTTON_Y -> { Sfx.play(Sfx.S.MODAL_SHOW); showSearch = true; true }
                    KeyEvent.KEYCODE_BUTTON_X -> { TABS[tab]?.let { onGallery(it) }; TABS[tab] != null }
                    KeyEvent.KEYCODE_BUTTON_B -> { onBack(); true }
                    else -> false
                }
            }
            .padding(start = 22.dp, end = 22.dp, top = 12.dp, bottom = 8.dp),
    ) {
        // ---------- Header: what you're editing · which SteamGridDB game ----------
        Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
            // (All on the left: the middle stays free for notifications)
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                Text("Artwork", color = Palette.Text, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.3).sp)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(target.name, color = Palette.TextDim, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 150.dp))
                    val line = game?.let { "SteamGridDB: ${it.second}" } ?: gameStatus
                    if (line.isNotEmpty()) Text(
                        "  ·  $line",
                        color = if (game != null) Palette.TextDim else Palette.Gold, fontSize = 11.sp,
                        fontWeight = if (game != null) FontWeight.Normal else FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 230.dp),
                    )
                }
            }
            HintPill("Y", "Search", style, Modifier.focusRequester(headerFocus)) { Sfx.play(Sfx.S.MODAL_SHOW); showSearch = true }
            if (onRename != null) {
                Spacer(Modifier.width(8.dp))
                HintPill(null, "Rename", style, onClick = onRename)
            }
        }

        // ---------- Tabs: L1 · CAPSULE · WIDE CAPSULE · HERO · LOGO · MANAGE · R1 ----------
        // (Touch only: with the controller L1 / R1 switch tabs, so the D-pad never stops up here)
        Row(Modifier.fillMaxWidth().height(40.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.touchOnly { switchTab(-1) }) { BtnGlyph("L1", style) }
            Spacer(Modifier.weight(1f))
            TABS.forEachIndexed { i, s ->
                val on = i == tab
                val bg by animateColorAsState(if (on) Color.White.copy(alpha = 0.16f) else Color.Transparent, tween(Motion.FAST), label = "tab")
                Text(
                    s?.tab ?: "MANAGE",
                    color = if (on) Color.White else Palette.TextDim, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.sp,
                    modifier = Modifier
                        .clip(PillShape)
                        .background(bg)
                        .touchOnly { if (tab != i) { tab = i; Sfx.play(Sfx.S.TAB) } }
                        .padding(horizontal = 14.dp, vertical = 7.dp),
                )
                Spacer(Modifier.width(4.dp))
            }
            Spacer(Modifier.weight(1f))
            Box(Modifier.touchOnly { switchTab(1) }) { BtnGlyph("R1", style) }
        }
        Spacer(Modifier.height(6.dp))

        Box(Modifier.fillMaxWidth().weight(1f)) {
            val slot = TABS[tab]
            if (slot == null) {
                ManageTab(target, custom, onAuto, onHide, onGallery, onChoose = { s -> tab = TABS.indexOf(s); Sfx.play(Sfx.S.TAB) })
            } else {
                AssetGrid(
                    slot = slot,
                    list = lists.getValue(slot),
                    current = custom?.sources?.get(slot),
                    applying = applying,
                    status = if (game == null) gameStatus else null,
                    onApply = { onApply(slot, it) },
                    onNearEnd = { loadMore(slot) },
                )
            }
        }
    }

    if (showSearch) GameSearchDialog(
        initial = target.name,
        apiKey = apiKey,
        onPick = { id, name ->
            showSearch = false
            game = id to name
            gameStatus = ""
            onGame(id, name)
        },
        onDismiss = { Sfx.play(Sfx.S.MODAL_HIDE); showSearch = false },
    )
}

/** Tap target the D-pad never lands on. */
private fun Modifier.touchOnly(onClick: () -> Unit): Modifier = composed {
    this
        .focusProperties { canFocus = false }
        .clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null, onClick = onClick)
}

/** Small header button with an optional controller glyph. */
@Composable
private fun HintPill(glyph: String?, label: String, style: PadStyle, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        modifier
            .tvClickable(PillShape, onClick = onClick)
            .background(Color.White.copy(alpha = 0.08f))
            .padding(start = if (glyph != null) 6.dp else 14.dp, end = 14.dp, top = 5.dp, bottom = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (glyph != null) { BtnGlyph(glyph, style, 20.dp); Spacer(Modifier.width(6.dp)) }
        Text(label, color = Palette.Text, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
    }
}

/** Grid of everything SteamGridDB has of one kind, loading more as you reach the end. */
@Composable
private fun AssetGrid(
    slot: ArtSlot,
    list: AssetList,
    current: String?,
    applying: String?,
    status: String?,
    onApply: (SteamGridDb.Asset) -> Unit,
    onNearEnd: () -> Unit,
) {
    val cols = when (slot) { ArtSlot.CAPSULE -> 7; ArtSlot.WIDE -> 3; ArtSlot.HERO -> 2; ArtSlot.LOGO -> 4 }
    val aspect = when (slot) { ArtSlot.CAPSULE -> 2f / 3f; ArtSlot.WIDE -> 920f / 430f; ArtSlot.HERO -> 1920f / 620f; ArtSlot.LOGO -> 16f / 9f }
    val gridFocus = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    // Land on the first picture as soon as there are some (and whenever the tab changes)
    LaunchedEffect(slot, list.items.isNotEmpty()) {
        if (list.items.isEmpty()) return@LaunchedEffect
        repeat(4) { delay(if (it == 0) 60L else 140L); if (focused) return@LaunchedEffect; runCatching { gridFocus.requestFocus() } }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val gap = 10.dp
        val cellW = (maxWidth - gap * (cols - 1) - 12.dp) / cols
        val cellH = cellW / aspect
        when {
            status != null -> Message(status)
            list.items.isEmpty() && list.loading -> Message("Loading ${slot.title.lowercase()}s from SteamGridDB…")
            list.items.isEmpty() && list.error != null -> Message(list.error!!)
            list.items.isEmpty() && list.end -> Message("SteamGridDB has no ${slot.title.lowercase()} for this game — press Y to search another, or X for a picture of your own")
            else -> LazyVerticalGrid(
                columns = GridCells.Fixed(cols),
                state = rememberLazyGridState(),
                modifier = Modifier.fillMaxSize().focusRequester(gridFocus).onFocusChanged { focused = it.hasFocus }.focusGroup(),
                contentPadding = PaddingValues(6.dp),
                horizontalArrangement = Arrangement.spacedBy(gap),
                verticalArrangement = Arrangement.spacedBy(gap),
            ) {
                itemsIndexed(list.items, key = { _, a -> a.id }) { i, a ->
                    // Reaching the last rows loads the next page
                    LaunchedEffect(i) { if (i >= list.items.size - cols * 2) onNearEnd() }
                    AssetCell(a, slot, cellW, cellH, chosen = a.url == current, busy = a.url == applying) { onApply(a) }
                }
            }
        }
    }
}

@Composable
private fun Message(text: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(text, color = Palette.TextDim, fontSize = 13.sp, fontWeight = FontWeight.Medium, textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.padding(40.dp))
    }
}

/** One picture: SteamGridDB's preview; a tick when it's the one on now, a spinner while it's being put on. */
@Composable
private fun AssetCell(a: SteamGridDb.Asset, slot: ArtSlot, w: Dp, h: Dp, chosen: Boolean, busy: Boolean, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Box(
        Modifier
            .size(w, h)
            .onFocusChanged { focused = it.hasFocus }
            .tvClickable(RoundedCornerShape(8.dp), 1.04f, onClick = onClick)
            // A dark line inside the white focus ring, so it also shows on white pictures
            .drawWithContent {
                drawContent()
                if (focused) {
                    val i = 2.5.dp.toPx()
                    drawRoundRect(
                        Color.Black.copy(alpha = 0.6f), Offset(i, i), Size(size.width - 2 * i, size.height - 2 * i),
                        androidx.compose.ui.geometry.CornerRadius(6.dp.toPx()), style = androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx()),
                    )
                }
            }
            .background(if (slot == ArtSlot.LOGO) Color(0xFF1B2029) else Color(0xFF12161D))
            .then(if (chosen) Modifier.border(2.dp, Palette.Accent, RoundedCornerShape(8.dp)) else Modifier),
    ) {
        if (slot == ArtSlot.LOGO) Checker()
        AsyncImage(
            model = a.thumb, contentDescription = null,
            contentScale = if (slot == ArtSlot.LOGO) ContentScale.Fit else ContentScale.Crop,
            modifier = Modifier.fillMaxSize().padding(if (slot == ArtSlot.LOGO) 10.dp else 0.dp),
        )
        if (chosen) Box(
            Modifier.align(Alignment.TopEnd).padding(6.dp).size(22.dp).clip(CircleShape).background(Palette.Accent),
            contentAlignment = Alignment.Center,
        ) { AppIcon(Ic.Check, tint = Color.White, size = 13.dp) }
        if (busy) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)), contentAlignment = Alignment.Center) {
            Text("Applying…", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }
    }
}

/** Faint checkerboard behind logos (they're transparent). */
@Composable
private fun Checker() {
    Canvas(Modifier.fillMaxSize()) {
        val s = 10.dp.toPx()
        val c = Color.White.copy(alpha = 0.035f)
        var y = 0f
        var row = 0
        while (y < size.height) {
            var x = if (row % 2 == 0) 0f else s
            while (x < size.width) { drawRect(c, Offset(x, y), Size(s, s)); x += 2 * s }
            y += s; row++
        }
    }
}

/**
 * MANAGE: what's on now for each kind — your pick, the automatic one, or hidden — with buttons
 * to choose another, take one from the gallery, go back to automatic, or hide it.
 */
@Composable
private fun ManageTab(
    target: ArtTarget,
    custom: CustomArt?,
    onAuto: (ArtSlot) -> Unit,
    onHide: (ArtSlot) -> Unit,
    onGallery: (ArtSlot) -> Unit,
    onChoose: (ArtSlot) -> Unit,
) {
    // Land on the first button (Choose capsule) when the tab opens
    val chooseOf = remember { ArtSlot.entries.associateWith { FocusRequester() } }
    LaunchedEffect(Unit) {
        repeat(3) { delay(if (it == 0) 60L else 140L); runCatching { chooseOf.getValue(ArtSlot.CAPSULE).requestFocus() } }
    }
    // "Back to automatic" / "Hide" disappear once used: focus stays in that column (its Choose)
    var refocus by remember { mutableStateOf<ArtSlot?>(null) }
    LaunchedEffect(refocus) {
        val s = refocus ?: return@LaunchedEffect
        delay(50)
        runCatching { chooseOf.getValue(s).requestFocus() }
        refocus = null
    }
    Row(Modifier.fillMaxSize().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        ArtSlot.entries.forEach { slot ->
            val mine = custom?.get(slot)
            val shown = when (mine) { null -> target.auto[slot]; ART_HIDDEN -> null; else -> mine }
            val state = when {
                mine == ART_HIDDEN -> "Hidden"
                mine != null -> "Your pick"
                shown != null -> "Automatic"
                else -> "None"
            }
            val previewW = when (slot) { ArtSlot.CAPSULE -> 110.dp; ArtSlot.LOGO -> 170.dp; else -> 210.dp }
            val aspect = when (slot) { ArtSlot.CAPSULE -> 2f / 3f; ArtSlot.WIDE -> 920f / 430f; ArtSlot.HERO -> 1920f / 620f; ArtSlot.LOGO -> 16f / 9f }
            var hint by remember { mutableStateOf("") }
            var rowFocused by remember { mutableStateOf(false) }
            Column(Modifier.width(maxOf(previewW, 150.dp))) {
                Text("CURRENT ${slot.tab}", color = Palette.TextDim, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.sp, maxLines = 1)
                Spacer(Modifier.height(6.dp))
                Box(
                    Modifier
                        .size(previewW, previewW / aspect)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xFF12161D))
                        .border(1.dp, Palette.Border, RoundedCornerShape(8.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    if (slot == ArtSlot.LOGO) Checker()
                    if (shown != null && File(shown).isFile) {
                        AsyncImage(
                            model = File(shown), contentDescription = null,
                            contentScale = if (slot == ArtSlot.LOGO) ContentScale.Fit else ContentScale.Crop,
                            modifier = Modifier.fillMaxSize().padding(if (slot == ArtSlot.LOGO) 8.dp else 0.dp),
                        )
                    } else if (target.pkg != null && slot == ArtSlot.CAPSULE) {
                        rememberAppIcon(target.pkg)?.let { Image(it, null, Modifier.size(48.dp)) }
                    } else {
                        Text(if (mine == ART_HIDDEN) "Hidden" else "None", color = Palette.TextFaint, fontSize = 11.sp)
                    }
                }
                Spacer(Modifier.height(5.dp))
                Text(state, color = if (mine != null && mine != ART_HIDDEN) Palette.Accent else Palette.TextDim, fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                // Round icon buttons (like Steam's), the focused one's name underneath
                Row(Modifier.onFocusChanged { rowFocused = it.hasFocus }, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    IconAction(Ic.Search, "Choose from SteamGridDB", { hint = it }, Modifier.focusRequester(chooseOf.getValue(slot))) { onChoose(slot) }
                    IconAction(Ic.Image, "Picture from gallery", { hint = it }) { onGallery(slot) }
                    if (mine != null) IconAction(Ic.Restart, "Back to automatic", { hint = it }) { refocus = slot; onAuto(slot) }
                    if (mine != ART_HIDDEN) IconAction(Ic.Close, "Hide", { hint = it }) { refocus = slot; onHide(slot) }
                }
                Spacer(Modifier.height(4.dp))
                Text(if (rowFocused) hint else "", color = Palette.TextDim, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun IconAction(icon: Ic, label: String, onHint: (String) -> Unit, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .size(32.dp)
            .tvClickable(CircleShape, 1.1f, onFocus = { onHint(label) }, onClick = onClick)
            .background(Color.White.copy(alpha = 0.09f)),
        contentAlignment = Alignment.Center,
    ) { AppIcon(icon, size = 15.dp) }
}

/** Search SteamGridDB for the right game (e.g. when the app's name finds the wrong one). */
@Composable
private fun GameSearchDialog(initial: String, apiKey: String, onPick: (Int, String) -> Unit, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var term by remember { mutableStateOf(initial) }
    var results by remember { mutableStateOf<List<Pair<Int, String>>>(emptyList()) }
    var status by remember { mutableStateOf("") }
    val firstResult = remember { FocusRequester() }
    var focusedResult by remember { mutableStateOf<Int?>(null) }
    var dialogView by remember { mutableStateOf<android.view.View?>(null) }
    fun search(t: String) {
        if (t.isBlank()) return
        if (apiKey.isBlank()) { status = "Set a SteamGridDB API key in Settings"; return }
        status = "Searching…"
        scope.launch {
            status = try {
                results = withContext(Dispatchers.IO) { SteamGridDb(apiKey).searchGames(t.trim(), max = 20) }
                if (results.isEmpty()) "Nothing found — try a shorter name" else ""
            } catch (e: SteamGridDb.NetworkError) {
                "No internet"
            } catch (e: SteamGridDb.AuthError) {
                "Invalid SteamGridDB API key"
            } catch (e: Exception) {
                "Couldn't search SteamGridDB"
            }
            if (results.isNotEmpty()) {
                val first = results.first().first
                repeat(4) {
                    delay(if (it == 0) 80L else 150L)
                    if (focusedResult == first) return@launch
                    // The dialog is its own window: leave touch mode there first, like a D-pad press
                    dialogView?.let { v -> v.isFocusableInTouchMode = true; if (!v.hasFocus()) v.requestFocusFromTouch() }
                    runCatching { firstResult.requestFocus() }
                }
            }
        }
    }
    LaunchedEffect(Unit) { search(initial) }
    androidx.compose.ui.window.Dialog(
        onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
    ) {
        FullScreenDialogWindow()
        val v = androidx.compose.ui.platform.LocalView.current
        LaunchedEffect(v) { dialogView = v }
        Column(
            Modifier
                .width(540.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(Color(0xFF151923))
                .border(1.dp, Palette.Border, RoundedCornerShape(22.dp))
                .onPreviewKeyEvent { e ->
                    if (e.type == KeyEventType.KeyDown && e.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_BUTTON_B) { onDismiss(); true } else false
                }
                .padding(18.dp),
        ) {
            Text("Find the game on SteamGridDB", color = Palette.Text, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold)
            Spacer(Modifier.height(10.dp))
            NativeTextField(
                value = term, onValueChange = { term = it }, label = "Game name",
                kind = FieldKind.NAME, onDone = { term = it; search(it) },
            )
            Spacer(Modifier.height(8.dp))
            if (status.isNotEmpty()) Text(status, color = Palette.TextDim, fontSize = 11.5.sp)
            LazyColumn(Modifier.fillMaxWidth().height(200.dp)) {
                items(results, key = { it.first }) { (id, name) ->
                    Text(
                        name, color = Palette.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 3.dp)
                            .then(if (id == results.first().first) Modifier.focusRequester(firstResult) else Modifier)
                            .onFocusChanged { if (it.isFocused) focusedResult = id else if (focusedResult == id) focusedResult = null }
                            .tvClickable(RoundedCornerShape(10.dp), 1.02f) { onPick(id, name) }
                            .background(Color.White.copy(alpha = 0.05f))
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Row {
                PillButton("Search", icon = Ic.Search) { search(term) }
                Spacer(Modifier.weight(1f))
                PillButton("Cancel", onClick = onDismiss)
            }
        }
    }
}
