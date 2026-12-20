package app.lianxu.independent

/**
 * Post-processes exact standalone `[label]` / `［label］` lines that match the current sticker offer.
 * Never alters prompts, tool schemas, unknown bracket text, inline brackets, or fenced code blocks.
 */
internal object StickerBracketFallback {
    data class Parsed(val entry: StickerEntry, val parts: List<ReplyPart>, val strippedExtras: Int)

    private data class LineSpan(val start: Int, val end: Int, val text: String, val fenced: Boolean)

    private class FenceState(var char: Char? = null, var width: Int = 0)

    fun index(offer: StickerCandidates): Map<String, StickerEntry> = buildMap {
        for (entry in offer.entries.values) {
            val label = entry.label.trim()
            if (label.isNotEmpty()) putIfAbsent(label.lowercase(), entry)
        }
    }

    private fun hasBracket(text: String): Boolean = text.indexOf('[') >= 0 || text.indexOf('［') >= 0

    private fun matchLine(line: String, labels: Map<String, StickerEntry>): StickerEntry? {
        val trimmed = line.trim()
        if (trimmed.length < 3) return null
        val closed = (trimmed.startsWith('[') && trimmed.endsWith(']')) ||
            (trimmed.startsWith('［') && trimmed.endsWith('］'))
        if (!closed) return null
        val inner = trimmed.substring(1, trimmed.length - 1).trim()
        if (inner.isEmpty() || inner.any { it == '[' || it == ']' || it == '［' || it == '］' }) return null
        return labels[inner.lowercase()]
    }

    private fun scanLines(text: String, state: FenceState = FenceState()): List<LineSpan> {
        val spans = mutableListOf<LineSpan>()
        var start = 0
        var i = 0
        while (i <= text.length) {
            val atEnd = i == text.length
            val ch = if (atEnd) '\u0000' else text[i]
            if (atEnd || ch == '\n' || ch == '\r') {
                val line = text.substring(start, i)
                var pos = 0
                while (pos < line.length && line[pos] == ' ') pos++
                var runChar = ' '
                var run = 0
                if (pos < line.length && (line[pos] == '`' || line[pos] == '~')) {
                    runChar = line[pos]
                    while (pos + run < line.length && line[pos + run] == runChar) run++
                }
                val rest = if (run >= 3) line.substring(pos + run) else ""
                val hasInfo = rest.any { !it.isWhitespace() }
                val opensFence = state.char == null && run >= 3 && !(runChar == '`' && rest.contains('`'))
                val closesFence = state.char != null && run >= state.width && runChar == state.char && !hasInfo
                val lineFenced = state.char != null || opensFence
                if (opensFence) {
                    state.char = runChar
                    state.width = run
                } else if (closesFence) {
                    state.char = null
                    state.width = 0
                }
                spans += LineSpan(start, i, line, lineFenced)
                if (atEnd) break
                if (ch == '\r' && i + 1 < text.length && text[i + 1] == '\n') i++
                start = i + 1
            }
            i++
        }
        return spans
    }

    /**
     * While streaming, hold plain-text display right before the first matched standalone bracket line
     * so raw `[label]` never flashes on screen and following text does not jump ahead of the sticker.
     */
    fun streamingPrefix(text: String, offer: StickerCandidates?): String {
        if (offer == null || text.isEmpty() || !hasBracket(text)) return text
        val labels = offer.byLabel
        if (labels.isEmpty()) return text
        for (span in scanLines(text)) {
            if (!span.fenced && matchLine(span.text, labels) != null) return text.substring(0, span.start)
        }
        return text
    }

    /**
     * Converts the first matched standalone `[label]` line into an in-place sticker part and drops
     * any extra matched standalone `[label]` lines in the same reply. Returns null if none match.
     */
    fun parse(text: String, offer: StickerCandidates?): Parsed? {
        if (offer == null || text.isBlank() || !hasBracket(text)) return null
        val labels = offer.byLabel
        if (labels.isEmpty()) return null
        var chosen: StickerEntry? = null
        var stripped = 0
        val parts = mutableListOf<ReplyPart>()
        val buffer = StringBuilder()
        fun flush() {
            if (buffer.isEmpty()) return
            for (bubble in ChatBubbleSegments.split(buffer.toString())) {
                parts += ReplyPart(bubble, false)
            }
            buffer.setLength(0)
        }
        for (span in scanLines(text)) {
            val matched = if (span.fenced) null else matchLine(span.text, labels)
            if (matched != null) {
                if (chosen == null) {
                    flush()
                    chosen = matched
                    parts += ReplyPart("", false, sticker = true)
                } else {
                    stripped++
                }
            } else {
                if (buffer.isNotEmpty()) buffer.append('\n')
                buffer.append(span.text)
            }
        }
        val entry = chosen ?: return null
        flush()
        return Parsed(entry, parts, stripped)
    }

    private fun stripBubbles(text: String, labels: Map<String, StickerEntry>, fence: FenceState): Pair<List<String>, Int> {
        var stripped = 0
        val buffer = StringBuilder()
        for (span in scanLines(text, fence)) {
            if (!span.fenced && matchLine(span.text, labels) != null) {
                stripped++
            } else {
                if (buffer.isNotEmpty()) buffer.append('\n')
                buffer.append(span.text)
            }
        }
        return ChatBubbleSegments.split(buffer.toString()) to stripped
    }

    /** Strips standalone matched `[label]` lines from prose when the model already sent a real sticker. */
    fun stripBubbles(text: String, offer: StickerCandidates?): Pair<List<String>, Int> {
        if (offer == null || text.isBlank() || !hasBracket(text)) return ChatBubbleSegments.split(text) to 0
        val labels = offer.byLabel
        if (labels.isEmpty()) return ChatBubbleSegments.split(text) to 0
        return stripBubbles(text, labels, FenceState())
    }

    /** Strips standalone matched `[label]` lines from text segments of an already-ordered sticker reply. */
    fun stripOrdered(parts: List<ReplyPart>, offer: StickerCandidates?): Pair<List<ReplyPart>, Int> {
        if (offer == null) return parts to 0
        val labels = offer.byLabel
        if (labels.isEmpty()) return parts to 0
        var stripped = 0
        val fence = FenceState()
        val cleaned = buildList {
            for (part in parts) {
                if (part.sticker || part.voice) {
                    fence.char = null
                    fence.width = 0
                    add(part)
                } else {
                    val (bubbles, count) = stripBubbles(part.text, labels, fence)
                    stripped += count
                    for (bubble in bubbles) add(ReplyPart(bubble, false))
                }
            }
        }
        return cleaned to stripped
    }
}
