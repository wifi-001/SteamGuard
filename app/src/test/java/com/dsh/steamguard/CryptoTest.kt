package com.dsh.steamguard

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Base64

class CryptoTest {
    private val shared1 = "MTIzNDU2Nzg5MDEyMzQ1Njc4OTA="
    private val shared2 = "AQIDBAUGBwgJCgsMDQ4PEBESExQ="
    private val identity2 = "FRYXGBkaGxwdHh8gISIjJCUmJyg="

    @Test
    fun steamCodeVectors() {
        assertEquals("PV9M4", SteamCrypto.generateAuthCode(shared1, 59))
        assertEquals("VHHQY", SteamCrypto.generateAuthCode(shared1, 1234567890))
        assertEquals("R87JJ", SteamCrypto.generateAuthCode(shared1, 1700000000))
        assertEquals("DW55B", SteamCrypto.generateAuthCode(shared2, 59))
        assertEquals("3M9KK", SteamCrypto.generateAuthCode(shared2, 1700000000))
    }

    @Test
    fun confirmationKeyVectors() {
        assertEquals(
            "23zfulb5LyVM0hM2Y3KarxG21aA=",
            SteamCrypto.generateConfirmationKey(identity2, 1700000000, "conf")
        )
        assertEquals(
            "WIRovussuByOmHmPpW6iX8QBcEY=",
            SteamCrypto.generateConfirmationKey(identity2, 1700000000, "accept")
        )
        assertEquals(
            "JlfwsCRd0UX5bYXhqwU5grX8SCY=",
            SteamCrypto.generateConfirmationKey(identity2, 1700000000, "reject")
        )
        assertEquals(
            "hSqCoySEuFmWJ9IpUEDSUA0QBSA=",
            SteamCrypto.generateConfirmationKey(identity2, 1700000000, "allow")
        )
        assertEquals(
            "8Wfg/ho/317JTonPDbHpRJfXa50=",
            SteamCrypto.generateConfirmationKey(identity2, 1700000000, "cancel")
        )
    }

    @Test
    fun pendingLoginSignatureVector() {
        val sig = pendingLoginSignature(
            sharedSecret = shared2,
            version = 1,
            clientId = 123456789L,
            steamId = 76561198000000000L
        )
        assertEquals("d8Ew8wKz+eJI+sH1MUFxwxHw1R8/FVLOvIZQbXn2GLM=", Base64.getEncoder().encodeToString(sig))
    }

    @Test
    fun protoWriterMatchesWireFormat() {
        val bytes = ProtoWriter()
            .writeVarint(1, 150)
            .writeFixed64(2, 0x0102030405060708L)
            .writeString(3, "hi")
            .writeFloat(4, 1.5f)
            .writeMessage(9) { writeString(1, "x") }
            .writeVarint(6, -500)
            .toByteArray()
        assertEquals(
            "0896011108070605040302011a026869250000c03f4a030a0178308cfcffffffffffffff01",
            bytes.joinToString("") { "%02x".format(it) }
        )

        val fields = ProtoReader(bytes).readAll()
        assertEquals(150L, fields.first { it.number == 1 }.asInt())
        assertEquals(0x0102030405060708L, fields.first { it.number == 2 }.asFixed64())
        assertEquals("hi", fields.first { it.number == 3 }.asString())
        assertEquals(1.5f, fields.first { it.number == 4 }.asFloat())
        assertEquals(
            "x",
            ProtoReader(fields.first { it.number == 9 }.bytes!!).readMap()[1]!!.asString()
        )
        assertEquals(-500, fields.first { it.number == 6 }.asInt().toInt())
    }

    @Test
    fun protoPackedVarints() {
        val packed = byteArrayOf(0x0a, 0x04, 0x01, 0x02, 0x81.toByte(), 0x01)
        val fields = ProtoReader(packed).readAll()
        assertEquals(1, fields.single().number)
        assertEquals(listOf(1L, 2L, 129L), ProtoReader(fields.single().bytes!!).readRemainingVarints())
    }

    @Test
    fun revokeTokenSignatureVector() {
        val secret = "MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY="
        assertEquals(
            "UkHND2RP3Rh589TxdH0bgd/SsAvcX183FgJOW6tFu/0=",
            Base64.getEncoder().encodeToString(revokeTokenSignature(secret, "76561197960287930"))
        )
        assertEquals(
            "GsKG8D9jrteLx+BmeWeg6HYU7uPO8T/Wz/dY7/VF/As=",
            Base64.getEncoder().encodeToString(
                revokeTokenSignature(secret, "18446744073709551615")
            )
        )
    }
}
