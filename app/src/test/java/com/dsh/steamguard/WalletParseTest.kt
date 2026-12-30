package com.dsh.steamguard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class WalletParseTest {
    @Test
    fun parsesBillingInfoWallet() {
        val info = parseWalletInfoResponse(
            """{"data":{"success":true,"wallet_info":{"wallet_balance":"12345","wallet_currency":23,"wallet_delayed_balance":"200"}}}"""
        )
        assertEquals(12345L, info.balanceCents)
        assertEquals(23, info.currencyId)
        assertEquals(200L, info.delayedCents)
    }

    @Test
    fun parsesNestedWalletInfo() {
        val info = parseWalletInfoResponse(
            """{"data":{"success":true,"data":{"wallet_info":{"wallet_balance":99,"wallet_currency":1}}}}"""
        )
        assertEquals(99L, info.balanceCents)
        assertEquals(1, info.currencyId)
        assertEquals(0L, info.delayedCents)
    }

    @Test
    fun rejectsFailedBillingInfo() {
        assertThrows(SteamApi.SteamApiException::class.java) {
            parseWalletInfoResponse("""{"data":{"success":false,"eResult":21}}""")
        }
    }

    @Test
    fun derivesSteamFriendCode() {
        assertEquals("22202", steamFriendCode("76561197960287930"))
        assertEquals(null, steamFriendCode("not-a-number"))
    }
}
