package app.template.extension.zalo.navigation;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;

/**
 * Crisp high-contrast vector icon set for the quick-action circles, shared by the main cat wheel
 * and the global gear.
 */
final class MenuIconDrawable extends Drawable {
    static final int KIND_ZALO_SETTINGS = 0;
    static final int KIND_ZEN_SETTINGS = 1;
    static final int KIND_GLASS = 2;
    static final int KIND_RECORDINGS = 3;

    private final int kind;
    private final int sizePx;
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();

    MenuIconDrawable(Context ctx, int kind) {
        this(ctx, kind, GearIconDrawable.dp(ctx, 19));
    }

    MenuIconDrawable(Context ctx, int kind, int sizePx) {
        this.kind = kind;
        this.sizePx = Math.max(1, sizePx);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStrokeJoin(Paint.Join.ROUND);
        fill.setStyle(Paint.Style.FILL);
    }

    void setColor(int color) {
        if (stroke.getColor() != color) {
            stroke.setColor(color);
            fill.setColor(color);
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
        stroke.setStrokeWidth(2.0f * s);
        canvas.save();
        canvas.translate(ox, oy);
        switch (kind) {
            case KIND_ZALO_SETTINGS -> {
                // Clean hexagonal nut / Zalo system settings icon with crisp inner ring
                path.reset();
                float cx = 12f * s, cy = 12f * s, r = 8.6f * s;
                for (int i = 0; i < 6; i++) {
                    double a = Math.toRadians(i * 60.0 - 30.0);
                    float px = cx + (float) (Math.cos(a) * r);
                    float py = cy + (float) (Math.sin(a) * r);
                    if (i == 0) path.moveTo(px, py);
                    else path.lineTo(px, py);
                }
                path.close();
                canvas.drawPath(path, stroke);
                canvas.drawCircle(cx, cy, 3.1f * s, stroke);
                canvas.drawCircle(cx, cy, 1.1f * s, fill);
            }
            case KIND_ZEN_SETTINGS -> {
                // Balanced 3-row slider knobs with solid filled thumbs for unmistakable contrast
                canvas.drawLine(4f * s, 6.5f * s, 20f * s, 6.5f * s, stroke);
                canvas.drawCircle(9f * s, 6.5f * s, 2.4f * s, fill);
                canvas.drawLine(4f * s, 12f * s, 20f * s, 12f * s, stroke);
                canvas.drawCircle(15f * s, 12f * s, 2.4f * s, fill);
                canvas.drawLine(4f * s, 17.5f * s, 20f * s, 17.5f * s, stroke);
                canvas.drawCircle(10f * s, 17.5f * s, 2.4f * s, fill);
            }
            case KIND_GLASS -> {
                // Liquid crystal droplet with inner specular glint
                path.reset();
                path.moveTo(12f * s, 3.2f * s);
                path.cubicTo(12f * s, 3.2f * s, 18.5f * s, 10.2f * s, 18.5f * s, 14.4f * s);
                path.arcTo(5.5f * s, 7.9f * s, 18.5f * s, 20.9f * s, 0f, 180f, false);
                path.cubicTo(5.5f * s, 10.2f * s, 12f * s, 3.2f * s, 12f * s, 3.2f * s);
                path.close();
                canvas.drawPath(path, stroke);
                path.reset();
                path.addArc(8.2f * s, 11.2f * s, 15.8f * s, 18.4f * s, 115f, 55f);
                canvas.drawPath(path, stroke);
            }
            case KIND_RECORDINGS -> {
                // Crisp multi-bar waveform with rounded caps
                canvas.drawLine(4.2f * s, 10f * s, 4.2f * s, 14f * s, stroke);
                canvas.drawLine(8.1f * s, 6.2f * s, 8.1f * s, 17.8f * s, stroke);
                canvas.drawLine(12f * s, 3.5f * s, 12f * s, 20.5f * s, stroke);
                canvas.drawLine(15.9f * s, 7f * s, 15.9f * s, 17f * s, stroke);
                canvas.drawLine(19.8f * s, 9.5f * s, 19.8f * s, 14.5f * s, stroke);
            }
            default -> { }
        }
        canvas.restore();
    }

    @Override public void setAlpha(int alpha) { stroke.setAlpha(alpha); fill.setAlpha(alpha); }
    @Override public void setColorFilter(ColorFilter cf) { stroke.setColorFilter(cf); fill.setColorFilter(cf); }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
