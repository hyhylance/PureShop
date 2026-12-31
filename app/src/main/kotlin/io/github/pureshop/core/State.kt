package io.github.pureshop.core

import android.app.Activity
import android.content.Context
import android.util.Log
import io.github.pureshop.host.taobao.PhotoOriginExtractor
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.lang.ref.WeakReference
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Shared runtime state, preference keys, ring logger, and optional bounded JSONL diagnostic writer
 * for PureShop across all supported shopping hosts.
 */
object State {
    const val TAG = "PureShop"

    // Common purification switches
    const val KEY_SKIP_SPLASH = "skip_splash"
    const val KEY_SKIP_SHAKE = "skip_shake"
    const val KEY_SKIP_UPGRADE = "skip_upgrade"
    const val KEY_POP_BLOCK_ENABLED = "pop_block_enabled"
    const val KEY_POP_KEYWORDS = "pop_keywords"
    const val KEY_HIDE_TAB_BADGE = "hide_tab_badge"
    const val KEY_HIDDEN_TABS = "hidden_tabs"
    const val KEY_DISABLE_PULL_REFRESH = "disable_pull_refresh"
    const val KEY_HIDE_HOME_FEED = "hide_home_feed"
    const val KEY_HOME_FEED_GOODS = "home_feed_goods"
    const val KEY_HOME_FEED_LIVE = "home_feed_live"
    const val KEY_HOME_FEED_AD = "home_feed_ad"
    const val KEY_HOME_FEED_PROMO = "home_feed_promo"
    const val KEY_HOME_FEED_FOOTER = "home_feed_footer"

    // Taobao-specific switches
    const val KEY_BLOCK_TRACK = "block_track"
    const val KEY_BLOCK_UTDID = "block_utdid"
    const val KEY_PHOTO_ORIGIN = "photo_origin"
    const val KEY_HIDE_MTB_RECOMMEND = "hide_mtb_recommend"
    const val KEY_HIDE_MTB_COMMUNITY = "hide_mtb_community"
    const val KEY_BLOCK_BACK_REFRESH = "block_back_refresh"
    const val KEY_HOME_BACK_DIALOG = "home_back_dialog"

    // JD-specific switches
    const val KEY_HIDE_JD_MINE_RECOMMEND = "jd_hide_mine_recommend"
    const val KEY_HIDE_JD_MINE_TREND = "jd_hide_mine_trend"
    const val KEY_HIDE_JD_MINE_REVIEW = "jd_hide_mine_review"
    const val KEY_HIDE_JD_MSG_PULLBOX = "jd_hide_msg_pullbox"
    const val KEY_HIDE_JD_AI_FAB = "jd_hide_jd_ai_fab"
    const val KEY_JD_DISABLE_CART_AUTO_REFRESH = "jd_disable_cart_auto_refresh"

    // PDD-specific switches
    const val KEY_HIDE_PDD_MINE_RECOMMEND = "pdd_hide_mine_recommend"
    const val KEY_HIDE_PDD_MINE_BANNER = "pdd_hide_mine_banner"
    const val KEY_HIDE_PDD_CHAT_RECOMMEND = "pdd_hide_chat_recommend"

    // Meituan-specific switches
    const val KEY_HIDE_MT_CART_RECOMMEND = "mt_hide_cart_recommend"
    const val KEY_HIDE_MT_MINE_RECOMMEND = "mt_hide_mine_recommend"

    // Taobao Flash (me.ele)-specific switches
    const val KEY_HIDE_ELE_MINE_RECOMMEND = "ele_hide_mine_recommend"

    // Idlefish-specific switches
    const val KEY_HIDE_FISH_MINE_GUESS = "fish_hide_mine_guess"

    // UI & debug switches
    const val KEY_FLOAT_ENABLED = "float_enabled"
    const val KEY_FLOAT_GLASS = "float_glass"
    const val KEY_DIALOG_GLASS = "dialog_glass"
    const val KEY_THEME_MODE = "theme_mode"
    const val KEY_ADVANCED_UNLOCKED = "advanced_unlocked"
    const val KEY_FLOAT_X = "float_x"
    const val KEY_FLOAT_Y = "float_y"
    const val KEY_CAPTURE_ENABLED = "capture_enabled"
    const val KEY_CAPTURE_ALL = "capture_all"

    // Floating liquid-glass bottom bar
    const val KEY_FLOATING_BAR_ENABLED = "floating_bar_enabled"
    const val KEY_FLOATING_BAR_WIDTH = "fb_width"
    const val KEY_FLOATING_BAR_HEIGHT = "fb_height"
    const val KEY_FLOATING_BAR_GAP = "fb_gap"
    const val KEY_FLOATING_BAR_CAPSULE = "fb_capsule"
    const val KEY_FLOATING_BAR_BLUR = "fb_blur"
    const val KEY_FLOATING_BAR_REFRACTION = "fb_refraction"
    const val KEY_FLOATING_BAR_TINT = "fb_tint"
    const val KEY_FLOATING_BAR_HIGHLIGHT = "fb_highlight"
    const val KEY_FLOATING_BAR_SHADOW = "fb_shadow"
    const val KEY_FLOATING_BAR_SPEED = "fb_speed"
    const val KEY_FLOATING_BAR_DRAG = "fb_drag"
    const val KEY_FLOATING_BAR_TILT = "fb_tilt"
    const val KEY_FLOATING_BAR_PRESS = "fb_press"
    const val KEY_FLOATING_BAR_HAPTICS = "fb_haptics"

    private const val MAX_CAPTURE_BYTES = 16L * 1024L * 1024L
    private const val MAX_RING_LINES = 250

    private val NOOP_TABS = object : TabBarAdapter {
        override fun discoveredTabs(): List<String> = emptyList()
        override fun hiddenTabs(): Set<String> = emptySet()
        override fun isHidden(title: String?): Boolean = false
        override fun setHidden(title: String?, hide: Boolean) = Unit
        override fun isProtected(title: String?): Boolean = false
    }

    @JvmField @Volatile var currentHost: HostApp = HostApp.UNKNOWN
    @JvmField @Volatile var tabBarAdapter: TabBarAdapter = NOOP_TABS
    @JvmField @Volatile var classLoader: ClassLoader? = null
    @JvmField @Volatile var appContext: Context? = null
    @JvmField @Volatile var mtopInstance: Any? = null
    @JvmField @Volatile var processName: String = ""
    @JvmField @Volatile var isMainProcess: Boolean = false
    @JvmField @Volatile var currentActivity: WeakReference<Activity> = WeakReference(null)
    @JvmField @Volatile var cmdToken: String = ""

    @JvmField val hookCount = AtomicInteger(0)
    @JvmField val reloadCount = AtomicInteger(0)
    @JvmField val reqTapCount = AtomicInteger(0)
    @JvmField val respTapCount = AtomicInteger(0)
    @JvmField val wvTapCount = AtomicInteger(0)
    @JvmField val captureHitCount = AtomicInteger(0)
    @JvmField val captureEnabled = AtomicBoolean(false)
    @JvmField val captureAll = AtomicBoolean(false)

    private val ring = ArrayDeque<String>()
    private val ioExec = Executors.newSingleThreadExecutor { r ->
        Thread(r, "PureShop-IO").apply { isDaemon = true }
    }

    @JvmStatic
    fun loadConfig(ctx: Context?) {
        if (ctx == null) return
        captureEnabled.set(PrefsStore.getBool(ctx, KEY_CAPTURE_ENABLED, false))
        captureAll.set(PrefsStore.getBool(ctx, KEY_CAPTURE_ALL, false))
        initCmdToken(ctx)
    }

    private fun initCmdToken(ctx: Context) {
        val f = File(PrefsStore.dir(ctx), "cmd_token")
        if (f.exists() && f.length() >= 16) {
            runCatching {
                FileInputStream(f).use { fis ->
                    val buf = ByteArray(minOf(f.length(), 128L).toInt())
                    val n = fis.read(buf)
                    if (n > 0) {
                        val s = String(buf, 0, n, StandardCharsets.UTF_8).trim()
                        if (s.length >= 16) {
                            cmdToken = s
                            return
                        }
                    }
                }
            }
        }
        val rnd = ByteArray(16).also { SecureRandom().nextBytes(it) }
        cmdToken = rnd.joinToString("") { String.format(Locale.US, "%02x", it.toInt() and 0xFF) }
        runCatching {
            FileOutputStream(f, false).use {
                it.write(cmdToken.toByteArray(StandardCharsets.UTF_8))
                it.flush()
            }
        }
    }

    @JvmStatic
    fun log(msg: String) {
        val ts = SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(Date())
        val line = "$ts [${currentHost.labelEn}] $msg"
        Log.i(TAG, "[${currentHost.labelEn}] $msg")
        synchronized(ring) {
            ring.addLast(line)
            while (ring.size > MAX_RING_LINES) ring.removeFirst()
        }
        val ctx = appContext ?: return
        ioExec.execute {
            runCatching {
                val f = File(PrefsStore.dir(ctx), "pureshop.log")
                if (f.exists() && f.length() > 1024 * 1024) {
                    val old = File(PrefsStore.dir(ctx), "pureshop.log.old")
                    if (old.exists()) old.delete()
                    f.renameTo(old)
                }
                FileOutputStream(f, true).use {
                    it.write("$line\n".toByteArray(StandardCharsets.UTF_8))
                }
            }
        }
    }

    @JvmStatic
    fun recentLogs(): List<String> = synchronized(ring) { ArrayList(ring) }

    @JvmStatic
    fun matchesPopKeyword(ctx: Context?, text: String?): Boolean {
        if (text == null) return false
        val raw = PrefsStore.getString(ctx, KEY_POP_KEYWORDS, "").trim()
        if (raw.isEmpty()) return false
        val lower = text.lowercase(Locale.US)
        return raw.split(Regex("[,，;；\\s]+"))
            .map { it.trim().lowercase(Locale.US) }
            .any { it.isNotEmpty() && lower.contains(it) }
    }

    private val sensitiveHeaders = setOf(
        "x-sign", "x-sgext", "x-mini-wua", "x-umt", "x-requestsign", "x-simplex",
        "x-t", "x-sid", "cookie", "wua", "authorization", "x-sufei-token",
        "x-uid", "x-utdid", "x-devid"
    )

    @JvmStatic
    fun isSensitiveHeader(key: String?): Boolean =
        key != null && key.lowercase(Locale.US) in sensitiveHeaders

    private val relevantKeywords = arrayOf(
        "splash", "boot", "upgrade", "update", "poplayer", "pop.", "redpoint",
        "nav", "tab", "awesome", "detail", "coin", "tjb", "tmtjb", "coingame"
    )

    @JvmStatic
    fun isCoinOrUiRelevant(api: String?, dataOrUrl: String?): Boolean {
        val a = api?.lowercase(Locale.US).orEmpty()
        val d = dataOrUrl?.lowercase(Locale.US).orEmpty()
        if (relevantKeywords.any { a.contains(it) }) return true
        return d.contains("tmtjb") || d.contains("splash") || d.contains("poplayer")
    }

    @JvmStatic
    fun recordCapture(entry: JSONObject, relevant: Boolean) {
        if (!captureEnabled.get()) return
        if (!relevant && !captureAll.get()) return
        captureHitCount.incrementAndGet()
        val ctx = appContext ?: return
        val line = "$entry\n"
        ioExec.execute {
            runCatching {
                val f = File(PrefsStore.dir(ctx), "mtop_capture.jsonl")
                if (f.exists() && f.length() > MAX_CAPTURE_BYTES) {
                    val old = File(PrefsStore.dir(ctx), "mtop_capture.jsonl.old")
                    if (old.exists()) old.delete()
                    f.renameTo(old)
                }
                FileOutputStream(f, true).use {
                    it.write(line.toByteArray(StandardCharsets.UTF_8))
                }
            }
        }
    }

    @JvmStatic
    fun clearCapture(ctx: Context?) {
        val d = PrefsStore.dir(ctx)
        for (n in arrayOf("mtop_capture.jsonl", "mtop_capture.jsonl.old")) {
            val f = File(d, n)
            if (f.exists()) f.delete()
        }
        captureHitCount.set(0)
        log("capture cleared")
    }

    @JvmStatic
    fun maskSecret(s: String?): String {
        if (s == null) return ""
        if (s.length <= 8) return "****"
        return "${s.substring(0, 4)}***${s.substring(s.length - 4)}"
    }

    @JvmStatic
    fun diagnosticReport(ctx: Context?): String = buildString {
        append("PureShop ").append(BuildInfo.VERSION_NAME)
            .append(" (build ").append(BuildInfo.BUILD_STAMP).append(")\n")
        append("宿主: ").append(currentHost.labelZh)
            .append(" (").append(currentHost.pkg).append(")\n")
        append("进程: ").append(processName)
            .append(" | 热重载次数: ").append(reloadCount.get()).append('\n')
        append("总挂载数: ").append(hookCount.get())
        if (currentHost == HostApp.TAOBAO) {
            append(" | Mtop 实例: ").append(if (mtopInstance != null) "已捕获" else "未捕获").append('\n')
            append("请求观测: ").append(reqTapCount.get())
                .append(" | 响应观测: ").append(respTapCount.get())
                .append(" | WV观测: ").append(wvTapCount.get())
                .append(" | 原图缓存商品数: ").append(PhotoOriginExtractor.itemCount()).append('\n')
        } else {
            append('\n')
        }
        val broken = HookState.brokenSummary()
        if (broken.isNotEmpty()) append("⚠ ").append(broken).append('\n')
        append("\n--- 挂载点健康度 ---\n")
        for (line in HookState.reportLines()) {
            append(line).append('\n')
        }
    }
}
