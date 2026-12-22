package com.nekobot.app.data.local.ai

import com.nekobot.app.data.local.db.BuiltinTools
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentToolDiscoveryTest {
    @Test
    fun readOnlyExposureAndDispatchAgreeOnExternalActions() {
        val scope = AgentToolPermissionScope.all().without(setOf(AgentToolPermission.WRITE))
        for (id in listOf("send_message", "send_sticker", "browser_use", "workspace_send_file")) {
            assertFalse(id, scope.allows(id))
            assertFalse(id, AgentTaskCoordination.allowedInReadOnlyTask(id))
        }
        for (id in listOf("tool_search", "agent_evidence_read")) {
            assertTrue(id, scope.allows(id))
            assertTrue(id, AgentTaskCoordination.allowedInReadOnlyTask(id))
            assertTrue(id, id in SessionToolCatalog.staticToolIds)
            assertTrue(id, com.nekobot.app.ui.components.toolNameResId(id) != 0)
            assertTrue(id, com.nekobot.app.ui.components.toolDescResId(id) != 0)
        }
    }


    private fun definition(name: String, description: String): Map<String, Any> =
        mapOf(
            "type" to "function",
            "function" to mapOf(
                "name" to name,
                "description" to description,
                "parameters" to mapOf("type" to "object", "properties" to emptyMap<String, Any>())
            )
        )

    private fun toolSearchDefinition(): Map<String, Any> =
        definition(TOOL_SEARCH, "按关键词检索当前会话可用但尚未加载的工具")

    private fun customDefinitions(count: Int): List<Map<String, Any>> =
        (1..count).map { index ->
            definition(
                "custom_tool_${index.toString().padStart(2, '0')}",
                "合成测试工具 $index，用于验证按需加载与权限过滤。" + "说明".repeat(80)
            )
        }

    @Test
    fun `工具定义超过输入预算百分之十五时启用按需发现`() {
        val definitions = buildLocalAgentToolDefinitions()
        val exposure = AgentToolExposure(
            initialDefinitions = definitions,
            inputBudgetTokensProvider = { 1_000 },
            initialQuery = "读取示例文件",
            permissionScopeProvider = { AgentToolPermissionScope.all() }
        )

        val visible = exposure.visibleTools(emptyList())
        val snapshot = exposure.snapshot()

        assertTrue("真实工具集应超过 15% 阈值", snapshot.onDemand)
        assertTrue("按需模式必须保留工具搜索", visible.any { toolNameOf(it) == TOOL_SEARCH })
        assertTrue("按需模式不应发送完整工具清单", visible.size < definitions.size)
        assertTrue(
            "可见定义 Token 必须小于完整定义",
            snapshot.visibleDefinitionTokens < snapshot.candidateDefinitionTokens
        )
    }

    @Test
    fun `小工具集继续保持完整列表`() {
        val definitions = listOf(toolSearchDefinition(), definition("file_read", "读取示例文件"))
        val exposure = AgentToolExposure(
            initialDefinitions = definitions,
            inputBudgetTokensProvider = { 100_000 },
            initialQuery = "读取文件",
            permissionScopeProvider = { AgentToolPermissionScope.all() }
        )

        val visible = exposure.visibleTools(emptyList())

        assertEquals(2, visible.size)
        assertFalse(exposure.snapshot().onDemand)
    }

    @Test
    fun `搜索工具关闭时退回完整过滤列表`() {
        val definitions = customDefinitions(12)
        val exposure = AgentToolExposure(
            initialDefinitions = definitions,
            inputBudgetTokensProvider = { 1 },
            initialQuery = "custom",
            forceOnDemand = true,
            permissionScopeProvider = { AgentToolPermissionScope.all() }
        )

        val visible = exposure.visibleTools(emptyList())

        assertEquals(definitions.size, visible.size)
        assertFalse(exposure.snapshot().onDemand)
    }

    @Test
    fun `首轮最多加载五个检索候选且搜索可继续扩展`() {
        val definitions = listOf(toolSearchDefinition()) + customDefinitions(20)
        val exposure = AgentToolExposure(
            initialDefinitions = definitions,
            inputBudgetTokensProvider = { 1 },
            initialQuery = "custom tool",
            forceOnDemand = true,
            permissionScopeProvider = { AgentToolPermissionScope.all() }
        )

        val initial = exposure.visibleTools(emptyList())
        val initialVisibleCandidates = initial.mapNotNull(::toolNameOf)
            .filter { it != TOOL_SEARCH }
        assertEquals(5, initialVisibleCandidates.size)

        val outcome = exposure.search("custom", requestedLimit = 7)
        assertEquals(7, outcome.names.size)
        assertTrue(outcome.names.none { it in initialVisibleCandidates })

        val expanded = exposure.visibleTools(emptyList()).mapNotNull(::toolNameOf).toSet()
        assertTrue("检索结果必须与下一轮实际提供的工具一致", expanded.containsAll(outcome.names))
        assertEquals(initialVisibleCandidates.size + 7, expanded.size - 1)
    }

    @Test
    fun `检索不会暴露未授权或当前不可用的工具`() {
        val definitions = listOf(
            toolSearchDefinition(),
            definition("file_read", "读取工作区文件"),
            definition("file_write", "写入工作区文件"),
            definition("exec_command", "执行终端命令")
        )
        val scope = AgentToolPermissionScope(
            setOf(AgentToolPermission.READ_ONLY, AgentToolPermission.SESSION_WORKSPACE)
        )
        val exposure = AgentToolExposure(
            initialDefinitions = definitions,
            permissionScopeProvider = { scope },
            availability = { it != "file_write" },
            inputBudgetTokensProvider = { 1 },
            forceOnDemand = true,
            initialQuery = "file"
        )

        val visible = exposure.visibleTools(emptyList()).mapNotNull(::toolNameOf)

        assertTrue(visible.contains("file_read"))
        assertFalse(visible.contains("file_write"))
        assertFalse(visible.contains("exec_command"))
        assertTrue(exposure.search("write").names.isEmpty())
        assertTrue(exposure.search("command").names.isEmpty())
    }

    @Test
    fun `检索后撤销权限会立即从可见列表与执行判断中移除工具`() {
        val definitions = listOf(
            toolSearchDefinition(),
            definition("file_read", "读取工作区文件"),
            definition("file_write", "写入工作区文件")
        )
        val access = AgentToolAccessController(
            initialScope = AgentToolPermissionScope.all(),
            availability = { true }
        )
        val exposure = AgentToolExposure(
            initialDefinitions = definitions,
            permissionScopeProvider = { access.currentScope() },
            inputBudgetTokensProvider = { 1 },
            forceOnDemand = true,
            initialQuery = "file"
        )

        exposure.visibleTools(emptyList())
        access.revoke(setOf(AgentToolPermission.SESSION_WORKSPACE))
        val afterRevoke = exposure.visibleTools(emptyList()).mapNotNull(::toolNameOf)

        assertFalse(afterRevoke.contains("file_read"))
        assertFalse(afterRevoke.contains("file_write"))
        assertFalse(access.allows("file_read"))
        assertTrue(access.allows(TOOL_SEARCH))
        assertFalse(exposure.isCurrentlyAvailable("file_read"))
    }

    @Test
    fun `动态候选移除后检索与执行都不可再用`() {
        val current = mutableListOf(
            toolSearchDefinition(),
            definition("file_read", "读取工作区文件")
        )
        val exposure = AgentToolExposure(
            initialDefinitions = current.toList(),
            candidateProvider = { current.toList() },
            permissionScopeProvider = { AgentToolPermissionScope.all() },
            inputBudgetTokensProvider = { 1 },
            forceOnDemand = true,
            initialQuery = "file"
        )

        exposure.visibleTools(emptyList())
        current.removeAll { toolNameOf(it) == "file_read" }

        val afterRemoval = exposure.visibleTools(emptyList()).mapNotNull(::toolNameOf)
        assertFalse(afterRemoval.contains("file_read"))
        assertTrue(exposure.search("file").names.isEmpty())
        assertFalse(exposure.isCurrentlyAvailable("file_read"))
    }

    @Test
    fun `子任务默认只允许父任务已经暴露的工具`() {
        val definitions = listOf(
            toolSearchDefinition(),
            definition("custom_allowed", "允许的合成工具"),
            definition("custom_blocked", "尚未暴露的合成工具")
        )
        val parentAccess = AgentToolAccessController(AgentToolPermissionScope.all())
        val exposure = AgentToolExposure(
            initialDefinitions = definitions,
            permissionScopeProvider = { parentAccess.currentScope() },
            inputBudgetTokensProvider = { 1 },
            forceOnDemand = true,
            initialQuery = "allowed"
        )

        exposure.visibleTools(emptyList())
        val childAccess = parentAccess.delegatedToExposure(exposure)

        assertTrue(childAccess.allows("custom_allowed"))
        assertFalse(childAccess.allows("custom_blocked"))

        exposure.search("blocked")
        assertTrue("显式检索后子任务可在父权限范围内使用新工具", childAccess.allows("custom_blocked"))

        parentAccess.revoke(setOf(AgentToolPermission.WRITE))
        assertFalse("父任务撤回权限后子任务同步失效", childAccess.allows("custom_blocked"))
    }

    @Test
    fun `验证器只读范围没有写入权限`() {
        val readOnly = AgentToolPermissionScope.readOnlyWorkspace()

        assertTrue(readOnly.allows("file_read"))
        assertTrue(readOnly.allows("workspace_list_files"))
        assertFalse(readOnly.allows("file_write"))
        assertFalse(readOnly.allows("exec_command"))
        assertFalse(readOnly.allows("android_ui_click"))
        assertTrue(readOnly.allows("tool_search"))
    }

    @Test
    fun `收窄应用数据权限后沙箱不再挂载宿主目录`() {
        val all = AgentToolPermissionScope.all()
        val narrowed = all.without(setOf(AgentToolPermission.APP_DATA))

        assertTrue(sandboxHostProcAccess(isolateCompanionMemory = false, scope = all))
        assertFalse(sandboxHostProcAccess(isolateCompanionMemory = false, scope = narrowed))
        assertFalse(sandboxHostProcAccess(isolateCompanionMemory = true, scope = all))
        assertTrue("关闭宿主目录后仍可在无网络隔离的前提下执行受限命令", narrowed.allows("exec_command"))
    }

    @Test
    fun `权限收窄会通知执行环境清理旧 shell 与后台命令`() {
        var revoked: Set<AgentToolPermission>? = null
        val access = AgentToolAccessController(
            initialScope = AgentToolPermissionScope.all(),
            onScopeChanged = { revoked = it }
        )

        access.revoke(setOf(AgentToolPermission.APP_DATA, AgentToolPermission.DEVICE_EXTERNAL))

        assertEquals(
            setOf(AgentToolPermission.APP_DATA, AgentToolPermission.DEVICE_EXTERNAL),
            revoked
        )
    }

    @Test
    fun `未知工具与MCP按最小授权失败关闭`() {
        val all = AgentToolPermissionScope.all()
        val readOnly = AgentToolPermissionScope(setOf(AgentToolPermission.READ_ONLY))

        assertFalse(readOnly.allows("mcp__deadbeef__unknown"))
        assertFalse(readOnly.allows("vendor_unknown_tool"))
        assertTrue(all.allows("mcp__deadbeef__unknown"))
        assertTrue(all.allows("vendor_unknown_tool"))
    }

    @Test
    fun `工具搜索已接入工具集目录与多语言定义`() {
        assertTrue(localExecutableToolIds.contains(TOOL_SEARCH))
        assertTrue(BuiltinTools.isBuiltin(TOOL_SEARCH))
        assertTrue(SessionToolCatalog.staticToolIds.contains(TOOL_SEARCH))
        assertEquals("basic", SessionToolCatalog.categoryIdOf(TOOL_SEARCH))
        assertTrue(buildLocalAgentToolDefinitions().any { toolNameOf(it) == TOOL_SEARCH })
    }

    @Test
    fun `本地检索使用当前语言的短描述`() {
        val definitions = listOf(
            toolSearchDefinition(),
            definition("file_read", "")
        )
        val exposure = AgentToolExposure(
            initialDefinitions = definitions,
            permissionScopeProvider = { AgentToolPermissionScope.all() },
            inputBudgetTokensProvider = { 1 },
            forceOnDemand = true,
            initialQuery = "",
            searchTextProvider = { name ->
                if (name == "file_read") "ファイルを読む テキストファイル" else null
            }
        )

        val outcome = exposure.search("テキスト")

        assertEquals(listOf("file_read"), outcome.names)
    }
}
