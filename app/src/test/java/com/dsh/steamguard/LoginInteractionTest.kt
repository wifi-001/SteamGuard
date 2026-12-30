package com.dsh.steamguard

import org.junit.Assert.*
import org.junit.Test
import java.util.Base64

class LoginInteractionTest {
    @Test fun typingCompletesOnlyOnceAndUnchangedTextDoesNotRetry() {
        var text = ""
        val submitted = mutableListOf<String>()
        fun edit(value: String) = handleLoginCodeEdit(text, value, { text = it }, { submitted.add(it) })
        for (value in listOf("a", "ab", "ab3", "ab34", "ab3", "ab34")) edit(value)
        assertTrue(submitted.isEmpty())
        for (value in listOf("ab34c", "AB34C", "AB34C ", "AB34Cx")) edit(value)
        assertEquals(listOf("AB34C"), submitted)
    }

    @Test fun fullPasteSubmitsAndPartialPasteWaits() {
        val submitted = mutableListOf<String>()
        handleLoginCodeEdit("", "x-y1", {}, { submitted.add(it) })
        assertTrue(submitted.isEmpty())
        handleLoginCodeEdit("", "xy-123\n", {}, { submitted.add(it) })
        handleLoginCodeEdit("AB", "ABzz-567", {}, { submitted.add(it) })
        assertEquals(listOf("XY123", "ZZ567"), submitted)
    }

    @Test fun scannerRequiresValidatedUnexpiredAccountWithGuard() {
        val payload = Base64.getUrlEncoder().withoutPadding().encodeToString("""{"exp":120}""".toByteArray())
        val acc = Account.fromRaw("""{"steamid":"76561198000000001","shared_secret":"AQID","AccessToken":"test.$payload.test"}""")!!
        assertTrue(canScanLogin(acc, SessionStatus.VALID, 119))
        assertFalse(canScanLogin(acc, SessionStatus.VALID, 120))
        assertFalse(canScanLogin(acc, SessionStatus.EXPIRED, 110))
        assertFalse(canScanLogin(acc, SessionStatus.UNKNOWN, 110))
        assertFalse(canScanLogin(acc.copy(sharedSecret = ""), SessionStatus.VALID, 110))
        assertFalse(canScanLogin(acc.copy(accessToken = ""), SessionStatus.VALID, 110))
        assertFalse(canScanLogin(acc.copy(steamId = ""), SessionStatus.VALID, 110))
        assertFalse(canScanLogin(null, SessionStatus.VALID, 110))
    }
}
