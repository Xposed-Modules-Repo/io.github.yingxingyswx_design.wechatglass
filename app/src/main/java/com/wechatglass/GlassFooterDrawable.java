package com.wechatglass;

import android.graphics.Canvas;
import android.graphics.Path;
import android.graphics.RecordingCanvas;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;

final class GlassFooterDrawable extends Drawable {
    private final View footer;
    private final View anchor;
    private ViewGroup backdrop;
    private RenderNode node;
    private RenderEffect effect;
    private int lastBlur = -1;
    private final Path shape = new Path();
    private final android.graphics.Paint tintPaint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final float[] radii = new float[8];
    /** Negative means "half the height", i.e. the resting capsule. */
    private float radiusTop = -1f;
    private float radiusBottom = -1f;

    GlassFooterDrawable(View footer, View anchor, ViewGroup backdrop) {
        this.footer = footer;
        this.anchor = anchor;
        this.backdrop = backdrop;
    }

    /**
     * The capture source. Must be the chat content container (wallpaper + list),
     * not the message list alone: the list has no wallpaper, so the input glass
     * would never show it.
     */
    void setBackdrop(ViewGroup backdrop) {
        if (this.backdrop == backdrop) {
            return;
        }
        this.backdrop = backdrop;
        invalidateSelf();
    }

    /**
     * Corner radii. With a panel open the input row is the top half of one card,
     * so its bottom corners have to square off against the panel below it.
     */
    void setRadii(float top, float bottom) {
        if (radiusTop == top && radiusBottom == bottom) {
            return;
        }
        radiusTop = top;
        radiusBottom = bottom;
        invalidateSelf();
    }

    @Override
    public void draw(Canvas canvas) {
        int[] fdl = new int[2];
        footer.getLocationOnScreen(fdl);
        android.util.Log.i("WeChatGlass", "GF draw anchor=" + anchor.getClass().getSimpleName()
                + " a=" + anchor.getWidth() + "x" + anchor.getHeight()
                + " footerAt=" + fdl[0] + "," + fdl[1]);
        int width = anchor.getWidth();
        // The drawable's geometry is the anchor's own geometry. Do not clamp
        // it to displayMetrics.heightPixels - anchorY: that is the window's
        // visible bottom, which shrinks during the first IME/edge-to-edge
        // layout pass and cropped the 125px input glass to 64px.
        int height = anchor.getHeight();
        if (Build.VERSION.SDK_INT < 31 || backdrop == null || width <= 0 || height <= 0) {
            return;
        }
        android.util.Log.i("WeChatGlass", "footer drawable called anchor=" + anchor.getClass().getSimpleName()
                + " w=" + width + " h=" + height);
        int[] fl = new int[2];
        footer.getLocationOnScreen(fl);
        int[] al = new int[2];
        anchor.getLocationOnScreen(al);
        if (node == null) {
            node = new RenderNode("wxGlassFooter");
        }
        node.setPosition(0, 0, width, height);
        RecordingCanvas rc = node.beginRecording(width, height);
        rc.drawColor(0x00000000);
        Backdrop.draw(rc, backdrop, al[0], al[1], width, height);
        node.endRecording();
        android.util.Log.i("WeChatGlass", "GF cap hasList=" + node.hasDisplayList()
                + " " + width + "x" + height);
        if (effect == null || lastBlur != HookConfig.glassBlur(footer.getContext())) {
            lastBlur = HookConfig.glassBlur(footer.getContext());
            float blur = lastBlur * footer.getResources().getDisplayMetrics().density;
            effect = RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.CLAMP);
        }
        node.setRenderEffect(effect);
        float radius = height / 2f;
        float top = radiusTop >= 0f ? radiusTop : radius;
        float bottom = radiusBottom >= 0f ? radiusBottom : radius;
        radii[0] = top;
        radii[1] = top;
        radii[2] = top;
        radii[3] = top;
        radii[4] = bottom;
        radii[5] = bottom;
        radii[6] = bottom;
        radii[7] = bottom;
        shape.reset();
        rect.set(0, 0, width, height);
        shape.addRoundRect(rect, radii, Path.Direction.CW);
        android.graphics.Rect cb = new android.graphics.Rect();
        canvas.getClipBounds(cb);
        android.util.Log.i("WeChatGlass", "draw diag anchor=" + anchor.getClass().getSimpleName()
                + " aLoc=" + al[0] + "," + al[1] + " hw=" + width + "x" + height
                + " clip=" + cb + " host=" + footer.getClass().getSimpleName());
        int save = canvas.save();
        canvas.translate(al[0] - fl[0], al[1] - fl[1]);
        canvas.clipPath(shape);
        canvas.drawRenderNode(node);
        // faint glass dye: white in light mode, black in dark mode
        tintPaint.setStyle(android.graphics.Paint.Style.FILL);
        tintPaint.setColor(Ui.isNight(footer.getContext()) ? 0x33000000 : 0x33FFFFFF);
        canvas.drawPath(shape, tintPaint);
        // The outline is drawn by the LiquidGlassPanel rim, so no second stroke
        // here: two nearly identical capsules looked like a double border.
        tintPaint.setStyle(android.graphics.Paint.Style.FILL);
        canvas.restoreToCount(save);
    }

    @Override public void setAlpha(int alpha) { }
    @Override public void setColorFilter(android.graphics.ColorFilter filter) { }
    @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
}
