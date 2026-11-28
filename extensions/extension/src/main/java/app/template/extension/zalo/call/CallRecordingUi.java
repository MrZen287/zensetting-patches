package app.template.extension.zalo.call;

import android.graphics.ColorFilter;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.widget.ImageView;

/** Updates the native call watermark only while an audio recording is active. */
public final class CallRecordingUi {
    private CallRecordingUi() {}

    public static void attach(View view) {
        if (!(view instanceof ImageView)) return;
        ImageView logo = (ImageView) view;
        GradientDrawable glow = new GradientDrawable();
        glow.setGradientType(GradientDrawable.RADIAL_GRADIENT);
        glow.setColors(new int[] {0x40FF3548, 0x00FF3548});
        Runnable tick = new Runnable() {
            private boolean active;
            private ColorFilter original;

            private void restore() {
                if (!active) return;
                logo.getOverlay().remove(glow);
                logo.setColorFilter(original);
                active = false;
            }

            @Override public void run() {
                if (!logo.isAttachedToWindow()) {
                    restore();
                    return;
                }
                if (logo.isShown() && logo.getWidth() > 0 && CallRecorder.isRecording()) {
                    if (!active) {
                        original = logo.getColorFilter();
                        logo.getOverlay().add(glow);
                        active = true;
                    }
                    float phase = CallRecorder.elapsedMs() % 1400 / 1400f;
                    float pulse = (1 - (float) Math.cos(phase * 2 * Math.PI)) / 2;
                    int tint = android.graphics.Color.rgb(255, 48 + Math.round((1-pulse)*100), 62 + Math.round((1-pulse)*92));
                    logo.setColorFilter(tint);
                    glow.setBounds(0, 0, logo.getWidth(), logo.getHeight());
                    glow.setGradientRadius(Math.max(1, logo.getWidth() / 2f));
                    glow.setAlpha(100 + Math.round(110 * pulse));
                } else {
                    restore();
                }
                logo.postDelayed(this, active ? 70 : 220);
            }
        };
        logo.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View v) { v.post(tick); }
            @Override public void onViewDetachedFromWindow(View v) {
                v.removeCallbacks(tick);
                tick.run();
            }
        });
        if (logo.isAttachedToWindow()) logo.post(tick);
    }
}
