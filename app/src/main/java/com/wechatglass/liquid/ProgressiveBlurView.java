package com.wechatglass.liquid;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RecordingCanvas;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.graphics.Shader;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;

import java.lang.ref.WeakReference;

/**
 * Top-down progressive blur surface (API 31+, inspired by MrSluffy/blur-engine):
 * records the backdrop into a RenderNode with RenderEffect blur, then masks it
 * with a vertical DST_IN gradient so the blur fades smoothly into clear content.
 */
final class ProgressiveBlurView extends View {

    private static final float DEFAULT_BLUR_DP = 16f;

    private final WeakReference<ViewGroup> mBackdropRef;
    private final float mBlurPx;
    private final boolean mBottomUp;
    private boolean mNight;

    private final RenderNode mNode = new RenderNode("wxProgressiveBlur");
    private RenderEffect mBlurEffect;
    private final Paint mMaskPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int mMaskH;

    private final int[] mSelf = new int[2];
    private final int[] mCapturedAt = new int[2];
    private final int[] mProbe = new int[2];
    private boolean mCaptured;
    private boolean mRecapturedLastFrame;

    private final ViewTreeObserver.OnDrawListener mStaleCheck = () -> {
        if (backdropStale()) {
            invalidate();
        }
    };

    ProgressiveBlurView(Context ctx, ViewGroup backdrop, boolean night,
                        float blurDp, boolean bottomUp) {
        super(ctx);
        mBackdropRef = new WeakReference<>(backdrop);
        float density = ctx.getResources().getDisplayMetrics().density;
        mBlurPx = Math.max(1f, (blurDp > 0f ? blurDp : DEFAULT_BLUR_DP) * density);
        mNight = night;
        mBottomUp = bottomUp;
        mMaskPaint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
        setClickable(false);
        setFocusable(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        setWillNotDraw(false);
    }

    void setNight(boolean night) {
        if (mNight != night) {
            mNight = night;
            mCaptured = false;
            invalidate();
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        getViewTreeObserver().addOnDrawListener(mStaleCheck);
    }

    @Override
    protected void onDetachedFromWindow() {
        getViewTreeObserver().removeOnDrawListener(mStaleCheck);
        super.onDetachedFromWindow();
    }

    private boolean backdropStale() {
        ViewGroup backdrop = mBackdropRef.get();
        if (Build.VERSION.SDK_INT < 31 || backdrop == null
                || getWidth() <= 0 || getHeight() <= 0
                || !isShown() || getAlpha() == 0f || !backdrop.isShown()) {
            mCaptured = false;
            mRecapturedLastFrame = false;
            return false;
        }
        boolean stale = !mCaptured || !mRecapturedLastFrame || backdrop.isDirty();
        if (!stale) {
            ViewGeom.unscaledScreenPos(this, mProbe);
            stale = mProbe[0] != mCapturedAt[0] || mProbe[1] != mCapturedAt[1];
        }
        mRecapturedLastFrame = stale;
        return stale;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (Build.VERSION.SDK_INT < 31 || !canvas.isHardwareAccelerated()) {
            return;
        }
        int w = getWidth();
        int h = getHeight();
        ViewGroup backdrop = mBackdropRef.get();
        if (w <= 0 || h <= 0 || backdrop == null || backdrop.getWidth() <= 0) {
            return;
        }

        mCaptured = true;
        ViewGeom.unscaledScreenPos(this, mSelf);
        mCapturedAt[0] = mSelf[0];
        mCapturedAt[1] = mSelf[1];

        mNode.setPosition(0, 0, w, h);
        RecordingCanvas rc = mNode.beginRecording(w, h);
        try {
            Backdrop.draw(rc, backdrop, mNight, mSelf[0], mSelf[1], w, h);
        } finally {
            mNode.endRecording();
        }

        if (mBlurEffect == null) {
            mBlurEffect = RenderEffect.createBlurEffect(
                    mBlurPx, mBlurPx, Shader.TileMode.CLAMP);
        }
        mNode.setRenderEffect(mBlurEffect);

        if (mMaskH != h) {
            mMaskH = h;
            int[] colors = mBottomUp
                    ? new int[]{0x00FFFFFF, 0xCCFFFFFF, 0xFFFFFFFF}
                    : new int[]{0xFFFFFFFF, 0xCCFFFFFF, 0x00FFFFFF};
            float[] stops = mBottomUp
                    ? new float[]{0f, 0.45f, 1f}
                    : new float[]{0f, 0.55f, 1f};
            mMaskPaint.setShader(new LinearGradient(
                    0f, 0f, 0f, h, colors, stops, Shader.TileMode.CLAMP));
        }

        int save = canvas.saveLayer(0f, 0f, w, h, null);
        canvas.drawRenderNode(mNode);
        canvas.drawRect(0f, 0f, w, h, mMaskPaint);
        canvas.restoreToCount(save);
    }
}
