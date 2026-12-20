package app.lianxu.independent

import android.database.sqlite.SQLiteDatabase
import org.json.JSONArray
import org.json.JSONObject

/**
 * 一次查询里真正发生过的动作。区分检索、翻原文、补搜、翻资料和整理回复，
 * 界面据此显示此刻在做什么，以及已经做过几件。
 */
internal enum class ResearchStage(val label: String) {
    SEARCH("检索"),
    READ("阅读网页"),
    RESCUE("补搜"),
    REUSE("翻资料"),
    REVIEW("整理回复"),
}

/**
 * 平台与界面上都只出现这一层文字：动作、安全可读的检索词或网页标题、以及这次拿到几个结果。
 * [source] 是读原文时那一篇的站点，收起时的小字和历史行都从这里取同一份事实。
 */
internal data class ResearchAction(
    val stage: ResearchStage,
    val detail: String = "",
    val count: Int = 0,
    val at: Long = 0L,
    val source: String = "",
)

/** 历史里的一行：左边发生了什么，右边这次拿到几个结果或来自哪个站点。 */
internal data class ResearchRecord(val stage: ResearchStage, val text: String, val meta: String)

/**
 * 单次查询的进度记录：已完成动作按发生顺序排列，外加一个正在进行的动作。
 * 计数只记真正执行完的动作——正在读第三篇时已读仍是两篇；
 * [tries] 单独记真正发出去过几次取原文，失败的尝试也算，和已读篇数分开管。
 */
internal data class ResearchProgress(
    val actions: List<ResearchAction> = emptyList(),
    val running: ResearchAction? = null,
    val tries: Int = 0,
    val searchAttempts: Int = 0,
) {
    val searches: Int get() = actions.count { it.stage == ResearchStage.SEARCH || it.stage == ResearchStage.RESCUE }
    val pages: Int get() = actions.count { it.stage == ResearchStage.READ }
    val candidates: Int get() = actions.lastOrNull { it.stage == ResearchStage.SEARCH || it.stage == ResearchStage.RESCUE }?.count ?: 0
    val reused get() = actions.any { it.stage == ResearchStage.REUSE }
    // 失败的补搜也占一次额度。旧记录只有已完成次数，重试时沿用已知的较大值。
    val remainingSearches get() = (SEARCH_LIMIT - maxOf(searches, searchAttempts)).coerceAtLeast(0)
    val canSearch get() = remainingSearches > 0

    /** 取原文的尝试次数与真正读成的篇数各自封顶，打不开的页也占一次尝试。 */
    val canRead get() = pages < PAGE_LIMIT && tries < PAGE_LIMIT

    /** 真的发出去取一次原文：成功与否都先记一笔尝试，界面等真拿到正文才加已读。 */
    fun attempted() = copy(tries = (tries + 1).coerceAtMost(TRY_CAP))

    fun start(action: ResearchAction) = when (action.stage) {
        ResearchStage.SEARCH, ResearchStage.RESCUE ->
            copy(running = action, searchAttempts = maxOf(searches, searchAttempts) + 1)
        else -> copy(running = action)
    }

    /** 动作真的做成一件，才记一行并计入次数。[detail] 与 [count] 可以把事后才知道的标题和结果数补上。 */
    fun finish(detail: String? = null, count: Int = -1, at: Long = System.currentTimeMillis()) = running?.let {
        val settled = it.copy(
            detail = detail?.take(60) ?: it.detail,
            count = if (count >= 0) count else it.count,
            at = at,
        )
        copy(actions = actions + settled, running = null)
    } ?: this

    /** 没做成：只收掉进行中的显示，不记账。 */
    fun abandon() = copy(running = null)

    /** 胶囊和卡片唯一的标题：正在做的具体动作。 */
    fun headline(prefix: Boolean = true): String {
        val action = running ?: return if (prefix) "正在查资料…" else ""
        return when (action.stage) {
            ResearchStage.SEARCH -> "正在检索" + quoted(researchTitle(action.detail))
            ResearchStage.RESCUE -> "正在补搜" + quoted(researchTitle(action.detail))
            ResearchStage.READ -> {
                val title = researchTitle(action.detail, 32)
                when {
                    action.detail.isBlank() -> "正在读第 ${(pages + 1).coerceAtLeast(1)} 篇原文"
                    title.startsWith("《") -> "正在读$title"
                    else -> "正在读《$title》"
                }
            }
            ResearchStage.REUSE -> "正在翻看刚才查到的资料"
            ResearchStage.REVIEW -> if (action.detail == "筛选") "正在筛选来源" else "正在整理回复"
        }
    }

    /** 标题下面的小字：此刻读的是哪一站的第几篇，或者已经读过几篇。 */
    fun subtitle(): String {
        val action = running
        if (action?.stage == ResearchStage.READ) {
            val source = action.source.takeIf { it.isNotBlank() }
            val ordinal = "第 ${(pages + 1).coerceAtLeast(1)} 篇原文"
            return when {
                source != null -> "$source · $ordinal"
                // 标题里已经写着第几篇时不再重复，只补一句已经读过几篇。
                action.detail.isNotBlank() -> ordinal
                else -> "已读 $pages 篇".takeIf { pages > 0 }.orEmpty()
            }
        }
        return "已读 $pages 篇".takeIf { pages > 0 }.orEmpty()
    }

    /** 卡片底部一行：检索几次、已读几篇。 */
    fun tally(): String = "检索 $searches 次 · 已读 $pages 篇"

    /**
     * 记录里的每一行：检索和读原文按实际先后排，左边是检索词或网页标题，右边是结果数或站点。
     * 整理回复是内部的一步，标题里已经写着，不占历史行，也不拿候选条数冒充读过几篇。
     */
    fun history(): List<ResearchRecord> = actions.mapNotNull { action ->
        when (action.stage) {
            ResearchStage.SEARCH -> ResearchRecord(action.stage, researchTitle(action.detail), "${action.count} 条结果")
            ResearchStage.RESCUE -> ResearchRecord(action.stage, "补搜 " + researchTitle(action.detail), "${action.count} 条结果")
            ResearchStage.READ -> ResearchRecord(
                action.stage,
                researchTitle(action.detail, 40).takeIf { action.detail.isNotBlank() } ?: "第 ${action.count} 篇原文",
                action.source,
            )
            ResearchStage.REUSE -> ResearchRecord(action.stage, "刚才查到的资料", action.source)
            ResearchStage.REVIEW -> null
        }
    }

    /** 正在做的这一步也在历史里占一行，但它还没做成，不计入任何次数。 */
    fun runningRecord(): ResearchRecord? = running?.let { action ->
        when (action.stage) {
            ResearchStage.SEARCH -> ResearchRecord(action.stage, researchTitle(action.detail), "")
            ResearchStage.RESCUE -> ResearchRecord(action.stage, "补搜 " + researchTitle(action.detail), "")
            ResearchStage.READ -> ResearchRecord(
                action.stage,
                researchTitle(action.detail, 40).takeIf { action.detail.isNotBlank() } ?: "第 ${(pages + 1).coerceAtLeast(1)} 篇原文",
                action.source,
            )
            ResearchStage.REUSE -> ResearchRecord(action.stage, "刚才查到的资料", "")
            ResearchStage.REVIEW -> ResearchRecord(action.stage, "整理回复", "")
        }
    }

    /** 一行文字的版本，给回执与测试核对用。 */
    fun records(): List<String> = history().map { if (it.meta.isBlank()) it.text else it.text + " · " + it.meta }

    /** 失败卡沿用原来那几行字：动作、结果数和整理篇数都写在一条里，界面不动。 */
    fun legacyRecords(): List<String> = actions.map { action ->
        when (action.stage) {
            ResearchStage.SEARCH -> "检索「${action.detail}」· ${action.count} 条"
            ResearchStage.RESCUE -> "补搜「${action.detail}」· ${action.count} 条"
            ResearchStage.READ -> "读《${action.detail}》" + if (action.count > 0) "· 第 ${action.count} 篇" else ""
            ResearchStage.REUSE -> "翻看刚才查到的资料"
            ResearchStage.REVIEW -> "整理回复".let { if (action.count > 0) "$it · ${action.count} 篇原文" else it }
        }
    }

    fun encode(): String = JSONObject()
        .put("a", JSONArray(actions.map { row(it) }))
        .put("r", running?.let { row(it) } ?: JSONObject.NULL)
        .put("t", tries)
        .put("s", searchAttempts)
        .toString()

    companion object {
        /** 内置网页：一次查询最多三次检索，每次最多五条候选。 */
        const val SEARCH_LIMIT = 3
        /** 整次查询合计最多打开五篇原文。 */
        const val PAGE_LIMIT = 5
        /** 一次检索最多留给模型几条候选。 */
        const val CANDIDATES = 5
        /** 尝试次数的硬上限，防止坏记录把计数顶穿。 */
        const val TRY_CAP = 99

        private fun row(action: ResearchAction) = JSONArray()
            .put(action.stage.name).put(action.detail).put(action.count).put(action.at).put(action.source)

        private fun read(raw: JSONArray): ResearchAction? = runCatching {
            val stage = ResearchStage.valueOf(raw.getString(0))
            ResearchAction(
                stage, raw.optString(1).take(60), raw.optInt(2, 0), raw.optLong(3, 0L),
                raw.optString(4).take(60),
            )
        }.getOrNull()

        /** 旧记录没有尝试次数：那时候只有读成的篇数，按已读篇数还原。 */
        fun decode(raw: String): ResearchProgress = runCatching {
            val json = JSONObject(raw)
            val rows = json.optJSONArray("a")?.let { array -> (0 until array.length()).mapNotNull { read(array.getJSONArray(it)) } }.orEmpty()
            val running = json.optJSONArray("r")?.let { read(it) }
            val tries = if (json.has("t")) json.optInt("t", 0).coerceIn(0, TRY_CAP) else rows.count { it.stage == ResearchStage.READ }
            ResearchProgress(rows.takeLast(40), running, tries, json.optInt("s", 0).coerceIn(0, SEARCH_LIMIT))
        }.getOrDefault(ResearchProgress())
    }
}

/**
 * 进度记录的落点是既有的 preferences 表：按任务分开，重启后照旧可读，
 * 不进聊天正文、不进长期记忆，也不改数据库版本。
 */
internal object ResearchJournal {
    const val PREFIX = "research-progress:"
    fun key(task: String) = PREFIX + task

    fun read(db: SQLiteDatabase, task: String): ResearchProgress? =
        db.rawQuery("SELECT value FROM preferences WHERE key=?", arrayOf(key(task))).use {
            if (it.moveToFirst()) ResearchProgress.decode(it.getString(0)) else null
        }

    fun put(db: SQLiteDatabase, task: String, progress: ResearchProgress) {
        db.execSQL(
            "INSERT OR REPLACE INTO preferences(key,value) VALUES(?,?)",
            arrayOf<Any>(key(task), progress.encode()),
        )
    }
}

/** 只在界面里用到的短词：检索词和网页标题都要先过一遍，保证能见人。 */
internal fun researchDigest(raw: String, limit: Int = 24): String =
    raw.replace(Regex("""\s+"""), " ").trim().take(limit).ifBlank { "这个问题" }

/**
 * 界面上的标题短词：压成一行、按长度收口，书名号只留配得上对的那一对。
 * 检索词被截断时不会留下半截《，落单的》也不单独出现在界面上。
 */
internal fun researchTitle(raw: String, limit: Int = 24): String {
    val squeezed = raw.replace(Regex("""\s+"""), " ").trim().take(limit).trim()
    if (squeezed.isEmpty()) return "这个问题"
    val out = StringBuilder(squeezed.length)
    var open = -1
    for (ch in squeezed) {
        when (ch) {
            '《' -> {
                // 连着两个书名号：前一个配不上对，直接从要显示的文字里退掉。
                if (open >= 0) out.setLength(open)
                open = out.length
                out.append(ch)
            }
            '》' -> if (open >= 0) {
                out.append(ch)
                open = -1
            }
            else -> out.append(ch)
        }
    }
    if (open >= 0) out.setLength(open)
    return out.toString().trim().ifBlank { "这个问题" }
}

/** 标题里已经带书名号就原样用，其余用「」括起来。 */
private fun quoted(title: String) = if (title.startsWith("《")) title else "「$title」"
