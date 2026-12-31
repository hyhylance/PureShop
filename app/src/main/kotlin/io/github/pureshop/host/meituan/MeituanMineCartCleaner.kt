package io.github.pureshop.host.meituan

import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import io.github.libxposed.api.XposedModule
import io.github.pureshop.core.HomeFeedConfig
import io.github.pureshop.core.HookKit
import io.github.pureshop.core.HookState
import io.github.pureshop.core.HostApp
import io.github.pureshop.core.PrefsStore
import io.github.pureshop.core.ReflectUtil
import io.github.pureshop.core.State
import io.github.pureshop.ui.SettingsDialogs
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.nio.charset.StandardCharsets
import java.util.WeakHashMap
import java.util.zip.GZIPInputStream

/**
 * Cleans Meituan Mine (MRNXTabFragment) and Cart (MSCTabFragment) product recommendation feeds:
 * - Network layer: intercepts feedguess.meituan.com/lycoris/scene/ personalcenter_* & gwc_feed*
 * - View layer: hides 2-column waterfall recommendation cards inside MSC Cart blink container
 *   and attaches long-press on Mine「设置」to open PureShop settings.
 */
object MeituanMineCartCleaner {
    private const val F_MINE = "mt_mine"
    private const val F_CART = "mt_cart"
    private const val CLS_MINE = "com.meituan.android.pt.homepage.mine.page.MRNXTabFragment"
    private const val CLS_CART = "com.meituan.android.pt.homepage.pfbmsc.MSCTabFragment"
    private const val CLS_FABRIC_PREFIX = "com.facebook.newarch.react.fabric.selfrender.ui."
    private val emptyFeedBytes = (
        """{"code":0,"status":0,"data":{"list":[],"items":[],"cards":[],"feeds":[],"modules":[],"hasMore":false,"isEnd":true,"total":0},"""
            + """"list":[],"items":[],"cards":[],"feeds":[],"hasMore":false,"isEnd":true}"""
        ).toByteArray(StandardCharsets.UTF_8)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val observed = WeakHashMap<View, Boolean>()
    private val cartRoots = WeakHashMap<View, Boolean>()
    private val hiddenCartChildren = WeakHashMap<View, Boolean>()
    private val cartMaxScroll = WeakHashMap<View, Int>()
    private val hiddenHomeHeights = WeakHashMap<View, Int>()

    @JvmStatic
    fun install(module: XposedModule, cl: ClassLoader) {
        hookTabFragment(module, cl, CLS_MINE, F_MINE, "我的推荐隐藏", true)
        hookTabFragment(module, cl, CLS_CART, F_CART, "购物车推荐隐藏", false)
        hookRetrofitFeeds(module, cl)
        hookHomeFeed(module, cl)
    }

    private fun hookHomeFeed(module: XposedModule, cl: ClassLoader) {
        runCatching {
            val rvCls = cl.loadClass("androidx.recyclerview.widget.RecyclerView")
            val ol = rvCls.getDeclaredMethod(
                "onLayout",
                Boolean::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType
            )
            HookKit.installMethod(module, "mt_home_feed", "隐藏首页推荐信息流", "RecyclerView#onLayout", ol) { chain ->
                val res = chain.proceed()
                val v = chain.thisObject as? ViewGroup ?: return@installMethod res
                val rn = if (v.id != View.NO_ID) runCatching { v.resources.getResourceEntryName(v.id).orEmpty() }.getOrDefault("") else ""
                if (rn == "feed_recycler") {
                    val ctx = State.appContext
                    val hideAll = HomeFeedConfig.hideGoods(ctx, HostApp.MEITUAN)
                    if (hideAll) {
                        if (v.visibility != View.GONE) {
                            v.visibility = View.GONE
                            v.alpha = 0f
                            if (v.bottom > v.top) v.bottom = v.top
                            HookState.hit("mt_home_feed")
                        }
                    } else {
                        if (v.visibility != View.VISIBLE) {
                            v.visibility = View.VISIBLE
                            v.alpha = 1f
                        }
                        if (v.width > 0) {
                            val enabled = HomeFeedConfig.isEnabled(ctx)
                            for (i in 0 until v.childCount) {
                                val ch = v.getChildAt(i) ?: continue
                                val shouldHide = enabled && HomeFeedConfig.shouldHideListChild(ctx, ch, v.width, HostApp.MEITUAN)
                                if (shouldHide) {
                                    val lp = ch.layoutParams
                                    if (!hiddenHomeHeights.containsKey(ch) && lp != null && lp.height != 0) {
                                        hiddenHomeHeights[ch] = lp.height
                                    }
                                    if (ch.visibility != View.GONE || ch.alpha != 0f || (lp != null && lp.height != 0)) {
                                        ch.visibility = View.GONE
                                        ch.alpha = 0f
                                        if (ch.bottom > ch.top) ch.bottom = ch.top
                                        if (lp != null && lp.height != 0) {
                                            lp.height = 0
                                            ch.layoutParams = lp
                                        }
                                        HookState.hit("mt_home_feed")
                                    }
                                } else if (hiddenHomeHeights.containsKey(ch)) {
                                    val savedH = hiddenHomeHeights.remove(ch) ?: ViewGroup.LayoutParams.WRAP_CONTENT
                                    ch.visibility = View.VISIBLE
                                    ch.alpha = 1f
                                    ch.layoutParams?.let { lp ->
                                        if (lp.height != savedH) {
                                            lp.height = savedH
                                            ch.layoutParams = lp
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                res
            }
        }
        // Directly hook View#onLayout for MSC Cart blink.* container (class name varies across Meituan
        // builds: blink.b / blink.c / blink.d ...) so cached or late-rendered carts are ALWAYS cleaned.
        runCatching {
            val ol = View::class.java.getDeclaredMethod(
                "onLayout",
                Boolean::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType
            )
            HookKit.installMethod(module, F_CART, "购物车推荐视图兜底", "View#onLayout(blink)", ol) { chain ->
                val res = chain.proceed()
                val v = chain.thisObject as? View
                if (v != null
                    && v.javaClass.name.startsWith("com.meituan.msc.mmpviews.scroll.blink.")
                    && isInsideCartFragment(v)
                ) {
                    cleanCartBlinkContainer(v)
                }
                res
            }
        }
    }

    private fun hookRetrofitFeeds(module: XposedModule, cl: ClassLoader) {
        val callClasses = arrayOf(
            "com.sankuai.meituan.retrofit2.ClientCall",
            "com.sankuai.meituan.retrofit2.MSCClientCall"
        )
        val reqCls: Class<*>
        val rawRespCls: Class<*>
        val createBody: Method
        try {
            reqCls = cl.loadClass("com.sankuai.meituan.retrofit2.Request")
            rawRespCls = cl.loadClass("com.sankuai.meituan.retrofit2.raw.RawResponse")
            val respBodyCls = cl.loadClass("com.sankuai.meituan.retrofit2.ResponseBody")
            createBody = respBodyCls.getDeclaredMethod(
                "create", String::class.java, Long::class.javaPrimitiveType, InputStream::class.java
            )
        } catch (t: Throwable) {
            HookState.failed(F_MINE, "网络层推荐拦截", "retrofit2.RawResponse", t.javaClass.simpleName)
            return
        }
        for (cn in callClasses) {
            try {
                val cls = cl.loadClass(cn)
                val m = cls.getDeclaredMethod("getResponse", reqCls, Boolean::class.javaPrimitiveType)
                HookKit.installMethod(module, F_MINE, "网络层推荐拦截", "${cls.simpleName}#getResponse", m) { chain ->
                    val req = chain.getArg(0)
                    val url = runCatching { req?.let { ReflectUtil.callNoArg(it, "url")?.toString() } }.getOrNull().orEmpty()
                    if (url.contains("feedguess.meituan.com")) {
                        val lower = url.lowercase()
                        val isMineFeed = lower.contains("personalcenter")
                        val isCartFeed = lower.contains("gwc_feed") || lower.contains("shoppingcart")
                        val isHomeFeed = !isMineFeed && !isCartFeed
                        val blockMine = isMineFeed && PrefsStore.getBool(State.appContext, State.KEY_HIDE_MT_MINE_RECOMMEND, true)
                        val blockCart = isCartFeed && PrefsStore.getBool(State.appContext, State.KEY_HIDE_MT_CART_RECOMMEND, true)
                        val blockHome = isHomeFeed && HomeFeedConfig.hideGoods(State.appContext)
                        if (blockMine || blockCart || blockHome) {
                            val origResp = chain.proceed()
                            val label = when {
                                blockMine -> "我的"
                                blockCart -> "购物车"
                                else -> "首页"
                            }
                            val sanitized = origResp?.let { sanitizeFeedResponse(it, label, url) }
                            HookState.hit(when {
                                blockMine -> F_MINE
                                blockCart -> F_CART
                                else -> "mt_home_feed"
                            })
                            return@installMethod createWrappedRawResponse(
                                cl, rawRespCls, createBody, origResp, url, sanitized ?: emptyFeedBytes
                            )
                        }
                    }
                    chain.proceed()
                }
            } catch (t: Throwable) {
                HookState.failed(F_MINE, "网络层推荐拦截", cn, t.javaClass.simpleName)
            }
        }
    }

    private fun sanitizeFeedResponse(rawResp: Any, sceneLabel: String, url: String): ByteArray? {
        return try {
            val body = ReflectUtil.callNoArg(rawResp, "body") ?: return null
            val src = ReflectUtil.callNoArg(body, "source") as? InputStream ?: return null
            var rawBytes = readAllBytes(src)
            if (rawBytes.size >= 2 && (rawBytes[0].toInt() and 0xFF) == 0x1F && (rawBytes[1].toInt() and 0xFF) == 0x8B) {
                GZIPInputStream(ByteArrayInputStream(rawBytes)).use { gis ->
                    rawBytes = readAllBytes(gis)
                }
            }
            val text = String(rawBytes, StandardCharsets.UTF_8).trim()
            if (!text.startsWith("{")) return null
            val root = JSONObject(text)
            val cleared = mutableListOf<String>()
            clearFeedArrays(root, "", cleared, 0)
            State.log("已清空美团「$sceneLabel」推荐流 (${shortenUrl(url)}) keys=$cleared")
            root.toString().toByteArray(StandardCharsets.UTF_8)
        } catch (t: Throwable) {
            State.log("美团推荐流解析异常: ${t.javaClass.simpleName} ${t.message}")
            null
        }
    }

    private fun clearFeedArrays(obj: JSONObject, prefix: String, cleared: MutableList<String>, depth: Int) {
        if (depth > 4) return
        val keys = obj.keys().asSequence().toList()
        for (k in keys) {
            val v = obj.opt(k)
            val fullKey = if (prefix.isEmpty()) k else "$prefix.$k"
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

    private fun readAllBytes(input: InputStream): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        input.use {
            while (true) {
                val n = it.read(buf)
                if (n < 0) break
                if (n > 0) out.write(buf, 0, n)
            }
        }
        return out.toByteArray()
    }

    private fun createWrappedRawResponse(
        cl: ClassLoader,
        rawRespCls: Class<*>,
        createBody: Method,
        origResp: Any?,
        url: String,
        outBytes: ByteArray
    ): Any {
        val filteredHeaders = filterHeaders(origResp)
        val finalCode = (origResp?.let { ReflectUtil.callNoArg(it, "code") } as? Int) ?: 200
        val finalReason = (origResp?.let { ReflectUtil.callNoArg(it, "reason") } as? String) ?: "OK"
        return Proxy.newProxyInstance(cl, arrayOf(rawRespCls)) { proxy, method, args ->
            when (method.name) {
                "url" -> url
                "code" -> finalCode
                "reason" -> finalReason
                "headers" -> filteredHeaders
                "body" -> createBody.invoke(
                    null, "application/json; charset=utf-8", outBytes.size.toLong(), ByteArrayInputStream(outBytes)
                )
                "toString" -> "PureShopSanitizedRawResponse(${shortenUrl(url)})"
                "hashCode" -> System.identityHashCode(proxy)
                "equals" -> proxy === (if (args != null && args.isNotEmpty()) args[0] else null)
                else -> null
            }
        }
    }

    private fun filterHeaders(origResp: Any?): List<Any> {
        if (origResp == null) return emptyList()
        return runCatching {
            val hObj = ReflectUtil.callNoArg(origResp, "headers") as? List<*> ?: return emptyList()
            hObj.filterNotNull().filter { h ->
                val name = ReflectUtil.callNoArg(h, "getName")?.toString()?.lowercase().orEmpty()
                name != "content-encoding" && name != "content-length"
            }
        }.getOrDefault(emptyList())
    }

    private fun shortenUrl(url: String): String {
        val q = url.indexOf('?')
        return if (q > 0) url.substring(0, q) else url
    }

    private fun hookTabFragment(
        module: XposedModule, cl: ClassLoader, clsName: String, feature: String, label: String, isMine: Boolean
    ) {
        try {
            val cls = cl.loadClass(clsName)
            for (m in cls.declaredMethods) {
                val n = m.name
                if ((n == "onViewCreated" || n == "onStart" || n == "onResume"
                        || n == "onHiddenChanged" || n == "setUserVisibleHint")
                    && m.returnType == Void.TYPE
                ) {
                    HookKit.installMethod(module, feature, label, "${cls.simpleName}#$n", m) { chain ->
                        val visible = when {
                            n == "onHiddenChanged" && chain.getArg(0) is Boolean -> !(chain.getArg(0) as Boolean)
                            n == "setUserVisibleHint" && chain.getArg(0) is Boolean -> chain.getArg(0) as Boolean
                            else -> true
                        }
                        val res = chain.proceed()
                        val root = getFragView(chain.thisObject)
                        if (root != null && visible) {
                            attachObserver(root, isMine)
                            root.post { sweep(root, isMine) }
                            mainHandler.postDelayed({ sweep(root, isMine) }, 400)
                            mainHandler.postDelayed({ sweep(root, isMine) }, 1100)
                        }
                        res
                    }
                }
            }
        } catch (t: Throwable) {
            HookState.failed(feature, label, clsName, t.javaClass.simpleName)
        }
    }

    private fun attachObserver(root: View, isMine: Boolean) {
        if (!isMine) cartRoots[root] = true
        if (observed.containsKey(root)) return
        observed[root] = true
        root.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ -> sweep(v, isMine) }
        runCatching {
            val vto = root.viewTreeObserver
            if (vto != null && vto.isAlive) {
                vto.addOnScrollChangedListener { if (root.isShown) sweep(root, isMine) }
            }
        }
    }

    private fun isInsideCartFragment(v: View): Boolean {
        var cur: View? = v
        var depth = 0
        if (cartRoots.isNotEmpty()) {
            while (cur != null && depth++ < 28) {
                if (cartRoots.containsKey(cur)) return true
                cur = cur.parent as? View
            }
            return false
        }
        // Fallback when cartRoots is empty (e.g., hot reload while Cart is already visible)
        val actName = State.currentActivity.get()?.javaClass?.simpleName.orEmpty()
        if (actName != "MainActivity") return false
        while (cur != null && depth++ < 28) {
            if (cur.id != View.NO_ID) {
                val rn = runCatching { cur.resources.getResourceEntryName(cur.id).orEmpty() }.getOrDefault("")
                if (rn == "main" || rn == "msc_tab_fragment") return true
            }
            cur = cur.parent as? View
        }
        return false
    }

    private fun sweep(root: View?, isMine: Boolean) {
        if (root == null || !root.isShown) return
        if (!isMine) cartRoots[root] = true
        val hideMine = isMine && PrefsStore.getBool(State.appContext, State.KEY_HIDE_MT_MINE_RECOMMEND, true)
        val hideCart = !isMine && PrefsStore.getBool(State.appContext, State.KEY_HIDE_MT_CART_RECOMMEND, true)
        val toolsBottom = if (isMine) findToolsBottomY(root) else 0
        if (!isMine) cleanCartBlinkContainer(root)
        walk(root, isMine, hideMine, hideCart, toolsBottom)
    }

    private fun cleanCartBlinkContainer(node: View?) {
        if (node == null) return
        if (node.javaClass.name.startsWith("com.meituan.msc.mmpviews.scroll.blink.") && node is ViewGroup) {
            if (!observed.containsKey(node)) {
                observed[node] = true
                node.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
                    cleanCartBlinkContainer(v)
                }
            }
            val hideCart = PrefsStore.getBool(State.appContext, State.KEY_HIDE_MT_CART_RECOMMEND, true)
            if (!hideCart) {
                for (i in 0 until node.childCount) {
                    val ch = node.getChildAt(i) ?: continue
                    if (hiddenCartChildren.remove(ch) != null) {
                        ch.visibility = View.VISIBLE
                        ch.alpha = 1f
                    }
                }
                (node.parent as? View)?.let { cartMaxScroll.remove(it) }
            } else if (node.width > 0 && node.childCount > 1) {
                val parentW = node.width
                var minCardTop = Int.MAX_VALUE
                var hiddenCards = 0
                for (i in 0 until node.childCount) {
                    val ch = node.getChildAt(i) ?: continue
                    val w = ch.width
                    val h = ch.height
                    if (w > parentW * 0.30f && w < parentW * 0.60f && h > 150) {
                        if (ch.top in 1 until minCardTop) minCardTop = ch.top
                        hiddenCartChildren[ch] = true
                        if (ch.visibility != View.GONE || ch.alpha != 0f) {
                            ch.visibility = View.GONE
                            ch.alpha = 0f
                            hiddenCards++
                        }
                    }
                }
                if (minCardTop < Int.MAX_VALUE) {
                    for (i in 0 until node.childCount) {
                        val ch = node.getChildAt(i) ?: continue
                        if (ch.top >= minCardTop) {
                            hiddenCartChildren[ch] = true
                            if (ch.visibility != View.GONE || ch.alpha != 0f) {
                                ch.visibility = View.GONE
                                ch.alpha = 0f
                            }
                        }
                    }
                    val targetBottom = minCardTop + 40
                    if (node.bottom > targetBottom) node.bottom = targetBottom
                    val scroller = node.parent as? View
                    if (scroller != null) {
                        val maxScroll = (targetBottom - scroller.height).coerceAtLeast(0)
                        cartMaxScroll[scroller] = maxScroll
                        if (scroller.scrollY > maxScroll) {
                            scroller.scrollTo(scroller.scrollX, maxScroll)
                        }
                        if (!observed.containsKey(scroller)) {
                            observed[scroller] = true
                            scroller.setOnScrollChangeListener { v, scrollX, scrollY, _, _ ->
                                if (PrefsStore.getBool(State.appContext, State.KEY_HIDE_MT_CART_RECOMMEND, true)) {
                                    val limit = cartMaxScroll[v] ?: return@setOnScrollChangeListener
                                    if (scrollY > limit) {
                                        v.scrollTo(scrollX, limit)
                                    }
                                }
                            }
                        }
                    }
                    if (hiddenCards > 0) HookState.hit(F_CART)
                    return
                }
            }
        }
        if (node is ViewGroup) {
            for (i in 0 until node.childCount) cleanCartBlinkContainer(node.getChildAt(i))
        }
    }

    private fun findToolsBottomY(node: View?): Int {
        if (node == null) return 0
        if (node.contentDescription?.toString()?.trim() == "更多工具") {
            val loc = IntArray(2)
            node.getLocationOnScreen(loc)
            return loc[1] + node.height
        }
        if (node is ViewGroup) {
            for (i in 0 until node.childCount) {
                val y = findToolsBottomY(node.getChildAt(i))
                if (y > 0) return y
            }
        }
        return 0
    }

    private fun walk(node: View?, isMine: Boolean, hideMine: Boolean, hideCart: Boolean, toolsBottom: Int) {
        if (node == null) return
        val cd = node.contentDescription?.toString()?.trim().orEmpty()
        if (isMine && cd == "设置" && !observed.containsKey(node)) {
            observed[node] = true
            node.isLongClickable = true
            node.setOnLongClickListener {
                val act = State.currentActivity.get()
                if (act != null && !act.isFinishing) {
                    SettingsDialogs.showMain(act)
                    true
                } else {
                    false
                }
            }
            State.log("已绑定美团「设置」长按打开模块面板")
        }
        val cn = node.javaClass.name
        val isRecommendCard = isRecommendationContent(cd)
            || (isMine && cn.startsWith(CLS_FABRIC_PREFIX) && toolsBottom > 0 && isBelowY(node, toolsBottom))
        if (isRecommendCard && (hideMine || hideCart)) {
            if (node.visibility != View.GONE) {
                node.visibility = View.GONE
                node.alpha = 0f
                HookState.hit(if (isMine) F_MINE else F_CART)
            }
            return
        }
        if (node is ViewGroup) {
            for (i in 0 until node.childCount) {
                walk(node.getChildAt(i), isMine, hideMine, hideCart, toolsBottom)
            }
        }
    }

    private fun isBelowY(v: View, minY: Int): Boolean {
        if (v.height <= 0) return false
        val loc = IntArray(2)
        v.getLocationOnScreen(loc)
        return loc[1] >= minY - 4
    }

    private fun isRecommendationContent(cd: String): Boolean {
        if (cd.isEmpty()) return false
        val hasTag = cd.contains("团购,") || cd.contains("外卖,") || cd.contains("闪购,")
            || cd.contains("回头客") || cd.contains("年售") || cd.contains("月售") || cd.contains("半年售")
        val hasMetric = cd.contains("¥") || cd.contains("折") || cd.contains("m,") || cd.contains("分钟")
        return hasTag && hasMetric
    }

    private fun getFragView(frag: Any?): View? =
        frag?.let { ReflectUtil.callNoArg(it, "getView") as? View }
}
