package app.template.extension.zalo.update;

import android.content.Context;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import app.template.extension.zalo.settings.ZenPrefs;
import app.template.extension.zalo.ui.ZaloUi;

public final class ZenUpdatePanel {
    private ZenUpdatePanel() {}

    public static void addTo(LinearLayout list, Context context, boolean dark, boolean vi) {
        var prefs = ZenPrefs.of(context);
        TextView notes = ZaloUi.text(context, "", dark);
        notes.setTextColor(ZaloUi.secondaryText(dark));
        View check = ZaloUi.row(context, vi ? "Kiểm tra ngay" : "Check now",
            ZaloUi.zdsIcon(context, "info_circle", dark), false, dark, null);
        ZenReleaseCheck.Release[] candidate = {ZenReleaseCheck.cached(context)};
        boolean[] downloading = {false};
        int[] generation = {0};
        var progress = new android.widget.ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);
        progress.setVisibility(View.GONE);
        var download = ZaloUi.button(context, vi ? "Tải và cài đặt" : "Download and install", true, dark);
        download.setVisibility(candidate[0] == null ? View.GONE : View.VISIBLE);
        // [Antigravity 2026-12-06] Lock beta toggle while downloading, pass locale, and avoid clobbering newer generation UI
        View[] betaRowRef = {null};
        download.setOnClickListener(view -> {
            var activity = app.template.extension.zalo.shared.ZaloEnv.activityOf(context);
            var release = candidate[0];
            var cached = ZenReleaseCheck.cached(context);
            if (activity == null || downloading[0] || release == null || cached == null
                    || !release.sha256().equals(cached.sha256())) return;
            boolean beta = prefs.getBoolean(ZenReleaseCheck.EARLY_BETA, false);
            int request = generation[0];
            downloading[0] = true;
            download.setEnabled(false);
            check.setEnabled(false);
            setRowInteractive(betaRowRef[0], false);
            progress.setProgress(0);
            progress.setVisibility(View.VISIBLE);
            ZenApkUpdate.download(activity, release, vi,
                () -> prefs.getBoolean(ZenReleaseCheck.EARLY_BETA, false) == beta && generation[0] == request,
                value -> { if (generation[0] == request) progress.setProgress(value); }, message -> {
                downloading[0] = false;
                setRowInteractive(betaRowRef[0], true);
                if (generation[0] != request) {
                    download.setEnabled(candidate[0] != null);
                    return;
                }
                progress.setVisibility(View.GONE);
                download.setEnabled(candidate[0] != null);
                check.setEnabled(true);
                notes.setText(message);
            });
        });
        Runnable refresh = () -> {
            int request = ++generation[0];
            candidate[0] = null;
            progress.setVisibility(View.GONE);
            download.setEnabled(false);
            download.setVisibility(View.GONE);
            check.setEnabled(false);
            notes.setText(vi ? "Đang kiểm tra…" : "Checking…");
            ZenReleaseCheck.check(context, true, (release, success) -> {
                if (generation[0] != request) return;
                candidate[0] = release;
                download.setEnabled(release != null && !downloading[0]);
                download.setVisibility(release == null ? View.GONE : View.VISIBLE);
                check.setEnabled(true);
                if (release != null) notes.setText(release.version() + "\n\n" + release.notes());
                else if (success) notes.setText(vi ? "Chưa có APK mới" : "No newer APK");
                else notes.setText(vi ? "Chưa kiểm tra được cập nhật" : "Could not check for updates");
            });
        };
        betaRowRef[0] = ZaloUi.toggleRow(list, context, vi ? "Nhận beta sớm" : "Receive early betas", "star",
            prefs.getBoolean(ZenReleaseCheck.EARLY_BETA, false), dark, (button, enabled) -> {
                prefs.edit().putBoolean(ZenReleaseCheck.EARLY_BETA, enabled).apply();
                refresh.run();
            });
        list.addView(check);
        check.setOnClickListener(view -> refresh.run());
        list.addView(notes);
        list.addView(progress);
        list.addView(download);
        ZenReleaseCheck.Release current = ZenReleaseCheck.cached(context);
        if (current != null) notes.setText(current.version() + "\n\n" + current.notes());
    }

    private static void setRowInteractive(View row, boolean enabled) {
        if (row == null) return;
        row.setEnabled(enabled);
        row.setAlpha(enabled ? 1f : .45f);
        if (row instanceof android.view.ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) setRowInteractive(group.getChildAt(i), enabled);
        }
    }
}
