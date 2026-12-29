package com.nekobot.app.data.local.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert
import com.nekobot.app.data.local.security.LocalDatabaseSecrets
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

data class SceneFrameRow(
    val id: String,
    @androidx.room.ColumnInfo(name = "variant_index") val variant: Int,
    @androidx.room.ColumnInfo(name = "scene_frames") val frames: String
)

data class SceneRow(
    val sessionId: String, val settings: String?, val interval: Int,
    val messageId: String?, val variant: Int?, val frames: String?
)

// 重抽从目标消息之前读取。用 rowid 区分同一时间写入的消息，与历史分页顺序一致。
private const val SCENE_QUERY = """
    SELECT s.id AS sessionId, s.scene_settings AS settings, s.auto_state_interval AS interval,
           m.id AS messageId, m.variant_index AS variant, m.scene_frames AS frames
    FROM local_sessions s LEFT JOIN local_messages m ON m.id = (
        SELECT r.id FROM local_messages r WHERE r.session_id = s.id AND r.deleted = 0
        AND r.role = 'assistant' AND r.scene_frames IS NOT NULL
        AND (:beforeId IS NULL OR (r.created_at, r.rowid) <
            (SELECT created_at, rowid FROM local_messages WHERE id = :beforeId AND session_id = s.id))
        ORDER BY r.created_at DESC, r.rowid DESC LIMIT 1
    ) WHERE s.id = :sessionId AND s.session_mode = 'character' AND s.companion_mode = 0
    AND s.character_id IS NOT NULL AND s.character_id != ''
"""

@Dao
interface SessionDao {
    @Query(SCENE_QUERY)
    fun observeScene(sessionId: String, beforeId: String? = null): Flow<SceneRow?>

    @Query(SCENE_QUERY)
    suspend fun scene(sessionId: String, beforeId: String? = null): SceneRow?

    @Query("UPDATE local_sessions SET scene_settings = :settings WHERE id = :sessionId")
    suspend fun setSceneSettings(sessionId: String, settings: String)

    @Query("UPDATE local_messages SET scene_frames = :frames WHERE id = :id AND deleted = 0")
    suspend fun setSceneFrames(id: String, frames: String)

    @Query("SELECT id, variant_index, scene_frames FROM local_messages WHERE session_id = :sessionId AND deleted = 0 AND role = 'assistant' AND scene_frames IS NOT NULL ORDER BY created_at DESC, rowid DESC LIMIT 60")
    suspend fun sceneHistory(sessionId: String): List<SceneFrameRow>


    @androidx.room.RawQuery
    suspend fun listSummaries(query: androidx.sqlite.db.SupportSQLiteQuery): List<SessionSummaryRow>

    @androidx.room.RawQuery
    suspend fun countSummaries(query: androidx.sqlite.db.SupportSQLiteQuery): Int

    @Query("SELECT id FROM local_sessions WHERE id GLOB 'temp_*'")
    suspend fun listTemporaryIds(): List<String>

    @Query("SELECT * FROM local_sessions ORDER BY updated_at DESC")
    fun observeAll(): Flow<List<LocalSessionEntity>>

    @Query("SELECT * FROM local_sessions ORDER BY updated_at DESC")
    suspend fun listAll(): List<LocalSessionEntity>

    @Query("SELECT id FROM local_sessions")
    suspend fun listIds(): List<String>

    @Query("SELECT * FROM local_sessions WHERE character_id = :characterId OR instr(COALESCE(character_ids,''), '\"' || :characterId || '\"') > 0 ORDER BY updated_at DESC")
    suspend fun listForCompanionEligibility(characterId: String): List<LocalSessionEntity>

    @Query("SELECT COUNT(*) FROM local_sessions")
    suspend fun count(): Int

    @Query("SELECT COUNT(*) FROM local_sessions WHERE favorite = 1 AND archived = 0")
    suspend fun countFavorites(): Int

    @Query("SELECT * FROM local_sessions WHERE id = :id")
    suspend fun getById(id: String): LocalSessionEntity?

    @Query("SELECT * FROM local_sessions WHERE id = :id")
    fun observeById(id: String): Flow<LocalSessionEntity?>

    @Query("UPDATE local_sessions SET companion_speaking_prompt = COALESCE(companion_speaking_prompt, ''), companion_thinking_prompt = COALESCE(companion_thinking_prompt, :prompt), companion_thinking_enabled = COALESCE(companion_thinking_enabled, :enabled) WHERE companion_mode = 1 AND (companion_speaking_prompt IS NULL OR companion_thinking_prompt IS NULL OR companion_thinking_enabled IS NULL)")
    suspend fun initializeCompanionPrompts(prompt: String, enabled: Boolean)

    @Query("UPDATE local_sessions SET companion_speaking_prompt = :prompt WHERE id = :id AND companion_mode = 1")
    suspend fun updateCompanionSpeakingPrompt(id: String, prompt: String): Int

    @Query("UPDATE local_sessions SET companion_thinking_prompt = :prompt WHERE id = :id AND companion_mode = 1")
    suspend fun updateCompanionThinkingPrompt(id: String, prompt: String): Int

    @Query("UPDATE local_sessions SET companion_thinking_enabled = :enabled WHERE id = :id AND companion_mode = 1")
    suspend fun updateCompanionThinkingEnabled(id: String, enabled: Boolean): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(session: LocalSessionEntity)

    /**
     * 更新已存在的会话：使用 @Update 而非 @Insert(REPLACE)。
     *
     * 原因：@Insert(onConflict = REPLACE) 在主键冲突时会先 DELETE 旧行再 INSERT 新行，
     * 而 local_messages 对 local_sessions 有 ForeignKey(onDelete = CASCADE)，
     * 这会导致会话的所有消息被级联删除——会话详情保存按钮"清空对话内容"的根因。
     * @Update 只生成 UPDATE ... WHERE id=? 语句，不会触发 DELETE/CASCADE。
     */
    @Update
    suspend fun update(session: LocalSessionEntity)

    @Delete
    suspend fun delete(session: LocalSessionEntity)

    @Query("DELETE FROM local_sessions WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("UPDATE local_sessions SET last_message = :lastMessage, message_count = :count, updated_at = :updatedAt WHERE id = :id")
    suspend fun touch(id: String, lastMessage: String, count: Int, updatedAt: String)

    /** 自动命名：仅更新 name 字段（不触碰 last_message/count） */
    @Query("UPDATE local_sessions SET name = :name, updated_at = :updatedAt WHERE id = :id")
    suspend fun updateName(id: String, name: String, updatedAt: String)

    @Query("UPDATE local_sessions SET custom_prompts = :customPrompts, updated_at = :updatedAt WHERE id = :id")
    suspend fun updateCustomPrompts(id: String, customPrompts: String?, updatedAt: String)

    @Query("UPDATE local_sessions SET prompt_stack_debug = :debugJson WHERE id = :id")
    suspend fun updatePromptStackDebug(id: String, debugJson: String)

    @Query("UPDATE local_sessions SET composed_system_prompt = :prompt WHERE id = :id")
    suspend fun updateComposedSystemPrompt(id: String, prompt: String)

    /** 群聊每轮结束后保存调度游标，保证 round_robin 跨轮次连续。 */
    @Query("UPDATE local_sessions SET group_active_speaker = :speakerId, group_turn_count = group_turn_count + 1, updated_at = :updatedAt WHERE id = :id")
    suspend fun advanceGroupTurn(id: String, speakerId: String, updatedAt: String)

    @Query("UPDATE local_sessions SET is_public = :isPublic, share_config = :shareConfig, tts_config = :ttsConfig, proactive_chat = :proactiveChat, updated_at = :updatedAt WHERE id = :id")
    suspend fun updatePublicShareConfig(id: String, isPublic: Boolean, shareConfig: String?, ttsConfig: String?, proactiveChat: String?, updatedAt: String)

    /** nbotcfg 导入后批量改写立绘 URL 为本地路径（portrait / sender_avatar / character_avatar）。 */
    @Query("UPDATE local_sessions SET portrait = :portrait, sender_avatar = :senderAvatar, character_avatar = :characterAvatar WHERE id = :id")
    suspend fun updatePortraits(id: String, portrait: String?, senderAvatar: String?, characterAvatar: String?)

    /**
     * 角色卡立绘变更后，同步刷新所有以该角色为主角的会话立绘快照。
     *
     * 仅更新 character_id = :characterId 的普通会话；群聊会话（character_ids 数组）
     * 不在此更新，因为群聊列表不显示单一角色立绘，消息头像在运行时回查角色卡。
     * - portrait：只在角色卡 portrait 非空时覆盖，避免清空 senderPortrait 兜底值
     * - character_avatar：始终同步角色卡 avatar
     */
    @Query("UPDATE local_sessions SET character_avatar = :characterAvatar, portrait = CASE WHEN :portrait IS NULL OR :portrait = '' THEN portrait ELSE :portrait END WHERE character_id = :characterId")
    suspend fun updatePortraitsByCharacterId(characterId: String, portrait: String?, characterAvatar: String?)

    @Query("UPDATE local_sessions SET character_avatar = :avatar WHERE character_id = :characterId")
    suspend fun updateCharacterAvatar(characterId: String, avatar: String)

    /** Agent 任务列表（todo_write 工具）持久化；不触碰 updated_at，避免影响会话排序。 */
    @Query("UPDATE local_sessions SET agent_todos = :todosJson WHERE id = :id")
    suspend fun updateAgentTodos(id: String, todosJson: String?)

    /** Agent 会话目标（/goal 命令）持久化；不触碰 updated_at，避免影响会话排序。 */
    @Query("UPDATE local_sessions SET agent_goal = :goal WHERE id = :id")
    suspend fun updateAgentGoal(id: String, goal: String?)

    /** Agent 规格任务（/spec 命令）持久化；不触碰 updated_at，避免影响会话排序。 */
    @Query("UPDATE local_sessions SET agent_spec = :specJson WHERE id = :id")
    suspend fun updateAgentSpec(id: String, specJson: String?)

    /** 标记压缩后近期原话的末条消息，不改变会话排序。 */
    @Query("UPDATE local_sessions SET long_conversation_tail_until_id = :messageId WHERE id = :id")
    suspend fun updateLongConversationTailUntilId(id: String, messageId: String?)
}

@Dao
interface MessageDao {
    @Query("SELECT COUNT(*) FROM local_messages WHERE session_id = :sessionId AND deleted = 0 AND role IN ('user', 'assistant')")
    suspend fun countVisibleFinalBySession(sessionId: String): Int

    /** 当前会话最近一条 Agent 压缩摘要；兼容早期仅在正文标记的历史摘要。 */
    @Query(
        "SELECT * FROM local_messages WHERE session_id = :sessionId AND deleted = 0 AND role = 'system' " +
            "AND (source = 'agent_context_summary' OR source LIKE 'agent_context_summary:%' " +
            "OR content LIKE '【已压缩的 Agent 对话】%' OR content LIKE '【历史对话摘要】%') " +
            "ORDER BY created_at DESC, rowid DESC LIMIT 1"
    )
    suspend fun latestAgentSummaryBySession(sessionId: String): LocalMessageEntity?

    /** 只允许更新已有 Agent 压缩摘要；编辑原话导致摘要失效时由仓库层显式调用。 */
    @Query(
        "UPDATE local_messages SET content = :content, source = :source WHERE id = :id AND role = 'system' " +
            "AND (source = 'agent_context_summary' OR source LIKE 'agent_context_summary:%' " +
            "OR content LIKE '【已压缩的 Agent 对话】%' OR content LIKE '【历史对话摘要】%')"
    )
    suspend fun updateSummaryBoundary(id: String, content: String, source: String): Int

    /** 有压缩边界时，从边界消息开始按稳定游标分页读取上下文。 */
    @Query(
        "SELECT *, rowid AS row_id FROM local_messages WHERE session_id = :sessionId AND deleted = 0 " +
            "AND (created_at > :createdAt OR (created_at = :createdAt AND rowid >= :rowId)) " +
            "ORDER BY created_at ASC, rowid ASC LIMIT :limit"
    )
    suspend fun listRowsAtOrAfterCursor(sessionId: String, createdAt: String, rowId: Long, limit: Int): List<LocalMessageRow>

    @Query(
        "SELECT *, rowid AS row_id FROM local_messages WHERE session_id = :sessionId AND deleted = 0 " +
            "AND role IN ('user', 'assistant') ORDER BY created_at ASC, rowid ASC LIMIT 1"
    )
    suspend fun firstVisibleRow(sessionId: String): LocalMessageRow?

    /** 用户主动补建历史时按稳定游标逐页读取，不一次加载全会话。 */
    @Query(
        "SELECT *, rowid AS row_id FROM local_messages WHERE session_id = :sessionId AND deleted = 0 " +
            "AND role IN ('user', 'assistant') " +
            "AND (created_at > :createdAt OR (created_at = :createdAt AND rowid > :rowId)) " +
            "ORDER BY created_at ASC, rowid ASC LIMIT :limit"
    )
    suspend fun listVisibleRowsAfter(sessionId: String, createdAt: String, rowId: Long, limit: Int): List<LocalMessageRow>

    /** 当前会话可见原话的受限搜索，不把工具历史和思考字段当作聊天正文。 */
    @Query(
        "SELECT * FROM local_messages WHERE session_id = :sessionId AND deleted = 0 " +
            "AND role IN ('user', 'assistant') AND instr(lower(content), lower(:query)) > 0 " +
            "ORDER BY created_at DESC, rowid DESC LIMIT :limit"
    )
    suspend fun searchVisibleFinalBySession(sessionId: String, query: String, limit: Int): List<LocalMessageEntity>

    @Query(
        "SELECT *, rowid AS row_id FROM local_messages WHERE session_id = :sessionId " +
            "AND id = :id AND deleted = 0 AND role IN ('user', 'assistant') LIMIT 1"
    )
    suspend fun visibleAnchorRow(sessionId: String, id: String): LocalMessageRow?

    /** Revalidate only displayed originals, scoped to their conversation and visibility. */
    @Query(
        "SELECT *, rowid AS row_id FROM local_messages WHERE session_id = :sessionId " +
            "AND id IN (:messageIds) AND deleted = 0 AND role IN ('user', 'assistant') " +
            "ORDER BY created_at ASC, rowid ASC"
    )
    suspend fun visibleRowsByIds(sessionId: String, messageIds: List<String>): List<LocalMessageRow>

    @Query(
        "SELECT *, rowid AS row_id FROM local_messages WHERE session_id = :sessionId AND deleted = 0 " +
            "AND role IN ('user', 'assistant') " +
            "AND (created_at < :createdAt OR (created_at = :createdAt AND rowid < :rowId)) " +
            "ORDER BY created_at DESC, rowid DESC LIMIT :limit"
    )
    suspend fun listVisibleBeforeAnchor(sessionId: String, createdAt: String, rowId: Long, limit: Int): List<LocalMessageRow>

    @Query(
        "SELECT *, rowid AS row_id FROM local_messages WHERE session_id = :sessionId AND deleted = 0 " +
            "AND role IN ('user', 'assistant') " +
            "AND (created_at > :createdAt OR (created_at = :createdAt AND rowid > :rowId)) " +
            "ORDER BY created_at ASC, rowid ASC LIMIT :limit"
    )
    suspend fun listVisibleAfterAnchor(sessionId: String, createdAt: String, rowId: Long, limit: Int): List<LocalMessageRow>

    @Transaction
    suspend fun readVisibleWindow(sessionId: String, anchorId: String, before: Int, after: Int): List<LocalMessageEntity> {
        val anchor = visibleAnchorRow(sessionId, anchorId) ?: return emptyList()
        val previous = listVisibleBeforeAnchor(sessionId, anchor.message.createdAt, anchor.rowId, before.coerceIn(0, 4))
        val following = listVisibleAfterAnchor(sessionId, anchor.message.createdAt, anchor.rowId, after.coerceIn(0, 4))
        return previous.asReversed().map { it.message } + anchor.message + following.map { it.message }
    }

    @Query("SELECT * FROM local_messages ORDER BY created_at ASC")
    suspend fun listAll(): List<LocalMessageEntity>

    @Query("SELECT * FROM local_messages WHERE session_id = :sessionId AND deleted = 0 ORDER BY created_at ASC")
    suspend fun listBySession(sessionId: String): List<LocalMessageEntity>

    @Query("SELECT * FROM local_messages WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): LocalMessageEntity?

    @Query("SELECT * FROM local_messages WHERE deleted = 0 AND role = 'assistant' AND (:sessionId IS NULL OR session_id = :sessionId) ORDER BY rowid DESC LIMIT 30")
    suspend fun diagnosticReplies(sessionId: String?): List<LocalMessageEntity>

    @Query("SELECT * FROM local_messages WHERE session_id = :sessionId AND deleted = 0 AND role = 'user' AND rowid < (SELECT rowid FROM local_messages WHERE id = :replyId AND session_id = :sessionId) ORDER BY rowid DESC LIMIT 1")
    suspend fun diagnosticParent(sessionId: String, replyId: String): LocalMessageEntity?

    @Query(
        "SELECT * FROM local_messages " +
            "WHERE deleted = 0 AND (instr(lower(content), lower(:query)) > 0 OR instr(lower(reasoning_content), lower(:query)) > 0) " +
            "ORDER BY created_at DESC LIMIT :limit"
    )
    suspend fun searchContent(query: String, limit: Int): List<LocalMessageEntity>

    @Query("SELECT * FROM local_messages WHERE id IN (:ids) AND deleted = 0 ORDER BY created_at DESC, rowid DESC")
    suspend fun searchRowsByIds(ids: List<String>): List<LocalMessageEntity>

    @Query("SELECT id FROM local_messages WHERE session_id = :sessionId AND role = 'user' AND content = :content AND deleted = 0 ORDER BY created_at DESC, rowid DESC LIMIT 1")
    suspend fun findUserMessageId(sessionId: String, content: String): String?

    @Query("SELECT * FROM local_messages WHERE session_id = :sessionId AND deleted = 0 ORDER BY created_at ASC")
    fun observeBySession(sessionId: String): Flow<List<LocalMessageEntity>>

    @Query("SELECT COUNT(*) FROM local_messages WHERE session_id = :sessionId AND deleted = 0")
    suspend fun countBySession(sessionId: String): Int

    /** 首页轻聊草稿结算：用户是否真的说过话。 */
    @Query("SELECT COUNT(*) FROM local_messages WHERE session_id = :sessionId AND role = 'user' AND deleted = 0")
    suspend fun countUserMessagesBySession(sessionId: String): Int

    @Query("SELECT * FROM local_messages WHERE session_id = :sessionId AND role = 'user' AND deleted = 0 ORDER BY created_at DESC LIMIT 1")
    suspend fun latestUserBySession(sessionId: String): LocalMessageEntity?
    @Query("SELECT * FROM local_messages WHERE session_id = :sessionId AND deleted = 0 AND role IN ('user','assistant') ORDER BY created_at DESC, rowid DESC LIMIT 1")
    suspend fun latestCompanionDialogue(sessionId: String): LocalMessageEntity?

    @Query("SELECT * FROM local_messages WHERE session_id = :sessionId AND source = :source AND deleted = 0 ORDER BY created_at DESC LIMIT 1")
    suspend fun latestBySource(sessionId: String, source: String): LocalMessageEntity?

    @Query("SELECT COUNT(*) FROM local_messages WHERE role = 'user'")
    suspend fun countUserMessages(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(message: LocalMessageEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(messages: List<LocalMessageEntity>)

    @Query("DELETE FROM local_messages WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM local_messages WHERE session_id = :sessionId")
    suspend fun deleteBySession(sessionId: String)

    @Query("DELETE FROM local_messages WHERE session_id = :sessionId AND created_at >= :createdAt")
    suspend fun deleteFromMessageOnwards(sessionId: String, createdAt: String)

    /** 更新指定消息的进度卡片 JSON（agent 模式持久化 thinking_cards）。 */
    @Query("UPDATE local_messages SET thinking_cards = :json WHERE id = :id")
    suspend fun updateThinkingCards(id: String, json: String?)

    @Query("UPDATE local_messages SET audio_url = :audioUrl, audio_updated_at = :updatedAt WHERE id = :id")
    suspend fun updateAudioUrl(id: String, audioUrl: String?, updatedAt: String)

    /** 更新单条消息正文（用户/AI 消息编辑；不触发重新生成），同时作废与旧正文绑定的语音。 */
    @Query("UPDATE local_messages SET content = :content, audio_url = NULL, audio_updated_at = NULL WHERE id = :id")
    suspend fun updateContent(id: String, content: String)

    /** 续写落库：正文追加后旧语音作废，同步本条消息展示的 token / 耗时统计。 */
    @Query(
        "UPDATE local_messages SET content = :content, reasoning_content = :reasoningContent, " +
            "model = :model, input_tokens = :inputTokens, output_tokens = :outputTokens, " +
            "duration_ms = :durationMs, audio_url = NULL, audio_updated_at = NULL " +
            "WHERE id = :id"
    )
    suspend fun updateAfterContinuation(
        id: String,
        content: String,
        reasoningContent: String?,
        model: String?,
        inputTokens: Int?,
        outputTokens: Int?,
        durationMs: Double?
    )

    /** 软删除 / 恢复单条消息。 */
    @Query("UPDATE local_messages SET deleted = :deleted WHERE id = :id")
    suspend fun updateDeleted(id: String, deleted: Boolean)

    // ===== 单行体积自愈（SQLiteBlobTooBigException 防护）=====

    /**
     * 找出五大 TEXT 字段合计字节数超过预算的消息 id。
     *
     * `length(CAST(x AS BLOB))` 在 SQLite 引擎内部按 UTF-8 字节计数，不把大字段
     * 搬进 CursorWindow，因此这条查询本身对超限行也是安全的。
     */
    @Query(
        "SELECT id FROM local_messages WHERE (:sessionId IS NULL OR session_id = :sessionId) AND deleted = 0 " +
            "AND COALESCE(length(CAST(content AS BLOB)),0) + COALESCE(length(CAST(reasoning_content AS BLOB)),0) " +
            "+ COALESCE(length(CAST(thinking_cards AS BLOB)),0) + COALESCE(length(CAST(tool_call_history AS BLOB)),0) " +
            "+ COALESCE(length(CAST(knowledge_citations AS BLOB)),0) > :byteLimit"
    )
    suspend fun listOversizedMessageIds(sessionId: String?, byteLimit: Long): List<String>

    /** 单条消息各大 TEXT 字段的字节数（只回传数字）。 */
    @Query(
        "SELECT COALESCE(length(CAST(content AS BLOB)),0) AS content, " +
            "COALESCE(length(CAST(reasoning_content AS BLOB)),0) AS reasoning_content, " +
            "COALESCE(length(CAST(thinking_cards AS BLOB)),0) AS thinking_cards, " +
            "COALESCE(length(CAST(tool_call_history AS BLOB)),0) AS tool_call_history, " +
            "COALESCE(length(CAST(knowledge_citations AS BLOB)),0) AS knowledge_citations " +
            "FROM local_messages WHERE id = :id"
    )
    suspend fun getFieldSizes(id: String): MessageFieldSizes?

    /** 分块读取超限字段：每次只取一小段，避免整行进 CursorWindow。 */
    @Query("SELECT substr(content, :offset, :length) FROM local_messages WHERE id = :id")
    suspend fun readContentChunk(id: String, offset: Int, length: Int): String?

    @Query("SELECT substr(reasoning_content, :offset, :length) FROM local_messages WHERE id = :id")
    suspend fun readReasoningContentChunk(id: String, offset: Int, length: Int): String?

    @Query("SELECT substr(thinking_cards, :offset, :length) FROM local_messages WHERE id = :id")
    suspend fun readThinkingCardsChunk(id: String, offset: Int, length: Int): String?

    @Query("SELECT substr(tool_call_history, :offset, :length) FROM local_messages WHERE id = :id")
    suspend fun readToolCallHistoryChunk(id: String, offset: Int, length: Int): String?

    @Query("SELECT substr(knowledge_citations, :offset, :length) FROM local_messages WHERE id = :id")
    suspend fun readKnowledgeCitationsChunk(id: String, offset: Int, length: Int): String?

    /** 体积自愈专用：把超限字段的正文替换为头部片段（调用方已把完整内容转存文件）。 */
    @Query("UPDATE local_messages SET reasoning_content = :value WHERE id = :id")
    suspend fun updateReasoningContent(id: String, value: String?)

    @Query("UPDATE local_messages SET tool_call_history = :value WHERE id = :id")
    suspend fun updateToolCallHistory(id: String, value: String?)

    @Query("UPDATE local_messages SET knowledge_citations = :value WHERE id = :id")
    suspend fun updateKnowledgeCitations(id: String, value: String?)

    /**
     * swipes：把消息正文替换为指定候选，并记录候选总数。
     *
     * content / reasoning_content 始终保持为当前选中候选的正文，因此历史回放、
     * 上下文组装与导出都无需感知候选表；候选明细保存在 local_message_variants。
     *
     * 同时清空 `audio_url`：TTS 是按正文合成的，换候选（或重抽）之后旧音频已经对不上文本，
     * 留着会让用户「看着 A 版、听到 B 版」。
     */
    @Query(
        "UPDATE local_messages SET content = :content, reasoning_content = :reasoningContent, " +
            "model = :model, input_tokens = :inputTokens, output_tokens = :outputTokens, " +
            "duration_ms = :durationMs, variant_index = :variantIndex, variant_count = :variantCount, " +
            "audio_url = NULL, audio_updated_at = NULL " +
            "WHERE id = :id"
    )
    suspend fun updateVariantSelection(
        id: String,
        content: String,
        reasoningContent: String?,
        model: String?,
        inputTokens: Int?,
        outputTokens: Int?,
        durationMs: Double?,
        variantIndex: Int,
        variantCount: Int
    )

    /** 只更新候选下标（候选明细已在 local_message_variants 中落库）。 */
    @Query("UPDATE local_messages SET variant_index = :variantIndex, variant_count = :variantCount WHERE id = :id")
    suspend fun updateVariantIndex(id: String, variantIndex: Int, variantCount: Int)

    /** 更新本条回复用过的模型与 Token 用量（swipes 重抽后同步成新候选的记录）。 */
    @Query("UPDATE local_messages SET model_usage = :modelUsage WHERE id = :id")
    suspend fun updateModelUsage(id: String, modelUsage: String?)

    @Query("SELECT * FROM local_messages WHERE session_id = :sessionId AND created_at < :createdAt AND deleted = 0 ORDER BY created_at ASC")
    suspend fun listBefore(sessionId: String, createdAt: String): List<LocalMessageEntity>

    // ===== 聊天历史分页 =====

    /**
     * 取会话最近 limit 条消息（时间倒序，上层反转成升序）。
     *
     * 排序以 rowid 兜底：导入历史常出现同一秒的多条消息，仅按 created_at 排序时
     * 分页边界不稳定（丢条/重复），rowid 即插入顺序，同秒内稳定且与列表顺序一致。
     */
    @Query(
        "SELECT *, rowid AS row_id FROM local_messages " +
            "WHERE session_id = :sessionId AND deleted = 0 " +
            "ORDER BY created_at DESC, rowid DESC LIMIT :limit"
    )
    suspend fun listRecentRows(sessionId: String, limit: Int): List<LocalMessageRow>

    /** 取严格早于游标 `(createdAt, rowId)` 的最近 limit 条消息（时间倒序，上层反转成升序）。 */
    @Query(
        "SELECT *, rowid AS row_id FROM local_messages " +
            "WHERE session_id = :sessionId AND deleted = 0 " +
            "AND (created_at < :createdAt OR (created_at = :createdAt AND rowid < :rowId)) " +
            "ORDER BY created_at DESC, rowid DESC LIMIT :limit"
    )
    suspend fun listRowsBefore(sessionId: String, createdAt: String, rowId: Long, limit: Int): List<LocalMessageRow>

    /** 解析某条消息的分页游标 `(created_at, rowid)`。 */
    @Query("SELECT created_at, rowid AS row_id FROM local_messages WHERE id = :id LIMIT 1")
    suspend fun cursorOf(id: String): LocalMessageCursor?

    // ===== Token 用量统计 =====

    /** 今日 assistant 消息的 token 用量（input/output/total）。 */
    @Query("SELECT COALESCE(SUM(input_tokens),0) AS total FROM local_messages WHERE role='assistant' AND created_at >= :todayStart")
    suspend fun todayInputTokens(todayStart: String): Int

    @Query("SELECT COALESCE(SUM(output_tokens),0) FROM local_messages WHERE role='assistant' AND created_at >= :todayStart")
    suspend fun todayOutputTokens(todayStart: String): Int

    @Query("SELECT COALESCE(SUM(input_tokens),0)+COALESCE(SUM(output_tokens),0) FROM local_messages WHERE role='assistant' AND created_at >= :monthStart")
    suspend fun monthTokens(monthStart: String): Int

    @Query("SELECT COALESCE(SUM(input_tokens),0)+COALESCE(SUM(output_tokens),0) FROM local_messages WHERE role='assistant'")
    suspend fun totalTokens(): Int

    @Query("SELECT COUNT(*) FROM local_messages WHERE role='assistant'")
    suspend fun assistantMessageCount(): Int

    /** 全部 assistant 消息（含 token / model），用于排行榜与明细。 */
    @Query("SELECT * FROM local_messages WHERE role='assistant' ORDER BY created_at DESC")
    suspend fun listAllAssistant(): List<LocalMessageEntity>

    /**
     * Token 用量回补专用的轻量查询。
     *
     * 只取记账需要的列，正文在 SQL 侧截断（指纹去重够用），并跳过没有 token 数值的消息；
     * 避免 `SELECT *` 把整段正文、思考卡片、工具调用历史一并读进内存。
     */
    @Query(
        "SELECT id, session_id, model, input_tokens, output_tokens, timestamp, created_at, " +
            "substr(content, 1, 512) AS content FROM local_messages " +
            "WHERE role = 'assistant' AND input_tokens IS NOT NULL AND output_tokens IS NOT NULL " +
            "AND (input_tokens > 0 OR output_tokens > 0) ORDER BY created_at DESC"
    )
    suspend fun listTokenUsageMessages(): List<TokenUsageMessageRow>

    @Query("SELECT * FROM local_messages WHERE role='assistant' AND created_at >= :start AND created_at < :end ORDER BY created_at DESC")
    suspend fun listAssistantInRange(start: String, end: String): List<LocalMessageEntity>
}

@Dao
interface MessageImageDao {
    @Query("SELECT * FROM local_message_images WHERE session_id = :sessionId ORDER BY created_at ASC")
    fun observeBySession(sessionId: String): Flow<List<LocalMessageImageEntity>>

    @Query("SELECT * FROM local_message_images WHERE session_id = :sessionId ORDER BY created_at ASC")
    suspend fun listBySession(sessionId: String): List<LocalMessageImageEntity>

    @Query("SELECT * FROM local_message_images ORDER BY created_at ASC")
    suspend fun listAll(): List<LocalMessageImageEntity>

    @Query("SELECT * FROM local_message_images WHERE id = :id")
    suspend fun getById(id: String): LocalMessageImageEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(image: LocalMessageImageEntity)

    @Query("DELETE FROM local_message_images WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM local_message_images WHERE message_id = :messageId")
    suspend fun deleteByMessageId(messageId: String)

    @Query("DELETE FROM local_message_images WHERE session_id = :sessionId")
    suspend fun deleteBySession(sessionId: String)
}

/**
 * swipes 候选回复 DAO。
 *
 * 每条助手消息的候选按 variant_index 升序保存；消息本体始终等于当前选中候选，
 * 因此只有切换候选与重新生成时会写这张表。
 */
@Dao
interface MessageVariantDao {
    @Query("SELECT v.* FROM local_message_variants v JOIN local_messages m ON m.id=v.message_id AND m.session_id=v.session_id WHERE v.session_id=:sessionId AND m.deleted=0 AND m.role='assistant' ORDER BY v.created_at DESC,v.rowid DESC LIMIT 1")
    suspend fun latestCompanionVariant(sessionId: String): LocalMessageVariantEntity?
    @Query("SELECT * FROM local_message_variants WHERE message_id = :messageId ORDER BY variant_index ASC")
    suspend fun listByMessage(messageId: String): List<LocalMessageVariantEntity>

    @Query("SELECT * FROM local_message_variants WHERE session_id = :sessionId ORDER BY variant_index ASC")
    suspend fun listBySession(sessionId: String): List<LocalMessageVariantEntity>

    @Query("SELECT * FROM local_message_variants WHERE message_id = :messageId AND variant_index = :index LIMIT 1")
    suspend fun getByIndex(messageId: String, index: Int): LocalMessageVariantEntity?

    @Query("SELECT COUNT(*) FROM local_message_variants WHERE message_id = :messageId")
    suspend fun countByMessage(messageId: String): Int

    /** 最大候选下标；无候选时返回 -1，便于直接 +1 作为新候选下标。 */
    @Query("SELECT COALESCE(MAX(variant_index), -1) FROM local_message_variants WHERE message_id = :messageId")
    suspend fun maxIndex(messageId: String): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(variant: LocalMessageVariantEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(variants: List<LocalMessageVariantEntity>)

    @Query("UPDATE local_message_variants SET state_bundle_json = :stateBundle WHERE message_id = :messageId AND variant_index = :variantIndex")
    suspend fun updateStateBundle(messageId: String, variantIndex: Int, stateBundle: String?)

    @Query("DELETE FROM local_message_variants WHERE message_id = :messageId")
    suspend fun deleteByMessage(messageId: String)

    @Query("DELETE FROM local_message_variants WHERE session_id = :sessionId")
    suspend fun deleteBySession(sessionId: String)
}

@Dao
interface LocalSubagentTaskDao {
    @Upsert
    fun upsertTasks(tasks: List<LocalSubagentTaskEntity>)

    @Upsert
    fun upsert(task: LocalSubagentTaskEntity)

    @Query("SELECT * FROM local_subagent_tasks WHERE task_id = :taskId LIMIT 1")
    fun get(taskId: String): LocalSubagentTaskEntity?

    @Query("SELECT * FROM local_subagent_tasks WHERE session_id = :sessionId ORDER BY created_at DESC")
    fun listForSession(sessionId: String): List<LocalSubagentTaskEntity>

    @Query("SELECT * FROM local_subagent_tasks ORDER BY created_at DESC")
    fun listAll(): List<LocalSubagentTaskEntity>

    @Query("DELETE FROM local_subagent_tasks WHERE session_id = :sessionId")
    fun deleteForSession(sessionId: String)

    @Query("DELETE FROM local_subagent_tasks WHERE task_id = :taskId")
    fun delete(taskId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsertMessage(message: LocalSubagentMessageEntity)

    @Upsert
    fun upsertToolCall(call: LocalSubagentToolCallEntity)

    @Query("SELECT * FROM local_subagent_tool_calls WHERE task_id = :taskId AND execution_generation = :generation AND call_id = :callId LIMIT 1")
    fun getToolCall(taskId: String, generation: Int, callId: String): LocalSubagentToolCallEntity?

    @Query("SELECT * FROM local_subagent_tool_calls WHERE task_id = :taskId AND call_id = :callId ORDER BY execution_generation DESC LIMIT 1")
    fun getLatestToolCall(taskId: String, callId: String): LocalSubagentToolCallEntity?

    @Query("SELECT * FROM local_subagent_tool_calls WHERE task_id = :taskId ORDER BY execution_generation ASC, assistant_sequence ASC")
    fun listToolCalls(taskId: String): List<LocalSubagentToolCallEntity>

    @Transaction
    fun persistMessageCheckpoint(
        task: LocalSubagentTaskEntity,
        message: LocalSubagentMessageEntity,
        toolCalls: List<LocalSubagentToolCallEntity>
    ) {
        upsert(task)
        upsertMessage(message)
        toolCalls.forEach(::upsertToolCall)
    }

    @Transaction
    fun persistToolCallCheckpoint(task: LocalSubagentTaskEntity, call: LocalSubagentToolCallEntity) {
        upsert(task)
        upsertToolCall(call)
    }

    @Query("SELECT * FROM local_subagent_messages WHERE task_id = :taskId ORDER BY sequence ASC")
    fun listMessages(taskId: String): List<LocalSubagentMessageEntity>

    @Query("DELETE FROM local_subagent_messages WHERE task_id = :taskId")
    fun deleteMessages(taskId: String)

    @Query("DELETE FROM local_subagent_tool_calls WHERE task_id = :taskId")
    fun deleteToolCalls(taskId: String)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    fun insertNoticeIfAbsent(notice: LocalAgentNoticeEntity): Long

    @Query("SELECT * FROM local_agent_notices WHERE delivery_state = 'pending' ORDER BY created_at ASC")
    fun listPendingNotices(): List<LocalAgentNoticeEntity>

    @Query("UPDATE local_agent_notices SET delivery_state = 'delivered', delivered_at = :deliveredAt, consumed_by_run_id = :runId WHERE notice_id = :noticeId AND delivery_state = 'pending'")
    fun markNoticeDelivered(noticeId: String, deliveredAt: Long, runId: String?): Int

    @Query("UPDATE local_agent_notices SET parent_task_id = :parentTaskId WHERE notice_id = :noticeId AND delivery_state = 'pending'")
    fun retargetPendingNotice(noticeId: String, parentTaskId: String?): Int
}

@Dao
interface AgentRunDao {
    @Query("SELECT * FROM local_agent_runs WHERE session_id = :sessionId LIMIT 1")
    fun observeBySession(sessionId: String): Flow<LocalAgentRunEntity?>

    @Query("SELECT * FROM local_agent_runs WHERE session_id = :sessionId LIMIT 1")
    suspend fun getBySession(sessionId: String): LocalAgentRunEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(run: LocalAgentRunEntity)

    @Query(
        "UPDATE local_agent_runs SET stage = :stage, last_tool_name = :lastToolName, " +
            "updated_at = :updatedAt WHERE session_id = :sessionId AND run_id = :runId"
    )
    suspend fun updateStage(
        sessionId: String,
        runId: String,
        stage: String,
        lastToolName: String?,
        updatedAt: String
    )

    @Query(
        "UPDATE local_agent_runs SET status = 'running', stage = :stage, " +
            "checkpoint_history = :checkpointHistory, completed_tool_calls = :completedToolCalls, " +
            "last_tool_name = :lastToolName, last_error = NULL, updated_at = :updatedAt " +
            "WHERE session_id = :sessionId AND run_id = :runId"
    )
    suspend fun updateCheckpoint(
        sessionId: String,
        runId: String,
        stage: String,
        checkpointHistory: String?,
        completedToolCalls: Int,
        lastToolName: String?,
        updatedAt: String
    )

    @Query(
        "UPDATE local_agent_runs SET status = :status, stage = :stage, " +
            "checkpoint_history = COALESCE(:checkpointHistory, checkpoint_history), " +
            "completed_tool_calls = CASE WHEN :completedToolCalls >= 0 THEN :completedToolCalls ELSE completed_tool_calls END, " +
            "last_error = :lastError, assistant_message_id = :assistantMessageId, updated_at = :updatedAt " +
            "WHERE session_id = :sessionId AND run_id = :runId"
    )
    suspend fun markStatus(
        sessionId: String,
        runId: String,
        status: String,
        stage: String,
        checkpointHistory: String?,
        completedToolCalls: Int,
        lastError: String?,
        assistantMessageId: String?,
        updatedAt: String
    )

    @Query(
        "UPDATE local_agent_runs SET status = 'paused', updated_at = :updatedAt " +
            "WHERE session_id = :sessionId AND status = 'running'"
    )
    suspend fun pauseRunning(sessionId: String, updatedAt: String)

    @Query(
        "UPDATE local_agent_runs SET status = 'paused', updated_at = :updatedAt " +
            "WHERE status = 'running'"
    )
    suspend fun pauseAllRunning(updatedAt: String)

    @Query("UPDATE local_agent_runs SET status = 'paused', last_error = :reason, updated_at = :updatedAt WHERE status = 'running'")
    suspend fun pauseAllRunningWithReason(updatedAt: String, reason: String)

    @Query(
        "UPDATE local_agent_runs SET assistant_message_id = :messageId, updated_at = :updatedAt " +
            "WHERE session_id = :sessionId AND run_id = :runId"
    )
    suspend fun updateAssistantMessageId(
        sessionId: String,
        runId: String,
        messageId: String,
        updatedAt: String
    )

    @Query("DELETE FROM local_agent_runs WHERE session_id = :sessionId")
    suspend fun deleteBySession(sessionId: String)

    @Query("DELETE FROM local_agent_runs WHERE session_id = :sessionId AND run_id = :runId")
    suspend fun deleteRun(sessionId: String, runId: String)

    // ---- 恢复代次约束：旧代次迟到回调不能更新或删除新代次记录 ----

    @Query(
        "UPDATE local_agent_runs SET stage = :stage, last_tool_name = :lastToolName, " +
            "updated_at = :updatedAt WHERE session_id = :sessionId AND run_id = :runId " +
            "AND recovery_generation = :generation"
    )
    suspend fun updateStageForGeneration(
        sessionId: String,
        runId: String,
        generation: Int,
        stage: String,
        lastToolName: String?,
        updatedAt: String
    )

    @Query(
        "UPDATE local_agent_runs SET status = 'running', stage = :stage, " +
            "checkpoint_history = :checkpointHistory, completed_tool_calls = :completedToolCalls, " +
            "last_tool_name = :lastToolName, last_error = NULL, updated_at = :updatedAt " +
            "WHERE session_id = :sessionId AND run_id = :runId AND recovery_generation = :generation"
    )
    suspend fun updateCheckpointForGeneration(
        sessionId: String,
        runId: String,
        generation: Int,
        stage: String,
        checkpointHistory: String?,
        completedToolCalls: Int,
        lastToolName: String?,
        updatedAt: String
    )

    @Query(
        "UPDATE local_agent_runs SET status = :status, stage = :stage, " +
            "checkpoint_history = COALESCE(:checkpointHistory, checkpoint_history), " +
            "completed_tool_calls = CASE WHEN :completedToolCalls >= 0 THEN :completedToolCalls ELSE completed_tool_calls END, " +
            "last_error = :lastError, assistant_message_id = :assistantMessageId, updated_at = :updatedAt " +
            "WHERE session_id = :sessionId AND run_id = :runId AND recovery_generation = :generation"
    )
    suspend fun markStatusForGeneration(
        sessionId: String,
        runId: String,
        generation: Int,
        status: String,
        stage: String,
        checkpointHistory: String?,
        completedToolCalls: Int,
        lastError: String?,
        assistantMessageId: String?,
        updatedAt: String
    )

    @Query(
        "UPDATE local_agent_runs SET assistant_message_id = :messageId, updated_at = :updatedAt " +
            "WHERE session_id = :sessionId AND run_id = :runId AND recovery_generation = :generation"
    )
    suspend fun updateAssistantMessageIdForGeneration(
        sessionId: String,
        runId: String,
        generation: Int,
        messageId: String,
        updatedAt: String
    )

    @Query("DELETE FROM local_agent_runs WHERE session_id = :sessionId AND run_id = :runId AND recovery_generation = :generation")
    suspend fun deleteRunForGeneration(sessionId: String, runId: String, generation: Int): Int
}

/**
 * Agent 一轮任务内逐条追加的工具消息轨迹。
 *
 * 与 [AgentRunDao] 的检查点互补：检查点只保存“恢复到哪个安全边界”，
 * 真正的工具消息正文按行落库，避免单个 TEXT 行膨胀到数 MB（Android SQLite
 * 的 CursorWindow 单行上限约 2MB，超限时整张表都读不出来）。
 */
@Dao
interface AgentToolMessageDao {
    @Insert
    suspend fun insert(message: LocalAgentToolMessageEntity): Long

    @Query("UPDATE local_agent_tool_messages SET payload = :payload WHERE session_id = :sessionId AND id = :id")
    suspend fun updatePayload(sessionId: String, id: Long, payload: String)

    @Query("DELETE FROM local_agent_tool_messages WHERE session_id = :sessionId AND id = :id")
    suspend fun deleteById(sessionId: String, id: Long)

    @Query("SELECT run_id FROM local_agent_tool_messages WHERE session_id = :sessionId AND storage_format = 0 ORDER BY id DESC LIMIT 1")
    suspend fun latestLegacyRunId(sessionId: String): String?

    /** 按写入顺序返回整轮工具消息，用于中断恢复；同一 run 的所有恢复代次都保留。 */
    @Query("SELECT * FROM local_agent_tool_messages WHERE session_id = :sessionId AND run_id = :runId ORDER BY id ASC")
    suspend fun listByRun(sessionId: String, runId: String): List<LocalAgentToolMessageEntity>

    /** 当前恢复代次的有效轨迹，旧代次回调不能读写或删除新代次数据。 */
    @Query("SELECT * FROM local_agent_tool_messages WHERE session_id = :sessionId AND run_id = :runId AND recovery_generation = :generation ORDER BY id ASC")
    suspend fun listBySessionGeneration(
        sessionId: String,
        runId: String,
        generation: Int
    ): List<LocalAgentToolMessageEntity>

    @Query("SELECT COUNT(*) FROM local_agent_tool_messages WHERE session_id = :sessionId AND run_id = :runId AND recovery_generation = :generation")
    suspend fun countBySessionGeneration(sessionId: String, runId: String, generation: Int): Int

    @Query("SELECT COUNT(*) FROM local_agent_tool_messages WHERE session_id = :sessionId AND run_id = :runId")
    suspend fun countByRun(sessionId: String, runId: String): Int

    @Query("SELECT COUNT(*) FROM local_agent_tool_messages WHERE session_id = :sessionId")
    suspend fun countBySession(sessionId: String): Int

    @Query("DELETE FROM local_agent_tool_messages WHERE session_id = :sessionId")
    suspend fun deleteBySession(sessionId: String)

    @Query("DELETE FROM local_agent_tool_messages WHERE session_id = :sessionId AND run_id = :runId")
    suspend fun deleteByRun(sessionId: String, runId: String)

    @Query("DELETE FROM local_agent_tool_messages WHERE session_id = :sessionId AND run_id = :runId AND recovery_generation = :generation")
    suspend fun deleteBySessionGeneration(sessionId: String, runId: String, generation: Int)

    /** 丢弃末尾未完成的工具块（中断发生在一批工具执行中间时）。 */
    @Query("DELETE FROM local_agent_tool_messages WHERE session_id = :sessionId AND id >= :fromId")
    suspend fun deleteFromId(sessionId: String, fromId: Long)

    @Query("DELETE FROM local_agent_tool_messages WHERE session_id = :sessionId AND run_id = :runId AND id >= :fromId")
    suspend fun deleteFromIdForRun(sessionId: String, runId: String, fromId: Long)
}

@Dao
interface CharacterDao {
    @Query("UPDATE local_characters SET name=:name, description=:bio, system_prompt=:definition, first_message=:opening, avatar=:avatar, updated_at=:time WHERE id=:id")
    suspend fun updateRoleBasics(id:String,name:String,bio:String?,definition:String?,opening:String?,avatar:String?,time:String)

    @Query("UPDATE local_characters SET avatar = :avatar, updated_at = :updatedAt WHERE id = :id")
    suspend fun updateAvatar(id: String, avatar: String, updatedAt: String): Int

    @Query("UPDATE local_characters SET chat_model_queue = :queue WHERE id = :id")
    suspend fun updateChatModelQueue(id: String, queue: String?): Int

    @Query("SELECT * FROM local_characters ORDER BY updated_at DESC")
    fun observeAll(): Flow<List<LocalCharacterEntity>>

    @Query("SELECT * FROM local_characters ORDER BY updated_at DESC")
    suspend fun listAll(): List<LocalCharacterEntity>

    @Query("""
        SELECT * FROM local_characters
        WHERE id NOT IN (
            SELECT characterId FROM companion_owners
            UNION
            SELECT character_id FROM local_sessions
            WHERE companion_mode = 1 AND character_id IS NOT NULL
        )
        ORDER BY updated_at DESC
    """)
    suspend fun listForSessionCreation(): List<LocalCharacterEntity>

    @Query("SELECT COUNT(*) FROM local_characters")
    suspend fun count(): Int

    @Query("SELECT * FROM local_characters WHERE id = :id")
    suspend fun getById(id: String): LocalCharacterEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(character: LocalCharacterEntity)

    @Update
    suspend fun update(character: LocalCharacterEntity)

    @Query("DELETE FROM local_characters WHERE id = :id")
    suspend fun deleteById(id: String)

    /** nbotcfg 导入后批量改写立绘 URL 为本地路径（portrait / avatar）。 */
    @Query("UPDATE local_characters SET portrait = :portrait, avatar = :avatar WHERE id = :id")
    suspend fun updatePortraits(id: String, portrait: String?, avatar: String?)
}

@Dao
interface WorldBookDao {
    @Query("SELECT * FROM local_world_books ORDER BY updated_at DESC")
    fun observeAll(): Flow<List<LocalWorldBookEntity>>

    @Query("SELECT * FROM local_world_books ORDER BY updated_at DESC")
    suspend fun listAll(): List<LocalWorldBookEntity>

    @Query("SELECT COUNT(*) FROM local_world_books")
    suspend fun count(): Int

    @Query("SELECT * FROM local_world_books WHERE id = :id")
    suspend fun getById(id: String): LocalWorldBookEntity?

    @Query("SELECT * FROM local_world_books WHERE character_id IS NULL OR character_id = '' OR ',' || character_id || ',' LIKE '%,' || :characterId || ',%'")
    suspend fun listByCharacter(characterId: String): List<LocalWorldBookEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(book: LocalWorldBookEntity)

    /**
     * 更新已存在的世界书：使用 @Update 而非 @Insert(REPLACE)。
     *
     * Room 的 REPLACE 策略底层是 DELETE + INSERT，会触发 local_world_book_entries
     * 的外键级联删除，导致更新世界书时条目全部丢失。@Update 只生成 UPDATE SQL，
     * 不影响关联表。
     */
    @Update
    suspend fun update(book: LocalWorldBookEntity)

    @Query("DELETE FROM local_world_books WHERE id = :id")
    suspend fun deleteById(id: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertEntry(entry: LocalWorldBookEntryEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertEntries(entries: List<LocalWorldBookEntryEntity>)

    @Query("SELECT * FROM local_world_book_entries WHERE book_id = :bookId ORDER BY display_index ASC, insertion_order ASC")
    suspend fun listEntries(bookId: String): List<LocalWorldBookEntryEntity>

    @Query("SELECT COUNT(*) FROM local_world_book_entries WHERE book_id = :bookId")
    suspend fun countEntries(bookId: String): Int

    @Query("SELECT * FROM local_world_book_entries ORDER BY book_id ASC, display_index ASC, insertion_order ASC")
    suspend fun listAllEntries(): List<LocalWorldBookEntryEntity>

    @Query("SELECT * FROM local_world_book_entries WHERE book_id IN (SELECT id FROM local_world_books WHERE enabled = 1 AND (character_id IS NULL OR ',' || character_id || ',' LIKE '%,' || :characterId || ',%'))")
    suspend fun listActiveEntriesForCharacter(characterId: String): List<LocalWorldBookEntryEntity>

    @Query("SELECT * FROM local_world_book_entries WHERE book_id IN (SELECT id FROM local_world_books WHERE enabled = 1)")
    suspend fun listAllActiveEntries(): List<LocalWorldBookEntryEntity>

    @Query("DELETE FROM local_world_book_entries WHERE id = :id")
    suspend fun deleteEntryById(id: String)
}

@Dao
interface AiModelDao {
    @Query("SELECT * FROM local_ai_models ORDER BY priority ASC, created_at ASC")
    fun observeAllStored(): Flow<List<LocalAiModelEntity>>

    fun observeAll(): Flow<List<LocalAiModelEntity>> =
        observeAllStored().map { models -> models.map(LocalDatabaseSecrets::reveal) }

    @Query("SELECT * FROM local_ai_models ORDER BY priority ASC, created_at ASC")
    suspend fun listAllStored(): List<LocalAiModelEntity>

    suspend fun listAll(): List<LocalAiModelEntity> =
        listAllStored().map(LocalDatabaseSecrets::reveal)

    @Query("SELECT * FROM local_ai_models WHERE id = :id")
    suspend fun getByIdStored(id: String): LocalAiModelEntity?

    suspend fun getById(id: String): LocalAiModelEntity? =
        getByIdStored(id)?.let(LocalDatabaseSecrets::reveal)

    /**
     * 默认激活模型按 purpose='chat' 过滤。
     * 远程数据库导入后每个 purpose 都会有一个 active=1 的模型（chat/tts/vision/...），
     * 若不过滤 purpose，LIMIT 1 可能返回 TTS/vision 等非 chat 模型，
     * 导致聊天代码用错模型并触发 404。
     * 其他 purpose 的激活模型请使用 [getActiveByPurpose]。
     */
    @Query("SELECT * FROM local_ai_models WHERE purpose = 'chat' AND active = 1 LIMIT 1")
    suspend fun getActiveStored(): LocalAiModelEntity?

    suspend fun getActive(): LocalAiModelEntity? =
        getActiveStored()?.let(LocalDatabaseSecrets::reveal)

    @Query("SELECT * FROM local_ai_models WHERE purpose = 'chat' AND active = 1 LIMIT 1")
    fun observeActiveStored(): Flow<LocalAiModelEntity?>

    fun observeActive(): Flow<LocalAiModelEntity?> =
        observeActiveStored().map { it?.let(LocalDatabaseSecrets::reveal) }

    @Query("SELECT * FROM local_ai_models WHERE purpose = :purpose AND active = 1 LIMIT 1")
    suspend fun getActiveByPurposeStored(purpose: String): LocalAiModelEntity?

    suspend fun getActiveByPurpose(purpose: String): LocalAiModelEntity? =
        getActiveByPurposeStored(purpose)?.let(LocalDatabaseSecrets::reveal)

    @Query("SELECT * FROM local_ai_models WHERE purpose = :purpose AND enabled = 1 ORDER BY priority ASC, created_at ASC")
    suspend fun listByPurposeStored(purpose: String): List<LocalAiModelEntity>

    suspend fun listByPurpose(purpose: String): List<LocalAiModelEntity> =
        listByPurposeStored(purpose).map(LocalDatabaseSecrets::reveal)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertStored(model: LocalAiModelEntity)

    suspend fun upsert(model: LocalAiModelEntity) =
        upsertStored(LocalDatabaseSecrets.protect(model))

    @Query("UPDATE local_ai_models SET active = (id = :id)")
    suspend fun setActive(id: String)

    /** 将指定 purpose 下其他模型的 active 全部置 0，再置目标模型 active = 1。 */
    @Query("UPDATE local_ai_models SET active = CASE WHEN id = :id THEN 1 ELSE 0 END WHERE purpose = :purpose")
    suspend fun setActiveForPurpose(id: String, purpose: String)

    @Query("UPDATE local_ai_models SET enabled = :enabled WHERE id = :id")
    suspend fun setEnabled(id: String, enabled: Boolean)

    @Query("DELETE FROM local_ai_models WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("SELECT * FROM local_ai_models WHERE oauth_account_id = :accountId ORDER BY priority ASC, created_at ASC")
    suspend fun listByOAuthAccountStored(accountId: String): List<LocalAiModelEntity>

    suspend fun listByOAuthAccount(accountId: String): List<LocalAiModelEntity> =
        listByOAuthAccountStored(accountId).map(LocalDatabaseSecrets::reveal)

    @Query("DELETE FROM local_ai_models WHERE oauth_account_id = :accountId")
    suspend fun deleteByOAuthAccount(accountId: String)

    suspend fun migrateStoredSecrets() {
        listAllStored().forEach { stored ->
            val protected = LocalDatabaseSecrets.protect(stored)
            if (protected != stored) upsertStored(protected)
        }
    }
}

@Dao
interface OAuthAccountDao {
    @Query("SELECT * FROM local_oauth_accounts ORDER BY created_at ASC")
    fun observeAll(): Flow<List<LocalOAuthAccountEntity>>

    @Query("SELECT * FROM local_oauth_accounts ORDER BY created_at ASC")
    suspend fun listAll(): List<LocalOAuthAccountEntity>

    @Query("SELECT * FROM local_oauth_accounts WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): LocalOAuthAccountEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(account: LocalOAuthAccountEntity)

    @Query("UPDATE local_oauth_accounts SET status = :status, updated_at = :updatedAt WHERE id = :id")
    suspend fun updateStatus(id: String, status: String, updatedAt: String)

    @Query("DELETE FROM local_oauth_accounts WHERE id = :id")
    suspend fun deleteById(id: String)
}

/**
 * 故障转移健康状态 DAO：持久化模型失败/冷却记录，跨重启保留。
 */
@Dao
interface FailoverHealthDao {
    @Query("SELECT * FROM local_failover_health")
    suspend fun listAll(): List<LocalFailoverHealthEntity>

    @Query("SELECT * FROM local_failover_health WHERE model_id = :modelId")
    suspend fun get(modelId: String): LocalFailoverHealthEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(value: LocalFailoverHealthEntity)

    @Query("DELETE FROM local_failover_health WHERE model_id = :modelId")
    suspend fun delete(modelId: String)

    @Query("DELETE FROM local_failover_health")
    suspend fun clear()
}

// ==================== 角色运行时 DAOs (Stage 4) ====================

@Dao
interface CharacterStateDao {
    @Query("SELECT * FROM local_character_states WHERE character_id = :characterId AND scope_id = :scopeId LIMIT 1")
    suspend fun get(characterId: String, scopeId: String): LocalCharacterStateEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(state: LocalCharacterStateEntity)

    @Query("DELETE FROM local_character_states WHERE character_id = :characterId AND scope_id = :scopeId")
    suspend fun delete(characterId: String, scopeId: String)
}

@Dao
interface RelationshipDao {
    @Query("SELECT * FROM local_relationship_states WHERE character_id = :characterId AND target_id = :targetId LIMIT 1")
    suspend fun get(characterId: String, targetId: String): LocalRelationshipStateEntity?

    @Query("SELECT * FROM local_relationship_states WHERE character_id = :characterId AND target_id != :excludedTargetId ORDER BY updated_at DESC LIMIT 1")
    suspend fun getLatestForCharacter(characterId: String, excludedTargetId: String): LocalRelationshipStateEntity?

    @Query("SELECT * FROM local_relationship_states")
    suspend fun listAll(): List<LocalRelationshipStateEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(relationship: LocalRelationshipStateEntity)

    @Query("DELETE FROM local_relationship_states WHERE character_id = :characterId AND target_id = :targetId")
    suspend fun delete(characterId: String, targetId: String)
}

@Dao
interface StateSnapshotDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(snapshot: LocalStateSnapshotEntity)

    @Query("SELECT * FROM local_state_snapshots WHERE session_id = :sessionId ORDER BY timestamp ASC")
    suspend fun listBySession(sessionId: String): List<LocalStateSnapshotEntity>

    @Query("SELECT * FROM local_state_snapshots WHERE session_id = :sessionId ORDER BY timestamp DESC LIMIT 1")
    suspend fun getLatestForSession(sessionId: String): LocalStateSnapshotEntity?

    @Query("SELECT * FROM local_state_snapshots WHERE character_id = :characterId ORDER BY timestamp DESC LIMIT 1")
    suspend fun getLatestForCharacter(characterId: String): LocalStateSnapshotEntity?

    @Query("DELETE FROM local_state_snapshots WHERE session_id = :sessionId")
    suspend fun deleteBySession(sessionId: String)
}

@Dao
interface MemoryDao {
    @Query("SELECT * FROM local_character_memories WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): LocalCharacterMemoryEntity?

    /** 按正文及标签找当前角色和玩家的记忆，旧的无标签条目仍可命中正文。 */
    @Query(
        "SELECT * FROM local_character_memories WHERE character_id = :characterId AND target_id = :targetId " +
            "AND (category NOT IN ('important_event', 'life_sim') OR conversation_id = :conversationId) " +
            "AND (instr(lower(title), lower(:query)) > 0 OR instr(lower(summary), lower(:query)) > 0 " +
            "OR instr(lower(content), lower(:query)) > 0 OR instr(lower(COALESCE(tags_json, '')), lower(:query)) > 0) " +
            "ORDER BY importance DESC, created_at DESC LIMIT :limit"
    )
    suspend fun searchIncludingTags(characterId: String, targetId: String, conversationId: String, query: String, limit: Int): List<LocalCharacterMemoryEntity>

    /** 仅修改标签，避免编辑 UI 重建实体时覆盖旧正文、分类和来源。 */
    @Query("UPDATE local_character_memories SET tags_json = :tagsJson, tags_edited = 1, updated_at = :updatedAt WHERE id = :id")
    suspend fun updateTags(id: String, tagsJson: String, updatedAt: String)

    @Query("SELECT * FROM local_character_memories WHERE character_id = :characterId AND target_id = :targetId ORDER BY importance DESC, created_at DESC LIMIT :limit")
    suspend fun listByCharacterAndTarget(characterId: String, targetId: String, limit: Int = 20): List<LocalCharacterMemoryEntity>

    @Query("SELECT * FROM local_character_memories WHERE character_id = :characterId AND target_id = :targetId AND (title LIKE '%' || :query || '%' OR summary LIKE '%' || :query || '%' OR content LIKE '%' || :query || '%') ORDER BY importance DESC, created_at DESC LIMIT :limit")
    suspend fun search(characterId: String, targetId: String, query: String, limit: Int = 8): List<LocalCharacterMemoryEntity>

    @Query("SELECT * FROM local_character_memories WHERE character_id = :characterId AND target_id = :targetId AND category = :category ORDER BY created_at DESC LIMIT :limit")
    suspend fun listByCategory(characterId: String, targetId: String, category: String, limit: Int = 10): List<LocalCharacterMemoryEntity>

    /**
     * 按 path 精确查询（对齐原仓库 memoryfs 的 path 概念）。
     * 用于 append/replace 语义时获取同 path 的已有记忆。
     */
    @Query("SELECT * FROM local_character_memories WHERE memory_path = :path ORDER BY version DESC, created_at DESC")
    suspend fun listByPath(path: String): List<LocalCharacterMemoryEntity>

    /**
     * 按 characterId + category 查询所有会话的记忆（用于 timeline 跨会话聚合）。
     */
    @Query("SELECT * FROM local_character_memories WHERE character_id = :characterId AND category = :category ORDER BY updated_at DESC, created_at DESC LIMIT :limit")
    suspend fun listByCharacterAndCategory(characterId: String, category: String, limit: Int = 80): List<LocalCharacterMemoryEntity>

    /**
     * 按 characterId + category + conversationId 查询（用于 events/life_sim 会话隔离读取）。
     */
    @Query("SELECT * FROM local_character_memories WHERE character_id = :characterId AND category = :category AND conversation_id = :conversationId ORDER BY updated_at DESC, created_at DESC LIMIT :limit")
    suspend fun listByCharacterCategoryAndConversation(characterId: String, category: String, conversationId: String, limit: Int = 30): List<LocalCharacterMemoryEntity>

    /**
     * 删除指定 path 的所有记忆（用于 recent_digest replace 前清空）。
     */
    @Query("DELETE FROM local_character_memories WHERE memory_path = :path")
    suspend fun deleteByPath(path: String)

    /** 自动替换角色人格时保留人工改过标签的原记录及其来源指针。 */
    @Query("DELETE FROM local_character_memories WHERE memory_path = :path AND tags_edited = 0")
    suspend fun deleteGeneratedByPath(path: String)

    /**
     * 原子替换某个角色和玩家下的单槽记忆类别。
     * 会清理早期版本中 path 为空或重复写入产生的旧记录。
     */
    @Query("DELETE FROM local_character_memories WHERE character_id = :characterId AND target_id = :targetId AND category = :category")
    suspend fun deleteByCharacterTargetAndCategory(characterId: String, targetId: String, category: String)

    @Transaction
    suspend fun replaceByCharacterTargetAndCategory(memory: LocalCharacterMemoryEntity) {
        deleteByCharacterTargetAndCategory(memory.characterId, memory.targetId, memory.category)
        upsert(memory)
    }

    /**
     * 删除指定 characterId + category + conversationId 的所有记忆（用于 events/life_sim 替换前清空）。
     */
    @Query("DELETE FROM local_character_memories WHERE character_id = :characterId AND category = :category AND conversation_id = :conversationId")
    suspend fun deleteByCharacterCategoryAndConversation(characterId: String, category: String, conversationId: String)

    /**
     * 保留指定 characterId + category 的最新 N 条，删除更早的（用于 timeline 截断）。
     */
    @Query("DELETE FROM local_character_memories WHERE id IN (SELECT id FROM local_character_memories WHERE character_id = :characterId AND category = :category ORDER BY updated_at DESC LIMIT -1 OFFSET :keep)")
    suspend fun trimByCharacterAndCategory(characterId: String, category: String, keep: Int)

    /**
     * 保留指定 path 的最新 N 条，删除更早的（用于 append 后截断）。
     */
    @Query("DELETE FROM local_character_memories WHERE id IN (SELECT id FROM local_character_memories WHERE memory_path = :path ORDER BY version DESC, created_at DESC LIMIT -1 OFFSET :keep)")
    suspend fun trimByPath(path: String, keep: Int)

    /** 只截断机器生成的角色人格，人工标注条目不限于机器生成条数上限。 */
    @Query("DELETE FROM local_character_memories WHERE id IN (SELECT id FROM local_character_memories WHERE memory_path = :path AND tags_edited = 0 ORDER BY version DESC, created_at DESC LIMIT -1 OFFSET :keep)")
    suspend fun trimGeneratedByPath(path: String, keep: Int)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(memory: LocalCharacterMemoryEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(memories: List<LocalCharacterMemoryEntity>)

    @Query("DELETE FROM local_character_memories WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM local_character_memories WHERE character_id = :characterId AND target_id = :targetId")
    suspend fun deleteByCharacterAndTarget(characterId: String, targetId: String)

    @Query("SELECT COUNT(*) FROM local_character_memories WHERE character_id = :characterId AND target_id = :targetId")
    suspend fun count(characterId: String, targetId: String): Int

    @Query("SELECT * FROM local_character_memories ORDER BY importance DESC, created_at DESC")
    suspend fun listAll(): List<LocalCharacterMemoryEntity>

    @Query("SELECT * FROM local_character_memories WHERE character_id = :characterId ORDER BY importance DESC, created_at DESC")
    suspend fun listByCharacter(characterId: String): List<LocalCharacterMemoryEntity>
}

@Dao
interface ExperienceArchiveDao {
    @Query("SELECT * FROM local_experience_archives WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): LocalExperienceArchiveEntity?

    @Query(
        "SELECT * FROM local_experience_archives WHERE session_id = :sessionId " +
            "AND start_message_id = :startMessageId AND end_message_id = :endMessageId LIMIT 1"
    )
    suspend fun findByRange(sessionId: String, startMessageId: String, endMessageId: String): LocalExperienceArchiveEntity?

    @Query(
        "SELECT * FROM local_experience_archives WHERE session_id = :sessionId " +
            "ORDER BY source_started_at DESC, id DESC LIMIT :limit OFFSET :offset"
    )
    suspend fun listBySession(sessionId: String, limit: Int, offset: Int = 0): List<LocalExperienceArchiveEntity>

    /** 只返回有效档案；调用方仍需按结构化标签精确过滤和限制总输出。 */
    @Query(
        "SELECT * FROM local_experience_archives WHERE session_id = :sessionId AND status = 'ready' " +
            "AND (instr(lower(summary), lower(:query)) > 0 OR instr(lower(tags_json), lower(:query)) > 0 " +
            "OR instr(lower(source_started_at), lower(:query)) > 0 OR instr(lower(source_ended_at), lower(:query)) > 0) " +
            "ORDER BY source_ended_at DESC, id DESC LIMIT :limit"
    )
    suspend fun searchReadyBySession(sessionId: String, query: String, limit: Int): List<LocalExperienceArchiveEntity>

    /** UPDATE 路径保留来源映射，避免 REPLACE 触发外键级联删除。 */
    @Upsert
    suspend fun upsert(archive: LocalExperienceArchiveEntity)

    /** 同一来源范围只保留一个档案；重新生成不能覆盖用户手工修订。 */
    @Transaction
    suspend fun saveGenerated(archive: LocalExperienceArchiveEntity, sourceMessageIds: List<String>): LocalExperienceArchiveEntity {
        require(sourceMessageIds.isNotEmpty()) { "经历档案必须记录原消息 ID" }
        require(sourceMessageIds.first() == archive.startMessageId && sourceMessageIds.last() == archive.endMessageId) {
            "经历档案来源边界与消息列表不一致"
        }
        val old = findByRange(archive.sessionId, archive.startMessageId, archive.endMessageId)
        val changedSource = old != null && old.sourceFingerprint != archive.sourceFingerprint
        val saved = if (old == null) archive else archive.copy(
            id = old.id,
            summary = if (old.summaryEdited) old.summary else archive.summary,
            tagsJson = if (old.tagsEdited) old.tagsJson else archive.tagsJson,
            summaryEdited = old.summaryEdited,
            tagsEdited = old.tagsEdited,
            createdAt = old.createdAt,
            status = if (changedSource && (old.summaryEdited || old.tagsEdited)) "stale" else archive.status
        )
        upsert(saved)
        replaceSources(saved.id, sourceMessageIds)
        return saved
    }

    @Query("DELETE FROM local_experience_sources WHERE archive_id = :archiveId")
    suspend fun deleteSources(archiveId: String)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertSources(sources: List<LocalExperienceSourceEntity>)

    @Transaction
    suspend fun replaceSources(archiveId: String, messageIds: List<String>) {
        deleteSources(archiveId)
        insertSources(messageIds.distinct().map { LocalExperienceSourceEntity(archiveId, it) })
    }

    @Query("SELECT message_id FROM local_experience_sources WHERE archive_id = :archiveId")
    suspend fun sourceMessageIds(archiveId: String): List<String>

    @Query("SELECT COUNT(*) FROM local_experience_sources WHERE archive_id = :archiveId")
    suspend fun sourceCount(archiveId: String): Int

    @Query("SELECT EXISTS(SELECT 1 FROM local_experience_sources WHERE archive_id = :archiveId AND message_id = :messageId)")
    suspend fun containsSource(archiveId: String, messageId: String): Boolean

    /** Only fetch highlight membership for the bounded visible history window. */
    @Query(
        "SELECT s.message_id FROM local_experience_sources s " +
            "JOIN local_experience_archives a ON a.id = s.archive_id " +
            "JOIN local_messages m ON m.id = s.message_id " +
            "WHERE s.archive_id = :archiveId AND a.session_id = :sessionId " +
            "AND m.session_id = :sessionId AND m.deleted = 0 AND m.role IN ('user', 'assistant') " +
            "AND s.message_id IN (:messageIds)"
    )
    suspend fun sourceIdsAmong(sessionId: String, archiveId: String, messageIds: List<String>): List<String>

    /** Source membership, rather than a guessed date range, defines an episode. */
    @Query(
        "SELECT COUNT(*) FROM local_experience_sources s " +
            "JOIN local_experience_archives a ON a.id = s.archive_id " +
            "JOIN local_messages m ON m.id = s.message_id " +
            "WHERE s.archive_id = :archiveId AND a.session_id = :sessionId " +
            "AND m.session_id = :sessionId AND m.deleted = 0 AND m.role IN ('user', 'assistant')"
    )
    suspend fun availableSourceCount(sessionId: String, archiveId: String): Int

    @Query(
        "SELECT m.*, m.rowid AS row_id FROM local_experience_sources s " +
            "JOIN local_experience_archives a ON a.id = s.archive_id " +
            "JOIN local_messages m ON m.id = s.message_id " +
            "WHERE s.archive_id = :archiveId AND a.session_id = :sessionId " +
            "AND m.session_id = :sessionId AND m.deleted = 0 AND m.role IN ('user', 'assistant') " +
            "AND (:afterCreatedAt IS NULL OR m.created_at > :afterCreatedAt " +
            "OR (m.created_at = :afterCreatedAt AND m.rowid > :afterRowId)) " +
            "ORDER BY m.created_at ASC, m.rowid ASC LIMIT :limit"
    )
    suspend fun listSourceRows(
        sessionId: String, archiveId: String,
        afterCreatedAt: String?, afterRowId: Long?, limit: Int
    ): List<LocalMessageRow>

    @Query(
        "UPDATE local_experience_archives SET summary = :summary, tags_json = :tagsJson, " +
            "summary_edited = 1, tags_edited = 1, updated_at = :updatedAt WHERE id = :id"
    )
    suspend fun updateUserEdits(id: String, summary: String, tagsJson: String, updatedAt: String)

    /** 仅供用户明确要求用模型重建时调用；下一次生成才可覆盖手工文字和标签。 */
    @Query(
        "UPDATE local_experience_archives SET summary_edited = 0, tags_edited = 0, " +
            "status = 'stale' WHERE id = :id"
    )
    suspend fun clearManualProtectionForExplicitRebuild(id: String)

    @Query(
        "UPDATE local_experience_archives SET status = 'stale' WHERE session_id = :sessionId " +
            "AND id IN (SELECT archive_id FROM local_experience_sources WHERE message_id = :messageId)"
    )
    suspend fun markStaleByMessage(sessionId: String, messageId: String)

    @Query("DELETE FROM local_experience_archives WHERE session_id = :sessionId")
    suspend fun deleteBySession(sessionId: String)

    @Query("DELETE FROM local_experience_archives WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface ExperienceArchiveJobDao {
    @Query("SELECT * FROM local_experience_archive_jobs WHERE session_id = :sessionId LIMIT 1")
    suspend fun getBySession(sessionId: String): LocalExperienceArchiveJobEntity?

    @Upsert
    suspend fun upsert(job: LocalExperienceArchiveJobEntity)

    /** 崩溃或强制退出后的 running 任务在下一次启动时可继续。 */
    @Query("UPDATE local_experience_archive_jobs SET status = 'paused', updated_at = :updatedAt WHERE status = 'running'")
    suspend fun recoverInterruptedRuns(updatedAt: String): Int

    @Query("DELETE FROM local_experience_archive_jobs WHERE session_id = :sessionId")
    suspend fun deleteBySession(sessionId: String)
}

// ==================== 扩展功能 DAOs (v10) ====================

@Dao
interface HookDao {
    @Query("SELECT * FROM local_hooks ORDER BY priority ASC, created_at DESC")
    suspend fun listAll(): List<LocalHookEntity>

    @Query("SELECT * FROM local_hooks WHERE enabled = 1 ORDER BY priority ASC")
    suspend fun listEnabled(): List<LocalHookEntity>

    @Query("SELECT * FROM local_hooks WHERE id = :id")
    suspend fun getById(id: String): LocalHookEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(hook: LocalHookEntity)

    @Query("DELETE FROM local_hooks WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("UPDATE local_hooks SET enabled = :enabled WHERE id = :id")
    suspend fun setEnabled(id: String, enabled: Boolean)
}

/**
 * Hook 执行日志 DAO。每次 hook 触发（成功/失败/部分成功）追加一条日志。
 * HooksScreen 的"查看日志"功能通过 [listByHook] 按 hook_id 倒序查询。
 */
@Dao
interface HookLogDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(log: LocalHookLogEntity)

    /** 按 hook 查询执行日志，最新在前。 */
    @Query("SELECT * FROM local_hook_logs WHERE hook_id = :hookId ORDER BY created_at DESC LIMIT :limit")
    suspend fun listByHook(hookId: String, limit: Int): List<LocalHookLogEntity>

    /** 全局查询最近日志（用于"全部日志"视图）。 */
    @Query("SELECT * FROM local_hook_logs ORDER BY created_at DESC LIMIT :limit")
    suspend fun listAll(limit: Int): List<LocalHookLogEntity>

    @Query("DELETE FROM local_hook_logs WHERE hook_id = :hookId")
    suspend fun deleteByHook(hookId: String)

    @Query("DELETE FROM local_hook_logs")
    suspend fun clearAll()

    /** 截断每个 hook 的日志数量到最近 :keep 条，防止无限增长。 */
    @Query("DELETE FROM local_hook_logs WHERE hook_id = :hookId AND id NOT IN (SELECT id FROM local_hook_logs WHERE hook_id = :hookId ORDER BY created_at DESC LIMIT :keep)")
    suspend fun trimByHook(hookId: String, keep: Int)
}

@Dao
interface TaskDao {
    @Query("SELECT * FROM local_tasks ORDER BY created_at DESC")
    suspend fun listAll(): List<LocalTaskEntity>

    @Query("SELECT * FROM local_tasks WHERE id = :id")
    suspend fun getById(id: String): LocalTaskEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(task: LocalTaskEntity)

    @Query("DELETE FROM local_tasks WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("UPDATE local_tasks SET enabled = :enabled WHERE id = :id")
    suspend fun setEnabled(id: String, enabled: Boolean)

    @Query("UPDATE local_tasks SET next_run = :nextRun WHERE id = :id")
    suspend fun updateNextRun(id: String, nextRun: String?)

    @Query("UPDATE local_tasks SET status = :status, last_error = :error, last_run = :lastRun WHERE id = :id")
    suspend fun updateExecutionState(id: String, status: String, error: String?, lastRun: String?)
}

@Dao
interface WorkflowDao {
    @Query("SELECT * FROM local_workflows ORDER BY created_at DESC")
    suspend fun listAll(): List<LocalWorkflowEntity>

    @Query("SELECT * FROM local_workflows WHERE id = :id")
    suspend fun getById(id: String): LocalWorkflowEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(workflow: LocalWorkflowEntity)

    @Query("DELETE FROM local_workflows WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("UPDATE local_workflows SET enabled = :enabled WHERE id = :id")
    suspend fun setEnabled(id: String, enabled: Boolean)

    @Query("UPDATE local_workflows SET next_run = :nextRun WHERE id = :id")
    suspend fun updateNextRun(id: String, nextRun: String?)

    @Query("UPDATE local_workflows SET session_id = :sessionId WHERE id = :id")
    suspend fun updateSessionId(id: String, sessionId: String?)

    @Query("UPDATE local_workflows SET status = :status, last_error = :error, last_run = :lastRun WHERE id = :id")
    suspend fun updateExecutionState(id: String, status: String, error: String?, lastRun: String?)
}

@Dao
interface SkillDao {
    @Query("SELECT * FROM local_skills ORDER BY created_at DESC")
    suspend fun listAll(): List<LocalSkillEntity>

    @Query("SELECT * FROM local_skills WHERE id = :id")
    suspend fun getById(id: String): LocalSkillEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(skill: LocalSkillEntity)

    @Query("DELETE FROM local_skills WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("UPDATE local_skills SET enabled = :enabled WHERE id = :id")
    suspend fun setEnabled(id: String, enabled: Boolean)
}

@Dao
interface ToolDao {
    @Query("SELECT * FROM local_tools ORDER BY created_at DESC")
    suspend fun listAll(): List<LocalToolEntity>

    @Query("SELECT * FROM local_tools WHERE id = :id")
    suspend fun getById(id: String): LocalToolEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(tool: LocalToolEntity)

    @Query("DELETE FROM local_tools WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("UPDATE local_tools SET enabled = :enabled WHERE id = :id")
    suspend fun setEnabled(id: String, enabled: Boolean)
}

@Dao
interface McpServerDao {
    @Query("SELECT * FROM local_mcp_servers ORDER BY created_at DESC")
    suspend fun listAllStored(): List<LocalMcpServerEntity>

    suspend fun listAll(): List<LocalMcpServerEntity> =
        listAllStored().map(LocalDatabaseSecrets::reveal)

    @Query("SELECT * FROM local_mcp_servers WHERE id = :id")
    suspend fun getByIdStored(id: String): LocalMcpServerEntity?

    suspend fun getById(id: String): LocalMcpServerEntity? =
        getByIdStored(id)?.let(LocalDatabaseSecrets::reveal)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertStored(server: LocalMcpServerEntity)

    suspend fun upsert(server: LocalMcpServerEntity) =
        upsertStored(LocalDatabaseSecrets.protect(server))

    @Query("DELETE FROM local_mcp_servers WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query(
        """
        UPDATE local_mcp_servers
        SET connected = :connected,
            tool_count = :toolCount,
            last_connected_at = :lastConnectedAt
        WHERE id = :id
        """
    )
    suspend fun setRuntimeState(
        id: String,
        connected: Boolean,
        toolCount: Int,
        lastConnectedAt: String?
    )

    suspend fun migrateStoredSecrets() {
        listAllStored().forEach { stored ->
            val protected = LocalDatabaseSecrets.protect(stored)
            if (protected != stored) upsertStored(protected)
        }
    }
}

@Dao
interface ApiKeyDao {
    @Query("SELECT * FROM local_api_keys ORDER BY created_at DESC")
    suspend fun listAllStored(): List<LocalApiKeyEntity>

    suspend fun listAll(): List<LocalApiKeyEntity> =
        listAllStored().map(LocalDatabaseSecrets::reveal)

    @Query("SELECT * FROM local_api_keys WHERE id = :id")
    suspend fun getByIdStored(id: String): LocalApiKeyEntity?

    suspend fun getById(id: String): LocalApiKeyEntity? =
        getByIdStored(id)?.let(LocalDatabaseSecrets::reveal)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertStored(key: LocalApiKeyEntity)

    suspend fun upsert(key: LocalApiKeyEntity) =
        upsertStored(LocalDatabaseSecrets.protect(key))

    @Query("DELETE FROM local_api_keys WHERE id = :id")
    suspend fun deleteById(id: String)

    suspend fun migrateStoredSecrets() {
        listAllStored().forEach { stored ->
            val protected = LocalDatabaseSecrets.protect(stored)
            if (protected != stored) upsertStored(protected)
        }
    }
}

@Dao
interface MessageFavoriteDao {
    @Query("SELECT * FROM local_message_favorites WHERE session_id = :sessionId ORDER BY created_at DESC")
    suspend fun listBySession(sessionId: String): List<LocalMessageFavoriteEntity>

    @Query("SELECT * FROM local_message_favorites WHERE id = :id")
    suspend fun getById(id: String): LocalMessageFavoriteEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(favorite: LocalMessageFavoriteEntity)

    @Query("DELETE FROM local_message_favorites WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM local_message_favorites WHERE session_id = :sessionId")
    suspend fun deleteBySession(sessionId: String)
}

@Dao
interface KnowledgeDao {
    @Query("SELECT * FROM local_knowledge_documents ORDER BY updated_at DESC")
    suspend fun listDocuments(): List<LocalKnowledgeDocumentEntity>

    @Query("SELECT * FROM local_knowledge_documents WHERE id = :id")
    suspend fun getDocument(id: String): LocalKnowledgeDocumentEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDocument(document: LocalKnowledgeDocumentEntity)

    @Query("DELETE FROM local_knowledge_documents WHERE id = :id")
    suspend fun deleteDocument(id: String)

    @Query("UPDATE local_knowledge_documents SET indexed = :indexed, updated_at = :updatedAt WHERE id = :id")
    suspend fun updateIndexed(id: String, indexed: Boolean, updatedAt: String)

    @Query("SELECT COUNT(*) FROM local_knowledge_documents")
    suspend fun documentCount(): Int

    @Query("SELECT COUNT(*) FROM local_knowledge_documents WHERE indexed = 1")
    suspend fun indexedCount(): Int

    @Query("SELECT * FROM local_knowledge_chunks ORDER BY document_id, chunk_index")
    suspend fun listAllChunks(): List<LocalKnowledgeChunkEntity>

    @Query("SELECT id, title, source, tags_json FROM local_knowledge_documents ORDER BY id")
    suspend fun listSearchDocuments(): List<KnowledgeSearchDocument>

    @Query("SELECT * FROM local_knowledge_chunks WHERE document_id IN (:documentIds) AND id > :afterId ORDER BY id LIMIT :limit")
    suspend fun listChunkPage(documentIds: List<String>, afterId: String, limit: Int): List<LocalKnowledgeChunkEntity>

    @Query("SELECT COUNT(*) FROM local_knowledge_chunks WHERE document_id IN (:documentIds) AND embedding_json IS NOT NULL AND embedding_json != ''")
    suspend fun vectorCount(documentIds: List<String>): Int

    @Query("SELECT * FROM local_knowledge_chunks WHERE document_id = :documentId ORDER BY chunk_index")
    suspend fun listChunks(documentId: String): List<LocalKnowledgeChunkEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertChunks(chunks: List<LocalKnowledgeChunkEntity>)

    @Query("DELETE FROM local_knowledge_chunks WHERE document_id = :documentId")
    suspend fun deleteChunks(documentId: String)
}

@Dao
interface RoutingDecisionLogDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: RoutingDecisionLogEntity)

    @Query("UPDATE routing_decision_logs SET actual_cost_usd = :actualCostUsd, actual_duration_ms = :actualDurationMs, actual_ttft_ms = :actualTtftMs, success = :success, failure_reason = :failureReason WHERE id = :id")
    suspend fun updateResult(id: String, actualCostUsd: Double, actualDurationMs: Long, actualTtftMs: Long, success: Boolean, failureReason: String?)

    @Query("UPDATE routing_decision_logs SET quality_score = :score WHERE id = :id")
    suspend fun updateQualityScore(id: String, score: Int)

    @Query("SELECT * FROM routing_decision_logs ORDER BY created_at DESC LIMIT :limit")
    suspend fun listRecent(limit: Int = 50): List<RoutingDecisionLogEntity>

    @Query("SELECT * FROM routing_decision_logs WHERE session_id = :sessionId ORDER BY created_at DESC LIMIT :limit")
    suspend fun listBySession(sessionId: String, limit: Int = 50): List<RoutingDecisionLogEntity>

    @Query("SELECT * FROM routing_decision_logs WHERE selected_model_id = :modelId ORDER BY created_at DESC LIMIT :limit")
    suspend fun listByModel(modelId: String, limit: Int = 100): List<RoutingDecisionLogEntity>

    @Query("SELECT * FROM routing_decision_logs WHERE is_ab_test = 1 ORDER BY created_at DESC LIMIT :limit")
    suspend fun listAbTestEntries(limit: Int = 200): List<RoutingDecisionLogEntity>

    @Query("SELECT * FROM routing_decision_logs WHERE id = :id")
    suspend fun getById(id: String): RoutingDecisionLogEntity?

    @Query("DELETE FROM routing_decision_logs WHERE session_id = :sessionId")
    suspend fun deleteBySession(sessionId: String)

    @Query("DELETE FROM routing_decision_logs WHERE created_at < :beforeDate")
    suspend fun deleteBefore(beforeDate: String)

    @Query("DELETE FROM routing_decision_logs")
    suspend fun clear()
}

/** 本地自定义表情包 DAO。名称大小写不敏感查询由仓库层兜底。 */
@Dao
interface StickerDao {
    @Query("SELECT * FROM local_stickers ORDER BY updated_at DESC, name ASC")
    fun observeAll(): Flow<List<LocalStickerEntity>>

    @Query("SELECT * FROM local_stickers ORDER BY updated_at DESC, name ASC")
    suspend fun listAll(): List<LocalStickerEntity>

    @Query("SELECT * FROM local_stickers WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): LocalStickerEntity?

    @Query("SELECT * FROM local_stickers WHERE name = :name ORDER BY updated_at DESC")
    suspend fun listByName(name: String): List<LocalStickerEntity>

    @Query("SELECT COUNT(*) FROM local_stickers")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(sticker: LocalStickerEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(stickers: List<LocalStickerEntity>)

    @Query("DELETE FROM local_stickers WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM local_stickers WHERE name = :name")
    suspend fun deleteByName(name: String)
}

/** 工作集 DAO：工作集本身 + 会话成员关系（会话表的 workspace_set_id 列）。 */
@Dao
interface WorkspaceSetDao {
    @Query("SELECT * FROM local_workspace_sets ORDER BY created_at ASC, name ASC")
    suspend fun listAll(): List<LocalWorkspaceSetEntity>

    @Query("SELECT * FROM local_workspace_sets WHERE id = :id")
    suspend fun getById(id: String): LocalWorkspaceSetEntity?

    @Query("SELECT * FROM local_workspace_sets WHERE name = :name LIMIT 1")
    suspend fun getByName(name: String): LocalWorkspaceSetEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(workspaceSet: LocalWorkspaceSetEntity)

    @Query("UPDATE local_workspace_sets SET name = :name, description = :description, updated_at = :updatedAt WHERE id = :id")
    suspend fun update(id: String, name: String, description: String?, updatedAt: String): Int

    @Query("UPDATE local_workspace_sets SET project_json = :json, updated_at = :updatedAt WHERE id = :id")
    suspend fun updateProject(id: String, json: String, updatedAt: String): Int

    @Query("""
        SELECT id, COALESCE(NULLIF(list_title_override, ''), name) AS title, workspace_set_id AS projectId
        FROM local_sessions
        WHERE session_mode = 'agent' COLLATE NOCASE AND companion_mode = 0 AND id NOT GLOB 'temp_*'
            AND (workspace_set_id = :id OR workspace_set_id IS NULL OR workspace_set_id = '')
        ORDER BY updated_at DESC, id
    """)
    suspend fun projectSessions(id: String): List<com.nekobot.app.data.model.ProjectSession>

    @Query("UPDATE local_workspace_sets SET updated_at = :updatedAt WHERE id = :id")
    suspend fun touch(id: String, updatedAt: String): Int

    @Query("DELETE FROM local_workspace_sets WHERE id = :id")
    suspend fun deleteById(id: String)

    /** 全部会话 → 工作集 的成员关系（只返回已加入工作集的会话）。 */
    @Query("SELECT id, workspace_set_id FROM local_sessions WHERE workspace_set_id IS NOT NULL AND workspace_set_id != ''")
    suspend fun listMembers(): List<WorkspaceSetMemberRow>

    @Query("UPDATE local_sessions SET workspace_set_id = :workspaceSetId WHERE id = :sessionId")
    suspend fun setSessionWorkspaceSet(sessionId: String, workspaceSetId: String?)

    @Query("UPDATE local_sessions SET workspace_set_id = NULL WHERE workspace_set_id = :workspaceSetId")
    suspend fun clearSessionWorkspaceSet(workspaceSetId: String)
}
