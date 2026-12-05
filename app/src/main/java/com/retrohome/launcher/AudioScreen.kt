package com.retrohome.launcher

import android.view.KeyEvent
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Settings → Audio → Sound packs: menu sounds made for the Steam Deck (DeckThemes, like Audio
 * Loader). BROWSE lists them (sort, search, Install); INSTALLED is what's on the RP6 (Use,
 * Remove, or back to R6DECK's own). L1 / R1 switch tabs, B goes back. [onChanged] gets the name of
 * the pack in use (null = built in) after it changed.
 */
@Composable
fun AudioScreen(onChanged: (String?) -> Unit, onBack: () -> Unit, soundOn: Boolean = true, onSoundOn: () -> Unit = {}) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember { SoundPackStore(ctx.applicationContext) }
    var tab by remember { mutableIntStateOf(0) }
    var order by remember { mutableStateOf(DeckThemes.Order.POPULAR) }
    var search by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }
    val packs = remember { mutableStateListOf<DeckThemes.Pack>() }
    var page by remember { mutableIntStateOf(1) }
    var total by remember { mutableIntStateOf(-1) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val progress = remember { mutableStateMapOf<String, Float>() }
    var installed by remember { mutableStateOf(store.installed()) }
    var active by remember { mutableStateOf(store.active) }
    var island by remember { mutableStateOf<String?>(null) }

    fun refresh() { installed = store.installed(); active = store.active }

    fun use(id: String?) {
        store.active = id
        Sfx.reload(ctx)
        refresh()
        onChanged(store.activeName())
        // A little sample of the new sounds, once they're decoded (otherwise the first ones are silent)
        scope.launch {
            repeat(60) { if (Sfx.ready) return@repeat; delay(50) }
            Sfx.play(Sfx.S.SELECT); delay(280); Sfx.play(Sfx.S.NAV); delay(170); Sfx.play(Sfx.S.NAV); delay(300); Sfx.play(Sfx.S.MENU_IN)
        }
    }

    fun loadMore() {
        if (loading || (total >= 0 && packs.size >= total)) return
        loading = true; error = null
        scope.launch {
            try {
                val r = withContext(Dispatchers.IO) { DeckThemes.list(page, order, query) }
                packs.addAll(r.items.filter { n -> packs.none { it.id == n.id } })
                total = r.total
                page++
                if (r.items.isEmpty()) total = packs.size
            } catch (e: Exception) {
                error = "Couldn't reach DeckThemes — check the internet connection"
            } finally { loading = false }
        }
    }
    LaunchedEffect(order, query) {
        packs.clear(); page = 1; total = -1
        loadMore()
    }

    fun install(p: DeckThemes.Pack) {
        if (progress.containsKey(p.id)) return
        progress[p.id] = 0f
        Sfx.play(Sfx.S.SELECT)
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching { store.install(p) { f -> scope.launch { progress[p.id] = f } } }.isSuccess
            }
            progress.remove(p.id)
            refresh()
            if (ok) use(p.id) else { island = "Couldn't install ${p.name}"; Sfx.play(Sfx.S.DOWN) }
        }
    }

    val first = remember { FocusRequester() }
    val fallback = remember { FocusRequester() }
    val rootView = LocalView.current
    // Something must always have focus, or L1 / R1 stop working (a tap on the screen drops it):
    // the first item, else the first sort button
    var anyFocus by remember { mutableStateOf(false) }
    LaunchedEffect(tab, packs.isNotEmpty(), anyFocus) {
        if (anyFocus) return@LaunchedEffect
        repeat(4) {
            delay(if (it == 0) 150L else 200L)
            if (anyFocus) return@LaunchedEffect
            rootView.isFocusableInTouchMode = true
            if (!rootView.hasFocus()) rootView.requestFocusFromTouch()
            if (runCatching { first.requestFocus() }.isFailure) runCatching { fallback.requestFocus() }
        }
    }
    LaunchedEffect(island) { if (island != null) { delay(2500); island = null } }

    Column(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF141722), Palette.Bg)))
            .onFocusChanged { anyFocus = it.hasFocus }
            .onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (e.nativeKeyEvent.keyCode) {
                    KeyEvent.KEYCODE_BUTTON_L1, KeyEvent.KEYCODE_BUTTON_R1 -> { tab = 1 - tab; Sfx.play(Sfx.S.TAB); true }
                    KeyEvent.KEYCODE_BUTTON_B -> { onBack(); true }
                    else -> false
                }
            }
            .padding(horizontal = 24.dp, vertical = 16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { ScreenHeader("Menu sounds", "Sound packs from DeckThemes — like Audio Loader on the Steam Deck", Ic.Music, onBack) }
            island?.let { Text(it, color = Palette.Gold, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            BtnGlyph("L1", rememberPadStyle())
            Spacer(Modifier.width(10.dp))
            listOf("BROWSE", "INSTALLED (${installed.size})").forEachIndexed { i, s ->
                Text(
                    s, color = if (tab == i) Color.Black else Palette.TextDim, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.sp,
                    modifier = Modifier.clip(CircleShape).background(if (tab == i) Color.White else Color.Transparent)
                        .quietClickable(onFocusChange = {}, onClick = { if (tab != i) { tab = i; Sfx.play(Sfx.S.TAB) } })
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                )
                Spacer(Modifier.width(6.dp))
            }
            Spacer(Modifier.width(4.dp))
            BtnGlyph("R1", rememberPadStyle())
        }
        Spacer(Modifier.height(10.dp))

        // With sound effects off nothing plays at all, whatever pack is chosen: say so, one press to fix
        if (!soundOn) {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Palette.Gold.copy(alpha = .14f)).padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AppIcon(Ic.Music, size = 16.dp, tint = Palette.Gold)
                Spacer(Modifier.width(10.dp))
                Text("Sound effects are off — no menu sounds play until you turn them on", color = Palette.Text, fontSize = 12.sp, modifier = Modifier.weight(1f))
                PillButton("Turn on", primary = true) { onSoundOn() }
            }
            Spacer(Modifier.height(8.dp))
        }

        if (tab == 0) {
            // Sort · search
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                DeckThemes.Order.entries.forEach { o ->
                    Text(
                        o.label, color = if (order == o) Color.Black else Palette.Text, fontSize = 11.5.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .then(if (o.ordinal == 0) Modifier.focusRequester(fallback) else Modifier)
                            .tvClickable(CircleShape) { if (order != o) { order = o; Sfx.play(Sfx.S.TAB) } }
                            .background(if (order == o) Color.White else Color.White.copy(alpha = .08f))
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
                Spacer(Modifier.width(6.dp))
                NativeTextField(
                    value = search, onValueChange = { search = it }, label = "Search",
                    onDone = { query = it.trim() }, modifier = Modifier.weight(1f),
                )
                PillButton("Search", icon = Ic.Search) { query = search.trim() }
            }
            Spacer(Modifier.height(8.dp))
            val list = rememberLazyListState()
            when {
                packs.isEmpty() && loading -> Message("Loading sound packs…")
                packs.isEmpty() && error != null -> Message(error!!)
                packs.isEmpty() && total == 0 -> Message("Nothing found")
                else -> LazyColumn(state = list, contentPadding = PaddingValues(vertical = 4.dp, horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    itemsIndexed(packs, key = { _, p -> p.id }) { i, p ->
                        LaunchedEffect(i) { if (i >= packs.size - 6) loadMore() }
                        val isIn = installed.any { it.id == p.id }
                        PackRow(
                            image = p.image, name = p.name, sub = "by ${p.author} · ${p.version}",
                            stats = "⬇ ${p.downloads}   ★ ${p.stars}",
                            action = when {
                                progress.containsKey(p.id) -> "Installing ${((progress[p.id] ?: 0f) * 100).toInt()}%"
                                active == p.id -> "In use"
                                isIn -> "Use"
                                else -> "Install"
                            },
                            highlight = active == p.id,
                            modifier = if (i == 0) Modifier.focusRequester(first) else Modifier,
                        ) {
                            when {
                                progress.containsKey(p.id) || active == p.id -> Unit
                                isIn -> use(p.id)
                                else -> install(p)
                            }
                        }
                    }
                    if (loading) item { Message("Loading more…", small = true) }
                }
            }
        } else {
            LazyColumn(contentPadding = PaddingValues(vertical = 4.dp, horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                item {
                    PackRow(
                        image = null, name = "R6DECK", sub = "Built in", stats = "",
                        action = if (active == null) "In use" else "Use", highlight = active == null,
                        modifier = Modifier.focusRequester(first),
                    ) { if (active != null) use(null) }
                }
                itemsIndexed(installed, key = { _, p -> p.id }) { _, p ->
                    PackRow(
                        image = p.image, name = p.name, sub = "by ${p.author} · ${p.version}", stats = "",
                        action = if (active == p.id) "In use" else "Use", highlight = active == p.id,
                        secondary = "Remove",
                        onSecondary = {
                            Sfx.play(Sfx.S.TOGGLE_OFF)
                            val wasActive = active == p.id
                            store.remove(p.id)
                            if (wasActive) Sfx.reload(ctx)
                            refresh()
                            onChanged(store.activeName())
                        },
                    ) { if (active != p.id) use(p.id) }
                }
            }
        }
    }
}

@Composable
private fun Message(text: String, small: Boolean = false) {
    Box(Modifier.fillMaxWidth().padding(if (small) 10.dp else 40.dp), contentAlignment = Alignment.Center) {
        Text(text, color = Palette.TextDim, fontSize = if (small) 11.sp else 13.sp)
    }
}

/** One pack: its picture, name, author and the action (A); X = the second action (Remove). */
@Composable
private fun PackRow(
    image: String?, name: String, sub: String, stats: String, action: String, highlight: Boolean,
    modifier: Modifier = Modifier, secondary: String? = null, onSecondary: (() -> Unit)? = null, onClick: () -> Unit,
) {
    Row(
        modifier
            .fillMaxWidth()
            .tvClickable(RoundedCornerShape(14.dp), 1.015f, onSecondary = onSecondary, onClick = onClick)
            .background(if (highlight) Palette.Accent.copy(alpha = .14f) else Color.White.copy(alpha = .05f))
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(width = 104.dp, height = 58.dp).clip(RoundedCornerShape(9.dp)).background(Color(0xFF1A1E27)),
            contentAlignment = Alignment.Center,
        ) {
            if (image != null) AsyncImage(model = image, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            else R6Mark(Modifier.size(40.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(name, color = Palette.Text, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(sub, color = Palette.TextDim, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (stats.isNotEmpty()) Text(stats, color = Palette.TextFaint, fontSize = 10.5.sp)
        }
        if (secondary != null) {
            Text("X  $secondary", color = Palette.TextDim, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(12.dp))
        }
        Text(
            action,
            color = if (action == "In use") Palette.Green else Color.Black, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold,
            modifier = Modifier.clip(CircleShape)
                .background(if (action == "In use") Palette.Green.copy(alpha = .16f) else Color.White)
                .padding(horizontal = 12.dp, vertical = 6.dp),
        )
    }
}
