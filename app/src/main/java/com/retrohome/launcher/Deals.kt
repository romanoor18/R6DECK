package com.retrohome.launcher

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.text.Html
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** A game currently on sale on Google Play. */
data class Deal(
    val title: String,
    val image: String?,
    val oldPrice: String?,
    val newPrice: String?,
    val discount: String?,
    val category: String?,
    val pageUrl: String,
) {
    val isFree: Boolean get() = newPrice?.filter { it.isDigit() }?.trimStart('0')?.isEmpty() == true
    val badge: String get() = if (isFree) "FREE" else discount ?: "SALE"
}

/**
 * Fetches discounted games from playstoresales.com/game-sales (Google has no public API for this).
 * Cached, and refreshed at most every 3 hours.
 */
class DealStore(context: Context) {
    private val file = File(context.filesDir, "deals.json")

    fun cached(): List<Deal> = runCatching {
        val o = JSONObject(file.readText())
        val arr = o.getJSONArray("deals")
        (0 until arr.length()).map { arr.getJSONObject(it).toDeal() }
    }.getOrDefault(emptyList())

    private fun cacheAge(): Long = runCatching {
        System.currentTimeMillis() - JSONObject(file.readText()).getLong("at")
    }.getOrDefault(Long.MAX_VALUE)

    suspend fun refresh(force: Boolean = false): List<Deal> = withContext(Dispatchers.IO) {
        if (!force && cacheAge() < 3 * 60 * 60 * 1000L) return@withContext cached()
        val html = httpGet(LIST_URL) ?: return@withContext cached()
        val deals = parse(html)
        if (deals.isNotEmpty()) {
            val arr = JSONArray()
            deals.forEach { arr.put(it.toJson()) }
            file.writeText(JSONObject().put("at", System.currentTimeMillis()).put("deals", arr).toString())
        }
        deals.ifEmpty { cached() }
    }

    companion object {
        private const val LIST_URL = "https://playstoresales.com/game-sales/"
        private val CARD = Regex(
            "<a href=\"(https://playstoresales\\.com/app/[^\"]+)\"[^>]*class=\"mwsg-card[^\"]*\"[^>]*>(.*?)</a>",
            RegexOption.DOT_MATCHES_ALL,
        )
        private val IMG = Regex("src=\"([^\"]+)\"")
        private val TITLE = Regex("mwsg-card-title\">\\s*(.*?)\\s*</h3>", RegexOption.DOT_MATCHES_ALL)
        private val CATEGORY = Regex("mwsg-card-category\">([^<]*)<")
        private val OLD = Regex("Original price was:\\s*(.*?)\\.\\s*</span>")
        private val NEW = Regex("Current price is:\\s*(.*?)\\.\\s*</span>")
        private val DISCOUNT = Regex("mwsg-discount-badge\">([^<]*)<")
        private val PLAY_ID = Regex("play\\.google\\.com/store/apps/details\\?id=([A-Za-z0-9._]+)")

        fun parse(html: String): List<Deal> = CARD.findAll(html).mapNotNull { m ->
            val body = m.groupValues[2]
            val title = TITLE.find(body)?.groupValues?.get(1)?.let(::unescape) ?: return@mapNotNull null
            val old = OLD.find(body)?.groupValues?.get(1)?.let(::unescape)
            val new = NEW.find(body)?.groupValues?.get(1)?.let(::unescape)
            val disc = DISCOUNT.find(body)?.groupValues?.get(1)?.trim()
            if (old == null && disc == null) return@mapNotNull null
            Deal(
                title = title,
                image = IMG.find(body)?.groupValues?.get(1),
                oldPrice = old, newPrice = new, discount = disc,
                category = CATEGORY.find(body)?.groupValues?.get(1)?.let(::unescape),
                pageUrl = m.groupValues[1],
            )
        }.distinctBy { it.pageUrl }.toList()

        private fun unescape(s: String) =
            Html.fromHtml(s, Html.FROM_HTML_MODE_LEGACY).toString().trim()

        private fun httpGet(url: String): String? = runCatching {
            val c = URL(url).openConnection() as HttpURLConnection
            try {
                c.connectTimeout = 10_000
                c.readTimeout = 20_000
                c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 13) RetroHome/1.0")
                if (c.responseCode !in 200..299) null else c.inputStream.bufferedReader().use { it.readText() }
            } finally {
                c.disconnect()
            }
        }.getOrNull()

        /** Find the Play Store app id on the deal's detail page. */
        suspend fun resolvePlayId(deal: Deal): String? = withContext(Dispatchers.IO) {
            httpGet(deal.pageUrl)?.let { PLAY_ID.find(it)?.groupValues?.get(1) }
        }

        fun openPlayStore(ctx: Context, deal: Deal, playId: String?) {
            val q = URLEncoder.encode(deal.title, "UTF-8")
            val uris = if (playId != null) listOf(
                "market://details?id=$playId",
                "https://play.google.com/store/apps/details?id=$playId",
            ) else listOf(
                "market://search?q=$q&c=apps",
                "https://play.google.com/store/search?q=$q&c=apps",
            )
            for (u in uris) {
                try {
                    ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    return
                } catch (_: ActivityNotFoundException) {
                }
            }
        }

        private fun Deal.toJson() = JSONObject()
            .put("title", title).put("image", image).put("old", oldPrice).put("new", newPrice)
            .put("disc", discount).put("cat", category).put("url", pageUrl)

        private fun JSONObject.str(k: String): String? = if (isNull(k)) null else optString(k).ifEmpty { null }

        private fun JSONObject.toDeal() = Deal(
            title = getString("title"), image = str("image"), oldPrice = str("old"), newPrice = str("new"),
            discount = str("disc"), category = str("cat"), pageUrl = getString("url"),
        )
    }
}
