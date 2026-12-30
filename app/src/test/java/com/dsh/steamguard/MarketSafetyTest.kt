package com.dsh.steamguard

import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class MarketSafetyTest {
    private val sale = PendingSale("a", "730:2:100", "1000", false, 1000L)
    private fun item(id: Int) = Confirmation("$id", 3, "同名", emptyList(), "", "n$id", 0L)

    @Test fun sellFlagsAcceptNumbersAndNeverTreatZeroAsListing() {
        fun parse(fields: String) = InventoryParser.parseSellResult("""{"success":true,$fields}""")
        assertTrue(parse(""""listingid":0""").pending)
        assertTrue(parse(""""listingid":199,"needs_mobile_confirmation":1""").pending)
        assertTrue(parse(""""listingid":"199","needs_email_confirmation":"1" """).emailConfirmation)
        assertFalse(parse(""""listingid":"199","requires_confirmation":false""").pending)
    }

    @Test fun saleLocksSurviveReloadAndMatchOnlyExactAccountAndListing() {
        val initial = PendingSales(null)
        initial.add(sale)
        initial.add(sale.copy(account = "b"))
        initial.add(sale.copy(asset = "730:2:101", listing = null))
        val restored = PendingSales(initial.encode())
        assertTrue(restored.resolve("a", setOf("100")).isEmpty())
        assertEquals(setOf(sale.asset), restored.resolve("a", setOf("1000")))
        assertEquals(setOf("730:2:101"), restored.assets("a"))
        assertEquals(setOf(sale.asset), restored.assets("b"))
        restored.forget("a")
        assertTrue(restored.assets("a").isEmpty())
        assertFalse(restored.assets("b").isEmpty())
    }

    @Test fun staleSnapshotOrUnrelatedConfirmationCannotClearNewLock() {
        val state = PendingSales(null)
        state.add(sale.copy(listing = null))
        val before = state.snapshot("a")
        assertFalse(state.observe("a", emptyList(), 5999L))
        assertFalse(state.observe("a", listOf(item(1)), 7000L))
        assertTrue(state.observe("a", emptyList(), 8000L))
        assertFalse(state.reconcile(before, setOf(sale.asset)))
        val cleared = state.snapshot("a")
        state.observe("a", listOf(item(1)), 9000L)
        assertFalse(state.reconcile(cleared, setOf(sale.asset)))
        state.add(sale.copy(created = 10000L))
        assertFalse(state.reconcile(before, emptySet()))
        assertTrue(state.reconcile(state.snapshot("a"), emptySet()))
    }

    @Test fun successfulQueueAndLaterInventoryAreBothRequiredForReturnedAsset() {
        val state = PendingSales(null)
        state.add(sale)
        state.add(sale.copy(asset = "730:2:999", email = true, listing = null))
        assertFalse(state.observe("a", listOf(item(1).copy(creatorId = "1000")), 6000L))
        assertTrue(state.observe("a", emptyList(), 7000L))
        assertTrue(state.reconcile(state.snapshot("a"), state.assets("a")))
        assertEquals(setOf("730:2:999"), state.assets("a"))
    }

    @Test fun delistSeparatesThrottleAuthAmbiguityAndSingleRejection() {
        fun response(body: String, code: Int = 200, header: String? = null) =
            RawResponse(code, body.toByteArray(), header, null)
        for (reply in listOf(response("", 429), response("{}", header = "84"),
            response("""{"data":84}"""), response("""{"error":"too many requests"}"""))) {
            assertEquals(84, assertThrows(SteamApi.SteamApiException::class.java) { parseDelistResponse(reply) }.eresult)
        }
        assertThrows(SteamApi.SessionExpiredException::class.java) { parseDelistResponse(response("", 403)) }
        for (reply in listOf(response("{}"), response("", 503), response("""{"data":1,"success":false}"""),
            response("""{"data":1}""", header = "2"), response("""{"data":16}"""))) {
            assertThrows(IOException::class.java) { parseDelistResponse(reply) }
        }
        assertEquals(2, assertThrows(SteamApi.SteamApiException::class.java) {
            parseDelistResponse(response("""{"data":2,"message":"失败"}"""))
        }.eresult)
        parseDelistResponse(response("""{"data":1}"""))
    }

    @Test fun cooldownDoesNotRestartWhenMoreRequestsArrive() {
        assertEquals(0L, confirmationDelay(0L, 1000L))
        assertEquals(3000L, confirmationDelay(1000L, 3000L))
        assertEquals(1L, confirmationDelay(1000L, 5999L))
        assertEquals(0L, confirmationDelay(1000L, 6000L))
        assertEquals(0L, confirmationDelay(1000L, 900L))
    }

    @Test fun stopKeepsInFlightBatchAndNeverStartsAnother() = runBlocking {
        val items = (1..(CONFIRM_BATCH_SIZE + 3)).map(::item)
        for (stopDuringPause in listOf(false, true)) {
            var stop = false
            var progress = 0
            var calls = 0
            val run = processConfirmations(items, true, { 1L }, { _, _, _ ->
                calls++
                if (!stopDuringPause) stop = true
                true
            }, { error("停止后不再核对") }, { stop = true }, { stop }, { progress = it })
            assertEquals(1, calls)
            assertEquals(CONFIRM_BATCH_SIZE, progress)
            assertEquals(items.take(progress).map { it.id }.toSet(), run.succeeded)
            assertTrue(run.unknown.isEmpty())
        }
    }
}
