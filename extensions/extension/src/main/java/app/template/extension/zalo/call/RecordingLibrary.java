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
        Recording(Uri uri, String title) {
            this.uri = uri;
            this.title = title;
        }
    }

    private static List<Recording> query(Context context, String key) {
        Uri collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI;
        List<Recording> rows = new ArrayList<>();
        try (Cursor cursor = context.getContentResolver().query(collection,
                new String[] {"_id", "_display_name"},
                "relative_path = ? AND _display_name LIKE ? AND is_pending = 0",
                new String[] {RecordingSaver.RELATIVE_PATH + "/", key + "%"}, "date_added DESC")) {
            if (cursor != null) while (cursor.moveToNext()) {
                String name = cursor.getString(1);
                if (name != null && name.startsWith(key)) {
                    rows.add(new Recording(ContentUris.withAppendedId(collection, cursor.getLong(0)),
                        name.substring(key.length())));
                }
            }
        }
        return rows;
    }

    private static void open(Activity activity, String key) {
        try {
            List<Recording> rows = query(activity, key);
            AlertDialog.Builder builder = new AlertDialog.Builder(activity)
                .setTitle("Bản ghi cuộc gọi").setNegativeButton("Đóng", null);
            if (rows.isEmpty()) {
                builder.setMessage("Chưa có bản ghi mới cho hội thoại này. Bản ghi cũ có trong thư mục ZaloRecordings.");
            } else {
                String[] titles = new String[rows.size()];
                for (int i = 0; i < rows.size(); i++) titles[i] = rows.get(i).title;
                builder.setItems(titles, (dialog, i) -> play(activity, key, rows.get(i)))
                    .setNeutralButton("Xóa tất cả", (dialog, which) -> confirmDelete(activity, key, rows));
            }
            builder.show();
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
