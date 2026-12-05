package com.retrohome.launcher

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.os.storage.StorageManager
import android.provider.DocumentsContract
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class SyncResult(
    val games: List<Game>,
    val added: Int,
    val removed: Int,
    val newSystems: List<SystemConfig>,
)

/** Menyimpan pengaturan & daftar game, memindai folder ROM, dan mendeteksi folder sistem baru. */
class Repository(private val context: Context) {
    private val systemsFile = File(context.filesDir, "systems.json")
    private val gamesFile = File(context.filesDir, "games.json")
    private val prefs = context.getSharedPreferences("repo", Context.MODE_PRIVATE)

    // ---------- Pengaturan SteamGridDB ----------

    var sgdbKey: String
        get() = prefs.getString("sgdb_key", "") ?: ""
        set(v) = prefs.edit().putString("sgdb_key", v.trim()).apply()

    var sgdbAuto: Boolean
        get() = prefs.getBoolean("sgdb_auto", true)
        set(v) = prefs.edit().putBoolean("sgdb_auto", v).apply()

    /** Tempat gambar hasil unduhan SteamGridDB. */
    val artDir: File
        get() = File(context.getExternalFilesDir(null) ?: context.filesDir, "art").apply { mkdirs() }

    // ---------- Sistem ----------

    @Synchronized
    fun loadSystems(): List<SystemConfig> = readArray(systemsFile).map { o ->
        SystemConfig(
            id = o.getString("id"),
            presetKey = o.optString("presetKey", "custom"),
            name = o.getString("name"),
            romPath = o.getString("romPath"),
            extensions = o.optJSONArray("extensions").toStringList(),
            emulatorId = o.getString("emulatorId"),
            packageName = o.optStringOrNull("packageName"),
            retroarchCore = o.optStringOrNull("retroarchCore"),
            useContentUri = o.optBoolean("useContentUri", false),
        )
    }

    @Synchronized
    fun saveSystems(list: List<SystemConfig>) {
        val arr = JSONArray()
        list.forEach { s ->
            arr.put(JSONObject().apply {
                put("id", s.id)
                put("presetKey", s.presetKey)
                put("name", s.name)
                put("romPath", s.romPath)
                put("extensions", JSONArray(s.extensions))
                put("emulatorId", s.emulatorId)
                put("packageName", s.packageName)
                put("retroarchCore", s.retroarchCore)
                put("useContentUri", s.useContentUri)
            })
        }
        writeAtomic(systemsFile, arr.toString())
    }

    /** Default emulator per console (e.g. PSP → PPSSPP), chosen by the user in Settings. */
    fun setDefaultEmulator(presetKey: String, emulatorId: String, pkg: String?) {
        prefs.edit().putString("def_emu_$presetKey", emulatorId).putString("def_pkg_$presetKey", pkg).apply()
    }

    /** Best emulator for a console: the user's default if installed, else the first installed suggestion. */
    private fun pickEmulator(preset: SystemPreset): Pair<String, String?> {
        val def = prefs.getString("def_emu_${preset.key}", null)
        val defPkg = prefs.getString("def_pkg_${preset.key}", null)
        if (def != null) {
            val p = Emulators.byId(def)
            val ok = if (p.style == LaunchStyle.GENERIC) defPkg != null && Emulators.isInstalled(context, defPkg)
            else Emulators.installedPackage(context, p) != null
            if (ok) return def to defPkg
        }
        val emu = preset.emulators.firstOrNull { id ->
            val p = Emulators.byId(id)
            p.style != LaunchStyle.GENERIC && Emulators.installedPackage(context, p) != null
        } ?: preset.emulators.first()
        return emu to null
    }

    /** Folder yang sistemnya sengaja dihapus user → jangan dideteksi otomatis lagi. */
    fun ignorePath(path: String) {
        val s = (prefs.getStringSet("ignored", emptySet()) ?: emptySet()).toMutableSet()
        s += path.lowercase()
        prefs.edit().putStringSet("ignored", s).apply()
    }

    fun unignorePath(path: String) {
        val s = (prefs.getStringSet("ignored", emptySet()) ?: emptySet()).toMutableSet()
        s -= path.lowercase()
        prefs.edit().putStringSet("ignored", s).apply()
    }

    private fun ignoredPaths(): Set<String> = prefs.getStringSet("ignored", emptySet()) ?: emptySet()

    /**
     * Cari folder di Roms/ (memori internal & SD card) yang namanya dikenali (PSP, FC, GBA, …),
     * berisi game, dan belum jadi sistem. Langsung dibuatkan sistem dengan emulator yang terpasang.
     */
    @Synchronized
    fun detectNewSystems(): List<SystemConfig> {
        val existing = loadSystems()
        val used = existing.map { it.romPath.lowercase() }.toSet() + ignoredPaths()
        val found = mutableListOf<SystemConfig>()
        for (root in romRoots(context)) {
            val dirs = root.listFiles()?.filter { it.isDirectory }?.sortedBy { it.name.lowercase() }.orEmpty()
            for (dir in dirs) {
                val preset = SystemPresets.forFolder(dir.name) ?: continue
                if (dir.absolutePath.lowercase() in used) continue
                if (scanFolder(dir, preset.extensions).isEmpty()) continue
                val (emu, emuPkg) = pickEmulator(preset)
                val sameKind = (existing + found).any { it.presetKey == preset.key } ||
                    dirs.count { SystemPresets.forFolder(it.name)?.key == preset.key } > 1
                found += SystemConfig(
                    id = UUID.randomUUID().toString(),
                    presetKey = preset.key,
                    name = if (sameKind) "${preset.name} · ${dir.name.trim()}" else preset.name,
                    romPath = dir.absolutePath,
                    extensions = preset.extensions,
                    emulatorId = emu,
                    packageName = emuPkg,
                    retroarchCore = preset.core,
                    useContentUri = Emulators.byId(emu).preferContentUri,
                )
            }
        }
        if (found.isNotEmpty()) saveSystems(existing + found)
        return found
    }

    /** Scan seluruh perangkat pertama kali otomatis, selanjutnya lewat tombol di Pengaturan. */
    var deepScanDone: Boolean
        get() = prefs.getBoolean("deep_done", false)
        set(v) = prefs.edit().putBoolean("deep_done", v).apply()

    /**
     * Scan SELURUH penyimpanan (internal + SD card) mencari file ROM di luar folder sistem yang sudah ada,
     * misalnya di Download/ atau folder PPSSPP. Konsol dikenali dari ekstensi, dan untuk .iso dari header file
     * (PSP / PS2 / GameCube / Wii). Folder yang ketemu langsung dijadikan sistem baru.
     */
    @Synchronized
    fun deepScan(): List<SystemConfig> {
        val existing = loadSystems()
        val roots = existing.map { it.romPath.lowercase().trimEnd('/') + "/" }
        val known = loadGames().map { File(it.path).name.lowercase() + "|" + it.sizeBytes }.toSet()
        val byDir = linkedMapOf<Pair<String, String>, MutableSet<String>>()

        for (root in storageRoots(context)) {
            root.walkTopDown()
                .maxDepth(6)
                .onEnter { d ->
                    d == root || (!d.name.startsWith(".") && d.name.lowercase() !in DEEP_SKIP && d.name.lowercase() !in IGNORED_DIRS)
                }
                .filter { it.isFile }
                .forEach { f ->
                    val ext = f.extension.lowercase()
                    if (ext !in DEEP_EXTS) return@forEach
                    val path = f.absolutePath.lowercase()
                    if (roots.any { path.startsWith(it) }) return@forEach
                    if ((f.name.lowercase() + "|" + f.length()) in known) return@forEach
                    val key = consoleForFile(f) ?: return@forEach
                    val dir = f.parentFile?.absolutePath ?: return@forEach
                    byDir.getOrPut(key to dir) { mutableSetOf() } += ext
                }
        }

        val found = mutableListOf<SystemConfig>()
        // Folder induk duluan, supaya subfolder-nya tidak jadi sistem terpisah
        for ((k, exts) in byDir.entries.sortedBy { it.key.second.length }) {
            val (presetKey, dir) = k
            if (found.any { it.presetKey == presetKey && dir.lowercase().startsWith(it.romPath.lowercase() + "/") }) continue
            val preset = SystemPresets.byKey(presetKey)
            val (emu, emuPkg) = pickEmulator(preset)
            found += SystemConfig(
                id = UUID.randomUUID().toString(),
                presetKey = presetKey,
                name = "${preset.name} · ${File(dir).name}",
                romPath = dir,
                extensions = exts.toList(),
                emulatorId = emu,
                packageName = emuPkg,
                retroarchCore = preset.core,
                useContentUri = Emulators.byId(emu).preferContentUri,
            )
        }
        if (found.isNotEmpty()) saveSystems(existing + found)
        deepScanDone = true
        return found
    }

    // ---------- Game ----------

    @Synchronized
    fun loadGames(): List<Game> = readArray(gamesFile).map { o ->
        Game(
            path = o.getString("path"),
            title = o.getString("title"),
            systemId = o.getString("systemId"),
            cover = o.optStringOrNull("cover"),
            addedAt = o.optLong("addedAt", 0),
            lastPlayed = o.optLong("lastPlayed", 0),
            favorite = o.optBoolean("favorite", false),
            fanart = o.optStringOrNull("fanart"),
            sizeBytes = o.optLong("sizeBytes", 0),
            playCount = o.optInt("playCount", 0),
            logo = o.optStringOrNull("logo"),
            artChecked = o.optBoolean("artChecked", false),
            wide = o.optStringOrNull("wide"),
            wideChecked = o.optBoolean("wideChecked", false),
        )
    }

    @Synchronized
    fun saveGames(list: List<Game>) {
        val arr = JSONArray()
        list.forEach { g ->
            arr.put(JSONObject().apply {
                put("path", g.path)
                put("title", g.title)
                put("systemId", g.systemId)
                put("cover", g.cover)
                put("addedAt", g.addedAt)
                put("lastPlayed", g.lastPlayed)
                put("favorite", g.favorite)
                put("fanart", g.fanart)
                put("sizeBytes", g.sizeBytes)
                put("playCount", g.playCount)
                put("logo", g.logo)
                put("artChecked", g.artChecked)
                put("wide", g.wide)
                put("wideChecked", g.wideChecked)
            })
        }
        writeAtomic(gamesFile, arr.toString())
    }

    /** Ubah satu game langsung di file (aman dipakai bersamaan dengan pengunduh gambar). */
    @Synchronized
    fun updateGame(key: String, transform: (Game) -> Game): List<Game> {
        val list = loadGames().map { if (it.key == key) transform(it) else it }
        saveGames(list)
        return list
    }

    /**
     * Look again at games that found nothing: earlier versions also marked a game as looked up when
     * there simply was no internet. Artwork that was found is kept.
     */
    @Synchronized
    fun recheckUnfoundArt(): List<Game> {
        val list = loadGames().map { g ->
            val none = g.cover == null && g.fanart == null && g.logo == null
            if (!none && g.wide != null) g
            else g.copy(artChecked = g.artChecked && !none, wideChecked = g.wideChecked && g.wide != null)
        }
        saveGames(list)
        return list
    }

    @Synchronized
    fun removeGamesOfSystem(systemId: String): List<Game> {
        val list = loadGames().filter { it.systemId != systemId }
        saveGames(list)
        return list
    }

    // ---------- Sync ----------

    /**
     * 1. Deteksi folder sistem baru di Roms/.
     * 2. Pindai semua folder ROM: game baru ditambahkan, game yang file-nya hilang dibuang.
     * Kalau folder sebuah sistem tidak bisa dibaca (misal SD card dicabut), game lamanya tetap disimpan.
     */
    @Synchronized
    fun sync(deep: Boolean = false): SyncResult {
        val newSystems = runCatching { detectNewSystems() }.getOrDefault(emptyList()) +
            if (deep || !deepScanDone) runCatching { deepScan() }.getOrDefault(emptyList()) else emptyList()
        val systems = loadSystems()
        val oldGames = loadGames()
        val old = oldGames.associateBy { it.key }
        val now = System.currentTimeMillis()
        val result = mutableListOf<Game>()
        var added = 0

        for (sys in systems) {
            val root = File(sys.romPath)
            if (!root.isDirectory) {
                result += oldGames.filter { it.systemId == sys.id }
                continue
            }
            val firstScan = oldGames.none { it.systemId == sys.id }
            for (file in scanFolder(root, sys.extensions)) {
                val key = "${sys.id}|${file.absolutePath}"
                val existing = old[key]
                // Gambar lokal di folder ROM menang; kalau tidak ada, pakai hasil SteamGridDB yang sudah diunduh
                val cover = findArt(file, root, COVER_DIRS) ?: existing?.cover?.takeIf { File(it).isFile }
                val fanart = findArt(file, root, FANART_DIRS) ?: existing?.fanart?.takeIf { File(it).isFile }
                val logo = findArt(file, root, LOGO_DIRS) ?: existing?.logo?.takeIf { File(it).isFile }
                if (existing != null) {
                    result += existing.copy(
                        cover = cover, fanart = fanart, logo = logo, sizeBytes = file.length(),
                        wide = existing.wide?.takeIf { File(it).isFile },
                    )
                } else {
                    if (!firstScan) added++
                    result += Game(
                        path = file.absolutePath,
                        title = cleanTitle(file.nameWithoutExtension),
                        systemId = sys.id,
                        cover = cover,
                        addedAt = if (firstScan) 0 else now,
                        fanart = fanart,
                        sizeBytes = file.length(),
                        logo = logo,
                    )
                }
            }
        }
        val kept = result.count { old.containsKey(it.key) }
        val removed = oldGames.count { g -> systems.any { it.id == g.systemId } } - kept
        saveGames(result)
        return SyncResult(result, added, removed.coerceAtLeast(0), newSystems)
    }

    companion object {
        private val IGNORED_DIRS = setOf(
            "covers", "media", "images", "imgs", "boxart", "screenshots", "manuals",
            "videos", "saves", "states", "bios", "system", "fanart", "logos",
        )

        /** Folder yang dilewati saat scan seluruh perangkat. */
        private val DEEP_SKIP = setOf(
            "android", "dcim", "pictures", "movies", "music", "podcasts", "ringtones", "alarms",
            "notifications", "audiobooks", "recordings", "lost.dir", "cheats", "textures", "plugins",
            "ppsspp_state", "savedata", "shaders", "cache",
        )
        private val DEEP_EXTS = setOf(
            "nes", "sfc", "smc", "gba", "gb", "gbc", "n64", "z64", "v64", "nds", "3ds", "cci", "cia",
            "nsp", "xci", "cso", "iso", "rvz", "wbfs", "gcz", "md", "gen", "smd", "gdi", "cdi", "pbp",
        )

        /** Tebak konsol dari ekstensi (dan isi header untuk .iso). */
        fun consoleForFile(f: File): String? = when (f.extension.lowercase()) {
            "nes" -> "nes"
            "sfc", "smc" -> "snes"
            "gba" -> "gba"
            "gb", "gbc" -> "gb"
            "n64", "z64", "v64" -> "n64"
            "nds" -> "nds"
            "3ds", "cci", "cia" -> "3ds"
            "nsp", "xci" -> "switch"
            "cso", "pbp" -> "psp"
            "rvz", "wbfs", "gcz" -> "gc"
            "md", "gen", "smd" -> "md"
            "gdi", "cdi" -> "dc"
            "iso" -> isoConsole(f)
            else -> null
        }

        /** Baca header ISO: GameCube/Wii punya "magic number", PSP/PS2 tertulis di volume descriptor. */
        private fun isoConsole(f: File): String? = runCatching {
            java.io.RandomAccessFile(f, "r").use { raf ->
                val head = ByteArray(0x20)
                raf.readFully(head)
                fun u32(o: Int) = ((head[o].toInt() and 0xFF) shl 24) or ((head[o + 1].toInt() and 0xFF) shl 16) or
                    ((head[o + 2].toInt() and 0xFF) shl 8) or (head[o + 3].toInt() and 0xFF)
                if (u32(0x1C) == 0xC2339F3D.toInt() || u32(0x18) == 0x5D1C9EA3) return@use "gc"
                if (raf.length() < 0x8028) return@use null
                val pvd = ByteArray(40)
                raf.seek(0x8000)
                raf.readFully(pvd)
                val text = String(pvd, Charsets.US_ASCII)
                when {
                    !text.contains("CD001") -> null
                    text.contains("PSP GAME") -> "psp"
                    text.contains("PLAYSTATION") -> if (raf.length() > 800L * 1024 * 1024) "ps2" else "ps1"
                    else -> null
                }
            }
        }.getOrNull()

        /** Folder gambar, relatif ke folder ROM. "" = di sebelah file ROM. */
        private val COVER_DIRS = listOf("covers", "Imgs", "imgs", "images", "media/covers", "media/box2dfront", "")
        private val FANART_DIRS = listOf("fanart", "media/fanart", "heroes")
        private val LOGO_DIRS = listOf("logos", "media/marquees", "media/wheel")

        fun scanFolder(root: File, extensions: List<String>): List<File> {
            val exts = extensions.map { it.trim().trimStart('.').lowercase() }
                .filter { it.isNotEmpty() }.toSet()
            if (exts.isEmpty() || !root.isDirectory) return emptyList()

            val files = root.walkTopDown()
                .maxDepth(4)
                .onEnter { d -> d == root || (!d.name.startsWith(".") && d.name.lowercase() !in IGNORED_DIRS) }
                .filter { it.isFile && !it.name.startsWith(".") && it.extension.lowercase() in exts }
                .toList()

            // Jangan dobel: .bin/.img yang punya .cue, dan file disc yang sudah ada di .m3u
            val dirsWithCue = files.filter { it.extension.equals("cue", true) }
                .mapNotNull { it.parentFile?.absolutePath }.toSet()
            val inM3u = files.filter { it.extension.equals("m3u", true) }.flatMap { m3u ->
                runCatching {
                    m3u.readLines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }
                        .map { File(m3u.parentFile, it).absolutePath }
                }.getOrDefault(emptyList())
            }.toSet()

            return files.filter { f ->
                val isTrack = f.extension.lowercase() in setOf("bin", "img") &&
                    f.parentFile?.absolutePath in dirsWithCue
                !isTrack && f.absolutePath !in inM3u
            }.sortedBy { it.name.lowercase() }
        }

        /** Cari gambar <nama-rom>.png/.jpg/.webp di folder-folder art. */
        fun findArt(rom: File, root: File, subdirs: List<String>): String? {
            val base = rom.nameWithoutExtension
            val dirs = subdirs.flatMap { sub ->
                if (sub.isEmpty()) listOfNotNull(rom.parentFile)
                else listOfNotNull(rom.parentFile?.let { File(it, sub) }, File(root, sub))
            }.distinctBy { it.absolutePath }
            for (d in dirs) {
                if (!d.isDirectory) continue
                for (e in listOf("png", "jpg", "jpeg", "webp")) {
                    val c = File(d, "$base.$e")
                    if (c.isFile) return c.absolutePath
                }
            }
            return null
        }

        /** "Tekken 6 (USA) [v1.1]" -> "Tekken 6" */
        fun cleanTitle(name: String): String =
            name.replace(Regex("\\s*[(\\[][^)\\]]*[)\\]]"), "")
                .replace('_', ' ')
                .trim()
                .ifEmpty { name }

        /** Semua penyimpanan: memori internal + SD card. */
        fun storageRoots(ctx: Context): List<File> {
            val sm = ctx.getSystemService(StorageManager::class.java)
            val vols = runCatching { sm.storageVolumes.mapNotNull { it.directory } }.getOrDefault(emptyList())
            return (listOf(Environment.getExternalStorageDirectory()) + vols).distinctBy { it.absolutePath }
        }

        /** Folder induk ROM: <penyimpanan>/Roms, /ROMs, /roms, atau /Emulation/roms. */
        fun romRoots(ctx: Context): List<File> = storageRoots(ctx).flatMap { v ->
            v.listFiles()?.filter { it.isDirectory && it.name.lowercase() in setOf("roms", "rom") }.orEmpty() +
                listOfNotNull(File(v, "Emulation/roms").takeIf { it.isDirectory })
        }.distinctBy { it.absolutePath.lowercase() }

        /** Saran folder untuk konsol tertentu, misal SD/Roms/PSP. */
        fun suggestPath(ctx: Context, p: SystemPreset): String? =
            romRoots(ctx).flatMap { it.listFiles()?.toList().orEmpty() }
                .firstOrNull { it.isDirectory && SystemPresets.forFolder(it.name)?.key == p.key }
                ?.absolutePath

        /** Ubah hasil folder picker (content://...tree/primary:ROMs/PSP) jadi path biasa. */
        fun treeUriToPath(uri: Uri): String? = runCatching {
            val docId = DocumentsContract.getTreeDocumentId(uri)
            val parts = docId.split(":", limit = 2)
            val volume = parts[0]
            val rel = parts.getOrElse(1) { "" }
            val base = if (volume.equals("primary", ignoreCase = true))
                Environment.getExternalStorageDirectory().absolutePath
            else "/storage/$volume"
            if (rel.isEmpty()) base else "$base/$rel"
        }.getOrNull()

        private fun readArray(f: File): List<JSONObject> {
            if (!f.isFile) return emptyList()
            return runCatching {
                val arr = JSONArray(f.readText())
                (0 until arr.length()).map { arr.getJSONObject(it) }
            }.getOrDefault(emptyList())
        }

        private fun writeAtomic(f: File, text: String) {
            val tmp = File(f.parentFile, f.name + ".tmp")
            tmp.writeText(text)
            if (!tmp.renameTo(f)) {
                f.writeText(text)
                tmp.delete()
            }
        }

        private fun JSONArray?.toStringList(): List<String> =
            if (this == null) emptyList() else (0 until length()).map { getString(it) }

        private fun JSONObject.optStringOrNull(key: String): String? =
            if (isNull(key)) null else optString(key).ifEmpty { null }
    }
}
