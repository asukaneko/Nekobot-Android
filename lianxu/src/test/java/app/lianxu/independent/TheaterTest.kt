package app.lianxu.independent

import java.sql.DriverManager
import org.junit.Assert.*
import org.junit.Test

class TheaterTest {
    @Test fun theaterIsOutsidePersistedToolOrder() {
        val order = listOf("image", "video", "memory", "contact", "stickers")
        assertEquals("toolbox-order-v1", ToolboxPreferences.ORDER_KEY)
        assertEquals(order, ToolboxPreferences.defaultOrder)
        assertThrows(IllegalArgumentException::class.java) { ToolboxPreferences.encodeOrder(order + "theater") }
    }

    private val friend=Friend("a","林","角色定义里称呼 {{user}}")
    private val session=TheaterSession("stage","a",TheaterSettings("虚构学院","小星"))
    private val prompts=RolePrompts(expression="{{char}}的语气",initialRelationship="原关系",extra="日常附加")
    private fun build(turns:List<TheaterTurn> = emptyList(),limit:Int=4096,settings:TheaterSettings=session.settings)=
        TheaterPrompt.build(friend,session.copy(settings=settings),prompts,listOf("日常记忆"),turns,TheaterAction.PLAY,"出场",limit,128)
    @Test fun scopedPersonaAndOptionalReferences(){
        val request=build()
        val header=request.messages.first().content
        assertTrue("小星" in header && "林的语气" in header)
        for(excluded in listOf("原关系","日常附加","日常记忆","{{user}}"))assertFalse(excluded in header)
        assertEquals("theater-stage",request.conversationId)
        assertTrue(request.tools.isEmpty())
        assertTrue("日常记忆" in build(settings=session.settings.copy(useMemory=true)).messages.first().content)
    }
    @Test fun trimOnlyWholeOldRounds(){
        val old=TheaterTurn(1,"旧".repeat(8000),"旧回答","1")
        val recent=TheaterTurn(2,"新台词","新回答","2")
        val pending=TheaterTurn(3,"不重复本条",null,"3")
        val actual=build(listOf(old,recent,pending),1024).messages.drop(1)
        assertEquals(listOf("新台词","新回答","出场"),actual.map{it.content})
        assertThrows(IllegalArgumentException::class.java){build(limit=129)}
    }
    @Test fun approvedMemoryRetainsFictionPrefixExactlyOnce(){
        assertEquals("【合写虚构番外】我们合写了学院故事",theaterMemoryText("【合写虚构番外】我们合写了学院故事"))
        assertThrows(IllegalArgumentException::class.java){theaterMemoryText("【合写虚构番外】 ")}
        assertThrows(IllegalArgumentException::class.java){theaterMemoryText("字".repeat(8000))}
    }
    @Test fun upgradeAddsOneLocalStagePerRoleWithoutTouchingExistingData(){
        DriverManager.getConnection("jdbc:sqlite::memory:").use{connection->connection.createStatement().use{s->
            s.execute("PRAGMA foreign_keys=ON")
            s.execute("PRAGMA user_version=25")
            s.execute("CREATE TABLE friends(id TEXT PRIMARY KEY)")
            s.execute("INSERT INTO friends VALUES ('a'),('b')")
            TheaterRepository.schema.forEach{s.execute(it)}
            for(role in listOf("a","b")){
                s.execute("INSERT INTO theater_sessions(id,friend_id,story,persona,use_memory) VALUES ('s$role','$role','','',0)")
                s.execute("INSERT INTO theater_messages(session_id,input,attempt) VALUES ('s$role','台词','first')")
            }
            assertThrows(java.sql.SQLException::class.java){s.execute("INSERT INTO theater_sessions(id,friend_id,story,persona,use_memory) VALUES ('other','a','','',0)")}
            s.execute("DELETE FROM friends WHERE id='a'")
            s.executeQuery("SELECT session_id FROM theater_messages").use{assertTrue(it.next());assertEquals("sb",it.getString(1));assertFalse(it.next())}
        }}
    }
}
