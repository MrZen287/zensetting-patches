package app.template.extension.zalo.messages;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.View;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

import app.template.extension.zalo.settings.ZenPrefs;
import app.template.extension.zalo.ui.ZaloUi;

/**
 * Rearranges Zalo's conversation list rows ({@code TabMsgCommonItemModuleView} and subclasses):
 * moves the unread badge ({@code mUnreadBadge}) onto the top-right corner of the circular avatar,
 * and moves the sent timestamp ({@code mTime}) onto a dedicated third line below the message preview.
 */
public final class ConversationRowLayout {
    private static final int MODULE_VISIBLE = 0;
    private static final int MODULE_GONE = 8;
    private static final int MATCH_PARENT = -1;
    private static final int WRAP_CONTENT = -2;

    private static final Map<Object, RowModules> ROWS = new WeakHashMap<>();
    private static final Set<Object> AVATAR_BADGE_STATES =
        Collections.newSetFromMap(new WeakHashMap<>());
    private static volatile Schema schema;

    private ConversationRowLayout() { }

    public static void afterInit(View row) {
        if (row == null || ROWS.containsKey(row)) return;
        Context context = row.getContext();
        if (ZenPrefs.stockAppearance(context)) return;
        try {
            Schema s = resolveSchema(row.getClass().getClassLoader());
            Object item = s.rowItem.get(row);
            Object time = s.rowTime.get(row);
            Object line1Right = s.rowLine1Right.get(row);
            Object line2Right = s.rowLine2Right.get(row);
            Object unreadBadge = s.rowUnread.get(row);
            if (item == null || time == null || line1Right == null
                    || line2Right == null || unreadBadge == null) return;

            Object avatarSlot = s.itemAvatarSlot.get(item);
            Object extraSlot = s.itemExtraSlot.get(item);
            Object avatar = s.rowAvatar.get(row);
            if (avatarSlot == null || extraSlot == null) return;

            moveBadgeToAvatar(context, s, avatarSlot, avatar, line2Right, unreadBadge, row);
            RightMetaList metaExtras = collectRightMetaModules(row, s, line1Right, line2Right, time);
            Object timeRow = moveMetaToThirdLine(context, s, item, extraSlot, line1Right, time, metaExtras);
            if (timeRow == null) return;

            ROWS.put(row, new RowModules(timeRow, time, line1Right, line2Right, unreadBadge,
                metaExtras.rightGroup, metaExtras));
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // Keep stock layout if row structure differs unexpectedly.
        }
    }

    public static void afterBind(View row) {
        if (row == null) return;
        if (!ROWS.containsKey(row)) afterInit(row);
        RowModules modules = ROWS.get(row);
        if (modules == null) return;
        try {
            Schema s = resolveSchema(row.getClass().getClassLoader());
            syncTimeRow(row.getContext(), s, modules);
            syncAvatarBadge(row, s, modules.unreadBadge);
            syncRightSideContainers(s, row, modules);
        } catch (ReflectiveOperationException | RuntimeException ignored) { }
    }

    public static void afterNormalBind(View row) {
        afterBind(row);
        RowModules modules = ROWS.get(row);
        if (modules == null) return;
        try {
            Schema s = resolveSchema(row.getClass().getClassLoader());
            if (!s.normalRowClass.isInstance(row)) return;
            // Unread count already sits on the avatar; hide the duplicate trailing badge on callback/OA rows.
            Object trailingUnread = s.normalTrailingUnread.get(row);
            if (trailingUnread != null) s.setVisibility.invoke(trailingUnread, MODULE_GONE);
            // Avoid overlapping top-right emoji status with a visible avatar unread badge.
            Object emojiStatus = s.normalEmojiStatus.get(row);
            if (emojiStatus != null && s.visibility.getInt(modules.unreadBadge) == MODULE_VISIBLE) {
                s.setVisibility.invoke(emojiStatus, MODULE_GONE);
            }
            syncNormalRightSides(row, s, modules);
        } catch (ReflectiveOperationException | RuntimeException ignored) { }
    }

    public static boolean isAvatarBadgeState(Object state) {
        return state != null && AVATAR_BADGE_STATES.contains(state);
    }

    private static void moveBadgeToAvatar(Context context, Schema s, Object avatarSlot,
            Object mAvatar, Object line2Right, Object unreadBadge, View row)
            throws ReflectiveOperationException {
        s.setClipChildren.invoke(avatarSlot, false);
        LinkedList<?> slotChildren = (LinkedList<?>) s.containerChildren.get(avatarSlot);
        if (slotChildren == null || slotChildren.isEmpty()) return;

        Object rootChild = slotChildren.get(0);
        Object target = mAvatar != null ? mAvatar : rootChild;
        Object wrapper;
        if (s.containerClass.isInstance(rootChild)) {
            wrapper = rootChild;
        } else {
            wrapper = s.newContainer.newInstance(context);
            Object wrapperParams = s.layoutParams.get(wrapper);
            s.paramsWidth.setInt(wrapperParams, WRAP_CONTENT);
            s.paramsHeight.setInt(wrapperParams, WRAP_CONTENT);
            s.removeChild.invoke(avatarSlot, rootChild);
            s.addChild.invoke(wrapper, rootChild);
            s.addChild.invoke(avatarSlot, wrapper);
        }
        s.setClipChildren.invoke(wrapper, false);

        s.removeChild.invoke(line2Right, unreadBadge);
        Object badgeParams = s.layoutParams.get(unreadBadge);
        s.paramsClear.invoke(badgeParams);
        s.paramsWidth.setInt(badgeParams, WRAP_CONTENT);
        s.paramsHeight.setInt(badgeParams, WRAP_CONTENT);
        s.paramsAlignTop.invoke(badgeParams, target);
        s.paramsAlignRight.invoke(badgeParams, target);
        s.addChild.invoke(wrapper, unreadBadge);
        Object state = s.badgeState.get(unreadBadge);
        if (state != null) AVATAR_BADGE_STATES.add(state);
    }

    private static final class RightMetaList extends java.util.ArrayList<Object> {
        Object rightGroup;
    }

    private static RightMetaList collectRightMetaModules(View row, Schema s, Object line1Right,
            Object line2Right, Object time) throws ReflectiveOperationException {
        RightMetaList extras = new RightMetaList();
        java.util.Set<Object> added = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        if (s.normalRowClass.isInstance(row)) {
            addMetaModule(s, s.normalMentionBadge.get(row), line1Right, line2Right, extras, added);
            addMetaModule(s, s.normalMuteIcon.get(row), line1Right, line2Right, extras, added);
            addMetaModule(s, s.normalPinIcon.get(row), line1Right, line2Right, extras, added);
        }
        drainRemainingMeta(s, line2Right, time, extras, added);
        drainRemainingMeta(s, line1Right, time, extras, added);
        return extras;
    }

    private static void addMetaModule(Schema s, Object child, Object line1Right, Object line2Right,
            java.util.List<Object> extras, java.util.Set<Object> added) throws ReflectiveOperationException {
        if (child == null || !added.add(child)) return;
        detachFromContainers(s, child, line1Right, line2Right);
        extras.add(child);
    }

    private static void drainRemainingMeta(Schema s, Object container, Object time,
            java.util.List<Object> extras, java.util.Set<Object> added) throws ReflectiveOperationException {
        LinkedList<?> children = (LinkedList<?>) s.containerChildren.get(container);
        if (children == null || children.isEmpty()) return;
        for (Object child : new java.util.ArrayList<>(children)) {
            if (child == time || child == null) continue;
            if (s.containerClass.isInstance(child)) {
                LinkedList<?> nested = (LinkedList<?>) s.containerChildren.get(child);
                if (nested == null || nested.isEmpty()) {
                    s.removeChild.invoke(container, child);
                    continue;
                }
            }
            s.removeChild.invoke(container, child);
            if (added.add(child)) extras.add(child);
        }
    }

    private static void detachFromContainers(Schema s, Object child, Object first, Object second)
            throws ReflectiveOperationException {
        LinkedList<?> c1 = (LinkedList<?>) s.containerChildren.get(first);
        if (c1 != null && c1.contains(child)) s.removeChild.invoke(first, child);
        LinkedList<?> c2 = (LinkedList<?>) s.containerChildren.get(second);
        if (c2 != null && c2.contains(child)) s.removeChild.invoke(second, child);
    }

    private static Object moveMetaToThirdLine(Context context, Schema s, Object item,
            Object extraSlot, Object line1Right, Object time, RightMetaList metaExtras)
            throws ReflectiveOperationException {
        Object textColumn = findParentContainer(s, item, extraSlot);
        if (textColumn == null) return null;
        Object extraParams = s.layoutParams.get(extraSlot);
        Object linesConstraint = s.paramsTopConstraint.get(extraParams);
        if (!s.anchorConstraintClass.isInstance(linesConstraint)) return null;
        Object topLinesContainer = s.anchorTarget.get(linesConstraint);
        if (topLinesContainer == null) return null;

        s.removeChild.invoke(line1Right, time);
        s.setVisibility.invoke(line1Right, MODULE_GONE);

        Object timeRow = s.newRelativeContainer.newInstance(context, 0);
        s.setClipChildren.invoke(timeRow, false);
        Object rowParams = s.layoutParams.get(timeRow);
        s.paramsWidth.setInt(rowParams, MATCH_PARENT);
        s.paramsHeight.setInt(rowParams, WRAP_CONTENT);
        s.paramsAlignParentLeft.invoke(rowParams, Boolean.TRUE);
        s.paramsBelow.invoke(rowParams, topLinesContainer);
        s.marginTop.setInt(rowParams, dp(context, 2));

        Object timeParams = s.layoutParams.get(time);
        s.paramsClear.invoke(timeParams);
        s.paramsWidth.setInt(timeParams, WRAP_CONTENT);
        s.paramsHeight.setInt(timeParams, WRAP_CONTENT);
        s.paramsAlignParentLeft.invoke(timeParams, Boolean.TRUE);
        s.paramsCenterVertical.invoke(timeParams, true);
        s.addChild.invoke(timeRow, time);

        if (!metaExtras.isEmpty()) {
            Object rightGroup = s.newRelativeContainer.newInstance(context, 0);
            s.setClipChildren.invoke(rightGroup, false);
            Object rightParams = s.layoutParams.get(rightGroup);
            s.paramsWidth.setInt(rightParams, WRAP_CONTENT);
            s.paramsHeight.setInt(rightParams, WRAP_CONTENT);
            s.paramsAlignParentRight.invoke(rightParams, Boolean.TRUE);
            s.paramsCenterVertical.invoke(rightParams, true);
            for (Object child : metaExtras) {
                s.addChild.invoke(rightGroup, child);
            }
            s.addChild.invoke(timeRow, rightGroup);
            s.paramsToLeftOf.invoke(timeParams, rightGroup);
            s.marginRight.setInt(timeParams, dp(context, 8));
            metaExtras.rightGroup = rightGroup;
        }

        s.removeChild.invoke(textColumn, extraSlot);
        s.addChild.invoke(textColumn, timeRow);
        s.addChild.invoke(textColumn, extraSlot);
        s.paramsBelow.invoke(extraParams, timeRow);
        return timeRow;
    }

    private static void syncTimeRow(Context context, Schema s, RowModules modules) throws ReflectiveOperationException {
        CharSequence text = (CharSequence) s.textContent.get(modules.time);
        boolean hasTime = !TextUtils.isEmpty(text) && s.visibility.getInt(modules.time) == MODULE_VISIBLE;
        boolean hasMeta = syncRightMetaGroup(context, s, modules);
        if (modules.rightMetaGroup != null) {
            s.marginRight.setInt(s.layoutParams.get(modules.time), hasMeta ? dp(context, 8) : 0);
        }
        s.setVisibility.invoke(modules.timeRow, (hasTime || hasMeta) ? MODULE_VISIBLE : MODULE_GONE);
    }

    private static boolean syncRightMetaGroup(Context context, Schema s, RowModules modules)
            throws ReflectiveOperationException {
        if (modules.rightMetaGroup == null || modules.rightMetaModules.isEmpty()) return false;
        java.util.List<Object> visible = new java.util.ArrayList<>(modules.rightMetaModules.size());
        for (Object child : modules.rightMetaModules) {
            if (s.visibility.getInt(child) == MODULE_VISIBLE) visible.add(child);
        }
        if (visible.isEmpty()) {
            s.setVisibility.invoke(modules.rightMetaGroup, MODULE_GONE);
            return false;
        }
        s.setVisibility.invoke(modules.rightMetaGroup, MODULE_VISIBLE);
        int gap = dp(context, 6);
        Object prev = null;
        for (int i = visible.size() - 1; i >= 0; i--) {
            Object child = visible.get(i);
            Object params = s.layoutParams.get(child);
            int w = s.paramsWidth.getInt(params);
            int h = s.paramsHeight.getInt(params);
            s.paramsClear.invoke(params);
            s.paramsWidth.setInt(params, w);
            s.paramsHeight.setInt(params, h);
            s.paramsCenterVertical.invoke(params, true);
            if (prev == null) {
                s.paramsAlignParentRight.invoke(params, Boolean.TRUE);
                s.marginRight.setInt(params, 0);
            } else {
                s.paramsToLeftOf.invoke(params, prev);
                s.marginRight.setInt(params, gap);
            }
            prev = child;
        }
        return true;
    }

    private static void syncAvatarBadge(View row, Schema s, Object unreadBadge)
            throws ReflectiveOperationException {
        Object state = s.badgeState.get(unreadBadge);
        if (state != null) AVATAR_BADGE_STATES.add(state);
        if (s.visibility.getInt(unreadBadge) != MODULE_VISIBLE) return;
        Drawable bg = (Drawable) s.moduleDrawable.get(unreadBadge);
        if (bg instanceof GradientDrawable && bg.getClass() == GradientDrawable.class) {
            Context context = row.getContext();
            boolean dark = ZaloUi.isDarkMode(context, row);
            float borderDp = s.paramsHeight.getInt(s.layoutParams.get(unreadBadge)) >= dp(context, 16) ? 1.5f : 1f;
            ((GradientDrawable) bg.mutate()).setStroke(dp(context, borderDp), ZaloUi.surface(context, dark));
        }
    }

    private static void syncRightSideContainers(Schema s, View row, RowModules modules)
            throws ReflectiveOperationException {
        // [Antigravity 2026-12-07] All Line 1/2 right-side modules live on the avatar or Line 3,
        // so always collapse both right-side containers to maximize title and preview width.
        if (isContainerEmptyOrGone(s, modules.line1Right)) {
            s.setVisibility.invoke(modules.line1Right, MODULE_GONE);
        }
        if (isContainerEmptyOrGone(s, modules.line2Right)) {
            s.setVisibility.invoke(modules.line2Right, MODULE_GONE);
        }
    }

    private static void syncNormalRightSides(View row, Schema s, RowModules modules)
            throws ReflectiveOperationException {
        // Native bind re-shows both right-side containers; collapse them after re-syncing Line 3.
        syncTimeRow(row.getContext(), s, modules);
        s.setVisibility.invoke(modules.line1Right, MODULE_GONE);
        s.setVisibility.invoke(modules.line2Right, MODULE_GONE);
    }

    private static boolean isContainerEmptyOrGone(Schema s, Object container)
            throws ReflectiveOperationException {
        LinkedList<?> children = (LinkedList<?>) s.containerChildren.get(container);
        if (children == null || children.isEmpty()) return true;
        for (Object child : children) {
            if (s.visibility.getInt(child) != MODULE_GONE) return false;
        }
        return true;
    }

    private static Object findParentContainer(Schema s, Object root, Object targetChild)
            throws ReflectiveOperationException {
        if (!s.containerClass.isInstance(root)) return null;
        LinkedList<?> children = (LinkedList<?>) s.containerChildren.get(root);
        if (children == null) return null;
        for (Object child : children) {
            if (child == targetChild) return root;
            Object nested = findParentContainer(s, child, targetChild);
            if (nested != null) return nested;
        }
        return null;
    }

    private static int dp(Context context, float dp) {
        return Math.max(1, Math.round(dp * context.getResources().getDisplayMetrics().density));
    }

    private static Schema resolveSchema(ClassLoader loader) throws ReflectiveOperationException {
        Schema current = schema;
        if (current != null && current.loader == loader) return current;
        Schema created = new Schema(loader);
        schema = created;
        return created;
    }

    private static final class RowModules {
        final Object timeRow;
        final Object time;
        final Object line1Right;
        final Object line2Right;
        final Object unreadBadge;
        final Object rightMetaGroup;
        final java.util.List<Object> rightMetaModules;

        RowModules(Object timeRow, Object time, Object line1Right, Object line2Right,
                Object unreadBadge, Object rightMetaGroup, java.util.List<Object> rightMetaModules) {
            this.timeRow = timeRow;
            this.time = time;
            this.line1Right = line1Right;
            this.line2Right = line2Right;
            this.unreadBadge = unreadBadge;
            this.rightMetaGroup = rightMetaGroup;
            this.rightMetaModules = rightMetaModules;
        }
    }

    private static final class Schema {
        final ClassLoader loader;
        final Class<?> containerClass;
        final Class<?> anchorConstraintClass;
        final Class<?> normalRowClass;

        final Field rowItem;
        final Field rowAvatar;
        final Field rowLine1Right;
        final Field rowTime;
        final Field rowLine2Right;
        final Field rowUnread;

        final Field normalEmojiStatus;
        final Field normalMuteIcon;
        final Field normalPinIcon;
        final Field normalMentionBadge;
        final Field normalTrailingUnread;

        final Field itemAvatarSlot;
        final Field itemExtraSlot;
        final Field containerChildren;

        final Field visibility;
        final Field layoutParams;
        final Field moduleDrawable;
        final Method setVisibility;
        final Method addChild;
        final Method removeChild;
        final Method setClipChildren;

        final Field paramsWidth;
        final Field paramsHeight;
        final Field paramsTopConstraint;
        final Field anchorTarget;
        final Field marginTop;
        final Field marginRight;
        final Method paramsClear;
        final Method paramsToLeftOf;
        final Method paramsAlignParentLeft;
        final Method paramsAlignParentRight;
        final Method paramsCenterVertical;
        final Method paramsAlignRight;
        final Method paramsAlignTop;
        final Method paramsBelow;

        final Field textContent;
        final Field badgeState;
        final Constructor<?> newContainer;
        final Constructor<?> newRelativeContainer;

        Schema(ClassLoader loader) throws ReflectiveOperationException {
            this.loader = loader;
            Class<?> commonRow = Class.forName("com.zing.zalo.ui.moduleview.message.TabMsgCommonItemModuleView", false, loader);
            normalRowClass = Class.forName("com.zing.zalo.ui.moduleview.message.NormalMsgModuleView", false, loader);
            Class<?> itemClass = Class.forName("sde", false, loader);
            containerClass = Class.forName("ddc", false, loader);
            Class<?> relContainer = Class.forName("fr5", false, loader);
            Class<?> moduleClass = Class.forName("t3h", false, loader);
            Class<?> paramsClass = Class.forName("e3e", false, loader);
            anchorConstraintClass = Class.forName("u3h", false, loader);
            Class<?> textClass = Class.forName("dmq", false, loader);
            Class<?> badgeClass = Class.forName("ea1", false, loader);

            rowItem = commonRow.getDeclaredField("v");
            rowAvatar = commonRow.getDeclaredField("w");
            rowLine1Right = commonRow.getDeclaredField("x");
            rowTime = commonRow.getDeclaredField("y");
            rowLine2Right = commonRow.getDeclaredField("z");
            rowUnread = commonRow.getDeclaredField("A");

            normalEmojiStatus = normalRowClass.getDeclaredField("M");
            normalMuteIcon = normalRowClass.getDeclaredField("O");
            normalPinIcon = normalRowClass.getDeclaredField("P");
            normalMentionBadge = normalRowClass.getDeclaredField("R");
            normalTrailingUnread = normalRowClass.getDeclaredField("v1");

            itemAvatarSlot = itemClass.getDeclaredField("K1");
            itemExtraSlot = itemClass.getDeclaredField("M1");
            containerChildren = containerClass.getDeclaredField("x1");

            visibility = moduleClass.getField("a");
            layoutParams = moduleClass.getField("k");
            moduleDrawable = moduleClass.getField("D");
            setVisibility = moduleClass.getMethod("o0", int.class);
            addChild = containerClass.getMethod("r0", moduleClass);
            removeChild = containerClass.getMethod("v0", moduleClass);
            setClipChildren = containerClass.getMethod("w0", boolean.class);

            paramsWidth = paramsClass.getField("c");
            paramsHeight = paramsClass.getField("d");
            paramsTopConstraint = paramsClass.getField("f");
            anchorTarget = anchorConstraintClass.getField("c");
            marginTop = paramsClass.getField("p");
            marginRight = paramsClass.getField("q");
            paramsClear = paramsClass.getMethod("e");
            paramsToLeftOf = paramsClass.getMethod("N", moduleClass);
            paramsAlignParentLeft = paramsClass.getMethod("o", Boolean.class);
            paramsAlignParentRight = paramsClass.getMethod("p", Boolean.class);
            paramsCenterVertical = paramsClass.getMethod("y", boolean.class);
            paramsAlignRight = paramsClass.getMethod("r", moduleClass);
            paramsAlignTop = paramsClass.getMethod("t", moduleClass);
            paramsBelow = paramsClass.getMethod("v", moduleClass);

            textContent = textClass.getField("z1");
            badgeState = badgeClass.getDeclaredField("I1");

            Field[] accessible = { rowItem, rowAvatar, rowLine1Right, rowTime, rowLine2Right, rowUnread,
                normalEmojiStatus, normalMuteIcon, normalPinIcon, normalMentionBadge, normalTrailingUnread,
                itemAvatarSlot, itemExtraSlot, containerChildren, badgeState };
            for (Field field : accessible) field.setAccessible(true);

            newContainer = containerClass.getConstructor(Context.class);
            newRelativeContainer = relContainer.getConstructor(Context.class, int.class);
        }
    }
}
