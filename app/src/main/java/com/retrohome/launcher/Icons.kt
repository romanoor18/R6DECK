package com.retrohome.launcher

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.sin

/** Ikon garis membulat yang digambar sendiri: tajam di semua ukuran & seragam gayanya. */
enum class Ic { Home, Gamepad, Library, Apps, Clean, Store, Bolt, Settings, Sync, Star, StarFilled, Play, ChevronDown, ChevronRight, Back, Tag, Image, Close, Check, Android, Search, Plus, Power, Restart, Light, Moon, Camera, Download, Music }

@Composable
fun AppIcon(ic: Ic, modifier: Modifier = Modifier, tint: Color = Palette.Text, size: Dp = 20.dp, weight: Float = 1.8f) {
    Canvas(modifier.size(size)) {
        val u = this.size.minDimension / 24f
        val stroke = Stroke(width = weight * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
        fun p(x: Float, y: Float) = Offset(x * u, y * u)
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) =
            drawLine(tint, p(x1, y1), p(x2, y2), strokeWidth = weight * u, cap = StrokeCap.Round)
        fun poly(vararg pts: Float, close: Boolean = false, fill: Boolean = false, round: Float = 0f) {
            val path = Path().apply {
                moveTo(pts[0] * u, pts[1] * u)
                var i = 2
                while (i < pts.size) { lineTo(pts[i] * u, pts[i + 1] * u); i += 2 }
                if (close) close()
            }
            if (fill) {
                drawPath(path, tint, style = Fill)
                drawPath(path, tint, style = Stroke(width = round * u, join = StrokeJoin.Round))
            } else drawPath(
                path, tint,
                style = if (round > 0) Stroke(weight * u, cap = StrokeCap.Round, join = StrokeJoin.Round, pathEffect = PathEffect.cornerPathEffect(round * u)) else stroke,
            )
        }
        fun rrect(x: Float, y: Float, w: Float, h: Float, r: Float, fill: Boolean = false) =
            drawRoundRect(tint, p(x, y), Size(w * u, h * u), CornerRadius(r * u), style = if (fill) Fill else stroke)

        when (ic) {
            Ic.Home -> {
                poly(3.5f, 11f, 12f, 4f, 20.5f, 11f, close = false)
                poly(5.5f, 9.5f, 5.5f, 20f, 18.5f, 20f, 18.5f, 9.5f, round = 2f)
                rrect(10f, 14f, 4f, 6f, 1.2f)
            }
            Ic.Gamepad -> {
                // Badan kontroler dengan pegangan
                poly(
                    7f, 6.5f, 17f, 6.5f, 20f, 8.5f, 21.5f, 15.5f, 19.5f, 18.5f, 16.5f, 17.5f,
                    15f, 15f, 9f, 15f, 7.5f, 17.5f, 4.5f, 18.5f, 2.5f, 15.5f, 4f, 8.5f,
                    close = true, round = 3f,
                )
                line(7.5f, 9.5f, 7.5f, 12.5f); line(6f, 11f, 9f, 11f)
                drawCircle(tint, 1.15f * u, p(15.5f, 9.8f)); drawCircle(tint, 1.15f * u, p(17.6f, 12f))
            }
            Ic.Clean -> {
                // Sparkles: one big 4-point star + one small
                fun sparkle(cx: Float, cy: Float, r: Float) {
                    val k = r * 0.18f
                    val path = Path().apply {
                        moveTo(cx * u, (cy - r) * u)
                        quadraticTo((cx + k) * u, (cy - k) * u, (cx + r) * u, cy * u)
                        quadraticTo((cx + k) * u, (cy + k) * u, cx * u, (cy + r) * u)
                        quadraticTo((cx - k) * u, (cy + k) * u, (cx - r) * u, cy * u)
                        quadraticTo((cx - k) * u, (cy - k) * u, cx * u, (cy - r) * u)
                        close()
                    }
                    drawPath(path, tint, style = Fill)
                }
                sparkle(10.5f, 13.5f, 8f)
                sparkle(18.5f, 5.5f, 3.2f)
            }
            Ic.Bolt -> poly(13.5f, 2.5f, 4.5f, 13.5f, 11f, 13.5f, 10f, 21.5f, 19.5f, 10f, 13f, 10f, close = true, fill = true, round = 1.6f)
            Ic.Store -> {
                // Shopping bag with a play triangle (Play Store)
                rrect(4f, 8f, 16f, 12.5f, 2.6f)
                poly(9f, 8f, 9f, 6.5f, 15f, 6.5f, 15f, 8f, round = 3f)
                poly(10.6f, 11.2f, 15.2f, 14.25f, 10.6f, 17.3f, close = true, fill = true, round = 1.4f)
            }
            Ic.Library -> {
                rrect(3.5f, 3.5f, 7f, 7f, 2f); rrect(13.5f, 3.5f, 7f, 7f, 2f)
                rrect(3.5f, 13.5f, 7f, 7f, 2f); rrect(13.5f, 13.5f, 7f, 7f, 2f, fill = true)
            }
            Ic.Apps -> listOf(6f, 12f, 18f).forEach { x ->
                listOf(6f, 12f, 18f).forEach { y -> drawCircle(tint, 1.7f * u, p(x, y)) }
            }
            Ic.Settings -> {
                line(4f, 7.5f, 12f, 7.5f); line(18f, 7.5f, 20f, 7.5f)
                drawCircle(tint, 2.6f * u, p(15f, 7.5f), style = stroke)
                line(4f, 16.5f, 6f, 16.5f); line(12f, 16.5f, 20f, 16.5f)
                drawCircle(tint, 2.6f * u, p(9f, 16.5f), style = stroke)
            }
            Ic.Sync -> arrowArc(this, u, tint, weight)
            Ic.Star, Ic.StarFilled -> {
                val pts = FloatArray(20)
                for (i in 0 until 10) {
                    val r = if (i % 2 == 0) 9.2f else 4f
                    val a = Math.toRadians((-90 + i * 36).toDouble())
                    pts[i * 2] = 12f + r * cos(a).toFloat()
                    pts[i * 2 + 1] = 12.6f + r * sin(a).toFloat()
                }
                if (ic == Ic.StarFilled) poly(*pts, close = true, fill = true, round = 1.6f)
                else poly(*pts, close = true, round = 1.2f)
            }
            Ic.Play -> poly(8f, 5.5f, 19f, 12f, 8f, 18.5f, close = true, fill = true, round = 2.4f)
            Ic.ChevronDown -> poly(6f, 9.5f, 12f, 15.5f, 18f, 9.5f)
            Ic.ChevronRight -> poly(9.5f, 6f, 15.5f, 12f, 9.5f, 18f)
            Ic.Back -> { poly(10f, 6f, 4f, 12f, 10f, 18f); line(4.5f, 12f, 20f, 12f) }
            Ic.Tag -> {
                poly(12.5f, 3.5f, 20.5f, 3.5f, 20.5f, 11.5f, 11.5f, 20.5f, 3.5f, 12.5f, close = true, round = 2f)
                drawCircle(tint, 1.6f * u, p(16.2f, 7.8f))
            }
            Ic.Image -> {
                rrect(3.5f, 4.5f, 17f, 15f, 3f)
                drawCircle(tint, 1.8f * u, p(9f, 9.5f))
                poly(4f, 17f, 9.5f, 12.5f, 13f, 15.5f, 15.5f, 13f, 20f, 17f)
            }
            Ic.Close -> { line(6f, 6f, 18f, 18f); line(18f, 6f, 6f, 18f) }
            Ic.Check -> poly(5f, 12.5f, 10f, 17.5f, 19f, 7f)
            Ic.Plus -> { line(12f, 5f, 12f, 19f); line(5f, 12f, 19f, 12f) }
            Ic.Power -> {
                // Ring open at the top + the stroke through the gap
                drawArc(tint, 300f, 300f, false, p(4.5f, 5f), Size(15f * u, 15f * u), style = stroke)
                line(12f, 2.8f, 12f, 11f)
            }
            Ic.Restart -> {
                // Circular arrow
                drawArc(tint, 330f, 290f, false, p(4.5f, 4.5f), Size(15f * u, 15f * u), style = stroke)
                poly(15.5f, 3.2f, 19.6f, 5.6f, 16.2f, 8.6f, round = 1f)
            }
            Ic.Moon -> {
                // Crescent: a disc with a second disc cut out of its upper right
                val disc = Path().apply { addOval(androidx.compose.ui.geometry.Rect(p(3.5f, 3.5f), Size(17f * u, 17f * u))) }
                val bite = Path().apply { addOval(androidx.compose.ui.geometry.Rect(p(9f, 0.5f), Size(15f * u, 15f * u))) }
                drawPath(Path.combine(androidx.compose.ui.graphics.PathOperation.Difference, disc, bite), tint, style = Fill)
            }
            Ic.Light -> {
                // Thumbstick seen from above with its light ring glowing around it
                drawCircle(tint, 4.2f * u, p(12f, 12f), style = stroke)
                drawCircle(tint, 1.6f * u, p(12f, 12f))
                for (k in 0 until 8) {
                    val a = Math.toRadians(k * 45.0)
                    val c = kotlin.math.cos(a).toFloat(); val s = kotlin.math.sin(a).toFloat()
                    line(12f + c * 7.2f, 12f + s * 7.2f, 12f + c * 9.6f, 12f + s * 9.6f)
                }
            }
            Ic.Search -> { drawCircle(tint, 6.5f * u, p(10.5f, 10.5f), style = stroke); line(15.5f, 15.5f, 20f, 20f) }
            Ic.Camera -> {
                // Rounded square camera with a lens and a flash dot
                rrect(3.5f, 3.5f, 17f, 17f, 5f)
                drawCircle(tint, 4f * u, p(12f, 12f), style = stroke)
                drawCircle(tint, 1.1f * u, p(16.9f, 7.1f))
            }
            Ic.Download -> {
                // Arrow down into a tray
                line(12f, 4f, 12f, 15f)
                poly(7.5f, 10.5f, 12f, 15f, 16.5f, 10.5f)
                poly(4.5f, 15.5f, 4.5f, 19.5f, 19.5f, 19.5f, 19.5f, 15.5f, round = 1.5f)
            }
            Ic.Music -> {
                // Two beamed notes
                poly(9f, 17f, 9f, 5.5f, 19f, 3.5f, 19f, 15f)
                line(9f, 9f, 19f, 7f)
                drawCircle(tint, 2.6f * u, p(6.6f, 17.2f))
                drawCircle(tint, 2.6f * u, p(16.6f, 15.2f))
            }
            Ic.Android -> {
                // Kepala robot sederhana
                drawArc(tint, 180f, 180f, true, p(4f, 7f), Size(16f * u, 14f * u), style = Fill)
                drawCircle(Palette.Bg, 1.1f * u, p(9f, 11f)); drawCircle(Palette.Bg, 1.1f * u, p(15f, 11f))
                line(7.5f, 6.5f, 6f, 4f); line(16.5f, 6.5f, 18f, 4f)
                rrect(4f, 15f, 16f, 5f, 2f, fill = true)
            }
        }
    }
}

/**
 * Sync: two arcs chasing each other round a circle, each ending in a solid arrowhead (the usual
 * sync symbol). Point-symmetric, so it sits optically centred and also reads well when spinning.
 */
private fun arrowArc(d: DrawScope, u: Float, tint: Color, weight: Float) = with(d) {
    val stroke = Stroke(width = weight * u, cap = StrokeCap.Round)
    val r = 7.2f
    val c = Offset(12f * u, 12f * u)
    // Each arc runs clockwise and stops just short of its arrowhead
    for (start in listOf(200f, 20f)) {
        val sweep = 118f
        drawArc(tint, start, sweep, false, Offset((12f - r) * u, (12f - r) * u), Size(2 * r * u, 2 * r * u), style = stroke)
        val t = Math.toRadians((start + sweep + 6f).toDouble())
        val rad = Offset(cos(t).toFloat(), sin(t).toFloat())          // outwards
        val tan = Offset(-sin(t).toFloat(), cos(t).toFloat())         // clockwise
        val at = c + Offset(rad.x * r * u, rad.y * r * u)
        val tip = at + Offset(tan.x * 3.2f * u, tan.y * 3.2f * u)
        val half = 3.1f * u
        val back = at - Offset(tan.x * 1.4f * u, tan.y * 1.4f * u)
        val head = Path().apply {
            moveTo(tip.x, tip.y)
            lineTo(back.x + rad.x * half, back.y + rad.y * half)
            lineTo(back.x - rad.x * half, back.y - rad.y * half)
            close()
        }
        drawPath(head, tint, style = Fill)
        drawPath(head, tint, style = Stroke(width = 1.1f * u, join = StrokeJoin.Round))
    }
}

/** Ikon baterai dengan isi sesuai level. */
@Composable
fun BatteryIcon(level: Float, charging: Boolean, modifier: Modifier = Modifier, tint: Color = Palette.Text) {
    Canvas(modifier.size(width = 24.dp, height = 14.dp)) {
        val w = size.width; val h = size.height
        val sw = 1.4.dp.toPx()
        drawRoundRect(tint.copy(alpha = 0.7f), Offset(sw / 2, sw / 2), Size(w - 4.dp.toPx(), h - sw), CornerRadius(3.dp.toPx()), style = Stroke(sw))
        drawRoundRect(tint.copy(alpha = 0.7f), Offset(w - 3.dp.toPx(), h * 0.32f), Size(2.dp.toPx(), h * 0.36f), CornerRadius(1.dp.toPx()))
        val inner = (w - 4.dp.toPx() - 4 * sw) * level.coerceIn(0f, 1f)
        val fillColor = when { charging -> Palette.Green; level < 0.2f -> Palette.Accent; else -> tint }
        drawRoundRect(fillColor, Offset(2 * sw, 2 * sw), Size(inner, h - 4 * sw), CornerRadius(1.5.dp.toPx()))
    }
}
