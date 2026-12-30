package com.dsh.steamguard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MarketOrderTest {
    private val fees = MarketFeeStructure(
        currencyId = 23,
        steamFeeRate = 0.05,
        publisherFeeRate = 0.10
    )
    private val lowValueFees = fees.copy(walletMinimum = 7L)

    @Test
    fun parseOrderBookReadsCompactOrders() {
        val book = MarketParser.parseOrderBook(
            """{"data":{"success":true,"data":{"eCurrency":23,"cBuyOrders":3,"cSellOrders":5,
               "rgCompactBuyOrders":[19127,17,19124,28],"rgCompactSellOrders":[19539,1,19699,2]}}}"""
        )
        assertEquals(23, book.currencyId)
        assertEquals(3, book.buyOrderCount)
        assertEquals(5, book.sellOrderCount)
        assertEquals(2, book.buyOrders.size)
        assertEquals(MarketOrderLevel(19127, 17), book.buyOrders.first())
        assertEquals(MarketOrderLevel(19699, 2), book.sellOrders.last())
    }

    @Test
    fun parseFeeStructureReadsRates() {
        val parsed = MarketParser.parseFeeStructure(
            """{"data":{"steam_fee":{"ecurrency":23,"fee_rate":0.05,"fee_cap":"0"},
               "publisher_fee":{"ecurrency":23,"fee_rate":0.1,"fee_cap":"0"}}}""",
            fallbackCurrencyId = 1
        )
        assertEquals(23, parsed.currencyId)
        assertEquals(0.05, parsed.steamFeeRate, 1e-6)
        assertEquals(0.10, parsed.publisherFeeRate, 1e-6)
        assertEquals(7L, parsed.walletMinimum)
        assertEquals(1L, parsed.walletIncrement)
    }

    @Test
    fun parseFeeStructureReadsWalletMinimumFromWalletInfo() {
        val parsed = MarketParser.parseFeeStructure(
            """{"data":{"steam_fee":{"ecurrency":23,"fee_rate":0.05,"fee_cap":"0"},
               "publisher_fee":{"ecurrency":23,"fee_rate":0.1,"fee_cap":"0"},
               "wallet_info":{"wallet_market_minimum":"7","wallet_currency_increment":"1"}}}""",
            fallbackCurrencyId = 23
        )
        assertEquals(7L, parsed.walletMinimum)
        assertEquals(1L, parsed.walletIncrement)
    }

    @Test
    fun feesConvertBetweenBuyerAndSellerPrices() {
        val fromSeller = MarketFees.quoteFromSeller(870L, fees)!!
        assertEquals(870L, fromSeller.sellerCents)
        assertEquals(43L, fromSeller.steamFeeCents)
        assertEquals(87L, fromSeller.publisherFeeCents)
        assertEquals(1000L, fromSeller.buyerCents)

        val fromBuyer = MarketFees.quoteFromBuyer(1000L, fees)!!
        assertEquals(870L, fromBuyer.sellerCents)
        assertEquals(1000L, fromBuyer.buyerCents)
        assertNull(MarketFees.quoteFromBuyer(999L, fees))
    }

    @Test
    fun nearestBuyerPriceSnapsToClosestValidTier() {
        val snapped = MarketFees.quoteFromBuyerNearest(22L, lowValueFees)!!
        assertEquals(8L, snapped.sellerCents)
        assertEquals(7L, snapped.steamFeeCents)
        assertEquals(7L, snapped.publisherFeeCents)
        assertEquals(22L, snapped.buyerCents)
        assertNull(MarketFees.quoteFromBuyerNearest(20L, lowValueFees))
        assertEquals(1000L, MarketFees.quoteFromBuyerNearest(1000L, fees)!!.buyerCents)
    }

    @Test
    fun lowValueCnyPriceIsConvertedToSellerProceeds() {
        val quote = MarketFees.quoteFromBuyer(29L, lowValueFees)!!
        assertEquals(15L, quote.sellerCents)
        assertEquals(7L, quote.steamFeeCents)
        assertEquals(7L, quote.publisherFeeCents)
        assertEquals(29L, quote.buyerCents)
        // 挂牌卖出时 Steam 的 price 参数是卖家到手价：15 分会显示为买家支付 29 分。
        assertEquals(29L, MarketFees.quoteFromSeller(quote.sellerCents, lowValueFees)!!.buyerCents)
    }

    @Test
    fun formatInputAmountOmitsCurrencyAndKeepsDecimals() {
        assertEquals("21.00", MarketParser.formatInputAmount(2100L, 23))
        assertEquals("8.70", MarketParser.formatInputAmount(870L, 23))
        assertEquals("1200", MarketParser.formatInputAmount(1200L, 8))
    }

    @Test
    fun historyAggregatesYearlyPointsByDay() {
        val day = 86_400L * 100L
        val history = MarketPriceHistory(
            currencyId = 23,
            points = listOf(
                MarketPricePoint(day + 100L, 10.0, 1),
                MarketPricePoint(day + 200L, 20.0, 3),
                MarketPricePoint(day + 86_500L, 30.0, 1)
            )
        )
        val raw = MarketHistory.pointsForRange(history, PriceChartRange.MONTH, day + 200_000L)
        assertEquals(3, raw.size)
        val yearly = MarketHistory.pointsForRange(history, PriceChartRange.YEAR, day + 200_000L)
        assertEquals(2, yearly.size)
        assertEquals(17.5, yearly.first().price, 1e-6)
        assertEquals(4, yearly.first().purchases)
    }
}
