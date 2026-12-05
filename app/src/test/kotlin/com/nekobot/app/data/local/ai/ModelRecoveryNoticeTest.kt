package com.nekobot.app.data.local.ai

import com.nekobot.app.data.local.db.LocalAiModelEntity
import com.nekobot.app.data.remote.RealtimeEvent
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 故障转移与 400 兼容重试都必须给聊天界面发一条 [RealtimeEvent.ModelRecovery]：
 * 界面据此弹 toast，避免静默换模型后用户以为仍是首选模型在回答。
 */
class ModelRecoveryNoticeTest {
    @Test
    fun switchingToBackupModelEmitsFailoverNotice() = runBlocking {
        var calls = 0
        val client = LocalAiClient(
            OkHttpClient.Builder()
                .addInterceptor(Interceptor { chain ->
                    calls += 1
                    if (calls == 1) {
                        Response.Builder()
                            .request(chain.request())
                            .protocol(Protocol.HTTP_1_1)
                            .code(500)
                            .message("Server Error")
                            .body("""{"error":"synthetic failure"}""".toResponseBody("application/json".toMediaType()))
                            .build()
                    } else {
                        sseResponse(chain, "synthetic backup answer")
                    }
                })
                .build()
        )

        val events = client.chatStreamWithFailover(
            listOf(chatModel("recovery-primary", "Primary Model"), chatModel("recovery-backup", "Backup Model")),
            listOf(mapOf("role" to "user", "content" to "synthetic request"))
        ).toList()

        val notice = events.filterIsInstance<RealtimeEvent.ModelRecovery>().single()
        assertEquals(RealtimeEvent.ModelRecovery.RecoveryKind.FAILOVER, notice.kind)
        assertEquals("Primary Model", notice.retriedModel)
        assertEquals("Backup Model", notice.activeModel)
    }

    @Test
    fun compatibilityRetryEmitsRetryNotice() = runBlocking {
        var calls = 0
        val client = LocalAiClient(
            OkHttpClient.Builder()
                .addInterceptor(Interceptor { chain ->
                    calls += 1
                    if (calls == 1) {
                        Response.Builder()
                            .request(chain.request())
                            .protocol(Protocol.HTTP_1_1)
                            .code(400)
                            .message("Bad Request")
                            .body(
                                """{"error":{"message":"Unsupported parameter: temperature"}}"""
                                    .toResponseBody("application/json".toMediaType())
                            )
                            .build()
                    } else {
                        sseResponse(chain, "synthetic retried answer")
                    }
                })
                .build()
        )

        val events = client.chatStream(
            chatModel("recovery-retry", "Retry Model"),
            listOf(mapOf("role" to "user", "content" to "synthetic request")),
            extra = mapOf("temperature" to 0.7, "max_tokens" to 512)
        ).toList()

        assertEquals(2, calls)
        val notice = events.filterIsInstance<RealtimeEvent.ModelRecovery>().single()
        assertEquals(RealtimeEvent.ModelRecovery.RecoveryKind.RETRY, notice.kind)
        assertEquals("Retry Model", notice.retriedModel)
        assertEquals("Retry Model", notice.activeModel)
    }

    @Test
    fun singleSuccessfulModelEmitsNoNotice() = runBlocking {
        val client = LocalAiClient(
            OkHttpClient.Builder()
                .addInterceptor(Interceptor { chain -> sseResponse(chain, "synthetic answer") })
                .build()
        )

        val events = client.chatStreamWithFailover(
            listOf(chatModel("recovery-single", "Single Model")),
            listOf(mapOf("role" to "user", "content" to "synthetic request"))
        ).toList()

        assertTrue(events.none { it is RealtimeEvent.ModelRecovery })
    }

    private fun sseResponse(chain: Interceptor.Chain, content: String): Response = Response.Builder()
        .request(chain.request())
        .protocol(Protocol.HTTP_1_1)
        .code(200)
        .message("OK")
        .body(
            buildString {
                appendLine("data: {\"choices\":[{\"delta\":{\"content\":\"$content\"}}]}")
                appendLine()
                appendLine("data: [DONE]")
            }.toResponseBody("text/event-stream".toMediaType())
        )
        .build()

    private fun chatModel(id: String, name: String) = LocalAiModelEntity(
        id = id,
        name = name,
        protocol = OpenAIChatProtocol.name,
        apiKey = "test-key",
        baseUrl = "https://api.example.com/v1",
        model = "custom-chat",
        createdAt = "2026-08-02T00:00:00Z"
    )
}
