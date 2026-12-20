package app.lianxu.independent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * 最终回复的上下文装配：干净的整理要点、现役未总结对话、容量不够时自动裁剪，
 * 以及三条 wire 上的角色顺序。
 */
class ResearchReplyContextTest {
    @Test fun foldedSpeechAndParagraphsDoNotRepeatFactsOrSpeakMarkdown() {
        val request = TextChatRequest(listOf(WireMessage("system","设定")), outputLimit=8192)
        val offer = ResearchDelivery.Offer(request,null,VoiceTarget("local","voice",1))
        fun deliver(prefix: String, segments: String): ResearchOutput {
            val call = ChatToolCall("v",OrderedChatReply.TOOL_NAME,"""{"segments":[$segments]}""")
            return requireNotNull(ResearchDelivery.compose(offer,TextChatResult.Success(prefix,listOf(call))))
        }
        val facts = "旺季门票 **60 元**。\n\n周一闭馆。"
        val speech = deliver(facts, """{"type":"voice","text":"旺季门票 **60 元**。\n\n周一闭馆。"}""")
        assertEquals(listOf(ReplyPart("旺季门票 60 元。 周一闭馆。",true)),speech.parts)
        val text = deliver("提前预约。\n\n"+facts,
            """{"type":"text","text":"旺季门票 **60 元**。\n\n周一闭馆。"},{"type":"voice","text":"记住**时间**。"}""")
        assertEquals("提前预约。\n\n旺季门票 60 元。\n\n周一闭馆。\n\n记住时间。",text.body)
        assertEquals(text.parts,OrderedChatReply.decode(text.body, OrderedChatReply.encode(requireNotNull(text.parts))))
        val code = deliver("", """{"type":"text","text":"`**代码**`"}""")
        assertEquals("`**代码**`",code.body)
    }

    @Test fun preserveSeparateFactsAndDeduplicateOnlyEqualVoiceBubbles() {
        val req = TextChatRequest(listOf(WireMessage("system","设定")),outputLimit=8192)
        val offer = ResearchDelivery.Offer(req,null,VoiceTarget("local","voice",1))
        val say = ChatToolCall("v",OrderedChatReply.TOOL_NAME,"""{"text":"九点闭馆。"}""")
        fun compose(text:String,vararg calls: ChatToolCall) =
            ResearchDelivery.compose(offer,TextChatResult.Success(text,calls.toList()))
        val facts = "甲".repeat(1999) + "🌱" + "乙".repeat(299)
        assertEquals(facts,compose(facts)?.body)
        val mixed = requireNotNull(compose(facts,say))
        assertEquals(facts+"\n\n九点闭馆。", mixed.body)
        assertEquals(listOf(ReplyPart(facts,false),ReplyPart("九点闭馆。",true)),mixed.parts)
        assertEquals(mixed,compose(facts+"\n\n九点闭馆。",say))
        assertEquals("九点闭馆。",compose("九点闭馆。",say)?.body)
        assertEquals("周六九点闭馆。\n\n九点闭馆。",compose("周六九点闭馆。",say)?.body)
        assertEquals(16000,compose("甲".repeat(16000))?.body?.length)
        assertEquals(null,compose("甲".repeat(16001)))
        assertEquals(null,compose("甲".repeat(16000),say))
    }

    private val friend = Friend("role", "姜晚星", bio = "住在海边的插画师", prompt = "")
    private val evidence = listOf(
        ResearchEvidence("河边书店 · 营业时间", "https://example.invalid/bookshop", "搜索结果：周六营业到九点，周日到八点。"),
        ResearchEvidence("路线", "https://example.invalid/route", "地铁二号线到河边站。"),
    )

    private fun message(id: Long, text: String, mine: Boolean) = Message(id, friend.id, text, mine, id * 1000L)

    private fun history(rounds: Int) = (1..rounds).flatMap { round ->
        listOf(message(round * 2L - 1, "问$round", true), message(round * 2L, "答$round", false))
    }

    @Test fun distillationKeepsThreeToFiveCleanFactsWithoutLinksOrCommands() {
        val review = "### 整理\n- 河边书店周六营业到21:00：https://example.invalid/bookshop\n" +
            "1. 周日照常20:00关门\n2. 二楼有旧书区\n追查：周末有没有读书会"
        val points = ResearchPoints.distill(review, evidence)
        assertTrue("points=$points", points.size in 3..5)
        assertFalse(points.any { "http" in it })
        assertFalse(points.any { "追查" in it })
        assertFalse(points.any { it.startsWith("#") })
        assertTrue(points.any { "21:00" in it })
        assertTrue(points.any { "20:00" in it })
    }

    @Test fun emptyReviewFallsBackToTrimmedExcerptsInsteadOfTheRawPile() {
        val points = ResearchPoints.distill("读原文：https://example.invalid/bookshop", evidence)
        assertEquals(2, points.size)
        assertTrue(points.first().startsWith("河边书店 · 营业时间：周六营业到九点"))
        assertFalse(points.any { "http" in it })
        assertTrue(points.none { it.length > ResearchPoints.LINE_LIMIT })
    }

    @Test fun anUnexecutedSearchPlanNeverReplacesTheAvailableFacts() {
        val review = "补搜 Natural History Museum 官网开放时间与最后入场：site:nhm.ac.uk opening times\n- 补搜：展厅例外"
        val points = ResearchPoints.distill(review, evidence)
        assertEquals(ResearchPoints.distill("", evidence), points)
        assertTrue(points.any { "周六营业到九点" in it })
    }

    @Test fun freshPageAfterReviewIsAppendedOnce() {
        val review = "搜索结果提到原文里有楼层，点开确认。"
        val page = ResearchEvidence("书展地点公告", "https://example.invalid/floor", "网页正文：核对码青铜松果，展览在二层阅览室。")
        val points = ResearchPoints.distill(review, evidence, listOf(page))
        assertEquals(2, points.size)
        assertTrue(points.any { "核对码青铜松果" in it })
        assertEquals(2, ResearchPoints.distill(review, evidence, listOf(page, page)).size)
    }

    @Test fun backgroundBlockIsPositiveAndCarriesNoWorkOrderShell() {
        val block = ResearchReply.pointsBlock(listOf("周六营业到九点"))
        for (shell in listOf("[research.reply]", "[research.unavailable]", "[research.review]", "用户原问题：", "查询结果：")) {
            assertFalse("block should not contain '$shell'", shell in block)
        }
        for (negative in listOf("不要说", "不要提", "别像", "不要念", "不要背", "不像客服")) {
            assertFalse("block should stay positive, found '$negative'", negative in block)
        }
        assertTrue(ResearchReply.POINTS in block)
        assertTrue("周六营业到九点" in block)
        assertTrue(ResearchReply.MISS in ResearchReply.missBlock(null))
        assertTrue(ResearchReply.EMPTY in ResearchReply.emptyBlock("这个网页需要动态加载。"))
    }

    private fun ready(request: TextChatRequest, size: Int, refs: List<PromptReference>) =
        PromptBuild.Ready(request, size, false, refs)

    private fun requestFor(history: List<Message>) = TextChatRequest(
        listOf(WireMessage("system", "[角色定义]")) +
            history.map { WireMessage(if (it.mine) "user" else "assistant", it.text) } +
            listOf(WireMessage("user", "最后一问"), WireMessage("system", "[当前时间]")),
        2048,
    )

    @Test fun fitsWithTheWholeUnsummarizedWindowWhenThereIsRoom() {
        val messages = history(10)
        val request = ResearchReply.fit(
            PhysicsBlock, "最后一问", messages, emptyList(), capacity = 8192, outputLimit = 2048,
        ) { recent, refs -> ready(requestFor(recent), recent.size * 200, refs) }
        assertEquals(24, request.messages.size)
        assertEquals(PhysicsBlock, request.messages[1].content)
        assertEquals("问1", request.messages[2].content)
        val userAt = request.messages.indexOfLast { it.role == "user" }
        assertEquals("答10", request.messages[userAt - 1].content)
        assertEquals("最后一问", request.messages[userAt].content)
    }

    @Test fun overflowTrimsOldestRoundsAndKeepsTheNewestAndThePoints() {
        val messages = history(20)
        val request = ResearchReply.fit(
            PhysicsBlock, "最后一问", messages, emptyList(), capacity = 8192, outputLimit = 2048,
        ) { recent, refs -> ready(requestFor(recent), recent.size * 200, refs) }
        val texts = request.messages.map { it.content }
        assertTrue("size=${request.messages.size}", request.messages.size in 4..42)
        assertTrue("问20" in texts && "答20" in texts)
        assertFalse("问1" in texts)
        assertEquals(PhysicsBlock, request.messages[1].content)
        val userAt = request.messages.indexOfLast { it.role == "user" }
        assertEquals("答20", request.messages[userAt - 1].content)
        assertEquals("最后一问", request.messages[userAt].content)
    }

    @Test fun blockedBuildIsTrimmedInsteadOfFailingTheReply() {
        val messages = history(12)
        val request = ResearchReply.fit(
            PhysicsBlock, "最后一问", messages, emptyList(), capacity = 8192, outputLimit = 2048,
        ) { recent, refs ->
            if (recent.size > 6) PromptBuild.Blocked(ChatFailure.CONTEXT_NEEDS_MEMORY)
            else ready(requestFor(recent), recent.size * 100, refs)
        }
        assertTrue("size=${request.messages.size}", request.messages.size <= 10)
        assertEquals("最后一问", request.messages.last { it.role == "user" }.content)
        assertTrue(PhysicsBlock in request.messages.map { it.content })
    }

    @Test fun optionalMemoriesAreGivenUpAfterTheHistoryIsGone() {
        val mandatory = PromptReference("核心记忆 1@1", "她住海边。", mandatory = true)
        val optional = listOf(
            PromptReference("关键词记忆 2@1", "她爱喝冰美式。"),
            PromptReference("关键词记忆 3@1", "她周四有课。"),
        )
        val seen = mutableListOf<Int>()
        val request = ResearchReply.fit(
            PhysicsBlock, "最后一问", listOf(message(1, "问", true)), listOf(mandatory) + optional,
            capacity = 8192, outputLimit = 2048,
        ) { _, refs -> seen += refs.count { !it.mandatory }; ready(requestFor(listOf(message(1, "问", true))), 9000, refs) }
        assertEquals(0, seen.last())
        assertTrue(request.messages.isNotEmpty())
    }

    @Test fun finalReplyKeepsAUserTurnLastOnEveryWire() {
        val request = ResearchReply.fit(
            PhysicsBlock, "最后一问", history(4), emptyList(), capacity = 8192, outputLimit = 2048,
        ) { recent, refs -> ready(requestFor(recent), recent.size * 100, refs) }
        val openAi = ModelConfig("chat", "聊天模型", "custom", "https://example.invalid/v1", "model")
        val anthropic = openAi.copy(id = "claude", providerId = "custom-anthropic")
        val responses = openAi.copy(id = "responses", providerId = "custom-responses")

        val chat = ChatWire.body(openAi, request, false).getJSONArray("messages")
        val chatRoles = (0 until chat.length()).map { chat.getJSONObject(it).getString("role") }
        assertFalse(chatRoles.last() == "assistant")
        assertEquals("system", chatRoles.last())
        assertEquals("最后一问", chat.getJSONObject(chat.length() - 2).getString("content"))
        assertEquals(PhysicsBlock, chat.getJSONObject(1).getString("content"))

        val messages = ChatWire.body(anthropic, request, false).getJSONArray("messages")
        assertEquals("user", messages.getJSONObject(messages.length() - 1).getString("role"))
        assertTrue(ResearchReply.POINTS in ChatWire.body(anthropic, request, false).toString())

        val input = ChatWire.body(responses, request, false).getJSONArray("input")
        assertEquals("user", input.getJSONObject(input.length() - 1).getString("role"))
        assertTrue(ResearchReply.POINTS in ChatWire.body(responses, request, false).toString())
    }

    private val openAi = ModelConfig("chat", "聊天模型", "custom", "https://example.invalid/v1", "model")
    private val anthropic = openAi.copy(id = "claude", providerId = "custom-anthropic")
    private val responses = openAi.copy(id = "responses", providerId = "custom-responses")

    @Test fun rawHistoryMediaWouldBeRejectedSoTheAssemblyStripsIt() {
        val photo = ChatImageRef(friend.id, 1L, "/tmp/photo.jpg", "image/jpeg", "hash-one", 640, 480)
        val video = ChatImageRef(friend.id, 3L, "/tmp/clip.mp4", "video/mp4", "hash-two", 0, 0)
        val raw = TextChatRequest(listOf(WireMessage("user", "", imageRefs = listOf(photo))), 2048)
        for (config in listOf(openAi, anthropic, responses)) {
            try {
                ChatWire.body(config, raw, false)
                fail("未清理的图片引用应当被 ${config.providerId} 拒收")
            } catch (_: IllegalArgumentException) {
            }
        }

        val history = listOf(
            message(1, "", true).copy(image = photo),
            message(2, "看到了吗", false),
            message(3, "", true).copy(image = video),
            message(4, "好看", false),
        )
        val stripped = ResearchReply.stripMedia(history)
        assertEquals("[之前发过一张图片]", stripped[0].text)
        assertEquals("[之前发过一段视频]", stripped[2].text)
        assertEquals("看到了吗", stripped[1].text)
        assertTrue(stripped.all { it.image == null })

        val request = ResearchReply.fit(PhysicsBlock, "最后一问", stripped, emptyList(), 16384, 2048) { recent, refs ->
            PromptBuild.Ready(
                TextChatRequest(
                    listOf(WireMessage("system", "人设")) +
                        recent.map { WireMessage(if (it.mine) "user" else "assistant", it.text, imageRefs = listOfNotNull(it.image)) } +
                        listOf(WireMessage("user", "最后一问")),
                    2048,
                ),
                200, false, refs,
            )
        }
        assertTrue(request.messages.all { it.imageRefs.isEmpty() })
        for (config in listOf(openAi, anthropic, responses)) ChatWire.body(config, request, false)
    }

    @Test fun overBudgetReadyRequestIsTruncatedInsteadOfPassedThrough() {
        val hugeInput = "河边书店几点关门？" + "问".repeat(1500)
        val block = ResearchReply.pointsBlock(listOf("周六营业到九点", "周日到八点"))
        val request = ResearchReply.fit(block, hugeInput, history(3), emptyList(), capacity = 4096, outputLimit = 2048) { _, refs ->
            PromptBuild.Ready(
                TextChatRequest(
                    listOf(
                        WireMessage("system", "[角色定义]你就是姜晚星。"),
                        WireMessage("user", hugeInput),
                        WireMessage("system", "[当前时间] 晚上八点", turnContext = true),
                    ),
                    2048,
                ),
                9_000, false, refs,
            )
        }
        val limit = AdaptiveContext.inputLimit(4096, 2048)
        val total = request.messages.sumOf { ConservativeTokens.tokens(it.content) }
        assertTrue("total=$total limit=$limit", total <= limit)
        val text = request.messages.joinToString("\n") { it.content }
        assertTrue("姜晚星" in text)
        assertTrue("周六营业到九点" in text)
    }

    @Test fun blockedBuildStillKeepsTheRoleAndThePointsWithinBudget() {
        val prompts = RolePrompts(
            characterDefinition = "{{char}}是住在海边的独立插画师，跟{{user}}很熟。",
            expression = "口语自然松弛，常叫{{user}}。",
        )
        val persona = UserPersona(address = "小星")
        val hugeInput = "河边书店几点关门？" + "问".repeat(1500)
        val block = ResearchReply.pointsBlock(listOf("周六营业到九点", "周日到八点"))
        val request = ResearchReply.fit(
            block, hugeInput, history(2), emptyList(), capacity = 4096, outputLimit = 2048,
            fallbackPersona = CompanionPrompt.profile(friend, prompts, persona),
        ) { recent, refs ->
            CompanionPrompt.build(
                friend, prompts, recent, hugeInput, refs,
                capacity = 4096, outputLimit = 2048, persona = persona, currentMessageId = 1L,
            )
        }
        val limit = AdaptiveContext.inputLimit(4096, 2048)
        val total = request.messages.sumOf { ConservativeTokens.tokens(it.content) }
        assertTrue("total=$total limit=$limit", total <= limit)
        val text = request.messages.joinToString("\n") { it.content }
        assertTrue("姜晚星" in text)
        assertTrue("平时希望你叫对方：小星" in text)
        assertTrue("周六营业到九点" in text)
    }

    private companion object {
        const val PhysicsBlock = "[刚查到的公开资料]\n这是你刚才顺手帮对方查到的公开信息。"
    }
}
