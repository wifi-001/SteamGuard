package com.dsh.steamguard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

internal enum class LoginNoticeKind(val title: String, val action: String, val icon: ImageVector) {
    SIGN_IN("尚未登录 Steam", "登录", Icons.Rounded.Person),
    EXPIRED("Steam 登录已失效", "重新登录", Icons.Rounded.Lock),
    NETWORK("暂时无法连接 Steam", "重试", Icons.Rounded.CloudOff)
}

// 待验证、正在验证、可静默续期的账号仍走原页面加载流程。
internal fun needsLoginNotice(store: GuardStore): Boolean {
    val account = store.currentAccount ?: return false
    return accountUiStatus(store.accountStatusLabel(account)).needsLogin
}

internal fun loginNoticeKind(store: GuardStore, networkError: Boolean): LoginNoticeKind? {
    val account = store.currentAccount ?: return null
    if (!needsLoginNotice(store)) return if (networkError) LoginNoticeKind.NETWORK else null
    // 仅导入本地令牌的账号也可能被标为 EXPIRED，但从未有过登录会话。
    return if (store.sessionStatus == SessionStatus.EXPIRED &&
        (account.accessToken.isNotBlank() || account.refreshToken.isNotBlank())
    ) LoginNoticeKind.EXPIRED else LoginNoticeKind.SIGN_IN
}

@Composable
internal fun LoginNotice(
    store: GuardStore,
    onLogin: () -> Unit,
    onRetry: () -> Unit,
    networkError: Boolean = false
) {
    val notice = loginNoticeKind(store, networkError) ?: return
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(notice.icon, contentDescription = null, tint = SgColors.Primary, modifier = Modifier.size(44.dp))
        Text(
            notice.title,
            style = MaterialTheme.typography.titleMedium,
            color = SgColors.TextPrimary,
            textAlign = TextAlign.Center
        )
        Button(
            onClick = if (notice == LoginNoticeKind.NETWORK) onRetry else onLogin,
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(containerColor = SgColors.Primary, contentColor = SgColors.Background)
        ) {
            Text(notice.action, fontWeight = FontWeight.SemiBold)
        }
    }
}
