package com.retrohome.launcher

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Artwork from an app's own Google Play page, for apps SteamGridDB doesn't know (or only partly):
 * - its feature graphic (the 1024×500 banner of the listing) → the wide capsule
 * - its first landscape screenshot → the background (else the feature graphic)
 * Looked up by package name, so it's always the right app. Apps that aren't on Google Play
 * (sideloaded ports and the like) simply have none — for those, pick a picture yourself.
 */
object PlayArt {
    class Found(val wide: String?, val hero: String?)

    private val IMG = Regex("<img[^>]*>")
    private val SRC = Regex("\\ssrc=\"([^\"]+)\"")
    private val SIZE = Regex("=w(\\d+)-h(\\d+)")
    /** In the page data every image has its size; [500,1024] = height 500, width 1024 = a feature graphic. */
    private val FEATURE = Regex("\\[null,2,\\[500,1024\\],\\[null,null,\"(https://play-lh\\.googleusercontent\\.com/[A-Za-z0-9_-]+)\"")

    /** null = not on Google Play. Throws [SteamGridDb.NetworkError] when there's no connection. */
    fun lookup(pkg: String): Found? {
        val html = get("https://play.google.com/store/apps/details?id=" + URLEncoder.encode(pkg, "UTF-8") + "&hl=en")
            ?: return null
        // This app's screenshots (similar apps further down only show icons): base URL + landscape?
        val shots = IMG.findAll(html).map { it.value }
            .filter { it.contains("alt=\"Screenshot image\"") }
            .mapNotNull { tag ->
                val src = SRC.find(tag)?.groupValues?.get(1) ?: return@mapNotNull null
                val size = SIZE.find(tag)
                val landscape = size != null && size.groupValues[1].toInt() > size.groupValues[2].toInt()
                src.substringBefore('=') to landscape
            }
            .distinctBy { it.first }
            .toList()
        // The app's own banner sits right next to its screenshots in the page data; the banners of
        // "similar games" come much later — so only a banner close to the screenshots counts
        val at = shots.mapNotNull { (base, _) -> html.indexOf("[null,null,\"$base\"").takeIf { it >= 0 } }
        val feature = if (at.isEmpty()) null else FEATURE.findAll(html)
            .firstOrNull { it.range.first in (at.min() - 20_000)..(at.max() + 8_000) }
            ?.groupValues?.get(1)
        val shot = shots.firstOrNull { it.second }?.first
        if (feature == null && shot == null) return Found(null, null)
        return Found(
            wide = feature?.let { "$it=w1024" },
            hero = shot?.let { "$it=w1920" } ?: feature?.let { "$it=w1600" },
        )
    }

    private fun get(url: String): String? {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 10_000
            c.readTimeout = 20_000
            c.setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36")
            c.setRequestProperty("Accept-Language", "en")
            val code = try { c.responseCode } catch (e: IOException) { throw SteamGridDb.NetworkError(e) }
            return when (code) {
                in 200..299 -> try {
                    c.inputStream.bufferedReader().use { it.readText() }
                } catch (e: IOException) { throw SteamGridDb.NetworkError(e) }
                429, in 500..599 -> throw SteamGridDb.NetworkError()
                else -> null // 404: not on Google Play
            }
        } finally {
            c.disconnect()
        }
    }
}
