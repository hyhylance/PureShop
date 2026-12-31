package io.github.pureshop.ui

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.RelativeLayout
import android.widget.TabWidget
import android.widget.TextView
import io.github.pureshop.core.PrefsStore
import io.github.pureshop.core.ReflectUtil
import io.github.pureshop.core.State
import io.github.pureshop.ui.glass.GlassBackdropView
import java.lang.ref.WeakReference
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Applies the floating liquid-glass bottom bar across all 3 shopping hosts:
 * - Taobao: TBFragmentTabHost (existing verified path)
 * - JD: NavBoxContainer / AiNavigationGroup (finds a non-ancestor fragment sibling as RenderNode
 *   source to avoid RenderNode cycles, hides native NavBgBlur, shadow & gray pill)
 * - PDD: PddTabView (overlay GlassBackdropView + FloatingTabGesture aligned identically via
 *   ALIGN_PARENT_BOTTOM | CENTER_HORIZONTAL, clears tab backgrounds & 1px divider, extends page)
 */
object FloatingBarController {
    enum class Mode { TAOBAO, JD, PDD, MEITUAN, ELE, IDLEFISH }

    private const val TAG_GLASS = "pureshop_bar_glass"
    private const val TAG_GESTURE = "pureshop_bar_gesture"

    private var activeSession = WeakReference<Session>(null)
    private var prefListenerRegistered = false

    @JvmStatic
    fun ensurePrefListener() {
        if (prefListenerRegistered) return
        prefListenerRegistered = true
        PrefsStore.addListener { key ->
            if (key == "*" || key == State.KEY_FLOATING_BAR_ENABLED
                || key == State.KEY_THEME_MODE || key.startsWith("fb_")
            ) {
                activeSession.get()?.postSync()
            }
        }
    }

    /** Taobao entry (kept compatible with existing verified TabBarCleaner). */
    @JvmStatic
    fun attachOrUpdate(tabHost: ViewGroup?) {
        attachOrUpdate(Mode.TAOBAO, tabHost, null, null)
    }

    /** Generic entry for JD (NavBoxContainer + AiNavigationGroup) and PDD (PddTabView). */
    @JvmStatic
    fun attachOrUpdate(mode: Mode, hostBar: ViewGroup?, tabRow: ViewGroup?, sourceOverride: View?) {
        if (hostBar == null) return
        ensurePrefListener()
        var s = activeSession.get()
        if (s == null || s.hostBar !== hostBar || s.mode != mode) {
            s?.detach()
            s = Session(mode, hostBar, tabRow, sourceOverride)
            activeSession = WeakReference(s)
        } else {
            if (tabRow != null && s.tabRow == null) s.tabRow = tabRow
            if (sourceOverride != null && s.sourceOverride !== sourceOverride) {
                s.updateSource(sourceOverride)
            }
        }
        s.sync()
    }

    @JvmStatic
    fun needsAttach(hostBar: ViewGroup?): Boolean {
        if (hostBar == null) return false
        val s = activeSession.get()
        return s == null || s.hostBar !== hostBar
    }

    @JvmStatic
    fun notifySelection(hostBar: ViewGroup?) {
        val s = activeSession.get()
        if (s != null && s.hostBar === hostBar) s.syncSelection()
    }

    @JvmStatic
    fun notifySelectedTab(hostBar: ViewGroup?, selectedView: View?) {
        val s = activeSession.get()
        if (s != null && s.hostBar === hostBar) {
            s.setSelectedOverride(selectedView)
        }
    }

    @JvmStatic
    fun disposeForReload() {
        val s = activeSession.get()
        activeSession.clear()
        s?.detach()
    }

    /**
     * Synchronously applies final floating capsule geometry and hides JD native bar chrome
     * before frame 0 renders, preventing the visible big-to-small jump on cold start.
     */
    @JvmStatic
    fun preSizeJdBar(navBox: ViewGroup?) {
        if (navBox == null) return
        val app = State.appContext ?: navBox.context
        if (!PrefsStore.getBool(app, State.KEY_FLOATING_BAR_ENABLED, false)) return
        val st = FloatingBarStyle.read(app)
        val density = navBox.resources.displayMetrics.density
        val parent = navBox.parent
        val parentW = if (parent is View && parent.width > 0) {
            parent.width
        } else {
            navBox.resources.displayMetrics.widthPixels
        }
        val w = max(1, parentW * st.widthPct / 100)
        val h = (st.heightDp * density).roundToInt()
        val g = (st.gapDp * density).roundToInt()
        val rawLp = navBox.layoutParams
        if (rawLp is RelativeLayout.LayoutParams) {
            val changed = rawLp.width != w || rawLp.height != h || rawLp.bottomMargin != g
                || rawLp.leftMargin != 0 || rawLp.rightMargin != 0
            if (changed) {
                rawLp.width = w
                rawLp.height = h
                rawLp.bottomMargin = g
                rawLp.leftMargin = 0
                rawLp.rightMargin = 0
                rawLp.removeRule(RelativeLayout.ALIGN_PARENT_LEFT)
                rawLp.removeRule(RelativeLayout.ALIGN_PARENT_RIGHT)
                rawLp.removeRule(RelativeLayout.ALIGN_PARENT_START)
                rawLp.removeRule(RelativeLayout.ALIGN_PARENT_END)
                rawLp.addRule(RelativeLayout.ALIGN_PARENT_BOTTOM)
                rawLp.addRule(RelativeLayout.CENTER_HORIZONTAL)
            }
        }
        ensureTransparentBg(navBox)
        for (i in 0 until navBox.childCount) {
            val ch = navBox.getChildAt(i) ?: continue
            val cn = ch.javaClass.name
            if (cn.contains("NavBgBlur") || cn.endsWith("NavBoxContainer\$a") || cn.contains("AiTabSelectShadow")) {
                ch.visibility = View.INVISIBLE
                ch.alpha = 0f
            }
        }
    }

    /** Removes any orphaned GlassBackdropView/FloatingTabGesture left by a prior hot-reload ClassLoader. */
    private fun removeStaleOverlays(parent: ViewGroup?) {
        if (parent == null) return
        for (i in parent.childCount - 1 downTo 0) {
            val ch = parent.getChildAt(i) ?: continue
            val tag = ch.tag
            val cn = ch.javaClass.name
            if (TAG_GLASS == tag || TAG_GESTURE == tag
                || cn.endsWith(".GlassBackdropView") || cn.endsWith(".FloatingTabGesture")
            ) {
                parent.removeViewAt(i)
            }
        }
    }

    private fun ensureTransparentBg(v: View?) {
        if (v == null) return
        val bg = v.background
        if (bg is ColorDrawable && bg.color == Color.TRANSPARENT) return
        v.setBackgroundColor(Color.TRANSPARENT)
    }

    /** Returns true if candidate == target OR candidate is an ancestor containing target. */
    private fun containsView(candidate: View?, target: View?): Boolean {
        if (candidate == null || target == null) return false
        if (candidate === target) return true
        var p = target.parent
        while (p is View) {
            if (p === candidate) return true
            p = p.parent
        }
        return false
    }

    /** Walks up from hostBar to find the largest visible sibling View that does NOT contain hostBar. */
    private fun findSafeSourceSibling(hostBar: View): View? {
        var cur: View? = hostBar
        val minH = max(200, hostBar.height * 2)
        var depth = 0
        while (cur != null && cur.parent is ViewGroup && depth++ < 10) {
            val parent = cur.parent as ViewGroup
            var best: View? = null
            var bestArea = 0
            for (i in 0 until parent.childCount) {
                val ch = parent.getChildAt(i)
                if (ch === cur || ch == null || ch.visibility != View.VISIBLE) continue
                if (containsView(ch, hostBar)) continue
                val cn = ch.javaClass.simpleName
                if (cn.contains("AIJoy") || cn.contains("Float") || cn.contains("Guide") || cn.contains("Nav")) continue
                val h = ch.height
                val w = ch.width
                if (h >= minH && w >= hostBar.width / 2) {
                    val area = w * h
                    if (area > bestArea) {
                        bestArea = area
                        best = ch
                    }
                }
            }
            if (best != null) return best
            cur = parent
        }
        return null
    }

    private class Session(
        val mode: Mode,
        val hostBar: ViewGroup,
        var tabRow: ViewGroup?,
        var sourceOverride: View?
    ) {
        val ctx: Context = hostBar.context
        val density: Float = ctx.resources.displayMetrics.density

        private var applied: Boolean = false
        private var origParent: ViewGroup? = null
        private var origParentClipC: Boolean = true
        private var origParentClipP: Boolean = true
        private var origHostClipC: Boolean = true
        private var origHostClipP: Boolean = true
        private var origWidth: Int = 0
        private var origHeight: Int = 0
        private var origBottomMargin: Int = 0
        private var origLeftMargin: Int = 0
        private var origRightMargin: Int = 0
        private var origGravity: Int = 0
        private var origPaddingTop: Int = 0
        private var origPaddingBottom: Int = 0
        private var origHostBg: Drawable? = null
        private var origRelRules: IntArray? = null
        private var pageContainer: View? = null
        private var origPageBottomMargin: Int = -1
        private var origPageRelRules: IntArray? = null
        private val hiddenViews = ArrayList<View>()
        private val hiddenOrigVis = ArrayList<Int>()
        private val hiddenOrigAlpha = ArrayList<Float>()
        private val shiftedViews = ArrayList<View>()
        private var glassParent: ViewGroup? = null
        private var glass: GlassBackdropView? = null
        private var gesture: FloatingTabGesture? = null
        private var selectedOverride: WeakReference<View>? = null
        private val layoutListener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            if (applied) {
                updateGeometry()
                configureGlass()
                syncSelection()
            }
        }

        fun updateSource(next: View?) {
            if (next != null && !containsView(next, hostBar) && !containsView(hostBar, next)) {
                sourceOverride = next
                pageContainer = next
                glass?.setSource(next)
            }
        }

        fun setSelectedOverride(v: View?) {
            selectedOverride = if (v != null) WeakReference(v) else null
            syncSelection()
        }

        fun postSync() {
            hostBar.post { sync() }
        }

        fun sync() {
            val app = State.appContext ?: ctx
            val want = PrefsStore.getBool(app, State.KEY_FLOATING_BAR_ENABLED, false)
            if (!want) {
                if (applied) restore()
                return
            }
            if (hostBar.parent !is ViewGroup) return
            if (!applied) apply()
            if (!applied) return
            updateGeometry()
            configureGlass()
            syncSelection()
        }

        private fun apply() {
            val parent = hostBar.parent as ViewGroup
            origParent = parent
            origParentClipC = parent.clipChildren
            origParentClipP = parent.clipToPadding
            origHostClipC = hostBar.clipChildren
            origHostClipP = hostBar.clipToPadding
            origPaddingTop = hostBar.paddingTop
            origPaddingBottom = hostBar.paddingBottom
            origHostBg = hostBar.background

            val rawLp = hostBar.layoutParams
            if (rawLp is ViewGroup.MarginLayoutParams) {
                origWidth = rawLp.width
                origHeight = rawLp.height
                origBottomMargin = rawLp.bottomMargin
                origLeftMargin = rawLp.leftMargin
                origRightMargin = rawLp.rightMargin
            }
            if (rawLp is FrameLayout.LayoutParams) {
                origGravity = rawLp.gravity
            } else if (rawLp is RelativeLayout.LayoutParams) {
                origRelRules = rawLp.rules.clone()
            }

            when (mode) {
                Mode.TAOBAO -> applyTaobao()
                Mode.JD -> applyJd()
                Mode.PDD -> applyPdd()
                Mode.MEITUAN -> applyGenericFrame(false, "美团")
                Mode.ELE -> applyGenericFrame(true, "淘宝闪购")
                Mode.IDLEFISH -> applyGenericFrame(false, "闲鱼")
            }
        }

        private fun applyTaobao() {
            val parent = origParent ?: return
            val pageId = ctx.resources.getIdentifier("tbTabFragment", "id", ctx.packageName)
            for (i in 0 until parent.childCount) {
                val ch = parent.getChildAt(i)
                if (ch !== hostBar && (ch.id == pageId
                        || (pageContainer == null && ch is FrameLayout && ch.height > hostBar.height * 2))
                ) {
                    pageContainer = ch
                    break
                }
            }
            val pc = pageContainer
            if (pc != null && pc.layoutParams is ViewGroup.MarginLayoutParams) {
                val mlp = pc.layoutParams as ViewGroup.MarginLayoutParams
                origPageBottomMargin = mlp.bottomMargin
                mlp.bottomMargin = 0
                pc.layoutParams = mlp
            }
            val bgId = ctx.resources.getIdentifier("uik_navigation_tab_background", "id", ctx.packageName)
            if (bgId != 0) hideTemp(hostBar.findViewById(bgId), View.INVISIBLE)

            if (tabRow == null) tabRow = hostBar.findViewById(android.R.id.tabs)
            val tr = tabRow ?: return

            disableClips(parent, hostBar, tr)
            if (tr.parent is ViewGroup) disableClips(tr.parent as ViewGroup)

            removeStaleOverlays(hostBar)
            glassParent = hostBar
            val g = GlassBackdropView(ctx, tr).apply {
                tag = TAG_GLASS
                setSource(if (containsView(pageContainer, this)) null else pageContainer)
            }
            glass = g
            hostBar.addView(
                g, 0,
                FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            )

            val gest = FloatingTabGesture(tr, g).apply {
                tag = TAG_GESTURE
            }
            gesture = gest
            hostBar.addView(
                gest,
                FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            )

            tr.addOnLayoutChangeListener(layoutListener)
            hostBar.addOnLayoutChangeListener(layoutListener)
            parent.addOnLayoutChangeListener(layoutListener)
            applied = true
            hostBar.post { sync() }
            State.log("淘宝底栏悬浮液态玻璃已启用")
        }

        private fun applyJd() {
            val tr = tabRow ?: return
            // Hide JD's native blur bg, native shadow, and native gray capsule pill
            for (i in 0 until hostBar.childCount) {
                val ch = hostBar.getChildAt(i)
                val cn = ch.javaClass.name
                if (cn.contains("NavBgBlur") || cn.endsWith("NavBoxContainer\$a")) {
                    hideTemp(ch, View.INVISIBLE)
                }
            }
            hideByNameContains(hostBar, "AiTabSelectShadow", View.INVISIBLE)
            ensureTransparentBg(hostBar)

            // Strictly pick a non-ancestor, non-descendant sibling so RenderNode NEVER forms a cycle!
            val safeSource = if (sourceOverride != null
                && !containsView(sourceOverride, hostBar)
                && !containsView(hostBar, sourceOverride)
            ) {
                sourceOverride
            } else {
                findSafeSourceSibling(hostBar)
            }
            pageContainer = safeSource

            disableClips(origParent, hostBar, tr)
            if (tr.parent is ViewGroup) disableClips(tr.parent as ViewGroup)

            removeStaleOverlays(hostBar)
            glassParent = hostBar
            val g = GlassBackdropView(ctx, tr).apply {
                tag = TAG_GLASS
                if (safeSource != null && !containsView(safeSource, hostBar)) {
                    setSource(safeSource)
                    State.log("JD 液态玻璃采样源: ${safeSource.javaClass.simpleName}")
                } else {
                    setSource(null)
                    State.log("JD 液态玻璃未找到安全采样兄弟，使用半透明磨砂回退")
                }
            }
            glass = g
            hostBar.addView(
                g, 0,
                RelativeLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            )

            val gest = FloatingTabGesture(tr, g).apply {
                tag = TAG_GESTURE
            }
            gesture = gest
            hostBar.addView(
                gest,
                RelativeLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            )

            tr.addOnLayoutChangeListener(layoutListener)
            applied = true
            State.log("京东底栏悬浮液态玻璃已启用")
        }

        private fun applyPdd() {
            if (tabRow == null) tabRow = hostBar
            val tr = tabRow ?: return
            val parent = origParent
            if (parent !is RelativeLayout) {
                State.log("PDD 底栏父容器非 RelativeLayout: ${parent?.javaClass?.simpleName}")
                return
            }
            for (i in 0 until parent.childCount) {
                val ch = parent.getChildAt(i)
                if (ch === hostBar) continue
                if (ch is FrameLayout && ch.height > hostBar.height * 2 && pageContainer == null) {
                    if (!containsView(ch, hostBar)) pageContainer = ch
                } else if (ch.javaClass == View::class.java && ch.height > 0 && ch.height <= (2 * density).roundToInt()) {
                    hideTemp(ch, View.INVISIBLE)
                }
            }
            val pc = pageContainer
            if (pc != null && pc.layoutParams is RelativeLayout.LayoutParams) {
                val plp = pc.layoutParams as RelativeLayout.LayoutParams
                origPageRelRules = plp.rules.clone()
                origPageBottomMargin = plp.bottomMargin
                plp.removeRule(RelativeLayout.ABOVE)
                plp.addRule(RelativeLayout.ALIGN_PARENT_BOTTOM)
                plp.bottomMargin = 0
                pc.layoutParams = plp
            }

            // Clear white fills on PddTabView and every TabRelativeLayout child & clickable inner layer
            clearPddTabBackgrounds(hostBar)
            if (!hostBar.willNotDraw()) hostBar.setWillNotDraw(true)
            disableClips(parent, hostBar, tr)

            removeStaleOverlays(parent)
            val barIdx = parent.indexOfChild(hostBar)
            glassParent = parent
            val g = GlassBackdropView(ctx, tr).apply {
                tag = TAG_GLASS
                setSource(if (pageContainer != null && !containsView(pageContainer, hostBar)) pageContainer else null)
            }
            glass = g
            val glp = RelativeLayout.LayoutParams(max(1, hostBar.width), max(1, hostBar.height)).apply {
                addRule(RelativeLayout.ALIGN_PARENT_BOTTOM)
                addRule(RelativeLayout.CENTER_HORIZONTAL)
            }
            parent.addView(g, max(0, barIdx), glp)

            val gest = FloatingTabGesture(tr, g).apply {
                tag = TAG_GESTURE
            }
            gesture = gest
            val tlp = RelativeLayout.LayoutParams(max(1, hostBar.width), max(1, hostBar.height)).apply {
                addRule(RelativeLayout.ALIGN_PARENT_BOTTOM)
                addRule(RelativeLayout.CENTER_HORIZONTAL)
            }
            parent.addView(gest, tlp)

            hostBar.addOnLayoutChangeListener(layoutListener)
            applied = true
            State.log("拼多多底栏悬浮液态玻璃已启用")
        }

        /** Shared FrameLayout-based floating glass bar applier for Meituan (TabBlockV2) and Taobao Flash (HomeTab). */
        private fun applyGenericFrame(hideDividerByBg: Boolean, label: String) {
            val tr = tabRow ?: return
            // Hide native solid bar background & 1px divider inside hostBar (non-tabRow plain View children)
            for (i in 0 until hostBar.childCount) {
                val ch = hostBar.getChildAt(i)
                if (ch == null || ch === tr) continue
                if (ch.javaClass == View::class.java) {
                    hideTemp(ch, View.INVISIBLE)
                }
            }
            if (hideDividerByBg) ensureTransparentBg(tr)
            ensureTransparentBg(hostBar)

            val safeSource = if (sourceOverride != null
                && !containsView(sourceOverride, hostBar)
                && !containsView(hostBar, sourceOverride)
            ) {
                sourceOverride
            } else {
                findSafeSourceSibling(hostBar)
            }
            pageContainer = safeSource

            disableClips(origParent, hostBar, tr)
            if (tr.parent is ViewGroup) {
                val p1 = tr.parent as ViewGroup
                disableClips(p1)
                if (p1.parent is ViewGroup) disableClips(p1.parent as ViewGroup)
            }
            removeStaleOverlays(hostBar)
            glassParent = hostBar
            val g = GlassBackdropView(ctx, tr).apply {
                tag = TAG_GLASS
                setSource(if (safeSource != null && !containsView(safeSource, hostBar)) safeSource else null)
            }
            glass = g
            hostBar.addView(
                g, 0,
                FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            )

            val gest = FloatingTabGesture(tr, g).apply {
                tag = TAG_GESTURE
            }
            gesture = gest
            hostBar.addView(
                gest,
                FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            )

            tr.addOnLayoutChangeListener(layoutListener)
            applied = true
            State.log("${label}底栏悬浮液态玻璃已启用")
        }

        private fun clearPddTabBackgrounds(tv: ViewGroup) {
            ensureTransparentBg(tv)
            for (i in 0 until tv.childCount) {
                val ch = tv.getChildAt(i) ?: continue
                ensureTransparentBg(ch)
                if (ch is ViewGroup) {
                    for (j in 0 until ch.childCount) {
                        val inner = ch.getChildAt(j)
                        if (inner != null && inner.javaClass == View::class.java) {
                            ensureTransparentBg(inner)
                        }
                    }
                }
            }
        }

        private fun updateGeometry() {
            val parent = origParent
            if (!applied || parent == null) return
            val app = State.appContext ?: ctx
            val st = FloatingBarStyle.read(app)
            gesture?.setHapticsEnabled(st.haptics)

            val parentW = if (parent.width > 0) parent.width else ctx.resources.displayMetrics.widthPixels
            if (parentW <= 0) return
            val w = max(1, parentW * st.widthPct / 100)
            val h = (st.heightDp * density).roundToInt()
            val g = (st.gapDp * density).roundToInt()

            val rawLp = hostBar.layoutParams
            if (rawLp is FrameLayout.LayoutParams) {
                val desiredGravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                if (rawLp.width != w || rawLp.height != h || rawLp.bottomMargin != g || rawLp.gravity != desiredGravity) {
                    rawLp.width = w
                    rawLp.height = h
                    rawLp.bottomMargin = g
                    rawLp.gravity = desiredGravity
                    hostBar.layoutParams = rawLp
                }
            } else if (rawLp is RelativeLayout.LayoutParams) {
                if (rawLp.width != w || rawLp.height != h || rawLp.bottomMargin != g
                    || rawLp.leftMargin != 0 || rawLp.rightMargin != 0
                ) {
                    rawLp.width = w
                    rawLp.height = h
                    rawLp.bottomMargin = g
                    rawLp.leftMargin = 0
                    rawLp.rightMargin = 0
                    rawLp.removeRule(RelativeLayout.ALIGN_PARENT_LEFT)
                    rawLp.removeRule(RelativeLayout.ALIGN_PARENT_RIGHT)
                    rawLp.removeRule(RelativeLayout.ALIGN_PARENT_START)
                    rawLp.removeRule(RelativeLayout.ALIGN_PARENT_END)
                    rawLp.addRule(RelativeLayout.ALIGN_PARENT_BOTTOM)
                    rawLp.addRule(RelativeLayout.CENTER_HORIZONTAL)
                    hostBar.layoutParams = rawLp
                }
                if (mode == Mode.PDD) {
                    clearPddTabBackgrounds(hostBar)
                    hostBar.setPadding(0, 0, 0, 0)
                    hostBar.setWillNotDraw(true)
                    if (hostBar is LinearLayout) {
                        hostBar.gravity = Gravity.CENTER_VERTICAL
                    }
                    for (i in 0 until hostBar.childCount) {
                        val ch = hostBar.getChildAt(i)
                        val clp = ch?.layoutParams as? LinearLayout.LayoutParams
                        if (clp != null && (clp.height != h || clp.topMargin != 0 || clp.bottomMargin != 0)) {
                            clp.height = h
                            clp.topMargin = 0
                            clp.bottomMargin = 0
                            clp.gravity = Gravity.CENTER_VERTICAL
                            ch.layoutParams = clp
                        }
                    }
                }
            }

            val tr = tabRow
            if (mode == Mode.TAOBAO && tr is TabWidget && tr.parent is LinearLayout) {
                val wlp = tr.layoutParams
                if (wlp != null && wlp.height != h) {
                    wlp.height = h
                    tr.layoutParams = wlp
                }
            } else if (rawLp is ViewGroup.MarginLayoutParams && mode == Mode.TAOBAO) {
                val side = max(0, (parentW - w) / 2)
                if (rawLp.width != w || rawLp.height != h || rawLp.bottomMargin != g
                    || rawLp.leftMargin != side || rawLp.rightMargin != side
                ) {
                    rawLp.width = w
                    rawLp.height = h
                    rawLp.bottomMargin = g
                    rawLp.leftMargin = side
                    rawLp.rightMargin = side
                    hostBar.layoutParams = rawLp
                }
            }
        }

        private fun syncPddOverlayLayout(w: Int, h: Int, g: Int) {
            val gl = glass ?: return
            val gest = gesture ?: return
            val halo = gl.getHalo()
            (gl.layoutParams as? RelativeLayout.LayoutParams)?.let { glp ->
                val tw = w + halo * 2
                val th = h + halo * 2
                val tbm = g - halo
                if (glp.width != tw || glp.height != th || glp.bottomMargin != tbm
                    || glp.leftMargin != 0 || glp.rightMargin != 0 || glp.topMargin != 0
                ) {
                    glp.width = tw
                    glp.height = th
                    glp.bottomMargin = tbm
                    glp.leftMargin = 0
                    glp.rightMargin = 0
                    glp.topMargin = 0
                    glp.addRule(RelativeLayout.ALIGN_PARENT_BOTTOM)
                    glp.addRule(RelativeLayout.CENTER_HORIZONTAL)
                    gl.layoutParams = glp
                }
            }
            (gest.layoutParams as? RelativeLayout.LayoutParams)?.let { tlp ->
                if (tlp.width != w || tlp.height != h || tlp.bottomMargin != g
                    || tlp.leftMargin != 0 || tlp.rightMargin != 0 || tlp.topMargin != 0
                ) {
                    tlp.width = w
                    tlp.height = h
                    tlp.bottomMargin = g
                    tlp.leftMargin = 0
                    tlp.rightMargin = 0
                    tlp.topMargin = 0
                    tlp.addRule(RelativeLayout.ALIGN_PARENT_BOTTOM)
                    tlp.addRule(RelativeLayout.CENTER_HORIZONTAL)
                    gest.layoutParams = tlp
                }
            }
        }

        private fun configureGlass() {
            val gl = glass
            val tr = tabRow
            if (!applied || gl == null || tr == null) return
            val w = tr.width
            val h = tr.height
            if (w <= 0 || h <= 0) return
            val app = State.appContext ?: ctx
            val st = FloatingBarStyle.read(app)
            val isNight = UiStyle.isNight(ctx)
            gl.configure(w, h, st, isNight)
            val edge = 4f * density
            gl.motion.setSelectionViewport(
                -hostBar.left + edge,
                (origParent?.width ?: w) - hostBar.left - edge
            )
            val glLp = gl.layoutParams
            if (mode == Mode.TAOBAO && glLp is FrameLayout.LayoutParams) {
                val m = -gl.getHalo()
                if (glLp.leftMargin != m) {
                    glLp.setMargins(m, m, m, m)
                    gl.layoutParams = glLp
                }
            } else if ((mode == Mode.JD || mode == Mode.MEITUAN || mode == Mode.ELE || mode == Mode.IDLEFISH)
                && glLp is FrameLayout.LayoutParams
            ) {
                val m = -gl.getHalo()
                if (glLp.leftMargin != m) {
                    glLp.setMargins(m, m, m, m)
                    gl.layoutParams = glLp
                }
            } else if (mode == Mode.JD && glLp is RelativeLayout.LayoutParams) {
                val m = -gl.getHalo()
                if (glLp.leftMargin != m) {
                    glLp.setMargins(m, m, m, m)
                    gl.layoutParams = glLp
                }
            } else if (mode == Mode.PDD) {
                val g = (st.gapDp * density).roundToInt()
                syncPddOverlayLayout(w, h, g)
            }
            adjustTabContentPositions()
        }

        private fun shiftY(v: View?, dy: Float) {
            if (v == null) return
            if (!shiftedViews.contains(v)) shiftedViews.add(v)
            if (abs(v.translationY - dy) > 0.25f) {
                v.translationY = dy
            }
        }

        /** Vertically centers icons, badges, and labels inside the floating capsule (matching PDD). */
        private fun adjustTabContentPositions() {
            val tr = tabRow ?: return
            if (mode == Mode.TAOBAO) {
                val iconDy = -5f * density
                for (i in 0 until tr.childCount) {
                    val item = tr.getChildAt(i)
                    if (item !is ViewGroup) continue
                    item.clipChildren = false
                    item.clipToPadding = false
                    (ReflectUtil.getFieldValue(item, "mIconView") as? View)?.let { shiftY(it, iconDy) }
                    (ReflectUtil.getFieldValue(item, "mIconForegroundView") as? View)?.let { shiftY(it, iconDy) }
                    (ReflectUtil.getFieldValue(item, "mMessageView") as? View)?.let { shiftY(it, iconDy) }
                    (ReflectUtil.getFieldValue(item, "mTitleView") as? View)?.let { shiftY(it, 0f) }
                }
            } else if (mode == Mode.JD) {
                val iconDy = -2.5f * density
                val textDy = -6.5f * density
                for (i in 0 until tr.childCount) {
                    val btn = tr.getChildAt(i)
                    if (btn !is ViewGroup) continue
                    btn.clipChildren = false
                    btn.clipToPadding = false
                    adjustJdButtonChildren(btn, iconDy, textDy)
                }
            }
        }

        private fun adjustJdButtonChildren(vg: ViewGroup, iconDy: Float, textDy: Float) {
            for (i in 0 until vg.childCount) {
                val ch = vg.getChildAt(i) ?: continue
                val cn = ch.javaClass.simpleName
                if (cn == "AiNavigationIconView" || cn == "AiRedPointView") {
                    shiftY(ch, iconDy)
                } else if (ch is TextView) {
                    shiftY(ch, textDy)
                } else if (ch is ViewGroup && cn == "RelativeLayout") {
                    ch.clipChildren = false
                    ch.clipToPadding = false
                    adjustJdButtonChildren(ch, iconDy, textDy)
                }
            }
        }

        fun syncSelection() {
            val gest = gesture
            val tr = tabRow
            if (!applied || gest == null || tr == null) return
            val ov = selectedOverride?.get()
            val sel = if (ov != null && ov.parent === tr && ov.visibility == View.VISIBLE) {
                ov
            } else {
                var found: View? = null
                for (i in 0 until tr.childCount) {
                    val c = tr.getChildAt(i)
                    if (c != null && c.visibility == View.VISIBLE && isTabSelectedDeep(c)) {
                        found = c
                        break
                    }
                }
                found
            }
            gest.select(sel)
        }

        private fun isTabSelectedDeep(v: View): Boolean {
            if (v.isSelected) return true
            if (v is ViewGroup) {
                for (i in 0 until v.childCount) {
                    if (isTabSelectedDeep(v.getChildAt(i))) return true
                }
            }
            return false
        }

        private fun hideTemp(v: View?, targetVis: Int) {
            if (v == null || hiddenViews.contains(v)) return
            hiddenViews.add(v)
            hiddenOrigVis.add(v.visibility)
            hiddenOrigAlpha.add(v.alpha)
            v.visibility = targetVis
            v.alpha = 0f
        }

        private fun hideByNameContains(node: View?, substr: String, targetVis: Int) {
            if (node == null) return
            if (node.javaClass.simpleName.contains(substr)) {
                hideTemp(node, targetVis)
                return
            }
            if (node is ViewGroup) {
                for (i in 0 until node.childCount) {
                    hideByNameContains(node.getChildAt(i), substr, targetVis)
                }
            }
        }

        private fun disableClips(vararg groups: ViewGroup?) {
            for (g in groups) {
                if (g == null) continue
                g.clipChildren = false
                g.clipToPadding = false
            }
        }

        private fun restore() {
            if (!applied) return
            try {
                selectedOverride = null
                tabRow?.removeOnLayoutChangeListener(layoutListener)
                hostBar.removeOnLayoutChangeListener(layoutListener)
                origParent?.removeOnLayoutChangeListener(layoutListener)
                gesture?.let {
                    it.close()
                    glassParent?.removeView(it)
                }
                gesture = null
                glass?.let {
                    it.close()
                    glassParent?.removeView(it)
                }
                glass = null
                for (i in hiddenViews.indices) {
                    val hv = hiddenViews[i]
                    hv.visibility = hiddenOrigVis[i]
                    hv.alpha = hiddenOrigAlpha[i]
                }
                hiddenViews.clear()
                hiddenOrigVis.clear()
                hiddenOrigAlpha.clear()
                for (sv in shiftedViews) {
                    sv.translationY = 0f
                }
                shiftedViews.clear()
                hostBar.background = origHostBg
                hostBar.setWillNotDraw(false)
                hostBar.setPadding(
                    hostBar.paddingLeft, origPaddingTop,
                    hostBar.paddingRight, origPaddingBottom
                )

                val pc = pageContainer
                if (pc != null) {
                    val origRules = origPageRelRules
                    if (origRules != null && pc.layoutParams is RelativeLayout.LayoutParams) {
                        val plp = pc.layoutParams as RelativeLayout.LayoutParams
                        for (r in origRules.indices) {
                            plp.addRule(r, origRules[r])
                        }
                        if (origPageBottomMargin >= 0) plp.bottomMargin = origPageBottomMargin
                        pc.layoutParams = plp
                    } else if (origPageBottomMargin >= 0 && pc.layoutParams is ViewGroup.MarginLayoutParams) {
                        val mlp = pc.layoutParams as ViewGroup.MarginLayoutParams
                        mlp.bottomMargin = origPageBottomMargin
                        pc.layoutParams = mlp
                    }
                }
                val rawLp = hostBar.layoutParams
                if (rawLp is FrameLayout.LayoutParams) {
                    rawLp.width = origWidth
                    rawLp.height = origHeight
                    rawLp.bottomMargin = origBottomMargin
                    rawLp.gravity = origGravity
                    hostBar.layoutParams = rawLp
                } else if (rawLp is RelativeLayout.LayoutParams) {
                    rawLp.width = origWidth
                    rawLp.height = origHeight
                    rawLp.bottomMargin = origBottomMargin
                    rawLp.leftMargin = origLeftMargin
                    rawLp.rightMargin = origRightMargin
                    origRelRules?.let { rules ->
                        for (r in rules.indices) {
                            rawLp.addRule(r, rules[r])
                        }
                    }
                    hostBar.layoutParams = rawLp
                }
                hostBar.clipChildren = origHostClipC
                hostBar.clipToPadding = origHostClipP
                origParent?.let {
                    it.clipChildren = origParentClipC
                    it.clipToPadding = origParentClipP
                }
                State.log("${mode.name} 底栏悬浮液态玻璃已恢复默认")
            } catch (_: Throwable) {}
            applied = false
        }

        fun detach() {
            restore()
        }
    }
}
