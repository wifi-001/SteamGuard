package com.dsh.steamguard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class InventoryTest {
    @Test
    fun parseContextsReadsAllAppsAndSkipsEmpty() {
        val html = "var g_rgAppContextData = {\"753\":{\"appid\":753,\"name\":\"Steam\",\"rgContexts\":{\"6\":{\"id\":\"6\",\"asset_count\":12}}},\"730\":{\"appid\":730,\"name\":\"Counter-Strike 2\",\"rgContexts\":{\"2\":{\"id\":2,\"asset_count\":4},\"7\":{\"asset_count\":0}}},\"123\":{\"appid\":123,\"name\":\"Some Game\",\"contexts\":{\"1\":{\"id\":\"1\",\"asset_count\":1}}}};\r\n"
        val contexts = InventoryParser.parseContexts(html)
        assertEquals(
            setOf(
                InventoryContext(753, "6", "Steam"),
                InventoryContext(730, "2", "CS2"),
                InventoryContext(123, "1", "Some Game")
            ),
            contexts.toSet()
        )
    }

    @Test
    fun parseContextsAcceptsEmptyArray() {
        assertTrue(InventoryParser.parseContexts("var g_rgAppContextData = [];\n").isEmpty())
    }

    @Test
    fun parseContextsReportsPrivateInventory() {
        try {
            InventoryParser.parseContexts("<div>inventory is currently private.</div>")
            fail("expected error")
        } catch (e: SteamApi.SteamApiException) {
            assertEquals(2, e.eresult)
        }
    }

    @Test
    fun categoryForItemGroupsByGameAndCardGame() {
        assertEquals("CS2", InventoryParser.categoryForItem("普通级 武器箱", "CS2"))
        assertEquals("CS2", InventoryParser.categoryForItem("军规级 步枪|StatTrak™", "CS2"))
        assertEquals("Dead Cells 集换式卡牌", InventoryParser.categoryForItem("Dead Cells 集换式卡牌", "Dead Cells"))
        assertEquals("Some Game 集换式卡牌", InventoryParser.categoryForItem("Trading Card", "Some Game"))
        assertEquals("其他", InventoryParser.categoryForItem("", ""))
    }

    @Test
    fun categoryLabelOmitsCardSuffix() {
        assertTrue(InventoryParser.isCardCategory("Dead Cells 集换式卡牌"))
        assertEquals("Dead Cells", InventoryParser.categoryLabel("Dead Cells 集换式卡牌"))
        assertEquals("CS2", InventoryParser.categoryLabel("CS2"))
        assertEquals("Some Game", InventoryParser.categoryLabel("Some Game 集换式卡牌"))
    }
}
