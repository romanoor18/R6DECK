package com.retrohome.launcher

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Aplikasi yang di-pin ke halaman depan, beserta kapan terakhir dibuka. */
data class PinnedApp(val pkg: String, val lastOpened: Long = 0)

class PinStore(context: Context) {
    private val prefs = context.getSharedPreferences("pins", Context.MODE_PRIVATE)

    fun load(): List<PinnedApp> = runCatching {
        val arr = JSONArray(prefs.getString("apps", "[]"))
        (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            PinnedApp(o.getString("pkg"), o.optLong("lastOpened", 0))
        }
    }.getOrDefault(emptyList())

    fun save(list: List<PinnedApp>) {
        val arr = JSONArray()
        list.forEach { arr.put(JSONObject().put("pkg", it.pkg).put("lastOpened", it.lastOpened)) }
        prefs.edit().putString("apps", arr.toString()).apply()
    }

    /**
     * Game Android asli (kategori "Game") yang baru terpasang otomatis di-pin ke depan.
     * Yang sudah pernah dilihat dicatat, jadi kalau user melepasnya tidak muncul lagi.
     */
    fun autoPinNewGameApps(apps: List<AppEntry>, current: List<PinnedApp>): List<PinnedApp> {
        val known = prefs.getStringSet("known_games", null)
        val games = apps.filter { it.isGame }.map { it.pkg }
        val fresh = games.filter { known == null || it !in known }.filter { p -> current.none { it.pkg == p } }
        prefs.edit().putStringSet("known_games", (known.orEmpty() + games).toSet()).apply()
        if (fresh.isEmpty()) return current
        val updated = current + fresh.map { PinnedApp(it) }
        save(updated)
        return updated
    }
}

/** SteamGridDB artwork for an Android game (cover 2:3, wide hero, transparent logo). */
data class AppArt(
    val cover: String? = null,
    val fanart: String? = null,
    val logo: String? = null,
    val checked: Boolean = false,
    /** Wide Steam-style capsule (920x430). */
    val wide: String? = null,
    val wideChecked: Boolean = false,
    /** Its Google Play page was looked at (feature graphic / screenshot as a fallback). */
    val playChecked: Boolean = false,
)

/**
 * Artwork for Android games, kept apart from the pin list (so saving pins can never wipe it).
 * Keyed by package name.
 */
class AppArtStore(context: Context) {
    // v3: strict name matching — artwork found by the looser earlier versions is fetched again
    private val prefs = context.getSharedPreferences("app_art_v3", Context.MODE_PRIVATE)

    init {
        context.deleteSharedPreferences("app_art")
        context.deleteSharedPreferences("app_art_v2")
        // Drop the images of the earlier versions (some were matched to the wrong game)
        runCatching {
            listOfNotNull(context.getExternalFilesDir(null), context.filesDir).forEach { root ->
                java.io.File(root, "art").listFiles { f -> f.name.startsWith("app_") || f.name.startsWith("app2_") }?.forEach { it.delete() }
            }
        }
    }

    @Synchronized
    fun load(): Map<String, AppArt> = prefs.all.mapNotNull { (pkg, v) ->
        runCatching {
            val o = JSONObject(v as String)
            pkg to AppArt(
                cover = o.optString("cover").ifEmpty { null },
                fanart = o.optString("fanart").ifEmpty { null },
                logo = o.optString("logo").ifEmpty { null },
                checked = o.optBoolean("checked"),
                wide = o.optString("wide").ifEmpty { null },
                wideChecked = o.optBoolean("wideChecked"),
                playChecked = o.optBoolean("playChecked"),
            )
        }.getOrNull()
    }.toMap()

    /**
     * Look again at apps that found nothing: earlier versions also marked an app as looked up when
     * there simply was no internet. Artwork that was found is kept.
     */
    @Synchronized
    fun recheckUnfound() {
        load().forEach { (pkg, a) ->
            val none = a.cover == null && a.fanart == null && a.logo == null
            if (none || a.wide == null) put(pkg, a.copy(checked = a.checked && !none, wideChecked = a.wideChecked && a.wide != null))
        }
    }

    /** Forget one app's artwork (e.g. after a rename), so it is looked up again. */
    @Synchronized
    fun remove(pkg: String) {
        prefs.edit().remove(pkg).apply()
    }

    @Synchronized
    fun put(pkg: String, art: AppArt) {
        val o = JSONObject().put("checked", art.checked)
        art.cover?.let { o.put("cover", it) }
        art.fanart?.let { o.put("fanart", it) }
        art.logo?.let { o.put("logo", it) }
        art.wide?.let { o.put("wide", it) }
        o.put("wideChecked", art.wideChecked)
        o.put("playChecked", art.playChecked)
        prefs.edit().putString(pkg, o.toString()).apply()
    }
}

/**
 * Your own names for Android apps ("Peanuts Native" → "Snoopy"). The name is shown everywhere and
 * is what SteamGridDB is searched with. Keyed by package name.
 */
class AppNameStore(context: Context) {
    private val prefs = context.getSharedPreferences("app_names", Context.MODE_PRIVATE)

    fun load(): Map<String, String> =
        prefs.all.mapNotNull { (pkg, v) -> (v as? String)?.takeIf { it.isNotBlank() }?.let { pkg to it } }.toMap()

    /** Blank / null = back to the app's own name. */
    fun set(pkg: String, name: String?) {
        val n = name?.trim().orEmpty()
        prefs.edit().apply { if (n.isEmpty()) remove(pkg) else putString(pkg, n) }.apply()
    }
}

/** Apps with your own names applied. */
fun List<AppEntry>.withNames(names: Map<String, String>): List<AppEntry> =
    if (names.isEmpty()) this else map { a -> names[a.pkg]?.let { a.copy(label = it) } ?: a }

/** Isi halaman depan: game, atau aplikasi yang di-pin. */
sealed interface HomeItem {
    val key: String
    val title: String
    val lastUsed: Long

    data class GameItem(val game: Game, val system: SystemConfig?) : HomeItem {
        override val key get() = "g:" + game.key
        override val title get() = game.title
        override val lastUsed get() = game.lastPlayed
    }

    data class AppItem(val app: AppEntry, val pin: PinnedApp, val art: AppArt? = null) : HomeItem {
        override val key get() = "a:" + app.pkg
        override val title get() = app.label
        override val lastUsed get() = pin.lastOpened
    }

    /** Game yang sedang diskon di Google Play. */
    data class DealItem(val deal: Deal) : HomeItem {
        override val key get() = "d:" + deal.pageUrl
        override val title get() = deal.title
        override val lastUsed get() = 0L
    }
}

/** Urutan depan: terakhir dimainkan/dibuka → game baru → favorit → abjad. */
fun buildHomeItems(
    games: List<Game>,
    systems: List<SystemConfig>,
    pins: List<PinnedApp>,
    apps: List<AppEntry>,
    appArt: Map<String, AppArt> = emptyMap(),
): List<HomeItem> {
    val sysMap = systems.associateBy { it.id }
    val appMap = apps.associateBy { it.pkg }
    val now = System.currentTimeMillis()
    val items = games.filter { sysMap.containsKey(it.systemId) }.map { HomeItem.GameItem(it, sysMap[it.systemId]) } +
        pins.mapNotNull { p -> appMap[p.pkg]?.let { HomeItem.AppItem(it, p, appArt[p.pkg]) } }
    return items.sortedWith(
        compareByDescending<HomeItem> { it.lastUsed }
            .thenByDescending { (it as? HomeItem.GameItem)?.game?.isNew(now) == true }
            .thenByDescending { (it as? HomeItem.GameItem)?.game?.favorite == true }
            .thenBy { it.title.lowercase() }
    )
}
