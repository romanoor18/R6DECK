package com.retrohome.launcher

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.os.SystemClock

/**
 * PS5-style UI sounds (the user's own sound pack, converted to small mono WAVs in res/raw).
 * SoundPool keeps them decoded in memory, so they play instantly with no lag on the D-pad.
 *
 * Rules that keep it pleasant instead of noisy:
 * - D-pad: a tick only when the focus really moved (silent at the end of a row)
 * - one sound per button press: a specific sound (launch, menu, back…) wins over the generic "select"
 * - the same sound never restarts more often than every 45 ms when you hold a direction
 */
object Sfx {
    /** Each sound, its built-in file, its volume, and the Steam Deck sound a sound pack replaces it with. */
    enum class S(val res: Int, val volume: Float, val deck: String) {
        NAV(R.raw.sfx_nav, 0.42f, "deck_ui_navigation.wav"),
        SELECT(R.raw.sfx_select, 0.55f, "deck_ui_default_activation.wav"),
        BACK(R.raw.sfx_back, 0.5f, "deck_ui_out_of_game_detail.wav"),
        INTO(R.raw.sfx_into, 0.5f, "deck_ui_into_game_detail.wav"),
        LAUNCH(R.raw.sfx_launch, 0.65f, "deck_ui_launch_game.wav"),
        MENU_IN(R.raw.sfx_menu_in, 0.55f, "deck_ui_side_menu_fly_in.wav"),
        MENU_OUT(R.raw.sfx_menu_out, 0.5f, "deck_ui_side_menu_fly_out.wav"),
        TAB(R.raw.sfx_tab, 0.5f, "deck_ui_tab_transition_01.wav"),
        MODAL_SHOW(R.raw.sfx_modal_show, 0.5f, "deck_ui_show_modal.wav"),
        MODAL_HIDE(R.raw.sfx_modal_hide, 0.45f, "deck_ui_hide_modal.wav"),
        TOGGLE_ON(R.raw.sfx_toggle_on, 0.55f, "deck_ui_switch_toggle_on.wav"),
        TOGGLE_OFF(R.raw.sfx_toggle_off, 0.55f, "deck_ui_switch_toggle_off.wav"),
        TOAST(R.raw.sfx_toast, 0.45f, "deck_ui_toast.wav"),
        UP(R.raw.sfx_slider_up, 0.6f, "deck_ui_slider_up.wav"),
        DOWN(R.raw.sfx_slider_down, 0.6f, "deck_ui_slider_down.wav"),
    }

    private var pool: SoundPool? = null
    /** Sound ids per sound: one, or several when a pack gives alternatives (one is picked each time). */
    private val ids = Array(S.entries.size) { IntArray(0) }
    /** Pack sounds are at their own level; the built-in ones have their tuned volume. */
    private val gains = FloatArray(S.entries.size) { 1f }
    private val lastAt = LongArray(S.entries.size)
    private var appCtx: Context? = null
    /** Sounds still loading (SoundPool decodes in the background). */
    @Volatile private var loading = 0
    /** All sounds decoded and ready to play. */
    val ready: Boolean get() = pool != null && loading <= 0

    /** Sounds on/off (Settings → Launcher → Sound effects). */
    var enabled = true

    /** Bumped by every sound and every focus change; lets the key dispatcher see what a press did. */
    var playSerial = 0
        private set
    var focusSerial = 0
        private set

    fun init(ctx: Context) {
        if (pool != null) return
        appCtx = ctx.applicationContext
        enabled = ctx.getSharedPreferences("ui", Context.MODE_PRIVATE).getBoolean("sfx", true)
        val p = SoundPool.Builder()
            .setMaxStreams(4)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            .build()
        // The sound pack in use replaces what it has; everything else stays R6DECK's own
        val store = SoundPackStore(ctx.applicationContext)
        val pack = store.active?.let { runCatching { store.soundsOf(it) }.getOrNull() }.orEmpty()
        loading = S.entries.sumOf { s -> pack[s.deck]?.size?.takeIf { it > 0 } ?: 1 }
        p.setOnLoadCompleteListener { _, _, _ -> loading-- }
        S.entries.forEach { s ->
            val files = pack[s.deck]
            if (!files.isNullOrEmpty()) {
                ids[s.ordinal] = files.map { f -> p.load(f.absolutePath, 1) }.toIntArray()
                gains[s.ordinal] = .8f
            } else {
                ids[s.ordinal] = intArrayOf(p.load(ctx, s.res, 1))
                gains[s.ordinal] = s.volume
            }
        }
        pool = p
    }

    /** Load the sounds again (after choosing another sound pack). */
    fun reload(ctx: Context) {
        release()
        init(ctx)
    }

    fun release() {
        pool?.release()
        pool = null
    }

    fun setEnabled(ctx: Context, on: Boolean) {
        enabled = on
        ctx.getSharedPreferences("ui", Context.MODE_PRIVATE).edit().putBoolean("sfx", on).apply()
    }

    fun play(s: S) {
        playSerial++
        if (!enabled) return
        val p = pool ?: return
        val now = SystemClock.uptimeMillis()
        if (now - lastAt[s.ordinal] < 45) return
        lastAt[s.ordinal] = now
        val choices = ids[s.ordinal]
        if (choices.isEmpty()) return
        val id = if (choices.size == 1) choices[0] else choices[(Math.random() * choices.size).toInt().coerceAtMost(choices.size - 1)]
        val v = gains[s.ordinal]
        p.play(id, v, v, 1, 0, 1f)
    }

    /** Called whenever a focusable gains focus (tvClickable & co). */
    fun onFocusMoved() {
        focusSerial++
    }
}
