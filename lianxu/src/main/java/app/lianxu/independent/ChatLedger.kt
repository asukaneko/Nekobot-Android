package app.lianxu.independent

import android.content.ContentValues
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.UUID
import java.security.MessageDigest

enum class TurnState { PENDING,COMPLETED,FAILED,CANCELLED,INTERRUPTED,SUPERSEDED }
internal fun ChatTurn.canRetryUnanswered() = assistantMessageId==null &&
    state in setOf(TurnState.FAILED,TurnState.CANCELLED,TurnState.INTERRUPTED,TurnState.SUPERSEDED)

internal enum class MessageResend { RETRY, SEND_TEXT }
internal fun Message.resendAction(latest:ChatTurn?):MessageResend? {
    if(!mine || deleted)return null
    if(latest?.userMessageId==id && latest.friendId==friendId){
        if(latest.state==TurnState.PENDING)return null
        if(latest.canRetryUnanswered())return MessageResend.RETRY
    }
    return MessageResend.SEND_TEXT.takeIf{text.isNotBlank()}
}

data class ChatTurn(val id:String,val friendId:String,val userMessageId:Long,val assistantMessageId:Long?,val state:TurnState,val attempt:Int,val configId:String,val failure:ChatFailure?,val toolActivities:List<ChatToolActivity> = emptyList(),val failureDetail:String="",val replyLayout:String?=null,val failureMeta:ChatFailureMeta?=null,val replyQuote:ChatReplyQuote?=null,val partialReasoning:String="")

/** Local exactly-once persistence, not a promise of remote provider billing idempotency. */
class ChatLedger(private val store:Store,private val session:String=processSession) {
    companion object {
        internal const val RETIRED_CUTOFF = """
            WITH retired AS (
                SELECT source_user_id, source_version FROM memory_retired WHERE friend_id=?1
            ), cutoff AS (
                SELECT MAX(MAX(t.user_message_id, COALESCE(t.assistant_message_id, t.user_message_id))) AS last_id
                FROM retired r JOIN chat_turns t ON t.friend_id=?1
                    AND t.user_message_id=r.source_user_id AND t.source_revision=r.source_version
            )
        """
        internal const val RECENT_PROACTIVE = RETIRED_CUTOFF + """
            SELECT m.id,m.friend_id,m.body,m.mine,m.created,o.source_id,o.revision,o.kind
            FROM messages m JOIN companion_receipts r ON r.message_id=m.id
            JOIN companion_opportunities o ON o.id=r.opportunity_id
            WHERE m.friend_id=?1 AND m.id>COALESCE((SELECT last_id FROM cutoff),0)
              AND NOT EXISTS(SELECT 1 FROM retired WHERE source_user_id=o.source_id AND source_version=o.revision)
              AND NOT EXISTS(SELECT 1 FROM message_state s WHERE s.message_id=m.id AND s.deleted=1)
            ORDER BY m.id
        """
        private val processSession=UUID.randomUUID().toString()
        /** The provider's own words for a failed turn (keys already masked). Local only: never backed up or archived. */
        const val ERROR_PREFIX="chat-error:"
        /** Structured failure stage/model metadata kept separate from raw HTTP provider bodies. Local only. */
        const val ERROR_META_PREFIX="chat-error:meta:"
        const val PARTIAL_REASONING_PREFIX="chat-partial-reasoning:"
        fun errorKey(turn:String)=ERROR_PREFIX+turn
        fun errorMetaKey(turn:String)=ERROR_META_PREFIX+turn
        // Older migrations used the literal UTC even when the original timezone was unknown.
        fun capturedZone(zone:java.time.ZoneId)=if(zone.id=="UTC")"Etc/UTC" else zone.id
        fun createSchema(db:SQLiteDatabase){
            db.execSQL("CREATE TABLE chat_turns(id TEXT PRIMARY KEY,friend_id TEXT NOT NULL REFERENCES friends(id),user_message_id INTEGER NOT NULL UNIQUE REFERENCES messages(id),assistant_message_id INTEGER UNIQUE REFERENCES messages(id),state TEXT NOT NULL,attempt INTEGER NOT NULL,config_id TEXT NOT NULL,error_code TEXT,owner_session TEXT NOT NULL)")
            db.execSQL("CREATE UNIQUE INDEX one_pending_chat_per_friend ON chat_turns(friend_id) WHERE state='PENDING'")
        }
    }
    private fun read(c:Cursor)=ChatTurn(c.getString(0),c.getString(1),c.getLong(2),if(c.isNull(3))null else c.getLong(3),TurnState.valueOf(c.getString(4)),c.getInt(5),c.getString(6),if(c.isNull(7))null else ChatFailure.valueOf(c.getString(7)))
    private fun turn(db:SQLiteDatabase,id:String)=db.rawQuery("SELECT id,friend_id,user_message_id,assistant_message_id,state,attempt,config_id,error_code FROM chat_turns WHERE id=?",arrayOf(id)).use{if(it.moveToFirst())read(it) else null}
    private fun <T> atomic(block:(SQLiteDatabase)->T):T = AppMutationGate.read {val db=store.writableDatabase;db.beginTransaction();try{val value=block(db);db.setTransactionSuccessful();value}finally{db.endTransaction()}}
    // A reload can land inside the turn's own write transaction. Retry a transient lock instead of
    // failing the chat page (and, through changed(), the turn that is still writing).
    suspend fun all():List<ChatTurn> = withContext(Dispatchers.IO){
        var locked:android.database.sqlite.SQLiteDatabaseLockedException?=null
        repeat(4){attempt->
            try{return@withContext queryAll()}
            catch(e:android.database.sqlite.SQLiteDatabaseLockedException){locked=e;Thread.sleep(20L*(attempt+1))}
        }
        throw locked!!
    }
    private fun deleteError(db:SQLiteDatabase,id:String){
        db.delete("preferences","key IN (?,?)",arrayOf(errorKey(id),errorMetaKey(id)))
    }
    private fun queryAll():List<ChatTurn> {
        val details=mutableMapOf<String,String>()
        val metas=mutableMapOf<String,ChatFailureMeta>()
        store.readableDatabase.rawQuery("SELECT key,value FROM preferences WHERE key LIKE ?",arrayOf("$ERROR_PREFIX%")).use{c->while(c.moveToNext()){
            val key=c.getString(0);val value=c.getString(1)
            if(key.startsWith(ERROR_META_PREFIX))ChatFailureMeta.decode(value)?.let{metas[key.removePrefix(ERROR_META_PREFIX)]=it}
            else details[key.removePrefix(ERROR_PREFIX)]=value
        }}
        return store.readableDatabase.rawQuery("SELECT id,friend_id,user_message_id,assistant_message_id,state,attempt,config_id,error_code,p.value AS reply_layout,q.value AS reply_quote,CASE WHEN length(CAST(j.value AS BLOB))<262144 THEN j.value END AS tool_journal,j.key,r.value FROM chat_turns LEFT JOIN preferences r ON r.key='${PARTIAL_REASONING_PREFIX}'||chat_turns.id AND state!='PENDING' AND assistant_message_id IS NULL LEFT JOIN preferences p ON p.key='${OrderedChatReply.PREFIX}'||chat_turns.id LEFT JOIN preferences q ON q.key='${ChatReplyQuote.PREFIX}'||chat_turns.id LEFT JOIN preferences j ON j.key='${ChatToolJournal.PREFIX}'||chat_turns.id ORDER BY user_message_id",null).use{c->buildList{while(c.moveToNext()){val t=read(c);add(t.copy(partialReasoning=c.getString(12).orEmpty(),replyQuote=ChatReplyQuote.decode(c.getString(9)),replyLayout=c.getString(c.getColumnIndexOrThrow("reply_layout")),toolActivities=(c.getString(10)?:c.getString(11)?.let{preferenceText(store.readableDatabase,it)})?.let(ChatToolJournal::rows).orEmpty().map{if(t.state!=TurnState.PENDING&&it.state=="running")it.copy(state="unknown")else it},failureDetail=if(t.state==TurnState.FAILED)details[t.id].orEmpty() else "",failureMeta=if(t.state==TurnState.FAILED)metas[t.id] else null))}}}
    }
    /** A checkpoint can only replace the snapshot of its own live attempt. */
    internal suspend fun checkpointReasoning(turn:ChatTurn,text:String)=withContext(Dispatchers.IO){
        val key=PARTIAL_REASONING_PREFIX+turn.id
        store.writableDatabase.execSQL("""
            INSERT OR REPLACE INTO preferences(key,value)
            SELECT ?,?
            FROM chat_turns WHERE id=? AND attempt=? AND owner_session=? AND state='PENDING'
        """,arrayOf<Any>(key,text,turn.id,turn.attempt,session))
    }
    private fun savePartialReasoning(db:SQLiteDatabase,id:String,text:String){
        if(text.isNotEmpty())db.execSQL("INSERT OR REPLACE INTO preferences(key,value) VALUES(?,?)",arrayOf(PARTIAL_REASONING_PREFIX+id,text))
    }
    internal suspend fun activities(id:String)=withContext(Dispatchers.IO){ChatToolJournal.read(store.readableDatabase,id)}
    internal suspend fun recordActivity(id:String,attempt:Int,item:ChatToolActivity)=withContext(Dispatchers.IO){atomic{db->
        val t=turn(db,id)?:return@atomic false
        if(t.attempt!=attempt||t.state!=TurnState.PENDING)return@atomic false
        ChatToolJournal.put(db,id,item);true
    }}
    internal suspend fun settleActivities(id:String,attempt:Int,committed:Boolean,recordSaved:Boolean,memorySaved:Boolean)=withContext(Dispatchers.IO){atomic{db->ChatToolJournal.settle(db,id,attempt,committed,recordSaved,memorySaved)}}
    suspend fun recoverInterrupted()=withContext(Dispatchers.IO){atomic{db->
        val interrupted=db.update("chat_turns",ContentValues().apply{put("state",TurnState.INTERRUPTED.name);put("error_code",ChatFailure.INTERRUPTED.name)},
            "state='PENDING' AND owner_session<>? AND NOT EXISTS(SELECT 1 FROM received_chat_replies r WHERE r.turn_id=chat_turns.id AND r.attempt=chat_turns.attempt) AND NOT EXISTS(SELECT 1 FROM preferences p WHERE p.key=?||friend_id AND p.value LIKE chat_turns.id||':%')",arrayOf(session,ReplyDelay.WAIT_PREFIX))
        if(interrupted>0)db.rawQuery("""SELECT t.id,t.attempt FROM chat_turns t JOIN preferences p
            ON p.key='memory-tools:'||t.id||':'||t.attempt WHERE t.state='INTERRUPTED'""",null).use{c->
            val attempts=buildList{while(c.moveToNext())add(c.getString(0) to c.getInt(1))}
            attempts.forEach{(id,attempt)->discardStaged(db,id,attempt)}
        }
        // 进程被杀时，同轮查资料的临时行跟着这一轮中断一起收掉，不另发消息。
        discardStaleInline(db)
        interrupted
    }}
    internal suspend fun waitingTurns() = withContext(Dispatchers.IO) { atomic { db ->
        db.rawQuery("""SELECT t.id FROM chat_turns t JOIN preferences p ON p.key=?||t.friend_id
            AND p.value LIKE t.id||':%' WHERE t.state='PENDING' AND t.owner_session<>?""",
            arrayOf(ReplyDelay.WAIT_PREFIX,session)).use { c -> buildList {
            while(c.moveToNext()) turn(db,c.getString(0))?.let(::add)
        } }
    } }

    /** Consume the durable intent before a network request can leave this process. */
    internal suspend fun claimWait(t:ChatTurn):Long? = withContext(Dispatchers.IO) { atomic { db ->
        val key=ReplyDelay.WAIT_PREFIX+t.friendId
        val value=ChatImages.setting(db,key)
        val first=value.substringAfter(t.id+":","").toLongOrNull() ?: return@atomic null
        val claimed=db.update("chat_turns",ContentValues().apply { put("owner_session",session) },
            "id=? AND attempt=? AND state='PENDING'",arrayOf(t.id,t.attempt.toString()))
        if(claimed!=1)return@atomic null
        if(first<t.userMessageId) db.execSQL("INSERT OR REPLACE INTO preferences(key,value) VALUES(?,?)",arrayOf(ReplyDelay.BATCH_PREFIX+t.id,first.toString()))
        db.delete("preferences","key=?",arrayOf(key))
        first
    } }

    internal suspend fun saveReceived(t:ChatTurn,reply:ReceivedChatReply,lease:ChatAttemptLease,current:()->Boolean)=withContext(Dispatchers.IO){
        val payload=com.google.gson.Gson().toJson(reply)
        atomic{db->lease.guard{
            val owned=db.rawQuery("SELECT 1 FROM chat_turns WHERE id=? AND attempt=? AND owner_session=? AND state='PENDING'",arrayOf(t.id,t.attempt.toString(),session)).use{it.moveToFirst()}
            if(!owned||!current()||!snapshot(db,t.id).matchesStamp(reply.contextStamp))return@guard false
            db.insertOrThrow("received_chat_replies",null,ContentValues().apply{
                put("turn_id",t.id);put("attempt",t.attempt);put("payload",payload);put("companion_epoch",reply.companion.epoch)
            })
            if(reply.sticker!=null) db.delete("preferences","key=?",arrayOf(Stickers.pinKey(t)))
            true
        }}
    }
    internal fun hasReceived(id:String,attempt:Int)=store.readableDatabase.rawQuery(
        "SELECT 1 FROM received_chat_replies WHERE turn_id=? AND attempt=?",arrayOf(id,attempt.toString())
    ).use{it.moveToFirst()}
    /** Only the UI's local delivery runner claims receipts. Background workers leave them alone. */
    internal suspend fun claimReceived():List<Pair<ChatTurn,ReceivedChatReply>> = withContext(Dispatchers.IO){atomic{db->
        val results=mutableListOf<Pair<ChatTurn,ReceivedChatReply>>()
        db.rawQuery("""SELECT t.id,r.payload,r.companion_epoch FROM received_chat_replies r JOIN chat_turns t ON t.id=r.turn_id AND t.attempt=r.attempt
            WHERE t.state='PENDING' AND t.owner_session<>?""",arrayOf(session)).use{c->while(c.moveToNext()){
            val t=requireNotNull(turn(db,c.getString(0)))
            val result=com.google.gson.Gson().fromJson(c.getString(1),ReceivedChatReply::class.java)
            results+=t to result.copy(companion=result.companion.copy(epoch=c.getLong(2)))
        }}
        for((t,_) in results)db.update("chat_turns",ContentValues().apply{put("owner_session",session)},"id=? AND attempt=?",arrayOf(t.id,t.attempt.toString()))
        results
    }}
    suspend fun begin(friendId:String,input:String,configId:String,id:String=UUID.randomUUID().toString(),expectedEpoch:Long?=null,image:PendingChatImage?=null,quote:ChatReplyQuote?=null,sticker:StickerSnapshot?=null,waiting:Boolean=false,previousWaitId:String?=null,sendOriginal:Boolean=false):ChatTurn = withContext(Dispatchers.IO){atomic{db->
        check(expectedEpoch==null||expectedEpoch==AppMutationGate.dataEpoch())
        if(turn(db,id)!=null)return@atomic begin(db,friendId,input,configId,id,image,quote,sticker,sendOriginal)
        val key=ReplyDelay.WAIT_PREFIX+friendId
        val prior=previousWaitId?.let { ChatImages.setting(db,key).substringAfter(it+":","").toLongOrNull() }
        if(prior!=null)db.execSQL("UPDATE chat_turns SET state='SUPERSEDED' WHERE id=? AND friend_id=? AND state='PENDING'",arrayOf(previousWaitId,friendId))
        val t=begin(db,friendId,input,configId,id,image,quote,sticker,sendOriginal)
        if(waiting)db.execSQL("INSERT OR REPLACE INTO preferences(key,value) VALUES(?,?)",arrayOf(key,t.id+":"+(prior?:t.userMessageId)))
        else db.delete("preferences","key=?",arrayOf(key))
        t
    }}
    private fun begin(db:SQLiteDatabase,friendId:String,input:String,configId:String,id:String,image:PendingChatImage?,quote:ChatReplyQuote?,sticker:StickerSnapshot?=null,sendOriginal:Boolean=false):ChatTurn {
        require((input.isNotBlank()||image!=null||sticker!=null)&&input.length<=2000)
        turn(db,id)?.let { old ->
            val stored = readQuote(db,id)
            require(old.friendId==friendId && stored==ChatReplyQuote.decode(quote?.encode()))
            require(Stickers.snapshot(db,old.userMessageId)==sticker)
            require(ChatImages.ref(db,old.userMessageId)?.hash==image?.hash)
            require(db.rawQuery("SELECT body FROM messages WHERE id=?",arrayOf(old.userMessageId.toString())).use { it.moveToFirst() && it.getString(0)==input })
            return old.copy(replyQuote=stored)
        }
        check(!db.rawQuery("SELECT 1 FROM chat_turns WHERE friend_id=? AND state='PENDING'",arrayOf(friendId)).use{it.moveToFirst()})
        // Once a new input follows, the old failed/recovered turn is immutable history, not retryable.
        // Its real user text and optional spoken prefix must then be eligible for memory compaction.
        db.execSQL("DELETE FROM preferences WHERE key=(SELECT ?||id FROM chat_turns WHERE friend_id=? ORDER BY user_message_id DESC LIMIT 1)",arrayOf(ReplyDelay.BATCH_PREFIX,friendId))
        db.execSQL("DELETE FROM preferences WHERE key=(SELECT ?||id FROM chat_turns WHERE friend_id=? ORDER BY user_message_id DESC LIMIT 1)",arrayOf(PARTIAL_REASONING_PREFIX,friendId))
        db.execSQL("UPDATE chat_turns SET state='SUPERSEDED' WHERE friend_id=? AND user_message_id=(SELECT MAX(user_message_id) FROM chat_turns WHERE friend_id=?) AND state IN ('FAILED','CANCELLED','INTERRUPTED')",arrayOf(friendId,friendId))
        val message=db.insertOrThrow("messages",null,ContentValues().apply{put("friend_id",friendId);put("body",input);put("mine",1);put("created",System.currentTimeMillis())})
        ContactSchedule.newInput(db,friendId,AppServices.companionClock())
        // Inside this same transaction: a new user message closes every earlier proactive receipt,
        // whether or not the message was ever scrolled into view.
        CompanionRepository.markReadBefore(db,friendId,message,AppServices.companionClock())
        sticker?.let{Stickers.attach(db,friendId,message,it)}
        image?.let{ChatImages.put(db,friendId,message,it)}
        // 「发原图」按次授权：仅非视频图片、显式勾选且文件不超过 20 MB 时，在同一事务写入偏好键。
        if(sendOriginal&&image!=null&&!VideoPolicy.isVideo(image.mime)&&image.source.size<=ImagePolicy.ORIGINAL_LIMIT.toLong())ChatImageOriginals.set(db,id)
        db.insertOrThrow("chat_turns",null,ContentValues().apply{put("id",id);put("friend_id",friendId);put("user_message_id",message);put("state",TurnState.PENDING.name);put("attempt",1);put("config_id",configId);put("owner_session",session);put("source_zone",capturedZone(java.time.ZoneId.systemDefault()))})
        quote?.takeUnless { deleted(db,it.messageId) }?.let {
            require(db.rawQuery("SELECT 1 FROM messages WHERE friend_id=? AND id=? AND mine=?",arrayOf(friendId,it.messageId.toString(),if(it.mine)"1" else "0")).use { c -> c.moveToFirst() })
            db.execSQL("INSERT INTO preferences(key,value) VALUES(?,?)",arrayOf(ChatReplyQuote.PREFIX+id,it.encode()))
        }
        // Fence stale model output while preserving existing reminders for a fresh decision.
        CompanionRepository.bump(db,friendId,keepAppointments=true)
        ReplyAccountingQueue.enqueue(db,id)
        return turn(db,id)!!.copy(replyQuote=readQuote(db,id))
    }
    suspend fun retry(id:String,configId:String,expectedEpoch:Long?=null,allowEmptySuperseded:Boolean=false,
                      resendArchivedText:Boolean=false,labelOnlyAttempt:Int?=null):ChatTurn?=withContext(Dispatchers.IO){atomic{db->
        if(expectedEpoch!=null&&expectedEpoch!=AppMutationGate.dataEpoch())return@atomic null
        val old=turn(db,id)?:return@atomic null
        if(deleted(db,old.userMessageId)||old.assistantMessageId?.let{deleted(db,it)}==true)return@atomic null
        if(labelOnlyAttempt!=null && (old.state!=TurnState.FAILED || old.attempt!=labelOnlyAttempt || old.assistantMessageId!=null))return@atomic null
        if(allowEmptySuperseded){
            if(!old.canRetryUnanswered())return@atomic null
        }else if(old.state !in setOf(TurnState.FAILED,TurnState.CANCELLED,TurnState.INTERRUPTED))return@atomic null
        val newer=db.rawQuery("SELECT 1 FROM chat_turns WHERE friend_id=? AND user_message_id>?",arrayOf(old.friendId,old.userMessageId.toString())).use{it.moveToFirst()}
        if(newer)return@atomic null
        if(allowEmptySuperseded){
            val sql="""SELECT m.body, t.source_revision, COALESCE((SELECT cursor FROM memory_progress WHERE friend_id=t.friend_id),0),
                EXISTS(SELECT 1 FROM memory_retired r WHERE r.friend_id=t.friend_id
                AND r.source_user_id=t.user_message_id AND r.source_version=t.source_revision)
                FROM chat_turns t JOIN messages m ON m.id=t.user_message_id
                LEFT JOIN message_state ms ON ms.message_id=m.id WHERE t.id=? AND COALESCE(ms.deleted,0)=0"""
            db.rawQuery(sql,arrayOf(id)).use{c->
                if(!c.moveToFirst())return@atomic null
                if(c.getInt(3)!=0 || SourceRef(old.friendId,old.userMessageId,c.getLong(1)).coveredByCursor(c.getLong(2))){
                    val text=c.getString(0)
                    return@atomic if(resendArchivedText && old.state==TurnState.SUPERSEDED && text.isNotBlank())
                        begin(db,old.friendId,text,configId,UUID.randomUUID().toString(),null,null) else null
                }
            }
        }
        if(labelOnlyAttempt!=null){
            val updated=db.update("message_stickers",ContentValues().apply{put("text_only",1)},
                "message_id=? AND position=0 AND friend_id=? AND mine=1 AND label<>'' AND text_only=0",
                arrayOf(old.userMessageId.toString(),old.friendId))
            if(updated!=1)return@atomic null
        }
        db.update("chat_turns",ContentValues().apply{put("state",TurnState.PENDING.name);put("attempt",old.attempt+1);put("config_id",configId);putNull("error_code");put("owner_session",session)},"id=?",arrayOf(id))
        db.delete("preferences","key=?",arrayOf(PARTIAL_REASONING_PREFIX+id))
        deleteError(db,id)
        ReplyAccountingQueue.enqueue(db,id)
        turn(db,id)?.copy(replyQuote=readQuote(db,id))
    }}
    suspend fun finish(id:String,attempt:Int,text:String,lease:ChatAttemptLease?=null,expectedStamp:String?=null,configUnchanged:()->Boolean={true}):Boolean=
        finishWithMemory(id,attempt,text,lease,expectedStamp,{},configUnchanged)
    internal suspend fun finishWithMemory(id:String,attempt:Int,text:String,lease:ChatAttemptLease?=null,expectedStamp:String?=null,onCompleted:(SQLiteDatabase)->Unit,configUnchanged:()->Boolean={true}):Boolean=
        finishWithMemory(id,attempt,text,lease,expectedStamp,onCompleted,"",configUnchanged=configUnchanged)
    /** Kept separate from the old overload so existing positional/trailing callbacks remain valid. */
    internal suspend fun finishWithMemory(id:String,attempt:Int,text:String,lease:ChatAttemptLease?=null,expectedStamp:String?=null,onCompleted:(SQLiteDatabase)->Unit,displayReasoning:String,sticker:StickerSnapshot?=null,layout:String?=null,configUnchanged:()->Boolean={true}):Boolean=withContext(Dispatchers.IO){
        val write={atomic{db->
        val current=turn(db,id)?:return@atomic false
        if(current.state!=TurnState.PENDING||current.attempt!=attempt)return@atomic false
        if(!db.rawQuery("SELECT 1 FROM chat_turns WHERE id=? AND owner_session=?",arrayOf(id,session)).use{it.moveToFirst()})return@atomic false
        if(expectedStamp!=null&&!snapshot(db,id).matchesStamp(expectedStamp))return@atomic false
        if(!configUnchanged())return@atomic false
        // 贴纸布局必须和正文互相印证：解码失败或正文里没有贴纸位时不落库、不丢轮，
        // 保持 PENDING 让重试继续，只记诊断。
        val position=sticker?.let {
            val decoded=OrderedChatReply.decode(text,layout)
            if(decoded==null){
                Diagnostics.failure("chat.finish.layout_mismatch",IllegalStateException("layout_mismatch"),mapOf("turn" to id,"attempt" to attempt.toString()))
                return@atomic false
            }
            val index=decoded.indexOfFirst { part -> part.sticker }
            if(index<0){
                Diagnostics.failure("chat.finish.sticker_missing",IllegalStateException("sticker_missing"),mapOf("turn" to id,"attempt" to attempt.toString()))
                return@atomic false
            }
            index
        }
        require(text.isNotBlank() || position!=null);require(displayReasoning.length<=256*1024)
        val message=requireNotNull(saveSpoken(db,current,text,allowEmpty=position!=null))
        if(sticker!=null) Stickers.attachAssistant(db,current.friendId,message,requireNotNull(position),sticker)
        if(displayReasoning.isNotEmpty())db.insertOrThrow("message_reasoning",null,ContentValues().apply{put("message_id",message);put("display_reasoning",displayReasoning)})
        db.update("chat_turns",ContentValues().apply{put("state",TurnState.COMPLETED.name);put("assistant_message_id",message);putNull("error_code")},"id=?",arrayOf(id))
        db.delete("preferences","key=?",arrayOf(ReplyDelay.BATCH_PREFIX+id))
        db.delete("preferences","key=?",arrayOf(PARTIAL_REASONING_PREFIX+id))
        deleteError(db,id);onCompleted(db);true
    }}
        // Repository/tool writes already own the mutation gate before checking the attempt.
        AppMutationGate.read{if(lease==null)write() else lease.commit(write)}
    }
    private fun deleted(db:SQLiteDatabase,id:Long)=db.rawQuery(
        "SELECT 1 FROM message_state WHERE message_id=? AND deleted=1",arrayOf(id.toString())
    ).use{it.moveToFirst()}
    suspend fun fail(id:String,attempt:Int,error:ChatFailure,detail:String="",meta:ChatFailureMeta?=null,partialReasoning:String="")=transition(id,attempt,TurnState.FAILED,error,detail,meta,partialReasoning)
    suspend fun cancel(id:String,attempt:Int,partialReasoning:String="")=transition(id,attempt,TurnState.CANCELLED,null,partialReasoning=partialReasoning)
    internal suspend fun deliveredMessageId(expected:ChatTurn,state:TurnState=TurnState.COMPLETED):Long? = withContext(Dispatchers.IO) {
        turn(store.readableDatabase, expected.id)?.takeIf {
            it.state == state && it.attempt == expected.attempt && it.friendId == expected.friendId
        }?.assistantMessageId
    }
    internal suspend fun spoken(id:String):String=withContext(Dispatchers.IO){
        store.readableDatabase.rawQuery("SELECT m.body FROM chat_turns t JOIN messages m ON m.id=t.assistant_message_id WHERE t.id=?",arrayOf(id)).use{if(it.moveToFirst())it.getString(0)else ""}
    }
    /** A UI acknowledgement is saved independently of network success and accounting. */
    internal suspend fun recordSpoken(id:String,attempt:Int,text:String,expectedEpoch:Long,configUnchanged:()->Boolean={true},lease:ChatAttemptLease?=null,stickerShown:Boolean=false)=withContext(Dispatchers.IO){
        // Same order as completion and repository/tool writes: mutation gate, then attempt.
        // Neither side can hold the attempt while waiting for the other side's mutation gate.
        val write={atomic{db->
        if(expectedEpoch!=AppMutationGate.dataEpoch()||!configUnchanged())return@atomic false
        val t=turn(db,id)?:return@atomic false
        if(t.attempt!=attempt||t.state !in setOf(TurnState.PENDING,TurnState.FAILED,TurnState.CANCELLED,TurnState.INTERRUPTED))return@atomic false
        if(!db.rawQuery("SELECT 1 FROM chat_turns WHERE id=? AND owner_session=?",arrayOf(id,session)).use{it.moveToFirst()})return@atomic false
        saveSpoken(db,t,text)
        if(stickerShown){
            val args=arrayOf(id,attempt.toString())
            val payload=db.rawQuery("SELECT payload FROM received_chat_replies WHERE turn_id=? AND attempt=?",args)
                .use{if(it.moveToFirst())org.json.JSONObject(it.getString(0)) else null}
            if(payload!=null)db.update("received_chat_replies",ContentValues().apply{
                put("payload",payload.put("stickerShown",true).toString())
            },"turn_id=? AND attempt=?",args)
        }
        true
        }}
        AppMutationGate.read{if(lease==null)write()else lease.guard(write)}
    }
    private fun saveSpoken(db:SQLiteDatabase,t:ChatTurn,text:String,allowEmpty:Boolean=false):Long? {
        val id=t.assistantMessageId
        if(id!=null){
            val old=db.rawQuery("SELECT body FROM messages WHERE id=?",arrayOf(id.toString())).use{check(it.moveToFirst());it.getString(0)}
            val merged=SpokenReply.merge(old,text)
            if(merged!=old)db.update("messages",ContentValues().apply{put("body",merged)},"id=?",arrayOf(id.toString()))
            return id
        }
        if(text.isBlank() && !allowEmpty)return null
        val message=db.insertOrThrow("messages",null,ContentValues().apply{put("friend_id",t.friendId);put("body",text);put("mine",0);put("created",System.currentTimeMillis())})
        db.update("chat_turns",ContentValues().apply{put("assistant_message_id",message)},"id=?",arrayOf(t.id))
        return message
    }
    /** End a user-stopped reply without inventing an assistant message for its unseen tail. */
    internal suspend fun interrupt(id:String,attempt:Int,spoken:String,preserveWait:Boolean=false,partialReasoning:String="",
        sticker:StickerSnapshot?=null,parts:List<ReplyPart>?=null)=withContext(Dispatchers.IO){atomic{db->
        val t=turn(db,id)?:return@atomic false
        if(t.attempt!=attempt||t.state !in setOf(TurnState.PENDING,TurnState.CANCELLED,TurnState.FAILED))return@atomic false
        if(!db.rawQuery("SELECT 1 FROM chat_turns WHERE id=? AND owner_session=?",arrayOf(id,session)).use{it.moveToFirst()})return@atomic false
        if(preserveWait && ChatImages.setting(db,ReplyDelay.WAIT_PREFIX+t.friendId).startsWith(t.id+":"))return@atomic false
        val position=parts?.indexOfFirst { it.sticker }?.takeIf { it>=0 && sticker!=null }
        val message=saveSpoken(db,t,spoken,allowEmpty=position!=null)
        if(position!=null){
            Stickers.attachAssistant(db,t.friendId,requireNotNull(message),position,requireNotNull(sticker))
            OrderedChatReply.save(db,id,OrderedChatReply.encode(requireNotNull(parts)))
        }
        db.update("chat_turns",ContentValues().apply{
            put("state",TurnState.SUPERSEDED.name);putNull("error_code")
            if(message==null)putNull("assistant_message_id")else put("assistant_message_id",message)
        },"id=?",arrayOf(id))
        if(message!=null)db.delete("preferences","key=?",arrayOf(PARTIAL_REASONING_PREFIX+id))
        else if(t.state==TurnState.PENDING)savePartialReasoning(db,id,partialReasoning)
        discardStaged(db,id,attempt)
        discardInlineResearch(db,id,attempt)
        deleteError(db,id);true
    }}
    /**
     * 同轮查资料的临时行只活在这一轮 PENDING 的时候：这一轮没有写出回话，
     * 它的临时任务和进度就在这里一并收掉，绝不留下没有消息的孤儿。
     */
    private fun discardInlineResearch(db:SQLiteDatabase,id:String,attempt:Int){
        ResearchTasks.discardInlineTurn(db,id)
        discardStaleInline(db)
    }
    /** 任何已经不在进行中的轮次都不该再挂着临时任务行；独立的查资料任务照常投递，不受影响。 */
    private fun discardStaleInline(db:SQLiteDatabase){
        db.rawQuery("""SELECT r.id FROM research_tasks r JOIN chat_turns t ON t.id=r.turn_id
            WHERE r.message_id IS NULL AND r.notified=1 AND r.state IN ('queued','working') AND t.state<>'PENDING'""",null).use { c ->
            while(c.moveToNext())ResearchTasks.discardInline(db,c.getString(0))
        }
    }
    /** An appointment survives an unsuccessful reply, its uncommitted memory does not. */
    private fun discardStaged(db:SQLiteDatabase,id:String,attempt:Int){
        val key="memory-tools:$id:$attempt"
        val raw=db.rawQuery("SELECT value FROM preferences WHERE key=?",arrayOf(key)).use{if(it.moveToFirst())it.getString(0) else return}
        val stages=org.json.JSONArray(raw)
        for(i in 0 until stages.length()){
            val staged=stages.getJSONObject(i).optString("staged_id")
            if(staged.isNotEmpty())db.execSQL("""UPDATE companion_opportunities SET memory_id=NULL
                WHERE role=(SELECT friend_id FROM chat_turns WHERE id=?) AND memory_id=?
                AND NOT EXISTS(SELECT 1 FROM memory_current WHERE friend_id=role AND id=?)""",arrayOf(id,staged,staged))
        }
        db.delete("preferences","key=?",arrayOf(key))
    }
    // The state update deletes the receipt. Keep just the sticker acknowledged by this
    // attempt, using the already persisted text to identify the visible prefix.
    private fun keepShownSticker(db: SQLiteDatabase, id: String, attempt: Int) {
        val payload = db.rawQuery("""SELECT r.payload FROM received_chat_replies r JOIN chat_turns t
            ON t.id=r.turn_id AND t.attempt=r.attempt
            WHERE t.id=? AND t.attempt=? AND t.state='PENDING' AND t.owner_session=?""",
            arrayOf(id, attempt.toString(), session)).use { if (it.moveToFirst()) it.getString(0) else null } ?: return
        val reply = com.google.gson.Gson().fromJson(payload, ReceivedChatReply::class.java)
        val sticker = reply.sticker?.takeIf { reply.stickerShown } ?: return
        val t = turn(db, id) ?: return
        if (deleted(db, t.userMessageId) || t.assistantMessageId?.let { deleted(db, it) } == true) return
        val text = t.assistantMessageId?.let { message ->
            db.rawQuery("SELECT body FROM messages WHERE id=? AND friend_id=? AND mine=0",
                arrayOf(message.toString(), t.friendId)).use { if (it.moveToFirst()) it.getString(0) else return }
        }.orEmpty()
        val parts = OrderedChatReply.decode(reply.bubbles.joinToString("\n\n"), reply.replyLayout) ?: return
        val prefix = ReplyDelivery.shownPrefix(parts, text, stickerShown = true) ?: return
        val message = t.assistantMessageId ?: saveSpoken(db, t, text, allowEmpty = true) ?: return
        Stickers.attachAssistant(db, t.friendId, message, prefix.indexOfFirst { it.sticker }, sticker)
        OrderedChatReply.save(db, id, OrderedChatReply.encode(prefix))
    }

    private suspend fun transition(id:String,attempt:Int,state:TurnState,error:ChatFailure?,detail:String="",meta:ChatFailureMeta?=null,partialReasoning:String="")=withContext(Dispatchers.IO){
        // Plain transaction, as before outside the mutation gate: status and its detail land together.
        val db=store.writableDatabase
        db.beginTransaction()
        val changed=try{
            if (state == TurnState.FAILED) keepShownSticker(db, id, attempt)
            val moved=db.update("chat_turns",ContentValues().apply{put("state",state.name);if(error==null)putNull("error_code") else put("error_code",error.name)},"id=? AND attempt=? AND state='PENDING' AND owner_session=?",arrayOf(id,attempt.toString(),session))==1
            if(moved){
                discardStaged(db,id,attempt)
                discardInlineResearch(db,id,attempt)
                savePartialReasoning(db,id,partialReasoning)
                db.delete("preferences","key=(SELECT ?||friend_id FROM chat_turns WHERE id=?) AND value LIKE ?",arrayOf(ReplyDelay.WAIT_PREFIX,id,"$id:%"))
                deleteError(db,id)
                if(detail.isNotBlank())db.insertWithOnConflict("preferences",null,ContentValues().apply{put("key",errorKey(id));put("value",detail.take(HttpsTextChatClient.DETAIL_LIMIT))},SQLiteDatabase.CONFLICT_REPLACE)
                if(meta!=null&&meta.hasAny())db.insertWithOnConflict("preferences",null,ContentValues().apply{put("key",errorMetaKey(id));put("value",meta.encode())},SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.setTransactionSuccessful();moved
        }finally{db.endTransaction()}
        // The turn's ending and why is the first thing to check when a chat does not complete.
        if(changed)Diagnostics.event("chat.transition",mapOf("turn" to id,"attempt" to attempt,"state" to state.name,"reason" to error?.name))
        changed
    }
    data class Context(val friend:Friend,val recent:List<Message>,val input:String,val rawPrompts:String,val stamp:String,val persona:UserPersona=UserPersona(),val openingEligible:Boolean=false,val image:ChatImageRef?=null,val quote:ChatReplyQuote?=null,val recentQuotes:Map<Long,ChatReplyQuote> = emptyMap(),val sticker:StickerSnapshot?=null,val recentVoiceNotes:Map<Long,String> = emptyMap(),val legacyStamp:String = stamp,val orphanAssistantIds:Set<Long> = emptySet()) {
        fun matchesStamp(expected:String):Boolean=expected==stamp||expected==legacyStamp
    }
    /** Persisted assistant voice layouts only; never reads local audio cache files. */
    internal fun voiceHistoryNotes(db:SQLiteDatabase,friendId:String,messages:List<Message>):Map<Long,String> {
        val visible=messages.filter{!it.mine&&it.text.isNotBlank()}.associateBy{it.id}
        if(visible.isEmpty())return emptyMap()
        val layouts=linkedMapOf<Long,String>()
        db.rawQuery("SELECT t.assistant_message_id, p.value FROM chat_turns t JOIN preferences p ON p.key=?||t.id WHERE t.friend_id=? AND t.assistant_message_id IS NOT NULL",
            arrayOf(OrderedChatReply.PREFIX,friendId)).use{c->
            while(c.moveToNext()){val id=c.getLong(0);if(id in visible)layouts[id]=c.getString(1)}
        }
        db.rawQuery("SELECT r.message_id, p.value FROM research_tasks r JOIN preferences p ON p.key=?||r.id WHERE r.friend_id=? AND r.state='done' AND r.message_id IS NOT NULL",
            arrayOf(ResearchDelivery.PREFIX,friendId)).use{c->
            while(c.moveToNext()){
                val id=c.getLong(0)
                if(id !in visible||id in layouts)continue
                val raw=c.getString(1)
                val layout=runCatching{org.json.JSONObject(raw).opt("layout") as? String}.getOrNull()?.takeIf{it.isNotBlank()}
                if(layout!=null)layouts[id]=layout
            }
        }
        return buildMap{
            for((id,layout) in layouts)CompanionPrompt.voiceHistoryNote(visible.getValue(id).text,layout)?.let{put(id,it)}
        }
    }
    private fun readQuote(db:SQLiteDatabase,id:String)=db.rawQuery("SELECT value FROM preferences WHERE key=?",arrayOf(ChatReplyQuote.PREFIX+id)).use {
        if(it.moveToFirst()) ChatReplyQuote.decode(it.getString(0)) else null
    }
    private fun snapshot(db:SQLiteDatabase,id:String):Context {
        val t=turn(db,id)?:error("Missing turn")
        val friend=db.rawQuery("SELECT id,name,bio,prompt,tone FROM friends WHERE id=?",arrayOf(t.friendId)).use{c->check(c.moveToFirst());Friend(c.getString(0),c.getString(1),c.getString(2),c.getString(3),c.getInt(4))}
        val (recent,orphanAssistantIds)=completedWithOrphans(db,t.friendId)
        val input=db.rawQuery("SELECT body FROM messages WHERE id=?",arrayOf(t.userMessageId.toString())).use{c->check(c.moveToFirst());c.getString(0)}
        val prompts=db.rawQuery("SELECT value FROM preferences WHERE key=?",arrayOf(RolePromptStore.key(t.friendId))).use{c->if(c.moveToFirst())c.getString(0) else ""}
        val persona=store.persona(db)
        val openingEligible=!db.rawQuery("SELECT 1 FROM chat_turns WHERE friend_id=? AND state IN ('COMPLETED','SUPERSEDED') LIMIT 1",arrayOf(t.friendId)).use{it.moveToFirst()}
        val image=ChatImages.ref(db,t.userMessageId)
        val sticker=Stickers.snapshot(db,t.userMessageId)
        val visible = recent.mapTo(hashSetOf()) { it.id }
        // A user can explicitly reply to a message that has already been summarized out of recent history.
        val blocked=db.rawQuery("SELECT source_id FROM companion_blocks WHERE role=?",arrayOf(t.friendId)).use{c->buildSet{while(c.moveToNext())add(c.getLong(0))}}
        val edits=db.rawQuery("SELECT m.id,m.body FROM messages m JOIN message_state s ON s.message_id=m.id WHERE m.friend_id=? AND s.revision>1 AND s.deleted=0",arrayOf(t.friendId)).use{c->
            buildMap{while(c.moveToNext())put(c.getLong(0),c.getString(1))}
        }
        fun forModel(quote:ChatReplyQuote):ChatReplyQuote? {
            if(quote.messageId in blocked)return null
            if(quote.messageId !in visible && CompanionRepository(store).contactHistory(db,t.friendId,quote.messageId).isEmpty())return null
            val edited=edits[quote.messageId]?:return quote
            if(quote.mediaKind=="sticker")return quote.takeIf{Stickers.snapshot(db,quote.messageId)!=null}
            return quote.copy(snippet=ChatReplyQuote.shorten(edited))
        }
        val quote = readQuote(db,id)?.let(::forModel)
        val recentQuotes = db.rawQuery("SELECT t.user_message_id,p.value FROM chat_turns t JOIN preferences p ON p.key=?||t.id WHERE t.friend_id=? ORDER BY t.user_message_id",
            arrayOf(ChatReplyQuote.PREFIX,t.friendId)).use { c -> buildMap {
                while(c.moveToNext()) if(c.getLong(0) in visible) ChatReplyQuote.decode(c.getString(1))?.let(::forModel)?.let { put(c.getLong(0),it) }
            } }
        val raw=listOf(friend.toString(),recent.joinToString("\u0000"),t.userMessageId.toString(),input,prompts,persona.encode(),openingEligible.toString(),image.toString(),if(image!=null||recent.any{it.image!=null})ChatImages.routeStamp(db)else "").joinToString("\u0001")
        val signed=raw+(sticker?.let{it.toString()+ChatImages.routeStamp(db)}?:"")
        val withQuotes=if(quote==null && recentQuotes.isEmpty()) signed else signed+"\u0001"+quote?.encode()+"\u0001"+recentQuotes.entries.joinToString { (message, quoted) -> "$message:${quoted.encode()}" }
        val recentVoiceNotes=voiceHistoryNotes(db,t.friendId,recent)
        fun sha(value:String)=MessageDigest.getInstance("SHA-256").digest(value.toByteArray()).joinToString(""){"%02x".format(it)}
        val legacyStamp=sha(withQuotes)
        val stamp=if(recentVoiceNotes.isEmpty())legacyStamp else sha(withQuotes+recentVoiceNotes.entries.sortedBy{it.key}.joinToString { (mid, note) -> "$mid:$note" })
        return Context(friend,recent,input,prompts,stamp,persona,openingEligible,image,quote,recentQuotes,sticker,recentVoiceNotes,legacyStamp,orphanAssistantIds)
    }
    suspend fun context(id:String):Context=withContext(Dispatchers.IO){atomic{snapshot(it,id)}}
    internal fun completedWithOrphans(db:SQLiteDatabase,friendId:String,omittingSource:Long?=null):Pair<List<Message>,Set<Long>> {
        val orphanAssistantIds=hashSetOf<Long>()
        val dialogue=db.rawQuery("""$RETIRED_CUTOFF
            SELECT m.id,m.friend_id,m.body,m.mine,m.created,t.user_message_id,${Stickers.snapshotColumns("st")},
                CASE WHEN m.id=t.assistant_message_id AND COALESCE(us.deleted,0)=1 THEN 1 ELSE 0 END
            FROM messages m JOIN chat_turns t ON m.id=t.user_message_id OR m.id=t.assistant_message_id
            LEFT JOIN message_stickers st ON st.message_id=m.id
            LEFT JOIN message_state us ON us.message_id=t.user_message_id
            WHERE t.friend_id=?1 AND t.state IN ('COMPLETED','SUPERSEDED')
              AND NOT EXISTS(SELECT 1 FROM memory_retired r WHERE r.friend_id=t.friend_id AND r.source_user_id=t.user_message_id AND r.source_version=t.source_revision)
              AND NOT EXISTS(SELECT 1 FROM message_state ms WHERE ms.message_id=m.id AND ms.deleted=1)
              AND NOT (m.id=t.assistant_message_id AND COALESCE(us.deleted,0)=1 AND m.id<=COALESCE((SELECT last_id FROM cutoff),0))
            ORDER BY m.id""",arrayOf(friendId)).use{c->buildList{
                while(c.moveToNext()){
                    if(c.getInt(10)!=0)orphanAssistantIds.add(c.getLong(0))
                    if(c.getLong(5)!=omittingSource && CompanionRepository.aiAllowed(db,friendId,c.getLong(5)))
                        add(Message(c.getLong(0),c.getString(1),c.getString(2),c.getInt(3)==1,c.getLong(4),image=ChatImages.ref(db,c.getLong(0)),sticker=Stickers.readSnapshot(c,6)))
                }
            }}
        val proactive=db.rawQuery(RECENT_PROACTIVE,arrayOf(friendId)).use{c->buildList{while(c.moveToNext()){
            val allowed=if(c.isNull(5)) c.getString(7) in setOf("history","say","remind","wake","followup") else ProcessingRepository(store).sourceValid(db,SourceRef(friendId,c.getLong(5),c.getLong(6)))
            if(CompanionRepository.aiAllowed(db,friendId,c.getLong(0))&&allowed)add(Message(c.getLong(0),c.getString(1),c.getString(2),false,c.getLong(4)))
        }}}
        return (dialogue+proactive+ResearchTasks.history(db,friendId)).sortedBy{it.id} to orphanAssistantIds
    }
    private fun completed(db:SQLiteDatabase,friendId:String,omittingSource:Long?=null):List<Message> =
        completedWithOrphans(db,friendId,omittingSource).first
    /** Real conversation: completed replies and the actually spoken prefix of stopped replies. */
    suspend fun completedMessages(friendId:String,omittingSource:Long?=null):List<Message> = withContext(Dispatchers.IO){completed(store.readableDatabase,friendId,omittingSource)}
    suspend fun completedWithVoiceNotes(friendId:String,omittingSource:Long?=null):Pair<List<Message>,Map<Long,String>> = withContext(Dispatchers.IO){atomic{db->
        val recent=completed(db,friendId,omittingSource)
        recent to voiceHistoryNotes(db,friendId,recent)
    }}
}
