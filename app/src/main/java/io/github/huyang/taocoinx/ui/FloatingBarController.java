package io.github.huyang.taocoinx.ui;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TabWidget;
import io.github.huyang.taocoinx.PrefsStore;
import io.github.huyang.taocoinx.State;
import io.github.huyang.taocoinx.ui.glass.GlassBackdropView;

import java.lang.ref.WeakReference;

/**
 * Applies the optional floating liquid-glass bottom bar directly onto Taobao's TBFragmentTabHost
 * while preserving original layout params so toggling OFF or hot-reloading restores cleanly.
 */
public final class FloatingBarController {
    private static final String TAG_GLASS = "taocoinx_bar_glass";
    private static final String TAG_GESTURE = "taocoinx_bar_gesture";

    private static WeakReference<Session> activeSession = new WeakReference<>(null);
    private static boolean prefListenerRegistered = false;

    private FloatingBarController() {}

    public static void ensurePrefListener() {
        if (prefListenerRegistered) return;
        prefListenerRegistered = true;
        PrefsStore.addListener(key -> {
            if (key == null) return;
            if (key.equals("*") || key.equals(State.KEY_FLOATING_BAR_ENABLED)
                || key.equals(State.KEY_THEME_MODE) || key.startsWith("fb_")) {
                Session s = activeSession.get();
                if (s != null) s.postSync();
            }
        });
    }

    public static void attachOrUpdate(ViewGroup tabHost) {
        if (tabHost == null) return;
        ensurePrefListener();
        Session s = activeSession.get();
        if (s == null || s.tabHost != tabHost) {
            if (s != null) s.detach();
            s = new Session(tabHost);
            activeSession = new WeakReference<>(s);
        }
        s.sync();
    }

    public static void notifySelection(ViewGroup tabHost) {
        Session s = activeSession.get();
        if (s != null && s.tabHost == tabHost) s.syncSelection();
    }

    public static void disposeForReload() {
        Session s = activeSession.get();
        activeSession.clear();
        if (s != null) s.detach();
    }

    private static final class Session {
        final ViewGroup tabHost;
        final Context ctx;
        final float density;

        private boolean applied = false;
        private ViewGroup origParent;
        private boolean origParentClipC = true, origParentClipP = true;
        private boolean origHostClipC = true, origHostClipP = true;
        private int origWidth, origHeight, origBottomMargin, origGravity;
        private View bgView;
        private int origBgVis = View.VISIBLE;
        private View pageContainer;
        private int origPageBottomMargin = -1;
        private TabWidget tabWidget;
        private GlassBackdropView glass;
        private FloatingTabGesture gesture;
        private final View.OnLayoutChangeListener layoutListener = (v, l, t, r, b, ol, ot, or, ob) -> {
            if (applied) {
                configureGlass();
                syncSelection();
            }
        };

        Session(ViewGroup tabHost) {
            this.tabHost = tabHost;
            this.ctx = tabHost.getContext();
            this.density = ctx.getResources().getDisplayMetrics().density;
        }

        void postSync() {
            tabHost.post(this::sync);
        }

        void sync() {
            boolean want = PrefsStore.getBool(State.appContext != null ? State.appContext : ctx,
                State.KEY_FLOATING_BAR_ENABLED, false);
            if (!want) {
                if (applied) restore();
                return;
            }
            if (!(tabHost.getParent() instanceof ViewGroup)) return;
            if (!applied) apply();
            updateGeometry();
            configureGlass();
            syncSelection();
        }

        private void apply() {
            origParent = (ViewGroup) tabHost.getParent();
            origParentClipC = origParent.getClipChildren();
            origParentClipP = origParent.getClipToPadding();
            origHostClipC = tabHost.getClipChildren();
            origHostClipP = tabHost.getClipToPadding();

            ViewGroup.LayoutParams rawLp = tabHost.getLayoutParams();
            if (rawLp instanceof FrameLayout.LayoutParams) {
                FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) rawLp;
                origWidth = lp.width;
                origHeight = lp.height;
                origBottomMargin = lp.bottomMargin;
                origGravity = lp.gravity;
            }

            // Locate sibling page container (#tbTabFragment) so content scrolls behind the glass bar
            int pageId = ctx.getResources().getIdentifier("tbTabFragment", "id", ctx.getPackageName());
            for (int i = 0; i < origParent.getChildCount(); i++) {
                View ch = origParent.getChildAt(i);
                if (ch != tabHost && (ch.getId() == pageId || (pageContainer == null && ch instanceof FrameLayout && ch.getHeight() > tabHost.getHeight() * 2))) {
                    pageContainer = ch;
                    break;
                }
            }
            if (pageContainer != null && pageContainer.getLayoutParams() instanceof ViewGroup.MarginLayoutParams) {
                ViewGroup.MarginLayoutParams mlp = (ViewGroup.MarginLayoutParams) pageContainer.getLayoutParams();
                origPageBottomMargin = mlp.bottomMargin;
                mlp.bottomMargin = 0;
                pageContainer.setLayoutParams(mlp);
            }

            // Hide default opaque background bar (#uik_navigation_tab_background)
            int bgId = ctx.getResources().getIdentifier("uik_navigation_tab_background", "id", ctx.getPackageName());
            if (bgId != 0) bgView = tabHost.findViewById(bgId);
            if (bgView != null) {
                origBgVis = bgView.getVisibility();
                bgView.setVisibility(View.INVISIBLE);
            }

            // Locate TabWidget (android:id/tabs)
            tabWidget = tabHost.findViewById(android.R.id.tabs);
            if (tabWidget == null) return;

            origParent.setClipChildren(false);
            origParent.setClipToPadding(false);
            tabHost.setClipChildren(false);
            tabHost.setClipToPadding(false);
            tabWidget.setClipChildren(false);
            tabWidget.setClipToPadding(false);
            if (tabWidget.getParent() instanceof ViewGroup) {
                ViewGroup wp = (ViewGroup) tabWidget.getParent();
                wp.setClipChildren(false);
                wp.setClipToPadding(false);
            }

            // Attach GlassBackdropView behind tab content & FloatingTabGesture overlay above it
            glass = new GlassBackdropView(ctx, tabWidget);
            glass.setTag(TAG_GLASS);
            glass.setSource(pageContainer);
            tabHost.addView(glass, 0, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            gesture = new FloatingTabGesture(tabWidget, glass);
            gesture.setTag(TAG_GESTURE);
            tabHost.addView(gesture, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            tabWidget.addOnLayoutChangeListener(layoutListener);
            applied = true;
            State.log("底栏悬浮液态玻璃已启用");
        }

        private void updateGeometry() {
            if (!applied || origParent == null || origParent.getWidth() <= 0) return;
            FloatingBarStyle st = FloatingBarStyle.read(State.appContext != null ? State.appContext : ctx);
            if (gesture != null) gesture.setHapticsEnabled(st.haptics);

            ViewGroup.LayoutParams rawLp = tabHost.getLayoutParams();
            if (rawLp instanceof FrameLayout.LayoutParams) {
                FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) rawLp;
                int w = Math.max(1, origParent.getWidth() * st.widthPct / 100);
                int h = Math.round(st.heightDp * density);
                int g = Math.round(st.gapDp * density);
                if (lp.width != w || lp.height != h || lp.bottomMargin != g
                    || lp.gravity != (Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL)) {
                    lp.width = w;
                    lp.height = h;
                    lp.bottomMargin = g;
                    lp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
                    tabHost.setLayoutParams(lp);
                }
            }
            // Shift inner TabWidget padding nicely so labels stay vertically centered
            if (tabWidget != null && tabWidget.getParent() instanceof LinearLayout) {
                ViewGroup.LayoutParams wlp = tabWidget.getLayoutParams();
                int targetH = Math.round(st.heightDp * density);
                if (wlp != null && wlp.height != targetH) {
                    wlp.height = targetH;
                    tabWidget.setLayoutParams(wlp);
                }
            }
        }

        private void configureGlass() {
            if (!applied || glass == null || tabWidget == null) return;
            int w = tabWidget.getWidth();
            int h = tabWidget.getHeight();
            if (w <= 0 || h <= 0) return;
            FloatingBarStyle st = FloatingBarStyle.read(State.appContext != null ? State.appContext : ctx);
            boolean isNight = UiStyle.isNight(ctx);
            glass.configure(w, h, st, isNight);
            float edge = 4f * density;
            glass.motion.setSelectionViewport(-tabHost.getLeft() + edge,
                (origParent != null ? origParent.getWidth() : w) - tabHost.getLeft() - edge);
            ViewGroup.LayoutParams rawLp = glass.getLayoutParams();
            if (rawLp instanceof FrameLayout.LayoutParams) {
                FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) rawLp;
                int m = -glass.getHalo();
                if (lp.leftMargin != m) {
                    lp.setMargins(m, m, m, m);
                    glass.setLayoutParams(lp);
                }
            }
        }

        void syncSelection() {
            if (!applied || gesture == null || tabWidget == null) return;
            View sel = null;
            for (int i = 0; i < tabWidget.getChildCount(); i++) {
                View c = tabWidget.getChildAt(i);
                if (c != null && c.getVisibility() == View.VISIBLE && c.isSelected()) {
                    sel = c;
                    break;
                }
            }
            gesture.select(sel);
        }

        private void restore() {
            if (!applied) return;
            try {
                if (tabWidget != null) tabWidget.removeOnLayoutChangeListener(layoutListener);
                if (gesture != null) {
                    gesture.close();
                    tabHost.removeView(gesture);
                    gesture = null;
                }
                if (glass != null) {
                    glass.close();
                    tabHost.removeView(glass);
                    glass = null;
                }
                if (bgView != null) {
                    bgView.setVisibility(origBgVis);
                    bgView = null;
                }
                if (pageContainer != null && origPageBottomMargin >= 0
                    && pageContainer.getLayoutParams() instanceof ViewGroup.MarginLayoutParams) {
                    ViewGroup.MarginLayoutParams mlp = (ViewGroup.MarginLayoutParams) pageContainer.getLayoutParams();
                    mlp.bottomMargin = origPageBottomMargin;
                    pageContainer.setLayoutParams(mlp);
                }
                if (tabHost.getLayoutParams() instanceof FrameLayout.LayoutParams) {
                    FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) tabHost.getLayoutParams();
                    lp.width = origWidth;
                    lp.height = origHeight;
                    lp.bottomMargin = origBottomMargin;
                    lp.gravity = origGravity;
                    tabHost.setLayoutParams(lp);
                }
                tabHost.setClipChildren(origHostClipC);
                tabHost.setClipToPadding(origHostClipP);
                if (origParent != null) {
                    origParent.setClipChildren(origParentClipC);
                    origParent.setClipToPadding(origParentClipP);
                }
                State.log("底栏悬浮液态玻璃已恢复默认");
            } catch (Throwable ignored) {}
            applied = false;
        }

        void detach() {
            restore();
        }
    }
}
