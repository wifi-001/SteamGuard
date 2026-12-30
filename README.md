# SteamGuard（Steam 令牌）

一个自用的 Android Steam 手机令牌 / 库存与社区市场工具，使用 Kotlin + Jetpack Compose 编写。

> 本项目不是 Valve 官方应用，与 Valve Corporation 没有关联。Steam、Steam Guard 等名称和标识归 Valve 所有。

## 功能

- **Steam 令牌**：TOTP 验证码、倒计时、令牌导入（maFile / JSON / 粘贴）、扫码或账密登录、添加 / 迁移 Steam Guard 验证器、待批准登录处理
- **库存**：按游戏分类、搜索、收藏关注、拆分堆叠、批量上架、物品行情与价格走势
- **在售**：在售列表、合并显示、取消 / 批量下架、再次点击合并或拆分、长按查看行情
- **确认**：批量确认 / 取消确认、合并显示、按类型筛选、静默刷新
- **账号**：Steam ID、好友码、注册时间、钱包余额、交易 URL、API Key、maFile 导出、登录设备管理、兑换游戏密钥 / 钱包码
- **行情**：订单簿、价格历史、手续费计算、低價提醒、收藏关注

## 构建

环境要求：

- JDK 17
- Android SDK 35（compileSdk 35）
- Gradle 8.14（或使用 Android Studio 自带的兼容版本）

```bash
export JAVA_HOME=/path/to/jdk-17
export ANDROID_HOME=/path/to/android-sdk
gradle :app:testDebugUnitTest :app:assembleRelease
```

APK 输出：`app/build/outputs/apk/release/app-release.apk`

> 仓库中的 `release` 构建当前使用 debug 签名，仅用于本地安装与测试；正式发布前请在 `app/build.gradle.kts` 中换成自己的 release keystore，并开启代码混淆。
>
> 项目未包含 Gradle Wrapper（`gradlew`）和本机 AAPT2 适配脚本；在装有 Android SDK 35 的标准环境中，用 Android Studio 打开或使用 Gradle 8.14 构建即可。若在非 x86_64 环境构建遇到 AAPT2 问题，可设置 `android.aapt2FromMavenOverride` 指向适合本机的 AAPT2 可执行文件。

## 项目结构

```
app/src/main/java/com/dsh/steamguard/
├── MainActivity.kt           入口与页面导航
├── GuardStore.kt             应用状态、会话与任务
├── SteamApi.kt / SteamHttp.kt Steam 接口与网络层
├── Vault.kt                  本地加密存储（Android Keystore）
├── AccountTools.kt           账号资料、设备、兑换、收藏
├── InventoryScreen.kt        库存、搜索、收藏、拆分
├── MarketScreen.kt           在售列表
├── SellInventoryPage.kt      物品行情与上架
├── ConfirmationsScreen.kt    确认列表与批量操作
├── AccountsSheet.kt / LoginSheet.kt / AddAccountPage.kt
├── GuardEnrollScreen.kt / GuardEnrollmentApi.kt
└── ...
app/src/test/                 单元测试
```

## 数据与安全

- 账号令牌、密码和缓存数据保存在应用私有目录，使用 Android Keystore 加密（`Vault.kt`）；应用未开启系统备份。
- 应用不包含统计 SDK、广告 SDK 或自建后端；所有请求直接发往 Steam 官方域名。
- 相机权限仅用于扫描登录 / 确认二维码，且为可选权限。
- 本项目为个人自用工具，请自行评估账号安全风险，不要在不可信设备上保存重要账号。

## 说明

- 发布前请确认 `versionCode` / `versionName` 与 `CHANGELOG`（如需要）一致。
- 问题反馈：请在 GitHub Issues 中说明复现步骤、设备型号和 Android 版本。
