package com.dsh.steamguard

import org.json.JSONObject
import java.security.SecureRandom

data class Account(
    val raw: String,
    val key: String,
    val accountName: String,
    val steamId: String,
    val sharedSecret: String,
    val identitySecret: String,
    val deviceId: String,
    val accessToken: String,
    val refreshToken: String,
    val sessionId: String
) {
    val hasGuard: Boolean get() = sharedSecret.isNotBlank()
    val canConfirm: Boolean get() = hasGuard && identitySecret.isNotBlank() &&
        deviceId.isNotBlank() && steamId.isNotBlank()

    val initial: String
        get() = accountName.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "S"

    companion object {
        fun fromRaw(raw: String): Account? {
            return runCatching {
                val o = JSONObject(raw)
                val shared = o.pick("shared_secret")
                val name = o.pick("account_name").ifEmpty { "Steam 账号" }
                val steamId = o.sessionValue(idFields)
                val access = o.sessionValue(accessFields)
                val refresh = o.sessionValue(refreshFields)
                val sid = o.sessionValue(sidFields)
                if (shared.isEmpty() && (!o.optBoolean("local_login_only") ||
                    steamId.toLongOrNull() == null || (access.isEmpty() && refresh.isEmpty()))) return@runCatching null
                Account(
                    raw = raw,
                    key = steamId.ifEmpty { "name:$name" },
                    accountName = name,
                    steamId = steamId,
                    sharedSecret = shared,
                    identitySecret = o.pick("identity_secret"),
                    deviceId = o.pick("device_id"),
                    accessToken = access,
                    refreshToken = refresh,
                    sessionId = sid
                )
            }.getOrNull()
        }
    }
}

private fun JSONObject.pick(vararg keys: String): String {
    for (k in keys) {
        if (has(k) && !isNull(k)) {
            val v = opt(k)
            if (v != null && v.toString().isNotBlank()) return v.toString().trim()
        }
    }
    return ""
}

data class Confirmation(
    val id: String,
    val type: Int,
    val headline: String,
    val summary: List<String>,
    val icon: String,
    val nonce: String,
    val creationTime: Long,
    val creatorId: String? = null
)

data class PendingLogin(
    val version: Int,
    val clientId: Long,
    val ip: String,
    val city: String,
    val state: String,
    val country: String,
    val platformType: Int,
    val deviceName: String,
    val locationMismatch: Boolean,
    val highUsage: Boolean,
    val requestedPersistence: Int
) {
    val location: String
        get() = listOf(city, state, country).filter { it.isNotBlank() }.joinToString(", ")

    val platformLabel: String
        get() = when (platformType) {
            1 -> "Steam 客户端"
            2 -> "网页浏览器"
            3 -> "手机 App"
            else -> "未知设备"
        }
}

fun confirmationTypeLabel(type: Int): String = when (type) {
    1 -> "测试"
    2 -> "交易"
    3 -> "市场"
    4 -> "功能退出"
    5 -> "手机号"
    6 -> "账户恢复"
    else -> "确认"
}

private val confirmationHeadlineNames = mapOf(
    "trade offer" to "交易报价",
    "market listing" to "市场挂单",
    "market transaction" to "市场交易",
    "sell order" to "出售挂单",
    "buy order" to "求购挂单",
    "phone number change" to "更改手机号",
    "account recovery" to "账户恢复",
    "mobile confirmation" to "令牌确认"
)

private val confirmationHeadlineRegex = Regex(
    "(?i)^(trade offer|market listing|market transaction|sell order|buy order|phone number change|account recovery|mobile confirmation)(\\s*#?\\d+)?$"
)

private val confirmationSummaryPrefixes = listOf(
    "你正在 Steam 社区市场出售以下物品：" to
        Regex("(?i)^you are selling the following items on the steam community market\\s*:?\\s*"),
    "你正在 Steam 社区市场购买以下物品：" to
        Regex("(?i)^you are buying the following items on the steam community market\\s*:?\\s*"),
    "你将收到：" to Regex("(?i)^you will receive\\s*:?\\s*"),
    "你将给出：" to Regex("(?i)^you will give\\s*:?\\s*"),
    "买家：" to Regex("(?i)^buyer\\s*:?\\s*"),
    "卖家：" to Regex("(?i)^seller\\s*:?\\s*"),
    "总计：" to Regex("(?i)^total\\s*:?\\s*"),
    "物品：" to Regex("(?i)^item\\s*:?\\s*")
)

fun localizeConfirmationText(text: String): String {
    if (text.isBlank()) return text
    val trimmed = text.trim()
    if (trimmed.any { it.code in 0x4E00..0x9FFF }) return text
    val headlineMatch = confirmationHeadlineRegex.matchEntire(trimmed)
    if (headlineMatch != null) {
        val cn = confirmationHeadlineNames[headlineMatch.groupValues[1].lowercase()] ?: return text
        return cn + headlineMatch.groupValues[2]
    }
    for ((prefix, pattern) in confirmationSummaryPrefixes) {
        val match = pattern.find(trimmed)
        if (match != null && match.range.first == 0) {
            return prefix + trimmed.substring(match.range.last + 1)
        }
    }
    return text
}

fun randomSessionId(): String {
    val bytes = ByteArray(16)
    SecureRandom().nextBytes(bytes)
    return bytes.joinToString("") { "%02x".format(it) }
}

internal val idFields = arrayOf("SteamID", "SteamId", "steamid", "steam_id")
private val sidFields = arrayOf("SessionID", "SessionId", "session_id", "sessionid")
private val accessFields = arrayOf("AccessToken", "access_token", "accessToken")
private val refreshFields = arrayOf("RefreshToken", "refresh_token", "refreshToken")

private fun JSONObject.sessionValue(names: Array<String>): String =
    optJSONObject("Session")?.pick(*names).orEmpty()
        .ifBlank { optJSONObject("session")?.pick(*names).orEmpty() }
        .ifBlank { pick(*names) }

fun normalizeRawSession(raw: String): String {
    val acc = Account.fromRaw(raw) ?: return raw
    if (acc.accessToken.isBlank() && acc.refreshToken.isBlank()) return raw
    return updateRawSession(raw, acc.steamId, acc.accessToken, acc.refreshToken)
}

fun updateRawTokens(raw: String, accessToken: String?, refreshToken: String?): String {
    val acc = Account.fromRaw(raw) ?: return raw
    return updateRawSession(raw, acc.steamId, accessToken.orEmpty().ifBlank { acc.accessToken },
        refreshToken.orEmpty().ifBlank { acc.refreshToken })
}

fun updateRawSession(
    raw: String,
    steamId: String,
    accessToken: String,
    refreshToken: String,
    accountName: String? = null
): String {
    return runCatching {
        val o = JSONObject(raw)
        val sid = o.sessionValue(sidFields).ifBlank { randomSessionId() }
        val sections = mutableListOf(o.optJSONObject("Session") ?: JSONObject())
        o.put("Session", sections.first())
        if (o.has("session")) {
            sections.add(o.optJSONObject("session") ?: JSONObject())
            o.put("session", sections.last())
        }
        // 同步现存别名，避免旧工具读取顶层或小写字段时拿到过期数据。
        fun sync(names: Array<String>, value: String) {
            if (value.isBlank()) return
            sections.forEach { it.put(names.first(), value) }
            for (name in names) {
                if (o.has(name)) o.put(name, value)
                sections.forEach { if (it.has(name)) it.put(name, value) }
            }
        }
        sync(idFields, steamId)
        sync(sidFields, sid)
        sync(accessFields, accessToken)
        sync(refreshFields, refreshToken)
        if (!accountName.isNullOrBlank()) o.put("account_name", accountName)
        o.toString()
    }.getOrDefault(raw)
}

internal val guardFields = listOf("shared_secret", "identity_secret", "device_id", "serial_number",
    "revocation_code", "uri", "server_time", "token_gid", "secret_1", "status", "fully_enrolled")

/** 仅保留令牌本身需要的字段，不透传任意嵌套数据或旧版登录凭据。 */
fun Account.tokenOnlyRaw(): String {
    require(hasGuard) { "本机没有此账号的令牌" }
    val source = JSONObject(raw)
    val out = JSONObject()
    for (field in guardFields + "account_name") {
        val value = source.opt(field)
        if (value is String || value is Boolean || value is Number) out.put(field, value)
    }
    if (steamId.isNotBlank()) out.put("steamid", steamId)
    return out.toString()
}

fun steamFriendCode(steamId: String): String? {
    return steamId.toLongOrNull()
        ?.let { it - 76561197960265728L }
        ?.takeIf { it >= 0L }
        ?.toString()
}
