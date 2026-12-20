package com.nekobot.app.data.local.ai

import com.nekobot.app.data.local.db.NekobotDatabase

/** Room 持久化：验收契约与修复次数保存在根任务行，随根任务和会话级联清理。 */
internal class RoomAgentTaskContractStore(
    private val db: NekobotDatabase
) : AgentTaskContractStore {
    private val dao get() = db.agentRunHistoryDao()

    override fun load(rootRunId: String): StoredTaskContract? {
        val root = dao.root(rootRunId) ?: return null
        val contract = TaskContract.fromJson(root.contractJson) ?: return null
        return StoredTaskContract(contract, root.repairAttempts)
    }

    override fun save(
        rootRunId: String,
        generation: Int,
        contract: TaskContract
    ): Boolean = dao.updateTaskContract(
        rootRunId = rootRunId,
        generation = generation,
        contractJson = contract.toJson(),
        goalRevision = contract.goalRevision,
        updatedAt = System.currentTimeMillis()
    ) == 1

    override fun tryConsumeRepair(
        rootRunId: String,
        generation: Int,
        maxRepairs: Int,
        now: Long
    ): Boolean = dao.incrementRepairAttempt(
        rootRunId = rootRunId,
        generation = generation,
        maxRepairs = maxRepairs,
        updatedAt = now
    ) == 1
}
