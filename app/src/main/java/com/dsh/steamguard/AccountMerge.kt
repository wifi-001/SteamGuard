package com.dsh.steamguard

import org.json.JSONObject

// 新增的别名只在导入时规范化，避免旧数据库首次打开时两条记录突然变成相同的列表键。
private val importedIds = idFields + arrayOf("steamId", "SteamID64", "steamid64", "steam_id64")

internal fun checkedImportSource(raw: String): String {
    val root = runCatching { JSONObject(raw) }.getOrNull() ?: error("无法解析 maFile")
    val ids = mutableSetOf<String>()
    val fields = listOfNotNull(root, root.optJSONObject("Session"), root.optJSONObject("session"))
    for (section in fields) {
        for (name in importedIds) {
            if (section.isNull(name)) continue
            val text = section.get(name).toString().trim()
            if (text.isEmpty() || text == "0") {
                section.remove(name)
                continue
            }
            require(text.toLongOrNull()?.let { it > 0 && it.toString() == text } == true) { "文件中 SteamID 格式异常" }
            ids.add(text)
        }
    }
    require(ids.size <= 1) { "文件包含不同的 SteamID，未导入" }
    val subjects = fields.flatMap { section ->
        listOf("AccessToken", "access_token", "accessToken", "RefreshToken", "refresh_token", "refreshToken")
            .mapNotNull { key -> loginSubject(section.optString(key))?.toString() }
    }.distinct()
    require((subjects + ids).distinct().size <= 1) { "文件中的登录身份不一致，未导入" }
    ids.singleOrNull()?.let { root.put("steamid", it) }
    return normalizeRawSession(root.toString())
}

internal fun Account.sameLoginName(other: Account): Boolean =
    accountName != "Steam 账号" && accountName.isNotBlank() && accountName.trim().equals(other.accountName.trim(), true)

// 外部文件的会话声明只用来排除冲突，不能单独用作身份证明。
internal fun Account.compatibleWith(id: String): Boolean {
    val claims = listOfNotNull(loginSubject(accessToken), loginSubject(refreshToken)).distinct()
    if (claims.size > 1) return false
    val source = JSONObject(raw)
    return (id.isEmpty() || claims.all { it.toString() == id }) &&
        listOfNotNull(source, source.optJSONObject("Session"), source.optJSONObject("session")).all { section ->
            importedIds.all { key -> section.isNull(key) || section.optString(key).trim() in setOf("", "0", id) }
        }
}

internal fun Account.guardDiffers(other: Account): Boolean = hasGuard && other.hasGuard &&
    (sharedSecret != other.sharedSecret ||
        (identitySecret.isNotBlank() && other.identitySecret.isNotBlank() && identitySecret != other.identitySecret) ||
        (deviceId.isNotBlank() && other.deviceId.isNotBlank() && deviceId != other.deviceId))

internal class MergeReview(val existing: Account, val incoming: Account, val fromDisk: Boolean) {
    val different = existing.guardDiffers(incoming)
    val missingId = existing.steamId.isBlank() || incoming.steamId.isBlank()
    val needsReview = missingId || different
    val incomplete = different && existing.canConfirm &&
        (incoming.identitySecret.isBlank() || incoming.deviceId.isBlank())
}

internal fun matchImport(accounts: List<Account>, incoming: Account): MergeReview? {
    require(incoming.compatibleWith(incoming.steamId)) { "文件中的登录身份不一致，未导入" }
    val exact = accounts.singleOrNull { incoming.steamId.isNotBlank() && it.steamId == incoming.steamId }
    val named = accounts.filter { (it.steamId.isEmpty() || incoming.steamId.isEmpty()) && it.sameLoginName(incoming) }
    if (exact == null && named.size > 1) error("有多个同名账号，请先核对重复记录，或导入含 SteamID 的文件")
    val target = exact ?: named.singleOrNull() ?: run {
        require(accounts.none { it.key == incoming.key }) { "缺少可核对的账号名和 SteamID，未覆盖原令牌" }
        return null
    }
    return MergeReview(target, incoming, false).also { it.checkIdentity() }
}

private fun MergeReview.checkIdentity() {
    val id = existing.steamId.ifEmpty { incoming.steamId }
    require(incoming.hasGuard && (!missingId || existing.sameLoginName(incoming)) &&
        existing.compatibleWith(id) && incoming.compatibleWith(id)) { "两条记录的身份不一致，无法合并" }
}

internal fun duplicateReview(accounts: List<Account>, preferred: String? = null): MergeReview? {
    for (guard in accounts.sortedByDescending { it.key == preferred }) {
        if (!guard.hasGuard || guard.steamId.isNotBlank()) continue
        val target = accounts.singleOrNull { it.steamId.isNotBlank() && it.sameLoginName(guard) } ?: continue
        if (preferred != null && preferred != guard.key && preferred != target.key) continue
        if (guard.compatibleWith(target.steamId) && target.compatibleWith(target.steamId)) {
            return MergeReview(target, guard, true)
        }
    }
    return null
}

internal class MergedAccount(val account: Account, val keepStatus: Boolean)

internal fun MergeReview.merge(approved: Boolean, state: SessionStatus, now: Long): MergedAccount {
    checkIdentity()
    require(!needsReview || approved) { "请先核对账号和令牌" }
    val id = existing.steamId.ifBlank { incoming.steamId }
    // 同一份登录会话整体保留，绝不将不同来源的登录字段拼接。过期备份只提供令牌。
    val localSession = existing.steamId.isNotBlank() &&
        (existing.accessToken.isNotBlank() || existing.refreshToken.isNotBlank())
    val useFileSession = incoming.steamId.isNotEmpty() &&
        (incoming.accessToken.isNotBlank() || incoming.refreshToken.isNotBlank()) &&
        (!localSession || (state == SessionStatus.EXPIRED &&
            (SteamCrypto.jwtExpiry(incoming.accessToken) ?: 0L) > now))
    val base = when {
        useFileSession -> JSONObject(incoming.raw)
        localSession -> JSONObject(existing.raw)
        else -> JSONObject()
    }
    base.remove("local_login_only")
    val old = JSONObject(existing.raw)
    val fresh = JSONObject(incoming.raw)
    for (field in guardFields) {
        // 换令牌时整组替换，尤其不能把旧恢复码或确认密钥带到新令牌上。
        base.remove(field)
        val value = fresh.opt(field).takeUnless { fresh.isNull(field) || it is String && it.isBlank() }
            ?: if (!different && existing.hasGuard) old.opt(field) else null
        if (value is String || value is Boolean || value is Number) base.put(field, value)
    }
    base.put("account_name", existing.accountName.takeUnless { it == "Steam 账号" } ?: incoming.accountName)
    if (id.isNotBlank()) base.put("steamid", id)
    val account = Account.fromRaw(base.toString()) ?: error("合并失败，原记录未修改")
    check(account.hasGuard && account.steamId == id && account.sharedSecret == incoming.sharedSecret)
    return MergedAccount(account, localSession && !useFileSession)
}

internal fun mergedList(accounts: List<Account>, review: MergeReview, merged: Account): List<Account> {
    val keys = if (review.fromDisk) setOf(review.existing.key, review.incoming.key) else setOf(review.existing.key)
    val first = accounts.indexOfFirst { it.key in keys }
    check(first >= 0 && accounts.count { it.key in keys } == keys.size)
    val next = accounts.filterNot { it.key in keys }.toMutableList()
    check(next.none { it.key == merged.key }) { "存在同一 SteamID 的记录，未覆盖" }
    next.add(first, merged)
    return next
}
