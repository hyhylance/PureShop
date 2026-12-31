package io.github.pureshop.host.pdd

import android.graphics.Canvas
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
 * PDD「消息」(「聊天」) page cleaner:
 * Hides bottom product recommendations (ConstraintLayout wrapping ScrollSpeedOptProductListView)
 * inside ChatParentProductListView, keeping all chat conversations completely intact.
 */
object PddChatCleaner {
    private const val F_CHAT = "pdd_chat_rec"
    private const val CLS_CHAT_FRAG = "com.xunmeng.pinduoduo.chat.chatBiz.conversation.fragment.ChatTabFragment"
    private const val CLS_CHAT_PARENT = "com.xunmeng.pinduoduo.app_base_ui.widget.nest_recycler.ChatParentProductListView"
    private const val CLS_PRODUCT_LIST = "com.xunmeng.android_ui.widget.ScrollSpeedOptProductListView"
    private val mainHandler = Handler(Looper.getMainLooper())

    @JvmStatic
    fun install(module: XposedModule, cl: ClassLoader) {
        hookChatTabFragment(module, cl)
        hookChatParentList(module, cl)
    }

    private fun hideRecommend(): Boolean =
        PrefsStore.getBool(State.appContext, State.KEY_HIDE_PDD_CHAT_RECOMMEND, true)

    private fun hookChatTabFragment(module: XposedModule, cl: ClassLoader) {
        try {
            val frag = cl.loadClass(CLS_CHAT_FRAG)
            for (m in frag.declaredMethods) {
                val n = m.name
                if ((n == "onResume" || n == "onBecomeVisible"
                        || n == "onHiddenChanged" || n == "initView")
                    && m.returnType == Void.TYPE
                ) {
                    HookKit.installMethod(module, F_CHAT, "聊天页推荐隐藏", "ChatTabFragment#$n", m) { chain ->
                        val res = chain.proceed()
                        getFragmentView(chain.thisObject)?.let { scheduleSweep(it) }
                        res
                    }
                }
            }
        } catch (t: Throwable) {
            HookState.failed(F_CHAT, "聊天页推荐隐藏", "ChatTabFragment", t.javaClass.simpleName)
        }
    }

    private fun hookChatParentList(module: XposedModule, cl: ClassLoader) {
        try {
            val cp = cl.loadClass(CLS_CHAT_PARENT)
            val ol = cp.getDeclaredMethod(
                "onLayout",
                Boolean::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType
            )
            HookKit.installMethod(module, F_CHAT, "聊天页推荐隐藏", "ChatParentProductListView#onLayout", ol) { chain ->
                val res = chain.proceed()
                (chain.thisObject as? ViewGroup)?.let { cleanChatParent(it) }
                res
            }
            val draw = cp.getDeclaredMethod("onDraw", Canvas::class.java)
            HookKit.installMethod(module, F_CHAT, "聊天页推荐隐藏", "ChatParentProductListView#onDraw", draw) { chain ->
                (chain.thisObject as? ViewGroup)?.let { cleanChatParent(it) }
                chain.proceed()
            }
            val sns = cp.getDeclaredMethod(
                "onStartNestedScroll",
                View::class.java,
                View::class.java,
                Int::class.javaPrimitiveType
            )
            HookKit.installMethod(module, F_CHAT, "聊天页推荐隐藏", "ChatParentProductListView#onStartNestedScroll", sns) { chain ->
                if (hideRecommend()) return@installMethod false
                chain.proceed()
            }
        } catch (t: Throwable) {
            HookState.failed(F_CHAT, "聊天页推荐隐藏", "ChatParentProductListView", t.javaClass.simpleName)
        }
    }

    private fun scheduleSweep(root: View) {
        val r = Runnable { sweep(root) }
        root.post(r)
        mainHandler.postDelayed(r, 250)
        mainHandler.postDelayed(r, 850)
    }

    private fun sweep(node: View?) {
        if (node == null) return
        if (node.javaClass.name == CLS_CHAT_PARENT && node is ViewGroup) {
            cleanChatParent(node)
            return
        }
        if (node is ViewGroup) {
            for (i in 0 until node.childCount) {
                sweep(node.getChildAt(i))
            }
        }
    }

    private fun cleanChatParent(parent: ViewGroup) {
        val hr = hideRecommend()
        for (i in 0 until parent.childCount) {
            val child = parent.getChildAt(i) ?: continue
            // ONLY hide the wrapper item containing ScrollSpeedOptProductListView (product feed).
            // All conversation rows (ConstraintLayout with tv_title / tv_content / avatars) stay intact.
            if (PddPersonalCleaner.containsClass(child, CLS_PRODUCT_LIST)) {
                if (hr) {
                    var changed = child.visibility != View.GONE
                    val lp = child.layoutParams
                    if (lp != null && lp.height != 0) {
                        lp.height = 0
                        child.layoutParams = lp
                        changed = true
                    }
                    child.tag = "pureshop_hidden"
                    child.visibility = View.GONE
                    child.alpha = 0f
                    PddPersonalCleaner.findByClass(child, CLS_PRODUCT_LIST)?.visibility = View.GONE
                    if (changed) {
                        child.requestLayout()
                        HookState.hit(F_CHAT)
                        State.log("已隐藏拼多多聊天页底部商品推荐")
                    }
                } else if (child.visibility == View.GONE && child.tag == "pureshop_hidden") {
                    child.tag = null
                    child.visibility = View.VISIBLE
                    child.alpha = 1f
                    val lp = child.layoutParams
                    if (lp != null && lp.height == 0) {
                        lp.height = ViewGroup.LayoutParams.WRAP_CONTENT
                        child.layoutParams = lp
                    }
                    child.requestLayout()
                }
            }
        }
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
