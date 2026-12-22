package app.lianxu.independent

import android.database.sqlite.SQLiteDatabase

/**
 * 同轮查资料：角色在聊天里自己调用工具，程序真的去查，再把真实结果按调用编号交回同一个模型，
 * 由角色自己决定要不要继续补查、读原文，最后自己开口。这里只放事实与状态，不写台词。
 */
internal data class ResearchInlineSource(
    val title: String,
    val url: String,
    val excerpt: String,
    val layer: String = "搜索结果",
)

/**
 * 一次同轮查询真正发生的事。
 *
 * [status] 只描述这一次执行本身：`ok` 拿到结果、`reused` 接着用了留在手上的资料、
 * `empty` 检索没有返回、`offline` 没连上、`stopped` 被停止或来源已失效。
 * 网页打不开的单篇记在 [failedPages]，跟整体成败分开。
 * [material] 是交给模型的背景区原文（检索词、状态、要点与正文摘录），
 * [evidence] 是这一轮要随回复一起落库的来源。
 */
internal data class ResearchInlineResult(
    val task: String,
    val backend: String,
    val stamp: String,
    val question: String,
    val asked: String,
    val status: String,
    val queries: List<String> = emptyList(),
    val fresh: Boolean = false,
    val reused: Boolean = false,
    val resumed: Boolean = false,
    val sources: List<ResearchInlineSource> = emptyList(),
    val failedPages: List<String> = emptyList(),
    val progress: ResearchProgress = ResearchProgress(),
    val steps: Int = 0,
    val evidence: List<ResearchEvidence> = emptyList(),
    val material: String = "",
    val revision: Long = 0L,
) {
    val retrieved get() = status in setOf("ok", "reused")

    /** 交给模型看的那一条工具结果：结构化事实加背景原文，语气只交代机制。 */
    fun output(): Map<String, Any> = buildMap {
        put("success", status !in setOf("offline", "unavailable", "stopped"))
        put("status", status)
        put("queries", queries)
        put("fresh", fresh)
        put("reused", reused)
        put("resumed", resumed)
        put("sources", sources.mapIndexed { index, source ->
            mapOf(
                "index" to index + 1, "title" to source.title, "url" to source.url,
                "excerpt" to source.excerpt, "layer" to source.layer.ifBlank { "搜索结果" },
            )
        })
        if (failedPages.isNotEmpty()) put("page_errors", failedPages.take(3))
        val records = progress.records()
        if (records.isNotEmpty()) put("progress", records)
        if (material.isNotBlank()) put("material", material)
        put("note", note)
    }

    val note: String get() = when (status) {
        "ok" -> "这是这次真正查到的结果。想看得更细，可以再用这个工具读某一篇原文、翻页或按词定位；觉得够了就用自己的话回复对方。"
        "reused" -> "这是刚才查到、留在手上的资料。想真正重新查一次可以把 fresh 填成 true；也可以直接回复对方。"
        "empty" -> "这次翻过公开资料，没有找到对得上的内容。可以换个说法再查，也可以照实跟对方说一声。"
        "offline" -> "这次没有连上资料来源，没有拿到任何结果。可以照实跟对方说一声，或先用现有内容回复。"
        "stopped" -> "这次查询被停止，没有继续取资料。"
        else -> "这次没有可用的资料来源，没有查到东西。"
    }
}

/**
 * 这一轮真正的查资料记录：每调用一次工具就多一条，最后在回复事务里挂到刚写下的那条回话上。
 * 只有这一轮真的提交了回话才算数；没有提交时，临时任务行由账本收尾删除。
 */
internal class ResearchInlineJournal {
    private val calls = mutableListOf<ResearchInlineResult>()
    private var restored = false

    val used: Boolean get() = calls.isNotEmpty()
    fun add(result: ResearchInlineResult) { calls += result }
    val last: ResearchInlineResult? get() = calls.lastOrNull()
    val task: String? get() = last?.task?.takeIf { it.isNotBlank() }
    val evidence: List<ResearchEvidence> get() = calls.flatMap { it.evidence }.distinctBy { it.url }.take(3)
    val steps: Int get() = last?.steps ?: 0
    val progress: ResearchProgress get() = last?.progress ?: ResearchProgress()
    val asked: String get() = last?.asked.orEmpty()

    /** Compact snapshot persisted atomically with the received reply for cold restore. */
    fun snapshot(turnAttempt: Int): ReceivedResearchSnapshot? {
        val row = calls.lastOrNull { it.task.isNotBlank() } ?: return null
        if (row.status in setOf("stopped", "unavailable")) return null
        val proof = evidence
        if (proof.isEmpty()) return null
        return ReceivedResearchSnapshot(
            taskId = row.task,
            attempt = turnAttempt,
            revision = row.revision,
            progress = row.progress,
            sources = proof.take(3).map { ResearchEvidence(it.title, it.url, it.excerpt) },
            stamp = row.stamp,
            backend = row.backend,
            question = row.question,
            steps = row.steps,
        )
    }

    /** Rebuild the journal from a saved receipt so restoreDelivery reuses the original source receipt. */
    fun restore(snapshot: ReceivedResearchSnapshot) {
        if (snapshot.taskId.isBlank()) return
        val proof = snapshot.sources.take(3)
            .mapNotNull { entry -> runCatching { ResearchEvidence(entry.title, entry.url, entry.excerpt) }.getOrNull() }
        if (proof.isEmpty()) return
        calls.clear()
        calls += ResearchInlineResult(
            task = snapshot.taskId, backend = snapshot.backend, stamp = snapshot.stamp,
            question = snapshot.question, asked = snapshot.question, status = "ok",
            progress = snapshot.progress, steps = snapshot.steps, evidence = proof, revision = snapshot.revision,
        )
        restored = true
    }

    /** 回复事务内把这一轮的结果挂到这条回话上：一条消息一份回执。
     * 只有这一轮真正拿到了来源才认领为完成并挂上去；空结果、断网（没有任何证据）
     * 以及被停下、来源不可用时，直接收掉临时行，不挂无源回执、不留孤儿行。 */
    fun commit(db: SQLiteDatabase, turn: ChatTurn) {
        // 这一轮所有调用真正拿到的来源，去重后最多三条：同一篇重复调用按一次算。
        val row = calls.lastOrNull { it.task.isNotBlank() }
        if (row == null || row.status in setOf("stopped", "unavailable")) {
            if (!restored) ResearchTasks.discardInlineTurn(db, turn.id)
            return
        }
        if (evidence.isEmpty()) {
            if (!restored) ResearchTasks.discardInlineTurn(db, turn.id)
            return
        }
        if (ResearchTasks.linkInline(
                db, turn.id, turn.attempt, row.task, evidence, row.progress, row.steps,
                row.backend, row.question, row.stamp, row.revision,
            ) == null && !restored) {
            ResearchTasks.discardInlineTurn(db, turn.id)
        }
    }
}
