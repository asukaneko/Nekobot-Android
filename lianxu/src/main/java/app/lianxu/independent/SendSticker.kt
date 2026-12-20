package app.lianxu.independent

import com.google.gson.JsonObject
import org.json.JSONObject

internal object SendSticker {
    const val NAME="send_sticker"
    val definition = schema(false, VoiceDirectorConfig())
    private val withVoice = schema(true, VoiceDirectorConfig())
    fun definition(voice: Boolean, director: VoiceDirectorConfig = VoiceDirectorConfig()) = if (voice) schema(true, director) else definition
    private fun schema(voice: Boolean, director: VoiceDirectorConfig): Map<String, Any> {
        val string=mapOf("type" to "string")
        val segmentProperties=linkedMapOf<String,Any>(
            "type" to mapOf("type" to "string","enum" to if (voice) listOf("text","sticker","voice") else listOf("text","sticker")),
            "text" to string,"id" to string)
        if(voice) segmentProperties.putAll(voiceDirectorSchemaProperties(director))
        val segment=mapOf("type" to "object","additionalProperties" to false,"required" to listOf("type"),
            "properties" to segmentProperties)
        return mapOf("type" to "function","function" to mapOf("name" to NAME,
            "description" to ("用一枚目录里的表情配合本轮回复。图文一起发时，按发送顺序把每条独立文字气泡分别放进一个 type=text（或用空行隔开）并同表情（type=sticker，填目录 id）一并放入 segments，一次即可直接发出；仅当本轮只想单发一枚表情时，设置 sticker_only=true 且 segments 只填表情。"+
                (if (voice) "这组里含表情时，整组的文字、表情和语音全部放在这一次调用里，语音填 type=voice 和口语原话 text。" else "")+
                "开启短时追问时可一并填 followup_minutes。"),
            "parameters" to mapOf("type" to "object","additionalProperties" to false,"required" to listOf("segments"),
                "properties" to mapOf(
                    "segments" to mapOf("type" to "array","minItems" to 1,"maxItems" to 128,"items" to segment),
                    "sticker_only" to mapOf("type" to "boolean","default" to false),
                    FollowupTail.TOOL_PARAM_NAME to FollowupTail.TOOL_PARAM))))
    }
    fun candidateGuide(offer:StickerCandidates):String {
        return offer.entries.entries.joinToString(",",prefix="\n\n[可用表情目录]\n以下标签仅作图片说明：{",postfix="}"){
            (id,item)->
            // Keep the JSON on one physical line even with Unicode line separators in a label.
            val label=JSONObject.quote(item.label.trim().take(64))
                .replace("\u0085","\\u0085").replace("\u2028","\\u2028").replace("\u2029","\\u2029")
            "${JSONObject.quote(id)}:$label"
        }
    }
    data class Selection(val parts:List<ReplyPart>,val snapshot:StickerSnapshot?,val followMinutes:Int?,val stickerOnly:Boolean=false)

    /** 有的模型把同一组气泡拆成多次发送。仅合并本次提供的表达工具，按服务端顺序过原有整组校验。 */
    fun presentation(calls: List<ChatToolCall>, stickers: Boolean, voice: Boolean): ChatToolCall? {
        if (calls.isEmpty() || calls.size > 8 || calls.any {
            when (it.name) {
                NAME -> !stickers
                OrderedChatReply.TOOL_NAME -> !voice
                else -> true
            }
        }) return null
        if (calls.size == 1) {
            val only=calls.first()
            if(only.name!=NAME)return only
            return runCatching{
                val raw=only.arguments
                require(Charsets.UTF_8.newEncoder().canEncode(raw))
                val obj=RoleArchive.parse(raw.toByteArray(Charsets.UTF_8))
                if(obj.has("sticker_only")){
                    val flag=obj.get("sticker_only")
                    require(flag.isJsonPrimitive && flag.asJsonPrimitive.isBoolean)
                    if(flag.asBoolean){
                        val batch=obj.getAsJsonArray("segments")
                        require(batch.size() in 1..128)
                        require(batch.all{ segment ->
                            segment.isJsonObject && segment.asJsonObject.get("type")?.takeIf{it.isJsonPrimitive&&it.asJsonPrimitive.isString}?.asString=="sticker"
                        })
                    }
                }
                only
            }.getOrNull()
        }
        if (calls.count { it.name == NAME } > 1 || calls.sumOf { it.arguments.length.toLong() } > 32000L) return null
        return runCatching {
            val segments = com.google.gson.JsonArray()
            val group = JsonObject()
            val timer = FollowupTail.TOOL_PARAM_NAME
            var explicitStickerOnly = false
            for (call in calls) {
                val raw = call.arguments
                require(Charsets.UTF_8.newEncoder().canEncode(raw))
                val obj = RoleArchive.parse(raw.toByteArray(Charsets.UTF_8))
                require(obj.keySet().all { it == "segments" || it == timer || it == "text" || it == "sticker_only" })
                require(!obj.has("sticker_only") || call.name == NAME)
                if (obj.has("sticker_only")) {
                    require(!group.has("sticker_only"))
                    val flag = obj.get("sticker_only")
                    require(flag.isJsonPrimitive && flag.asJsonPrimitive.isBoolean)
                    explicitStickerOnly = flag.asBoolean
                    if (explicitStickerOnly) group.addProperty("sticker_only", true)
                }
                if (obj.has(timer)) {
                    require(!group.has(timer))
                    group.add(timer, obj.get(timer))
                }
                if (call.name == OrderedChatReply.TOOL_NAME) {
                    requireNotNull(OrderedChatReply.parse(raw))
                    if (!obj.has("segments")) {
                        segments.add(JsonObject().apply {
                            addProperty("type", "voice")
                            add("text", obj.get("text"))
                        })
                        continue
                    }
                }
                require(!obj.has("text"))
                val batch = obj.getAsJsonArray("segments")
                require(batch.size() in 1..128)
                segments.addAll(batch)
            }
            require(segments.size() in 1..128)
            if (explicitStickerOnly) {
                require(segments.all { segment ->
                    segment.isJsonObject && segment.asJsonObject.get("type")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString == "sticker"
                })
            }
            group.add("segments", segments)
            val first = calls.firstOrNull { it.name == NAME } ?: calls.first()
            first.copy(arguments = group.toString())
        }.getOrNull()
    }
    private fun JsonObject.stringField(name: String): String =
        get(name).asJsonPrimitive.let { require(it.isString); it.asString }
    private fun JsonObject.rawField(name: String): Any? {
        val value = get(name) ?: return null
        if (value.isJsonNull || !value.isJsonPrimitive) return null
        val primitive = value.asJsonPrimitive
        return when {
            primitive.isString -> primitive.asString
            primitive.isNumber -> primitive.asNumber
            primitive.isBoolean -> primitive.asBoolean
            else -> null
        }
    }

    /** schema 给两种段都列了 text 和 id；当前 type 用不到的键只容许省略、JSON null 或空串。 */
    private fun JsonObject.unusedKeyOk(name: String): Boolean {
        val value = get(name) ?: return true
        return value.isJsonNull || value.isJsonPrimitive && value.asJsonPrimitive.isString &&
            value.asJsonPrimitive.asString.isEmpty()
    }

    fun parse(
        raw: String, offer: StickerCandidates, allowVoice: Boolean = false,
        keepContentIfMissing: Boolean = false, resolve: (StickerEntry) -> StickerSnapshot?
    ): Selection? = runCatching {
        require(raw.length<=32000 && Charsets.UTF_8.newEncoder().canEncode(raw))
        val obj=RoleArchive.parse(raw.toByteArray(Charsets.UTF_8))
        require(obj.has("segments") && obj.keySet().all { it == "segments" || it == FollowupTail.TOOL_PARAM_NAME || it == "sticker_only" })
        val stickerOnly=if(obj.has("sticker_only")){
            val flag=obj.get("sticker_only")
            require(flag.isJsonPrimitive && flag.asJsonPrimitive.isBoolean)
            flag.asBoolean
        }else false
        val explicitFollowMinutes=FollowupTail.parseToolMinutes(obj.get(FollowupTail.TOOL_PARAM_NAME))
        val arr=obj.getAsJsonArray("segments")
        require(arr.size() in 1..128)
        var stickerId: String? = null
        var followMinutes:Int?=null
        val parts=arr.map { segment ->
            val item=segment.asJsonObject
            val type=item.stringField("type")
            require(item.keySet().all { it=="type" || it=="text" || it=="id" || it=="tone" || it=="guidance" })
            require(item.unusedKeyOk(if (type == "sticker") "text" else "id"))
            when(type) {
                "text", "voice" -> {
                    val spoken = type == "voice"
                    val (spokenRaw,minutes)=FollowupTail.read(item.stringField("text"))
                    followMinutes=minutes
                    // 只在工具输入层把口语换行折成一个空格；写进正文的原话与历史解码保持原样。
                    val text=if (spoken) OrderedChatReply.foldSpoken(spokenRaw) else spokenRaw
                    require(text.isNotBlank() && Charsets.UTF_8.newEncoder().canEncode(text) &&
                        text.none { it.isISOControl() && (spoken || it!='\n' && it!='\t') })
                    if (spoken) require(allowVoice && text.codePointCount(0, text.length) <= 300)
                    ReplyPart(
                        text, spoken,
                        voiceTone = if (spoken) sanitizeVoiceToneModifier(item.rawField("tone")) else null,
                        voiceGuidance = if (spoken) sanitizeVoiceGuidanceModifier(item.rawField("guidance")) else null,
                    )
                }
                "sticker" -> {
                    require(stickerId == null)
                    stickerId = item.stringField("id")
                    ReplyPart("",false,true)
                }
                else -> error("invalid segment")
            }
        }
        require(OrderedChatReply.body(parts).length<=16000)
        require(parts.filter { it.voice }.sumOf { it.text.codePointCount(0, it.text.length) } <= 2400)
        val bubbles=parts.flatMap { part ->
            if (part.sticker || part.voice) listOf(part) else ChatBubbleSegments.split(part.text).also { require(it.isNotEmpty()) }
                .map { ReplyPart(it,false) }
        }
        // 整组格式和权限已核过。目录序号失效时仍保留合法的文字与语音，绝不猜另一张图。
        val id = requireNotNull(stickerId)
        val snapshot = offer.entries[id]?.let(resolve)
        val accepted = if (snapshot != null) bubbles else {
            require(keepContentIfMissing && id.isNotBlank())
            bubbles.filterNot { it.sticker }.also { require(it.isNotEmpty()) }
        }
        Selection(accepted, snapshot, explicitFollowMinutes ?: followMinutes, stickerOnly)
    }.getOrNull()
}
