package com.retrohome.launcher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.ui.graphics.Color
import androidx.core.graphics.drawable.toBitmap

/**
 * The main colour of what's on screen, for the "Screen colour" stick lights: the selected game's
 * wide background art (else its cover, else an Android app's icon). A mostly red picture gives a
 * red light, a blue sky a blue one.
 *
 * How: the picture is shrunk to ~32 px; grey, very dark and washed-out pixels are ignored; the
 * rest are grouped by hue (12 groups) weighted by how colourful they are; the strongest group's
 * average colour wins, made fully bright so it looks good on an LED.
 */
object SceneColor {
    private val cache = LruCache<String, Int>(96)
    private const val NONE = 0

    /** Colour for a home item (game or Android app), or null for a picture without real colour. */
    fun of(ctx: Context, item: HomeItem?): Color? = when (item) {
        is HomeItem.GameItem -> ofGame(item.game) ?: systemColor(item.system)
        is HomeItem.AppItem -> {
            val file = item.art?.fanart ?: item.art?.cover
            (file?.let { fromFile(it) } ?: fromAppIcon(ctx, item.app.pkg))?.let { Color(it) }
        }
        else -> null
    }

    /** Colour for a game's artwork (background art first, then the cover). */
    fun ofGame(game: Game): Color? =
        (game.fanart?.let { fromFile(it) } ?: game.cover?.let { fromFile(it) })?.let { Color(it) }

    private fun fromFile(path: String): Int? {
        cache.get(path)?.let { return it.takeIf { c -> c != NONE } }
        val c = runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, bounds)
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= 48 && bounds.outHeight / (sample * 2) >= 48) sample *= 2
            val bmp = BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return@runCatching null
            dominant(bmp).also { bmp.recycle() }
        }.getOrNull()
        cache.put(path, c ?: NONE)
        return c
    }

    private fun fromAppIcon(ctx: Context, pkg: String): Int? {
        val key = "icon:$pkg"
        cache.get(key)?.let { return it.takeIf { c -> c != NONE } }
        val c = runCatching { dominant(ctx.packageManager.getApplicationIcon(pkg).toBitmap(48, 48)) }.getOrNull()
        cache.put(key, c ?: NONE)
        return c
    }

    private fun dominant(src: Bitmap): Int? {
        val w = 32
        val h = (32f * src.height / src.width.coerceAtLeast(1)).toInt().coerceIn(8, 64)
        val bmp = Bitmap.createScaledBitmap(src, w, h, true)
        val px = IntArray(w * h)
        bmp.getPixels(px, 0, w, 0, 0, w, h)
        if (bmp !== src) bmp.recycle()

        val weight = FloatArray(12)
        val rs = FloatArray(12); val gs = FloatArray(12); val bs = FloatArray(12)
        val hsv = FloatArray(3)
        var colourful = 0
        for (p in px) {
            if ((p ushr 24) < 128) continue // transparent (icons)
            android.graphics.Color.colorToHSV(p, hsv)
            val s = hsv[1]; val v = hsv[2]
            if (s < 0.22f || v < 0.2f) continue // grey, white, black: not a colour
            colourful++
            val k = s * s * v // the more colourful, the more it counts
            val bucket = ((hsv[0] / 30f).toInt()).coerceIn(0, 11)
            weight[bucket] += k
            rs[bucket] += ((p shr 16) and 0xFF) * k
            gs[bucket] += ((p shr 8) and 0xFF) * k
            bs[bucket] += (p and 0xFF) * k
        }
        // Hardly any colour in the picture (black & white art): let the caller fall back
        if (colourful < px.size * 0.04f) return null
        val best = weight.indices.maxByOrNull { weight[it] } ?: return null
        if (weight[best] <= 0f) return null
        val avg = android.graphics.Color.rgb(
            (rs[best] / weight[best]).toInt().coerceIn(0, 255),
            (gs[best] / weight[best]).toInt().coerceIn(0, 255),
            (bs[best] / weight[best]).toInt().coerceIn(0, 255),
        )
        // Vivid and full brightness: an LED shows a dim, greyish colour as almost white or off
        android.graphics.Color.colorToHSV(avg, hsv)
        hsv[1] = (hsv[1] * 1.35f).coerceIn(0.75f, 1f)
        hsv[2] = 1f
        return android.graphics.Color.HSVToColor(hsv)
    }
}
