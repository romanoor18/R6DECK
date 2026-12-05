package com.retrohome.launcher

/** One "system" = one ROM folder + the emulator used to open it. */
data class SystemConfig(
    val id: String,
    val presetKey: String,
    val name: String,
    val romPath: String,
    val extensions: List<String>,
    val emulatorId: String,
    /** Chosen emulator package (for "Other app", or when several versions exist). */
    val packageName: String?,
    /** RetroArch core name, e.g. "mgba" or "snes9x". */
    val retroarchCore: String?,
    /** Send the ROM as content:// instead of file:// (for emulators that need it). */
    val useContentUri: Boolean,
)

data class Game(
    val path: String,
    val title: String,
    val systemId: String,
    val cover: String?,
    /** 0 = present since the first scan (not marked NEW). */
    val addedAt: Long,
    val lastPlayed: Long = 0,
    val favorite: Boolean = false,
    /** Wide background image (optional): fanart/<name>.jpg or SteamGridDB hero. */
    val fanart: String? = null,
    val sizeBytes: Long = 0,
    val playCount: Int = 0,
    /** Transparent logo (SteamGridDB) shown instead of the title. */
    val logo: String? = null,
    /** Already looked up on SteamGridDB. */
    val artChecked: Boolean = false,
    /** Wide Steam-style capsule (SteamGridDB grid 920x430), used for the "last played" tile. */
    val wide: String? = null,
    /** Wide capsule already looked up (kept apart from [artChecked], which predates it). */
    val wideChecked: Boolean = false,
) {
    val key: String get() = "$systemId|$path"

    fun isNew(now: Long = System.currentTimeMillis()): Boolean =
        lastPlayed == 0L && addedAt > 0 && now - addedAt < NEW_WINDOW_MS

    companion object {
        const val NEW_WINDOW_MS = 7L * 24 * 60 * 60 * 1000
    }
}

data class SystemPreset(
    val key: String,
    val name: String,
    val short: String,
    val folder: String,
    val extensions: List<String>,
    /** Suggested emulators, first one = default. */
    val emulators: List<String>,
    val core: String? = null,
    val color: Long,
)

object SystemPresets {
    private val cart = listOf("zip", "7z")

    val all = listOf(
        SystemPreset("psp", "PlayStation Portable", "PSP", "psp",
            listOf("iso", "cso", "chd", "pbp"), listOf("ppsspp", "retroarch"), "ppsspp", 0xFF3D5AFE),
        SystemPreset("ps1", "PlayStation", "PS1", "psx",
            listOf("cue", "chd", "pbp", "m3u", "iso", "bin"), listOf("duckstation", "retroarch"), "swanstation", 0xFF757575),
        SystemPreset("ps2", "PlayStation 2", "PS2", "ps2",
            listOf("iso", "chd", "cso", "gz"), listOf("nethersx2"), null, 0xFF1A237E),
        SystemPreset("gc", "GameCube / Wii", "GC", "gc",
            listOf("iso", "gcm", "rvz", "wbfs", "ciso", "gcz", "wad"), listOf("dolphin"), null, 0xFF6A1B9A),
        SystemPreset("3ds", "Nintendo 3DS", "3DS", "3ds",
            listOf("3ds", "cci", "cxi", "cia", "3dsx"), listOf("lime3ds", "generic"), null, 0xFFC62828),
        SystemPreset("nds", "Nintendo DS", "NDS", "nds",
            listOf("nds") + cart, listOf("retroarch", "generic"), "melonds", 0xFF455A64),
        SystemPreset("switch", "Nintendo Switch", "NSW", "switch",
            listOf("nsp", "xci"), listOf("generic"), null, 0xFFE60012),
        SystemPreset("gba", "Game Boy Advance", "GBA", "gba",
            listOf("gba") + cart, listOf("retroarch"), "mgba", 0xFF5E35B1),
        SystemPreset("gb", "Game Boy / Color", "GB", "gb",
            listOf("gb", "gbc") + cart, listOf("retroarch"), "gambatte", 0xFF558B2F),
        SystemPreset("snes", "Super Nintendo", "SNES", "snes",
            listOf("sfc", "smc") + cart, listOf("retroarch"), "snes9x", 0xFF7B1FA2),
        SystemPreset("nes", "Nintendo (NES)", "NES", "nes",
            listOf("nes") + cart, listOf("retroarch"), "fceumm", 0xFFB71C1C),
        SystemPreset("n64", "Nintendo 64", "N64", "n64",
            listOf("n64", "z64", "v64") + cart, listOf("retroarch", "generic"), "mupen64plus_next", 0xFF2E7D32),
        SystemPreset("md", "Sega Genesis / MD", "MD", "megadrive",
            listOf("md", "gen", "smd", "bin") + cart, listOf("retroarch"), "genesis_plus_gx", 0xFF212121),
        SystemPreset("dc", "Sega Dreamcast", "DC", "dreamcast",
            listOf("gdi", "chd", "cdi"), listOf("retroarch", "generic"), "flycast", 0xFFEF6C00),
        SystemPreset("arcade", "Arcade", "ARC", "arcade",
            listOf("zip", "7z"), listOf("retroarch"), "fbneo", 0xFFF9A825),
        SystemPreset("custom", "Other (custom)", "ETC", "other",
            emptyList(), listOf("generic", "retroarch"), null, 0xFF00897B),
    )

    fun byKey(key: String) = all.firstOrNull { it.key == key } ?: all.last()

    /** Folder names recognised per console (ES-DE / Daijisho / Retroid style). Lowercase. */
    private val aliases = mapOf(
        "psp" to listOf("psp"),
        "ps1" to listOf("psx", "ps1", "ps", "playstation"),
        "ps2" to listOf("ps2", "playstation2"),
        "gc" to listOf("gc", "gamecube", "ngc", "wii"),
        "3ds" to listOf("3ds", "n3ds"),
        "nds" to listOf("nds", "ds"),
        "switch" to listOf("switch", "nsw"),
        "gba" to listOf("gba"),
        "gb" to listOf("gb", "gbc"),
        "snes" to listOf("snes", "sfc", "superfamicom"),
        "nes" to listOf("nes", "fc", "famicom"),
        "n64" to listOf("n64"),
        "md" to listOf("megadrive", "genesis", "md"),
        "dc" to listOf("dreamcast", "dc"),
        "arcade" to listOf("arcade", "fbneo", "mame", "cps1", "cps2", "cps3", "neogeo"),
    )

    fun forFolder(name: String): SystemPreset? {
        val n = name.trim().lowercase()
        val key = aliases.entries.firstOrNull { n in it.value }?.key ?: return null
        return byKey(key)
    }
}

/**
 * Width / height of the real retail box for each console (US releases), so tiles and posters
 * have the same shape as the physical game box.
 */
fun boxAspect(presetKey: String?): Float = when (presetKey) {
    "psp" -> 0.58f          // UMD case
    "ps1", "dc" -> 1.0f     // CD jewel case
    "ps2", "gc", "md" -> 0.71f
    "3ds", "nds" -> 0.9f
    "switch" -> 0.62f
    "gba", "gb" -> 1.0f
    "snes", "n64" -> 1.39f  // landscape US boxes
    "nes" -> 0.72f
    else -> 0.75f
}

/** Common RetroArch cores, for quick picks. */
val RETROARCH_CORES = listOf(
    "mgba", "gambatte", "gearboy", "snes9x", "bsnes", "fceumm", "nestopia",
    "mupen64plus_next", "parallel_n64", "genesis_plus_gx", "picodrive",
    "swanstation", "pcsx_rearmed", "mednafen_psx_hw", "melonds", "desmume",
    "fbneo", "mame2003_plus", "flycast", "ppsspp", "mednafen_pce_fast", "stella",
)
