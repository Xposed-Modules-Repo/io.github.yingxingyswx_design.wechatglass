package com.wechatglass.liquid;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;

public final class LiquidPanelFactory {

    private LiquidPanelFactory() {
    }

    public static View create(Context ctx, ViewGroup backdrop, float density, boolean night) {
        try {
            return new LiquidGlassPanel(ctx, backdrop, density, night);
        } catch (Throwable t) {
            LiquidGlassModule.logErr("panel create failed", t);
            return null;
        }
    }




    public static View createRounded(Context ctx, ViewGroup backdrop, float density,
                                     boolean night, float radiusPx) {
        View v = create(ctx, backdrop, density, night);
        if (v instanceof LiquidGlassPanel) {
            ((LiquidGlassPanel) v).setCornerRadius(radiusPx);
        }
        return v;
    }

    /** Creates a top-down progressive blur view (API 31+). */
    public static View createProgressiveBlur(Context ctx, ViewGroup backdrop,
                                             boolean night, float blurDp) {
        return createProgressiveBlur(ctx, backdrop, night, blurDp, false);
    }

    /** Creates a progressive blur view (API 31+); {@code bottomUp} fades from bottom to top. */
    public static View createProgressiveBlur(Context ctx, ViewGroup backdrop,
                                             boolean night, float blurDp, boolean bottomUp) {
        if (ctx == null || backdrop == null) {
            return null;
        }
        try {
            return new ProgressiveBlurView(ctx, backdrop, night, blurDp, bottomUp);
        } catch (Throwable t) {
            LiquidGlassModule.logErr("progressive blur create failed", t);
            return null;
        }
    }

    /**
     * Updates an existing panel's corner radius (the input bar changes from a
     * capsule to a rounded rectangle when the text wraps).
     */
    public static void setCornerRadius(View panel, float radiusPx) {
        if (panel instanceof LiquidGlassPanel) {
            ((LiquidGlassPanel) panel).setCornerRadius(radiusPx);
        }
    }

    /**
     * Liquid glass as a background drawable, for surfaces that must not gain a
     * child view (WeChat's footer panels: adding a child would change how the
     * footer measures itself).
     *
     * @param backdrop the container the wallpaper/chat content lives in; the
     *                 panel samples this at its own rectangle
     */
    public static android.graphics.drawable.Drawable createPanelGlass(
            View target, ViewGroup backdrop, boolean night,
            float topRadius, float bottomRadius) {
        if (target == null) {
            return null;
        }
        try {
            float density = target.getResources().getDisplayMetrics().density;
            return new PanelGlassDrawable(target, backdrop, density, night,
                    topRadius, bottomRadius);
        } catch (Throwable t) {
            LiquidGlassModule.logErr("panel glass create failed", t);
            return null;
        }
    }

    public static boolean isPanelGlass(android.graphics.drawable.Drawable d) {
        return d instanceof PanelGlassDrawable;
    }

    /** Uptime of the last draw of a panel-glass drawable, 0 when it is not one. */
    public static long lastPanelDrawAt(android.graphics.drawable.Drawable d) {
        return PanelGlassDrawable.lastDrawAt(d);
    }

    /** Drops the cached capture so the next draw samples the page again. */
    public static void invalidatePanelCapture(android.graphics.drawable.Drawable d) {
        if (d instanceof PanelGlassDrawable) {
            ((PanelGlassDrawable) d).invalidateCapture();
        }
    }

    public static void setPanelRadii(android.graphics.drawable.Drawable d,
                                     float topRadius, float bottomRadius) {
        if (d instanceof PanelGlassDrawable) {
            ((PanelGlassDrawable) d).setRadii(topRadius, bottomRadius);
        }
    }

    /** Insets the panel's painted glass, leaving a gap to the input row. */
    public static void setPanelInsets(android.graphics.drawable.Drawable d,
                                      float topInset, float sideInset) {
        if (d instanceof PanelGlassDrawable) {
            ((PanelGlassDrawable) d).setInsets(topInset, sideInset);
        }
    }

    /** The live message list that the panel glass should refract. */
    public static void setPanelContent(android.graphics.drawable.Drawable d, View content) {
        if (d instanceof PanelGlassDrawable) {
            ((PanelGlassDrawable) d).setContentView(content);
        }
    }

    /** Explicit on-screen rectangle the panel glass samples, in screen pixels. */
    public static void setPanelCaptureRect(android.graphics.drawable.Drawable d,
                                           int left, int top, int width, int height) {
        if (d instanceof PanelGlassDrawable) {
            ((PanelGlassDrawable) d).setCaptureRect(left, top, width, height);
        }
    }

    public static void setPanelTheme(android.graphics.drawable.Drawable d, boolean night) {
        if (d instanceof PanelGlassDrawable) {
            ((PanelGlassDrawable) d).setTheme(night);
        }
    }

    public static void setWallpaper(android.graphics.Bitmap bmp) {
        Backdrop.sWallpaper = bmp;
    }

    /** The chat wallpaper bitmap, or null when WeChat uses a solid colour. */
    public static android.graphics.Bitmap wallpaperBitmap() {
        return Backdrop.sWallpaper;
    }

    /** AGSL lens shader used by the glass surfaces. */
    public static String lensShader() {
        return LiquidGlassPanel.LENS_SHADER;
    }

    public static void setWallpaperEnabled(ViewGroup pager, boolean on) {
        Backdrop.setWallpaperEnabled(pager, on);
    }

    public static void enableCaptureWallpaper(boolean on) {
        Backdrop.captureWallpaper = on;
    }

    public static void forceRecapture(View panel) {
        if (panel instanceof LiquidGlassPanel) {
            ((LiquidGlassPanel) panel).forceRecapture();
        }
    }

    public static void setTheme(View panel, boolean night) {
        if (panel instanceof LiquidGlassPanel) {
            ((LiquidGlassPanel) panel).setTheme(night);
        }
    }
}