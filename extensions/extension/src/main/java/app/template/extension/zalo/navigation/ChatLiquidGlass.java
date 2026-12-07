package app.template.extension.zalo.navigation;

import android.content.Context;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import app.template.extension.zalo.buglog.Patch;
import app.template.extension.zalo.buglog.ZenLog;
import app.template.extension.zalo.messages.FoldMessages;
import app.template.extension.zalo.navigation.liquidglass.LiquidGlassView;
import app.template.extension.zalo.shared.ZaloEnv;
import app.template.extension.zalo.ui.ZaloUi;

/**
 * Extends Liquid Glass across the Chat screen (header pill, pinned message card, floating composer
 * pill, and transparent status bar with scroll-behind message list) on both Cover and Fold screens.
 *
 * <p>Uses synchronized sibling {@link LiquidGlassView} layers directly underneath native bars so
 * FoldChrome, ChatHeaderAvatar, RichTextToolbar, and Zalo's own RelativeLayout/ConstraintLayout
 * rules continue working untouched.
 */
public final class ChatLiquidGlass {
    private static final String TAG = "ChatLiquidGlass";
    private static final int ATTACHED_TAG = 0x7e0f0521;

    private ChatLiquidGlass() { }

    public static void attach(View chatRoot) {
        if (chatRoot == null || !ZenLiquidGlass.isActive(chatRoot.getContext())) return;
        if (Boolean.TRUE.equals(chatRoot.getTag(ATTACHED_TAG))) return;
        chatRoot.setTag(ATTACHED_TAG, Boolean.TRUE);
        chatRoot.post(() -> {
            try {
                if (chatRoot.isAttachedToWindow()) {
                    new Controller(chatRoot).install();
                } else {
                    chatRoot.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                        @Override public void onViewAttachedToWindow(View v) {
                            v.removeOnAttachStateChangeListener(this);
                            try {
                                new Controller(v).install();
                            } catch (RuntimeException | LinkageError failure) {
                                ZenLog.swallowedOnce(Patch.LIQUID_GLASS_NAVIGATION_BAR, TAG, "chat glass attach failed", failure);
                            }
                        }

                        @Override public void onViewDetachedFromWindow(View v) { }
                    });
                }
            } catch (RuntimeException | LinkageError failure) {
                ZenLog.swallowedOnce(Patch.LIQUID_GLASS_NAVIGATION_BAR, TAG, "chat glass init failed", failure);
            }
        });
    }

    private static final class Controller implements ViewTreeObserver.OnPreDrawListener {
        private final View root;
        private final Context context;
        private final int[] rootLoc = new int[2];
        private final int[] targetLoc = new int[2];

        private View messageList;
        private View headerView;
        private View composerView;
        private View pinBannerView;

        private LiquidGlassView headerGlass;
        private LiquidGlassView composerGlass;
        private LiquidGlassView pinGlass;
        private boolean darkMode;
        private ViewTreeObserver observer;

        Controller(View root) {
            this.root = root;
            this.context = root.getContext();
            this.darkMode = ZaloUi.isDarkMode(context);
        }

        void install() {
            messageList = find(root, "chatlinelist");
            headerView = find(root, "zds_action_bar");
            composerView = find(root, "chat_input_bar_container");
            if (composerView == null) composerView = find(root, "chat_input_bar");
            pinBannerView = findPinBanner(root);

            View backdrop = messageList != null ? messageList : root;
            if (headerView != null) {
                headerGlass = mountBehind(headerView, backdrop, 22f, false);
                clearBackgroundChain(headerView, 1);
            }
            if (composerView != null) {
                composerGlass = mountBehind(composerView, backdrop, 22f, true);
                clearBackgroundChain(composerView, 2);
            }
            if (pinBannerView != null) {
                pinGlass = mountBehind(pinBannerView, backdrop, 18f, false);
                clearBackgroundChain(pinBannerView, 1);
            }

            if (root.isAttachedToWindow()) {
                observer = root.getViewTreeObserver();
                observer.addOnPreDrawListener(this);
            }
            root.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                @Override public void onViewAttachedToWindow(View v) {
                    ViewTreeObserver current = v.getViewTreeObserver();
                    if (observer != current && current.isAlive()) {
                        current.addOnPreDrawListener(Controller.this);
                        observer = current;
                    }
                }

                @Override public void onViewDetachedFromWindow(View v) {
                    if (observer != null && observer.isAlive()) {
                        observer.removeOnPreDrawListener(Controller.this);
                    }
                    observer = null;
                }
            });
            sync();
        }

        @Override
        public boolean onPreDraw() {
            try {
                sync();
            } catch (RuntimeException | LinkageError failure) {
                ZenLog.swallowedOnce(Patch.LIQUID_GLASS_NAVIGATION_BAR, TAG, "chat glass sync failed", failure);
            }
            return true;
        }

        private void sync() {
            if (!ZenLiquidGlass.isActive(context)) {
                hide(headerGlass);
                hide(composerGlass);
                hide(pinGlass);
                return;
            }
            boolean currentDark = ZaloUi.isDarkMode(context);
            if (darkMode != currentDark) {
                darkMode = currentDark;
                ZenLiquidGlass.applyLook(headerGlass, context);
                ZenLiquidGlass.applyLook(composerGlass, context);
                ZenLiquidGlass.applyLook(pinGlass, context);
            }
            if (!FoldMessages.isFoldWidth(root)) {
                ZenLiquidGlass.applyTransparentSystemBars(ZaloEnv.activityOf(context), currentDark);
            }

            if (messageList == null) messageList = find(root, "chatlinelist");
            if (headerView == null) {
                headerView = find(root, "zds_action_bar");
                if (headerView != null) {
                    headerGlass = mountBehind(headerView, messageList != null ? messageList : root, 22f, false);
                }
            }
            if (composerView == null) {
                composerView = find(root, "chat_input_bar_container");
                if (composerView == null) composerView = find(root, "chat_input_bar");
                if (composerView != null) {
                    composerGlass = mountBehind(composerView, messageList != null ? messageList : root, 22f, true);
                }
            }
            if (pinBannerView == null) {
                pinBannerView = findPinBanner(root);
                if (pinBannerView != null) {
                    pinGlass = mountBehind(pinBannerView, messageList != null ? messageList : root, 18f, false);
                }
            }

            int insetH = ZenLiquidGlass.dp(context, 8);
            int insetV = ZenLiquidGlass.dp(context, 4);

            if (headerView != null && headerGlass != null) {
                clearBackgroundChain(headerView, 1);
                int topTrim = headerView.getPaddingTop() + insetV;
                syncBounds(headerGlass, headerView, insetH, topTrim, insetV);
                tintHeaderReadability(headerView, currentDark);
            }
            if (pinBannerView != null && pinGlass != null) {
                clearBackgroundChain(pinBannerView, 1);
                syncBounds(pinGlass, pinBannerView, insetH, ZenLiquidGlass.dp(context, 2), ZenLiquidGlass.dp(context, 2));
            }
            if (composerView != null && composerGlass != null) {
                clearBackgroundChain(composerView, 2);
                int bottomPad = composerView.getPaddingBottom();
                syncBounds(composerGlass, composerView, insetH, ZenLiquidGlass.dp(context, 2),
                    bottomPad + ZenLiquidGlass.dp(context, 4));
            }
            if (messageList != null) {
                if (messageList instanceof ViewGroup vg && vg.getClipToPadding()) {
                    vg.setClipToPadding(false);
                }
            }
        }

        private LiquidGlassView mountBehind(View target, View backdrop, float cornerDp, boolean allowPress) {
            if (!(target.getParent() instanceof ViewGroup parent)) return null;
            // Only mount directly inside a FrameLayout/RelativeLayout/overlay parent where sibling overlap works.
            ViewGroup host = findOverlayParent(target);
            if (host == null) return null;
            LiquidGlassView glass = ZenLiquidGlass.createSurface(context, backdrop, cornerDp, allowPress);
            glass.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            int index = host == parent ? Math.max(0, parent.indexOfChild(target)) : 0;
            FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(0, 0);
            if (host instanceof FrameLayout) {
                host.addView(glass, index, params);
            } else {
                host.addView(glass, index, new ViewGroup.LayoutParams(0, 0));
            }
            return glass;
        }

        private ViewGroup findOverlayParent(View target) {
            for (android.view.ViewParent p = target.getParent(); p instanceof ViewGroup vg; p = p.getParent()) {
                if (vg instanceof FrameLayout || vg instanceof android.widget.RelativeLayout) {
                    return vg;
                }
                if (vg == root) return vg;
            }
            return root instanceof ViewGroup vg ? vg : null;
        }

        private void syncBounds(LiquidGlassView glass, View target, int insetH, int topTrim, int bottomTrim) {
            if (!(glass.getParent() instanceof ViewGroup host)) return;
            if (!target.isShown() || target.getWidth() <= 0 || target.getHeight() <= 0) {
                hide(glass);
                return;
            }
            host.getLocationInWindow(rootLoc);
            target.getLocationInWindow(targetLoc);
            int left = (targetLoc[0] - rootLoc[0]) + insetH;
            int top = (targetLoc[1] - rootLoc[1]) + topTrim;
            int width = Math.max(0, target.getWidth() - 2 * insetH);
            int height = Math.max(0, target.getHeight() - topTrim - bottomTrim);
            if (width <= 0 || height <= 0) {
                hide(glass);
                return;
            }
            if (glass.getVisibility() != View.VISIBLE) glass.setVisibility(View.VISIBLE);
            ViewGroup.LayoutParams lp = glass.getLayoutParams();
            if (lp.width != width || lp.height != height) {
                lp.width = width;
                lp.height = height;
                glass.setLayoutParams(lp);
            }
            if (glass.getX() != left) glass.setX(left);
            if (glass.getY() != top) glass.setY(top);
            // Keep target slightly elevated above the glass pill so text/icons remain sharp & clickable.
            float minZ = glass.getElevation() + 1f;
            if (target.getElevation() < minZ) target.setElevation(minZ);
        }

        private void tintHeaderReadability(View header, boolean dark) {
            int fg = ZaloUi.primaryText(context, dark);
            int sub = ZaloUi.secondaryText(dark);
            View title = find(header, "action_bar_title");
            if (title instanceof TextView tv && tv.getCurrentTextColor() != fg) {
                tv.setTextColor(fg);
            }
            View subtitle = find(header, "action_bar_subtitle");
            if (subtitle instanceof TextView tv && tv.getCurrentTextColor() != sub) {
                tv.setTextColor(sub);
            }
            tintIcons(header, fg);
        }

        private void tintIcons(View view, int color) {
            if (view == null) return;
            String cls = view.getClass().getSimpleName();
            if (cls.contains("Avatar")) return;
            if (view instanceof ImageView iv) {
                iv.setColorFilter(color, PorterDuff.Mode.SRC_IN);
            } else if (view instanceof ViewGroup group) {
                for (int i = 0; i < group.getChildCount(); i++) {
                    tintIcons(group.getChildAt(i), color);
                }
            }
        }

        private static void clearBackgroundChain(View view, int depth) {
            if (view == null || depth < 0) return;
            if (view.getBackground() != null) {
                view.setBackgroundColor(Color.TRANSPARENT);
            }
            if (depth > 0 && view instanceof ViewGroup group) {
                for (int i = 0; i < group.getChildCount(); i++) {
                    View child = group.getChildAt(i);
                    if (child instanceof LiquidGlassView) continue;
                    String cls = child.getClass().getName();
                    if (cls.contains("EditText") || cls.contains("Button") || cls.contains("Avatar")) continue;
                    if (child.getBackground() instanceof android.graphics.drawable.ColorDrawable) {
                        child.setBackgroundColor(Color.TRANSPARENT);
                    }
                }
            }
        }

        private static void hide(View view) {
            if (view != null && view.getVisibility() != View.GONE) {
                view.setVisibility(View.GONE);
            }
        }

        private static View findPinBanner(View root) {
            String[] names = {
                "pin_msg_container", "layout_pin_message", "pinned_message_container",
                "chat_pin_message_bar", "chat_banner_container"
            };
            for (String n : names) {
                View v = find(root, n);
                if (v != null) return v;
            }
            return null;
        }

        private static View find(View root, String name) {
            int id = root.getResources().getIdentifier(name, "id", root.getContext().getPackageName());
            return id == 0 ? null : root.findViewById(id);
        }
    }
}
