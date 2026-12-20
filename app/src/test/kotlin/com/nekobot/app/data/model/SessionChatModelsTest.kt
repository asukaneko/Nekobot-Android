package com.nekobot.app.data.model

import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionChatModelsTest {
    private val defaults = SessionChatModels(
        listOf("model-a", "model-b", "model-c").mapIndexed { index, id ->
            SessionChatModel(id, id, id, index)
        }
    )

    @Test
    fun `首选模型移到队首且不改变工作集的备用顺序`() {
        val selected = defaults.withPrimary("model-c")
        assertTrue(selected.customized)
        assertEquals(listOf("model-c", "model-a", "model-b"), selected.models.map { it.id })
        assertFalse(defaults.customized)
        assertEquals("model-a", defaults.models.first().id)
        assertTrue(defaults.withPrimary("model-a").customized)
    }

    @Test
    fun `默认或失效的模型不标为已自定义`() {
        assertSame(defaults, defaults.withPrimary(null))
        assertSame(defaults, defaults.withPrimary("missing"))
    }

    @Test
    fun `本地草稿的模型选择不发往服务器`() {
        val request = CreateSessionRequest(sessionMode = "agent", initialChatModelId = "model-b")
        assertFalse(Gson().toJson(request).contains("model-b"))
    }
}
