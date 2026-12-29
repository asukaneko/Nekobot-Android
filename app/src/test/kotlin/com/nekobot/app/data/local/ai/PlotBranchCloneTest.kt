package com.nekobot.app.data.local.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlotBranchCloneTest {
    private fun sampleManager(): PlotGraphManager {
        val manager = PlotGraphManager()
        manager.addNode(
            PlotNode(
                id = "src-root",
                conversationId = "src",
                title = "起点",
                summary = "起点摘要",
                userMessage = "开始",
                assistantMessage = "开场白甲",
                mood = "平静"
            )
        )
        manager.addChoice(PlotChoice(id = "src-choice", nodeId = "src-root", text = "走向乙", level = "important"))
        manager.selectChoice("src-choice")
        manager.branchFrom(
            "src-choice",
            PlotNode(
                id = "src-child",
                conversationId = "src",
                title = "分支乙",
                summary = "乙摘要",
                userMessage = "走向乙",
                assistantMessage = "候选乙正文",
                level = "important",
                mood = "开心"
            )
        )
        // 另一条未被当前分支选中的分支节点，不应出现在克隆路径中
        manager.addNode(PlotNode(id = "src-other-branch", conversationId = "src", title = "另一支"))
        // 其他会话的节点绝不能被克隆或改动
        manager.addNode(PlotNode(id = "external-node", conversationId = "other-session", title = "外部会话"))
        return manager
    }

    @Test
    fun cloneBranchProducesIsolatedConversationCopyWithoutTouchingSource() {
        val manager = sampleManager()
        val sourceGraphBefore = manager.getGraph("src")
        val sourceActiveBefore = manager.getActiveNodeId("src")

        val branch = manager.cloneBranchForConversation("src", "fork-session", "src-child")
        assertNotNull(branch)
        branch!!

        // 计算克隆本身不修改管理器状态
        assertEquals(sourceGraphBefore, manager.getGraph("src"))
        assertEquals(sourceActiveBefore, manager.getActiveNodeId("src"))
        assertTrue(manager.getGraph("fork-session")["nodes"].let { (it as List<*>).isEmpty() })

        manager.replaceConversationsFromJson(
            conversationIdsToReplace = setOf("fork-session"),
            graphJson = branch.graphJson,
            allowedConversationIds = setOf("fork-session")
        )

        assertEquals(sourceGraphBefore, manager.getGraph("src"))
        assertEquals(sourceActiveBefore, manager.getActiveNodeId("src"))
        assertEquals("外部会话", manager.getNode("external-node")?.title)

        val forkNodes = manager.getGraph("fork-session")["nodes"] as List<Map<String, Any>>
        assertEquals(2, forkNodes.size)
        assertTrue(forkNodes.none { it["id"] in setOf("src-root", "src-child", "src-other-branch") })
        assertTrue(forkNodes.all { it["conversation_id"] == "fork-session" })

        val activeNode = manager.getLatestNode("fork-session")
        assertEquals(branch.anchorNodeId, activeNode?.id)
        assertEquals("候选乙正文", activeNode?.assistantMessage)
        assertEquals("分支乙", activeNode?.title)
        assertEquals("important", activeNode?.level)

        // 根节点上的已选选项仍指向克隆出的根节点选项，ID 已重映射
        val rootPath = manager.pathToNode(branch.anchorNodeId)
        val clonedRoot = rootPath.first()
        assertEquals(null, clonedRoot.parentNodeId)
        assertNotNull(clonedRoot.selectedChoiceId)
        val choicesOnClonedRoot = manager.getGraph("fork-session")["choices"] as List<Map<String, Any>>
        assertTrue(choicesOnClonedRoot.any { it["id"] == clonedRoot.selectedChoiceId && it["node_id"] == clonedRoot.id })
        assertEquals("src-child", sourceActiveBefore)
    }

    @Test
    fun cloningTwiceYieldsDisjointNodeAndChoiceIds() {
        val manager = sampleManager()
        val first = manager.cloneBranchForConversation("src", "fork-1", "src-child")!!
        val second = manager.cloneBranchForConversation("src", "fork-2", "src-child")!!
        assertTrue(first.nodeIdMap.values.toSet().intersect(second.nodeIdMap.values.toSet()).isEmpty())
        manager.replaceConversationsFromJson(setOf("fork-1"), first.graphJson, setOf("fork-1"))
        manager.replaceConversationsFromJson(setOf("fork-2"), second.graphJson, setOf("fork-2"))
        assertEquals(2, (manager.getGraph("fork-1")["nodes"] as List<*>).size)
        assertEquals(2, (manager.getGraph("fork-2")["nodes"] as List<*>).size)
    }
}
