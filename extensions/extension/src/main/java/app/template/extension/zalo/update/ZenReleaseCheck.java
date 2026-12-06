package app.template.extension.zalo.update;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.View;

import app.template.extension.zalo.buglog.ZenLog;
import app.template.extension.zalo.settings.ZenPrefs;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Locale;
import java.util.function.BiConsumer;

/** Release discovery shared by the dock and the update page. */
public final class ZenReleaseCheck {
    public static final String EARLY_BETA = "zen_receive_beta";
    private static final String SOURCE = "https://api.github.com/repos/MrZen287/zensetting-patches/releases?per_page=30";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ArrayList<BiConsumer<Release, Boolean>> pending = new ArrayList<>();
    private static boolean running;
    private static long retryAfter;

    public static final class Release {
        private final String version;
        private final String notes;
        private final String url;
        private final String sha256;
        private final long size;

        Release(String version, String notes, String url, String sha256, long size) {
            this.version = version;
            this.notes = notes;
            this.url = url;
            this.sha256 = sha256;
            this.size = size;
        }

        public String version() { return version; }
        public String notes() { return notes; }
        public String url() { return url; }
        public String sha256() { return sha256; }
        public long size() { return size; }
    }

    private ZenReleaseCheck() {}

    // [Antigravity 2026-12-06] Ensure main-thread confinement for pending/running/retryAfter state
    public static void check(Context context, boolean manual, BiConsumer<Release, Boolean> callback) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            Context app = context.getApplicationContext();
            MAIN.post(() -> check(app, manual, callback));
            return;
        }
        Context app = context.getApplicationContext();
        var prefs = ZenPrefs.of(app);
        boolean beta = prefs.getBoolean(EARLY_BETA, false);
        Calendar now = Calendar.getInstance();
        String slot = now.get(Calendar.YEAR) + ":" + now.get(Calendar.DAY_OF_YEAR)
            + ":" + (now.get(Calendar.HOUR_OF_DAY) / 8) + ":" + beta;
        if (!manual && !running && (slot.equals(prefs.getString("zen_update_slot_v2", ""))
                || android.os.SystemClock.elapsedRealtime() < retryAfter)) {
            callback.accept(cached(app), true);
            return;
        }
        pending.add(callback);
        if (running) return;
        running = true;
        new Thread(() -> {
            Release result = null;
            boolean success = false;
            try {
                result = fetch(beta, app.getPackageName(), signingDigest(app));
                success = true;
            } catch (Exception ignored) {
                // A failed check keeps the previous verified result.
            }
            Release found = result;
            boolean checked = success;
            MAIN.post(() -> {
                running = false;
                var callbacks = new ArrayList<>(pending);
                pending.clear();
                if (prefs.getBoolean(EARLY_BETA, false) != beta) {
                    for (var listener : callbacks) check(app, true, listener);
                    return;
                }
                if (checked) {
                    var edit = prefs.edit().putString("zen_update_slot_v2", slot);
                    if (found == null) edit.remove("zen_update_candidate_v2");
                    else edit.putString("zen_update_candidate_v2", serialize(found, beta));
                    edit.apply();
                } else {
                    retryAfter = android.os.SystemClock.elapsedRealtime() + 300_000;
                }
                for (var listener : callbacks) listener.accept(checked ? found : cached(app), checked);
            });
        }, "Zen releases").start();
    }

    public static Release cached(Context context) {
        var prefs = ZenPrefs.of(context);
        try {
            JSONObject data = new JSONObject(prefs.getString("zen_update_candidate_v2", ""));
            if (data.getBoolean("beta") != prefs.getBoolean(EARLY_BETA, false)) return null;
            Version installed = Version.parse(ZenLog.bundleVersion());
            Version candidate = Version.parse(data.getString("version"));
            if (installed == null || candidate == null || installed.compareTo(candidate) >= 0) return null;
            return new Release(data.getString("version"), data.getString("notes"), data.getString("url"),
                data.getString("sha256"), data.getLong("size"));
        } catch (org.json.JSONException ignored) {
            return null;
        }
    }

    private static String serialize(Release release, boolean beta) {
        try {
            return new JSONObject().put("version", release.version()).put("notes", release.notes())
                .put("url", release.url()).put("sha256", release.sha256()).put("size", release.size())
                .put("beta", beta).toString();
        } catch (org.json.JSONException invalid) {
            throw new IllegalArgumentException(invalid);
        }
    }

    // [Antigravity 2026-12-06] Guard API 28+ signingInfo with legacy GET_SIGNATURES fallback
    @SuppressWarnings("deprecation")
    private static String signingDigest(Context context) throws Exception {
        int flags = android.os.Build.VERSION.SDK_INT >= 28
            ? android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES
            : android.content.pm.PackageManager.GET_SIGNATURES;
        var info = context.getPackageManager().getPackageInfo(context.getPackageName(), flags);
        var signers = android.os.Build.VERSION.SDK_INT >= 28
            ? (info.signingInfo == null ? null : info.signingInfo.getApkContentsSigners())
            : info.signatures;
        if (signers == null || signers.length == 0) return "";
        var digest = java.security.MessageDigest.getInstance("SHA-256");
        var hashes = new ArrayList<String>();
        for (var signer : signers) {
            var hash = new StringBuilder(64);
            for (byte value : digest.digest(signer.toByteArray())) {
                hash.append(String.format(Locale.ROOT, "%02x", value & 255));
            }
            hashes.add(hash.toString());
        }
        hashes.sort(String::compareTo);
        return String.join(",", hashes);
    }

    private static Release fetch(boolean beta, String packageName, String signers) throws Exception {
        Version newest = Version.parse(ZenLog.bundleVersion());
        if (newest == null) throw new IllegalStateException("Unknown installed Zen version");
        HttpURLConnection connection = (HttpURLConnection) new URL(SOURCE).openConnection();
        connection.setConnectTimeout(8000);
        connection.setReadTimeout(8000);
        connection.setRequestProperty("Accept", "application/vnd.github+json");
        // [Antigravity 2026-12-06] Validate HTTP 200 before parsing GitHub Releases payload
        int code = connection.getResponseCode();
        if (code != HttpURLConnection.HTTP_OK) {
            connection.disconnect();
            throw new java.io.IOException("GitHub releases HTTP " + code);
        }
        JSONArray releases;
        try (InputStream input = connection.getInputStream(); var output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            for (int n; (n = input.read(buffer)) != -1;) {
                if (output.size() + n > 2_000_000) throw new java.io.IOException("Release list too large");
                output.write(buffer, 0, n);
            }
            releases = new JSONArray(new String(output.toByteArray(), StandardCharsets.UTF_8));
        } finally {
            connection.disconnect();
        }
        Release result = null;
        for (int i = 0; i < releases.length(); i++) {
            JSONObject release = releases.getJSONObject(i);
            String tag = release.optString("tag_name");
            Version version = Version.parse(tag);
            if (version == null || version.compareTo(newest) <= 0 || release.optBoolean("draft")) continue;
            if (!beta && (release.optBoolean("prerelease") || version.isPrerelease())) continue;
            JSONArray assets = release.optJSONArray("assets");
            if (assets == null) continue;
            var options = new ArrayList<Release>();
            var labels = new ArrayList<String>();
            for (int j = 0; j < assets.length(); j++) {
                JSONObject asset = assets.getJSONObject(j);
                String name = asset.optString("name");
                String url = asset.optString("browser_download_url");
                String digest = asset.optString("digest").toLowerCase(Locale.ROOT);
                long size = asset.optLong("size");
                if (!name.toLowerCase(Locale.ROOT).endsWith(".apk") || size <= 0
                        || !digest.matches("sha256:[a-f0-9]{64}")
                        || !url.startsWith("https://github.com/MrZen287/zensetting-patches/releases/download/")) continue;
                options.add(new Release(tag, release.optString("body", ""), url, digest.substring(7), size));
                labels.add(asset.optString("label"));
            }
            int matching = ZenApkAsset.select(labels, packageName, signers);
            if (matching >= 0) {
                newest = version;
                result = options.get(matching);
            }
        }
        return result;
    }
}
