package com.nekobot.app.data.local.ai

/**
 * 一次模型调用前的预算预留请求。
 *
 * 输入按消息估算，输出按当前模型允许的最大输出预留；调用完成后用实际模型和
 * 实际用量结算，多退少补。`maxOutputTokens` 为 0 表示调用方不预留输出（旧测试兼容）。
 */
/** 预算流水的持久化形态；状态由 settled/cancelled/actualKnown 共同表达。 */
internal data class AgentBudgetPersistedRecord(
    val requestId: String,
    val modelName: String?,
    val estimatedTokens: Long,
    val estimatedCostUsd: Double?,
    val actualTokens: Long?,
    val actualCostUsd: Double?,
    val actualModel: String?,
    val dispatched: Boolean,
    val settled: Boolean,
    val cancelled: Boolean,
    val actualKnown: Boolean,
    val appliedTokens: Long,
    val appliedCostUsd: Double,
    val elapsedMs: Long,
    val pricingIncomplete: Boolean
)

/** 根任务预算流水写入器；M2 起由 Room 适配器实现，离线测试可注入内存实现。 */
internal interface AgentBudgetJournal {
    fun upsert(rootRunId: String, record: AgentBudgetPersistedRecord)
}

data class AgentBudgetReservationRequest(
    val estimatedInputTokens: Long,
    val maxOutputTokens: Long = 0L,
    /** 预留时预计使用的模型标识；空表示按当前主模型/旧估计器。 */
    val modelName: String? = null
)

data class AgentBudgetReservationOutcome(
    val breach: AgentBudgetBreach,
    val budgetUnknown: Boolean = false
)

sealed interface AgentBudgetDecision {
    data class Allowed(val reservation: AgentBudgetReservation) : AgentBudgetDecision
    data class Denied(val outcome: AgentBudgetReservationOutcome) : AgentBudgetDecision
}

/** 单次模型调用的预留/结算记录；保留请求编号供迟到用量按编号替换。 */
data class AgentBudgetReservation(
    val requestId: String,
    val estimatedTokens: Long,
    val estimatedCostUsd: Double?,
    val modelName: String?,
    val dispatched: Boolean = false,
    val settled: Boolean = false,
    val cancelled: Boolean = false,
    val actualKnown: Boolean = false,
    val appliedTokens: Long = 0L,
    val appliedCostUsd: Double = 0.0,
    val actualTokens: Long? = null,
    val actualCostUsd: Double? = null,
    val actualModel: String? = null
)

data class AgentBudgetLedgerSnapshot(
    val usedTokens: Long,
    val reservedTokens: Long,
    val usedCostUsd: Double,
    val reservedCostUsd: Double,
    val costEstimateIncomplete: Boolean,
    val elapsedMs: Long,
    val budgetUnknown: Boolean,
    val activeWorkers: Int
)

/**
 * 根任务共享预算账本（M1 单进程实现，M2 再持久化）。
 *
 * - 调用前在同一把锁里预留估算输入 + 最大输出，并发子任务不能同时消费同一笔余额。
 * - 完成后按实际模型与用量结算；重复结算幂等，未知用量先保留估算，迟到真实记录按
 *   请求编号替换而不是重复累加。
 * - 时长由单调时钟累计；只有存在活动工作租约时才计时，显式暂停不计时，后台子任务
 *   仍在运行时租约仍存在，因此继续计时（父子并发不会重复累计墙钟）。
 */
class AgentRunBudgetLedger(
    val budget: AgentRunBudget,
    private val nowMs: () -> Long = { System.nanoTime() / 1_000_000L },
    val budgetUnknown: Boolean = false
) {
    private val lock = Any()
    private var usedTokens = 0L
    private var usedCostUsd = 0.0
    private var reservedTokens = 0L
    private var reservedCostUsd = 0.0
    private var costEstimateIncomplete = false
    private var nextRequestNumber = 1L
    private var activeWorkers = 0
    private var activeSinceMs: Long? = null
    private var elapsedAccumulatedMs = 0L
    private var fallbackCostEstimator: (Long, Long) -> Double = budget.costEstimator
    private var modelCostEstimator: ((String?, Long, Long) -> Double?)? = budget.modelCostEstimator
    private val requests = LinkedHashMap<String, AgentBudgetReservation>()
    private var rootRunId: String? = null
    private var journal: AgentBudgetJournal? = null

    /** 由调度层在开始/恢复根任务时绑定持久化流水。 */
    internal fun bindPersistence(rootRunId: String, journal: AgentBudgetJournal) {
        synchronized(lock) {
            this.rootRunId = rootRunId
            this.journal = journal
        }
    }

    /** 把关键边界的最新耗时写入流水；任务暂停、收尾时调用。 */
    internal fun flush() {
        synchronized(lock) {
            syncElapsedLocked()
            requests.values.lastOrNull()?.let(::persistLocked)
        }
    }

    private fun persistLocked(reservation: AgentBudgetReservation) {
        val root = rootRunId ?: return
        val target = journal ?: return
        target.upsert(
            root,
            AgentBudgetPersistedRecord(
                requestId = reservation.requestId,
                modelName = reservation.modelName,
                estimatedTokens = reservation.estimatedTokens,
                estimatedCostUsd = reservation.estimatedCostUsd,
                actualTokens = reservation.actualTokens,
                actualCostUsd = reservation.actualCostUsd,
                actualModel = reservation.actualModel,
                dispatched = reservation.dispatched,
                settled = reservation.settled,
                cancelled = reservation.cancelled,
                actualKnown = reservation.actualKnown,
                appliedTokens = reservation.appliedTokens,
                appliedCostUsd = reservation.appliedCostUsd,
                elapsedMs = elapsedAccumulatedMs,
                pricingIncomplete = costEstimateIncomplete
            )
        )
    }

    /**
     * 重启恢复：已结算记录按实际/估算占用计入，已发送但未知的请求保留估算，
     * 未发送的预留释放。迟到真实记录仍可按同一请求编号替换。
     */
    internal fun restore(records: List<AgentBudgetPersistedRecord>) {
        synchronized(lock) {
            usedTokens = 0L
            usedCostUsd = 0.0
            reservedTokens = 0L
            reservedCostUsd = 0.0
            costEstimateIncomplete = false
            requests.clear()
            nextRequestNumber = 1L
            elapsedAccumulatedMs = 0L
            activeWorkers = 0
            activeSinceMs = null
            records.forEach { stored ->
                val restoredRequest = AgentBudgetReservation(
                    requestId = stored.requestId,
                    estimatedTokens = stored.estimatedTokens,
                    estimatedCostUsd = stored.estimatedCostUsd,
                    modelName = stored.modelName,
                    dispatched = stored.dispatched,
                    settled = stored.settled,
                    cancelled = stored.cancelled,
                    actualKnown = stored.actualKnown,
                    appliedTokens = stored.appliedTokens,
                    appliedCostUsd = stored.appliedCostUsd,
                    actualTokens = stored.actualTokens,
                    actualCostUsd = stored.actualCostUsd,
                    actualModel = stored.actualModel
                )
                when {
                    stored.cancelled -> Unit
                    stored.settled -> {
                        usedTokens += stored.appliedTokens
                        usedCostUsd += stored.appliedCostUsd
                    }
                    stored.dispatched -> {
                        // 进程退出时已发送但没有真实用量的请求，保留估算占用，不能释放。
                        usedTokens += stored.estimatedTokens
                        usedCostUsd += stored.estimatedCostUsd ?: 0.0
                        requests[stored.requestId] = restoredRequest.copy(
                            settled = true,
                            actualKnown = false,
                            appliedTokens = stored.estimatedTokens,
                            appliedCostUsd = stored.estimatedCostUsd ?: 0.0
                        )
                    }
                    else -> {
                        // 预留后未发送：释放。
                        requests[stored.requestId] = restoredRequest.copy(cancelled = true, settled = true)
                    }
                }
                if (stored.settled && !stored.cancelled) {
                    requests[stored.requestId] = restoredRequest.copy(
                        settled = true,
                        actualKnown = stored.actualKnown,
                        appliedTokens = stored.appliedTokens,
                        appliedCostUsd = stored.appliedCostUsd
                    )
                }
                if (stored.pricingIncomplete) costEstimateIncomplete = true
                elapsedAccumulatedMs = maxOf(elapsedAccumulatedMs, stored.elapsedMs)
                val number = stored.requestId.substringAfterLast('-').toLongOrNull()
                if (number != null && number >= nextRequestNumber) nextRequestNumber = number + 1
            }
        }
    }

    /** 由调度层在运行开始前接入实际模型计价；null 结果表示缺少价格。 */
    fun configureCostEstimators(
        costEstimator: (Long, Long) -> Double,
        modelCostEstimator: ((String?, Long, Long) -> Double?)? = null
    ) {
        synchronized(lock) {
            fallbackCostEstimator = costEstimator
            if (modelCostEstimator != null) this.modelCostEstimator = modelCostEstimator
        }
    }

    fun beginWork() {
        synchronized(lock) {
            if (activeWorkers == 0) {
                activeSinceMs = nowMs()
            }
            activeWorkers += 1
        }
    }

    fun endWork() {
        synchronized(lock) {
            if (activeWorkers <= 0) return
            activeWorkers -= 1
            if (activeWorkers == 0) {
                syncElapsedLocked()
                activeSinceMs = null
            }
        }
    }

    /** 在活动工作租约内运行；返回/异常时都会在 finally 释放租约。 */
    inline fun <T> withWorkLease(block: () -> T): T {
        beginWork()
        try {
            return block()
        } finally {
            endWork()
        }
    }

    /** 单调累计运行时间；租约为零时不增长（暂停/结束等待不重复计时）。 */
    fun elapsedMs(): Long = synchronized(lock) {
        syncElapsedLocked()
        elapsedAccumulatedMs
    }

    private fun syncElapsedLocked() {
        val since = activeSinceMs ?: return
        val now = nowMs()
        if (now > since) {
            elapsedAccumulatedMs += now - since
            activeSinceMs = now
        }
    }

    fun snapshot(): AgentBudgetLedgerSnapshot = synchronized(lock) {
        syncElapsedLocked()
        AgentBudgetLedgerSnapshot(
            usedTokens = usedTokens,
            reservedTokens = reservedTokens,
            usedCostUsd = usedCostUsd,
            reservedCostUsd = reservedCostUsd,
            costEstimateIncomplete = costEstimateIncomplete,
            elapsedMs = elapsedAccumulatedMs,
            budgetUnknown = budgetUnknown,
            activeWorkers = activeWorkers
        )
    }

    /**
     * 原子预留。拒绝时返回具体原因；预算配置未知时拒绝并标记 UNKNOWN，
     * 不自动发放新额度。
     */
    fun tryReserve(request: AgentBudgetReservationRequest): AgentBudgetDecision {
        synchronized(lock) {
            syncElapsedLocked()
            if (budgetUnknown) {
                return AgentBudgetDecision.Denied(
                    AgentBudgetReservationOutcome(AgentBudgetBreach.UNKNOWN, budgetUnknown = true)
                )
            }
            val input = request.estimatedInputTokens.coerceAtLeast(0L)
            val output = request.maxOutputTokens.coerceAtLeast(0L)
            val estimatedTokens = input + output
            val estimatedCost = estimateCostLocked(request.modelName, input, output)
            val tokensExceeded = budget.maxTokens > 0L &&
                usedTokens + reservedTokens + estimatedTokens > budget.maxTokens
            val durationExceeded = budget.maxDurationMs > 0L &&
                elapsedAccumulatedMs >= budget.maxDurationMs
            val costExceeded = budget.maxCostUsd > 0.0 &&
                estimatedCost != null &&
                usedCostUsd + reservedCostUsd + estimatedCost > budget.maxCostUsd
            if (tokensExceeded || durationExceeded || costExceeded) {
                val breach = when {
                    tokensExceeded -> AgentBudgetBreach.TOKENS
                    durationExceeded -> AgentBudgetBreach.DURATION
                    else -> AgentBudgetBreach.COST
                }
                return AgentBudgetDecision.Denied(AgentBudgetReservationOutcome(breach))
            }
            val id = "budget-${nextRequestNumber++}"
            val reservation = AgentBudgetReservation(
                requestId = id,
                estimatedTokens = estimatedTokens,
                estimatedCostUsd = estimatedCost,
                modelName = request.modelName
            )
            requests[id] = reservation
            reservedTokens += estimatedTokens
            reservedCostUsd += estimatedCost ?: 0.0
            persistLocked(reservation)
            return AgentBudgetDecision.Allowed(reservation)
        }
    }

    private fun estimateCostLocked(model: String?, input: Long, output: Long): Double? {
        if (budget.maxCostUsd <= 0.0) return 0.0
        val resolver = modelCostEstimator
        if (resolver != null) {
            val estimated = runCatching { resolver(model, input, output) }.getOrNull()
            if (estimated == null) {
                if (budget.maxCostUsd > 0.0) costEstimateIncomplete = true
                return null
            }
            return estimated.coerceAtLeast(0.0)
        }
        if (budget.maxCostUsd <= 0.0) return 0.0
        return runCatching { fallbackCostEstimator(input, output) }.getOrDefault(0.0).coerceAtLeast(0.0)
    }

    /** 网络请求真正发送前调用；已发送但无回执的预留不会被当作未发送而释放。 */
    fun markDispatched(requestId: String): Boolean = synchronized(lock) {
        val current = requests[requestId] ?: return false
        if (current.settled || current.cancelled) return false
        val next = current.copy(dispatched = true)
        requests[requestId] = next
        persistLocked(next)
        true
    }

    /** 按实际用量和模型结算；重复调用（同请求编号）不会重复计费。 */
    fun settle(
        requestId: String,
        inputTokens: Long,
        outputTokens: Long,
        modelName: String? = null
    ): Boolean {
        synchronized(lock) {
            syncElapsedLocked()
            val current = requests[requestId] ?: return false
            if (current.cancelled) return false
            val actualInput = inputTokens.coerceAtLeast(0L)
            val actualOutput = outputTokens.coerceAtLeast(0L)
            val actualTokens = actualInput + actualOutput
            val resolvedModel = modelName?.takeIf(String::isNotBlank) ?: current.modelName
            val actualCost = estimateCostLocked(resolvedModel, actualInput, actualOutput)
            if (current.settled && current.actualKnown) {
                // 已按真实记录结算过：幂等忽略。
                return false
            }
            if (current.settled) {
                // 先前只保留了估算（用量未知），现在用迟到/真实记录替换，而不是叠加。
                usedTokens = (usedTokens - current.appliedTokens).coerceAtLeast(0L) + actualTokens
                val appliedCost = current.appliedCostUsd
                if (actualCost != null) {
                    usedCostUsd = (usedCostUsd - appliedCost).coerceAtLeast(0.0) + actualCost
                } else if (budget.maxCostUsd > 0.0) {
                    costEstimateIncomplete = true
                }
                val next = current.copy(
                    actualKnown = true,
                    appliedTokens = actualTokens,
                    appliedCostUsd = actualCost ?: appliedCost,
                    actualTokens = actualTokens,
                    actualCostUsd = actualCost,
                    actualModel = resolvedModel
                )
                requests[requestId] = next
                persistLocked(next)
                return true
            }
            reservedTokens = (reservedTokens - current.estimatedTokens).coerceAtLeast(0L)
            reservedCostUsd = (reservedCostUsd - (current.estimatedCostUsd ?: 0.0)).coerceAtLeast(0.0)
            usedTokens += actualTokens
            if (actualCost != null) {
                usedCostUsd += actualCost
            } else if (budget.maxCostUsd > 0.0) {
                costEstimateIncomplete = true
            }
            val next = current.copy(
                dispatched = true,
                settled = true,
                actualKnown = true,
                appliedTokens = actualTokens,
                appliedCostUsd = actualCost ?: 0.0,
                actualTokens = actualTokens,
                actualCostUsd = actualCost,
                actualModel = resolvedModel
            )
            requests[requestId] = next
            persistLocked(next)
            return true
        }
    }

    /** 迟到真实记录按请求编号替换估算；语义与 [settle] 一致。 */
    fun settleLate(
        requestId: String,
        inputTokens: Long,
        outputTokens: Long,
        modelName: String? = null
    ): Boolean = settle(requestId, inputTokens, outputTokens, modelName)

    /** 请求已发送但回执用量未知：先保留估算占用额度，等待后续真实记录替换。 */
    fun settleUnknown(requestId: String): Boolean {
        synchronized(lock) {
            val current = requests[requestId] ?: return false
            if (current.settled || current.cancelled) return false
            reservedTokens = (reservedTokens - current.estimatedTokens).coerceAtLeast(0L)
            reservedCostUsd = (reservedCostUsd - (current.estimatedCostUsd ?: 0.0)).coerceAtLeast(0.0)
            usedTokens += current.estimatedTokens
            usedCostUsd += current.estimatedCostUsd ?: 0.0
            if (budget.maxCostUsd > 0.0 && current.estimatedCostUsd == null) {
                costEstimateIncomplete = true
            }
            val next = current.copy(
                settled = true,
                actualKnown = false,
                appliedTokens = current.estimatedTokens,
                appliedCostUsd = current.estimatedCostUsd ?: 0.0
            )
            requests[requestId] = next
            persistLocked(next)
            return true
        }
    }

    /** 尚未发送即取消：释放预留；已发送的请求不释放（先保留估算）。 */
    fun cancelUnsent(requestId: String): Boolean {
        synchronized(lock) {
            val current = requests[requestId] ?: return false
            if (current.settled || current.cancelled || current.dispatched) return false
            reservedTokens = (reservedTokens - current.estimatedTokens).coerceAtLeast(0L)
            reservedCostUsd = (reservedCostUsd - (current.estimatedCostUsd ?: 0.0)).coerceAtLeast(0.0)
            val next = current.copy(
                cancelled = true,
                settled = true,
                appliedTokens = 0L,
                appliedCostUsd = 0.0
            )
            requests[requestId] = next
            persistLocked(next)
            return true
        }
    }

    /** 当前已用（含未知估算）是否已越过上限；供每次模型调用/工具批次之间检查。 */
    fun checkBreach(): AgentBudgetBreach? {
        synchronized(lock) {
            syncElapsedLocked()
            if (budgetUnknown) return AgentBudgetBreach.UNKNOWN
            val tokensExceeded = budget.maxTokens > 0L && usedTokens >= budget.maxTokens
            val durationExceeded = budget.maxDurationMs > 0L && elapsedAccumulatedMs >= budget.maxDurationMs
            val costExceeded = budget.maxCostUsd > 0.0 && usedCostUsd >= budget.maxCostUsd
            return when {
                tokensExceeded -> AgentBudgetBreach.TOKENS
                durationExceeded -> AgentBudgetBreach.DURATION
                costExceeded -> AgentBudgetBreach.COST
                else -> null
            }
        }
    }

    fun reservation(requestId: String): AgentBudgetReservation? = synchronized(lock) {
        requests[requestId]
    }

    fun latestRequestId(): String? = synchronized(lock) {
        requests.keys.lastOrNull()
    }

    fun costEstimateIncomplete(): Boolean = synchronized(lock) { costEstimateIncomplete }

    companion object {
        private data class ActiveDispatch(
            val ledger: AgentRunBudgetLedger,
            val requestId: String
        )

        private val activeDispatch = ThreadLocal<ActiveDispatch?>()

        /** 让同步 [ModelCall] 在真正发出网络请求前标记当前预留已发送。 */
        internal fun <T> withActiveDispatch(
            ledger: AgentRunBudgetLedger,
            requestId: String,
            block: () -> T
        ): T {
            val previous = activeDispatch.get()
            activeDispatch.set(ActiveDispatch(ledger, requestId))
            return try {
                block()
            } finally {
                activeDispatch.set(previous)
            }
        }

        /** 在模型调用实现完成预检、即将真正发出网络请求时调用。 */
        fun markCurrentRequestDispatched(): Boolean {
            val active = activeDispatch.get() ?: return false
            return active.ledger.markDispatched(active.requestId)
        }
    }
}

/** 兼容旧代码中可能直接引用的顶层入口。 */
internal fun markAgentBudgetRequestDispatched(): Boolean =
    AgentRunBudgetLedger.markCurrentRequestDispatched()

/**
 * 进程内根任务账本注册表（M1 单进程；M2 改为持久化账本）。
 *
 * - 新根任务：创建新账本，子/孙任务通过回调共享同一对象。
 * - 同进程恢复：复用原账本（余额与用量不重置）。
 * - 进程重启后恢复：找不到旧账本且根预算有限，则标记为预算未知，暂停并提示原因，
 *   不自动发放新额度。
 */
internal object AgentRunBudgetRegistry {
    private const val MAX_ENTRIES = 64
    private val ledgers = object : LinkedHashMap<String, AgentRunBudgetLedger>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, AgentRunBudgetLedger>?): Boolean =
            size > MAX_ENTRIES
    }

    @Synchronized
    fun start(
        runId: String,
        budget: AgentRunBudget,
        journal: AgentBudgetJournal? = null
    ): AgentRunBudgetLedger {
        val ledger = AgentRunBudgetLedger(budget)
        if (runId.isNotBlank()) {
            if (journal != null) ledger.bindPersistence(runId, journal)
            ledgers[runId] = ledger
        }
        return ledger
    }

    @Synchronized
    fun resume(
        runId: String,
        budget: AgentRunBudget,
        restored: List<AgentBudgetPersistedRecord>? = null,
        journal: AgentBudgetJournal? = null
    ): AgentRunBudgetLedger {
        ledgers[runId]?.let {
            if (journal != null && runId.isNotBlank()) it.bindPersistence(runId, journal)
            return it
        }
        val ledger = if (!restored.isNullOrEmpty()) {
            AgentRunBudgetLedger(budget).also { it.restore(restored) }
        } else {
            AgentRunBudgetLedger(
                budget = budget,
                budgetUnknown = !budget.isUnlimited
            )
        }
        if (runId.isNotBlank()) {
            if (journal != null) ledger.bindPersistence(runId, journal)
            ledgers[runId] = ledger
        }
        return ledger
    }

    @Synchronized
    fun current(runId: String): AgentRunBudgetLedger? = ledgers[runId]

    @Synchronized
    fun clearForTest() {
        ledgers.clear()
    }
}
