package io.github.pureshop.ui

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.text.Selection
import android.text.Spannable
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import io.github.pureshop.core.BuildInfo
import io.github.pureshop.core.FloatingEntry
import io.github.pureshop.core.HomeFeedConfig
import io.github.pureshop.core.HookState
import io.github.pureshop.core.HostApp
import io.github.pureshop.core.PopupLog
import io.github.pureshop.core.PrefsStore
import io.github.pureshop.core.State
import io.github.pureshop.core.TabBarAdapter
import io.github.pureshop.host.taobao.PhotoOriginExtractor
import io.github.pureshop.host.taobao.PopLayerGuard
import java.lang.ref.WeakReference
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * PureDuPan-style host-aware two-level Settings UI for PureShop (Taobao / JD / PDD):
 * - Dynamically renders purification & cleaner sections for the active shopping app.
 * - Preserves full Liquid Glass dialog backdrop, floating pill styling, and Taobao floating
 *   liquid-glass bottom bar live preview.
 */
object SettingsDialogs {
    private const val UNLOCK_TAPS = 5
    private val main = Handler(Looper.getMainLooper())
    private var versionTaps = 0
    private val openDialogs = ArrayList<WeakReference<AlertDialog>>()

    @JvmStatic
    fun disposeForReload() {
        main.removeCallbacksAndMessages(null)
        SettingsDialogShade.disposeForReload()
        UiStyle.cancelAnimations()
        for (ref in ArrayList(openDialogs)) {
            val d = ref.get()
            if (d != null && d.isShowing) {
                try { d.dismiss() } catch (_: Throwable) {}
            }
        }
        openDialogs.clear()
    }

    private fun track(d: AlertDialog) {
        openDialogs.add(WeakReference(d))
    }

    @JvmStatic
    @JvmOverloads
    fun showMain(act: Activity?, initialScrollY: Int = 0) {
        if (act == null || act.isFinishing) return
        try {
            val app = State.appContext ?: act.applicationContext
            val host = State.currentHost
            val d = act.resources.displayMetrics.density
            val pad = (20 * d).roundToInt()
            val tokens = UiStyle.tokens(act)

            val root = LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(pad, (pad * 0.35f).roundToInt(), pad, (pad * 0.5f).roundToInt())
            }

            val selfRef = arrayOfNulls<AlertDialog>(1)
            val scroll = SettingsWidgets.scrollWrap(act, root)

            // --- Group 1: 内容拦截 ---
            root.addView(SettingsWidgets.sectionTitle(act, pad, "内容拦截"))
            val splashDesc = when (host) {
                HostApp.TAOBAO -> "屏蔽冷启动 TopShowBootImage 广告与下载"
                HostApp.JD -> "跳过 JD ADActivity / BaseSplashView 开屏广告"
                HostApp.MEITUAN -> "拦截美团 MTSplashAd 开屏广告展示"
                HostApp.ELE -> "屏蔽淘宝闪购开屏视图与 bootup 广告接口"
                else -> "将 SplashConfig 展示次数置零以跳过开屏"
            }
            root.addView(
                SettingsWidgets.switchRow(
                    act, pad,
                    "跳过开屏广告", splashDesc,
                    true, PrefsStore.getBool(app, State.KEY_SKIP_SPLASH, true), true,
                    null, null, null, null, null
                ) { v -> PrefsStore.putBool(app, State.KEY_SKIP_SPLASH, v) }.row
            )

            if (host == HostApp.TAOBAO || host == HostApp.JD) {
                val upDesc = if (host == HostApp.TAOBAO) {
                    "仅屏蔽后台检测弹窗，保留强制与手动更新"
                } else {
                    "屏蔽灰度更新弹窗、升级浮层与设置页红点"
                }
                root.addView(
                    SettingsWidgets.switchRow(
                        act, pad,
                        "跳过更新提示", upDesc,
                        true, PrefsStore.getBool(app, State.KEY_SKIP_UPGRADE, true), true,
                        null, null, null, null, null
                    ) { v -> PrefsStore.putBool(app, State.KEY_SKIP_UPGRADE, v) }.row
                )

                val shakeDesc = if (host == HostApp.TAOBAO) {
                    "共享传感器监听，可能影响正常摇一摇功能"
                } else {
                    "关闭京东 HomeShakeCtrl 摇一摇开关"
                }
                root.addView(
                    SettingsWidgets.switchRow(
                        act, pad,
                        "禁用摇一摇触发", shakeDesc,
                        true, PrefsStore.getBool(app, State.KEY_SKIP_SHAKE, false), true,
                        null, null, null, null, null
                    ) { v -> PrefsStore.putBool(app, State.KEY_SKIP_SHAKE, v) }.row
                )
            }

            val popDesc = when (host) {
                HostApp.TAOBAO -> "按关键词拦截 PopLayer 活动弹窗，点齿轮配置"
                HostApp.JD -> "拦截 RecommendXPoplayer 活动弹窗，点齿轮配置"
                HostApp.MEITUAN -> "拦截 MSCPopupFragment 活动弹窗，点齿轮配置"
                HostApp.ELE -> "拦截 elepoplayer 与弹窗接口，点齿轮配置"
                else -> "拦截 PopupManager 活动弹窗，点齿轮配置"
            }
            root.addView(
                SettingsWidgets.switchRow(
                    act, pad,
                    "弹窗屏蔽", popDesc,
                    true, PrefsStore.getBool(app, State.KEY_POP_BLOCK_ENABLED, false), true,
                    UiStyle.ActionIcon.SETTINGS, { showPopBlockDialog(act, app, host) },
                    null, null, null
                ) { v -> PrefsStore.putBool(app, State.KEY_POP_BLOCK_ENABLED, v) }.row
            )

            // --- Group 2: 界面精简 (host-specific!) ---
            root.addView(SettingsWidgets.gap(act, 10f))
            root.addView(SettingsWidgets.sectionTitle(act, pad, "界面精简"))

            val fbDesc = if (Build.VERSION.SDK_INT >= 33) {
                "液态玻璃悬浮底栏、实时预览、红点与标签隐藏"
            } else {
                "半透明悬浮底栏、红点与标签隐藏（Android 13+ 支持折射）"
            }

            when (host) {
                HostApp.TAOBAO -> {
                    val mtbAny = PrefsStore.getBool(app, State.KEY_HIDE_MTB_RECOMMEND, true)
                        || PrefsStore.getBool(app, State.KEY_HIDE_MTB_COMMUNITY, true)
                    root.addView(
                        SettingsWidgets.switchRow(
                            act, pad,
                            "我的淘宝定制", "隐藏底部「推荐」与「社区广场」模块",
                            true, mtbAny, true,
                            UiStyle.ActionIcon.SETTINGS, { showMyTaobaoDialog(act, app) },
                            null, null, null
                        ) { v ->
                            PrefsStore.putBool(app, State.KEY_HIDE_MTB_RECOMMEND, v)
                            PrefsStore.putBool(app, State.KEY_HIDE_MTB_COMMUNITY, v)
                        }.row
                    )

                    val backAny = PrefsStore.getBool(app, State.KEY_BLOCK_BACK_REFRESH, true)
                        || PrefsStore.getBool(app, State.KEY_HOME_BACK_DIALOG, true)
                    root.addView(
                        SettingsWidgets.switchRow(
                            act, pad,
                            "首页返回交互", "禁用自动返回刷新，返回弹「刷新 / 取消」",
                            true, backAny, true,
                            UiStyle.ActionIcon.SETTINGS, { showHomeBackDialog(act, app) },
                            null, null, null
                        ) { v ->
                            PrefsStore.putBool(app, State.KEY_BLOCK_BACK_REFRESH, v)
                            PrefsStore.putBool(app, State.KEY_HOME_BACK_DIALOG, v)
                        }.row
                    )

                    val fbOn = PrefsStore.getBool(app, State.KEY_FLOATING_BAR_ENABLED, false)
                    root.addView(
                        SettingsWidgets.switchRow(
                            act, pad,
                            "底栏定制与液态玻璃", fbDesc,
                            true, fbOn, true,
                            UiStyle.ActionIcon.SETTINGS, { showBottomBarDialog(act, app) },
                            null, null, null
                        ) { v -> PrefsStore.putBool(app, State.KEY_FLOATING_BAR_ENABLED, v) }.row
                    )
                }
                HostApp.JD -> {
                    val jdMineAny = PrefsStore.getBool(app, State.KEY_HIDE_JD_MINE_RECOMMEND, true)
                        || PrefsStore.getBool(app, State.KEY_HIDE_JD_MINE_TREND, true)
                        || PrefsStore.getBool(app, State.KEY_HIDE_JD_MINE_REVIEW, true)
                    root.addView(
                        SettingsWidgets.switchRow(
                            act, pad,
                            "我的京东净化", "隐藏「推荐」「潮流好货」「点评」，点齿轮分项控制",
                            true, jdMineAny, true,
                            UiStyle.ActionIcon.SETTINGS, { showJdMineDialog(act, app) },
                            null, null, null
                        ) { v ->
                            PrefsStore.putBool(app, State.KEY_HIDE_JD_MINE_RECOMMEND, v)
                            PrefsStore.putBool(app, State.KEY_HIDE_JD_MINE_TREND, v)
                            PrefsStore.putBool(app, State.KEY_HIDE_JD_MINE_REVIEW, v)
                        }.row
                    )

                    root.addView(
                        SettingsWidgets.switchRow(
                            act, pad,
                            "隐藏消息页上拉选项框", "移除消息底部整个可上拉框（推荐 / 热词等）",
                            true, PrefsStore.getBool(app, State.KEY_HIDE_JD_MSG_PULLBOX, true), true,
                            null, null, null, null, null
                        ) { v -> PrefsStore.putBool(app, State.KEY_HIDE_JD_MSG_PULLBOX, v) }.row
                    )

                    root.addView(
                        SettingsWidgets.switchRow(
                            act, pad,
                            "隐藏东东AI悬浮入口", "移除底栏左侧「东东AI入口」悬浮图标",
                            true, PrefsStore.getBool(app, State.KEY_HIDE_JD_AI_FAB, false), true,
                            null, null, null, null, null
                        ) { v -> PrefsStore.putBool(app, State.KEY_HIDE_JD_AI_FAB, v) }.row
                    )

                    root.addView(
                        SettingsWidgets.switchRow(
                            act, pad,
                            "首页返回刷新确认", "在首页按返回弹「刷新 / 取消」，再次返回退出京东",
                            true, PrefsStore.getBool(app, State.KEY_HOME_BACK_DIALOG, true), true,
                            null, null, null, null, null
                        ) { v -> PrefsStore.putBool(app, State.KEY_HOME_BACK_DIALOG, v) }.row
                    )

                    root.addView(
                        SettingsWidgets.switchRow(
                            act, pad,
                            "取消进购物车自动刷新", "屏蔽切回购物车时的自动刷新广播，保留手动下拉刷新",
                            true, PrefsStore.getBool(app, State.KEY_JD_DISABLE_CART_AUTO_REFRESH, false), true,
                            null, null, null, null, null
                        ) { v -> PrefsStore.putBool(app, State.KEY_JD_DISABLE_CART_AUTO_REFRESH, v) }.row
                    )

                    val fbOnJd = PrefsStore.getBool(app, State.KEY_FLOATING_BAR_ENABLED, false)
                    root.addView(
                        SettingsWidgets.switchRow(
                            act, pad,
                            "底栏定制与液态玻璃", fbDesc,
                            true, fbOnJd, true,
                            UiStyle.ActionIcon.SETTINGS, { showBottomBarDialog(act, app) },
                            null, null, null
                        ) { v -> PrefsStore.putBool(app, State.KEY_FLOATING_BAR_ENABLED, v) }.row
                    )
                }
                HostApp.PDD -> {
                    val pddMineAny = PrefsStore.getBool(app, State.KEY_HIDE_PDD_MINE_RECOMMEND, true)
                        || PrefsStore.getBool(app, State.KEY_HIDE_PDD_MINE_BANNER, true)
                    root.addView(
                        SettingsWidgets.switchRow(
                            act, pad,
                            "个人中心净化", "隐藏底部商品推荐与广告横幅，点齿轮分项控制",
                            true, pddMineAny, true,
                            UiStyle.ActionIcon.SETTINGS, { showPddMineDialog(act, app) },
                            null, null, null
                        ) { v ->
                            PrefsStore.putBool(app, State.KEY_HIDE_PDD_MINE_RECOMMEND, v)
                            PrefsStore.putBool(app, State.KEY_HIDE_PDD_MINE_BANNER, v)
                        }.row
                    )

                    root.addView(
                        SettingsWidgets.switchRow(
                            act, pad,
                            "隐藏聊天页商品推荐", "仅移除消息底部商品流，保留全部聊天会话",
                            true, PrefsStore.getBool(app, State.KEY_HIDE_PDD_CHAT_RECOMMEND, true), true,
                            null, null, null, null, null
                        ) { v -> PrefsStore.putBool(app, State.KEY_HIDE_PDD_CHAT_RECOMMEND, v) }.row
                    )

                    root.addView(
                        SettingsWidgets.switchRow(
                            act, pad,
                            "首页返回刷新确认", "在首页按返回弹「刷新 / 取消」，再次返回退出拼多多",
                            true, PrefsStore.getBool(app, State.KEY_HOME_BACK_DIALOG, true), true,
                            null, null, null, null, null
                        ) { v -> PrefsStore.putBool(app, State.KEY_HOME_BACK_DIALOG, v) }.row
                    )

                    val fbOnPdd = PrefsStore.getBool(app, State.KEY_FLOATING_BAR_ENABLED, false)
                    root.addView(
                        SettingsWidgets.switchRow(
                            act, pad,
                            "底栏定制与液态玻璃", fbDesc,
                            true, fbOnPdd, true,
                            UiStyle.ActionIcon.SETTINGS, { showBottomBarDialog(act, app) },
                            null, null, null
                        ) { v -> PrefsStore.putBool(app, State.KEY_FLOATING_BAR_ENABLED, v) }.row
                    )
                }
                HostApp.MEITUAN -> {
                    root.addView(
                        SettingsWidgets.switchRow(
                            act, pad,
                            "隐藏购物车商品推荐", "隐藏购物车页面底部双列商品推荐流",
                            true, PrefsStore.getBool(app, State.KEY_HIDE_MT_CART_RECOMMEND, true), true,
                            null, null, null, null, null
                        ) { v -> PrefsStore.putBool(app, State.KEY_HIDE_MT_CART_RECOMMEND, v) }.row
                    )

                    root.addView(
                        SettingsWidgets.switchRow(
                            act, pad,
                            "隐藏我的页面商品推荐", "隐藏「我的」底部双列商品推荐流（长按右上角「设置」打开面板）",
                            true, PrefsStore.getBool(app, State.KEY_HIDE_MT_MINE_RECOMMEND, true), true,
                            null, null, null, null, null
                        ) { v -> PrefsStore.putBool(app, State.KEY_HIDE_MT_MINE_RECOMMEND, v) }.row
                    )

                    root.addView(
                        SettingsWidgets.switchRow(
                            act, pad,
                            "首页返回刷新确认", "在首页按返回弹「刷新 / 取消」，再次返回退出美团",
                            true, PrefsStore.getBool(app, State.KEY_HOME_BACK_DIALOG, true), true,
                            null, null, null, null, null
                        ) { v -> PrefsStore.putBool(app, State.KEY_HOME_BACK_DIALOG, v) }.row
                    )

                    val fbOnMt = PrefsStore.getBool(app, State.KEY_FLOATING_BAR_ENABLED, false)
                    root.addView(
                        SettingsWidgets.switchRow(
                            act, pad,
                            "底栏定制与液态玻璃", fbDesc,
                            true, fbOnMt, true,
                            UiStyle.ActionIcon.SETTINGS, { showBottomBarDialog(act, app) },
                            null, null, null
                        ) { v -> PrefsStore.putBool(app, State.KEY_FLOATING_BAR_ENABLED, v) }.row
                    )
                }
                HostApp.ELE -> {
                    root.addView(
                        SettingsWidgets.switchRow(
                            act, pad,
                            "隐藏我的页面商品推荐", "拦截「我的」页 Mtop 推荐流，不影响首页推荐",
                            true, PrefsStore.getBool(app, State.KEY_HIDE_ELE_MINE_RECOMMEND, true), true,
                            null, null, null, null, null
                        ) { v -> PrefsStore.putBool(app, State.KEY_HIDE_ELE_MINE_RECOMMEND, v) }.row
                    )

                    root.addView(
                        SettingsWidgets.switchRow(
                            act, pad,
                            "首页返回刷新确认", "已默认支持（淘宝闪购原生返回首页不会自动刷新）",
                            true, true, false,
                            null, null, null, "已默认支持", null,
                            null
                        ).row
                    )

                    val fbOnEle = PrefsStore.getBool(app, State.KEY_FLOATING_BAR_ENABLED, false)
                    root.addView(
                        SettingsWidgets.switchRow(
                            act, pad,
                            "底栏定制与液态玻璃", fbDesc,
                            true, fbOnEle, true,
                            UiStyle.ActionIcon.SETTINGS, { showBottomBarDialog(act, app) },
                            null, null, null
                        ) { v -> PrefsStore.putBool(app, State.KEY_FLOATING_BAR_ENABLED, v) }.row
                    )
                }
                HostApp.IDLEFISH -> {
                    root.addView(
                        SettingsWidgets.switchRow(
                            act, pad,
                            "隐藏我的-猜你喜欢", "隐藏「我的」页面底部猜你喜欢推荐流（长按右上角「设置」打开面板）",
                            true, PrefsStore.getBool(app, State.KEY_HIDE_FISH_MINE_GUESS, true), true,
                            null, null, null, null, null
                        ) { v -> PrefsStore.putBool(app, State.KEY_HIDE_FISH_MINE_GUESS, v) }.row
                    )

                    root.addView(
                        SettingsWidgets.switchRow(
                            act, pad,
                            "首页返回刷新确认", "在首页按返回弹「刷新 / 取消」，再次返回退出闲鱼",
                            true, PrefsStore.getBool(app, State.KEY_HOME_BACK_DIALOG, true), true,
                            null, null, null, null, null
                        ) { v -> PrefsStore.putBool(app, State.KEY_HOME_BACK_DIALOG, v) }.row
                    )

                    val fbOnFish = PrefsStore.getBool(app, State.KEY_FLOATING_BAR_ENABLED, false)
                    root.addView(
                        SettingsWidgets.switchRow(
                            act, pad,
                            "底栏定制与液态玻璃", fbDesc,
                            true, fbOnFish, true,
                            UiStyle.ActionIcon.SETTINGS, { showBottomBarDialog(act, app) },
                            null, null, null
                        ) { v -> PrefsStore.putBool(app, State.KEY_FLOATING_BAR_ENABLED, v) }.row
                    )
                }
                HostApp.UNKNOWN -> Unit
            }

            // Common hide home recommendation feed toggle (all apps, host-tailored per-type config)
            root.addView(
                SettingsWidgets.switchRow(
                    act, pad,
                    "隐藏首页推荐信息流", HomeFeedConfig.summary(app, host),
                    true, PrefsStore.getBool(app, State.KEY_HIDE_HOME_FEED, false), true,
                    UiStyle.ActionIcon.SETTINGS, { showHomeFeedDialog(act, app, host) },
                    null, null, null
                ) { v -> PrefsStore.putBool(app, State.KEY_HIDE_HOME_FEED, v) }.row
            )

            // Common pull-to-refresh toggle (all apps)
            root.addView(
                SettingsWidgets.switchRow(
                    act, pad,
                    "取消下拉刷新", "阻止列表顶部下拉触发刷新（保留上拉加载更多）",
                    true, PrefsStore.getBool(app, State.KEY_DISABLE_PULL_REFRESH, false), true,
                    null, null, null, null, null
                ) { v -> PrefsStore.putBool(app, State.KEY_DISABLE_PULL_REFRESH, v) }.row
            )

            // --- Group 3: 外观与工具 ---
            root.addView(SettingsWidgets.gap(act, 10f))
            root.addView(SettingsWidgets.sectionTitle(act, pad, "外观与工具"))

            val curTheme = PrefsStore.getString(app, State.KEY_THEME_MODE, "system")
            val tvThemeLabel = TextView(act).apply {
                text = "模块主题"
                textSize = 14.5f
                setTextColor(tokens.textPrimary)
                typeface = Typeface.DEFAULT_BOLD
                setPadding(0, (pad * 0.35f).roundToInt(), 0, (pad * 0.15f).roundToInt())
            }
            root.addView(tvThemeLabel)
            root.addView(
                SettingsWidgets.highlightSelectorRow(
                    act, pad,
                    listOf(
                        SettingsWidgets.SelectorOption("跟随系统", "system"),
                        SettingsWidgets.SelectorOption("浅色", "light"),
                        SettingsWidgets.SelectorOption("深色", "dark")
                    ),
                    curTheme
                ) { mode ->
                    PrefsStore.putString(app, State.KEY_THEME_MODE, mode)
                    val sy = scroll.scrollY
                    selfRef[0]?.dismiss()
                    main.postDelayed({ showMain(act, sy) }, 60)
                }
            )

            root.addView(
                SettingsWidgets.switchRow(
                    act, pad,
                    "弹窗液态玻璃背景",
                    if (Build.VERSION.SDK_INT >= 31) "为模块弹窗启用毛玻璃背景模糊与高光边框" else "当前系统版本使用半透明磨砂边框",
                    true, PrefsStore.getBool(app, State.KEY_DIALOG_GLASS, true), true,
                    null, null, null, null, null
                ) { v ->
                    PrefsStore.putBool(app, State.KEY_DIALOG_GLASS, v)
                    val sy = scroll.scrollY
                    selfRef[0]?.dismiss()
                    main.postDelayed({ showMain(act, sy) }, 60)
                }.row
            )

            root.addView(
                SettingsWidgets.switchRow(
                    act, pad,
                    "悬浮球液态玻璃样式", "使用半透明高光磨砂悬浮球外观",
                    true, PrefsStore.getBool(app, State.KEY_FLOAT_GLASS, true), true,
                    null, null, null, null, null
                ) { v ->
                    PrefsStore.putBool(app, State.KEY_FLOAT_GLASS, v)
                    FloatingEntry.refreshStyle(act)
                }.row
            )

            val floatHint = when (host) {
                HostApp.TAOBAO -> "关闭后仍可长按「我的淘宝」右上角「设置」打开"
                HostApp.JD, HostApp.MEITUAN -> "关闭后仍可长按「我的」右上角「设置」打开"
                HostApp.ELE -> "悬浮球入口（关闭后可通过重装或清除配置恢复）"
                else -> "关闭后仍可长按「个人中心」的「设置」打开"
            }
            root.addView(
                SettingsWidgets.switchRow(
                    act, pad,
                    "显示悬浮球入口", floatHint,
                    true, PrefsStore.getBool(app, State.KEY_FLOAT_ENABLED, true), true,
                    null, null, null, null, null
                ) { v ->
                    PrefsStore.putBool(app, State.KEY_FLOAT_ENABLED, v)
                    if (v) FloatingEntry.attach(act) else FloatingEntry.detach(act)
                }.row
            )

            if (host == HostApp.TAOBAO) {
                val latestPhoto = PhotoOriginExtractor.getLatest()
                val photoDesc = if (latestPhoto == null) {
                    "打开任意商品详情页后自动提取高清原图链接"
                } else {
                    "已捕获 ${latestPhoto.urls.size} 张商品原图，点击右侧查看"
                }
                root.addView(
                    SettingsWidgets.switchRow(
                        act, pad,
                        "商品详情原图提取", photoDesc,
                        true, PrefsStore.getBool(app, State.KEY_PHOTO_ORIGIN, true), true,
                        UiStyle.ActionIcon.IMAGE, { showPhotosDialog(act) },
                        null, null, null
                    ) { v -> PrefsStore.putBool(app, State.KEY_PHOTO_ORIGIN, v) }.row
                )

                root.addView(
                    SettingsWidgets.switchRow(
                        act, pad,
                        "快捷跳转：领淘金币", "直达淘宝官方淘金币页面",
                        false, false, true,
                        UiStyle.ActionIcon.COIN, {
                            try {
                                val it = Intent(
                                    Intent.ACTION_VIEW,
                                    Uri.parse("https://pages-fast.m.taobao.com/wow/z/tmtjb/town/home")
                                )
                                it.setPackage(HostApp.TAOBAO.pkg)
                                act.startActivity(it)
                            } catch (t: Throwable) {
                                Toast.makeText(act, "跳转失败: ${t.message}", Toast.LENGTH_SHORT).show()
                            }
                        },
                        null, null, null, null
                    ).row
                )
            }

            // --- Group 4: 隐私与诊断 ---
            root.addView(SettingsWidgets.gap(act, 10f))
            root.addView(SettingsWidgets.sectionTitle(act, pad, "隐私与诊断"))
            if (host == HostApp.TAOBAO) {
                root.addView(
                    SettingsWidgets.switchRow(
                        act, pad,
                        "拦截 UT 统计上报", "阻断 UTTracker send / sendLog",
                        true, PrefsStore.getBool(app, State.KEY_BLOCK_TRACK, false), true,
                        null, null, null, null, null
                    ) { v -> PrefsStore.putBool(app, State.KEY_BLOCK_TRACK, v) }.row
                )
                root.addView(
                    SettingsWidgets.switchRow(
                        act, pad,
                        "拦截 UTDID 指纹上传", "只阻断上报任务，不影响本地读取",
                        true, PrefsStore.getBool(app, State.KEY_BLOCK_UTDID, false), true,
                        null, null, null, null, null
                    ) { v -> PrefsStore.putBool(app, State.KEY_BLOCK_UTDID, v) }.row
                )
            }

            val healthSummary = healthBadgeText()
            val healthRow = SettingsWidgets.switchRow(
                act, pad,
                "挂载健康度",
                HookState.brokenSummary().ifEmpty { "全部核心挂载点正常" },
                false, false, true,
                null, { showTextDialog(act, "挂载健康度与诊断", State.diagnosticReport(app), true) },
                null, healthSummary, { showTextDialog(act, "挂载健康度与诊断", State.diagnosticReport(app), true) },
                null
            )
            healthRow.badge?.text = emphasizeHealthBadge(healthSummary, tokens)
            root.addView(healthRow.row)

            root.addView(
                SettingsWidgets.switchRow(
                    act, pad,
                    "运行日志", "查看并复制最近 100 条模块日志",
                    false, false, true,
                    UiStyle.ActionIcon.INFO, { showLogsDialog(act) },
                    "查看", null, null, null
                ).row
            )

            val unlocked = PrefsStore.getBool(app, State.KEY_ADVANCED_UNLOCKED, false)
            if (host == HostApp.TAOBAO && unlocked) {
                root.addView(
                    SettingsWidgets.switchRow(
                        act, pad,
                        "MTOP 只读抓包", "悬浮球变为蓝色表示开启（敏感头已脱敏）",
                        true, State.captureEnabled.get(), true,
                        null, null, null, null, null
                    ) { v ->
                        State.captureEnabled.set(v)
                        PrefsStore.putBool(app, State.KEY_CAPTURE_ENABLED, v)
                        FloatingEntry.refreshStyle(act)
                    }.row
                )
                root.addView(
                    SettingsWidgets.switchRow(
                        act, pad,
                        "记录全部接口", "关闭时仅记录开屏 / 弹窗 / 导航 / 详情",
                        true, State.captureAll.get(), true,
                        UiStyle.ActionIcon.DELETE, {
                            State.clearCapture(app)
                            Toast.makeText(act, "已清空抓包文件", Toast.LENGTH_SHORT).show()
                        },
                        null, null, null
                    ) { v ->
                        State.captureAll.set(v)
                        PrefsStore.putBool(app, State.KEY_CAPTURE_ALL, v)
                    }.row
                )
            }

            // --- Group 5: 关于 ---
            root.addView(SettingsWidgets.divider(act, pad))
            root.addView(SettingsWidgets.sectionTitle(act, pad, "关于"))

            val hostVer = hostVersionName(act)
            val verExtra = if (host == HostApp.TAOBAO) {
                if (unlocked) " · 高级诊断已解锁" else "（连点 5 次解锁抓包诊断）"
            } else {
                " · 支持淘宝 / 京东 / 拼多多 / 美团 / 淘宝闪购 / 闲鱼"
            }
            val verSummary = String.format(
                Locale.CHINA,
                "%s %s · PureShop %s (%s)\n热重载 %d 次%s",
                host.labelZh, hostVer, BuildInfo.VERSION_NAME, BuildInfo.BUILD_STAMP,
                State.reloadCount.get(), verExtra
            )
            root.addView(
                SettingsWidgets.switchRow(
                    act, pad,
                    "版本信息", verSummary,
                    false, false, true,
                    null,
                    if (host == HostApp.TAOBAO && !unlocked) Runnable { onVersionTap(act, app, selfRef, scroll) } else null,
                    null, null, null, null
                ).row
            )

            val repoUrl = "https://github.com/hyhylance/PureShop"
            root.addView(
                SettingsWidgets.switchRow(
                    act, pad,
                    "开源地址", "$repoUrl · GPL-3.0",
                    false, false, true,
                    UiStyle.ActionIcon.INFO, {
                        try {
                            val it = Intent(Intent.ACTION_VIEW, Uri.parse(repoUrl))
                            it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            act.startActivity(it)
                        } catch (_: Throwable) {
                            val cm = act.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            if (cm != null) {
                                cm.setPrimaryClip(ClipData.newPlainText("PureShop", repoUrl))
                                Toast.makeText(act, "已复制项目地址", Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    "打开", null, null, null
                ).row
            )

            root.addView(
                SettingsWidgets.switchRow(
                    act, pad,
                    "设计参考", "UI 参考 PureDuPan · 多应用架构参考 MapAdKiller · API 102",
                    false, false, true,
                    null, null, null, null, null, null
                ).row
            )

            root.addView(
                SettingsWidgets.switchRow(
                    act, pad,
                    "重置当前应用设置", "清除 ${host.labelZh} 下的自定义配置并重启",
                    false, false, true,
                    UiStyle.ActionIcon.RESET, { showResetConfirmDialog(act, app, host) },
                    null, null, null, null
                ).row
            )

            // Custom PureDuPan-style header
            val titleView = LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL
                isFocusableInTouchMode = true
                setPadding(pad, pad, pad, (pad * 0.45f).roundToInt())
            }

            val tvTitle = TextView(act).apply {
                text = "模块设置 · ${host.labelZh}"
                textSize = 22f
                letterSpacing = 0.02f
                setTextColor(tokens.textPrimary)
                typeface = Typeface.DEFAULT_BOLD
            }
            titleView.addView(tvTitle)

            val brandTag = TextView(act).apply {
                text = "PureShop · ${host.labelEn} Purification"
                textSize = 11.5f
                letterSpacing = 0.05f
                typeface = Typeface.MONOSPACE
                setTextColor(tokens.textMuted)
                setPadding(0, (2 * d).roundToInt(), 0, 0)
            }
            titleView.addView(brandTag)
            UiStyle.animateBrandTagShimmer(brandTag)

            val dialog = AlertDialog.Builder(act, UiStyle.dialogTheme(act))
                .setCustomTitle(titleView)
                .setView(scroll)
                .setPositiveButton("保存并重启") { _, _ -> restartHost(act) }
                .create()
            selfRef[0] = dialog
            track(dialog)
            dialog.create()
            val w = dialog.window
            if (w != null) {
                clearSelectionOnOutsideTap(w, titleView)
                SettingsWidgets.applyCardStyle(w, d, false)
            }
            dialog.show()
            SettingsWidgets.addFooterHint(dialog, d, "设置自动保存，部分功能需重启${host.labelZh}生效")
            if (w != null) UiStyle.animateDialogEntry(w.decorView, d)
            if (initialScrollY > 0) {
                main.post { scroll.scrollTo(0, initialScrollY) }
            }
        } catch (t: Throwable) {
            State.log("showMain err: $t")
        }
    }

    private fun onVersionTap(act: Activity, app: Context, mainRef: Array<AlertDialog?>, scroll: ScrollView) {
        versionTaps++
        if (versionTaps < UNLOCK_TAPS) return
        versionTaps = 0
        showUnlockConfirmDialog(act) {
            PrefsStore.putBool(app, State.KEY_ADVANCED_UNLOCKED, true)
            val sy = scroll.scrollY
            mainRef[0]?.dismiss()
            main.postDelayed({ showMain(act, sy) }, 90)
            Toast.makeText(act, "已解锁 MTOP 只读抓包诊断", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showUnlockConfirmDialog(act: Activity, onConfirmed: Runnable) {
        val d = act.resources.displayMetrics.density
        val tokens = UiStyle.tokens(act)
        val body = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((20 * d).roundToInt(), (8 * d).roundToInt(), (20 * d).roundToInt(), (4 * d).roundToInt())
        }

        val warnBox = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            val wp = (12 * d).roundToInt()
            setPadding(wp, wp, wp, wp)
            background = GradientDrawable().apply {
                cornerRadius = 12f * d
                setColor(UiStyle.withAlpha(tokens.danger, 24))
            }
        }

        val wt = TextView(act).apply {
            text = "高级诊断功能"
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(if (tokens.night) tokens.danger else 0xFFB8323A.toInt())
        }
        warnBox.addView(wt)

        val wm = TextView(act).apply {
            text = "即将解锁 MTOP 与 WindVane 只读抓包开关。抓包内容保存在宿主私有目录，敏感请求头会自动脱敏，且仅用于界面调试。"
            textSize = 14f
            setTextColor(tokens.textPrimary)
            setLineSpacing(0f, 1.25f)
            setPadding(0, (6 * d).roundToInt(), 0, 0)
        }
        warnBox.addView(wm)
        body.addView(warnBox)

        var left = 3
        val dlg = AlertDialog.Builder(act, UiStyle.dialogTheme(act))
            .setTitle("确认解锁")
            .setView(body)
            .setPositiveButton("确定 (${left}s)", null)
            .setNegativeButton("取消", null)
            .create()
        track(dlg)
        dlg.setOnShowListener {
            val pos = dlg.getButton(AlertDialog.BUTTON_POSITIVE)
            pos.isEnabled = false
            val tick = object : Runnable {
                override fun run() {
                    if (!dlg.isShowing) return
                    left--
                    if (left > 0) {
                        pos.text = "确定 (${left}s)"
                        main.postDelayed(this, 1000)
                    } else {
                        pos.text = "解锁"
                        pos.isEnabled = true
                    }
                }
            }
            main.postDelayed(tick, 1000)
            dlg.setOnDismissListener { main.removeCallbacks(tick) }
            pos.setOnClickListener {
                if (left <= 0) {
                    dlg.dismiss()
                    onConfirmed.run()
                }
            }
        }
        SettingsWidgets.showSubDialog(dlg, d, true)
    }

    private fun showHomeFeedDialog(act: Activity, app: Context, host: HostApp) {
        val d = act.resources.displayMetrics.density
        val pad = (18 * d).roundToInt()
        val body = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, (4 * d).roundToInt(), pad, (6 * d).roundToInt())
        }

        body.addView(
            SettingsWidgets.switchRow(
                act, pad,
                "启用${host.labelZh}首页信息流净化", "总开关：关闭时下方所有分项均不生效",
                true, PrefsStore.getBool(app, State.KEY_HIDE_HOME_FEED, false), true,
                null, null, null, null, null
            ) { v -> PrefsStore.putBool(app, State.KEY_HIDE_HOME_FEED, v) }.row
        )
        body.addView(SettingsWidgets.divider(act, pad))
        body.addView(SettingsWidgets.sectionTitle(act, pad, "${host.labelZh}首页信息流分项"))

        fun addItem(title: String, desc: String, key: String, defaultVal: Boolean) {
            body.addView(
                SettingsWidgets.switchRow(
                    act, pad,
                    title, desc,
                    true, PrefsStore.getBool(app, key, defaultVal), true,
                    null, null, null, null, null
                ) { v -> PrefsStore.putBool(app, key, v) }.row
            )
        }

        when (host) {
            HostApp.TAOBAO -> {
                addItem("猜你喜欢商品瀑布流", "隐藏首页下方双列商品推荐瀑布流", State.KEY_HOME_FEED_GOODS, true)
                addItem("淘宝直播 / 逛逛短视频", "隐藏信息流中的淘宝直播、逛逛与短视频卡片", State.KEY_HOME_FEED_LIVE, true)
                addItem("信息流广告 / 推广卡片", "隐藏信息流中的商业广告与品牌推广卡片", State.KEY_HOME_FEED_AD, true)
                addItem("百亿补贴 / 秒杀等营销楼层", "可选：隐藏首页中部百亿补贴、淘宝秒杀等大促活动楼层", State.KEY_HOME_FEED_PROMO, false)
            }
            HostApp.JD -> {
                addItem("双列商品推荐瀑布流", "隐藏首页下方「为你推荐」双列商品卡片", State.KEY_HOME_FEED_GOODS, true)
                addItem("京东直播 / 短视频卡片", "隐藏瀑布流中的直播与短视频推荐卡片", State.KEY_HOME_FEED_LIVE, true)
                addItem("大促横幅 / 超级秒杀楼层", "可选：隐藏首页中部购物季横幅、超级秒杀与惊喜红包卡片", State.KEY_HOME_FEED_PROMO, false)
                addItem("底部「加载中」与防空滑", "隐藏底部加载中 Footer，隐藏商品流后禁止继续上划空滑", State.KEY_HOME_FEED_FOOTER, true)
            }
            HostApp.PDD -> {
                addItem("双列商品推荐瀑布流", "隐藏首页双列商品推荐卡片", State.KEY_HOME_FEED_GOODS, true)
                addItem("多多视频 / 直播卡片", "隐藏信息流中的多多直播与短视频卡片", State.KEY_HOME_FEED_LIVE, true)
                addItem("广告 / 推广卡片", "隐藏带广告、推广标识的推荐卡片", State.KEY_HOME_FEED_AD, true)
                addItem("百亿补贴 / 万人团营销横幅", "可选：隐藏首页中部百亿补贴、限时秒杀等活动横幅", State.KEY_HOME_FEED_PROMO, false)
            }
            HostApp.MEITUAN -> {
                addItem("附近商家 / 团购推荐流", "隐藏首页底部「猜你喜欢」商家、外卖与团购推荐瀑布流", State.KEY_HOME_FEED_GOODS, true)
                addItem("直播 / 短视频卡片", "保留商家流时，单独隐藏其中的直播与短视频卡片", State.KEY_HOME_FEED_LIVE, true)
                addItem("广告 / 推广卡片", "保留商家流时，单独隐藏带广告与推广标识的卡片", State.KEY_HOME_FEED_AD, true)
            }
            HostApp.ELE -> {
                addItem("附近外卖 / 商家推荐流", "隐藏首页下方的外卖商家与商品推荐列表", State.KEY_HOME_FEED_GOODS, true)
                addItem("大促横幅 / 活动楼层", "可选：隐藏首页中的大促活动与营销横幅模块", State.KEY_HOME_FEED_PROMO, false)
                addItem("推广 / 广告卡片", "隐藏首页接口中的广告与赞助推广模块", State.KEY_HOME_FEED_AD, true)
            }
            HostApp.IDLEFISH -> {
                addItem("首页闲置商品瀑布流", "隐藏「推荐 / 关注 / 新发」下方的双列闲置商品瀑布流", State.KEY_HOME_FEED_GOODS, true)
                addItem("底部「推荐结果不满意」提示条", "可选：隐藏首页底部的个性化推荐引导横条", State.KEY_HOME_FEED_PROMO, false)
                addItem("推广 / 广告卡片", "保留闲置商品流时，单独隐藏带广告与推广标识的卡片", State.KEY_HOME_FEED_AD, true)
            }
            HostApp.UNKNOWN -> {
                addItem("商品推荐瀑布流", "隐藏首页商品推荐信息流", State.KEY_HOME_FEED_GOODS, true)
            }
        }

        val dlg = AlertDialog.Builder(act, UiStyle.dialogTheme(act))
            .setTitle("${host.labelZh}首页信息流配置")
            .setView(body)
            .setPositiveButton("完成", null)
            .create()
        track(dlg)
        SettingsWidgets.showSubDialog(dlg, d, true)
    }

    private fun showPopBlockDialog(act: Activity, app: Context, host: HostApp) {
        val d = act.resources.displayMetrics.density
        val pad = (18 * d).roundToInt()
        val body = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, (4 * d).roundToInt(), pad, (6 * d).roundToInt())
        }

        val rows = ArrayList<View>()
        val swTitle = if (host == HostApp.TAOBAO) "按关键词拦截 PopLayer" else "启用弹窗拦截"
        val swDesc = if (host == HostApp.TAOBAO) {
            "仅拦截匹配关键词的弹窗，避免误伤正常功能"
        } else {
            "关键词留空时拦截全部活动弹窗，填写后按关键词匹配"
        }
        val swRow = SettingsWidgets.switchRow(
            act, pad,
            swTitle, swDesc,
            true, PrefsStore.getBool(app, State.KEY_POP_BLOCK_ENABLED, false), true,
            null, null, null, null, null
        ) { v -> PrefsStore.putBool(app, State.KEY_POP_BLOCK_ENABLED, v) }.row
        body.addView(swRow)
        rows.add(swRow)

        body.addView(SettingsWidgets.divider(act, pad))
        body.addView(SettingsWidgets.sectionTitle(act, pad, "拦截关键词（逗号或换行分隔）"))

        val tokens = UiStyle.tokens(act)
        val et = EditText(act).apply {
            hint = "例如：promo,vip_pop"
            setText(PrefsStore.getString(app, State.KEY_POP_KEYWORDS, ""))
            setTextColor(tokens.textPrimary)
            setHintTextColor(tokens.textMuted)
            minLines = 3
            textSize = 13.5f
            background = GradientDrawable().apply {
                cornerRadius = 10f * d
                setColor(tokens.inputFill)
                setStroke(max(1, d.roundToInt()), tokens.inputStroke)
            }
            val ep = (12 * d).roundToInt()
            setPadding(ep, ep, ep, ep)
        }
        body.addView(et)
        rows.add(et)

        val recent = if (host == HostApp.TAOBAO) PopLayerGuard.recentPopups() else PopupLog.recent()
        val recRow = SettingsWidgets.switchRow(
            act, pad,
            "最近触发记录", "共 ${recent.size} 条弹窗记录",
            false, false, true,
            UiStyle.ActionIcon.INFO, {
                val list = if (host == HostApp.TAOBAO) PopLayerGuard.recentPopups() else PopupLog.recent()
                val sb = StringBuilder()
                for (i in list.indices) {
                    sb.append(i + 1).append(". ").append(list[i]).append("\n\n")
                }
                showTextDialog(act, "最近触发的弹窗", if (sb.isEmpty()) "（暂无记录）" else sb.toString(), true)
            },
            "查看", null, null, null
        ).row
        body.addView(recRow)
        rows.add(recRow)

        val dlg = AlertDialog.Builder(act, UiStyle.dialogTheme(act))
            .setTitle("弹窗屏蔽")
            .setView(SettingsWidgets.scrollWrap(act, body))
            .setPositiveButton("保存") { _, _ ->
                PrefsStore.putString(app, State.KEY_POP_KEYWORDS, et.text.toString().trim())
                Toast.makeText(act, "已保存弹窗关键词", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("取消", null)
            .create()
        track(dlg)
        SettingsWidgets.showSubDialog(dlg, d, true)
        UiStyle.animateListItemsStagger(rows, d)
    }

    private fun showMyTaobaoDialog(act: Activity, app: Context) {
        val d = act.resources.displayMetrics.density
        val pad = (18 * d).roundToInt()
        val body = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, 0, pad, (14 * d).roundToInt())
        }

        val rows = ArrayList<View>()
        val r1 = SettingsWidgets.switchRow(
            act, pad,
            "隐藏「推荐」", "移除我的淘宝底部推荐信息流（feeds）",
            true, PrefsStore.getBool(app, State.KEY_HIDE_MTB_RECOMMEND, true), true,
            null, null, null, null, null
        ) { v -> PrefsStore.putBool(app, State.KEY_HIDE_MTB_RECOMMEND, v) }.row
        val r2 = SettingsWidgets.switchRow(
            act, pad,
            "隐藏「社区广场」", "移除我的淘宝底部社区广场（xProject）",
            true, PrefsStore.getBool(app, State.KEY_HIDE_MTB_COMMUNITY, true), true,
            null, null, null, null, null
        ) { v -> PrefsStore.putBool(app, State.KEY_HIDE_MTB_COMMUNITY, v) }.row
        body.addView(r1)
        body.addView(r2)
        rows.add(r1)
        rows.add(r2)

        val dlg = AlertDialog.Builder(act, UiStyle.dialogTheme(act))
            .setTitle("我的淘宝定制")
            .setView(body)
            .setPositiveButton("完成", null)
            .create()
        track(dlg)
        SettingsWidgets.showSubDialog(dlg, d, true)
        UiStyle.animateListItemsStagger(rows, d)
    }

    private fun showJdMineDialog(act: Activity, app: Context) {
        val d = act.resources.displayMetrics.density
        val pad = (18 * d).roundToInt()
        val body = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, 0, pad, (14 * d).roundToInt())
        }

        val rows = ArrayList<View>()
        val r1 = SettingsWidgets.switchRow(
            act, pad,
            "隐藏「推荐」", "移除我的京东底部「推荐」标签页",
            true, PrefsStore.getBool(app, State.KEY_HIDE_JD_MINE_RECOMMEND, true), true,
            null, null, null, null, null
        ) { v -> PrefsStore.putBool(app, State.KEY_HIDE_JD_MINE_RECOMMEND, v) }.row
        val r2 = SettingsWidgets.switchRow(
            act, pad,
            "隐藏「潮流好货」", "移除我的京东底部「潮流好货」标签页",
            true, PrefsStore.getBool(app, State.KEY_HIDE_JD_MINE_TREND, true), true,
            null, null, null, null, null
        ) { v -> PrefsStore.putBool(app, State.KEY_HIDE_JD_MINE_TREND, v) }.row
        val r3 = SettingsWidgets.switchRow(
            act, pad,
            "隐藏「点评」", "移除我的京东底部「点评」标签页",
            true, PrefsStore.getBool(app, State.KEY_HIDE_JD_MINE_REVIEW, true), true,
            null, null, null, null, null
        ) { v -> PrefsStore.putBool(app, State.KEY_HIDE_JD_MINE_REVIEW, v) }.row
        body.addView(r1)
        body.addView(r2)
        body.addView(r3)
        rows.add(r1)
        rows.add(r2)
        rows.add(r3)

        val dlg = AlertDialog.Builder(act, UiStyle.dialogTheme(act))
            .setTitle("我的京东净化")
            .setView(body)
            .setPositiveButton("完成", null)
            .create()
        track(dlg)
        SettingsWidgets.showSubDialog(dlg, d, true)
        UiStyle.animateListItemsStagger(rows, d)
    }

    private fun showPddMineDialog(act: Activity, app: Context) {
        val d = act.resources.displayMetrics.density
        val pad = (18 * d).roundToInt()
        val body = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, 0, pad, (14 * d).roundToInt())
        }

        val rows = ArrayList<View>()
        val r1 = SettingsWidgets.switchRow(
            act, pad,
            "隐藏底部商品推荐", "移除个人中心下方 ScrollSpeedOptProductListView 商品流",
            true, PrefsStore.getBool(app, State.KEY_HIDE_PDD_MINE_RECOMMEND, true), true,
            null, null, null, null, null
        ) { v -> PrefsStore.putBool(app, State.KEY_HIDE_PDD_MINE_RECOMMEND, v) }.row
        val r2 = SettingsWidgets.switchRow(
            act, pad,
            "隐藏广告横幅", "移除个人中心中部「广告图」活动条",
            true, PrefsStore.getBool(app, State.KEY_HIDE_PDD_MINE_BANNER, true), true,
            null, null, null, null, null
        ) { v -> PrefsStore.putBool(app, State.KEY_HIDE_PDD_MINE_BANNER, v) }.row
        body.addView(r1)
        body.addView(r2)
        rows.add(r1)
        rows.add(r2)

        val dlg = AlertDialog.Builder(act, UiStyle.dialogTheme(act))
            .setTitle("个人中心净化")
            .setView(body)
            .setPositiveButton("完成", null)
            .create()
        track(dlg)
        SettingsWidgets.showSubDialog(dlg, d, true)
        UiStyle.animateListItemsStagger(rows, d)
    }

    private fun showHomeBackDialog(act: Activity, app: Context) {
        val d = act.resources.displayMetrics.density
        val pad = (18 * d).roundToInt()
        val body = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, 0, pad, (14 * d).roundToInt())
        }

        val rows = ArrayList<View>()
        val r1 = SettingsWidgets.switchRow(
            act, pad,
            "关闭自动返回刷新", "从商品 / 搜索 / 外链返回首页时不自动刷新信息流",
            true, PrefsStore.getBool(app, State.KEY_BLOCK_BACK_REFRESH, true), true,
            null, null, null, null, null
        ) { v -> PrefsStore.putBool(app, State.KEY_BLOCK_BACK_REFRESH, v) }.row
        val r2 = SettingsWidgets.switchRow(
            act, pad,
            "返回确认弹窗", "首次返回弹「刷新 / 取消」，再次返回退出淘宝",
            true, PrefsStore.getBool(app, State.KEY_HOME_BACK_DIALOG, true), true,
            null, null, null, null, null
        ) { v -> PrefsStore.putBool(app, State.KEY_HOME_BACK_DIALOG, v) }.row
        body.addView(r1)
        body.addView(r2)
        rows.add(r1)
        rows.add(r2)

        val dlg = AlertDialog.Builder(act, UiStyle.dialogTheme(act))
            .setTitle("首页返回交互")
            .setView(body)
            .setPositiveButton("完成", null)
            .create()
        track(dlg)
        SettingsWidgets.showSubDialog(dlg, d, true)
        UiStyle.animateListItemsStagger(rows, d)
    }

    @JvmStatic
    fun showBottomBarDialog(act: Activity, app: Context) {
        val d = act.resources.displayMetrics.density
        val pad = (18 * d).roundToInt()
        val tabAdapter = State.tabBarAdapter

        val body = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, 0, pad, (14 * d).roundToInt())
        }

        val scroll = SettingsWidgets.scrollWrap(act, body)
        val dlgRef = arrayOfNulls<AlertDialog>(1)
        val style = arrayOf(FloatingBarStyle.read(app))
        val previewRef = arrayOfNulls<FloatingBarPreview>(1)
        val sliders = ArrayList<SettingsWidgets.SliderHandle>()
        val sliderSpecs = ArrayList<FloatingBarStyle.Slider>()
        val toggles = ArrayList<SettingsWidgets.SwitchRowHandle>()
        val toggleSpecs = ArrayList<FloatingBarStyle.Toggle>()
        val initialFbOn = PrefsStore.getBool(app, State.KEY_FLOATING_BAR_ENABLED, false)

        run {
            val controlsBox = LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL
            }
            val preview = FloatingBarPreview(act, style[0])
            previewRef[0] = preview

            val masterRow = SettingsWidgets.switchRow(
                act, pad,
                "悬浮液态玻璃底栏",
                if (Build.VERSION.SDK_INT >= 33) {
                    "拖动选中胶囊即可切换标签，支持折射/模糊/重力高光"
                } else {
                    "拖动选中胶囊即可切换标签（Android 13+ 支持完整液态玻璃）"
                },
                true, initialFbOn, true,
                null, null, null, null, null
            ) { v ->
                PrefsStore.putBool(app, State.KEY_FLOATING_BAR_ENABLED, v)
                controlsBox.visibility = if (v) View.VISIBLE else View.GONE
                if (v) preview.updateViewport()
                dlgRef[0]?.getButton(AlertDialog.BUTTON_NEUTRAL)?.visibility = if (v) View.VISIBLE else View.GONE
            }
            body.addView(masterRow.row)

            controlsBox.addView(preview)

            val pLayout = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
            addSlider(act, app, pad, pLayout, FloatingBarStyle.Slider.WIDTH, "底栏宽度", style, preview, sliders, sliderSpecs)
            addSlider(act, app, pad, pLayout, FloatingBarStyle.Slider.HEIGHT, "底栏高度", style, preview, sliders, sliderSpecs)
            addSlider(act, app, pad, pLayout, FloatingBarStyle.Slider.GAP, "底部间距", style, preview, sliders, sliderSpecs)
            addSlider(act, app, pad, pLayout, FloatingBarStyle.Slider.CAPSULE, "胶囊大小", style, preview, sliders, sliderSpecs)

            val pGlass = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
            if (Build.VERSION.SDK_INT >= 33) {
                addSlider(act, app, pad, pGlass, FloatingBarStyle.Slider.BLUR, "模糊强度", style, preview, sliders, sliderSpecs)
                addSlider(act, app, pad, pGlass, FloatingBarStyle.Slider.REFRACTION, "折射强度", style, preview, sliders, sliderSpecs)
            }
            addSlider(act, app, pad, pGlass, FloatingBarStyle.Slider.TINT, "底色浓度", style, preview, sliders, sliderSpecs)
            if (Build.VERSION.SDK_INT >= 33) {
                addSlider(act, app, pad, pGlass, FloatingBarStyle.Slider.HIGHLIGHT, "高光强度", style, preview, sliders, sliderSpecs)
                addSlider(act, app, pad, pGlass, FloatingBarStyle.Slider.SHADOW, "阴影强度", style, preview, sliders, sliderSpecs)
                addToggle(act, app, pad, pGlass, FloatingBarStyle.Toggle.TILT, "重力感应高光", style, preview, toggles, toggleSpecs)
            }

            val pMotion = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
            addSlider(act, app, pad, pMotion, FloatingBarStyle.Slider.SPEED, "切换速度", style, preview, sliders, sliderSpecs)
            addSlider(act, app, pad, pMotion, FloatingBarStyle.Slider.DRAG, "拖动手感", style, preview, sliders, sliderSpecs)
            addToggle(act, app, pad, pMotion, FloatingBarStyle.Toggle.PRESS, "按压缩放", style, preview, toggles, toggleSpecs)
            addToggle(act, app, pad, pMotion, FloatingBarStyle.Toggle.HAPTICS, "触感震动", style, preview, toggles, toggleSpecs)

            controlsBox.addView(
                SettingsWidgets.highlightSelectorRow(
                    act, pad,
                    listOf(
                        SettingsWidgets.SelectorOption("布局", pLayout),
                        SettingsWidgets.SelectorOption("玻璃", pGlass),
                        SettingsWidgets.SelectorOption("动效", pMotion)
                    ),
                    pLayout
                ) { active ->
                    pLayout.visibility = if (active === pLayout) View.VISIBLE else View.GONE
                    pGlass.visibility = if (active === pGlass) View.VISIBLE else View.GONE
                    pMotion.visibility = if (active === pMotion) View.VISIBLE else View.GONE
                }
            )
            pGlass.visibility = View.GONE
            pMotion.visibility = View.GONE
            controlsBox.addView(pLayout)
            controlsBox.addView(pGlass)
            controlsBox.addView(pMotion)
            controlsBox.visibility = if (initialFbOn) View.VISIBLE else View.GONE
            body.addView(controlsBox)
            body.addView(SettingsWidgets.divider(act, pad))
        }

        // Badge section
        body.addView(SettingsWidgets.sectionTitle(act, pad, "标签与角标"))
        body.addView(
            SettingsWidgets.switchRow(
                act, pad,
                "隐藏底栏红点与气泡角标", "移除消息数等底栏提醒角标",
                true, PrefsStore.getBool(app, State.KEY_HIDE_TAB_BADGE, false), true,
                null, null, null, null, null
            ) { v -> PrefsStore.putBool(app, State.KEY_HIDE_TAB_BADGE, v) }.row
        )

        // Discovered tabs 2-column grid
        val tabs = tabAdapter.discoveredTabs()
        if (tabs.isNotEmpty()) {
            body.addView(SettingsWidgets.divider(act, pad))
            body.addView(SettingsWidgets.sectionTitle(act, pad, "隐藏底栏标签"))
            val cols = if (act.resources.configuration.screenWidthDp >= 340
                && act.resources.configuration.fontScale <= 1.15f
            ) 2 else 1
            var gridRow: LinearLayout? = null
            for (i in tabs.indices) {
                val t = tabs[i]
                val prot = tabAdapter.isProtected(t)
                val hRef = arrayOfNulls<SettingsWidgets.SwitchRowHandle>(1)
                hRef[0] = SettingsWidgets.switchRow(
                    act, pad,
                    t, if (prot) "核心保护" else null,
                    true, !prot && tabAdapter.isHidden(t), !prot,
                    null, null, null, null, null
                ) { hide ->
                    if (hide && countVisibleTabs(tabAdapter, tabs) <= 1 && !tabAdapter.isHidden(t)) {
                        hRef[0]?.setCheckedSilent(false)
                        Toast.makeText(act, "请至少保留一个底栏标签", Toast.LENGTH_SHORT).show()
                        return@switchRow
                    }
                    tabAdapter.setHidden(t, hide)
                }
                val rowView = hRef[0]!!.row
                if (cols == 2) {
                    if (i % 2 == 0) {
                        gridRow = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
                        body.addView(gridRow)
                    }
                    val cellLp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                        if (i % 2 == 1) leftMargin = (14 * d).roundToInt()
                    }
                    gridRow?.addView(rowView, cellLp)
                } else {
                    body.addView(rowView)
                }
            }
        } else {
            body.addView(SettingsWidgets.divider(act, pad))
            val tokens = UiStyle.tokens(act)
            val tip = TextView(act).apply {
                text = "返回首页浏览一次底栏后，此处将自动列出可隐藏标签。"
                textSize = 12.5f
                setTextColor(tokens.textMuted)
                setPadding(0, (8 * d).roundToInt(), 0, (4 * d).roundToInt())
            }
            body.addView(tip)
        }

        previewRef[0]?.let { pv ->
            scroll.setOnScrollChangeListener { _, _, _, _, _ -> pv.updateViewport() }
        }

        val dlg = AlertDialog.Builder(act, UiStyle.dialogTheme(act))
            .setTitle("底栏定制")
            .setView(scroll)
            .setNeutralButton("重置外观", null)
            .setPositiveButton("完成", null)
            .create()
        dlgRef[0] = dlg
        track(dlg)
        dlg.setOnDismissListener {
            for (sh in sliders) sh.flush()
            previewRef[0]?.close()
        }
        SettingsWidgets.showSubDialog(dlg, d, true)
        val nb = dlg.getButton(AlertDialog.BUTTON_NEUTRAL)
        if (nb != null) {
            nb.visibility = if (initialFbOn) View.VISIBLE else View.GONE
            nb.setOnClickListener {
                FloatingBarStyle.resetPrefs(app)
                style[0] = FloatingBarStyle.defaults()
                for (i in sliders.indices) {
                    sliders[i].setValue(sliderSpecs[i].initial)
                }
                for (i in toggles.indices) {
                    toggles[i].setCheckedSilent(toggleSpecs[i].initial)
                }
                previewRef[0]?.update(style[0])
                Toast.makeText(act, "已恢复默认液态玻璃参数", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun countVisibleTabs(adapter: TabBarAdapter, tabs: List<String>): Int =
        tabs.count { !adapter.isHidden(it) }

    private fun addSlider(
        act: Activity,
        app: Context,
        pad: Int,
        parent: LinearLayout,
        spec: FloatingBarStyle.Slider,
        label: String,
        styleRef: Array<FloatingBarStyle>,
        preview: FloatingBarPreview,
        outHandles: MutableList<SettingsWidgets.SliderHandle>,
        outSpecs: MutableList<FloatingBarStyle.Slider>
    ) {
        val h = SettingsWidgets.sliderRow(
            act, pad, label, spec.min, spec.max, styleRef[0].get(spec)
        ) { v -> "$v${spec.unit}" }
        h.setPreview { v ->
            styleRef[0] = styleRef[0].withSlider(spec, v)
            preview.update(styleRef[0])
        }
        h.setOnCommit { v -> PrefsStore.putInt(app, spec.key, v) }
        parent.addView(h.row)
        outHandles.add(h)
        outSpecs.add(spec)
    }

    private fun addToggle(
        act: Activity,
        app: Context,
        pad: Int,
        parent: LinearLayout,
        spec: FloatingBarStyle.Toggle,
        label: String,
        styleRef: Array<FloatingBarStyle>,
        preview: FloatingBarPreview,
        outHandles: MutableList<SettingsWidgets.SwitchRowHandle>,
        outSpecs: MutableList<FloatingBarStyle.Toggle>
    ) {
        val h = SettingsWidgets.switchRow(
            act, pad,
            label, null, true, styleRef[0].get(spec), true,
            null, null, null, null, null
        ) { v ->
            styleRef[0] = styleRef[0].withToggle(spec, v)
            PrefsStore.putBool(app, spec.key, v)
            preview.update(styleRef[0])
        }
        parent.addView(h.row)
        outHandles.add(h)
        outSpecs.add(spec)
    }

    private fun showPhotosDialog(act: Activity) {
        val latest = PhotoOriginExtractor.getLatest()
        if (latest == null || latest.urls.isEmpty()) {
            Toast.makeText(act, "请先打开任意商品详情页", Toast.LENGTH_SHORT).show()
            return
        }
        val sb = StringBuilder()
        sb.append("商品 ID: ").append(latest.itemId).append('\n')
        for (i in latest.urls.indices) {
            sb.append(i + 1).append(". ").append(latest.urls[i]).append('\n')
        }
        showTextDialog(act, "商品原图链接 (${latest.urls.size} 张)", sb.toString(), true)
    }

    private fun showLogsDialog(act: Activity) {
        val lines = State.recentLogs()
        val sb = StringBuilder()
        val start = max(0, lines.size - 100)
        for (i in start until lines.size) sb.append(lines[i]).append('\n')
        showTextDialog(act, "PureShop 运行日志", if (sb.isEmpty()) "（暂无日志）" else sb.toString(), true)
    }

    private fun showResetConfirmDialog(act: Activity, app: Context, host: HostApp) {
        val d = act.resources.displayMetrics.density
        val dlg = AlertDialog.Builder(act, UiStyle.dialogTheme(act))
            .setTitle("重置模块设置")
            .setMessage("确定要清空 ${host.labelZh} 中的全部 PureShop 自定义配置并重启吗？")
            .setPositiveButton("重置并重启") { _, _ ->
                PrefsStore.clearAll(app)
                State.captureEnabled.set(false)
                State.captureAll.set(false)
                restartHost(act)
            }
            .setNegativeButton("取消", null)
            .create()
        track(dlg)
        SettingsWidgets.showSubDialog(dlg, d, true)
    }

    @JvmStatic
    fun showTextDialog(act: Activity, title: String, content: String, copyBtn: Boolean) {
        val d = act.resources.displayMetrics.density
        val tokens = UiStyle.tokens(act)
        val tv = TextView(act).apply {
            textSize = 11.5f
            typeface = Typeface.MONOSPACE
            setTextColor(tokens.textPrimary)
            setTextIsSelectable(true)
            setLineSpacing(2f * d, 1f)
            setPadding((18 * d).roundToInt(), (10 * d).roundToInt(), (18 * d).roundToInt(), (10 * d).roundToInt())
            text = content
        }
        val b = AlertDialog.Builder(act, UiStyle.dialogTheme(act))
            .setTitle(title)
            .setView(SettingsWidgets.scrollWrap(act, tv))
            .setPositiveButton("关闭", null)
        if (copyBtn) {
            b.setNeutralButton("复制") { _, _ ->
                try {
                    val cm = act.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    cm?.setPrimaryClip(ClipData.newPlainText(title, content))
                    Toast.makeText(act, "已复制到剪贴板", Toast.LENGTH_SHORT).show()
                } catch (_: Throwable) {}
            }
        }
        val dlg = b.create()
        track(dlg)
        SettingsWidgets.showSubDialog(dlg, d, true)
    }

    private fun clearSelectionOnOutsideTap(window: Window, focusTarget: View) {
        val orig = window.callback ?: return
        window.callback = object : Window.Callback by orig {
            override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
                if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
                    val f = window.currentFocus
                    if (f is TextView && f.isTextSelectable) {
                        val r = Rect()
                        f.getGlobalVisibleRect(r)
                        if (!r.contains(ev.x.toInt(), ev.y.toInt())) {
                            focusTarget.requestFocus()
                            val tx = f.text
                            if (tx is Spannable) Selection.removeSelection(tx)
                        }
                    }
                }
                return orig.dispatchTouchEvent(ev)
            }
        }
    }

    private fun healthBadgeText(): String {
        var ok = 0
        var total = 0
        for (f in HookState.all()) {
            ok += f.installed.size
            total += f.installed.size + f.failed.size
        }
        return "$ok / $total"
    }

    private fun emphasizeHealthBadge(text: String, tokens: UiStyle.Tokens): CharSequence {
        val slash = text.indexOf('/')
        if (slash <= 0) return text
        val ss = SpannableString(text)
        val color = if (HookState.brokenSummary().isEmpty()) tokens.success else tokens.danger
        ss.setSpan(ForegroundColorSpan(color), 0, slash, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        return ss
    }

    private fun hostVersionName(ctx: Context): String {
        return try {
            ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "未知"
        } catch (_: Throwable) {
            "未知"
        }
    }

    @JvmStatic
    fun restartHost(act: Activity) {
        try {
            val launch = act.packageManager.getLaunchIntentForPackage(act.packageName)
            if (launch != null) {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                act.startActivity(launch)
            }
            act.finishAffinity()
        } catch (_: Throwable) {}
        main.postDelayed({ Process.killProcess(Process.myPid()) }, 150)
    }
}
