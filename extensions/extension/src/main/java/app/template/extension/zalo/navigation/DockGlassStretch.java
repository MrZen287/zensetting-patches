package app.template.extension.zalo.navigation;

import android.animation.ValueAnimator;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;

import java.util.WeakHashMap;

/**
 * Makes the dock glass react to a press like a soft pad: it stretches 40% while the finger is down (and stays
 * stretched for the whole drag), then springs back with two small bounces once released.
 *
 * <p>The listener only observes; it never consumes a touch, so Zalo's own dock taps and the drag gesture keep
 * working exactly as before.
 */
final class DockGlassStretch {
    private DockGlassStretch() { }

    private static final float PRESSED_SCALE = 1.40f;
    private static final long STRETCH_MS = 130L;
    private static final long BOUNCE_MS = 260L;

    private static final WeakHashMap<View, Boolean> INSTALLED = new WeakHashMap<>();

    static void install(View glass, View dock) {
        if (glass == null || dock == null) return;
        if (INSTALLED.containsKey(dock)) return;
        INSTALLED.put(dock, Boolean.TRUE);
        glass.setPivotX(glass.getWidth() * 0.5f);
        glass.setPivotY(glass.getHeight());
        attach(dock, glass);
    }

    /**
     * Tabs are children, so a touch never reaches the dock container's own listener. Attach the observer to every
     * descendant as well; each one returns false, which keeps Zalo's click and the drag gesture untouched.
     */
    private static void attach(View view, View glass) {
        view.setOnTouchListener((v, event) -> {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN -> stretch(glass);
                case MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> release(glass);
                default -> { }
            }
            return false;
        });
        if (view instanceof android.view.ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                attach(group.getChildAt(i), glass);
            }
        }
    }

    private static void stretch(View glass) {
        if (!ValueAnimator.areAnimatorsEnabled()) {
            glass.setScaleX(PRESSED_SCALE);
            glass.setScaleY(PRESSED_SCALE);
            return;
        }
        glass.animate().cancel();
        glass.animate()
            .scaleX(PRESSED_SCALE)
            .scaleY(PRESSED_SCALE)
            .setDuration(STRETCH_MS)
            .setInterpolator(new DecelerateInterpolator(1.4f))
            .start();
    }

    private static void release(View glass) {
        if (!ValueAnimator.areAnimatorsEnabled()) {
            glass.setScaleX(1f);
            glass.setScaleY(1f);
            return;
        }
        glass.animate().cancel();
        // One overshooting pass down to 1.0 gives the two soft bounces before it settles.
        glass.animate()
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(BOUNCE_MS)
            .setInterpolator(new OvershootInterpolator(2.6f))
            .start();
    }
}
