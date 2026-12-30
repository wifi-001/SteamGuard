package com.dsh.steamguard

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.QrCode
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

internal enum class AddAccountMode { Methods, Password, Qr, Paste }

internal class AddAccountFlowState {
    var mode by mutableStateOf(AddAccountMode.Methods)
    var pasteText by mutableStateOf("")
    var pasteError by mutableStateOf<String?>(null)
}

@Composable
internal fun rememberAddAccountFlowState(): AddAccountFlowState = remember { AddAccountFlowState() }

private fun AddAccountFlowState.navigateBack(store: GuardStore, onRootBack: (() -> Unit)?) {
    when (mode) {
        AddAccountMode.Methods -> onRootBack?.invoke()
        AddAccountMode.Password, AddAccountMode.Qr -> {
            store.dismissLogin()
            mode = AddAccountMode.Methods
        }
        AddAccountMode.Paste -> {
            pasteError = null
            mode = AddAccountMode.Methods
        }
    }
}

@Composable
fun AddAccountPage(
    store: GuardStore,
    onDismiss: () -> Unit,
    onImportFile: () -> Unit
) {
    val haptic = rememberLightHaptic()
    val flowState = rememberAddAccountFlowState()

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

        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .imePadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 6.dp, end = 16.dp, top = 8.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = {
                    haptic()
                    flowState.navigateBack(store, onDismiss)
                }) {
                    Icon(
                        Icons.Rounded.ArrowBack,
                        contentDescription = "返回",
                        tint = SgColors.TextPrimary
                    )
                }
                Text(
                    "添加账号",
                    style = MaterialTheme.typography.titleLarge,
                    color = SgColors.TextPrimary
                )
            }

            if (flowState.mode == AddAccountMode.Methods) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(horizontal = 20.dp),
                    contentAlignment = Alignment.Center
                ) {
                    AddAccountFlow(
                        store = store,
                        state = flowState,
                        onImportFile = onImportFile,
                        onFinished = onDismiss,
                        onRootBack = onDismiss,
                        showBackInSubpage = false
                    )
                }
                AddAccountFooter()
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp)
                ) {
                    AddAccountFlow(
                        store = store,
                        state = flowState,
                        onImportFile = onImportFile,
                        onFinished = onDismiss,
                        onRootBack = onDismiss,
                        showBackInSubpage = false
                    )
                }
            }
        }
    }
}

/**
 * 添加账号的共享流程，供全屏添加账号页与无账号时的首页初始内容复用。
 * 外层负责滚动与左右 20dp 内边距，本组件只提供当前步骤的内容。
 */
@Composable
internal fun AddAccountFlow(
    store: GuardStore,
    state: AddAccountFlowState,
    onImportFile: () -> Unit,
    onFinished: () -> Unit,
    onRootBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
    showBackInSubpage: Boolean = false
) {
    val haptic = rememberLightHaptic()
    val pasteFieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = SgColors.Primary,
        unfocusedBorderColor = SgColors.Outline,
        focusedTextColor = SgColors.TextPrimary,
        unfocusedTextColor = SgColors.TextPrimary,
        cursorColor = SgColors.Primary,
        errorBorderColor = SgColors.Danger,
        errorContainerColor = SgColors.SurfaceHigh,
        focusedContainerColor = SgColors.SurfaceHigh,
        unfocusedContainerColor = SgColors.SurfaceHigh
    )

    BackHandler(enabled = state.mode != AddAccountMode.Methods || onRootBack != null) {
        state.navigateBack(store, onRootBack)
    }

    Column(modifier = modifier.fillMaxWidth()) {
        when (state.mode) {
            AddAccountMode.Methods -> {
                AddAccountOption(
                    icon = Icons.Rounded.Key,
                    title = "账号密码登录",
                    description = "使用账号和密码登录，支持令牌验证码或手机确认。",
                    onClick = {
                        haptic()
                        store.dismissLogin()
                        state.mode = AddAccountMode.Password
                    }
                )
                Spacer(Modifier.height(12.dp))
                AddAccountOption(
                    icon = Icons.Rounded.QrCode,
                    title = "二维码登录",
                    description = "使用已登录 Steam 的设备扫描二维码，无需输入密码。",
                    onClick = {
                        haptic()
                        store.dismissLogin()
                        state.mode = AddAccountMode.Qr
                    }
                )
                Spacer(Modifier.height(12.dp))
                AddAccountOption(
                    icon = Icons.Rounded.FolderOpen,
                    title = "导入 maFile",
                    description = "从手机存储中选择 maFile 文件，导入账号和令牌。",
                    onClick = {
                        haptic()
                        onImportFile()
                    }
                )
                Spacer(Modifier.height(12.dp))
                AddAccountOption(
                    icon = Icons.Rounded.ContentPaste,
                    title = "粘贴 JSON",
                    description = "直接粘贴 maFile 的 JSON 内容，快速添加账号。",
                    onClick = {
                        haptic()
                        state.pasteError = null
                        state.mode = AddAccountMode.Paste
                    }
                )
            }
            AddAccountMode.Password, AddAccountMode.Qr -> {
                Spacer(Modifier.height(4.dp))
                if (showBackInSubpage) {
                    BackToMethodsRow(haptic) { state.navigateBack(store, onRootBack) }
                }
                LoginSheet(
                    store = store,
                    account = null,
                    initialQr = state.mode == AddAccountMode.Qr,
                    onDismiss = onFinished,
                    embedded = true
                )
                Spacer(Modifier.height(24.dp))
            }
            AddAccountMode.Paste -> {
                Spacer(Modifier.height(4.dp))
                if (showBackInSubpage) {
                    BackToMethodsRow(haptic) { state.navigateBack(store, onRootBack) }
                }
                Text(
                    "粘贴 maFile",
                    style = MaterialTheme.typography.titleMedium,
                    color = SgColors.TextPrimary
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "直接粘贴 maFile 的 JSON 内容，账号信息和令牌只保存在本机。",
                    style = MaterialTheme.typography.bodySmall,
                    color = SgColors.TextSecondary
                )
                Spacer(Modifier.height(14.dp))
                OutlinedTextField(
                    value = state.pasteText,
                    onValueChange = {
                        state.pasteText = it
                        if (state.pasteError != null) state.pasteError = null
                    },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 180.dp, max = 280.dp),
                    placeholder = {
                        Text("{\"shared_secret\": ...}", color = SgColors.TextSecondary)
                    },
                    textStyle = MaterialTheme.typography.bodySmall.copy(
                        fontFamily = FontFamily.Monospace
                    ),
                    shape = RoundedCornerShape(14.dp),
                    isError = state.pasteError != null,
                    colors = pasteFieldColors
                )
                if (state.pasteError != null) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        state.pasteError.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = SgColors.Danger
                    )
                }
                Spacer(Modifier.height(16.dp))
                Button(
                    onClick = {
                        haptic()
                        store.importRaw(state.pasteText).fold(
                            onSuccess = { account ->
                                if (account != null) {
                                    store.toast("已导入 ${account.accountName}")
                                }
                                onFinished()
                            },
                            onFailure = { error ->
                                state.pasteError = error.message ?: "导入失败"
                            }
                        )
                    },
                    enabled = state.pasteText.isNotBlank(),
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = SgColors.Primary,
                        contentColor = SgColors.Background,
                        disabledContainerColor = SgColors.Primary.copy(alpha = 0.3f),
                        disabledContentColor = SgColors.Background.copy(alpha = 0.6f)
                    )
                ) {
                    Text("导入账号", fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun BackToMethodsRow(haptic: () -> Unit, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable {
                haptic()
                onClick()
            }
            .padding(horizontal = 2.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            Icons.Rounded.ArrowBack,
            contentDescription = "返回",
            tint = SgColors.TextSecondary,
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.width(4.dp))
        Text(
            "返回添加方式",
            style = MaterialTheme.typography.labelLarge,
            color = SgColors.TextSecondary
        )
    }
    Spacer(Modifier.height(6.dp))
}

@Composable
internal fun AddAccountFooter() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            "账号信息与令牌仅保存在本机",
            style = MaterialTheme.typography.labelSmall,
            color = SgColors.TextSecondary.copy(alpha = 0.75f)
        )
    }
}

@Composable
private fun AddAccountOption(
    icon: ImageVector,
    title: String,
    description: String,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(18.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    listOf(SgColors.SurfaceHigher.copy(alpha = 0.72f), SgColors.SurfaceHigh)
                )
            )
            .border(BorderStroke(1.dp, SgColors.OutlineSoft), shape)
            .clickable(onClickLabel = title) { onClick() }
            .padding(horizontal = 14.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(SgColors.Primary.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = SgColors.Primary,
                modifier = Modifier.size(22.dp)
            )
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                color = SgColors.TextPrimary
            )
            Spacer(Modifier.height(2.dp))
            Text(
                description,
                style = MaterialTheme.typography.bodySmall,
                color = SgColors.TextSecondary
            )
        }
        Spacer(Modifier.width(8.dp))
        Icon(
            Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = SgColors.TextSecondary.copy(alpha = 0.8f)
        )
    }
}
