package com.dsh.steamguard

import java.nio.ByteBuffer
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

object SteamCrypto {
    private const val CHARS = "23456789BCDFGHJKMNPQRTVWXY"

    fun generateAuthCode(sharedSecret: String, timeSeconds: Long): String {
        val key = Base64.getDecoder().decode(sharedSecret.trim())
        val counter = timeSeconds / 30
        val data = ByteBuffer.allocate(8).putInt(0).putInt(counter.toInt()).array()
        val hmac = hmacSha1(key, data)
        val offset = hmac[19].toInt() and 0x0F
        var value = ((hmac[offset].toInt() and 0x7F) shl 24) or
            ((hmac[offset + 1].toInt() and 0xFF) shl 16) or
            ((hmac[offset + 2].toInt() and 0xFF) shl 8) or
            (hmac[offset + 3].toInt() and 0xFF)
        val out = StringBuilder(5)
        repeat(5) {
            out.append(CHARS[value % CHARS.length])
            value /= CHARS.length
        }
        return out.toString()
    }

    fun generateConfirmationKey(identitySecret: String, timeSeconds: Long, tag: String): String {
        val key = Base64.getDecoder().decode(identitySecret.trim())
        val tagBytes = tag.take(32).toByteArray(Charsets.UTF_8)
        val data = ByteArray(8 + tagBytes.size)
        var t = timeSeconds
        for (i in 7 downTo 0) {
            data[i] = (t and 0xFF).toByte()
            t = t ushr 8
        }
        System.arraycopy(tagBytes, 0, data, 8, tagBytes.size)
        return Base64.getEncoder().encodeToString(hmacSha1(key, data))
    }

    fun jwtExpiry(token: String): Long? {
        val parts = token.split('.')
        if (parts.size < 2) return null
        return runCatching {
            val payload = String(Base64.getUrlDecoder().decode(parts[1]), Charsets.UTF_8)
            org.json.JSONObject(payload).optLong("exp").takeIf { it > 0 }
        }.getOrNull()
    }

    private fun hmacSha1(key: ByteArray, data: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA1")
        mac.init(SecretKeySpec(key, "HmacSHA1"))
        return mac.doFinal(data)
    }
}

/** Signature required by IAuthenticationService/UpdateAuthSessionWithMobileConfirmation. */
fun pendingLoginSignature(
    sharedSecret: String,
    version: Int,
    clientId: Long,
    steamId: Long
): ByteArray {
    val key = Base64.getDecoder().decode(sharedSecret.trim())
    val mac = Mac.getInstance("HmacSHA256")
    mac.init(SecretKeySpec(key, "HmacSHA256"))
    val data = ByteBuffer.allocate(18)
        .order(java.nio.ByteOrder.LITTLE_ENDIAN)
        .putShort(version.toShort())
        .putLong(clientId)
        .putLong(steamId)
        .array()
    return mac.doFinal(data)
}

/** Signature required by IAuthenticationService/RevokeRefreshToken. */
fun revokeTokenSignature(sharedSecret: String, tokenIdDecimal: String): ByteArray {
    val key = Base64.getDecoder().decode(sharedSecret.trim())
    val mac = Mac.getInstance("HmacSHA256")
    mac.init(SecretKeySpec(key, "HmacSHA256"))
    return mac.doFinal(tokenIdDecimal.toByteArray(Charsets.US_ASCII))
}
