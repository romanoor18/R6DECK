@file:OptIn(ExperimentalTextApi::class, ExperimentalFoundationApi::class)

package com.retrohome.launcher

import android.content.Context
import android.util.LruCache
import android.view.KeyEvent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import androidx.lifecycle.repeatOnLifecycle
import java.io.File

/**
 * Call first thing inside a Dialog: a dialog is its own window, and without this Android shows
 * the navigation bar again while it's open (the launcher itself is full screen).
 */
@Composable
fun FullScreenDialogWindow() {
    val view = androidx.compose.ui.platform.LocalView.current
    LaunchedEffect(view) {
        val w = (view.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window ?: return@LaunchedEffect
        androidx.core.view.WindowCompat.getInsetsController(w, w.decorView).apply {
            hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }
}

// ---------- Warna ----------
object Palette {
    val Bg = Color(0xFF08090D)
    val Glass = Color(0xA6141720)
    val GlassStrong = Color(0xE6181B24)
    val Border = Color(0x1FFFFFFF)
    val Text = Color(0xFFF7F8FA)
    val TextDim = Color(0xB3DADDE5)
    val TextFaint = Color(0x73DADDE5)
    /** Accent colours follow the Retroid performance mode (animated in MainActivity). */
    var Accent by mutableStateOf(Color(0xFFFF4D6D))
    var Violet by mutableStateOf(Color(0xFF7C4DFF))
    val Gold = Color(0xFFFFC857)
    val Sale = Color(0xFFFF7A1A)
    val Green = Color(0xFF2BD47D)
}

val PillShape = RoundedCornerShape(50)
val CardShape = RoundedCornerShape(16.dp)
val SmallShape = RoundedCornerShape(10.dp)

// ---------- Font: Plus Jakarta Sans (variable) ----------
private fun jakarta(w: Int) = Font(
    R.font.plus_jakarta_sans,
    weight = FontWeight(w),
    variationSettings = FontVariation.Settings(FontVariation.weight(w)),
)

val Jakarta = FontFamily(jakarta(400), jakarta(500), jakarta(600), jakarta(700), jakarta(800))

fun appTypography(): Typography {
    val b = Typography()
    // Line height follows the font size (the M3 defaults would give an 8 sp label a 24 sp line → clipped cards)
    fun TextStyle.j(tracking: Float = 0f) = copy(
        fontFamily = Jakarta,
        letterSpacing = tracking.sp,
        lineHeight = androidx.compose.ui.unit.TextUnit.Unspecified,
    )
    return Typography(
        displayLarge = b.displayLarge.j(-1f), displayMedium = b.displayMedium.j(-0.8f), displaySmall = b.displaySmall.j(-0.5f),
        headlineLarge = b.headlineLarge.j(-0.5f), headlineMedium = b.headlineMedium.j(-0.3f), headlineSmall = b.headlineSmall.j(-0.2f),
        titleLarge = b.titleLarge.j(-0.2f), titleMedium = b.titleMedium.j(), titleSmall = b.titleSmall.j(),
        bodyLarge = b.bodyLarge.j(), bodyMedium = b.bodyMedium.j(), bodySmall = b.bodySmall.j(),
        labelLarge = b.labelLarge.j(0.2f), labelMedium = b.labelMedium.j(0.2f), labelSmall = b.labelSmall.j(0.3f),
    )
}

// ---------- Gerak ----------
object Motion {
    const val FAST = 180
    const val MEDIUM = 340
    const val SLOW = 620

    /**
     * Selection highlight (triangle, colour, grow): the new one eases in, the old one lets go
     * almost at once, so moving fast never leaves two highlighted tiles / two triangles.
     */
    fun select(on: Boolean): androidx.compose.animation.core.AnimationSpec<Float> =
        if (on) androidx.compose.animation.core.spring(dampingRatio = 0.7f, stiffness = 420f)
        else androidx.compose.animation.core.tween(90)
    /** Kurva "emphasized" ala Material 3: cepat di awal, mendarat lembut. */
    val easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)
    val exit = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)
}

/**
 * Scrolling content softly fades out at the top & bottom edges instead of looking cut off.
 */
fun Modifier.fadeEdges(top: Float = 0.04f, bottom: Float = 0.12f): Modifier = this
    .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        drawRect(
            Brush.verticalGradient(
                0f to Color.Transparent, top to Color.Black, (1f - bottom) to Color.Black, 1f to Color.Transparent,
            ),
            blendMode = androidx.compose.ui.graphics.BlendMode.DstIn,
        )
    }

/** Same idea sideways: a row's left & right edges fade out softly. */
fun Modifier.fadeEdgesHorizontal(edge: Float = 0.1f): Modifier = this
    .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        drawRect(
            Brush.horizontalGradient(
                0f to Color.Transparent, edge to Color.Black, (1f - edge) to Color.Black, 1f to Color.Transparent,
            ),
            blendMode = androidx.compose.ui.graphics.BlendMode.DstIn,
        )
    }

/**
 * The one transition used for all changing text: a soft cross-fade, no sliding.
 * No clipping while the size changes, so a longer / taller text is never cut off mid-transition.
 */
fun textFade(): androidx.compose.animation.ContentTransform =
    androidx.compose.animation.ContentTransform(
        targetContentEnter = androidx.compose.animation.fadeIn(tween(Motion.MEDIUM, delayMillis = 70, easing = Motion.easing)),
        initialContentExit = androidx.compose.animation.fadeOut(tween(Motion.FAST, easing = Motion.easing)),
        sizeTransform = androidx.compose.animation.SizeTransform(clip = false),
    )

fun Modifier.glass(shape: Shape = CardShape, strong: Boolean = false): Modifier =
    this.background(if (strong) Palette.GlassStrong else Palette.Glass, shape).border(1.dp, Palette.Border, shape)

/**
 * Semua elemen yang bisa dipilih memakai ini:
 * - fokus D-pad: membesar dengan pegas + glow + garis putih
 * - ditekan: mengecil sedikit lalu memantul
 * - tombol A = klik, tombol X = aksi kedua (kalau ada)
 */
fun Modifier.tvClickable(
    shape: Shape = CardShape,
    focusScale: Float = 1.05f,
    glow: Color = Color.White,
    lift: Dp = 0.dp,
    onFocus: () -> Unit = {},
    onSecondary: (() -> Unit)? = null,
    onClick: () -> Unit,
): Modifier = composed {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    var focused by remember { mutableStateOf(false) }
    // These are only read inside graphicsLayer / draw lambdas → animating them never recomposes,
    // only redraws: the key to staying smooth while scrolling fast with the D-pad.
    val scale = animateFloatAsState(
        when { pressed -> 0.95f; focused -> focusScale; else -> 1f },
        spring(dampingRatio = 0.55f, stiffness = 420f), label = "scale",
    )
    val g = animateFloatAsState(if (focused) 1f else 0f, tween(Motion.MEDIUM, easing = Motion.easing), label = "glow")
    this
        .graphicsLayer {
            scaleX = scale.value; scaleY = scale.value
            translationY = -lift.toPx() * g.value
            // No glow shadow: on this dark UI it rendered as a blurry grey box / bar behind
            // wide items (menu rows, app tiles). The outline + scale show the selection cleanly.
        }
        .drawWithContent {
            drawContent()
            val gv = g.value
            if (gv > 0.01f) {
                drawOutline(
                    shape.createOutline(size, layoutDirection, this),
                    Color.White.copy(alpha = 0.95f * gv),
                    style = Stroke(2.dp.toPx()),
                )
            }
        }
        .onFocusChanged {
            if (it.isFocused && !focused) Sfx.onFocusMoved()
            focused = it.isFocused
            if (it.isFocused) onFocus()
        }
        .onPreviewKeyEvent {
            if (it.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            when (it.nativeKeyEvent.keyCode) {
                KeyEvent.KEYCODE_BUTTON_A -> { onClick(); true }
                KeyEvent.KEYCODE_BUTTON_X -> if (onSecondary != null) { onSecondary(); true } else false
                else -> false
            }
        }
        .clip(shape)
        .combinedClickable(
            interactionSource = interaction,
            indication = ripple(color = Color.White),
            onLongClick = onSecondary,
            onClick = onClick,
        )
}

/**
 * Scrolling lists & grids keep the selected item clear of their faded top & bottom edges (15 %),
 * so the selection — and its marker — is always fully visible.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
val KeepClearOfEdges = object : androidx.compose.foundation.gestures.BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        val margin = containerSize * 0.15f
        val bottom = offset + size
        return when {
            size > containerSize - margin * 2 -> offset - margin // taller than the clear area: show its top
            offset < margin -> offset - margin
            bottom > containerSize - margin -> bottom - (containerSize - margin)
            else -> 0f
        }
    }
}

/**
 * PS5-style selection marker: a small rounded triangle in the performance-mode colour.
 * [amount] (0..1) is read while drawing only, so animating it never recomposes anything.
 */
@Composable
fun SelectTriangle(amount: () -> Float, modifier: Modifier = Modifier, width: Dp = 15.dp, height: Dp = 9.dp) {
    androidx.compose.foundation.Canvas(
        modifier
            .size(width, height)
            .graphicsLayer {
                val v = amount()
                alpha = v.coerceIn(0f, 1f)
                translationY = (1f - v.coerceIn(0f, 1f)) * 3.dp.toPx()
            }
    ) {
        val r = 2.dp.toPx()
        val p = androidx.compose.ui.graphics.Path().apply {
            moveTo(size.width / 2f, r)
            lineTo(size.width - r, size.height - r)
            lineTo(r, size.height - r)
            close()
        }
        // Fill + a round-joined stroke of the same colour = soft, rounded corners
        drawPath(p, Palette.Accent)
        drawPath(p, Palette.Accent, style = Stroke(width = r * 2f, join = androidx.compose.ui.graphics.StrokeJoin.Round))
    }
}

/**
 * Focusable and clickable (A / tap / long-press) with no visuals of its own: no border, no glow,
 * no ripple box. The caller draws the selection (e.g. a [SelectTriangle]).
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
fun Modifier.quietClickable(
    onFocusChange: (Boolean) -> Unit,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
): Modifier = composed {
    var focused by remember { mutableStateOf(false) }
    this
        .onFocusChanged {
            if (it.isFocused && !focused) Sfx.onFocusMoved()
            if (it.isFocused != focused) {
                focused = it.isFocused
                onFocusChange(it.isFocused)
            }
        }
        .onPreviewKeyEvent {
            if (it.type == KeyEventType.KeyDown && it.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_BUTTON_A) { onClick(); true } else false
        }
        .combinedClickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null,
            onLongClick = onLongClick,
            onClick = onClick,
        )
}

/**
 * Animasi masuk bertahap (stagger): elemen muncul dengan fade + geser + sedikit membesar.
 * [key] berubah → animasi diputar ulang (misal saat ganti filter).
 */
fun Modifier.enterAnim(
    index: Int,
    key: Any? = Unit,
    play: Boolean = true,
    dx: Dp = 0.dp,
    dy: Dp = 18.dp,
    step: Long = 45,
    /** Show at once, no entrance (an item scrolling into view after its list has appeared). */
    skip: Boolean = false,
): Modifier = composed {
    val a = remember(key) { Animatable(if (skip) 1f else 0f) }
    LaunchedEffect(key, play) {
        if (!play) return@LaunchedEffect
        delay((index.coerceAtMost(8) * step))
        a.animateTo(1f, spring(dampingRatio = 0.82f, stiffness = 260f))
    }
    graphicsLayer {
        val v = a.value
        alpha = v.coerceIn(0f, 1f)
        translationX = (1f - v) * dx.toPx()
        translationY = (1f - v) * dy.toPx()
        val s = 0.94f + 0.06f * v
        scaleX = s; scaleY = s
    }
}

/**
 * For lazy lists and grids: true once the list's first appearance (its one-by-one entrance) is
 * over. Pass it as `skip` to [enterAnim], so items that scroll into view later are there straight
 * away instead of fading in late (which left empty gaps while scrolling fast).
 */
@Composable
fun rememberEntranceOver(key: Any?, play: Boolean = true, afterMs: Long = 500): Boolean {
    var over by remember(key) { mutableStateOf(false) }
    LaunchedEffect(key, play) {
        if (!play) return@LaunchedEffect
        delay(afterMs)
        over = true
    }
    return over
}

fun systemColor(sys: SystemConfig?): Color =
    Color(SystemPresets.byKey(sys?.presetKey ?: "custom").color)

fun shortName(sys: SystemConfig?): String = SystemPresets.byKey(sys?.presetKey ?: "custom").short

// ---------- Gambar ----------

/** Cover game, atau kotak warna sistem + huruf depan kalau belum ada cover. */
@Composable
fun GameArt(game: Game, sys: SystemConfig?, modifier: Modifier = Modifier, letterSize: Int = 28) {
    Box(
        modifier.background(
            Brush.linearGradient(listOf(systemColor(sys), systemColor(sys).copy(alpha = 0.5f), Color.Black))
        ),
        contentAlignment = Alignment.Center,
    ) {
        if (game.cover != null) {
            AsyncImage(
                model = File(game.cover),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Text(
                game.title.take(1).uppercase(),
                color = Color.White.copy(alpha = 0.92f),
                fontSize = letterSize.sp,
                fontWeight = FontWeight.ExtraBold,
            )
        }
    }
}

/** App icons, capped at ~6 MB (measured in bytes, not entries). Cleared when the launcher is hidden. */
private val iconCache = object : LruCache<String, ImageBitmap>(6 * 1024 * 1024) {
    override fun sizeOf(key: String, value: ImageBitmap): Int = value.width * value.height * 4
}

fun clearIconCache() = iconCache.evictAll()

/**
 * Like produceState, but the polling loop only runs while the launcher is on screen
 * (it pauses completely while you are in a game or another app).
 */
@Composable
fun <T> pollWhileVisible(initial: T, key: Any? = Unit, intervalMs: Long, read: suspend () -> T): androidx.compose.runtime.State<T> {
    val owner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    return produceState(initial, key, owner) {
        owner.lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
            while (true) {
                value = read()
                delay(intervalMs)
            }
        }
    }
}

/** Ikon aplikasi, dimuat di background thread dan disimpan di cache. */
@Composable
fun rememberAppIcon(pkg: String, sizePx: Int = 160): ImageBitmap? {
    val ctx = LocalContext.current
    val key = "$pkg@$sizePx" // one cache entry per size, so a tiny copy never ends up as a big icon
    val state = produceState(iconCache.get(key), key) {
        if (value == null) value = withContext(Dispatchers.IO) { loadIcon(ctx, pkg, sizePx, key) }
    }
    return state.value
}

private fun loadIcon(ctx: Context, pkg: String, sizePx: Int, key: String): ImageBitmap? = runCatching {
    ctx.packageManager.getApplicationIcon(pkg).toBitmap(sizePx, sizePx).asImageBitmap()
        .also { iconCache.put(key, it) }
}.getOrNull()

fun formatSize(bytes: Long): String = when {
    bytes <= 0 -> ""
    bytes >= 1L shl 30 -> "%.1f GB".format(bytes / (1L shl 30).toDouble())
    bytes >= 1L shl 20 -> "%.0f MB".format(bytes / (1L shl 20).toDouble())
    else -> "%.0f KB".format(bytes / 1024.0)
}

fun timeAgo(ts: Long, now: Long = System.currentTimeMillis()): String {
    if (ts <= 0) return ""
    val m = (now - ts) / 60_000
    return when {
        m < 1 -> "just now"
        m < 60 -> "${m}m ago"
        m < 60 * 24 -> "${m / 60}h ago"
        else -> "${m / (60 * 24)}d ago"
    }
}
