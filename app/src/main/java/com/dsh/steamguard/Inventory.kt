package com.dsh.steamguard

import org.json.JSONObject

data class InventoryItem(
    val assetId: String,
    val appId: Int,
    val contextId: String,
    val classId: String,
    val instanceId: String,
    val amount: Int,
    val name: String,
    val marketHashName: String,
    val iconUrl: String,
    val type: String,
    val marketable: Boolean,
    val tradable: Boolean,
    val category: String
) : java.io.Serializable {
    val displayName: String
        get() = name.ifBlank { marketHashName.ifBlank { "Steam 物品" } }

    val groupKey: String
        get() = "$appId:$contextId:${marketHashName.ifBlank { name.ifBlank { classId } }}"

    val selectionKey: String
        get() = "$appId:$contextId:$assetId"

    val priceKey: String
        get() = inventoryPriceKey(appId, marketHashName)

    val canFetchPrice: Boolean
        get() = marketHashName.isNotBlank()
}

data class InventoryGroup(
    val key: String,
    val name: String,
    val marketHashName: String,
    val iconUrl: String,
    val type: String,
    val category: String,
    val items: List<InventoryItem>
)

data class InventorySellRequest(
    val assetId: String,
    val appId: Int,
    val contextId: String,
    val amount: Int,
    val priceCents: Long,
    val displayName: String
) {
    val itemKey: String
        get() = "$appId:$contextId:$assetId"
}

data class InventoryRawPage(
    val assets: Map<String, JSONObject>,
    val descriptions: Map<String, JSONObject>,
    val more: Boolean,
    val nextStart: Int?
)

data class InventorySellResult(
    val listingId: String?,
    val pending: Boolean,
    val emailConfirmation: Boolean = false
)

data class InventoryContext(
    val appId: Int,
    val contextId: String,
    val appName: String = ""
)

object InventoryParser {
    const val APP_ID = 730
    const val CONTEXT_ID = "2"
    const val DEFAULT_CATEGORY = "CS2"
    val PINNED_CATEGORIES = listOf("CS2", "DOTA2")

    fun parseContexts(html: String): List<InventoryContext> {
        val match = Regex("var g_rgAppContextData = ([^\\n]+);").find(html)
        if (match == null) {
            if (html.contains("inventory is currently private", ignoreCase = true)) {
                throw SteamApi.SteamApiException(2, "Steam 库存未公开，无法读取。")
            }
            if (html.contains("profile_private_info")) {
                throw SteamApi.SteamApiException(2, "Steam 个人资料未公开，无法读取库存。")
            }
            throw SteamApi.SteamApiException(2, "无法识别 Steam 库存数据。")
        }
        val raw = match.groupValues[1].trim()
        if (raw == "[]") return emptyList()
        val json = runCatching { JSONObject(raw) }.getOrNull()
            ?: throw SteamApi.SteamApiException(2, "无法识别 Steam 库存数据。")
        val result = LinkedHashSet<InventoryContext>()
        val apps = json.keys()
        while (apps.hasNext()) {
            val appKey = apps.next()
            val app = json.optJSONObject(appKey) ?: continue
            val appId = intOrNull(app.opt("appid")) ?: appKey.toIntOrNull() ?: continue
            val appName = gameNameFor(appId, app.optString("name", ""))
            val contexts = app.optJSONObject("rgContexts")
                ?: app.optJSONObject("contexts")
                ?: continue
            val contextKeys = contexts.keys()
            while (contextKeys.hasNext()) {
                val contextKey = contextKeys.next()
                val context = contexts.optJSONObject(contextKey) ?: continue
                val contextId = context.opt("id")?.toString()?.trim()?.takeIf { it.isNotEmpty() }
                    ?: contextKey
                val assetCount = intOrNull(context.opt("asset_count"))
                if (assetCount != null && assetCount <= 0) continue
                result.add(InventoryContext(appId, contextId, appName))
            }
        }
        return result.toList()
    }

    fun parseRawPage(body: String, start: Int): InventoryRawPage {
        val json = runCatching { JSONObject(body) }.getOrNull()
            ?: throw SteamApi.SteamApiException(2, "加载库存失败：Steam 返回了无法识别的数据。")
        if (json.optBoolean("needauth", false) || json.optBoolean("need_auth", false)) {
            throw SteamApi.SessionExpiredException("Steam 登录状态已失效，请重新登录。")
        }
        if (!truthy(json.opt("success"))) {
            val msg = json.optString("Error", "").ifBlank { json.optString("message", "") }
            throw SteamApi.SteamApiException(2, msg.ifBlank { "加载库存失败" })
        }
        val invObj = json.optJSONObject("rgInventory")
        val invArr = json.optJSONArray("rgInventory")
        if (invObj == null && (invArr == null || invArr.length() > 0)) {
            throw SteamApi.SteamApiException(2, "库存数据格式异常，请稍后重试。")
        }
        val assets = LinkedHashMap<String, JSONObject>()
        if (invObj != null) {
            val keys = invObj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val entry = invObj.optJSONObject(key)
                    ?: throw SteamApi.SteamApiException(2, "库存数据格式异常，请稍后重试。")
                assets[key] = entry
            }
        }
        val descriptions = LinkedHashMap<String, JSONObject>()
        val descObj = json.optJSONObject("rgDescriptions")
        if (descObj != null) {
            val keys = descObj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                descObj.optJSONObject(key)?.let { descriptions[key] = it }
            }
        } else {
            val descArr = json.optJSONArray("rgDescriptions")
            if (descArr != null && descArr.length() > 0) {
                throw SteamApi.SteamApiException(2, "库存数据格式异常，请稍后重试。")
            }
        }
        val moreRaw = json.opt("more")
        val more = when (moreRaw) {
            null, JSONObject.NULL -> false
            is Boolean -> moreRaw
            is Number -> moreRaw.toInt() != 0
            is String -> moreRaw == "1" || moreRaw.equals("true", ignoreCase = true)
            else -> throw SteamApi.SteamApiException(2, "库存数据格式异常，请稍后重试。")
        }
        var nextStart: Int? = null
        if (more) {
            val nextText = when (val raw = json.opt("more_start")) {
                is Number -> raw.toLong().toString()
                is String -> raw.trim()
                else -> ""
            }
            val next = nextText.takeIf { it.isNotEmpty() && it.all { ch -> ch.isDigit() } }?.toIntOrNull()
            if (next == null || next <= start) {
                throw SteamApi.SteamApiException(2, "库存分页数据异常，请稍后重试。")
            }
            nextStart = next
        }
        return InventoryRawPage(assets, descriptions, more, nextStart)
    }

    fun buildItems(
        assets: Map<String, JSONObject>,
        descriptions: Map<String, JSONObject>,
        appId: Int,
        contextId: String,
        gameName: String
    ): List<InventoryItem> {
        val result = ArrayList<InventoryItem>(assets.size)
        for ((key, entry) in assets) {
            val assetId = entry.optString("id", "").trim().ifBlank { key }
            if (assetId.isBlank()) continue
            val classId = entry.optString("classid", "").trim()
            if (classId.isBlank()) continue
            val instanceId = entry.optString("instanceid", "0").trim().ifEmpty { "0" }
            val desc = descriptions["${classId}_$instanceId"]
                ?: descriptions[classId]
                ?: continue
            if (!truthy(desc.opt("marketable"))) continue
            val assetAppId = intOrNull(entry.opt("appid")) ?: appId
            val assetContext = entry.opt("contextid")?.toString()?.trim()?.takeIf { it.isNotEmpty() } ?: contextId
            val amount = (intOrNull(entry.opt("amount")) ?: 1).coerceAtLeast(1)
            val name = desc.optString("market_name", "").trim().ifBlank {
                desc.optString("name", "").trim()
            }
            val marketHash = desc.optString("market_hash_name", "").trim()
            val type = desc.optString("type", "").trim()
            result.add(
                InventoryItem(
                    assetId = assetId,
                    appId = assetAppId,
                    contextId = assetContext,
                    classId = classId,
                    instanceId = instanceId,
                    amount = amount,
                    name = name,
                    marketHashName = marketHash,
                    iconUrl = MarketParser.imageUrl(desc.optString("icon_url", ""), "360fx360f"),
                    type = type,
                    marketable = true,
                    tradable = truthy(desc.opt("tradable")),
                    category = categoryForItem(type, gameName)
                )
            )
        }
        return result
    }

    fun parseSellResult(body: String): InventorySellResult {
        val json = runCatching { JSONObject(body) }.getOrNull()
            ?: throw SteamApi.SteamApiException(2, "上架失败：Steam 返回了无法识别的数据。")
        if (json.optBoolean("needauth", false) || json.optBoolean("need_auth", false)) {
            throw SteamApi.SessionExpiredException("Steam 登录状态已失效，请重新登录。")
        }
        if (!truthy(json.opt("success"))) {
            val msg = json.optString("message", "").ifBlank { json.optString("error", "") }
            throw SteamApi.SteamApiException(2, msg.ifBlank { "Steam 拒绝了上架请求" })
        }
        val listingId = json.opt("listingid")?.toString()?.trim()?.takeIf { (it.toULongOrNull() ?: 0uL) > 0uL }
        val email = truthy(json.opt("needs_email_confirmation"))
        val pending = truthy(json.opt("requires_confirmation")) ||
            truthy(json.opt("needs_mobile_confirmation")) || email || listingId == null
        return InventorySellResult(listingId, pending, email)
    }

    const val CARD_CATEGORY_SUFFIX = "集换式卡牌"

    /**
     * 物品分类按所属游戏划分；交易卡从 type 里取游戏名，其它物品使用库存所属游戏名。
     * CS2 的装备/箱子/贴纸等都归入 CS2，不再按稀有度或物品类型拆分类别。
     */
    fun categoryForItem(type: String, gameName: String): String {
        val rawType = type.trim().substringBefore("|").trim()
        val cardGame = cardGameName(rawType)
        if (cardGame != null) {
            val game = cardGame.ifBlank { gameName.trim().ifBlank { "其他" } }
            return "$game $CARD_CATEGORY_SUFFIX"
        }
        return gameName.trim().ifBlank { "其他" }
    }

    fun isCardCategory(category: String): Boolean {
        val trimmed = category.trim()
        return trimmed.endsWith(" $CARD_CATEGORY_SUFFIX")
    }

    fun categoryLabel(category: String): String {
        val trimmed = category.trim()
        return if (isCardCategory(trimmed)) {
            trimmed.removeSuffix(" $CARD_CATEGORY_SUFFIX").trim().ifBlank { trimmed }
        } else {
            trimmed
        }
    }

    private fun cardGameName(rawType: String): String? {
        if (rawType.endsWith(CARD_CATEGORY_SUFFIX)) {
            return rawType.removeSuffix(CARD_CATEGORY_SUFFIX).trim()
        }
        val english = "Trading Card"
        if (rawType.endsWith(english, ignoreCase = true)) {
            return rawType.dropLast(english.length).trim()
        }
        return null
    }

    private fun gameNameFor(appId: Int, rawName: String): String = when (appId) {
        730 -> "CS2"
        570 -> "DOTA2"
        753 -> "Steam"
        else -> rawName.trim().ifBlank { "应用 $appId" }
    }

    private fun truthy(value: Any?): Boolean = when (value) {
        is Boolean -> value
        is Number -> value.toInt() != 0
        is String -> value == "1" || value.equals("true", ignoreCase = true)
        else -> false
    }

    private fun intOrNull(value: Any?): Int? = when (value) {
        is Number -> value.toInt()
        is String -> value.trim().toIntOrNull()
        else -> null
    }
}
