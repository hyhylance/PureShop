package io.github.pureshop.host.taobao

import android.app.Activity
import io.github.libxposed.api.XposedModule
import io.github.pureshop.core.FloatingEntry
import io.github.pureshop.core.HookKit
import io.github.pureshop.core.HookState
import io.github.pureshop.core.PrefsStore
import io.github.pureshop.core.ReflectUtil
import io.github.pureshop.core.State
import org.json.JSONObject
import java.lang.ref.WeakReference
import java.lang.reflect.Modifier
import java.nio.charset.StandardCharsets

/**
 * Strictly read-only MTOP & WindVane observer for diagnostics and product original-image extraction.
 * Never modifies host requests or responses and never replays requests.
 */
object MtopSpyHook {
    const val F_MTOP = "mtop_diag"
    const val F_WV = "wv_diag"

    private const val MAX_DATA_LOG = 16000
    private const val MAX_RESP_LOG = 262144 // 256 KB so large responses aren't truncated

    @JvmStatic
    fun installAll(module: XposedModule, cl: ClassLoader) {
        hookMtopInstance(module, cl)
        hookMtopBuilderContext(module, cl)
        hookNetworkConverter(module, cl)
        hookMtopFinishEvent(module, cl)
        hookMtopWVPlugin(module, cl)
        hookActivityLifecycle(module)
    }

    private fun hookMtopInstance(module: XposedModule, cl: ClassLoader) {
        val mtopCls = HookKit.loadClass(cl, "mtopsdk.mtop.intf.Mtop")
        if (mtopCls == null) {
            HookState.failed(F_MTOP, "Mtop 只读诊断", "Mtop.instance", "类不存在")
            return
        }
        var idx = 0
        for (m in mtopCls.declaredMethods) {
            if ("instance" != m.name || !Modifier.isStatic(m.modifiers)) continue
            HookKit.installMethod(module, F_MTOP, "Mtop 只读诊断", "instance-${idx++}", m) { chain ->
                val res = chain.proceed()
                if (res != null && State.mtopInstance == null) {
                    State.mtopInstance = res
                    State.log("已捕获 Mtop 实例")
                }
                res
            }
        }
    }

    private fun hookMtopBuilderContext(module: XposedModule, cl: ClassLoader) {
        val builderCls = HookKit.loadClass(cl, "mtopsdk.mtop.intf.MtopBuilder")
        if (builderCls == null) {
            HookState.failed(F_MTOP, "Mtop 只读诊断", "MtopBuilder.createMtopContext", "类不存在")
            return
        }
        val ms = HookKit.findAllByName(builderCls, "createMtopContext")
        var idx = 0
        for (m in ms) {
            HookKit.installMethod(module, F_MTOP, "Mtop 只读诊断", "createCtx-${idx++}", m) { chain ->
                val ctx = chain.proceed()
                try {
                    if (ctx == null) return@installMethod null
                    HookState.entry(F_MTOP)
                    val mtopObj = ReflectUtil.getFieldByType(ctx, "mtopsdk.mtop.intf.Mtop")
                    if (mtopObj != null && State.mtopInstance == null) State.mtopInstance = mtopObj
                    if (!State.captureEnabled.get()) return@installMethod ctx
                    val req = ReflectUtil.getFieldByType(ctx, "mtopsdk.mtop.domain.MtopRequest")
                    val prop = ReflectUtil.getFieldByType(ctx, "mtopsdk.mtop.common.MtopNetworkProp")
                    captureRequest(req, prop)
                } catch (_: Throwable) {
                }
                ctx
            }
        }
    }

    private fun hookNetworkConverter(module: XposedModule, cl: ClassLoader) {
        val convCls = HookKit.loadClass(cl, "mtopsdk.mtop.protocol.converter.impl.AbstractNetworkConverter")
            ?: return
        var idx = 0
        for (m in HookKit.findAllByName(convCls, "convert")) {
            if (m.parameterCount != 1) continue
            HookKit.installMethod(module, F_MTOP, "Mtop 只读诊断", "netConv-${idx++}", m) { chain ->
                val netReq = chain.proceed()
                try {
                    if (netReq == null || !State.captureEnabled.get()) return@installMethod netReq
                    val mtopCtx = chain.getArg(0)
                    val mtopReq = ReflectUtil.getFieldByType(mtopCtx, "mtopsdk.mtop.domain.MtopRequest")
                    val api = ReflectUtil.asString(ReflectUtil.getFieldValue(mtopReq, "apiName"))
                    if (api.isEmpty()) return@installMethod netReq
                    var method = ""
                    var url = ""
                    var headers: Map<*, *>? = null
                    for (f in netReq.javaClass.declaredFields) {
                        if (Modifier.isStatic(f.modifiers)) continue
                        f.isAccessible = true
                        val v = f.get(netReq)
                        if (v is String) {
                            if ("GET".equals(v, ignoreCase = true) || "POST".equals(v, ignoreCase = true)) {
                                method = v.uppercase()
                            } else if (v.startsWith("http://") || v.startsWith("https://")) {
                                url = v
                            }
                        } else if (v is Map<*, *> && headers == null) {
                            headers = v
                        }
                    }
                    val rel = State.isCoinOrUiRelevant(api, url)
                    if (rel || State.captureAll.get()) {
                        val j = JSONObject()
                        j.put("ts", System.currentTimeMillis())
                        j.put("kind", "NET_CONV")
                        j.put("api", api)
                        j.put("method", method)
                        j.put("url", truncate(url, 800))
                        j.put("headers", maskHeaderMap(headers))
                        State.recordCapture(j, rel)
                    }
                } catch (_: Throwable) {
                }
                netReq
            }
        }
    }

    private fun captureRequest(req: Any?, prop: Any?) {
        if (req == null) return
        val api = ReflectUtil.asString(ReflectUtil.getFieldValue(req, "apiName"))
        if (api.isEmpty()) return
        val ver = ReflectUtil.asString(ReflectUtil.getFieldValue(req, "version"))
        val data = ReflectUtil.asString(ReflectUtil.getFieldValue(req, "data"))
        var methodStr = ""
        var pageUrl = ""
        var propHeaders: Map<*, *>? = null
        if (prop != null) {
            val pm = ReflectUtil.getFieldValue(prop, "method")
            if (pm != null) methodStr = pm.toString()
            val pu = ReflectUtil.getFieldValue(prop, "pageUrl")
            if (pu != null) pageUrl = pu.toString()
            val rh = ReflectUtil.getFieldValue(prop, "requestHeaders")
            if (rh is Map<*, *>) propHeaders = rh
        }
        State.reqTapCount.incrementAndGet()
        val rel = State.isCoinOrUiRelevant(api, "$data $pageUrl")
        if (rel || State.captureAll.get()) {
            try {
                val j = JSONObject()
                j.put("ts", System.currentTimeMillis())
                j.put("kind", "REQ")
                j.put("api", api)
                j.put("v", ver)
                j.put("method", methodStr)
                j.put("pageUrl", truncate(pageUrl, 400))
                j.put("headers", maskHeaderMap(propHeaders))
                j.put("data", truncate(data, if (rel) MAX_DATA_LOG else 600))
                State.recordCapture(j, rel)
            } catch (_: Throwable) {
            }
        }
    }

    private fun hookMtopFinishEvent(module: XposedModule, cl: ClassLoader) {
        val evtCls = HookKit.loadClass(cl, "mtopsdk.mtop.common.MtopFinishEvent")
        if (evtCls == null) {
            HookState.failed(F_MTOP, "Mtop 只读诊断", "MtopFinishEvent", "类不存在")
            return
        }
        var idx = 0
        for (c in evtCls.declaredConstructors) {
            HookKit.installCtor(module, F_MTOP, "Mtop 只读诊断", "finishCtor-${idx++}", c) { chain ->
                val res = chain.proceed()
                try {
                    for (a in chain.args) {
                        if (a != null && a.javaClass.name == "mtopsdk.mtop.domain.MtopResponse") {
                            captureResponse(a)
                        }
                    }
                } catch (_: Throwable) {
                }
                res
            }
        }
    }

    private fun captureResponse(resp: Any?) {
        if (resp == null) return
        var api = ReflectUtil.asString(ReflectUtil.getFieldValue(resp, "api"))
        if (api.isEmpty()) api = ReflectUtil.asString(ReflectUtil.callNoArg(resp, "getApi"))
        State.respTapCount.incrementAndGet()

        val needPhoto = PrefsStore.getBool(State.appContext, State.KEY_PHOTO_ORIGIN, true) &&
            api.lowercase().contains("detail")
        val needLog = State.captureEnabled.get()
        if (!needPhoto && !needLog) return

        val body = extractBody(resp)
        if (needPhoto) {
            PhotoOriginExtractor.offerResponse(api, body)
        }
        if (!needLog) return

        val rel = State.isCoinOrUiRelevant(api, body)
        if (!rel && !State.captureAll.get()) return
        try {
            val j = JSONObject()
            j.put("ts", System.currentTimeMillis())
            j.put("kind", "RESP")
            j.put("api", api)
            j.put("v", ReflectUtil.asString(ReflectUtil.getFieldValue(resp, "v")))
            j.put("retCode", ReflectUtil.asString(ReflectUtil.getFieldValue(resp, "retCode")))
            j.put("httpCode", ReflectUtil.getFieldValue(resp, "responseCode"))
            j.put("body", truncate(body, if (rel) MAX_RESP_LOG else 600))
            State.recordCapture(j, rel)
        } catch (_: Throwable) {
        }
    }

    private fun hookMtopWVPlugin(module: XposedModule, cl: ClassLoader) {
        val wvCls = HookKit.loadClass(cl, "com.taobao.mtop.wvplugin.MtopWVPlugin")
        if (wvCls == null) {
            HookState.failed(F_WV, "WindVane 只读诊断", "MtopWVPlugin", "类不存在")
            return
        }
        var idx = 0
        for (m in HookKit.findAllByName(wvCls, "send")) {
            HookKit.installMethod(module, F_WV, "WindVane 只读诊断", "send-${idx++}", m) { chain ->
                try {
                    HookState.entry(F_WV)
                    State.wvTapCount.incrementAndGet()
                    if (State.captureEnabled.get()) {
                        val params = chain.args.firstOrNull { it is String } as? String
                        if (!params.isNullOrEmpty()) {
                            val pageUrl = ReflectUtil.asString(
                                ReflectUtil.callNoArg(chain.thisObject, "getCurrentUrl")
                            )
                            val rel = State.isCoinOrUiRelevant("", "$params $pageUrl")
                            if (rel || State.captureAll.get()) {
                                val j = JSONObject()
                                j.put("ts", System.currentTimeMillis())
                                j.put("kind", "WV_SEND")
                                j.put("pageUrl", truncate(pageUrl, 400))
                                j.put("params", truncate(params, if (rel) MAX_DATA_LOG else 600))
                                State.recordCapture(j, rel)
                            }
                        }
                    }
                } catch (_: Throwable) {
                }
                chain.proceed()
            }
        }
    }

    private fun hookActivityLifecycle(module: XposedModule) {
        try {
            val onResume = Activity::class.java.getDeclaredMethod("onResume")
            HookKit.installMethod(module, "ui_entry", "悬浮球入口", "onResume", onResume) { chain ->
                val res = chain.proceed()
                try {
                    HookState.entry("ui_entry")
                    val act = chain.thisObject as? Activity
                    if (act != null) {
                        if (State.appContext == null) {
                            val app = act.applicationContext
                            State.appContext = app ?: act
                            State.loadConfig(State.appContext)
                        }
                        State.currentActivity = WeakReference(act)
                        FloatingEntry.attach(act)
                    }
                } catch (_: Throwable) {
                }
                res
            }
            val onDestroy = Activity::class.java.getDeclaredMethod("onDestroy")
            HookKit.installMethod(module, "ui_entry", "悬浮球入口", "onDestroy", onDestroy) { chain ->
                try {
                    val act = chain.thisObject as? Activity
                    if (act != null) {
                        FloatingEntry.detach(act)
                        if (State.currentActivity.get() === act) State.currentActivity.clear()
                    }
                } catch (_: Throwable) {
                }
                chain.proceed()
            }
        } catch (t: Throwable) {
            HookState.failed("ui_entry", "悬浮球入口", "Activity", t.javaClass.simpleName)
        }
    }

    @JvmStatic
    fun extractBody(resp: Any?): String {
        val jo = ReflectUtil.getFieldValue(resp, "dataJsonObject")
        if (jo != null) {
            val s = jo.toString()
            if (!isEmptyJson(s)) return s
        }
        val fj = ReflectUtil.callNoArg(resp, "getOriginFastJsonObject")
        if (fj != null) {
            val s = fj.toString()
            if (!isEmptyJson(s)) return s
        }
        var raw = ReflectUtil.getFieldValue(resp, "bytedata")
        if (raw !is ByteArray || raw.isEmpty()) {
            raw = ReflectUtil.getFieldValue(resp, "data")
        }
        if (raw is ByteArray && raw.isNotEmpty()) {
            return String(raw, StandardCharsets.UTF_8)
        }
        return jo?.toString() ?: ""
    }

    private fun maskHeaderMap(h: Map<*, *>?): JSONObject {
        val out = JSONObject()
        if (h == null) return out
        try {
            for ((key, value) in h) {
                if (key == null || value == null) continue
                val k = key.toString()
                val v = value.toString()
                out.put(k, if (State.isSensitiveHeader(k)) State.maskSecret(v) else truncate(v, 240))
            }
        } catch (_: Throwable) {
        }
        return out
    }

    private fun isEmptyJson(s: String?): Boolean {
        if (s == null) return true
        val t = s.trim()
        return t.isEmpty() || "{}" == t || "null" == t
    }

    private fun truncate(s: String?, max: Int): String {
        if (s == null) return ""
        return if (s.length <= max) s else "${s.substring(0, max)}...[len=${s.length}]"
    }
}
