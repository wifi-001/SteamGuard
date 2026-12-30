package com.dsh.steamguard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MarketPriceTest {
    @Test
    fun parseLowestPriceReadsPrice() {
        assertEquals(
            "¥ 2.91",
            MarketPriceParser.parseLowestPrice(
                """{"success":true,"lowest_price":"¥ 2.91","volume":"21,139","median_price":"¥ 2.93"}"""
            )
        )
    }

    @Test
    fun parseLowestPriceRejectsFailure() {
        assertNull(MarketPriceParser.parseLowestPrice("""{"success":false}"""))
        assertNull(MarketPriceParser.parseLowestPrice("not json"))
    }

    @Test
    fun priceKeyIncludesAppAndItem() {
        assertEquals("730|Fracture Case", inventoryPriceKey(730, " Fracture Case "))
    }
}
