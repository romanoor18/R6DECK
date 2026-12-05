package com.retrohome.launcher

import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import android.view.InputDevice
import android.view.KeyEvent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * How the face buttons are laid out — the footer shows each button where it sits on the pad.
 * - XBOX: Retroid "Controller style: Xbox" (A at the bottom, B right, X left, Y top) or an
 *   external Xbox-type pad
 * - RETRO: Retroid "Controller style: Retro" — Nintendo layout (A right, B bottom, X top, Y left)
 *   — or an external Nintendo pad
 * - PLAYSTATION: an external Sony pad (✕ bottom, ○ right, □ left, △ top: same places as Xbox)
 */
enum class PadStyle { XBOX, RETRO, PLAYSTATION }

/** What the footer follows: Retroid's own Controller style tile, or a fixed choice. */
enum class PadLayoutChoice(val label: String) { AUTO("Auto"), XBOX("Xbox"), RETRO("Retro") }

/** The controller in use, learned from the button presses themselves. */
object Pad {
    /** Style of an external controller, or null while the built-in Retroid controls are used. */
    var external by mutableStateOf<PadStyle?>(null)
        private set
    /** Last pressed key (for the footer glyph "press" light-up). */
    var pressedKey by mutableIntStateOf(0)
        private set
    var pressedAt by mutableLongStateOf(0L)
        private set

    /** Your choice in Settings → Controller (Auto follows Retroid's Controller style tile). */
    var choice by mutableStateOf(PadLayoutChoice.AUTO)

    fun load(ctx: Context) {
        // The footer now always follows the RP6's real Controller style (switched from the
        // Controller page), so an old "show as Xbox / Retro" choice is dropped
        choice = PadLayoutChoice.AUTO
        ctx.getSharedPreferences("ui", Context.MODE_PRIVATE).edit().remove("pad_layout").apply()
    }

    fun choose(ctx: Context, c: PadLayoutChoice) {
        choice = c
        ctx.getSharedPreferences("ui", Context.MODE_PRIVATE).edit().putString("pad_layout", c.name).apply()
    }

    /** Retroid's USB vendor id: the RP6's own controls (also its virtual mouse). */
    private const val RETROID_VENDOR = 0x2022

    private fun isPad(dev: InputDevice?) =
        dev != null && (dev.supportsSource(InputDevice.SOURCE_GAMEPAD) || dev.supportsSource(InputDevice.SOURCE_JOYSTICK))

    fun onKey(e: KeyEvent) {
        val dev = e.device
        if (isPad(dev)) {
            dev!!
            // The RP6's own controls report themselves as "external" and even call themselves
            // "Xbox Wireless Controller" in Xbox style — they're not: their layout comes from
            // Retroid's Controller style tile (or your choice), not from the device itself
            val builtIn = !dev.isExternal || dev.vendorId == RETROID_VENDOR ||
                dev.name.orEmpty().contains("Retroid", ignoreCase = true)
            val style = if (builtIn) null else when (dev.vendorId) {
                0x054C -> PadStyle.PLAYSTATION // Sony
                0x057E -> PadStyle.RETRO       // Nintendo
                else -> PadStyle.XBOX          // Microsoft, 8BitDo (X-input) & most others
            }
            if (external != style) external = style
            val name = if (builtIn) "Retroid Pocket controls" else dev.name.orEmpty()
            if (deviceName != name) deviceName = name
        }
        when (e.action) {
            KeyEvent.ACTION_DOWN -> {
                if (e.repeatCount == 0) {
                    pressedKey = e.keyCode
                    pressedAt = SystemClock.uptimeMillis()
                }
                if (held[e.keyCode] != true) held[e.keyCode] = true
            }
            KeyEvent.ACTION_UP -> held.remove(e.keyCode)
        }
    }

    // ---------- Live input (Controller page) ----------

    /** Name of the controller last used. */
    var deviceName by mutableStateOf("")
        private set
    /** Buttons held right now (key codes). */
    val held = androidx.compose.runtime.mutableStateMapOf<Int, Boolean>()
    var lx by androidx.compose.runtime.mutableFloatStateOf(0f)
        private set
    var ly by androidx.compose.runtime.mutableFloatStateOf(0f)
        private set
    var rx by androidx.compose.runtime.mutableFloatStateOf(0f)
        private set
    var ry by androidx.compose.runtime.mutableFloatStateOf(0f)
        private set
    /** Analog triggers 0…1. */
    var lt by androidx.compose.runtime.mutableFloatStateOf(0f)
        private set
    var rt by androidx.compose.runtime.mutableFloatStateOf(0f)
        private set
    var hatX by mutableIntStateOf(0)
        private set
    var hatY by mutableIntStateOf(0)
        private set

    /**
     * The Controller page is open: stick moves are only shown, they don't move the selection
     * (MainActivity then turns the D-pad into key presses itself).
     */
    var testing by mutableStateOf(false)

    /** Circularity: the furthest each stick reached in every 5° direction (0 = not yet). */
    const val BUCKETS = 72
    val envL = FloatArray(BUCKETS)
    val envR = FloatArray(BUCKETS)
    /** Bumped whenever the circularity traces change (they're plain arrays). */
    var envVersion by mutableIntStateOf(0)
        private set

    fun resetCircularity() {
        envL.fill(0f); envR.fill(0f); envVersion++
    }

    private fun track(env: FloatArray, x: Float, y: Float): Boolean {
        val r = kotlin.math.sqrt(x * x + y * y)
        if (r < 0.5f) return false // only the outer ring counts: push the stick to its edge
        val a = kotlin.math.atan2(y, x) // -π…π
        val b = (((a + Math.PI) / (2 * Math.PI)) * BUCKETS).toInt().coerceIn(0, BUCKETS - 1)
        if (r <= env[b]) return false
        env[b] = r
        return true
    }

    /** Joystick move: sticks, triggers and the D-pad hat. */
    fun onMotion(e: android.view.MotionEvent) {
        fun ax(a: Int) = e.getAxisValue(a)
        val nlx = ax(android.view.MotionEvent.AXIS_X)
        val nly = ax(android.view.MotionEvent.AXIS_Y)
        val nrx = ax(android.view.MotionEvent.AXIS_Z)
        val nry = ax(android.view.MotionEvent.AXIS_RZ)
        val nlt = maxOf(ax(android.view.MotionEvent.AXIS_BRAKE), ax(android.view.MotionEvent.AXIS_LTRIGGER))
        val nrt = maxOf(ax(android.view.MotionEvent.AXIS_GAS), ax(android.view.MotionEvent.AXIS_RTRIGGER))
        lx = nlx; ly = nly; rx = nrx; ry = nry; lt = nlt; rt = nrt
        hatX = kotlin.math.round(ax(android.view.MotionEvent.AXIS_HAT_X)).toInt()
        hatY = kotlin.math.round(ax(android.view.MotionEvent.AXIS_HAT_Y)).toInt()
        if (testing) {
            val a = track(envL, nlx, nly)
            val b = track(envR, nrx, nry)
            if (a || b) envVersion++
        }
    }

    /** Average distance of the traced edge from a perfect circle, in %, or null until it's traced all round. */
    fun circularityError(env: FloatArray): Float? {
        val filled = env.filter { it > 0f }
        if (filled.size < BUCKETS * 0.9f) return null
        return filled.map { kotlin.math.abs(it - 1f) }.average().toFloat() * 100f
    }

    /** How much of the circle has been traced (0…1). */
    fun coverage(env: FloatArray): Float = env.count { it > 0f } / BUCKETS.toFloat()
}

/**
 * Switch the RP6's Controller style (0 XBox, 1 Retro) silently, through the R6DECK Perf Helper:
 * it writes the same settings the Quick Settings tile writes, and Retroid's settings service
 * rebuilds the controller — no panel appears. False when the helper is missing or too old.
 */
suspend fun setControllerStyleViaHelper(ctx: Context, style: Int): Boolean =
    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        if (!perfHelperInstalled(ctx)) return@withContext false
        runCatching {
            ctx.contentResolver.call(
                android.net.Uri.parse("content://com.retrohome.perfhelper"), "setControllerStyle", null,
                android.os.Bundle().apply { putInt("style", style) },
            )?.getBoolean("ok") == true
        }.getOrDefault(false)
    }

/** Retroid "Controller style" Quick Settings tile: 0 = Xbox, 1 = Retro. */
private fun readAbxyMode(ctx: Context): Int =
    runCatching { Settings.System.getInt(ctx.contentResolver, "temp_abxy_layout_mode") }.getOrDefault(0)

/** Retroid's Controller style setting right now: 0 = XBox, 1 = Retro, 2 = Disconnect. */
@Composable
fun rememberRetroidStyleMode(): Int = watchSetting(Settings.System.getUriFor("temp_abxy_layout_mode"), ::readAbxyMode)

/** Retroid's own Controller style right now (what "Auto" follows). */
@Composable
fun rememberRetroidPadStyle(): PadStyle {
    val mode = rememberRetroidStyleMode()
    return if (mode == 1) PadStyle.RETRO else PadStyle.XBOX
}

/** The layout the footer shows right now: an external pad, your choice, or Retroid's tile. */
@Composable
fun rememberPadStyle(): PadStyle {
    val retroid = rememberRetroidPadStyle()
    Pad.external?.let { return it }
    return when (Pad.choice) {
        PadLayoutChoice.XBOX -> PadStyle.XBOX
        PadLayoutChoice.RETRO -> PadStyle.RETRO
        PadLayoutChoice.AUTO -> retroid
    }
}

private fun keycodeOf(label: String): Int = when (label) {
    "A" -> KeyEvent.KEYCODE_BUTTON_A
    "B" -> KeyEvent.KEYCODE_BUTTON_B
    "X" -> KeyEvent.KEYCODE_BUTTON_X
    "Y" -> KeyEvent.KEYCODE_BUTTON_Y
    "L1" -> KeyEvent.KEYCODE_BUTTON_L1
    "R1" -> KeyEvent.KEYCODE_BUTTON_R1
    "≡" -> KeyEvent.KEYCODE_BUTTON_SELECT
    else -> 0
}

/**
 * Lights up when its button is pressed and fades out again. Nothing moves — the footer answers
 * your hands without anything jumping around.
 */
@Composable
private fun pressGlow(label: String): () -> Float {
    val kc = keycodeOf(label)
    val g = remember { Animatable(0f) }
    LaunchedEffect(Pad.pressedAt) {
        if (Pad.pressedAt > 0 && (Pad.pressedKey == kc ||
                (kc == KeyEvent.KEYCODE_BUTTON_SELECT && Pad.pressedKey == KeyEvent.KEYCODE_MENU))
        ) {
            g.snapTo(1f)
            g.animateTo(0f, tween(420, easing = LinearOutSlowInEasing))
        }
    }
    return { g.value }
}

/** Where a face button sits on the pad. */
internal enum class Spot { TOP, LEFT, RIGHT, BOTTOM }

internal fun spotOf(label: String, style: PadStyle): Spot = when (style) {
    PadStyle.RETRO -> when (label) { "A" -> Spot.RIGHT; "B" -> Spot.BOTTOM; "X" -> Spot.TOP; else -> Spot.LEFT }
    else -> when (label) { "A" -> Spot.BOTTOM; "B" -> Spot.RIGHT; "X" -> Spot.LEFT; else -> Spot.TOP }
}

private val GlyphInk = Color(0xFFF2F4F7)

/** Controller glyph for a footer hint: face buttons, bumpers, MENU, or plain text. */
@Composable
fun BtnGlyph(label: String, style: PadStyle, size: Dp = 24.dp) {
    when (label) {
        "A", "B", "X", "Y" -> FaceGlyph(label, style, size)
        "L1", "R1", "L2", "R2" -> BumperGlyph(label, style)
        "≡" -> MenuGlyph(size)
        else -> KeyCap(label, RoundedCornerShape(6.dp), glowKey = label)
    }
}

/**
 * Face button, Steam style: the four buttons as a diamond of small rings, and the one meant
 * filled in the performance-mode colour — so it shows *where* the button is, whatever letter is
 * printed on it (Xbox and Retro layouts put A in different places).
 */
@Composable
private fun FaceGlyph(label: String, style: PadStyle, dim: Dp) {
    val glow = pressGlow(label)
    val spot = spotOf(label, style)
    Canvas(Modifier.size(dim)) {
        val g = glow()
        val c = center
        val gap = size.minDimension * 0.3f        // centre → each dot
        val r = size.minDimension * 0.165f        // dot radius
        val ring = 1.4.dp.toPx()
        val accent = Palette.Accent
        Spot.entries.forEach { s ->
            val p = when (s) {
                Spot.TOP -> Offset(c.x, c.y - gap)
                Spot.BOTTOM -> Offset(c.x, c.y + gap)
                Spot.LEFT -> Offset(c.x - gap, c.y)
                Spot.RIGHT -> Offset(c.x + gap, c.y)
            }
            if (s == spot) {
                drawCircle(lerp(accent, Color.White, 0.55f * g), radius = r + ring / 2f, center = p)
            } else {
                drawCircle(GlyphInk.copy(alpha = 0.85f), radius = r - ring / 2f, center = p, style = Stroke(ring))
            }
        }
    }
}

/**
 * MENU, Steam style: a solid disc in the performance-mode colour with the three menu lines cut
 * in; it lights up while SELECT / MENU is pressed.
 */
@Composable
private fun MenuGlyph(dim: Dp) {
    val glow = pressGlow("≡")
    Canvas(Modifier.size(dim)) {
        val g = glow()
        drawCircle(lerp(Palette.Accent, Color.White, 0.5f * g))
        val w = size.width * 0.42f
        val sw = 1.8.dp.toPx()
        val x0 = center.x - w / 2f
        for (i in -1..1) {
            val y = center.y + i * size.height * 0.15f
            drawLine(Color(0xFF0B0D12), Offset(x0, y), Offset(x0 + w, y), sw, StrokeCap.Round)
        }
    }
}

/**
 * Key cap for bumpers and anything else, Steam style: a solid light cap with dark lettering
 * (LB / RB on Xbox, L / R on Retro); it fills with the mode colour while pressed.
 */
@Composable
private fun KeyCap(label: String, shape: androidx.compose.ui.graphics.Shape, width: Dp = 30.dp, glowKey: String) {
    val glow = pressGlow(glowKey)
    Box(
        Modifier
            .size(width = width, height = 20.dp)
            .drawBehind {
                val g = glow()
                drawOutline(shape.createOutline(size, layoutDirection, this), lerp(GlyphInk, Palette.Accent, g))
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = Color(0xFF0B0D12), fontSize = 9.5.sp, fontWeight = FontWeight.Black, letterSpacing = 0.2.sp, maxLines = 1)
    }
}

/** Shoulder button: shaped like the real bumper — rounded on the outer top corner. */
@Composable
private fun BumperGlyph(label: String, style: PadStyle) {
    val left = label.startsWith("L")
    val shape = if (left) RoundedCornerShape(topStart = 10.dp, topEnd = 4.dp, bottomStart = 4.dp, bottomEnd = 4.dp)
    else RoundedCornerShape(topStart = 4.dp, topEnd = 10.dp, bottomStart = 4.dp, bottomEnd = 4.dp)
    val text = when {
        style == PadStyle.RETRO -> if (left) "L" else "R"
        style == PadStyle.PLAYSTATION -> label
        else -> if (left) "LB" else "RB"
    }
    KeyCap(text, shape, glowKey = label)
}
