package app.template.extension.zalo.navigation;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;

import java.util.ArrayList;
import java.util.List;
import java.util.WeakHashMap;

/**
 * Replaces the Contacts tab's chip strip (Tất cả / Bạn bè / OA) with the same floating capsule the conversation
 * list uses, keeping the three original chips inside it so their selection handlers keep working.
 *
 * <p>Only active in Liquid Glass; the stock look leaves Zalo's own row alone.
 */
public final class ContactsChips {
    private ContactsChips() { }

    private static final int BAR_HEIGHT_DP = 38;
    private static final int GAP_DP = 10;
    private static final int INSET_DP = 12;
    private static final String[] CHIP_IDS = {"chip_tab_all", "chip_tab_friend", "chip_tab_oa"};

    private static final WeakHashMap<View, Boolean> DONE = new WeakHashMap<>();

    public static void install(View root) {
        if (root == null) return;
        Context ctx = root.getContext();
        if (!ZenLiquidGlass.isActive(ctx)) return;
        if (DONE.containsKey(root)) return;

        ViewGroup strip = findById(ctx, root, "chip_tabs_container");
        ViewGroup rail = findById(ctx, root, "chip_tabs_scroll");
        ViewGroup hide = rail != null ? rail : strip;
        if (hide == null) hide = findChipRow(root);
        if (hide == null) return;
        if (!(hide.getParent() instanceof ViewGroup slot)) return;

        List<View> chips = new ArrayList<>();
        for (String name : CHIP_IDS) {
            View chip = findById(ctx, hide, name);
            if (chip != null) chips.add(chip);
        }
        if (chips.isEmpty() && strip != null) {
            for (int i = 0; i < strip.getChildCount() && chips.size() < 3; i++) {
                View child = strip.getChildAt(i);
                if (child instanceof ViewGroup || child.isClickable()) chips.add(child);
            }
        }
        if (chips.isEmpty()) return;
        DONE.put(root, Boolean.TRUE);

        int height = ZenLiquidGlass.dp(ctx, BAR_HEIGHT_DP);
        FrameLayoutPanel holder = new FrameLayoutPanel(ctx);
        holder.setClipChildren(false);
        holder.setClipToPadding(false);

        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        int pad = ZenLiquidGlass.dp(ctx, 4);
        row.setPadding(pad, 0, pad, 0);

        for (View chip : chips) {
            if (chip.getParent() instanceof ViewGroup old) old.removeView(chip);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
            row.addView(chip, lp);
            chip.setSelected(chip.isSelected());
        }

        View backdrop = ZenScrolls.findScrollable(root);
        applySurface(holder, ctx, backdrop);
        holder.addView(row, new android.widget.FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Hide the original row but keep its slot so the list below does not jump.
        hide.setVisibility(View.GONE);
        if (hide.getLayoutParams() != null) hide.getLayoutParams().height = 0;

        int index = slot.indexOfChild(hide);
        ViewGroup.LayoutParams stripLp = hide.getLayoutParams();
        int inset = ZenLiquidGlass.dp(ctx, INSET_DP);
        int gap = ZenLiquidGlass.dp(ctx, GAP_DP);
        ViewGroup.LayoutParams lp = stripLp != null
            ? new ViewGroup.LayoutParams(stripLp.width == 0 ? ViewGroup.LayoutParams.MATCH_PARENT : stripLp.width,
                height + gap * 2)
            : new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, height + gap * 2);
        if (lp instanceof ViewGroup.MarginLayoutParams margins) {
            margins.leftMargin = inset;
            margins.rightMargin = inset;
            margins.topMargin = gap;
            margins.bottomMargin = gap;
        }
        slot.addView(holder, Math.max(0, index), lp);
    }

    /** A FrameLayout that reports a fixed height so the capsule never depends on the chips' own metrics. */
    private static final class FrameLayoutPanel extends android.widget.FrameLayout {
        FrameLayoutPanel(Context context) { super(context); }
    }

    private static void applySurface(View panel, Context ctx, View backdrop) {
        boolean dark = app.template.extension.zalo.ui.ZaloUi.isDarkMode(ctx);
        if (backdrop != null) {
            try {
                app.template.extension.zalo.navigation.liquidglass.LiquidGlassView glass =
                    ZenLiquidGlass.createSurface(ctx, backdrop, ZenLiquidGlass.CAPSULE_RADIUS_DP, false);
                if (glass != null) {
                    ZenLiquidGlass.applyLook(glass, ctx);
                    glass.setElevation(0f);
                    glass.setClickable(false);
                    glass.setFocusable(false);
                    ((ViewGroup) panel).addView(glass, new android.widget.FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                    return;
                }
            } catch (RuntimeException | LinkageError failure) {
                app.template.extension.zalo.buglog.ZenLog.swallowedOnce(
                    app.template.extension.zalo.buglog.Patch.ZEN_NAVIGATION_BAR, "ContactsChips",
                    "contacts chip glass failed", failure);
            }
        }
        GradientDrawable fallback = new GradientDrawable();
        fallback.setShape(GradientDrawable.RECTANGLE);
        fallback.setCornerRadius(ZenLiquidGlass.dp(ctx, ZenLiquidGlass.CAPSULE_RADIUS_DP));
        fallback.setColor(dark ? 0x3A1E2738 : 0x26FFFFFF);
        fallback.setStroke(Math.max(1, ZenLiquidGlass.dp(ctx, 1)), dark ? 0x52FFFFFF : 0x2E000000);
        panel.setBackground(fallback);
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
                    View child = group.getChildAt(i);
                    if (child.isClickable()) clickable++;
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
