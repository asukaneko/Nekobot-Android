package app.lianxu.independent

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.Process
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue

/** Writes the durable checkpoint in a different process of the instrumentation APK. */
class ColdStartFixtureProvider : ContentProvider() {
    private val lifetime = Binder()
    override fun onCreate() = true

    override fun call(method:String, arg:String?, extras:Bundle?):Bundle = runBlocking {
        val name = requireNotNull(arg)
        Store(requireNotNull(context),name).use { store ->
            val result = Bundle()
            when (method) {
                "wait" -> {
                    store.setPreference(ReplyDelay.KEY,"30")
                    val ledger = ChatLedger(store)
                    val started = ledger.begin("seed-an","已经放行","fixture",waiting=true)
                    check(ledger.claimWait(started) != null)
                    val queued = ledger.begin("seed-lin","尚未回复","fixture",waiting=true)
                    result.putString("queued",queued.id)
                    result.putString("started",started.id)
                }
                "receipt", "sticker-receipt" -> seedReceipt(store,name,method=="sticker-receipt")
                else -> error("Unknown cold start fixture")
            }
            result.putInt("pid",Process.myPid())
            result.putBinder("lifetime",lifetime)
            result
        }
    }

    private suspend fun seedReceipt(store:Store,name:String,withSticker:Boolean) {
        val config = ModelConfig("local-proof","本地验证","custom","https://example.invalid/v1","local-only")
        store.add(listOf(Friend("a","甲","本地验证")),false)
        val vault=ModelVault(requireNotNull(context),name,store)
        vault.save(config,"synthetic-local-placeholder")
        vault.setPurpose(ModelPurpose.CHAT,config.id)
        val companion=CompanionRepository(store)
        companion.checkContinuity(CompanionRuntime.owner);companion.beginInput("a")
        val l=ChatLedger(store);val t=l.begin("a","本地验证问题",config.id)
        val repo=ProcessingRepository(store)
        val r=ReceivedChatReply(listOf("第一段","第二段"),"",l.context(t.id).stamp,repo.referenceStamp(store.readableDatabase,"a"),
            stableDigest(config.toString()),companion.snapshot("a"),ReceivedImageEffects(false,"",emptyMap(),emptyList(),emptyList(),null),
            ReceivedMemoryEffects(emptyMap(),0,stableDigest(com.google.gson.Gson().toJson(repo.memoryRules(store.readableDatabase)))),false)
        val receipt=if(withSticker) {
            Stickers.add(store,StickerFixtures.gif.inputStream())
            val entry=Stickers.list(store.readableDatabase).single()
            Stickers.update(store.writableDatabase,entry,"挥手")
            val parts=listOf(ReplyPart("第一段",false),ReplyPart("",false,true),ReplyPart("第二段",false))
            assertTrue(l.recordSpoken(t.id,t.attempt,"第一段",AppMutationGate.epoch()))
            r.copy(replyLayout=OrderedChatReply.encode(parts),sticker=StickerSnapshot(entry.hash,"挥手","manual"))
        }else r
        assertTrue(l.saveReceived(t,receipt,ChatAttemptLease()){true})
        if(withSticker) Stickers.remove(store,Stickers.list(store.readableDatabase).map { it.id }.toSet())
        store.savePreference("proof-pid",android.os.Process.myPid().toString())
    }

    override fun query(uri:Uri,projection:Array<out String>?,selection:String?,selectionArgs:Array<out String>?,sortOrder:String?):Cursor? = null
    override fun getType(uri:Uri):String? = null
    override fun insert(uri:Uri,values:ContentValues?):Uri? = null
    override fun delete(uri:Uri,selection:String?,selectionArgs:Array<out String>?) = 0
    override fun update(uri:Uri,values:ContentValues?,selection:String?,selectionArgs:Array<out String>?) = 0
}

internal fun seedAndStopFixture(context:Context, method:String, database:String):Bundle {
    val uri = Uri.parse("content://${context.packageName}.coldfixture")
    val result = requireNotNull(context.contentResolver.call(uri,method,database,null))
    val pid = result.getInt("pid")
    check(pid > 0 && pid != Process.myPid())
    val stopped = CountDownLatch(1)
    requireNotNull(result.getBinder("lifetime")).linkToDeath({ stopped.countDown() },0)
    Process.killProcess(pid)
    check(stopped.await(10,TimeUnit.SECONDS)) { "Test fixture process did not stop" }
    return result
}
