package com.dsh.steamguard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class SellPriceCheckTest {
    private val cny = MarketFeeStructure(23, 0.05, 0.10, walletMinimum = 7L)

    @Test
    fun exactCnyPricesStayStableAcrossRepeatedCommits() {
        for ((buyer, seller) in listOf(106L to 90L, 107L to 91L)) {
            val exact = MarketFees.quoteFromBuyer(buyer, cny)!!
            assertEquals(seller, exact.sellerCents)
            assertEquals(exact, MarketFees.quoteFromSeller(seller, cny))
            var text = MarketParser.formatInputAmount(buyer, 23)
            repeat(10) {
                val parsed = MarketParser.parsePriceCents(text, 23)!!
                val quote = MarketFees.quoteFromBuyerNearest(parsed, cny)!!
                assertEquals(exact, quote)
                text = MarketParser.formatInputAmount(quote.buyerCents, 23)
            }
        }
        assertNull(MarketFees.quoteFromBuyer(105L, cny))
        assertEquals(106L, MarketFees.quoteFromBuyerNearest(105L, cny)!!.buyerCents)
        assertNull(MarketFees.quoteFromBuyerNearest(20L, cny))
    }

    @Test
    fun reverseMatchesForwardEnumerationWithCapsIncrementsAndFeeJumps() {
        for (fees in listOf(
            cny,
            cny.copy(walletIncrement = 5L),
            cny.copy(steamFeeCap = 11L, publisherFeeCap = 19L),
            cny.copy(walletMinimum = 1L, publisherFeeRate = 0.0, walletIncrement = 10L),
            cny.copy(walletMinimum = 1L, steamFeeRate = 0.15, publisherFeeRate = 0.2)
        )) {
            val minimum = 3L * fees.walletMinimum
            val valid = (1L..600L).map { MarketFees.quoteFromSeller(it, fees)!! }
                .filter { it.buyerCents >= minimum }
            for (buyer in minimum..500L) {
                val expected = valid.minWith(compareBy<MarketFeeQuote> { abs(it.buyerCents - buyer) }
                    .thenByDescending { it.buyerCents })
                assertEquals("$fees / $buyer", expected, MarketFees.quoteFromBuyerNearest(buyer, fees))
                assertEquals(expected.takeIf { it.buyerCents == buyer }, MarketFees.quoteFromBuyer(buyer, fees))
                assertEquals(expected, MarketFees.quoteFromBuyerNearest(expected.buyerCents, fees))
            }
        }
    }

    @Test
    fun lowPriceUsesStrictBoundaryAndActualBuyerPrice() {
        assertFalse(SellPriceCheck.isLow(70L, 100L))
        assertTrue(SellPriceCheck.isLow(69L, 100L))
        assertTrue(SellPriceCheck.isLow(70L, 101L))
        assertFalse(SellPriceCheck.isLow(71L, 101L))
        assertFalse(SellPriceCheck.isLow(1L, null))
        assertFalse(SellPriceCheck.isLow(0L, 101L))
        assertTrue(SellPriceCheck.isLow(1L, Long.MAX_VALUE))
        assertFalse(SellPriceCheck.isLow(Long.MAX_VALUE, Long.MAX_VALUE))
        val quote = MarketFees.quoteFromBuyerNearest(105L, cny)!!
        assertFalse(SellPriceCheck.isLow(quote.buyerCents, 151L))
    }

    @Test
    fun onlyFreshMatchingSellLevelsAreEvidence() {
        val book = MarketOrderBook(
            23,
            listOf(MarketOrderLevel(150L, 1), MarketOrderLevel(100L, 3), MarketOrderLevel(50L, 0)),
            listOf(MarketOrderLevel(40L, 2)), 2, 1
        )
        val floor = SellPriceCheck.floor(book, 2023, 1000L)
        assertEquals(100L, SellPriceCheck.freshCents(floor, 31_000L))
        assertNull(SellPriceCheck.freshCents(floor, 31_001L))
        assertNull(SellPriceCheck.floor(book, 1, 1000L).cents)
        val unknown = MarketParser.parseOrderBook("""{"data":{"data":{"rgCompactSellOrders":[200,1]}}}""")
        assertNull(SellPriceCheck.floor(unknown, 23, 1000L).cents)
        val empty = SellPriceCheck.floor(book.copy(sellOrders = emptyList()), 23, 1000L)
        assertNull(empty.cents)
        assertFalse(SellPriceCheck.needsRefresh(50L, empty, "¥ 3.00", 23, 1005L))
        assertFalse(SellPriceCheck.needsRefresh(90L, floor, "¥ 3.00", 23, 1005L))
        assertTrue(SellPriceCheck.needsRefresh(60L, floor, null, 23, 31_001L))
    }

    @Test
    fun cachedReferenceTriggersOnlyTargetedRechecks() {
        fun check(price: String?, currency: Int = 23) =
            SellPriceCheck.needsRefresh(70L, null, price, currency, 1000L)
        assertTrue(check("¥ 1.01"))
        assertTrue(check("￥1,234.56", 2023))
        assertFalse(check("¥ 1.00"))
        assertFalse(check("¥ 2.00", 1))
        assertFalse(check("$ 2.00"))
        assertFalse(check("¥ 1,01"))
        assertFalse(check("—"))
        assertFalse(check(null))
    }
}
