package app.template.extension.zalo.call;

import android.app.Activity;
import android.view.View;
import android.widget.FrameLayout;
import app.template.extension.zalo.buglog.NezumiLog;
import app.template.extension.zalo.buglog.Patch;
import app.template.extension.zalo.shared.ZaloEnv;

/** Positions the recording curve underneath Zalo's active call timer. */
public final class CallRecordingUi {
    private static final String TAG = "zensetting-recording-curve";
    private CallRecordingUi() {}

    public static void attach(View minimize) {
        try {
            if (minimize == null || !(minimize.getParent() instanceof FrameLayout)) return;
            FrameLayout root = (FrameLayout) minimize.getParent();
            Activity activity = ZaloEnv.activityOf(minimize.getContext());
            if (activity == null) return;
            View previous = root.findViewWithTag(TAG);
            if (previous instanceof RecordingCurve) return;

            float density = root.getResources().getDisplayMetrics().density;
            int width = Math.round(104 * density);
            int height = Math.round(28 * density);
            int gap = Math.round(3 * density);
            RecordingCurve curve = new RecordingCurve(activity);
            curve.setTag(TAG);
            curve.setContentDescription("Đang ghi âm");
            curve.setVisibility(View.INVISIBLE);
            root.addView(curve, new FrameLayout.LayoutParams(width, height));

            int[] rootPosition = new int[2];
            int[] timerPosition = new int[2];
            Runnable tick = new Runnable() {
                @Override public void run() {
                    if (curve.getParent() != root || !curve.isAttachedToWindow()) return;
                    if (CallRecorder.isRecording()) {
                        View timer = findTimer(activity, "call_vidElapsedTime");
                        if (timer == null || !timer.isShown()) timer = findTimer(activity, "call_audio_elapsed_time");
                        if (timer != null && timer.isShown() && timer.getHeight() > 0) {
                            root.getLocationInWindow(rootPosition);
                            timer.getLocationInWindow(timerPosition);
                            float x = timerPosition[0] - rootPosition[0] + (timer.getWidth() - width) / 2f;
                            float y = timerPosition[1] - rootPosition[1] + timer.getHeight() + gap;
                            curve.setTranslationX(Math.max(0, Math.min(x, root.getWidth() - width)));
                            curve.setTranslationY(y);
                            curve.setVisibility(View.VISIBLE);
                            curve.invalidate();
                        } else {
                            curve.setVisibility(View.INVISIBLE);
                        }
                    } else {
                        curve.setVisibility(View.INVISIBLE);
                    }
                    curve.postDelayed(this, 150);
                }
            };
            curve.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                @Override public void onViewAttachedToWindow(View view) { view.post(tick); }
                @Override public void onViewDetachedFromWindow(View view) { view.removeCallbacks(tick); }
            });
            if (curve.isAttachedToWindow()) curve.post(tick);
        } catch (RuntimeException | LinkageError failure) {
            NezumiLog.w(Patch.CALL_RECORDING, TAG, "Could not attach call indicator", failure);
        }
    }

    private static View findTimer(Activity activity, String name) {
        int id = activity.getResources().getIdentifier(name, "id", activity.getPackageName());
        return id == 0 ? null : activity.findViewById(id);
    }
}
