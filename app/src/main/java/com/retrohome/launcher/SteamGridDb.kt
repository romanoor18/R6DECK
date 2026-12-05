package com.retrohome.launcher

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest

/**
 * Small client for the SteamGridDB API (https://www.steamgriddb.com/api/v2).
 * - grids  = vertical cover / box art (600x900)
 * - heroes = wide background images
 * - logos  = transparent logos shown instead of the title
 */
class SteamGridDb(private val apiKey: String) {
    class AuthError : Exception("Invalid SteamGridDB API key")
    /** No internet / server busy: nothing was learned, so nothing may be marked as looked up. */
    class NetworkError(cause: Throwable? = null) : Exception("SteamGridDB not reachable", cause)

    private fun get(path: String): JSONObject? {
        val c = URL("$BASE/$path").openConnection() as HttpURLConnection
        try {
            c.setRequestProperty("Authorization", "Bearer $apiKey")
            c.setRequestProperty("User-Agent", "RetroHome/1.0")
            c.connectTimeout = 10_000
            c.readTimeout = 15_000
            val code = try { c.responseCode } catch (e: java.io.IOException) { throw NetworkError(e) }
            return when (code) {
                401, 403 -> throw AuthError()
                429, in 500..599 -> throw NetworkError()
                in 200..299 -> try {
                    JSONObject(c.inputStream.bufferedReader().use { it.readText() })
                } catch (e: java.io.IOException) { throw NetworkError(e) }
                else -> null
            }
        } finally {
            c.disconnect()
        }
    }

    private fun firstUrl(path: String): String? =
        get(path)?.optJSONArray("data")?.optJSONObject(0)?.optString("url")?.ifEmpty { null }

    fun searchGameId(term: String): Int? = searchGame(term)?.first

    /** First search hit: SteamGridDB game id and its name. */
    fun searchGame(term: String): Pair<Int, String>? = searchGames(term).firstOrNull()

    /** The first few search hits (id, name), best match first. */
    fun searchGames(term: String, max: Int = 8): List<Pair<Int, String>> {
        val q = URLEncoder.encode(term, "UTF-8").replace("+", "%20")
        val arr = get("search/autocomplete/$q")?.optJSONArray("data") ?: return emptyList()
        return (0 until minOf(arr.length(), max)).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val id = o.optInt("id").takeIf { it > 0 } ?: return@mapNotNull null
            id to o.optString("name")
        }
    }

    /** One picture on SteamGridDB (for the artwork editor): full image + small preview. */
    data class Asset(val id: Int, val url: String, val thumb: String, val width: Int, val height: Int, val author: String?)

    /**
     * Every picture of one kind for a game, page by page (best rated first), for the artwork
     * editor. Animated and NSFW pictures are left out. Throws [NetworkError] / [AuthError].
     */
    fun assets(slot: ArtSlot, gameId: Int, page: Int): List<Asset> {
        val filter = "types=static&nsfw=false&humor=any&page=$page"
        val path = when (slot) {
            ArtSlot.CAPSULE -> "grids/game/$gameId?dimensions=600x900,342x482,660x930&$filter"
            ArtSlot.WIDE -> "grids/game/$gameId?dimensions=920x430,460x215&$filter"
            ArtSlot.HERO -> "heroes/game/$gameId?$filter"
            ArtSlot.LOGO -> "logos/game/$gameId?$filter"
        }
        val arr = get(path)?.optJSONArray("data") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val url = o.optString("url").ifEmpty { return@mapNotNull null }
            Asset(
                id = o.optInt("id"), url = url, thumb = o.optString("thumb").ifEmpty { url },
                width = o.optInt("width"), height = o.optInt("height"),
                author = o.optJSONObject("author")?.optString("name")?.ifEmpty { null },
            )
        }
    }

    fun gridUrl(id: Int) = firstUrl("grids/game/$id?dimensions=600x900&types=static&nsfw=false&humor=false")
    /** Wide Steam capsule (the "recently played" shape). */
    fun wideUrl(id: Int) = firstUrl("grids/game/$id?dimensions=920x430,460x215&types=static&nsfw=false&humor=false")
    fun heroUrl(id: Int) = firstUrl("heroes/game/$id?types=static&nsfw=false&humor=false")
    fun logoUrl(id: Int) = firstUrl("logos/game/$id?types=static&nsfw=false&humor=false")

    /** Download an image and downscale it to save memory & storage. */
    fun download(url: String, dest: File, maxWidth: Int, png: Boolean): String? = runCatching {
        val c = URL(url).openConnection() as HttpURLConnection
        val bytes = try {
            c.connectTimeout = 10_000
            c.readTimeout = 30_000
            c.setRequestProperty("User-Agent", "RetroHome/1.0")
            try { c.inputStream.use { it.readBytes() } } catch (e: java.io.IOException) { throw NetworkError(e) }
        } finally {
            c.disconnect()
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= maxWidth) sample *= 2
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: return@runCatching null
        dest.parentFile?.mkdirs()
        FileOutputStream(dest).use {
            bmp.compress(if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 88, it)
        }
        bmp.recycle()
        dest.absolutePath
    }.getOrElse { if (it is NetworkError) throw it else null }

    companion object {
        private const val BASE = "https://www.steamgriddb.com/api/v2"
        const val KEY_PAGE = "https://www.steamgriddb.com/profile/preferences/api"
    }
}

object ArtFetcher {
    /** "Addams Family, The - Pugsley's" -> "The Addams Family - Pugsley's"; also drops ™ ® © */
    private fun normalize(title: String): String {
        val t = title.replace(Regex("[™®©]"), "").replace(Regex("\\s+"), " ").trim()
        val m = Regex("^(.*?), (The|A|An)( - .*)?$").find(t) ?: return t
        return "${m.groupValues[2]} ${m.groupValues[1]}${m.groupValues[3]}"
    }

    /**
     * Runs one request. A bad key or no internet stops the whole run (rethrown) — then nothing is
     * marked as looked up, so it's tried again later; any other problem just means "not found".
     */
    private inline fun <T> net(block: () -> T?): T? = try {
        block()
    } catch (e: SteamGridDb.AuthError) {
        throw e
    } catch (e: SteamGridDb.NetworkError) {
        throw e
    } catch (e: Exception) {
        null
    }

    /** Looks a title up (full name, then shorter variants). */
    private fun findId(api: SteamGridDb, title: String): Int? {
        for (term in candidates(title)) {
            val id = net { api.searchGameId(term) }
            if (id != null) return id
        }
        return null
    }

    private fun tokens(s: String): Set<String> =
        java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "")           // é → e
            .replace(Regex("[^a-z0-9]+"), " ")
            .split(' ').filter { it.isNotBlank() && it != "the" && it != "a" && it != "of" }.toSet()

    /**
     * True when a search hit's name really is the same game as the app's name.
     * [strict] (plain apps): a short name may not grow into another title ("YouTube" ≠ "YouTube Simulator").
     */
    private fun sameGame(appName: String, hitName: String, strict: Boolean = false): Boolean {
        val a = tokens(appName)
        val b = tokens(hitName)
        if (a.isEmpty() || b.isEmpty()) return false
        // The hit must carry every word of the app's name ("Stardew Valley" ⊂ "Stardew Valley")…
        if (b.containsAll(a)) return !strict || a.size > 2 || (b - a).all { it in FILLER }
        // …or share most of its words ("Basara 2 Heroes Wii" ≈ "Sengoku Basara 2: Heroes").
        // A hit that is only part of the name ("Revived" for "Downhill Revived") is rejected.
        val common = a.intersect(b).size.toFloat()
        return common / a.union(b).size >= 0.6f
    }

    /**
     * Android app names are looser than ROM titles ("Pokémon Fulldex" would happily match
     * "Pokémon Pinball"), so only accept a hit whose name really matches.
     */
    private fun findAppId(api: SteamGridDb, label: String, strict: Boolean): Int? {
        val name = normalize(label)
        val want = tokens(name)
        for (term in listOf(name, name.substringBefore(" - ").substringBefore(": ")).distinct()) {
            val hits = net { api.searchGames(term) }.orEmpty()
            // An exact name wins over the search's own order…
            hits.firstOrNull { tokens(it.second) == want }?.let { return it.first }
            // …else the search's best hit, when it's close enough (as it always was)…
            val top = hits.firstOrNull() ?: continue
            if (sameGame(name, top.second, strict)) return top.first
            // …and for plain apps also a strictly matching hit further down
            if (strict) hits.drop(1).firstOrNull { sameGame(name, it.second, strict = true) }?.let { return it.first }
        }
        return null
    }

    private val FILLER = setOf("app", "mobile", "android", "hd")

    /** Try the full title first, then shorter variants if nothing is found. */
    private fun candidates(title: String): List<String> {
        val t = normalize(title)
        val list = mutableListOf(t)
        t.substringBefore(" - ").takeIf { it != t && it.length >= 3 }?.let { list += it }
        val words = t.split(' ').filter { it.isNotBlank() }
        if (words.size > 3) list += words.take(3).joinToString(" ")
        return list.distinct()
    }

    internal fun hash(s: String) = MessageDigest.getInstance("SHA-1").digest(s.toByteArray())
        .joinToString("") { "%02x".format(it) }.take(20)

    /**
     * The SteamGridDB game the artwork editor starts with: the same match the automatic lookup
     * would make (apps by their name, games by their title), else simply the best search hit.
     */
    fun bestGame(api: SteamGridDb, name: String, isApp: Boolean): Pair<Int, String>? {
        val hits = net { api.searchGames(normalize(name), max = 12) }.orEmpty()
        val id = if (isApp) findAppId(api, name, strict = false) else findId(api, name)
        return hits.firstOrNull { it.first == id } ?: id?.let { it to name } ?: hits.firstOrNull()
    }

    /**
     * Fetch artwork for games — and Android games pinned to the home screen — that are missing some.
     * @param all false = only items never checked (automatic mode), true = every incomplete item.
     * @param apps Android games to look up: package name to app label.
     * @return number of items that got new artwork.
     */
    suspend fun run(
        repo: Repository,
        all: Boolean,
        apps: List<Pair<String, String>> = emptyList(),
        appStore: AppArtStore? = null,
        /** Plain apps (not games, not renamed by you): only a strictly matching name is taken. */
        strictPkgs: Set<String> = emptySet(),
        onProgress: suspend (done: Int, total: Int) -> Unit,
    ): Int =
        withContext(Dispatchers.IO) {
            val key = repo.sgdbKey
            // Without a SteamGridDB key, Android apps still get their Google Play pictures
            val sgdb = key.isNotBlank()
            val api = SteamGridDb(key)
            val todo = if (!sgdb) emptyList() else repo.loadGames().filter { g ->
                ((all || !g.artChecked) && (g.cover == null || g.fanart == null || g.logo == null)) ||
                    (g.wide == null && (all || !g.wideChecked))
            }
            val known = appStore?.load().orEmpty()
            val appTodo = if (appStore == null) emptyList() else apps.filter { (pkg, _) ->
                val a = known[pkg]
                a == null ||
                    (sgdb && (all || !a.checked) && (a.cover == null || a.fanart == null || a.logo == null)) ||
                    (sgdb && a.wide == null && (all || !a.wideChecked)) ||
                    ((a.wide == null || a.fanart == null) && (all || !a.playChecked))
            }
            val total = todo.size + appTodo.size
            var updated = 0
            // Once the connection is gone, the rest only uses pictures already on the device and
            // nothing gets marked as looked up — it's all tried again next time you're online
            var offline: SteamGridDb.NetworkError? = null

            // ---- Android games and apps: looked up by their (own) name ----
            for ((i, pair) in appTodo.withIndex()) {
                ensureActive()
                onProgress(i, total)
                val (pkg, label) = pair
                val old = known[pkg] ?: AppArt()
                val base = File(repo.artDir, appBase(pkg))
                val r = fill(api, base, Found(old.cover, old.fanart, old.logo, old.wide), online = offline == null) {
                    if (sgdb) findAppId(api, label, strict = pkg in strictPkgs) else null
                }
                if (r.offline != null) offline = r.offline
                // Still no wide capsule / background: the app's own Google Play page (by package name)
                var art = r.art
                var playLooked = old.playChecked
                if ((art.wide == null || art.fanart == null) && !old.playChecked) {
                    fun local(s: String) = File(base.path + s).takeIf { it.isFile && it.length() > 0 }?.path
                    if (art.wide == null) local("_pwide.jpg")?.let { art = art.copy(wide = it) }
                    if (art.fanart == null) local("_phero.jpg")?.let { art = art.copy(fanart = it) }
                    if (offline == null && (art.wide == null || art.fanart == null)) {
                        try {
                            PlayArt.lookup(pkg)?.let { found ->
                                if (art.wide == null) found.wide?.let { api.download(it, File("${base.path}_pwide.jpg"), 1024, png = false) }
                                    ?.let { art = art.copy(wide = it) }
                                if (art.fanart == null) found.hero?.let { api.download(it, File("${base.path}_phero.jpg"), 1920, png = false) }
                                    ?.let { art = art.copy(fanart = it) }
                            }
                            playLooked = true
                        } catch (e: SteamGridDb.NetworkError) {
                            offline = e
                        }
                    } else if (art.wide != null && art.fanart != null) playLooked = true
                }
                if (art != Found(old.cover, old.fanart, old.logo, old.wide)) updated++
                appStore?.put(pkg, AppArt(
                    art.cover, art.fanart, art.logo,
                    checked = old.checked || (r.looked && sgdb), wide = art.wide, wideChecked = old.wideChecked || (r.looked && sgdb),
                    playChecked = playLooked,
                ))
                if (offline == null) delay(120)
            }

            // ---- Emulator games ----
            for ((j, g) in todo.withIndex()) {
                ensureActive()
                onProgress(appTodo.size + j, total)
                val r = fill(api, File(repo.artDir, hash(g.key)), Found(g.cover, g.fanart, g.logo, g.wide), online = offline == null) {
                    findId(api, g.title)
                }
                if (r.offline != null) offline = r.offline
                if (r.art != Found(g.cover, g.fanart, g.logo, g.wide)) updated++
                repo.updateGame(g.key) {
                    it.copy(
                        cover = r.art.cover, fanart = r.art.fanart, logo = r.art.logo, wide = r.art.wide,
                        artChecked = it.artChecked || r.looked, wideChecked = it.wideChecked || r.looked,
                    )
                }
                if (offline == null) delay(120) // be gentle with the server
            }
            onProgress(total, total)
            offline?.let { throw it }
            updated
        }

    /** Base name of an app's artwork files. */
    private fun appBase(pkg: String) = "app3_" + hash(pkg)

    /** Delete an app's downloaded artwork (after a rename: the new name must not get the old pictures). */
    fun forgetAppFiles(artDir: File, pkg: String) {
        listOf("_grid.jpg", "_wide.jpg", "_hero.jpg", "_logo.png", "_pwide.jpg", "_phero.jpg").forEach { File(artDir, appBase(pkg) + it).delete() }
    }

    private data class Found(val cover: String?, val fanart: String?, val logo: String?, val wide: String?) {
        val complete get() = cover != null && fanart != null && logo != null && wide != null
    }

    /** [looked] = SteamGridDB really answered; [offline] = the connection dropped (nothing to mark). */
    private class Filled(val art: Found, val looked: Boolean, val offline: SteamGridDb.NetworkError?)

    /**
     * Completes one item's artwork: pictures downloaded before (still on the device) are used
     * straight away — offline too — and only what's still missing is fetched.
     */
    private fun fill(api: SteamGridDb, base: File, start: Found, online: Boolean, findGame: () -> Int?): Filled {
        fun local(suffix: String) = File(base.path + suffix).takeIf { it.isFile && it.length() > 0 }?.path
        var art = Found(
            start.cover ?: local("_grid.jpg"), start.fanart ?: local("_hero.jpg"),
            start.logo ?: local("_logo.png"), start.wide ?: local("_wide.jpg"),
        )
        if (art.complete) return Filled(art, looked = true, offline = null)
        if (!online) return Filled(art, looked = false, offline = null)
        return try {
            val gid = findGame()
            if (gid != null) {
                if (art.cover == null) net { api.gridUrl(gid) }
                    ?.let { api.download(it, File("${base.path}_grid.jpg"), 600, png = false) }?.let { art = art.copy(cover = it) }
                if (art.wide == null) net { api.wideUrl(gid) }
                    ?.let { api.download(it, File("${base.path}_wide.jpg"), 920, png = false) }?.let { art = art.copy(wide = it) }
                if (art.fanart == null) net { api.heroUrl(gid) }
                    ?.let { api.download(it, File("${base.path}_hero.jpg"), 1600, png = false) }?.let { art = art.copy(fanart = it) }
                if (art.logo == null) net { api.logoUrl(gid) }
                    ?.let { api.download(it, File("${base.path}_logo.png"), 800, png = true) }?.let { art = art.copy(logo = it) }
            }
            Filled(art, looked = true, offline = null)
        } catch (e: SteamGridDb.NetworkError) {
            Filled(art, looked = false, offline = e)
        }
    }
}
