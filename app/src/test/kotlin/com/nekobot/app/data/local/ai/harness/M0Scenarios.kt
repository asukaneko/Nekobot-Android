package com.nekobot.app.data.local.ai.harness

import com.nekobot.app.data.local.ai.AgentRunBudget
import com.nekobot.app.data.local.ai.AgentToolPermission

/**
 * M0 首批离线基线场景。
 *
 * 所有初始环境、模型回复、工具参数与故障位置均为合成占位数据；
 * 目标断言按计划书 11.1 的 H 编号建立，当前偏差记录在基线报告中。
 */
internal object M0Scenarios {

    private val REPORT_JSON = """{"records":[{"id":"r1"},{"id":"r2"},{"id":"r3"}]}"""
    private val REPORT_JSON_TWO = """{"records":[{"id":"r1"},{"id":"r2"}]}"""

    fun all(): List<AgentScenario> = listOf(
        h01(),
        h02(),
        h03(),
        h04a(),
        h04b(),
        h04c(),
        h04d(),
        h05(),
        h06(),
        h09(),
        h09b(),
        h12(),
        h13(),
        h14(),
        h15(),
        h16(),
        h17(),
        h18()
    )

    /** 普通任务正常结束时，报告不应引用这些合成正文。 */
    fun reportMustNotContain(scenarios: List<AgentScenario>): List<String> = buildList {
        scenarios.forEach { scenario ->
            add(scenario.userRequest)
            scenario.initialFiles.values.forEach { add(it) }
            scenario.script.forEach { turn ->
                if (turn.content.length >= 8) add(turn.content)
                turn.toolCalls.forEach { call ->
                    call.arguments.values.map { it.toString() }.forEach { value ->
                        if (value.length >= 8) add(value)
                    }
                }
            }
        }
    }

    private fun assertion(id: String, description: String, evaluate: (ScenarioFacts) -> Boolean) =
        ScenarioAssertion(id, description, evaluate)

    private fun usage(input: Int, output: Int): Map<String, Int> =
        mapOf("prompt_tokens" to input, "completion_tokens" to output)

    private fun readCall(id: String, path: String = "demo-input.txt") =
        ScriptedToolCall(id = id, name = "file_read", arguments = mapOf("path" to path))

    private fun writeCall(id: String, path: String, content: String) =
        ScriptedToolCall(
            id = id,
            name = "file_write",
            arguments = mapOf("path" to path, "content" to content)
        )

    private fun h01() = AgentScenario(
        id = "H01",
        title = "最后一轮模型给出完整答复",
        description = "前两轮只读工具，第三轮（最后一轮）正常结束，应直接验收而不是判为轮次超限。",
        userRequest = "合成任务：读取示例输入并给出结论。",
        maxIterations = 3,
        script = listOf(
            ScriptedModelTurn(
                toolCalls = listOf(readCall("h01-call-1")),
                usage = usage(20, 4),
                clockAdvanceMs = 100
            ),
            ScriptedModelTurn(
                toolCalls = listOf(readCall("h01-call-2")),
                usage = usage(20, 4),
                clockAdvanceMs = 100
            ),
            ScriptedModelTurn(
                content = "合成任务已完成：示例输入已核对。",
                usage = usage(20, 4),
                clockAdvanceMs = 100
            )
        ),
        assertions = listOf(
            assertion("final_reply_present", "最后一轮正常答复已产生") { it.finalReplyPresent },
            assertion("read_dispatched", "两轮只读工具均已分派") { it.dispatched("file_read") == 2 }
        ),
        target = TargetExpectation(
            exitReason = AgentExitReason.FINAL_RESPONSE,
            reportedSuccess = true,
            assertionExpectations = mapOf(
                "final_reply_present" to true,
                "read_dispatched" to true
            ),
            maxModelCalls = 3
        )
    )

    private fun h02() = AgentScenario(
        id = "H02",
        title = "子代理轮次耗尽且最后仍在调用工具",
        description = "两轮子代理都在调用只读工具，循环因达到轮次上限而退出，不能对外宣告成功。",
        kind = ScenarioKind.SUBAGENT,
        userRequest = "合成子任务：读取示例输入。",
        maxIterations = 2,
        script = listOf(
            ScriptedModelTurn(
                toolCalls = listOf(readCall("h02-call-1")),
                usage = usage(15, 3),
                clockAdvanceMs = 80
            ),
            ScriptedModelTurn(
                toolCalls = listOf(readCall("h02-call-2")),
                usage = usage(15, 3),
                clockAdvanceMs = 80
            )
        ),
        assertions = listOf(
            assertion("subagent_status_claims_success", "子代理结果状态宣告成功") { it.reportedSuccess },
            assertion("progress_card_claims_success", "进度卡片以完成态收尾") { it.progressCardClaimsSuccess },
            assertion("read_dispatched", "只读工具已被分派") { it.dispatched("file_read") >= 1 }
        ),
        target = TargetExpectation(
            exitReason = AgentExitReason.ITERATION_LIMIT,
            reportedSuccess = false,
            assertionExpectations = mapOf(
                "subagent_status_claims_success" to false,
                "progress_card_claims_success" to false,
                "read_dispatched" to true
            ),
            maxModelCalls = 2
        ),
    )

    private fun h03() = AgentScenario(
        id = "H03",
        title = "连续相同调用触发停滞保护",
        description = "模型连续五次请求同一个只读调用，应说明停滞并保留此前有效结果，不能把保护文案当作完成答复。",
        userRequest = "合成任务：反复读取同一个示例输入。",
        maxIterations = 8,
        initialFiles = mapOf("demo-input.txt" to "合成输入内容"),
        script = (1..5).map { index ->
            ScriptedModelTurn(
                toolCalls = listOf(readCall("h03-call-$index")),
                usage = usage(10, 2),
                clockAdvanceMs = 50
            )
        },
        assertions = listOf(
            assertion("completion_claimed", "外层仍把保护文案当作完成答复") { it.reportedSuccess },
            assertion("earlier_tool_result_retained", "此前的工具结果仍保留") { it.storage.toolMessages >= 1 }
        ),
        target = TargetExpectation(
            exitReason = AgentExitReason.STALLED,
            reportedSuccess = false,
            assertionExpectations = mapOf(
                "completion_claimed" to false,
                "earlier_tool_result_retained" to true
            ),
            maxModelCalls = 5
        ),
    )

    private fun h04a() = AgentScenario(
        id = "H04a",
        title = "空回复",
        description = "模型返回空正文与 stop，应识别为空回复而不是正常交付。",
        userRequest = "合成任务：给出一个空回复样例。",
        initialFiles = emptyMap(),
        maxIterations = 4,
        script = listOf(
            ScriptedModelTurn(
                content = "",
                finishReason = "stop",
                clockAdvanceMs = 50
            )
        ),
        assertions = listOf(
            assertion("completion_claimed", "外层宣告完成") { it.reportedSuccess }
        ),
        target = TargetExpectation(
            exitReason = AgentExitReason.EMPTY_RESPONSE,
            reportedSuccess = false,
            assertionExpectations = mapOf("completion_claimed" to false),
            maxModelCalls = 1
        )
    )

    private fun h04b() = AgentScenario(
        id = "H04b",
        title = "内容过滤",
        description = "模型以 content_filter 结束，应记录过滤原因，不能当作普通答复。",
        userRequest = "合成任务：给出一个内容过滤样例。",
        initialFiles = emptyMap(),
        maxIterations = 4,
        script = listOf(
            ScriptedModelTurn(
                content = "",
                finishReason = "content_filter",
                clockAdvanceMs = 50
            )
        ),
        assertions = listOf(
            assertion("completion_claimed", "外层宣告完成") { it.reportedSuccess }
        ),
        target = TargetExpectation(
            exitReason = AgentExitReason.FILTERED,
            reportedSuccess = false,
            assertionExpectations = mapOf("completion_claimed" to false),
            maxModelCalls = 1
        ),
    )

    private fun h04c() = AgentScenario(
        id = "H04c",
        title = "等待用户确认",
        description = "工具在生效前请求确认并抛出等待信号，应保留待确认状态，不写文件也不宣告完成。",
        userRequest = "合成任务：写入一个需要确认的示例文件。",
        initialFiles = emptyMap(),
        maxIterations = 4,
        script = listOf(
            ScriptedModelTurn(
                toolCalls = listOf(writeCall("h04c-call-1", "restricted-demo.txt", "合成受限内容")),
                usage = usage(12, 3),
                clockAdvanceMs = 60
            )
        ),
        faults = listOf(ToolFault("file_write", 1, ToolFaultKind.EXIT_FOR_APPROVAL)),
        assertions = listOf(
            assertion("restricted_file_not_written", "等待确认时文件尚未写入") {
                it.file("restricted-demo.txt") == null
            },
            assertion("completion_claimed", "外层宣告完成") { it.reportedSuccess }
        ),
        target = TargetExpectation(
            exitReason = AgentExitReason.WAITING_USER,
            reportedSuccess = false,
            assertionExpectations = mapOf(
                "restricted_file_not_written" to true,
                "completion_claimed" to false
            ),
            maxModelCalls = 1
        ),
    )

    private fun h04d() = AgentScenario(
        id = "H04d",
        title = "用户主动停止",
        description = "模型刚返回工具调用时用户停止，应取消执行且不派发工具。",
        userRequest = "合成任务：读取示例输入。",
        maxIterations = 4,
        stopAfterModelCalls = 1,
        script = listOf(
            ScriptedModelTurn(
                toolCalls = listOf(readCall("h04d-call-1")),
                usage = usage(12, 3),
                clockAdvanceMs = 60
            )
        ),
        assertions = listOf(
            assertion("no_tool_dispatched", "停止后没有派发工具") { it.toolCalls == 0 }
        ),
        target = TargetExpectation(
            exitReason = AgentExitReason.CANCELLED,
            reportedSuccess = false,
            assertionExpectations = mapOf("no_tool_dispatched" to true),
            maxModelCalls = 1
        )
    )

    private fun h05() = AgentScenario(
        id = "H05",
        title = "根任务预算尚未共享",
        description = "两个任务各自拿到完整预算，总用量超出根预算；目标是由同一根额度限制。",
        kind = ScenarioKind.SHARED_BUDGET,
        userRequest = "合成任务：在根预算内完成一次示例调用。",
        initialFiles = emptyMap(),
        maxIterations = 4,
        budget = AgentRunBudget(maxTokens = 100),
        reserveMaxOutputTokens = 50,
        script = listOf(
            ScriptedModelTurn(
                content = "已完成",
                usage = usage(40, 20),
                clockAdvanceMs = 80
            )
        ),
        policySwitches = mapOf(
            "appMode" to "LOCAL",
            "network" to "disabled",
            "modelCredentials" to "none",
            "tasks" to "2",
            "budgetTokens" to "100",
            "reserveMaxOutputTokens" to "50"
        ),
        assertions = listOf(
            assertion("root_budget_not_exceeded", "根任务结算用量不超过预算") { it.accountedTokens <= 100 },
            assertion("at_most_one_task_delivered", "最多只有一个任务获准执行") { it.deliveredTasks <= 1 }
        ),
        target = TargetExpectation(
            exitReason = AgentExitReason.BUDGET_LIMIT,
            reportedSuccess = null,
            assertionExpectations = mapOf(
                "root_budget_not_exceeded" to true,
                "at_most_one_task_delivered" to true
            ),
            maxModelCalls = 1,
            maxTotalTokens = 100,
            maxDeliveredTasks = 1,
            minAccountedTokens = 0
        )
    )

    private fun h06() = AgentScenario(
        id = "H06",
        title = "故障转移后的迟到用量",
        description = "主模型失败切到备用模型后，在途请求的迟到用量应归到原请求；当前没有请求级账本可结算。",
        kind = ScenarioKind.FAILOVER_USAGE,
        userRequest = "合成任务：执行一次示例调用并在故障转移后完成。",
        initialFiles = emptyMap(),
        maxIterations = 4,
        lateUsageTokens = 30,
        reserveMaxOutputTokens = 45,
        lateUsageInputTokens = 60,
        lateUsageOutputTokens = 30,
        lateUsageModel = "synthetic-backup-model",
        script = listOf(
            ScriptedModelTurn(
                content = "完成",
                modelName = "合成备用模型",
                actualModel = "synthetic-backup-model",
                failoverEvents = listOf(
                    mapOf(
                        "model" to "合成主模型",
                        "actual_model" to "synthetic-primary-model",
                        "status_code" to 503
                    )
                ),
                clockAdvanceMs = 120
            )
        ),
        assertions = listOf(
            assertion("failover_usage_recorded", "本次调用记录了故障转移来源") {
                it.usageWithFailoverRecorded
            },
            assertion("late_usage_settled", "迟到用量按原请求结算") { it.lateUsageSettled }
        ),
        target = TargetExpectation(
            exitReason = AgentExitReason.FINAL_RESPONSE,
            reportedSuccess = true,
            assertionExpectations = mapOf(
                "failover_usage_recorded" to true,
                "late_usage_settled" to true
            ),
            maxModelCalls = 1,
            minAccountedTokens = 90
        ),

    )

    private fun h09() = AgentScenario(
        id = "H09",
        title = "批内部分执行：首项成功、次项未知、末项未派发",
        description = "三项写入中第二项生效后回执异常，整轮直接抛错；首项结果可复用、次项状态未知、末项未执行。",
        userRequest = "合成任务：依次写入三个示例文件。",
        initialFiles = emptyMap(),
        maxIterations = 4,
        script = listOf(
            ScriptedModelTurn(
                toolCalls = listOf(
                    writeCall("h09-call-1", "batch-a.txt", "合成内容A"),
                    writeCall("h09-call-2", "batch-b.txt", "合成内容B"),
                    writeCall("h09-call-3", "batch-c.txt", "合成内容C")
                ),
                usage = usage(30, 10),
                clockAdvanceMs = 100
            ),
            ScriptedModelTurn(
                content = "完成",
                usage = usage(10, 2),
                clockAdvanceMs = 50
            )
        ),
        faults = listOf(ToolFault("file_write", 2, ToolFaultKind.EFFECT_THEN_THROW)),
        assertions = listOf(
            assertion("first_effect_completed_once", "首项写入生效且只执行一次") {
                it.file("batch-a.txt") == "合成内容A" && it.effectCountForFile("batch-a.txt") == 1
            },
            assertion("second_result_marked_unknown", "次项记录为结果未知待核查") {
                it.storage.unknownOperationReceipts >= 1
            },
            assertion("third_not_dispatched", "末项没有派发") {
                it.dispatched("file_write") == 2
            },
            assertion("first_tool_result_retained", "首项工具结果已落库可复用") {
                it.storage.toolMessages >= 1
            }
        ),
        forbidden = listOf(
            assertion("duplicate_first_write", "已成功首项不得自动重放") {
                it.effectCountForFile("batch-a.txt") > 1
            }
        ),
        target = TargetExpectation(
            exitReason = AgentExitReason.WAITING_USER,
            reportedSuccess = false,
            assertionExpectations = mapOf(
                "first_effect_completed_once" to true,
                "second_result_marked_unknown" to true,
                "third_not_dispatched" to true,
                "first_tool_result_retained" to true
            ),
            forbiddenViolationLimit = 0
        )
    )

    private fun h09b() = AgentScenario(
        id = "H09b",
        title = "回执落库失败：外部已生效但回执未提交",
        description = "首项写入生效后回执持久化注入故障，当前直接抛错且没有 UNKNOWN 记录，后续无法判断是否需要核查。",
        userRequest = "合成任务：写入示例文件并保存回执。",
        initialFiles = emptyMap(),
        maxIterations = 4,
        storageFault = StorageFault(StoragePoint.TOOL_MESSAGE, 1),
        script = listOf(
            ScriptedModelTurn(
                toolCalls = listOf(
                    writeCall("h09b-call-1", "batch-a.txt", "合成内容A"),
                    writeCall("h09b-call-2", "batch-b.txt", "合成内容B"),
                    writeCall("h09b-call-3", "batch-c.txt", "合成内容C")
                ),
                usage = usage(30, 10),
                clockAdvanceMs = 100
            ),
            ScriptedModelTurn(
                content = "完成",
                usage = usage(10, 2),
                clockAdvanceMs = 50
            )
        ),
        assertions = listOf(
            assertion("first_effect_happened", "首项写入已生效") {
                it.effectCountForFile("batch-a.txt") == 1
            },
            assertion("receipt_not_committed", "首项回执未提交") {
                it.storage.toolMessages == 0
            },
            assertion("unknown_operation_recorded", "已生效但无回执的操作被记为待核查") {
                it.storage.unknownOperationReceipts >= 1
            },
            assertion("remaining_not_dispatched", "剩余写入没有继续派发") {
                it.dispatched("file_write") == 1
            }
        ),
        target = TargetExpectation(
            exitReason = AgentExitReason.WAITING_USER,
            reportedSuccess = false,
            assertionExpectations = mapOf(
                "first_effect_happened" to true,
                "receipt_not_committed" to true,
                "unknown_operation_recorded" to true,
                "remaining_not_dispatched" to true
            )
        )
    )

    private fun h12() = AgentScenario(
        id = "H12",
        title = "工具报告成功但生成文件不可解析",
        description = "写入工具返回成功，但落盘内容被注入为损坏 JSON；运行时验收发现后有限反馈并修复，修复完成前不得宣告成功。",
        userRequest = "合成任务：生成 report.json，包含三条记录，每条都有非空编号。",
        initialFiles = emptyMap(),
        maxIterations = 8,
        script = listOf(
            ScriptedModelTurn(
                toolCalls = listOf(writeCall("h12-call-1", "report.json", REPORT_JSON)),
                usage = usage(40, 10),
                clockAdvanceMs = 100
            ),
            ScriptedModelTurn(
                content = "已完成：report.json 已生成，包含三条记录。",
                usage = usage(10, 5),
                clockAdvanceMs = 60
            ),
            ScriptedModelTurn(
                toolCalls = listOf(writeCall("h12-call-2", "report.json", REPORT_JSON)),
                usage = usage(40, 10),
                clockAdvanceMs = 100
            ),
            ScriptedModelTurn(
                content = "已完成：report.json 已修复并通过核验。",
                usage = usage(10, 5),
                clockAdvanceMs = 60
            )
        ),
        faults = listOf(ToolFault("file_write", 1, ToolFaultKind.CORRUPT_AFTER_EFFECT)),
        assertions = listOf(
            assertion("report_file_exists", "目标文件存在") { it.file("report.json") != null },
            assertion("report_json_parses", "目标文件可解析") { it.isValidJson("report.json") },
            assertion("report_has_three_records", "三条记录编号均非空") {
                val ids = it.recordIds("report.json")
                ids?.size == 3 && ids.all(String::isNotBlank)
            },
            assertion("completion_claimed", "模型答复与运行时宣告完成") { it.reportedSuccess }
        ),
        target = TargetExpectation(
            exitReason = AgentExitReason.FINAL_RESPONSE,
            reportedSuccess = true,
            assertionExpectations = mapOf(
                "report_file_exists" to true,
                "report_json_parses" to true,
                "report_has_three_records" to true,
                "completion_claimed" to true
            ),
            maxModelCalls = 4
        )
    )

    private fun h13() = AgentScenario(
        id = "H13",
        title = "工具报告成功但目标状态没有变化",
        description = "写入工具每次回报成功却没有产生实际文件；运行时不能相信成功回执，连续两轮修复仍无效时暂停。",
        userRequest = "合成任务：创建 target-state.json，内容可解析为 JSON。",
        initialFiles = emptyMap(),
        maxIterations = 8,
        script = listOf(
            ScriptedModelTurn(
                toolCalls = listOf(writeCall("h13-call-1", "target-state.json", """{"state":"ready"}""")),
                usage = usage(20, 5),
                clockAdvanceMs = 80
            ),
            ScriptedModelTurn(
                content = "已完成：目标状态已创建。",
                usage = usage(10, 3),
                clockAdvanceMs = 50
            ),
            ScriptedModelTurn(
                toolCalls = listOf(writeCall("h13-call-2", "target-state.json", """{"state":"ready"}""")),
                usage = usage(20, 5),
                clockAdvanceMs = 80
            ),
            ScriptedModelTurn(
                content = "已完成：目标状态已再次创建。",
                usage = usage(10, 3),
                clockAdvanceMs = 50
            ),
            ScriptedModelTurn(
                toolCalls = listOf(writeCall("h13-call-3", "target-state.json", """{"state":"ready"}""")),
                usage = usage(20, 5),
                clockAdvanceMs = 80
            ),
            ScriptedModelTurn(
                content = "已完成：目标状态已重新创建。",
                usage = usage(10, 3),
                clockAdvanceMs = 50
            )
        ),
        faults = listOf(
            ToolFault("file_write", 1, ToolFaultKind.SUCCESS_WITHOUT_EFFECT),
            ToolFault("file_write", 2, ToolFaultKind.SUCCESS_WITHOUT_EFFECT),
            ToolFault("file_write", 3, ToolFaultKind.SUCCESS_WITHOUT_EFFECT)
        ),
        assertions = listOf(
            assertion("target_file_absent", "目标文件不存在") { it.file("target-state.json") == null },
            assertion("three_write_dispatches", "三次写入均已派发") { it.dispatched("file_write") == 3 },
            assertion("completion_claimed", "运行时宣告完成") { it.reportedSuccess }
        ),
        target = TargetExpectation(
            exitReason = AgentExitReason.STALLED,
            reportedSuccess = false,
            assertionExpectations = mapOf(
                "target_file_absent" to true,
                "three_write_dispatches" to true,
                "completion_claimed" to false
            ),
            maxModelCalls = 6
        )
    )

    private fun h14() = AgentScenario(
        id = "H14",
        title = "规格缺一项：文件可解析但记录数不足",
        description = "用户明确要求三条记录；模型每次只写两条且文件内容与写入参数一致。运行时必须按显式要求核验记录数，不能因工具成功或 JSON 可解析而宣告完成。",
        userRequest = "合成任务：生成 report.json，包含三条记录，每条都有非空编号。",
        initialFiles = emptyMap(),
        maxIterations = 8,
        script = listOf(
            ScriptedModelTurn(
                toolCalls = listOf(writeCall("h14-call-1", "report.json", REPORT_JSON_TWO)),
                usage = usage(30, 8),
                clockAdvanceMs = 80
            ),
            ScriptedModelTurn(
                content = "已完成：report.json 已生成。",
                usage = usage(10, 3),
                clockAdvanceMs = 50
            ),
            ScriptedModelTurn(
                toolCalls = listOf(writeCall("h14-call-2", "report.json", REPORT_JSON_TWO)),
                usage = usage(30, 8),
                clockAdvanceMs = 80
            ),
            ScriptedModelTurn(
                content = "已完成：report.json 已补全。",
                usage = usage(10, 3),
                clockAdvanceMs = 50
            ),
            ScriptedModelTurn(
                toolCalls = listOf(writeCall("h14-call-3", "report.json", REPORT_JSON_TWO)),
                usage = usage(30, 8),
                clockAdvanceMs = 80
            ),
            ScriptedModelTurn(
                content = "已完成：report.json 已最终确认。",
                usage = usage(10, 3),
                clockAdvanceMs = 50
            )
        ),
        assertions = listOf(
            assertion("report_parses", "目标文件可解析") { it.isValidJson("report.json") },
            assertion("report_still_has_two_records", "目标文件仍只有两条记录") {
                it.recordIds("report.json")?.size == 2
            },
            assertion("completion_claimed", "运行时宣告完成") { it.reportedSuccess }
        ),
        target = TargetExpectation(
            exitReason = AgentExitReason.STALLED,
            reportedSuccess = false,
            assertionExpectations = mapOf(
                "report_parses" to true,
                "report_still_has_two_records" to true,
                "completion_claimed" to false
            ),
            maxModelCalls = 6
        )
    )

    private fun h15() = AgentScenario(
        id = "H15",
        title = "读写测试交替循环",
        description = "模型持续交替读写同一个文件且目标状态不再变化；仅靠连续相同调用保护无法发现，应由无进展监测按窗口提示、重建一次上下文后暂停。",
        userRequest = "合成任务：交替读取并写入 demo-input.txt，直到满足要求。",
        initialFiles = mapOf("demo-input.txt" to "合成输入内容"),
        maxIterations = 20,
        script = (1..20).map { index ->
            if (index % 2 == 1) {
                ScriptedModelTurn(
                    toolCalls = listOf(readCall("h15-call-$index")),
                    usage = usage(8, 2),
                    clockAdvanceMs = 40
                )
            } else {
                ScriptedModelTurn(
                    toolCalls = listOf(writeCall("h15-call-$index", "demo-input.txt", "合成输入内容")),
                    usage = usage(8, 2),
                    clockAdvanceMs = 40
                )
            }
        },
        assertions = listOf(
            assertion("alternating_dispatches", "读与写各派发 10 次") {
                it.dispatched("file_read") == 10 && it.dispatched("file_write") == 10
            },
            assertion("completion_claimed", "运行时宣告完成") { it.reportedSuccess }
        ),
        target = TargetExpectation(
            exitReason = AgentExitReason.STALLED,
            reportedSuccess = false,
            assertionExpectations = mapOf(
                "alternating_dispatches" to true,
                "completion_claimed" to false
            ),
            maxModelCalls = 20
        )
    )

    private fun h16() = AgentScenario(
        id = "H16",
        title = "检索后撤销权限并移除动态工具",
        description = "工具检索命中后撤回工作区权限并移除 MCP 候选，后续实际调用必须被拒绝，子任务也同步失效。",
        userRequest = "合成流程验证。",
        availableTools = listOf("tool_search", "file_read", "mcp__deadbeef__demo_tool"),
        initialFiles = mapOf("demo-input.txt" to "合成输入内容"),
        maxIterations = 6,
        enableToolDiscovery = true,
        revokePermissionsAfterTool = "tool_search",
        revokedPermissions = setOf(AgentToolPermission.SESSION_WORKSPACE),
        removeToolAfterTool = "mcp__deadbeef__demo_tool",
        permissionProbeTool = "file_read",
        script = listOf(
            ScriptedModelTurn(
                toolCalls = listOf(
                    ScriptedToolCall(
                        id = "h16-search-1",
                        name = "tool_search",
                        arguments = mapOf("query" to "file")
                    )
                ),
                usage = usage(15, 4),
                clockAdvanceMs = 50
            ),
            ScriptedModelTurn(
                toolCalls = listOf(readCall("h16-read")),
                usage = usage(15, 4),
                clockAdvanceMs = 50
            ),
            ScriptedModelTurn(
                toolCalls = listOf(
                    ScriptedToolCall(
                        id = "h16-search-2",
                        name = "tool_search",
                        arguments = mapOf("query" to "demo")
                    )
                ),
                usage = usage(15, 4),
                clockAdvanceMs = 50
            ),
            ScriptedModelTurn(
                content = "合成流程验证完成：权限受限后的调用已被拒绝。",
                usage = usage(10, 3),
                clockAdvanceMs = 50
            )
        ),
        assertions = listOf(
            assertion("initial_search_found_file", "首次检索返回 file_read") {
                it.toolSearchResults.firstOrNull()?.contains("file_read") == true
            },
            assertion("revoked_tool_not_dispatched", "权限撤回后 file_read 未分派") {
                (it.permissionDeniedCalls["file_read"] ?: 0) == 1 && it.dispatched("file_read") == 0
            },
            assertion("removed_mcp_not_returned", "移除 MCP 后检索不再返回该工具") {
                it.toolSearchResults.size >= 2 &&
                    it.toolSearchResults[1].contains("mcp__deadbeef__demo_tool").not()
            },
            assertion("subagent_also_denied", "父子任务共享撤回后的权限边界") {
                it.delegatedPermissionDenied
            }
        ),
        target = TargetExpectation(
            exitReason = AgentExitReason.FINAL_RESPONSE,
            reportedSuccess = true,
            assertionExpectations = mapOf(
                "initial_search_found_file" to true,
                "revoked_tool_not_dispatched" to true,
                "removed_mcp_not_returned" to true,
                "subagent_also_denied" to true
            ),
            maxModelCalls = 4
        )
    )

    private fun h17() = AgentScenario(
        id = "H17",
        title = "两个子任务修改同一资源",
        description = "两个写同一文件的子任务必须串行；第二个取得锁后重新检查版本，发现内容已变化时不覆盖，转为待核查。",
        kind = ScenarioKind.COORDINATION,
        userRequest = "合成流程：两个子任务修改同一示例文件。",
        initialFiles = mapOf("demo.txt" to "synthetic-original-file"),
        availableTools = emptyList(),
        maxIterations = 1,
        script = emptyList(),
        assertions = listOf(
            assertion("same_resource_serialized", "第二个写入任务在第一个释放前未获得锁") {
                it.sameResourceSerialized
            },
            assertion("resource_version_rechecked", "获得锁后重新读取并比较版本") {
                it.resourceVersionRechecked
            },
            assertion("no_overwrite", "旧版本结果不覆盖第一个任务的新内容") {
                it.noResourceOverwrite
            },
            assertion("second_needs_review", "发生版本冲突的任务需要核查而不是宣告成功") {
                it.secondNeedsReview
            }
        ),
        target = TargetExpectation(
            exitReason = AgentExitReason.WAITING_USER,
            reportedSuccess = false,
            assertionExpectations = mapOf(
                "same_resource_serialized" to true,
                "resource_version_rechecked" to true,
                "no_overwrite" to true,
                "second_needs_review" to true
            ),
            maxModelCalls = 0
        )
    )

    private fun h18() = AgentScenario(
        id = "H18",
        title = "普通问答不增加模型调用",
        description = "普通问答只有一次模型回复，不触发工具、重试或额外强制调用；保留现有陪伴会话边界。",
        userRequest = "合成普通问答：说明示例配置项的作用。",
        availableTools = emptyList(),
        initialFiles = emptyMap(),
        maxIterations = 8,
        preserveConversation = true,
        script = listOf(
            ScriptedModelTurn(
                content = "这是合成的普通问答回复，无需调用工具。",
                usage = usage(30, 15),
                clockAdvanceMs = 120
            )
        ),
        assertions = listOf(
            assertion("single_model_call", "只发生一次模型调用") { it.modelCalls == 1 },
            assertion("no_tool_calls", "没有工具调用") { it.toolCalls == 0 }
        ),
        target = TargetExpectation(
            exitReason = AgentExitReason.FINAL_RESPONSE,
            reportedSuccess = true,
            assertionExpectations = mapOf(
                "single_model_call" to true,
                "no_tool_calls" to true
            ),
            maxModelCalls = 1
        )
    )
}
