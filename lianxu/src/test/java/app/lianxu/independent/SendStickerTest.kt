package app.lianxu.independent

import org.junit.Assert.*
import org.junit.Test

class SendStickerTest {
    private val entry=StickerEntry("id","hash",StickerInfo("image/png",8,8,1),"抱抱","manual",1)
    private val offer=StickerCandidates.select(listOf(entry),"抱抱","",emptyList(),emptyList())!!
    private val art="""{"type":"sticker","id":"S1"}"""
    private val text="""{"type":"text","text":"[表情:S3]"}"""
    private fun parse(vararg segments:String)=SendSticker.parse("""{"segments":[${segments.joinToString(",")}]}""",offer){
        StickerSnapshot(it.hash,it.label,it.origin)
    }

    @Test fun trustedPartSurvivesLayoutEncodingAtEveryPosition() {
        for (segments in listOf(listOf(art),listOf(text,art),listOf(art,text),listOf(text,art,text))) {
            val selection=requireNotNull(parse(*segments.toTypedArray()))
            val body=OrderedChatReply.body(selection.parts)
            assertEquals(segments.filter { it==text }.joinToString("\n\n") { "[表情:S3]" },body)
            val encoded=OrderedChatReply.encode(selection.parts)
            assertEquals(selection.parts,OrderedChatReply.decode(body,encoded))
            assertNull(OrderedChatReply.decode(body+"修改",encoded))
            val delivery=ReplyDelivery()
            assertEquals(selection.parts,delivery.finishOrdered(selection.parts))
            assertEquals(body,delivery.bubbles.joinToString("\n\n"))
            assertEquals("",delivery.stop())
        }
    }
    @Test fun unknownIdsMissingFilesDuplicateStickersAndInvalidSegmentsCannotCreateMedia() {
        for (bad in listOf(art.replace("S1","S9"),art.replace("S1","id"),art.replace("S1","hash"),
            """{"type":"voice","text":"abc"}""","""{"type":"sticker","id":"S1","extra":true}""")) {
            assertNull(parse(bad))
        }
        assertNull(parse("""{"type":"sticker","id":"S9","id":"S1"}"""))
        assertNull(parse(art,art));assertNull(parse(text));assertNull(parse())
        assertNull(SendSticker.parse("""{"segments":[$art]}""",offer){null})
        for (raw in listOf("""{"segments":[$art]} trailing""", """{segments:[$art]}""", """{"segments":[$art,]}""")) {
            assertNull(SendSticker.parse(raw,offer) { StickerSnapshot(it.hash,it.label,it.origin) })
        }
        for (raw in listOf("[表情:S1]","引用：[表情:S1]","~~~\n[表情:S1]\n~~~")) {
            assertEquals(raw,ChatDisplayDecoder().append(raw))
            assertNull(OrderedChatReply.decode(raw,null))
        }
    }
    @Test fun interruptedStructuredTailKeepsExactlyTheVisiblePrefix() {
        val delivery=ReplyDelivery()
        delivery.update("已送达\n\n正在输入")
        delivery.acknowledge(1)
        val selection=requireNotNull(parse(art,text))
        val parts=requireNotNull(delivery.finishOrdered(selection.parts))
        assertEquals(1,parts.indexOfFirst { it.sticker })
        assertEquals("已送达",delivery.stop())
        val fresh=ReplyDelivery()
        fresh.restore("已送达")
        fresh.restoreFinal(delivery.bubbles)
        assertEquals("已送达",fresh.spoken)
        assertEquals(2,fresh.bubbles.size)
    }
}
