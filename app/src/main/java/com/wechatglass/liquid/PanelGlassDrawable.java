package com.wechatglass.liquid;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RecordingCanvas;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;

/**
 * Liquid glass for WeChat's footer panels (笑脸/表情 and "+"), drawn as the
 * panel's own background.
 *
 * <p>The panel is <em>not</em> an overlay: WeChat puts it in the footer, below
 * the message list, so no chat content sits behind it. What is behind it is
 * {@code ChattingContent}'s chat wallpaper {@code ImageView} — the two are
 * siblings in {@code ChattingScrollLayout}, and the wallpaper covers the whole
 * chat area — so sampling that container at the panel's rectangle yields the
 * wallpaper exactly under the panel. It is the same backdrop the working pills
 * use ({@code ensureLiquidPills} samples the same container), which is why this
 * can be a drawable instead of an extra View: nothing is added to WeChat's
 * footer, so none of its height/measure math is disturbed.
 *
 * <p>The effect stack matches {@link LiquidGlassPanel}, so the panel reads as
 * the same material as the top islands: saturation, a small blur, and the AGSL
 * rounded-rect lens on the rim (Android 13+). One deliberate difference: a
 * sheet this large needs a wash to keep the emoji grid legible, which the
 * pill-sized surfaces do not.
 */
public final class PanelGlassDrawable extends Drawable {

    /**
     * Blur radius, dp. Lower than the pill value on purpose: the panel is a
     * large sheet, and an 18dp blur swallowed the rim refraction completely.
     */
    private static final float BLUR_DP = 12f;
    /** KernelSU's vibrancy(): colorControls(saturation = 1.5). */
    private static final float SATURATION = 1.5f;
    /** Rim refraction band, dp. Wider than the pill's 24dp so it stays visible. */
    private static final float REFRACTION_DP = 38f;

    private final View target;
    private final ViewGroup backdrop;
    /**
     * Live message list, drawn on top of the backdrop capture. The chat page
     * paints the wallpaper above the list in its own z-order, so a plain
     * backdrop capture can contain the wallpaper only; layering the list in
     * explicitly makes the panel refract the messages that sit behind it.
     */
    private View contentView;
    private final float density;
    private final int pad;

    private final RenderNode node = new RenderNode("wxPanelGlass");
    private RenderEffect chain;
    private RuntimeShader lens;
    private int chainW;
    private int chainH;

    private final int[] capturedAt = new int[2];
    private boolean captured;
    private int capturedW;
    private int capturedH;

    /** Cleared on the first failure so the flat fallback takes over. */
    private boolean supported = true;

    private boolean night;
    private float topRadius;
    private float bottomRadius;
    /**
     * The glass card is painted inset inside the panel's bounds, so an open
     * panel reads as its own floating card instead of the bottom half of the
     * input row's card. Content still fills the view; only the material shrinks.
     */
    private float insetTop;
    private float insetSide;
    private final Rect glassBounds = new Rect();
    /** Explicit on-screen capture rectangle; disables the bottom-align guess. */
    private boolean explicitCapture;
    private int capRectLeft;
    private int capRectTop;
    private int capRectW;
    private int capRectH;

    private final Path clip = new Path();
    private final Path rimPath = new Path();
    private final RectF rect = new RectF();
    private final float[] radii = new float[8];
    private final Paint wash = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
    /** WeChat-gray hairline around the card, so it reads as a surface. */
    private final Paint outline = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint flat = new Paint(Paint.ANTI_ALIAS_FLAG);

    PanelGlassDrawable(View target, ViewGroup backdrop, float density, boolean night,
                       float topRadius, float bottomRadius) {
        this.target = target;
        this.backdrop = backdrop;
        this.density = density;
        // The lens samples outside its own bounds, so the capture is grown by
        // the refraction amount on every side.
        this.pad = Math.round(REFRACTION_DP * density);
        this.night = night;
        this.topRadius = topRadius;
        this.bottomRadius = bottomRadius;
        if (Build.VERSION.SDK_INT >= LiquidGlassPanel.LENS_MIN_SDK) {
            try {
                lens = new RuntimeShader(LiquidGlassPanel.LENS_SHADER);
            } catch (Throwable t) {
                lens = null;
                LiquidGlassModule.logErr("panel lens shader rejected", t);
            }
        }
        paintSpec();
        buildPaths(0, 0);
    }

    private void paintSpec() {
        // LiquidGlassPanel's surface wash, verbatim: KernelSU's
        // containerColor = surfaceContainer.copy(0.4f). This is the layer that
        // makes the surface read as glass; our LiquidGlassPanel had it edited
        // down to 0x00 ("wash off for test"), which is why a panel with no
        // wash of its own looked like plain transparency.
        wash.setStyle(Paint.Style.FILL);
        applyWashColor();
        wash.setShader(null);
        // iosIndicatorSpecular: BloomStroke(white @ 0.12), width 1.dp, alpha 0.75.
        rim.setStyle(Paint.Style.STROKE);
        rim.setStrokeWidth(Math.max(1f, density));
        rim.setColor(night ? 0x1FFFFFFF : 0x2EFFFFFF);
        outline.setStyle(Paint.Style.STROKE);
        outline.setStrokeWidth(Math.max(1f, density));
        outline.setColor(night ? 0xFF3C3C3C : 0xFFD6D6D6);
        flat.setStyle(Paint.Style.FILL);
        flat.setColor(night ? 0xFF2C2C2C : 0xFFFFFFFF);
    }


    void setTheme(boolean isNight) {
        if (night == isNight) {
            return;
        }
        night = isNight;
        paintSpec();
        captured = false;
        invalidateSelf();
    }

    boolean matchesTheme(boolean isNight) {
        return night == isNight;
    }

    /** Uptime of the last draw pass of {@code d}, or 0 when it is not panel glass. */
    public static long lastDrawAt(android.graphics.drawable.Drawable d) {
        return d instanceof PanelGlassDrawable ? ((PanelGlassDrawable) d).lastDrawAt : 0L;
    }

    /** Discards the cached capture so the next draw re-records it. */
    void invalidateCapture() {
        captured = false;
        invalidateSelf();
    }

    void setRadii(float top, float bottom) {
        if (topRadius == top && bottomRadius == bottom) {
            return;
        }
        topRadius = top;
        bottomRadius = bottom;
        chain = null;
        Rect b = glassRect(glassBounds);
        buildPaths(b.width(), b.height());
        captured = false;
        invalidateSelf();
    }

    /**
     * Insets the painted glass inside the view: {@code top} is the gap that
     * separates the panel from the input row, {@code side} keeps it off the
     * screen edges. Only the material moves; layout is never touched.
     */
    void setInsets(float top, float side) {
        if (insetTop == top && insetSide == side) {
            return;
        }
        insetTop = top;
        insetSide = side;
        chain = null;
        Rect b = glassRect(glassBounds);
        buildPaths(b.width(), b.height());
        captured = false;
        invalidateSelf();
    }

    /**
     * Explicit on-screen rectangle of the panel, measured from the view itself.
     * Once set, the capture no longer guesses from the backdrop's bottom edge.
     */
    void setCaptureRect(int left, int top, int w, int h) {
        if (explicitCapture && capRectLeft == left && capRectTop == top
                && capRectW == w && capRectH == h) {
            return;
        }
        explicitCapture = true;
        capRectLeft = left;
        capRectTop = top;
        capRectW = Math.max(1, w);
        capRectH = Math.max(1, h);
        captured = false;
        chain = null;
        invalidateSelf();
    }

    /** Bounds the glass is actually painted in, after the visual insets. */
    private Rect glassRect(Rect out) {
        Rect b = getBounds();
        int left = b.left + Math.round(insetSide);
        int right = Math.max(left, b.right - Math.round(insetSide));
        int top = b.top + Math.round(insetTop);
        int bottom = Math.max(top, b.bottom);
        out.set(left, top, right, bottom);
        return out;
    }

    @Override
    protected void onBoundsChange(Rect bounds) {
        Rect b = glassRect(glassBounds);
        buildPaths(b.width(), b.height());
        captured = false;
    }

    /** Clip and rim live in bounds space; rebuilt only when those change. */
    private void buildPaths(int w, int h) {
        Rect b = glassRect(glassBounds);
        radii[0] = topRadius;
        radii[1] = topRadius;
        radii[2] = topRadius;
        radii[3] = topRadius;
        radii[4] = bottomRadius;
        radii[5] = bottomRadius;
        radii[6] = bottomRadius;
        radii[7] = bottomRadius;
        clip.reset();
        rect.set(b.left, b.top, b.left + Math.max(0, w), b.top + Math.max(0, h));
        clip.addRoundRect(rect, radii, Path.Direction.CW);

        float half = rim.getStrokeWidth() * 0.5f;
        float[] inset = new float[8];
        for (int i = 0; i < 8; i++) {
            inset[i] = Math.max(0f, radii[i] - half);
        }
        rimPath.reset();
        rect.set(b.left + half, b.top + half, b.right - half, b.bottom - half);
        rimPath.addRoundRect(rect, inset, Path.Direction.CW);
    }

    @Override
    public void draw(Canvas canvas) {
        lastDrawAt = android.os.SystemClock.uptimeMillis();
        Rect b = glassRect(glassBounds);
        int w = b.width();
        int h = b.height();
        if (w <= 0 || h <= 0) {
            return;
        }
        // Debug switches, live from `adb shell setprop`, so the capture can be
        // inspected without rebuilding the module:
        //   debug.wxglass.panel.raw=1  draw the unblurred capture, no wash/rim
        //   debug.wxglass.panel.log=1  log which path the panel took, and why
        boolean raw = prop("debug.wxglass.panel.raw");
        // Identity matters here: WeChat rebuilds panels between opens, so a
        // drawable that never logs its own object id cannot be matched against
        // the view that is actually on screen.
        if (prop("debug.wxglass.panel.log")) {
            long tick = android.os.SystemClock.uptimeMillis();
            if (tick - lastObjectLog > 500L) {
                lastObjectLog = tick;
                Log.i("WeChatGlass", "panel draw obj=" + Integer.toHexString(
                        System.identityHashCode(this))
                        + " hw=" + canvas.isHardwareAccelerated()
                        + " bounds=" + b.left + "," + b.top + "," + b.right + "," + b.bottom
                        + " target=" + (target == null ? "null" : Integer.toHexString(
                                System.identityHashCode(target)))
                        + " supported=" + supported);
            }
        }
        // Always-on, rate-limited: proves whether this drawable is painted at
        // all while the panel is supposedly open.
        long tick = android.os.SystemClock.uptimeMillis();
        if (tick - lastDrawLog > 900L) {
            lastDrawLog = tick;
            LiquidGlassModule.logPanelDraw(true, supported, backdrop,
                    Build.VERSION.SDK_INT, canvas.isHardwareAccelerated(), w, h, raw);
        }
        boolean log = prop("debug.wxglass.panel.log");
        applyTuning();
        if (prop("debug.wxglass.panel.probe")) {
            // Where is this drawable actually painted? Solid magenta answers it.
            Paint probe = new Paint(Paint.ANTI_ALIAS_FLAG);
            probe.setColor(0xCCFF00FF);
            canvas.drawPath(clip, probe);
            return;
        }
        boolean drawn = false;
        if (supported && backdrop != null
                && Build.VERSION.SDK_INT >= LiquidGlassPanel.MIN_SDK
                && canvas.isHardwareAccelerated()) {
            try {
                drawGlass(canvas, b, w, h, raw);
                drawn = true;
            } catch (Throwable t) {
                supported = false;
                LiquidGlassModule.logErr("panel glass failed, flat fallback", t);
            }
        }
        if (log && drawsLogged < 12) {
            drawsLogged++;
            LiquidGlassModule.logPanelDraw(drawn, supported, backdrop,
                    Build.VERSION.SDK_INT, canvas.isHardwareAccelerated(),
                    w, h, raw);
        }
        if (!drawn) {
            canvas.drawPath(clip, flat);
        }
        if (!raw) {
            canvas.drawPath(clip, wash);
            canvas.drawPath(rimPath, rim);
            canvas.drawPath(rimPath, outline);
        }
    }

    private int drawsLogged;
    private long lastTune;
    private float tuneBlur = BLUR_DP;
    private int tuneWash = 51;
    private int cfgBlur = -1;
    private int cfgRefraction = -1;
    private int cfgAmount = -1;
    private int cfgWash = -1;
    private int cfgSaturation = -1;

    /**
     * Live tuning from `adb shell setprop`, so the glass can be dialled in on
     * the phone instead of through a rebuild per value:
     *   debug.wxglass.panel.blur  blur radius in dp (default 18)
     *   debug.wxglass.panel.wash  wash alpha 0-255 (default 102 = 40%)
     */
    private void applyTuning() {
        long now = android.os.SystemClock.uptimeMillis();
        if (now - lastTune < 700L) {
            return;
        }
        lastTune = now;
        float blur = propFloat("debug.wxglass.panel.blur", tuneBlur);
        int wash = (int) propFloat("debug.wxglass.panel.wash", tuneWash);
        if (wash < 0) { wash = 0; }
        if (wash > 255) { wash = 255; }
        if (blur != tuneBlur) {
            tuneBlur = blur;
            chain = null;
            invalidateSelf();
        }
        if (wash != tuneWash) {
            tuneWash = wash;
            applyWashColor();
            invalidateSelf();
        }
    }

    private void applyWashColor() {
        // Exactly the input capsule's dye: 20% white in light, 20% black in dark.
        int rgb = night ? 0x000000 : 0xFFFFFF;
        wash.setColor((tuneWash << 24) | rgb);
    }

    private static float propFloat(String key, float fallback) {
        try {
            Object value = Class.forName("android.os.SystemProperties")
                    .getMethod("get", String.class, String.class)
                    .invoke(null, key, "");
            if (value instanceof String && !((String) value).isEmpty()) {
                return Float.parseFloat((String) value);
            }
        } catch (Throwable ignored) {
        }
        return fallback;
    }
    private long lastDrawLog;
    private long lastObjectLog;
    /** Uptime of the last draw() pass; read by the owner to detect a frozen panel. */
    private volatile long lastDrawAt;

    private static boolean prop(String key) {
        try {
            Object value = Class.forName("android.os.SystemProperties")
                    .getMethod("get", String.class, String.class)
                    .invoke(null, key, "");
            return value instanceof String && "1".equals(value);
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * The message list painted behind the panel. Kept as an object (not a class
     * name): whatever view the chat page uses to render messages is passed in.
     */
    void setContentView(View view) {
        if (contentView == view) {
            return;
        }
        contentView = view;
        captured = false;
        invalidateSelf();
    }

    /** Draws the live message list into the capture, above the backdrop fill. */
    private void drawContent(RecordingCanvas rc, int nw, int nh, int capLeft, int capTop) {
        View v = contentView;
        long now = android.os.SystemClock.uptimeMillis();
        if (v == null || v.getWidth() <= 0 || v.getHeight() <= 0) {
            if (now - lastContentLog > 1000L) {
                lastContentLog = now;
                Log.i("WeChatGlass", "panel content skip view="
                        + (v == null ? "null" : v.getClass().getSimpleName()
                        + " " + v.getWidth() + "x" + v.getHeight()));
            }
            return;
        }
        int[] vl = new int[2];
        v.getLocationOnScreen(vl);
        float dx = vl[0] - (capLeft - pad);
        float dy = vl[1] - (capTop - pad);
        int save = rc.save();
        rc.clipRect(0, 0, nw, nh);
        rc.translate(dx, dy);
        try {
            v.draw(rc);
            if (now - lastContentLog > 1000L) {
                lastContentLog = now;
                Log.i("WeChatGlass", "panel content drawn " + v.getClass().getSimpleName()
                        + " " + v.getWidth() + "x" + v.getHeight()
                        + " at " + vl[0] + "," + vl[1] + " d=" + (int) dx + "," + (int) dy);
            }
        } catch (Throwable t) {
            if (now - lastContentLog > 1000L) {
                lastContentLog = now;
                Log.e("WeChatGlass", "panel content draw failed", t);
            }
        } finally {
            rc.restoreToCount(save);
        }
    }

    private long lastContentLog;

    /**
     * Records the wallpaper right under the panel.
     *
     * <p>The panel's own screen position cannot be used for this. WeChat slides
     * the footer by translating the canvas of its parent, so
     * {@code getLocationOnScreen} keeps reporting where the footer sits in the
     * layout — measured here at y=2381 of a 2400px screen while the panel was
     * plainly painted at y≈1130. A capture taken at the reported position
     * samples the page fill instead of the wallpaper, which is exactly the flat
     * block that appeared on every first open.
     *
     * <p>What does hold: an open panel is a bottom sheet. Its bottom edge is the
     * bottom of the chat page, and it is centred horizontally, so the region to
     * sample is the backdrop's bottom {@code h} pixels. Nothing here depends on
     * where the panel believes it is, which also keeps the capture valid for the
     * whole slide-in animation.
     */
    private void drawGlass(Canvas canvas, Rect b, int w, int h, boolean raw) {
        int capLeft;
        int capTop;
        int capW;
        int capH;
        if (explicitCapture) {
            // Measured rectangle of the panel as it is on screen, 1:1 with the
            // card. No bottom-align guess, so animation and insets cannot shift
            // the sampled content.
            capLeft = capRectLeft;
            capTop = capRectTop;
            capW = Math.max(1, capRectW);
            capH = Math.max(1, capRectH);
        } else {
            int[] bl = new int[2];
            backdrop.getLocationOnScreen(bl);
            int bw = backdrop.getWidth();
            int bh = backdrop.getHeight();
            int gapPx = Math.round(insetTop);
            capLeft = bl[0] + Math.max(0, (bw - w) / 2);
            capTop = bl[1] + Math.max(0, bh - h - gapPx);
            capW = w;
            capH = h + gapPx;
        }

        int nw = capW + pad * 2;
        int nh = capH + pad * 2;
        boolean stale = !captured || capturedW != capW || capturedH != capH
                || capturedAt[0] != capLeft || capturedAt[1] != capTop;
        if (stale) {
            node.setPosition(0, 0, nw, nh);
            RecordingCanvas rc = node.beginRecording(nw, nh);
            boolean wallpaper = Backdrop.captureWallpaper;
            try {
                // The panel sits on WeChat's own chat wallpaper, not the
                // launcher one; letting the launcher bitmap in would show a
                // different photo than the page above it.
                Backdrop.captureWallpaper = false;
                Backdrop.draw(rc, backdrop, night, capLeft - pad, capTop - pad, nw, nh);
                drawContent(rc, nw, nh, capLeft, capTop);
            } finally {
                Backdrop.captureWallpaper = wallpaper;
                node.endRecording();
            }
            capturedAt[0] = capLeft;
            capturedAt[1] = capTop;
            capturedW = capW;
            capturedH = capH;
            captured = true;
            LiquidGlassModule.logPanelCapture(nw, nh, capLeft, capTop);
        }

        android.content.Context ctx = target == null ? null : target.getContext();
        int cfgB = com.wechatglass.HookConfig.glassBlur(ctx);
        int cfgR = com.wechatglass.HookConfig.glassRefraction(ctx);
        int cfgA = com.wechatglass.HookConfig.glassAmount(ctx);
        int cfgWa = com.wechatglass.HookConfig.glassWash(ctx);
        if (cfgB != cfgBlur || cfgR != cfgRefraction || cfgA != cfgAmount
                || cfgWa != cfgWash) {
            cfgBlur = cfgB;
            cfgRefraction = cfgR;
            cfgAmount = cfgA;
            cfgWash = cfgWa;
            tuneBlur = cfgB;
            tuneWash = cfgWa;
            applyWashColor();
            chain = null;
        }

        if (chain == null || chainW != capW || chainH != capH) {
            float blur = tuneBlur * density;
            // Real colours: no saturation boost, only the blur. A radius of 0
            // means "no blur at all", leaving just the refraction.
            RenderEffect frost = blur <= 0.5f ? null
                    : RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.CLAMP);
            if (lens != null) {
                float effRefraction = Math.min(Math.max(1, cfgRefraction) * density,
                        Math.min(capW, capH) * 0.45f);
                float offsetY = explicitCapture ? -pad : -pad - Math.round(insetTop);
                lens.setFloatUniform("size", capW, capH);
                lens.setFloatUniform("offset", -pad, offsetY);
                lens.setFloatUniform("cornerRadii", topRadius, topRadius,
                        bottomRadius, bottomRadius);
                lens.setFloatUniform("refractionHeight", effRefraction);
                lens.setFloatUniform("refractionAmount",
                        -effRefraction * (Math.max(10, cfgAmount) / 100f));
                lens.setFloatUniform("depthEffect", 0.08f);
                RenderEffect lensEffect =
                        RenderEffect.createRuntimeShaderEffect(lens, "content");
                chain = frost == null ? lensEffect
                        : RenderEffect.createChainEffect(lensEffect, frost);
            } else {
                chain = frost;
            }
            android.util.Log.i("WeChatGlass", "panel glass cfg blur=" + tuneBlur
                    + " ref=" + cfgRefraction + " amount=" + cfgAmount
                    + " wash=" + tuneWash);
            chainW = capW;
            chainH = capH;
        }
        node.setRenderEffect(raw ? null : chain);

        canvas.save();
        canvas.clipPath(clip);
        canvas.translate(b.left - pad, b.top - pad);
        canvas.drawRenderNode(node);
        canvas.restore();
    }

    @Override
    public void setAlpha(int alpha) {
        // Alpha is carried by the wash and the capture, not by fading the node.
    }

    @Override
    public void setColorFilter(ColorFilter colorFilter) {
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
