package app.lianxu.independent

import org.junit.Assert.*
import org.junit.Test

class StickerBracketFallbackTest {
    private val info = StickerInfo("image/png", 8, 8, 1)
    private val peek = StickerEntry("id-peek", "a".repeat(64), info, "偷瞄", "manual", 1)
    private val peek2 = StickerEntry("id-peek-2", "b".repeat(64), info, "偷瞄_1", "manual", 1)
    private val giggle = StickerEntry("id-giggle", "c".repeat(64), info, "嘿嘿嘿", "manual", 1)
    private val mua = StickerEntry("id-mua", "d".repeat(64), info, "mua", "manual", 1)
    private val offer = requireNotNull(StickerCandidates.select(listOf(peek, peek2, giggle, mua)))
    private val stickerPart = ReplyPart("", false, true)

    @Test fun convertsMiddleExactBracketAndPreservesOrder() {
        val parsed = requireNotNull(StickerBracketFallback.parse("是在说我吗\n\n[偷瞄]\n\n好啦，下班没呀", offer))
        assertEquals(peek, parsed.entry)
        assertEquals(0, parsed.strippedExtras)
        assertEquals(
            listOf(ReplyPart("是在说我吗", false), stickerPart, ReplyPart("好啦，下班没呀", false)),
            parsed.parts
        )
        assertEquals(
            parsed.parts,
            OrderedChatReply.decode(OrderedChatReply.body(parsed.parts), OrderedChatReply.encode(parsed.parts))
        )
    }

    @Test fun supportsFullwidthCaseInsensitiveSingleNewlineAndStickerOnly() {
        assertNull(StickerBracketFallback.parse("第一句\n［ M U A ］", offer))
        val fullwidth = requireNotNull(StickerBracketFallback.parse("第一句\n［MUA］\n第二句", offer))
        assertEquals(mua, fullwidth.entry)
        assertEquals(
            listOf(ReplyPart("第一句", false), stickerPart, ReplyPart("第二句", false)),
            fullwidth.parts
        )

        val only = requireNotNull(StickerBracketFallback.parse("  [ 偷瞄 ]  ", offer))
        assertEquals(peek, only.entry)
        assertEquals(listOf(stickerPart), only.parts)
        assertEquals("", OrderedChatReply.body(only.parts))
    }

    @Test fun keepsOnlyFirstMatchedStickerAndDropsExtraMatchedBrackets() {
        val parsed = requireNotNull(
            StickerBracketFallback.parse("第一句\n\n[嘿嘿嘿]\n\n第二句\n\n[偷瞄]", offer)
        )
        assertEquals(giggle, parsed.entry)
        assertEquals(1, parsed.strippedExtras)
        assertEquals(
            listOf(ReplyPart("第一句", false), stickerPart, ReplyPart("第二句", false)),
            parsed.parts
        )
    }

    @Test fun leavesUnknownInlineParenthesesAndCodeFencesUntouched() {
        val samples = listOf(
            "你好\n\n[不存在的表情]\n\n晚安",
            "第一条\n\n[1]\n\n[表情:S1]",
            "好啦[偷瞄]",
            "我在看[偷瞄]这个表情",
            "(偷瞄)\n\n（偷瞄）",
            "示例\n```\n[偷瞄]\n```\n\n结束",
            "示例\n```text\n[嘿嘿嘿]\n```",
            "示例\n~~~\n[偷瞄]\n~~~\n\n结束",
            "示例\n  ~~~~md\n```\n[偷瞄]\n~~~~\n\n结束",
            "示例\n````\n```\n[偷瞄]\n````"
        )
        for (sample in samples) {
            assertNull(sample, StickerBracketFallback.parse(sample, offer))
            assertEquals(sample, StickerBracketFallback.streamingPrefix(sample, offer))
            val (bubbles, stripped) = StickerBracketFallback.stripBubbles(sample, offer)
            assertEquals(0, stripped)
            assertEquals(ChatBubbleSegments.split(sample), bubbles)
        }
    }

    @Test fun inlineBackticksDoNotSuppressFollowingBracketAndStrippingDoesNotSplitParagraphs() {
        val afterInline = "这句里有 ```行内代码``` 不算围栏\n\n[偷瞄]\n\n后句"
        val parsed = requireNotNull(StickerBracketFallback.parse(afterInline, offer))
        assertEquals(peek, parsed.entry)
        assertEquals(
            listOf(ReplyPart("这句里有 ```行内代码``` 不算围栏", false), stickerPart, ReplyPart("后句", false)),
            parsed.parts
        )

        val singleLineCode = "```inline```\n\n[偷瞄]"
        val parsedAfterInline = requireNotNull(StickerBracketFallback.parse(singleLineCode, offer))
        assertEquals(peek, parsedAfterInline.entry)

        val (strippedInline, count) = StickerBracketFallback.stripBubbles("第一行\n[嘿嘿嘿]\n第二行", offer)
        assertEquals(1, count)
        assertEquals(listOf("第一行\n第二行"), strippedInline)

        val parsedExtra = requireNotNull(
            StickerBracketFallback.parse("开场\n\n[偷瞄]\n\n第一行\n[嘿嘿嘿]\n第二行", offer)
        )
        assertEquals(1, parsedExtra.strippedExtras)
        assertEquals(
            listOf(ReplyPart("开场", false), stickerPart, ReplyPart("第一行\n第二行", false)),
            parsedExtra.parts
        )
    }

    @Test fun longStickerLabelDoesNotShadowDistinctExact64CharLabel() {
        val prefix64 = "长".repeat(64)
        val longEntry = StickerEntry("id-long", "e".repeat(64), info, prefix64 + "尾巴", "manual", 1)
        val exact64 = StickerEntry("id-64", "f".repeat(64), info, prefix64, "manual", 1)
        val longOffer = requireNotNull(StickerCandidates.select(listOf(longEntry, exact64)))
        val matched = requireNotNull(StickerBracketFallback.parse("[$prefix64]", longOffer))
        assertEquals(exact64, matched.entry)
        val longOnly = requireNotNull(StickerCandidates.select(listOf(longEntry)))
        assertNull(StickerBracketFallback.parse("[$prefix64]", longOnly))
    }

    @Test fun stripsRedundantBracketsWhenToolAlreadySentASticker() {
        val prose = "盯着屏幕不敢眨眼的又是谁呀\n\n[嘿嘿嘿]\n\n好啦好啦\n\n[偷瞄]"
        val (bubbles, count) = StickerBracketFallback.stripBubbles(prose, offer)
        assertEquals(2, count)
        assertEquals(listOf("盯着屏幕不敢眨眼的又是谁呀", "好啦好啦"), bubbles)

        val ordered = listOf(
            ReplyPart("先说一句\n\n[偷瞄]", false),
            stickerPart,
            ReplyPart("[嘿嘿嘿]", false)
        )
        val (cleanedOrdered, orderedCount) = StickerBracketFallback.stripOrdered(ordered, offer)
        assertEquals(2, orderedCount)
        assertEquals(listOf(ReplyPart("先说一句", false), stickerPart), cleanedOrdered)
    }

    @Test fun stripOrderedPreservesTildeFenceAcrossSplitTextPartsAndStillStripsOutside() {
        val raw = """{"segments":[{"type":"text","text":"~~~text\n\n[偷瞄]\n\n~~~\n\n[嘿嘿嘿]"},{"type":"sticker","id":"S1"}]}"""
        val selection = requireNotNull(SendSticker.parse(raw, offer) { StickerSnapshot(it.hash, it.label, it.origin) })
        val (cleaned, stripped) = StickerBracketFallback.stripOrdered(selection.parts, offer)
        assertEquals(1, stripped)
        assertEquals(
            listOf(ReplyPart("~~~text", false), ReplyPart("[偷瞄]", false), ReplyPart("~~~", false), stickerPart),
            cleaned
        )
        assertEquals("~~~text\n\n[偷瞄]\n\n~~~", OrderedChatReply.body(cleaned))
    }

    @Test fun streamingPrefixHoldsRightBeforeFirstMatchedBracketOutsideCodeFence() {
        assertEquals(
            "第一句\n\n",
            StickerBracketFallback.streamingPrefix("第一句\n\n[偷瞄]\n\n第二句", offer)
        )
        assertEquals(
            "第一句\n",
            StickerBracketFallback.streamingPrefix("第一句\n[偷瞄]\n第二句\n\n", offer)
        )
        assertEquals(
            "",
            StickerBracketFallback.streamingPrefix("[偷瞄]\n\n第二句", offer)
        )
        assertEquals(
            "第一句\n\n[偷",
            StickerBracketFallback.streamingPrefix("第一句\n\n[偷", offer)
        )
        val afterFence = "```\n[偷瞄]\n```\n\n[嘿嘿嘿]\n\n尾句"
        assertEquals(
            "```\n[偷瞄]\n```\n\n",
            StickerBracketFallback.streamingPrefix(afterFence, offer)
        )
    }
}
