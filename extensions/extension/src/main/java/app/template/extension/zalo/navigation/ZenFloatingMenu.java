package app.template.extension.zalo.navigation;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.SystemClock;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import app.template.extension.zalo.call.RecordingLibrary;
import app.template.extension.zalo.navigation.liquidglass.LiquidGlassView;
import app.template.extension.zalo.settings.RestartPrompt;
import app.template.extension.zalo.settings.ZenPrefs;
import app.template.extension.zalo.settings.ZenSettingsPage;
import app.template.extension.zalo.shared.ZaloEnv;
import app.template.extension.zalo.ui.ZaloUi;
import app.template.extension.zalo.update.ZenReleaseCheck;
import app.template.extension.zalo.update.ZenUpdatePanel;

/**
 * Floating circular gear wheel carrying the Ami cat, anchored at the right edge of the active
 * column above the bottom dock. It is global to every main screen: swiping the list up makes the
 * wheel recede downwards, pulling back down (or reaching the top end of the list) brings it back,
 * and on screens other than Messages it fades away after 3 seconds of inactivity.
 * Tapping the wheel expands 3 quick-action circles with rounded-left pill cards.
 */
final class ZenFloatingMenu {
    private static final int FAB_SIZE_DP = MessageProfileHeader.AVATAR_SIZE_DP; // 44dp, matching header avatar
    private static final int MINI_SIZE_DP = 38;
    private static final int ITEM_GAP_DP = 10;
    private static final int DOCK_GAP_DP = 14;
    /** 1 = Cài đặt Zalo, 2 = Cài đặt Zen, 3 = bật/tắt Liquid Glass, 4 = danh sách ghi âm. */
    private static final int ITEM_COUNT = 4;
    /** Vertical drag (dp) that fully retracts the wheel while the list scrolls up. */
    private static final int HIDE_DISTANCE_DP = 54;
    /** Idle time before the wheel fades out on screens other than Messages. */
    private static final long AUTO_HIDE_DELAY_MS = 3_000L;

    private final ViewGroup frame;
    private final View pager;
    private final View dock;
    private final int[] frameLoc = new int[2];
    private final int[] targetLoc = new int[2];

    private FrameLayout scrim;
    private FrameLayout fabContainer;
    private LiquidGlassView fabGlass;
    private GradientDrawable fabFallbackBg;
    private ImageView fabIcon;
    private GearIconDrawable gearDrawable;
    private UpdateFabGear updateGearDrawable;
    private ZenWheelCatOverlay catOverlay;

    private final FrameLayout[] itemRows = new FrameLayout[ITEM_COUNT];
    private final FrameLayout[] labelCards = new FrameLayout[ITEM_COUNT];
    private final GradientDrawable[] labelCardBgs = new GradientDrawable[ITEM_COUNT];
    private final TextView[] itemLabels = new TextView[ITEM_COUNT];
    private final FrameLayout[] miniCircles = new FrameLayout[ITEM_COUNT];
    private final LiquidGlassView[] miniGlasses = new LiquidGlassView[ITEM_COUNT];
    private final GradientDrawable[] miniFallbackBgs = new GradientDrawable[ITEM_COUNT];
    private final MenuIconDrawable[] miniIcons = new MenuIconDrawable[ITEM_COUNT];

    private boolean expanded;
    private boolean darkMode;
    private boolean glassMode;
    private boolean updateSparkActive;
    /** 1 = wheel fully resting, 0 = fully retracted/faded away. */
    private float revealProgress = 1f;
    /** 1 = hide by sliding down, 0 = hide by fading in place (other screens). */
    private float slideAmount;
    private ValueAnimator revealAnimator;
    private boolean revealInitialized;
    private boolean messagesScreen = true;
    private View scrollHost;
    private View trackedList;
    private int lastScrollOffset = -1;
    private boolean trackedAtTop;
    private int probeFrame;
    private ViewTreeObserver probeObserver;
    private boolean ambientCatScheduled;
    private boolean ambientCatPlayed;
    private boolean updateHopPlayed;
    private int tapCount;
    private long lastTapElapsedMs;
    private final Runnable ambientCatRunnable = new Runnable() {
        @Override public void run() {
            if (ambientCatPlayed || fabContainer == null || !fabContainer.isAttachedToWindow()) return;
            ambientCatPlayed = true;
            if (!expanded && revealProgress > 0.5f && fabContainer.getVisibility() == View.VISIBLE
                    && catOverlay != null && !catOverlay.isRunning() && !updateSparkActive) {
                catOverlay.start(ZenWheelCatOverlay.MODE_FULL);
            }
        }
    };
    private final Runnable autoHideRunnable = new Runnable() {
        @Override public void run() {
            if (messagesScreen || expanded || fabContainer == null
                    || fabContainer.getVisibility() != View.VISIBLE) return;
            animateReveal(0f, 520L, false);
        }
    };
    private final ViewTreeObserver.OnPreDrawListener scrollProbe =
        new ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                probeScroll();
                return true;
            }
        };
    private int lastCenterX = Integer.MIN_VALUE;
    private int lastBottomMargin = Integer.MIN_VALUE;
    private int minRowLeft = 0;

    ZenFloatingMenu(ViewGroup frame, View pager, View dock) {
        this.frame = frame;
        this.pager = pager;
        this.dock = dock;
        this.darkMode = ZaloUi.isDarkMode(frame.getContext());
        this.glassMode = ZenLiquidGlass.isActive(frame.getContext());
        buildViews();
    }

    private void buildViews() {
        Context ctx = frame.getContext();
        int fabPx = dp(ctx, FAB_SIZE_DP);
        int miniPx = dp(ctx, MINI_SIZE_DP);
        int cardH = dp(ctx, 32);

        scrim = new FrameLayout(ctx);
        scrim.setVisibility(View.GONE);
        scrim.setClickable(true);
        scrim.setElevation(dpf(ctx, 11f));
        scrim.setOnClickListener(v -> collapse());
        frame.addView(scrim, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        fabContainer = new FrameLayout(ctx);
        fabContainer.setElevation(dpf(ctx, 14f));
        fabContainer.setClipToPadding(false);
        fabContainer.setClipChildren(false);
        fabContainer.setContentDescription("Menu nhanh Zen");

        fabGlass = ZenLiquidGlass.createSurface(ctx, pager, ZenLiquidGlass.CAPSULE_RADIUS_DP, false);
        disableGlassTouchInterception(fabGlass);
        fabGlass.setElevation(0f);
        fabContainer.addView(fabGlass, new FrameLayout.LayoutParams(fabPx, fabPx));

        fabFallbackBg = new GradientDrawable();
        fabFallbackBg.setShape(GradientDrawable.OVAL);

        gearDrawable = new GearIconDrawable(ctx);
        updateGearDrawable = new UpdateFabGear(ctx, 0xFFFB4D58);
        fabIcon = new ImageView(ctx);
        fabIcon.setScaleType(ImageView.ScaleType.CENTER_CROP);
        Drawable cat = loadCatIcon(ctx);
        fabIcon.setImageDrawable(cat != null ? cat : gearDrawable);
        // Clip the photo to a circle so the button keeps the round FAB shape.
        fabIcon.setClipToOutline(true);
        fabIcon.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override public void getOutline(View view, android.graphics.Outline outline) {
                outline.setOval(0, 0, view.getWidth(), view.getHeight());
            }
        });
        fabIcon.setTag("zen_rotating_gear");
        fabIcon.setElevation(dpf(ctx, 8f));
        fabContainer.addView(fabIcon, new FrameLayout.LayoutParams(fabPx, fabPx));

        attachBouncyPress(fabContainer, this::onFabTapped,
            () -> revealProgress > 0.5f && fabContainer.getVisibility() == View.VISIBLE);
        FrameLayout.LayoutParams fabLp = new FrameLayout.LayoutParams(fabPx, fabPx, Gravity.BOTTOM | Gravity.LEFT);
        frame.addView(fabContainer, fabLp);

        catOverlay = new ZenWheelCatOverlay(frame, dpf(ctx, 15f));
        catOverlay.setWheelSpinListener(deg -> {
            if (!expanded && fabIcon != null) fabIcon.setRotation(deg);
        });

        fabContainer.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View v) {
                installScrollProbe();
                refreshUpdateBadgeState(true);
                if (!ambientCatScheduled && !ambientCatPlayed) {
                    ambientCatScheduled = true;
                    long delayMs = 30_000L + new java.util.Random().nextInt(90_001);
                    fabContainer.postDelayed(ambientCatRunnable, delayMs);
                }
            }

            @Override public void onViewDetachedFromWindow(View v) {
                fabContainer.removeCallbacks(ambientCatRunnable);
                fabContainer.removeCallbacks(autoHideRunnable);
                removeScrollProbe();
                updateGearDrawable.stop();
                if (catOverlay != null) catOverlay.cancel();
            }
        });

        String[] titles = {
            "Cài đặt Zalo",
            "Cài đặt Zen",
            "Liquid Glass",
            "Danh sách ghi âm"
        };
        int[] kinds = {
            MenuIconDrawable.KIND_ZALO_SETTINGS,
            MenuIconDrawable.KIND_ZEN_SETTINGS,
            MenuIconDrawable.KIND_GLASS,
            MenuIconDrawable.KIND_RECORDINGS
        };
        int circleOffsetInRow = (fabPx - miniPx) / 2;
        int overlapIntoCircle = miniPx / 2;

        for (int i = 0; i < ITEM_COUNT; i++) {
            final int index = i;
            FrameLayout row = new FrameLayout(ctx);
            row.setVisibility(View.GONE);
            row.setElevation(dpf(ctx, 12f));
            row.setClipChildren(false);
            row.setClipToPadding(false);

            FrameLayout card = new FrameLayout(ctx);
            card.setElevation(dpf(ctx, 3f));
            GradientDrawable cardBg = new GradientDrawable();
            float r = dpf(ctx, 16f);
            cardBg.setCornerRadii(new float[] { r, r, 0f, 0f, 0f, 0f, r, r });
            card.setBackground(cardBg);

            TextView label = new TextView(ctx);
            label.setText(titles[i]);
            label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
            label.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
            label.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
            label.setSingleLine(true);
            label.setPadding(dp(ctx, 14), 0, overlapIntoCircle + dp(ctx, 10), 0);
            card.addView(label, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, cardH, Gravity.CENTER_VERTICAL));

            FrameLayout.LayoutParams cardLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, cardH, Gravity.END | Gravity.CENTER_VERTICAL);
            cardLp.rightMargin = circleOffsetInRow + overlapIntoCircle;
            row.addView(card, cardLp);

            FrameLayout circle = new FrameLayout(ctx);
            circle.setElevation(dpf(ctx, 10f));
            LiquidGlassView miniGlass = ZenLiquidGlass.createSurface(ctx, pager, ZenLiquidGlass.CAPSULE_RADIUS_DP, false);
            disableGlassTouchInterception(miniGlass);
            miniGlass.setElevation(0f);
            circle.addView(miniGlass, new FrameLayout.LayoutParams(miniPx, miniPx));

            GradientDrawable miniBg = new GradientDrawable();
            miniBg.setShape(GradientDrawable.OVAL);
            MenuIconDrawable iconDrawable = new MenuIconDrawable(ctx, kinds[i]);
            ImageView iconView = new ImageView(ctx);
            iconView.setScaleType(ImageView.ScaleType.CENTER);
            iconView.setImageDrawable(iconDrawable);
            iconView.setElevation(dpf(ctx, 8f));
            circle.addView(iconView, new FrameLayout.LayoutParams(miniPx, miniPx));

            FrameLayout.LayoutParams circleLp = new FrameLayout.LayoutParams(
                miniPx, miniPx, Gravity.END | Gravity.CENTER_VERTICAL);
            circleLp.rightMargin = circleOffsetInRow;
            row.addView(circle, circleLp);

            attachBouncyPress(row, () -> handleAction(index));

            FrameLayout.LayoutParams rowLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, miniPx + dp(ctx, 4), Gravity.BOTTOM | Gravity.LEFT);
            frame.addView(row, rowLp);

            itemRows[i] = row;
            labelCards[i] = card;
            labelCardBgs[i] = cardBg;
            itemLabels[i] = label;
            miniCircles[i] = circle;
            miniGlasses[i] = miniGlass;
            miniFallbackBgs[i] = miniBg;
            miniIcons[i] = iconDrawable;
        }
        applyTheme();
        if (fabContainer.isAttachedToWindow()) {
            installScrollProbe();
            refreshUpdateBadgeState(true);
        }
    }

    private static void disableGlassTouchInterception(LiquidGlassView glass) {
        glass.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        glass.setPressEffect(false);
        glass.setClickable(false);
        glass.setFocusable(false);
    }

    void sync(boolean messagesVisible, View listColumn, boolean foldDock, View dockHost,
              int dockHeight, int bottomInset, boolean hideForOverlay) {
        Context ctx = frame.getContext();
        boolean curDark = ZaloUi.isDarkMode(ctx);
        boolean curGlass = ZenLiquidGlass.isActive(ctx);
        if (curDark != darkMode || curGlass != glassMode) {
            darkMode = curDark;
            glassMode = curGlass;
            applyTheme();
        }

        boolean compactFold = foldDock && listColumn != null && listColumn.getWidth() > 0
            && listColumn.getWidth() <= dp(ctx, 96);
        if (hideForOverlay || compactFold || dockHost == null
                || !dockHost.isShown() || frame.getWidth() <= 0) {
            if (expanded) collapseImmediate();
            if (catOverlay != null && catOverlay.isRunning()) catOverlay.cancel();
            updateGearDrawable.stop();
            cancelAutoHide();
            if (fabContainer.getVisibility() != View.GONE) fabContainer.setVisibility(View.GONE);
            return;
        }
        if (fabContainer.getVisibility() != View.VISIBLE) {
            fabContainer.setVisibility(View.VISIBLE);
            refreshUpdateBadgeState(false);
            revealProgress = 1f;
            slideAmount = 0f;
            applyReveal();
            if (revealInitialized && !messagesVisible) armAutoHide();
        }
        scrollHost = listColumn != null ? listColumn : pager;
        if (!revealInitialized) {
            revealInitialized = true;
            messagesScreen = messagesVisible;
        } else if (messagesScreen != messagesVisible) {
            messagesScreen = messagesVisible;
            cancelAutoHide();
            revealAll();
            if (!messagesScreen) armAutoHide();
        }

        int fabPx = dp(ctx, FAB_SIZE_DP);
        int paneLeft = 0;
        int paneRight = frame.getWidth();
        if (foldDock && listColumn != null && listColumn.getWidth() > 0) {
            frame.getLocationInWindow(frameLoc);
            listColumn.getLocationInWindow(targetLoc);
            paneLeft = Math.max(0, targetLoc[0] - frameLoc[0]);
            paneRight = Math.min(frame.getWidth(), paneLeft + listColumn.getWidth());
        } else {
            int actionBarId = frame.getResources().getIdentifier("zalo_action_bar", "id", ctx.getPackageName());
            View actionBar = actionBarId != 0 ? frame.findViewById(actionBarId) : null;
            if (actionBar != null && actionBar.isShown() && actionBar.getWidth() > 0) {
                frame.getLocationInWindow(frameLoc);
                actionBar.getLocationInWindow(targetLoc);
                paneLeft = Math.max(0, targetLoc[0] - frameLoc[0]);
                paneRight = Math.min(frame.getWidth(), paneLeft + actionBar.getWidth());
            }
        }
        minRowLeft = paneLeft + dp(ctx, 8);
        int targetCenterX = paneRight - dp(ctx, 8 + 20);
        int baseBottom = resolveDockTopFromFrameBottom(dockHost, dockHeight, bottomInset) + dp(ctx, DOCK_GAP_DP);

        if (targetCenterX != lastCenterX || baseBottom != lastBottomMargin) {
            lastCenterX = targetCenterX;
            lastBottomMargin = baseBottom;
            if (fabContainer.getLayoutParams() instanceof FrameLayout.LayoutParams lp) {
                int clampedLeft = Math.max(minRowLeft, Math.min(paneRight - fabPx - dp(ctx, 8), targetCenterX - fabPx / 2));
                lp.leftMargin = clampedLeft;
                lp.bottomMargin = baseBottom;
                fabContainer.setLayoutParams(lp);
                if (catOverlay != null) {
                    float cx = clampedLeft + fabPx * 0.5f;
                    float cy = frame.getHeight() - baseBottom - fabPx * 0.5f;
                    catOverlay.updateWheelAnchor(cx, cy, fabPx * 0.5f);
                }
            }
            if (expanded) layoutPopupRows();
        }
    }

    private void refreshUpdateBadgeState(boolean triggerNetworkCheck) {
        Context ctx = frame.getContext();
        Runnable applyUpdate = () -> {
            boolean hasUpdate = ZenReleaseCheck.cached(ctx) != null
                && !ZenReleaseCheck.isUpdateDotDismissedToday(ctx);
            if (updateSparkActive != hasUpdate) {
                updateSparkActive = hasUpdate;
                fabIcon.setImageDrawable(hasUpdate ? updateGearDrawable : gearDrawable);
            }
            if (hasUpdate && fabContainer.getVisibility() == View.VISIBLE && fabContainer.isAttachedToWindow()) {
                updateGearDrawable.start(fabIcon);
                if (!updateHopPlayed && !expanded && revealProgress > 0.5f
                        && catOverlay != null && !catOverlay.isRunning()) {
                    updateHopPlayed = true;
                    catOverlay.start(ZenWheelCatOverlay.MODE_UPDATE_HOP);
                }
            } else {
                updateGearDrawable.stop();
            }
        };
        applyUpdate.run();
        if (triggerNetworkCheck) {
            ZenReleaseCheck.check(ctx, false, (release, success) -> applyUpdate.run());
        }
    }

    private int resolveDockTopFromFrameBottom(View dockHost, int dockHeight, int bottomInset) {
        if (dockHost.getHeight() > 0) {
            frame.getLocationInWindow(frameLoc);
            dockHost.getLocationInWindow(targetLoc);
            int dockTop = targetLoc[1] - frameLoc[1];
            int distFromBottom = frame.getHeight() - dockTop;
            if (distFromBottom > 0 && distFromBottom < frame.getHeight() / 2) {
                return distFromBottom;
            }
        }
        return bottomInset + Math.max(dockHeight, dp(frame.getContext(), 54)) + dp(frame.getContext(), 12);
    }

    private void layoutPopupRows() {
        Context ctx = frame.getContext();
        int fabPx = dp(ctx, FAB_SIZE_DP);
        int miniPx = dp(ctx, MINI_SIZE_DP);
        int stepY = miniPx + dp(ctx, ITEM_GAP_DP);
        int fabLeft = fabContainer.getLayoutParams() instanceof FrameLayout.LayoutParams flp ? flp.leftMargin : 0;
        int fabRight = fabLeft + fabPx;

        for (int i = 0; i < ITEM_COUNT; i++) {
            FrameLayout row = itemRows[i];
            int distIdx = ITEM_COUNT - 1 - i;
            int rowBottom = lastBottomMargin + fabPx + dp(ctx, 12) + distIdx * stepY;
            row.measure(
                View.MeasureSpec.makeMeasureSpec(Math.max(fabPx, fabRight - minRowLeft), View.MeasureSpec.AT_MOST),
                View.MeasureSpec.makeMeasureSpec(miniPx + dp(ctx, 4), View.MeasureSpec.EXACTLY));
            int rowW = Math.max(fabPx, row.getMeasuredWidth());
            if (row.getLayoutParams() instanceof FrameLayout.LayoutParams lp) {
                lp.width = rowW;
                lp.leftMargin = Math.max(minRowLeft, fabRight - rowW);
                lp.bottomMargin = rowBottom;
                row.setLayoutParams(lp);
            }
        }
    }

    private void applyTheme() {
        Context ctx = frame.getContext();
        // High-contrast crisp icon color: deep charcoal-slate on Light Liquid Glass, pure white on Dark,
        // and clean dark slate on Light normal mode.
        int primaryIcon = darkMode
            ? 0xFFFFFFFF
            : (glassMode ? 0xFF2B3648 : 0xFF0E1B2E);
        int iconHalo = darkMode ? 0x55000000 : 0x77FFFFFF;
        int solidCircleBg = darkMode ? 0xEE1E2738 : 0xF7FFFFFF;
        int cardFill = glassMode
            ? (darkMode ? 0xD21A2434 : 0xF0FFFFFF)
            : solidCircleBg;
        int stroke = darkMode ? 0x52FFFFFF : 0x2E000000;

        gearDrawable.setColor(primaryIcon);
        gearDrawable.setHaloColor(iconHalo);
        if (glassMode) {
            fabGlass.setVisibility(View.VISIBLE);
            ZenLiquidGlass.applyLook(fabGlass, ctx);
            fabGlass.setElevation(0f);
            fabGlass.setTints(darkMode ? 0x99162032 : 0xB8FFFFFF,
                darkMode ? 0xDD1C2433 : 0xE8FFFFFF,
                darkMode ? 0x66FFFFFF : 0x38000000);
            fabContainer.setBackground(null);
            fabIcon.bringToFront();
        } else {
            fabGlass.setVisibility(View.GONE);
            fabFallbackBg.setColor(solidCircleBg);
            fabFallbackBg.setStroke(Math.max(1, dp(ctx, 1)), stroke);
            fabContainer.setBackground(fabFallbackBg);
        }

        boolean isGlassOn = ZenPrefs.bool(ctx, ZenPrefs.LIQUID_GLASS_NAV, true) && !ZenPrefs.stockAppearance(ctx);
        int activeBlue = darkMode ? 0xFF4DA3FF : 0xFF0068FF;

        for (int i = 0; i < ITEM_COUNT; i++) {
            boolean highlighted = (i == 2 && isGlassOn);
            miniIcons[i].setColor(highlighted ? activeBlue : primaryIcon);

            TextView lbl = itemLabels[i];
            lbl.setTextColor(darkMode ? 0xFFF5F8FF : 0xFF142032);
            lbl.setShadowLayer(dpf(ctx, 3f), 0f, dpf(ctx, 1f), darkMode ? 0xAA000000 : 0x44FFFFFF);

            labelCardBgs[i].setColor(cardFill);
            labelCardBgs[i].setStroke(Math.max(1, dp(ctx, 1)), highlighted ? activeBlue : stroke);

            if (glassMode) {
                miniGlasses[i].setVisibility(View.VISIBLE);
                ZenLiquidGlass.applyLook(miniGlasses[i], ctx);
                miniGlasses[i].setElevation(0f);
                miniGlasses[i].setTints(darkMode ? 0x99162032 : 0xB8FFFFFF,
                    darkMode ? 0xDD1C2433 : 0xE8FFFFFF,
                    highlighted ? activeBlue : (darkMode ? 0x66FFFFFF : 0x38000000));
                miniCircles[i].setBackground(null);
            } else {
                miniGlasses[i].setVisibility(View.GONE);
                miniFallbackBgs[i].setColor(solidCircleBg);
                miniFallbackBgs[i].setStroke(Math.max(1, dp(ctx, 1)), highlighted ? activeBlue : stroke);
                miniCircles[i].setBackground(miniFallbackBgs[i]);
            }
        }
    }

    private void onFabTapped() {
        cancelAutoHide();
        Context ctx = frame.getContext();
        ZenReleaseCheck.Release pending = ZenReleaseCheck.cached(ctx);
        if (updateSparkActive && pending != null) {
            ZenReleaseCheck.dismissUpdateDotToday(ctx);
            updateSparkActive = false;
            updateGearDrawable.stop();
            fabIcon.setImageDrawable(gearDrawable);
            ZenUpdatePanel.showUpdateDialog(ctx, darkMode, true, pending);
            return;
        }
        long now = SystemClock.uptimeMillis();
        if (now - lastTapElapsedMs <= 650L) {
            tapCount++;
        } else {
            tapCount = 1;
        }
        lastTapElapsedMs = now;
        if (tapCount >= 3) {
            tapCount = 0;
            if (expanded) collapse();
            if (catOverlay != null) catOverlay.start(ZenWheelCatOverlay.MODE_FULL);
            return;
        }
        toggle();
    }

    private void toggle() {
        if (expanded) collapse();
        else expand();
    }

    private void expand() {
        if (expanded) return;
        cancelAutoHide();
        expanded = true;
        applyTheme();
        layoutPopupRows();
        Context ctx = frame.getContext();

        scrim.setVisibility(View.VISIBLE);
        scrim.setAlpha(0f);
        scrim.animate().cancel();
        scrim.animate().alpha(1f).setDuration(180L).start();

        fabIcon.animate().cancel();
        fabIcon.animate()
            .rotation(210f)
            .setDuration(420L)
            .setInterpolator(new OvershootInterpolator(1.7f))
            .start();

        fabContainer.animate().cancel();
        fabContainer.setScaleX(0.78f);
        fabContainer.setScaleY(0.78f);
        fabContainer.animate()
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(380L)
            .setInterpolator(new OvershootInterpolator(3.0f))
            .start();

        float startCircleDrop = dpf(ctx, 32f);
        for (int i = 0; i < ITEM_COUNT; i++) {
            FrameLayout row = itemRows[i];
            FrameLayout circle = miniCircles[i];
            FrameLayout card = labelCards[i];

            row.animate().cancel();
            row.setVisibility(View.VISIBLE);
            row.setAlpha(1f);
            row.setScaleX(1f);
            row.setScaleY(1f);

            long circleDelay = (ITEM_COUNT - 1 - i) * 38L;
            circle.animate().cancel();
            circle.setAlpha(0f);
            circle.setTranslationY(startCircleDrop);
            circle.setScaleX(0.55f);
            circle.setScaleY(0.55f);
            circle.animate()
                .alpha(1f)
                .translationY(0f)
                .scaleX(1f)
                .scaleY(1f)
                .setStartDelay(circleDelay)
                .setDuration(320L)
                .setInterpolator(new OvershootInterpolator(2.1f))
                .start();

            int cardW = card.getMeasuredWidth() > 0 ? card.getMeasuredWidth() : dp(ctx, 160);
            card.animate().cancel();
            card.setPivotX(cardW);
            card.setPivotY(card.getMeasuredHeight() > 0 ? card.getMeasuredHeight() * 0.5f : dp(ctx, 16));
            card.setAlpha(0f);
            card.setScaleX(0.18f);
            card.setTranslationX(dpf(ctx, 18f));
            card.animate()
                .alpha(1f)
                .scaleX(1f)
                .translationX(0f)
                .setStartDelay(circleDelay + 85L)
                .setDuration(320L)
                .setInterpolator(new OvershootInterpolator(2.3f))
                .start();
        }
    }

    private void collapse() {
        if (!expanded) return;
        expanded = false;

        scrim.animate().cancel();
        scrim.animate()
            .alpha(0f)
            .setDuration(170L)
            .setListener(new AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(Animator animation) {
                    if (!expanded) scrim.setVisibility(View.GONE);
                }
            })
            .start();

        fabIcon.animate().cancel();
        fabIcon.animate()
            .rotation(0f)
            .setDuration(320L)
            .setInterpolator(new DecelerateInterpolator(2.0f))
            .start();

        float endDrop = dpf(frame.getContext(), 20f);
        for (int i = 0; i < ITEM_COUNT; i++) {
            final FrameLayout row = itemRows[i];
            final FrameLayout circle = miniCircles[i];
            final FrameLayout card = labelCards[i];
            long delay = i * 20L;

            card.animate().cancel();
            card.animate()
                .alpha(0f)
                .scaleX(0.22f)
                .translationX(dpf(frame.getContext(), 14f))
                .setStartDelay(delay)
                .setDuration(140L)
                .setInterpolator(new AccelerateInterpolator(1.6f))
                .start();

            circle.animate().cancel();
            circle.animate()
                .alpha(0f)
                .translationY(endDrop)
                .scaleX(0.60f)
                .scaleY(0.60f)
                .setStartDelay(delay + 40L)
                .setDuration(160L)
                .setInterpolator(new AccelerateInterpolator(1.6f))
                .setListener(new AnimatorListenerAdapter() {
                    @Override public void onAnimationEnd(Animator animation) {
                        if (!expanded) row.setVisibility(View.GONE);
                    }
                })
                .start();
        }
        if (!messagesScreen) armAutoHide();
    }

    private void collapseImmediate() {
        expanded = false;
        cancelAutoHide();
        fabIcon.setRotation(0f);
        scrim.animate().cancel();
        scrim.setVisibility(View.GONE);
        for (FrameLayout row : itemRows) {
            row.animate().cancel();
            row.setVisibility(View.GONE);
        }
    }

    private void handleAction(int index) {
        Context ctx = frame.getContext();
        Activity activity = ZaloEnv.activityOf(ctx);
        collapse();
        switch (index) {
            case 0 -> ZenSettingsPage.openZaloSettings(ctx);
            case 1 -> ZenSettingsPage.showFromDock(fabContainer, () -> { });
            case 2 -> {
                SharedPreferences prefs = ZenPrefs.of(ctx);
                boolean currentlyGlass = ZenPrefs.bool(ctx, ZenPrefs.LIQUID_GLASS_NAV, true)
                    && !ZenPrefs.stockAppearance(ctx);
                SharedPreferences.Editor edit = prefs.edit();
                if (!currentlyGlass) {
                    edit.putBoolean(ZenPrefs.STOCK_APPEARANCE, false);
                    edit.putBoolean(ZenPrefs.LIQUID_GLASS_NAV, true);
                } else {
                    edit.putBoolean(ZenPrefs.LIQUID_GLASS_NAV, false);
                }
                edit.apply();
                applyTheme();
                RestartPrompt.ask(ctx, darkMode, () -> { });
            }
            case 3 -> {
                if (activity != null && !activity.isFinishing()) {
                    RecordingLibrary.openAll(activity, () -> { });
                } else {
                    android.widget.Toast.makeText(ctx, "Không mở được danh sách ghi âm",
                        android.widget.Toast.LENGTH_SHORT).show();
                }
            }
            default -> { }
        }
    }


    // ---------------------------------------------------------------------
    // Global reveal / retract behaviour: swipe up = recede, pull down = return
    // ---------------------------------------------------------------------

    /** Applies the current reveal progress to the wheel (fade only, no slide). */
    private void applyReveal() {
        if (fabContainer == null) return;
        float p = Math.max(0f, Math.min(1f, revealProgress));
        fabContainer.setAlpha(p);
        if (fabContainer.getTranslationY() != 0f) fabContainer.setTranslationY(0f);
        fabContainer.setClickable(p > 0.5f);
        if (p < 0.9f && expanded) collapseImmediate();
        if (p < 0.9f && catOverlay != null && catOverlay.isRunning()) catOverlay.cancel();
    }

    private void cancelRevealAnim() {
        if (revealAnimator == null) return;
        ValueAnimator running = revealAnimator;
        revealAnimator = null;
        running.cancel();
    }

    private void animateReveal(float target, long duration, boolean slide) {
        if (fabContainer == null) return;
        cancelRevealAnim();
        slideAmount = slide ? 1f : 0f;
        float from = revealProgress;
        if (Math.abs(target - from) < 0.001f) {
            revealProgress = target;
            applyReveal();
            if (target >= 0.999f && !messagesScreen) armAutoHide();
            return;
        }
        ValueAnimator animator = ValueAnimator.ofFloat(from, target);
        animator.setDuration(Math.max(60L, duration));
        animator.setInterpolator(target > from
            ? new DecelerateInterpolator(2.4f)
            : new AccelerateDecelerateInterpolator());
        animator.addUpdateListener(va -> {
            revealProgress = (float) va.getAnimatedValue();
            applyReveal();
        });
        animator.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animation) {
                if (revealAnimator == animation) revealAnimator = null;
                if (target >= 0.999f && !messagesScreen) armAutoHide();
            }
        });
        revealAnimator = animator;
        animator.start();
    }

    private void revealAll() {
        animateReveal(1f, 240L, true);
    }

    /** Positive dy scrolls list content up, so the wheel recedes; negative dy brings it back. */
    private void onScrollDelta(int dy) {
        if (dy == 0 || expanded || fabContainer == null
                || fabContainer.getVisibility() != View.VISIBLE) return;
        cancelAutoHide();
        cancelRevealAnim();
        float distance = Math.max(1f, dpf(frame.getContext(), HIDE_DISTANCE_DP));
        float next = Math.max(0f, Math.min(1f, revealProgress - dy / distance));
        if (next == revealProgress) return;
        revealProgress = next;
        slideAmount = 1f;
        applyReveal();
        if (revealProgress >= 0.999f && !messagesScreen) armAutoHide();
    }

    private void armAutoHide() {
        if (fabContainer == null) return;
        fabContainer.removeCallbacks(autoHideRunnable);
        if (messagesScreen || expanded) return;
        fabContainer.postDelayed(autoHideRunnable, AUTO_HIDE_DELAY_MS);
    }

    private void cancelAutoHide() {
        if (fabContainer != null) fabContainer.removeCallbacks(autoHideRunnable);
    }

    // ---------------------------------------------------------------------
    // Active list scroll probe (framework View API only, no androidx dependency)
    // ---------------------------------------------------------------------

    private void installScrollProbe() {
        ViewTreeObserver observer = frame.getViewTreeObserver();
        if (observer == null || !observer.isAlive() || probeObserver == observer) return;
        removeScrollProbe();
        observer.addOnPreDrawListener(scrollProbe);
        probeObserver = observer;
    }

    private void removeScrollProbe() {
        if (probeObserver != null && probeObserver.isAlive()) {
            probeObserver.removeOnPreDrawListener(scrollProbe);
        }
        probeObserver = null;
        trackedList = null;
        lastScrollOffset = -1;
        trackedAtTop = false;
    }

    private void probeScroll() {
        if (fabContainer == null || fabContainer.getVisibility() != View.VISIBLE) return;
        if (!frame.isShown() || frame.getWindowVisibility() != View.VISIBLE) return;
        View host = scrollHost;
        View list = trackedList;
        if (list == null || !list.isAttachedToWindow() || !list.isShown()) {
            if (host == null) return;
            probeFrame++;
            if (probeFrame % 4 != 0) return;
            View found = ZenScrolls.findScrollable(host);
            if (found != trackedList) {
                trackedList = found;
                lastScrollOffset = -1;
                trackedAtTop = false;
            }
            list = found;
        }
        if (list == null) return;
        int offset = ZenScrolls.offsetOf(list);
        if (offset < 0) return;
        if (lastScrollOffset >= 0 && offset != lastScrollOffset) {
            onScrollDelta(offset - lastScrollOffset);
        }
        lastScrollOffset = offset;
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
        // Swiping down until the very top end of the list brings the wheel back.
        if (!expanded && revealProgress < 0.999f) {
            revealAll();
            if (!messagesScreen) armAutoHide();
        }
    }

    /** Lets a press through only while the wheel is actually visible. */
    private interface PressGate {
        boolean open();
    }

    private static void attachBouncyPress(View target, Runnable onClick) {
        attachBouncyPress(target, onClick, null);
    }

    private static void attachBouncyPress(View target, Runnable onClick, PressGate gate) {
        target.setClickable(true);
        target.setOnTouchListener((v, ev) -> {
            if (gate != null && !gate.open()) return false;
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN -> {
                    v.animate().cancel();
                    v.animate()
                        .scaleX(0.78f)
                        .scaleY(0.78f)
                        .setDuration(105L)
                        .setInterpolator(new DecelerateInterpolator(2.0f))
                        .start();
                }
                case MotionEvent.ACTION_UP -> {
                    v.animate().cancel();
                    v.setScaleX(1.12f);
                    v.setScaleY(1.12f);
                    v.animate()
                        .scaleX(1f)
                        .scaleY(1f)
                        .setDuration(300L)
                        .setInterpolator(new OvershootInterpolator(3.0f))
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
                        .setDuration(220L)
                        .setInterpolator(new OvershootInterpolator(2.4f))
                        .start();
                }
                default -> { }
            }
            return true;
        });
    }

    private static float dpf(Context ctx, float dp) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, dp, ctx.getResources().getDisplayMetrics());
    }

    private static int dp(Context ctx, float dp) {
        return Math.round(dpf(ctx, dp));
    }

    /** The Ami cat face, drawn as a vector so it stays sharp inside the FAB. */
    private static Drawable loadCatIcon(Context ctx) {
        return new AmiCatFaceDrawable();
    }

    /** Compact Ami head + ears + stripes, same palette as {@link ZenWheelCatOverlay}. */
    private static final class AmiCatFaceDrawable extends Drawable {
        private static final int WHITE = 0xFFFFFFFF;
        private static final int HOOD = 0xFFA3988C;
        private static final int STRIPE = 0xFF3E2D24;
        private static final int OUTLINE = 0xFF2A221E;
        private static final int NOSE = 0xFFE58C8C;

        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final android.graphics.RectF oval = new android.graphics.RectF();

        AmiCatFaceDrawable() {
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeJoin(Paint.Join.ROUND);
            stroke.setStrokeCap(Paint.Cap.ROUND);
            stroke.setColor(OUTLINE);
        }

        @Override public void draw(Canvas canvas) {
            Rect bounds = getBounds();
            float s = Math.min(bounds.width(), bounds.height()) / 100f;
            if (s <= 0f) return;
            int save = canvas.save();
            canvas.translate(bounds.exactCenterX(), bounds.exactCenterY());
            stroke.setStrokeWidth(4.2f * s);

            // Ears
            for (int side = -1; side <= 1; side += 2) {
                canvas.save();
                canvas.translate(side * 24f * s, -30f * s);
                canvas.rotate(side * 12f);
                path.reset();
                path.moveTo(-13f * s, 10f * s);
                path.lineTo(0f, -18f * s);
                path.lineTo(13f * s, 10f * s);
                path.close();
                fill.setColor(side == 1 ? 0xFFEDEAE6 : HOOD);
                canvas.drawPath(path, fill);
                canvas.drawPath(path, stroke);
                canvas.restore();
            }

            // Head
            oval.set(-36f * s, -30f * s, 36f * s, 30f * s);
            fill.setColor(WHITE);
            canvas.drawOval(oval, fill);
            canvas.save();
            Path clip = new Path();
            clip.addOval(oval, Path.Direction.CW);
            canvas.clipPath(clip);
            path.reset();
            path.moveTo(-42f * s, -4f * s);
            path.quadTo(-18f * s, 2f * s, 0f, -7f * s);
            path.quadTo(18f * s, -14f * s, 42f * s, -3f * s);
            path.lineTo(42f * s, -40f * s);
            path.lineTo(-42f * s, -40f * s);
            path.close();
            fill.setColor(HOOD);
            canvas.drawPath(path, fill);
            fill.setColor(STRIPE);
            float[] stripeX = {-14f, -3f, 8f};
            float[] stripeW = {6f, 6.5f, 5.5f};
            for (int i = 0; i < 3; i++) {
                oval.set(stripeX[i] * s, -34f * s, (stripeX[i] + stripeW[i]) * s, -12f * s);
                canvas.drawOval(oval, fill);
            }
            canvas.restore();

            // Eyes
            fill.setColor(OUTLINE);
            canvas.drawOval(new android.graphics.RectF(-22f * s, -6f * s, -9f * s, 3f * s), fill);
            canvas.drawOval(new android.graphics.RectF(9f * s, -6f * s, 22f * s, 3f * s), fill);
            fill.setColor(0x66FFFFFF);
            canvas.drawOval(new android.graphics.RectF(-19f * s, -5f * s, -14f * s, 0f * s), fill);
            canvas.drawOval(new android.graphics.RectF(12f * s, -5f * s, 17f * s, 0f * s), fill);

            // Nose + mouth
            path.reset();
            path.moveTo(-4f * s, 8f * s);
            path.lineTo(4f * s, 8f * s);
            path.lineTo(0f, 14f * s);
            path.close();
            fill.setColor(NOSE);
            canvas.drawPath(path, fill);
            stroke.setStrokeWidth(3f * s);
            path.reset();
            path.moveTo(0f, 14f * s);
            path.lineTo(0f, 18f * s);
            path.moveTo(0f, 18f * s);
            path.quadTo(-6f * s, 24f * s, -12f * s, 20f * s);
            path.moveTo(0f, 18f * s);
            path.quadTo(6f * s, 24f * s, 12f * s, 20f * s);
            canvas.drawPath(path, stroke);

            // Whiskers
            for (int side = -1; side <= 1; side += 2) {
                path.reset();
                path.moveTo(side * 20f * s, 12f * s);
                path.lineTo(side * 44f * s, 6f * s);
                path.moveTo(side * 20f * s, 17f * s);
                path.lineTo(side * 44f * s, 20f * s);
                canvas.drawPath(path, stroke);
            }
            canvas.restoreToCount(save);
        }

        @Override public void setAlpha(int alpha) {
            fill.setAlpha(alpha);
            stroke.setAlpha(alpha);
        }

        @Override public void setColorFilter(android.graphics.ColorFilter filter) {
            fill.setColorFilter(filter);
            stroke.setColorFilter(filter);
        }

        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }


    /** Fills its bounds with a circular, centre-cropped bitmap. */
    private static final class CircleBitmapDrawable extends Drawable {
        private final android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.BitmapShader shader;
        private final android.graphics.Matrix matrix = new android.graphics.Matrix();
        private final int bitmapWidth;
        private final int bitmapHeight;
        private float appliedScale = -1f;
        private float appliedRadius = -1f;

        CircleBitmapDrawable(android.graphics.Bitmap bitmap) {
            bitmapWidth = Math.max(1, bitmap.getWidth());
            bitmapHeight = Math.max(1, bitmap.getHeight());
            shader = new android.graphics.BitmapShader(bitmap, android.graphics.Shader.TileMode.CLAMP,
                android.graphics.Shader.TileMode.CLAMP);
            paint.setShader(shader);
        }

        @Override public void draw(android.graphics.Canvas canvas) {
            android.graphics.Rect bounds = getBounds();
            float radius = Math.min(bounds.width(), bounds.height()) * 0.5f;
            if (radius <= 0f) return;
            float scale = (radius * 2f) / Math.min(bitmapWidth, bitmapHeight);
            if (scale != appliedScale || radius != appliedRadius) {
                appliedScale = scale;
                appliedRadius = radius;
                matrix.setScale(scale, scale);
                matrix.postTranslate((radius * 2f - bitmapWidth * scale) * 0.5f,
                    (radius * 2f - bitmapHeight * scale) * 0.5f);
                shader.setLocalMatrix(matrix);
            }
            canvas.drawCircle(bounds.exactCenterX(), bounds.exactCenterY(), radius, paint);
        }

        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
        @Override public void setColorFilter(android.graphics.ColorFilter filter) { paint.setColorFilter(filter); }
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }


    private static final class UpdateFabGear extends Drawable {
        private final GearIconDrawable redGear;
        private final Paint sparkPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private View host;
        private long startedAt;
        private boolean running;
        private final Runnable tick = new Runnable() {
            @Override public void run() {
                if (!running || host == null || !host.isAttachedToWindow()
                        || !android.animation.ValueAnimator.areAnimatorsEnabled()) {
                    running = false;
                    return;
                }
                invalidateSelf();
                host.postOnAnimation(this);
            }
        };

        UpdateFabGear(Context ctx, int redColor) {
            this.redGear = new GearIconDrawable(ctx);
            this.redGear.setColor(redColor);
            sparkPaint.setColor(redColor);
            sparkPaint.setStyle(Paint.Style.FILL);
        }

        void start(View hostView) {
            this.host = hostView;
            if (running || host == null || !android.animation.ValueAnimator.areAnimatorsEnabled()) return;
            running = true;
            startedAt = SystemClock.uptimeMillis();
            host.removeCallbacks(tick);
            host.postOnAnimation(tick);
            invalidateSelf();
        }

        void stop() {
            running = false;
            if (host != null) host.removeCallbacks(tick);
        }

        @Override public int getIntrinsicWidth() { return redGear.getIntrinsicWidth(); }
        @Override public int getIntrinsicHeight() { return redGear.getIntrinsicHeight(); }

        @Override
        public void draw(Canvas canvas) {
            Rect bounds = getBounds();
            redGear.setBounds(bounds);
            float t = running ? Math.max(0f, (SystemClock.uptimeMillis() - startedAt) / 1000f) : 0f;
            float ramp = Math.min(1f, t / 2.0f);
            float angle = (50f * t + 100f * ramp * t) % 360f;
            int saved = canvas.save();
            canvas.rotate(angle, bounds.exactCenterX(), bounds.exactCenterY());
            redGear.draw(canvas);
            canvas.restoreToCount(saved);
            if (!running) return;
            float cx = bounds.exactCenterX();
            float cy = bounds.exactCenterY();
            float baseR = Math.min(bounds.width(), bounds.height()) * 0.44f;
            for (int i = 0; i < 4; i++) {
                float cycle = (t * 1.25f + i * 0.34f) % 1.35f;
                if (cycle > 0.50f) continue;
                float p = cycle / 0.50f;
                double dir = i * 1.6 + Math.floor((t * 1.25f + i * 0.34f) / 1.35f) * 1.9;
                float r = baseR * (0.85f + 0.55f * p);
                float sx = cx + (float) Math.cos(dir) * r;
                float sy = cy + (float) Math.sin(dir) * r;
                sparkPaint.setAlpha(Math.round(235f * (1f - p)));
                canvas.drawCircle(sx, sy, Math.max(1.3f, baseR * 0.13f * (1f - 0.5f * p)), sparkPaint);
            }
        }

        @Override public void setAlpha(int alpha) { redGear.setAlpha(alpha); }
        @Override public void setColorFilter(ColorFilter cf) { redGear.setColorFilter(cf); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

}
