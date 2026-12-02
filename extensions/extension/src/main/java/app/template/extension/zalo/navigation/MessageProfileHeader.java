package app.template.extension.zalo.navigation;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

import app.template.extension.zalo.ui.ZaloUi;
import app.template.extension.zalo.settings.NezumiPrefs;

final class MessageProfileHeader {
    final View searchButton;
    private final FrameLayout search;
    private final LinearLayout row;
    private final View prompts;
    private final LinearLayout identity;
    private final View avatar;
    private final app.template.extension.zalo.settings.NezumiSettingsPage.GearStars avatarStars;
    private final Runnable hideAvatarStars = this::hideStars;
    private long avatarStarsUntil;
    private final TextView name;
    private final View pager;
    private final ViewGroup actionBar;
    private final int qrId;
    private final int addId;
    private final int[] location = new int[2];
    private final Method currentPage;
    private final Method messagesPage;
    private final Object tabModel;
    private final Field account;
    private final Field accountName;
    private final Field accountAvatar;
    private final Method bindAvatar;
    private final int buttonIndex;
    private final boolean searchClickable;
    private boolean compact;
    private boolean solidHeaderVisible;
    private boolean solidBlueHeader;
    private android.graphics.drawable.Drawable originalHeaderBackground;
    private long nextRefresh;
    private String avatarUrl;

    static MessageProfileHeader create(View search, View button, View pager, ViewGroup actionBar, int qrId, int addId) {
        if (!(search instanceof FrameLayout) || !(search.getParent() instanceof LinearLayout)
                || button == null || button.getParent() != search.getParent() || pager == null) return null;
        try {
            return new MessageProfileHeader((FrameLayout) search, button, pager, actionBar, qrId, addId);
        } catch (ReflectiveOperationException | RuntimeException unavailable) {
            return null;
        }
    }

    private MessageProfileHeader(FrameLayout search, View button, View pager, ViewGroup actionBar, int qrId, int addId) throws ReflectiveOperationException {
        this.search = search;
        this.pager = pager;
        this.actionBar = actionBar;
        this.qrId = qrId;
        this.addId = addId;
        searchButton = button;
        row = (LinearLayout) search.getParent();
        buttonIndex = row.indexOfChild(button);
        searchClickable = search.isClickable();
        prompts = search.getChildAt(0);
        Context context = search.getContext();
        ClassLoader loader = search.getClass().getClassLoader();
        Class<?> tabs = Class.forName("y5f", false, loader);
        tabModel = tabs.getMethod("h").invoke(null);
        messagesPage = tabs.getMethod("k");
        currentPage = pager.getClass().getMethod("getCurrentItem");
        account = Class.forName("wib", false, loader).getField("M");
        accountName = account.getType().getField("d");
        accountAvatar = account.getType().getField("c");
        Class<?> avatarClass = Class.forName("com.zing.zalo.zdesign.component.Avatar", false, loader);
        bindAvatar = avatarClass.getMethod("g", List.class);
        avatar = (View) avatarClass.getConstructor(Context.class).newInstance(context);
        int avatarSize = size(44);
        avatarClass.getMethod("setSizeAvatar", int.class).invoke(avatar, avatarSize);
        name = new TextView(context);
        name.setTextSize(19);
        name.setShadowLayer(size(2), 0f, size(1), 0x40000000);
        name.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        name.setSingleLine();
        name.setEllipsize(TextUtils.TruncateAt.END);
        identity = new LinearLayout(context);
        identity.setGravity(Gravity.CENTER_VERTICAL);
        identity.setPadding(size(23.5f), 0, size(4), 0);
        avatarStars = new app.template.extension.zalo.settings.NezumiSettingsPage.GearStars(
            context, context.getResources().getDisplayMetrics().density);
        identity.addView(avatar, new LinearLayout.LayoutParams(avatarSize, avatarSize));
        avatar.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View view) {}
            @Override public void onViewDetachedFromWindow(View view) { hideStars(); }
        });
        LinearLayout.LayoutParams namePlacement = new LinearLayout.LayoutParams(0, -2, 1);
        namePlacement.leftMargin = size(9);
        identity.addView(name, namePlacement);
        identity.setVisibility(View.GONE);
        search.addView(identity, new FrameLayout.LayoutParams(-1, -1));
    }

    boolean update() {
        try {
            boolean messages = Objects.equals(currentPage.invoke(pager), messagesPage.invoke(tabModel));
            if (messages && (!compact || SystemClock.uptimeMillis() >= nextRefresh)) {
                nextRefresh = SystemClock.uptimeMillis() + 1000;
                Object profile = account.get(null);
                String title = profile == null ? null : (String) accountName.get(profile);
                String url = profile == null ? null : (String) accountAvatar.get(profile);
                messages = !TextUtils.isEmpty(title);
                if (messages) {
                    if (!TextUtils.equals(name.getText(), title)) name.setText(title);
                    if (!Objects.equals(avatarUrl, url)) {
                        bindAvatar.invoke(avatar, TextUtils.isEmpty(url) ? Collections.emptyList() : Collections.singletonList(url));
                        avatarUrl = url;
                    }
                }
            }
            if (messages) {
                boolean dark = ZaloUi.isDarkMode(search.getContext());
                boolean solidHeader = solidBlueHeader;
                int color = dark || solidHeader ? 0xFFFFFFFF : Color.BLACK;
                int shadow = solidHeader ? Color.TRANSPARENT : 0x40000000;
                if (name.getShadowColor() != shadow) name.setShadowLayer(size(2), 0f, size(1), shadow);
                if (name.getCurrentTextColor() != color) name.setTextColor(color);
            }
            setCompact(messages);
            if (compact) {
                alignAvatar();
                alignSearchButton();
            }
        } catch (ReflectiveOperationException | RuntimeException unavailable) {
            setCompact(false);
        }
        updateHeaderBackground(solidBlueHeader && compact && NezumiPrefs.softBlur(search.getContext())
            && !ZaloUi.isDarkMode(search.getContext()));
        if (avatarStarsUntil > SystemClock.uptimeMillis() && compact && avatar.isShown() && avatar.getWidth() > 0
                && search.getRootView() instanceof ViewGroup) {
            avatarStars.anchor((ViewGroup) search.getRootView(), avatar, -1f);
        } else {
            avatarStars.detach();
        }
        return compact;
    }

    void useSolidBlueHeader() {
        solidBlueHeader = true;
        avatar.setOnClickListener(view -> {
            avatarStarsUntil = SystemClock.uptimeMillis() + 10_000L;
            avatar.removeCallbacks(hideAvatarStars);
            avatar.postDelayed(hideAvatarStars, 10_000L);
            avatar.invalidate();
        });
    }

    private void hideStars() {
        avatarStarsUntil = 0L;
        avatar.removeCallbacks(hideAvatarStars);
        avatarStars.detach();
    }

    private void updateHeaderBackground(boolean enabled) {
        if (solidHeaderVisible == enabled) return;
        solidHeaderVisible = enabled;
        if (enabled) {
            originalHeaderBackground = actionBar.getBackground();
            actionBar.setBackgroundColor(0xFF008FF3);
        } else {
            actionBar.setBackground(originalHeaderBackground);
            originalHeaderBackground = null;
        }
    }

    private void setCompact(boolean enabled) {
        if (compact == enabled) return;
        compact = enabled;
        if (!enabled) searchButton.setTranslationX(0f);
        ViewGroup.LayoutParams placement = searchButton.getLayoutParams();
        row.removeView(searchButton);
        row.addView(searchButton, enabled ? row.indexOfChild(search) + 1 : buttonIndex, placement);
        prompts.setVisibility(enabled ? View.INVISIBLE : View.VISIBLE);
        search.setClickable(!enabled && searchClickable);
        identity.setVisibility(enabled ? View.VISIBLE : View.GONE);
    }

    private void alignAvatar() {
        boolean rtl = actionBar.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
        actionBar.getLocationInWindow(location);
        int headerStart = location[0] + (rtl ? actionBar.getWidth() : 0);
        identity.getLocationInWindow(location);
        int identityStart = location[0] + (rtl ? identity.getWidth() : 0);
        // Align to the rendered conversation-avatar column, including the list inset.
        int start = Math.max(0, size(23.5f) + (rtl ? identityStart - headerStart : headerStart - identityStart));
        if (identity.getPaddingStart() != start) identity.setPaddingRelative(start, 0, size(4), 0);
    }

    private void alignSearchButton() {
        View qr = actionBar.findViewById(qrId);
        View add = actionBar.findViewById(addId);
        if (qr == null || add == null || !qr.isShown() || !add.isShown()
                || qr.getWidth() == 0 || add.getWidth() == 0 || searchButton.getWidth() == 0) return;
        float target = 2 * centerX(qr) - centerX(add);
        float offset = target - centerX(searchButton) + searchButton.getTranslationX();
        if (Math.abs(searchButton.getTranslationX() - offset) >= 1f) searchButton.setTranslationX(offset);
    }

    private float centerX(View view) {
        view.getLocationInWindow(location);
        return location[0] + view.getWidth() / 2f;
    }

    private int size(float dp) {
        return Math.round(dp * search.getResources().getDisplayMetrics().density);
    }
}
