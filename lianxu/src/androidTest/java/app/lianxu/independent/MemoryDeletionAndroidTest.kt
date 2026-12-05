package app.lianxu.independent
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
class MemoryDeletionAndroidTest {
 @Test fun equalTextCandidateForAnotherMemorySurvives():Unit=runBlocking {
  val context=InstrumentationRegistry.getInstrumentation().targetContext
  val name="candidate-isolation-${System.nanoTime()}.db"
  try { Store(context,name).use { s ->
   s.addConfigured(Friend("r","合成","测试"),RolePrompts(characterDefinition="合成测试"))
   val repo=ProcessingRepository(s)
   val a=repo.manualSave("r",null,"周五复查",MemoryCategory.STATE_FACT,false,true,MemoryAbout.USER)
   val b=repo.manualSave("r",null,"下周复查",MemoryCategory.STATE_FACT,false,true,MemoryAbout.USER)
   repo.tx{db->repo.candidate(db,"r",b.id,b.copy(text=a.text),"待核对","keep");repo.candidate(db,"r",a.id,a,"待核对","drop")}
   repo.deleteMemory("r",a.id)
   assertEquals(listOf("keep"),repo.read{db->repo.candidates(db,"r").map{it.id}})
  } } finally {context.deleteDatabase(name)}
 }
 @Test fun deletionPersistsAndRejectsDuringSummary():Unit=runBlocking {
  Store(InstrumentationRegistry.getInstrumentation().targetContext,"deletion-${System.nanoTime()}.db").use { s ->
   s.addConfigured(Friend("r","合成角色","成年虚构"),RolePrompts(characterDefinition="成年合成测试角色"))
   val repo=ProcessingRepository(s)
   val m=repo.manualSave("r",null,"喜欢茶",MemoryCategory.STATE_FACT,true,false,MemoryAbout.USER)
   val ticket=s.memorySummary.begin("r",ChatAttemptLease(),10000){}!!
   assertEquals("MEMORY_SUMMARIZING",(runCatching{repo.deleteMemory("r",m.id)}.exceptionOrNull() as ProcessingRejected).code)
   s.memorySummary.finish(ticket)
   repo.tx{db->
    MemoryVectorStore.put(db,"r",m.id,"model","stamp",doubleArrayOf(1.0))
    db.execSQL("INSERT OR REPLACE INTO preferences(key,value) VALUES(?,?)",arrayOf(MemoryAssociations.key("r"),"[{\"source\":\"${m.id}\",\"target\":\"other\"}]"))
   }
   val original=ChatLedger(s).begin("r","聊天原话","synthetic")
   check(ChatLedger(s).finish(original.id,original.attempt,"原回复"))
   repo.deleteMemory("r",m.id)
   repo.read{db->
    assertEquals("[]",MemoryAssociations(repo).raw(db,"r"))
    assertTrue(MemoryVectorStore.fingerprints(db,"r","model").isEmpty())
    assertTrue(MemoryForgetting.core(repo,db,"r",repo.memories(db,"r"),emptyMap()).isEmpty())
    assertNull(repo.memory(db,"r",m.id))
   }
   // 删除之后又在新聊天里说了同一件事：允许作为新条目重新记下（新编号，墓碑不复活）。
   suspend fun retry(r:ProcessingRepository,role:String,deletedId:String){
    val ledger=ChatLedger(r.store);val turn=ledger.begin(role,"喜欢茶","synthetic");check(ledger.finish(turn.id,turn.attempt,"记住了"))
    val src=r.sources(role).last()
    val batches=MemoryBatchRepository(r);val work=batches.prepare(role,r.sources(role),"synthetic");batches.beginAttempt(work,"test")
    batches.apply(work,org.json.JSONObject().put("id","again").put("op","ADD").put("target","new:again").put("text",m.text).put("category","STATE_FACT").put("about","USER")
     .put("evidence",org.json.JSONArray().put(org.json.JSONObject().put("turn",src.source.turnId).put("version",src.source.version).put("side","user").put("quote",src.user.text))))
    assertTrue(batches.complete(work,setOf("again"),1,work.id))
    val again=r.memories(role).single();assertNotEquals(deletedId,again.id);assertEquals(m.text,again.text)
    r.read{db->assertNull(r.memory(db,role,deletedId))}
   }
   val context=InstrumentationRegistry.getInstrumentation().targetContext
   val source=BackupRepository(s,ModelVault(context,"delete-source-${System.nanoTime()}",s))
   retry(repo,"r",m.id)
   // Delete a committed batch result too. Its operation and pill survive both archive scopes.
   val result=repo.memories("r").single()
   repo.tx{db->
    val batch=ChatMemoryPills.read(db,"r").single().batchId
    db.execSQL("INSERT INTO memory_batch_reviews VALUES(?,?,?,?,?,?)",arrayOf<Any>(batch,result.id,result.version,"fixture","accept",1))
    repo.candidate(db,"r",result.id,result,"需确认","pending")
    db.execSQL("INSERT INTO candidate_injections VALUES(?,?,?)",arrayOf<Any>("pending",original.userMessageId,"r"))
   }
   val legacy=RoleArchiveRepository(s)
   val roleOnly=RoleArchive.validateRoot(legacy.export("r",false));val voice=BreezeVoiceAccount(context)
   voice.enable("r",true)
   try{legacy.commit(legacy.preview(roleOnly,"r"),true);assertTrue(voice.enabled("r"))}finally{voice.clearRole("r")}
   val retained=ChatMemoryPills.read(s.readableDatabase,"r").single()
   assertTrue((repo.memoryPillDetails("r",retained.batchId) as MemoryPillDetails.Available).items.isNotEmpty())
   assertEquals(1L,android.database.DatabaseUtils.queryNumEntries(s.readableDatabase,"memory_batch_reviews"))
   repo.deleteMemory("r",result.id)
   repo.read{db->
    for(table in listOf("memory_current","memory_batch_reviews","memory_candidates","candidate_injections"))
     assertEquals(table,0L,android.database.DatabaseUtils.queryNumEntries(db,table))
   }
   repo.tx{db->db.execSQL("UPDATE memory_operations SET json=? WHERE result_id LIKE 'deleted:%'",arrayOf("""{"op":"ADD","text":"已删的旧派生总结"}"""))}
   for(scope in listOf("r",null)){
    val export=source.export(scope)
    val operation=export.root["roles"].asJsonArray.single().asJsonObject["tables"].asJsonObject["memory_operations"].asJsonArray.single().asJsonObject
    assertTrue(operation["result_id"].asString.startsWith("deleted:"));assertEquals(setOf("op"),org.json.JSONObject(operation["json"].asString).keys().asSequence().toSet())
    operation.addProperty("json","""{"op":"ADD","text":"模拟旧包里的派生总结"}""")
    val bytes=java.io.ByteArrayOutputStream().also{BackupArchive.write(export.root,export.files,it)}.toByteArray()
    Store(context,"delete-restore-${System.nanoTime()}.db").use { target ->
     val backup=BackupRepository(target,ModelVault(context,"delete-target-${System.nanoTime()}",target))
     val role=backup.commit(backup.preview(BackupArchive.read(bytes.inputStream()),"ADD")).single()
     val restored=ProcessingRepository(target)
     restored.read{db->db.rawQuery("SELECT 1 FROM memory_current WHERE friend_id=?",arrayOf(role)).use{assertFalse(it.moveToFirst())}}
     assertEquals("""{"op":"ADD"}""",target.readableDatabase.rawQuery("SELECT json FROM memory_operations",null).use{it.moveToFirst();it.getString(0)})
     assertTrue(target.messages().any{it.friendId==role&&it.text=="聊天原话"})
     val pill=ChatMemoryPills.read(target.readableDatabase,role).single()
     assertTrue((restored.memoryPillDetails(role,pill.batchId) as MemoryPillDetails.Available).items.single().deleted)
    }
   }
  }
 }
}
