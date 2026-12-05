package com.retrohome.launcher

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.os.StrictMode
import android.provider.Settings
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private val resumeTick = mutableIntStateOf(0)
    private val homePressed = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Beberapa emulator hanya menerima file:// — izinkan URI file dikirim ke aplikasi lain.
        StrictMode.setVmPolicy(StrictMode.VmPolicy.Builder().build())
        // Every image (covers, icons, artwork) fades in instead of popping
        coil.Coil.setImageLoader(
            coil.ImageLoader.Builder(this)
                .crossfade(220)
                // Modest in-memory image cache; covers are re-read from disk cache when needed
                .memoryCache { coil.memory.MemoryCache.Builder(this).maxSizePercent(0.12).build() }
                .build()
        )
        WindowCompat.setDecorFitsSystemWindows(window, false)
        hideSystemBars()
        Sfx.init(applicationContext)
        Pad.load(applicationContext)

        val repo = Repository(applicationContext)
        val profiles = ProfileStore(applicationContext)
        val pins = PinStore(applicationContext)
        val firstLaunch = savedInstanceState == null
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Color.White, onPrimary = Color.Black,
                    background = Palette.Bg, surface = Color(0xFF13161E),
                ),
                typography = appTypography(),
            ) {
                App(repo, profiles, pins, firstLaunch, resumeTick.intValue, homePressed.intValue)
            }
        }
    }

    /** Layar penuh: status bar & navigasi Android disembunyikan, diganti status bar buatan sendiri. */
    private fun hideSystemBars() {
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    /** Set by the UI: opens / closes the side menu. Returns true when it used the key. */
    var selectHandler: (() -> Boolean)? = null
    private var selectConsumed = false
    private var confirmSerial = -1
    private var confirmHandled = false

    // SELECT / MENU is handled here, before Compose, so it works even when nothing has focus yet.
    // Also the place for the generic UI sounds: a tick when the D-pad really moved the selection,
    // and a "select" sound for A — unless that press already made a more specific sound.
    // Sticks, triggers and the D-pad hat. On the Controller page they're only shown: the stick must
    // not move the selection while you test it, so the event is used up here and the D-pad hat is
    // turned into D-pad presses by hand (normally Android does that from this same event).
    private var hatXDown = 0
    private var hatYDown = 0
    private var synthesizing = false
    /** Seen a D-pad key straight from a controller (not made by Android or by us from the hat). */
    private var padSendsDpadKeys = false

    override fun dispatchGenericMotionEvent(ev: android.view.MotionEvent): Boolean {
        val joystick = ev.isFromSource(android.view.InputDevice.SOURCE_JOYSTICK) &&
            ev.actionMasked == android.view.MotionEvent.ACTION_MOVE
        if (joystick) Pad.onMotion(ev)
        if (!Pad.testing) { hatXDown = 0; hatYDown = 0 }
        if (!joystick || !Pad.testing) return super.dispatchGenericMotionEvent(ev)
        // A pad whose D-pad sends real key presses needs no help (they'd count twice)
        if (padSendsDpadKeys) return true
        fun send(action: Int, code: Int) {
            val now = android.os.SystemClock.uptimeMillis()
            synthesizing = true
            dispatchKeyEvent(KeyEvent(now, now, action, code, 0, 0, ev.deviceId, 0, 0, android.view.InputDevice.SOURCE_DPAD))
            synthesizing = false
        }
        val hx = Pad.hatX
        val hy = Pad.hatY
        if (hx != hatXDown) {
            if (hatXDown != 0) send(KeyEvent.ACTION_UP, if (hatXDown < 0) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT)
            if (hx != 0) send(KeyEvent.ACTION_DOWN, if (hx < 0) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT)
            hatXDown = hx
        }
        if (hy != hatYDown) {
            if (hatYDown != 0) send(KeyEvent.ACTION_UP, if (hatYDown < 0) KeyEvent.KEYCODE_DPAD_UP else KeyEvent.KEYCODE_DPAD_DOWN)
            if (hy != 0) send(KeyEvent.ACTION_DOWN, if (hy < 0) KeyEvent.KEYCODE_DPAD_UP else KeyEvent.KEYCODE_DPAD_DOWN)
            hatYDown = hy
        }
        return true
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        // Mode splash on screen: any button just skips it (and does nothing underneath)
        if (ModeSplash.onScreen && event.keyCode != KeyEvent.KEYCODE_VOLUME_UP && event.keyCode != KeyEvent.KEYCODE_VOLUME_DOWN) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) ModeSplash.skip()
            return true
        }
        Pad.onKey(event) // which controller is in use + footer glyph press feedback
        val kc = event.keyCode
        // SELECT / MENU opens / closes the side menu everywhere (on the Controller page it also lights up)
        if (kc == KeyEvent.KEYCODE_BUTTON_SELECT || kc == KeyEvent.KEYCODE_MENU) {
            when (event.action) {
                KeyEvent.ACTION_DOWN -> {
                    if (event.repeatCount == 0) selectConsumed = selectHandler?.invoke() == true
                    if (selectConsumed) return true
                }
                KeyEvent.ACTION_UP -> if (selectConsumed) { selectConsumed = false; return true }
            }
        }
        val isDpad = kc == KeyEvent.KEYCODE_DPAD_UP || kc == KeyEvent.KEYCODE_DPAD_DOWN ||
            kc == KeyEvent.KEYCODE_DPAD_LEFT || kc == KeyEvent.KEYCODE_DPAD_RIGHT
        if (isDpad && !synthesizing && event.flags and KeyEvent.FLAG_FALLBACK == 0 &&
            event.isFromSource(android.view.InputDevice.SOURCE_GAMEPAD)
        ) padSendsDpadKeys = true
        val isConfirm = kc == KeyEvent.KEYCODE_BUTTON_A || kc == KeyEvent.KEYCODE_DPAD_CENTER || kc == KeyEvent.KEYCODE_ENTER
        val focusBefore = Sfx.focusSerial
        val firstDown = isConfirm && event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0
        if (firstDown) { confirmSerial = Sfx.playSerial; confirmHandled = false }
        val handled = super.dispatchKeyEvent(event)
        if (firstDown) confirmHandled = handled
        if (isDpad && event.action == KeyEvent.ACTION_DOWN && Sfx.focusSerial != focusBefore) Sfx.play(Sfx.S.NAV)
        if (isConfirm && event.action == KeyEvent.ACTION_UP && confirmSerial >= 0) {
            // Something reacted to this press and made no sound of its own → generic "select"
            if ((confirmHandled || handled) && confirmSerial == Sfx.playSerial) Sfx.play(Sfx.S.SELECT)
            confirmSerial = -1
        }
        return handled
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isFinishing) Sfx.release()
    }

    // Leaving R6DECK (a game starts, Home → another app) while the mode splash plays: it stops,
    // sound included — it's only meant for R6DECK's own screens
    override fun onPause() {
        super.onPause()
        ModeSplash.skip()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    override fun onResume() {
        super.onResume()
        resumeTick.intValue++
    }

    /** Launcher hidden (e.g. you started a game): give image memory back to the system. */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_UI_HIDDEN) {
            coil.Coil.imageLoader(this).memoryCache?.clear()
            clearIconCache()
        }
    }

    /** Tombol Home ditekan saat launcher sudah terbuka → kembali ke halaman depan. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.hasCategory(Intent.CATEGORY_HOME)) homePressed.intValue++
    }
}

private enum class Screen { HOME, LIBRARY, SETTINGS, EDIT_SYSTEM, CONTROLLER, ART_EDITOR, AUDIO, DOWNLOADS }

@Composable
private fun App(
    repo: Repository,
    profileStore: ProfileStore,
    pinStore: PinStore,
    firstLaunch: Boolean,
    resumeTick: Int,
    homePressed: Int,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val island = remember { IslandState(scope) }

    var introDone by rememberSaveable { mutableStateOf(!firstLaunch) }

    // When the launcher last came back to the front: a mode change noticed right then happened
    // while you were away (e.g. in a game), and gets the island instead of the full splash
    val lifecycleOwner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    var resumedAt by remember { androidx.compose.runtime.mutableLongStateOf(android.os.SystemClock.uptimeMillis()) }
    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
            if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) resumedAt = android.os.SystemClock.uptimeMillis()
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    // Accent colours follow the Retroid performance mode, blending smoothly when you switch it
    val perfMode = rememberPerfMode()
    var pendingMode by remember { mutableStateOf<PerfMode?>(null) } // requested, not applied yet
    LaunchedEffect(perfMode) {
        val asked = perfMode != null && perfMode == pendingMode
        if (perfMode == pendingMode) pendingMode = null
        val previous = currentPerfMode
        currentPerfMode = perfMode
        // Full-screen splash (your render.py animation) only while R6DECK itself is in front — a
        // change from its menus, or from Quick Settings pulled down over it. Inside a game or another
        // app: no sound, no animation. Coming back after a change made elsewhere: just the island.
        if (previous != null && perfMode != null && previous != perfMode) {
            val inFront = lifecycleOwner.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)
            val notJustBack = android.os.SystemClock.uptimeMillis() - resumedAt > 1200
            when {
                !inFront -> Unit
                introDone && (asked || notJustBack) -> ModeSplash.show(perfMode)
                else -> island.flash("${perfMode.label} mode", Ic.Gamepad, perfMode.accent)
            }
        }
        val target = perfMode ?: PerfMode.PERFORMANCE
        val fromA = Palette.Accent
        val fromV = Palette.Violet
        androidx.compose.animation.core.animate(0f, 1f, animationSpec = tween(700, easing = Motion.easing)) { t, _ ->
            Palette.Accent = androidx.compose.ui.graphics.lerp(fromA, target.accent, t)
            Palette.Violet = androidx.compose.ui.graphics.lerp(fromV, target.secondary, t)
        }
    }
    // The app icon's background follows the mode too. Waits until the mode has settled, so cycling
    // through the modes quickly only swaps the icon once.
    LaunchedEffect(perfMode) {
        val mode = perfMode ?: return@LaunchedEffect
        kotlinx.coroutines.delay(1500)
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { applyModeIcon(ctx, mode) }
    }

    var systems by remember { mutableStateOf(repo.loadSystems()) }
    var games by remember { mutableStateOf(repo.loadGames()) }
    var pins by remember { mutableStateOf(pinStore.load()) }
    // Installed apps as Android names them, and with your own names applied (used everywhere)
    var rawApps by remember { mutableStateOf<List<AppEntry>>(emptyList()) }
    val appNameStore = remember { AppNameStore(ctx.applicationContext) }
    var appNames by remember { mutableStateOf(appNameStore.load()) }
    val apps = remember(rawApps, appNames) { rawApps.withNames(appNames) }
    var profile by remember { mutableStateOf(profileStore.load()) }
    var showProfile by remember { mutableStateOf(false) }
    var screen by remember { mutableStateOf(Screen.HOME) }
    var editing by remember { mutableStateOf<SystemConfig?>(null) }
    var menuOpen by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<AppEntry?>(null) } // rename dialog opened from Home
    var heroIsApp by remember { mutableStateOf(false) }
    // Power button (side menu): press → sleep; held → sleep / restart / power off
    var showPowerSheet by remember { mutableStateOf(false) }
    var showPowerSetup by remember { mutableStateOf(false) }
    // Stick lights
    val lightPrefs = remember { LightPrefs(ctx) }
    var lightMode by remember { mutableStateOf(lightPrefs.mode) }
    var lightColor by remember { mutableStateOf(lightPrefs.color) }
    var lightLevel by remember { mutableStateOf(lightPrefs.brightness) }
    var lightColorR by remember { mutableStateOf(lightPrefs.colorRight) }
    var lightSplit by remember { mutableStateOf(lightPrefs.split) }
    var drawerOpen by remember { mutableStateOf(false) }
    var searchOpen by remember { mutableStateOf(false) }
    var cleaning by remember { mutableStateOf(false) }
    var cleanArmedAt by remember { mutableStateOf(0L) }

    // Stick lights follow what the home screen shows: the RAM ring (left stick) and the WiFi /
    // battery ring (right stick), the performance-mode colour, or your own colour
    val ramUsage = rememberMemoryUsage(cleaning)
    val battery = rememberBattery()
    val modeAccent = (perfMode ?: PerfMode.PERFORMANCE).accent
    val ramLight = when { ramUsage > 0.85f -> Color(0xFFFF3B47); ramUsage > 0.65f -> Palette.Gold; else -> Palette.Green }
    // Same colour as the battery ring on screen (by charge left)
    val ringLight = batteryColor(battery.level)
    // "Screen colour": the main colour of the artwork on screen (Home hero / Library selection).
    // Worked out off the main thread, only while that mode is on; cached per picture.
    var sceneItem by remember { mutableStateOf<Any?>(null) }
    val sceneColor by androidx.compose.runtime.produceState<Color?>(null, sceneItem, lightMode) {
        if (lightMode != LightMode.SCREEN) return@produceState
        val c = withContext(Dispatchers.IO) {
            when (val s = sceneItem) {
                is HomeItem -> SceneColor.of(ctx, s)
                is Game -> SceneColor.ofGame(s)
                else -> null
            }
        }
        if (c != null) value = c // a picture without real colour keeps the previous light
    }
    val lights: Pair<Color, Color>? = when (lightMode) {
        LightMode.SYSTEM, LightMode.OFF -> null
        LightMode.STATUS -> ramLight to ringLight
        LightMode.SCREEN -> (sceneColor ?: modeAccent).let { it to it }
        LightMode.PERF -> modeAccent to modeAccent
        LightMode.CUSTOM -> lightColor to (if (lightSplit) lightColorR else lightColor)
    }
    // Colour the LEDs show right now (what R6DECK last wrote); null = off / not ours
    val litNow = remember { arrayOfNulls<Pair<Color, Color>>(1) }
    LaunchedEffect(lightMode, lights?.first?.toArgb(), lights?.second?.toArgb(), lightLevel) {
        kotlinx.coroutines.delay(120) // settle first: a quick run of changes only fades once
        if (lightMode == LightMode.SYSTEM) {
            // Hand the lights back to Retroid's settings, as they were before R6DECK took over
            lightPrefs.saved?.let { if (restoreStickLights(ctx, it)) lightPrefs.saved = null }
            litNow[0] = null
            return@LaunchedEffect
        }
        if (lightPrefs.saved == null) lightPrefs.saved = readStickLights(ctx)
        // Smooth: fade from the colour showing now to the new one (≈0.5 s). Lights coming on fade
        // in from dark; "Off" fades out first. A new colour arriving mid-fade simply carries on
        // from wherever the fade got to, so nothing ever jumps.
        val dark = Color.Black to Color.Black
        if (lightMode == LightMode.OFF && litNow[0] == null) {
            // Already dark: just make sure they're switched off (no fade needed)
            writeStickLights(ctx, on = false, left = null, right = null, brightness = lightLevel)
            return@LaunchedEffect
        }
        val from = litNow[0] ?: dark
        val to = lights ?: dark
        val steps = if (from.first.toArgb() == to.first.toArgb() && from.second.toArgb() == to.second.toArgb()) 1 else 14
        for (i in 1..steps) {
            val t = androidx.compose.animation.core.FastOutSlowInEasing.transform(i / steps.toFloat())
            val now = androidx.compose.ui.graphics.lerp(from.first, to.first, t) to androidx.compose.ui.graphics.lerp(from.second, to.second, t)
            writeStickLights(ctx, on = true, left = now.first, right = now.second, brightness = lightLevel)
            litNow[0] = now
            if (i < steps) kotlinx.coroutines.delay(35)
        }
        if (lightMode == LightMode.OFF) {
            writeStickLights(ctx, on = false, left = null, right = null, brightness = lightLevel)
            litNow[0] = null
        }
    }
    var syncing by remember { mutableStateOf(false) }
    var artStatus by remember { mutableStateOf<String?>(null) }
    var artJob by remember { mutableStateOf<Job?>(null) }
    var sgdbKey by remember { mutableStateOf(repo.sgdbKey) }
    var sgdbAuto by remember { mutableStateOf(repo.sgdbAuto) }
    val uiPrefs = remember { ctx.getSharedPreferences("ui", android.content.Context.MODE_PRIVATE) }
    var batteryPercent by remember { mutableStateOf(uiPrefs.getBoolean("battery_pct", false)) }
    var focusTick by remember { mutableIntStateOf(0) }
    var hasStorage by remember { mutableStateOf(Environment.isExternalStorageManager()) }
    // First-run setup (welcome, access, SteamGridDB key): fresh installs only, or again from Settings
    var setupNeeded by remember { mutableStateOf(SetupState.needed(ctx)) }
    var soundPackName by remember { mutableStateOf(SoundPackStore(ctx.applicationContext).activeName()) }
    var cleanRecents by remember { mutableStateOf(ctx.getSharedPreferences("ui", android.content.Context.MODE_PRIVATE).getBoolean("clean_recents", false)) }
    // Follow Play Store downloads from the start (also to remember the finished ones)
    LaunchedEffect(Unit) { Downloads.init(ctx) }
    val appArtStore = remember { AppArtStore(ctx.applicationContext) }
    // Artwork you picked yourself in the artwork editor (wins over the automatic artwork)
    val customArtStore = remember { CustomArtStore(ctx.applicationContext) }
    var customArt by remember { mutableStateOf(customArtStore.load()) }
    /** Home-screen key of the game / app open in the artwork editor. */
    var editKey by remember { mutableStateOf<String?>(null) }
    var editFrom by remember { mutableStateOf(Screen.HOME) } // B in the editor goes back here
    /** Picture being downloaded for the editor (its URL). */
    var applyingArt by remember { mutableStateOf<String?>(null) }
    /** Gallery pick waiting for its picture: which item, which slot. */
    var galleryFor by remember { mutableStateOf<Pair<String, ArtSlot>?>(null) }
    var appArt by remember { mutableStateOf(appArtStore.load()) }
    var soundOn by remember { mutableStateOf(Sfx.enabled) }

    /** Island message; [sound] for the news worth a chime (new games, memory freed…). */
    fun note(text: String, icon: Ic = Ic.Check, color: Color = Color.White, sound: Boolean = false) {
        if (sound) Sfx.play(Sfx.S.TOAST)
        island.flash(text, icon, color)
    }

    // ---------- Gambar SteamGridDB ----------
    fun fetchArt(all: Boolean) {
        if (artJob?.isActive == true) return
        // Without a key, games get nothing from SteamGridDB — but apps still get their Google Play pictures
        if (repo.sgdbKey.isBlank() && all) note("Set a SteamGridDB API key for game artwork", Ic.Image, Palette.Accent)
        // Once: things "looked up" while there was no internet get another chance (wide capsules too)
        if (!uiPrefs.getBoolean("art_recheck_v2", false)) {
            repo.recheckUnfoundArt()
            appArtStore.recheckUnfound()
            uiPrefs.edit().putBoolean("art_recheck_v2", true).apply()
        }
        // Every app on the home screen gets artwork too (Steam-style covers and wide capsules),
        // looked up by its name — your own name when you gave one. Only exact matches are taken.
        val names = appNameStore.load()
        val appTargets = pins.mapNotNull { p ->
            rawApps.firstOrNull { it.pkg == p.pkg }?.let { p.pkg to (names[it.pkg] ?: it.label) }
        }
        // Plain apps you didn't rename are matched strictly ("YouTube" must not become a game)
        val strictPkgs = pins.mapNotNull { p ->
            rawApps.firstOrNull { it.pkg == p.pkg }?.takeIf { !it.isGame && !names.containsKey(it.pkg) }?.pkg
        }.toSet()
        artJob = scope.launch {
            try {
                val n = ArtFetcher.run(repo, all, appTargets, appArtStore, strictPkgs) { done, total ->
                    withContext(Dispatchers.Main) {
                        if (done < total) {
                            artStatus = "Artwork $done/$total"
                            island.sticky(IslandMsg("Artwork $done/$total", Ic.Image, Palette.Violet, done / total.toFloat()))
                        }
                        if (done % 5 == 0 || done == total) {
                            games = repo.loadGames()
                            appArt = appArtStore.load()
                        }
                    }
                }
                games = repo.loadGames()
                appArt = appArtStore.load()
                if (n > 0 || all) note("New artwork for $n games", Ic.Image, Palette.Violet, sound = n > 0)
            } catch (e: SteamGridDb.AuthError) {
                note("Invalid SteamGridDB API key", Ic.Close, Palette.Accent)
            } catch (e: SteamGridDb.NetworkError) {
                // Nothing was marked as looked up: it simply runs again next time you're online
                games = repo.loadGames()
                appArt = appArtStore.load()
                if (all) note("No internet — artwork loads once you're online", Ic.Image, Palette.Accent)
            } catch (e: Exception) {
                if (all) note("Couldn't fetch artwork", Ic.Close, Palette.Accent)
            } finally {
                artStatus = null
                island.sticky(null)
            }
        }
    }

    fun sync(manual: Boolean, deep: Boolean = false) {
        if (syncing) return
        syncing = true
        if (manual || deep) island.sticky(IslandMsg(if (deep) "Scanning whole device…" else "Sync…", if (deep) Ic.Search else Ic.Sync))
        scope.launch {
            val r = withContext(Dispatchers.IO) { repo.sync(deep) }
            games = r.games
            if (r.newSystems.isNotEmpty()) systems = repo.loadSystems()
            syncing = false
            island.sticky(null)
            when {
                r.newSystems.isNotEmpty() ->
                    note("Found: " + r.newSystems.joinToString { shortName(it) } + " · ${r.games.size} games", Ic.Search, Palette.Green, sound = true)
                r.added > 0 -> note("+${r.added} new games", Ic.Plus, Palette.Accent, sound = true)
                manual || deep -> note("${r.games.size} games ready to play", Ic.Check, Palette.Green, sound = true)
            }
            if (sgdbAuto) fetchArt(all = false)
            // Artwork of games / apps that are gone takes space for nothing: clear it out
            // (only when every ROM folder is there — an unplugged SD card isn't "gone")
            val keepGames = games
            val keepApps = appArt.values.toList()
            val sys = systems
            withContext(Dispatchers.IO) {
                runCatching {
                    // The storage each ROM folder lives on (/storage/<sd card> or the internal one):
                    // only an unplugged card stops the clean-up, not a folder you removed
                    fun volumeOf(path: String): java.io.File {
                        val parts = path.trim('/').split('/')
                        return when {
                            parts.size >= 3 && parts[0] == "storage" && parts[1] == "emulated" -> java.io.File("/storage/emulated/${parts[2]}")
                            parts.size >= 2 && parts[0] == "storage" -> java.io.File("/storage/${parts[1]}")
                            else -> java.io.File("/" + parts.firstOrNull().orEmpty())
                        }
                    }
                    val unplugged = sys.map { volumeOf(it.romPath) }.distinct().filter { !it.isDirectory }
                    if (unplugged.isEmpty()) {
                        val freed = ArtJanitor.sweep(repo.artDir, keepGames, keepApps)
                        android.util.Log.i("R6DECK", "Artwork check: ${keepGames.size} games, ${keepApps.size} apps, removed ${freed / 1_000_000} MB unused")
                    } else android.util.Log.i("R6DECK", "Artwork check skipped, storage not there: " + unplugged.joinToString { it.path })
                }
            }
        }
    }

    fun updateGame(key: String, transform: (Game) -> Game) {
        games = repo.updateGame(key, transform)
    }

    /** First press arms it (so it never fires by accident), second press closes all background apps. */
    fun cleanMemory() {
        if (cleaning) return
        val now = System.currentTimeMillis()
        if (now - cleanArmedAt > 3500) {
            cleanArmedAt = now
            island.flash("Press again to close background apps", Ic.Clean, Palette.Gold, 3500)
            return
        }
        cleanArmedAt = 0L
        cleaning = true
        island.sticky(IslandMsg("Closing background apps…", Ic.Clean, Palette.Green))
        scope.launch {
            val before = MemoryCleaner.available(ctx)
            runCatching { MemoryCleaner.stopBackground(ctx) }
            // Silent by default. Settings can add Recents → Clear all (R6DECK Power; Recents shows briefly)
            val cleared = if (uiPrefs.getBoolean("clean_recents", false) && PowerService.isEnabled(ctx)) {
                menuOpen = false
                kotlinx.coroutines.suspendCancellableCoroutine<Boolean?> { cont ->
                    if (!PowerService.closeAllApps { ok -> if (cont.isActive) cont.resumeWith(Result.success(ok)) }) {
                        cont.resumeWith(Result.success(null))
                    }
                }
            } else null
            kotlinx.coroutines.delay(1200) // let the system take the memory back
            val freed = (MemoryCleaner.available(ctx) - before).coerceAtLeast(0)
            cleaning = false
            island.sticky(null)
            note(
                when {
                    freed > 0 -> "Closed background apps · freed ${formatSize(freed)}"
                    cleared == true -> "All apps closed"
                    else -> "Memory is already clean"
                },
                Ic.Clean, Palette.Green, sound = true,
            )
            focusTick++
        }
    }

    /** Change the emulator of one console, and remember it as that console's default. */
    fun changeEmulator(sys: SystemConfig, emuId: String, pkg: String?) {
        val preset = SystemPresets.byKey(sys.presetKey)
        val updated = sys.copy(
            emulatorId = emuId,
            packageName = pkg,
            retroarchCore = sys.retroarchCore ?: preset.core,
            useContentUri = Emulators.byId(emuId).preferContentUri,
        )
        systems = systems.map { if (it.id == sys.id) updated else it }
        repo.saveSystems(systems)
        repo.setDefaultEmulator(sys.presetKey, emuId, pkg)
        note("${shortName(sys)} now opens with ${Emulators.displayName(ctx, updated)}", Ic.Check, Palette.Green)
    }

    fun savePins(updated: List<PinnedApp>) {
        val added = updated.any { u -> pins.none { it.pkg == u.pkg } }
        pins = updated
        pinStore.save(updated)
        // A new app on the home screen gets its artwork right away (SteamGridDB, else Google Play)
        if (added && sgdbAuto) fetchArt(all = false)
    }

    // Setiap kali launcher tampil lagi: cek izin, muat aplikasi, sync otomatis, perbarui diskon
    LaunchedEffect(resumeTick) {
        hasStorage = Environment.isExternalStorageManager()
        rawApps = withContext(Dispatchers.IO) { launchableApps(ctx) }
        val before = pins.size
        pins = pinStore.autoPinNewGameApps(rawApps, pins)
        if (pins.size > before && before > 0) note("+${pins.size - before} new Android games", Ic.Android, Palette.Green)
        if (hasStorage) sync(manual = false)
    }
    LaunchedEffect(homePressed) {
        if (homePressed > 0) { menuOpen = false; drawerOpen = false; searchOpen = false; screen = Screen.HOME; focusTick++ }
    }

    // ---------- Profil: foto dari galeri ----------
    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            val path = withContext(Dispatchers.IO) { profileStore.importPhoto(uri) }
            if (path != null) {
                profile = profile.copy(photo = path)
                profileStore.save(profile)
            }
        }
    }

    // ---------- Buka game / aplikasi / deal ----------
    fun launchGame(g: Game) {
        val sys = systems.firstOrNull { it.id == g.systemId } ?: return
        try {
            Emulators.launch(ctx, sys, g)
            Sfx.play(Sfx.S.LAUNCH)
            val now = System.currentTimeMillis()
            updateGame(g.key) { it.copy(lastPlayed = now, playCount = it.playCount + 1) }
        } catch (e: Exception) {
            note(e.message ?: "Couldn't open game", Ic.Close, Palette.Accent)
        }
    }

    fun launchApp(pkg: String) {
        val intent = ctx.packageManager.getLaunchIntentForPackage(pkg)
        if (intent == null) { note("Can't open this app", Ic.Close, Palette.Accent); return }
        ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        Sfx.play(Sfx.S.LAUNCH)
        if (pins.any { it.pkg == pkg }) {
            savePins(pins.map { if (it.pkg == pkg) it.copy(lastOpened = System.currentTimeMillis()) else it })
        }
    }

    fun openDeal(d: Deal) {
        island.sticky(IslandMsg("Opening Play Store…", Ic.Tag, Palette.Sale))
        scope.launch {
            val id = runCatching { DealStore.resolvePlayId(d) }.getOrNull()
            island.sticky(null)
            DealStore.openPlayStore(ctx, d, id)
        }
    }

    fun togglePin(app: AppEntry) {
        if (pins.any { it.pkg == app.pkg }) {
            savePins(pins.filter { it.pkg != app.pkg })
            Sfx.play(Sfx.S.TOGGLE_OFF)
            note("${app.label} removed from home", Ic.Close)
        } else {
            savePins(pins + PinnedApp(app.pkg))
            Sfx.play(Sfx.S.TOGGLE_ON)
            note("${app.label} pinned to home", Ic.StarFilled, Palette.Gold)
        }
    }

    /**
     * Your own name for an app (null = back to its real name). Its artwork is looked up again
     * with the new name straight away.
     */
    fun renameApp(app: AppEntry, name: String?) {
        val original = rawApps.firstOrNull { it.pkg == app.pkg }?.label ?: app.label
        val clean = name?.trim()?.takeIf { it.isNotEmpty() && it != original }
        // Same name as before (e.g. Back pressed in the field): nothing changes, the artwork stays
        if (clean == appNameStore.load()[app.pkg]) return
        appNameStore.set(app.pkg, clean)
        appNames = appNameStore.load()
        appArtStore.remove(app.pkg)
        ArtFetcher.forgetAppFiles(repo.artDir, app.pkg) // the new name gets its own pictures
        appArt = appArtStore.load()
        Sfx.play(Sfx.S.TOGGLE_ON)
        note(if (clean != null) "Renamed to $clean" else "Back to “$original”", Ic.Check, Palette.Green)
        if (pins.none { it.pkg == app.pkg }) savePins(pins + PinnedApp(app.pkg)) // a renamed game belongs on home
        artJob?.cancel() // restart so the new name is looked up now, even if a download was running
        artJob = null
        fetchArt(all = false)
    }

    /** System screen for one app: uninstall, force stop, storage, permissions… */
    fun openAppInfo(app: AppEntry) {
        Sfx.play(Sfx.S.INTO)
        ctx.startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${app.pkg}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    /** Android's own uninstall confirmation for one app. */
    fun uninstall(app: AppEntry) {
        Sfx.play(Sfx.S.INTO)
        runCatching {
            ctx.startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:${app.pkg}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure { openAppInfo(app) }
    }

    fun toggleFavorite(g: Game) {
        updateGame(g.key) { it.copy(favorite = !it.favorite) }
        Sfx.play(if (!g.favorite) Sfx.S.TOGGLE_ON else Sfx.S.TOGGLE_OFF)
        if (!g.favorite) note("${g.title} added to favorites", Ic.StarFilled, Palette.Gold)
    }

    /**
     * Mode button: Standard → Performance → High → Standard, switched directly through the
     * RetroHome Perf Helper. The accent colour and the island follow once the system applies it.
     */
    fun changeMode() {
        val next = (pendingMode ?: currentPerfMode ?: PerfMode.STANDARD).next()
        pendingMode = next
        // No click here: the mode splash that follows has its own sound
        scope.launch {
            when (val r = setPerfMode(ctx, next)) {
                ModeResult.Ok -> Unit
                ModeResult.NoHelper -> {
                    Sfx.play(Sfx.S.DOWN)
                    pendingMode = null
                    if (openQuickSettings(ctx)) note("Install R6DECK Perf Helper to switch directly", Ic.Bolt, Palette.Accent)
                    else note("Swipe down Quick Settings to change mode", Ic.Bolt, Palette.Accent)
                }
                is ModeResult.Failed -> {
                    Sfx.play(Sfx.S.DOWN)
                    pendingMode = null
                    note("Couldn't change mode (${r.reason})", Ic.Close, Palette.Accent)
                }
            }
        }
    }

    fun openMenu() {
        if (menuOpen) return
        Sfx.play(Sfx.S.MENU_IN)
        menuOpen = true
    }

    fun closeMenu() {
        if (!menuOpen) return
        Sfx.play(Sfx.S.MENU_OUT)
        menuOpen = false
        focusTick++ // focus goes back to the page
    }

    fun openPage(s: Screen) {
        if (screen == s) return
        Sfx.play(if (s == Screen.HOME) Sfx.S.BACK else Sfx.S.INTO)
        screen = s
    }

    fun openDrawer() { if (!drawerOpen) { Sfx.play(Sfx.S.MODAL_SHOW); drawerOpen = true } }
    fun closeDrawer() { if (drawerOpen) { Sfx.play(Sfx.S.MODAL_HIDE); drawerOpen = false; focusTick++ } }
    fun openSearch() { if (!searchOpen) { Sfx.play(Sfx.S.MODAL_SHOW); searchOpen = true } }
    fun closeSearch() { if (searchOpen) { Sfx.play(Sfx.S.MODAL_HIDE); searchOpen = false; focusTick++ } }

    /** Power off / restart through the system power menu ("R6DECK Power" accessibility service). */
    fun power(action: PowerAction) {
        showPowerSheet = false
        if (!PowerService.isEnabled(ctx)) { Sfx.play(Sfx.S.MODAL_SHOW); showPowerSetup = true; return }
        // Close the menu first, so waking up (or the next boot) lands on the page, not the menu
        menuOpen = false
        Sfx.play(Sfx.S.MENU_OUT)
        if (!PowerService.run(action)) {
            // Switched on but the system hasn't connected it yet (e.g. right after enabling)
            scope.launch {
                kotlinx.coroutines.delay(700)
                if (!PowerService.run(action)) { Sfx.play(Sfx.S.MODAL_SHOW); showPowerSetup = true }
            }
        }
    }

    /** Power button press: sleep (screen off), like a short press of the power key. */
    fun pressPower() = power(PowerAction.SLEEP)

    /** Fallback without the Perf Helper: press the Quick Settings tile through the accessibility service. */
    fun switchStyleViaTile(target: Int, done: (Boolean) -> Unit, finish: (Boolean) -> Unit) {
        if (!PowerService.isEnabled(ctx)) { Sfx.play(Sfx.S.MODAL_SHOW); showPowerSetup = true; done(false); return }
        if (!PowerService.setControllerStyle(target, finish)) {
            // Switched on but not connected yet (e.g. right after enabling): one more try
            scope.launch {
                kotlinx.coroutines.delay(700)
                if (!PowerService.setControllerStyle(target, finish)) { Sfx.play(Sfx.S.MODAL_SHOW); showPowerSetup = true; done(false) }
            }
        }
    }

    /**
     * The RP6's Controller style (0 XBox, 1 Retro). Silently through the R6DECK Perf Helper (it
     * writes the same settings the Quick Settings tile does); only without the helper, through the
     * tile itself via the R6DECK Power service (Quick Settings then shows for a moment).
     */
    fun setControllerStyle(target: Int, done: (Boolean) -> Unit) {
        val finish: (Boolean) -> Unit = { ok ->
            done(ok)
            if (ok) note(if (target == 1) "Controller style: Retro" else "Controller style: XBox", Ic.Gamepad, Palette.Accent)
            else note("Couldn't switch the Controller style", Ic.Close, Palette.Accent)
        }
        scope.launch {
            if (setControllerStyleViaHelper(ctx, target)) {
                // Retroid rebuilds the controller in the new style a moment later
                kotlinx.coroutines.delay(700)
                finish(true)
            } else {
                switchStyleViaTile(target, done, finish)
            }
        }
    }

    /** Side menu (Steam style) actions. Pages close the menu; quick actions keep it where it makes sense. */
    fun go(dest: MenuDest) {
        when (dest) {
            MenuDest.HOME -> { menuOpen = false; drawerOpen = false; searchOpen = false; openPage(Screen.HOME); focusTick++ }
            MenuDest.LIBRARY -> { menuOpen = false; drawerOpen = false; searchOpen = false; openPage(Screen.LIBRARY) }
            MenuDest.SETTINGS -> { menuOpen = false; drawerOpen = false; searchOpen = false; openPage(Screen.SETTINGS) }
            MenuDest.APPS -> { menuOpen = false; searchOpen = false; screen = Screen.HOME; openDrawer() }
            MenuDest.SEARCH -> { menuOpen = false; drawerOpen = false; screen = Screen.HOME; openSearch() }
            MenuDest.STORE -> { closeMenu(); launchApp("com.android.vending") }
            MenuDest.SYNC -> sync(manual = true)                 // menu stays: the icon spins while it works
            MenuDest.CLEAN -> cleanMemory()                      // menu stays: press again to confirm, the gauge drains
            MenuDest.MODE -> changeMode()                        // menu stays: the label shows the new mode
            MenuDest.CONTROLLER -> { menuOpen = false; drawerOpen = false; searchOpen = false; openPage(Screen.CONTROLLER) }
            MenuDest.POWER -> pressPower()
            MenuDest.POWER_MENU -> { Sfx.play(Sfx.S.MODAL_SHOW); showPowerSheet = true }
        }
    }

    // A launcher never closes itself with Back: on the home screen Back simply does nothing
    BackHandler(enabled = true) { }
    BackHandler(enabled = menuOpen || searchOpen || drawerOpen || screen != Screen.HOME) {
        when {
            menuOpen -> closeMenu()
            searchOpen -> closeSearch()
            drawerOpen -> closeDrawer()
            screen == Screen.EDIT_SYSTEM -> { Sfx.play(Sfx.S.BACK); screen = Screen.SETTINGS }
            screen == Screen.ART_EDITOR -> { openPage(editFrom); focusTick++ }
            screen == Screen.AUDIO -> { openPage(Screen.SETTINGS); focusTick++ }
            else -> { openPage(Screen.HOME); focusTick++ }
        }
    }

    // SELECT / MENU (from MainActivity.dispatchKeyEvent): open or close the side menu
    val activity = ctx as? MainActivity
    androidx.compose.runtime.SideEffect {
        activity?.selectHandler = handler@{
            if (setupNeeded || !hasStorage || !introDone || searchOpen || drawerOpen || showProfile) return@handler false
            if (menuOpen) closeMenu() else openMenu()
            true
        }
    }

    // First run: the boot animation, then the setup (before anything else)
    if (setupNeeded) {
        Box(Modifier.fillMaxSize()) {
            FirstRunSetup(
                name = profile.name,
                resumeTick = resumeTick,
                apiKey = sgdbKey,
                onSaveKey = { k -> repo.sgdbKey = k; sgdbKey = repo.sgdbKey },
                onDone = {
                    SetupState.finish(ctx)
                    hasStorage = Environment.isExternalStorageManager()
                    setupNeeded = false
                    focusTick++
                },
            )
            ModeSplashOverlay()
            if (!introDone) {
                if (ModeSplash.mode == null) Box(Modifier.fillMaxSize().background(Color.Black))
                LaunchedEffect(Unit) {
                    BootSound.play(ctx)
                    ModeSplash.show(perfMode ?: PerfMode.STANDARD) { introDone = true }
                }
            }
        }
        return
    }

    if (!hasStorage) {
        PermissionScreen()
        return
    }

    // Your own artwork picks laid over the automatic artwork — for games and apps alike
    val shownGames = remember(games, customArt) { games.map { it.withCustom(customArt[artKeyOfGame(it)]) } }
    val shownAppArt = remember(appArt, customArt) {
        val pkgs = appArt.keys + customArt.keys.filter { it.startsWith("a:") }.map { it.removePrefix("a:") }
        pkgs.associateWith { appArt[it].withCustom(customArt[artKeyOfApp(it)]) }.mapNotNull { (k, v) -> v?.let { k to it } }.toMap()
    }
    val homeItems = remember(shownGames, systems, pins, apps, shownAppArt) { buildHomeItems(shownGames, systems, pins, apps, shownAppArt) }

    // ---------- Artwork editor ----------
    fun openArtEditor(key: String) {
        editKey = key
        editFrom = if (screen == Screen.LIBRARY) Screen.LIBRARY else Screen.HOME
        openPage(Screen.ART_EDITOR)
    }

    /** Put a SteamGridDB picture on: download the full image, then it's your pick for that slot. */
    fun applyArt(key: String, slot: ArtSlot, asset: SteamGridDb.Asset) {
        if (applyingArt != null) return
        applyingArt = asset.url
        scope.launch {
            val path = withContext(Dispatchers.IO) {
                runCatching {
                    SteamGridDb(repo.sgdbKey).download(asset.url, customArtStore.newFile(key, slot), slot.maxWidth, slot.png)
                }.getOrNull()
            }
            applyingArt = null
            if (path != null) {
                customArtStore.setSlot(key, slot, path, source = asset.url)
                customArt = customArtStore.load()
                Sfx.play(Sfx.S.TOGGLE_ON)
                note("${slot.title} changed", Ic.Image, Palette.Accent)
            } else note("Couldn't download it — check the connection", Ic.Close, Palette.Accent)
        }
    }

    val artPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val (key, slot) = galleryFor ?: return@rememberLauncherForActivityResult
        galleryFor = null
        if (uri != null) scope.launch {
            val path = withContext(Dispatchers.IO) { customArtStore.importUri(uri, key, slot) }
            if (path != null) {
                customArtStore.setSlot(key, slot, path)
                customArt = customArtStore.load()
                Sfx.play(Sfx.S.TOGGLE_ON)
                note("${slot.title} changed", Ic.Image, Palette.Accent)
            } else note("Couldn't use that picture", Ic.Close, Palette.Accent)
        }
    }

    /** What the editor shows for an item: its name and the automatic artwork (before your picks). */
    fun artTargetOf(key: String): ArtTarget? {
        if (key.startsWith("a:")) {
            val pkg = key.removePrefix("a:")
            val app = apps.firstOrNull { it.pkg == pkg } ?: return null
            val a = appArt[pkg]
            return ArtTarget(key, app.label, isApp = true, pkg = pkg,
                auto = mapOf(ArtSlot.CAPSULE to a?.cover, ArtSlot.WIDE to a?.wide, ArtSlot.HERO to a?.fanart, ArtSlot.LOGO to a?.logo))
        }
        val g = games.firstOrNull { artKeyOfGame(it) == key } ?: return null
        return ArtTarget(key, g.title, isApp = false, pkg = null,
            auto = mapOf(ArtSlot.CAPSULE to g.cover, ArtSlot.WIDE to g.wide, ArtSlot.HERO to g.fanart, ArtSlot.LOGO to g.logo))
    }
    // The page behind the side menu is softly blurred (Steam style); no blur at all while closed
    val blur by animateDpAsState(if (menuOpen) 12.dp else 0.dp, tween(Motion.MEDIUM, easing = Motion.easing), label = "menuBlur")

    Box(Modifier.fillMaxSize().background(Palette.Bg)) {
        AnimatedContent(
            modifier = if (blur > 0.4.dp) Modifier.blur(blur) else Modifier,
            targetState = screen,
            transitionSpec = {
                (fadeIn(tween(Motion.MEDIUM, delayMillis = 40)) + scaleIn(tween(Motion.SLOW, easing = Motion.easing), 0.94f))
                    .togetherWith(fadeOut(tween(Motion.FAST)) + scaleOut(tween(Motion.MEDIUM, easing = Motion.easing), 1.04f))
            },
            label = "screen",
        ) { s ->
            when (s) {
                Screen.HOME -> HomeScreen(
                    items = homeItems,
                    systems = systems,
                    profile = profile,
                    syncing = syncing,
                    cleaning = cleaning,
                    island = island,
                    introDone = introDone,
                    focusTick = focusTick,
                    batteryPercent = batteryPercent,
                    actions = HomeActions(
                        launch = { item ->
                            when (item) {
                                is HomeItem.GameItem -> launchGame(item.game)
                                is HomeItem.AppItem -> launchApp(item.app.pkg)
                                is HomeItem.DealItem -> openDeal(item.deal)
                            }
                        },
                        toggleFavorite = { g -> toggleFavorite(g) },
                        unpin = { pkg -> apps.firstOrNull { it.pkg == pkg }?.let { togglePin(it) } },
                        sync = { sync(manual = true) },
                        openDrawer = { openDrawer() },
                        openLibrary = { openPage(Screen.LIBRARY) },
                        openSettings = { openPage(Screen.SETTINGS) },
                        openProfile = { Sfx.play(Sfx.S.MODAL_SHOW); showProfile = true },
                        openSearch = { openSearch() },
                        cleanMemory = { cleanMemory() },
                        openPlayStore = { launchApp("com.android.vending") },
                        changeMode = { changeMode() },
                        rename = { app -> Sfx.play(Sfx.S.MODAL_SHOW); renameTarget = app },
                        editArt = { item -> openArtEditor(item.key) },
                        openDownloads = { openPage(Screen.DOWNLOADS) },
                        onHeroApp = { heroIsApp = it },
                        onHeroSettled = { sceneItem = it },
                    ),
                )

                // Other pages keep their content above the footer
                Screen.LIBRARY -> Box(Modifier.fillMaxSize().padding(bottom = FOOTER_H)) {
                    LibraryScreen(
                        games = shownGames,
                        systems = systems,
                        onLaunch = { launchGame(it) },
                        onToggleFavorite = { g -> toggleFavorite(g) },
                        onEditArt = { g -> openArtEditor(artKeyOfGame(g)) },
                        onBack = { openPage(Screen.HOME); focusTick++ },
                        onSettled = { g -> if (g != null) sceneItem = g },
                    )
                }

                Screen.SETTINGS -> Box(Modifier.fillMaxSize().padding(bottom = FOOTER_H)) { SettingsScreen(
                    systems = systems,
                    profile = profile,
                    onEditProfile = { Sfx.play(Sfx.S.MODAL_SHOW); showProfile = true },
                    onAdd = { editing = null; openPage(Screen.EDIT_SYSTEM) },
                    onEdit = { editing = it; openPage(Screen.EDIT_SYSTEM) },
                    onChangeEmulator = { sys, emu, pkg -> changeEmulator(sys, emu, pkg) },
                    onDelete = { s2 ->
                        systems = systems.filter { it.id != s2.id }
                        repo.saveSystems(systems)
                        repo.ignorePath(s2.romPath)
                        games = repo.removeGamesOfSystem(s2.id)
                    },
                    onDetect = { sync(manual = true) },
                    onDeepScan = { sync(manual = true, deep = true) },
                    sgdbKey = sgdbKey,
                    sgdbAuto = sgdbAuto,
                    artStatus = artStatus,
                    onSaveKey = { k ->
                        repo.sgdbKey = k
                        sgdbKey = repo.sgdbKey
                        note(if (sgdbKey.isBlank()) "API key removed" else "API key saved", Ic.Check, Palette.Green)
                        if (sgdbKey.isNotBlank()) fetchArt(all = false)
                    },
                    onAutoChange = {
                        Sfx.play(if (it) Sfx.S.TOGGLE_ON else Sfx.S.TOGGLE_OFF)
                        repo.sgdbAuto = it; sgdbAuto = it
                    },
                    batteryPercent = batteryPercent,
                    onBatteryPercent = {
                        Sfx.play(if (it) Sfx.S.TOGGLE_ON else Sfx.S.TOGGLE_OFF)
                        batteryPercent = it; uiPrefs.edit().putBoolean("battery_pct", it).apply()
                    },
                    onFetchAll = { fetchArt(all = true) },
                    onSetStyle = { target, done -> setControllerStyle(target, done) },
                    perfHelper = remember(resumeTick) { perfHelperInstalled(ctx) },
                    onChangeMode = { changeMode() },
                    soundOn = soundOn,
                    onSound = { on ->
                        Sfx.setEnabled(ctx, on)
                        soundOn = on
                        if (on) Sfx.play(Sfx.S.TOGGLE_ON)
                    },
                    onBack = { openPage(Screen.HOME); focusTick++ },
                    soundPack = soundPackName,
                    onAudio = { openPage(Screen.AUDIO) },
                    onRunSetup = { SetupState.again(ctx); setupNeeded = true },
                    cleanRecents = cleanRecents,
                    onCleanRecents = {
                        Sfx.play(if (it) Sfx.S.TOGGLE_ON else Sfx.S.TOGGLE_OFF)
                        cleanRecents = it; uiPrefs.edit().putBoolean("clean_recents", it).apply()
                    },
                ) }

                Screen.AUDIO -> Box(Modifier.fillMaxSize().padding(bottom = FOOTER_H)) {
                    AudioScreen(
                        onChanged = { name -> soundPackName = name; note("Menu sounds: ${name ?: "R6DECK"}", Ic.Music, Palette.Accent) },
                        onBack = { openPage(Screen.SETTINGS); focusTick++ },
                        soundOn = soundOn,
                        onSoundOn = { Sfx.setEnabled(ctx, true); soundOn = true; Sfx.play(Sfx.S.TOGGLE_ON) },
                    )
                }

                Screen.DOWNLOADS -> Box(Modifier.fillMaxSize().padding(bottom = FOOTER_H)) {
                    DownloadsScreen(
                        artFor = { pkg -> shownAppArt[pkg]?.let { it.wide ?: it.fanart ?: it.cover } },
                        onOpenApp = { pkg -> launchApp(pkg) },
                        onBack = { openPage(Screen.HOME); focusTick++ },
                    )
                }

                Screen.ART_EDITOR -> Box(Modifier.fillMaxSize().padding(bottom = FOOTER_H)) {
                    val key = editKey
                    val target = key?.let { artTargetOf(it) }
                    if (key != null && target != null) ArtEditorScreen(
                        target = target,
                        custom = customArt[key],
                        apiKey = sgdbKey,
                        applying = applyingArt,
                        onApply = { slot, asset -> applyArt(key, slot, asset) },
                        onGallery = { slot -> galleryFor = key to slot; artPicker.launch(photoPickerRequest()) },
                        onAuto = { slot ->
                            customArtStore.setSlot(key, slot, null); customArt = customArtStore.load()
                            Sfx.play(Sfx.S.TOGGLE_OFF); note("${slot.title}: automatic", Ic.Image, Palette.Accent)
                        },
                        onHide = { slot ->
                            customArtStore.setSlot(key, slot, ART_HIDDEN); customArt = customArtStore.load()
                            Sfx.play(Sfx.S.TOGGLE_OFF); note("${slot.title} hidden", Ic.Image, Palette.Accent)
                        },
                        onGame = { id, name -> customArtStore.setGame(key, id, name); customArt = customArtStore.load() },
                        onRename = apps.firstOrNull { "a:" + it.pkg == key }?.let { app -> { Sfx.play(Sfx.S.MODAL_SHOW); renameTarget = app } },
                        onBack = { openPage(editFrom); focusTick++ },
                    )
                }

                Screen.CONTROLLER -> Box(Modifier.fillMaxSize().padding(bottom = FOOTER_H)) {
                    ControllerScreen(
                        lightMode = lightMode,
                        lightColor = lightColor,
                        lightLevel = lightLevel,
                        left = lights?.first,
                        right = lights?.second,
                        helper = remember(resumeTick) { perfHelperInstalled(ctx) },
                        onLightMode = { m -> Sfx.play(Sfx.S.TAB); lightMode = m; lightPrefs.mode = m },
                        onLightColor = { c -> lightColor = c; lightPrefs.color = c },
                        onLightLevel = { v -> lightLevel = v; lightPrefs.brightness = v },
                        lightColorRight = lightColorR,
                        split = lightSplit,
                        onLightColorRight = { c -> lightColorR = c; lightPrefs.colorRight = c },
                        onSplit = { s -> lightSplit = s; lightPrefs.split = s },
                        onSetStyle = { target, done -> setControllerStyle(target, done) },
                        onBack = { openPage(Screen.HOME); focusTick++ },
                    )
                }

                Screen.EDIT_SYSTEM -> Box(Modifier.fillMaxSize().padding(bottom = FOOTER_H)) { SystemEditor(
                    initial = editing,
                    onSave = { cfg ->
                        val old = systems.firstOrNull { it.id == cfg.id }
                        systems = if (old != null) systems.map { if (it.id == cfg.id) cfg else it } else systems + cfg
                        repo.saveSystems(systems)
                        repo.unignorePath(cfg.romPath)
                        if (old != null && old.romPath != cfg.romPath) games = repo.removeGamesOfSystem(cfg.id)
                        Sfx.play(Sfx.S.BACK)
                        screen = Screen.SETTINGS
                        sync(manual = true)
                    },
                    onCancel = { Sfx.play(Sfx.S.BACK); screen = Screen.SETTINGS },
                ) }
            }
        }

        // Invisible strip on the left edge of Home: tap it to open the side menu
        if (screen == Screen.HOME && !menuOpen && introDone) Box(
            Modifier.align(Alignment.CenterStart).width(20.dp).fillMaxHeight(0.6f)
                .pointerInput(Unit) { detectTapGestures { openMenu() } }
        )

        AppsDrawer(
            visible = drawerOpen && screen == Screen.HOME,
            apps = apps,
            pinned = pins.map { it.pkg }.toSet(),
            onOpen = { launchApp(it.pkg) },
            onTogglePin = { togglePin(it) },
            onAppInfo = { openAppInfo(it) },
            onUninstall = { uninstall(it) },
            onRename = { app, name -> renameApp(app, name) },
            onEditArt = { app -> drawerOpen = false; openArtEditor(artKeyOfApp(app.pkg)) },
            originalName = { pkg -> rawApps.firstOrNull { it.pkg == pkg }?.label ?: pkg },
            onClose = { closeDrawer() },
        )

        SearchOverlay(
            visible = searchOpen && screen == Screen.HOME,
            games = homeItems.filterIsInstance<HomeItem.GameItem>(),
            apps = apps,
            onLaunch = { item ->
                searchOpen = false
                when (item) {
                    is HomeItem.GameItem -> launchGame(item.game)
                    is HomeItem.AppItem -> launchApp(item.app.pkg)
                    is HomeItem.DealItem -> openDeal(item.deal)
                }
            },
            onClose = { closeSearch() },
        )

        // Dynamic Island also shows on pages other than home
        if (screen != Screen.HOME) {
            DynamicIsland(island, Modifier.align(Alignment.TopCenter).padding(top = 14.dp))
        }

        // ---------- Steam-style side menu (SELECT / MENU) ----------
        SideMenu(
            visible = menuOpen,
            current = when {
                drawerOpen -> MenuDest.APPS
                screen == Screen.LIBRARY -> MenuDest.LIBRARY
                screen == Screen.SETTINGS || screen == Screen.EDIT_SYSTEM -> MenuDest.SETTINGS
                else -> MenuDest.HOME
            },
            syncing = syncing,
            cleaning = cleaning,
            onSelect = { go(it) },
            onClose = { closeMenu() },
            lightColor = when (lightMode) {
                LightMode.SYSTEM -> null
                LightMode.OFF -> Color.White.copy(alpha = 0.35f)
                else -> lights?.first
            },
        )

        // ---------- Steam-style footer: MENU + button hints for what's on screen ----------
        AnimatedVisibility(
            visible = introDone,
            enter = fadeIn(tween(Motion.MEDIUM)),
            exit = fadeOut(tween(Motion.FAST)),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            FooterBar(
                hints = when {
                    menuOpen -> listOf(Hint("A", "Select"), Hint("B", "Close"))
                    searchOpen -> listOf(Hint("A", "Open"), Hint("B", "Close"))
                    drawerOpen -> listOf(Hint("Y", "Options"), Hint("X", "Pin"), Hint("A", "Open"), Hint("B", "Close"))
                    screen == Screen.HOME -> listOf(Hint("L1 R1", "Category"), Hint("Y", "Sync"), Hint("X", if (heroIsApp) "Edit" else "Favorite", reserve = "Favorite"), Hint("A", "Select"))
                    screen == Screen.LIBRARY -> listOf(Hint("L1 R1", "Category"), Hint("X", "Favorite"), Hint("Y", "Edit"), Hint("A", "Play"), Hint("B", "Back"))
                    screen == Screen.CONTROLLER -> listOf(Hint("A", "Select"), Hint("B", "Back"))
                    screen == Screen.ART_EDITOR -> listOf(Hint("L1 R1", "Tab"), Hint("X", "Gallery"), Hint("Y", "Search"), Hint("A", "Apply"), Hint("B", "Back"))
                    screen == Screen.AUDIO -> listOf(Hint("L1 R1", "Tab"), Hint("X", "Remove"), Hint("A", "Install / Use"), Hint("B", "Back"))
                    else -> listOf(Hint("A", "Select"), Hint("B", "Back"))
                },
                onMenu = { if (menuOpen) closeMenu() else { searchOpen = false; drawerOpen = false; openMenu() } },
            )
        }

        // Performance mode changed: full-screen splash over everything (any button / tap skips it)
        ModeSplashOverlay()

        // Start-up intro = the same animation as a mode change (render.py), in the mode you're in,
        // fading out straight into the home screen. Black until its first frame, so home never flashes.
        if (!introDone) {
            if (ModeSplash.mode == null) Box(Modifier.fillMaxSize().background(Color.Black))
            LaunchedEffect(Unit) {
                // The boot: animation and the boot sound start together (mode changes stay silent)
                BootSound.play(ctx)
                ModeSplash.show(perfMode ?: PerfMode.STANDARD) { introDone = true; focusTick++ }
            }
        }
    }

    if (showPowerSheet) PowerSheet(
        onSleep = { power(PowerAction.SLEEP) },
        onRestart = { power(PowerAction.RESTART) },
        onPowerOff = { power(PowerAction.SHUTDOWN) },
        onDismiss = { Sfx.play(Sfx.S.MODAL_HIDE); showPowerSheet = false },
    )
    if (showPowerSetup) PowerSetupDialog(
        onOpenSettings = { showPowerSetup = false; menuOpen = false; PowerService.openSettings(ctx) },
        onDismiss = { Sfx.play(Sfx.S.MODAL_HIDE); showPowerSetup = false },
    )

    renameTarget?.let { app ->
        RenameDialog(
            app = app,
            original = rawApps.firstOrNull { it.pkg == app.pkg }?.label ?: app.label,
            onSave = { name -> renameTarget = null; renameApp(app, name); focusTick++ },
            onDismiss = { Sfx.play(Sfx.S.MODAL_HIDE); renameTarget = null; focusTick++ },
        )
    }

    if (showProfile) ProfileDialog(
        profile = profile,
        onPickPhoto = { photoPicker.launch(photoPickerRequest()) },
        onRemovePhoto = {
            profile = profile.copy(photo = null)
            profileStore.save(profile)
        },
        onSave = { n ->
            profile = profile.copy(name = n)
            profileStore.save(profile)
            showProfile = false
            Sfx.play(Sfx.S.TOGGLE_ON)
            note("Profile saved", Ic.Check, Palette.Green)
        },
        onDismiss = { Sfx.play(Sfx.S.MODAL_HIDE); showProfile = false },
    )
}

@Composable
private fun PermissionScreen() {
    val ctx = LocalContext.current
    Box(Modifier.fillMaxSize().background(Palette.Bg), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.widthIn(max = 460.dp).padding(24.dp)) {
            R6Mark(Modifier.size(84.dp), Palette.Accent)
            Spacer(Modifier.height(18.dp))
            Text("Allow file access", color = Palette.Text, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
            Spacer(Modifier.height(10.dp))
            Text(
                "R6DECK needs to read your ROM folders so new games show up on the home screen automatically.",
                color = Palette.TextDim, textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(20.dp))
            PillButton("Open permission settings", primary = true) {
                ctx.startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                        Uri.parse("package:${ctx.packageName}"),
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
        }
    }
}
