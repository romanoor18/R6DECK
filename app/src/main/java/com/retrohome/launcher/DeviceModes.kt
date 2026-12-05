package com.retrohome.launcher

import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

/** Retroid Pocket performance modes (Settings.System "performance_mode" = ordinal). */
enum class PerfMode(val label: String, val short: String, val accent: Color, val secondary: Color) {
    STANDARD("Standard", "Standard", Color(0xFF4DA3FF), Color(0xFF6C5CE7)),
    PERFORMANCE("Performance", "Performance", Color(0xFFFF4D6D), Color(0xFF7C4DFF)),
    HIGH("High Performance", "High", Color(0xFFFF7A1A), Color(0xFFE8364F));

    /** Standard → Performance → High → Standard, like Retroid's own Quick Settings tile. */
    fun next(): PerfMode = entries[(ordinal + 1) % entries.size]

    /** App-list entry (activity-alias in the manifest) whose icon background has this mode's colour. */
    val iconAlias: String get() = when (this) {
        STANDARD -> "IconStandard"; PERFORMANCE -> "IconPerformance"; HIGH -> "IconHigh"
    }
}

/**
 * Shows the RetroHome icon in the current mode's colour wherever apps are listed: switches on the
 * matching app-list entry and switches the others off (the new one first, so the app never
 * disappears from the list). Only app-list entries change; Home stays on MainActivity, so the
 * default-home choice is never touched. Does nothing when the right one is already on.
 */
fun applyModeIcon(ctx: Context, mode: PerfMode) = runCatching {
    val pm = ctx.packageManager
    val base = MainActivity::class.java.name.substringBeforeLast('.')
    fun cn(alias: String) = android.content.ComponentName(ctx.packageName, "$base.$alias")
    fun isOn(alias: String) = when (pm.getComponentEnabledSetting(cn(alias))) {
        android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
        android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> alias == PerfMode.STANDARD.iconAlias
        else -> false
    }
    val flags = android.content.pm.PackageManager.DONT_KILL_APP
    if (!isOn(mode.iconAlias)) {
        pm.setComponentEnabledSetting(cn(mode.iconAlias), android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED, flags)
    }
    PerfMode.entries.filter { it != mode && isOn(it.iconAlias) }.forEach {
        pm.setComponentEnabledSetting(cn(it.iconAlias), android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED, flags)
    }
}

private const val HELPER_AUTHORITY = "com.retrohome.perfhelper"

/** Result of a mode switch. */
sealed interface ModeResult {
    data object Ok : ModeResult
    data object NoHelper : ModeResult
    data class Failed(val reason: String) : ModeResult
}

/**
 * Switches the Retroid performance mode through the RetroHome Perf Helper (companion app).
 * Retroid's SystemUI applies the new mode immediately, like its Quick Settings tile.
 */
suspend fun setPerfMode(ctx: Context, mode: PerfMode): ModeResult =
    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        if (!perfHelperInstalled(ctx)) return@withContext ModeResult.NoHelper
        var last: ModeResult = ModeResult.Failed("no answer")
        // Retry once: right after the helper is installed its provider can need a moment to start
        repeat(2) { attempt ->
            if (attempt > 0) kotlinx.coroutines.delay(350)
            last = try {
                val r = ctx.contentResolver.call(
                    android.net.Uri.parse("content://$HELPER_AUTHORITY"), "setMode", null,
                    android.os.Bundle().apply { putInt("mode", mode.ordinal) },
                )
                when {
                    r == null -> ModeResult.Failed("no answer")
                    r.getBoolean("ok") -> return@withContext ModeResult.Ok
                    else -> return@withContext ModeResult.Failed(r.getString("error") ?: "unknown")
                }
            } catch (e: Exception) {
                ModeResult.Failed(e.message ?: e.javaClass.simpleName)
            }
        }
        last
    }

/** True when the Perf Helper is installed (so the mode button can switch directly). */
fun perfHelperInstalled(ctx: Context): Boolean =
    ctx.packageManager.resolveContentProvider(HELPER_AUTHORITY, 0) != null

/** The mode currently shown in the UI (Device card label). */
var currentPerfMode by mutableStateOf<PerfMode?>(null)

private fun readPerfMode(ctx: Context): PerfMode? = runCatching {
    when (val v = Settings.System.getInt(ctx.contentResolver, "performance_mode")) {
        0 -> PerfMode.STANDARD
        1 -> PerfMode.PERFORMANCE
        else -> if (v >= 2) PerfMode.HIGH else PerfMode.STANDARD
    }
}.getOrNull()

private fun readAirplane(ctx: Context): Boolean =
    Settings.Global.getInt(ctx.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) == 1

/** Watches a system setting and re-reads it whenever it changes (no polling). */
@Composable
internal fun <T> watchSetting(uri: android.net.Uri, read: (Context) -> T): T {
    val ctx = LocalContext.current
    val s by produceState(read(ctx), uri) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { value = read(ctx) }
        }
        ctx.contentResolver.registerContentObserver(uri, false, observer)
        value = read(ctx)
        awaitDispose { ctx.contentResolver.unregisterContentObserver(observer) }
    }
    return s
}

/** Retroid performance mode, updated live when you switch it in Quick Settings. */
@Composable
fun rememberPerfMode(): PerfMode? =
    watchSetting(Settings.System.getUriFor("performance_mode"), ::readPerfMode)

/**
 * Opens the system Quick Settings panel, where Retroid's "Performance mode" tile lives.
 * Fallback for when the Perf Helper isn't installed.
 */
fun openQuickSettings(ctx: Context): Boolean = runCatching {
    val sb = ctx.getSystemService("statusbar")
    Class.forName("android.app.StatusBarManager").getMethod("expandSettingsPanel").invoke(sb)
    true
}.getOrDefault(false)

/** Airplane mode on/off, updated live. */
@Composable
fun rememberAirplaneMode(): Boolean =
    watchSetting(Settings.Global.getUriFor(Settings.Global.AIRPLANE_MODE_ON), ::readAirplane)
