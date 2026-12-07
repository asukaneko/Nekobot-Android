package com.nekobot.app.ui.screens.sessions

import androidx.compose.runtime.Immutable
import com.nekobot.app.data.model.WorkspaceSet

/** 未加入工作集的分组键。 */
const val SESSION_SECTION_NO_WORKSET = "__no_workspace_set__"

/**
 * 按工作集折叠展示时的一组会话。
 *
 * @param worksetId 工作集 id；null 表示"未加入工作集"的兜底分组
 * @param title 分组标题（工作集名称）；null 时界面显示通用文案
 */
@Immutable
data class SessionWorkspaceSection(
    val worksetId: String?,
    val title: String?,
    val rows: List<SessionListRow>
) {
    val key: String get() = worksetId ?: SESSION_SECTION_NO_WORKSET
    val isCatchAll: Boolean get() = worksetId == null
    val sessionCount: Int get() = rows.size
}

/**
 * 把会话行按工作集分组。
 *
 * 排序：工作集按「组内最新会话」从新到旧排列（常用的排在前面），
 * 未加入工作集的会话统一放在最后；组内顺序保持传入时的顺序（调用方已按时间排好）。
 *
 * 会话引用了已删除/未知的工作集时归入兜底分组，避免列表里出现空标题。
 */
fun buildWorkspaceSetSections(
    rows: List<SessionListRow>,
    sets: List<WorkspaceSet>
): List<SessionWorkspaceSection> {
    if (rows.isEmpty()) return emptyList()
    val knownIds = sets.map { it.id }.toHashSet()
    val grouped = LinkedHashMap<String?, MutableList<SessionListRow>>()
    val unknown = mutableListOf<SessionListRow>()
    rows.forEach { row ->
        val id = row.workspaceSetId?.takeIf { it in knownIds }
        if (id == null) {
            unknown += row
        } else {
            grouped.getOrPut(id) { mutableListOf() } += row
        }
    }

    val sections = grouped.mapNotNull { (id, groupRows) ->
        val set = sets.firstOrNull { it.id == id } ?: return@mapNotNull null
        SessionWorkspaceSection(worksetId = id, title = set.name, rows = groupRows)
    }.sortedByDescending { section ->
        // 组内已按时间倒序，取最新的时间戳排序；时间缺失时排到最后
        section.rows.firstOrNull()?.updatedAt.orEmpty()
    }.toMutableList()

    if (unknown.isNotEmpty()) {
        sections += SessionWorkspaceSection(worksetId = null, title = null, rows = unknown)
    }
    return sections
}

/**
 * 会话列表的一种渲染项：分组标题或会话行。
 */
sealed interface SessionListEntry {
    val key: String

    /** 工作集分组标题（可点击收起 / 展开）。 */
    data class GroupHeader(
        val groupKey: String,
        /** 工作集名称；null 表示「未加入工作集」的兜底分组 */
        val title: String?,
        val sessionCount: Int,
        val collapsed: Boolean
    ) : SessionListEntry {
        override val key: String get() = "header:$groupKey"
    }

    /** 会话行；[first] / [last] 用于列表首尾的圆角与分隔线。 */
    data class Row(
        val row: SessionListRow,
        val first: Boolean,
        val last: Boolean
    ) : SessionListEntry {
        override val key: String get() = row.key
    }
}

/**
 * 把会话行摊平成 LazyColumn 可直接渲染的项。
 *
 * [groupBySet] 为 false 时与原来的时间列表完全一致（只是包了一层 [SessionListEntry.Row]）。
 */
fun buildSessionListEntries(
    rows: List<SessionListRow>,
    sets: List<WorkspaceSet>,
    groupBySet: Boolean,
    collapsed: Set<String>
): List<SessionListEntry> {
    if (!groupBySet) {
        return rows.mapIndexed { index, row ->
            SessionListEntry.Row(row = row, first = index == 0, last = index == rows.lastIndex)
        }
    }
    val entries = ArrayList<SessionListEntry>(rows.size + sets.size)
    buildWorkspaceSetSections(rows, sets).forEach { section ->
        val sectionCollapsed = section.key in collapsed
        entries += SessionListEntry.GroupHeader(
            groupKey = section.key,
            title = section.title,
            sessionCount = section.sessionCount,
            collapsed = sectionCollapsed
        )
        if (sectionCollapsed) return@forEach
        section.rows.forEachIndexed { index, row ->
            entries += SessionListEntry.Row(
                row = row,
                first = index == 0,
                last = index == section.rows.lastIndex
            )
        }
    }
    return entries
}
