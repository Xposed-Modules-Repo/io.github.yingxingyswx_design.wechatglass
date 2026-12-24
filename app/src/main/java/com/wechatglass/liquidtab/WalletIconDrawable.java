package com.wechatglass.liquidtab;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

/**
 * Material-style account_balance_wallet glyph, drawn directly so it does not
 * depend on vector resource rasterization. Tinted by the hosting ImageView.
 */
final class WalletIconDrawable extends Drawable {

    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF body = new RectF();
    private final RectF flap = new RectF();

    WalletIconDrawable() {
        stroke.setColor(Color.WHITE);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStrokeJoin(Paint.Join.ROUND);
        stroke.setStrokeWidth(1.8f);
        fill.setColor(Color.WHITE);
        fill.setStyle(Paint.Style.FILL);
    }

    @Override
    public void draw(Canvas canvas) {
        Rect b = getBounds();
        if (b.width() <= 0 || b.height() <= 0) {
            return;
        }
        float scale = Math.min(b.width(), b.height()) / 24f;
        int save = canvas.save();
        canvas.translate(b.left + (b.width() - scale * 24f) * 0.5f,
                b.top + (b.height() - scale * 24f) * 0.5f);
        canvas.scale(scale, scale);
        body.set(3f, 5f, 21f, 19f);
        Path path = new Path();
        path.addRoundRect(body, 2.6f, 2.6f, Path.Direction.CW);
        canvas.drawPath(path, stroke);
        flap.set(13.5f, 8.5f, 21f, 15.5f);
        path.reset();
        path.addRoundRect(flap, 1.8f, 1.8f, Path.Direction.CW);
        canvas.drawPath(path, stroke);
        canvas.drawCircle(17.1f, 12f, 1.05f, fill);
        canvas.restoreToCount(save);
    }

    @Override
    public void setAlpha(int alpha) {
        stroke.setAlpha(alpha);
        fill.setAlpha(alpha);
        invalidateSelf();
    }

    @Override
    public void setColorFilter(ColorFilter colorFilter) {
        stroke.setColorFilter(colorFilter);
        fill.setColorFilter(colorFilter);
        invalidateSelf();
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
