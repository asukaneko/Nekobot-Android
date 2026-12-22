package app.lianxu.independent

import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** 临时资料夹：30 分钟有效期、容量上限、跨角色与跨库隔离、换主体不套用、权限关闭即淘汰。 */
class ResearchDepotTest {
    @Test fun sharedCityAndYearDoNotMakeAnotherVenueACacheHit() {
        ResearchDepot.register(database, role, "search", 42L, 1L, "伦敦科学博物馆开放时间 2026",
            listOf(ResearchEvidence("Science Museum London 2026", "https://example.invalid/science",
                "Science Museum London", body = "London Science Museum opening times and last entry for 2026.")), now)
        assertTrue(ResearchDepot.reuse(database, role, "Natural History Museum London opening times Saturday 2026", "search", now).isEmpty())
    }

    private var now = 1_700_000_000_000L
    private val database = "lianxu.db"
    private val role = "star"

    private fun evidence(url: String, text: String, layer: String = "网页正文") =
        ResearchEvidence("河边书店公告", url, "$layer：$text", body = text, layer = layer)

    private fun store(question: String = "周六晚上能入场吗", at: Long = now, url: String = "https://example.invalid/a") =
        ResearchDepot.register(database, role, "search", 42L, 1L, question, listOf(evidence(url, LONG)), at)

    private val LONG = buildString {
        append("入场须知：周六晚上营业到二十一点。\n\n")
        append("检票安排：周六晚上停止检票的时间是二十点三十分。\n\n")
        append("摄影规定：馆内可以拍照，不能使用三脚架，也不能开闪光灯。")
    }

    @Before fun setUp() {
        ResearchDepot.purge()
        ResearchDepot.clock = { now }
    }

    @After fun tearDown() {
        ResearchDepot.purge()
        ResearchDepot.clock = { System.currentTimeMillis() }
    }

    @Test fun materialKeepsFullOriginalButCardsOnlySeeTheShortExcerpt() {
        val material = store().single()
        assertEquals("M1", material.id)
        assertTrue(material.article.length > 60)
        assertTrue(material.evidence().excerpt.length <= 1200)
        // 原文不进 JSON：正文不会被写进 SQLite 的证据列。
        val json = JSONObject(material.evidence().json().toString())
        assertFalse(json.has("body"))
        assertFalse(json.has("images"))
        assertTrue(json.has("url"))
    }

    @Test fun sameShortIdSurvivesOtherRolesAndNewQuestions() {
        val first = store().single()
        val second = ResearchDepot.register(database, "other", "search", 50L, 1L, "下雨吗", listOf(evidence(first.url, "晴天")), now).single()
        assertEquals("M1", second.id)
        assertEquals(first, ResearchDepot.find(database,role,"M1"))
        val again = ResearchDepot.register(database, role, "search", 51L, 1L, "能拍照吗", listOf(evidence(first.url, LONG)), now).single()
        ResearchDepot.clearSource(database, role, 42L)
        assertEquals(again, ResearchDepot.find(database,role,again.id))
        ResearchDepot.clearScope(database,role)
        assertEquals(second, ResearchDepot.find(database,"other","M1"))
    }

    @Test fun thirtyMinuteBoundaryReleasesTheMaterial() {
        store(at = now)
        now += 29 * 60 * 1000L
        assertEquals(1, ResearchDepot.materials(database, role).size)
        now += 60 * 1000L
        assertEquals(0, ResearchDepot.materials(database, role).size)
        assertNull(ResearchDepot.find(database, role, "M1"))
    }

    @Test fun capacityDropsTheOldestFirst() {
        repeat(ResearchDepot.MAX_MATERIALS + 3) { index ->
            val material = ResearchDepot.register(
                database, role, "search", index.toLong(), 1L, "第$index 次查询",
                listOf(evidence("https://example.invalid/$index", "第 $index 份正文，周六营业到二十一点。")),
                at = now + index,
            )
            assertTrue(material.isNotEmpty())
        }
        val kept = ResearchDepot.materials(database, role)
        assertEquals(ResearchDepot.MAX_MATERIALS, kept.size)
        assertEquals("M4", kept.first().id)
        assertTrue(ResearchDepot.chars() <= ResearchDepot.MAX_CHARS)
    }

    @Test fun otherRoleOrOtherDatabaseNeverSeesTheseMaterials() {
        store()
        assertTrue(ResearchDepot.materials(database, "other-role").isEmpty())
        assertTrue(ResearchDepot.materials("another.db", role).isEmpty())
        assertTrue(ResearchDepot.reuse("another.db", role, "周六晚上能入场吗", "search").isEmpty())
        assertTrue(ResearchDepot.reuse(database, "other-role", "周六晚上能入场吗", "search").isEmpty())
    }

    @Test fun followUpInTheSameTopicReusesLocallyWithAdjacentContext() {
        store()
        val reuse = ResearchDepot.reuse(database, role, "那能拍照吗", "search")
        assertEquals(1, reuse.size)
        assertTrue(reuse.first().matched)
        assertTrue(reuse.first().hits.any { it.text.contains("三脚架") })
    }

    @Test fun switchingToAnotherSubjectDoesNotBorrowTheOldMaterial() {
        store()
        assertTrue(ResearchDepot.reuse(database, role, "换成另一家书店周五几点关门", "search").isEmpty())
        // 换角色也拿不到。
        assertTrue(ResearchDepot.reuse(database, "another", "换一家书店", "search").isEmpty())
    }

    @Test fun openingHoursAndWeekdayDoNotConnectDifferentMuseums() {
        ResearchDepot.register(database, role, "search", 41L, 1L, "北京故宫博物院淡季周一开放时间",
            listOf(ResearchEvidence("故宫的开放时间是什么？", "https://example.invalid/a",
                "故宫开放时间", body = "博物馆周一闭馆。周二晚场可入场。国博在附近。", layer = "网页正文")), now)
        listOf("中国国家博物馆 周一是否闭馆 开放时间", "中国国家博物馆周一是否闭馆 开放时间",
            "国博周一闭馆吗", "那国博周一呢", "北京天文馆周一开放时间", "再查一下故宫周一开放时间").forEach {
            assertTrue(it, ResearchDepot.reuse(database, role, it, "search").isEmpty())
        }
        assertEquals(1, ResearchDepot.reuse(database, role, "故宫周二晚场能入场吗", "search").size)
    }

    @Test fun searchSnippetsCannotStandInForReadPages() {
        ResearchDepot.register(database, role, "search", 43L, 1L, "场馆入场",
            listOf(evidence("https://example.invalid/snippet", "请看公告中的拍照规定。", "搜索结果")), now)
        assertTrue(ResearchDepot.reuse(database, role, "那能拍照吗", "search").isEmpty())
    }

    @Test fun cityAloneIsNotAReferenceAndTicketsCanUseAReadPage() {
        val url = "https://example.invalid/fees"
        ResearchDepot.register(database, role, "search", 47L, 1L, "北京故宫博物院开放时间",
            listOf(ResearchEvidence("故宫公告", url, "公告", body = "北京故宫博物院门票分淡季和旺季。几点闭馆见公告。")), now)
        assertTrue(ResearchDepot.reuse(database, role, "北京几点天黑", "search").isEmpty())
        assertEquals(1, ResearchDepot.reuse(database, role, "故宫门票多少钱", "search").size)
    }

    @Test fun aGenericOpeningTimeCannotStandInForAnUnrelatedSubjectAfterTheQuestionWord() {
        ResearchDepot.register(database, role, "search", 51L, 1L, "故宫周末开放时间",
            listOf(ResearchEvidence("故宫公告", "https://palace.example/time", "公告",
                body = "周末开放，馆内可以拍照。开放时间见公告。")), now)
        val m = ResearchDepot.materials(database, role, at = now).single()
        assertFalse(ResearchDepot.canAnswer(m, "周末有哪些公园开放"))
        assertTrue(ResearchDepot.reuse(database, role, "哪些公园周末开放", "search").isEmpty())
        assertEquals(1, ResearchDepot.reuse(database, role, "那能拍照吗", "search").size)
    }

    @Test fun seasonIsADetailOfTheQuestionAndNotPartOfTheMuseumName() {
        ResearchDepot.register(database, role, "search", 44L, 1L, "北京故宫博物院 开放时间",
            listOf(ResearchEvidence("故宫博物院参观须知", "https://example.invalid/notice", "参观须知",
                body = "故宫博物院淡季下午三点半停止入馆。周一闭馆。")), now)
        assertEquals(1, ResearchDepot.reuse(database, role, "请查一下故宫博物院淡季几点停止入馆？", "search").size)
        assertTrue(ResearchDepot.reuse(database, role, "国博淡季几点停止入馆", "search").isEmpty())
        assertTrue(ResearchDepot.reuse(database, role, "故宫博物院旺季几点停止入馆", "search").isEmpty())
    }

    @Test fun mixedLanguageNamesAndPlaceNamesInTimeQuestionsStaySeparate() {
        ResearchDepot.register(database, role, "search", 52L, 1L, "A展馆周末开放时间",
            listOf(ResearchEvidence("A展馆公告", "https://example.invalid/a", "公告",
                body = "A展馆周末开放时间为九点至十七点，周五开放时间相同。")), now)
        assertTrue(ResearchDepot.reuse(database, role, "B展馆周末开放时间", "search").isEmpty())
        assertTrue(ResearchDepot.reuse(database, role, "周五B展馆开放时间", "search").isEmpty())
        assertEquals(1, ResearchDepot.reuse(database, role, "A展馆周五开放时间", "search").size)
    }

    @Test fun overlappingPlaceAndHoursDoNotProveSharedSubject() {
        ResearchDepot.register(database, role, "search", 47L, 1L, "北京故宫博物院开放时间",
            listOf(ResearchEvidence("故宫开放时间", "https://example.invalid/hours", "公告",
                body = "北京故宫博物院周末开放时间。故宫门票提前预约。")), now)
        listOf("北京周末开放哪些公园", "北京周末公园开放时间", "北京周末哪家书店开放").forEach {
            assertTrue(it, ResearchDepot.reuse(database, role, it, "search").isEmpty())
        }
    }

    @Test fun explicitlyNamedEarlierSubjectIsStillAvailableLocally() {
        ResearchDepot.register(database, role, "search", 47L, 1L, "北京故宫博物院开放时间",
            listOf(ResearchEvidence("故宫参观公告", "https://example.invalid/palace", "公告",
                body = "北京故宫博物院周末开放时间。故宫门票提前预约。")), now)
        ResearchDepot.register(database, role, "search", 49L, 1L, "中国国家博物馆开放时间",
            listOf(ResearchEvidence("国博开放时间", "https://example.invalid/new", "公告",
                body = "国博周末开放时间。门票免费。")), now)
        assertEquals(listOf(47L), ResearchDepot.reuse(database, role, "故宫门票多少钱", "search").map { it.material.sourceId })
        assertEquals(listOf(49L), ResearchDepot.reuse(database, role, "那门票呢", "search").map { it.material.sourceId })
    }

    @Test fun vagueFollowUpOnlyUsesTheLatestSourceEvenWhenOlderRequestFinishesLater() {
        ResearchDepot.register(database, role, "search", 51L, 1L, "河边书店开门吗",
            listOf(evidence("https://example.invalid/new", "本店可以拍照。")), now)
        now += 1000
        ResearchDepot.register(database, role, "search", 46L, 1L, "旧馆开放吗",
            listOf(ResearchEvidence("旧馆公告", "https://example.invalid/old", "展厅规定", body = "展厅严禁拍照。")), now)
        assertEquals(listOf(51L), ResearchDepot.reuse(database, role, "那能拍照吗", "search").map { it.material.sourceId })
    }

    @Test fun sameDomainDifferentPathCannotBorrowPage() {
        val one = "https://example.invalid/news/blue"
        val two = "https://example.invalid/news/green"
        ResearchDepot.register(database, role, "read", 50L, 1L, one,
            listOf(evidence(one, "blue or green, see https://example.invalid/news/green")), now)
        assertTrue(ResearchDepot.reuse(database, role, two, "read").isEmpty())
        assertEquals(1, ResearchDepot.reuse(database, role, one, "read").size)
    }

    @Test fun authoritySwitchAndDeletedSourceBothEvictImmediately() {
        store()
        assertTrue(ResearchDepot.reuse(database, role, "那能拍照吗", "search") { false }.isEmpty())
        ResearchDepot.clearSource(database, role, 42L)
        assertTrue(ResearchDepot.materials(database, role).isEmpty())
        store()
        ResearchDepot.clearBackend("search")
        assertTrue(ResearchDepot.materials(database, role).isEmpty())
        store()
        ResearchDepot.clearRole(role)
        assertEquals(0, ResearchDepot.size())
    }

    @Test fun sameUrlWithTheSameBodyIsNotStoredTwice() {
        val first = store().single()
        val again = ResearchDepot.register(
            database, role, "search", 42L, 1L, "周六晚上能入场吗",
            listOf(evidence("https://example.invalid/a", LONG)), at = now + 1000,
        ).single()
        assertEquals(first.id, again.id)
        assertEquals(1, ResearchDepot.materials(database, role).size)
    }

    @Test fun restartMeansEmptyBecauseNothingIsPersisted() {
        store()
        assertNotNull(ResearchDepot.find(database, role, "M1"))
        ResearchDepot.purge()
        assertNull(ResearchDepot.find(database, role, "M1"))
        assertTrue(ResearchDepot.materials(database, role).isEmpty())
    }

    /** 官网正文里的一句话：本馆允许带狗入内，17时停止入馆。后面两问都要能回到它。 */
    private val DOGS = "本馆允许带狗入内，17时停止入馆。"

    private fun storeNotice(question: String = "青云馆参观须知", source: Long = 61L) =
        ResearchDepot.register(database, role, "search", source, 1L, question,
            listOf(ResearchEvidence("参观须知", "https://example.invalid/notice", "网页正文：$DOGS",
                body = DOGS, layer = "网页正文")), now).single()

    @Test fun questionsAboutDetailsNeedTheWholeFactOrTheNamedVenue() {
        val material = ResearchDepot.register(database, role, "search", 67L, 1L, "故宫博物院开放时间",
            listOf(ResearchEvidence("故宫博物院参观须知", "https://example.invalid/guide", "公告",
                body = "本馆有学生票优惠。东侧有餐厅，免费寄存。国博在附近。")), now).single()
        for (q in listOf("那学生票有优惠吗？", "那里面有餐厅吗？", "故宫有学生票优惠吗？", "那是免费的吗？", "免费吗？")) {
            assertTrue(q, ResearchDepot.canAnswer(material, q))
            assertEquals(q, 1, ResearchDepot.reuse(database, role, q, "search").size)
        }
        for (q in listOf("国博有餐厅吗？", "那国博有餐厅吗？", "那学生票有赠品吗？", "那里面有影院吗？", "再查故宫有学生票优惠吗")) {
            assertTrue(q, ResearchDepot.reuse(database, role, q, "search").isEmpty())
        }
        assertFalse(ResearchDepot.namesTopic(material, "那学生票有优惠吗？"))
        assertTrue(ResearchDepot.namesTopic(material, "故宫有学生票优惠吗？"))
    }

    @Test fun officialSiteWordingInAFollowUpStillReachesThePageAlreadyRead() {
        storeNotice()
        // 「官网上写」「一下馆里现在」都是指向这份材料的说法，不是另一家的名字。
        val stop = ResearchDepot.reuse(database, role, "那官网上写几点停止入馆？", "search")
        assertEquals(1, stop.size)
        assertTrue(stop.first().matched)
        assertTrue(stop.first().hits.any { it.text.contains("17时停止入馆") })
        val dog = ResearchDepot.reuse(database, role, "请问一下馆里现在能带狗吗", "search")
        assertEquals(1, dog.size)
        assertTrue(dog.first().hits.any { it.text.contains("允许带狗入内") })
    }

    @Test fun summarisedPhrasesStillHitTheSentenceThatAnswersThem() {
        // 概括成短语来问、不重复“官网/馆里”的说法：修复前后都命中，防止改动把口子收得过窄。
        storeNotice()
        val stop = ResearchDepot.reuse(database, role, "几点停止入馆", "search")
        assertEquals(1, stop.size)
        assertTrue(stop.first().hits.any { it.word.isNotEmpty() && DOGS.contains(it.word, true) })
        val dog = ResearchDepot.reuse(database, role, "能带狗吗", "search")
        assertEquals(1, dog.size)
        assertTrue(dog.first().hits.any { it.word.isNotEmpty() && DOGS.contains(it.word, true) })
    }

    @Test fun anotherVenueAParkARefreshOrAForeignModelStillRefusesThePage() {
        storeNotice()
        listOf(
            "华山博物馆几点停止入馆？",
            "那另一家馆几点停止入馆",
            "城市公园几点关门",
            "城市公园能带狗吗",
            "那城市公园能带狗吗",
            "重新查一下官网几点停止入馆",
            "再查一下官网上写几点停止入馆",
            "HC-2500 几点停止入馆",
            "Lake Hall opening hours",
        ).forEach { assertTrue(it, ResearchDepot.reuse(database, role, it, "search").isEmpty()) }
    }
}
