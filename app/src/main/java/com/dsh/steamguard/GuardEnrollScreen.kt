package com.dsh.steamguard

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

internal enum class GuardEnrollMode { ADD, MIGRATE }

private enum class EnrollStep {
    LOADING, UNAVAILABLE, ADD_ACTIVATION, MIGRATE_INTRO, MIGRATE_CODE,
    PHONE_FORM, PHONE_EMAIL_WAIT, PHONE_SMS, DONE
}

private enum class PhonePurpose { ADD, MIGRATE }

private data class PendingAdd(
    val result: AddAuthenticatorResult,
    val deviceId: String,
    val accountKey: String
)

@Composable
internal fun GuardEnrollPage(
    store: GuardStore,
    account: Account,
    mode: GuardEnrollMode,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val controller = remember(account.key, mode) {
        GuardEnrollController(store, account, mode, scope)
    }
    LaunchedEffect(controller) { controller.begin() }
    BackHandler(enabled = true) {
        controller.goBack(onDismiss)
    }
    val title = when {
        controller.step == EnrollStep.PHONE_FORM ||
            controller.step == EnrollStep.PHONE_EMAIL_WAIT ||
            controller.step == EnrollStep.PHONE_SMS -> "绑定手机号"
        mode == GuardEnrollMode.ADD -> "添加验证器"
        else -> "迁移验证器"
    }
    Surface(modifier = Modifier.fillMaxSize(), color = SgColors.Background) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 4.dp, end = 16.dp, top = 8.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = { controller.goBack(onDismiss) },
                    enabled = !controller.busy
                ) {
                    Icon(
                        Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "返回",
                        tint = if (controller.busy) SgColors.TextSecondary else SgColors.TextPrimary
                    )
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        title,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = SgColors.TextPrimary
                    )
                    Text(
                        if (mode == GuardEnrollMode.ADD) "Steam Guard 手机令牌" else "Steam Guard 迁移",
                        style = MaterialTheme.typography.labelMedium,
                        color = SgColors.TextSecondary
                    )
                }
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Spacer(Modifier.height(4.dp))
                    controller.error?.let { message ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = SgColors.Danger.copy(alpha = 0.12f),
                            border = BorderStroke(1.dp, SgColors.Danger.copy(alpha = 0.25f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Icon(
                                    Icons.Rounded.Warning,
                                    contentDescription = null,
                                    tint = SgColors.Danger,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    message,
                                    color = SgColors.Danger,
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        }
                    }
                    EnrollContent(controller, onDismiss)
                    Spacer(Modifier.height(24.dp))
                }
            }
        }
    }
    if (controller.completionCode != null) {
        RecoveryCodeDialog(
            code = controller.completionCode.orEmpty(),
            onDismiss = controller::dismissCompletionDialog
        )
    }
}

@Composable
private fun EnrollContent(controller: GuardEnrollController, onDismiss: () -> Unit) {
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(controller.step, controller.migrateWaitUntil) {
        if (controller.step == EnrollStep.MIGRATE_INTRO) {
            while (controller.migrateWaitUntil > System.currentTimeMillis()) {
                nowMs = System.currentTimeMillis()
                delay(500)
            }
            nowMs = System.currentTimeMillis()
        }
    }
    val waitSeconds = ((controller.migrateWaitUntil - nowMs + 999L) / 1000L).coerceAtLeast(0L)
    when (controller.step) {
        EnrollStep.LOADING -> EnrollLoading(controller.progress)
        EnrollStep.UNAVAILABLE -> {
            EnrollHero(
                Icons.Rounded.Warning,
                "无法继续",
                "请根据上方提示处理后重试，或返回账号页选择其他方式。"
            )
            EnrollPrimaryButton(text = "返回", onClick = onDismiss, enabled = !controller.busy)
        }
        EnrollStep.ADD_ACTIVATION -> {
            EnrollHero(
                Icons.Rounded.Shield,
                "激活验证器",
                "输入 Steam 发送到邮箱或手机的激活验证码"
            )
            controller.note?.let { EnrollNotice(Icons.Rounded.Email, it) }
            EnrollCodeInput(
                value = controller.activationCode,
                onValueChange = controller::onActivationCodeChange,
                placeholder = "激活验证码",
                enabled = !controller.busy
            )
            EnrollPrimaryButton(
                text = "完成激活",
                onClick = controller::submitActivation,
                enabled = !controller.busy && controller.activationCode.isNotBlank()
            )
        }
        EnrollStep.MIGRATE_INTRO -> {
            EnrollHero(
                Icons.Rounded.SwapHoriz,
                "迁移 Steam 令牌",
                "把当前 Steam 令牌迁移到本机"
            )
            EnrollNotice(
                Icons.Rounded.Warning,
                "旧设备上的 Steam 令牌会失效，并会触发 2 天交易与市场限制。请确认能接收当前绑定手机的短信验证码。",
                SgColors.Danger
            )
            EnrollCard {
                Text(
                    "迁移步骤",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = SgColors.TextPrimary
                )
                Spacer(Modifier.height(10.dp))
                EnrollStepLine(1, "确认手机号可接收短信")
                EnrollStepLine(2, "输入 Steam 发送的验证码")
                EnrollStepLine(3, "保存新的恢复码")
            }
            if (waitSeconds > 0L) {
                EnrollNotice(
                    Icons.Rounded.Schedule,
                    "手机号绑定成功，请等待 $waitSeconds 秒后再开始迁移。"
                )
            }
            controller.note?.let { EnrollNotice(Icons.Rounded.PhoneAndroid, it) }
            EnrollPrimaryButton(
                text = "开始迁移",
                onClick = controller::startMigrate,
                enabled = !controller.busy && waitSeconds <= 0L
            )
            if (controller.phoneBound == false) {
                EnrollSecondaryButton(
                    text = "绑定或更换手机号",
                    onClick = controller::bindPhoneForMigrate,
                    enabled = !controller.busy && waitSeconds <= 0L
                )
            }
        }
        EnrollStep.MIGRATE_CODE -> {
            EnrollHero(
                Icons.Rounded.PhoneAndroid,
                "输入迁移验证码",
                "Steam 已向你的手机发送短信验证码"
            )
            controller.note?.let { EnrollNotice(Icons.Rounded.Sms, it) }
            EnrollCodeInput(
                value = controller.smsCode,
                onValueChange = controller::onSmsCodeChange,
                placeholder = "短信验证码",
                enabled = !controller.busy,
                numeric = true
            )
            EnrollPrimaryButton(
                text = "迁移验证器",
                onClick = controller::submitMigrateCode,
                enabled = !controller.busy && controller.smsCode.isNotBlank()
            )
            EnrollSecondaryButton(
                text = "重新发送验证码",
                onClick = controller::startMigrate,
                enabled = !controller.busy
            )
        }
        EnrollStep.PHONE_FORM -> {
            EnrollHero(
                Icons.Rounded.PhoneAndroid,
                "绑定手机号",
                "绑定后用于接收 Steam 验证短信"
            )
            controller.note?.let { EnrollNotice(Icons.Rounded.PhoneAndroid, it) }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                EnrollCodeInput(
                    value = controller.countryCode,
                    onValueChange = controller::onCountryCodeChange,
                    placeholder = "区号",
                    enabled = !controller.busy,
                    numeric = true,
                    modifier = Modifier.width(96.dp)
                )
                EnrollCodeInput(
                    value = controller.phoneNumber,
                    onValueChange = controller::onPhoneNumberChange,
                    placeholder = "手机号（不含区号）",
                    enabled = !controller.busy,
                    numeric = true,
                    modifier = Modifier.weight(1f)
                )
            }
            EnrollPrimaryButton(
                text = "下一步",
                onClick = controller::submitPhone,
                enabled = !controller.busy &&
                    controller.countryCode.isNotBlank() &&
                    controller.phoneNumber.length >= 5
            )
        }
        EnrollStep.PHONE_EMAIL_WAIT -> {
            EnrollHero(
                Icons.Rounded.Email,
                "确认邮箱",
                "Steam 已向 ${controller.phoneEmail} 发送确认邮件"
            )
            EnrollNotice(
                Icons.Rounded.Email,
                "打开邮件并点击确认链接，完成后点击下方按钮继续。"
            )
            EnrollPrimaryButton(
                text = "我已完成邮箱确认",
                onClick = controller::confirmPhoneEmail,
                enabled = !controller.busy
            )
        }
        EnrollStep.PHONE_SMS -> {
            EnrollHero(
                Icons.Rounded.Sms,
                "验证手机号",
                "输入发送到手机的短信验证码"
            )
            controller.note?.let { EnrollNotice(Icons.Rounded.Sms, it) }
            EnrollCodeInput(
                value = controller.smsCode,
                onValueChange = controller::onSmsCodeChange,
                placeholder = "短信验证码",
                enabled = !controller.busy,
                numeric = true
            )
            EnrollPrimaryButton(
                text = "验证",
                onClick = controller::submitPhoneSms,
                enabled = !controller.busy && controller.smsCode.isNotBlank()
            )
        }
        EnrollStep.DONE -> {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Spacer(Modifier.height(24.dp))
                Box(
                    modifier = Modifier
                        .size(76.dp)
                        .background(SgColors.Primary.copy(alpha = 0.14f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = SgColors.Primary,
                        modifier = Modifier.size(42.dp)
                    )
                }
                Spacer(Modifier.height(18.dp))
                Text(
                    "验证器已保存",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = SgColors.TextPrimary
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "返回账号页即可查看动态验证码。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = SgColors.TextSecondary,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(26.dp))
                EnrollPrimaryButton(text = "完成", onClick = onDismiss)
            }
        }
    }
}

@Composable
private fun EnrollLoading(progress: String?) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.height(56.dp))
        Box(
            modifier = Modifier
                .size(72.dp)
                .background(SgColors.Primary.copy(alpha = 0.12f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(34.dp),
                strokeWidth = 2.5.dp,
                color = SgColors.Primary
            )
        }
        Spacer(Modifier.height(18.dp))
        Text(
            progress ?: "正在处理…",
            style = MaterialTheme.typography.bodyLarge,
            color = SgColors.TextSecondary,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun EnrollHero(icon: ImageVector, title: String, subtitle: String) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.height(10.dp))
        Box(
            modifier = Modifier
                .size(70.dp)
                .background(SgColors.Primary.copy(alpha = 0.12f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = SgColors.Primary, modifier = Modifier.size(34.dp))
        }
        Spacer(Modifier.height(14.dp))
        Text(
            title,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            color = SgColors.TextPrimary,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(6.dp))
        Text(
            subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = SgColors.TextSecondary,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun EnrollCard(content: @Composable () -> Unit) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = SgColors.Surface,
        border = BorderStroke(1.dp, SgColors.OutlineSoft),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            content()
        }
    }
}

@Composable
private fun EnrollNotice(icon: ImageVector, text: String, tint: Color = SgColors.Primary) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = tint.copy(alpha = 0.10f),
        border = BorderStroke(1.dp, tint.copy(alpha = 0.22f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(13.dp),
            verticalAlignment = Alignment.Top
        ) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(9.dp))
            Text(
                text,
                style = MaterialTheme.typography.bodyMedium,
                color = SgColors.TextPrimary
            )
        }
    }
}

@Composable
private fun EnrollStepLine(index: Int, text: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(24.dp)
                .background(SgColors.Primary.copy(alpha = 0.16f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Text(
                index.toString(),
                style = MaterialTheme.typography.labelSmall,
                color = SgColors.Primary,
                fontWeight = FontWeight.SemiBold
            )
        }
        Spacer(Modifier.width(10.dp))
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            color = SgColors.TextSecondary
        )
    }
}

@Composable
private fun EnrollCodeInput(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    enabled: Boolean,
    numeric: Boolean = false,
    modifier: Modifier = Modifier
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        placeholder = { Text(placeholder) },
        singleLine = true,
        enabled = enabled,
        shape = RoundedCornerShape(14.dp),
        textStyle = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
        keyboardOptions = KeyboardOptions(
            keyboardType = if (numeric) KeyboardType.Number else KeyboardType.Ascii,
            capitalization = if (numeric) {
                KeyboardCapitalization.None
            } else {
                KeyboardCapitalization.Characters
            }
        ),
        modifier = modifier.fillMaxWidth()
    )
}

@Composable
private fun EnrollPrimaryButton(text: String, onClick: () -> Unit, enabled: Boolean = true) {
    val haptic = rememberLightHaptic()
    Button(
        onClick = {
            if (text != "返回" && text != "取消") haptic()
            onClick()
        },
        enabled = enabled,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 50.dp),
        shape = RoundedCornerShape(14.dp)
    ) {
        Text(text, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun EnrollSecondaryButton(text: String, onClick: () -> Unit, enabled: Boolean = true) {
    val haptic = rememberLightHaptic()
    OutlinedButton(
        onClick = {
            if (text != "返回" && text != "取消") haptic()
            onClick()
        },
        enabled = enabled,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 50.dp),
        shape = RoundedCornerShape(14.dp)
    ) {
        Text(text, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun RecoveryCodeDialog(code: String, onDismiss: () -> Unit) {
    val haptic = rememberLightHaptic()
    val context = LocalContext.current
    var copied by remember(code) { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = {},
        title = {
            Text("请保存恢复码", fontWeight = FontWeight.SemiBold)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    "恢复码用于将来移除或恢复 Steam 令牌，Steam 之后不会再次显示。请立即复制并妥善保存。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = SgColors.TextSecondary
                )
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = SgColors.Surface,
                    border = BorderStroke(1.dp, SgColors.OutlineSoft),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    SelectionContainer {
                        Text(
                            text = code.ifBlank {
                                "Steam 未返回恢复码，请前往 Steam 账号安全页查看。"
                            },
                            modifier = Modifier.padding(14.dp),
                            style = MaterialTheme.typography.bodyLarge,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.SemiBold,
                            color = SgColors.TextPrimary
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                haptic()
                onDismiss()
            }) {
                Text("我已保存")
            }
        },
        dismissButton = {
            OutlinedButton(
                onClick = {
                    haptic()
                    copyRecoveryCode(context, code)
                    copied = true
                },
                enabled = code.isNotBlank()
            ) {
                Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (copied) "已复制" else "复制恢复码")
            }
        }
    )
}

private fun copyRecoveryCode(context: Context, code: String) {
    val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    manager.setPrimaryClip(ClipData.newPlainText("Steam 恢复码", code))
    Toast.makeText(context, "恢复码已复制", Toast.LENGTH_SHORT).show()
}

private class GuardEnrollController(
    private val store: GuardStore,
    private val account: Account,
    private val mode: GuardEnrollMode,
    private val scope: CoroutineScope
) {
    var step by mutableStateOf(EnrollStep.LOADING)
        private set
    var busy by mutableStateOf(false)
        private set
    var progress by mutableStateOf<String?>(null)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var note by mutableStateOf<String?>(null)
        private set
    var activationCode by mutableStateOf("")
        private set
    var smsCode by mutableStateOf("")
        private set
    var phoneNumber by mutableStateOf("")
        private set
    var countryCode by mutableStateOf("86")
        private set
    var migrateWaitUntil by mutableLongStateOf(0L)
        private set
    var phoneEmail by mutableStateOf("")
        private set
    var phoneBound by mutableStateOf<Boolean?>(null)
        private set
    var completionCode by mutableStateOf<String?>(null)
        private set
    private var pendingAdd by mutableStateOf<PendingAdd?>(null)
    private var phonePurpose = PhonePurpose.ADD

    fun dismissCompletionDialog() {
        completionCode = null
    }

    fun goBack(onDismiss: () -> Unit) {
        if (busy) return
        when (step) {
            EnrollStep.PHONE_FORM, EnrollStep.PHONE_EMAIL_WAIT, EnrollStep.PHONE_SMS -> {
                if (phonePurpose == PhonePurpose.MIGRATE) {
                    phoneEmail = ""
                    phoneNumber = ""
                    smsCode = ""
                    error = null
                    note = null
                    step = EnrollStep.MIGRATE_INTRO
                } else if (step == EnrollStep.PHONE_FORM) {
                    onDismiss()
                } else {
                    phoneEmail = ""
                    smsCode = ""
                    error = null
                    note = "该账号尚未绑定手机号，请先绑定后再添加验证器。"
                    step = EnrollStep.PHONE_FORM
                }
            }
            EnrollStep.MIGRATE_CODE -> {
                smsCode = ""
                error = null
                note = null
                step = EnrollStep.MIGRATE_INTRO
            }
            else -> onDismiss()
        }
    }

    fun begin() {
        launchAction("正在检查账号状态…") {
            val steamId = account.steamId.toLongOrNull()
                ?: throw IllegalStateException("缺少 Steam ID，请返回账号页重新登录。")
            val status = guardCall { acc ->
                GuardEnrollmentApi.queryStatus(acc.accessToken, steamId)
            }
            val hasGuard = status.hasGuard
                ?: throw IllegalStateException("无法读取 Steam 验证器状态，请稍后重试。")
            if (mode == GuardEnrollMode.ADD) {
                if (hasGuard) {
                    error = "该账号已启用 Steam 令牌，请改用“迁移验证器”。"
                    step = EnrollStep.UNAVAILABLE
                    return@launchAction
                }
                addAuthenticatorNow()
            } else {
                if (!hasGuard) {
                    error = "该账号当前没有可迁移的 Steam 令牌，请先使用“添加验证器”。"
                    step = EnrollStep.UNAVAILABLE
                    return@launchAction
                }
                step = EnrollStep.MIGRATE_INTRO
                checkPhoneBound()
            }
        }
    }

    private fun checkPhoneBound() {
        scope.launch {
            phoneBound = runCatching {
                store.withSession(
                    hint = "检查手机号绑定状态",
                    expectedKey = account.key
                ) { acc ->
                    GuardEnrollmentApi.accountPhoneStatus(acc.accessToken)
                }
            }.getOrNull()
        }
    }

    fun onActivationCodeChange(value: String) {
        activationCode = value.filter { it.isLetterOrDigit() }.uppercase(Locale.ROOT).take(12)
    }

    fun onSmsCodeChange(value: String) {
        smsCode = value.filter { it.isLetterOrDigit() }.uppercase(Locale.ROOT).take(10)
    }

    fun onCountryCodeChange(value: String) {
        countryCode = value.filter { it.isDigit() }.take(4)
    }

    fun onPhoneNumberChange(value: String) {
        phoneNumber = value.filter { it.isDigit() }.take(15)
    }

    fun submitActivation() {
        val pending = pendingAdd ?: return
        if (activationCode.isBlank()) {
            error = "请输入激活验证码。"
            return
        }
        launchAction("正在完成验证器激活…") {
            guardCall { acc ->
                val result = GuardEnrollmentApi.finalizeActivation(
                    accessToken = acc.accessToken,
                    steamId = acc.steamId,
                    activationCode = activationCode.trim(),
                    sharedSecret = pending.result.sharedSecret,
                    initialServerTime = pending.result.serverTime
                )
                if (!result.success) {
                    throw IllegalStateException(
                        result.message ?: "Steam 尚未完成验证器激活，请稍后重试。"
                    )
                }
                val raw = buildEnrolledRaw(
                    acc,
                    EnrollGuardData(
                        sharedSecret = pending.result.sharedSecret,
                        identitySecret = pending.result.identitySecret,
                        secret1 = pending.result.secret1,
                        serialNumber = pending.result.serialNumber,
                        revocationCode = pending.result.revocationCode,
                        uri = pending.result.uri,
                        serverTime = pending.result.serverTime,
                        accountName = pending.result.accountName.ifBlank { acc.accountName },
                        tokenGid = pending.result.tokenGid,
                        deviceId = pending.deviceId,
                        status = pending.result.status.takeIf { it > 0 } ?: 1,
                        steamId = acc.steamId
                    )
                )
                store.installGuard(acc, raw).getOrThrow()
                completionCode = pending.result.revocationCode
            }
            pendingAdd = null
            step = EnrollStep.DONE
            note = null
        }
    }

    fun bindPhoneForMigrate() {
        openPhoneForm(PhonePurpose.MIGRATE)
    }

    private fun openPhoneForm(purpose: PhonePurpose) {
        phonePurpose = purpose
        phoneEmail = ""
        phoneNumber = ""
        countryCode = "86"
        step = EnrollStep.PHONE_FORM
        error = null
        note = if (purpose == PhonePurpose.ADD) {
            "该账号尚未绑定手机号，请先绑定后再添加验证器。"
        } else {
            null
        }
    }

    fun submitPhone() {
        if (countryCode.isBlank() || phoneNumber.length < 5) {
            error = "请输入正确的国家代码和手机号。"
            return
        }
        launchAction("正在绑定手机号…") {
            val result = guardCall { acc ->
                GuardEnrollmentApi.setAccountPhoneNumber(
                    acc.accessToken,
                    phoneNumber,
                    countryCode
                )
            }
            if (result.email.isBlank()) {
                throw IllegalStateException("Steam 未返回邮箱确认信息，请先在 Steam 中验证邮箱地址。")
            }
            phoneEmail = result.email
            step = EnrollStep.PHONE_EMAIL_WAIT
            note = null
        }
    }

    fun confirmPhoneEmail() {
        launchAction("正在检查邮箱确认状态…") {
            val waiting = guardCall { acc ->
                GuardEnrollmentApi.isWaitingForEmailConfirmation(acc.accessToken)
            }
            if (waiting.awaiting) {
                note = "仍在等待邮箱确认，请点击邮件里的确认链接后再试。"
                return@launchAction
            }
            guardCall { acc ->
                GuardEnrollmentApi.sendPhoneVerificationCode(acc.accessToken)
            }
            smsCode = ""
            step = EnrollStep.PHONE_SMS
            note = "请输入发送到手机的短信验证码。"
        }
    }

    fun submitPhoneSms() {
        if (smsCode.isBlank()) {
            error = "请输入短信验证码。"
            return
        }
        launchAction("正在验证手机号…") {
            guardCall { acc ->
                GuardEnrollmentApi.verifyAccountPhoneWithCode(acc.accessToken, smsCode.trim())
            }
            when (phonePurpose) {
                PhonePurpose.ADD -> addAuthenticatorNow()
                PhonePurpose.MIGRATE -> {
                    phoneBound = true
                    migrateWaitUntil = System.currentTimeMillis() + 30_000L
                    step = EnrollStep.MIGRATE_INTRO
                    note = "手机号已绑定，请等待 30 秒后再开始迁移。"
                }
            }
        }
    }

    fun startMigrate() {
        launchAction("正在发起迁移…") {
            guardCall { acc ->
                GuardEnrollmentApi.removeAuthenticatorViaChallengeStart(acc.accessToken)
            }
            smsCode = ""
            step = EnrollStep.MIGRATE_CODE
            note = null
        }
    }

    fun submitMigrateCode() {
        if (smsCode.isBlank()) {
            error = "请输入短信验证码。"
            return
        }
        launchAction("正在迁移验证器…") {
            guardCall { acc ->
                val replacement = GuardEnrollmentApi.removeAuthenticatorViaChallengeContinue(
                    acc.accessToken,
                    smsCode.trim()
                ) ?: throw IllegalStateException("验证码错误或迁移失败，请重新获取验证码。")
                if (replacement.sharedSecret.isBlank() || replacement.identitySecret.isBlank()) {
                    throw IllegalStateException("Steam 未返回完整的新令牌数据，请稍后重试。")
                }
                val raw = buildEnrolledRaw(
                    acc,
                    EnrollGuardData(
                        sharedSecret = replacement.sharedSecret,
                        identitySecret = replacement.identitySecret,
                        secret1 = replacement.secret1,
                        serialNumber = replacement.serialNumber,
                        revocationCode = replacement.revocationCode,
                        uri = replacement.uri,
                        serverTime = replacement.serverTime.takeIf { it > 0L } ?: store.now(),
                        accountName = replacement.accountName.ifBlank { acc.accountName },
                        tokenGid = replacement.tokenGid,
                        deviceId = newEnrollDeviceId(),
                        status = replacement.status.takeIf { it > 0 } ?: 1,
                        steamId = acc.steamId
                    )
                )
                store.installGuard(acc, raw).getOrThrow()
                completionCode = replacement.revocationCode
            }
            step = EnrollStep.DONE
            note = null
        }
    }

    private suspend fun addAuthenticatorNow() {
        step = EnrollStep.LOADING
        note = null
        val deviceId = newEnrollDeviceId()
        val result = guardCall { acc ->
            GuardEnrollmentApi.addAuthenticator(
                accessToken = acc.accessToken,
                steamId = acc.steamId,
                deviceId = deviceId,
                authenticatorTime = store.now()
            )
        }
        when (result.status) {
            2 -> {
                step = EnrollStep.PHONE_FORM
                phonePurpose = PhonePurpose.ADD
                phoneEmail = ""
                phoneNumber = ""
                countryCode = "86"
                note = "该账号尚未绑定手机号，请先绑定后再添加验证器。"
                return
            }
            29 -> {
                error = "该账号已启用 Steam 令牌，请改用“迁移验证器”。"
                step = EnrollStep.UNAVAILABLE
                return
            }
        }
        if (result.sharedSecret.isBlank()) {
            error = "Steam 未返回验证器密钥，请稍后重试。"
            step = EnrollStep.UNAVAILABLE
            return
        }
        pendingAdd = PendingAdd(result, deviceId, account.key)
        activationCode = ""
        step = EnrollStep.ADD_ACTIVATION
        note = activationHint(result)
    }

    private fun activationHint(result: AddAuthenticatorResult): String = when (result.nextStep) {
        2 -> "请输入发送到手机的短信验证码。"
        3 -> "请输入发送到邮箱的验证码。"
        4 -> "请先在邮箱中确认验证请求，再重试添加。"
        else -> when {
            result.phoneNumberHint.isNotBlank() ->
                "请输入发送到 ${result.phoneNumberHint} 的验证码。"
            else -> "请输入 Steam 发送到邮箱或手机的激活验证码。"
        }
    }

    private suspend fun <T> guardCall(block: suspend (Account) -> T): T =
        store.withSession(hint = "设置 Steam 验证器", expectedKey = account.key, block = block)

    private fun launchAction(progressText: String? = null, block: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        progress = progressText
        scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message?.takeIf { it.isNotBlank() } ?: "操作失败，请重试。"
                if (step == EnrollStep.LOADING) step = EnrollStep.UNAVAILABLE
            } finally {
                busy = false
                progress = null
            }
        }
    }
}
