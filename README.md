# 🔐 SteamGuard · Steam 令牌与库存工具

<p align="center">
  <a href="https://github.com/wifi-001/SteamGuard/releases/latest"><img src="https://img.shields.io/github/v/release/wifi-001/SteamGuard?display_name=tag&style=flat-square&logo=github" alt="最新版本"></a>
  <a href="https://github.com/wifi-001/SteamGuard/stargazers"><img src="https://img.shields.io/github/stars/wifi-001/SteamGuard?style=flat-square&logo=github" alt="GitHub Stars"></a>
  <a href="https://github.com/wifi-001/SteamGuard/releases"><img src="https://img.shields.io/github/downloads/wifi-001/SteamGuard/total?style=flat-square&logo=android" alt="累计下载"></a>
  <img src="https://img.shields.io/badge/Android-26%2B-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Android 26+">
  <img src="https://img.shields.io/badge/Kotlin-2.0.21-7F52FF?style=flat-square&logo=kotlin&logoColor=white" alt="Kotlin 2.0.21">
</p>

SteamGuard 是一款以 **Kotlin + Jetpack Compose** 编写的 Android Steam 辅助工具，将手机令牌、库存、在售物品、社区市场行情和交易确认整合在同一应用中。

**快速入口：**[下载最新 APK](https://github.com/wifi-001/SteamGuard/releases/latest) · [查看版本记录](#-版本记录) · [反馈问题](https://github.com/wifi-001/SteamGuard/issues)

> ⚠️ 本项目不是 Valve 官方应用，与 Valve Corporation 没有关联。Steam、Steam Guard 等名称和标识归 Valve 所有。
>
> 本项目为个人项目，使用前请了解其功能边界，并妥善保管账号凭据、令牌与导出文件。

## 📱 实机界面

以下为 Android 实机界面截图，展示库存浏览、在售管理与物品行情。截图已裁去账号标识、验证码和设备列表等区域；物品、数量与价格是截图时的实际页面数据，仅作界面展示。

| 📦 库存 | 🏷️ 在售 |
|:---:|:---:|
| <img src="docs/images/inventory.jpg" alt="实机库存页面" width="360"> | <img src="docs/images/market.jpg" alt="实机在售页面" width="360"> |

### 📊 物品行情

<p align="center">
  <img src="docs/images/quote.jpg" alt="实机物品行情页面" width="520">
</p>

> 点击图片可查看原图。不同账号、物品和市场时段下，页面内容会有所不同。

## ✨ 功能

- **Steam 令牌**
  - 查看动态验证码与倒计时；通过 maFile、JSON 或粘贴内容导入令牌
  - 支持账号密码、扫码及二维码登录，并显示登录状态
  - 添加或迁移 Steam Guard 验证器，处理手机号绑定与短信确认
  - 查看待处理的登录请求，并执行批准、拒绝或记住设备
- **库存**
  - 按游戏浏览和搜索物品，可在库存搜索与市场搜索间切换
  - 拆分堆叠物品、批量上架，长按物品查看行情
  - 收藏关注物品，长按拖动调整收藏顺序
  - 支持静默刷新及刷新冷却控制
- **在售**
  - 浏览在售物品，切换合并或拆分显示
  - 批量下架并管理当前选择；长按物品查看行情
- **确认**
  - 批量批准或拒绝，可合并显示、单选或全选
  - 支持静默刷新及刷新冷却；操作成功后自动刷新库存和在售列表
- **账号**
  - 查看 Steam ID、好友码、注册时间、钱包余额、交易链接及 API Key
  - 复制或导出 maFile，查看并退出已登录设备
  - 兑换游戏密钥或钱包码；合并账号、保存密码并切换账号
- **行情**
  - 查看买卖订单簿与价格走势，计算手续费和预计到手价
  - 设置低价提醒，并关注或收藏物品

## 📦 下载与安装

1. 前往[最新 Release](https://github.com/wifi-001/SteamGuard/releases/latest)。
2. 在版本附件中下载 APK，文件名通常为 `SteamGuard-v版本号.apk`。
3. 将 APK 下载到 Android 设备并安装；系统可能会要求允许该来源安装应用。
4. 如果版本页暂时没有 APK，请到仓库 **Actions** 页面查看对应构建状态。

> ⚠️ 当前 Release APK 使用 Android debug 签名，定位为测试分发。不同构建的 debug 签名可能不同；若安装更新时遇到签名冲突，需要先卸载旧测试版再安装。长期分发前建议配置固定的 release keystore。

## 🛠️ 本地构建

**构建环境：**

- JDK 17
- Android SDK 35（compileSdk 35）
- Gradle 8.14（或 Android Studio 自带的兼容版本）

```bash
export JAVA_HOME=/path/to/jdk-17
export ANDROID_HOME=/path/to/android-sdk
gradle :app:testDebugUnitTest :app:assembleRelease
```

构建完成后，APK 位于 `app/build/outputs/apk/release/app-release.apk`。

> 仓库中的 `release` 构建当前使用 debug 签名，仅用于本地安装与测试；正式发布前请在 `app/build.gradle.kts` 中换成自己的 release keystore，并开启代码混淆。
>
> 项目未包含 Gradle Wrapper（`gradlew`）和本机 AAPT2 适配脚本；在装有 Android SDK 35 的标准环境中，用 Android Studio 打开或使用 Gradle 8.14 构建即可。若在非 x86_64 环境构建遇到 AAPT2 问题，可设置 `android.aapt2FromMavenOverride` 指向适合本机的 AAPT2 可执行文件。

## 🚀 创建 GitHub Release

仓库已配置 `.github/workflows/release.yml`。推送符合 `v*` 格式的版本标签后，GitHub Actions 会运行单元测试、构建 Release APK，并将 APK 附加到同名 GitHub Release。

先确认 `app/build.gradle.kts` 中的 `versionName` 和 `versionCode` 已更新，再从仓库根目录创建并推送版本标签：

```bash
git switch main
git pull --ff-only
git tag -a v2.6.43 -m "SteamGuard 2.6.43"
git push origin v2.6.43
```

将示例版本号替换为本次准备发布的版本。推送标签后，可在仓库 **Actions** 页面查看构建进度；工作流完成后，到 **Releases** 页面检查版本条目和 APK 附件。使用 GitHub Desktop 时，可通过 **Repository → Create Tag…** 创建标签，再选择 **Push origin** 推送。

也可以手动发布 APK：进入 **Releases → Draft a new release**，选择或创建版本标签，填写标题和说明，将 APK 拖入附件区域后点击 **Publish release**。APK 作为 Release 附件发布，无需先提交到 Git 仓库。

## 📂 项目结构

```
app/src/main/java/com/dsh/steamguard/
├── MainActivity.kt           入口与页面导航
├── GuardStore.kt             应用状态、会话与任务
├── SteamApi.kt / SteamHttp.kt Steam 接口与网络层
├── Vault.kt                  本地加密存储（Android Keystore）
├── AccountTools.kt           账号资料、设备、兑换、maFile 导出
├── InventoryScreen.kt        库存、搜索、收藏、拆分
├── MarketScreen.kt           在售列表
├── SellInventoryPage.kt      物品行情与上架
├── ConfirmationsScreen.kt    确认列表与批量操作
├── AccountsSheet.kt / LoginSheet.kt / AddAccountPage.kt
├── GuardEnrollScreen.kt / GuardEnrollmentApi.kt
├── Market.kt / MarketPrices.kt / MarketSafety.kt
├── Crypto.kt / Proto.kt / QrChallenge.kt / QrLoginDialog.kt
└── ...
app/src/test/                 单元测试（85 项）
```

## 🔒 数据与隐私

- 令牌、密码及缓存数据保存在应用私有目录，并由 Android Keystore 参与加密处理（`Vault.kt`）；应用未启用系统备份。
- 应用未集成统计或广告 SDK，也未配置自建后端；网络请求直接连接 Steam 相关服务域名。
- 相机权限为可选权限，用于扫描登录或确认二维码。
- 应用包含网络加速处理与本地缓存；连接表现会受网络环境影响。
- 请妥善保管账号凭据及导出的令牌文件，并仅在可信设备上使用。

## 🧾 版本记录

当前版本：`2.6.42`（versionCode 98）

近期更新：

- 2.6.42：清理未使用代码、修复弃用 API，优化界面细节
- 2.6.41：修复订单簿卡片间距、价格走势默认 1 周显示
- 2.6.40：价格走势指示点改为暖金色，收紧订单簿卡片高度
- 2.6.39：确认结果统计调整（除 failed 外均计为成功）
- 2.6.38：库存搜索返回键清空搜索
- 2.6.37：收藏列表改用 Reorderable 库，支持长按拖拽排序
- 2.6.36：修复拖拽排序闪烁与自动滚动问题
- 2.6.35：修复收藏页行情卡片价格显示
- 2.6.34：修复拖拽卡片在列表顶部/底部丢失的问题
- 2.6.33：拖拽排序自动滚动与边界处理优化
- 2.6.32：收藏列表支持长按拖拽排序
- 2.6.31：二次返回退出应用、收藏页排序
- 2.6.30：上架页支持收藏、市场搜索排序优化
- 2.6.29：市场搜索刷新动画与收藏价格刷新修复
- 2.6.28：收藏卡片行情价格显示
- 2.6.27：行情卡片与搜索结果卡片样式统一
- 2.6.26：市场搜索与收藏整合、搜索框库存 / 市场切换
- 2.6.25：搜索接口切换、搜索中文名支持
- 2.6.24：行情关注、搜索与收藏功能
- 2.6.23：账号管理加号按钮压暗
- 2.6.22：钱包余额高亮动画延长
- 2.6.21：导出 maFile 文件名修复、移除上架/下架加载指示
- 2.6.20：添加账号页与初始页排版统一、隐藏空账号头像
- 2.6.19：空账号初始页与添加账号页共享布局
- 2.6.18：登录方式内嵌到添加账号页
- 2.6.17：添加账号页面重构
- 2.6.16：合并/拆分切换自动回到顶部
- 2.6.15：取消合并/拆分退出动画
- 2.6.14：在售/确认合并切换动画
- 2.6.13：确认页合并显示与置顶
- 2.6.12：库存长按查看行情
- 2.6.11：在售/确认卡片低亮度样式
- 2.6.10：卡片亮度回调
- 2.6.9：卡片立体感增强
- 2.6.8：卡片选中/按压质感
- 2.6.7：触感反馈统一与 Tab/分类标签质感
- 2.6.6：在售取消按钮、库存再次点击合并拆分
- 2.6.5：账号页缓存、静默刷新与登录状态优化
- 2.6.4：手机绑定状态、库存取消按钮
- 2.6.3：2 天交易限制提示、移除重复加载动画
- 2.6.2：验证器迁移与手机接口修复
- 2.6.1：验证器迁移成功判断修复
- 2.6.0：添加/迁移验证器流程
- 2.5.x：登录与账号合并、扫码登录、验证码自动提交
- 2.3.x–2.4.x：账号资料、设备管理、钱包、确认与库存优化
- 2.0.x：基础令牌、库存、市场与确认功能

## 💬 反馈

- 提交问题时，请附上复现步骤、设备型号和 Android 版本，便于定位。
- 准备发布新版本时，请同步核对 `versionCode`、`versionName` 与本节记录。

## 📈 Star 趋势

<p align="center">
  <a href="https://star-history.com/#wifi-001/SteamGuard&Date">
    <img src="https://api.star-history.com/svg?repos=wifi-001/SteamGuard&type=Date" alt="SteamGuard GitHub Star 历史趋势" width="720">
  </a>
</p>

> 图表由 Star History 根据公开 GitHub 数据生成；点击图表可查看交互版本。
