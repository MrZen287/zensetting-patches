package app.template.extension.zalo.media;

import android.app.Dialog;
import android.content.ContentValues;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PointF;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

import app.template.extension.zalo.buglog.Patch;
import app.template.extension.zalo.buglog.ZenLog;
import app.template.extension.zalo.ui.ZaloUi;

// [Antigravity 2026-12-06] Redesigned with ui-ux-pro-max (44-48dp touch targets, frosted glass surfaces,
// vector icons, live state feedback, single primary CTA) + Mosaic blur, Numbered pins, Line, Rotate 90, Clear.
/**
 * Zoomable photo annotation & privacy editor with pinch-to-zoom (1x-8x) & 2-finger pan.
 * Supports Pen, Highlighter, Mosaic (pixelate sensitive info), Numbered pins (1,2,3...),
 * Dimension line (Dim), Leader Callout, Arrow, Line, Revision Cloud, Rect, Oval, Text, Rotate 90, Clear.
 */
public final class ZenPhotoEditor {
    private ZenPhotoEditor() { }

    private static final String BUTTON_TAG = "zen_photo_draw_btn";
    private static final String TAG = "ZenPhotoEditor";
    private static final int MAX_DECODE_EDGE_PX = 2560;

    // Translucent dark surfaces requested for toolbars, side/bottom options, and input popup
    private static final int SURFACE_TRANSLUCENT_BLACK = 0xC40A0C12;
    private static final int SURFACE_POPUP_BLACK = 0xEC12151E;
    private static final int SURFACE_CARD = 0x99202532;
    private static final int SURFACE_PILL = 0xAA262B38;
    private static final int BORDER_SUBTLE = 0x33FFFFFF;
    private static final int ACCENT_BLUE = 0xFF0068FF;
    private static final int TEXT_PRIMARY = 0xFFF5F7FA;
    private static final int TEXT_SECONDARY = 0xFFB0B9CA;

    private static final class PhotoTarget {
        final Bitmap bitmap;
        final Object landingPageView;
        final Object landingPhotoView;
        final Object mediaItem;

        PhotoTarget(Bitmap bitmap, Object landingPageView, Object landingPhotoView, Object mediaItem) {
            this.bitmap = bitmap;
            this.landingPageView = landingPageView;
            this.landingPhotoView = landingPhotoView;
            this.mediaItem = mediaItem;
        }
    }

    /** Pure visible intersection area helper used to reject offscreen ViewPager neighbor pages. */
    public static int computeIntersectionArea(int leftA, int topA, int rightA, int bottomA,
            int leftB, int topB, int rightB, int bottomB) {
        int left = Math.max(leftA, leftB);
        int top = Math.max(topA, topB);
        int right = Math.min(rightA, rightB);
        int bottom = Math.min(bottomA, bottomB);
        if (right <= left || bottom <= top) return 0;
        long area = (long) (right - left) * (long) (bottom - top);
        return area > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) area;
    }

    /** Pure orientation angle + horizontal flip decision for EXIF orientation tags. */
    public static int exifRotationDegrees(int exifOrientation) {
        return switch (exifOrientation) {
            case ExifInterface.ORIENTATION_ROTATE_90, ExifInterface.ORIENTATION_TRANSPOSE -> 90;
            case ExifInterface.ORIENTATION_ROTATE_180 -> 180;
            case ExifInterface.ORIENTATION_ROTATE_270, ExifInterface.ORIENTATION_TRANSVERSE -> 270;
            default -> 0;
        };
    }

    public static boolean exifFlipHorizontal(int exifOrientation) {
        return exifOrientation == ExifInterface.ORIENTATION_FLIP_HORIZONTAL
            || exifOrientation == ExifInterface.ORIENTATION_FLIP_VERTICAL
            || exifOrientation == ExifInterface.ORIENTATION_TRANSPOSE
            || exifOrientation == ExifInterface.ORIENTATION_TRANSVERSE;
    }

    public static int exifScaleY(int exifOrientation) {
        return exifOrientation == ExifInterface.ORIENTATION_FLIP_VERTICAL ? -1 : 1;
    }

    public static int exifScaleX(int exifOrientation) {
        return exifFlipHorizontal(exifOrientation) && exifOrientation != ExifInterface.ORIENTATION_FLIP_VERTICAL
            ? -1 : 1;
    }

    /** True when the color/stroke options dock sits on the right rail instead of the bottom dock. */
    public static boolean useRightOptionsDock(int screenWidthDp) {
        return screenWidthDp >= 600;
    }

    private enum Tool {
        PEN, HIGHLIGHTER, MOSAIC, NUMBER, DIM, CALLOUT, ARROW, LINE, CLOUD, RECT, OVAL, TEXT, PAN
    }

    private static final int[] COLORS = {
        0xFFFF3B30, // Red
        0xFFFFCC00, // Yellow
        0xFF007AFF, // Blue
        0xFF34C759, // Green
        0xFFFFFFFF, // White
        0xFF1C1C1E  // Black
    };

    private static final float[] WIDTHS = { 6f, 14f, 26f };

    /** Attaches the frosted-glass Edit/Annotate pill to Zalo's photo preview (works on both screens). */
    public static void attach(View previewRoot) {
        if (!(previewRoot instanceof ViewGroup root)) return;
        if (root.findViewWithTag(BUTTON_TAG) != null) return;
        Context context = root.getContext();
        float density = context.getResources().getDisplayMetrics().density;

        LinearLayout button = new LinearLayout(context);
        button.setTag(BUTTON_TAG);
        button.setOrientation(LinearLayout.HORIZONTAL);
        button.setGravity(Gravity.CENTER_VERTICAL);
        button.setMinimumHeight(Math.round(44 * density));
        button.setPadding(Math.round(14 * density), Math.round(8 * density),
            Math.round(16 * density), Math.round(8 * density));

        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xD9141822);
        bg.setCornerRadius(22 * density);
        bg.setStroke(Math.max(1, Math.round(density)), 0x40FFFFFF);
        button.setBackground(bg);
        button.setElevation(8 * density);
        button.setContentDescription("Chỉnh và vẽ chú thích ảnh");

        ImageView icon = new ImageView(context);
        Drawable penIcon = ZaloUi.zdsIcon(context, "edit", true);
        if (penIcon != null) {
            penIcon = penIcon.mutate();
            penIcon.setTint(TEXT_PRIMARY);
            icon.setImageDrawable(penIcon);
        } else {
            icon.setImageDrawable(new ToolVectorIcon(Tool.PEN, TEXT_PRIMARY, density));
        }
        int iconSize = Math.round(18 * density);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(iconSize, iconSize);
        ilp.rightMargin = Math.round(7 * density);
        button.addView(icon, ilp);

        TextView label = new TextView(context);
        label.setText("Chỉnh & Vẽ");
        label.setTextColor(TEXT_PRIMARY);
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        label.setTypeface(Typeface.DEFAULT_BOLD);
        button.addView(label);

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP | Gravity.END);
        lp.topMargin = Math.round(52 * density);
        lp.rightMargin = Math.round(14 * density);
        root.addView(button, lp);

        button.setOnClickListener(v -> {
            PhotoTarget target = extractActivePhotoTarget(root);
            if (target == null || target.bitmap == null) {
                Toast.makeText(context, "Không lấy được ảnh để sửa", Toast.LENGTH_SHORT).show();
                return;
            }
            openEditor(context, target);
        });
    }

    private static PhotoTarget extractActivePhotoTarget(ViewGroup root) {
        Object landingPageView = null;
        Object activeItem = null;
        Object activePhotoView = null;

        Context context = root.getContext();
        int pagerId = context.getResources().getIdentifier("landing_page_pager", "id", context.getPackageName());
        View pager = pagerId != 0 ? root.findViewById(pagerId) : null;
        if (pager instanceof ViewGroup pagerGroup) {
            for (int i = 0; i < pagerGroup.getChildCount(); i++) {
                View child = pagerGroup.getChildAt(i);
                if (child.getClass().getName().endsWith(".LandingPhotoView")) {
                    try {
                        Object candidateOwner = child.getClass().getField("c").get(child);
                        if (candidateOwner != null) {
                            landingPageView = candidateOwner;
                            break;
                        }
                    } catch (ReflectiveOperationException | RuntimeException ignored) { }
                }
            }
        }

        if (landingPageView != null) {
            try {
                activeItem = landingPageView.getClass().getMethod("Y6").invoke(landingPageView);
                if (activeItem != null) {
                    activePhotoView = landingPageView.getClass()
                        .getMethod("W6", activeItem.getClass())
                        .invoke(landingPageView, activeItem);
                }
            } catch (ReflectiveOperationException | RuntimeException failure) {
                ZenLog.swallowedOnce(Patch.SAVE_MEDIA, TAG, "active MediaItem lookup failed", failure);
            }
        }

        Bitmap bitmap = null;
        if (activeItem != null) {
            String editedPath = readStringField(activeItem, "l");
            String origPath = invokeStringMethod(activeItem, "e0");
            bitmap = decodeOrientedBitmap(editedPath, MAX_DECODE_EDGE_PX);
            if (bitmap == null) bitmap = decodeOrientedBitmap(origPath, MAX_DECODE_EDGE_PX);
        }
        if (bitmap == null && activePhotoView instanceof ViewGroup activeGroup) {
            bitmap = extractFromLandingPhotoView(activePhotoView, activeGroup);
        }
        if (bitmap == null) {
            View scope = (pager instanceof ViewGroup) ? pager : root;
            ImageView visible = findMostVisibleImageView((ViewGroup) scope);
            bitmap = extractImageViewBitmap(visible);
        }
        return bitmap == null ? null : new PhotoTarget(bitmap, landingPageView, activePhotoView, activeItem);
    }

    private static Bitmap extractFromLandingPhotoView(Object photoViewObj, ViewGroup photoViewGroup) {
        try {
            Object k2d = photoViewObj.getClass().getField("a2").get(photoViewObj);
            if (k2d != null) {
                Object bmp = k2d.getClass().getField("c").get(k2d);
                if (bmp instanceof Bitmap raw && !raw.isRecycled()) {
                    return raw.copy(Bitmap.Config.ARGB_8888, false);
                }
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) { }
        return extractImageViewBitmap(findMostVisibleImageView(photoViewGroup));
    }

    private static Bitmap extractImageViewBitmap(ImageView iv) {
        if (iv == null) return null;
        Drawable d = iv.getDrawable();
        if (d instanceof BitmapDrawable bd && bd.getBitmap() != null && !bd.getBitmap().isRecycled()) {
            return bd.getBitmap().copy(Bitmap.Config.ARGB_8888, false);
        }
        if (iv.getWidth() > 0 && iv.getHeight() > 0) {
            Bitmap copy = Bitmap.createBitmap(iv.getWidth(), iv.getHeight(), Bitmap.Config.ARGB_8888);
            iv.draw(new Canvas(copy));
            return copy;
        }
        return null;
    }

    private static ImageView findMostVisibleImageView(ViewGroup root) {
        Rect rootRect = new Rect();
        if (!root.getGlobalVisibleRect(rootRect)) {
            return findLargestImageView(root, null);
        }
        return findMostVisibleRecursive(root, rootRect, null, new int[]{0});
    }

    private static ImageView findMostVisibleRecursive(View view, Rect rootRect, ImageView best, int[] bestArea) {
        if (view instanceof ImageView iv && iv.isShown() && iv.getDrawable() != null
                && iv.getWidth() > 100 && iv.getHeight() > 100) {
            Rect rect = new Rect();
            if (iv.getGlobalVisibleRect(rect)) {
                int area = computeIntersectionArea(
                    rect.left, rect.top, rect.right, rect.bottom,
                    rootRect.left, rootRect.top, rootRect.right, rootRect.bottom);
                if (area > bestArea[0]) {
                    bestArea[0] = area;
                    best = iv;
                }
            }
        }
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                best = findMostVisibleRecursive(group.getChildAt(i), rootRect, best, bestArea);
            }
        }
        return best;
    }

    private static ImageView findLargestImageView(View view, ImageView best) {
        if (view instanceof ImageView iv && iv.isShown() && iv.getDrawable() != null
                && iv.getWidth() > 100 && iv.getHeight() > 100) {
            int area = iv.getWidth() * iv.getHeight();
            int bestArea = best == null ? 0 : best.getWidth() * best.getHeight();
            if (area > bestArea) best = iv;
        }
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                best = findLargestImageView(group.getChildAt(i), best);
            }
        }
        return best;
    }

    private static Bitmap decodeOrientedBitmap(String path, int maxEdge) {
        if (path == null || path.isEmpty()) return null;
        File file = new File(path);
        if (!file.isFile() || !file.canRead()) return null;
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(path, bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;
            int sample = 1;
            int maxDim = Math.max(bounds.outWidth, bounds.outHeight);
            while (maxDim / sample > maxEdge) sample *= 2;
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sample;
            opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
            Bitmap raw = BitmapFactory.decodeFile(path, opts);
            if (raw == null) return null;

            int orientation = ExifInterface.ORIENTATION_NORMAL;
            try {
                orientation = new ExifInterface(path).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
            } catch (Exception ignored) { }
            int rot = exifRotationDegrees(orientation);
            int sx = exifScaleX(orientation);
            int sy = exifScaleY(orientation);
            if (rot == 0 && sx == 1 && sy == 1) {
                return raw.getConfig() == Bitmap.Config.ARGB_8888 ? raw : raw.copy(Bitmap.Config.ARGB_8888, false);
            }
            Matrix m = new Matrix();
            if (sx != 1 || sy != 1) m.postScale(sx, sy);
            if (rot != 0) m.postRotate(rot);
            Bitmap oriented = Bitmap.createBitmap(raw, 0, 0, raw.getWidth(), raw.getHeight(), m, true);
            if (oriented != raw) raw.recycle();
            return oriented;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static String readStringField(Object target, String name) {
        try {
            Object v = target.getClass().getField(name).get(target);
            return v instanceof String ? (String) v : "";
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return "";
        }
    }

    private static String invokeStringMethod(Object target, String name) {
        try {
            Object v = target.getClass().getMethod(name).invoke(target);
            return v instanceof String ? (String) v : "";
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return "";
        }
    }

    public static void openEditor(Context context, Bitmap source) {
        if (source == null) return;
        openEditor(context, new PhotoTarget(source, null, null, null));
    }

    private static void openEditor(Context context, PhotoTarget target) {
        Bitmap source = target.bitmap;
        Dialog dialog = new Dialog(context, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        float density = context.getResources().getDisplayMetrics().density;
        boolean foldWide = useRightOptionsDock(context.getResources().getConfiguration().screenWidthDp);

        FrameLayout container = new FrameLayout(context);
        container.setBackgroundColor(0xFF090B0F);

        ZoomDrawCanvas canvasView = new ZoomDrawCanvas(context, source);
        container.addView(canvasView, new FrameLayout.LayoutParams(-1, -1));

        // Floating HUD container padded cleanly by safe system/cutout/nav insets
        FrameLayout hud = new FrameLayout(context);
        container.addView(hud, new FrameLayout.LayoutParams(-1, -1));

        // --- Top translucent black bar (Close, Zoom, Undo, Redo, Rotate, Clear, Save, Hoàn thiện) ---
        LinearLayout topBar = new LinearLayout(context);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setBackground(translucentPanelDrawable(18, density));
        topBar.setElevation(8 * density);
        int topPadH = Math.round(10 * density);
        int topPadV = Math.round(6 * density);
        topBar.setPadding(topPadH, topPadV, topPadH, topPadV);

        TextView closeBtn = actionPill(context, "Đóng", SURFACE_PILL, TEXT_PRIMARY, false, density);
        closeBtn.setContentDescription("Đóng trình chỉnh ảnh");
        closeBtn.setOnClickListener(v -> dialog.dismiss());
        topBar.addView(closeBtn);

        TextView zoomBadge = actionPill(context, "1.0x", SURFACE_CARD, TEXT_SECONDARY, true, density);
        zoomBadge.setContentDescription("Đặt lại thu phóng 1x");
        LinearLayout.LayoutParams zlp = new LinearLayout.LayoutParams(-2, -2);
        zlp.leftMargin = Math.round(6 * density);
        topBar.addView(zoomBadge, zlp);
        zoomBadge.setOnClickListener(v -> canvasView.resetZoom());

        topBar.addView(new View(context), new LinearLayout.LayoutParams(0, 1, 1));

        TextView undoBtn = iconActionPill(context, "undo", "Hoàn tác", SURFACE_PILL, density);
        topBar.addView(undoBtn);
        undoBtn.setOnClickListener(v -> canvasView.undo());

        TextView redoBtn = iconActionPill(context, "redo", "Làm lại", SURFACE_PILL, density);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-2, -2);
        rlp.leftMargin = Math.round(5 * density);
        topBar.addView(redoBtn, rlp);
        redoBtn.setOnClickListener(v -> canvasView.redo());

        TextView rotateBtn = iconActionPill(context, "rotate", "Xoay 90°", SURFACE_PILL, density);
        LinearLayout.LayoutParams rotLp = new LinearLayout.LayoutParams(-2, -2);
        rotLp.leftMargin = Math.round(5 * density);
        topBar.addView(rotateBtn, rotLp);
        rotateBtn.setOnClickListener(v -> canvasView.rotate90());

        TextView clearBtn = iconActionPill(context, "clear", "Xóa hết nét vẽ", SURFACE_PILL, density);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-2, -2);
        clp.leftMargin = Math.round(5 * density);
        topBar.addView(clearBtn, clp);
        clearBtn.setOnClickListener(v -> {
            if (!canvasView.hasAnnotations()) return;
            showConfirmClearDialog(context, density, canvasView::clearAll);
        });

        TextView saveGalleryBtn = iconActionPill(context, "save", "Lưu vào thư viện", SURFACE_PILL, density);
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(-2, -2);
        glp.leftMargin = Math.round(5 * density);
        topBar.addView(saveGalleryBtn, glp);
        saveGalleryBtn.setOnClickListener(v -> {
            Bitmap rendered = canvasView.renderFinalBitmap();
            Uri savedUri = saveBitmapToGallery(context, rendered);
            rendered.recycle();
            Toast.makeText(context,
                savedUri != null ? "Đã lưu bản sao vào Pictures/ZenZalo" : "Không thể lưu ảnh",
                Toast.LENGTH_SHORT).show();
        });

        TextView doneBtn = actionPill(context, "Hoàn thiện", ACCENT_BLUE, Color.WHITE, false, density);
        doneBtn.setContentDescription("Hoàn thiện và sẵn sàng gửi");
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-2, -2);
        slp.leftMargin = Math.round(6 * density);
        topBar.addView(doneBtn, slp);
        doneBtn.setOnClickListener(v -> finishAndPrepareSend(context, dialog, target, canvasView));

        FrameLayout.LayoutParams topHudLp = new FrameLayout.LayoutParams(-1, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        topHudLp.setMargins(Math.round(10 * density), Math.round(8 * density), Math.round(10 * density), 0);
        hud.addView(topBar, topHudLp);

        Runnable syncTopState = () -> {
            boolean canUndo = canvasView.canUndo();
            boolean canRedo = canvasView.canRedo();
            undoBtn.setEnabled(canUndo);
            undoBtn.setAlpha(canUndo ? 1f : 0.35f);
            redoBtn.setEnabled(canRedo);
            redoBtn.setAlpha(canRedo ? 1f : 0.35f);
            clearBtn.setEnabled(canUndo);
            clearBtn.setAlpha(canUndo ? 1f : 0.35f);
            float z = canvasView.relativeZoom();
            String zoomText = String.format(Locale.US, "%.1fx", z);
            if (!android.text.TextUtils.equals(zoomBadge.getText(), zoomText)) zoomBadge.setText(zoomText);
            zoomBadge.setTextColor(Math.abs(z - 1f) > 0.05f ? ACCENT_BLUE : TEXT_SECONDARY);
        };
        canvasView.onStateChanged = syncTopState;
        syncTopState.run();

        Tool[] tools = Tool.values();
        String[] toolNames = {
            "Bút", "Dạ quang", "Làm mờ", "Đánh số", "Dim", "Ghi chú",
            "Mũi tên", "Thẳng", "Mây", "Khung", "Tròn", "Chữ", "Kéo/Zoom"
        };
        List<LinearLayout> toolCards = new ArrayList<>();
        List<View> colorDots = new ArrayList<>();
        List<LinearLayout> widthBtns = new ArrayList<>();

        Runnable refreshToolSelection = () -> {
            for (int j = 0; j < toolCards.size(); j++) {
                styleCardButton(toolCards.get(j), tools[j] == canvasView.currentTool, density);
            }
        };

        // --- Translucent black Tool Bar (pens, dim, circle/cloud/arrow/text, etc.) ---
        HorizontalScrollView toolScroll = new HorizontalScrollView(context);
        toolScroll.setHorizontalScrollBarEnabled(false);
        toolScroll.setBackground(translucentPanelDrawable(18, density));
        toolScroll.setElevation(8 * density);
        toolScroll.setPadding(Math.round(8 * density), Math.round(6 * density),
            Math.round(8 * density), Math.round(6 * density));

        LinearLayout toolRow = new LinearLayout(context);
        toolRow.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < tools.length; i++) {
            final int idx = i;
            LinearLayout tb = toolCard(context, tools[idx], toolNames[idx], i == 0, density);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-2, -2);
            if (i < tools.length - 1) tlp.rightMargin = Math.round(6 * density);
            tb.setOnClickListener(v -> {
                canvasView.currentTool = tools[idx];
                refreshToolSelection.run();
            });
            toolCards.add(tb);
            toolRow.addView(tb, tlp);
        }
        toolScroll.addView(toolRow);

        String[] widthLabels = { "Mảnh", "Vừa", "Đậm" };

        if (foldWide) {
            // Fold wide mode: tool bar docked at bottom-center; Color + Đậm/Nhạt dock on the RIGHT
            FrameLayout.LayoutParams toolHudLp = new FrameLayout.LayoutParams(
                -2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            int marginH = Math.round(12 * density);
            toolHudLp.setMargins(marginH, 0, Math.round(108 * density), Math.round(10 * density));
            hud.addView(toolScroll, toolHudLp);

            LinearLayout rightDock = new LinearLayout(context);
            rightDock.setOrientation(LinearLayout.VERTICAL);
            rightDock.setGravity(Gravity.CENTER_HORIZONTAL);
            rightDock.setBackground(translucentPanelDrawable(20, density));
            rightDock.setElevation(8 * density);
            int dockPad = Math.round(8 * density);
            rightDock.setPadding(dockPad, Math.round(10 * density), dockPad, Math.round(10 * density));

            for (int color : COLORS) {
                FrameLayout hitTarget = colorSwatch(context, color, color == canvasView.currentColor,
                    colorDots, canvasView, density);
                rightDock.addView(hitTarget, new LinearLayout.LayoutParams(
                    Math.round(44 * density), Math.round(38 * density)));
            }

            View divider = new View(context);
            divider.setBackgroundColor(BORDER_SUBTLE);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(Math.round(28 * density), Math.max(1, Math.round(density)));
            dlp.topMargin = Math.round(6 * density);
            dlp.bottomMargin = Math.round(8 * density);
            rightDock.addView(divider, dlp);

            for (int i = 0; i < WIDTHS.length; i++) {
                final int idx = i;
                LinearLayout wb = strokeWidthPill(context, widthLabels[i], i, i == 1, density);
                LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(-1, -2);
                if (i > 0) wlp.topMargin = Math.round(6 * density);
                wb.setOnClickListener(v -> {
                    canvasView.currentWidth = WIDTHS[idx];
                    for (int j = 0; j < widthBtns.size(); j++) styleCardButton(widthBtns.get(j), j == idx, density);
                });
                widthBtns.add(wb);
                rightDock.addView(wb, wlp);
            }

            ScrollView rightScroll = new ScrollView(context);
            rightScroll.setVerticalScrollBarEnabled(false);
            rightScroll.addView(rightDock);
            FrameLayout.LayoutParams rightLp = new FrameLayout.LayoutParams(-2, -2, Gravity.END | Gravity.CENTER_VERTICAL);
            rightLp.setMargins(0, Math.round(64 * density), Math.round(10 * density), Math.round(64 * density));
            hud.addView(rightScroll, rightLp);
        } else {
            // Outer screen mode: Bottom stack = Tool strip above + Color & Đậm/Nhạt bar below
            LinearLayout bottomStack = new LinearLayout(context);
            bottomStack.setOrientation(LinearLayout.VERTICAL);

            LinearLayout.LayoutParams toolRowLp = new LinearLayout.LayoutParams(-1, -2);
            bottomStack.addView(toolScroll, toolRowLp);

            LinearLayout styleBar = new LinearLayout(context);
            styleBar.setOrientation(LinearLayout.HORIZONTAL);
            styleBar.setGravity(Gravity.CENTER_VERTICAL);
            styleBar.setBackground(translucentPanelDrawable(18, density));
            styleBar.setElevation(8 * density);
            styleBar.setPadding(Math.round(8 * density), Math.round(5 * density),
                Math.round(8 * density), Math.round(5 * density));

            for (int color : COLORS) {
                FrameLayout hitTarget = colorSwatch(context, color, color == canvasView.currentColor,
                    colorDots, canvasView, density);
                styleBar.addView(hitTarget, new LinearLayout.LayoutParams(
                    Math.round(34 * density), Math.round(40 * density)));
            }
            styleBar.addView(new View(context), new LinearLayout.LayoutParams(0, 1, 1));
            for (int i = 0; i < WIDTHS.length; i++) {
                final int idx = i;
                LinearLayout wb = strokeWidthPill(context, widthLabels[i], i, i == 1, density);
                LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(-2, -2);
                wlp.leftMargin = Math.round(4 * density);
                wb.setOnClickListener(v -> {
                    canvasView.currentWidth = WIDTHS[idx];
                    for (int j = 0; j < widthBtns.size(); j++) styleCardButton(widthBtns.get(j), j == idx, density);
                });
                widthBtns.add(wb);
                styleBar.addView(wb, wlp);
            }
            LinearLayout.LayoutParams styleLp = new LinearLayout.LayoutParams(-1, -2);
            styleLp.topMargin = Math.round(6 * density);
            bottomStack.addView(styleBar, styleLp);

            FrameLayout.LayoutParams stackLp = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
            stackLp.setMargins(Math.round(8 * density), 0, Math.round(8 * density), Math.round(10 * density));
            hud.addView(bottomStack, stackLp);
        }

        dialog.setOnDismissListener(d -> canvasView.recycleSource());
        dialog.setContentView(container);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(0xFF090B0F));
            window.setWindowAnimations(0);
            window.clearFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS
                | WindowManager.LayoutParams.FLAG_TRANSLUCENT_NAVIGATION);
            window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN
                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                | WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
            window.setStatusBarColor(Color.TRANSPARENT);
            window.setNavigationBarColor(Color.TRANSPARENT);
            if (Build.VERSION.SDK_INT >= 28) {
                WindowManager.LayoutParams attrs = window.getAttributes();
                attrs.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
                window.setAttributes(attrs);
            }
            if (Build.VERSION.SDK_INT >= 30) {
                window.setDecorFitsSystemWindows(false);
                WindowInsetsController controller = window.getInsetsController();
                if (controller != null) {
                    controller.hide(WindowInsets.Type.statusBars());
                    controller.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                }
                container.setOnApplyWindowInsetsListener((view, insets) -> {
                    android.graphics.Insets sys = insets.getInsets(
                        WindowInsets.Type.statusBars()
                        | WindowInsets.Type.navigationBars()
                        | WindowInsets.Type.displayCutout());
                    android.graphics.Insets ignored = insets.getInsetsIgnoringVisibility(
                        WindowInsets.Type.navigationBars() | WindowInsets.Type.displayCutout());
                    int top = Math.max(sys.top, ignored.top);
                    int left = Math.max(sys.left, ignored.left);
                    int right = Math.max(sys.right, ignored.right);
                    int bottom = Math.max(sys.bottom, ignored.bottom);
                    if (hud.getPaddingLeft() != left || hud.getPaddingTop() != top
                            || hud.getPaddingRight() != right || hud.getPaddingBottom() != bottom) {
                        hud.setPadding(left, top, right, bottom);
                    }
                    return WindowInsets.CONSUMED;
                });
            } else {
                window.getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
                container.setOnApplyWindowInsetsListener((view, insets) -> {
                    int left = insets.getSystemWindowInsetLeft();
                    int top = insets.getSystemWindowInsetTop();
                    int right = insets.getSystemWindowInsetRight();
                    int bottom = insets.getSystemWindowInsetBottom();
                    if (hud.getPaddingLeft() != left || hud.getPaddingTop() != top
                            || hud.getPaddingRight() != right || hud.getPaddingBottom() != bottom) {
                        hud.setPadding(left, top, right, bottom);
                    }
                    return insets.consumeSystemWindowInsets();
                });
            }
            window.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT);
        }
        dialog.show();
    }

    private static GradientDrawable translucentPanelDrawable(int radiusDp, float density) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(SURFACE_TRANSLUCENT_BLACK);
        bg.setCornerRadius(radiusDp * density);
        bg.setStroke(Math.max(1, Math.round(density)), BORDER_SUBTLE);
        return bg;
    }

    private static void finishAndPrepareSend(Context context, Dialog dialog, PhotoTarget target, ZoomDrawCanvas canvasView) {
        Bitmap rendered = canvasView.renderFinalBitmap();
        if (target.landingPageView != null && target.mediaItem != null) {
            File editFile = saveBitmapToCache(context, rendered);
            if (editFile != null && applyEditedPhotoToZalo(target.landingPageView, target.landingPhotoView,
                    target.mediaItem, editFile.getAbsolutePath(), rendered)) {
                Toast.makeText(context, "Đã hoàn thiện — nhấn Gửi để gửi ngay", Toast.LENGTH_SHORT).show();
                dialog.dismiss();
                return;
            }
        }
        Uri savedUri = saveBitmapToGallery(context, rendered);
        rendered.recycle();
        if (savedUri != null) {
            Toast.makeText(context, "Đã lưu ảnh vào Pictures/ZenZalo", Toast.LENGTH_LONG).show();
            dialog.dismiss();
        } else {
            Toast.makeText(context, "Không thể lưu ảnh", Toast.LENGTH_SHORT).show();
        }
    }

    private static File saveBitmapToCache(Context context, Bitmap bitmap) {
        try {
            File dir = new File(context.getCacheDir(), "zen_edits");
            if (!dir.exists() && !dir.mkdirs()) return null;
            File out = new File(dir, "zen_" + System.currentTimeMillis() + ".jpg");
            try (FileOutputStream fos = new FileOutputStream(out)) {
                if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 95, fos)) return null;
            }
            return out;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static boolean applyEditedPhotoToZalo(Object landingPageView, Object landingPhotoView,
            Object mediaItem, String editedPath, Bitmap rendered) {
        try {
            ClassLoader loader = landingPageView.getClass().getClassLoader();
            Class<?> itemCls = mediaItem.getClass();
            itemCls.getField("d").set(mediaItem, editedPath);
            itemCls.getField("l").set(mediaItem, editedPath);
            itemCls.getField("y").setInt(mediaItem, rendered.getWidth());
            itemCls.getField("z").setInt(mediaItem, rendered.getHeight());
            itemCls.getField("k").setBoolean(mediaItem, true);

            Class<?> decorCls = Class.forName("com.zing.zalo.data.mediapicker.model.MediaItem$RestoreDecorData", false, loader);
            itemCls.getField("A").set(mediaItem, decorCls.getConstructor().newInstance());

            if (landingPhotoView != null) {
                landingPhotoView.getClass().getMethod("h").invoke(landingPhotoView);
                try {
                    Field p1Field = landingPhotoView.getClass().getField("p1");
                    if (!p1Field.getBoolean(landingPhotoView)) {
                        try {
                            landingPhotoView.getClass().getMethod("k").invoke(landingPhotoView);
                            landingPhotoView.getClass().getField("n").set(landingPhotoView, null);
                        } catch (ReflectiveOperationException ignored) { }
                        try {
                            Field fField = landingPhotoView.getClass().getField("f");
                            Object decorView = fField.get(landingPhotoView);
                            if (decorView instanceof View v) {
                                try {
                                    decorView.getClass().getMethod("C").invoke(decorView);
                                    decorView.getClass().getMethod("s").invoke(decorView);
                                    decorView.getClass().getMethod("h").invoke(decorView);
                                } catch (ReflectiveOperationException ignored) { }
                                v.setVisibility(View.GONE);
                            }
                        } catch (ReflectiveOperationException ignored) { }
                        p1Field.setBoolean(landingPhotoView, true);
                    }
                } catch (ReflectiveOperationException ignored) { }

                Class<?> figCls = Class.forName("fig", false, loader);
                Object figDefault = figCls.getField("DEFAULT").get(null);
                Class<?> k2dCls = Class.forName("k2d", false, loader);
                Object info = k2dCls.getConstructor(Bitmap.class, figCls).newInstance(rendered, figDefault);
                landingPhotoView.getClass().getMethod("setPhotoViewImageInfo", k2dCls).invoke(landingPhotoView, info);
                landingPhotoView.getClass().getMethod("A", int.class).invoke(landingPhotoView, 0);
            }

            boolean alreadySelected = itemCls.getField("j").getBoolean(mediaItem);
            if (!alreadySelected) {
                landingPageView.getClass().getMethod("n7").invoke(landingPageView);
            }
            try {
                Method q6 = landingPageView.getClass().getDeclaredMethod(
                    "Q6", landingPageView.getClass(), itemCls, Bitmap.class);
                q6.setAccessible(true);
                q6.invoke(null, landingPageView, mediaItem, rendered);
            } catch (ReflectiveOperationException ignored) { }
            return true;
        } catch (Throwable failure) {
            ZenLog.swallowedOnce(Patch.SAVE_MEDIA, TAG, "applyEditedPhotoToZalo failed", failure);
            return false;
        }
    }

    private static void showConfirmClearDialog(Context context, float density, Runnable onConfirm) {
        Dialog d = new Dialog(context);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(translucentPopupDrawable(18, density));
        int p = Math.round(16 * density);
        card.setPadding(p, p, p, p);

        TextView msg = new TextView(context);
        msg.setText("Xóa toàn bộ nét vẽ hiện tại?");
        msg.setTextColor(TEXT_PRIMARY);
        msg.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        card.addView(msg);

        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.END);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
        rlp.topMargin = Math.round(14 * density);

        TextView cancel = actionPill(context, "Hủy", SURFACE_PILL, TEXT_SECONDARY, false, density);
        cancel.setOnClickListener(v -> d.dismiss());
        row.addView(cancel);

        TextView ok = actionPill(context, "Xóa hết", 0xFFD9383A, Color.WHITE, false, density);
        LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(-2, -2);
        olp.leftMargin = Math.round(8 * density);
        ok.setOnClickListener(v -> {
            d.dismiss();
            onConfirm.run();
        });
        row.addView(ok, olp);
        card.addView(row, rlp);

        d.setContentView(card);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            int width = Math.min(context.getResources().getDisplayMetrics().widthPixels - Math.round(48 * density),
                Math.round(340 * density));
            w.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        d.show();
    }

    private static GradientDrawable translucentPopupDrawable(int radiusDp, float density) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(SURFACE_POPUP_BLACK);
        bg.setCornerRadius(radiusDp * density);
        bg.setStroke(Math.max(1, Math.round(density)), 0x38FFFFFF);
        return bg;
    }

    private static FrameLayout colorSwatch(Context context, int color, boolean selected,
            List<View> dots, ZoomDrawCanvas canvasView, float density) {
        FrameLayout hit = new FrameLayout(context);
        hit.setContentDescription("Chọn màu");
        View dot = new View(context);
        int size = Math.round(24 * density);
        FrameLayout.LayoutParams dlp = new FrameLayout.LayoutParams(size, size, Gravity.CENTER);
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(color);
        circle.setStroke(Math.round((selected ? 3f : 1.5f) * density), selected ? ACCENT_BLUE : 0x55FFFFFF);
        dot.setBackground(circle);
        hit.addView(dot, dlp);
        dots.add(dot);
        hit.setOnClickListener(v -> {
            canvasView.currentColor = color;
            for (int i = 0; i < dots.size(); i++) {
                GradientDrawable gd = (GradientDrawable) dots.get(i).getBackground();
                boolean active = COLORS[i] == color;
                gd.setStroke(Math.round((active ? 3f : 1.5f) * density), active ? ACCENT_BLUE : 0x55FFFFFF);
            }
        });
        return hit;
    }

    private static LinearLayout toolCard(Context context, Tool tool, String label, boolean selected, float density) {
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER);
        card.setMinimumHeight(Math.round(44 * density));
        card.setPadding(Math.round(10 * density), Math.round(8 * density),
            Math.round(10 * density), Math.round(8 * density));
        card.setContentDescription(label);
        styleCardButton(card, selected, density);

        ImageView icon = new ImageView(context);
        icon.setImageDrawable(new ToolVectorIcon(tool, TEXT_PRIMARY, density));
        int iconSize = Math.round(16 * density);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(iconSize, iconSize);
        ilp.rightMargin = Math.round(6 * density);
        card.addView(icon, ilp);

        TextView tv = new TextView(context);
        tv.setText(label);
        tv.setTextColor(TEXT_PRIMARY);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setSingleLine();
        card.addView(tv);
        return card;
    }

    private static LinearLayout strokeWidthPill(Context context, String label, int level, boolean selected, float density) {
        LinearLayout pill = new LinearLayout(context);
        pill.setOrientation(LinearLayout.HORIZONTAL);
        pill.setGravity(Gravity.CENTER);
        pill.setMinimumHeight(Math.round(44 * density));
        pill.setPadding(Math.round(8 * density), Math.round(6 * density),
            Math.round(8 * density), Math.round(6 * density));
        pill.setContentDescription("Cỡ nét " + label);
        styleCardButton(pill, selected, density);

        View dot = new View(context);
        int dotPx = Math.round((4 + level * 3) * density);
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(TEXT_PRIMARY);
        dot.setBackground(d);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(dotPx, dotPx);
        dlp.rightMargin = Math.round(5 * density);
        pill.addView(dot, dlp);

        TextView tv = new TextView(context);
        tv.setText(label);
        tv.setTextColor(TEXT_PRIMARY);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        pill.addView(tv);
        return pill;
    }

    private static void styleCardButton(View card, boolean selected, float density) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(selected ? ACCENT_BLUE : SURFACE_CARD);
        bg.setCornerRadius(12 * density);
        bg.setStroke(Math.max(1, Math.round(density)), selected ? 0x66FFFFFF : BORDER_SUBTLE);
        card.setBackground(bg);
    }

    private static TextView actionPill(Context context, String label, int bgColor, int textColor,
            boolean outlined, float density) {
        TextView btn = new TextView(context);
        btn.setText(label);
        btn.setTextColor(textColor);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        btn.setTypeface(Typeface.DEFAULT_BOLD);
        btn.setGravity(Gravity.CENTER);
        btn.setMinimumHeight(Math.round(44 * density));
        btn.setPadding(Math.round(14 * density), Math.round(8 * density),
            Math.round(14 * density), Math.round(8 * density));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(bgColor);
        bg.setCornerRadius(14 * density);
        if (outlined) bg.setStroke(Math.max(1, Math.round(density)), BORDER_SUBTLE);
        btn.setBackground(bg);
        return btn;
    }

    private static TextView iconActionPill(Context context, String action, String desc, int bgColor, float density) {
        TextView btn = new TextView(context);
        btn.setGravity(Gravity.CENTER);
        btn.setMinimumWidth(Math.round(44 * density));
        btn.setMinimumHeight(Math.round(44 * density));
        btn.setPadding(Math.round(10 * density), Math.round(8 * density),
            Math.round(10 * density), Math.round(8 * density));
        btn.setContentDescription(desc);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(bgColor);
        bg.setCornerRadius(14 * density);
        bg.setStroke(Math.max(1, Math.round(density)), BORDER_SUBTLE);
        btn.setBackground(bg);
        btn.setTextColor(TEXT_PRIMARY);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        btn.setTypeface(Typeface.DEFAULT_BOLD);
        switch (action) {
            case "rotate" -> btn.setText("↻90°");
            case "undo" -> btn.setText("↶");
            case "redo" -> btn.setText("↷");
            case "clear" -> btn.setText("✕");
            case "save" -> btn.setText("⬇");
            default -> btn.setText(desc);
        }
        if (!"rotate".equals(action)) btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        return btn;
    }

    private static Uri saveBitmapToGallery(Context context, Bitmap bitmap) {
        String name = "ZenEdit_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date()) + ".jpg";
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                ContentValues values = new ContentValues();
                values.put(MediaStore.Images.Media.DISPLAY_NAME, name);
                values.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
                values.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/ZenZalo");
                Uri uri = context.getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
                if (uri == null) return null;
                try (OutputStream out = context.getContentResolver().openOutputStream(uri)) {
                    if (out == null || !bitmap.compress(Bitmap.CompressFormat.JPEG, 95, out)) return null;
                }
                return uri;
            }
            File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "ZenZalo");
            if (!dir.exists() && !dir.mkdirs()) return null;
            File outFile = new File(dir, name);
            try (FileOutputStream out = new FileOutputStream(outFile)) {
                if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 95, out)) return null;
            }
            return Uri.fromFile(outFile);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static final class ToolVectorIcon extends Drawable {
        private final Tool tool;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float density;

        ToolVectorIcon(Tool tool, int color, float density) {
            this.tool = tool;
            this.density = density;
            paint.setColor(color);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1.7f * density);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
        }

        @Override public void draw(Canvas canvas) {
            Rect b = getBounds();
            float l = b.left + 2f * density, t = b.top + 2f * density;
            float r = b.right - 2f * density, bt = b.bottom - 2f * density;
            float cx = b.exactCenterX(), cy = b.exactCenterY();
            switch (tool) {
                case PEN -> {
                    canvas.drawLine(l, bt, r - 2f * density, t + 2f * density, paint);
                    canvas.drawLine(l, bt, l + 3f * density, bt - 1f * density, paint);
                }
                case HIGHLIGHTER -> {
                    paint.setStrokeWidth(3.4f * density);
                    canvas.drawLine(l + 1f * density, cy + 2f * density, r - 1f * density, cy - 2f * density, paint);
                    paint.setStrokeWidth(1.7f * density);
                }
                case MOSAIC -> {
                    float step = (r - l) / 2f;
                    paint.setStyle(Paint.Style.FILL);
                    canvas.drawRect(l, t, l + step - 1f, t + step - 1f, paint);
                    canvas.drawRect(l + step + 1f, t + step + 1f, r, bt, paint);
                    paint.setStyle(Paint.Style.STROKE);
                    canvas.drawRect(l, t, r, bt, paint);
                }
                case NUMBER -> {
                    canvas.drawCircle(cx, cy, (r - l) * 0.45f, paint);
                    canvas.drawLine(cx, cy - 2.5f * density, cx, cy + 2.5f * density, paint);
                }
                case DIM -> {
                    canvas.drawLine(l, cy, r, cy, paint);
                    canvas.drawLine(l, t + 2f * density, l, bt - 2f * density, paint);
                    canvas.drawLine(r, t + 2f * density, r, bt - 2f * density, paint);
                }
                case CALLOUT -> {
                    canvas.drawLine(l, bt, cx, t + 2f * density, paint);
                    canvas.drawLine(cx, t + 2f * density, r, t + 2f * density, paint);
                }
                case ARROW -> {
                    canvas.drawLine(l, bt, r, t, paint);
                    canvas.drawLine(r, t, r - 4f * density, t, paint);
                    canvas.drawLine(r, t, r, t + 4f * density, paint);
                }
                case LINE -> canvas.drawLine(l, bt, r, t, paint);
                case CLOUD -> {
                    canvas.drawCircle(cx - 2.5f * density, cy, 3.2f * density, paint);
                    canvas.drawCircle(cx + 2.5f * density, cy, 3.2f * density, paint);
                }
                case RECT -> canvas.drawRect(l, t + 1f * density, r, bt - 1f * density, paint);
                case OVAL -> canvas.drawOval(new RectF(l, t + 1f * density, r, bt - 1f * density), paint);
                case TEXT -> {
                    canvas.drawLine(l + 1f * density, t + 1f * density, r - 1f * density, t + 1f * density, paint);
                    canvas.drawLine(cx, t + 1f * density, cx, bt, paint);
                }
                case PAN -> {
                    canvas.drawLine(cx, t, cx, bt, paint);
                    canvas.drawLine(l, cy, r, cy, paint);
                }
            }
        }

        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
        @Override public void setColorFilter(android.graphics.ColorFilter cf) { paint.setColorFilter(cf); }
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }

    private static final class ZoomDrawCanvas extends View {
        private static final float MIN_SCALE = 1f;
        private static final float MAX_SCALE = 8f;

        private Bitmap source;
        private final Matrix imageMatrix = new Matrix();
        private final Matrix inverseMatrix = new Matrix();
        private final float[] matrixValues = new float[9];
        private final ScaleGestureDetector scaleDetector;

        Tool currentTool = Tool.PEN;
        int currentColor = COLORS[0];
        float currentWidth = WIDTHS[1];
        Runnable onStateChanged;

        private final List<Annotation> annotations = new ArrayList<>();
        private final List<Annotation> redoStack = new ArrayList<>();
        private Annotation active;
        private final Rect bitmapBounds = new Rect();
        private final Paint bitmapPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
        private final RectF mappedBounds = new RectF();
        private float baseScale = 1f;

        private boolean multiTouchPan;
        private float lastPanX, lastPanY;
        private float lastImgX, lastImgY;

        ZoomDrawCanvas(Context context, Bitmap source) {
            super(context);
            this.source = source;
            this.scaleDetector = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                @Override public boolean onScale(ScaleGestureDetector detector) {
                    float factor = detector.getScaleFactor();
                    float currentScale = currentScale();
                    float target = Math.max(baseScale * MIN_SCALE, Math.min(baseScale * MAX_SCALE, currentScale * factor));
                    float applied = target / Math.max(0.0001f, currentScale);
                    imageMatrix.postScale(applied, applied, detector.getFocusX(), detector.getFocusY());
                    constrainMatrix();
                    invalidate();
                    notifyStateChanged();
                    return true;
                }
            });
        }

        @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            if (w <= 0 || h <= 0 || source == null || source.isRecycled()) return;
            if (oldw <= 0 || oldh <= 0) {
                resetZoom();
                return;
            }
            PointF center = toImagePoint(oldw / 2f, oldh / 2f);
            fitImage(center.x, center.y, relativeZoom());
        }

        void resetZoom() {
            if (source == null || source.isRecycled()) return;
            fitImage(source.getWidth() / 2f, source.getHeight() / 2f, 1f);
        }

        private void fitImage(float centerX, float centerY, float zoom) {
            int w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            bitmapBounds.set(0, 0, source.getWidth(), source.getHeight());
            baseScale = Math.min(w / (float) bitmapBounds.width(), h / (float) bitmapBounds.height());
            float scale = baseScale * zoom;
            imageMatrix.setScale(scale, scale);
            imageMatrix.postTranslate(w / 2f - centerX * scale, h / 2f - centerY * scale);
            constrainMatrix();
            invalidate();
            notifyStateChanged();
        }

        float relativeZoom() {
            if (baseScale <= 0.0001f) return 1f;
            return Math.max(1f, currentScale() / baseScale);
        }

        boolean canUndo() { return !annotations.isEmpty(); }
        boolean canRedo() { return !redoStack.isEmpty(); }
        boolean hasAnnotations() { return !annotations.isEmpty(); }

        void undo() {
            if (annotations.isEmpty()) return;
            redoStack.add(annotations.remove(annotations.size() - 1));
            invalidate();
            notifyStateChanged();
        }

        void redo() {
            if (redoStack.isEmpty()) return;
            annotations.add(redoStack.remove(redoStack.size() - 1));
            invalidate();
            notifyStateChanged();
        }

        void clearAll() {
            annotations.clear();
            redoStack.clear();
            invalidate();
            notifyStateChanged();
        }

        void rotate90() {
            if (source == null || source.isRecycled()) return;
            // Bake current annotations before rotating so existing markups rotate cleanly with the photo
            Bitmap baked = renderFinalBitmap();
            Matrix rot = new Matrix();
            rot.postRotate(90f);
            Bitmap rotated = Bitmap.createBitmap(baked, 0, 0, baked.getWidth(), baked.getHeight(), rot, true);
            baked.recycle();
            if (source != rotated && !source.isRecycled()) source.recycle();
            source = rotated;
            annotations.clear();
            redoStack.clear();
            resetZoom();
        }

        void recycleSource() {
            if (source != null && !source.isRecycled()) source.recycle();
        }

        private void notifyStateChanged() {
            if (onStateChanged != null) onStateChanged.run();
        }

        Bitmap renderFinalBitmap() {
            Bitmap out = source.copy(Bitmap.Config.ARGB_8888, true);
            Canvas c = new Canvas(out);
            for (Annotation a : annotations) a.draw(c, source);
            return out;
        }

        private int nextPinNumber() {
            int count = 0;
            for (Annotation a : annotations) {
                if (a.tool == Tool.NUMBER) count++;
            }
            return count + 1;
        }

        private float currentScale() {
            imageMatrix.getValues(matrixValues);
            return matrixValues[Matrix.MSCALE_X];
        }

        private void constrainMatrix() {
            RectF bounds = mappedBounds;
            bounds.set(bitmapBounds);
            imageMatrix.mapRect(bounds);
            float dx = 0f, dy = 0f;
            if (bounds.width() <= getWidth()) dx = (getWidth() - bounds.width()) / 2f - bounds.left;
            else if (bounds.left > 0) dx = -bounds.left;
            else if (bounds.right < getWidth()) dx = getWidth() - bounds.right;
            if (bounds.height() <= getHeight()) dy = (getHeight() - bounds.height()) / 2f - bounds.top;
            else if (bounds.top > 0) dy = -bounds.top;
            else if (bounds.bottom < getHeight()) dy = getHeight() - bounds.bottom;
            imageMatrix.postTranslate(dx, dy);
        }

        private PointF toImagePoint(float vx, float vy) {
            imageMatrix.invert(inverseMatrix);
            float[] pts = { vx, vy };
            inverseMatrix.mapPoints(pts);
            return new PointF(pts[0], pts[1]);
        }

        @Override public boolean onTouchEvent(MotionEvent event) {
            scaleDetector.onTouchEvent(event);
            int action = event.getActionMasked();
            int pointers = event.getPointerCount();

            if (pointers >= 2 || currentTool == Tool.PAN) {
                if (active != null) active = null;
                if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN
                        || action == MotionEvent.ACTION_POINTER_UP) {
                    multiTouchPan = true;
                    lastPanX = scaleDetector.getFocusX();
                    lastPanY = scaleDetector.getFocusY();
                } else if (action == MotionEvent.ACTION_MOVE && multiTouchPan) {
                    float fx = scaleDetector.getFocusX(), fy = scaleDetector.getFocusY();
                    if (!scaleDetector.isInProgress()) {
                        imageMatrix.postTranslate(fx - lastPanX, fy - lastPanY);
                        constrainMatrix();
                        invalidate();
                    }
                    lastPanX = fx;
                    lastPanY = fy;
                } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                    multiTouchPan = false;
                }
                return true;
            }

            if (multiTouchPan) {
                if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) multiTouchPan = false;
                return true;
            }

            PointF pt = toImagePoint(event.getX(), event.getY());
            float imgStroke = currentWidth / Math.max(0.2f, currentScale());
            switch (action) {
                case MotionEvent.ACTION_DOWN:
                    if (currentTool == Tool.TEXT) {
                        promptText(pt.x, pt.y, imgStroke);
                        return true;
                    }
                    if (currentTool == Tool.NUMBER) {
                        annotations.add(Annotation.number(currentColor, imgStroke, pt.x, pt.y, nextPinNumber()));
                        redoStack.clear();
                        invalidate();
                        notifyStateChanged();
                        return true;
                    }
                    lastImgX = pt.x;
                    lastImgY = pt.y;
                    active = Annotation.start(currentTool, currentColor, imgStroke, pt.x, pt.y);
                    invalidate();
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (active != null) {
                        active.move(pt.x, pt.y, lastImgX, lastImgY);
                        lastImgX = pt.x;
                        lastImgY = pt.y;
                        invalidate();
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                    if (active != null) {
                        Annotation finished = active;
                        active = null;
                        double dist = Math.hypot(finished.endX - finished.startX, finished.endY - finished.startY);
                        if (finished.tool == Tool.DIM && dist > 8) {
                            promptDimension(finished);
                        } else if (finished.tool == Tool.CALLOUT && dist > 8) {
                            promptCallout(finished);
                        } else {
                            annotations.add(finished);
                            redoStack.clear();
                            notifyStateChanged();
                        }
                        invalidate();
                    }
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    active = null;
                    invalidate();
                    return true;
                default:
                    return true;
            }
        }

        private void promptText(float x, float y, float stroke) {
            showAnnotationInputDialog("Nhập chữ chú thích...", null, "Thêm", txt -> {
                if (!txt.isEmpty()) {
                    annotations.add(Annotation.text(currentColor, stroke, x, y, txt));
                    redoStack.clear();
                    invalidate();
                    notifyStateChanged();
                }
            }, null);
        }

        private void promptDimension(Annotation dim) {
            showAnnotationInputDialog("VD: 1200mm, 3.5m, Cao 2.4m...", "Chỉ kẻ Dim", "Xong", txt -> {
                dim.text = txt;
                annotations.add(dim);
                redoStack.clear();
                invalidate();
                notifyStateChanged();
            }, () -> {
                annotations.add(dim);
                redoStack.clear();
                invalidate();
                notifyStateChanged();
            });
        }

        private void promptCallout(Annotation callout) {
            showAnnotationInputDialog("VD: Nứt cổ trần, Sửa lại...", null, "Xong", txt -> {
                callout.text = txt;
                annotations.add(callout);
                redoStack.clear();
                invalidate();
                notifyStateChanged();
            }, null);
        }

        private void showAnnotationInputDialog(String hint, String neutralLabel, String confirmLabel,
                java.util.function.Consumer<String> onConfirm, Runnable onNeutral) {
            Context context = getContext();
            float density = context.getResources().getDisplayMetrics().density;
            Dialog popup = new Dialog(context);
            popup.requestWindowFeature(Window.FEATURE_NO_TITLE);

            LinearLayout card = new LinearLayout(context);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setBackground(translucentPopupDrawable(18, density));
            card.setElevation(12 * density);
            int pad = Math.round(14 * density);
            card.setPadding(pad, pad, pad, pad);

            EditText input = new EditText(context);
            input.setHint(hint);
            input.setHintTextColor(0xFF8C97AB);
            input.setTextColor(TEXT_PRIMARY);
            input.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
            input.setImeOptions(EditorInfo.IME_ACTION_DONE);
            input.setSingleLine(false);
            input.setMaxLines(4);
            input.setMinHeight(Math.round(48 * density));
            int inputPadH = Math.round(14 * density);
            int inputPadV = Math.round(10 * density);
            input.setPadding(inputPadH, inputPadV, inputPadH, inputPadV);
            GradientDrawable inputBg = new GradientDrawable();
            inputBg.setColor(0xFF232836);
            inputBg.setCornerRadius(14 * density);
            inputBg.setStroke(Math.max(1, Math.round(density)), 0x30FFFFFF);
            input.setBackground(inputBg);
            card.addView(input, new LinearLayout.LayoutParams(-1, -2));

            Runnable submit = () -> {
                hideKeyboard(input);
                popup.dismiss();
                onConfirm.accept(input.getText().toString().trim());
            };
            input.setOnEditorActionListener((tv, actionId, event) -> {
                if (actionId == EditorInfo.IME_ACTION_DONE
                        || (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER
                            && event.getAction() == KeyEvent.ACTION_DOWN)) {
                    submit.run();
                    return true;
                }
                return false;
            });

            LinearLayout actions = new LinearLayout(context);
            actions.setOrientation(LinearLayout.HORIZONTAL);
            actions.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(-1, -2);
            alp.topMargin = Math.round(12 * density);

            TextView cancelBtn = actionPill(context, "Hủy", SURFACE_PILL, TEXT_SECONDARY, false, density);
            cancelBtn.setOnClickListener(v -> {
                hideKeyboard(input);
                popup.dismiss();
            });
            actions.addView(cancelBtn);

            if (neutralLabel != null && onNeutral != null) {
                TextView neutralBtn = actionPill(context, neutralLabel, SURFACE_CARD, TEXT_PRIMARY, true, density);
                LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(-2, -2);
                nlp.leftMargin = Math.round(8 * density);
                neutralBtn.setOnClickListener(v -> {
                    hideKeyboard(input);
                    popup.dismiss();
                    onNeutral.run();
                });
                actions.addView(neutralBtn, nlp);
            }

            TextView okBtn = actionPill(context, confirmLabel, ACCENT_BLUE, Color.WHITE, false, density);
            LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(-2, -2);
            olp.leftMargin = Math.round(8 * density);
            okBtn.setOnClickListener(v -> submit.run());
            actions.addView(okBtn, olp);
            card.addView(actions, alp);

            popup.setContentView(card);
            Window window = popup.getWindow();
            if (window != null) {
                window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
                window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE
                    | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
                int width = Math.min(context.getResources().getDisplayMetrics().widthPixels - Math.round(36 * density),
                    Math.round(380 * density));
                window.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT);
            }
            popup.setOnShowListener(d -> {
                input.requestFocus();
                input.post(() -> {
                    input.requestFocus();
                    InputMethodManager imm = (InputMethodManager) context.getSystemService(Context.INPUT_METHOD_SERVICE);
                    if (imm != null) imm.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT);
                });
            });
            popup.show();
        }

        private static void hideKeyboard(View view) {
            InputMethodManager imm = (InputMethodManager) view.getContext()
                .getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) imm.hideSoftInputFromWindow(view.getWindowToken(), 0);
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            if (source == null || source.isRecycled()) return;
            canvas.save();
            canvas.concat(imageMatrix);
            canvas.drawBitmap(source, null, bitmapBounds, bitmapPaint);
            for (Annotation a : annotations) a.draw(canvas, source);
            if (active != null) active.draw(canvas, source);
            canvas.restore();
        }
    }

    private static final class Annotation {
        final Tool tool;
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Path path = new Path();
        final List<PointF> mosaicPoints = new ArrayList<>();
        float startX, startY, endX, endY;
        String text;

        private Annotation(Tool tool, int color, float stroke) {
            this.tool = tool;
            paint.setColor(color);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            if (tool == Tool.HIGHLIGHTER) {
                paint.setAlpha(110);
                paint.setStrokeWidth(stroke * 2.4f);
                paint.setStyle(Paint.Style.STROKE);
            } else if (tool == Tool.MOSAIC) {
                paint.setStyle(Paint.Style.FILL);
                paint.setStrokeWidth(stroke * 2.8f);
            } else if (tool == Tool.TEXT || tool == Tool.NUMBER) {
                paint.setStyle(Paint.Style.FILL);
                paint.setTextSize(Math.max(24f, stroke * 4.5f));
                paint.setStrokeWidth(stroke);
                paint.setTypeface(Typeface.DEFAULT_BOLD);
            } else {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(stroke);
            }
        }

        static Annotation start(Tool tool, int color, float stroke, float x, float y) {
            Annotation a = new Annotation(tool, color, stroke);
            a.startX = a.endX = x;
            a.startY = a.endY = y;
            if (tool == Tool.PEN || tool == Tool.HIGHLIGHTER) a.path.moveTo(x, y);
            if (tool == Tool.MOSAIC) a.mosaicPoints.add(new PointF(x, y));
            return a;
        }

        static Annotation text(int color, float stroke, float x, float y, String text) {
            Annotation a = new Annotation(Tool.TEXT, color, stroke);
            a.startX = x;
            a.startY = y;
            a.text = text;
            return a;
        }

        static Annotation number(int color, float stroke, float x, float y, int index) {
            Annotation a = new Annotation(Tool.NUMBER, color, stroke);
            a.startX = x;
            a.startY = y;
            a.text = String.valueOf(index);
            return a;
        }

        void move(float x, float y, float prevX, float prevY) {
            endX = x;
            endY = y;
            if (tool == Tool.PEN || tool == Tool.HIGHLIGHTER) {
                path.quadTo(prevX, prevY, (x + prevX) / 2f, (y + prevY) / 2f);
            } else if (tool == Tool.MOSAIC) {
                mosaicPoints.add(new PointF(x, y));
            }
        }

        void draw(Canvas canvas, Bitmap source) {
            switch (tool) {
                case PEN:
                case HIGHLIGHTER:
                    canvas.drawPath(path, paint);
                    break;
                case MOSAIC:
                    drawMosaic(canvas, source);
                    break;
                case NUMBER:
                    drawNumberPin(canvas);
                    break;
                case LINE:
                    canvas.drawLine(startX, startY, endX, endY, paint);
                    break;
                case RECT:
                    canvas.drawRect(Math.min(startX, endX), Math.min(startY, endY),
                        Math.max(startX, endX), Math.max(startY, endY), paint);
                    break;
                case OVAL:
                    canvas.drawOval(Math.min(startX, endX), Math.min(startY, endY),
                        Math.max(startX, endX), Math.max(startY, endY), paint);
                    break;
                case ARROW:
                    drawArrow(canvas, startX, startY, endX, endY);
                    break;
                case DIM:
                    drawDimension(canvas);
                    break;
                case CALLOUT:
                    drawCallout(canvas);
                    break;
                case CLOUD:
                    drawRevisionCloud(canvas);
                    break;
                case TEXT:
                    if (text != null) drawOutlinedText(canvas, text, startX, startY,
                        Math.max(24f, paint.getTextSize()), Paint.Align.LEFT);
                    break;
                default:
                    break;
            }
        }

        private void drawMosaic(Canvas canvas, Bitmap source) {
            if (source == null || source.isRecycled()) return;
            float brushRadius = Math.max(18f, paint.getStrokeWidth() * 0.7f);
            int cell = Math.max(14, Math.round(brushRadius * 0.55f));
            int imgW = source.getWidth(), imgH = source.getHeight();
            Paint blockPaint = new Paint();
            blockPaint.setStyle(Paint.Style.FILL);

            for (PointF p : mosaicPoints) {
                int minX = Math.max(0, ((int) (p.x - brushRadius) / cell) * cell);
                int maxX = Math.min(imgW - 1, (int) (p.x + brushRadius));
                int minY = Math.max(0, ((int) (p.y - brushRadius) / cell) * cell);
                int maxY = Math.min(imgH - 1, (int) (p.y + brushRadius));
                for (int y = minY; y <= maxY; y += cell) {
                    for (int x = minX; x <= maxX; x += cell) {
                        int sx = Math.min(imgW - 1, x + cell / 2);
                        int sy = Math.min(imgH - 1, y + cell / 2);
                        blockPaint.setColor(source.getPixel(sx, sy));
                        canvas.drawRect(x, y, Math.min(imgW, x + cell), Math.min(imgH, y + cell), blockPaint);
                    }
                }
            }
        }

        private void drawNumberPin(Canvas canvas) {
            float radius = Math.max(22f, paint.getStrokeWidth() * 2.2f);
            Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
            fill.setStyle(Paint.Style.FILL);
            fill.setColor(paint.getColor());
            canvas.drawCircle(startX, startY, radius, fill);

            Paint border = new Paint(Paint.ANTI_ALIAS_FLAG);
            border.setStyle(Paint.Style.STROKE);
            border.setStrokeWidth(Math.max(3f, radius * 0.14f));
            border.setColor(paint.getColor() == Color.WHITE ? 0xFF1C1C1E : Color.WHITE);
            canvas.drawCircle(startX, startY, radius, border);

            if (text != null) {
                Paint label = new Paint(Paint.ANTI_ALIAS_FLAG);
                label.setColor(paint.getColor() == Color.WHITE || paint.getColor() == 0xFFFFCC00
                    ? 0xFF1C1C1E : Color.WHITE);
                label.setTypeface(Typeface.DEFAULT_BOLD);
                label.setTextAlign(Paint.Align.CENTER);
                label.setTextSize(radius * 1.15f);
                Paint.FontMetrics fm = label.getFontMetrics();
                float textY = startY - (fm.ascent + fm.descent) / 2f;
                canvas.drawText(text, startX, textY, label);
            }
        }

        private void drawArrow(Canvas canvas, float x0, float y0, float x1, float y1) {
            canvas.drawLine(x0, y0, x1, y1, paint);
            double angle = Math.atan2(y1 - y0, x1 - x0);
            float headLen = Math.max(18f, paint.getStrokeWidth() * 3.5f);
            canvas.drawLine(x1, y1,
                (float) (x1 - headLen * Math.cos(angle - Math.PI / 6)),
                (float) (y1 - headLen * Math.sin(angle - Math.PI / 6)), paint);
            canvas.drawLine(x1, y1,
                (float) (x1 - headLen * Math.cos(angle + Math.PI / 6)),
                (float) (y1 - headLen * Math.sin(angle + Math.PI / 6)), paint);
        }

        private void drawDimension(Canvas canvas) {
            float dx = endX - startX;
            float dy = endY - startY;
            float len = (float) Math.hypot(dx, dy);
            if (len < 2f) return;
            float nx = -dy / len;
            float ny = dx / len;
            float ext = Math.max(18f, paint.getStrokeWidth() * 3.2f);

            canvas.drawLine(startX, startY, endX, endY, paint);
            canvas.drawLine(startX - nx * ext, startY - ny * ext, startX + nx * ext, startY + ny * ext, paint);
            canvas.drawLine(endX - nx * ext, endY - ny * ext, endX + nx * ext, endY + ny * ext, paint);
            float ux = dx / len;
            float uy = dy / len;
            float slash = ext * 0.65f;
            canvas.drawLine(startX - (ux + nx) * slash * 0.6f, startY - (uy + ny) * slash * 0.6f,
                startX + (ux + nx) * slash * 0.6f, startY + (uy + ny) * slash * 0.6f, paint);
            canvas.drawLine(endX - (ux + nx) * slash * 0.6f, endY - (uy + ny) * slash * 0.6f,
                endX + (ux + nx) * slash * 0.6f, endY + (uy + ny) * slash * 0.6f, paint);

            if (text != null && !text.isEmpty()) {
                float midX = (startX + endX) / 2f;
                float midY = (startY + endY) / 2f;
                float deg = (float) Math.toDegrees(Math.atan2(dy, dx));
                if (deg > 90f || deg < -90f) deg += 180f;
                float textSize = Math.max(22f, paint.getStrokeWidth() * 3.8f);
                canvas.save();
                canvas.rotate(deg, midX, midY);
                drawOutlinedText(canvas, text, midX, midY - paint.getStrokeWidth() * 1.4f, textSize, Paint.Align.CENTER);
                canvas.restore();
            }
        }

        private void drawCallout(Canvas canvas) {
            drawArrow(canvas, endX, endY, startX, startY);
            float tail = Math.max(36f, paint.getStrokeWidth() * 6f) * (endX >= startX ? 1f : -1f);
            canvas.drawLine(endX, endY, endX + tail, endY, paint);
            if (text != null && !text.isEmpty()) {
                float textSize = Math.max(22f, paint.getStrokeWidth() * 3.8f);
                Paint.Align align = endX >= startX ? Paint.Align.LEFT : Paint.Align.RIGHT;
                drawOutlinedText(canvas, text, endX + tail + (endX >= startX ? 6f : -6f),
                    endY + textSize * 0.35f, textSize, align);
            }
        }

        private void drawRevisionCloud(Canvas canvas) {
            float left = Math.min(startX, endX), right = Math.max(startX, endX);
            float top = Math.min(startY, endY), bottom = Math.max(startY, endY);
            float w = right - left, h = bottom - top;
            if (w < 12f || h < 12f) return;
            float arcSize = Math.max(22f, paint.getStrokeWidth() * 4.5f);
            Path cloud = new Path();
            cloud.moveTo(left, top);
            addCloudEdge(cloud, left, top, right, top, arcSize);
            addCloudEdge(cloud, right, top, right, bottom, arcSize);
            addCloudEdge(cloud, right, bottom, left, bottom, arcSize);
            addCloudEdge(cloud, left, bottom, left, top, arcSize);
            canvas.drawPath(cloud, paint);
        }

        private static void addCloudEdge(Path p, float x0, float y0, float x1, float y1, float step) {
            float dx = x1 - x0, dy = y1 - y0;
            float dist = (float) Math.hypot(dx, dy);
            int count = Math.max(1, Math.round(dist / step));
            float nx = dy / Math.max(1f, dist);
            float ny = -dx / Math.max(1f, dist);
            float bulge = step * 0.42f;
            for (int i = 0; i < count; i++) {
                float t1 = (i + 1f) / count;
                float tm = (i + 0.5f) / count;
                float mx = x0 + dx * tm + nx * bulge;
                float my = y0 + dy * tm + ny * bulge;
                p.quadTo(mx, my, x0 + dx * t1, y0 + dy * t1);
            }
        }

        private void drawOutlinedText(Canvas canvas, String str, float x, float y, float size, Paint.Align align) {
            Paint fill = new Paint(paint);
            fill.setStyle(Paint.Style.FILL);
            fill.setTextSize(size);
            fill.setTypeface(Typeface.DEFAULT_BOLD);
            fill.setTextAlign(align);
            Paint outline = new Paint(fill);
            outline.setStyle(Paint.Style.STROKE);
            outline.setStrokeWidth(size * 0.16f);
            outline.setColor(paint.getColor() == Color.BLACK ? Color.WHITE : Color.BLACK);
            canvas.drawText(str, x, y, outline);
            canvas.drawText(str, x, y, fill);
        }
    }
}
