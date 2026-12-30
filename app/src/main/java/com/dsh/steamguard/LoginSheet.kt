package com.dsh.steamguard

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoginSheet(
    store: GuardStore,
    account: Account?,
    initialQr: Boolean,
    onDismiss: () -> Unit,
    embedded: Boolean = false
) {
    val haptic = rememberLightHaptic()
    var showQr by rememberSaveable { mutableStateOf(initialQr) }
    LaunchedEffect(showQr) {
        if (showQr && store.loginPhase == LoginPhase.IDLE) store.startQrSignIn(account?.key)
    }
    val savedPassword = remember(account?.key, store.passwords) {
        account?.let(store::passwordFor).orEmpty()
    }
    var username by remember(account?.key) {
        mutableStateOf(account?.accountName?.takeUnless { it == "Steam 账号" }.orEmpty())
    }
    var password by remember(account?.key, savedPassword) { mutableStateOf(savedPassword) }
    var showPassword by remember { mutableStateOf(false) }
    var savePassword by remember { mutableStateOf(savedPassword.isNotBlank()) }
    val phase = store.loginPhase
    val active = store.isLoginActive
    val errorText = store.loginError
    val verifying = !showQr && (phase == LoginPhase.VERIFYING || phase == LoginPhase.POLLING)

    LaunchedEffect(phase) {
        if (phase == LoginPhase.SUCCESS) {
            store.dismissLogin()
            onDismiss()
        }
    }
    if (phase == LoginPhase.SUCCESS) return

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = SgColors.Primary,
        unfocusedBorderColor = SgColors.Outline,
        focusedTextColor = SgColors.TextPrimary,
        unfocusedTextColor = SgColors.TextPrimary,
        cursorColor = SgColors.Primary,
        focusedLabelColor = SgColors.Primary,
        unfocusedLabelColor = SgColors.TextSecondary,
        disabledTextColor = SgColors.TextSecondary,
        disabledBorderColor = SgColors.OutlineSoft,
        errorBorderColor = SgColors.Danger,
        errorLabelColor = SgColors.Danger,
        errorSupportingTextColor = SgColors.Danger,
        focusedContainerColor = SgColors.SurfaceHigh,
        unfocusedContainerColor = SgColors.SurfaceHigh,
        disabledContainerColor = SgColors.SurfaceHigh
    )

    val body: @Composable () -> Unit = {
        Column(
            modifier = if (embedded) {
                Modifier.fillMaxWidth()
            } else {
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 22.dp)
            }
        ) {
            if (verifying) {
                Text("安全验证", style = MaterialTheme.typography.titleLarge, color = SgColors.TextPrimary)
                Spacer(Modifier.height(16.dp))
                LoginVerificationPanel(store)
                CancelLoginButton(store)
                return@Column
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (showQr) "二维码登录" else "登录 Steam", Modifier.weight(1f),
                    style = MaterialTheme.typography.titleLarge, color = SgColors.TextPrimary)
                if (account == null || account.steamId.isNotBlank()) {
                    TextButton(onClick = {
                        haptic()
                        store.dismissLogin()
                        showPassword = false
                        showQr = !showQr
                    }) { Text(if (showQr) "用密码登录" else "用二维码登录") }
                }
            }
            Spacer(Modifier.height(16.dp))
            if (showQr) {
                SignInCode(store, account)
                return@Column
            }

            OutlinedTextField(
                value = username,
                onValueChange = { username = it.trim() },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Steam 账号名") },
                singleLine = true,
                enabled = !active,
                shape = RoundedCornerShape(14.dp),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Ascii,
                    imeAction = ImeAction.Next
                ),
                colors = fieldColors
            )
            Spacer(Modifier.height(12.dp))

            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("密码") },
                singleLine = true,
                enabled = !active,
                shape = RoundedCornerShape(14.dp),
                visualTransformation = if (showPassword) {
                    VisualTransformation.None
                } else {
                    PasswordVisualTransformation()
                },
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    imeAction = ImeAction.Done
                ),
                trailingIcon = {
                    IconButton(enabled = !active, onClick = {
                        haptic()
                        showPassword = !showPassword
                    }) {
                        Icon(
                            imageVector = if (showPassword) {
                                Icons.Rounded.VisibilityOff
                            } else {
                                Icons.Rounded.Visibility
                            },
                            contentDescription = if (showPassword) "隐藏密码" else "显示密码",
                            tint = SgColors.TextSecondary
                        )
                    }
                },
                colors = fieldColors
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                OptionCheckbox(
                    checked = savePassword,
                    onCheckedChange = {
                        haptic()
                        savePassword = it
                    },
                    enabled = !active
                )
                Text(
                    "在本机保存账号和密码",
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodySmall,
                    color = SgColors.TextPrimary
                )
                if (savedPassword.isNotEmpty()) {
                    Text(
                        "已保存密码",
                        style = MaterialTheme.typography.labelSmall,
                        color = SgColors.Secondary
                    )
                }
            }
            Spacer(Modifier.height(10.dp))

            if (active || errorText != null || !store.loginStatus.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = if (errorText != null && !active) {
                        SgColors.Danger.copy(alpha = 0.10f)
                    } else {
                        SgColors.SurfaceHigh
                    },
                    border = BorderStroke(
                        1.dp,
                        if (errorText != null && !active) {
                            SgColors.Danger.copy(alpha = 0.25f)
                        } else {
                            SgColors.OutlineSoft
                        }
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (active) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = SgColors.Primary
                            )
                        } else {
                            Icon(
                                imageVector = if (errorText != null) {
                                    Icons.Rounded.Warning
                                } else {
                                    Icons.Rounded.Lock
                                },
                                contentDescription = null,
                                tint = if (errorText != null) SgColors.Danger else SgColors.TextSecondary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            val status = store.loginStatus
                            if (!status.isNullOrBlank()) {
                                Text(
                                    status,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = SgColors.TextSecondary
                                )
                            }
                            if (errorText != null) {
                                if (!status.isNullOrBlank()) Spacer(Modifier.height(3.dp))
                                Text(
                                    errorText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (active) SgColors.TextSecondary else SgColors.Danger
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
            }

            Button(
                onClick = {
                    haptic()
                    showPassword = false
                    store.startLogin(
                        accountKey = account?.key,
                        username = username.trim(),
                        password = password,
                        savePassword = savePassword
                    )
                },
                enabled = !active && username.isNotBlank() && password.isNotBlank(),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = SgColors.Primary,
                    contentColor = SgColors.Background,
                    disabledContainerColor = SgColors.Primary.copy(alpha = 0.3f),
                    disabledContentColor = SgColors.Background.copy(alpha = 0.6f)
                )
            ) {
                Text(
                    if (active) "登录中…" else "登录",
                    fontWeight = FontWeight.SemiBold
                )
            }
            if (active) CancelLoginButton(store)
        }
    }
    if (embedded) {
        body()
    } else {
        ModalBottomSheet(
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            onDismissRequest = {
                store.dismissLogin()
                onDismiss()
            },
            containerColor = SgColors.Surface,
            contentColor = SgColors.TextPrimary,
            dragHandle = { BottomSheetDefaults.DragHandle(color = SgColors.Outline) }
        ) {
            body()
        }
    }
}

@Composable
private fun CancelLoginButton(store: GuardStore) {
    Spacer(Modifier.height(8.dp))
    OutlinedButton(
        onClick = store::dismissLogin,
        modifier = Modifier.fillMaxWidth().height(46.dp),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, SgColors.Outline),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = SgColors.TextSecondary)
    ) { Text("取消登录") }
}

@Composable
private fun LoginVerificationPanel(store: GuardStore) {
    val haptic = rememberLightHaptic()
    val verification = store.loginVerification
    if (verification == null || verification.remoteApproval) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = SgColors.SurfaceHigh,
            border = BorderStroke(1.dp, SgColors.OutlineSoft)
        ) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = SgColors.Primary)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (verification == null) {
                        Text(store.loginStatus.orEmpty(), color = SgColors.TextPrimary)
                    } else {
                        if (verification.deviceApproval) {
                            Text("在另一台设备上批准登录", color = SgColors.TextPrimary,
                                style = MaterialTheme.typography.titleMedium)
                        }
                        if (verification.emailLink) {
                            Text(if (verification.deviceApproval) "或点击 Steam 邮件中的确认链接" else "请点击 Steam 邮件中的确认链接",
                                color = SgColors.TextPrimary)
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
    }
    if (verification == null || verification.codeTypes.isEmpty()) return

    var type by remember(verification) { mutableStateOf(verification.codeTypes.first()) }
    val device = type == SteamApi.GUARD_DEVICE_CODE
    val label = if (device) "手机令牌验证码" else "邮箱验证码"
    val prefix = if (verification.remoteApproval) "或输入" else "请输入"
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("$prefix$label", modifier = Modifier.weight(1f), color = SgColors.TextPrimary,
            style = MaterialTheme.typography.titleMedium)
        if (verification.codeTypes.size > 1) {
            TextButton(enabled = !verification.submitting, onClick = {
                haptic()
                verification.codeError = null
                type = verification.codeTypes.first { it != type }
            }) { Text(if (device) "用邮箱验证" else "用手机令牌") }
        }
    }
    Spacer(Modifier.height(10.dp))
    var code by remember(verification, type) { mutableStateOf("") }
    // 失败后清空以便重输；重组、恢复界面和键盘完成键都不会重新提交。
    LaunchedEffect(verification, verification.codeError) {
        if (verification.codeError != null) code = ""
    }
    GuardCodeField(
        label = label,
        code = code,
        enabled = !verification.submitting,
        error = verification.codeError != null,
        onChange = { input ->
            if (!verification.submitting) {
                handleLoginCodeEdit(code, input, onChange = {
                    code = it
                    verification.codeError = null
                }, onComplete = {
                    haptic()
                    store.submitLoginEmailCode(verification, type, it)
                })
            }
        }
    )
    if (verification.submitting) {
        Box(Modifier.fillMaxWidth().padding(top = 12.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = SgColors.Primary)
        }
    }
    verification.codeError?.let { error ->
        Spacer(Modifier.height(8.dp))
        Text(error, color = SgColors.Danger, style = MaterialTheme.typography.bodySmall)
    }
}

internal fun handleLoginCodeEdit(previous: String, input: String, onChange: (String) -> Unit, onComplete: (String) -> Unit) {
    val next = normalizeLoginCode(previous, input)
    if (next == previous) return
    onChange(next)
    if (next.length == 5) onComplete(next)
}

internal fun normalizeLoginCode(previous: String, input: String): String {
    val text = input.filter { it in '0'..'9' || it in 'a'..'z' || it in 'A'..'Z' }.uppercase()
    return when {
        text.length <= 5 -> text
        // 已输入部分字符后再粘贴完整验证码，整组替换，不拼接新旧验证码。
        text.startsWith(previous) && text.length == previous.length + 5 -> text.takeLast(5)
        else -> previous
    }
}

@Composable
private fun GuardCodeField(
    label: String,
    code: String,
    enabled: Boolean,
    error: Boolean,
    onChange: (String) -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    // 同一个输入框负责键盘、退格和系统粘贴，五格只用来显示字符。
    BasicTextField(
        value = TextFieldValue(code, selection = TextRange(code.length)),
        onValueChange = { value -> onChange(value.text) },
        modifier = Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused }
            .semantics { contentDescription = label },
        enabled = enabled,
        singleLine = true,
        textStyle = MaterialTheme.typography.titleLarge.copy(color = Color.Transparent),
        cursorBrush = SolidColor(Color.Transparent),
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.Characters,
            keyboardType = KeyboardType.Ascii,
            imeAction = ImeAction.Done
        ),
        decorationBox = { input ->
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
                Row(Modifier.fillMaxWidth().clearAndSetSemantics {}, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    repeat(5) { index ->
                        val current = focused && index == code.length.coerceAtMost(4)
                        val borderColor = when {
                            error -> SgColors.Danger
                            current -> SgColors.Primary
                            else -> SgColors.Outline
                        }
                        Surface(
                            modifier = Modifier.weight(1f).height(56.dp),
                            shape = RoundedCornerShape(12.dp),
                            color = SgColors.SurfaceHigh,
                            border = BorderStroke(if (current) 2.dp else 1.dp, borderColor)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(code.getOrNull(index)?.toString().orEmpty(), color = SgColors.TextPrimary,
                                    style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
                input()
            }
        }
    )
}

@Composable
private fun SignInCode(store: GuardStore, account: Account?) {
    val haptic = rememberLightHaptic()
    val challenge = store.loginChallenge
    val bitmap = remember(challenge) {
        challenge?.let {
            val size = 640
            val matrix = QRCodeWriter().encode(it, BarcodeFormat.QR_CODE, size, size)
            val pixels = IntArray(size * size) { i -> if (matrix[i % size, i / size]) 0xff000000.toInt() else -1 }
            Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888).asImageBitmap()
        }
    }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        if (account != null) Text(account.accountName, color = SgColors.TextPrimary)
        Box(Modifier.size(224.dp), contentAlignment = Alignment.Center) {
            if (bitmap != null) Image(bitmap, "本机 Steam 登录二维码", Modifier.size(224.dp))
            else if (store.isLoginActive) CircularProgressIndicator()
            else Button(onClick = {
                haptic()
                store.startQrSignIn(account?.key)
            }) { Text("重新获取") }
        }
        Spacer(Modifier.height(16.dp))
        Text(store.loginError ?: store.loginStatus.orEmpty(), color = if (store.loginError != null)
            SgColors.Danger else SgColors.TextPrimary)
        Spacer(Modifier.height(6.dp))
        Text("仅批准你本人发起的登录 · ${SteamApi.DEVICE_NAME}",
            style = MaterialTheme.typography.bodySmall, color = SgColors.TextSecondary)
    }
}
