package app.lianxu.independent

import kotlinx.coroutines.CompletableDeferred

internal data class ReplyAcknowledgement(val visible:Int,val spoken:String,val stickerShown:Boolean,val changed:Boolean,val shownParts:List<ReplyPart>? = null)

/** The transcript contains only bubbles acknowledged by the page, never a generated tail. */
internal class ReplyDelivery {
    private val earlier = mutableListOf<String>()
    private var current = emptyList<String>()
    private var shown = 0
    private var finished = false
    var orderedParts: List<ReplyPart>? = null
        private set
    private var orderedShown = 0
    private var stopped = false
    private var restored = emptyList<String>()
    val completed = CompletableDeferred<Unit>()
    val bubbles get() = earlier + current
    val visible get() = if (orderedParts == null) earlier.size + shown else orderedShown
    /** Confirmed bubbles of the response currently being streamed (excludes earlier rounds). */
    val responseShown get() = shown
    val pacingSegments get() = orderedParts?.map { it.text } ?: bubbles
    val shownParts get() = orderedParts?.take(orderedShown)
    val spoken get() = shownParts?.let(OrderedChatReply::body) ?: (earlier + current.take(shown)).joinToString("\n\n")
    val transcript get() = orderedParts?.let(OrderedChatReply::body) ?: bubbles.joinToString("\n\n")

    fun restore(text:String) {
        check(earlier.isEmpty()&&current.isEmpty())
        restored = ChatBubbleSegments.split(text)
        earlier += restored
    }

    /** The ledger restored the already shown prefix before the durable tail becomes displayable. */
    fun restoreFinal(bubbles:List<String>){
        check(current.isEmpty()&&!finished&&!stopped)
        val transcript=earlier.joinToString("\n\n")
        val count=(0..bubbles.size).firstOrNull{bubbles.take(it).joinToString("\n\n")==transcript}
            ?:error("stored_reply_prefix_mismatch")
        earlier.clear()
        earlier+=bubbles.take(count)
        current=bubbles.drop(count)
        finished=true
        settle()
    }

    companion object {
        fun shownPrefix(parts: List<ReplyPart>, spoken: String, stickerShown: Boolean): List<ReplyPart>? {
            val count = (0..parts.size).firstOrNull { count ->
                val prefix = parts.take(count)
                prefix.any { it.sticker } == stickerShown && OrderedChatReply.body(prefix) == spoken
            } ?: return null
            return parts.take(count)
        }
    }

    fun restoreSticker(parts: List<ReplyPart>, spoken: String, stickerShown: Boolean) {
        val count = shownPrefix(parts, spoken, stickerShown)?.size ?: error("stored_reply_prefix_mismatch")
        orderedParts = parts
        orderedShown = count
        finished = true
        settle()
    }

    fun update(text: String, final: Boolean = false) {
        if (stopped) return
        val raw = ChatBubbleSegments.split(text)
        var repeated=0
        while(repeated<minOf(raw.size,restored.size)&&raw[repeated]==restored[repeated])repeated++
        val parts = raw.drop(repeated)
        // A tool can start another response. What was already shown still belongs to the chat.
        if (current.take(shown) != parts.take(shown)) nextResponse()
        current = if (final) parts else parts.take((ChatBubbleSegments.closedWhileStreaming(text)-repeated).coerceAtLeast(0))
        finished = final
        settle()
    }
    /** Keep the current response's prose when it already started showing or only adds a sticker. */
    /** Final prose repeats the prefix streamed before a tool hop; keep already confirmed bubbles once. */
    fun finishRepeated(text: String) {
        if (stopped) return
        val raw = ChatBubbleSegments.split(text)
        var repeated = 0
        while (repeated < minOf(raw.size, restored.size) && raw[repeated] == restored[repeated]) repeated++
        val parts = raw.drop(repeated)
        val previousRoundSize = (earlier.size - restored.size).coerceAtLeast(0)
        val overlap = (minOf(previousRoundSize, parts.size) downTo 1).firstOrNull { count ->
            earlier.takeLast(count) == parts.take(count)
        } ?: 0
        repeat(overlap) { earlier.removeAt(earlier.lastIndex) }
        val confirmed = maxOf(overlap, shown).coerceIn(0, parts.size)
        current = parts
        shown = confirmed
        finished = true
        settle()
    }
    /** Keep the current response's prose when it already started showing or only adds a sticker. */
    fun finishOrdered(parts: List<ReplyPart>, sameResponseSpoken: List<String> = emptyList(), fromSameResponse: Boolean = false): List<ReplyPart>? {
        if(stopped) return null
        val sticker=parts.firstOrNull { it.sticker }
        // 混合语音和表情时保留已展示的前缀，后面的语音仍按模型指定的顺序发送。
        val keepSpoken=sticker!=null && parts.none { it.voice } && sameResponseSpoken.isNotEmpty() && (shown>0 || parts.size==1)
        val sameResponse=keepSpoken || (fromSameResponse && sticker!=null)
        val chosen=if(keepSpoken) sameResponseSpoken.map { ReplyPart(it,false) } + requireNotNull(sticker) else parts
        // 工具接在已显示的气泡之后，即使没有表情也要保存前缀。下方只消除前缀和工具开头的重合。
        if (!sameResponse && shown>0) nextResponse()
        val lastTextIndex=chosen.indexOfLast { !it.sticker }
        fun matchesPublished(text:String,part:ReplyPart,index:Int):Boolean {
            if (text==part.text) return true
            if (!sameResponse || part.sticker) return false
            // Final HTTP content is trimmed. Match its edges without changing stored text.
            val start=if(index==0) text.trimStart() else text
            if (start==part.text) return true
            return index==lastTextIndex && start.trimEnd()==part.text
        }
        var maxRepeated=0
        while(maxRepeated<minOf(restored.size,chosen.size) && matchesPublished(restored[maxRepeated],chosen[maxRepeated],maxRepeated)) maxRepeated++
        // Prose from this response already accounts for shown bubbles in current.
        val previousRoundSize = if(sameResponse) 0 else earlier.size - restored.size
        val published=current.take(shown)
        var selected:Triple<Int,Int,List<ReplyPart>>?=null
        for(r in maxRepeated downTo 0){
            val candidatePlanned=chosen.drop(r)
            val candidateOverlap=(minOf(candidatePlanned.size, previousRoundSize) downTo 1).firstOrNull { count ->
                earlier.takeLast(count) == candidatePlanned.take(count).map { it.text }
            } ?: 0
            val candidateTail=candidatePlanned.drop(candidateOverlap)
            if(candidateTail.size>=published.size && published.indices.all { matchesPublished(published[it],candidateTail[it],r+candidateOverlap+it) }){
                selected=Triple(r,candidateOverlap,candidateTail)
                break
            }
        }
        val (repeated,overlap,tail)=selected ?: return null
        val planned=chosen.drop(repeated)
        val finalTail=if(sameResponse) published.map { ReplyPart(it,false) } + tail.drop(shown) else tail
        val finalParts=earlier.dropLast(overlap).map { ReplyPart(it,false) } + if(sameResponse) finalTail else planned
        if(OrderedChatReply.body(finalParts).length>16000)return null
        // The streamed prefix is already visible. Stickers join the same sequence at their final position.
        current=finalTail.filterNot { it.sticker }.map { it.text }
        if(sticker!=null) {
            orderedShown = earlier.size + shown
            orderedParts = finalParts
        }
        finished=true
        settle()
        return finalParts
    }

    fun nextResponse() {
        if (stopped) return
        earlier += current.take(shown)
        current = emptyList(); shown = 0; finished = false
    }
    fun acknowledge(count: Int, ordered: Boolean = orderedParts != null) {
        if (stopped || ordered != (orderedParts != null)) return
        val parts = orderedParts
        if(parts != null) orderedShown = maxOf(orderedShown, count.coerceIn(0,parts.size))
        else shown = maxOf(shown, (count - earlier.size).coerceIn(0, current.size))
        settle()
    }
    /** Pure hot-path decision: repeated, in-flight and mismatched layout calls must schedule nothing. */
    fun shouldScheduleAcknowledgement(count: Int, ordered: Boolean, inflightVisible: Int): Boolean {
        if(stopped || ordered != (orderedParts != null))return false
        return count.coerceAtLeast(0) > maxOf(visible, inflightVisible)
    }
    /** Pure look-ahead used before durable acknowledgement: mutates neither visible nor completed. */
    fun previewAcknowledgement(count: Int, ordered: Boolean = orderedParts != null): ReplyAcknowledgement? {
        if (stopped || ordered != (orderedParts != null)) return null
        val parts=orderedParts
        val nextOrdered=if(parts!=null)maxOf(orderedShown,count.coerceIn(0,parts.size))else orderedShown
        val nextShown=if(parts==null)maxOf(shown,(count-earlier.size).coerceIn(0,current.size))else shown
        val before=visible
        val hadSticker=shownParts?.any{it.sticker}==true
        val nextVisible=if(parts!=null)nextOrdered else earlier.size+nextShown
        val nextSpoken=if(parts!=null)OrderedChatReply.body(parts.take(nextOrdered))else (earlier+current.take(nextShown)).joinToString("\n\n")
        val nextSticker=parts!=null&&!hadSticker&&parts.take(nextOrdered).any{it.sticker}
        return ReplyAcknowledgement(nextVisible,nextSpoken,nextSticker,nextVisible>before,parts?.take(nextOrdered))
    }
    fun stop(): String { stopped = true; return spoken }
    private fun settle() { if (finished && visible == (orderedParts?.size ?: earlier.size + current.size)) completed.complete(Unit) }
}
