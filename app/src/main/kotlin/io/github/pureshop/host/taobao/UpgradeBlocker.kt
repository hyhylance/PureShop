package io.github.pureshop.host.taobao

import io.github.libxposed.api.XposedModule
import io.github.pureshop.core.HookKit
import io.github.pureshop.core.HookState
import io.github.pureshop.core.PrefsStore
import io.github.pureshop.core.ReflectUtil
import io.github.pureshop.core.State

/**
 * Suppresses non-forced background update prompts cleanly via ApkUpdateContext.skipUpdate().
 * Respects force updates and user-initiated manual update checks (background == false).
 */
object UpgradeBlocker {
    const val F_UPGRADE = "upgrade"
    private const val CLS_CTX = "com.taobao.update.apk.ApkUpdateContext"

    @JvmStatic
    fun install(module: XposedModule, cl: ClassLoader) {
        val cls = HookKit.loadClass(cl, CLS_CTX)
        if (cls == null) {
            HookState.failed(F_UPGRADE, "后台更新弹窗拦截", "ApkUpdateContext", "类不存在")
            return
        }
        val m = ReflectUtil.findMethod(cls, "skipUpdate")
        if (m == null || m.returnType != Boolean::class.javaPrimitiveType) {
            HookState.failed(F_UPGRADE, "后台更新弹窗拦截", "skipUpdate", "签名不匹配")
            return
        }
        HookKit.installMethod(module, F_UPGRADE, "后台更新弹窗拦截", "skipUpdate", m) { chain ->
            try {
                HookState.entry(F_UPGRADE)
                if (!PrefsStore.getBool(State.appContext, State.KEY_SKIP_UPGRADE, true)) {
                    return@installMethod chain.proceed()
                }
                val self = chain.thisObject
                val bg = ReflectUtil.getFieldValue(self, "background")
                val force = ReflectUtil.callNoArg(self, "isForceUpdate")
                // Fail-open: if background flag isn't explicitly true, or if update is mandatory, allow it.
                if (bg == true && force != true) {
                    val n = HookState.hit(F_UPGRADE)
                    State.log("已跳过后台静默更新弹窗 (第 $n 次)")
                    return@installMethod true
                }
            } catch (_: Throwable) {
            }
            chain.proceed()
        }
    }
}
