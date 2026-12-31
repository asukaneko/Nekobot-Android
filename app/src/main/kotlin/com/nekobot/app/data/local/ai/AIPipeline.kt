package com.nekobot.app.data.local.ai

import java.time.Instant
import java.util.UUID
import com.nekobot.app.R

/**
 * 统一 AI 处理管道，对应原仓库 nbot/core/ai_pipeline.py:AIPipeline。
 *
 * 所有频道的 AI 请求经过此管道处理，提供：
 * - 附件解析
 * - 知识库检索（RAG）
 * - 工具调用循环
 * - 流式输出
 * - 角色运行时编排（before_turn / after_turn）
 * - 进度报告
 * - 模型故障转移
 *
 * 7 个处理阶段：
 * 1. 附件解析
 * 2. 知识库检索
 * 3. 上下文准备（消息历史 + PromptStack 合成 + 角色运行时 before_turn）
 * 4. AI 响应（工具循环 / 直接补全 / 流式）
 * 5. 结果组装（角色运行时 after_turn + 自动记忆）
 * 6. (跳过) 剧情选项生成
 * 7. (跳过) 群聊旁白生成
 */
class AIPipeline {

    companion object {
        private const val TAG = "AIPipeline"

        /** 文本 MIME 类型集合 */
        private val TEXT_MIME_TYPES = setOf(
            "text/plain", "text/markdown", "text/csv", "text/html",
            "text/css", "text/javascript", "text/xml", "application/json",
            "application/xml", "application/javascript"
        )

        /** 文本扩展名集合 */
        private val TEXT_EXTENSIONS = setOf(
            ".txt", ".md", ".csv", ".json", ".xml", ".html", ".css", ".js",
            ".py", ".sh", ".java", ".go", ".rs", ".ts", ".yaml", ".yml",
            ".toml", ".ini", ".cfg", ".conf", ".log", ".sql", ".kt"
        )

        /** 文档 MIME 类型集合 */
        private val DOCUMENT_MIME_TYPES = setOf(
            "application/pdf", "application/msword",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        )
    }

    /**
     * 执行完整的 AI 处理管道。
     *
     * @param ctx 管道上下文（含 ChatRequest 和 adapter）
     * @param callbacks 频道回调实现
     * @param tools 可用工具定义列表（空列表表示不启用工具）
     * @param maxToolIterations 工具循环最大迭代次数
     * @param maxContextChars 上下文最大字符数
     * @return PipelineResult 可转为 ChatResponse
     */
    suspend fun process(
        ctx: PipelineContext,
        callbacks: PipelineCallbacks,
        tools: List<Map<String, Any>> = emptyList(),
        maxToolIterations: Int = 150,
        maxContextChars: Int = 100000,
        progressReporter: ProgressReporter? = null
    ): PipelineResult {
        val startTime = System.nanoTime()
        ctx.metadata["_pipeline_start_time"] = startTime
        // 工具循环的输入 token 预算：调用方传入的 maxContextChars 实际是模型配置的
        // token 上限（见 LocalRepository.chatWithPipeline），供循环内上下文裁剪使用。
        ctx.metadata["max_context_tokens"] = maxContextChars
        com.nekobot.app.data.local.LocalLogger.i(TAG, R.string.log_pipe_start, ctx.chatRequest.conversationId, ctx.chatRequest.content.length)

        // 顺带把「思考 / 调用工具」阶段登记到全局总线：首页模式卡据此展示运行状态。
        // 这里统一包装，避免在下方十几处 progress.onXxx 调用点分别埋点。
        val progress = ActivityTrackingReporter(
            delegate = progressReporter ?: callbacks.getProgressReporter(ctx),
            sessionId = ctx.chatRequest.conversationId
        )

        // Phase 1: 附件解析
        phaseAttachments(ctx, callbacks, progress)

        // Phase 2: 知识库检索
        phaseKnowledge(ctx, callbacks, progress)

        // Phase 3: 上下文准备
        phasePrepareContext(ctx, callbacks, tools, maxContextChars)

        // Phase 4: AI 响应
        phaseAiResponse(ctx, callbacks, tools, maxToolIterations, progress)

        // Phase 5: 结果组装
        val result = phaseAssembleResult(ctx, callbacks)

        // 计算耗时
        val durationMs = (System.nanoTime() - startTime) / 1_000_000.0
        val resultMeta = result.metadata.toMutableMap()
        resultMeta["duration_ms"] = durationMs
        if (!resultMeta.containsKey("ttft_ms")) resultMeta["ttft_ms"] = durationMs

        val modelInfo = resultMeta["model_name"]?.let { " | 模型=$it" } ?: ""
        val usageInfo = result.usage.takeIf { it.isNotEmpty() }?.let { " | usage=$it" } ?: ""
        com.nekobot.app.data.local.LocalLogger.i(TAG, R.string.log_pipe_done, "%.0f".format(durationMs), modelInfo, usageInfo, result.finalContent.length)

        return result.copy(metadata = resultMeta)
    }

    /**
     * 仅准备会话上下文与 PromptStack，不触发模型生成、工具调用或消息持久化。
     *
     * Live/Reatime 在收到首段音频前尚无可用的文本输入，但仍需要以普通聊天
     * 相同的角色状态、记忆、世界书和会话提示词启动连接。
     */
    suspend fun prepareContext(
        ctx: PipelineContext,
        callbacks: PipelineCallbacks,
        tools: List<Map<String, Any>> = emptyList(),
        maxContextChars: Int = 100000
    ) {
        phasePrepareContext(ctx, callbacks, tools, maxContextChars)
    }

    // ------------------------------------------------------------------
    // Phase 1: 附件解析
    // ------------------------------------------------------------------

    private fun phaseAttachments(
        ctx: PipelineContext,
        callbacks: PipelineCallbacks,
        progress: ProgressReporter
    ) {
        val attachments = ctx.chatRequest.attachments
        if (attachments.isEmpty()) return

        progress.onAttachmentStart(ctx, attachments.size)

        for (att in attachments) {
            val attType = (att["type"] as? String ?: "").lowercase()
            val attName = (att["name"] as? String) ?: (att["filename"] as? String) ?: ""
            val resolved = callbacks.resolveAttachmentData(ctx, att)

            when {
                attType.startsWith("image/") || looksLikeImage(att) ->
                    handleImageAttachment(ctx, progress, att, resolved)
                isTextType(attType, attName) ->
                    handleTextAttachment(ctx, progress, att, resolved)
                isDocumentType(attType, attName) ->
                    handleDocumentAttachment(ctx, progress, att, resolved)
            }
        }

        progress.onAttachmentsDone(ctx)
    }

    private fun handleImageAttachment(
        ctx: PipelineContext,
        progress: ProgressReporter,
        att: Map<String, Any>,
        resolved: Map<String, Any>?
    ) {
        val name = (att["name"] as? String) ?: (att["filename"] as? String) ?: "image"
        progress.onAttachmentItem(ctx, name, "image")

        val data = resolved?.get("data") as? String
        val path = resolved?.get("path") as? String
        val url = att["url"] as? String ?: att["path"] as? String

        when {
            !data.isNullOrEmpty() -> {
                ctx.imageUrls.add(data)
                ctx.imageNames.add(name)
                progress.onAttachmentItemDone(ctx, name, true)
            }
            !path.isNullOrEmpty() -> {
                ctx.imageUrls.add(path)
                ctx.imageNames.add(name)
                progress.onAttachmentItemDone(ctx, name, true)
            }
            !url.isNullOrEmpty() -> {
                ctx.imageUrls.add(url)
                ctx.imageNames.add(name)
                progress.onAttachmentItemDone(ctx, name, true)
            }
            else -> progress.onAttachmentItemDone(ctx, name, false, "无法解析图片")
        }
    }

    private fun handleTextAttachment(
        ctx: PipelineContext,
        progress: ProgressReporter,
        att: Map<String, Any>,
        resolved: Map<String, Any>?
    ) {
        val name = (att["name"] as? String) ?: (att["filename"] as? String) ?: "file"
        progress.onAttachmentItem(ctx, name, "file")

        val content = (resolved?.get("text_content") as? String) ?: (resolved?.get("data") as? String)
        if (!content.isNullOrEmpty()) {
            ctx.fileContents.add("【文件 $name 内容】:\n${content.take(10000)}")
            val preview = content.take(200).replace("\n", " ")
            progress.onAttachmentItemDone(ctx, name, true, preview)
        } else {
            progress.onAttachmentItemDone(ctx, name, false, "无法读取文件内容")
        }
    }

    private fun handleDocumentAttachment(
        ctx: PipelineContext,
        progress: ProgressReporter,
        att: Map<String, Any>,
        resolved: Map<String, Any>?
    ) {
        val name = (att["name"] as? String) ?: (att["filename"] as? String) ?: "document"
        progress.onAttachmentItem(ctx, name, "document")
        // 本地模式简化：仅记录文档名
        progress.onAttachmentItemDone(ctx, name, true, "文档已记录（未提取文本）")
    }

    // ------------------------------------------------------------------
    // Phase 2: 知识库检索
    // ------------------------------------------------------------------

    private fun phaseKnowledge(
        ctx: PipelineContext,
        callbacks: PipelineCallbacks,
        progress: ProgressReporter
    ) {
        progress.onKnowledgeStart(ctx)
        ctx.knowledgeText = callbacks.searchKnowledge(ctx, ctx.chatRequest.content)
        ctx.knowledgeRetrieved = ctx.knowledgeText.isNotEmpty()
        progress.onKnowledgeDone(ctx, ctx.knowledgeRetrieved)
    }

    // ------------------------------------------------------------------
    // Phase 3: 上下文准备
    // ------------------------------------------------------------------

    private suspend fun phasePrepareContext(
        ctx: PipelineContext,
        callbacks: PipelineCallbacks,
        tools: List<Map<String, Any>>,
        maxContextChars: Int
    ) {
        callbacks.prepareCharacterPromptSettings(ctx)
        // 加载消息历史
        val messagesRaw = callbacks.loadMessages(ctx)
        val isAgentHistory = ((ctx.metadata["session_mode"] ?: ctx.chatRequest.metadata["session_mode"]) as? String)
            .equals("agent", ignoreCase = true)
        // 普通聊天不回传旧思考；本轮工具循环追加的协议消息不经过此历史清理。
        var messagesForAi = messagesRaw.map { if (isAgentHistory) it.toMap() else withoutHistoricalReasoning(it) }

        // 追加当前用户消息（如果 loadMessages 未包含）
        val userContent = ctx.chatRequest.content
        val lastMsg = messagesForAi.lastOrNull()
        if (lastMsg == null || lastMsg["role"] != "user" || lastMsg["content"] != userContent) {
            messagesForAi = messagesForAi + mapOf("role" to "user", "content" to userContent)
        }

        // 注入附件内容到最后一条 user 消息
        if (ctx.fileContents.isNotEmpty()) {
            val enhancedContent = userContent + "\n\n" + ctx.fileContents.joinToString("\n\n")
            messagesForAi = messagesForAi.mapIndexed { idx, msg ->
                if (idx == messagesForAi.lastIndex && msg["role"] == "user") {
                    msg.toMutableMap().apply { put("content", enhancedContent) }
                } else msg
            }
        }

        // 图片视觉识别：调用 vision 模型获取描述，注入到用户消息
        val directImageInput = callbacks.supportsDirectImageInput(ctx)
        if (directImageInput) {
            // 用户消息里引用了表情包（[名称]）时，把表情原图一并附加，让模型真正看到表情画面
            val stickerImages = resolveUserStickerImages(userContent, ctx.imageUrls)
            if (stickerImages.isNotEmpty()) {
                ctx.imageUrls.addAll(stickerImages)
                com.nekobot.app.data.local.LocalLogger.i(TAG, R.string.log_pipe_sticker_original_attached, stickerImages.size)
            }
        }
        val sendImagesDirectly = ctx.imageUrls.isNotEmpty() && directImageInput
        if (sendImagesDirectly) {
            ctx.metadata["direct_image_input"] = true
            com.nekobot.app.data.local.LocalLogger.i(TAG, R.string.log_pipe_vision_direct_attach, ctx.imageUrls.size)
        } else if (ctx.imageUrls.isNotEmpty()) {
            val descriptions = try {
                callbacks.resolveImages(ctx, ctx.imageUrls.toList())
            } catch (e: Exception) {
                com.nekobot.app.data.local.LocalLogger.w(TAG, R.string.log_pipe_vision_error, e.message, throwable = e)
                emptyList()
            }
            if (descriptions.isNotEmpty()) {
                ctx.imageDescriptions.addAll(descriptions)
                val imageBlock = buildString {
                    descriptions.forEachIndexed { idx, desc ->
                        val name = ctx.imageNames.getOrNull(idx)
                        if (!name.isNullOrBlank()) {
                            append("【图片 $name】\n")
                        } else {
                            append("【图片${idx + 1}】\n")
                        }
                        append(desc)
                        if (idx < descriptions.lastIndex) append("\n\n")
                    }
                }
                messagesForAi = messagesForAi.mapIndexed { idx, msg ->
                    if (idx == messagesForAi.lastIndex && msg["role"] == "user") {
                        msg.toMutableMap().apply {
                            val existing = (this["content"] as? String).orEmpty()
                            put("content", existing + "\n\n" + imageBlock)
                        }
                    } else msg
                }
                com.nekobot.app.data.local.LocalLogger.i(TAG, R.string.log_pipe_vision_done, ctx.imageUrls.size, imageBlock.length)
            }
        }

        // 分离原有 system prompt 和历史消息
        val (basePrompt, historyMessages) = PromptStack.splitSystemPrompt(messagesForAi)

        // 知识库注入 → PromptStack
        if (ctx.knowledgeText.isNotEmpty()) {
            ctx.promptStack.add("knowledge.rag", ctx.knowledgeText, priority = PromptStack.Priority.KNOWLEDGE_RAG)
        }

        // 角色运行时 before_turn
        phaseCharacterRuntimeBeforeTurn(ctx, callbacks)

        if (ctx.metadata[META_FUSED_COMPANION] == true) {
            ctx.characterTurn?.let { turn ->
                val settings = CompanionPromptSettings(speakingPrompt = callbacks.getCompanionSpeakingPrompt(ctx).orEmpty())
                val speaking = settings.speakingForRequest(turn.profile.name,
                    (ctx.metadata["user_name"] ?: ctx.chatRequest.metadata["user_name"]) as? String)
                turn.promptStackItems = turn.promptStackItems.map { item ->
                    if (item.key == COMPANION_SPEAKING_STYLE_KEY) item.copy(content = speaking) else item
                }
            }
        }

        // 现实时间连续性 + 昼夜节律 + 离线剧情推进注入（对齐原仓库 _phase_real_time_prompt_fallback
        // 与 character/runtime._inject_real_time_context / _inject_circadian_state）
        // CharacterRuntime 未注入时由管线兜底注入，确保现实时间感知生效。
        if (ctx.metadata[META_FUSED_COMPANION] != true) phaseRealTimeAndCircadianInjection(ctx)

        // 继承完整角色能力的 Agent 会话：角色记忆与 Agent 全局长期记忆会同时注入，
        // 关于用户的事实往往重复，这里做一次去重。
        dedupeInheritedAgentMemory(ctx)

        // 使用角色运行时编译的提示词作为 basePrompt（包含角色卡 systemPrompt / 基本信息 / 性格 / 状态 / 关系 / 记忆 / 世界书）
        val characterBasePrompt = ctx.characterTurn?.promptText ?: ""

        // 应用会话级提示词栈禁用列表（对管线栈 knowledge.rag / custom:* 生效）
        @Suppress("UNCHECKED_CAST")
        val disabledKeys = (ctx.metadata["disabled_prompt_keys"] as? List<String>) ?: emptyList()
        if (disabledKeys.isNotEmpty()) {
            ctx.promptStack.disableKeys(disabledKeys)
        }

        // 注入用户自定义提示词（从会话数据中读取）
        @Suppress("UNCHECKED_CAST")
        val customPrompts = (ctx.metadata["custom_prompts"] as? List<Map<String, Any>>) ?: emptyList()
        if (customPrompts.isNotEmpty()) {
            val sorted = customPrompts.sortedBy { (it["order"] as? Number)?.toInt() ?: 0 }
            for (cp in sorted) {
                val content = ((cp["content"] as? String) ?: "").trim()
                if (content.isBlank()) continue
                val order = (cp["order"] as? Number)?.toInt() ?: 0
                val title = (cp["title"] as? String)?.trim() ?: ""
                val key = if (title.isNotEmpty()) "custom:$order:$title" else "custom:$order"
                ctx.promptStack.add(key, content, priority = 35, scope = "session")
            }
        }

        // 注入本会话用户人设/背景（来自 SessionDetailScreen 的 userPersona 字段）
        // 作为高优先级行为约束，让 AI 按此身份理解玩家（包括玩家姓名、偏好、处境等）
        // 注意：senderName 是 AI 扮演的角色名，不是玩家名；玩家身份由 userPersona 字段承载
        val userPersona = ctx.metadata["user_persona"] as? String ?: ""
        if (ctx.metadata[META_FUSED_COMPANION] != true && userPersona.isNotBlank()) {
            ctx.promptStack.add(
                "user.persona",
                "玩家人设／背景（据此理解玩家的身份、姓名、偏好与处境；称呼或提及玩家时，使用这份描述中给出的名字，不要使用“用户”等泛称）：\n$userPersona",
                priority = PromptStack.Priority.BEHAVIOR,
                scope = "session"
            )
        }

        // 每次重新准备都按当前条件重建，关闭开关或切到 NONE 不残留旧段落。
        ctx.promptStack.remove(CHARACTER_THINKING_STYLE_KEY)
        val sessionMode = (ctx.metadata["session_mode"] ?: ctx.chatRequest.metadata["session_mode"]) as? String
        val inheritsCharacter = (ctx.metadata[com.nekobot.app.data.local.META_INHERIT_CHARACTER]
            ?: ctx.chatRequest.metadata[com.nekobot.app.data.local.META_INHERIT_CHARACTER]) == true
        val hasCharacter = ctx.characterTurn != null ||
            !callbacks.getCharacterContext(ctx)?.characterId.isNullOrBlank()
        val isCharacterSession = isCharacterThinkingSession(
            hasCharacter = hasCharacter,
            sessionMode = sessionMode,
            inheritsCharacter = inheritsCharacter,
            fusedCompanion = ctx.metadata[META_FUSED_COMPANION] == true
        )
        val thinkingSettings = callbacks.getCharacterThinkingSettings(ctx)
        if (isCharacterSession && callbacks.getReasoningEffort(ctx) != com.nekobot.app.data.model.ReasoningEffort.NONE && thinkingSettings.enabled) {
            ctx.promptStack.add(
                CHARACTER_THINKING_STYLE_KEY,
                characterThinkingPrompt(thinkingSettings,
                    ctx.characterTurn?.profile?.name.orEmpty().ifBlank { (ctx.metadata["sender_name"] as? String).orEmpty() },
                    (ctx.metadata["user_name"] ?: ctx.chatRequest.metadata["user_name"]) as? String,
                    companionMode = ctx.metadata[META_FUSED_COMPANION] == true),
                priority = PromptStack.Priority.BEHAVIOR + 1,
                // 长久陪伴也放在顶部 system 中，工具循环及缓存重建均保留这项规则。
                scope = "session"
            )
        }

        // PromptStack 合成最终 system prompt
        // characterBasePrompt 已包含角色卡基础信息 + character.* 注入项；basePrompt
        // 还可能包含从历史加载的压缩摘要，必须一起保留，不能把它当成角色提示词的备用项。
        // 不能用 ctx.promptStack.render(characterBasePrompt)，因为 render 内部的 stripDynamicPromptSections
        // 会剥离 characterBasePrompt 中的 character.* 动态段，导致丢失角色运行时注入内容。
        // 直接拼接角色、历史 system 内容和管线栈，完全相同的基础段只保留一次。
        val pipelineExtraItems = ctx.promptStack.getItems()
            .filter { it.enabled && it.content.isNotBlank() }
            .sortedBy { it.priority }
        val fused = ctx.metadata[META_FUSED_COMPANION] == true
        val dynamicKeys = setOf("knowledge.rag", "agent.todos", "agent.goal", "agent.spec")
        val dynamicItems = if (fused) pipelineExtraItems.filter { it.key in dynamicKeys || it.scope == "turn" } else emptyList()
        val characterFixedItems = if (fused) ctx.characterTurn?.promptStackItems.orEmpty()
            .filter { it.key in characterOutputPromptKeys && it.key != CHARACTER_THINKING_STYLE_KEY && it.enabled } else emptyList()
        val baseParts = listOf(characterBasePrompt, basePrompt)
            .map { PromptStack.stripSection(it, CHARACTER_THINKING_STYLE_KEY) }
            .map(String::trim)
            .filter(String::isNotBlank)
            .distinct()
        val fixedItems = (pipelineExtraItems + characterFixedItems)
            .filterNot { it in dynamicItems || it.key == CHARACTER_THINKING_STYLE_KEY }
        val split = splitSystemItems(baseParts, fixedItems, fused)
        val stableSystem = split.stable
        val volatileSystem = split.volatile
        val composedSystem = split.composed
        ctx.metadata["composed_system_prompt"] = composedSystem
        ctx.metadata["composed_system_stable"] = stableSystem
        ctx.metadata["composed_system_volatile"] = volatileSystem

        // 合并提示词栈调试信息：管线栈 + 角色运行时栈（character.* 注入项）
        // 角色运行时在 beforeTurn 内部使用独立的 PromptStack 实例注册 character.* 注入，
        // 这里将其 items 合并到管线栈 debug 输出，供会话详情页展示完整栈。
        val pipelineDebug = ctx.promptStack.renderDebug().toMutableList()
        val characterItems = ctx.characterTurn?.promptStackItems ?: emptyList()
        val pipelineKeys = pipelineDebug.mapNotNull { it["key"] as? String }.toSet()
        for (item in characterItems) {
            if (item.key !in pipelineKeys) {
                pipelineDebug.add(mapOf(
                    "key" to item.key,
                    // 注入详情界面展示完整内容，不再截断（与 PromptStack.renderDebug 行为一致）
                    "content" to item.content,
                    "priority" to item.priority,
                    "role" to item.role,
                    "scope" to item.scope,
                    "enabled" to item.enabled
                ))
            }
        }
        ctx.metadata["prompt_stack_debug"] = pipelineDebug.sortedBy { (it["priority"] as? Int) ?: 100 }

        com.nekobot.app.data.local.LocalLogger.i(TAG, R.string.log_pipe_context_ready, composedSystem.length, pipelineDebug.size, historyMessages.size)

        // P1-2：世界书 at_depth 条目按「距对话末尾第 N 条」插入到 history 中，
        // 而不是像其他位置那样挤在 system 顶部。
        val depthInjectedHistory = injectWorldBookDepthEntries(
            history = historyMessages,
            injections = ctx.characterTurn?.worldBookDepthInjections.orEmpty()
        )

        messagesForAi = buildList {
            split.systemTexts.forEach { text -> add(mapOf("role" to "system", "content" to text)) }
            addAll(depthInjectedHistory)
        }
        val dynamic = (dynamicItems + if (fused) ctx.characterTurn?.promptStackItems.orEmpty()
            .filterNot { it.key in characterOutputPromptKeys } else emptyList())
            .filter { it.enabled && it.content.isNotBlank() }.joinToString("\n\n") { if (fused) it.content.trim() else "${it.key}: ${it.content}" }
        messagesForAi = callbacks.finalizeContext(ctx, messagesForAi, tools, dynamic)
        // 思考提示词不放顶部 system；发送时由 withCharacterThinkingRule 放到请求最末尾。
        if (fused) {
            val firstSystem = messagesForAi.indexOfFirst { it["role"] == "system" }
            messagesForAi = messagesForAi.mapIndexed { index, message ->
                if (index == firstSystem) markCompanionSystem(message,
                    (pipelineExtraItems + characterFixedItems).filterNot { it in dynamicItems || it.key == CHARACTER_THINKING_STYLE_KEY }) else message
            }
        }
        // system 拆成"稳定核 + 动态尾"后可能有多条；finalizeContext 也可能把几条改成同一段。
        // 这里去重后再拼，保证记录下来的就是模型实际看到的文本，且不会把同一段重复两次。
        ctx.metadata["composed_system_prompt"] = messagesForAi
            .filter { it["role"] == "system" }
            .mapNotNull { (it["content"] as? String)?.takeIf(String::isNotBlank) }
            .distinct()
            .joinToString("\n\n")

        // 裁剪上下文
        val prepared = prepareChatContext(
            messagesForAi,
            userContent,
            knowledgeText = "",
            maxTotalChars = if (fused) Int.MAX_VALUE else maxContextChars
        )
        ctx.messages = if (sendImagesDirectly) {
            attachImagesToLatestUserMessage(prepared.messages, ctx.imageUrls)
        } else {
            prepared.messages
        }
        ctx.toolCallHistory = prepared.toolCallHistory
    }

    /**
     * 把 position = at_depth 的世界书段落按深度插入到历史消息中。
     *
     * depth 从对话末尾往前数：0 表示最后一条消息之后，N 表示最后 N 条消息之前。
     * 同一位置的多条条目合并成一条 system 消息，避免拆散太多消息对。
     */
    private fun injectWorldBookDepthEntries(
        history: List<Map<String, Any>>,
        injections: List<CharacterRuntime.WorldBookDepthInjection>
    ): List<Map<String, Any>> {
        if (injections.isEmpty() || history.isEmpty()) return history

        // 绝对插入下标 → 该位置的段落（按 insertion_order 升序拼接）
        val byIndex = mutableMapOf<Int, MutableList<String>>()
        injections.sortedBy { it.insertionOrder }.forEach { injection ->
            val index = (history.size - injection.depth).coerceIn(0, history.size)
            byIndex.getOrPut(index) { mutableListOf() }.add(injection.content)
        }

        val result = ArrayList<Map<String, Any>>(history.size + byIndex.size)
        for (index in 0..history.size) {
            byIndex[index]?.let { blocks ->
                result.add(
                    mapOf(
                        "role" to "system",
                        "content" to blocks.joinToString("\n\n")
                    )
                )
            }
            if (index < history.size) result.add(history[index])
        }
        com.nekobot.app.data.local.LocalLogger.i(TAG, R.string.log_pipe_worldbook_depth_inject, injections.size, injections.map { it.depth }.distinct().sorted())
        return result
    }

    // ------------------------------------------------------------------
    // 角色运行时 before_turn
    // ------------------------------------------------------------------

    private suspend fun phaseCharacterRuntimeBeforeTurn(
        ctx: PipelineContext,
        callbacks: PipelineCallbacks
    ) {
        val runtime = callbacks.getCharacterRuntime(ctx) ?: return
        val identity = callbacks.getCharacterContext(ctx) ?: return

        try {
            // 加载最近消息用于世界书多源召回。
            // 保留真实 role：世界书召回要区分「用户消息 / 助手最近回复 / 历史上下文」三个来源，
            // 靠下标奇偶推断角色在群聊与含工具消息的会话里会错位。
            val recentMessages = try {
                callbacks.loadMessages(ctx).mapNotNull { message ->
                    val content = message["content"] as? String ?: return@mapNotNull null
                    val role = message["role"] as? String ?: return@mapNotNull null
                    mapOf("role" to role, "content" to content)
                }
            } catch (e: Exception) {
                emptyList()
            }

            val turn = runtime.beforeTurn(ctx.chatRequest, identity, recentMessages,
                sceneTurn = ctx.sceneTurn,
                characterLife = ctx.characterLife,
                cardMacros = ctx.cardMacros,
                allowSharedMemory = ctx.metadata[META_COMPANION_MEMORY] != true,
                fusedCompanion = ctx.metadata[META_FUSED_COMPANION] == true)
            ctx.characterTurn = turn

            // 角色运行时已在 beforeTurn 内部调用 buildCharacterInjections 注册了 PromptStack 注入项
            // 这里无需重复注册
            com.nekobot.app.data.local.LocalLogger.i(TAG, R.string.log_pipe_before_turn_done, turn.profile.name, turn.state.mood, turn.promptStackItems.size, turn.promptText.length)
        } catch (e: Exception) {
            com.nekobot.app.data.local.LocalLogger.w(TAG, R.string.log_pipe_before_turn_error, e.message, throwable = e)
        }
    }

    // ------------------------------------------------------------------
    // 现实时间连续性 / 昼夜节律 / 离线剧情推进注入
    // ------------------------------------------------------------------

    /**
     * 注入 real_time.continuity + character.circadian + plot.real_time_sync。
     *
     * 对齐原仓库：
     * - nbot/character/runtime._inject_real_time_context / _inject_circadian_state
     * - nbot/core/ai_pipeline._phase_real_time_prompt_fallback
     *
     * Agent 模式跳过（与原仓库 mode_policy.inject_real_time_prompt_fallback 一致）。
     */
    private fun phaseRealTimeAndCircadianInjection(ctx: PipelineContext) {
        try {
            // Agent 模式不注入现实时间相关 prompt；开启「继承完整角色能力」的 Agent 会话例外。
            val sessionMode = (ctx.metadata["session_mode"] as? String).orEmpty()
            val inheritsCharacter = ctx.metadata[com.nekobot.app.data.local.META_INHERIT_CHARACTER] == true
            if (sessionMode.equals("agent", ignoreCase = true) && !inheritsCharacter) return

            // 剧情和手动模式优先于旧的现实同步选项，不能因设备时间流逝产生经历。
            val life = ctx.characterLife
            if (life?.enabled == true && life.clock != com.nekobot.app.data.model.LifeClock.REAL) return

            // === 1. real_time.continuity ===
            // 上次互动时间取自角色运行时状态 lastActiveAt（由 CharacterRuntime 维护）
            val previousTurnTime = ctx.characterTurn?.state?.lastActiveAt?.takeIf { it.isNotBlank() }
            val realTimeContext = TimeContext.buildRealTimeContext(previousTurnTime)
            ctx.metadata["real_time_context"] = realTimeContext

            val realTimeText = TimeContext.formatRealTimePromptContext(realTimeContext)
            if (realTimeText.isNotBlank()) {
                ctx.promptStack.add(
                    "real_time.continuity",
                    realTimeText,
                    priority = PromptStack.Priority.CHARACTER_STATE + 1,
                    scope = "turn"
                )
            }

            // === 2. character.circadian ===
            val circadianState = TimeContext.buildCircadianState()
            ctx.metadata["circadian_state"] = circadianState

            val circadianText = TimeContext.formatCircadianPrompt(circadianState)
            if (circadianText.isNotBlank()) {
                ctx.promptStack.add(
                    "character.circadian",
                    circadianText,
                    priority = PromptStack.Priority.CHARACTER_STATE + 2,
                    scope = "turn"
                )
            }

            // === 3. plot.real_time_sync（剧情模式 + 同步现实时间 开启时）===
            val plotMode = (ctx.metadata["plot_mode"] as? Boolean) == true ||
                (ctx.chatRequest.metadata["plot_mode"] as? Boolean) == true
            val plotRealTimeSync = (ctx.metadata["plot_realtime_sync"] as? Boolean) == true ||
                (ctx.chatRequest.metadata["plot_realtime_sync"] as? Boolean) == true
            if (plotMode && plotRealTimeSync && life != null) {
                // 保留剧情时钟同步，生活事件交给会话档案，避免套用旧的固定离线剧情。
                ctx.promptStack.add(
                    "plot.real_time_sync",
                    "剧情日期和时段与现实时间同步。只采用已有记录，不因现实时间流逝自行补写离线经历。",
                    priority = PromptStack.Priority.REACTION_PLAN + 1,
                    scope = "turn"
                )
            } else if (plotMode && plotRealTimeSync) {
                val timeLevel = (realTimeContext["continuity_level"] as? String).orEmpty()
                if (timeLevel in listOf("same_day_gap", "days", "long_absence")) {
                    val elapsedLabel = (realTimeContext["elapsed_label"] as? String).orEmpty()
                    val reviewInput = ReviewInput(
                        conversationId = ctx.chatRequest.conversationId,
                        characterId = ctx.characterTurn?.profile?.id ?: "",
                        userId = ctx.chatRequest.userId ?: "",
                        userMessage = ctx.chatRequest.content,
                        realTimeContext = realTimeContext,
                        plotMode = true,
                        plotRealTimeSync = true
                    )
                    val offlineUpdate = RuleReview.buildOfflinePlotUpdate(reviewInput, timeLevel, elapsedLabel)
                    if (offlineUpdate.shouldInject && offlineUpdate.promptText.isNotBlank()) {
                        ctx.promptStack.add(
                            "plot.real_time_sync",
                            offlineUpdate.promptText,
                            priority = PromptStack.Priority.REACTION_PLAN + 1,
                            scope = "turn"
                        )
                        com.nekobot.app.data.local.LocalLogger.i(TAG, R.string.log_pipe_offline_plot_inject, timeLevel, elapsedLabel, offlineUpdate.promptText.length)
                    }
                }
            }

            com.nekobot.app.data.local.LocalLogger.i(TAG, R.string.log_pipe_realtime_inject_done, realTimeContext["continuity_level"], realTimeContext["elapsed_label"], circadianState["phase"])
        } catch (e: Exception) {
            com.nekobot.app.data.local.LocalLogger.w(TAG, R.string.log_pipe_realtime_inject_error, e.message, throwable = e)
        }
    }

    /**
     * 去掉 Agent 全局长期记忆中与角色记忆重复的行。
     *
     * Agent 会话开启「继承完整角色能力」后，角色 MemoryFS（用户人格/角色人格/事件/摘要）
     * 与 Agent 全局长期记忆（跨会话共享的用户背景与偏好）会同时注入同一轮提示词，
     * 同一事实被写两遍既浪费上下文，也可能出现两处描述不一致。
     *
     * 这里以角色记忆为准：只删除在角色记忆中能找到同行的全局记忆行，
     * 全局记忆里独有的内容（例如工作流约定、项目偏好）仍然保留。
     */
    private fun dedupeInheritedAgentMemory(ctx: PipelineContext) {
        if (ctx.metadata[com.nekobot.app.data.local.META_INHERIT_CHARACTER] != true) return

        val characterMemory = ctx.characterTurn?.promptStackItems
            ?.firstOrNull { it.key == "memory_fs" }
            ?.content
            ?.takeIf { it.isNotBlank() }
            ?: return

        val agentItem = ctx.promptStack.get(GLOBAL_AGENT_MEMORY_PROMPT_KEY) ?: return

        val characterLines = characterMemory.lineSequence()
            .mapNotNull(::normalizeMemoryLine)
            .toHashSet()
        if (characterLines.isEmpty()) return

        val originalLines = agentItem.content.lines()
        val keptLines = originalLines.filterNot { line ->
            val key = normalizeMemoryLine(line) ?: return@filterNot false
            key in characterLines
        }
        val removed = originalLines.size - keptLines.size
        if (removed <= 0) return

        val remaining = keptLines.joinToString("\n").trim()
        if (remaining.isBlank()) {
            ctx.promptStack.remove(GLOBAL_AGENT_MEMORY_PROMPT_KEY)
        } else {
            ctx.promptStack.add(
                key = GLOBAL_AGENT_MEMORY_PROMPT_KEY,
                content = remaining,
                priority = agentItem.priority,
                scope = agentItem.scope
            )
        }
        com.nekobot.app.data.local.LocalLogger.i(TAG, R.string.log_pipe_inherit_memory_dedup, removed)
    }

    /** 记忆行归一化：去掉列表符号与空白，只保留可比对的内容骨架；过短的行不参与比对。 */
    private fun normalizeMemoryLine(line: String): String? {
        val normalized = line.trim()
            .removePrefix("-")
            .removePrefix("•")
            .removePrefix("*")
            .trim()
            .lowercase()
            .replace(Regex("\\s+"), "")
        return normalized.takeIf { it.length >= 8 }
    }

    // ------------------------------------------------------------------
    // Phase 4: AI 响应
    // ------------------------------------------------------------------

    private suspend fun phaseAiResponse(
        ctx: PipelineContext,
        callbacks: PipelineCallbacks,
        tools: List<Map<String, Any>>,
        maxToolIterations: Int,
        progress: ProgressReporter
    ) {
        if (ctx.shouldStop()) {
            markStopped(ctx)
            progress.onDone(ctx)
            return
        }
        progress.onThinkingStart(ctx)

        // 尝试流式（无工具时）
        if (tools.isEmpty()) {
            val streamer = callbacks.buildModelCallStreaming(ctx, tools)
            if (streamer != null) {
                runStreaming(ctx, callbacks, streamer, progress)
                progress.onDone(ctx)
                return
            }
        }

        // 尝试工具循环
        if (tools.isNotEmpty()) {
            runToolLoop(ctx, callbacks, tools, maxToolIterations, progress)
            if (ctx.finalReasoning.isNotBlank() && ctx.metadata["agent_reasoning_streamed"] != true) {
                progress.onThinkingContent(ctx, ctx.finalReasoning)
            }
            progress.onDone(ctx)
            return
        }

        // 简单路径：单次模型调用
        runSimple(ctx, callbacks)
        if (ctx.finalReasoning.isNotBlank() && ctx.metadata["agent_reasoning_streamed"] != true) {
            progress.onThinkingContent(ctx, ctx.finalReasoning)
        }
        progress.onDone(ctx)
    }

    /** 简单的单次模型调用（无工具、无流式） */
    private fun runSimple(ctx: PipelineContext, callbacks: PipelineCallbacks) {
        if (ctx.shouldStop()) {
            markStopped(ctx)
            return
        }
        val modelCall = callbacks.buildModelCall(ctx, emptyList())
        val callStartNanos = System.nanoTime()
        try {
            val response = modelCall(ctx.messages, ctx.shouldStop())
            // 生成耗时：无工具的单次调用同样写入 metadata，供消息持久化与 tok/s 使用
            ctx.metadata["duration_ms"] = (System.nanoTime() - callStartNanos) / 1_000_000.0
            if (ctx.shouldStop()) {
                markStopped(ctx)
                return
            }
            // 提取模型追踪信息
            extractModelTrace(ctx, response)
            ctx.finalContent = (response["content"] as? String) ?: ""
            ctx.finalReasoning = (response["reasoning_content"] as? String)
                ?: (response["thinking_content"] as? String)
                ?: ""
            @Suppress("UNCHECKED_CAST")
            ctx.usage = (response["usage"] as? Map<String, Any>) ?: emptyMap()
            finishWithoutTools(ctx, response["finish_reason"] as? String)
            com.nekobot.app.data.local.LocalLogger.i(TAG, R.string.log_pipe_simple_call_done, ctx.finalContent.length)
        } catch (e: kotlinx.coroutines.CancellationException) {
            if (ctx.shouldStop()) {
                markStopped(ctx)
                return
            }
            throw e
        } catch (e: Exception) {
            if (ctx.shouldStop()) {
                markStopped(ctx)
                return
            }
            com.nekobot.app.data.local.LocalLogger.e(TAG, R.string.log_pipe_simple_call_failed, e.message, throwable = e)
            ctx.error = e.message ?: "AI 调用失败"
            ctx.finalContent = "AI 调用失败: ${e.message}"
        }
    }

    /** 运行工具调用循环 */
    private suspend fun runToolLoop(
        ctx: PipelineContext,
        callbacks: PipelineCallbacks,
        tools: List<Map<String, Any>>,
        maxToolIterations: Int,
        progress: ProgressReporter
    ) {
        val budgetLedger = callbacks.runBudgetLedger ?: AgentRunBudgetLedger(
            budget = resolveAgentRunBudget().copy(
                costEstimator = { input, output -> callbacks.estimateRunCostUsd(input, output) },
                modelCostEstimator = { model, input, output ->
                    callbacks.estimateRunCostUsd(model, input, output)
                }
            )
        ).also { callbacks.runBudgetLedger = it }
        budgetLedger.configureCostEstimators(
            costEstimator = { input, output -> callbacks.estimateRunCostUsd(input, output) },
            modelCostEstimator = { model, input, output -> callbacks.estimateRunCostUsd(model, input, output) }
        )
        if (budgetLedger.budgetUnknown) {
            // 重启后旧账本余额无法确认：暂停并展示原因，不自动发放新额度。
            ctx.metadata[AGENT_METADATA_EXIT_REASON] = AgentLoopExitReason.BUDGET_LIMIT.name
            ctx.metadata[AGENT_METADATA_COMPLETION_VERIFIED] = false
            ctx.metadata["budget_breach"] = AgentBudgetBreach.UNKNOWN.name
            ctx.stoppedPrematurely = true
            ctx.finalContent = com.nekobot.app.data.local.LocalLogger.str(R.string.agent_outcome_budget_unknown)
            return
        }
        callbacks.runToolExposure = null
        callbacks.runToolPermissions = null
        val modelCall = callbacks.buildModelCall(ctx, tools)
        val toolExposure = callbacks.runToolExposure
        ctx.toolContext = callbacks.getWorkspaceContext(ctx)
        val preparedMessages = ctx.messages + ctx.toolCallHistory.orEmpty()

        // 工具执行器
        val toolExecutor: suspend (Map<String, Any>, String, Int, List<Map<String, Any>>) -> Map<String, Any> = { toolCall, thinking, iteration, messages ->
            val name = (toolCall["name"] as? String) ?: ""
            // arguments 可能是 Map，也可能是 JSON 字符串（部分协议原样下发）
            val args = normalizeAgentToolArguments(toolCall["arguments"])

            val executionContext = ctx.toolContext + (
                SESSION_ALLOWED_TOOL_NAMES_CONTEXT_KEY to (toolExposure?.lastVisibleToolNames()
                    ?: tools.mapNotNull(::toolNameOf).toSet())
            ) + (AGENT_TOOL_CALL_ID_CONTEXT_KEY to (toolCall["id"] as? String).orEmpty()) + buildMap {
                toolExposure?.let { put(AGENT_TOOL_EXPOSURE_CONTEXT_KEY, it) }
                callbacks.runToolPermissions?.let { put(AGENT_TOOL_PERMISSION_CONTEXT_KEY, it) }
            }
            val result = callbacks.executeTool(name, args, executionContext)

            // 处理确认请求
            if (result["require_confirmation"] == true) {
                val requestId = (result["request_id"] as? String) ?: ""
                val command = (result["command"] as? String) ?: ""
                callbacks.onConfirmationRequired(ctx, requestId, command)
                progress.onWaitingConfirmation(ctx, command, requestId)
                throw ToolLoopExit(
                    (result["message"] as? String) ?: "⚠️ 命令需要确认: $command\n[请求ID: $requestId]\n请回复「确认」执行，或「取消」放弃。"
                )
            }
            result
        }

        // 钩子
        val hooks = ToolLoopHooks(
            onIterationStart = { iteration, messages ->
                progress.onToolIteration(ctx, iteration)
                val safeHistory = extractCurrentTurnToolCallHistory(messages, preparedMessages)
                ctx.toolTrace = safeHistory
                callbacks.saveAgentCheckpoint(
                    ctx = ctx,
                    toolCallHistory = safeHistory,
                    stage = AgentRunStage.THINKING,
                    lastToolName = lastCompletedAgentToolName(safeHistory)
                )
            },
            onToolStart = { toolCall, thinking, _, _ ->
                val name = (toolCall["name"] as? String) ?: ""
                // 与工具执行共用同一份参数规范化：JSON 字符串也要能显示在进度卡片上
                val args = sanitizeSensitiveAgentToolCall(
                    mapOf("name" to name, "arguments" to normalizeAgentToolArguments(toolCall["arguments"]))
                )["arguments"] as? Map<String, Any> ?: emptyMap()
                progress.onToolStart(ctx, name, args, thinking)
                callbacks.markAgentToolRunning(ctx, name)
            },
            onToolResult = { toolCall, result, thinking, _, _ ->
                val name = (toolCall["name"] as? String) ?: ""
                progress.onToolDone(ctx, name, result, thinking)
                // 处理特殊工具结果
                (result["_send_message"] as? String)?.let { progress.onSendMessage(ctx, it) }
                // 表情包：记录名称，结果组装阶段写入 `[名称]` 由聊天 UI 渲染原图
                (result["_sticker_name"] as? String)
                    ?.trim()
                    ?.takeIf { it.isNotBlank() }
                    ?.let { ctx.sentStickerNames += it }
                val filePath = result["_file_path"] as? String
                val fileName = result["_file_name"] as? String
                if (filePath != null && fileName != null) {
                    progress.onSendFile(ctx, filePath, fileName)
                    // 工具结果本身不会自动进入助手正文；保存工作区相对路径，
                    // 由结果组装阶段补成 [File: ...]，这样 UI 才能渲染文件卡片。
                    val fileReference = (result["path"] as? String)
                        ?.trim()
                        ?.takeIf { it.isNotBlank() }
                        ?: fileName
                    ctx.sentFileReferences += fileReference
                }
                null  // 使用默认 tool message 格式
            },
            onCheckpoint = { _, messages ->
                val safeHistory = extractCurrentTurnToolCallHistory(messages, preparedMessages)
                ctx.toolTrace = safeHistory
                callbacks.saveAgentCheckpoint(
                    ctx = ctx,
                    toolCallHistory = safeHistory,
                    stage = AgentRunStage.THINKING,
                    lastToolName = lastCompletedAgentToolName(safeHistory)
                )
            },
            // 中间回复正文会在下一轮开始时从气泡消失，交给进度卡片完整留档
            onIntermediateContent = { content ->
                progress.onIntermediateContent(ctx, content)
            },
            // 每条工具消息产生的当下就落库：一轮任务可能上百次调用，中断后只有
            // 即时写入的内容能恢复（检查点只保存进度，不含工具正文）。
            onToolMessageAppended = { message, usage ->
                callbacks.persistAgentToolMessage(ctx, message, usage)
            },
            // 逐轮记账：Token 用量界面在任务进行中就能看到每次工具调用的用量。
            onModelUsageRecorded = { usage -> callbacks.recordAgentModelUsage(ctx, usage) },
            onContextTrimmed = { messages ->
                callbacks.synchronizeAgentToolContext(ctx, messages)
                ctx.toolTrace = extractCurrentTurnToolCallHistory(messages, preparedMessages)
                callbacks.triggerAgentHook(ctx, "agent.context.trimmed")
            },
            // ---- Agent 专属 Hook：工具循环的节点事件 ----
            onAgentIterationStart = { iteration, _ ->
                callbacks.triggerAgentHook(
                    ctx,
                    "agent.iteration.start",
                    AgentHookPayload(iteration = iteration)
                )
            },
            onAgentToolBeforeCall = { toolCall, iteration ->
                val name = (toolCall["name"] as? String).orEmpty()
                callbacks.triggerAgentHook(
                    ctx,
                    "agent.tool.before_call",
                    AgentHookPayload(
                        toolName = name,
                        toolArgs = normalizeAgentToolArguments(toolCall["arguments"]),
                        iteration = iteration
                    )
                )
            },
            onAgentToolAfterCall = { toolCall, result, iteration ->
                val name = (toolCall["name"] as? String).orEmpty()
                callbacks.triggerAgentHook(
                    ctx,
                    "agent.tool.after_call",
                    AgentHookPayload(
                        toolName = name,
                        toolArgs = normalizeAgentToolArguments(toolCall["arguments"]),
                        toolResult = result,
                        iteration = iteration
                    )
                )
            }
        )

        val session = ToolLoopSession(
            preserveConversation = ctx.metadata[META_FUSED_COMPANION] == true,
            initialMessages = ctx.messages,
            modelCall = modelCall,
            toolExecutor = toolExecutor,
            toolCallHistory = ctx.toolCallHistory,
            maxIterations = maxToolIterations,
            hooks = hooks,
            shouldStop = ctx::shouldStop,
            pendingUserMessages = {
                val messages = callbacks.drainPendingUserMessages(ctx)
                // M4：用户在任务中途补充明确要求时递增目标修订号，旧证据不再沿用。
                messages.forEach { message ->
                    callbacks.runTaskAcceptance?.reviseGoal(message)
                }
                messages
            },
            // 模型配置的上下文窗口即本轮输入预算：工具循环内超限时先裁剪历史工具结果，
            // 而不是等到下一轮才开始压缩（长任务常常一轮就撑满窗口）。
            inputOverheadTokens = estimateToolDefinitionsTokens(tools),
            inputOverheadTokensProvider = { messages ->
                toolExposure?.visibleDefinitionTokens(messages) ?: estimateToolDefinitionsTokens(tools)
            },
            contextBudgetTokens = {
                // 由 process() 写入的 max_context_tokens（= 模型配置的 token 上限）。
                (ctx.metadata["max_context_tokens"] as? Int)?.takeIf { it > 0 } ?: 0
            },
            // 单轮运行预算（token / 墙钟 / 费用）：超限时带进度收尾，用户可回复「继续」接着跑。
            budget = resolveAgentRunBudget(),
            budgetLedger = budgetLedger,
            budgetReservation = { messages ->
                callbacks.agentBudgetReservation(
                    messages,
                    toolExposure?.visibleDefinitionTokens(messages) ?: estimateToolDefinitionsTokens(tools)
                )
            },
            evidenceReference = { message -> callbacks.agentToolEvidenceReference(ctx, message) },
            operationController = callbacks.runOperationController,
            taskAcceptance = callbacks.runTaskAcceptance,
            progressMonitor = callbacks.runProgressMonitor
        )

        // Agent Hook：工具循环开始（agent.session.start）
        callbacks.triggerAgentHook(ctx, "agent.session.start")

        try {
            val executionResult = runToolLoopSession(session)
            val loopResult = executionResult.loopResult
            val outcome = resolveAgentLoopOutcome(
                loopResult.exitReason,
                cancelledResumable = true
            )

            // Agent Hook：工具循环结束（agent.session.end）
            callbacks.triggerAgentHook(
                ctx,
                "agent.session.end",
                AgentHookPayload(
                    iteration = loopResult.iterations,
                    modelName = loopResult.modelName,
                    content = loopResult.finalContent
                )
            )
            // 工具循环内所有模型调用的累计耗时写入 metadata，供消息持久化与 token 用量记录共用
            // （无工具路径由 runStreaming 写同一个 key）。两者都排除工具执行时间，语义一致。
            loopResult.modelCallDurationMs?.let { ctx.metadata["duration_ms"] = it }
            ctx.finalReasoning = loopResult.finalReasoning

            @Suppress("UNCHECKED_CAST")
            ctx.usage = (loopResult.usage as? Map<String, Any>) ?: emptyMap()

            // 提取模型追踪信息
            if (loopResult.modelId.isNotEmpty()) ctx.metadata["model_id"] = loopResult.modelId
            if (loopResult.modelName.isNotEmpty()) ctx.metadata["model_name"] = loopResult.modelName
            if (loopResult.modelActualName.isNotEmpty()) ctx.metadata["model_actual_name"] = loopResult.modelActualName
            if (loopResult.failoverEvents.isNotEmpty()) ctx.metadata["failover_events"] = loopResult.failoverEvents
            // 本轮每一次模型调用的用量与模型：持久化时按模型聚合写入助手消息，供消息详情展示。
            if (loopResult.usageRecords.isNotEmpty()) ctx.metadata["model_usage"] = loopResult.usageRecords

            // 只保存当前轮新增的 assistant/tool 消息。既有上下文已在数据库中，
            // 若再次写入会造成工具历史跨轮重复嵌套。
            ctx.toolTrace = extractCurrentTurnToolCallHistory(
                loopResult.toolMessages,
                executionResult.preparedMessages
            )
            ctx.metadata[AGENT_METADATA_EXIT_REASON] = loopResult.exitReason.name
            ctx.metadata[AGENT_METADATA_COMPLETION_VERIFIED] = outcome.completed
            toolExposure?.snapshot()?.toMap()?.let { snapshot ->
                ctx.metadata[AGENT_METADATA_TOOL_EXPOSURE] = snapshot
            }
            loopResult.taskVerdict?.let { verdict ->
                ctx.metadata[AGENT_METADATA_VERDICT_STATUS] = verdict.status
            }

            if (loopResult.exitReason == AgentLoopExitReason.BUDGET_LIMIT) {
                // 预算收尾不是失败：保留预算文案与工具轨迹，标记元数据供诊断页/UI 区分。
                ctx.metadata["budget_breach"] = loopResult.budgetBreach ?: AgentBudgetBreach.UNKNOWN.name
                com.nekobot.app.data.local.LocalLogger.i(
                    TAG,
                    "Agent 运行预算收尾: ${loopResult.budgetBreach}, iterations=${loopResult.iterations}"
                )
                ctx.stoppedPrematurely = true
                ctx.finalContent = loopResult.finalContent.ifBlank {
                    com.nekobot.app.data.local.LocalLogger.str(R.string.agent_outcome_budget_unknown)
                }
                return
            }

            if (outcome.completed) {
                ctx.finalContent = resolveLoopFinalContent(loopResult)
            } else if (outcome.failed) {
                // 空回复/截断/过滤等：分类提示，不当成完成。
                val message = if (loopResult.exitReason == AgentLoopExitReason.FILTERED) {
                    loopResult.finalContent.ifBlank { agentOutcomeContent(loopResult.exitReason) }
                } else {
                    agentOutcomeContent(loopResult.exitReason)
                }
                ctx.error = message
                ctx.finalContent = message
            } else {
                // 轮次上限、停滞、等待确认与主动取消：保存进度并暂停，不发送成功通知。
                ctx.stoppedPrematurely = true
                ctx.finalContent = when (loopResult.exitReason) {
                    AgentLoopExitReason.CANCELLED ->
                        "【生成已停止 - 工具调用记录已保存，回复「继续」可继续执行】"
                    AgentLoopExitReason.ITERATION_LIMIT ->
                        agentOutcomeContent(loopResult.exitReason)
                    AgentLoopExitReason.STALLED ->
                        loopResult.finalContent.ifBlank { agentOutcomeContent(loopResult.exitReason) }
                    AgentLoopExitReason.WAITING_USER -> loopResult.finalContent
                    else -> loopResult.finalContent.ifBlank { agentOutcomeContent(loopResult.exitReason) }
                }
                return
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            if (!ctx.shouldStop()) throw e
            ctx.metadata[AGENT_METADATA_EXIT_REASON] = AgentLoopExitReason.CANCELLED.name
            ctx.metadata[AGENT_METADATA_COMPLETION_VERIFIED] = false
            ctx.stoppedPrematurely = true
            ctx.finalContent = "【生成已停止 - 工具调用记录已保存，回复「继续」可继续执行】"
        } catch (e: ToolLoopModelError) {
            val errorStr = e.message ?: "工具循环执行失败"
            ctx.metadata[AGENT_METADATA_EXIT_REASON] = AgentLoopExitReason.ERROR.name
            ctx.metadata[AGENT_METADATA_COMPLETION_VERIFIED] = false
            com.nekobot.app.data.local.LocalLogger.e(TAG, R.string.log_pipe_tool_loop_failed, errorStr, throwable = e)
            // Agent Hook：循环内模型调用失败（agent.error）
            callbacks.triggerAgentHook(
                ctx,
                "agent.error",
                AgentHookPayload(iteration = e.iteration, error = errorStr)
            )

            // 首次模型调用失败（iteration==0）时回退到无工具对话
            if (e.iteration <= 0 && "400" in errorStr) {
                com.nekobot.app.data.local.LocalLogger.w(TAG, R.string.log_pipe_first_call_400_fallback)
                markAgentDegradedFallback(ctx.metadata)
                progress.onThinkingStart(ctx)
                runSimple(ctx, callbacks)
                return
            }
            ctx.error = errorStr
            ctx.finalContent = "工具循环执行失败: $errorStr"
        } catch (e: Exception) {
            val errorStr = e.message ?: "工具循环执行失败"
            ctx.metadata[AGENT_METADATA_EXIT_REASON] = AgentLoopExitReason.ERROR.name
            ctx.metadata[AGENT_METADATA_COMPLETION_VERIFIED] = false
            com.nekobot.app.data.local.LocalLogger.e(TAG, R.string.log_pipe_tool_loop_failed, errorStr, throwable = e)
            // Agent Hook：循环异常（agent.error）
            callbacks.triggerAgentHook(ctx, "agent.error", AgentHookPayload(error = errorStr))
            ctx.error = errorStr
            ctx.finalContent = "工具循环执行失败: $errorStr"
        }
    }

    /** 退出原因对应的简短用户可见提示（多语言资源缺失时回退为资源 id）。 */
    private fun agentOutcomeContent(reason: AgentLoopExitReason): String = when (reason) {
        AgentLoopExitReason.ITERATION_LIMIT ->
            com.nekobot.app.data.local.LocalLogger.str(R.string.agent_outcome_iteration_limit)
        AgentLoopExitReason.STALLED ->
            com.nekobot.app.data.local.LocalLogger.str(R.string.agent_outcome_stalled)
        AgentLoopExitReason.EMPTY_RESPONSE ->
            com.nekobot.app.data.local.LocalLogger.str(R.string.agent_outcome_empty)
        AgentLoopExitReason.TRUNCATED ->
            com.nekobot.app.data.local.LocalLogger.str(R.string.agent_outcome_truncated)
        AgentLoopExitReason.FILTERED -> "抱歉，我的回答触发了内容安全过滤，请换个话题试试。"
        AgentLoopExitReason.BUDGET_LIMIT ->
            com.nekobot.app.data.local.LocalLogger.str(R.string.agent_outcome_budget_unknown)
        AgentLoopExitReason.WAITING_USER -> "⚠️ 当前工具调用需要确认后继续。"
        AgentLoopExitReason.CANCELLED ->
            "【生成已停止 - 工具调用记录已保存，回复「继续」可继续执行】"
        AgentLoopExitReason.ERROR -> "工具循环执行失败"
        AgentLoopExitReason.FINAL_RESPONSE -> ""
    }

    private fun finishWithoutTools(ctx: PipelineContext, finishReason: String?) {
        if (ctx.metadata[AGENT_METADATA_DEGRADED] == true) return
        val reason = classifyPlainResponse(ctx.finalContent, finishReason)
        ctx.metadata[AGENT_METADATA_EXIT_REASON] = reason.name
        ctx.metadata[AGENT_METADATA_COMPLETION_VERIFIED] = reason == AgentLoopExitReason.FINAL_RESPONSE
        if (reason != AgentLoopExitReason.FINAL_RESPONSE) {
            ctx.error = agentOutcomeContent(reason)
            if (ctx.finalContent.isBlank()) ctx.finalContent = ctx.error.orEmpty()
        }
    }

    /** 运行流式模型调用 */
    private fun runStreaming(
        ctx: PipelineContext,
        callbacks: PipelineCallbacks,
        streamer: StreamModelCall,
        progress: ProgressReporter
    ) {
        val messageId = callbacks.resolveAssistantMessageId(ctx) ?: UUID.randomUUID().toString()
        val fullContent = StringBuilder()
        val fullReasoning = StringBuilder()
        val streamStart = System.nanoTime()
        var ttftMs: Double? = null
        var finishReason: String? = null

        try {
            val events = streamer(ctx.messages, ctx.shouldStop())
            for (event in events) {
                if (ctx.shouldStop()) break

                // 提取模型追踪信息
                extractModelTrace(ctx, event)
                (event["finish_reason"] as? String)?.takeIf(String::isNotBlank)?.let { finishReason = it }

                @Suppress("UNCHECKED_CAST")
                val usage = (event["usage"] as? Map<String, Any>)
                if (usage != null) ctx.usage = usage

                val reasoningChunk = (event["thinking_content"] as? String)
                    ?: (event["reasoning_content"] as? String)
                    ?: ""
                val chunk = (event["content"] as? String) ?: ""
                if (reasoningChunk.isEmpty() && chunk.isEmpty()) continue

                if (ctx.streamedMessage == null) {
                    // 首块：记录 TTFT
                    ttftMs = (System.nanoTime() - streamStart) / 1_000_000.0
                    val msg = mapOf("role" to "assistant", "content" to "", "id" to messageId)
                    if (event["_relayed"] != true) callbacks.onStreamStart(ctx, msg)
                    ctx.streamedMessage = msg
                }

                if (reasoningChunk.isNotEmpty()) {
                    fullReasoning.append(reasoningChunk)
                    if (event["_relayed"] != true) {
                        callbacks.onReasoningChunk(ctx, reasoningChunk, messageId)
                    }
                }

                if (chunk.isNotEmpty()) {
                    fullContent.append(chunk)
                    if (event["_relayed"] != true) callbacks.onStreamChunk(ctx, chunk, messageId)
                }
            }
        } catch (e: Exception) {
            com.nekobot.app.data.local.LocalLogger.e(TAG, R.string.log_pipe_streaming_failed, e.message, throwable = e)
            ctx.error = e.message ?: "流式输出失败"
            if (fullContent.isEmpty()) {
                fullContent.append("流式输出失败: ${e.message}")
            }
        }

        ctx.finalContent = fullContent.toString()
        ctx.finalReasoning = fullReasoning.toString()
        if (ctx.error == null && !ctx.shouldStop()) finishWithoutTools(ctx, finishReason)
        if (ctx.shouldStop()) {
            markStopped(ctx)
        }
        val durationMs = (System.nanoTime() - streamStart) / 1_000_000.0
        ctx.metadata["duration_ms"] = durationMs
        ctx.metadata["ttft_ms"] = ttftMs ?: durationMs
        com.nekobot.app.data.local.LocalLogger.i(TAG, R.string.log_pipe_stream_done, ttftMs?.let { "%.0f".format(it) } ?: "?", "%.0f".format(durationMs), fullContent.length)

        // 流式在首块到达前就失败（如 400），需要创建消息
        if (ctx.finalContent.isNotEmpty() && ctx.streamedMessage == null) {
            val msg = mapOf("role" to "assistant", "content" to "", "id" to messageId)
            callbacks.onStreamStart(ctx, msg)
            callbacks.onStreamChunk(ctx, ctx.finalContent, messageId)
            ctx.streamedMessage = msg
        }

        if (ctx.streamedMessage != null) {
            ctx.metadata["streamed"] = true
            ctx.metadata["stream_end_pending"] = true
            ctx.metadata["stream_message_id"] = messageId
        }
    }

    // ------------------------------------------------------------------
    // Phase 5: 结果组装
    // ------------------------------------------------------------------

    private suspend fun phaseAssembleResult(
        ctx: PipelineContext,
        callbacks: PipelineCallbacks
    ): PipelineResult {
        // workspace_send_file/download_file 只返回文件元数据，必须将引用写入最终消息。
        // 这一步放在流式/错误/普通消息分支之前，确保所有收尾路径都不会漏掉文件卡片。
        ctx.finalContent = appendAgentFileReferences(ctx.finalContent, ctx.sentFileReferences)
        // send_sticker 同理：把表情 `[名称]` 追加到正文，聊天界面据此渲染表情原图。
        ctx.finalContent = appendAgentStickerReferences(ctx.finalContent, ctx.sentStickerNames)

        // 流式消息处理
        if (ctx.metadata["streamed"] == true && ctx.streamedMessage != null) {
            @Suppress("UNCHECKED_CAST")
            val streamedMsg = (ctx.streamedMessage as Map<String, Any>).toMutableMap()
            streamedMsg["content"] = ctx.finalContent
            if (ctx.finalReasoning.isNotBlank()) streamedMsg["reasoning_content"] = ctx.finalReasoning
            (ctx.metadata["group_speaker_name"] as? String)?.takeIf { it.isNotBlank() }?.let {
                streamedMsg["sender"] = it
            }
            ctx.streamedMessage = streamedMsg

            callbacks.saveAssistantMessage(ctx, streamedMsg)
            callbacks.onAssistantMessageSaved(ctx, streamedMsg)
            if (ctx.metadata["companion_question_added"] == true) streamedMsg["content"] = ctx.finalContent

            val result = PipelineResult(
                finalContent = ctx.finalContent,
                assistantMessage = streamedMsg,
                toolTrace = ctx.toolTrace,
                canContinue = ctx.toolTrace.isNotEmpty(),
                stoppedPrematurely = ctx.stoppedPrematurely,
                usage = ctx.usage,
                error = ctx.error,
                metadata = ctx.metadata.toMap()
            )

            if (ctx.metadata.remove("stream_end_pending") == true) {
                val msgId = (ctx.metadata["stream_message_id"] as? String) ?: (streamedMsg["id"] as? String) ?: ""
                callbacks.onStreamEnd(ctx, msgId)
            }

            postProcessResult(ctx, callbacks, result)
            return result
        }

        // 错误处理
        if (ctx.error != null) {
            val errorContent = ctx.finalContent.ifEmpty { ctx.error ?: "未知错误" }
            val assistantMessage = mapOf(
                "role" to "assistant",
                "content" to errorContent,
                "error" to true,
                "id" to (callbacks.resolveAssistantMessageId(ctx) ?: UUID.randomUUID().toString()),
                "timestamp" to Instant.now().toString()
            )
            callbacks.saveAssistantMessage(ctx, assistantMessage)
            callbacks.onAssistantMessageSaved(ctx, assistantMessage)
            callbacks.sendResponse(ctx, assistantMessage)

            val result = PipelineResult(
                finalContent = errorContent,
                assistantMessage = assistantMessage,
                error = ctx.error,
                metadata = ctx.metadata.toMap()
            )
            postProcessResult(ctx, callbacks, result)
            return result
        }

        // 非流式：构建 assistant_message
        val assistantMessage = mutableMapOf<String, Any>(
            // swipes：重抽时沿用原消息 id，UI 才能就地替换而不是追加一条重复气泡
            "id" to (callbacks.resolveAssistantMessageId(ctx) ?: UUID.randomUUID().toString()),
            "role" to "assistant",
            "content" to ctx.finalContent,
            "timestamp" to Instant.now().toString(),
            "sender" to ((ctx.metadata["group_speaker_name"] as? String)?.takeIf { it.isNotBlank() } ?: "AI")
        )
        if (ctx.finalReasoning.isNotBlank()) assistantMessage["reasoning_content"] = ctx.finalReasoning

        // 添加工具调用历史（用于「继续」功能）
        if (ctx.toolTrace.isNotEmpty()) {
            assistantMessage["tool_call_history"] = ctx.toolTrace
            assistantMessage["can_continue"] = true
        }

        // 保存历史
        callbacks.saveAssistantMessage(ctx, assistantMessage)
        callbacks.onAssistantMessageSaved(ctx, assistantMessage)

        if (ctx.metadata["companion_question_added"] == true) assistantMessage["content"] = ctx.finalContent

        // 发送回复
        callbacks.sendResponse(ctx, assistantMessage)

        val result = PipelineResult(
            finalContent = ctx.finalContent,
            assistantMessage = assistantMessage,
            toolTrace = ctx.toolTrace,
            canContinue = ctx.toolTrace.isNotEmpty(),
            stoppedPrematurely = ctx.stoppedPrematurely,
            usage = ctx.usage,
            error = ctx.error,
            metadata = ctx.metadata.toMap()
        )
        postProcessResult(ctx, callbacks, result)
        return result
    }

    /** 后处理：角色运行时 after_turn → 对话审查 → on_response_complete */
    private suspend fun postProcessResult(
        ctx: PipelineContext,
        callbacks: PipelineCallbacks,
        result: PipelineResult
    ) {
        if (ctx.shouldStop() || ctx.stoppedPrematurely) return
        // 静默的内部触发不是用户交互，不能改变角色对用户的情绪、好感和关系状态。
        if (ctx.metadata["skip_character_after_turn"] != true && ctx.metadata[META_FUSED_COMPANION] != true) {
            phaseCharacterRuntimeAfterTurn(ctx, callbacks, result)
            // 对话后审查可能回写关系增量，因此与角色 after_turn 使用同一跳过语义。
            phaseReview(ctx, callbacks, result)
        }

        // on_response_complete
        callbacks.onResponseComplete(ctx, result)
    }

    private fun markStopped(ctx: PipelineContext) {
        ctx.stopped = true
        ctx.stoppedPrematurely = true
        ctx.error = null
        ctx.metadata[AGENT_METADATA_EXIT_REASON] = AgentLoopExitReason.CANCELLED.name
        ctx.metadata[AGENT_METADATA_COMPLETION_VERIFIED] = false
        ctx.finalContent = "【生成已停止 - 工具调用记录已保存，回复「继续」可继续执行】"
    }

    /**
     * Phase 5b: 对话后审查。
     *
     * 使用 RuleReview 对本轮对话进行规则审查，产出评分/记忆/关系增量/剧情更新。
     * 审查结果存入 ctx.metadata 供后续流程使用，不影响主流程。
     */
    private suspend fun phaseReview(
        ctx: PipelineContext,
        callbacks: PipelineCallbacks,
        result: PipelineResult
    ) {
        val identity = callbacks.getCharacterContext(ctx) ?: return
        val turn = ctx.characterTurn ?: return

        try {
            val reviewInput = ReviewInput(
                conversationId = ctx.chatRequest.conversationId,
                characterId = identity.characterId,
                userId = ctx.chatRequest.userId ?: "",
                userMessage = ctx.chatRequest.content,
                assistantMessage = result.finalContent,
                relationshipState = turn.relationship,
                characterState = turn.state,
                plotMode = (ctx.metadata["plot_mode"] as? Boolean) ?: false
            )
            val reviewOutput = getGlobalReviewPipeline().run(reviewInput)
            ctx.metadata["review_output"] = mapOf(
                "scores" to reviewOutput.scores,
                "memory_items" to reviewOutput.memoryItems,
                "relationship_delta" to reviewOutput.relationshipDelta,
                "skipped" to reviewOutput.skipped
            )

            // 关系增量回写（对应原仓库 review pipeline 行为）。
            // 合并顺序：StateMachine → AutoState → review 增量，此处为最后一环。
            if (!reviewOutput.skipped) {
                val d = reviewOutput.relationshipDelta
                val runtime = callbacks.getCharacterRuntime(ctx)
                if (runtime != null) {
                    val applied = runtime.applyRelationshipDelta(
                        characterId = identity.characterId,
                        targetId = identity.targetId.ifEmpty { ctx.chatRequest.userId ?: "local-user" },
                        deltas = mapOf(
                            "affection" to d.affection,
                            "trust" to d.trust,
                            "familiarity" to d.familiarity,
                            "dependency" to d.dependency,
                            "security" to d.security,
                            "jealousy" to d.jealousy
                        )
                    )
                    if (applied) com.nekobot.app.data.local.LocalLogger.i(TAG, R.string.log_pipe_review_delta_written, d)
                }
            }
        } catch (e: Exception) {
            com.nekobot.app.data.local.LocalLogger.w(TAG, R.string.log_pipe_review_error, e.message, throwable = e)
        }
    }

    // ------------------------------------------------------------------
    // 角色运行时 after_turn
    // ------------------------------------------------------------------

    private suspend fun phaseCharacterRuntimeAfterTurn(
        ctx: PipelineContext,
        callbacks: PipelineCallbacks,
        result: PipelineResult
    ) {
        val runtime = callbacks.getCharacterRuntime(ctx) ?: return
        val identity = callbacks.getCharacterContext(ctx) ?: return
        val turn = ctx.characterTurn ?: return

        try {
            runtime.afterTurn(ctx.chatRequest, result.finalContent, turn,
                sceneTurn = ctx.sceneTurn,
                allowSharedMemory = ctx.metadata[META_COMPANION_MEMORY] != true)
        } catch (e: Exception) {
            com.nekobot.app.data.local.LocalLogger.w(TAG, R.string.log_pipe_after_turn_error, e.message, throwable = e)
        }
    }

    // ------------------------------------------------------------------
    // 辅助方法
    // ------------------------------------------------------------------

    /** 从模型响应中提取追踪信息（model_id / model_name / model_actual_name / failover_events） */
    private fun extractModelTrace(ctx: PipelineContext, response: Map<String, Any>) {
        (response["_model_id"] as? String)?.let { ctx.metadata["model_id"] = it }
        (response["_model_name"] as? String)?.let { ctx.metadata["model_name"] = it }
        (response["_model_actual_name"] as? String)?.let { ctx.metadata["model_actual_name"] = it }
        @Suppress("UNCHECKED_CAST")
        (response["_failover_events"] as? List<Map<String, Any>>)?.let { ctx.metadata["failover_events"] = it }
    }

    /** 判断附件是否像图片 */
    private fun looksLikeImage(att: Map<String, Any>): Boolean {
        val attType = (att["type"] as? String ?: "").lowercase()
        val attName = (att["name"] as? String ?: (att["filename"] as? String) ?: "").lowercase()
        if (attType.startsWith("image/")) return true
        val imageExt = setOf(".jpg", ".jpeg", ".png", ".gif", ".bmp", ".webp", ".svg")
        val ext = if ("." in attName) "." + attName.substringAfterLast(".") else ""
        return ext in imageExt
    }

    /** 判断附件是否为文本类型 */
    private fun isTextType(attType: String, attName: String): Boolean {
        if (attType in TEXT_MIME_TYPES) return true
        val ext = if ("." in attName) "." + attName.substringAfterLast(".").lowercase() else ""
        return ext in TEXT_EXTENSIONS
    }

    /** 判断附件是否为文档类型 */
    private fun isDocumentType(attType: String, attName: String): Boolean {
        if (attType in DOCUMENT_MIME_TYPES) return true
        val docExt = setOf(".pdf", ".docx", ".doc", ".xlsx", ".xls", ".pptx", ".ppt")
        val ext = if ("." in attName) "." + attName.substringAfterLast(".").lowercase() else ""
        return ext in docExt
    }
}

// ============================================================================
// 全局单例
// ============================================================================

/** 全局 AIPipeline 单例 */
internal fun attachImagesToLatestUserMessage(
    messages: List<Map<String, Any>>,
    imageUrls: List<String>
): List<Map<String, Any>> {
    if (imageUrls.isEmpty()) return messages
    val userIndex = messages.indexOfLast { it["role"] == "user" }
    if (userIndex < 0) return messages

    val message = messages[userIndex]
    val text = message["content"] as? String ?: return messages
    val content = buildList<Map<String, Any>> {
        text.takeIf { it.isNotBlank() }?.let { add(mapOf("type" to "text", "text" to it)) }
        imageUrls.forEach { imageUrl ->
            add(mapOf("type" to "image_url", "image_url" to mapOf("url" to imageUrl)))
        }
    }
    return messages.mapIndexed { index, item ->
        if (index == userIndex) item.toMutableMap().apply { put("content", content) } else item
    }
}

// ============================================================================
// system 提示词：稳定核 / 动态尾
// ============================================================================

/**
 * 每轮都会变化的提示词段 key。
 *
 * 这些段包含时间、待办、目标、按当前消息检索出的记忆/知识、世界书命中结果等，
 * 内容随轮次变化。它们会被挪到 system 的**最后一条**消息里，前面的稳定核保持
 * 逐字节不变——这样提示词缓存（Anthropic 的 `cache_control` 断点、
 * OpenAI/DeepSeek 的自动前缀缓存）才能命中，而不是每轮全量重算。
 */
internal val VOLATILE_SYSTEM_PROMPT_KEYS: Set<String> = setOf(
    AGENT_ENV_PROMPT_KEY,
    AGENT_TODOS_PROMPT_KEY,
    AGENT_GOAL_PROMPT_KEY,
    AGENT_SPEC_PROMPT_KEY,
    GLOBAL_AGENT_MEMORY_PROMPT_KEY,
    "knowledge.rag",
    "real_time.continuity",
    "character.circadian",
    "plot.real_time_sync",
    "memory_fs.context",
    "memory_fs_context",
    "companion.recall"
)

/** system 提示词拆分结果。 */
internal data class SystemPromptSplit(
    /** 稳定核：角色设定、行为规则、工具说明等逐轮不变的内容。 */
    val stable: String,
    /** 动态尾：时间、待办、检索结果等每轮可能变化的内容。 */
    val volatile: String,
    /** 完整文本（等于 stable + volatile），用于落库与调试展示。 */
    val composed: String
) {
    /**
     * 实际写入消息列表的 system 文本。
     *
     * 稳定核永远在前；动态尾只在非空时追加，保证没有动态内容时消息形状与旧版一致。
     */
    val systemTexts: List<String>
        get() = buildList {
            if (stable.isNotBlank()) add(stable)
            if (volatile.isNotBlank()) add(volatile)
            if (isEmpty()) add("")
        }
}

/**
 * 把已经拼好的 system 段拆成"稳定核 + 动态尾"。
 *
 * @param baseParts 角色卡基础提示词等前缀段（视为稳定）
 * @param items 提示词栈注入项（已按优先级排序）
 * @param fused 陪伴模式：注入项按原文渲染，不加 `## key` 标题
 */
internal fun splitSystemItems(
    baseParts: List<String>,
    items: List<PromptStack.PromptInjection>,
    fused: Boolean
): SystemPromptSplit {
    val stableItems = items.filter { it.key !in VOLATILE_SYSTEM_PROMPT_KEYS }
    val volatileItems = items.filter { it.key in VOLATILE_SYSTEM_PROMPT_KEYS }
    val stable = (baseParts + stableItems.map { PromptStack.renderItem(it, fused) })
        .filter { it.isNotBlank() }
        .joinToString("\n\n")
    val volatile = volatileItems.map { PromptStack.renderItem(it, fused) }
        .filter { it.isNotBlank() }
        .joinToString("\n\n")
    val composed = listOf(stable, volatile).filter { it.isNotBlank() }.joinToString("\n\n")
    return SystemPromptSplit(stable = stable, volatile = volatile, composed = composed)
}

val aiPipeline = AIPipeline()
