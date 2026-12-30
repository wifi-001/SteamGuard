package com.dsh.steamguard

import org.json.JSONObject
import java.util.Base64

internal data class QrSignInSession(
    val clientId: Long,
    val challenge: String,
    val requestId: ByteArray,
    val intervalSeconds: Float
)

internal fun checkedChallenge(value: String, clientId: Long): String {
    val qr = QrChallengeParser.parse(value)
    require(qr != null && qr.clientId == clientId && qr.version > 0 &&
        value.matches(Regex("https://(?:s\\.team|(?:www\\.)?steamcommunity\\.com)/q/[0-9]+/[0-9]+/?"))) {
        "Steam 返回的登录二维码无效，请重新获取。"
    }
    return value
}

internal fun parseQrSignIn(bytes: ByteArray): QrSignInSession {
    val fields = ProtoReader(bytes).readMap()
    val clientId = fields[1]?.asInt() ?: 0L
    val requestId = fields[3]?.bytes ?: byteArrayOf()
    require(clientId != 0L && requestId.isNotEmpty()) { "Steam 未返回有效的登录请求。" }
    val interval = fields[4]?.takeIf { it.wireType == 5 }?.asFloat()
        ?.takeIf { it.isFinite() && it > 0 } ?: 5f
    return QrSignInSession(clientId, checkedChallenge(fields[2]?.asString().orEmpty(), clientId),
        requestId, interval)
}

// 只用于核对本次 Steam 登录响应中的账号，不接受外部输入的 JWT 作为登录授权。
internal fun loginSubject(token: String): Long? = runCatching {
    val part = token.split('.').takeIf { it.size == 3 }?.get(1) ?: return null
    val json = JSONObject(String(Base64.getUrlDecoder().decode(part), Charsets.UTF_8))
    json.optString("sub").toLongOrNull()?.takeIf { it > 0 }
}.getOrNull()

internal fun loginSteamId(expectedId: Long, result: AuthPollResult): Long {
    val ids = listOfNotNull(loginSubject(result.refreshToken), loginSubject(result.accessToken)).distinct()
    val actual = ids.singleOrNull() ?: error("登录账号信息不完整或不一致，请重新登录。")
    check(expectedId == 0L || actual == expectedId) { "登录账号与当前账号不一致，请重新登录。" }
    return actual
}

internal fun loggedInAccount(previous: Account?, steamId: String, name: String, access: String, refresh: String): Account {
    check(previous == null || previous.steamId.isEmpty() || previous.steamId == steamId) { "账号不匹配" }
    val base = previous?.raw ?: JSONObject().put("local_login_only", true).toString()
    val updated = Account.fromRaw(updateRawSession(base, steamId, access, refresh, name))
    check(updated != null && updated.steamId == steamId && updated.accessToken == access &&
        updated.refreshToken == refresh) { "无法保存登录状态" }
    return updated
}

internal fun canScanLogin(account: Account?, state: SessionStatus, now: Long): Boolean =
    account != null && account.hasGuard && account.steamId.isNotBlank() &&
        state == SessionStatus.VALID && account.accessToken.isNotBlank() &&
        (SteamCrypto.jwtExpiry(account.accessToken) ?: Long.MAX_VALUE) > now

internal fun accountLabel(acc: Account, state: SessionStatus, now: Long): String = when {
    acc.hasGuard && acc.accessToken.isBlank() && acc.refreshToken.isBlank() -> "仅本地令牌"
    state == SessionStatus.EXPIRED -> "登录失效"
    acc.accessToken.isBlank() || (SteamCrypto.jwtExpiry(acc.accessToken) ?: Long.MAX_VALUE) <= now -> "需要重新验证"
    state == SessionStatus.VALID -> "已登录"
    else -> "待验证"
}
