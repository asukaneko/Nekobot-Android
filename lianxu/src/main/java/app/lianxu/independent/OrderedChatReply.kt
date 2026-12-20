package app.lianxu.independent

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import org.json.JSONArray
import org.json.JSONObject

internal data class ReplyPart(val text: String, val voice: Boolean, val sticker: Boolean = false, val audioOrigin: String? = null)

internal object OrderedChatReply {
    const val TOOL_NAME = "send_short_voice"
    const val PREFIX = "chat-reply-layout:"
    val definition = mapOf("type" to "function", "function" to mapOf(
        "name" to TOOL_NAME,
        "description" to "根据角色、上下文和对方当下的偏好决定怎么说。全部用文字时直接自然回复；不方便听时用文字。想发语音或对方希望听你说时，用这个工具一次提交整轮回复：segments 按实际发送顺序列出每条文字或语音，条数和顺序随对话需要。语音段要像真人开口说话一样自然口语化，贴合角色口吻，别念书面语、括弧动作或标点；文字段按平时聊天习惯写。只写要说的原话，不另发正文，不写类型标签。开启短时追问时可一并填 followup_minutes。",
        "parameters" to mapOf("type" to "object", "additionalProperties" to false, "required" to listOf("segments"),
            "properties" to mapOf(
                "segments" to mapOf("type" to "array", "items" to mapOf(
                    "type" to "object", "additionalProperties" to false, "required" to listOf("type","text"),
                    "properties" to mapOf("type" to mapOf("type" to "string","enum" to listOf("text","voice")), "text" to mapOf("type" to "string"))
                )),
                FollowupTail.TOOL_PARAM_NAME to FollowupTail.TOOL_PARAM))
    ))

    data class Parsed(val parts:List<ReplyPart>,val followMinutes:Int?)

    fun parse(raw: String): Parsed? = runCatching {
        require(raw.length <= 32000)
        val obj = JSONObject(raw)
        val allowed = if (obj.has("segments")) setOf("segments", FollowupTail.TOOL_PARAM_NAME)
            else setOf("text", FollowupTail.TOOL_PARAM_NAME)
        require(obj.keys().asSequence().all { it in allowed })
        val explicitFollowMinutes = FollowupTail.parseToolMinutes(obj.opt(FollowupTail.TOOL_PARAM_NAME))
        var followMinutes:Int?=null
        fun part(rawText:String,voice:Boolean):ReplyPart {
            val (text,minutes)=FollowupTail.read(rawText)
            followMinutes=minutes
            return ReplyPart(if(voice) foldSpoken(text) else text,voice)
        }
        val parts = if (obj.has("segments")) {
            require(!obj.has("text"))
            val array = obj.getJSONArray("segments")
            require(array.length() in 1..128)
            List(array.length()) { index ->
                val item = array.getJSONObject(index)
                val type = item.get("type")
                require(type == "text" || type == "voice")
                part(item.get("text") as String, type == "voice")
            }
        } else listOf(part(obj.get("text") as String, true))
        require(parts.sumOf { it.text.length } + 2*(parts.size-1) <= 16000)
        require(parts.filter { it.voice }.sumOf { it.text.codePointCount(0,it.text.length) } <= 2400)
        require(parts.all { part ->
            val text = part.text
            text.isNotBlank() && Charsets.UTF_8.newEncoder().canEncode(text) &&
                text.none { it.isISOControl() && (part.voice || it != '\n' && it != '\t') } &&
                (!part.voice || text.codePointCount(0,text.length) <= 300)
        })
        Parsed(parts,explicitFollowMinutes ?: followMinutes)
    }.getOrNull()

    /** 只整理新语音段的换行。历史消息与文字段保留原文。 */
    fun foldSpoken(raw: String): String =
        if ('\n' !in raw && '\r' !in raw) raw
        else raw.lineSequence().map { it.trim(' ') }.filter { it.isNotEmpty() }.joinToString(" ")

    fun body(parts: List<ReplyPart>) = parts.filterNot { it.sticker }.joinToString("\n\n") { it.text }

    // Keep source text in the message only. Signed lengths recover exact boundaries and media types.
    fun encode(parts: List<ReplyPart>): String = JSONObject()
        .put("body", stableDigest(body(parts)))
        .put("sizes", JSONArray(parts.map { if(it.sticker) 0 else if(it.voice) it.text.length else -it.text.length }))
        .apply {
            if(parts.any { it.sticker }) put("version", if (parts.any { it.voice }) 3 else 2)
            if(parts.any { it.audioOrigin!=null }) put("audio_origins",JSONArray(parts.map { it.audioOrigin ?: JSONObject.NULL }))
        }.toString()

    fun decode(body: String, layout: String?): List<ReplyPart>? {
        if(layout == null) return null
        return runCatching {
            val obj = JSONObject(layout)
            require(obj.getString("body") == stableDigest(body))
            val sizes = obj.getJSONArray("sizes")
            val audio = obj.optJSONArray("audio_origins")
            require(audio==null || audio.length()==sizes.length())
            val version = obj.optInt("version", 1)
            require(version in 1..3)
            val media = version >= 2
            require(sizes.length() in 1..(body.length+if(media) 1 else 0))
            var hasSticker=false
            var offset=0
            List(sizes.length()) { i ->
                val signed=sizes.getInt(i)
                val origin=audio?.takeUnless { it.isNull(i) }?.getString(i)
                require(origin==null || signed>0 && audioOriginFormat.matches(origin))
                if (media && signed==0) {
                    require(!hasSticker)
                    hasSticker=true
                    return@List ReplyPart("",false,true)
                }
                require(signed != 0 && signed != Int.MIN_VALUE && (version != 2 || signed<0))
                if(offset>0){require(body.startsWith("\n\n",offset));offset+=2}
                val length=kotlin.math.abs(signed)
                require(length <= body.length-offset)
                ReplyPart(body.substring(offset,offset+length),signed>0,audioOrigin=origin).also { offset+=length }
            }.also { require(offset==body.length && media==hasSticker && (version != 3 || it.any { p -> p.voice })) }
        }.getOrNull()
    }

    /** A user may edit the original words later. Keep the attachment at its nearest surviving boundary. */
    fun forMessage(message:Message,layout:String?):List<ReplyPart>? {
        val decoded=decode(message.text,layout)
        if(message.sticker==null) return decoded?.takeUnless { parts -> parts.any { it.sticker } }
        if(decoded?.indexOfFirst { it.sticker } == message.stickerPosition) return decoded
        val parts = decoded?.filterNot { it.sticker } ?: ChatBubbleSegments.split(message.text).map { ReplyPart(it,false) }
        return parts.toMutableList().apply {
            add(message.stickerPosition.coerceIn(0,size),ReplyPart("",false,true))
        }
    }

    fun save(db: SQLiteDatabase, turn: String, layout: String?) {
        // A successful retry replaces the layout of the previously acknowledged prefix.
        if(layout!=null) db.replaceOrThrow("preferences",null,ContentValues().apply {
            put("key",PREFIX+turn);put("value",layout)
        })
    }

    private val audioOriginFormat=Regex("part:[0-9]+:[0-9a-f]{64}")

    fun audioOrigin(body: String, index: Int) = "part:$index:"+stableDigest(body)

    fun audioKey(turn: ChatTurn, body: String, index: Int, part: ReplyPart? = null) =
        ChatVoiceDelivery.key(turn.friendId,turn.id,turn.attempt,part?.audioOrigin ?: audioOrigin(body,index))
}
