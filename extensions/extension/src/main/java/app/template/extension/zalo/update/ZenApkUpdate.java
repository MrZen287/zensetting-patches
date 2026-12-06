package app.template.extension.zalo.update;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;

import java.io.File;
import java.io.FileOutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.function.IntConsumer;

final class ZenApkUpdate {
    private ZenApkUpdate() {}

    // [Antigravity 2026-12-06] Support cancellation mid-download, cache cleanup, HTTP status check, and locale
    static void download(Activity activity, ZenReleaseCheck.Release release, boolean vi,
            java.util.function.BooleanSupplier current, IntConsumer progress,
            java.util.function.Consumer<String> completion) {
        PackageManager manager = activity.getPackageManager();
        if (Build.VERSION.SDK_INT >= 26 && !manager.canRequestPackageInstalls()) {
            try {
                activity.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + activity.getPackageName())));
                completion.accept(vi
                    ? "Cho phép cài ứng dụng từ nguồn này, rồi bấm tải lại."
                    : "Allow installs from this source, then tap download again.");
            } catch (RuntimeException unavailable) {
                completion.accept(vi
                    ? "Android chưa cấp quyền cài đặt."
                    : "Android has not granted install permission.");
            }
            return;
        }
        new Thread(() -> {
            File file = null;
            String error = null;
            boolean cancelled = false;
            try {
                cleanOldApks(activity.getCacheDir());
                file = File.createTempFile("zen-update-", ".apk", activity.getCacheDir());
                fetch(release, file, vi, current, percent -> activity.runOnUiThread(() -> progress.accept(percent)));
                if (!current.getAsBoolean()) {
                    cancelled = true;
                } else {
                    verify(activity, file, vi);
                }
            } catch (CancelledException aborted) {
                cancelled = true;
            } catch (SecurityException invalid) {
                error = invalid.getMessage();
            } catch (Exception failure) {
                error = vi ? "Không tải được bản cập nhật. Hãy thử lại." : "Could not download the update. Please try again.";
            }
            File result = file;
            String message = error;
            boolean wasCancelled = cancelled;
            if ((message != null || wasCancelled) && result != null) result.delete();
            activity.runOnUiThread(() -> {
                if (wasCancelled) {
                    completion.accept(vi ? "Đã hủy lượt tải cũ." : "Cancelled previous download.");
                    return;
                }
                if (message != null) {
                    completion.accept(message);
                    return;
                }
                if (!current.getAsBoolean() || activity.isFinishing() || activity.isDestroyed()) {
                    result.delete();
                    completion.accept(vi ? "Đã hủy lượt tải cũ." : "Cancelled previous download.");
                    return;
                }
                Uri uri = new Uri.Builder().scheme("content")
                    .authority(activity.getPackageName() + ".zen.update")
                    .appendPath(result.getName()).build();
                try {
                    activity.startActivity(new Intent(Intent.ACTION_VIEW)
                        .setDataAndType(uri, "application/vnd.android.package-archive")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
                    completion.accept(vi
                        ? "Đã xác minh APK. Xác nhận cài đặt trong Android."
                        : "APK verified. Confirm installation in Android.");
                } catch (RuntimeException unavailable) {
                    result.delete();
                    completion.accept(vi
                        ? "Không mở được trình cài đặt Android."
                        : "Could not open the Android installer.");
                }
            });
        }, "Zen APK download").start();
    }

    private static final class CancelledException extends RuntimeException {}

    static void cleanOldApks(File cacheDir) {
        if (cacheDir == null || !cacheDir.isDirectory()) return;
        File[] stale = cacheDir.listFiles((dir, name) -> name.startsWith("zen-update-") && name.endsWith(".apk"));
        if (stale != null) {
            for (File old : stale) old.delete();
        }
    }

    private static void fetch(ZenReleaseCheck.Release release, File file, boolean vi,
            java.util.function.BooleanSupplier current, IntConsumer progress) throws Exception {
        if (release.size() <= 0) throw new SecurityException(vi ? "Dung lượng APK không hợp lệ." : "Invalid APK size.");
        HttpURLConnection connection = (HttpURLConnection) new URL(release.url()).openConnection();
        connection.setConnectTimeout(10000);
        connection.setReadTimeout(20000);
        MessageDigest hash = MessageDigest.getInstance("SHA-256");
        long total = 0;
        int lastPercent = -1;
        try {
            int code = connection.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK) throw new java.io.IOException("APK download HTTP " + code);
            try (var input = connection.getInputStream(); var output = new FileOutputStream(file)) {
                byte[] buffer = new byte[65536];
                for (int count; (count = input.read(buffer)) != -1;) {
                    if (!current.getAsBoolean()) throw new CancelledException();
                    total += count;
                    if (total > release.size()) {
                        throw new SecurityException(vi ? "Dung lượng APK không khớp." : "APK size mismatch.");
                    }
                    output.write(buffer, 0, count);
                    hash.update(buffer, 0, count);
                    int percent = (int) (100 * total / release.size());
                    if (percent != lastPercent) progress.accept(lastPercent = percent);
                }
            }
        } finally {
            connection.disconnect();
        }
        StringBuilder digest = new StringBuilder(64);
        for (byte value : hash.digest()) digest.append(String.format(java.util.Locale.ROOT, "%02x", value & 255));
        if (total != release.size() || !digest.toString().equals(release.sha256())) {
            throw new SecurityException(vi
                ? "Mã SHA-256 hoặc dung lượng APK không khớp."
                : "APK SHA-256 or size mismatch.");
        }
    }

    @SuppressWarnings("deprecation")
    private static void verify(Activity activity, File file, boolean vi) throws PackageManager.NameNotFoundException {
        var pm = activity.getPackageManager();
        int flags = Build.VERSION.SDK_INT >= 28 ? PackageManager.GET_SIGNING_CERTIFICATES : PackageManager.GET_SIGNATURES;
        PackageInfo installed = pm.getPackageInfo(activity.getPackageName(), flags);
        PackageInfo incoming = pm.getPackageArchiveInfo(file.getAbsolutePath(), flags);
        if (incoming == null || !installed.packageName.equals(incoming.packageName)) {
            throw new SecurityException(vi ? "APK không đúng tên gói đang cài." : "APK package name mismatch.");
        }
        long oldCode = Build.VERSION.SDK_INT >= 28 ? installed.getLongVersionCode() : installed.versionCode;
        long newCode = Build.VERSION.SDK_INT >= 28 ? incoming.getLongVersionCode() : incoming.versionCode;
        if (newCode < oldCode) {
            throw new SecurityException(vi ? "APK có mã phiên bản thấp hơn bản đang cài." : "APK version code is lower than installed.");
        }
        var oldSigners = Build.VERSION.SDK_INT >= 28
            ? installed.signingInfo == null ? null : installed.signingInfo.getApkContentsSigners() : installed.signatures;
        var newSigners = Build.VERSION.SDK_INT >= 28
            ? incoming.signingInfo == null ? null : incoming.signingInfo.getApkContentsSigners() : incoming.signatures;
        if (oldSigners == null || newSigners == null || oldSigners.length == 0
                || oldSigners.length != newSigners.length
                || !Arrays.asList(oldSigners).containsAll(Arrays.asList(newSigners))) {
            throw new SecurityException(vi ? "Chữ ký APK khác bản đang cài." : "APK signing certificate mismatch.");
        }
    }
}
