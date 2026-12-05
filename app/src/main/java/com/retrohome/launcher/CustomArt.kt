package com.retrohome.launcher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

/** The four kinds of artwork, as on Steam: capsule (portrait cover), wide capsule, hero (background), logo. */
enum class ArtSlot(val tab: String, val title: String, val maxWidth: Int, val png: Boolean) {
    CAPSULE("CAPSULE", "Capsule", 900, false),
    WIDE("WIDE CAPSULE", "Wide capsule", 1100, false),
    HERO("HERO", "Hero", 1920, false),
    LOGO("LOGO", "Logo", 1000, true),
}

/** Marks a slot you chose to hide (e.g. no logo: the name shows instead). */
const val ART_HIDDEN = "-"

/**
 * Artwork you picked yourself for one game / app (in the artwork editor). Each slot is a picture
 * file, [ART_HIDDEN], or null = automatic. [sgdbId] / [sgdbName] = the SteamGridDB game you chose.
 */
data class CustomArt(
    val capsule: String? = null,
    val wide: String? = null,
    val hero: String? = null,
    val logo: String? = null,
    val sgdbId: Int = 0,
    val sgdbName: String? = null,
    /** SteamGridDB picture each slot came from (shows a tick on it in the editor). */
    val sources: Map<ArtSlot, String> = emptyMap(),
) {
    operator fun get(slot: ArtSlot): String? = when (slot) {
        ArtSlot.CAPSULE -> capsule; ArtSlot.WIDE -> wide; ArtSlot.HERO -> hero; ArtSlot.LOGO -> logo
    }

    fun with(slot: ArtSlot, value: String?, source: String? = null): CustomArt {
        val src = if (source != null) sources + (slot to source) else sources - slot
        return when (slot) {
            ArtSlot.CAPSULE -> copy(capsule = value, sources = src)
            ArtSlot.WIDE -> copy(wide = value, sources = src)
            ArtSlot.HERO -> copy(hero = value, sources = src)
            ArtSlot.LOGO -> copy(logo = value, sources = src)
        }
    }

    val isEmpty get() = capsule == null && wide == null && hero == null && logo == null && sgdbId == 0
}

/**
 * Deletes downloaded artwork that no game or app uses any more (games removed from the library,
 * apps uninstalled, older versions of a picture). Files changed in the last 15 minutes are left
 * alone (they may be downloading right now and not saved to a game yet).
 * @return bytes freed.
 */
object ArtJanitor {
    fun sweep(artDir: File, games: List<Game>, apps: List<AppArt>): Long {
        val keep = HashSet<String>()
        fun add(p: String?) { if (p != null) keep += File(p).absolutePath }
        games.forEach { add(it.cover); add(it.fanart); add(it.logo); add(it.wide) }
        apps.forEach { add(it.cover); add(it.fanart); add(it.logo); add(it.wide) }
        val recent = System.currentTimeMillis() - 15 * 60_000
        var freed = 0L
        artDir.listFiles().orEmpty().forEach { f ->
            if (f.isFile && f.absolutePath !in keep && f.lastModified() < recent) {
                val len = f.length()
                if (f.delete()) freed += len
            }
        }
        return freed
    }
}

/** Your pick wins; hidden = nothing; otherwise the automatic artwork. */
private fun pick(custom: String?, auto: String?) = when (custom) {
    null -> auto
    ART_HIDDEN -> null
    else -> custom.takeIf { File(it).isFile } ?: auto
}

fun AppArt?.withCustom(c: CustomArt?): AppArt? {
    if (c == null) return this
    val a = this ?: AppArt()
    return a.copy(cover = pick(c.capsule, a.cover), wide = pick(c.wide, a.wide), fanart = pick(c.hero, a.fanart), logo = pick(c.logo, a.logo))
}

fun Game.withCustom(c: CustomArt?): Game =
    if (c == null) this
    else copy(cover = pick(c.capsule, cover), wide = pick(c.wide, wide), fanart = pick(c.hero, fanart), logo = pick(c.logo, logo))

/** Key of an item in the store: the same as its home-screen key ("a:<package>" / "g:<system>|<path>"). */
fun artKeyOfApp(pkg: String) = "a:$pkg"
fun artKeyOfGame(g: Game) = "g:" + g.key

/**
 * Your own artwork choices. The pictures live inside R6DECK's private storage (never in your
 * file manager), and they stay when an app is renamed or artwork is fetched again.
 */
class CustomArtStore(private val context: Context) {
    private val prefs = context.getSharedPreferences("custom_art_v1", Context.MODE_PRIVATE)
    private val dir get() = File(context.filesDir, "art_custom").apply { mkdirs() }

    @Synchronized
    fun load(): Map<String, CustomArt> = prefs.all.mapNotNull { (k, v) ->
        runCatching {
            val o = JSONObject(v as String)
            fun s(n: String) = o.optString(n).ifEmpty { null }
            val src = o.optJSONObject("src")
            k to CustomArt(
                capsule = s("capsule"), wide = s("wide"), hero = s("hero"), logo = s("logo"),
                sgdbId = o.optInt("sgdbId"), sgdbName = s("sgdbName"),
                sources = ArtSlot.entries.mapNotNull { sl -> src?.optString(sl.name)?.ifEmpty { null }?.let { sl to it } }.toMap(),
            )
        }.getOrNull()
    }.toMap()

    @Synchronized
    fun put(key: String, c: CustomArt) {
        if (c.isEmpty) { prefs.edit().remove(key).apply(); return }
        val o = JSONObject()
        c.capsule?.let { o.put("capsule", it) }
        c.wide?.let { o.put("wide", it) }
        c.hero?.let { o.put("hero", it) }
        c.logo?.let { o.put("logo", it) }
        if (c.sgdbId != 0) o.put("sgdbId", c.sgdbId)
        c.sgdbName?.let { o.put("sgdbName", it) }
        if (c.sources.isNotEmpty()) o.put("src", JSONObject().apply { c.sources.forEach { (s, u) -> put(s.name, u) } })
        prefs.edit().putString(key, o.toString()).apply()
    }

    /** Set one slot (a picture file, [ART_HIDDEN] or null = automatic); the picture it replaces is deleted. */
    @Synchronized
    fun setSlot(key: String, slot: ArtSlot, value: String?, source: String? = null): CustomArt {
        val old = load()[key] ?: CustomArt()
        old[slot]?.takeIf { it != ART_HIDDEN && it != value && it.startsWith(dir.path) }?.let { File(it).delete() }
        val c = old.with(slot, value, source)
        put(key, c)
        return c
    }

    @Synchronized
    fun setGame(key: String, id: Int, name: String): CustomArt {
        val c = (load()[key] ?: CustomArt()).copy(sgdbId = id, sgdbName = name)
        put(key, c)
        return c
    }

    /** New file for a picture of [slot] (unique name, so the image cache never shows the old one). */
    fun newFile(key: String, slot: ArtSlot): File =
        File(dir, ArtFetcher.hash(key) + "_" + slot.name.lowercase() + "_" + System.currentTimeMillis() + if (slot.png) ".png" else ".jpg")

    /** Copy a picture you chose in the gallery (scaled down to the slot's size). */
    fun importUri(uri: Uri, key: String, slot: ArtSlot): String? = runCatching {
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= slot.maxWidth) sample *= 2
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: return null
        val out = newFile(key, slot)
        FileOutputStream(out).use {
            bmp.compress(if (slot.png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 90, it)
        }
        bmp.recycle()
        out.absolutePath
    }.getOrNull()
}
