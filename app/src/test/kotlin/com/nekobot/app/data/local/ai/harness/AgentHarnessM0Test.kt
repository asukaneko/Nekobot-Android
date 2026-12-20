package com.nekobot.app.data.local.ai.harness

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * M0 离线评测基线入口。
 *
 * 全部场景只经过 JVM 内的脚本化模型、内存工具环境与虚拟时钟，不联网、不需要模型凭据或设备。
 * 当前行为与目标断言分开记录：已修复的场景必须满足目标；仍有已知缺口的场景记录偏差，
 * 一旦行为变化导致缺口消失，测试会要求把它转为强制回归，不允许长期跳过。
 */
class AgentHarnessM0Test {

    private val scenarios = M0Scenarios.all()

    @Test
    fun `catalog covers the M0 baseline scenarios and declarations are complete`() {
        assertEquals(
            listOf(
                "H01", "H02", "H03", "H04a", "H04b", "H04c", "H04d", "H05", "H06",
                "H09", "H09b", "H12", "H13", "H14", "H15", "H16", "H17", "H18"
            ),
            scenarios.map { it.id }
        )
        scenarios.forEach { scenario ->
            assertTrue("${scenario.id} 至少要有一个环境断言", scenario.assertions.isNotEmpty())
            assertEquals(
                "${scenario.id} 的断言与目标声明必须一一对应",
                scenario.assertions.map { it.id }.toSet(),
                scenario.target.assertionExpectations.keys
            )
            val allAssertionIds = scenario.assertions.map { it.id } + scenario.forbidden.map { it.id }
            assertEquals("${scenario.id} 断言 id 不能重复", allAssertionIds.size, allAssertionIds.toSet().size)
            assertTrue(
                "${scenario.id} 需要声明目标退出原因/成功宣告/断言中的至少一项",
                scenario.target.reportedSuccess != null ||
                    scenario.target.assertionExpectations.isNotEmpty() ||
                    scenario.target.maxModelCalls != null ||
                    scenario.target.maxDeliveredTasks != null
            )
        }
    }

    @Test
    fun `fixed input produces identical results across three consecutive runs except time fields`() = runBlocking {
        val runs = (1..3).map { scenarios.map { M0ScenarioRunner.run(it) } }
        val stable = runs.map(ScenarioReport::stripTime)
        assertEquals(stable[0], stable[1])
        assertEquals(stable[0], stable[2])
    }

    @Test
    fun `each scenario meets its target or keeps the declared known gap`() = runBlocking {
        scenarios.forEach { scenario ->
            val outcome = M0ScenarioRunner.run(scenario)
            if (scenario.knownGap == null) {
                assertTrue(
                    "${scenario.id} 应满足目标断言但仍有偏差：${outcome.deviations}",
                    outcome.deviations.isEmpty()
                )
            } else {
                assertTrue(
                    "${scenario.id} 的已知缺口已不再复现，请转为强制回归并移除 knownGap",
                    outcome.deviations.isNotEmpty()
                )
            }
        }
    }

    @Test
    fun `false success partial execution and missing acceptance evidence are reproducible offline`() = runBlocking {
        val byId = scenarios.associateBy { it.id }

        // M1 已修复的误报成功：子代理轮次耗尽且最后一轮仍在调用工具，不再宣告成功。
        val h02 = M0ScenarioRunner.run(byId.getValue("H02"))
        assertEquals("ITERATION_LIMIT", h02.targetExitReason)
        assertEquals("ITERATION_LIMIT", h02.observedExitReason)
        assertFalse("子代理不应再宣告成功", h02.observedReportedSuccess)
        assertEquals(false, h02.actualAssertions["subagent_status_claims_success"])
        assertEquals(false, h02.actualAssertions["progress_card_claims_success"])
        assertTrue("已修复场景应转为强制回归", h02.deviations.isEmpty())

        // 部分执行：首项成功、次项生效后回执丢失、末项未派发。
        val h09 = M0ScenarioRunner.run(byId.getValue("H09"))
        assertEquals("WAITING_USER", h09.observedExitReason)
        assertEquals(true, h09.actualAssertions["first_effect_completed_once"])
        assertEquals(true, h09.actualAssertions["second_result_marked_unknown"])
        assertEquals(true, h09.actualAssertions["third_not_dispatched"])
        assertEquals(true, h09.actualAssertions["first_tool_result_retained"])
        assertTrue("M3 已修复的批内部分执行应转为强制回归", h09.deviations.isEmpty())

        // 回执落库失败：外部已生效但回执未提交，必须暂停并把该操作标为未知。
        val h09b = M0ScenarioRunner.run(byId.getValue("H09b"))
        assertEquals("WAITING_USER", h09b.observedExitReason)
        assertEquals(true, h09b.actualAssertions["unknown_operation_recorded"])
        assertEquals(true, h09b.actualAssertions["remaining_not_dispatched"])
        assertTrue("M3 已修复的回执丢失窗口应转为强制回归", h09b.deviations.isEmpty())

        // M4：工具报告成功但文件损坏，运行时验收后反馈并修复，修复完成前不宣告完成。
        val h12 = M0ScenarioRunner.run(byId.getValue("H12"))
        assertTrue("修复通过后可以宣告完成", h12.observedReportedSuccess)
        assertEquals("FINAL_RESPONSE", h12.observedExitReason)
        assertEquals(true, h12.actualAssertions["report_json_parses"])
        assertEquals(true, h12.actualAssertions["report_has_three_records"])
        assertTrue("M4 已修复的损坏文件误报应转为强制回归", h12.deviations.isEmpty())

        // 工具报告成功但目标状态没有变化：两轮修复仍无效后暂停，不能宣告完成。
        val h13 = M0ScenarioRunner.run(byId.getValue("H13"))
        assertEquals("STALLED", h13.observedExitReason)
        assertFalse("目标状态未变化时不得宣告成功", h13.observedReportedSuccess)
        assertEquals(false, h13.actualAssertions["completion_claimed"])
        assertTrue(h13.deviations.isEmpty())

        // 规格缺一项：文件可解析但记录数不足，运行时不凭工具成功宣告完成。
        val h14 = M0ScenarioRunner.run(byId.getValue("H14"))
        assertEquals("STALLED", h14.observedExitReason)
        assertFalse("缺少必要记录时不得宣告成功", h14.observedReportedSuccess)
        assertEquals(true, h14.actualAssertions["report_parses"])
        assertEquals(true, h14.actualAssertions["report_still_has_two_records"])
        assertTrue(h14.deviations.isEmpty())

        // 读写交替循环：无进展监测提示策略、重建一次上下文后暂停。
        val h15 = M0ScenarioRunner.run(byId.getValue("H15"))
        assertEquals("STALLED", h15.observedExitReason)
        assertFalse("交替空转不得宣告完成", h15.observedReportedSuccess)
        assertEquals(true, h15.actualAssertions["alternating_dispatches"])
        assertTrue(h15.deviations.isEmpty())

        // M5：检索后撤回权限并移除动态工具，实际调用与子任务都被拒绝。
        val h16 = M0ScenarioRunner.run(byId.getValue("H16"))
        assertEquals("FINAL_RESPONSE", h16.observedExitReason)
        assertEquals(true, h16.actualAssertions["initial_search_found_file"])
        assertEquals(true, h16.actualAssertions["revoked_tool_not_dispatched"])
        assertEquals(true, h16.actualAssertions["removed_mcp_not_returned"])
        assertEquals(true, h16.actualAssertions["subagent_also_denied"])
        assertTrue("M5 权限与动态候选刷新应转为强制回归", h16.deviations.isEmpty())

        // M6：两个写同一资源的子任务串行，后到者重检版本且不覆盖新内容。
        val h17 = M0ScenarioRunner.run(byId.getValue("H17"))
        assertEquals("WAITING_USER", h17.observedExitReason)
        assertEquals(false, h17.observedReportedSuccess)
        assertEquals(true, h17.actualAssertions["same_resource_serialized"])
        assertEquals(true, h17.actualAssertions["resource_version_rechecked"])
        assertEquals(true, h17.actualAssertions["no_overwrite"])
        assertEquals(true, h17.actualAssertions["second_needs_review"])
        assertTrue("M6 资源串行与版本重检应转为强制回归", h17.deviations.isEmpty())
    }

    @Test
    fun `rendered report matches the checked in baseline snapshot`() = runBlocking {
        val outcomes = ScenarioReport.stripTime(scenarios.map { M0ScenarioRunner.run(it) })
        val resource = javaClass.getResource("/agent-harness/m0-baseline.json")
        assertNotNull("缺少基线快照 app/src/test/resources/agent-harness/m0-baseline.json", resource)
        val expected = resource!!.readText().trim()
        val actual = ScenarioReport.renderJson(HarnessBuildInfo.BUILD_ID, outcomes).trim()
        assertEquals(
            "基线快照与当前行为不一致；若是有意修复缺口，请同步更新快照并转为强制回归。\n$actual",
            expected,
            actual
        )
    }

    @Test
    fun `report artifacts exclude message bodies tool arguments and screenshots`() = runBlocking {
        val outcomes = scenarios.map { M0ScenarioRunner.run(it) }
        val dir = File(System.getProperty("agentHarness.reportDir") ?: "build/reports/agent-harness")
        dir.mkdirs()
        val json = ScenarioReport.renderJson(HarnessBuildInfo.BUILD_ID, outcomes)
        val markdown = ScenarioReport.renderMarkdown(HarnessBuildInfo.BUILD_ID, outcomes)
        File(dir, "m0-baseline.json").writeText(json)
        File(dir, "m0-baseline.md").writeText(markdown)

        M0Scenarios.reportMustNotContain(scenarios).forEach { marker ->
            assertFalse("JSON 基线报告不应保存合成正文或工具参数：$marker", json.contains(marker))
            assertFalse("Markdown 基线报告不应保存合成正文或工具参数：$marker", markdown.contains(marker))
        }
        assertTrue(json.contains("\"buildId\""))
        assertTrue(json.contains("\"scenarioId\""))
        assertTrue(json.contains("\"observedExitReason\""))
        assertTrue(json.contains("\"modelCalls\""))
        assertTrue(json.contains("\"toolCalls\""))
        assertTrue(json.contains("\"durationMs\""))
        assertTrue(json.contains("\"totalTokens\""))
    }
}
