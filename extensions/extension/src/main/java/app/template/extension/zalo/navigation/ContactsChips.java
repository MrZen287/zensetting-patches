package app.template.extension.zalo.navigation;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.HorizontalScrollView;

import java.util.ArrayList;
import java.util.List;
import java.util.WeakHashMap;

/**
 * Hides the Contacts tab's flat chip strip (Tất cả / Bạn bè / OA) in Liquid Glass, so the contact list starts
 * directly under the search field. Nothing is moved or restyled: the row is simply collapsed.
 */
public final class ContactsChips {
    private ContactsChips() { }

    private static final String[] CHIP_IDS = {"chip_tab_all", "chip_tab_friend", "chip_tab_oa"};
    private static final WeakHashMap<View, Boolean> DONE = new WeakHashMap<>();

    public static void install(View root) {
        if (root == null) return;
        Context ctx = root.getContext();
        if (!ZenLiquidGlass.isActive(ctx)) return;
        if (DONE.containsKey(root)) return;

        ViewGroup strip = findById(ctx, root, "chip_tabs_container");
        if (strip == null) strip = findById(ctx, root, "chip_tabs_scroll");
        if (strip == null) strip = findChipRow(root);
        if (strip == null) return;
        DONE.put(root, Boolean.TRUE);

        // Collapse instead of hiding alone: the strip is the first row of the list, so it must stop taking height.
        ViewGroup.LayoutParams params = strip.getLayoutParams();
        if (params != null) {
            params.height = 0;
            strip.setLayoutParams(params);
        }
        strip.setVisibility(View.GONE);
        View parent = strip.getParent() instanceof View view ? view : null;
        if (parent != null && parent.getLayoutParams() != null) {
            parent.getLayoutParams().height = 0;
            parent.setLayoutParams(parent.getLayoutParams());
            parent.setVisibility(View.GONE);
        }
    }

    private static ViewGroup findById(Context ctx, View root, String name) {
        int id = ctx.getResources().getIdentifier(name, "id", ctx.getPackageName());
        if (id == 0) return null;
        View found = root.findViewById(id);
        return found instanceof ViewGroup group ? group : null;
    }

    /** Fallback when the ids move: the row that directly holds the three chips. */
    private static ViewGroup findChipRow(View root) {
        List<View> stack = new ArrayList<>();
        stack.add(root);
        while (!stack.isEmpty()) {
            View view = stack.remove(stack.size() - 1);
            if (view instanceof ViewGroup group) {
                int clickable = 0;
                for (int i = 0; i < group.getChildCount(); i++) {
                    if (group.getChildAt(i).isClickable()) clickable++;
                }
                if (group.getChildCount() >= 2 && group.getChildCount() <= 4 && clickable >= 2
                        && isChipStrip(group)) {
                    return group;
                }
                for (int i = 0; i < group.getChildCount(); i++) stack.add(group.getChildAt(i));
            }
        }
        return null;
    }

    private static boolean isChipStrip(ViewGroup group) {
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child instanceof HorizontalScrollView || child instanceof android.widget.TextView) return true;
        }
        return false;
    }
}
