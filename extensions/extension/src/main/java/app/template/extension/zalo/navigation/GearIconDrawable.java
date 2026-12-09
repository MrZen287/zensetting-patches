package app.template.extension.zalo.navigation;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.util.TypedValue;

/**
 * Crisp Lucide-style gear vector icon with a contrast halo, shared by the main cat wheel and the
 * global gear that covers every other Zalo screen.
 */
final class GearIconDrawable extends Drawable {
    private final int sizePx;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint haloPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();

    GearIconDrawable(Context ctx) {
        this(ctx, dp(ctx, 22));
    }

    GearIconDrawable(Context ctx, int sizePx) {
        this.sizePx = Math.max(1, sizePx);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        haloPaint.setStyle(Paint.Style.STROKE);
        haloPaint.setStrokeCap(Paint.Cap.ROUND);
        haloPaint.setStrokeJoin(Paint.Join.ROUND);
        haloPaint.setColor(0x55000000);
    }

    void setColor(int color) {
        if (paint.getColor() != color) {
            paint.setColor(color);
            invalidateSelf();
        }
    }

    void setHaloColor(int color) {
        if (haloPaint.getColor() != color) {
            haloPaint.setColor(color);
            invalidateSelf();
        }
    }

    @Override public int getIntrinsicWidth() { return sizePx; }
    @Override public int getIntrinsicHeight() { return sizePx; }

    @Override
    public void draw(Canvas canvas) {
        Rect b = getBounds();
        float w = b.width() > 0 ? b.width() : sizePx;
        float h = b.height() > 0 ? b.height() : sizePx;
        float s = Math.min(w, h) / 24f;
        float ox = b.left + (w - 24f * s) * 0.5f;
        float oy = b.top + (h - 24f * s) * 0.5f;
        paint.setStrokeWidth(1.55f * s);
        haloPaint.setStrokeWidth(2.7f * s);
        canvas.save();
        canvas.translate(ox, oy);
        float cx = 12f * s;
        float cy = 12f * s;
        path.reset();
        int teeth = 8;
        float innerR = 6.6f * s;
        float outerR = 9.4f * s;
        for (int i = 0; i < teeth; i++) {
            double a0 = Math.toRadians(i * 45.0 - 11.0);
            double a1 = Math.toRadians(i * 45.0 + 11.0);
            double a2 = Math.toRadians(i * 45.0 + 22.5);
            double a3 = Math.toRadians(i * 45.0 + 34.0);
            float x0 = cx + (float) (Math.cos(a0) * outerR);
            float y0 = cy + (float) (Math.sin(a0) * outerR);
            float x1 = cx + (float) (Math.cos(a1) * outerR);
            float y1 = cy + (float) (Math.sin(a1) * outerR);
            float x2 = cx + (float) (Math.cos(a2) * innerR);
            float y2 = cy + (float) (Math.sin(a2) * innerR);
            float x3 = cx + (float) (Math.cos(a3) * innerR);
            float y3 = cy + (float) (Math.sin(a3) * innerR);
            if (i == 0) path.moveTo(x0, y0);
            else path.lineTo(x0, y0);
            path.lineTo(x1, y1);
            path.lineTo(x2, y2);
            path.lineTo(x3, y3);
        }
        path.close();
        // Pass 1: subtle contrast halo so gear stays legible over any Liquid Glass backdrop
        canvas.drawCircle(cx, cy, 3.2f * s, haloPaint);
        canvas.drawPath(path, haloPaint);
        // Pass 2: crisp main gear stroke
        canvas.drawCircle(cx, cy, 3.2f * s, paint);
        canvas.drawPath(path, paint);
        canvas.restore();
    }

    @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
    @Override public void setColorFilter(ColorFilter cf) { paint.setColorFilter(cf); }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }

    static int dp(Context ctx, float value) {
        return Math.round(TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, value, ctx.getResources().getDisplayMetrics()));
    }
}
