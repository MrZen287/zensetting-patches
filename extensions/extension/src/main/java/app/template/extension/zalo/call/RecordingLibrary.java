package app.template.extension.zalo.call;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ContentUris;
import android.content.Context;
import android.database.Cursor;
import android.graphics.drawable.Drawable;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Toast;
import app.template.extension.zalo.buglog.NezumiLog;
import app.template.extension.zalo.buglog.Patch;
import app.template.extension.zalo.shared.ZaloEnv;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public final class RecordingLibrary {
    private static final String TAG = "zensetting_recordings";
    private RecordingLibrary() {}

    static String prefix(String peerId) {
        if (peerId == null || !peerId.matches("[1-9][0-9]*")) return "";
        return "ZC-" + UUID.nameUUIDFromBytes(peerId.getBytes(StandardCharsets.UTF_8)) + "-";
    }

    public static void attach(Object chatView) {
        if (Build.VERSION.SDK_INT < 29) return;
        try {
            Object anchor = field(chatView, "v4");
            if (!(anchor instanceof View)) return;
            View drawer = (View) anchor;
            if (!(drawer.getParent() instanceof ViewGroup)) return;
            ViewGroup parent = (ViewGroup) drawer.getParent();
            View button = parent.findViewWithTag(TAG);
            Object presenter = field(chatView, "H1");
            String key = presenter == null ? "" : prefix((String) presenter.getClass().getMethod("e2").invoke(presenter));
            if (key.isEmpty() || drawer.getVisibility() != View.VISIBLE) {
                if (button != null) parent.removeView(button);
                return;
            }
            Context context = drawer.getContext();
            if (button == null) {
                button = (View) Class.forName("com.zing.zalo.ui.chat.actionbar.ChatViewActionBarButton")
                    .getConstructor(Context.class, android.util.AttributeSet.class).newInstance(context, null);
                int icon = context.getResources().getIdentifier("zds_ic_mic_line_24", "drawable", context.getPackageName());
                if (icon == 0) return;
                button.getClass().getMethod("setIconDrawable", Drawable.class).invoke(button, context.getDrawable(icon));
                button.setTag(TAG);
                button.setContentDescription("Bản ghi cuộc gọi");
                parent.addView(button, parent.indexOfChild(drawer));
            }
            button.setOnClickListener(view -> {
                Activity activity = ZaloEnv.activityOf(view.getContext());
                if (activity != null && !activity.isFinishing()) open(activity, key);
            });
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            NezumiLog.w(Patch.CALL_RECORDING, TAG, "Cannot attach recording library", failure);
        }
    }

    private static Object field(Object owner, String name) throws ReflectiveOperationException {
        return owner.getClass().getField(name).get(owner);
    }

    private static final class Recording {
        final Uri uri;
        final String title;
        final long added;
        final long duration;
        Recording(Uri uri, String title, long added, long duration) {
            this.uri = uri;
            this.title = title;
            this.added = added;
            this.duration = duration;
        }
    }

    private static List<Recording> query(Context context, String key) {
        Uri collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI;
        List<Recording> rows = new ArrayList<>();
        try (Cursor cursor = context.getContentResolver().query(collection,
                new String[] {"_id", "_display_name", "date_added", "duration"},
                "relative_path = ? AND _display_name LIKE ? AND is_pending = 0",
                new String[] {RecordingSaver.RELATIVE_PATH + "/", key + "%"}, "date_added DESC")) {
            if (cursor != null) while (cursor.moveToNext()) {
                String name = cursor.getString(1);
                if (name != null && name.startsWith(key)) {
                    rows.add(new Recording(ContentUris.withAppendedId(collection, cursor.getLong(0)),
                        name.substring(key.length()), cursor.getLong(2), cursor.getLong(3)));
                }
            }
        }
        return rows;
    }

    private static String durationText(long millis) {
        if (millis <= 0) return "—";
        long seconds = millis / 1000;
        return String.format(java.util.Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60);
    }

    private static int dp(Context context, int size) {
        return Math.round(size * context.getResources().getDisplayMetrics().density);
    }

    private static void open(Activity activity, String key) {
        try {
            List<Recording> rows = query(activity, key);
            boolean dark = (activity.getResources().getConfiguration().uiMode & 0x30) == 0x20;
            int text = dark ? 0xFFE8EFFA : 0xFF14243C;
            int muted = dark ? 0xFFAABAD1 : 0xFF526782;
            int cardColor = dark ? 0xFF273448 : 0xFFF1F6FE;
            android.app.Dialog page = app.template.extension.zalo.ui.ZaloUi.page(activity, "Bản ghi cuộc gọi", dark);
            android.widget.LinearLayout list = page.findViewById(android.R.id.content).findViewWithTag("nezumi-list");
            android.widget.TextView count = new android.widget.TextView(activity);
            count.setText(rows.isEmpty() ? "Chưa có bản ghi mới cho hội thoại này" : rows.size() + " bản ghi");
            count.setTextColor(muted);
            count.setPadding(dp(activity, 16), dp(activity, 8), dp(activity, 16), dp(activity, 12));
            list.addView(count);
            for (Recording row : rows) {
                android.widget.LinearLayout card = new android.widget.LinearLayout(activity);
                card.setGravity(android.view.Gravity.CENTER_VERTICAL);
                card.setPadding(dp(activity, 10), dp(activity, 7), dp(activity, 8), dp(activity, 7));
                android.graphics.drawable.GradientDrawable background = new android.graphics.drawable.GradientDrawable();
                background.setColor(cardColor);
                background.setCornerRadius(dp(activity, 12));
                card.setBackground(background);
                android.widget.LinearLayout.LayoutParams cardParams = new android.widget.LinearLayout.LayoutParams(-1, -2);
                cardParams.setMargins(dp(activity, 12), 0, dp(activity, 12), dp(activity, 8));
                list.addView(card, cardParams);
                android.widget.TextView details = new android.widget.TextView(activity);
                String date = android.text.format.DateFormat.format("dd/MM/yyyy · HH:mm", row.added * 1000).toString();
                details.setText(date + " - " + durationText(row.duration) + "\n" + row.title.replaceFirst("(?i)\\.(m4a|wav)$", ""));
                details.setTextColor(text);
                details.setTextSize(14);
                details.setMaxLines(2);
                details.setEllipsize(android.text.TextUtils.TruncateAt.END);
                card.addView(details, new android.widget.LinearLayout.LayoutParams(0, -2, 1));
                android.widget.Button playButton = new android.widget.Button(activity, null, android.R.attr.borderlessButtonStyle);
                playButton.setText("▶");
                playButton.setContentDescription("Nghe bản ghi " + date);
                playButton.setOnClickListener(view -> { page.dismiss(); play(activity, key, row); });
                card.addView(playButton, new android.widget.LinearLayout.LayoutParams(dp(activity, 48), dp(activity, 46)));
                android.widget.Button delete = new android.widget.Button(activity, null, android.R.attr.borderlessButtonStyle);
                delete.setText("Xóa");
                delete.setAllCaps(false);
                delete.setTextColor(dark ? 0xFFFFA8AD : 0xFFAA2532);
                delete.setOnClickListener(view -> { page.dismiss(); confirmDelete(activity, key, java.util.Collections.singletonList(row)); });
                card.addView(delete, new android.widget.LinearLayout.LayoutParams(dp(activity, 60), dp(activity, 46)));
            }
            if (!rows.isEmpty()) {
                android.widget.Button all = new android.widget.Button(activity, null, android.R.attr.borderlessButtonStyle);
                all.setText("Xóa tất cả");
                all.setAllCaps(false);
                all.setTextColor(dark ? 0xFFFFA8AD : 0xFFAA2532);
                all.setOnClickListener(view -> { page.dismiss(); confirmDelete(activity, key, rows); });
                list.addView(all);
            }
            page.show();
        } catch (RuntimeException failure) {
            Toast.makeText(activity, "Không mở được bản ghi cuộc gọi", Toast.LENGTH_SHORT).show();
            NezumiLog.w(Patch.CALL_RECORDING, TAG, "Cannot list recordings", failure);
        }
    }
    private static void play(Activity activity, String key, Recording recording) {
        MediaPlayer player = new MediaPlayer();
        try {
            player.setDataSource(activity, recording.uri);
            player.prepare();
            android.widget.SeekBar seek = new android.widget.SeekBar(activity);
            seek.setContentDescription("Vị trí phát");
            seek.setMax(player.getDuration());
            seek.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
                public void onProgressChanged(android.widget.SeekBar bar, int value, boolean user) {
                    if (user) player.seekTo(value);
                }
                public void onStartTrackingTouch(android.widget.SeekBar bar) {}
                public void onStopTrackingTouch(android.widget.SeekBar bar) {}
            });
            AlertDialog dialog = new AlertDialog.Builder(activity).setTitle(recording.title).setView(seek)
                .setPositiveButton("Phát", null).setNegativeButton("Quay lại", (d, w) -> open(activity, key))
                .setNeutralButton("Xóa", (d, w) -> confirmDelete(activity, key, java.util.Collections.singletonList(recording)))
                .create();
            android.os.Handler handler = new android.os.Handler(android.os.Looper.getMainLooper());
            Runnable tick = new Runnable() {
                @Override public void run() {
                    if (!dialog.isShowing()) return;
                    seek.setProgress(player.getCurrentPosition());
                    handler.postDelayed(this, 300);
                }
            };
            dialog.setOnDismissListener(ignored -> { handler.removeCallbacks(tick); player.release(); });
            dialog.show();
            android.widget.Button toggle = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
            toggle.setOnClickListener(view -> {
                if (player.isPlaying()) player.pause(); else player.start();
                toggle.setText(player.isPlaying() ? "Tạm dừng" : "Phát");
            });
            player.setOnCompletionListener(ignored -> toggle.setText("Phát"));
            handler.post(tick);
        } catch (IOException | RuntimeException failure) {
            player.release();
            Toast.makeText(activity, "Không phát được bản ghi", Toast.LENGTH_SHORT).show();
            open(activity, key);
        }
    }

    private static void confirmDelete(Activity activity, String key, List<Recording> rows) {
        new AlertDialog.Builder(activity)
            .setTitle(rows.size() == 1 ? "Xóa bản ghi này?" : "Xóa tất cả bản ghi của hội thoại?")
            .setMessage("Sẽ xóa " + rows.size() + " tệp ghi âm.")
            .setNegativeButton("Hủy", (dialog, which) -> open(activity, key))
            .setPositiveButton("Xóa", (dialog, which) -> {
                int failed = 0;
                for (Recording row : rows) {
                    try {
                        if (activity.getContentResolver().delete(row.uri,
                                "relative_path = ? AND _display_name LIKE ?",
                                new String[] {RecordingSaver.RELATIVE_PATH + "/", key + "%"}) != 1) failed++;
                    } catch (RuntimeException failure) {
                        failed++;
                    }
                }
                if (failed > 0) Toast.makeText(activity, "Không xóa được " + failed + " bản ghi",
                    Toast.LENGTH_SHORT).show();
                open(activity, key);
            }).show();
    }
}
