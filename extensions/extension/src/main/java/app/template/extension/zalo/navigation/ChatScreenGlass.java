package app.template.extension.zalo.navigation;

import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;

import app.template.extension.zalo.navigation.liquidglass.LiquidGlassView;
import app.template.extension.zalo.settings.ZenPrefs;
import app.template.extension.zalo.ui.ZaloUi;

public final class ChatScreenGlass {
    public static final int TELE_HEADER_HEIGHT_DP = 48;
    public static final int TELE_DOCK_HEIGHT_DP = 48;
    public static final int TELE_DOCK_SIDE_DP = 10;
    public static final int TELE_DOCK_GAP_DP = 8;
    public static final int TELE_HEADER_GAP_DP = 6;
    private static final int TELE_BLUE = 0xFF2196F3;

    private ChatScreenGlass() {}

    /** Computes {pillLeft, pillRight, circleLeft, circleRight} for Telegram's 2-piece composer dock. */
    public static int[] computeTelegramComposerBounds(int containerWidthPx, int sideMarginPx, int gapPx, int circleSizePx) {
        int safeWidth = Math.max(0, containerWidthPx);
        int circleRight = Math.max(circleSizePx, safeWidth - sideMarginPx);
        int circleLeft = Math.max(sideMarginPx + gapPx, circleRight - circleSizePx);
        int pillLeft = Math.min(sideMarginPx, Math.max(0, circleLeft - gapPx - circleSizePx));
        int pillRight = Math.max(pillLeft + circleSizePx, circleLeft - gapPx);
        return new int[] { pillLeft, pillRight, circleLeft, circleRight };
    }

    /** Computes {midLeft, midRight} for Telegram's floating middle header pill between left and right pills. */
    public static int[] computeTelegramHeaderMiddleBounds(int leftCircleRightPx, int rightPillLeftPx, int gapPx, int minWidthPx) {
        int left = leftCircleRightPx + gapPx;
        int right = Math.max(left + minWidthPx, rightPillLeftPx - gapPx);
        return new int[] { left, right };
    }

    public static void attachOwner(Object chat) {
        try {
            Object root = null;
            try {
                root = chat.getClass().getField("J1").get(chat);
            } catch (NoSuchFieldException ignored) { }
            if (!(root instanceof View)) root = chat.getClass().getField("I1").get(chat);
            java.lang.reflect.Field drawer;
            try {
                drawer = chat.getClass().getField("y4");
                if (!View.class.isAssignableFrom(drawer.getType())) {
                    drawer = chat.getClass().getField("v4");
                }
            } catch (NoSuchFieldException fallback) {
                drawer = chat.getClass().getField("v4");
            }
            if (root instanceof View) attach((View) root, chat, drawer);
        } catch (ReflectiveOperationException | RuntimeException ignored) { }
    }

    private static void alignConversationHeading(View header, Object chat) {
        if ("zen_chat_heading_aligned".equals(header.getTag())) return;
        android.content.Context context = header.getContext();
        float density = context.getResources().getDisplayMetrics().density;
        boolean foldTestUi = ZenPrefs.isFoldTestUi(context);
        int size = Math.round((foldTestUi ? 34 : 44) * density);
        View leading = headerButton(header, "getLeadingButton");
        if (!foldTestUi && leading != null) leading.setAlpha(0f);
        FrameLayout host = null;
        for (android.view.ViewParent parent = header.getParent(); parent instanceof View; parent = parent.getParent()) {
            if (parent instanceof FrameLayout) {
                host = (FrameLayout) parent;
                break;
            }
        }
        if (host == null) return;
        FrameLayout parent = host;
        FrameLayout avatar = new FrameLayout(context);
        avatar.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        android.widget.TextView initials = new android.widget.TextView(context);
        initials.setGravity(android.view.Gravity.CENTER);
        initials.setTextColor(0xFFFFFFFF);
        android.graphics.drawable.GradientDrawable disk = new android.graphics.drawable.GradientDrawable();
        disk.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        disk.setColor(0xFF2869A6);
        initials.setBackground(disk);
        avatar.addView(initials, new FrameLayout.LayoutParams(-1, -1));
        android.widget.TextView folder = new android.widget.TextView(context);
        folder.setTextSize(11);
        folder.setSingleLine();
        folder.setEllipsize(android.text.TextUtils.TruncateAt.END);
        folder.setVisibility(View.GONE);
        avatar.setElevation(header.getElevation() + density);
        folder.setElevation(header.getElevation() + density);
        parent.addView(avatar, new FrameLayout.LayoutParams(size, size));
        parent.addView(folder, new FrameLayout.LayoutParams(Math.round(140 * density), -2));
        int[] origin = new int[2], position = new int[2], hostPosition = new int[2];
        String[] boundId = {""};
        CharSequence[] caption = {""};
        long[] nextLookup = {0};
        int[] retryBudget = {12};
        ViewTreeObserver.OnPreDrawListener align = () -> {
            if (header.getHeight() == 0) return true;
            View back = headerButton(header, "getLeadingButton");
            if (!foldTestUi && back != null) {
                if (back.getAlpha() != 0f) back.setAlpha(0f);
                if (back.isClickable()) back.setClickable(false);
                back.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            }
            View title = headerButton(header, "getMiddleTitleItem");
            View subtitle = headerButton(header, "getMiddleSubTitleItem");
            boolean shown = header.isShown() && title != null && title.isShown();
            avatar.setVisibility(shown ? View.VISIBLE : View.INVISIBLE);
            if (!shown && folder.getVisibility() != View.GONE) folder.setVisibility(View.GONE);
            if (!shown) return true;

            long now = android.os.SystemClock.uptimeMillis();
            if (now >= nextLookup[0]) {
                nextLookup[0] = now + 500;
                bindConversationIdentity(chat, context, title, initials, avatar, caption, size, boundId);
                if (boundId[0].isEmpty() && retryBudget[0]-- > 0) header.postInvalidateDelayed(500);
            }
            header.getLocationInWindow(origin);
            parent.getLocationInWindow(hostPosition);
            int x = origin[0] - hostPosition[0];
            int y = origin[1] - hostPosition[1];
            int headerHeight = Math.round(TELE_HEADER_HEIGHT_DP * density);
            int side = Math.round(TELE_DOCK_SIDE_DP * density);
            int gap = Math.round(TELE_HEADER_GAP_DP * density);
            float avatarLeft;
            float avatarCenterY;
            if (foldTestUi) {
                int circleCenterY = y + header.getHeight() / 2;
                View stripView = parent.findViewWithTag("zen_chat_header_glass");
                if (stripView instanceof GlassStrip strip && strip.pieces[1].getWidth() > 0) {
                    avatarLeft = strip.pieces[1].getLeft() + Math.round(7 * density);
                    avatarCenterY = strip.pieces[1].getTop() + strip.pieces[1].getHeight() / 2f;
                } else {
                    avatarLeft = x + side + headerHeight + gap + Math.round(7 * density);
                    avatarCenterY = circleCenterY;
                }
                avatar.setTranslationX(avatarLeft);
                avatar.setTranslationY(avatarCenterY - size / 2f);
            } else {
                avatarLeft = x + Math.round(MessageProfileHeader.AVATAR_START_DP * density);
                if (back != null && back.getWidth() > 0 && back.getHeight() > 0) {
                    back.getLocationInWindow(position);
                    avatar.setTranslationX(avatarLeft);
                    avatar.setTranslationY(position[1] - hostPosition[1] + (back.getHeight() - size) / 2f);
                } else {
                    avatar.setTranslationX(avatarLeft);
                    avatar.setTranslationY(y + (header.getHeight() - size) / 2f);
                }
            }
            int titleInset = Math.round((avatarLeft - x) + size + (foldTestUi ? 8 : 9) * density);
            for (android.view.ViewParent node = title.getParent(); node instanceof android.view.ViewGroup;
                    node = node.getParent()) {
                android.view.ViewGroup container = (android.view.ViewGroup) node;
                if (container.getClipChildren()) container.setClipChildren(false);
                if (container.getClipToPadding()) container.setClipToPadding(false);
                if (container == header) break;
            }
            alignHeadingItem(title, header, titleInset);
            if (foldTestUi && title instanceof android.widget.TextView titleTv) {
                View stripView = parent.findViewWithTag("zen_chat_header_glass");
                if (stripView instanceof GlassStrip strip && strip.pieces[1].getWidth() > 0) {
                    int maxW = Math.max(Math.round(60 * density),
                        strip.pieces[1].getRight() - Math.round(10 * density) - (x + titleInset));
                    if (titleTv.getMaxWidth() != maxW) titleTv.setMaxWidth(maxW);
                }
            }
            CharSequence statusText = "";
            if (subtitle instanceof android.widget.TextView) {
                android.widget.TextView status = (android.widget.TextView) subtitle;
                if (status.getAlpha() != 0f) status.setAlpha(0f);
                if (folder.getTypeface() != status.getTypeface()) folder.setTypeface(status.getTypeface());
                if (folder.getTextSize() != status.getTextSize()) {
                    folder.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, status.getTextSize());
                }
                if (folder.getCurrentTextColor() != status.getCurrentTextColor()) {
                    folder.setTextColor(status.getCurrentTextColor());
                }
                if (status.getVisibility() == View.VISIBLE) statusText = status.getText();
                String hint = java.text.Normalizer.normalize(statusText, java.text.Normalizer.Form.NFD)
                    .replaceAll("\\p{M}+", "").toLowerCase(java.util.Locale.ROOT).replace('đ', 'd').trim();
                if (hint.startsWith("bam de xem") || hint.startsWith("nhan de xem") || hint.startsWith("tap to see")) {
                    statusText = "";
                }
            }
            android.text.SpannableStringBuilder line = new android.text.SpannableStringBuilder(caption[0]);
            if (!android.text.TextUtils.isEmpty(statusText)) {
                if (line.length() > 0) line.append("  ·  ");
                line.append(statusText);
            }
            boolean twoLines = line.length() > 0;
            if (!android.text.TextUtils.equals(folder.getText(), line)) folder.setText(line);
            int folderVisibility = twoLines ? View.VISIBLE : View.GONE;
            if (folder.getVisibility() != folderVisibility) folder.setVisibility(folderVisibility);
            float centerY = avatar.isShown() ? avatar.getY() + size / 2f : y + header.getHeight() / 2f;
            if (title instanceof android.widget.TextView) {
                android.widget.TextView name = (android.widget.TextView) title;
                android.graphics.Paint.FontMetrics nameFont = name.getPaint().getFontMetrics();
                android.graphics.Paint.FontMetrics statusFont = folder.getPaint().getFontMetrics();
                float nameHeight = nameFont.descent - nameFont.ascent;
                float statusHeight = statusFont.descent - statusFont.ascent;
                float spacing = twoLines ? 2 * density : 0;
                float textTop = centerY - (nameHeight + spacing + (twoLines ? statusHeight : 0)) / 2f;
                name.getLocationInWindow(position);
                float titleBaseY = position[1] - hostPosition[1] - name.getTranslationY();
                name.setTranslationY(textTop - nameFont.ascent - name.getBaseline() - titleBaseY);
                if (twoLines) {
                    int available = Math.max(0, name.getWidth() - name.getPaddingRight());
                    if (available > 0 && folder.getLayoutParams().width != available) {
                        folder.getLayoutParams().width = available;
                        folder.requestLayout();
                    }
                    folder.setTranslationX(x + titleInset);
                    folder.setY(textTop + nameHeight + spacing - statusFont.ascent - folder.getBaseline());
                }
            }
            return true;
        };
        header.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View view) {
                view.getViewTreeObserver().addOnPreDrawListener(align);
            }

            @Override public void onViewDetachedFromWindow(View view) {
                view.getViewTreeObserver().removeOnPreDrawListener(align);
            }
        });
        if (header.isAttachedToWindow()) header.getViewTreeObserver().addOnPreDrawListener(align);
        header.setTag("zen_chat_heading_aligned");
    }

    private static void bindConversationIdentity(Object chat, android.content.Context context, View title,
            android.widget.TextView initials, FrameLayout avatar, CharSequence[] caption, int size, String[] boundId) {
        if (title instanceof android.widget.TextView) {
            String label = ((android.widget.TextView) title).getText().toString().trim();
            if (!label.isEmpty()) {
                String initial = new String(Character.toChars(label.codePointAt(0)));
                if (!android.text.TextUtils.equals(initials.getText(), initial)) initials.setText(initial);
            }
        }
        try {
            Object presenter = chat.getClass().getField("H1").get(chat);
            if (presenter == null) return;
            Object current = presenter.getClass().getField("U1").get(presenter);
            if (current == null) return;
            Object conversation = current.getClass().getField("i").get(current);
            if (conversation == null) return;
            Object value = conversation.getClass().getField("b").get(conversation);
            if (!(value instanceof String) || ((String) value).isEmpty()) return;
            String id = (String) value;
            caption[0] = ConversationFolders.folderCaption(context, id);
            if (id.equals(boundId[0])) return;
            boundId[0] = "";
            if (avatar.getChildCount() > 1) avatar.removeViewAt(1);
            ClassLoader loader = chat.getClass().getClassLoader();
            Object group = null;
            try {
                group = conversation.getClass().getMethod("g", boolean.class).invoke(conversation, true);
            } catch (ReflectiveOperationException | RuntimeException ignored) { }
            if (bindNativeConversationAvatar(conversation, loader, avatar, size)) {
                boundId[0] = id;
                return;
            }
            java.util.List<String> urls = java.util.Collections.emptyList();
            try {
                urls = groupAvatarUrls(group);
            } catch (ReflectiveOperationException | RuntimeException ignored) { }
            if (urls.isEmpty()) {
                String url = (String) conversation.getClass().getMethod("b").invoke(conversation);
                if (!android.text.TextUtils.isEmpty(url)) urls = java.util.Collections.singletonList(url);
            }
            if (urls.isEmpty()) {
                Class<?> profiles = Class.forName("aak", false, loader);
                Object profile = profiles.getMethod("g", String.class, boolean.class).invoke(null, id, true);
                String url = profile == null ? "" : (String) profile.getClass().getField("j").get(profile);
                if (!android.text.TextUtils.isEmpty(url)) urls = java.util.Collections.singletonList(url);
            }
            if (urls.isEmpty()) return;
            Class<?> type = Class.forName("com.zing.zalo.zdesign.component.Avatar", false, loader);
            View image = (View) type.getConstructor(android.content.Context.class).newInstance(context);
            Class<?> token = Class.forName("ox0", false, loader);
            type.getMethod("i", android.content.Context.class, token).invoke(image, context,
                token.getField("SIZE_48").get(null));
            type.getMethod("setAvatarGroup", boolean.class).invoke(image, urls.size() > 1);
            type.getMethod("g", java.util.List.class).invoke(image, urls);
            int edge = Math.round(48 * context.getResources().getDisplayMetrics().density);
            image.setScaleX(size / (float) edge);
            image.setScaleY(size / (float) edge);
            avatar.setClipChildren(false);
            avatar.addView(image, new FrameLayout.LayoutParams(edge, edge, android.view.Gravity.CENTER));
            boundId[0] = id;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) { }
    }

    private static boolean bindNativeConversationAvatar(Object conversation, ClassLoader loader,
            FrameLayout slot, int size) {
        try {
            android.content.Context context = slot.getContext();
            Class<?> tokenType = Class.forName("ox0", false, loader);
            Class<?> moduleType = Class.forName("hx0", false, loader);
            Class<?> drawingType = Class.forName("com.zing.zalo.uidrawing.ModulesView", false, loader);
            Object token = tokenType.getField("SIZE_48").get(null);
            Object module = Class.forName("req", false, loader).getConstructor(android.content.Context.class, tokenType)
                .newInstance(context, token);
            View drawing = (View) drawingType.getConstructor(android.content.Context.class).newInstance(context);
            drawingType.getMethod("I", Class.forName("t3h", false, loader)).invoke(drawing, module);
            Class<?> binder = Class.forName("vd20", false, loader);
            binder.getMethod("c", moduleType, conversation.getClass()).invoke(null, module, conversation);
            int nativeSize = Math.round(48 * context.getResources().getDisplayMetrics().density);
            drawing.setScaleX(size / (float) nativeSize);
            drawing.setScaleY(size / (float) nativeSize);
            slot.setClipChildren(false);
            slot.addView(drawing, new FrameLayout.LayoutParams(nativeSize, nativeSize, android.view.Gravity.CENTER));
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            return false;
        }
    }

    private static java.util.List<String> groupAvatarUrls(Object group) throws ReflectiveOperationException {
        if (group == null) return java.util.Collections.emptyList();
        String groupUrl = (String) group.getClass().getField("c").get(group);
        if (!android.text.TextUtils.isEmpty(groupUrl)) return java.util.Collections.singletonList(groupUrl);
        Object members = group.getClass().getMethod("d").invoke(group);
        java.util.List<String> urls = new java.util.ArrayList<>();
        if (members instanceof java.util.List<?>) {
            for (Object image : (java.util.List<?>) members) {
                if (image instanceof String && !((String) image).isEmpty()) urls.add((String) image);
                if (urls.size() == 4) break;
            }
        }
        return urls;
    }

    private static void alignHeadingItem(View item, View header, int target) {
        if (item == null || !item.isShown() || item.getWidth() == 0) return;
        float left = item.getLeft();
        android.view.ViewParent node = item.getParent();
        while (node instanceof View && node != header) {
            View ancestor = (View) node;
            left += ancestor.getLeft() + ancestor.getTranslationX() - ancestor.getScrollX();
            node = ancestor.getParent();
        }
        if (node != header) return;
        float shift = target - left + header.getScrollX();
        if (Math.abs(item.getTranslationX() - shift) > 1f) item.setTranslationX(shift);
    }

    private static void attach(View root, Object chat, java.lang.reflect.Field drawerField) {
        if (root == null) return;
        View header = find(root, "zds_action_bar");
        boolean foldTestUi = ZenPrefs.isFoldTestUi(root.getContext());
        boolean customHeading = foldTestUi || ZenPrefs.customAvatar(root.getContext(), ZenPrefs.CHAT_HEADER_AVATAR);
        if (header != null && customHeading) alignConversationHeading(header, chat);
        if (!foldTestUi && !ZenPrefs.glassEnabled(root.getContext(), ZenPrefs.LIQUID_GLASS_CHAT)) return;
        View backdrop = find(root, "chatlinelist");
        View composer = find(root, "chat_input_bar_container");
        if (backdrop == null || header == null || !(header.getParent() instanceof FrameLayout)
                || !(composer instanceof FrameLayout)) return;
        View emoji = find(composer, "new_chat_input_btn_chat_emoji");
        View gallery = find(composer, "new_chat_input_btn_show_gallery");
        View send = find(composer, "new_chat_input_btn_chat_send");
        View editor = find(composer, "chatinput_text");
        if (emoji == null || gallery == null || send == null || editor == null) return;

        FrameLayout headerHost = (FrameLayout) header.getParent();
        FrameLayout composerHost = (FrameLayout) composer;
        if (headerHost.findViewWithTag("zen_chat_header_glass") != null) return;
        if (foldTestUi && backdrop instanceof android.view.ViewGroup backdropGroup) {
            backdropGroup.setClipToPadding(false);
        }
        GlassStrip top = new GlassStrip(headerHost, backdrop, "zen_chat_header_glass");
        GlassStrip bottom = new GlassStrip(composerHost, backdrop, "zen_chat_composer_glass");
        PinBannerGlass pinGlass = foldTestUi ? new PinBannerGlass(headerHost, backdrop) : null;
        View foldCloseButton = foldTestUi ? installFoldCloseButton(headerHost, header) : null;
        backdrop.setOverScrollMode(View.OVER_SCROLL_NEVER);
        if (editor instanceof android.widget.TextView) {
            ((android.widget.TextView) editor).setCursorVisible(true);
            int inset = Math.round(9 * editor.getResources().getDisplayMetrics().density) + 8;
            editor.setPaddingRelative(editor.getPaddingStart() + inset,
                editor.getPaddingTop(), editor.getPaddingEnd(), editor.getPaddingBottom());
        }
        View more = find(composer, "new_chat_input_btn_attach");
        View voice = find(composer, "new_chat_input_btn_show_voice");
        View back = headerButton(header, "getLeadingButton");
        View title = headerButton(header, "getMiddleTitleItem");
        float density = composer.getResources().getDisplayMetrics().density;
        View subtitle = headerButton(header, "getMiddleSubTitleItem");
        if (foldTestUi && title != null) {
            top.pieces[1].setOnClickListener(v -> {
                View targetTitle = headerButton(header, "getMiddleTitleItem");
                if (targetTitle != null) targetTitle.performClick();
                else title.performClick();
            });
            top.pieces[1].setOnLongClickListener(v -> {
                View targetTitle = headerButton(header, "getMiddleTitleItem");
                return targetTitle != null ? targetTitle.performLongClick() : title.performLongClick();
            });
        }
        java.util.WeakHashMap<View, Boolean> tintedActions = new java.util.WeakHashMap<>();
        int[] menuLocation = new int[2];
        int[] actionLocation = new int[2];
        ViewTreeObserver.OnPreDrawListener layout = () -> {
            View drawer = null;
            try {
                Object value = drawerField.get(chat);
                if (value instanceof View) drawer = (View) value;
            } catch (IllegalAccessException ignored) { }
            boolean activeHeader = header.isShown() && header.getWidth() > 0 && header.getHeight() > 0;
            if ((foldTestUi || !FoldChrome.hasFoldHeaderBackground(header)) && activeHeader) {
                View currentTitle = title != null && title.isShown() ? title : headerButton(header, "getMiddleTitleItem");
                View currentSubtitle = subtitle != null && subtitle.isShown() ? subtitle : headerButton(header, "getMiddleSubTitleItem");
                if (foldTestUi) {
                    top.telegramHeader(headerHost, header, back, foldCloseButton, currentTitle, drawer);
                } else {
                    top.header(customHeading ? null : back, currentTitle, drawer);
                }
                clearBackground(header);
                clearBackground(headerHost);
                if (root.hasWindowFocus()) LiquidGlassNav.applySearchStatusBar(header);
                if (!ZaloUi.isDarkMode(root.getContext())) {
                    makeHeaderTextReadable(currentTitle, density);
                    makeHeaderTextReadable(currentSubtitle, density);
                    LiquidGlassNav.ensureDarkSearchIcons(header);
                    if (back != null && !tintedActions.containsKey(back)) {
                        SearchScreenGlass.tintButton(back, android.graphics.Color.BLACK);
                        tintedActions.put(back, true);
                    }
                    if (drawer != null && drawer.getParent() instanceof android.view.ViewGroup) {
                        android.view.ViewGroup actions = (android.view.ViewGroup) drawer.getParent();
                        for (int index = 0; index < actions.getChildCount(); index++) {
                            View action = actions.getChildAt(index);
                            if (!tintedActions.containsKey(action) && tintChatIcon(action)) tintedActions.put(action, true);
                        }
                    }
                }
            } else {
                top.hide();
                if (foldCloseButton != null && foldCloseButton.getVisibility() != View.GONE) {
                    foldCloseButton.setVisibility(View.GONE);
                }
            }
            if (pinGlass != null) {
                View pinBanner = findPinBanner(root, chat);
                pinGlass.update(pinBanner, top.pieces[1]);
            }
            if (editor.isShown() && emoji.isShown() && editor.getHeight() > 0) {
                View end = send.isShown() && send.getWidth() > 0 ? send : gallery;
                if (end.isShown() && end.getWidth() > 0) {
                    View richAa = composer.findViewWithTag("zen_rich_text_aa");
                    if (foldTestUi) {
                        compactActions(more, richAa, voice, gallery, send);
                        restoreMicrophone(voice, Math.round(22 * density));
                        bottom.telegramComposer(composerHost, emoji, editor, more, richAa, gallery, voice, send,
                            ZaloUi.isDarkMode(root.getContext()));
                    } else {
                        compactActions(more, richAa, voice, gallery, send);
                        restoreMicrophone(voice, Math.round(24 * density));
                        float shift = Math.round(4 * density);
                        if (drawer != null && drawer.isShown() && drawer.getWidth() > 0) {
                            drawer.getLocationInWindow(menuLocation);
                            end.getLocationInWindow(actionLocation);
                            int menuCenter = menuLocation[0] + drawer.getWidth() / 2;
                            int actionCenter = actionLocation[0] + end.getWidth() / 2 - Math.round(end.getTranslationX());
                            shift = menuCenter - actionCenter;
                        }
                        if (end.getTranslationX() != shift) end.setTranslationX(shift);
                        bottom.composer(emoji, editor, end);
                    }
                    clearBackground(composerHost);
                    clearComposerSeparator(composerHost);
                    if (!ZaloUi.isDarkMode(root.getContext())) {
                        if (!foldTestUi) LiquidGlassNav.ensureDarkSearchIcons(composerHost);
                        else ensureTelegramComposerTints(emoji, more, richAa, gallery, voice, send, false);
                        if (editor instanceof android.widget.TextView) {
                            android.widget.TextView text = (android.widget.TextView) editor;
                            if (text.getCurrentTextColor() != android.graphics.Color.BLACK) text.setTextColor(android.graphics.Color.BLACK);
                            int hintColor = foldTestUi ? 0xFF6B7785 : android.graphics.Color.BLACK;
                            if (text.getCurrentHintTextColor() != hintColor) text.setHintTextColor(hintColor);
                        }
                    } else if (foldTestUi) {
                        ensureTelegramComposerTints(emoji, more, richAa, gallery, voice, send, true);
                    }
                    if (composerHost.getParent() instanceof FrameLayout) {
                        FrameLayout wrapper = (FrameLayout) composerHost.getParent();
                        if (wrapper.getChildCount() == 1) clearBackground(wrapper);
                    }
                    for (View node = editor; node != composerHost && node != null;
                            node = node.getParent() instanceof View ? (View) node.getParent() : null) {
                        clearBackground(node);
                    }
                } else {
                    bottom.hide();
                }
            } else {
                bottom.hide();
            }
            return true;
        };
        root.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View view) {
                view.getViewTreeObserver().addOnPreDrawListener(layout);
            }

            @Override public void onViewDetachedFromWindow(View view) {
                ViewTreeObserver observer = view.getViewTreeObserver();
                if (observer.isAlive()) observer.removeOnPreDrawListener(layout);
            }
        });
        if (root.isAttachedToWindow()) root.getViewTreeObserver().addOnPreDrawListener(layout);
    }

    static View find(View root, String name) {
        int id = root.getResources().getIdentifier(name, "id", root.getContext().getPackageName());
        return id == 0 ? null : root.findViewById(id);
    }

    static void clearBackground(View view) {
        Drawable background = view.getBackground();
        if (background != null) {
            int left = view.getPaddingLeft(), top = view.getPaddingTop();
            int right = view.getPaddingRight(), bottom = view.getPaddingBottom();
            view.setBackground(null);
            view.setPadding(left, top, right, bottom);
        }
    }

    private static void makeHeaderTextReadable(View view, float density) {
        if (!(view instanceof android.widget.TextView)) return;
        android.widget.TextView label = (android.widget.TextView) view;
        if (label.getCurrentTextColor() != android.graphics.Color.BLACK) {
            label.setTextColor(android.graphics.Color.BLACK);
        }
        float outline = Math.max(1f, density);
        if (label.getShadowRadius() != outline || label.getShadowColor() != 0xEEFFFFFF
                || label.getShadowDx() != 0f || label.getShadowDy() != 0f) {
            label.setShadowLayer(outline, 0f, 0f, 0xEEFFFFFF);
        }
    }

    private static boolean tintChatIcon(View button) {
        if (!button.getClass().getName().equals("com.zing.zalo.ui.chat.actionbar.ChatViewActionBarButton")) return false;
        try {
            java.lang.reflect.Method getIcon = button.getClass().getDeclaredMethod("getIcon");
            getIcon.setAccessible(true);
            Object icon = getIcon.invoke(button);
            if (!(icon instanceof Drawable)) return false;
            ((Drawable) icon).setTint(android.graphics.Color.BLACK);
            button.invalidate();
            return true;
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return false;
        }
    }

    private static View headerButton(View header, String getter) {
        try {
            Object button = header.getClass().getMethod(getter).invoke(header);
            return button instanceof View ? (View) button : null;
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return null;
        }
    }

    private static void clearComposerSeparator(FrameLayout composer) {
        for (int index = 0; index < composer.getChildCount(); index++) {
            View child = composer.getChildAt(index);
            android.view.ViewGroup.LayoutParams params = child.getLayoutParams();
            // ChatInputBar creates two plain one-pixel views using the ChatSeparator theme color.
            if (child.getClass() == View.class && params != null
                    && params.width == android.view.ViewGroup.LayoutParams.MATCH_PARENT && params.height == 1) clearBackground(child);
        }
    }

    private static void restoreMicrophone(View voice, int size) {
        if (!(voice instanceof android.widget.ImageView) || voice.getWidth() <= 0 || voice.getHeight() <= 0) return;
        android.widget.ImageView icon = (android.widget.ImageView) voice;
        int horizontal = Math.max(0, (icon.getWidth() - size) / 2);
        int vertical = Math.max(0, (icon.getHeight() - size) / 2);
        if (icon.getScaleType() != android.widget.ImageView.ScaleType.FIT_CENTER) {
            icon.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
        }
        if (icon.getPaddingLeft() != horizontal || icon.getPaddingRight() != horizontal
                || icon.getPaddingTop() != vertical || icon.getPaddingBottom() != vertical) {
            icon.setPadding(horizontal, vertical, horizontal, vertical);
        }
    }

    private static void compactActions(View... actions) {
        for (View action : actions) {
            if (action == null || !(action.getLayoutParams() instanceof android.widget.LinearLayout.LayoutParams)) continue;
            android.widget.LinearLayout.LayoutParams params =
                (android.widget.LinearLayout.LayoutParams) action.getLayoutParams();
            int width = Math.round(40 * action.getResources().getDisplayMetrics().density);
            if (params.width == width && params.getMarginStart() == 0 && params.getMarginEnd() == 0) continue;
            params.width = width;
            params.setMarginStart(0);
            params.setMarginEnd(0);
            action.setLayoutParams(params);
        }
    }

    private static View installFoldCloseButton(FrameLayout headerHost, View header) {
        android.content.Context context = headerHost.getContext();
        float density = context.getResources().getDisplayMetrics().density;
        int size = Math.round(TELE_HEADER_HEIGHT_DP * density);
        android.widget.TextView close = new android.widget.TextView(context);
        close.setTag("zen_fold_tele_close");
        close.setText("✕");
        close.setTextSize(17);
        close.setGravity(android.view.Gravity.CENTER);
        close.setTextColor(ZaloUi.isDarkMode(context) ? 0xFFF3F7FD : 0xFF1A1D21);
        close.setContentDescription("Đóng cuộc trò chuyện");
        close.setElevation(header.getElevation() + 2 * density);
        close.setVisibility(View.GONE);
        close.setOnClickListener(v -> app.template.extension.zalo.messages.FoldMessages.closeCurrentRightChat(headerHost));
        headerHost.addView(close, new FrameLayout.LayoutParams(size, size, android.view.Gravity.TOP | android.view.Gravity.START));
        return close;
    }

    private static View findPinBanner(View root, Object chat) {
        try {
            Object field = chat.getClass().getField("J2").get(chat);
            if (field instanceof View v) return v;
        } catch (ReflectiveOperationException | RuntimeException ignored) { }
        return findByClassName(root, "com.zing.zalo.pinboard.PinTopicBanner");
    }

    private static View findByClassName(View view, String className) {
        if (view == null) return null;
        if (className.equals(view.getClass().getName())) return view;
        if (view instanceof android.view.ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = findByClassName(group.getChildAt(i), className);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static void ensureTelegramComposerTints(View emoji, View more, View richAa, View gallery,
            View voice, View send, boolean dark) {
        View primary = (send != null && send.isShown() && send.getWidth() > 0) ? send
            : (voice != null && voice.isShown() && voice.getWidth() > 0 ? voice : gallery);
        int pillTint = dark ? 0xFFE8EEF5 : 0xFF334155;
        for (View v : new View[] { emoji, more, richAa, gallery, voice, send }) {
            if (v == null || !v.isShown()) continue;
            tintIconTree(v, v == primary ? android.graphics.Color.WHITE : pillTint);
        }
    }

    private static void tintIconTree(View view, int color) {
        if (view instanceof android.widget.ImageView iv) {
            android.graphics.ColorFilter current = iv.getColorFilter();
            if (!(current instanceof android.graphics.PorterDuffColorFilter)) {
                iv.setColorFilter(color, android.graphics.PorterDuff.Mode.SRC_IN);
            } else {
                iv.setColorFilter(color, android.graphics.PorterDuff.Mode.SRC_IN);
            }
        } else if (view instanceof android.widget.TextView tv) {
            if (tv.getCurrentTextColor() != color) tv.setTextColor(color);
        } else if (view instanceof android.view.ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) tintIconTree(group.getChildAt(i), color);
        }
    }

    private static final class PinBannerGlass {
        private final FrameLayout host;
        private final LiquidGlassView glass;
        private final View accentBar;
        private final int[] hostPos = new int[2];
        private final int[] bannerPos = new int[2];
        private View lastBanner;

        PinBannerGlass(FrameLayout host, View backdrop) {
            this.host = host;
            android.content.Context ctx = host.getContext();
            float density = ctx.getResources().getDisplayMetrics().density;
            this.glass = new LiquidGlassView(ctx);
            this.glass.setTag("zen_pin_banner_glass");
            this.glass.setBackdropSource(backdrop);
            this.glass.setSampleNearestSourceEdge(true);
            this.glass.setDynamicBackground(true);
            this.glass.setCornerRadius(Math.round(14 * density));
            this.glass.setVisibility(View.INVISIBLE);
            LiquidGlassNav.registerHeader(this.glass);
            boolean dark = ZaloUi.isDarkMode(ctx);
            LiquidGlassNav.applyThemeEdge(this.glass, dark);
            android.graphics.drawable.GradientDrawable rim = new android.graphics.drawable.GradientDrawable();
            rim.setColor(android.graphics.Color.TRANSPARENT);
            rim.setCornerRadius(Math.round(14 * density));
            rim.setStroke(Math.max(1, Math.round(density)), dark ? 0x55FFFFFF : 0x40000000);
            this.glass.setForeground(rim);

            this.accentBar = new View(ctx);
            android.graphics.drawable.GradientDrawable barBg = new android.graphics.drawable.GradientDrawable();
            barBg.setColor(TELE_BLUE);
            barBg.setCornerRadius(Math.round(2 * density));
            this.accentBar.setBackground(barBg);
            FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(
                Math.round(3 * density), android.view.ViewGroup.LayoutParams.MATCH_PARENT);
            int margin = Math.round(8 * density);
            blp.setMargins(margin, Math.round(9 * density), 0, Math.round(9 * density));
            this.glass.addView(this.accentBar, blp);

            host.addView(this.glass, 0, new FrameLayout.LayoutParams(0, 0));
        }

        void update(View banner, View middleHeaderPill) {
            if (banner == null || !banner.isShown() || banner.getWidth() <= 0 || banner.getHeight() <= 0) {
                if (glass.getVisibility() != View.INVISIBLE) glass.setVisibility(View.INVISIBLE);
                return;
            }
            float density = host.getResources().getDisplayMetrics().density;
            int side = Math.round(TELE_DOCK_SIDE_DP * density);
            if (lastBanner != banner) {
                lastBanner = banner;
                clearTreeBackgrounds(banner, 2);
                banner.setPaddingRelative(side + Math.round(8 * density), banner.getPaddingTop(),
                    side + Math.round(4 * density), banner.getPaddingBottom());
            }
            host.getLocationInWindow(hostPos);
            banner.getLocationInWindow(bannerPos);
            int y = bannerPos[1] - hostPos[1];
            if (middleHeaderPill != null && middleHeaderPill.getVisibility() == View.VISIBLE && middleHeaderPill.getHeight() > 0) {
                int minTop = middleHeaderPill.getBottom() + Math.round(6 * density);
                if (y < minTop) {
                    banner.setTranslationY(banner.getTranslationY() + (minTop - y));
                    y = minTop;
                }
            }
            int x = side;
            int width = Math.max(0, host.getWidth() - side * 2);
            int height = banner.getHeight();
            if (glass.getVisibility() != View.VISIBLE) glass.setVisibility(View.VISIBLE);
            if (glass.getLeft() != x || glass.getTop() != y || glass.getWidth() != width || glass.getHeight() != height) {
                glass.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
                glass.layout(x, y, x + width, y + height);
            }
        }

        private static void clearTreeBackgrounds(View view, int depth) {
            if (view == null || depth < 0) return;
            clearBackground(view);
            if (view instanceof android.view.ViewGroup group && depth > 0) {
                for (int i = 0; i < group.getChildCount(); i++) {
                    clearTreeBackgrounds(group.getChildAt(i), depth - 1);
                }
            }
        }
    }

    static final class GlassStrip extends FrameLayout {
        private final LiquidGlassView[] pieces = new LiquidGlassView[3];
        private final int[] origin = new int[2];
        private final int[] position = new int[2];

        GlassStrip(android.view.ViewGroup host, View backdrop, String tag) {
            super(host.getContext());
            setTag(tag);
            setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            for (int index = 0; index < pieces.length; index++) {
                LiquidGlassView glass = new LiquidGlassView(getContext());
                glass.setBackdropSource(backdrop);
                glass.setSampleNearestSourceEdge(true);
                glass.setDynamicBackground(true);
                glass.setCornerRadius(dp(24));
                glass.setVisibility(INVISIBLE);
                pieces[index] = glass;
                addView(glass, new LayoutParams(0, 0));
                LiquidGlassNav.registerHeader(glass);
                boolean dark = ZaloUi.isDarkMode(getContext());
                LiquidGlassNav.applyThemeEdge(glass, dark);
                if (!dark || (index == 1 && "zen_search_page_glass".equals(tag))) {
                    android.graphics.drawable.GradientDrawable rim = new android.graphics.drawable.GradientDrawable();
                    rim.setColor(android.graphics.Color.TRANSPARENT);
                    rim.setCornerRadius(dp(18));
                    rim.setStroke(Math.max(1, dp(1)), dark ? 0x66FFFFFF : 0x59000000);
                    glass.setForeground(rim);
                }
            }
            android.view.ViewGroup.LayoutParams placement = host instanceof android.widget.RelativeLayout
                ? new android.widget.RelativeLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
                : new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT);
            host.addView(this, 0, placement);
        }

        @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
            // The native controls supply the bounds after their normal layout.
        }

        void header(View back, View title, View drawer) {
            getLocationInWindow(origin);
            int height = dp(36);
            circle(0, back, height);
            circle(2, drawer, height);
            if (title == null || !title.isShown() || drawer == null || !drawer.isShown()
                    || !(drawer.getParent() instanceof android.view.ViewGroup)) {
                place(1, 0, 0, 0, 0);
                return;
            }

            title.getLocationInWindow(position);
            int left = position[0] - origin[0] - dp(6);
            drawer.getLocationInWindow(position);
            int drawerLeft = position[0] - origin[0];
            int centerY = position[1] - origin[1] + drawer.getHeight() / 2;
            int gap = dp(4);
            int right = pieces[2].getLeft() - gap;
            if (back != null && back.isShown()) {
                left = pieces[0].getRight() + gap;
            }

            android.view.ViewGroup buttons = (android.view.ViewGroup) drawer.getParent();
            for (int index = 0; index < buttons.getChildCount(); index++) {
                View action = buttons.getChildAt(index);
                if (action == drawer || !action.isShown() || action.getWidth() == 0) continue;
                action.getLocationInWindow(position);
                int center = position[0] - origin[0] + action.getWidth() / 2;
                if (center >= left && center < drawerLeft) {
                    centerY = position[1] - origin[1] + action.getHeight() / 2;
                    break;
                }
            }
            int titleHeight = Math.round(height * 1.3f);
            place(1, left, centerY - titleHeight / 2, right - left, titleHeight);
        }

        void telegramHeader(FrameLayout headerHost, View header, View back, View foldClose, View title, View drawer) {
            getLocationInWindow(origin);
            int stripW = getWidth();
            if (stripW <= 0) return;
            int h = dp(TELE_HEADER_HEIGHT_DP);
            int side = dp(TELE_DOCK_SIDE_DP);
            int gap = dp(TELE_HEADER_GAP_DP);
            int centerY = Math.round(header.getTop() + header.getTranslationY() + header.getHeight() / 2f);
            int top = centerY - h / 2;

            boolean nativeBackShown = back != null && back.isShown() && back.getWidth() > 0;
            int leftCircleX = side;
            place(0, leftCircleX, top, h, h);
            if (nativeBackShown) {
                if (foldClose != null && foldClose.getVisibility() != View.GONE) foldClose.setVisibility(View.GONE);
                back.getLocationInWindow(position);
                float origCx = position[0] - origin[0] + back.getWidth() / 2f - back.getTranslationX();
                float wantCx = leftCircleX + h / 2f;
                if (Math.abs(back.getTranslationX() - (wantCx - origCx)) > 0.5f) {
                    back.setTranslationX(wantCx - origCx);
                }
                back.setAlpha(1f);
                back.setClickable(true);
            } else if (foldClose != null) {
                if (foldClose.getVisibility() != View.VISIBLE) foldClose.setVisibility(View.VISIBLE);
                foldClose.setTranslationX(leftCircleX);
                foldClose.setTranslationY(top);
            }

            // Measure visible trailing actions (Call, Video, Drawer menu, etc.) into the right pill
            int rightWidth = h;
            if (drawer != null && drawer.getParent() instanceof android.view.ViewGroup trailingRow) {
                int minL = Integer.MAX_VALUE, maxR = Integer.MIN_VALUE;
                for (int i = 0; i < trailingRow.getChildCount(); i++) {
                    View action = trailingRow.getChildAt(i);
                    if (action.getVisibility() != View.VISIBLE || action.getWidth() <= 0) continue;
                    action.getLocationInWindow(position);
                    int aL = Math.round(position[0] - origin[0] - trailingRow.getTranslationX());
                    int aR = aL + action.getWidth();
                    if (aL < minL) minL = aL;
                    if (aR > maxR) maxR = aR;
                }
                if (maxR > minL) {
                    int span = maxR - minL;
                    rightWidth = Math.max(h, Math.min(Math.round(stripW * 0.36f), span + dp(12)));
                    float wantRightEdge = stripW - side - dp(6);
                    float shift = wantRightEdge - maxR;
                    if (Math.abs(trailingRow.getTranslationX() - shift) > 0.5f) {
                        trailingRow.setTranslationX(shift);
                    }
                }
            }
            int rightX = Math.max(leftCircleX + h + gap * 2 + dp(64), stripW - side - rightWidth);
            place(2, rightX, top, rightWidth, h);

            int[] midBounds = computeTelegramHeaderMiddleBounds(leftCircleX + h, rightX, gap, dp(64));
            place(1, midBounds[0], top, midBounds[1] - midBounds[0], h);
        }

        void telegramComposer(FrameLayout composerHost, View emoji, View editor,
                View more, View richAa, View gallery, View voice, View send, boolean dark) {
            int stripW = getWidth();
            if (stripW <= 0) return;
            getLocationInWindow(origin);
            View clipStop = composerHost.getParent() instanceof android.view.ViewGroup parentGroup
                ? parentGroup : composerHost;
            disableAncestorsClipping(clipStop, composerHost, emoji, editor, more, richAa, gallery, voice, send);

            int dockH = dp(TELE_DOCK_HEIGHT_DP);
            int side = dp(TELE_DOCK_SIDE_DP);
            int gap = dp(TELE_DOCK_GAP_DP);
            int[] bounds = computeTelegramComposerBounds(stripW, side, gap, dockH);
            int pillLeft = bounds[0], pillRight = bounds[1];
            int circleLeft = bounds[2];

            editor.getLocationInWindow(position);
            int editorCenterY = position[1] - origin[1] + editor.getHeight() / 2;
            int pillH = Math.max(dockH, editor.getHeight() + dp(10));
            int pillTop = editorCenterY - pillH / 2;
            int circleTop = pillTop + pillH - dockH;

            // Hide slot 0; long pill lives in slot 1; solid Telegram blue circle lives in slot 2
            place(0, 0, 0, 0, 0);
            place(1, pillLeft, pillTop, pillRight - pillLeft, pillH);

            LiquidGlassView blueCircle = pieces[2];
            if (!"zen_tele_send_circle".equals(blueCircle.getTag())) {
                blueCircle.setTag("zen_tele_send_circle");
                blueCircle.setDynamicBackground(false);
                blueCircle.setBackdropSource(null);
                android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
                bg.setShape(android.graphics.drawable.GradientDrawable.OVAL);
                bg.setColor(dark ? 0xFF1A8CE8 : TELE_BLUE);
                bg.setStroke(Math.max(1, dp(1)), 0x44FFFFFF);
                blueCircle.setBackground(bg);
                blueCircle.setForeground(null);
                blueCircle.setElevation(dp(4));
            }
            if (blueCircle.getVisibility() != VISIBLE) blueCircle.setVisibility(VISIBLE);
            if (blueCircle.getLeft() != circleLeft || blueCircle.getTop() != circleTop
                    || blueCircle.getWidth() != dockH || blueCircle.getHeight() != dockH) {
                blueCircle.setCornerRadius(dockH / 2f);
                blueCircle.measure(MeasureSpec.makeMeasureSpec(dockH, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(dockH, MeasureSpec.EXACTLY));
                blueCircle.layout(circleLeft, circleTop, circleLeft + dockH, circleTop + dockH);
            }

            View primary = (send != null && send.isShown() && send.getWidth() > 0) ? send
                : (voice != null && voice.isShown() && voice.getWidth() > 0 ? voice : gallery);

            // Center primary action inside the blue circle
            if (primary != null && primary.getWidth() > 0) {
                primary.getLocationInWindow(position);
                float origCx = position[0] - origin[0] + primary.getWidth() / 2f - primary.getTranslationX();
                float wantCx = circleLeft + dockH / 2f;
                float shift = wantCx - origCx;
                if (Math.abs(primary.getTranslationX() - shift) > 0.5f) primary.setTranslationX(shift);
            }

            // Pack remaining visible accessories cleanly inside the right edge of the long pill
            float cursorRight = pillRight - dp(6);
            for (View aux : new View[] { gallery, more, richAa, voice, send }) {
                if (aux == null || aux == primary || !aux.isShown() || aux.getWidth() <= 0) {
                    if (aux != null && aux != primary && aux.getTranslationX() != 0f) aux.setTranslationX(0f);
                    continue;
                }
                aux.getLocationInWindow(position);
                float origRight = position[0] - origin[0] + aux.getWidth() - aux.getTranslationX();
                float shift = cursorRight - origRight;
                if (Math.abs(aux.getTranslationX() - shift) > 0.5f) aux.setTranslationX(shift);
                cursorRight -= aux.getWidth() + dp(2);
            }
            if (emoji != null && emoji.isShown() && emoji.getWidth() > 0) {
                emoji.getLocationInWindow(position);
                float origLeft = position[0] - origin[0] - emoji.getTranslationX();
                float wantLeft = pillLeft + dp(6);
                float shift = wantLeft - origLeft;
                if (Math.abs(emoji.getTranslationX() - shift) > 0.5f) emoji.setTranslationX(shift);
            }
            editor.getLocationInWindow(position);
            int editorRight = position[0] - origin[0] + editor.getWidth();
            int neededEndPad = Math.max(dp(8), editorRight - Math.round(cursorRight) + dp(4));
            if (editor.getPaddingEnd() < neededEndPad) {
                editor.setPaddingRelative(editor.getPaddingStart(), editor.getPaddingTop(),
                    neededEndPad, editor.getPaddingBottom());
            }
        }

        private static void disableAncestorsClipping(View rootHost, View... children) {
            for (View child : children) {
                if (child == null) continue;
                for (android.view.ViewParent p = child.getParent(); p instanceof android.view.ViewGroup;
                        p = p.getParent()) {
                    android.view.ViewGroup g = (android.view.ViewGroup) p;
                    if (g.getClipChildren()) g.setClipChildren(false);
                    if (g.getClipToPadding()) g.setClipToPadding(false);
                    if (g == rootHost) break;
                }
            }
        }

        void composer(View first, View editor, View last) {
            getLocationInWindow(origin);
            first.getLocationInWindow(position);
            int left = position[0] - origin[0] + first.getWidth() / 2;
            int firstY = position[1] - origin[1] + first.getHeight() / 2;
            last.getLocationInWindow(position);
            int right = position[0] - origin[0] + last.getWidth() / 2;
            int lastY = position[1] - origin[1] + last.getHeight() / 2;
            int diameter = Math.min(dp(36), Math.min(first.getWidth(), last.getWidth()));
            int middleHeight = dp(36);
            if (editor instanceof android.widget.TextView && ((android.widget.TextView) editor).getLineCount() > 1) {
                middleHeight = Math.max(middleHeight, editor.getHeight());
            }
            middleHeight += 4;
            editor.getLocationInWindow(position);
            int middleY = position[1] - origin[1] + (editor.getHeight() - middleHeight) / 2;
            int middleLeft = left + diameter / 2 + dp(4) + 3;
            int middleRight = right - diameter / 2 - dp(4) - 3;
            place(0, left - diameter / 2, firstY - diameter / 2, diameter, diameter);
            place(1, middleLeft, middleY, middleRight - middleLeft, middleHeight);
            place(2, right - diameter / 2, lastY - diameter / 2, diameter, diameter);
        }

        void search(View back, View input, View qr) {
            getLocationInWindow(origin);
            int height = dp(36) + 4;
            input.getLocationInWindow(position);
            int left = position[0] - origin[0];
            int centerY = position[1] - origin[1] + input.getHeight() / 2;
            int width = input.getWidth();
            if (back != null && qr != null && back.isShown() && qr.isShown()
                    && back.getWidth() > 0 && qr.getWidth() > 0) {
                back.getLocationInWindow(position);
                int first = position[0] - origin[0] + back.getWidth() / 2;
                int firstY = position[1] - origin[1] + back.getHeight() / 2;
                qr.getLocationInWindow(position);
                int last = position[0] - origin[0] + qr.getWidth() / 2;
                int lastY = position[1] - origin[1] + qr.getHeight() / 2;
                int gap = dp(5);
                int available = last - first - height - 2 * gap;
                if (available > 0) {
                    width = Math.min(width, available);
                    int desiredLeft = (first + last - width) / 2;
                    int desiredY = (firstY + lastY) / 2;
                    float tx = desiredLeft - (left - Math.round(input.getTranslationX()));
                    float ty = desiredY - (centerY - Math.round(input.getTranslationY()));
                    if (input.getTranslationX() != tx) input.setTranslationX(tx);
                    if (input.getTranslationY() != ty) input.setTranslationY(ty);
                    left = desiredLeft;
                    centerY = desiredY;
                }
            }
            place(1, left, centerY - height / 2, width, height);
            circle(0, back, height);
            circle(2, qr, height);
        }

        private void circle(int index, View button, int size) {
            if (button == null || !button.isShown() || button.getWidth() == 0) {
                place(index, 0, 0, 0, 0);
                return;
            }
            button.getLocationInWindow(position);
            place(index, position[0] - origin[0] + (button.getWidth() - size) / 2,
                position[1] - origin[1] + (button.getHeight() - size) / 2, size, size);
        }

        void hide() {
            for (LiquidGlassView piece : pieces) if (piece.getVisibility() != INVISIBLE) piece.setVisibility(INVISIBLE);
        }

        private void place(int index, int x, int y, int width, int height) {
            LiquidGlassView glass = pieces[index];
            if (width <= 0 || height <= 0) {
                if (glass.getVisibility() != INVISIBLE) glass.setVisibility(INVISIBLE);
                return;
            }
            if (glass.getVisibility() != VISIBLE) glass.setVisibility(VISIBLE);
            if (glass.getLeft() == x && glass.getTop() == y
                    && glass.getWidth() == width && glass.getHeight() == height
                    && glass.getMeasuredWidth() == width && glass.getMeasuredHeight() == height) return;
            glass.setCornerRadius(height / 2f);
            if (glass.getForeground() instanceof android.graphics.drawable.GradientDrawable) {
                ((android.graphics.drawable.GradientDrawable) glass.getForeground()).setCornerRadius(height / 2f);
            }
            glass.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY));
            glass.layout(x, y, x + width, y + height);
        }

        private int dp(int value) {
            return Math.round(value * getResources().getDisplayMetrics().density);
        }
    }
}
