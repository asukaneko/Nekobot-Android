package com.nekobot.app.data.local.ai

import android.util.Log
import com.nekobot.app.data.local.META_INHERIT_CHARACTER
import com.nekobot.app.data.local.shouldInjectWorldBooks
import java.time.Instant
import kotlinx.coroutines.launch
import com.nekobot.app.R

/**
 * 角色运行时引擎，对应原仓库 nbot/character/runtime.py。
 *
 * CharacterRuntime 是角色模拟的编排中心，负责：
 * - before_turn: 读取角色卡/状态/关系/记忆，分析信号，生成 ReactionPlan，编译提示词
 * - after_turn: 更新情绪/关系，写入事件，抽取记忆
 *
 * 不直接处理 HTTP / Socket / UI，仅依赖统一请求对象和抽象存储接口。
 *
 * @param profileRepo 角色卡仓库
 * @param stateRepo 状态仓库
 * @param relationshipRepo 关系仓库
 * @param memoryService 记忆服务（可空，阶段4实现）
 * @param worldBookStore 世界书存储（可空，本地模式可复用现有 Room 世界书）
 */
class CharacterRuntime(
    private val profileRepo: ProfileRepository? = null,
    private val stateRepo: CharacterStateRepository? = null,
    private val relationshipRepo: RelationshipRepository? = null,
    private val memoryService: MemoryService? = null,
    private val worldBookStore: WorldBookStore? = null,
    private val autoState: AutoState? = null,
    private val memoryFS: MemoryFS? = null,
    private val snapshotRepo: StateSnapshotRepository? = null,
    private val onAchievementProgress: ((
        com.nekobot.app.data.local.AchievementManager.Target.Metric,
        Long
    ) -> Unit)? = null
) {

    companion object {
        private const val TAG = "CharacterRuntime"

        /** 单条世界书条目进入提示词的字符上限，超出部分截断。 */
        private const val WORLD_BOOK_MAX_ENTRY_CHARS = 2000

        /** 本轮所有世界书条目进入提示词的总字符上限。 */
        private const val WORLD_BOOK_MAX_TOTAL_CHARS = 6000
    }

    /** 世界书存储接口 */
    interface WorldBookStore {
        /** 按角色 ID 和用户消息匹配世界书条目 */
        suspend fun match(
            characterId: String,
            userMessage: String,
            state: CharacterState?,
            relationship: RelationshipState?,
            scopeId: String,
            recentMessages: List<Map<String, String>>
        ): List<WorldBookMatch>
    }

    /**
     * 世界书条目注入位置，取值与酒馆 `position` 字段兼容。
     *
     * - before_char / after_char：拼进基础提示词，分别在角色卡定义之前 / 之后；
     * - before_an / after_an：作为独立 system 段落在提示词末尾（Author's Note 锚点位置）；
     * - at_depth：按 [WorldBookMatch.depth] 插入到对话末尾往前第 N 条消息之前。
     */
    object Position {
        const val BEFORE_CHAR = "before_char"
        const val AFTER_CHAR = "after_char"
        const val BEFORE_AN = "before_an"
        const val AFTER_AN = "after_an"
        const val AT_DEPTH = "at_depth"

        /** 归一化历史数据与酒馆卡里的驼峰 / 下划线写法；未知值按 UI 默认值 before_char 处理。 */
        fun normalize(raw: String?): String =
            when (raw?.trim()?.lowercase()?.replace("_", "")) {
                "beforechar" -> BEFORE_CHAR
                "afterchar" -> AFTER_CHAR
                "beforean" -> BEFORE_AN
                "afteran" -> AFTER_AN
                "atdepth", "depth" -> AT_DEPTH
                else -> BEFORE_CHAR
            }
    }

    /** 世界书匹配结果 */
    data class WorldBookMatch(
        val content: String,
        val comment: String = "",
        val priority: Int = 0,
        /** 注入位置，见 [Position]。 */
        val position: String = Position.BEFORE_CHAR,
        /** position = at_depth 时，从对话末尾往前数的插入深度（0 = 最后一条消息之后）。 */
        val depth: Int = 4,
        /** 同位置条目之间的排序键（insertion_order 升序）。 */
        val insertionOrder: Int = 0
    )

    /** 需要按消息深度插入到 history 中的世界书段落。 */
    data class WorldBookDepthInjection(
        val content: String,
        /** 从对话末尾往前数的插入深度（0 = 最后一条消息之后）。 */
        val depth: Int,
        val insertionOrder: Int
    )

    /**
     * 每轮对话前的角色模拟编排。
     *
     * 1. 读取角色卡
     * 2. 读取/创建角色运行时状态
     * 3. 读取/创建关系状态
     * 4. 检索相关记忆
     * 5. 分析用户输入信号
     * 6. 生成反应计划
     * 7. 世界书关键词匹配
     * 8. 编译提示词
     *
     * @param chatRequest 聊天请求
     * @param identity 角色身份标识
     * @param recentMessages 最近消息列表（用于世界书多源召回）
     * @return CharacterTurnContext 本轮所有角色上下文
     */
    suspend fun beforeTurn(
        chatRequest: ChatRequest,
        identity: CharacterIdentity,
        recentMessages: List<Map<String, String>> = emptyList(),
        allowSharedMemory: Boolean = true,
        fusedCompanion: Boolean = false,
        sceneTurn: SceneTurn? = null,
        characterLife: com.nekobot.app.data.model.CharacterLife? = null,
        cardMacros: com.nekobot.app.data.model.CardMacros? = null
    ): CharacterTurnContext {
        // 1. 读取角色卡
        val original = getProfile(identity)
        val profile = if (cardMacros == null || fusedCompanion) original else original.copy(
            description = cardMacros.render(original.description),
            basicInfo = cardMacros.render(original.basicInfo),
            personality = cardMacros.render(original.personality),
            scenario = cardMacros.render(original.scenario),
            firstMessage = cardMacros.render(original.firstMessage),
            exampleDialogues = cardMacros.render(original.exampleDialogues),
            responseFormat = cardMacros.render(original.responseFormat),
            rules = original.rules.map(cardMacros::render),
            systemPrompt = cardMacros.render(original.systemPrompt)
        )

        // 2. 读取或创建状态
        val state = getOrCreateState(identity, profile)
        ensureCurrentActivity(state)
        sceneTurn?.history = recentMessages.takeLast(8)
        // 旧心跳把内部计时和动作直接放进了场景。仅投影本轮有效动作，场景栏的明确设定优先。
        val current = if (characterLife == null) state else state.copy(scene = state.scene.toMutableMap().apply {
            keys.removeAll { it.startsWith("life_sim_") }
            if (get("activity_source") == "heartbeat_ai") {
                remove("current_activity")
                remove("activity_source")
            }
            if (characterLife.enabled) characterLife.fields[com.nekobot.app.data.model.LifeField.ACTIVITY]
                ?.let { put("current_activity", it) }
        })
        val projected = sceneTurn?.project(current) ?: current

        // 3. 读取或创建关系
        val relationship = getOrCreateRelationship(identity, profile)

        // 4. 检索记忆
        val memories = if (allowSharedMemory) searchMemories(identity, chatRequest.content) else emptyList()

        // 5. 分析信号
        val signals = SignalAnalyzer.analyze(chatRequest.content, projected, relationship)

        // 6. 生成反应计划
        val plan = ReactionPlanner.plan(profile, projected, relationship, memories, signals, chatRequest.content)

        // 7. 世界书匹配。Agent 是通用工具会话，即使意外绑定了角色也不注入世界书；
        //    开启「继承完整角色能力」的 Agent 会话例外（按角色会话处理）。
        val worldBookEntries = if (
            shouldInjectWorldBooks(
                chatRequest.metadata["session_mode"] as? String,
                chatRequest.metadata[META_INHERIT_CHARACTER] == true
            )
        ) {
            matchWorldBooks(
                identity,
                chatRequest.content,
                projected,
                relationship,
                recentMessages
            )
        } else {
            emptyList()
        }

        // 8. 编译提示词
        val promptStack = PromptStack()
        buildCharacterInjections(
            stack = promptStack,
            profile = profile,
            state = if (fusedCompanion) null else projected,
            relationship = if (fusedCompanion) null else relationship,
            memories = memories,
            plan = if (fusedCompanion) null else plan,
            // META_FUSED_COMPANION 来自 session.companionMode，与单会话独白显示使用同一模式字段。
            companionMode = fusedCompanion
        )
        if (sceneTurn != null && sceneTurn.initial.locked.isNotEmpty()) {
            promptStack.add("character.scene_locks",
                "以下场景字段由玩家锁定，保持当前值，不自行改变：" + com.google.gson.Gson().toJson(sceneTurn.initial.locked),
                priority = PromptStack.Priority.CHARACTER_STATE)
        }
        // 世界书注入。按 score 排序后的条目总量可能远超上下文预算：
        // 单条截断 + 总量封顶，避免几本设定集把对话历史挤出去。
        // P1-2：position 生效——before_char / after_char 进基础提示词，
        // before_an / after_an 作为独立 system 段，at_depth 交给管线按消息深度插入。
        val worldBookBlocks = selectWorldBookBlocks(worldBookEntries)
        val beforeCharText = joinWorldBookBlocks(worldBookBlocks.filter {
            it.match.position == Position.BEFORE_CHAR
        })
        val afterCharText = joinWorldBookBlocks(worldBookBlocks.filter {
            it.match.position == Position.AFTER_CHAR
        })
        val beforeAnText = joinWorldBookBlocks(worldBookBlocks.filter {
            it.match.position == Position.BEFORE_AN
        })
        val afterAnText = joinWorldBookBlocks(worldBookBlocks.filter {
            it.match.position == Position.AFTER_AN
        })
        // 未设置 position 的历史条目默认落在 after_char，保持升级前的相对顺序不变。
        val atDepthInjections = worldBookBlocks
            .filter { it.match.position == Position.AT_DEPTH }
            .sortedWith(compareBy({ it.match.depth }, { it.match.insertionOrder }))
            .map { WorldBookDepthInjection(content = it.text, depth = it.match.depth, insertionOrder = it.match.insertionOrder) }

        if (beforeAnText.isNotBlank()) {
            promptStack.add("world_book.before_an", beforeAnText, priority = PromptStack.Priority.WORLD_BOOK)
        }
        if (afterAnText.isNotBlank()) {
            promptStack.add("world_book.after_an", afterAnText, priority = PromptStack.Priority.WORLD_BOOK + 1)
        }
        if (characterLife?.enabled == true) {
            promptStack.add("character.life_sim", LifeSimulator.prompt(characterLife),
                priority = PromptStack.Priority.CHARACTER_MEMORIES, scope = "turn")
        }
        // MemoryFS 结构化记忆注入（按类别分组：【用户人格】【角色人格】等）
        if (allowSharedMemory && memoryFS != null) {
            try {
                val memoryContext = memoryFS.buildPromptContext(
                    characterId = identity.characterId,
                    targetId = identity.targetId,
                    conversationId = chatRequest.conversationId,
                    includeLife = characterLife == null
                )
                if (memoryContext.isNotBlank()) {
                    promptStack.add("memory_fs", memoryContext, priority = PromptStack.Priority.CHARACTER_MEMORIES)
                }
            } catch (e: Exception) {
                com.nekobot.app.data.local.LocalLogger.w(TAG, R.string.log_crun_memoryfs_inject_failed, e.message)
            }
        }

        // 应用会话级禁用注入项（从 chatRequest.metadata 读取）
        @Suppress("UNCHECKED_CAST")
        val disabledKeys = (chatRequest.metadata["disabled_prompt_keys"] as? List<String>) ?: emptyList()
        if (disabledKeys.isNotEmpty()) {
            promptStack.disableKeys(disabledKeys)
        }

        val promptText = if (fusedCompanion) buildBasePrompt(profile.copy(exampleDialogues = ""), "", "") else promptStack.render(
            basePrompt = buildBasePrompt(profile, beforeCharText, afterCharText)
        )
        if (fusedCompanion) {
            promptStack.add("world_book.before_char", beforeCharText, priority = PromptStack.Priority.WORLD_BOOK)
            promptStack.add("world_book.after_char", afterCharText, priority = PromptStack.Priority.WORLD_BOOK)
            atDepthInjections.forEachIndexed { i, entry ->
                promptStack.add("world_book.depth.$i", entry.content, priority = PromptStack.Priority.WORLD_BOOK)
            }
            if (disabledKeys.isNotEmpty()) promptStack.disableKeys(disabledKeys)
        }

        return CharacterTurnContext(
            profile = profile,
            state = state,
            relationship = relationship,
            memories = memories,
            signals = signals,
            plan = plan,
            promptText = promptText,
            worldBookEntries = worldBookEntries,
            worldBookDepthInjections = if (fusedCompanion) emptyList() else atDepthInjections,
            promptStackItems = promptStack.getItems()
        )
    }

    /**
     * 每轮对话后的状态更新。
     *
     * 1. 应用状态变化（状态机）
     * 2. 保存状态和关系
     * 3. 记忆抽取（如配置）
     *
     * @param chatRequest 聊天请求
     * @param finalContent AI 回复文本
     * @param turnContext before_turn 返回的上下文
     */
    suspend fun afterTurn(
        chatRequest: ChatRequest,
        finalContent: String,
        turnContext: CharacterTurnContext,
        allowSharedMemory: Boolean = true,
        sceneTurn: SceneTurn? = null
    ) {
        val oldState = turnContext.state
        val oldRelationship = turnContext.relationship

        // 应用状态变化
        val (newState, newRelationship) = StateMachine.apply(
            oldState = oldState,
            oldRelationship = oldRelationship,
            signals = turnContext.signals as? UserSignals,
            plan = turnContext.plan,
            userMessage = chatRequest.content,
            assistantMessage = finalContent
        )

        // 保存状态
        stateRepo?.save(newState)
        relationshipRepo?.save(newRelationship)
        com.nekobot.app.data.local.LocalLogger.i(TAG, R.string.log_crun_afterturn_saved, newState.mood, newState.energy, newRelationship.affection, newRelationship.trust)

        // 更新 turnContext 中的状态（供后续流程使用）
        turnContext.state = newState
        if (sceneTurn != null) sceneTurn.result = sceneTurn.initial.advance(null, newState.mood)
        turnContext.relationship = newRelationship

        // AutoState：LLM 驱动的状态评估（每 2 轮一次）
        var triggerType = "state_machine"
        var qualityScores: Map<String, Float>? = null
        if (autoState != null) {
            try {
                val (aiState, aiRel, updated) = autoState.updateStateFromRecentTurns(
                    sceneTurn = sceneTurn,
                    profile = turnContext.profile,
                    state = newState,
                    relationship = newRelationship,
                    userMessage = chatRequest.content,
                    assistantMessage = finalContent,
                    metadata = chatRequest.metadata,
                    conversationId = chatRequest.conversationId
                )
                if (updated) {
                    stateRepo?.save(aiState)
                    relationshipRepo?.save(aiRel)
                    turnContext.state = aiState
                    turnContext.relationship = aiRel
                    triggerType = "auto_state"
                    qualityScores = autoState.getQualityScores(
                        characterId = turnContext.profile.id.ifEmpty { turnContext.profile.name },
                        targetId = aiRel.targetId,
                        conversationId = chatRequest.conversationId
                    ).takeIf { it.isNotEmpty() }
                    com.nekobot.app.data.local.LocalLogger.i(TAG, R.string.log_crun_astate_applied, aiState.mood, aiState.moodIntensity, aiState.energy)
                } else {
                    com.nekobot.app.data.local.LocalLogger.d(TAG, R.string.log_crun_astate_not_updated)
                }
            } catch (e: Exception) {
                com.nekobot.app.data.local.LocalLogger.w(TAG, R.string.log_crun_astate_failed, e.message, throwable = e)
            }
        }

        relationshipRepo?.let { repo ->
            val highAffectionCharacterCount = repo.countCharactersAtOrAboveAffection(90)
            onAchievementProgress?.invoke(
                com.nekobot.app.data.local.AchievementManager.Target.Metric.HIGH_AFFECTION_CHARACTERS,
                highAffectionCharacterCount.toLong()
            )
        }

        // 写入状态历史快照（供「状态历程」界面呈现随时间演变，并保留本轮对话原文供底部回放）
        if (snapshotRepo != null) {
            try {
                snapshotRepo.append(
                    sessionId = turnContext.state.scopeId,
                    state = turnContext.state,
                    relationship = turnContext.relationship,
                    qualityScores = qualityScores,
                    triggerType = triggerType,
                    userMessage = chatRequest.content,
                    assistantMessage = finalContent
                )
                com.nekobot.app.data.local.LocalLogger.d(TAG, R.string.log_crun_snapshot_written, triggerType, qualityScores != null)
            } catch (e: Exception) {
                com.nekobot.app.data.local.LocalLogger.w(TAG, R.string.log_crun_snapshot_failed, e.message, throwable = e)
            }
        }

        // 记忆抽取：异步执行，不阻塞 afterTurn 主流程，也不受 viewModelScope 生命周期影响
        // （记忆抽取含 3 次 LLM 重试，可能耗时 30-60 秒，不应因用户退出聊天界面而被取消）
        if (allowSharedMemory && memoryService != null) {
            val response = ChatResponse(finalContent = finalContent)
            val capturedRequest = chatRequest
            val capturedTurn = turnContext
            com.nekobot.app.ServiceContainer.applicationScope.launch {
                try {
                    memoryService.extractIfNeeded(capturedRequest, response, capturedTurn)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    // applicationScope 不会被 UI 生命周期取消，仅在 app 进程结束时取消
                    com.nekobot.app.data.local.LocalLogger.w(TAG, R.string.log_crun_memory_extract_cancelled, e.message)
                } catch (e: Exception) {
                    com.nekobot.app.data.local.LocalLogger.w(TAG, R.string.log_crun_memory_extract_failed, e.message, throwable = e)
                }
            }
        }
    }

    /**
     * 应用对话审查产出的关系增量并保存（对应原仓库 review pipeline 的关系回写）。
     *
     * 合并顺序为「先 StateMachine → 再 AutoState → 再 review 增量」，此方法为链路最后一环。
     * 读取最新持久化的关系（避免覆盖 AutoState 结果），叠加增量后钳制在 0~100 并保存。
     *
     * @param characterId 角色 ID
     * @param targetId 目标（用户）ID
     * @param deltas 六维增量映射（affection/trust/familiarity/dependency/security/jealousy）
     * @return 是否有实际变更并已保存
     */
    suspend fun applyRelationshipDelta(
        characterId: String,
        targetId: String,
        deltas: Map<String, Int>
    ): Boolean {
        val repo = relationshipRepo ?: return false
        if (deltas.values.all { it == 0 }) return false

        val current = repo.get(characterId, targetId) ?: return false
        fun clamp(base: Int, key: String) = (base + (deltas[key] ?: 0)).coerceIn(0, 100)

        val updated = current.copy(
            affection = clamp(current.affection, "affection"),
            trust = clamp(current.trust, "trust"),
            familiarity = clamp(current.familiarity, "familiarity"),
            dependency = clamp(current.dependency, "dependency"),
            security = clamp(current.security, "security"),
            jealousy = clamp(current.jealousy, "jealousy"),
            updatedAt = Instant.now().toString()
        )
        // 无实际变化则跳过保存
        if (updated == current) return false

        repo.save(updated)
        com.nekobot.app.data.local.LocalLogger.i(TAG, R.string.log_crun_review_delta_written, deltas, updated.affection, updated.trust)
        // 成就触发：统计好感度达到 90 的不同角色数量。
        val highAffectionCharacterCount = repo.countCharactersAtOrAboveAffection(90)
        onAchievementProgress?.invoke(
            com.nekobot.app.data.local.AchievementManager.Target.Metric.HIGH_AFFECTION_CHARACTERS,
            highAffectionCharacterCount.toLong()
        )
        return true
    }

    // ==================== 内部方法 ====================

    private suspend fun getProfile(identity: CharacterIdentity): CharacterProfile {
        profileRepo?.let { repo ->
            repo.getById(identity.characterId)?.let { return it }
        }
        // 回退：返回空角色卡
        return CharacterProfile(id = identity.characterId)
    }

    private suspend fun getOrCreateState(identity: CharacterIdentity, profile: CharacterProfile): CharacterState {
        stateRepo?.let { repo ->
            repo.get(identity.characterId, identity.scopeId)?.let { return it }
        }
        // 创建初始状态：优先读取角色卡 initial_state 中的 mood/mood_intensity/energy
        // lastActiveAt 留空：首次对话时 real_time.continuity 会判定为 first_contact，
        // 与原仓库 build_current_real_time_context(previous_turn_time="") 行为一致。
        val now = Instant.now().toString()
        val init = profile.initialState
        val mood = (init["mood"] as? String)?.takeIf { it.isNotBlank() } ?: "平静"
        val moodIntensity = (init["mood_intensity"] as? Number)?.toFloat()
            ?: init["mood_intensity"]?.toString()?.toFloatOrNull()
            ?: 0.5f
        val energy = (init["energy"] as? Number)?.toInt()
            ?: init["energy"]?.toString()?.toIntOrNull()
            ?: 70
        return CharacterState(
            characterId = identity.characterId,
            scopeId = identity.scopeId,
            mood = mood,
            moodIntensity = moodIntensity.coerceIn(0f, 1f),
            energy = energy.coerceIn(0, 100),
            lastActiveAt = "",
            updatedAt = now
        )
    }

    private suspend fun getOrCreateRelationship(identity: CharacterIdentity, profile: CharacterProfile): RelationshipState {
        val storageTargetId = identity.relationshipTargetId.ifBlank { identity.targetId }
        relationshipRepo?.let { repo ->
            repo.get(identity.characterId, storageTargetId)?.let { return it }

            // 旧版本按角色 + 用户全局存储。已有会话首次打开时复制为会话级状态，避免升级后丢失关系进度。
            if (storageTargetId != identity.targetId) {
                repo.get(identity.characterId, identity.targetId)?.let { legacy ->
                    val migrated = legacy.copy(
                        characterId = identity.characterId,
                        targetId = storageTargetId,
                        updatedAt = Instant.now().toString()
                    )
                    repo.save(migrated)
                    return migrated
                }
            }
        }
        // 从角色卡初始状态读取关系初值
        val now = Instant.now().toString()
        return relationshipStateFromInitial(
            characterId = identity.characterId,
            targetId = storageTargetId,
            initialState = profile.initialState,
            updatedAt = now
        )
    }

    private suspend fun searchMemories(identity: CharacterIdentity, content: String): List<CharacterMemory> {
        memoryService?.let { return it.search(identity, content, limit = 8) }
        return emptyList()
    }

    private suspend fun matchWorldBooks(
        identity: CharacterIdentity,
        userMessage: String,
        state: CharacterState,
        relationship: RelationshipState,
        recentMessages: List<Map<String, String>>
    ): List<WorldBookMatch> {
        worldBookStore?.let {
            return it.match(
                identity.characterId,
                userMessage,
                state,
                relationship,
                identity.scopeId,
                recentMessages
            )
        }
        return emptyList()
    }

    /** 确保状态中有当前活动信息 */
    private fun ensureCurrentActivity(state: CharacterState) {
        if (state.scene.isEmpty()) {
            state.scene = mapOf("current_activity" to "待机")
        }
    }

    /**
     * 构建基础提示词（角色卡编译）。
     *
     * 世界书按 position 参与排序：`before_char` 段跟在角色卡 systemPrompt 之后、
     * 角色定义之前；`after_char` 段追加在角色定义末尾。
     * 这样用户自己写的 system prompt 始终位于最前面（最强约束），角色定义前后各有 lore。
     */
    private fun buildBasePrompt(
        profile: CharacterProfile,
        beforeCharText: String = "",
        afterCharText: String = ""
    ): String {
        val parts = mutableListOf<String>()

        // systemPrompt 优先
        if (profile.systemPrompt.isNotBlank()) {
            parts.add(profile.systemPrompt)
        }

        // 世界书 before_char：插在角色定义之前
        if (beforeCharText.isNotBlank()) {
            parts.add(beforeCharText)
        }

        // 角色描述。酒馆卡片的核心内容就在 description 里（导入卡时 basicInfo/personality
        // 往往是空的），此前该字段只用于列表展示、从不进提示词。
        if (profile.description.isNotBlank()) {
            parts.add("【角色描述】\n${profile.description}")
        }

        // 基本信息
        if (profile.basicInfo.isNotBlank()) {
            parts.add("【基本信息】\n${profile.basicInfo}")
        }
        // 性格
        if (profile.personality.isNotBlank()) {
            parts.add("【性格】\n${profile.personality}")
        }
        // 场景
        if (profile.scenario.isNotBlank()) {
            parts.add("【场景】\n${profile.scenario}")
        }
        // 对话示例
        if (profile.exampleDialogues.isNotBlank()) {
            parts.add("【对话示例】\n${profile.exampleDialogues}")
        }
        // 回复格式
        if (profile.responseFormat.isNotBlank()) {
            parts.add("【回复格式】\n${profile.responseFormat}")
        }
        // 规则
        if (profile.rules.isNotEmpty()) {
            parts.add("【规则】\n${profile.rules.joinToString("\n")}")
        }

        // 世界书 after_char：追加在角色定义之后
        if (afterCharText.isNotBlank()) {
            parts.add(afterCharText)
        }

        return parts.joinToString("\n\n")
    }

    /** 已通过字符预算筛选的一条世界书段落。 */
    private data class WorldBookBlock(val match: WorldBookMatch, val text: String)

    /**
     * 按匹配顺序（score 降序）施加单条 / 总量字符预算。
     *
     * 保持匹配器的相对顺序，超出预算的条目被丢弃，保证分数更高的条目优先进入上下文；
     * 命中结果为空时不产出任何段落。
     */
    private fun selectWorldBookBlocks(entries: List<WorldBookMatch>): List<WorldBookBlock> {
        if (entries.isEmpty()) return emptyList()
        val blocks = mutableListOf<WorldBookBlock>()
        var totalChars = 0
        for (entry in entries) {
            val content = entry.content.trim()
            if (content.isEmpty()) continue
            val truncated = if (content.length > WORLD_BOOK_MAX_ENTRY_CHARS) {
                content.take(WORLD_BOOK_MAX_ENTRY_CHARS) + "…"
            } else {
                content
            }
            val block = if (entry.comment.isNotEmpty()) "[${entry.comment}]\n$truncated" else truncated
            if (totalChars + block.length > WORLD_BOOK_MAX_TOTAL_CHARS) continue
            blocks.add(WorldBookBlock(entry, block))
            totalChars += block.length
        }
        return blocks
    }

    /**
     * 同一注入位置内的段落拼接。
     *
     * 排序键为 insertion_order 升序，其次 priority 升序——insertion_order 默认 0，
     * 因此未编辑过排序的条目仍保持「匹配分数 / 优先级」的既有相对顺序。
     */
    private fun joinWorldBookBlocks(blocks: List<WorldBookBlock>): String {
        if (blocks.isEmpty()) return ""
        val ordered = blocks.sortedWith(
            compareBy({ it.match.insertionOrder }, { it.match.priority })
        )
        return ordered.joinToString("\n\n") { it.text }
    }
}
