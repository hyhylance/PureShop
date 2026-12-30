package io.github.huyang.pureshop.ui;

import android.content.Context;
import android.graphics.Color;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.RelativeLayout;
import android.widget.TabWidget;
import io.github.huyang.pureshop.core.PrefsStore;
import io.github.huyang.pureshop.core.ReflectUtil;
import io.github.huyang.pureshop.core.State;
import io.github.huyang.pureshop.ui.glass.GlassBackdropView;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;

/**
 * Applies the floating liquid-glass bottom bar across all 3 shopping hosts:
 * - Taobao: TBFragmentTabHost (existing verified path)
 * - JD: NavBoxContainer / AiNavigationGroup (finds a non-ancestor fragment sibling as RenderNode
 *   source to avoid RenderNode cycles, hides native NavBgBlur, shadow & gray pill)
 * - PDD: PddTabView (overlay GlassBackdropView + FloatingTabGesture aligned identically via
 *   ALIGN_PARENT_BOTTOM | CENTER_HORIZONTAL, clears tab backgrounds & 1px divider, extends page)
 */
public final class FloatingBarController {
    public enum Mode { TAOBAO, JD, PDD, MEITUAN, ELE }

    private static final String TAG_GLASS = "pureshop_bar_glass";
    private static final String TAG_GESTURE = "pureshop_bar_gesture";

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

    /** Taobao entry (kept compatible with existing verified TabBarCleaner). */
    public static void attachOrUpdate(ViewGroup tabHost) {
        attachOrUpdate(Mode.TAOBAO, tabHost, null, null);
    }

    /** Generic entry for JD (NavBoxContainer + AiNavigationGroup) and PDD (PddTabView). */
    public static void attachOrUpdate(Mode mode, ViewGroup hostBar, ViewGroup tabRow, View sourceOverride) {
        if (hostBar == null) return;
        ensurePrefListener();
        Session s = activeSession.get();
        if (s == null || s.hostBar != hostBar || s.mode != mode) {
            if (s != null) s.detach();
            s = new Session(mode, hostBar, tabRow, sourceOverride);
            activeSession = new WeakReference<>(s);
        } else if (tabRow != null && s.tabRow == null) {
            s.tabRow = tabRow;
        }
        s.sync();
    }

    public static boolean needsAttach(ViewGroup hostBar) {
        if (hostBar == null) return false;
        Session s = activeSession.get();
        return s == null || s.hostBar != hostBar;
    }

    public static void notifySelection(ViewGroup hostBar) {
        Session s = activeSession.get();
        if (s != null && s.hostBar == hostBar) s.syncSelection();
    }

    public static void disposeForReload() {
        Session s = activeSession.get();
        activeSession.clear();
        if (s != null) s.detach();
    }

    /**
     * Synchronously applies final floating capsule geometry and hides JD native bar chrome
     * before frame 0 renders, preventing the visible big-to-small jump on cold start.
     */
    public static void preSizeJdBar(ViewGroup navBox) {
        if (navBox == null) return;
        Context app = State.appContext != null ? State.appContext : navBox.getContext();
        if (!PrefsStore.getBool(app, State.KEY_FLOATING_BAR_ENABLED, false)) return;
        FloatingBarStyle st = FloatingBarStyle.read(app);
        float density = navBox.getResources().getDisplayMetrics().density;
        ViewParent parent = navBox.getParent();
        int parentW = (parent instanceof View && ((View) parent).getWidth() > 0)
            ? ((View) parent).getWidth()
            : navBox.getResources().getDisplayMetrics().widthPixels;
        int w = Math.max(1, parentW * st.widthPct / 100);
        int h = Math.round(st.heightDp * density);
        int g = Math.round(st.gapDp * density);
        ViewGroup.LayoutParams rawLp = navBox.getLayoutParams();
        if (rawLp instanceof RelativeLayout.LayoutParams) {
            RelativeLayout.LayoutParams lp = (RelativeLayout.LayoutParams) rawLp;
            boolean changed = lp.width != w || lp.height != h || lp.bottomMargin != g
                || lp.leftMargin != 0 || lp.rightMargin != 0;
            if (changed) {
                lp.width = w;
                lp.height = h;
                lp.bottomMargin = g;
                lp.leftMargin = 0;
                lp.rightMargin = 0;
                lp.removeRule(RelativeLayout.ALIGN_PARENT_LEFT);
                lp.removeRule(RelativeLayout.ALIGN_PARENT_RIGHT);
                lp.removeRule(RelativeLayout.ALIGN_PARENT_START);
                lp.removeRule(RelativeLayout.ALIGN_PARENT_END);
                lp.addRule(RelativeLayout.ALIGN_PARENT_BOTTOM);
                lp.addRule(RelativeLayout.CENTER_HORIZONTAL);
            }
        }
        ensureTransparentBg(navBox);
        for (int i = 0; i < navBox.getChildCount(); i++) {
            View ch = navBox.getChildAt(i);
            if (ch == null) continue;
            String cn = ch.getClass().getName();
            if (cn.contains("NavBgBlur") || cn.endsWith("NavBoxContainer$a") || cn.contains("AiTabSelectShadow")) {
                ch.setVisibility(View.INVISIBLE);
                ch.setAlpha(0f);
            }
        }
    }

    /** Removes any orphaned GlassBackdropView/FloatingTabGesture left by a prior hot-reload ClassLoader. */
    private static void removeStaleOverlays(ViewGroup parent) {
        if (parent == null) return;
        for (int i = parent.getChildCount() - 1; i >= 0; i--) {
            View ch = parent.getChildAt(i);
            if (ch == null) continue;
            Object tag = ch.getTag();
            String cn = ch.getClass().getName();
            if (TAG_GLASS.equals(tag) || TAG_GESTURE.equals(tag)
                || cn.endsWith(".GlassBackdropView") || cn.endsWith(".FloatingTabGesture")) {
                parent.removeViewAt(i);
            }
        }
    }

    private static void ensureTransparentBg(View v) {
        if (v == null) return;
        android.graphics.drawable.Drawable bg = v.getBackground();
        if (bg instanceof android.graphics.drawable.ColorDrawable
            && ((android.graphics.drawable.ColorDrawable) bg).getColor() == Color.TRANSPARENT) {
            return;
        }
        v.setBackgroundColor(Color.TRANSPARENT);
    }

    /** Returns true if candidate == target OR candidate is an ancestor containing target. */
    private static boolean containsView(View candidate, View target) {
        if (candidate == null || target == null) return false;
        if (candidate == target) return true;
        ViewParent p = target.getParent();
        while (p instanceof View) {
            if (p == candidate) return true;
            p = p.getParent();
        }
        return false;
    }

    /** Walks up from hostBar to find the largest visible sibling View that does NOT contain hostBar. */
    private static View findSafeSourceSibling(View hostBar) {
        View cur = hostBar;
        int minH = Math.max(200, hostBar.getHeight() * 2);
        int depth = 0;
        while (cur != null && cur.getParent() instanceof ViewGroup && depth++ < 10) {
            ViewGroup parent = (ViewGroup) cur.getParent();
            View best = null;
            int bestArea = 0;
            for (int i = 0; i < parent.getChildCount(); i++) {
                View ch = parent.getChildAt(i);
                if (ch == cur || ch == null || ch.getVisibility() != View.VISIBLE) continue;
                if (containsView(ch, hostBar)) continue;
                String cn = ch.getClass().getSimpleName();
                if (cn.contains("AIJoy") || cn.contains("Float") || cn.contains("Guide") || cn.contains("Nav")) continue;
                int h = ch.getHeight();
                int w = ch.getWidth();
                if (h >= minH && w >= hostBar.getWidth() / 2) {
                    int area = w * h;
                    if (area > bestArea) {
                        bestArea = area;
                        best = ch;
                    }
                }
            }
            if (best != null) return best;
            cur = parent;
        }
        return null;
    }

    private static final class Session {
        final Mode mode;
        final ViewGroup hostBar;
        final Context ctx;
        final float density;

        ViewGroup tabRow;
        View sourceOverride;

        private boolean applied = false;
        private ViewGroup origParent;
        private boolean origParentClipC = true, origParentClipP = true;
        private boolean origHostClipC = true, origHostClipP = true;
        private int origWidth, origHeight, origBottomMargin, origLeftMargin, origRightMargin, origGravity;
        private int origPaddingTop, origPaddingBottom;
        private android.graphics.drawable.Drawable origHostBg;
        private int[] origRelRules;
        private View pageContainer;
        private int origPageBottomMargin = -1;
        private int[] origPageRelRules;
        private final List<View> hiddenViews = new ArrayList<>();
        private final List<Integer> hiddenOrigVis = new ArrayList<>();
        private final List<Float> hiddenOrigAlpha = new ArrayList<>();
        private final List<View> shiftedViews = new ArrayList<>();
        private ViewGroup glassParent;
        private GlassBackdropView glass;
        private FloatingTabGesture gesture;
        private final View.OnLayoutChangeListener layoutListener;

        Session(Mode mode, ViewGroup hostBar, ViewGroup tabRow, View sourceOverride) {
            this.mode = mode;
            this.hostBar = hostBar;
            this.tabRow = tabRow;
            this.sourceOverride = sourceOverride;
            this.ctx = hostBar.getContext();
            this.density = ctx.getResources().getDisplayMetrics().density;
            this.layoutListener = (v, l, t, r, b, ol, ot, or, ob) -> {
                if (applied) {
                    configureGlass();
                    syncSelection();
                }
            };
        }

        void postSync() {
            hostBar.post(this::sync);
        }

        void sync() {
            Context app = State.appContext != null ? State.appContext : ctx;
            boolean want = PrefsStore.getBool(app, State.KEY_FLOATING_BAR_ENABLED, false);
            if (!want) {
                if (applied) restore();
                return;
            }
            if (!(hostBar.getParent() instanceof ViewGroup)) return;
            if (!applied) apply();
            if (!applied) return;
            updateGeometry();
            configureGlass();
            syncSelection();
        }

        private void apply() {
            origParent = (ViewGroup) hostBar.getParent();
            origParentClipC = origParent.getClipChildren();
            origParentClipP = origParent.getClipToPadding();
            origHostClipC = hostBar.getClipChildren();
            origHostClipP = hostBar.getClipToPadding();
            origPaddingTop = hostBar.getPaddingTop();
            origPaddingBottom = hostBar.getPaddingBottom();
            origHostBg = hostBar.getBackground();

            ViewGroup.LayoutParams rawLp = hostBar.getLayoutParams();
            if (rawLp instanceof ViewGroup.MarginLayoutParams) {
                ViewGroup.MarginLayoutParams mlp = (ViewGroup.MarginLayoutParams) rawLp;
                origWidth = mlp.width;
                origHeight = mlp.height;
                origBottomMargin = mlp.bottomMargin;
                origLeftMargin = mlp.leftMargin;
                origRightMargin = mlp.rightMargin;
            }
            if (rawLp instanceof FrameLayout.LayoutParams) {
                origGravity = ((FrameLayout.LayoutParams) rawLp).gravity;
            } else if (rawLp instanceof RelativeLayout.LayoutParams) {
                origRelRules = ((RelativeLayout.LayoutParams) rawLp).getRules().clone();
            }

            if (mode == Mode.TAOBAO) {
                applyTaobao();
            } else if (mode == Mode.JD) {
                applyJd();
            } else if (mode == Mode.PDD) {
                applyPdd();
            } else if (mode == Mode.MEITUAN) {
                applyGenericFrame(false, "美团");
            } else if (mode == Mode.ELE) {
                applyGenericFrame(true, "淘宝闪购");
            }
        }

        private void applyTaobao() {
            int pageId = ctx.getResources().getIdentifier("tbTabFragment", "id", ctx.getPackageName());
            for (int i = 0; i < origParent.getChildCount(); i++) {
                View ch = origParent.getChildAt(i);
                if (ch != hostBar && (ch.getId() == pageId
                    || (pageContainer == null && ch instanceof FrameLayout && ch.getHeight() > hostBar.getHeight() * 2))) {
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
            int bgId = ctx.getResources().getIdentifier("uik_navigation_tab_background", "id", ctx.getPackageName());
            if (bgId != 0) hideTemp(hostBar.findViewById(bgId), View.INVISIBLE);

            if (tabRow == null) tabRow = hostBar.findViewById(android.R.id.tabs);
            if (tabRow == null) return;

            disableClips(origParent, hostBar, tabRow);
            if (tabRow.getParent() instanceof ViewGroup) disableClips((ViewGroup) tabRow.getParent());

            removeStaleOverlays(hostBar);
            glassParent = hostBar;
            glass = new GlassBackdropView(ctx, tabRow);
            glass.setTag(TAG_GLASS);
            glass.setSource(containsView(pageContainer, glass) ? null : pageContainer);
            hostBar.addView(glass, 0, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            gesture = new FloatingTabGesture(tabRow, glass);
            gesture.setTag(TAG_GESTURE);
            hostBar.addView(gesture, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            tabRow.addOnLayoutChangeListener(layoutListener);
            applied = true;
            State.log("淘宝底栏悬浮液态玻璃已启用");
        }

        private void applyJd() {
            if (tabRow == null) return;
            // Hide JD's native blur bg, native shadow, and native gray capsule pill
            for (int i = 0; i < hostBar.getChildCount(); i++) {
                View ch = hostBar.getChildAt(i);
                String cn = ch.getClass().getName();
                if (cn.contains("NavBgBlur") || cn.endsWith("NavBoxContainer$a")) {
                    hideTemp(ch, View.INVISIBLE);
                }
            }
            hideByNameContains(hostBar, "AiTabSelectShadow", View.INVISIBLE);
            ensureTransparentBg(hostBar);

            // Strictly pick a non-ancestor sibling so RenderNode NEVER forms a cycle!
            View safeSource = sourceOverride != null && !containsView(sourceOverride, hostBar)
                ? sourceOverride
                : findSafeSourceSibling(hostBar);
            pageContainer = safeSource;

            disableClips(origParent, hostBar, tabRow);
            if (tabRow.getParent() instanceof ViewGroup) disableClips((ViewGroup) tabRow.getParent());

            removeStaleOverlays(hostBar);
            glassParent = hostBar;
            glass = new GlassBackdropView(ctx, tabRow);
            glass.setTag(TAG_GLASS);
            if (safeSource != null && !containsView(safeSource, hostBar)) {
                glass.setSource(safeSource);
                State.log("JD 液态玻璃采样源: " + safeSource.getClass().getSimpleName());
            } else {
                glass.setSource(null);
                State.log("JD 液态玻璃未找到安全采样兄弟，使用半透明磨砂回退");
            }
            RelativeLayout.LayoutParams glp = new RelativeLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            hostBar.addView(glass, 0, glp);

            gesture = new FloatingTabGesture(tabRow, glass);
            gesture.setTag(TAG_GESTURE);
            hostBar.addView(gesture, new RelativeLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            tabRow.addOnLayoutChangeListener(layoutListener);
            applied = true;
            State.log("京东底栏悬浮液态玻璃已启用");
        }

        private void applyPdd() {
            if (tabRow == null) tabRow = hostBar;
            if (!(origParent instanceof RelativeLayout)) {
                State.log("PDD 底栏父容器非 RelativeLayout: " + origParent.getClass().getSimpleName());
                return;
            }
            for (int i = 0; i < origParent.getChildCount(); i++) {
                View ch = origParent.getChildAt(i);
                if (ch == hostBar) continue;
                if (ch instanceof FrameLayout && ch.getHeight() > hostBar.getHeight() * 2 && pageContainer == null) {
                    if (!containsView(ch, hostBar)) pageContainer = ch;
                } else if (ch.getClass() == View.class && ch.getHeight() > 0 && ch.getHeight() <= Math.round(2 * density)) {
                    hideTemp(ch, View.INVISIBLE);
                }
            }
            if (pageContainer != null && pageContainer.getLayoutParams() instanceof RelativeLayout.LayoutParams) {
                RelativeLayout.LayoutParams plp = (RelativeLayout.LayoutParams) pageContainer.getLayoutParams();
                origPageRelRules = plp.getRules().clone();
                origPageBottomMargin = plp.bottomMargin;
                plp.removeRule(RelativeLayout.ABOVE);
                plp.addRule(RelativeLayout.ALIGN_PARENT_BOTTOM);
                plp.bottomMargin = 0;
                pageContainer.setLayoutParams(plp);
            }

            // Clear white fills on PddTabView and every TabRelativeLayout child & clickable inner layer
            clearPddTabBackgrounds(hostBar);
            if (!hostBar.willNotDraw()) hostBar.setWillNotDraw(true);
            disableClips(origParent, hostBar, tabRow);

            removeStaleOverlays(origParent);
            int barIdx = origParent.indexOfChild(hostBar);
            glassParent = origParent;
            glass = new GlassBackdropView(ctx, tabRow);
            glass.setTag(TAG_GLASS);
            glass.setSource(pageContainer != null && !containsView(pageContainer, hostBar) ? pageContainer : null);
            RelativeLayout.LayoutParams glp = new RelativeLayout.LayoutParams(
                Math.max(1, hostBar.getWidth()), Math.max(1, hostBar.getHeight()));
            glp.addRule(RelativeLayout.ALIGN_PARENT_BOTTOM);
            glp.addRule(RelativeLayout.CENTER_HORIZONTAL);
            origParent.addView(glass, Math.max(0, barIdx), glp);

            gesture = new FloatingTabGesture(tabRow, glass);
            gesture.setTag(TAG_GESTURE);
            RelativeLayout.LayoutParams tlp = new RelativeLayout.LayoutParams(
                Math.max(1, hostBar.getWidth()), Math.max(1, hostBar.getHeight()));
            tlp.addRule(RelativeLayout.ALIGN_PARENT_BOTTOM);
            tlp.addRule(RelativeLayout.CENTER_HORIZONTAL);
            origParent.addView(gesture, tlp);

            hostBar.addOnLayoutChangeListener(layoutListener);
            applied = true;
            State.log("拼多多底栏悬浮液态玻璃已启用");
        }

        /** Shared FrameLayout-based floating glass bar applier for Meituan (TabBlockV2) and Taobao Flash (HomeTab). */
        private void applyGenericFrame(boolean hideDividerByBg, String label) {
            if (tabRow == null) return;
            // Hide native solid bar background & 1px divider inside hostBar (non-tabRow plain View children)
            for (int i = 0; i < hostBar.getChildCount(); i++) {
                View ch = hostBar.getChildAt(i);
                if (ch == null || ch == tabRow) continue;
                if (ch.getClass() == View.class) {
                    hideTemp(ch, View.INVISIBLE);
                }
            }
            if (hideDividerByBg) ensureTransparentBg(tabRow);
            ensureTransparentBg(hostBar);

            View safeSource = sourceOverride != null && !containsView(sourceOverride, hostBar)
                ? sourceOverride
                : findSafeSourceSibling(hostBar);
            pageContainer = safeSource;

            disableClips(origParent, hostBar, tabRow);
            removeStaleOverlays(hostBar);
            glassParent = hostBar;
            glass = new GlassBackdropView(ctx, tabRow);
            glass.setTag(TAG_GLASS);
            glass.setSource(safeSource != null && !containsView(safeSource, hostBar) ? safeSource : null);
            hostBar.addView(glass, 0, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            gesture = new FloatingTabGesture(tabRow, glass);
            gesture.setTag(TAG_GESTURE);
            hostBar.addView(gesture, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            tabRow.addOnLayoutChangeListener(layoutListener);
            applied = true;
            State.log(label + "底栏悬浮液态玻璃已启用");
        }

        private void clearPddTabBackgrounds(ViewGroup tv) {
            ensureTransparentBg(tv);
            for (int i = 0; i < tv.getChildCount(); i++) {
                View ch = tv.getChildAt(i);
                if (ch == null) continue;
                ensureTransparentBg(ch);
                if (ch instanceof ViewGroup) {
                    ViewGroup cvg = (ViewGroup) ch;
                    for (int j = 0; j < cvg.getChildCount(); j++) {
                        View inner = cvg.getChildAt(j);
                        if (inner != null && inner.getClass() == View.class) {
                            ensureTransparentBg(inner);
                        }
                    }
                }
            }
        }

        private void updateGeometry() {
            if (!applied || origParent == null || origParent.getWidth() <= 0) return;
            Context app = State.appContext != null ? State.appContext : ctx;
            FloatingBarStyle st = FloatingBarStyle.read(app);
            if (gesture != null) gesture.setHapticsEnabled(st.haptics);

            int parentW = origParent.getWidth() > 0
                ? origParent.getWidth()
                : ctx.getResources().getDisplayMetrics().widthPixels;
            int w = Math.max(1, parentW * st.widthPct / 100);
            int h = Math.round(st.heightDp * density);
            int g = Math.round(st.gapDp * density);

            ViewGroup.LayoutParams rawLp = hostBar.getLayoutParams();
            if (rawLp instanceof FrameLayout.LayoutParams) {
                FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) rawLp;
                if (lp.width != w || lp.height != h || lp.bottomMargin != g
                    || lp.gravity != (Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL)) {
                    lp.width = w;
                    lp.height = h;
                    lp.bottomMargin = g;
                    lp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
                    hostBar.setLayoutParams(lp);
                }
            } else if (rawLp instanceof RelativeLayout.LayoutParams) {
                RelativeLayout.LayoutParams lp = (RelativeLayout.LayoutParams) rawLp;
                if (lp.width != w || lp.height != h || lp.bottomMargin != g
                    || lp.leftMargin != 0 || lp.rightMargin != 0) {
                    lp.width = w;
                    lp.height = h;
                    lp.bottomMargin = g;
                    lp.leftMargin = 0;
                    lp.rightMargin = 0;
                    lp.removeRule(RelativeLayout.ALIGN_PARENT_LEFT);
                    lp.removeRule(RelativeLayout.ALIGN_PARENT_RIGHT);
                    lp.removeRule(RelativeLayout.ALIGN_PARENT_START);
                    lp.removeRule(RelativeLayout.ALIGN_PARENT_END);
                    lp.addRule(RelativeLayout.ALIGN_PARENT_BOTTOM);
                    lp.addRule(RelativeLayout.CENTER_HORIZONTAL);
                    hostBar.setLayoutParams(lp);
                }
                if (mode == Mode.PDD) {
                    clearPddTabBackgrounds(hostBar);
                    hostBar.setPadding(0, 0, 0, 0);
                    hostBar.setWillNotDraw(true);
                    if (hostBar instanceof LinearLayout) {
                        ((LinearLayout) hostBar).setGravity(Gravity.CENTER_VERTICAL);
                    }
                    for (int i = 0; i < hostBar.getChildCount(); i++) {
                        View ch = hostBar.getChildAt(i);
                        if (ch != null && ch.getLayoutParams() instanceof LinearLayout.LayoutParams) {
                            LinearLayout.LayoutParams clp = (LinearLayout.LayoutParams) ch.getLayoutParams();
                            if (clp.height != h || clp.topMargin != 0 || clp.bottomMargin != 0) {
                                clp.height = h;
                                clp.topMargin = 0;
                                clp.bottomMargin = 0;
                                clp.gravity = Gravity.CENTER_VERTICAL;
                                ch.setLayoutParams(clp);
                            }
                        }
                    }
                }
            }

            if (mode == Mode.TAOBAO && tabRow instanceof TabWidget && tabRow.getParent() instanceof LinearLayout) {
                ViewGroup.LayoutParams wlp = tabRow.getLayoutParams();
                if (wlp != null && wlp.height != h) {
                    wlp.height = h;
                    tabRow.setLayoutParams(wlp);
                }
            }
        }

        private void syncPddOverlayLayout(int w, int h, int g) {
            if (glass == null || gesture == null) return;
            int halo = glass.getHalo();
            if (glass.getLayoutParams() instanceof RelativeLayout.LayoutParams) {
                RelativeLayout.LayoutParams glp = (RelativeLayout.LayoutParams) glass.getLayoutParams();
                int tw = w + halo * 2;
                int th = h + halo * 2;
                int tbm = g - halo;
                if (glp.width != tw || glp.height != th || glp.bottomMargin != tbm
                    || glp.leftMargin != 0 || glp.rightMargin != 0 || glp.topMargin != 0) {
                    glp.width = tw;
                    glp.height = th;
                    glp.bottomMargin = tbm;
                    glp.leftMargin = 0;
                    glp.rightMargin = 0;
                    glp.topMargin = 0;
                    glp.addRule(RelativeLayout.ALIGN_PARENT_BOTTOM);
                    glp.addRule(RelativeLayout.CENTER_HORIZONTAL);
                    glass.setLayoutParams(glp);
                }
            }
            if (gesture.getLayoutParams() instanceof RelativeLayout.LayoutParams) {
                RelativeLayout.LayoutParams tlp = (RelativeLayout.LayoutParams) gesture.getLayoutParams();
                if (tlp.width != w || tlp.height != h || tlp.bottomMargin != g
                    || tlp.leftMargin != 0 || tlp.rightMargin != 0 || tlp.topMargin != 0) {
                    tlp.width = w;
                    tlp.height = h;
                    tlp.bottomMargin = g;
                    tlp.leftMargin = 0;
                    tlp.rightMargin = 0;
                    tlp.topMargin = 0;
                    tlp.addRule(RelativeLayout.ALIGN_PARENT_BOTTOM);
                    tlp.addRule(RelativeLayout.CENTER_HORIZONTAL);
                    gesture.setLayoutParams(tlp);
                }
            }
        }

        private void configureGlass() {
            if (!applied || glass == null || tabRow == null) return;
            int w = tabRow.getWidth();
            int h = tabRow.getHeight();
            if (w <= 0 || h <= 0) return;
            Context app = State.appContext != null ? State.appContext : ctx;
            FloatingBarStyle st = FloatingBarStyle.read(app);
            boolean isNight = UiStyle.isNight(ctx);
            glass.configure(w, h, st, isNight);
            float edge = 4f * density;
            glass.motion.setSelectionViewport(-hostBar.getLeft() + edge,
                (origParent != null ? origParent.getWidth() : w) - hostBar.getLeft() - edge);
            if (mode == Mode.TAOBAO && glass.getLayoutParams() instanceof FrameLayout.LayoutParams) {
                FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) glass.getLayoutParams();
                int m = -glass.getHalo();
                if (lp.leftMargin != m) {
                    lp.setMargins(m, m, m, m);
                    glass.setLayoutParams(lp);
                }
            } else if ((mode == Mode.JD || mode == Mode.MEITUAN || mode == Mode.ELE)
                && glass.getLayoutParams() instanceof FrameLayout.LayoutParams) {
                FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) glass.getLayoutParams();
                int m = -glass.getHalo();
                if (lp.leftMargin != m) {
                    lp.setMargins(m, m, m, m);
                    glass.setLayoutParams(lp);
                }
            } else if (mode == Mode.JD && glass.getLayoutParams() instanceof RelativeLayout.LayoutParams) {
                RelativeLayout.LayoutParams lp = (RelativeLayout.LayoutParams) glass.getLayoutParams();
                int m = -glass.getHalo();
                if (lp.leftMargin != m) {
                    lp.setMargins(m, m, m, m);
                    glass.setLayoutParams(lp);
                }
            } else if (mode == Mode.PDD) {
                int g = Math.round(st.gapDp * density);
                syncPddOverlayLayout(w, h, g);
            }
            adjustTabContentPositions();
        }

        private void shiftY(View v, float dy) {
            if (v == null) return;
            if (!shiftedViews.contains(v)) shiftedViews.add(v);
            if (Math.abs(v.getTranslationY() - dy) > 0.25f) {
                v.setTranslationY(dy);
            }
        }

        /** Vertically centers icons, badges, and labels inside the floating capsule (matching PDD). */
        private void adjustTabContentPositions() {
            if (tabRow == null) return;
            if (mode == Mode.TAOBAO) {
                float iconDy = -5f * density;
                for (int i = 0; i < tabRow.getChildCount(); i++) {
                    View item = tabRow.getChildAt(i);
                    if (!(item instanceof ViewGroup)) continue;
                    ViewGroup vg = (ViewGroup) item;
                    vg.setClipChildren(false);
                    vg.setClipToPadding(false);
                    Object icon = ReflectUtil.getFieldValue(item, "mIconView");
                    if (icon instanceof View) shiftY((View) icon, iconDy);
                    Object fg = ReflectUtil.getFieldValue(item, "mIconForegroundView");
                    if (fg instanceof View) shiftY((View) fg, iconDy);
                    Object msg = ReflectUtil.getFieldValue(item, "mMessageView");
                    if (msg instanceof View) shiftY((View) msg, iconDy);
                    Object title = ReflectUtil.getFieldValue(item, "mTitleView");
                    if (title instanceof View) shiftY((View) title, 0f);
                }
            } else if (mode == Mode.JD) {
                float iconDy = -2.5f * density;
                float textDy = -6.5f * density;
                for (int i = 0; i < tabRow.getChildCount(); i++) {
                    View btn = tabRow.getChildAt(i);
                    if (!(btn instanceof ViewGroup)) continue;
                    ViewGroup bvg = (ViewGroup) btn;
                    bvg.setClipChildren(false);
                    bvg.setClipToPadding(false);
                    adjustJdButtonChildren(bvg, iconDy, textDy);
                }
            }
        }

        private void adjustJdButtonChildren(ViewGroup vg, float iconDy, float textDy) {
            for (int i = 0; i < vg.getChildCount(); i++) {
                View ch = vg.getChildAt(i);
                if (ch == null) continue;
                String cn = ch.getClass().getSimpleName();
                if (cn.equals("AiNavigationIconView") || cn.equals("AiRedPointView")) {
                    shiftY(ch, iconDy);
                } else if (ch instanceof android.widget.TextView) {
                    shiftY(ch, textDy);
                } else if (ch instanceof ViewGroup && cn.equals("RelativeLayout")) {
                    ViewGroup rvg = (ViewGroup) ch;
                    rvg.setClipChildren(false);
                    rvg.setClipToPadding(false);
                    adjustJdButtonChildren(rvg, iconDy, textDy);
                }
            }
        }

        void syncSelection() {
            if (!applied || gesture == null || tabRow == null) return;
            View sel = null;
            for (int i = 0; i < tabRow.getChildCount(); i++) {
                View c = tabRow.getChildAt(i);
                if (c != null && c.getVisibility() == View.VISIBLE && isTabSelectedDeep(c)) {
                    sel = c;
                    break;
                }
            }
            gesture.select(sel);
        }

        private boolean isTabSelectedDeep(View v) {
            if (v.isSelected()) return true;
            if (v instanceof ViewGroup) {
                ViewGroup vg = (ViewGroup) v;
                for (int i = 0; i < vg.getChildCount(); i++) {
                    if (isTabSelectedDeep(vg.getChildAt(i))) return true;
                }
            }
            return false;
        }

        private void hideTemp(View v, int targetVis) {
            if (v == null || hiddenViews.contains(v)) return;
            hiddenViews.add(v);
            hiddenOrigVis.add(v.getVisibility());
            hiddenOrigAlpha.add(v.getAlpha());
            v.setVisibility(targetVis);
            v.setAlpha(0f);
        }

        private void hideByNameContains(View node, String substr, int targetVis) {
            if (node == null) return;
            if (node.getClass().getSimpleName().contains(substr)) {
                hideTemp(node, targetVis);
                return;
            }
            if (node instanceof ViewGroup) {
                ViewGroup vg = (ViewGroup) node;
                for (int i = 0; i < vg.getChildCount(); i++) {
                    hideByNameContains(vg.getChildAt(i), substr, targetVis);
                }
            }
        }

        private void disableClips(ViewGroup... groups) {
            for (ViewGroup g : groups) {
                if (g == null) continue;
                g.setClipChildren(false);
                g.setClipToPadding(false);
            }
        }

        private void restore() {
            if (!applied) return;
            try {
                if (tabRow != null) tabRow.removeOnLayoutChangeListener(layoutListener);
                hostBar.removeOnLayoutChangeListener(layoutListener);
                if (gesture != null) {
                    gesture.close();
                    if (glassParent != null) glassParent.removeView(gesture);
                    gesture = null;
                }
                if (glass != null) {
                    glass.close();
                    if (glassParent != null) glassParent.removeView(glass);
                    glass = null;
                }
                for (int i = 0; i < hiddenViews.size(); i++) {
                    View hv = hiddenViews.get(i);
                    hv.setVisibility(hiddenOrigVis.get(i));
                    hv.setAlpha(hiddenOrigAlpha.get(i));
                }
                hiddenViews.clear();
                hiddenOrigVis.clear();
                hiddenOrigAlpha.clear();
                for (View sv : shiftedViews) {
                    if (sv != null) sv.setTranslationY(0f);
                }
                shiftedViews.clear();
                hostBar.setBackground(origHostBg);
                hostBar.setWillNotDraw(false);
                hostBar.setPadding(hostBar.getPaddingLeft(), origPaddingTop,
                    hostBar.getPaddingRight(), origPaddingBottom);

                if (pageContainer != null) {
                    if (origPageRelRules != null && pageContainer.getLayoutParams() instanceof RelativeLayout.LayoutParams) {
                        RelativeLayout.LayoutParams plp = (RelativeLayout.LayoutParams) pageContainer.getLayoutParams();
                        for (int r = 0; r < origPageRelRules.length; r++) {
                            plp.addRule(r, origPageRelRules[r]);
                        }
                        if (origPageBottomMargin >= 0) plp.bottomMargin = origPageBottomMargin;
                        pageContainer.setLayoutParams(plp);
                    } else if (origPageBottomMargin >= 0
                        && pageContainer.getLayoutParams() instanceof ViewGroup.MarginLayoutParams) {
                        ViewGroup.MarginLayoutParams mlp = (ViewGroup.MarginLayoutParams) pageContainer.getLayoutParams();
                        mlp.bottomMargin = origPageBottomMargin;
                        pageContainer.setLayoutParams(mlp);
                    }
                }
                ViewGroup.LayoutParams rawLp = hostBar.getLayoutParams();
                if (rawLp instanceof FrameLayout.LayoutParams) {
                    FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) rawLp;
                    lp.width = origWidth;
                    lp.height = origHeight;
                    lp.bottomMargin = origBottomMargin;
                    lp.gravity = origGravity;
                    hostBar.setLayoutParams(lp);
                } else if (rawLp instanceof RelativeLayout.LayoutParams) {
                    RelativeLayout.LayoutParams lp = (RelativeLayout.LayoutParams) rawLp;
                    lp.width = origWidth;
                    lp.height = origHeight;
                    lp.bottomMargin = origBottomMargin;
                    lp.leftMargin = origLeftMargin;
                    lp.rightMargin = origRightMargin;
                    if (origRelRules != null) {
                        for (int r = 0; r < origRelRules.length; r++) {
                            lp.addRule(r, origRelRules[r]);
                        }
                    }
                    hostBar.setLayoutParams(lp);
                }
                hostBar.setClipChildren(origHostClipC);
                hostBar.setClipToPadding(origHostClipP);
                if (origParent != null) {
                    origParent.setClipChildren(origParentClipC);
                    origParent.setClipToPadding(origParentClipP);
                }
                State.log(mode.name() + " 底栏悬浮液态玻璃已恢复默认");
            } catch (Throwable ignored) {}
            applied = false;
        }

        void detach() {
            restore();
        }
    }
}
