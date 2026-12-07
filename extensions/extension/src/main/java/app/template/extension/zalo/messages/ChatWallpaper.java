package app.template.extension.zalo.messages;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.widget.LinearLayout;

import app.template.extension.zalo.settings.ZenPrefs;
import app.template.extension.zalo.ui.ZaloUi;

/** Shared background for chat lists and the empty Fold pane. */
public final class ChatWallpaper extends Drawable {
    private static final int CUSTOM_IMAGE_DARK_OVERLAY = 0x4D000000; // 30% black
    static final String MODE = "zen_chat_wallpaper_mode";
    static final String DOODLE = "doodle";
    static final String CUSTOM = "custom";
    private static final String PLAIN = "zen_chat_wallpaper_plain";
    private static final String PATTERN = "zen_chat_wallpaper_pattern";
    private static final String ACTIVE = "zen_wallpaper_active";
    private static final String TELEGRAM = "telegram";
    private static final String CAT = "cat";
    private static final java.util.Map<String, Bitmap> masks = new java.util.HashMap<>();
    private Bitmap doodle;
    private String tileKind;
    private final View themeSource;
    private final Rect wallpaperViewport = new Rect();
    private final int[] viewLocation = new int[2];
    private final int[] paneLocation = new int[2];
    private final SharedPreferences prefs;
    private boolean dark;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Matrix placement = new Matrix();
    private String image;
    private Bitmap custom;
    private BitmapShader tile;

    ChatWallpaper(View themeSource) {
        this.themeSource = themeSource;
        prefs = ZenPrefs.of(themeSource.getContext());
        syncTheme();
    }

    static void bind(View root) {
        int id = root.getResources().getIdentifier("chatlinelist", "id", root.getContext().getPackageName());
        View list = id == 0 ? null : root.findViewById(id);
        if (list == null) {
            root.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
                @Override public void onLayoutChange(View view, int l, int t, int r, int b,
                        int oldL, int oldT, int oldR, int oldB) {
                    View found = id == 0 ? null : root.findViewById(id);
                    if (found != null) {
                        root.removeOnLayoutChangeListener(this);
                        install(found);
                    }
                }
            });
        } else {
            install(list);
        }
    }

    public static void installWithFallback(View view, int fallbackColor) {
        if (view == null) return;
        view.setBackgroundColor(fallbackColor);
        install(view);
    }

    private static final int INSTALLED_TAG = 0x7e0f0334;

    private static void install(View list) {
        if (Boolean.TRUE.equals(list.getTag(INSTALLED_TAG))) return;
        list.setTag(INSTALLED_TAG, Boolean.TRUE);
        ChatWallpaper wallpaper = new ChatWallpaper(list);
        Drawable original = list.getBackground();
        Runnable sync = () -> {
            if (ZenPrefs.stockAppearance(list.getContext())) {
                if (list.getBackground() == wallpaper) setBackground(list, original);
            } else {
                if (list.getBackground() != wallpaper) setBackground(list, wallpaper);
                wallpaper.invalidateSelf();
            }
        };
        sync.run();
        watch(list, wallpaper.prefs, sync);
        // Reapply the shared wallpaper before a native background replacement can reach the screen.
        View.OnAttachStateChangeListener lifecycle = new View.OnAttachStateChangeListener() {
            private final android.view.ViewTreeObserver.OnPreDrawListener beforeDraw = () -> {
                wallpaper.syncTheme();
                if (!ZenPrefs.stockAppearance(list.getContext()) && list.getBackground() != wallpaper) sync.run();
                return true;
            };
            private android.view.ViewTreeObserver observer;

            @Override public void onViewAttachedToWindow(View view) {
                observer = view.getViewTreeObserver();
                observer.addOnPreDrawListener(beforeDraw);
            }

            @Override public void onViewDetachedFromWindow(View view) {
                if (observer != null && observer.isAlive()) observer.removeOnPreDrawListener(beforeDraw);
                observer = null;
            }
        };
        list.addOnAttachStateChangeListener(lifecycle);
        if (list.isAttachedToWindow()) lifecycle.onViewAttachedToWindow(list);
    }
    private static void setBackground(View view, Drawable drawable) {
        int start = view.getPaddingStart(), top = view.getPaddingTop();
        int end = view.getPaddingEnd(), bottom = view.getPaddingBottom();
        view.setBackground(drawable);
        view.setPaddingRelative(start, top, end, bottom);
    }

    static void watch(View view, SharedPreferences prefs, Runnable refresh) {
        SharedPreferences.OnSharedPreferenceChangeListener change = (settings, key) -> {
            if (ACTIVE.equals(key) || MODE.equals(key) || PLAIN.equals(key) || PATTERN.equals(key)
                    || FoldArtworkPicker.IMAGE.equals(key) || ZenPrefs.STOCK_APPEARANCE.equals(key)) {
                view.post(refresh);
            }
        };
        view.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View attached) {
                prefs.registerOnSharedPreferenceChangeListener(change);
                refresh.run();
            }
            @Override public void onViewDetachedFromWindow(View detached) {
                prefs.unregisterOnSharedPreferenceChangeListener(change);
            }
        });
        if (view.isAttachedToWindow()) prefs.registerOnSharedPreferenceChangeListener(change);
    }

    private boolean useNative() {
        return !CUSTOM.equals(prefs.getString(MODE, DOODLE)) && !prefs.getBoolean(PLAIN, false)
            && !prefs.getBoolean(PATTERN, true);
    }

    public static void addOptions(LinearLayout list, Context context, boolean dark, boolean vietnamese) {
        SharedPreferences prefs = ZenPrefs.of(context);
        LinearLayout options = new LinearLayout(context);
        options.setOrientation(LinearLayout.VERTICAL);
        boolean active = prefs.getBoolean(ACTIVE, true);
        ZaloUi.toggleRow(list, context, vietnamese ? "Nền hội thoại" : "Chat wallpaper", "wallpaper",
            active, dark, (button, checked) -> {
                prefs.edit().putBoolean(ACTIVE, checked).apply();
                setActive(options, checked);
            });
        View pattern = ZaloUi.row(context, "Doodle", ZaloUi.zdsIcon(context, "wallpaper", dark), true, dark, null);
        pattern.setOnClickListener(anchor -> {
            var menu = new app.template.extension.zalo.navigation.AnchoredPopover(anchor);
            menu.addAction("WhatsApp", android.R.drawable.ic_menu_gallery, dark,
                () -> prefs.edit().putString(MODE, DOODLE).putBoolean(PATTERN, true).apply());
            menu.addAction("Telegram", android.R.drawable.ic_menu_gallery, dark,
                () -> prefs.edit().putString(MODE, TELEGRAM).putBoolean(PATTERN, true).apply());
            menu.show(200);
        });
        options.addView(pattern);
        View cat = ZaloUi.row(context, vietnamese ? "Mèo lười" : "Lazy cat", ZaloUi.zdsIcon(context, "wallpaper", dark), false, dark, null);
        cat.setOnClickListener(v -> prefs.edit().putString(MODE, CAT).apply());
        options.addView(cat);
        View custom = ZaloUi.row(context, vietnamese ? "Ảnh tùy chọn" : "Custom image",
            ZaloUi.zdsIcon(context, "wallpaper", dark), true, dark, null);
        custom.setOnClickListener(v -> FoldArtworkPicker.pick(context));
        options.addView(custom);
        list.addView(options);
        setActive(options, active);
    }

    private static void setActive(LinearLayout options, boolean active) {
        options.setAlpha(active ? 1f : .45f);
        for (int i = 0; i < options.getChildCount(); i++) options.getChildAt(i).setEnabled(active);
    }

    private void syncTheme() {
        int nightMode = android.content.res.Resources.getSystem().getConfiguration().uiMode
            & android.content.res.Configuration.UI_MODE_NIGHT_MASK;
        if (nightMode == android.content.res.Configuration.UI_MODE_NIGHT_UNDEFINED) return;
        boolean nextDark = nightMode == android.content.res.Configuration.UI_MODE_NIGHT_YES;
        if (dark == nextDark) return;
        dark = nextDark;
        invalidateSelf();
    }

    @Override public void draw(Canvas canvas) {
        Context context = themeSource.getContext();
        Rect bounds = getBounds();
        if (bounds.isEmpty()) return;
        findWallpaperViewport(bounds);
        if (!prefs.getBoolean(ACTIVE, true)) {
            paint.setShader(null);
            paint.setColor(dark ? android.graphics.Color.BLACK : android.graphics.Color.WHITE);
            canvas.drawRect(bounds, paint);
            return;
        }
        String kind = prefs.getString(MODE, DOODLE);
        if (!java.util.Objects.equals(tileKind, kind)) {
            tile = null;
            doodle = null;
            tileKind = kind;
        }
        boolean plain = prefs.getBoolean(PLAIN, false);
        boolean pattern = prefs.getBoolean(PATTERN, true);
        String chosen = CAT.equals(kind) ? CAT : CUSTOM.equals(prefs.getString(MODE, DOODLE)) ? prefs.getString(FoldArtworkPicker.IMAGE, null) : null;
        if (!java.util.Objects.equals(image, chosen)) {
            image = chosen;
            custom = null;
            if (chosen != null) {
                try {
                                        if (CAT.equals(chosen)) {
                        try (java.io.InputStream stream = context.getAssets().open("zen_lazy_cat.jpg")) {
                            custom = BitmapFactory.decodeStream(stream);
                        }
                    } else custom = FoldArtworkPicker.decode(context, android.net.Uri.parse(chosen));
                } catch (java.io.IOException | RuntimeException ignored) {
                    // Fall back to the selected colors if the image is no longer available.
                }
            }
        }
        paint.setShader(null);
        paint.setColor(plain || !pattern ? (dark ? 0xFF000000 : 0xFFFFFFFF) : dark ? 0xFF0A0A0A : 0xFFFCEDE3);
        canvas.drawRect(bounds, paint);
        if (custom != null) {
            float scale = Math.max(wallpaperViewport.width() / (float) custom.getWidth(),
                wallpaperViewport.height() / (float) custom.getHeight());
            placement.setScale(scale, scale);
            placement.postTranslate(wallpaperViewport.exactCenterX() - custom.getWidth() * scale / 2,
                wallpaperViewport.exactCenterY() - custom.getHeight() * scale / 2);
            int save = canvas.save();
            canvas.clipRect(bounds);
            canvas.drawBitmap(custom, placement, paint);
            if (dark) {
                paint.setColor(CUSTOM_IMAGE_DARK_OVERLAY);
                canvas.drawRect(bounds, paint);
            }
            canvas.restoreToCount(save);
        } else if (pattern) {
            if (tile == null) {
                doodle = masks.get(kind);
                if (doodle == null) {
                    try (java.io.InputStream in = context.getAssets().open(TELEGRAM.equals(kind) ? "zen_telegram_pattern.png" : "zen_chat_doodle.png")) {
                        Bitmap mask = BitmapFactory.decodeStream(in);
                        if (mask != null) {
                            int width = mask.getWidth(), height = mask.getHeight();
                            int[] pixels = new int[width * height];
                            mask.getPixels(pixels, 0, width, 0, 0, width, height);
                            for (int i = 0; i < pixels.length; i++) {
                                // WhatsApp stores coverage in grayscale, with an opaque alpha channel.
                                pixels[i] = ((pixels[i] & 0xFF) << 24) | 0x00FFFFFF;
                            }
                            doodle = Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888);
                            masks.put(kind, doodle);
                            mask.recycle();
                        }
                    } catch (java.io.IOException ignored) { return; }
                }
                if (doodle == null) return;
                tile = new BitmapShader(doodle, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT);
            }
            float scale = 360f * context.getResources().getDisplayMetrics().density / doodle.getWidth();
            placement.setScale(scale, scale);
            placement.postTranslate(wallpaperViewport.left, wallpaperViewport.top);
            tile.setLocalMatrix(placement);
            paint.setShader(tile);
            paint.setColorFilter(new android.graphics.PorterDuffColorFilter(
                dark ? (plain ? 0xFF404040 : 0xFF2A211C) : (plain ? 0xFFDCDCDC : 0xFFE8CBB9),
                android.graphics.PorterDuff.Mode.SRC_IN));
            canvas.drawRect(bounds, paint);
            paint.setColorFilter(null);
            paint.setShader(null);
        }
    }

    private void findWallpaperViewport(Rect bounds) {
        wallpaperViewport.set(bounds);
        for (View ancestor = themeSource; ancestor != null;
                ancestor = ancestor.getParent() instanceof View parent ? parent : null) {
            if (!(ancestor instanceof FoldMessages.Pane pane)) continue;
            if (pane.getWidth() <= themeSource.getWidth() || pane.getHeight() <= 0) return;
            themeSource.getLocationInWindow(viewLocation);
            pane.getLocationInWindow(paneLocation);
            int left = paneLocation[0] - viewLocation[0];
            int top = Math.min(bounds.top, paneLocation[1] - viewLocation[1]);
            wallpaperViewport.set(left, top, left + pane.getWidth(),
                Math.max(bounds.bottom, paneLocation[1] - viewLocation[1] + pane.getHeight()));
            return;
        }
    }
    @Override public void setAlpha(int alpha) { }
    @Override public void setColorFilter(ColorFilter filter) { }
    @Override public int getOpacity() { return android.graphics.PixelFormat.OPAQUE; }
}
