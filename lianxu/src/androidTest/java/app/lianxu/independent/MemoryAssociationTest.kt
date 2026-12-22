package app.lianxu.independent

import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*

/** All databases, turns and credentials are synthetic and distinct from the app's main store. */
class MemoryAssociationTest {
    private val c get()=InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var store:Store;private lateinit var repo:ProcessingRepository;private lateinit var name:String
    private lateinit var old:StoredMemory;private lateinit var source:SourceDialogue
    @Before fun setup()=runBlocking{
        name="associations-${System.nanoTime()}.db";store=Store(c,name);repo=ProcessingRepository(store)
        store.add(listOf(Friend("a","Synthetic A","Synthetic"),Friend("b","Synthetic B","Synthetic")),false)
        old=repo.manualSave("a",null,"garden walk",MemoryCategory.EXPERIENCE_MEMORY,false,true,MemoryAbout.BOTH)
        val ledger=ChatLedger(store);val t=ledger.begin("a","The garden walk changed because it rained.","mock");ledger.finish(t.id,t.attempt,"We will rearrange it.")
        source=repo.sources("a").single()
    }
    @After fun close(){store.close();c.deleteDatabase(name)}
    private fun op()=JSONObject().put("id","one").put("op","ADD").put("target","new:one").put("category","STATE_FACT").put("about","BOTH")
        .put("text","Rain changed plans").put("tags",JSONArray()).put("evidence",JSONArray().put(JSONObject().put("turn",source.source.turnId).put("version",source.source.version).put("side","user").put("quote",source.user.text)))
    private fun link(target:StoredMemory=old)=JSONObject().put("target",target.id).put("version",target.version).put("kind","explicit_cause")
        .put("reason","garden walk was rearranged because of rain").put("quote",source.user.text).put("target_quote",target.text)
    private suspend fun work():Pair<MemoryBatchRepository,MemoryWork>{val b=MemoryBatchRepository(repo);val w=b.prepare("a",listOf(source),"mock",associationIds=setOf(old.id));b.beginAttempt(w,"test");return b to w}
    private suspend fun graph()=repo.read{MemoryAssociations(repo).read(it,"a")}
    @Test fun batchChecksTheDateInsideItsExactOriginalQuote():Unit=runBlocking {
        val changes=SourceChanges(repo)
        changes.confirm(changes.preview("a",source.user.id,"user","1月2日放假，11月2日做检查",false))
        source=repo.sources("a").single()
        val (b,w)=work()
        val clipped=op().put("date_expression","1月2日")
        clipped.getJSONArray("evidence").getJSONObject(0).put("quote","1月2日做检查")
        assertEquals("DATE_EVIDENCE",(runCatching{b.apply(w,clipped)}.exceptionOrNull() as ProcessingRejected).code)
        clipped.getJSONArray("evidence").getJSONObject(0).put("quote","1月2日放假")
        assertTrue(b.apply(w,clipped).isNotEmpty())
    }
    @Test fun mergedQuotesDoNotEnlargeClippedDateEvidence():Unit=runBlocking {
        val changes=SourceChanges(repo)
        changes.confirm(changes.preview("a",source.user.id,"user","1月2日放假，11月2日做检查",false))
        source=repo.sources("a").single()
        val (b,w)=work()
        val clipped=op().put("date_expression","1月2日")
        clipped.put("evidence",JSONArray().apply{
            put(JSONObject().put("turn",source.source.turnId).put("version",source.source.version).put("side","user").put("quote","1月2日做检查"))
            put(JSONObject().put("turn",source.source.turnId).put("version",source.source.version).put("side","user").put("quote","放假"))
        })
        assertEquals("DATE_EVIDENCE",(runCatching{b.apply(w,clipped)}.exceptionOrNull() as ProcessingRejected).code)
    }
    @Test fun clippedTimeOfDayExpressionInsideLongerTimeWordIsRejected():Unit=runBlocking {
        val changes=SourceChanges(repo)
        changes.confirm(changes.preview("a",source.user.id,"user","大前天白天",false))
        source=repo.sources("a").single()
        val (b,w)=work()
        val clipped=op().put("date_expression","前天白天")
        clipped.getJSONArray("evidence").getJSONObject(0).put("quote","前天白天")
        assertEquals("DATE_EVIDENCE",(runCatching{b.apply(w,clipped)}.exceptionOrNull() as ProcessingRejected).code)
    }
    @Test fun oversizedGraphIsReadWithoutLosingUtf8AndMalformedGraphCannotBeReplaced()=runBlocking{
        val associations=MemoryAssociations(repo)
        val edge=JSONObject().put("character","a").put("source","s").put("target","t").put("source_version",1).put("target_version",1)
            .put("kind","same_event").put("reason","海🌊".repeat(230)).put("quote","原话").put("target_quote","旧原话").put("batch","batch")
        val large=JSONArray().apply{repeat(1600){put(edge)}}.toString()
        assertTrue(large.toByteArray().size>2*1024*1024);store.setPreference(MemoryAssociations.key("a"),large)
        assertEquals(large,repo.read{associations.raw(it,"a")});assertEquals(1600,graph().size)
        val (b,w)=work();b.apply(w,op().put("links",JSONArray().put(link())))
        store.setPreference(MemoryAssociations.key("a"),"[broken")
        assertTrue(repo.read{associations.verified(it,"a",listOf(old))}.isEmpty())
        b.complete(w,setOf("one"),1,w.id)
        assertEquals("[broken",repo.read{associations.raw(it,"a")})
    }
}
