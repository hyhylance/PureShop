# PureShop（多购物平台净化与液态玻璃增强模块）

由 `TaoCoinX` 演进重构而来的多购物平台 LSPosed 模块（包名 `io.github.huyang.pureshop`），基于现代 **`libxposed API 102`** 开发，支持免重启热重载（`autoHotReload=true`）。

- **多应用调度架构**：参考 [MapAdKiller](https://github.com/ldxm666/MapAdKiller)，单一入口 `io.github.huyang.pureshop.core.MainEntry` 按宿主包名分发至隔离的 `host/taobao`、`host/jd`、`host/pdd` 模块，并跳过推送/崩溃等子进程。
- **UI 与液态玻璃交互**：参考 [PureDuPan](https://github.com/xiyunmn/PureDuPan)，采用双层卡片设置界面、自绘 `PureToggleView` 胶囊开关（规避宿主主题差异，如京东 `720dpi` 下原生 `Switch` 退化为文字）、跟随系统/浅色/深色主题、Android 12+ 弹窗毛玻璃模糊与高光边框、液态玻璃悬浮球，以及 **淘宝 / 京东 / 拼多多三端通用的 Android 13+ AGSL 液态玻璃悬浮底栏**（含实时预览与防 `RenderNode` 循环采样保护）。
- **语言与构建说明**：本机未安装 Android SDK / Gradle / `kotlinc`，因此沿用 **纯 Java 17 零 SDK 构建链**（`javac 17` → `D8` → 自研 AXML/ARSC → `uber-apk-signer`），无需依赖重型工具链即可数秒出包。

> 本模块不包含任何自动领奖、协议重放或广告结算伪造代码。

## 支持宿主与功能概览

### 1. 淘宝 (`com.taobao.taobao` `10.70.30`)

沿用原 `TaoCoinX v0.4.2` 全部已验证功能：

| 模块 | 类 | 挂载目标 / 说明 | 默认状态 |
| --- | --- | --- | --- |
| 开屏广告 / 摇一摇拦截 | `SplashBlocker` | `TopShowBootImage` / `ShakeListener#onSensorChanged` | 开 / 关 |
| 后台更新弹窗拦截 | `UpgradeBlocker` | `ApkUpdateContext#skipUpdate`（保留强制与手动更新） | 开 |
| PopLayer 弹窗管理 | `PopLayerGuard` | `BaseTriggerService#createLayerAndAddRequest`（记录来源 + 关键词拦截） | 关 |
| 我的淘宝净化 | `MyTaobaoCleaner` | 隐藏「推荐」`feeds` 与「社区广场」`xProject`，长按右上角「设置」打开模块面板 | 开 |
| 首页返回交互 | `HomeBackGuard` | 禁用返回首页自动刷新 + 首次返回弹「刷新 / 取消」并提示再次返回退出 | 开 |
| 底栏精简 & 液态玻璃 | `TabBarCleaner` / `FloatingBarController` | 隐藏「视频」及其 `ViewAnimator` 悬浮层、红点角标隐藏、AGSL 液态玻璃悬浮底栏 | 可选 |
| UT / UTDID 隐私拦截 | `TrackerBlocker` | 阻断 `UTTracker` 与 `UtdidUploadTask` 上报 | 关 |
| 商品原图提取 / 只读抓包 | `PhotoOriginExtractor` / `MtopSpyHook` | 复用 `MtopFinishEvent` 只读旁路（连点版本号 5 次解锁抓包诊断） | 开 / 关 |

### 2. 京东 (`com.jingdong.app.mall` `16.3.0`, `versionCode=103289`)

| 模块 | 类 | 挂载目标 / 说明 | 默认状态 |
| --- | --- | --- | --- |
| 开屏 / 更新 / 摇一摇 / 弹窗 | `JdPurifier` | `ADActivity`、`BaseSplashView`、`UpdateInitialization`（弹窗/浮层/红点）、`HomeShakeCtrl`、`RecommendXPoplayer` | 开 / 开 / 关 / 关 |
| 我的京东净化 | `JdMineCleaner` | 分项隐藏「我的」页 **`推荐` / `潮流好货` / `点评`**（全选隐藏时折叠整个 `PersonalRecommendContentLayout` 并跳过请求）；长按右上角「设置」（`id=cb`）打开模块面板 | 开 |
| 消息页上拉选项框隐藏 | `JdMessageCleaner` | 完整隐藏「消息」页底部可上拉选项框（`ResizableView`、`RecommendFloatWidget`、`RecommendContentTabWidget`、`RecommendChildFrameLayout`，包含「推荐」「奶茶杏色男T恤」等热词与推荐流） | 开 |
| 首页返回确认弹窗 | `JdHomeBackGuard` | 拦截 `MainFrameActivity#onKeyDown`（`JDHomeFragment`），弹「刷新 / 取消」并提示再次返回退出京东；「刷新」触发列表回顶与刷新；支持「取消下拉刷新」 | 开 |
| 底栏精简、角标与液态玻璃 | `JdTabBarCleaner` / `FloatingBarController` | 动态发现并隐藏 `AiNavigationButton`（保护「首页」「我的」，隐藏后自动重排其余标签占满底栏）、隐藏 `AiRedPointView` 角标、可选隐藏「东东AI入口」、支持 AGSL 液态玻璃悬浮底栏（含实时预览） | 可选 |

### 3. 拼多多 (`com.xunmeng.pinduoduo` `8.38.0`, `versionCode=83800`)

| 模块 | 类 | 挂载目标 / 说明 | 默认状态 |
| --- | --- | --- | --- |
| 开屏 / 弹窗拦截 | `PddPurifier` | `SplashConfig#getShowTimes` 置零、`PopupManager`（记录来源 + 关键词/全拦截） | 开 / 关 |
| 个人中心净化 | `PddPersonalCleaner` | 隐藏「个人中心」底部商品推荐（`SpringListView` 内 `ScrollSpeedOptProductListView` 容器）及中部「广告图」横幅；长按网格中的「设置」打开模块面板 | 开 |
| 聊天/消息页商品推荐隐藏 | `PddChatCleaner` | 隐藏「聊天」页底部商品推荐（`ChatParentProductListView` 内 `ScrollSpeedOptProductListView` 容器）并禁用嵌套上拉，完整保留全部聊天会话 | 开 |
| 首页返回确认弹窗 | `PddHomeBackGuard` | 拦截 `MainFrameActivity#onBackPressed` / `HomeFragment#onBackPressed` / `onKeyDown`（严格校验首页根栈），弹「刷新 / 取消」并提示再次返回退出拼多多；「刷新」调用 `onBottomDoubleTap` 与列表回顶；支持「取消下拉刷新」 | 开 |
| 底栏精简、角标与液态玻璃 | `PddTabBarCleaner` / `FloatingBarController` | 动态发现并隐藏 `PddTabView` / `TabRelativeLayout`（保护「首页」「个人中心」）、隐藏 `HomeTextView` 角标与红点、拦截 `PddTabView#e/#o` 白底绘制以启用透明 AGSL 液态玻璃悬浮底栏（含实时预览） | 可选 |

### 4. 美团 (`com.sankuai.meituan` `12.71.402`, `versionCode=1200710402`)

| 模块 | 类 | 挂载目标 / 说明 | 默认状态 |
| --- | --- | --- | --- |
| 开屏 / 弹窗 / 下拉刷新 | `MeituanPurifier` | `MTSplashAd#showAd`、`MSCPopupFragment`、`PullToRefreshView` | 开 / 关 / 关 |
| 购物车与我的推荐隐藏 | `MeituanMineCartCleaner` | 隐藏「我的」（`MRNXTabFragment` RN Fabric）及「购物车」（`MSCTabFragment`）底部商品推荐；长按「我的」右上角「设置」打开模块面板 | 开 |
| 首页返回确认弹窗 | `MeituanHomeBackGuard` | 拦截 `MainActivity#onBackPressed`（严格校验 `HomepageMbcFragment` 根栈） | 开 |
| 底栏精简 & 液态玻璃 | `MeituanTabBarCleaner` / `FloatingBarController` | 动态发现并隐藏 `TabBlockV2` / `PTLinearLayout` 标签、角标隐藏、AGSL 液态玻璃悬浮底栏 | 可选 |

### 5. 淘宝闪购 (`me.ele` `12.12.39`, `versionCode=1634`)

| 模块 | 类 | 挂载目标 / 说明 | 默认状态 |
| --- | --- | --- | --- |
| 开屏 / 弹窗 / 下拉刷新 | `ElePurifier` / `EleMineCleaner` | `SplashFrameLayout` + `mtop.alsc.eleme.bootup.screen.data.get`、`elepoplayer` + `mtop.alsc.eleme.homepage.popup`、`TMSEmbedSwipeRefreshWrapperLayout` / `EMSwipeRefreshLayout` | 开 / 关 / 关 |
| 我的页面商品推荐隐藏 | `EleMineCleaner` | 仅在 `PersonalCenterWeexFragment` 可见期间清空 `mtop.relationrecommend.*` 推荐响应，不影响首页推荐 | 开 |
| 首页返回不刷新 | 设置页置灰显示 | 淘宝闪购原生返回首页不会自动刷新，开关置灰并提示「已默认支持」 | 默认支持 |
| 首页返回确认弹窗 | `EleHomeBackGuard` | 拦截 `Launcher#onBackPressed`（严格校验 `HomeTMSFragment` 根栈） | 开 |
| 底栏精简 & 液态玻璃 | `EleTabBarCleaner` / `FloatingBarController` | 拦截 `HomeTab` 标签与角标/气泡/强运营图标、AGSL 液态玻璃悬浮底栏 | 可选 |

## 从 TaoCoinX 迁移

由于模块包名已由 `io.github.huyang.taocoinx` 变更为 `io.github.huyang.pureshop`：
1. 安装 `build/PureShop.apk`。
2. 在 LSPosed 管理器中 **停用或卸载旧版 `TaoCoinX`**。
3. 启用 **`PureShop`** 并确认作用域已勾选 `淘宝`、`京东`、`拼多多`、`美团`、`淘宝闪购`。
4. 重启对应应用即可生效（各宿主独立保存在 `<filesDir>/pureshop/prefs.json`）。

## 构建方式

```bash
python3 tools/build.py
```

产物位于 `build/PureShop.apk`，签名密钥保存在 `tools/local.jks`（已加入 `.gitignore`）。

## 调试命令（受随机 token 保护）

将 `<PKG>` 替换为 `com.taobao.taobao`、`com.jingdong.app.mall` 或 `com.xunmeng.pinduoduo`：

```bash
adb shell su -c cat /data/data/<PKG>/files/pureshop/cmd_token
adb shell am broadcast -a io.github.huyang.pureshop.CMD -p <PKG> --es token <TOKEN> --es cmd HEALTH
adb shell su -c cat /data/data/<PKG>/files/pureshop/last_cmd_result.json
```

支持的命令：`STATUS` / `HEALTH`、`TABS`、`HIDE_TAB`、`POP_RECENT`、`PHOTO_LATEST`（仅淘宝）、`SET_PREF`、`CLEAR_CAPTURE`。

## 参考项目

感谢以下开源项目提供的架构、UI 与实现思路参考：

- [MapAdKiller](https://github.com/ldxm666/MapAdKiller) — 多应用 LSPosed 单入口分发与作用域配置架构
- [PureDuPan](https://github.com/xiyunmn/PureDuPan) — 双层卡片设置界面、弹窗毛玻璃背景与 Android 13+ AGSL 液态玻璃悬浮底栏交互
- [TaobaoCoinAssistant](https://github.com/Doplars/TaobaoCoinAssistant) — 早期调研淘宝页面结构参考
- [uxian](https://github.com/TanCan1998/uxian) — 早期调研 LSPosed 模块工程结构参考
- [piggyhand-fish](https://github.com/Lotuszn/piggyhand-fish) — 早期调研 LSPosed 模块 Hook 实践参考

## 开源协议

本项目基于 [GNU General Public License v3.0 (GPL-3.0)](LICENSE) 协议开源。
