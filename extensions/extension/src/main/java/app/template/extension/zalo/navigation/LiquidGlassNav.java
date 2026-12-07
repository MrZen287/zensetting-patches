package app.template.extension.zalo.navigation;

import android.app.Activity;
import android.content.Context;
import android.content.res.Resources;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewStub;
import android.view.ViewTreeObserver;
import android.widget.AbsListView;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;

import app.template.extension.zalo.buglog.ZenLog;
import app.template.extension.zalo.buglog.Patch;
import app.template.extension.zalo.messages.FoldMessages;
import app.template.extension.zalo.messages.FoldReveal;
import app.template.extension.zalo.navigation.liquidglass.LiquidGlassView;
import app.template.extension.zalo.settings.ZenPrefs;
import app.template.extension.zalo.shared.ZaloEnv;
import app.template.extension.zalo.ui.ZaloUi;

/**
 * Turns the main-screen tab bar into a floating liquid glass pill.
 *
 * <p>Hooks, all on the main thread:
 * <ul>
 *   <li>{@link #wrap} at the end of MainTabView's onCreateView: moves CustomMainTab into a
 *   {@link LiquidGlassView} at the same child index of MainTabFrameLayout (z-order kept: above the
 *   pager and action bar, below the tip container).</li>
 *   <li>{@link #onInsets} at the end of MainTabView's inset handler: the original adds the
 *   navigation-bar inset to the bar height; this puts it back to the bar height and lifts the pill
 *   by inset + 12dp instead.</li>
 *   <li>{@link #pagerHeight} in MainTabFrameLayout.onMeasure: the pager then reaches the screen
 *   bottom and scrolls behind the pill.</li>
 * </ul>
 * Whether a screen is wrapped is decided once, when it is created; every hook is a no-op for a
 * screen that was not wrapped, so with the option off the original layout runs unchanged.
 */
public final class LiquidGlassNav {
    private LiquidGlassNav() { }

    private static final String TAG = "LiquidGlassNav";
    /** Below maintab_tip_container's 8dp, so tips and showcases still draw over the pill. */
    private static final int LIGHT_ELEVATION_DP = 4;
    /**
     * Tint alpha over the refracted backdrop (API 31+) at the default coverage. The lens mixes the
     * tint straight over the backdrop, so anything much above a quarter hides the refraction and
     * reads as frosted plastic.
     */
    private static final int GLASS_TINT_ALPHA_DARK = 0x48;
    private static final int GLASS_TINT_ALPHA_LIGHT = 0x60;
    /** Fixed lens shape (not user settings): rim band, refraction profile and colour boost. */
    private static final float LENS_BEVEL_DP = 18f;
    private static final float LENS_FALLOFF = 1.5f;
    private static final float LENS_SATURATION = 160f;
    /** Tint alpha of the plain fill below API 31 (no blur, so it must carry readability alone). */
    private static final int FLAT_TINT_ALPHA = 0xEB;
    private static final int LIGHT_BOTTOM_NAV = 0xFFFAFBFC;
    private static final int DARK_BOTTOM_NAV = 0xFF333333;

    /** Wrapped screens, keyed by their MainTabFrameLayout root. */
    private static final Map<View, Screen> SCREENS = new WeakHashMap<>();
    private static final Map<LiquidGlassView, Boolean> HEADERS = new WeakHashMap<>();
    private static final Map<LiquidGlassView, Boolean> DIALOG_DOCKS = new WeakHashMap<>();
    private static final int SIDE_MARGIN_DP = 16;
    static final float FLOATING_DOCK_WIDTH_RATIO = 0.75f;
    static final int FLOATING_DOCK_BOTTOM_DP = 12;
    static final int FLOATING_DOCK_HEIGHT_DP = 52;
    private static Method bottomSpacingGetter;

    static void registerHeader(LiquidGlassView header) {
        HEADERS.put(header, Boolean.TRUE);
        applyHeaderLook(header, GlassConfig.fromPrefs(header.getContext()));
    }

    private static void applyHeaderLook(LiquidGlassView header, GlassConfig config) {
        if ("zen_tele_send_circle".equals(header.getTag())) return;
        boolean dark = ZaloUi.isDarkMode(header.getContext());
        applyLook(header, header.getContext(), config, dark);
        if ("zen_folder_tab_dock".equals(header.getTag())) header.setPressEffect(false);
        header.setLensHairline(true);
        header.setBackdropBaseColor(dark ? 0xFF202124 : 0xFFFFFFFF);
        if ("zen_search_glass".equals(header.getTag())) {
            header.setBackdropBaseColor(0);
            android.graphics.drawable.GradientDrawable outline = new android.graphics.drawable.GradientDrawable();
            outline.setCornerRadius((dp(header, 36) + 4) / 2f);
            outline.setColor(android.graphics.Color.TRANSPARENT);
            outline.setStroke(dp(header, 1), dark ? 0x55FFFFFF : 0x4D25374D);
            header.setForeground(outline);
        }
    }

    private static View findMainSearch(View view) {
        if (view.getClass().getName().equals("com.zing.zalo.ui.maintab.MainTabSearchBar")) return view;
        if (!(view instanceof ViewGroup)) return null;
        ViewGroup group = (ViewGroup) view;
        for (int index = 0; index < group.getChildCount(); index++) {
            View match = findMainSearch(group.getChildAt(index));
            if (match != null) return match;
        }
        return null;
    }

    private static void installSearchGlass(ViewGroup frame, Object mainTab) {
        View search = findMainSearch(frame);
        if (search != null) installSearchGlass(frame, search, mainTab);
    }

    private static void installSearchGlass(ViewGroup frame, View search, Object mainTab) {
        ViewGroup actionBar = null;
        for (android.view.ViewParent parent = search.getParent(); parent instanceof ViewGroup;
                parent = parent.getParent()) {
            if (parent.getClass().getName().equals("com.zing.zalo.zview.actionbar.ActionBar")) {
                actionBar = (ViewGroup) parent;
                break;
            }
        }
        if (actionBar == null) return;
        if (!ZenPrefs.glassEnabled(search.getContext(), ZenPrefs.LIQUID_GLASS_MESSAGES)) {
            installBlurProfile(frame, actionBar, search, mainTab);
            return;
        }
        if (actionBar.findViewWithTag("zen_search_glass") != null) {
            applySearchStatusBar(actionBar);
            return;
        }
        LiquidGlassView glass = new LiquidGlassView(search.getContext());
        glass.setTag("zen_search_glass");
        glass.setCornerRadius(dp(search, 18));
        FrameLayout.LayoutParams placement = new FrameLayout.LayoutParams(-1, dp(search, 36) + 4, Gravity.CENTER_VERTICAL);
        placement.leftMargin = dp(search, 8);
        placement.rightMargin = dp(search, 8);
        View pager = directChild(frame, id(frame, "pager"));
        glass.setBackdropSource(pager);
        if (pager != null) pager.setOverScrollMode(View.OVER_SCROLL_NEVER);
        glass.setSampleBelowSource(true);
        glass.setDynamicBackground(true);
        actionBar.addView(glass, 0, placement);
        actionBar.setBackground(null);
        actionBar.setForeground(null);
        for (View branch = search; branch != actionBar; branch = (View) branch.getParent()) {
            branch.setBackground(null);
            if (branch instanceof ViewGroup) branch.setForeground(null);
        }
        boolean dark = ZaloUi.isDarkMode(search.getContext());
        tintSearchControls(actionBar, dark ? 0xFFF3F7FD : android.graphics.Color.BLACK);
        registerHeader(glass);
        SearchButtonGlass groupGlass = new SearchButtonGlass(actionBar, pager, "action_bar_group_tab_btn", "action_bar_group_call_btn");
        SearchButtonGlass qrGlass = new SearchButtonGlass(actionBar, pager, "action_bar_qrcode");
        SearchButtonGlass addGlass = new SearchButtonGlass(actionBar, pager, "action_bar_plus_btn", "action_bar_add_friend_btn", "action_bar_new_chat_btn");
        SearchButtonGlass settingsGlass = new SearchButtonGlass(actionBar, pager, "action_bar_setting_btn");
        SearchButtonGlass zenSettingsGlass = new SearchButtonGlass(actionBar, pager);
        SearchButtonGlass discoveryPostGlass = new SearchButtonGlass(actionBar, pager, "action_bar_new_post_btn");
        SearchButtonGlass discoveryNotificationGlass = new SearchButtonGlass(actionBar, pager, "imgButtonNewNotificationList");
        MessageProfileHeader profile = MessageProfileHeader.create(search, actionBar.findViewById(id(actionBar, "action_bar_search_btn")), pager,
            actionBar, id(actionBar, "action_bar_qrcode"), id(actionBar, "action_bar_plus_btn"), mainTab);
        SearchButtonGlass compactSearchGlass = new SearchButtonGlass(actionBar, pager);
        applySearchStatusBar(actionBar);
        final View statusAnchor = actionBar;
        ViewTreeObserver.OnPreDrawListener statusSync = new ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                if (glass.isShown()) {
                    boolean compact = profile != null && profile.update();
                    glass.setAlpha(compact ? 0f : 1f);
                    compactSearchGlass.update(compact ? profile.searchButton : null);
                    groupGlass.update();
                    qrGlass.update();
                    addGlass.update();
                    settingsGlass.update();
                    View zenGear = statusAnchor.findViewWithTag("zen_pro_gear");
                    zenSettingsGlass.update(zenGear != null && zenGear.isShown() && zenGear.getWidth() > 0 ? zenGear : null);
                    discoveryPostGlass.update();
                    discoveryNotificationGlass.update();
                    if (statusAnchor.hasWindowFocus()) applySearchStatusBar(statusAnchor);
                    if (compact && profile.searchButton instanceof android.widget.ImageView) {
                        android.widget.ImageView icon = (android.widget.ImageView) profile.searchButton;
                        if (icon.getColorFilter() != WHITE_SEARCH_ICON) icon.setColorFilter(WHITE_SEARCH_ICON);
                    } else if (!ZaloUi.isDarkMode(search.getContext())) ensureDarkSearchIcons(statusAnchor);
                }
                return true;
            }
        };
        // [Antigravity 2026-12-06] Avoid duplicate statusSync registration before view attaches
        if (glass.isAttachedToWindow()) glass.getViewTreeObserver().addOnPreDrawListener(statusSync);
        glass.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View view) {
                view.getViewTreeObserver().addOnPreDrawListener(statusSync);
            }
            @Override public void onViewDetachedFromWindow(View view) {
                ViewTreeObserver observer = view.getViewTreeObserver();
                if (observer.isAlive()) observer.removeOnPreDrawListener(statusSync);
            }
        });
    }

    private static void installBlurProfile(ViewGroup frame, ViewGroup actionBar, View search, Object mainTab) {
        View pager = directChild(frame, id(frame, "pager"));
        MessageProfileHeader profile = MessageProfileHeader.create(search,
            actionBar.findViewById(id(actionBar, "action_bar_search_btn")), pager, actionBar,
            id(actionBar, "action_bar_qrcode"), id(actionBar, "action_bar_plus_btn"), mainTab);
        if (profile == null) return;
        // [Antigravity 2026-12-06] Remove profile pre-draw listener on detach to prevent leaks
        ViewTreeObserver.OnPreDrawListener updateProfile = () -> {
            profile.update();
            return true;
        };
        if (search.isAttachedToWindow()) search.getViewTreeObserver().addOnPreDrawListener(updateProfile);
        search.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View view) {
                view.getViewTreeObserver().addOnPreDrawListener(updateProfile);
            }
            @Override public void onViewDetachedFromWindow(View view) {
                ViewTreeObserver observer = view.getViewTreeObserver();
                if (observer.isAlive()) observer.removeOnPreDrawListener(updateProfile);
            }
        });
    }

    private static final class SearchButtonGlass {
        private final ViewGroup host;
        private final View pager;
        private final int[] ids;
        private final int[] hostPosition = new int[2];
        private final int[] buttonPosition = new int[2];
        private LiquidGlassView circle;
        private View styledButton;
        private android.graphics.drawable.Drawable originalForeground;

        SearchButtonGlass(ViewGroup host, View pager, String... resources) {
            this.host = host;
            this.pager = pager;
            ids = new int[resources.length];
            for (int i = 0; i < resources.length; i++) ids[i] = id(host, resources[i]);
        }

        void update() {
            View button = null;
            for (int resourceId : ids) {
                View candidate = resourceId == 0 ? null : host.findViewById(resourceId);
                if (candidate != null && candidate.isShown() && candidate.getWidth() > 0) {
                    button = candidate;
                    break;
                }
            }
            update(button);
        }

        void update(View button) {
            if (styledButton != button) {
                if (styledButton != null) styledButton.setForeground(originalForeground);
                styledButton = button;
                originalForeground = button == null ? null : button.getForeground();
                if (button != null && !"zen_pro_gear".equals(button.getTag())) {
                    boolean dark = ZaloUi.isDarkMode(button.getContext());
                    android.graphics.drawable.GradientDrawable rim = new android.graphics.drawable.GradientDrawable();
                    rim.setShape(android.graphics.drawable.GradientDrawable.OVAL);
                    rim.setColor(android.graphics.Color.TRANSPARENT);
                    rim.setStroke(dp(button, 1), dark ? 0x88FFFFFF : 0x66354C66);
                    android.graphics.drawable.LayerDrawable centered = new android.graphics.drawable.LayerDrawable(
                        new android.graphics.drawable.Drawable[] {rim});
                    centered.setLayerSize(0, dp(button, 36) + 4, dp(button, 36) + 4);
                    centered.setLayerGravity(0, Gravity.CENTER);
                    button.setForeground(centered);
                    for (android.view.ViewParent parent = button.getParent(); parent instanceof ViewGroup && parent != host;
                            parent = parent.getParent()) {
                        if (parent.getClass().getName().endsWith(".ActionBarMenu")) {
                            ((View) parent).setBackground(null);
                            ((View) parent).setForeground(null);
                        }
                    }
                }
            }
            if (button == null) {
                if (circle != null) circle.setVisibility(View.INVISIBLE);
                return;
            }
            if (circle == null) {
                int size = dp(host, 36) + 4;
                circle = new LiquidGlassView(host.getContext());
                circle.setCornerRadius(size / 2f);
                circle.setBackdropSource(pager);
                circle.setSampleBelowSource(true);
                circle.setDynamicBackground(true);
                circle.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                host.addView(circle, 0, new FrameLayout.LayoutParams(size, size, Gravity.TOP | Gravity.LEFT));
                registerHeader(circle);
                circle.setLensHairline(false);
            }
            if (circle.getVisibility() != View.VISIBLE) circle.setVisibility(View.VISIBLE);
            host.getLocationInWindow(hostPosition);
            button.getLocationInWindow(buttonPosition);
            float x = buttonPosition[0] - hostPosition[0] + (button.getWidth() - circle.getLayoutParams().width) / 2f;
            float y = buttonPosition[1] - hostPosition[1] + (button.getHeight() - circle.getLayoutParams().height) / 2f;
            // ActionBar may lay out custom children with a vertical inset.
            // Translation must be relative to the circle actual layout origin.
            float translationX = x - circle.getLeft();
            float translationY = y - circle.getTop();
            if (circle.getTranslationX() != translationX) circle.setTranslationX(translationX);
            if (circle.getTranslationY() != translationY) circle.setTranslationY(translationY);
        }
    }
    static void applySearchStatusBar(View actionBar) {
        boolean dark = ZaloUi.isDarkMode(actionBar.getContext());
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && actionBar.getWindowInsetsController() != null) {
            int flag = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS;
            android.view.WindowInsetsController controller = actionBar.getWindowInsetsController();
            int appearance = dark ? 0 : flag;
            if ((controller.getSystemBarsAppearance() & flag) != appearance) {
                controller.setSystemBarsAppearance(appearance, flag);
            }
        }
    }
    private static final android.graphics.ColorFilter BLACK_SEARCH_ICON =
        new android.graphics.PorterDuffColorFilter(android.graphics.Color.BLACK, android.graphics.PorterDuff.Mode.SRC_IN);
    private static final android.graphics.ColorFilter WHITE_SEARCH_ICON =
        new android.graphics.PorterDuffColorFilter(android.graphics.Color.WHITE, android.graphics.PorterDuff.Mode.SRC_IN);

    static void ensureDarkSearchIcons(View view) {
        if ("zen_pro_gear".equals(view.getTag())) return;
        if (view instanceof android.widget.ImageView) {
            android.widget.ImageView icon = (android.widget.ImageView) view;
            if (icon.getColorFilter() != BLACK_SEARCH_ICON) icon.setColorFilter(BLACK_SEARCH_ICON);
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int index = 0; index < group.getChildCount(); index++) ensureDarkSearchIcons(group.getChildAt(index));
        }
    }

    private static void tintSearchControls(View view, int color) {
        if ("zen_pro_gear".equals(view.getTag())) return;
        if (view instanceof android.widget.ImageView) ((android.widget.ImageView) view).setColorFilter(color);
        if (view instanceof android.widget.TextView) {
            android.widget.TextView text = (android.widget.TextView) view;
            text.setTextColor(color);
            text.setHintTextColor(color);
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int index = 0; index < group.getChildCount(); index++) tintSearchControls(group.getChildAt(index), color);
        }
    }

    private static boolean bottomSpacingLookupFailed;

    /** Recreates the Activity so the main screen is inflated again with the new setting. */
    public static void recreateAfterChange(Context context) {
        Activity activity = ZaloEnv.activityOf(context);
        if (activity != null && !activity.isFinishing() && !activity.isChangingConfigurations()) {
            activity.recreate();
        }
    }

    /**
     * Re-reads the look from the preferences and applies it to every live bar in place (no
     * recreate). Screens created with the option off have no glass and are not in SCREENS.
     */
    public static void applyConfig(Context context) {
        try {
            applyLiveLook(context, GlassConfig.fromPrefs(context));
        } catch (RuntimeException | LinkageError failure) {
            ZenLog.e(Patch.LIQUID_GLASS_NAVIGATION_BAR, TAG, "applyConfig failed", failure);
        }
    }

    /** Applies an in-progress draft look to live bars/headers without persisting prefs yet. */
    public static void previewConfig(Context context, GlassConfig config) {
        if (config == null) return;
        try {
            applyLiveLook(context, config);
        } catch (RuntimeException | LinkageError failure) {
            ZenLog.swallowedOnce(Patch.LIQUID_GLASS_NAVIGATION_BAR, TAG, "previewConfig failed", failure);
        }
    }

    private static void applyLiveLook(Context context, GlassConfig config) {
        for (LiquidGlassView header : new ArrayList<>(HEADERS.keySet())) applyHeaderLook(header, config);
        for (LiquidGlassView dock : new ArrayList<>(DIALOG_DOCKS.keySet())) {
            boolean dark = ZaloUi.isDarkMode(dock.getContext());
            applyDockLook(dock, dock.getContext(), config, dark, ZenPrefs.DockStyle.LIQUID_GLASS);
        }
        for (Screen screen : new ArrayList<>(SCREENS.values())) {
            if (screen.floating) screen.applyFloatingLook(config);
        }
    }

    // ==================== configuration ====================

    /**
     * The user-adjustable look of the bar, backed by the ZenPrefs liquid_glass_* keys.
     * Decomposed optical parameters can be linked dynamically via {@link #linkFrom}.
     */
    public static final class GlassConfig {
        public static final int MAX_BLUR_DP = 8;
        public static final int MAX_REFRACT_DP = 24;
        public static final int MAX_TINT = 80;
        public static final int MAX_DISPERSION = 100;
        public static final int MIN_BEVEL_DP = 4;
        public static final int MAX_BEVEL_DP = 28;
        public static final int MIN_FALLOFF = 40;
        public static final int MAX_FALLOFF = 300;
        public static final int MIN_SPECULAR = 0;
        public static final int MAX_SPECULAR = 150;
        public static final int MIN_SATURATION = 80;
        public static final int MAX_SATURATION = 200;

        public static final int DEFAULT_BLUR_DP = 8;
        public static final int DEFAULT_REFRACT_DP = 24;
        public static final int DEFAULT_TINT_LIGHT = 80;
        public static final int DEFAULT_TINT_DARK = 28;
        public static final int DEFAULT_DISPERSION = 100;
        public static final int DEFAULT_BEVEL_DP = 18;
        public static final int DEFAULT_FALLOFF = 150;
        public static final int DEFAULT_SPECULAR = 100;
        public static final int DEFAULT_SATURATION = 160;
        /** Shader dispersion at 100 %. */
        public static final float FULL_DISPERSION = 0.5f;

        /** Optical slider identity for coupled link updates. */
        public enum OpticalControl {
            BLUR, REFRACT, BEVEL, FALLOFF, TINT, DISPERSION, SPECULAR, SATURATION
        }

        /** Look presets: Clear, Balanced, Frosted; {blur, refract, tintLight, tintDark, dispersion}. */
        public static final int PRESET_CLEAR = 0;
        public static final int PRESET_BALANCED = 1;
        public static final int PRESET_FROSTED = 2;
        private static final int[][] PRESETS = {
            { 0, 18, 24, 18, 60 },
            { 2, 14, 38, 28, 44 },
            { 6, 6, 65, 55, 15 },
        };
        /** Decomposed optics for Clear / Balanced / Frosted: {bevelDp, falloffPct, specular, saturation}. */
        private static final int[][] OPTICAL_PRESETS = {
            { 15, 180, 125, 175 },
            { 13, 150, 100, 160 },
            { 9, 115, 65, 130 },
        };

        public int blurDp = DEFAULT_BLUR_DP;
        public int refractDp = DEFAULT_REFRACT_DP;
        public int tintLight = DEFAULT_TINT_LIGHT;
        public int tintDark = DEFAULT_TINT_DARK;
        public int dispersion = DEFAULT_DISPERSION;
        public int bevelDp = DEFAULT_BEVEL_DP;
        public int falloffPct = DEFAULT_FALLOFF;
        public int specular = DEFAULT_SPECULAR;
        public int saturation = DEFAULT_SATURATION;
        public boolean linked = true;
        public boolean drop = true;
        public boolean drag = true;
        public boolean press = true;

        public static GlassConfig defaults() {
            return new GlassConfig();
        }

        public static GlassConfig fromPrefs(Context context) {
            GlassConfig config = new GlassConfig();
            config.blurDp = clamp(ZenPrefs.integer(context, ZenPrefs.LIQUID_GLASS_BLUR_DP, DEFAULT_BLUR_DP), MAX_BLUR_DP);
            config.refractDp = clamp(ZenPrefs.integer(context, ZenPrefs.LIQUID_GLASS_REFRACT_DP, DEFAULT_REFRACT_DP), MAX_REFRACT_DP);
            config.tintLight = clamp(ZenPrefs.integer(context, ZenPrefs.LIQUID_GLASS_TINT_LIGHT, DEFAULT_TINT_LIGHT), MAX_TINT);
            config.tintDark = clamp(ZenPrefs.integer(context, ZenPrefs.LIQUID_GLASS_TINT_DARK, DEFAULT_TINT_DARK), MAX_TINT);
            config.dispersion = clamp(ZenPrefs.integer(context, ZenPrefs.LIQUID_GLASS_DISPERSION, DEFAULT_DISPERSION), MAX_DISPERSION);
            config.bevelDp = clampRange(ZenPrefs.integer(context, ZenPrefs.LIQUID_GLASS_BEVEL_DP, DEFAULT_BEVEL_DP), MIN_BEVEL_DP, MAX_BEVEL_DP);
            config.falloffPct = clampRange(ZenPrefs.integer(context, ZenPrefs.LIQUID_GLASS_FALLOFF, DEFAULT_FALLOFF), MIN_FALLOFF, MAX_FALLOFF);
            config.specular = clampRange(ZenPrefs.integer(context, ZenPrefs.LIQUID_GLASS_SPECULAR, DEFAULT_SPECULAR), MIN_SPECULAR, MAX_SPECULAR);
            config.saturation = clampRange(ZenPrefs.integer(context, ZenPrefs.LIQUID_GLASS_SATURATION, DEFAULT_SATURATION), MIN_SATURATION, MAX_SATURATION);
            config.linked = ZenPrefs.bool(context, ZenPrefs.LIQUID_GLASS_LINKED, true);
            config.drop = ZenPrefs.bool(context, ZenPrefs.LIQUID_GLASS_DROP, true);
            config.drag = ZenPrefs.bool(context, ZenPrefs.LIQUID_GLASS_DRAG, true);
            config.press = ZenPrefs.bool(context, ZenPrefs.LIQUID_GLASS_PRESS, true);
            return config;
        }

        public void save(Context context) {
            ZenPrefs.of(context).edit()
                .putInt(ZenPrefs.LIQUID_GLASS_BLUR_DP, blurDp)
                .putInt(ZenPrefs.LIQUID_GLASS_REFRACT_DP, refractDp)
                .putInt(ZenPrefs.LIQUID_GLASS_TINT_LIGHT, tintLight)
                .putInt(ZenPrefs.LIQUID_GLASS_TINT_DARK, tintDark)
                .putInt(ZenPrefs.LIQUID_GLASS_DISPERSION, dispersion)
                .putInt(ZenPrefs.LIQUID_GLASS_BEVEL_DP, bevelDp)
                .putInt(ZenPrefs.LIQUID_GLASS_FALLOFF, falloffPct)
                .putInt(ZenPrefs.LIQUID_GLASS_SPECULAR, specular)
                .putInt(ZenPrefs.LIQUID_GLASS_SATURATION, saturation)
                .putBoolean(ZenPrefs.LIQUID_GLASS_LINKED, linked)
                .putBoolean(ZenPrefs.LIQUID_GLASS_DROP, drop)
                .putBoolean(ZenPrefs.LIQUID_GLASS_DRAG, drag)
                .putBoolean(ZenPrefs.LIQUID_GLASS_PRESS, press)
                .apply();
        }

        public GlassConfig copy() {
            GlassConfig copy = new GlassConfig();
            copy.blurDp = blurDp;
            copy.refractDp = refractDp;
            copy.tintLight = tintLight;
            copy.tintDark = tintDark;
            copy.dispersion = dispersion;
            copy.bevelDp = bevelDp;
            copy.falloffPct = falloffPct;
            copy.specular = specular;
            copy.saturation = saturation;
            copy.linked = linked;
            copy.drop = drop;
            copy.drag = drag;
            copy.press = press;
            return copy;
        }

        /** Copies a preset's decomposed optical values; switches stay unchanged. */
        public void applyPreset(int preset) {
            int[] values = PRESETS[preset];
            int[] optics = OPTICAL_PRESETS[preset];
            blurDp = values[0];
            refractDp = values[1];
            tintLight = values[2];
            tintDark = values[3];
            dispersion = values[4];
            bevelDp = optics[0];
            falloffPct = optics[1];
            specular = optics[2];
            saturation = optics[3];
        }

        /** When {@link #linked} is true, co-adjusts physically coupled optical properties. */
        public void linkFrom(OpticalControl source, boolean dark) {
            if (!linked || source == null) return;
            switch (source) {
                case BLUR: {
                    float f = blurDp / (float) MAX_BLUR_DP;
                    if (dark) tintDark = clampRange(Math.round(15f + f * 45f), 0, MAX_TINT);
                    else tintLight = clampRange(Math.round(20f + f * 55f), 0, MAX_TINT);
                    saturation = clampRange(Math.round(180f - f * 50f), MIN_SATURATION, MAX_SATURATION);
                    falloffPct = clampRange(Math.round(185f - f * 70f), MIN_FALLOFF, MAX_FALLOFF);
                    specular = clampRange(Math.round(125f - f * 55f), MIN_SPECULAR, MAX_SPECULAR);
                    break;
                }
                case REFRACT: {
                    float r = refractDp / (float) MAX_REFRACT_DP;
                    bevelDp = clampRange(Math.round(6f + r * 18f), MIN_BEVEL_DP, MAX_BEVEL_DP);
                    dispersion = clampRange(Math.round(r * MAX_DISPERSION), 0, MAX_DISPERSION);
                    specular = clampRange(Math.round(40f + r * 70f), MIN_SPECULAR, MAX_SPECULAR);
                    falloffPct = clampRange(Math.round(90f + r * 100f), MIN_FALLOFF, MAX_FALLOFF);
                    break;
                }
                case BEVEL: {
                    float b = (bevelDp - MIN_BEVEL_DP) / (float) (MAX_BEVEL_DP - MIN_BEVEL_DP);
                    refractDp = clampRange(Math.round(2f + b * 22f), 0, MAX_REFRACT_DP);
                    dispersion = clampRange(Math.round(b * MAX_DISPERSION), 0, MAX_DISPERSION);
                    specular = clampRange(Math.round(45f + b * 70f), MIN_SPECULAR, MAX_SPECULAR);
                    falloffPct = clampRange(Math.round(95f + b * 95f), MIN_FALLOFF, MAX_FALLOFF);
                    break;
                }
                case TINT: {
                    float t = (dark ? tintDark : tintLight) / (float) MAX_TINT;
                    blurDp = clampRange(Math.round(t * 7f), 0, MAX_BLUR_DP);
                    saturation = clampRange(Math.round(180f - t * 50f), MIN_SATURATION, MAX_SATURATION);
                    specular = clampRange(Math.round(130f - t * 60f), MIN_SPECULAR, MAX_SPECULAR);
                    break;
                }
                case DISPERSION: {
                    float d = dispersion / (float) MAX_DISPERSION;
                    refractDp = clampRange(Math.round(4f + d * 20f), 0, MAX_REFRACT_DP);
                    bevelDp = clampRange(Math.round(8f + d * 16f), MIN_BEVEL_DP, MAX_BEVEL_DP);
                    specular = clampRange(Math.round(50f + d * 60f), MIN_SPECULAR, MAX_SPECULAR);
                    break;
                }
                case FALLOFF: {
                    float k = (falloffPct - MIN_FALLOFF) / (float) (MAX_FALLOFF - MIN_FALLOFF);
                    specular = clampRange(Math.round(40f + k * 90f), MIN_SPECULAR, MAX_SPECULAR);
                    bevelDp = clampRange(Math.round(8f + k * 14f), MIN_BEVEL_DP, MAX_BEVEL_DP);
                    break;
                }
                case SPECULAR: {
                    float s = specular / (float) MAX_SPECULAR;
                    falloffPct = clampRange(Math.round(80f + s * 140f), MIN_FALLOFF, MAX_FALLOFF);
                    dispersion = clampRange(Math.round(10f + s * 80f), 0, MAX_DISPERSION);
                    break;
                }
                case SATURATION:
                    break;
            }
        }

        /** The preset whose core look values match, or -1 (custom). */
        public int preset() {
            for (int index = 0; index < PRESETS.length; index++) {
                int[] values = PRESETS[index];
                if (blurDp == values[0] && refractDp == values[1] && tintLight == values[2]
                        && tintDark == values[3] && dispersion == values[4]) {
                    return index;
                }
            }
            return -1;
        }

        /** Shader dispersion: percent of {@link #FULL_DISPERSION}. */
        public float dispersionValue() {
            return dispersion * FULL_DISPERSION / 100f;
        }

        /** Shader edge refraction falloff exponent. */
        public float falloffValue() {
            return falloffPct / 100f;
        }

        /** Shader rim specular highlight multiplier. */
        public float specularValue() {
            return specular / 100f;
        }

        /**
         * Tint alpha over the lens for the theme: round(percent * 255 / 100). The default percentages
         * map to the exact alphas the bar used before it was configurable (0x60 light, 0x48 dark),
         * which whole percents cannot hit.
         */
        public int tintAlpha(boolean dark) {
            int percent = dark ? tintDark : tintLight;
            if (dark && percent == DEFAULT_TINT_DARK) return GLASS_TINT_ALPHA_DARK;
            if (!dark && percent == DEFAULT_TINT_LIGHT) return GLASS_TINT_ALPHA_LIGHT;
            return Math.round(percent * 255 / 100f);
        }

        private static int clamp(int value, int max) {
            return Math.max(0, Math.min(max, value));
        }

        private static int clampRange(int value, int min, int max) {
            return Math.max(min, Math.min(max, value));
        }
    }

    /** Blur, lens, saturation, specular, press effect and tint from {@code config}; same for the real bar and preview. */
    static void applyLook(LiquidGlassView view, Context themed, GlassConfig config, boolean dark) {
        view.setBlurOnly(false);
        view.setLensHairline(false);
        view.setPressEffect(config.press);
        view.setAdaptiveLens(false);
        view.setBlurRadius(dpf(view, config.blurDp));
        view.setLens(dpf(view, config.bevelDp), dpf(view, config.refractDp),
            config.falloffValue(), config.dispersionValue());
        view.setSpecular(config.specularValue());
        view.setSaturation(config.saturation);
        applyTint(view, themed, config, dark);
    }

    /**
     * Hosts the native dock inside dialogs (e.g. Zen Settings) with Nezumi floating pill styling on cover.
     */
    static ViewGroup createDialogDockSurface(android.app.Activity activity, View dock) {
        if (!(dock.getParent() instanceof LiquidGlassView original)) return new FrameLayout(activity);
        View pager = activity.findViewById(id(dock, "pager"));
        boolean dark = ZaloUi.isDarkMode(activity, dock);
        ZenPrefs.DockStyle style = ZenPrefs.dockStyle(activity, FoldMessages.isWideDockViewport(pager == null ? activity.getWindow().getDecorView() : pager));
        if (style == ZenPrefs.DockStyle.DEFAULT) return new FrameLayout(activity);

        LiquidGlassView surface = new LiquidGlassView(activity);
        surface.setTag("zen_blue_dock");
        surface.setBackdropSource(pager);
        surface.setBackdropBaseColor(baseColor(original, activity));
        surface.setDynamicBackground(true);
        surface.setCornerRadius(dp(surface, FLOATING_DOCK_HEIGHT_DP) / 2f);
        applyDockLook(surface, activity, GlassConfig.fromPrefs(activity), dark, style);
        DIALOG_DOCKS.put(surface, Boolean.TRUE);
        return surface;
    }

    private static void applyDockLook(LiquidGlassView view, Context context, GlassConfig config, boolean dark, ZenPrefs.DockStyle style) {
        if (style == ZenPrefs.DockStyle.LIQUID_GLASS) {
            applyLook(view, context, config, dark);
            applyThemeEdge(view, dark);
        }
    }

    static void applySoftBlur(LiquidGlassView view, boolean dark) {
        view.setBlurOnly(true);
        view.setPressEffect(false);
        view.setAdaptiveLens(false);
        view.setLensHairline(false);
        view.setForeground(null);
        view.setBlurRadius(dpf(view, 3f));
        view.setLens(0f, 0f, LENS_FALLOFF, 0f);
        view.setSaturation(100f);
        view.setSpecular(0f);
        view.setTints(dark ? 0x80202429 : 0x80FFFFFF,
            dark ? 0xF0202429 : 0xF0FFFFFF, Color.TRANSPARENT);
    }

    static void applyThemeEdge(LiquidGlassView view, boolean dark) {
        if (dark) return;
        view.setLensHairline(false);
        view.setElevation(dp(view, LIGHT_ELEVATION_DP));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            view.setOutlineAmbientShadowColor(dark ? 0x44000000 : 0x33000000);
            view.setOutlineSpotShadowColor(dark ? 0x66000000 : 0x48000000);
        }
    }

    // ==================== hooks ====================

    public static void orderDockTabs(ArrayList<?> tabs) {
        if (!NezumiPrefs.nativeNavigation() && tabs.size() >= 2) java.util.Collections.swap(tabs, tabs.size() - 2, tabs.size() - 1);
    }

    public static void removeDiscoveryDot(View dot) {
        if (dot != null && !ZenPrefs.stockAppearance(dot.getContext()) && dot.getParent() instanceof ViewGroup) {
            ((ViewGroup) dot.getParent()).removeView(dot);
        }
    }

    public static void showDiscoveryBadge(android.widget.TextView badge, CharSequence text) {
        if (NezumiPrefs.nativeNavigation(badge.getContext())) badge.setText(text);
        else badge.setVisibility(View.INVISIBLE);
    }

    private static void selectInitialMessages(View pager) {
        try {
            Class<?> tabs = Class.forName("ykf", false, pager.getClass().getClassLoader());
            Object model = tabs.getMethod("h").invoke(null);
            int messages = (Integer) tabs.getMethod("k").invoke(model);
            if (messages >= 0) pager.getClass().getMethod("setCurrentItem", int.class, boolean.class)
                .invoke(pager, messages, false);
        } catch (ReflectiveOperationException | RuntimeException failure) {
            ZenLog.swallowedOnce(Patch.LIQUID_GLASS_NAVIGATION_BAR, TAG, "initial Messages selection failed", failure);
        }
    }

    private static final java.util.WeakHashMap<View, java.lang.ref.WeakReference<Object>> MAIN_TAB_HOSTS =
        new java.util.WeakHashMap<>();

    public static void bindMainTab(View root, Object owner) {
        MAIN_TAB_HOSTS.put(root, new java.lang.ref.WeakReference<>(owner));
    }

    public static View findNativeMessagesTab(View dock) {
        try {
            Class<?> model = Class.forName("ykf", false, dock.getClass().getClassLoader());
            int index = (Integer) model.getMethod("k").invoke(model.getMethod("h").invoke(null));
            View[] tabs = (View[]) dock.getClass().getField("b").get(dock);
            if (tabs != null && index >= 0 && index < tabs.length) return tabs[index];
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // Use the resource ID when the native tab model is unavailable.
        }
        int messagesId = id(dock, "maintab_message");
        return messagesId == 0 ? null : dock.findViewById(messagesId);
    }

    public static void setDockLabelVisibility(View label, int visibility) {
        label.setVisibility(ZenPrefs.stockAppearance(label.getContext()) ? visibility : View.INVISIBLE);
    }

    private static void watchDockIcons(ViewGroup dock) {
        java.util.Map<View, Integer> hiddenForCompact = new java.util.WeakHashMap<>();
        View[] messagesTab = {findNativeMessagesTab(dock)};
        int colorId = dock.getResources().getIdentifier("Light_AppBrandingColor", "color",
            dock.getContext().getPackageName());
        int blue = colorId == 0 ? 0xFF0068FF : dock.getContext().getColor(colorId);
        android.graphics.ColorFilter selectedBlue = new android.graphics.PorterDuffColorFilter(
            blue, android.graphics.PorterDuff.Mode.SRC_IN);
        int messageId = id(dock, "maintab_message");
        String[] badgeFields = {"e", "f", "g"};
        int[] tabPosition = new int[2];
        int[] iconPosition = new int[2];
        ViewTreeObserver.OnPreDrawListener draw = () -> {
            if (messagesTab[0] == null || messagesTab[0].getParent() == null) {
                messagesTab[0] = findNativeMessagesTab(dock);
            }
            View settings = dock.findViewWithTag("zen_dock_settings");
            boolean settingsSelected = settings != null && settings.isSelected();
            View selectedTab = selectedNativeTab(dock);
            float density = dock.getResources().getDisplayMetrics().density;
            float collapse = messagesTab[0] == null ? 0f
                : FoldMessages.Pane.collapseProgress(dock, dock.getWidth());
            boolean compact = messagesTab[0] != null && (collapse >= .97f
                || (FoldMessages.isCompactColumn(dock) && dock.getWidth() <= (FoldMessages.COMPACT_COLUMN_DP + 8) * density));
            if (!compact && !hiddenForCompact.isEmpty()) {
                hiddenForCompact.forEach(View::setVisibility);
                hiddenForCompact.clear();
            }
            for (int i = 0; i < dock.getChildCount(); i++) {
                if (!(dock.getChildAt(i) instanceof LinearLayout)) continue;
                LinearLayout row = (LinearLayout) dock.getChildAt(i);
                for (int j = 0; j < row.getChildCount(); j++) {
                    View tab = row.getChildAt(j);
                    if (tab != messagesTab[0]) {
                        View messages = messagesTab[0];
                        float offset = messages == null ? 0f
                            : collapse * (messages.getLeft() + messages.getTranslationX() - tab.getLeft());
                        float drop = collapse * collapse * row.getHeight();
                        float fade = Math.max(0f, 1f - collapse * 1.4f);
                        if (tab.getTranslationX() != offset) tab.setTranslationX(offset);
                        if (tab.getTranslationY() != drop) tab.setTranslationY(drop);
                        if (tab.getZ() != 0f) tab.setZ(0f);
                        if (tab.getAlpha() != fade) tab.setAlpha(fade);
                    } else {
                        float center = (row.getWidth() - tab.getWidth()) * .5f;
                        float offset = collapse * (center - tab.getLeft());
                        float topZ = dp(dock, 4);
                        if (tab.getTranslationX() != offset) tab.setTranslationX(offset);
                        if (tab.getZ() != topZ) tab.setZ(topZ);
                        if (tab.getAlpha() != 1f) tab.setAlpha(1f);
                    }
                    if (compact && tab != messagesTab[0]) {
                        hiddenForCompact.putIfAbsent(tab, tab.getVisibility());
                        if (tab.getVisibility() != View.GONE) tab.setVisibility(View.GONE);
                        continue;
                    }
                    try {
                        Class<?> type = tab.getClass();
                        hideDockBadgeComponents(tab);
                        for (String field : badgeFields) hideDiscoveryBadge((View) type.getField(field).get(tab));
                        android.widget.TextView label = (android.widget.TextView) type.getField("a").get(tab);
                        if (label != null) {
                            if (android.text.TextUtils.isEmpty(tab.getContentDescription())) {
                                tab.setContentDescription(label.getText());
                            }
                            if (label.getVisibility() != View.GONE) label.setVisibility(View.GONE);
                        }
                        View iconGroup = (View) type.getField("b").get(tab);
                        android.widget.ImageView inactive = (android.widget.ImageView) type.getField("c").get(tab);
                        android.widget.ImageView active = (android.widget.ImageView) type.getField("d").get(tab);
                        if (inactive != null && active != null && inactive != active
                                && (settingsSelected || selectedTab != null)) {
                            boolean selected = !settingsSelected && tab == selectedTab;
                            active.setVisibility(selected ? View.VISIBLE : View.INVISIBLE);
                            inactive.setVisibility(selected ? View.INVISIBLE : View.VISIBLE);
                            if (active.getAlpha() != 1f) active.setAlpha(1f);
                            if (inactive.getAlpha() != 1f) inactive.setAlpha(1f);
                        }
                        View reference = active != null && active.getVisibility() == View.VISIBLE ? active : inactive;
                        if (iconGroup != null && reference != null && reference.getHeight() > 0) {
                            tab.getLocationInWindow(tabPosition);
                            reference.getLocationInWindow(iconPosition);
                            float delta = tabPosition[1] + (tab.getHeight() - reference.getHeight()) / 2f
                                - iconPosition[1];
                            if (Math.abs(delta) >= 1f) iconGroup.setTranslationY(iconGroup.getTranslationY() + delta);
                        }
                        if (tab == messagesTab[0] && iconGroup != null && reference != null) {
                            View avatar = dock.getRootView().findViewWithTag("zen_message_header_avatar");
                            View pager = dock.getRootView().findViewById(id(dock, "pager"));
                            if (collapse == 0f && avatar != null && avatar.isShown() && pager != null
                                    && FoldMessages.visibleListColumn(pager, new Rect()) != null) {
                                avatar.getLocationInWindow(tabPosition);
                                reference.getLocationInWindow(iconPosition);
                                float delta = tabPosition[0] + avatar.getWidth() / 2f
                                    - iconPosition[0] - reference.getWidth() / 2f;
                                if (Math.abs(delta) >= 1f) iconGroup.setTranslationX(iconGroup.getTranslationX() + delta);
                            } else if (iconGroup.getTranslationX() != 0f) {
                                iconGroup.setTranslationX(0f);
                            }
                        }
                        if (tab == messagesTab[0] || (messageId != 0 && tab.getId() == messageId)) {
                            boolean selected = !settingsSelected && (selectedTab == null
                                ? active != null && active.getVisibility() == View.VISIBLE : tab == selectedTab);
                            tintMessagesIcon(active, selected, selectedBlue);
                            tintMessagesIcon(inactive, false, selectedBlue);
                        }
                    } catch (ReflectiveOperationException ignored) {
                        // This row child is not a native dock tab.
                    }
                }
            }
            return true;
        };
        if (dock.isAttachedToWindow()) dock.getViewTreeObserver().addOnPreDrawListener(draw);
        dock.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View view) {
                view.getViewTreeObserver().addOnPreDrawListener(draw);
            }

            @Override public void onViewDetachedFromWindow(View view) {
                ViewTreeObserver observer = view.getViewTreeObserver();
                if (observer.isAlive()) observer.removeOnPreDrawListener(draw);
            }
        });
    }

    private static View selectedNativeTab(View dock) {
        try {
            View[] tabs = (View[]) dock.getClass().getField("b").get(dock);
            Integer selected = app.template.extension.zalo.messages.FoldDockSwipe.selectedTab(dock);
            if (selected == null) {
                View pager = dock.getRootView().findViewById(id(dock, "pager"));
                if (pager != null) selected = (Integer) pager.getClass().getMethod("getCurrentItem").invoke(pager);
            }
            return tabs != null && selected != null && selected >= 0 && selected < tabs.length
                ? tabs[selected] : null;
        } catch (ReflectiveOperationException | RuntimeException unavailable) {
            return null;
        }
    }

    private static void tintMessagesIcon(android.widget.ImageView icon, boolean selected,
            android.graphics.ColorFilter selectedBlue) {
        if (icon == null) return;
        if (selected && icon.getColorFilter() != selectedBlue) icon.setColorFilter(selectedBlue);
        else if (!selected && icon.getColorFilter() == selectedBlue) icon.clearColorFilter();
    }
    private static void addSettingsGear(ViewGroup dock) {
        if (dock.findViewWithTag("zen_dock_settings") != null) return;
        for (int index = 0; index < dock.getChildCount(); index++) {
            if (!(dock.getChildAt(index) instanceof LinearLayout row)) continue;
            Context context = row.getContext();
            android.widget.ImageButton gear = new android.widget.ImageButton(context);
            gear.setTag("zen_dock_settings");
            gear.setContentDescription("Cài đặt Zen");
            gear.setBackgroundColor(android.graphics.Color.TRANSPARENT);
            boolean dark = ZaloUi.isDarkMode(context);
            Drawable outline = ZaloUi.zdsIcon(context, "setting", dark);
            if (outline == null) outline = ZaloUi.gearIcon(context);
            outline = outline.mutate();
            outline.clearColorFilter();
            outline.setTint(ZaloUi.secondaryText(dark));
            // [Antigravity 2026-12-06] Use separate SelectedDockGear instances per StateListDrawable callback
            SelectedDockGear selectedNormalGear = new SelectedDockGear(ZaloUi.accentColor(dark));
            SelectedDockGear selectedUpdateGear = new SelectedDockGear(ZaloUi.accentColor(dark));
            UpdateDockGear updateGear = new UpdateDockGear(0xFFFB4D58, gear);
            var normalStates = new android.graphics.drawable.StateListDrawable();
            normalStates.addState(new int[]{android.R.attr.state_selected}, selectedNormalGear);
            normalStates.addState(new int[0], outline);
            var updateStates = new android.graphics.drawable.StateListDrawable();
            updateStates.addState(new int[]{android.R.attr.state_selected}, selectedUpdateGear);
            updateStates.addState(new int[0], updateGear);
            int side = Math.round(28 * context.getResources().getDisplayMetrics().density);
            var normalCentered = new android.graphics.drawable.LayerDrawable(new Drawable[]{normalStates});
            normalCentered.setLayerSize(0, side, side);
            normalCentered.setLayerGravity(0, Gravity.CENTER);
            var updateCentered = new android.graphics.drawable.LayerDrawable(new Drawable[]{updateStates});
            updateCentered.setLayerSize(0, side, side);
            updateCentered.setLayerGravity(0, Gravity.CENTER);
            gear.setScaleType(android.widget.ImageView.ScaleType.CENTER_INSIDE);
            gear.setImageDrawable(normalCentered);
            boolean[] updateActive = {false};
            Runnable applyUpdateState = () -> {
                boolean hasUpdate = app.template.extension.zalo.update.ZenReleaseCheck.cached(context) != null;
                if (updateActive[0] != hasUpdate) {
                    updateActive[0] = hasUpdate;
                    gear.setImageDrawable(hasUpdate ? updateCentered : normalCentered);
                }
                if (hasUpdate && gear.isAttachedToWindow() && gear.hasWindowFocus() && !gear.isSelected()) {
                    updateGear.start();
                } else {
                    updateGear.stop();
                }
            };
            gear.setOnClickListener(source -> {
                if (gear.isSelected()) return;
                gear.setSelected(true);
                updateGear.stop();
                Runnable reset = () -> {
                    gear.setSelected(false);
                    applyUpdateState.run();
                };
                try {
                    app.template.extension.zalo.settings.ZenSettingsPage.showFromDock(gear, reset);
                } catch (RuntimeException failure) {
                    reset.run();
                    ZenLog.w(Patch.LIQUID_GLASS_NAVIGATION_BAR, TAG, "Could not open dock settings");
                }
            });
            Runnable checkForUpdate = () -> {
                applyUpdateState.run();
                app.template.extension.zalo.update.ZenReleaseCheck.check(context, false,
                    (release, success) -> applyUpdateState.run());
            };
            gear.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                private android.view.ViewTreeObserver observer;
                private final android.view.ViewTreeObserver.OnWindowFocusChangeListener focus = focused -> {
                    if (focused) checkForUpdate.run();
                    else updateGear.stop();
                };

                @Override public void onViewAttachedToWindow(View view) {
                    observer = view.getViewTreeObserver();
                    observer.addOnWindowFocusChangeListener(focus);
                    if (view.hasWindowFocus()) checkForUpdate.run();
                }

                @Override public void onViewDetachedFromWindow(View view) {
                    updateGear.stop();
                    if (observer != null && observer.isAlive()) observer.removeOnWindowFocusChangeListener(focus);
                    observer = null;
                }
            });
            row.addView(gear, new LinearLayout.LayoutParams(
                Math.round(44 * context.getResources().getDisplayMetrics().density), -1));
            return;
        }
    }

    private static final class SelectedDockGear extends Drawable {
        private final android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Path outline = new android.graphics.Path();
        private final int blue;
        private int alpha = 255;
        private final android.graphics.CornerPathEffect roundedTeeth = new android.graphics.CornerPathEffect(.7f);

        SelectedDockGear(int blue) {
            this.blue = blue;
            float[] radii = {8.1f, 8.1f, 10.6f, 10.6f, 8.1f, 8.1f};
            for (int tooth = 0; tooth < 8; tooth++) {
                for (int point = 0; point < radii.length; point++) {
                    double angle = (tooth + (point - 2.5) / radii.length) * Math.PI / 4 - Math.PI / 2;
                    float x = 12f + radii[point] * (float) Math.cos(angle);
                    float y = 12f + radii[point] * (float) Math.sin(angle);
                    if (tooth == 0 && point == 0) outline.moveTo(x, y);
                    else outline.lineTo(x, y);
                }
            }
            outline.close();
        }

        @Override public void draw(android.graphics.Canvas canvas) {
            Rect bounds = getBounds();
            int saved = canvas.save();
            canvas.translate(bounds.left, bounds.top);
            canvas.scale(bounds.width() / 24f, bounds.height() / 24f);
            paint.setColor(blue);
            paint.setAlpha(alpha);
            paint.setPathEffect(roundedTeeth);
            canvas.drawPath(outline, paint);
            paint.setPathEffect(null);
            paint.setColor(Color.WHITE);
            paint.setAlpha(alpha);
            canvas.drawCircle(12f, 12f, 3.3f, paint);
            canvas.restoreToCount(saved);
        }

        @Override public void setAlpha(int alpha) {
            if (this.alpha != alpha) {
                this.alpha = alpha;
                invalidateSelf();
            }
        }

        @Override public void setColorFilter(android.graphics.ColorFilter filter) {
            paint.setColorFilter(filter);
            invalidateSelf();
        }

        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }

    // [Antigravity 2026-12-06] Red accelerating gear + occasional sparks when a Zen APK update is available
    private static final class UpdateDockGear extends Drawable {
        private final SelectedDockGear redGear;
        private final View host;
        private final android.graphics.Paint sparkPaint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private boolean running;
        private long startedAt;
        private final Runnable tick = new Runnable() {
            @Override public void run() {
                if (!running || !host.isAttachedToWindow() || !host.isShown() || !host.hasWindowFocus()
                        || !android.animation.ValueAnimator.areAnimatorsEnabled()) {
                    running = false;
                    return;
                }
                invalidateSelf();
                host.postOnAnimation(this);
            }
        };

        UpdateDockGear(int red, View host) {
            this.redGear = new SelectedDockGear(red);
            this.host = host;
            sparkPaint.setColor(red);
        }

        void start() {
            if (running || !android.animation.ValueAnimator.areAnimatorsEnabled()) return;
            running = true;
            startedAt = android.os.SystemClock.uptimeMillis();
            host.removeCallbacks(tick);
            host.postOnAnimation(tick);
            invalidateSelf();
        }

        void stop() {
            running = false;
            host.removeCallbacks(tick);
        }

        @Override public void draw(android.graphics.Canvas canvas) {
            Rect bounds = getBounds();
            redGear.setBounds(bounds);
            float t = running ? Math.max(0f, (android.os.SystemClock.uptimeMillis() - startedAt) / 1000f) : 0f;
            // Ramp slowly from ~45 deg/s up to ~240 deg/s (faster than Zen settings idle spin)
            float ramp = Math.min(1f, t / 2.2f);
            float angle = (45f * t + 97.5f * ramp * t) % 360f;
            int saved = canvas.save();
            canvas.rotate(angle, bounds.exactCenterX(), bounds.exactCenterY());
            redGear.draw(canvas);
            canvas.restoreToCount(saved);
            if (!running) return;
            float cx = bounds.exactCenterX();
            float cy = bounds.exactCenterY();
            float baseR = Math.min(bounds.width(), bounds.height()) * 0.48f;
            for (int i = 0; i < 3; i++) {
                float cycle = (t * 1.15f + i * 0.37f) % 1.4f;
                if (cycle > 0.45f) continue;
                float p = cycle / 0.45f;
                double dir = (i * 2.1 + Math.floor((t * 1.15f + i * 0.37f) / 1.4f) * 1.7);
                float r = baseR * (0.85f + 0.55f * p);
                float sx = cx + (float) Math.cos(dir) * r;
                float sy = cy + (float) Math.sin(dir) * r;
                sparkPaint.setAlpha(Math.round(230f * (1f - p)));
                canvas.drawCircle(sx, sy, Math.max(1.2f, baseR * 0.12f * (1f - 0.5f * p)), sparkPaint);
            }
        }

        @Override public void setAlpha(int alpha) { redGear.setAlpha(alpha); }
        @Override public void setColorFilter(android.graphics.ColorFilter filter) { redGear.setColorFilter(filter); }
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }

    public static void spaceDockIcons(ViewGroup dock, int widthSpec) {
        if (ZenPrefs.stockAppearance(dock.getContext())) return;
        if (View.MeasureSpec.getMode(widthSpec) != View.MeasureSpec.EXACTLY) return;
        for (int i = 0; i < dock.getChildCount(); i++) {
            if (!(dock.getChildAt(i) instanceof android.widget.LinearLayout)) continue;
            ViewGroup row = (ViewGroup) dock.getChildAt(i);
            int count = 0;
            for (int j = 0; j < row.getChildCount(); j++) {
                if (row.getChildAt(j).getVisibility() == View.VISIBLE) count++;
            }
            int available = View.MeasureSpec.getSize(widthSpec) - dock.getPaddingLeft()
                - dock.getPaddingRight() - row.getPaddingLeft() - row.getPaddingRight();
            if (count == 0 || available <= 0) return;
            int visibleIndex = 0;
            for (int j = 0; j < row.getChildCount(); j++) {
                View icon = row.getChildAt(j);
                ViewGroup.LayoutParams params = icon.getLayoutParams();
                int width = icon.getVisibility() == View.VISIBLE
                    ? available / count + (visibleIndex++ < available % count ? 1 : 0) : 0;
                if (params.width != width) {
                    params.width = width;
                    icon.forceLayout();
                    row.forceLayout();
                }
            }
            return;
        }
    }

    /** End of MainTabView.onCreateView; {@code root} is the inflated MainTabFrameLayout. */
    public static void wrap(View root) {
        java.lang.ref.WeakReference<Object> owner = MAIN_TAB_HOSTS.remove(root);
        Object mainTab = owner == null ? null : owner.get();
        try {
            if (!(root instanceof ViewGroup) || SCREENS.containsKey(root)) return;

            ViewGroup frame = (ViewGroup) root;
            View tab = directChild(frame, id(root, "sliding_tabs"));
            View pager = directChild(frame, id(root, "pager"));
            if (tab == null || pager == null) {
                ZenLog.w(Patch.LIQUID_GLASS_NAVIGATION_BAR, TAG, "tab bar or pager not found, keeping the original bar");
                return;
            }
            if (NezumiPrefs.nativeNavigation(root.getContext())) return;
            selectInitialMessages(pager);
            if (NezumiPrefs.surfaceEffect(root.getContext(), NezumiPrefs.LIQUID_GLASS_NAV)) {
                Screen screen = new Screen(frame, tab, pager);
                screen.install();
                SCREENS.put(root, screen);
            }
            selectInitialMessages(pager);
            Screen screen = new Screen(frame, tab, pager);
            screen.install();
            SCREENS.put(root, screen);
            if (ZenPrefs.surfaceEffect(root.getContext(), ZenPrefs.LIQUID_GLASS_MESSAGES)
                    || ZenPrefs.customAvatar(root.getContext(), ZenPrefs.MESSAGES_AVATAR)) {
                frame.post(() -> {
                    try {
                        installSearchGlass(frame, mainTab);
                    } catch (RuntimeException | LinkageError failure) {
                        ZenLog.swallowedOnce(Patch.LIQUID_GLASS_NAVIGATION_BAR, TAG, "search setup failed", failure);
                    }
                });
            }
        } catch (RuntimeException | LinkageError failure) {
            ZenLog.e(Patch.LIQUID_GLASS_NAVIGATION_BAR, TAG, "wrap failed, keeping the original bar", failure);
        }
    }

    /** End of MainTabView's inset handler; {@code tab} is CustomMainTab, {@code inset} the bottom inset (px). */
    public static void onInsets(View tab, int inset) {
        try {
            Screen screen = tab != null && tab.getParent() instanceof LiquidGlassView
                ? SCREENS.get(((View) tab.getParent()).getParent()) : null;
            if (screen != null) screen.applyInset(inset);
        } catch (RuntimeException | LinkageError failure) {
            ZenLog.swallowedOnce(Patch.LIQUID_GLASS_NAVIGATION_BAR, TAG, "inset update failed", failure);
        }
    }

    /**
     * MainTabFrameLayout.onMeasure, before the pager's height spec is made. {@code height} is the
     * original "frame - action bar - bar height - bottom spacing"; a wrapped screen gets the bar
     * height and bottom spacing back, so the pager ends at the frame bottom.
     */
    public static int pagerHeight(View frame, int height) {
        Screen screen = SCREENS.get(frame);
        if (screen == null) return height;
        return height + screen.nativeBarHeight + bottomSpacing(frame, screen.inset) + screen.foldChrome.pagerExtraHeight();
    }

    // ==================== screen state ====================

    private static final class Screen implements ViewTreeObserver.OnGlobalLayoutListener {
        private final ViewGroup frame;
        private final View tab;
        private final View pager;
        private final int nativeBarHeight;
        private final int floatingBarHeight;
        private final int sideMargin;
        private final int actionDeleteId;
        private final int actionMarkReadId;
        private final int[] overlayIds;
        private LiquidGlassView glass;
        private GlassTabIndicator indicator;
        private int inset;
        private boolean walkPending;
        private ViewTreeObserver observer;

        private final Map<View, int[]> paddedViews = new WeakHashMap<>();
        private final Map<View, int[]> liftedViews = new WeakHashMap<>();
        private final int[] location = new int[2];
        private final Runnable walk = this::walkPages;
        private final Rect visibleFoldBounds = new Rect();
        private final FoldChrome foldChrome;
        private View previousFoldColumn;
        private boolean foldExitPending;
        private final ColorDrawable timelineDockLine = new ColorDrawable();
        private boolean timelineDockLineShown;
        private Integer editorHeaderVisibility;
        private Integer searchHeaderVisibility;
        private Drawable nativeTabBackground;
        private float nativeTabElevation;
        private boolean floating;
        private ZenPrefs.DockStyle appliedDockStyle = ZenPrefs.DockStyle.DEFAULT;
        private boolean darkMode;

        Screen(ViewGroup frame, View tab, View pager) {
            this.frame = frame;
            this.tab = tab;
            this.pager = pager;
            darkMode = ZaloUi.isDarkMode(frame.getContext());
            foldChrome = new FoldChrome(frame, pager, directChild(frame, id(frame, "zalo_action_bar")));
            Resources res = frame.getResources();
            int dimen = res.getIdentifier("height_tab_main", "dimen", frame.getContext().getPackageName());
            ViewGroup.LayoutParams params = tab.getLayoutParams();
            // height_tab_main is exactly what onMeasure subtracts; the XML height is the same dimen.
            nativeBarHeight = dimen != 0 ? res.getDimensionPixelSize(dimen)
                : params != null && params.height > 0 ? params.height : dp(frame, 52);
            floatingBarHeight = dp(frame, FLOATING_DOCK_HEIGHT_DP);
            sideMargin = dp(frame, SIDE_MARGIN_DP);
            actionDeleteId = id(frame, "action_delete");
            actionMarkReadId = id(frame, "action_mark_as_read");
            overlayIds = new int[] {
                id(frame, "bottom_banner"), id(frame, "stub_undo_delete_conversation"), id(frame, "banner_bottom"),
            };
        }

        void install() {
            Context context = frame.getContext();
            LiquidGlassView view = new LiquidGlassView(context);
            view.setTag("zen_blue_dock");
            view.setElevation(0f);
            view.setBackdropSource(pager);
            view.useNativeTabBackground(true);
            view.setCornerRadius(floatingBarHeight / 2f);
            int base = baseColor(frame, tab.getContext());
            view.setBackdropBaseColor(base);
            nativeTabBackground = tab.getBackground();
            nativeTabElevation = tab.getElevation();

            FrameLayout.LayoutParams glassParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, nativeBarHeight, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            glassParams.leftMargin = 0;
            glassParams.rightMargin = 0;
            glassParams.bottomMargin = 0;

            int index = frame.indexOfChild(tab);
            ViewGroup.LayoutParams originalTabParams = tab.getLayoutParams();
            frame.removeViewAt(index);
            try {
                view.addView(tab, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, nativeBarHeight));
                if (tab instanceof ViewGroup) {
                    try {
                        indicator = GlassTabIndicator.attach(view, (ViewGroup) tab, pager, base, darkMode);
                        if (indicator != null) indicator.setDropEnabled(false);
                    } catch (RuntimeException | LinkageError failure) {
                        ZenLog.swallowedOnce(Patch.LIQUID_GLASS_NAVIGATION_BAR, TAG, "tab indicator failed", failure);
                    }
                }
                frame.addView(view, index, glassParams);
            } catch (RuntimeException failure) {
                // Put the original bar back where it was before giving up.
                if (tab.getParent() instanceof ViewGroup) ((ViewGroup) tab.getParent()).removeView(tab);
                if (view.getParent() == frame) frame.removeView(view);
                frame.addView(tab, index, originalTabParams);
                throw failure;
            }
            glass = view;
            if (view.isAttachedToWindow()) {
                observer = frame.getViewTreeObserver();
                observer.addOnGlobalLayoutListener(this);
            }
            view.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                @Override
                public void onViewAttachedToWindow(View attached) {
                    ViewTreeObserver current = frame.getViewTreeObserver();
                    if (observer != current && current.isAlive()) {
                        current.addOnGlobalLayoutListener(Screen.this);
                        observer = current;
                    }
                    scheduleWalk();
                }

                @Override
                public void onViewDetachedFromWindow(View detached) {
                    if (observer != null && observer.isAlive()) observer.removeOnGlobalLayoutListener(Screen.this);
                    observer = null;
                    foldChrome.reset();
                }
            });
        }

        private int activeBarHeight() {
            return floating ? floatingBarHeight : nativeBarHeight;
        }

        void applyInset(int bottomInset) {
            int barHeight = activeBarHeight();
            ViewGroup.LayoutParams tabParams = tab.getLayoutParams();
            if (tabParams != null && tabParams.height != barHeight) {
                tabParams.height = barHeight;
                tab.setLayoutParams(tabParams);
            }
            ViewGroup.LayoutParams params = glass.getLayoutParams();
            if (params instanceof ViewGroup.MarginLayoutParams) {
                ViewGroup.MarginLayoutParams margins = (ViewGroup.MarginLayoutParams) params;
                int bottom = dockBottomMargin(bottomInset);
                if (margins.bottomMargin != bottom) {
                    margins.bottomMargin = bottom;
                    glass.setLayoutParams(margins);
                }
            }
            if (inset != bottomInset) {
                inset = bottomInset;
                scheduleWalk();
            }
        }

        private int dockBottomMargin(int bottomInset) {
            return Math.max(0, bottomInset) + (floating ? dp(frame, FLOATING_DOCK_BOTTOM_DP) : 0);
        }

        private int overlap() {
            return activeBarHeight() + dockBottomMargin(inset);
        }

        private void setFloating(boolean enabled) {
            if (floating == enabled) return;
            floating = enabled;
            glass.useNativeTabBackground(!enabled);
            glass.setCornerRadius(enabled ? floatingBarHeight / 2f : 0f);
            tab.setBackground(enabled ? null : nativeTabBackground);
            tab.setElevation(enabled ? 0f : nativeTabElevation);
            ViewGroup.LayoutParams tabParams = tab.getLayoutParams();
            int wantedTabHeight = activeBarHeight();
            if (tabParams != null && tabParams.height != wantedTabHeight) {
                tabParams.height = wantedTabHeight;
                tab.setLayoutParams(tabParams);
            }
            if (enabled) applyFloatingLook(GlassConfig.fromPrefs(frame.getContext()));
            else {
                glass.setElevation(0f);
                glass.setPressEffect(false);
                if (indicator != null) indicator.disableForNativeBar();
            }
        }

        private void applyFloatingLook(GlassConfig config) {
            Context context = tab.getContext();
            boolean dark = ZaloUi.isDarkMode(context);
            ZenPrefs.DockStyle style = ZenPrefs.dockStyle(context, FoldMessages.isWideDockViewport(pager));
            applyDockLook(glass, context, config, dark, style);
            if (indicator != null) indicator.applyConfig(config);
        }

        private int floatingDockWidth() {
            int available = frame.getWidth() - frame.getPaddingLeft() - frame.getPaddingRight();
            return available > sideMargin * 2
                ? Math.min(Math.round(available * FLOATING_DOCK_WIDTH_RATIO), available - sideMargin * 2)
                : ViewGroup.LayoutParams.MATCH_PARENT;
        }

        @Override
        public void onGlobalLayout() {
            boolean currentDarkMode = ZaloUi.isDarkMode(frame.getContext());
            boolean themeChanged = darkMode != currentDarkMode;
            if (themeChanged) {
                darkMode = currentDarkMode;
                FoldReveal.cancelEntrance(pager);
                if (previousFoldColumn != null) FoldReveal.cancelEntrance(previousFoldColumn);
            }
            View header = directChild(frame, id(frame, "zalo_action_bar"));
            if (FoldMessages.hasFullScreenPhotoEditor(pager)) {
                updateTimelineDockLine(false, 0);
                foldChrome.fadeStatusForPhotoEditor();
                if (header != null && editorHeaderVisibility == null) {
                    editorHeaderVisibility = header.getVisibility();
                    header.setVisibility(View.INVISIBLE);
                }
                updateMultiSelect();
                return;
            }
            if (header != null && editorHeaderVisibility != null) {
                header.setVisibility(editorHeaderVisibility);
                editorHeaderVisibility = null;
            }
            FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) glass.getLayoutParams();
            View listColumn = FoldMessages.visibleListColumn(pager, visibleFoldBounds);
            boolean timeline = listColumn == null && FoldMessages.useFoldTimelineDock(pager);
            if (listColumn == null && previousFoldColumn != null) {
                if (!foldExitPending) {
                    foldExitPending = true;
                    frame.postOnAnimation(() -> {
                        foldExitPending = false;
                        if (FoldMessages.visibleListColumn(pager, visibleFoldBounds) == null) {
                            previousFoldColumn = null;
                        }
                        if (frame.isAttachedToWindow()) onGlobalLayout();
                    });
                }
                return;
            }
            previousFoldColumn = listColumn;
            Context context = frame.getContext();
            boolean foldDock = FoldMessages.isFoldWidth(pager);
            ZenPrefs.DockStyle style = ZenPrefs.dockStyle(context, FoldMessages.isWideDockViewport(pager));
            if (style != appliedDockStyle) {
                appliedDockStyle = style;
                boolean useBackdrop = style != ZenPrefs.DockStyle.DEFAULT;
                if (floating && useBackdrop) applyFloatingLook(GlassConfig.fromPrefs(context));
                else setFloating(useBackdrop);
            } else if (themeChanged && floating) {
                applyFloatingLook(GlassConfig.fromPrefs(context));
            }
            boolean hideHeader = FoldMessages.hasLeftPaneHeader(listColumn);
            if (header != null && hideHeader && searchHeaderVisibility == null) {
                searchHeaderVisibility = header.getVisibility();
                header.setVisibility(View.INVISIBLE);
            } else if (header != null && !hideHeader && searchHeaderVisibility != null) {
                header.setVisibility(searchHeaderVisibility);
                searchHeaderVisibility = null;
            }
            int width = floating ? floatingDockWidth() : ViewGroup.LayoutParams.MATCH_PARENT;
            int barHeight = activeBarHeight();
            int leftMargin = 0;
            int rightMargin = 0;
            int gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
            int bottomMargin = dockBottomMargin(inset);
            if (listColumn != null) {
                listColumn.getLocationOnScreen(location);
                int listLeft = location[0];
                frame.getLocationOnScreen(location);
                int gap = 0;
                leftMargin = Math.max(0, listLeft - location[0] - frame.getPaddingLeft()) + gap;
                rightMargin = 0;
                width = listColumn.getWidth() - gap * 2;
                gravity = Gravity.BOTTOM | Gravity.LEFT;
            } else if (foldDock) {
                width = FoldMessages.listColumnWidth(pager, pager.getWidth());
                gravity = Gravity.BOTTOM | Gravity.LEFT;
            }
            ViewGroup.LayoutParams tabParams = tab.getLayoutParams();
            if (tabParams != null && tabParams.height != barHeight) {
                tabParams.height = barHeight;
                tab.setLayoutParams(tabParams);
            }
            if (params.width != width || params.height != barHeight || params.gravity != gravity
                    || params.leftMargin != leftMargin || params.rightMargin != rightMargin
                    || params.bottomMargin != bottomMargin) {
                params.width = width;
                params.height = barHeight;
                params.gravity = gravity;
                params.leftMargin = leftMargin;
                params.rightMargin = rightMargin;
                params.bottomMargin = bottomMargin;
                glass.setLayoutParams(params);
            }
            updateTimelineDockLine(timeline && glass.isShown() && !floating, width);
            try {
                foldChrome.update(listColumn, glass);
            } catch (RuntimeException | LinkageError failure) {
                foldChrome.reset();
                ZenLog.swallowedOnce(Patch.LIQUID_GLASS_NAVIGATION_BAR, TAG, "Fold chrome layout failed", failure);
            }
            updateMultiSelect();
            scheduleWalk();
        }

        private void updateTimelineDockLine(boolean show, int dockWidth) {
            if (!show) {
                if (timelineDockLineShown) frame.getOverlay().remove(timelineDockLine);
                timelineDockLineShown = false;
                return;
            }
            int color = tab.getBackground() instanceof ColorDrawable
                ? ((ColorDrawable) tab.getBackground()).getColor() : Color.TRANSPARENT;
            if (Color.alpha(color) == 0) {
                color = ZaloUi.isDarkMode(frame.getContext()) ? DARK_BOTTOM_NAV : LIGHT_BOTTOM_NAV;
            }
            timelineDockLine.setColor(color);
            int y = frame.getHeight() - frame.getPaddingBottom() - inset - nativeBarHeight;
            timelineDockLine.setBounds(frame.getPaddingLeft() + dockWidth, y,
                frame.getWidth() - frame.getPaddingRight(), y + Math.max(1, dp(frame, 1)));
            if (!timelineDockLineShown) frame.getOverlay().add(timelineDockLine);
            timelineDockLineShown = true;
        }

        /**
         * Messages multi-select: MessagesView builds the bottom action bar (layout
         * tab_msg_bottom_action_layout: a LinearLayout with action_delete, action_mark_as_read, ...) and
         * adds it straight to this frame; leaving the mode removes it again. The pill hides meanwhile.
         */
        private void updateMultiSelect() {
            if (glass == null || actionDeleteId == 0) return;
            boolean shown = false;
            for (int index = 0; index < frame.getChildCount() && !shown; index++) {
                View child = frame.getChildAt(index);
                if (child == glass || child == pager || !(child instanceof LinearLayout)) continue;
                if (child.getVisibility() == View.GONE) continue;
                shown = child.findViewById(actionDeleteId) != null
                    && (actionMarkReadId == 0 || child.findViewById(actionMarkReadId) != null);
            }
            int visibility = shown ? View.INVISIBLE : View.VISIBLE;
            if (FoldMessages.hasFullScreenPhotoEditor(pager)) visibility = View.INVISIBLE;
            if (glass.getVisibility() != visibility) glass.setVisibility(visibility);
        }

        private void scheduleWalk() {
            if (walkPending || glass == null) return;
            walkPending = true;
            glass.post(walk);
        }

        /**
         * Pages are created lazily (a loading view first), and nested pagers create theirs later
         * still, so this runs again after every layout pass. Applied values are remembered per view;
         * a view is only touched again when the overlap changed or its own value was reset.
         */
        private void walkPages() {
            walkPending = false;
            try {
                if (pager.getHeight() <= 0) return;
                pager.getLocationOnScreen(location);
                int pagerBottom = location[1] + pager.getHeight();
                visit(pager, pagerBottom, overlap(), 0);
            } catch (RuntimeException | LinkageError failure) {
                ZenLog.swallowedOnce(Patch.LIQUID_GLASS_NAVIGATION_BAR, TAG, "content padding failed", failure);
            }
        }

        private void visit(View view, int pagerBottom, int overlap, int depth) {
            if (FoldMessages.isChatColumn(view)) return;
            int viewId = view.getId();
            if (viewId != View.NO_ID && isOverlay(viewId)) {
                lift(view, overlap);
                return;
            }
            if (view instanceof ViewStub || view.getVisibility() == View.GONE) return;
            if (view != pager && isScroller(view)) {
                if (reachesBottom(view, pagerBottom)) {
                    // ScrollView.onInterceptTouchEvent bails out while canScrollVertically(1) is
                    // false, and that check compares the child's bottom with the full height,
                    // ignoring bottom padding. Content that only overflows because of our padding
                    // (tab Me) then never scrolls on a drag, so grow the child instead.
                    ScrollView scroll = view instanceof ScrollView ? (ScrollView) view : null;
                    if (scroll != null && scroll.getChildCount() == 1) pad(scroll.getChildAt(0), overlap);
                    else pad(view, overlap);
                }
                return;
            }
            if (!(view instanceof ViewGroup) || depth > 24) return;
            ViewGroup group = (ViewGroup) view;
            for (int index = 0; index < group.getChildCount(); index++) {
                visit(group.getChildAt(index), pagerBottom, overlap, depth + 1);
            }
        }

        private boolean isOverlay(int viewId) {
            for (int overlay : overlayIds) {
                if (overlay != 0 && overlay == viewId) return true;
            }
            return false;
        }

        /** Tall scrollers whose bottom edge is the pager's bottom (within 2dp) slide under the pill. */
        private boolean reachesBottom(View view, int pagerBottom) {
            if (view.getHeight() < pager.getHeight() / 3) return false;
            view.getLocationOnScreen(location);
            return Math.abs(location[1] + view.getHeight() - pagerBottom) <= dp(view, 2);
        }

        /** Bottom padding = its own padding + overlap; the list draws under the pill (clipToPadding off). */
        private void pad(View view, int overlap) {
            int current = view.getPaddingBottom();
            int[] state = paddedViews.get(view);
            int original = state != null && current == state[1] ? state[0] : current;
            int wanted = original + overlap;
            if (state != null && current == wanted) return;
            paddedViews.put(view, new int[] { original, wanted });
            view.setPadding(view.getPaddingLeft(), view.getPaddingTop(), view.getPaddingRight(), wanted);
            if (view instanceof ViewGroup) ((ViewGroup) view).setClipToPadding(false);
        }

        /**
         * Bottom-anchored overlays (Messages bottom_banner and the undo-delete stub, Contacts
         * banner_bottom) get a bottom margin instead. A ViewStub hands its LayoutParams to the view
         * it inflates, so lifting the stub lifts that view too.
         */
        private void lift(View view, int overlap) {
            ViewGroup.LayoutParams params = view.getLayoutParams();
            if (!(params instanceof ViewGroup.MarginLayoutParams)) return;
            ViewGroup.MarginLayoutParams margins = (ViewGroup.MarginLayoutParams) params;
            int[] state = liftedViews.get(view);
            int original = state != null && margins.bottomMargin == state[1] ? state[0] : margins.bottomMargin;
            int wanted = original + overlap;
            if (state != null && margins.bottomMargin == wanted) return;
            liftedViews.put(view, new int[] { original, wanted });
            margins.bottomMargin = wanted;
            view.setLayoutParams(margins);
        }
    }

    // ==================== helpers ====================

    private static final Map<Class<?>, Boolean> SCROLLER_CLASSES = new HashMap<>();

    /** ListView/GridView, ScrollView, and (by class name, no compile-time dependency) RecyclerView and NestedScrollView. */
    private static boolean isScroller(View view) {
        if (view instanceof AbsListView || view instanceof ScrollView) return true;
        Class<?> type = view.getClass();
        Boolean known = SCROLLER_CLASSES.get(type);
        if (known != null) return known;
        boolean scroller = false;
        for (Class<?> current = type; current != null && current != View.class; current = current.getSuperclass()) {
            String name = current.getName();
            if (name.equals("androidx.recyclerview.widget.RecyclerView")
                    || name.equals("androidx.core.widget.NestedScrollView")) {
                scroller = true;
                break;
            }
        }
        SCROLLER_CLASSES.put(type, scroller);
        return scroller;
    }

    /** The bar colour from the theme attribute ?BottomNav (light, dark and the AMOLED patch's colour). */
    private static void applyTint(LiquidGlassView view, Context context, GlassConfig config, boolean dark) {
        int color = 0;
        boolean resolved = false;
        int attr = context.getResources().getIdentifier("BottomNav", "attr", context.getPackageName());
        if (attr != 0) {
            TypedValue value = new TypedValue();
            if (context.getTheme().resolveAttribute(attr, value, true)) {
                if (value.type >= TypedValue.TYPE_FIRST_COLOR_INT && value.type <= TypedValue.TYPE_LAST_COLOR_INT) {
                    color = value.data;
                    resolved = true;
                } else if (value.resourceId != 0) {
                    color = context.getColor(value.resourceId);
                    resolved = true;
                }
            }
        }
        if (!resolved) color = dark ? DARK_BOTTOM_NAV : LIGHT_BOTTOM_NAV;
        int rgb = !dark && "zen_blue_dock".equals(view.getTag()) ? 0x000068FF
            : dark ? color & 0x00FFFFFF : 0x00FFFFFF;
        int lensAlpha = config.tintAlpha(dark);
        int glassAlpha = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ? lensAlpha : FLAT_TINT_ALPHA;
        int hairline = dark ? 0x26FFFFFF : 0x14000000;
        view.setTints((glassAlpha << 24) | rgb, (FLAT_TINT_ALPHA << 24) | rgb, hairline);
        if (Color.alpha(color) == 0) {
            ZenLog.w(Patch.LIQUID_GLASS_NAVIGATION_BAR, TAG, "?BottomNav resolved to a transparent colour");
        }
    }

    /**
     * The opaque colour behind the pager on screen: the first opaque ColorDrawable background of the
     * frame or an ancestor, else the theme's windowBackground, else an opaque ?BottomNav-like default.
     */
    private static int baseColor(View frame, Context context) {
        for (View view = frame; view != null; view = view.getParent() instanceof View ? (View) view.getParent() : null) {
            if (view.getBackground() instanceof ColorDrawable) {
                int color = ((ColorDrawable) view.getBackground()).getColor();
                if (Color.alpha(color) == 0xFF) return color;
            }
        }
        TypedValue value = new TypedValue();
        if (context.getTheme().resolveAttribute(android.R.attr.windowBackground, value, true)) {
            if (value.type >= TypedValue.TYPE_FIRST_COLOR_INT && value.type <= TypedValue.TYPE_LAST_COLOR_INT
                    && Color.alpha(value.data) == 0xFF) {
                return value.data;
            }
            if (value.resourceId != 0) {
                try {
                    Drawable drawable = context.getDrawable(value.resourceId);
                    if (drawable instanceof ColorDrawable && Color.alpha(((ColorDrawable) drawable).getColor()) == 0xFF) {
                        return ((ColorDrawable) drawable).getColor();
                    }
                } catch (RuntimeException ignored) {
                    // Not a drawable (or not loadable here); use the default below.
                }
            }
        }
        return ZaloUi.isDarkMode(context) ? 0xFF1E1E1E : Color.WHITE;
    }

    /** MainTabFrameLayout.getBottomSpacing() (a real, public name); falls back to the last inset seen. */
    private static int bottomSpacing(View frame, int fallback) {
        if (!bottomSpacingLookupFailed) {
            try {
                if (bottomSpacingGetter == null) bottomSpacingGetter = frame.getClass().getMethod("getBottomSpacing");
                return (Integer) bottomSpacingGetter.invoke(frame);
            } catch (ReflectiveOperationException | RuntimeException failure) {
                bottomSpacingLookupFailed = true;
                ZenLog.swallowedOnce(Patch.LIQUID_GLASS_NAVIGATION_BAR, TAG,
                    "MainTabFrameLayout.getBottomSpacing unavailable, using the last inset", failure);
            }
        }
        return Math.max(0, fallback);
    }

    private static View directChild(ViewGroup parent, int childId) {
        if (childId == 0) return null;
        for (int index = 0; index < parent.getChildCount(); index++) {
            View child = parent.getChildAt(index);
            if (child.getId() == childId) return child;
        }
        return null;
    }

    private static int id(View view, String name) {
        Context context = view.getContext();
        return context.getResources().getIdentifier(name, "id", context.getPackageName());
    }

    static int dp(View view, int value) {
        return Math.round(value * view.getResources().getDisplayMetrics().density);
    }

    static float dpf(View view, float value) {
        return value * view.getResources().getDisplayMetrics().density;
    }
}
