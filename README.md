# 🔐 SteamGuard

<p align="center">
  <img src="docs/images/steamguard-banner.svg" alt="SteamGuard：Steam 手机令牌、库存管理与社区市场工具" width="100%">
</p>

<div align="center">

**Android Steam 手机令牌、库存与社区市场工具**

[下载 2.6.42 APK](https://github.com/wifi-001/SteamGuard/releases/download/v2.6.42/SteamGuard-v2.6.42.apk) · [所有版本](https://github.com/wifi-001/SteamGuard/releases) · [问题反馈](https://github.com/wifi-001/SteamGuard/issues)

[![版本](https://img.shields.io/badge/version-2.6.42-4A90D9?style=flat-square)](https://github.com/wifi-001/SteamGuard/releases/tag/v2.6.42)
![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B-3DDC84?style=flat-square&logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-2.0.21-7F52FF?style=flat-square&logo=kotlin&logoColor=white)

</div>

SteamGuard 是一款使用 **Kotlin + Jetpack Compose** 编写的 Android 应用，把 Steam 手机令牌、账号资料、库存、在售管理、社区市场行情和交易确认集中在一个界面中。

> SteamGuard 是个人项目，与 Valve Corporation 没有关联。Steam、Steam Guard 及相关标识归 Valve 所有。

## 📱 实机画面

Android 实机截图按使用场景分组；图片以小尺寸预览并留出间距，点击任一缩略图可查看原始完整截图。账号及市场数据来自截图时页面，实际内容会随账号和市场变化。

### 🧭 主要标签页

<p align="center">
  <a href="docs/images/inventory.jpg"><img src="docs/images/inventory.jpg" alt="库存" width="190"></a>&nbsp;&nbsp;
  <a href="docs/images/market.jpg"><img src="docs/images/market.jpg" alt="在售" width="190"></a>&nbsp;&nbsp;
  <a href="docs/images/confirmations-list.jpg"><img src="docs/images/confirmations-list.jpg" alt="确认" width="190"></a>&nbsp;&nbsp;
  <a href="docs/images/account.jpg"><img src="docs/images/account.jpg" alt="账号" width="190"></a>
</p>

### 🔎 搜索、行情与物品操作

<p align="center">
  <a href="docs/images/market-search.jpg"><img src="docs/images/market-search.jpg" alt="市场搜索" width="190"></a>&nbsp;&nbsp;
  <a href="docs/images/sell-item.jpg"><img src="docs/images/sell-item.jpg" alt="物品行情" width="190"></a>&nbsp;&nbsp;
  <a href="docs/images/inventory-select.jpg"><img src="docs/images/inventory-select.jpg" alt="库存批量选择" width="190"></a>&nbsp;&nbsp;
  <a href="docs/images/sell-item-detail.jpg"><img src="docs/images/sell-item-detail.jpg" alt="物品上架" width="190"></a>
</p>

### 🔑 账号与登录流程

<p align="center">
  <a href="docs/images/devices.jpg"><img src="docs/images/devices.jpg" alt="登录设备管理" width="155"></a>&nbsp;&nbsp;
  <a href="docs/images/add-account-dialog.jpg"><img src="docs/images/add-account-dialog.jpg" alt="添加账号方式" width="155"></a>&nbsp;&nbsp;
  <a href="docs/images/redeem.jpg"><img src="docs/images/redeem.jpg" alt="扫码登录" width="155"></a>&nbsp;&nbsp;
  <a href="docs/images/login-request.jpg"><img src="docs/images/login-request.jpg" alt="待批准登录请求" width="155"></a>&nbsp;&nbsp;
  <a href="docs/images/redeem-dialog.jpg"><img src="docs/images/redeem-dialog.jpg" alt="兑换密钥" width="155"></a>
</p>

## 🧩 标签页与快捷操作

底部四个主标签会保留各自的浏览状态；再次点选当前标签还可触发页面快捷操作。

### 📦 库存

<img src="docs/images/inventory.jpg" alt="库存标签页实机截图" width="180">

按游戏与物品类型浏览 Steam 库存，显示物品图片、名称、数量和可用参考价。右上筛选入口打开游戏/物品分类；搜索框默认筛选本地库存。

**⚡ 快捷操作**
- 点击物品卡片选择多个物品，底部操作栏可批量进入上架页；按“取消”清除选择。
- 点击数量标记（×N）拆分堆叠；再次点击底部“库存”标签可合并本地拆分。
- 长按物品卡片打开只读行情。
- 点击搜索框旁的 ⇄ 按钮，或在库存页向左滑，切到 Steam 市场搜索；市场搜索页向右滑返回。
- 市场搜索空词时展示收藏；长按收藏卡片拖动排序，点击卡片看行情，点卡片右上角 × 取消收藏。

### 🏷️ 在售

<img src="docs/images/market.jpg" alt="在售标签页实机截图" width="180">

查看当前账号在 Steam 社区市场挂售的物品、数量、售价与预计到手价。

**⚡ 快捷操作**
- 点击卡片选择物品，使用底部“下架”批量撤下；支持“全选”。
- 点击顶部“合并”，或再次点击底部“在售”标签，在合并/分开展示间切换。
- 长按在售卡片查看物品行情；新上架或刷新出的条目会优先显示在列表顶部。

### ✅ 确认

<img src="docs/images/confirmations-list.jpg" alt="确认标签页实机截图" width="180">

集中查看 Steam 待处理的交易与市场确认请求，显示请求摘要、时间和物品信息。

**⚡ 快捷操作**
- 点击单条请求选择，使用“全选”快速选择当前列表；底部操作栏提供批量确认或拒绝。
- 再次点击底部“确认”标签切换同类请求的合并显示。
- 批量操作结束后列表及相关库存、在售数据按刷新策略更新。处理前请核对请求内容与对象。

### 👤 账号

<img src="docs/images/account.jpg" alt="账号标签页实机截图" width="180">

账号页展示 Steam 动态令牌、倒计时和账号资料，也集中放置验证器、设备与密钥工具。

**⚡ 快捷操作**
- 点击 5 位动态验证码复制；点资料字段旁的复制按钮复制 Steam ID、好友码等信息，敏感字段可切换显示/隐藏。
- 点击钱包余额旁的刷新入口更新余额；账号管理面板可切换账号，底部“+”添加账号。
- 工具箱可拷贝/导出 maFile、打开登录设备管理、兑换游戏密钥或钱包充值码。
- 登录设备页可刷新、退出单台或全部设备；待批准登录请求可查看设备信息后批准或拒绝。
- 账号没有验证器时，可从账号页进入添加/迁移 Steam Guard 验证器流程；按提示保存恢复码。

### 📈 行情与上架

库存、市场搜索、收藏和在售卡片都可进入物品行情。行情页支持切换可用的物品品质、查看买卖订单簿与 **1 周 / 1 月 / 1 年 / 全部**价格走势；右上角星标收藏当前品质。库存选中物品后点“上架”进入上架页，可查看预计到手价、从订单簿点选价格填入售价，并进行批量上架。

## 📥 下载与安装

1. 从[2.6.42 Release 页面](https://github.com/wifi-001/SteamGuard/releases/tag/v2.6.42)下载 `SteamGuard-v2.6.42.apk`，或使用上方直接下载链接。
2. 在 Android 设备上打开 APK 并按系统提示安装；首次侧载时，系统可能要求允许当前来源安装应用。
3. 应用最低支持 **Android 8.0（API 26）**，需要网络连接；相机权限仅用于扫码，可按需授予。

> 🖊️ **签名说明：**2.6.42 APK 使用 Android debug 签名，适合个人安装和测试。此类构建之间的签名可能不同；若更新安装提示签名冲突，请先备份账号令牌等资料，再卸载旧测试版后安装。长期分发应使用固定的 release keystore。

## 🆕 2.6.42 更新摘要

- 清理未使用代码并处理弃用 API。
- 优化若干界面细节。

## 🛠️ 本地构建

**环境：**JDK 17、Android SDK 35、Gradle 8.14。仓库未包含 Gradle Wrapper。

```bash
gradle :app:testDebugUnitTest :app:assembleRelease
```

生成的 APK：`app/build/outputs/apk/release/app-release.apk`。当前 `release` 构建配置仍使用 debug 签名且未开启混淆；正式分发前，请在 `app/build.gradle.kts` 中配置自己的签名并评估混淆设置。

## 🚀 创建 GitHub Release

仓库工作流 `.github/workflows/release.yml` 会在推送 `v*` 标签后运行单元测试、构建 APK 并附加到对应 Release。发布前先更新 `app/build.gradle.kts` 的 `versionName` 和 `versionCode`，然后执行：

```bash
git switch main
git pull --ff-only
git tag -a v2.6.43 -m "SteamGuard 2.6.43"
git push origin v2.6.43
```

将示例版本替换为实际发布版本。构建进度可在 GitHub Actions 查看；成功后到 Releases 检查 APK 附件。手动发布时，可在 **Releases → Draft a new release** 选择标签、填写说明并上传 APK。

## 🧱 开发与构建

应用源码、构建设置和自动发布工作流均位于本仓库。核心模块涵盖 Compose 界面、Steam 网络请求、账号会话、本地加密存储、库存、市场、交易确认与验证器管理；项目包含 **85 项 JVM 单元测试**。

## 🔒 数据与隐私

- 账号令牌、密码和缓存保存在应用私有目录，使用 Android Keystore 加密；应用未启用系统备份。卸载应用会移除本机数据，换机或卸载前请先妥善导出并保存恢复材料。
- 应用未集成广告或统计 SDK，也未配置自建后端；网络请求连接 Steam 相关服务。
- maFile、恢复码、密码、交易链接和 API Key 都属于敏感账号资料，请妥善保管。
- 相机权限用于扫描登录或确认二维码。

## 🗒️ 版本记录

| 版本 | 更新摘要 |
|---|---|
| **2.6.42** | 清理未使用代码、处理弃用 API、优化界面细节 |
| 2.6.41 | 修复订单簿卡片间距，调整价格走势默认区间 |
| 2.6.40 | 调整价格走势指示点和订单簿卡片高度 |
| 2.6.39 | 调整批量确认结果统计 |
| 2.6.37 | 收藏列表支持长按拖拽排序 |
| 2.6.32 | 收藏列表支持拖拽排序 |
| 2.6.24 | 增加行情关注、搜索与收藏功能 |
| 2.6.0 | 增加 Steam Guard 验证器添加与迁移流程 |
| 2.0.x | 基础令牌、库存、市场与确认功能 |

## 💬 反馈

遇到问题或希望改进功能，请到 [GitHub Issues](https://github.com/wifi-001/SteamGuard/issues) 提交说明，尽量附上复现步骤、设备型号和 Android 版本。

## ⭐ Star 趋势

<p align="center">
  <a href="https://star-history.com/#wifi-001/SteamGuard&Date">
    <img src="https://api.star-history.com/svg?repos=wifi-001/SteamGuard&type=Date" alt="SteamGuard GitHub Star 历史趋势" width="720">
  </a>
</p>

图表由 Star History 根据公开 GitHub 数据生成；点击图表可查看交互版本。

---

<p align="center">
  💙 <strong>致谢</strong><br>
  感谢 <a href="https://github.com/BeyondDimension/SteamTools">SteamTools</a> 等优秀开源项目带来的启发与学习素材。<br>
  SteamGuard 是独立项目，相关商标及服务归其各自所有者。
</p>

## ☕ 请作者补充一点能量

觉得 SteamGuard 顺手好用的话，欢迎随意打赏：请作者吃个鸡腿、喝杯冰阔乐，或者补充一点回血 token。感谢支持！

<p align="center">
  <img src="docs/images/donate-wechat.jpg" alt="微信收款二维码" width="260">&nbsp;&nbsp;&nbsp;
  <img src="docs/images/donate-alipay.jpg" alt="支付宝收款二维码" width="260">
</p>

<p align="center"><sub>微信支付　　　　　　　　　　　　　支付宝</sub></p>
