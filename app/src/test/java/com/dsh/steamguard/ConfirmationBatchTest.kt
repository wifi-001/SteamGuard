package com.dsh.steamguard

import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ConfirmationBatchTest {
    private fun item(id: Int) = Confirmation("$id", 3, "测试", emptyList(), "", "n$id", 0)
    private fun reply(code: Int, body: String, result: String? = null) =
        RawResponse(code, body.toByteArray(), result, null)

    @Test
    fun requireExplicitResultAndRejectContradictorySuccess() {
        for (ok in listOf(true, false)) {
            val response = reply(200, """{"success":$ok}""")
            assertEquals(ok, parseConfirmationResponse(response).getBoolean("success"))
        }
        assertThrows(IllegalStateException::class.java) {
            parseConfirmationResponse(reply(200, """{"success":true}""", "2"))
        }
        assertThrows(IllegalStateException::class.java) {
            parseConfirmationResponse(reply(200, """{"success":"false"}"""))
        }
    }

    @Test
    fun singleAndMultipleUsePairedArrayFields() {
        val accept = ConfirmationAction.ACCEPT
        val reject = ConfirmationAction.REJECT
        assertEquals("accept", accept.tag)
        assertEquals("reject", reject.tag)
        assertEquals(
            listOf("op" to "allow", "cid[]" to "1", "ck[]" to "n1"),
            accept.fields(listOf(item(1)))
        )
        assertEquals(
            listOf("op" to "cancel", "cid[]" to "2", "ck[]" to "n2", "cid[]" to "3", "ck[]" to "n3"),
            reject.fields(listOf(item(2), item(3)))
        )
    }

    @Test
    fun noTotalLimitAndEachBatchGetsCurrentTime() = runBlocking {
        val targets = (1..(CONFIRM_BATCH_SIZE * 20 + 1)).map(::item)
        var time = 100L
        val calls = mutableListOf<Pair<Int, Long>>()
        val result = processConfirmations(targets, false, { ++time }, { batch, action, timestamp ->
            assertEquals(ConfirmationAction.REJECT, action)
            calls.add(batch.size to timestamp)
            true
        }, { error("成功后不应复查") }, {})
        assertEquals((101L..120L).map { CONFIRM_BATCH_SIZE to it } + (1 to 121L), calls)
        assertEquals(targets.map { it.id }, result.succeeded.toList())
        assertTrue(result.unknown.isEmpty())
        assertNull(result.error)
    }

    @Test
    fun onlyRetrySamePendingTargetsOnceNeverCountDisappearanceOrSubstitution() = runBlocking {
        val targets = (1..4).map(::item)
        val pending = listOf(item(1), item(3).copy(nonce = "更换"), item(4).copy(type = 2), item(5))
        val calls = mutableListOf<List<Confirmation>>()
        var time = 0L
        val result = processConfirmations(targets, true, { ++time }, { items, action, timestamp ->
            assertEquals(ConfirmationAction.ACCEPT, action)
            calls.add(items)
            assertEquals(if (calls.size == 1) 1L else 3L, timestamp)
            calls.size == 2
        }, { timestamp -> assertEquals(2L, timestamp); pending }, {})
        assertEquals(listOf(targets, listOf(item(1))), calls)
        assertEquals(setOf("1"), result.succeeded)
        assertEquals(setOf("2", "3", "4"), result.changed)
        assertTrue(result.unknown.isEmpty())
        assertTrue(result.failed.isEmpty())
        assertEquals(pending, result.latest)
    }

    @Test
    fun failedRetryDoesNotLoopOrSendItemsMissingFromLaterChunks() = runBlocking {
        val targets = (1..CONFIRM_BATCH_SIZE + 1).map(::item)
        var posts = 0
        var reads = 0
        val result = processConfirmations(targets, true, { 1L }, { _, _, _ -> ++posts; false },
            { ++reads; listOf(item(2)) }, {})
        assertEquals(2, posts)
        assertEquals(1, reads)
        assertTrue(result.succeeded.isEmpty())
        assertTrue(result.unknown.isEmpty())
        assertEquals(setOf("2"), result.failed)
        assertEquals(CONFIRM_BATCH_SIZE - 1, result.changed.size)
        assertEquals("已确认 49 项，1 项提交失败，1 项未提交", result.summary(true, targets.size))
    }

    @Test
    fun failedVerificationNeverReplaysOriginalBatch() = runBlocking {
        for (pending in listOf(null, listOf(item(1), item(1)))) {
            var posts = 0
            val result = processConfirmations(listOf(item(1)), true, { 1L }, { _, _, _ -> ++posts; false },
                { pending ?: throw IOException() }, {})
            assertEquals(1, posts)
            assertTrue(result.succeeded.isEmpty())
            assertEquals(setOf("1"), result.failed)
            assertTrue(result.unknown.isEmpty())
            assertNull(result.latest)
        }
    }

    @Test
    fun rateLimitSessionExpiryAndAmbiguousResponsesStopButKeepCompletedBatches() = runBlocking {
        val targets = (1..(CONFIRM_BATCH_SIZE * 3)).map(::item)
        val responses = listOf(
            reply(429, ""), reply(200, """{"success":false,"eresult":84}"""),
            reply(200, """{"success":false,"message":"操作过于频繁"}"""),
            reply(200, "", "84"), reply(403, ""), reply(200, """{"needauth":true}"""),
            reply(200, "{}"), reply(503, """{"success":false}"""), null
        )
        for ((index, response) in responses.withIndex()) {
            var posts = 0
            val result = processConfirmations(targets, true, { 1L }, { _, _, _ ->
                if (++posts == 1) true
                else parseConfirmationResponse(response ?: throw IOException()).getBoolean("success")
            }, { error("未知结果不能自动重放") }, {})
            assertEquals(2, posts)
            assertEquals(targets.take(CONFIRM_BATCH_SIZE).map { it.id }.toSet(), result.succeeded)
            assertEquals(if (index < 6) 0 else CONFIRM_BATCH_SIZE, result.unknown.size)
            assertEquals(if (index < 6) CONFIRM_BATCH_SIZE else 0, result.failed.size)
            assertTrue(result.summary(true, targets.size).contains("50 项未提交"))
            when (index) {
                in 0..3 -> assertEquals(84, (result.error as SteamApi.SteamApiException).eresult)
                4, 5 -> assertTrue(result.error is SteamApi.SessionExpiredException)
                6, 7 -> assertTrue(result.error is IllegalStateException)
                else -> assertTrue(result.error is IOException)
            }
        }
    }

    @Test
    fun timeoutDuringRetryIsNotAlsoReportedAsRejected() = runBlocking {
        var calls = 0
        val items = listOf(item(1), item(2))
        val result = processConfirmations(items, true, { 1L }, { _, _, _ ->
            if (++calls == 2) throw java.net.SocketTimeoutException()
            false
        }, { listOf(item(1)) }, {})
        assertEquals(2, calls)
        assertEquals(setOf("1"), result.unknown)
        assertEquals(setOf("2"), result.changed)
        assertTrue(result.failed.isEmpty())
        assertEquals("已确认 2 项", result.summary(true, 2))
    }

    @Test
    fun localFailureBeforeSubmissionIsNotAnUncertainReceipt() = runBlocking {
        val result = processConfirmations(listOf(item(1)), false, { error("无法取时") },
            { _, _, _ -> error("不应发送") }, { error("不应复查") }, {})
        assertEquals("无法取时", result.error?.message)
        assertEquals("1 项未提交", result.summary(false, 1))
    }

    @Test
    fun explicitFailureAfterRetryIsReportedOnce() = runBlocking {
        val items = listOf(item(1))
        var posts = 0
        val result = processConfirmations(items, false, { 1L }, { _, _, _ -> ++posts; false }, { items }, {})
        assertEquals(2, posts)
        assertEquals("1 项提交失败", result.summary(false, 1))
    }

    @Test
    fun cancelledTaskAndInvalidInputNeverFallBackToSending() {
        assertThrows(CancellationException::class.java) {
            runBlocking {
                processConfirmations(listOf(item(1)), true, { throw CancellationException() },
                    { _, _, _ -> error("不应提交") }, { error("不应复查") }, {})
            }
        }
        assertThrows(IllegalStateException::class.java) { validateConfirmations(listOf(item(1).copy(nonce = ""))) }
        assertThrows(IllegalStateException::class.java) { validateConfirmations(listOf(item(1), item(1))) }
    }
}
