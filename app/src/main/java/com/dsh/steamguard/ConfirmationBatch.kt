package com.dsh.steamguard

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import org.json.JSONObject

internal const val CONFIRM_BATCH_SIZE = 50

internal enum class ConfirmationAction(val tag: String, val op: String) {
    ACCEPT("accept", "allow"),
    REJECT("reject", "cancel");

    fun fields(items: List<Confirmation>) = buildList {
        add("op" to op)
        for (item in items) {
            add("cid[]" to item.id)
            add("ck[]" to item.nonce)
        }
    }
}

internal fun Confirmation.sameTarget(other: Confirmation?): Boolean =
    other != null && id == other.id && nonce == other.nonce && type == other.type

internal fun validateConfirmations(items: List<Confirmation>) {
    val ids = HashSet<String>()
    check(items.all { it.id.isNotBlank() && it.nonce.isNotBlank() && ids.add(it.id) }) {
        "确认列表不完整或含重复项，请刷新核对。"
    }
}

internal data class ConfirmationRun(
    val succeeded: Set<String>,
    val unknown: Set<String>,
    val changed: Set<String>,
    val failed: Set<String>,
    val latest: List<Confirmation>?,
    val error: Exception?
) {
    /** 明确成功、无明确回执以及复查时已消失/替换的项，统一按成功处理。 */
    val successful: Set<String> get() = succeeded + unknown + changed

    fun summary(accept: Boolean, total: Int): String = buildList {
        val ok = successful
        val outstanding = total - ok.size - failed.size
        if (ok.isNotEmpty()) add((if (accept) "已确认" else "已拒绝") + " ${ok.size} 项")
        if (failed.isNotEmpty()) add("${failed.size} 项提交失败")
        if (outstanding > 0) add("$outstanding 项未提交")
    }.joinToString("，")
}

/** 只有明确失败计失败；成功、无明确回执以及复查中已消失/替换的项均按成功处理。 */
internal suspend fun processConfirmations(
    targets: List<Confirmation>,
    accept: Boolean,
    now: () -> Long,
    submit: suspend (List<Confirmation>, ConfirmationAction, Long) -> Boolean,
    readPending: suspend (Long) -> List<Confirmation>,
    pause: suspend () -> Unit = { delay(500) },
    shouldStop: () -> Boolean = { false },
    onProgress: (Int) -> Unit = {}
): ConfirmationRun {
    validateConfirmations(targets)
    val action = if (accept) ConfirmationAction.ACCEPT else ConfirmationAction.REJECT
    val succeeded = linkedSetOf<String>()
    val unknown = linkedSetOf<String>()
    val changed = linkedSetOf<String>()
    val failed = linkedSetOf<String>()
    var latest: Map<String, Confirmation>? = null
    var sent = false
    fun successCount(): Int = succeeded.size + unknown.size + changed.size

    fun remaining(batch: List<Confirmation>): List<Confirmation> {
        val pending = latest ?: return batch
        var gained = false
        val result = batch.filter { item ->
            val matches = item.sameTarget(pending[item.id])
            // 只标记已提交且复查时消失或被替换的项。后续批次中跳过的项从未提交。
            if (!matches && failed.remove(item.id)) {
                changed.add(item.id)
                gained = true
            }
            matches
        }
        if (gained) onProgress(successCount())
        return result
    }

    suspend fun send(batch: List<Confirmation>): Boolean {
        if (sent) pause()
        if (shouldStop()) return false
        val time = now()
        sent = true
        val ok = try {
            submit(batch, action, time)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // 明确拒绝与没有可信回执分开统计；两者都停止，不自动重放。
            val rejected = e is SteamApi.SessionExpiredException || (e is SteamApi.SteamApiException && e.eresult == 84)
            batch.mapTo(if (rejected) failed else unknown) { it.id }
            if (!rejected) onProgress(successCount())
            throw e
        }
        if (ok) {
            batch.mapTo(succeeded) { it.id }
            onProgress(successCount())
        } else {
            batch.mapTo(failed) { it.id }
        }
        return ok
    }

    var error: Exception? = null
    try {
        for (chunk in targets.chunked(CONFIRM_BATCH_SIZE)) {
            if (shouldStop()) break
            val batch = remaining(chunk)
            if (batch.isEmpty() || send(batch)) continue

            // 仅明确失败才复查；后续批次也要排除已经消失或被替换的原选项。
            if (shouldStop()) break
            pause()
            if (shouldStop()) break
            val pending = readPending(now())
            validateConfirmations(pending)
            latest = pending.associateBy { it.id }
            val retry = remaining(batch)
            if (retry.isNotEmpty() && !shouldStop()) {
                // 首次明确失败仍要保留，直到真正发出补交请求。
                send(retry)
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        // 限频、会话失效、网络异常或核对失败：停止所有后续请求，保留前面成功的批次。
        error = e
    }
    failed.removeAll(succeeded)
    failed.removeAll(unknown)
    onProgress(successCount())
    return ConfirmationRun(succeeded, unknown, changed, failed, latest?.values?.toList(), error)
}

/** 读取列表和提交操作共用错误分类。无明确 success 字段的响应不允许触发补处理。 */
internal fun parseConfirmationResponse(response: RawResponse): JSONObject {
    val json = runCatching { JSONObject(response.body.toString(Charsets.UTF_8)) }.getOrNull()
    val code = response.code
    val message = json?.optString("message").orEmpty()
    val detail = listOf(message, json?.optString("detail"), response.xError).joinToString(" ")
    val results = listOfNotNull(response.xEresult?.toIntOrNull(), json?.optInt("eresult", 0))
    if (code == 429 || results.any { it == 84 || it == 25 || it == 29 } ||
        listOf("频繁", "过多", "too many", "rate limit", "too often", "too frequently")
            .any { detail.contains(it, ignoreCase = true) }
    ) {
        throw SteamApi.SteamApiException(84, "请求过于频繁，已停止，请稍后刷新核对。")
    }
    if (code == 401 || code == 403 || json?.optBoolean("needauth") == true ||
        json?.optBoolean("need_auth") == true || response.finalUrl.contains("/login/")
    ) {
        throw SteamApi.SessionExpiredException("登录已失效，请重新登录。")
    }
    check(code == 200 && json != null && json.opt("success") is Boolean) {
        "Steam 未返回明确结果（HTTP $code），请刷新核对。"
    }
    check(!json.getBoolean("success") || results.none { it > 1 }) { "Steam 返回结果不一致，请刷新核对。" }
    return json
}
