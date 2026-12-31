package io.github.pureshop.core

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.TextView

/**
 * Per-host, per-type configuration and classification helpers for "隐藏首页推荐信息流".
 *
 * Strictly gates each toggle by whether the active host's settings dialog actually exposes it,
 * so hidden defaults (e.g. AD on JD, LIVE on Ele/Idlefish, FOOTER on non-JD hosts) can NEVER
 * unexpectedly hide content behind the user's back.
 */
object HomeFeedConfig {
    private val liveKeywords = arrayOf(
        "直播低价", "爆品好价", "主播精选", "直播中", "正在直播",
        "直播", "短视频", "回放", "多多视频", "逛逛", "观看"
    )
    private val adKeywords = arrayOf("广告", "推广", "赞助", "品牌广告", "商业推广")
    private val promoKeywords = arrayOf(
        "百亿补贴", "限时秒杀", "超级秒杀", "新年购物季", "万人团", "大牌补贴",
        "惊喜红包", "立即使用", "跨晚互动", "推荐结果不满意", "开启个性化"
    )
    private val footerKeywords = arrayOf("加载中", "正在加载", "上拉加载", "没有更多", "松手加载", "继续上滑")

    @JvmStatic
    fun isEnabled(ctx: Context?): Boolean =
        PrefsStore.getBool(ctx, State.KEY_HIDE_HOME_FEED, false)

    @JvmStatic
    fun supportsLiveVideo(host: HostApp): Boolean =
        host == HostApp.TAOBAO || host == HostApp.JD || host == HostApp.PDD || host == HostApp.MEITUAN

    @JvmStatic
    fun supportsAds(host: HostApp): Boolean =
        host == HostApp.TAOBAO || host == HostApp.PDD || host == HostApp.MEITUAN
            || host == HostApp.ELE || host == HostApp.IDLEFISH

    @JvmStatic
    fun supportsPromo(host: HostApp): Boolean =
        host == HostApp.TAOBAO || host == HostApp.JD || host == HostApp.PDD
            || host == HostApp.ELE || host == HostApp.IDLEFISH

    @JvmStatic
    fun supportsFooterAndClamp(host: HostApp): Boolean =
        host == HostApp.JD

    @JvmStatic
    fun hideGoods(ctx: Context?, host: HostApp = State.currentHost): Boolean =
        isEnabled(ctx) && PrefsStore.getBool(ctx, State.KEY_HOME_FEED_GOODS, true)

    @JvmStatic
    fun hideLiveVideo(ctx: Context?, host: HostApp = State.currentHost): Boolean =
        supportsLiveVideo(host) && isEnabled(ctx) && PrefsStore.getBool(ctx, State.KEY_HOME_FEED_LIVE, true)

    @JvmStatic
    fun hideAds(ctx: Context?, host: HostApp = State.currentHost): Boolean =
        supportsAds(host) && isEnabled(ctx) && PrefsStore.getBool(ctx, State.KEY_HOME_FEED_AD, true)

    @JvmStatic
    fun hidePromo(ctx: Context?, host: HostApp = State.currentHost): Boolean =
        supportsPromo(host) && isEnabled(ctx) && PrefsStore.getBool(ctx, State.KEY_HOME_FEED_PROMO, false)

    @JvmStatic
    fun hideFooterAndClamp(ctx: Context?, host: HostApp = State.currentHost): Boolean =
        supportsFooterAndClamp(host) && isEnabled(ctx) && PrefsStore.getBool(ctx, State.KEY_HOME_FEED_FOOTER, true)

    @JvmStatic
    fun summary(ctx: Context?, host: HostApp): String {
        val parts = ArrayList<String>(4)
        when (host) {
            HostApp.TAOBAO -> {
                if (PrefsStore.getBool(ctx, State.KEY_HOME_FEED_GOODS, true)) parts.add("猜你喜欢")
                if (PrefsStore.getBool(ctx, State.KEY_HOME_FEED_LIVE, true)) parts.add("直播/逛逛")
                if (PrefsStore.getBool(ctx, State.KEY_HOME_FEED_AD, true)) parts.add("广告")
                if (PrefsStore.getBool(ctx, State.KEY_HOME_FEED_PROMO, false)) parts.add("营销楼层")
            }
            HostApp.JD -> {
                if (PrefsStore.getBool(ctx, State.KEY_HOME_FEED_GOODS, true)) parts.add("商品瀑布流")
                if (PrefsStore.getBool(ctx, State.KEY_HOME_FEED_LIVE, true)) parts.add("直播/视频")
                if (PrefsStore.getBool(ctx, State.KEY_HOME_FEED_PROMO, false)) parts.add("大促楼层")
                if (PrefsStore.getBool(ctx, State.KEY_HOME_FEED_FOOTER, true)) parts.add("防加载中")
            }
            HostApp.PDD -> {
                if (PrefsStore.getBool(ctx, State.KEY_HOME_FEED_GOODS, true)) parts.add("商品瀑布流")
                if (PrefsStore.getBool(ctx, State.KEY_HOME_FEED_LIVE, true)) parts.add("多多视频/直播")
                if (PrefsStore.getBool(ctx, State.KEY_HOME_FEED_AD, true)) parts.add("广告")
                if (PrefsStore.getBool(ctx, State.KEY_HOME_FEED_PROMO, false)) parts.add("营销横幅")
            }
            HostApp.MEITUAN -> {
                if (PrefsStore.getBool(ctx, State.KEY_HOME_FEED_GOODS, true)) parts.add("商家/团购流")
                if (PrefsStore.getBool(ctx, State.KEY_HOME_FEED_LIVE, true)) parts.add("直播/视频")
                if (PrefsStore.getBool(ctx, State.KEY_HOME_FEED_AD, true)) parts.add("广告")
            }
            HostApp.ELE -> {
                if (PrefsStore.getBool(ctx, State.KEY_HOME_FEED_GOODS, true)) parts.add("外卖商家流")
                if (PrefsStore.getBool(ctx, State.KEY_HOME_FEED_PROMO, false)) parts.add("活动横幅")
                if (PrefsStore.getBool(ctx, State.KEY_HOME_FEED_AD, true)) parts.add("广告推广")
            }
            HostApp.IDLEFISH -> {
                if (PrefsStore.getBool(ctx, State.KEY_HOME_FEED_GOODS, true)) parts.add("闲置瀑布流")
                if (PrefsStore.getBool(ctx, State.KEY_HOME_FEED_PROMO, false)) parts.add("个性化提示条")
                if (PrefsStore.getBool(ctx, State.KEY_HOME_FEED_AD, true)) parts.add("广告")
            }
            HostApp.UNKNOWN -> {
                if (PrefsStore.getBool(ctx, State.KEY_HOME_FEED_GOODS, true)) parts.add("商品流")
            }
        }
        return if (parts.isEmpty()) "未勾选任何类型，点齿轮配置" else "已选：${parts.joinToString("、")}（点齿轮分项配置）"
    }

    @JvmStatic
    fun isFooterView(v: View): Boolean {
        val fullName = v.javaClass.name
        val cn = v.javaClass.simpleName
        // NEVER treat pull-to-refresh headers (like JDHomeLoadingView / JDLoadingLayout) as footers!
        if (fullName.contains("pullrefresh", ignoreCase = true)
            || fullName.contains("pulltorefresh", ignoreCase = true)
            || cn.contains("Header", ignoreCase = true)
            || cn == "JDHomeLoadingView"
            || cn == "JDLoadingLayout"
            || v.top < 0
        ) {
            return false
        }
        // Footers must be reasonably compact; never hide a full-screen wrapper
        if (v.height > 460 || containsNestedScrollContainer(v, 0, v.width, v.height)) return false
        if (cn.contains("Footer", ignoreCase = true) || cn.contains("LoadMore", ignoreCase = true)) {
            return true
        }
        return containsAnyText(v, footerKeywords, 0, 16)
    }

    @JvmStatic
    fun isLiveVideoCard(v: View): Boolean {
        val cn = v.javaClass.simpleName
        if (cn.contains("Live", ignoreCase = true) || cn.contains("Video", ignoreCase = true)) {
            return true
        }
        return containsAnyText(v, liveKeywords, 0, 28)
    }

    @JvmStatic
    fun isAdCard(v: View): Boolean {
        val cn = v.javaClass.simpleName
        if (cn.contains("Advert", ignoreCase = true) || cn.contains("AdCard", ignoreCase = true)) {
            return true
        }
        return containsAnyText(v, adKeywords, 0, 12)
    }

    @JvmStatic
    fun isPromoBannerCard(v: View): Boolean =
        containsAnyText(v, promoKeywords, 0, 32)

    @JvmStatic
    fun shouldHideListChild(
        ctx: Context?,
        child: View,
        parentWidth: Int,
        host: HostApp = State.currentHost
    ): Boolean {
        if (!isEnabled(ctx) || parentWidth <= 0) return false
        if (hideFooterAndClamp(ctx, host) && isFooterView(child)) return true
        // Never hide wrapper containers holding nested scrollable feeds / pagers
        if (containsNestedScrollContainer(child, 0, child.width, child.height)) return false

        val w = child.width
        val h = child.height
        val isWaterfall = w > parentWidth * 0.32f && w < parentWidth * 0.58f && h in 150..(parentWidth * 1.15f).toInt()
        val isFullWidthBanner = w >= parentWidth * 0.72f && h in 110..(parentWidth * 0.65f).toInt()
        if (isWaterfall) {
            if (hideAds(ctx, host) && isAdCard(child)) return true
            if (hideLiveVideo(ctx, host) && isLiveVideoCard(child)) return true
            if (hideGoods(ctx, host)) return true
            return false
        }
        if (isFullWidthBanner) {
            if (hideAds(ctx, host) && isAdCard(child)) return true
            if (hideLiveVideo(ctx, host) && isLiveVideoCard(child)) return true
            if (hidePromo(ctx, host) && isPromoBannerCard(child)) return true
        }
        return false
    }

    private fun containsNestedScrollContainer(v: View, depth: Int, rootW: Int, rootH: Int): Boolean {
        if (depth > 3 || rootW <= 0 || rootH <= 0) return false
        if (v is ViewGroup) {
            for (i in 0 until v.childCount) {
                val ch = v.getChildAt(i) ?: continue
                val cn = ch.javaClass.simpleName
                val isScrollable = cn.contains("RecyclerView") || cn.contains("ViewPager")
                    || cn.contains("NestedScrollView") || cn.contains("ProductListView")
                if (isScrollable && ch.width >= rootW * 0.75f && ch.height >= rootH * 0.45f) {
                    return true
                }
                if (containsNestedScrollContainer(ch, depth + 1, rootW, rootH)) return true
            }
        }
        return false
    }

    private fun containsAnyText(v: View, keywords: Array<String>, depth: Int, maxLen: Int): Boolean {
        if (depth > 7) return false
        val cd = v.contentDescription?.toString()?.trim().orEmpty()
        if (cd.isNotEmpty() && cd.length <= maxLen * 3 && keywords.any { cd.contains(it) }) {
            return true
        }
        if (v is TextView) {
            val t = v.text?.toString()?.trim().orEmpty()
            if (t.isNotEmpty() && t.length <= maxLen && keywords.any { t.contains(it) }) {
                return true
            }
        }
        if (v is ViewGroup) {
            for (i in 0 until v.childCount) {
                if (containsAnyText(v.getChildAt(i), keywords, depth + 1, maxLen)) return true
            }
        }
        return false
    }
}
