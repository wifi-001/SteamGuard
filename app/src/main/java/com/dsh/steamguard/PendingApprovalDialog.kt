package com.dsh.steamguard

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * 后台轮询发现其他设备登录请求时自动弹出的批准/拒绝框。
 * 关闭后本次请求隐藏，下拉刷新可重新显示。
 */
@Composable
fun PendingApprovalDialogHost(
    store: GuardStore,
    dismissedIds: Set<Long>,
    onDismiss: (Long) -> Unit
) {
    val account = store.currentAccount?.takeIf { it.hasGuard } ?: return
    if (store.sessionStatus == SessionStatus.EXPIRED || store.isLoginActive) return
    val pending = store.pendingLogins.firstOrNull { it.clientId !in dismissedIds } ?: return
    var rememberDevice by remember(account.key, pending.clientId) { mutableStateOf(true) }
    val scope = rememberCoroutineScope()
    val haptic = rememberLightHaptic()
    val inFlight = pending.clientId in store.pendingActionIds

    fun isCurrentRequest() = store.currentAccount?.key == account.key && pending in store.pendingLogins

    fun respond(approve: Boolean) {
        scope.launch {
            // 点击到协程执行间可能已切号，不能将旧弹窗的请求交给新账号。
            if (!isCurrentRequest() || store.isLoginActive || store.sessionStatus == SessionStatus.EXPIRED) return@launch
            store.respondToPendingLogin(pending, approve, rememberPassword = approve && rememberDevice)
        }
    }

    AlertDialog(
        onDismissRequest = {
            if (!inFlight && isCurrentRequest()) onDismiss(pending.clientId)
        },
        containerColor = SgColors.SurfaceHigh,
        title = { Text("有设备请求登录", color = SgColors.TextPrimary) },
        text = {
            Column {
                Text(
                    "账号：${account.accountName}",
                    style = MaterialTheme.typography.titleMedium,
                    color = SgColors.Primary,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    (pending.deviceName.ifBlank { pending.platformLabel }) +
                        (if (pending.location.isNotBlank()) " · ${pending.location}" else "") +
                        (if (pending.ip.isNotBlank()) "\nIP ${pending.ip}" else ""),
                    style = MaterialTheme.typography.bodyMedium,
                    color = SgColors.TextPrimary
                )
                if (pending.locationMismatch || pending.highUsage) {
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Rounded.Warning,
                            contentDescription = null,
                            tint = SgColors.Warning,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            if (pending.locationMismatch) {
                                "登录位置与常用位置不同，请确认是你本人操作。"
                            } else {
                                "该账号近期登录较频繁，请确认是你本人操作。"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = SgColors.Warning
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OptionCheckbox(
                        checked = rememberDevice,
                        onCheckedChange = {
                            haptic()
                            rememberDevice = it
                        },
                        enabled = !inFlight
                    )
                    Text(
                        "在此设备上记住登录",
                        style = MaterialTheme.typography.bodySmall,
                        color = SgColors.TextPrimary
                    )
                }
                if (inFlight) {
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = SgColors.Primary
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "正在提交…",
                            style = MaterialTheme.typography.bodySmall,
                            color = SgColors.TextSecondary
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = !inFlight, onClick = {
                haptic()
                respond(approve = true)
            }) {
                Text("批准", color = if (inFlight) SgColors.TextSecondary else SgColors.Primary)
            }
        },
        dismissButton = {
            TextButton(enabled = !inFlight, onClick = {
                haptic()
                respond(approve = false)
            }) {
                Text("拒绝", color = if (inFlight) SgColors.TextSecondary else SgColors.Danger)
            }
        }
    )
}
