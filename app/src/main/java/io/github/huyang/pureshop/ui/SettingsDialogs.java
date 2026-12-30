package io.github.huyang.pureshop.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.text.Selection;
import android.text.Spannable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import io.github.huyang.pureshop.core.BuildInfo;
import io.github.huyang.pureshop.core.FloatingEntry;
import io.github.huyang.pureshop.core.HookState;
import io.github.huyang.pureshop.core.HostApp;
import io.github.huyang.pureshop.core.PopupLog;
import io.github.huyang.pureshop.core.PrefsStore;
import io.github.huyang.pureshop.core.State;
import io.github.huyang.pureshop.core.TabBarAdapter;
import io.github.huyang.pureshop.host.taobao.PhotoOriginExtractor;
import io.github.huyang.pureshop.host.taobao.PopLayerGuard;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * PureDuPan-style host-aware two-level Settings UI for PureShop (Taobao / JD / PDD):
 * - Dynamically renders purification & cleaner sections for the active shopping app.
 * - Preserves full Liquid Glass dialog backdrop, floating pill styling, and Taobao floating
 *   liquid-glass bottom bar live preview.
 */
public final class SettingsDialogs {
    private static final int UNLOCK_TAPS = 5;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static int versionTaps = 0;
    private static final List<WeakReference<AlertDialog>> OPEN_DIALOGS = new ArrayList<>();

    private SettingsDialogs() {}

    public static void disposeForReload() {
        MAIN.removeCallbacksAndMessages(null);
        SettingsDialogShade.disposeForReload();
        UiStyle.cancelAnimations();
        for (WeakReference<AlertDialog> ref : new ArrayList<>(OPEN_DIALOGS)) {
            AlertDialog d = ref.get();
            if (d != null && d.isShowing()) {
                try { d.dismiss(); } catch (Throwable ignored) {}
            }
        }
        OPEN_DIALOGS.clear();
    }

    private static void track(AlertDialog d) {
        OPEN_DIALOGS.add(new WeakReference<>(d));
    }

    public static void showMain(Activity act) {
        showMain(act, 0);
    }

    public static void showMain(Activity act, int initialScrollY) {
        if (act == null || act.isFinishing()) return;
        try {
            Context app = State.appContext != null ? State.appContext : act.getApplicationContext();
            HostApp host = State.currentHost;
            float d = act.getResources().getDisplayMetrics().density;
            int pad = Math.round(20 * d);
            UiStyle.Tokens tokens = UiStyle.tokens(act);

            LinearLayout root = new LinearLayout(act);
            root.setOrientation(LinearLayout.VERTICAL);
            root.setPadding(pad, Math.round(pad * 0.35f), pad, Math.round(pad * 0.5f));

            final AlertDialog[] selfRef = new AlertDialog[1];
            final ScrollView scroll = SettingsWidgets.scrollWrap(act, root);

            // --- Group 1: 内容拦截 ---
            root.addView(SettingsWidgets.sectionTitle(act, pad, "内容拦截"));
            String splashDesc = host == HostApp.TAOBAO
                ? "屏蔽冷启动 TopShowBootImage 广告与下载"
                : host == HostApp.JD
                    ? "跳过 JD ADActivity / BaseSplashView 开屏广告"
                    : host == HostApp.MEITUAN
                        ? "拦截美团 MTSplashAd 开屏广告展示"
                        : host == HostApp.ELE
                            ? "屏蔽淘宝闪购开屏视图与 bootup 广告接口"
                            : "将 SplashConfig 展示次数置零以跳过开屏";
            root.addView(SettingsWidgets.switchRow(act, pad,
                "跳过开屏广告", splashDesc,
                true, PrefsStore.getBool(app, State.KEY_SKIP_SPLASH, true), true,
                null, null, null, null, null,
                v -> PrefsStore.putBool(app, State.KEY_SKIP_SPLASH, v)).row);

            if (host == HostApp.TAOBAO || host == HostApp.JD) {
                String upDesc = host == HostApp.TAOBAO
                    ? "仅屏蔽后台检测弹窗，保留强制与手动更新"
                    : "屏蔽灰度更新弹窗、升级浮层与设置页红点";
                root.addView(SettingsWidgets.switchRow(act, pad,
                    "跳过更新提示", upDesc,
                    true, PrefsStore.getBool(app, State.KEY_SKIP_UPGRADE, true), true,
                    null, null, null, null, null,
                    v -> PrefsStore.putBool(app, State.KEY_SKIP_UPGRADE, v)).row);

                String shakeDesc = host == HostApp.TAOBAO
                    ? "共享传感器监听，可能影响正常摇一摇功能"
                    : "关闭京东 HomeShakeCtrl 摇一摇开关";
                root.addView(SettingsWidgets.switchRow(act, pad,
                    "禁用摇一摇触发", shakeDesc,
                    true, PrefsStore.getBool(app, State.KEY_SKIP_SHAKE, false), true,
                    null, null, null, null, null,
                    v -> PrefsStore.putBool(app, State.KEY_SKIP_SHAKE, v)).row);
            }

            String popDesc = host == HostApp.TAOBAO
                ? "按关键词拦截 PopLayer 活动弹窗，点齿轮配置"
                : host == HostApp.JD
                    ? "拦截 RecommendXPoplayer 活动弹窗，点齿轮配置"
                    : host == HostApp.MEITUAN
                        ? "拦截 MSCPopupFragment 活动弹窗，点齿轮配置"
                        : host == HostApp.ELE
                            ? "拦截 elepoplayer 与弹窗接口，点齿轮配置"
                            : "拦截 PopupManager 活动弹窗，点齿轮配置";
            root.addView(SettingsWidgets.switchRow(act, pad,
                "弹窗屏蔽", popDesc,
                true, PrefsStore.getBool(app, State.KEY_POP_BLOCK_ENABLED, false), true,
                UiStyle.ActionIcon.SETTINGS, () -> showPopBlockDialog(act, app, host),
                null, null, null,
                v -> PrefsStore.putBool(app, State.KEY_POP_BLOCK_ENABLED, v)).row);

            // --- Group 2: 界面精简 (host-specific!) ---
            root.addView(SettingsWidgets.gap(act, 10));
            root.addView(SettingsWidgets.sectionTitle(act, pad, "界面精简"));

            if (host == HostApp.TAOBAO) {
                boolean mtbAny = PrefsStore.getBool(app, State.KEY_HIDE_MTB_RECOMMEND, true)
                    || PrefsStore.getBool(app, State.KEY_HIDE_MTB_COMMUNITY, true);
                root.addView(SettingsWidgets.switchRow(act, pad,
                    "我的淘宝定制", "隐藏底部「推荐」与「社区广场」模块",
                    true, mtbAny, true,
                    UiStyle.ActionIcon.SETTINGS, () -> showMyTaobaoDialog(act, app),
                    null, null, null,
                    v -> {
                        PrefsStore.putBool(app, State.KEY_HIDE_MTB_RECOMMEND, v);
                        PrefsStore.putBool(app, State.KEY_HIDE_MTB_COMMUNITY, v);
                    }).row);

                boolean backAny = PrefsStore.getBool(app, State.KEY_BLOCK_BACK_REFRESH, true)
                    || PrefsStore.getBool(app, State.KEY_HOME_BACK_DIALOG, true);
                root.addView(SettingsWidgets.switchRow(act, pad,
                    "首页返回交互", "禁用自动返回刷新，返回弹「刷新 / 取消」",
                    true, backAny, true,
                    UiStyle.ActionIcon.SETTINGS, () -> showHomeBackDialog(act, app),
                    null, null, null,
                    v -> {
                        PrefsStore.putBool(app, State.KEY_BLOCK_BACK_REFRESH, v);
                        PrefsStore.putBool(app, State.KEY_HOME_BACK_DIALOG, v);
                    }).row);

                boolean fbOn = PrefsStore.getBool(app, State.KEY_FLOATING_BAR_ENABLED, false);
                String fbDesc = Build.VERSION.SDK_INT >= 33
                    ? "液态玻璃悬浮底栏、实时预览、红点与标签隐藏"
                    : "半透明悬浮底栏、红点与标签隐藏（Android 13+ 支持折射）";
                root.addView(SettingsWidgets.switchRow(act, pad,
                    "底栏定制与液态玻璃", fbDesc,
                    true, fbOn, true,
                    UiStyle.ActionIcon.SETTINGS, () -> showBottomBarDialog(act, app),
                    null, null, null,
                    v -> PrefsStore.putBool(app, State.KEY_FLOATING_BAR_ENABLED, v)).row);
            } else if (host == HostApp.JD) {
                boolean jdMineAny = PrefsStore.getBool(app, State.KEY_HIDE_JD_MINE_RECOMMEND, true)
                    || PrefsStore.getBool(app, State.KEY_HIDE_JD_MINE_TREND, true)
                    || PrefsStore.getBool(app, State.KEY_HIDE_JD_MINE_REVIEW, true);
                root.addView(SettingsWidgets.switchRow(act, pad,
                    "我的京东净化", "隐藏「推荐」「潮流好货」「点评」，点齿轮分项控制",
                    true, jdMineAny, true,
                    UiStyle.ActionIcon.SETTINGS, () -> showJdMineDialog(act, app),
                    null, null, null,
                    v -> {
                        PrefsStore.putBool(app, State.KEY_HIDE_JD_MINE_RECOMMEND, v);
                        PrefsStore.putBool(app, State.KEY_HIDE_JD_MINE_TREND, v);
                        PrefsStore.putBool(app, State.KEY_HIDE_JD_MINE_REVIEW, v);
                    }).row);

                root.addView(SettingsWidgets.switchRow(act, pad,
                    "隐藏消息页上拉选项框", "移除消息底部整个可上拉框（推荐 / 热词等）",
                    true, PrefsStore.getBool(app, State.KEY_HIDE_JD_MSG_PULLBOX, true), true,
                    null, null, null, null, null,
                    v -> PrefsStore.putBool(app, State.KEY_HIDE_JD_MSG_PULLBOX, v)).row);

                root.addView(SettingsWidgets.switchRow(act, pad,
                    "隐藏东东AI悬浮入口", "移除底栏左侧「东东AI入口」悬浮图标",
                    true, PrefsStore.getBool(app, State.KEY_HIDE_JD_AI_FAB, false), true,
                    null, null, null, null, null,
                    v -> PrefsStore.putBool(app, State.KEY_HIDE_JD_AI_FAB, v)).row);

                root.addView(SettingsWidgets.switchRow(act, pad,
                    "首页返回刷新确认", "在首页按返回弹「刷新 / 取消」，再次返回退出京东",
                    true, PrefsStore.getBool(app, State.KEY_HOME_BACK_DIALOG, true), true,
                    null, null, null, null, null,
                    v -> PrefsStore.putBool(app, State.KEY_HOME_BACK_DIALOG, v)).row);

                root.addView(SettingsWidgets.switchRow(act, pad,
                    "取消进购物车自动刷新", "屏蔽切回购物车时的自动刷新广播，保留手动下拉刷新",
                    true, PrefsStore.getBool(app, State.KEY_JD_DISABLE_CART_AUTO_REFRESH, false), true,
                    null, null, null, null, null,
                    v -> PrefsStore.putBool(app, State.KEY_JD_DISABLE_CART_AUTO_REFRESH, v)).row);

                boolean fbOnJd = PrefsStore.getBool(app, State.KEY_FLOATING_BAR_ENABLED, false);
                String fbDescJd = Build.VERSION.SDK_INT >= 33
                    ? "液态玻璃悬浮底栏、实时预览、红点与标签隐藏"
                    : "半透明悬浮底栏、红点与标签隐藏（Android 13+ 支持折射）";
                root.addView(SettingsWidgets.switchRow(act, pad,
                    "底栏定制与液态玻璃", fbDescJd,
                    true, fbOnJd, true,
                    UiStyle.ActionIcon.SETTINGS, () -> showBottomBarDialog(act, app),
                    null, null, null,
                    v -> PrefsStore.putBool(app, State.KEY_FLOATING_BAR_ENABLED, v)).row);
            } else if (host == HostApp.PDD) {
                boolean pddMineAny = PrefsStore.getBool(app, State.KEY_HIDE_PDD_MINE_RECOMMEND, true)
                    || PrefsStore.getBool(app, State.KEY_HIDE_PDD_MINE_BANNER, true);
                root.addView(SettingsWidgets.switchRow(act, pad,
                    "个人中心净化", "隐藏底部商品推荐与广告横幅，点齿轮分项控制",
                    true, pddMineAny, true,
                    UiStyle.ActionIcon.SETTINGS, () -> showPddMineDialog(act, app),
                    null, null, null,
                    v -> {
                        PrefsStore.putBool(app, State.KEY_HIDE_PDD_MINE_RECOMMEND, v);
                        PrefsStore.putBool(app, State.KEY_HIDE_PDD_MINE_BANNER, v);
                    }).row);

                root.addView(SettingsWidgets.switchRow(act, pad,
                    "隐藏聊天页商品推荐", "仅移除消息底部商品流，保留全部聊天会话",
                    true, PrefsStore.getBool(app, State.KEY_HIDE_PDD_CHAT_RECOMMEND, true), true,
                    null, null, null, null, null,
                    v -> PrefsStore.putBool(app, State.KEY_HIDE_PDD_CHAT_RECOMMEND, v)).row);

                root.addView(SettingsWidgets.switchRow(act, pad,
                    "首页返回刷新确认", "在首页按返回弹「刷新 / 取消」，再次返回退出拼多多",
                    true, PrefsStore.getBool(app, State.KEY_HOME_BACK_DIALOG, true), true,
                    null, null, null, null, null,
                    v -> PrefsStore.putBool(app, State.KEY_HOME_BACK_DIALOG, v)).row);

                boolean fbOnPdd = PrefsStore.getBool(app, State.KEY_FLOATING_BAR_ENABLED, false);
                String fbDescPdd = Build.VERSION.SDK_INT >= 33
                    ? "液态玻璃悬浮底栏、实时预览、红点与标签隐藏"
                    : "半透明悬浮底栏、红点与标签隐藏（Android 13+ 支持折射）";
                root.addView(SettingsWidgets.switchRow(act, pad,
                    "底栏定制与液态玻璃", fbDescPdd,
                    true, fbOnPdd, true,
                    UiStyle.ActionIcon.SETTINGS, () -> showBottomBarDialog(act, app),
                    null, null, null,
                    v -> PrefsStore.putBool(app, State.KEY_FLOATING_BAR_ENABLED, v)).row);
            } else if (host == HostApp.MEITUAN) {
                root.addView(SettingsWidgets.switchRow(act, pad,
                    "隐藏购物车商品推荐", "隐藏购物车页面底部双列商品推荐流",
                    true, PrefsStore.getBool(app, State.KEY_HIDE_MT_CART_RECOMMEND, true), true,
                    null, null, null, null, null,
                    v -> PrefsStore.putBool(app, State.KEY_HIDE_MT_CART_RECOMMEND, v)).row);

                root.addView(SettingsWidgets.switchRow(act, pad,
                    "隐藏我的页面商品推荐", "隐藏「我的」底部双列商品推荐流（长按右上角「设置」打开面板）",
                    true, PrefsStore.getBool(app, State.KEY_HIDE_MT_MINE_RECOMMEND, true), true,
                    null, null, null, null, null,
                    v -> PrefsStore.putBool(app, State.KEY_HIDE_MT_MINE_RECOMMEND, v)).row);

                root.addView(SettingsWidgets.switchRow(act, pad,
                    "首页返回刷新确认", "在首页按返回弹「刷新 / 取消」，再次返回退出美团",
                    true, PrefsStore.getBool(app, State.KEY_HOME_BACK_DIALOG, true), true,
                    null, null, null, null, null,
                    v -> PrefsStore.putBool(app, State.KEY_HOME_BACK_DIALOG, v)).row);

                boolean fbOnMt = PrefsStore.getBool(app, State.KEY_FLOATING_BAR_ENABLED, false);
                String fbDescMt = Build.VERSION.SDK_INT >= 33
                    ? "液态玻璃悬浮底栏、实时预览、红点与标签隐藏"
                    : "半透明悬浮底栏、红点与标签隐藏（Android 13+ 支持折射）";
                root.addView(SettingsWidgets.switchRow(act, pad,
                    "底栏定制与液态玻璃", fbDescMt,
                    true, fbOnMt, true,
                    UiStyle.ActionIcon.SETTINGS, () -> showBottomBarDialog(act, app),
                    null, null, null,
                    v -> PrefsStore.putBool(app, State.KEY_FLOATING_BAR_ENABLED, v)).row);
            } else if (host == HostApp.ELE) {
                root.addView(SettingsWidgets.switchRow(act, pad,
                    "隐藏我的页面商品推荐", "拦截「我的」页 Mtop 推荐流，不影响首页推荐",
                    true, PrefsStore.getBool(app, State.KEY_HIDE_ELE_MINE_RECOMMEND, true), true,
                    null, null, null, null, null,
                    v -> PrefsStore.putBool(app, State.KEY_HIDE_ELE_MINE_RECOMMEND, v)).row);

                root.addView(SettingsWidgets.switchRow(act, pad,
                    "首页返回不刷新", "已默认支持（淘宝闪购原生返回首页不会自动刷新）",
                    true, true, false,
                    null, null, null, "已默认支持", null,
                    null).row);

                root.addView(SettingsWidgets.switchRow(act, pad,
                    "首页返回刷新确认", "在首页按返回弹「刷新 / 取消」，再次返回退出淘宝闪购",
                    true, PrefsStore.getBool(app, State.KEY_HOME_BACK_DIALOG, true), true,
                    null, null, null, null, null,
                    v -> PrefsStore.putBool(app, State.KEY_HOME_BACK_DIALOG, v)).row);

                boolean fbOnEle = PrefsStore.getBool(app, State.KEY_FLOATING_BAR_ENABLED, false);
                String fbDescEle = Build.VERSION.SDK_INT >= 33
                    ? "液态玻璃悬浮底栏、实时预览、红点与标签隐藏"
                    : "半透明悬浮底栏、红点与标签隐藏（Android 13+ 支持折射）";
                root.addView(SettingsWidgets.switchRow(act, pad,
                    "底栏定制与液态玻璃", fbDescEle,
                    true, fbOnEle, true,
                    UiStyle.ActionIcon.SETTINGS, () -> showBottomBarDialog(act, app),
                    null, null, null,
                    v -> PrefsStore.putBool(app, State.KEY_FLOATING_BAR_ENABLED, v)).row);
            }

            // Common pull-to-refresh toggle (all 3 apps)
            root.addView(SettingsWidgets.switchRow(act, pad,
                "取消下拉刷新", "阻止列表顶部下拉触发刷新（保留上拉加载更多）",
                true, PrefsStore.getBool(app, State.KEY_DISABLE_PULL_REFRESH, false), true,
                null, null, null, null, null,
                v -> PrefsStore.putBool(app, State.KEY_DISABLE_PULL_REFRESH, v)).row);

            // --- Group 3: 外观与工具 ---
            root.addView(SettingsWidgets.gap(act, 10));
            root.addView(SettingsWidgets.sectionTitle(act, pad, "外观与工具"));

            String curTheme = PrefsStore.getString(app, State.KEY_THEME_MODE, "system");
            TextView tvThemeLabel = new TextView(act);
            tvThemeLabel.setText("模块主题");
            tvThemeLabel.setTextSize(14.5f);
            tvThemeLabel.setTextColor(tokens.textPrimary);
            tvThemeLabel.setTypeface(Typeface.DEFAULT_BOLD);
            tvThemeLabel.setPadding(0, Math.round(pad * 0.35f), 0, Math.round(pad * 0.15f));
            root.addView(tvThemeLabel);
            root.addView(SettingsWidgets.highlightSelectorRow(act, pad,
                Arrays.asList(
                    new SettingsWidgets.SelectorOption<>("跟随系统", "system"),
                    new SettingsWidgets.SelectorOption<>("浅色", "light"),
                    new SettingsWidgets.SelectorOption<>("深色", "dark")
                ),
                curTheme,
                mode -> {
                    PrefsStore.putString(app, State.KEY_THEME_MODE, mode);
                    int sy = scroll.getScrollY();
                    if (selfRef[0] != null) selfRef[0].dismiss();
                    MAIN.postDelayed(() -> showMain(act, sy), 60);
                }
            ));

            root.addView(SettingsWidgets.switchRow(act, pad,
                "弹窗液态玻璃背景",
                Build.VERSION.SDK_INT >= 31 ? "为模块弹窗启用毛玻璃背景模糊与高光边框" : "当前系统版本使用半透明磨砂边框",
                true, PrefsStore.getBool(app, State.KEY_DIALOG_GLASS, true), true,
                null, null, null, null, null,
                v -> {
                    PrefsStore.putBool(app, State.KEY_DIALOG_GLASS, v);
                    int sy = scroll.getScrollY();
                    if (selfRef[0] != null) selfRef[0].dismiss();
                    MAIN.postDelayed(() -> showMain(act, sy), 60);
                }).row);

            root.addView(SettingsWidgets.switchRow(act, pad,
                "悬浮球液态玻璃样式", "使用半透明高光磨砂悬浮球外观",
                true, PrefsStore.getBool(app, State.KEY_FLOAT_GLASS, true), true,
                null, null, null, null, null,
                v -> {
                    PrefsStore.putBool(app, State.KEY_FLOAT_GLASS, v);
                    FloatingEntry.refreshStyle(act);
                }).row);

            String floatHint = host == HostApp.TAOBAO
                ? "关闭后仍可长按「我的淘宝」右上角「设置」打开"
                : (host == HostApp.JD || host == HostApp.MEITUAN)
                    ? "关闭后仍可长按「我的」右上角「设置」打开"
                    : host == HostApp.ELE
                        ? "悬浮球入口（关闭后可通过重装或清除配置恢复）"
                        : "关闭后仍可长按「个人中心」的「设置」打开";
            root.addView(SettingsWidgets.switchRow(act, pad,
                "显示悬浮球入口", floatHint,
                true, PrefsStore.getBool(app, State.KEY_FLOAT_ENABLED, true), true,
                null, null, null, null, null,
                v -> {
                    PrefsStore.putBool(app, State.KEY_FLOAT_ENABLED, v);
                    if (v) FloatingEntry.attach(act);
                    else FloatingEntry.detach(act);
                }).row);

            if (host == HostApp.TAOBAO) {
                PhotoOriginExtractor.ItemImages latestPhoto = PhotoOriginExtractor.getLatest();
                String photoDesc = latestPhoto == null
                    ? "打开任意商品详情页后自动提取高清原图链接"
                    : ("已捕获 " + latestPhoto.urls.size() + " 张商品原图，点击右侧查看");
                root.addView(SettingsWidgets.switchRow(act, pad,
                    "商品详情原图提取", photoDesc,
                    true, PrefsStore.getBool(app, State.KEY_PHOTO_ORIGIN, true), true,
                    UiStyle.ActionIcon.IMAGE, () -> showPhotosDialog(act),
                    null, null, null,
                    v -> PrefsStore.putBool(app, State.KEY_PHOTO_ORIGIN, v)).row);

                root.addView(SettingsWidgets.switchRow(act, pad,
                    "快捷跳转：领淘金币", "直达淘宝官方淘金币页面",
                    false, false, true,
                    UiStyle.ActionIcon.COIN, () -> {
                        try {
                            Intent it = new Intent(Intent.ACTION_VIEW,
                                Uri.parse("https://pages-fast.m.taobao.com/wow/z/tmtjb/town/home"));
                            it.setPackage(HostApp.TAOBAO.pkg);
                            act.startActivity(it);
                        } catch (Throwable t) {
                            Toast.makeText(act, "跳转失败: " + t.getMessage(), Toast.LENGTH_SHORT).show();
                        }
                    },
                    null, null, null, null).row);
            }

            // --- Group 4: 隐私与诊断 ---
            root.addView(SettingsWidgets.gap(act, 10));
            root.addView(SettingsWidgets.sectionTitle(act, pad, "隐私与诊断"));
            if (host == HostApp.TAOBAO) {
                root.addView(SettingsWidgets.switchRow(act, pad,
                    "拦截 UT 统计上报", "阻断 UTTracker send / sendLog",
                    true, PrefsStore.getBool(app, State.KEY_BLOCK_TRACK, false), true,
                    null, null, null, null, null,
                    v -> PrefsStore.putBool(app, State.KEY_BLOCK_TRACK, v)).row);
                root.addView(SettingsWidgets.switchRow(act, pad,
                    "拦截 UTDID 指纹上传", "只阻断上报任务，不影响本地读取",
                    true, PrefsStore.getBool(app, State.KEY_BLOCK_UTDID, false), true,
                    null, null, null, null, null,
                    v -> PrefsStore.putBool(app, State.KEY_BLOCK_UTDID, v)).row);
            }

            String healthSummary = healthBadgeText();
            SettingsWidgets.SwitchRowHandle healthRow = SettingsWidgets.switchRow(act, pad,
                "挂载健康度",
                HookState.brokenSummary().isEmpty() ? "全部核心挂载点正常" : HookState.brokenSummary(),
                false, false, true,
                null, () -> showTextDialog(act, "挂载健康度与诊断", State.diagnosticReport(app), true),
                null, healthSummary, () -> showTextDialog(act, "挂载健康度与诊断", State.diagnosticReport(app), true),
                null);
            if (healthRow.badge != null) {
                healthRow.badge.setText(emphasizeHealthBadge(healthSummary, tokens));
            }
            root.addView(healthRow.row);

            root.addView(SettingsWidgets.switchRow(act, pad,
                "运行日志", "查看并复制最近 100 条模块日志",
                false, false, true,
                UiStyle.ActionIcon.INFO, () -> showLogsDialog(act),
                "查看", null, null, null).row);

            boolean unlocked = PrefsStore.getBool(app, State.KEY_ADVANCED_UNLOCKED, false);
            if (host == HostApp.TAOBAO && unlocked) {
                root.addView(SettingsWidgets.switchRow(act, pad,
                    "MTOP 只读抓包", "悬浮球变为蓝色表示开启（敏感头已脱敏）",
                    true, State.captureEnabled.get(), true,
                    null, null, null, null, null,
                    v -> {
                        State.captureEnabled.set(v);
                        PrefsStore.putBool(app, State.KEY_CAPTURE_ENABLED, v);
                        FloatingEntry.refreshStyle(act);
                    }).row);
                root.addView(SettingsWidgets.switchRow(act, pad,
                    "记录全部接口", "关闭时仅记录开屏 / 弹窗 / 导航 / 详情",
                    true, State.captureAll.get(), true,
                    UiStyle.ActionIcon.DELETE, () -> {
                        State.clearCapture(app);
                        Toast.makeText(act, "已清空抓包文件", Toast.LENGTH_SHORT).show();
                    },
                    null, null, null,
                    v -> {
                        State.captureAll.set(v);
                        PrefsStore.putBool(app, State.KEY_CAPTURE_ALL, v);
                    }).row);
            }

            // --- Group 5: 关于 ---
            root.addView(SettingsWidgets.divider(act, pad));
            root.addView(SettingsWidgets.sectionTitle(act, pad, "关于"));

            String hostVer = hostVersionName(act);
            String verExtra = host == HostApp.TAOBAO
                ? (unlocked ? " · 高级诊断已解锁" : "（连点 5 次解锁抓包诊断）")
                : " · 支持淘宝 / 京东 / 拼多多 / 美团 / 淘宝闪购";
            String verSummary = String.format(Locale.CHINA,
                "%s %s · PureShop %s (%s)\n热重载 %d 次%s",
                host.labelZh, hostVer, BuildInfo.VERSION_NAME, BuildInfo.BUILD_STAMP,
                State.reloadCount.get(), verExtra);
            root.addView(SettingsWidgets.switchRow(act, pad,
                "版本信息", verSummary,
                false, false, true,
                null, (host == HostApp.TAOBAO && !unlocked) ? () -> onVersionTap(act, app, selfRef, scroll) : null,
                null, null, null, null).row);

            final String repoUrl = "https://github.com/hyhylance/PureShop";
            root.addView(SettingsWidgets.switchRow(act, pad,
                "开源地址", repoUrl + " · GPL-3.0",
                false, false, true,
                UiStyle.ActionIcon.INFO, () -> {
                    try {
                        Intent it = new Intent(Intent.ACTION_VIEW, Uri.parse(repoUrl));
                        it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        act.startActivity(it);
                    } catch (Throwable ignored) {
                        ClipboardManager cm = (ClipboardManager) act.getSystemService(Context.CLIPBOARD_SERVICE);
                        if (cm != null) {
                            cm.setPrimaryClip(ClipData.newPlainText("PureShop", repoUrl));
                            Toast.makeText(act, "已复制项目地址", Toast.LENGTH_SHORT).show();
                        }
                    }
                },
                "打开", null, null, null).row);

            root.addView(SettingsWidgets.switchRow(act, pad,
                "设计参考", "UI 参考 PureDuPan · 多应用架构参考 MapAdKiller · API 102",
                false, false, true,
                null, null, null, null, null, null).row);

            root.addView(SettingsWidgets.switchRow(act, pad,
                "重置当前应用设置", "清除 " + host.labelZh + " 下的自定义配置并重启",
                false, false, true,
                UiStyle.ActionIcon.RESET, () -> showResetConfirmDialog(act, app, host),
                null, null, null, null).row);

            // Custom PureDuPan-style header
            LinearLayout titleView = new LinearLayout(act);
            titleView.setOrientation(LinearLayout.VERTICAL);
            titleView.setFocusableInTouchMode(true);
            titleView.setPadding(pad, pad, pad, Math.round(pad * 0.45f));

            TextView tvTitle = new TextView(act);
            tvTitle.setText("模块设置 · " + host.labelZh);
            tvTitle.setTextSize(22f);
            tvTitle.setLetterSpacing(0.02f);
            tvTitle.setTextColor(tokens.textPrimary);
            tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
            titleView.addView(tvTitle);

            TextView brandTag = new TextView(act);
            brandTag.setText("PureShop · " + host.labelEn + " Purification");
            brandTag.setTextSize(11.5f);
            brandTag.setLetterSpacing(0.05f);
            brandTag.setTypeface(Typeface.MONOSPACE);
            brandTag.setTextColor(tokens.textMuted);
            brandTag.setPadding(0, Math.round(2 * d), 0, 0);
            titleView.addView(brandTag);
            UiStyle.animateBrandTagShimmer(brandTag);

            AlertDialog dialog = new AlertDialog.Builder(act, UiStyle.dialogTheme(act))
                .setCustomTitle(titleView)
                .setView(scroll)
                .setPositiveButton("保存并重启", (dlg, which) -> restartHost(act))
                .create();
            selfRef[0] = dialog;
            track(dialog);
            dialog.create();
            Window w = dialog.getWindow();
            if (w != null) {
                clearSelectionOnOutsideTap(w, titleView);
                SettingsWidgets.applyCardStyle(w, d, false);
            }
            dialog.show();
            SettingsWidgets.addFooterHint(dialog, d, "设置自动保存，部分功能需重启" + host.labelZh + "生效");
            if (w != null) UiStyle.animateDialogEntry(w.getDecorView(), d);
            if (initialScrollY > 0) {
                MAIN.post(() -> scroll.scrollTo(0, initialScrollY));
            }
        } catch (Throwable t) {
            State.log("showMain err: " + t);
        }
    }

    private static void onVersionTap(Activity act, Context app, AlertDialog[] mainRef, ScrollView scroll) {
        versionTaps++;
        if (versionTaps < UNLOCK_TAPS) return;
        versionTaps = 0;
        showUnlockConfirmDialog(act, () -> {
            PrefsStore.putBool(app, State.KEY_ADVANCED_UNLOCKED, true);
            int sy = scroll.getScrollY();
            if (mainRef[0] != null) mainRef[0].dismiss();
            MAIN.postDelayed(() -> showMain(act, sy), 90);
            Toast.makeText(act, "已解锁 MTOP 只读抓包诊断", Toast.LENGTH_SHORT).show();
        });
    }

    private static void showUnlockConfirmDialog(Activity act, Runnable onConfirmed) {
        float d = act.getResources().getDisplayMetrics().density;
        UiStyle.Tokens tokens = UiStyle.tokens(act);
        LinearLayout body = new LinearLayout(act);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(Math.round(20 * d), Math.round(8 * d), Math.round(20 * d), Math.round(4 * d));

        LinearLayout warnBox = new LinearLayout(act);
        warnBox.setOrientation(LinearLayout.VERTICAL);
        warnBox.setPadding(Math.round(12 * d), Math.round(12 * d), Math.round(12 * d), Math.round(12 * d));
        GradientDrawable wbg = new GradientDrawable();
        wbg.setCornerRadius(12f * d);
        wbg.setColor(UiStyle.withAlpha(tokens.danger, 24));
        warnBox.setBackground(wbg);

        TextView wt = new TextView(act);
        wt.setText("高级诊断功能");
        wt.setTextSize(13f);
        wt.setTypeface(Typeface.DEFAULT_BOLD);
        wt.setTextColor(tokens.night ? tokens.danger : 0xFFB8323A);
        warnBox.addView(wt);

        TextView wm = new TextView(act);
        wm.setText("即将解锁 MTOP 与 WindVane 只读抓包开关。抓包内容保存在宿主私有目录，敏感请求头会自动脱敏，且仅用于界面调试。");
        wm.setTextSize(14f);
        wm.setTextColor(tokens.textPrimary);
        wm.setLineSpacing(0f, 1.25f);
        wm.setPadding(0, Math.round(6 * d), 0, 0);
        warnBox.addView(wm);
        body.addView(warnBox);

        final int[] left = {3};
        AlertDialog dlg = new AlertDialog.Builder(act, UiStyle.dialogTheme(act))
            .setTitle("确认解锁")
            .setView(body)
            .setPositiveButton("确定 (" + left[0] + "s)", null)
            .setNegativeButton("取消", null)
            .create();
        track(dlg);
        dlg.setOnShowListener(x -> {
            Button pos = dlg.getButton(AlertDialog.BUTTON_POSITIVE);
            pos.setEnabled(false);
            Runnable tick = new Runnable() {
                @Override public void run() {
                    if (!dlg.isShowing()) return;
                    left[0]--;
                    if (left[0] > 0) {
                        pos.setText("确定 (" + left[0] + "s)");
                        MAIN.postDelayed(this, 1000);
                    } else {
                        pos.setText("解锁");
                        pos.setEnabled(true);
                    }
                }
            };
            MAIN.postDelayed(tick, 1000);
            dlg.setOnDismissListener(dd -> MAIN.removeCallbacks(tick));
            pos.setOnClickListener(v -> {
                if (left[0] <= 0) {
                    dlg.dismiss();
                    onConfirmed.run();
                }
            });
        });
        SettingsWidgets.showSubDialog(dlg, d, true);
    }

    private static void showPopBlockDialog(Activity act, Context app, HostApp host) {
        float d = act.getResources().getDisplayMetrics().density;
        int pad = Math.round(18 * d);
        LinearLayout body = new LinearLayout(act);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(pad, Math.round(4 * d), pad, Math.round(6 * d));

        List<View> rows = new ArrayList<>();
        String swTitle = host == HostApp.TAOBAO ? "按关键词拦截 PopLayer" : "启用弹窗拦截";
        String swDesc = host == HostApp.TAOBAO
            ? "仅拦截匹配关键词的弹窗，避免误伤正常功能"
            : "关键词留空时拦截全部活动弹窗，填写后按关键词匹配";
        View swRow = SettingsWidgets.switchRow(act, pad,
            swTitle, swDesc,
            true, PrefsStore.getBool(app, State.KEY_POP_BLOCK_ENABLED, false), true,
            null, null, null, null, null,
            v -> PrefsStore.putBool(app, State.KEY_POP_BLOCK_ENABLED, v)).row;
        body.addView(swRow);
        rows.add(swRow);

        body.addView(SettingsWidgets.divider(act, pad));
        body.addView(SettingsWidgets.sectionTitle(act, pad, "拦截关键词（逗号或换行分隔）"));

        UiStyle.Tokens tokens = UiStyle.tokens(act);
        EditText et = new EditText(act);
        et.setHint("例如：promo,vip_pop");
        et.setText(PrefsStore.getString(app, State.KEY_POP_KEYWORDS, ""));
        et.setTextColor(tokens.textPrimary);
        et.setHintTextColor(tokens.textMuted);
        et.setMinLines(3);
        et.setTextSize(13.5f);
        GradientDrawable ebg = new GradientDrawable();
        ebg.setCornerRadius(10f * d);
        ebg.setColor(tokens.inputFill);
        ebg.setStroke(Math.max(1, Math.round(d)), tokens.inputStroke);
        et.setBackground(ebg);
        int ep = Math.round(12 * d);
        et.setPadding(ep, ep, ep, ep);
        body.addView(et);
        rows.add(et);

        List<String> recent = host == HostApp.TAOBAO ? PopLayerGuard.recentPopups() : PopupLog.recent();
        View recRow = SettingsWidgets.switchRow(act, pad,
            "最近触发记录", "共 " + recent.size() + " 条弹窗记录",
            false, false, true,
            UiStyle.ActionIcon.INFO, () -> {
                List<String> list = host == HostApp.TAOBAO ? PopLayerGuard.recentPopups() : PopupLog.recent();
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < list.size(); i++) {
                    sb.append(i + 1).append(". ").append(list.get(i)).append("\n\n");
                }
                showTextDialog(act, "最近触发的弹窗",
                    sb.length() == 0 ? "（暂无记录）" : sb.toString(), true);
            },
            "查看", null, null, null).row;
        body.addView(recRow);
        rows.add(recRow);

        AlertDialog dlg = new AlertDialog.Builder(act, UiStyle.dialogTheme(act))
            .setTitle("弹窗屏蔽")
            .setView(SettingsWidgets.scrollWrap(act, body))
            .setPositiveButton("保存", (dd, w) -> {
                PrefsStore.putString(app, State.KEY_POP_KEYWORDS, et.getText().toString().trim());
                Toast.makeText(act, "已保存弹窗关键词", Toast.LENGTH_SHORT).show();
            })
            .setNegativeButton("取消", null)
            .create();
        track(dlg);
        SettingsWidgets.showSubDialog(dlg, d, true);
        UiStyle.animateListItemsStagger(rows, d);
    }

    private static void showMyTaobaoDialog(Activity act, Context app) {
        float d = act.getResources().getDisplayMetrics().density;
        int pad = Math.round(18 * d);
        LinearLayout body = new LinearLayout(act);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(pad, 0, pad, Math.round(14 * d));

        List<View> rows = new ArrayList<>();
        View r1 = SettingsWidgets.switchRow(act, pad,
            "隐藏「推荐」", "移除我的淘宝底部推荐信息流（feeds）",
            true, PrefsStore.getBool(app, State.KEY_HIDE_MTB_RECOMMEND, true), true,
            null, null, null, null, null,
            v -> PrefsStore.putBool(app, State.KEY_HIDE_MTB_RECOMMEND, v)).row;
        View r2 = SettingsWidgets.switchRow(act, pad,
            "隐藏「社区广场」", "移除我的淘宝底部社区广场（xProject）",
            true, PrefsStore.getBool(app, State.KEY_HIDE_MTB_COMMUNITY, true), true,
            null, null, null, null, null,
            v -> PrefsStore.putBool(app, State.KEY_HIDE_MTB_COMMUNITY, v)).row;
        body.addView(r1);
        body.addView(r2);
        rows.add(r1);
        rows.add(r2);

        AlertDialog dlg = new AlertDialog.Builder(act, UiStyle.dialogTheme(act))
            .setTitle("我的淘宝定制")
            .setView(body)
            .setPositiveButton("完成", null)
            .create();
        track(dlg);
        SettingsWidgets.showSubDialog(dlg, d, true);
        UiStyle.animateListItemsStagger(rows, d);
    }

    private static void showJdMineDialog(Activity act, Context app) {
        float d = act.getResources().getDisplayMetrics().density;
        int pad = Math.round(18 * d);
        LinearLayout body = new LinearLayout(act);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(pad, 0, pad, Math.round(14 * d));

        List<View> rows = new ArrayList<>();
        View r1 = SettingsWidgets.switchRow(act, pad,
            "隐藏「推荐」", "移除我的京东底部「推荐」标签页",
            true, PrefsStore.getBool(app, State.KEY_HIDE_JD_MINE_RECOMMEND, true), true,
            null, null, null, null, null,
            v -> PrefsStore.putBool(app, State.KEY_HIDE_JD_MINE_RECOMMEND, v)).row;
        View r2 = SettingsWidgets.switchRow(act, pad,
            "隐藏「潮流好货」", "移除我的京东底部「潮流好货」标签页",
            true, PrefsStore.getBool(app, State.KEY_HIDE_JD_MINE_TREND, true), true,
            null, null, null, null, null,
            v -> PrefsStore.putBool(app, State.KEY_HIDE_JD_MINE_TREND, v)).row;
        View r3 = SettingsWidgets.switchRow(act, pad,
            "隐藏「点评」", "移除我的京东底部「点评」标签页",
            true, PrefsStore.getBool(app, State.KEY_HIDE_JD_MINE_REVIEW, true), true,
            null, null, null, null, null,
            v -> PrefsStore.putBool(app, State.KEY_HIDE_JD_MINE_REVIEW, v)).row;
        body.addView(r1);
        body.addView(r2);
        body.addView(r3);
        rows.add(r1);
        rows.add(r2);
        rows.add(r3);

        AlertDialog dlg = new AlertDialog.Builder(act, UiStyle.dialogTheme(act))
            .setTitle("我的京东净化")
            .setView(body)
            .setPositiveButton("完成", null)
            .create();
        track(dlg);
        SettingsWidgets.showSubDialog(dlg, d, true);
        UiStyle.animateListItemsStagger(rows, d);
    }

    private static void showPddMineDialog(Activity act, Context app) {
        float d = act.getResources().getDisplayMetrics().density;
        int pad = Math.round(18 * d);
        LinearLayout body = new LinearLayout(act);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(pad, 0, pad, Math.round(14 * d));

        List<View> rows = new ArrayList<>();
        View r1 = SettingsWidgets.switchRow(act, pad,
            "隐藏底部商品推荐", "移除个人中心下方 ScrollSpeedOptProductListView 商品流",
            true, PrefsStore.getBool(app, State.KEY_HIDE_PDD_MINE_RECOMMEND, true), true,
            null, null, null, null, null,
            v -> PrefsStore.putBool(app, State.KEY_HIDE_PDD_MINE_RECOMMEND, v)).row;
        View r2 = SettingsWidgets.switchRow(act, pad,
            "隐藏广告横幅", "移除个人中心中部「广告图」活动条",
            true, PrefsStore.getBool(app, State.KEY_HIDE_PDD_MINE_BANNER, true), true,
            null, null, null, null, null,
            v -> PrefsStore.putBool(app, State.KEY_HIDE_PDD_MINE_BANNER, v)).row;
        body.addView(r1);
        body.addView(r2);
        rows.add(r1);
        rows.add(r2);

        AlertDialog dlg = new AlertDialog.Builder(act, UiStyle.dialogTheme(act))
            .setTitle("个人中心净化")
            .setView(body)
            .setPositiveButton("完成", null)
            .create();
        track(dlg);
        SettingsWidgets.showSubDialog(dlg, d, true);
        UiStyle.animateListItemsStagger(rows, d);
    }

    private static void showHomeBackDialog(Activity act, Context app) {
        float d = act.getResources().getDisplayMetrics().density;
        int pad = Math.round(18 * d);
        LinearLayout body = new LinearLayout(act);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(pad, 0, pad, Math.round(14 * d));

        List<View> rows = new ArrayList<>();
        View r1 = SettingsWidgets.switchRow(act, pad,
            "关闭自动返回刷新", "从商品 / 搜索 / 外链返回首页时不自动刷新信息流",
            true, PrefsStore.getBool(app, State.KEY_BLOCK_BACK_REFRESH, true), true,
            null, null, null, null, null,
            v -> PrefsStore.putBool(app, State.KEY_BLOCK_BACK_REFRESH, v)).row;
        View r2 = SettingsWidgets.switchRow(act, pad,
            "返回确认弹窗", "首次返回弹「刷新 / 取消」，再次返回退出淘宝",
            true, PrefsStore.getBool(app, State.KEY_HOME_BACK_DIALOG, true), true,
            null, null, null, null, null,
            v -> PrefsStore.putBool(app, State.KEY_HOME_BACK_DIALOG, v)).row;
        body.addView(r1);
        body.addView(r2);
        rows.add(r1);
        rows.add(r2);

        AlertDialog dlg = new AlertDialog.Builder(act, UiStyle.dialogTheme(act))
            .setTitle("首页返回交互")
            .setView(body)
            .setPositiveButton("完成", null)
            .create();
        track(dlg);
        SettingsWidgets.showSubDialog(dlg, d, true);
        UiStyle.animateListItemsStagger(rows, d);
    }

    public static void showBottomBarDialog(Activity act, Context app) {
        float d = act.getResources().getDisplayMetrics().density;
        int pad = Math.round(18 * d);
        TabBarAdapter tabAdapter = State.tabBarAdapter;

        LinearLayout body = new LinearLayout(act);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(pad, 0, pad, Math.round(14 * d));

        final ScrollView scroll = SettingsWidgets.scrollWrap(act, body);
        final AlertDialog[] dlgRef = new AlertDialog[1];
        final FloatingBarStyle[] style = {FloatingBarStyle.read(app)};
        final FloatingBarPreview[] previewRef = {null};
        final List<SettingsWidgets.SliderHandle> sliders = new ArrayList<>();
        final List<FloatingBarStyle.Slider> sliderSpecs = new ArrayList<>();
        final List<SettingsWidgets.SwitchRowHandle> toggles = new ArrayList<>();
        final List<FloatingBarStyle.Toggle> toggleSpecs = new ArrayList<>();
        boolean initialFbOn = PrefsStore.getBool(app, State.KEY_FLOATING_BAR_ENABLED, false);

        {
            final LinearLayout controlsBox = new LinearLayout(act);
            controlsBox.setOrientation(LinearLayout.VERTICAL);
            final FloatingBarPreview preview = new FloatingBarPreview(act, style[0]);
            previewRef[0] = preview;

            SettingsWidgets.SwitchRowHandle masterRow = SettingsWidgets.switchRow(act, pad,
                "悬浮液态玻璃底栏",
                Build.VERSION.SDK_INT >= 33
                    ? "拖动选中胶囊即可切换标签，支持折射/模糊/重力高光"
                    : "拖动选中胶囊即可切换标签（Android 13+ 支持完整液态玻璃）",
                true, initialFbOn, true,
                null, null, null, null, null,
                v -> {
                    PrefsStore.putBool(app, State.KEY_FLOATING_BAR_ENABLED, v);
                    controlsBox.setVisibility(v ? View.VISIBLE : View.GONE);
                    if (v) preview.updateViewport();
                    if (dlgRef[0] != null) {
                        Button nb = dlgRef[0].getButton(AlertDialog.BUTTON_NEUTRAL);
                        if (nb != null) nb.setVisibility(v ? View.VISIBLE : View.GONE);
                    }
                });
            body.addView(masterRow.row);

            controlsBox.addView(preview);

            LinearLayout pLayout = new LinearLayout(act);
            pLayout.setOrientation(LinearLayout.VERTICAL);
            addSlider(act, app, pad, pLayout, FloatingBarStyle.Slider.WIDTH, "底栏宽度", style, preview, sliders, sliderSpecs);
            addSlider(act, app, pad, pLayout, FloatingBarStyle.Slider.HEIGHT, "底栏高度", style, preview, sliders, sliderSpecs);
            addSlider(act, app, pad, pLayout, FloatingBarStyle.Slider.GAP, "底部间距", style, preview, sliders, sliderSpecs);
            addSlider(act, app, pad, pLayout, FloatingBarStyle.Slider.CAPSULE, "胶囊大小", style, preview, sliders, sliderSpecs);

            LinearLayout pGlass = new LinearLayout(act);
            pGlass.setOrientation(LinearLayout.VERTICAL);
            if (Build.VERSION.SDK_INT >= 33) {
                addSlider(act, app, pad, pGlass, FloatingBarStyle.Slider.BLUR, "模糊强度", style, preview, sliders, sliderSpecs);
                addSlider(act, app, pad, pGlass, FloatingBarStyle.Slider.REFRACTION, "折射强度", style, preview, sliders, sliderSpecs);
            }
            addSlider(act, app, pad, pGlass, FloatingBarStyle.Slider.TINT, "底色浓度", style, preview, sliders, sliderSpecs);
            if (Build.VERSION.SDK_INT >= 33) {
                addSlider(act, app, pad, pGlass, FloatingBarStyle.Slider.HIGHLIGHT, "高光强度", style, preview, sliders, sliderSpecs);
                addSlider(act, app, pad, pGlass, FloatingBarStyle.Slider.SHADOW, "阴影强度", style, preview, sliders, sliderSpecs);
                addToggle(act, app, pad, pGlass, FloatingBarStyle.Toggle.TILT, "重力感应高光", style, preview, toggles, toggleSpecs);
            }

            LinearLayout pMotion = new LinearLayout(act);
            pMotion.setOrientation(LinearLayout.VERTICAL);
            addSlider(act, app, pad, pMotion, FloatingBarStyle.Slider.SPEED, "切换速度", style, preview, sliders, sliderSpecs);
            addSlider(act, app, pad, pMotion, FloatingBarStyle.Slider.DRAG, "拖动手感", style, preview, sliders, sliderSpecs);
            addToggle(act, app, pad, pMotion, FloatingBarStyle.Toggle.PRESS, "按压缩放", style, preview, toggles, toggleSpecs);
            addToggle(act, app, pad, pMotion, FloatingBarStyle.Toggle.HAPTICS, "触感震动", style, preview, toggles, toggleSpecs);

            controlsBox.addView(SettingsWidgets.highlightSelectorRow(act, pad,
                Arrays.asList(
                    new SettingsWidgets.SelectorOption<>("布局", pLayout),
                    new SettingsWidgets.SelectorOption<>("玻璃", pGlass),
                    new SettingsWidgets.SelectorOption<>("动效", pMotion)
                ),
                pLayout,
                active -> {
                    pLayout.setVisibility(active == pLayout ? View.VISIBLE : View.GONE);
                    pGlass.setVisibility(active == pGlass ? View.VISIBLE : View.GONE);
                    pMotion.setVisibility(active == pMotion ? View.VISIBLE : View.GONE);
                }
            ));
            pGlass.setVisibility(View.GONE);
            pMotion.setVisibility(View.GONE);
            controlsBox.addView(pLayout);
            controlsBox.addView(pGlass);
            controlsBox.addView(pMotion);
            controlsBox.setVisibility(initialFbOn ? View.VISIBLE : View.GONE);
            body.addView(controlsBox);
            body.addView(SettingsWidgets.divider(act, pad));
        }

        // Badge section (all 3 apps!)
        body.addView(SettingsWidgets.sectionTitle(act, pad, "标签与角标"));
        body.addView(SettingsWidgets.switchRow(act, pad,
            "隐藏底栏红点与气泡角标", "移除消息数等底栏提醒角标",
            true, PrefsStore.getBool(app, State.KEY_HIDE_TAB_BADGE, false), true,
            null, null, null, null, null,
            v -> PrefsStore.putBool(app, State.KEY_HIDE_TAB_BADGE, v)).row);

        // Discovered tabs 2-column grid (all 3 apps!)
        List<String> tabs = tabAdapter.discoveredTabs();
        if (!tabs.isEmpty()) {
            body.addView(SettingsWidgets.divider(act, pad));
            body.addView(SettingsWidgets.sectionTitle(act, pad, "隐藏底栏标签"));
            int cols = (act.getResources().getConfiguration().screenWidthDp >= 340
                && act.getResources().getConfiguration().fontScale <= 1.15f) ? 2 : 1;
            LinearLayout gridRow = null;
            for (int i = 0; i < tabs.size(); i++) {
                String t = tabs.get(i);
                boolean prot = tabAdapter.isProtected(t);
                SettingsWidgets.SwitchRowHandle[] hRef = new SettingsWidgets.SwitchRowHandle[1];
                hRef[0] = SettingsWidgets.switchRow(act, pad,
                    t, prot ? "核心保护" : null,
                    true, !prot && tabAdapter.isHidden(t), !prot,
                    null, null, null, null, null,
                    hide -> {
                        if (hide && countVisibleTabs(tabAdapter, tabs) <= 1 && !tabAdapter.isHidden(t)) {
                            hRef[0].setCheckedSilent(false);
                            Toast.makeText(act, "请至少保留一个底栏标签", Toast.LENGTH_SHORT).show();
                            return;
                        }
                        tabAdapter.setHidden(t, hide);
                    });
                if (cols == 2) {
                    if (i % 2 == 0) {
                        gridRow = new LinearLayout(act);
                        gridRow.setOrientation(LinearLayout.HORIZONTAL);
                        body.addView(gridRow);
                    }
                    LinearLayout.LayoutParams cellLp = new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                    if (i % 2 == 1) cellLp.leftMargin = Math.round(14 * d);
                    gridRow.addView(hRef[0].row, cellLp);
                } else {
                    body.addView(hRef[0].row);
                }
            }
        } else {
            body.addView(SettingsWidgets.divider(act, pad));
            UiStyle.Tokens tokens = UiStyle.tokens(act);
            TextView tip = new TextView(act);
            tip.setText("返回首页浏览一次底栏后，此处将自动列出可隐藏标签。");
            tip.setTextSize(12.5f);
            tip.setTextColor(tokens.textMuted);
            tip.setPadding(0, Math.round(8 * d), 0, Math.round(4 * d));
            body.addView(tip);
        }

        if (previewRef[0] != null) {
            final FloatingBarPreview pv = previewRef[0];
            scroll.setOnScrollChangeListener((v, sx, sy, osx, osy) -> pv.updateViewport());
        }

        AlertDialog.Builder b = new AlertDialog.Builder(act, UiStyle.dialogTheme(act))
            .setTitle("底栏定制")
            .setView(scroll)
            .setNeutralButton("重置外观", null)
            .setPositiveButton("完成", null);

        AlertDialog dlg = b.create();
        dlgRef[0] = dlg;
        track(dlg);
        dlg.setOnDismissListener(dd -> {
            for (SettingsWidgets.SliderHandle sh : sliders) sh.flush();
            if (previewRef[0] != null) previewRef[0].close();
        });
        SettingsWidgets.showSubDialog(dlg, d, true);
        Button nb = dlg.getButton(AlertDialog.BUTTON_NEUTRAL);
        if (nb != null) {
            nb.setVisibility(initialFbOn ? View.VISIBLE : View.GONE);
            nb.setOnClickListener(v -> {
                FloatingBarStyle.resetPrefs(app);
                style[0] = FloatingBarStyle.defaults();
                for (int i = 0; i < sliders.size(); i++) {
                    sliders.get(i).setValue(sliderSpecs.get(i).initial);
                }
                for (int i = 0; i < toggles.size(); i++) {
                    toggles.get(i).setCheckedSilent(toggleSpecs.get(i).initial);
                }
                if (previewRef[0] != null) previewRef[0].update(style[0]);
                Toast.makeText(act, "已恢复默认液态玻璃参数", Toast.LENGTH_SHORT).show();
            });
        }
    }

    private static int countVisibleTabs(TabBarAdapter adapter, List<String> tabs) {
        int c = 0;
        for (String t : tabs) {
            if (!adapter.isHidden(t)) c++;
        }
        return c;
    }

    private static void addSlider(
        Activity act, Context app, int pad, LinearLayout parent,
        FloatingBarStyle.Slider spec, String label,
        FloatingBarStyle[] styleRef, FloatingBarPreview preview,
        List<SettingsWidgets.SliderHandle> outHandles, List<FloatingBarStyle.Slider> outSpecs
    ) {
        SettingsWidgets.SliderHandle h = SettingsWidgets.sliderRow(
            act, pad, label, spec.min, spec.max, styleRef[0].get(spec),
            v -> v + spec.unit);
        h.setPreview(v -> {
            styleRef[0] = styleRef[0].withSlider(spec, v);
            preview.update(styleRef[0]);
        });
        h.setOnCommit(v -> PrefsStore.putInt(app, spec.key, v));
        parent.addView(h.row);
        outHandles.add(h);
        outSpecs.add(spec);
    }

    private static void addToggle(
        Activity act, Context app, int pad, LinearLayout parent,
        FloatingBarStyle.Toggle spec, String label,
        FloatingBarStyle[] styleRef, FloatingBarPreview preview,
        List<SettingsWidgets.SwitchRowHandle> outHandles, List<FloatingBarStyle.Toggle> outSpecs
    ) {
        SettingsWidgets.SwitchRowHandle h = SettingsWidgets.switchRow(act, pad,
            label, null, true, styleRef[0].get(spec), true,
            null, null, null, null, null,
            v -> {
                styleRef[0] = styleRef[0].withToggle(spec, v);
                PrefsStore.putBool(app, spec.key, v);
                preview.update(styleRef[0]);
            });
        parent.addView(h.row);
        outHandles.add(h);
        outSpecs.add(spec);
    }

    private static void showPhotosDialog(Activity act) {
        PhotoOriginExtractor.ItemImages latest = PhotoOriginExtractor.getLatest();
        if (latest == null || latest.urls.isEmpty()) {
            Toast.makeText(act, "请先打开任意商品详情页", Toast.LENGTH_SHORT).show();
            return;
        }
        StringBuilder sb = new StringBuilder();
        sb.append("商品 ID: ").append(latest.itemId).append('\n');
        for (int i = 0; i < latest.urls.size(); i++) {
            sb.append(i + 1).append(". ").append(latest.urls.get(i)).append('\n');
        }
        showTextDialog(act, "商品原图链接 (" + latest.urls.size() + " 张)", sb.toString(), true);
    }

    private static void showLogsDialog(Activity act) {
        List<String> lines = State.recentLogs();
        StringBuilder sb = new StringBuilder();
        int start = Math.max(0, lines.size() - 100);
        for (int i = start; i < lines.size(); i++) sb.append(lines.get(i)).append('\n');
        showTextDialog(act, "PureShop 运行日志", sb.length() == 0 ? "（暂无日志）" : sb.toString(), true);
    }

    private static void showResetConfirmDialog(Activity act, Context app, HostApp host) {
        float d = act.getResources().getDisplayMetrics().density;
        AlertDialog dlg = new AlertDialog.Builder(act, UiStyle.dialogTheme(act))
            .setTitle("重置模块设置")
            .setMessage("确定要清空 " + host.labelZh + " 中的全部 PureShop 自定义配置并重启吗？")
            .setPositiveButton("重置并重启", (dd, w) -> {
                PrefsStore.clearAll(app);
                State.captureEnabled.set(false);
                State.captureAll.set(false);
                restartHost(act);
            })
            .setNegativeButton("取消", null)
            .create();
        track(dlg);
        SettingsWidgets.showSubDialog(dlg, d, true);
    }

    public static void showTextDialog(Activity act, String title, String content, boolean copyBtn) {
        float d = act.getResources().getDisplayMetrics().density;
        UiStyle.Tokens tokens = UiStyle.tokens(act);
        TextView tv = new TextView(act);
        tv.setTextSize(11.5f);
        tv.setTypeface(Typeface.MONOSPACE);
        tv.setTextColor(tokens.textPrimary);
        tv.setTextIsSelectable(true);
        tv.setLineSpacing(2f * d, 1f);
        tv.setPadding(Math.round(18 * d), Math.round(10 * d), Math.round(18 * d), Math.round(10 * d));
        tv.setText(content);
        AlertDialog.Builder b = new AlertDialog.Builder(act, UiStyle.dialogTheme(act))
            .setTitle(title)
            .setView(SettingsWidgets.scrollWrap(act, tv))
            .setPositiveButton("关闭", null);
        if (copyBtn) {
            b.setNeutralButton("复制", (dd, w) -> {
                try {
                    ClipboardManager cm = (ClipboardManager) act.getSystemService(Context.CLIPBOARD_SERVICE);
                    if (cm != null) cm.setPrimaryClip(ClipData.newPlainText(title, content));
                    Toast.makeText(act, "已复制到剪贴板", Toast.LENGTH_SHORT).show();
                } catch (Throwable ignored) {}
            });
        }
        AlertDialog dlg = b.create();
        track(dlg);
        SettingsWidgets.showSubDialog(dlg, d, true);
    }

    private static void clearSelectionOnOutsideTap(Window window, View focusTarget) {
        Window.Callback orig = window.getCallback();
        if (orig == null) return;
        window.setCallback(new WindowCallbackWrapper(orig) {
            @Override public boolean dispatchTouchEvent(MotionEvent ev) {
                if (ev.getActionMasked() == MotionEvent.ACTION_DOWN) {
                    View f = window.getCurrentFocus();
                    if (f instanceof TextView && ((TextView) f).isTextSelectable()) {
                        Rect r = new Rect();
                        f.getGlobalVisibleRect(r);
                        if (!r.contains((int) ev.getX(), (int) ev.getY())) {
                            focusTarget.requestFocus();
                            CharSequence tx = ((TextView) f).getText();
                            if (tx instanceof Spannable) Selection.removeSelection((Spannable) tx);
                        }
                    }
                }
                return super.dispatchTouchEvent(ev);
            }
        });
    }

    private static String healthBadgeText() {
        int ok = 0, total = 0;
        for (HookState.Feature f : HookState.all()) {
            ok += f.installed.size();
            total += f.installed.size() + f.failed.size();
        }
        return ok + " / " + total;
    }

    private static CharSequence emphasizeHealthBadge(String text, UiStyle.Tokens tokens) {
        int slash = text.indexOf('/');
        if (slash <= 0) return text;
        SpannableString ss = new SpannableString(text);
        int color = HookState.brokenSummary().isEmpty() ? tokens.success : tokens.danger;
        ss.setSpan(new ForegroundColorSpan(color), 0, slash, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return ss;
    }

    private static String hostVersionName(Context ctx) {
        try {
            return ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0).versionName;
        } catch (Throwable ignored) {
            return "未知";
        }
    }

    public static void restartHost(Activity act) {
        try {
            Intent launch = act.getPackageManager().getLaunchIntentForPackage(act.getPackageName());
            if (launch != null) {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                act.startActivity(launch);
            }
            act.finishAffinity();
        } catch (Throwable ignored) {}
        MAIN.postDelayed(() -> Process.killProcess(Process.myPid()), 150);
    }

    private static class WindowCallbackWrapper implements Window.Callback {
        private final Window.Callback w;
        WindowCallbackWrapper(Window.Callback w) { this.w = w; }
        @Override public boolean dispatchKeyEvent(android.view.KeyEvent e) { return w.dispatchKeyEvent(e); }
        @Override public boolean dispatchKeyShortcutEvent(android.view.KeyEvent e) { return w.dispatchKeyShortcutEvent(e); }
        @Override public boolean dispatchTouchEvent(MotionEvent e) { return w.dispatchTouchEvent(e); }
        @Override public boolean dispatchTrackballEvent(MotionEvent e) { return w.dispatchTrackballEvent(e); }
        @Override public boolean dispatchGenericMotionEvent(MotionEvent e) { return w.dispatchGenericMotionEvent(e); }
        @Override public boolean dispatchPopulateAccessibilityEvent(android.view.accessibility.AccessibilityEvent e) { return w.dispatchPopulateAccessibilityEvent(e); }
        @Override public View onCreatePanelView(int f) { return w.onCreatePanelView(f); }
        @Override public boolean onCreatePanelMenu(int f, android.view.Menu m) { return w.onCreatePanelMenu(f, m); }
        @Override public boolean onPreparePanel(int f, View v, android.view.Menu m) { return w.onPreparePanel(f, v, m); }
        @Override public boolean onMenuOpened(int f, android.view.Menu m) { return w.onMenuOpened(f, m); }
        @Override public boolean onMenuItemSelected(int f, android.view.MenuItem i) { return w.onMenuItemSelected(f, i); }
        @Override public void onWindowAttributesChanged(android.view.WindowManager.LayoutParams a) { w.onWindowAttributesChanged(a); }
        @Override public void onContentChanged() { w.onContentChanged(); }
        @Override public void onWindowFocusChanged(boolean h) { w.onWindowFocusChanged(h); }
        @Override public void onAttachedToWindow() { w.onAttachedToWindow(); }
        @Override public void onDetachedFromWindow() { w.onDetachedFromWindow(); }
        @Override public void onPanelClosed(int f, android.view.Menu m) { w.onPanelClosed(f, m); }
        @Override public boolean onSearchRequested() { return w.onSearchRequested(); }
        @Override public boolean onSearchRequested(android.view.SearchEvent e) { return w.onSearchRequested(e); }
        @Override public android.view.ActionMode onWindowStartingActionMode(android.view.ActionMode.Callback c) { return w.onWindowStartingActionMode(c); }
        @Override public android.view.ActionMode onWindowStartingActionMode(android.view.ActionMode.Callback c, int t) { return w.onWindowStartingActionMode(c, t); }
        @Override public void onActionModeStarted(android.view.ActionMode m) { w.onActionModeStarted(m); }
        @Override public void onActionModeFinished(android.view.ActionMode m) { w.onActionModeFinished(m); }
    }
}
