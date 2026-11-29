package app.template.extension.zalo.ui;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.view.ViewGroup;
import app.template.extension.zalo.settings.NezumiPrefs;
import java.util.WeakHashMap;

public final class LiquidGlass {
    private static final String PREF = "liquid_glass_preview";
    private static final String TAB = "com.zing.zalo.ui.maintab.widget.CustomMainTab";
    private static final WeakHashMap<View, Surface> surfaces = new WeakHashMap<>();

    private LiquidGlass() {}

    public static boolean enabled(Context context) {
        return NezumiPrefs.of(context).getBoolean(PREF, false);
    }

    public static void setEnabled(Context context, boolean enabled) {
        NezumiPrefs.of(context).edit().putBoolean(PREF, enabled).apply();
        for (View view : surfaces.keySet().toArray(new View[0])) {
            Surface surface = surfaces.get(view);
            if (surface != null) apply(view, surface);
        }
    }

    public static void findNavigation(View anchor) {
        View tab = findTab(anchor.getRootView());
        if (tab != null) attach(tab, false);
    }

    private static View findTab(View view) {
        if (TAB.equals(view.getClass().getName())) return view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = findTab(group.getChildAt(i));
                if (found != null) return found;
            }
        }
        return null;
    }

    public static void attach(View view, boolean whiteText) {
        Surface state = surfaces.get(view);
        if (state == null) {
            state = new Surface(whiteText, ZaloUi.isDarkMode(view.getContext(), view));
            surfaces.put(view, state);
        }
        apply(view, state);
    }

    private static void apply(View view, Surface state) {
        Drawable current = view.getBackground();
        if (!enabled(view.getContext())) {
            if (state.glass != null && current == state.glass) assign(view, state.original);
            state.glass = null;
            state.original = null;
            return;
        }
        if (state.glass != null && state.glass == current) return;
        state.original = current;
        boolean dark = state.whiteText || state.dark || ZaloUi.isDarkMode(view.getContext(), view);
        int[] colors = state.whiteText
            ? new int[] {0xFF174E8A, 0xF2153763, 0xFF214F78}
            : dark ? new int[] {0xF337506B, 0xE91B2B42, 0xF227405B}
                   : new int[] {0xFBFFFFFF, 0xEAF0F7FF, 0xF2DCEFFF};
        GradientDrawable visual = new GradientDrawable(GradientDrawable.Orientation.TL_BR, colors);
        visual.setCornerRadius(16 * view.getResources().getDisplayMetrics().density);
        visual.setStroke(1, dark ? 0x887DA5CD : 0xFFC6E4FB);
        state.glass = visual;
        assign(view, visual);
    }

    private static void assign(View view, Drawable background) {
        int start = view.getPaddingStart(), top = view.getPaddingTop();
        int end = view.getPaddingEnd(), bottom = view.getPaddingBottom();
        view.setBackground(background);
        view.setPaddingRelative(start, top, end, bottom);
    }

    private static final class Surface {
        final boolean whiteText;
        final boolean dark;
        Drawable original;
        Drawable glass;

        Surface(boolean whiteText, boolean dark) {
            this.whiteText = whiteText;
            this.dark = dark;
        }
    }
}
