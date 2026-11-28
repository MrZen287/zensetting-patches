package app.template.extension.zalo.call;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PathMeasure;
import android.widget.TextView;

final class RecordingCurve extends TextView {
    private final Path curve = new Path();
    private final PathMeasure measure;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float[] dot = new float[2];

    RecordingCurve(Context context) {
        super(context);
        float density = getResources().getDisplayMetrics().density;
        setMinimumWidth(Math.round(104 * density));
        setMinimumHeight(Math.round(28 * density));
        curve.moveTo(5, 33);
        curve.cubicTo(13, 2, 22, 0, 27, 18);
        curve.cubicTo(32, 36, 39, 39, 48, 25);
        curve.cubicTo(57, 11, 68, 11, 76, 26);
        curve.cubicTo(84, 41, 89, 35, 99, 24);
        curve.cubicTo(109, 13, 115, 21, 124, 27);
        curve.cubicTo(133, 33, 133, 25, 136, 22);
        measure = new PathMeasure(curve, false);
    }

    @Override protected void onDraw(Canvas canvas) {
        float scale = Math.min(getWidth() / 140f, getHeight() / 40f);
        if (scale <= 0) return;
        int state = canvas.save();
        canvas.translate((getWidth() - 140 * scale) / 2, (getHeight() - 40 * scale) / 2);
        canvas.scale(scale, scale);
        paint.setColor(0xFF49AAFF);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2.8f);
        paint.setStrokeCap(Paint.Cap.ROUND);
        canvas.drawPath(curve, paint);
        float fraction = Math.max(0, CallRecorder.elapsedMs()) % 2000 / 2000f;
        if (measure.getPosTan(fraction * measure.getLength(), dot, null)) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xFFFF5059);
            canvas.drawCircle(dot[0], dot[1], 3.4f, paint);
        }
        canvas.restoreToCount(state);
        if (isShown() && CallRecorder.isRecording()) postInvalidateOnAnimation();
    }
}
