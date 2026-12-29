package io.github.huyang.taocoinx;

import android.app.Application;
import android.content.Context;
import io.github.huyang.taocoinx.ui.FloatingBarController;
import io.github.huyang.taocoinx.ui.SettingsDialogs;
import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.XposedModuleInterface;

import java.lang.reflect.Method;

/**
 * libxposed API 102 entry point for TaoCoinX (Taobao purification, UI enhancement & diagnostics).
 * Declares autoHotReload=true so APK updates apply without restarting Taobao.
 */
public final class MainEntry extends XposedModule {

    @Override
    public void onPackageLoaded(XposedModuleInterface.PackageLoadedParam param) {
        if (!State.TARGET_PKG.equals(param.getPackageName())) return;
        ClassLoader cl = param.getDefaultClassLoader();
        State.classLoader = cl;

        String proc = currentProcessName();
        State.processName = proc;
        State.isMainProcess = State.TARGET_PKG.equals(proc);
        if (!State.isMainProcess) return;

        State.log("onPackageLoaded version=" + BuildInfo.VERSION_NAME + " build=" + BuildInfo.BUILD_STAMP);
        installAll(cl);
    }

    @Override
    public boolean onHotReloading(XposedModuleInterface.HotReloadingParam param) {
        State.log("onHotReloading build=" + BuildInfo.BUILD_STAMP);
        CommandReceiver.unregister(State.appContext);
        try {
            SettingsDialogs.disposeForReload();
            FloatingBarController.disposeForReload();
        } catch (Throwable ignored) {}
        return true;
    }

    @Override
    public void onHotReloaded(XposedModuleInterface.HotReloadedParam param) {
        // Note: hot reload instantiates a fresh MainEntry in a new ClassLoader, so static State is empty!
        Application liveApp = currentApplication();
        String proc = currentProcessName();
        State.processName = proc;
        State.isMainProcess = State.TARGET_PKG.equals(proc);
        if (!State.isMainProcess) return;

        if (liveApp != null) {
            State.appContext = liveApp;
            State.classLoader = liveApp.getClassLoader();
            State.loadConfig(liveApp);
            CommandReceiver.register(liveApp);
        }
        State.reloadCount.incrementAndGet();
        State.log("onHotReloaded #" + State.reloadCount.get() + " build=" + BuildInfo.BUILD_STAMP
            + " appReady=" + (liveApp != null));

        ClassLoader cl = State.classLoader;
        if (cl != null) {
            State.hookCount.set(0);
            HookState.resetForReload();
            installAll(cl);
        }
    }

    private static Application currentApplication() {
        try {
            Class<?> at = Class.forName("android.app.ActivityThread");
            Object app = at.getMethod("currentApplication").invoke(null);
            return app instanceof Application ? (Application) app : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private void installAll(ClassLoader cl) {
        hookApplicationAttach();
        SplashBlocker.install(this, cl);
        UpgradeBlocker.install(this, cl);
        TrackerBlocker.install(this, cl);
        PopLayerGuard.install(this, cl);
        TabBarCleaner.install(this, cl);
        MyTaobaoCleaner.install(this, cl);
        HomeBackGuard.install(this, cl);
        MtopSpyHook.installAll(this, cl);
        State.log("installAll done: hooks=" + State.hookCount.get()
            + " broken=" + (HookState.brokenSummary().isEmpty() ? "none" : HookState.brokenSummary()));
    }

    private void hookApplicationAttach() {
        try {
            Method attach = Application.class.getDeclaredMethod("attach", Context.class);
            HookKit.installMethod(this, "core", "应用生命周期", "attach", attach, chain -> {
                Object res = chain.proceed();
                try {
                    HookState.entry("core");
                    Object arg0 = chain.getArg(0);
                    if (arg0 instanceof Context) {
                        Context ctx = (Context) arg0;
                        State.appContext = ctx.getApplicationContext() != null ? ctx.getApplicationContext() : ctx;
                        State.loadConfig(State.appContext);
                        CommandReceiver.register(State.appContext);
                    }
                } catch (Throwable ignored) {
                }
                return res;
            });
        } catch (Throwable t) {
            HookState.failed("core", "应用生命周期", "attach", t.getClass().getSimpleName());
        }
    }

    private static String currentProcessName() {
        try {
            return Application.getProcessName();
        } catch (Throwable ignored) {
            try {
                Class<?> at = Class.forName("android.app.ActivityThread");
                Object name = at.getMethod("currentProcessName").invoke(null);
                return name == null ? "" : String.valueOf(name);
            } catch (Throwable ignored2) {
                return "";
            }
        }
    }
}
