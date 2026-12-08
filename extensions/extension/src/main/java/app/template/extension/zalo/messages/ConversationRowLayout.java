package app.template.extension.zalo.messages;

import android.view.View;

/**
 * No-op hook entry points retained for bytecode compatibility with {@code ConversationRowLayoutPatch};
 * preserves Zalo's native conversation row positions for unread badge and sent timestamp.
 */
public final class ConversationRowLayout {
    private ConversationRowLayout() { }

    public static void afterInit(View row) { }

    public static void afterBind(View row) { }

    public static void afterNormalBind(View row) { }

    public static boolean isAvatarBadgeState(Object state) {
        return false;
    }
}
