package io.github.pureshop.ui

import android.app.Activity
import android.app.AlertDialog
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import io.github.pureshop.core.ReflectUtil
import io.github.pureshop.core.State
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Shared PureDuPan-style home Back confirmation dialog used by JD and PDD
 * (matching Taobao's verified HomeBackGuard experience).
 */
object HomeBackDialogHelper {
    private val main = Handler(Looper.getMainLooper())
    private val showing = AtomicBoolean(false)
    private var dialogRef = WeakReference<AlertDialog>(null)
    @Volatile
    private var shownAt: Long = 0L

    @JvmStatic
    fun isShowing(): Boolean = showing.get()

    @JvmStatic
    fun dismissAndExit(act: Activity, hostLabel: String) {
        main.post {
            try {
                val d = dialogRef.get()
                if (d != null && d.isShowing) d.dismiss()
            } catch (_: Throwable) {
            } finally {
                showing.set(false)
                dialogRef.clear()
            }
            exitHost(act, hostLabel)
        }
    }

    @JvmStatic
    fun show(act: Activity?, hostLabel: String, onRefresh: Runnable?) {
        main.post {
            try {
                if (act == null || act.isFinishing || showing.get()) return@post
                var handledByButton = false
                val d = act.resources.displayMetrics.density
                val dlg = AlertDialog.Builder(act, UiStyle.dialogTheme(act))
                    .setTitle("返回提示")
                    .setMessage("是否刷新首页推荐？\n再次按返回键将退出$hostLabel")
                    .setPositiveButton("刷新") { _, _ ->
                        handledByButton = true
                        showing.set(false)
                        dialogRef.clear()
                        State.log("用户选择刷新${hostLabel}首页")
                        if (onRefresh != null) {
                            try {
                                onRefresh.run()
                            } catch (t: Throwable) {
                                State.log("home refresh err: ${t.message}")
                            }
                        }
                    }
                    .setNegativeButton("取消") { _, _ ->
                        handledByButton = true
                        showing.set(false)
                        dialogRef.clear()
                    }
                    .create()

                dlg.setCanceledOnTouchOutside(false)
                // Works for both 3-button Back and Android 17 predictive Back gesture
                dlg.setOnCancelListener {
                    showing.set(false)
                    dialogRef.clear()
                    if (!handledByButton && (System.currentTimeMillis() - shownAt) >= 200L) {
                        exitHost(act, hostLabel)
                    }
                }
                dlg.setOnDismissListener {
                    showing.set(false)
                    dialogRef.clear()
                }

                showing.set(true)
                shownAt = System.currentTimeMillis()
                dialogRef = WeakReference(dlg)
                dlg.create()
                val win = dlg.window
                if (win != null) SettingsWidgets.applyCardStyle(win, d, false)
                dlg.show()
                if (win != null) UiStyle.animateDialogEntry(win.decorView, d)
            } catch (t: Throwable) {
                showing.set(false)
                State.log("showBackDialog err: ${t.message}")
            }
        }
    }

    @JvmStatic
    fun exitHost(act: Activity, hostLabel: String) {
        State.log("再次返回，退出${hostLabel}至后台")
        try {
            act.moveTaskToBack(true)
        } catch (_: Throwable) {
            try { act.finish() } catch (_: Throwable) {}
        }
    }

    /** Scroll visible RecyclerViews inside root to position 0 and fire any SwipeRefresh/PullRefresh listener. */
    @JvmStatic
    fun scrollTopAndRefresh(root: View?): Boolean {
        if (root == null) return false
        val rcvs = ArrayList<View>()
        findBySubstr(root, "RecyclerView", rcvs)
        for (rcv in rcvs) {
            if (rcv.isShown) {
                try {
                    ReflectUtil.call(rcv, "scrollToPosition", arrayOf(Int::class.javaPrimitiveType!!), 0)
                } catch (_: Throwable) {}
            }
        }
        val refreshViews = ArrayList<View>()
        findBySubstr(root, "Refresh", refreshViews)
        for (rv in refreshViews) {
            if (!rv.isShown) continue
            if (fireRefreshListener(rv)) return true
        }
        return false
    }

    private fun fireRefreshListener(v: View): Boolean {
        var cls: Class<*>? = v.javaClass
        while (cls != null && cls != Any::class.java) {
            for (f in cls.declaredFields) {
                try {
                    f.isAccessible = true
                    val obj = f.get(v) ?: continue
                    val fn = f.name.lowercase()
                    val tn = f.type.name.lowercase()
                    if (fn.contains("listener") || tn.contains("refreshlistener")) {
                        val onRef = ReflectUtil.findMethod(obj.javaClass, "onRefresh")
                        if (onRef != null && onRef.parameterCount == 0) {
                            onRef.isAccessible = true
                            onRef.invoke(obj)
                            return true
                        }
                    }
                } catch (_: Throwable) {}
            }
            cls = cls.superclass
        }
        return false
    }

    private fun findBySubstr(v: View?, substr: String, out: MutableList<View>) {
        if (v == null) return
        if (v.javaClass.simpleName.contains(substr)) out.add(v)
        if (v is ViewGroup) {
            for (i in 0 until v.childCount) {
                findBySubstr(v.getChildAt(i), substr, out)
            }
        }
    }

    /**
     * Returns true ONLY when the host Activity is truly at the root of its Home fragment:
     * - Activity is alive and has window focus (no popup/dialog on top)
     * - SupportFragmentManager back stack is empty (no NewSearchFragment / overlay fragment pushed)
     * - homeFrag is added, visible, resumed, and NOT hidden
     * - homeFrag's childFragmentManager back stack is empty
     * - No other visible, resumed non-utility fragment is stacked on top of homeFrag
     */
    @JvmStatic
    fun isFragmentAtRoot(act: Activity?, homeFrag: Any?, vararg allowedSimpleNames: String): Boolean {
        if (act == null || act.isFinishing || !act.hasWindowFocus() || homeFrag == null) {
            return false
        }
        try {
            if (ReflectUtil.callNoArg(homeFrag, "isHidden") == true) return false
            if (ReflectUtil.callNoArg(homeFrag, "isVisible") == false) return false
            if (ReflectUtil.callNoArg(homeFrag, "isResumed") == false) return false
        } catch (_: Throwable) {}

        // If user is typing in a search box / EditText, let Back close input/search first
        if (act.currentFocus is EditText) return false

        try {
            val sfm = ReflectUtil.callNoArg(act, "getSupportFragmentManager")
            if (sfm != null) {
                val bs = ReflectUtil.callNoArg(sfm, "getBackStackEntryCount")
                if (bs is Int && bs > 0) return false
                val fragsObj = ReflectUtil.callNoArg(sfm, "getFragments")
                if (fragsObj is List<*>) {
                    for (f in fragsObj) {
                        if (f == null || f === homeFrag) continue
                        if (ReflectUtil.callNoArg(f, "isHidden") == true) continue
                        if (ReflectUtil.callNoArg(f, "isVisible") == false) continue
                        if (ReflectUtil.callNoArg(f, "isResumed") == false) continue
                        val sn = f.javaClass.simpleName
                        val allowed = allowedSimpleNames.any { sn.contains(it) }
                        if (!allowed) return false
                    }
                }
            }
        } catch (_: Throwable) {}

        try {
            val cfm = ReflectUtil.callNoArg(homeFrag, "getChildFragmentManager")
            if (cfm != null) {
                val bs = ReflectUtil.callNoArg(cfm, "getBackStackEntryCount")
                if (bs is Int && bs > 0) return false
            }
        } catch (_: Throwable) {}

        return true
    }

    @JvmStatic
    fun isBackStackEmpty(act: Activity?): Boolean {
        if (act == null || act.isFinishing || !act.hasWindowFocus()) return false
        if (act.currentFocus is EditText) return false
        try {
            val sfm = ReflectUtil.callNoArg(act, "getSupportFragmentManager")
            if (sfm != null) {
                val bs = ReflectUtil.callNoArg(sfm, "getBackStackEntryCount")
                if (bs is Int && bs > 0) return false
            }
        } catch (_: Throwable) {}
        return true
    }

    @JvmStatic
    fun disposeForReload() {
        main.removeCallbacksAndMessages(null)
        val d = dialogRef.get()
        if (d != null && d.isShowing) {
            try { d.dismiss() } catch (_: Throwable) {}
        }
        showing.set(false)
        dialogRef.clear()
    }
}
