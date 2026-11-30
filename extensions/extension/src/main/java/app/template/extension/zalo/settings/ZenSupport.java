package app.template.extension.zalo.settings;

import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.view.View;
import android.widget.ImageView;
import android.widget.Toast;

final class ZenSupport {
    private static final String ACCOUNT = "35333333333";

    private ZenSupport() {}

    static void addRow(android.widget.LinearLayout list, Context context, boolean darkMode) {
        Bitmap qr;
        try (java.io.InputStream source = context.getAssets().open("zen_support_qr.png")) {
            qr = BitmapFactory.decodeStream(source);
        } catch (java.io.IOException unavailable) {
            return;
        }
        if (qr == null) return;
        View row = app.template.extension.zalo.ui.ZaloUi.row(context, "☕ Mời Zen một ly cà phê",
            null, true, darkMode, null);
        row.setOnClickListener(view -> show(context, qr));
        list.addView(row);
    }

    private static void show(Context context, Bitmap qr) {
        ImageView image = new ImageView(context);
        image.setImageBitmap(qr);
        image.setAdjustViewBounds(true);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        image.setMaxHeight((int) (context.getResources().getDisplayMetrics().heightPixels * 0.55f));
        image.setContentDescription("QR Techcombank. TRAN QUY TRONG. " + ACCOUNT);
        AlertDialog dialog = new AlertDialog.Builder(context)
            .setTitle("Mời Zen một ly cà phê")
            .setView(image)
            .setNeutralButton("Sao chép STK", null)
            .setNegativeButton("Đóng", null)
            .setPositiveButton("Chuyển khoản", null)
            .create();
        dialog.setOnShowListener(ignored -> {
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(view -> copyAccount(context));
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
                copyAccount(context);
                Intent bank = Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_LAUNCHER);
                bank.getSelector().setPackage("vn.com.techcombank.bb.app");
                try {
                    context.startActivity(bank);
                } catch (RuntimeException unavailable) {
                    Toast.makeText(context, "Mở app ngân hàng của bạn để quét QR hoặc dán số tài khoản.",
                        Toast.LENGTH_LONG).show();
                }
            });
        });
        dialog.show();
    }

    private static void copyAccount(Context context) {
        ClipboardManager clipboard = context.getSystemService(ClipboardManager.class);
        if (clipboard == null) return;
        clipboard.setPrimaryClip(ClipData.newPlainText("Techcombank", ACCOUNT));
        Toast.makeText(context, "Đã sao chép số tài khoản", Toast.LENGTH_SHORT).show();
    }
}
