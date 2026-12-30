package com.dsh.steamguard

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

/** 不明结果不交给下一轮重试；只有结构明确的单笔拒绝才可以继续。 */
internal fun parseDelistResponse(response: RawResponse) {
    val body = response.body.toString(Charsets.UTF_8)
    val json = runCatching { JSONObject(body) }.getOrNull()
    val result = json?.opt("data") as? Number
    val codes = listOfNotNull(response.xEresult?.toIntOrNull(), json?.optInt("eresult"), json?.optInt("data"))
    val message = listOf(response.xError, json?.optString("message"), json?.optString("error"), json?.optString("detail")).joinToString(" ")
    if (response.code == 429 || codes.any { it in setOf(84, 25, 29) } ||
        listOf("频繁", "请求过多", "rate limit", "too many", "too often", "too frequently").any { message.contains(it, true) }) {
        throw SteamApi.SteamApiException(84, "请求过于频繁，已停止下架，请稍后再试。")
    }
    if (response.code in setOf(401, 403, 302) || response.finalUrl.contains("/login/") ||
        json?.optBoolean("needauth") == true || json?.optBoolean("need_auth") == true || 21 in codes) {
        throw SteamApi.SessionExpiredException("Steam 登录已失效")
    }
    if (response.code != 200 || result == null || result.toInt() <= 0 || result.toDouble() != result.toInt().toDouble() ||
        codes.any { it in setOf(16, 20) } || (result.toInt() == 1 && (codes.any { it > 1 } ||
            (json.has("success") && json.opt("success").toString() !in setOf("true", "1"))))) {
        throw IOException("下架结果未知，请刷新核对。")
    }
    MarketParser.parseCancel(body)
}

internal fun confirmationDelay(last: Long, now: Long): Long =
    if (last <= 0L || now < last) 0L else (5_000L - (now - last)).coerceAtLeast(0L)

/** 键只由账号和资产身份组成。确认 ID、挂单 ID、资产 ID 不可互换。 */
internal data class PendingSale(
    val account: String, val asset: String, val listing: String?, val email: Boolean, val created: Long
)

internal class PendingSales(raw: String?) {
    private val entries = mutableMapOf<Pair<String, String>, PendingSale>()
    private val cleared = mutableSetOf<PendingSale>()
    init {
        val rows = runCatching { JSONArray(raw ?: "[]") }.getOrNull()
        if (rows != null) for (i in 0 until rows.length()) {
            val row = rows.optJSONObject(i) ?: continue
            val sale = PendingSale(row.optString("account"), row.optString("asset"),
                row.optString("listing").ifBlank { null }, row.optBoolean("email"), row.optLong("created"))
            entries[sale.account to sale.asset] = sale
        }
    }

    fun encode() = JSONArray().apply {
        for (s in entries.values) put(JSONObject().put("account", s.account).put("asset", s.asset)
            .put("listing", s.listing.orEmpty()).put("email", s.email).put("created", s.created))
    }.toString()

    fun add(sale: PendingSale) { entries.put(sale.account to sale.asset, sale)?.let(cleared::remove) }
    fun assets(key: String) = entries.values.filter { it.account == key }.mapTo(hashSetOf()) { it.asset }
    fun forget(key: String) { entries.keys.removeAll { it.first == key }; cleared.removeAll { it.account == key } }

    fun resolve(key: String, listings: Set<String>): Set<String> {
        val matched = entries.values.filter { it.account == key && it.listing != null && it.listing in listings }
        matched.forEach { entries.remove(key to it.asset); cleared.remove(it) }
        return matched.mapTo(hashSetOf()) { it.asset }
    }

    // 无挂单标识时，只有市场确认队列整体清空才作为辅助证据，仍须随后完整拉取库存。
    fun observe(key: String, market: List<Confirmation>, started: Long): Boolean {
        var newlyCleared = false
        for (sale in entries.values) {
            if (sale.account != key || sale.email || started < sale.created) continue
            val absent = market.isEmpty() || (sale.listing != null && market.all {
                it.creatorId != null && it.creatorId != sale.listing
            })
            if (!absent) cleared.remove(sale)
            else if (started - sale.created >= 5_000L && cleared.add(sale)) newlyCleared = true
        }
        return newlyCleared
    }

    // 库存请求发起之后新产生或刚核对的锁不属于本次快照。
    fun snapshot(key: String) = entries.values.filter { it.account == key }.associateWith { it in cleared }

    fun reconcile(before: Map<PendingSale, Boolean>, present: Set<String>): Boolean {
        var changed = false
        for ((sale, wasCleared) in before) {
            val id = sale.account to sale.asset
            if (entries[id] != sale) continue
            if (sale.asset !in present || (wasCleared && sale in cleared)) {
                entries.remove(id)
                cleared.remove(sale)
                changed = true
            }
        }
        return changed
    }
}
