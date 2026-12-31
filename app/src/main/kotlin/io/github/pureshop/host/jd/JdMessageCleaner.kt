package io.github.pureshop.host.jd

import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import io.github.libxposed.api.XposedModule
import io.github.pureshop.core.HookKit
import io.github.pureshop.core.HookState
import io.github.pureshop.core.PrefsStore
import io.github.pureshop.core.State

/**
 * JD「消息」page cleaner:
 * Hides the entire pull-up option box (推荐 / 奶茶杏色男T恤 / 球鞋玩家的专属 etc.) verified live:
 * - com.jd.lib.message.messagecenter3.floors.pagesfloor.customerservice.ResizableView
 * - com.jingdong.common.recommend.ui.RecommendFloatWidget
 * - com.jingdong.common.recommend.ui.RecommendContentTabWidget
 * - com.jd.lib.message.messagecenter3.floors.pagesfloor.customerservice.RecommendChildFrameLayout
 */
object JdMessageCleaner {
    private const val F_MSG = "jd_msg_pullbox"
    private const val CLS_MSG_FRAG = "com.jd.lib.message.messagecenter3.MessageCenterFragment"
    private const val CLS_RESIZABLE = "com.jd.lib.message.messagecenter3.floors.pagesfloor.customerservice.ResizableView"
    private const val CLS_CHILD_FRAME = "com.jd.lib.message.messagecenter3.floors.pagesfloor.customerservice.RecommendChildFrameLayout"
    private const val CLS_FLOAT_WIDGET = "com.jingdong.common.recommend.ui.RecommendFloatWidget"
    private const val CLS_TAB_WIDGET = "com.jingdong.common.recommend.ui.RecommendContentTabWidget"
    private val mainHandler = Handler(Looper.getMainLooper())

    @JvmStatic
    fun install(module: XposedModule, cl: ClassLoader) {
        hookMessageCenterFragment(module, cl)
        hookResizableView(module, cl)
        hookRecommendChildFrame(module, cl)
        hookRecommendFloatWidget(module, cl)
        hookRecommendContentTabWidget(module, cl)
    }

    private fun enabled(): Boolean =
        PrefsStore.getBool(State.appContext, State.KEY_HIDE_JD_MSG_PULLBOX, true)

    private fun hookMessageCenterFragment(module: XposedModule, cl: ClassLoader) {
        try {
            val frag = cl.loadClass(CLS_MSG_FRAG)
            for (m in frag.declaredMethods) {
                val n = m.name
                if ((n == "onResume" || n == "onViewCreated" || n == "onHiddenChanged"
                        || n == "initBaseView" || n == "loadCacheView")
                    && m.returnType == Void.TYPE
                ) {
                    HookKit.installMethod(module, F_MSG, "消息页上拉框隐藏", "MessageCenterFragment#$n", m) { chain ->
                        val res = chain.proceed()
                        val root = getFragmentView(chain.thisObject)
                        if (root != null && enabled()) {
                            scheduleSweep(root)
                        }
                        res
                    }
                }
            }
        } catch (t: Throwable) {
            HookState.failed(F_MSG, "消息页上拉框隐藏", "MessageCenterFragment", t.javaClass.simpleName)
        }
    }

    private fun hookResizableView(module: XposedModule, cl: ClassLoader) {
        try {
            val rv = cl.loadClass(CLS_RESIZABLE)
            for (m in rv.declaredMethods) {
                val n = m.name
                when {
                    (n == "initHeight" || n == "realInitHeight"
                        || n == "snapToDefault" || n == "snapToDefaultWithAnim"
                        || n == "snapToTop" || n == "snapToNearestHeight"
                        || n == "snapToNearestHeightWithoutAnim")
                        && m.returnType == Void.TYPE -> {
                        HookKit.installMethod(module, F_MSG, "消息页上拉框隐藏", "ResizableView#$n", m) { chain ->
                            if (enabled()) {
                                (chain.thisObject as? View)?.let { collapseView(it) }
                                HookState.hit(F_MSG)
                                return@installMethod null
                            }
                            chain.proceed()
                        }
                    }
                    (n == "getCurrentHeight" || n == "getmMinHeight" || n == "getmMaxHeight")
                        && m.returnType == Int::class.javaPrimitiveType && m.parameterCount == 0 -> {
                        HookKit.installMethod(module, F_MSG, "消息页上拉框隐藏", "ResizableView#$n", m) { chain ->
                            if (enabled()) return@installMethod 0
                            chain.proceed()
                        }
                    }
                    (n == "onInterceptTouchEvent" || n == "onStartNestedScroll")
                        && m.returnType == Boolean::class.javaPrimitiveType -> {
                        HookKit.installMethod(module, F_MSG, "消息页上拉框隐藏", "ResizableView#$n", m) { chain ->
                            if (enabled()) return@installMethod false
                            chain.proceed()
                        }
                    }
                }
            }
        } catch (t: Throwable) {
            HookState.failed(F_MSG, "消息页上拉框隐藏", "ResizableView", t.javaClass.simpleName)
        }
    }

    private fun hookRecommendChildFrame(module: XposedModule, cl: ClassLoader) {
        try {
            val cf = cl.loadClass(CLS_CHILD_FRAME)
            for (m in cf.declaredMethods) {
                val n = m.name
                if ((n == "setRecyclerView" || n == "onParentScroll" || n == "onSelfScroll")
                    && m.returnType == Void.TYPE
                ) {
                    HookKit.installMethod(module, F_MSG, "消息页上拉框隐藏", "RecommendChildFrame#$n", m) { chain ->
                        if (enabled()) {
                            (chain.thisObject as? View)?.let { collapseView(it) }
                            HookState.hit(F_MSG)
                            return@installMethod null
                        }
                        chain.proceed()
                    }
                } else if ((n == "getChildTop" || n == "getTopSpace")
                    && m.returnType == Int::class.javaPrimitiveType && m.parameterCount == 0
                ) {
                    HookKit.installMethod(module, F_MSG, "消息页上拉框隐藏", "RecommendChildFrame#$n", m) { chain ->
                        if (enabled()) return@installMethod 0
                        chain.proceed()
                    }
                }
            }
        } catch (t: Throwable) {
            HookState.failed(F_MSG, "消息页上拉框隐藏", "RecommendChildFrameLayout", t.javaClass.simpleName)
        }
    }

    private fun hookRecommendFloatWidget(module: XposedModule, cl: ClassLoader) {
        try {
            val fw = cl.loadClass(CLS_FLOAT_WIDGET)
            for (m in fw.declaredMethods) {
                val n = m.name
                if ((n == "initTabWidget" || n == "setWidgetExpand" || n == "insertTabByWord")
                    && m.returnType == Void.TYPE
                ) {
                    HookKit.installMethod(module, F_MSG, "消息页上拉框隐藏", "RecommendFloatWidget#$n", m) { chain ->
                        val v = chain.thisObject as? View
                        if (enabled() && v != null && isMessageCenterWidget(v)) {
                            collapseView(v)
                            HookState.hit(F_MSG)
                            return@installMethod null
                        }
                        chain.proceed()
                    }
                } else if ((n == "getMinFloatHeight" || n == "getMaxFloatHeight" || n == "getFloatBarHeight")
                    && m.returnType == Int::class.javaPrimitiveType
                ) {
                    HookKit.installMethod(module, F_MSG, "消息页上拉框隐藏", "RecommendFloatWidget#$n", m) { chain ->
                        val v = chain.thisObject as? View
                        if (enabled() && v != null && isMessageCenterWidget(v)) {
                            return@installMethod 0
                        }
                        chain.proceed()
                    }
                }
            }
        } catch (t: Throwable) {
            HookState.failed(F_MSG, "消息页上拉框隐藏", "RecommendFloatWidget", t.javaClass.simpleName)
        }
    }

    private fun hookRecommendContentTabWidget(module: XposedModule, cl: ClassLoader) {
        try {
            val tw = cl.loadClass(CLS_TAB_WIDGET)
            for (m in tw.declaredMethods) {
                val n = m.name
                if ((n == "loadRecommendDataNew" || n == "getRecommendSuccess" || n == "settingSlidingTab")
                    && m.returnType == Void.TYPE
                ) {
                    HookKit.installMethod(module, F_MSG, "消息页上拉框隐藏", "RecommendContentTabWidget#$n", m) { chain ->
                        val v = chain.thisObject as? View
                        if (enabled() && v != null && isMessageCenterWidget(v)) {
                            collapseView(v)
                            HookState.hit(F_MSG)
                            return@installMethod null
                        }
                        chain.proceed()
                    }
                }
            }
        } catch (t: Throwable) {
            HookState.failed(F_MSG, "消息页上拉框隐藏", "RecommendContentTabWidget", t.javaClass.simpleName)
        }
    }

    private fun isMessageCenterWidget(v: View?): Boolean {
        if (v == null) return false
        var p = v.parent
        var depth = 0
        while (p is View && depth++ < 10) {
            val cn = p.javaClass.name
            if (CLS_RESIZABLE == cn || CLS_CHILD_FRAME == cn || cn.contains("messagecenter")) {
                return true
            }
            p = p.parent
        }
        return false
    }

    private fun scheduleSweep(root: View) {
        val r = Runnable { sweep(root) }
        root.post(r)
        mainHandler.postDelayed(r, 250)
        mainHandler.postDelayed(r, 800)
    }

    private fun sweep(node: View?) {
        if (node == null || !enabled()) return
        val cls = node.javaClass.name
        if (CLS_RESIZABLE == cls || CLS_CHILD_FRAME == cls
            || (CLS_FLOAT_WIDGET == cls && isMessageCenterWidget(node))
            || (CLS_TAB_WIDGET == cls && isMessageCenterWidget(node))
        ) {
            collapseView(node)
            HookState.hit(F_MSG)
            return
        }
        if (node is ViewGroup) {
            for (i in 0 until node.childCount) {
                sweep(node.getChildAt(i))
            }
        }
    }

    private fun collapseView(v: View?) {
        if (v == null) return
        if (v.visibility != View.GONE) {
            State.log("已隐藏京东消息上拉选项框: ${v.javaClass.simpleName}")
        }
        v.visibility = View.GONE
        v.alpha = 0f
        v.layoutParams?.let { lp ->
            if (lp.height != 0) {
                lp.height = 0
                v.layoutParams = lp
            }
        }
        v.isClickable = false
        v.isEnabled = false
        v.requestLayout()
    }

    private fun getFragmentView(frag: Any?): View? {
        if (frag == null) return null
        var c: Class<*>? = frag.javaClass
        while (c != null && c != Any::class.java) {
            try {
                val gv = c.getDeclaredMethod("getView")
                gv.isAccessible = true
                return gv.invoke(frag) as? View
            } catch (_: NoSuchMethodException) {
                c = c.superclass
            } catch (_: Throwable) {
                return null
            }
        }
        return null
    }
}
