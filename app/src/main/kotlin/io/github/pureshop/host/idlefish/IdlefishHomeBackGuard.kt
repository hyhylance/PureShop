package io.github.pureshop.host.idlefish

import android.annotation.SuppressLint
import android.app.Activity
import android.view.View
import io.github.libxposed.api.XposedModule
import io.github.pureshop.core.HookKit
import io.github.pureshop.core.HookState
import io.github.pureshop.core.PrefsStore
import io.github.pureshop.core.ReflectUtil
import io.github.pureshop.core.State
import io.github.pureshop.ui.HomeBackDialogHelper

/**
 * Idlefish homepage Back confirmation dialog (only triggers when on Home tab 0 root).
 */
object IdlefishHomeBackGuard {
    private const val F_BACK = "fish_home_back"
    private const val CLS_MAIN = "com.taobao.idlefish.maincontainer.activity.MainActivity"

    @JvmStatic
    fun install(module: XposedModule, cl: ClassLoader) {
        try {
            val main = cl.loadClass(CLS_MAIN)
            val obp = main.getDeclaredMethod("onBackPressed")
            HookKit.installMethod(module, F_BACK, "首页返回刷新确认", "MainActivity#onBackPressed", obp) { chain ->
                val act = chain.thisObject as? Activity
                if (act != null && PrefsStore.getBool(State.appContext, State.KEY_HOME_BACK_DIALOG, true)
                    && isAtHomeTabRoot(act)
                ) {
                    HookState.hit(F_BACK)
                    if (HomeBackDialogHelper.isShowing()) {
                        HomeBackDialogHelper.dismissAndExit(act, "闲鱼")
                    } else {
                        HomeBackDialogHelper.show(act, "闲鱼") {
                            HomeBackDialogHelper.scrollTopAndRefresh(act.window?.decorView)
                        }
                    }
                    return@installMethod null
                }
                chain.proceed()
            }
        } catch (t: Throwable) {
            HookState.failed(F_BACK, "首页返回刷新确认", "MainActivity#onBackPressed", t.javaClass.simpleName)
        }
    }

    @SuppressLint("DiscouragedApi")
    private fun isAtHomeTabRoot(act: Activity): Boolean = runCatching {
        if (!HomeBackDialogHelper.isBackStackEmpty(act)) return false
        val indId = act.resources.getIdentifier("id_indicator", "id", act.packageName)
        if (indId == 0) return false
        val ind = act.findViewById<View>(indId) ?: return false
        val idx = ReflectUtil.callNoArg(ind, "getCurrentIndex") as? Int ?: return false
        idx == 0
    }.getOrDefault(false)
}
