package app.lianxu.independent

import org.json.JSONObject

data class ChatReplyQuote(val messageId: Long, val mine: Boolean, val snippet: String, val mediaKind: String = "text") {
    fun encode() = JSONObject().put("messageId",messageId).put("mine",mine)
        .put("snippet",shorten(snippet)).put("mediaKind",mediaKind).toString()
    fun label() = listOfNotNull(when(mediaKind) {
        "sticker" -> if(snippet.isBlank()) "[表情]" else null
        "image" -> "[图片]"
        "video" -> "[视频]"
        "voice" -> "[语音]"
        else -> null
    }, snippet.takeIf { it.isNotBlank() }).joinToString(" ")
    fun prefix(persona: UserPersona): String {
        val author=if(mine) persona.addressee() else "你"
        if(mediaKind!="sticker")return "[引用${author}之前说的话：「${label()}」]\n"
        val tag=snippet.removeSurrounding("[表情：","]").takeUnless { it.isBlank() || it=="[表情]" }
        val description=tag?.let { "表情（标签：$it）" } ?: "未标注表情"
        return "[引用${author}之前发的$description]\n"
    }
    companion object {
        const val PREFIX = "chat-reply-quote:"
        fun shorten(text: String): String {
            val line = text.trim().replace(Regex("""\s+"""), " ")
            return line.substring(0,line.offsetByCodePoints(0,minOf(200,line.codePointCount(0,line.length))))
        }
        fun decode(raw: String?): ChatReplyQuote? = raw?.let { runCatching {
            val j=JSONObject(it)
            val kind=j.getString("mediaKind")
            val id=j.getLong("messageId")
            require(id>0 && kind in setOf("text","image","video","voice","sticker"))
            ChatReplyQuote(id,j.getBoolean("mine"),shorten(j.getString("snippet")),kind)
        }.getOrNull() }
    }
}
