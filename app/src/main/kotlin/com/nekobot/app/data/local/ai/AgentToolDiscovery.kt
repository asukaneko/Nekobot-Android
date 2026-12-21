package com.nekobot.app.data.local.ai

import com.nekobot.app.data.local.db.BuiltinTools
import java.util.Locale

/**
 * M5：工具执行环境权限与按需发现。
 *
 * 权限按“只读、写入、会话工作区、设备与外部服务、应用数据”拆分：
 * 工具只能使用调用方明确授予的范围；子任务默认继承父范围，并只允许
 * 当前已暴露给它的工具。验证器使用只读范围，不获得写入权限。
 */
internal enum class AgentToolPermission {
    READ_ONLY,
    WRITE,
    SESSION_WORKSPACE,
    DEVICE_EXTERNAL,
    APP_DATA
}

internal data class AgentToolPermissionScope(
    val permissions: Set<AgentToolPermission>
) {
    fun allows(toolId: String): Boolean =
        AgentToolPermissionCatalog.requiredPermissions(toolId).all { it in permissions }

    fun intersect(other: AgentToolPermissionScope): AgentToolPermissionScope =
        AgentToolPermissionScope(permissions intersect other.permissions)

    fun without(revoked: Set<AgentToolPermission>): AgentToolPermissionScope =
        AgentToolPermissionScope(permissions - revoked)

    companion object {
        fun all(): AgentToolPermissionScope =
            AgentToolPermissionScope(AgentToolPermission.entries.toSet())

        /** 只读验证：允许读取会话工作区，但不授予写入或外部访问。 */
        fun readOnlyWorkspace(): AgentToolPermissionScope =
            AgentToolPermissionScope(setOf(AgentToolPermission.READ_ONLY, AgentToolPermission.SESSION_WORKSPACE))

        fun fromToolIds(toolIds: Collection<String>): AgentToolPermissionScope =
            AgentToolPermissionScope(
                toolIds.flatMap { AgentToolPermissionCatalog.requiredPermissions(it) }.toSet()
            )

        fun fromToolDefinitions(definitions: List<Map<String, Any>>): AgentToolPermissionScope =
            fromToolIds(definitions.mapNotNull(::toolNameOf))
    }
}

/**
 * 每个工具的静态资源范围。未知工具和 MCP 工具按最保守范围处理，
 * 避免新增工具未登记时意外绕过权限约束。
 */
internal object AgentToolPermissionCatalog {

    private val readOnlyNoResource = setOf(
        "tool_search",
        "get_date_time",
        "todo_write",
        "todo_read",
        "ask_user_question",
        "request_environment_variables"
    ) + subagentToolIds

    private val externalReadOnly = setOf(
        "get_weather",
        "search_web",
        "http_get",
        "web_fetch"
    )

    private val workspaceReadOnly = setOf(
        "file_read",
        "grep",
        "glob",
        "workspace_read_file",
        "workspace_list_files",
        "workspace_parse_file",
        "workspace_file_info"
    )

    private val workspaceWrite = setOf(
        "file_write",
        "file_edit",
        "workspace_create_file",
        "workspace_edit_file",
        "workspace_delete_file",
        "workspace_extract_epub"
    )

    private val externalWorkspaceRead = setOf(
        "read_image",
        "understand_image"
    )

    private val externalWorkspaceWrite = setOf("download_file")

    private val appDataReadOnly = setOf(
        "agent_evidence_read",
        "list_stickers",
        "view_sticker",
        "get_session_thinking_history",
        "agent_memory_read",
        "agent_recall_search",
        "agent_history_search",
        "agent_history_read"
    )

    private val appDataWrite = setOf(
        "agent_memory_update",
        "generate_image"
    )

    private val sandboxTools = setOf(
        "exec_command",
        "shell_job"
    )

    private val androidReadOnly = setOf(
        "android_device_info",
        "android_battery_status",
        "android_clipboard_read",
        "android_list_apps",
        "android_accessibility_status",
        "android_help",
        "android_ui_tree",
        "android_wait_for_idle",
        "android_screenshot",
        "android_notifications"
    )

    private val dbWriteMarkers = listOf(
        "_create_", "_update_", "_delete_", "_toggle_", "_upsert_", "_save_", "_set_"
    )

    fun requiredPermissions(toolId: String): Set<AgentToolPermission> {
        if (toolId.isBlank()) return AgentToolPermission.entries.toSet()
        if (toolId.startsWith(SessionToolCatalog.MCP_TOOL_PREFIX)) return AgentToolPermission.entries.toSet()
        if (toolId in readOnlyNoResource) return setOf(AgentToolPermission.READ_ONLY)
        if (toolId == "browser_use" || toolId == "send_message") {
            return setOf(AgentToolPermission.WRITE, AgentToolPermission.DEVICE_EXTERNAL)
        }
        if (toolId == "workspace_send_file") {
            return setOf(AgentToolPermission.WRITE, AgentToolPermission.SESSION_WORKSPACE, AgentToolPermission.DEVICE_EXTERNAL)
        }
        if (toolId in externalReadOnly) {
            return setOf(AgentToolPermission.READ_ONLY, AgentToolPermission.DEVICE_EXTERNAL)
        }
        if (toolId in workspaceReadOnly) {
            return setOf(AgentToolPermission.READ_ONLY, AgentToolPermission.SESSION_WORKSPACE)
        }
        if (toolId in workspaceWrite) {
            return setOf(AgentToolPermission.WRITE, AgentToolPermission.SESSION_WORKSPACE)
        }
        if (toolId in externalWorkspaceRead) {
            return setOf(
                AgentToolPermission.READ_ONLY,
                AgentToolPermission.SESSION_WORKSPACE,
                AgentToolPermission.DEVICE_EXTERNAL
            )
        }
        if (toolId in externalWorkspaceWrite) {
            return setOf(
                AgentToolPermission.WRITE,
                AgentToolPermission.SESSION_WORKSPACE,
                AgentToolPermission.DEVICE_EXTERNAL
            )
        }
        if (toolId in appDataReadOnly) {
            return setOf(AgentToolPermission.READ_ONLY, AgentToolPermission.APP_DATA)
        }
        if (toolId in appDataWrite) {
            return setOf(AgentToolPermission.WRITE, AgentToolPermission.APP_DATA)
        }
        if (toolId in sandboxTools) {
            return setOf(
                AgentToolPermission.WRITE,
                AgentToolPermission.SESSION_WORKSPACE,
                AgentToolPermission.DEVICE_EXTERNAL
            )
        }
        if (toolId == "plugin_use") {
            return setOf(
                AgentToolPermission.READ_ONLY,
                AgentToolPermission.WRITE,
                AgentToolPermission.APP_DATA,
                AgentToolPermission.DEVICE_EXTERNAL
            )
        }
        if (toolId == "send_sticker") {
            return setOf(
                AgentToolPermission.WRITE,
                AgentToolPermission.APP_DATA,
                AgentToolPermission.DEVICE_EXTERNAL
            )
        }
        if (toolId in localSkillToolIds) {
            return setOf(AgentToolPermission.READ_ONLY, AgentToolPermission.APP_DATA)
        }
        if (toolId in localDbToolIds) {
            val write = dbWriteMarkers.any { marker -> toolId.contains(marker) }
            return if (write) {
                setOf(AgentToolPermission.WRITE, AgentToolPermission.APP_DATA)
            } else {
                setOf(AgentToolPermission.READ_ONLY, AgentToolPermission.APP_DATA)
            }
        }
        if (toolId.startsWith("android_")) {
            val read = toolId in androidReadOnly
            return if (read) {
                setOf(AgentToolPermission.READ_ONLY, AgentToolPermission.DEVICE_EXTERNAL)
            } else {
                setOf(AgentToolPermission.WRITE, AgentToolPermission.DEVICE_EXTERNAL)
            }
        }
        // 未登记工具按最保守范围处理：必须显式获得全部权限才允许调用。
        return AgentToolPermission.entries.toSet()
    }
}

/**
 * 一次任务或子任务的权限控制器。
 *
 * 权限在运行期可变，供权限撤回场景实时生效；子控制器先检查父控制器，
 * 因此父任务撤回权限后，已存在的子任务也不能继续使用该权限。
 */
internal class AgentToolAccessController(
    initialScope: AgentToolPermissionScope,
    private val availability: (String) -> Boolean = { true },
    private val parent: AgentToolAccessController? = null,
    private val onScopeChanged: ((Set<AgentToolPermission>) -> Unit)? = null
) {
    @Volatile
    private var scope: AgentToolPermissionScope = initialScope

    fun currentScope(): AgentToolPermissionScope = scope

    @Synchronized
    fun updateScope(next: AgentToolPermissionScope) {
        val revoked = scope.permissions - next.permissions
        scope = next
        if (revoked.isNotEmpty()) onScopeChanged?.invoke(revoked)
    }

    @Synchronized
    fun revoke(permissions: Set<AgentToolPermission>) {
        updateScope(scope.without(permissions))
    }

    fun allows(toolId: String): Boolean =
        (parent?.allows(toolId) != false) && currentScope().allows(toolId) && availability(toolId)

    /** 子任务只允许调用父任务当前暴露的工具。 */
    fun delegatedToExposure(exposure: AgentToolExposure): AgentToolAccessController =
        AgentToolAccessController(
            initialScope = currentScope(),
            availability = { toolId -> exposure.isCurrentlyAvailable(toolId) },
            parent = this
        )
}

internal data class AgentToolSearchOutcome(
    val result: Map<String, Any>,
    val names: List<String>
)

internal data class AgentToolExposureSnapshot(
    val onDemand: Boolean,
    val candidateToolCount: Int,
    val visibleToolCount: Int,
    val candidateDefinitionTokens: Int,
    val visibleDefinitionTokens: Int,
    val inputBudgetTokens: Int,
    val searchCalls: Int,
    val searchDiscoveredCount: Int
) {
    fun toMap(): Map<String, Any> = mapOf(
        "mode" to if (onDemand) "on_demand" else "full",
        "candidate_tools" to candidateToolCount,
        "visible_tools" to visibleToolCount,
        "candidate_definition_tokens" to candidateDefinitionTokens,
        "visible_definition_tokens" to visibleDefinitionTokens,
        "input_budget_tokens" to inputBudgetTokens,
        "search_calls" to searchCalls,
        "search_discovered" to searchDiscoveredCount
    )
}

/**
 * 工具按需发现控制器。
 *
 * 全量定义不超过可用输入预算 15% 时保持原有完整清单；超过阈值且搜索工具启用时，
 * 只向模型提供常驻工具、首轮最多 5 个相关候选和 tool_search。所有检索都在
 * 会话工具集、实时权限和当前 MCP 连接的交集内进行，未授权工具不会暴露名称或描述。
 */
internal class AgentToolExposure(
    private val initialDefinitions: List<Map<String, Any>>,
    private val candidateProvider: () -> List<Map<String, Any>> = { initialDefinitions },
    private val permissionScopeProvider: () -> AgentToolPermissionScope = { AgentToolPermissionScope.all() },
    private val availability: (String) -> Boolean = { true },
    private val inputBudgetTokensProvider: (List<Map<String, Any>>) -> Int = { 32_000 },
    private val searchTextProvider: (String) -> String? = { null },
    private val categoryTextProvider: (String) -> String? = { null },
    private val forceOnDemand: Boolean = false,
    private val initialQuery: String = "",
    private val supportsDynamicTools: Boolean = true
) {
    private val visibleNames = linkedSetOf<String>()
    private val candidates = mutableListOf<Map<String, Any>>()
    private var initialized = false
    private var onDemand = false
    private var inputBudgetTokens = 1
    private var candidateDefinitionTokens = 0
    private var visibleDefinitionTokens = 0
    private var searchCalls = 0
    private var searchDiscoveredCount = 0
    private var lastVisibleToolNames: Set<String> = emptySet()

    @Synchronized
    fun visibleTools(messages: List<Map<String, Any>>): List<Map<String, Any>> {
        refreshCandidates()
        val budget = inputBudgetTokensProvider(messages).coerceAtLeast(1)
        inputBudgetTokens = budget
        if (!initialized) {
            initialize(budget)
        } else if (onDemand) {
            maintainVisible()
        }
        val visible = currentVisibleTools()
        lastVisibleToolNames = visible.mapNotNull(::toolNameOf).toSet()
        visibleDefinitionTokens = estimateToolDefinitionsTokens(visible)
        return visible
    }

    fun visibleDefinitionTokens(messages: List<Map<String, Any>>): Int {
        visibleTools(messages)
        return visibleDefinitionTokens
    }

    fun lastVisibleDefinitionTokens(): Int = visibleDefinitionTokens

    fun lastVisibleToolNames(): Set<String> = lastVisibleToolNames

    @Synchronized
    fun isCurrentlyAvailable(toolName: String): Boolean {
        refreshCandidates()
        if (candidates.none { toolNameOf(it) == toolName }) return false
        return if (onDemand) toolName in visibleNames else true
    }

    @Synchronized
    fun search(query: String, requestedLimit: Int = 5): AgentToolSearchOutcome {
        refreshCandidates()
        if (!initialized) initialize(inputBudgetTokens)
        searchCalls += 1
        val normalized = query.trim().lowercase(Locale.ROOT)
        if (normalized.isEmpty()) {
            return AgentToolSearchOutcome(
                result = mapOf(
                    "success" to false,
                    "error" to "query 不能为空"
                ),
                names = emptyList()
            )
        }
        val limit = requestedLimit.coerceIn(1, MAX_SEARCH_RESULTS)
        val pool = if (onDemand) {
            candidates.filter { toolNameOf(it) !in visibleNames }
        } else {
            candidates
        }
        val matched = rankTools(pool, normalized).take(limit)
        val names = matched.mapNotNull(::toolNameOf)
        if (onDemand && names.isNotEmpty()) {
            visibleNames.addAll(names)
            searchDiscoveredCount += names.size
        }
        val tools = matched.map { definition ->
            val name = toolNameOf(definition).orEmpty()
            mapOf(
                "name" to name,
                "category" to (SessionToolCatalog.categoryIdOf(name) ?: "other"),
                "description" to shortDescription(definition)
            )
        }
        val message = when {
            tools.isEmpty() -> "未找到可用的匹配工具"
            onDemand -> "已加载 ${tools.size} 个工具，下一轮可直接调用。"
            else -> "匹配工具当前已全部可用。"
        }
        return AgentToolSearchOutcome(
            result = mapOf(
                "success" to true,
                "query" to normalized,
                "count" to tools.size,
                "tools" to tools,
                "message" to message
            ),
            names = names
        )
    }

    @Synchronized
    fun snapshot(): AgentToolExposureSnapshot = AgentToolExposureSnapshot(
        onDemand = onDemand,
        candidateToolCount = candidates.size,
        visibleToolCount = currentVisibleTools().size,
        candidateDefinitionTokens = candidateDefinitionTokens,
        visibleDefinitionTokens = visibleDefinitionTokens,
        inputBudgetTokens = inputBudgetTokens,
        searchCalls = searchCalls,
        searchDiscoveredCount = searchDiscoveredCount
    )

    private fun initialize(budgetTokens: Int) {
        val fullTokens = estimateToolDefinitionsTokens(candidates)
        candidateDefinitionTokens = fullTokens
        val searchAllowed = candidates.any { toolNameOf(it) == TOOL_SEARCH }
        onDemand = supportsDynamicTools && searchAllowed &&
            (forceOnDemand || fullTokens.toLong() * 100L > budgetTokens.toLong() * ON_DEMAND_THRESHOLD_PERCENT)
        visibleNames.clear()
        if (onDemand) {
            visibleNames += TOOL_SEARCH
            RESIDENT_TOOL_IDS.mapNotNull { resident ->
                candidates.firstOrNull { toolNameOf(it) == resident }?.let(::toolNameOf)
            }.forEach(visibleNames::add)
            val initialMatches = rankTools(
                candidates.filter { toolNameOf(it) !in visibleNames },
                initialQuery.trim().lowercase(Locale.ROOT)
            ).take(MAX_INITIAL_CANDIDATES).mapNotNull(::toolNameOf)
            visibleNames.addAll(initialMatches)
        }
        initialized = true
    }

    private fun refreshCandidates() {
        val raw = runCatching { candidateProvider() }.getOrElse { initialDefinitions }
        val scope = permissionScopeProvider()
        val deduplicated = LinkedHashMap<String, Map<String, Any>>()
        raw.forEach { definition ->
            val name = toolNameOf(definition) ?: return@forEach
            if (name in deduplicated) return@forEach
            if (!availability(name)) return@forEach
            if (!scope.allows(name)) return@forEach
            deduplicated[name] = definition
        }
        candidates.clear()
        candidates.addAll(deduplicated.values)
        candidateDefinitionTokens = estimateToolDefinitionsTokens(candidates)
    }

    private fun maintainVisible() {
        if (candidates.none { toolNameOf(it) == TOOL_SEARCH }) {
            onDemand = false
            visibleNames.clear()
            return
        }
        val candidateNames = candidates.mapNotNull(::toolNameOf).toSet()
        visibleNames.retainAll(candidateNames)
        visibleNames += TOOL_SEARCH
    }

    private fun currentVisibleTools(): List<Map<String, Any>> =
        if (onDemand) candidates.filter { toolNameOf(it) in visibleNames } else candidates

    private fun rankTools(
        definitions: List<Map<String, Any>>,
        normalizedQuery: String
    ): List<Map<String, Any>> {
        if (normalizedQuery.isBlank()) return emptyList()
        val terms = queryTerms(normalizedQuery)
        return definitions.mapNotNull { definition ->
            val name = toolNameOf(definition) ?: return@mapNotNull null
            val category = SessionToolCatalog.categoryIdOf(name).orEmpty()
            val builtin = BuiltinTools.all.firstOrNull { it.id == name }
            val localized = searchTextProvider(name).orEmpty()
            val categoryText = categoryTextProvider(category).orEmpty()
            val nameText = "${name.replace('_', ' ')} $name".lowercase(Locale.ROOT)
            val categoryHaystack = "$category $categoryText".lowercase(Locale.ROOT)
            val description = (builtin?.description ?: toolDescription(definition)).lowercase(Locale.ROOT)
            val nameAndDescription = listOf(
                nameText,
                builtin?.name.orEmpty().lowercase(Locale.ROOT),
                description,
                localized.lowercase(Locale.ROOT)
            ).joinToString(" ")
            val entire = "$nameAndDescription $categoryHaystack"
            var score = 0
            if (entire.contains(normalizedQuery)) score += 12
            terms.forEach { term ->
                if (nameText.contains(term)) score += 6
                if (categoryHaystack.contains(term)) score += 3
                if (nameAndDescription.contains(term)) score += 2
                if (entire.contains(term)) score += 1
            }
            if (score <= 0) return@mapNotNull null
            score to definition
        }.sortedWith(compareByDescending<Pair<Int, Map<String, Any>>> { it.first }
            .thenBy { toolNameOf(it.second).orEmpty() })
            .map { it.second }
    }

    private fun queryTerms(normalizedQuery: String): List<String> {
        val split = normalizedQuery
            .split(Regex("[\\s,，。.;；:：/\\\\|()\\[\\]{}<>!_\\-]+"))
            .filter { it.isNotBlank() }
            .ifEmpty { listOf(normalizedQuery) }
        return split.flatMap { term ->
            if (term.length <= 2 || term.none { it.code > 0x2E80 }) {
                listOf(term)
            } else {
                buildList {
                    add(term)
                    for (size in 2..minOf(4, term.length)) {
                        addAll(term.windowed(size))
                    }
                }
            }
        }.filter { it.isNotBlank() }.distinct()
    }

    private fun toolDescription(definition: Map<String, Any>): String {
        @Suppress("UNCHECKED_CAST")
        val function = definition["function"] as? Map<String, Any>
        return function?.get("description")?.toString()
            ?: definition["description"]?.toString().orEmpty()
    }

    private fun shortDescription(definition: Map<String, Any>): String =
        toolDescription(definition).replace(Regex("\\s+"), " ").trim().take(240)

    companion object {
        private const val ON_DEMAND_THRESHOLD_PERCENT = 15L
        private const val MAX_INITIAL_CANDIDATES = 5
        private const val MAX_SEARCH_RESULTS = 10
        private val RESIDENT_TOOL_IDS = listOf("ask_user_question", "todo_read", "todo_write", "agent_evidence_read")
    }
}

internal const val TOOL_SEARCH = "tool_search"
internal const val AGENT_TOOL_EXPOSURE_CONTEXT_KEY = "_agent_tool_exposure"
internal const val AGENT_TOOL_PERMISSION_CONTEXT_KEY = "_agent_tool_permission_scope"
internal const val AGENT_METADATA_TOOL_EXPOSURE = "tool_exposure"

/**
 * M5：沙箱是否允许宿主 /proc 与应用私有 /app。
 *
 * PRoot 无法提供网络隔离，因此缺少设备与外部服务权限时由工具层直接禁用 shell；
 * 缺少应用数据权限时则关闭 /proc 与 /app 挂载。shell 以该结果作为复用键，
 * 权限收窄后下一次命令会重建不带宿主挂载的新 shell。
 */
internal fun sandboxHostProcAccess(
    isolateCompanionMemory: Boolean,
    scope: AgentToolPermissionScope?
): Boolean = !isolateCompanionMemory &&
    (scope == null || AgentToolPermission.APP_DATA in scope.permissions)
