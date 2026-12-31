package com.dsh.steamguard

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

private const val REPO_URL = "https://github.com/wifi-001/SteamGuard"
private const val RELEASES_API = "https://api.github.com/repos/wifi-001/SteamGuard/releases/latest"
private const val AUTHOR_ID = "26023988"

private data class LatestRelease(val versionName: String, val url: String)

private sealed class UpdateState {
    data object Checking : UpdateState()
    data class Latest(val versionName: String) : UpdateState()
    data class Available(val versionName: String, val url: String) : UpdateState()
    data object Failed : UpdateState()
}

private enum class AboutDialogKind { License, Privacy, Disclaimer }

@Composable
internal fun AboutPage(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val haptic = rememberLightHaptic()
    val versionName = remember(context) {
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
        }.getOrDefault("")
    }
    var updateState by remember { mutableStateOf<UpdateState>(UpdateState.Checking) }
    var checkGeneration by remember { mutableStateOf(0) }
    var dialog by remember { mutableStateOf<AboutDialogKind?>(null) }

    LaunchedEffect(checkGeneration) {
        updateState = UpdateState.Checking
        val release = runCatching { fetchLatestRelease() }.getOrNull()
        updateState = when {
            release == null -> UpdateState.Failed
            isVersionNewer(release.versionName, versionName) ->
                UpdateState.Available(release.versionName, release.url)
            else -> UpdateState.Latest(release.versionName)
        }
    }

    BackHandler {
        haptic()
        onDismiss()
    }

    val openUrl: (String) -> Unit = { url ->
        runCatching { uriHandler.openUri(url) }.onFailure {
            Toast.makeText(context, "没有可用的浏览器", Toast.LENGTH_SHORT).show()
        }
    }
    val copyAuthor: () -> Unit = {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("小黑盒 ID", AUTHOR_ID))
        Toast.makeText(context, "已复制小黑盒 ID", Toast.LENGTH_SHORT).show()
    }

    val updateText = when (val state = updateState) {
        UpdateState.Checking -> "检查中…"
        is UpdateState.Latest -> "已是最新版本"
        is UpdateState.Available -> "发现新版本 v${state.versionName}"
        UpdateState.Failed -> "检查失败，点击重试"
    }
    val updateTint = when (updateState) {
        is UpdateState.Latest -> SgColors.Success
        is UpdateState.Available -> SgColors.Primary
        UpdateState.Failed -> SgColors.Warning
        UpdateState.Checking -> SgColors.TextSecondary
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(SgColors.Background, SgColors.BackgroundAlt)
                )
            )
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 6.dp, end = 16.dp, top = 8.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = {
                    haptic()
                    onDismiss()
                }) {
                    Icon(
                        Icons.Rounded.ArrowBack,
                        contentDescription = "返回",
                        tint = SgColors.TextPrimary
                    )
                }
                Text(
                    "关于",
                    style = MaterialTheme.typography.titleLarge,
                    color = SgColors.TextPrimary
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
            ) {
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "SteamGuard",
                        style = MaterialTheme.typography.titleLarge,
                        color = SgColors.TextPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = SgColors.Primary.copy(alpha = 0.12f),
                        border = BorderStroke(1.dp, SgColors.Primary.copy(alpha = 0.24f))
                    ) {
                        Text(
                            "v$versionName",
                            style = MaterialTheme.typography.labelSmall,
                            color = SgColors.Primary,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "本地优先的 Steam 令牌验证器与市场工具，使用 Kotlin 和 Jetpack Compose 构建。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = SgColors.TextSecondary
                )
                Spacer(Modifier.height(22.dp))

                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = SgColors.Surface,
                    border = BorderStroke(1.dp, SgColors.OutlineSoft),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column {
                        AboutRow(
                            icon = Icons.Rounded.Refresh,
                            title = "检查更新",
                            value = updateText,
                            valueColor = updateTint,
                            trailingIcon = if (updateState is UpdateState.Available) {
                                Icons.Rounded.OpenInNew
                            } else {
                                Icons.Rounded.ChevronRight
                            },
                            onClick = {
                                when (val state = updateState) {
                                    is UpdateState.Available -> openUrl(state.url)
                                    is UpdateState.Checking -> Unit
                                    else -> checkGeneration++
                                }
                            }
                        )
                        RowDivider()
                        AboutRow(
                            icon = Icons.Rounded.Public,
                            title = "源代码",
                            value = "wifi-001/SteamGuard",
                            trailingIcon = Icons.Rounded.OpenInNew,
                            onClick = { openUrl(REPO_URL) }
                        )
                        RowDivider()
                        AboutRow(
                            icon = Icons.Rounded.Person,
                            title = "作者",
                            value = "wifi",
                            trailingIcon = Icons.Rounded.OpenInNew,
                            onClick = { openUrl("https://github.com/wifi-001") }
                        )
                        RowDivider()
                        AboutRow(
                            icon = Icons.Rounded.ContentCopy,
                            title = "小黑盒",
                            value = AUTHOR_ID,
                            trailingIcon = Icons.Rounded.ContentCopy,
                            onClick = copyAuthor
                        )
                        RowDivider()
                        AboutRow(
                            icon = Icons.Rounded.VerifiedUser,
                            title = "开源许可",
                            value = "查看",
                            onClick = { dialog = AboutDialogKind.License }
                        )
                        RowDivider()
                        AboutRow(
                            icon = Icons.Rounded.Shield,
                            title = "隐私说明",
                            value = "查看",
                            onClick = { dialog = AboutDialogKind.Privacy }
                        )
                        RowDivider()
                        AboutRow(
                            icon = Icons.Rounded.Warning,
                            title = "使用声明",
                            value = "查看",
                            onClick = { dialog = AboutDialogKind.Disclaimer }
                        )
                    }
                }

                Spacer(Modifier.height(24.dp))
                Text(
                    "致谢",
                    style = MaterialTheme.typography.titleMedium,
                    color = SgColors.TextPrimary
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    "感谢 SteamTools、AnotherVaporAuth 等项目提供的参考与灵感。\n\n本应用基于 Kotlin、Jetpack Compose、OkHttp、ZXing、CameraX、reorderable 等开源项目构建。",
                    style = MaterialTheme.typography.bodySmall,
                    color = SgColors.TextSecondary
                )
                Spacer(Modifier.height(28.dp))
            }
        }
    }

    when (dialog) {
        AboutDialogKind.License -> AboutDialog(
            title = "开源许可",
            text = "SteamGuard 源码公开在 GitHub 供学习与交流，仓库目前没有附带独立的 LICENSE 文件。\n\nJetpack Compose、OkHttp、ZXing、CameraX、reorderable 等第三方组件遵循各自的开源许可证。\n\n其他参考项目遵循各自的开源许可。",
            onDismiss = { dialog = null }
        )
        AboutDialogKind.Privacy -> AboutDialog(
            title = "隐私说明",
            text = "本应用不运营自有服务器。账号、令牌密钥、密码与 maFile 内容仅保存在本机，并使用 Android Keystore 的 AES-GCM 加密；应用不会上传这些数据。\n\n应用会直接访问 Steam 官方接口（账号、市场与手机号验证等）以及 GitHub API（检查更新）。这些请求会向对应服务暴露常规网络信息，例如 IP 地址与 User-Agent，受对应服务的隐私政策约束。\n\n卸载应用或清除应用数据会删除本机保存的内容（已导出的 maFile 文件除外）。",
            onDismiss = { dialog = null }
        )
        AboutDialogKind.Disclaimer -> AboutDialog(
            title = "使用声明",
            text = "本应用是第三方开源工具，与 Valve Corporation 无任何关联，未获得 Valve 的认可或授权。Steam、Steam Guard、CS2、Dota 2 等名称与标识为其各自权利人的商标。\n\n应用按“现状”提供，不保证市场数据、登录或交易结果准确无误。使用本工具产生的账号、资金或交易风险由使用者自行承担；请遵守 Steam 用户协议及所在地法律法规。",
            onDismiss = { dialog = null }
        )
        null -> Unit
    }
}

@Composable
private fun RowDivider() {
    HorizontalDivider(
        thickness = 1.dp,
        color = SgColors.OutlineSoft
    )
}

@Composable
private fun AboutRow(
    icon: ImageVector,
    title: String,
    value: String? = null,
    valueColor: Color = SgColors.TextSecondary,
    trailingIcon: ImageVector = Icons.Rounded.ChevronRight,
    onClick: () -> Unit
) {
    val haptic = rememberLightHaptic()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClickLabel = title) {
                haptic()
                onClick()
            }
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = SgColors.Primary,
            modifier = Modifier.size(22.dp)
        )
        Spacer(Modifier.width(14.dp))
        Text(
            title,
            style = MaterialTheme.typography.titleSmall,
            color = SgColors.TextPrimary,
            modifier = Modifier.weight(1f)
        )
        if (value != null) {
            Text(
                value,
                style = MaterialTheme.typography.labelMedium,
                color = valueColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 170.dp)
            )
            Spacer(Modifier.width(6.dp))
        }
        Icon(
            imageVector = trailingIcon,
            contentDescription = null,
            tint = SgColors.TextSecondary,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
private fun AboutDialog(
    title: String,
    text: String,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                color = SgColors.TextPrimary
            )
        },
        text = {
            Text(
                text,
                style = MaterialTheme.typography.bodySmall,
                color = SgColors.TextSecondary
            )
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("关闭", fontWeight = FontWeight.SemiBold)
            }
        }
    )
}

private suspend fun fetchLatestRelease(): LatestRelease? = withContext(Dispatchers.IO) {
    val client = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .callTimeout(12, TimeUnit.SECONDS)
        .build()
    val request = Request.Builder()
        .url(RELEASES_API)
        .header("Accept", "application/vnd.github+json")
        .header("User-Agent", "SteamGuard-Android")
        .build()
    client.newCall(request).execute().use { response ->
        if (!response.isSuccessful) return@withContext null
        val json = JSONObject(response.body?.string().orEmpty())
        val tag = json.optString("tag_name").takeIf { it.isNotBlank() } ?: return@withContext null
        val url = json.optString("html_url").takeIf { it.isNotBlank() }
            ?: "https://github.com/wifi-001/SteamGuard/releases/latest"
        LatestRelease(tag.removePrefix("v").removePrefix("V"), url)
    }
}

private fun isVersionNewer(latest: String, current: String): Boolean {
    val latestParts = Regex("\\d+").findAll(latest).map { it.value.toIntOrNull() ?: 0 }.toList()
    val currentParts = Regex("\\d+").findAll(current).map { it.value.toIntOrNull() ?: 0 }.toList()
    for (index in 0 until maxOf(latestParts.size, currentParts.size)) {
        val latestPart = latestParts.getOrElse(index) { 0 }
        val currentPart = currentParts.getOrElse(index) { 0 }
        if (latestPart != currentPart) return latestPart > currentPart
    }
    return false
}
