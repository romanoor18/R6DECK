package com.retrohome.launcher

import android.app.ActivityManager
import android.content.Context
import android.content.pm.ApplicationInfo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Memory cleaner: closes apps running in the background to free RAM before playing. */
object MemoryCleaner {
    private fun info(ctx: Context): ActivityManager.MemoryInfo {
        val am = ctx.getSystemService(ActivityManager::class.java)
        return ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
    }

    /** RAM in use, 0..1. */
    fun usage(ctx: Context): Float = info(ctx).let { 1f - it.availMem.toFloat() / it.totalMem }

    /** Never touched: this launcher, its helper, the keyboard and the system's own core. */
    private val KEEP = setOf("android", "com.android.systemui", "com.android.phone", "com.android.launcher3", "com.retrohome.perfhelper")

    /**
     * Stop the background processes of every app you can open (also preinstalled ones like Chrome
     * or YouTube) and every app you installed — not this launcher, its helper or the keyboard.
     * Android only stops what is really idle in the background, so nothing on screen is affected.
     */
    suspend fun stopBackground(ctx: Context) = withContext(Dispatchers.IO) {
        val am = ctx.getSystemService(ActivityManager::class.java)
        val pm = ctx.packageManager
        val ime = android.provider.Settings.Secure.getString(ctx.contentResolver, android.provider.Settings.Secure.DEFAULT_INPUT_METHOD)
            ?.substringBefore('/')
        pm.getInstalledApplications(0)
            .filter {
                it.packageName != ctx.packageName && it.packageName !in KEEP && it.packageName != ime &&
                    (it.flags and ApplicationInfo.FLAG_SYSTEM == 0 || pm.getLaunchIntentForPackage(it.packageName) != null)
            }
            .forEach { runCatching { am.killBackgroundProcesses(it.packageName) } }
    }

    /** Free RAM now (bytes). */
    fun available(ctx: Context): Long = info(ctx).availMem

    /**
     * Stops background processes and waits for the memory to come back.
     * @return bytes of RAM freed.
     */
    suspend fun clean(ctx: Context): Long {
        val before = available(ctx)
        stopBackground(ctx)
        delay(1200) // give the system a moment to reclaim memory
        return (available(ctx) - before).coerceAtLeast(0)
    }
}

/** RAM usage, refreshed every few seconds. */
@Composable
fun rememberMemoryUsage(refreshKey: Any? = Unit): Float {
    val ctx = LocalContext.current
    val v by pollWhileVisible(0f, refreshKey, 4000) { withContext(Dispatchers.IO) { MemoryCleaner.usage(ctx) } }
    return v
}
