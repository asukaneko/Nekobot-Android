package app.lianxu.independent

import com.google.gson.JsonParseException
import com.google.gson.JsonParser
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class ReplyAccountingTest {
    private val source=SourceRef("a",9,1)
    private val context=RoleContext("a",source,mapOf(9L to source),emptyList(),emptyList(),emptyList(),emptyList())
    private val config=ModelConfig("fake","fake","custom","https://example.invalid","fake",64000,4096)
    private fun items(count:Int=5)=(0 until count).map{i->
        val id=9L+i*2
        ReplyAccountingQueue.Item(ChatTurn("t$i","a",id,id+1,TurnState.COMPLETED,1,"fake",null),SourceRef("a",id,1),"用户原话$i","确实显示的正文$i",1000L+i,"COMPLETED")
    }
    private fun emptyBatch(rows:List<ReplyAccountingQueue.Item>)="""{"records":[${rows.indices.joinToString{ """{"source":${it+1},"record":null}""" }}]}"""
    private val batch=ReplyAccountingQueue.Batch("segment",emptyList())
    private suspend fun review(client:TextChatClient,rows:List<ReplyAccountingQueue.Item>,active:()->Boolean)=
        ReviewBatchModel.run(client,config,"fake",batch,rows,emptyList(),emptyList(),"你就是甲",200000,active).records
    @Test fun defaultIsFiveAndExistingSettingsUpgradeWithoutChangingSummary(){
        val original=MemoryRules(summaryRounds=20).json().also{it.remove("reviewRounds")}
        val value=MemoryRules.from(original)
        assertEquals(5,value.reviewRounds);assertEquals(20,value.summaryRounds)
        assertEquals(2,MemoryRules.from(value.copy(reviewRounds=2).json()).reviewRounds)
        assertFalse(value.copy(reviewRounds=0).valid())
    }
    @Test fun fiveTurnsUseOnePrivateModelRequest():Unit=runBlocking{
        val rows=items();val requests=mutableListOf<TextChatRequest>()
        val client=object:TextChatClient{override suspend fun complete(config:ModelConfig,key:String,request:TextChatRequest):TextChatResult{
            requests+=request;return TextChatResult.Success(emptyBatch(rows),displayReasoning="不应出现在聊天里的回顾思考")
        }}
        val result=review(client,rows){true}
        assertEquals(1,requests.size);assertEquals(rows.map{it.source.turnId}.toSet(),result.keys);assertTrue(result.values.all{it==null})
        val request=requests.single();assertTrue(request.jsonObject);assertTrue(request.tools.isEmpty())
        val text=request.messages.joinToString("\n"){it.content}
        rows.forEach{assertTrue(text.contains(it.input));assertTrue(text.contains(it.spoken))}
        for(field in listOf("appraisal","feelings","choices","judgment","feedback","usedLearningIds","consideredLearningIds","experience.memory"))assertFalse(field,text.contains(field))
        assertTrue(text.contains(ReviewBatchModel.HEADING));assertFalse(text.contains("P/C/V/B"));assertFalse(text.contains("[companion.reply.v1]"))
    }
    @Test fun nullEventSourceUsesTheFrozenRowButInvalidSourcesAreRejected(){
        fun event(id:String)=RelationInputContract.reviewEvent(JsonParser.parseString("""{"消息":$id,"P":"轻"}""").asJsonObject,source)
        assertEquals(source.turnId,event("null")["消息"].asLong)
        for(id in listOf("[]","{}","-1")){
            assertEquals("REVIEW_SOURCE_MISMATCH",runCatching{event(id)}.exceptionOrNull()?.message)
        }
    }
    @Test fun reschedulingLevelsReachTheRelationshipPromptThroughTheExistingFormula(){
        val at=1000L
        for((size,expectation,importance) in listOf(Triple("小","低","低"),Triple("中","中","中"),Triple("大","高","中"))){
            val event=RelationInputContract.reviewEvent(JsonParser.parseString("""{"没达到预期":"$size"}""").asJsonObject,source)
            val row=requireNotNull(RelationInputContract.parse(event,source,at,0,emptyList()))
            assertEquals(size,row.gap);assertEquals(expectation,row.expectation);assertEquals(importance,row.importance)
            val state=RelationshipProjector.project(RelationTemplate.STEADY.parameters,listOf(row),at,RelationStart.FRIENDS)
            val expected=when(size){"小"->.0252;"中"->.126;else->.252}
            assertEquals(size,expected,state.disappointment,1e-10)
            assertEquals(size,size!="小",RelationshipPrompt.render(state,at){null}.contains("对先前的落空还有点在意"))
        }
    }
    @Test fun selectionAndCredentialReadShareOneOffThreadSnapshot():Unit=runBlocking {
        val caller=Thread.currentThread()
        val selected=CountDownLatch(1)
        val attemptingWrite=CountDownLatch(1)
        val changed=CountDownLatch(1)
        var purpose=ModelPurpose.CHAT
        var storedKey="original"
        val writer=async(Dispatchers.Default){
            check(selected.await(5,TimeUnit.SECONDS))
            attemptingWrite.countDown()
            AppMutationGate.write{purpose=ModelPurpose.REVIEW;storedKey="replacement"}
            changed.countDown()
        }
        val snapshot=readSelectedCredential(select={
            assertNotSame(caller,Thread.currentThread())
            val initial=purpose
            selected.countDown()
            assertTrue(attemptingWrite.await(5,TimeUnit.SECONDS))
            initial
        },read={chosen->
            assertFalse(changed.await(150,TimeUnit.MILLISECONDS))
            ModelCredential(config,storedKey,chosen.key)
        })
        writer.await()
        assertEquals("chat",snapshot?.stamp);assertEquals("original",snapshot?.key)
        assertEquals(ModelPurpose.REVIEW,purpose);assertEquals("replacement",storedKey)
    }
    @Test fun unknownBackupPurposeIsAnArgumentError(){
        val json=JsonParser.parseString("""{"future-model":"example"}""").asJsonObject
        val error=assertThrows(IllegalArgumentException::class.java){backupPurposeSelections(json)}
        assertEquals("未知模型用途：future-model",error.message)
    }
    @Test fun backupRemapsNoteAnchorButPreservesItsTextAndOriginalExpiry(){
        val gson=com.google.gson.Gson()
        val note=ReviewInnerNote("我还记着那场电影",200000)
        val row=com.google.gson.JsonObject().apply{
            addProperty("role","a");addProperty("source_id",9);addProperty("revision",2)
            addProperty("proposal",gson.toJson(ExperienceProposal(innerNote=note)))
        }
        val restored=BackupRemapper("a","b",emptyMap(),mapOf(9L to 31L)).json(row).asJsonObject
        assertEquals("b",restored["role"].asString);assertEquals(31L,restored["source_id"].asLong);assertEquals(2L,restored["revision"].asLong)
        assertEquals(note,gson.fromJson(restored["proposal"].asString,ExperienceProposal::class.java).innerNote)
        assertNull(gson.fromJson("""{"quote":"","memory":""}""",ExperienceProposal::class.java).innerNote)
    }
    @Test fun reviewModelFallsBackOnlyWhenUnset(){
        val old=backupPurposeSelections(JsonParser.parseString("""{"chat":"original"}""").asJsonObject)
        assertEquals("original",old[ModelPurpose.CHAT]);assertEquals(ModelPurpose.CHAT,reviewPurposeFor(old[ModelPurpose.REVIEW],null))
        assertEquals(ModelPurpose.CHAT,reviewPurposeFor("",null))
        assertEquals(ModelPurpose.MEMORY,reviewPurposeFor(null,"memory"))
        assertEquals(ModelPurpose.REVIEW,reviewPurposeFor("explicit","memory"))
    }
}
