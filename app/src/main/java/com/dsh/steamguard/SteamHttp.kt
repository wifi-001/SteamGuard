package com.dsh.steamguard

import android.content.Context
import okhttp3.Call
import okhttp3.EventListener
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Proxy
import java.util.concurrent.TimeUnit

data class RawResponse(
    val code: Int,
    val body: ByteArray,
    val xEresult: String?,
    val xError: String?,
    val finalUrl: String = "",
    val cookies: Map<String, String> = emptyMap()
)

/** 全 App 共用 OkHttp 客户端，统一接入应用内 DoH/IP 优选。 */
object SteamHttp {
    private const val FORM = "application/x-www-form-urlencoded; charset=UTF-8"
    private const val JSON = "application/json; charset=UTF-8"
    private const val FRONT_HOST = "steamcommunity-a.akamaihd.net"
    private const val MAX_REDIRECTS = 4

    @Volatile
    private var client: OkHttpClient? = null

    @Synchronized
    fun init(context: Context) {
        if (client != null) return
        val app = context.applicationContext
        SteamAcceleration.init(app)
        val listener = object : EventListener() {
            override fun connectFailed(
                call: Call,
                inetSocketAddress: InetSocketAddress,
                proxy: Proxy,
                protocol: Protocol?,
                exception: IOException
            ) {
                val host = call.request().url.host
                if (SteamAcceleration.isSteamHost(host)) {
                    SteamAcceleration.reportFailure(host, inetSocketAddress.address?.hostAddress)
                }
            }
        }
        client = OkHttpClient.Builder()
            .dns(SteamDns())
            .protocols(listOf(Protocol.HTTP_1_1))
            .followRedirects(false)
            .eventListener(listener)
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    private fun requireClient(): OkHttpClient =
        client ?: throw IllegalStateException("SteamHttp 未初始化")

    private data class Target(val url: String, val hostHeader: String?)

    /**
     * Steam 社区与头像域名会被 SNI 阻断，改走 steamcommunity-a.akamaihd.net
     * （证书 *.akamaihd.net 有效），用 Host 头指回原域名，即域前置。
     */
    private fun targetFor(rawUrl: String): Target {
        val parsed = rawUrl.toHttpUrlOrNull() ?: return Target(rawUrl, null)
        val host = parsed.host.lowercase()
        val targetHost: String
        val hostHeader: String
        when {
            host == "steamcommunity.com" || host == "www.steamcommunity.com" -> {
                targetHost = FRONT_HOST
                hostHeader = host
            }
            host == "avatars.steamstatic.com" ||
                host == "avatars.st.dl.eccdnx.com" ||
                host == "avatars.fastly.steamstatic.com" ||
                host == "avatars.akamai.steamstatic.com" ||
                host == "avatars.steamcontent.com" -> {
                targetHost = FRONT_HOST
                hostHeader = "avatars.steamstatic.com"
            }
            host == "community.steamstatic.com" ||
                host == "community.fastly.steamstatic.com" ||
                host == "community.cloudflare.steamstatic.com" ||
                host == "community.akamai.steamstatic.com" -> {
                targetHost = FRONT_HOST
                hostHeader = "community.steamstatic.com"
            }
            host == "api.steampowered.com" -> {
                targetHost = FRONT_HOST
                hostHeader = host
            }
            host == "store.steampowered.com" -> {
                targetHost = FRONT_HOST
                hostHeader = host
            }
            else -> return Target(rawUrl, null)
        }
        val rewritten = parsed.newBuilder()
            .scheme("https")
            .host(targetHost)
            .port(443)
            .build()
            .toString()
        return Target(rewritten, hostHeader)
    }

    fun raw(
        url: String,
        method: String = "GET",
        form: String? = null,
        headers: Map<String, String> = emptyMap(),
        json: String? = null,
        maxBytes: Int? = null
    ): RawResponse {
        val singleSubmit = method.equals("POST", true) &&
            url.toHttpUrlOrNull()?.encodedPath?.trimEnd('/') in setOf(
                "/mobileconf/multiajaxop", "/market/actions", "/market/sellitem"
            )
        var currentUrl = url
        var currentMethod = method
        var currentForm = form
        var currentJson = json
        var redirects = 0
        val cookies = LinkedHashMap<String, String>()
        headers.forEach { (name, value) ->
            if (name.equals("Cookie", ignoreCase = true)) {
                value.split(';').forEach { part ->
                    val pair = part.trim()
                    val index = pair.indexOf('=')
                    if (index > 0) {
                        cookies[pair.substring(0, index).trim()] = pair.substring(index + 1).trim()
                    }
                }
            }
        }
        while (true) {
            val target = targetFor(currentUrl)
            val builder = Request.Builder().url(target.url)
            headers.forEach { (name, value) ->
                if (!name.equals("Cookie", ignoreCase = true)) builder.header(name, value)
            }
            if (cookies.isNotEmpty()) {
                builder.header(
                    "Cookie",
                    cookies.entries.joinToString("; ") { "${it.key}=${it.value}" }
                )
            }
            if (target.hostHeader != null) {
                builder.header("Host", target.hostHeader)
            }
            if (currentMethod.equals("GET", ignoreCase = true)) {
                builder.get()
            } else {
                val body = currentJson ?: currentForm.orEmpty()
                val mediaType = (if (currentJson != null) JSON else FORM).toMediaType()
                val requestBody = body.toRequestBody(mediaType)
                // 确认与市场写入只可发一次，响应丢失时由上层核对，不交给网络库重放。
                builder.method(currentMethod, if (!singleSubmit) requestBody else object : RequestBody() {
                    override fun contentType() = requestBody.contentType()
                    override fun contentLength() = requestBody.contentLength()
                    override fun writeTo(sink: BufferedSink) = requestBody.writeTo(sink)
                    override fun isOneShot() = true
                })
            }
            val call = requireClient().newCall(builder.build())
            var redirectLocation: String? = null
            var redirectCode = 0
            call.execute().use { response ->
                val code = response.code
                val location = response.header("Location")
                response.headers.values("Set-Cookie").forEach { cookie ->
                    val pair = cookie.substringBefore(';')
                    val index = pair.indexOf('=')
                    if (index > 0) {
                        val name = pair.substring(0, index).trim()
                        val value = pair.substring(index + 1).trim()
                        if (name.isNotEmpty()) cookies[name] = value
                    }
                }
                if (!singleSubmit && code in 300..399 && redirects < MAX_REDIRECTS && !location.isNullOrBlank()) {
                    redirectLocation = location
                    redirectCode = code
                } else {
                    val bytes = if (maxBytes != null) {
                        val source = response.body?.source()
                        if (source == null) {
                            ByteArray(0)
                        } else {
                            val out = java.io.ByteArrayOutputStream()
                            val buffer = ByteArray(16 * 1024)
                            var remaining = maxBytes
                            while (remaining > 0) {
                                val read = source.read(buffer, 0, minOf(buffer.size, remaining))
                                if (read == -1) break
                                out.write(buffer, 0, read)
                                remaining -= read
                            }
                            out.toByteArray()
                        }
                    } else {
                        response.body?.bytes() ?: ByteArray(0)
                    }
                    return RawResponse(
                        code = code,
                        body = bytes,
                        xEresult = response.header("x-eresult"),
                        xError = response.header("x-error_message"),
                        finalUrl = currentUrl,
                        cookies = cookies.toMap()
                    )
                }
            }
            val next = redirectLocation?.let { currentUrl.toHttpUrlOrNull()?.resolve(it)?.toString() }
                ?: throw IOException("SteamHttp 重定向失败")
            if ((redirectCode == 301 || redirectCode == 302 || redirectCode == 303) &&
                !currentMethod.equals("GET", ignoreCase = true)
            ) {
                currentMethod = "GET"
                currentForm = null
                currentJson = null
            }
            currentUrl = next
            redirects++
        }
    }

    fun text(
        url: String,
        method: String = "GET",
        form: String? = null,
        headers: Map<String, String> = emptyMap()
    ): Pair<Int, String> {
        val response = raw(url, method, form, headers)
        return response.code to String(response.body, Charsets.UTF_8)
    }

    /** 只读取响应前缀，用于 Steam 市场物品页这种数 MB 的 HTML（变体 buckets 在页面前部）。 */
    fun prefix(
        url: String,
        maxBytes: Int,
        headers: Map<String, String> = emptyMap()
    ): RawResponse = raw(url, headers = headers, maxBytes = maxBytes)

    fun getBytes(url: String, headers: Map<String, String> = emptyMap()): ByteArray? {
        return try {
            val response = raw(url, headers = headers)
            if (response.code in 200..299) response.body else null
        } catch (_: IOException) {
            null
        }
    }
}
