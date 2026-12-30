package com.dsh.steamguard

import java.util.Base64
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class AccountLoginTest {
    private val id = "76561198000000001"
    private val source = """{"account_name":"demo","steamid":"$id","shared_secret":"AQID",
        "identity_secret":"BAUG","device_id":"android:demo","revocation_code":"sample"}"""

    @Test fun passwordOrQrAccountSurvivesReloadWithoutGuard() {
        val acc = loggedInAccount(null, id, "demo", "a", "r")
        assertFalse(acc.hasGuard)
        assertFalse(acc.canConfirm)
        assertEquals(id, acc.key)
        assertEquals(acc, Account.fromRaw(normalizeRawSession(acc.raw)))
        assertNull(Account.fromRaw("""{"steamid":"$id","access_token":"a"}"""))
        assertThrows(IllegalArgumentException::class.java) { acc.tokenOnlyRaw() }
    }

    @Test fun sameAccountLoginPreservesGuardAndRejectsDifferentId() {
        val token = Account.fromRaw(source)!!
        val acc = loggedInAccount(token, id, "demo", "new", "r")
        assertTrue(acc.canConfirm)
        assertEquals(token.sharedSecret, acc.sharedSecret)
        assertEquals(token.identitySecret, acc.identitySecret)
        assertThrows(IllegalStateException::class.java) { loggedInAccount(token, "123", "other", "a", "r") }
    }

    @Test fun mixedAliasesAndTopLevelTokensStayInSync() {
        val raw = JSONObject(source).put("AccessToken", "old").put("RefreshToken", "old-r")
            .put("SessionID", "local").put("session", JSONObject().put("access_token", "old"))
            .put("Session", JSONObject().put("refreshToken", "old-r")).toString()
        val updated = JSONObject(updateRawTokens(raw, "new", "new-r"))
        assertEquals("new", updated.getString("AccessToken"))
        assertEquals("new-r", updated.getString("RefreshToken"))
        assertEquals("new", updated.getJSONObject("session").getString("access_token"))
        assertEquals("new-r", updated.getJSONObject("Session").getString("refreshToken"))
        assertEquals("local", updated.getJSONObject("Session").getString("SessionID"))
        assertEquals("new-r", Account.fromRaw(updateRawTokens(updated.toString(), "next", null))!!.refreshToken)
    }

    @Test fun tokenOnlyExportHasNoSessionOrArbitrarySecrets() {
        val raw = JSONObject(source).put("session", JSONObject().put("AccessToken", "sensitive"))
            .put("Session", JSONObject().put("refresh_token", "sensitive"))
            .put("password", "sensitive").put("other", JSONObject().put("cookie", "sensitive"))
            .put("AccessToken", "sensitive").toString()
        val stripped = Account.fromRaw(raw)!!.tokenOnlyRaw()
        assertFalse(stripped.contains("sensitive"))
        val token = Account.fromRaw(stripped)!!
        assertTrue(token.canConfirm)
        assertEquals(id, token.steamId)
        assertEquals("", token.sessionId)
        assertEquals("仅本地令牌", accountLabel(token, SessionStatus.EXPIRED, 10L))
    }

    @Test fun qrChallengeRequiresMatchingSteamClient() {
        val bytes = ProtoWriter().writeVarint(1, -1L)
            .writeString(2, "https://s.team/q/1/18446744073709551615")
            .writeBytes(3, byteArrayOf(9, 10)).writeFloat(4, 3f).toByteArray()
        val session = parseQrSignIn(bytes)
        assertEquals(-1L, session.clientId)
        assertEquals(3f, session.intervalSeconds)
        assertArrayEquals(byteArrayOf(9, 10), session.requestId)
        for (value in listOf("https://s.team/q/1/2", "https://elsewhere.invalid/q/1/1", "http://s.team/q/1/1")) {
            assertThrows(IllegalArgumentException::class.java) { checkedChallenge(value, 1L) }
        }
    }

    private fun token(subject: String) = "header." + Base64.getUrlEncoder().withoutPadding()
        .encodeToString("""{"sub":"$subject","exp":20}""".toByteArray()) + ".test"

    @Test fun mismatchedQrLoginCannotReplaceExistingAccount() {
        val result = AuthPollResult(0L, "", token(id), token(id), true, "demo", "", "")
        assertEquals(id.toLong(), loginSteamId(0L, result))
        assertThrows(IllegalStateException::class.java) { loginSteamId(123L, result) }
        assertThrows(IllegalStateException::class.java) { loginSteamId(0L, result.copy(accessToken = token("123"))) }
        assertThrows(IllegalStateException::class.java) {
            loginSteamId(id.toLong(), result.copy(accessToken = "", refreshToken = "无账号信息"))
        }
    }

    @Test fun sessionLabelsDoNotClaimUncheckedLogin() {
        val acc = loggedInAccount(null, id, "demo", token(id), "refresh")
        assertEquals("待验证", accountLabel(acc, SessionStatus.UNKNOWN, 10L))
        assertEquals("已登录", accountLabel(acc, SessionStatus.VALID, 10L))
        assertEquals("需要重新验证", accountLabel(acc, SessionStatus.VALID, 20L))
        assertEquals("登录失效", accountLabel(acc, SessionStatus.EXPIRED, 10L))
    }
}
