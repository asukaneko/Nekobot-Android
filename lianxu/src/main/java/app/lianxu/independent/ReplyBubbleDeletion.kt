package app.lianxu.independent

internal data class ReplyBubbleEdit(val body: String, val layout: String?, val stickerPosition: Int?)

/** Null means the tapped bubble is the whole message. Indices follow the layout used by the chat. */
internal fun removeReplyBubble(message: Message, hasTurn: Boolean, layout: String?, index: Int, kind: String): ReplyBubbleEdit? =
    removeReplyBubbles(message, hasTurn, layout, listOf(ChatBubbleTarget(message.id, index, kind)))

/** Null means removing [targets] deletes the whole message. Throws SOURCE_CHANGED if any target is invalid or duplicated. */
internal fun removeReplyBubbles(
    message: Message,
    hasTurn: Boolean,
    layout: String?,
    targets: Collection<ChatBubbleTarget>
): ReplyBubbleEdit? {
    rejectUnless(targets.isNotEmpty() && targets.all { it.id == message.id }, "SOURCE_CHANGED")
    if (message.mine) return null
    val ordered = if (hasTurn) OrderedChatReply.forMessage(message, layout) else null
    if (ordered != null) {
        val removed = HashSet<Int>(targets.size)
        for (target in targets) {
            val part = ordered.getOrNull(target.index)
            rejectUnless(
                target.kind in setOf("text", "voice", "sticker") &&
                    part != null &&
                    part.sticker == (target.kind == "sticker") &&
                    (target.kind != "voice" || part.voice) &&
                    removed.add(target.index),
                "SOURCE_CHANGED"
            )
        }
        if (ordered.size <= 1 || removed.size >= ordered.size) return null
        val remaining = ordered.mapIndexedNotNull { position, value ->
            when {
                position in removed -> null
                value.voice && value.audioOrigin == null -> value.copy(audioOrigin = OrderedChatReply.audioOrigin(message.text, position))
                else -> value
            }
        }
        return ReplyBubbleEdit(
            OrderedChatReply.body(remaining),
            OrderedChatReply.encode(remaining),
            remaining.indexOfFirst { it.sticker }.takeIf { it >= 0 }
        )
    }
    // A legacy voice file represents the entire reply, even if its transcript has blank lines.
    if (targets.any { it.kind == "voice" }) {
        rejectUnless(targets.size == 1, "SOURCE_CHANGED")
        return null
    }
    val parts = ChatBubbleSegments.forMessage(message.text, false)
    val total = parts.size + if (message.sticker == null) 0 else 1
    var removeSticker = false
    val removedText = HashSet<Int>(targets.size)
    for (target in targets) {
        if (target.kind == "sticker") {
            rejectUnless(message.sticker != null && !removeSticker, "SOURCE_CHANGED")
            removeSticker = true
        } else {
            rejectUnless(target.kind == "text" && target.index in parts.indices && removedText.add(target.index), "SOURCE_CHANGED")
        }
    }
    val remainingCount = (parts.size - removedText.size) + (if (message.sticker != null && !removeSticker) 1 else 0)
    if (total <= 1 || remainingCount <= 0) return null
    val remainingBody = parts.filterIndexed { position, _ -> position !in removedText }.joinToString("\n\n")
    val remainingStickerPosition = if (message.sticker != null && !removeSticker) message.stickerPosition else null
    return ReplyBubbleEdit(remainingBody, null, remainingStickerPosition)
}
