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

import app.template.extension.zalo.settings.NezumiPrefs;
import android.graphics.drawable.GradientDrawable;
import app.template.extension.zalo.ui.ZaloUi;

final class MessageProfileHeader {
    final View searchButton;
    private final FrameLayout search;
    private final LinearLayout row;
    private final View prompts;
    private final LinearLayout identity;
    private final View avatar;
    private final TextView name;
    private final View pager;
    private final Object mainTab;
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
    private long nextRefresh;
    private String avatarUrl;

    static MessageProfileHeader create(View search, View button, View pager, ViewGroup actionBar, int qrId, int addId, Object mainTab) {
        if (!(search instanceof FrameLayout) || !(search.getParent() instanceof LinearLayout)
                || button == null || button.getParent() != search.getParent() || pager == null) return null;
        try {
            return new MessageProfileHeader((FrameLayout) search, button, pager, actionBar, qrId, addId, mainTab);
        } catch (ReflectiveOperationException | RuntimeException unavailable) {
            return null;
        }
    }

    private MessageProfileHeader(FrameLayout search, View button, View pager, ViewGroup actionBar, int qrId, int addId, Object mainTab) throws ReflectiveOperationException {
        this.search = search;
        this.pager = pager;
        this.mainTab = mainTab;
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
        name = new TextView(context);
        name.setTextSize(19);
        name.setShadowLayer(size(2), 0f, size(1), 0x40000000);
        name.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        name.setSingleLine();
        name.setEllipsize(TextUtils.TruncateAt.END);
        identity = new LinearLayout(context);
        identity.setGravity(Gravity.CENTER_VERTICAL);
        identity.setPadding(size(10), 0, size(4), 0);
        FrameLayout avatarFrame = new FrameLayout(context);
        avatarFrame.addView(avatar, new FrameLayout.LayoutParams(-1, -1));
        GradientDrawable rim = new GradientDrawable(
            GradientDrawable.Orientation.TL_BR, new int[]{0x28FFFFFF, Color.TRANSPARENT});
        rim.setShape(GradientDrawable.OVAL);
        rim.setStroke(size(1), 0x7795AFC8);
        avatarFrame.setForeground(rim);
        identity.addView(avatarFrame, new LinearLayout.LayoutParams(size(34), size(34)));
        avatar.setOnClickListener(view -> openProfile());
        identity.setOnClickListener(view -> openProfile());
        LinearLayout.LayoutParams namePlacement = new LinearLayout.LayoutParams(0, -2, 1);
        namePlacement.leftMargin = size(9);
        identity.addView(name, namePlacement);
        identity.setVisibility(View.GONE);
        search.addView(identity, new FrameLayout.LayoutParams(-1, -1));
    }

    boolean update() {
        try {
            boolean messages = NezumiPrefs.glassEnabled(search.getContext(), NezumiPrefs.LIQUID_GLASS_CHAT)
                && Objects.equals(currentPage.invoke(pager), messagesPage.invoke(tabModel));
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
                int color = ZaloUi.isDarkMode(search.getContext()) ? 0xFFF3F7FD : Color.BLACK;
                if (name.getCurrentTextColor() != color) name.setTextColor(color);
            }
            setCompact(messages);
            if (compact) alignSearchButton();
        } catch (ReflectiveOperationException | RuntimeException unavailable) {
            setCompact(false);
        }
        return compact;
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

    private void openProfile() {
        try {
            ClassLoader loader = search.getClass().getClassLoader();
            int meIndex = (Integer) tabModel.getClass().getMethod("i").invoke(tabModel);
            Object personal = mainTab.getClass().getMethod("v6", int.class).invoke(mainTab, meIndex);
            Class<?> personalType = Class.forName("com.zing.zalo.ui.maintab.me.TabMeView", false, loader);
            if (!personalType.isInstance(personal)) return;
            Class<?> profileAction = Class.forName("f0i", false, loader);
            Object listener = profileAction.getConstructor(Object.class).newInstance(personal);
            profileAction.getMethod("f0").invoke(listener);
        } catch (ReflectiveOperationException | RuntimeException failure) {
            app.template.extension.zalo.buglog.NezumiLog.swallowedOnce(
                app.template.extension.zalo.buglog.Patch.LIQUID_GLASS_NAVIGATION_BAR,
                "MessageProfileHeader", "Could not open own profile", failure);
        }
    }

    private int size(int dp) {
        return Math.round(dp * search.getResources().getDisplayMetrics().density);
    }
}
