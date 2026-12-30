package com.dsh.steamguard

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class MarketTest {
    private fun rawListing(
        id: String,
        price: Long = 7,
        fee: Long = 14,
        status: Int = 1,
        active: Boolean = true,
        finishHold: Long = 0
    ): JSONObject {
        val listing = JSONObject()
            .put("listingid", id)
            .put("time_created", 1700000000)
            .put("status", status)
            .put("active", active)
            .put("time_finish_hold", finishHold)
            .put("price", price.toString())
            .put("fee", fee.toString())
            .put("currencyid", "2023")
            .put("converted_price", price.toString())
            .put("converted_fee", fee.toString())
            .put("converted_currencyid", "2023")
            .put(
                "asset",
                JSONObject()
                    .put("appid", 730)
                    .put("id", "asset$id")
                    .put("contextid", "2")
                    .put("amount", "1")
            )
            .put("publisher_fee_percent", 0.1)
            .put("has_pending_price_change", false)
        val description = JSONObject()
            .put("appid", 730)
            .put("market_hash_name", "AK-47 | Redline")
            .put("market_name", "AK-47 | 红线")
            .put("name", "AK-47 | Redline")
            .put("type", "步枪")
            .put("icon_url", "iconhash$id")
        return JSONObject()
            .put("listing", listing)
            .put("description", description)
            .put("recent_price", 21)
            .put("recent_price_currency", 23)
    }

    private fun arrayOf(items: List<JSONObject>): JSONArray {
        val arr = JSONArray()
        items.forEach { arr.put(it) }
        return arr
    }

    private fun pagedJson(items: List<JSONObject>, total: Int, eResult: Int = 1): String {
        val data = JSONObject()
            .put("eResult", eResult)
            .put("rgItems", arrayOf(items))
            .put("cTotal", total)
        return JSONObject().put("data", data).toString()
    }

    private fun legacyJson(items: List<JSONObject>, more: Boolean, total: Int): String {
        val data = JSONObject()
            .put("eResult", 1)
            .put("rgListings", arrayOf(items))
            .put("bMore", more)
            .put("cTotalListings", total)
        return JSONObject().put("data", data).toString()
    }

    @Test
    fun parsesPagedListingAndPrices() {
        val page = MarketParser.parsePage(pagedJson(listOf(rawListing("123")), total = 1), 0, 100)
        assertNotNull(page)
        assertFalse(page!!.legacy)
        assertFalse(page.more)
        val item = page.listings.single()
        assertEquals("123", item.listingId)
        assertEquals("AK-47 | 红线", item.displayName)
        assertEquals("¥0.07", item.sellerPrice)
        assertEquals("¥0.21", item.buyerPrice)
        assertEquals(
            "https://community.steamstatic.com/economy/image/iconhash123/96fx96f",
            item.iconUrl
        )
    }

    @Test
    fun parsesLegacyListing() {
        val page = MarketParser.parsePage(
            legacyJson(listOf(rawListing("7")), more = true, total = 2),
            start = 0,
            count = 50
        )
        assertNotNull(page)
        assertTrue(page!!.legacy)
        assertTrue(page.more)
        assertEquals(2, page.total)
        assertEquals("7", page.listings.single().listingId)
    }

    @Test
    fun count100FallsBackTo50() {
        val legacy = legacyJson(listOf(rawListing("1")), more = false, total = 1)
        assertNull(MarketParser.parsePage(legacy, 0, 100))
        val e8 = JSONObject().put("data", JSONObject().put("eResult", 8)).toString()
        assertNull(MarketParser.parsePage(e8, 0, 100))
        val items = (1..50).map { rawListing(it.toString()) }
        val paged = pagedJson(items, total = 120)
        assertNull(MarketParser.parsePage(paged, 0, 100))
    }

    @Test
    fun skipsInactiveAndHeldListings() {
        val items = listOf(
            rawListing("1", active = false),
            rawListing("2", status = 2),
            rawListing("3", finishHold = Long.MAX_VALUE / 2),
            rawListing("4")
        )
        val page = MarketParser.parsePage(pagedJson(items, total = 4), 0, 100)
        assertNotNull(page)
        assertEquals(listOf("4"), page!!.listings.map { it.listingId })
    }

    @Test
    fun rejectsIncompletePagedResponse() {
        val body = pagedJson(listOf(rawListing("1")), total = 3)
        assertThrows(SteamApi.SteamApiException::class.java) {
            MarketParser.parsePage(body, 0, 50)
        }
    }

    @Test
    fun rejectsNeedsAuth() {
        val body = JSONObject().put("needauth", true).toString()
        assertThrows(SteamApi.SessionExpiredException::class.java) {
            MarketParser.parsePage(body, 0, 50)
        }
    }

    @Test
    fun cancelOnlyAcceptsDataOne() {
        MarketParser.parseCancel("{\"data\":1}")
        val rejected = assertThrows(SteamApi.SteamApiException::class.java) {
            MarketParser.parseCancel("{\"data\":8}")
        }
        assertEquals(8, rejected.eresult)
        assertThrows(SteamApi.SteamApiException::class.java) {
            MarketParser.parseCancel("{\"data\":{\"success\":true}}")
        }
    }

    @Test
    fun formatsCurrency() {
        assertEquals("¥0.07", MarketParser.formatMoney(7, 2023))
        assertEquals("¥12.34", MarketParser.formatMoney(1234, 2023))
        assertEquals("$12.34", MarketParser.formatMoney(1234, 2001))
        assertEquals("5.00 ₴", MarketParser.formatMoney(500, 2018))
        assertEquals("¤12.34", MarketParser.formatMoney(1234, 9999))
    }
}
