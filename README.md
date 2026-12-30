# TaoCoinX（淘宝净化与增强模块）

基于现代 **`libxposed API 102`** 开发的淘宝（`com.taobao.taobao`）净化、界面精简、隐私控制与热重载诊断模块，支持免重启热重载（`autoHotReload=true`）。

> 本模块不包含任何自动领奖/协议重放/广告结算伪造代码；旧版调试用的 `MtopCaller.java` 已移除。

## 功能概览

| 模块 | 类 | 挂载目标（淘宝 `10.70.30` 实测） | 默认状态 |
| --- | --- | --- | --- |
| 开屏广告拦截 | `SplashBlocker` | `com.taobao.mmad.TopShowBootImage`（`onStart`/`onCreateView`/`onViewShown`/`onDownload`） | 开 |
| 摇一摇拦截 | `SplashBlocker` | `com.alibaba.ability.impl.sensor.listener.ShakeListener#onSensorChanged`（共享监听器，可能影响正常摇一摇） | 关 |
| 后台更新弹窗拦截 | `UpgradeBlocker` | `com.taobao.update.apk.ApkUpdateContext#skipUpdate`（仅跳过 `background=true` 且非强制更新） | 开 |
| PopLayer 弹窗管理 | `PopLayerGuard` | `com.alibaba.poplayer.trigger.BaseTriggerService#createLayerAndAddRequest`（记录来源 + 可选关键词拦截） | 关 |
| 我的淘宝净化 | `MyTaobaoCleaner` | `BasementDataMode` / `MtbPagerAdapter` / `MTBBasementFrameLayout`（隐藏「推荐」`feeds` 与「社区广场」`xProject`，双开隐藏时自动折叠高度为 0） | 开 |
| 首页返回刷新禁用 | `HomeBackGuard` | `SmartBackRefreshServiceImpl#enable*Refresh` + `tb.s33#a`（阻止返回首页自动刷新信息流） | 开 |
| 首页返回确认弹窗 | `HomeBackGuard` | `TaoAppExitServiceImpl#exitBy2Click`（返回一次弹「刷新 / 取消」并提示再次返回退出淘宝；兼容三键与 Android 17 预测性返回手势） | 开 |
| 底栏 Tab 精简 | `TabBarCleaner` | `NavigationTabIndicatorView`（`updateStyle`/`setForegroundView`/重绘钩子）+ `TBFragmentTabHost` + `TabIconDisplayManager` / `LTVTabIconManager`（阻断动态前景图标与「视频」Tab 独立 `ViewAnimator` 悬浮容器） | 可选 |
| 底栏红点/角标隐藏 | `TabBarCleaner` | `NavigationTabIndicatorView#updateMessageViewVisibility` | 关 |
| UT 统计上报拦截 | `TrackerBlocker` | `com.ut.mini.UTTracker`（`send`/`sendLog`） | 关 |
| UTDID 指纹上传拦截 | `TrackerBlocker` | `com.ta.audid.upload.UtdidUploadTask`（只断上传，不动读取） | 关 |
| 商品详情原图提取 | `PhotoOriginExtractor` | 复用 `MtopFinishEvent` 只读旁路（零额外挂载点，支持查看与复制 CDN 原图链接） | 开 |
| MTOP / WindVane 只读诊断 | `MtopSpyHook` | `Mtop` / `MtopBuilder` / `AbstractNetworkConverter` / `MtopFinishEvent` / `MtopWVPlugin`（响应上限 256 KB，敏感头脱敏） | 关 |
| 应用内悬浮球面板 | `FloatingEntry` / `SettingsDialogs` | 参考 `PureDuPan` 的双层卡片设置界面（支持跟随系统/浅色/深色主题、弹窗毛玻璃背景模糊、父弹窗渐变遮罩、22dp 圆角卡片、连点版本号 5 次解锁只读抓包诊断；关闭悬浮球后仍可长按「我的淘宝」右上角「设置」打开） | 开 |
| 悬浮液态玻璃底栏 | `FloatingBarController` / `GlassRenderer` / `FloatingBarPreview` | Android 13+ 基于 AGSL `RuntimeShader` + `RenderEffect` + `RenderNode` 实现模糊、SDF 折射、色散、定向高光、重力感应光照与弹簧拖拽切换（内置实时预览与「布局 / 玻璃 / 动效」调节面板，低版本自动降级为半透明磨砂） | 可选 |
| 挂载点健康度监控 | `HookState` | 四级统计：`reg` / `entry` / `hit` / `total`（跨重启持久化 + `CRITICAL` / `SILENT` 标记） | 常驻 |

## 构建方式

无需 Android SDK 或 Gradle（JDK 17+ 与 Python 3 即可）：

```bash
python3 tools/build.py
```

产物位于 `build/TaoCoinX.apk`，签名密钥保存在 `tools/local.jks`（已加入 `.gitignore`，覆盖安装与热重载需保持同一签名）。

## 调试命令（受随机 token 保护）

读取宿主私有目录下的 `cmd_token` 后通过广播查询健康度：

```bash
adb shell su -c cat /data/data/com.taobao.taobao/files/taocoinx/cmd_token
adb shell am broadcast -a io.github.huyang.taocoinx.CMD -p com.taobao.taobao --es token <TOKEN> --es cmd HEALTH
adb shell su -c cat /data/data/com.taobao.taobao/files/taocoinx/last_cmd_result.json
```

支持的命令：`STATUS` / `HEALTH`、`TABS`、`HIDE_TAB`、`POP_RECENT`、`PHOTO_LATEST`、`SET_PREF`、`CLEAR_CAPTURE`。

## 真机验证记录（`RMX5200` / Android 17 / LSPosed `v2.2.3 (7992)` / 淘宝 `10.70.30`）

- `v0.4.1` UI 与液态玻璃：`PureDuPan` 风格双层卡片设置界面与 Android 13+ AGSL 液态玻璃底栏/预览/毛玻璃弹窗背景均已在真机验证（`hooks=79`，`broken=""`，无 `GlassRenderer` 降级报错）
- 挂载点（`v0.3.4`）：`79/79` 全部成功，`broken=""`（`tabbar` `34/34`）
- `libxposed API 102` 免重启热重载：`0.2.0` -> `0.2.1` -> `0.3.0` 及 `0.3.3` -> `0.3.4` 实测 `onHotReloaded #1` 生效并重新挂载全部钩子
- 首页返回刷新禁用与弹窗：`back_refresh` 累计命中 `79` 次，`back_dialog` 已实测触发
- 我的淘宝净化：`mytaobao`（`7/7`）已实测跳过挂载并隐藏推荐/社区广场（累计 `7` 次，无闪退）
- 底栏 Tab 动态发现：`["首页","视频","消息","购物车","我的淘宝"]`，隐藏「视频」已拦截 `mIconForegroundView`、角标刷新，并覆盖 `TabIconDisplayManager`（17 个 `void` 入口 + 2 个 `View` 构造入口，实机已命中 `turbo_G/0`）与 `TBFragmentTabHost` 同级 `FrameLayout`/`ViewAnimator` 悬浮容器隐藏
