package app.lianxu.independent

import java.io.File

/** One voice segment in a stored reply. */
internal data class VoiceAnchor(val messageId: Long, val segmentIndex: Int)

/** How much of a stored ordered reply may currently be shown. */
internal data class VoiceGate(val revealedCount: Int, val gated: Boolean, val blocker: Int = -1)

/** A chain candidate keeps its file path even while synthesis is still pending. */
internal data class VoiceChainCandidate(val anchor: VoiceAnchor, val id: String, val file: File)

internal fun interface VoiceChainProvider {
    fun next(after: VoiceAnchor): VoiceChainCandidate?
}

/**
 * Pure reveal and auto-chain rules. The UI passes the current role-scoped pending set and a
 * cache predicate; a voice segment stops the prefix until its file is ready.
 */
internal object VoiceReveal {
    fun ordered(parts: List<ReplyPart>, turn: ChatTurn, body: String,
                pending: Set<String>, fileExists: (String) -> Boolean): VoiceGate {
        var blocker = -1
        for ((index, part) in parts.withIndex()) {
            if (!part.voice) continue
            val id = OrderedChatReply.audioKey(turn, body, index, part)
            if (id in pending && !fileExists(id)) {
                blocker = index
                break
            }
        }
        return if (blocker < 0) VoiceGate(parts.size, false)
        else VoiceGate(blocker, true, blocker)
    }

    fun single(voiceId: String?, pending: Set<String>, fileExists: (String) -> Boolean): VoiceGate {
        val gated = voiceId != null && voiceId in pending && !fileExists(voiceId)
        return if (gated) VoiceGate(0, true, 0) else VoiceGate(1, false)
    }

    /**
     * Scan strictly forward from [anchor]. Within the same reply, text and stickers are skipped;
     * after it, consecutive non-user replies are searched. The first user message ends the scan.
     */
    fun nextVoice(messages: List<Message>, byAssistant: Map<Long, ChatTurn>,
                  deletedIds: Set<Long>, anchor: VoiceAnchor,
                  singleVoice: (Message) -> String? = { null },
                  pending: Set<String> = emptySet(),
                  fileExists: (String) -> Boolean = { false }): VoiceAnchor? {
        for (message in messages) {
            if (message.id in deletedIds) continue
            if (message.id < anchor.messageId) continue
            if (message.mine) return null
            val start = if (message.id == anchor.messageId) anchor.segmentIndex + 1 else 0
            val turn = byAssistant[message.id] ?: continue
            val parts = OrderedChatReply.forMessage(message, turn.replyLayout)
            if (parts == null) {
                if (start == 0) {
                    val id = singleVoice(message)
                    if (id != null && (id in pending || fileExists(id))) return VoiceAnchor(message.id, 0)
                }
                continue
            }
            for (index in start until parts.size) {
                if (parts[index].voice) return VoiceAnchor(message.id, index)
            }
        }
        return null
    }
}
