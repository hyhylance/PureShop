<div align="center">

<img src="docs/icon.png" width="128" height="128" alt="PureShop Icon" />

# PureShop

**轻量、纯净的多购物平台 LSPosed 净化与液态玻璃增强模块**

[![Version](https://img.shields.io/badge/Version-1.5.0-2563EB?style=flat-square)](https://github.com/hyhylance/PureShop/releases)
[![Build](https://img.shields.io/github/actions/workflow/status/hyhylance/PureShop/release.yml?style=flat-square&label=CI%20Build)](https://github.com/hyhylance/PureShop/actions)
[![API](https://img.shields.io/badge/libxposed-API%20102-0EA5E9?style=flat-square)](https://github.com/libxposed/api)
[![Hot Reload](https://img.shields.io/badge/Hot%20Reload-Supported-10B981?style=flat-square)](#特性亮点)
[![Apps](https://img.shields.io/badge/Supported%20Apps-5-6366F1?style=flat-square)](#支持平台与功能概览)
[![License](https://img.shields.io/badge/License-GPL--3.0-F59E0B?style=flat-square)](LICENSE)

支持 **淘宝 · 京东 · 拼多多 · 美团 · 淘宝闪购** 一站式净化与底栏液态玻璃美化

</div>

---

## 特性亮点

- **五大主流购物平台一站式支持**：单一模块同时适配淘宝、京东、拼多多、美团、淘宝闪购，各平台配置完全独立、互不干扰，且自动跳过推送等辅助子进程。
- **Android 13+ 液态玻璃悬浮底栏**：内置 AGSL 实时折射液态玻璃底栏，支持悬浮间距/圆角/折射参数调节、实时预览、滑动切换触感反馈，以及低版本半透明磨砂平滑降级。
- **现代化双层卡片设置面板**：跟随系统 / 浅色 / 深色主题自适应，支持 Android 12+ 弹窗毛玻璃模糊背景、高光边框与自定义液态玻璃悬浮球入口。
- **现代 libxposed API 102 与热重载**：原生支持免重启热重载与内置挂载健康度诊断，模块更新后无需重启手机即可生效。
- **克制、透明、纯净**：不包含任何自动领奖、协议重放或广告结算伪造逻辑，所有功能均可按平台自由开关。

---

## 支持平台与功能概览

> 下表中的「实测版本」为真机验证基准版本，其他相近版本通常亦可兼容。

### 1. 淘宝（实测版本 `10.70.30`）

| 功能项 | 功能说明 | 默认状态 |
| --- | --- | --- |
| 跳过开屏广告 / 屏蔽摇一摇 | 跳过冷热启动开屏广告，可选禁用摇一摇跳转 | 开 / 关 |
| 屏蔽更新弹窗 | 屏蔽后台静默更新弹窗，保留手动检查更新 | 开 |
| 弹窗管理与关键词拦截 | 记录弹窗来源，支持按关键词或全局屏蔽活动弹窗 | 关 |
| 我的淘宝净化 | 隐藏「我的淘宝」中的商品推荐流与「社区广场」 | 开 |
| 首页返回保护 | 禁止返回首页时自动刷新；在首页按返回弹出「刷新 / 取消」确认，再次返回退出 | 开 |
| 取消下拉刷新 | 阻止首页顶部下拉触发刷新，保留上拉加载更多 | 关 |
| 底栏定制与液态玻璃 | 隐藏「视频」等冗余标签与红点角标，支持液态玻璃悬浮底栏 | 可选 |
| 隐私上报拦截 | 可选阻断行为统计与设备标识上报，不影响正常浏览 | 关 |
| 商品详情原图提取 | 浏览商品详情时自动提取高清原图链接，支持一键查看与复制 | 开 |

### 2. 京东（实测版本 `16.3.0`）

| 功能项 | 功能说明 | 默认状态 |
| --- | --- | --- |
| 跳过开屏 / 屏蔽更新 / 摇一摇 / 弹窗 | 屏蔽开屏广告、更新提示弹窗与红点，可选禁用摇一摇与营销弹窗 | 开 / 开 / 关 / 关 |
| 我的京东净化 | 分项隐藏「我的」页面中的 **推荐 / 潮流好货 / 点评**，全选隐藏时自动折叠空白区域 | 开 |
| 消息页推荐栏隐藏 | 完整隐藏「消息」页面底部可上拉推荐面板与热词推荐流 | 开 |
| 取消进购物车自动刷新 | 切回购物车时阻止自动刷新，保留手动下拉刷新 | 关 |
| 首页返回确认弹窗 | 在首页按返回弹出「刷新 / 取消」，再次返回退出京东；子页面返回不受影响 | 开 |
| 取消下拉刷新 | 阻止列表顶部下拉触发刷新，保留上拉加载更多 | 关 |
| 底栏定制与液态玻璃 | 动态隐藏底栏冗余标签（自动重排居中）、隐藏角标与东东 AI 入口，支持液态玻璃悬浮底栏 | 可选 |

### 3. 拼多多（实测版本 `8.38.0`）

| 功能项 | 功能说明 | 默认状态 |
| --- | --- | --- |
| 跳过开屏 / 弹窗拦截 | 屏蔽启动开屏广告，支持弹窗来源记录与关键词/全局屏蔽 | 开 / 关 |
| 个人中心净化 | 隐藏「个人中心」底部的商品推荐流与中部广告横幅（支持分项开关） | 开 |
| 聊天页商品推荐隐藏 | 仅移除「聊天」页面底部的商品推荐流，完整保留全部聊天会话 | 开 |
| 首页返回确认弹窗 | 仅在首页根界面按返回时弹出「刷新 / 取消」，搜索等子页面正常返回首页 | 开 |
| 取消下拉刷新 | 阻止列表顶部下拉触发刷新，保留上拉加载更多 | 关 |
| 底栏定制与液态玻璃 | 动态隐藏底栏冗余标签与红点角标，支持透明背景液态玻璃悬浮底栏 | 可选 |

### 4. 美团（实测版本 `12.71.402`）

| 功能项 | 功能说明 | 默认状态 |
| --- | --- | --- |
| 跳过开屏 / 弹窗 / 取消下拉刷新 | 拦截启动开屏广告，可选屏蔽营销弹窗与禁用列表下拉刷新 | 开 / 关 / 关 |
| 隐藏购物车商品推荐 | 隐藏「购物车」页面底部的双列商品推荐流，完整保留已加购商品 | 开 |
| 隐藏我的页面商品推荐 | 隐藏「我的」页面底部的双列商品推荐流，完整保留订单、钱包与常用工具 | 开 |
| 首页返回确认弹窗 | 仅在首页根界面按返回时弹出「刷新 / 取消」，再次返回退出美团 | 开 |
| 底栏定制与液态玻璃 | 动态隐藏底栏冗余标签与角标，支持液态玻璃悬浮底栏 | 可选 |

### 5. 淘宝闪购（实测版本 `12.12.39`）

| 功能项 | 功能说明 | 默认状态 |
| --- | --- | --- |
| 跳过开屏 / 弹窗 / 取消下拉刷新 | 拦截开屏广告视图与接口，可选屏蔽弹窗与禁用列表下拉刷新 | 开 / 关 / 关 |
| 隐藏我的页面商品推荐 | 隐藏「我的」页面底部的推荐流与口味推荐卡片，保留会员、订单、钱包与功能入口 | 开 |
| 首页返回不刷新 | 淘宝闪购原生返回首页不会自动刷新，设置页标注「已默认支持」 | 默认支持 |
| 底栏定制与液态玻璃 | 支持隐藏「AI点外卖」等标签（同步屏蔽防误触）、隐藏角标气泡，支持液态玻璃悬浮底栏 | 可选 |

---

## 安装与使用

1. 前往 [Releases](https://github.com/hyhylance/PureShop/releases) 下载安装最新 APK（模块包名：`io.github.pureshop`）。
2. 在 **LSPosed** 管理器中启用 **PureShop**，并确认已勾选需要净化的目标应用：
   - 淘宝（`com.taobao.taobao`）
   - 京东（`com.jingdong.app.mall`）
   - 拼多多（`com.xunmeng.pinduoduo`）
   - 美团（`com.sankuai.meituan`）
   - 淘宝闪购（`me.ele`）
3. 重启对应的购物应用即可生效。
4. **打开模块设置面板**：
   - 点击屏幕边缘的 **液态玻璃悬浮球**；
   - 关闭悬浮球后，仍可在淘宝 / 京东 / 美团「我的」页面右上角长按 **「设置」**，或在拼多多「个人中心」长按 **「设置」** 打开面板。

---

## 构建与自动发布

本项目采用标准 **Android Gradle (Kotlin DSL)** 工程，并配置了 **GitHub Actions** 自动编译与 Release 发布：

- **本地构建**（需 JDK 17+ 与 Android SDK）：
  ```bash
  gradle :app:assembleRelease
  ```
- **GitHub Actions 自动发布**：
  - 每次推送到 `main` 分支自动编译并上传 APK 产物；
  - 推送版本标签（如 `git tag v1.5.0 && git push origin v1.5.0`）自动编译 Release APK 并发布至 GitHub Releases；
  - 可选在仓库 `Settings → Secrets → Actions` 中配置 `KEYSTORE_BASE64`、`KEYSTORE_PASSWORD`、`KEY_ALIAS`、`KEY_PASSWORD` 使用自定义签名证书。

---

## 致谢与参考

感谢以下开源项目在架构设计、交互视觉与实现思路上的启发：

- [MapAdKiller](https://github.com/ldxm666/MapAdKiller) — 多应用单入口分发与作用域设计参考
- [PureDuPan](https://github.com/xiyunmn/PureDuPan) — 双层卡片设置界面、弹窗毛玻璃与液态玻璃悬浮底栏视觉交互参考
- [TaobaoCoinAssistant](https://github.com/Doplars/TaobaoCoinAssistant) — 早期购物页面结构调研参考
- [uxian](https://github.com/TanCan1998/uxian) — LSPosed 模块工程实践参考
- [piggyhand-fish](https://github.com/Lotuszn/piggyhand-fish) — LSPosed 模块 Hook 实践参考

---

## 开源协议

本项目基于 [GNU General Public License v3.0 (GPL-3.0)](LICENSE) 协议开源。
