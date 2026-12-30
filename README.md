# Steam 令牌（SteamGuard）

<p align="center">
  <img src="docs/images/banner.png" alt="Steam 令牌" width="100%">
</p>

一个自用的 Android Steam 手机令牌 / 库存与社区市场工具，使用 **Kotlin + Jetpack Compose** 编写。  
支持 TOTP 验证码、Steam 账号登录、库存与在售管理、社区市场行情、批量确认、账号资料与设备管理等功能。

> 本项目不是 Valve 官方应用，与 Valve Corporation 没有关联。Steam、Steam Guard 等名称和标识归 Valve 所有。
>
> 本项目仅供个人学习与自用，请自行评估账号安全风险。

## 界面一览

<p align="center">
  <img src="docs/images/overview.png" alt="界面一览" width="100%">
</p>

> 上图是根据真实界面布局绘制的界面示意图，界面中的物品、价格、账号均为演示数据。实际界面以安装后的 APK 为准。

### 添加账号

<p align="center">
  <img src="docs/images/screen-add.png" alt="添加账号" width="320">
</p>

账密登录、二维码登录、导入 maFile、粘贴 JSON 四种方式统一收进“添加账号”页面；进入登录流程后返回键会逐层退出，不会直接关掉应用。

### 库存

<p align="center">
  <img src="docs/images/screen-inventory.png" alt="库存" width="320">
</p>

按 CS2 / DOTA2 等游戏分类，支持搜索、库存内搜索与社区市场搜索切换、堆叠拆分、长按查看行情、收藏关注（收藏列表支持长按拖拽排序）。库存与市场搜索状态在切换 Tab 时会保留，不会每次都重新请求。

### 在售

<p align="center">
  <img src="docs/images/screen-market.png" alt="在售" width="320">
</p>

在售列表支持合并显示、批量下架、取消选中，再次点击底部“在售”切换合并 / 拆分。卡片显示售价、预计到手价与上架状态，长按可查看物品行情。

### 物品行情

<p align="center">
  <img src="docs/images/screen-quote.png" alt="物品行情" width="320">
</p>

订单簿（在售 / 求购各 20 档）、价格走势（1 周 / 1 月 / 1 年 / 全部）、手续费与到手价计算、低价提醒、收藏关注。行情页右上角可收藏物品；在库存页切换到市场搜索、搜索框为空时显示收藏列表。

## 功能

- **Steam 令牌**
  - TOTP 验证码、倒计时、令牌导入（maFile / JSON / 粘贴）
  - 扫码或账密登录 Steam、二维码登录、登录状态提示
  - 添加 / 迁移 Steam Guard 验证器、手机号绑定与短信确认
  - 待批准登录处理（批准 / 拒绝 / 记住设备）
- **库存**
  - 按游戏分类、搜索、库存内搜索与市场搜索切换
  - 物品堆叠拆分、批量上架、长按查看行情
  - 收藏列表（长按拖拽排序）
  - 静默刷新与刷新冷却控制
- **在售**
  - 在售列表、合并显示、批量下架、取消选中
  - 再次点击底部“在售”切换合并 / 拆分
  - 长按查看行情
- **确认**
  - 批量确认 / 拒绝、合并显示、单选 / 全选
  - 静默刷新与刷新冷却
  - 确认成功后自动刷新库存与在售
- **账号**
  - Steam ID、好友码、注册时间、钱包余额、交易 URL、API Key
  - maFile 复制 / 导出（.mafile）、登录设备管理（查看 / 退出）
  - 兑换游戏密钥 / 钱包码
  - 账号合并、密码保存、账号切换
- **行情**
  - 订单簿、价格历史、手续费计算、低价提醒、收藏关注

## 截图说明

由于本项目的截图由自动化工具生成时带有调试标注，README 中的图片为按真实界面布局绘制的**界面示意图**，仅用于说明界面结构和交互。若需要实机截图，可在安装 APK 后自行截取并替换 `docs/images/` 下的图片。

## 构建

环境要求：

- JDK 17
- Android SDK 35（compileSdk 35）
- Gradle 8.14（或 Android Studio 自带的兼容版本）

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

## 数据与安全

- 账号令牌、密码和缓存数据保存在应用私有目录，使用 Android Keystore 加密（`Vault.kt`）；应用未开启系统备份。
- 应用不包含统计 SDK、广告 SDK 或自建后端；所有请求直接发往 Steam 官方域名。
- 相机权限仅用于扫描登录 / 确认二维码，且为可选权限。
- 应用使用域名前置 / 网络加速与本地缓存以提升连接稳定性，请自行评估网络环境风险。
- 本项目为个人自用工具，请自行评估账号安全风险，不要在不可信设备上保存重要账号。

## 版本

当前版本：`2.6.42`（versionCode 98）

主要变更：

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

## 说明

- 发布前请确认 `versionCode` / `versionName` 与 `CHANGELOG`（如需要）一致。
- 问题反馈：请在 GitHub Issues 中说明复现步骤、设备型号和 Android 版本。
