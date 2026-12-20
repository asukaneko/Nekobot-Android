package app.lianxu.independent

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import com.google.gson.Gson
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Fixed source/body versions; retries may append speech without changing successful tool identity. */
internal object ReplyAccountingQueue {
    const val PREFIX="reply-accounting:"
    const val BATCH_PREFIX="reply-review-batch:"
    const val READ_PREFIX="reply-review-reads:"
    fun key(turn:String)=PREFIX+turn
    fun batchKey(role:String)=BATCH_PREFIX+role
    fun readsKey(turn:String)=READ_PREFIX+turn
    private val gson=Gson()
    internal data class Marker(val revision:Long,val attempt:Int,val state:String,val reviewedHash:String?=null){
        fun finished(reviewedAttempt:Int,hash:String)=copy(state=if(attempt==reviewedAttempt)"done"else state,reviewedHash=hash)
    }
    private fun marker(db:SQLiteDatabase,turn:String):Marker?=db.rawQuery("SELECT value FROM preferences WHERE key=?",arrayOf(key(turn))).use{if(it.moveToFirst())gson.fromJson(it.getString(0),Marker::class.java)else null}
    private fun put(db:SQLiteDatabase,key:String,value:Any){db.insertWithOnConflict("preferences",null,ContentValues().apply{put("key",key);put("value",gson.toJson(value))},SQLiteDatabase.CONFLICT_REPLACE)}
    fun reads(db:SQLiteDatabase,turn:String):List<SourceRef> = db.rawQuery("SELECT value FROM preferences WHERE key=?",arrayOf(readsKey(turn))).use{if(it.moveToFirst())gson.fromJson(it.getString(0),Array<SourceRef>::class.java).toList()else emptyList()}
    fun rememberReads(db:SQLiteDatabase,turn:String,refs:List<SourceRef>){put(db,readsKey(turn),(reads(db,turn)+refs).distinct())}
    fun enqueue(db:SQLiteDatabase,turn:String){
        val (revision,attempt)=db.rawQuery("SELECT source_revision,attempt FROM chat_turns WHERE id=?",arrayOf(turn)).use{check(it.moveToFirst());it.getLong(0) to it.getInt(1)}
        val old=marker(db,turn)
        if(old?.revision==revision&&old.attempt==attempt)return
        put(db,key(turn),Marker(revision,attempt,"pending",old?.takeIf{it.revision==revision}?.reviewedHash))
    }
    data class Item(val turn:ChatTurn,val source:SourceRef,val input:String,val spoken:String,val at:Long,val state:String,val readSources:List<SourceRef> = emptyList())
    data class Member(val task_id:String,val revision:Long,val attempt:Int,val state:String,val inputHash:String,val spokenLength:Int,val spokenHash:String,val readSources:List<SourceRef>)
    data class Batch(val id:String,val members:List<Member>,val remaining:List<Member> = emptyList(),val manual:Boolean=false,val segmentId:String?=null,val usedSlots:Set<Int>?=null){
        val segment get()=segmentId?:id
        /** Only a failed capacity check may split. Every frozen member remains in original order. */
        fun smaller():Batch?=if(members.size<2)null else copy(members=members.take(members.size/2),remaining=members.drop(members.size/2)+remaining)
    }
    private fun signature(item:Item)=stableDigest(item.input+"\u0000"+item.spoken)
    private fun rows(db:SQLiteDatabase,role:String,pendingOnly:Boolean,tasks:List<String> = emptyList()):List<Item> = db.rawQuery("SELECT t.id,t.user_message_id,t.assistant_message_id,t.state,t.attempt,t.config_id,t.source_revision,u.body,u.created,a.body,p.value FROM chat_turns t JOIN preferences p ON p.key=?||t.id JOIN messages u ON u.id=t.user_message_id LEFT JOIN messages a ON a.id=t.assistant_message_id WHERE t.friend_id=? "+(if(tasks.isNotEmpty())"AND t.id IN ("+tasks.joinToString(","){"?"}+") " else if(pendingOnly)"""AND p.value LIKE '%"state":"pending"%' """ else "")+"ORDER BY t.user_message_id",(listOf(PREFIX,role)+tasks).toTypedArray()).use{c->buildList{
        while(c.moveToNext()){
            val m=gson.fromJson(c.getString(10),Marker::class.java)
            val t=ChatTurn(c.getString(0),role,c.getLong(1),if(c.isNull(2))null else c.getLong(2),TurnState.valueOf(c.getString(3)),c.getInt(4),c.getString(5),null)
            add(Item(t,SourceRef(role,t.userMessageId,m.revision),c.getString(7),if(c.isNull(9))""else c.getString(9),c.getLong(8),if(m.revision!=c.getLong(6))"stale"else c.getString(3),reads(db,t.id)))
        }
    }}
    fun pending(db:SQLiteDatabase,role:String)=rows(db,role,true)
    fun ready(item:Item)=item.state in setOf("COMPLETED","SUPERSEDED","FAILED","CANCELLED","INTERRUPTED","stale")
    /** Review alone may use a saved failed prefix; memory-summary eligibility stays unchanged. */
    fun valid(db:SQLiteDatabase,item:Item):Boolean = item.state!="stale" && (item.turn.assistantMessageId?.let{CompanionRepository.aiAllowed(db,item.source.characterId,it)}!=false) &&CompanionRepository.aiAllowed(db,item.source.characterId,item.source.turnId)&&db.rawQuery("SELECT 1 FROM chat_turns t JOIN messages u ON u.id=t.user_message_id LEFT JOIN messages a ON a.id=t.assistant_message_id LEFT JOIN message_state us ON us.message_id=t.user_message_id LEFT JOIN message_state ats ON ats.message_id=t.assistant_message_id WHERE t.id=? AND t.friend_id=? AND t.source_revision=? AND u.body=? AND COALESCE(us.deleted,0)=0 AND COALESCE(ats.deleted,0)=0 AND substr(COALESCE(a.body,''),1,?)=?",arrayOf(item.turn.id,item.source.characterId,item.source.version.toString(),item.input,item.spoken.codePointCount(0,item.spoken.length).toString(),item.spoken)).use{it.moveToFirst()}
    fun batch(db:SQLiteDatabase,role:String):Batch?=db.rawQuery("SELECT value FROM preferences WHERE key=?",arrayOf(batchKey(role))).use{if(it.moveToFirst())gson.fromJson(it.getString(0),Batch::class.java).let{b->b.copy(remaining=b.remaining.orEmpty())}else null}
    /** Only the already-shown prefix captured at claim time belongs to this batch. */
    fun frozen(db:SQLiteDatabase,role:String,batch:Batch):List<Item> {
        val current=batch.members.map{it.task_id}.chunked(400).flatMap{rows(db,role,false,it)}.associateBy{it.turn.id}
        return batch.members.mapNotNull{m->current[m.task_id]?.let{freeze(it,m)}}
    }
    internal fun freeze(row:Item,m:Member):Item {
        val prefix=row.spoken.take(m.spokenLength)
        val unchanged=row.source.version==m.revision&&stableDigest(row.input)==m.inputHash&&stableDigest(prefix)==m.spokenHash&&row.state!="stale"
        return row.copy(turn=row.turn.copy(attempt=m.attempt,state=TurnState.valueOf(m.state),configId=""),source=row.source.copy(version=m.revision),spoken=prefix,state=if(unchanged)m.state else "stale",readSources=m.readSources)
    }
    const val LOCAL_PREFIX="reply-review-local:"
    fun lastReviewedAt(db:SQLiteDatabase,role:String):Long?=db.rawQuery("SELECT value FROM preferences WHERE key=?",arrayOf(LOCAL_PREFIX+role)).use{
        if(it.moveToFirst())it.getLong(0) else null
    }
    private fun eligibleRows(db:SQLiteDatabase,role:String,settle:Boolean)=pending(db,role).takeWhile(::ready).filter{item->
        val needs=valid(db,item)&&marker(db,item.turn.id)?.reviewedHash!=signature(item)
        if(settle && !needs)done(db,item)
        needs
    }
    private fun freezeNew(db:SQLiteDatabase,role:String,manual:Boolean,rows:List<Item>):Batch? {
        if(rows.none{it.spoken.isNotBlank()})return null
        val members=rows.map{Member(it.turn.id,it.source.version,it.turn.attempt,it.state,stableDigest(it.input),it.spoken.length,stableDigest(it.spoken),it.readSources)}
        return Batch(UUID.randomUUID().toString(),members,manual=manual).also{put(db,batchKey(role),it)}
    }
    fun claimManual(db:SQLiteDatabase,role:String)=batch(db,role)?:freezeNew(db,role,true,eligibleRows(db,role,true))

    const val SUBSTANTIAL_ROUNDS=3
    const val SUBSTANTIAL_INPUT_CHARS=40
    const val FRAGMENT_FALLBACK_MILLIS=4L*3_600_000L
    sealed interface Idle {
        data object Ready:Idle
        data object ManualOnly:Idle
        data object Active:Idle
        data object Empty:Idle
        data class Waiting(val remainingMs:Long,val shortFragment:Boolean):Idle
    }
    fun timing(rows:List<Item>,active:Boolean,last:Long,idleMinutes:Int,now:Long):Idle {
        if(idleMinutes<=0)return Idle.ManualOnly
        if(active)return Idle.Active
        val spoken=rows.count{it.spoken.isNotBlank()}
        if(spoken==0)return Idle.Empty
        val substantial=spoken>=SUBSTANTIAL_ROUNDS || rows.sumOf{it.input.trim().let{s->s.codePointCount(0,s.length).toLong()}}>=SUBSTANTIAL_INPUT_CHARS
        val idle=idleMinutes*60000L
        val wait=last+(if(substantial)idle else maxOf(idle,FRAGMENT_FALLBACK_MILLIS))-now
        return if(wait>0)Idle.Waiting(wait,!substantial) else Idle.Ready
    }
    private fun idleGate(db:SQLiteDatabase,role:String,idleMinutes:Int):Idle? {
        if(idleMinutes<=0)return Idle.ManualOnly
        val active=db.rawQuery("SELECT 1 FROM chat_turns WHERE friend_id=? AND state='PENDING' LIMIT 1",arrayOf(role)).use{it.moveToFirst()}
        return if(active)Idle.Active else null
    }
    private fun idleWait(db:SQLiteDatabase,role:String,rows:List<Item>,idleMinutes:Int,now:Long):Idle {
        if(rows.none{it.spoken.isNotBlank()})return Idle.Empty
        val last=db.rawQuery("SELECT MAX(MAX(u.created,COALESCE(a.created,0))) FROM chat_turns t JOIN messages u ON u.id=t.user_message_id LEFT JOIN messages a ON a.id=t.assistant_message_id WHERE t.friend_id=?",arrayOf(role)).use{it.moveToFirst();it.getLong(0)}
        return timing(rows,false,last,idleMinutes,now)
    }
    data class Activity(val pendingRounds:Int,val state:Idle)
    fun activity(db:SQLiteDatabase,role:String,idleMinutes:Int,now:Long,settle:Boolean=false):Activity {
        val frozen=batch(db,role)!=null
        val rows=eligibleRows(db,role,settle && !frozen)
        val state=if(frozen)Idle.Ready else idleGate(db,role,idleMinutes)?:idleWait(db,role,rows,idleMinutes,now)
        return Activity(rows.count{it.spoken.isNotBlank()},state)
    }
    data class Claim(val batch:Batch?,val state:Idle)
    fun claimIdle(db:SQLiteDatabase,role:String,idleMinutes:Int,now:Long):Claim {
        batch(db,role)?.let{return Claim(it,Idle.Ready)}
        idleGate(db,role,idleMinutes)?.let{return Claim(null,it)}
        val rows=eligibleRows(db,role,true)
        val state=idleWait(db,role,rows,idleMinutes,now)
        return Claim(if(state==Idle.Ready)freezeNew(db,role,false,rows) else null,state)
    }
    fun done(db:SQLiteDatabase,item:Item){
        val m=marker(db,item.turn.id)?:return
        if(m.revision!=item.source.version)return
        // A retry may already be pending. Remember the reviewed prefix without completing that retry.
        put(db,key(item.turn.id),m.finished(item.turn.attempt,signature(item)))
    }
    fun splitForCapacity(db:SQLiteDatabase,role:String,expected:Batch):Boolean {
        if(batch(db,role)!=expected)return false
        val next=expected.smaller()?:return false
        put(db,batchKey(role),next);return true
    }
    fun finish(db:SQLiteDatabase,role:String,expected:Batch,completedAt:Long?,used:Set<Int> = emptySet()){
        check(batch(db,role)==expected)
        if(completedAt!=null)put(db,LOCAL_PREFIX+role,completedAt)
        if(expected.remaining.isEmpty())db.delete("preferences","key=?",arrayOf(batchKey(role)))
        else put(db,batchKey(role),expected.copy(id=UUID.randomUUID().toString(),segmentId=expected.segment,usedSlots=expected.usedSlots.orEmpty()+used,members=expected.remaining,remaining=emptyList()))
    }
    fun roles(db:SQLiteDatabase)=db.rawQuery("""
        SELECT t.friend_id FROM chat_turns t JOIN preferences p ON p.key=?||t.id WHERE p.value LIKE '%"state":"pending"%'
        UNION SELECT substr(key,length(?)+1) FROM preferences WHERE key GLOB ?
    """,arrayOf(PREFIX,BATCH_PREFIX,BATCH_PREFIX+"*")).use{c->buildList{while(c.moveToNext())add(c.getString(0))}}
}

internal object ReviewBatchTrigger {
    /** A stopped prefix counts as an answer; user-only turns travel with it but do not fill the threshold. */
    fun prefix(spoken:List<Boolean>,rounds:Int):Int? {require(rounds>0);var count=0;spoken.forEachIndexed{i,hasReply->if(hasReply&&++count==rounds)return i+1};return null}
}

/** Independent from the reply lock: a slow review never holds up another answer. */
internal object AccountingDrain {
    private val locks=ConcurrentHashMap<String,Mutex>()
    suspend fun run(role:String,next:suspend()->String?,record:suspend(String)->Boolean):Boolean=locks.getOrPut(role){Mutex()}.withLock{
        while(true){val id=next()?:return@withLock true;if(!record(id))return@withLock false}
        @Suppress("UNREACHABLE_CODE") true
    }
}
