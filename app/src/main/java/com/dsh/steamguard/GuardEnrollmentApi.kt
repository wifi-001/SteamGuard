package com.dsh.steamguard

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Base64
import java.util.Locale
import java.util.UUID

internal data class TwoFactorEnrollmentStatus(
    val state: Int,
    val authenticatorType: Int?,
    val guardScheme: Int?
) {
    val hasGuard: Boolean?
        get() = when {
            state == 1 && (authenticatorType == null || authenticatorType == 1) &&
                (guardScheme == null || guardScheme == 2) -> true
            state == 0 && (authenticatorType == null || authenticatorType == 0) &&
                (guardScheme == null || guardScheme == 0 || guardScheme == 1) -> false
            else -> null
        }
}

internal data class AddAuthenticatorResult(
    val status: Int,
    val success: Boolean = false,
    val sharedSecret: String = "",
    val serialNumber: String = "",
    val revocationCode: String = "",
    val uri: String = "",
    val serverTime: Long = 0L,
    val accountName: String = "",
    val tokenGid: String = "",
    val identitySecret: String = "",
    val secret1: String = "",
    val phoneNumberHint: String = "",
    val confirmType: Int = 0,
    val nextStep: Int = 0
)

internal data class FinalizeActivationResult(
    val success: Boolean,
    val invalidActivationCode: Boolean = false,
    val message: String? = null
)

internal data class PhoneSetResult(
    val email: String,
    val phoneFormatted: String
)

internal data class EmailWaitResult(
    val awaiting: Boolean,
    val secondsToWait: Int
)

internal data class ReplacementGuardData(
    val sharedSecret: String,
    val identitySecret: String,
    val secret1: String,
    val serialNumber: String,
    val revocationCode: String,
    val uri: String,
    val serverTime: Long,
    val accountName: String,
    val tokenGid: String,
    val status: Int,
    val guardScheme: Int,
    val steamId: String
)

internal data class EnrollGuardData(
    val sharedSecret: String,
    val identitySecret: String,
    val secret1: String,
    val serialNumber: String,
    val revocationCode: String,
    val uri: String,
    val serverTime: Long,
    val accountName: String,
    val tokenGid: String,
    val deviceId: String,
    val status: Int,
    val steamId: String
)

internal fun newEnrollDeviceId(): String =
    "android:" + UUID.randomUUID().toString().lowercase(Locale.ROOT)

internal fun buildEnrolledRaw(account: Account, data: EnrollGuardData): String {
    val out = JSONObject(account.raw)
    guardFields.forEach { out.remove(it) }
    out.remove("local_login_only")
    out.put("shared_secret", data.sharedSecret)
    out.put("identity_secret", data.identitySecret)
    out.put("secret_1", data.secret1)
    out.put("serial_number", data.serialNumber)
    out.put("revocation_code", data.revocationCode)
    out.put("uri", data.uri)
    out.put("server_time", data.serverTime)
    out.put("token_gid", data.tokenGid)
    out.put("device_id", data.deviceId)
    out.put("status", data.status)
    out.put("fully_enrolled", true)
    if (data.accountName.isNotBlank()) out.put("account_name", data.accountName)
    out.put("steamid", data.steamId)
    return out.toString()
}

internal object GuardEnrollmentApi {
    private const val API = "https://api.steampowered.com"
    private const val JSON_USER_AGENT =
        "Dalvik/2.1.0 (Linux; U; Android 9; Valve Steam App Version/3)"
    private const val PROTO_USER_AGENT = "okhttp/4.9.2"

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun form(params: List<Pair<String, String>>): String =
        params.joinToString("&") { "${enc(it.first)}=${enc(it.second)}" }

    private fun base64(bytes: ByteArray): String =
        Base64.getEncoder().encodeToString(bytes)

    private fun unsigned(value: Long): String =
        java.lang.Long.toUnsignedString(value)

    private fun JSONObject.str(key: String): String =
        if (!has(key) || isNull(key)) "" else opt(key)?.toString()?.trim().orEmpty()

    private fun JSONObject.number(key: String): Long =
        str(key).toLongOrNull() ?: optLong(key, 0L)

    private fun JSONObject.intValue(key: String): Int =
        str(key).toIntOrNull() ?: optInt(key, 0)

    private fun send(
        path: String,
        accessToken: String,
        params: List<Pair<String, String>>,
        proto: Boolean
    ): RawResponse {
        val headers = if (proto) {
            mapOf(
                "User-Agent" to PROTO_USER_AGENT,
                "Accept" to "application/json, text/plain, */*",
                "Sec-Fetch-Site" to "cross-site",
                "Sec-Fetch-Mode" to "cors",
                "Sec-Fetch-Dest" to "empty"
            )
        } else {
            mapOf(
                "User-Agent" to JSON_USER_AGENT,
                "Accept" to "application/json, text/plain, */*"
            )
        }
        val url = "$API/$path/v1/?access_token=${enc(accessToken)}"
        val response = SteamHttp.raw(
            url = url,
            method = "POST",
            form = form(params),
            headers = headers
        )
        val xEresult = response.xEresult?.trim()?.toIntOrNull()
        when {
            response.code == 429 || xEresult == 84 ->
                throw SteamApi.SteamApiException(84, "请求过于频繁，请稍后再试。")
            response.code == 401 || xEresult == 21 || xEresult == 27 ->
                throw SteamApi.SessionExpiredException("Steam 登录已失效，请重新登录。")
            xEresult != null && xEresult != 1 ->
                throw SteamApi.SteamApiException(
                    xEresult,
                    response.xError?.takeIf { it.isNotBlank() } ?: SteamApi.eresultLabel(xEresult)
                )
            response.code !in 200..299 ->
                throw SteamApi.SteamApiException(2, "Steam 请求失败（HTTP ${response.code}）")
        }
        return response
    }

    private fun postJson(
        path: String,
        accessToken: String,
        params: List<Pair<String, String>>,
        requireResponse: Boolean = true
    ): JSONObject? {
        val response = send(path, accessToken, params, proto = false)
        val text = String(response.body, Charsets.UTF_8).trim()
        if (text.isEmpty()) {
            if (requireResponse) {
                throw SteamApi.SteamApiException(2, "Steam 返回了空数据，请稍后重试。")
            }
            return null
        }
        val root = runCatching { JSONObject(text) }.getOrNull()
        if (root == null) {
            if (requireResponse) {
                throw SteamApi.SteamApiException(2, "Steam 返回了无法解析的数据。")
            }
            return null
        }
        val inner = root.optJSONObject("response")
        if (requireResponse && inner == null) {
            throw SteamApi.SteamApiException(2, "Steam 返回的数据不完整。")
        }
        return inner ?: root
    }

    private fun callProto(
        iface: String,
        method: String,
        request: ByteArray,
        accessToken: String
    ): ByteArray {
        val encoded = base64(request)
        val response = send(
            "$iface/$method",
            accessToken,
            listOf("input_protobuf_encoded" to encoded),
            proto = true
        )
        return response.body
    }

    suspend fun queryStatus(accessToken: String, steamId: Long): TwoFactorEnrollmentStatus =
        withContext(Dispatchers.IO) {
            val response = postJson(
                "ITwoFactorService/QueryStatus",
                accessToken,
                listOf("steamid" to steamId.toString())
            ) ?: throw SteamApi.SteamApiException(2, "Steam 未返回验证器状态。")
            parseEnrollmentStatus(response)
                ?: throw SteamApi.SteamApiException(2, "Steam 返回了无法解析的验证器状态。")
        }

    suspend fun addAuthenticator(
        accessToken: String,
        steamId: String,
        deviceId: String,
        authenticatorTime: Long
    ): AddAuthenticatorResult = withContext(Dispatchers.IO) {
        val response = postJson(
            "ITwoFactorService/AddAuthenticator",
            accessToken,
            listOf(
                "steamid" to steamId,
                "authenticator_time" to authenticatorTime.toString(),
                "authenticator_type" to "1",
                "device_identifier" to deviceId,
                "sms_phone_id" to "1"
            )
        ) ?: throw SteamApi.SteamApiException(2, "Steam 未返回验证器数据。")
        val status = response.intValue("status")
        AddAuthenticatorResult(
            status = status,
            success = status == 1,
            sharedSecret = response.str("shared_secret"),
            serialNumber = response.str("serial_number"),
            revocationCode = response.str("revocation_code"),
            uri = response.str("uri"),
            serverTime = response.number("server_time"),
            accountName = response.str("account_name"),
            tokenGid = response.str("token_gid"),
            identitySecret = response.str("identity_secret"),
            secret1 = response.str("secret_1"),
            phoneNumberHint = response.str("phone_number_hint"),
            confirmType = response.intValue("confirm_type"),
            nextStep = response.intValue("next_step")
        )
    }

    suspend fun finalizeActivation(
        accessToken: String,
        steamId: String,
        activationCode: String,
        sharedSecret: String,
        initialServerTime: Long
    ): FinalizeActivationResult = withContext(Dispatchers.IO) {
        var offsetMs = initialServerTime * 1000L - System.currentTimeMillis()
        var retries = 0
        var lastResult = FinalizeActivationResult(
            false,
            message = "Steam 尚未完成验证器激活，请稍后重试。"
        )
        while (retries < 30) {
            val nowMs = System.currentTimeMillis() + offsetMs
            val authSeconds = nowMs / 1000L
            val authCode = SteamCrypto.generateAuthCode(sharedSecret, authSeconds)
            val response = postJson(
                "ITwoFactorService/FinalizeAddAuthenticator",
                accessToken,
                listOf(
                    "steamid" to steamId,
                    "activation_code" to activationCode,
                    "validate_sms_code" to "1",
                    "authenticator_code" to authCode,
                    "authenticator_time" to authSeconds.toString()
                )
            ) ?: return@withContext FinalizeActivationResult(
                false,
                message = "Steam 未返回激活结果，请稍后重试。"
            )
            val status = response.intValue("status")
            if (status == 89) {
                return@withContext FinalizeActivationResult(
                    false,
                    invalidActivationCode = true,
                    message = "激活码错误，请检查后重试。"
                )
            }
            if (!response.isNull("server_time")) {
                offsetMs = response.number("server_time") * 1000L - System.currentTimeMillis()
            }
            val success = response.optBoolean("success", false)
            val wantMore = response.optBoolean("want_more", false)
            if (success && !wantMore) {
                return@withContext FinalizeActivationResult(true)
            }
            lastResult = FinalizeActivationResult(
                false,
                message = if (success) {
                    "Steam 仍在同步验证器，请稍后重试。"
                } else {
                    "Steam 尚未完成验证器激活，请稍后重试。"
                }
            )
            offsetMs += 30_000L
            retries++
        }
        lastResult
    }

    suspend fun setAccountPhoneNumber(
        accessToken: String,
        phoneNumber: String,
        countryCode: String
    ): PhoneSetResult = withContext(Dispatchers.IO) {
        val request = ProtoWriter()
            .writeString(1, phoneNumber)
            .writeString(2, countryCode)
            .toByteArray()
        val fields = ProtoReader(
            callProto("IPhoneService", "SetAccountPhoneNumber", request, accessToken)
        ).readMap()
        PhoneSetResult(
            email = fields[1]?.asString().orEmpty(),
            phoneFormatted = fields[2]?.asString().orEmpty()
        )
    }

    suspend fun accountPhoneStatus(accessToken: String): Boolean? = withContext(Dispatchers.IO) {
        val response = postJson(
            "IPhoneService/AccountPhoneStatus",
            accessToken,
            emptyList(),
            requireResponse = false
        ) ?: return@withContext null
        if (!response.has("verified_phone")) return@withContext null
        response.optBoolean("verified_phone", false)
    }

    suspend fun isWaitingForEmailConfirmation(accessToken: String): EmailWaitResult =
        withContext(Dispatchers.IO) {
            val fields = ProtoReader(
                callProto(
                    "IPhoneService",
                    "IsAccountWaitingForEmailConfirmation",
                    ByteArray(0),
                    accessToken
                )
            ).readMap()
            EmailWaitResult(
                awaiting = fields[1]?.asBool() ?: false,
                secondsToWait = (fields[2]?.asInt() ?: 0L).toInt()
            )
        }

    suspend fun sendPhoneVerificationCode(accessToken: String) = withContext(Dispatchers.IO) {
        callProto(
            "IPhoneService",
            "SendPhoneVerificationCode",
            ByteArray(0),
            accessToken
        )
        Unit
    }

    suspend fun verifyAccountPhoneWithCode(accessToken: String, code: String) =
        withContext(Dispatchers.IO) {
            val request = ProtoWriter()
                .writeString(1, code)
                .toByteArray()
            callProto(
                "IPhoneService",
                "VerifyAccountPhoneWithCode",
                request,
                accessToken
            )
            Unit
        }

    suspend fun removeAuthenticatorViaChallengeStart(accessToken: String): Boolean =
        withContext(Dispatchers.IO) {
            callProto(
                "ITwoFactorService",
                "RemoveAuthenticatorViaChallengeStart",
                ByteArray(0),
                accessToken
            )
            // Steam 已接收请求并下发验证码时，响应里的 success 仍可能缺失或为默认值；
            // WinAuth 同样只以 HTTP/EResult 成功和响应非空作为受理依据。
            true
        }

    suspend fun removeAuthenticatorViaChallengeContinue(
        accessToken: String,
        code: String
    ): ReplacementGuardData? = withContext(Dispatchers.IO) {
        val request = ProtoWriter()
            .writeString(1, code)
            .writeBool(2, true)
            .writeVarint(3, 1L)
            .toByteArray()
        val bytes = callProto(
            "ITwoFactorService",
            "RemoveAuthenticatorViaChallengeContinue",
            request,
            accessToken
        )
        val fields = ProtoReader(bytes).readMap()
        if (!(fields[1]?.asBool() ?: false)) return@withContext null
        val tokenBytes = fields[2]?.bytes ?: return@withContext null
        val token = ProtoReader(tokenBytes).readMap()
        ReplacementGuardData(
            sharedSecret = token[1]?.bytes?.let(::base64) ?: "",
            serialNumber = token[2]?.let { unsigned(it.asFixed64()) } ?: "",
            revocationCode = token[3]?.asString().orEmpty(),
            uri = token[4]?.asString().orEmpty(),
            serverTime = token[5]?.asInt() ?: 0L,
            accountName = token[6]?.asString().orEmpty(),
            tokenGid = token[7]?.asString().orEmpty(),
            identitySecret = token[8]?.bytes?.let(::base64) ?: "",
            secret1 = token[9]?.bytes?.let(::base64) ?: "",
            status = token[10]?.asInt()?.toInt() ?: 0,
            guardScheme = token[11]?.asInt()?.toInt() ?: 2,
            steamId = token[12]?.let { unsigned(it.asFixed64()) } ?: ""
        )
    }
}

internal fun parseEnrollmentStatus(response: JSONObject): TwoFactorEnrollmentStatus? {
    val state = (response.opt("state") as? Number)?.toInt() ?: return null
    val authenticatorType = optionalInt(response, "authenticator_type")
    val guardScheme = optionalInt(response, "steamguard_scheme")
    return TwoFactorEnrollmentStatus(state, authenticatorType, guardScheme)
}

private fun optionalInt(obj: JSONObject, key: String): Int? {
    if (!obj.has(key) || obj.isNull(key)) return null
    return (obj.opt(key) as? Number)?.toInt()
}
