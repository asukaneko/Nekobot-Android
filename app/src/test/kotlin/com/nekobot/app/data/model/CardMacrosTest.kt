package com.nekobot.app.data.model

import com.nekobot.app.data.local.ai.AIPipeline
import com.nekobot.app.data.local.ai.CharacterIdentity
import com.nekobot.app.data.local.ai.CharacterProfile
import com.nekobot.app.data.local.ai.CharacterRuntime
import com.nekobot.app.data.local.ai.ChatRequest
import com.nekobot.app.data.local.ai.LocalPromptBuilder
import com.nekobot.app.data.local.ai.PipelineCallbacks
import com.nekobot.app.data.local.ai.PipelineContext
import com.nekobot.app.data.local.ai.ProfileRepository
import kotlinx.coroutines.runBlocking
import com.nekobot.app.data.local.ai.RoleplayGenerationPrompts
import com.nekobot.app.data.local.cardMacros
import com.nekobot.app.data.local.db.LocalCharacterEntity
import com.nekobot.app.data.local.db.LocalSessionEntity
import com.nekobot.app.data.local.promptPersona
import com.nekobot.app.data.local.toSession
import com.nekobot.app.ui.screens.chat.renderCardGreeting
import org.junit.Assert.*
import org.junit.Test

class CardMacrosTest {
    private val session = LocalSessionEntity(
        id = "demo-chat", name = "demo", characterId = "demo-role", characterName = "Demo",
        firstMessage = "{{char}} / {{User}} / {{故乡}}", createdAt = "1", updatedAt = "1",
        personaMacros = """{"user":"Player A","故乡":"demo-place"}""", userPersona = "from {{故乡}}"
    )

    @Test fun findsOnlyEditableFieldsAndCombinesDuplicates() {
        val card = CharacterPreset(
            description = "{{char}} {{time}} {{date}} {{random::a::b}} {{persona}} {{getvar::test}}",
            scenario = "{{故乡}}", rules = listOf("{{ TEAM }}"), exampleDialogues = "{{team}}",
            alternateGreetings = listOf("{{ User }} / {{USER}}"), greeting = "{{user}}",
            systemPrompt = "{{job}}", firstMessage = "{{{test}}}"
        )
        assertEquals(listOf("user", "故乡", "job", "team"), CardMacros.fields(card))
        assertTrue(CardMacros.fields(CharacterPreset(description = "{{char}}")).isEmpty())
    }

    @Test fun literalSinglePassAndGracefulFallback() {
        val literal = """$1\demo{{user}}"""
        val macros = CardMacros("Demo", mapOf("user" to literal), "demo-profile")
        assertEquals("$literal Demo demo-profile {{unset}}", macros.render("{{ USER }} {{char}} {{persona}} {{unset}}"))
        assertEquals(literal, RoleplayGenerationPrompts.applyMacros("{{user}}", literal, "demo"))
        assertTrue(CardMacros.decode("[]").isEmpty())
        assertTrue(CardMacros.decode("""{"user":" ","age":null,"char":"ignored"}""").isEmpty())
    }

    @Test fun promptAndGreetingUseSameSessionWithoutRewritingSource() {
        val card = LocalCharacterEntity("demo-role", "Demo", systemPrompt = "{{user}} @ {{故乡}}",
            createdAt = "1", updatedAt = "1")
        val prompt = LocalPromptBuilder.build(session, card, emptyList(), "{{user}}")
        assertTrue(prompt.first()["content"].toString().contains("Player A @ demo-place"))
        assertEquals("Demo / Player A / demo-place", prompt[1]["content"])
        assertEquals("{{user}}", prompt.last()["content"])
        val raw = listOf(Message(role = "assistant", content = session.firstMessage))
        assertEquals(prompt[1]["content"], session.toSession().renderCardGreeting(raw).single().content)
        assertEquals(session.firstMessage, raw.single().content)
        assertTrue(session.promptPersona()!!.contains("from demo-place"))
        val other = session.copy(id = "demo-other", personaMacros = """{"user":"Player B"}""")
        assertEquals("Demo / Player B / {{故乡}}", other.toSession().renderCardGreeting(raw).single().content)
        assertNull(session.copy(companionMode = true).cardMacros())
        assertNull(session.copy(sessionMode = "agent").cardMacros())
    }

    @Test fun pipelineResolvesTheCardBeforeSending() = runBlocking {
        val runtime = CharacterRuntime(profileRepo = object : ProfileRepository {
            override suspend fun getById(id: String) = CharacterProfile(
                id = id, name = "Demo", systemPrompt = "{{Char}} / {{ user }}",
                rules = listOf("place: {{故乡}}"), exampleDialogues = "{{user}}: demo"
            )
        })
        val ctx = PipelineContext(ChatRequest.forLocal(sessionId = session.id, content = "demo"))
        val callbacks = object : PipelineCallbacks() {
            override fun loadMessages(ctx: PipelineContext): List<Map<String, Any>> {
                ctx.cardMacros = session.cardMacros()
                return listOf(mapOf("role" to "user", "content" to ctx.chatRequest.content))
            }
            override fun getCharacterRuntime(ctx: PipelineContext) = runtime
            override fun getCharacterContext(ctx: PipelineContext) = CharacterIdentity(
                characterId = "demo-role", targetId = "demo-user", scopeId = session.id
            )
        }
        AIPipeline().prepareContext(ctx, callbacks)
        val system = ctx.messages.filter { it["role"] == "system" }.joinToString { it["content"].toString() }
        assertTrue(system.contains("Demo / Player A"))
        assertTrue(system.contains("place: demo-place"))
        assertTrue(system.contains("Player A: demo"))
    }
}
