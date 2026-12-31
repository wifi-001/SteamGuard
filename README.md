# 🔐 SteamGuard

<div align="center">

**Android Steam 手机令牌、库存与社区市场工具**

[下载 2.6.42 APK](https://github.com/wifi-001/SteamGuard/releases/download/v2.6.42/SteamGuard-v2.6.42.apk) · [所有版本](https://github.com/wifi-001/SteamGuard/releases) · [问题反馈](https://github.com/wifi-001/SteamGuard/issues)

[![版本](https://img.shields.io/badge/version-2.6.42-4A90D9?style=flat-square)](https://github.com/wifi-001/SteamGuard/releases/tag/v2.6.42)
![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B-3DDC84?style=flat-square&logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-2.0.21-7F52FF?style=flat-square&logo=kotlin&logoColor=white)

</div>

SteamGuard 是一款使用 **Kotlin + Jetpack Compose** 编写的 Android 应用，把 Steam 手机令牌、账号资料、库存、在售管理、社区市场行情和交易确认集中在一个界面中。

> SteamGuard 是个人项目，与 Valve Corporation 没有关联。Steam、Steam Guard 及相关标识归 Valve 所有。

## 实机画面

以下均为用户提供的 Android 实机原图，直接展示完整页面，未裁切、未打码。账号和市场内容为截图时的真实数据，实际显示会随账号及市场变化。

| 库存 | 市场搜索 |
|:---:|:---:|
| <img src="docs/images/inventory.jpg" alt="库存页面实机截图" width="320"> | <img src="docs/images/market-search.jpg" alt="市场搜索实机截图" width="320"> |

| 在售管理 | 物品行情 |
|:---:|:---:|
| <img src="docs/images/market.jpg" alt="在售页面实机截图" width="320"> | <img src="docs/images/sell-item-detail.jpg" alt="上架物品与行情实机截图" width="320"> |

| 库存批量选择 | 确认列表 |
|:---:|:---:|
| <img src="docs/images/inventory-select.jpg" alt="库存批量选择实机截图" width="320"> | <img src="docs/images/confirmations-list.jpg" alt="确认列表实机截图" width="320"> |

| 账号资料 | 登录设备 |
|:---:|:---:|
| <img src="docs/images/account.jpg" alt="账号资料实机截图" width="320"> | <img src="docs/images/devices.jpg" alt="登录设备管理实机截图" width="320"> |

| 添加账号 | 扫码登录 |
|:---:|:---:|
| <img src="docs/images/add-account-dialog.jpg" alt="添加账号实机截图" width="320"> | <img src="docs/images/redeem.jpg" alt="扫码登录实机截图" width="320"> |

| 登录请求 | 兑换密钥 |
|:---:|:---:|
| <img src="docs/images/login-request.jpg" alt="待批准登录请求实机截图" width="320"> | <img src="docs/images/redeem-dialog.jpg" alt="账号页兑换密钥弹窗实机截图" width="320"> |

| 上架物品 |
|:---:|
| <img src="docs/images/sell-item-detail.jpg" alt="上架物品页面实机截图" width="320"> |

## 功能

- **令牌与登录**：查看 Steam 动态验证码及倒计时；支持账号密码、二维码登录，以及从 maFile 或 JSON 导入账号。
- **验证器**：添加或迁移 Steam Guard 验证器，处理手机号绑定、短信验证和恢复码。
- **库存**：按游戏分类、搜索、拆分堆叠、收藏排序、批量上架；长按物品可查看行情。
- **社区市场**：搜索物品，查看买卖订单簿与价格走势，切换可用的物品品质，收藏关注并设置低价提醒。
- **在售与确认**：合并或拆分列表显示，批量下架、批准或拒绝确认；操作后按刷新策略更新相关页面。
- **账号工具**：查看账号资料、钱包余额与交易链接，管理已登录设备，兑换游戏密钥或钱包充值码。

## 下载与安装

1. 从[2.6.42 Release 页面](https://github.com/wifi-001/SteamGuard/releases/tag/v2.6.42)下载 `SteamGuard-v2.6.42.apk`，或使用上方直接下载链接。
2. 在 Android 设备上打开 APK 并按系统提示安装；首次侧载时，系统可能要求允许当前来源安装应用。
3. 应用最低支持 **Android 8.0（API 26）**，需要网络连接；相机权限仅用于扫码，可按需授予。

**签名说明：**2.6.42 APK 使用 Android debug 签名，适合个人安装和测试。此类构建之间的签名可能不同；若更新安装提示签名冲突，请先备份账号令牌等资料，再卸载旧测试版后安装。长期分发应使用固定的 release keystore。

## 2.6.42 更新摘要

- 清理未使用代码并处理弃用 API。
- 优化若干界面细节。

## 本地构建

**环境：**JDK 17、Android SDK 35、Gradle 8.14。仓库未包含 Gradle Wrapper。

```bash
gradle :app:testDebugUnitTest :app:assembleRelease
```

生成的 APK：`app/build/outputs/apk/release/app-release.apk`。当前 `release` 构建配置仍使用 debug 签名且未开启混淆；正式分发前，请在 `app/build.gradle.kts` 中配置自己的签名并评估混淆设置。

## 创建 GitHub Release

仓库工作流 `.github/workflows/release.yml` 会在推送 `v*` 标签后运行单元测试、构建 APK 并附加到对应 Release。发布前先更新 `app/build.gradle.kts` 的 `versionName` 和 `versionCode`，然后执行：

```bash
git switch main
git pull --ff-only
git tag -a v2.6.43 -m "SteamGuard 2.6.43"
git push origin v2.6.43
```

将示例版本替换为实际发布版本。构建进度可在 GitHub Actions 查看；成功后到 Releases 检查 APK 附件。手动发布时，可在 **Releases → Draft a new release** 选择标签、填写说明并上传 APK。

## 仓库结构

```text
SteamGuard/
├── app/
│   └── src/
│       ├── main/                 Android 应用源码与资源
│       └── test/                 JVM 单元测试
├── docs/
│   └── images/                  README 实机截图
├── .github/workflows/           APK 构建与 Release 工作流
├── app/build.gradle.kts         Android、版本及签名配置
├── build.gradle.kts             根项目构建配置
├── settings.gradle.kts          Gradle 项目设置
└── README.md                    项目说明
```

主要代码位于 `app/src/main/java/com/dsh/steamguard/`：`MainActivity.kt` 负责界面入口，`GuardStore.kt` 管理应用状态与会话，`SteamApi.kt` / `SteamHttp.kt` 负责网络请求，`Vault.kt` 负责本地加密存储；各页面分别由库存、在售、确认、行情和账号相关 Kotlin 文件实现。项目包含 **85 项 JVM 单元测试**。

## 数据与隐私

- 账号令牌、密码和缓存保存在应用私有目录，使用 Android Keystore 加密；应用未启用系统备份。卸载应用会移除本机数据，换机或卸载前请先妥善导出并保存恢复材料。
- 应用未集成广告或统计 SDK，也未配置自建后端；网络请求连接 Steam 相关服务。
- maFile、恢复码、密码、交易链接和 API Key 都属于敏感账号资料，请妥善保管。
- 相机权限用于扫描登录或确认二维码。

## 版本记录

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

## 反馈

遇到问题或希望改进功能，请到 [GitHub Issues](https://github.com/wifi-001/SteamGuard/issues) 提交说明，尽量附上复现步骤、设备型号和 Android 版本。

## Star 趋势

<p align="center">
  <a href="https://star-history.com/#wifi-001/SteamGuard&Date">
    <img src="https://api.star-history.com/svg?repos=wifi-001/SteamGuard&type=Date" alt="SteamGuard GitHub Star 历史趋势" width="720">
  </a>
</p>

图表由 Star History 根据公开 GitHub 数据生成；点击图表可查看交互版本。
