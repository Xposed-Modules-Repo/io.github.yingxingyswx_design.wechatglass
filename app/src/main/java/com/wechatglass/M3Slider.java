package com.wechatglass;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

import com.wechatglass.m3.M3ColorScheme;
import com.wechatglass.m3.M3Theme;

/**
 * Material 3 Expressive slider: a 16dp rounded track with a thin vertical
 * handle (4dp x 44dp), active portion in the primary colour.
 *
 * <p>The value is reported while dragging (fromUser=false) so the label can
 * follow, and once on release (fromUser=true) so callers only persist then.
 */
final class M3Slider extends View {

    interface OnChange {
        void onChanged(int value, boolean committed);
    }

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final M3ColorScheme scheme;
    private final int min;
    private final int max;
    private int value;
    private OnChange listener;

    M3Slider(Context context, int min, int max, int value) {
        super(context);
        this.scheme = M3Theme.colors(context);
        this.min = min;
        this.max = Math.max(min + 1, max);
        this.value = Math.max(min, Math.min(this.max, value));
        setClickable(true);
        setFocusable(true);
    }

    void setOnChange(OnChange onChange) {
        this.listener = onChange;
    }

    void setValue(int value) {
        this.value = Math.max(min, Math.min(max, value));
        invalidate();
    }

    int value() {
        return value;
    }

    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = MeasureSpec.getSize(widthMeasureSpec);
        setMeasuredDimension(width, Math.round(dp(56f)));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float trackHeight = dp(16f);
        float handleWidth = dp(4f);
        float handleHeight = dp(44f);
        float cy = getHeight() / 2f;
        float left = dp(8f);
        float right = getWidth() - dp(8f);
        if (right <= left) {
            return;
        }
        float t = (value - min) / (float) (max - min);
        float handleX = left + (right - left) * t;
        boolean miuix = Miuix.enabled(getContext());

        // Inactive track.
        rect.set(left, cy - trackHeight / 2f, right, cy + trackHeight / 2f);
        paint.setColor(miuix
                ? (Miuix.dark(getContext()) ? 0xFF2C2C2F : 0xFFE4E4E8)
                : scheme.surfaceContainerHighest);
        canvas.drawRoundRect(rect, trackHeight / 2f, trackHeight / 2f, paint);

        // Active track.
        if (handleX > left) {
            rect.set(left, cy - trackHeight / 2f, handleX, cy + trackHeight / 2f);
            paint.setColor(miuix ? Miuix.accent(getContext()) : scheme.primary);
            canvas.drawRoundRect(rect, trackHeight / 2f, trackHeight / 2f, paint);
        }

        // Handle: a thin vertical pill.
        rect.set(handleX - handleWidth / 2f, cy - handleHeight / 2f,
                handleX + handleWidth / 2f, cy + handleHeight / 2f);
        paint.setColor(miuix ? Miuix.text(getContext()) : scheme.onSurface);
        canvas.drawRoundRect(rect, handleWidth / 2f, handleWidth / 2f, paint);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN
                || event.getActionMasked() == MotionEvent.ACTION_MOVE
                || event.getActionMasked() == MotionEvent.ACTION_UP) {
            float left = dp(8f);
            float right = getWidth() - dp(8f);
            if (right <= left) {
                return true;
            }
            float t = (event.getX() - left) / (right - left);
            t = Math.max(0f, Math.min(1f, t));
            int next = Math.round(min + t * (max - min));
            if (next != value) {
                value = next;
                invalidate();
                if (listener != null) {
                    listener.onChanged(value, false);
                }
            }
            if (event.getActionMasked() == MotionEvent.ACTION_UP) {
                performClick();
                if (listener != null) {
                    listener.onChanged(value, true);
                }
            }
            return true;
        }
        return super.onTouchEvent(event);
    }

    @Override
    public boolean performClick() {
        super.performClick();
        return true;
    }
}
