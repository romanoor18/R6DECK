package com.retrohome.launcher

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.BatteryManager
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.scaleOut
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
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
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.ui.graphics.drawscope.withTransform
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

// =====================================================================
// Dynamic Island: black pill at the top centre that morphs to show events
// =====================================================================

data class IslandMsg(
    val text: String,
    val icon: Ic? = null,
    val color: Color = Color.White,
    val progress: Float? = null,
)

@Stable
class IslandState(private val scope: CoroutineScope) {
    var msg by mutableStateOf<IslandMsg?>(null)
        private set
    private var job: Job? = null
    private var sticky: IslandMsg? = null

    /** Show briefly, then shrink back. */
    fun flash(text: String, icon: Ic? = null, color: Color = Color.White, ms: Long = 2600) {
        job?.cancel()
        msg = IslandMsg(text, icon, color)
        job = scope.launch {
            delay(ms)
            msg = sticky
        }
    }

    /** A message that stays (e.g. download progress). null = done. */
    fun sticky(m: IslandMsg?) {
        sticky = m
        if (job?.isActive != true) msg = m
    }
}

@Composable
fun DynamicIsland(state: IslandState, modifier: Modifier = Modifier) {
    val m = state.msg
    // Keep the last message on screen while the pill shrinks away
    var last by remember { mutableStateOf<IslandMsg?>(null) }
    if (m != null) last = m
    // Invisible when idle; pops in with a spring only when there is something to say
    AnimatedVisibility(
        visible = m != null,
        modifier = modifier,
        enter = scaleIn(spring(dampingRatio = 0.62f, stiffness = 380f), initialScale = 0.35f) + fadeIn(tween(160)),
        exit = scaleOut(tween(240, easing = Motion.exit), targetScale = 0.4f) + fadeOut(tween(200)),
    ) {
    Box(
        Modifier
            .clip(CircleShape)
            .background(Color.Black)
            .border(1.dp, Color(0x1AFFFFFF), CircleShape)
    ) {
        AnimatedContent(
            targetState = last,
            transitionSpec = {
                // Text just fades; only the black pill itself morphs to the new width
                textFade().using(SizeTransform(clip = true) { _, _ -> spring(dampingRatio = 0.75f, stiffness = 300f) })
            },
            contentKey = { it?.text?.substringBefore(' ') },
            label = "island",
        ) { cur ->
            if (cur == null) {
                Spacer(Modifier.size(1.dp))
            } else {
                Row(
                    Modifier.height(34.dp).padding(start = 6.dp, end = 14.dp).widthIn(max = 340.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier.size(24.dp).clip(CircleShape).background(cur.color.copy(alpha = 0.18f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        AppIcon(cur.icon ?: Ic.Check, tint = cur.color, size = 14.dp, weight = 2.2f)
                    }
                    Spacer(Modifier.width(9.dp))
                    Text(
                        cur.text, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    cur.progress?.let { p ->
                        Spacer(Modifier.width(10.dp))
                        ProgressRing(p, cur.color)
                    }
                }
            }
        }
    }
    }
}

@Composable
private fun ProgressRing(p: Float, color: Color) {
    val v by animateFloatAsState(p.coerceIn(0f, 1f), tween(400), label = "ring")
    Canvas(Modifier.size(16.dp)) {
        val sw = 2.4.dp.toPx()
        val tl = Offset(sw / 2, sw / 2)
        val sz = Size(size.width - sw, size.height - sw)
        drawArc(color.copy(alpha = 0.25f), 0f, 360f, false, tl, sz, style = Stroke(sw))
        drawArc(color, -90f, 360f * v, false, tl, sz, style = Stroke(sw, cap = StrokeCap.Round))
    }
}

// =====================================================================
// Clock
// =====================================================================

@Composable
fun ClockView(modifier: Modifier = Modifier) {
    val owner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    val now by produceState(LocalDateTime.now(), owner) {
        // Ticks once a minute, and only while the launcher is visible
        owner.lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
            while (true) {
                value = LocalDateTime.now()
                delay(1000L * (60 - value.second).coerceAtLeast(1))
            }
        }
    }
    val time = now.format(DateTimeFormatter.ofPattern("HH:mm"))
    val date = now.format(DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.ENGLISH))
    Column(modifier) {
        // Each digit cross-fades when it changes
        Row {
            time.forEachIndexed { i, ch ->
                AnimatedContent(
                    targetState = ch,
                    transitionSpec = { textFade() },
                    label = "digit$i",
                ) { c ->
                    Text(c.toString(), color = Palette.Text, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.5).sp)
                }
            }
        }
        Text(date, color = Palette.TextDim, fontSize = 10.sp, fontWeight = FontWeight.Medium)
    }
}

// =====================================================================
// Signal + battery in one capsule (iPhone style)
// =====================================================================

data class NetState(val connected: Boolean, val level: Int, val wifi: Boolean)
data class BatteryState(val level: Float, val charging: Boolean)

@Composable
fun rememberNetState(): NetState {
    val ctx = LocalContext.current
    val s by produceState(NetState(false, 0, false)) {
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        val wm = ctx.applicationContext.getSystemService(WifiManager::class.java)
        fun from(caps: NetworkCapabilities?): NetState {
            if (caps == null) return NetState(false, 0, false)
            val wifi = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
            var rssi = caps.signalStrength
            @Suppress("DEPRECATION")
            if (wifi && rssi == NetworkCapabilities.SIGNAL_STRENGTH_UNSPECIFIED) rssi = runCatching { wm.connectionInfo.rssi }.getOrDefault(-60)
            // Signal strength as 0..4 (five dots under the ring)
            val level = if (wifi) {
                val lv = runCatching { wm.calculateSignalLevel(rssi) }.getOrDefault(4)
                (lv * 4 / wm.maxSignalLevel.coerceAtLeast(1)).coerceIn(0, 4)
            } else 4
            return NetState(caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET), level, wifi)
        }
        value = from(cm.getNetworkCapabilities(cm.activeNetwork))
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) { value = from(caps) }
            override fun onLost(network: Network) { value = NetState(false, 0, false) }
        }
        runCatching { cm.registerDefaultNetworkCallback(cb) }
        awaitDispose { runCatching { cm.unregisterNetworkCallback(cb) } }
    }
    return s
}

@Composable
fun rememberBattery(): BatteryState {
    val ctx = LocalContext.current
    val s by produceState(BatteryState(1f, false)) {
        fun read(i: Intent?): BatteryState {
            if (i == null) return value
            val lv = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val sc = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
            val st = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            val charging = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL
            return BatteryState(if (lv >= 0) lv / sc.toFloat() else value.level, charging)
        }
        val r = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, i: Intent?) { value = read(i) }
        }
        value = read(
            ContextCompat.registerReceiver(ctx, r, IntentFilter(Intent.ACTION_BATTERY_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED)
        )
        awaitDispose { runCatching { ctx.unregisterReceiver(r) } }
    }
    return s
}

/**
 * Battery ring + WiFi + signal dots in one round glyph:
 * - the ring is the battery level (turns red when low, green while charging)
 * - the WiFi symbol sits in the middle
 * - five dots in the gap at the bottom show signal strength
 * - when low or charging, the ring opens at the top and the percentage appears there
 */
/** Airplane glyph (Material "flight" path, 24-unit grid, centre ≈ 11.5, 12). */
private val planePath by lazy {
    androidx.compose.ui.graphics.vector.PathParser().parsePathString(
        "M21,16v-2l-8,-5V3.5C13,2.67 12.33,2 11.5,2S10,2.67 10,3.5V9l-8,5v2l8,-2.5V19l-2,1.5V22l3.5,-1 3.5,1v-1.5L13,19v-5.5L21,16z"
    ).toPath()
}

/** Battery colour for a level 0..1, blending smoothly between red, orange, yellow and green. */
fun batteryColor(level: Float): Color {
    val stops = listOf(
        0.10f to Color(0xFFFF3B47),
        0.25f to Color(0xFFFF8A1F),
        0.45f to Color(0xFFFFC92E),
        0.70f to Color(0xFF3DDC84),
    )
    val l = level.coerceIn(0f, 1f)
    if (l <= stops.first().first) return stops.first().second
    for (i in 1 until stops.size) {
        val (a, ca) = stops[i - 1]; val (b, cb) = stops[i]
        if (l <= b) return androidx.compose.ui.graphics.lerp(ca, cb, (l - a) / (b - a))
    }
    return stops.last().second
}

@Composable
fun StatusRing(
    net: NetState,
    battery: BatteryState,
    airplane: Boolean = false,
    alwaysPercent: Boolean = false,
    modifier: Modifier = Modifier,
) {
    // Airplane mode: the WiFi symbol morphs into a plane
    val plane = animateFloatAsState(if (airplane) 1f else 0f, spring(dampingRatio = 0.62f, stiffness = 240f), label = "plane")
    val pct = (battery.level * 100).toInt()
    val critical = battery.level <= 0.15f && !battery.charging
    val low = battery.level <= 0.2f && !battery.charging

    // The percentage only shows for a moment (start, plug/unplug, every 5 %, or a tap),
    // then the ring closes over it. It stays only when the battery is critical.
    var flash by remember { mutableStateOf(true) }
    var poke by remember { mutableStateOf(0) }
    LaunchedEffect(pct / 5, battery.charging, poke) {
        flash = true
        delay(3200)
        flash = false
    }
    val showNumber = alwaysPercent || flash || critical
    // Ring is open at the bottom (iPhone "Duo" style); it closes into a full circle at 100 %
    val bottomGap = animateFloatAsState(
        if (battery.level >= 0.995f) 0f else 76f, spring(dampingRatio = 0.75f, stiffness = 160f), label = "bottomGap",
    )

    val level = animateFloatAsState(battery.level, tween(1100, easing = Motion.easing), label = "lvl")
    val gap = animateFloatAsState(if (showNumber) 64f else 0f, spring(dampingRatio = 0.72f, stiffness = 200f), label = "gap")
    // The ring's colour follows what's left: green when full → yellow → orange → red when nearly empty
    val arcColor = androidx.compose.animation.animateColorAsState(batteryColor(battery.level), tween(Motion.SLOW), label = "arcColor")
    // WiFi: arcs light up with signal strength; when offline a cross draws itself in
    val lit = when {
        !net.connected -> 0
        net.level <= 1 -> 1
        net.level <= 2 -> 2
        else -> 3
    }
    val arcs = (0..2).map { i ->
        animateFloatAsState(
            if (i < lit) 1f else 0.22f,
            tween(Motion.MEDIUM, delayMillis = i * 80, easing = Motion.easing), label = "wifi$i",
        )
    }
    val cross = animateFloatAsState(if (net.connected) 0f else 1f, spring(dampingRatio = 0.7f, stiffness = 260f), label = "cross")

    // Charging: the inside fills with liquid up to the battery level (waves, rising bubbles) with a
    // bolt in the middle; the WiFi symbol steps aside meanwhile. The clock only runs while charging.
    val charge = animateFloatAsState(if (battery.charging) 1f else 0f, tween(700, easing = Motion.easing), label = "charge")
    val liquid = animateFloatAsState(if (battery.charging) battery.level else 0f, tween(1400, easing = Motion.easing), label = "liquid")
    val wavePhase: State<Float>?
    val bubbleT: State<Float>?
    if (battery.charging || charge.value > 0.01f) {
        val tr = rememberInfiniteTransition(label = "charging")
        wavePhase = tr.animateFloat(0f, (2 * Math.PI).toFloat(), infiniteRepeatable(tween(1700, easing = LinearEasing)), label = "wave")
        bubbleT = tr.animateFloat(0f, 1f, infiniteRepeatable(tween(2600, easing = LinearEasing)), label = "bubbles")
    } else { wavePhase = null; bubbleT = null }

    Box(
        modifier
            .size(44.dp)
            .pointerInput(Unit) { detectTapGestures { poke++ } },
        contentAlignment = Alignment.TopCenter,
    ) {
        Canvas(Modifier.size(44.dp)) {
            val u = size.width / 44f
            val c = Offset(22f * u, 22f * u)
            val r = 16f * u
            val sw = 2.6f * u
            val tl = Offset(c.x - r, c.y - r)
            val sz = Size(r * 2, r * 2)
            val stroke = Stroke(sw, cap = StrokeCap.Round)

            // Track: from bottom-left, clockwise over the top, to bottom-right.
            // Gap at the bottom (closes at 100 %) and, while the number shows, a gap at the top.
            val bg = bottomGap.value
            val tg = gap.value
            val start = 90f + bg / 2f
            val leftLen = (180f - bg / 2f - tg / 2f).coerceAtLeast(0f)
            val rightStart = 270f + tg / 2f
            val rightLen = leftLen
            val track = Palette.Text.copy(alpha = 0.18f)
            drawArc(track, start, leftLen, false, tl, sz, style = stroke)
            drawArc(track, rightStart, rightLen, false, tl, sz, style = stroke)
            // Battery level fills from the bottom-left, skipping the top gap
            val fill = (leftLen + rightLen) * level.value.coerceIn(0.02f, 1f)
            drawArc(arcColor.value, start, minOf(fill, leftLen), false, tl, sz, style = stroke)
            if (fill > leftLen) drawArc(arcColor.value, rightStart, fill - leftLen, false, tl, sz, style = stroke)

            // Charging liquid inside the ring, up to the battery level
            val ck = charge.value
            if (ck > 0.01f) {
                val innerR = r - sw / 2f - 1.8f * u
                val bottom = c.y + innerR
                val surface = bottom - 2f * innerR * liquid.value.coerceIn(0f, 1f)
                val col = arcColor.value
                val ph = wavePhase?.value ?: 0f
                val clip = Path().apply { addOval(androidx.compose.ui.geometry.Rect(c, innerR)) }
                clipPath(clip) {
                    drawCircle(col.copy(alpha = 0.08f * ck), radius = innerR, center = c)
                    fun wave(phase: Float, amp: Float, brush: Brush) {
                        val path = Path().apply {
                            moveTo(c.x - innerR, bottom + 2f)
                            val steps = 24
                            for (i in 0..steps) {
                                val x = c.x - innerR + 2f * innerR * i / steps
                                val y = surface + amp * kotlin.math.sin(phase + i / steps.toFloat() * 2f * Math.PI.toFloat() * 1.3f)
                                lineTo(x, y)
                            }
                            lineTo(c.x + innerR, bottom + 2f)
                            close()
                        }
                        drawPath(path, brush)
                    }
                    wave(ph + 2.1f, 1.3f * u, Brush.verticalGradient(listOf(col.copy(alpha = .45f * ck), col.copy(alpha = .30f * ck)), startY = surface, endY = bottom))
                    wave(ph, 1.6f * u, Brush.verticalGradient(listOf(col.copy(alpha = .95f * ck), col.copy(alpha = .70f * ck)), startY = surface, endY = bottom))
                    // Bubbles rising through the liquid
                    val bt = bubbleT?.value ?: 0f
                    for (i in 0 until 5) {
                        val f = (bt + i * 0.21f) % 1f
                        val by = bottom - (bottom - surface) * f
                        if (by < surface + 1.5f * u) continue
                        val bx = c.x + (i - 2) * 3.6f * u + kotlin.math.sin(f * 9f + i) * 0.8f * u
                        drawCircle(Color.White.copy(alpha = .45f * ck * (1f - f)), radius = (0.6f + 0.25f * (i % 3)) * u, center = Offset(bx, by))
                    }
                }
                // The bolt, with a dark edge so it reads on any level
                withTransform({
                    translate(c.x - 12f * u * 0.62f, c.y - 12f * u * 0.62f)
                    scale(0.62f * u, 0.62f * u, pivot = Offset.Zero)
                }) {
                    val bolt = Path().apply {
                        moveTo(13.5f, 2.5f); lineTo(4.5f, 13.5f); lineTo(11f, 13.5f)
                        lineTo(10f, 21.5f); lineTo(19.5f, 10f); lineTo(13f, 10f); close()
                    }
                    drawPath(bolt, Color.Black.copy(alpha = .45f * ck), style = Stroke(2.6f, join = androidx.compose.ui.graphics.StrokeJoin.Round))
                    drawPath(bolt, Color.White.copy(alpha = ck))
                }
            }

            // WiFi symbol in the middle (fades & shrinks away when airplane mode turns on or while charging)
            val p = plane.value * (1f - ck)
            val wifiK = ((1f - plane.value) * (1f - ck)).coerceIn(0f, 1f)
            val wy = c.y + 5f * u
            if (wifiK > 0.01f) withTransform({ scale(0.6f + 0.4f * wifiK, 0.6f + 0.4f * wifiK, pivot = c) }) {
                for (i in 0..2) {
                    val rr = (3.4f + i * 3.4f) * u
                    drawArc(
                        Palette.Text.copy(alpha = arcs[i].value * wifiK), 225f, 90f, false,
                        Offset(c.x - rr, wy - rr), Size(rr * 2, rr * 2), style = Stroke(2.1f * u, cap = StrokeCap.Round),
                    )
                }
                drawCircle(Palette.Text.copy(alpha = (if (net.connected) 1f else 0.4f) * wifiK), 1.6f * u, Offset(c.x, wy - 0.2f * u))
            }

            // Airplane glyph, flying in with a little turn
            if (p > 0.01f) withTransform({
                translate(c.x, c.y)
                rotate(45f - (1f - p) * 60f, pivot = Offset.Zero)
                scale(0.72f * u * (0.5f + 0.5f * p), 0.72f * u * (0.5f + 0.5f * p), pivot = Offset.Zero)
                translate(-11.5f, -12f)
            }) {
                drawPath(planePath, Palette.Text.copy(alpha = p.coerceIn(0f, 1f)))
            }

            // Offline (and not airplane): a red cross over the WiFi symbol
            val x = cross.value * wifiK
            if (x > 0.01f) {
                val cc = Offset(c.x + 6f * u, wy - 1f * u)
                val k = 3f * u * x
                val red = Palette.Accent.copy(alpha = x.coerceIn(0f, 1f))
                drawCircle(Palette.Bg.copy(alpha = 0.9f * x), 5f * u * x, cc)
                drawLine(red, Offset(cc.x - k, cc.y - k), Offset(cc.x + k, cc.y + k), 2f * u, StrokeCap.Round)
                drawLine(red, Offset(cc.x + k, cc.y - k), Offset(cc.x - k, cc.y + k), 2f * u, StrokeCap.Round)
            }
        }
        // Percentage in the opening at the top of the ring
        Text(
            "$pct",
            color = arcColor.value, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold,
            modifier = Modifier.graphicsLayer {
                val v = (gap.value / 64f).coerceIn(0f, 1f)
                alpha = v
                scaleX = 0.5f + 0.5f * v; scaleY = 0.5f + 0.5f * v
                translationY = (-1f - (1f - v) * 4f) * density
            },
        )
    }
}
