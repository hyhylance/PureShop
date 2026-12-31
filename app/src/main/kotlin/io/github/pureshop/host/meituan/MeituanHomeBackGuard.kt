package io.github.pureshop.host.meituan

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
 * Meituan homepage Back confirmation dialog (only triggers at true Home root).
 */
object MeituanHomeBackGuard {
    private const val F_BACK = "mt_home_back"
    private const val CLS_MAIN = "com.meituan.android.pt.homepage.activity.MainActivity"

    @JvmStatic
    fun install(module: XposedModule, cl: ClassLoader) {
        try {
            val main = cl.loadClass(CLS_MAIN)
            val obp = main.getDeclaredMethod("onBackPressed")
            HookKit.installMethod(module, F_BACK, "首页返回刷新确认", "MainActivity#onBackPressed", obp) { chain ->
                val act = chain.thisObject as? Activity
                if (act != null && PrefsStore.getBool(State.appContext, State.KEY_HOME_BACK_DIALOG, true)) {
                    val home = findHomeFragment(act)
                    if (home != null && HomeBackDialogHelper.isFragmentAtRoot(
                            act, home,
                            "EventSupportFragment", "ActivityLifeCycleFragment", "ReportFragment", "SupportRequestManagerFragment"
                        )
                    ) {
                        HookState.hit(F_BACK)
                        if (HomeBackDialogHelper.isShowing()) {
                            HomeBackDialogHelper.dismissAndExit(act, "美团")
                        } else {
                            HomeBackDialogHelper.show(act, "美团") { refreshHome(act, home) }
                        }
                        return@installMethod null
                    }
                }
                chain.proceed()
            }
        } catch (t: Throwable) {
            HookState.failed(F_BACK, "首页返回刷新确认", "MainActivity#onBackPressed", t.javaClass.simpleName)
        }
    }

    private fun findHomeFragment(act: Activity): Any? = runCatching {
        val sfm = ReflectUtil.callNoArg(act, "getSupportFragmentManager") ?: return null
        val list = ReflectUtil.callNoArg(sfm, "getFragments") as? List<*> ?: return null
        list.firstOrNull { it != null && it.javaClass.name.contains("HomepageMbcFragment") }
    }.getOrNull()

    private fun refreshHome(act: Activity, homeFrag: Any) {
        val root = (ReflectUtil.callNoArg(homeFrag, "getView") as? View) ?: act.window?.decorView
        HomeBackDialogHelper.scrollTopAndRefresh(root)
    }
}
