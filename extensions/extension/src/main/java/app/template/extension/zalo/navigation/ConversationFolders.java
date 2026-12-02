package app.template.extension.zalo.navigation;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.view.View;
import android.view.MotionEvent;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.HorizontalScrollView;
import android.widget.ScrollView;
import android.widget.TextView;
import android.graphics.drawable.GradientDrawable;
import android.view.Window;

import app.template.extension.zalo.ui.ZaloUi;

import app.template.extension.zalo.shared.ZaloEnv;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class ConversationFolders {
    private static final String TAB_STRIP = "zen_folders";
    public static final String METEOR_ENABLED = "zen_tab_meteor_enabled";
    public static final String METEOR_COLOR = "zen_tab_meteor_color";
    public static final String METEOR_TRANSPARENCY = "zen_tab_meteor_transparency";
    public static final String METEOR_PERIOD = "zen_tab_meteor_period";
    public static final int METEOR_DEFAULT_COLOR = 0xFF0068FF;
    public static final int METEOR_DEFAULT_TRANSPARENCY = 70;
    public static final int METEOR_DEFAULT_PERIOD = 5200;

    private static final int ALL = -2;
    private static final int COUNT = 8;
    private static final java.util.WeakHashMap<Object, Integer> ACTIVE = new java.util.WeakHashMap<>();
    private static java.lang.ref.WeakReference<Object> messageScreen = new java.lang.ref.WeakReference<>(null);

    private ConversationFolders() {}

    private static SharedPreferences prefs(Context context) {
        app.template.extension.zalo.settings.NezumiPrefs.of(context);
        return context.getSharedPreferences("zen_conversation_folders", Context.MODE_PRIVATE);
    }

    private static synchronized SharedPreferences prefs(Context context) {
        String account = ZaloEnv.currentAccount(app.template.extension.zalo.buglog.Patch.CORE);
        boolean signedIn = account != null && account.matches("[1-9][0-9]*");
        SharedPreferences scoped = context.getSharedPreferences(
            signedIn ? "zen_conversation_folders_" + account : "zen_conversation_folders_signed_out",
            Context.MODE_PRIVATE);
        if (!signedIn || scoped.getBoolean("migration_complete", false)) return scoped;
        SharedPreferences legacy = globalPrefs(context);
        String owner = legacy.getString("migration_owner", null);
        if (owner == null && legacy.edit().putString("migration_owner", account).commit()) owner = account;
        SharedPreferences.Editor target = scoped.edit();
        if (account.equals(owner)) {
            for (java.util.Map.Entry<String, ?> entry : legacy.getAll().entrySet()) {
                String key = entry.getKey();
                if (key.equals("migration_owner") || key.equals(ENABLED_KEY) || scoped.contains(key)) continue;
                Object value = entry.getValue();
                if (value instanceof String) target.putString(key, (String) value);
                else if (value instanceof Integer) target.putInt(key, (Integer) value);
                else if (value instanceof Set<?>) {
                    Set<String> strings = new HashSet<>();
                    for (Object item : (Set<?>) value) if (item instanceof String) strings.add((String) item);
                    target.putStringSet(key, strings);
                }
            }
        }
        if (owner != null) target.putBoolean("migration_complete", true).apply();
        return scoped;
    }

    private static String name(SharedPreferences prefs, int index) {
        return prefs.getString("folder:" + index, "Tùy chọn " + (index + 1));
    }

    private static final String ENABLED_KEY = "zen_conversation_tabs_enabled";
    private static volatile boolean enabledForProcess;
    private static Boolean startupEnabled;

    private static synchronized boolean startupEnabled(Context context) {
        if (startupEnabled == null) startupEnabled = isEnabled(context);
        return startupEnabled;
    }

    public static boolean isEnabled(Context context) {
        boolean enabled = globalPrefs(context).getBoolean(ENABLED_KEY, true);
        app.template.extension.zalo.settings.RestartPrompt.track(ENABLED_KEY, enabled);
        return enabled;
    }

    public static void setEnabled(Context context, boolean enabled) {
        startupEnabled(context);
        globalPrefs(context).edit().putBoolean(ENABLED_KEY, enabled).apply();
        app.template.extension.zalo.settings.RestartPrompt.changed(ENABLED_KEY, enabled);
    }

    public static void attachTabs(Object screen) {
        messageScreen = new java.lang.ref.WeakReference<>(screen);
        try {
            View bar = (View) screen.getClass().getField("M1").get(screen);
            if (bar == null || !(bar.getParent() instanceof View)) return;
            View container = (View) bar.getParent();
            if (!(container.getParent() instanceof LinearLayout)) return;
            LinearLayout strip = (LinearLayout) container.getParent();
            View previous = strip.findViewWithTag(TAB_STRIP);
            if (previous != null) {
                updateTabSelection(screen, (LinearLayout) ((HorizontalScrollView) previous).getChildAt(0));
                return;
            }
            if (!(container.getLayoutParams() instanceof LinearLayout.LayoutParams)) return;
            Context context = bar.getContext();
            app.template.extension.zalo.settings.NezumiSettings.attachConversationFolders(bar, bar);
            enabledForProcess = !app.template.extension.zalo.settings.NezumiPrefs.stockAppearance(context) && startupEnabled(context);
            if (!enabledForProcess) return;
            SharedPreferences prefs = prefs(context);
            HorizontalScrollView scroller = new HorizontalScrollView(context);
            scroller.setTag(TAB_STRIP);
            scroller.setHorizontalScrollBarEnabled(false);
            scroller.setOnScrollChangeListener((view, x, y, oldX, oldY) -> {
                if (x != oldX && view.getParent() != null
                        && view.getParent().getParent() instanceof TabDockGlass) {
                    ((TabDockGlass) view.getParent().getParent()).invalidate();
                }
            });
            scroller.setFillViewport(true);
            scroller.setClipToPadding(true);
            scroller.setClipChildren(true);
            scroller.setOutlineProvider(android.view.ViewOutlineProvider.BOUNDS);
            scroller.setClipToOutline(true);
            scroller.setHorizontalFadingEdgeEnabled(true);
            scroller.setFadingEdgeLength(dp(context, 14));
            scroller.setOverScrollMode(View.OVER_SCROLL_NEVER);
            watchUnread(scroller, screen, prefs);
            LinearLayout tabs = new LinearLayout(context);
            tabs.setGravity(android.view.Gravity.CENTER_VERTICAL);
            tabs.setClipChildren(true);
            scroller.addView(tabs, new android.widget.FrameLayout.LayoutParams(-2, -1));
            FolderTabBar tabBar = new FolderTabBar(context, scroller);
            tabBar.setClipChildren(true);
            tabBar.setGravity(android.view.Gravity.CENTER_VERTICAL);
            FolderTab all = new FolderTab(context);
            all.setAllCaps(false);
            all.setText("Tất cả");
            all.setTag(ALL);
            all.setMinWidth(0);


            all.setOnClickListener(view -> {
                all.sparkle();
                selectFolder(screen, ALL);
                updateTabSelection(screen, tabs);
                rebindColors(screen);
            });
            bindManage(all, prefs, ALL, () -> populateTabs(context, screen, prefs, tabs));
            LinearLayout.LayoutParams allPlacement = new LinearLayout.LayoutParams(dp(context, 108), dp(context, 28));
            allPlacement.setMargins(dp(context, 2) - 5, 0, dp(context, 2) + 5, 0);
            tabBar.addView(all, allPlacement);
            tabBar.addView(scroller, new LinearLayout.LayoutParams(0, -1, 1));
            Button add = new Button(context, null, android.R.attr.borderlessButtonStyle);
            add.setText("+");
            add.setContentDescription("Thêm tab tùy chỉnh");
            add.setMinWidth(0);
            add.setPadding(0, 0, 0, 0);
            add.setOnClickListener(view -> {
                int count = visibleCount(prefs);
                if (count >= COUNT) return;
                Set<Integer> used = new HashSet<>();
                for (int index = 0; index < count; index++) used.add(colorIndex(prefs, index));
                int color = 0;
                while (color < COUNT - 1 && used.contains(color)) color++;
                prefs.edit().putInt("visible_count", count + 1).putInt("color:" + count, color).apply();
                populateTabs(context, screen, prefs, tabs);
                scroller.post(() -> scroller.smoothScrollTo(tabs.getWidth(), 0));
            });
            tabBar.addView(add, new LinearLayout.LayoutParams(dp(context, 44), -1));
            tabBar.alignAddButton(add);
            ACTIVE.put(screen, ALL);
            populateTabs(context, screen, prefs, tabs);
            boolean blur = app.template.extension.zalo.settings.NezumiPrefs.softBlur(context);
            View tabSurface = tabBar;
            if (app.template.extension.zalo.settings.NezumiPrefs.surfaceEffect(context, app.template.extension.zalo.settings.NezumiPrefs.LIQUID_GLASS_TABS)) {
                TabDockGlass glass = new TabDockGlass(context);
                allPlacement.setMarginStart(dp(context, 8) - 5);
                strip.setBackground(null);
                strip.setForeground(null);
                strip.setClipChildren(false);
                strip.setClipToPadding(false);
                try {
                    Object list = screen.getClass().getField("n2").get(screen);
                    if (list instanceof View) {
                        ((View) list).setOverScrollMode(View.OVER_SCROLL_NEVER);
                        glass.setConversationBackdrop((View) list);
                        glass.setSampleBelowSource(true);
                        glass.setDynamicBackground(true);
                    }
                } catch (ReflectiveOperationException ignored) { }
                glass.addView(tabBar, new android.widget.FrameLayout.LayoutParams(-1, -1));
                tabSurface = glass;
            }
            LinearLayout.LayoutParams dockPlacement = blur
                ? new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 36))
                : new LinearLayout.LayoutParams(0, dp(context, 36), 6);
            if (blur) {
                strip.setPaddingRelative(0, strip.getPaddingTop(), 0, strip.getPaddingBottom());

            }
            if (tabSurface instanceof TabDockGlass) {
                dockPlacement.setMarginStart(dp(context, 8));
                dockPlacement.setMarginEnd(dp(context, 8));
            }
            strip.addView(tabSurface, strip.indexOfChild(container) + 1, dockPlacement);
            attachFolderSwipe(screen, tabBar, tabs);
            LinearLayout.LayoutParams placement = (LinearLayout.LayoutParams) container.getLayoutParams();
            placement.width = 0;
            placement.weight = 0;
            if (blur) {
                placement.setMarginStart(0);
                placement.setMarginEnd(0);
            }
            container.setLayoutParams(placement);
            bar.setVisibility(View.INVISIBLE);
            compactFilter(screen, strip);
            updateTabSelection(screen, tabs);
            strip.setTranslationZ(Math.max(strip.getTranslationZ(), dp(context, 2)));


        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) { }
    }

    private static final java.util.Map<View, FolderSwipe> FOLDER_SWIPES = new java.util.WeakHashMap<>();

    private static void attachFolderSwipe(Object screen, LinearLayout bar, LinearLayout tabs)
            throws ReflectiveOperationException {
        Object list = screen.getClass().getField("n2").get(screen);
        if (!(list instanceof View)) return;
        for (android.view.ViewParent parent = ((View) list).getParent(); parent != null; parent = parent.getParent()) {
            if (parent instanceof View && parent.getClass().getName()
                    .equals("com.zing.zalo.uicontrol.ViewPagerCustomSwipeable")) {
                FOLDER_SWIPES.put((View) parent, new FolderSwipe(screen, (View) parent, (View) list, bar, tabs));
                return;
            }
        }
        bar.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View view) {
                view.removeOnAttachStateChangeListener(this);
                try { attachFolderSwipe(screen, bar, tabs); }
                catch (ReflectiveOperationException ignored) { }
            }
            @Override public void onViewDetachedFromWindow(View view) { }
        });
    }

    public static final String SWIPE_TABS = "zen_swipe_conversation_tabs";

    public static int folderSwipe(View pager, android.view.MotionEvent event, boolean intercepted) {
        if (!globalPrefs(pager.getContext()).getBoolean(ENABLED_KEY, true)
                || !app.template.extension.zalo.settings.NezumiPrefs.bool(pager.getContext(), SWIPE_TABS, false)) return -1;
        FolderSwipe gesture = FOLDER_SWIPES.get(pager);
        return gesture == null ? -1 : gesture.handle(event, intercepted);
    }

    private static final class FolderSwipe {
        private final java.lang.ref.WeakReference<View> list;
        private final java.lang.ref.WeakReference<LinearLayout> bar;
        private final java.lang.ref.WeakReference<LinearLayout> tabs;
        private final android.graphics.Rect bounds = new android.graphics.Rect();
        private final java.lang.ref.WeakReference<Object> screen;
        private final java.lang.ref.WeakReference<View> pager;
        private app.template.extension.zalo.navigation.liquidglass.LiquidGlassView swipeDock;
        private float x, y, direction, progress, restingX;
        private boolean tracking, horizontal, vertical;
        private android.animation.ValueAnimator settle;
        private View destination;
        private View previewList;
        private View outgoing;
        private ViewGroup overlayHost;
        private android.widget.FrameLayout viewport;

        FolderSwipe(Object screen, View pager, View list, LinearLayout bar, LinearLayout tabs) {
            this.screen = new java.lang.ref.WeakReference<>(screen);
            this.pager = new java.lang.ref.WeakReference<>(pager);
            this.list = new java.lang.ref.WeakReference<>(list);
            this.bar = new java.lang.ref.WeakReference<>(bar);
            this.tabs = new java.lang.ref.WeakReference<>(tabs);
        }

        int handle(MotionEvent event, boolean touch) {
            View source = list.get();
            LinearLayout toolbar = bar.get(), strip = tabs.get();
            if (source == null || toolbar == null || strip == null) return -1;
            TabDockGlass glass = toolbar.getParent() instanceof TabDockGlass
                ? (TabDockGlass) toolbar.getParent() : null;
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                if (settle != null) settle.cancel();
                if (viewport != null) clearPreview(source, glass);
                x = event.getRawX();
                y = event.getRawY();
                restingX = source.getTranslationX();
                horizontal = false;
                vertical = false;
                boolean onToolbar = toolbar.getGlobalVisibleRect(bounds) && bounds.contains((int) x, (int) y);
                tracking = !onToolbar && source.isShown() && toolbar.isShown()
                    && source.getGlobalVisibleRect(bounds) && bounds.contains((int) x, (int) y);
            }
            if (!tracking) return -1;
            float dx = event.getRawX() - x;
            float dy = event.getRawY() - y;
            if (action == MotionEvent.ACTION_MOVE && !horizontal && !vertical) {
                int slop = android.view.ViewConfiguration.get(source.getContext()).getScaledTouchSlop();
                horizontal = Math.abs(dx) > slop && Math.abs(dx) > Math.abs(dy) * 1.5f;
                vertical = Math.abs(dy) > slop && Math.abs(dy) >= Math.abs(dx);
            }
            if (action == MotionEvent.ACTION_MOVE && horizontal) {
                View next = adjacentTab(toolbar, strip, dx);
                if (next != destination && (next != null || viewport != null)) {
                    clearPreview(source, glass);
                    destination = next;
                    if (next != null) createPreview(source, toolbar, next);
                }
                direction = Math.signum(dx);
                progress = Math.min(1f, Math.abs(dx) / Math.max(1, source.getWidth()));
                drawTransition(source, glass, progress);
            }
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL
                    || action == MotionEvent.ACTION_POINTER_DOWN) {
                boolean handled = horizontal;
                tracking = false;
                horizontal = false;
                if (handled) {
                    boolean commit = action == MotionEvent.ACTION_UP && destination != null
                        && Math.abs(dx) >= Math.min(source.getWidth() * .24f, dp(source.getContext(), 112));
                    finish(source, glass, commit);
                }
                return handled ? 1 : 0;
            }
            return horizontal ? 1 : 0;
        }

        private void createPreview(View source, View toolbar, View tab) {
            Object owner = screen.get();
            if (owner == null || !(source.getParent() instanceof ViewGroup)
                    || !(tab.getTag() instanceof Integer) || source.getWidth() <= 0 || source.getHeight() <= 0) return;
            try {
                ClassLoader loader = owner.getClass().getClassLoader();
                Object originalAdapter = owner.getClass().getField("y2").get(owner);
                if (originalAdapter == null) return;
                Class<?> adapterClass = originalAdapter.getClass();
                Object previewAdapter = adapterClass.getConstructor().newInstance();
                for (String name : new String[] {"e", "h", "i", "j", "k", "l"}) {
                    java.lang.reflect.Field field = adapterClass.getField(name);
                    field.set(previewAdapter, field.get(originalAdapter));
                }
                int key = (Integer) tab.getTag();
                int folder = key == ALL ? ALL : key >= 2 ? key - 2 : -1;
                List<?> rows = rowsForFolder(owner, source.getContext(), latestRows.getOrDefault(owner, Collections.emptyList()), folder);
                adapterClass.getField("d").set(previewAdapter, new ArrayList<>(rows));

                Class<?> recycler = Class.forName("androidx.recyclerview.widget.RecyclerView", false, loader);
                Class<?> manager = Class.forName("androidx.recyclerview.widget.LinearLayoutManager", false, loader);
                View incoming = (View) recycler.getConstructor(Context.class).newInstance(source.getContext());
                recycler.getMethod("setLayoutManager", Class.forName(
                    "androidx.recyclerview.widget.k", false, loader)).invoke(incoming, manager.getConstructor().newInstance());
                recycler.getMethod("setAdapter", Class.forName(
                    "androidx.recyclerview.widget.g", false, loader)).invoke(incoming, previewAdapter);
                // The preview starts below the header, so it does not need the live list header inset.
                incoming.setPadding(source.getPaddingLeft(), 0,
                    source.getPaddingRight(), source.getPaddingBottom());
                ((ViewGroup) incoming).setClipToPadding(((ViewGroup) source).getClipToPadding());
                incoming.setElevation(0f);
                incoming.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);

                View header = toolbar.getParent() instanceof TabDockGlass ? (View) toolbar.getParent() : toolbar;
                int[] listLocation = new int[2];
                int[] headerLocation = new int[2];
                source.getLocationOnScreen(listLocation);
                header.getLocationOnScreen(headerLocation);
                int cropTop = Math.max(0, headerLocation[1] + header.getHeight() - listLocation[1]);
                int width = source.getWidth();
                int height = source.getHeight() - cropTop;
                if (height <= 0) return;

                // Keep the live recycler in place. The header's glass samples its real bounds.
                View outgoingPage = snapshotPage(source, width, height, cropTop);

                overlayHost = (ViewGroup) source.getParent();
                viewport = new android.widget.FrameLayout(source.getContext());
                viewport.setClipChildren(true);
                viewport.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
                boolean dark = ZaloUi.isDarkMode(source.getContext(), source);
                viewport.setBackgroundColor(dark ? 0xFF191919 : 0xFFFFFFFF);
                viewport.addView(outgoingPage, new android.widget.FrameLayout.LayoutParams(-1, -1));
                viewport.addView(incoming, new android.widget.FrameLayout.LayoutParams(-1, -1));
                viewport.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
                viewport.layout(source.getLeft(), source.getTop() + cropTop, source.getRight(), source.getBottom());
                overlayHost.getOverlay().add(viewport);
                View dock = source.getRootView().findViewWithTag("zen_blue_dock");
                if (dock instanceof app.template.extension.zalo.navigation.liquidglass.LiquidGlassView) {
                    swipeDock = (app.template.extension.zalo.navigation.liquidglass.LiquidGlassView) dock;
                    swipeDock.setBackdropSource(viewport);
                }
                outgoing = outgoingPage;
                previewList = incoming;
            } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
                if (viewport != null && overlayHost != null) overlayHost.getOverlay().remove(viewport);
                viewport = null;
                overlayHost = null;
            }
        }

        private View snapshotPage(View source, int width, int height, int cropTop) {
            if (android.os.Build.VERSION.SDK_INT >= 29 && source.isHardwareAccelerated()) {
                android.graphics.RenderNode snapshot = new android.graphics.RenderNode("Conversation swipe");
                snapshot.setPosition(0, 0, width, height);
                android.graphics.RecordingCanvas canvas = snapshot.beginRecording();
                try {
                    canvas.translate(0, -cropTop);
                    source.draw(canvas);
                } finally {
                    snapshot.endRecording();
                }
                return new View(source.getContext()) {
                    @Override protected void onDraw(android.graphics.Canvas canvas) {
                        if (canvas.isHardwareAccelerated()) canvas.drawRenderNode(snapshot);
                    }
                };
            }
            android.graphics.Bitmap snapshot = android.graphics.Bitmap.createBitmap(
                width, height, android.graphics.Bitmap.Config.ARGB_8888);
            android.graphics.Canvas canvas = new android.graphics.Canvas(snapshot);
            canvas.translate(0, -cropTop);
            source.draw(canvas);
            android.widget.ImageView page = new android.widget.ImageView(source.getContext());
            page.setImageBitmap(snapshot);
            page.setScaleType(android.widget.ImageView.ScaleType.FIT_XY);
            return page;
        }

        private void drawTransition(View source, TabDockGlass glass, float fraction) {
            float moved = direction * fraction * source.getWidth();
            if (previewList != null && outgoing != null) {
                outgoing.setTranslationX(moved);
                previewList.setTranslationX(moved - direction * source.getWidth());
                if (swipeDock != null) swipeDock.invalidate();
            }
            if (glass != null) glass.preview(destination, fraction);
        }

        private void finish(View source, TabDockGlass glass, boolean commit) {
            if (destination == null || previewList == null) {
                View next = destination;
                clearPreview(source, glass);
                if (commit) next.performClick();
                return;
            }
            View next = destination;
            float end = commit ? 1f : 0f;
            settle = android.animation.ValueAnimator.ofFloat(progress, end);
            settle.setDuration(Math.round(280 + 170 * Math.abs(end - progress)));
            settle.setInterpolator(new android.view.animation.DecelerateInterpolator());
            settle.addUpdateListener(animation -> drawTransition(source, glass, (Float) animation.getAnimatedValue()));
            settle.addListener(new android.animation.AnimatorListenerAdapter() {
                private boolean canceled;
                @Override public void onAnimationCancel(android.animation.Animator animation) { canceled = true; }
                @Override public void onAnimationEnd(android.animation.Animator animation) {
                    settle = null;
                    if (!canceled && commit) {
                        next.performClick();
                        if (glass != null) glass.finishPreview();
                        handOffPreview(source, glass);
                    } else {
                        clearPreview(source, glass);
                    }
                }
            });
            settle.start();
        }

        private void handOffPreview(View source, TabDockGlass glass) {
            android.widget.FrameLayout completed = viewport;
            if (completed == null) return;
            int topOffset = completed.getTop() - source.getTop() + previewList.getPaddingTop()
                - source.getPaddingTop();
            try {
                Object layout = source.getClass().getMethod("getLayoutManager").invoke(source);
                if (layout != null) {
                    layout.getClass().getMethod("u1", int.class, int.class)
                        .invoke(layout, 0, topOffset);
                }
            } catch (ReflectiveOperationException | RuntimeException ignored) { }

            // Reveal the live list only after its layout has applied the same anchor as the preview.
            android.view.ViewTreeObserver observer = source.getViewTreeObserver();
            observer.addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
                @Override public boolean onPreDraw() {
                    if (viewport == completed && source.isLayoutRequested()) return true;
                    if (observer.isAlive()) observer.removeOnPreDrawListener(this);
                    if (viewport == completed && settle == null) fadePreview(source, glass, completed);
                    return true;
                }
            });
            source.postDelayed(() -> {
                if (viewport == completed && settle == null) fadePreview(source, glass, completed);
            }, 250L);
        }

        private void fadePreview(View source, TabDockGlass glass, View completed) {
            settle = android.animation.ValueAnimator.ofFloat(1f, 0f);
            settle.setDuration(320L);
            settle.setInterpolator(new android.view.animation.DecelerateInterpolator());
            settle.addUpdateListener(animation -> {
                completed.setAlpha((Float) animation.getAnimatedValue());
                if (swipeDock != null) swipeDock.invalidate();
            });
            settle.addListener(new android.animation.AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(android.animation.Animator animation) {
                    settle = null;
                    if (viewport == completed) clearPreview(source, glass);
                }
            });
            settle.start();
        }

        private void clearPreview(View source, TabDockGlass glass) {
            if (swipeDock != null) {
                swipeDock.setBackdropSource(pager.get());
                swipeDock.invalidate();
                swipeDock = null;
            }
            source.setTranslationX(restingX);
            if (viewport != null && overlayHost != null) overlayHost.getOverlay().remove(viewport);
            previewList = null;
            outgoing = null;
            viewport = null;
            overlayHost = null;
            destination = null;
            if (glass != null) glass.finishPreview();
        }

        private View adjacentTab(LinearLayout toolbar, LinearLayout strip, float dx) {
            List<View> ordered = new ArrayList<>();
            ordered.add(toolbar.findViewWithTag(ALL));
            for (int i = 0; i < strip.getChildCount(); i++) {
                View tab = strip.getChildAt(i);
                if (tab.getVisibility() == View.VISIBLE) ordered.add(tab);
            }
            for (int i = 0; i < ordered.size(); i++) {
                if (!ordered.get(i).isSelected()) continue;
                int next = i + (dx < 0 ? 1 : -1);
                return next >= 0 && next < ordered.size() ? ordered.get(next) : null;
            }
            return null;
        }
    }
    private static final class FolderTabBar extends LinearLayout {
        private final HorizontalScrollView scroller;
        private final int touchSlop;
        private boolean tracking, dragging;
        private float downX, downY;
        private int startScroll;
        private android.view.VelocityTracker velocity;
        private final int minFlingVelocity, maxFlingVelocity;
        private final android.widget.OverScroller momentum;
        private final Runnable advanceMomentum = this::advanceMomentum;

        private final int[] addLocation = new int[2];
        private Button addButton;
        private int headerPlusId;
        private final android.view.ViewTreeObserver.OnPreDrawListener alignPlus = () -> {
            View headerPlus = getRootView().findViewById(headerPlusId);
            if (headerPlus == null || !headerPlus.isShown() || headerPlus.getWidth() == 0
                    || addButton.getWidth() == 0) return true;
            headerPlus.getLocationInWindow(addLocation);
            float targetCenter = addLocation[0] + headerPlus.getWidth() / 2f;
            getLocationInWindow(addLocation);
            float center = targetCenter - addLocation[0];
            float buttonCenter = addButton.getLeft() + addButton.getWidth() / 2f;
            float offset = center - buttonCenter;
            if (addButton.getTranslationX() != offset) addButton.setTranslationX(offset);
            return true;
        };

        void alignAddButton(Button button) {
            addButton = button;
            headerPlusId = getResources().getIdentifier("action_bar_plus_btn", "id", getContext().getPackageName());
        }

        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            if (headerPlusId != 0) getViewTreeObserver().addOnPreDrawListener(alignPlus);
        }

        @Override protected void onDetachedFromWindow() {
            if (headerPlusId != 0) getViewTreeObserver().removeOnPreDrawListener(alignPlus);
            stopMomentum();
            if (velocity != null) { velocity.recycle(); velocity = null; }
            super.onDetachedFromWindow();
        }

        FolderTabBar(Context context, HorizontalScrollView scroller) {
            super(context);
            this.scroller = scroller;
            momentum = new android.widget.OverScroller(context);
            android.view.ViewConfiguration config = android.view.ViewConfiguration.get(context);
            touchSlop = config.getScaledTouchSlop();
            minFlingVelocity = config.getScaledMinimumFlingVelocity();
            maxFlingVelocity = config.getScaledMaximumFlingVelocity();
        }

        @Override public boolean dispatchTouchEvent(MotionEvent event) {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                downX = event.getX();
                downY = event.getY();
                stopMomentum();
                View items = scroller.getChildAt(0);
                items.animate().cancel();
                items.setScaleX(1f);
                items.setScaleY(1f);
                if (velocity != null) velocity.recycle();
                velocity = android.view.VelocityTracker.obtain();
                startScroll = scroller.getScrollX();
                tracking = true;
                dragging = false;
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
            }
            if (velocity != null) velocity.addMovement(event);
            boolean handled = super.dispatchTouchEvent(event);
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                if (dragging) releaseScroll(action == MotionEvent.ACTION_UP);
                if (velocity != null) { velocity.recycle(); velocity = null; }
                tracking = false;
                dragging = false;
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
            }
            return handled;
        }

        @Override public void requestDisallowInterceptTouchEvent(boolean disallowIntercept) {
            if (!tracking) super.requestDisallowInterceptTouchEvent(disallowIntercept);
        }

        @Override public boolean onInterceptTouchEvent(MotionEvent event) {
            if (!tracking || event.getActionMasked() != MotionEvent.ACTION_MOVE) return super.onInterceptTouchEvent(event);
            float dx = event.getX() - downX;
            if (Math.abs(dx) <= touchSlop || Math.abs(dx) <= Math.abs(event.getY() - downY)) return false;
            dragging = true;
            scrollWithFinger(dx);
            return true;
        }

        @Override public boolean onTouchEvent(MotionEvent event) {
            if (!tracking) return super.onTouchEvent(event);
            if (event.getActionMasked() == MotionEvent.ACTION_MOVE) {
                float dx = event.getX() - downX;
                if (dragging || (Math.abs(dx) > touchSlop && Math.abs(dx) > Math.abs(event.getY() - downY))) {
                    dragging = true;
                    scrollWithFinger(dx);
                }
            }
            return true;
        }

        private void scrollWithFinger(float dx) {
            int target = startScroll - Math.round(dx);
            scroller.scrollTo(target, 0);
            View items = scroller.getChildAt(0);
            int width = scroller.getWidth();
            if (width == 0 || items.getHeight() == 0) return;
            int residual = target - scroller.getScrollX();
            float stretch = GlassTabIndicator.stretch(width, Math.abs((float) residual));
            items.setPivotX(scroller.getScrollX() + (residual > 0 ? width : 0));
            items.setPivotY(items.getHeight() / 2f);
            items.setScaleX(1f + stretch / width);
            items.setScaleY(1f - GlassTabIndicator.squeeze(items.getHeight() / 2f, stretch) / items.getHeight());
        }

        private void releaseScroll(boolean fling) {
            scroller.getChildAt(0).animate().scaleX(1f).scaleY(1f).setDuration(220)
                .setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
            if (!fling || velocity == null) return;
            velocity.computeCurrentVelocity(1000, maxFlingVelocity);
            float speed = -velocity.getXVelocity();
            if (Math.abs(speed) < minFlingVelocity) return;
            View items = scroller.getChildAt(0);
            int end = Math.max(0, items.getWidth() - scroller.getWidth()
                + scroller.getPaddingLeft() + scroller.getPaddingRight());
            momentum.fling(scroller.getScrollX(), 0, Math.round(speed), 0, 0, end, 0, 0);
            postOnAnimation(advanceMomentum);
        }

        private void advanceMomentum() {
            if (!momentum.computeScrollOffset()) return;
            scroller.scrollTo(momentum.getCurrX(), 0);
            if (!momentum.isFinished()) postOnAnimation(advanceMomentum);
        }

        private void stopMomentum() {
            removeCallbacks(advanceMomentum);
            momentum.forceFinished(true);
        }
    }

    private static void compactFilter(Object screen, LinearLayout strip) throws ReflectiveOperationException {
        View filter = (View) screen.getClass().getField("S1").get(screen);
        if (filter == null || !(filter.getParent() instanceof View)) return;
        View filterFrame = (View) filter.getParent();
        if (!(filterFrame.getParent() instanceof LinearLayout)) return;
        LinearLayout filterRow = (LinearLayout) filterFrame.getParent();
        if (!(filterRow.getParent() instanceof LinearLayout)) return;
        LinearLayout controls = (LinearLayout) filterRow.getParent();
        if (controls.getParent() != strip) return;
        filterFrame.setVisibility(View.GONE);
        if (!(filterRow.getLayoutParams() instanceof LinearLayout.LayoutParams)
                || !(controls.getLayoutParams() instanceof LinearLayout.LayoutParams)) return;

        // The original filter column reserves four of the ten layout weight units.
        LinearLayout.LayoutParams rowParams = (LinearLayout.LayoutParams) filterRow.getLayoutParams();
        rowParams.width = ViewGroup.LayoutParams.WRAP_CONTENT;
        filterRow.setLayoutParams(rowParams);
        LinearLayout.LayoutParams columnParams = (LinearLayout.LayoutParams) controls.getLayoutParams();
        columnParams.width = ViewGroup.LayoutParams.WRAP_CONTENT;
        columnParams.weight = 0;
        if (app.template.extension.zalo.settings.NezumiPrefs.softBlur(strip.getContext())) {
            columnParams.width = 0;
            columnParams.setMarginStart(0);
            columnParams.setMarginEnd(0);
        }
        controls.setLayoutParams(columnParams);
    }

    private static final int[] UNDERLINES = {0xFF2868C5, 0xFF24754D, 0xFFA55718, 0xFF784BB5, 0xFF9A4265, 0xFF16727A, 0xFF76600C, 0xFF53647A};
    private static final int[] BACKGROUNDS = {0xFFDFEDFF, 0xFFE0F4E8, 0xFFFFEAD5, 0xFFF1E4FD, 0xFFFFE5EF, 0xFFDDF5F6, 0xFFFFF3C8, 0xFFE4EAF3};

    private static int visibleCount(SharedPreferences prefs) {
        return Math.max(0, Math.min(COUNT, prefs.getInt("visible_count", 1)));
    }

    private static int colorIndex(SharedPreferences prefs, int folder) {
        return Math.max(0, Math.min(COUNT - 1, prefs.getInt("color:" + folder, folder)));
    }

    private static void writeFolder(SharedPreferences.Editor edit, SharedPreferences prefs, int from, int to) {
        edit.putString("folder:" + to, name(prefs, from));
        edit.putStringSet("members:" + to, members(prefs, from));
        edit.putInt("color:" + to, colorIndex(prefs, from));
    }

    private static void bindManage(View tab, SharedPreferences prefs, int folder, Runnable refresh) {
        tab.setOnLongClickListener(view -> {
            Activity activity = ZaloEnv.activityOf(tab.getContext());
            if (activity == null || activity.isFinishing() || activity.isDestroyed()) return false;
            rename(activity, prefs, folder, refresh);
            return true;
        });
    }

    private static void populateSortRows(Activity activity, SharedPreferences prefs, Runnable refresh,
                                         ScrollView scroll, LinearLayout rows, Set<Integer> selected,
                                         Button selectAll, Button delete, int[] editing) {
        selectAll.setVisibility(selected.isEmpty() ? View.GONE : View.VISIBLE);
        delete.setVisibility(selected.isEmpty() ? View.GONE : View.VISIBLE);
        LinearLayout footer = (LinearLayout) delete.getParent();
        footer.getChildAt(3).setVisibility(selected.isEmpty() ? View.VISIBLE : View.GONE);
        rows.removeAllViews();
        int count = visibleCount(prefs);
        for (int index = 0; index < count; index++) {
            final int folder = index;
            LinearLayout row = new LinearLayout(activity);
            row.setGravity(android.view.Gravity.CENTER_VERTICAL);
            boolean dark = ZaloUi.isDarkMode(activity);
            int color = colorIndex(prefs, folder);
            row.setBackground(frostedGlass(activity, UNDERLINES[color], selected.contains(folder), dark, false));
            TextView label = new TextView(activity);
            label.setText(name(prefs, folder));
            label.setTextSize(15);
            label.setTextColor(dark ? BACKGROUNDS[color] : 0xFF22334A);
            label.setSingleLine(true);
            label.setEllipsize(android.text.TextUtils.TruncateAt.END);
            label.setPadding(dp(activity, 12), 0, 0, 0);
            TextView handle = new TextView(activity);
            handle.setText("☰");
            handle.setTextColor(dark ? 0xFFDCE9FA : 0xFF354457);
            handle.setTextSize(22);
            handle.setGravity(android.view.Gravity.CENTER);
            handle.setContentDescription("Kéo để sắp xếp " + name(prefs, folder));
            row.addView(handle, new LinearLayout.LayoutParams(dp(activity, 48), -1));
            LinearLayout.LayoutParams placement = new LinearLayout.LayoutParams(-1, dp(activity, 48));
            placement.bottomMargin = dp(activity, 4);
            row.addView(label, new LinearLayout.LayoutParams(0, -2, 1));
            rows.addView(row, placement);
            if (!selected.isEmpty()) {
                android.widget.CheckBox tick = new android.widget.CheckBox(activity);
                tick.setButtonDrawable(0);
                tick.setText(selected.contains(folder) ? "●" : "○");
                tick.setTextSize(22);
                tick.setContentDescription("Chọn " + name(prefs, folder));
                tick.setChecked(selected.contains(folder));
                row.addView(tick, new LinearLayout.LayoutParams(dp(activity, 48), -1));
                tick.setOnClickListener(view -> {
                    if (tick.isChecked()) selected.add(folder); else selected.remove(folder);
                    rows.post(() -> populateSortRows(activity, prefs, refresh, scroll, rows, selected, selectAll, delete, editing));
                });
                continue;
            }
            label.setOnLongClickListener(view -> {
                selected.add(folder);
                rows.post(() -> populateSortRows(activity, prefs, refresh, scroll, rows, selected, selectAll, delete, editing));
                return true;
            });

            handle.setOnTouchListener(new View.OnTouchListener() {
                float startY;
                int target;
                int startScroll;

                @Override public boolean onTouch(View view, MotionEvent event) {
                    switch (event.getActionMasked()) {
                        case MotionEvent.ACTION_DOWN:
                            scroll.requestDisallowInterceptTouchEvent(true);
                            startY = event.getRawY();
                            startScroll = scroll.getScrollY();
                            target = folder;
                            row.setTranslationZ(dp(activity, 8));
                            return true;
                        case MotionEvent.ACTION_MOVE:
                            int[] bounds = new int[2];
                            scroll.getLocationOnScreen(bounds);
                            int edge = dp(activity, 24);
                            if (event.getRawY() < bounds[1] + edge) scroll.scrollBy(0, -edge);
                            else if (event.getRawY() > bounds[1] + scroll.getHeight() - edge) {
                                scroll.scrollBy(0, edge);
                            }
                            float shift = event.getRawY() - startY + scroll.getScrollY() - startScroll;
                            int stride = dp(activity, 48) + dp(activity, 4);
                            target = Math.max(0, Math.min(count - 1, folder + Math.round(shift / stride)));
                            row.setTranslationY(Math.max(-folder * stride, Math.min((count - 1 - folder) * stride, shift)));
                            for (int i = 0; i < count; i++) {
                                if (i == folder) continue;
                                int offset = i > folder && i <= target ? -stride : i < folder && i >= target ? stride : 0;
                                rows.getChildAt(i).setTranslationY(offset);
                            }
                            return true;
                        case MotionEvent.ACTION_CANCEL:
                        case MotionEvent.ACTION_UP:
                            scroll.requestDisallowInterceptTouchEvent(false);
                            row.setTranslationZ(0);
                            for (int i = 0; i < rows.getChildCount(); i++) {
                                rows.getChildAt(i).setTranslationY(0);
                            }
                            if (event.getActionMasked() == MotionEvent.ACTION_UP && target != folder) {
                                if (editing[0] == folder) editing[0] = target;
                                else if (editing[0] >= Math.min(folder, target) && editing[0] <= Math.max(folder, target)) {
                                    editing[0] += target > folder ? -1 : 1;
                                }
                                moveFolder(prefs, folder, target, refresh);
                                // Removing the touched row can dispatch ACTION_CANCEL inside ACTION_UP.
                                rows.post(() -> {
                                    if (rows.isAttachedToWindow()) {
                                        populateSortRows(activity, prefs, refresh, scroll, rows, selected, selectAll, delete, editing);
                                    }
                                });
                            }
                            return true;
                        default:
                            return true;
                    }
                }
            });
        }
    }

    private static void moveFolder(SharedPreferences prefs, int folder, int target, Runnable refresh) {
        if (target == folder) return;
        int step = target > folder ? 1 : -1;
        SharedPreferences.Editor edit = prefs.edit();
        for (int index = folder; index != target; index += step) {
            writeFolder(edit, prefs, index + step, index);
        }
        writeFolder(edit, prefs, folder, target);
        edit.apply();

        Object screen = messageScreen.get();
        Integer active = ACTIVE.get(screen);
        if (active != null && active == folder) {
            ACTIVE.put(screen, target);
        } else if (active != null && active >= Math.min(folder, target)
                && active <= Math.max(folder, target)) {
            ACTIVE.put(screen, active - step);
        }
        refresh.run();
    }

    private static void populateTabs(Context context, Object screen, SharedPreferences prefs, LinearLayout tabs) {
        tabs.removeAllViews();
        int count = visibleCount(prefs);
        float density = context.getResources().getDisplayMetrics().density;
        for (int index = 0; index < count; index++) {
            final int folder = index;
            FolderTab tab = new FolderTab(context);
            tab.setAllCaps(false);
            tab.setMinWidth(0);
            tab.setMaxLines(1);
            tab.setHorizontallyScrolling(false);
            tab.setMaxWidth(dp(context, 116));
            tab.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
            tab.setContentDescription(name(prefs, folder));

            tab.setTextColor(0xFF22334A);
            tab.setText(name(prefs, folder));
            tab.setTag(folder + 2);
            tab.setOnClickListener(view -> {
                Activity activity = ZaloEnv.activityOf(context);
                if (activity != null && !activity.isFinishing()) {
                    tab.sparkle();
                    selectFolder(screen, folder);
                    rebindColors(screen);
                    updateTabSelection(screen, tabs);
                }
            });
            bindManage(tab, prefs, folder, () -> populateTabs(context, screen, prefs, tabs));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(dp(context, 108), dp(context, 28));
            params.setMargins(dp(context, 2), Math.round(5 * density),
                dp(context, 2), Math.round(5 * density));
            tabs.addView(tab, params);
        }
        addNativeTab(context, screen, tabs, "Ưu tiên", 0);
        if (tabs.getParent() instanceof HorizontalScrollView
                && tabs.getParent().getParent() instanceof LinearLayout) {
            LinearLayout bar = (LinearLayout) tabs.getParent().getParent();
            Button add = (Button) bar.getChildAt(2);
            add.setVisibility(count < COUNT ? View.VISIBLE : View.GONE);
            add.setTextColor(ZaloUi.isDarkMode(context, bar) ? 0xFFE3E9F2 : 0xFF354457);
        }
        updateTabSelection(screen, tabs);
        tabs.post(() -> refreshMessages(screen));
    }

    private static void addNativeTab(Context context, Object screen, LinearLayout tabs, String name, int index) {
        FolderTab tab = new FolderTab(context);
        tab.setAllCaps(false);
        tab.setMinWidth(0);
        tab.setMaxLines(1);
        tab.setHorizontallyScrolling(false);

        tab.setText(name);
        tab.setTag(index);
        tab.setOnClickListener(view -> {
            try {
                View bar = (View) screen.getClass().getField("M1").get(screen);
                if (!bar.isEnabled()) return;
                java.lang.reflect.Method select = screen.getClass().getMethod("H7", int.class);
                boolean wasInFolder = ACTIVE.remove(screen) != null;
                tab.sparkle();
                select.invoke(screen, index);
                if (wasInFolder) {
                    refreshMessages(screen);
                    rebindColors(screen);
                }
                updateTabSelection(screen, tabs);
            } catch (ReflectiveOperationException | RuntimeException ignored) { }
        });
        bindManage(tab, prefs(context), index == 0 ? -3 : -4, () -> populateTabs(context, screen, prefs(context), tabs));
        LinearLayout.LayoutParams placement = new LinearLayout.LayoutParams(dp(context, 108), dp(context, 28));
        placement.setMargins(dp(context, 2), 0, dp(context, 2), 0);
        tabs.addView(tab, placement);
    }

    private static void updateTabSelection(Object screen, LinearLayout tabs) {
        Integer folder = ACTIVE.get(screen);
        int selected = folder == null ? 0 : folder == ALL ? ALL : folder + 2;
        if (folder == null) {
            try {
                selected = (Integer) screen.getClass().getMethod("m7").invoke(screen);
            } catch (ReflectiveOperationException | RuntimeException ignored) { }
        }
        boolean dark = ZaloUi.isDarkMode(tabs.getContext());
        for (int index = -1; index < tabs.getChildCount(); index++) {
            if (index == -1 && (!(tabs.getParent() instanceof View)
                    || !(((View) tabs.getParent()).getParent() instanceof LinearLayout))) continue;
            Button tab = index == -1 ? (Button) ((LinearLayout) ((View) tabs.getParent()).getParent()).findViewWithTag(ALL)
                : (Button) tabs.getChildAt(index);
            if (!(tab.getTag() instanceof Integer)) continue;
            int key = (Integer) tab.getTag();
            boolean active = key == selected;
            tab.setSelected(active);
            ((FolderTab) tab).setSelectedTextSize(active);
            if (active && tabs.getParent() != null && tabs.getParent().getParent() != null
                    && tabs.getParent().getParent().getParent() instanceof TabDockGlass) {
                ((TabDockGlass) tabs.getParent().getParent().getParent()).select(tab);
            }
            ((FolderTab) tab).applyFrost(key, active, dark);
            ((FolderTab) tab).centerLabel();
            tab.setForeground(null);
            tab.setTypeface(android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL), active ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
            boolean liquid = app.template.extension.zalo.settings.NezumiPrefs.glassEnabled(tabs.getContext(), app.template.extension.zalo.settings.NezumiPrefs.LIQUID_GLASS_TABS);
            if (!dark) tab.setTextColor(android.graphics.Color.BLACK);
            else if (active && liquid) tab.setTextColor(0xFFFFFFFF);
            else if (key == ALL) tab.setTextColor(!liquid ? 0xFFFFFFFF
                : dark ? 0xFFE3E9F2 : 0xFF354457);
            else if (key >= 2) tab.setTextColor(dark ? BACKGROUNDS[colorIndex(prefs(tabs.getContext()), key - 2)] : 0xFF22334A);
            else if (key < 2) tab.setTextColor(active ? (dark ? 0xFF83BFFF : 0xFF0058BC)
                : (dark ? 0xFFE3E9F2 : 0xFF354457));
        }
    }

    private static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    private static GradientDrawable rounded(Context context, int color, int radius) {
        GradientDrawable background = new GradientDrawable();
        background.setColor(color);
        background.setCornerRadius(dp(context, radius));
        return background;
    }

    private static void rename(Activity activity, SharedPreferences prefs, int folder, Runnable refresh) {
        Dialog dialog = new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        boolean dark = ZaloUi.isDarkMode(activity);
        int foreground = dark ? 0xFFE8EFFA : 0xFF14243C;
        int card = dark ? 0xFF273448 : 0xFFF1F6FE;
        int accent = dark ? 0xFF8ABFFF : 0xFF005CC8;

        LinearLayout panel = folderDialogPanel(activity, "Tuỳ chọn", dark);

        LinearLayout options = new LinearLayout(activity);
        options.setOrientation(LinearLayout.VERTICAL);
        options.setPadding(dp(activity, 16), dp(activity, 14), dp(activity, 16), dp(activity, 12));
        options.setFocusableInTouchMode(true);
        EditText nameInput = new EditText(activity);
        nameInput.setSingleLine(true);
        nameInput.setSelectAllOnFocus(true);
        nameInput.setFilters(new android.text.InputFilter[] {new android.text.InputFilter.LengthFilter(24)});
        int[] editing = {folder};
        nameInput.setText(folder >= 0 ? name(prefs, folder) : folder == ALL ? "Tất cả" : folder == -3 ? "Ưu tiên" : "Khác");
        nameInput.setEnabled(folder >= 0);
        nameInput.setHint("Tên tab");
        nameInput.setTextColor(foreground);
        nameInput.setHintTextColor(dark ? 0xFFAABAD1 : 0xFF526782);
        nameInput.setTextSize(16);
        nameInput.setMinHeight(dp(activity, 48));
        nameInput.setPadding(dp(activity, 12), dp(activity, 8), dp(activity, 12), dp(activity, 8));
        nameInput.setBackground(rounded(activity, card, 8));
        options.addView(nameInput, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout rows = new LinearLayout(activity);
        rows.setOrientation(LinearLayout.VERTICAL);
        rows.setPadding(0, dp(activity, 8), 0, 0);
        options.addView(rows);
        ScrollView scroll = new ScrollView(activity);
        scroll.addView(options);
        panel.addView(scroll, new LinearLayout.LayoutParams(-1, -2, 1));

        LinearLayout actions = new LinearLayout(activity);
        actions.setGravity(android.view.Gravity.END);
        actions.setPadding(dp(activity, 8), 0, dp(activity, 8), dp(activity, 6));
        Button cancel = dialogAction(activity, "Hủy", foreground);
        Button save = dialogAction(activity, "Lưu", accent);
        Button selectAll = dialogAction(activity, "Chọn tất cả", accent);
        Button delete = dialogAction(activity, "Xóa", dark ? 0xFFFF9B9B : 0xFFB52231);
        Set<Integer> selected = new HashSet<>();
        actions.addView(selectAll);
        actions.addView(delete);
        actions.addView(cancel);
        actions.addView(save);
        panel.addView(actions, new LinearLayout.LayoutParams(-1, dp(activity, 54)));
        selectAll.setSingleLine(true);
        delete.setSingleLine(true);
        save.setText(folder < 0 ? "Xong" : "Lưu");
        populateSortRows(activity, prefs, refresh, scroll, rows, selected, selectAll, delete, editing);
        cancel.setOnClickListener(view -> {
            if (selected.isEmpty()) dialog.dismiss();
            else {
                selected.clear();
                populateSortRows(activity, prefs, refresh, scroll, rows, selected, selectAll, delete, editing);
            }
        });
        selectAll.setOnClickListener(view -> {
            for (int index = 0; index < visibleCount(prefs); index++) selected.add(index);
            populateSortRows(activity, prefs, refresh, scroll, rows, selected, selectAll, delete, editing);
        });
        delete.setOnClickListener(view -> new AlertDialog.Builder(activity).setTitle("Xóa các tab đã chọn?")
            .setMessage("Hội thoại vẫn hiện trong Tất cả.")
            .setNegativeButton("Hủy", null).setPositiveButton("Xóa", (confirm, which) -> {
                int count = visibleCount(prefs);
                int destination = 0;
                SharedPreferences.Editor changes = prefs.edit();
                for (int index = 0; index < count; index++) {
                    if (!selected.contains(index)) writeFolder(changes, prefs, index, destination++);
                }
                for (int index = destination; index < count; index++) {
                    changes.remove("folder:" + index).remove("members:" + index).remove("color:" + index);
                }
                changes.putInt("visible_count", destination).apply();
                ACTIVE.put(messageScreen.get(), ALL);
                refresh.run();
                rebindColors(messageScreen.get());
                dialog.dismiss();
            }).show());
        save.setOnClickListener(view -> {
            if (editing[0] < 0) {
                dialog.dismiss();
                return;
            }
            String value = nameInput.getText().toString().trim();
            if (value.isEmpty()) {
                nameInput.setError("Nhập tên tab");
                return;
            }
            prefs.edit().putString("folder:" + editing[0], value).apply();
            refresh.run();
            dialog.dismiss();
        });
        dialog.setContentView(panel);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawableResource(android.R.color.transparent);
            window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                | android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        }
        options.requestFocus();
        dialog.show();
        sizeFolderDialog(activity, window);
    }

    private static LinearLayout folderDialogPanel(Activity activity, String heading, boolean dark) {
        LinearLayout panel = new LinearLayout(activity);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(rounded(activity, dark ? 0xFF20262E : 0xFFFFFFFF, 12));
        panel.setClipToOutline(true);
        TextView title = new TextView(activity);
        title.setText(heading);
        title.setTextSize(16);
        title.setTextColor(0xFFFFFFFF);
        title.setGravity(android.view.Gravity.CENTER_VERTICAL);
        title.setPadding(dp(activity, 16), 0, dp(activity, 16), 0);
        title.setBackgroundColor(dark ? 0xFF173C65 : 0xFF0063D3);
        panel.addView(title, new LinearLayout.LayoutParams(-1, dp(activity, 48)));
        return panel;
    }

    private static void sizeFolderDialog(Activity activity, Window window) {
        if (window == null) return;
        int available = activity.getWindow().getDecorView().getWidth();
        if (available <= 0) available = activity.getResources().getDisplayMetrics().widthPixels;
        window.setLayout(Math.min(available - dp(activity, 32), dp(activity, 390)), -2);
    }

    private static Button dialogAction(Context context, String label, int color) {
        Button button = new Button(context, null, android.R.attr.borderlessButtonStyle);
        button.setAllCaps(false);
        button.setText(label);
        button.setTextColor(color);
        button.setMinHeight(dp(context, 48));
        return button;
    }

    private static final class SortIcon extends android.graphics.drawable.Drawable {
        private final android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final int size;

        SortIcon(Context context, int color) {
            size = dp(context, 20);
            paint.setColor(color);
            paint.setStrokeWidth(1.8f);
            paint.setStrokeCap(android.graphics.Paint.Cap.ROUND);
        }

        @Override public void draw(android.graphics.Canvas canvas) {
            android.graphics.Rect box = getBounds();
            int save = canvas.save();
            canvas.translate(box.left, box.top);
            canvas.scale(box.width() / 24f, box.height() / 24f);
            canvas.drawLine(4, 6, 20, 6, paint);
            canvas.drawLine(4, 12, 16, 12, paint);
            canvas.drawLine(4, 18, 12, 18, paint);
            canvas.restoreToCount(save);
        }

        @Override public int getIntrinsicWidth() { return size; }
        @Override public int getIntrinsicHeight() { return size; }
        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
        @Override public void setColorFilter(android.graphics.ColorFilter filter) { paint.setColorFilter(filter); }
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }

    private static final class FolderIcon extends android.graphics.drawable.Drawable {
        private final android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final int size;

        FolderIcon(Context context) {
            size = dp(context, 22);
            paint.setColor(ZaloUi.isDarkMode(context) ? 0xFFE3E9F2 : 0xFF354457);
            paint.setStyle(android.graphics.Paint.Style.STROKE);
            paint.setStrokeWidth(1.7f);
            paint.setStrokeCap(android.graphics.Paint.Cap.ROUND);
            paint.setStrokeJoin(android.graphics.Paint.Join.ROUND);
        }

        @Override public void draw(android.graphics.Canvas canvas) {
            android.graphics.Rect box = getBounds();
            int save = canvas.save();
            canvas.translate(box.left, box.top);
            canvas.scale(box.width() / 24f, box.height() / 24f);
            android.graphics.Path path = new android.graphics.Path();
            path.moveTo(3, 7);
            path.lineTo(9, 7);
            path.lineTo(11.5f, 9.5f);
            path.lineTo(21, 9.5f);
            path.lineTo(21, 19.5f);
            path.lineTo(3, 19.5f);
            path.close();
            canvas.drawPath(path, paint);
            canvas.drawLine(10, 14.5f, 15, 14.5f, paint);
            canvas.drawLine(12.5f, 12, 12.5f, 17, paint);
            canvas.restoreToCount(save);
        }

        @Override public int getIntrinsicWidth() { return size; }
        @Override public int getIntrinsicHeight() { return size; }
        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
        @Override public void setColorFilter(android.graphics.ColorFilter filter) { paint.setColorFilter(filter); }
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }

    private static final String MENU_ACTION = "zen_conversation_folders";

    @SuppressWarnings("unchecked")
    public static java.util.List<?> addMenuAction(java.util.List<?> items, Object screen, Object model) {
        if (!enabledForProcess || items == null || model == null || !screen.getClass().getName().equals(
                "com.zing.zalo.ui.maintab.msg.TabMsgContextMenuView")) return items;
        try {
            ClassLoader loader = screen.getClass().getClassLoader();
            Class<?> type = Class.forName("o7j", false, loader);
            Class<?> details = Class.forName("ly8", false, loader);
            Class<?> item = Class.forName("l7j", false, loader);
            Object view = screen.getClass().getField("M1").get(screen);
            Object owner = messageScreen.get();
            if (!(view instanceof View) && owner != null) view = owner.getClass().getField("M1").get(owner);
            FolderIcon icon = view instanceof View ? new FolderIcon(((View) view).getContext()) : null;
            Object action = item.getConstructor(int.class, android.graphics.drawable.Drawable.class,
                CharSequence.class, CharSequence.class, boolean.class, type, String.class, details)
                .newInstance(-1, icon,
                    "Chuyển sang tab…", "", false, type.getField("NORMAL").get(null),
                    MENU_ACTION, null);
            java.util.List<Object> result = new ArrayList<>(items);
            result.add(0, action);
            return result;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            return items;
        }
    }

    public static boolean handleMenuAction(Object screen) {
        if (!enabledForProcess) return false;
        try {
            Object item = screen.getClass().getField("I1").get(screen);
            if (item == null || !MENU_ACTION.equals(item.getClass().getMethod("b").invoke(item))) return false;
            Object model = screen.getClass().getField("E1").get(screen);
            if (model == null) return false;
            String contact = (String) model.getClass().getMethod("e").invoke(model);
            long thread = (Long) model.getClass().getMethod("f").invoke(model);
            String id = conversationId(model);
            if (id.isEmpty()) id = contact != null && !contact.isEmpty() ? contact : thread > 0 ? Long.toString(thread) : "";
            final String conversation = id;
            Object popup = screen.getClass().getField("M1").get(screen);
            if (id == null || id.isEmpty() || !(popup instanceof View)) return false;
            Activity activity = ZaloEnv.activityOf(((View) popup).getContext());
            if (activity == null || activity.isFinishing() || activity.isDestroyed()) return false;
            classify(activity, (View) popup, screen, conversation);
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            return false;
        }
    }

    public static boolean hideNativeMoveAction() {
        return enabledForProcess;
    }

    private static void classify(Activity activity, View anchor, Object menu, String id) {
        SharedPreferences prefs = prefs(activity);
        int count = visibleCount(prefs);
        boolean dark = ZaloUi.isDarkMode(activity);
        LinearLayout panel = folderDialogPanel(activity, "Chuyển sang tab…", dark);
        LinearLayout choices = new LinearLayout(activity);
        choices.setOrientation(LinearLayout.VERTICAL);
        choices.setPadding(dp(activity, 12), dp(activity, 10), dp(activity, 12), dp(activity, 8));
        ScrollView scroll = new ScrollView(activity);
        scroll.addView(choices);
        panel.addView(scroll, new LinearLayout.LayoutParams(-1, -2, 1));

        View decor = activity.getWindow().getDecorView();
        android.graphics.Rect usable = new android.graphics.Rect();
        decor.getWindowVisibleDisplayFrame(usable);
        int margin = dp(activity, 8);
        int width = Math.min(dp(activity, 250), usable.width() - 2 * margin);
        int height = Math.min(dp(activity, 66 + 54 * Math.max(1, count)), usable.height() - 2 * margin);
        if (width <= 0 || height <= 0) return;
        FolderPopup popup = new FolderPopup(panel, choices, width, height);
        popup.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT));
        popup.setElevation(dp(activity, 10));
        popup.setOutsideTouchable(true);
        if (android.os.Build.VERSION.SDK_INT >= 29) popup.setTouchModal(true);
        int current = assignedFolder(prefs, id);
        for (int index = 0; index < count; index++) {
            final int destination = index;
            int color = colorIndex(prefs, index);
            Button choice = dialogAction(activity, name(prefs, index), dark ? BACKGROUNDS[color] : 0xFF22334A);
            choice.setGravity(android.view.Gravity.START | android.view.Gravity.CENTER_VERTICAL);
            choice.setPadding(dp(activity, 12), 0, dp(activity, 12), 0);
            choice.setSingleLine(true);
            choice.setEllipsize(android.text.TextUtils.TruncateAt.END);
            choice.setSelected(index == current);
            choice.setBackground(frostedGlass(activity, UNDERLINES[color], index == current, dark, false));
            choice.setCompoundDrawablesRelativeWithIntrinsicBounds(new FolderIcon(activity), null, null, null);
            choice.setCompoundDrawablePadding(dp(activity, 8));
            LinearLayout.LayoutParams row = new LinearLayout.LayoutParams(-1, dp(activity, 48));
            row.bottomMargin = dp(activity, 6);
            choices.addView(choice, row);
            choice.setOnClickListener(view -> {
                if (popup.closing) return;
                SharedPreferences.Editor edit = prefs.edit();
                for (int folder = 0; folder < visibleCount(prefs); folder++) {
                    Set<String> members = members(prefs, folder);
                    if (folder == destination) members.add(id); else members.remove(id);
                    edit.putStringSet("members:" + folder, members);
                }
                edit.apply();
                popup.setOnDismissListener(() -> {
                    try {
                        menu.getClass().getMethod("J4").invoke(menu);
                    } catch (ReflectiveOperationException | RuntimeException ignored) { }
                    Object screen = messageScreen.get();
                    refreshMessages(screen);
                    rebindColors(screen);
                });
                popup.dismiss();
            });
        }
        if (count == 0) {
            TextView empty = new TextView(activity);
            empty.setText("Chưa có tab tùy chỉnh");
            empty.setTextColor(dark ? 0xFFE8EFFA : 0xFF14243C);
            empty.setPadding(dp(activity, 8), dp(activity, 10), dp(activity, 8), 0);
            choices.addView(empty);
        }

        int[] position = new int[2];
        anchor.getLocationOnScreen(position);
        int right = position[0] + anchor.getWidth() + margin;
        int x = Math.max(usable.left + margin, Math.min(right, usable.right - width - margin));
        int y = Math.max(usable.top + margin, Math.min(position[1], usable.bottom - height - margin));
        int[] root = new int[2];
        decor.getLocationOnScreen(root);
        popup.open(decor, x - root[0], y - root[1]);
    }

    private static final class FolderPopup extends android.widget.PopupWindow {
        private final View panel;
        private final LinearLayout choices;
        private final boolean animate;
        private boolean closing;
        private final Runnable finishDismiss = () -> FolderPopup.super.dismiss();

        FolderPopup(View panel, LinearLayout choices, int width, int height) {
            super(panel, width, height, true);
            this.panel = panel;
            this.choices = choices;
            animate = android.animation.ValueAnimator.areAnimatorsEnabled();
            setAnimationStyle(0);
            setEnterTransition(null);
            setExitTransition(null);
        }

        void open(View decor, int x, int y) {
            float offset = dp(panel.getContext(), 12);
            if (animate) {
                panel.setAlpha(0f);
                panel.setTranslationX(-offset);
                panel.setScaleX(.96f);
                panel.setScaleY(.96f);
                for (int index = 0; index < choices.getChildCount(); index++) {
                    View row = choices.getChildAt(index);
                    row.setAlpha(0f);
                    row.setTranslationX(-offset * .55f);
                }
            }
            showAtLocation(decor, android.view.Gravity.TOP | android.view.Gravity.LEFT, x, y);
            if (!animate) return;
            panel.post(() -> {
                if (closing || !isShowing()) return;
                panel.setPivotX(0);
                panel.setPivotY(panel.getHeight() * .22f);
                panel.animate().alpha(1f).translationX(0f).scaleX(1f).scaleY(1f)
                    .setDuration(240).setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
                for (int index = 0; index < choices.getChildCount(); index++) {
                    View row = choices.getChildAt(index);
                    row.animate().alpha(1f).translationX(0f).setStartDelay(Math.min(index, 5) * 26L)
                        .setDuration(170).setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
                }
            });
        }

        @Override public void dismiss() {
            if (closing || !isShowing()) return;
            closing = true;
            if (!animate || !panel.isAttachedToWindow()) {
                super.dismiss();
                return;
            }
            for (int index = 0; index < choices.getChildCount(); index++) {
                choices.getChildAt(index).animate().cancel();
            }
            panel.animate().cancel();
            panel.animate().alpha(0f).translationX(-dp(panel.getContext(), 10)).scaleX(.97f).scaleY(.97f)
                .setDuration(155).setInterpolator(new android.view.animation.AccelerateInterpolator())
                .withEndAction(finishDismiss).start();
        }
    }

    private static Set<String> members(SharedPreferences prefs, int folder) {
        return new HashSet<>(prefs.getStringSet("members:" + folder, Collections.emptySet()));
    }

    private static int assignedFolder(SharedPreferences prefs, String id) {
        for (int index = 0; index < visibleCount(prefs); index++) {
            if (members(prefs, index).contains(id)) return index;
        }
        return -1;
    }

    private static void selectFolder(Object screen, int folder) {
        ACTIVE.put(screen, folder);
        refreshMessages(screen);
    }

    private static void refreshMessages(Object screen) {
        if (screen == null) return;
        try {
            screen.getClass().getMethod("T6").invoke(screen);
        } catch (ReflectiveOperationException | RuntimeException ignored) { }
    }

    public static List<?> filterRows(Object adapter, List<?> original) {
        if (!enabledForProcess) return original;
        try {
            Object screen = adapter.getClass().getField("i").get(adapter);
            if (screen == null || screen != messageScreen.get()) return original;
            Context context = (Context) screen.getClass().getMethod("L4").invoke(screen);
            if (context == null) return original;
            latestRows.put(screen, new ArrayList<>(original));
            return rowsForFolder(screen, context, original, ACTIVE.getOrDefault(screen, -1));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            return original;
        }
    }

    private static final java.util.WeakHashMap<Object, List<?>> latestRows = new java.util.WeakHashMap<>();

    private static List<?> rowsForFolder(Object screen, Context context, List<?> original, int active) {
        SharedPreferences prefs = prefs(context);

        java.util.Map<String, Integer> assignments = folderAssignments(prefs);
        if (active == ALL) {
            List<?> all = allRows(screen);
            if (all.isEmpty()) return original;
            List<Object> merged = new ArrayList<>();
            Set<String> seen = new HashSet<>();
            for (Object row : all) {
                String id = conversationId(row);
                if (!id.isEmpty() && seen.add(id)) merged.add(row);
            }
            for (Object row : original) {
                String id = conversationId(row);
                if (id.isEmpty() || seen.add(id)) merged.add(row);
            }
            return merged;
        }
        if (assignments.isEmpty() && active < 0) return original;
        if (active < 0) {
            List<Object> result = new ArrayList<>(original.size());
            for (Object row : original) {
                if (!assignments.containsKey(conversationId(row))) result.add(row);
            }
            return result;
        }
        java.util.LinkedHashMap<String, Object> matching = new java.util.LinkedHashMap<>();
        for (Object row : original) addMatching(row, active, assignments, matching);
        if (!assignments.isEmpty()) {
            for (Object row : allRows(screen)) addMatching(row, active, assignments, matching);
        }
        return new ArrayList<>(matching.values());
    }

    private static List<?> allRows(Object screen) {
        try {
            ClassLoader loader = screen.getClass().getClassLoader();
            Object manager = Class.forName("s76", false, loader).getMethod("a").invoke(null);
            Object all = manager.getClass().getMethod("m").invoke(manager);
            return all instanceof List<?> ? (List<?>) all : Collections.emptyList();
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return Collections.emptyList();
        }
    }

    private static void watchUnread(HorizontalScrollView strip, Object screen, SharedPreferences prefs) {
        Runnable update = new Runnable() {
            @Override public void run() {
                if (!strip.isAttachedToWindow()) return;
                if (strip.isShown() && strip.getWindowVisibility() == View.VISIBLE) {
                    try {
                        applyUnreadCounts(strip, unreadTotals(screen, folderAssignments(prefs)));
                    } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) { }
                }
                strip.postDelayed(this, 1600);
            }
        };
        strip.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View view) { strip.post(update); }
            @Override public void onViewDetachedFromWindow(View view) { strip.removeCallbacks(update); }
        });
    }

    private static java.util.Map<String, Integer> folderAssignments(SharedPreferences prefs) {
        java.util.Map<String, Integer> assignments = new java.util.HashMap<>();
        for (int index = 0; index < visibleCount(prefs); index++) {
            for (String id : members(prefs, index)) assignments.putIfAbsent(id, index);
        }
        return assignments;
    }

    private static void applyUnreadCounts(HorizontalScrollView strip, int[] totals) {
        LinearLayout tabs = (LinearLayout) strip.getChildAt(0);
        LinearLayout bar = (LinearLayout) strip.getParent();
        ((FolderTab) bar.findViewWithTag(ALL)).setUnread(totals[COUNT + 2]);
        for (int index = 0; index < tabs.getChildCount(); index++) {
            if (!(tabs.getChildAt(index) instanceof FolderTab)) continue;
            FolderTab tab = (FolderTab) tabs.getChildAt(index);
            Object tag = tab.getTag();
            if (!(tag instanceof Integer)) continue;
            int key = (Integer) tag;
            if (key >= 0 && key < COUNT + 2) tab.setUnread(totals[key < 2 ? COUNT + key : key - 2]);
        }
    }

    private static android.graphics.drawable.Drawable frostedGlass(
            Context context, int color, boolean selected, boolean dark, boolean brightBlue) {
        int rgb = color & 0x00FFFFFF;
        int[] shade;
        if (brightBlue) {
            shade = dark ? new int[] {0xFF18365C, 0xFF102640}
                : new int[] {0xE60057D7, 0xF2004DBE};
        } else {
            int bottom = selected ? (dark ? 0x52000000 : 0x40000000) : (dark ? 0x36000000 : 0x26000000);
            shade = new int[] {(dark ? 0x1A000000 : 0x0C000000) | rgb, bottom | rgb};
        }
        GradientDrawable glass = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, shade);
        glass.setCornerRadius(dp(context, 18));
        glass.setStroke(dp(context, 1), dark ? (brightBlue ? 0x406EAAEF : 0x38000000 | rgb)
            : brightBlue ? 0x42FFFFFF : 0x39000000 | rgb);
        return new android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(dark || brightBlue ? 0x26FFFFFF : 0x19000000),
            glass, null);
    }

    private static final class TabDockGlass extends app.template.extension.zalo.navigation.liquidglass.LiquidGlassView {
        private final android.graphics.Paint lens = new android.graphics.Paint(3);
        private final android.graphics.Rect target = new android.graphics.Rect();
        private final android.graphics.Rect viewportBounds = new android.graphics.Rect();
        private final int[] dockPosition = new int[2];
        private final int[] childPosition = new int[2];

        private void locate(View child, android.graphics.Rect bounds) {
            getLocationInWindow(dockPosition);
            child.getLocationInWindow(childPosition);
            int left = childPosition[0] - dockPosition[0];
            int top = childPosition[1] - dockPosition[1];
            bounds.set(left, top, left + child.getWidth(), top + child.getHeight());
        }
        private final android.graphics.RectF previous = new android.graphics.RectF();
        private final android.graphics.RectF current = new android.graphics.RectF();
        private View selected;
        private View previewTab;
        private float swipeProgress;
        private float swipeCenter, swipeWidth, swipeLift;
        private long swipeFrame;
        private final android.graphics.Rect previewBounds = new android.graphics.Rect();

        void preview(View tab, float fraction) {
            if (previewTab == null && tab != null) swipeFrame = 0L;
            previewTab = tab;
            swipeProgress = fraction;
            invalidate();
        }

        void finishPreview() {
            if (previewTab == null) return;
            previewTab = null;
            previous.set(current);
            changedAt = android.os.SystemClock.uptimeMillis();
            invalidate();
        }
        private View conversationBackdrop;
        private boolean sampling;

        void setConversationBackdrop(View backdrop) {
            conversationBackdrop = backdrop;
        }
        private long changedAt;
        private final android.view.ViewTreeObserver.OnPreDrawListener syncBackdrop = () -> {
            boolean shouldSample = conversationBackdrop != null && conversationBackdrop.canScrollVertically(-1);
            if (sampling != shouldSample) {
                sampling = shouldSample;
                setBackdropSource(sampling ? conversationBackdrop : null);
            }
            return true;
        };

        void select(View tab) {
            if (selected == tab) return;
            previous.set(current);
            selected = tab;
            changedAt = android.os.SystemClock.uptimeMillis();
            if (tab.getParent() != null && tab.getParent().getParent() instanceof HorizontalScrollView) {
                tab.requestRectangleOnScreen(new android.graphics.Rect(0, 0, tab.getWidth(), tab.getHeight()), false);
            }
            invalidate();
        }

        @Override protected void onDraw(android.graphics.Canvas canvas) {
            super.onDraw(canvas);
            if (selected == null || selected.getWidth() == 0 || !selected.isShown()) return;
            locate(selected, target);
            float settleDuration = 4.6f * GlassTabIndicator.SETTLE_TAU_MS;
            float progress = previous.isEmpty() || !android.animation.ValueAnimator.areAnimatorsEnabled()
                ? 1f : Math.min(1f, (android.os.SystemClock.uptimeMillis() - changedAt) / settleDuration);
            float eased = progress >= 1f ? 1f : (1f - (float) Math.exp(-4.6f * progress)) / .989948f;
            current.set(previous.left + (target.left - previous.left) * eased,
                previous.top + (target.top - previous.top) * eased,
                previous.right + (target.right - previous.right) * eased,
                previous.bottom + (target.bottom - previous.bottom) * eased);
            int state = canvas.save();
            if (previewTab != null && previewTab.isShown() && android.animation.ValueAnimator.areAnimatorsEnabled()) {
                locate(previewTab, previewBounds);
                float nextLeft = Math.max(0, Math.min(getWidth() - previewBounds.width(), previewBounds.left));
                float center = target.exactCenterX()
                    + (nextLeft + previewBounds.width() / 2f - target.exactCenterX()) * swipeProgress;
                float width = target.width() + (previewBounds.width() - target.width()) * swipeProgress;
                long now = android.os.SystemClock.uptimeMillis();
                if (swipeFrame == 0L) {
                    swipeCenter = target.exactCenterX();
                    swipeWidth = target.width();
                    swipeLift = 0f;
                    swipeFrame = now - 16L;
                }
                float dt = Math.max(1f, Math.min(48f, now - swipeFrame));
                swipeFrame = now;
                float follow = 1f - (float) Math.exp(-dt / GlassTabIndicator.DRAG_TAU_MS);
                swipeCenter += (center - swipeCenter) * follow;
                swipeWidth += (width - swipeWidth) * follow;
                swipeLift += (1f - swipeLift) * (1f - (float) Math.exp(-dt / GlassTabIndicator.LIFT_TAU_MS));
                float travel = Math.abs(center - swipeCenter);
                float stretch = GlassTabIndicator.stretch(swipeWidth, travel);
                float grow = GlassTabIndicator.growth(swipeLift,
                    LiquidGlassNav.dpf(this, GlassTabIndicator.GROW_DP));
                float squeeze = GlassTabIndicator.squeeze(Math.max(0, target.top), stretch);
                float expanded = Math.min(getWidth(), swipeWidth + stretch + 2f * grow);
                float left = Math.max(0, Math.min(getWidth() - expanded, swipeCenter - expanded / 2f));
                current.set(left, Math.max(0, target.top + squeeze - .8f * grow),
                    left + expanded, Math.min(getHeight(), target.bottom - squeeze + .8f * grow));
                if (travel > .5f || Math.abs(width - swipeWidth) > .5f || swipeLift < .99f) postInvalidateOnAnimation();
            }
            if (previewTab == null && progress == 1f && selected.getParent().getParent() instanceof HorizontalScrollView) {
                View viewport = (View) selected.getParent().getParent();
                locate(viewport, viewportBounds);
                canvas.clipRect(viewportBounds);
            }
            boolean dark = ZaloUi.isDarkMode(getContext());
            float radius = current.height() / 2f;
            lens.setStyle(android.graphics.Paint.Style.FILL);
            lens.setColor(dark ? 0xB00755BE : 0x990068FF);
            if (progress < 1f) {
                lens.setColor(dark ? 0x337DC0FF : 0x553B95EC);
                canvas.drawRoundRect(current.left, current.top + dp(getContext(), 2),
                    current.right, current.bottom + dp(getContext(), 2), radius, radius, lens);
                lens.setColor(dark ? 0xB00755BE : 0x990068FF);
            }
            canvas.drawRoundRect(current, radius, radius, lens);
            lens.setStyle(android.graphics.Paint.Style.STROKE);
            lens.setStrokeWidth(dp(getContext(), 1));
            lens.setColor(dark ? 0x99A9D7FF : 0xBB99D0FF);
            canvas.drawRoundRect(current, radius, radius, lens);
            canvas.restoreToCount(state);
            if (progress < 1f) postInvalidateOnAnimation();
        }

        TabDockGlass(Context context) {
            super(context);
            setTag("zen_folder_tab_dock");
            setCornerRadius(dp(context, 18));
        }

        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            LiquidGlassNav.registerHeader(this);
            LiquidGlassNav.applyThemeEdge(this, ZaloUi.isDarkMode(getContext()));
            getViewTreeObserver().addOnPreDrawListener(syncBackdrop);
        }

        @Override protected void onDetachedFromWindow() {
            getViewTreeObserver().removeOnPreDrawListener(syncBackdrop);
            super.onDetachedFromWindow();
        }
    }

    private static final class FolderTab extends Button {
        private static final int LABEL_PADDING_DP = 6;
        private final android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private String badge = "";

        private long sparkleStart = -1;
        private final android.graphics.Path star = new android.graphics.Path();

        private final float baseTextSize;
        private final float selectedTextSize;

        FolderTab(Context context) {
            super(context, null, android.R.attr.borderlessButtonStyle);
            meteorPrefs = app.template.extension.zalo.settings.NezumiPrefs.of(context);
            if (app.template.extension.zalo.settings.NezumiPrefs.softBlur(context)) {
                setBackgroundTintList(null);
                setStateListAnimator(null);
            }
            setGravity(android.view.Gravity.CENTER);
            setIncludeFontPadding(false);
            setSingleLine(true);
            setEllipsize(android.text.TextUtils.TruncateAt.END);
            int contactSize = context.getResources().getIdentifier("f5", "dimen", context.getPackageName());
            if (contactSize != 0) setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,
                context.getResources().getDimension(contactSize));
            else setTextSize(13);
            baseTextSize = getTextSize();
            selectedTextSize = baseTextSize + android.util.TypedValue.applyDimension(
                android.util.TypedValue.COMPLEX_UNIT_SP, 1f, getResources().getDisplayMetrics());
            int inset = dp(context, LABEL_PADDING_DP);
            setPadding(inset, 0, inset, 0);
        }

        void setSelectedTextSize(boolean selected) {
            float size = selected ? selectedTextSize : baseTextSize;
            if (getTextSize() != size) setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, size);
        }

        void applyFrost(int key, boolean selected, boolean dark) {
            Context context = getContext();
            boolean liquid = app.template.extension.zalo.settings.NezumiPrefs.glassEnabled(context, app.template.extension.zalo.settings.NezumiPrefs.LIQUID_GLASS_TABS);
            int color = key == ALL ? (liquid ? 0xFF8793A3 : 0xFF0068FF) : key < 2 ? 0xFF53647A
                : UNDERLINES[colorIndex(prefs(context), key - 2)];
            if (selected && liquid) {
                setBackgroundColor(android.graphics.Color.TRANSPARENT);
                return;
            }
            if (app.template.extension.zalo.settings.NezumiPrefs.softBlur(context)) {
                android.graphics.drawable.GradientDrawable fill = new android.graphics.drawable.GradientDrawable();
                int alpha = dark ? 78 : 46;
                if (selected) {
                    int selectedLight = key >= 2 ? BACKGROUNDS[colorIndex(prefs(context), key - 2)] : 0xFFF0F8FF;
                    int selectedDark = key >= 2 ? android.graphics.Color.rgb(
                        (android.graphics.Color.red(color) + 73) / 2,
                        (android.graphics.Color.green(color) + 92) / 2,
                        (android.graphics.Color.blue(color) + 113) / 2) : 0xFF345A78;
                    fill.setColor(dark ? selectedDark : selectedLight);
                    fill.setStroke(dp(context, 1), (color & 0x00FFFFFF) | (dark ? 0xBB000000 : 0x99000000));
                } else {
                    fill.setColor((alpha << 24) | (color & 0x00FFFFFF));
                }
                setElevation(selected ? dp(context, 3) : 0f);
                fill.setCornerRadius(dp(context, 16));
                setBackground(fill);
            } else {
                setBackground(frostedGlass(context, color, selected, dark, key == ALL && !liquid));
            }
        }

        void setUnread(int unread) {
            String value = unread == 0 ? "" : unread > 99 ? "99+" : Integer.toString(unread);
            if (badge.equals(value)) return;
            badge = value;
            setContentDescription(unread == 0 ? getText() : getText() + ", " + unread + " tin nhắn chưa đọc");
            centerLabel();
            invalidate();
        }

        void centerLabel() {
            int inset = badge.isEmpty() ? dp(getContext(), LABEL_PADDING_DP) : dp(getContext(), 28) + 3;
            setPadding(inset, 0, inset, 0);
        }

        void sparkle() {
            if (!android.animation.ValueAnimator.areAnimatorsEnabled()) return;
            sparkleStart = android.os.SystemClock.uptimeMillis();
            postInvalidateOnAnimation();
        }

        private void drawSparkles(android.graphics.Canvas canvas) {
            if (sparkleStart < 0) return;
            long elapsed = android.os.SystemClock.uptimeMillis() - sparkleStart;
            if (elapsed >= 3000) {
                sparkleStart = -1;
                return;
            }
            float available = getWidth() - (badge.isEmpty() ? 0 : dp(getContext(), 24));
            for (int index = 0; index < 3; index++) {
                float pulse = (float) (0.45 + 0.55 * Math.pow(Math.sin((elapsed + 130 * index) / 180.0), 2));
                float radius = dp(getContext(), index == 1 ? 6 : 4) * pulse;
                float x = available * (0.18f + 0.30f * index);
                float y = getHeight() * (index == 1 ? 0.77f : 0.23f);
                star.reset();
                for (int point = 0; point < 8; point++) {
                    double angle = point * Math.PI / 4;
                    float length = (point % 2 == 0) ? radius : radius * 0.35f;
                    float px = x + (float) Math.cos(angle) * length;
                    float py = y + (float) Math.sin(angle) * length;
                    if (point == 0) star.moveTo(px, py); else star.lineTo(px, py);
                }
                star.close();
                paint.setColor(index == 1 ? 0xFFFFC127 : 0xFFFFDA63);
                paint.setAlpha((int) (255 * pulse * Math.min(1f, (3000 - elapsed) / 240f)));
                canvas.drawPath(star, paint);
            }
            postInvalidateOnAnimation();
        }

        private final android.graphics.PathMeasure meteorBorder = new android.graphics.PathMeasure();
        private final float[] meteorPoint = new float[2];
        private final int[] meteorLocation = new int[2];
        private int meteorX = Integer.MIN_VALUE;
        private long meteorStart;
        private final SharedPreferences meteorPrefs;
        private final SharedPreferences.OnSharedPreferenceChangeListener meteorListener = (prefs, key) -> {
            if (key == null || key.startsWith("zen_tab_meteor_")) {
                meteorStart = 0L;
                if (isSelected()) invalidate();
            }
        };

        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            meteorPrefs.registerOnSharedPreferenceChangeListener(meteorListener);
        }

        @Override protected void onDetachedFromWindow() {
            meteorPrefs.unregisterOnSharedPreferenceChangeListener(meteorListener);
            super.onDetachedFromWindow();
        }

        @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
            super.onSizeChanged(width, height, oldWidth, oldHeight);
            android.graphics.Path border = new android.graphics.Path();
            float inset = dp(getContext(), 2);
            float radius = (height - inset * 2f) / 2f;
            if (width > inset * 2f && radius > 0f) {
                border.addRoundRect(inset, inset, width - inset, height - inset, radius, radius,
                    android.graphics.Path.Direction.CW);
            }
            meteorBorder.setPath(border, true);
        }

        private void drawMeteor(android.graphics.Canvas canvas) {
            if (!isSelected() || !isShown() || !android.animation.ValueAnimator.areAnimatorsEnabled()
                    || !meteorPrefs.getBoolean(METEOR_ENABLED, true)) {
                meteorStart = 0L;
                return;
            }
            long now = android.os.SystemClock.uptimeMillis();
            getLocationInWindow(meteorLocation);
            if (meteorStart == 0 || meteorLocation[0] != meteorX) {
                meteorX = meteorLocation[0];
                meteorStart = now + 150L;
            }
            long elapsed = now - meteorStart;
            float length = meteorBorder.getLength();
            if (elapsed >= 0 && length > 0f) {
                int period = Math.max(1000, meteorPrefs.getInt(METEOR_PERIOD, METEOR_DEFAULT_PERIOD));
                int color = meteorPrefs.getInt(METEOR_COLOR, METEOR_DEFAULT_COLOR);
                int transparency = Math.max(0, Math.min(100,
                    meteorPrefs.getInt(METEOR_TRANSPARENCY, METEOR_DEFAULT_TRANSPARENCY)));
                float opacity = (100 - transparency) / 100f;
                float progress = (elapsed % period) / (float) period;
                for (int index = 11; index >= 0; index--) {
                    float distance = (progress + 1f - index * .00865f) % 1f * length;
                    if (!meteorBorder.getPosTan(distance, meteorPoint, null)) continue;
                    float radius = dp(getContext(), 3) * (1f - index * .065f);
                    paint.setColor(color);
                    paint.setAlpha(Math.round((255 - index * 19) * opacity));
                    canvas.drawCircle(meteorPoint[0], meteorPoint[1], radius, paint);
                    if (index == 0) {
                        star.reset();
                        float x = meteorPoint[0], y = meteorPoint[1];
                        float tip = dp(getContext(), 5);
                        star.moveTo(x - tip, y);
                        star.lineTo(x, y - tip);
                        star.lineTo(x + tip, y);
                        star.lineTo(x, y + tip);
                        star.close();
                        canvas.drawPath(star, paint);
                    }
                }
            }
            postInvalidateDelayed(32L);
        }

        @Override protected void onDraw(android.graphics.Canvas canvas) {
            super.onDraw(canvas);
            int state = canvas.save();
            canvas.translate(getScrollX(), getScrollY());
            drawSparkles(canvas);
            drawMeteor(canvas);
            if (badge.isEmpty()) {
                canvas.restoreToCount(state);
                return;
            }
            float radius = dp(getContext(), 9);
            float x = getWidth() - radius - dp(getContext(), 4) - 3, y = getHeight() / 2f;
            paint.setColor(0xFFD91F36);
            canvas.drawCircle(x, y, radius, paint);
            paint.setColor(0xFFFFFFFF);
            paint.setTextAlign(android.graphics.Paint.Align.CENTER);
            paint.setTextSize(dp(getContext(), badge.length() > 2 ? 8 : 10));
            canvas.drawText(badge, x, y - (paint.ascent() + paint.descent()) / 2, paint);
            canvas.restoreToCount(state);
        }
    }

    private static void rebindColors(Object screen) {
        if (screen == null) return;
        try {
            Object adapter = screen.getClass().getField("y2").get(screen);
            if (adapter != null) adapter.getClass().getMethod("s").invoke(adapter);
        } catch (ReflectiveOperationException | RuntimeException ignored) { }
    }

    private static final java.util.WeakHashMap<View, java.lang.ref.WeakReference<android.graphics.drawable.Drawable>> MARKS =
        new java.util.WeakHashMap<>();

    public static void bindFolderColor(View row, Object model) {
        if (!enabledForProcess) return;
        java.lang.ref.WeakReference<android.graphics.drawable.Drawable> reference = MARKS.remove(row);
        android.graphics.drawable.Drawable previous = reference == null ? null : reference.get();
        if (previous != null) row.getOverlay().remove(previous);
        Object screen = messageScreen.get();
        if (screen == null || ACTIVE.getOrDefault(screen, -1) != ALL) return;
        String id = conversationId(model);
        if (id.isEmpty()) return;
        SharedPreferences prefs = prefs(row.getContext());
        int folder = assignedFolder(prefs, id);
        if (folder < 0) return;
        int color = UNDERLINES[colorIndex(prefs, folder)];
        android.graphics.drawable.Drawable mark = new android.graphics.drawable.Drawable() {
            final android.graphics.Paint paint = new android.graphics.Paint();
            @Override public void draw(android.graphics.Canvas canvas) {
                int alpha = app.template.extension.zalo.settings.NezumiPrefs.softBlur(row.getContext()) ? 0x1C : 0x11;
                paint.setColor((color & 0x00FFFFFF) | (alpha << 24));
                int state = canvas.save();
                canvas.clipRect(0, 0, row.getWidth(), row.getHeight());
                canvas.drawRect(0, 0, row.getWidth(), row.getHeight(), paint);
                paint.setColor(color);
                canvas.drawRect(0, 0, dp(row.getContext(), 3), row.getHeight(), paint);
                canvas.restoreToCount(state);
            }
            @Override public void setAlpha(int alpha) {}
            @Override public void setColorFilter(android.graphics.ColorFilter filter) {}
            @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
        };
        mark.setBounds(0, 0, Math.max(1, row.getWidth()), Math.max(1, row.getHeight()));
        row.getOverlay().add(mark);
        MARKS.put(row, new java.lang.ref.WeakReference<>(mark));
    }

    private static int[] unreadTotals(Object screen, java.util.Map<String, Integer> assignments)
            throws ReflectiveOperationException {
        int[] totals = new int[COUNT + 3];
        ClassLoader loader = screen.getClass().getClassLoader();
        Object unreadStore = Class.forName("war", false, loader).getMethod("b").invoke(null);
        java.util.Map<?, ?> unread = (java.util.Map<?, ?>) unreadStore.getClass().getField("e").get(unreadStore);
        if (unread.isEmpty()) return totals;

        Object manager = Class.forName("s76", false, loader).getMethod("a").invoke(null);
        java.lang.reflect.Method nativeRows = manager.getClass().getMethod("v", int.class);
        java.util.Map<String, Integer> groups = new java.util.HashMap<>(assignments);
        for (int nativeIndex = 0; nativeIndex < 2; nativeIndex++) {
            Object result = nativeRows.invoke(manager, nativeIndex);
            if (!(result instanceof List<?>)) continue;
            for (Object row : (List<?>) result) {
                String id = conversationId(row);
                if (!id.isEmpty()) groups.putIfAbsent(id, COUNT + nativeIndex);
            }
        }

        for (java.util.Map.Entry<?, ?> entry : unread.entrySet()) {
            if (!(entry.getValue() instanceof Integer)) continue;
            int count = (Integer) entry.getValue();
            if (count <= 0) continue;
            Integer tab = groups.get(entry.getKey());
            if (tab == null) continue;
            totals[tab] = (int) Math.min(Integer.MAX_VALUE, (long) totals[tab] + count);
            totals[COUNT + 2] = (int) Math.min(Integer.MAX_VALUE, (long) totals[COUNT + 2] + count);
        }
        return totals;
    }

    private static void addMatching(Object row, int active, java.util.Map<String, Integer> assignments,
                                    java.util.Map<String, Object> result) {
        String id = conversationId(row);
        if (assignments.getOrDefault(id, -1) == active) result.putIfAbsent(id, row);
    }

    private static String conversationId(Object row) {
        if (row == null || !row.getClass().getName().equals("r24")) return "";
        try {
            Object item = row.getClass().getField("f").get(row);
            if (item != null) {
                String key = (String) item.getClass().getField("b").get(item);
                if (key != null && !key.isEmpty()) return key;
            }
            String profile = (String) row.getClass().getMethod("e").invoke(row);
            return profile == null ? "" : profile;
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return "";
        }
    }
}