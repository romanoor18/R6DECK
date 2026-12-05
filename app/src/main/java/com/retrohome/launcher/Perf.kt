package com.retrohome.launcher

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import androidx.compose.animation.AnimatedContent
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
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import androidx.lifecycle.repeatOnLifecycle
import java.io.File
import kotlin.math.roundToInt

/** One reading of the device's live performance. Null = not readable on this device. */
data class Perf(
    val cpu: Float?,
    val cpuGhz: Float?,
    val gpu: Float?,
    val gpuMhz: Int?,
    val ram: Float,
    val ramUsedGb: Float,
    val ramTotalGb: Float,
    val temp: Float?,
)

data class PerfLive(val now: Perf, val cpuHistory: List<Float>, val gpuHistory: List<Float>)

/** Reads CPU / GPU / RAM / temperature from the system (Snapdragon / Adreno sysfs), with fallbacks. */
object PerfReader {
    private var lastIdle = -1L
    private var lastTotal = -1L
    private var procStatOk = true

    private val cpuDirs: List<File> by lazy {
        (0 until 16).map { File("/sys/devices/system/cpu/cpu$it/cpufreq") }
            .filter { File(it, "scaling_cur_freq").canRead() }
    }

    private val cpuZones: List<File> by lazy {
        File("/sys/class/thermal").listFiles { f -> f.name.startsWith("thermal_zone") }.orEmpty().filter { z ->
            val type = runCatching { File(z, "type").readText().trim() }.getOrDefault("")
            (type.startsWith("cpu") || type.startsWith("cpuss")) && readLong(File(z, "temp")) != null
        }
    }

    private fun readLong(f: File): Long? = runCatching { f.readText().trim().split(' ')[0].toLong() }.getOrNull()

    /** Real CPU load from /proc/stat (if allowed), else null. */
    private fun cpuLoad(): Float? {
        if (!procStatOk) return null
        return try {
            val parts = File("/proc/stat").bufferedReader().use { it.readLine() }
                .trim().split(Regex("\\s+")).drop(1).map { it.toLong() }
            val idle = parts[3] + parts.getOrElse(4) { 0 }
            val total = parts.sum()
            val load = if (lastTotal < 0) null else 1f - (idle - lastIdle).toFloat() / (total - lastTotal).coerceAtLeast(1)
            lastIdle = idle
            lastTotal = total
            load?.coerceIn(0f, 1f)
        } catch (_: Exception) {
            procStatOk = false
            null
        }
    }

    /** Average clock as a fraction of max, plus the fastest core's current clock in GHz. */
    private fun cpuFreq(): Pair<Float, Float>? {
        val pairs = cpuDirs.mapNotNull { d ->
            val cur = readLong(File(d, "scaling_cur_freq"))
            val max = readLong(File(d, "cpuinfo_max_freq"))
            if (cur != null && max != null && max > 0) cur to max else null
        }
        if (pairs.isEmpty()) return null
        return pairs.map { it.first.toFloat() / it.second }.average().toFloat() to pairs.maxOf { it.first } / 1_000_000f
    }

    private fun gpu(): Pair<Float?, Int?> {
        val base = "/sys/class/kgsl/kgsl-3d0"
        val busy = runCatching {
            File("$base/gpu_busy_percentage").readText().trim().removeSuffix("%").trim().toFloat() / 100f
        }.getOrNull()
        val clk = readLong(File("$base/gpuclk"))
        val max = readLong(File("$base/max_gpuclk"))
        val load = busy ?: if (clk != null && max != null && max > 0) clk.toFloat() / max else null
        return load to clk?.let { (it / 1_000_000).toInt() }
    }

    private fun temp(ctx: Context): Float? {
        val cpu = cpuZones.mapNotNull { readLong(File(it, "temp")) }.maxOrNull()
            ?.let { if (it > 1000) it / 1000f else it.toFloat() }
        if (cpu != null) return cpu
        // Fallback: battery temperature (tenths of °C)
        val i: Intent? = ContextCompat.registerReceiver(
            ctx, null, IntentFilter(Intent.ACTION_BATTERY_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        return i?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1)?.takeIf { it > 0 }?.div(10f)
    }

    fun read(ctx: Context): Perf {
        val am = ctx.getSystemService(ActivityManager::class.java)
        val mi = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        val freq = cpuFreq()
        val (g, mhz) = gpu()
        val gb = 1024f * 1024f * 1024f
        return Perf(
            cpu = cpuLoad() ?: freq?.first,
            cpuGhz = freq?.second,
            gpu = g,
            gpuMhz = mhz,
            ram = 1f - mi.availMem.toFloat() / mi.totalMem,
            ramUsedGb = (mi.totalMem - mi.availMem) / gb,
            ramTotalGb = mi.totalMem / gb,
            temp = temp(ctx),
        )
    }
}

/** Live readings every 1.5 s, with a short history for the sparklines. */
@Composable
fun rememberPerfLive(): PerfLive? {
    val ctx = LocalContext.current
    val owner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    val s by produceState<PerfLive?>(null, owner) {
        val cpuH = ArrayDeque<Float>()
        val gpuH = ArrayDeque<Float>()
        // Only sample while the launcher is visible — nothing runs while you are playing
        owner.lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
            while (true) {
                val p = withContext(Dispatchers.IO) { PerfReader.read(ctx) }
                p.cpu?.let { cpuH.addLast(it); if (cpuH.size > 24) cpuH.removeFirst() }
                p.gpu?.let { gpuH.addLast(it); if (gpuH.size > 24) gpuH.removeFirst() }
                value = PerfLive(p, cpuH.toList(), gpuH.toList())
                delay(1500)
            }
        }
    }
    return s
}

/** "Device" card on the home view: CPU / GPU with live sparklines, RAM and temperature. */
@Composable
fun PerfCard(modifier: Modifier = Modifier) {
    val live = rememberPerfLive()
    val p = live?.now
    Column(modifier.fillMaxWidth().glass(CardShape).padding(horizontal = 12.dp, vertical = 9.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("DEVICE", color = Palette.TextDim, fontSize = 9.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.4.sp)
            // Current Retroid performance mode, in the mode's colour
            currentPerfMode?.let { m ->
                Spacer(Modifier.width(7.dp))
                Text(
                    m.label.uppercase(), color = Palette.Accent, fontSize = 8.5.sp, fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 0.8.sp, maxLines = 1,
                )
            }
            Spacer(Modifier.weight(1f))
            LiveDot()
            Spacer(Modifier.width(5.dp))
            Text("LIVE", color = Palette.Green, fontSize = 8.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.sp)
        }
        Spacer(Modifier.height(5.dp))
        Row {
            Meter("CPU", p?.cpu, p?.cpuGhz?.let { "%.2f GHz".format(it) } ?: "—", live?.cpuHistory, Modifier.weight(1f))
            Spacer(Modifier.width(12.dp))
            Meter("GPU", p?.gpu, p?.gpuMhz?.let { "$it MHz" } ?: "—", live?.gpuHistory, Modifier.weight(1f))
        }
        Spacer(Modifier.height(6.dp))
        Row {
            Meter("RAM", p?.ram, p?.let { "%.1f / %.0f GB".format(it.ramUsedGb, it.ramTotalGb) } ?: "—", null, Modifier.weight(1f))
            Spacer(Modifier.width(12.dp))
            Meter(
                "TEMP", p?.temp?.let { ((it - 30f) / 60f).coerceIn(0f, 1f) },
                if (p?.temp != null) "CPU" else "—", null, Modifier.weight(1f),
                valueText = p?.temp?.let { "${it.roundToInt()}°" },
            )
        }
    }
}

@Composable
private fun LiveDot() {
    val t = rememberInfiniteTransition(label = "live")
    val a by t.animateFloat(0.35f, 1f, infiniteRepeatable(tween(800), RepeatMode.Reverse), label = "liveA")
    Canvas(Modifier.size(6.dp).graphicsLayer { alpha = a }) { drawCircle(Palette.Green) }
}

@Composable
private fun Meter(
    label: String,
    fraction: Float?,
    sub: String,
    history: List<Float>?,
    modifier: Modifier,
    valueText: String? = null,
) {
    val v = animateFloatAsState(fraction ?: 0f, spring(dampingRatio = 0.9f, stiffness = 90f), label = "meter")
    val color by animateColorAsState(
        when {
            (fraction ?: 0f) > 0.85f -> Palette.Accent
            (fraction ?: 0f) > 0.6f -> Palette.Gold
            else -> Palette.Green
        },
        tween(Motion.SLOW), label = "meterColor",
    )
    Column(modifier) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(label, color = Palette.TextFaint, fontSize = 8.5.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.8.sp)
            Spacer(Modifier.weight(1f))
            // The number cross-fades when it changes
            AnimatedContent(
                targetState = valueText ?: fraction?.let { "${(it * 100).roundToInt()}%" } ?: "—",
                transitionSpec = { textFade() },
                label = "num",
            ) { txt -> Text(txt, color = Palette.Text, fontSize = 12.5.sp, fontWeight = FontWeight.ExtraBold, lineHeight = 15.sp) }
        }
        if (history != null) {
            Spacer(Modifier.height(2.dp))
            Sparkline(history, color)
        }
        Spacer(Modifier.height(3.dp))
        Canvas(Modifier.fillMaxWidth().height(3.5.dp)) {
            val r = CornerRadius(size.height / 2)
            drawRoundRect(Color.White.copy(alpha = 0.1f), cornerRadius = r)
            drawRoundRect(color, size = Size(size.width * v.value.coerceIn(0.02f, 1f), size.height), cornerRadius = r)
        }
        Spacer(Modifier.height(2.dp))
        Text(sub, color = Palette.TextFaint, fontSize = 8.sp, lineHeight = 10.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

/** Line chart that glides left smoothly as new samples come in. */
@Composable
private fun Sparkline(values: List<Float>, color: Color) {
    val glide = remember { Animatable(0f) }
    LaunchedEffect(values.size, values.lastOrNull()) {
        glide.snapTo(1f)
        glide.animateTo(0f, tween(1450, easing = LinearEasing))
    }
    Canvas(Modifier.fillMaxWidth().height(13.dp)) {
        if (values.size < 2) return@Canvas
        val n = 24
        val dx = size.width / (n - 2)
        val s = glide.value
        val start = n - values.size
        fun pt(i: Int): Offset {
            val x = (start + i - 1 + s) * dx
            val y = size.height - values[i].coerceIn(0f, 1f) * (size.height - 2.dp.toPx()) - 1.dp.toPx()
            return Offset(x, y)
        }
        val line = Path().apply {
            moveTo(pt(0).x, pt(0).y)
            for (i in 1 until values.size) lineTo(pt(i).x, pt(i).y)
        }
        val area = Path().apply {
            addPath(line)
            lineTo(pt(values.size - 1).x, size.height)
            lineTo(pt(0).x, size.height)
            close()
        }
        clipRect {
            drawPath(area, Brush.verticalGradient(listOf(color.copy(alpha = 0.35f), Color.Transparent)))
            drawPath(line, color, style = Stroke(1.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}
