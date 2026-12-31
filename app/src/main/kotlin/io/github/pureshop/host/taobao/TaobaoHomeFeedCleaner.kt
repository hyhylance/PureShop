package io.github.pureshop.host.taobao

import io.github.libxposed.api.XposedModule
import io.github.pureshop.core.HomeFeedConfig
import io.github.pureshop.core.HookKit
import io.github.pureshop.core.HookState
import io.github.pureshop.core.ReflectUtil
import io.github.pureshop.core.State
import org.json.JSONArray
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.util.Collections
import java.util.WeakHashMap

/**
 * Hides Taobao homepage recommendation waterfall feed when State.KEY_HIDE_HOME_FEED is enabled,
 * while preserving the top search bar, banners, and kingkong shortcut icons.
 */
object TaobaoHomeFeedCleaner {
    private const val F_HOME_FEED = "tb_home_feed"
    private val sanitizedCache: MutableMap<Any, ByteArray> =
        Collections.synchronizedMap(WeakHashMap())

    @JvmStatic
    fun install(module: XposedModule, cl: ClassLoader) {
        try {
            val respCls = cl.loadClass("mtopsdk.mtop.domain.MtopResponse")
            val m = respCls.getDeclaredMethod("getBytedata")
            HookKit.installMethod(module, F_HOME_FEED, "隐藏首页推荐信息流", "MtopResponse#getBytedata", m) { chain ->
                val thiz = chain.thisObject
                val res = chain.proceed()
                if (thiz != null && res is ByteArray
                    && HomeFeedConfig.isEnabled(State.appContext)
                ) {
                    sanitizedCache[thiz]?.let { return@installMethod it }
                    val api = (ReflectUtil.callNoArg(thiz, "getApi") as? String)?.lowercase().orEmpty()
                    if (isTaobaoHomeFeedApi(api)) {
                        val cleaned = sanitizeHomeFeed(res, api)
                        if (cleaned != null) {
                            sanitizedCache[thiz] = cleaned
                            HookState.hit(F_HOME_FEED)
                            return@installMethod cleaned
                        }
                    }
                }
                res
            }
        } catch (t: Throwable) {
            HookState.failed(F_HOME_FEED, "隐藏首页推荐信息流", "MtopResponse#getBytedata", t.javaClass.simpleName)
        }
    }

    private fun isTaobaoHomeFeedApi(api: String): Boolean =
        api.startsWith("mtop.taobao.wireless.home.newface.awesome")
            || api.startsWith("mtop.taobao.wireless.home.awesome")
            || api.startsWith("mtop.taobao.wireless.home.guess")

    private fun sanitizeHomeFeed(raw: ByteArray, api: String): ByteArray? = runCatching {
        val text = String(raw, StandardCharsets.UTF_8).trim()
        if (!text.startsWith("{")) return null
        val root = JSONObject(text)
        val data = root.optJSONObject("data") ?: return null
        var removed = 0
        val containers = data.optJSONObject("containers")
        if (containers != null) {
            val keys = containers.keys().asSequence().toList()
            for (ck in keys) {
                val cObj = containers.optJSONObject(ck) ?: continue
                val base = cObj.optJSONObject("base")
                val delta = cObj.optJSONObject("delta")
                for (holder in listOfNotNull(base, delta, cObj)) {
                    val sections = holder.optJSONArray("sections") ?: continue
                    val kept = JSONArray()
                    for (i in 0 until sections.length()) {
                        val sec = sections.optJSONObject(i)
                        val biz = sec?.optString("sectionBizCode", "").orEmpty().lowercase()
                        if (isRecommendSection(biz)) {
                            removed++
                        } else {
                            kept.put(sections.get(i))
                        }
                    }
                    holder.put("sections", kept)
                }
            }
        }
        val directSections = data.optJSONArray("sections")
        if (directSections != null) {
            val kept = JSONArray()
            for (i in 0 until directSections.length()) {
                val sec = directSections.optJSONObject(i)
                val biz = sec?.optString("sectionBizCode", "").orEmpty().lowercase()
                if (isRecommendSection(biz)) removed++ else kept.put(directSections.get(i))
            }
            data.put("sections", kept)
        }
        if (removed > 0) {
            State.log("已隐藏淘宝首页推荐信息流 ($api, 移除 $removed 项)")
            root.toString().toByteArray(StandardCharsets.UTF_8)
        } else {
            null
        }
    }.getOrNull()

    private fun isRecommendSection(biz: String): Boolean {
        if (biz.isEmpty()) return false
        if (biz.contains("search") || biz.contains("header") || biz.contains("kingkong")
            || biz.contains("icon") || biz.contains("navi") || biz.contains("tab")
        ) return false
        val ctx = State.appContext
        val isLive = biz.contains("live") || biz.contains("taobaolive") || biz.contains("video")
            || biz.contains("guang") || biz.contains("zhibo")
        if (isLive) return HomeFeedConfig.hideLiveVideo(ctx)
        val isAd = biz.contains("advert") || biz.contains("sponsor") || biz.contains("tanx")
            || biz.contains("alimama") || biz.startsWith("ad_") || biz.endsWith("_ad")
        if (isAd) return HomeFeedConfig.hideAds(ctx)
        val isPromo = biz.contains("banner") || biz.contains("promo") || biz.contains("subsidy")
            || biz.contains("seckill") || biz.contains("miaosha") || biz.contains("juhuasuan")
            || biz.contains("baiyi") || biz.contains("activity") || biz.contains("marketing")
        if (isPromo) return HomeFeedConfig.hidePromo(ctx)
        val isGoods = biz.contains("recommend") || biz.contains("guess") || biz.contains("feed")
            || biz.contains("main_rec") || biz.contains("item_") || biz.contains("card_")
        return isGoods && HomeFeedConfig.hideGoods(ctx)
    }
}
