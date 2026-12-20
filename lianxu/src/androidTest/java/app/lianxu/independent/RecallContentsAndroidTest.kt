package app.lianxu.independent

import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*

class RecallContentsAndroidTest {
    private val context get()=InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var store:Store;private lateinit var name:String
    private val repo get()=ProcessingRepository(store)
    private val db get()=store.writableDatabase
    @Before fun setup()=runBlocking{name="recall-content-${System.nanoTime()}.db";store=Store(context,name);store.add(listOf(Friend("a","甲","合成"),Friend("b","乙","合成")),false);Unit}
    @After fun close(){store.close();context.deleteDatabase(name)}
    private suspend fun memory(text:String="你喜欢雨天的安静。")=repo.manualSave("a",null,text,MemoryCategory.STATE_FACT,false,false,MemoryAbout.USER)
    private fun origin(m:StoredMemory,clarity:Double=100.0)=RecallContentOrigin("memory",m.id,m.version,if(clarity>60)"full"else if(clarity>=20)"gist"else"trace")
    private fun activity(refs:List<RecallContentRef?>?,tool:String="agent_memory_read")=ChatToolActivity("hit",1,"让我想一想","success",kind=ChatToolActivity.READ,tool=tool,recallGroup="g",recallRefs=refs)
    private suspend fun memoryRefs(m:StoredMemory,clarity:Double=100.0):List<RecallContentRef?>?{
        val capture=RecallContentCapture(repo,"a")
        val body=MemoryForgetting.text(m,clarity){repo.describe(m)}
        val rows=listOf(mapOf<String,Any>("id" to m.id,"source_type" to "companion_memory","content" to body.take(600)))
        return capture.capture(rows,mapOf("status" to "found","results" to rows),listOf(origin(m,clarity)))
    }
    private suspend fun parts(refs:List<RecallContentRef?>?,role:String="a")=repo.recallContents(role,listOf(activity(refs)))
    private suspend fun dialogue(text:String):ChatTurn {val ledger=ChatLedger(store);val turn=ledger.begin("a",text,"synthetic");check(ledger.finish(turn.id,turn.attempt,"合成回复"));return turn}
    private fun historyRow(turn:ChatTurn,text:String,start:Int=0,length:Int=text.length)=mapOf<String,Any>("message_id" to turn.userMessageId.toString(),"source_revision" to stableDigest(text),"snippet" to text.substring(start,start+length),"text_offset" to start,"next_text_offset" to start+length)
    @Test fun laterMemoryEditsShowTheCurrentText()=runBlocking{
        val m=memory();val refs=memoryRefs(m)
        repo.manualSave("a",MemoryEditTarget(m),"后来改成喜欢晴天。",m.category,false,false,m.about)
        assertEquals(listOf(RecallContentPart.Text("后来改成喜欢晴天。")),parts(refs))
    }
    @Test fun normalHistorySnippetUsesCurrentTextAfterAnEditAndHidesAfterRetraction()=runBlocking{
        val old="那次我们一起在窗边听雨。";val turn=dialogue(old);val row=historyRow(turn,old,2,8)
        val capture=RecallContentCapture(repo,"a")
        val refs=capture.capture(listOf(row),mapOf("status" to "found","results" to listOf(row)),listOf(RecallContentOrigin("message",turn.userMessageId.toString(),1,"full")))
        assertNotNull(refs)
        val changes=SourceChanges(repo);changes.confirm(changes.preview("a",turn.userMessageId,"user","改写后的聊天内容",false))
        assertEquals(listOf(RecallContentPart.Text("改写后的聊天内容")),parts(refs))
        changes.confirm(changes.preview("a",turn.userMessageId,"user","",true))
        assertEquals(listOf(RecallContentPart.Deleted),parts(refs))
    }
}
