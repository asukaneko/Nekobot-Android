package app.lianxu.independent

import android.os.Debug
import android.os.SystemClock
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import kotlin.concurrent.thread
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicBoolean

/** Paired workloads, same history and same emulator. No external model calls. */
class StickerScaleTest {
    @Test fun realSqliteLibraryOffersAll512OriginalsInLibraryOrder():Unit=runBlocking {
        val app=InstrumentationRegistry.getInstrumentation().targetContext
        val store=Store(app,"offer-scale-"+System.nanoTime())
        try {
            store.add(listOf(Friend("scale","合成角色","样例")),false)
            val db=store.writableDatabase
            repeat(512) { index ->
                val bitmap=android.graphics.Bitmap.createBitmap(2,2,android.graphics.Bitmap.Config.ARGB_8888)
                bitmap.eraseColor(0xff000000.toInt()+index)
                val bytes=java.io.ByteArrayOutputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it);it.toByteArray() }
                bitmap.recycle()
                val hash=ImageSource(bytes).hash()
                Stickers.add(store,bytes.inputStream())
                db.execSQL("UPDATE sticker_library SET label=?,origin='manual' WHERE hash=?",arrayOf(if(index==511)"企鹅抱抱" else "编号$index",hash))
            }
            val expected=Stickers.list(db)
            val times=List(7) {
                val start=SystemClock.elapsedRealtimeNanos()
                val offer=requireNotNull(StickerCandidates.load(store))
                val elapsed=SystemClock.elapsedRealtimeNanos()-start
                assertEquals((1..512).map{"S$it"},offer.entries.keys.toList())
                assertEquals(expected,offer.entries.values.toList())
                elapsed/1_000_000.0
            }.sorted()
            Log.i("StickerScale","offer_library=512 samples=7 median_ms="+times[3]+" max_ms="+times.last())
            assertTrue(Stickers.file(store,expected[1].hash).delete())
            db.execSQL("UPDATE sticker_library SET label=' ' WHERE id=?",arrayOf(expected[2].id))
            val filtered=requireNotNull(StickerCandidates.load(store))
            assertEquals(expected.filterIndexed{i,_->i!=1 && i!=2},filtered.entries.values.toList())
            assertEquals(expected[3],filtered.entries.getValue("S2"))
        }finally{Stickers.directory(store).deleteRecursively();store.close();app.deleteDatabase(store.databaseName)}
    }

    @Test fun tenThousandRoundsWithAndWithoutStickerSnapshots():Unit=runBlocking{
        val app=InstrumentationRegistry.getInstrumentation().targetContext
        val name="scale-stickers-"+System.nanoTime()+".db"
        val store=Store(app,name);val target=Store(app,"restored-"+name)
        val repo=BackupRepository(store,ModelVault(app,name,store))
        val importer=BackupRepository(target,ModelVault(app,"restored-"+name,target))
        val zip=File.createTempFile("sticker-scale-",".zip",app.cacheDir)
        try{
            store.add(listOf(Friend("scale","合成角色","万轮资料")),false)
            val db=store.writableDatabase
            Stickers.transaction(db){
                db.execSQL("CREATE TEMP TABLE scale_numbers(n INTEGER PRIMARY KEY)")
                db.execSQL("WITH RECURSIVE nums(n) AS(SELECT 1 UNION ALL SELECT n+1 FROM nums WHERE n<10000) INSERT INTO scale_numbers SELECT n FROM nums")
                db.execSQL("INSERT INTO messages(id,friend_id,body,mine,created) SELECT n*2,'scale','合成提问',1,n*2 FROM scale_numbers UNION ALL SELECT n*2+1,'scale','合成回复',0,n*2+1 FROM scale_numbers")
                db.execSQL("INSERT INTO chat_turns(id,friend_id,user_message_id,assistant_message_id,state,attempt,config_id,owner_session) SELECT 'turn-'||n,'scale',2*n,2*n+1,'COMPLETED',1,'mock','' FROM scale_numbers")
                db.execSQL("INSERT INTO memory_retired(friend_id,source_user_id,source_version,batch_id) SELECT 'scale',2*n,1,'retired' FROM scale_numbers WHERE n<=9960")
            }
            val ledger=ChatLedger(store)
            for(count in listOf(0,1,100)){
                if(count>0){
                    val hashes=ArrayList<String>()
                    repeat(count){i->
                        val bytes=StickerFixtures.png("🐱","表情"+i,0xffecdac8.toInt())
                        Stickers.add(store,bytes.inputStream());hashes+=ImageSource(bytes).hash()
                    }
                    Stickers.transaction(db){
                        db.delete("message_stickers",null,null)
                        hashes.forEachIndexed{i,h->
                            db.execSQL("INSERT INTO message_stickers SELECT n*2,0,'scale',1,?,'合成表情','manual',0 FROM scale_numbers WHERE n%5=0 AND (n/5)%?=?",arrayOf<Any>(h,count,i))
                        }
                    }
                }
                val times=List(5){
                    val start=SystemClock.elapsedRealtime()
                    val context=ledger.context("turn-10000")
                    assertTrue(context.recent.size<=80)
                    SystemClock.elapsedRealtime()-start
                }.sorted()
                System.gc()
                val running=AtomicBoolean(true);val peak=AtomicLong(0);val runtime=Runtime.getRuntime()
                val base=runtime.totalMemory()-runtime.freeMemory()
                val sampler=thread(isDaemon=true){while(running.get()){
                    peak.accumulateAndGet(runtime.totalMemory()-runtime.freeMemory(),::maxOf);Thread.sleep(20)
                }}
                try {
                    val start=SystemClock.elapsedRealtime()
                    repo.export("scale").use{e->assertEquals(count,e.files.size);zip.outputStream().use{BackupArchive.write(e.root,e.files,it)}}
                    val written=SystemClock.elapsedRealtime()
                    BackupArchive.read(zip.inputStream(),app.cacheDir).use{pack->
                        val plan=importer.preview(pack,"ADD")
                        val previewed=SystemClock.elapsedRealtime()
                        val id=importer.commit(plan).single()
                        val finished=SystemClock.elapsedRealtime()
                        val total=target.readableDatabase.rawQuery("SELECT count(*) FROM messages WHERE friend_id=?",arrayOf(id)).use{it.moveToFirst();it.getInt(0)}
                        assertEquals(20000,total)
                        Log.i("StickerScale","rounds=10000 snapshots="+(if(count==0)0 else 2000)+" assets=$count context_median_ms="+times[2]+" export_ms="+(written-start)+" preview_ms="+(previewed-written)+" restore_ms="+(finished-previewed)+" zip_bytes="+zip.length()+" java_peak_delta_bytes="+(peak.get()-base))
                    }
                } finally {running.set(false);sampler.join()}
            }
        }finally{zip.delete();for(s in listOf(store,target)){Stickers.directory(s).deleteRecursively();s.close();app.deleteDatabase(s.databaseName)}}
    }
}
