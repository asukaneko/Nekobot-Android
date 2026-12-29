package com.nekobot.app.data.local

import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.nekobot.app.data.local.db.LocalCharacterMemoryEntity

/** 某一轮候选生成期间对单条角色记忆造成的变更（before 为空表示新建，after 为空表示删除）。 */
data class VariantMemoryChange(
    val id: String,
    val before: LocalCharacterMemoryEntity? = null,
    val after: LocalCharacterMemoryEntity? = null
)

/**
 * 单条候选回复对应的状态快照包。
 *
 * 记录生成前后的角色情绪/精力状态与六维关系（后值在 afterTurn 与 review 增量之后读取），
 * 以及本轮创建的剧情节点、模型用量与记忆变更。切换候选时按此回放，重抽时先回到 pre 状态，
 * 避免不同候选的状态增量相互叠加。显式 Map 编解码，避免混淆影响持久化字段名。
 */
data class VariantStateBundle(
    val version: Int = 1,
    val preCharacterStateJson: String? = null,
    val preRelationshipStateJson: String? = null,
    val postCharacterStateJson: String? = null,
    val postRelationshipStateJson: String? = null,
    val plotNodeId: String? = null,
    val modelUsageJson: String? = null,
    val memoryChanges: List<VariantMemoryChange> = emptyList()
) {
    fun toJson(): String {
        val root = JsonObject()
        root.addProperty("v", version)
        preCharacterStateJson?.let { root.addProperty("pre_state", it) }
        preRelationshipStateJson?.let { root.addProperty("pre_rel", it) }
        postCharacterStateJson?.let { root.addProperty("post_state", it) }
        postRelationshipStateJson?.let { root.addProperty("post_rel", it) }
        plotNodeId?.let { root.addProperty("plot_node", it) }
        modelUsageJson?.let { root.addProperty("model_usage", it) }
        if (memoryChanges.isNotEmpty()) {
            val arr = JsonArray()
            memoryChanges.forEach { change ->
                arr.add(JsonObject().apply {
                    addProperty("id", change.id)
                    change.before?.let { b -> add("before", gson.toJsonTree(VariantMemoryRowCodec.encode(b))) }
                    change.after?.let { a -> add("after", gson.toJsonTree(VariantMemoryRowCodec.encode(a))) }
                })
            }
            root.add("mem_delta", arr)
        }
        return root.toString()
    }

    companion object {
        private val gson = Gson()

        fun fromJsonOrNull(raw: String?): VariantStateBundle? {
            if (raw.isNullOrBlank()) return null
            return runCatching {
                val root = JsonParser.parseString(raw).asJsonObject
                fun str(key: String): String? = root.get(key)
                    ?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }
                    ?.asString
                val changes = root.get("mem_delta")
                    ?.takeIf { it.isJsonArray }?.asJsonArray
                    ?.mapNotNull { el ->
                        runCatching {
                            val obj = el.asJsonObject
                            val id = obj.get("id").asString
                            val before = obj.get("before")
                                ?.takeIf { it.isJsonObject }?.let { decodeRow(it.asJsonObject) }
                            val after = obj.get("after")
                                ?.takeIf { it.isJsonObject }?.let { decodeRow(it.asJsonObject) }
                            VariantMemoryChange(id, before, after)
                        }.getOrNull()
                    }.orEmpty()
                VariantStateBundle(
                    version = root.get("v")?.takeIf { it.isJsonPrimitive }?.asInt ?: 1,
                    preCharacterStateJson = str("pre_state"),
                    preRelationshipStateJson = str("pre_rel"),
                    postCharacterStateJson = str("post_state"),
                    postRelationshipStateJson = str("post_rel"),
                    plotNodeId = str("plot_node"),
                    modelUsageJson = str("model_usage"),
                    memoryChanges = changes
                )
            }.getOrNull()
        }

        private fun decodeRow(obj: JsonObject): LocalCharacterMemoryEntity? {
            val map: Map<String, Any?> = gson.fromJson(
                obj,
                object : com.google.gson.reflect.TypeToken<Map<String, Any?>>() {}.type
            )
            return VariantMemoryRowCodec.decode(map)
        }

        /** 计算 pre 到 post 之间发生变化的记忆行（含新增、覆盖与删除），按 id 稳定排序。 */
        fun diffMemories(
            pre: Map<String, LocalCharacterMemoryEntity>,
            post: Map<String, LocalCharacterMemoryEntity>
        ): List<VariantMemoryChange> {
            val ids = (pre.keys + post.keys).toSortedSet()
            return ids.mapNotNull { id ->
                val before = pre[id]
                val after = post[id]
                if (before == after) null else VariantMemoryChange(id, before, after)
            }
        }

        /**
         * 计算切换到 [selectedVariantIndex] 时应写回/删除的记忆行。
         *
         * 选中候选自己触碰过的行取该候选的 after 值；选中候选没碰、但同消息其他候选碰过的行，
         * 回退到最早候选记录的 before 基线（没有基线说明是其他候选新建的行，予以删除）。
         * 未触碰的无关记忆不受影响。纯函数，便于回归测试。
         */
        fun resolveMemorySwitch(
            changesByVariant: List<Pair<Int, List<VariantMemoryChange>>>,
            selectedVariantIndex: Int
        ): Pair<List<LocalCharacterMemoryEntity>, List<String>> {
            val ordered = changesByVariant.sortedBy { it.first }
            val selected = ordered.firstOrNull { it.first == selectedVariantIndex }?.second.orEmpty()
            val selectedById = selected.associateBy { it.id }
            val allIds = ordered.flatMap { (_, list) -> list.map(VariantMemoryChange::id) }.toSortedSet()
            val upserts = LinkedHashMap<String, LocalCharacterMemoryEntity>()
            val deletes = LinkedHashSet<String>()
            for (id in allIds) {
                val own = selectedById[id]
                if (own != null) {
                    val after = own.after
                    if (after != null) upserts[after.id] = after else deletes.add(id)
                } else {
                    val baseline = ordered.asSequence()
                        .mapNotNull { (_, list) -> list.firstOrNull { it.id == id }?.before }
                        .firstOrNull()
                    if (baseline != null) upserts[baseline.id] = baseline else deletes.add(id)
                }
            }
            return upserts.values.toList() to deletes.toList()
        }

        /** 分叉会话时把变更中的记忆 id 映射到新会话，避免切换候选时误写源会话记忆。 */
        fun remapMemoryIds(
            bundle: VariantStateBundle,
            memoryIdMap: Map<String, String>,
            transform: (LocalCharacterMemoryEntity) -> LocalCharacterMemoryEntity = { it }
        ): VariantStateBundle {
            if (bundle.memoryChanges.isEmpty()) return bundle
            fun remapEntity(entity: LocalCharacterMemoryEntity?): LocalCharacterMemoryEntity? {
                entity ?: return null
                val newId = memoryIdMap[entity.id] ?: return entity
                return transform(entity.copy(id = newId))
            }
            return bundle.copy(
                memoryChanges = bundle.memoryChanges.map { change ->
                    change.copy(
                        id = memoryIdMap[change.id] ?: change.id,
                        before = remapEntity(change.before),
                        after = remapEntity(change.after)
                    )
                }
            )
        }
    }
}

/** 将记忆实体显式编解码为无类型 Map，供 JSON 列存储且不受混淆影响。 */
internal object VariantMemoryRowCodec {
    fun encode(entity: LocalCharacterMemoryEntity): Map<String, Any?> = mapOf(
        "id" to entity.id,
        "character_id" to entity.characterId,
        "target_id" to entity.targetId,
        "type" to entity.type,
        "category" to entity.category,
        "title" to entity.title,
        "summary" to entity.summary,
        "content" to entity.content,
        "importance" to entity.importance,
        "emotion_impact" to entity.emotionImpact,
        "source_turn_id" to entity.sourceTurnId,
        "created_at" to entity.createdAt,
        "expires_at" to entity.expiresAt,
        "memory_path" to entity.memoryPath,
        "version" to entity.version,
        "updated_at" to entity.updatedAt,
        "conversation_id" to entity.conversationId,
        "tags_json" to entity.tagsJson,
        "tags_edited" to entity.tagsEdited,
        "source_session_id" to entity.sourceSessionId,
        "source_start_message_id" to entity.sourceStartMessageId,
        "source_end_message_id" to entity.sourceEndMessageId
    )

    fun decode(map: Map<String, Any?>): LocalCharacterMemoryEntity? {
        val id = map["id"] as? String ?: return null
        val createdAt = map["created_at"] as? String ?: return null
        return LocalCharacterMemoryEntity(
            id = id,
            characterId = map["character_id"] as? String ?: "",
            targetId = map["target_id"] as? String ?: "",
            type = map["type"] as? String ?: "long",
            category = map["category"] as? String ?: "",
            title = map["title"] as? String ?: "",
            summary = map["summary"] as? String ?: "",
            content = map["content"] as? String ?: "",
            importance = (map["importance"] as? Number)?.toInt() ?: 0,
            emotionImpact = map["emotion_impact"] as? String,
            sourceTurnId = map["source_turn_id"] as? String,
            createdAt = createdAt,
            expiresAt = map["expires_at"] as? String,
            memoryPath = map["memory_path"] as? String,
            version = (map["version"] as? Number)?.toInt() ?: 1,
            updatedAt = map["updated_at"] as? String,
            conversationId = map["conversation_id"] as? String,
            tagsJson = map["tags_json"] as? String,
            tagsEdited = map["tags_edited"] as? Boolean ?: false,
            sourceSessionId = map["source_session_id"] as? String,
            sourceStartMessageId = map["source_start_message_id"] as? String,
            sourceEndMessageId = map["source_end_message_id"] as? String
        )
    }
}
