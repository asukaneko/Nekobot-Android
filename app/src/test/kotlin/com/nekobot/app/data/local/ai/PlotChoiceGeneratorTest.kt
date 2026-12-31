package com.nekobot.app.data.local.ai

import com.nekobot.app.data.local.db.LocalAiModelEntity
import com.nekobot.app.data.model.RoleplayScene
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlotChoiceGeneratorTest {
    private val model = LocalAiModelEntity(
        id = "demo", name = "demo", protocol = "openai_chat", apiKey = "",
        baseUrl = "https://example.com", model = "demo", createdAt = ""
    )
    private val requests = mutableListOf<String>()

    private fun generator(vararg responses: String) = PlotChoiceGenerator(
        LocalChatFailoverExecutor { messages ->
            requests += messages.last().getValue("content").toString()
            val content = responses.getOrNull(requests.lastIndex).orEmpty()
            FailoverExecution(LocalAiResult(content), model, emptyList())
        }
    )

    @Test
    fun choicesCanShareLevelAndUseCurrentSceneAndEndOfReply() = runBlocking {
        val reply = "前文".repeat(1000) + "门缝里有一封信。"
        val node = PlotNode(id = "node", conversationId = "demo", mood = "好奇",
            relationshipSnapshot = mapOf("trust" to 67, "target_id" to "not-for-prompt"))
        val result = generator("""[
            {"text":"我查看邮戳。","tag":"查邮戳","level":"normal","intent":"确认日期"},
            {"text":"我把信递给你。","tag":"递信","level":"normal"},
            {"text":"我敲了敲门。","tag":"敲门","level":"normal"},
            {"text":"我转身离开。"}
        ]""").generate(
            responseText = reply,
            recentHistory = listOf(mapOf("role" to "assistant", "content" to reply)),
            node = node,
            scene = RoleplayScene(mapOf("location" to "旧书店"), locked = setOf("location")),
            realTimeSync = true, style = "轻声细语", outline = "找到寄件人"
        )
        val prompt = requests.single()
        listOf("门缝里有一封信。", "好奇", "67", "旧书店", "不得改变：location", "同步现实时间", "轻声细语", "找到寄件人")
            .forEach { assertTrue(prompt.contains(it)) }
        assertFalse(prompt.contains("not-for-prompt"))
        assertEquals(prompt.indexOf("门缝"), prompt.lastIndexOf("门缝"))
        assertEquals(listOf("查邮戳", "递信", "敲门"), result.map { it.tag })
        assertTrue(result.all { it.level == "normal" && it.nodeId == node.id })
        assertEquals(3, result.map { it.id }.distinct().size)
        val graph = PlotGraphManager().apply { addNode(node); result.forEach(::addChoice) }
        val restored = PlotGraphManager().apply { fromJson(graph.toJson()) }
        assertEquals(result, restored.getLatestChoices("demo"))
        assertEquals("", PlotChoice.fromDict(mapOf("text" to "旧选项")).tag)
    }

    @Test
    fun generatePassesSessionIdToSessionAwareExecutor() = runBlocking {
        val seenSessionIds = mutableListOf<String?>()
        val executor = object : LocalChatFailoverExecutor {
            override suspend fun execute(messages: List<Map<String, Any>>): FailoverExecution<LocalAiResult> =
                throw AssertionError("should use executeForSession")
            override suspend fun executeForSession(
                sessionId: String?,
                messages: List<Map<String, Any>>
            ): FailoverExecution<LocalAiResult> {
                seenSessionIds += sessionId
                return FailoverExecution(
                    LocalAiResult(
                        """[{"text":"推门进去","tag":"进门","level":"normal","intent":"查看"},{"text":"出声询问","tag":"询问","level":"normal","intent":"确认"},{"text":"在门外等待","tag":"等待","level":"normal","intent":"观望"}]"""
                    ),
                    model,
                    listOf("demo")
                )
            }
        }
        PlotChoiceGenerator(executor).generate(responseText = "门后传来声音。", sessionId = "session-demo")
        assertEquals(listOf("session-demo"), seenSessionIds)
    }

    @Test
    fun refreshFiltersPreviousAndRepeatedMessagesAndOnlyRepairsMissingChoices() = runBlocking {
        val choices = generator(
            """{"choices":[null,{"text":" "},{"text":true},{"text":"开门！"},{"text":"我已读过"},
                {"text":"我核对日期。","tag":"核对","level":"important"},
                {"text":" 我 核对日期！ "},{"text":"我拆开信。","tag":"拆信","level":"invalid"}]}""",
            """```json
                [{"text":"我核对日期。"},{"text":"我把信放回原处。","tag":"归还","level":"turning_point"}]
            ```"""
        ).generate(
            responseText = "桌上有一封信。",
            previousTexts = listOf("开门。"),
            recentHistory = listOf(mapOf("role" to "user", "content" to "我已读过。"))
        )
        assertEquals(2, requests.size)
        assertTrue(requests.first().contains("开门。"))
        assertTrue(requests.last().contains("只补充 1 项"))
        assertEquals(listOf("核对", "拆信", "归还"), choices.map { it.tag })
        assertEquals(listOf("important", "normal", "turning_point"), choices.map { it.level })
    }

    @Test
    fun failureKeepsPartialResultsAndRefreshCanReplaceAllFallbacks() = runBlocking {
        val first = generator().generate("")
        val second = generator("invalid", "[]", """[{"text":"我看看信封。"}]""").generate(
            responseText = "信封落地。",
            previousTexts = first.map { it.text }
        )
        assertEquals(3, requests.size)
        assertEquals("我看看信封。", second.first().text)
        assertEquals(6, (first + second).map { it.text }.distinct().size)
        assertTrue((first + second).all { it.level == "normal" && it.text.isNotBlank() })
    }

    @Test(expected = CancellationException::class)
    fun cancellationDoesNotGenerateFallbacks() {
        runBlocking {
            PlotChoiceGenerator(LocalChatFailoverExecutor { throw CancellationException() }).generate("场景")
        }
    }
}
