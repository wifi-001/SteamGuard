package com.dsh.steamguard

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

@Composable
fun HomeScreen(
    store: GuardStore,
    onImportFile: () -> Unit,
    onPaste: () -> Unit,
    onLogin: () -> Unit,
    onAddLogin: (Boolean) -> Unit,
    onScanQr: () -> Unit = {},
    onOpenDevices: () -> Unit = {},
    onAddGuard: () -> Unit = {},
    onMigrateGuard: () -> Unit = {},
    onOpenAbout: (() -> Unit)? = null
) {
    val account = store.currentAccount
    LaunchedEffect(account?.key, account?.hasGuard, store.dataVersion) {
        if (account?.hasGuard == true) {
            store.syncTime()
            if (store.sessionStatus != SessionStatus.EXPIRED && !store.isLoginActive) {
                store.loadPendingLogins(silent = true)
            }
        }
    }

    if (account == null) {
        EmptyHome(
            store = store,
            onImportFile = onImportFile,
            onPaste = onPaste,
            onAddLogin = onAddLogin,
            onOpenAbout = onOpenAbout
        )
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
    ) {
        Spacer(Modifier.height(6.dp))

        val status = accountUiStatus(store.accountStatusLabel(account))
        val loggedIn = status == AccountUiStatus.LOGGED_IN
        val networkError = !loggedIn && !store.inventoryLoading &&
            store.sessionMessage?.startsWith("无法连接 Steam") == true
        loginNoticeKind(store, networkError)?.let { notice ->
            SessionBanner(notice) {
                if (notice == LoginNoticeKind.NETWORK) store.startInventoryLoad(silent = true) else onLogin()
            }
            Spacer(Modifier.height(16.dp))
        }
        if (account.hasGuard) {
            val now = rememberSteamNow(store)
            val clipboard = LocalContext.current
                .getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val code = remember(account.sharedSecret, now / 30) {
                SteamCrypto.generateAuthCode(account.sharedSecret, now)
            }
            TokenCard(
                store = store,
                code = code,
                status = status,
                scanEnabled = canScanLogin(account, store.sessionStatus, now),
                onScanQr = onScanQr,
                onCopy = {
                    clipboard.setPrimaryClip(ClipData.newPlainText("Steam 令牌", code))
                    store.toast("验证码已复制")
                }
            )
        } else {
            GuardSetupCard(
                status,
                if (loggedIn) account else null,
                onImportFile,
                onPaste,
                onAddGuard,
                onMigrateGuard
            )
        }
        if (account.hasGuard || loggedIn) {
            Spacer(Modifier.height(16.dp))
            AccountToolsSection(
                store = store,
                account = account,
                loggedIn = loggedIn,
                onOpenDevices = onOpenDevices,
                onLogin = onLogin
            )
        }
        if (onOpenAbout != null) {
            Spacer(Modifier.height(16.dp))
            AboutEntry(onClick = onOpenAbout)
        }
        Spacer(Modifier.height(28.dp))
    }
}

@Composable
private fun GuardSetupCard(
    status: AccountUiStatus,
    account: Account?,
    onImportFile: () -> Unit,
    onPaste: () -> Unit,
    onAddGuard: () -> Unit,
    onMigrateGuard: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = SgColors.Surface,
        border = BorderStroke(1.dp, SgColors.OutlineSoft),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("本机未导入令牌", modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium, color = SgColors.TextPrimary)
                SessionPill(status)
            }
            AccountEntryActions(
                onImportFile = onImportFile,
                onPaste = onPaste,
                guardAccount = account,
                onAddGuard = onAddGuard,
                onMigrateGuard = onMigrateGuard
            )
        }
    }
}

@Composable
private fun TokenCard(
    store: GuardStore,
    code: String,
    status: AccountUiStatus,
    scanEnabled: Boolean,
    onScanQr: () -> Unit,
    onCopy: () -> Unit
) {
    val haptic = rememberLightHaptic()
    val shape = RoundedCornerShape(24.dp)
    Surface(
        shape = shape,
        color = SgColors.Surface,
        border = BorderStroke(1.dp, SgColors.OutlineSoft),
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .clickable {
                haptic()
                onCopy()
            }
    ) {
        Column(Modifier.padding(horizontal = 18.dp, vertical = 18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "手机令牌",
                    style = MaterialTheme.typography.titleSmall,
                    color = SgColors.TextSecondary
                )
                Spacer(Modifier.weight(1f))
                SessionPill(status)
            }
            Spacer(Modifier.height(14.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                code.forEach { ch ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = SgColors.SurfaceHigh,
                        border = BorderStroke(1.dp, SgColors.OutlineSoft),
                        modifier = Modifier
                            .weight(1f)
                            .height(58.dp)
                    ) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(
                                text = ch.toString(),
                                style = MaterialTheme.typography.headlineMedium,
                                color = SgColors.TextPrimary,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TokenProgressRing(store)
                Spacer(Modifier.weight(1f))
                OutlinedButton(
                    onClick = {
                        haptic()
                        onScanQr()
                    },
                    enabled = scanEnabled,
                    modifier = Modifier.height(36.dp),
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp),
                    border = BorderStroke(1.dp, if (scanEnabled) SgColors.Outline else SgColors.OutlineSoft),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = SgColors.Primary,
                        disabledContentColor = SgColors.TextSecondary.copy(alpha = 0.55f)
                    )
                ) {
                    Icon(
                        Icons.Rounded.QrCodeScanner,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("扫码登录", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

/**
 * 圆环进度条：按帧平滑收缩，中间显示剩余秒数。
 * 剩余 8 秒起变黄，剩余 3 秒起变红，颜色在阈值前 1 秒内过渡。
 */
@Composable
private fun TokenProgressRing(store: GuardStore) {
    val secondsState = remember { mutableIntStateOf(30) }
    val remainingMsState = remember { mutableLongStateOf(30_000L) }
    LaunchedEffect(store) {
        while (true) {
            val remaining = 30_000L - (store.nowMillis() % 30_000L)
            remainingMsState.longValue = remaining
            secondsState.intValue = ((remaining + 999) / 1000).toInt().coerceIn(0, 30)
            withFrameNanos { }
        }
    }
    val seconds = secondsState.intValue
    val color = ringColorFor(seconds * 1000L)
    Box(modifier = Modifier.size(42.dp), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val remainingMs = remainingMsState.longValue.coerceIn(0L, 30_000L)
            val stroke = 4.dp.toPx()
            val inset = stroke / 2f
            val arcSize = Size(size.width - stroke, size.height - stroke)
            val topLeft = Offset(inset, inset)
            drawArc(
                color = SgColors.OutlineSoft,
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = stroke, cap = StrokeCap.Round)
            )
            drawArc(
                color = ringColorFor(remainingMs),
                startAngle = -90f,
                sweepAngle = 360f * (remainingMs / 30_000f),
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = stroke, cap = StrokeCap.Round)
            )
        }
        Text(
            text = seconds.toString(),
            style = MaterialTheme.typography.labelSmall,
            color = color,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.SemiBold
        )
    }
}

private fun ringColorFor(remainingMs: Long): Color {
    return when {
        remainingMs <= 3_000L -> SgColors.Danger
        remainingMs < 4_000L -> mixColor(SgColors.Warning, SgColors.Danger, (4_000L - remainingMs) / 1_000f)
        remainingMs <= 8_000L -> SgColors.Warning
        remainingMs < 9_000L -> mixColor(SgColors.Primary, SgColors.Warning, (9_000L - remainingMs) / 1_000f)
        else -> SgColors.Primary
    }
}

private fun mixColor(from: Color, to: Color, fraction: Float): Color {
    val t = fraction.coerceIn(0f, 1f)
    return Color(
        red = from.red + (to.red - from.red) * t,
        green = from.green + (to.green - from.green) * t,
        blue = from.blue + (to.blue - from.blue) * t,
        alpha = from.alpha + (to.alpha - from.alpha) * t
    )
}

@Composable
fun EmptyHome(
    onImportFile: () -> Unit,
    onPaste: () -> Unit,
    onAddLogin: ((Boolean) -> Unit)? = null,
    store: GuardStore? = null,
    onOpenAbout: (() -> Unit)? = null
) {
    if (store != null && onAddLogin != null) {
        val state = rememberAddAccountFlowState()
        if (state.mode == AddAccountMode.Methods) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .imePadding()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(horizontal = 20.dp),
                    contentAlignment = Alignment.Center
                ) {
                    AddAccountFlow(
                        store = store,
                        state = state,
                        onImportFile = onImportFile,
                        onFinished = {},
                        onRootBack = null,
                        showBackInSubpage = true
                    )
                }
                AddAccountFooter()
                if (onOpenAbout != null) {
                    AboutEntry(
                        onClick = onOpenAbout,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                    )
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .imePadding()
                    .padding(horizontal = 20.dp)
            ) {
                AddAccountFlow(
                    store = store,
                    state = state,
                    onImportFile = onImportFile,
                    onFinished = {},
                    onRootBack = null,
                    showBackInSubpage = true
                )
            }
        }
    } else {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(84.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(SgColors.SurfaceHigh),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Lock,
                    contentDescription = null,
                    tint = SgColors.Primary,
                    modifier = Modifier.size(38.dp)
                )
            }
            Spacer(Modifier.height(18.dp))
            Text(
                if (onAddLogin == null) "导入 maFile" else "添加 Steam 账号",
                style = MaterialTheme.typography.titleLarge,
                color = SgColors.TextPrimary
            )
            if (onAddLogin != null) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "登录即可管理账号。要在本机生成验证码，请导入自己的 maFile。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = SgColors.TextSecondary,
                    textAlign = TextAlign.Center
                )
            }
            Spacer(Modifier.height(24.dp))
            AccountEntryActions(onImportFile = onImportFile, onPaste = onPaste, onAddLogin = onAddLogin)
        }
    }
}

@Composable
private fun AboutEntry(
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = rememberLightHaptic()
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = SgColors.Surface,
        border = BorderStroke(1.dp, SgColors.OutlineSoft),
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClickLabel = "关于") {
                haptic()
                onClick()
            }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Info,
                contentDescription = null,
                tint = SgColors.Primary,
                modifier = Modifier.size(22.dp)
            )
            Text(
                "关于",
                style = MaterialTheme.typography.titleSmall,
                color = SgColors.TextPrimary,
                modifier = Modifier.weight(1f)
            )
            Text(
                "版本信息与声明",
                style = MaterialTheme.typography.labelSmall,
                color = SgColors.TextSecondary
            )
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = SgColors.TextSecondary,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun SessionBanner(
    notice: LoginNoticeKind,
    onAction: () -> Unit
) {
    val haptic = rememberLightHaptic()
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = SgColors.Surface,
        border = BorderStroke(1.dp, SgColors.OutlineSoft),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.heightIn(min = 60.dp).padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = notice.icon,
                contentDescription = null,
                tint = SgColors.Primary,
                modifier = Modifier.size(22.dp)
            )
            Text(
                notice.title,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleSmall,
                color = SgColors.TextPrimary
            )
            Button(
                onClick = {
                    haptic()
                    onAction()
                },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.heightIn(min = 36.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = SgColors.Primary,
                    contentColor = SgColors.Background
                )
            ) {
                Text(notice.action, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
