package com.dsh.steamguard

import org.junit.Assert.assertEquals
import org.junit.Test

class MarketGroupTest {
    private fun listing(
        id: String,
        price: Long = 100,
        amount: Int = 1,
        hash: String = "AK-47 | Redline",
        appId: Int = 730,
        currencyId: Int = 23
    ) = MarketListing(
        listingId = id,
        appId = appId,
        assetId = "asset$id",
        contextId = "2",
        amount = amount,
        name = "AK-47 | 红线",
        marketHashName = hash,
        iconUrl = "",
        type = "步枪",
        sellerCents = price,
        buyerCents = price + 21,
        currencyId = currencyId,
        timeCreated = 1_700_000_000,
        hasPendingPriceChange = false
    )

    @Test
    fun mergesSameItemAndSamePrice() {
        val groups = groupMarketListings(
            listOf(
                listing("1", price = 100, amount = 1),
                listing("2", price = 100, amount = 2),
                listing("3", price = 200),
                listing("4", price = 100, hash = "AWP | Asiimov")
            )
        )
        assertEquals(3, groups.size)
        val merged = groups.first()
        assertEquals(setOf("1", "2"), merged.listingIds)
        assertEquals(3, merged.totalAmount)
        assertEquals("1", merged.representative.listingId)
    }

    @Test
    fun separatesDifferentCurrencyOrApp() {
        val a = listing("1")
        val groups = groupMarketListings(
            listOf(
                a,
                listing("2", currencyId = 29),
                listing("3", appId = 753),
                a.copy(listingId = "4")
            )
        )
        assertEquals(3, groups.size)
        assertEquals(setOf("1", "4"), groups.first().listingIds)
    }
}
