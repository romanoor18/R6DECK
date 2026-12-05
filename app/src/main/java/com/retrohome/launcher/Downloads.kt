package com.retrohome.launcher

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.graphics.Bitmap
import android.net.TrafficStats
import android.net.Uri
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.StatFs
import android.os.SystemClock
import android.view.KeyEvent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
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
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Downloads, synced with the Play Store: every app install or update on the device runs as a
 * system install session, which any launcher may follow (that's how launchers show progress on
 * icons). R6DECK follows them all — progress, size, network speed — and remembers the finished ones.
 */
object Downloads {
    class Item(
        val id: Int,
        val pkg: String,
        val label: String,
        val icon: Bitmap?,
        val progress: Float,
        val active: Boolean,
        val size: Long,
        val since: Long,
    )

    class Done(val pkg: String, val label: String, val size: Long, val at: Long)

    /** Running install sessions (Play Store downloads), by session id. */
    val running = mutableStateMapOf<Int, Item>()
    val completed = mutableStateListOf<Done>()
    /** Network speed (bytes/s), the last 60 seconds, newest last. */
    val speed = mutableStateListOf<Float>()
    var peak = 0f
        private set

    private var ctx: Context? = null
    private val handler = Handler(Looper.getMainLooper())
    private val history = HashMap<Int, ArrayDeque<Pair<Long, Float>>>()
    private var lastRx = -1L
    private var lastAt = 0L
    private var sampling = false
    @Volatile var watching = 0

    fun init(context: Context) {
        if (ctx != null) return
        val c = context.applicationContext
        ctx = c
        loadCompleted()
        val pi = c.packageManager.packageInstaller
        runCatching { pi.allSessions.forEach { update(it) } }
        pi.registerSessionCallback(object : PackageInstaller.SessionCallback() {
            override fun onCreated(id: Int) { pi.getSessionInfo(id)?.let { update(it) } }
            override fun onBadgingChanged(id: Int) { pi.getSessionInfo(id)?.let { update(it) } }
            override fun onActiveChanged(id: Int, active: Boolean) { pi.getSessionInfo(id)?.let { update(it) } }
            override fun onProgressChanged(id: Int, progress: Float) { pi.getSessionInfo(id)?.let { update(it) } }
            override fun onFinished(id: Int, success: Boolean) {
                val it = running.remove(id)
                history.remove(id)
                if (success && it != null) {
                    completed.add(0, Done(it.pkg, it.label, it.size, System.currentTimeMillis()))
                    while (completed.size > 30) completed.removeAt(completed.size - 1)
                    saveCompleted()
                }
            }
        }, handler)
        startSampling()
    }

    private fun update(s: PackageInstaller.SessionInfo) {
        val c = ctx ?: return
        val pkg = s.appPackageName ?: return
        if (pkg == c.packageName) return
        val old = running[s.sessionId]
        val label = s.appLabel?.toString()?.takeIf { it.isNotBlank() }
            ?: old?.label
            ?: runCatching { c.packageManager.getApplicationLabel(c.packageManager.getApplicationInfo(pkg, 0)).toString() }.getOrNull()
            ?: pkg
        running[s.sessionId] = Item(
            s.sessionId, pkg, label, s.appIcon ?: old?.icon, s.progress, s.isActive, s.size,
            old?.since ?: System.currentTimeMillis(),
        )
        val h = history.getOrPut(s.sessionId) { ArrayDeque() }
        h.addLast(SystemClock.uptimeMillis() to s.progress)
        while (h.size > 40) h.removeFirst()
        startSampling()
    }

    /** Seconds left for a session, from how fast its progress moved lately (null = unknown). */
    fun secondsLeft(id: Int): Long? {
        val h = history[id] ?: return null
        if (h.size < 3) return null
        val (t0, p0) = h.first(); val (t1, p1) = h.last()
        val rate = (p1 - p0) / ((t1 - t0) / 1000f)
        if (rate <= 0.0001f) return null
        return ((1f - p1) / rate).toLong().coerceAtMost(99 * 3600)
    }

    /** Network speed sampling, once a second, only while something downloads or the page is open. */
    private fun startSampling() {
        if (sampling) return
        sampling = true
        lastRx = -1L
        handler.post(object : Runnable {
            override fun run() {
                val rx = TrafficStats.getTotalRxBytes()
                val now = SystemClock.uptimeMillis()
                if (lastRx >= 0 && rx >= lastRx && now > lastAt) {
                    val bps = (rx - lastRx) * 1000f / (now - lastAt)
                    speed.add(bps)
                    if (speed.size > 60) speed.removeAt(0)
                    if (bps > peak) peak = bps
                }
                lastRx = rx; lastAt = now
                if (running.isNotEmpty() || watching > 0) handler.postDelayed(this, 1000)
                else { sampling = false; speed.clear(); peak = 0f }
            }
        })
    }

    fun watch(on: Boolean) {
        watching = (watching + if (on) 1 else -1).coerceAtLeast(0)
        if (on) startSampling()
    }

    fun clearCompleted() { completed.clear(); saveCompleted() }

    private fun prefs() = ctx?.getSharedPreferences("downloads", Context.MODE_PRIVATE)

    private fun saveCompleted() {
        val a = JSONArray()
        completed.forEach { a.put(JSONObject().put("pkg", it.pkg).put("label", it.label).put("size", it.size).put("at", it.at)) }
        prefs()?.edit()?.putString("done", a.toString())?.apply()
    }

    private fun loadCompleted() {
        val a = runCatching { JSONArray(prefs()?.getString("done", "[]") ?: "[]") }.getOrNull() ?: return
        completed.clear()
        for (i in 0 until a.length()) {
            val o = a.getJSONObject(i)
            completed.add(Done(o.optString("pkg"), o.optString("label"), o.optLong("size"), o.optLong("at")))
        }
    }
}

private fun mbps(bytesPerSec: Float) = "%.1f Mbps".format(Locale.US, bytesPerSec * 8f / 1_000_000f)

private fun size(bytes: Long): String = when {
    bytes <= 0 -> "—"
    bytes >= 1_000_000_000 -> "%.1f GB".format(Locale.US, bytes / 1e9)
    bytes >= 1_000_000 -> "%.1f MB".format(Locale.US, bytes / 1e6)
    else -> "%.0f KB".format(Locale.US, bytes / 1e3)
}

private fun duration(s: Long): String = when {
    s >= 3600 -> "%d:%02d:%02d".format(s / 3600, (s % 3600) / 60, s % 60)
    else -> "%d:%02d".format(s / 60, s % 60)
}

private fun freeSpace(): Long = runCatching { StatFs(Environment.getDataDirectory().path).availableBytes }.getOrDefault(0L)

/**
 * Top bar: the app being downloaded with its progress ring (Steam style); a plain download icon
 * when nothing is downloading. Press to open Downloads.
 */
@Composable
fun DownloadButton(onClick: () -> Unit) {
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { Downloads.init(ctx) }
    val current = Downloads.running.values.filter { it.active }.maxByOrNull { it.since } ?: Downloads.running.values.firstOrNull()
    val shown by animateFloatAsState(current?.progress ?: 0f, tween(600), label = "dl")
    Box(
        Modifier
            .size(44.dp)
            .tvClickable(CircleShape, 1.1f, glow = Palette.Accent, onClick = onClick)
            .glass(CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        // Same ring as the battery next to it: open at the bottom, filling clockwise from the
        // bottom-left — here with the download's progress, in the mode's colour
        Canvas(Modifier.size(44.dp)) {
            val u = size.width / 44f
            val c = Offset(22f * u, 22f * u)
            val r = 16f * u
            val sw = 2.6f * u
            val tl = Offset(c.x - r, c.y - r)
            val sz = Size(r * 2, r * 2)
            val gap = 76f
            val start = 90f + gap / 2f
            val len = 360f - gap
            drawArc(Palette.Text.copy(alpha = 0.18f), start, len, false, tl, sz, style = Stroke(sw, cap = StrokeCap.Round))
            if (current != null) drawArc(Palette.Accent, start, len * shown.coerceIn(0.02f, 1f), false, tl, sz, style = Stroke(sw, cap = StrokeCap.Round))
        }
        if (current == null) {
            AppIcon(Ic.Download, size = 16.dp)
        } else {
            val icon = current.icon?.asImageBitmap() ?: rememberAppIcon(current.pkg)
            if (icon != null) Image(icon, null, Modifier.size(20.dp).clip(RoundedCornerShape(5.dp)))
            else AppIcon(Ic.Download, size = 16.dp, tint = Palette.Accent)
        }
    }
}

/**
 * Downloads page (Steam style): the download in progress with its artwork, network speed and
 * progress; Up Next; Completed (Clear All). B goes back.
 */
@Composable
fun DownloadsScreen(artFor: (String) -> String?, onOpenApp: (String) -> Unit, onBack: () -> Unit) {
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { Downloads.init(ctx) }
    DisposableEffect(Unit) { Downloads.watch(true); onDispose { Downloads.watch(false) } }
    var tick by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(1000); tick++ } }
    val all = Downloads.running.values.sortedByDescending { it.active }.toList()
    val current = all.firstOrNull()
    val rest = all.drop(1)
    val first = remember { FocusRequester() }
    val rootView = LocalView.current
    LaunchedEffect(Unit) {
        repeat(4) {
            delay(if (it == 0) 120L else 180L)
            rootView.isFocusableInTouchMode = true
            if (!rootView.hasFocus()) rootView.requestFocusFromTouch()
            if (runCatching { first.requestFocus() }.isSuccess) return@LaunchedEffect
        }
    }
    val free = remember(tick / 5) { freeSpace() }

    Column(
        Modifier
            .fillMaxSize()
            .background(Palette.Bg)
            .onPreviewKeyEvent { e ->
                if (e.type == KeyEventType.KeyDown && e.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_BUTTON_B) { onBack(); true } else false
            },
    ) {
        // ---------- Header: what's downloading now ----------
        Box(Modifier.fillMaxWidth().height(190.dp)) {
            val art = current?.let { artFor(it.pkg) }
            if (art != null) AsyncImage(model = art, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            else Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Palette.Accent.copy(alpha = .35f), Color(0xFF10131A)))))
            Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(Color.Black.copy(alpha = .25f), Color.Black.copy(alpha = .92f)))))
            Row(Modifier.fillMaxSize().padding(horizontal = 22.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                // Left: back + the app
                Column(Modifier.weight(1f)) {
                    Box(Modifier.size(36.dp).tvClickable(CircleShape, 1.1f, onClick = onBack).background(Color.White.copy(alpha = .1f)), contentAlignment = Alignment.Center) {
                        AppIcon(Ic.Back, size = 17.dp)
                    }
                    Spacer(Modifier.weight(1f))
                    if (current != null) Row(verticalAlignment = Alignment.CenterVertically) {
                        val icon = current.icon?.asImageBitmap() ?: rememberAppIcon(current.pkg)
                        if (icon != null) Image(icon, null, Modifier.size(46.dp).clip(RoundedCornerShape(11.dp)))
                        Spacer(Modifier.width(12.dp))
                        Text(current.label, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    } else Text("Downloads", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold)
                }
                // Right: speed, progress
                Column(Modifier.width(430.dp)) {
                    Row {
                        Stat("NETWORK", mbps(Downloads.speed.lastOrNull() ?: 0f), Palette.Accent, Modifier.weight(1f))
                        Stat("PEAK", mbps(Downloads.peak), Palette.Accent, Modifier.weight(1f))
                        Stat("FREE SPACE", size(free), Palette.Green, Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(10.dp))
                    SpeedGraph(Modifier.fillMaxWidth().height(26.dp))
                    Spacer(Modifier.height(8.dp))
                    if (current != null) {
                        val p = current.progress.coerceIn(0f, 1f)
                        Row {
                            Text(if (current.active) "Downloading" else "Waiting", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            Text(
                                if (current.size > 0) "${size((current.size * p).toLong())} / ${size(current.size)}" else "${(p * 100).toInt()}%",
                                color = Palette.TextDim, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                            )
                        }
                        Spacer(Modifier.height(5.dp))
                        ProgressBar(p)
                        Spacer(Modifier.height(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            val left = Downloads.secondsLeft(current.id)
                            Text(left?.let { "Estimated ${duration(it)} remaining" } ?: "Estimating time…", color = Palette.TextDim, fontSize = 12.sp, modifier = Modifier.weight(1f))
                            PillButton("Play Store", icon = Ic.Store, modifier = Modifier.focusRequester(first)) {
                                runCatching {
                                    ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=${current.pkg}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                }
                            }
                        }
                    } else {
                        Text("Nothing is downloading. Apps you install or update in the Play Store show up here.", color = Palette.TextDim, fontSize = 12.sp, lineHeight = 17.sp)
                        Spacer(Modifier.height(8.dp))
                        PillButton("Open Play Store", primary = true, icon = Ic.Store, modifier = Modifier.focusRequester(first)) {
                            runCatching {
                                ctx.packageManager.getLaunchIntentForPackage("com.android.vending")?.let { ctx.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                            }
                        }
                    }
                }
            }
        }

        // ---------- Up next · Completed ----------
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 24.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            item { SectionTitle("Up Next", rest.size, if (rest.isEmpty()) null else "AUTO-UPDATES FROM PLAY STORE") }
            if (rest.isEmpty()) item { Text("There are no downloads in the queue", color = Palette.TextDim, fontSize = 13.sp, modifier = Modifier.padding(start = 4.dp, bottom = 8.dp)) }
            items(rest, key = { "q" + it.id }) { d ->
                DownloadRow(d.pkg, d.label, d.icon, artFor(d.pkg), if (d.size > 0) "${size((d.size * d.progress).toLong())} / ${size(d.size)}" else "${(d.progress * 100).toInt()}%", d.progress) {
                    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=${d.pkg}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                }
            }
            item {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 10.dp)) {
                    Box(Modifier.weight(1f)) { SectionTitle("Completed", Downloads.completed.size, null) }
                    if (Downloads.completed.isNotEmpty()) PillButton("Clear All") { Sfx.play(Sfx.S.TOGGLE_OFF); Downloads.clearCompleted() }
                }
            }
            val fmt = SimpleDateFormat("d MMM, HH:mm", Locale.getDefault())
            items(Downloads.completed.toList(), key = { "d" + it.pkg + it.at }) { d ->
                DownloadRow(d.pkg, d.label, null, artFor(d.pkg), "${size(d.size)} · COMPLETED ${fmt.format(Date(d.at)).uppercase()}", null) { onOpenApp(d.pkg) }
            }
        }
    }
}

@Composable
private fun Stat(label: String, value: String, color: Color, modifier: Modifier) {
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(width = 3.dp, height = 10.dp).background(color))
            Spacer(Modifier.width(5.dp))
            Text(label, color = Palette.TextDim, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = .6.sp)
        }
        Text(value, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold)
    }
}

/** The last minute of network speed as thin bars. */
@Composable
private fun SpeedGraph(modifier: Modifier) {
    val data = Downloads.speed.toList()
    Canvas(modifier) {
        if (data.isEmpty()) return@Canvas
        val maxV = (data.maxOrNull() ?: 1f).coerceAtLeast(1f)
        val w = size.width / 60f
        data.forEachIndexed { i, v ->
            val h = (v / maxV) * size.height
            val x = size.width - (data.size - i) * w
            drawRect(Palette.Accent.copy(alpha = .35f + .65f * (i + 1f) / data.size), Offset(x, size.height - h), Size(w * .6f, h))
        }
    }
}

@Composable
private fun ProgressBar(p: Float) {
    val shown by animateFloatAsState(p, tween(500), label = "bar")
    Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(Color.White.copy(alpha = .14f))) {
        Box(Modifier.fillMaxWidth(shown).fillMaxHeight().background(Palette.Accent))
    }
}

@Composable
private fun SectionTitle(title: String, count: Int, right: String?) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 4.dp)) {
        Text(title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.width(6.dp))
        Text("($count)", color = Palette.TextDim, fontSize = 15.sp)
        Spacer(Modifier.width(12.dp))
        Box(Modifier.weight(1f).height(1.dp).background(Color.White.copy(alpha = .12f)))
        if (right != null) { Spacer(Modifier.width(12.dp)); Text(right, color = Palette.TextDim, fontSize = 10.5.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = .6.sp) }
    }
}

@Composable
private fun DownloadRow(pkg: String, label: String, icon: Bitmap?, art: String?, detail: String, progress: Float?, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().tvClickable(RoundedCornerShape(12.dp), 1.01f, onClick = onClick).background(Color.White.copy(alpha = .04f)).padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(width = 112.dp, height = 52.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xFF1A1E27)), contentAlignment = Alignment.Center) {
            if (art != null) AsyncImage(model = art, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            else {
                val ic = icon?.asImageBitmap() ?: rememberAppIcon(pkg)
                if (ic != null) Image(ic, null, Modifier.size(34.dp))
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(label, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(detail, color = Palette.TextDim, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            if (progress != null) { Spacer(Modifier.height(5.dp)); ProgressBar(progress) }
        }
    }
}
