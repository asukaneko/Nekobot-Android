package app.lianxu.independent

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.google.gson.Gson
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject

/**
 * 只给用户自己看的角色名片：身份一句话、印象标签、名片简介。
 * 100% 不作为提示词发给 AI，只在角色资料页与首页列表展示；
 * 用户亲手写的角色设定原文不受任何影响。
 */
internal data class RoleCard(val identity: String = "", val tags: List<String> = emptyList(), val summary: String = "") {
    val isEmpty: Boolean get() = identity.isBlank() && tags.isEmpty() && summary.isBlank()

    fun normalized(): RoleCard {
        val flat = { s: String -> s.replace(Regex("[\\r\\n]+"), " ").trim() }
        val cleanTags = tags.map { flat(it) }.filter { it.isNotEmpty() }
            .map { it.safeTake(TAG_CHARS) }.distinct().take(MAX_TAGS)
        return RoleCard(flat(identity).safeTake(IDENTITY_CHARS), cleanTags, summary.trim().safeTake(SUMMARY_CHARS))
    }

    companion object {
        const val IDENTITY_CHARS = 60
        const val TAG_CHARS = 12
        const val MAX_TAGS = 5
        const val SUMMARY_CHARS = 500
    }
}

private fun String.safeTake(n: Int) = take(n).dropLastWhile { it.isHighSurrogate() }

internal object RoleCardStore {
    const val PREFIX = "role-card:"
    fun key(friendId: String) = "$PREFIX$friendId"

    fun decode(raw: String): RoleCard {
        if (raw.isBlank()) return RoleCard()
        return runCatching {
            val j = JSONObject(raw)
            if (j.has("identity") && j.get("identity") !is String) return RoleCard()
            val tagsRaw = if (!j.has("tags")) JSONArray()
            else j.get("tags").let { if (it !is JSONArray) return RoleCard() else it }
            val tags = (0 until tagsRaw.length()).map {
                tagsRaw.get(it).let { item -> if (item !is String) return RoleCard() else item }
            }
            if (j.has("summary") && j.get("summary") !is String) return RoleCard()
            RoleCard(j.optString("identity"), tags, j.optString("summary"))
        }.getOrElse { RoleCard() }
    }

    fun encode(card: RoleCard): String = JSONObject()
        .put("identity", card.identity).put("tags", JSONArray(card.tags)).put("summary", card.summary).toString()

    /**
     * 老角色提示词保护：首次保存名片时把旧 bio 与独立自写要求按原展示顺序完整迁入
     * characterDefinition（原样保留 {{user}}/{{char}} 等宏）；已有定义不再追加。
     * 合并超过 8000 字上限时返回原样，由调用方放弃迁移并保留旧字段。
     */
    fun adoptLegacyBio(bio: String, prompts: RolePrompts, legacyPrompt: String = ""): RolePrompts {
        if (prompts.characterDefinition.isNotBlank()) return prompts
        val parts = buildList {
            if (bio.isNotBlank()) add(bio)
            if (legacyPrompt.isNotBlank()) add("[角色自写要求]\n$legacyPrompt")
        }
        if (parts.isEmpty()) return prompts
        val combined = parts.joinToString("\n")
        return if (combined.length <= 8000) prompts.copy(characterDefinition = combined) else prompts
    }

    fun validateBackup(raw: String) {
        try {
            val j = JSONObject(raw)
        require(j.keys().asSequence().toSet() == setOf("identity", "tags", "summary")) { "角色名片字段非法" }
        require(j.get("identity") is String && j.getString("identity").length <= RoleCard.IDENTITY_CHARS) { "角色名片身份过长" }
        val tags = j.get("tags")
        require(tags is JSONArray && tags.length() <= RoleCard.MAX_TAGS) { "角色名片标签过多" }
        repeat(tags.length()) {
            require(tags.get(it) is String && tags.getString(it).length <= RoleCard.TAG_CHARS) { "角色名片标签过长" }
        }
        require(j.get("summary") is String && j.getString("summary").length <= RoleCard.SUMMARY_CHARS) { "角色名片简介过长" }
        } catch (e: IllegalArgumentException) {
            throw e
        } catch (e: Exception) {
            throw IllegalArgumentException("角色名片备份格式非法", e)
        }
    }
}

/** 一键总结的输入：只含用户手写的角色资料字段，绝不含聊天记录、记忆或任何密钥。 */
internal data class RoleCardSource(
    val name: String,
    val definition: String,
    val expression: String,
    val relationship: String,
    val extra: String,
)

internal class RoleCardFailure(message: String) : Exception(message)

internal object RoleCardProtocol {
    fun request(source: RoleCardSource, config: ModelConfig): TextChatRequest {
        require(source.name.isNotBlank() && source.definition.isNotBlank()) { "角色名片需要名字与角色设定" }
        val request = TextChatRequest(
            listOf(
                WireMessage(
                    "system",
                    """
                    你是角色档案整理员，只依据用户已经填写的角色资料，把它提炼成一张简洁自然的中文「角色名片」，方便用户自己在资料页浏览。
                    名片里写：identity（一行简短的身份定位，例如年龄、关系或小名，最多 40 字；原文没提就留空）、tags（3～5 个 2～8 字的印象短词，忠实提炼原文特点）、summary（2～4 句自然顺口的日常中文简介，40～220 字，概括性格、特征与相处氛围）。
                    只写原文里有的内容，没写的细节就留白。严格返回 1 个 JSON 对象，只含 identity、tags、summary 三个键。
                    """.trimIndent(),
                ),
                WireMessage(
                    "user",
                    Gson().toJson(
                        mapOf(
                            "name" to source.name,
                            "definition" to source.definition,
                            "expression" to source.expression,
                            "relationship" to source.relationship,
                            "extra" to source.extra,
                        ),
                    ),
                ),
            ),
            outputLimit = config.outputTokens.coerceAtMost(8192),
            timeoutMillis = 120_000,
            jsonObject = true,
        )
        if (request.messages.sumOf { ConservativeTokens.tokens(it.content) + 16 } + request.outputLimit > config.contextTokens)
            throw RoleCardFailure("当前全局模型容量不足，可调整配置或直接手写名片；还没有发送角色资料。")
        return request
    }

    fun parse(raw: String): RoleCard {
        require(raw.length <= 200_000)
        try {
            var text = raw.trim()
            if (text.startsWith("```")) {
                text = text.substringAfter('\n').trim()
                require(text.endsWith("```"))
                text = text.dropLast(3).trim()
            }
            val j = JSONObject(text)
            require(j.keys().asSequence().all { it in setOf("identity", "tags", "summary") })
            val identityRaw = if (j.has("identity")) j.get("identity") else null
            val identity = if (identityRaw == null || identityRaw == JSONObject.NULL) "" else identityRaw as? String
                ?: throw IllegalArgumentException("identity 非字符串")
            val tagsRawValue = if (j.has("tags")) j.get("tags") else null
            val tagsRaw = if (tagsRawValue == null || tagsRawValue == JSONObject.NULL) JSONArray()
            else tagsRawValue as? JSONArray ?: throw IllegalArgumentException("tags 非数组")
            val summary = j.get("summary") as? String ?: throw IllegalArgumentException("summary 非字符串")
            val tags = (0 until tagsRaw.length()).map {
                tagsRaw.get(it) as? String ?: throw IllegalArgumentException("标签非字符串")
            }
            val card = RoleCard(identity, tags, summary).normalized()
            require(card.summary.isNotBlank()) { "总结缺少名片简介" }
            (listOf(card.identity, card.summary) + card.tags).forEach { field ->
                require(field.none { it.code < 32 && it != '\n' && it != '\t' }) { "总结含非法控制字符" }
                require(field.withIndex().all { (p, c) -> !c.isHighSurrogate() || p + 1 < field.length && field[p + 1].isLowSurrogate() }) { "总结含非法代理对" }
                require(field.withIndex().all { (p, c) -> !c.isLowSurrogate() || p > 0 && field[p - 1].isHighSurrogate() }) { "总结含非法代理对" }
            }
            return card
        } catch (e: Exception) {
            throw IllegalArgumentException("Invalid role card result", e)
        }
    }
}

internal data class RoleCardResult(val version: Long, val card: RoleCard, val modelStamp: String)

/** 按需一键总结：只用全局聊天模型调一次，结果只填进编辑草稿，由用户看完再点保存。 */
internal class RoleCardSummarizer(
    private val scope: CoroutineScope,
    private val client: TextChatClient,
    private val credential: suspend () -> ModelCredential?,
    private val current: (String) -> Boolean,
) {
    var running by mutableStateOf(false); private set
    var message by mutableStateOf(""); private set
    var result by mutableStateOf<RoleCardResult?>(null); private set
    private var version = 0L
    private var job: Job? = null

    fun cancel() {
        val wasRunning = running
        version++; job?.cancel(); job = null; running = false; result = null
        message = if (wasRunning) "已取消总结，草稿原样保留。" else ""
    }

    fun applied() {
        result = null
    }

    fun start(source: RoleCardSource) {
        if (running) return
        val ticket = ++version
        running = true; result = null; message = ""
        job = scope.launch {
            try {
                val model = credential() ?: throw RoleCardFailure("尚未配置全局聊天模型，可去配置，或直接手写名片。")
                currentCoroutineContext().ensureActive(); if (ticket != version) return@launch
                if (!readCurrent(ticket) { current(model.stamp) })
                    throw RoleCardFailure("全局聊天模型已变化，请重新点击一键总结；草稿已保留。")
                val request = RoleCardProtocol.request(source, model.config)
                val response = withTimeout(120_000) { withContext(Dispatchers.IO) { client.complete(model.config, model.key, request) } }
                currentCoroutineContext().ensureActive()
                if (ticket != version) return@launch
                if (!readCurrent(ticket) { withContext(Dispatchers.IO) { current(model.stamp) } })
                    throw RoleCardFailure("全局聊天模型已变化，请重新点击一键总结；草稿已保留。")
                val card = when (response) {
                    is TextChatResult.Failure -> throw RoleCardFailure("总结未完成：${response.reason.display}。草稿已保留，可重试或手写。")
                    is TextChatResult.Success -> {
                        if (response.toolCalls.isNotEmpty()) throw RoleCardFailure("总结结果格式不符合要求，草稿已保留。")
                        try {
                            RoleCardProtocol.parse(response.text)
                        } catch (_: IllegalArgumentException) {
                            throw RoleCardFailure("总结结果内容不完整，草稿已保留，可重试或手写。")
                        }
                    }
                }
                if (card.identity.contains(model.key) || card.summary.contains(model.key) || card.tags.any { it.contains(model.key) })
                    throw RoleCardFailure("总结结果含不应展示的配置内容，未采用；草稿已保留。")
                if (ticket == version) {
                    result = RoleCardResult(ticket, card, model.stamp)
                    message = "已按设定填入草稿，可预览微调后保存。"
                }
            } catch (_: TimeoutCancellationException) {
                if (ticket == version) message = "总结超时，草稿已保留，可重试或手写。"
            } catch (e: CancellationException) {
                throw e
            } catch (e: RoleCardFailure) {
                if (ticket == version) message = e.message.orEmpty()
            } catch (_: Exception) {
                if (ticket == version) message = "总结未完成，草稿已保留，可重试或手写。"
            } finally {
                if (ticket == version) running = false
            }
        }
    }

    private suspend fun readCurrent(ticket: Long, block: suspend () -> Boolean): Boolean = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        if (ticket == version) message = "全局配置读取未完成，可重新配置或直接手写名片。"
        throw RoleCardFailure("全局配置读取未完成，可重新配置或直接手写名片。")
    }
}
