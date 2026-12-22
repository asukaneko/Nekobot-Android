package app.lianxu.independent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 一万字以上的公开正文：分页、翻页到底、按词定位、预算内保留后段关键信息。 */
class ResearchArticleTest {
    /** 前段只写闭馆时间，把「停止检票」放在长文后半段，模拟摘要与正文不一致的公告。 */
    private val notice = buildString {
        append("河边书店周末开放公告\n\n")
        repeat(160) { index ->
            append("第").append(index + 1).append("段：周末读者较多，馆内保持安静，请按序入场，二楼旧书区照常开放。\n\n")
        }
        append("入场须知：周六晚上营业到二十一点，二十一点闭馆。")
        append("周六晚上停止检票的时间是二十点三十分，二十点三十分之后不再检票。\n\n")
        repeat(160) { index ->
            append("第").append(index + 161).append("段：二楼旧书区照常开放，摄影请关闭闪光灯，注意脚下台阶。\n\n")
        }
        append("摄影规定：馆内可以拍照，不能使用三脚架，也不能开闪光灯。")
    }

    private val article = ResearchArticle("河边书店公告", "https://example.invalid/notice", notice)

    @Test fun longArticleIsPagedAndTheLastPageSaysThereIsNoMore() {
        assertTrue("length=${article.length}", article.length > 10_000)
        assertTrue("pages=${article.pageCount}", article.pageCount > 3)
        val first = requireNotNull(article.page(0))
        assertTrue(first.hasMore)
        assertEquals(1, first.index + 1)
        val last = requireNotNull(article.page(article.pageCount - 1))
        assertFalse(last.hasMore)
        assertEquals(article.pageCount, last.total)
        assertNull(article.page(article.pageCount))
        // 每一页都不超过一页的容量，拼起来覆盖到正文最后一句。
        assertTrue(article.pages.all { it.length <= ResearchArticle.PAGE_CHARS + 1 })
        assertTrue(last.text.contains("不能使用三脚架"))
    }

    @Test fun summaryHeadMissesTheLateDetailThatLocateAndFocusDoFind() {
        assertTrue(article.length > 1_200)
        val head = article.head(600)
        assertTrue(head.startsWith("河边书店周末开放公告"))
        assertFalse("head=$head", head.contains("停止检票"))

        val hits = article.locate(listOf("停止检票"))
        assertEquals(1, hits.size)
        assertTrue(hits.first().text.contains("二十点三十分"))
        assertTrue(hits.first().text.contains("不再检票"))

        val focused = article.focus(listOf("停止检票"), 800)
        assertTrue(focused.contains("二十点三十分"))
        assertTrue(focused.length <= 800)
    }

    @Test fun synonymsAcrossPagesAllLocateWithNeighbouringContext() {
        val hits = article.locate(listOf("拍照", "相机", "三脚架"))
        assertFalse(hits.isEmpty())
        assertTrue(hits.any { it.text.contains("三脚架") })
        assertTrue(hits.all { it.text.length < article.length })
        // 命中词前后都留了上下文，不是只有孤零零一个词。
        assertTrue(hits.first().text.length > 20)
    }

    @Test fun emptyOrUnknownWordsReturnNothingInsteadOfFailing() {
        assertTrue(article.locate(emptyList()).isEmpty())
        assertTrue(article.locate(listOf("   ")).isEmpty())
        assertTrue(article.locate(listOf("量子对撞机")).isEmpty())
        // 读不到词也能读原文。
        assertTrue(article.focus(emptyList(), 400).isNotEmpty())
        assertTrue(article.head(200).isNotEmpty())
    }

    @Test fun shortArticleFitsInOnePageAndFocusReturnsItWhole() {
        val short = ResearchArticle("短公告", "https://example.invalid/short", "周六开门到二十一点。")
        assertEquals(1, short.pageCount)
        val page = requireNotNull(short.page(0))
        assertFalse(page.hasMore)
        assertEquals("周六开门到二十一点。", short.focus(emptyList(), 500))
        assertEquals("周六开门到二十一点。", short.head(500))
    }

    @Test fun termsKeepLatinNumbersAndChinesePiecesWithoutFunctionWords() {
        val terms = ResearchArticle.terms("请问周六 21:30 的 last order 还能入场吗？")
        assertTrue(terms.any { it == "21" || it == "30" || it == "last" })
        assertTrue(terms.any { it.length >= 2 })
        assertFalse(terms.contains("请问"))
    }

    @Test fun rareRuleBuriedNearEndOfOneLongParagraphReachesReply() {
        val body = "City museum London visitor information. ".repeat(450) +
            "Photography: a tripod requires written permission. " + "Tickets and tours. ".repeat(50)
        val article = ResearchArticle("Visitor policy", "https://example.invalid/visit", body)
        val text = article.focus(ResearchArticle.terms("City museum London photography tripod"), 900)
        assertTrue(text.contains("tripod requires written permission"))
        assertTrue(article.locate(listOf("museum", "photography", "tripod")).any { "tripod requires" in it.text })
        assertTrue(text.length <= 900)
    }

    @Test fun focusPrefersParagraphsWithNumbersAndKeepsOriginalOrder() {
        val text = buildString {
            repeat(20) { append("闲话段落 ").append(it).append("：这一带风景不错，随便走走。\n\n") }
            append("票价说明：成人票三十元，学生票十五元，一米二以下儿童免票。\n\n")
            repeat(20) { append("另一段闲话 ").append(it).append("：附近还有几家咖啡馆。\n\n") }
        }
        val article = ResearchArticle("票价", "https://example.invalid/price", text)
        val focused = article.focus(listOf("票价"), 200)
        assertTrue("focused=$focused", focused.contains("成人票三十元"))
        assertNotNull(article.page(article.pageCount - 1))
    }
}
