package io.github.huyang.pureshop.core;

import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * Safe hook installation utilities for libxposed API 102.
 * Always uses ExceptionMode.PROTECTIVE and updates HookState automatically.
 */
public final class HookKit {
    private HookKit() {}

    public static Class<?> loadClass(ClassLoader cl, String className) {
        return ReflectUtil.findClass(cl, className);
    }

    public static List<Method> findAllByName(Class<?> cls, String name) {
        List<Method> out = new ArrayList<>();
        if (cls == null || name == null) return out;
        try {
            for (Method m : cls.getDeclaredMethods()) {
                if (name.equals(m.getName())) out.add(m);
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    public static boolean installMethod(
            XposedModule module,
            String feature,
            String featureLabel,
            String mountLabel,
            Method m,
            XposedInterface.Hooker hooker
    ) {
        if (m == null) {
            HookState.failed(feature, featureLabel, mountLabel, "方法不存在");
            return false;
        }
        try {
            module.hook(m)
                .setId("tcx-" + feature + "-" + mountLabel)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept(hooker);
            HookState.installed(feature, featureLabel, mountLabel);
            State.hookCount.incrementAndGet();
            return true;
        } catch (Throwable t) {
            HookState.failed(feature, featureLabel, mountLabel, t.getClass().getSimpleName());
            return false;
        }
    }

    public static boolean installCtor(
            XposedModule module,
            String feature,
            String featureLabel,
            String mountLabel,
            Constructor<?> c,
            XposedInterface.Hooker hooker
    ) {
        if (c == null) {
            HookState.failed(feature, featureLabel, mountLabel, "构造器不存在");
            return false;
        }
        try {
            module.hook(c)
                .setId("tcx-" + feature + "-" + mountLabel)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept(hooker);
            HookState.installed(feature, featureLabel, mountLabel);
            State.hookCount.incrementAndGet();
            return true;
        } catch (Throwable t) {
            HookState.failed(feature, featureLabel, mountLabel, t.getClass().getSimpleName());
            return false;
        }
    }

    /**
     * Type-safe void-method suppressor: refuses to suppress non-void methods to prevent unboxing NPEs.
     */
    public static XposedInterface.Hooker skipVoid(
            String feature,
            Method target,
            BooleanSupplier enabledSupplier,
            String logPrefix
    ) {
        boolean isVoid = target != null && target.getReturnType() == Void.TYPE;
        return chain -> {
            try {
                HookState.entry(feature);
                if (isVoid && enabledSupplier.getAsBoolean()) {
                    long n = HookState.hit(feature);
                    if (n <= 3L || n % 100L == 0L) {
                        State.log(logPrefix + " (第 " + n + " 次)");
                    }
                    return null;
                }
            } catch (Throwable ignored) {
            }
            return chain.proceed();
        };
    }
}
