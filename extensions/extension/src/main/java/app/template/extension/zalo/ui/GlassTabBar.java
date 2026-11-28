package app.template.extension.zalo.ui;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.view.View;
import app.template.extension.zalo.settings.NezumiPrefs;
import java.util.WeakHashMap;

public final class GlassTabBar {
    private static final String PREF = "glass_tab_bar";
    private static final WeakHashMap<View, State> bars = new WeakHashMap<>();

    private GlassTabBar() {}

    public static boolean enabled(Context context) {
        return NezumiPrefs.of(context).getBoolean(PREF, true);
    }

    public static void setEnabled(Context context, boolean enabled) {
        NezumiPrefs.of(context).edit().putBoolean(PREF, enabled).apply();
        for (View bar : bars.keySet().toArray(new View[0])) {
            if (bar != null && bar.isAttachedToWindow()) apply(bar);
        }
    }

    public static void attach(View bar) {
        if (bar == null || bars.containsKey(bar)) return;
        bars.put(bar, new State());
        bar.addOnLayoutChangeListener((view, l, t, r, b, ol, ot, or, ob) -> apply(view));
        bar.post(() -> apply(bar));
    }

    private static void apply(View bar) {
        State state = bars.get(bar);
        if (state == null || bar.getHeight() <= 0) return;
        Drawable current = bar.getBackground();
        if (!enabled(bar.getContext())) {
            if (state.glass != null && current == state.glass) assign(bar, state.original);
            state.glass = null;
            return;
        }
        boolean dark = current == state.glass && state.glass != null
            ? ZaloUi.isDarkMode(bar.getContext()) : ZaloUi.isDarkMode(bar.getContext(), bar);
        if (state.glass != null && current == state.glass && dark == state.dark &&
                state.height == bar.getHeight()) return;
        if (state.glass == null || current != state.glass) state.original = current;
        state.dark = dark;
        state.height = bar.getHeight();
        float density = bar.getResources().getDisplayMetrics().density;
        GradientDrawable surface = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            dark ? new int[] {0xEF27374D, 0xEC142131} : new int[] {0xF7FFFFFF, 0xE4EAF4FF});
        surface.setCornerRadius(bar.getHeight() / 2f);
        surface.setStroke(Math.max(1, Math.round(density)), dark ? 0x657B9BBF : 0xFFC8DEFA);
        int horizontal = Math.round(10 * density);
        int vertical = Math.round(3 * density);
        state.glass = new InsetDrawable(surface, horizontal, vertical, horizontal, vertical);
        assign(bar, state.glass);
    }

    private static void assign(View bar, Drawable drawable) {
        int start = bar.getPaddingStart(), top = bar.getPaddingTop();
        int end = bar.getPaddingEnd(), bottom = bar.getPaddingBottom();
        bar.setBackground(drawable);
        bar.setPaddingRelative(start, top, end, bottom);
    }

    private static final class State {
        Drawable original;
        Drawable glass;
        boolean dark;
        int height;
    }
}
