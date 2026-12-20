package app.lianxu.independent

import android.database.sqlite.SQLiteDatabase
import org.json.JSONObject

/** 查完后是独立的一条助手消息。绝不改写提问那一轮的布局或语音。 */
internal data class ResearchOutput(
    val body: String,
    val parts: List<ReplyPart>? = null,
    val sticker: StickerEntry? = null,
    val target: VoiceTarget? = null,
) {
    fun staged(): String? = parts?.let { ordered ->
        JSONObject().apply {
            put("layout", OrderedChatReply.encode(ordered))
            sticker?.let { put("asset", it.hash); put("entry", it.id); put("version", it.version) }
            if (target != null && ordered.any { it.voice }) put("voice", stableDigest(target.toString()))
            val voices = ordered.filter { it.voice }
            if (voices.any { it.voiceTone != null }) put("voice_tones", org.json.JSONArray(voices.map { it.voiceTone ?: JSONObject.NULL }))
            if (voices.any { it.voiceGuidance != null }) put("voice_guidances", org.json.JSONArray(voices.map { it.voiceGuidance ?: JSONObject.NULL }))
        }.toString()
    }
}

internal object ResearchDelivery {
    const val PREFIX = "research-layout:"
    const val MAX_CHARS = 16_000
    fun answerLimit(request: TextChatRequest) = (request.outputLimit * 2).coerceIn(2_400, MAX_CHARS)

    data class Offer(val request: TextChatRequest, val stickers: StickerCandidates?, val voice: VoiceTarget?)

    /** 先保证原文、上下文和回复预算，余量不足时不塞目录。只提供表达工具。 */
    fun offer(request: TextChatRequest, config: ModelConfig, candidates: StickerCandidates?, voice: VoiceTarget?,
              director: VoiceDirectorConfig = VoiceDirectorConfig()): Offer {
        if (candidates == null && voice == null) return Offer(request, null, null)
        val left = config.contextTokens.toLong() - request.outputLimit - 512 -
            request.messages.sumOf { ConservativeTokens.tokens(it.content).toLong() + 10 }
        fun fits(tools: List<Map<String, Any>>, guide: String) =
            ConservativeTokens.tokens(org.json.JSONArray(tools).toString()) + ConservativeTokens.tokens(guide) < left
        val voiceTools = listOfNotNull(OrderedChatReply.definition(director).takeIf { voice != null })
        val tools = voiceTools + listOfNotNull(SendSticker.definition(voice != null, director).takeIf { candidates != null })
        if (candidates != null && fits(tools, candidates.guide)) {
            val first = request.messages.firstOrNull()
            if (first?.role == "system") {
                val head = first.copy(content = first.content + candidates.guide)
                return Offer(request.copy(messages = listOf(head) + request.messages.drop(1), tools = tools), candidates, voice)
            }
        }
        if (voice != null && fits(voiceTools, "")) return Offer(request.copy(tools = voiceTools), null, voice)
        return Offer(request, null, null)
    }

    fun compose(offer: Offer, result: TextChatResult.Success): ResearchOutput? {
        val call = SendSticker.presentation(result.toolCalls, offer.stickers != null, offer.voice != null)
        var picked: StickerEntry? = null
        val parts = when {
            call?.name == SendSticker.NAME && offer.stickers != null ->
                SendSticker.parse(call.arguments, offer.stickers, allowVoice = offer.voice != null, keepContentIfMissing = true) {
                    picked = it
                    StickerSnapshot(it.hash, it.label, it.origin)
                }?.parts
            call?.name == OrderedChatReply.TOOL_NAME && offer.voice != null -> OrderedChatReply.parse(call.arguments)?.parts
            else -> null
        }
        val text = ResearchReply.chatText(result.text).trim()
        val limit = answerLimit(offer.request)
        if (parts == null) return text.takeIf { it.isNotBlank() && it.length <= limit }?.let { ResearchOutput(it) }
        // 工具的文字段可能含多个气泡，语音段则已折行。只在对应格式下全文相同才去重。
        val clean = parts.map { part ->
            if (part.sticker) part else part.copy(text = ResearchReply.chatText(part.text))
        }
        val written = clean.filterNot { it.sticker || it.voice }
            .flatMap { ChatBubbleSegments.split(it.text) }.map { it.trim() }.toSet()
        val spoken = clean.filter { it.voice }.map { it.text.trim() }.toSet()
        val prefix = if (OrderedChatReply.foldSpoken(text) in spoken) emptyList() else
            ChatBubbleSegments.split(text).filterNot {
                it.trim() in written || OrderedChatReply.foldSpoken(it.trim()) in spoken
            }
        val ordered = prefix.map { ReplyPart(it, false) } + clean
        val body = OrderedChatReply.body(ordered)
        if (body.isBlank() || body.length > limit) return null
        return ResearchOutput(body, ordered, picked, offer.voice)
    }

    fun write(db: SQLiteDatabase, id: String, raw: String?) {
        if (raw == null) db.delete("preferences", "key=?", arrayOf(PREFIX + id))
        else db.execSQL("INSERT OR REPLACE INTO preferences(key,value) VALUES(?,?)", arrayOf(PREFIX + id, raw))
    }

    fun metadata(db: SQLiteDatabase, id: String): JSONObject? =
        db.rawQuery("SELECT value FROM preferences WHERE key=?", arrayOf(PREFIX + id)).use {
            if (it.moveToFirst()) JSONObject(it.getString(0)) else null
        }

    /** 在写入消息的同一事务核对图源。收藏已变就退回原话，不换图。 */
    fun attach(db: SQLiteDatabase, store: Store, task: ResearchTask, message: Long) {
        val meta = task.media ?: return
        val parts = OrderedChatReply.decode(task.answer, task.layout) ?: return write(db, task.id, null)
        val index = parts.indexOfFirst { it.sticker }
        if (index < 0) return
        val hash = meta.optString("asset")
        val item = db.rawQuery("SELECT label,origin FROM sticker_library WHERE id=? AND hash=? AND version=?",
            arrayOf(meta.optString("entry"), hash, meta.optLong("version").toString())).use {
            if (it.moveToFirst()) StickerSnapshot(hash, it.getString(0), it.getString(1)) else null
        }
        if (item == null || item.label.isBlank() || !Stickers.file(store, hash).isFile) {
            write(db, task.id, meta.put("layout", OrderedChatReply.encode(parts.filterNot { it.sticker })).toString())
        } else Stickers.attachAssistant(db, task.role, message, index, item)
    }

    suspend fun publishVoice(store: Store, task: ResearchTask) {
        val turn = task.forPlayback() ?: return
        val stamp = task.media?.optString("voice")?.takeIf { it.isNotBlank() } ?: return
        val parts = OrderedChatReply.decode(task.answer, task.layout) ?: return
        val app = store.applicationContext
        val account = BreezeVoiceAccount(app)
        val target = account.target(task.role)?.takeIf { stableDigest(it.toString()) == stamp }
        if(target==null){
            parts.forEachIndexed { index, part ->
                if(part.voice)VoiceFallback.downgradeResearch(store,task.id,task.attempt,part.text,OrderedChatReply.audioKey(turn,task.answer,index,part))
            }
            return
        }
        val last = parts.indexOfLast { it.voice }
        val ids = parts.mapIndexedNotNull { index, part ->
            if (part.voice) OrderedChatReply.audioKey(turn, task.answer, index, part) else null
        }
        fun JsonArrayValues(array: org.json.JSONArray?): List<Any?> = array?.let { list ->
            List(list.length()) { index -> list.opt(index).takeUnless { it == JSONObject.NULL } }
        }.orEmpty()
        val tones = JsonArrayValues(task.media?.optJSONArray("voice_tones")).map { sanitizeVoiceToneModifier(it) }
        val guidances = JsonArrayValues(task.media?.optJSONArray("voice_guidances")).map { sanitizeVoiceGuidanceModifier(it) }
        ChatVoiceDelivery.registerPending(app, task.role, ids)
        var voiceIndex = -1
        parts.forEachIndexed { index, part ->
            if (!part.voice) return@forEachIndexed
            voiceIndex++
            val aiTone = tones.getOrNull(voiceIndex)
            val aiGuidance = guidances.getOrNull(voiceIndex)
            val key = OrderedChatReply.audioKey(turn, task.answer, index, part)
            val database=store.databaseName
            ChatVoiceDelivery.submit(app, task.role, key, valid = {
                account.target(task.role) == target && store.readableDatabase.rawQuery(
                    """SELECT 1 FROM research_tasks r JOIN messages m ON m.id=r.message_id
                    WHERE r.id=? AND m.id=? AND m.friend_id=? AND m.body=? AND r.state='done'
                    AND NOT EXISTS(SELECT 1 FROM message_state WHERE message_id IN(m.id,r.source_id) AND deleted=1)""",
                    arrayOf(task.id, task.message.toString(), task.role, task.answer)
                ).use { it.moveToFirst() }
            }, trace = VoiceTrace(turn.id, turn.attempt, target.provider, index), onFallback = {
                Store(app,database).use { fallback ->
                    VoiceFallback.downgradeResearch(fallback,task.id,task.attempt,part.text,key)
                }
            }) {
                val direction = resolveVoiceDirection(account.voiceDirector(task.role), aiTone, aiGuidance)
                account.synthesize(task.role, RequestedVoiceReply(part.text, target, direction.instructions, direction.guidanceScale), moreVoiceParts = index < last)
            }
        }
    }
}

/** 只借用气泡的播放键，不创建额外的用户轮次。 */
internal fun ResearchTask.forPlayback(): ChatTurn? {
    if (message <= 0 || state != "done" || layout == null) return null
    return ChatTurn("research-$id", role, source, message, TurnState.COMPLETED, attempt, "", null, replyLayout = layout)
}
