package app.lianxu.independent

import org.junit.Assert.*
import org.junit.Test

/** Emoji 目录：8 个分类（全部 + 7 个主题）、单类无重复、全量去重 >= 400，24 枚常见表情原样打头。 */
class StickerEmojiCatalogTest {
    private val curatedCommon=listOf(
        "😊","😂","🤭","😌","😴","🥺","😭","😳","🤔","😅","😉","🙂",
        "😋","🤗","😢","😍","😘","😄","😃","😆","🥰","😎","🙈","🙏"
    )
    private val namedEmojis=EmojiCategories.drop(1).flatMap{it.second}

    @Test fun curatedCommonKeepsExact24HeadlinersAndLeadsAllCategory(){
        assertEquals(curatedCommon,EmojiCuratedCommon)
        assertEquals(24,EmojiCuratedCommon.size)
        assertEquals("全部",EmojiCategories.first().first)
        assertEquals(EmojiAll,EmojiCategories.first().second)
        assertEquals(curatedCommon,EmojiAll.take(24))
        assertTrue("🙈" in EmojiAll)
        assertEquals((EmojiCuratedCommon+namedEmojis).distinct(),EmojiAll)
    }

    @Test fun eightCategoriesKeepStableOrderAndHaveNoDuplicatesInsideEachCategory(){
        assertEquals(listOf("全部","情绪","亲密","日常","手势","萌宠","美食","符号"),EmojiCategories.map{it.first})
        for((name,items) in EmojiCategories){
            assertTrue("$name must not be empty",items.isNotEmpty())
            assertEquals("$name contains duplicates",items.size,items.distinct().size)
            assertTrue("$name should be expanded",items.all{it.isNotBlank()&&it.none{c->c.isWhitespace()||c.isISOControl()}})
        }
    }

    @Test fun deduplicatedCatalogReachesAtLeastFourHundredEmoji(){
        val unique=EmojiCategories.flatMap{it.second}.toSet()
        assertTrue("total deduplicated emoji must be >= 400, was ${unique.size}",unique.size>=400)
        assertEquals("EmojiAll must be the deduplicated catalog",unique,EmojiAll.toSet())
        assertEquals(EmojiAll.size,EmojiAll.distinct().size)
        // Top five categories stay first; the three new daily categories follow in order.
        assertTrue(EmojiCategories[5].second.size>=60)
        assertTrue(EmojiCategories[6].second.size>=60)
        assertTrue(EmojiCategories[7].second.size>=60)
    }
}
