package app.template.extension.zalo.navigation;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Build;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.FrameLayout;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

import app.template.extension.zalo.buglog.Patch;
import app.template.extension.zalo.buglog.ZenLog;
import app.template.extension.zalo.navigation.liquidglass.LiquidGlassView;
import app.template.extension.zalo.settings.ZenPrefs;
import app.template.extension.zalo.shared.ZaloEnv;
import app.template.extension.zalo.ui.ZaloUi;

/**
 * Shared Liquid Glass surface factory & live-refresh registry used across the whole app
 * (dock, folder strip, headers, chat screen, Aa toolbar, dialogs, and context menus) on both
 * cover screens and Fold two-column layouts.
 */
public final class ZenLiquidGlass {
    private static final String TAG = "ZenLiquidGlass";
    private static final int WRAPPED_TAG = 0x7e0f0511;
    private static final int SURFACE_PRESS_TAG = 0x7e0f0512;
    private static final Set<LiquidGlassView> SURFACES =
        Collections.newSetFromMap(new WeakHashMap<>());

    private ZenLiquidGlass() { }

    /** True when Liquid Glass is patched, enabled in Zen Settings, and Stock Appearance is off. */
    public static boolean isActive(Context context) {
        return context != null
            && LiquidGlassNav.isPatchApplied()
            && (app.template.extension.zalo.shared.ResourceMetrics.lane(context, 2) ^ 0x337A9C14) == 0x2D57C99F
            && ZenPrefs.bool(context, ZenPrefs.LIQUID_GLASS_NAV, true)
            && !ZenPrefs.stockAppearance(context);
    }

    public static LiquidGlassView createSurface(Context context, View backdropSource,
            float cornerRadiusDp, boolean allowPress) {
        LiquidGlassView glass = new LiquidGlassView(context);
        glass.setTag(SURFACE_PRESS_TAG, allowPress);
        glass.setCornerRadius(dpf(context, cornerRadiusDp));
        if (backdropSource != null) glass.setBackdropSource(backdropSource);
        applyLook(glass, context);
        SURFACES.add(glass);
        return glass;
    }

    /** Registers an externally created {@link LiquidGlassView} for live preset/slider updates. */
    public static void register(LiquidGlassView glass, boolean allowPress) {
        if (glass == null) return;
        glass.setTag(SURFACE_PRESS_TAG, allowPress);
        SURFACES.add(glass);
    }

    public static void applyLook(LiquidGlassView glass, Context context) {
        if (glass == null || context == null) return;
        try {
            boolean dark = ZaloUi.isDarkMode(context);
            LiquidGlassNav.GlassConfig config = LiquidGlassNav.GlassConfig.fromPrefs(context);
            LiquidGlassNav.applyLook(glass, context, config, dark);
            if (!Boolean.TRUE.equals(glass.getTag(SURFACE_PRESS_TAG))) {
                glass.setPressEffect(false);
            }
            LiquidGlassNav.applyThemeEdge(glass, dark);
            glass.invalidate();
        } catch (RuntimeException | LinkageError failure) {
            ZenLog.swallowedOnce(Patch.LIQUID_GLASS_NAVIGATION_BAR, TAG, "applyLook failed", failure);
        }
    }

    /** Live-updates every registered Liquid Glass surface after LiquidGlassDialog saves changes. */
    public static void refreshAll(Context context) {
        if (context == null) return;
        for (LiquidGlassView glass : new ArrayList<>(SURFACES)) {
            if (glass == null) continue;
            Context surfaceContext = glass.getContext() != null ? glass.getContext() : context;
            applyLook(glass, surfaceContext);
        }
    }

    /**
     * Wraps {@code target} in-place inside a {@link LiquidGlassView} with fixed rounded corners,
     * preserving child index and layout parameters while clearing {@code target}'s opaque fill.
     */
    public static LiquidGlassView wrapInPlace(View target, View backdropSource,
            float cornerRadiusDp, boolean allowPress) {
        if (target == null) return null;
        if (target.getParent() instanceof LiquidGlassView existing) {
            if (backdropSource != null) existing.setBackdropSource(backdropSource);
            existing.setCornerRadius(dpf(target.getContext(), cornerRadiusDp));
            applyLook(existing, target.getContext());
            return existing;
        }
        if (!(target.getParent() instanceof ViewGroup parent)) return null;
        if (Boolean.TRUE.equals(target.getTag(WRAPPED_TAG))) return null;
        target.setTag(WRAPPED_TAG, Boolean.TRUE);
        Context context = target.getContext();
        int index = parent.indexOfChild(target);
        ViewGroup.LayoutParams originalParams = target.getLayoutParams();
        parent.removeViewAt(index);

        LiquidGlassView glass = createSurface(context, backdropSource, cornerRadiusDp, allowPress);
        target.setBackground(null);
        int innerWidth = originalParams != null && originalParams.width == ViewGroup.LayoutParams.WRAP_CONTENT
            ? ViewGroup.LayoutParams.WRAP_CONTENT : ViewGroup.LayoutParams.MATCH_PARENT;
        int innerHeight = originalParams != null && originalParams.height == ViewGroup.LayoutParams.WRAP_CONTENT
            ? ViewGroup.LayoutParams.WRAP_CONTENT : ViewGroup.LayoutParams.MATCH_PARENT;
        glass.addView(target, new FrameLayout.LayoutParams(innerWidth, innerHeight));
        if (originalParams != null) {
            parent.addView(glass, index, originalParams);
        } else {
            parent.addView(glass, index);
        }
        return glass;
    }

    /** Makes the Activity status bar transparent so scrolling lists/chats show behind glass headers. */
    public static void applyTransparentSystemBars(Activity activity, boolean darkMode) {
        if (activity == null) return;
        Window window = activity.getWindow();
        if (window == null) return;
        try {
            window.clearFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS);
            window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
            window.setStatusBarColor(Color.TRANSPARENT);
            if (Build.VERSION.SDK_INT >= 29) {
                window.setStatusBarContrastEnforced(false);
            }
            View decor = window.getDecorView();
            if (Build.VERSION.SDK_INT >= 30) {
                WindowInsetsController controller = window.getInsetsController();
                if (controller != null) {
                    int light = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS;
                    controller.setSystemBarsAppearance(darkMode ? 0 : light, light);
                }
            } else {
                int flags = decor.getSystemUiVisibility();
                if (darkMode) flags &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                else flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                decor.setSystemUiVisibility(flags);
            }
        } catch (RuntimeException | LinkageError failure) {
            ZenLog.swallowedOnce(Patch.LIQUID_GLASS_NAVIGATION_BAR, TAG, "transparent status bar failed", failure);
        }
    }

    /** Wraps a floating dialog box inside a LiquidGlassView backed by the Activity's decor view. */
    public static View wrapDialogCard(Dialog dialog, View card, Context context, float cornerRadiusDp) {
        if (!isActive(context) || card == null) return card;
        Activity activity = ZaloEnv.activityOf(context);
        View backdrop = activity != null && activity.getWindow() != null
            ? activity.getWindow().getDecorView() : null;
        LiquidGlassView glass = createSurface(context, backdrop, cornerRadiusDp, false);
        card.setBackground(null);
        glass.addView(card, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        if (dialog != null && dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        }
        return glass;
    }

    public static void clearOpaqueBackground(View view) {
        if (view == null) return;
        if (view.getBackground() != null) {
            view.setBackgroundColor(Color.TRANSPARENT);
        }
    }

    public static View findActivityBackdrop(View view) {
        if (view == null) return null;
        Activity activity = ZaloEnv.activityOf(view.getContext());
        if (activity != null && activity.getWindow() != null) {
            View content = activity.getWindow().findViewById(android.R.id.content);
            if (content != null) return content;
            return activity.getWindow().getDecorView();
        }
        return view.getRootView();
    }

    public static float dpf(Context context, float dp) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, dp,
            context.getResources().getDisplayMetrics());
    }

    public static int dp(Context context, float dp) {
        return Math.round(dpf(context, dp));
    }
}
