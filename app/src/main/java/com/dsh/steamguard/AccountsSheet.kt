package com.dsh.steamguard

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountsSheet(
    store: GuardStore,
    onDismiss: () -> Unit,
    onLogin: () -> Unit,
    onOpenAddAccount: () -> Unit
) {
    val haptic = rememberLightHaptic()
    var deleteTarget by remember { mutableStateOf<Account?>(null) }
    var pwdTarget by remember { mutableStateOf<Account?>(null) }
    val current = store.currentAccount
    val others = store.accounts.filterNot { it.key == current?.key }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = SgColors.Surface,
        contentColor = SgColors.TextPrimary,
        dragHandle = { BottomSheetDefaults.DragHandle(color = SgColors.Outline) }
    ) {
        Column(Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("账号管理", modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = "关闭", tint = SgColors.TextSecondary)
                }
            }
            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f, fill = false),
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (store.hasPendingMerge) {
                    item {
                        TextButton(
                            onClick = {
                                haptic()
                                onDismiss()
                                store.reviewDuplicate()
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                        ) { Text("核对重复账号", color = SgColors.Primary) }
                    }
                }
                if (current != null) {
                    item(key = current.key) {
                        val label = store.accountStatusLabel(current)
                        val status = accountUiStatus(label)
                        AccountRow(
                            account = current,
                            statusLabel = label,
                            selected = true,
                            onClick = if (status.needsLogin) onLogin else onDismiss,
                            onLogin = onLogin,
                            onShowPassword = if (store.passwordFor(current) != null) ({ pwdTarget = current }) else null,
                            onDelete = { deleteTarget = current }
                        )
                    }
                }
                if (others.isNotEmpty()) {
                    item {
                        Text("切换账号", style = MaterialTheme.typography.titleSmall, color = SgColors.TextSecondary,
                            modifier = Modifier.padding(top = 8.dp))
                    }
                    items(others, key = { it.key }) { acc ->
                        AccountRow(
                            account = acc,
                            statusLabel = store.accountStatusLabel(acc),
                            onClick = {
                                store.select(acc)
                                onDismiss()
                            },
                            onShowPassword = if (store.passwordFor(acc) != null) ({ pwdTarget = acc }) else null,
                            onDelete = { deleteTarget = acc }
                        )
                    }
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(top = 4.dp, bottom = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(CircleShape)
                        .background(SgColors.OutlineSoft.copy(alpha = 0.55f))
                        .border(BorderStroke(1.dp, SgColors.Outline.copy(alpha = 0.7f)), CircleShape)
                        .clickable(onClickLabel = "添加账号") {
                            haptic()
                            onDismiss()
                            onOpenAddAccount()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Rounded.Add,
                        contentDescription = "添加账号",
                        tint = SgColors.TextSecondary.copy(alpha = 0.62f),
                        modifier = Modifier.size(28.dp)
                    )
                }
            }
        }
    }

    deleteTarget?.let { acc ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            containerColor = SgColors.SurfaceHigh,
            title = { Text("从本机移除账号？", color = SgColors.TextPrimary) },
            text = {
                Text(
                    "将删除 ${acc.accountName} 在本机的登录信息和已保存密码，不会注销 Steam 账号。" +
                        if (acc.hasGuard) "本机的令牌数据也会被删除，无法撤销。请先确保仍能使用令牌登录。" else "",
                    color = SgColors.TextSecondary
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    haptic()
                    store.delete(acc)
                    deleteTarget = null
                    onDismiss()
                }) {
                    Text("移除", color = SgColors.Danger)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) {
                    Text("取消", color = SgColors.TextSecondary)
                }
            }
        )
    }

    pwdTarget?.let { acc ->
        val password = store.passwordFor(acc).orEmpty()
        SavedPasswordDialog(
            accountName = acc.accountName,
            password = password,
            onDismiss = { pwdTarget = null },
            onCopied = { store.toast("密码已复制") },
            onRemove = {
                store.removePassword(acc)
                pwdTarget = null
            }
        )
    }
}

@Composable
private fun AccountRow(
    account: Account,
    statusLabel: String,
    selected: Boolean = false,
    onClick: () -> Unit,
    onLogin: (() -> Unit)? = null,
    onShowPassword: (() -> Unit)?,
    onDelete: () -> Unit
) {
    val haptic = rememberLightHaptic()
    val status = accountUiStatus(statusLabel)
    var menuOpen by remember(account.key) { mutableStateOf(false) }
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (selected) SgColors.Primary.copy(alpha = 0.10f) else SgColors.SurfaceHigh,
        border = if (selected) BorderStroke(1.dp, SgColors.Primary.copy(alpha = 0.35f)) else null,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                modifier = Modifier.weight(1f)
                    .clickable(onClickLabel = if (selected) "当前账号" else "切换账号") {
                        haptic()
                        onClick()
                    }
                    .padding(start = 12.dp, top = 12.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AccountAvatar(
                    account = account,
                    size = if (selected) 52.dp else 40.dp,
                    status = status
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    if (selected) {
                        Text("当前账号", style = MaterialTheme.typography.labelMedium, color = SgColors.Primary)
                    }
                    Text(
                        account.accountName,
                        style = MaterialTheme.typography.titleMedium,
                        color = SgColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = statusLabel,
                        style = MaterialTheme.typography.bodySmall,
                        color = SgColors.TextSecondary
                    )
                }
            }
            Box {
                IconButton(onClick = {
                    haptic()
                    menuOpen = true
                }) {
                    Icon(Icons.Rounded.MoreVert, contentDescription = "${account.accountName} 的更多操作",
                        tint = SgColors.TextSecondary)
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    if (onLogin != null) {
                        DropdownMenuItem(
                            text = {
                                val firstLogin = account.accessToken.isBlank() && account.refreshToken.isBlank()
                                Text(if (firstLogin) "登录" else "重新登录")
                            },
                            leadingIcon = { Icon(Icons.Rounded.Person, contentDescription = null) },
                            onClick = {
                                haptic()
                                menuOpen = false
                                onLogin()
                            }
                        )
                    }
                    if (onShowPassword != null) {
                        DropdownMenuItem(
                            text = { Text("查看已保存密码") },
                            leadingIcon = { Icon(Icons.Rounded.Key, contentDescription = null) },
                            onClick = {
                                haptic()
                                menuOpen = false
                                onShowPassword()
                            }
                        )
                    }
                    DropdownMenuItem(
                        text = { Text("从本机移除", color = SgColors.Danger) },
                        leadingIcon = { Icon(Icons.Rounded.DeleteOutline, contentDescription = null, tint = SgColors.Danger) },
                        onClick = {
                            haptic()
                            menuOpen = false
                            onDelete()
                        }
                    )
                }
            }
        }
    }
}

@Composable
fun PasteMaFileDialog(
    onDismiss: () -> Unit,
    onImport: (String) -> String?
) {
    var text by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SgColors.SurfaceHigh,
        title = { Text("粘贴 maFile", color = SgColors.TextPrimary) },
        text = {
            Column(Modifier.imePadding()) {
                OutlinedTextField(
                    value = text,
                    onValueChange = {
                        text = it
                        error = null
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 140.dp, max = 220.dp),
                    placeholder = { Text("{ \"shared_secret\": ... }", color = SgColors.TextSecondary) },
                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    shape = RoundedCornerShape(14.dp),
                    isError = error != null,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = SgColors.Primary,
                        unfocusedBorderColor = SgColors.Outline,
                        focusedTextColor = SgColors.TextPrimary,
                        unfocusedTextColor = SgColors.TextPrimary,
                        cursorColor = SgColors.Primary
                    )
                )
                if (error != null) {
                    Spacer(Modifier.height(6.dp))
                    Text(error!!, style = MaterialTheme.typography.bodySmall, color = SgColors.Danger)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val msg = onImport(text)
                if (msg == null) onDismiss() else error = msg
            }) {
                Text("导入", color = SgColors.Primary)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = SgColors.TextSecondary)
            }
        }
    )
}

@Composable
private fun SavedPasswordDialog(
    accountName: String,
    password: String,
    onDismiss: () -> Unit,
    onCopied: () -> Unit,
    onRemove: () -> Unit
) {
    val haptic = rememberLightHaptic()
    val context = LocalContext.current
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    var visible by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SgColors.SurfaceHigh,
        title = { Text("已保存的密码", color = SgColors.TextPrimary) },
        text = {
            Column {
                Text(
                    accountName,
                    style = MaterialTheme.typography.bodySmall,
                    color = SgColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(8.dp))
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = SgColors.Surface,
                    border = BorderStroke(1.dp, SgColors.OutlineSoft),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = when {
                                password.isEmpty() -> "密码已不存在"
                                visible -> password
                                else -> "••••••••••••"
                            },
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyMedium,
                            fontFamily = FontFamily.Monospace,
                            color = SgColors.TextPrimary
                        )
                        if (password.isNotEmpty()) {
                            IconButton(onClick = {
                                haptic()
                                visible = !visible
                            }) {
                                Icon(
                                    imageVector = if (visible) {
                                        Icons.Rounded.VisibilityOff
                                    } else {
                                        Icons.Rounded.Visibility
                                    },
                                    contentDescription = if (visible) "隐藏密码" else "显示密码",
                                    tint = SgColors.TextSecondary
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (password.isNotEmpty()) {
                TextButton(onClick = {
                    haptic()
                    clipboard.setPrimaryClip(ClipData.newPlainText("Steam 密码", password))
                    onCopied()
                }) {
                    Text("复制密码", color = SgColors.Primary)
                }
            }
        },
        dismissButton = {
            Row {
                if (password.isNotEmpty()) {
                    TextButton(onClick = {
                        haptic()
                        onRemove()
                    }) {
                        Text("删除", color = SgColors.Danger)
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text("关闭", color = SgColors.TextSecondary)
                }
            }
        }
    )
}
