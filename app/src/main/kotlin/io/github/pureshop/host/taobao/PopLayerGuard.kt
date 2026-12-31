package io.github.pureshop.host.taobao

import io.github.libxposed.api.XposedModule
import io.github.pureshop.core.HookKit
import io.github.pureshop.core.HookState
import io.github.pureshop.core.PrefsStore
import io.github.pureshop.core.ReflectUtil
import io.github.pureshop.core.State
import java.util.ArrayDeque

/**
 * Observes PopLayer marketing popups and optionally filters them by user-configured keywords.
 * Default OFF for blocking so critical functional dialogs are never accidentally suppressed.
 */
object PopLayerGuard {
    const val F_POP = "poplayer"
    private const val CLS_SVC = "com.alibaba.poplayer.trigger.BaseTriggerService"
    private const val MAX_RECENT = 40
    private val recent = ArrayDeque<String>()

    @JvmStatic
    fun install(module: XposedModule, cl: ClassLoader) {
        val cls = HookKit.loadClass(cl, CLS_SVC)
        if (cls == null) {
            HookState.failed(F_POP, "PopLayer 弹窗管理", "BaseTriggerService", "类不存在")
            return
        }
        val ms = HookKit.findAllByName(cls, "createLayerAndAddRequest")
        if (ms.isEmpty()) {
            HookState.failed(F_POP, "PopLayer 弹窗管理", "createLayerAndAddRequest", "方法不存在")
            return
        }
        for (m in ms) {
            if (m.returnType != Void.TYPE) continue
            HookKit.installMethod(
                module, F_POP, "PopLayer 弹窗管理", "createLayerAndAddRequest/${m.parameterCount}", m
            ) { chain ->
                try {
                    HookState.entry(F_POP)
                    val desc = extractSummary(chain.getArg(0))
                    record(desc)
                    if (shouldBlock(desc)) {
                        val n = HookState.hit(F_POP)
                        State.log("已拦截 PopLayer 弹窗 (#$n): $desc")
                        return@installMethod null
                    }
                } catch (_: Throwable) {
                }
                chain.proceed()
            }
        }
    }

    private fun extractSummary(popReq: Any?): String {
        if (popReq == null) return "(null)"
        val sb = StringBuilder()
        val ev = ReflectUtil.getFieldByType(popReq, "com.alibaba.poplayer.trigger.Event")
        if (ev != null) {
            appendField(sb, "page", ev, "curPage")
            appendField(sb, "uri", ev, "uri")
            appendField(sb, "origin", ev, "originUri")
            appendField(sb, "param", ev, "param")
        }
        val cfg = ReflectUtil.getFieldByType(popReq, "com.alibaba.poplayer.trigger.BaseConfigItem")
        if (cfg != null) {
            appendField(sb, "bizId", cfg, "bizId")
            appendField(sb, "bizType", cfg, "bizType")
            appendField(sb, "indexID", cfg, "indexID")
            appendField(sb, "uuid", cfg, "uuid")
            appendField(sb, "url", cfg, "url")
        }
        var out = sb.toString().trim()
        if (out.isEmpty()) {
            val raw = popReq.toString()
            out = if (raw.length > 180) "${raw.substring(0, 180)}…" else raw
        }
        return out
    }

    private fun appendField(sb: StringBuilder, label: String, target: Any, field: String) {
        val valObj = ReflectUtil.getFieldValue(target, field) ?: return
        var s = valObj.toString().trim()
        if (s.isEmpty()) return
        if (s.length > 100) s = "${s.substring(0, 100)}…"
        if (sb.isNotEmpty()) sb.append(' ')
        sb.append(label).append('=').append(s)
    }

    private fun shouldBlock(desc: String): Boolean {
        if (!PrefsStore.getBool(State.appContext, State.KEY_POP_BLOCK_ENABLED, false)) return false
        val raw = PrefsStore.getString(State.appContext, State.KEY_POP_KEYWORDS, "").trim()
        if (raw.isEmpty()) return false
        val dl = desc.lowercase()
        for (line in raw.split(Regex("[,，\\r\\n]+"))) {
            val kw = line.trim().lowercase()
            if (kw.isNotEmpty() && dl.contains(kw)) return true
        }
        return false
    }

    private fun record(desc: String) {
        synchronized(recent) {
            recent.addFirst(desc)
            while (recent.size > MAX_RECENT) recent.removeLast()
        }
    }

    @JvmStatic
    fun recentPopups(): List<String> = synchronized(recent) { ArrayList(recent) }
}
