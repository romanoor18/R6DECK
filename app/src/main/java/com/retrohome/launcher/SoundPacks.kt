package com.retrohome.launcher

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.zip.ZipInputStream

/**
 * Menu sound packs, like Audio Loader on the Steam Deck: the community packs on DeckThemes are
 * made for the Steam Deck's UI sounds (deck_ui_navigation.wav, deck_ui_launch_game.wav…), and
 * R6DECK plays them for its own matching moments. Packs are downloaded into R6DECK's private
 * storage (nothing lands in your file manager) and can be removed again.
 */
object DeckThemes {
    private const val API = "https://api.deckthemes.com"

    /** One sound pack as listed on DeckThemes. */
    data class Pack(
        val id: String,
        val name: String,
        val author: String,
        val version: String,
        val imageId: String?,
        val downloadId: String,
        val downloads: Int,
        val stars: Int,
    ) {
        val image get() = imageId?.let { "$API/blobs/$it" }
    }

    enum class Order(val label: String, val api: String) {
        POPULAR("Most downloaded", "Most Downloaded"),
        NEW("Last updated", "Last Updated"),
        STARS("Most stars", "Most Stars"),
        AZ("A–Z", "Alphabetical (A to Z)"),
    }

    class Page(val total: Int, val items: List<Pack>)

    /** A page of sound packs (menu sounds only — not music packs). Throws when offline. */
    fun list(page: Int, order: Order, search: String, perPage: Int = 30): Page {
        val q = "filters=" + enc("AUDIO.Audio") + "&order=" + enc(order.api) + "&page=$page&perPage=$perPage&search=" + enc(search.trim())
        val o = JSONObject(get("$API/themes?$q"))
        val arr = o.optJSONArray("items")
        val items = (0 until (arr?.length() ?: 0)).mapNotNull { i ->
            val it = arr!!.getJSONObject(i)
            val dl = it.optJSONObject("download") ?: return@mapNotNull null
            Pack(
                id = it.getString("id"),
                name = it.optString("displayName").ifBlank { it.optString("name") },
                author = it.optString("specifiedAuthor").ifBlank { it.optJSONObject("author")?.optString("username").orEmpty() },
                version = it.optString("version"),
                imageId = it.optJSONArray("images")?.optJSONObject(0)?.optString("id")?.ifBlank { null },
                downloadId = dl.getString("id"),
                downloads = dl.optInt("downloadCount"),
                stars = it.optInt("starCount"),
            )
        }
        return Page(o.optInt("total"), items)
    }

    fun zipUrl(p: Pack) = "$API/blobs/${p.downloadId}"

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    private fun get(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 10_000; c.readTimeout = 15_000
        c.setRequestProperty("User-Agent", "R6DECK/1.0")
        try {
            if (c.responseCode !in 200..299) throw java.io.IOException("HTTP ${c.responseCode}")
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally { c.disconnect() }
    }
}

/** Sound packs on this device, and which one is in use. */
class SoundPackStore(private val context: Context) {
    private val root get() = File(context.filesDir, "soundpacks").apply { mkdirs() }
    private val prefs = context.getSharedPreferences("ui", Context.MODE_PRIVATE)

    data class Installed(val id: String, val name: String, val author: String, val version: String, val dir: File, val image: String?)

    /** Id of the pack in use, or null for R6DECK's own sounds. */
    var active: String?
        get() = prefs.getString("sound_pack", null)?.takeIf { File(root, it).isDirectory }
        set(v) { prefs.edit().putString("sound_pack", v).apply() }

    fun installed(): List<Installed> = root.listFiles().orEmpty().filter { it.isDirectory }.mapNotNull { d ->
        runCatching {
            val m = JSONObject(File(d, "r6meta.json").readText())
            Installed(d.name, m.optString("name"), m.optString("author"), m.optString("version"), d, m.optString("image").ifBlank { null })
        }.getOrNull()
    }.sortedBy { it.name.lowercase() }

    fun isInstalled(id: String) = File(root, safe(id), ).let { File(it, "r6meta.json").isFile }

    fun activeName(): String? = active?.let { id -> installed().firstOrNull { it.id == id }?.name }

    /**
     * Downloads and unpacks [p] (only its sounds and pack.json; nothing outside its own folder).
     * [progress] gets 0..1 while downloading. Throws on failure (leaves nothing half-installed).
     */
    fun install(p: DeckThemes.Pack, progress: (Float) -> Unit) {
        val dir = File(root, safe(p.id))
        val tmp = File(root, safe(p.id) + ".part").apply { deleteRecursively(); mkdirs() }
        try {
            val c = URL(DeckThemes.zipUrl(p)).openConnection() as HttpURLConnection
            c.connectTimeout = 10_000; c.readTimeout = 20_000
            c.setRequestProperty("User-Agent", "R6DECK/1.0")
            if (c.responseCode !in 200..299) throw java.io.IOException("HTTP ${c.responseCode}")
            val total = c.contentLengthLong.takeIf { it > 0 }
            var read = 0L
            var files = 0
            val counting = object : java.io.FilterInputStream(c.inputStream.buffered()) {
                override fun read(b: ByteArray, off: Int, len: Int): Int =
                    super.read(b, off, len).also { if (it > 0) { read += it; total?.let { t -> progress((read.toFloat() / t).coerceIn(0f, 1f)) } } }
            }
            ZipInputStream(counting).use { zip ->
                while (true) {
                    val e = zip.nextEntry ?: break
                    if (e.isDirectory) continue
                    val name = e.name.substringAfterLast('/').substringAfterLast('\\')
                    val ext = name.substringAfterLast('.', "").lowercase()
                    if (name.isBlank() || name.startsWith(".") || (ext !in AUDIO_EXT && name != "pack.json")) continue
                    // Flat inside the pack's own folder: a name can never point outside it
                    val out = File(tmp, safe(name))
                    FileOutputStream(out).use { o ->
                        val buf = ByteArray(32 * 1024)
                        var sum = 0L
                        while (true) {
                            val n = zip.read(buf); if (n < 0) break
                            sum += n
                            if (sum > MAX_FILE) throw java.io.IOException("File too big")
                            o.write(buf, 0, n)
                        }
                    }
                    files++
                }
            }
            c.disconnect()
            if (files == 0) throw java.io.IOException("No sounds in this pack")
            File(tmp, "r6meta.json").writeText(
                JSONObject().put("name", p.name).put("author", p.author).put("version", p.version).put("image", p.image ?: "").toString()
            )
            dir.deleteRecursively()
            if (!tmp.renameTo(dir)) throw java.io.IOException("Couldn't save the pack")
        } finally {
            tmp.deleteRecursively()
        }
    }

    fun remove(id: String) {
        if (active == id) active = null
        File(root, safe(id)).deleteRecursively()
    }

    /** The files of the pack in use for each Steam Deck sound name (with pack.json's mappings). */
    fun soundsOf(id: String): Map<String, List<File>> {
        val dir = File(root, safe(id))
        val files = dir.listFiles().orEmpty().filter { it.extension.lowercase() in AUDIO_EXT }.associateBy { it.name.lowercase() }
        val out = files.mapValues { listOf(it.value) }.toMutableMap()
        runCatching {
            val m = JSONObject(File(dir, "pack.json").readText()).optJSONObject("mappings")
            m?.keys()?.forEach { key ->
                val arr = m.optJSONArray(key) ?: return@forEach
                val list = (0 until arr.length()).mapNotNull { files[arr.optString(it).lowercase()] }
                if (list.isNotEmpty()) out[key.lowercase()] = list
            }
        }
        return out
    }

    companion object {
        private val AUDIO_EXT = setOf("wav", "mp3", "ogg", "m4a", "flac", "aac")
        private const val MAX_FILE = 8L * 1024 * 1024
        private fun safe(s: String) = s.replace(Regex("[^A-Za-z0-9._-]"), "_")
    }
}
