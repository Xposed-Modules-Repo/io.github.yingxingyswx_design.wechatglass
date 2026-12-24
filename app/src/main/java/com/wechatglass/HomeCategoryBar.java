package com.wechatglass;

import android.content.Context;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import com.wechatglass.liquidnav.LiquidCategoryBarView;

/**
 * The home category switch: 好友 / 群聊 / 微信 as one AndroidLiquidGlass capsule.
 *
 * <p>The visual implementation lives in {@link LiquidCategoryBarView}. Keeping
 * this small Java facade preserves the existing HomeGlassHook integration.
 */
final class HomeCategoryBar extends FrameLayout {

    static final int HEIGHT_DP = 40;

    interface OnSelect {
        void onSelect(int mode);
    }

    private final LiquidCategoryBarView content;
    private final int desiredWidth;
    private OnSelect onSelect;

    HomeCategoryBar(Context context, ViewGroup backdrop, boolean night,
                    String[] labels, int mode) {
        super(context);
        setClipChildren(false);
        setClipToPadding(false);

        // HomeGlassHook measures this view with an UNSPECIFIED width. ComposeView
        // cannot report a useful intrinsic width there, so give the frame a
        // label-derived minimum width first; otherwise the switch collapses into
        // a thin vertical pill.
        desiredWidth = measureLabels(context, labels);
        setMinimumWidth(desiredWidth);

        com.wechatglass.m3.M3ColorScheme scheme =
                com.wechatglass.m3.M3Theme.colors(context);
        content = new LiquidCategoryBarView(context, backdrop, labels, mode, night,
                scheme.primary, scheme.onPrimary,
                night ? 0xFFE8E8E8 : 0xFF333333);
        content.setOnCategorySelected(new LiquidCategoryBarView.OnCategorySelected() {
            @Override
            public void onCategorySelected(int index) {
                if (onSelect != null) {
                    onSelect.onSelect(index);
                }
            }
        });
        addView(content, new LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
    }

    void setOnSelect(OnSelect listener) {
        onSelect = listener;
    }

    int mode() {
        return content.mode();
    }

    void setNight(boolean night) {
        content.setNight(night);
    }

    void refreshBackdrop() {
        content.refreshBackdrop();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        // ComposeView has no useful intrinsic width under an UNSPECIFIED
        // measure (and fills whatever maxWidth it is given), so the host must
        // report the label-derived width itself. Otherwise HomeGlassHook sees
        // the whole screen width and the switch stretches across the top bar.
        int mode = View.MeasureSpec.getMode(widthMeasureSpec);
        int target = desiredWidth;
        if (mode != View.MeasureSpec.UNSPECIFIED) {
            target = Math.min(target, View.MeasureSpec.getSize(widthMeasureSpec));
        }
        widthMeasureSpec = View.MeasureSpec.makeMeasureSpec(target,
                View.MeasureSpec.EXACTLY);
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
    }

    private static int measureLabels(Context context, String[] labels) {
        float density = context.getResources().getDisplayMetrics().density;
        float scaledDensity = context.getResources().getDisplayMetrics().scaledDensity;
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        paint.setTextSize(13f * scaledDensity);
        float total = 8f * density;
        for (String label : labels) {
            float text = label == null ? 0f : paint.measureText(label);
            total += Math.max(48f * density, text + 16f * density);
        }
        return Math.round(total);
    }
}
