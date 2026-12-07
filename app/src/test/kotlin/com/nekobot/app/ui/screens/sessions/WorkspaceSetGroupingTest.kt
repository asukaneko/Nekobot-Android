package com.nekobot.app.ui.screens.sessions

import com.nekobot.app.data.model.Session
import com.nekobot.app.data.model.WorkspaceSet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 按工作集折叠展示：分组顺序、兜底分组与折叠后的可见行。 */
class WorkspaceSetGroupingTest {

    private fun rows() = buildSessionListRows(
        sessions = listOf(
            Session(id = "a1", sessionMode = "agent", updatedAt = "2026-01-03", workspaceSetId = "set-a"),
            Session(id = "b1", sessionMode = "agent", updatedAt = "2026-01-02", workspaceSetId = "set-b"),
            Session(id = "loose", sessionMode = "agent", updatedAt = "2026-01-01"),
            Session(id = "a2", sessionMode = "agent", updatedAt = "2025-12-30", workspaceSetId = "set-a"),
            Session(id = "ghost", sessionMode = "agent", updatedAt = "2025-12-29", workspaceSetId = "deleted-set")
        ),
        characters = emptyList()
    )

    private val sets = listOf(
        WorkspaceSet(id = "set-a", name = "项目 A"),
        WorkspaceSet(id = "set-b", name = "项目 B")
    )

    @Test
    fun groupsByWorksetAndKeepsUnknownMembershipInCatchAll() {
        val sections = buildWorkspaceSetSections(rows(), sets)

        assertEquals(listOf("set-a", "set-b", null), sections.map { it.worksetId })
        assertEquals("项目 A", sections[0].title)
        assertEquals(listOf("a1", "a2"), sections[0].rows.map { it.id })
        // 引用了已删除工作集的会话归入兜底分组，不单独开一个空标题分组
        assertEquals(listOf("loose", "ghost"), sections[2].rows.map { it.id })
        assertTrue(sections[2].isCatchAll)
    }

    @Test
    fun collapsedSectionKeepsHeaderButHidesRows() {
        val entries = buildSessionListEntries(rows(), sets, groupBySet = true, collapsed = setOf("set-a"))

        assertEquals(
            listOf(
                "header:set-a", "header:set-b", "b1", "header:$SESSION_SECTION_NO_WORKSET", "loose", "ghost"
            ),
            entries.map { it.key }
        )
        val header = entries.first() as SessionListEntry.GroupHeader
        assertTrue(header.collapsed)
        assertEquals(2, header.sessionCount)
        // 收起的分组只保留标题，行不再出现在渲染项里
        assertTrue(entries.none { it is SessionListEntry.Row && it.row.id == "a1" })
    }

    @Test
    fun flatModeKeepsTimeOrderAndMarksEnds() {
        val entries = buildSessionListEntries(rows(), sets, groupBySet = false, collapsed = emptySet())

        assertEquals(listOf("a1", "b1", "loose", "a2", "ghost"), entries.map { it.key })
        assertTrue((entries.first() as SessionListEntry.Row).first)
        assertTrue((entries.last() as SessionListEntry.Row).last)
    }
}
