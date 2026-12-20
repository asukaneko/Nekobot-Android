package app.lianxu.independent

import android.content.ContentValues
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.Assert.*

/** Synthetic databases only; verifies the same batch operations and current memories used by real commits. */
class MemoryPillDetailsAndroidTest {
    private val context get()=InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var name:String
    private lateinit var store:Store
    private val db get()=store.writableDatabase
    private val repo get()=ProcessingRepository(store)
    @Before fun prepare()=runBlocking {
        name="pill-details-${System.nanoTime()}.db";store=Store(context,name)
        store.add(listOf(Friend("a","甲","合成角色"),Friend("b","乙","合成角色")),false)
        db.insertOrThrow("messages",null,ContentValues().apply{put("friend_id","a");put("body","合成原话");put("mine",1);put("created",1)})
        Unit
    }
    @After fun close(){store.close();context.deleteDatabase(name)}
    private fun batch(id:String="batch",friend:String="a",state:String="COMMITTED"){
        db.insertOrThrow("memory_batches",null,ContentValues().apply{put("id",id);put("friend_id",friend);put("json","{}");put("state",state)})
    }
    private fun memory(id:String,text:String,version:Int=1,friend:String="a") {
        runBlocking{repo.tx{repo.saveMemory(it,StoredMemory(id,friend,MemoryCategory.STATE_FACT,text,version=version,about=MemoryAbout.USER))}}
    }
    private fun op(key:String,id:String,version:Int,kind:String="ADD",saved:Boolean=true,batch:String="batch"){
        db.insertOrThrow("memory_operations",null,ContentValues().apply{
            put("batch_id",batch);put("op_key",key);put("json",JSONObject().put("id",key).put("op",kind).toString());put("digest","synthetic-$key")
            put("result_id",id);put("result_version",version);put("saved",if(saved)1 else 0)
        })
    }
    private fun pill(id:String="batch",count:Int=ChatMemoryPills.savedCount(db,id),friend:String="a")=ChatMemoryPills.record(db,friend,id,count)
    private fun read(friend:String="a",id:String="batch")=MemoryPillDetailReader.read(db,friend,id)
    private fun items()=(read() as MemoryPillDetails.Available).items
    @Test fun readsOnlyActualAddsAndUpdatesUsingTheirRecordedWriteVersions(){
        batch();memory("new","新增时的内容");memory("old","修改前");memory("old","本批更新",2)
        op("add","new",1);op("update","old",2,"UPDATE");op("skip","unused",0,saved=false);op("life","old",2,"CANCEL")
        pill()
        assertEquals(listOf("新增时的内容","本批更新"),items().map{it.text})
        assertEquals(listOf(false,true),items().map{it.updated});assertEquals(2,ChatMemoryPills.savedCount(db,"batch"))
    }
    @Test fun laterEditsShowCurrentTextWithBatchWriteVersion()=runBlocking {
        batch();memory("m","批次原文");op("add","m",1);pill();repo.manualSave("a",MemoryEditTarget("m",1),"后来的内容",MemoryCategory.STATE_FACT,false,false,MemoryAbout.USER)
        assertEquals("后来的内容",items().single().text);assertEquals(1,items().single().version)
    }
    @Test fun missingCurrentRowIsUnavailable(){
        batch();memory("m","当时内容");op("add","m",1);pill();memory("m","最新内容",2)
        db.delete("memory_current","id=?",arrayOf("m"))
        assertEquals(MemoryPillDetails.Unavailable,read())
    }
    @Test fun mismatchedCurrentIdentityAndMismatchedPillCountsAreUnavailable(){
        batch();memory("m","内容");op("add","m",1);pill()
        val current=JSONObject(db.rawQuery("SELECT json FROM memory_current WHERE id='m'",null).use{it.moveToFirst();it.getString(0)}).put("character","b")
        db.update("memory_current",ContentValues().apply{put("json",current.toString())},"id=?",arrayOf("m"))
        assertEquals(MemoryPillDetails.Unavailable,read())
        current.put("character","a");db.update("memory_current",ContentValues().apply{put("json",current.toString())},"id=?",arrayOf("m"))
        db.update("chat_memory_pills",ContentValues().apply{put("saved_count",2)},"batch_id=?",arrayOf("batch"))
        assertEquals(MemoryPillDetails.Unavailable,read())
    }
    @Test fun bothBatchesReflectTheLatestCommittedText(){
        batch();memory("m","第一批原文");op("1","m",1);pill()
        batch("later");memory("m","后续批次原文",2);op("2","m",2,"UPDATE",batch="later");pill("later")
        assertEquals("后续批次原文",items().single().text)
        assertEquals("后续批次原文",(read(id="later") as MemoryPillDetails.Available).items.single().text)
    }
    @Test fun missingOrNonStringCurrentTextIsUnavailable(){
        batch();memory("m","原文");op("1","m",1);pill()
        val raw=db.rawQuery("SELECT json FROM memory_current WHERE id='m'",null).use{it.moveToFirst();JSONObject(it.getString(0))}
        listOf(JSONObject.NULL,42,"").forEach{invalid->
            db.update("memory_current",ContentValues().apply{put("json",raw.put("text",invalid).toString())},"id=?",arrayOf("m"))
            assertEquals(MemoryPillDetails.Unavailable,read())
        }
    }
}
