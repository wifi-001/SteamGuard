package com.dsh.steamguard

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ExitToApp
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun rememberSteamNow(store: GuardStore): Long {
    var now by remember { mutableLongStateOf(store.now()) }
    LaunchedEffect(store) {
        while (isActive) {
            now = store.now()
            delay(1000 - (System.currentTimeMillis() % 1000))
        }
    }
    return now
}

internal enum class AccountUiStatus(val color: Color, val pill: String) {
    LOGGED_IN(SgColors.Success, "在线"),
    LOCAL_ONLY(SgColors.Warning, "仅本地令牌"),
    EXPIRED(SgColors.Danger, "登录失效"),
    RECHECK(SgColors.Warning, "需要重新验证"),
    CHECKING(SgColors.TextSecondary, "正在验证"),
    UNCHECKED(SgColors.TextSecondary, "待验证");

    val needsLogin: Boolean get() = this == LOCAL_ONLY || this == EXPIRED
}

internal fun accountUiStatus(label: String): AccountUiStatus = when (label) {
    "已登录" -> AccountUiStatus.LOGGED_IN
    "仅本地令牌" -> AccountUiStatus.LOCAL_ONLY
    "登录失效" -> AccountUiStatus.EXPIRED
    "需要重新验证" -> AccountUiStatus.RECHECK
    "正在验证" -> AccountUiStatus.CHECKING
    else -> AccountUiStatus.UNCHECKED
}

@Composable
internal fun AccountAvatar(account: Account?, status: AccountUiStatus?, size: Dp, onClick: (() -> Unit)? = null) {
    // 未登录时不向头像服务查询 Steam 资料。
    SteamAvatar(
        account = account,
        loadRemote = status == AccountUiStatus.LOGGED_IN,
        size = size,
        statusColor = status?.color,
        onClick = onClick
    )
}

@Composable
internal fun SessionPill(status: AccountUiStatus) {
    val color = status.color
    Surface(shape = RoundedCornerShape(50), color = color.copy(alpha = 0.12f)) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(color)
            )
            Spacer(Modifier.width(6.dp))
            Text(status.pill, style = MaterialTheme.typography.labelSmall, color = color)
        }
    }
}

fun confirmationTypeColor(type: Int): Color = when (type) {
    2 -> SgColors.Primary
    3 -> SgColors.Secondary
    5, 6 -> SgColors.Warning
    else -> SgColors.TextSecondary
}

@Composable
fun TypeBadge(type: Int) {
    val color = confirmationTypeColor(type)
    Surface(shape = RoundedCornerShape(50), color = color.copy(alpha = 0.12f)) {
        Text(
            text = confirmationTypeLabel(type),
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            style = MaterialTheme.typography.labelSmall,
            color = color
        )
    }
}

fun typeIcon(type: Int): ImageVector = when (type) {
    2 -> Icons.Rounded.SwapHoriz
    3 -> Icons.Rounded.Storefront
    4 -> Icons.AutoMirrored.Rounded.ExitToApp
    5 -> Icons.Rounded.PhoneAndroid
    6 -> Icons.Rounded.Lock
    else -> Icons.Rounded.VerifiedUser
}

@Composable
fun ConfirmationIcon(url: String, type: Int, size: Dp = 48.dp, zoom: Float = 1f) {
    val context = LocalContext.current
    val bitmap by produceState<ImageBitmap?>(
        initialValue = RemoteImageCache.cached(url)?.asImageBitmap(),
        key1 = url
    ) {
        value = if (url.isBlank()) {
            null
        } else {
            RemoteImageCache.load(context, url)?.asImageBitmap()
        }
    }
    val modifier = Modifier
        .size(size)
        .clip(RoundedCornerShape(14.dp))
        .graphicsLayer(scaleX = zoom, scaleY = zoom)
    val loaded = bitmap
    if (loaded != null) {
        Image(
            bitmap = loaded,
            contentDescription = null,
            modifier = modifier,
            contentScale = ContentScale.Crop
        )
    } else {
        Box(
            modifier = modifier.background(SgColors.SurfaceHigh),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = typeIcon(type),
                contentDescription = null,
                tint = confirmationTypeColor(type),
                modifier = Modifier.size(size * 0.5f)
            )
        }
    }
}

fun formatTime(epochSeconds: Long): String {
    return runCatching {
        val formatter = DateTimeFormatter.ofPattern("MM-dd HH:mm")
        formatter.format(Instant.ofEpochSecond(epochSeconds).atZone(ZoneId.systemDefault()))
    }.getOrDefault("")
}
