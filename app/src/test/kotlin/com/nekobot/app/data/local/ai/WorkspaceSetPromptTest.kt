package com.nekobot.app.data.local.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 工作集说明注入：说明为空时不注入，有说明时带上工作集名称。 */
class WorkspaceSetPromptTest {

    @Test
    fun `injects workset note under its own key`() {
        val stack = PromptStack()
        stack.addWorkspaceSetPrompt("项目 A", "  这批会话共用 specs/ 与 docs/，改动前先读 README。  ")

        val item = stack.get(WORKSPACE_SET_PROMPT_KEY)
        assertEquals("workspace.set", WORKSPACE_SET_PROMPT_KEY)
        assertTrue(item != null && item.content.contains("项目 A"))
        assertTrue(item!!.content.contains("改动前先读 README"))
        // 首尾空白被裁掉，不把用户的换行原样塞进提示词
        assertTrue(item.content.trimEnd().endsWith("改动前先读 README。"))
        assertEquals(PromptStack.Priority.AGENT_MEMORY + 1, item.priority)
        assertEquals("session", item.scope)
    }

    @Test
    fun `blank note is not injected`() {
        val stack = PromptStack()
        stack.addWorkspaceSetPrompt("项目 A", "   ")
        assertNull(stack.get(WORKSPACE_SET_PROMPT_KEY))

        stack.addWorkspaceSetPrompt(null, null)
        assertNull(stack.get(WORKSPACE_SET_PROMPT_KEY))
    }
}
