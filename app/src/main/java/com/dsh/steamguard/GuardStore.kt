package com.dsh.steamguard

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.Base64
import kotlin.random.Random

enum class SessionStatus { UNKNOWN, VALID, EXPIRED }

enum class LoginPhase { IDLE, STARTING, VERIFYING, POLLING, SUCCESS, FAILED }

internal class LoginVerification(types: Set<Int>) {
    val deviceApproval = 4 in types
    val emailLink = 5 in types
    val remoteApproval = deviceApproval || emailLink
    val codeTypes = listOf(SteamApi.GUARD_DEVICE_CODE, SteamApi.GUARD_EMAIL_CODE).filter { it in types }
    var submitting by mutableStateOf(false)
    var codeError by mutableStateOf<String?>(null)
}

data class BatchOutcome(
    val succeeded: Int,
    val failed: Int,
    val failedIds: Set<String>
)

data class StorePrompt(
    val text: String,
    val actionLabel: String,
    val targetTab: String
)

private const val PRICE_REQUEST_INTERVAL_MS = 500L

class GuardStore(context: Context) {
    private val appContext = context.applicationContext
    private val vault = Vault(appContext)
    private val pendingSales = PendingSales(vault.pendingSales())
    var pendingInventoryKeys by mutableStateOf<Set<String>>(emptySet())
        private set
    private var inventoryWrites = 0L
    private var marketWrites = 0L
    private fun saveSales() {
        pendingInventoryKeys = pendingSales.assets(currentKey.orEmpty())
        if (!vault.savePendingSales(pendingSales.encode())) toast("未能保存待确认状态，请核对库存。")
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val refreshMutex = Mutex()

    var accounts by mutableStateOf<List<Account>>(emptyList())
        private set
    var currentKey by mutableStateOf<String?>(null)
        private set
    var dataVersion by mutableStateOf(0)
        private set
    private var accountStates by mutableStateOf<Map<String, SessionStatus>>(emptyMap())
    var sessionStatus: SessionStatus
        get() = accountStates[currentKey] ?: SessionStatus.UNKNOWN
        private set(value) {
            currentKey?.let { accountStates = accountStates + (it to value) }
        }

    fun accountStatusLabel(account: Account): String {
        val state = accountStates[account.key] ?: SessionStatus.UNKNOWN
        if (account.hasGuard && (state == SessionStatus.EXPIRED || account.steamId.isBlank())) return "仅本地令牌"
        var label = accountLabel(account, state, now())
        // 本地令牌未过期时先乐观显示已登录，避免等库存等服务端请求结束后才显示头像和状态。
        if (label == "待验证" && account.accessToken.isNotBlank() &&
            (SteamCrypto.jwtExpiry(account.accessToken) ?: Long.MAX_VALUE) > now()) {
            label = "已登录"
        }
        return if ((label == "待验证" || label == "需要重新验证") && account.key == currentKey && inventoryLoading)
            "正在验证" else label
    }

    internal var mergeReview by mutableStateOf<MergeReview?>(null)
        private set
    val hasPendingMerge: Boolean get() = duplicateReview(accounts) != null

    fun reviewDuplicate() {
        mergeReview = duplicateReview(accounts, currentKey) ?: duplicateReview(accounts)
    }

    fun dismissMerge() { mergeReview = null }

    fun close() = scope.cancel()
    var sessionMessage by mutableStateOf<String?>(null)
        private set
    var confirms by mutableStateOf<List<Confirmation>>(emptyList())
        private set
    private val confirmationLocks = mutableMapOf<String, Mutex>()
    private var confirmationGeneration = 0L
    private var confirmationFollowUp: Job? = null
    private var confirmationRequested = false
    private var manualRequested = false
    private var confirmationInventoryPending = false
    private var confirmationInventoryNotBefore = 0L
    var confirmsLoading by mutableStateOf(false)
        private set
    var confirmsError by mutableStateOf<String?>(null)
        private set
    var actionIds by mutableStateOf<Set<String>>(emptySet())
        private set
    var selectedConfirmationIds by mutableStateOf<Set<String>>(emptySet())
        private set
    var confirmationNeedsRefresh by mutableStateOf(false)
        private set

    private fun resetConfirmationState() {
        confirmationGeneration++
        confirmationFollowUp?.cancel()
        confirmationFollowUp = null
        confirmationRequested = false
        manualRequested = false
        confirmationInventoryPending = false
        confirmationInventoryNotBefore = 0L
        selectedConfirmationIds = emptySet()
        actionIds = emptySet()
        confirmsLoading = false
        confirmationNeedsRefresh = false
        confirmationLocks.entries.removeAll { (key, lock) -> !lock.isLocked && accounts.none { it.key == key } }
    }

    private fun currentConfirmationAccount(key: String, generation: Long) =
        currentAccount?.key == key && generation == confirmationGeneration

    fun selectConfirmations(ids: Set<String>) {
        if (!confirmsLoading && actionIds.isEmpty()) selectedConfirmationIds = ids
    }

    private fun updateConfirmations(list: List<Confirmation>) {
        val previous = confirms.associateBy { it.id }
        selectedConfirmationIds = list.filter { it.id in selectedConfirmationIds && it.sameTarget(previous[it.id]) }
            .mapTo(linkedSetOf()) { it.id }
        confirms = list
    }

    var marketListings by mutableStateOf<List<MarketListing>>(emptyList())
        private set
    internal var marketTabState by mutableStateOf(MarketTabState())
    internal var confirmationTabState by mutableStateOf(ConfirmationTabState())
        private set
    var marketLoading by mutableStateOf(false)
        private set
    var marketError by mutableStateOf<String?>(null)
        private set
    var marketActionIds by mutableStateOf<Set<String>>(emptySet())
        private set

    var inventoryItems by mutableStateOf<List<InventoryItem>>(emptyList())
        private set
    var inventoryLoading by mutableStateOf(false)
        private set
    var inventoryError by mutableStateOf<String?>(null)
        private set
    var delistProgress by mutableStateOf<MarketTaskProgress?>(null)
        private set
    var sellProgress by mutableStateOf<MarketTaskProgress?>(null)
        private set
    var marketCurrencyId by mutableStateOf(2023)
        private set

    var inventoryPrices by mutableStateOf<Map<String, PriceUiState>>(emptyMap())
        private set

    /** 行情关注为全局收藏，不绑定当前账号，也不随账号切换清理。 */
    var marketFavorites by mutableStateOf<List<MarketFavorite>>(emptyList())
        private set
    var marketFavoriteQuotes by mutableStateOf<Map<String, MarketFavoriteQuote>>(emptyMap())
        private set

    val isMarketBusy: Boolean
        get() = delistProgress != null || sellProgress != null || marketActionIds.isNotEmpty()

    var pendingLogins by mutableStateOf<List<PendingLogin>>(emptyList())
        private set
    private var pendingLoadingKey by mutableStateOf<String?>(null)
    var pendingError by mutableStateOf<String?>(null)
        private set
    var pendingActionIds by mutableStateOf<Set<Long>>(emptySet())
        private set

    var passwords by mutableStateOf<Map<String, String>>(emptyMap())
        private set

    var loginPhase by mutableStateOf(LoginPhase.IDLE)
        private set
    var loginStatus by mutableStateOf<String?>(null)
        private set
    var loginError by mutableStateOf<String?>(null)
        private set
    var loginChallenge by mutableStateOf<String?>(null)
        private set
    internal var loginVerification by mutableStateOf<LoginVerification?>(null)
        private set

    val isLoginActive: Boolean
        get() = loginPhase == LoginPhase.STARTING ||
            loginPhase == LoginPhase.VERIFYING ||
            loginPhase == LoginPhase.POLLING

    val messages = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val prompts = MutableSharedFlow<StorePrompt>(extraBufferCapacity = 8)

    var lastInventoryRefreshAt by mutableStateOf(0L)
        private set
    var inventoryCategory by mutableStateOf(InventoryParser.DEFAULT_CATEGORY)
        private set
    var lastMarketRefreshAt: Long = 0L
        private set
    var inventorySelectionResetVersion by mutableStateOf(0L)
        private set

    var lastConfirmRefreshAt: Long = 0L
        private set

    var marketTopRequest by mutableStateOf<MarketTopRequest?>(null)
        private set
    private var marketTopRequestSeq = 0L

    private var timeOffset = 0L
    private var lastTimeSync = 0L
    private var initialized = false

    private var loginJob: Job? = null
    private var loginCodeJob: Job? = null
    private var codeGate: CompletableDeferred<Unit>? = null
    private var loginClientId = 0L
    private var loginSteamId = 0L
    private var marketLoadingKey: String? = null
    private var inventoryLoadingKey: String? = null
    private var marketJob: Job? = null
    private var inventoryJob: Job? = null
    private var inventoryAutoLoadKey: String? = null
    private var inventoryGeneration = 0L
    private val priceCache = MarketPriceCache(appContext)
    private val priceRequests = Channel<PriceRequest>(Channel.UNLIMITED)
    private val priceWatchCounts = HashMap<String, Int>()
    private val queuedPriceKeys = HashSet<String>()
    private var priceWorkerJob: Job? = null

    val currentAccount: Account?
        get() = accounts.firstOrNull { it.key == currentKey } ?: accounts.firstOrNull()

    fun init() {
        if (initialized) return
        initialized = true
        SteamHttp.init(appContext)
        val raws = vault.load()
        accounts = raws.mapNotNull { Account.fromRaw(normalizeRawSession(it)) }
        passwords = vault.loadPasswords()
        marketFavorites = parseMarketFavorites(vault.loadMarketFavorites())
        marketFavoriteQuotes = parseMarketFavoriteQuotes(vault.loadMarketFavoriteQuotes())
        val saved = vault.loadLastKey()
        currentKey = accounts.firstOrNull { it.key == saved }?.key ?: accounts.firstOrNull()?.key
        pendingInventoryKeys = pendingSales.assets(currentKey.orEmpty())
        if (raws.isNotEmpty() && accounts.isEmpty()) toast("本地数据无法解析")
        if (vault.shouldReviewDuplicates() && hasPendingMerge) {
            reviewDuplicate()
            vault.markDuplicateReviewShown()
        }
        startPriceWorker()
        priceCache.pruneExpired()
        scope.launch {
            while (true) {
                delay(30 * 60 * 1000L)
                priceCache.pruneExpired()
            }
        }
    }

    fun now(): Long = System.currentTimeMillis() / 1000 + timeOffset
    fun nowMillis(): Long = System.currentTimeMillis() + timeOffset * 1000L

    fun markConfirmRefresh() {
        lastConfirmRefreshAt = System.currentTimeMillis()
    }

    fun updateInventoryCategory(category: String) {
        inventoryCategory = category
    }

    fun isMarketRefreshCoolingDown(cooldownMs: Long = 5_000L): Boolean {
        if (lastMarketRefreshAt <= 0L) return false
        val elapsed = System.currentTimeMillis() - lastMarketRefreshAt
        return elapsed in 0L..cooldownMs
    }

    fun isInventoryRefreshCoolingDown(cooldownMs: Long = 30_000L): Boolean {
        if (lastInventoryRefreshAt <= 0L) return false
        val elapsed = System.currentTimeMillis() - lastInventoryRefreshAt
        return elapsed in 0L..cooldownMs
    }

    /** 用 Steam 服务器时间校准本地时间，失败时保持现状（验证码仍可用本地时间离线计算）。 */
    suspend fun syncTime(force: Boolean = false) {
        val start = System.currentTimeMillis()
        if (!force && start - lastTimeSync < 10 * 60 * 1000L) return
        val server = SteamApi.queryTime() ?: return
        timeOffset = server - start / 1000
        lastTimeSync = start
    }

    fun toast(msg: String) {
        messages.tryEmit(msg)
    }

    fun loadAccountInfoCache(): String? = vault.loadAccountInfo()

    fun saveAccountInfoCache(json: String): Boolean = vault.saveAccountInfo(json)

    fun toggleMarketFavorite(item: InventoryItem): Boolean {
        val appId = item.appId
        val hash = item.marketHashName.ifBlank { item.displayName }.trim()
        if (appId <= 0 || hash.isBlank()) return false
        val existing = marketFavorites.firstOrNull { it.appId == appId && it.marketHashName == hash }
        val next = if (existing != null) {
            marketFavorites.filterNot { it.appId == appId && it.marketHashName == hash }
        } else {
            listOf(
                MarketFavorite(
                    appId = appId,
                    marketHashName = hash,
                    name = item.displayName.ifBlank { hash },
                    iconUrl = item.iconUrl,
                    type = item.type
                )
            ) + marketFavorites
        }
        marketFavorites = next
        vault.saveMarketFavorites(encodeMarketFavorites(next))
        if (existing != null && marketFavoriteQuotes.containsKey(existing.key)) {
            marketFavoriteQuotes = marketFavoriteQuotes - existing.key
            vault.saveMarketFavoriteQuotes(encodeMarketFavoriteQuotes(marketFavoriteQuotes))
        }
        return existing == null
    }

    fun removeMarketFavorite(favorite: MarketFavorite) {
        val next = marketFavorites.filterNot {
            it.appId == favorite.appId && it.marketHashName == favorite.marketHashName
        }
        if (next.size == marketFavorites.size) return
        marketFavorites = next
        vault.saveMarketFavorites(encodeMarketFavorites(next))
        if (marketFavoriteQuotes.containsKey(favorite.key)) {
            marketFavoriteQuotes = marketFavoriteQuotes - favorite.key
            vault.saveMarketFavoriteQuotes(encodeMarketFavoriteQuotes(marketFavoriteQuotes))
        }
    }

    fun updateMarketFavoriteQuote(key: String, quote: MarketFavoriteQuote) {
        val next = marketFavoriteQuotes + (key to quote)
        marketFavoriteQuotes = next
        vault.saveMarketFavoriteQuotes(encodeMarketFavoriteQuotes(next))
    }

    fun reorderMarketFavorites(ordered: List<MarketFavorite>) {
        val byKey = marketFavorites.associateBy { it.key }
        if (ordered.size != byKey.size) return
        val next = ordered.mapNotNull { byKey[it.key] }
        if (next.size != marketFavorites.size || next == marketFavorites) return
        marketFavorites = next
        vault.saveMarketFavorites(encodeMarketFavorites(next))
    }

    fun prompt(text: String, actionLabel: String, targetTab: String) {
        prompts.tryEmit(StorePrompt(text, actionLabel, targetTab))
    }

    fun consumeMarketTopRequest(id: Long) {
        if (marketTopRequest?.id == id) marketTopRequest = null
    }

    var switchTarget by mutableStateOf<String?>(null)
        private set
    var stoppingForSwitch by mutableStateOf(false)
        private set
    var confirmedCount by mutableStateOf(0)
        private set
    private val processing get() = isMarketBusy || actionIds.isNotEmpty()
    private fun blockAccountChange(): Boolean {
        if (!processing) return false
        toast("请在当前批量任务结束后再管理账号。")
        return true
    }

    fun select(account: Account) {
        if (currentKey == account.key || stoppingForSwitch) return
        if (processing) switchTarget = account.key else activate(account)
    }

    fun waitForTasks() { if (!stoppingForSwitch) switchTarget = null }

    fun stopAndSwitch() {
        if (switchTarget == null) return
        stoppingForSwitch = true
        finishSwitchIfIdle()
    }

    private fun finishSwitchIfIdle() {
        if (processing || !stoppingForSwitch) return
        val destination = switchTarget ?: return
        switchTarget = null
        stoppingForSwitch = false
        accounts.firstOrNull { it.key == destination }?.let(::activate)
    }

    private fun activate(account: Account) {
        currentKey = account.key
        vault.saveLastKey(account.key)
        confirms = emptyList()
        confirmsError = null
        clearMarketState()
        pendingLogins = emptyList()
        pendingError = null
        pendingActionIds = emptySet()
        sessionMessage = null
        dataVersion++
    }

    fun importRaw(input: String): Result<Account?> {
        if (processing) return Result.failure(IllegalStateException("请在批量任务结束后再导入账号。"))
        val trimmed = input.trim().removePrefix("\uFEFF")
        if (trimmed.isEmpty()) {
            return Result.failure(IllegalArgumentException("内容为空，请粘贴 maFile 的 JSON。"))
        }
        val normalized = runCatching { checkedImportSource(trimmed) }.getOrElse { return Result.failure(it) }
        val account = Account.fromRaw(normalized)?.takeIf { it.hasGuard }
            ?: return Result.failure(IllegalArgumentException("不是有效的 maFile：缺少 shared_secret。"))
        val secretBytes = runCatching { Base64.getDecoder().decode(account.sharedSecret) }.getOrNull()
            ?: return Result.failure(IllegalArgumentException("shared_secret 不是有效的 Base64 字符串。"))
        if (secretBytes.isEmpty()) {
            return Result.failure(IllegalArgumentException("shared_secret 为空。"))
        }
        if (account.identitySecret.isNotEmpty() &&
            runCatching { Base64.getDecoder().decode(account.identitySecret) }.isFailure
        ) {
            return Result.failure(IllegalArgumentException("identity_secret 不是有效的 Base64 字符串。"))
        }

        return runCatching {
            check(mergeReview == null) { "请先完成账号核对" }
            val review = matchImport(accounts, account)
            when {
                review == null -> {
                    val updated = accounts + account
                    check(vault.saveMerged(updated, null, account.key)) { "无法加密保存账号" }
                    accounts = updated
                    activate(account)
                    sessionStatus = SessionStatus.UNKNOWN
                    lastTimeSync = 0L
                    account
                }
                review.needsReview -> {
                    mergeReview = review
                    null
                }
                else -> commitMerge(review, approved = false)
            }
        }
    }

    fun approveMerge() {
        if (blockAccountChange()) return
        val review = mergeReview ?: return
        runCatching { commitMerge(review, approved = true) }
            .onSuccess { toast("已合并 ${it.accountName}，本机令牌已更新") }
            .onFailure { toast(it.message ?: "未能合并，原记录未修改") }
        mergeReview = null
    }

    private fun commitMerge(review: MergeReview, approved: Boolean): Account {
        // 核对框显示期间可能已经自动续期；以最新会话为准，但令牌变更必须重新核对。
        fun latest(snapshot: Account): Account {
            val fresh = accounts.singleOrNull { it.key == snapshot.key }
            check(fresh != null && fresh.accountName == snapshot.accountName && fresh.hasGuard == snapshot.hasGuard &&
                (!fresh.hasGuard || fresh.tokenOnlyRaw() == snapshot.tokenOnlyRaw())) { "账号已变化，请重新核对" }
            return fresh
        }
        val base = latest(review.existing)
        val incoming = if (review.fromDisk) latest(review.incoming) else review.incoming
        val current = MergeReview(base, incoming, review.fromDisk)
        val oldStatus = accountStates[base.key] ?: SessionStatus.UNKNOWN
        val result = current.merge(approved, oldStatus, now())
        val merged = result.account
        val next = mergedList(accounts, current, merged)
        val retired = buildSet {
            add(base.key)
            if (review.fromDisk) add(incoming.key)
            remove(merged.key)
        }
        val keepOther = review.fromDisk && currentKey != merged.key && currentKey !in retired
        val selected = if (keepOther) currentKey ?: merged.key else merged.key
        val nextPasswords = (passwords - retired).toMutableMap()
        if (merged.key !in nextPasswords && approved) {
            retired.singleOrNull()?.let { oldKey -> passwords[oldKey]?.let { nextPasswords[merged.key] = it } }
        }
        check(vault.saveMerged(next, nextPasswords.takeIf { it != passwords }, selected)) { "保存失败，未合并账号" }
        accounts = next
        passwords = nextPasswords
        accountStates = (accountStates - retired) + (merged.key to
            if (result.keepStatus) oldStatus else SessionStatus.UNKNOWN)
        if (!keepOther) activate(merged)
        lastTimeSync = 0L
        return merged
    }

    fun delete(account: Account) {
        if (blockAccountChange()) return
        val updated = accounts.filterNot { it.key == account.key }
        if (!vault.save(updated.map { it.raw })) {
            toast("删除失败：无法写入本机存储")
            return
        }
        accounts = updated
        accountStates = accountStates - account.key
        pendingSales.forget(account.key)
        saveSales()
        val map = passwords - account.key
        if (map != passwords) {
            passwords = map
            vault.savePasswords(map)
        }
        if (currentKey == account.key) {
            currentKey = updated.firstOrNull()?.key
            vault.saveLastKey(currentKey)
            confirms = emptyList()
            confirmsError = null
            clearMarketState()
            pendingLogins = emptyList()
            pendingError = null
            pendingActionIds = emptySet()
            sessionMessage = null
        }
        dataVersion++
        toast("已删除 ${account.accountName}")
    }

    private fun clearMarketState() {
        marketJob?.cancel()
        marketJob = null
        marketVariantCache.clear()
        pendingLoadingKey = null
        marketListings = emptyList()
        marketTabState = MarketTabState()
        confirmationTabState = ConfirmationTabState()
        pendingInventoryKeys = pendingSales.assets(currentKey.orEmpty())
        marketError = null
        marketActionIds = emptySet()
        marketLoading = false
        marketLoadingKey = null
        delistProgress = null
        sellProgress = null
        inventoryItems = emptyList()
        inventoryError = null
        inventoryLoading = false
        inventoryLoadingKey = null
        inventoryGeneration++
        inventoryJob?.cancel()
        inventoryJob = null
        inventoryAutoLoadKey = null
        inventoryTabState = InventoryTabState()
        resetConfirmationState()
        lastConfirmRefreshAt = 0L
        lastMarketRefreshAt = 0L
        lastInventoryRefreshAt = 0L
        marketTopRequest = null
        inventoryCategory = InventoryParser.DEFAULT_CATEGORY
        inventoryPrices = emptyMap()
        priceWatchCounts.clear()
    }

    fun watchInventoryPrice(item: InventoryItem) {
        if (!item.canFetchPrice) return
        val key = item.priceKey
        priceWatchCounts[key] = (priceWatchCounts[key] ?: 0) + 1
        val now = System.currentTimeMillis()
        val cached = priceCache.getFreshPrice(key, now)
        if (cached != null) {
            if (inventoryPrices[key]?.price != cached) {
                setPriceState(key, PriceUiState(price = cached))
            }
            return
        }
        if (!priceCache.shouldRequest(key, now)) {
            setPriceState(key, PriceUiState(failed = true))
            return
        }
        setPriceState(key, PriceUiState(loading = true))
        if (queuedPriceKeys.add(key)) {
            priceRequests.trySend(PriceRequest(key, item.appId, item.marketHashName))
        }
    }

    fun unwatchInventoryPrice(item: InventoryItem) {
        if (!item.canFetchPrice) return
        val key = item.priceKey
        val count = (priceWatchCounts[key] ?: 0) - 1
        if (count <= 0) {
            priceWatchCounts.remove(key)
        } else {
            priceWatchCounts[key] = count
        }
    }

    /** 用已加载的行情订单簿更新库存参考价，并写回共用缓存。 */
    fun updateInventoryPriceFromOrderBook(item: InventoryItem, priceCents: Long, currencyId: Int) {
        if (!item.canFetchPrice || priceCents <= 0L) return
        val price = MarketParser.formatMoney(priceCents, currencyId)
        priceCache.putPrice(item.priceKey, price)
        setPriceState(item.priceKey, PriceUiState(price = price))
    }

    private fun setPriceState(key: String, state: PriceUiState) {
        inventoryPrices = inventoryPrices + (key to state)
    }

    private fun startPriceWorker() {
        if (priceWorkerJob != null) return
        priceWorkerJob = scope.launch {
            for (request in priceRequests) {
                try {
                    if ((priceWatchCounts[request.key] ?: 0) <= 0) continue
                    val now = System.currentTimeMillis()
                    val cached = priceCache.getFreshPrice(request.key, now)
                    if (cached != null) {
                        setPriceState(request.key, PriceUiState(price = cached))
                        continue
                    }
                    if (!priceCache.shouldRequest(request.key, now)) {
                        setPriceState(request.key, PriceUiState(failed = true))
                        continue
                    }
                    setPriceState(request.key, PriceUiState(loading = true))
                    try {
                        val price = SteamApi.fetchLowestPrice(request.appId, request.marketHashName)
                        if (price != null) {
                            priceCache.putPrice(request.key, price)
                            setPriceState(request.key, PriceUiState(price = price))
                        } else {
                            priceCache.putFailure(request.key)
                            setPriceState(request.key, PriceUiState(failed = true))
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        priceCache.putFailure(request.key)
                        setPriceState(request.key, PriceUiState(failed = true))
                    }
                    delay(PRICE_REQUEST_INTERVAL_MS)
                } finally {
                    queuedPriceKeys.remove(request.key)
                }
            }
        }
    }

    fun passwordFor(account: Account): String? = passwords[account.key]

    fun removePassword(account: Account) {
        if (account.key !in passwords) return
        val map = passwords - account.key
        if (!vault.savePasswords(map)) {
            toast("删除密码失败：无法写入本机存储")
            return
        }
        passwords = map
        toast("已删除保存的密码")
    }

    private fun shouldRefresh(acc: Account): Boolean {
        if (acc.accessToken.isBlank()) return true
        val exp = SteamCrypto.jwtExpiry(acc.accessToken) ?: return false
        return exp - now() < 300
    }

    private fun replaceAccount(original: Account, newRaw: String): Account? {
        val newAcc = Account.fromRaw(newRaw) ?: return null
        val list = accounts.toMutableList()
        val idx = list.indexOfFirst { it.key == original.key }
        if (idx < 0 || list[idx] != original) return null
        if (newAcc.key != original.key && list.any { it.key == newAcc.key }) return null
        list[idx] = newAcc
        if (!vault.save(list.map { it.raw })) {
            return null
        }
        if (currentKey == original.key) {
            currentKey = newAcc.key
            vault.saveLastKey(newAcc.key)
        }
        accounts = list
        return newAcc
    }

    /** 将本机新生成/迁移得到的 Steam 令牌写回当前账号，保留登录状态和其它原始字段。 */
    fun installGuard(original: Account, newRaw: String): Result<Account> {
        if (currentAccount?.key != original.key) {
            return Result.failure(IllegalStateException("账号已切换，请返回账号页重试。"))
        }
        val candidate = Account.fromRaw(newRaw)
            ?: return Result.failure(IllegalStateException("验证器数据无效，无法保存。"))
        if (!candidate.hasGuard || candidate.steamId.isBlank() ||
            (original.steamId.isNotBlank() && candidate.steamId != original.steamId)
        ) {
            return Result.failure(IllegalStateException("验证器与当前账号不匹配，无法保存。"))
        }
        val saved = replaceAccount(original, newRaw)
            ?: return Result.failure(IllegalStateException("无法写入本机存储，请重试。"))
        dataVersion++
        return Result.success(saved)
    }

    private fun updateSessionAccount(
        original: Account?,
        steamId: String,
        accessToken: String,
        refreshToken: String,
        accountName: String?,
        password: String?,
        savePassword: Boolean
    ): Account {
        if (original != null && accounts.none { it.key == original.key }) error("账号已移除，请重新登录。")
        // 登录只写到 Steam 返回的身份。仅有名字的令牌需另行核对，不能因同名直接关联。
        val existing = accounts.firstOrNull { it.key == steamId }
        val updated = loggedInAccount(existing, steamId, accountName.orEmpty(), accessToken, refreshToken)
        if (existing == null) {
            val next = accounts + updated
            check(vault.save(next.map { it.raw })) { "无法加密保存登录状态" }
            accounts = next
        } else {
            check(replaceAccount(existing, updated.raw) != null) { "保存登录状态失败，请重试。" }
        }
        if (password == null) return updated
        val map = passwords.toMutableMap()
        if (!savePassword && original != null && original.key != updated.key) map.remove(original.key)
        if (savePassword) map[updated.key] = password else map.remove(updated.key)
        if (map != passwords) {
            if (vault.savePasswords(map)) passwords = map else toast("密码保存失败：无法写入本机存储")
        }
        return updated
    }

    private fun verifyLoginAccount(target: Account, username: String, steamId: Long) {
        if (steamId == 0L) {
            throw SteamApi.SteamApiException(2, "Steam 未返回账号 SteamID")
        }
        val returned = steamId.toString()
        if (target.steamId.isNotBlank() && target.steamId != returned) {
            throw SteamApi.SteamApiException(2, "输入的账号与当前令牌不匹配（SteamID 不一致）")
        }
        if (target.steamId.isBlank() &&
            target.accountName.isNotBlank() &&
            target.accountName != "Steam 账号" &&
            !username.equals(target.accountName, ignoreCase = true)
        ) {
            throw SteamApi.SteamApiException(2, "用户名与当前令牌不匹配")
        }
        if (!target.compatibleWith(returned) || (target.steamId.isBlank() && target.accountName == "Steam 账号")) {
            throw SteamApi.SteamApiException(2, "无法核对令牌身份，请从添加账号入口登录。")
        }
    }

    private fun loginErrorMessage(e: Exception): String = when (e) {
        is SteamApi.SteamApiException -> e.message ?: "登录失败"
        is SteamApi.SessionExpiredException -> e.message ?: "会话已失效"
        is IOException -> "无法连接 Steam，请检查网络后重试。"
        else -> e.message ?: "登录失败"
    }

    private suspend fun pollForLogin(
        clientIdInit: Long,
        steamId: Long,
        requestId: ByteArray,
        intervalSeconds: Float,
        target: Account?,
        username: String,
        password: String?,
        savePassword: Boolean,
        interactive: Boolean,
        qr: Boolean = false
    ): Account {
        var clientId = clientIdInit
        val intervalMs = (intervalSeconds.coerceIn(1f, 30f) * 1000f).toLong()
        val deadline = android.os.SystemClock.elapsedRealtime() + if (interactive) 120_000 else 15_000
        while (android.os.SystemClock.elapsedRealtime() < deadline) {
            try {
                val res = SteamApi.pollAuthSession(clientId, requestId)
                if (res.newClientId != 0L) {
                    clientId = res.newClientId
                    if (interactive && !qr) loginClientId = clientId
                }
                if (res.agreementSessionUrl.isNotBlank()) error("请在 Steam 官方应用中同意最新协议后重试。")
                if (qr && res.newChallengeUrl.isNotBlank()) {
                    loginChallenge = checkedChallenge(res.newChallengeUrl, clientId)
                    loginStatus = "请使用另一台设备上的 Steam 扫码"
                }
                if (qr && res.hadRemoteInteraction) {
                    loginStatus = "请在另一台设备上核对并批准登录"
                }
                if (res.complete) {
                    if (interactive && !qr) {
                        // 远端批准可能先于验证码请求返回，只由此轮询完成登录。
                        clearLoginVerification()
                        loginPhase = LoginPhase.POLLING
                        loginStatus = "正在完成登录…"
                    }
                    val resolvedId = loginSteamId(steamId, res)
                    var access = res.accessToken
                    var refresh = res.refreshToken
                    if (access.isBlank()) {
                        val pair = SteamApi.generateAccessTokenForApp(resolvedId, res.refreshToken)
                        access = pair.accessToken
                        if (pair.refreshToken.isNotBlank()) refresh = pair.refreshToken
                    }
                    if (access.isBlank()) {
                        throw SteamApi.SteamApiException(2, "Steam 未返回访问令牌，请重试。")
                    }
                    if (!interactive && currentAccount != target) throw CancellationException("账号已更新")
                    return updateSessionAccount(
                        target,
                        steamId = resolvedId.toString(),
                        accessToken = access,
                        refreshToken = refresh,
                        accountName = res.accountName.ifBlank { username },
                        password = password,
                        savePassword = savePassword
                    )
                }
            } catch (e: SteamApi.SteamApiException) {
                if (e.eresult !in setOf(29, 16) || android.os.SystemClock.elapsedRealtime() >= deadline) throw e
            }
            delay(intervalMs)
        }
        throw SteamApi.SteamApiException(16, "登录超时，请重试。")
    }

    private suspend fun autoRelogin(acc: Account, username: String, password: String): Account {
        if (username.isBlank() || username == "Steam 账号") {
            throw SteamApi.SessionExpiredException("缺少账号名，请手动输入账号密码登录。")
        }
        syncTime()
        val begin = try {
            SteamApi.beginAuthSession(username, password)
        } catch (e: SteamApi.SteamApiException) {
            if (e.eresult !in setOf(5, 15, 18, 21, 27)) throw e
            throw SteamApi.SessionExpiredException("自动登录失败：${e.message}")
        } catch (e: IOException) {
            throw IOException("无法连接 Steam，请检查网络后重试。", e)
        }
        verifyLoginAccount(acc, username, begin.steamId)
        val types = begin.allowedConfirmations.map { it.type }.toSet()
        if (SteamApi.GUARD_DEVICE_CODE in types) {
            if (!acc.hasGuard) throw SteamApi.SessionExpiredException("需要手机令牌验证，请手动登录。")
            val code = runCatching { SteamCrypto.generateAuthCode(acc.sharedSecret, now()) }.getOrNull()
                ?: throw SteamApi.SessionExpiredException("手机令牌密钥无效，无法自动登录。")
            try {
                SteamApi.submitSteamGuardCode(begin.clientId, begin.steamId, code, SteamApi.GUARD_DEVICE_CODE)
            } catch (e: SteamApi.SteamApiException) {
                if (e.eresult !in setOf(5, 15, 21, 27, 88)) throw e
                throw SteamApi.SessionExpiredException("自动登录失败：${e.message}")
            }
        } else if (SteamApi.GUARD_EMAIL_CODE in types || 4 in types || 5 in types) {
            throw SteamApi.SessionExpiredException("自动登录需要邮箱验证码或手机确认，请点击手动登录。")
        }
        val updated = pollForLogin(
            clientIdInit = begin.clientId,
            steamId = begin.steamId,
            requestId = begin.requestId,
            intervalSeconds = begin.intervalSeconds,
            target = acc,
            username = username,
            password = password,
            savePassword = true,
            interactive = false
        )
        return updated
    }

    private suspend fun refreshOrThrow(acc: Account): Account {
        var refreshed: Account? = null
        if (acc.refreshToken.isNotBlank()) {
            refreshed = try {
                SteamApi.refreshAccessToken(acc)
            } catch (e: SteamApi.SessionExpiredException) {
                null
            } catch (e: IOException) {
                val msg = "无法连接 Steam，请检查网络后重试。"
                if (currentAccount == acc) sessionMessage = msg
                throw IOException(msg, e)
            }
        }
        if (currentAccount != acc) throw CancellationException("账号已切换或更新")
        if (refreshed != null) {
            val saved = replaceAccount(acc, refreshed.raw) ?: error("无法保存更新后的登录状态")
            sessionStatus = SessionStatus.VALID
            sessionMessage = null
            return saved
        }

        val savedPassword = passwordFor(acc)
        if (savedPassword != null && acc.hasGuard && acc.steamId.isNotBlank() && !isLoginActive) {
            try {
                val auto = autoRelogin(acc, acc.accountName, savedPassword)
                sessionStatus = SessionStatus.VALID
                sessionMessage = null
                return auto
            } catch (e: SteamApi.SessionExpiredException) {
                if (currentAccount != acc) throw CancellationException("账号已切换或更新")
                sessionStatus = SessionStatus.EXPIRED
                sessionMessage = e.message ?: "登录已失效，请重新登录。"
                throw e
            } catch (e: IOException) {
                val msg = "无法连接 Steam，请检查网络后重试。"
                if (currentAccount == acc) sessionMessage = msg
                throw IOException(msg, e)
            }
        }

        val msg = if (acc.refreshToken.isBlank()) {
            "尚未登录 Steam。"
        } else {
            "登录已失效，请重新登录。"
        }
        sessionStatus = SessionStatus.EXPIRED
        sessionMessage = msg
        throw SteamApi.SessionExpiredException(msg)
    }

    suspend fun <T> withSession(
        hint: String = "读取确认信息",
        expectedKey: String? = null,
        retryOnExpiry: Boolean = true,
        block: suspend (Account) -> T
    ): T {
        fun requireAccount(): Account {
            val acc = currentAccount ?: throw IllegalStateException("请先登录 Steam。")
            if (expectedKey != null && acc.key != expectedKey) {
                throw CancellationException("账号已切换")
            }
            if (acc.steamId.isBlank()) {
                sessionStatus = SessionStatus.EXPIRED
                throw SteamApi.SessionExpiredException("请先核对账号或登录 Steam。")
            }
            if (acc.accessToken.isBlank() && acc.refreshToken.isBlank() && passwordFor(acc) == null) {
                val msg = "尚未登录 Steam，点击输入密码登录后可$hint。"
                sessionStatus = SessionStatus.EXPIRED
                sessionMessage = msg
                throw SteamApi.SessionExpiredException(msg)
            }
            return acc
        }

        var acc = requireAccount()
        if (shouldRefresh(acc)) acc = refreshSession(acc)
        return try {
            block(acc)
        } catch (e: SteamApi.SessionExpiredException) {
            if (!retryOnExpiry) throw e
            val refreshed = refreshSession(acc)
            block(refreshed)
        }
    }

    suspend fun checkedExportRaw(account: Account): String {
        check(account.hasGuard) { "本机没有此账号的令牌" }
        return withSession(hint = "检查登录状态", expectedKey = account.key) { latest ->
            check(latest.hasGuard && latest.steamId.isNotEmpty()) { "账号缺少令牌或 SteamID" }
            val subject = loginSubject(latest.accessToken)
            val refreshSubject = loginSubject(latest.refreshToken)
            check(subject?.toString() == latest.steamId &&
                (refreshSubject == null || refreshSubject.toString() == latest.steamId)) { "登录信息与账号不符" }
            val devices = SteamApi.fetchAuthorizedSessions(latest)
            check(devices.requestingTokenId.isNotBlank() || devices.sessions.isNotEmpty()) { "未能核实当前会话" }
            if (currentAccount != latest) throw CancellationException("账号已更新")
            sessionStatus = SessionStatus.VALID
            sessionMessage = null
            normalizeRawSession(latest.raw)
        }
    }

    /** 同一账号的会话刷新只串行一次，普通的 Steam 请求不再占用全局锁。 */
    private suspend fun refreshSession(acc: Account): Account = refreshMutex.withLock {
        val latest = currentAccount ?: throw IllegalStateException("请先登录 Steam。")
        if (latest.key != acc.key) throw CancellationException("账号已切换")
        if (sessionStatus == SessionStatus.EXPIRED && latest == acc) {
            throw SteamApi.SessionExpiredException(sessionMessage ?: "登录已失效，请重新登录。")
        }
        if (latest != acc && !shouldRefresh(latest)) {
            latest
        } else {
            refreshOrThrow(latest)
        }
    }

    fun startConfirmationsRefresh(manual: Boolean = false) {
        requestConfirmationList(manual)
        if (currentAccount?.hasGuard == true && sessionStatus != SessionStatus.EXPIRED && !isLoginActive) {
            scope.launch { loadPendingLogins(silent = true) }
        }
    }

    private fun requestConfirmationList(manual: Boolean = false) {
        if (currentAccount?.canConfirm != true || stoppingForSwitch) return
        confirmationRequested = true
        manualRequested = manualRequested || manual
        drainConfirmationRefresh()
    }

    private fun drainConfirmationRefresh() {
        if (!confirmationRequested || confirmsLoading || actionIds.isNotEmpty() || stoppingForSwitch) return
        if (sessionStatus == SessionStatus.EXPIRED) return
        val wait = if (manualRequested) 0L else confirmationDelay(lastConfirmRefreshAt, System.currentTimeMillis())
        if (wait > 0L) {
            if (confirmationFollowUp?.isActive == true) return
            val generation = confirmationGeneration
            confirmationFollowUp = scope.launch {
                delay(wait)
                if (generation != confirmationGeneration) return@launch
                confirmationFollowUp = null
                drainConfirmationRefresh()
            }
            return
        }
        val manual = manualRequested
        val restoreOnFailure = manual && confirmationFollowUp?.isActive == true
        val generation = confirmationGeneration
        confirmationFollowUp?.cancel()
        confirmationFollowUp = null
        manualRequested = false
        confirmationRequested = false
        scope.launch {
            loadConfirmations(silent = true, forceTimeSync = manual)
            if (restoreOnFailure && generation == confirmationGeneration && confirmsError != null &&
                confirmationDelay(lastConfirmRefreshAt, System.currentTimeMillis()) > 0L) requestConfirmationList()
        }
    }

    suspend fun loadConfirmations(silent: Boolean = false, forceTimeSync: Boolean = false) {
        val acc0 = currentAccount ?: return
        val key = acc0.key
        if (!acc0.canConfirm || confirmsLoading || actionIds.isNotEmpty()) return
        val generation = confirmationGeneration
        if (acc0.accessToken.isBlank() && acc0.refreshToken.isBlank() && passwordFor(acc0) == null) {
            sessionStatus = SessionStatus.EXPIRED
            sessionMessage = "尚未登录 Steam，点击输入密码登录后可读取确认信息。"
            confirmsError = sessionMessage
            if (!silent) toast(sessionMessage!!)
            return
        }
        confirmsLoading = true
        try {
            // 切回同一账号时，等待前一代还在途的请求退出，再取新列表。
            confirmationLocks.getOrPut(key) { Mutex() }.withLock {
                if (!currentConfirmationAccount(key, generation)) return
                syncTime(force = forceTimeSync)
                if (!currentConfirmationAccount(key, generation)) return
                val started = System.currentTimeMillis()
                val list = withSession(hint = "读取确认信息", expectedKey = key) { acc ->
                    if (!currentConfirmationAccount(key, generation)) throw CancellationException("账号已更新")
                    SteamApi.fetchConfirmations(acc, now())
                }
                if (!currentConfirmationAccount(key, generation)) return
                updateConfirmations(list)
                val checkInventory = pendingSales.observe(key, list.filter { it.type == 3 || it.type <= 0 }, started)
                confirmsError = null
                confirmationNeedsRefresh = false
                sessionStatus = SessionStatus.VALID
                sessionMessage = null
                markConfirmRefresh()
                // 外部确认或拒绝后，未返回挂单号的资产还需要一次完整库存回读。
                if (checkInventory) refreshInventoryAfterConfirmation(key, generation)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!currentConfirmationAccount(key, generation)) return
            val msg = friendly(e)
            confirmsError = msg
            if (e is SteamApi.SessionExpiredException) {
                sessionStatus = SessionStatus.EXPIRED
                sessionMessage = msg
            } else if (e is IOException) {
                sessionMessage = msg
            }
            if (!silent && confirms.isEmpty()) toast(msg)
        } finally {
            if (currentConfirmationAccount(key, generation)) {
                confirmsLoading = false
                drainConfirmationRefresh()
            }
        }
    }

    fun refreshMarketInBackground() {
        scope.launch { loadMarketListings(silent = true, notifyNewTop = true) }
    }

    suspend fun loadMarketListings(silent: Boolean = false, notifyNewTop: Boolean = false) {
        val acc = currentAccount ?: return
        val key = acc.key
        val generation = confirmationGeneration
        if (marketLoadingKey == key) return
        val previousListingIds = marketListings.map { it.listingId }.toSet()
        val revision = marketWrites
        if (acc.accessToken.isBlank() && acc.refreshToken.isBlank() && passwordFor(acc) == null) {
            if (currentAccount?.key != key) return
            marketListings = emptyList()
            marketError = "尚未登录 Steam，点击输入密码登录后可读取在售物品。"
            sessionStatus = SessionStatus.EXPIRED
            sessionMessage = "尚未登录 Steam，点击输入密码登录。"
            if (!silent) toast(marketError!!)
            return
        }
        marketLoading = true
        marketLoadingKey = key
        try {
            if (!silent) marketError = null
            val list = withSession(hint = "读取在售物品", expectedKey = key) { acc1 ->
                SteamApi.fetchMarketListings(acc1)
            }
            if (!currentConfirmationAccount(key, generation)) return
            if (revision != marketWrites) return
            marketListings = list
            marketTabState.selectedIds.value = marketTabState.selectedIds.value.intersect(list.mapTo(hashSetOf()) { it.listingId })
            val active = pendingSales.resolve(key, list.mapTo(hashSetOf()) { it.listingId })
            if (active.isNotEmpty()) {
                inventoryWrites++
                inventoryItems = inventoryItems.filterNot { it.selectionKey in active }
                saveSales()
            }
            list.firstOrNull()?.currencyId?.let { if (it > 0) marketCurrencyId = it }
            marketError = null
            sessionStatus = SessionStatus.VALID
            sessionMessage = null
            lastMarketRefreshAt = System.currentTimeMillis()
            if (notifyNewTop && previousListingIds.isNotEmpty()) {
                val newIds = list.map { it.listingId }.toSet()
                if (newIds.any { it !in previousListingIds }) {
                    marketTopRequestSeq += 1L
                    marketTopRequest = MarketTopRequest(marketTopRequestSeq, key, animate = true)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!currentConfirmationAccount(key, generation)) return
            val msg = friendly(e)
            marketError = msg
            if (e is SteamApi.SessionExpiredException) {
                sessionStatus = SessionStatus.EXPIRED
                sessionMessage = msg
            } else if (e is IOException) {
                sessionMessage = msg
            }
            if (!silent && marketListings.isEmpty()) toast(msg)
        } finally {
            if (marketLoadingKey == key && currentConfirmationAccount(key, generation)) {
                marketLoading = false
                marketLoadingKey = null
            }
        }
    }

    fun startCancelMarketListings(ids: Set<String>) {
        if (ids.isEmpty() || stoppingForSwitch || isLoginActive) return
        if (isMarketBusy) {
            toast("正在处理市场任务，请稍候。")
            return
        }
        val acc = currentAccount ?: return
        val key = acc.key
        val targets = marketListings.filter { it.listingId in ids }
        if (targets.isEmpty()) return
        val targetIds = targets.map { it.listingId }.toSet()
        marketActionIds = marketActionIds + targetIds
        delistProgress = MarketTaskProgress(
            MarketTaskKind.DELIST, 0, targets.size, targets.first().listingId, targets.first().displayName
        )
        marketJob = scope.launch {
            var succeeded = 0
            var failed = 0
            var firstError: String? = null
            var stopReason: String? = null
            var verifyListings = false
            try {
                for ((index, item) in targets.withIndex()) {
                    if (currentAccount?.key != key || stoppingForSwitch) break
                    delistProgress = MarketTaskProgress(
                        MarketTaskKind.DELIST, index, targets.size, item.listingId, item.displayName
                    )
                    if (index > 0) delay(Random.nextLong(500L, 701L))
                    if (stoppingForSwitch) break
                    try {
                        val submitted = withSession(hint = "下架在售物品", expectedKey = key) { a ->
                            if (stoppingForSwitch) return@withSession false
                            try {
                                SteamApi.cancelMarketListing(a, item.listingId)
                            } catch (e: SteamApi.SteamApiException) {
                                if (e.eresult == 84) throw e
                                failed++
                                if (firstError == null) firstError = friendly(e)
                                return@withSession false
                            }
                            true
                        }
                        if (!submitted) continue
                        succeeded++
                        if (currentAccount?.key == key) {
                            marketWrites++
                            marketTabState.selectedIds.value -= item.listingId
                            marketListings = marketListings.filterNot { it.listingId == item.listingId }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: SteamApi.SessionExpiredException) {
                        val msg = friendly(e)
                        stopReason = msg
                        sessionStatus = SessionStatus.EXPIRED
                        sessionMessage = msg
                        marketError = msg
                        break
                    } catch (e: SteamApi.SteamApiException) {
                        // 限频或会话续期失败都不能继续发送下一笔。
                        stopReason = friendly(e)
                        break
                    } catch (e: Exception) {
                        val timeout = generateSequence<Throwable>(e) { it.cause }.any { it is SocketTimeoutException }
                        verifyListings = !timeout
                        stopReason = if (timeout) "下架超时，已停止，请稍后刷新核对。" else "下架结果未确认，已停止，请核对在售列表。"
                        break
                    }
                }
                val summary = buildList {
                    if (succeeded > 0) add("已下架 $succeeded 件")
                    if (failed > 0) add(if (succeeded == 0 && stopReason == null) firstError ?: "下架失败" else "失败 $failed 件")
                    stopReason?.let { add(it) }
                }
                if (summary.isNotEmpty()) toast(summary.joinToString("，"))
            } finally {
                if (currentAccount?.key == key) delistProgress = null
                marketActionIds = marketActionIds - targetIds
                finishSwitchIfIdle()
            }
            if ((verifyListings || (stopReason == null && succeeded > 0)) && currentAccount?.key == key && !stoppingForSwitch) {
                refreshMarketInBackground()
            }
        }
    }

    internal var inventoryTabState by mutableStateOf(InventoryTabState())
        private set

    fun needsInventoryAutoLoad(): Boolean {
        val key = currentAccount?.key ?: return false
        return inventoryAutoLoadKey != key
    }

    fun startInventoryLoad(silent: Boolean = false): Job? {
        val acc = currentAccount ?: return null
        inventoryJob?.takeIf { it.isActive }?.let { return it }
        val generation = ++inventoryGeneration
        val job = scope.launch {
            // 同一账号只保留一个加载任务；旧请求在途时合并补刷，不把旧结果当作确认后的库存。
            do {
                val afterConfirmation = confirmationInventoryPending
                if (afterConfirmation) {
                    while (true) {
                        if (currentAccount?.key != acc.key || inventoryGeneration != generation) return@launch
                        if (sessionStatus == SessionStatus.EXPIRED) {
                            confirmationInventoryPending = false
                            return@launch
                        }
                        val waitMs = confirmationInventoryNotBefore - System.currentTimeMillis()
                        if (waitMs <= 0L) break
                        delay(waitMs)
                    }
                    confirmationInventoryPending = false
                }
                loadInventoryInternal(silent || afterConfirmation, acc.key, generation, afterConfirmation)
            } while (inventoryGeneration == generation && confirmationInventoryPending)
        }
        inventoryJob = job
        return job
    }

    suspend fun loadInventory(silent: Boolean = false) {
        startInventoryLoad(silent)?.join()
    }

    private suspend fun loadInventoryInternal(
        silent: Boolean, key: String, generation: Long, afterConfirmation: Boolean
    ) {
        val acc = currentAccount ?: return
        if (acc.key != key) return
        if (inventoryLoadingKey == key) return
        if (acc.accessToken.isBlank() && acc.refreshToken.isBlank() && passwordFor(acc) == null) {
            if (currentAccount?.key != key || inventoryGeneration != generation) return
            inventoryItems = emptyList()
            inventoryError = "尚未登录 Steam，点击输入密码登录后可读取库存。"
            sessionStatus = SessionStatus.EXPIRED
            sessionMessage = "尚未登录 Steam，点击输入密码登录。"
            if (!silent) toast(inventoryError!!)
            return
        }
        if (currentAccount?.key != key || inventoryGeneration != generation) return
        inventoryLoading = !afterConfirmation
        inventoryLoadingKey = key
        inventoryAutoLoadKey = key
        try {
            if (!silent) inventoryError = null
            // 初次加载可以逐分类展示；有快照时只整体替换，避免选中项和滚动位置被半份列表清掉。
            val streamInitial = !afterConfirmation && inventoryItems.isEmpty()
            val pendingSnapshot = pendingSales.snapshot(key)
            val revision = inventoryWrites
            val list = withSession(hint = "读取库存物品", expectedKey = key) { acc1 ->
                if (!streamInitial) {
                    SteamApi.fetchInventory(acc1)
                } else {
                    SteamApi.fetchInventory(acc1) { partial ->
                        withContext(Dispatchers.Main.immediate) {
                            if (currentAccount?.key == key && inventoryGeneration == generation && !confirmationInventoryPending && revision == inventoryWrites) {
                                inventoryItems = partial
                            }
                        }
                    }
                }
            }
            if (currentAccount?.key != key || inventoryGeneration != generation || confirmationInventoryPending) return
            if (revision != inventoryWrites) {
                if (streamInitial) confirmationInventoryPending = true
                return
            }
            if (pendingSales.reconcile(pendingSnapshot, list.mapTo(hashSetOf()) { it.selectionKey })) saveSales()
            inventoryItems = list
            inventoryTabState.reconcile(list)
            inventoryError = null
            sessionStatus = SessionStatus.VALID
            sessionMessage = null
            lastInventoryRefreshAt = System.currentTimeMillis()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (currentAccount?.key != key || inventoryGeneration != generation) return
            if (e is SteamApi.SteamApiException && e.eresult == 84) {
                confirmationInventoryNotBefore = System.currentTimeMillis() + 5_000L
            }
            if (confirmationInventoryPending && e !is SteamApi.SessionExpiredException) return
            val msg = friendly(e)
            inventoryError = msg
            if (e is SteamApi.SessionExpiredException) {
                sessionStatus = SessionStatus.EXPIRED
                sessionMessage = msg
            } else if (e is IOException) {
                sessionMessage = msg
            }
            if (!silent && inventoryItems.isEmpty()) toast(msg)
        } finally {
            if (inventoryGeneration == generation && inventoryLoadingKey == key) {
                inventoryLoading = false
                inventoryLoadingKey = null
            }
        }
    }

    fun startSellInventoryItems(requests: List<InventorySellRequest>) {
        if (requests.isEmpty() || stoppingForSwitch || isLoginActive) return
        if (isMarketBusy) {
            toast("正在处理市场任务，请稍候。")
            return
        }
        val acc = currentAccount ?: return
        val key = acc.key
        val targetIds = requests.map { it.itemKey }.toSet()
        val available = inventoryItems.associateBy { it.selectionKey }
        if (targetIds.size != requests.size || requests.any {
                it.itemKey in pendingInventoryKeys || it.amount <= 0 || available[it.itemKey]?.amount != it.amount
            }) {
            toast("库存已变化或物品待确认，请重新选择。")
            return
        }
        marketActionIds = marketActionIds + targetIds
        sellProgress = MarketTaskProgress(
            MarketTaskKind.SELL, 0, requests.size, requests.first().itemKey, requests.first().displayName
        )
        marketJob = scope.launch {
            var succeeded = 0
            var pending = 0
            var failed = 0
            var firstError: String? = null
            var stopMessage: String? = null
            var taskClosed = false
            fun closeTask() {
                if (taskClosed) return
                taskClosed = true
                if (currentAccount?.key == key) {
                    sellProgress = null
                    inventorySelectionResetVersion++
                }
            }
            try {
                for ((index, request) in requests.withIndex()) {
                    if (currentAccount?.key != key || stoppingForSwitch) break
                    sellProgress = MarketTaskProgress(
                        MarketTaskKind.SELL, index, requests.size, request.itemKey, request.displayName
                    )
                    if (index > 0) delay(Random.nextLong(500L, 701L))
                    if (stoppingForSwitch) break
                    try {
                        val result = withSession(hint = "上架库存物品", expectedKey = key) { a ->
                            if (stoppingForSwitch) return@withSession null
                            SteamApi.sellMarketItem(a, request)
                        } ?: break
                        when {
                            result.pending -> {
                                pending++
                                pendingSales.add(PendingSale(key, request.itemKey, result.listingId,
                                    result.emailConfirmation, System.currentTimeMillis()))
                                saveSales()
                            }
                            result.listingId != null -> {
                                succeeded++
                                inventoryWrites++
                                if (currentAccount?.key == key) {
                                    inventoryItems = inventoryItems.filterNot {
                                        it.selectionKey == request.itemKey
                                    }
                                }
                            }
                            else -> {
                                failed++
                                if (firstError == null) firstError = "上架响应异常"
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: SteamApi.SessionExpiredException) {
                        val msg = friendly(e)
                        firstError = msg
                        sessionStatus = SessionStatus.EXPIRED
                        sessionMessage = msg
                        failed += requests.drop(index).size
                        break
                    } catch (e: IOException) {
                        var timedOut = false
                        var cause: Throwable? = e
                        while (cause != null) {
                            if (cause is SocketTimeoutException) {
                                timedOut = true
                                break
                            }
                            val message = cause.message.orEmpty()
                            if (
                                message.contains("timeout", ignoreCase = true) ||
                                message.contains("timed out", ignoreCase = true) ||
                                message.contains("超时")
                            ) {
                                timedOut = true
                                break
                            }
                            cause = cause.cause
                        }
                        val msg = if (timedOut) "上架超时，稍后再试" else "上架结果未确认，请刷新核对。"
                        firstError = msg
                        if (timedOut) stopMessage = msg
                        failed += requests.drop(index).size
                        break
                    } catch (e: Exception) {
                        if (e is SteamApi.SteamApiException && e.eresult == 84) {
                            val msg = "请求过于频繁，请稍后再试"
                            firstError = msg
                            stopMessage = msg
                            failed += requests.drop(index).size
                            break
                        }
                        failed++
                        if (firstError == null) firstError = friendly(e)
                    }
                }
                closeTask()
                if (succeeded > 0 || pending > 0) {
                    val parts = mutableListOf<String>()
                    if (succeeded > 0) parts.add("已上架 $succeeded 件")
                    if (pending > 0) parts.add("待确认 $pending 件")
                    if (failed > 0) parts.add("失败 $failed 件")
                    stopMessage?.let { parts.add(it) }
                    val text = parts.joinToString("，")
                    when {
                        stoppingForSwitch -> toast(text)
                        acc.canConfirm -> prompt(text, "去确认", "confirmations")
                        pending > 0 -> toast("$text，请在 Steam 官方应用中确认")
                        else -> toast(text)
                    }
                } else if (failed > 0) {
                    toast(firstError ?: "上架失败")
                }
            } finally {
                closeTask()
                marketActionIds = marketActionIds - targetIds
                finishSwitchIfIdle()
            }
            if (currentAccount?.key == key && !stoppingForSwitch && (succeeded > 0 || pending > 0)) {
                requestConfirmationList()
                refreshMarketInBackground()
            }
        }
    }

    suspend fun respond(confirmation: Confirmation, accept: Boolean) {
        if (confirmation in confirms) respondMany(setOf(confirmation.id), accept)
    }

    /** 只接收二次确认时的快照；界面离开后，已获用户授权的任务仍归 GuardStore 管理。 */
    fun startConfirmationAction(key: String, targets: List<Confirmation>, accept: Boolean) {
        if (currentAccount?.key != key || targets.isEmpty()) return
        if (targets != confirms.filter { it.id in selectedConfirmationIds }) {
            toast("确认列表有变化，请重新选择。")
            return
        }
        scope.launch { respondMany(targets.mapTo(linkedSetOf()) { it.id }, accept) }
    }

    private fun refreshInventoryAfterConfirmation(key: String, generation: Long) {
        if (!currentConfirmationAccount(key, generation) || sessionStatus == SessionStatus.EXPIRED) return
        confirmationInventoryPending = true
        inventoryLoading = false
        startInventoryLoad(silent = true)
    }

    suspend fun respondMany(ids: Set<String>, accept: Boolean): BatchOutcome {
        val incomplete = BatchOutcome(0, ids.size, ids)
        val account = currentAccount ?: return incomplete
        if (stoppingForSwitch || isLoginActive || !account.canConfirm || ids.isEmpty() || confirmsLoading || actionIds.isNotEmpty()) return incomplete
        if (confirmationNeedsRefresh) {
            toast("上次操作结果未完全核实，请先刷新确认列表。")
            return incomplete
        }
        val key = account.key
        val generation = confirmationGeneration
        val targets = confirms.filter { it.id in ids }
        if (targets.size != ids.size) return incomplete
        val lock = confirmationLocks.getOrPut(key) { Mutex() }
        if (!lock.tryLock()) return incomplete
        confirmedCount = 0
        actionIds = ids
        selectedConfirmationIds = ids
        try {
            syncTime()
            if (!currentConfirmationAccount(key, generation) || stoppingForSwitch) return incomplete
            val result = withSession(hint = "处理确认", expectedKey = key, retryOnExpiry = false) { acc ->
                SteamApi.respondMany(acc, targets, accept, { stoppingForSwitch }, { confirmedCount = it }) {
                    if (!currentConfirmationAccount(key, generation)) throw CancellationException("账号已更新")
                    now()
                }
            }
            if (!currentConfirmationAccount(key, generation)) return incomplete
            val succeeded = result.successful
            confirmedCount = succeeded.size
            val failedIds = ids - succeeded
            val originals = targets.associateBy { it.id }
            updateConfirmations((result.latest ?: confirms).filterNot {
                it.id in succeeded && it.sameTarget(originals[it.id])
            })
            val errorMsg = when (val error = result.error) {
                null -> null
                is SocketTimeoutException -> "Steam 响应超时"
                is IOException -> "网络连接中断"
                else -> friendly(error)
            }
            if (result.error is SteamApi.SessionExpiredException) {
                sessionStatus = SessionStatus.EXPIRED
                sessionMessage = errorMsg
            }
            if (result.error is SteamApi.SteamApiException && result.error.eresult == 84) {
                confirmationInventoryNotBefore = System.currentTimeMillis() + 5_000L
            }
            confirmationNeedsRefresh = result.failed.isNotEmpty() && result.error != null
            confirmsError = if (result.unknown.isNotEmpty()) null else errorMsg
            // 操作不是列表刷新，不能推迟已排队的补刷；限频时例外，先退避再读。
            if (result.error is SteamApi.SteamApiException && result.error.eresult == 84) markConfirmRefresh()
            val summary = result.summary(accept, ids.size)
            toast(if (errorMsg == null) summary else "$summary。$errorMsg")
            val marketDone = targets.filter { it.type == 3 && it.id in succeeded }
            if (marketDone.isNotEmpty()) {
                val resolved = pendingSales.resolve(key, marketDone.mapNotNullTo(hashSetOf()) { it.creatorId })
                if (resolved.isNotEmpty()) {
                    if (accept) {
                        inventoryWrites++
                        inventoryItems = inventoryItems.filterNot { it.selectionKey in resolved }
                    }
                    saveSales()
                }
                if (!stoppingForSwitch) {
                    if (accept) refreshInventoryAfterConfirmation(key, generation)
                    if (pendingInventoryKeys.isNotEmpty()) requestConfirmationList()
                }
            }
            return BatchOutcome(succeeded.size, failedIds.size, failedIds)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!currentConfirmationAccount(key, generation)) return incomplete
            val msg = friendly(e)
            if (e is SteamApi.SessionExpiredException) {
                sessionStatus = SessionStatus.EXPIRED
                sessionMessage = msg
            }
            toast(msg)
            return incomplete
        } finally {
            if (currentConfirmationAccount(key, generation)) actionIds = emptySet()
            lock.unlock()
            finishSwitchIfIdle()
            if (currentConfirmationAccount(key, generation)) drainConfirmationRefresh()
        }
    }

    // ---- 密码登录 ----

    private fun completeLogin(updated: Account) {
        activate(updated)
        sessionStatus = SessionStatus.VALID
        mergeReview = duplicateReview(accounts, updated.key)
        sessionMessage = null
        loginChallenge = null
        loginPhase = LoginPhase.SUCCESS
        loginStatus = "登录成功"
        loginError = null
        toast("已登录 ${updated.accountName}")
    }

    fun startQrSignIn(expectedKey: String?) {
        if (blockAccountChange()) return
        if (isLoginActive) return
        dismissLogin()
        loginPhase = LoginPhase.STARTING
        loginStatus = "正在获取二维码…"
        loginJob = scope.launch {
            try {
                val target = expectedKey?.let { key ->
                    accounts.firstOrNull { it.key == key && it.steamId.isNotBlank() }
                        ?: error("该账号尚无 SteamID，请先用密码登录。")
                }
                while (true) {
                    val request = SteamApi.beginQrSignIn()
                    loginPhase = LoginPhase.POLLING
                    loginChallenge = request.challenge
                    loginStatus = "请使用另一台设备上的 Steam 扫码"
                    try {
                        val updated = pollForLogin(request.clientId, target?.steamId?.toLongOrNull() ?: 0L,
                            request.requestId, request.intervalSeconds, target, "", null, false,
                            interactive = true, qr = true)
                        completeLogin(updated)
                        break
                    } catch (e: SteamApi.SteamApiException) {
                        if (e.eresult !in setOf(16, 27)) throw e
                        loginChallenge = null
                        loginStatus = "二维码已过期，正在更新…"
                        delay(1000)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                loginChallenge = null
                loginPhase = LoginPhase.FAILED
                loginError = loginErrorMessage(e)
                loginStatus = null
            }
        }
    }

    fun startLogin(accountKey: String?, username: String, password: String, savePassword: Boolean) {
        if (blockAccountChange()) return
        if (isLoginActive) {
            toast("登录正在进行中，请稍候。")
            return
        }
        val target = accounts.firstOrNull { it.key == accountKey }
        if (accountKey != null && target == null) {
            toast("账号不存在")
            return
        }
        val uname = username.trim()
        if (uname.isBlank() || password.isBlank()) {
            toast("请输入账号和密码")
            return
        }
        dismissLogin()
        loginStatus = "正在验证账号和密码…"
        loginPhase = LoginPhase.STARTING
        loginJob = scope.launch {
            try {
                syncTime()
                val begin = SteamApi.beginAuthSession(uname, password)
                if (target != null) verifyLoginAccount(target, uname, begin.steamId)
                check(begin.steamId > 0L) { "未能识别 Steam 账号" }
                val types = begin.allowedConfirmations.map { it.type }.toSet()
                val verification = LoginVerification(types)
                if (SteamApi.GUARD_DEVICE_CODE in types && target?.hasGuard == true) {
                    loginPhase = LoginPhase.VERIFYING
                    loginStatus = "正在提交手机令牌验证码…"
                    val code = runCatching {
                        SteamCrypto.generateAuthCode(target.sharedSecret, now())
                    }.getOrNull() ?: throw SteamApi.SteamApiException(2, "手机令牌密钥无效，无法生成验证码。")
                    SteamApi.submitSteamGuardCode(
                        begin.clientId,
                        begin.steamId,
                        code,
                        SteamApi.GUARD_DEVICE_CODE
                    )
                } else if (verification.remoteApproval || verification.codeTypes.isNotEmpty()) {
                    loginClientId = begin.clientId
                    loginSteamId = begin.steamId
                    loginVerification = verification
                    loginPhase = LoginPhase.VERIFYING
                    loginStatus = null
                    // 只有纯验证码流程需要等待输入；有远端批准时始终保留同一条轮询。
                    if (!verification.remoteApproval) {
                        val gate = CompletableDeferred<Unit>()
                        codeGate = gate
                        gate.await()
                        codeGate = null
                    }
                }
                if (loginVerification == null) {
                    loginPhase = LoginPhase.POLLING
                    loginStatus = "正在等待 Steam 响应…"
                }
                val updated = pollForLogin(
                    clientIdInit = begin.clientId,
                    steamId = begin.steamId,
                    requestId = begin.requestId,
                    intervalSeconds = begin.intervalSeconds,
                    target = target,
                    username = uname,
                    password = password,
                    savePassword = savePassword,
                    interactive = true
                )
                completeLogin(updated)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                clearLoginVerification()
                loginPhase = LoginPhase.FAILED
                loginError = loginErrorMessage(e)
                loginStatus = null
            }
        }
    }

    internal fun submitLoginEmailCode(verification: LoginVerification, codeType: Int, code: String) {
        if (verification !== loginVerification || verification.submitting ||
            codeType !in verification.codeTypes || code.length != 5
        ) return
        verification.submitting = true
        verification.codeError = null
        loginCodeJob = scope.launch {
            try {
                SteamApi.submitSteamGuardCode(loginClientId, loginSteamId, code.uppercase(), codeType)
                if (verification !== loginVerification) return@launch
                loginVerification = null
                loginPhase = LoginPhase.POLLING
                loginStatus = "正在等待 Steam 响应…"
                codeGate?.complete(Unit)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (verification === loginVerification) {
                    verification.codeError = loginErrorMessage(e)
                    verification.submitting = false
                }
            }
        }
    }

    private fun clearLoginVerification() {
        loginVerification = null
        loginCodeJob?.cancel()
        loginCodeJob = null
        codeGate?.cancel()
        codeGate = null
        loginClientId = 0L
        loginSteamId = 0L
    }

    /** 关闭登录界面时调用：取消进行中的登录并清空状态。 */
    fun dismissLogin() {
        loginJob?.cancel()
        loginJob = null
        clearLoginVerification()
        loginPhase = LoginPhase.IDLE
        loginChallenge = null
        loginStatus = null
        loginError = null
    }

    // ---- 批准其他设备登录 ----

    suspend fun loadPendingLogins(silent: Boolean = false) {
        val acc = currentAccount ?: return
        if (!acc.hasGuard) return
        val key = acc.key
        val generation = confirmationGeneration
        if (pendingLoadingKey == key) return
        if (acc.accessToken.isBlank() && acc.refreshToken.isBlank() && passwordFor(acc) == null) {
            pendingLogins = emptyList()
            pendingError = null
            sessionStatus = SessionStatus.EXPIRED
            sessionMessage = "尚未登录 Steam，点击输入密码登录。"
            return
        }
        pendingLoadingKey = key
        try {
            if (!silent) pendingError = null
            val list = withSession(hint = "读取待批准登录", expectedKey = key) { acc1 ->
                SteamApi.fetchPendingLogins(acc1.accessToken)
            }
            if (!currentConfirmationAccount(key, generation)) return
            pendingLogins = list
            pendingError = null
            sessionStatus = SessionStatus.VALID
            sessionMessage = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!currentConfirmationAccount(key, generation)) return
            val msg = friendly(e)
            pendingError = msg
            if (e is SteamApi.SessionExpiredException) {
                sessionStatus = SessionStatus.EXPIRED
                sessionMessage = msg
            } else if (e is IOException) {
                sessionMessage = msg
            }
            if (!silent) toast(msg)
        } finally {
            if (pendingLoadingKey == key && currentConfirmationAccount(key, generation)) pendingLoadingKey = null
        }
    }

    suspend fun respondToPendingLogin(pending: PendingLogin, approve: Boolean, rememberPassword: Boolean) {
        if (currentAccount?.hasGuard != true) return
        if (pending.clientId in pendingActionIds) return
        val key = currentAccount?.key ?: return
        pendingActionIds = pendingActionIds + pending.clientId
        try {
            withSession(hint = "处理登录请求", expectedKey = key) { acc ->
                SteamApi.respondToPendingLogin(
                    account = acc,
                    pending = pending,
                    approve = approve,
                    rememberPassword = rememberPassword,
                    accessToken = acc.accessToken
                )
            }
            if (currentAccount?.key != key) return
            pendingLogins = pendingLogins.filterNot { it.clientId == pending.clientId }
            toast(if (approve) "已批准该设备登录" else "已拒绝该设备登录")
            loadPendingLogins(silent = true)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (currentAccount?.key != key) return
            val msg = friendly(e)
            pendingError = msg
            toast(msg)
            if (e is SteamApi.SessionExpiredException) {
                sessionStatus = SessionStatus.EXPIRED
                sessionMessage = msg
            }
        } finally {
            pendingActionIds = pendingActionIds - pending.clientId
        }
    }

    /** 扫码登录时尽力获取设备信息，失败不影响后续批准或拒绝。 */
    suspend fun fetchLoginSessionInfo(clientId: Long): PendingLogin? {
        val key = currentAccount?.key ?: return null
        return try {
            withSession(hint = "获取登录设备信息", expectedKey = key) { acc ->
                SteamApi.sessionInfo(acc.accessToken, clientId)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    suspend fun fetchOrderBook(appId: Int, marketHashName: String): MarketOrderBook {
        val key = currentAccount?.key ?: throw IllegalStateException("请先导入 maFile。")
        return withSession(hint = "读取市场行情", expectedKey = key) { acc ->
            SteamApi.fetchOrderBook(appId, marketHashName, acc)
        }
    }

    suspend fun searchMarket(query: String): List<MarketSearchResult> {
        val key = currentAccount?.key ?: throw IllegalStateException("请先导入 maFile。")
        return withSession(hint = "搜索市场", expectedKey = key) { acc ->
            SteamApi.searchMarket(query, acc)
        }
    }

    private val marketVariantCache = mutableMapOf<String, List<MarketSearchResult>>()

    /**
     * 查询同一物品可切换的品质（CS2 磨损/StatTrak/纪念品；Dota2/TF2 等按品质前缀分组）。
     * 只有存在多个变体时才返回非空列表；结果按基础物品名缓存。
     */
    suspend fun fetchMarketVariants(item: InventoryItem): List<MarketSearchResult> {
        val base = MarketParser.variantBaseName(item.appId, item.marketHashName)
        if (base.isBlank()) return emptyList()
        val cacheKey = "${item.appId}:${base.lowercase()}"
        marketVariantCache[cacheKey]?.let { return it }
        val account = currentAccount ?: return emptyList()
        val variants = withSession(hint = "查询物品品质", expectedKey = account.key) { acc ->
            val buckets = if (item.appId == 730) {
                runCatching {
                    SteamApi.fetchMarketBuckets(item.appId, item.marketHashName, item, acc)
                }.getOrNull().orEmpty()
            } else {
                emptyList()
            }
            if (buckets.size > 1) {
                buckets
            } else {
                val results = runCatching {
                    SteamApi.searchMarket(base, acc, count = 100)
                }.getOrNull().orEmpty()
                MarketParser.buildSearchVariants(results, item)
            }
        }
        if (variants.isNotEmpty()) marketVariantCache[cacheKey] = variants
        return variants
    }

    suspend fun fetchPriceHistory(appId: Int, marketHashName: String): MarketPriceHistory {
        val key = currentAccount?.key ?: throw IllegalStateException("请先导入 maFile。")
        return withSession(hint = "读取价格历史", expectedKey = key) { acc ->
            SteamApi.fetchPriceHistory(appId, marketHashName, acc)
        }
    }

    suspend fun fetchFeeStructure(appId: Int, currencyId: Int): MarketFeeStructure {
        val key = currentAccount?.key ?: throw IllegalStateException("请先导入 maFile。")
        return withSession(hint = "读取市场手续费", expectedKey = key) { acc ->
            SteamApi.fetchFeeStructure(appId, currencyId, acc)
        }
    }

    /** 处理二维码中的登录请求，返回 null 表示成功，否则返回错误提示。 */
    suspend fun approveLogin(
        version: Int,
        clientId: Long,
        approve: Boolean,
        rememberPassword: Boolean
    ): String? {
        val key = currentAccount?.key ?: return "请先导入 maFile。"
        if (currentAccount?.hasGuard != true) return "请先导入手机令牌。"
        return try {
            withSession(hint = "处理登录请求", expectedKey = key) { acc ->
                SteamApi.approveLogin(
                    account = acc,
                    version = version,
                    clientId = clientId,
                    approve = approve,
                    rememberPassword = rememberPassword,
                    accessToken = acc.accessToken
                )
            }
            if (currentAccount?.key != key) return "账号已切换"
            pendingLogins = pendingLogins.filterNot { it.clientId == clientId }
            sessionStatus = SessionStatus.VALID
            sessionMessage = null
            toast(if (approve) "已批准该设备登录" else "已拒绝该设备登录")
            loadPendingLogins(silent = true)
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val msg = friendly(e)
            if (currentAccount?.key == key && e is SteamApi.SessionExpiredException) {
                sessionStatus = SessionStatus.EXPIRED
                sessionMessage = msg
            }
            msg
        }
    }

    private fun friendly(e: Exception): String = when (e) {
        is SteamApi.SessionExpiredException -> e.message ?: "Session 已失效"
        is SteamApi.SteamApiException -> e.message ?: "Steam 返回错误"
        is IOException -> "无法连接 Steam，请检查网络后重试。"
        else -> e.message ?: "操作失败"
    }
}
