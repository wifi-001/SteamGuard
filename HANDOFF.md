# Steam 令牌 — AI 开发交接文档

> 更新：2026-12-31 · 当前版本：**2.6.53**（versionCode 109）  
> 源码：`/root/work/steam-guard`  
> 用户说明：`docs/USER_GUIDE.md`

本文档让接手的 AI/开发者快速理解软件结构、数据流、关键协议和修改入口。

## 0. 一句话概览

Android 单模块 Compose 应用（`com.dsh.steamguard`，Kotlin），自用 Steam 手机令牌 + 库存/社区市场/确认工具。功能包括：

- TOTP 验证码、扫码/账密登录、待批准登录；
- 库存、在售、批量上架/下架、确认；
- 市场搜索、行情（订单簿、走势、手续费）、收藏与品质切换；
- 账号资料、maFile 复制/导出、登录设备管理、兑换密钥；
- 添加/迁移 Steam Guard 验证器。

无后端、无广告/统计 SDK，所有请求直连 Steam。数据存应用私有目录，Android Keystore AES-GCM 加密。

**核心约束**：`GuardStore` 是唯一全局状态中心；页面不要直接调用 `SteamApi`，要通过 Store（会话刷新、切号校验、错误处理都在那里）。

---

## 1. 构建、测试、交付

```bash
export JAVA_HOME=/usr/lib/jvm/java-17-openjdk-arm64
export ANDROID_HOME=/opt/android-sdk
cd /root/work/steam-guard

# 编译 + 测试 + release
/root/.gradle/wrapper/dists/gradle-8.14-bin/18nmau8r28wyp9qkhrj7hed8f/gradle-8.14/bin/gradle \
  :app:compileDebugKotlin :app:testDebugUnitTest :app:assembleRelease \
  -Pandroid.aapt2FromMavenOverride=/root/work/steam-guard/tools/aapt2
```

- APK：`app/build/outputs/apk/release/app-release.apk`
- 交付：复制到 `/sdcard/Download/DSH-Go/SteamGuard-<version>.apk`
- 版本号：`app/build.gradle.kts` 的 `versionCode` / `versionName`
- minSdk 26，compileSdk/targetSdk 35；JDK 17
- 当前 release 用 **debug 签名、未混淆**，仅本地测试；发布前需换自己的 keystore
- 仓库没有 `gradlew`；本机用上面绝对路径的 Gradle 8.14 + aapt2 override
- 依赖：Compose 1.7.6、Material3 1.3.1、OkHttp 4.12.0、CameraX 1.4.1、ZXing 3.5.3、reorderable 2.5.1；升级 Compose 前先确认 reorderable 兼容

**测试**：15 个测试文件，85 个 `@Test`，纯 JVM 单测：

- Crypto / AccountLogin / LoginInteraction / AccountMerge
- ConfirmationBatch / GuardEnrollment / Inventory
- Market / MarketGroup / MarketOrder / MarketPrice / MarketSafety / SellPriceCheck / WalletParse / ChartGesture

改解析/价格/确认/合并/加密时优先补单测；UI、返回键、IME、全屏浮层、真实接口要真机手测。

---

## 2. 目录与文件职责

```text
steam-guard/
├── app/src/main/java/com/dsh/steamguard/*.kt
├── app/src/test/java/com/dsh/steamguard/*Test.kt
├── app/build.gradle.kts
├── docs/USER_GUIDE.md
├── docs/images/
├── README.md
├── HANDOFF.md
└── tools/
```

| 文件 | 职责 |
|---|---|
| `MainActivity.kt` | Activity 入口、根 Compose、页面/浮层状态、返回键、文件选择器、底部 Tab |
| `GuardStore.kt` | **核心状态容器**：账号、会话、库存、市场、确认、价格、收藏、登录、工具任务 |
| `SteamApi.kt` | Steam HTTP API（登录、市场、确认、钱包、设备、兑换、验证器、搜索） |
| `SteamHttp.kt` | OkHttp 封装、域名前置、Cookie、重定向、原始响应 |
| `SteamAcceleration.kt` | DoH + IP 优选，不启动 VPN |
| `Vault.kt` | Android Keystore AES-256-GCM 加密持久化 |
| `Market.kt` | 市场模型/解析：搜索、收藏、订单簿、走势、手续费、品质变体 |
| `MarketPrices.kt` | 价格缓存/最低价轮询 worker |
| `MarketSafety.kt` | 交易/市场安全校验 |
| `Inventory.kt` | 库存模型、解析、分类、显示名/分组/价格 key |
| `InventoryScreen.kt` | 库存 Tab、搜索、分类、市场搜索、收藏列表、拖拽、左右滑、拆分、选中 |
| `MarketScreen.kt` | 在售 Tab：列表、合并、选择、批量下架、取消 |
| `ConfirmationsScreen.kt` | 确认 Tab：列表、合并、选择、批量确认/拒绝 |
| `SellInventoryPage.kt` | 全屏上架页 + 纯行情页：物品卡、订单簿、走势、品质切换 |
| `AccountTools.kt` | 账号资料、钱包、交易 URL/API Key、设备页、兑换、maFile 导出 |
| `AccountsSheet.kt` | 账号管理 bottom sheet（切换、更多、加号） |
| `AddAccountPage.kt` / `LoginSheet.kt` | 添加账号页、账号密码/扫码登录、内嵌登录 |
| `HomeScreen.kt` / `GuardGuide.kt` | 账号 Tab、令牌卡、空状态/引导、添加方式入口 |
| `GuardEnrollScreen.kt` / `GuardEnrollmentApi.kt` | 添加/迁移验证器 UI 与协议 |
| `QrLoginDialog.kt` / `QrChallenge.kt` | 扫码登录、二维码解析 |
| `PendingApprovalDialog.kt` | 待批准登录 |
| `Model.kt` | Account、Confirmation、PendingLogin 等模型与确认文案映射 |
| `Crypto.kt` / `Proto.kt` | TOTP/Steam 加密/签名、protobuf 编解码 |
| `AppBars.kt` / `Components.kt` / `Theme.kt` / `UiFeedback.kt` / `SelectionMark.kt` | 顶栏/底栏、通用控件、主题、震动、选择标记 |
| `TaskBanner.kt` | 上架/下架任务进度条 |
| `Avatar.kt` / `RemoteImageCache.kt` / `LoginNotice.kt` | 头像缓存、会话失效提示 |

---

## 3. 架构与数据流

```text
Steam API
   │ SteamApi（suspend，Dispatchers.IO）
   ▼
SteamApi / MarketParser / Crypto / InventoryParser
   │ 解析成模型
   ▼
GuardStore（mutableStateOf + 协程 + 缓存）
   │ Compose 状态收集
   ▼
MainActivity / Screens
   │ 用户操作回调
   ▼
GuardStore 方法 → Vault（Keystore 加密）持久化
```

- `MainActivity.kt:63`：`GuardStore(application).also { it.init() }`，传给 `App(store)`。
- 不使用 Navigation Compose；页面由 `MainActivity.App()` 的 `remember` 状态控制。
- 全屏浮层：`SellInventoryPage`、`AddAccountPage`、`DeviceSessionsPage`、`GuardEnrollPage`、`AccountsSheet`、`LoginSheet`、`QrLoginDialog`、`PendingApprovalDialog` 都覆盖在 Scaffold 内容上。
- 根 `BackHandler` 负责 2 秒内二次返回退出；子页面和弹窗各自优先消费返回键（先关弹层/清搜索/关子页）。

### MainActivity UI 状态（约 115 行起）

- `showAccounts`、`showAddAccount`、`showPaste`、`showLogin`、`adding`、`displayQr`；
- `showQrLogin`、`sellItems`、`queryTarget`、`devicePageKey`、`guardEnroll`；
- `tab`（inventory/onsale/confirmations/account）；
- `marketMerged`、`confirmationMerged`、`dismissedPendingIds`、`lastBackAt`。

底部四个 Tab 在 `MainActivity` 的 `AppBottomBar`：
- 库存再次点击 → `store.inventoryTabState.requestMergeAllSplits()`；
- 在售再次点击 → 切换 `marketMerged`；
- 确认再次点击 → 切换 `confirmationMerged`。

---

## 4. GuardStore 关键接口

`GuardStore.kt` 约 2019 行，核心区域：

- 账号/会话：`accounts`、`currentAccount`、`withSession`；
- 库存：`inventoryItems`、`inventoryLoading`、`inventoryError`、`loadInventory`、`startInventoryLoad`；
- 市场：`marketListings`、`marketLoading`、`marketError`、`loadMarketListings`、`startMarketLoad`；
- 确认：`confirms`、`confirmsLoading`、`confirmsError`、`selectedConfirmationIds`、`confirmationNeedsRefresh`；
- 价格：`priceCache`、`priceRequests`、`priceWorkerJob`；
- 收藏：`marketFavorites`、`marketFavoriteQuotes`；
- 工具：`pendingLogins`、`passwords`、`loginPhase`、`last*RefreshAt`；
- 上架待确认：`pendingSales`、`pendingInventoryKeys`、`confirmationInventoryNotBefore`。

### 4.1 会话

```kotlin
suspend fun <T> withSession(
    hint: String = "读取确认信息",
    expectedKey: String? = null,
    retryOnExpiry: Boolean = true,
    block: suspend (Account) -> T
): T
```

- 校验当前账号、SteamID、token/保存密码；
- 必要时自动刷新；
- 过期时刷新后重试一次；
- `expectedKey` 防止切号后写错账号；
- 需要账号上下文的 API 一律走它：

```kotlin
suspend fun searchMarket(query: String): List<MarketSearchResult>
suspend fun fetchMarketVariants(item: InventoryItem): List<MarketSearchResult>
suspend fun fetchOrderBook(appId: Int, marketHashName: String): MarketOrderBook
suspend fun fetchPriceHistory(appId: Int, marketHashName: String): MarketPriceHistory
suspend fun fetchFeeStructure(appId: Int, currencyId: Int): MarketFeeStructure
```

### 4.2 刷新/冷却

- `lastInventoryRefreshAt`、`lastMarketRefreshAt`、`lastConfirmRefreshAt`；
- `isMarketRefreshCoolingDown(cooldownMs = 5_000L)`；
- `isInventoryRefreshCoolingDown(cooldownMs = 30_000L)`；
- 确认列表内部有 `confirmationDelay`（约 5 秒，`manualRequested` 可绕过）；
- 市场搜索页有独立的 `lastMarketSearchRefreshAt`（UI 层 `InventoryTabState`）；
- **冷却只在刷新成功后开始计时**，失败不更新时间、不清空旧数据；
- 市场搜索首次进入自动刷新，之后以手动为主；
- 收藏报价首次进入空关键词市场搜索时刷新，之后靠刷新条手动刷新；
- `clearMarketState` / 切换账号会清理或重置相关时间，防串号。

### 4.3 Vault

`Vault.kt` 持久化接口：

- `load/save/saveMerged`：maFile 列表；
- `loadPasswords/savePasswords`；
- `loadAccountInfo/saveAccountInfo`：账号资料缓存 JSON；
- `loadMarketFavorites/saveMarketFavorites`；
- `loadMarketFavoriteQuotes/saveMarketFavoriteQuotes`；
- `pendingSales/savePendingSales`；
- `loadLastKey/saveLastKey`；
- 重复合并审核标记。

- 使用 Android Keystore 生成 AES-256-GCM 密钥，IV+密文 Base64 存 SharedPreferences；
- `allowBackup=false`，卸载丢数据；
- `Account` 保存 `raw`（完整 maFile JSON）和解析字段（key/accountName/steamId/sharedSecret/identitySecret/deviceId/accessToken/refreshToken/sessionId）；
- 账号合并在 `AccountMerge.kt`，`saveMerged` 原子写回。

---

## 5. 网络层

### SteamHttp

- OkHttp：手动重定向（最多 4 次）、HTTP/1.1、超时 4s/20s/20s；
- 域名前置：`steamcommunity.com`、头像、`community.steamstatic.com`、`api.steampowered.com`、`store.steampowered.com` → `steamcommunity-a.akamaihd.net` + Host 头；
- `raw/text/getBytes/prefix`；`RawResponse` 含 code/body/xEresult/xError/finalUrl/cookies；
- 错误映射：429 → `SteamApiException(84, "请求过于频繁，请稍后再试。")`；非 200 按接口返回错误；
- 网络连接失败 → `IOException("无法连接 Steam", e)`。

### SteamAcceleration

- 进程内 DoH + IP 优选（不是 VPN）；
- 缓存到 SharedPreferences（`steam_guard_accel`）；
- 系统有 VPN 时跳过；TTL 15 分钟、stale 24h、探测超时 800ms、最多 8 候选；
- 接入 OkHttp DNS。

### 市场 API 要点

- 市场动作需 `x-valve-request-type: queryAction`、`Accept-Language`、登录 Cookie；
- 搜索（2.6.43 现状）：

```kotlin
suspend fun searchMarket(
    query: String,
    account: Account? = null,
    count: Int = 50
): List<MarketSearchResult>
```

```text
GET /market/actions?q=Search
  &qp=[{appid:0,query,strQuery,start:0,count,sort:0,direction:2,bSearchDescriptions:false}]
  &l=schinese
```

- CS2 同皮肤磨损/StatTrak/纪念品在搜索中合并成一行，变体来自物品页 HTML 前部 `buckets` JSON：

```kotlin
suspend fun fetchMarketBuckets(
    appId: Int,
    marketHashName: String,
    fallback: InventoryItem,
    account: Account? = null
): List<MarketSearchResult>
```

实现用 `SteamHttp.prefix` 读前 512KB，定位 `"buckets"` 并处理 JSON 转义，交给 `MarketParser.parseMarketBuckets`。`bucket_id`、`localized_name_inside_group`、`strPrice`、`filters`（quality/exterior）会被解析并排序。

---

## 6. 关键业务逻辑

### 6.1 库存

- `InventoryItem`：assetId、appId、contextId、classId、instanceId、amount、name、marketHashName、iconUrl、type、marketable、tradable、category；派生 `displayName/groupKey/selectionKey/priceKey/canFetchPrice`。
- `InventoryParser.APP_ID = 730`、`CONTEXT_ID = "2"`、`DEFAULT_CATEGORY = "CS2"`、`PINNED_CATEGORIES = listOf("CS2", "DOTA2")`。
- `InventoryTabState`（约 170 行）负责保活：
  - 选择 `selectedIds`、`searchQuery`；
  - 市场 `marketMode/marketQuery/marketResults/marketLoading/marketError`；
  - `marketCompletedQuery/marketCompletedNonce` 防止切换 Tab 重复请求；
  - 收藏报价 `marketFavoriteQuotes`、`lastMarketSearchRefreshAt`、`marketSearchFirstOpenHandled`；
  - 拆分 `splitChunks`、`mergeAllRequests`、`selectionResetVersion`、网格位置；
  - `reconcile(items)` 清理无效选择/拆分。
- 拆分：拆出数量，原堆叠留原位，新堆叠排后；再次点击底部“库存”合并全部拆分。
- 左右滑：`detectHorizontalDragGestures`，阈值 72dp；左滑库存→市场，右滑市场→库存；`AnimatedContent` 280ms 滑动 + 160ms 淡入淡出。
- 市场模式搜索空关键词时显示收藏；无“行情关注”分类（2.6.43 已移除）。
- 收藏列表：`ReorderableItem` + `longPressDraggableHandle`，长按拖拽、自动滚动、排序持久化；删除有淡出动画。

### 6.2 市场搜索/收藏

`Market.kt` 主要模型：

```kotlin
data class MarketSearchResult(
    val appId: Int, val name: String, val marketHashName: String,
    val iconUrl: String, val priceText: String, val sellListings: Int?,
    val type: String, val groupLabel: String = "", val bucketGroupId: String = ""
)

data class MarketFavorite(
    val appId: Int, val marketHashName: String, val name: String,
    val iconUrl: String, val type: String = "", val savedAt: Long = 0L
)

data class MarketFavoriteQuote(
    val priceText: String?, val sellListings: Int?,
    val priceCents: Long? = null, val currencyId: Int? = null
)
```

- 收藏 key：`"$appId:$marketHashName"`；按当前品质保存。
- `MarketParser.parseSearchResults(body, query)` / `parseSearchResultsRaw` / `rankMarketSearchResults` 负责解析和排序。
- 收藏与报价用 `parseMarketFavorites/encodeMarketFavorites`、`parseMarketFavoriteQuotes/encodeMarketFavoriteQuotes` 持久化。
- 收藏卡片、搜索结果卡片、行情卡片都在 `InventoryScreen.kt` 与 `SellInventoryPage.kt` 中，共用视觉风格。

### 6.3 品质变体（2.6.43）

- `MarketParser.variantBaseName(appId, marketHashName)`：去掉磨损后缀和品质前缀；
- `MarketParser.variantQualityLabel(appId, marketHashName)`：Dota2/TF2 等前缀标签；
- `MarketParser.buildSearchVariants(results, reference)`：过滤同 appId+基础名，只返回多品质时的变体；
- `MarketParser.parseMarketBuckets(html, fallback)`：CS2 buckets；
- `GuardStore.fetchMarketVariants(item)`：
  - CS2 先 `fetchMarketBuckets`；
  - buckets > 1 直接用；
  - 否则 `searchMarket(base, count=100)` + `buildSearchVariants`；
  - 缓存 key `appId:base.lowercase()`，**只缓存非空**。
- `SellInventoryPage`（仅 `queryOnly = true` 时）：
  - `LaunchedEffect` 调 `store.fetchMarketVariants(original)`；
  - `selectedVariant` + `activeItem = selectedVariant?.toInventoryItem() ?: original`；
  - `key(account?.key, currencyId, activeItems, queryOnly, initialBuyerCents)` 重建内容；
  - 卡片标题行右上角 `if (queryOnly && variants.size > 1) 28dp FilterList 圆按钮 + DropdownMenu`；
  - 标题行右侧留 32dp 防止覆盖；下拉项显示品质名，不显示价格；
  - 纯行情隐藏底部上架栏、售价/到手行；`OrderBookTable(editable = editable && !queryOnly)`；
  - 收藏目标跟随 `activeItem`（当前品质）。
- 限制：图案模板/印花/精确磨损值不能切换；物品页 HTML 改版或 429 会导致变体为空；无品质前缀的物品无控件。

### 6.4 行情页与上架页

- 纯行情页（`queryOnly=true`）与上架页共用 `SellInventoryPage` 和 `InventorySellGroupCard`。
- 顶部栏 56dp：返回、标题（物品行情/上架物品）、收藏星。
- 物品卡：图标、名称、数量、售价/参考价、“详细”展开；
- 订单簿：在售/求购各 20 档，行情页只读，上架页可点价格回填；
- 走势：1 周/1 月/1 年/全部，默认 1 周；指示点暖金色；
- 上架按钮禁用条件：非当前账号、无有效价、review 未完成、`store.isMarketBusy` 等；
- 批量上架有随机间隔与任务进度；完成后按冷却静默刷新库存/在售/确认；
- 低价提醒在 `MarketPrices.kt` / `MarketFees` / `SellPriceCheck`。

### 6.5 在售与确认

- `MarketScreen.kt`：在售列表、合并显示、选择、全选、批量下架、取消；长按行情。
- `ConfirmationsScreen.kt` + `ConfirmationBatch.kt`：批量确认/拒绝，确认后刷新库存/在售/确认。
- 2.6.39 结果统计：**除 `failed` 外均算成功**（changed/unknown 也算成功），不再显示“已变化/未收到明确回执”提示。
- 批量任务中 429 停止剩余请求并提示。
- 确认需要 `identity_secret`；列表为空但有会话时可手动刷新。

### 6.6 账号/资料/设备/兑换

- `AccountTools.kt`：
  - `AccountInfoCard`：SteamID、好友码、加入时间、钱包余额、交易 URL、API Key；敏感字段可显示/隐藏；复制按钮统一震动；
  - 资料缓存：打开先显示旧值，后台静默刷新；钱包有刷新按钮；
  - `DeviceSessionsPage`：全屏设备列表，刷新/退出单设备/全部退出；
  - `RedeemKeyDialog`：游戏密钥 + 钱包充值码；
  - `ToolRow`：拷贝 maFile、导出 maFile、设备管理、兑换；
- 导出：Android Q+ 用 MediaStore 写 `Download/`，旧系统用 `CreateDocument`；文件名 `.mafile`；需要确认；
- 拷贝 maFile 走剪贴板，需要确认。

### 6.7 添加账号/登录/验证器

- `AddAccountPage.kt`：全屏，四种方式；`AddAccountFlow` 可复用于首页空状态；返回键逐层退出。
- `LoginSheet.kt`：`embedded=true` 可嵌入；账密/二维码、登录验证（设备批准/邮箱/手机令牌）、保存密码、取消登录。
- `GuardEnrollScreen.kt` + `GuardEnrollmentApi.kt`：添加/迁移验证器状态机；迁移会提示 2 天交易/市场限制；恢复码只显示一次；失败/429 保留状态并重试。
- `AccountMerge.kt`：同 SteamID 合并；缺 ID 同名需确认；冲突不合并；有效会话优先；`saveMerged` 原子写。
- `HomeScreen.kt` 空账号时隐藏头像，直接显示添加账号方式；右上角头像打开账号管理；加号进入添加账号页。

---

## 7. UI/设计约定

- 主题：`SgColors` 深蓝黑；Primary 蓝、Secondary 绿（价格/成功）、Warning 暖金（走势指示/提示）、Danger 红；
- `SgTheme` 使用 Material3 darkColorScheme + 自定义 Typography；
- 轻触震动：`UiFeedback.rememberLightHaptic()`（`CLOCK_TICK`）；**取消/返回类不震动**；
- 卡片选中：边框 + 背景 + 阴影过渡；`SelectionMark` 支持单选/多选/半选；
- 底栏 56dp；顶栏 `AppTopBar`；
- 全屏浮层注意安全区、IME padding、返回键、账号切换；
- 文案中文；时间统一用 `store.now()/nowMillis()`；
- `InventoryTabState`/`MarketTabState` 负责跨 Tab 保活，不要每次重组重新发请求；
- 列表稳定 key（用资产 ID 或 String key），避免重复 key 崩溃/闪烁；
- `AnimatedContent` 切换时注意 `LazyListState` 保持；Ticker/轮询不要放 UI 层无限循环。

---

## 8. 修改入口速查

| 要改什么 | 文件 |
|---|---|
| 版本/依赖/签名 | `app/build.gradle.kts` |
| 新 API/解析 | `SteamApi.kt` + `Market.kt`/`Inventory.kt`（记得 429/非 200/会话过期） |
| 全局状态/缓存 | `GuardStore.kt`、`Vault.kt`（考虑切号清理与持久化） |
| 市场搜索/收藏/品质 | `Market.kt`、`InventoryScreen.kt`、`SellInventoryPage.kt` |
| 库存 UI/手势/拆分 | `InventoryScreen.kt`（改 `InventoryTabState`） |
| 在售/下架 | `MarketScreen.kt`、`GuardStore.kt` |
| 确认 | `ConfirmationsScreen.kt`、`ConfirmationBatch.kt`、`GuardStore.kt` |
| 账号资料/设备/兑换 | `AccountTools.kt`、`AccountMerge.kt` |
| 登录/扫码/待批准 | `LoginSheet.kt`、`QrLoginDialog.kt`、`PendingApprovalDialog.kt`、`GuardStore.kt` |
| 验证器 | `GuardEnrollScreen.kt`、`GuardEnrollmentApi.kt` |
| 主题/控件/震动 | `Theme.kt`、`Components.kt`、`AppBars.kt`、`UiFeedback.kt` |

---

## 9. 已知限制/坑

1. Steam 接口改版和 429 很常见；批量任务遇 429 要停止剩余请求并提示。
2. CS2 品质变体来自物品页 `buckets`，不是搜索接口；取不到时不显示控件。
3. Dota2/TF2 品质前缀识别不可能覆盖所有特殊标签；无前缀不显示控件。
4. 单件物品的 float/图案模板/印花无法切换。
5. 市场币种取决于登录会话/钱包；不要把所有币种硬编码成 CNY。
6. release 当前 debug 签名；对外发布要换签名并启用混淆。
7. maFile、密码、交易 URL、API Key、恢复码、确认列表都是高敏数据；日志/Toast/截图要脱敏。
8. 域名前置/DoH 可能被网络策略拦截，不是绕过风控的工具。
9. 无 Navigation 框架；新增全屏页必须处理返回、IME、账号切换、遮挡层级。
10. 85 个纯 JVM 单测覆盖有限；UI/真实接口需手测。
11. 收藏统一在“库存→市场搜索空关键词”显示；“行情关注”分类已移除，不要加回。
12. 根页面二次返回退出；子页/弹窗必须正确拦截返回。

---

## 10. 近期版本

- **2.6.53**：收藏卡片长名称避让右上角移除按钮；发版文档与源码包整理。
- **2.6.52**：挂刀比例按 0–0.7 绿、0.7–0.8 黄、0.8–0.9 渐红分区过渡，>1 深红保持亮度下限。
- **2.6.51**：比例颜色可读性调整，关于页致谢移除旧参考项目。
- **2.6.50**：关于页作者与排版、计算器三位小数与连续颜色变化。
- **2.6.49**：关于页、品质选择器与挂刀计算器优化。
- **2.6.48**：品质选择器标签固定与挂刀计算器交互优化。
- **2.6.47**：挂刀计算器浮窗、订单簿点价与品质菜单优化。
- **2.6.46**：品质折叠分组、订单簿点价回填。
- **2.6.45**：行情页恢复售价 / 到手显示。
- **2.6.44**：库存 / 市场搜索左右滑动，顶部栏固定。
- **2.6.43**：品质切换（CS2 磨损/StatTrak/纪念品；Dota2/TF2 前缀）、收藏按当前品质、行情页隐藏上架控件、库存/市场搜索左右滑切换、空状态修复、文档。
- **2.6.42**：清理未使用代码/弃用 API、界面细节。
- **2.6.39**：确认结果统计（除 failed 外均成功）。
- **2.6.37**：收藏列表改 Reorderable 拖拽排序。
- **2.6.29**：市场搜索刷新动画/收藏价格刷新修复。
- **2.6.25**：市场搜索接口切换、中文名支持。
- **2.6.24**：市场搜索、收藏、刷新时间隔离。
- 更早见 `README.md` 版本列表。

如果要把源码上传 GitHub：先清理 `build/`、`.gradle/`、`.kotlin/` 等生成目录，确认保留 `app/src/main`、`app/src/test`、`docs/`、`README.md`、`HANDOFF.md`、`tools/` 等；是否初始化 Git 由用户决定。

---

## 11. 接手启动清单

1. 读第 0–5 节，先理解 `GuardStore`/`withSession`/`Vault`；
2. 读 `docs/USER_GUIDE.md` 了解用户可见行为；
3. 跑 `:app:testDebugUnitTest` 确认基线；
4. 改功能前 grep Store 方法与 Screen 调用点；
5. 网络/解析改动补单测；返回键/IME/浮层改动真机验证；
6. 版本 +1、构建 release、复制 APK 到 `/sdcard/Download/DSH-Go/`；
7. 未经用户确认，不删除账号/maFile/数据，不修改签名配置。
