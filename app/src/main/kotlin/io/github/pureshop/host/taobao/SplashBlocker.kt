package io.github.pureshop.host.taobao

import io.github.libxposed.api.XposedModule
import io.github.pureshop.core.HookKit
import io.github.pureshop.core.HookState
import io.github.pureshop.core.PrefsStore
import io.github.pureshop.core.State

/**
 * Splash ad & opt-in shake trigger blocker for Taobao 10.70.30.
 * Targets com.taobao.mmad.TopShowBootImage (void methods verified in base.apk)
 * and optionally com.alibaba.ability.impl.sensor.listener.ShakeListener.
 */
object SplashBlocker {
    const val F_SPLASH = "splash"
    const val F_SHAKE = "shake"

    private const val CLS_TOP_SHOW = "com.taobao.mmad.TopShowBootImage"
    private const val CLS_SHAKE = "com.alibaba.ability.impl.sensor.listener.ShakeListener"

    @JvmStatic
    fun install(module: XposedModule, cl: ClassLoader) {
        installSplash(module, cl)
        installShake(module, cl)
    }

    private fun installSplash(module: XposedModule, cl: ClassLoader) {
        val cls = HookKit.loadClass(cl, CLS_TOP_SHOW)
        if (cls == null) {
            HookState.failed(F_SPLASH, "开屏广告拦截", "TopShowBootImage", "类不存在")
            return
        }
        val targets = arrayOf("onStart", "onCreateView", "onViewShown", "onDownload")
        for (name in targets) {
            val methods = HookKit.findAllByName(cls, name)
            if (methods.isEmpty()) {
                HookState.failed(F_SPLASH, "开屏广告拦截", name, "方法不存在")
                continue
            }
            for (m in methods) {
                if (m.returnType != Void.TYPE) continue
                val label = "$name/${m.parameterCount}"
                HookKit.installMethod(
                    module, F_SPLASH, "开屏广告拦截", label, m,
                    HookKit.skipVoid(
                        F_SPLASH, m,
                        { PrefsStore.getBool(State.appContext, State.KEY_SKIP_SPLASH, true) },
                        "已拦截开屏广告: $label"
                    )
                )
            }
        }
    }

    private fun installShake(module: XposedModule, cl: ClassLoader) {
        val cls = HookKit.loadClass(cl, CLS_SHAKE)
        if (cls == null) {
            HookState.failed(F_SHAKE, "摇一摇传感器拦截", "ShakeListener", "类不存在")
            return
        }
        // Only intercept onSensorChanged (void), default OFF because this listener is shared.
        val methods = HookKit.findAllByName(cls, "onSensorChanged")
        if (methods.isEmpty()) {
            HookState.failed(F_SHAKE, "摇一摇传感器拦截", "onSensorChanged", "方法不存在")
            return
        }
        for (m in methods) {
            if (m.returnType != Void.TYPE) continue
            HookKit.installMethod(
                module, F_SHAKE, "摇一摇传感器拦截", "onSensorChanged/${m.parameterCount}", m,
                HookKit.skipVoid(
                    F_SHAKE, m,
                    { PrefsStore.getBool(State.appContext, State.KEY_SKIP_SHAKE, false) },
                    "已拦截摇一摇触发"
                )
            )
        }
    }
}
