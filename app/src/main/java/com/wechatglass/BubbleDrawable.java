package com.wechatglass;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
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
import android.view.View;

/**
 * Rounded-rectangle message bubble. The little tail is optional: Google Chat and
 * QQ both use a plain rounded rectangle, so the default is "no tail" and all
 * four corners keep the full radius. When the tail is enabled the tail side's
 * top corner is squared off so the tail meets the body.
 *
 * <p>For media/sticker messages the owner passes a positive {@code outset} so the
 * bubble is drawn past the media's own bounds — the media fills those bounds, so
 * a bubble inside them would be invisible. The media view keeps its size and the
 * bubble grows around it, which keeps it centred without adding a view.
 */
final class BubbleDrawable extends Drawable {

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int color;
    private final Path body = new Path();
    private final Path tail = new Path();
    private final Path combined = new Path();
    private final RectF rect = new RectF();
    private final RectF outerRect = new RectF();
    private final float[] radii = new float[8];
    private final float radius;
    private final float tailSize;
    private final boolean outgoing;
    private final boolean tailEnabled;
    private final float outsetX;
    private final float outsetY;
    private boolean drawLogged;
    private int drawCount;
    private boolean glass;
    private boolean glassTint;
    private int tintColor = 0xFF07C160;
    private View anchor;
    private RenderNode glassNode;
    private boolean glassDirty;
    private int glassX;
    private int glassY;
    private int glassW;
    private int glassH;
    private RuntimeShader glassLens;
    private static android.graphics.Bitmap glassCopy;
    private static android.graphics.Bitmap glassCopySource;
    private static boolean glassFallbackLogged;
    private static final int TINT_ALPHA = 0x66;

    void setGlass(boolean glass, boolean tint) {
        if (this.glass != glass || this.glassTint != tint) {
            this.glass = glass;
            this.glassTint = tint;
            this.glassDirty = true;
        }
    }

    void setAnchor(View anchor) {
        this.anchor = anchor;
        this.glassDirty = true;
    }

    void setGlassTintColor(int color) {
        if (this.tintColor != color) {
            this.tintColor = color;
            this.glassDirty = true;
            invalidateSelf();
        }
    }

    int glassTintColor() {
        return tintColor;
    }

    boolean glassMode() {
        return glass;
    }

    boolean tintMode() {
        return glassTint;
    }

    BubbleDrawable(int color, float radius, float tailSize, boolean outgoing,
                   boolean tailEnabled) {
        this(color, radius, tailSize, outgoing, 0f, 0f, tailEnabled);
    }

    BubbleDrawable(int color, float radius, float tailSize, boolean outgoing,
                   float outsetX, float outsetY, boolean tailEnabled) {
        this.color = color;
        this.paint.setColor(color);
        this.radius = radius;
        this.tailSize = tailSize;
        this.outgoing = outgoing;
        this.tailEnabled = tailEnabled;
        this.outsetX = outsetX;
        this.outsetY = outsetY;
    }

    boolean matches(int color, float radius, float tailSize, boolean outgoing,
                    boolean tailEnabled) {
        return matches(color, radius, tailSize, outgoing, 0f, 0f, tailEnabled);
    }

    boolean matches(int color, float radius, float tailSize, boolean outgoing,
                    float outsetX, float outsetY, boolean tailEnabled) {
        return this.color == color && this.radius == radius
                && this.tailSize == tailSize && this.outgoing == outgoing
                && this.tailEnabled == tailEnabled
                && this.outsetX == outsetX && this.outsetY == outsetY;
    }

    int fillColor() {
        return color;
    }

    /** How far this bubble paints outside its view bounds on each axis. */
    float outsetX() {
        return outsetX;
    }

    float outsetY() {
        return outsetY;
    }

    @Override
    public void draw(Canvas canvas) {
        Rect b = getBounds();
        if (b.isEmpty()) {
            logFirstDraw(b);
            return;
        }
        logFirstDraw(b);

        float left = b.left - outsetX;
        float top = b.top - outsetY;
        float right = b.right + outsetX;
        float bottom = b.bottom + outsetY;

        if (!tailEnabled) {
            // Plain rounded rectangle: every corner keeps the full radius.
            rect.set(left, top, right, bottom);
            for (int i = 0; i < radii.length; i++) {
                radii[i] = radius;
            }
            body.reset();
            body.addRoundRect(rect, radii, Path.Direction.CW);
            if (drawGlassShape(canvas, body, rect)) {
                return;
            }
            canvas.drawPath(body, paint);
            return;
        }

        float tailHeight = tailSize;
        // The bubble grows past the bounds by the outset, so it is larger than
        // whatever sits in those bounds and the content ends up centred.
        rect.set(left + (outgoing ? 0 : tailSize), top,
                right - (outgoing ? tailSize : 0), bottom);

        if (outgoing) {
            radii[0] = radius;
            radii[1] = radius;
            radii[2] = 0f;
            radii[3] = 0f;
            radii[4] = radius;
            radii[5] = radius;
            radii[6] = radius;
            radii[7] = radius;
        } else {
            radii[0] = 0f;
            radii[1] = 0f;
            radii[2] = radius;
            radii[3] = radius;
            radii[4] = radius;
            radii[5] = radius;
            radii[6] = radius;
            radii[7] = radius;
        }
        body.reset();
        body.addRoundRect(rect, radii, Path.Direction.CW);

        tail.reset();
        if (outgoing) {
            tail.moveTo(rect.right, top);
            tail.lineTo(right, top);
            // End on the body's right edge rather than the outer edge. The
            // previous triangle touched the rounded body at only one point,
            // which made Path.Op.UNION produce a visually detached tail.
            tail.lineTo(rect.right, top + tailHeight);
        } else {
            tail.moveTo(rect.left, top);
            tail.lineTo(left, top);
            tail.lineTo(rect.left, top + tailHeight);
        }
        tail.close();
        // The glass fill has to cover the tail too. A union keeps the body and
        // tail as one clipped shape, so the blur/rim follow the actual bubble
        // silhouette instead of leaving a solid-colour tail on a glass body.
        if (glass && anchor != null) {
            outerRect.set(left, top, right, bottom);
            combined.reset();
            boolean united = false;
            try {
                united = combined.op(body, tail, Path.Op.UNION)
                        && !combined.isEmpty();
            } catch (Throwable ignored) {
            }
            if (united && drawGlassShape(canvas, combined, outerRect)) {
                return;
            }
        }
        // Solid fallback: draw the tail first and the body over its base. This
        // avoids relying on Path.op(), which can return an empty path on vendor
        // renderers.
        canvas.drawPath(tail, paint);
        if (drawGlassShape(canvas, body, rect)) {
            return;
        }
        canvas.drawPath(body, paint);
    }

    /**
     * Experimental: fill the bubble with a blurred crop of the chat wallpaper,
     * run through the AGSL lens, plus an optional theme-coloured tint.
     */
    private boolean drawGlassShape(Canvas canvas, Path shape, RectF area) {
        if (!glass || anchor == null || area.isEmpty()) {
            return false;
        }
        // RenderNode capture + RenderEffect blur start at API 31; below that
        // the bubble stays an opaque fill instead of throwing every frame.
        if (android.os.Build.VERSION.SDK_INT < 31) {
            return false;
        }
        android.graphics.Bitmap wallpaper = glassWallpaper();
        if (wallpaper == null) {
            if (!glassFallbackLogged) {
                glassFallbackLogged = true;
                android.util.Log.i("WeChatGlass", "bubble glass: no wallpaper bitmap");
            }
            return false;
        }
        try {
            int[] loc = new int[2];
            anchor.getLocationOnScreen(loc);
            int sx = loc[0] + Math.round(area.left);
            int sy = loc[1] + Math.round(area.top);
            int w = Math.round(area.width());
            int h = Math.round(area.height());
            if (w <= 0 || h <= 0) {
                return false;
            }
            float density = anchor.getResources().getDisplayMetrics().density;
            if (glassNode == null || glassDirty || sx != glassX || sy != glassY
                    || w != glassW || h != glassH) {
                buildGlassNode(wallpaper, sx, sy, w, h, density);
                glassX = sx;
                glassY = sy;
                glassW = w;
                glassH = h;
                glassDirty = false;
            }
            int save = canvas.save();
            canvas.clipPath(shape);
            if (glassNode != null) {
                canvas.drawRenderNode(glassNode);
            }
            if (glassTint) {
                Paint tint = new Paint(Paint.ANTI_ALIAS_FLAG);
                tint.setColor((tintColor & 0x00FFFFFF) | (TINT_ALPHA << 24));
                canvas.drawPath(shape, tint);
            }
            if (!ChatBubbleStyler.bubbleNoRim()) {
                Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
                rim.setStyle(Paint.Style.STROKE);
                rim.setStrokeWidth(1.2f * density);
                rim.setColor(0xFF9E9E9E);
                canvas.drawPath(shape, rim);
            }
            canvas.restoreToCount(save);
            return true;
        } catch (Throwable t) {
            // Any drawing failure falls back to the opaque bubble.
            glassNode = null;
            android.util.Log.w("WeChatGlass", "bubble glass draw failed", t);
            return false;
        }
    }

    /** A private copy: WeChat recycles its own wallpaper bitmap at will. */
    private static android.graphics.Bitmap glassWallpaper() {
        android.graphics.Bitmap source =
                com.wechatglass.liquid.LiquidPanelFactory.wallpaperBitmap();
        if (source == null || source.isRecycled()) {
            return null;
        }
        if (glassCopy == null || glassCopy.isRecycled() || glassCopySource != source) {
            try {
                glassCopy = source.copy(android.graphics.Bitmap.Config.ARGB_8888, false);
                glassCopySource = source;
            } catch (Throwable t) {
                glassCopy = null;
                return null;
            }
        }
        return glassCopy == null || glassCopy.isRecycled() ? null : glassCopy;
    }

    private void buildGlassNode(android.graphics.Bitmap wallpaper, int sx, int sy,
                                int w, int h, float density) {
        android.util.DisplayMetrics metrics = anchor.getResources().getDisplayMetrics();
        int screenW = metrics.widthPixels;
        int screenH = metrics.heightPixels;
        float scale = Math.max((float) screenW / wallpaper.getWidth(),
                (float) screenH / wallpaper.getHeight());
        float offsetX = (wallpaper.getWidth() * scale - screenW) / 2f;
        float offsetY = (wallpaper.getHeight() * scale - screenH) / 2f;

        glassNode = new RenderNode("wxBubbleGlass");
        glassNode.setPosition(0, 0, w, h);
        RecordingCanvas rc = glassNode.beginRecording(w, h);
        rc.translate(-offsetX - sx, -offsetY - sy);
        rc.scale(scale, scale);
        rc.drawBitmap(wallpaper, 0, 0, new Paint(Paint.FILTER_BITMAP_FLAG));
        glassNode.endRecording();

        RenderEffect effect = RenderEffect.createBlurEffect(12f * density,
                12f * density, Shader.TileMode.CLAMP);
        if (glassLens == null && android.os.Build.VERSION.SDK_INT >= 33) {
            try {
                glassLens = new RuntimeShader(
                        com.wechatglass.liquid.LiquidPanelFactory.lensShader());
            } catch (Throwable ignored) {
                glassLens = null;
            }
        }
        if (glassLens != null) {
            float refraction = Math.min(24f * density, Math.min(w, h) * 0.45f);
            glassLens.setFloatUniform("size", (float) w, (float) h);
            glassLens.setFloatUniform("offset", 0f, 0f);
            glassLens.setFloatUniform("cornerRadii", radius, radius, radius, radius);
            glassLens.setFloatUniform("refractionHeight", refraction);
            glassLens.setFloatUniform("refractionAmount", -refraction * 1.2f);
            glassLens.setFloatUniform("depthEffect", 0.08f);
            effect = RenderEffect.createChainEffect(
                    RenderEffect.createRuntimeShaderEffect(glassLens, "content"), effect);
        }
        glassNode.setRenderEffect(effect);
    }

    private void logFirstDraw(Rect bounds) {
        if (drawLogged) {
            return;
        }
        drawLogged = true;
        android.util.Log.i("WeChatGlass", "CB drawable draw bounds="
                + bounds.toShortString() + " color=#"
                + Integer.toHexString(color));
    }

    @Override
    public void setAlpha(int alpha) {
        paint.setAlpha(alpha);
    }

    @Override
    public void setColorFilter(ColorFilter colorFilter) {
        paint.setColorFilter(colorFilter);
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
