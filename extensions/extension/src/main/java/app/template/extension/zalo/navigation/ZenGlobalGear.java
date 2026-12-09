package app.template.extension.zalo.navigation;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.WindowInsets;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.lang.ref.WeakReference;
import java.util.WeakHashMap;

import app.template.extension.zalo.call.RecordingLibrary;
import app.template.extension.zalo.settings.RestartPrompt;
import app.template.extension.zalo.settings.ZenPrefs;
import app.template.extension.zalo.settings.ZenSettingsPage;
import app.template.extension.zalo.ui.ZaloUi;

/**
 * Absolute-coverage Zen gear: a lightweight floating gear plus the same 4 quick actions attached to
 * the content view of every Zalo screen outside the main tab frame (which keeps its own cat wheel).
 *
 * <p>Behaviour: the gear is fully visible when a screen opens, fades away after 3 seconds, comes
 * back while the list is pulled down (scroll towards the top end) and recedes when the list is
 * swiped up — identical to the cat wheel on the main screen, minus the cat.
 */
public final class ZenGlobalGear implements Application.ActivityLifecycleCallbacks {
    private static final int GEAR_DP = 42;
    private static final int ICON_DP = 21;
    private static final int ROW_HEIGHT_DP = 38;
    private static final int ROW_GAP_DP = 8;
    private static final int EDGE_DP = 14;
    private static final int REST_BOTTOM_DP = 78;
    private static final int HIDE_DISTANCE_DP = 54;
    private static final long AUTO_HIDE_MS = 3_000L;

    private static final String[] TITLES = {
        "Cài đặt Zalo",
        "Cài đặt Zen",
        "Liquid Glass",
        "Danh sách ghi âm"
    };

    private static final int[] KINDS = {
        MenuIconDrawable.KIND_ZALO_SETTINGS,
        MenuIconDrawable.KIND_ZEN_SETTINGS,
        MenuIconDrawable.KIND_GLASS,
        MenuIconDrawable.KIND_RECORDINGS
    };

    private static ZenGlobalGear instance;
    private static WeakReference<Activity> mainScreen;

    private final WeakHashMap<Activity, Host> hosts = new WeakHashMap<>();

    private ZenGlobalGear() { }

    /** Called once per process from the application bootstrap. */
    public static void register(Application application) {
        if (application == null || instance != null) return;
        instance = new ZenGlobalGear();
        application.registerActivityLifecycleCallbacks(instance);
    }

    /** The main tab screen already carries the cat wheel inside its own frame. */
    public static void markMainScreen(Activity activity) {
        if (activity != null) mainScreen = new WeakReference<>(activity);
    }

    @Override public void onActivityCreated(Activity activity, Bundle state) { }

    @Override public void onActivityStarted(Activity activity) { }

    @Override public void onActivityResumed(Activity activity) {
        try {
            if (activity == null || activity.isFinishing() || isMainScreen(activity)) return;
            Host host = hosts.get(activity);
            if (host == null) {
                host = Host.attach(activity);
                if (host == null) return;
                hosts.put(activity, host);
            }
            host.onScreenShown();
        } catch (RuntimeException | LinkageError ignored) {
            // A floating shortcut must never break the host screen.
        }
    }

    @Override public void onActivityPaused(Activity activity) {
        Host host = activity == null ? null : hosts.get(activity);
        if (host != null) host.collapseNow();
    }

    @Override public void onActivityStopped(Activity activity) { }

    @Override public void onActivitySaveInstanceState(Activity activity, Bundle state) { }

    @Override public void onActivityDestroyed(Activity activity) {
        Host host = activity == null ? null : hosts.remove(activity);
        if (host != null) host.dispose();
    }

    private static boolean isMainScreen(Activity activity) {
        WeakReference<Activity> reference = mainScreen;
        if (reference != null && reference.get() == activity) return true;
        View decor;
        try {
            decor = activity.getWindow() == null ? null : activity.getWindow().getDecorView();
        } catch (RuntimeException failure) {
            return true;
        }
        if (decor == null) return true;
        int id = decor.getResources().getIdentifier("sliding_tabs", "id", activity.getPackageName());
        return id != 0 && decor.findViewById(id) != null;
    }

    private static int dp(Context ctx, float value) {
        return Math.round(dpf(ctx, value));
    }

    private static float dpf(Context ctx, float value) {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, value, ctx.getResources().getDisplayMetrics());
    }

    private static int bottomInset(Activity activity, View parent) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return 0;
        if (parent.getFitsSystemWindows()) return 0;
        try {
            WindowInsets insets = activity.getWindow().getDecorView().getRootWindowInsets();
            if (insets != null) return Math.max(0, insets.getSystemWindowInsetBottom());
        } catch (RuntimeException | LinkageError ignored) { }
        return 0;
    }

    private interface Gate {
        boolean open();
    }

    /** Bouncy press feedback that can be gated while the gear is faded out. */
    private static void attachPress(View target, Runnable onClick) {
        attachPress(target, onClick, null);
    }

    private static void attachPress(View target, Runnable onClick, Gate gate) {
        target.setClickable(true);
        target.setOnTouchListener((v, ev) -> {
            if (gate != null && !gate.open()) return false;
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN -> {
                    v.animate().cancel();
                    v.animate()
                        .scaleX(0.9f)
                        .scaleY(0.9f)
                        .setDuration(90L)
                        .setInterpolator(new DecelerateInterpolator(2.0f))
                        .start();
                }
                case MotionEvent.ACTION_UP -> {
                    v.animate().cancel();
                    v.setScaleX(1.08f);
                    v.setScaleY(1.08f);
                    v.animate()
                        .scaleX(1f)
                        .scaleY(1f)
                        .setDuration(260L)
                        .setInterpolator(new OvershootInterpolator(2.6f))
                        .start();
                    if (ev.getX() >= -24 && ev.getX() <= v.getWidth() + 24
                            && ev.getY() >= -24 && ev.getY() <= v.getHeight() + 24) {
                        onClick.run();
                    }
                }
                case MotionEvent.ACTION_CANCEL -> {
                    v.animate().cancel();
                    v.animate()
                        .scaleX(1f)
                        .scaleY(1f)
                        .setDuration(200L)
                        .setInterpolator(new DecelerateInterpolator(2.0f))
                        .start();
                }
                default -> { }
            }
            return true;
        });
    }

    /** One overlay per activity, dropped together with that activity. */
    private static final class Host {
        private final Activity activity;
        private final ViewGroup parent;
        private final FrameLayout overlay;
        private final FrameLayout scrim;
        private final FrameLayout gear;
        private final GradientDrawable gearBg;
        private final GearIconDrawable gearIcon;

        private final FrameLayout[] rows = new FrameLayout[TITLES.length];
        private final GradientDrawable[] rowBgs = new GradientDrawable[TITLES.length];
        private final MenuIconDrawable[] rowIcons = new MenuIconDrawable[TITLES.length];
        private final TextView[] rowLabels = new TextView[TITLES.length];

        private final Runnable autoHide = new Runnable() {
            @Override public void run() {
                if (disposed || expanded) return;
                animateProgress(0f, 520L);
            }
        };

        private final ViewTreeObserver.OnPreDrawListener probe =
            new ViewTreeObserver.OnPreDrawListener() {
                @Override public boolean onPreDraw() {
                    probeScroll();
                    return true;
                }
            };

        private int gearBottomMargin;
        private boolean rowsBuilt;
        private boolean expanded;
        private boolean disposed;
        private float progress = 1f;
        /** Elevation the gear rests at; scaled by {@link #progress} so the drop shadow fades with the icon. */
        private float gearElevation;
        private android.animation.ValueAnimator revealAnimator;

        private ViewTreeObserver probeObserver;
        private View trackedList;
        private int lastOffset = -1;
        private boolean trackedAtTop;
        private int probeFrame;
        private int probeEvery = 4;

        static Host attach(Activity activity) {
            View decor = activity.getWindow() == null ? null : activity.getWindow().getDecorView();
            View content = activity.findViewById(android.R.id.content);
            ViewGroup target = content instanceof FrameLayout ? (ViewGroup) content
                : decor instanceof FrameLayout ? (ViewGroup) decor : null;
            if (target == null) return null;
            try {
                return new Host(activity, target);
            } catch (RuntimeException | LinkageError failure) {
                return null;
            }
        }

        private Host(Activity activity, ViewGroup parent) {
            this.activity = activity;
            this.parent = parent;
            Context ctx = activity;
            int gearSize = dp(ctx, GEAR_DP);

            overlay = new FrameLayout(ctx);
            overlay.setClipChildren(false);
            overlay.setClipToPadding(false);

            scrim = new FrameLayout(ctx);
            scrim.setBackgroundColor(0x1A000000);
            scrim.setClickable(true);
            scrim.setVisibility(View.GONE);
            scrim.setOnClickListener(v -> collapseNow());
            overlay.addView(scrim, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            gearBg = new GradientDrawable();
            gearBg.setShape(GradientDrawable.OVAL);
            gearIcon = new GearIconDrawable(ctx, dp(ctx, ICON_DP));

            gear = new FrameLayout(ctx);
            gear.setBackground(gearBg);
            // No drop shadow: the glass circle carries the look on its own.
            gearElevation = 0f;
            gear.setElevation(0f);
            gear.setTranslationZ(0f);
            gear.setContentDescription("Menu Zen");
            ImageView icon = new ImageView(ctx);
            icon.setScaleType(ImageView.ScaleType.CENTER);
            icon.setImageDrawable(gearIcon);
            icon.setTag("zen_rotating_gear");
            gear.addView(icon, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            attachPress(gear, this::toggle, () -> !disposed && progress > 0.5f);

            gearBottomMargin = dp(ctx, REST_BOTTOM_DP) + bottomInset(activity, parent);
            FrameLayout.LayoutParams gearLp = new FrameLayout.LayoutParams(
                gearSize, gearSize, Gravity.BOTTOM | Gravity.END);
            gearLp.rightMargin = dp(ctx, EDGE_DP);
            gearLp.bottomMargin = gearBottomMargin;
            overlay.addView(gear, gearLp);

            applyTheme();
            // Large screens can host two activity windows pointing at the same content root, which used to leave
            // a stray second gear pinned to the far right. Drop any previous overlay before adding this one.
            for (int i = parent.getChildCount() - 1; i >= 0; i--) {
                View child = parent.getChildAt(i);
                if (child != null && "zen_global_gear_overlay".equals(child.getTag())) {
                    parent.removeView(child);
                }
            }
            overlay.setTag("zen_global_gear_overlay");
            parent.addView(overlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            probeObserver = parent.getViewTreeObserver();
            if (probeObserver.isAlive()) probeObserver.addOnPreDrawListener(probe);
        }

        void onScreenShown() {
            if (disposed) return;
            probeEvery = 4;
            applyTheme();
            gear.setVisibility(View.VISIBLE);
            animateProgress(1f, 220L);
            scheduleHide();
        }

        void collapseNow() {
            expanded = false;
            if (scrim != null) {
                scrim.animate().cancel();
                scrim.setAlpha(0f);
                scrim.setVisibility(View.GONE);
            }
            if (rowsBuilt) {
                for (FrameLayout row : rows) {
                    if (row == null) continue;
                    row.animate().cancel();
                    row.setVisibility(View.GONE);
                }
            }
            scheduleHide();
        }

        void dispose() {
            disposed = true;
            gear.removeCallbacks(autoHide);
            if (revealAnimator != null) {
                revealAnimator.cancel();
                revealAnimator = null;
            }
            if (probeObserver != null && probeObserver.isAlive()) {
                probeObserver.removeOnPreDrawListener(probe);
            }
            probeObserver = null;
            trackedList = null;
            if (overlay.getParent() instanceof ViewGroup group) group.removeView(overlay);
        }

        private void toggle() {
            gear.removeCallbacks(autoHide);
            if (expanded) collapseNow(); else expand();
        }

        private void expand() {
            if (disposed) return;
            buildRows();
            expanded = true;
            applyTheme();
            scrim.setVisibility(View.VISIBLE);
            scrim.animate().cancel();
            scrim.setAlpha(0f);
            scrim.animate().alpha(1f).setDuration(160L).start();
            for (int i = 0; i < rows.length; i++) {
                FrameLayout row = rows[i];
                if (row == null) continue;
                row.animate().cancel();
                row.setVisibility(View.VISIBLE);
                row.setAlpha(0f);
                row.setTranslationY(dpf(activity, 16f));
                row.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setStartDelay((rows.length - 1 - i) * 34L)
                    .setDuration(240L)
                    .setInterpolator(new OvershootInterpolator(1.8f))
                    .start();
            }
        }

        private void buildRows() {
            if (rowsBuilt || disposed) return;
            rowsBuilt = true;
            Context ctx = activity;
            int rowHeight = dp(ctx, ROW_HEIGHT_DP);
            int gearSize = dp(ctx, GEAR_DP);
            int gap = dp(ctx, ROW_GAP_DP);
            for (int i = 0; i < TITLES.length; i++) {
                final int index = i;
                FrameLayout row = new FrameLayout(ctx);
                GradientDrawable background = new GradientDrawable();
                background.setCornerRadius(dpf(ctx, ROW_HEIGHT_DP / 2f));
                row.setBackground(background);
                row.setElevation(0f);
                row.setVisibility(View.GONE);

                LinearLayout content = new LinearLayout(ctx);
                content.setOrientation(LinearLayout.HORIZONTAL);
                content.setGravity(Gravity.CENTER_VERTICAL);
                content.setPadding(dp(ctx, 11), 0, dp(ctx, 14), 0);

                MenuIconDrawable drawable = new MenuIconDrawable(ctx, KINDS[i], dp(ctx, 19));
                ImageView icon = new ImageView(ctx);
                icon.setScaleType(ImageView.ScaleType.CENTER);
                icon.setImageDrawable(drawable);
                content.addView(icon, new LinearLayout.LayoutParams(dp(ctx, 20), dp(ctx, 20)));

                TextView label = new TextView(ctx);
                label.setText(TITLES[i]);
                label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
                label.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
                label.setSingleLine(true);
                LinearLayout.LayoutParams labelLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                labelLp.leftMargin = dp(ctx, 9);
                content.addView(label, labelLp);

                row.addView(content, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT));
                attachPress(row, () -> handle(index));

                int distance = TITLES.length - 1 - i;
                FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, rowHeight, Gravity.BOTTOM | Gravity.END);
                lp.rightMargin = dp(ctx, EDGE_DP);
                lp.bottomMargin = gearBottomMargin + gearSize + gap + distance * (rowHeight + gap);
                overlay.addView(row, lp);

                rows[i] = row;
                rowBgs[i] = background;
                rowIcons[i] = drawable;
                rowLabels[i] = label;
            }
        }

        private void applyTheme() {
            Context ctx = activity;
            boolean dark = ZaloUi.isDarkMode(ctx);
            boolean glass = ZenPrefs.bool(ctx, ZenPrefs.LIQUID_GLASS_NAV, true)
                && !ZenPrefs.stockAppearance(ctx);
            int primary = dark ? 0xFFFFFFFF : 0xFF0E1B2E;
            int fill = glass
                ? (dark ? 0x8C1E2738 : 0xB8FFFFFF)
                : (dark ? 0xF21E2738 : 0xF7FFFFFF);
            int stroke = dark ? 0x52FFFFFF : 0x2E000000;
            int blue = dark ? 0xFF4DA3FF : 0xFF0068FF;
            gearBg.setColor(fill);
            // Stock look: a plain filled circle, no ring around it.
            if (glass) gearBg.setStroke(Math.max(1, dp(ctx, 1)), stroke);
            else gearBg.setStroke(0, 0);
            gearIcon.setColor(primary);
            gearIcon.setHaloColor(dark ? 0x55000000 : 0x77FFFFFF);
            if (!rowsBuilt) return;
            for (int i = 0; i < rows.length; i++) {
                if (rows[i] == null) continue;
                boolean highlighted = i == 2 && glass;
                rowBgs[i].setColor(fill);
                if (glass) rowBgs[i].setStroke(Math.max(1, dp(ctx, 1)), highlighted ? blue : stroke);
                else rowBgs[i].setStroke(0, 0);
                rowIcons[i].setColor(highlighted ? blue : primary);
                rowLabels[i].setTextColor(dark ? 0xFFF5F8FF : 0xFF142032);
            }
        }

        private void handle(int index) {
            Context ctx = activity;
            collapseNow();
            switch (index) {
                case 0 -> ZenSettingsPage.openZaloSettings(ctx);
                case 1 -> ZenSettingsPage.showFromDock(gear, () -> { });
                case 2 -> toggleGlass();
                case 3 -> {
                    try {
                        RecordingLibrary.openAll(activity, () -> { });
                    } catch (RuntimeException | LinkageError failure) {
                        android.widget.Toast.makeText(ctx, "Không mở được danh sách ghi âm",
                            android.widget.Toast.LENGTH_SHORT).show();
                    }
                }
                default -> { }
            }
        }

        private void toggleGlass() {
            Context ctx = activity;
            boolean currently = ZenPrefs.bool(ctx, ZenPrefs.LIQUID_GLASS_NAV, true)
                && !ZenPrefs.stockAppearance(ctx);
            SharedPreferences.Editor edit = ZenPrefs.of(ctx).edit();
            if (!currently) {
                edit.putBoolean(ZenPrefs.STOCK_APPEARANCE, false);
                edit.putBoolean(ZenPrefs.LIQUID_GLASS_NAV, true);
            } else {
                edit.putBoolean(ZenPrefs.LIQUID_GLASS_NAV, false);
            }
            edit.apply();
            applyTheme();
            RestartPrompt.ask(ctx, ZaloUi.isDarkMode(ctx), () -> { });
        }

        // -----------------------------------------------------------------
        // Reveal / retract + auto fade
        // -----------------------------------------------------------------

        private void animateProgress(float target, long duration) {
            if (disposed) return;
            if (revealAnimator != null) {
                revealAnimator.cancel();
                revealAnimator = null;
            }
            float from = progress;
            if (Math.abs(target - from) < 0.001f) {
                progress = target;
                applyProgress();
                return;
            }
            android.animation.ValueAnimator animator =
                android.animation.ValueAnimator.ofFloat(from, target);
            animator.setDuration(Math.max(60L, duration));
            animator.setInterpolator(target > from
                ? new DecelerateInterpolator(2.2f)
                : new DecelerateInterpolator(1.4f));
            animator.addUpdateListener(va -> {
                progress = (float) va.getAnimatedValue();
                applyProgress();
            });
            revealAnimator = animator;
            animator.start();
        }

        private void applyProgress() {
            gear.setAlpha(progress);
            // Fade the drop shadow with the icon: a fully transparent gear that kept its shadow read as a ghost
            // ring left behind while scrolling.
            float elevation = gearElevation * Math.max(0f, Math.min(1f, progress));
            if (Math.abs(gear.getElevation() - elevation) > 0.01f) gear.setElevation(elevation);
            // Fully faded: take the view out of the drawing pass so no shadow can linger behind it.
            int wanted = progress <= 0.01f ? View.INVISIBLE : View.VISIBLE;
            if (gear.getVisibility() != wanted && !expanded) gear.setVisibility(wanted);
            gear.setClickable(progress > 0.5f);
            if (progress < 0.6f && expanded) collapseNow();
        }

        private void scheduleHide() {
            if (disposed) return;
            gear.removeCallbacks(autoHide);
            gear.postDelayed(autoHide, AUTO_HIDE_MS);
        }

        private void hideBy(int dy) {
            if (expanded || disposed) return;
            gear.removeCallbacks(autoHide);
            if (revealAnimator != null) {
                revealAnimator.cancel();
                revealAnimator = null;
            }
            float distance = Math.max(1f, dpf(activity, HIDE_DISTANCE_DP));
            float next = Math.max(0f, progress - dy / distance);
            if (next == progress) return;
            progress = next;
            applyProgress();
        }

        private void revealBy(int dy) {
            if (disposed) return;
            gear.removeCallbacks(autoHide);
            if (revealAnimator != null) {
                revealAnimator.cancel();
                revealAnimator = null;
            }
            float distance = Math.max(1f, dpf(activity, HIDE_DISTANCE_DP));
            float next = Math.min(1f, progress + dy / distance);
            if (next == progress) return;
            progress = next;
            applyProgress();
            if (progress >= 0.999f) scheduleHide();
        }

        private View dockView;
        private int dockBottomMargin = -1;

        /**
         * Beta 40 drew the gear inside the dock, so it was always in the right place. Anchor this overlay to the
         * same spot: centre the circle on the dock row at the right edge, in both glass and stock appearance.
         */
        private void alignToDock() {
            if (overlay == null || gear == null || overlay.getHeight() <= 0) return;
            if (dockView == null || !dockView.isAttachedToWindow() || !dockView.isShown()) {
                dockView = findDock(parent);
            }
            if (dockView == null) return;
            int[] dockLoc = new int[2];
            int[] overlayLoc = new int[2];
            dockView.getLocationOnScreen(dockLoc);
            overlay.getLocationOnScreen(overlayLoc);
            int gearSize = gear.getHeight() > 0 ? gear.getHeight() : dp(activity, GEAR_DP);
            int dockCenterY = dockLoc[1] - overlayLoc[1] + dockView.getHeight() / 2;
            int bottomMargin = Math.max(dp(activity, 6),
                overlay.getHeight() - dockCenterY - gearSize / 2);
            if (bottomMargin == dockBottomMargin) return;
            dockBottomMargin = bottomMargin;
            FrameLayout.LayoutParams lp = gear.getLayoutParams() instanceof FrameLayout.LayoutParams frame
                ? frame : new FrameLayout.LayoutParams(gearSize, gearSize,
                    android.view.Gravity.BOTTOM | android.view.Gravity.END);
            lp.bottomMargin = bottomMargin;
            lp.rightMargin = dp(activity, EDGE_DP);
            gear.setLayoutParams(lp);
        }

        private static View findDock(View view) {
            if (view == null) return null;
            String name = view.getClass().getName();
            if (name.endsWith("CustomMainTab")) return view;
            if (view instanceof android.view.ViewGroup group) {
                for (int i = 0; i < group.getChildCount(); i++) {
                    View found = findDock(group.getChildAt(i));
                    if (found != null) return found;
                }
            }
            return null;
        }

        private void probeScroll() {
            if (disposed) return;
            alignToDock();
            View list = trackedList;
            if (list == null || !list.isAttachedToWindow() || !list.isShown()) {
                probeFrame++;
                if (probeFrame % probeEvery != 0) return;
                View found = ZenScrolls.findScrollable(parent);
                // Screens without a list (video, photo viewer...) back off instead of walking the
                // view tree on every frame.
                probeEvery = found == null ? Math.min(180, probeEvery * 2) : 4;
                if (found != trackedList) {
                    trackedList = found;
                    lastOffset = -1;
                    trackedAtTop = false;
                }
                list = found;
            }
            if (list == null) return;
            int offset = ZenScrolls.offsetOf(list);
            if (offset < 0) return;
            if (lastOffset >= 0 && offset != lastOffset) {
                int dy = offset - lastOffset;
                if (dy > 0) hideBy(dy); else revealBy(-dy);
            }
            lastOffset = offset;
            boolean atTop;
            try {
                atTop = !list.canScrollVertically(-1);
            } catch (RuntimeException failure) {
                atTop = false;
            }
            if (!atTop) {
                trackedAtTop = false;
                return;
            }
            if (trackedAtTop) return;
            trackedAtTop = true;
            if (!expanded) {
                animateProgress(1f, 220L);
                scheduleHide();
            }
        }
    }
}