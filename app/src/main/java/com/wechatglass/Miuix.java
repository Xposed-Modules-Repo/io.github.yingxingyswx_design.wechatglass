package com.wechatglass;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.drawable.GradientDrawable;

/** Neutral Miuix / HyperOS-style palette used by the module's settings app. */
final class Miuix {

    private Miuix() {
    }

    static boolean dark(Context context) {
        return (context.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
    }

    public static final String KEY_STYLE = "ui_miuix";

    static boolean enabled(Context context) {
        return context.getSharedPreferences("settings", 0)
                .getBoolean(KEY_STYLE, true);
    }

    /** Miuix is the default; keep a one-time migration for installs from before this release. */
    static void migrate(Context context) {
        android.content.SharedPreferences prefs =
                context.getSharedPreferences("settings", 0);
        if (!prefs.getBoolean("ui_style_miuix_default", false)) {
            prefs.edit()
                    .putBoolean(KEY_STYLE, true)
                    .putBoolean("ui_style_miuix_default", true)
                    .apply();
        }
    }

    static int background(Context context) {
        if (!enabled(context)) {
            return com.wechatglass.m3.M3ColorScheme.forContext(context).surface;
        }
        return dark(context) ? 0xFF0F0F10 : 0xFFF3F3F5;
    }

    static int card(Context context) {
        if (!enabled(context)) {
            return com.wechatglass.m3.M3ColorScheme.forContext(context).surfaceContainerLow;
        }
        return dark(context) ? 0xFF1C1C1E : 0xFFFFFFFF;
    }

    static int text(Context context) {
        if (!enabled(context)) {
            return com.wechatglass.m3.M3ColorScheme.forContext(context).onSurface;
        }
        return dark(context) ? 0xFFF2F2F7 : 0xFF1A1A1A;
    }

    static int secondary(Context context) {
        if (!enabled(context)) {
            return com.wechatglass.m3.M3ColorScheme.forContext(context).onSurfaceVariant;
        }
        return dark(context) ? 0xFF9A9AA3 : 0xFF7C7C84;
    }

    /** Muted lavender section labels used by Miuix lists. */
    static int section(Context context) {
        if (!enabled(context)) {
            return com.wechatglass.m3.M3ColorScheme.forContext(context).primary;
        }
        return dark(context) ? 0xFF9C97B2 : 0xFF85819A;
    }

    static int accent(Context context) {
        if (!enabled(context)) {
            return com.wechatglass.m3.M3ColorScheme.forContext(context).primary;
        }
        return dark(context) ? 0xFF6FA8FF : 0xFF3482FF;
    }

    static int line(Context context) {
        if (!enabled(context)) {
            return com.wechatglass.m3.M3ColorScheme.forContext(context).outlineVariant;
        }
        return dark(context) ? 0xFF2C2C2F : 0xFFE6E6E9;
    }

    static int danger(Context context) {
        if (!enabled(context)) {
            return com.wechatglass.m3.M3ColorScheme.forContext(context).error;
        }
        return dark(context) ? 0xFFFF6B6B : 0xFFE5484D;
    }

    static GradientDrawable round(Context context, int color, float radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(radiusDp * context.getResources().getDisplayMetrics().density);
        return d;
    }
}
