package io.github.pureshop.host.ele

import io.github.libxposed.api.XposedModule
import io.github.pureshop.core.HomeFeedConfig
import io.github.pureshop.core.HookKit
import io.github.pureshop.core.HookState
import io.github.pureshop.core.HostApp
import io.github.pureshop.core.PopupLog
import io.github.pureshop.core.PrefsStore
import io.github.pureshop.core.ReflectUtil
import io.github.pureshop.core.State
import org.json.JSONArray
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.util.Collections
import java.util.WeakHashMap

/**
 * Intercepts Taobao Flash (me.ele) Mtop responses to:
 * - Hide Mine page product recommendation feed (mtop.alsc.personal.queryMineCenterFeeds)
 * - Block bootup splash API (mtop.alsc.eleme.bootup.screen.data.get) when skip_splash is ON
 * - Block homepage popup API (mtop.alsc.eleme.homepage.popup) when pop_block_enabled is ON
 */
object EleMineCleaner {
    private const val F_MINE = "ele_mine"
    private const val API_MINE_FEEDS = "mtop.alsc.personal.queryminecenterfeeds"
    private const val API_SPLASH = "mtop.alsc.eleme.bootup.screen.data.get"
    private const val API_POPUP = "mtop.alsc.eleme.homepage.popup"
    private val sanitizedCache: MutableMap<Any, ByteArray> =
        Collections.synchronizedMap(WeakHashMap())

    @JvmStatic
    fun install(module: XposedModule, cl: ClassLoader) {
        hookMtopFinish(module, cl)
        hookMtopSync(module, cl)
        hookMtopResponseBytes(module, cl)
    }

    private fun hookMtopResponseBytes(module: XposedModule, cl: ClassLoader) {
        try {
            val respCls = cl.loadClass("mtopsdk.mtop.domain.MtopResponse")
            val m = respCls.getDeclaredMethod("getBytedata")
            HookKit.installMethod(module, F_MINE, "我的推荐隐藏", "MtopResponse#getBytedata", m) { chain ->
                val thiz = chain.thisObject
                val res = chain.proceed()
                if (thiz != null && res is ByteArray) {
                    sanitizedCache[thiz]?.let { return@installMethod it }
                    val api = (ReflectUtil.callNoArg(thiz, "getApi") as? String)?.lowercase()
                    if (api != null) {
                        val hideMine = isMineFeedApi(api)
                            && PrefsStore.getBool(State.appContext, State.KEY_HIDE_ELE_MINE_RECOMMEND, true)
                        val hideHome = isHomeFeedApi(api)
                            && HomeFeedConfig.isEnabled(State.appContext)
                        if (hideMine || hideHome) {
                            val cleaned = if (hideMine) sanitizeMineFeeds(res, api) else sanitizeHomeFeeds(res, api)
                            sanitizedCache[thiz] = cleaned
                            HookState.hit(if (hideMine) F_MINE else "ele_home_feed")
                            return@installMethod cleaned
                        }
                    }
                }
                res
            }
        } catch (t: Throwable) {
            HookState.failed(F_MINE, "我的推荐隐藏", "MtopResponse#getBytedata", t.javaClass.simpleName)
        }
    }

    private fun isMineFeedApi(lowerApi: String): Boolean =
        lowerApi == API_MINE_FEEDS || lowerApi.startsWith(API_MINE_FEEDS)

    private fun isHomeFeedApi(lowerApi: String): Boolean =
        lowerApi.startsWith("mtop.alsc.eleme.homepagev")
            || lowerApi.startsWith("mtop.alsc.eleme.collection.homepagev")
            || lowerApi.startsWith("mtop.alsc.eleme.miniapp.homepagev")
            || lowerApi.startsWith("mtop.alsc.waimai.native.foodchannel.collecthomepage")
            || lowerApi.contains("homepage.feed")
            || lowerApi.contains("home.recommend")
            || lowerApi.contains("restaurant.list")

    private fun sanitizeHomeFeeds(raw: ByteArray, api: String): ByteArray {
        runCatching {
            val text = String(raw, StandardCharsets.UTF_8).trim()
            if (text.startsWith("{")) {
                val root = JSONObject(text)
                val dataObj = root.optJSONObject("data")
                if (dataObj != null) {
                    val cleared = mutableListOf<String>()
                    clearHomeFeedArraysOnly(dataObj, "data", cleared, 0)
                    if (cleared.isNotEmpty()) {
                        State.log("已清空淘宝闪购首页推荐流 ($api) keys=$cleared")
                        return root.toString().toByteArray(StandardCharsets.UTF_8)
                    }
                }
            }
        }
        return raw
    }

    private fun clearHomeFeedArraysOnly(obj: JSONObject, prefix: String, cleared: MutableList<String>, depth: Int) {
        if (depth > 4) return
        val ctx = State.appContext
        val hideGoods = HomeFeedConfig.hideGoods(ctx, HostApp.ELE)
        val hideAds = HomeFeedConfig.hideAds(ctx, HostApp.ELE)
        val hidePromo = HomeFeedConfig.hidePromo(ctx, HostApp.ELE)
        val keys = obj.keys().asSequence().toList()
        for (k in keys) {
            val kl = k.lowercase()
            if (kl.contains("kingkong") || kl.contains("nav")
                || kl.contains("tab") || kl.contains("category") || kl.contains("channel")
                || kl.contains("icon") || kl.contains("header") || kl.contains("search")
                || kl.contains("filter") || kl.contains("sort")
            ) continue
            val isPromoKey = kl.contains("banner") || kl.contains("promo") || kl.contains("activity")
                || kl.contains("marketing") || kl.contains("subsidy") || kl.contains("welfare") || kl.contains("coupon")
            if (isPromoKey && !hidePromo) continue
            val v = obj.opt(k)
            val fullKey = "$prefix.$k"
            when (v) {
                is JSONArray -> {
                    val isAdKey = kl.contains("advert") || kl.contains("sponsor") || kl.contains("promote")
                        || kl.contains("brand_ad") || kl.startsWith("ad_") || kl.endsWith("_ad")
                    val isFeedKey = kl.contains("restaurant") || kl.contains("shop") || kl.contains("store")
                        || kl.contains("feed") || kl.contains("recommend") || kl.contains("item")
                        || kl.contains("card") || kl.contains("list") || kl.contains("data")
                    val shouldClear = (isAdKey && hideAds)
                        || (isPromoKey && hidePromo)
                        || (!isAdKey && !isPromoKey && isFeedKey && hideGoods)
                    if (shouldClear && v.length() > 0) {
                        runCatching {
                            obj.put(k, JSONArray())
                            cleared.add("$fullKey(${v.length()})")
                        }
                    }
                }
                is JSONObject -> clearHomeFeedArraysOnly(v, fullKey, cleared, depth + 1)
                is Boolean -> if (hideGoods && (kl.contains("hasmore") || kl.contains("hasnext"))) {
                    runCatching { obj.put(k, false) }
                }
            }
        }
    }

    private fun sanitizeMineFeeds(raw: ByteArray, api: String): ByteArray {
        runCatching {
            val text = String(raw, StandardCharsets.UTF_8).trim()
            if (text.startsWith("{")) {
                val root = JSONObject(text)
                val cleared = mutableListOf<String>()
                when (val dataObj = root.opt("data")) {
                    is JSONObject -> clearFeedArrays(dataObj, "data", cleared, 0)
                    is JSONArray -> {
                        root.put("data", JSONArray())
                        cleared.add("data(${dataObj.length()})")
                    }
                }
                State.log("已清空淘宝闪购「我的」商品推荐流 ($api) keys=$cleared")
                return root.toString().toByteArray(StandardCharsets.UTF_8)
            }
        }
        val emptyJson = """{"api":"$api","v":"1.0","ret":["SUCCESS::调用成功"],"data":{"result":[],"items":[],"cards":[],"modules":[],"hasMore":false}}"""
        return emptyJson.toByteArray(StandardCharsets.UTF_8)
    }

    private fun clearFeedArrays(obj: JSONObject, prefix: String, cleared: MutableList<String>, depth: Int) {
        if (depth > 4) return
        val keys = obj.keys().asSequence().toList()
        for (k in keys) {
            val v = obj.opt(k)
            val fullKey = "$prefix.$k"
            when (v) {
                is JSONArray -> if (v.length() > 0) {
                    runCatching {
                        obj.put(k, JSONArray())
                        cleared.add("$fullKey(${v.length()})")
                    }
                }
                is JSONObject -> clearFeedArrays(v, fullKey, cleared, depth + 1)
                is Boolean -> {
                    val kl = k.lowercase()
                    if (kl.contains("hasmore") || kl == "more" || kl.contains("hasnext")) {
                        runCatching { obj.put(k, false) }
                    } else if (kl == "isend" || kl == "end") {
                        runCatching { obj.put(k, true) }
                    }
                }
            }
        }
    }

    private fun hookMtopFinish(module: XposedModule, cl: ClassLoader) {
        try {
            val proxy = cl.loadClass("mtopsdk.mtop.common.listener.MtopBaseListenerProxy")
            val evtCls = cl.loadClass("mtopsdk.mtop.common.MtopFinishEvent")
            val m = proxy.getDeclaredMethod("onFinished", evtCls, Any::class.java)
            HookKit.installMethod(module, F_MINE, "我的推荐隐藏", "MtopBaseListenerProxy#onFinished", m) { chain ->
                runCatching {
                    val evt = chain.getArg(0) ?: return@runCatching
                    val resp = ReflectUtil.callNoArg(evt, "getMtopResponse") ?: return@runCatching
                    sanitizeResponse(resp)
                }
                chain.proceed()
            }
        } catch (t: Throwable) {
            HookState.failed(F_MINE, "我的推荐隐藏", "MtopBaseListenerProxy", t.javaClass.simpleName)
        }
    }

    private fun hookMtopSync(module: XposedModule, cl: ClassLoader) {
        runCatching {
            val biz = cl.loadClass("com.taobao.tao.remotebusiness.MtopBusiness")
            val m = biz.getDeclaredMethod("syncRequest")
            HookKit.installMethod(module, F_MINE, "我的推荐隐藏", "MtopBusiness#syncRequest", m) { chain ->
                val resp = chain.proceed()
                if (resp != null) runCatching { sanitizeResponse(resp) }
                resp
            }
        }
    }

    private fun sanitizeResponse(resp: Any) {
        val api = (ReflectUtil.callNoArg(resp, "getApi") as? String)?.lowercase() ?: return
        if (api == API_SPLASH && PrefsStore.getBool(State.appContext, State.KEY_SKIP_SPLASH, true)) {
            replaceEmpty(resp, api)
            HookState.hit("ele_splash")
            State.log("已清空淘宝闪购开屏 API: $api")
            return
        }
        if (api == API_POPUP) {
            PopupLog.record(api)
            if (PrefsStore.getBool(State.appContext, State.KEY_POP_BLOCK_ENABLED, false)) {
                val kws = PrefsStore.getString(State.appContext, State.KEY_POP_KEYWORDS, "").trim()
                if (kws.isEmpty() || State.matchesPopKeyword(State.appContext, api)) {
                    replaceEmpty(resp, api)
                    HookState.hit("ele_popup")
                    State.log("已清空淘宝闪购弹窗 API: $api")
                }
            }
            return
        }
        if (isMineFeedApi(api)
            && PrefsStore.getBool(State.appContext, State.KEY_HIDE_ELE_MINE_RECOMMEND, true)
        ) {
            replaceEmpty(resp, api)
            HookState.hit(F_MINE)
        }
    }

    private fun replaceEmpty(resp: Any, api: String) {
        val emptyJson = """{"api":"$api","v":"1.0","ret":["SUCCESS::调用成功"],"data":{"result":[],"items":[],"cards":[],"modules":[],"hasMore":false}}"""
        val bytes = emptyJson.toByteArray(StandardCharsets.UTF_8)
        runCatching {
            ReflectUtil.call(resp, "setBytedata", arrayOf(ByteArray::class.java), bytes)
        }
    }
}
