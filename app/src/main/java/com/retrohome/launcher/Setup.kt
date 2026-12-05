package com.retrohome.launcher

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.Settings
import android.view.KeyEvent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/** First-run setup: done once (or again from Settings). */
object SetupState {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("setup", Context.MODE_PRIVATE)

    /**
     * Show the setup? Only on a fresh install — an update of an install that's already set up
     * (installed before, then updated) skips it; Settings can run it again.
     */
    fun needed(ctx: Context): Boolean {
        val p = prefs(ctx)
        if (p.contains("done")) return !p.getBoolean("done", false)
        val info = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0) }.getOrNull()
        val updated = info != null && info.lastUpdateTime - info.firstInstallTime > 60_000
        p.edit().putBoolean("done", updated).apply()
        return !updated
    }

    fun finish(ctx: Context) = prefs(ctx).edit().putBoolean("done", true).apply()
    fun again(ctx: Context) = prefs(ctx).edit().putBoolean("done", false).apply()
}

/** The author's Instagram (shown in the setup). */
private const val INSTAGRAM = "romanoor18"

private fun openInstagram(ctx: Context) {
    val app = Intent(Intent.ACTION_VIEW, Uri.parse("http://instagram.com/_u/$INSTAGRAM")).setPackage("com.instagram.android")
    val web = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.instagram.com/$INSTAGRAM/"))
    runCatching { ctx.startActivity(app.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        .recoverCatching { ctx.startActivity(web.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

private fun isDefaultHome(ctx: Context): Boolean = runCatching {
    val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
    ctx.packageManager.resolveActivity(i, android.content.pm.PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName == ctx.packageName
}.getOrDefault(false)

private fun open(ctx: Context, intent: Intent) = runCatching { ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }

/**
 * Welcome → Access (files, R6DECK Power, default Home, Perf Helper) → SteamGridDB key (skippable)
 * → All set. A / tap to choose, B goes back a step. [resumeTick] refreshes what's been allowed
 * when you come back from the system settings.
 */
@Composable
fun FirstRunSetup(
    name: String,
    resumeTick: Int,
    apiKey: String,
    onSaveKey: (String) -> Unit,
    onDone: () -> Unit,
) {
    val ctx = LocalContext.current
    var step by remember { mutableIntStateOf(0) }
    var keyInput by remember { mutableStateOf(apiKey) }
    var showKey by remember { mutableStateOf(false) }
    var keySaved by remember { mutableStateOf(apiKey.isNotBlank()) }
    // What's allowed now (re-checked every time R6DECK comes back to the front)
    val files = remember(resumeTick) { Environment.isExternalStorageManager() }
    val power = remember(resumeTick) { PowerService.isEnabled(ctx) }
    val home = remember(resumeTick) { isDefaultHome(ctx) }
    val helper = remember(resumeTick) { perfHelperInstalled(ctx) }
    val first = remember { FocusRequester() }
    val rootView = LocalView.current
    LaunchedEffect(step) {
        repeat(4) {
            delay(if (it == 0) 260L else 160L)
            rootView.isFocusableInTouchMode = true
            if (!rootView.hasFocus()) rootView.requestFocusFromTouch()
            if (runCatching { first.requestFocus() }.isSuccess) return@LaunchedEffect
        }
    }
    fun go(to: Int) { Sfx.play(if (to > step) Sfx.S.INTO else Sfx.S.BACK); step = to }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0xFF07090D))
            .background(Brush.radialGradient(listOf(Palette.Accent.copy(alpha = .20f), Color.Transparent), radius = 1100f))
            .onPreviewKeyEvent { e ->
                if (e.type == KeyEventType.KeyDown && (e.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_BUTTON_B || e.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_BACK)) {
                    if (step > 0) go(step - 1)
                    true
                } else false
            },
        contentAlignment = Alignment.Center,
    ) {
        // Steps across the top
        Row(Modifier.align(Alignment.TopCenter).padding(top = 22.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Welcome", "Access", "Artwork", "Ready").forEachIndexed { i, s ->
                val on = i == step
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(20.dp).clip(CircleShape)
                            .background(if (i <= step) Palette.Accent else Color.White.copy(alpha = .10f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (i < step) AppIcon(Ic.Check, tint = Color.White, size = 11.dp)
                        else Text("${i + 1}", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold)
                    }
                    Spacer(Modifier.width(6.dp))
                    Text(s, color = if (on) Palette.Text else Palette.TextDim, fontSize = 11.5.sp, fontWeight = if (on) FontWeight.ExtraBold else FontWeight.SemiBold)
                    if (i < 3) { Spacer(Modifier.width(8.dp)); Box(Modifier.width(22.dp).height(1.dp).background(Color.White.copy(alpha = .15f))) }
                }
            }
        }

        AnimatedContent(
            targetState = step,
            transitionSpec = {
                val dir = if (targetState > initialState) 1 else -1
                (slideInHorizontally(tween(Motion.MEDIUM, easing = Motion.easing)) { it / 6 * dir } + fadeIn(tween(Motion.MEDIUM))) togetherWith
                    (slideOutHorizontally(tween(Motion.FAST)) { -it / 6 * dir } + fadeOut(tween(Motion.FAST)))
            },
            label = "setup",
            modifier = Modifier.padding(top = 40.dp),
        ) { s ->
            Column(
                Modifier.widthIn(max = 560.dp).padding(horizontal = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                when (s) {
                    // ---------- 1. Welcome ----------
                    0 -> {
                        R6Lockup(markSize = 92.dp, wordSize = 40.sp, accent = Palette.Accent)
                        Spacer(Modifier.height(16.dp))
                        Text("Welcome!", color = Palette.Text, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
                        Spacer(Modifier.height(8.dp))
                        Text(
                            (if (name.isNotBlank()) "Hi $name! " else "Hi! ") +
                                "Your Retroid Pocket's new home: all your games and apps in one place, " +
                                "with artwork, quick settings and the controller at hand. Let's get it ready — it takes a minute.",
                            color = Palette.TextDim, fontSize = 13.sp, lineHeight = 19.sp, textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(22.dp))
                        PillButton("Get started", primary = true, icon = Ic.Play, modifier = Modifier.focusRequester(first)) { go(1) }
                        Spacer(Modifier.height(14.dp))
                        InstagramButton { openInstagram(ctx) }
                    }

                    // ---------- 2. Access ----------
                    1 -> {
                        Title("Allow access", "R6DECK works best with these. You can change them later in Android Settings.")
                        Spacer(Modifier.height(14.dp))
                        AccessRow(
                            Ic.Library, "Files", "Reads your ROM folders, so new games show up by themselves", files, "Allow",
                            Modifier.focusRequester(first),
                        ) {
                            open(ctx, Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${ctx.packageName}")))
                        }
                        AccessRow(Ic.Power, "R6DECK Power", "Sleep, restart & power off, Clean (closes every app) and the Controller style", power, "Turn on") {
                            PowerService.openSettings(ctx)
                        }
                        AccessRow(Ic.Home, "Default Home", "Opens R6DECK whenever you press Home", home, "Choose") {
                            open(ctx, Intent(Settings.ACTION_HOME_SETTINGS))
                        }
                        AccessRow(
                            Ic.Bolt, "Perf Helper", if (helper) "Switches performance mode, stick lights and controller style directly"
                            else "Optional: install R6DECK-PerfHelper.apk to switch modes, lights and controller directly",
                            helper, null,
                        ) {}
                        Spacer(Modifier.height(16.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            PillButton("Back", icon = Ic.Back) { go(0) }
                            PillButton("Continue", primary = true, icon = Ic.ChevronRight) { go(2) }
                        }
                    }

                    // ---------- 3. SteamGridDB key ----------
                    2 -> {
                        Title(
                            "Artwork from SteamGridDB",
                            "Covers, wide capsules, backgrounds and logos for your games come from steamgriddb.com. " +
                                "It needs a free API key: log in there → Preferences → API, then paste it here. You can skip this and add it later in Settings.",
                        )
                        Spacer(Modifier.height(16.dp))
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            NativeTextField(
                                value = keyInput, onValueChange = { keyInput = it }, label = "SteamGridDB API key",
                                kind = FieldKind.PASSWORD, revealed = showKey,
                                onDone = { k -> if (k.isNotBlank()) { onSaveKey(k.trim()); keySaved = true; go(3) } },
                                modifier = Modifier.weight(1f).focusRequester(first),
                            )
                            Spacer(Modifier.width(8.dp))
                            PillButton(if (showKey) "Hide" else "Show") { showKey = !showKey }
                        }
                        Spacer(Modifier.height(14.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            PillButton("Get a free key", icon = Ic.Search) {
                                open(ctx, Intent(Intent.ACTION_VIEW, Uri.parse(SteamGridDb.KEY_PAGE)))
                            }
                            PillButton("Skip") { go(3) }
                            PillButton("Save & continue", primary = true, icon = Ic.Check) {
                                if (keyInput.isNotBlank()) { onSaveKey(keyInput.trim()); keySaved = true }
                                go(3)
                            }
                        }
                    }

                    // ---------- 4. Ready ----------
                    else -> {
                        R6Mark(Modifier.size(70.dp), Palette.Accent)
                        Spacer(Modifier.height(14.dp))
                        Text(
                            if (name.isNotBlank()) "You're all set, $name!" else "You're all set!",
                            color = Palette.Text, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Press SELECT for the menu, START for Settings. Have fun!",
                            color = Palette.TextDim, fontSize = 13.sp, textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(14.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            StatusChip("Files", files)
                            StatusChip("R6DECK Power", power)
                            StatusChip("Home", home)
                            StatusChip("Artwork key", keySaved)
                        }
                        Spacer(Modifier.height(20.dp))
                        PillButton("Start playing", primary = true, icon = Ic.Play, modifier = Modifier.focusRequester(first)) {
                            Sfx.play(Sfx.S.LAUNCH)
                            onDone()
                        }
                        Spacer(Modifier.height(12.dp))
                        InstagramButton { openInstagram(ctx) }
                    }
                }
            }
        }
    }
}

@Composable
private fun Title(title: String, sub: String) {
    Text(title, color = Palette.Text, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center)
    Spacer(Modifier.height(6.dp))
    Text(sub, color = Palette.TextDim, fontSize = 12.5.sp, lineHeight = 18.sp, textAlign = TextAlign.Center)
}

/** One thing to allow: icon, what it's for, and its state (✓ or a button to the right setting). */
@Composable
private fun AccessRow(icon: Ic, title: String, what: String, ok: Boolean, action: String?, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
            .tvClickable(RoundedCornerShape(14.dp), 1.02f) { if (!ok && action != null) { Sfx.play(Sfx.S.SELECT); onClick() } }
            .background(Color.White.copy(alpha = .05f))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(32.dp).clip(CircleShape).background(if (ok) Palette.Green.copy(alpha = .18f) else Color.White.copy(alpha = .07f)),
            contentAlignment = Alignment.Center,
        ) { AppIcon(icon, size = 16.dp, tint = if (ok) Palette.Green else Palette.Text) }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = Palette.Text, fontSize = 13.5.sp, fontWeight = FontWeight.ExtraBold)
            Text(what, color = Palette.TextDim, fontSize = 11.sp, lineHeight = 15.sp)
        }
        Spacer(Modifier.width(10.dp))
        if (ok) Row(verticalAlignment = Alignment.CenterVertically) {
            AppIcon(Ic.Check, size = 14.dp, tint = Palette.Green)
            Spacer(Modifier.width(4.dp))
            Text("Done", color = Palette.Green, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        } else if (action != null) Text(
            action, color = Color.Black, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold,
            modifier = Modifier.clip(CircleShape).background(Color.White).padding(horizontal = 12.dp, vertical = 5.dp),
        ) else Text("Optional", color = Palette.TextFaint, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun StatusChip(label: String, ok: Boolean) {
    Row(
        Modifier.clip(CircleShape).background(if (ok) Palette.Green.copy(alpha = .16f) else Color.White.copy(alpha = .06f))
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppIcon(if (ok) Ic.Check else Ic.Close, size = 11.dp, tint = if (ok) Palette.Green else Palette.TextFaint)
        Spacer(Modifier.width(5.dp))
        Text(label, color = if (ok) Palette.Text else Palette.TextFaint, fontSize = 11.sp, fontWeight = FontWeight.Bold)
    }
}

/** "Follow the author on Instagram @romanoor18" */
@Composable
private fun InstagramButton(onClick: () -> Unit) {
    Row(
        Modifier
            .tvClickable(CircleShape, 1.04f, onClick = onClick)
            .background(Brush.horizontalGradient(listOf(Color(0xFFF58529).copy(alpha = .22f), Color(0xFFDD2A7B).copy(alpha = .22f), Color(0xFF8134AF).copy(alpha = .22f))))
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppIcon(Ic.Camera, size = 16.dp)
        Spacer(Modifier.width(8.dp))
        Text("Follow the author on Instagram ", color = Palette.TextDim, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        Text("@$INSTAGRAM", color = Palette.Text, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
    }
}
