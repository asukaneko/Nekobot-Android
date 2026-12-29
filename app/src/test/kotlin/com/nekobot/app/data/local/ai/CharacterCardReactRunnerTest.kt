package com.nekobot.app.data.local.ai

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CharacterCardReactRunnerTest {
    private val runner = CharacterCardReactRunner()

    @Test
    fun nativeToolCallLoopSearchesThenReturnsCardJson() = runBlocking {
        val executed = mutableListOf<Pair<String, Map<String, Any>>>()
        val toolFlags = mutableListOf<Boolean>()
        var secondTurnHasObservation = false

        val result = runner.run(
            description = "做一张演示作品里的剑士角色卡",
            languageName = "中文",
            baseSystemPrompt = "你是角色卡生成专家。",
            executeTool = { name, args ->
                executed.add(name to args)
                mapOf("success" to true, "content" to "官方设定：银发剑士")
            },
            generate = { messages, tools ->
                toolFlags.add(!tools.isNullOrEmpty())
                if (toolFlags.size == 1) {
                    CharacterCardReactReply(
                        content = "先搜索设定",
                        toolCalls = listOf(
                            mapOf("id" to "call_1", "name" to "search_web", "arguments" to mapOf("query" to "演示作品 剑士"))
                        )
                    )
                } else {
                    secondTurnHasObservation = messages.any { m ->
                        m["role"] == "tool" && m["tool_call_id"] == "call_1" &&
                            (m["content"] as String).contains("官方设定")
                    }
                    CharacterCardReactReply(content = "```json\n{\"name\":\"演示剑士\",\"personality\":\"冷静\"}\n```")
                }
            }
        )

        assertEquals(listOf("演示剑士"), listOf(result.get("name").asString))
        assertEquals(listOf(true, true), toolFlags)
        assertEquals(1, executed.size)
        assertEquals("search_web", executed.first().first)
        assertEquals("演示作品 剑士", executed.first().second["query"])
        assertTrue(secondTurnHasObservation)
        assertTrue(runner.toolDefinitions().all {
            @Suppress("UNCHECKED_CAST")
            val fn = it["function"] as Map<String, Any>
            fn["name"] in CharacterCardReactRunner.ALLOWED_TOOLS
        })
        assertEquals(2, runner.toolDefinitions().size)
    }

    @Test
    fun duplicateToolCallsReuseCachedObservation() = runBlocking {
        var toolRuns = 0
        var round = 0
        val result = runner.run(
            description = "重复查询测试",
            languageName = "中文",
            baseSystemPrompt = "base",
            executeTool = { _, _ ->
                toolRuns++
                mapOf("success" to true, "content" to "cached")
            },
            generate = { _, _ ->
                round++
                if (round <= 2) {
                    CharacterCardReactReply(
                        toolCalls = listOf(mapOf("id" to "c$round", "name" to "search_web", "arguments" to mapOf("query" to "同一关键词")))
                    )
                } else {
                    CharacterCardReactReply(content = "{\"name\":\"缓存测试\"}")
                }
            }
        )
        assertEquals("缓存测试", result.get("name").asString)
        assertEquals(1, toolRuns)
    }

    @Test
    fun maxToolRoundsForcesFinalCallWithoutTools() = runBlocking {
        var lastTools: List<Map<String, Any>>? = listOf(mapOf("x" to 1))
        var calls = 0
        val result = runner.run(
            description = "限制轮数",
            languageName = "中文",
            baseSystemPrompt = "base",
            maxToolRounds = 2,
            executeTool = { _, _ -> mapOf("success" to true, "content" to "info") },
            generate = { _, tools ->
                calls++
                lastTools = tools
                if (tools == null) {
                    CharacterCardReactReply(content = "{\"name\":\"收尾角色\"}")
                } else {
                    CharacterCardReactReply(
                        toolCalls = listOf(mapOf("id" to "call_$calls", "name" to "search_web", "arguments" to "{\"query\":\"q$calls\"}"))
                    )
                }
            }
        )
        assertEquals("收尾角色", result.get("name").asString)
        assertEquals(null, lastTools)
        assertEquals(3, calls)
    }

    @Test
    fun textReActActionIsExecutedAndForbiddenActionIsBlocked() = runBlocking {
        val executedNames = mutableListOf<String>()
        var sawObservation = false
        var round = 0
        val result = runner.run(
            description = "文本 ReAct",
            languageName = "中文",
            baseSystemPrompt = "base",
            executeTool = { name, args ->
                executedNames.add(name)
                mapOf("success" to true, "content" to "text observation")
            },
            generate = { messages, _ ->
                round++
                when (round) {
                    1 -> CharacterCardReactReply(
                        content = "Thought: 需要资料\nAction: search_web\nAction Input: {\"query\":\"星轨 剑士\"}"
                    )
                    2 -> {
                        sawObservation = messages.last()["content"].toString().contains("Observation:")
                        CharacterCardReactReply(
                            content = "Thought: 尝试执行命令\nAction: exec_command\nAction Input: {\"command\":\"ls\"}"
                        )
                    }
                    3 -> CharacterCardReactReply(content = "{\"name\":\"文本推理角色\"}")
                    else -> error("unexpected round $round")
                }
            }
        )
        assertEquals("文本推理角色", result.get("name").asString)
        assertTrue(sawObservation)
        assertEquals(listOf("search_web"), executedNames)
    }

    @Test
    fun toolFailureAndFetchProgressAreHandled() = runBlocking {
        val progress = mutableListOf<CharacterCardReactProgress>()
        var round = 0
        val result = runner.run(
            description = "读取网页测试",
            languageName = "中文",
            baseSystemPrompt = "base",
            executeTool = { _, _ -> throw IllegalStateException("network timeout") },
            generate = { _, _ ->
                round++
                if (round == 1) {
                    CharacterCardReactReply(
                        toolCalls = listOf(mapOf("id" to "f1", "name" to "web_fetch", "arguments" to mapOf("url" to "https://example.com/wiki/demo")))
                    )
                } else {
                    CharacterCardReactReply(content = "{\"name\":\"降级创作\"}")
                }
            },
            onProgress = { progress.add(it) }
        )
        assertNotNull(result.get("name"))
        assertTrue(progress.any { it.stage == CharacterCardReactProgress.Stage.FETCHING && it.detail == "https://example.com/wiki/demo" })
        assertTrue(progress.last().stage == CharacterCardReactProgress.Stage.WRITING)
    }
}
