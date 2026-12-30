package com.dsh.steamguard

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.util.Base64

class AccountMergeTest {
    private val id = "76561198000000001"
    private val other = "76561198000000002"
    private val now = 100L
    private fun fake(sub: String = id, expiry: Long = 10) = "test." + Base64.getUrlEncoder().withoutPadding()
        .encodeToString("""{"sub":"$sub","exp":$expiry}""".toByteArray()) + ".test"

    private fun guard(steamId: String = id, name: String = "demo", secret: String = "AQID"): Account {
        val source = JSONObject().put("account_name", name).put("shared_secret", secret)
            .put("identity_secret", "BAUG").put("device_id", "android:test")
        if (steamId.isNotBlank()) source.put("steamid", steamId)
        return Account.fromRaw(source.toString())!!
    }

    private val online = loggedInAccount(null, id, "demo", fake(expiry = 300), "local-refresh")
    private val complete = loggedInAccount(guard(), id, "demo", fake(expiry = 300), "local-refresh")
    private fun expired(acc: Account) = loggedInAccount(acc, id, "demo", fake(), "old-refresh")
    private fun combine(local: Account, file: Account, approved: Boolean = false): Account =
        matchImport(listOf(local), file)!!.merge(approved, SessionStatus.VALID, now).account

    @Test fun completeAccountKeepsEntireSessionWhenOldFileUpdatesGuard() {
        val file = expired(guard(secret = "BQYH"))
        val review = matchImport(listOf(complete), file)!!
        assertTrue(review.different)
        assertThrows(IllegalArgumentException::class.java) { review.merge(false, SessionStatus.VALID, now) }
        val result = review.merge(true, SessionStatus.VALID, now)
        assertTrue(result.keepStatus)
        val acc = Account.fromRaw(normalizeRawSession(result.account.raw))!!
        assertEquals(complete.sessionId, acc.sessionId)
        assertEquals(complete.accessToken, acc.accessToken)
        assertEquals(complete.refreshToken, acc.refreshToken)
        assertEquals(file.sharedSecret, acc.sharedSecret)
        assertFalse(acc.raw.contains("old-refresh"))
        assertEquals(1, mergedList(listOf(complete), review, acc).size)
    }

    @Test fun loginOnlyPlusOldFileAddsTokenWithoutLosingLogin() {
        val acc = combine(online, expired(guard()))
        assertTrue(acc.canConfirm)
        assertEquals(online.sessionId, acc.sessionId)
        assertEquals(online.refreshToken, acc.refreshToken)
        assertFalse(JSONObject(acc.raw).has("local_login_only"))
        assertEquals(acc, combine(acc, expired(guard())))
    }

    @Test fun missingIdRequiresApprovalAndUsesExistingLoginInEitherOrder() {
        val token = guard("", "  DeMo ")
        val review = matchImport(listOf(online), token)!!
        assertTrue(review.missingId)
        assertThrows(IllegalArgumentException::class.java) { combine(online, token) }
        val acc = combine(online, token, approved = true)
        assertTrue(acc.canConfirm)
        assertEquals(id, acc.key)
        assertEquals(online.sessionId, acc.sessionId)
        for (list in listOf(listOf(online, token), listOf(token, online))) {
            val stored = duplicateReview(list, online.key)!!
            val next = mergedList(list, stored, stored.merge(true, SessionStatus.VALID, now).account)
            assertEquals(listOf(acc), next)
        }
    }

    @Test fun matchingKnownIdTakesPrecedenceAndConflictingIdsNeverMerge() {
        val second = guard(other)
        assertNull(matchImport(listOf(online), second))
        assertNull(duplicateReview(listOf(online, second)))
        assertThrows(IllegalArgumentException::class.java) {
            MergeReview(online, second, false).merge(true, SessionStatus.VALID, now)
        }
        assertEquals(online, matchImport(listOf(second, online), guard())!!.existing)
        assertThrows(IllegalStateException::class.java) { matchImport(listOf(online, second), guard("")) }
        assertNull(duplicateReview(listOf(online, second, guard(""))))
    }

    @Test fun rejectContradictoryIdAliasesOrSessionClaims() {
        val raw = JSONObject(guard().raw).put("session", JSONObject().put("SteamID", other)).toString()
        assertThrows(IllegalArgumentException::class.java) { checkedImportSource(raw) }
        val missing = JSONObject(guard("").raw).put("AccessToken", fake(other)).toString()
        assertThrows(IllegalArgumentException::class.java) { matchImport(listOf(online), Account.fromRaw(missing)!!) }
        val alias = JSONObject(guard("").raw).put("steamId", id).toString()
        assertEquals(id, Account.fromRaw(checkedImportSource(alias))!!.key)
        val conflict = JSONObject(guard().raw).put("session", JSONObject().put("accessToken", fake(other)))
            .put("Session", JSONObject().put("AccessToken", fake())).toString()
        assertThrows(IllegalArgumentException::class.java) { checkedImportSource(conflict) }
    }

    @Test fun oldNameOnlyGuardWithExpiredSessionCanMergeWithCompleteAccount() {
        val raw = JSONObject(guard("", "Demo", "BgcI").raw)
            .put("session", JSONObject().put("SteamID", 0).put("access_token", fake()).put("SessionID", "old"))
        val file = Account.fromRaw(checkedImportSource(raw.toString()))!!
        val review = matchImport(listOf(complete), file)!!
        assertTrue(review.missingId && review.different)
        val merged = review.merge(true, SessionStatus.VALID, now).account
        assertEquals(complete.sessionId, merged.sessionId)
        assertEquals(complete.accessToken, merged.accessToken)
        assertEquals("BgcI", merged.sharedSecret)
        assertEquals(id, merged.steamId)
        assertEquals(merged, Account.fromRaw(normalizeRawSession(merged.raw)))
    }

    @Test fun partialSameGuardPreservesFieldsButChangedGuardDoesNotMixSecrets() {
        val partial = JSONObject(guard().raw).apply { remove("identity_secret"); remove("device_id") }
        assertTrue(combine(complete, Account.fromRaw(partial.toString())!!).canConfirm)
        partial.put("shared_secret", "CQoL")
        val newGuard = Account.fromRaw(partial.toString())!!
        assertTrue(matchImport(listOf(complete), newGuard)!!.incomplete)
        assertFalse(combine(complete, newGuard, approved = true).canConfirm)
    }

    @Test fun freshFileCanRestoreExpiredSessionButNotOverrideValidOne() {
        val review = matchImport(listOf(expired(guard())), complete)!!
        val restored = review.merge(false, SessionStatus.EXPIRED, now)
        assertFalse(restored.keepStatus)
        assertEquals(complete.sessionId, restored.account.sessionId)
        assertEquals(online.sessionId, combine(online, complete).sessionId)
    }

    @Test fun duplicateMergeKeepsFirstPositionAndUnrelatedAccounts() {
        val records = listOf(guard("", "DEMO"), guard(other, "second"), online)
        val review = duplicateReview(records)!!
        val merged = review.merge(true, SessionStatus.UNKNOWN, now).account
        assertEquals(listOf(merged, records[1]), mergedList(records, review, merged))
        assertNull(duplicateReview(records, other))
        assertNull(duplicateReview(listOf(guard("", "Steam 账号"), online)))
    }

    @Test fun approvalAndManualCodeCanCoexist() {
        val verification = LoginVerification(setOf(4, 3, 2))
        assertTrue(verification.deviceApproval && verification.remoteApproval)
        assertEquals(listOf(3, 2), verification.codeTypes)
        assertFalse(LoginVerification(setOf(2)).remoteApproval)
        assertTrue(LoginVerification(setOf(4)).codeTypes.isEmpty())
        assertEquals("XY123", normalizeLoginCode("AB", "ABxy-123"))
        assertEquals("EF234", normalizeLoginCode("", " ef234\n"))
        assertEquals("ABC12", normalizeLoginCode("ABC12", "ABC123"))
    }
}
