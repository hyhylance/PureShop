package io.github.huyang.pureshop.host.taobao;

import io.github.huyang.pureshop.core.HookKit;
import io.github.huyang.pureshop.core.HookState;
import io.github.huyang.pureshop.core.PrefsStore;
import io.github.huyang.pureshop.core.State;

import io.github.libxposed.api.XposedModule;
import java.lang.reflect.Method;
import java.util.List;

/**
 * Splash ad & opt-in shake trigger blocker for Taobao 10.70.30.
 * Targets com.taobao.mmad.TopShowBootImage (void methods verified in base.apk)
 * and optionally com.alibaba.ability.impl.sensor.listener.ShakeListener.
 */
public final class SplashBlocker {
    public static final String F_SPLASH = "splash";
    public static final String F_SHAKE = "shake";

    private static final String CLS_TOP_SHOW = "com.taobao.mmad.TopShowBootImage";
    private static final String CLS_SHAKE = "com.alibaba.ability.impl.sensor.listener.ShakeListener";

    private SplashBlocker() {}

    public static void install(XposedModule module, ClassLoader cl) {
        installSplash(module, cl);
        installShake(module, cl);
    }

    private static void installSplash(XposedModule module, ClassLoader cl) {
        Class<?> cls = HookKit.loadClass(cl, CLS_TOP_SHOW);
        if (cls == null) {
            HookState.failed(F_SPLASH, "开屏广告拦截", "TopShowBootImage", "类不存在");
            return;
        }
        String[] targets = {"onStart", "onCreateView", "onViewShown", "onDownload"};
        for (String name : targets) {
            List<Method> methods = HookKit.findAllByName(cls, name);
            if (methods.isEmpty()) {
                HookState.failed(F_SPLASH, "开屏广告拦截", name, "方法不存在");
                continue;
            }
            for (Method m : methods) {
                if (m.getReturnType() != Void.TYPE) continue;
                String label = name + "/" + m.getParameterCount();
                HookKit.installMethod(
                    module, F_SPLASH, "开屏广告拦截", label, m,
                    HookKit.skipVoid(F_SPLASH, m,
                        () -> PrefsStore.getBool(State.appContext, State.KEY_SKIP_SPLASH, true),
                        "已拦截开屏广告: " + label)
                );
            }
        }
    }

    private static void installShake(XposedModule module, ClassLoader cl) {
        Class<?> cls = HookKit.loadClass(cl, CLS_SHAKE);
        if (cls == null) {
            HookState.failed(F_SHAKE, "摇一摇传感器拦截", "ShakeListener", "类不存在");
            return;
        }
        // Only intercept onSensorChanged (void), default OFF because this listener is shared.
        List<Method> methods = HookKit.findAllByName(cls, "onSensorChanged");
        if (methods.isEmpty()) {
            HookState.failed(F_SHAKE, "摇一摇传感器拦截", "onSensorChanged", "方法不存在");
            return;
        }
        for (Method m : methods) {
            if (m.getReturnType() != Void.TYPE) continue;
            HookKit.installMethod(
                module, F_SHAKE, "摇一摇传感器拦截", "onSensorChanged/" + m.getParameterCount(), m,
                HookKit.skipVoid(F_SHAKE, m,
                    () -> PrefsStore.getBool(State.appContext, State.KEY_SKIP_SHAKE, false),
                    "已拦截摇一摇触发")
            );
        }
    }
}
