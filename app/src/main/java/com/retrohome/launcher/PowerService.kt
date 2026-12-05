package com.retrohome.launcher

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/** What the power button in the side menu should do. Labels are the system power menu's buttons. */
enum class PowerAction(val labels: List<String>) {
    /** Screen off / sleep, like a short press of the power key (no system menu involved). */
    SLEEP(emptyList()),
    SHUTDOWN(listOf("Power off", "Shut down", "Shutdown", "Turn off", "Matikan", "Matikan daya")),
    RESTART(listOf("Restart", "Reboot", "Mulai ulang", "Mulai Ulang")),
}

/**
 * "R6DECK Power" accessibility service.
 *
 * Android doesn't let a normal app put the device to sleep, shut it down or restart it. An
 * accessibility service can: sleep is the system "lock screen" action (screen off, like a short
 * press of the power key); for power off / restart it opens the system power menu (the one you
 * get by holding the power key) and presses "Power off" or "Restart" in it for you. If the button
 * can't be found (another language, a different menu), the menu simply stays open to choose.
 *
 * It only looks at the system UI's windows, and only right after you pressed the power button.
 * You switch it on once in Settings → Accessibility → R6DECK Power.
 */
class PowerService : AccessibilityService() {
    private val handler = Handler(Looper.getMainLooper())
    private var want: PowerAction? = null
    private var until = 0L

    override fun onServiceConnected() {
        instance = this
    }

    override fun onUnbind(intent: Intent?): Boolean {
        if (instance === this) instance = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    override fun onInterrupt() = Unit

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (want != null) tryClick()
    }

    // ---------- Controller style (XBox / Retro) ----------
    // Only the system UI may switch the RP6's controller (it changes a protected system setting),
    // through its Quick Settings tile. So: open Quick Settings, press "Controller style" until it
    // shows the wanted style (it goes XBox → Retro → Disconnect → XBox), close Quick Settings.

    private var styleTarget = -1
    private var styleUntil = 0L
    private var styleClickAt = 0L
    private var styleLabelAtClick: String? = null
    private var styleOpened = false
    private var styleDone: ((Boolean) -> Unit)? = null

    private fun styleMode() = runCatching { Settings.System.getInt(contentResolver, KEY_STYLE) }.getOrDefault(0)

    private fun startStyle(target: Int, done: (Boolean) -> Unit) {
        styleDone?.invoke(false)
        styleDone = done
        styleTarget = target
        styleUntil = SystemClock.uptimeMillis() + 15_000
        styleClickAt = 0L
        styleLabelAtClick = null
        if (styleMode() == target) { finishStyle(true); return }
        styleOpened = performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)
        stylePoll()
    }

    /**
     * Presses go by what the tile *shows* (it changes the moment it's pressed), not by the setting:
     * the system needs a few seconds to rebuild the controller, especially through "Disconnect",
     * and pressing again in that time would go one style too far.
     */
    private fun stylePoll() {
        handler.postDelayed({
            if (styleTarget < 0) return@postDelayed
            val now = SystemClock.uptimeMillis()
            val tile = findStyleTile()
            val label = tile?.let { tileState(it) }
            val wanted = STYLE_LABELS[styleTarget]
            when {
                // Done once the system really switched
                styleMode() == styleTarget -> { finishStyle(true); return@postDelayed }
                now > styleUntil -> { finishStyle(label.equals(wanted, ignoreCase = true)); return@postDelayed }
                tile == null -> Unit // Quick Settings still opening
                label.equals(wanted, ignoreCase = true) -> Unit // pressed far enough: wait for the system
                // One press at a time: the next only once the tile moved on (or clearly ignored it)
                styleClickAt == 0L || label != styleLabelAtClick || now - styleClickAt > 6000 -> {
                    if (click(tile)) { styleClickAt = now; styleLabelAtClick = label }
                }
            }
            stylePoll()
        }, 150)
    }

    /** The "Controller style" tile in Quick Settings (its clickable box), or null. */
    private fun findStyleTile(): AccessibilityNodeInfo? {
        val roots = runCatching { windows.mapNotNull { it.root } }.getOrDefault(emptyList()) + listOfNotNull(rootInActiveWindow)
        for (root in roots) {
            for (node in root.findAccessibilityNodeInfosByText(STYLE_TILE).orEmpty()) {
                val text = (node.text ?: node.contentDescription)?.toString()?.trim() ?: continue
                if (!text.startsWith(STYLE_TILE, ignoreCase = true)) continue
                var box: AccessibilityNodeInfo? = node
                while (box != null && !box.isClickable) box = box.parent
                if (box != null) return box
            }
        }
        return null
    }

    /** The style the tile shows now ("XBox", "Retro", "Disconnect"), read from its texts. */
    private fun tileState(tile: AccessibilityNodeInfo): String? {
        val texts = mutableListOf<String>()
        fun walk(n: AccessibilityNodeInfo?, depth: Int) {
            if (n == null || depth > 4) return
            n.text?.toString()?.let { texts += it }
            n.contentDescription?.toString()?.let { texts += it }
            for (i in 0 until n.childCount) walk(n.getChild(i), depth + 1)
        }
        walk(tile, 0)
        val all = texts.joinToString(" ")
        return STYLE_LABELS.firstOrNull { all.contains(it, ignoreCase = true) }
    }

    private fun click(node: AccessibilityNodeInfo) = node.performAction(AccessibilityNodeInfo.ACTION_CLICK)

    private fun finishStyle(ok: Boolean) {
        styleTarget = -1
        if (styleOpened) {
            styleOpened = false
            // Let the tile finish its own change, then put Quick Settings away
            handler.postDelayed({
                if (android.os.Build.VERSION.SDK_INT >= 31) performGlobalAction(GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE)
                else performGlobalAction(GLOBAL_ACTION_BACK)
            }, 250)
        }
        val d = styleDone
        styleDone = null
        d?.invoke(ok)
    }

    // ---------- Close all apps: Recents → "Clear all" ----------
    // A normal app can only stop processes Android already considers idle. Closing every app for
    // real (like the Clear all button) needs Recents itself: open it, press Clear all, back home.

    private var clearDone: ((Boolean) -> Unit)? = null
    private var clearUntil = 0L
    private var clearLastScroll = 0L
    private var clearScrolls = 0

    private fun startClear(done: (Boolean) -> Unit) {
        clearDone?.invoke(false)
        clearDone = done
        clearUntil = SystemClock.uptimeMillis() + 4500
        clearLastScroll = 0L
        clearScrolls = 0
        if (!performGlobalAction(GLOBAL_ACTION_RECENTS)) { finishClear(false); return }
        clearPoll(350)
    }

    private fun roots(): List<AccessibilityNodeInfo> =
        runCatching { windows.mapNotNull { it.root } }.getOrDefault(emptyList()) + listOfNotNull(rootInActiveWindow)

    private fun clearPoll(delay: Long = 150) {
        handler.postDelayed({
            if (clearDone == null) return@postDelayed
            val now = SystemClock.uptimeMillis()
            val roots = roots()
            val button = findClearAll(roots)
            when {
                button != null -> {
                    // Recents animates the cards away and goes home by itself; make sure it does
                    val ok = button.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                    handler.postDelayed({ performGlobalAction(GLOBAL_ACTION_HOME) }, 900)
                    finishClear(ok, after = 950)
                    return@postDelayed
                }
                roots.any { r -> EMPTY_LABELS.any { r.findAccessibilityNodeInfosByText(it).orEmpty().isNotEmpty() } } -> {
                    // Nothing open: nothing to clear
                    performGlobalAction(GLOBAL_ACTION_HOME)
                    finishClear(true, after = 300)
                    return@postDelayed
                }
                now > clearUntil -> {
                    performGlobalAction(GLOBAL_ACTION_HOME)
                    finishClear(false, after = 300)
                    return@postDelayed
                }
                // Clear all sits at the end of the cards: scroll towards it now and then
                now - clearLastScroll > 380 && clearScrolls < 8 -> {
                    val list = roots.firstNotNullOfOrNull { findScrollable(it) }
                    if (list != null) {
                        list.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
                        clearLastScroll = now
                        clearScrolls++
                    }
                }
            }
            clearPoll()
        }, delay)
    }

    private fun findClearAll(roots: List<AccessibilityNodeInfo>): AccessibilityNodeInfo? {
        for (root in roots) {
            val byId = root.findAccessibilityNodeInfosByViewId("com.android.launcher3:id/clear_all").orEmpty()
            val byText = CLEAR_LABELS.flatMap { label ->
                root.findAccessibilityNodeInfosByText(label).orEmpty().filter {
                    (it.text ?: it.contentDescription)?.toString()?.trim().equals(label, ignoreCase = true)
                }
            }
            for (node in byId + byText) {
                var target: AccessibilityNodeInfo? = node
                while (target != null && !target.isClickable) target = target.parent
                if (target != null) return target
            }
        }
        return null
    }

    private fun findScrollable(n: AccessibilityNodeInfo?, depth: Int = 0): AccessibilityNodeInfo? {
        if (n == null || depth > 8) return null
        if (n.isScrollable && n.packageName?.toString() == "com.android.launcher3") return n
        for (i in 0 until n.childCount) findScrollable(n.getChild(i), depth + 1)?.let { return it }
        return null
    }

    private fun finishClear(ok: Boolean, after: Long = 0) {
        val d = clearDone ?: return
        clearDone = null
        handler.postDelayed({ d(ok) }, after)
    }

    private fun start(action: PowerAction) {
        if (action == PowerAction.SLEEP) {
            performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
            return
        }
        want = action
        until = SystemClock.uptimeMillis() + 3500
        performGlobalAction(GLOBAL_ACTION_POWER_DIALOG)
        poll()
    }

    private fun poll() {
        handler.postDelayed({
            if (want == null) return@postDelayed
            // Not found in time: leave the system power menu open, the user picks there
            if (SystemClock.uptimeMillis() > until) { want = null; return@postDelayed }
            if (!tryClick()) poll()
        }, 150)
    }

    private fun tryClick(): Boolean {
        val action = want ?: return false
        val roots = runCatching { windows.mapNotNull { it.root } }.getOrDefault(emptyList()) + listOfNotNull(rootInActiveWindow)
        for (root in roots) {
            for (label in action.labels) {
                for (node in root.findAccessibilityNodeInfosByText(label).orEmpty()) {
                    val text = (node.text ?: node.contentDescription)?.toString()?.trim() ?: continue
                    if (!text.equals(label, ignoreCase = true)) continue
                    var target: AccessibilityNodeInfo? = node
                    while (target != null && !target.isClickable) target = target.parent
                    if (target != null && target.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                        want = null
                        return true
                    }
                }
            }
        }
        return false
    }

    companion object {
        @Volatile private var instance: PowerService? = null

        /** Retroid's Controller style: 0 = XBox, 1 = Retro, 2 = Disconnect (built-in controls off). */
        const val KEY_STYLE = "temp_abxy_layout_mode"
        private const val STYLE_TILE = "Controller style"
        /** What the tile shows for each style, in the order it cycles through them. */
        private val STYLE_LABELS = listOf("XBox", "Retro", "Disconnect")

        /**
         * Switch the RP6's Controller style (0 XBox, 1 Retro) through its Quick Settings tile.
         * [done] runs on the main thread with true once the style is set. False when the service isn't running.
         */
        fun setControllerStyle(target: Int, done: (Boolean) -> Unit): Boolean {
            val s = instance ?: return false
            s.handler.post { s.startStyle(target, done) }
            return true
        }

        private fun component(ctx: Context) = "${ctx.packageName}/${PowerService::class.java.name}"

        /** Switched on in Settings → Accessibility (the system connects it a moment later). */
        fun isEnabled(ctx: Context): Boolean {
            if (instance != null) return true
            val list = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
            val full = component(ctx)
            val short = "${ctx.packageName}/.${PowerService::class.java.simpleName}"
            return list.split(':').any { it.equals(full, true) || it.equals(short, true) }
        }

        /** The Recents "Clear all" button, and what Recents says when nothing is open. */
        private val CLEAR_LABELS = listOf("Clear all", "Clear All", "Hapus semua", "Tutup semua", "Bersihkan semua")
        private val EMPTY_LABELS = listOf("No recent items", "Tidak ada item terbaru")

        /**
         * Closes every app like Recents → Clear all, then back home. [done] gets true when Clear all
         * was pressed (or nothing was open). False right away when the service isn't running.
         */
        fun closeAllApps(done: (Boolean) -> Unit): Boolean {
            val s = instance ?: return false
            s.handler.post { s.startClear(done) }
            return true
        }

        /** Opens the system power menu and presses [action] in it. False when the service isn't running. */
        fun run(action: PowerAction): Boolean {
            val s = instance ?: return false
            s.handler.post { s.start(action) }
            return true
        }

        /** Accessibility settings, where "R6DECK Power" is switched on. */
        fun openSettings(ctx: Context) {
            runCatching {
                ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
    }
}
