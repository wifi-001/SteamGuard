package com.dsh.steamguard

import java.math.BigInteger
import java.net.URI

data class QrChallenge(val version: Int, val clientId: Long)

object QrChallengeParser {
    private val allowedHosts = setOf(
        "s.team",
        "steamcommunity.com",
        "www.steamcommunity.com"
    )

    /** 解析 Steam 移动端登录确认二维码的 URL。兼容 clientId 的最高位为 1 的情况。 */
    fun parse(raw: String): QrChallenge? {
        val text = raw.trim()
        if (!text.startsWith("https://", ignoreCase = true)) return null
        val uri = runCatching { URI(text) }.getOrNull() ?: return null
        if (uri.scheme?.lowercase() != "https") return null
        val host = uri.host?.lowercase() ?: return null
        if (host !in allowedHosts) return null
        val segments = uri.path?.split('/')?.filter { it.isNotEmpty() } ?: return null
        val q = segments.indexOf("q")
        if (q < 0 || q + 2 >= segments.size) return null
        val version = segments[q + 1].toIntOrNull() ?: return null
        val big = runCatching { BigInteger(segments[q + 2]) }.getOrNull() ?: return null
        if (big.signum() < 0 || big.bitLength() > 64) return null
        val clientId = big.toLong()
        if (clientId == 0L) return null
        return QrChallenge(version, clientId)
    }
}
