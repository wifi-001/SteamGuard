package com.dsh.steamguard

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.PersistableBundle
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CardGiftcard
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

private sealed interface LoadState<out T> {
    data object Loading : LoadState<Nothing>
    data class Ready<T>(val value: T) : LoadState<T>
    data class Failed(val message: String) : LoadState<Nothing>
}

private data class AccountExtras(
    val joinTime: LoadState<Long> = LoadState.Loading,
    val wallet: LoadState<WalletInfo> = LoadState.Loading,
    val tradeUrl: LoadState<String?> = LoadState.Loading,
    val apiKey: LoadState<ApiKeyLookup> = LoadState.Loading
)

private suspend fun <T> loadState(block: suspend () -> T): LoadState<T> {
    return try {
        LoadState.Ready(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: SteamApi.SessionExpiredException) {
        throw e
    } catch (e: Exception) {
        LoadState.Failed(e.message ?: "读取失败")
    }
}

private object AccountInfoCache {
    private val joinTimes = mutableMapOf<String, Long>()
    private val tradeUrls = mutableMapOf<String, String?>()
    private val apiKeys = mutableMapOf<String, ApiKeyLookup>()
    private val wallets = mutableMapOf<String, WalletInfo>()
    private var loaded = false

    fun ensureLoaded(store: GuardStore) {
        if (loaded) return
        loaded = true
        val raw = store.loadAccountInfoCache() ?: return
        runCatching {
            val accounts = JSONObject(raw).optJSONObject("accounts") ?: return
            val keys = accounts.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val obj = accounts.optJSONObject(key) ?: continue
                val join = obj.optLong("joinTime", 0L)
                if (join > 0L) joinTimes[key] = join
                if (obj.optBoolean("tradeKnown", false)) {
                    tradeUrls[key] = if (obj.has("tradeUrl") && !obj.isNull("tradeUrl")) {
                        obj.optString("tradeUrl").takeIf { it.isNotBlank() }
                    } else {
                        null
                    }
                }
                if (obj.optBoolean("apiKeyKnown", false)) {
                    apiKeys[key] = if (obj.optBoolean("apiKeyFound", false)) {
                        ApiKeyLookup.Found(obj.optString("apiKey"))
                    } else {
                        ApiKeyLookup.NotFound(obj.optString("apiKeyReason").ifBlank { "未获取到" })
                    }
                }
                if (obj.optBoolean("walletKnown", false)) {
                    val currencyId = obj.optInt("walletCurrency", 0)
                    if (currencyId > 0) {
                        wallets[key] = WalletInfo(
                            balanceCents = obj.optLong("walletBalance", 0L),
                            currencyId = currencyId,
                            delayedCents = obj.optLong("walletDelayed", 0L)
                        )
                    }
                }
            }
        }
    }

    fun extrasFor(key: String): AccountExtras {
        return AccountExtras(
            joinTime = joinTimes[key]?.let { LoadState.Ready(it) } ?: LoadState.Loading,
            wallet = wallets[key]?.let { LoadState.Ready(it) } ?: LoadState.Loading,
            tradeUrl = if (tradeUrls.containsKey(key)) {
                LoadState.Ready(tradeUrls[key])
            } else {
                LoadState.Loading
            },
            apiKey = apiKeys[key]?.let { LoadState.Ready(it) } ?: LoadState.Loading
        )
    }

    fun hasJoinTime(key: String) = joinTimes.containsKey(key)
    fun hasTradeUrl(key: String) = tradeUrls.containsKey(key)
    fun hasApiKey(key: String) = apiKeys.containsKey(key)
    fun apiKey(key: String) = apiKeys[key]
    fun putJoinTime(key: String, value: Long) { joinTimes[key] = value }
    fun putTradeUrl(key: String, value: String?) { tradeUrls[key] = value }
    fun putApiKey(key: String, value: ApiKeyLookup) { apiKeys[key] = value }
    fun putWallet(key: String, value: WalletInfo) { wallets[key] = value }
    fun toJson(): String {
        val accounts = JSONObject()
        val keys = LinkedHashSet<String>().apply {
            addAll(joinTimes.keys)
            addAll(tradeUrls.keys)
            addAll(apiKeys.keys)
            addAll(wallets.keys)
        }
        for (key in keys) {
            val obj = JSONObject()
            joinTimes[key]?.let { obj.put("joinTime", it) }
            if (tradeUrls.containsKey(key)) {
                obj.put("tradeKnown", true)
                tradeUrls[key]?.let { obj.put("tradeUrl", it) }
            }
            apiKeys[key]?.let { lookup ->
                obj.put("apiKeyKnown", true)
                when (lookup) {
                    is ApiKeyLookup.Found -> {
                        obj.put("apiKeyFound", true)
                        obj.put("apiKey", lookup.key)
                    }
                    is ApiKeyLookup.NotFound -> {
                        obj.put("apiKeyFound", false)
                        obj.put("apiKeyReason", lookup.reason)
                    }
                }
            }
            wallets[key]?.let { wallet ->
                obj.put("walletKnown", true)
                obj.put("walletBalance", wallet.balanceCents)
                obj.put("walletCurrency", wallet.currencyId)
                obj.put("walletDelayed", wallet.delayedCents)
            }
            accounts.put(key, obj)
        }
        return JSONObject().put("accounts", accounts).toString()
    }
}

private suspend fun <T> GuardStore.loadAccountState(
    key: String,
    hint: String,
    block: suspend (Account) -> T
): LoadState<T> {
    return try {
        withSession(hint = hint, expectedKey = key) { acc -> loadState { block(acc) } }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        LoadState.Failed(e.message ?: "读取失败")
    }
}

private suspend fun persistAccountInfo(store: GuardStore) {
    withContext(Dispatchers.IO) {
        runCatching { store.saveAccountInfoCache(AccountInfoCache.toJson()) }
    }
}

private enum class MaFileAction(val label: String) { COPY("拷贝"), EXPORT("导出") }

@Composable
fun AccountToolsSection(
    store: GuardStore,
    account: Account,
    loggedIn: Boolean,
    onOpenDevices: () -> Unit,
    onLogin: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptic = rememberLightHaptic()
    val clipboard = remember(context) {
        context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    }
    var walletReloadKey by remember(account.key) { mutableIntStateOf(0) }
    var showRedeem by remember(account.key, loggedIn) { mutableStateOf(false) }
    var pendingCopy by remember(account.key, account.hasGuard) { mutableStateOf(false) }
    var checking by remember(account.key, account.hasGuard) { mutableStateOf<MaFileAction?>(null) }
    var checkFailed by remember(account.key, account.hasGuard) { mutableStateOf<MaFileAction?>(null) }
    // 只在文件选择器打开期间保留核验结果，不把密钥写入可恢复的界面状态。
    var pendingExport by remember(account.key, account.hasGuard) { mutableStateOf<String?>(null) }

    val copyToClipboard: (String, String) -> Unit = { text, label ->
        val clip = ClipData.newPlainText(label, text)
        if (label == "maFile" || label == "API Key" || label == "交易 URL") {
            clip.description.extras = PersistableBundle().apply {
                putBoolean("android.content.extra.IS_SENSITIVE", true)
            }
        }
        clipboard.setPrimaryClip(clip)
        store.toast("$label 已复制")
    }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri: Uri? ->
        val raw = pendingExport
        pendingExport = null
        if (uri != null) {
            if (raw == null || store.currentAccount?.let { it.key == account.key && it.hasGuard } != true) {
                store.toast("导出已中断，请重新导出")
                return@rememberLauncherForActivityResult
            }
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri)?.use { out ->
                            out.write(raw.toByteArray(Charsets.UTF_8))
                        } ?: error("无法写入文件")
                    }.isSuccess
                }
                store.toast(if (ok) "maFile 已导出" else "导出失败")
            }
        }
    }

    fun deliver(action: MaFileAction, raw: String) {
        if (store.currentAccount?.let { it.key == account.key && it.hasGuard } != true) return
        try {
            when (action) {
                MaFileAction.COPY -> copyToClipboard(raw, "maFile")
                MaFileAction.EXPORT -> {
                    val safeName = account.accountName
                        .replace(Regex("""[\\/:*?"<>|\s]+"""), "_")
                        .ifBlank { "steam" }
                    val fileName = "$safeName.mafile"
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        scope.launch {
                            val ok = withContext(Dispatchers.IO) {
                                runCatching { saveMaFileToDownloads(context, fileName, raw) }.isSuccess
                            }
                            store.toast(if (ok) "maFile 已导出到 Download 文件夹" else "导出失败")
                        }
                    } else {
                        // Android 10 以下没有免权限的 Download 写入接口，回退到系统文件选择器。
                        pendingExport = raw
                        exportLauncher.launch(fileName)
                    }
                }
            }
        } catch (e: Exception) {
            pendingExport = null
            store.toast("${action.label}失败")
        }
    }

    fun checkAndDeliver(action: MaFileAction) {
        if (!account.hasGuard || checking != null || pendingExport != null) return
        checking = action
        scope.launch {
            try {
                val raw = store.checkedExportRaw(account)
                deliver(action, raw)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (store.currentAccount?.key == account.key) checkFailed = action
            } finally {
                checking = null
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (loggedIn) {
            AccountInfoCard(store, account, walletReloadKey, { walletReloadKey++ }, copyToClipboard)
        }
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = SgColors.Surface,
            border = BorderStroke(1.dp, SgColors.OutlineSoft),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(horizontal = 18.dp, vertical = 12.dp)) {
                Text(
                    "工具箱",
                    style = MaterialTheme.typography.titleSmall,
                    color = SgColors.TextSecondary
                )
                Spacer(Modifier.height(4.dp))
                if (account.hasGuard) {
                    val enabled = checking == null && pendingExport == null
                    ToolRow(
                        icon = Icons.Rounded.ContentCopy,
                        title = if (checking == MaFileAction.COPY) "正在检查登录会话…" else "拷贝 maFile",
                        enabled = enabled,
                        onClick = { haptic(); pendingCopy = true }
                    )
                    ToolRow(
                        icon = Icons.Rounded.FileDownload,
                        title = if (checking == MaFileAction.EXPORT) "正在检查登录会话…" else "导出 maFile",
                        enabled = enabled,
                        onClick = { haptic(); checkAndDeliver(MaFileAction.EXPORT) }
                    )
                }
                if (loggedIn) {
                    if (account.hasGuard) HorizontalDivider(color = SgColors.OutlineSoft)
                    ToolRow(
                        icon = Icons.Rounded.Devices,
                        title = "登录设备管理",
                        onClick = { haptic(); onOpenDevices() }
                    )
                    ToolRow(
                        icon = Icons.Rounded.CardGiftcard,
                        title = "兑换密钥",
                        onClick = { haptic(); showRedeem = true }
                    )
                }
            }
        }
    }

    if (pendingCopy) {
        AlertDialog(
            onDismissRequest = { pendingCopy = false },
            containerColor = SgColors.SurfaceHigh,
            title = { Text("拷贝 maFile？") },
            text = { Text("maFile 包含令牌密钥和登录会话，请不要发给无关的人。") },
            confirmButton = {
                TextButton(onClick = {
                    haptic()
                    pendingCopy = false
                    checkAndDeliver(MaFileAction.COPY)
                }) { Text("拷贝", color = SgColors.Primary) }
            },
            dismissButton = {
                TextButton(onClick = { pendingCopy = false }) { Text("取消") }
            }
        )
    }
    checkFailed?.let { action ->
        AlertDialog(
            onDismissRequest = { checkFailed = null },
            containerColor = SgColors.SurfaceHigh,
            title = { Text("无法验证 Steam 登录会话") },
            text = {
                Text("可重新登录后再${action.label}完整 maFile，或仅${action.label}令牌，不包含登录会话。令牌密钥仍需妥善保管。")
            },
            confirmButton = {
                TextButton(onClick = {
                    haptic()
                    checkFailed = null
                    onLogin()
                }) { Text("重新登录") }
            },
            dismissButton = {
                TextButton(onClick = {
                    checkFailed = null
                    val latest = store.currentAccount?.takeIf { it.key == account.key && it.hasGuard }
                        ?: return@TextButton
                    haptic()
                    val raw = try {
                        latest.tokenOnlyRaw()
                    } catch (e: Exception) {
                        store.toast("无法生成不含登录会话的 maFile")
                        return@TextButton
                    }
                    deliver(action, raw)
                }) { Text("仅${action.label}令牌") }
                TextButton(onClick = { checkFailed = null }) { Text("取消") }
            }
        )
    }
    if (showRedeem && loggedIn) {
        RedeemDialog(
            store = store,
            account = account,
            onDismiss = { showRedeem = false },
            onSuccess = { walletReloadKey++ }
        )
    }
}

@Composable
private fun AccountInfoCard(
    store: GuardStore,
    account: Account,
    walletReloadKey: Int,
    onRefreshWallet: () -> Unit,
    copyToClipboard: (String, String) -> Unit
) {
    val haptic = rememberLightHaptic()
    var extras by remember(account.key) {
        AccountInfoCache.ensureLoaded(store)
        mutableStateOf(AccountInfoCache.extrasFor(account.key))
    }
    var showTradeUrl by remember(account.key) { mutableStateOf(false) }
    var showApiKey by remember(account.key) { mutableStateOf(false) }
    val tradeUrlScroll = rememberScrollState()
    val apiKeyScroll = rememberScrollState()
    val friendCode = remember(account.steamId) { steamFriendCode(account.steamId) }

    // 只比较本账号成功读到的余额；刷新中的占位和错误不覆盖上次金额。
    val balanceCents = (extras.wallet as? LoadState.Ready)?.value?.balanceCents
    var lastBalance by remember(account.key) { mutableStateOf<Long?>(null) }
    val balancePulse = remember(account.key) { Animatable(0f) }
    LaunchedEffect(account.key, balanceCents) {
        balancePulse.snapTo(0f)
        val current = balanceCents ?: return@LaunchedEffect
        val previous = lastBalance
        lastBalance = current
        if (previous != null && previous != current) {
            balancePulse.snapTo(1f)
            // 先保持高亮一段时间，再缓慢淡回原色，避免余额变化一闪而过。
            balancePulse.animateTo(
                0f,
                keyframes {
                    durationMillis = 3200
                    1f at 2200
                }
            )
        }
    }

    LaunchedEffect(account.key) {
        val key = account.key
        launch {
            val hadCache = AccountInfoCache.hasApiKey(key)
            val apiKeyState = store.loadAccountState(key, "读取 API Key") { acc ->
                SteamApi.fetchApiKey(acc)
            }
            when (apiKeyState) {
                is LoadState.Ready -> {
                    AccountInfoCache.putApiKey(key, apiKeyState.value)
                    persistAccountInfo(store)
                    if (store.currentAccount?.key == key) {
                        extras = extras.copy(apiKey = apiKeyState)
                    }
                }
                is LoadState.Failed -> {
                    if (!hadCache && store.currentAccount?.key == key) {
                        extras = extras.copy(apiKey = apiKeyState)
                    }
                }
                LoadState.Loading -> Unit
            }
            if (!AccountInfoCache.hasJoinTime(key)) {
                val found = AccountInfoCache.apiKey(key) as? ApiKeyLookup.Found
                val joinState = store.loadAccountState(key, "读取加入时间") { acc ->
                    SteamApi.fetchJoinTime(acc, found?.key)
                }
                val join = (joinState as? LoadState.Ready)?.value
                if (join != null && join > 0L) {
                    AccountInfoCache.putJoinTime(key, join)
                    persistAccountInfo(store)
                    if (store.currentAccount?.key == key) {
                        extras = extras.copy(joinTime = LoadState.Ready(join))
                    }
                } else if (!AccountInfoCache.hasJoinTime(key)) {
                    if (store.currentAccount?.key == key) {
                        val message = (joinState as? LoadState.Failed)?.message ?: "未获取到"
                        extras = extras.copy(joinTime = LoadState.Failed(message))
                    }
                }
            }
        }

        launch {
            val hadCache = AccountInfoCache.hasTradeUrl(key)
            val tradeState = store.loadAccountState(key, "读取交易 URL") { acc ->
                SteamApi.fetchTradeUrl(acc)
            }
            when (tradeState) {
                is LoadState.Ready -> {
                    AccountInfoCache.putTradeUrl(key, tradeState.value)
                    persistAccountInfo(store)
                    if (store.currentAccount?.key == key) {
                        extras = extras.copy(tradeUrl = tradeState)
                    }
                }
                is LoadState.Failed -> {
                    if (!hadCache && store.currentAccount?.key == key) {
                        extras = extras.copy(tradeUrl = tradeState)
                    }
                }
                LoadState.Loading -> Unit
            }
        }
    }

    LaunchedEffect(account.key, walletReloadKey) {
        val key = account.key
        if (store.currentAccount?.key != key) return@LaunchedEffect
        val hadCache = (extras.wallet as? LoadState.Ready)?.value != null
        val walletState = store.loadAccountState(key, "读取钱包余额") { acc ->
            SteamApi.fetchWalletInfo(acc)
        }
        when (walletState) {
            is LoadState.Ready -> {
                AccountInfoCache.putWallet(key, walletState.value)
                persistAccountInfo(store)
                if (store.currentAccount?.key == key) {
                    extras = extras.copy(wallet = walletState)
                }
            }
            is LoadState.Failed -> {
                if (!hadCache && store.currentAccount?.key == key) {
                    extras = extras.copy(wallet = walletState)
                }
            }
            LoadState.Loading -> Unit
        }
    }

    with(extras) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = SgColors.Surface,
            border = BorderStroke(1.dp, SgColors.OutlineSoft),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(horizontal = 18.dp, vertical = 14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "账号资料",
                        style = MaterialTheme.typography.titleSmall,
                        color = SgColors.TextSecondary
                    )
                    Spacer(Modifier.weight(1f))
                    IconButton(
                        onClick = {
                            haptic()
                            onRefreshWallet()
                        },
                        enabled = wallet !is LoadState.Loading,
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            Icons.Rounded.Sync,
                            contentDescription = "刷新钱包余额",
                            tint = if (wallet is LoadState.Loading) {
                                SgColors.TextSecondary
                            } else {
                                SgColors.Primary
                            },
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                InfoRow {
                    Text(
                        "Steam ID",
                        modifier = Modifier.width(78.dp),
                        style = MaterialTheme.typography.labelMedium,
                        color = SgColors.TextSecondary
                    )
                    Text(
                        account.steamId,
                        style = MaterialTheme.typography.bodyMedium,
                        color = SgColors.TextPrimary,
                        fontFamily = FontFamily.Monospace,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    CopyIconButton { copyToClipboard(account.steamId, "Steam ID") }
                }

                InfoRow {
                    Text(
                        "好友码",
                        modifier = Modifier.width(78.dp),
                        style = MaterialTheme.typography.labelMedium,
                        color = SgColors.TextSecondary
                    )
                    if (friendCode != null) {
                        Text(
                            friendCode,
                            style = MaterialTheme.typography.bodyMedium,
                            color = SgColors.TextPrimary,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        CopyIconButton { copyToClipboard(friendCode, "好友码") }
                    } else {
                        ValueText("—", dim = true)
                    }
                }

                InfoRow {
                    Text(
                        "加入 Steam",
                        modifier = Modifier.width(78.dp),
                        style = MaterialTheme.typography.labelMedium,
                        color = SgColors.TextSecondary
                    )
                    when (val state = joinTime) {
                        LoadState.Loading -> LoadingValue()
                        is LoadState.Failed -> ValueText(state.message, dim = true)
                        is LoadState.Ready -> ValueText(formatDateSeconds(state.value))
                    }
                }

                InfoRow {
                    Text(
                        "钱包余额",
                        modifier = Modifier.width(78.dp),
                        style = MaterialTheme.typography.labelMedium,
                        color = SgColors.TextSecondary
                    )
                    when (val state = wallet) {
                        LoadState.Loading -> LoadingValue()
                        is LoadState.Failed -> ValueText(state.message, dim = true)
                        is LoadState.Ready -> {
                            val info = state.value
                            val balance = MarketParser.formatMoney(info.balanceCents, info.currencyId)
                            val delayed = if (info.delayedCents > 0L) {
                                "（待结算 ${MarketParser.formatMoney(info.delayedCents, info.currencyId)}）"
                            } else {
                                ""
                            }
                            Text(
                                buildAnnotatedString {
                                    val color = lerp(SgColors.TextPrimary, SgColors.Primary, balancePulse.value)
                                    withStyle(SpanStyle(color = color)) { append(balance) }
                                    append(delayed)
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = SgColors.TextPrimary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                InfoRow {
                    Text(
                        "交易 URL",
                        modifier = Modifier.width(78.dp),
                        style = MaterialTheme.typography.labelMedium,
                        color = SgColors.TextSecondary
                    )
                    when (val state = tradeUrl) {
                        LoadState.Loading -> LoadingValue()
                        is LoadState.Failed -> ValueText(state.message, dim = true)
                        is LoadState.Ready -> {
                            val value = state.value
                            if (value.isNullOrBlank()) {
                                ValueText("未设置", dim = true)
                            } else {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        if (showTradeUrl) value else "••••••••••••••••",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = SgColors.TextPrimary,
                                        fontFamily = FontFamily.Monospace,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Clip,
                                        modifier = Modifier.weight(1f).horizontalScroll(tradeUrlScroll)
                                    )
                                    EyeIcon(
                                        visible = showTradeUrl,
                                        onClick = { showTradeUrl = !showTradeUrl }
                                    )
                                    CopyIconButton { copyToClipboard(value, "交易 URL") }
                                }
                            }
                        }
                    }
                }

                InfoRow {
                    Text(
                        "API Key",
                        modifier = Modifier.width(78.dp),
                        style = MaterialTheme.typography.labelMedium,
                        color = SgColors.TextSecondary
                    )
                    when (val state = apiKey) {
                        LoadState.Loading -> LoadingValue()
                        is LoadState.Failed -> ValueText(state.message, dim = true)
                        is LoadState.Ready -> when (val lookup = state.value) {
                            is ApiKeyLookup.NotFound -> ValueText(lookup.reason, dim = true)
                            is ApiKeyLookup.Found -> {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        if (showApiKey) lookup.key else "••••••••••••••••",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = SgColors.TextPrimary,
                                        fontFamily = FontFamily.Monospace,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Clip,
                                        modifier = Modifier.weight(1f).horizontalScroll(apiKeyScroll)
                                    )
                                    EyeIcon(
                                        visible = showApiKey,
                                        onClick = { showApiKey = !showApiKey }
                                    )
                                    CopyIconButton { copyToClipboard(lookup.key, "API Key") }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun InfoRow(content: @Composable RowScope.() -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content
    )
}

@Composable
private fun LoadingValue() {
    Row(verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(
            modifier = Modifier.size(14.dp),
            strokeWidth = 1.6.dp,
            color = SgColors.Primary
        )
        Spacer(Modifier.width(8.dp))
        Text("读取中", style = MaterialTheme.typography.bodySmall, color = SgColors.TextSecondary)
    }
}

@Composable
private fun ValueText(text: String, dim: Boolean = false) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = if (dim) SgColors.TextSecondary else SgColors.TextPrimary,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis
    )
}

@Composable
private fun EyeIcon(visible: Boolean, onClick: () -> Unit) {
    val haptic = rememberLightHaptic()
    IconButton(
        onClick = {
            haptic()
            onClick()
        },
        modifier = Modifier.size(32.dp)
    ) {
        Icon(
            if (visible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
            contentDescription = if (visible) "隐藏" else "显示",
            tint = SgColors.TextSecondary,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
private fun CopyIconButton(onClick: () -> Unit) {
    val haptic = rememberLightHaptic()
    IconButton(
        onClick = {
            haptic()
            onClick()
        },
        modifier = Modifier.size(32.dp)
    ) {
        Icon(
            Icons.Rounded.ContentCopy,
            contentDescription = "复制",
            tint = SgColors.TextSecondary,
            modifier = Modifier.size(16.dp)
        )
    }
}

@Composable
private fun ToolRow(
    icon: ImageVector,
    title: String,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val haptic = rememberLightHaptic()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled) {
                haptic()
                onClick()
            }
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = SgColors.Primary, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp))
        Text(title, style = MaterialTheme.typography.bodyLarge, color = SgColors.TextPrimary, modifier = Modifier.weight(1f))
        Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = SgColors.TextSecondary)
    }
}

@Composable
fun DeviceSessionsPage(store: GuardStore, account: Account, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptic = rememberLightHaptic()
    val listState = rememberLazyListState()
    var reloadKey by remember { mutableIntStateOf(0) }
    var state by remember(account.key) { mutableStateOf<SessionsState>(SessionsState.Loading) }
    var pendingRevoke by remember(account.key, account.hasGuard) { mutableStateOf<AuthSession?>(null) }
    var confirmAll by remember(account.key, account.hasGuard) { mutableStateOf(false) }
    var revoking by remember(account.key) { mutableStateOf(emptySet<String>()) }
    val busy = revoking.isNotEmpty()
    var exiting by remember(account.key) { mutableStateOf(emptySet<String>()) }
    val exitProgress = remember(account.key) { Animatable(0f) }
    val revoked = remember(account.key) { mutableSetOf<String>() }
    var verification by remember(account.key) { mutableStateOf<Job?>(null) }

    BackHandler { if (!busy) onDismiss() }

    suspend fun fetchSessions() = store.withSession(hint = "读取登录设备", expectedKey = account.key) { acc ->
        SteamApi.fetchAuthorizedSessions(acc)
    }

    LaunchedEffect(account.key, reloadKey) {
        verification?.cancel()
        revoked.clear()
        state = SessionsState.Loading
        state = try {
            SessionsState.Ready(fetchSessions())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            SessionsState.Failed(e.message ?: "读取失败")
        }
    }

    fun verifySilently(remaining: AuthSessionList, failed: Set<String>) {
        verification = scope.launch {
            val fresh = try {
                fetchSessions()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // 核对失败时保留已确认的本地结果，可手动刷新。
                return@launch
            }
            // 过滤已退出的设备；结果按最后活跃时间排序。
            val byId = fresh.sessions.filterNot { it.tokenId in revoked }.associateBy { it.tokenId }.toMutableMap()
            val updated = (remaining.sessions.mapNotNull { old ->
                byId.remove(old.tokenId) ?: old.takeIf { it.tokenId in failed }
            } + byId.values).sortedByDescending { it.lastActivityTime }
            state = SessionsState.Ready(fresh.copy(sessions = updated))
        }
    }

    fun revoke(target: AuthSession?, list: AuthSessionList) {
        if (revoking.isNotEmpty() || !account.hasGuard) return
        pendingRevoke = null
        confirmAll = false
        val targets = list.sessions.filter {
            it.tokenId != list.requestingTokenId && (target == null || it.tokenId == target.tokenId)
        }
        if (targets.isEmpty()) return
        verification?.cancel()
        revoking = targets.map { it.tokenId }.toSet()
        scope.launch {
            try {
                val succeeded = mutableSetOf<String>()
                var firstError: String? = null
                for (session in targets) {
                    try {
                        store.withSession(
                            hint = "退出登录设备", expectedKey = account.key, retryOnExpiry = false
                        ) { acc ->
                            check(acc.hasGuard) { "退出设备需要 Steam 令牌" }
                            SteamApi.revokeAuthSession(acc, session)
                        }
                        succeeded += session.tokenId
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        if (firstError == null) firstError = e.message ?: "操作失败"
                        if (e is SteamApi.SessionExpiredException || (e is SteamApi.SteamApiException && e.eresult == 84)) break
                    }
                }
                if (succeeded.isNotEmpty()) {
                    // 在页面作用域驱动动画，滚动使卡片离屏也能按时完成移除。
                    exitProgress.snapTo(0f)
                    exiting = succeeded
                    exitProgress.animateTo(1f, tween(220))
                    revoked += succeeded
                    val remaining = list.copy(sessions = list.sessions.filterNot { it.tokenId in succeeded })
                    state = SessionsState.Ready(remaining)
                    verifySilently(remaining, revoking - succeeded)
                }
                if (firstError != null) {
                    val message = if (target != null) "退出失败：$firstError" else "已退出 ${succeeded.size} 台，未全部退出：$firstError"
                    Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                }
            } finally {
                exiting = emptySet()
                revoking = emptySet()
            }
        }
    }

    Surface(modifier = Modifier.fillMaxSize(), color = SgColors.Background) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 6.dp, end = 8.dp, top = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { if (!busy) onDismiss() }, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回", tint = SgColors.TextPrimary)
                }
                Text(
                    "登录设备",
                    style = MaterialTheme.typography.titleLarge,
                    color = SgColors.TextPrimary,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f).padding(start = 4.dp)
                )
                IconButton(
                    onClick = {
                        haptic()
                        if (!busy) reloadKey++
                    },
                    enabled = !busy,
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "刷新", tint = SgColors.TextSecondary)
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 2.dp).heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val list = (state as? SessionsState.Ready)?.list
                Text(
                    list?.let { "${it.sessions.size} 台设备" } ?: "",
                    style = MaterialTheme.typography.bodyMedium,
                    color = SgColors.TextSecondary,
                    modifier = Modifier.weight(1f)
                )
                if (!account.hasGuard) {
                    Text("退出设备需要 Steam 令牌", color = SgColors.TextSecondary, style = MaterialTheme.typography.bodySmall)
                } else if (list != null) {
                    val targets = list.sessions.filter { it.tokenId != list.requestingTokenId }
                    if (targets.isNotEmpty()) {
                        TextButton(onClick = { haptic(); confirmAll = true }, enabled = !busy) {
                            Text("全部退出", color = SgColors.Danger)
                        }
                    }
                }
            }
            when (val current = state) {
                SessionsState.Loading -> {
                    Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = SgColors.Primary)
                    }
                }
                is SessionsState.Failed -> {
                    Column(
                        modifier = Modifier.fillMaxWidth().weight(1f).padding(vertical = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text(current.message, color = SgColors.TextSecondary, style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.height(12.dp))
                        OutlinedButton(onClick = { haptic(); reloadKey++ }) { Text("重试") }
                    }
                }
                is SessionsState.Ready -> {
                    if (current.list.sessions.isEmpty()) {
                        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                            Text("没有登录设备", color = SgColors.TextSecondary)
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxWidth().weight(1f),
                            state = listState,
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp)
                        ) {
                            items(current.list.sessions, key = { it.tokenId }) { session ->
                                val leaving = session.tokenId in exiting
                                val motion = if (leaving) {
                                    Modifier.clipToBounds().layout { measurable, constraints ->
                                        val card = measurable.measure(constraints)
                                        val height = (card.height * (1f - exitProgress.value)).roundToInt()
                                        layout(card.width, height) { card.place(0, 0) }
                                    }.graphicsLayer {
                                        translationX = -size.width * exitProgress.value
                                        alpha = 1f - exitProgress.value
                                    }
                                } else Modifier
                                DeviceSessionCard(
                                    session = session,
                                    isCurrent = session.tokenId == current.list.requestingTokenId,
                                    modifier = motion.padding(bottom = 8.dp),
                                    canRevoke = account.hasGuard && !busy,
                                    revoking = session.tokenId in revoking,
                                    onRevoke = { pendingRevoke = session }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    pendingRevoke?.let { session ->
        AlertDialog(
            onDismissRequest = { if (!busy) pendingRevoke = null },
            containerColor = SgColors.SurfaceHigh,
            title = { Text("退出该设备？") },
            text = { Text("“${session.description.ifBlank { "未知设备" }}”将被退出登录。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        haptic()
                        val list = (state as? SessionsState.Ready)?.list ?: return@TextButton
                        revoke(session, list)
                    },
                    enabled = !busy
                ) { Text("退出", color = SgColors.Danger) }
            },
            dismissButton = {
                TextButton(onClick = { pendingRevoke = null }, enabled = !busy) { Text("取消") }
            }
        )
    }
    if (confirmAll) {
        val list = (state as? SessionsState.Ready)?.list
        val count = list?.sessions?.count { it.tokenId != list.requestingTokenId } ?: 0
        AlertDialog(
            onDismissRequest = { if (!busy) confirmAll = false },
            containerColor = SgColors.SurfaceHigh,
            title = { Text("全部退出登录？") },
            text = { Text("将退出除本机外的 $count 台设备，登录令牌会立即失效。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        haptic()
                        if (list != null) revoke(null, list)
                    },
                    enabled = !busy
                ) { Text("全部退出", color = SgColors.Danger) }
            },
            dismissButton = {
                TextButton(onClick = { confirmAll = false }, enabled = !busy) { Text("取消") }
            }
        )
    }
}

@Composable
private fun DeviceSessionCard(
    session: AuthSession,
    isCurrent: Boolean,
    modifier: Modifier,
    canRevoke: Boolean,
    revoking: Boolean,
    onRevoke: () -> Unit
) {
    val haptic = rememberLightHaptic()
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = SgColors.Surface,
        border = BorderStroke(1.dp, SgColors.OutlineSoft),
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                devicePlatformIcon(session.platformType),
                contentDescription = platformLabel(session.platformType),
                tint = if (isCurrent) SgColors.Primary else SgColors.TextSecondary,
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        session.description.ifBlank { "未知设备" },
                        style = MaterialTheme.typography.titleSmall,
                        color = SgColors.TextPrimary,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (isCurrent) {
                        Spacer(Modifier.width(6.dp))
                        SessionTag("本机", SgColors.Primary)
                    }
                    if (!session.loggedIn) {
                        Spacer(Modifier.width(6.dp))
                        SessionTag("已退出", SgColors.TextSecondary)
                    }
                }
                Spacer(Modifier.height(3.dp))
                val lastActive = session.lastActivityTime.takeIf { it > 0L }
                val details = buildList {
                    add(platformLabel(session.platformType))
                    session.locationLabel.takeIf { it.isNotBlank() }?.let { add(it) }
                    lastActive?.let { add(formatActiveRelative(it)) }
                }
                Text(
                    details.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = SgColors.TextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (!isCurrent) {
                Spacer(Modifier.width(8.dp))
                IconButton(
                    onClick = {
                        haptic()
                        onRevoke()
                    },
                    enabled = canRevoke,
                    modifier = Modifier.size(36.dp)
                ) {
                    if (revoking) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = SgColors.Primary)
                    } else {
                        Icon(
                            Icons.AutoMirrored.Rounded.Logout,
                            contentDescription = "退出该设备",
                            tint = if (canRevoke) SgColors.Danger else SgColors.TextSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SessionTag(text: String, color: Color) {
    Surface(
        shape = RoundedCornerShape(5.dp),
        color = color.copy(alpha = 0.16f)
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelSmall,
            color = color,
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
        )
    }
}

private fun devicePlatformIcon(type: Int): ImageVector = when (type) {
    1 -> Icons.Rounded.Computer
    2 -> Icons.Rounded.Public
    3 -> Icons.Rounded.Smartphone
    else -> Icons.Rounded.Devices
}

private fun formatActiveRelative(seconds: Long): String {
    val diff = (System.currentTimeMillis() / 1000L - seconds).coerceAtLeast(0L)
    return when {
        diff < 60 -> "刚刚活跃"
        diff < 3600 -> "${diff / 60} 分钟前活跃"
        diff < 86400 -> "${diff / 3600} 小时前活跃"
        diff < 86400 * 30 -> "${diff / 86400} 天前活跃"
        diff < 86400 * 365 -> "${diff / (86400 * 30)} 个月前活跃"
        else -> "${diff / (86400 * 365)} 年前活跃"
    }
}

private sealed interface SessionsState {
    data object Loading : SessionsState
    data class Ready(val list: AuthSessionList) : SessionsState
    data class Failed(val message: String) : SessionsState
}

@Composable
private fun RedeemDialog(
    store: GuardStore,
    account: Account,
    onDismiss: () -> Unit,
    onSuccess: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val haptic = rememberLightHaptic()
    var mode by rememberSaveable { mutableIntStateOf(0) }
    var input by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var success by remember { mutableStateOf(false) }
    var pendingConfirm by remember { mutableStateOf(false) }

    fun execute() {
        if (busy || input.isBlank()) return
        val key = input.trim()
        val product = mode == 0
        busy = true
        message = null
        pendingConfirm = false
        scope.launch {
            try {
                val outcome = store.withSession(
                    hint = if (product) "兑换产品密钥" else "兑换钱包充值码",
                    expectedKey = account.key
                ) { acc ->
                    if (product) {
                        SteamApi.redeemProductKey(acc, key)
                    } else {
                        SteamApi.redeemWalletCode(acc, key)
                    }
                }
                success = outcome.ok
                message = outcome.message
                if (outcome.ok) {
                    input = ""
                    onSuccess()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                success = false
                message = e.message ?: "兑换失败"
            } finally {
                busy = false
            }
        }
    }

    Dialog(
        onDismissRequest = { if (!busy) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier.fillMaxSize().padding(20.dp).imePadding(),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = SgColors.Surface,
                border = BorderStroke(1.dp, SgColors.OutlineSoft),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(20.dp)) {
                    Text(
                        "兑换密钥",
                        style = MaterialTheme.typography.titleLarge,
                        color = SgColors.TextPrimary
                    )
                    Spacer(Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        RedeemModeChip(
                            text = "游戏密钥",
                            selected = mode == 0,
                            modifier = Modifier.weight(1f)
                        ) { if (!busy) { mode = 0; message = null } }
                        RedeemModeChip(
                            text = "钱包充值码",
                            selected = mode == 1,
                            modifier = Modifier.weight(1f)
                        ) { if (!busy) { mode = 1; message = null } }
                    }
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = input,
                        onValueChange = { if (!busy) input = it },
                        singleLine = true,
                        enabled = !busy,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    message?.let { text ->
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (success) SgColors.Success else SgColors.Danger
                        )
                    }
                    Spacer(Modifier.height(16.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(onClick = onDismiss, enabled = !busy) { Text("关闭") }
                        Spacer(Modifier.width(8.dp))
                        Button(
                            onClick = { haptic(); pendingConfirm = true },
                            enabled = !busy && input.isNotBlank(),
                            shape = RoundedCornerShape(12.dp)
                        ) { Text("兑换") }
                    }
                }
            }
        }
    }

    if (pendingConfirm) {
        AlertDialog(
            onDismissRequest = { if (!busy) pendingConfirm = false },
            containerColor = SgColors.SurfaceHigh,
            title = { Text("确认兑换？") },
            text = { Text("兑换后无法撤销，请确认密钥无误。") },
            confirmButton = {
                TextButton(onClick = { if (!busy) { haptic(); execute() } }, enabled = !busy) { Text("兑换", color = SgColors.Primary) }
            },
            dismissButton = {
                TextButton(onClick = { pendingConfirm = false }, enabled = !busy) { Text("取消") }
            }
        )
    }
}

@Composable
private fun RedeemModeChip(
    text: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val haptic = rememberLightHaptic()
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (selected) SgColors.Primary.copy(alpha = 0.16f) else SgColors.SurfaceHigh,
        border = BorderStroke(1.dp, if (selected) SgColors.Primary.copy(alpha = 0.55f) else SgColors.OutlineSoft),
        modifier = modifier.clickable {
            haptic()
            onClick()
        }
    ) {
        Box(Modifier.padding(vertical = 9.dp), contentAlignment = Alignment.Center) {
            Text(
                text,
                style = MaterialTheme.typography.labelLarge,
                color = if (selected) SgColors.Primary else SgColors.TextSecondary,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
            )
        }
    }
}

private fun platformLabel(type: Int): String = when (type) {
    1 -> "Steam 客户端"
    2 -> "网页浏览器"
    3 -> "手机 App"
    else -> "其他设备"
}

private fun formatDateSeconds(seconds: Long): String =
    SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date(seconds * 1000L))

private fun saveMaFileToDownloads(context: Context, fileName: String, raw: String) {
    val values = ContentValues().apply {
        put(MediaStore.Downloads.DISPLAY_NAME, fileName)
        put(MediaStore.Downloads.MIME_TYPE, "application/octet-stream")
        put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
        put(MediaStore.Downloads.IS_PENDING, 1)
    }
    val resolver = context.contentResolver
    val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
        ?: error("无法创建文件")
    try {
        resolver.openOutputStream(uri)?.use { out ->
            out.write(raw.toByteArray(Charsets.UTF_8))
        } ?: error("无法写入文件")
        values.clear()
        values.put(MediaStore.Downloads.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
    } catch (e: Exception) {
        resolver.delete(uri, null, null)
        throw e
    }
}
