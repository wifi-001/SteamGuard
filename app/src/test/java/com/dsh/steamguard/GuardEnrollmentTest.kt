package com.dsh.steamguard

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64
import java.util.UUID

class GuardEnrollmentTest {
    private val id = "76561198000000001"

    private fun fake(expiry: Long = 300L): String =
        "test." + Base64.getUrlEncoder().withoutPadding()
            .encodeToString("""{"sub":"$id","exp":$expiry}""".toByteArray()) + ".test"

    private fun sampleAccount(): Account = loggedInAccount(
        Account.fromRaw(
            JSONObject()
                .put("account_name", "old")
                .put("shared_secret", "AQID")
                .put("identity_secret", "BAUG")
                .put("device_id", "old-device")
                .put("serial_number", "111")
                .put("revocation_code", "OLD")
                .put("status", 0)
                .put("fully_enrolled", true)
                .put("local_login_only", true)
                .put("steamid", id)
                .toString()
        )!!,
        id,
        "demo",
        fake(),
        "refresh"
    )

    @Test
    fun deviceIdHasAndroidUuidFormat() {
        val device = newEnrollDeviceId()
        val uuid = device.removePrefix("android:")
        assertTrue(device.startsWith("android:"))
        assertEquals(uuid, UUID.fromString(uuid).toString())
    }

    @Test
    fun buildEnrolledRawReplacesGuardAndPreservesSession() {
        val acc = sampleAccount()
        val raw = buildEnrolledRaw(
            acc,
            EnrollGuardData(
                sharedSecret = "NEWSECRET",
                identitySecret = "NEWIDENTITY",
                secret1 = "NEWONE",
                serialNumber = "222",
                revocationCode = "NEWREV",
                uri = "otpauth://test",
                serverTime = 1700000000L,
                accountName = "new-name",
                tokenGid = "gid",
                deviceId = "android:new",
                status = 1,
                steamId = id
            )
        )
        val saved = Account.fromRaw(raw)!!
        assertEquals("NEWSECRET", saved.sharedSecret)
        assertEquals("NEWIDENTITY", saved.identitySecret)
        assertEquals("222", JSONObject(saved.raw).optString("serial_number"))
        assertTrue(saved.hasGuard)
        assertTrue(saved.canConfirm)
        assertEquals(acc.accessToken, saved.accessToken)
        assertEquals(acc.refreshToken, saved.refreshToken)
        assertEquals(acc.sessionId, saved.sessionId)
        val json = JSONObject(raw)
        assertFalse(json.has("local_login_only"))
        assertEquals("NEWREV", json.optString("revocation_code"))
        assertEquals("1", json.optString("status"))
    }

    @Test
    fun enrollmentStatusClassification() {
        assertEquals(
            true,
            parseEnrollmentStatus(JSONObject().put("state", 1))!!.hasGuard
        )
        assertEquals(
            false,
            parseEnrollmentStatus(
                JSONObject().put("state", 0).put("steamguard_scheme", 1)
            )!!.hasGuard
        )
        assertNull(
            parseEnrollmentStatus(
                JSONObject().put("state", 1).put("authenticator_type", 2)
            )!!.hasGuard
        )
        assertNull(parseEnrollmentStatus(JSONObject()))
    }
}
