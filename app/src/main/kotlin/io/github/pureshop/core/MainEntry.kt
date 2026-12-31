package io.github.pureshop.core

import android.app.Activity
import android.app.Application
import android.content.Context
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface
import io.github.pureshop.host.ele.EleHost
import io.github.pureshop.host.idlefish.IdlefishHost
import io.github.pureshop.host.jd.JdHost
import io.github.pureshop.host.meituan.MeituanHost
import io.github.pureshop.host.pdd.PddHost
import io.github.pureshop.host.taobao.TaobaoHost
import io.github.pureshop.ui.FloatingBarController
import io.github.pureshop.ui.HomeBackDialogHelper
import io.github.pureshop.ui.SettingsDialogs
import java.lang.ref.WeakReference

/**
 * Single libxposed API 102 entry point for PureShop.
 * Dispatches by packageName to isolated host modules and skips utility subprocesses.
 */
class MainEntry : XposedModule() {

    override fun onPackageLoaded(param: XposedModuleInterface.PackageLoadedParam) {
        val host = HostApp.fromPackage(param.packageName)
        if (host == HostApp.UNKNOWN) return

        val proc = currentProcessName()
        State.currentHost = host
        State.processName = proc
        State.isMainProcess = host.isMainProcess(proc)
        if (!State.isMainProcess) return

        val cl = param.defaultClassLoader
        State.classLoader = cl
        State.log(
            "onPackageLoaded host=${host.labelEn} version=${BuildInfo.VERSION_NAME} build=${BuildInfo.BUILD_STAMP}"
        )
        installForHost(host, cl)
    }

    override fun onHotReloading(param: XposedModuleInterface.HotReloadingParam): Boolean {
        State.log("onHotReloading build=${BuildInfo.BUILD_STAMP}")
        CommandReceiver.unregister(State.appContext)
        runCatching {
            SettingsDialogs.disposeForReload()
            FloatingBarController.disposeForReload()
            HomeBackDialogHelper.disposeForReload()
        }
        return true
    }

    override fun onHotReloaded(param: XposedModuleInterface.HotReloadedParam) {
        val liveApp = currentApplication()
        val pkg = liveApp?.packageName.orEmpty()
        val host = HostApp.fromPackage(pkg)
        if (host == HostApp.UNKNOWN) return

        val proc = currentProcessName()
        State.currentHost = host
        State.processName = proc
        State.isMainProcess = host.isMainProcess(proc)
        if (!State.isMainProcess) return

        if (liveApp != null) {
            State.appContext = liveApp
            State.classLoader = liveApp.classLoader
            State.loadConfig(liveApp)
            CommandReceiver.register(liveApp)
        }
        State.reloadCount.incrementAndGet()
        State.log(
            "onHotReloaded #${State.reloadCount.get()} host=${host.labelEn} build=${BuildInfo.BUILD_STAMP} appReady=${liveApp != null}"
        )

        val cl = State.classLoader ?: return
        State.hookCount.set(0)
        HookState.resetForReload()
        installForHost(host, cl)
    }

    private fun installForHost(host: HostApp, cl: ClassLoader) {
        hookApplicationAttach()
        when (host) {
            HostApp.TAOBAO -> TaobaoHost.install(this, cl)
            HostApp.JD -> JdHost.install(this, cl)
            HostApp.PDD -> PddHost.install(this, cl)
            HostApp.MEITUAN -> MeituanHost.install(this, cl)
            HostApp.ELE -> EleHost.install(this, cl)
            HostApp.IDLEFISH -> IdlefishHost.install(this, cl)
            HostApp.UNKNOWN -> Unit
        }
        val broken = HookState.brokenSummary()
        State.log(
            "installAll done: host=${host.labelEn} hooks=${State.hookCount.get()} broken=${broken.ifEmpty { "none" }}"
        )
    }

    private fun hookApplicationAttach() {
        try {
            val attach = Application::class.java.getDeclaredMethod("attach", Context::class.java)
            HookKit.installMethod(this, "core", "应用生命周期", "attach", attach) { chain ->
                val res = chain.proceed()
                runCatching {
                    HookState.entry("core")
                    val ctx = chain.getArg(0) as? Context
                    if (ctx != null) {
                        State.appContext = ctx.applicationContext ?: ctx
                        State.loadConfig(State.appContext)
                        CommandReceiver.register(State.appContext)
                    }
                }
                res
            }
        } catch (t: Throwable) {
            HookState.failed("core", "应用生命周期", "attach", t.javaClass.simpleName)
        }
    }

    companion object {
        @JvmStatic
        fun hookCommonActivityLifecycle(module: XposedModule) {
            try {
                val onResume = Activity::class.java.getDeclaredMethod("onResume")
                HookKit.installMethod(module, "core", "页面生命周期", "Activity#onResume", onResume) { chain ->
                    val res = chain.proceed()
                    runCatching {
                        val act = chain.thisObject as? Activity ?: return@runCatching
                        State.currentActivity = WeakReference(act)
                        if (isMainActivityForHost(act.javaClass.name)) {
                            FloatingEntry.attach(act)
                            act.window?.decorView?.postDelayed({ FloatingEntry.attach(act) }, 450)
                        }
                    }
                    res
                }
            } catch (t: Throwable) {
                HookState.failed("core", "页面生命周期", "Activity#onResume", t.javaClass.simpleName)
            }

            try {
                val onFocus = Activity::class.java.getDeclaredMethod("onWindowFocusChanged", Boolean::class.javaPrimitiveType)
                HookKit.installMethod(module, "core", "页面生命周期", "Activity#onWindowFocusChanged", onFocus) { chain ->
                    val res = chain.proceed()
                    runCatching {
                        val act = chain.thisObject as? Activity ?: return@runCatching
                        if (chain.getArg(0) == true && isMainActivityForHost(act.javaClass.name)) {
                            FloatingEntry.attach(act)
                        }
                    }
                    res
                }
            } catch (t: Throwable) {
                HookState.failed("core", "页面生命周期", "Activity#onWindowFocusChanged", t.javaClass.simpleName)
            }
        }

        private fun isMainActivityForHost(cls: String): Boolean = when (State.currentHost) {
            HostApp.JD -> cls == "com.jingdong.app.mall.MainFrameActivity"
            HostApp.PDD -> cls == "com.xunmeng.pinduoduo.ui.activity.HomeActivity"
                || cls == "com.xunmeng.pinduoduo.ui.activity.MainFrameActivity"
            HostApp.MEITUAN -> cls == "com.meituan.android.pt.homepage.activity.MainActivity"
            HostApp.ELE -> cls == "me.ele.application.ui.Launcher.LauncherActivity"
                || cls == "me.ele.Launcher"
            HostApp.IDLEFISH -> cls == "com.taobao.idlefish.maincontainer.activity.MainActivity"
            else -> false
        }

        private fun currentApplication(): Application? = runCatching {
            val at = Class.forName("android.app.ActivityThread")
            at.getMethod("currentApplication").invoke(null) as? Application
        }.getOrNull()

        private fun currentProcessName(): String {
            return runCatching { Application.getProcessName() }.getOrElse {
                runCatching {
                    val at = Class.forName("android.app.ActivityThread")
                    at.getMethod("currentProcessName").invoke(null)?.toString().orEmpty()
                }.getOrDefault("")
            }
        }
    }
}
