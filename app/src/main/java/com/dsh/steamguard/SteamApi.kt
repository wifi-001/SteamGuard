package com.dsh.steamguard

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.math.BigInteger
import java.net.URLEncoder
import java.security.KeyFactory
import java.security.spec.RSAPublicKeySpec
import java.util.Base64
import java.util.Locale
import javax.crypto.Cipher

data class AllowedConfirmation(val type: Int, val message: String)

data class BeginResult(
    val clientId: Long,
    val requestId: ByteArray,
    val intervalSeconds: Float,
    val allowedConfirmations: List<AllowedConfirmation>,
    val steamId: Long
)

data class AuthPollResult(
    val newClientId: Long,
    val newChallengeUrl: String,
    val refreshToken: String,
    val accessToken: String,
    val hadRemoteInteraction: Boolean,
    val accountName: String,
    val newGuardData: String,
    val agreementSessionUrl: String
) {
    val complete: Boolean get() = refreshToken.isNotBlank()
}

data class TokenPair(val accessToken: String, val refreshToken: String)

data class AuthSession(
    val tokenId: String,
    val tokenIdLong: Long,
    val description: String,
    val timeUpdated: Long,
    val platformType: Int,
    val loggedIn: Boolean,
    val lastSeenTime: Long,
    val country: String,
    val state: String,
    val city: String
) {
    val lastActivityTime: Long
        get() = lastSeenTime.takeIf { it > 0L } ?: timeUpdated

    val locationLabel: String
        get() = listOf(city, state, country).filter { it.isNotBlank() }.joinToString(", ")
}

data class AuthSessionList(
    val sessions: List<AuthSession>,
    val requestingTokenId: String
)

data class WalletInfo(
    val balanceCents: Long,
    val currencyId: Int,
    val delayedCents: Long = 0L
)

internal fun parseWalletInfoResponse(body: String): WalletInfo {
    val root = runCatching { JSONObject(body) }.getOrNull()
        ?: throw SteamApi.SteamApiException(2, "无法解析钱包信息。")
    val data = root.optJSONObject("data") ?: root
    if (data.has("success") && !data.optBoolean("success", true)) {
        val message = data.optString("message", "").trim()
        throw SteamApi.SteamApiException(2, message.ifBlank { "读取钱包失败" })
    }
    val nested = data.optJSONObject("data")
    val wallet = data.optJSONObject("wallet_info")
        ?: nested?.optJSONObject("wallet_info")
        ?: root.optJSONObject("wallet_info")
        ?: throw SteamApi.SteamApiException(2, "无法解析钱包信息。")
    val balance = wallet.optString("wallet_balance").trim().toLongOrNull()
        ?: throw SteamApi.SteamApiException(2, "无法解析钱包信息。")
    val delayed = wallet.optString("wallet_delayed_balance").trim().toLongOrNull() ?: 0L
    val currency = wallet.optString("wallet_currency").trim().toIntOrNull() ?: 23
    return WalletInfo(
        balanceCents = balance.coerceAtLeast(0L),
        currencyId = currency.takeIf { it > 0 } ?: 23,
        delayedCents = delayed.coerceAtLeast(0L)
    )
}

sealed interface ApiKeyLookup {
    data class Found(val key: String) : ApiKeyLookup
    data class NotFound(val reason: String) : ApiKeyLookup
}

data class RedeemOutcome(val ok: Boolean, val message: String)

object SteamApi {
    private const val USER_AGENT = "Dalvik/2.1.0 (Linux; U; Android 9; Valve Steam App Version/3)"
    private const val PROTO_USER_AGENT = "okhttp/4.9.2"
    private const val BROWSER_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
    private const val COMMUNITY = "https://steamcommunity.com"
    private const val API = "https://api.steampowered.com"
    private const val STORE = "https://store.steampowered.com"
    const val DEVICE_NAME = "SteamGuard · Android"

    const val PLATFORM_MOBILE = 3
    const val PERSISTENCE_PERSISTENT = 1
    const val PERSISTENCE_EPHEMERAL = 0
    const val GUARD_EMAIL_CODE = 2
    const val GUARD_DEVICE_CODE = 3

    class SessionExpiredException(message: String) : Exception(message)
    class SteamApiException(val eresult: Int, message: String) : Exception(message)

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    private fun buildQuery(params: List<Pair<String, String>>): String =
        params.joinToString("&") { "${enc(it.first)}=${enc(it.second)}" }

    private fun request(
        url: String,
        method: String = "GET",
        form: String? = null,
        headers: Map<String, String> = emptyMap()
    ): Pair<Int, String> {
        val allHeaders = linkedMapOf(
            "User-Agent" to USER_AGENT,
            "Accept" to "application/json, text/plain, */*"
        )
        allHeaders.putAll(headers)
        return SteamHttp.text(url, method, form, allHeaders)
    }

    private fun callProto(
        iface: String,
        method: String,
        request: ByteArray,
        accessToken: String? = null,
        get: Boolean = false
    ): ByteArray {
        val encoded = Base64.getEncoder().encodeToString(request)
        val params = ArrayList<Pair<String, String>>()
        if (!accessToken.isNullOrBlank()) params.add("access_token" to accessToken)
        if (get) params.add("input_protobuf_encoded" to encoded)
        val query = if (params.isEmpty()) "" else "?" + buildQuery(params)
        val url = "$API/$iface/$method/v1/$query"
        val form = if (get) null else "input_protobuf_encoded=${enc(encoded)}"
        val allHeaders = linkedMapOf(
            "User-Agent" to PROTO_USER_AGENT,
            "Accept" to "application/json, text/plain, */*",
            "Sec-Fetch-Site" to "cross-site",
            "Sec-Fetch-Mode" to "cors",
            "Sec-Fetch-Dest" to "empty"
        )
        val response = try {
            SteamHttp.raw(url, method = if (get) "GET" else "POST", form = form, headers = allHeaders)
        } catch (e: IOException) {
            throw IOException("无法连接 Steam", e)
        }
        val code = response.code
        val eresultHeader = response.xEresult
        val errorHeader = response.xError
        val body = response.body
        if (code == 429) throw SteamApiException(84, eresultLabel(84))
        if (accessToken != null && (code == 401 || eresultHeader?.trim() in setOf("21", "27"))) {
            throw SessionExpiredException("登录已失效，请重新登录。")
        }
        if (eresultHeader != null) {
            val eresult = eresultHeader.trim().toIntOrNull() ?: 2
            if (eresult != 1) {
                throw SteamApiException(
                    eresult,
                    errorHeader?.takeIf { it.isNotBlank() } ?: eresultLabel(eresult)
                )
            }
            return body
        }
        if (code == 401 || code == 403) {
            throw SessionExpiredException("Session 已失效，请重新登录。")
        }
        if (code !in 200..299) {
            throw SteamApiException(2, "HTTP $code")
        }
        return body
    }

    fun eresultLabel(eresult: Int): String = when (eresult) {
        0 -> "请求无效"
        3 -> "网络不可用"
        5 -> "账号或密码错误"
        6 -> "该账号已在其他位置登录"
        9 -> "文件不存在"
        15 -> "访问被拒绝"
        16 -> "请求超时"
        18 -> "账号不存在"
        21 -> "未登录"
        27 -> "会话已过期"
        63 -> "需要邮箱验证码"
        65 -> "邮箱验证码错误或已过期"
        84 -> "请求过于频繁，请稍后再试"
        85 -> "需要 Steam 手机令牌验证"
        87 -> "登录尝试被限制，请稍后再试"
        88 -> "令牌验证码错误，请检查时间同步"
        93 -> "请求时间与服务器不同步"
        101 -> "需要输入验证码"
        118 -> "需要同意 Steam 协议"
        121 -> "签名无效"
        else -> "Steam 返回错误（EResult $eresult）"
    }

    suspend fun queryTime(): Long? = withContext(Dispatchers.IO) {
        runCatching {
            val (code, body) = request(
                "$API/ITwoFactorService/QueryTime/v1/",
                method = "POST",
                form = "steamid=0"
            )
            if (code != 200) return@runCatching null
            JSONObject(body).optJSONObject("response")?.optLong("server_time")?.takeIf { it > 0 }
        }.getOrNull()
    }

    private fun parseAllowed(fields: List<ProtoField>): List<AllowedConfirmation> {
        return fields.filter { it.number == 4 }.mapNotNull { f ->
            val bytes = f.bytes ?: return@mapNotNull null
            val m = ProtoReader(bytes).readMap()
            val type = m[1]?.asInt()?.toInt() ?: 0
            AllowedConfirmation(type, m[2]?.asString().orEmpty())
        }
    }

    private fun parseBegin(bytes: ByteArray): BeginResult {
        val fields = ProtoReader(bytes).readAll()
        val map = fields.associateBy { it.number }
        val clientId = map[1]?.asInt() ?: 0L
        if (clientId == 0L) throw SteamApiException(2, "Steam 未返回登录会话")
        return BeginResult(
            clientId = clientId,
            requestId = map[2]?.bytes ?: ByteArray(0),
            intervalSeconds = map[3]?.takeIf { it.wireType == 5 }?.asFloat() ?: 5f,
            allowedConfirmations = parseAllowed(fields),
            steamId = map[5]?.asInt() ?: 0L
        )
    }

    private fun encryptPassword(password: String, modHex: String, expHex: String): String {
        val modulus = BigInteger(modHex, 16)
        val exponent = BigInteger(expHex, 16)
        val key = KeyFactory.getInstance("RSA").generatePublic(RSAPublicKeySpec(modulus, exponent))
        val bytes = password.toByteArray(Charsets.UTF_8)
        val encrypted = runCatching {
            Cipher.getInstance("RSA/ECB/PKCS1Padding").apply { init(Cipher.ENCRYPT_MODE, key) }
        }.getOrElse {
            Cipher.getInstance("RSA/None/PKCS1Padding").apply { init(Cipher.ENCRYPT_MODE, key) }
        }
        return Base64.getEncoder().encodeToString(encrypted.doFinal(bytes))
    }

    /** Fetches RSA key and starts a credential login session. */
    suspend fun beginAuthSession(username: String, password: String): BeginResult =
        withContext(Dispatchers.IO) {
            val keyReq = ProtoWriter().writeString(1, username).toByteArray()
            val keyFields = ProtoReader(
                callProto("IAuthenticationService", "GetPasswordRSAPublicKey", keyReq, get = true)
            ).readMap()
            val mod = keyFields[1]?.asString().orEmpty()
            val exp = keyFields[2]?.asString().orEmpty()
            if (mod.isBlank() || exp.isBlank()) {
                throw SteamApiException(2, "无法获取 Steam 登录公钥")
            }
            val timestamp = keyFields[3]?.asInt() ?: 0L
            val encrypted = encryptPassword(password, mod, exp)
            val req = ProtoWriter()
                .writeString(1, DEVICE_NAME)
                .writeString(2, username)
                .writeString(3, encrypted)
                .writeUint64(4, timestamp)
                .writeBool(5, false)
                .writeVarint(6, PLATFORM_MOBILE.toLong())
                .writeVarint(7, PERSISTENCE_PERSISTENT.toLong())
                .writeString(8, "Mobile")
                .writeMessage(9) {
                    writeString(1, DEVICE_NAME)
                    writeVarint(2, PLATFORM_MOBILE.toLong())
                    writeVarint(3, -500L)
                    writeVarint(4, 528L)
                }
                .toByteArray()
            val bytes = callProto("IAuthenticationService", "BeginAuthSessionViaCredentials", req)
            parseBegin(bytes)
        }

    internal suspend fun beginQrSignIn(): QrSignInSession = withContext(Dispatchers.IO) {
        val req = ProtoWriter()
            .writeString(1, DEVICE_NAME)
            .writeVarint(2, PLATFORM_MOBILE.toLong())
            .writeMessage(3) {
                writeString(1, DEVICE_NAME)
                writeVarint(2, PLATFORM_MOBILE.toLong())
                writeVarint(3, -500L)
                writeVarint(4, 528L)
            }
            .writeString(4, "Mobile")
            .toByteArray()
        parseQrSignIn(callProto("IAuthenticationService", "BeginAuthSessionViaQR", req))
    }

    /** codeType: 2 = email code, 3 = device/TOTP code. */
    suspend fun submitSteamGuardCode(
        clientId: Long,
        steamId: Long,
        code: String,
        codeType: Int
    ) = withContext(Dispatchers.IO) {
        val req = ProtoWriter()
            .writeVarint(1, clientId)
            .writeFixed64(2, steamId)
            .writeString(3, code)
            .writeVarint(4, codeType.toLong())
            .toByteArray()
        try {
            callProto("IAuthenticationService", "UpdateAuthSessionWithSteamGuardCode", req)
        } catch (e: SteamApiException) {
            if (e.eresult != 29) throw e
        }
    }

    suspend fun pollAuthSession(clientId: Long, requestId: ByteArray): AuthPollResult =
        withContext(Dispatchers.IO) {
            val req = ProtoWriter()
                .writeVarint(1, clientId)
                .writeBytes(2, requestId)
                .toByteArray()
            val m = ProtoReader(
                callProto("IAuthenticationService", "PollAuthSessionStatus", req)
            ).readMap()
            AuthPollResult(
                newClientId = m[1]?.asInt() ?: 0L,
                newChallengeUrl = m[2]?.asString().orEmpty(),
                refreshToken = m[3]?.asString().orEmpty(),
                accessToken = m[4]?.asString().orEmpty(),
                hadRemoteInteraction = m[5]?.asBool() ?: false,
                accountName = m[6]?.asString().orEmpty(),
                newGuardData = m[7]?.asString().orEmpty(),
                agreementSessionUrl = m[8]?.asString().orEmpty()
            )
        }

    suspend fun generateAccessTokenForApp(steamId: Long, refreshToken: String): TokenPair =
        withContext(Dispatchers.IO) {
            val req = ProtoWriter()
                .writeString(1, refreshToken)
                .writeFixed64(2, steamId)
                .toByteArray()
            val m = ProtoReader(
                callProto("IAuthenticationService", "GenerateAccessTokenForApp", req)
            ).readMap()
            TokenPair(
                accessToken = m[1]?.asString().orEmpty(),
                refreshToken = m[2]?.asString().orEmpty()
            )
        }

    suspend fun refreshAccessToken(account: Account): Account = withContext(Dispatchers.IO) {
        if (account.refreshToken.isBlank()) {
            throw SessionExpiredException("没有可用的 RefreshToken，请重新登录或导出 maFile。")
        }
        val steamId = account.steamId.toLongOrNull()
            ?: throw SessionExpiredException("maFile 缺少 SteamID，无法刷新会话。")
        val pair = try {
            generateAccessTokenForApp(steamId, account.refreshToken)
        } catch (e: SteamApiException) {
            if (e.eresult !in setOf(5, 15, 21, 27, 101)) throw e
            throw SessionExpiredException("会话已失效，可输入密码重新登录。（${e.message}）")
        }
        if (pair.accessToken.isBlank()) {
            throw SessionExpiredException("会话已失效，可输入密码重新登录。")
        }
        val newRefresh = pair.refreshToken.ifBlank { account.refreshToken }
        val raw = updateRawTokens(account.raw, pair.accessToken, newRefresh)
        Account.fromRaw(raw)
            ?: throw SessionExpiredException("会话刷新后无法解析 maFile。")
    }

    private fun authHeaders(account: Account, sessionId: String? = null): Map<String, String> {
        val sid = sessionId ?: account.sessionId.ifBlank { randomSessionId() }
        val cookie = "steamLoginSecure=${account.steamId}%7C%7C${account.accessToken}; " +
            "sessionid=$sid; mobileClient=android; mobileClientVersion=777777 3.6.4"
        return mapOf(
            "Cookie" to cookie,
            "Referer" to "$COMMUNITY/",
            "Origin" to COMMUNITY
        )
    }

    private fun marketHeaders(
        account: Account,
        extra: Map<String, String> = emptyMap(),
        sessionId: String? = null
    ): Map<String, String> {
        val headers = authHeaders(account, sessionId).toMutableMap()
        headers["Accept"] = "application/json, text/plain, */*"
        headers["Accept-Language"] = "zh-CN,zh;q=0.9"
        headers.putAll(extra)
        return headers
    }

    private fun confirmationParams(
        account: Account,
        time: Long,
        tag: String
    ): List<Pair<String, String>> = listOf(
        "p" to account.deviceId,
        "a" to account.steamId,
        "k" to SteamCrypto.generateConfirmationKey(account.identitySecret, time, tag),
        "t" to time.toString(),
        "m" to "react",
        "tag" to tag
    )

    private fun confirmationRequest(account: Account, url: String, form: String? = null): JSONObject {
        check(account.canConfirm) { "需要手机令牌才能处理确认。" }
        if (account.accessToken.isBlank() || account.steamId.isBlank()) {
            throw SessionExpiredException("请先登录 Steam。")
        }
        val response = SteamHttp.raw(
            url = url,
            method = if (form == null) "GET" else "POST",
            form = form,
            headers = authHeaders(account) + mapOf(
                "User-Agent" to USER_AGENT,
                "Accept" to "application/json, text/plain, */*"
            )
        )
        return parseConfirmationResponse(response)
    }

    suspend fun fetchConfirmations(account: Account, time: Long): List<Confirmation> =
        withContext(Dispatchers.IO) {
            check(account.canConfirm) { "需要手机令牌才能读取确认。" }
            val url = "$COMMUNITY/mobileconf/getlist?" +
                buildQuery(
                    confirmationParams(account, time, "list") + listOf("l" to "schinese")
                )
            val json = confirmationRequest(account, url)
            if (!json.optBoolean("success", false)) {
                throw IllegalStateException(
                    json.optString("message", "").ifBlank { "加载确认信息失败" }
                )
            }
            val arr = json.optJSONArray("conf") ?: error("Steam 未返回确认列表，请刷新核对。")
            (0 until arr.length()).map { i ->
                val o = arr.optJSONObject(i) ?: error("确认列表不完整，请刷新核对。")
                val summary = o.optJSONArray("summary")?.let { a ->
                    (0 until a.length()).mapNotNull { index ->
                        localizeConfirmationText(a.optString(index)).takeIf { it.isNotBlank() }
                    }
                } ?: emptyList()
                Confirmation(
                    id = if (o.isNull("id")) "" else o.optString("id"),
                    type = o.optInt("type", 0),
                    headline = localizeConfirmationText(o.optString("headline", ""))
                        .ifBlank { "待确认操作" },
                    summary = summary,
                    icon = o.optString("icon", ""),
                    nonce = if (o.isNull("nonce")) "" else o.optString("nonce"),
                    creationTime = o.optLong("creation_time", 0L),
                    creatorId = o.optString("creator_id").takeIf { (it.toULongOrNull() ?: 0uL) > 0uL }
                )
            }.also(::validateConfirmations)
        }

    /** 单件也使用数组表单；每次提交及核对都重新获取当前校准时间。 */
    internal suspend fun respondMany(
        account: Account,
        confirmations: List<Confirmation>,
        accept: Boolean,
        shouldStop: () -> Boolean,
        onProgress: (Int) -> Unit,
        now: () -> Long
    ): ConfirmationRun = processConfirmations(
        targets = confirmations,
        accept = accept,
        now = now,
        submit = { batch, action, time ->
            withContext(Dispatchers.IO) {
                val params = confirmationParams(account, time, action.tag) + action.fields(batch)
                confirmationRequest(account, "$COMMUNITY/mobileconf/multiajaxop", buildQuery(params))
                    .getBoolean("success")
            }
        },
        readPending = { time -> fetchConfirmations(account, time) },
        shouldStop = shouldStop,
        onProgress = onProgress
    )

    // ---- 批准其他设备登录 ----

    private fun parseClientIds(bytes: ByteArray): List<Long> {
        val out = ArrayList<Long>()
        for (f in ProtoReader(bytes).readAll()) {
            if (f.number != 1) continue
            when (f.wireType) {
                0 -> f.varint?.takeIf { it != 0L }?.let { out.add(it) }
                2 -> f.bytes?.let { b -> ProtoReader(b).readRemainingVarints().filter { it != 0L }.let(out::addAll) }
            }
        }
        return out.distinct()
    }

    private suspend fun pendingIds(accessToken: String): List<Long> = withContext(Dispatchers.IO) {
        val bytes = callProto(
            "IAuthenticationService",
            "GetAuthSessionsForAccount",
            ByteArray(0),
            accessToken = accessToken,
            get = true
        )
        parseClientIds(bytes)
    }

    private fun parseSessionInfo(clientId: Long, bytes: ByteArray): PendingLogin {
        val m = ProtoReader(bytes).readMap()
        return PendingLogin(
            version = m[8]?.asInt()?.toInt() ?: 0,
            clientId = clientId,
            ip = m[1]?.asString().orEmpty(),
            city = m[3]?.asString().orEmpty(),
            state = m[4]?.asString().orEmpty(),
            country = m[5]?.asString().orEmpty(),
            platformType = m[6]?.asInt()?.toInt() ?: 0,
            deviceName = m[7]?.asString().orEmpty(),
            locationMismatch = m[10]?.asBool() ?: false,
            highUsage = m[11]?.asBool() ?: false,
            requestedPersistence = m[12]?.asInt()?.toInt() ?: PERSISTENCE_PERSISTENT
        )
    }

    suspend fun sessionInfo(accessToken: String, clientId: Long): PendingLogin =
        withContext(Dispatchers.IO) {
            val req = ProtoWriter().writeVarint(1, clientId).toByteArray()
            val bytes = callProto(
                "IAuthenticationService",
                "GetAuthSessionInfo",
                req,
                accessToken = accessToken
            )
            parseSessionInfo(clientId, bytes)
        }

    suspend fun fetchPendingLogins(accessToken: String): List<PendingLogin> =
        withContext(Dispatchers.IO) {
            pendingIds(accessToken).mapNotNull { id ->
                try {
                    sessionInfo(accessToken, id)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: java.io.IOException) {
                    null
                } catch (e: SteamApiException) {
                    null
                }
            }
        }

    suspend fun respondToPendingLogin(
        account: Account,
        pending: PendingLogin,
        approve: Boolean,
        rememberPassword: Boolean,
        accessToken: String
    ) = withContext(Dispatchers.IO) {
        approveLogin(
            account = account,
            version = pending.version,
            clientId = pending.clientId,
            approve = approve,
            rememberPassword = rememberPassword,
            accessToken = accessToken
        )
    }

    suspend fun approveLogin(
        account: Account,
        version: Int,
        clientId: Long,
        approve: Boolean,
        rememberPassword: Boolean,
        accessToken: String
    ) = withContext(Dispatchers.IO) {
        val steamId = account.steamId.toLongOrNull()
            ?: throw IllegalStateException("账号缺少 SteamID，无法处理登录确认。")
        if (version <= 0) {
            throw IllegalStateException("登录请求信息不完整，请刷新后重试。")
        }
        val signature = try {
            pendingLoginSignature(account.sharedSecret, version, clientId, steamId)
        } catch (e: Exception) {
            throw IllegalStateException("shared_secret 无效，无法签名登录确认。")
        }
        val req = ProtoWriter()
            .writeVarint(1, version.toLong())
            .writeVarint(2, clientId)
            .writeFixed64(3, steamId)
            .writeBytes(4, signature)
            .writeBool(5, approve)
            .writeVarint(6, if (rememberPassword) PERSISTENCE_PERSISTENT.toLong() else PERSISTENCE_EPHEMERAL.toLong())
            .toByteArray()
        val bytes = callProto(
            "IAuthenticationService",
            "UpdateAuthSessionWithMobileConfirmation",
            req,
            accessToken = accessToken
        )
        if (bytes.isNotEmpty()) {
            val m = ProtoReader(bytes).readMap()
            if (m[1]?.asBool() == false) {
                throw SteamApiException(2, "Steam 未接受该登录确认")
            }
        }
    }

    private suspend fun requestMarketPage(
        account: Account,
        start: Int,
        count: Int
    ): MarketPage? {
        var attempt = 0
        while (true) {
            try {
                val qp = JSONArray()
                    .put(start)
                    .put(count)
                    .put(JSONObject().put("bGetAllData", true).put("category", "active"))
                    .toString()
                val url = "$COMMUNITY/market/actions?" + buildQuery(
                    listOf("q" to "QueryMyListings", "qp" to qp)
                )
                val (code, body) = request(
                    url,
                    headers = marketHeaders(
                        account,
                        mapOf("x-valve-request-type" to "queryAction")
                    )
                )
                if (code == 400 && count == 100) return null
                if (code == 401 || code == 403 || code == 302) {
                    throw SessionExpiredException("Steam 登录状态已失效，请重新登录。")
                }
                if (code == 429) {
                    if (attempt >= 2) {
                        throw SteamApiException(84, "请求过于频繁，请稍后再试。")
                    }
                    delay(1500L * (attempt + 1))
                    attempt++
                    continue
                }
                if (code in 500..599) {
                    if (attempt >= 2) {
                        throw SteamApiException(2, "Steam 服务暂时不可用（HTTP $code）")
                    }
                    delay(1500L * (attempt + 1))
                    attempt++
                    continue
                }
                if (code != 200) throw SteamApiException(2, "加载在售失败（HTTP $code）")
                return MarketParser.parsePage(body, start, count)
            } catch (e: CancellationException) {
                throw e
            } catch (e: SessionExpiredException) {
                throw e
            } catch (e: IOException) {
                if (attempt >= 2) throw e
                delay(1500L * (attempt + 1))
                attempt++
            }
        }
    }

    suspend fun fetchMarketListings(account: Account): List<MarketListing> =
        withContext(Dispatchers.IO) {
            if (account.accessToken.isBlank() || account.steamId.isBlank()) {
                throw SessionExpiredException("maFile 中没有可用的 Session。")
            }
            val collected = LinkedHashMap<String, MarketListing>()
            var start = 0
            var requested = 100
            var pages = 0
            while (pages < 3000) {
                val page = requestMarketPage(account, start, requested)
                if (page == null) {
                    if (requested == 100) {
                        requested = 50
                        continue
                    }
                    throw SteamApiException(2, "在售列表返回异常，请稍后重试。")
                }
                pages++
                var added = 0
                for (item in page.listings) {
                    if (collected.putIfAbsent(item.listingId, item) == null) added++
                }
                if (!page.more) break
                if (added == 0) {
                    throw SteamApiException(2, "在售列表返回异常，请稍后重试。")
                }
                start += requested
                if (page.legacy) requested = 25
            }
            if (pages >= 3000) {
                throw SteamApiException(2, "在售物品过多，暂时无法全部加载。")
            }
            collected.values.toList()
        }

    suspend fun cancelMarketListing(account: Account, listingId: String) =
        withContext(Dispatchers.IO) {
            if (account.accessToken.isBlank() || account.steamId.isBlank()) {
                throw SessionExpiredException("maFile 中没有可用的 Session。")
            }
            if (listingId.isBlank()) throw SteamApiException(2, "缺少在售物品 ID")
            val payload = JSONObject()
                .put("m", "CancelSellListing")
                .put("mp", JSONArray().put(listingId))
                .toString()
            val response = try {
                SteamHttp.raw(
                    "$COMMUNITY/market/actions",
                    method = "POST",
                    headers = marketHeaders(
                        account,
                        mapOf("x-valve-request-type" to "mutationAction")
                    ),
                    json = payload
                )
            } catch (e: IOException) {
                throw IOException("无法连接 Steam", e)
            }
            parseDelistResponse(response)
        }

    suspend fun fetchInventory(
        account: Account,
        onPartial: (suspend (List<InventoryItem>) -> Unit)? = null
    ): List<InventoryItem> = withContext(Dispatchers.IO) {
        if (account.accessToken.isBlank() || account.steamId.isBlank()) {
            throw SessionExpiredException("maFile 中没有可用的 Session。")
        }
        val profilePath = "/profiles/${account.steamId}"
        val started = System.currentTimeMillis()
        val pageResponse = try {
            SteamHttp.raw(
                "$COMMUNITY$profilePath/inventory/",
                headers = marketHeaders(
                    account,
                    mapOf("Cache-Control" to "no-cache")
                )
            )
        } catch (e: IOException) {
            throw IOException("无法连接 Steam", e)
        }
        val pageCode = pageResponse.code
        if (pageCode == 401 || pageCode == 403 || pageCode == 302) {
            throw SessionExpiredException("Steam 登录状态已失效，请重新登录。")
        }
        if (pageCode == 429) {
            throw SteamApiException(84, "请求过于频繁，请稍后再试。")
        }
        if (pageCode != 200) throw SteamApiException(2, "加载库存失败（HTTP $pageCode）")
        val contexts = InventoryParser.parseContexts(String(pageResponse.body, Charsets.UTF_8))
        if (contexts.isEmpty()) return@withContext emptyList()
        val orderedContexts = contexts.sortedBy {
            when (it.appId) {
                InventoryParser.APP_ID -> 0
                570 -> 1
                else -> 2
            }
        }
        val all = ArrayList<InventoryItem>()
        var firstError: Exception? = null
        for (context in orderedContexts) {
            try {
                val items = fetchInventoryContext(
                    account,
                    profilePath,
                    context.appId,
                    context.contextId,
                    context.appName,
                    started
                )
                all.addAll(items)
                onPartial?.invoke(all.toList())
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: SessionExpiredException) {
                throw e
            } catch (e: Exception) {
                // 静默整批更新不能用残缺快照覆盖原库存；限频后也不能继续请求后续分类。
                if (onPartial == null || (e is SteamApiException && e.eresult == 84)) throw e
                if (firstError == null) firstError = e
            }
        }
        // 分批初显保留已有内容，但残缺快照不能用于解除待确认保护。
        if (firstError != null) throw firstError
        all
    }

    private fun fetchInventoryContext(
        account: Account,
        profilePath: String,
        appId: Int,
        contextId: String,
        gameName: String,
        started: Long
    ): List<InventoryItem> {
        val assets = LinkedHashMap<String, JSONObject>()
        val descriptions = LinkedHashMap<String, JSONObject>()
        val referer = "https://steamcommunity.com$profilePath/inventory"
        var start = 0
        var pages = 0
        while (true) {
            if (pages >= 100) {
                throw SteamApiException(2, "库存物品过多，暂时无法全部加载。")
            }
            if (System.currentTimeMillis() - started > 90_000L) {
                throw SteamApiException(2, "加载库存超时，请稍后重试。")
            }
            val params = mutableListOf<Pair<String, String>>()
            params.add("l" to "schinese")
            if (start > 0) params.add("start" to start.toString())
            val url = "$COMMUNITY$profilePath/inventory/json/$appId/$contextId?" + buildQuery(params)
            val response = try {
                SteamHttp.raw(
                    url,
                    headers = marketHeaders(
                        account,
                        mapOf(
                            "Cache-Control" to "no-cache",
                            "Referer" to referer
                        )
                    )
                )
            } catch (e: IOException) {
                throw IOException("无法连接 Steam", e)
            }
            val code = response.code
            if (code == 401 || code == 403 || code == 302) {
                throw SessionExpiredException("Steam 登录状态已失效，请重新登录。")
            }
            if (code == 429) {
                throw SteamApiException(84, "请求过于频繁，请稍后再试。")
            }
            if (code != 200) throw SteamApiException(2, "加载库存失败（HTTP $code）")
            val page = InventoryParser.parseRawPage(String(response.body, Charsets.UTF_8), start)
            var added = 0
            for ((id, entry) in page.assets) {
                if (assets.put(id, entry) == null) added++
            }
            descriptions.putAll(page.descriptions)
            pages++
            if (!page.more) break
            val next = page.nextStart
            if (added == 0 || next == null) {
                throw SteamApiException(2, "库存分页数据异常，请稍后重试。")
            }
            start = next
        }
        return InventoryParser.buildItems(assets, descriptions, appId, contextId, gameName)
    }

    suspend fun fetchLowestPrice(appId: Int, marketHashName: String): String? = withContext(Dispatchers.IO) {
        if (appId <= 0 || marketHashName.isBlank()) return@withContext null
        val url = "$COMMUNITY/market/priceoverview/?" + buildQuery(
            listOf(
                "appid" to appId.toString(),
                "currency" to "23",
                "market_hash_name" to marketHashName
            )
        )
        val (code, body) = try {
            request(
                url,
                headers = mapOf(
                    "Accept" to "application/json",
                    "Referer" to "https://steamcommunity.com/market/"
                )
            )
        } catch (e: IOException) {
            throw IOException("无法连接 Steam", e)
        }
        if (code == 429) throw SteamApiException(84, "请求过于频繁，请稍后再试。")
        if (code != 200) return@withContext null
        MarketPriceParser.parseLowestPrice(body)
    }

    suspend fun searchMarket(
        query: String,
        account: Account? = null,
        count: Int = 50
    ): List<MarketSearchResult> = withContext(Dispatchers.IO) {
        val keyword = query.trim()
        if (keyword.isBlank()) return@withContext emptyList()
        val qp = JSONArray().put(
            JSONObject()
                .put("appid", 0)
                .put("query", keyword)
                .put("strQuery", keyword)
                .put("start", 0)
                .put("count", count.coerceIn(1, 100))
                .put("sort", 0)
                .put("direction", 2)
                .put("bSearchDescriptions", false)
        ).toString()
        val url = "$COMMUNITY/market/actions?" + buildQuery(
            listOf("q" to "Search", "qp" to qp, "l" to "schinese")
        )
        val (code, body) = try {
            request(url, headers = marketDataHeaders(queryAction = true, account = account))
        } catch (e: IOException) {
            throw IOException("无法连接 Steam", e)
        }
        if (code == 429) throw SteamApiException(84, "请求过于频繁，请稍后再试。")
        if (code != 200) throw SteamApiException(2, "搜索市场失败（HTTP $code）")
        MarketParser.parseSearchResults(body, keyword)
    }

    /**
     * CS2 市场把同一皮肤的磨损/StatTrak/纪念品合并为一个 group；
     * 变体列表在物品页 HTML 前部的 buckets JSON 中。
     */
    suspend fun fetchMarketBuckets(
        appId: Int,
        marketHashName: String,
        fallback: InventoryItem,
        account: Account? = null
    ): List<MarketSearchResult> = withContext(Dispatchers.IO) {
        if (appId <= 0 || marketHashName.isBlank()) return@withContext emptyList()
        val encoded = URLEncoder.encode(marketHashName, "UTF-8").replace("+", "%20")
        val url = "$COMMUNITY/market/listings/$appId/$encoded?l=schinese"
        val headers = linkedMapOf(
            "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
            "Accept-Language" to "zh-CN,zh;q=0.9",
            "Referer" to "$COMMUNITY/market/"
        )
        val finalHeaders = if (account != null) marketHeaders(account, headers) else headers
        val response = try {
            SteamHttp.prefix(url, 512 * 1024, finalHeaders)
        } catch (e: IOException) {
            throw IOException("无法连接 Steam", e)
        }
        if (response.code == 429) throw SteamApiException(84, "请求过于频繁，请稍后再试。")
        if (response.code != 200) return@withContext emptyList()
        MarketParser.parseMarketBuckets(String(response.body, Charsets.UTF_8), fallback)
    }

    private fun marketDataHeaders(
        queryAction: Boolean = false,
        account: Account? = null
    ): Map<String, String> {
        val headers = linkedMapOf(
            "Accept" to "application/json, text/plain, */*",
            "Accept-Language" to "zh-CN,zh;q=0.9",
            "Referer" to "$COMMUNITY/market/",
            "X-Requested-With" to "XMLHttpRequest"
        )
        if (queryAction) headers["x-valve-request-type"] = "queryAction"
        return if (account != null) marketHeaders(account, headers) else headers
    }

    suspend fun fetchOrderBook(
        appId: Int,
        marketHashName: String,
        account: Account? = null
    ): MarketOrderBook = withContext(Dispatchers.IO) {
        if (appId <= 0 || marketHashName.isBlank()) {
            throw SteamApiException(2, "该物品暂无行情数据。")
        }
        val qp = org.json.JSONArray().put(appId).put(marketHashName).toString()
        val url = "$COMMUNITY/market/orderbook?" + buildQuery(
            listOf("q" to "Load", "qp" to qp)
        )
        val (code, body) = request(url, headers = marketDataHeaders(account = account))
        if (code == 429) throw SteamApiException(84, "请求过于频繁，请稍后再试。")
        if (code != 200) throw SteamApiException(2, "加载行情失败（HTTP $code）")
        MarketParser.parseOrderBook(body)
    }

    suspend fun fetchPriceHistory(
        appId: Int,
        marketHashName: String,
        account: Account? = null
    ): MarketPriceHistory =
        withContext(Dispatchers.IO) {
            if (appId <= 0 || marketHashName.isBlank()) {
                throw SteamApiException(2, "该物品暂无行情数据。")
            }
            val qp = org.json.JSONArray().put(appId).put(marketHashName).toString()
            val url = "$COMMUNITY/market/actions?" + buildQuery(
                listOf("q" to "QueryPriceHistory", "qp" to qp)
            )
            val (code, body) = request(url, headers = marketDataHeaders(queryAction = true, account = account))
            if (code == 429) throw SteamApiException(84, "请求过于频繁，请稍后再试。")
            if (code != 200) throw SteamApiException(2, "加载价格历史失败（HTTP $code）")
            MarketParser.parsePriceHistory(body)
        }

    suspend fun fetchFeeStructure(
        appId: Int,
        currencyId: Int,
        account: Account? = null
    ): MarketFeeStructure =
        withContext(Dispatchers.IO) {
            if (appId <= 0 || currencyId <= 0) {
                throw SteamApiException(2, "手续费数据无效。")
            }
            val qp = org.json.JSONArray().put(appId).put(currencyId).toString()
            val url = "$COMMUNITY/market/actions?" + buildQuery(
                listOf("q" to "QueryFeeStructure", "qp" to qp)
            )
            val (code, body) = request(url, headers = marketDataHeaders(queryAction = true, account = account))
            if (code == 429) throw SteamApiException(84, "请求过于频繁，请稍后再试。")
            if (code != 200) throw SteamApiException(2, "加载手续费失败（HTTP $code）")
            MarketParser.parseFeeStructure(body, currencyId)
        }

    suspend fun sellMarketItem(account: Account, request: InventorySellRequest): InventorySellResult =
        withContext(Dispatchers.IO) {
            if (account.accessToken.isBlank() || account.steamId.isBlank()) {
                throw SessionExpiredException("maFile 中没有可用的 Session。")
            }
            if (request.priceCents <= 0) throw SteamApiException(2, "上架价格无效")
            if (request.assetId.isBlank()) throw SteamApiException(2, "缺少库存物品 ID")
            val sid = account.sessionId.ifBlank { randomSessionId() }
            val form = buildQuery(
                listOf(
                    "sessionid" to sid,
                    "appid" to request.appId.toString(),
                    "contextid" to request.contextId,
                    "assetid" to request.assetId,
                    "amount" to request.amount.coerceAtLeast(1).toString(),
                    "price" to request.priceCents.toString()
                )
            )
            val response = try {
                SteamHttp.raw(
                    "$COMMUNITY/market/sellitem/",
                    method = "POST",
                    form = form,
                    headers = marketHeaders(
                        account,
                        mapOf(
                            "X-Requested-With" to "XMLHttpRequest",
                            "Referer" to "$COMMUNITY/profiles/${account.steamId}/inventory/",
                            "Origin" to COMMUNITY
                        ),
                        sessionId = sid
                    )
                )
            } catch (e: IOException) {
                throw IOException("无法连接 Steam", e)
            }
            val code = response.code
            if (code == 401 || code == 403 || code == 302) {
                throw SessionExpiredException("Steam 登录状态已失效，请重新登录。")
            }
            if (code == 429) throw SteamApiException(84, "请求过于频繁，请稍后再试。")
            if (code != 200) {
                val message = runCatching {
                    org.json.JSONObject(String(response.body, Charsets.UTF_8)).optString("message", "")
                }.getOrNull().orEmpty()
                throw SteamApiException(
                    2,
                    if (message.isNotBlank()) "上架失败：$message" else "上架失败（HTTP $code）"
                )
            }
            InventoryParser.parseSellResult(String(response.body, Charsets.UTF_8))
        }

    private fun requireAccess(account: Account) {
        if (account.accessToken.isBlank() || account.steamId.isBlank()) {
            throw SessionExpiredException("maFile 中没有可用的 Session。")
        }
    }

    private fun isLoginPage(raw: RawResponse): Boolean {
        if (raw.code == 401 || raw.code == 403) return true
        val uri = runCatching { java.net.URI(raw.finalUrl.lowercase()) }.getOrNull() ?: return false
        val host = uri.host?.lowercase().orEmpty()
        val path = uri.path?.lowercase().orEmpty()
        return host == "login.steampowered.com" || path.startsWith("/login")
    }

    private fun webHeaders(
        account: Account,
        extra: Map<String, String> = emptyMap(),
        cookie: String? = null
    ): Map<String, String> {
        val sid = account.sessionId.ifBlank { randomSessionId() }
        val headers = linkedMapOf(
            "User-Agent" to BROWSER_UA,
            "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
            "Accept-Language" to "zh-CN,zh;q=0.9,en;q=0.8",
            "Cookie" to (cookie ?: "steamLoginSecure=${account.steamId}%7C%7C${account.accessToken}; sessionid=$sid"),
            "Referer" to "$COMMUNITY/"
        )
        headers.putAll(extra)
        return headers
    }

    private fun webGet(account: Account, url: String, referer: String = "$COMMUNITY/"): RawResponse {
        return try {
            SteamHttp.raw(url, headers = webHeaders(account, mapOf("Referer" to referer)))
        } catch (e: IOException) {
            throw IOException("无法连接 Steam", e)
        }
    }

    private data class StoreSession(val cookies: Map<String, String>, val sessionId: String)

    private fun storeBootstrap(account: Account): StoreSession {
        val sid = account.sessionId.ifBlank { randomSessionId() }
        val initialCookie = "steamLoginSecure=${account.steamId}%7C%7C${account.accessToken}; sessionid=$sid"
        val headers = webHeaders(
            account,
            mapOf(
                "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
                "Referer" to "$STORE/"
            ),
            cookie = initialCookie
        )
        val raw = try {
            SteamHttp.raw("$STORE/account/registerkey", headers = headers)
        } catch (e: IOException) {
            throw IOException("无法连接 Steam", e)
        }
        if (isLoginPage(raw)) throw SessionExpiredException("Steam 登录状态已失效，请重新登录。")
        if (raw.code !in 200..299) {
            throw SteamApiException(2, "无法打开 Steam 兑换页（HTTP ${raw.code}）")
        }
        val cookies = LinkedHashMap(raw.cookies)
        if (!cookies.containsKey("steamLoginSecure")) {
            cookies["steamLoginSecure"] = "${account.steamId}%7C%7C${account.accessToken}"
        }
        val sessionId = cookies["sessionid"].orEmpty().ifBlank { sid }
        cookies["sessionid"] = sessionId
        return StoreSession(cookies, sessionId)
    }

    private fun storePostJson(
        account: Account,
        path: String,
        params: List<Pair<String, String>>,
        session: StoreSession,
        referer: String
    ): JSONObject {
        val form = buildQuery(params + ("sessionid" to session.sessionId))
        val headers = webHeaders(
            account,
            mapOf(
                "Accept" to "application/json, text/plain, */*",
                "Content-Type" to "application/x-www-form-urlencoded; charset=UTF-8",
                "X-Requested-With" to "XMLHttpRequest",
                "Origin" to STORE,
                "Referer" to referer
            ),
            cookie = session.cookies.entries.joinToString("; ") { "${it.key}=${it.value}" }
        )
        val raw = try {
            SteamHttp.raw("$STORE$path", method = "POST", form = form, headers = headers)
        } catch (e: IOException) {
            throw IOException("无法连接 Steam", e)
        }
        if (isLoginPage(raw)) throw SessionExpiredException("Steam 登录状态已失效，请重新登录。")
        if (raw.code == 429) throw SteamApiException(84, "请求过于频繁，请稍后再试。")
        if (raw.code !in 200..299) throw SteamApiException(2, "请求失败（HTTP ${raw.code}）")
        val text = String(raw.body, Charsets.UTF_8)
        return try {
            JSONObject(text)
        } catch (e: Exception) {
            throw SteamApiException(2, "Steam 返回数据无法解析。")
        }
    }

    private fun optInt(obj: JSONObject, key: String): Int =
        obj.optString(key).trim().toIntOrNull() ?: obj.optInt(key, 0)

    private fun fixed64Unsigned(field: ProtoField): String =
        java.lang.Long.toUnsignedString(field.asFixed64())

    private fun parseAuthUsage(bytes: ByteArray): AuthSession? {
        var time = 0L
        var country = ""
        var state = ""
        var city = ""
        for (f in ProtoReader(bytes).readAll()) {
            when (f.number) {
                1 -> time = f.asInt()
                4 -> country = f.asString()
                5 -> state = f.asString()
                6 -> city = f.asString()
            }
        }
        return AuthSession(
            tokenId = "",
            tokenIdLong = 0L,
            description = "",
            timeUpdated = 0L,
            platformType = 0,
            loggedIn = false,
            lastSeenTime = time,
            country = country,
            state = state,
            city = city
        )
    }

    private fun parseAuthSession(bytes: ByteArray): AuthSession? {
        var tokenId = ""
        var tokenIdLong = 0L
        var description = ""
        var timeUpdated = 0L
        var platformType = 0
        var loggedIn = false
        var usage: AuthSession? = null
        for (f in ProtoReader(bytes).readAll()) {
            when (f.number) {
                1 -> if (f.wireType == 1) {
                    tokenIdLong = f.asFixed64()
                    tokenId = fixed64Unsigned(f)
                }
                2 -> description = f.asString()
                3 -> timeUpdated = f.asInt()
                4 -> platformType = f.asInt().toInt()
                5 -> loggedIn = f.asBool()
                10 -> f.bytes?.let { usage = parseAuthUsage(it) }
            }
        }
        if (tokenId.isEmpty()) return null
        return AuthSession(
            tokenId = tokenId,
            tokenIdLong = tokenIdLong,
            description = description,
            timeUpdated = timeUpdated,
            platformType = platformType,
            loggedIn = loggedIn,
            lastSeenTime = usage?.lastSeenTime ?: 0L,
            country = usage?.country.orEmpty(),
            state = usage?.state.orEmpty(),
            city = usage?.city.orEmpty()
        )
    }

    suspend fun fetchAuthorizedSessions(account: Account): AuthSessionList =
        withContext(Dispatchers.IO) {
            requireAccess(account)
            val response = callProto(
                "IAuthenticationService",
                "EnumerateTokens",
                ByteArray(0),
                accessToken = account.accessToken
            )
            var requesting = ""
            val sessions = ArrayList<AuthSession>()
            for (f in ProtoReader(response).readAll()) {
                when (f.number) {
                    1 -> f.bytes?.let { parseAuthSession(it)?.let { item -> sessions.add(item) } }
                    2 -> if (f.wireType == 1) requesting = fixed64Unsigned(f)
                }
            }
            AuthSessionList(sessions.sortedByDescending { it.lastActivityTime }, requesting)
        }

    suspend fun revokeAuthSession(account: Account, session: AuthSession) {
        withContext(Dispatchers.IO) {
            requireAccess(account)
            val steamId = account.steamId.toLongOrNull()
                ?: throw IllegalStateException("账号缺少 SteamID，无法退出设备。")
            val signature = try {
                revokeTokenSignature(account.sharedSecret, session.tokenId)
            } catch (e: Exception) {
                throw IllegalStateException("shared_secret 无效，无法退出设备。")
            }
            val req = ProtoWriter()
                .writeFixed64(1, session.tokenIdLong)
                .writeFixed64(2, steamId)
                .writeVarint(3, 1L)
                .writeBytes(4, signature)
                .toByteArray()
            callProto(
                "IAuthenticationService",
                "RevokeRefreshToken",
                req,
                accessToken = account.accessToken
            )
        }
    }

    suspend fun fetchWalletInfo(account: Account): WalletInfo = withContext(Dispatchers.IO) {
        requireAccess(account)
        // 新版市场不再在 HTML 中输出 g_rgWalletInfo，钱包余额通过
        // /market/actions?q=QueryUserBillingInfo 返回的 wallet_info 获取。
        val url = "$COMMUNITY/market/actions?" + buildQuery(
            listOf("q" to "QueryUserBillingInfo", "qp" to "[]")
        )
        val (code, body) = try {
            request(url, headers = marketDataHeaders(queryAction = true, account = account))
        } catch (e: IOException) {
            throw IOException("无法连接 Steam", e)
        }
        if (code == 401 || code == 403) {
            throw SessionExpiredException("Steam 登录状态已失效，请重新登录。")
        }
        if (code == 429) throw SteamApiException(84, "请求过于频繁，请稍后再试。")
        if (code != 200) throw SteamApiException(2, "读取钱包失败（HTTP $code）")
        parseWalletInfoResponse(body)
    }

    suspend fun fetchTradeUrl(account: Account): String? = withContext(Dispatchers.IO) {
        requireAccess(account)
        val url = "$COMMUNITY/profiles/${account.steamId}/tradeoffers/privacy"
        val raw = webGet(account, url, referer = url)
        if (isLoginPage(raw)) throw SessionExpiredException("Steam 登录状态已失效，请重新登录。")
        if (raw.code != 200) throw SteamApiException(2, "读取交易 URL 失败（HTTP ${raw.code}）")
        val html = String(raw.body, Charsets.UTF_8)
        Regex("""https?://(?:www\.)?steamcommunity\.com/tradeoffer/new/?(?:\?partner=\d+(?:&amp;|&)token=[a-zA-Z0-9_-]+)""")
            .find(html)?.value
    }

    suspend fun fetchApiKey(account: Account): ApiKeyLookup = withContext(Dispatchers.IO) {
        requireAccess(account)
        val raw = webGet(account, "$COMMUNITY/dev/apikey?l=english", referer = "$COMMUNITY/dev/apikey")
        if (isLoginPage(raw)) throw SessionExpiredException("Steam 登录状态已失效，请重新登录。")
        if (raw.code != 200) throw SteamApiException(2, "读取 API Key 失败（HTTP ${raw.code}）")
        val html = String(raw.body, Charsets.UTF_8)
        Regex("""<p>Key: ([0-9A-F]+)</p>""").find(html)?.let {
            return@withContext ApiKeyLookup.Found(it.groupValues[1])
        }
        when {
            html.contains("You must have a validated email address to create a Steam Web API key.") ->
                ApiKeyLookup.NotFound("需要先验证邮箱，才能获取 API Key。")
            html.contains("Steam Guard Mobile Authenticator") ->
                ApiKeyLookup.NotFound("需要绑定 Steam 手机令牌，才能获取 API Key。")
            html.contains("<h2>Access Denied</h2>") ->
                ApiKeyLookup.NotFound("访问被拒绝，无法获取 API Key。")
            else -> ApiKeyLookup.NotFound("未找到 API Key。")
        }
    }

    suspend fun fetchJoinTime(account: Account, apiKey: String?): Long? = withContext(Dispatchers.IO) {
        val auth = when {
            !apiKey.isNullOrBlank() -> listOf("key" to apiKey)
            account.accessToken.isNotBlank() -> listOf("access_token" to account.accessToken)
            else -> return@withContext null
        }
        val url = "$API/ISteamUser/GetPlayerSummaries/v0002/?" +
            buildQuery(auth + ("steamids" to account.steamId))
        val (code, body) = request(url)
        if (code != 200) return@withContext null
        val players = JSONObject(body).optJSONObject("response")?.optJSONArray("players")
            ?: return@withContext null
        for (i in 0 until players.length()) {
            val player = players.optJSONObject(i) ?: continue
            if (player.optString("steamid") == account.steamId) {
                return@withContext player.optLong("timecreated").takeIf { it > 0 }
            }
        }
        null
    }

    private fun productKeyError(detail: Int): String? = when (detail) {
        9 -> "该账号已拥有此产品（9）"
        13 -> "该密钥在当前地区不可用（13）"
        14 -> "密钥无效（14）"
        15 -> "此密钥已被激活（15）"
        24 -> "需要先拥有基础产品（24）"
        36 -> "需要先在 PS3 上登录（36）"
        53 -> "尝试次数过多，请稍后再试（53）"
        else -> null
    }

    suspend fun redeemProductKey(account: Account, productKey: String): RedeemOutcome =
        withContext(Dispatchers.IO) {
            requireAccess(account)
            val key = productKey.replace(Regex("""\s+"""), "").uppercase(Locale.ROOT)
            if (key.isEmpty()) throw IllegalArgumentException("请输入产品密钥。")
            val session = storeBootstrap(account)
            val json = storePostJson(
                account,
                "/account/ajaxregisterkey/",
                listOf("product_key" to key),
                session,
                "$STORE/account/registerkey"
            )
            val success = optInt(json, "success") == 1
            val receipt = json.optJSONObject("purchase_receipt_info")
            val detail = when {
                json.has("purchase_result_details") -> optInt(json, "purchase_result_details")
                receipt != null && receipt.has("result_detail") -> optInt(receipt, "result_detail")
                receipt != null && receipt.has("resultdetail") -> optInt(receipt, "resultdetail")
                else -> -1
            }
            if (success) {
                val items = receipt?.optJSONArray("line_items")
                val names = ArrayList<String>()
                if (items != null) {
                    for (i in 0 until items.length()) {
                        val name = items.optJSONObject(i)?.optString("line_item_description").orEmpty().trim()
                        if (name.isNotEmpty()) names.add(name)
                    }
                }
                RedeemOutcome(
                    true,
                    if (names.isNotEmpty()) "兑换成功：${names.joinToString("、")}" else "兑换成功"
                )
            } else {
                RedeemOutcome(false, productKeyError(detail) ?: "兑换失败（Steam 错误码 $detail）")
            }
        }

    suspend fun redeemWalletCode(account: Account, rawCode: String): RedeemOutcome =
        withContext(Dispatchers.IO) {
            requireAccess(account)
            val code = rawCode.replace(Regex("""\s+"""), "").uppercase(Locale.ROOT)
            if (code.isEmpty()) throw IllegalArgumentException("请输入钱包充值码。")
            val session = storeBootstrap(account)
            val json = storePostJson(
                account,
                "/account/ajaxredeemwalletcode",
                listOf("wallet_code" to code),
                session,
                "$STORE/account/registerkey"
            )
            val result = optInt(json, "success")
            val detail = optInt(json, "detail")
            val balance = json.optString("formattednewwalletbalance").trim()
            if (result == 1 && detail == 0) {
                RedeemOutcome(true, if (balance.isNotEmpty()) "兑换成功，当前余额 $balance" else "兑换成功")
            } else {
                val base = if (result != 1) eresultLabel(result) else "Steam 拒绝兑换"
                RedeemOutcome(false, if (detail != 0) "$base（详情 $detail）" else base)
            }
        }
}
