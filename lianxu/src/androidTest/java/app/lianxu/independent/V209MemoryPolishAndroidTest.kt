package app.lianxu.independent

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** v2.0.9 offline memory polish: cosmic detail/companion orbit, clean candidates page, timeline list. */
class V209MemoryPolishAndroidTest {
    @get:Rule(order = 0) val fixture = MockChatFixture()
    @get:Rule(order = 1) val ui = createAndroidComposeRule<LianxuActivity>()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val role = "seed-lin"
    private lateinit var vm: AppState
    private val embedding = ModelConfig("v209-embed", "合成向量", "qianfan", "https://qianfan.baidubce.com/v2", "embedding-v1", 64000, 2048, embedding = true)
    private val evidenceDir get() = File(context.getExternalFilesDir(null), "evidence-research-209").apply { mkdirs() }

    private class ForbiddenEmbedding : MemoryEmbeddingClient {
        val calls = CopyOnWriteArrayList<List<String>>()
        override suspend fun embed(credential: ModelCredential, texts: List<String>, timeout: Int): List<DoubleArray> {
            calls += texts
            throw AssertionError("v209 memory polish tests must stay offline")
        }
    }

    @Before fun staticMotion() {
        StarMapMotionConfig.forceStaticForTest = true
        StarMapMotionConfig.forceMotionForTest = false
        StarMapMotionConfig.fixedPhaseMs = 900L
    }

    private fun app(): AppState {
        lateinit var value: AppState
        ui.activityRule.scenario.onActivity { value = ViewModelProvider(it)[AppState::class.java] }
        vm = value
        ui.waitUntil(20_000) { vm.ready }
        return vm
    }

    private fun configure() {
        val vault = ModelVault(context, fixture.namespace)
        vault.save(embedding, "synthetic-only")
        vault.setPurpose(ModelPurpose.EMBEDDING, embedding.id)
    }

    private fun waitTag(tag: String, timeout: Long = 12_000) = ui.waitUntil(timeout) {
        runCatching { ui.onNodeWithTag(tag).assertExists(); true }.getOrDefault(false)
    }

    private fun capture(name: String) {
        ui.waitForIdle()
        SystemClock.sleep(300)
        val bitmap = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
        try {
            File(evidenceDir, name).outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        } finally {
            bitmap.recycle()
        }
    }

    private fun seedAndCache(rows: List<StoredMemory>, vectors: Map<String, DoubleArray>) = runBlocking {
        vm.processing.tx { db -> rows.forEach { vm.processing.saveMemory(db, it) } }
        val credential = requireNotNull(vm.modelAccess.credential(ModelPurpose.EMBEDDING))
        val index = MemoryVectorIndex(vm.processing, vm.modelAccess)
        vm.processing.tx { db ->
            rows.forEach { memory -> MemoryVectorStore.put(db, role, memory.id, credential.stamp, index.fingerprint(memory), vectors.getValue(memory.id)) }
        }
        vm.refreshProcessing()
    }

    private fun openStarMapFromVector(rows: Int) {
        ui.runOnIdle { vm.openMaintenance(role) }
        waitTag("memory-manage")
        ui.waitUntil(10_000) { vm.vectorBackfillStates.value[role]?.let { it.configured && it.indexed == rows } == true }
        ui.onNodeWithTag("memory-vector-entry").performClick()
        waitTag("memory-vector-page")
        ui.onNodeWithTag("memory-starmap-entry").performScrollTo().assertIsDisplayed().performClick()
        waitTag("memory-starmap")
        ui.waitUntil(12_000) {
            val state = vm.starMapState.value
            state.role == role && !state.loading && state.configured && state.book != null
        }
    }

    private fun validEvidence(): MemoryEvidence = runBlocking {
        val ledger = ChatLedger(vm.processing.store)
        val turn = ledger.begin(role, "我现在常去河边的新书店", "synthetic")
        check(ledger.finish(turn.id, turn.attempt, "下次一起去。"))
        val source = vm.processing.sources(role).last()
        MemoryEvidence(source.source, "user", source.user.text, source.user.text, source.user.created, source.zone)
    }

    private fun openCandidates(expected: Int) {
        ui.runOnIdle { vm.open("processing-role", role) }
        waitTag("memory-timeline")
        ui.waitUntil(10_000) { ui.onAllNodesWithTag("memory-review-shortcut").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithTag("memory-review-shortcut").performClick()
        waitTag("memory-candidates-page")
        ui.waitUntil(6000) { ui.onAllNodesWithText("1 / $expected").fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun cosmicDetailCompanionOrbitClickSwipeAndDeepSpaceJumpBack() {
        app(); configure()
        val fake = ForbiddenEmbedding()
        ui.runOnIdle { vm.vectorEmbeddingClient = fake; vm.vectorNetworkMetered = { false } }
        val entries = listOf(
            "cd-target" to "深空主星回忆：海边的风很轻，落日刚好落在肩上。",
            "cd-comp-1" to "共鸣伴星一：想把今晚的浪声慢慢讲给你听。",
            "cd-comp-2" to "共鸣伴星二：约好下次一起看星星。",
            "cd-comp-3" to "共鸣伴星三：雨后的屋檐还在滴答作响。"
        )
        val memories = entries.mapIndexed { index, (id, text) ->
            StoredMemory(
                id, role, MemoryCategory.EXPERIENCE_MEMORY, text,
                manual = true, core = index == 0, about = MemoryAbout.BOTH,
                tags = listOf("夜航"), createdAt = 1_800_000_000_000L + index
            )
        }
        val vectors = memories.mapIndexed { index, memory ->
            val angle = index * 6.0 * PI / 180
            memory.id to doubleArrayOf(cos(angle), sin(angle), .1)
        }.toMap()
        seedAndCache(memories, vectors)
        openStarMapFromVector(memories.size)
        val target = memories.first { it.id == "cd-target" }
        val comp1 = memories.first { it.id == "cd-comp-1" }
        val comp2 = memories.first { it.id == "cd-comp-2" }
        val comp3 = memories.first { it.id == "cd-comp-3" }

        ui.onNodeWithTag("starmap-star-cd-target").performClick()
        waitTag("starmap-preview-card")
        ui.onNodeWithTag("starmap-open-detail").performClick()
        waitTag("starmap-cosmic-detail")
        waitTag("starmap-clarity-bar")
        ui.waitUntil(10_000) { ui.onAllNodesWithTag("starmap-companion-orbit").fetchSemanticsNodes().isNotEmpty() }
        ui.waitUntil(10_000) {
            ui.onAllNodesWithTag("starmap-companion-cd-comp-1").fetchSemanticsNodes().isNotEmpty() &&
                ui.onAllNodesWithTag("starmap-companion-cd-comp-2").fetchSemanticsNodes().isNotEmpty()
        }
        // Still in deep space: dark pixels, no old light detail chrome/words.
        val pixels = ui.onNodeWithTag("starmap-cosmic-detail").captureToImage().toPixelMap()
        assertTrue("cosmic detail must stay in dark deep space", pixels[8, pixels.height / 2].luminance() < 0.3f)
        assertTrue(ui.onAllNodesWithText("我亲手写的").fetchSemanticsNodes().isEmpty())
        assertTrue(ui.onAllNodesWithText("记得多清楚", substring = true).fetchSemanticsNodes().isEmpty())
        ui.onNodeWithText(target.text).assertExists()
        ui.waitUntil(5000) { ui.onAllNodesWithText(comp1.text, substring = true).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(ui.onAllNodesWithText(comp2.text, substring = true).fetchSemanticsNodes().isEmpty())
        capture("03-starmap-cosmic-detail.png")

        // Click second companion on the orbit arc -> whisper body switches.
        ui.onNodeWithTag("starmap-companion-cd-comp-2").performScrollTo().performClick()
        ui.waitUntil(6000) { ui.onAllNodesWithText(comp2.text, substring = true).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(ui.onAllNodesWithText(comp1.text, substring = true).fetchSemanticsNodes().isEmpty())

        // Swipe the whisper area left -> third companion; swipe right -> back to second companion.
        val whisper = ui.onNodeWithTag("starmap-companion-whisper")
        whisper.performScrollTo().performTouchInput {
            swipe(Offset(width * .80f, height * .25f), Offset(width * .20f, height * .25f), 320)
        }
        ui.waitUntil(6000) { ui.onAllNodesWithText(comp3.text, substring = true).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(ui.onAllNodesWithText(comp2.text, substring = true).fetchSemanticsNodes().isEmpty())
        ui.onNodeWithTag("starmap-companion-whisper").performTouchInput {
            swipe(Offset(width * .20f, height * .25f), Offset(width * .80f, height * .25f), 320)
        }
        ui.waitUntil(6000) { ui.onAllNodesWithText(comp2.text, substring = true).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(ui.onAllNodesWithText(comp3.text, substring = true).fetchSemanticsNodes().isEmpty())
        capture("04-starmap-companion-swiped.png")

        // Companion deep-space jump: stays on cosmic detail, then two backs return target detail -> star map.
        ui.onNodeWithTag("starmap-companion-open").performScrollTo().performClick()
        ui.waitUntil(8000) { ui.onAllNodesWithTag("starmap-cosmic-detail").fetchSemanticsNodes().isNotEmpty() && ui.onAllNodesWithText(comp2.text).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(ui.onAllNodesWithText("我亲手写的").fetchSemanticsNodes().isEmpty())
        ui.onNodeWithTag("back").performClick()
        ui.waitUntil(8000) { ui.onAllNodesWithText(target.text).fetchSemanticsNodes().isNotEmpty() && ui.onAllNodesWithTag("starmap-cosmic-detail").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithTag("back").performClick()
        waitTag("memory-starmap")
        assertTrue(ui.onAllNodesWithTag("starmap-cosmic-detail").fetchSemanticsNodes().isEmpty())
        assertTrue(fake.calls.isEmpty())
    }

    @Test fun candidatesPageModifyStateSourceSnapshotPaginationAndResolvePersist() {
        app()
        val evidence = validEvidence()
        val old1 = StoredMemory("old-mod-1", role, MemoryCategory.STATE_FACT, "旧版一：常去城南的咖啡馆", manual = true, about = MemoryAbout.USER, createdAt = 1000L)
        val old2 = StoredMemory("old-mod-2", role, MemoryCategory.STATE_FACT, "旧版二：周末喜欢睡懒觉", manual = true, about = MemoryAbout.USER, createdAt = 2000L)
        val new1 = "新版一：现在常去河边的书店"
        val new2 = "新版二：周末早起去公园散步"
        val proposed1 = old1.copy(text = new1, evidence = listOf(evidence), manual = false)
        val proposed2 = old2.copy(text = new2, evidence = listOf(evidence), manual = false)
        runBlocking {
            vm.processing.tx { db ->
                vm.processing.saveMemory(db, old1)
                vm.processing.saveMemory(db, old2)
                vm.processing.candidate(db, role, old1.id, proposed1, "模型觉得地点变了", "cand-mod-1")
                vm.processing.candidate(db, role, old2.id, proposed2, "模型觉得作息变了", "cand-mod-2")
                db.execSQL("UPDATE memory_candidates SET created=100 WHERE id='cand-mod-1'")
                db.execSQL("UPDATE memory_candidates SET created=200 WHERE id='cand-mod-2'")
            }
            vm.refreshProcessing()
        }
        openCandidates(2)
        ui.onNodeWithText("1 / 2").assertIsDisplayed()
        ui.onNodeWithText("旧版一：常去城南的咖啡馆").assertExists()
        ui.onNodeWithText(new1).assertExists()
        ui.onNodeWithText("查看原话").assertExists()
        ui.onNodeWithText("保留原样").assertExists()
        ui.onNodeWithText("采用新版").assertExists()
        capture("02-candidates-clean.png")

        ui.onNodeWithText("下一条 ›").performClick()
        ui.waitUntil(6000) { ui.onAllNodesWithText("2 / 2").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("旧版二：周末喜欢睡懒觉").assertExists()
        ui.onNodeWithText(new2).assertExists()
        ui.onNodeWithText("‹ 上一条").performClick()
        ui.waitUntil(6000) { ui.onAllNodesWithText("1 / 2").fetchSemanticsNodes().isNotEmpty() }

        ui.onNodeWithText("查看原话").performClick()
        ui.waitUntil(6000) { ui.onAllNodesWithText("我现在常去河边的新书店", substring = true).fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("查看来源快照").performClick()
        ui.waitUntil(6000) { ui.onAllNodesWithText("来源快照").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("关闭").performClick()
        ui.waitUntil(6000) { ui.onAllNodesWithText("来源快照").fetchSemanticsNodes().isEmpty() }

        // 保留原样: candidate resolved without touching the original memory.
        ui.onNodeWithText("保留原样").performClick()
        ui.waitUntil(12_000) { runBlocking { vm.processing.candidates(role).size == 1 } }
        val kept = runBlocking { vm.processing.memories(role).first { it.id == old1.id } }
        assertEquals("旧版一：常去城南的咖啡馆", kept.text)
        assertEquals(1, kept.version)

        // Remaining candidate is the second modification: 采用新版 persists new text/version.
        ui.waitUntil(10_000) { ui.onAllNodesWithText(new2).fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithTag("candidate-accept-cand-mod-2").performClick()
        ui.waitUntil(12_000) { runBlocking { vm.processing.candidates(role).isEmpty() } }
        val updated = runBlocking { vm.processing.memories(role).first { it.id == old2.id } }
        assertEquals(new2, updated.text)
        assertEquals(2, updated.version)
        assertTrue(updated.manual)
    }

    @Test fun candidatesPageAddAndRetractStatesResolve() {
        app()
        val old = StoredMemory("old-retract", role, MemoryCategory.STATE_FACT, "将被撤回的旧回忆", manual = true, about = MemoryAbout.USER, createdAt = 1000L)
        val retract = old.copy(life = MemoryLife.RETRACTED)
        val addText = "新增回忆：喜欢清晨散步"
        val add = StoredMemory("new-add-proposal", role, MemoryCategory.PREFERENCE_BOUNDARY, addText, manual = false, about = MemoryAbout.USER, createdAt = 2000L)
        runBlocking {
            vm.processing.tx { db ->
                vm.processing.saveMemory(db, old)
                vm.processing.candidate(db, role, old.id, retract, "模型建议撤回这条", "cand-retract")
                vm.processing.candidate(db, role, null, add, "模型建议新增这条", "cand-add")
                db.execSQL("UPDATE memory_candidates SET created=100 WHERE id='cand-retract'")
                db.execSQL("UPDATE memory_candidates SET created=200 WHERE id='cand-add'")
            }
            vm.refreshProcessing()
        }
        openCandidates(2)
        ui.onNodeWithText("将撤回并移除这条记忆").assertExists()
        ui.onNodeWithText("保留原样").assertExists()
        ui.onNodeWithText("确认撤回").assertExists()
        ui.onNodeWithTag("candidate-accept-cand-retract").performClick()
        ui.waitUntil(12_000) { runBlocking { vm.processing.candidates(role).size == 1 } }
        assertTrue(runBlocking { vm.processing.memories(role).none { it.id == "old-retract" } })

        ui.waitUntil(10_000) { ui.onAllNodesWithText(addText).fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("忽略").assertExists()
        ui.onNodeWithText("记下这条").assertExists()
        ui.onNodeWithTag("candidate-accept-cand-add").performClick()
        ui.waitUntil(12_000) { runBlocking { vm.processing.candidates(role).isEmpty() } }
        val added = runBlocking { vm.processing.memories(role).single { it.text == addText } }
        assertTrue(added.manual)
    }

    @Test fun candidatesPageInvalidSourceShowsMismatchAndDisablesAccept() {
        app()
        val evidence = validEvidence()
        val validAdd = StoredMemory("valid-add-proposal", role, MemoryCategory.PREFERENCE_BOUNDARY, "有效新增候选", manual = false, about = MemoryAbout.USER, createdAt = 1000L)
        val invalidAdd = StoredMemory("invalid-add-proposal", role, MemoryCategory.STATE_FACT, "来源失效候选", manual = false, evidence = listOf(evidence), about = MemoryAbout.USER, createdAt = 2000L)
        runBlocking {
            vm.processing.tx { db ->
                vm.processing.candidate(db, role, null, validAdd, "模型建议新增有效候选", "cand-valid-add")
                vm.processing.candidate(db, role, null, invalidAdd, "模型建议新增失效候选", "cand-invalid")
                vm.processing.invalidateCandidate(db, role, "cand-invalid")
                db.execSQL("UPDATE memory_candidates SET created=100 WHERE id='cand-valid-add'")
                db.execSQL("UPDATE memory_candidates SET created=200 WHERE id='cand-invalid'")
            }
            vm.refreshProcessing()
        }
        openCandidates(2)
        ui.onNodeWithText("1 / 2").assertIsDisplayed()
        ui.onNodeWithText("记下这条").assertExists()
        ui.onNodeWithText("忽略").assertExists()
        ui.onNodeWithText("下一条 ›").performClick()
        ui.waitUntil(6000) { ui.onAllNodesWithText("2 / 2").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("来源失效候选").assertExists()
        ui.onNodeWithText("来源对不上").assertExists()
        ui.onNodeWithTag("candidate-state-cand-invalid").assertExists()
        ui.onNodeWithTag("candidate-accept-cand-invalid").assertExists().assertIsNotEnabled()
        ui.onNodeWithText("‹ 上一条").performClick()
        ui.waitUntil(6000) { ui.onAllNodesWithText("1 / 2").fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun timelineOrdersByDisplayTimeShowsCrossYearAndOpensDetail() {
        app()
        val zone = ZoneId.systemDefault()
        val now = System.currentTimeMillis()
        val year = Instant.ofEpochMilli(now).atZone(zone).year
        fun at(y: Int, m: Int, d: Int) = LocalDateTime.of(y, m, d, 10, 0).atZone(zone).toInstant().toEpochMilli()
        val evidence = validEvidence()
        val newestText = "合成时间线核心回忆：这是一条故意写得比较长的记忆正文，用来确认在时间线列表中最多只展示两行并在末尾自动省略号，不把整段长文全部铺开。"
        val newest = StoredMemory("tl-newest", role, MemoryCategory.STATE_FACT, newestText, manual = true, core = true, about = MemoryAbout.USER, createdAt = at(year, 11, 20))
        val middle = StoredMemory(
            "tl-middle", role, MemoryCategory.EXPERIENCE_MEMORY, "合成时间线中段回忆",
            manual = false, evidence = listOf(evidence.copy(sourceAt = at(year, 8, 15))), about = MemoryAbout.BOTH, createdAt = at(year, 1, 5)
        )
        val old = StoredMemory(
            "tl-old", role, MemoryCategory.PREFERENCE_BOUNDARY, "补记旧聊的旧年回忆",
            manual = false, evidence = listOf(evidence.copy(sourceAt = at(year - 1, 12, 31))), about = MemoryAbout.USER, createdAt = at(year, 11, 10)
        )
        runBlocking {
            vm.processing.tx { db -> listOf(newest, middle, old).forEach { vm.processing.saveMemory(db, it) } }
            vm.refreshProcessing()
        }
        ui.runOnIdle { vm.open("processing-role", role) }
        waitTag("memory-timeline")
        waitTag("memory-tl-newest")
        waitTag("memory-tl-middle")
        waitTag("memory-tl-old")
        val topNew = ui.onNodeWithTag("memory-tl-newest").fetchSemanticsNode().boundsInRoot.top
        val topMiddle = ui.onNodeWithTag("memory-tl-middle").fetchSemanticsNode().boundsInRoot.top
        val topOld = ui.onNodeWithTag("memory-tl-old").fetchSemanticsNode().boundsInRoot.top
        assertTrue("expected display-time order newest < middle < old, got $topNew, $topMiddle, $topOld", topNew < topMiddle && topMiddle < topOld)

        val expectedNew = memoryTimelineDate(newest.memoryDisplayTime(), now, zone)
        val expectedMiddle = memoryTimelineDate(middle.memoryDisplayTime(), now, zone)
        val expectedOld = memoryTimelineDate(old.memoryDisplayTime(), now, zone)
        assertEquals("补记旧聊应比按 createdAt 新记的更新更旧，且旧年带年份", "${year - 1}年12月31日", expectedOld)
        assertFalse(expectedOld.startsWith("${year}年"))
        assertFalse(expectedNew.contains("年"))
        ui.onNodeWithText(expectedNew).assertExists()
        ui.onNodeWithText(expectedMiddle).assertExists()
        ui.onNodeWithText(expectedOld).assertExists()
        ui.onNodeWithText("· 核心").assertExists()
        capture("01-memory-timeline.png")

        ui.onNodeWithTag("memory-tl-old").performClick()
        ui.waitUntil(10_000) { ui.onAllNodesWithTag("memory-edit").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("补记旧聊的旧年回忆").assertExists()
    }
}
