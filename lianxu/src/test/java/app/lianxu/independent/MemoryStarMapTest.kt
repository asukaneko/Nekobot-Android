package app.lianxu.independent

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/** Pure offline algorithm tests for the v2.0.6 memory star map (synthetic vectors only). */
class MemoryStarMapTest {
    private fun memory(
        id: String,
        category: MemoryCategory = MemoryCategory.STATE_FACT,
        core: Boolean = false,
        tags: List<String> = emptyList()
    ) = StoredMemory(id, "a", category, "synthetic memory $id", manual = true, core = core, about = MemoryAbout.USER, tags = tags)

    private fun node(id: String, raw: DoubleArray, category: MemoryCategory = MemoryCategory.STATE_FACT,
                     core: Boolean = false, tags: List<String> = emptyList()) =
        StarMapLightNode(memory(id, category, core, tags), raw.size, projectStarVector(raw))

    private fun assemble(
        nodes: List<StarMapLightNode>,
        raw: Map<String, DoubleArray>,
        indexable: Int = nodes.size
    ): StarMapLoadResult = runBlocking {
        assembleStarMap("a", nodes, indexable, "signature-1", "stamp-1") { pageNodes ->
            pageNodes.mapNotNull { n -> raw[n.id]?.let { n.id to it } }.toMap()
        }
    }

    private fun ready(result: StarMapLoadResult): StarMapBook {
        assertTrue("expected Ready but was $result", result is StarMapLoadResult.Ready)
        return (result as StarMapLoadResult.Ready).book
    }

    @Test fun fewerThanThreeStarsIsInsufficientAndThreeToTwentyEightIsOnePage() {
        val two = (0 until 2).map { i -> "id-$i" to doubleArrayOf(1.0, i * .2) }
        val ins = assemble(two.map { node(it.first, it.second) }, two.toMap(), indexable = 4)
        assertEquals(StarMapLoadResult.Insufficient(2, 4, "signature-1", "stamp-1"), ins)

        for (count in listOf(3, 28)) {
            val rows = (0 until count).map { i ->
                val angle = i * 2.0 * PI / count
                "id-${i.toString().padStart(2, '0')}" to doubleArrayOf(cos(angle), sin(angle), (i % 3) * .1)
            }
            val book = ready(assemble(rows.map { node(it.first, it.second) }, rows.toMap()))
            assertEquals(1, book.pages.size)
            assertEquals(count, book.pages.single().stars.size)
            assertEquals(rows.map { it.first }.sorted(), book.pages.single().stars.map { it.memoryId }.sorted())
        }
    }

    @Test fun ninetyAndTwoHundredSixtyStarsUseBalancedDeterministicPages() {
        fun fixture(count: Int): Pair<List<StarMapLightNode>, Map<String, DoubleArray>> {
            val rows = (0 until count).map { i ->
                val angle = i * .31 + (i % 7) * .17
                val v = doubleArrayOf(cos(angle), sin(angle), cos(angle * 1.7), sin(angle * .8))
                "m-${i.toString().padStart(4, '0')}" to v
            }
            return rows.map { node(it.first, it.second) } to rows.toMap()
        }
        for (count in listOf(90, 260)) {
            val (nodes, raw) = fixture(count)
            val first = ready(assemble(nodes, raw))
            val second = ready(assemble(nodes.shuffled(java.util.Random(7)), raw))
            assertEquals("same input must be deterministic", first, second)
            val expectedPages = (count + STAR_MAP_MAX_STARS - 1) / STAR_MAP_MAX_STARS
            assertEquals(expectedPages, first.pages.size)
            val sizes = first.pages.map { it.stars.size }
            assertTrue("each page <=28: $sizes", sizes.all { it in 1..STAR_MAP_MAX_STARS })
            assertTrue("balanced sizes: $sizes", sizes.maxOrNull()!! - sizes.minOrNull()!! <= 1)
            val ids = first.pages.flatMap { p -> p.stars.map { it.memoryId } }
            assertEquals("no star lost or duplicated", count, ids.size)
            assertEquals(count, ids.toSet().size)
            assertEquals((0 until count).map { "m-${it.toString().padStart(4, '0')}" }.toSet(), ids.toSet())
        }
    }

    @Test fun degenerateInvalidAndMixedDimensionVectorsNeverCreateFakeLinks() {
        assertNull(projectStarVector(DoubleArray(8)))
        assertNull(projectStarVector(doubleArrayOf(1.0, Double.NaN, 2.0)))
        assertNull(projectStarVector(doubleArrayOf(1.0, Double.POSITIVE_INFINITY)))
        assertNull(projectStarVector(doubleArrayOf(1.0, Double.NEGATIVE_INFINITY)))

        val invalidRaw = mapOf(
            "zero" to DoubleArray(4),
            "nan" to doubleArrayOf(Double.NaN, 1.0, 0.0, 2.0),
            "inf" to doubleArrayOf(Double.POSITIVE_INFINITY, 1.0, 0.0, 2.0),
            "missing" to doubleArrayOf(1.0, 0.0, 0.0, 0.0)
        )
        val invalidNodes = listOf(
            StarMapLightNode(memory("zero"), 4, null),
            StarMapLightNode(memory("nan"), 4, null),
            StarMapLightNode(memory("inf"), 4, null),
            StarMapLightNode(memory("missing"), 4, null)
        )
        val invalidBook = ready(assemble(invalidNodes, invalidRaw))
        val invalidStars = invalidBook.pages.single().stars
        assertEquals(4, invalidStars.size)
        assertTrue("invalid/degenerate nodes must not draw links", invalidStars.all { it.neighborIds.isEmpty() })
        assertTrue(invalidStars.all { it.x.isFinite() && it.y.isFinite() })
        assertTrue(invalidStars.all { it.x in STAR_MAP_X_MIN..STAR_MAP_X_MAX && it.y in STAR_MAP_Y_MIN..STAR_MAP_Y_MAX })

        val constant = doubleArrayOf(1.0, 0.0, 0.0, 0.0)
        val constantNodes = (0 until 4).map { node("const-$it", constant) }
        val constantBook = ready(assemble(constantNodes, (0 until 4).associate { "const-$it" to constant }))
        assertTrue(constantBook.pages.flatMap { it.stars }.all { it.neighborIds.isEmpty() })

        val mixed = mapOf(
            "d2a" to doubleArrayOf(1.0, 0.0),
            "d2b" to doubleArrayOf(.8, .6),
            "d4a" to doubleArrayOf(1.0, 0.0, 0.0, 0.0),
            "d4b" to doubleArrayOf(.8, .6, 0.0, 0.0)
        )
        val mixedNodes = mixed.map { (id, raw) -> node(id, raw) }
        val mixedBook = ready(assemble(mixedNodes, mixed))
        assertEquals(2, mixedBook.pages.size)
        val idsByDimension = setOf(setOf("d2a", "d2b"), setOf("d4a", "d4b"))
        mixedBook.pages.forEach { page ->
            val pageIds = page.stars.map { it.memoryId }.toSet()
            assertTrue("a page must stay in one dimension: $pageIds", pageIds in idsByDimension)
            page.stars.forEach { star ->
                assertTrue(star.neighborIds.all { it in pageIds })
            }
        }
        val allMixedIds = mixedBook.pages.flatMap { p -> p.stars.map { it.memoryId } }.toSet()
        assertEquals(mixed.keys, allMixedIds)
    }

    @Test fun neighborsUseRawCosineThresholdStableOrderAndAtMostFour() {
        val raw = linkedMapOf(
            "a" to doubleArrayOf(1.0, 0.0),
            "b" to doubleArrayOf(1.0, 0.0),
            "b0" to doubleArrayOf(1.0, 0.0),
            "c" to doubleArrayOf(.8, .6),          // .80
            "d" to doubleArrayOf(.6, .8),          // .60
            "e" to doubleArrayOf(.5, sqrt(.75)),   // .50 -> excluded
            "f" to doubleArrayOf(0.0, 1.0)         // .00 -> excluded
        )
        val nodes = raw.map { (id, vector) -> node(id, vector) }
        val book = ready(assemble(nodes, raw))
        val stars = book.pages.single().stars.associateBy { it.memoryId }
        val rawLinks = starMapNeighborIds(nodes, raw)
        assertEquals(listOf("b", "b0", "c", "d"), stars.getValue("a").neighborIds)
        assertEquals(listOf("b", "b0", "c", "d"), rawLinks.getValue("a"))
        assertTrue("exact score .55 or more only", stars.getValue("a").neighborIds.none { it == "e" || it == "f" })
        assertTrue("every page list must stay at most 4", stars.values.all { it.neighborIds.size <= STAR_MAP_MAX_NEIGHBORS })
        assertTrue("e has score .5 with a and must not link to a", "a" !in rawLinks.getValue("e"))
        assertTrue("f is orthogonal and must not link to a", rawLinks.getValue("f").none { it == "a" })
    }

    @Test fun safeSlotPlacementKeepsEveryPagePairAboveMinimumDistance() {
        val rows = (0 until 28).map { i ->
            val angle = i * 2.0 * PI / 28
            "star-${i.toString().padStart(2, '0')}" to doubleArrayOf(cos(angle), sin(angle), (i % 5) * .07)
        }
        val book = ready(assemble(rows.map { node(it.first, it.second) }, rows.toMap()))
        val stars = book.pages.single().stars
        assertEquals(28, stars.size)
        assertTrue(stars.all { it.x in STAR_MAP_X_MIN..STAR_MAP_X_MAX && it.y in STAR_MAP_Y_MIN..STAR_MAP_Y_MAX })
        var minimum = Float.POSITIVE_INFINITY
        for (i in stars.indices) for (j in i + 1 until stars.size) {
            minimum = minOf(minimum, hypot(stars[i].x - stars[j].x, stars[i].y - stars[j].y))
        }
        assertTrue("minimum distance $minimum must exceed $STAR_MAP_MIN_SAFE_DISTANCE", minimum > STAR_MAP_MIN_SAFE_DISTANCE)
    }

    @Test fun offlinePageTitlesUseDedupedTagFrequencyThenModernThenOldFallbackAndDisambiguate() {
        fun vector(i: Int) = doubleArrayOf(cos(i * .4), sin(i * .4), .1 * i)
        val tagNodes = listOf(
            node("t1", vector(1), tags = listOf("night", "night", "stars")),
            node("t2", vector(2), tags = listOf("night")),
            node("t3", vector(3), tags = listOf("calm"))
        )
        assertEquals("night · calm", ready(assemble(tagNodes, tagNodes.associate { it.id to rawOf(it.id) })).pages.single().title)

        val modernNodes = listOf(
            node("m1", vector(1), MemoryCategory.EXPERIENCE_MEMORY),
            node("m2", vector(2), MemoryCategory.EXPERIENCE_MEMORY),
            node("m3", vector(3), MemoryCategory.STATE_FACT)
        )
        assertEquals("经历与回忆", ready(assemble(modernNodes, modernNodes.associate { it.id to rawOf(it.id) })).pages.single().title)

        val oldNodes = listOf(
            node("o1", vector(1), MemoryCategory.EXPERIENCE),
            node("o2", vector(2), MemoryCategory.PROMISE),
            node("o3", vector(3), MemoryCategory.UNRESOLVED)
        )
        assertEquals("往日回忆", ready(assemble(oldNodes, oldNodes.associate { it.id to rawOf(it.id) })).pages.single().title)

        val duplicateRows = (0 until 30).map { i ->
            val angle = i * 2.0 * PI / 30
            val raw = doubleArrayOf(cos(angle), sin(angle), .05 * i)
            "dup-${i.toString().padStart(2, '0')}" to raw to node("dup-${i.toString().padStart(2, '0')}", raw, tags = listOf("night"))
        }
        val duplicateNodes = duplicateRows.map { it.second }
        val duplicateRaw = duplicateRows.associate { it.second.id to it.first.second }
        val duplicateBook = ready(assemble(duplicateNodes, duplicateRaw))
        assertEquals(2, duplicateBook.pages.size)
        assertEquals(listOf("night（一）", "night（二）"), duplicateBook.pages.map { it.title })
    }

    private fun rawOf(id: String): DoubleArray = when (id) {
        "t1", "m1", "o1" -> doubleArrayOf(1.0, 0.0, .1)
        "t2", "m2", "o2" -> doubleArrayOf(.9, .3, .2)
        else -> doubleArrayOf(.7, .6, .3)
    }

    @Test fun starDepthIsFiniteInUnitRangeAndDeterministic(){
        val rows=(0 until 28).map { i ->
            val angle=i*2.0*PI/28
            val raw=doubleArrayOf(cos(angle),sin(angle),(i%5)*.07)
            Triple("z-${i.toString().padStart(2,'0')}",raw,i in setOf(0,7,27))
        }
        val nodes=rows.map{(id,raw,core)->node(id,raw,core=core)}
        val raw=rows.associate{(id,vector,_)->id to vector}
        val book=ready(assemble(nodes,raw))
        val again=ready(assemble(nodes.shuffled(java.util.Random(3)),raw))
        val stars=book.pages.single().stars
        assertEquals(28,stars.size)
        assertTrue("z must be finite and inside [-1,1]: "+stars.map{it.z},stars.all{it.z.isFinite()&&it.z in -1f..1f})
        assertEquals(book,again)
        assertTrue(stars.all{it.z in -1f..1f})
    }

    @Test fun multiPageSimilarNodesProduceCrossPageBridgesWithFinalDisambiguatedTitles(){
        val titles=disambiguateStarPageTitles(listOf("星海","星海"))
        assertEquals(listOf("星海（一）","星海（二）"),titles)
        val page0=listOf(
            node("a-near",doubleArrayOf(1.0,0.0)),
            node("a-far",doubleArrayOf(0.0,1.0))
        )
        val page1=listOf(
            node("b-near",doubleArrayOf(1.0,0.0)),
            node("b-far",doubleArrayOf(0.0,1.0))
        )
        val bridges=computeStarMapBridges(listOf(page0,page1),titles)
        val near=requireNotNull(bridges["a-near"])
        assertEquals(1,near.targetPageIndex)
        assertEquals("b-near",near.targetMemoryId)
        assertEquals("星海（二）",near.targetTitle)
        assertEquals("final disambiguated title",titles[near.targetPageIndex],near.targetTitle)
        // Every emitted bridge crosses pages and names the final title of the target page.
        for((source,bridge) in bridges){
            val sourcePage=if(source.startsWith("a-"))0 else 1
            assertNotEquals(sourcePage,bridge.targetPageIndex)
            assertEquals(titles[bridge.targetPageIndex],bridge.targetTitle)
            val targetPage=if(bridge.targetPageIndex==0)page0 else page1
            assertTrue(bridge.targetMemoryId in targetPage.map{it.id})
        }
        // A 30-star two-page book also carries only legal bridges (distinct page + matching final title).
        val rows=(0 until 30).map { i ->
            val angle=i*.055
            val raw=doubleArrayOf(cos(angle),sin(angle),.2)
            "bridge-${i.toString().padStart(2,'0')}" to raw
        }
        val book=ready(assemble(rows.map{(id,v)->node(id,v,tags=listOf("夜航"))},rows.toMap()))
        assertEquals(2,book.pages.size)
        assertEquals(listOf("夜航（一）","夜航（二）"),book.pages.map{it.title})
        val all=book.pages.flatMap{it.stars}
        assertTrue("some cross-page semantic bridges should exist",all.any{it.bridge!=null})
        for(page in book.pages) for(star in page.stars){
            val bridge=star.bridge?:continue
            assertNotEquals("bridge must cross pages",page.index,bridge.targetPageIndex)
            assertEquals("bridge title must be the final disambiguated page title",book.pages[bridge.targetPageIndex].title,bridge.targetTitle)
            assertTrue("bridge target must exist on target page",book.pages[bridge.targetPageIndex].stars.any{it.memoryId==bridge.targetMemoryId})
        }
    }

    @Test fun constantAndDegenerateVectorsNeverInventBridges(){
        val titles=listOf("恒定甲","恒定乙")
        val constant=doubleArrayOf(1.0,0.0,0.0)
        val constantPages=listOf(
            listOf(node("c0",constant),node("c1",constant)),
            listOf(node("c2",constant),node("c3",constant))
        )
        assertTrue("all-identical direction must not fabricate bridges",computeStarMapBridges(constantPages,titles).isEmpty())

        val degenerateNodes=(0 until 30).map{i->StarMapLightNode(memory("deg-$i"),3,null)}
        val degenerateBook=ready(assemble(degenerateNodes,emptyMap()))
        assertEquals(2,degenerateBook.pages.size)
        val degenerateStars=degenerateBook.pages.flatMap{it.stars}
        assertEquals(30,degenerateStars.size)
        assertTrue("degenerate stars never invent bridges",degenerateStars.all{it.bridge==null})
        assertTrue(degenerateStars.all{it.z.isFinite()&&it.z in -1f..1f})

        val constantBook=ready(assemble((0 until 30).map{i->node("const-$i",constant)}.toList(),(0 until 30).associate{"const-$it" to constant}))
        assertEquals(2,constantBook.pages.size)
        assertTrue("constant identical vectors never invent bridges",constantBook.pages.flatMap{it.stars}.all{it.bridge==null})
    }

    @Test fun signatureChangesWithCoreCategoryTagsAndVersion() {
        val base = listOf(
            StarMapSignatureRow("b", 1, "fp-b", false, MemoryCategory.STATE_FACT, listOf("x")),
            StarMapSignatureRow("a", 1, "fp-a", false, MemoryCategory.STATE_FACT, listOf("x"))
        )
        val reversed = base.reversed().map { it.copy(tags = it.tags.reversed()) }
        assertEquals(starMapSignature(base), starMapSignature(reversed))
        assertNotEquals(starMapSignature(base), starMapSignature(base.map { if (it.memoryId == "a") it.copy(core = true) else it }))
        assertNotEquals(starMapSignature(base), starMapSignature(base.map { if (it.memoryId == "a") it.copy(tags = listOf("y")) else it }))
        assertNotEquals(starMapSignature(base), starMapSignature(base.map { if (it.memoryId == "a") it.copy(version = 2) else it }))
    }
}
