package com.retrohome.launcher

import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Full-screen R6DECK splash: the start-up intro (with the boot sound), and silently for
 * performance-mode changes. Built on the R6DECK brand mark, in the mode's colours.
 *
 * A wide grey ring sweeps in and snaps tight into a thick white ring → comets in the mode's colours
 * swing round it on tilted orbits (passing in front and behind) while sparks fly off → the ring opens
 * and a dot in the mode's colour swings in through the gap to its centre → it blooms into the cream
 * disc and Roman comes out of the ring → the ring thins into the brand ring in the mode's colour, its
 * gap turning to the top right, where the white dot pops in → the R6 badge bounces up → the mark
 * slides left and R6DECK rises letter by letter (the 6 rolling 1 → 6), GAME LAUNCHER and the mode's
 * name type in underneath → it holds, then fades into the home screen. Any button or a tap skips it.
 *
 * AMOLED-friendly: true black everywhere else (those pixels stay off), the whole lockup is sized to
 * stay well inside the screen (nothing ever reaches the edges or gets cut off), and nothing bright
 * stays on screen for long.
 */
object ModeSplash {
    var mode by mutableStateOf<PerfMode?>(null)
        private set
    /** Bumped for every new splash (restarts the animation). */
    var serial by mutableIntStateOf(0)
        private set
    /** Bumped to skip: the splash fades out at once. */
    var skipTick by mutableIntStateOf(0)
        private set

    /** Runs once the splash has faded away (the start-up intro uses it to reveal the home screen). */
    private var onFinished: (() -> Unit)? = null

    /** Last frame the splash really drew (uptime ms). */
    @Volatile internal var lastFrameAt = 0L

    /** On screen right now (drawn within the last moment): only then may it take the buttons. */
    val onScreen: Boolean
        get() = mode != null && SystemClock.uptimeMillis() - lastFrameAt < 400

    /**
     * Plays the splash for [m]. Also the console's start-up intro: same animation, in the mode you're
     * in, fading out straight into the home screen ([finished]).
     */
    fun show(m: PerfMode, finished: (() -> Unit)? = null) {
        mode = m
        serial++
        // A mode change during the intro keeps the intro's "then show home"
        if (finished != null) onFinished = finished
    }

    fun skip() {
        if (mode != null) skipTick++
        BootSound.fadeOut()
    }

    /** The splash starts fading: the home screen comes in underneath it (one continuous move). */
    internal fun fading() {
        val f = onFinished
        onFinished = null
        f?.invoke()
    }

    internal fun done() {
        fading()
        mode = null
    }

    /** The mode's name under the wordmark, in the mode's own colour. */
    data class Look(val color: Color, val label: String)

    fun look(m: PerfMode) = when (m) {
        PerfMode.STANDARD -> Look(m.accent, "STANDARD MODE")
        PerfMode.PERFORMANCE -> Look(m.accent, "PERFORMANCE MODE")
        PerfMode.HIGH -> Look(m.accent, "HIGH PERFORMANCE MODE")
    }
}

/**
 * The boot sound (from your Steam Deck boot video, for this device only), played with the start-up
 * intro. Follows Settings → Sound effects. Skipping fades it out instead of cutting it off.
 */
object BootSound {
    @Volatile private var player: android.media.MediaPlayer? = null

    fun play(ctx: android.content.Context) {
        if (!Sfx.enabled) return
        stop()
        player = runCatching {
            android.media.MediaPlayer.create(
                ctx, R.raw.boot_chime,
                android.media.AudioAttributes.Builder()
                    .setUsage(android.media.AudioAttributes.USAGE_GAME)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build(),
                android.media.AudioManager.AUDIO_SESSION_ID_GENERATE,
            )?.apply {
                setOnCompletionListener { mp -> if (player === mp) player = null; mp.release() }
                start()
            }
        }.getOrNull()
    }

    fun fadeOut() {
        val p = player ?: return
        Thread {
            runCatching {
                for (i in 10 downTo 0) { p.setVolume(i / 10f, i / 10f); Thread.sleep(25) }
            }
            stop()
        }.start()
    }

    private fun stop() {
        val p = player ?: return
        player = null
        runCatching { p.stop() }
        runCatching { p.release() }
    }
}

// ---------- brand ----------
/** R6DECK brand colours (the hoodie red is the brand accent; in the app the mode's colour takes its place). */
val BrandCream = Color(0xFFFCE7CC)
val BrandDark = Color(0xFF0F151C)
val BrandRed = Color(0xFFDD563F)

/** The brand mark's proportions, in ring radii (measured from the brand board). */
private const val M_STROKE = 0.064f     // ring thickness
private const val M_DISC = 0.85f        // cream disc
private const val M_GAP_FROM = -42f     // the ring runs clockwise from here…
private const val M_GAP_TO = 276f       // …to here (the gap is at the top right)
private const val M_DOT_AT = -63f       // the white dot, in the gap
private const val M_DOT = 0.08f
private const val M_BADGE_Y = 0.83f     // R6 badge centre below the ring centre
private const val M_BADGE_W = 0.98f
private const val M_BADGE_H = 0.43f

// ---------- easing ----------
private fun clamp(x: Float, a: Float = 0f, b: Float = 1f) = max(a, min(b, x))
private fun seg(t: Float, a: Float, b: Float) = clamp((t - a) / (b - a))
/** ease-out (cubic) */
private fun eo(x: Float) = 1f - (1f - x) * (1f - x) * (1f - x)
/** ease-out (quint): fast start, very soft landing */
private fun eo5(x: Float) = 1f - (1f - x).let { it * it * it * it * it }
/** ease-in (cubic) */
private fun ei(x: Float) = x * x * x
/** ease-in-out (cubic) */
private fun eio(x: Float) = if (x < .5f) 4f * x * x * x else 1f - ((-2f * x + 2f).let { it * it * it }) / 2f
/** ease-out with a small overshoot */
private fun eback(x0: Float, s: Float = 1.4f): Float { val x = x0 - 1f; return 1f + (s + 1f) * x * x * x + s * x * x }
private fun mix(a: Float, b: Float, x: Float) = a + (b - a) * x
private fun rad(deg: Float) = Math.toRadians(deg.toDouble()).toFloat()

/** Seconds. Holds until [HOLD_UNTIL], then fades for [FADE]. */
private const val HOLD_UNTIL = 5.35f
private const val FADE = 0.42f
/** Where the lockup (slide, R6DECK) starts. */
private const val LOCK = 1.30f

// Sizes in px for a 1080 px tall screen (scaled to the real one, and down further if needed to fit)
private const val RT = 120f          // the ring's radius while it's alone (= the mark before it slides)
private const val THICK = 28f        // thick ring
private const val DOT_BIG = 50f      // the dot inside the open ring
private const val RING = 104f        // mark ring radius (landed)
private const val TEXT_X = 150f      // wordmark start, from the mark's centre
private const val WORD = 96f         // R6DECK
private const val SUB = 22f          // GAME LAUNCHER
private const val LABEL = 17f        // mode name
private const val EMBLEM_BIG = 1.15f // mark scale before it slides into the lockup
/** Seconds per counter tick 1→2 … 5→6 (slowing down like a reel). */
private val TICKS = floatArrayOf(.075f, .08f, .09f, .105f, .13f)

/**
 * A comet on a tilted elliptical orbit round the ring (radii in RT). The lower half of its orbit
 * passes in front of the ring, the upper half behind it.
 */
private class Comet(
    val a: Float, val b: Float, val tilt: Float, val turns: Float, val phase: Float,
    val t0: Float, val t1: Float, val width: Float, val tail: Float, val grey: Boolean = false,
)

private val COMETS = listOf(
    Comet(1.75f, .62f, -18f, .95f, 150f, .30f, 1.95f, 24f, 36f),
    Comet(1.45f, .50f, 22f, -.80f, -30f, .62f, 1.95f, 19f, 34f),
    Comet(2.05f, .85f, -32f, .70f, 40f, .85f, 1.90f, 7f, 60f, grey = true),
    Comet(1.60f, .74f, 40f, 1.10f, 220f, 1.05f, 1.95f, 16f, 32f),
)

/** Little sparks flying off the ring: angle, start, life, from/to radius (in RT). */
private val SPARKS = listOf(
    floatArrayOf(-40f, .55f, .90f, 1.30f, 2.30f),
    floatArrayOf(200f, .75f, .80f, 1.40f, 2.50f),
    floatArrayOf(30f, 1.00f, .80f, 1.25f, 2.20f),
    floatArrayOf(140f, 1.20f, .70f, 1.50f, 2.40f),
    floatArrayOf(-110f, 1.35f, .60f, 1.30f, 2.10f),
    floatArrayOf(75f, 1.50f, .50f, 1.40f, 2.20f),
)

/** Every piece of text the splash draws, measured once (not every frame). */
private class SplashText(
    val letters: List<TextLayoutResult>,   // R (heavy), D E C K (lighter)
    val digits: List<TextLayoutResult>,    // 1 … 6 (the counter, heavy)
    val sub: List<TextLayoutResult>,       // GAME LAUNCHER, one per character
    val label: List<TextLayoutResult>,     // the mode name, one per character
    val badge: TextLayoutResult,           // R6 in the badge
    val spacing: Float,
    val subSpacing: Float,
    val labelSpacing: Float,
    val k: Float,
) {
    val slotW = digits.maxOf { it.size.width }.toFloat()
    val capH = WORD * k * .72f
    /** x of each wordmark slot (R, digit, D, E, C, K) from the text start, and its width. */
    val slots: List<Pair<Float, Float>> = run {
        val widths = listOf(letters[0].size.width.toFloat(), slotW) + letters.drop(1).map { it.size.width.toFloat() }
        var x = 0f
        widths.mapIndexed { i, w -> (x to w).also { x += w + if (i == 1) spacing * 2.2f else spacing } }
    }
    val wordW = slots.last().let { it.first + it.second }
    private fun row(l: List<TextLayoutResult>, gap: Float) = l.sumOf { it.size.width.toDouble() }.toFloat() + gap * (l.size - 1)
    val subW = row(sub, subSpacing)
    val labelW = row(label, labelSpacing)
}

private fun measureSplash(m: TextMeasurer, density: Density, k: Float, labelText: String, accent: Color): SplashText {
    fun style(px: Float, w: FontWeight, c: Color, italic: Boolean = false) = TextStyle(
        fontFamily = Jakarta, fontWeight = w, fontSize = with(density) { (px * k).toSp() }, color = c,
        fontStyle = if (italic) FontStyle.Italic else FontStyle.Normal,
    )
    val heavy = style(WORD, FontWeight.ExtraBold, Color.White, italic = true)
    val light = style(WORD, FontWeight.Medium, Color.White, italic = true)
    return SplashText(
        letters = listOf(m.measure("R", heavy)) + "DECK".map { m.measure(it.toString(), light) },
        digits = (1..6).map { m.measure(it.toString(), heavy.copy(color = accent)) },
        sub = "GAME LAUNCHER".map { m.measure(it.toString(), style(SUB, FontWeight.SemiBold, Color.White.copy(alpha = .62f))) },
        label = labelText.map { m.measure(it.toString(), style(LABEL, FontWeight.Bold, accent)) },
        badge = m.measure(
            buildAnnotatedString { append("R"); withStyle(SpanStyle(color = accent)) { append("6") } },
            style(RING * 0.34f, FontWeight.ExtraBold, Color.White, italic = true),
        ),
        spacing = WORD * k * .02f,
        subSpacing = SUB * k * .42f,
        labelSpacing = LABEL * k * .34f,
        k = k,
    )
}

/** Where everything is at time t — shared by the glow layer and the sharp layer. */
private class Pose(val t: Float, w: Float, h: Float, tx: SplashText) {
    val k = tx.k
    // Centre: in the middle, then slides left so the whole lockup ends up centred
    private val markHalf = (RING * (1f + M_STROKE / 2f)) * k
    private val lockW = markHalf + TEXT_X * k + max(tx.wordW, max(tx.subW, tx.labelW))
    private val finalX = w / 2f - lockW / 2f + markHalf
    val slide = eio(seg(t, 1.98f + LOCK, 2.42f + LOCK))
    val c = Offset(mix(w / 2f, finalX, slide), h / 2f)
    /** Mark scale: a touch bigger while alone, settles as it slides into the lockup. */
    val es = mix(EMBLEM_BIG, 1f, eio(seg(t, 1.95f + LOCK, 2.45f + LOCK)))
    val rt = RT * k

    // ---- The ring: wide & grey → snaps tight, thick and white → thins into the brand ring ----
    val ringOn = eo(seg(t, 0f, .14f))
    val ringR = mix(2.25f * RT, RT, eo5(seg(t, .02f, .62f))) * k
    /** 0 → 1: white thick ring → the brand ring (mode colour, thin, gap at the top right). */
    val brand = eio(seg(t, 2.28f, 2.92f))
    val ringW = mix(mix(5f, THICK, eo(seg(t, .05f, .60f))), RING * EMBLEM_BIG * M_STROKE, brand) * k
    val ringGrey = eo(seg(t, .12f, .50f))
    /** White bloom as it snaps tight. */
    val land = eo(seg(t, .40f, .62f)) * (1f - eo(seg(t, .62f, 1.15f)))
    /** The gap: opens at the right for the dot, then turns to the top right and narrows. */
    val gap = mix(72f * eio(seg(t, 1.80f, 2.05f)), 360f - (M_GAP_TO - M_GAP_FROM), brand)
    val gapAt = mix(0f, (M_GAP_FROM + (M_GAP_TO - 360f)) / 2f, brand)
    /** The ring now (shrinks with the mark once it's the brand ring). */
    val ringNowR get() = if (brand >= 1f) RING * es * k else ringR
    val ringNowW get() = if (brand >= 1f) RING * es * M_STROKE * k else ringW

    // ---- Comets & sparks ----
    fun cometAlpha(c: Comet) = eo(seg(t, c.t0, c.t0 + .16f)) * (1f - eo(seg(t, c.t1 - .22f, c.t1)))
    fun cometAngle(c: Comet, back: Float = 0f) = c.phase + 360f * c.turns * (t - c.t0) - back * (if (c.turns >= 0) 1f else -1f)
    fun orbitPoint(c: Comet, deg: Float): Offset {
        val x = c.a * rt * cos(rad(deg)); val y = c.b * rt * sin(rad(deg))
        val tr = rad(c.tilt)
        return Offset(this.c.x + x * cos(tr) - y * sin(tr), this.c.y + x * sin(tr) + y * cos(tr))
    }
    val cometMix = eo(seg(t, .80f, 1.65f))

    // ---- The dot: swings in through the gap and blooms into the cream disc ----
    val dotOn = eo(seg(t, 1.80f, 1.92f)) * (1f - seg(t, 2.40f, 2.52f))
    val dotPos: Offset = run {
        val out = mix(1.45f, 1.78f, eo(seg(t, 1.82f, 2.06f)))
        val r = out * (1f - ei(seg(t, 2.06f, 2.32f)))
        Offset(c.x + r * rt, c.y)
    }
    val dotR = mix(20f, DOT_BIG, eback(seg(t, 2.20f, 2.36f), 1.2f)) * k
    val dotBlur = seg(t, 2.08f, 2.20f) * (1f - seg(t, 2.30f, 2.36f))
    /** The cream disc growing out of the dot, and Roman inside it. */
    // (gated by time: the overshoot curve isn't exactly 0 at its start in floating point)
    val disc = if (t <= 2.30f) 0f else eback(seg(t, 2.30f, 2.62f), 1.1f)
    val discR get() = mix(DOT_BIG * k, RING * M_DISC * k * (if (brand >= 1f) es else EMBLEM_BIG), disc.coerceAtMost(1.04f))
    val avatar = eo(seg(t, 2.40f, 2.75f))
    /** Bloom where the dot lands. */
    val impact = eo(seg(t, 2.30f, 2.40f)) * (1f - eo(seg(t, 2.40f, 2.85f)))

    // ---- Thin orbits racing round while it turns into the brand ring ----
    val orbits = eo(seg(t, 2.25f, 2.45f)) * (1f - eo(seg(t, 2.80f, 3.05f)))
    val orbitA = 200f + 420f * (t - 2.25f)
    val orbitB = 20f - 380f * (t - 2.25f)

    // ---- White dot in the gap, then the R6 badge ----
    val whiteDot = if (t <= 2.78f) 0f else eback(seg(t, 2.78f, 3.00f), 2.2f)
    val badge = if (t <= 2.88f) 0f else eback(seg(t, 2.88f, 3.18f), 1.8f)

    // ---- Wordmark · GAME LAUNCHER · mode ----
    val textX = c.x + TEXT_X * k
    val baseline = c.y + 6f * k
    val subBaseline = c.y + 52f * k
    val labelBaseline = c.y + 84f * k
    fun letterRise(i: Int) = eo5(seg(t, 2.28f + LOCK + .045f * i, 2.28f + LOCK + .045f * i + .36f))
    val counter: Float = run {
        var s = 2.30f + LOCK
        var v = 1f
        for (d in TICKS) {
            val f = eio(seg(t, s, s + d * .8f))
            v += f
            if (f < 1f) return@run v
            s += d
        }
        v
    }
    // ---- The slice through R6 (the brand wordmark's speed cut), once the 6 has landed (≈ 4.05 s) ----
    // A blade of light shoots through R6, the slit opens up behind it, then the top halves jolt
    // along the cut and spring back into place.
    private val sliceAt = 2.86f + LOCK
    /** 0 → 1: the blade crossing R6. */
    val blade = seg(t, sliceAt, sliceAt + .18f)
    val bladeAlpha = min(1f, blade * 6f) * (1f - seg(t, sliceAt + .12f, sliceAt + .26f))
    /** The slit's top edge and thickness (it sits a little above the middle of the caps). */
    val slitTop = baseline - tx.capH * .47f
    val slitH = tx.capH * .055f
    /** From just before the R to the gap between the 6 and the D, at the slit's height (italic leans right). */
    val slitX0 = textX + tx.slots[0].first - tx.capH * .1f
    val slitX1 = textX + tx.slots[1].first + tx.slots[1].second + tx.spacing * 1.1f + tx.capH * .25f * .44f
    val bladeX = mix(slitX0 - .2f * (slitX1 - slitX0), slitX1, eio(blade))
    /** How open the slit is at x: it widens behind the blade, then the rest catches up. */
    fun slitOpen(x: Float) = if (blade <= 0f) 0f else eo(clamp((bladeX - x) / (.45f * (slitX1 - slitX0)) + seg(t, sliceAt + .08f, sliceAt + .26f)))
    /** The top halves' jolt along the cut: a quick kick, then a damped spring back to 0. */
    val slip: Float = run {
        val s0 = sliceAt + .18f
        if (t <= s0 || t >= s0 + .54f) 0f
        else {
            val x = seg(t, s0 + .06f, s0 + .54f)
            eo(seg(t, s0, s0 + .06f)) * exp(-5f * x) * cos(2.2f * PI.toFloat() * x)
        }
    }
    val digitFlash = seg(t, sliceAt + .04f, sliceAt + .12f) * (1f - seg(t, sliceAt + .12f, sliceAt + .40f))
    fun subChar(j: Int) = eo(seg(t, 2.52f + LOCK + .022f * j, 2.52f + LOCK + .022f * j + .2f))
    fun labelChar(j: Int) = eo(seg(t, 2.82f + LOCK + .018f * j, 2.82f + LOCK + .018f * j + .2f))
    val digitGlow = eo(seg(t, 2.70f + LOCK, 3.10f + LOCK))
    /** A slow breath of light round the ring while it holds. */
    val breathe = seg(t, 3.2f + LOCK, 3.6f + LOCK) * (0.5f + 0.5f * sin((t - 4.5f) * 3.1f))
}

@Composable
fun ModeSplashOverlay() {
    val mode = ModeSplash.mode ?: return
    val look = ModeSplash.look(mode)
    val accent = look.color
    val second = mode.secondary
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer(cacheSize = 64)
    val discImg = ImageBitmap.imageResource(R.drawable.r6_disc)
    var box by remember { mutableStateOf(IntSize.Zero) }
    val tx = remember(box, mode, density) {
        if (box == IntSize.Zero) null
        else {
            // Size for the screen, then shrink if the lockup would come closer than 8 % to the edges
            val k0 = min(box.width, box.height) / 1080f
            val probe = measureSplash(measurer, density, k0, look.label, accent)
            val lockW = RING * (1f + M_STROKE / 2f) * k0 + TEXT_X * k0 + max(probe.wordW, max(probe.subW, probe.labelW)) + RING * k0
            val fit = min(1f, box.width * 0.84f / lockW)
            if (fit >= 0.999f) probe else measureSplash(measurer, density, k0 * fit, look.label, accent)
        }
    }
    var t by remember { mutableFloatStateOf(0f) }
    var fade by remember { mutableFloatStateOf(1f) }
    val serial = ModeSplash.serial
    val skipAtStart = remember(serial) { ModeSplash.skipTick }

    LaunchedEffect(serial) {
        t = 0f; fade = 1f
        val start = SystemClock.uptimeMillis()
        var fadeFrom = -1f
        var last = 0f
        while (true) {
            withFrameNanos { }
            ModeSplash.lastFrameAt = SystemClock.uptimeMillis()
            val now = (SystemClock.uptimeMillis() - start) / 1000f
            // Elastic clock: when a frame comes late (the phone busy starting up), the animation
            // moves on by one frame only, then catches up a little faster (≤ 35 %) — a short
            // pause and a gentle hurry instead of a jump, and it stays in time with the boot sound.
            val dt = now - last
            last = now
            val frame = min(dt, 1f / 30f)
            val behind = now - (t + frame)
            t += frame + if (behind > 0f) min(behind, frame * .35f) else 0f
            if (fadeFrom < 0 && (t >= HOLD_UNTIL || ModeSplash.skipTick != skipAtStart)) {
                fadeFrom = now
                ModeSplash.fading()
            }
            if (fadeFrom >= 0) {
                fade = 1f - clamp((now - fadeFrom) / FADE)
                if (fade <= 0f) break
            }
        }
        ModeSplash.done()
    }

    Box(
        Modifier
            .fillMaxSize()
            .onSizeChanged { box = it }
            .graphicsLayer {
                val e = 1f - fade
                val s = 1f + .035f * eio(e)
                scaleX = s; scaleY = s
                alpha = eio(fade)
            }
            .pointerInput(serial) {
                awaitPointerEventScope {
                    while (true) {
                        val e = awaitPointerEvent()
                        e.changes.forEach { it.consume() }
                        if (e.changes.any { it.pressed }) ModeSplash.skip()
                    }
                }
            }
    ) {
        // True black: on the AMOLED screen these pixels are simply off
        Canvas(Modifier.fillMaxSize()) { drawRect(Color.Black) }
        val text = tx ?: return@Box

        // ---------- Glow: light, blurred, under the sharp layer ----------
        Canvas(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val r = 22f * text.k
                    renderEffect = androidx.compose.ui.graphics.BlurEffect(r, r, androidx.compose.ui.graphics.TileMode.Decal)
                }
        ) {
            val p = Pose(t, size.width, size.height, text)
            val c = p.c
            if (p.ringOn > 0f) {
                val col = lerp(Color.White, accent, p.brand)
                drawCircle(
                    col.copy(alpha = (.10f + .55f * p.land + .22f * p.brand + .12f * p.breathe) * p.ringOn), radius = p.ringNowR, center = c,
                    style = Stroke(p.ringNowW * (1.6f + p.land + p.brand)),
                )
            }
            for (cm in COMETS) {
                val a = p.cometAlpha(cm)
                if (a > 0f) comet(p, cm, cometColor(cm, accent, second, p.cometMix), a * .65f, widthScale = 2.4f, front = null)
            }
            if (p.dotOn > 0f) drawCircle(accent.copy(alpha = .6f * p.dotOn), radius = p.dotR * 1.5f, center = p.dotPos)
            if (p.impact > 0f) drawCircle(BrandCream.copy(alpha = .75f * p.impact), radius = p.discR * 1.25f, center = c)
            if (p.orbits > 0f) {
                arc(c, 1.42f * p.rt, p.orbitA, 150f, 6f * p.k, accent, .5f * p.orbits)
                arc(c, 1.60f * p.rt, p.orbitB + 140f, 140f, 6f * p.k, second, .4f * p.orbits, reverse = true)
            }
            if (p.digitGlow > 0f) {
                val (x, w) = text.slots[1]
                drawCircle(accent.copy(alpha = .34f * p.digitGlow), radius = text.capH * .72f, center = Offset(p.textX + x + w / 2f, p.baseline - text.capH / 2f))
            }
            // The slice's blade glows as it passes
            if (p.bladeAlpha > 0f) {
                val cy = p.slitTop + p.slitH / 2f
                val tail = (p.slitX1 - p.slitX0) * .6f
                clipRect(left = c.x + p.ringNowR * 1.25f, top = 0f, right = p.slitX1 + p.slitH * 4f, bottom = size.height) {
                    drawLine(
                        Brush.horizontalGradient(listOf(Color.Transparent, accent.copy(alpha = .8f * p.bladeAlpha)), startX = p.bladeX - tail, endX = p.bladeX),
                        Offset(p.bladeX - tail, cy), Offset(p.bladeX, cy), strokeWidth = p.slitH * 4f, cap = StrokeCap.Round,
                    )
                }
            }
        }

        // ---------- Sharp layer ----------
        Canvas(Modifier.fillMaxSize()) {
            val p = Pose(t, size.width, size.height, text)
            val c = p.c
            val k = text.k

            // Comets behind the ring
            for (cm in COMETS) {
                val a = p.cometAlpha(cm)
                if (a > 0f) comet(p, cm, cometColor(cm, accent, second, p.cometMix), a, widthScale = 1f, front = false)
            }
            // Sparks
            for (s in SPARKS) {
                val f = seg(p.t, s[1], s[1] + s[2])
                if (f <= 0f || f >= 1f) continue
                val r = mix(s[3], s[4], eo(f)) * p.rt
                val pos = Offset(c.x + r * cos(rad(s[0])), c.y + r * sin(rad(s[0])))
                drawCircle(Color.White.copy(alpha = (1f - f) * min(1f, f * 6f)), radius = 6f * k * (1f - .45f * f), center = pos)
            }
            // Thin orbits
            if (p.orbits > 0f) {
                arc(c, 1.42f * p.rt, p.orbitA, 150f, 6.5f * k, accent, p.orbits)
                arc(c, 1.60f * p.rt, p.orbitB + 140f, 140f, 5f * k, second, p.orbits, reverse = true)
            }

            // The cream disc with Roman coming out of the ring
            if (p.disc > 0f) {
                val r = p.discR
                drawCircle(BrandCream, radius = r, center = c)
                if (p.avatar > 0f) {
                    val clip = Path().apply { addOval(Rect(c, r)) }
                    clipPath(clip) {
                        val s = mix(.7f, 1f, p.avatar)
                        scale(s, Offset(c.x, c.y + r)) {
                            drawImage(
                                discImg, dstOffset = IntOffset((c.x - r).toInt(), (c.y - r).toInt()), dstSize = IntSize((2 * r).toInt(), (2 * r).toInt()),
                                alpha = p.avatar, filterQuality = FilterQuality.High,
                            )
                        }
                    }
                }
            }

            // The ring: white & thick, open for the dot → the brand ring (mode colour, gap top right)
            if (p.ringOn > 0f) {
                val r = p.ringNowR
                val w = p.ringNowW
                val col = lerp(lerp(Color(0xFF8A8D93), Color.White, p.ringGrey), accent, p.brand).copy(alpha = p.ringOn)
                if (p.gap > .5f) drawArc(
                    col, p.gapAt + p.gap / 2f, 360f - p.gap, false,
                    topLeft = Offset(c.x - r, c.y - r), size = Size(2 * r, 2 * r),
                    style = Stroke(w, cap = if (p.brand > .5f) StrokeCap.Round else StrokeCap.Butt),
                ) else drawCircle(col, radius = r, center = c, style = Stroke(w))
            }

            // Comets in front of the ring
            for (cm in COMETS) {
                val a = p.cometAlpha(cm)
                if (a > 0f) comet(p, cm, cometColor(cm, accent, second, p.cometMix), a, widthScale = 1f, front = true)
            }

            // The dot flying in (with a short speed trail)
            if (p.dotOn > 0f) {
                if (p.dotBlur > 0f) for (i in 1..4) {
                    drawCircle(
                        accent.copy(alpha = .22f * p.dotBlur * (5 - i) / 4f), radius = p.dotR * (1f - .08f * i),
                        center = Offset(p.dotPos.x + i * .16f * p.rt, p.dotPos.y),
                    )
                }
                drawCircle(lerp(accent, BrandCream, seg(p.t, 2.30f, 2.42f)).copy(alpha = p.dotOn), radius = p.dotR, center = p.dotPos)
            }

            // The white dot in the gap
            if (p.whiteDot > 0f) {
                val R = p.ringNowR
                val a = rad(M_DOT_AT)
                drawCircle(Color.White, radius = M_DOT * R * p.whiteDot, center = Offset(c.x + cos(a) * .98f * R, c.y + sin(a) * .98f * R))
            }

            // The R6 badge
            if (p.badge > 0f) badge(c, p.ringNowR, accent, text.badge, p.badge, scaleText = p.ringNowR / (RING * k))

            // R6DECK: each letter rises out of the baseline; the 6 rolls 1 → 6
            if (t > 2.2f + LOCK) {
                val over = text.capH * .32f // italic overhang
                val clipTop = p.baseline - text.capH - 7f * k
                val clipBottom = p.baseline + 6f * k
                val slitBottom = p.slitTop + p.slitH
                // While R6 jolts from the slice its top half moves along the cut, the bottom a little the other way
                val jolt = p.slip * text.capH * .10f
                var li = 0
                text.slots.forEachIndexed { i, (x, w) ->
                    val rise = p.letterRise(i)
                    val letter = if (i == 1) -1 else li++
                    if (rise <= 0f) return@forEachIndexed
                    val left = p.textX + x
                    val pad = over + kotlin.math.abs(jolt)
                    fun piece(top: Float, bottom: Float, dx: Float) = clipRect(left = left - pad, top = top, right = left + w + pad, bottom = bottom) {
                        translate(left = dx) {
                            if (i == 1) {
                                val n = floor(p.counter).toInt().coerceIn(1, 6)
                                val f = p.counter - n
                                val step = text.capH * 1.25f
                                val col = lerp(accent, Color.White, .45f * p.digitFlash)
                                for ((d, dy) in listOf(n to -f * step, (n + 1) to (1f - f) * step)) {
                                    if (d > 6) continue
                                    val l = text.digits[d - 1]
                                    drawText(l, color = col, alpha = rise, topLeft = Offset(left + (w - l.size.width) / 2f, p.baseline - l.firstBaseline + dy + (1f - rise) * step))
                                }
                            } else {
                                val l = text.letters[letter]
                                drawText(l, color = lerp(Color(0xFF8A8F98), Color.White, rise), topLeft = Offset(left, p.baseline - l.firstBaseline + (1f - rise) * text.capH * 1.15f))
                            }
                        }
                    }
                    if (i <= 1 && jolt != 0f) {
                        piece(clipTop, p.slitTop, jolt)
                        piece(slitBottom, clipBottom, -.45f * jolt)
                    } else piece(clipTop, clipBottom, 0f)
                }
                // The slit (black on black outside the letters, so only the cut through R6 shows),
                // opening behind the blade like a wedge
                if (p.blade > 0f) {
                    val x0 = p.slitX0
                    val xe = min(p.bladeX, p.slitX1)
                    if (xe > x0) {
                        val cy = p.slitTop + p.slitH / 2f
                        val n = 18
                        val wedge = Path().apply {
                            for (j in 0..n) {
                                val x = mix(x0, xe, j / n.toFloat())
                                val y = cy - p.slitH / 2f * p.slitOpen(x)
                                if (j == 0) moveTo(x, y) else lineTo(x, y)
                            }
                            for (j in n downTo 0) {
                                val x = mix(x0, xe, j / n.toFloat())
                                lineTo(x, cy + p.slitH / 2f * p.slitOpen(x))
                            }
                            close()
                        }
                        drawPath(wedge, Color.Black)
                    }
                }
                // The blade of light, from just before the R to the gap after the 6 (never over the mark or DECK)
                if (p.bladeAlpha > 0f) {
                    val cy = p.slitTop + p.slitH / 2f
                    val tail = (p.slitX1 - p.slitX0) * .75f
                    clipRect(left = c.x + p.ringNowR * 1.25f, top = 0f, right = p.slitX1 + p.slitH * 2f, bottom = size.height) {
                        drawLine(
                            Brush.horizontalGradient(listOf(Color.Transparent, accent.copy(alpha = .9f * p.bladeAlpha)), startX = p.bladeX - tail, endX = p.bladeX),
                            Offset(p.bladeX - tail, cy), Offset(p.bladeX, cy), strokeWidth = p.slitH * 2.2f, cap = StrokeCap.Round,
                        )
                        drawLine(
                            Brush.horizontalGradient(listOf(Color.Transparent, Color.White.copy(alpha = p.bladeAlpha)), startX = p.bladeX - tail * .55f, endX = p.bladeX),
                            Offset(p.bladeX - tail * .55f, cy), Offset(p.bladeX, cy), strokeWidth = p.slitH * .9f, cap = StrokeCap.Round,
                        )
                        drawCircle(Color.White.copy(alpha = p.bladeAlpha), radius = p.slitH * .9f, center = Offset(p.bladeX, cy))
                    }
                }
                // GAME LAUNCHER, then the mode, typed in
                var x = p.textX + 3f * k
                text.sub.forEachIndexed { j, l ->
                    val a = p.subChar(j)
                    if (a > 0f) drawText(l, alpha = a, topLeft = Offset(x, p.subBaseline - l.firstBaseline + 5f * k * (1f - a)))
                    x += l.size.width + text.subSpacing
                }
                x = p.textX + 3f * k
                text.label.forEachIndexed { j, l ->
                    val a = p.labelChar(j)
                    if (a > 0f) drawText(l, alpha = a, topLeft = Offset(x, p.labelBaseline - l.firstBaseline + 5f * k * (1f - a)))
                    x += l.size.width + text.labelSpacing
                }
            }
        }
    }
}

/** The R6 badge at the bottom of the mark (scale [s] pops it in). */
private fun DrawScope.badge(c: Offset, ringR: Float, color: Color, text: TextLayoutResult, s: Float, scaleText: Float) {
    val bw = M_BADGE_W * ringR
    val bh = M_BADGE_H * ringR
    val center = Offset(c.x, c.y + M_BADGE_Y * ringR + (1f - s.coerceAtMost(1f)) * .12f * ringR)
    scale(s, center) {
        drawRoundRect(BrandDark, topLeft = Offset(center.x - bw / 2f, center.y - bh / 2f), size = Size(bw, bh), cornerRadius = CornerRadius(bh / 2f))
        drawRoundRect(color, topLeft = Offset(center.x - bw / 2f, center.y - bh / 2f), size = Size(bw, bh), cornerRadius = CornerRadius(bh / 2f), style = Stroke(.052f * ringR))
        scale(scaleText, center) {
            drawText(text, topLeft = Offset(center.x - text.size.width / 2f, center.y - text.size.height / 2f))
        }
        // Speed cut through the letters
        drawRect(BrandDark, topLeft = Offset(center.x - text.size.width * .55f * scaleText, center.y - .02f * ringR), size = Size(text.size.width * 1.1f * scaleText, .03f * ringR))
    }
}

private fun cometColor(c: Comet, accent: Color, second: Color, mixToAccent: Float) =
    if (c.grey) Color(0xFF8C9AAE) else lerp(second, accent, mixToAccent)

/**
 * One comet: a bright rounded head with a tapering tail along its orbit. [front] = true draws only
 * the parts in front of the ring, false only the parts behind it, null everything (glow layer).
 */
private fun DrawScope.comet(p: Pose, cm: Comet, color: Color, alpha: Float, widthScale: Float, front: Boolean?) {
    val n = 12
    val head = p.cometAngle(cm)
    var prev = p.orbitPoint(cm, head - cm.tail * (if (cm.turns >= 0) 1f else -1f))
    for (i in 1..n) {
        val f = i / n.toFloat()
        val deg = head - cm.tail * (1f - f) * (if (cm.turns >= 0) 1f else -1f)
        val pt = p.orbitPoint(cm, deg)
        val inFront = sin(rad(deg)) > 0f
        if (front == null || front == inFront) {
            drawLine(
                color.copy(alpha = (alpha * (.18f + .82f * f * kotlin.math.sqrt(f))).coerceIn(0f, 1f)), prev, pt,
                strokeWidth = cm.width * p.k * widthScale * (.55f + .45f * f), cap = StrokeCap.Round,
            )
        }
        prev = pt
    }
}

/** A light streak along a circle: faint at its tail, bright at its head ([reverse] = runs the other way). */
private fun DrawScope.arc(c: Offset, r: Float, headAngle: Float, sweep: Float, width: Float, color: Color, alpha: Float, reverse: Boolean = false) {
    val n = 16
    val start = if (reverse) headAngle else headAngle - sweep
    for (i in 0 until n) {
        val f = (i + 1) / n.toFloat()
        val strength = if (reverse) (1f - i / n.toFloat()) else f
        drawArc(
            color.copy(alpha = (alpha * (.15f + .85f * strength * strength)).coerceIn(0f, 1f)), start + sweep * i / n, sweep / n + .6f, false,
            topLeft = Offset(c.x - r, c.y - r), size = Size(2 * r, 2 * r),
            style = Stroke(width, cap = StrokeCap.Butt),
        )
    }
}

// =====================================================================
// The brand mark & wordmark for the rest of the app
// =====================================================================

/** "R6DECK" like the brand wordmark: italic, R6 heavy (the 6 in [accent]), DECK lighter. */
@Composable
fun R6Wordmark(size: TextUnit, accent: Color = Palette.Accent, modifier: Modifier = Modifier) {
    androidx.compose.material3.Text(
        buildAnnotatedString {
            withStyle(SpanStyle(fontWeight = FontWeight.ExtraBold)) { append("R") }
            withStyle(SpanStyle(fontWeight = FontWeight.ExtraBold, color = accent)) { append("6") }
            withStyle(SpanStyle(fontWeight = FontWeight.Medium)) { append("DECK") }
        },
        color = Color.White, fontSize = size, fontFamily = Jakarta, fontStyle = FontStyle.Italic,
        letterSpacing = 0.02.em, maxLines = 1, modifier = modifier,
    )
}

/** Brand lockup: the mark, R6DECK and GAME LAUNCHER underneath. */
@Composable
fun R6Lockup(markSize: androidx.compose.ui.unit.Dp, wordSize: TextUnit, accent: Color = Palette.Accent) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        R6Mark(Modifier.size(markSize), accent)
        Spacer(Modifier.width(markSize * .22f))
        Column(verticalArrangement = Arrangement.Center) {
            R6Wordmark(wordSize, accent)
            androidx.compose.material3.Text(
                "GAME LAUNCHER", color = Color.White.copy(alpha = .6f), fontFamily = Jakarta, fontWeight = FontWeight.SemiBold,
                fontSize = (wordSize.value * .24f).sp, letterSpacing = 0.42.em, maxLines = 1,
            )
        }
    }
}

/**
 * The R6DECK brand mark: Roman in the cream disc, the ring (in [accent]) with its gap and white dot
 * at the top right, and the R6 badge at the bottom.
 */
@Composable
fun R6Mark(modifier: Modifier = Modifier, accent: Color = Palette.Accent) {
    val measurer = rememberTextMeasurer()
    val disc = ImageBitmap.imageResource(R.drawable.r6_disc)
    Canvas(modifier) {
        // Ring radius so the whole mark (ring + badge) fits the box
        val R = size.minDimension / 2f / 1.07f
        val c = Offset(center.x, center.y - .02f * R)
        drawArc(
            accent, M_GAP_FROM, M_GAP_TO - M_GAP_FROM, false,
            topLeft = Offset(c.x - R, c.y - R), size = Size(2 * R, 2 * R), style = Stroke(M_STROKE * R, cap = StrokeCap.Round),
        )
        val dr = M_DISC * R
        clipPath(Path().apply { addOval(Rect(c, dr)) }) {
            drawImage(disc, dstOffset = IntOffset((c.x - dr).toInt(), (c.y - dr).toInt()), dstSize = IntSize((2 * dr).toInt(), (2 * dr).toInt()), filterQuality = FilterQuality.High)
        }
        val a = rad(M_DOT_AT)
        drawCircle(Color.White, radius = M_DOT * R, center = Offset(c.x + cos(a) * .98f * R, c.y + sin(a) * .98f * R))
        val label = measurer.measure(
            buildAnnotatedString { append("R"); withStyle(SpanStyle(color = accent)) { append("6") } },
            TextStyle(fontFamily = Jakarta, fontWeight = FontWeight.ExtraBold, fontStyle = FontStyle.Italic, color = Color.White, fontSize = (R * .34f / density / fontScale).sp),
        )
        badge(c, R, accent, label, 1f, 1f)
    }
}
