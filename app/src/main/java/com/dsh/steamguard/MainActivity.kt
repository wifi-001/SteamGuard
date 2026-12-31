package com.dsh.steamguard

import android.content.Context
import android.app.Application
import android.app.Activity
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class ItemQueryTarget(
    val item: InventoryItem,
    val initialBuyerCents: Long?
)

class GuardViewModel(application: Application) : AndroidViewModel(application) {
    val store = GuardStore(application).also { it.init() }
    override fun onCleared() = store.close()
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        val store = ViewModelProvider(this)[GuardViewModel::class.java].store
        setContent {
            SgTheme {
                App(store)
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                while (true) {
                    if (store.currentAccount?.hasGuard == true &&
                        !store.isLoginActive &&
                        store.sessionStatus != SessionStatus.EXPIRED
                    ) {
                        store.loadPendingLogins(silent = true)
                    }
                    delay(10_000)
                }
            }
        }
    }
}

private fun readTextLimited(context: Context, uri: Uri): String? {
    return runCatching {
        context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { reader ->
            val sb = StringBuilder()
            val buf = CharArray(4096)
            var total = 0
            while (true) {
                val n = reader.read(buf)
                if (n < 0) break
                total += n
                if (total > 1_000_000) throw IllegalStateException("文件过大")
                sb.append(buf, 0, n)
            }
            sb.toString()
        }
    }.getOrNull()
}

@Composable
fun App(store: GuardStore) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showAccounts by rememberSaveable { mutableStateOf(false) }
    var showAddAccount by rememberSaveable { mutableStateOf(false) }
    var showAbout by rememberSaveable { mutableStateOf(false) }
    var showPaste by rememberSaveable { mutableStateOf(false) }
    var showLogin by rememberSaveable { mutableStateOf(false) }
    var adding by rememberSaveable { mutableStateOf(false) }
    var displayQr by rememberSaveable { mutableStateOf(false) }
    val loginCurrent: () -> Unit = {
        showAccounts = false
        adding = false
        displayQr = false
        showLogin = true
    }
    val addLogin: (Boolean) -> Unit = { qr ->
        showAccounts = false
        adding = true
        displayQr = qr
        showLogin = true
    }
    var showQrLogin by rememberSaveable(store.currentKey) { mutableStateOf(false) }
    var sellItems by remember(store.currentKey) { mutableStateOf<List<InventoryItem>?>(null) }
    var queryTarget by remember(store.currentKey) { mutableStateOf<ItemQueryTarget?>(null) }
    var devicePageKey by rememberSaveable { mutableStateOf<String?>(null) }
    var guardEnroll by remember(store.currentKey) { mutableStateOf<GuardEnrollMode?>(null) }
    var tab by rememberSaveable { mutableStateOf("account") }
    var marketMerged by rememberSaveable(store.currentKey) { mutableStateOf(false) }
    var confirmationMerged by rememberSaveable(store.currentKey) { mutableStateOf(false) }
    var dismissedPendingIds by remember(store.currentKey) { mutableStateOf<Set<Long>>(emptySet()) }
    val snackbar = remember { SnackbarHostState() }
    var lastBackAt by remember { mutableStateOf(0L) }

    BackHandler(enabled = true) {
        val now = System.currentTimeMillis()
        if (now - lastBackAt in 0..2000L) {
            (context as? Activity)?.finish()
        } else {
            lastBackAt = now
            Toast.makeText(context, "再按一次返回键退出", Toast.LENGTH_SHORT).show()
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                val raw = withContext(Dispatchers.IO) { readTextLimited(context, uri) }
                if (raw == null) {
                    store.toast("无法读取该文件")
                } else {
                    store.importRaw(raw).fold(
                        onSuccess = {
                            if (it != null) store.toast("已导入 ${it.accountName}")
                            showAddAccount = false
                        },
                        onFailure = { store.toast(it.message ?: "导入失败") }
                    )
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        store.syncTime()
        while (true) {
            delay(10 * 60 * 1000L)
            store.syncTime(force = true)
        }
    }
    LaunchedEffect(store.currentAccount?.key, store.dataVersion) {
        if (store.needsInventoryAutoLoad()) {
            store.startInventoryLoad(silent = true)
        }
    }
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) { RemoteImageCache.cleanupExpired(context) }
    }
    LaunchedEffect(Unit) {
        store.messages.collect { msg ->
            snackbar.currentSnackbarData?.dismiss()
            snackbar.showSnackbar(msg)
        }
    }
    LaunchedEffect(Unit) {
        store.prompts.collect { prompt ->
            snackbar.currentSnackbarData?.dismiss()
            val result = snackbar.showSnackbar(
                message = prompt.text,
                actionLabel = prompt.actionLabel,
                withDismissAction = false,
                duration = SnackbarDuration.Short
            )
            if (result == SnackbarResult.ActionPerformed) {
                tab = prompt.targetTab
            }
        }
    }
    LaunchedEffect(store.pendingLogins) {
        val ids = store.pendingLogins.map { it.clientId }.toSet()
        dismissedPendingIds = dismissedPendingIds.intersect(ids)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(SgColors.Background, SgColors.BackgroundAlt, SgColors.Background)
                )
            )
    ) {
        Box(
            modifier = Modifier
                .size(280.dp)
                .align(Alignment.TopEnd)
                .offset(x = 110.dp, y = (-130).dp)
                .background(
                    Brush.radialGradient(
                        listOf(SgColors.Primary.copy(alpha = 0.14f), Color.Transparent)
                    )
                )
        )

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = Color.Transparent,
            topBar = {
                AppTopBar(
                    store = store,
                    onOpenAccounts = { showAccounts = true }
                )
            },
            bottomBar = {
                if (store.currentAccount != null) AppBottomBar(
                    selected = tab,
                    confirmationCount = store.confirms.size,
                    onSelect = { selected ->
                        if (selected == "inventory" && tab == "inventory") {
                            store.inventoryTabState.requestMergeAllSplits()
                        } else if (selected == "onsale" && tab == "onsale") {
                            marketMerged = !marketMerged
                        } else if (selected == "confirmations" && tab == "confirmations") {
                            confirmationMerged = !confirmationMerged
                        } else {
                            tab = selected
                        }
                    }
                )
            },
            snackbarHost = {
                SnackbarHost(
                    hostState = snackbar,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                val page = if (store.currentAccount == null) "account" else tab
                val noDataError = when (page) {
                    "inventory" -> store.inventoryError.takeIf { store.inventoryItems.isEmpty() }
                    "onsale" -> store.marketError.takeIf { store.marketListings.isEmpty() }
                    "confirmations" -> store.confirmsError.takeIf { store.confirms.isEmpty() && store.currentAccount?.canConfirm == true }
                    else -> null
                }
                val offline = noDataError?.contains("无法连接 Steam") == true
                if (page != "account" && (needsLoginNotice(store) || offline)) {
                    LoginNotice(store, loginCurrent, onRetry = {
                        when (page) {
                            "inventory" -> store.startInventoryLoad()
                            "onsale" -> scope.launch { store.loadMarketListings(silent = true, notifyNewTop = true) }
                            "confirmations" -> store.startConfirmationsRefresh(manual = true)
                        }
                    }, networkError = offline)
                } else when (page) {
                    "inventory" -> InventoryTab(
                        store = store,
                        onImportFile = { picker.launch(arrayOf("*/*")) },
                        onPaste = { showPaste = true },
                        onSellItems = { sellItems = it },
                        onOpenQuery = { queryTarget = ItemQueryTarget(it, null) }
                    )
                    "onsale" -> MarketTab(
                        store = store,
                        onImportFile = { picker.launch(arrayOf("*/*")) },
                        onPaste = { showPaste = true },
                        onOpenQuery = { queryTarget = ItemQueryTarget(it.toQueryInventoryItem(), null) },
                        merged = marketMerged
                    )
                    "confirmations" -> ConfirmationsTab(
                        store = store,
                        onImportFile = { picker.launch(arrayOf("*/*")) },
                        onPaste = { showPaste = true },
                        onManualRefresh = { dismissedPendingIds = emptySet() },
                        merged = confirmationMerged
                    )
                    else -> HomeScreen(
                        store = store,
                        onImportFile = { picker.launch(arrayOf("*/*")) },
                        onPaste = { showPaste = true },
                        onLogin = loginCurrent,
                        onAddLogin = addLogin,
                        onScanQr = {
                            showQrLogin = canScanLogin(store.currentAccount, store.sessionStatus, store.now())
                        },
                        onOpenDevices = { devicePageKey = store.currentAccount?.key }
                        ,
                        onAddGuard = { guardEnroll = GuardEnrollMode.ADD },
                        onMigrateGuard = { guardEnroll = GuardEnrollMode.MIGRATE },
                        onOpenAbout = { showAbout = true }
                    )
                }
            }
        }
        if (showQrLogin) {
            if (canScanLogin(store.currentAccount, store.sessionStatus, rememberSteamNow(store))) {
                QrLoginDialog(store = store, onDismiss = { showQrLogin = false })
            } else {
                LaunchedEffect(Unit) { showQrLogin = false }
            }
        }
        val selling = sellItems
        if (selling != null) {
            SellInventoryPage(
                store = store,
                items = selling,
                currencyId = CNY_CURRENCY_ID,
                onDismiss = { sellItems = null }
            )
        }
        val querying = queryTarget
        if (querying != null) {
            SellInventoryPage(
                store = store,
                items = listOf(querying.item),
                currencyId = CNY_CURRENCY_ID,
                onDismiss = { queryTarget = null },
                queryOnly = true,
                initialBuyerCents = querying.initialBuyerCents
            )
        }
        val deviceAccount = store.accounts.firstOrNull { it.key == devicePageKey }
        if (devicePageKey != null && deviceAccount != null) {
            DeviceSessionsPage(
                store = store,
                account = deviceAccount,
                onDismiss = { devicePageKey = null }
            )
        }
        val enrollMode = guardEnroll
        val enrollAccount = store.currentAccount
        if (enrollMode != null && enrollAccount != null) {
            GuardEnrollPage(
                store = store,
                account = enrollAccount,
                mode = enrollMode,
                onDismiss = { guardEnroll = null }
            )
        }
        if (showAddAccount) {
            AddAccountPage(
                store = store,
                onDismiss = { showAddAccount = false },
                onImportFile = { picker.launch(arrayOf("*/*")) }
            )
        }
        if (showAbout) {
            AboutPage(onDismiss = { showAbout = false })
        }
    }

    if (showAccounts) {
        AccountsSheet(
            store = store,
            onLogin = loginCurrent,
            onDismiss = { showAccounts = false },
            onOpenAddAccount = { showAddAccount = true }
        )
    }
    if (showPaste) {
        PasteMaFileDialog(
            onDismiss = { showPaste = false },
            onImport = { raw ->
                store.importRaw(raw).fold(
                    onSuccess = {
                        if (it != null) store.toast("已导入 ${it.accountName}")
                        null
                    },
                    onFailure = { it.message ?: "导入失败" }
                )
            }
        )
    }
    if (showLogin) {
        val loginAccount = if (adding) null else store.currentAccount
        if (adding || loginAccount != null) {
            LoginSheet(
                store = store,
                account = loginAccount,
                initialQr = displayQr,
                onDismiss = { showLogin = false }
            )
        }
    }
    val review = store.mergeReview
    if (review != null && !showLogin && !showPaste && !showAccounts) {
        val name = review.existing.accountName
        val id = review.existing.steamId.ifBlank { review.incoming.steamId }
        AlertDialog(
            onDismissRequest = store::dismissMerge,
            containerColor = SgColors.SurfaceHigh,
            title = { Text(if (review.different) "更新本机令牌？" else "合并同名账号？") },
            text = {
                Text(buildString {
                    append(name)
                    if (id.isNotBlank()) append("\nSteam ID：$id")
                    if (review.missingId) append("\n\n令牌或账号缺少 Steam ID。请确认两者属于同一账号。")
                    if (review.different) {
                        append("\n\n${if (review.fromDisk) "仅本地记录" else "导入文件"}的令牌与现有令牌不同，将替换本机令牌。请确认新令牌仍有效。")
                    }
                    if (review.incomplete) append("\n导入的令牌缺少确认信息，替换后无法在本机确认交易。")
                    append("\n\n保留本机有效登录，不会更改 Steam 绑定。")
                }, color = SgColors.TextSecondary)
            },
            confirmButton = {
                TextButton(onClick = store::approveMerge) {
                    Text(if (review.different) "确认替换" else "确认合并")
                }
            },
            dismissButton = { TextButton(onClick = store::dismissMerge) { Text("取消") } }
        )
    }
    if (store.switchTarget != null) SwitchTaskDialog(store)
    if (review == null && store.switchTarget == null) PendingApprovalDialogHost(
        store = store,
        dismissedIds = dismissedPendingIds,
        onDismiss = { id -> dismissedPendingIds = dismissedPendingIds + id }
    )
}

@Composable
private fun SwitchTaskDialog(store: GuardStore) {
    val progress = store.sellProgress ?: store.delistProgress
    val confirming = store.actionIds.size
    val total = (progress?.total ?: 0) + confirming
    val current = (progress?.current ?: 0) + if (confirming > 0) store.confirmedCount else 0
    val operation = when {
        confirming != 0 && progress != null -> "处理市场和确认任务"
        confirming != 0 -> "批量处理确认"
        store.sellProgress != null -> "批量上架"
        else -> "批量下架"
    }
    val target = store.accounts.firstOrNull { it.key == store.switchTarget }?.accountName.orEmpty()
    AlertDialog(
        onDismissRequest = store::waitForTasks,
        containerColor = SgColors.SurfaceHigh,
        title = { Text(if (total == 0) "切换至 $target？" else "当前账号正在$operation") },
        text = if (total == 0) null else ({
            Column {
                Text(if (store.stoppingForSwitch) "等待当前请求结束…" else "已处理 $current / $total · 切换至 $target")
                LinearProgressIndicator(progress = { current.toFloat() / total.coerceAtLeast(1) },
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp), color = SgColors.Primary)
            }
        }),
        confirmButton = {
            TextButton(enabled = !store.stoppingForSwitch, onClick = store::stopAndSwitch) {
                Text(if (total == 0) "切换" else "停止并切换")
            }
        },
        dismissButton = {
            TextButton(enabled = !store.stoppingForSwitch, onClick = store::waitForTasks) {
                Text(if (total == 0) "取消" else "继续等待")
            }
        }
    )
}
