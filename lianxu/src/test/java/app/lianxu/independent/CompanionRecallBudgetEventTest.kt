package app.lianxu.independent

import com.google.gson.Gson
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

/**
 * relation_event_search 返回的是整条 events，真实链路同样经过 budget.read。
 * 这些用例只按那一层的真实输入输出核对：有事件时不能当空，工具的明确终态与原 note 原样保留，
 * 真正一条都没有才说空，剩余空间不够时按整条事件裁掉，不切事件正文。
 */
class CompanionRecallBudgetEventTest {
    private val gson = Gson()
    private var saved: String? = null
    private val note = "只把仍记得的旧事列在这里。"
    /** 与 MemoryTools 里的关系召回一致：活动聊天自适应预算，只按真剩余上下文裁。 */
    private fun guard() = CompanionRecallBudget({ CompanionRecallSettings(3, 3000) }, { saved }, { saved = it }, adaptive = true)
    private fun state() = gson.fromJson(saved, CompanionRecallUsage::class.java)
    /** 关系工具实际返回的事件形状：内容、来源消息编号与四类可引用资格。 */
    private fun event(turn: Int, content: String, explainable: Boolean = true) = mapOf<String, Any>(
        "消息" to turn, "可引用行动来源" to true, "时间" to "12-01 20:10", "内容" to content,
        "可解释" to explainable, "可道歉和好" to false, "可修复心结" to false, "未兑现约定" to false)
    private fun page(vararg entries: Map<String, Any>) = mapOf<String, Any>(
        "status" to "ok", "events" to entries.toList(), "note" to note)
    /** 不给工具定义，剩余空间只由 maxContext 与输出预留决定，判定才稳定。 */
    private suspend fun prepare(g: CompanionRecallBudget, maxContext: Int = 32000, outputReserve: Int = 4000) =
        g.prepare("main", emptyList(), emptyList(), maxContext, outputReserve)
    private fun events(result: Map<String, Any>): List<Map<String, Any>> =
        (result["events"] as? List<*>)?.filterIsInstance<Map<String, Any>>().orEmpty()

    @Test fun realEventsAreFoundPagesWithTheirSemanticsInsteadOfAnEmptyPage() = runBlocking {
        val g = guard()
        prepare(g)
        val result = g.read("main") { page(event(3, "说好十点前到家"), event(7, "电影改到周末补", explainable = false)) }
        assertEquals("found", result["status"])
        assertEquals("工具自己的说明不能被空结果提示顶掉", note, result["note"])
        val rows = events(result)
        assertEquals(2, rows.size)
        assertEquals(listOf("说好十点前到家", "电影改到周末补"), rows.map { it["内容"] })
        assertEquals(listOf(3, 7), rows.map { it["消息"] })
        assertEquals(listOf(true, true), rows.map { it["可引用行动来源"] })
        assertEquals(listOf(true, false), rows.map { it["可解释"] })
        assertTrue("事件正文按原样整条交回", rows.none { it["truncated"] == true })
        assertFalse(gson.toJson(result).contains(CompanionRecallBudget.EMPTY_NOTE))
        assertEquals("有事件也算真读过一轮", 1, state().rounds)
        assertTrue("真实负载要计费", state().tokens > 0)
    }

    @Test fun onlyATrulyEmptyEventPageSaysEmpty() = runBlocking {
        val g = guard()
        prepare(g)
        val result = g.read("main") { page() }
        assertEquals("empty", result["status"])
        assertEquals(CompanionRecallBudget.EMPTY_NOTE, result["note"])
        assertTrue(events(result).isEmpty())
    }

    @Test fun repeatedQueryKeepsItsOwnTerminalStatus() = runBlocking {
        val g = guard()
        prepare(g)
        assertEquals("found", g.read("main") { page(event(3, "说好十点前到家")) }["status"])
        prepare(g)
        val repeated = g.read("main") { mapOf<String, Any>("status" to "duplicate_query") }
        assertEquals("duplicate_query", repeated["status"])
        assertFalse("重复查询不是没命中，不该挂空结果说明", repeated.containsKey("note"))
        assertNull(repeated["events"])
        assertEquals(2, state().rounds)
    }

    @Test fun quotaAndErrorTerminalsFromTheToolSurviveTheBudget() = runBlocking {
        for (status in listOf("quota_exhausted", "error", "context_full")) {
            val g = guard()
            prepare(g)
            val result = g.read("main") { mapOf<String, Any>("status" to status) }
            assertEquals("$status 是工具说清的终态，不能被改判成空", status, result["status"])
            assertFalse(result.containsKey("note"))
            assertFalse(gson.toJson(result).contains(CompanionRecallBudget.EMPTY_NOTE))
        }
        // 读取本身抛错时仍是 error，并保留真实原因。
        val failed = guard()
        prepare(failed)
        val failedRead = failed.read("main") { throw IllegalStateException("关系表读不出来") }
        assertEquals("error", failedRead["status"])
        assertEquals("关系表读不出来", failedRead["error"])
    }

    /** 给定这一轮留给结果的余量，倒推 maxContext：空工具数组固定算 15，信封另留 16。 */
    private fun contextFor(allowance: Int) = allowance + 16 + 15

    @Test fun tightSpaceDropsWholeEventsAndKeepsTheSurvivingOneIntact() = runBlocking {
        val g = guard()
        // 两条事件的一页约 322 个保守 token，只有一条约 237：给 280 就只放得下一条。
        prepare(g, maxContext = contextFor(280), outputReserve = 0)
        val result = g.read("main") { page(event(3, "说好十点前到家"), event(7, "电影改到周末补")) }
        val kept = events(result)
        assertEquals("只剩一条", 1, kept.size)
        assertEquals("保留的那条是原始事件", "说好十点前到家", kept.single()["内容"])
        assertEquals(3, kept.single()["消息"])
        assertTrue(kept.single()["可解释"] == true)
        assertFalse("事件正文不切片", kept.single().containsKey("truncated"))
        assertEquals(true, result["context_limited"])
        assertEquals("truncated", result["status"])
        assertFalse("被裁掉不等于没命中", gson.toJson(result).contains(CompanionRecallBudget.EMPTY_NOTE))
    }

    @Test fun spaceShortOfASingleEventReportsCapacityInsteadOfAnEmptyPage() = runBlocking {
        val g = guard()
        // 空壳约 111、单条约 237：给 170 连一条都放不下，此时整条不带，也不谎称没命中。
        prepare(g, maxContext = contextFor(170), outputReserve = 0)
        val result = g.read("main") { page(event(3, "说好十点前到家"), event(7, "电影改到周末补")) }
        assertTrue(events(result).isEmpty())
        assertEquals("truncated", result["status"])
        assertEquals(true, result["context_limited"])
        assertFalse(gson.toJson(result).contains(CompanionRecallBudget.EMPTY_NOTE))
    }

    @Test fun noRoomAtAllStopsTheReadAsCapacityForTheCaller() = runBlocking {
        val g = guard()
        // 连状态说明都放不下：这一轮按容量不足停下，由关系工具报成 context_full。
        prepare(g, maxContext = contextFor(70), outputReserve = 0)
        var fetched = false
        try {
            g.read("main") { fetched = true; page(event(3, "说好十点前到家")) }
            fail("剩余上下文连一条事件都放不下时应当按容量不足停下")
        } catch (_: RecallContextCapacity) {
        }
        assertTrue("是取回结果之后才判定容量不足", fetched)
    }
}
