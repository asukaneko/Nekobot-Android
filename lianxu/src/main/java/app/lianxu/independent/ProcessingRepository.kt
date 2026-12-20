package app.lianxu.independent

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.UUID

internal data class MemoryEditTarget(val id: String, val version: Int) {
    constructor(memory: StoredMemory) : this(memory.id, memory.version)

    fun requireCurrent(memory: StoredMemory?): StoredMemory =
        memory?.takeIf { it.id == id && it.version == version && !it.userDeleted }
            ?: throw ProcessingRejected("MEMORY_EDIT_CONFLICT")
}

class ProcessingRepository(val store:Store) {
    private class RevokeEpochs { var recall:Long=0; var write:Long=0 }
    private val revokeEpochs=revokeEpochsFor(store.databaseName)
    /** Live-process monotonic counters: off→on must never revive work begun before the revoke. */
    internal fun recallRevokeEpoch():Long=synchronized(revokeEpochs){revokeEpochs.recall}
    internal fun writeRevokeEpoch():Long=synchronized(revokeEpochs){revokeEpochs.write}
    internal fun memoryRules(db:SQLiteDatabase):Pair<MemoryRules,Int> = db.rawQuery("SELECT value FROM preferences WHERE key=?",arrayOf(MemoryRules.KEY)).use{c->if(c.moveToFirst()){val j=JSONObject(c.getString(0));MemoryRules.from(j) to j.getInt("version")}else MemoryRules() to 0}
    suspend fun memoryRules()=read{memoryRules(it)}
    suspend fun saveMemoryRules(value:MemoryRules){saveMemorySetting { value };ReplyAccountingScheduler.recover(store)}
    private fun saveRules(db:SQLiteDatabase,value:MemoryRules):LocalResult {
        val old=memoryRules(db)
        require(value.valid() && value.editedCountsValid(old.first))
        val recallOff=old.first.proactiveRecall&&!value.proactiveRecall
        val writeOff=old.first.immediateWrite&&!value.immediateWrite
        val result=if(old.first!=value||old.second==0)LocalResult.insert(db.insertWithOnConflict("preferences",null,ContentValues().apply{put("key",MemoryRules.KEY);put("value",value.json().put("version",old.second+1).toString())},SQLiteDatabase.CONFLICT_REPLACE)) else LocalResult.COMPLETED
        if(recallOff||writeOff)synchronized(revokeEpochs){
            if(recallOff)revokeEpochs.recall++
            if(writeOff)revokeEpochs.write++
        }
        return result
    }

    /** Separate settings pages update only the fields they own, in the same transaction. */
    internal suspend fun saveMemoryCounts(value:MemoryRules)=saveMemorySetting { db ->
        memoryRules(db).first.copy(recentRounds=value.recentRounds,summaryRounds=value.summaryRounds,relatedCount=value.relatedCount,
            reviewRounds=value.reviewRounds,adaptiveContext=value.adaptiveContext,
            reviewIdleMinutes=value.reviewIdleMinutes)
    }.also{ReplyAccountingScheduler.recover(store)}
    internal suspend fun saveMemoryTools(recall:Boolean,write:Boolean)=saveMemorySetting { db ->
        memoryRules(db).first.copy(proactiveRecall=recall,immediateWrite=write)
    }
    private suspend fun saveMemorySetting(value: (SQLiteDatabase) -> MemoryRules): MemoryRules =
        LocalStep.MEMORY_RULES.observe(result = { it.second }) {
            tx { db -> value(db).let { it to saveRules(db, it) } }
        }.first
    internal suspend fun <T> read(block:(SQLiteDatabase)->T):T=withContext(Dispatchers.IO){AppMutationGate.read{block(store.readableDatabase)}}
    internal suspend fun <T> tx(commitMonitor:Any?=null,block:(SQLiteDatabase)->T):T=txWith(false,commitMonitor,block)
    /** Data mutation transaction: advances both global and data generations only when it commits successfully. */
    internal suspend fun <T> txData(commitMonitor:Any?=null,block:(SQLiteDatabase)->T):T=txWith(true,commitMonitor,block)
    private suspend fun <T> txWith(dataMutation:Boolean,commitMonitor:Any?,block:(SQLiteDatabase)->T):T=Diagnostics.span("db.transaction"){withContext(Dispatchers.IO){
        val action={
        val db=store.writableDatabase;val start=System.nanoTime();var success=false;Diagnostics.event("db.transaction.begin");db.beginTransaction()
        fun commit():T {
            try{val value=block(db);db.setTransactionSuccessful();success=true;return value}
            catch(e:Exception){Diagnostics.failure("db.transaction.failed",e);throw e}finally{
                try{db.endTransaction();Diagnostics.event(if(success)"db.transaction.commit" else "db.transaction.rollback",elapsed=(System.nanoTime()-start)/1_000_000)}
                catch(e:Exception){Diagnostics.failure("db.transaction.end_failed",e);throw e}
            }
        }
        if(commitMonitor==null) commit() else synchronized(commitMonitor){commit()}
        }
        if(dataMutation)AppMutationGate.writeData(action) else AppMutationGate.read(action)
    }}
    internal fun policy(db:SQLiteDatabase,friendId:String):Pair<ProcessingPolicy,Int> = db.rawQuery("SELECT json,version FROM processing_policies WHERE friend_id=?",arrayOf(friendId)).use{if(it.moveToFirst())ProcessingPolicy.from(JSONObject(it.getString(0))) to it.getInt(1) else ProcessingPolicy() to 0}
    suspend fun policy(friendId:String)=read{policy(it,friendId)}
    internal fun savePolicy(db:SQLiteDatabase,friendId:String,p:ProcessingPolicy){
        require(p.valid());val old=policy(db,friendId)
        db.insertWithOnConflict("processing_policies",null,ContentValues().apply{put("friend_id",friendId);put("json",p.json().toString());put("version",old.second+1)},SQLiteDatabase.CONFLICT_REPLACE)
    }
    suspend fun savePolicy(friendId:String,p:ProcessingPolicy)=tx{db->if(policy(db,friendId).first.coreGoal!=p.coreGoal)store.memorySummary.requireEditable(friendId);savePolicy(db,friendId,p)}
    internal fun friend(db:SQLiteDatabase,id:String)=db.rawQuery("SELECT id,name,bio,prompt,tone FROM friends WHERE id=?",arrayOf(id)).use{c->check(c.moveToFirst());Friend(c.getString(0),c.getString(1),c.getString(2),c.getString(3),c.getInt(4))}
    internal fun characterStamp(db:SQLiteDatabase,id:String):String {
        val raw=db.rawQuery("SELECT value FROM preferences WHERE key=?",arrayOf(RolePromptStore.key(id))).use{if(it.moveToFirst())it.getString(0) else ""}
        return stableDigest(friend(db,id).toString()+"\u0000"+raw)
    }
    internal fun sources(db:SQLiteDatabase,friendId:String,after:Long=0,boundary:Long=Long.MAX_VALUE):List<SourceDialogue> =
        sourceDialogues(db,friendId,after,boundary,recentOnly=false)

    private fun sourceDialogues(db:SQLiteDatabase,friendId:String,after:Long,boundary:Long,recentOnly:Boolean):List<SourceDialogue> {
        val recent = if(recentOnly) NOT_RETIRED else ""
        val sql = """SELECT t.id,t.user_message_id,CASE WHEN COALESCE(ats.deleted,0)=1 THEN NULL ELSE t.assistant_message_id END,t.source_revision,t.source_zone,u.body,u.created,a.body,a.created,${Stickers.snapshotColumns("st")},${Stickers.snapshotColumns("ast")}
            FROM chat_turns t JOIN messages u ON u.id=t.user_message_id LEFT JOIN messages a ON a.id=t.assistant_message_id
            LEFT JOIN message_stickers st ON st.message_id=u.id AND st.position=0
            LEFT JOIN message_stickers ast ON ast.message_id=a.id
            $SOURCE_JOINS WHERE $VALID_SOURCE AND t.user_message_id>? AND t.user_message_id<=? $recent ORDER BY t.user_message_id"""
        return db.rawQuery(sql,arrayOf(friendId,after.toString(),boundary.toString())).use{c->buildList{
            while(c.moveToNext()){
                val ref=SourceRef(friendId,c.getLong(1),c.getLong(3))
                val user=Message(ref.turnId,friendId,c.getString(5),true,c.getLong(6),image=ChatImages.ref(db,ref.turnId),sticker=Stickers.readSnapshot(c,9))
                val assistant=if(c.isNull(2))null else Message(c.getLong(2),friendId,c.getString(7),false,c.getLong(8),sticker=Stickers.readSnapshot(c,13))
                add(SourceDialogue(c.getString(0),ref,user,assistant,c.getString(4),ImageMemory.observations(db,ref)))
            }
        }}
    }
    internal fun recentSources(db:SQLiteDatabase,friendId:String)=sourceDialogues(db,friendId,0,Long.MAX_VALUE,recentOnly=true)
    private fun recentMessageIds(db:SQLiteDatabase,friendId:String):Set<Long> =
        db.rawQuery("""SELECT t.user_message_id,CASE WHEN COALESCE(ats.deleted,0)=1 THEN NULL ELSE t.assistant_message_id END FROM chat_turns t JOIN messages u ON u.id=t.user_message_id
            $SOURCE_JOINS WHERE $VALID_SOURCE AND t.user_message_id>0 $NOT_RETIRED""",arrayOf(friendId)).use{c->buildSet{
            while(c.moveToNext()){add(c.getLong(0));if(!c.isNull(1))add(c.getLong(1))}
        }}
    internal suspend fun recentSourceCount(friendId:String):Int=read{db->
        db.rawQuery("""SELECT count(*) FROM chat_turns t JOIN messages u ON u.id=t.user_message_id
            $SOURCE_JOINS WHERE $VALID_SOURCE AND t.user_message_id>0 $NOT_RETIRED""",arrayOf(friendId)).use{it.moveToFirst();it.getInt(0)}
    }
    suspend fun recentSources(friendId:String)=read{recentSources(it,friendId)}
    suspend fun sources(friendId:String,after:Long=0,boundary:Long=Long.MAX_VALUE)=read{sources(it,friendId,after,boundary)}
    internal fun sourcesMatch(db:SQLiteDatabase,targets:List<SourceDialogue>):Boolean {
        if(targets.isEmpty())return false
        val current=sources(db,targets.first().source.characterId,targets.minOf{it.source.turnId}-1,targets.maxOf{it.source.turnId}).associateBy{it.source.turnId}
        return targets.all{current[it.source.turnId]==it}
    }
    internal fun sourceValid(db:SQLiteDatabase,ref:SourceRef):Boolean=validSourceOnly(db,ref)
    internal fun evidenceValid(db:SQLiteDatabase,e:MemoryEvidence):Boolean {
        if(e.side !in setOf("user","assistant","image"))return false
        val sideOk=when(e.side){
            "assistant"->validSourceOnly(db,e.source,"assistant")
            else->validSourceOnly(db,e.source,"user")
        }
        return sideOk&&ImageMemory.valid(db,e)
    }
    internal fun cursor(db:SQLiteDatabase,friendId:String)=db.rawQuery("SELECT cursor FROM memory_progress WHERE friend_id=?",arrayOf(friendId)).use{if(it.moveToFirst())it.getLong(0) else 0L}
    suspend fun cursor(friendId:String)=read{cursor(it,friendId)}
    /** An imported cursor has no version stamp, so it only covers untouched original sources. */
    internal suspend fun retireCursorPrefix(role:String,targets:List<SourceDialogue>,rulesVersion:Int,active:()->Boolean):Boolean=tx{db->
        rejectUnless(active(),"CANCELLED")
        val cursor=cursor(db,role)
        if(memoryRules(db).second!=rulesVersion || targets.any{!it.source.coveredByCursor(cursor)} ||
            recentSources(db,role).take(targets.size)!=targets)return@tx false
        for(target in targets)db.execSQL("""INSERT INTO memory_retired(friend_id,source_user_id,source_version,batch_id)
            VALUES(?,?,?,'cursor-retired')""",arrayOf<Any>(role,target.source.turnId,target.source.version))
        rejectUnless(active(),"CANCELLED")
        true
    }
    data class TaskStatus(val state:String="IDLE",val attempt:Int=0,val error:String="")
    suspend fun memoryStatus(friendId:String)=read{db->db.rawQuery("SELECT state,attempt,error FROM memory_batches WHERE friend_id=? ORDER BY rowid DESC LIMIT 1",arrayOf(friendId)).use{if(it.moveToFirst())TaskStatus(it.getString(0),it.getInt(1),if(it.isNull(2))"" else it.getString(2)) else TaskStatus()}}
    internal fun memory(db:SQLiteDatabase,friendId:String,id:String):StoredMemory?=db.rawQuery("SELECT json FROM memory_current WHERE id=? AND friend_id=?",arrayOf(id,friendId)).use{if(it.moveToFirst())StoredMemory.from(JSONObject(it.getString(0))) else null}
    internal fun memories(db:SQLiteDatabase,friendId:String)=db.rawQuery("SELECT json FROM memory_current WHERE friend_id=? ORDER BY id",arrayOf(friendId)).use{c->buildList{while(c.moveToNext())StoredMemory.from(JSONObject(c.getString(0))).let{if(!it.userDeleted)add(it)}}}
    suspend fun memories(friendId:String)=read{memories(it,friendId)}
    internal fun usableMemories(db:SQLiteDatabase,friendId:String,values:List<StoredMemory> = memories(db,friendId),pending:List<Candidate> = candidates(db,friendId)):List<StoredMemory> {
        val disputed=pending.filter{it.valid}.mapNotNull{it.targetId}.toSet()
        val evidenceIds=values.asSequence().flatMap{it.evidence.asSequence()}.map{it.source.turnId}.distinct().toList()
        val revisions=buildMap<Long,Long>{
            // Bound the number of bind arguments on older Android SQLite versions.
            for(ids in evidenceIds.chunked(500)){
                val sql="""SELECT t.user_message_id,t.source_revision FROM chat_turns t $SOURCE_JOINS
                    WHERE $VALID_SOURCE AND t.user_message_id IN (${ids.joinToString{ "?" }})"""
                db.rawQuery(sql,(listOf(friendId)+ids.map(Long::toString)).toTypedArray()).use{c->
                    while(c.moveToNext())put(c.getLong(0),c.getLong(1))
                }
            }
        }
        return values.filter{m->m.friendId==friendId&&m.id !in disputed&&m.valid&&m.life==MemoryLife.ACTIVE&&(m.expiresAt==null||m.expiresAt>System.currentTimeMillis())&&
            (m.manual||m.evidence.isNotEmpty())&&m.evidence.all{e->e.source.characterId==friendId&&e.quote.isNotBlank()&&e.quote in e.snapshot&&revisions[e.source.turnId]==e.source.version&&ImageMemory.valid(db,e)}}
    }
    internal fun usableMemoriesByIds(db:SQLiteDatabase,friendId:String,ids:Collection<String>):Map<String,StoredMemory> {
        val wanted=ids.distinct()
        if(wanted.isEmpty())return emptyMap()
        val values=wanted.mapNotNull{id->memory(db,friendId,id)?.takeIf{!it.userDeleted}}
        if(values.isEmpty())return emptyMap()
        val pending=db.rawQuery("SELECT id,target_id,json FROM memory_candidates WHERE friend_id=? AND resolved=0 AND target_id IN (${wanted.joinToString{"?"}})",
            (listOf(friendId)+wanted).toTypedArray()).use{c->buildList{
            while(c.moveToNext()){
                val j=JSONObject(c.getString(2));val p=StoredMemory.from(j.getJSONObject("proposed"));val target=if(c.isNull(1))null else c.getString(1)
                val valid=j.optBoolean("sourceValid",true)&&p.valid&&(p.expiresAt==null||p.expiresAt>System.currentTimeMillis())&&p.friendId==friendId&&p.evidence.all{it.source.characterId==friendId&&evidenceValid(db,it)}
                add(Candidate(c.getString(0),target,p,if(valid)j.getString("reason") else "来源已编辑、撤回或失效；仅供历史核对，不能注入或采用。",valid,if(j.isNull("targetVersion"))null else j.getInt("targetVersion")))
            }
        }}
        return usableMemories(db,friendId,values,pending).associateBy{it.id}
    }
    internal fun saveMemory(db:SQLiteDatabase,m:StoredMemory){
        val old=memory(db,m.friendId,m.id);rejectUnless(old?.userDeleted!=true,"SOURCE_CHANGED");require(m.version==(old?.version?:0)+1)
        val now=AppServices.companionClock()
        val recall=MemoryForgetting.ensure(db,old?:m,now)
        if(old!=null&&MemoryForgetting.importance(old)!=MemoryForgetting.importance(m))
            MemoryForgetting.put(db,m,MemoryForgetting.reclassify(recall,MemoryForgetting.importance(m),now))
        if(old?.life!=m.life && m.life in setOf(MemoryLife.COMPLETED,MemoryLife.CANCELLED))ContactSchedule.cancelMemory(db,m.friendId,m.id)
        db.insertWithOnConflict("memory_current",null,ContentValues().apply{put("id",m.id);put("friend_id",m.friendId);put("json",m.json().toString());put("version",m.version);put("valid",if(m.valid)1 else 0)},SQLiteDatabase.CONFLICT_REPLACE)
        Diagnostics.event("memory.write.staged",mapOf("character" to m.friendId,"memory" to m.id,"version" to m.version,"text" to Diagnostics.raw(m.text),"valid" to m.valid,"manual" to m.manual,"locked" to m.locked))
    }
    internal suspend fun manualSave(friendId:String,target:MemoryEditTarget?,text:String,category:MemoryCategory,core:Boolean,locked:Boolean,about:MemoryAbout?=null,tags:List<String> = emptyList(),dueDate:String?=null,life:MemoryLife?=null,birthday:String?=null)=tx{db->
        store.memorySummary.requireEditable(friendId)
        require(text.isNotBlank()&&text.length<=8000)
        val old=target?.requireCurrent(memory(db,friendId,target.id))
        require(!category.modern||about!=null);require(old==null||old.category.modern==category.modern){"旧记录本轮不重分类"}
        val due=if(category.modern)MemoryFacets.dueDate(dueDate.orEmpty()) else null
        val annual=birthday?.trim()?.takeIf{it.isNotEmpty()}?.let{MemoryDates.monthDay(it)}
        val value=StoredMemory(old?.id?:"manual-${UUID.randomUUID()}",friendId,category,text,life?:old?.life?:MemoryLife.ACTIVE,core,locked,true,(old?.version?:0)+1,about=about,tags=if(category.modern)MemoryFacets.tags(tags) else emptyList(),dueExpression=due,dueDate=due,dateType=if(birthday==null)old?.dateType else if(annual!=null)"birthday" else null,annualMonthDay=if(birthday==null)old?.annualMonthDay else annual,eventDate=if(birthday==null)old?.eventDate else null,dateExpression=if(birthday==null)old?.dateExpression else annual,createdAt=old?.createdAt?:AppServices.companionClock(),importance=old?.importance)
        saveMemory(db,value);value
    }
    suspend fun setLock(friendId:String,id:String,locked:Boolean)=tx{db->store.memorySummary.requireEditable(friendId);val old=memory(db,friendId,id)?:error("Unknown memory");saveMemory(db,old.copy(locked=locked,version=old.version+1))}
    internal fun candidate(db:SQLiteDatabase,friendId:String,targetId:String?,proposed:StoredMemory,reason:String,id:String){
        check(proposed.friendId==friendId)
        val current=targetId?.let{memory(db,friendId,it)}
        val data=JSONObject().put("proposed",proposed.json()).put("reason",reason).put("sourceValid",proposed.valid&&proposed.evidence.all{it.source.characterId==friendId&&evidenceValid(db,it)}).put("targetVersion",current?.version?:JSONObject.NULL).toString()
        db.insertWithOnConflict("memory_candidates",null,ContentValues().apply{put("id",id);put("friend_id",friendId);if(targetId==null)putNull("target_id") else put("target_id",targetId);put("json",data);put("created",System.currentTimeMillis())},SQLiteDatabase.CONFLICT_IGNORE)
        Diagnostics.event("memory.candidate.staged",mapOf("character" to friendId,"candidate" to id,"target" to targetId,"reason" to Diagnostics.raw(reason),"proposed" to Diagnostics.raw(proposed.text)))
    }
    data class Candidate(val id:String,val targetId:String?,val proposed:StoredMemory,val reason:String,val valid:Boolean=true,val targetVersion:Int?=null)
    internal fun candidates(db:SQLiteDatabase,friendId:String)=db.rawQuery("SELECT id,target_id,json FROM memory_candidates WHERE friend_id=? AND resolved=0 ORDER BY created,id",arrayOf(friendId)).use{c->buildList{while(c.moveToNext()){
        val j=JSONObject(c.getString(2));val p=StoredMemory.from(j.getJSONObject("proposed"));val target=if(c.isNull(1))null else c.getString(1)
        val valid=j.optBoolean("sourceValid",true)&&p.valid&&(p.expiresAt==null||p.expiresAt>System.currentTimeMillis())&&p.friendId==friendId&&p.evidence.all{it.source.characterId==friendId&&evidenceValid(db,it)}
        add(Candidate(c.getString(0),target,p,if(valid)j.getString("reason") else "来源已编辑、撤回或失效；仅供历史核对，不能注入或采用。",valid,if(j.isNull("targetVersion"))null else j.getInt("targetVersion")))
    }}}
    internal fun invalidateCandidate(db:SQLiteDatabase,friendId:String,id:String){
        val raw=db.rawQuery("SELECT json FROM memory_candidates WHERE id=? AND friend_id=?",arrayOf(id,friendId)).use{if(it.moveToFirst())it.getString(0) else return}
        db.update("memory_candidates",ContentValues().apply{put("json",JSONObject(raw).put("sourceValid",false).toString())},"id=? AND friend_id=?",arrayOf(id,friendId))
    }
    suspend fun candidates(friendId:String)=read{candidates(it,friendId)}
    internal fun referenceStamp(db:SQLiteDatabase,friendId:String):String {
        return ReferenceStamp.read(this,db,friendId)
    }
    internal fun referenceCurrent(friendId:String,stamp:String)=ReferenceStamp.current(this,store.readableDatabase,friendId,stamp)
    data class References(val valid:List<PromptReference>,val pending:List<String>,val stamp:String,val at:Long=AppServices.companionClock(),val freshMemoryIds:Set<String> = emptySet())
    suspend fun references(friendId:String,input:String,userMessageId:Long,vectors:Map<String,Double> = emptyMap()):References=tx{db->
        // Expiry can advance while ranking references. Capture the guard first so a
        // reference that expires during assembly cannot inherit an already-expired stamp.
        val now=System.currentTimeMillis()
        val values=memories(db,friendId);val pending=candidates(db,friendId)
        val stamp=ReferenceStamp.read(this,db,friendId,now,values,pending)
        val at=AppServices.companionClock();val memory=reference(db,friendId,input,userMessageId,vectors,at,values,pending)
        References(memory.first,memory.second,stamp,at,memory.third)
    }
    suspend fun resolveCandidate(friendId:String,id:String,accept:Boolean,expectedTargetVersion:Int?=null)=tx{db->
        store.memorySummary.requireEditable(friendId)
        Diagnostics.event("memory.candidate.resolve",mapOf("character" to friendId,"candidate" to id,"accept" to accept,"expected_version" to expectedTargetVersion))
        val value=candidates(db,friendId).firstOrNull{it.id==id}?:error("Unknown candidate")
        if(accept){
            rejectUnless(value.valid&&value.proposed.evidence.all{it.source.characterId==friendId&&evidenceValid(db,it)},"CANDIDATE_SOURCE_INVALID")
            val old=value.targetId?.let{memory(db,friendId,it)}
            rejectUnless(value.targetId==null||old!=null&&old.version==(expectedTargetVersion?:value.targetVersion),"SOURCE_CHANGED")
            val accepted=value.proposed.copy(id=old?.id?:"manual-${UUID.randomUUID()}",version=(old?.version?:0)+1,manual=true,locked=old?.locked?:true,valid=true)
            if(accepted.life==MemoryLife.RETRACTED){
                if(old!=null)deleteMemory(db,old)
            }else saveMemory(db,accepted)
        }
        db.update("memory_candidates",ContentValues().apply{put("resolved",1)},"id=? AND friend_id=?",arrayOf(id,friendId))
    }
    suspend fun reference(friendId:String,input:String,userMessageId:Long):Pair<List<PromptReference>,List<String>> = tx{db->reference(db,friendId,input,userMessageId).let{it.first to it.second}}
    /**
     * Read-only proactive retrieval: same usable/core/recall/association/retained selection as chat,
     * but never creates recall-state rows, reference-history snapshots or candidate injections.
     */
    internal fun proactiveReferences(db:SQLiteDatabase,friendId:String,query:String,vectors:Map<String,Double> = emptyMap(),at:Long=AppServices.companionClock(),boundMemoryId:String?=null):List<PromptReference> {
        val values=usableMemories(db,friendId,memories(db,friendId))
        val meta=MemoryForgetting.recallMeta(db,friendId,values,at,ensure=false)
        val clarity=meta.clarities;val lastRecalledAt=meta.lastRecalledAt
        fun body(m:StoredMemory)=MemoryForgetting.text(m,clarity.getValue(m.id)){describe(m)}
        fun available(m:StoredMemory)=clarity.getValue(m.id)>=20 && body(m).isNotBlank()
        val bound=boundMemoryId?.let{id->values.firstOrNull{it.id==id}}
        val core=MemoryForgetting.coreReadOnly(this,db,friendId,values,clarity).mapNotNull{m->
            val text=if(m.id==boundMemoryId)body(m).ifBlank{m.text} else body(m)
            if(text.isBlank())null else PromptReference("核心记忆 ${m.id}@${m.version}",text,
                mandatory=m.id==boundMemoryId||m.manual&&m.core,memoryId=m.id,related=false,
                sources=m.evidence.map{it.source}.toSet(),priority=if(m.id==boundMemoryId||m.manual&&m.core)3.0 else 2.0)
        }
        val rules=memoryRules(db).first
        val limit=if(rules.adaptiveContext)minOf(rules.relatedCount,AdaptiveContext.MAX_AUTO_REFERENCES)else rules.relatedCount
        val graph=MemoryAssociations(this)
        val coreIds=core.map{it.memoryId}.toSet()
        val recalled=MemoryRecall.select(friendId,query,values.map{it.copy(core=it.id in coreIds)},graph.verified(db,friendId,values),limit,vectors,
            minDirect=AdaptiveContext.MIN_RELEVANCE,lastRecalledAt=lastRecalledAt,now=at,associationSlots=MemoryRecall.ASSOCIATION_SLOTS,available=::available).map{hit->
            val m=hit.memory
            PromptReference("${if(hit.via==null)"关键词记忆" else "关联记忆"} ${m.id}@${m.version}",body(m),m.id==boundMemoryId,m.id,true,m.evidence.map{it.source}.toSet(),hit.score,associated=hit.via!=null)
        }
        val categorized=MemoryReferenceHistory.retainCategorized(db,friendId,recentMessageIds(db,friendId))
        val eligibleWritten=categorized.writtenIds.mapNotNull{id->values.firstOrNull{it.id==id&&available(it)}}.distinctBy{it.id}
        val eligibleWrittenIds=eligibleWritten.map{it.id}.filterNot{it in coreIds}.toSet()
        val (adjustedRecalled,slots)=planRetainedSlots(recalled,limit,eligibleWrittenIds,coreIds)
        val alreadyNow=(core+adjustedRecalled).map{it.memoryId}.toSet()
        fun pick(ids:List<String>,excluded:Set<String> = emptySet())=ids.mapNotNull{id->values.firstOrNull{it.id==id&&it.id !in alreadyNow&&it.id !in excluded&&available(it)}}.distinctBy{it.id}
        val written=pick(eligibleWritten.map{it.id}).take(slots).map{
            PromptReference("近期原话引用的记忆 ${it.id}@${it.version}",body(it),it.id==boundMemoryId,it.id,true,it.evidence.map{e->e.source}.toSet(),0.25,recentWritten=true)
        }
        val selectedWritten=written.map{it.memoryId}.toSet()
        val retained=pick(categorized.recalledIds,selectedWritten).take((slots-written.size).coerceAtLeast(0)).map{
            PromptReference("近期原话引用的记忆 ${it.id}@${it.version}",body(it),it.id==boundMemoryId,it.id,true,it.evidence.map{e->e.source}.toSet(),0.2)
        }
        var related=(adjustedRecalled+written+retained).distinctBy{it.memoryId}
        if(rules.adaptiveContext){
            var room=AdaptiveContext.MAX_AUTO_REFERENCE_TOKENS
            related=related.filter{ref->val cost=AdaptiveContext.cost(ref);if(cost<=room){room-=cost;true}else false}
        }
        val result=(core+related).toMutableList()
        if(bound!=null && result.none{it.memoryId==bound.id}){
            val text=body(bound).ifBlank{bound.text}
            if(text.isNotBlank())result.add(0,PromptReference("核心记忆 ${bound.id}@${bound.version}",text,true,bound.id,false,bound.evidence.map{it.source}.toSet(),3.0))
        }
        return result
    }
    /** 自适应模式专用：在最终选中之后再记录有效引用。 */
    suspend fun recordReferences(friendId:String,userMessageId:Long,ids:List<String>) = tx{db->
        if(ids.isNotEmpty())MemoryReferenceHistory.snapshot(db,friendId,userMessageId,ids)
    }
    private fun reference(db:SQLiteDatabase,friendId:String,input:String,userMessageId:Long,vectors:Map<String,Double> = emptyMap(),at:Long=AppServices.companionClock(),all:List<StoredMemory> = memories(db,friendId),pending:List<Candidate> = candidates(db,friendId)):Triple<List<PromptReference>,List<String>,Set<String>> {
        val values=usableMemories(db,friendId,all,pending)
        val (clarity,lastRecalledAt)=MemoryForgetting.recallMeta(db,friendId,values,at,ensure=true)
        fun body(m:StoredMemory)=MemoryForgetting.text(m,clarity.getValue(m.id)){describe(m)}
        fun available(m:StoredMemory)=clarity.getValue(m.id)>=20 && body(m).isNotBlank()
        val core=MemoryForgetting.core(this,db,friendId,values,clarity).map{PromptReference("核心记忆 ${it.id}@${it.version}",body(it),true,it.id,sources=it.evidence.map{e->e.source}.toSet())}
        val rules=memoryRules(db).first
        val limit=if(rules.adaptiveContext)minOf(rules.relatedCount,AdaptiveContext.MAX_AUTO_REFERENCES)else rules.relatedCount
        val graph=MemoryAssociations(this)
        val coreIds=core.map{it.memoryId}.toSet()
        val recalled=MemoryRecall.select(friendId,input,values.map{it.copy(core=it.id in coreIds)},graph.verified(db,friendId,values),limit,vectors,
            minDirect=AdaptiveContext.MIN_RELEVANCE,lastRecalledAt=lastRecalledAt,now=at,associationSlots=MemoryRecall.ASSOCIATION_SLOTS,available=::available).map{hit->
            val m=hit.memory
            PromptReference("${if(hit.via==null)"关键词记忆" else "关联记忆"} ${m.id}@${m.version}",body(m),false,m.id,true,m.evidence.map{it.source}.toSet(),hit.score,associated=hit.via!=null)
        }
        val categorized=MemoryReferenceHistory.retainCategorized(db,friendId,recentMessageIds(db,friendId))
        val eligibleWritten=categorized.writtenIds.mapNotNull{id->values.firstOrNull{it.id==id&&available(it)}}.distinctBy{it.id}
        val eligibleWrittenIds=eligibleWritten.map{it.id}.filterNot{it in coreIds}.toSet()
        val (adjustedRecalled,slots)=planRetainedSlots(recalled,limit,eligibleWrittenIds,coreIds)
        val alreadyNow=(core+adjustedRecalled).map{it.memoryId}.toSet()
        fun pick(ids:List<String>,excluded:Set<String> = emptySet())=ids.mapNotNull{id->values.firstOrNull{it.id==id&&it.id !in alreadyNow&&it.id !in excluded&&available(it)}}.distinctBy{it.id}
        val written=pick(eligibleWritten.map{it.id}).take(slots).map{
            PromptReference("近期原话引用的记忆 ${it.id}@${it.version}",body(it),false,it.id,true,it.evidence.map{e->e.source}.toSet(),0.25,recentWritten=true)
        }
        val selectedWritten=written.map{it.memoryId}.toSet()
        val retained=pick(categorized.recalledIds,selectedWritten).take((slots-written.size).coerceAtLeast(0)).map{
            PromptReference("近期原话引用的记忆 ${it.id}@${it.version}",body(it),false,it.id,true,it.evidence.map{e->e.source}.toSet(),0.2)
        }
        // 自适应模式下只记录最终选中的有效引用（由调用方在 AdaptiveContext.references 之后补记），不把未入选条目算进近期引用历史。
        if(!rules.adaptiveContext)MemoryReferenceHistory.snapshot(db,friendId,userMessageId,adjustedRecalled.map{it.memoryId})
        val choices=pending.filter{it.valid}.filter{candidate->
            val seen=db.rawQuery("SELECT user_message_id FROM candidate_injections WHERE candidate_id=?",arrayOf(candidate.id)).use{c->buildList{while(c.moveToNext())add(c.getLong(0))}}
            seen.size<3||userMessageId in seen||keywordScore(input,candidate.proposed.text+" "+candidate.proposed.tags.joinToString(" "))>0
        }.take(3)
        var remaining=500
        val selected=choices.filter{val cost=ConservativeTokens.tokens(it.proposed.text)+32;if(cost<=remaining){remaining-=cost;true}else false}
        selected.forEach{c->db.insertWithOnConflict("candidate_injections",null,ContentValues().apply{put("candidate_id",c.id);put("user_message_id",userMessageId);put("friend_id",friendId)},SQLiteDatabase.CONFLICT_IGNORE)}
        return Triple(core+adjustedRecalled+written+retained,selected.map{"候选 ${it.id}（${it.reason}）：${describe(it.proposed)}"},adjustedRecalled.map{it.memoryId}.toSet())
    }
    internal fun describe(m:StoredMemory)=buildString{append(MemoryFacets.categoryLabel(m)+"：${MemoryDates.display(m.text,m.eventDate)}");m.annualMonthDay?.let{append("\n年度生日：$it（不推测出生年份）")};if(m.tags.isNotEmpty())append("\n主题："+m.tags.joinToString("、"));m.dueDate?.let{append("\n到期提醒：$it；到期不等于已完成，当前状态${m.life}。")} ;m.eventDate?.let{append("\n明确事件日期：$it")};if(m.eventDate==null&&m.dateExpression!=null)append("\n事件日期未明确，原表达：${m.dateExpression}");if(m.manual)append("\n用户手动确认。") else append("\n来源："+m.evidence.joinToString{ "${it.source.turnId}@${it.source.version}(${it.side})" })}
    companion object {
        private val sharedRevokes=java.util.concurrent.ConcurrentHashMap<String,RevokeEpochs>()
        private fun revokeEpochsFor(database:String)=sharedRevokes.getOrPut(database){RevokeEpochs()}
        internal const val SOURCE_JOINS = """LEFT JOIN message_state us ON us.message_id=t.user_message_id
            LEFT JOIN message_state ats ON ats.message_id=t.assistant_message_id"""
        internal const val VALID_SOURCE = """t.friend_id=? AND t.state IN ('COMPLETED','SUPERSEDED')
            AND COALESCE(us.deleted,0)=0
            AND NOT EXISTS(SELECT 1 FROM companion_blocks b WHERE b.role=t.friend_id AND b.source_id=t.user_message_id)"""
        private const val NOT_RETIRED = """AND NOT EXISTS(SELECT 1 FROM memory_retired r WHERE r.friend_id=t.friend_id
            AND r.source_user_id=t.user_message_id AND r.source_version=t.source_revision)"""

        internal fun validSourceOnly(db:SQLiteDatabase,ref:SourceRef,side:String="user"):Boolean {
            if(!CompanionRepository.aiAllowed(db,ref.characterId,ref.turnId))return false
            val messageFilter=when(side){
                "assistant"->"t.assistant_message_id IS NOT NULL AND COALESCE(ats.deleted,0)=0"
                "user","image"->"COALESCE(us.deleted,0)=0"
                else->return false
            }
            return db.rawQuery("SELECT 1 FROM chat_turns t LEFT JOIN message_state us ON us.message_id=t.user_message_id LEFT JOIN message_state ats ON ats.message_id=t.assistant_message_id WHERE t.friend_id=? AND t.user_message_id=? AND t.source_revision=? AND t.state IN ('COMPLETED','SUPERSEDED') AND $messageFilter",arrayOf(ref.characterId,ref.turnId.toString(),ref.version.toString())).use{it.moveToFirst()}
        }
        private val keywordPattern = Regex("[a-z0-9]{2,}|[\\p{sc=Han}]{2,}")
        fun keywordScore(query:String,text:String):Int {
            val q=query.lowercase();val t=text.lowercase();val tokens=keywordPattern.findAll(q).flatMap{m->if(m.value.first().code>127)m.value.windowed(2).asSequence() else sequenceOf(m.value)}.toSet()
            return tokens.count{it in t}
        }
    }
}
