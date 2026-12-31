package com.dsh.steamguard

import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

const val CNY_CURRENCY_ID = 23

data class MarketListing(
    val listingId: String,
    val appId: Int,
    val assetId: String,
    val contextId: String,
    val amount: Int,
    val name: String,
    val marketHashName: String,
    val iconUrl: String,
    val type: String,
    val sellerCents: Long,
    val buyerCents: Long,
    val currencyId: Int,
    val timeCreated: Long,
    val hasPendingPriceChange: Boolean
) : java.io.Serializable {
    val displayName: String
        get() = name.ifBlank { marketHashName.ifBlank { "Steam 物品" } }

    val sellerPrice: String get() = MarketParser.formatMoney(sellerCents, currencyId)
    val buyerPrice: String get() = MarketParser.formatMoney(buyerCents, currencyId)
}

fun MarketListing.toQueryInventoryItem(): InventoryItem = InventoryItem(
    assetId = listingId,
    appId = appId,
    contextId = contextId,
    classId = "",
    instanceId = "",
    amount = amount.coerceAtLeast(1),
    name = displayName,
    marketHashName = marketHashName.ifBlank { displayName },
    iconUrl = iconUrl,
    type = type,
    marketable = true,
    tradable = true,
    category = ""
)

data class MarketSearchResult(
    val appId: Int,
    val name: String,
    val marketHashName: String,
    val iconUrl: String,
    val priceText: String,
    val sellListings: Int,
    val type: String,
    val groupLabel: String = "",
    val bucketGroupId: String = ""
) : java.io.Serializable {
    fun toInventoryItem(): InventoryItem = InventoryItem(
        assetId = "search:$appId:$marketHashName",
        appId = appId,
        contextId = "0",
        classId = "",
        instanceId = "",
        amount = 1,
        name = name.ifBlank { marketHashName },
        marketHashName = marketHashName,
        iconUrl = iconUrl,
        type = type,
        marketable = true,
        tradable = true,
        category = ""
    )
}

data class MarketFavorite(
    val appId: Int,
    val marketHashName: String,
    val name: String,
    val iconUrl: String,
    val type: String = "",
    val savedAt: Long = System.currentTimeMillis()
) : java.io.Serializable {
    val key: String get() = "$appId:$marketHashName"

    fun toInventoryItem(): InventoryItem = InventoryItem(
        assetId = "favorite:$key",
        appId = appId,
        contextId = "0",
        classId = "",
        instanceId = "",
        amount = 1,
        name = name.ifBlank { marketHashName },
        marketHashName = marketHashName,
        iconUrl = iconUrl,
        type = type,
        marketable = true,
        tradable = true,
        category = ""
    )
}

data class MarketFavoriteQuote(
    val priceText: String?,
    val sellListings: Int?,
    val priceCents: Long? = null,
    val currencyId: Int? = null
) : java.io.Serializable

fun parseMarketFavorites(raw: String?): List<MarketFavorite> {
    if (raw.isNullOrBlank()) return emptyList()
    return runCatching {
        val arr = JSONArray(raw)
        List(arr.length()) { index ->
            val o = arr.optJSONObject(index) ?: return@List null
            val appId = o.optInt("appId", 0)
            val hash = o.optString("marketHashName", "")
            if (appId <= 0 || hash.isBlank()) return@List null
            MarketFavorite(
                appId = appId,
                marketHashName = hash,
                name = o.optString("name", hash),
                iconUrl = o.optString("iconUrl", ""),
                type = o.optString("type", ""),
                savedAt = o.optLong("savedAt", 0L)
            )
        }.filterNotNull()
    }.getOrElse { emptyList() }
}

fun parseMarketFavoriteQuotes(raw: String?): Map<String, MarketFavoriteQuote> {
    if (raw.isNullOrBlank()) return emptyMap()
    return runCatching {
        val root = JSONObject(raw)
        val result = linkedMapOf<String, MarketFavoriteQuote>()
        val keys = root.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val obj = root.optJSONObject(key) ?: continue
            val sellListings = if (obj.has("sellListings") && !obj.isNull("sellListings")) {
                obj.optInt("sellListings")
            } else {
                null
            }
            val priceCents = if (obj.has("priceCents") && !obj.isNull("priceCents")) {
                obj.optLong("priceCents")
            } else {
                null
            }
            val currencyId = if (obj.has("currencyId") && !obj.isNull("currencyId")) {
                obj.optInt("currencyId")
            } else {
                null
            }
            result[key] = MarketFavoriteQuote(
                priceText = if (obj.has("priceText") && !obj.isNull("priceText")) {
                    obj.optString("priceText").takeIf { it.isNotBlank() }
                } else {
                    null
                },
                sellListings = sellListings,
                priceCents = priceCents,
                currencyId = currencyId
            )
        }
        result
    }.getOrElse { emptyMap() }
}

fun encodeMarketFavoriteQuotes(quotes: Map<String, MarketFavoriteQuote>): String {
    val root = JSONObject()
    quotes.forEach { (key, quote) ->
        root.put(key, JSONObject().apply {
            if (quote.priceText != null) put("priceText", quote.priceText)
            if (quote.sellListings != null) put("sellListings", quote.sellListings)
            if (quote.priceCents != null) put("priceCents", quote.priceCents)
            if (quote.currencyId != null) put("currencyId", quote.currencyId)
        })
    }
    return root.toString()
}

fun encodeMarketFavorites(favorites: List<MarketFavorite>): String {
    val arr = JSONArray()
    favorites.forEach { favorite ->
        arr.put(JSONObject().apply {
            put("appId", favorite.appId)
            put("marketHashName", favorite.marketHashName)
            put("name", favorite.name)
            put("iconUrl", favorite.iconUrl)
            put("type", favorite.type)
            put("savedAt", favorite.savedAt)
        })
    }
    return arr.toString()
}

data class MarketPage(
    val listings: List<MarketListing>,
    val total: Int,
    val more: Boolean,
    val legacy: Boolean
)

data class MarketListingGroupKey(
    val appId: Int,
    val contextId: String,
    val marketHashName: String,
    val buyerCents: Long,
    val currencyId: Int
) {
    /** LazyColumn 的 key 必须是 Bundle 可保存类型，这里生成稳定的 String。 */
    fun stableKey(): String =
        "g:$appId:$contextId:${marketHashName.length}:$marketHashName:$buyerCents:$currencyId"
}

data class MarketListingGroup(
    val key: MarketListingGroupKey,
    val listings: List<MarketListing>
) {
    val representative: MarketListing get() = listings.first()
    val listingIds: Set<String> get() = listings.mapTo(mutableSetOf()) { it.listingId }
    val totalAmount: Int get() = listings.sumOf { it.amount.coerceAtLeast(1) }
}

fun groupMarketListings(listings: List<MarketListing>): List<MarketListingGroup> {
    val groups = LinkedHashMap<MarketListingGroupKey, MutableList<MarketListing>>()
    for (listing in listings) {
        val key = MarketListingGroupKey(
            appId = listing.appId,
            contextId = listing.contextId,
            marketHashName = listing.marketHashName.ifBlank { listing.displayName },
            buyerCents = listing.buyerCents,
            currencyId = listing.currencyId
        )
        groups.getOrPut(key) { mutableListOf() }.add(listing)
    }
    return groups.map { (key, items) -> MarketListingGroup(key = key, listings = items) }
}

enum class MarketTaskKind { DELIST, SELL }

data class MarketTaskProgress(
    val kind: MarketTaskKind,
    val current: Int,
    val total: Int,
    val itemId: String,
    val itemName: String
)

data class MarketTopRequest(
    val id: Long,
    val accountKey: String,
    val animate: Boolean
)

data class MarketOrderLevel(
    val priceCents: Long,
    val quantity: Int
)

data class MarketOrderBook(
    val currencyId: Int,
    val sellOrders: List<MarketOrderLevel>,
    val buyOrders: List<MarketOrderLevel>,
    val sellOrderCount: Int,
    val buyOrderCount: Int
)

/** 空卖盘也要记录，不能用旧缓存覆盖刚查到的空卖盘。 */
internal data class SellMarketFloor(val cents: Long?, val elapsedMs: Long)

internal object SellPriceCheck {
    private const val FRESH_MS = 30_000L
    private val cnyPrice = Regex("""[¥￥]\s*([0-9]{1,3}(?:,[0-9]{3})+|[0-9]+)(\.[0-9]{1,2})?""")

    private fun walletId(id: Int) = if (id >= 2000) id - 2000 else id

    fun matchesCurrency(book: MarketOrderBook, currencyId: Int): Boolean =
        walletId(currencyId) > 0 && walletId(book.currencyId) == walletId(currencyId)

    fun floor(book: MarketOrderBook, currencyId: Int, elapsedMs: Long): SellMarketFloor {
        val cents = if (matchesCurrency(book, currencyId)) {
            book.sellOrders.filter { it.priceCents > 0L && it.quantity > 0 }.minOfOrNull { it.priceCents }
        } else null
        return SellMarketFloor(cents, elapsedMs)
    }

    fun isLow(buyerCents: Long, lowest: Long?): Boolean {
        if (buyerCents <= 0L || lowest == null || lowest <= 0L) return false
        // 严格小于 70%，先拆分商和余数，避免浮点误差以及乘法溢出。
        val threshold = lowest / 10L * 7L + (lowest % 10L * 7L + 9L) / 10L
        return buyerCents < threshold
    }

    /** 库存 priceoverview 固定请求人民币，缓存长达 6 小时，只用作定向复核线索。 */
    fun needsRefresh(
        buyerCents: Long, floor: SellMarketFloor?, reference: String?, currencyId: Int, nowMs: Long
    ): Boolean {
        if (floor != null && nowMs - floor.elapsedMs in 0..FRESH_MS) return false
        if (isLow(buyerCents, floor?.cents)) return true
        if (walletId(currencyId) != CNY_CURRENCY_ID) return false
        val match = cnyPrice.matchEntire(reference?.trim() ?: return false) ?: return false
        val amount = match.groupValues[1].replace(",", "") + match.groupValues[2]
        return isLow(buyerCents, MarketParser.parsePriceCents(amount, currencyId))
    }

    fun freshCents(floor: SellMarketFloor?, nowMs: Long): Long? =
        floor?.takeIf { nowMs - it.elapsedMs in 0..FRESH_MS }?.cents
}

data class MarketPricePoint(
    val timeSeconds: Long,
    val price: Double,
    val purchases: Int
)

data class MarketPriceHistory(
    val currencyId: Int,
    val points: List<MarketPricePoint>
)

enum class PriceChartRange(val label: String, val seconds: Long) {
    WEEK("1周", 7L * 86_400L),
    MONTH("1月", 30L * 86_400L),
    YEAR("1年", 365L * 86_400L),
    LIFETIME("全部", Long.MAX_VALUE)
}

data class MarketFeeStructure(
    val currencyId: Int,
    val steamFeeRate: Double,
    val publisherFeeRate: Double,
    val steamFeeCap: Long = 0L,
    val publisherFeeCap: Long = 0L,
    /** 钱包最小价格单位（分）；QueryFeeStructure 未返回时使用 1。 */
    val walletMinimum: Long = 1L,
    /** 钱包价格步进；QueryFeeStructure 未返回时使用 1。 */
    val walletIncrement: Long = 1L
)

data class MarketFeeQuote(
    val sellerCents: Long,
    val steamFeeCents: Long,
    val publisherFeeCents: Long,
    val buyerCents: Long
)

object MarketParser {
    private val codeById = mapOf(
        1 to "USD", 2 to "GBP", 3 to "EUR", 4 to "CHF", 5 to "RUB", 6 to "PLN",
        7 to "BRL", 8 to "JPY", 9 to "NOK", 10 to "IDR", 11 to "MYR", 12 to "PHP",
        13 to "SGD", 14 to "THB", 15 to "VND", 16 to "KRW", 17 to "TRY", 18 to "UAH",
        19 to "MXN", 20 to "CAD", 21 to "AUD", 22 to "NZD", 23 to "CNY", 24 to "INR",
        25 to "CLP", 26 to "PEN", 27 to "COP", 28 to "ZAR", 29 to "HKD", 30 to "TWD",
        31 to "SAR", 32 to "AED", 33 to "SEK", 34 to "ARS", 35 to "ILS", 36 to "BYN",
        37 to "KZT", 38 to "KWD", 39 to "QAR", 40 to "CRC", 41 to "UYU", 42 to "BGN",
        43 to "HRK", 44 to "CZK", 45 to "DKK", 46 to "HUF", 47 to "RON"
    )

    private data class CurrencyMeta(val symbol: String, val prefix: Boolean)

    private val metaByCode = mapOf(
        "USD" to CurrencyMeta("$", true),
        "EUR" to CurrencyMeta("€", true),
        "GBP" to CurrencyMeta("£", true),
        "CNY" to CurrencyMeta("¥", true),
        "JPY" to CurrencyMeta("¥", true),
        "KRW" to CurrencyMeta("₩", true),
        "RUB" to CurrencyMeta("₽", false),
        "BRL" to CurrencyMeta("R$", true),
        "MXN" to CurrencyMeta("MX$", true),
        "CAD" to CurrencyMeta("C$", true),
        "AUD" to CurrencyMeta("A$", true),
        "NZD" to CurrencyMeta("NZ$", true),
        "CHF" to CurrencyMeta("CHF", true),
        "HKD" to CurrencyMeta("HK$", true),
        "TWD" to CurrencyMeta("NT$", true),
        "THB" to CurrencyMeta("฿", true),
        "INR" to CurrencyMeta("₹", true),
        "IDR" to CurrencyMeta("Rp", true),
        "MYR" to CurrencyMeta("RM", true),
        "PHP" to CurrencyMeta("₱", true),
        "SGD" to CurrencyMeta("S$", true),
        "TRY" to CurrencyMeta("₺", true),
        "UAH" to CurrencyMeta("₴", false),
        "VND" to CurrencyMeta("₫", false),
        "ZAR" to CurrencyMeta("R", true),
        "NOK" to CurrencyMeta("kr", false),
        "SEK" to CurrencyMeta("kr", false),
        "DKK" to CurrencyMeta("kr", false),
        "PLN" to CurrencyMeta("zł", false),
        "CZK" to CurrencyMeta("Kč", false),
        "AED" to CurrencyMeta("AED", true),
        "SAR" to CurrencyMeta("SAR", true),
        "ILS" to CurrencyMeta("₪", true),
        "CLP" to CurrencyMeta("$", true),
        "COP" to CurrencyMeta("$", true),
        "CRC" to CurrencyMeta("₡", true),
        "UYU" to CurrencyMeta("\$U", true),
        "KZT" to CurrencyMeta("₸", true),
        "QAR" to CurrencyMeta("QR", true),
        "KWD" to CurrencyMeta("KD", true),
        "PEN" to CurrencyMeta("S/.", true),
        "ARS" to CurrencyMeta("ARS$", true),
        "BYN" to CurrencyMeta("Br", true),
        "BGN" to CurrencyMeta("лв", false),
        "HRK" to CurrencyMeta("kn", false),
        "HUF" to CurrencyMeta("Ft", false),
        "RON" to CurrencyMeta("lei", false)
    )

    /**
     * 解析一页 QueryMyListings 响应。返回 null 表示当前 count=100 的请求应改用 count=50 重试。
     * 数据格式异常时抛异常，避免把读取失败误显示成空列表。
     */
    fun parsePage(body: String, start: Int, count: Int): MarketPage? {
        val json = runCatching { JSONObject(body) }.getOrNull()
            ?: throw SteamApi.SteamApiException(2, "加载在售失败：Steam 返回了无法识别的数据。")
        if (json.optBoolean("needauth", false) || json.optBoolean("need_auth", false)) {
            throw SteamApi.SessionExpiredException("Steam 登录状态已失效，请重新登录。")
        }
        val data = json.optJSONObject("data")
            ?: throw SteamApi.SteamApiException(
                2,
                json.optString("message", "").ifBlank { "在售列表返回格式异常" }
            )
        if (data.optBoolean("needauth", false) || data.optBoolean("need_auth", false)) {
            throw SteamApi.SessionExpiredException("Steam 登录状态已失效，请重新登录。")
        }
        val eResult = data.longValue("eResult")?.toInt() ?: -1
        if (count == 100 && eResult == 1) {
            val paged = data.has("rgItems")
            val arr = if (paged) data.optJSONArray("rgItems") else data.optJSONArray("rgListings")
            val total = if (paged) data.longValue("cTotal") else data.longValue("cTotalListings")
            if (arr != null &&
                (!paged || (arr.length() == 50 && total != null && total > start + 50))
            ) {
                return null
            }
        }
        if (count == 100 && eResult == 8) return null
        if (eResult != 1) {
            val msg = when (eResult) {
                -1 -> "在售列表返回格式异常"
                8 -> "在售请求参数无效"
                84 -> "请求过于频繁，请稍后再试"
                else -> SteamApi.eresultLabel(eResult)
            }
            throw SteamApi.SteamApiException(if (eResult < 0) 2 else eResult, msg)
        }
        val paged = data.has("rgItems")
        val arr = if (paged) data.optJSONArray("rgItems") else data.optJSONArray("rgListings")
            ?: throw SteamApi.SteamApiException(2, "在售列表返回格式异常")
        val totalLong = (if (paged) data.longValue("cTotal") else data.longValue("cTotalListings"))
            ?: throw SteamApi.SteamApiException(2, "在售列表返回格式异常")
        if (totalLong < 0 || totalLong > Int.MAX_VALUE) {
            throw SteamApi.SteamApiException(2, "在售列表返回格式异常")
        }
        val total = totalLong.toInt()
        if (paged) {
            if (arr.length() > count) throw SteamApi.SteamApiException(2, "在售列表返回异常，请稍后重试。")
            if (arr.length() < count && start + arr.length() < total) {
                throw SteamApi.SteamApiException(2, "在售列表返回不完整，请稍后重试。")
            }
        } else if (data.opt("bMore") !is Boolean) {
            throw SteamApi.SteamApiException(2, "在售列表返回格式异常")
        }
        val listings = ArrayList<MarketListing>(arr.length())
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            parseListing(item)?.let { listings.add(it) }
        }
        val more = if (paged) start + arr.length() < total else data.optBoolean("bMore", false)
        return MarketPage(listings, total, more, legacy = !paged)
    }

    private fun parseListing(raw: JSONObject): MarketListing? {
        val listing = raw.optJSONObject("listing") ?: return null
        val desc = raw.optJSONObject("description") ?: return null
        val asset = listing.optJSONObject("asset") ?: return null
        if (listing.optBoolean("active", true).not()) return null
        if (listing.longValue("status")?.toInt() != 1) return null
        val finishHold = listing.longValue("time_finish_hold") ?: 0L
        if (finishHold > System.currentTimeMillis() / 1000) return null
        val id = listing.stringValue("listingid")
        if (id.isBlank() || !id.all { it.isDigit() }) return null
        val appId = (desc.longValue("appid") ?: asset.longValue("appid"))?.toInt() ?: return null
        if (appId <= 0) return null
        val amount = asset.longValue("amount")?.toInt() ?: return null
        if (amount < 1) return null
        val convertedCurrencyId = listing.longValue("converted_currencyid")
        val currencyId = (convertedCurrencyId ?: listing.longValue("currencyid"))?.toInt() ?: return null
        val useConverted = convertedCurrencyId != null
        val sellerCents = listing.longValue(if (useConverted) "converted_price" else "price") ?: return null
        val feeCents = listing.longValue(if (useConverted) "converted_fee" else "fee") ?: return null
        if (sellerCents < 0 || feeCents < 0 || sellerCents > Long.MAX_VALUE - feeCents) return null
        val name = desc.optString("market_name", "").ifBlank {
            desc.optString("name", "")
        }.ifBlank {
            desc.optString("market_hash_name", "")
        }
        return MarketListing(
            listingId = id,
            appId = appId,
            assetId = asset.stringValue("id"),
            contextId = asset.stringValue("contextid"),
            amount = amount,
            name = name,
            marketHashName = desc.optString("market_hash_name", ""),
            iconUrl = imageUrl(desc.optString("icon_url", "")),
            type = desc.optString("type", ""),
            sellerCents = sellerCents,
            buyerCents = sellerCents + feeCents,
            currencyId = currencyId,
            timeCreated = listing.longValue("time_created") ?: 0L,
            hasPendingPriceChange = listing.optBoolean("has_pending_price_change", false)
        )
    }

    fun parseCancel(body: String) {
        val json = runCatching { JSONObject(body) }.getOrNull()
            ?: throw SteamApi.SteamApiException(2, "下架失败：Steam 返回了无法识别的数据。")
        if (json.optBoolean("needauth", false) || json.optBoolean("need_auth", false)) {
            throw SteamApi.SessionExpiredException("Steam 登录状态已失效，请重新登录。")
        }
        val data = json.opt("data")
        if (data is Number && data.toInt() == 1) return
        val eResult = (data as? Number)?.toInt()
        val message = json.optString("message", "").ifBlank {
            json.optString("error", "")
        }.ifBlank {
            when {
                eResult != null -> SteamApi.eresultLabel(eResult)
                else -> "Steam 拒绝了下架请求"
            }
        }
        throw SteamApi.SteamApiException(eResult ?: 2, message)
    }

    fun imageUrl(icon: String, size: String = "96fx96f"): String {
        val trimmed = icon.trim()
        if (trimmed.isBlank()) return ""
        if (trimmed.startsWith("https://") || trimmed.startsWith("http://")) return trimmed
        val encoded = URLEncoder.encode(trimmed, "UTF-8").replace("+", "%20")
        return "https://community.steamstatic.com/economy/image/$encoded/$size"
    }

    fun parseSearchResults(body: String): List<MarketSearchResult> {
        return parseSearchResultsRaw(body).let { rankMarketSearchResults(it, query = "") }
    }

    fun parseSearchResults(body: String, query: String): List<MarketSearchResult> {
        return rankMarketSearchResults(parseSearchResultsRaw(body), query)
    }

    /**
     * 解析 Steam CS2 物品页内嵌的 buckets（磨损 + 普通/StatTrak/纪念品）。
     * 页面里是 JS 字符串，引号被转义，所以先还原再截取 JSON 数组。
     */
    fun parseMarketBuckets(html: String, fallback: InventoryItem): List<MarketSearchResult> {
        val normalized = html.replace("\\\"", "\"")
        val keyIndex = normalized.indexOf("\"buckets\":")
        if (keyIndex < 0) return emptyList()
        val start = normalized.indexOf('[', keyIndex)
        if (start < 0) return emptyList()
        var depth = 0
        var inString = false
        var escaped = false
        var end = -1
        for (i in start until normalized.length) {
            val c = normalized[i]
            if (inString) {
                if (escaped) escaped = false
                else if (c == '\\') escaped = true
                else if (c == '"') inString = false
            } else {
                when (c) {
                    '"' -> inString = true
                    '[' -> depth++
                    ']' -> {
                        depth--
                        if (depth == 0) {
                            end = i
                            break
                        }
                    }
                }
            }
        }
        if (end < 0) return emptyList()
        val array = runCatching {
            JSONArray(normalized.substring(start, end + 1))
        }.getOrNull() ?: return emptyList()
        data class Bucket(
            val item: MarketSearchResult,
            val qualityRank: Int,
            val exteriorRank: Int
        )
        val buckets = mutableListOf<Bucket>()
        for (i in 0 until array.length()) {
            val o = array.optJSONObject(i) ?: continue
            val hash = o.optString("bucket_id", "").trim()
            if (hash.isBlank()) continue
            val label = o.optString("localized_name_inside_group", "").ifBlank {
                o.optString("localized_name", "")
            }
            val name = o.optString("localized_name", "").ifBlank {
                label.ifBlank { hash }
            }
            var qualityRank = 3
            var exteriorRank = 5
            val filters = o.optJSONArray("filters")
            if (filters != null) {
                for (j in 0 until filters.length()) {
                    val pair = filters.optJSONArray(j) ?: continue
                    val kind = pair.optString(0, "").lowercase(Locale.ROOT)
                    val value = pair.optString(1, "").lowercase(Locale.ROOT)
                    if (kind == "quality") {
                        qualityRank = when (value) {
                            "normal" -> 0
                            "strange" -> 1
                            "tournament" -> 2
                            else -> 3
                        }
                    } else if (kind == "exterior") {
                        exteriorRank = when (value) {
                            "wearcategory0" -> 0
                            "wearcategory1" -> 1
                            "wearcategory2" -> 2
                            "wearcategory3" -> 3
                            "wearcategory4" -> 4
                            else -> 5
                        }
                    }
                }
            }
            buckets += Bucket(
                item = MarketSearchResult(
                    appId = fallback.appId,
                    name = name,
                    marketHashName = hash,
                    iconUrl = fallback.iconUrl,
                    priceText = o.optString("strPrice", ""),
                    sellListings = 0,
                    type = fallback.type,
                    groupLabel = label
                ),
                qualityRank = qualityRank,
                exteriorRank = exteriorRank
            )
        }
        return buckets
            .sortedWith(compareBy({ it.qualityRank }, { it.exteriorRank }, { it.item.name }))
            .map { it.item }
    }

    private val cs2WearSuffix = Regex(
        """\s*\((Factory New|Minimal Wear|Field-Tested|Well-Worn|Battle-Scarred)\)$""",
        RegexOption.IGNORE_CASE
    )

    private val qualityPrefixes = listOf(
        "Professional Killstreak",
        "Specialized Killstreak",
        "Strange",
        "Unusual",
        "Genuine",
        "Vintage",
        "Haunted",
        "Collector's",
        "Community",
        "Self-Made",
        "Valve",
        "Festive",
        "Festivized",
        "Killstreak",
        "Decorated",
        "Australium",
        "Botkiller",
        "Inscribed",
        "Autographed",
        "Exalted",
        "Heroic",
        "Corrupted",
        "Cursed",
        "Frozen",
        "Auspicious",
        "Elder",
        "Legacy",
        "Infused",
        "Ascendant",
        "Favored",
        "Gifted",
        "Radiant"
    ).sortedByDescending { it.length }

    /** 去掉品质/磨损后得到可比较的基础物品名。 */
    fun variantBaseName(appId: Int, marketHashName: String): String {
        var value = marketHashName.trim()
        if (value.isBlank()) return ""
        if (appId == 730) {
            value = value.replace(cs2WearSuffix, "").trim()
            for (prefix in listOf("StatTrak™", "StatTrak", "Souvenir")) {
                if (value.startsWith("$prefix ", ignoreCase = true)) {
                    value = value.substring(prefix.length + 1).trim()
                }
            }
            return value
        }
        var changed = true
        var guard = 0
        while (changed && guard++ < 6) {
            changed = false
            for (prefix in qualityPrefixes) {
                if (value.startsWith("$prefix ", ignoreCase = true)) {
                    value = value.substring(prefix.length + 1).trim()
                    changed = true
                    break
                }
            }
        }
        return value
    }

    fun variantQualityLabel(appId: Int, marketHashName: String): String {
        if (appId == 730) return ""
        var value = marketHashName.trim()
        val labels = mutableListOf<String>()
        var changed = true
        var guard = 0
        while (changed && guard++ < 6) {
            changed = false
            for (prefix in qualityPrefixes) {
                if (value.startsWith("$prefix ", ignoreCase = true)) {
                    labels += prefix
                    value = value.substring(prefix.length + 1).trim()
                    changed = true
                    break
                }
            }
        }
        return labels.joinToString(" ")
    }

    /** CS2 款式名称：普通 / StatTrak™ / 纪念品；其它游戏使用搜索结果里的品质前缀。 */
    fun variantEditionLabel(appId: Int, marketHashName: String, qualityLabel: String = ""): String {
        if (appId != 730) return qualityLabel.ifBlank { "普通" }
        val value = marketHashName.trim()
        return when {
            value.startsWith("StatTrak™ ", ignoreCase = true) ||
                value.startsWith("StatTrak ", ignoreCase = true) -> "StatTrak™"
            value.startsWith("Souvenir ", ignoreCase = true) -> "纪念品"
            else -> "普通"
        }
    }

    /** CS2 磨损中文名；非 CS2 或没有磨损后缀时返回 null。 */
    fun variantWearLabel(appId: Int, marketHashName: String): String? {
        if (appId != 730) return null
        val match = cs2WearSuffix.find(marketHashName.trim()) ?: return null
        return when (match.groupValues[1].lowercase(Locale.ROOT)) {
            "factory new" -> "崭新出厂"
            "minimal wear" -> "略有磨损"
            "field-tested" -> "久经沙场"
            "well-worn" -> "破损不堪"
            "battle-scarred" -> "战痕累累"
            else -> null
        }
    }

    /** Dota2/TF2 等没有 bucket 组的数据：从搜索结果里筛出同基础名的品质变体。 */
    fun buildSearchVariants(
        results: List<MarketSearchResult>,
        reference: InventoryItem
    ): List<MarketSearchResult> {
        val base = variantBaseName(reference.appId, reference.marketHashName)
        if (base.isBlank()) return emptyList()
        val matches = results
            .filter { it.appId == reference.appId && it.marketHashName.isNotBlank() }
            .filter {
                variantBaseName(it.appId, it.marketHashName).equals(base, ignoreCase = true)
            }
            .distinctBy { it.marketHashName }
        if (matches.size <= 1) return emptyList()
        return matches
            .map {
                val label = variantQualityLabel(it.appId, it.marketHashName).ifBlank { "普通" }
                it.copy(groupLabel = label)
            }
            .sortedWith(
                compareBy(
                    { if (it.groupLabel == "普通") 0 else 1 },
                    { it.groupLabel },
                    { it.name }
                )
            )
    }

    private fun parseSearchResultsRaw(body: String): List<MarketSearchResult> {
        val root = runCatching { JSONObject(body) }.getOrNull() ?: return emptyList()
        val data = root.optJSONObject("data") ?: root
        if (!root.optBoolean("success", true)) return emptyList()
        if (data.has("eResult") && data.optInt("eResult", 1) != 1) return emptyList()
        val results = data.optJSONArray("results")
            ?: root.optJSONArray("results")
            ?: return emptyList()
        return List(results.length()) { index ->
            val item = results.optJSONObject(index) ?: return@List null
            val asset = item.optJSONObject("asset_description")
                ?: item.optJSONObject("asset")
                ?: JSONObject()
            val hash = item.optString("strHash", "").ifBlank {
                item.optString("hash_name", "")
            }.ifBlank {
                asset.optString("market_hash_name", "")
            }.ifBlank {
                item.optString("name", "")
            }
            val appId = asset.optInt("appid", 0).takeIf { it > 0 }
                ?: item.optInt("appid", 0).takeIf { it > 0 }
                ?: item.optJSONObject("app")?.optInt("appid", 0)?.takeIf { it > 0 }
                ?: 0
            if (appId <= 0 || hash.isBlank()) return@List null
            MarketSearchResult(
                appId = appId,
                name = asset.optString("market_name", "").ifBlank {
                    asset.optString("name", "")
                }.ifBlank { hash },
                marketHashName = hash,
                iconUrl = imageUrl(asset.optString("icon_url", "")),
                priceText = item.optString("strMinSellSubtotal", "").ifBlank {
                    item.optString("sell_price_text", "")
                },
                sellListings = if (item.has("cSellOrders")) {
                    item.optInt("cSellOrders", 0)
                } else {
                    item.optInt("sell_listings", 0)
                },
                type = asset.optString("type", ""),
                bucketGroupId = asset.optString("market_bucket_group_id", "")
            )
        }.filterNotNull()
    }

    /**
     * Steam 市场搜索的接口顺序不一定相关（部分接口按热门度/在手数量），
     * 例如搜“蛇噬武器箱”时完全同名物品可能排在第 25 位。
     * 这里只调整本地排序，不改变请求条件：完全同名 > 前缀 > 包含 > 其他，
     * 同档维持 Steam 返回顺序。
     */
    fun rankMarketSearchResults(
        results: List<MarketSearchResult>,
        query: String
    ): List<MarketSearchResult> {
        val keyword = query.trim()
        if (keyword.isEmpty()) return results
        val normalized = normalizeSearchText(keyword)
        if (normalized.isEmpty()) return results
        val indexed = results.withIndex()
        return indexed.sortedWith(
            compareBy<IndexedValue<MarketSearchResult>> { item ->
                searchRelevance(item.value, normalized)
            }.thenBy { it.index }
        ).map { it.value }
    }

    private fun normalizeSearchText(value: String): String =
        value.trim().lowercase(Locale.ROOT).replace(Regex("""\s+"""), " ")

    private fun searchRelevance(item: MarketSearchResult, normalizedQuery: String): Int {
        val names = listOf(item.name, item.marketHashName)
            .map(::normalizeSearchText)
            .filter { it.isNotEmpty() }
        if (names.any { it == normalizedQuery }) return 0
        if (names.any { it.startsWith(normalizedQuery) }) return 1
        if (names.any { it.contains(normalizedQuery) }) return 2
        return 3
    }

    fun formatMoney(cents: Long, currencyId: Int): String {
        val walletId = if (currencyId >= 2000) currencyId - 2000 else currencyId
        val meta = codeById[walletId]?.let { metaByCode[it] }
        val symbol = meta?.symbol ?: "¤"
        val prefix = meta?.prefix ?: true
        val absolute = abs(cents)
        val decimals = currencyDecimals(currencyId)
        var factor = 1L
        repeat(decimals) { factor *= 10 }
        val amount = if (decimals == 0) {
            "${absolute / factor}"
        } else {
            "${absolute / factor}.${(absolute % factor).toString().padStart(decimals, '0')}"
        }
        val sign = if (cents < 0) "-" else ""
        return if (prefix) "$sign$symbol$amount" else "$sign$amount $symbol"
    }

    fun currencyDecimals(currencyId: Int): Int {
        val walletId = if (currencyId >= 2000) currencyId - 2000 else currencyId
        val code = codeById[walletId] ?: return 2
        return when (code) {
            "JPY", "KRW", "TWD", "IDR", "CLP", "COP", "CRC", "VND" -> 0
            "KWD" -> 3
            else -> 2
        }
    }

    /** 把用户输入的金额解析为 Steam 使用的最小货币单位，非法输入返回 null。 */
    fun parsePriceCents(input: String, currencyId: Int): Long? {
        val clean = input.trim().replace(',', '.')
        if (clean.isEmpty() || clean.count { it == '.' } > 1) return null
        if (clean.any { !it.isDigit() && it != '.' }) return null
        val parts = clean.split(".")
        if (parts.size > 2) return null
        val wholePart = parts[0].ifEmpty { "0" }
        if (wholePart.length > 12) return null
        val whole = wholePart.toLongOrNull() ?: return null
        val fracPart = parts.getOrNull(1).orEmpty()
        val decimals = currencyDecimals(currencyId)
        if (decimals == 0) {
            if (fracPart.any { it != '0' }) return null
        } else if (fracPart.length > decimals) {
            if (fracPart.drop(decimals).any { it != '0' }) return null
        }
        val fraction = if (decimals == 0) {
            0L
        } else {
            fracPart.take(decimals).padEnd(decimals, '0').toLongOrNull() ?: return null
        }
        var factor = 1L
        repeat(decimals) { factor *= 10 }
        if (whole > (Long.MAX_VALUE - fraction) / factor) return null
        val cents = whole * factor + fraction
        return cents.takeIf { it > 0 }
    }

    /** 格式化输入框里的金额，不带货币符号。 */
    fun formatInputAmount(cents: Long, currencyId: Int): String {
        val decimals = currencyDecimals(currencyId)
        if (decimals == 0) return cents.toString()
        var factor = 1L
        repeat(decimals) { factor *= 10 }
        val whole = cents / factor
        val frac = (cents % factor).toString().padStart(decimals, '0')
        return "$whole.$frac"
    }

    /** 解析新版 `/market/orderbook` 响应。 */
    fun parseOrderBook(body: String): MarketOrderBook {
        val root = runCatching { JSONObject(body) }.getOrNull()
            ?: throw SteamApi.SteamApiException(2, "行情数据格式异常")
        val outer = root.optJSONObject("data")
            ?: throw SteamApi.SteamApiException(2, "行情数据格式异常")
        if (!outer.optBoolean("success", true)) {
            val message = outer.optString("message", "").ifBlank { "行情加载失败" }
            throw SteamApi.SteamApiException(2, message)
        }
        val data = outer.optJSONObject("data")
            ?: throw SteamApi.SteamApiException(2, "行情数据格式异常")
        // 未标明币种的订单簿不能被当作人民币行情用于填价和上架校验。
        val currencyId = data.longValue("eCurrency")?.toInt() ?: 0

        fun parseLevels(array: JSONArray?): List<MarketOrderLevel> {
            if (array == null) return emptyList()
            val result = ArrayList<MarketOrderLevel>(array.length() / 2)
            var index = 0
            while (index + 1 < array.length()) {
                val price = jsonLong(array.opt(index))
                val quantity = jsonLong(array.opt(index + 1))
                if (price != null && price > 0 && quantity != null &&
                    quantity > 0 && quantity <= Int.MAX_VALUE
                ) {
                    result.add(MarketOrderLevel(price, quantity.toInt()))
                }
                index += 2
            }
            return result
        }

        return MarketOrderBook(
            currencyId = currencyId,
            sellOrders = parseLevels(data.optJSONArray("rgCompactSellOrders")),
            buyOrders = parseLevels(data.optJSONArray("rgCompactBuyOrders")),
            sellOrderCount = data.longValue("cSellOrders")?.coerceIn(0, Int.MAX_VALUE.toLong())?.toInt() ?: 0,
            buyOrderCount = data.longValue("cBuyOrders")?.coerceIn(0, Int.MAX_VALUE.toLong())?.toInt() ?: 0
        )
    }

    /** 解析新版 `QueryPriceHistory` 响应；价格为货币单位（非分）。 */
    fun parsePriceHistory(body: String): MarketPriceHistory {
        val root = runCatching { JSONObject(body) }.getOrNull()
            ?: throw SteamApi.SteamApiException(2, "价格历史格式异常")
        val data = root.optJSONObject("data") ?: root
        val currencyId = data.longValue("ecurrency")?.toInt() ?: 23
        val array = data.optJSONArray("prices")
            ?: throw SteamApi.SteamApiException(2, "价格历史返回格式异常")
        val points = ArrayList<MarketPricePoint>(array.length())
        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index) ?: continue
            val time = item.longValue("time") ?: continue
            val price = item.optDouble("price_median", Double.NaN)
            if (!price.isFinite() || price < 0.0) continue
            val purchases = item.longValue("purchases")
                ?.coerceIn(0L, Int.MAX_VALUE.toLong())?.toInt() ?: 0
            points.add(MarketPricePoint(time, price, purchases))
        }
        return MarketPriceHistory(currencyId, points)
    }

    /** 解析 `QueryFeeStructure` 响应。 */
    fun parseFeeStructure(body: String, fallbackCurrencyId: Int): MarketFeeStructure {
        val root = runCatching { JSONObject(body) }.getOrNull()
            ?: throw SteamApi.SteamApiException(2, "手续费数据格式异常")
        val data = root.optJSONObject("data")
            ?: throw SteamApi.SteamApiException(2, "手续费数据格式异常")
        val steam = data.optJSONObject("steam_fee")
            ?: throw SteamApi.SteamApiException(2, "手续费数据格式异常")
        val publisher = data.optJSONObject("publisher_fee")
            ?: throw SteamApi.SteamApiException(2, "手续费数据格式异常")
        val steamRate = steam.optDouble("fee_rate", 0.05).takeIf { it.isFinite() && it >= 0.0 } ?: 0.05
        val publisherRate = publisher.optDouble("fee_rate", 0.10)
            .takeIf { it.isFinite() && it >= 0.0 } ?: 0.10
        val currencyId = steam.longValue("ecurrency")?.toInt() ?: fallbackCurrencyId
        // QueryFeeStructure 登录后会返回 wallet_info，里面才有钱包最小手续费/步进。
        val walletInfo = data.optJSONObject("wallet_info") ?: root.optJSONObject("wallet_info")
        val fallbackMinimum = if (currencyId == 23) 7L else 1L
        val walletMinimum = walletInfo?.longValue("wallet_market_minimum")
            ?: data.longValue("wallet_market_minimum")
            ?: root.longValue("wallet_market_minimum")
            ?: fallbackMinimum
        val walletIncrement = walletInfo?.longValue("wallet_currency_increment")
            ?: data.longValue("wallet_currency_increment")
            ?: root.longValue("wallet_currency_increment")
            ?: 1L
        return MarketFeeStructure(
            currencyId = currencyId,
            steamFeeRate = steamRate,
            publisherFeeRate = publisherRate,
            steamFeeCap = (steam.longValue("fee_cap") ?: 0L).coerceAtLeast(0L),
            publisherFeeCap = (publisher.longValue("fee_cap") ?: 0L).coerceAtLeast(0L),
            walletMinimum = walletMinimum.coerceAtLeast(1L),
            walletIncrement = walletIncrement.coerceAtLeast(1L)
        )
    }
}

/** Steam 市场手续费换算。价格单位均为货币最小单位（分）。 */
object MarketFees {
    private data class InternalQuote(
        val seller: Long,
        val steam: Long,
        val publisher: Long,
        val total: Long,
        val steamCapped: Boolean,
        val publisherCapped: Boolean
    )

    private fun normalizeAmount(value: Long, minimum: Long, increment: Long, roundUp: Boolean): Long {
        if (value <= minimum) return minimum
        var result = value
        if (increment > 1L) {
            val units = value.toDouble() / increment.toDouble()
            val magnitude = abs(units)
            val rounded = if (roundUp) ceil(magnitude) else floor(magnitude + 0.5)
            result = (if (units < 0.0) -rounded.toLong() else rounded.toLong()) * increment
        }
        return maxOf(result, minimum)
    }

    private fun feeFor(
        base: Long,
        rate: Double,
        feeCap: Long,
        minimum: Long,
        increment: Long
    ): Pair<Long, Boolean> {
        if (rate <= 0.00001) return 0L to false
        val raw = floor(base.toDouble() * rate).toLong()
        val amount = normalizeAmount(raw, minimum, increment, roundUp = false)
        val capped = feeCap > 0L && amount >= feeCap
        return (if (capped) feeCap else amount) to capped
    }

    private fun quoteInternal(sellerCents: Long, fees: MarketFeeStructure): InternalQuote {
        if (sellerCents <= 0L) return InternalQuote(0L, 0L, 0L, 0L, false, false)
        val minimum = fees.walletMinimum.coerceAtLeast(1L)
        val increment = fees.walletIncrement.coerceAtLeast(1L)
        val base = normalizeAmount(sellerCents, minimum, increment, roundUp = true)
        val (steam, steamCapped) = feeFor(base, fees.steamFeeRate, fees.steamFeeCap, minimum, increment)
        val (publisher, publisherCapped) =
            feeFor(base, fees.publisherFeeRate, fees.publisherFeeCap, minimum, increment)
        return InternalQuote(base, steam, publisher, base + steam + publisher, steamCapped, publisherCapped)
    }

    private fun InternalQuote.toQuote() = MarketFeeQuote(seller, steam, publisher, total)

    /** 从卖家到手金额计算买家支付价。 */
    fun quoteFromSeller(sellerCents: Long, fees: MarketFeeStructure): MarketFeeQuote? {
        if (sellerCents <= 0L) return null
        return quoteInternal(sellerCents, fees).toQuote()
    }

    private fun buyerQuote(buyerCents: Long, fees: MarketFeeStructure): InternalQuote? {
        if (buyerCents <= 0L) return null
        val minimum = fees.walletMinimum.coerceAtLeast(1L)
        // Steam 客户端要求买单/卖单价格不低于 3 × wallet_market_minimum。
        if (buyerCents / 3L < minimum) return null

        // 正向报价随到手价单调不减；步进会让相邻输入落在同一档。找首个不低于目标的输入。
        var low = minimum
        var high = buyerCents
        while (low < high) {
            val mid = low + (high - low) / 2L
            val total = quoteInternal(mid, fees).total
            if (total in 1L until buyerCents) low = mid + 1L else high = mid
        }
        val upper = quoteInternal(low, fees)
        if (upper.total == buyerCents || low == minimum) return upper
        val lower = quoteInternal(low - 1L, fees)
        // 下档若低于市场门槛则不可选；同距取高，避免无意降价。
        if (lower.total / 3L < minimum) return upper
        return if (upper.total < 0L || buyerCents - lower.total < upper.total - buyerCents) lower else upper
    }

    /**
     * 从买家支付的标售价反推卖家到手金额。无法精确匹配该标售价时返回 null。
     */
    fun quoteFromBuyer(buyerCents: Long, fees: MarketFeeStructure): MarketFeeQuote? {
        val quote = buyerQuote(buyerCents, fees) ?: return null
        if (quote.total != buyerCents) return null
        return quote.toQuote()
    }

    /** 标售价不是合法档位时，取 Steam 实际可成交的最近档位。 */
    fun quoteFromBuyerNearest(buyerCents: Long, fees: MarketFeeStructure): MarketFeeQuote? =
        buyerQuote(buyerCents, fees)?.toQuote()
}

/** 把 Steam 返回的价格历史按图表区间过滤/聚合。 */
object MarketHistory {
    private data class DayAccumulator(
        var weighted: Double = 0.0,
        var quantity: Long = 0L,
        var priceSum: Double = 0.0,
        var count: Int = 0
    )

    fun pointsForRange(
        history: MarketPriceHistory,
        range: PriceChartRange,
        nowSeconds: Long
    ): List<MarketPricePoint> {
        val cutoff = if (range == PriceChartRange.LIFETIME) Long.MIN_VALUE else nowSeconds - range.seconds
        val filtered = history.points
            .asSequence()
            .filter { it.timeSeconds >= cutoff }
            .sortedBy { it.timeSeconds }
            .toList()
        if (range != PriceChartRange.YEAR && range != PriceChartRange.LIFETIME) return filtered

        val buckets = linkedMapOf<Long, DayAccumulator>()
        for (point in filtered) {
            val day = Math.floorDiv(point.timeSeconds, 86_400L) * 86_400L
            val accumulator = buckets.getOrPut(day) { DayAccumulator() }
            accumulator.weighted += point.price * point.purchases
            accumulator.quantity += point.purchases.toLong()
            accumulator.priceSum += point.price
            accumulator.count++
        }
        return buckets.entries.map { (day, accumulator) ->
            val average = if (accumulator.quantity > 0L) {
                accumulator.weighted / accumulator.quantity
            } else if (accumulator.count > 0) {
                accumulator.priceSum / accumulator.count
            } else {
                0.0
            }
            MarketPricePoint(
                timeSeconds = day,
                price = average,
                purchases = accumulator.quantity.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
            )
        }
    }
}

private fun jsonLong(value: Any?): Long? = when (value) {
    is Number -> value.toLong()
    is String -> value.trim().toLongOrNull()
    else -> null
}

private fun JSONObject.longValue(key: String): Long? {
    val value = opt(key) ?: return null
    return when (value) {
        is Number -> value.toLong()
        is String -> value.trim().toLongOrNull()
        else -> null
    }
}

private fun JSONObject.stringValue(key: String): String {
    val value = opt(key) ?: return ""
    if (value == JSONObject.NULL) return ""
    return value.toString().trim()
}
