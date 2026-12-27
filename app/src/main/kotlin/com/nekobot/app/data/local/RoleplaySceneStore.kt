package com.nekobot.app.data.local

import androidx.room.withTransaction
import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.nekobot.app.data.local.db.NekobotDatabase
import com.nekobot.app.data.local.db.SceneRow
import com.nekobot.app.data.model.RoleplayScene
import com.nekobot.app.data.model.SceneView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

/** 使用固定 JSON 键，避免混淆或旧备份缺字段影响读写。 */
internal object SceneCodec {
    private val gson = Gson()

    private fun parse(raw: String?): JsonObject = raw?.let {
        runCatching { JsonParser.parseString(it).asJsonObject }.getOrNull()
    } ?: JsonObject()

    private fun JsonObject.strings(key: String) = get(key)?.takeIf { it.isJsonArray }?.asJsonArray
        ?.filter { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.map { it.asString }.orEmpty()

    private fun JsonObject.values(key: String) = get(key)?.takeIf { it.isJsonObject }?.asJsonObject
        ?.entrySet()?.filter { it.value.isJsonPrimitive && it.value.asJsonPrimitive.isString }
        ?.associate { it.key to it.value.asString }

    fun settings(raw: String?): RoleplayScene = with(parse(raw)) {
        RoleplayScene(
            values = values("initial").orEmpty() + values("fixed").orEmpty(),
            locked = strings("locked").toSet(), hidden = strings("hidden").toSet(),
            custom = strings("custom"), enabled = get("enabled")?.toString() != "false"
        ).normalized()
    }

    fun encode(scene: RoleplayScene, previous: String?, initial: Boolean): String = gson.toJson(mapOf(
        "initial" to (if (initial) scene.values else parse(previous).values("initial").orEmpty()),
        "fixed" to scene.values.filterKeys { it in scene.locked },
        "locked" to scene.locked, "hidden" to scene.hidden, "custom" to scene.custom, "enabled" to scene.enabled
    ))

    fun frame(raw: String?, variant: Int, settings: RoleplayScene): RoleplayScene {
        val fields = parse(raw).values(variant.toString()) ?: return settings
        return settings.copy(values = fields.filterKeys { it !in settings.locked } +
            settings.values.filterKeys { it in settings.locked }).normalized()
    }

    fun put(raw: String?, variant: Int, scene: RoleplayScene): String = parse(raw).apply {
        add(variant.toString(), gson.toJsonTree(scene.values))
    }.toString()

    fun view(row: SceneRow): SceneView {
        val variant = row.variant ?: 0
        return SceneView(row.sessionId, row.messageId, variant, frame(row.frames, variant, settings(row.settings)), row.interval)
    }
}

internal class RoleplaySceneStore(private val db: NekobotDatabase) {
    private val dao get() = db.sessionDao()

    fun observe(id: String) = dao.observeScene(id).distinctUntilChanged()
        .map { it?.let(SceneCodec::view) }.flowOn(Dispatchers.Default)

    suspend fun beforeTurn(id: String, beforeId: String?): RoleplayScene? =
        dao.scene(id, beforeId)?.let(SceneCodec::view)?.scene?.takeIf { it.enabled }

    suspend fun edit(original: SceneView, updated: RoleplayScene): Boolean = db.withTransaction {
        val row = dao.scene(original.sessionId) ?: return@withTransaction false
        if (SceneCodec.view(row) != original) return@withTransaction false
        val scene = updated.normalized()
        dao.setSceneSettings(row.sessionId, SceneCodec.encode(scene, row.settings, row.messageId == null))
        row.messageId?.let { dao.setSceneFrames(it, SceneCodec.put(row.frames, original.variant, scene)) }
        true
    }

    suspend fun history(id: String): List<RoleplayScene> {
        val settings = SceneCodec.settings(dao.scene(id)?.settings).copy(locked = emptySet())
        return dao.sceneHistory(id).map { SceneCodec.frame(it.frames, it.variant, settings) }
            .filter { it.values.isNotEmpty() }.distinctBy { it.values }
    }

    /** 评估可能晚于流式结束。只写入生成时的候选，不能覆盖用户刚编辑的快照。 */
    suspend fun record(id: String, turn: com.nekobot.app.data.local.ai.SceneTurn) = db.withTransaction {
        val messageId = turn.messageId ?: return@withTransaction
        val message = db.messageDao().getById(messageId) ?: return@withTransaction
        if (message.sessionId != id || message.deleted || message.role != "assistant") return@withTransaction
        if (message.sceneFrames != turn.originalFrames) return@withTransaction
        val current = dao.scene(id) ?: return@withTransaction
        if (!SceneCodec.settings(current.settings).enabled) return@withTransaction
        val frames = SceneCodec.put(message.sceneFrames, turn.variant, turn.result)
        dao.setSceneFrames(messageId, frames)
    }
}
