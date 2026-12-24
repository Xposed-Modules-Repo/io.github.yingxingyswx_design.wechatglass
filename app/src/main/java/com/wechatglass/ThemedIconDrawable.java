package com.wechatglass;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

/**
 * A themed (Material Symbols style) glyph: an outlined gift card with a ribbon
 * and bow, drawn in a single flat colour.
 *
 * <p>Used for the red-packet / transfer card icon, replacing WeChat's colourful
 * bitmap with a simple monochrome symbol that follows the bubble's text colour.
 */
final class ThemedIconDrawable extends Drawable {

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF rect = new RectF();
    private final float strokeUnits;

    ThemedIconDrawable(int color) {
        this(color, 1.9f);
    }

    ThemedIconDrawable(int color, float strokeUnits) {
        this.strokeUnits = strokeUnits;
        paint.setColor(color);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
    }

    @Override
    public void draw(Canvas canvas) {
        Rect bounds = getBounds();
        if (bounds.isEmpty()) {
            return;
        }
        float scale = Math.min(bounds.width(), bounds.height()) / 24f;
        canvas.save();
        canvas.translate(bounds.left, bounds.top);
        canvas.scale(scale, scale);
        paint.setStrokeWidth(strokeUnits);

        // Gift card body.
        rect.set(3f, 7.5f, 21f, 20f);
        canvas.drawRoundRect(rect, 2.2f, 2.2f, paint);
        // Ribbon.
        canvas.drawLine(12f, 7.5f, 12f, 20f, paint);

        // Bow: two loops plus the knot.
        path.reset();
        path.addCircle(9.2f, 5.4f, 2.1f, Path.Direction.CW);
        path.addCircle(14.8f, 5.4f, 2.1f, Path.Direction.CW);
        canvas.drawPath(path, paint);
        canvas.drawCircle(12f, 7.4f, 0.9f, paint);

        canvas.restore();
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
