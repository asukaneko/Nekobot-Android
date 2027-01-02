package com.nekobot.app.data.local.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.nekobot.app.R
import com.nekobot.app.data.local.LocalLogger

/**
 * 本地模式 Room 数据库。
 *
 * 仅在 AppMode = LOCAL 时使用；服务器模式继续走 Retrofit/Socket。
 */
@Database(
    entities = [
        LocalSessionEntity::class,
        CharacterLifeEntity::class,
        LocalMessageEntity::class,
        LocalMessageImageEntity::class,
        LocalAgentRunEntity::class,
        LocalAgentToolMessageEntity::class,
        LocalAgentRootRunEntity::class,
        LocalAgentEventEntity::class,
        LocalAgentEvidenceEntity::class,
        LocalAgentBudgetRecordEntity::class,
        LocalAgentOperationReceiptEntity::class,
        LocalSubagentTaskEntity::class,
        LocalSubagentMessageEntity::class,
        LocalSubagentToolCallEntity::class,
        LocalAgentNoticeEntity::class,
        LocalCharacterEntity::class,
        LocalWorldBookEntity::class,
        LocalWorldBookEntryEntity::class,
        LocalAiModelEntity::class,
        LocalFailoverHealthEntity::class,
        LocalCharacterStateEntity::class,
        LocalRelationshipStateEntity::class,
        LocalCharacterMemoryEntity::class,
        LocalExperienceArchiveEntity::class,
        LocalExperienceSourceEntity::class,
        LocalExperienceArchiveJobEntity::class,
        LocalStateSnapshotEntity::class,
        LocalHookEntity::class,
        LocalHookLogEntity::class,
        LocalTaskEntity::class,
        LocalWorkflowEntity::class,
        LocalSkillEntity::class,
        LocalToolEntity::class,
        LocalMcpServerEntity::class,
        LocalApiKeyEntity::class,
        LocalMessageFavoriteEntity::class,
        LocalOAuthAccountEntity::class,
        LocalKnowledgeDocumentEntity::class,
        LocalKnowledgeChunkEntity::class,
        RoutingDecisionLogEntity::class,
        LocalMessageVariantEntity::class,
        LocalStickerEntity::class,
        CompanionScopeEntity::class,
        CompanionExamplesEntity::class,
        CompanionMemoryEntity::class,
        CompanionAppliedOpEntity::class,
        CompanionLockedReviewEntity::class,
        CompanionSourceEntity::class,
        CompanionReceiptEntity::class,
        CompanionForgottenSourceEntity::class,
        CompanionPendingEntity::class,
        CompanionVectorEntity::class,
        CompanionClarificationEntity::class,
        CompanionOwnerEntity::class,
        CompanionContextMaterialEntity::class,
        CompanionRelationshipEntity::class,
        CompanionRelationshipAssessmentEntity::class,
        CompanionRelationshipEventEntity::class,
        CompanionTransferJobEntity::class,
        PortableImportCommitEntity::class,
        LocalWorkspaceSetEntity::class
    ],
    version = 76,
    exportSchema = true
)
abstract class NekobotDatabase : RoomDatabase() {
    abstract fun workspaceSetDao(): WorkspaceSetDao
    abstract fun companionRelationshipDao(): CompanionRelationshipDao
    abstract fun companionTransferDao(): CompanionTransferDao
    abstract fun companionExamplesDao(): CompanionExamplesDao
    abstract fun companionMemoryDao(): CompanionMemoryDao
    abstract fun characterLifeDao(): CharacterLifeDao
    abstract fun sessionDao(): SessionDao
    abstract fun messageDao(): MessageDao
    abstract fun messageVariantDao(): MessageVariantDao
    abstract fun messageImageDao(): MessageImageDao
    abstract fun agentRunDao(): AgentRunDao
    abstract fun agentRunHistoryDao(): AgentRunHistoryDao
    abstract fun agentToolMessageDao(): AgentToolMessageDao
    abstract fun localSubagentTaskDao(): LocalSubagentTaskDao
    abstract fun characterDao(): CharacterDao
    abstract fun worldBookDao(): WorldBookDao
    abstract fun aiModelDao(): AiModelDao
    abstract fun failoverHealthDao(): FailoverHealthDao
    abstract fun characterStateDao(): CharacterStateDao
    abstract fun relationshipDao(): RelationshipDao
    abstract fun memoryDao(): MemoryDao
    abstract fun experienceArchiveDao(): ExperienceArchiveDao
    abstract fun experienceArchiveJobDao(): ExperienceArchiveJobDao
    abstract fun stateSnapshotDao(): StateSnapshotDao
    abstract fun hookDao(): HookDao
    abstract fun hookLogDao(): HookLogDao
    abstract fun taskDao(): TaskDao
    abstract fun workflowDao(): WorkflowDao
    abstract fun skillDao(): SkillDao
    abstract fun toolDao(): ToolDao
    abstract fun mcpServerDao(): McpServerDao
    abstract fun apiKeyDao(): ApiKeyDao
    abstract fun oauthAccountDao(): OAuthAccountDao
    abstract fun messageFavoriteDao(): MessageFavoriteDao
    abstract fun knowledgeDao(): KnowledgeDao
    abstract fun routingDecisionLogDao(): RoutingDecisionLogDao
    abstract fun stickerDao(): StickerDao

    /**
     * 当前 db 文件名（含 .db 扩展），用于派生 SharedPreferences 文件名（如 token 用量隔离）。
     * 由 [get] / [switchProfile] 在创建实例时通过反射注入。
     */
    @Volatile
    var dbName: String = com.nekobot.app.data.local.PrefsManager.DEFAULT_DB_NAME + ".db"
        private set

    companion object {
        /** 转换临时库不加入资料库实例表；逻辑归属与最终库一致，才能保持来源 ID。 */
        internal fun conversionStage(context: Context, file: java.io.File, profile: String): NekobotDatabase {
            val path = file.canonicalFile
            require(path.name == "conversion.db" && path.toPath().startsWith(java.io.File(context.filesDir, "companion_transfers").canonicalFile.toPath()))
            return Room.databaseBuilder(context, NekobotDatabase::class.java, path.path).build().also { it.dbName = profile }
        }
        private const val TAG = "NekobotDatabase"
        /**
         * v1 → v2：local_sessions 新增 custom_prompts 列。
         */
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE local_sessions ADD COLUMN custom_prompts TEXT")
            }
        }

        /**
         * v2 → v3：local_sessions 新增 plot_mode 列（剧情模式开关）。
         */
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE local_sessions ADD COLUMN plot_mode INTEGER NOT NULL DEFAULT 0")
            }
        }

        /**
         * v3 → v4：local_sessions 新增 pinned / plot_realtime_sync / auto_state_interval / disabled_prompt_keys / prompt_stack_debug 列。
         *
         * 使用 ALTER TABLE ADD COLUMN 保留现有数据（会话/消息/角色卡/世界书/记忆等全部保留）。
         * 替代之前 .fallbackToDestructiveMigration() 的破坏性迁移，避免升级时清空所有本地数据。
         */
        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE local_sessions ADD COLUMN pinned INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE local_sessions ADD COLUMN plot_realtime_sync INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE local_sessions ADD COLUMN auto_state_interval INTEGER NOT NULL DEFAULT 2")
                db.execSQL("ALTER TABLE local_sessions ADD COLUMN disabled_prompt_keys TEXT")
                db.execSQL("ALTER TABLE local_sessions ADD COLUMN prompt_stack_debug TEXT")
            }
        }

        /**
         * v4 → v5：新增 local_state_snapshots 表（角色状态历史快照）。
         *
         * 追加式历史表，供「状态历程」界面呈现情绪/精力/关系六维随时间的演变，
         * 与单行覆盖的 local_character_states 互补。使用 CREATE TABLE 保留现有数据。
         */
        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS local_state_snapshots (
                        id TEXT NOT NULL PRIMARY KEY,
                        session_id TEXT NOT NULL,
                        character_id TEXT NOT NULL,
                        target_id TEXT NOT NULL,
                        timestamp TEXT NOT NULL,
                        mood TEXT NOT NULL,
                        mood_intensity REAL NOT NULL,
                        energy INTEGER NOT NULL,
                        affection INTEGER NOT NULL,
                        trust INTEGER NOT NULL,
                        familiarity INTEGER NOT NULL,
                        dependency INTEGER NOT NULL,
                        security INTEGER NOT NULL,
                        jealousy INTEGER NOT NULL,
                        quality_scores_json TEXT,
                        trigger_type TEXT NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_local_state_snapshots_session_id ON local_state_snapshots (session_id)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_local_state_snapshots_character_id_target_id ON local_state_snapshots (character_id, target_id)")
            }
        }

        /**
         * v5 → v6：local_sessions 新增 composed_system_prompt 列（运行时合成的完整系统提示词）。
         */
        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE local_sessions ADD COLUMN composed_system_prompt TEXT")
            }
        }

        private val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE local_sessions ADD COLUMN is_public INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE local_sessions ADD COLUMN proactive_chat TEXT")
                db.execSQL("ALTER TABLE local_sessions ADD COLUMN tts_config TEXT")
            }
        }

        /**
         * v7 → v8：local_sessions 新增 share_config 列（公开分享配置）。
         */
        private val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE local_sessions ADD COLUMN share_config TEXT")
            }
        }

        /**
         * v8 → v9：local_sessions 新增 archived / plot_choice_style 列。
         */
        private val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE local_sessions ADD COLUMN archived INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE local_sessions ADD COLUMN plot_choice_style TEXT")
            }
        }

        /**
         * v9 → v10：
         * 1) local_sessions 新增 archive_session_id 列（用于"提取归档 N 轮"功能）。
         * 2) 新增 8 张扩展功能表（hooks / tasks / workflows / skills / tools / mcp_servers / api_keys / message_favorites），
         *    让本地模式具备与远程模式同款的扩展能力。
         */
        private val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE local_sessions ADD COLUMN archive_session_id TEXT")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS local_hooks (
                        id TEXT NOT NULL PRIMARY KEY,
                        name TEXT NOT NULL,
                        event TEXT NOT NULL,
                        description TEXT,
                        enabled INTEGER NOT NULL DEFAULT 1,
                        scope TEXT NOT NULL DEFAULT 'global',
                        priority INTEGER NOT NULL DEFAULT 100,
                        actions_json TEXT NOT NULL DEFAULT '[]',
                        conditions_json TEXT,
                        permissions_json TEXT,
                        timeout_ms INTEGER NOT NULL DEFAULT 3000,
                        max_retries INTEGER NOT NULL DEFAULT 0,
                        trigger_mode TEXT NOT NULL DEFAULT 'always',
                        condition_logic TEXT NOT NULL DEFAULT 'and',
                        character_id TEXT,
                        conversation_id TEXT,
                        user_id TEXT,
                        created_at TEXT NOT NULL,
                        updated_at TEXT NOT NULL
                    )
                    """.trimIndent()
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS local_tasks (
                        id TEXT NOT NULL PRIMARY KEY,
                        kind TEXT NOT NULL DEFAULT 'custom',
                        name TEXT NOT NULL,
                        description TEXT,
                        enabled INTEGER NOT NULL DEFAULT 1,
                        trigger TEXT NOT NULL DEFAULT 'manual',
                        config_json TEXT,
                        target_session_id TEXT,
                        prompt TEXT,
                        created_at TEXT NOT NULL,
                        last_run TEXT,
                        next_run TEXT
                    )
                    """.trimIndent()
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS local_workflows (
                        id TEXT NOT NULL PRIMARY KEY,
                        name TEXT NOT NULL,
                        description TEXT,
                        enabled INTEGER NOT NULL DEFAULT 1,
                        trigger TEXT NOT NULL DEFAULT 'manual',
                        config_json TEXT,
                        created_at TEXT NOT NULL
                    )
                    """.trimIndent()
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS local_skills (
                        id TEXT NOT NULL PRIMARY KEY,
                        name TEXT NOT NULL,
                        description TEXT,
                        aliases_json TEXT NOT NULL DEFAULT '[]',
                        enabled INTEGER NOT NULL DEFAULT 1,
                        parameters_json TEXT,
                        created_at TEXT NOT NULL
                    )
                    """.trimIndent()
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS local_tools (
                        id TEXT NOT NULL PRIMARY KEY,
                        name TEXT NOT NULL,
                        description TEXT,
                        enabled INTEGER NOT NULL DEFAULT 1,
                        parameters_json TEXT,
                        implementation_json TEXT,
                        builtin INTEGER NOT NULL DEFAULT 0,
                        created_at TEXT NOT NULL
                    )
                    """.trimIndent()
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS local_mcp_servers (
                        id TEXT NOT NULL PRIMARY KEY,
                        name TEXT NOT NULL,
                        transport TEXT NOT NULL DEFAULT 'streamable-http',
                        description TEXT,
                        enabled INTEGER NOT NULL DEFAULT 1,
                        auto_connect INTEGER NOT NULL DEFAULT 0,
                        connected INTEGER NOT NULL DEFAULT 0,
                        tool_count INTEGER NOT NULL DEFAULT 0,
                        url TEXT,
                        command TEXT,
                        args_json TEXT,
                        env_json TEXT,
                        builtin INTEGER NOT NULL DEFAULT 0,
                        created_at TEXT NOT NULL,
                        last_connected_at TEXT
                    )
                    """.trimIndent()
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS local_api_keys (
                        id TEXT NOT NULL PRIMARY KEY,
                        name TEXT NOT NULL,
                        key TEXT NOT NULL,
                        created_at TEXT NOT NULL,
                        updated_at TEXT NOT NULL
                    )
                    """.trimIndent()
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS local_message_favorites (
                        id TEXT NOT NULL PRIMARY KEY,
                        session_id TEXT NOT NULL,
                        title TEXT NOT NULL,
                        message_ids_json TEXT NOT NULL DEFAULT '[]',
                        created_at TEXT NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_local_message_favorites_session_id ON local_message_favorites (session_id)")
            }
        }

        /**
         * v10 → v11：
         * 1) local_ai_models 新增故障转移策略列：token_limit_daily / token_limit_weekly / failover_timeout / input_price / output_price。
         * 2) 新增 local_failover_health 表：持久化模型健康状态（连续失败/冷却期），跨重启保留。
         */
        val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE local_ai_models ADD COLUMN token_limit_daily INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE local_ai_models ADD COLUMN token_limit_weekly INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE local_ai_models ADD COLUMN failover_timeout INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE local_ai_models ADD COLUMN input_price REAL")
                db.execSQL("ALTER TABLE local_ai_models ADD COLUMN output_price REAL")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS local_failover_health (
                        model_id TEXT NOT NULL PRIMARY KEY,
                        consecutive_failures INTEGER NOT NULL DEFAULT 0,
                        last_failure_code INTEGER NOT NULL DEFAULT 0,
                        last_failure_at_ms INTEGER NOT NULL DEFAULT 0,
                        cooldown_until_ms INTEGER NOT NULL DEFAULT 0,
                        daily_failures INTEGER NOT NULL DEFAULT 0,
                        daily_failures_date TEXT NOT NULL DEFAULT ''
                    )
                    """.trimIndent()
                )
            }
        }

        /** 数据库实例缓存：按 db 名（含扩展）区分，支持多 profile 切换。 */
        private val INSTANCES = mutableMapOf<String, NekobotDatabase>()

        /**
         * v11 → v12：local_sessions 新增 session_mode 列（会话模式：character/agent/group）。
         * 用于 agent 模式进度卡片显示等场景，默认 'character' 与现有会话一致。
         */
        private val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE local_sessions ADD COLUMN session_mode TEXT NOT NULL DEFAULT 'character'")
            }
        }

        /**
         * v12 → v13：local_messages 新增 thinking_cards 列（agent 模式持久化进度卡片 JSON）。
         */
        private val MIGRATION_12_13 = object : Migration(12, 13) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE local_messages ADD COLUMN thinking_cards TEXT")
            }
        }

        /**
         * v13 → v14：local_character_memories 新增 memory_path/version/updated_at/conversation_id 列
         * + 索引（对齐原仓库 memoryfs 的 path 概念，支持 append/replace 语义与会话隔离）。
         */
        private val MIGRATION_13_14 = object : Migration(13, 14) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE local_character_memories ADD COLUMN memory_path TEXT")
                db.execSQL("ALTER TABLE local_character_memories ADD COLUMN version INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE local_character_memories ADD COLUMN updated_at TEXT")
                db.execSQL("ALTER TABLE local_character_memories ADD COLUMN conversation_id TEXT")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_local_character_memories_character_id_category ON local_character_memories(character_id, category)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_local_character_memories_character_id_target_id_category ON local_character_memories(character_id, target_id, category)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_local_character_memories_memory_path ON local_character_memories(memory_path)")
            }
        }

        /**
         * v14 → v15：local_sessions 新增 plot_outline 列（剧情大纲文本，AI 生成选项时围绕此走向推进）。
         */
        private val MIGRATION_14_15 = object : Migration(14, 15) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE local_sessions ADD COLUMN plot_outline TEXT")
            }
        }

        /**
         * v15 → v16：local_sessions 新增 user_persona 列（本会话用户人设/背景提示词）。
         */
        private val MIGRATION_15_16 = object : Migration(15, 16) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE local_sessions ADD COLUMN user_persona TEXT")
            }
        }

        /**
         * v16 → v17：local_state_snapshots 新增 user_message/assistant_message 列
         *（本轮对话原文，供「状态历程」界面底部对话回放展示）。
         */
        private val MIGRATION_16_17 = object : Migration(16, 17) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE local_state_snapshots ADD COLUMN user_message TEXT")
                db.execSQL("ALTER TABLE local_state_snapshots ADD COLUMN assistant_message TEXT")
            }
        }

        /**
         * v17 → v18：新增 local_hook_logs 表（Hook 执行日志持久化）。
         *
         * 每次 hook 触发（成功/失败/部分成功）追加一条日志，供 HooksScreen 的"查看日志"功能展示。
         * 字段对齐 [com.nekobot.app.data.model.HookExecutionLog]。
         */
        private val MIGRATION_17_18 = object : Migration(17, 18) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS local_hook_logs (
                        id TEXT NOT NULL PRIMARY KEY,
                        hook_id TEXT NOT NULL,
                        event_id TEXT,
                        status TEXT NOT NULL,
                        actions_executed INTEGER NOT NULL DEFAULT 0,
                        error TEXT,
                        duration_ms INTEGER NOT NULL DEFAULT 0,
                        conversation_id TEXT,
                        event_type TEXT,
                        created_at TEXT NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_local_hook_logs_hook_id ON local_hook_logs (hook_id)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_local_hook_logs_created_at ON local_hook_logs (created_at)")
            }
        }

        /**
         * v18 → v19：补齐本地群聊会话持久化字段。
         *
         * 旧版本只保存 session_mode，创建弹窗提交的 character_ids / group_config 会丢失，
         * 因而重进会话后无法构建群聊管线。新增字段均可空或有默认值，保留现有数据。
         */
        private val MIGRATION_18_19 = object : Migration(18, 19) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE local_sessions ADD COLUMN group_id TEXT")
                db.execSQL("ALTER TABLE local_sessions ADD COLUMN character_ids TEXT")
                db.execSQL("ALTER TABLE local_sessions ADD COLUMN group_config TEXT")
                db.execSQL("ALTER TABLE local_sessions ADD COLUMN group_active_speaker TEXT")
                db.execSQL("ALTER TABLE local_sessions ADD COLUMN group_turn_count INTEGER NOT NULL DEFAULT 0")
            }
        }

        /**
         * v19 → v20：补齐本地 AI 模型的用途专属配置字段，与原仓库模型配置结构保持一致。
         */
        private val MIGRATION_19_20 = object : Migration(19, 20) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE local_ai_models ADD COLUMN max_context_length INTEGER")
                db.execSQL("ALTER TABLE local_ai_models ADD COLUMN supports_tools INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE local_ai_models ADD COLUMN supports_reasoning INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE local_ai_models ADD COLUMN tts_provider TEXT NOT NULL DEFAULT 'openai'")
                db.execSQL("ALTER TABLE local_ai_models ADD COLUMN tts_url TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE local_ai_models ADD COLUMN tts_model TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE local_ai_models ADD COLUMN tts_voice TEXT NOT NULL DEFAULT 'default'")
                db.execSQL("ALTER TABLE local_ai_models ADD COLUMN tts_speed REAL NOT NULL DEFAULT 1.0")
                db.execSQL("ALTER TABLE local_ai_models ADD COLUMN tts_pitch REAL NOT NULL DEFAULT 1.0")
                db.execSQL("ALTER TABLE local_ai_models ADD COLUMN tts_volume REAL NOT NULL DEFAULT 1.0")
                db.execSQL("ALTER TABLE local_ai_models ADD COLUMN tts_format TEXT NOT NULL DEFAULT 'mp3'")
                db.execSQL("ALTER TABLE local_ai_models ADD COLUMN tts_upload_url TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE local_ai_models ADD COLUMN tts_headers TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE local_ai_models ADD COLUMN tts_body_template TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE local_ai_models ADD COLUMN tts_resource_id TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE local_ai_models ADD COLUMN tts_ref_audio TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE local_ai_models ADD COLUMN tts_user TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE local_ai_models ADD COLUMN language TEXT NOT NULL DEFAULT 'zh'")
                db.execSQL("ALTER TABLE local_ai_models ADD COLUMN stt_provider TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE local_ai_models ADD COLUMN stt_url TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE local_ai_models ADD COLUMN stt_model TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE local_ai_models ADD COLUMN stt_headers TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE local_ai_models ADD COLUMN dimensions INTEGER NOT NULL DEFAULT 1536")
                db.execSQL("ALTER TABLE local_ai_models ADD COLUMN size TEXT NOT NULL DEFAULT '1024x1024'")
                db.execSQL("ALTER TABLE local_ai_models ADD COLUMN prompt_template TEXT NOT NULL DEFAULT ''")
            }
        }

        /** v20 → v21：本地消息持久化 TTS 音频路径。 */
        private val MIGRATION_20_21 = object : Migration(20, 21) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE local_messages ADD COLUMN audio_url TEXT")
            }
        }

        /** v21 → v22：新增 OAuth 账号表，并让本地模型引用 OAuth 账号。 */
        private val MIGRATION_21_22 = object : Migration(21, 22) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE local_ai_models ADD COLUMN oauth_account_id TEXT")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS local_oauth_accounts (
                        id TEXT NOT NULL PRIMARY KEY,
                        provider TEXT NOT NULL,
                        label TEXT NOT NULL,
                        encrypted_credentials TEXT NOT NULL,
                        metadata_json TEXT NOT NULL DEFAULT '{}',
                        status TEXT NOT NULL DEFAULT 'connected',
                        expires_at INTEGER,
                        created_at TEXT NOT NULL,
                        updated_at TEXT NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_local_oauth_accounts_provider " +
                        "ON local_oauth_accounts(provider)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_local_ai_models_oauth_account_id " +
                        "ON local_ai_models(oauth_account_id)"
                )
            }
        }

        /** v22 → v23：持久化 Agent 助手消息的完整工具调用历史。 */
        private val MIGRATION_22_23 = object : Migration(22, 23) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE local_messages ADD COLUMN tool_call_history TEXT")
            }
        }

        /** v23 → v24：为每个本地 AI 模型增加独立代理链接。 */
        private val MIGRATION_23_24 = object : Migration(23, 24) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE local_ai_models ADD COLUMN proxy_url TEXT NOT NULL DEFAULT ''")
            }
        }

        /**
         * v24 → v25：补齐本地自动化状态与主动聊天消息来源。
         *
         * 所有变更均为追加列，升级时保留现有会话、任务和工作流配置。
         */
        val MIGRATION_24_25 = object : Migration(24, 25) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE local_messages ADD COLUMN source TEXT")
                db.execSQL("ALTER TABLE local_tasks ADD COLUMN status TEXT NOT NULL DEFAULT 'idle'")
                db.execSQL("ALTER TABLE local_tasks ADD COLUMN last_error TEXT")
                db.execSQL("ALTER TABLE local_workflows ADD COLUMN session_id TEXT")
                db.execSQL("ALTER TABLE local_workflows ADD COLUMN last_run TEXT")
                db.execSQL("ALTER TABLE local_workflows ADD COLUMN next_run TEXT")
                db.execSQL("ALTER TABLE local_workflows ADD COLUMN status TEXT NOT NULL DEFAULT 'idle'")
                db.execSQL("ALTER TABLE local_workflows ADD COLUMN last_error TEXT")
            }
        }

        /** v25 → v26：增加本地知识库文档与切片索引表。 */
        val MIGRATION_25_26 = object : Migration(25, 26) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS local_knowledge_documents (
                        id TEXT NOT NULL PRIMARY KEY,
                        title TEXT NOT NULL,
                        content TEXT NOT NULL,
                        source TEXT,
                        tags_json TEXT NOT NULL DEFAULT '[]',
                        metadata_json TEXT,
                        indexed INTEGER NOT NULL DEFAULT 0,
                        created_at TEXT NOT NULL,
                        updated_at TEXT NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS local_knowledge_chunks (
                        id TEXT NOT NULL PRIMARY KEY,
                        document_id TEXT NOT NULL,
                        chunk_index INTEGER NOT NULL,
                        content TEXT NOT NULL,
                        embedding_json TEXT,
                        FOREIGN KEY(document_id) REFERENCES local_knowledge_documents(id) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_local_knowledge_chunks_document_id ON local_knowledge_chunks(document_id)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_local_knowledge_chunks_document_id_chunk_index ON local_knowledge_chunks(document_id, chunk_index)")
            }
        }

        /** v26 → v27：世界书条目增加动态状态触发条件。 */
        val MIGRATION_26_27 = object : Migration(26, 27) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE local_world_book_entries ADD COLUMN trigger_sources_json TEXT")
                db.execSQL("ALTER TABLE local_world_book_entries ADD COLUMN state_triggers_json TEXT")
                db.execSQL("ALTER TABLE local_world_book_entries ADD COLUMN match_mode TEXT NOT NULL DEFAULT 'any'")
                db.execSQL("ALTER TABLE local_world_book_entries ADD COLUMN entry_type TEXT NOT NULL DEFAULT 'lore'")
            }
        }

        /** v27 → v28：本地 HTTP MCP 服务增加自定义请求头。 */
        val MIGRATION_27_28 = object : Migration(27, 28) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE local_mcp_servers ADD COLUMN headers_json TEXT")
            }
        }

        /** v28 → v29：助手消息保存模型思考/推理内容。 */
        val MIGRATION_28_29 = object : Migration(28, 29) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE local_messages ADD COLUMN reasoning_content TEXT")
            }
        }

        /** v29 → v30：增加本地 Agent 运行检查点，支持进程中断后的安全恢复。 */
        val MIGRATION_29_30 = object : Migration(29, 30) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS local_agent_runs (
                        session_id TEXT NOT NULL PRIMARY KEY,
                        run_id TEXT NOT NULL,
                        user_message_id TEXT NOT NULL,
                        prompt TEXT NOT NULL,
                        attachments_json TEXT,
                        status TEXT NOT NULL,
                        stage TEXT NOT NULL,
                        checkpoint_history TEXT,
                        completed_tool_calls INTEGER NOT NULL,
                        last_tool_name TEXT,
                        last_error TEXT,
                        assistant_message_id TEXT,
                        created_at TEXT NOT NULL,
                        updated_at TEXT NOT NULL,
                        FOREIGN KEY(session_id) REFERENCES local_sessions(id) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_local_agent_runs_user_message_id " +
                        "ON local_agent_runs(user_message_id)"
                )
            }
        }

        /** v30 → v31：RAG 引用段落定位 + 路由决策日志。 */
        val MIGRATION_30_31 = object : Migration(30, 31) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // 知识库切片增加字符偏移量
                db.execSQL("ALTER TABLE local_knowledge_chunks ADD COLUMN char_offset INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE local_knowledge_chunks ADD COLUMN char_end INTEGER NOT NULL DEFAULT 0")
                // 消息增加引用和路由决策关联
                db.execSQL("ALTER TABLE local_messages ADD COLUMN knowledge_citations TEXT")
                db.execSQL("ALTER TABLE local_messages ADD COLUMN routing_decision_id TEXT")
                // 路由决策日志表
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS routing_decision_logs (
                        id TEXT NOT NULL PRIMARY KEY,
                        session_id TEXT NOT NULL,
                        created_at TEXT NOT NULL,
                        decision_json TEXT NOT NULL,
                        selected_model_id TEXT NOT NULL,
                        selected_model_name TEXT NOT NULL,
                        estimated_cost_usd REAL NOT NULL,
                        actual_cost_usd REAL,
                        actual_duration_ms INTEGER,
                        actual_ttft_ms INTEGER,
                        success INTEGER NOT NULL DEFAULT 0,
                        failure_reason TEXT,
                        quality_score INTEGER NOT NULL DEFAULT 0,
                        is_ab_test INTEGER NOT NULL DEFAULT 0,
                        ab_test_group TEXT
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_routing_decision_logs_session_id ON routing_decision_logs(session_id)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_routing_decision_logs_created_at ON routing_decision_logs(created_at)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_routing_decision_logs_selected_model_id ON routing_decision_logs(selected_model_id)")
            }
        }

        /** v31 → v32：本地世界书新增封面地址。 */
        val MIGRATION_31_32 = object : Migration(31, 32) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE local_world_books ADD COLUMN cover_url TEXT")
            }
        }

        /** v32 → v33：新增消息 AI 生图任务及本地图片引用。 */
        val MIGRATION_32_33 = object : Migration(32, 33) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS local_message_images (
                        id TEXT NOT NULL PRIMARY KEY,
                        session_id TEXT NOT NULL,
                        message_id TEXT NOT NULL,
                        prompt TEXT NOT NULL,
                        status TEXT NOT NULL,
                        file_name TEXT,
                        file_path TEXT,
                        mime_type TEXT,
                        model_id TEXT,
                        model_name TEXT,
                        error_message TEXT,
                        created_at TEXT NOT NULL,
                        updated_at TEXT NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_local_message_images_session_id " +
                        "ON local_message_images(session_id)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_local_message_images_message_id " +
                        "ON local_message_images(message_id)"
                )
            }
        }

        val MIGRATION_33_34 = object : Migration(33, 34) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE local_message_images ADD COLUMN reference_image_path TEXT")
                db.execSQL("ALTER TABLE local_message_images ADD COLUMN reference_image_mime_type TEXT")
            }
        }

        /** v34 → v35：记录聊天 TTS 音频的最后更新时刻，供跨设备增量同步使用。 */
        val MIGRATION_34_35 = object : Migration(34, 35) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE local_messages ADD COLUMN audio_updated_at TEXT")
            }
        }

        /** v35 → v36：为对话模型增加视觉输入能力开关。 */
        val MIGRATION_35_36 = object : Migration(35, 36) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE local_ai_models ADD COLUMN supports_vision INTEGER NOT NULL DEFAULT 0"
                )
            }
        }

        /** v36 → v37：Agent 任务列表（todo_write 工具，会话级持久化）。 */
        val MIGRATION_36_37 = object : Migration(36, 37) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE local_sessions ADD COLUMN agent_todos TEXT")
            }
        }

        /** v37 → v38：Agent 会话目标（/goal）与规格任务（/spec），会话级持久化。 */
        val MIGRATION_37_38 = object : Migration(37, 38) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE local_sessions ADD COLUMN agent_goal TEXT")
                db.execSQL("ALTER TABLE local_sessions ADD COLUMN agent_spec TEXT")
            }
        }

        /** v38 → v39：消息生成耗时（毫秒），用于 AI 气泡下方展示 tok/s。 */
        val MIGRATION_38_39 = object : Migration(38, 39) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE local_messages ADD COLUMN duration_ms REAL")
            }
        }

        /**
         * v39 → v40：Agent 工具消息逐条落库（一轮任务的完整工具轨迹）。
         *
         * 过去一轮任务的上百次工具调用只保存在内存和单个 JSON 检查点里，
         * 中断/进程回收后会丢失。新表按追加行保存每条 assistant/tool 消息。
         */
        val MIGRATION_39_40 = object : Migration(39, 40) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS local_agent_tool_messages (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        session_id TEXT NOT NULL,
                        run_id TEXT NOT NULL,
                        role TEXT NOT NULL,
                        payload TEXT NOT NULL,
                        created_at TEXT NOT NULL,
                        FOREIGN KEY(session_id) REFERENCES local_sessions(id) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_local_agent_tool_messages_session_id " +
                        "ON local_agent_tool_messages(session_id)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_local_agent_tool_messages_run_id " +
                        "ON local_agent_tool_messages(run_id)"
                )
            }
        }

        /**
         * v40 → v41：角色扮演对话基础能力补齐。
         *
         * - `local_messages.deleted`：单条删除改为软删除，避免物理删除造成上下文断点。
         * - `local_ai_models.stop_sequences`：模型级停止字符串（JSON 数组），
         *   生成到该串即截断，防止模型续写用户发言或泄漏提示词标记。
         */
        val MIGRATION_40_41 = object : Migration(40, 41) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE local_messages ADD COLUMN deleted INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE local_ai_models ADD COLUMN stop_sequences TEXT")
            }
        }

        /**
         * v41 → v42：角色扮演第 2 轮（P1 核心手感）。
         *
         * - `local_message_variants`：swipes 多候选回复。重新生成改为追加候选，不再删除旧回复；
         *   消息本体始终保存当前选中候选的正文，`variant_index` / `variant_count` 供气泡切换器使用。
         * - `local_world_book_entries.depth`：position = "at_depth" 时把条目插入到对话末尾往前
         *   第 N 条消息之前（0 = 最后一条消息之后），默认 4 与酒馆一致。
         */
        val MIGRATION_41_42 = object : Migration(41, 42) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE local_messages ADD COLUMN variant_index INTEGER NOT NULL DEFAULT 0"
                )
                db.execSQL(
                    "ALTER TABLE local_messages ADD COLUMN variant_count INTEGER NOT NULL DEFAULT 0"
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS local_message_variants (
                        id TEXT NOT NULL PRIMARY KEY,
                        message_id TEXT NOT NULL,
                        session_id TEXT NOT NULL,
                        variant_index INTEGER NOT NULL,
                        content TEXT NOT NULL,
                        reasoning_content TEXT,
                        model TEXT,
                        input_tokens INTEGER,
                        output_tokens INTEGER,
                        duration_ms REAL,
                        created_at TEXT NOT NULL,
                        FOREIGN KEY(message_id) REFERENCES local_messages(id)
                            ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_local_message_variants_message_id " +
                        "ON local_message_variants(message_id)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_local_message_variants_session_id " +
                        "ON local_message_variants(session_id)"
                )
                db.execSQL(
                    "ALTER TABLE local_world_book_entries ADD COLUMN depth INTEGER NOT NULL DEFAULT 4"
                )
            }
        }

        /**
         * v42 → v43：local_sessions 新增 auto_name_interval 列（会话级自动命名间隔，
         * 0 表示关闭自动命名，默认 10 与旧版硬编码常量一致）。
         */
        val MIGRATION_42_43 = object : Migration(42, 43) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE local_sessions ADD COLUMN auto_name_interval INTEGER NOT NULL DEFAULT 10"
                )
            }
        }

        /**
         * v43 → v44：local_sessions 新增 inherit_character / inherit_character_greeting 列
         * （Agent 会话是否继承绑定角色的完整能力，以及是否使用角色卡开场白）。默认关闭。
         */
        val MIGRATION_43_44 = object : Migration(43, 44) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE local_sessions ADD COLUMN inherit_character INTEGER NOT NULL DEFAULT 0"
                )
                db.execSQL(
                    "ALTER TABLE local_sessions ADD COLUMN inherit_character_greeting INTEGER NOT NULL DEFAULT 0"
                )
            }
        }

        /**
         * v44 → v45：新增 local_stickers（本地自定义表情包）。
         *
         * 名称 + 图片文件：名称即聊天正文 `[名称]` 的匹配键，文件存于私有 stickers 目录。
         */
        val MIGRATION_44_45 = object : Migration(44, 45) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS local_stickers (
                        id TEXT NOT NULL PRIMARY KEY,
                        name TEXT NOT NULL,
                        file_name TEXT NOT NULL,
                        file_path TEXT NOT NULL,
                        mime_type TEXT,
                        size_bytes INTEGER NOT NULL DEFAULT 0,
                        source TEXT,
                        created_at TEXT NOT NULL,
                        updated_at TEXT NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_local_stickers_name ON local_stickers(name)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_local_stickers_updated_at " +
                        "ON local_stickers(updated_at)"
                )
            }
        }

        /** v45 → v46：长期会话开关、角色记忆标签与可追溯的经历档案。 */
        val MIGRATION_45_46 = object : Migration(45, 46) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // SQLite 普通索引以 rowid 作为隐含的末级排序键，匹配 (created_at, rowid) 游标。
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_local_messages_session_id_created_at " +
                        "ON local_messages(session_id, created_at)"
                )
                db.execSQL("ALTER TABLE local_sessions ADD COLUMN long_conversation_enabled INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE local_sessions ADD COLUMN long_conversation_tail_until_id TEXT")
                db.execSQL("ALTER TABLE local_character_memories ADD COLUMN tags_json TEXT")
                db.execSQL("ALTER TABLE local_character_memories ADD COLUMN tags_edited INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE local_character_memories ADD COLUMN source_session_id TEXT")
                db.execSQL("ALTER TABLE local_character_memories ADD COLUMN source_start_message_id TEXT")
                db.execSQL("ALTER TABLE local_character_memories ADD COLUMN source_end_message_id TEXT")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS local_experience_archives (
                        id TEXT NOT NULL PRIMARY KEY,
                        session_id TEXT NOT NULL,
                        start_message_id TEXT NOT NULL,
                        end_message_id TEXT NOT NULL,
                        source_started_at TEXT NOT NULL,
                        source_ended_at TEXT NOT NULL,
                        summary TEXT NOT NULL,
                        tags_json TEXT NOT NULL DEFAULT '[]',
                        source_fingerprint TEXT NOT NULL,
                        status TEXT NOT NULL DEFAULT 'ready',
                        summary_edited INTEGER NOT NULL DEFAULT 0,
                        tags_edited INTEGER NOT NULL DEFAULT 0,
                        created_at TEXT NOT NULL,
                        updated_at TEXT NOT NULL,
                        FOREIGN KEY(session_id) REFERENCES local_sessions(id) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_local_experience_archives_session_id ON local_experience_archives(session_id)")
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS index_local_experience_archives_session_id_start_message_id_end_message_id " +
                        "ON local_experience_archives(session_id, start_message_id, end_message_id)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_local_experience_archives_session_id_status_source_started_at " +
                        "ON local_experience_archives(session_id, status, source_started_at)"
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS local_experience_sources (
                        archive_id TEXT NOT NULL,
                        message_id TEXT NOT NULL,
                        PRIMARY KEY(archive_id, message_id),
                        FOREIGN KEY(archive_id) REFERENCES local_experience_archives(id) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_local_experience_sources_message_id ON local_experience_sources(message_id)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS local_experience_archive_jobs (
                        session_id TEXT NOT NULL PRIMARY KEY,
                        checkpoint_message_id TEXT,
                        status TEXT NOT NULL DEFAULT 'idle',
                        processed_count INTEGER NOT NULL DEFAULT 0,
                        total_count INTEGER,
                        generated_count INTEGER NOT NULL DEFAULT 0,
                        error TEXT,
                        updated_at TEXT NOT NULL,
                        FOREIGN KEY(session_id) REFERENCES local_sessions(id) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                installExperienceInvalidationTriggers(db)
            }
        }

        /** v46 → v47：为本地会话增加可配置的延迟回复（PR#24）。 */
        val MIGRATION_46_47 = object : Migration(46, 47) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE local_sessions ADD COLUMN delay_reply_enabled INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE local_sessions ADD COLUMN delay_reply_delay_seconds INTEGER NOT NULL DEFAULT 2")
            }
        }

        /** v47 → v48：模型价格区分缓存命中价与缓存写入价（非缓存部分仍用输入价）。 */
        val MIGRATION_47_48 = object : Migration(47, 48) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE local_ai_models ADD COLUMN cache_read_price REAL")
                db.execSQL("ALTER TABLE local_ai_models ADD COLUMN cache_write_price REAL")
            }
        }

        /** v48 → v49：为本地子代理任务与待办增加档案级持久存储。 */
        val MIGRATION_48_49 = object : Migration(48, 49) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS local_subagent_tasks (
                        task_id TEXT NOT NULL,
                        session_id TEXT NOT NULL,
                        root_run_id TEXT NOT NULL,
                        parent_task_id TEXT,
                        parent_message_id TEXT,
                        parent_tool_call_id TEXT,
                        request_key TEXT,
                        description TEXT NOT NULL,
                        prompt TEXT NOT NULL,
                        run_in_background INTEGER NOT NULL,
                        depth INTEGER NOT NULL,
                        status TEXT NOT NULL,
                        stage TEXT NOT NULL,
                        execution_generation INTEGER NOT NULL,
                        completed_tool_calls INTEGER NOT NULL,
                        checkpoint_sequence INTEGER NOT NULL,
                        todos_json TEXT NOT NULL,
                        result_text TEXT NOT NULL,
                        error_text TEXT,
                        model_used TEXT NOT NULL,
                        tool_calls INTEGER NOT NULL,
                        steps_json TEXT NOT NULL,
                        created_at INTEGER NOT NULL,
                        started_at INTEGER,
                        finished_at INTEGER,
                        updated_at INTEGER NOT NULL,
                        source_device_id TEXT,
                        PRIMARY KEY(task_id),
                        FOREIGN KEY(session_id) REFERENCES local_sessions(id) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_local_subagent_tasks_session_id ON local_subagent_tasks(session_id)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_local_subagent_tasks_parent_task_id ON local_subagent_tasks(parent_task_id)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_local_subagent_tasks_request_key ON local_subagent_tasks(request_key)")
            }
        }

        /** v49 → v50：保留子代理协议上下文，并逐条记录工具调用状态以支持安全恢复。 */
        val MIGRATION_49_50 = object : Migration(49, 50) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE local_subagent_tasks ADD COLUMN tool_call_states_json TEXT NOT NULL DEFAULT '{}'"
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS local_subagent_messages (
                        task_id TEXT NOT NULL,
                        sequence INTEGER NOT NULL,
                        payload_json TEXT NOT NULL,
                        created_at INTEGER NOT NULL,
                        PRIMARY KEY(task_id, sequence),
                        FOREIGN KEY(task_id) REFERENCES local_subagent_tasks(task_id) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_local_subagent_messages_task_id ON local_subagent_messages(task_id)"
                )
            }
        }

        /** v50 → v51：独立持久化子代理工具调用检查点和完成通知 outbox。 */
        val MIGRATION_50_51 = object : Migration(50, 51) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS local_subagent_tool_calls (
                        task_id TEXT NOT NULL,
                        execution_generation INTEGER NOT NULL,
                        call_id TEXT NOT NULL,
                        assistant_sequence INTEGER NOT NULL,
                        result_sequence INTEGER,
                        tool_name TEXT NOT NULL,
                        arguments_summary TEXT NOT NULL,
                        status TEXT NOT NULL,
                        started_at INTEGER,
                        finished_at INTEGER,
                        recovery_decision TEXT,
                        PRIMARY KEY(task_id, execution_generation, call_id),
                        FOREIGN KEY(task_id) REFERENCES local_subagent_tasks(task_id) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_local_subagent_tool_calls_task_id ON local_subagent_tool_calls(task_id)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_local_subagent_tool_calls_task_id_execution_generation_status ON local_subagent_tool_calls(task_id, execution_generation, status)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS local_agent_notices (
                        notice_id TEXT NOT NULL PRIMARY KEY,
                        task_id TEXT NOT NULL,
                        session_id TEXT NOT NULL,
                        parent_task_id TEXT,
                        execution_generation INTEGER NOT NULL,
                        payload TEXT NOT NULL,
                        delivery_state TEXT NOT NULL DEFAULT 'pending',
                        created_at INTEGER NOT NULL,
                        delivered_at INTEGER,
                        consumed_by_run_id TEXT,
                        FOREIGN KEY(task_id) REFERENCES local_subagent_tasks(task_id) ON UPDATE NO ACTION ON DELETE CASCADE,
                        FOREIGN KEY(parent_task_id) REFERENCES local_subagent_tasks(task_id) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_local_agent_notices_task_id ON local_agent_notices(task_id)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_local_agent_notices_session_id_delivery_state_created_at ON local_agent_notices(session_id, delivery_state, created_at)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_local_agent_notices_parent_task_id_delivery_state ON local_agent_notices(parent_task_id, delivery_state)")
            }
        }

        /** v51 → v52：记录失败/终止任务重试所来源的子代理任务。 */
        val MIGRATION_51_52 = object : Migration(51, 52) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE local_subagent_tasks ADD COLUMN source_task_id TEXT")
            }
        }

        /** Room 不声明触发器；数据库打开时也安装一次，覆盖全新安装。 */
        private fun installExperienceInvalidationTriggers(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TRIGGER IF NOT EXISTS experience_source_content_changed
                AFTER UPDATE OF content, deleted ON local_messages
                WHEN OLD.content IS NOT NEW.content OR OLD.deleted != NEW.deleted
                BEGIN
                    UPDATE local_experience_archives SET status = 'stale'
                    WHERE id IN (SELECT archive_id FROM local_experience_sources WHERE message_id = NEW.id);
                END
                """.trimIndent()
            )
            db.execSQL(
                """
                CREATE TRIGGER IF NOT EXISTS experience_source_deleted
                AFTER DELETE ON local_messages
                BEGIN
                    UPDATE local_experience_archives SET status = 'stale'
                    WHERE id IN (SELECT archive_id FROM local_experience_sources WHERE message_id = OLD.id);
                END
                """.trimIndent()
            )
            db.execSQL(
                """
                CREATE TRIGGER IF NOT EXISTS experience_source_replaced
                AFTER INSERT ON local_messages
                BEGIN
                    UPDATE local_experience_archives SET status = 'stale'
                    WHERE id IN (SELECT archive_id FROM local_experience_sources WHERE message_id = NEW.id);
                END
                """.trimIndent()
            )
        }

        val MIGRATION_52_53 = object : Migration(52, 53) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // main v52 has no companion tables. Keep all released migrations intact,
                // and introduce the PR's memory/session structures only after that version.
                CompanionSchema.create(db)
                CompanionSchema.createSearch(db)
                FusedCompanionSchema.migrate(db)
                CompanionTransferSchema.migrate(db)
            }
        }

        val MIGRATION_53_54 = object : Migration(53, 54) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE companion_memories ADD COLUMN coreExcluded INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_54_55 = object : Migration(54, 55) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE companion_scopes ADD COLUMN embeddingModelId TEXT")
            }
        }


        val MIGRATION_55_56 = object : Migration(55, 56) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS companion_relationship_state (sessionId TEXT NOT NULL PRIMARY KEY, characterId TEXT NOT NULL, version INTEGER NOT NULL, enabled INTEGER NOT NULL, automatic INTEGER NOT NULL, interval INTEGER NOT NULL, modelId TEXT, awaitingHistory INTEGER NOT NULL, cursorId TEXT, baselineJson TEXT NOT NULL, legacy INTEGER NOT NULL, mood TEXT NOT NULL, energy TEXT NOT NULL, feelingReason TEXT NOT NULL, feelingSources TEXT NOT NULL, updatedAt INTEGER NOT NULL, notice TEXT, correctionResult TEXT, FOREIGN KEY(sessionId) REFERENCES local_sessions(id) ON UPDATE NO ACTION ON DELETE CASCADE)")
                db.execSQL("CREATE TABLE IF NOT EXISTS companion_relationship_events (id TEXT NOT NULL PRIMARY KEY, sessionId TEXT NOT NULL, eventKey TEXT NOT NULL, revision INTEGER NOT NULL, summary TEXT NOT NULL, reason TEXT NOT NULL, kind TEXT NOT NULL, deltasJson TEXT NOT NULL, sourcesJson TEXT NOT NULL, createdAt INTEGER NOT NULL, corrected INTEGER NOT NULL, FOREIGN KEY(sessionId) REFERENCES companion_relationship_state(sessionId) ON UPDATE NO ACTION ON DELETE CASCADE)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_companion_relationship_events_sessionId_eventKey_revision ON companion_relationship_events(sessionId,eventKey,revision)")
            }
        }

        val MIGRATION_56_57 = object : Migration(56, 57) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE local_characters ADD COLUMN chat_model_queue TEXT DEFAULT NULL")
            }
        }

        val MIGRATION_57_58 = object : Migration(57, 58) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // 旧评估没有情绪强度依据，保留未知，不改变既有心情、积累和评估进度。
                db.execSQL("ALTER TABLE companion_relationship_state ADD COLUMN moodIntensity REAL DEFAULT NULL")
                db.execSQL("ALTER TABLE companion_relationship_state ADD COLUMN historyScopeVersion INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE companion_relationship_state ADD COLUMN historyReviewRequired INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_58_59 = object : Migration(58, 59) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE companion_relationship_state ADD COLUMN narrativeJson TEXT DEFAULT NULL")
                db.execSQL("ALTER TABLE companion_relationship_state ADD COLUMN legacySnapshotJson TEXT DEFAULT NULL")
                db.execSQL("ALTER TABLE companion_relationship_events ADD COLUMN impactsJson TEXT DEFAULT NULL")
                db.execSQL("CREATE TABLE IF NOT EXISTS companion_relationship_assessments (id TEXT NOT NULL PRIMARY KEY, sessionId TEXT NOT NULL, revision INTEGER NOT NULL, narrativeJson TEXT NOT NULL, createdAt INTEGER NOT NULL, correctionKey TEXT, FOREIGN KEY(sessionId) REFERENCES companion_relationship_state(sessionId) ON UPDATE NO ACTION ON DELETE CASCADE)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_companion_relationship_assessments_sessionId_revision ON companion_relationship_assessments(sessionId,revision)")
            }
        }

        val MIGRATION_59_60 = object : Migration(59, 60) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // 旧名称可能来自自动命名，不能自动当作用户指定的展示名。
                db.execSQL("ALTER TABLE local_sessions ADD COLUMN list_title_override TEXT DEFAULT NULL")
            }
        }

        val MIGRATION_60_61 = object : Migration(60, 61) {
            override fun migrate(db: SupportSQLiteDatabase) {
                CompanionExamplesSchema.create(db)
                // 不给存量会话补邀请资格。只清理单会话中有明确后继的旧条目。
                CompanionMemoryReplacementSql.prune(db)
            }
        }

        /**
         * 完整迁移链同时供生产数据库构建和迁移回归测试使用。
         * 新版本必须把迁移追加到这里；缺少迁移时直接失败，绝不静默清空用户数据。
         */
        val MIGRATION_61_62 = object : Migration(61, 62) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS portable_import_commits (id TEXT NOT NULL PRIMARY KEY, createdAt INTEGER NOT NULL)")
            }
        }

        val MIGRATION_62_63 = object : Migration(62, 63) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE local_sessions ADD COLUMN companion_speaking_prompt TEXT")
                db.execSQL("ALTER TABLE local_sessions ADD COLUMN companion_thinking_prompt TEXT")
                db.execSQL("ALTER TABLE local_sessions ADD COLUMN companion_thinking_enabled INTEGER")
            }
        }

        val MIGRATION_63_64 = object : Migration(63, 64) {
            override fun migrate(db: SupportSQLiteDatabase) = CompanionMemoryV2Schema.migrate(db)
        }

        /**
         * 65：Agent 工具循环逐轮记录模型与 Token 用量。
         *
         * - local_messages.model_usage：整轮按模型聚合后的用量，供消息详情展示；
         * - local_agent_tool_messages.usage_json：每完成一轮工具调用就随轨迹行落库的用量。
         * 两列都可空，旧数据无需回填。
         */
        val MIGRATION_64_65 = object : Migration(64, 65) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE local_messages ADD COLUMN model_usage TEXT DEFAULT NULL")
                db.execSQL("ALTER TABLE local_agent_tool_messages ADD COLUMN usage_json TEXT DEFAULT NULL")
            }
        }

        /**
         * 66：Agent 会话工作集。
         *
         * - local_workspace_sets：工作集（名称 + 创建/更新时间）；
         * - local_sessions.workspace_set_id：会话所属工作集，可空（旧数据即"无工作集"）。
         */
        val MIGRATION_65_66 = object : Migration(65, 66) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE local_sessions ADD COLUMN workspace_set_id TEXT DEFAULT NULL")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `local_workspace_sets` (" +
                        "`id` TEXT NOT NULL, `name` TEXT NOT NULL, " +
                        "`created_at` TEXT NOT NULL, `updated_at` TEXT NOT NULL, " +
                        "PRIMARY KEY(`id`))"
                )
            }
        }

        /**
         * 67：工作集说明。
         *
         * 用户可选填写；非空时会注入工作集内会话的提示词栈，作为共用项目的背景。
         */
        val MIGRATION_66_67 = object : Migration(66, 67) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE local_workspace_sets ADD COLUMN description TEXT")
            }
        }

        // 工作集的公共记忆、默认配置与项目任务，旧工作集按空配置读取。
        val MIGRATION_67_68 = object : Migration(67, 68) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE local_workspace_sets ADD COLUMN project_json TEXT")
            }
        }

        /**
         * 69：Agent Harness M2，根任务、事件、证据索引、预算流水与操作回执。
         *
         * 旧任务保持 storage_format=0 并使用原有恢复路径；新任务写入 1。
         * 工具轨迹增加恢复代次，旧代次回调不能更新或删除新代次的数据。
         */
        val MIGRATION_68_69 = object : Migration(68, 69) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE local_agent_runs ADD COLUMN recovery_generation INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE local_agent_runs ADD COLUMN storage_format INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE local_agent_tool_messages ADD COLUMN recovery_generation INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE local_agent_tool_messages ADD COLUMN storage_format INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE local_subagent_tasks ADD COLUMN exit_reason TEXT")
                db.execSQL("ALTER TABLE local_subagent_tasks ADD COLUMN storage_format INTEGER NOT NULL DEFAULT 0")

                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `local_agent_root_runs` (" +
                        "`root_run_id` TEXT NOT NULL, `session_id` TEXT NOT NULL, `generation` INTEGER NOT NULL, " +
                        "`goal_revision` INTEGER NOT NULL, `last_sequence` INTEGER NOT NULL, `exit_reason` TEXT, " +
                        "`verdict_status` TEXT NOT NULL, `storage_format` INTEGER NOT NULL DEFAULT 1, " +
                        "`created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`root_run_id`), " +
                        "FOREIGN KEY(`session_id`) REFERENCES `local_sessions`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_local_agent_root_runs_session_id` ON `local_agent_root_runs` (`session_id`)")

                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `local_agent_events` (" +
                        "`root_run_id` TEXT NOT NULL, `sequence` INTEGER NOT NULL, `session_id` TEXT NOT NULL, " +
                        "`task_id` TEXT, `generation` INTEGER NOT NULL, `type` TEXT NOT NULL, `operation_id` TEXT, " +
                        "`summary` TEXT NOT NULL, `evidence_refs_json` TEXT NOT NULL, `created_at` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`root_run_id`, `sequence`), " +
                        "FOREIGN KEY(`root_run_id`) REFERENCES `local_agent_root_runs`(`root_run_id`) ON UPDATE NO ACTION ON DELETE CASCADE )"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_local_agent_events_session_id` ON `local_agent_events` (`session_id`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_local_agent_events_root_run_id_task_id_created_at` ON `local_agent_events` (`root_run_id`, `task_id`, `created_at`)")

                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `local_agent_evidence` (" +
                        "`evidence_id` TEXT NOT NULL, `profile_id` TEXT NOT NULL, `root_run_id` TEXT NOT NULL, " +
                        "`session_id` TEXT NOT NULL, `task_id` TEXT NOT NULL, `operation_id` TEXT, " +
                        "`source_version` TEXT NOT NULL, `mime_type` TEXT NOT NULL, `size_bytes` INTEGER NOT NULL, " +
                        "`expires_at` INTEGER, `available` INTEGER NOT NULL, `storage_key` TEXT NOT NULL, " +
                        "`summary` TEXT NOT NULL, `created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`evidence_id`), " +
                        "FOREIGN KEY(`root_run_id`) REFERENCES `local_agent_root_runs`(`root_run_id`) ON UPDATE NO ACTION ON DELETE CASCADE )"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_local_agent_evidence_session_id` ON `local_agent_evidence` (`session_id`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_local_agent_evidence_root_run_id_task_id` ON `local_agent_evidence` (`root_run_id`, `task_id`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_local_agent_evidence_root_run_id_operation_id` ON `local_agent_evidence` (`root_run_id`, `operation_id`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_local_agent_evidence_expires_at` ON `local_agent_evidence` (`expires_at`)")

                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `local_agent_budget_records` (" +
                        "`root_run_id` TEXT NOT NULL, `request_id` TEXT NOT NULL, `model_name` TEXT, " +
                        "`estimated_tokens` INTEGER NOT NULL, `estimated_cost_usd` REAL, `actual_tokens` INTEGER, " +
                        "`actual_cost_usd` REAL, `actual_model` TEXT, `dispatched` INTEGER NOT NULL, `settled` INTEGER NOT NULL, " +
                        "`cancelled` INTEGER NOT NULL, `actual_known` INTEGER NOT NULL, `applied_tokens` INTEGER NOT NULL, " +
                        "`applied_cost_usd` REAL NOT NULL, `elapsed_ms` INTEGER NOT NULL, `pricing_status` TEXT NOT NULL, " +
                        "`created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`root_run_id`, `request_id`), " +
                        "FOREIGN KEY(`root_run_id`) REFERENCES `local_agent_root_runs`(`root_run_id`) ON UPDATE NO ACTION ON DELETE CASCADE )"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_local_agent_budget_records_root_run_id` ON `local_agent_budget_records` (`root_run_id`)")

                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `local_agent_operation_receipts` (" +
                        "`operation_id` TEXT NOT NULL, `root_run_id` TEXT NOT NULL, `session_id` TEXT NOT NULL, " +
                        "`task_id` TEXT, `generation` INTEGER NOT NULL, `target` TEXT NOT NULL, `risk_level` TEXT NOT NULL, " +
                        "`state` TEXT NOT NULL, `result_ref` TEXT, `created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`operation_id`), " +
                        "FOREIGN KEY(`root_run_id`) REFERENCES `local_agent_root_runs`(`root_run_id`) ON UPDATE NO ACTION ON DELETE CASCADE )"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_local_agent_operation_receipts_session_id` ON `local_agent_operation_receipts` (`session_id`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_local_agent_operation_receipts_root_run_id_task_id_state` ON `local_agent_operation_receipts` (`root_run_id`, `task_id`, `state`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_local_agent_operation_receipts_root_run_id_generation` ON `local_agent_operation_receipts` (`root_run_id`, `generation`)")
            }
        }

        /**
         * 70：Agent Harness M3，操作回执补齐工具名、协议调用编号、步骤、规范化意图摘要
         * 与用户决定字段，并增加按意图/调用编号查询的索引。
         */
        val MIGRATION_69_70 = object : Migration(69, 70) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE local_agent_operation_receipts ADD COLUMN tool_name TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE local_agent_operation_receipts ADD COLUMN tool_call_id TEXT")
                db.execSQL("ALTER TABLE local_agent_operation_receipts ADD COLUMN step_index INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE local_agent_operation_receipts ADD COLUMN intent_digest TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE local_agent_operation_receipts ADD COLUMN user_decision TEXT")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_local_agent_operation_receipts_root_run_id_intent_digest_state` ON `local_agent_operation_receipts` (`root_run_id`, `intent_digest`, `state`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_local_agent_operation_receipts_root_run_id_tool_call_id` ON `local_agent_operation_receipts` (`root_run_id`, `tool_call_id`)")
            }
        }

        /**
         * 71：Agent Harness M4，根任务保存验收契约与自动修复次数。
         * 旧根任务没有契约时保持 NULL / 0，继续按原有路径恢复，不凭空补验收要求。
         */
        val MIGRATION_70_71 = object : Migration(70, 71) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE local_agent_root_runs ADD COLUMN contract_json TEXT")
                db.execSQL("ALTER TABLE local_agent_root_runs ADD COLUMN repair_attempts INTEGER NOT NULL DEFAULT 0")
            }
        }

        /**
         * 72：Agent Harness M6，子任务依赖、写入范围、验收与结构化结果。
         * 旧任务缺少新元数据时按“未声明依赖、未知写范围串行、未验收”恢复，
         * 不自动获得并行写权限或更高权限范围。
         */
        val MIGRATION_71_72 = object : Migration(71, 72) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE local_subagent_tasks ADD COLUMN depends_on_json TEXT NOT NULL DEFAULT '[]'")
                db.execSQL("ALTER TABLE local_subagent_tasks ADD COLUMN write_targets_json TEXT NOT NULL DEFAULT '[]'")
                db.execSQL("ALTER TABLE local_subagent_tasks ADD COLUMN expected_artifacts_json TEXT NOT NULL DEFAULT '[]'")
                db.execSQL("ALTER TABLE local_subagent_tasks ADD COLUMN read_only INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE local_subagent_tasks ADD COLUMN resource_versions_json TEXT NOT NULL DEFAULT '{}'")
                db.execSQL("ALTER TABLE local_subagent_tasks ADD COLUMN contract_json TEXT")
                db.execSQL("ALTER TABLE local_subagent_tasks ADD COLUMN repair_attempts INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE local_subagent_tasks ADD COLUMN auto_retry_count INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE local_subagent_tasks ADD COLUMN waiting_on_json TEXT NOT NULL DEFAULT '[]'")
                db.execSQL("ALTER TABLE local_subagent_tasks ADD COLUMN verdict_status TEXT NOT NULL DEFAULT 'not_evaluated'")
                db.execSQL("ALTER TABLE local_subagent_tasks ADD COLUMN unmet_conditions_json TEXT NOT NULL DEFAULT '[]'")
                db.execSQL("ALTER TABLE local_subagent_tasks ADD COLUMN evidence_refs_json TEXT NOT NULL DEFAULT '[]'")
                db.execSQL("ALTER TABLE local_subagent_tasks ADD COLUMN changed_resources_json TEXT NOT NULL DEFAULT '[]'")
                db.execSQL("ALTER TABLE local_subagent_tasks ADD COLUMN remaining_issues_json TEXT NOT NULL DEFAULT '[]'")
                db.execSQL("ALTER TABLE local_subagent_tasks ADD COLUMN needs_review INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE local_subagent_tasks ADD COLUMN partial INTEGER NOT NULL DEFAULT 0")
            }
        }

        /**
         * Direct upgrades to memory v2 must not run the historical 60→61 pruning.
         * Keep that released migration for its original destination, but preserve all
         * records here and classify history only after the v2 columns have been added.
         */
        val MIGRATION_60_64 = object : Migration(60, 64) {
            override fun migrate(db: SupportSQLiteDatabase) {
                CompanionExamplesSchema.create(db)
                MIGRATION_61_62.migrate(db)
                MIGRATION_62_63.migrate(db)
                MIGRATION_63_64.migrate(db)
            }
        }
        val MIGRATION_72_73 = object : Migration(72, 73) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE local_sessions ADD COLUMN scene_settings TEXT")
                db.execSQL("ALTER TABLE local_messages ADD COLUMN scene_frames TEXT")
            }
        }
        val MIGRATION_73_74 = object : Migration(73, 74) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE local_message_variants ADD COLUMN state_bundle_json TEXT")
            }
        }

        val MIGRATION_74_75 = object : Migration(74, 75) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(CREATE_CHARACTER_LIFE)
                db.execSQL(MIGRATE_CHARACTER_LIFE)
            }
        }

        val MIGRATION_75_76 = object : Migration(75, 76) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE local_sessions ADD COLUMN persona_macros TEXT")
            }
        }

        internal val ALL_MIGRATIONS: Array<Migration> = arrayOf(
            MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5,
            MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9,
            MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12, MIGRATION_12_13,
            MIGRATION_13_14, MIGRATION_14_15, MIGRATION_15_16, MIGRATION_16_17,
            MIGRATION_17_18, MIGRATION_18_19, MIGRATION_19_20, MIGRATION_20_21,
            MIGRATION_21_22, MIGRATION_22_23, MIGRATION_23_24, MIGRATION_24_25,
            MIGRATION_25_26, MIGRATION_26_27, MIGRATION_27_28, MIGRATION_28_29,
            MIGRATION_29_30, MIGRATION_30_31, MIGRATION_31_32, MIGRATION_32_33,
            MIGRATION_33_34, MIGRATION_34_35, MIGRATION_35_36, MIGRATION_36_37,
            MIGRATION_37_38, MIGRATION_38_39, MIGRATION_39_40, MIGRATION_40_41,
            MIGRATION_41_42, MIGRATION_42_43, MIGRATION_43_44, MIGRATION_44_45,
            MIGRATION_45_46, MIGRATION_46_47, MIGRATION_47_48, MIGRATION_48_49,
            MIGRATION_49_50, MIGRATION_50_51, MIGRATION_51_52, MIGRATION_52_53, MIGRATION_53_54, MIGRATION_54_55, MIGRATION_55_56, MIGRATION_56_57, MIGRATION_57_58, MIGRATION_58_59, MIGRATION_59_60, MIGRATION_60_61, MIGRATION_61_62, MIGRATION_62_63, MIGRATION_63_64, MIGRATION_64_65, MIGRATION_65_66, MIGRATION_66_67, MIGRATION_67_68, MIGRATION_68_69, MIGRATION_69_70, MIGRATION_70_71, MIGRATION_71_72, MIGRATION_72_73, MIGRATION_73_74, MIGRATION_74_75, MIGRATION_75_76, MIGRATION_60_64
        )

        fun get(context: Context): NekobotDatabase =
            get(context, com.nekobot.app.data.local.PrefsManager.DEFAULT_DB_NAME)

        /** 按指定 profile 名获取数据库实例。同名 db 复用缓存。 */
        fun get(context: Context, profileName: String): NekobotDatabase = synchronized(this) {
            val dbName = if (profileName.endsWith(".db")) profileName else "$profileName.db"
            INSTANCES[dbName]?.let { return@synchronized it }
            Room.databaseBuilder(
                context.applicationContext,
                NekobotDatabase::class.java,
                dbName
            )
                .addMigrations(*ALL_MIGRATIONS)
                .addCallback(object : RoomDatabase.Callback() {
                    override fun onOpen(db: SupportSQLiteDatabase) {
                        installExperienceInvalidationTriggers(db)
                        CompanionSchema.installTriggers(db)
                        FusedCompanionSchema.installTriggers(db)
                        CompanionMemoryV2Schema.installTriggers(db)
                        val legacy = com.nekobot.app.data.local.PrefsManager.readLegacyCharacterThinking(context)
                        db.execSQL("UPDATE local_sessions SET companion_speaking_prompt = COALESCE(companion_speaking_prompt, ''), companion_thinking_prompt = COALESCE(companion_thinking_prompt, ?), companion_thinking_enabled = COALESCE(companion_thinking_enabled, ?) WHERE companion_mode = 1 AND (companion_speaking_prompt IS NULL OR companion_thinking_prompt IS NULL OR companion_thinking_enabled IS NULL)",
                            arrayOf(legacy.customPrompt, if (legacy.enabled) 1 else 0))
                    }
                })
                .build()
                .also {
                    it.dbName = dbName
                    INSTANCES[dbName] = it
                }
        }

        /** 切换激活的数据库：关闭并移除当前实例缓存，下次 get() 时按新名重建。 */
        fun switchProfile(context: Context, profileName: String) = synchronized(this) {
            val newName = if (profileName.endsWith(".db")) profileName else "$profileName.db"
            // 关闭并移除所有已缓存的实例（避免持有旧 db 连接）
            INSTANCES.values.forEach {
                runCatching { it.close() }
                    .onFailure { e -> LocalLogger.e(TAG, R.string.log_db_profile_close_failed, e.message) }
            }
            INSTANCES.clear()
            // 预热新 profile
            get(context, profileName)
        }

        /** 关闭并清理指定 profile（用于删除 db 文件前）。 */
        fun closeProfile(profileName: String) = synchronized(this) {
            val dbName = if (profileName.endsWith(".db")) profileName else "$profileName.db"
            INSTANCES.remove(dbName)?.run {
                runCatching { close() }
                    .onFailure { e -> LocalLogger.e(TAG, R.string.log_db_profile_close_failed, e.message) }
            }
        }

        /** 删除指定 profile 的 db 文件（需先关闭连接）。 */
        fun deleteProfileFile(context: Context, profileName: String): Boolean = synchronized(this) {
            if (profileName == com.nekobot.app.data.local.PrefsManager.DEFAULT_DB_NAME) return@synchronized false
            closeProfile(profileName)
            val dbName = if (profileName.endsWith(".db")) profileName else "$profileName.db"
            val benchmark = com.nekobot.app.data.local.BenchmarkStore.path(context.noBackupFilesDir, dbName)
            val files = listOf(
                context.getDatabasePath(dbName),
                context.getDatabasePath("$dbName-journal"),
                context.getDatabasePath("$dbName-wal"),
                benchmark,
                com.nekobot.app.data.local.BenchmarkStore.drawPath(benchmark),
                context.getDatabasePath("$dbName-shm")
            )
            files.forEach { file ->
                runCatching { if (file.exists()) file.delete() }
                    .onFailure { e ->
                        LocalLogger.e(TAG, R.string.log_db_profile_delete_failed, file.absolutePath, e.message)
                    }
            }
            true
        }
    }
}
