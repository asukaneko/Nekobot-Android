package com.nekobot.app.data.repository

import com.nekobot.app.data.model.CharacterLife
import com.nekobot.app.data.model.BenchmarkModel
import com.nekobot.app.data.model.BenchmarkRound
import com.nekobot.app.data.model.BenchmarkScene
import com.nekobot.app.data.model.LifeJournal
import com.nekobot.app.data.model.LifeClock
import com.nekobot.app.data.model.RoleplayScene
import com.nekobot.app.data.model.SceneView
import app.lianxu.independent.RoleLink
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.nekobot.app.ServiceContainer
import com.nekobot.app.data.local.LocalRepository
import com.nekobot.app.data.local.HomeQuickChatBinding
import com.nekobot.app.data.local.HomeRelationSnapshot
import com.nekobot.app.data.local.AgentLiveContextUsage
import com.nekobot.app.data.local.ai.ContextUsageBreakdown
import com.nekobot.app.data.local.ai.LocalSandboxCommandResult
import com.nekobot.app.data.local.ai.LocalSandboxStatus
import com.nekobot.app.data.local.ai.terminal.LocalTerminalSession
import com.nekobot.app.data.local.ai.RealtimeAgentToolRuntime
import com.nekobot.app.data.local.ai.RealtimeModelConfig
import com.nekobot.app.data.local.ai.toRealtimeModelConfig
import com.nekobot.app.data.local.WebDavTransferReporter
import com.nekobot.app.data.model.WebDavTransferProgress
import com.nekobot.app.data.local.LocalWebDavBackupManager
import com.nekobot.app.data.local.NbotConfigImporter
import com.nekobot.app.data.local.PrefsManager
import com.nekobot.app.data.local.DownloadedSkillPackage
import com.nekobot.app.data.local.SkillPackageDownloader
import com.nekobot.app.data.local.validateSkillNameValue
import com.nekobot.app.data.local.db.LocalAiModelEntity
import com.nekobot.app.data.local.db.LocalAgentRunEntity
import com.nekobot.app.data.local.db.LocalMessageEntity
import com.nekobot.app.data.local.db.LocalMessageImageEntity
import com.nekobot.app.data.local.ai.ImageGenerationReference
import com.nekobot.app.data.local.ai.ModelPricingCatalog
import com.nekobot.app.data.local.db.LocalSessionEntity
import com.nekobot.app.data.local.StickerImport
import com.nekobot.app.data.local.db.LocalStickerEntity
import com.nekobot.app.data.model.ApiResult
import com.nekobot.app.data.model.ApiKey
import com.nekobot.app.data.model.ApiKeyRequest
import com.nekobot.app.data.model.AiConfig
import com.nekobot.app.data.model.BindCharacterRequest
import com.nekobot.app.data.model.Channel
import com.nekobot.app.data.model.ChannelPreset
import com.nekobot.app.data.model.ChannelRequest
import com.nekobot.app.data.model.CharacterPreset
import com.nekobot.app.data.model.ConfigExportRequest
import com.nekobot.app.data.model.RandomCharacterIdea
import com.nekobot.app.data.model.CreateSessionRequest
import com.nekobot.app.data.model.Hook
import com.nekobot.app.data.model.HookExecutionLog
import com.nekobot.app.data.model.HookRequest
import com.nekobot.app.data.model.KnowledgeDocument
import com.nekobot.app.data.model.KnowledgeDocumentRequest
import com.nekobot.app.data.model.KnowledgeSearchRequest
import com.nekobot.app.data.model.KnowledgeSearchResult
import com.nekobot.app.data.model.KnowledgeStats
import com.nekobot.app.data.model.LoginToken
import com.nekobot.app.data.model.LoginTokenRequest
import com.nekobot.app.data.model.LoginTokenResponse
import com.nekobot.app.data.model.McpServer
import com.nekobot.app.data.model.McpServerRequest
import com.nekobot.app.data.model.Message
import com.nekobot.app.data.model.MessageFavoriteRequest
import com.nekobot.app.data.model.MessagePage
import com.nekobot.app.data.model.MessageFilterConfig
import com.nekobot.app.data.model.MessageFilterRule
import com.nekobot.app.data.model.MessageFilterRuleRequest
import com.nekobot.app.data.model.PlotBranchRequest
import com.nekobot.app.data.model.PlotChoiceData
import com.nekobot.app.data.model.PlotEdgeData
import com.nekobot.app.data.model.PlotGraphData
import com.nekobot.app.data.model.PlotNodeData
import com.nekobot.app.data.model.PlotRollbackRequest
import com.nekobot.app.data.model.PlotSelectRequest
import com.nekobot.app.data.model.PlotSwitchRequest
import com.nekobot.app.data.model.PlotToggleRequest
import com.nekobot.app.data.model.Session
import com.nekobot.app.data.model.SessionCacheStats
import com.nekobot.app.data.model.Skill
import com.nekobot.app.data.model.SkillInstallRequest
import com.nekobot.app.data.model.SkillRequest
import com.nekobot.app.data.model.SkillZipExport
import com.nekobot.app.data.model.SttTranscribeResponse
import com.nekobot.app.data.model.SwitchStateRequest
import com.nekobot.app.data.model.SwitchToggleResponse
import com.nekobot.app.data.model.TaskItem
import com.nekobot.app.data.model.TaskRequest
import com.nekobot.app.data.model.TokenRankings
import com.nekobot.app.data.model.TokenStats
import com.nekobot.app.data.model.Tool
import com.nekobot.app.data.model.ToolRequest
import com.nekobot.app.data.model.TtsPreviewRequest
import com.nekobot.app.data.model.TtsPreviewResponse
import com.nekobot.app.data.model.TtsVoice
import com.nekobot.app.data.model.UpdateSessionRequest
import com.nekobot.app.data.model.WebDavBackupRequest
import com.nekobot.app.data.model.WebDavConfig
import com.nekobot.app.data.model.WebDavTestRequest
import com.nekobot.app.data.model.Workflow
import com.nekobot.app.data.model.WorkflowRequest
import com.nekobot.app.data.model.WorldBook
import com.nekobot.app.data.model.WorldBookEntry
import com.nekobot.app.data.model.WorldBookEntryRequest
import com.nekobot.app.data.model.WorldBookMatchDiagnostic
import com.nekobot.app.data.model.WorldBookRequest
import com.nekobot.app.data.remote.RealtimeEvent
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MultipartBody
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.RequestBody.Companion.toRequestBody

/** 会话导入结果：成功数、失败数、错误明细。 */
data class SessionImportResult(
    val imported: Int,
    val failed: Int,
    val errors: List<String>
) {
    val isSuccess: Boolean get() = imported > 0
}

data class CharacterDeleteApproval(val id:String,val profile:String?,val link:RoleLink?)

/**
 * 统一仓库：根据 [PrefsManager.appMode] 分发到本地或远程实现。
 *
 * UI 层只调用本类，无需感知当前模式。
 * 服务器模式直接转发到 [NekobotRepository]；本地模式转发到 [LocalRepository]。
 *
 * 注意：本地模式不支持所有远程接口（如 tokenStats/logs/gateway 等），
 * 这些方法在本地模式下会返回空结果。
 */
class UnifiedRepository(
    private val prefs: PrefsManager,
    private val remote: NekobotRepository,
    private val local: LocalRepository,
    private val appContext: android.content.Context? = null
) {
    private val gson = Gson()
    private val isLocal: Boolean get() = prefs.isLocalMode
    private val skillPackageDownloader = SkillPackageDownloader()
    fun observeLifeJournal(id: String, characterId: String): Flow<LifeJournal?> =
        if (isLocal) local.observeLifeJournal(id, characterId) else kotlinx.coroutines.flow.flowOf(null)

    suspend fun readLife(id: String): CharacterLife? = if (isLocal) local.readLife(id) else null

    suspend fun configureLife(id: String, enabled: Boolean, clock: LifeClock) {
        check(isLocal)
        local.configureLife(id, enabled, clock)
    }

    suspend fun advanceLife(id: String, hours: Int): Boolean = isLocal && local.advanceLife(id, hours)

    fun observeScene(id: String): Flow<SceneView?> =
        if (isLocal) local.scenes.observe(id) else kotlinx.coroutines.flow.flowOf(null)

    suspend fun editScene(view: SceneView, scene: RoleplayScene): Boolean =
        isLocal && local.scenes.edit(view, scene)

    suspend fun sceneHistory(id: String): List<RoleplayScene> =
        if (isLocal) local.scenes.history(id) else emptyList()

    private val localWebDav by lazy {
        LocalWebDavBackupManager(
            requireNotNull(appContext) { "本地 WebDAV 备份需要应用上下文" },
            prefs
        )
    }

    /** 启动时迁移独立于 Room 的本地敏感配置。 */
    fun migrateLocalSecurePreferences() {
        if (appContext != null) localWebDav.migrateStoredSecrets()
    }

    // ==================== 认证 ====================

    suspend fun login(username: String, password: String): Resource<*> =
        if (isLocal) Resource.Success(Unit) else remote.login(username, password)

    suspend fun logout(): Resource<Unit> =
        if (isLocal) Resource.Success(Unit) else remote.logout()

    fun isLoggedIn(): Boolean = prefs.isLoggedIn

    fun logoutLocal() = prefs.clearAuth()

    // ==================== 会话 ====================

    suspend fun listSessions(): Resource<List<Session>> =
        if (isLocal) Resource.Success(local.listSessions()) else remote.listSessions()

    suspend fun listSessionSummaries(): Resource<List<Session>> =
        if (isLocal) Resource.Success(local.listSessionSummaries()) else remote.listSessions()

    /** 服务器列表由原接口提供；本地列表在数据库完成筛选和分页。 */
    suspend fun listLocalSessionPage(query: com.nekobot.app.data.model.SessionListQuery): com.nekobot.app.data.model.SessionListPage? =
        if (isLocal) local.listSessionPage(query) else null

    suspend fun createSession(req: CreateSessionRequest): Resource<Session> =
        if (isLocal) {
            try { Resource.Success(local.createSession(req)) }
            catch (e: com.nekobot.app.data.local.CompanionCreationException) {
                Resource.Error(ServiceContainer.getString(e.messageRes))
            }
        } else remote.createSession(req)

    /**
     * 新建临时 Agent 会话。
     *
     * 临时会话只在当前进程内存在：不保存聊天记录、不使用全局 Agent 记忆，
     * 也不参与自动记忆 / 自动命名；结束会话或重启应用后自动清除。
     */
    suspend fun createTemporarySession(name: String): Resource<Session> =
        if (isLocal) {
            try {
                Resource.Success(
                    local.createSession(
                        req = CreateSessionRequest(
                            name = name,
                            sessionMode = "agent",
                            systemPrompt = "",
                            firstMessage = "",
                            senderName = "Agent",
                            characterId = "",
                            userId = prefs.username.takeIf { it.isNotBlank() }
                        ),
                        temporary = true
                    )
                )
            } catch (e: com.nekobot.app.data.local.CompanionCreationException) {
                Resource.Error(ServiceContainer.getString(e.messageRes))
            }
        } else {
            Resource.Error(ServiceContainer.getString(com.nekobot.app.R.string.temporary_session_local_only))
        }

    suspend fun companionCreationEligibility(characterId: String?) = local.companionCreationEligibility(characterId)

    suspend fun getSession(id: String): Resource<Session> =
        if (isLocal) {
            local.getSession(id)?.let { Resource.Success(it) } ?: Resource.Error("会话不存在")
        } else remote.getSession(id)

    /** 仅详情和角色状态面板需要快照，普通会话刷新不额外查表。 */
    suspend fun getSessionWithRuntimeState(id: String): Resource<Session> {
        val result = getSession(id)
        if (!isLocal || result !is Resource.Success || result.data.characterRuntimeSnapshot != null) return result
        val snapshot = local.getLatestStateSnapshot(id) ?: return result
        return Resource.Success(result.data.copy(characterRuntimeSnapshot = snapshot))
    }

    data class SessionTtsModel(val id: String, val name: String, val provider: String)

    suspend fun sessionTtsModels(): Resource<List<SessionTtsModel>> =
        if (isLocal) {
            Resource.Success(local.listModelsByPurpose("tts").map { model ->
                SessionTtsModel(model.id, model.name, model.ttsProvider.ifBlank {
                    model.provider?.takeIf { it.isNotBlank() } ?: model.protocol
                })
            })
        } else {
            remote.listAiModels().mapData { models ->
                models.orEmpty().filter { it.purpose == "tts" && it.enabled != false }.mapNotNull { model ->
                    val id = model.id ?: return@mapNotNull null
                    SessionTtsModel(id, model.name ?: model.model ?: id,
                        model.ttsProvider?.takeIf { it.isNotBlank() } ?: model.provider ?: model.protocol ?: "openai")
                }
            }
        }

    suspend fun updateSession(id: String, req: UpdateSessionRequest): Resource<Session> =
        updateSessionInternal(id, req).also { if (it is Resource.Success) ServiceContainer.notifySessionChanged(id) }

    private suspend fun updateSessionInternal(id: String, req: UpdateSessionRequest): Resource<Session> =
        if (isLocal) {
            // 本地模式：proactive_chat / tts_config 以 JSON 字符串形式存入 Room
            local.updateSession(
                id = id,
                name = req.name,
                systemPrompt = req.systemPrompt,
                favorite = req.favorite,
                pinned = req.pinned,
                tags = req.tags,
                plotMode = req.plotMode,
                plotRealTimeSync = req.plotRealTimeSync,
                plotChoiceStyle = req.plotChoiceStyle,
                plotOutline = req.plotOutline,
                userPersona = req.userPersona,
                personaMacros = req.personaMacros,
                characterIds = req.characterIds,
                autoStateInterval = req.autoStateInterval,
                autoNameInterval = req.autoNameInterval,
                disabledPromptKeys = req.disabledPromptKeys,
                isPublic = req.isPublic,
                proactiveChat = req.proactiveChat?.toString(),
                ttsConfig = req.ttsConfig?.toString(),
                shareConfig = req.shareConfig?.toString(),
                archived = req.archived,
                inheritCharacter = req.inheritCharacter,
                inheritCharacterGreeting = req.inheritCharacterGreeting,
                longConversationEnabled = req.longConversationEnabled,
                delayReplyEnabled = req.delayReplyEnabled,
                delayReplyDelaySeconds = req.delayReplyDelaySeconds,
                updateListTitle = req.updateListTitle
            )
            local.getSession(id)?.let { Resource.Success(it) } ?: Resource.Error("会话不存在")
        } else remote.updateSession(id, req)

    suspend fun deleteSession(id: String): Resource<Unit> =
        if (isLocal) { local.deleteSession(id); Resource.Success(Unit) } else remote.deleteSession(id)

    suspend fun executeSandboxCommand(
        sessionId: String,
        command: String,
    ): LocalSandboxCommandResult =
        if (isLocal) {
            local.executeSandboxCommand(sessionId, command)
        } else {
            LocalSandboxCommandResult(
                command = command,
                output = "",
                exitCode = -1,
                durationMs = 0L,
                timedOut = false,
                error = "沙箱终端目前仅在本地模式可用",
            )
        }

    fun stopSandboxCommand(sessionId: String) {
        if (isLocal) local.stopSandboxCommand(sessionId)
    }

    /** 读取 Linux 沙箱状态（rootfs 安装情况、占用空间、镜像文件实际内容）。 */
    suspend fun sandboxEnvironment(sessionId: String?): Resource<Map<String, String>> =
        if (isLocal) local.sandboxEnvironment(sessionId) else localNotSupported("Linux 沙盒")

    suspend fun saveSandboxEnvironment(sessionId: String?, values: Map<String, String>): Resource<Map<String, String>> =
        if (isLocal) local.saveSandboxEnvironment(sessionId, values) else localNotSupported("Linux 沙盒")

    suspend fun sandboxStatus(): Resource<LocalSandboxStatus> =
        if (isLocal) {
            local.sandboxStatus()?.let { Resource.Success(it) } ?: Resource.Error("沙箱状态不可用")
        } else {
            localNotSupported("Linux 沙盒")
        }

    /** 把设置里的 apk / pip / npm 镜像源写入沙箱 rootfs。 */
    suspend fun applySandboxMirrors(): Resource<LocalSandboxStatus> =
        if (isLocal) {
            local.applySandboxMirrors()?.let { Resource.Success(it) } ?: Resource.Error("写入镜像源失败")
        } else {
            localNotSupported("Linux 沙盒")
        }

    /** 重置沙箱 rootfs（删除已安装软件与 /root 数据，恢复随 APK 附带的初始镜像）。 */
    suspend fun resetSandboxRootfs(): Resource<LocalSandboxStatus> =
        if (isLocal) {
            local.resetSandboxRootfs()?.let { Resource.Success(it) } ?: Resource.Error("重置沙箱失败")
        } else {
            localNotSupported("Linux 沙盒")
        }

    /** 取得当前 Agent 会话的交互式沙箱终端（真 PTY），仅本地模式可用。 */
    internal suspend fun sandboxTerminal(sessionId: String): LocalTerminalSession? =
        if (isLocal) local.sandboxTerminal(sessionId) else null

    /** 结束会话的交互终端（删除会话或用户重启终端时调用），仅本地模式可用。 */
    fun stopSandboxTerminal(sessionId: String) {
        if (isLocal) local.stopSandboxTerminal(sessionId)
    }

    /**
     * 导入会话：本地模式写入 Room；远程模式透传给后端 /api/sessions/import。
     *
     * 兼容本地导出（{session, messages}）与 nekobot 远程导出（{type:"nbot_session_export", sessions:[...]}）格式，
     * 远程模式会把本地导出格式归一化为后端期望的 {sessions:[...]} 结构（messages 内嵌进 session）。
     */
    suspend fun importSessions(payload: JsonElement): Resource<SessionImportResult> =
        if (isLocal) {
            Resource.Success(local.importSessions(payload))
        } else {
            val body = normalizeForRemoteImport(payload)
            when (val res = remote.importSessions(body)) {
                is Resource.Success -> {
                    val resultObj = res.data?.takeIf { it.isJsonObject }?.asJsonObject
                    val imported = resultObj?.get("imported")?.takeIf { it.isJsonPrimitive }?.asInt ?: 0
                    val failed = resultObj?.get("failed")?.takeIf { it.isJsonPrimitive }?.asInt ?: 0
                    val errors = resultObj?.getAsJsonArray("errors")?.mapNotNull { e ->
                        e.takeIf { it.isJsonObject }?.asJsonObject?.toString()
                    } ?: emptyList()
                    Resource.Success(SessionImportResult(imported, failed, errors))
                }
                is Resource.Error -> res
                is Resource.Loading -> res
            }
        }

    /**
     * 远程模式导入预处理：把本地导出格式归一化为后端 /api/sessions/import 期望的结构。
     * - {type:"nbot_session_export", sessions:[...]} 或 {sessions:[...]} → 原样透传
     * - {session:{...}, messages:[...]} → 合并 messages 到 session，包装为 {sessions:[session]}
     * - 单个 session 对象 → 包装为 {sessions:[obj]}
     */
    private fun normalizeForRemoteImport(payload: JsonElement): JsonElement {
        if (!payload.isJsonObject) return payload
        val obj = payload.asJsonObject
        // 已是后端接受的格式，直接透传
        val typeEl = obj.get("type")
        if (obj.has("sessions") ||
            (typeEl?.isJsonPrimitive == true && typeEl.asString == "nbot_session_export")
        ) {
            return payload
        }
        // 本地导出格式 {session, messages} → 合并 messages 到 session
        val sessionEl = obj.get("session")
        if (sessionEl?.isJsonObject == true) {
            val sessionObj = sessionEl.asJsonObject.deepCopy()
            val msgs = obj.getAsJsonArray("messages")
            if (msgs != null) {
                sessionObj.add("messages", msgs)
            }
            return JsonObject().apply {
                add("sessions", JsonArray().apply { add(sessionObj) })
            }
        }
        // 单个 session 对象 → 包装
        return JsonObject().apply {
            add("sessions", JsonArray().apply { add(obj) })
        }
    }

    suspend fun listMessages(id: String): Resource<List<Message>> =
        if (isLocal) Resource.Success(local.listMessages(id)) else remote.listMessages(id)

    suspend fun searchMessages(query: String, limit: Int = 60): Resource<List<Message>> =
        if (isLocal) Resource.Success(local.searchMessages(query, limit)) else Resource.Success(emptyList())

    fun readGlobalAgentMemory() = local.readGlobalAgentMemory()
    fun globalAgentMemoryVersions() = local.globalAgentMemoryVersions()
    fun saveGlobalAgentMemory(content: String, expected: String) = local.saveGlobalAgentMemory(content, expected)
    fun restoreGlobalAgentMemoryVersion(id: String, expected: String) = local.restoreGlobalAgentMemoryVersion(id, expected)
    fun undoGlobalAgentMemory(expected: String) = local.undoGlobalAgentMemory(expected)

    suspend fun listWorkspaceSearchEntries(sessionIds: List<String>) =
        if (isLocal) local.listWorkspaceSearchEntries(sessionIds) else emptyList()

    /**
     * 聊天界面分页：取最近的一页消息（升序）。
     *
     * 本地模式走 Room 游标分页，超大会话（数万条导入历史）不会一次性载入全集；
     * 服务器模式使用后端游标分页，旧后端返回数组时自动回退到缓存切片。
     */
    suspend fun listRecentMessages(id: String, limit: Int): Resource<MessagePage> =
        if (isLocal) Resource.Success(local.listRecentMessages(id, limit))
        else remote.listRecentMessages(id, limit)

    /** 聊天界面分页：取 [beforeMessageId] 之前（更早）的一页消息（向上滚动加载）。 */
    suspend fun listMessagesBefore(
        id: String,
        beforeMessageId: String,
        limit: Int
    ): Resource<MessagePage> =
        if (isLocal) Resource.Success(local.listMessagesBefore(id, beforeMessageId, limit))
        else remote.listMessagesBefore(id, beforeMessageId, limit)

    suspend fun addMessage(id: String, content: String): Resource<Message> =
        if (isLocal) Resource.Success(local.addMessage(id, "user", content)) else remote.addMessage(id, content)

    /** 保存由 Live/Reatime 等外部生成链路产生的指定角色消息。 */
    suspend fun addConversationMessage(
        id: String,
        role: String,
        content: String,
        sender: String? = null
    ): Resource<Message> = if (isLocal) {
        Resource.Success(local.addMessage(id, role, content, sender))
    } else {
        remote.addMessage(id, content, role, sender)
    }

    suspend fun deleteMessage(id: String, messageId: String): Resource<Unit> =
        if (isLocal) { local.deleteMessage(id, messageId); Resource.Success(Unit) } else remote.deleteMessage(id, messageId)

    /**
     * swipes：切换一条助手消息当前展示的候选回复。
     *
     * 候选表是本地实现（服务端消息由服务端管理，不参与候选记录），
     * 因此服务器模式返回错误而不是静默失败——UI 只在本模式从未出现候选时调用它。
     */
    suspend fun selectMessageVariant(messageId: String, index: Int): Resource<Message> =
        if (isLocal) {
            val updated = local.selectMessageVariant(messageId, index)
            if (updated == null) Resource.Error("候选不存在") else Resource.Success(updated)
        } else {
            Resource.Error("服务器模式暂不支持候选切换")
        }

    /**
     * 更新单条消息正文（编辑消息但**不**重新生成）。
     *
     * 远程模式复用 `PUT /api/sessions/{id}/messages/{messageId}`，且显式传
     * `truncate_after = false`，避免服务端按默认语义截断后续消息。
     */
    suspend fun updateMessageContent(
        id: String,
        messageId: String,
        content: String
    ): Resource<Unit> = if (isLocal) {
        local.updateMessageContent(id, messageId, content)
        Resource.Success(Unit)
    } else {
        remote.updateMessageContent(id, messageId, content)
    }

    /**
     * 更新消息正文并截断其后的全部历史。
     *
     * 服务器模式：一次 `PUT /api/sessions/{id}/messages/{messageId}`（`truncate_after = true`）即可，
     * 取代此前「反向逐条 DELETE」——后者中途失败会留下半截会话。
     * 本地模式：仍走本地级联删除（软删除），返回被删消息数量由调用方自行处理。
     */
    suspend fun updateMessageContentAndTruncate(
        id: String,
        messageId: String,
        content: String
    ): Resource<Unit> = if (isLocal) {
        local.updateMessageContent(id, messageId, content)
        Resource.Success(Unit)
    } else {
        remote.updateMessageContentAndTruncate(id, messageId, content)
    }

    suspend fun clearMessages(id: String): Resource<Unit> =
        if (isLocal) { local.clearMessages(id); Resource.Success(Unit) } else {
            remote.clearMessages(id).also { if (it is Resource.Success) remote.invalidateMessageCache(id) }
        }

    /** 会话级聊天模型顺序；远程服务尚未提供对应接口。 */
    suspend fun getSessionChatModels(id: String): Resource<com.nekobot.app.data.model.SessionChatModels> =
        sessionChatModelsResult { local.getSessionChatModels(id) }

    suspend fun getDraftChatModels(workspaceSetId: String?) =
        sessionChatModelsResult { local.getDraftChatModels(workspaceSetId) }

    suspend fun setSessionChatModel(id: String, modelId: String?): Resource<com.nekobot.app.data.model.SessionChatModels> =
        sessionChatModelsResult { local.setSessionChatModel(id, modelId) }

    private suspend fun sessionChatModelsResult(
        block: suspend () -> com.nekobot.app.data.model.SessionChatModels
    ): Resource<com.nekobot.app.data.model.SessionChatModels> = try {
        if (isLocal) Resource.Success(block())
        else Resource.Error(ServiceContainer.getString(com.nekobot.app.R.string.chat_model_update_failed))
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        Resource.Error(ServiceContainer.getString(com.nekobot.app.R.string.chat_model_update_failed))
    }

    /**
     * 本地模式：返回 Flow<RealtimeEvent>（流式聊天）；
     * 服务器模式：返回 null（调用方走 Socket）。
     *
     * @param attachments 附件列表（每项含 type/name/path 等，本地模式用于图片视觉识别）
     */
    suspend fun chatStream(
        id: String,
        message: String,
        attachments: List<Map<String, Any>> = emptyList(),
        reasoningEffort: com.nekobot.app.data.model.ReasoningEffort = com.nekobot.app.data.model.ReasoningEffort.NONE,
        pendingUserMessages: (() -> List<String>)? = null,
        batchedUserMessages: List<String> = emptyList()
    ): Flow<RealtimeEvent>? {
        if (!isLocal) return null
        val model = local.getRoutedModel(id, message, attachments) ?: return null
        // 启用角色运行时的会话走 Pipeline，否则走旧流程
        return local.chatWithPipeline(
            id, message, model, attachments,
            reasoningEffort = reasoningEffort,
            pendingUserMessages = pendingUserMessages,
            batchedUserMessages = batchedUserMessages
        )
    }

    /**
     * 本地模式：直接走旧流程（不启用角色运行时）；
     * 服务器模式：返回 null（调用方走 Socket）。
     */
    suspend fun chatStreamLegacy(id: String, message: String): Flow<RealtimeEvent>? {
        if (!isLocal) return null
        val model = local.getRoutedModel(id, message) ?: return null
        return local.chat(id, message, model)
    }

    /** 本地 Agent 从最后一个持久化安全检查点恢复；服务器模式不适用。 */
    suspend fun resumeAgentRunStream(
        id: String,
        reasoningEffort: com.nekobot.app.data.model.ReasoningEffort =
            com.nekobot.app.data.model.ReasoningEffort.NONE,
        pendingUserMessages: (() -> List<String>)? = null
    ): Flow<RealtimeEvent>? = if (isLocal) {
        local.resumeAgentRun(id, reasoningEffort, pendingUserMessages)
    } else {
        null
    }

    suspend fun discardAgentRun(id: String) {
        if (isLocal) local.discardAgentRun(id)
    }

    /** 服务器模式：走 HTTP chat 接口（同时 Socket 推送流式分片）。 */
    suspend fun chat(
        id: String,
        message: String,
        attachments: List<Map<String, Any>> = emptyList(),
        reasoningEffort: com.nekobot.app.data.model.ReasoningEffort = com.nekobot.app.data.model.ReasoningEffort.NONE
    ): Resource<ApiResult> =
        if (isLocal) Resource.Success(local.apiResultOk()) else remote.chat(id, message, attachments, reasoningEffort)

    /**
     * 重新生成。本地模式返回 Flow，服务器模式返回 null（走 HTTP + Socket）。
     */
    suspend fun regenerateStream(
        id: String,
        messageId: String?,
        reasoningEffort: com.nekobot.app.data.model.ReasoningEffort = com.nekobot.app.data.model.ReasoningEffort.NONE
    ): Flow<RealtimeEvent>? {
        if (!isLocal) return null
        val model = local.getRoutedModel(id, "重新生成上一条回复") ?: return null
        return local.regenerate(id, messageId, model, reasoningEffort)
    }

    suspend fun regenerate(
        id: String,
        messageId: String? = null,
        reasoningEffort: com.nekobot.app.data.model.ReasoningEffort = com.nekobot.app.data.model.ReasoningEffort.NONE
    ): Resource<ApiResult> =
        if (isLocal) Resource.Success(local.apiResultOk()) else remote.regenerate(id, messageId, reasoningEffort)

    /** 定向重抽（仅本地模式）：按用户指定要求重写目标回复，旧版保留为 swipes 候选。 */
    suspend fun directedRerollStream(
        id: String,
        messageId: String,
        instruction: String,
        reasoningEffort: com.nekobot.app.data.model.ReasoningEffort = com.nekobot.app.data.model.ReasoningEffort.NONE
    ): Flow<RealtimeEvent>? {
        if (!isLocal) return null
        val model = local.getRoutedModel(id, instruction) ?: return null
        return local.directedReroll(id, messageId, instruction, model, reasoningEffort)
    }

    /** 续写（仅本地模式）：紧接目标回复末尾生成，并合并写回同一消息气泡。 */
    suspend fun continueWritingStream(
        id: String,
        messageId: String,
        reasoningEffort: com.nekobot.app.data.model.ReasoningEffort = com.nekobot.app.data.model.ReasoningEffort.NONE
    ): Flow<RealtimeEvent>? {
        if (!isLocal) return null
        val model = local.getRoutedModel(id, "续写角色回复") ?: return null
        return local.continueWriting(id, messageId, model, reasoningEffort)
    }

    /** 角色卡试聊（仅本地模式）：纯内存提示词与历史流式生成，不写入任何会话或消息表。 */
    fun streamCharacterTrial(
        draft: com.nekobot.app.data.model.CharacterPreset,
        historyTurns: List<Pair<String, String>>,
        userInput: String,
        reasoningEffort: com.nekobot.app.data.model.ReasoningEffort = com.nekobot.app.data.model.ReasoningEffort.NONE,
        requestTag: String? = null
    ): Flow<RealtimeEvent>? {
        if (!isLocal) return null
        return local.streamCharacterTrial(draft, historyTurns, userInput, reasoningEffort, requestTag)
    }

    fun cancelStatelessRequests(requestTag: String) {
        if (isLocal) local.cancelStatelessRequests(requestTag)
    }

    /**
     * 重新生成开场白。本地模式返回 Flow，服务器模式返回 null（走 HTTP regenerate）。
     */
    suspend fun regenerateGreetingStream(
        id: String,
        reasoningEffort: com.nekobot.app.data.model.ReasoningEffort = com.nekobot.app.data.model.ReasoningEffort.NONE
    ): Flow<RealtimeEvent>? {
        if (!isLocal) return null
        val model = local.getRoutedModel(id, "重新生成开场白") ?: return null
        return local.regenerateGreeting(id, model, reasoningEffort)
    }

    suspend fun regenerateGreeting(
        id: String,
        messageId: String? = null,
        reasoningEffort: com.nekobot.app.data.model.ReasoningEffort = com.nekobot.app.data.model.ReasoningEffort.NONE
    ): Resource<ApiResult> =
        if (isLocal) Resource.Success(local.apiResultOk()) else remote.regenerate(id, messageId, reasoningEffort)

    suspend fun stopGeneration(id: String): Resource<ApiResult> {
        return if (isLocal) {
            local.stopGeneration(id)
            Resource.Success(local.apiResultOk())
        } else remote.stopGeneration(id)
    }

    /** 本地 Agent 命令授权；服务器模式由 SocketManager 处理。 */
    fun isYoloEnabled(sessionId: String): Boolean =
        isLocal && local.isYoloEnabled(sessionId)

    fun setYoloEnabled(sessionId: String, enabled: Boolean) {
        if (isLocal) local.setYoloEnabled(sessionId, enabled)
    }

    /** 从本地子代理进度卡片直接暂停或终止后台任务。 */
    suspend fun pauseSubagentTask(sessionId: String, taskId: String): Boolean =
        isLocal && local.pauseSubagentTask(sessionId, taskId)

    suspend fun killSubagentTask(sessionId: String, taskId: String): Boolean =
        isLocal && local.killSubagentTask(sessionId, taskId)

    /** 会话 Agent 工具集选择；仅本地模式有效。 */

    /** 工具大类目录：id → 包含的工具 id 列表。 */
    fun toolCategories(): List<Pair<String, List<String>>> =
        if (isLocal) local.toolCategories() else emptyList()

    /** 某会话当前启用的工具 id 集合（null 表示未自定义且未设置默认，全部启用）。 */
    fun enabledSessionToolIds(sessionId: String): Set<String>? =
        if (isLocal) local.enabledSessionToolIds(sessionId) else null

    /** 某会话是否单独自定义过工具集（未自定义时跟随「新会话默认工具集」）。 */
    fun isSessionToolSetCustomized(sessionId: String): Boolean =
        isLocal && local.isSessionToolSetCustomized(sessionId)

    /** 某会话某大类是否整体启用。 */
    fun isSessionCategoryEnabled(sessionId: String, categoryId: String): Boolean =
        isLocal && local.isSessionCategoryEnabled(sessionId, categoryId)

    /** 某会话某单个工具是否启用。 */
    fun isSessionToolEnabled(sessionId: String, toolId: String): Boolean =
        isLocal && local.isSessionToolEnabled(sessionId, toolId)

    /** 切换某会话某大类的整体启用状态。 */
    fun setSessionCategoryEnabled(sessionId: String, categoryId: String, enabled: Boolean) {
        if (isLocal) local.setSessionCategoryEnabled(sessionId, categoryId, enabled)
    }

    /** 切换某会话某单个工具的启用状态。 */
    fun setSessionToolEnabled(sessionId: String, toolId: String, enabled: Boolean) {
        if (isLocal) local.setSessionToolEnabled(sessionId, toolId, enabled)
    }

    /** 恢复某会话工具集：有默认工具集时恢复为默认，否则恢复为全部启用。 */
    fun resetSessionToolSet(sessionId: String) {
        if (isLocal) local.resetSessionToolSet(sessionId)
    }

    /** 「新会话默认工具集」当前启用集合；null 表示未设置默认（全部启用）。 */
    fun defaultSessionToolIds(): Set<String>? =
        if (isLocal) local.defaultSessionToolIds() else null

    /** 切换「新会话默认工具集」中某大类的整体启用状态。 */
    fun setDefaultSessionCategoryEnabled(categoryId: String, enabled: Boolean) {
        if (isLocal) local.setDefaultSessionCategoryEnabled(categoryId, enabled)
    }

    /** 切换「新会话默认工具集」中某单个工具的启用状态。 */
    fun setDefaultSessionToolEnabled(toolId: String, enabled: Boolean) {
        if (isLocal) local.setDefaultSessionToolEnabled(toolId, enabled)
    }

    /** 清除「新会话默认工具集」自定义（新会话恢复为全部工具启用）。 */
    fun resetDefaultSessionToolSet() {
        if (isLocal) local.resetDefaultSessionToolSet()
    }

    /** 默认工具集实际生效的启用集合（含动态大类默认放行的 MCP 工具）。 */
    fun effectiveDefaultSessionToolIds(): Set<String> =
        if (isLocal) local.effectiveDefaultSessionToolIds() else emptySet()

    /** 默认工具集的动态大类（MCP）是否处于默认放行状态。 */
    fun defaultToolSetDynamicOn(): Boolean =
        isLocal && local.defaultToolSetDynamicOn()

    /** 全部工具集模式（自定义在前，内置在后）。 */
    fun toolSetModes(): List<com.nekobot.app.data.local.ai.ToolSetMode> =
        if (isLocal) local.toolSetModes() else emptyList()

    /** 用户自定义的工具集模式。 */
    fun customToolSetModes(): List<com.nekobot.app.data.local.ai.ToolSetMode> =
        if (isLocal) local.customToolSetModes() else emptyList()

    /** 新建或更新自定义模式；返回模式 id（名称为空时返回 null）。 */
    fun saveCustomToolSetMode(
        id: String?,
        name: String,
        toolIds: Set<String>,
        includeDynamic: Boolean
    ): String? = if (isLocal) {
        local.saveCustomToolSetMode(id, name, toolIds, includeDynamic)
    } else {
        null
    }

    /** 重命名自定义模式。 */
    fun renameCustomToolSetMode(id: String, name: String) {
        if (isLocal) local.renameCustomToolSetMode(id, name)
    }

    /** 删除自定义模式。 */
    fun deleteCustomToolSetMode(id: String) {
        if (isLocal) local.deleteCustomToolSetMode(id)
    }

    /** 当前默认工具集匹配到的模式 id；null 表示自定义。 */
    fun defaultToolSetModeId(): String? =
        if (isLocal) local.defaultToolSetModeId() else null

    /** 把某个模式套用为「新会话默认工具集」。 */
    fun applyDefaultToolSetMode(modeId: String) {
        if (isLocal) local.applyDefaultToolSetMode(modeId)
    }

    /** 某会话实际生效的启用集合（含动态大类默认放行的 MCP 工具）。 */
    fun effectiveSessionToolIds(sessionId: String): Set<String> =
        if (isLocal) local.effectiveSessionToolIds(sessionId) else emptySet()

    /** 某会话工具集匹配到的模式 id；会话未自定义时返回 null（跟随默认）。 */
    fun sessionToolSetModeId(sessionId: String): String? =
        if (isLocal) local.sessionToolSetModeId(sessionId) else null

    fun projectToolMode(sessionId: String) = if (isLocal) local.projectToolMode(sessionId) else null

    /** 把某个模式一键套用到指定会话。 */
    fun applySessionToolSetMode(sessionId: String, modeId: String) {
        if (isLocal) local.applySessionToolSetMode(sessionId, modeId)
    }

    fun respondToLocalExecConfirmation(
        requestId: String,
        sessionId: String,
        authorization: com.nekobot.app.data.remote.ExecAuthorization
    ): Boolean = isLocal && local.respondToExecConfirmation(
        requestId = requestId,
        sessionId = sessionId,
        authorization = authorization
    )

    /**
     * 第三方插件安装确认提交；grantedPermissions 为 null 表示拒绝安装。
     * 仅本地模式有效（Agent 安装工作区 ZIP 的路径）。
     */
    fun respondToLocalPluginInstallConfirmation(
        requestId: String,
        sessionId: String,
        grantedPermissions: Set<String>?
    ): Boolean = isLocal && local.respondToPluginInstallConfirmation(
        requestId = requestId,
        sessionId = sessionId,
        grantedPermissions = grantedPermissions
    )

    /** ask_user_question 用户回答提交；仅本地模式有效。 */
    fun respondToAskUserQuestion(
        requestId: String,
        sessionId: String,
        answers: List<com.nekobot.app.data.local.ai.AskUserQuestionAnswer>
    ): Boolean = isLocal && local.respondToAskUserQuestion(
        requestId = requestId,
        sessionId = sessionId,
        answers = answers
    )

    /** ask_user_question 跳过提问；仅本地模式有效。 */
    fun cancelAskUserQuestion(
        requestId: String,
        sessionId: String
    ): Boolean = isLocal && local.cancelAskUserQuestion(
        requestId = requestId,
        sessionId = sessionId
    )

    // ==================== 会话 Fork / 压缩 ====================

    suspend fun forkSession(id: String, messageId: String): Resource<JsonElement> =
        if (isLocal) {
            local.forkSession(id, messageId)?.let {
                Resource.Success(JsonParser.parseString("{\"new_session_id\":\"$it\"}"))
            } ?: Resource.Error("分叉失败")
        } else remote.forkSession(id, messageId)

    suspend fun compressContext(id: String): Resource<JsonElement> {
        if (!isLocal) return remote.compressContext(id)
        val result = try {
            local.compressContext(id)
        } catch (e: Exception) {
            return Resource.Error(e.message ?: "压缩失败")
        }
        result.errorMessage?.let { return Resource.Error(it) }
        val payload = buildString {
            append("{\"success\":true,\"compressed\":${result.compressed}")
            result.archiveSessionId?.let { append(",\"archive_session_id\":\"$it\"") }
            append('}')
        }
        return Resource.Success(JsonParser.parseString(payload))
    }

    /** 从归档会话提取 N 轮对话回到当前会话。 */
    suspend fun restoreFromArchive(id: String, turns: Int): Resource<JsonElement> {
        if (!isLocal) return remote.restoreFromArchive(id, turns)
        val ok = local.restoreFromArchive(id, turns)
        return if (ok) Resource.Success(JsonParser.parseString("{\"success\":true,\"turns\":$turns}"))
        else Resource.Error("提取归档失败：未找到归档会话或无可提取的对话轮")
    }

    /** 本地模式查看归档会话和消息（远程模式由 UI 自行调用 getSession + listMessages）。 */
    suspend fun viewArchive(id: String): Pair<Session?, List<Message>>? =
        if (isLocal) local.viewArchive(id) else null

    // ==================== 提示词栈 / 自定义提示词 ====================

    /** 获取会话的自定义提示词列表 */
    suspend fun getCustomPrompts(id: String): Resource<JsonElement> =
        if (isLocal) {
            val raw = local.getCustomPromptsRaw(id)
            val arrStr = if (raw.isNullOrBlank()) "[]" else raw
            Resource.Success(JsonParser.parseString("{\"success\":true,\"custom_prompts\":$arrStr}"))
        } else remote.getCustomPrompts(id)

    /** 全量更新会话的自定义提示词列表 */
    suspend fun updateCustomPrompts(id: String, customPrompts: List<Map<String, Any>>): Resource<JsonElement> =
        if (isLocal) {
            val arr = gson.toJsonTree(customPrompts).toString()
            local.updateCustomPrompts(id, arr)
            Resource.Success(JsonParser.parseString("{\"success\":true,\"custom_prompts\":$arr}"))
        } else remote.updateCustomPrompts(id, customPrompts)

    // ==================== 角色卡 ====================

    suspend fun listCharacters(): Resource<List<CharacterPreset>> =
        if (isLocal) Resource.Success(local.listCharacters()) else remote.listCharacters()

    suspend fun listCharactersForSessionCreation(): Resource<List<CharacterPreset>> =
        if (isLocal) Resource.Success(local.listCharactersForSessionCreation()) else remote.listCharacters()

    suspend fun countHighAffectionCharacters(threshold: Int = 90): Resource<Int> =
        if (isLocal) {
            Resource.Success(local.countHighAffectionCharacters(threshold))
        } else {
            when (val result = remote.listCharacters()) {
                is Resource.Success -> Resource.Success(
                    result.data.count { character ->
                        character.state
                            ?.get("affection")
                            ?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }
                            ?.asInt
                            ?.let { it >= threshold }
                            ?: false
                    }
                )
                is Resource.Error -> Resource.Error(result.message)
                is Resource.Loading -> Resource.Loading
            }
        }

    suspend fun getCharacter(id: String): Resource<CharacterPreset> =
        if (isLocal) {
            local.getCharacter(id)?.let { Resource.Success(it) } ?: Resource.Error("角色不存在")
        } else remote.getCharacter(id)

    suspend fun createCharacter(req: JsonElement): Resource<CharacterPreset> =
        if (isLocal) {
            val preset = gson.fromJson(req, CharacterPreset::class.java)
            Resource.Success(local.upsertCharacter(preset))
        } else remote.createCharacter(req)

    suspend fun updateCharacter(id: String, req: JsonElement): Resource<CharacterPreset> =
        if (isLocal) {
            val existing = local.getCharacter(id)
            val obj = req.takeIf { it.isJsonObject }?.asJsonObject
            var preset = gson.fromJson(req, CharacterPreset::class.java).copy(id = id)
            if (existing != null) {
                // 编辑页未提交的字段（旧问候等）保留原值；显式提交 alternateGreetings 时允许清空；systemPrompt 在本地模式允许显式修改
                preset = preset.copy(
                    createdAt = existing.createdAt ?: preset.createdAt,
                    greeting = existing.greeting,
                    alternateGreetings = if (obj?.has("alternateGreetings") == true) preset.alternateGreetings else existing.alternateGreetings,
                    state = if (obj?.has("state") == true) preset.state else existing.state,
                    systemPrompt = if (obj?.has("systemPrompt") == true) preset.systemPrompt else existing.systemPrompt
                )
            }
            val result = local.upsertCharacter(preset)
            // 广播角色卡变化：会话列表/聊天页订阅后重新加载，同步立绘
            ServiceContainer.notifyCharacterChanged(id)
            Resource.Success(result)
        } else {
            val result = remote.updateCharacter(id, req)
            if (result is Resource.Success) {
                ServiceContainer.notifyCharacterChanged(id)
            }
            result
        }

    suspend fun deleteCharacter(id:String, approval:CharacterDeleteApproval):Resource<Unit> {
        val profile=if(isLocal) prefs.activeDbName.removeSuffix(".db")+".db" else null
        check(approval.id==id && approval.profile==profile){"资料库已切换，请重新确认"}
        val modelKey = prefs.characterLiveKey(id)
        val result = if(profile!=null) { local.deleteCharacter(id,approval.link,profile);Resource.Success(Unit) }
            else remote.deleteCharacter(id)
        if (result is Resource.Success) {
            val models = prefs.novelLiveModels
            models.bind(modelKey, null)?.let { models.remove(it) }
        }
        return result
    }

    /**
     * AI 生成角色卡：根据自然语言描述生成完整角色卡。
     * - 本地模式：使用激活的本地 AI 模型，未持久化（调用方需再调用 createCharacter 保存）
     * - 服务器模式：调用 /api/personality/ai-generate，未持久化
     * @return 生成的 CharacterPreset
     */
    suspend fun aiGenerateCharacter(
        description: String,
        language: String = com.nekobot.app.data.local.ai.AiOutputLanguage.languageTag(),
        enableWebSearch: Boolean = true,
        onProgress: (com.nekobot.app.data.local.ai.CharacterCardReactProgress) -> Unit = {}
    ): Resource<CharacterPreset> =
        if (isLocal) {
            try {
                Resource.Success(local.aiGenerateCharacter(description, language, enableWebSearch, onProgress))
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                Resource.Error(e.message ?: "AI 生成失败")
            }
        } else if (enableWebSearch && local.hasLocalChatModelsForUtility()) {
            // 服务器模式若本机也配置了聊天模型队列，仍可用客户端 ReAct 联网检索生成，角色保存时走远端 createCharacter
            try {
                Resource.Success(local.aiGenerateCharacter(description, language, true, onProgress))
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                remote.aiGenerateCharacter(description, language)
            }
        } else {
            remote.aiGenerateCharacter(description, language)
        }

    /** 翻译完整角色卡，按当前运行模式使用本地 AI 或服务器 AI。 */
    suspend fun aiTranslateCharacter(
        character: CharacterPreset,
        targetLanguage: String
    ): Resource<CharacterPreset> =
        if (isLocal) {
            try {
                Resource.Success(local.aiTranslateCharacter(character, targetLanguage))
            } catch (e: Exception) {
                Resource.Error(e.message ?: "AI 翻译失败")
            }
        } else remote.aiTranslateCharacter(character, targetLanguage)

    /**
     * 使用 AI 随机生成角色灵感条目（标题 + 描述 + 标签）。
     * 本地模式直接调用 LLM；远程模式当前无对应接口，返回空列表由 UI 回退到内置种子。
     */
    suspend fun generateRandomCharacterIdeas(): Resource<List<RandomCharacterIdea>> =
        if (isLocal) {
            try {
                Resource.Success(local.aiGenerateRandomCharacterIdeas())
            } catch (e: Exception) {
                Resource.Error(e.message ?: "AI 生成失败")
            }
        } else Resource.Success(emptyList())

    /**
     * 首页问候可能引用的角色记忆摘要（单角色会话的融合记忆 + 普通角色会话的记忆）。
     *
     * 只本地模式有数据；服务器模式或读取失败返回空串，由调用方按「无记忆」降级。
     */
    suspend fun homeGreetingMemoryBrief(characterId: String): String =
        if (!isLocal || characterId.isBlank()) "" else runCatching {
            local.homeGreetingMemoryBrief(characterId)
        }.getOrDefault("")

    /**
     * 生成会话页的一句问候语，风格跟随所选角色的角色卡，并结合该角色的记忆。
     *
     * 仅本地模式调用 AI（服务器模式没有通用的单次补全接口，返回错误由 UI 回退到本地候选池），
     * 失败时同样由 UI 回退，不会让首页出现空白。
     */
    suspend fun generateHomeGreeting(
        character: CharacterPreset?,
        periodLabel: String,
        memoryBrief: String = "",
        /** 最近对话与关系状态摘要：[LocalRepository.homeSceneBrief] 的结果。 */
        sceneBrief: String = ""
    ): Resource<String> {
        if (!isLocal) return Resource.Error("home_greeting_unsupported")
        val persona = buildString {
            if (character != null) {
                append("你在扮演角色「").append(character.displayName).append("」。")
                character.personality?.takeIf { it.isNotBlank() }
                    ?.let { append("性格：").append(it.take(300)).append(" ") }
                character.description?.takeIf { it.isNotBlank() }
                    ?.let { append("设定：").append(it.take(500)).append(" ") }
                character.scenario?.takeIf { it.isNotBlank() }
                    ?.let { append("场景：").append(it.take(240)).append(" ") }
            } else {
                append("你是用户手机里的 AI 伙伴 Neko，语气温和、克制，像熟人说话。")
            }
            if (sceneBrief.isNotBlank()) {
                append("\n\n你们最近发生的事与当前关系（用于让问候承接上一次对话，不要复述）：\n")
                append(sceneBrief.take(600))
            }
            if (memoryBrief.isNotBlank()) {
                append("\n\n你记得的、关于用户和你们之间已经发生的事（历史会话记忆）：\n")
                append(memoryBrief)
                append(
                    "\n这些记忆只能用来让问候贴合你们的相处：可以自然带出其中一件具体的小事" +
                        "（称呼、近况、约定、偏好、心情），让它听起来像熟人随口一句；" +
                        "不要罗列、不要逐条复述、不要说出「记得」「根据记忆」这类词，也不要编造记忆里没有的事。"
                )
            }
        }
        val systemPrompt = persona +
            "请用角色本人的口吻写一句 12~22 字的开场问候，像日常对话的开头。" +
            "只输出这一句话：不要引号、不要解释、不要提到 AI 或系统。" +
            com.nekobot.app.data.local.ai.AiOutputLanguage.directive()
        val userPrompt = "现在是$periodLabel。"
        return try {
            val line = local.generateUtilityLine(
                systemPrompt = systemPrompt,
                userPrompt = userPrompt,
                tag = "home_greeting",
                source = "home_greeting"
            )
            if (line.isBlank()) Resource.Error("empty") else Resource.Success(line)
        } catch (e: Exception) {
            Resource.Error(e.message ?: "AI 生成失败")
        }
    }

    // ==================== 首页场景卡 / 轻聊 ====================

    /** 场景开场白的对话素材（最近对话 + 关系状态），仅本地模式有数据。 */
    suspend fun homeSceneBrief(characterId: String): String =
        if (!isLocal || characterId.isBlank()) "" else runCatching {
            local.homeSceneBrief(characterId)
        }.getOrDefault("")

    /**
     * 为首页轻聊绑定会话：单角色会话独占优先，其次接着上次，最后新建场景会话。
     *
     * 仅本地模式可用；服务器模式的首页只保留跳转完整会话的入口。
     */
    suspend fun resolveHomeQuickChatSession(
        characterId: String,
        preferExisting: Boolean,
        openingLine: String
    ): Resource<HomeQuickChatBinding> =
        if (!isLocal) Resource.Error("home_quick_chat_local_only")
        else try {
            Resource.Success(
                local.resolveHomeQuickChatSession(characterId, preferExisting, openingLine)
            )
        } catch (e: com.nekobot.app.data.local.CompanionCreationException) {
            Resource.Error(ServiceContainer.getString(e.messageRes))
        } catch (e: Exception) {
            Resource.Error(e.message ?: "创建会话失败")
        }

    /** 轻聊会话里的用户消息条数（草稿结算用）。 */
    suspend fun countSessionUserMessages(sessionId: String): Int =
        if (!isLocal || sessionId.isBlank()) 0 else runCatching {
            local.countSessionUserMessages(sessionId)
        }.getOrDefault(0)

    /** 该会话最近一轮关系六维与心情；没有快照时返回 null。 */
    suspend fun sessionRelationSnapshot(sessionId: String): HomeRelationSnapshot? =
        if (!isLocal || sessionId.isBlank()) null else runCatching {
            local.sessionRelationSnapshot(sessionId)
        }.getOrNull()

    /** 已保存的剧情选项 JSON（本地模式）。 */
    fun sessionPlotChoices(sessionId: String): String? =
        if (!isLocal) null else runCatching { local.getPlotChoices(sessionId) }.getOrNull()

    /**
     * 结算首页轻聊草稿。
     *
     * [keep] = true 表示保留会话（展开为完整会话或已经聊过），只清掉草稿标记；
     * false 且没有用户消息时会话连同关系行/快照一起回收。
     */
    suspend fun settleHomeQuickChatDraft(characterId: String, sessionId: String, keep: Boolean) {
        if (!isLocal) return
        local.settleHomeQuickChatDraft(characterId, sessionId, keep)
    }

    /** 冷启动/切换档案后清理遗留草稿。 */
    suspend fun settleStaleHomeQuickChatDraft() {
        if (!isLocal) return
        local.settleStaleHomeQuickChatDraft()
    }

    /** 草稿会话还没有用户消息时，把开场白更新为当前问候语。 */
    suspend fun updateHomeQuickChatOpeningLine(sessionId: String, line: String) {
        if (!isLocal) return
        local.updateHomeQuickChatOpeningLine(sessionId, line)
    }

    /**
     * 新 Agent 会话欢迎页候选：根据全局长期记忆生成 4 条起步指令。
     *
     * 只有本地模式能调用 AI（服务器模式没有通用补全接口），失败时由界面回退到默认候选。
     */
    suspend fun generateAgentWelcomeSuggestions(memory: String): Resource<List<String>> {
        if (!isLocal) return Resource.Error("agent_welcome_unsupported")
        return try {
            val items = local.generateAgentWelcomeSuggestions(memory)
            if (items.isEmpty()) Resource.Error("empty") else Resource.Success(items)
        } catch (e: Exception) {
            Resource.Error(e.message ?: "AI 生成失败")
        }
    }

    // ==================== 世界书 ====================
    suspend fun listWorldBooks(): Resource<List<WorldBook>> =
        if (isLocal) Resource.Success(local.listWorldBooks()) else remote.listWorldBooks()

    suspend fun getWorldBook(id: String): Resource<WorldBook> =
        if (isLocal) {
            local.getWorldBook(id)?.let { Resource.Success(it) } ?: Resource.Error("世界书不存在")
        } else remote.getWorldBook(id)

    suspend fun createWorldBook(req: WorldBookRequest): Resource<WorldBook> =
        if (isLocal) {
            val book = WorldBook(
                name = req.name,
                description = req.description,
                coverUrl = req.coverUrl,
                characterIds = req.characterIds,
                enabled = req.enabled ?: true
            )
            Resource.Success(local.upsertWorldBook(book))
        } else remote.createWorldBook(req)

    suspend fun updateWorldBook(id: String, req: WorldBookRequest): Resource<WorldBook> =
        if (isLocal) {
            val existing = local.getWorldBook(id) ?: WorldBook(id = id)
            val book = existing.copy(
                name = req.name,
                description = req.description,
                coverUrl = req.coverUrl ?: existing.coverUrl,
                characterIds = req.characterIds,
                enabled = req.enabled ?: existing.enabled
            )
            Resource.Success(local.upsertWorldBook(book))
        } else remote.updateWorldBook(id, req)

    suspend fun deleteWorldBook(id: String): Resource<Unit> =
        if (isLocal) { local.deleteWorldBook(id); Resource.Success(Unit) } else remote.deleteWorldBook(id)

    suspend fun uploadWorldBookCover(bookId: String, file: okhttp3.MultipartBody.Part): Resource<String> =
        if (isLocal) Resource.Error("本地模式无需上传封面") else remote.uploadWorldBookCover(bookId, file)

    suspend fun listEntries(bookId: String): Resource<List<WorldBookEntry>> =
        if (isLocal) Resource.Success(local.listEntries(bookId)) else remote.listEntries(bookId)

    suspend fun createEntry(bookId: String, req: WorldBookEntryRequest): Resource<WorldBookEntry> =
        if (isLocal) {
            val entry = WorldBookEntry(
                keys = req.keys,
                content = req.content,
                comment = req.comment,
                enabled = req.enabled ?: true,
                constant = req.constant ?: false,
                selective = req.selective ?: false,
                insertionOrder = req.insertionOrder,
                priority = req.priority,
                position = req.position,
                caseSensitive = req.caseSensitive,
                triggerSources = req.triggerSources,
                stateTriggers = req.stateTriggers,
                matchMode = req.matchMode,
                entryType = req.entryType,
                depth = req.depth,
                displayIndex = req.displayIndex
            )
            Resource.Success(local.upsertEntry(bookId, entry))
        } else remote.createEntry(bookId, req)

    suspend fun updateEntry(bookId: String, entryId: String, req: WorldBookEntryRequest): Resource<WorldBookEntry> =
        if (isLocal) {
            val entry = WorldBookEntry(
                id = entryId,
                keys = req.keys,
                content = req.content,
                comment = req.comment,
                enabled = req.enabled ?: true,
                constant = req.constant ?: false,
                selective = req.selective ?: false,
                insertionOrder = req.insertionOrder,
                priority = req.priority,
                position = req.position,
                caseSensitive = req.caseSensitive,
                triggerSources = req.triggerSources,
                stateTriggers = req.stateTriggers,
                matchMode = req.matchMode,
                entryType = req.entryType,
                depth = req.depth,
                displayIndex = req.displayIndex
            )
            Resource.Success(local.upsertEntry(bookId, entry))
        } else remote.updateEntry(bookId, entryId, req)

    suspend fun deleteEntry(bookId: String, entryId: String): Resource<Unit> =
        if (isLocal) { local.deleteEntry(entryId); Resource.Success(Unit) } else remote.deleteEntry(bookId, entryId)

    /**
     * 世界书命中调试。
     *
     * - 本地模式：直接跑 WorldBookMatcher，返回全部条目（含未命中原因）
     * - 服务器模式：调用 /api/world-books/test-match，服务端只返回命中项
     */
    suspend fun testWorldBookMatch(
        message: String,
        characterId: String?
    ): Resource<List<WorldBookMatchDiagnostic>> =
        if (isLocal) {
            try {
                Resource.Success(local.testWorldBookMatch(message, characterId))
            } catch (e: Exception) {
                Resource.Error(e.message ?: "命中测试失败")
            }
        } else {
            remote.testWorldBookMatch(message, characterId)
        }

    /**
     * AI 批量生成世界书条目：根据绑定角色与主题生成 5-10 个条目并立即持久化。
     * - 本地模式：使用激活的本地 AI 模型，直接写入 Room
     * - 服务器模式：调用 /api/world-books/{id}/ai-generate，由后端持久化
     * @return 生成的条目列表
     */
    suspend fun aiGenerateWorldBookEntries(bookId: String, topic: String?): Resource<List<WorldBookEntry>> =
        if (isLocal) {
            try {
                Resource.Success(local.aiGenerateWorldBookEntries(bookId, topic))
            } catch (e: Exception) {
                Resource.Error(e.message ?: "AI 生成失败")
            }
        } else {
            when (val res = remote.aiGenerateWorldBookEntries(bookId, topic)) {
                is Resource.Success -> {
                    val arr = res.data?.takeIf { it.isJsonObject }?.asJsonObject
                        ?.get("entries")?.takeIf { it.isJsonArray }?.asJsonArray
                        ?: JsonArray()
                    val entries = arr.map { gson.fromJson(it, WorldBookEntry::class.java) }
                    Resource.Success(entries)
                }
                is Resource.Error -> res
                is Resource.Loading -> res
            }
        }

    // ==================== 本地模式独有：AI 模型管理 ====================

    fun observeLocalSessions(): Flow<List<LocalSessionEntity>>? =
        if (isLocal) local.observeSessions() else null

    fun observeLocalMessages(sessionId: String): Flow<List<LocalMessageEntity>>? =
        if (isLocal) local.observeMessages(sessionId) else null

    /** 消息生图保存在本机当前数据库档案中，远程会话也可通过 messageId 关联展示。 */
    fun observeMessageImages(sessionId: String): Flow<List<LocalMessageImageEntity>> =
        local.observeMessageImages(sessionId)

    suspend fun enqueueMessageImage(
        sessionId: String,
        messageId: String,
        prompt: String,
        referenceImagePath: String? = null,
        referenceImageMimeType: String? = null
    ): Resource<LocalMessageImageEntity> = try {
        Resource.Success(
            local.enqueueMessageImage(
                sessionId,
                messageId,
                prompt,
                referenceImagePath,
                referenceImageMimeType
            )
        )
    } catch (e: Exception) {
        Resource.Error(e.message ?: "无法创建图片生成任务")
    }

    /** 删除消息关联的生图任务及其本地缓存文件。 */
    suspend fun deleteMessageImage(id: String): Resource<Unit> = try {
        local.deleteMessageImage(id)
        Resource.Success(Unit)
    } catch (e: Exception) {
        Resource.Error(e.message ?: "无法删除图片生成记录")
    }

    // ==================== 自定义表情包 ====================

    /** 观察全部表情包；两种模式都读本机数据库，因为表情图片始终保存在设备本地。 */
    fun observeStickers(): Flow<List<LocalStickerEntity>> = local.observeStickers()

    suspend fun listStickers(): List<LocalStickerEntity> = local.listStickers()

    suspend fun findStickerByName(name: String): LocalStickerEntity? =
        local.findStickerByName(name)

    suspend fun importStickers(items: List<StickerImport>): Resource<Int> = try {
        Resource.Success(local.importStickers(items))
    } catch (e: Exception) {
        Resource.Error(e.message ?: "导入表情包失败")
    }

    suspend fun renameSticker(id: String, newName: String): Resource<Unit> = try {
        if (local.renameSticker(id, newName)) {
            Resource.Success(Unit)
        } else {
            Resource.Error("重命名失败：名称为空或表情不存在")
        }
    } catch (e: Exception) {
        Resource.Error(e.message ?: "重命名失败")
    }

    suspend fun deleteSticker(id: String): Resource<Unit> = try {
        local.deleteSticker(id)
        Resource.Success(Unit)
    } catch (e: Exception) {
        Resource.Error(e.message ?: "删除表情失败")
    }

    fun observeLocalAgentRun(sessionId: String): Flow<LocalAgentRunEntity?>? =
        if (isLocal) local.observeAgentRun(sessionId) else null

    fun observeLocalAiModels(): Flow<List<LocalAiModelEntity>>? =
        if (isLocal) local.observeAiModels() else null

    fun observeLocalActiveModel(): Flow<LocalAiModelEntity?>? =
        if (isLocal) local.observeActiveModel() else null

    suspend fun upsertLocalAiModel(model: LocalAiModelEntity) {
        if (isLocal) local.upsertAiModel(model)
    }

    suspend fun setActiveLocalModel(id: String) {
        if (isLocal) {
            // 按 purpose 设置激活：取消同 purpose 其他模型，激活本模型
            val model = local.listAiModels().firstOrNull { it.id == id }
            if (model != null) {
                local.setActiveModelForPurpose(id, model.purpose)
            } else {
                local.setActiveModel(id)
            }
        }
    }

    suspend fun deleteLocalAiModel(id: String) {
        if (isLocal) local.deleteAiModel(id)
    }

    /** 启用/停用本地模型。停用即从故障转移队列中排除，不影响 active 选中状态。 */
    suspend fun setLocalAiModelEnabled(id: String, enabled: Boolean) {
        if (isLocal) local.setModelEnabled(id, enabled)
    }

    suspend fun getActiveLocalModel(): LocalAiModelEntity? =
        if (isLocal) local.getActiveModel() else null

    /**
     * 获取当前激活聊天模型的上下文窗口长度（max_context_length），
     * 用于聊天界面上下文圆环进度条百分比计算的分母。
     * - 本地模式：从本地 getAiConfig() 读取（默认 100000）
     * - 远程模式：从服务端 /api/ai-config 读取 max_context_length
     */
    suspend fun getActiveContextLength(): Int? {
        return when (val res = getAiConfig()) {
            is Resource.Success -> {
                val json = res.data ?: return null
                runCatching {
                    Gson().fromJson(json, AiConfig::class.java)?.maxContextLength
                }.getOrNull()
            }
            else -> null
        }
    }

    /** 获取指定 purpose 的激活模型（用于 vision/tts/stt 等场景）。 */
    suspend fun getActiveLocalModelByPurpose(purpose: String): LocalAiModelEntity? =
        if (isLocal) local.getActiveModel(purpose) else null

    /** 解析 Live 原生语音链路使用的 purpose=live 模型。 */
    suspend fun getRealtimeLiveModel(): Resource<RealtimeModelConfig> {
        val missing = appContext?.getString(com.nekobot.app.R.string.novel_live_config)
            ?: "请先在 AI 配置中心设置 Live 模型"
        if (isLocal) {
            val models = local.listModelsByPurpose("live")
            val selected = models.firstOrNull { it.active } ?: models.firstOrNull()
                ?: return Resource.Error(missing)
            return Resource.Success(selected.toRealtimeModelConfig())
        }

        return when (val result = remote.listAiModels()) {
            is Resource.Success -> {
                val selected = result.data.orEmpty()
                    .filter { it.enabled != false && it.purpose == "live" }
                    .sortedWith(compareByDescending<com.nekobot.app.data.model.AiModel> { it.active == true }
                        .thenBy { it.priority ?: Int.MAX_VALUE })
                    .firstOrNull()
                    ?: return Resource.Error(missing)
                val config = selected.toRealtimeModelConfig()
                if (config.apiKey.isBlank() || config.apiKey == "********") {
                    val cachedKey = ServiceContainer.realtimeCredentialStore.get(prefs.serverUrl, selected)
                    if (cachedKey.isNullOrBlank()) {
                        Resource.Error("服务端已隐藏 Live 模型密钥，请编辑该模型并重新填写一次 API Key")
                    } else {
                        Resource.Success(config.copy(apiKey = cachedKey))
                    }
                } else {
                    Resource.Success(config)
                }
            }
            is Resource.Error -> Resource.Error(result.message)
            is Resource.Loading -> Resource.Loading
        }
    }

    /**
     * 本地模式为 Live 的首轮音频预先合成 PromptStack；远程模式由服务端维护会话提示词。
     */
    suspend fun prepareRealtimeLivePrompt(sessionId: String): Resource<String> = if (isLocal) {
        try {
            Resource.Success(local.prepareRealtimeLivePrompt(sessionId).orEmpty())
        } catch (e: Exception) {
            Resource.Error(e.message ?: "准备 Live 提示词失败")
        }
    } else {
        Resource.Success("")
    }

    /** 仅本地 Agent 可将 Qwen Realtime 的 function_call 委托给应用内工具执行器。 */
    internal suspend fun createRealtimeAgentToolRuntime(
        sessionId: String
    ): RealtimeAgentToolRuntime? = if (isLocal) {
        local.createRealtimeAgentToolRuntime(sessionId)
    } else {
        null
    }

    /** 经典语音需要 STT/TTS，原生实时语音由 Live 模型完成输入和输出。 */
    suspend fun validateLiveConversationConfig(
        requiresRealtimeModel: Boolean = true
    ): Resource<Unit> {
        val purposes = buildList {
            if (requiresRealtimeModel) add("live") else {
                add("stt")
                add("tts")
            }
        }
        if (isLocal) {
            val missing = purposes.filter { purpose ->
                local.listModelsByPurpose(purpose).isEmpty()
            }
            return if (missing.isEmpty()) {
                Resource.Success(Unit)
            } else {
                Resource.Error(
                    "Live 对话需要先配置 ${missing.joinToString("、")} 模型，请在 AI 配置中心添加并启用对应模型"
                )
            }
        }

        return when (val result = remote.listAiModels()) {
            is Resource.Success -> {
                val models = result.data.orEmpty()
                val missing = purposes.filter { purpose ->
                    models.none { it.enabled != false && it.purpose.equals(purpose, ignoreCase = true) }
                }
                if (missing.isNotEmpty()) {
                    Resource.Error(
                        "Live 对话需要先配置 ${missing.joinToString("、")} 模型，请在 AI 配置中心添加并启用对应模型"
                    )
                } else {
                    Resource.Success(Unit)
                }
            }
            is Resource.Error -> Resource.Error(result.message)
            is Resource.Loading -> Resource.Loading
        }
    }

    suspend fun testLocalModel(model: LocalAiModelEntity) =
        if (isLocal) local.testModel(model) else null

    internal suspend fun benchmarkModels() = if (isLocal) local.benchmarkModels() else emptyList()

    internal suspend fun drawBenchmark(pool: List<BenchmarkScene>, blind: Boolean) = withContext(Dispatchers.IO) {
        check(isLocal)
        local.benchmarkStore.draw(pool, blind)
    }

    internal suspend fun benchmarkReply(model: BenchmarkModel, scene: BenchmarkScene, tag: String): String {
        check(isLocal)
        return local.benchmarkReply(model, scene, tag)
    }

    internal suspend fun benchmarkHistory() = withContext(Dispatchers.IO) {
        check(isLocal)
        local.benchmarkStore.history()
    }

    internal suspend fun saveBenchmark(round: BenchmarkRound) = withContext(Dispatchers.IO) {
        check(isLocal)
        local.benchmarkStore.save(round)
    }

    internal suspend fun clearBenchmark() = withContext(Dispatchers.IO) {
        check(isLocal)
        local.benchmarkStore.clear()
    }

    fun modelCapabilityReport(modelId: String) = local.modelCapabilityReport(modelId)
    fun cancelModelCapabilityProbe(requestTag: String) = local.cancelModelCapabilityProbe(requestTag)
    suspend fun probeModelCapabilities(model: LocalAiModelEntity, requestTag: String,
        onProgress: (com.nekobot.app.data.local.ai.ModelCapabilityResult) -> Unit) =
        local.probeModelCapabilities(model, requestTag, onProgress)

    // ==================== Token 用量统计 ====================

    suspend fun tokenStats(dateRange: String? = null, startDate: String? = null, endDate: String? = null): Resource<TokenStats> =
        if (isLocal) Resource.Success(local.tokenStats(dateRange, startDate, endDate))
        else remote.tokenStats(dateRange, startDate, endDate)

    suspend fun tokenRankings(): Resource<TokenRankings> =
        if (isLocal) Resource.Success(local.tokenRankings())
        else remote.tokenRankings()

    /**
     * 获取指定会话历史总 Token 数。
     *
     * - 本地模式：从 token 用量记录中按 session_id 聚合 input+output。
     * - 远程模式：调用 GET /api/tokens?dateRange=all，从 records 数组按 session_id 过滤求和。
     *   注意：服务端消息本身不携带 token 字段，必须依赖此聚合端点。
     *
     * 失败或无记录时返回 0。
     */
    suspend fun sessionTokenUsage(sessionId: String): Long {
        return if (isLocal) {
            local.sessionTokenUsage(sessionId)
        } else {
            when (val res = remote.tokenStats(dateRange = "all")) {
                is Resource.Success -> {
                    val data = res.data ?: return 0L
                    // records 是按条记录的数组；按 session_id 过滤累加 total
                    val records = data.records ?: data.recentRecords ?: emptyList()
                    var sum = 0L
                    for (rec in records) {
                        if (!rec.isJsonObject) continue
                        val obj = rec.asJsonObject
                        val sid = obj.get("session_id")?.takeIf { !it.isJsonNull }?.asString ?: continue
                        if (sid != sessionId) continue
                        val total = obj.get("total")?.asLong
                            ?: obj.get("total_tokens")?.asLong
                            ?: ((obj.get("input")?.asLong ?: obj.get("input_tokens")?.asLong ?: 0L) +
                                (obj.get("output")?.asLong ?: obj.get("output_tokens")?.asLong ?: 0L))
                        sum += total
                    }
                    sum
                }
                else -> 0L
            }
        }
    }

    /** 当前仍会发送给模型的上下文 Token；本地模式避免重复累计每轮完整 prompt。 */
    suspend fun sessionContextTokenUsage(sessionId: String): Long =
        if (isLocal) local.sessionContextTokenUsage(sessionId) else sessionTokenUsage(sessionId)

    /**
     * 指定会话的缓存命中统计（命中率 = 命中缓存的输入 token / 完整输入 token）。
     *
     * - 本地模式：直接读本地 token 用量记录；
     * - 远程模式：从 GET /api/tokens 的 records 里按 session_id 过滤聚合；
     * - 服务商未上报缓存字段时 hitRate 为 null，界面显示「—」。
     */
    suspend fun sessionCacheStats(sessionId: String): SessionCacheStats {
        if (isLocal) return local.sessionCacheStats(sessionId)
        return when (val res = remote.tokenStats(dateRange = "all")) {
            is Resource.Success -> {
                val records = res.data?.records ?: res.data?.recentRecords ?: emptyList()
                var input = 0L
                var cached = 0L
                var cacheWrite = 0L
                var hasCacheInfo = false
                var requestCount = 0
                for (rec in records) {
                    if (!rec.isJsonObject) continue
                    val obj = rec.asJsonObject
                    val sid = obj.get("session_id")?.takeIf { !it.isJsonNull }?.asString ?: continue
                    if (sid != sessionId) continue
                    val recordInput = obj.get("input_tokens")?.takeIf { !it.isJsonNull }?.asLong
                        ?: obj.get("input")?.takeIf { !it.isJsonNull }?.asLong
                        ?: 0L
                    val recordCached = obj.get("cached_input_tokens")?.takeIf { !it.isJsonNull }?.asLong
                        ?: obj.get("cached_tokens")?.takeIf { !it.isJsonNull }?.asLong
                        ?: 0L
                    val recordWrite = obj.get("cache_write_tokens")?.takeIf { !it.isJsonNull }?.asLong ?: 0L
                    input += recordInput
                    cached += recordCached.coerceIn(0L, recordInput.coerceAtLeast(0L))
                    cacheWrite += recordWrite.coerceIn(0L, recordInput.coerceAtLeast(0L))
                    if (recordCached > 0 || recordWrite > 0) hasCacheInfo = true
                    requestCount++
                }
                SessionCacheStats(
                    inputTokens = input,
                    cachedInputTokens = cached,
                    cacheWriteTokens = cacheWrite,
                    requestCount = requestCount,
                    hitRate = if (hasCacheInfo) {
                        ModelPricingCatalog.cacheHitRate(input, cached)
                    } else {
                        null
                    }
                )
            }
            else -> SessionCacheStats()
        }
    }

    /**
     * 会话上下文实时快照。本地模式返回完整口径（系统提示词 + 工具定义 + 消息 +
     * 工具轨迹）；远程模式没有本地工具信息，返回空构成，由界面按消息回退估算。
     */
    suspend fun agentLiveContextUsage(sessionId: String): AgentLiveContextUsage =
        if (isLocal) {
            local.agentLiveContextUsage(sessionId)
        } else {
            AgentLiveContextUsage(
                breakdown = ContextUsageBreakdown(emptyList()),
                stage = null,
                lastToolName = null,
                completedToolCalls = 0,
                hasActiveRun = false
            )
        }

    // ==================== 角色卡导入 ====================

    /**
     * 导入角色卡：支持 .json 和 .zip。
     * - 本地模式：直接解析文件并保存到 Room
     * - 服务器模式：上传到 /api/personality/import 解析，再用返回的 character 数据调用 createCharacter 保存
     * @return 导入后的 CharacterPreset
     */
    suspend fun importCharacter(bytes: ByteArray, fileName: String): Resource<CharacterPreset> {
        return if (isLocal) {
            try {
                Resource.Success(local.importCharacter(bytes, fileName))
            } catch (e: Exception) {
                Resource.Error(e.message ?: "导入失败")
            }
        } else {
            try {
                // 服务器模式：用 OkHttp 直接 multipart 上传（复用认证拦截器）
                val result = remote.importCharacterFile(bytes, fileName)
                when (result) {
                    is Resource.Success -> {
                        val preset = result.data
                        // 服务器已返回完整 character 对象，直接 createPreset 保存
                        val json = gson.toJsonTree(preset)
                        Resource.Success(remote.createCharacterPreset(json))
                    }
                    is Resource.Error -> result
                    is Resource.Loading -> result
                }
            } catch (e: Exception) {
                Resource.Error(e.message ?: "导入失败")
            }
        }
    }

    /** 转发到远程仓库（仅服务器模式使用）。 */
    fun remote(): NekobotRepository = remote

    /** 转发到本地仓库（仅本地模式使用）。 */
    fun local(): LocalRepository = local

    // ==================== 工作区 ====================
    /** 列出工作区文件。 */
    suspend fun listWorkspaceFiles(sessionId: String, path: String? = null): Resource<JsonElement> {
        return if (isLocal) {
            Resource.Success(local.listWorkspaceFiles(sessionId, path))
        } else {
            remote.listWorkspaceFiles(sessionId, path)
        }
    }

    /** 上传文件到工作区。本地模式直接落盘到 filesDir/workspace/<sessionId>/。 */
    suspend fun uploadWorkspaceFile(sessionId: String, file: MultipartBody.Part): Resource<JsonElement> {
        return if (isLocal) {
            try {
                val body = file.body ?: return Resource.Error("文件内容为空")
                val bytes = okio.Buffer().use { buf ->
                    body.writeTo(buf)
                    buf.readByteArray()
                }
                val name = file.headers?.get("Content-Disposition")
                    ?.substringAfter("filename=")
                    ?.trim('"')
                    ?: "uploaded_${System.currentTimeMillis()}"
                Resource.Success(local.uploadWorkspaceFile(sessionId, bytes, name))
            } catch (e: Exception) {
                Resource.Error(e.message ?: "上传失败")
            }
        } else {
            remote.uploadWorkspaceFile(sessionId, file)
        }
    }

    /** 删除工作区文件。 */
    suspend fun deleteWorkspaceFile(sessionId: String, filename: String): Resource<JsonElement> {
        return if (isLocal) {
            Resource.Success(local.deleteWorkspaceFile(sessionId, filename))
        } else {
            remote.deleteWorkspaceFile(sessionId, filename)
        }
    }

    /**
     * 下载工作区文件。
     * - 远程模式：返回 retrofit2.Response<ResponseBody>
     * - 本地模式：返回 null（调用方应改用 [downloadWorkspaceFileLocal]）
     */
    suspend fun downloadWorkspaceFile(sessionId: String, filename: String): retrofit2.Response<okhttp3.ResponseBody>? {
        return if (isLocal) null else remote.downloadWorkspaceFile(sessionId, filename)
    }

    /** 本地模式下载工作区文件：直接返回本地 File 对象。 */
    suspend fun downloadWorkspaceFileLocal(sessionId: String, filename: String): java.io.File? =
        if (isLocal) local.downloadWorkspaceFile(sessionId, filename) else null

    // ==================== 共享工作区 ====================

    /** 列出共享工作区文件。 */
    suspend fun listSharedFiles(path: String? = null): Resource<JsonElement> {
        return if (isLocal) {
            Resource.Success(local.listSharedFiles(path))
        } else {
            remote.listSharedFiles(path)
        }
    }

    /** 上传文件到共享工作区（本地模式直接落盘；远程模式无直接上传端点，需先上传到会话再移动）。 */
    suspend fun uploadSharedFile(file: MultipartBody.Part): Resource<JsonElement> {
        return if (isLocal) {
            try {
                val body = file.body ?: return Resource.Error("文件内容为空")
                val bytes = okio.Buffer().use { buf ->
                    body.writeTo(buf)
                    buf.readByteArray()
                }
                val name = file.headers?.get("Content-Disposition")
                    ?.substringAfter("filename=")
                    ?.trim('"')
                    ?: "uploaded_${System.currentTimeMillis()}"
                Resource.Success(local.uploadSharedFile(bytes, name))
            } catch (e: Exception) {
                Resource.Error(e.message ?: "上传失败")
            }
        } else {
            Resource.Error("服务器模式暂不支持直接上传到共享工作区，请先上传到会话工作区再移动")
        }
    }

    /** 删除共享工作区文件。 */
    suspend fun deleteSharedFile(filename: String): Resource<JsonElement> {
        return if (isLocal) {
            Resource.Success(local.deleteSharedFile(filename))
        } else {
            remote.deleteSharedFile(filename)
        }
    }

    /** 下载共享工作区文件。远程返回 Response，本地返回 null。 */
    suspend fun downloadSharedFile(filename: String): retrofit2.Response<okhttp3.ResponseBody>? {
        return if (isLocal) null else remote.downloadSharedFile(filename)
    }

    /** 本地模式下载共享文件：返回 File 对象。 */
    suspend fun downloadSharedFileLocal(filename: String): java.io.File? =
        if (isLocal) local.downloadSharedFile(filename) else null

    /** 移动会话工作区文件到共享工作区。 */
    suspend fun moveToShared(sessionId: String, filename: String): Resource<JsonElement> {
        return if (isLocal) {
            Resource.Success(local.moveToShared(sessionId, filename))
        } else {
            remote.moveToShared(sessionId, filename)
        }
    }

    /** 移动共享文件到指定会话。 */
    suspend fun moveSharedToPrivate(filename: String, sessionId: String): Resource<JsonElement> {
        return if (isLocal) {
            Resource.Success(local.moveSharedToPrivate(filename, sessionId))
        } else {
            val body = com.google.gson.JsonObject().apply { addProperty("session_id", sessionId) }
            remote.moveSharedToPrivate(filename, body)
        }
    }

    /** 创建共享工作区文件夹。 */
    suspend fun createSharedFolder(folderPath: String): Resource<JsonElement> {
        return if (isLocal) {
            Resource.Success(local.createSharedFolder(folderPath))
        } else {
            val body = com.google.gson.JsonObject().apply { addProperty("path", folderPath) }
            remote.createSharedFolder(body)
        }
    }

    /** 创建会话工作区文件夹。 */
    suspend fun createWorkspaceFolder(sessionId: String, folderPath: String): Resource<JsonElement> {
        return if (isLocal) {
            Resource.Success(local.createWorkspaceFolder(sessionId, folderPath))
        } else {
            val body = com.google.gson.JsonObject().apply { addProperty("path", folderPath) }
            remote.createWorkspaceFolder(sessionId, body)
        }
    }

    // ==================== 工作集（多会话共享工作区，仅本地模式） ====================

    private suspend fun <T> projectResult(action: suspend () -> T): Resource<T> {
        if (!isLocal) return localNotSupported("工作集")
        return try {
            Resource.Success(action())
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            Resource.Error(failure.localizedMessage ?: ServiceContainer.getString(com.nekobot.app.R.string.common_unknown_error))
        }
    }

    suspend fun projectOverview(id: String) = projectResult { local.projectOverview(id) }

    suspend fun saveProject(
        id: String,
        before: com.nekobot.app.data.model.WorkspaceProject,
        project: com.nekobot.app.data.model.WorkspaceProject
    ) = projectResult { local.saveProject(id, before, project) }

    suspend fun projectVersions(id: String, restoreId: String? = null) =
        projectResult { local.projectVersions(id, restoreId) }

    suspend fun exportProject(id: String, output: java.io.OutputStream, password: String) =
        projectResult { local.exportProject(id, output, password) }

    /** 列出工作集；服务器模式没有对应端点，返回空列表。 */
    suspend fun listWorkspaceSets(): List<com.nekobot.app.data.model.WorkspaceSet> =
        if (isLocal) local.listWorkspaceSets() else emptyList()

    /** 新建工作集（先命名，说明可选）。名称非法时返回错误提示。 */
    suspend fun createWorkspaceSet(
        name: String,
        description: String? = null
    ): Resource<com.nekobot.app.data.model.WorkspaceSet> =
        if (isLocal) {
            runCatching { local.createWorkspaceSet(name, description) }
                .fold(
                    onSuccess = { Resource.Success(it) },
                    onFailure = { Resource.Error(it.message ?: "创建工作集失败") }
                )
        } else {
            Resource.Error("服务器模式暂不支持工作集")
        }

    /** 更新工作集名称与说明。 */
    suspend fun updateWorkspaceSet(
        id: String,
        name: String,
        description: String? = null
    ): Resource<Unit> =
        if (isLocal) {
            runCatching { local.updateWorkspaceSet(id, name, description) }
                .fold(
                    onSuccess = { ok ->
                        if (ok) Resource.Success(Unit) else Resource.Error("工作集不存在")
                    },
                    onFailure = { Resource.Error(it.message ?: "更新工作集失败") }
                )
        } else {
            Resource.Error("服务器模式暂不支持工作集")
        }

    /** 删除工作集：成员会话各自保留一份工作区副本。 */
    suspend fun deleteWorkspaceSet(id: String): Resource<Unit> =
        if (isLocal) {
            runCatching { local.deleteWorkspaceSet(id) }
                .fold(
                    onSuccess = { ok ->
                        if (ok) Resource.Success(Unit) else Resource.Error("工作集不存在")
                    },
                    onFailure = { Resource.Error(it.message ?: "删除工作集失败") }
                )
        } else {
            Resource.Error("服务器模式暂不支持工作集")
        }

    /**
     * 把会话放到指定工作集（null = 无工作集）。
     *
     * 会话自己的文件会合并进目标工作集；离开旧工作集时把共享文件复制一份到会话自己的目录。
     */
    suspend fun setSessionWorkspaceSet(sessionId: String, workspaceSetId: String?): Resource<Unit> =
        if (isLocal) {
            runCatching { local.setSessionWorkspaceSet(sessionId, workspaceSetId) }
                .fold(
                    onSuccess = {
                        ServiceContainer.notifySessionChanged(sessionId)
                        Resource.Success(Unit)
                    },
                    onFailure = { Resource.Error(it.message ?: "切换工作集失败") }
                )
        } else {
            Resource.Error("服务器模式暂不支持工作集")
        }

    // ==================== Gateway 诊断（仅服务器模式） ====================

    suspend fun gatewayHealth(): Resource<JsonElement> =
        if (isLocal) localNotSupported("Gateway 诊断") else remote.gatewayHealth()

    suspend fun gatewayStats(): Resource<JsonElement> =
        if (isLocal) localNotSupported("Gateway 诊断") else remote.gatewayStats()

    suspend fun gatewayQueueStatus(): Resource<JsonElement> =
        if (isLocal) localNotSupported("Gateway 诊断") else remote.gatewayQueueStatus()

    suspend fun gatewayEvents(
        eventType: String? = null, channelId: String? = null, status: String? = null,
        limit: Int = 50, offset: Int = 0
    ): Resource<JsonElement> =
        if (isLocal) localNotSupported("Gateway 诊断") else remote.gatewayEvents(eventType, channelId, status, limit, offset)

    suspend fun gatewayEventsByTrace(traceId: String): Resource<JsonElement> =
        if (isLocal) localNotSupported("Gateway 诊断") else remote.gatewayEventsByTrace(traceId)

    suspend fun gatewayLogs(
        source: String? = null, type: String? = null, level: String? = null, status: String? = null,
        toolName: String? = null, traceId: String? = null, channelId: String? = null,
        limit: Int = 50, offset: Int = 0
    ): Resource<JsonElement> =
        if (isLocal) localNotSupported("Gateway 诊断") else remote.gatewayLogs(source, type, level, status, toolName, traceId, channelId, limit, offset)

    suspend fun gatewayLogsLookup(value: String): Resource<JsonElement> =
        if (isLocal) localNotSupported("Gateway 诊断") else remote.gatewayLogsLookup(value)

    suspend fun gatewayLogsTrace(traceId: String): Resource<JsonElement> =
        if (isLocal) localNotSupported("Gateway 诊断") else remote.gatewayLogsTrace(traceId)

    suspend fun sessionDebug(sessionId: String): Resource<JsonElement> =
        if (isLocal) localNotSupported("会话调试") else remote.sessionDebug(sessionId)

    suspend fun characterDebugLatestTurn(characterId: String, scopeId: String? = null): Resource<JsonElement> =
        if (isLocal) localNotSupported("角色调试") else remote.characterDebugLatestTurn(characterId, scopeId)

    // ==================== 扩展功能（仅远程模式，本地模式返回错误）====================
    // 以下 12 组模块仅在远程模式可用，本地模式返回 Resource.Error

    private fun localNotSupported(module: String): Resource<Nothing> =
        Resource.Error("本地模式不支持 $module，请切换到服务器模式")

    // ---- Hook 管理 ----
    suspend fun listHooks(scope: String? = null, event: String? = null, enabled: String? = null): Resource<List<Hook>> =
        if (isLocal) runCatching { Resource.Success(local.listHooks()) }
            .getOrElse { Resource.Error(it.message ?: "加载失败") }
        else remote.listHooks(scope, event, enabled)
    suspend fun createHook(req: HookRequest): Resource<Hook> =
        if (isLocal) runCatching { Resource.Success(local.createHook(req)) }
            .getOrElse { Resource.Error(it.message ?: "创建失败") }
        else remote.createHook(req)
    suspend fun updateHook(id: String, req: HookRequest): Resource<Hook> =
        if (isLocal) runCatching { Resource.Success(local.updateHook(id, req)) }
            .getOrElse { Resource.Error(it.message ?: "更新失败") }
        else remote.updateHook(id, req)
    suspend fun deleteHook(id: String): Resource<Unit> =
        if (isLocal) runCatching { local.deleteHook(id); Resource.Success(Unit) }
            .getOrElse { Resource.Error(it.message ?: "删除失败") }
        else remote.deleteHook(id)
    suspend fun toggleHook(id: String): Resource<Hook> =
        if (isLocal) runCatching { Resource.Success(local.toggleHook(id)) }
            .getOrElse { Resource.Error(it.message ?: "切换失败") }
        else remote.toggleHook(id)
    suspend fun testHook(body: JsonElement): Resource<JsonElement> =
        if (isLocal) Resource.Success(local.testHook(body)) else remote.testHook(body)
    suspend fun listHookLogs(hookId: String? = null, limit: Int = 100): Resource<List<HookExecutionLog>> =
        if (isLocal) Resource.Success(local.listHookLogs(hookId, limit)) else remote.listHookLogs(hookId, limit)
    suspend fun hookStats(): Resource<JsonElement> =
        if (isLocal) Resource.Success(local.hookStats()) else remote.hookStats()

    // ---- 任务中心 ----
    suspend fun listTasks(): Resource<List<TaskItem>> =
        if (isLocal) runCatching { Resource.Success(local.listTasks()) }
            .getOrElse { Resource.Error(it.message ?: "加载失败") }
        else remote.listTasks()
    suspend fun createTask(req: TaskRequest): Resource<TaskItem> =
        if (isLocal) runCatching { Resource.Success(local.createTask(req)) }
            .getOrElse { Resource.Error(it.message ?: "创建失败") }
        else remote.createTask(req)
    suspend fun updateTask(id: String, req: TaskRequest): Resource<TaskItem> =
        if (isLocal) runCatching { Resource.Success(local.updateTask(id, req)) }
            .getOrElse { Resource.Error(it.message ?: "更新失败") }
        else remote.updateTask(id, req)
    suspend fun deleteTask(id: String): Resource<Unit> =
        if (isLocal) runCatching { local.deleteTask(id); Resource.Success(Unit) }
            .getOrElse { Resource.Error(it.message ?: "删除失败") }
        else remote.deleteTask(id)
    suspend fun toggleTask(id: String): Resource<TaskItem> =
        if (isLocal) runCatching { Resource.Success(local.toggleTask(id)) }
            .getOrElse { Resource.Error(it.message ?: "切换失败") }
        else remote.toggleTask(id)
    suspend fun runTask(id: String): Resource<JsonElement> =
        if (isLocal) Resource.Success(local.runTask(id)) else remote.runTask(id)

    // ---- 工作流 ----
    suspend fun listWorkflows(): Resource<List<Workflow>> =
        if (isLocal) runCatching { Resource.Success(local.listWorkflows()) }
            .getOrElse { Resource.Error(it.message ?: "加载失败") }
        else remote.listWorkflows()
    suspend fun createWorkflow(req: WorkflowRequest): Resource<Workflow> =
        if (isLocal) runCatching { Resource.Success(local.createWorkflow(req)) }
            .getOrElse { Resource.Error(it.message ?: "创建失败") }
        else remote.createWorkflow(req)
    suspend fun updateWorkflow(id: String, req: WorkflowRequest): Resource<Workflow> =
        if (isLocal) runCatching { Resource.Success(local.updateWorkflow(id, req)) }
            .getOrElse { Resource.Error(it.message ?: "更新失败") }
        else remote.updateWorkflow(id, req)
    suspend fun deleteWorkflow(id: String): Resource<Unit> =
        if (isLocal) runCatching { local.deleteWorkflow(id); Resource.Success(Unit) }
            .getOrElse { Resource.Error(it.message ?: "删除失败") }
        else remote.deleteWorkflow(id)
    suspend fun toggleWorkflow(id: String): Resource<Workflow> =
        if (isLocal) runCatching { Resource.Success(local.toggleWorkflow(id)) }
            .getOrElse { Resource.Error(it.message ?: "切换失败") }
        else remote.toggleWorkflow(id)
    suspend fun executeWorkflow(id: String): Resource<JsonElement> =
        if (isLocal) Resource.Success(local.executeWorkflow(id)) else remote.executeWorkflow(id)
    suspend fun aiGenerateWorkflow(description: String): Resource<WorkflowRequest> =
        if (isLocal) runCatching { Resource.Success(local.aiGenerateWorkflow(description)) }
            .getOrElse { Resource.Error(it.message ?: "AI 生成失败") }
        else Resource.Error("远程模式暂不支持 AI 生成工作流，请在本地模式使用")

    // ---- 知识库 ----
    suspend fun listKnowledge(): Resource<List<KnowledgeDocument>> =
        if (isLocal) runCatching { Resource.Success(local.listKnowledge()) }
            .getOrElse { Resource.Error(it.message ?: "加载知识库失败") }
        else remote.listKnowledge()
    suspend fun createKnowledge(req: KnowledgeDocumentRequest): Resource<KnowledgeDocument> =
        if (isLocal) runCatching { Resource.Success(local.createKnowledge(req)) }
            .getOrElse { Resource.Error(it.message ?: "创建文档失败") }
        else remote.createKnowledge(req)
    suspend fun updateKnowledge(id: String, req: KnowledgeDocumentRequest): Resource<KnowledgeDocument> =
        if (isLocal) runCatching { Resource.Success(local.updateKnowledge(id, req)) }
            .getOrElse { Resource.Error(it.message ?: "更新文档失败") }
        else remote.updateKnowledge(id, req)
    suspend fun deleteKnowledge(id: String): Resource<Unit> =
        if (isLocal) runCatching {
            local.deleteKnowledge(id)
            Resource.Success(Unit)
        }.getOrElse { Resource.Error(it.message ?: "删除文档失败") }
        else remote.deleteKnowledge(id)
    suspend fun importKnowledge(
        fileName: String,
        mimeType: String?,
        bytes: ByteArray
    ): Resource<KnowledgeDocument> =
        if (isLocal) runCatching {
            Resource.Success(local.importKnowledge(fileName, mimeType, bytes))
        }.getOrElse { Resource.Error(it.message ?: "导入文档失败") }
        else Resource.Error("文件导入目前仅支持本地模式")
    suspend fun indexKnowledge(id: String): Resource<JsonElement> =
        if (isLocal) runCatching { Resource.Success(local.indexKnowledge(id)) }
            .getOrElse { Resource.Error(it.message ?: "索引文档失败") }
        else remote.indexKnowledge(id)
    suspend fun knowledgeStats(): Resource<KnowledgeStats> =
        if (isLocal) runCatching { Resource.Success(local.knowledgeStats()) }
            .getOrElse { Resource.Error(it.message ?: "加载知识库统计失败") }
        else remote.knowledgeStats()
    suspend fun searchKnowledge(req: KnowledgeSearchRequest): Resource<List<KnowledgeSearchResult>> =
        if (isLocal) runCatching { Resource.Success(local.searchKnowledge(req)) }
            .getOrElse { Resource.Error(it.message ?: "知识检索失败") }
        else remote.searchKnowledge(req)
    suspend fun rebuildKnowledge(): Resource<JsonElement> =
        if (isLocal) runCatching { Resource.Success(local.rebuildKnowledge()) }
            .getOrElse { Resource.Error(it.message ?: "重建知识库失败") }
        else remote.rebuildKnowledge()

    // ---- Skills 配置 ----
    suspend fun listSkills(): Resource<List<Skill>> =
        if (isLocal) runCatching { Resource.Success(local.listSkills()) }
            .getOrElse { Resource.Error(it.message ?: "加载失败") }
        else remote.listSkills()
    suspend fun getSkillStorage(skill: Skill): Resource<Skill> =
        if (isLocal) runCatching {
            val latest = local.listSkills().firstOrNull { it.id == skill.id || it.name == skill.name }
                ?: throw IllegalStateException("Skill 不存在")
            Resource.Success(latest)
        }.getOrElse { Resource.Error(it.message ?: "加载 Skill 文件失败") }
        else remote.getSkillStorage(skill)
    suspend fun readSkillFile(skillName: String, relativePath: String): Resource<String> =
        if (isLocal) runCatching { Resource.Success(local.readSkillFile(skillName, relativePath)) }
            .getOrElse { Resource.Error(it.message ?: "读取文件失败") }
        else Resource.Error("远程模式不支持读取 Skill 文件")

    /**
     * 导出 Skill 为 ZIP（供「下载 ZIP」保存到下载目录）。
     *
     * 本地模式直接打包磁盘上的 Skill 目录（含脚本、资源等二进制文件）；
     * 远程模式逐个拉取服务端文件后在本地打包。
     */
    suspend fun exportSkillZip(skill: Skill): Resource<SkillZipExport> =
        if (isLocal) runCatching { Resource.Success(local.exportSkillZip(skill.name)) }
            .getOrElse { Resource.Error(it.message ?: "导出 Skill 失败") }
        else remote.exportSkillZip(skill)
    suspend fun createSkill(req: SkillRequest): Resource<Skill> {
        val normalized = runCatching { validateSkillNameValue(req.name) }
            .getOrElse { return Resource.Error(it.message ?: "Skill 名称无效") }
        val body = if (normalized == req.name) req else req.copy(name = normalized)
        return if (isLocal) runCatching { Resource.Success(local.createSkill(body)) }
            .getOrElse { Resource.Error(it.message ?: "创建失败") }
        else remote.createSkill(body)
    }
    suspend fun updateSkill(id: String, req: SkillRequest): Resource<Skill> {
        val normalized = runCatching { validateSkillNameValue(req.name) }
            .getOrElse { return Resource.Error(it.message ?: "Skill 名称无效") }
        val body = if (normalized == req.name) req else req.copy(name = normalized)
        return if (isLocal) runCatching { Resource.Success(local.updateSkill(id, body)) }
            .getOrElse { Resource.Error(it.message ?: "更新失败") }
        else remote.updateSkill(id, body)
    }
    suspend fun deleteSkill(id: String): Resource<Unit> =
        if (isLocal) runCatching { local.deleteSkill(id); Resource.Success(Unit) }
            .getOrElse { Resource.Error(it.message ?: "删除失败") }
        else remote.deleteSkill(id)
    suspend fun toggleSkill(id: String): Resource<Skill> =
        if (isLocal) runCatching { Resource.Success(local.toggleSkill(id)) }
            .getOrElse { Resource.Error(it.message ?: "切换失败") }
        else remote.toggleSkill(id)
    suspend fun installSkillFromUrl(req: SkillInstallRequest): Resource<List<Skill>> =
        if (isLocal) {
            runCatching { Resource.Success(local.installSkillFromUrl(req)) }
                .getOrElse { Resource.Error(it.message ?: "安装失败") }
        } else {
            withContext(Dispatchers.IO) {
                try {
                    installPackagesToServer(
                        packages = skillPackageDownloader.download(req.url),
                        sourceUrl = req.url,
                        enabled = req.enabled,
                        overwrite = req.overwrite
                    )
                } catch (e: Exception) {
                    Resource.Error(e.message ?: "安装失败")
                }
            }
        }

    /**
     * 从本地选取的 ZIP 文件安装 Skill。
     *
     * 本地模式直接解压写入技能目录；远程模式把包内文件上传到服务端，
     * 与 URL 安装共用同一套解析、重名检查与覆盖逻辑。
     */
    suspend fun installSkillFromZip(
        zipBytes: ByteArray,
        fileName: String,
        enabled: Boolean = true,
        overwrite: Boolean = false
    ): Resource<List<Skill>> =
        if (isLocal) {
            runCatching {
                Resource.Success(local.installSkillFromZip(zipBytes, fileName, enabled, overwrite))
            }.getOrElse { Resource.Error(it.message ?: "安装失败") }
        } else {
            withContext(Dispatchers.IO) {
                try {
                    installPackagesToServer(
                        packages = skillPackageDownloader.parseLocalZip(zipBytes, fileName),
                        sourceUrl = null,
                        enabled = enabled,
                        overwrite = overwrite
                    )
                } catch (e: Exception) {
                    Resource.Error(e.message ?: "安装失败")
                }
            }
        }

    /** 把已解析的 Skill 包上传到服务端（含重名检查、覆盖与启停），远程安装共用。 */
    private suspend fun installPackagesToServer(
        packages: List<DownloadedSkillPackage>,
        sourceUrl: String?,
        enabled: Boolean,
        overwrite: Boolean
    ): Resource<List<Skill>> {
        require(packages.isNotEmpty()) { "没有发现可安装的 Skill" }
        val duplicateNames = packages
            .groupBy { it.name.lowercase(java.util.Locale.ROOT) }
            .filterValues { it.size > 1 }
            .keys
        if (duplicateNames.isNotEmpty()) {
            return Resource.Error("仓库中包含重名 Skill: ${duplicateNames.joinToString()}")
        }
        val listed = when (val result = remote.listSkills()) {
            is Resource.Success -> result.data
            is Resource.Error -> return result
            is Resource.Loading -> return Resource.Loading
        }
        val conflicts = packages.mapNotNull { pkg ->
            listed.firstOrNull { it.name.equals(pkg.name, true) }
        }
        if (conflicts.isNotEmpty() && !overwrite) {
            return Resource.Error(
                "以下 Skill 已存在：${conflicts.joinToString { it.name }}。如需替换，请开启覆盖同名。"
            )
        }
        if (overwrite) {
            for (conflict in conflicts) {
                val id = conflict.id ?: continue
                if (remote.deleteSkill(id) is Resource.Error) {
                    return Resource.Error("无法覆盖 Skill「${conflict.name}」")
                }
            }
        }
        val installed = mutableListOf<Skill>()
        for (pkg in packages) {
            val uploaded = when (val result = remote.uploadSkillPackage(pkg)) {
                is Resource.Success -> result.data
                is Resource.Error -> return result
                is Resource.Loading -> return Resource.Loading
            }
            val finalSkill = if (!enabled && uploaded.enabled) {
                val id = uploaded.id ?: return Resource.Error("服务器未返回 Skill ID")
                when (val toggled = remote.toggleSkill(id)) {
                    is Resource.Success -> toggled.data
                    is Resource.Error -> return toggled
                    is Resource.Loading -> return Resource.Loading
                }
            } else uploaded
            installed += finalSkill.copy(
                skillMd = pkg.skillMd,
                referenceMd = pkg.referenceMd,
                sourceUrl = sourceUrl,
                hasStorage = true
            )
        }
        return Resource.Success(installed)
    }

    // ---- Tools 配置 ----
    suspend fun listTools(): Resource<List<Tool>> =
        if (isLocal) runCatching { Resource.Success(local.listTools()) }
            .getOrElse { Resource.Error(it.message ?: "加载失败") }
        else remote.listTools()
    suspend fun createTool(req: ToolRequest): Resource<Tool> =
        if (isLocal) runCatching { Resource.Success(local.createTool(req)) }
            .getOrElse { Resource.Error(it.message ?: "创建失败") }
        else remote.createTool(req)
    suspend fun updateTool(id: String, req: ToolRequest): Resource<Tool> =
        if (isLocal) runCatching { Resource.Success(local.updateTool(id, req)) }
            .getOrElse { Resource.Error(it.message ?: "更新失败") }
        else remote.updateTool(id, req)
    suspend fun deleteTool(id: String): Resource<Unit> =
        if (isLocal) runCatching { local.deleteTool(id); Resource.Success(Unit) }
            .getOrElse { Resource.Error(it.message ?: "删除失败") }
        else remote.deleteTool(id)
    suspend fun toggleTool(id: String): Resource<Tool> =
        if (isLocal) runCatching { Resource.Success(local.toggleTool(id)) }
            .getOrElse { Resource.Error(it.message ?: "切换失败") }
        else remote.toggleTool(id)

    // ---- MCP 服务 ----
    suspend fun listMcpServers(): Resource<List<McpServer>> =
        if (isLocal) runCatching { Resource.Success(local.listMcpServers()) }
            .getOrElse { Resource.Error(it.message ?: "加载失败") }
        else remote.listMcpServers()
    suspend fun createMcpServer(req: McpServerRequest): Resource<McpServer> =
        if (isLocal) runCatching { Resource.Success(local.createMcpServer(req)) }
            .getOrElse { Resource.Error(it.message ?: "创建失败") }
        else remote.createMcpServer(req)
    suspend fun updateMcpServer(id: String, req: McpServerRequest): Resource<McpServer> =
        if (isLocal) runCatching { Resource.Success(local.updateMcpServer(id, req)) }
            .getOrElse { Resource.Error(it.message ?: "更新失败") }
        else remote.updateMcpServer(id, req)
    suspend fun deleteMcpServer(id: String): Resource<Unit> =
        if (isLocal) runCatching { local.deleteMcpServer(id); Resource.Success(Unit) }
            .getOrElse { Resource.Error(it.message ?: "删除失败") }
        else remote.deleteMcpServer(id)
    suspend fun connectMcpServer(id: String): Resource<JsonElement> =
        if (isLocal) Resource.Success(local.connectMcpServer(id)) else remote.connectMcpServer(id)
    suspend fun disconnectMcpServer(id: String): Resource<JsonElement> =
        if (isLocal) Resource.Success(local.disconnectMcpServer(id)) else remote.disconnectMcpServer(id)
    suspend fun mcpServerTools(id: String): Resource<JsonElement> =
        if (isLocal) Resource.Success(local.mcpServerTools(id)) else remote.mcpServerTools(id)
    suspend fun testMcpServer(id: String): Resource<JsonElement> =
        if (isLocal) Resource.Success(local.testMcpServer(id)) else remote.testMcpServer(id)

    // ---- 频道管理 ----
    suspend fun channelPresets(): Resource<List<ChannelPreset>> =
        if (isLocal) localNotSupported("频道管理") else remote.channelPresets()
    suspend fun createChannelFromPreset(presetId: String): Resource<Channel> =
        if (isLocal) localNotSupported("频道管理") else remote.createChannelFromPreset(presetId)
    suspend fun listChannels(): Resource<List<Channel>> =
        if (isLocal) localNotSupported("频道管理") else remote.listChannels()
    suspend fun createChannel(req: ChannelRequest): Resource<Channel> =
        if (isLocal) localNotSupported("频道管理") else remote.createChannel(req)
    suspend fun updateChannel(id: String, req: ChannelRequest): Resource<Channel> =
        if (isLocal) localNotSupported("频道管理") else remote.updateChannel(id, req)
    suspend fun deleteChannel(id: String): Resource<Unit> =
        if (isLocal) localNotSupported("频道管理") else remote.deleteChannel(id)
    /**
     * 切换频道启停。后端只返回 `{success, enabled}`，无完整 Channel 对象，
     * 故返回新的启用状态；调用方一般会再触发 load() 刷新列表。
     */
    suspend fun toggleChannel(id: String): Resource<Boolean> =
        if (isLocal) localNotSupported("频道管理") else remote.toggleChannel(id)

    // ---- 消息过滤 ----
    suspend fun listMessageFilter(): Resource<MessageFilterConfig> =
        if (isLocal) localNotSupported("消息过滤") else remote.listMessageFilter()
    suspend fun createMessageFilterRule(req: MessageFilterRuleRequest): Resource<MessageFilterRule> =
        if (isLocal) localNotSupported("消息过滤") else remote.createMessageFilterRule(req)
    suspend fun updateMessageFilterRule(id: String, channel: String?, sessionId: String?, req: MessageFilterRuleRequest): Resource<MessageFilterRule> =
        if (isLocal) localNotSupported("消息过滤") else remote.updateMessageFilterRule(id, channel, sessionId, req)
    suspend fun deleteMessageFilterRule(id: String, channel: String? = null, sessionId: String? = null): Resource<Unit> =
        if (isLocal) localNotSupported("消息过滤") else remote.deleteMessageFilterRule(id, channel, sessionId)
    suspend fun toggleMessageFilter(enabled: Boolean): Resource<JsonElement> =
        if (isLocal) localNotSupported("消息过滤") else remote.toggleMessageFilter(enabled)

    /** 试验场模型选择，返回不含 API Key 的轻量元数据。 */
    suspend fun getMediaPlaygroundModels(purpose: String): Resource<List<com.nekobot.app.data.model.MediaPlaygroundModel>> = try {
        if (isLocal) {
            Resource.Success(local.listModelsByPurpose(purpose).sortedBy { it.priority }.map { model ->
                com.nekobot.app.data.model.MediaPlaygroundModel(
                    id = model.id, name = model.name,
                    provider = if (purpose == "tts") model.ttsProvider else model.provider.orEmpty().ifBlank { model.protocol },
                    voice = model.ttsVoice, speed = model.ttsSpeed, pitch = model.ttsPitch, volume = model.ttsVolume,
                    canUploadVoice = model.ttsUploadUrl.isNotBlank() || model.baseUrl.contains("siliconflow", true),
                    supportsImageReference = com.nekobot.app.data.local.ai.MultimodalProviderSupport.supportsImageReference(
                        model.provider.orEmpty().ifBlank { model.protocol }, model.model)
                )
            })
        } else {
            val activeId = if (purpose == "tts") {
                when (val active = remote.activeByPurpose()) {
                    is Resource.Success -> runCatching {
                        active.data.asJsonObject.getAsJsonObject("active_models")
                            .getAsJsonObject(purpose).get("active_model_id")?.takeUnless { it.isJsonNull }?.asString
                    }.getOrNull()
                    else -> null
                }
            } else null
            remote.listAiModels().mapData { models ->
                models.orEmpty().filter { it.enabled != false && it.purpose == purpose }
                    .sortedWith(compareByDescending<com.nekobot.app.data.model.AiModel> { activeId != null && it.id == activeId }
                        .thenBy { it.priority ?: Int.MAX_VALUE }).mapNotNull { model ->
                        model.id?.let { id -> com.nekobot.app.data.model.MediaPlaygroundModel(
                            id = id, name = model.displayName,
                            provider = if (purpose == "tts") model.ttsProvider.orEmpty() else model.provider.orEmpty().ifBlank { model.protocol.orEmpty() },
                            voice = model.ttsVoice.orEmpty(), speed = model.ttsSpeed ?: 1f,
                            pitch = model.ttsPitch ?: 1f, volume = model.ttsVolume ?: 1f,
                            canUploadVoice = !model.ttsUploadUrl.isNullOrBlank() || model.baseUrl.orEmpty().contains("siliconflow", true),
                            supportsImageReference = com.nekobot.app.data.local.ai.MultimodalProviderSupport.supportsImageReference(
                                model.provider.orEmpty().ifBlank { model.protocol.orEmpty() }, model.model.orEmpty())
                        ) }
                    }
            }
        }
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        Resource.Error(e.message ?: "模型列表加载失败")
    }

    suspend fun uploadPlaygroundVoice(
        bytes: ByteArray, mimeType: String, name: String, sampleText: String, modelId: String? = null
    ): Resource<TtsVoice> = try {
        require(bytes.isNotEmpty() && bytes.size <= 10 * 1024 * 1024)
        require(name.isNotBlank() && sampleText.isNotBlank())
        val extension = when (mimeType.substringBefore(';').lowercase()) {
            "audio/mpeg", "audio/mp3" -> "mp3"
            "audio/wav", "audio/x-wav", "audio/wave" -> "wav"
            "audio/mp4", "audio/x-m4a" -> "m4a"
            else -> mimeType.substringAfter('/').substringBefore(';')
        }
        val file = MultipartBody.Part.createFormData("file", "voice.$extension",
            bytes.toRequestBody(mimeType.toMediaTypeOrNull()))
        val nameBody = name.toRequestBody("text/plain".toMediaTypeOrNull())
        val textBody = sampleText.toRequestBody("text/plain".toMediaTypeOrNull())
        if (isLocal) Resource.Success(local.uploadLocalTtsVoice(file, nameBody, textBody, modelId, name))
        else remote.uploadTtsVoice(file, nameBody, textBody)
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        Resource.Error(e.message ?: "音色上传失败")
    }

    // ---- TTS 试验场 ----
    suspend fun listTtsVoices(modelId: String? = null): Resource<List<TtsVoice>> =
        if (isLocal) {
            try {
                Resource.Success(local.listLocalTtsVoices(modelId))
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Resource.Error(e.message ?: "本地 TTS 音色加载失败")
            }
        } else {
            remote.listTtsVoices(modelId)
        }
    suspend fun ttsPreview(req: TtsPreviewRequest): Resource<TtsPreviewResponse> =
        if (isLocal) localNotSupported("TTS 试验场") else remote.ttsPreview(req)

    /** 远程预览落到本机缓存后可播放、导出和分享。 */
    suspend fun cacheTtsPreview(url: String): Resource<com.nekobot.app.data.local.LocalAudioResult> = withContext(Dispatchers.IO) {
        val context = appContext ?: return@withContext Resource.Error("应用上下文未初始化")
        val resolved = if (url.startsWith("https://") || url.startsWith("http://")) url
            else "${prefs.serverUrl.trimEnd('/')}/${url.trimStart('/')}"
        remote.downloadTtsPreview(resolved).mapData { bytes ->
            require(bytes.isNotEmpty()) { "TTS 服务未返回音频" }
            val format = com.nekobot.app.data.local.ai.generatedAudioFormat(bytes)
            java.io.File(context.cacheDir, "tts_preview/${java.util.UUID.randomUUID()}.${format.extension}").apply {
                parentFile?.mkdirs()
                writeBytes(bytes)
            }.let { com.nekobot.app.data.local.LocalAudioResult(android.net.Uri.fromFile(it).toString(), format.mimeType, "", "") }
        }
    }
    suspend fun synthesizeRemoteTts(req: TtsPreviewRequest): Resource<TtsPreviewResponse> =
        if (isLocal) localNotSupported("远程 TTS") else remote.synthesizeTts(req)
    suspend fun updateMessageAudioUrl(
        sessionId: String,
        messageId: String,
        audioUrl: String
    ): Resource<Unit> =
        if (isLocal) {
            try {
                local.updateMessageAudioUrl(messageId, audioUrl)
                Resource.Success(Unit)
            } catch (e: Exception) {
                Resource.Error(e.message ?: "保存消息音频失败")
            }
        } else {
            remote.updateMessageAudio(sessionId, messageId, audioUrl).map { }
        }
    suspend fun uploadTtsVoice(file: okhttp3.MultipartBody.Part, customName: okhttp3.RequestBody, text: okhttp3.RequestBody): Resource<TtsVoice> =
        if (isLocal) localNotSupported("TTS 试验场") else remote.uploadTtsVoice(file, customName, text)

    // ---- 角色立绘/头像上传（远程模式专用，本地模式不支持） ----
    suspend fun uploadPortrait(file: okhttp3.MultipartBody.Part): Resource<String> =
        if (isLocal) localNotSupported("立绘上传") else remote.uploadPortrait(file)

    // ---- AI 立绘生成（本地模式直接生成，远程模式异步任务+轮询） ----
    suspend fun generatePortrait(
        characterName: String,
        description: String,
        basicInfo: String,
        personality: String
    ): Resource<JsonElement> =
        if (isLocal) {
            runCatching { Resource.Success(local.generatePortraitLocal(characterName, description, basicInfo, personality)) }
                .getOrElse { Resource.Error(it.message ?: "AI 立绘生成失败") }
        } else {
            remote.generatePortrait(characterName, description, basicInfo, personality)
        }
    suspend fun getPortraitGenerationStatus(taskId: String): Resource<JsonElement> =
        if (isLocal) localNotSupported("AI 立绘生成") else remote.getPortraitGenerationStatus(taskId)

    // ---- 登录令牌 ----
    suspend fun listLoginTokens(): Resource<List<LoginToken>> =
        if (isLocal) localNotSupported("登录令牌") else remote.listLoginTokens()
    suspend fun createLoginToken(req: LoginTokenRequest): Resource<LoginTokenResponse> =
        if (isLocal) localNotSupported("登录令牌") else remote.createLoginToken(req)
    suspend fun deleteLoginToken(tokenHash: String): Resource<Unit> =
        if (isLocal) localNotSupported("登录令牌") else remote.deleteLoginToken(tokenHash)
    suspend fun deleteAllLoginTokens(): Resource<Unit> =
        if (isLocal) localNotSupported("登录令牌") else remote.deleteAllLoginTokens()

    // ---- API Keys ----
    suspend fun listApiKeys(): Resource<List<ApiKey>> =
        if (isLocal) runCatching { Resource.Success(local.listApiKeys()) }
            .getOrElse { Resource.Error(it.message ?: "加载失败") }
        else remote.listApiKeys()
    suspend fun getApiKey(id: String): Resource<ApiKey> =
        if (isLocal) runCatching {
            local.getApiKey(id)?.let { Resource.Success(it) } ?: Resource.Error("API Key 不存在")
        }.getOrElse { Resource.Error(it.message ?: "加载失败") }
        else remote.getApiKey(id)
    suspend fun createApiKey(req: ApiKeyRequest): Resource<ApiKey> =
        if (isLocal) runCatching { Resource.Success(local.createApiKey(req)) }
            .getOrElse { Resource.Error(it.message ?: "创建失败") }
        else remote.createApiKey(req)
    suspend fun updateApiKey(id: String, req: ApiKeyRequest): Resource<ApiKey> =
        if (isLocal) runCatching { Resource.Success(local.updateApiKey(id, req)) }
            .getOrElse { Resource.Error(it.message ?: "更新失败") }
        else remote.updateApiKey(id, req)
    suspend fun deleteApiKey(id: String): Resource<Unit> =
        if (isLocal) runCatching { local.deleteApiKey(id); Resource.Success(Unit) }
            .getOrElse { Resource.Error(it.message ?: "删除失败") }
        else remote.deleteApiKey(id)

    // ==================== 会话归档 ====================
    suspend fun archiveSession(id: String): Resource<JsonElement> {
        return if (isLocal) {
            local.updateSession(id, archived = true)
            Resource.Success(JsonParser.parseString("{\"success\":true,\"archived\":true}"))
        } else remote.archiveSession(id)
    }

    suspend fun restoreSession(id: String): Resource<JsonElement> {
        return if (isLocal) {
            local.updateSession(id, archived = false)
            Resource.Success(JsonParser.parseString("{\"success\":true,\"archived\":false}"))
        } else remote.restoreSession(id)
    }

    // ==================== 故事图 ====================
    suspend fun plotToggle(req: PlotToggleRequest): Resource<JsonElement> =
        if (isLocal) {
            // 本地模式：更新会话的 plotMode 和 plotChoiceStyle
            local.updateSession(
                id = req.sessionId,
                plotMode = req.enabled,
                plotChoiceStyle = req.plotChoiceStyle
            )
            Resource.Success(JsonParser.parseString("{\"success\":true,\"plot_mode\":${req.enabled}}"))
        } else remote.plotToggle(req)

    suspend fun plotRealTimeSyncToggle(body: Map<String, Any>): Resource<JsonElement> =
        if (isLocal) {
            val sid = body["session_id"] as? String
            if (sid.isNullOrEmpty()) {
                Resource.Error("缺少 session_id")
            } else {
                val enabled = body["enabled"] as? Boolean ?: false
                local.updateSession(sid, plotRealTimeSync = enabled)
                Resource.Success(JsonParser.parseString("{\"success\":true}"))
            }
        } else remote.plotRealTimeSyncToggle(body)

    suspend fun plotGraph(conversationId: String): Resource<PlotGraphData> =
        if (isLocal) {
            // 本地模式：从 PlotGraphManager 获取数据
            val mgr = com.nekobot.app.data.local.ai.getGlobalPlotGraphManager()
            val graph = mgr.getGraph(conversationId)
            val gson = Gson()
            Resource.Success(PlotGraphData(
                nodes = (graph["nodes"] as? List<Map<String, Any>>)?.map {
                    gson.fromJson(gson.toJson(it), PlotNodeData::class.java)
                } ?: emptyList(),
                choices = (graph["choices"] as? List<Map<String, Any>>)?.map {
                    gson.fromJson(gson.toJson(it), PlotChoiceData::class.java)
                } ?: emptyList(),
                edges = (graph["edges"] as? List<Map<String, Any>>)?.map {
                    gson.fromJson(gson.toJson(it), PlotEdgeData::class.java)
                } ?: emptyList(),
                activeNodeId = mgr.getActiveNodeId(conversationId)
            ))
        } else remote.plotGraph(conversationId)

    suspend fun plotLatestChoices(conversationId: String): Resource<JsonElement> =
        if (isLocal) {
            val mgr = com.nekobot.app.data.local.ai.getGlobalPlotGraphManager()
            val choices = mgr.getLatestChoices(conversationId)
            val gson = Gson()
            Resource.Success(JsonParser.parseString("{\"choices\":${gson.toJson(choices.map { it.toDict() })}}"))
        } else remote.plotLatestChoices(conversationId)

    suspend fun plotMermaid(conversationId: String): Resource<JsonElement> =
        if (isLocal) {
            val mermaid = com.nekobot.app.data.local.ai.getGlobalPlotGraphManager()
                .generateMermaid(conversationId)
            Resource.Success(JsonParser.parseString(Gson().toJson(mapOf("mermaid" to mermaid))))
        } else remote.plotMermaid(conversationId)

    suspend fun plotSelect(conversationId: String, req: PlotSelectRequest): Resource<JsonElement> =
        if (isLocal) {
            withContext(Dispatchers.IO) {
                val ok = local.selectPlotChoice(req.choiceId)
                if (ok) {
                    Resource.Success(JsonParser.parseString("{\"success\":true,\"choice_id\":\"${req.choiceId}\"}"))
                } else Resource.Error("剧情选项不存在")
            }
        } else remote.plotSelect(conversationId, req)

    suspend fun plotRegenerateChoices(conversationId: String): Resource<JsonElement> =
        if (isLocal) {
            when (val event = local.regeneratePlotChoicesLocal(conversationId).firstOrNull {
                it is RealtimeEvent.PlotChoices || it is RealtimeEvent.Error
            }) {
                is RealtimeEvent.PlotChoices -> Resource.Success(event.choices)
                is RealtimeEvent.Error -> Resource.Error(event.message)
                else -> Resource.Error("未能生成剧情选项")
            }
        } else remote.plotRegenerateChoices(conversationId)

    suspend fun plotRollback(conversationId: String, req: PlotRollbackRequest): Resource<JsonElement> =
        if (isLocal) {
            withContext(Dispatchers.IO) {
                val ok = local.rollbackPlotNode(req.nodeId)
                if (ok) {
                    local.replaceMessagesWithPlotPath(conversationId, req.nodeId)
                    local.syncPlotChoicesFromGraph(conversationId)
                    Resource.Success(JsonParser.parseString("{\"success\":true,\"node_id\":\"${req.nodeId}\"}"))
                } else Resource.Error("剧情节点不存在")
            }
        } else remote.plotRollback(conversationId, req)

    suspend fun plotBranchPreview(conversationId: String, nodeId: String): Resource<JsonElement> =
        if (isLocal) {
            val mgr = com.nekobot.app.data.local.ai.getGlobalPlotGraphManager()
            val path = mgr.materializePath(nodeId)
            val gson = Gson()
            Resource.Success(JsonParser.parseString("{\"node_id\":\"$nodeId\",\"messages\":${gson.toJson(path)}}"))
        } else remote.plotBranchPreview(conversationId, nodeId)

    suspend fun plotSwitch(conversationId: String, req: PlotSwitchRequest): Resource<JsonElement> {
        return if (isLocal) {
            withContext(Dispatchers.IO) {
                if (!local.switchPlotNode(conversationId, req.nodeId)) {
                    return@withContext Resource.Error("剧情节点不存在")
                }
                local.replaceMessagesWithPlotPath(conversationId, req.nodeId)
                local.syncPlotChoicesFromGraph(conversationId)
                Resource.Success(JsonParser.parseString("{\"success\":true,\"node_id\":\"${req.nodeId}\"}"))
            }
        } else remote.plotSwitch(conversationId, req)
    }

    suspend fun plotBranch(conversationId: String, req: PlotBranchRequest): Resource<JsonElement> {
        return if (isLocal) {
            withContext(Dispatchers.IO) {
                val manager = com.nekobot.app.data.local.ai.getGlobalPlotGraphManager()
                val choice = manager.getChoice(req.choiceId)
                    ?: return@withContext Resource.Error("剧情选项不存在")
                if (choice.nodeId != req.nodeId) {
                    return@withContext Resource.Error("选项不属于当前节点")
                }
                val model = local.getActiveModel()
                    ?: return@withContext Resource.Error("未配置激活的 AI 模型")
                if (!local.selectPlotChoice(req.choiceId)) {
                    return@withContext Resource.Error("无法选择该剧情选项")
                }
                var generationError: String? = null
                local.chatWithPipeline(conversationId, choice.text, model).collect { event ->
                    if (event is RealtimeEvent.Error) generationError = event.message
                }
                generationError?.let { Resource.Error(it) }
                    ?: Resource.Success(JsonParser.parseString("{\"success\":true,\"choice_id\":\"${req.choiceId}\"}"))
            }
        } else remote.plotBranch(conversationId, req)
    }

    suspend fun archivePlotBranch(conversationId: String, req: PlotSwitchRequest): Resource<JsonElement> =
        if (isLocal) {
            val node = com.nekobot.app.data.local.ai.getGlobalPlotGraphManager().getNode(req.nodeId)
            if (node == null || node.conversationId != conversationId) {
                Resource.Error("剧情节点不存在")
            } else {
                val count = local.archivePlotBranch(conversationId, req.nodeId)
                if (count > 0) {
                    Resource.Success(JsonParser.parseString("{\"success\":true,\"archived_count\":$count}"))
                } else Resource.Error("该分支没有可归档的对话")
            }
        } else remote.archivePlotBranch(conversationId, req)

    // ==================== 绑定角色 / 消息收藏 ====================
    suspend fun bindCharacter(sessionId: String, req: BindCharacterRequest): Resource<JsonElement> =
        if (isLocal) runCatching { Resource.Success(local.bindCharacter(sessionId, req)) }
            .getOrElse { Resource.Error(it.message ?: "绑定失败") }
        else remote.bindCharacter(sessionId, req)

    suspend fun listMessageFavorites(sessionId: String): Resource<JsonElement> =
        if (isLocal) runCatching { Resource.Success(local.listMessageFavorites(sessionId)) }
            .getOrElse { Resource.Error(it.message ?: "加载失败") }
        else remote.listMessageFavorites(sessionId)

    suspend fun updateMessageFavorites(sessionId: String, req: MessageFavoriteRequest): Resource<JsonElement> =
        if (isLocal) runCatching { Resource.Success(local.updateMessageFavorites(sessionId, req)) }
            .getOrElse { Resource.Error(it.message ?: "保存失败") }
        else remote.updateMessageFavorites(sessionId, req)

    /**
     * 删除指定收藏夹。
     * 本地模式：直接调用 DAO 删除。
     * 远程模式：调用后端 DELETE /api/sessions/{id}/message-favorites/{collectionId} 端点。
     */
    suspend fun deleteMessageFavorite(sessionId: String, collectionId: String): Resource<JsonElement> =
        if (isLocal) runCatching { Resource.Success(local.deleteMessageFavorite(collectionId)) }
            .getOrElse { Resource.Error(it.message ?: "删除失败") }
        else remote.deleteMessageFavorite(sessionId, collectionId)

    // ==================== AI 配置中心 ====================
    suspend fun getAiConfig(): Resource<JsonElement> =
        if (isLocal) runCatching { Resource.Success(local.getAiConfig()) }
            .getOrElse { Resource.Error(it.message ?: "加载失败") }
        else remote.getAiConfig()

    suspend fun updateAiConfig(json: JsonElement): Resource<ApiResult> =
        if (isLocal) runCatching {
            val res = local.updateAiConfig(json)
            val apiResult = ApiResult(
                success = res.takeIf { it.isJsonObject }?.asJsonObject?.get("success")?.asBoolean,
                message = res.takeIf { it.isJsonObject }?.asJsonObject?.get("message")
            )
            Resource.Success(apiResult)
        }.getOrElse { Resource.Error(it.message ?: "保存失败") }
        else remote.updateAiConfig(json)

    suspend fun testAiConfig(json: JsonElement): Resource<com.nekobot.app.data.model.TestResponse> =
        if (isLocal) runCatching {
            val res = local.testAiConfig()
            val obj = res.takeIf { it.isJsonObject }?.asJsonObject
            Resource.Success(
                com.nekobot.app.data.model.TestResponse(
                    success = obj?.get("success")?.asBoolean,
                    message = obj?.get("message")?.asString
                )
            )
        }.getOrElse { Resource.Error(it.message ?: "测试失败") }
        else remote.testAiConfig(json)

    suspend fun getAllPurposesConfig(): Resource<JsonElement> =
        if (isLocal) Resource.Success(local.allPurposes())
        else remote.getAllPurposesConfig()

    // ==================== 故障转移队列 ====================
    suspend fun getFailoverQueue(purpose: String): Resource<JsonElement> =
        if (isLocal) runCatching { Resource.Success(local.getFailoverQueue(purpose)) }
            .getOrElse { Resource.Error(it.message ?: "加载失败") }
        else remote.getFailoverQueue(purpose)

    suspend fun resetFailover(modelId: String? = null): Resource<JsonElement> =
        if (isLocal) runCatching { Resource.Success(local.resetFailover(modelId)) }
            .getOrElse { Resource.Error(it.message ?: "重置失败") }
        else remote.resetFailover(modelId)

    suspend fun reorderFailover(purpose: String, modelIds: List<String>): Resource<JsonElement> {
        return if (isLocal) {
            runCatching {
                val body = JsonObject().apply {
                    addProperty("purpose", purpose)
                    add("model_ids", gson.toJsonTree(modelIds))
                }
                Resource.Success(local.reorderFailover(body))
            }.getOrElse { Resource.Error(it.message ?: "排序失败") }
        } else remote.reorderFailover(purpose, modelIds)
    }

    /**
     * 取单个模型的故障转移详情：本地从 Room + 健康存储 + 用量读取器组装；
     * 远程走 GET /api/ai-models/failover-detail/{modelId}。
     */
    suspend fun getFailoverDetail(
        modelId: String
    ): Resource<com.nekobot.app.data.model.FailoverModelDetail> = if (isLocal) {
        runCatching {
            local.getFailoverDetail(modelId)?.let { Resource.Success(it) }
                ?: Resource.Error("模型不存在: $modelId")
        }.getOrElse { Resource.Error(it.message ?: "加载详情失败") }
    } else {
        remote.getFailoverDetail(modelId)
    }

    /**
     * 更新模型故障转移策略（token 限额 + 超时秒数）。
     * 三个数值字段必须非负，否则直接返回错误，不分发到本地/远程。
     */
    suspend fun updateFailoverPolicy(
        modelId: String,
        tokenLimitDaily: Long,
        tokenLimitWeekly: Long,
        failoverTimeout: Int
    ): Resource<JsonElement> {
        // 非负校验：拦截非法输入
        if (tokenLimitDaily < 0 || tokenLimitWeekly < 0 || failoverTimeout < 0) {
            return Resource.Error("token_limit_daily / token_limit_weekly / failover_timeout 必须为非负数")
        }
        return if (isLocal) {
            runCatching {
                Resource.Success(local.updateFailoverPolicy(modelId, tokenLimitDaily, tokenLimitWeekly, failoverTimeout))
            }.getOrElse { Resource.Error(it.message ?: "更新策略失败") }
        } else {
            remote.updateFailoverPolicy(modelId, tokenLimitDaily, tokenLimitWeekly, failoverTimeout)
        }
    }

    // ==================== WebDAV 备份 ====================
    suspend fun getWebDavConfig(): Resource<WebDavConfig> =
        if (isLocal) {
            runCatching { Resource.Success(localWebDav.getConfig()) }
                .getOrElse { Resource.Error(it.message ?: "读取 WebDAV 配置失败") }
        } else {
            remote.getWebDavConfig()
        }

    suspend fun saveWebDavConfig(config: WebDavConfig): Resource<JsonElement> =
        if (isLocal) {
            runCatching { Resource.Success<JsonElement>(localWebDav.saveConfig(config)) }
                .getOrElse { Resource.Error(it.message ?: "保存 WebDAV 配置失败") }
        } else {
            remote.saveWebDavConfig(config)
        }

    suspend fun testWebDav(req: WebDavTestRequest): Resource<JsonElement> =
        if (isLocal) {
            runCatching { Resource.Success<JsonElement>(localWebDav.testConnection(req)) }
                .getOrElse { Resource.Error(it.message ?: "WebDAV 连接测试失败") }
        } else {
            remote.testWebDav(req)
        }

    suspend fun webDavInfo(): Resource<JsonElement> =
        if (isLocal) {
            runCatching { Resource.Success<JsonElement>(localWebDav.remoteInfo()) }
                .getOrElse { Resource.Error(it.message ?: "查询 WebDAV 信息失败") }
        } else {
            remote.webDavInfo()
        }

    suspend fun webDavBackup(
        req: WebDavBackupRequest,
        onProgress: ((WebDavTransferProgress) -> Unit)? = null
    ): Resource<JsonElement> =
        if (isLocal) {
            runCatching { Resource.Success<JsonElement>(WebDavTransferReporter.track(onProgress) { localWebDav.backup(req) }) }
                .getOrElse { Resource.Error(it.message ?: "WebDAV 备份失败") }
        } else {
            remote.webDavBackup(req)
        }

    suspend fun webDavSync(
        req: WebDavBackupRequest,
        onProgress: ((WebDavTransferProgress) -> Unit)? = null
    ): Resource<JsonElement> =
        if (isLocal) {
            runCatching { Resource.Success<JsonElement>(WebDavTransferReporter.track(onProgress) { localWebDav.sync(req) }) }
                .getOrElse { Resource.Error(it.message ?: "WebDAV 恢复失败") }
        } else {
            remote.webDavSync(req)
        }

    suspend fun webDavPreviewSync(
        req: WebDavBackupRequest,
        onProgress: ((WebDavTransferProgress) -> Unit)? = null
    ): Resource<JsonElement> =
        if (isLocal) {
            runCatching { Resource.Success<JsonElement>(WebDavTransferReporter.track(onProgress) { localWebDav.previewSync(req) }) }
                .getOrElse { Resource.Error(it.message ?: "WebDAV 备份预览失败") }
        } else {
            Resource.Error("WebDAV 内容预览仅支持本地模式")
        }

    suspend fun webDavIncrementalSync(
        req: WebDavBackupRequest,
        onProgress: ((WebDavTransferProgress) -> Unit)? = null
    ): Resource<JsonElement> =
        if (isLocal) {
            runCatching { Resource.Success<JsonElement>(WebDavTransferReporter.track(onProgress) { localWebDav.incrementalSync(req) }) }
                .getOrElse { Resource.Error(it.message ?: "WebDAV 增量同步失败") }
        } else {
            Resource.Error("WebDAV 增量同步仅支持本地模式")
        }

    suspend fun webDavIncrementalHistory(
        req: WebDavBackupRequest,
        onProgress: ((WebDavTransferProgress) -> Unit)? = null
    ): Resource<JsonElement> =
        if (isLocal) {
            runCatching { Resource.Success<JsonElement>(WebDavTransferReporter.track(onProgress) { localWebDav.incrementalHistory(req) }) }
                .getOrElse { Resource.Error(it.message ?: "读取 WebDAV 历史失败") }
        } else {
            Resource.Error("WebDAV 增量历史仅支持本地模式")
        }

    suspend fun webDavResolveIncrementalConflict(
        conflictCopyKey: String,
        req: WebDavBackupRequest,
        onProgress: ((WebDavTransferProgress) -> Unit)? = null
    ): Resource<JsonElement> = if (isLocal) {
        runCatching {
            Resource.Success<JsonElement>(WebDavTransferReporter.track(onProgress) {
                localWebDav.resolveIncrementalConflict(conflictCopyKey, req)
            })
        }.getOrElse { Resource.Error(it.message ?: "解决 WebDAV 同步冲突失败") }
    } else {
        Resource.Error("WebDAV 增量冲突处理仅支持本地模式")
    }

    suspend fun webDavRestoreIncrementalRevision(
        revision: Long,
        req: WebDavBackupRequest,
        onProgress: ((WebDavTransferProgress) -> Unit)? = null
    ): Resource<JsonElement> = if (isLocal) {
        runCatching {
            Resource.Success<JsonElement>(WebDavTransferReporter.track(onProgress) {
                localWebDav.restoreIncrementalRevision(revision, req)
            })
        }.getOrElse { Resource.Error(it.message ?: "恢复 WebDAV 历史修订失败") }
    } else {
        Resource.Error("WebDAV 增量历史恢复仅支持本地模式")
    }

    /** 在当前工作区内移动文件或文件夹到目标目录。 */
    suspend fun moveWorkspaceFile(sessionId: String, filename: String, targetPath: String): Resource<JsonElement> {
        val body = com.google.gson.JsonObject().apply { addProperty("target", targetPath) }
        return if (isLocal) {
            Resource.Success(local.moveWorkspaceFile(sessionId, filename, targetPath))
        } else {
            remote.moveWorkspaceFile(sessionId, filename, body)
        }
    }

    /** 在共享工作区内移动文件或文件夹到目标目录。 */
    suspend fun moveSharedFile(filename: String, targetPath: String): Resource<JsonElement> {
        val body = com.google.gson.JsonObject().apply { addProperty("target", targetPath) }
        return if (isLocal) {
            Resource.Success(local.moveSharedFile(filename, targetPath))
        } else {
            remote.moveSharedFile(filename, body)
        }
    }

    // ==================== 配置迁移 ====================
    suspend fun exportConfig(req: ConfigExportRequest): retrofit2.Response<okhttp3.ResponseBody> =
        if (isLocal) { throw UnsupportedOperationException("本地模式不支持配置迁移") } else remote.exportConfig(req)
    suspend fun importConfig(file: okhttp3.MultipartBody.Part, password: okhttp3.RequestBody, overwrite: okhttp3.RequestBody): Resource<JsonElement> =
        if (isLocal) localNotSupported("配置迁移") else remote.importConfig(file, password, overwrite)

    // ==================== 功能开关 ====================
    suspend fun listSwitches(): Resource<JsonElement> =
        if (isLocal) localNotSupported("功能开关") else remote.listSwitches()
    suspend fun toggleSwitch(req: SwitchStateRequest): Resource<SwitchToggleResponse> =
        if (isLocal) localNotSupported("功能开关") else remote.toggleSwitch(req)

    // ==================== 语音识别（STT）====================
    suspend fun sttTranscribe(audio: okhttp3.MultipartBody.Part, language: okhttp3.RequestBody): Resource<SttTranscribeResponse> =
        if (isLocal) localNotSupported("语音识别") else remote.sttTranscribe(audio, language)

    /**
     * 统一 STT 接口：接受音频字节数组，本地/远程模式均可用。
     * - 本地模式：调用配置的 purpose=stt 激活模型
     * - 远程模式：将字节包装为 multipart 后调用 remote.sttTranscribe
     */
    suspend fun transcribeAudio(
        audioBytes: ByteArray,
        filename: String,
        language: String? = "zh"
    ): Resource<SttTranscribeResponse> = if (isLocal) {
        try {
            val text = local.transcribeSpeech(audioBytes, filename, language)
            Resource.Success(SttTranscribeResponse(success = true, text = text, language = language, provider = "local"))
        } catch (e: Exception) {
            Resource.Error(e.message ?: "本地 STT 识别失败")
        }
    } else {
        try {
            val mediaType = "audio/mpeg".toMediaTypeOrNull()
            val body = audioBytes.toRequestBody(mediaType)
            val part = okhttp3.MultipartBody.Part.createFormData("audio", filename, body)
            val lang = (language ?: "").toRequestBody("text/plain".toMediaTypeOrNull())
            remote.sttTranscribe(part, lang)
        } catch (e: Exception) {
            Resource.Error(e.message ?: "STT 请求异常")
        }
    }

    // ==================== TTS 语音合成（本地优先）====================

    /**
     * 统一 TTS 接口：本地模式走故障转移队列合成并返回缓存 URI；
     * 远程模式暂不支持（远程 TTS 走会话内 session.ttsConfig 触发，由后端推送音频 URL）。
     */
    suspend fun synthesizeAudio(
        text: String,
        voice: String? = null,
        speed: Float? = null,
        pitch: Float? = null,
        volume: Float? = null,
        modelId: String? = null
    ): Resource<com.nekobot.app.data.local.LocalAudioResult> = if (isLocal) {
        try {
            Resource.Success(
                local.synthesizeAudio(
                    text = text,
                    voice = voice,
                    speed = speed,
                    pitch = pitch,
                    volume = volume,
                    modelId = modelId
                )
            )
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Resource.Error(e.message ?: "本地 TTS 合成失败")
        }
    } else {
        Resource.Error("远程模式不支持独立 TTS 合成，请在会话设置中启用 TTS")
    }

    // ==================== 图片生成（本地 + 远程）====================

    /**
     * 消息生图前的可选预处理：用聊天模型把拼接好的生图提示词改写为纯画面描述。
     *
     * 仅本地模式可用（远程模式的聊天模型由后端托管，没有可直连的通用单次对话接口）；
     * 未配置模型、调用失败或输出异常时返回 null，由调用方回退到原始提示词。
     */
    suspend fun rewriteMessageImagePrompt(
        rawPrompt: String,
        sessionId: String? = null
    ): String? {
        if (!isLocal) return null
        return try {
            local.rewriteImageGenerationPrompt(rawPrompt, sessionId)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    /**
     * 统一图片生成接口：
     * - 本地模式：走故障转移队列生成并返回缓存 URI 列表。
     * - 远程模式：从远程 AI 模型列表中筛选 purpose=image_generation 的模型，
     *   直接调用模型供应商的 OpenAI 兼容 /images/generations 端点（后端目前无通用图片生成 API）。
     */
    suspend fun generateImages(
        prompt: String,
        size: String = "1024x1024",
        n: Int = 1,
        referenceImage: ImageGenerationReference? = null,
        modelId: String? = null
    ): Resource<List<com.nekobot.app.data.local.LocalImageResult>> {
        if (isLocal) {
            return try {
                Resource.Success(local.generateImages(prompt, size, n, referenceImage, modelId))
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Resource.Error(e.message ?: "本地图片生成失败")
            }
        }
        return try {
            val allModels = when (val res = remote.listAiModels()) {
                is Resource.Success -> res.data
                is Resource.Error -> return Resource.Error(res.message)
                is Resource.Loading -> return Resource.Error("模型列表加载中")
            }
            val imageModels = allModels
                .filter { it.purpose == "image_generation" && it.enabled != false &&
                    (modelId.isNullOrBlank() || it.id == modelId) }
                .sortedBy { it.priority ?: Int.MAX_VALUE }
            if (imageModels.isEmpty()) {
                return Resource.Error("未配置图片生成模型，请在 AI 配置中心启用 purpose=image_generation 的模型")
            }
            val resolvedModels = imageModels.mapNotNull { model ->
                if (model.apiKey != "********") model else {
                    ServiceContainer.realtimeCredentialStore.get(prefs.serverUrl, model)
                        ?.let { model.copy(apiKey = it) }
                }
            }
            if (resolvedModels.isEmpty()) {
                return Resource.Error(ServiceContainer.getString(com.nekobot.app.R.string.playground_image_key_required))
            }
            Resource.Success(
                local.generateImagesFromRemoteModels(resolvedModels, prompt, size, n, referenceImage)
            )
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Resource.Error(e.message ?: "远程图片生成失败")
        }
    }

    /**
     * 统一视觉识别接口：本地模式走故障转移队列解析图片，返回描述或非阻塞失败标记。
     * 远程模式暂不支持。
     */
    suspend fun describeImage(
        imageUrl: String,
        question: String = "请详细描述这张图片的内容。"
    ): Resource<String> = if (isLocal) {
        try {
            Resource.Success(local.describeImageViaQueue(imageUrl, question))
        } catch (e: Exception) {
            Resource.Error(e.message ?: "本地视觉识别失败")
        }
    } else {
        Resource.Error("远程模式不支持独立视觉识别")
    }

    // ==================== 本地 DB Profile 管理 ====================

    /**
     * 从远程服务器下载 nbotcfg 配置包并导入为新本地 db profile。
     * 流程：POST /api/config-transfer/export 下载 zip → Fernet 解密 → 写入新 db。
     *
     * @param url 远程服务器地址（如 https://server.com）
     * @param token 远程服务器认证 token
     * @param password nbotcfg 加密密码
     * @param profileName 目标 db profile 名（不含扩展名，需唯一）
     * @param displayName profile 显示名
     */
    suspend fun importNbotConfigFromRemote(
        url: String,
        token: String,
        password: String,
        profileName: String,
        displayName: String
    ): NbotConfigImporter.ImportResult {
        val ctx = appContext
            ?: return NbotConfigImporter.ImportResult(false, message = "应用上下文未初始化")
        return NbotConfigImporter.importFromRemote(
            context = ctx,
            url = url,
            token = token,
            password = password,
            profileName = profileName,
            displayName = displayName
        )
    }

}
