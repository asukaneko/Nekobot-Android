package app.lianxu.independent

import android.graphics.Bitmap
import android.os.SystemClock
import android.view.KeyEvent
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** v2.0.6 offline memory star map: 0 network, paging/cache invalidation, navigation and real-device screenshots. */
class V206MemoryStarMapAndroidTest {
    @get:Rule(order = 0) val fixture = MockChatFixture()
    @get:Rule(order = 1) val ui = createAndroidComposeRule<LianxuActivity>()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val role = "seed-lin"
    private lateinit var vm: AppState
    private val embedding = ModelConfig("v206-embed", "合成向量", "qianfan", "https://qianfan.baidubce.com/v2", "embedding-v1", 64000, 2048, embedding = true)
    private val evidence get() = File(context.getExternalFilesDir(null), "evidence-v206").apply { mkdirs() }

    private class ForbiddenEmbedding : MemoryEmbeddingClient {
        val calls = CopyOnWriteArrayList<List<String>>()
        override suspend fun embed(credential: ModelCredential, texts: List<String>, timeout: Int): List<DoubleArray> {
            calls += texts
            throw AssertionError("memory star map must stay completely offline")
        }
    }

    @Before fun staticMotion() {
        StarMapMotionConfig.forceStaticForTest = true
        StarMapMotionConfig.fixedPhaseMs = 900L
    }

    @After fun restoreMotion() {
        StarMapMotionConfig.forceStaticForTest = false
        StarMapMotionConfig.fixedPhaseMs = 900L
    }

    private fun app(): AppState {
        lateinit var value: AppState
        ui.activityRule.scenario.onActivity { value = ViewModelProvider(it)[AppState::class.java] }
        vm = value
        ui.waitUntil(20_000) { vm.ready }
        return vm
    }

    private fun configure(config: ModelConfig = embedding) {
        val vault = ModelVault(context, fixture.namespace)
        vault.save(config, "synthetic-only")
        vault.setPurpose(ModelPurpose.EMBEDDING, config.id)
    }

    private fun waitTag(tag: String, timeout: Long = 12_000) = ui.waitUntil(timeout) {
        runCatching { ui.onNodeWithTag(tag).assertExists(); true }.getOrDefault(false)
    }

    private fun seedAndCache(rows: List<StoredMemory>, vectors: Map<String, DoubleArray>) = runBlocking {
        vm.processing.tx { db -> rows.forEach { vm.processing.saveMemory(db, it) } }
        val credential = requireNotNull(vm.modelAccess.credential(ModelPurpose.EMBEDDING))
        val index = MemoryVectorIndex(vm.processing, vm.modelAccess)
        vm.processing.tx { db ->
            rows.forEach { memory ->
                MemoryVectorStore.put(db, role, memory.id, credential.stamp, index.fingerprint(memory), vectors.getValue(memory.id))
            }
        }
        vm.refreshProcessing()
    }

    private fun openVectorPage() {
        ui.runOnIdle { vm.openMaintenance(role) }
        waitTag("memory-manage")
        ui.waitUntil(10_000) { vm.vectorBackfillStates.value[role]?.let { it.configured && it.indexed > 0 } == true }
        ui.onNodeWithTag("memory-vector-entry").performClick()
        waitTag("memory-vector-page")
        ui.onNodeWithTag("memory-starmap-entry").performScrollTo().assertIsDisplayed()
    }

    private fun waitStarReady(timeout: Long = 12_000) {
        ui.waitUntil(timeout) {
            val state = vm.starMapState.value
            state.role == role && !state.loading && state.configured && state.book != null
        }
    }

    private fun shot(name: String) {
        ui.waitForIdle()
        SystemClock.sleep(350)
        val bitmap = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
        try {
            File(evidence, name).outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        } finally {
            bitmap.recycle()
        }
    }

    private fun capture207(name: String, settle: Boolean = true) {
        if (settle) ui.waitForIdle()
        SystemClock.sleep(if (settle) 350 else 140)
        val dir = File(context.getExternalFilesDir(null), "evidence-v207").apply { mkdirs() }
        val bitmap = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
        try {
            File(dir, name).outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        } finally {
            bitmap.recycle()
        }
    }

    private fun pumpFrames(ms: Long) {
        var left = ms
        while (left > 0) {
            val step = minOf(16L, left)
            ui.mainClock.advanceTimeBy(step)
            left -= step
            SystemClock.sleep(2)
        }
    }

    private fun pumpUntil(timeoutMs: Long, label: String, condition: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        while (!condition()) {
            if (SystemClock.uptimeMillis() > deadline) throw AssertionError("Timed out waiting for $label")
            ui.mainClock.advanceTimeByFrame()
            SystemClock.sleep(4)
        }
        ui.mainClock.advanceTimeByFrame()
    }

    private fun twoPageSyntheticRows(prefix: String, size: Int = 34) = (0 until size).map { i ->
        val angle = (i - size / 2) * 1.4 * PI / 180
        val categories = listOf(
            MemoryCategory.EXPERIENCE_MEMORY, MemoryCategory.PREFERENCE_BOUNDARY,
            MemoryCategory.STATE_FACT, MemoryCategory.COMMITMENT_OPEN
        )
        StoredMemory(
            id = "$prefix-${i.toString().padStart(2, '0')}",
            friendId = role,
            category = categories[i % categories.size],
            text = "合成动画星图回忆 $i：${when (i % 4) {
                0 -> "海边的风很轻，落日刚好落在我们肩上。"
                1 -> "夜里留着一盏小灯，等你回来慢慢讲今天。"
                2 -> "周末去公园散步，顺手买了两杯温热的茶。"
                else -> "约好下次一起看星星，把没说完的话接着聊完。"
            }}",
            manual = true,
            core = i in setOf(5, 20),
            about = MemoryAbout.USER,
            tags = if (i < size / 2) listOf("夜航") else listOf("海边"),
            createdAt = 1_800_000_000_000L + i
        ) to doubleArrayOf(cos(angle), sin(angle), .04 * (i % 5))
    }

    private fun syntheticPageBook(titles: List<String>, idsPerPage: Int = 2): StarMapBook = StarMapBook(
        role,
        titles.mapIndexed { pageIdx, title ->
            StarMapPage(
                pageIdx, title,
                (0 until idsPerPage).map { starIdx ->
                    val id = "syn-$pageIdx-$starIdx"
                    StarMapStar(id, .3f + .35f * (starIdx % 2), .35f + .3f * (starIdx / 2), emptyList())
                }
            )
        }
    )

    @Composable
    private fun HarnessStarMap(
        vm: AppState,
        friend: Friend,
        memories: List<StoredMemory>,
        state: StarMapUiState,
        pageIndex: Int,
        onPageChange: (Int) -> Unit = {},
        onLocatePage: (Int) -> Unit = {},
        onBack: () -> Unit = {}
    ) {
        MemoryStarMapScreen(
            vm = vm, friend = friend, memories = memories, state = state,
            pageIndex = pageIndex, onPageChange = onPageChange, onLocatePage = onLocatePage,
            selectedId = null, onSelectedIdChange = {},
            directoryOpen = false, onDirectoryOpenChange = {},
            onOpenDetail = {}, onGotoVectors = {}, onGotoConfig = {}, onBack = onBack
        )
    }

    @Test fun zeroNetworkStarMapNavigationDirectoryDetailAndScreenshots() {
        app(); configure()
        val fake = ForbiddenEmbedding()
        ui.runOnIdle { vm.vectorEmbeddingClient = fake; vm.vectorNetworkMetered = { false } }
        val categories = listOf(MemoryCategory.EXPERIENCE_MEMORY, MemoryCategory.PREFERENCE_BOUNDARY, MemoryCategory.STATE_FACT, MemoryCategory.COMMITMENT_OPEN)
        val rows = (0 until 34).map { i ->
            val angle = (i - 17) * 1.4 * PI / 180
            StoredMemory(
                id = "star-${i.toString().padStart(2, '0')}", friendId = role,
                category = categories[i % categories.size],
                text = when (i % 5) {
                    0 -> "合成星图回忆 $i：海边的风很轻，落日刚好落在我们肩上。"
                    1 -> "合成星图回忆 $i：夜里留着一盏小灯，等你回来慢慢讲今天。"
                    2 -> "合成星图回忆 $i：周末去公园散步，顺手买了两杯温热的茶。"
                    3 -> "合成星图回忆 $i：约好下次一起看星星，把没说完的话接着聊完。"
                    else -> "合成星图回忆 $i：雨天听见屋檐滴水，想起你撑伞走来的样子。"
                },
                manual = true, core = i in setOf(5, 20), about = MemoryAbout.USER,
                tags = if (i < 17) listOf("夜航") else listOf("海边"),
                createdAt = 1_800_000_000_000L + i
            ) to doubleArrayOf(cos(angle), sin(angle), .04 * (i % 5))
        }
        val memories = rows.map { it.first }
        val vectors = rows.associate { it.first.id to it.second }
        seedAndCache(memories, vectors)

        openVectorPage()
        ui.waitUntil(10_000) { vm.vectorBackfillStates.value[role]?.let { it.configured && it.indexed == rows.size && it.indexable == rows.size } == true }
        ui.onNodeWithTag("memory-starmap-entry").assert(hasText("离线将 ${rows.size} 条回忆绘成多页星穹，点亮相似回忆连线", substring = true))
        shot("01-vector-entry.png")

        ui.onNodeWithTag("memory-starmap-entry").performClick()
        waitTag("memory-starmap")
        waitStarReady()
        waitTag("starmap-page-title")
        val book = requireNotNull(vm.starMapState.value.book)
        assertTrue(book.pages.size >= 2)
        assertTrue(book.pages.all { it.stars.size <= STAR_MAP_MAX_STARS })
        ui.onNodeWithText("第 1 / ${book.pages.size} 页").assertExists()
        val chosen = book.pages[0].stars.firstOrNull { it.neighborIds.isNotEmpty() }
            ?: error("synthetic nearby stars should have neighbours")
        val chosenMemory = memories.first { it.id == chosen.memoryId }
        ui.onNodeWithTag("starmap-star-${chosen.memoryId}").performClick()
        waitTag("starmap-preview-card")
        ui.onNodeWithText(chosenMemory.text).assertExists()
        ui.onNodeWithText("✦ 已唤醒本页 ${chosen.neighborIds.size} 颗近邻星芒").assertExists()
        ui.onNodeWithTag("starmap-open-detail").assertExists()
        shot("02-starmap-active.png")

        ui.onNodeWithTag("starmap-directory-toggle").performClick()
        waitTag("starmap-directory-overlay")
        waitTag("starmap-directory-page-1")
        ui.onNodeWithText("星域目录").assertExists()
        shot("03-starmap-directory.png")
        ui.onNodeWithTag("starmap-directory-page-1").performClick()
        ui.waitUntil(6000) { ui.onAllNodesWithTag("starmap-directory-overlay").fetchSemanticsNodes().isEmpty() }
        ui.waitUntil(6000) { ui.onAllNodesWithText("第 2 / ${book.pages.size} 页").fetchSemanticsNodes().isNotEmpty() }

        val secondPage = book.pages[1]
        val secondStar = secondPage.stars.firstOrNull { it.neighborIds.isNotEmpty() } ?: secondPage.stars.first()
        val secondMemory = memories.first { it.id == secondStar.memoryId }
        ui.onNodeWithTag("starmap-star-${secondStar.memoryId}").performClick()
        waitTag("starmap-preview-card")
        ui.onNodeWithText(secondMemory.text).assertExists()
        ui.onNodeWithTag("starmap-open-detail").performClick()
        ui.waitUntil(8000) { ui.onAllNodesWithTag("memory-edit").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText(secondMemory.text).assertExists()
        ui.onNodeWithTag("back").performClick()
        waitTag("memory-starmap")
        waitTag("starmap-preview-card")
        ui.onNodeWithText("第 2 / ${book.pages.size} 页").assertExists()
        ui.onNodeWithText(secondMemory.text).assertExists()

        // System back while directory is open collapses directory first, then back returns to vector page.
        ui.onNodeWithTag("starmap-directory-toggle").performClick()
        waitTag("starmap-directory-overlay")
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        ui.waitForIdle()
        ui.waitUntil(6000) { ui.onAllNodesWithTag("starmap-directory-overlay").fetchSemanticsNodes().isEmpty() }
        waitTag("memory-starmap")
        // Horizontal swipes flip pages and clear stale selection, synced with the pager controls.
        ui.onNodeWithTag("starmap-star-canvas").performTouchInput { swipeRight() }
        ui.waitUntil(6000) { ui.onAllNodesWithText("第 1 / ${book.pages.size} 页").fetchSemanticsNodes().isNotEmpty() }
        ui.waitUntil(5000) { ui.onAllNodesWithTag("starmap-preview-card").fetchSemanticsNodes().isEmpty() }
        ui.onNodeWithTag("starmap-star-canvas").performTouchInput { swipeLeft() }
        ui.waitUntil(6000) { ui.onAllNodesWithText("第 2 / ${book.pages.size} 页").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithTag("starmap-prev").performClick()
        ui.waitUntil(6000) { ui.onAllNodesWithText("第 1 / ${book.pages.size} 页").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithTag("starmap-next").performClick()
        ui.waitUntil(6000) { ui.onAllNodesWithText("第 2 / ${book.pages.size} 页").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithTag("starmap-prev").performClick()
        ui.waitUntil(6000) { ui.onAllNodesWithText("第 1 / ${book.pages.size} 页").fetchSemanticsNodes().isNotEmpty() }
        ui.waitUntil(5000) { ui.onAllNodesWithTag("starmap-preview-card").fetchSemanticsNodes().isEmpty() }
        ui.onNodeWithTag("back").performClick()
        waitTag("memory-vector-page")

        assertTrue("star map must never call embedding client: ${fake.calls}", fake.calls.isEmpty())
        listOf("01-vector-entry.png", "02-starmap-active.png", "03-starmap-directory.png").forEach {
            assertTrue("screenshot $it missing", File(evidence, it).length() > 0)
        }
    }

    @Test fun filteredVectorPagesStillAdvanceAndEditDeleteInvalidateCache() {
        app(); configure()
        val fake = ForbiddenEmbedding()
        ui.runOnIdle { vm.vectorEmbeddingClient = fake; vm.vectorNetworkMetered = { false } }
        val rows = listOf(
            StoredMemory("zzz-star-0", role, MemoryCategory.STATE_FACT, "将被编辑的星图回忆", manual = true, about = MemoryAbout.USER, tags = listOf("测试")),
            StoredMemory("zzz-star-1", role, MemoryCategory.EXPERIENCE_MEMORY, "被删除的星图回忆", manual = true, about = MemoryAbout.USER, tags = listOf("测试")),
            StoredMemory("zzz-star-2", role, MemoryCategory.PREFERENCE_BOUNDARY, "留下的星图回忆", manual = true, about = MemoryAbout.USER, tags = listOf("测试"))
        )
        val vectors = mapOf(
            "zzz-star-0" to doubleArrayOf(1.0, 0.0, 0.1),
            "zzz-star-1" to doubleArrayOf(0.9, 0.3, 0.1),
            "zzz-star-2" to doubleArrayOf(0.8, 0.5, 0.1)
        )
        seedAndCache(rows, vectors)
        runBlocking {
            val credential = requireNotNull(vm.modelAccess.credential(ModelPurpose.EMBEDDING))
            vm.processing.tx { db ->
                // 32 stale rows sort before the valid ids: page 1 returns zero filtered rows with nextAfter != null.
                repeat(32) { i ->
                    MemoryVectorStore.put(db, role, "000-stale-${i.toString().padStart(2, '0')}", credential.stamp, "stale-fingerprint", doubleArrayOf(1.0, 0.0))
                }
            }
        }
        val built = runBlocking { vm.vectorIndex().buildStarMap(role) }
        assertTrue("expected Ready after advancing empty filtered page but was $built", built is StarMapLoadResult.Ready)
        val builtBook = (built as StarMapLoadResult.Ready).book
        assertEquals(3, builtBook.pages.sumOf { it.stars.size })
        assertEquals(setOf("zzz-star-0", "zzz-star-1", "zzz-star-2"), builtBook.pages.flatMap { p -> p.stars.map { it.memoryId } }.toSet())
        assertTrue(fake.calls.isEmpty())

        openVectorPage()
        ui.waitUntil(10_000) { vm.vectorBackfillStates.value[role]?.let { it.configured && it.indexed == 3 } == true }
        ui.onNodeWithTag("memory-starmap-entry").performClick()
        waitStarReady()
        val beforeEdit = requireNotNull(vm.starMapCachedBook(role))
        assertEquals(3, beforeEdit.pages.sumOf { it.stars.size })

        val edited = rows[0]
        runBlocking {
            vm.processing.manualSave(role, MemoryEditTarget(edited), "编辑后的星图正文", edited.category, false, true, MemoryAbout.USER)
            vm.refreshProcessing()
        }
        ui.waitUntil(12_000) {
            val state = vm.starMapState.value
            state.role == role && !state.loading && state.book == null && state.indexedCount == 2
        }
        assertNull(vm.starMapCachedBook(role))
        assertTrue("edited text must replace stale star content", runBlocking { vm.processing.memories(role).any { it.text == "编辑后的星图正文" } })

        val victim = rows[1]
        runBlocking {
            vm.processing.deleteMemory(role, victim.id)
            vm.refreshProcessing()
        }
        ui.waitForIdle()
        assertNull(vm.starMapCachedBook(role))
        assertTrue(runBlocking { vm.processing.memories(role).none { it.id == victim.id } })
        ui.waitUntil(6000) { ui.onAllNodesWithTag("starmap-insufficient").fetchSemanticsNodes().isNotEmpty() }
        assertTrue("deleted memory text must not remain on the star map", ui.onAllNodesWithText(victim.text).fetchSemanticsNodes().isEmpty())
        assertTrue(fake.calls.isEmpty())
    }

    @Test fun modelSwitchReplaceRestoreAndRoleDeletionInvalidateCache() {
        app(); configure()
        val fake = ForbiddenEmbedding()
        ui.runOnIdle { vm.vectorEmbeddingClient = fake; vm.vectorNetworkMetered = { false } }
        val rows = (0 until 5).map { i ->
            val angle = i * 8.0 * PI / 180
            StoredMemory(
                "cache-$i", role, listOf(MemoryCategory.STATE_FACT, MemoryCategory.EXPERIENCE_MEMORY)[i % 2],
                "可恢复的星图记忆 $i", manual = true, core = i == 0, about = MemoryAbout.USER,
                tags = listOf("记忆"), createdAt = 1_820_000_000_000L + i
            ) to doubleArrayOf(cos(angle), sin(angle), .1)
        }
        val memories = rows.map { it.first }
        val initialVectors = rows.associate { it.first.id to it.second }
        seedAndCache(memories, initialVectors)
        val pack = runBlocking {
            vm.exportBackup(role, false).use { exported ->
                val out = ByteArrayOutputStream()
                BackupArchive.write(exported.root, exported.files, out)
                BackupArchive.read(out.toByteArray().inputStream())
            }
        }
        try {
            openVectorPage()
            ui.waitUntil(10_000) { vm.vectorBackfillStates.value[role]?.let { it.configured && it.indexed == 5 } == true }
            ui.onNodeWithTag("memory-starmap-entry").performClick()
            waitStarReady()
            assertEquals(5, vm.starMapCachedBook(role)!!.pages.sumOf { it.stars.size })

            val vault = ModelVault(context, fixture.namespace)
            val second = embedding.copy(id = "v206-embed-2", name = "合成向量二")
            ui.runOnIdle {
                vault.save(second, "synthetic-only")
                vault.setPurpose(ModelPurpose.EMBEDDING, second.id)
            }
            ui.waitUntil(12_000) {
                val state = vm.starMapState.value
                state.role == role && !state.loading && state.configured && state.book == null && state.indexedCount == 0
            }
            assertNull(vm.starMapCachedBook(role))
            ui.waitUntil(6000) { ui.onAllNodesWithTag("starmap-insufficient").fetchSemanticsNodes().isNotEmpty() }

            ui.runOnIdle { vault.setPurpose(ModelPurpose.EMBEDDING, embedding.id) }
            ui.waitUntil(10_000) {
                val state = vm.starMapState.value
                state.role == role && !state.loading && state.book == null && vm.starMapCachedBook(role) == null
            }
            // Switching purpose rerolls the model stamp, so old vectors are intentionally unusable; recache under the new stamp and rebuild.
            val restoredCredential = runBlocking { requireNotNull(vm.modelAccess.credential(ModelPurpose.EMBEDDING)) }
            runBlocking {
                val index = MemoryVectorIndex(vm.processing, vm.modelAccess)
                vm.processing.tx { db ->
                    memories.forEach { memory ->
                        MemoryVectorStore.put(db, role, memory.id, restoredCredential.stamp, index.fingerprint(memory), initialVectors.getValue(memory.id))
                    }
                }
            }
            ui.runOnIdle { vm.ensureStarMap(role) }
            ui.waitUntil(12_000) { vm.starMapState.value.role == role && !vm.starMapState.value.loading && vm.starMapCachedBook(role) != null }
            assertEquals(5, vm.starMapCachedBook(role)!!.pages.sumOf { it.stars.size })

            val plan = runBlocking { vm.backup.preview(pack, "REPLACE", role) }
            runBlocking { vm.importBackup(plan, true, ChatAttemptLease()) }
            ui.waitUntil(12_000) {
                val state = vm.starMapState.value
                state.role == role && !state.loading && vm.starMapCachedBook(role) == null
            }
            assertEquals(5, runBlocking { vm.processing.memories(role).size })
            ui.waitUntil(6000) { ui.onAllNodesWithTag("starmap-insufficient").fetchSemanticsNodes().isNotEmpty() }
            assertTrue("stale stars must not remain rendered after replace restore", ui.onAllNodesWithTag("starmap-star-canvas").fetchSemanticsNodes().isEmpty())
            assertNull(vm.starMapCachedBook(role))

            val deletion = runBlocking { vm.previewRoleDeletion(role) }
            runBlocking { vm.deleteRole(deletion, true) }
            assertNull(vm.starMapCachedBook(role))
            assertNull(vm.starMapState.value.book)
            assertEquals("home", vm.page)
            assertTrue(runBlocking { vm.processing.memories(role).isEmpty() })
            assertTrue(fake.calls.isEmpty())
        } finally {
            pack.close()
        }
    }

    @Test fun fourthCachedVectorChangesSignatureAndRebuildsWithoutWriteCallback() {
        app(); configure()
        val fake = ForbiddenEmbedding()
        ui.runOnIdle { vm.vectorEmbeddingClient = fake; vm.vectorNetworkMetered = { false } }
        val rows = (0 until 4).map { i ->
            val angle = i * 10.0 * PI / 180
            StoredMemory(
                "sig-$i", role, MemoryCategory.STATE_FACT, "签名测试星图记忆 $i",
                manual = true, core = i == 0, about = MemoryAbout.USER, tags = listOf("补建星"),
                createdAt = 1_830_000_000_000L + i
            ) to doubleArrayOf(cos(angle), sin(angle), .1)
        }
        val memories = rows.map { it.first }
        val vectors = rows.associate { it.first.id to it.second }
        val beforeInfo = runBlocking {
            vm.processing.tx { db -> memories.forEach { vm.processing.saveMemory(db, it) } }
            val credential = requireNotNull(vm.modelAccess.credential(ModelPurpose.EMBEDDING))
            val index = MemoryVectorIndex(vm.processing, vm.modelAccess)
            vm.processing.tx { db ->
                rows.take(3).forEach { (memory, vector) ->
                    MemoryVectorStore.put(db, role, memory.id, credential.stamp, index.fingerprint(memory), vector)
                }
            }
            vm.refreshProcessing()
            requireNotNull(index.starMapSignatureInfo(role))
        }
        assertEquals(4, beforeInfo.indexableCount)
        assertEquals(3, beforeInfo.indexedCount)
        ui.runOnIdle { vm.ensureStarMap(role, force = true) }
        ui.waitUntil(12_000) {
            val state = vm.starMapState.value
            state.role == role && !state.loading && state.book?.pages?.sumOf { it.stars.size } == 3
        }
        assertEquals(3, vm.starMapCachedBook(role)!!.pages.sumOf { it.stars.size })
        assertEquals(4, vm.starMapState.value.indexableCount)
        assertEquals(3, vm.starMapState.value.indexedCount)

        // Add the fourth cached vector directly, deliberately skipping the write callback/invalidation.
        val afterInfo = runBlocking {
            val credential = requireNotNull(vm.modelAccess.credential(ModelPurpose.EMBEDDING))
            val index = MemoryVectorIndex(vm.processing, vm.modelAccess)
            vm.processing.tx { db ->
                val (memory, vector) = rows[3]
                MemoryVectorStore.put(db, role, memory.id, credential.stamp, index.fingerprint(memory), vector)
            }
            requireNotNull(index.starMapSignatureInfo(role))
        }
        assertEquals(4, afterInfo.indexedCount)
        assertEquals(4, afterInfo.indexableCount)
        assertNotEquals("signature must include the actually matched cached vector set", beforeInfo.signature, afterInfo.signature)
        // Cache is still the old 3-star book until a normal ensure revalidates the changed signature.
        assertEquals(3, vm.starMapCachedBook(role)!!.pages.sumOf { it.stars.size })

        ui.runOnIdle { vm.ensureStarMap(role, force = false) }
        ui.waitUntil(12_000) {
            val state = vm.starMapState.value
            state.role == role && !state.loading && state.book?.pages?.sumOf { it.stars.size } == 4
        }
        assertEquals(4, vm.starMapCachedBook(role)!!.pages.sumOf { it.stars.size })
        assertEquals(4, vm.starMapState.value.indexedCount)
        assertEquals(4, vm.starMapState.value.indexableCount)
        assertTrue(fake.calls.isEmpty())
    }

    @Test fun repeatedStarMapErrorsKeepEpochStableAndOnlyExplicitInvalidateAdvancesIt() {
        app(); configure()
        val fake = ForbiddenEmbedding()
        ui.runOnIdle { vm.vectorEmbeddingClient = fake; vm.vectorNetworkMetered = { false } }
        val rows = (0 until 3).map { i ->
            val angle = i * 20.0 * PI / 180
            StoredMemory(
                "err-$i", role, MemoryCategory.STATE_FACT, "错误态星图记忆 $i",
                manual = true, about = MemoryAbout.USER, tags = listOf("错误态")
            ) to doubleArrayOf(cos(angle), sin(angle), .1)
        }
        seedAndCache(rows.map { it.first }, rows.associate { it.first.id to it.second })
        // Corrupt only the vector store so every load fails deterministically in starMapSignatureInfo.
        runBlocking { vm.processing.tx { db -> db.execSQL("DROP TABLE memory_vectors") } }
        val startEpoch = vm.starMapState.value.epoch
        fun waitError() = ui.waitUntil(12_000) {
            val state = vm.starMapState.value
            state.role == role && !state.loading && state.error.isNotEmpty()
        }
        ui.runOnIdle { vm.ensureStarMap(role, force = true) }
        waitError()
        assertEquals("first error must preserve the loading epoch", startEpoch, vm.starMapState.value.epoch)
        assertNull(vm.starMapState.value.book)
        repeat(3) { round ->
            ui.runOnIdle { vm.ensureStarMap(role, force = true) }
            waitError()
            assertEquals("error round $round must not increment epoch", startEpoch, vm.starMapState.value.epoch)
        }
        // External invalidation is the only thing allowed to advance the epoch.
        ui.runOnIdle { vm.invalidateStarMap(role) }
        ui.waitUntil(3_000) { vm.starMapState.value.epoch == startEpoch + 1 }
        ui.runOnIdle { vm.ensureStarMap(role, force = true) }
        waitError()
        assertEquals("failure after invalidation keeps the new epoch", startEpoch + 1, vm.starMapState.value.epoch)
        repeat(2) { round ->
            ui.runOnIdle { vm.ensureStarMap(role, force = true) }
            waitError()
            assertEquals("post-invalidation error round $round stays stable", startEpoch + 1, vm.starMapState.value.epoch)
        }
        assertTrue(fake.calls.isEmpty())
    }

    @Test fun animatedMultiFrameTouchDragAndInscriptionActionsStayResponsive() {
        app(); configure()
        val fake = ForbiddenEmbedding()
        ui.runOnIdle { vm.vectorEmbeddingClient = fake; vm.vectorNetworkMetered = { false } }
        val rows = twoPageSyntheticRows("motion")
        val memories = rows.map { it.first }
        seedAndCache(memories, rows.associate { it.first.id to it.second })
        openVectorPage()
        ui.waitUntil(10_000) { vm.vectorBackfillStates.value[role]?.let { it.configured && it.indexed == rows.size && it.indexable == rows.size } == true }
        ui.mainClock.autoAdvance = false
        StarMapMotionConfig.forceStaticForTest = false
        StarMapMotionConfig.forceMotionForTest = true
        try {
            ui.onNodeWithTag("memory-starmap-entry").performClick()
            pumpUntil(15_000, "star map ready") {
                val s = vm.starMapState.value
                s.role == role && !s.loading && s.configured && s.book != null
            }
            pumpUntil(10_000, "star canvas") { ui.onAllNodesWithTag("starmap-star-canvas").fetchSemanticsNodes().isNotEmpty() }
            pumpFrames(950)
            val page = requireNotNull(vm.starMapState.value.book).pages.first()
            val target = page.stars.firstOrNull { it.neighborIds.isNotEmpty() } ?: page.stars.first()
            val targetMemory = memories.first { it.id == target.memoryId }
            val canvasTag = "starmap-star-canvas"
            fun canvas() = ui.onNodeWithTag(canvasTag)
            fun canvasTopLeft(): Offset = canvas().fetchSemanticsNode().boundsInRoot.topLeft
            fun starCenter(): Offset = ui.onNodeWithTag("starmap-star-${target.memoryId}").fetchSemanticsNode().boundsInRoot.center

            val centerBefore = starCenter()
            pumpFrames(1100)
            val centerAfter = starCenter()
            assertTrue("3D breathing animation must move the projected star center: $centerBefore -> $centerAfter",
                (centerAfter - centerBefore).getDistance() > 0.5f)

            // Real stepped touch spanning multiple animated frames (>60ms) must still tap the star.
            canvas().performTouchInput { down(starCenter() - canvasTopLeft()) }
            pumpFrames(150)
            canvas().performTouchInput { up() }
            pumpFrames(150)
            assertTrue("preview must open after a >60ms animated press",
                ui.onAllNodesWithTag("starmap-preview-card").fetchSemanticsNodes().isNotEmpty())
            ui.onNodeWithText(targetMemory.text).assertExists()
            ui.onNodeWithTag("starmap-open-detail").assertExists()
            pumpFrames(780)
            capture207("04-starmap-tapped.png", settle = false)

            // Tapping the inscription body opens the memory detail directly.
            ui.onNodeWithText(targetMemory.text).performClick()
            pumpUntil(10_000, "memory detail") { ui.onAllNodesWithTag("memory-detail-menu").fetchSemanticsNodes().isNotEmpty() }
            pumpFrames(260)
            ui.onNodeWithTag("memory-detail-menu").assertExists()
            assertTrue(ui.onAllNodesWithTag("starmap-preview-card").fetchSemanticsNodes().isEmpty())
            ui.onNodeWithTag("back").performClick()
            pumpUntil(10_000, "preview restored") { ui.onAllNodesWithTag("starmap-preview-card").fetchSemanticsNodes().isNotEmpty() }
            pumpFrames(260)
            ui.onNodeWithText(targetMemory.text).assertExists()

            // Top-right × only closes the preview and never enters detail.
            ui.onNodeWithTag("starmap-preview-close").performClick()
            pumpFrames(150)
            assertTrue("× must close the preview", ui.onAllNodesWithTag("starmap-preview-card").fetchSemanticsNodes().isEmpty())
            assertTrue("× must not open detail", ui.onAllNodesWithTag("memory-detail-menu").fetchSemanticsNodes().isEmpty())
            assertTrue(ui.onAllNodesWithTag(canvasTag).fetchSemanticsNodes().isNotEmpty())

            // Real staged drag across animated frames must not misfire a star tap.
            canvas().performTouchInput { down(starCenter() - canvasTopLeft()) }
            pumpFrames(120)
            canvas().performTouchInput { moveBy(Offset(30f, 10f)) }
            pumpFrames(80)
            canvas().performTouchInput { moveBy(Offset(30f, 10f)) }
            pumpFrames(80)
            canvas().performTouchInput { up() }
            pumpFrames(200)
            assertTrue("dragging must never select a star", ui.onAllNodesWithTag("starmap-preview-card").fetchSemanticsNodes().isEmpty())
            assertTrue(ui.onAllNodesWithTag(canvasTag).fetchSemanticsNodes().isNotEmpty())
            assertTrue(ui.onAllNodesWithText("第 1 / ${requireNotNull(vm.starMapState.value.book).pages.size} 页").fetchSemanticsNodes().isNotEmpty())
            assertTrue(fake.calls.isEmpty())
        } finally {
            StarMapMotionConfig.forceMotionForTest = false
            StarMapMotionConfig.forceStaticForTest = true
            ui.mainClock.autoAdvance = true
        }
    }

    @Test fun tinyCanvasStaysSafeAndHidesDistantGalaxies() {
        app(); configure()
        val rows = twoPageSyntheticRows("tiny")
        seedAndCache(rows.map { it.first }, rows.associate { it.first.id to it.second })
        openVectorPage()
        ui.waitUntil(10_000) { vm.vectorBackfillStates.value[role]?.let { it.configured && it.indexed == rows.size } == true }
        ui.onNodeWithTag("memory-starmap-entry").performClick()
        waitTag("memory-starmap")
        waitStarReady()
        val state = vm.starMapState.value
        val memories = runBlocking { vm.processing.memories(role) }
        val friend = vm.friends.first { it.id == role }
        StarMapMotionConfig.forceStaticForTest = true
        ui.activityRule.scenario.onActivity { activity ->
            activity.setContent {
                LianxuTheme {
                    Box(Modifier.size(56.dp)) {
                        HarnessStarMap(vm, friend, memories, state, 0)
                    }
                }
            }
        }
        ui.waitForIdle()
        // A 56dp x 56dp canvas must lay out and draw without IllegalArgumentException.
        assertTrue(ui.onAllNodesWithTag("memory-starmap").fetchSemanticsNodes().isNotEmpty())
        assertTrue(ui.onAllNodesWithTag("starmap-star-canvas").fetchSemanticsNodes().isNotEmpty())
        assertTrue("tiny canvas must hide distant-galaxy labels", ui.onAllNodesWithText("点此飞过去").fetchSemanticsNodes().isEmpty())
        assertTrue(ui.onAllNodesWithText("飞往共鸣星系", substring = true).fetchSemanticsNodes().isEmpty())
        ui.waitForIdle()
    }

    @Test fun flightCancelsSafelyWhenBookShrinksOrIsReplaced() {
        app()
        val friend = vm.friends.first { it.id == role }
        val bookA = syntheticPageBook(listOf("甲页", "乙页"))
        var state by mutableStateOf(StarMapUiState(role = role, loading = false, configured = true, book = bookA, indexedCount = 4, indexableCount = 4))
        var pageIndex by mutableIntStateOf(0)
        ui.mainClock.autoAdvance = false
        StarMapMotionConfig.forceStaticForTest = false
        StarMapMotionConfig.forceMotionForTest = true
        try {
            ui.activityRule.scenario.onActivity { activity ->
                activity.setContent {
                    LianxuTheme {
                        MemoryStarMapScreen(
                            vm = vm, friend = friend, memories = emptyList(), state = state,
                            pageIndex = pageIndex,
                            onPageChange = { pageIndex = it }, onLocatePage = { pageIndex = it },
                            selectedId = null, onSelectedIdChange = {},
                            directoryOpen = false, onDirectoryOpenChange = {},
                            onOpenDetail = {}, onGotoVectors = {}, onGotoConfig = {}, onBack = {}
                        )
                    }
                }
            }
            pumpUntil(8000, "canvas") { ui.onAllNodesWithTag("starmap-star-canvas").fetchSemanticsNodes().isNotEmpty() }
            pumpFrames(700)
            assertTrue(ui.onAllNodesWithText("乙页 ›").fetchSemanticsNodes().isNotEmpty())
            assertTrue(ui.onAllNodesWithText("第 1 / 2 页").fetchSemanticsNodes().isNotEmpty())
            ui.onNodeWithText("乙页 ›").performClick()
            pumpFrames(250)
            assertTrue("flight must be running", ui.onAllNodesWithText("正在飞往", substring = true).fetchSemanticsNodes().isNotEmpty())
            // Shrink the book to a single page while the 3D flight targets page index 1.
            state = StarMapUiState(role = role, loading = false, configured = true, book = syntheticPageBook(listOf("丙页")), indexedCount = 2, indexableCount = 2)
            pumpFrames(300)
            assertTrue("shrinking pages must cancel the stale flight", ui.onAllNodesWithText("正在飞往", substring = true).fetchSemanticsNodes().isEmpty())
            assertTrue(ui.onAllNodesWithText("第 1 / 1 页").fetchSemanticsNodes().isNotEmpty())
            assertEquals(0, pageIndex)

            // Replace the whole book during a fresh flight: no out-of-range crash, flight resolves safely.
            state = StarMapUiState(role = role, loading = false, configured = true, book = syntheticPageBook(listOf("丁页", "戊页")), indexedCount = 4, indexableCount = 4)
            pumpFrames(120)
            pumpUntil(5000, "replacement beacon") { ui.onAllNodesWithText("戊页 ›").fetchSemanticsNodes().isNotEmpty() }
            ui.onNodeWithText("戊页 ›").performClick()
            pumpFrames(250)
            assertTrue("replacement flight must be running", ui.onAllNodesWithText("正在飞往", substring = true).fetchSemanticsNodes().isNotEmpty())
            state = StarMapUiState(role = role, loading = false, configured = true, book = syntheticPageBook(listOf("己页")), indexedCount = 2, indexableCount = 2)
            pumpFrames(300)
            assertTrue("replacing the book must cancel the stale flight", ui.onAllNodesWithText("正在飞往", substring = true).fetchSemanticsNodes().isEmpty())
            assertTrue(ui.onAllNodesWithText("第 1 / 1 页").fetchSemanticsNodes().isNotEmpty())
            assertEquals(0, pageIndex)
        } finally {
            StarMapMotionConfig.forceMotionForTest = false
            StarMapMotionConfig.forceStaticForTest = true
            ui.mainClock.autoAdvance = true
        }
    }

    @Test fun staticLoadingEmptyAndErrorStatesStayStableWithoutLegacySubtitle() {
        app()
        val friend = vm.friends.first { it.id == role }
        var state by mutableStateOf(StarMapUiState(role = role, loading = true, configured = true, book = null))
        StarMapMotionConfig.forceStaticForTest = true
        ui.activityRule.scenario.onActivity { activity ->
            activity.setContent {
                LianxuTheme {
                    MemoryStarMapScreen(
                        vm = vm, friend = friend, memories = emptyList(), state = state,
                        pageIndex = 0, onPageChange = {}, onLocatePage = {},
                        selectedId = null, onSelectedIdChange = {},
                        directoryOpen = false, onDirectoryOpenChange = {},
                        onOpenDetail = {}, onGotoVectors = {}, onGotoConfig = {}, onBack = {}
                    )
                }
            }
        }
        ui.waitForIdle()
        assertTrue(ui.onAllNodesWithTag("starmap-loading").fetchSemanticsNodes().isNotEmpty())
        assertTrue(ui.onAllNodesWithText("正在点亮星穹…").fetchSemanticsNodes().isNotEmpty())
        assertTrue(ui.onAllNodesWithText("不联网", substring = true).fetchSemanticsNodes().isEmpty())
        assertTrue(ui.onAllNodesWithText("不上传", substring = true).fetchSemanticsNodes().isEmpty())
        capture207("03-starmap-loading.png")
        ui.waitForIdle()
        ui.runOnIdle { state = StarMapUiState(role = role, loading = false, configured = false, book = null) }
        ui.waitForIdle()
        assertTrue(ui.onAllNodesWithTag("starmap-unconfigured").fetchSemanticsNodes().isNotEmpty())
        ui.runOnIdle { state = StarMapUiState(role = role, loading = false, configured = true, book = null, indexedCount = 2, error = "合成向量索引暂不可用") }
        ui.waitForIdle()
        assertTrue(ui.onAllNodesWithTag("starmap-insufficient").fetchSemanticsNodes().isNotEmpty())
        assertTrue(ui.onAllNodesWithText("合成向量索引暂不可用").fetchSemanticsNodes().isNotEmpty())
        ui.waitForIdle()
    }

    @Test fun roleDetailSeparatesInnerWorldAndMemoryHubAndHubReturnStackStaysAligned() {
        app(); configure()
        val fake = ForbiddenEmbedding()
        ui.runOnIdle { vm.vectorEmbeddingClient = fake; vm.vectorNetworkMetered = { false } }
        val rows = twoPageSyntheticRows("hub", size = 6)
        seedAndCache(rows.map { it.first }, rows.associate { it.first.id to it.second })
        ui.runOnIdle { vm.open("detail", role) }
        waitTag("role-inner-world-open")
        ui.onNodeWithTag("role-inner-world-open").performScrollTo().assertIsDisplayed()
        ui.onNodeWithTag("role-memory-open").performScrollTo().assertIsDisplayed()
        capture207("01-role-detail.png")
        ui.onNodeWithTag("role-inner-world-open").performScrollTo().assertIsDisplayed().performClick()
        waitTag("inner-tab-0")
        ui.onNodeWithTag("inner-tab-0").assertIsSelected()
        ui.onNodeWithTag("inner-tab-1").assertExists()
        assertTrue(ui.onAllNodesWithTag("inner-tab-2").fetchSemanticsNodes().isEmpty())
        assertTrue(ui.onAllNodesWithTag("memory-browser").fetchSemanticsNodes().isEmpty())
        ui.onNodeWithTag("back").performClick()
        waitTag("role-memory-open")
        ui.onNodeWithTag("role-memory-open").performScrollTo().performClick()
        waitTag("memory-hub-header")
        ui.onNodeWithTag("memory-hub-tab-list").assertIsSelected()
        waitTag("memory-timeline")
        capture207("02-memory-hub.png")
        assertTrue(ui.onAllNodesWithText("✦ 星图").fetchSemanticsNodes().isNotEmpty())
        ui.onNodeWithTag("memory-maintenance").assertExists()

        // 记忆 -> 星图 -> 返回记忆
        ui.onNodeWithTag("memory-hub-tab-starmap").performClick()
        waitTag("memory-starmap")
        waitStarReady()
        ui.onNodeWithTag("back").performClick()
        waitTag("memory-hub-header")
        ui.onNodeWithTag("memory-hub-tab-list").assertIsSelected()
        waitTag("memory-timeline")

        // 向量 -> 星图 -> 返回向量
        ui.onNodeWithTag("memory-hub-tab-vectors").performClick()
        waitTag("memory-vector-page")
        ui.onNodeWithTag("memory-hub-tab-starmap").performClick()
        waitTag("memory-starmap")
        waitStarReady()
        ui.onNodeWithTag("back").performClick()
        waitTag("memory-hub-header")
        waitTag("memory-vector-page")
        ui.onNodeWithTag("memory-hub-tab-vectors").assertIsSelected()

        // 管理 -> 向量 -> 返回管理
        ui.onNodeWithTag("memory-maintenance").performClick()
        waitTag("memory-manage")
        ui.onNodeWithTag("memory-vector-entry").performClick()
        waitTag("memory-vector-page")
        ui.onNodeWithTag("back").performClick()
        waitTag("memory-manage")
        ui.onNodeWithTag("memory-manage").assertIsDisplayed()

        // 管理 -> 总结规则 -> 返回管理（不再被踢回列表）
        ui.onNodeWithTag("memory-rules-open").performScrollTo().performClick()
        waitTag("memory-rules-page")
        ui.onNodeWithTag("back").performClick()
        waitTag("memory-manage")
        ui.onNodeWithTag("memory-manage").assertIsDisplayed()
        assertTrue(ui.onAllNodesWithTag("memory-timeline").fetchSemanticsNodes().isEmpty())
        ui.onNodeWithTag("back").performClick()
        waitTag("memory-hub-header")
        waitTag("memory-timeline")
        ui.onNodeWithTag("memory-hub-tab-list").assertIsSelected()
        ui.onNodeWithTag("back").performClick()
        waitTag("role-memory-open")
        assertTrue(fake.calls.isEmpty())
    }

    @Test fun memoryChatReturnIsRoleScopedAndClearedByOtherRoleChat() {
        app()
        val repo = vm.processing
        val roleB = "seed-an"
        val memoryId = runBlocking {
            val ledger = ChatLedger(repo.store)
            val turn = ledger.begin(role, "明天下午三点有个面试，有点紧张", "synthetic")
            check(ledger.finish(turn.id, turn.attempt, "别怕，你准备了那么久。"))
            val source = repo.sources(role).last()
            val evidence = MemoryEvidence(source.source, "user", source.user.text, source.user.text, source.user.created, source.zone)
            val memory = StoredMemory("jump-memory", role, MemoryCategory.STATE_FACT, "记下面试时间与地点", manual = false, evidence = listOf(evidence), about = MemoryAbout.USER)
            repo.tx { db -> repo.saveMemory(db, memory) }
            vm.refreshProcessing()
            memory.id
        }
        ui.runOnIdle { vm.open("detail", role) }
        ui.onNodeWithTag("role-memory-open").performScrollTo().performClick()
        waitTag("memory-$memoryId")
        ui.onNodeWithTag("memory-$memoryId").performClick()
        waitTag("memory-jump-chat")
        ui.onNodeWithTag("memory-jump-chat").performScrollTo().performClick()
        ui.waitUntil(15_000) { vm.page == "chat" && vm.activeId == role }
        waitTag("message-input")
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        ui.waitForIdle()
        ui.waitUntil(10_000) { vm.page == "processing-role" && vm.activeId == role }
        waitTag("memory-hub-header")
        waitTag("memory-$memoryId")

        // Jump again, then switch to role B's chat. The one-time return flag must not leak to role B.
        ui.onNodeWithTag("memory-$memoryId").performClick()
        waitTag("memory-jump-chat")
        ui.onNodeWithTag("memory-jump-chat").performScrollTo().performClick()
        ui.waitUntil(15_000) { vm.page == "chat" && vm.activeId == role }
        ui.runOnIdle { vm.open("chat", roleB) }
        ui.waitUntil(10_000) { vm.page == "chat" && vm.activeId == roleB }
        waitTag("message-input")
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        ui.waitForIdle()
        ui.waitUntil(10_000) { vm.page == "home" }
        assertTrue("must return home, not role B's memory page", ui.onAllNodesWithTag("memory-browser").fetchSemanticsNodes().isEmpty())
        assertTrue(ui.onAllNodesWithTag("memory-hub-header").fetchSemanticsNodes().isEmpty())
        waitTag("tab-0")
    }
}
