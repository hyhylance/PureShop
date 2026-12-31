package io.github.pureshop.core

import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import java.lang.reflect.Constructor
import java.lang.reflect.Method
import java.util.function.BooleanSupplier

/**
 * Safe hook installation utilities for libxposed API 102.
 * Always uses ExceptionMode.PROTECTIVE and updates HookState automatically.
 */
object HookKit {

    @JvmStatic
    fun loadClass(cl: ClassLoader?, className: String?): Class<*>? =
        ReflectUtil.findClass(cl, className)

    @JvmStatic
    fun findAllByName(cls: Class<*>?, name: String?): List<Method> {
        if (cls == null || name == null) return emptyList()
        return runCatching { cls.declaredMethods.filter { it.name == name } }.getOrDefault(emptyList())
    }

    @JvmStatic
    fun installMethod(
        module: XposedModule,
        feature: String,
        featureLabel: String,
        mountLabel: String,
        m: Method?,
        hooker: XposedInterface.Hooker
    ): Boolean {
        if (m == null) {
            HookState.failed(feature, featureLabel, mountLabel, "方法不存在")
            return false
        }
        return try {
            module.hook(m)
                .setId("ps-$feature-$mountLabel")
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept(hooker)
            HookState.installed(feature, featureLabel, mountLabel)
            State.hookCount.incrementAndGet()
            true
        } catch (t: Throwable) {
            HookState.failed(feature, featureLabel, mountLabel, t.javaClass.simpleName)
            false
        }
    }

    @JvmStatic
    fun installCtor(
        module: XposedModule,
        feature: String,
        featureLabel: String,
        mountLabel: String,
        c: Constructor<*>?,
        hooker: XposedInterface.Hooker
    ): Boolean {
        if (c == null) {
            HookState.failed(feature, featureLabel, mountLabel, "构造器不存在")
            return false
        }
        return try {
            module.hook(c)
                .setId("ps-$feature-$mountLabel")
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept(hooker)
            HookState.installed(feature, featureLabel, mountLabel)
            State.hookCount.incrementAndGet()
            true
        } catch (t: Throwable) {
            HookState.failed(feature, featureLabel, mountLabel, t.javaClass.simpleName)
            false
        }
    }

    /**
     * Type-safe void-method suppressor: refuses to suppress non-void methods to prevent unboxing NPEs.
     */
    @JvmStatic
    fun skipVoid(
        feature: String,
        target: Method?,
        enabledSupplier: BooleanSupplier,
        logPrefix: String
    ): XposedInterface.Hooker {
        val isVoid = target != null && target.returnType == Void.TYPE
        return XposedInterface.Hooker { chain ->
            try {
                HookState.entry(feature)
                if (isVoid && enabledSupplier.asBoolean) {
                    val n = HookState.hit(feature)
                    if (n <= 3L || n % 100L == 0L) {
                        State.log("$logPrefix (第 $n 次)")
                    }
                    return@Hooker null
                }
            } catch (_: Throwable) {
            }
            chain.proceed()
        }
    }
}
