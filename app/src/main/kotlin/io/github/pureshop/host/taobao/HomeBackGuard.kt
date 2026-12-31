package io.github.pureshop.host.taobao

import android.app.Activity
import android.app.AlertDialog
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import io.github.libxposed.api.XposedModule
import io.github.pureshop.core.HookKit
import io.github.pureshop.core.HookState
import io.github.pureshop.core.PrefsStore
import io.github.pureshop.core.ReflectUtil
import io.github.pureshop.core.State
import io.github.pureshop.ui.HomeBackDialogHelper
import io.github.pureshop.ui.SettingsWidgets
import io.github.pureshop.ui.UiStyle
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Disables automatic homepage back-refresh (from product/search/external pages)
 * and replaces the homepage Back press with a confirmation dialog:
 *   - 「刷新」: triggers a real homepage refresh
 *   - 「取消」: dismisses the dialog and stays on the current screen
 *   - Second Back press while dialog is visible: exits Taobao (moveTaskToBack)
 */
object HomeBackGuard {
    const val F_BACK_REFRESH = "back_refresh"
    const val F_BACK_DIALOG = "back_dialog"

    private const val CLS_SMART =
        "com.taobao.infoflow.taobao.subservice.biz.searchbacksmartrefreshservice.SmartBackRefreshServiceImpl"
    private const val CLS_CLICK_TRIGGER = "tb.s33"
    private const val CLS_EXIT = "com.taobao.tao.topmultitab.service.appexit.TaoAppExitServiceImpl"

    private val mainHandler = Handler(Looper.getMainLooper())
    private val dialogShowing = AtomicBoolean(false)
    private var dialogRef = WeakReference<AlertDialog>(null)
    @Volatile
    private var dialogShownAt = 0L

    @JvmStatic
    fun install(module: XposedModule, cl: ClassLoader) {
        hookSmartBackRefresh(module, cl)
        hookClickBackTrigger(module, cl)
        hookExitByBack(module, cl)
        hookDisablePullRefresh(module, cl)
    }

    private fun hookDisablePullRefresh(module: XposedModule, cl: ClassLoader) {
        val cls = HookKit.loadClass(cl, "com.taobao.uikit.extend.component.refresh.TBSwipeRefreshLayout") ?: return
        val enable = ReflectUtil.findMethod(cls, "enablePullRefresh", Boolean::class.javaPrimitiveType!!)
        if (enable != null) {
            HookKit.installMethod(
                module, F_BACK_REFRESH, "取消下拉刷新", "TBSwipeRefreshLayout#enablePullRefresh", enable
            ) { chain ->
                if (PrefsStore.getBool(State.appContext, State.KEY_DISABLE_PULL_REFRESH, false)) {
                    return@installMethod chain.proceed(arrayOf<Any?>(false))
                }
                chain.proceed()
            }
        }
        val pullTouch = ReflectUtil.findMethod(
            cls, "handlePullTouchEvent", MotionEvent::class.java, Int::class.javaPrimitiveType!!
        )
        if (pullTouch != null && pullTouch.returnType == Boolean::class.javaPrimitiveType) {
            HookKit.installMethod(
                module, F_BACK_REFRESH, "取消下拉刷新", "TBSwipeRefreshLayout#handlePullTouchEvent", pullTouch
            ) { chain ->
                if (PrefsStore.getBool(State.appContext, State.KEY_DISABLE_PULL_REFRESH, false)) {
                    HookState.hit(F_BACK_REFRESH)
                    return@installMethod false
                }
                chain.proceed()
            }
        }
    }

    private fun hookSmartBackRefresh(module: XposedModule, cl: ClassLoader) {
        val cls = HookKit.loadClass(cl, CLS_SMART)
        if (cls == null) {
            HookState.failed(F_BACK_REFRESH, "首页返回刷新禁用", "SmartBackRefreshServiceImpl", "类不存在")
            return
        }
        val boolMethods = arrayOf(
            "enableBaseRefresh", "enableIpvBackRefresh", "enableNdIpvRefresh",
            "enableNonFeedRefresh", "enableNormalBackRefresh", "enableOutLinkBackRefresh",
            "enablePaySuccessBackRefresh", "enableSearchBackRefresh", "enableSearchClickCheck"
        )
        for (name in boolMethods) {
            val m = ReflectUtil.findMethod(cls, name)
            if (m == null || m.returnType != Boolean::class.javaPrimitiveType) continue
            HookKit.installMethod(module, F_BACK_REFRESH, "首页返回刷新禁用", name, m) { chain ->
                try {
                    HookState.entry(F_BACK_REFRESH)
                    if (PrefsStore.getBool(State.appContext, State.KEY_BLOCK_BACK_REFRESH, true)) {
                        val n = HookState.hit(F_BACK_REFRESH)
                        if (n <= 3L || n % 50L == 0L) {
                            State.log("已阻止首页自动返回刷新: $name (第 $n 次)")
                        }
                        return@installMethod false
                    }
                } catch (_: Throwable) {
                }
                chain.proceed()
            }
        }
    }

    private fun hookClickBackTrigger(module: XposedModule, cl: ClassLoader) {
        val cls = HookKit.loadClass(cl, CLS_CLICK_TRIGGER) ?: return
        val m = ReflectUtil.findMethod(cls, "a")
        if (m == null || m.returnType != Void.TYPE) return
        HookKit.installMethod(
            module, F_BACK_REFRESH, "首页返回刷新禁用", "clickBackTrigger", m,
            HookKit.skipVoid(
                F_BACK_REFRESH, m,
                { PrefsStore.getBool(State.appContext, State.KEY_BLOCK_BACK_REFRESH, true) },
                "已阻止点击商品返回刷新"
            )
        )
    }

    private fun hookExitByBack(module: XposedModule, cl: ClassLoader) {
        val cls = HookKit.loadClass(cl, CLS_EXIT)
        if (cls == null) {
            HookState.failed(F_BACK_DIALOG, "首页返回确认弹窗", "TaoAppExitServiceImpl", "类不存在")
            return
        }
        val m = ReflectUtil.findMethod(cls, "exitBy2Click")
        if (m == null || m.returnType != Boolean::class.javaPrimitiveType) {
            HookState.failed(F_BACK_DIALOG, "首页返回确认弹窗", "exitBy2Click", "签名不匹配")
            return
        }
        HookKit.installMethod(module, F_BACK_DIALOG, "首页返回确认弹窗", "exitBy2Click", m) { chain ->
            try {
                HookState.entry(F_BACK_DIALOG)
                if (!PrefsStore.getBool(State.appContext, State.KEY_HOME_BACK_DIALOG, true)) {
                    return@installMethod chain.proceed()
                }
                val self = chain.thisObject
                val act = ReflectUtil.callNoArg(self, "getActivity") as? Activity
                    ?: return@installMethod chain.proceed()
                if (act.isFinishing) return@installMethod chain.proceed()
                if (!dialogShowing.get() && !HomeBackDialogHelper.isBackStackEmpty(act)) {
                    return@installMethod chain.proceed()
                }

                // Second Back press while dialog is already open -> exit immediately
                if (dialogShowing.get()) {
                    dismissDialog()
                    exitApp(act, self)
                    HookState.hit(F_BACK_DIALOG)
                    return@installMethod true
                }

                showDialog(act, self)
                HookState.hit(F_BACK_DIALOG)
                return@installMethod true
            } catch (t: Throwable) {
                State.log("home back dialog err: ${t.message}")
                chain.proceed()
            }
        }
    }

    private fun showDialog(act: Activity, exitService: Any?) {
        mainHandler.post {
            try {
                if (act.isFinishing || dialogShowing.get()) return@post
                val handledByButton = booleanArrayOf(false)
                val d = act.resources.displayMetrics.density
                val dlg = AlertDialog.Builder(act, UiStyle.dialogTheme(act))
                    .setTitle("返回提示")
                    .setMessage("是否刷新首页推荐？\n再次按返回键将退出淘宝")
                    .setPositiveButton("刷新") { _, _ ->
                        handledByButton[0] = true
                        dialogShowing.set(false)
                        dialogRef.clear()
                        triggerHomeRefresh(act, exitService)
                    }
                    .setNegativeButton("取消") { _, _ ->
                        handledByButton[0] = true
                        dialogShowing.set(false)
                        dialogRef.clear()
                    }
                    .create()

                dlg.setCanceledOnTouchOutside(false)
                // Works for both 3-button Back and Android 17 predictive Back gesture
                dlg.setOnCancelListener {
                    dialogShowing.set(false)
                    dialogRef.clear()
                    if (!handledByButton[0] && (System.currentTimeMillis() - dialogShownAt) >= 200L) {
                        exitApp(act, exitService)
                    }
                }
                dlg.setOnDismissListener {
                    dialogShowing.set(false)
                    dialogRef.clear()
                }

                dialogShowing.set(true)
                dialogShownAt = System.currentTimeMillis()
                dialogRef = WeakReference(dlg)
                dlg.create()
                val win = dlg.window
                if (win != null) SettingsWidgets.applyCardStyle(win, d, false)
                dlg.show()
                if (win != null) UiStyle.animateDialogEntry(win.decorView, d)
            } catch (t: Throwable) {
                dialogShowing.set(false)
                State.log("showBackDialog err: ${t.message}")
            }
        }
    }

    private fun dismissDialog() {
        mainHandler.post {
            try {
                val d = dialogRef.get()
                if (d != null && d.isShowing) d.dismiss()
            } catch (_: Throwable) {
            } finally {
                dialogShowing.set(false)
                dialogRef.clear()
            }
        }
    }

    private fun exitApp(act: Activity, exitService: Any?) {
        State.log("再次返回，退出淘宝至后台")
        try {
            val lifecycle = ReflectUtil.getFieldValue(exitService, "mLifecycleService")
            if (lifecycle != null) ReflectUtil.callNoArg(lifecycle, "onWillExit")
        } catch (_: Throwable) {
        }
        try {
            act.moveTaskToBack(true)
        } catch (_: Throwable) {
            try {
                act.finish()
            } catch (_: Throwable) {
            }
        }
    }

    /** Triggers Taobao's own homepage SwipeRefreshLayout refresh listener (and scrolls RecyclerView to top). */
    private fun triggerHomeRefresh(act: Activity, exitService: Any?) {
        State.log("用户选择刷新首页")
        mainHandler.post {
            try {
                // 1. Try IPullDownService.setRefreshing(true)
                val pullDown = ReflectUtil.getFieldValue(exitService, "mPullDownService")
                if (pullDown != null) {
                    try {
                        ReflectUtil.call(
                            pullDown, "setRefreshing",
                            arrayOf(Boolean::class.javaPrimitiveType!!), true
                        )
                    } catch (_: Throwable) {
                    }
                }
                // 2. Find visible TBSwipeRefreshLayout / HomeSwipeRefreshLayout and fire its OnPullRefreshListener
                val decor = act.window?.decorView ?: return@post
                val refreshViews = ArrayList<View>()
                findBySimpleName(decor, "SwipeRefreshLayout", refreshViews)
                var fired = false
                for (rv in refreshViews) {
                    if (!rv.isShown) continue
                    // Scroll inner RecyclerView to top if present
                    val rcvs = ArrayList<View>()
                    findBySimpleName(rv, "RecyclerView", rcvs)
                    for (rcv in rcvs) {
                        if (rcv.isShown) {
                            try {
                                ReflectUtil.call(
                                    rcv, "scrollToPosition",
                                    arrayOf(Int::class.javaPrimitiveType!!), 0
                                )
                            } catch (_: Throwable) {
                            }
                        }
                    }
                    // Invoke mOnPullRefreshListener.onRefresh() directly (setRefreshing alone may not trigger it)
                    if (fireRefreshListener(rv)) {
                        fired = true
                        break
                    }
                }
                if (!fired) {
                    State.log("未找到活跃下拉刷新监听器，已尝试 IPullDownService.setRefreshing")
                }
            } catch (t: Throwable) {
                State.log("triggerHomeRefresh err: ${t.message}")
            }
        }
    }

    private fun fireRefreshListener(swipeLayout: View): Boolean {
        var cls: Class<*>? = swipeLayout.javaClass
        while (cls != null && cls != Any::class.java) {
            for (f in cls.declaredFields) {
                try {
                    f.isAccessible = true
                    val v = f.get(swipeLayout) ?: continue
                    val fn = f.name.lowercase()
                    val tn = f.type.name.lowercase()
                    if (fn.contains("listener") || tn.contains("onpullrefreshlistener") || tn.contains("onrefreshlistener")) {
                        val onRef = ReflectUtil.findMethod(v.javaClass, "onRefresh")
                        if (onRef != null) {
                            onRef.isAccessible = true
                            onRef.invoke(v)
                            State.log("已触发首页刷新回调: ${v.javaClass.name}")
                            return true
                        }
                    }
                } catch (_: Throwable) {
                }
            }
            cls = cls.superclass
        }
        return false
    }

    private fun findBySimpleName(v: View?, substr: String, out: MutableList<View>) {
        if (v == null) return
        if (v.javaClass.simpleName.contains(substr)) out.add(v)
        if (v is ViewGroup) {
            for (i in 0 until v.childCount) {
                findBySimpleName(v.getChildAt(i), substr, out)
            }
        }
    }
}
