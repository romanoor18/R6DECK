package com.retrohome.launcher

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import androidx.core.content.FileProvider
import java.io.File

enum class LaunchStyle {
    /** ACTION_VIEW + data = URI file ROM (PPSSPP, Lime3DS) */
    VIEW_FILE,
    /** Path ROM dikirim lewat extra (NetherSX2, DuckStation, Dolphin) */
    EXTRA_PATH,
    /** Format khusus RetroArch (ROM + core) */
    RETROARCH,
    /** Aplikasi apa saja yang bisa membuka file */
    GENERIC,
}

data class EmulatorProfile(
    val id: String,
    val label: String,
    val packages: List<String>,
    val activity: String?,
    val style: LaunchStyle,
    val action: String = Intent.ACTION_VIEW,
    val extraKey: String? = null,
    val preferContentUri: Boolean = false,
)

object Emulators {
    val all = listOf(
        EmulatorProfile(
            "ppsspp", "PPSSPP",
            listOf("org.ppsspp.ppssppgold", "org.ppsspp.ppsspp"),
            "org.ppsspp.ppsspp.PpssppActivity", LaunchStyle.VIEW_FILE,
        ),
        EmulatorProfile(
            "retroarch", "RetroArch",
            listOf("com.retroarch.aarch64", "com.retroarch"),
            "com.retroarch.browser.retroactivity.RetroActivityFuture", LaunchStyle.RETROARCH,
            action = Intent.ACTION_MAIN,
        ),
        EmulatorProfile(
            "nethersx2", "NetherSX2 / AetherSX2",
            listOf("xyz.aethersx2.android"),
            "xyz.aethersx2.android.EmulationActivity", LaunchStyle.EXTRA_PATH,
            action = Intent.ACTION_MAIN, extraKey = "bootPath",
        ),
        EmulatorProfile(
            "duckstation", "DuckStation",
            listOf("com.github.stenzek.duckstation"),
            "com.github.stenzek.duckstation.EmulationActivity", LaunchStyle.EXTRA_PATH,
            action = Intent.ACTION_MAIN, extraKey = "bootPath",
        ),
        EmulatorProfile(
            "dolphin", "Dolphin",
            listOf("org.dolphinemu.dolphinemu", "org.dolphinemu.mmjr"),
            "org.dolphinemu.dolphinemu.ui.main.MainActivity", LaunchStyle.EXTRA_PATH,
            extraKey = "AutoStartFile",
        ),
        EmulatorProfile(
            "lime3ds", "Lime3DS",
            listOf("io.github.lime3ds.android"),
            "io.github.lime3ds.android.activities.EmulationActivity", LaunchStyle.VIEW_FILE,
            preferContentUri = true,
        ),
        EmulatorProfile("generic", "Other app (choose)", emptyList(), null, LaunchStyle.GENERIC),
    )

    fun byId(id: String): EmulatorProfile = all.firstOrNull { it.id == id } ?: all.last()

    fun isInstalled(ctx: Context, pkg: String): Boolean =
        runCatching { ctx.packageManager.getPackageInfo(pkg, 0); true }.getOrDefault(false)

    fun installedPackage(ctx: Context, p: EmulatorProfile): String? =
        p.packages.firstOrNull { isInstalled(ctx, it) }

    fun appLabel(ctx: Context, pkg: String?): String? = pkg?.let {
        runCatching {
            val pm = ctx.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(it, 0)).toString()
        }.getOrNull()
    }

    fun displayName(ctx: Context, sys: SystemConfig): String {
        val p = byId(sys.emulatorId)
        return if (p.style == LaunchStyle.GENERIC) appLabel(ctx, sys.packageName) ?: "?"
        else if (p.style == LaunchStyle.RETROARCH) "RetroArch · ${sys.retroarchCore ?: "?"}"
        else p.label
    }

    /** Buka game di emulatornya. Melempar exception berisi pesan yang bisa ditampilkan ke user. */
    fun launch(ctx: Context, sys: SystemConfig, game: Game) {
        val profile = byId(sys.emulatorId)
        val file = File(game.path)
        if (!file.exists()) error("ROM file not found. Press Sync.")

        val pkg = when {
            profile.style == LaunchStyle.GENERIC ->
                sys.packageName?.takeIf { isInstalled(ctx, it) }
                    ?: error("No emulator app chosen for ${sys.name} (or not installed)")
            sys.packageName != null && isInstalled(ctx, sys.packageName) -> sys.packageName
            else -> installedPackage(ctx, profile) ?: error("${profile.label} is not installed")
        }

        val intent = when (profile.style) {
            LaunchStyle.VIEW_FILE -> Intent(profile.action).apply {
                setClassName(pkg, profile.activity!!)
                data = romUri(ctx, file, sys.useContentUri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }

            LaunchStyle.EXTRA_PATH -> Intent(profile.action).apply {
                setClassName(pkg, profile.activity!!)
                putExtra(profile.extraKey, file.absolutePath)
            }

            LaunchStyle.RETROARCH -> retroArchIntent(ctx, pkg, profile, sys, file)

            LaunchStyle.GENERIC -> genericIntent(ctx, pkg, file, sys.useContentUri)
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        ctx.startActivity(intent)
    }

    private fun romUri(ctx: Context, file: File, content: Boolean): Uri =
        if (content) FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", file)
        else Uri.fromFile(file)

    private fun retroArchIntent(
        ctx: Context, pkg: String, profile: EmulatorProfile, sys: SystemConfig, file: File,
    ): Intent {
        val core = sys.retroarchCore?.trim()?.takeIf { it.isNotEmpty() }
            ?: error("RetroArch core for ${sys.name} is not set")
        val coreFile = if (core.endsWith(".so")) core else "${core}_libretro_android.so"
        val sd = Environment.getExternalStorageDirectory().absolutePath
        return Intent(profile.action).apply {
            setClassName(pkg, profile.activity!!)
            putExtra("ROM", file.absolutePath)
            putExtra("LIBRETRO", "/data/data/$pkg/cores/$coreFile")
            putExtra("CONFIGFILE", "$sd/Android/data/$pkg/files/retroarch.cfg")
            putExtra("IME", "com.android.inputmethod.latin/.LatinIME")
            putExtra("DATADIR", "/data/data/$pkg")
            putExtra("APK", ctx.packageManager.getApplicationInfo(pkg, 0).sourceDir)
            putExtra("SDCARD", sd)
            putExtra("EXTERNAL", "$sd/Android/data/$pkg/files")
            addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NO_HISTORY)
        }
    }

    /** Coba beberapa bentuk intent sampai ada yang diterima aplikasinya. */
    private fun genericIntent(ctx: Context, pkg: String, file: File, preferContent: Boolean): Intent {
        val pm = ctx.packageManager
        val fileUri = Uri.fromFile(file)
        val contentUri = runCatching {
            FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", file)
        }.getOrNull()
        val uris = (if (preferContent) listOf(contentUri, fileUri) else listOf(fileUri, contentUri)).filterNotNull()
        for (uri in uris) for (type in listOf(null, "application/octet-stream", "*/*")) {
            val i = Intent(Intent.ACTION_VIEW).apply {
                setPackage(pkg)
                if (type == null) data = uri else setDataAndType(uri, type)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            if (pm.queryIntentActivities(i, 0).isNotEmpty()) return i
        }
        error("${appLabel(ctx, pkg) ?: pkg} can't open this file directly")
    }
}

data class AppEntry(val label: String, val pkg: String, val isGame: Boolean = false)

fun launchableApps(ctx: Context): List<AppEntry> {
    val pm = ctx.packageManager
    val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    val emulatorPkgs = Emulators.all.flatMap { it.packages }.toSet()
    return pm.queryIntentActivities(i, 0)
        .map {
            val info = it.activityInfo.applicationInfo
            @Suppress("DEPRECATION")
            val game = info.category == android.content.pm.ApplicationInfo.CATEGORY_GAME ||
                (info.flags and android.content.pm.ApplicationInfo.FLAG_IS_GAME) != 0
            AppEntry(
                it.loadLabel(pm).toString(),
                it.activityInfo.packageName,
                isGame = game && it.activityInfo.packageName !in emulatorPkgs,
            )
        }
        .filter { it.pkg != ctx.packageName }
        .distinctBy { it.pkg }
        .sortedBy { it.label.lowercase() }
}
