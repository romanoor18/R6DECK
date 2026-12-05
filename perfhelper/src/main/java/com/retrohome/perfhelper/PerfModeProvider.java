package com.retrohome.perfhelper;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.Process;
import android.provider.Settings;

/**
 * Switches the Retroid Pocket performance mode for RetroHome.
 *
 * call("setMode", extras{mode: 0 Standard | 1 Performance | 2 High}) → {ok: true} or {error: "..."}
 * call("setLights", extras{enabled: "1,1", colors: "#ffRRGGBB,#ffRRGGBB", brightness: 0..1}) → same
 * call("setControllerStyle", extras{style: 0 XBox | 1 Retro}) → same
 * call("ping") → {ok: true}
 *
 * Retroid's SystemUI watches the "performance_mode" system setting and applies the mode as soon
 * as it changes, exactly as when the Quick Settings tile is used.
 */
public class PerfModeProvider extends ContentProvider {
    private static final String KEY = "performance_mode";

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        Bundle out = new Bundle();
        Context ctx = getContext();
        if (ctx == null) {
            out.putString("error", "no context");
            return out;
        }
        // Only apps signed with the same key as this helper (RetroHome) may use it
        int caller = Binder.getCallingUid();
        if (caller != Process.myUid()
                && ctx.getPackageManager().checkSignatures(caller, Process.myUid()) != PackageManager.SIGNATURE_MATCH) {
            out.putString("error", "caller not allowed");
            return out;
        }
        if ("ping".equals(method)) {
            out.putBoolean("ok", true);
            return out;
        }
        if ("setMode".equals(method)) {
            int mode = extras != null ? extras.getInt("mode", -1) : -1;
            if (mode < 0 || mode > 2) {
                out.putString("error", "invalid mode " + mode);
                return out;
            }
            long id = Binder.clearCallingIdentity();
            try {
                boolean ok = Settings.System.putInt(ctx.getContentResolver(), KEY, mode);
                out.putBoolean("ok", ok);
                if (!ok) out.putString("error", "write refused");
            } catch (RuntimeException e) {
                out.putString("error", e.getClass().getSimpleName() + ": " + e.getMessage());
            } finally {
                Binder.restoreCallingIdentity(id);
            }
            return out;
        }
        if ("setLights".equals(method)) {
            // Stick lights: {enabled: "1,1", colors: "#ffRRGGBB,#ffRRGGBB", brightness: 0..1 (optional)}
            // Retroid's own settings service watches these three settings and drives the LEDs.
            String enabled = extras != null ? extras.getString("enabled") : null;
            String colors = extras != null ? extras.getString("colors") : null;
            float brightness = extras != null ? extras.getFloat("brightness", -1f) : -1f;
            if (enabled == null || !enabled.matches("[01],[01]")) {
                out.putString("error", "invalid enabled " + enabled);
                return out;
            }
            if (colors != null && !colors.matches("#[0-9a-fA-F]{8},#[0-9a-fA-F]{8}")) {
                out.putString("error", "invalid colors " + colors);
                return out;
            }
            if (brightness > 1f) brightness = 1f;
            long id = Binder.clearCallingIdentity();
            try {
                boolean ok = true;
                if (colors != null) ok &= Settings.System.putString(ctx.getContentResolver(), "joystick_led_light_picker_color", colors);
                if (brightness >= 0f) ok &= Settings.System.putString(ctx.getContentResolver(), "led_light_brightness_percent", String.valueOf(brightness));
                ok &= Settings.System.putString(ctx.getContentResolver(), "joystick_light_enabled", enabled);
                out.putBoolean("ok", ok);
                if (!ok) out.putString("error", "write refused");
            } catch (RuntimeException e) {
                out.putString("error", e.getClass().getSimpleName() + ": " + e.getMessage());
            } finally {
                Binder.restoreCallingIdentity(id);
            }
            return out;
        }
        if ("setControllerStyle".equals(method)) {
            // Controller style {style: 0 XBox | 1 Retro}. Retroid's settings service (system) watches
            // "flip_button_layout" and rebuilds the built-in controller in that style, exactly as the
            // Quick Settings tile does; "temp_abxy_layout_mode" is what the tile shows. "Disconnect"
            // (built-in controls off) is deliberately not offered.
            int style = extras != null ? extras.getInt("style", -1) : -1;
            if (style != 0 && style != 1) {
                out.putString("error", "invalid style " + style);
                return out;
            }
            long id = Binder.clearCallingIdentity();
            try {
                boolean ok = Settings.System.putInt(ctx.getContentResolver(), "temp_abxy_layout_mode", style);
                ok &= Settings.System.putInt(ctx.getContentResolver(), "flip_button_layout", style == 0 ? 1 : 0);
                out.putBoolean("ok", ok);
                if (!ok) out.putString("error", "write refused");
            } catch (RuntimeException e) {
                out.putString("error", e.getClass().getSimpleName() + ": " + e.getMessage());
            } finally {
                Binder.restoreCallingIdentity(id);
            }
            return out;
        }
        out.putString("error", "unknown method " + method);
        return out;
    }

    // ---- Unused ContentProvider API ----
    @Override public Cursor query(Uri uri, String[] p, String s, String[] a, String o) { return null; }
    @Override public String getType(Uri uri) { return null; }
    @Override public Uri insert(Uri uri, ContentValues values) { return null; }
    @Override public int delete(Uri uri, String s, String[] a) { return 0; }
    @Override public int update(Uri uri, ContentValues v, String s, String[] a) { return 0; }
}
