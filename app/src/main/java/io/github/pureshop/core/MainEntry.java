package io.github.pureshop.core;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import io.github.pureshop.host.ele.EleHost;
import io.github.pureshop.host.jd.JdHost;
import io.github.pureshop.host.meituan.MeituanHost;
import io.github.pureshop.host.pdd.PddHost;
import io.github.pureshop.host.taobao.TaobaoHost;
import io.github.pureshop.ui.FloatingBarController;
import io.github.pureshop.ui.HomeBackDialogHelper;
import io.github.pureshop.ui.SettingsDialogs;
import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.XposedModuleInterface;

import java.lang.reflect.Method;

/**
 * Single libxposed API 102 entry point for PureShop.
 * Dispatches by packageName to isolated host modules (Taobao, JD, PDD) and skips utility
 * subprocesses, following MapAdKiller's multi-app module architecture.
 */
public final class MainEntry extends XposedModule {

    @Override
    public void onPackageLoaded(XposedModuleInterface.PackageLoadedParam param) {
        HostApp host = HostApp.fromPackage(param.getPackageName());
        if (host == HostApp.UNKNOWN) return;

        String proc = currentProcessName();
        State.currentHost = host;
        State.processName = proc;
        State.isMainProcess = host.isMainProcess(proc);
        if (!State.isMainProcess) return;

        ClassLoader cl = param.getDefaultClassLoader();
        State.classLoader = cl;
        State.log("onPackageLoaded host=" + host.labelEn
            + " version=" + BuildInfo.VERSION_NAME + " build=" + BuildInfo.BUILD_STAMP);
        installForHost(host, cl);
    }

    @Override
    public boolean onHotReloading(XposedModuleInterface.HotReloadingParam param) {
        State.log("onHotReloading build=" + BuildInfo.BUILD_STAMP);
        CommandReceiver.unregister(State.appContext);
        try {
            SettingsDialogs.disposeForReload();
            FloatingBarController.disposeForReload();
            HomeBackDialogHelper.disposeForReload();
        } catch (Throwable ignored) {}
        return true;
    }

    @Override
    public void onHotReloaded(XposedModuleInterface.HotReloadedParam param) {
        Application liveApp = currentApplication();
        String pkg = liveApp != null ? liveApp.getPackageName() : "";
        HostApp host = HostApp.fromPackage(pkg);
        if (host == HostApp.UNKNOWN) return;

        String proc = currentProcessName();
        State.currentHost = host;
        State.processName = proc;
        State.isMainProcess = host.isMainProcess(proc);
        if (!State.isMainProcess) return;

        if (liveApp != null) {
            State.appContext = liveApp;
            State.classLoader = liveApp.getClassLoader();
            State.loadConfig(liveApp);
            CommandReceiver.register(liveApp);
        }
        State.reloadCount.incrementAndGet();
        State.log("onHotReloaded #" + State.reloadCount.get()
            + " host=" + host.labelEn + " build=" + BuildInfo.BUILD_STAMP
            + " appReady=" + (liveApp != null));

        ClassLoader cl = State.classLoader;
        if (cl != null) {
            State.hookCount.set(0);
            HookState.resetForReload();
            installForHost(host, cl);
        }
    }

    private void installForHost(HostApp host, ClassLoader cl) {
        hookApplicationAttach();
        switch (host) {
            case TAOBAO:
                TaobaoHost.install(this, cl);
                break;
            case JD:
                JdHost.install(this, cl);
                break;
            case PDD:
                PddHost.install(this, cl);
                break;
            case MEITUAN:
                MeituanHost.install(this, cl);
                break;
            case ELE:
                EleHost.install(this, cl);
                break;
            default:
                break;
        }
        State.log("installAll done: host=" + host.labelEn
            + " hooks=" + State.hookCount.get()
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

    public static void hookCommonActivityLifecycle(XposedModule module) {
        try {
            Method onResume = Activity.class.getDeclaredMethod("onResume");
            HookKit.installMethod(module, "core", "页面生命周期", "Activity#onResume", onResume, chain -> {
                Object res = chain.proceed();
                try {
                    Object thiz = chain.getThisObject();
                    if (thiz instanceof Activity) {
                        Activity act = (Activity) thiz;
                        State.currentActivity = new java.lang.ref.WeakReference<>(act);
                        String cls = act.getClass().getName();
                        if (isMainActivityForHost(cls)) {
                            FloatingEntry.attach(act);
                            if (act.getWindow() != null && act.getWindow().getDecorView() != null) {
                                act.getWindow().getDecorView().postDelayed(() -> FloatingEntry.attach(act), 450);
                            }
                        }
                    }
                } catch (Throwable ignored) {
                }
                return res;
            });
        } catch (Throwable t) {
            HookState.failed("core", "页面生命周期", "Activity#onResume", t.getClass().getSimpleName());
        }

        try {
            Method onFocus = Activity.class.getDeclaredMethod("onWindowFocusChanged", boolean.class);
            HookKit.installMethod(module, "core", "页面生命周期", "Activity#onWindowFocusChanged", onFocus, chain -> {
                Object res = chain.proceed();
                try {
                    Object thiz = chain.getThisObject();
                    Object arg0 = chain.getArg(0);
                    if (thiz instanceof Activity && Boolean.TRUE.equals(arg0)) {
                        Activity act = (Activity) thiz;
                        if (isMainActivityForHost(act.getClass().getName())) {
                            FloatingEntry.attach(act);
                        }
                    }
                } catch (Throwable ignored) {
                }
                return res;
            });
        } catch (Throwable t) {
            HookState.failed("core", "页面生命周期", "Activity#onWindowFocusChanged", t.getClass().getSimpleName());
        }
    }

    private static boolean isMainActivityForHost(String cls) {
        if (State.currentHost == HostApp.JD) {
            return cls.equals("com.jingdong.app.mall.MainFrameActivity");
        }
        if (State.currentHost == HostApp.PDD) {
            return cls.equals("com.xunmeng.pinduoduo.ui.activity.HomeActivity")
                || cls.equals("com.xunmeng.pinduoduo.ui.activity.MainFrameActivity");
        }
        if (State.currentHost == HostApp.MEITUAN) {
            return cls.equals("com.meituan.android.pt.homepage.activity.MainActivity");
        }
        if (State.currentHost == HostApp.ELE) {
            return cls.equals("me.ele.application.ui.Launcher.LauncherActivity")
                || cls.equals("me.ele.Launcher");
        }
        return false;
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
