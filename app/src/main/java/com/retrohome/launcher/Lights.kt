package com.retrohome.launcher

import android.content.Context
import android.provider.Settings
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** What drives the lights around the two thumbsticks. */
enum class LightMode(val label: String, val hint: String) {
    SYSTEM("System", "R6DECK leaves the lights to Retroid's own settings."),
    OFF("Off", "Both stick lights off."),
    STATUS("Status", "Left stick: RAM in use (green → yellow → red). Right stick: battery (its colour by charge)."),
    SCREEN("Screen colour", "Both sticks take the main colour on screen: the artwork of the game you're on (a red picture → red light). Start a game and they keep its colour."),
    PERF("Mode colour", "Both sticks glow in the performance mode's colour."),
    CUSTOM("Custom", "Your own colour — the same on both sticks, or a different one on each."),
}

val LIGHT_SWATCHES = listOf(
    Color(0xFFFF4D6D), Color(0xFFFF7A1A), Color(0xFFFFC857), Color(0xFF2BD47D), Color(0xFF00D1C1),
    Color(0xFF4DA3FF), Color(0xFF6C5CE7), Color(0xFFB45CFF), Color(0xFFFF5CC8), Color(0xFFFFFFFF),
)
val LIGHT_LEVELS = listOf("Low" to 0.35f, "Mid" to 0.65f, "High" to 1f)

/** The light choices, kept between launches. */
class LightPrefs(ctx: Context) {
    private val p = ctx.getSharedPreferences("stick_lights", Context.MODE_PRIVATE)

    var mode: LightMode
        get() = runCatching { LightMode.valueOf(p.getString("mode", null) ?: "SYSTEM") }.getOrDefault(LightMode.SYSTEM)
        set(v) { p.edit().putString("mode", v.name).apply() }
    var color: Color
        get() = Color(p.getInt("color", 0xFF4DA3FF.toInt()))
        set(v) { p.edit().putInt("color", v.toArgb()).apply() }
    var brightness: Float
        get() = p.getFloat("brightness", 1f)
        set(v) { p.edit().putFloat("brightness", v).apply() }
    /** Custom: the right stick's own colour (used when [split] is on; [color] is then the left one). */
    var colorRight: Color
        get() = Color(p.getInt("color_right", p.getInt("color", 0xFF4DA3FF.toInt())))
        set(v) { p.edit().putInt("color_right", v.toArgb()).apply() }
    /** Custom: a different colour on each stick. */
    var split: Boolean
        get() = p.getBoolean("split", false)
        set(v) { p.edit().putBoolean("split", v).apply() }

    /** Retroid's own light settings from before R6DECK took over; put back on "System". */
    var saved: List<String>?
        get() = p.getString("saved", null)?.split('|')?.takeIf { it.size == 3 }
        set(v) { p.edit().apply { if (v == null) remove("saved") else putString("saved", v.joinToString("|")) }.apply() }
}

private const val KEY_ENABLED = "joystick_light_enabled"
private const val KEY_COLORS = "joystick_led_light_picker_color"
private const val KEY_LEVEL = "led_light_brightness_percent"

private fun hex(c: Color) = String.format("#ff%06x", c.toArgb() and 0xFFFFFF)

/** The light settings as Retroid has them now: enabled, colours, brightness (raw strings). */
fun readStickLights(ctx: Context): List<String> = listOf(KEY_ENABLED, KEY_COLORS, KEY_LEVEL).map {
    runCatching { Settings.System.getString(ctx.contentResolver, it) }.getOrNull() ?: ""
}

private suspend fun callLights(ctx: Context, enabled: String, colors: String?, brightness: Float?): Boolean =
    withContext(Dispatchers.IO) {
        if (!perfHelperInstalled(ctx)) return@withContext false
        repeat(2) { attempt ->
            if (attempt > 0) delay(300)
            val ok = runCatching {
                ctx.contentResolver.call(
                    android.net.Uri.parse("content://com.retrohome.perfhelper"), "setLights", null,
                    android.os.Bundle().apply {
                        putString("enabled", enabled)
                        if (colors != null) putString("colors", colors)
                        if (brightness != null) putFloat("brightness", brightness)
                    },
                )?.getBoolean("ok") == true
            }.getOrDefault(false)
            if (ok) return@withContext true
        }
        false
    }

/**
 * Sets both stick lights through the R6DECK Perf Helper. Retroid's own settings service watches
 * these settings and changes the LEDs straight away.
 */
suspend fun writeStickLights(ctx: Context, on: Boolean, left: Color?, right: Color?, brightness: Float): Boolean =
    callLights(
        ctx,
        enabled = if (on) "1,1" else "0,0",
        colors = if (left != null && right != null) "${hex(left)},${hex(right)}" else null,
        brightness = brightness,
    )

/** Puts Retroid's own light settings back (from [readStickLights]). */
suspend fun restoreStickLights(ctx: Context, saved: List<String>): Boolean {
    val enabled = saved[0].takeIf { it.matches(Regex("[01],[01]")) } ?: "0,0"
    val colors = saved[1].takeIf { it.matches(Regex("#[0-9a-fA-F]{8},#[0-9a-fA-F]{8}")) }
    val level = saved[2].toFloatOrNull()
    return callLights(ctx, enabled, colors, level)
}

/**
 * Stick Lights sheet: choose what the lights follow (RAM & WiFi rings, the performance mode, your
 * own colour), how bright, or hand them back to Retroid's settings. Shows both sticks live.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LightsSheet(
    mode: LightMode,
    color: Color,
    brightness: Float,
    left: Color?,
    right: Color?,
    helper: Boolean,
    onMode: (LightMode) -> Unit,
    onColor: (Color) -> Unit,
    onBrightness: (Float) -> Unit,
    onClose: () -> Unit,
) {
    androidx.compose.ui.window.Dialog(
        onDismissRequest = onClose,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
    ) {
        FullScreenDialogWindow()
        val first = remember { FocusRequester() }
        LaunchedEffect(Unit) { repeat(4) { delay(90); runCatching { first.requestFocus() } } }
        Column(
            Modifier
                .widthIn(max = 470.dp)
                .fillMaxWidth(0.94f)
                .clip(RoundedCornerShape(24.dp))
                .background(Color(0xFF151923))
                .border(1.dp, Palette.Border, RoundedCornerShape(24.dp))
                .padding(20.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIcon(Ic.Light, size = 24.dp, tint = left ?: Color.White)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Stick Lights", color = Palette.Text, fontSize = 17.sp, fontWeight = FontWeight.ExtraBold)
                    Text("The lights around the two thumbsticks", color = Palette.TextDim, fontSize = 11.sp)
                }
                StickDot("L", left)
                Spacer(Modifier.width(8.dp))
                StickDot("R", right)
            }
            Spacer(Modifier.height(16.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                LightMode.entries.forEach { m ->
                    SheetChip(m.label, selected = m == mode, modifier = if (m == mode) Modifier.focusRequester(first) else Modifier) { onMode(m) }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(mode.hint, color = Palette.TextDim, fontSize = 11.5.sp, lineHeight = 16.sp)

            if (mode == LightMode.CUSTOM) {
                Spacer(Modifier.height(14.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    LIGHT_SWATCHES.forEach { c -> Swatch(c, selected = c.toArgb() == color.toArgb()) { onColor(c) } }
                }
            }
            if (mode != LightMode.SYSTEM && mode != LightMode.OFF) {
                Spacer(Modifier.height(14.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Brightness", color = Palette.Text, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(92.dp))
                    LIGHT_LEVELS.forEach { (label, v) ->
                        SheetChip(label, selected = kotlin.math.abs(v - brightness) < 0.01f) { onBrightness(v) }
                        Spacer(Modifier.width(8.dp))
                    }
                }
            }
            if (!helper) {
                Spacer(Modifier.height(12.dp))
                Text(
                    "Needs the R6DECK Perf Helper (the same companion app as the performance mode).",
                    color = Palette.Gold, fontSize = 11.5.sp, lineHeight = 16.sp,
                )
            }
            Spacer(Modifier.height(18.dp))
            Row {
                Spacer(Modifier.weight(1f))
                PillButton("Done", primary = true, icon = Ic.Check, onClick = onClose)
            }
        }
    }
}

/** One stick in the preview: its light colour, or a dim ring when it's off / not ours. */
@Composable
private fun StickDot(label: String, c: Color?) {
    val shown by animateColorAsState(c ?: Color.White.copy(alpha = 0.12f), tween(Motion.MEDIUM), label = "stick$label")
    Box(
        Modifier.size(30.dp).clip(CircleShape).background(shown)
            .border(2.dp, Color.White.copy(alpha = 0.25f), CircleShape),
        contentAlignment = Alignment.Center,
    ) { Text(label, color = if (c != null) Color.Black.copy(alpha = 0.7f) else Palette.TextDim, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold) }
}

@Composable
private fun SheetChip(text: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val bg by animateColorAsState(if (selected) Color.White else Color.White.copy(alpha = 0.08f), tween(Motion.FAST), label = "chipBg")
    Text(
        text, color = if (selected) Color.Black else Palette.Text, fontSize = 12.sp, fontWeight = FontWeight.Bold,
        modifier = modifier
            .tvClickable(PillShape, 1.05f, onClick = onClick)
            .background(bg)
            .padding(horizontal = 14.dp, vertical = 7.dp),
    )
}

@Composable
private fun Swatch(c: Color, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .size(30.dp)
            .tvClickable(CircleShape, 1.15f, onClick = onClick)
            .background(c)
            .border(if (selected) 3.dp else 0.dp, if (selected) Color.White else Color.Transparent, CircleShape),
    )
}
