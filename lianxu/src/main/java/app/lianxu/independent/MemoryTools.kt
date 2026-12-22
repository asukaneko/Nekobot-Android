package app.lianxu.independent

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import com.google.gson.Gson
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.currentCoroutineContext
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant

private fun guardedGuide(text:String,tools:Set<String>)=
    WireMessage("system",text,toolInstructions=listOf(ToolInstruction(0,text,tools)))

internal fun initialToolMessages(request:TextChatRequest,userMessageId:Long,stickerGuide:String?,writeGuide:WireMessage?):List<WireMessage> {
    if(stickerGuide==null && writeGuide==null)return request.messages
    return request.messages.toMutableList().apply{
        if(stickerGuide!=null){
            val head=first()
            check(head.role=="system")
            this[0]=head.copy(content=head.content+stickerGuide,toolInstructions=head.toolInstructions+
                ToolInstruction(head.content.length,stickerGuide,setOf(SendSticker.NAME)))
        }
        if(writeGuide!=null){
            // 编号说明进入顶部动态区，贴着其他参考资料，绝不挤进历史/连发与当前用户之间。
            add(CompanionPrompt.dynamicInsertIndex(this),writeGuide)
        }
    }
}

/** Kept outside the large tool loop so the host D8 never shares a boolean spill slot with an object. */
private fun applyRecordOutcome(callName:String,output:Map<String,Any>,messages:MutableList<WireMessage>,failedRecords:MutableSet<Int>){
    if(callName!=CompanionRecord.NAME)return
    val success=output["success"]
    if(success==true){
        val resolved=RecordRetryContext.resolve(messages,failedRecords,true)
        messages.clear();messages.addAll(resolved);failedRecords.clear()
    }
    if(success==false)failedRecords.add(messages.size)
}

internal fun estimatedToolReserve(schema:String,recall:Boolean,stickerGuide:String?):Int =
    ConservativeTokens.tokens(schema) + (if(recall) ConservativeTokens.tokens(CompanionRecallBudget.QUERY_RULES) else 0) +
        (stickerGuide?.let{ConservativeTokens.tokens(it)-ConservativeTokens.tokens("")} ?: 0) + 768

private const val PARALLEL_STICKER_RETRY_LIMIT=3
/** 一轮聊天里角色最多能自己发几次查资料：够补查和读原文，也不会把这一轮拖成死循环。 */
internal const val RESEARCH_CALL_LIMIT=3
/** The decoded prose written immediately before the last valid memory-write tool hop. */
internal data class MemoryWriteLead(val text:String,val activityId:String)

private val MEMORY_PARAM_ERROR_CODES = setOf("invalid_arguments","FORMAT","EVIDENCE","USER_EVIDENCE","DATE_EVIDENCE","UNKNOWN_TARGET")
/**
 * A failed add/update whose own arguments failed field validation is an internal retry, never the final receipt.
 * DATE_EVIDENCE can early-return with only [detail], while the other validation codes carry explicit [problems].
 */
internal fun isMemoryParameterErrorWrite(callName:String,arguments:String,retracts:Boolean,output:Map<String,Any>):Boolean {
    if(callName!="agent_memory_update"||retracts||output["success"]!=false)return false
    val errorCode=output["error"] as? String ?: return false
    if(errorCode !in MEMORY_PARAM_ERROR_CODES)return false
    val hasProblems=(output["problems"] as? List<*>)?.isNotEmpty()==true
    val dateDetail=errorCode=="DATE_EVIDENCE"&&(output["detail"] as? String)?.isNotBlank()==true
    if(!hasProblems&&!dateDetail)return false
    return runCatching{JSONObject(arguments).optString("op")}.getOrNull() in setOf("add","update")
}

/** 暂存时就把这次操作真正的归宿告诉模型，免得“待确认”被当成“已经记住”。 */
internal enum class MemoryStagePlan(val note:String){
    WRITE("最终回复保存时写入；失败或取消不会改动原记忆"),
    PENDING("这条先记为待确认，回复保存后等你确认；确认之前不算已经记住"),
    RETRACT("最终回复保存时从记忆里撤掉这条，原聊天保留；失败或取消不会改动原记忆"),
    UPDATE("最终回复保存时更新这条状态；失败或取消不会改动原记忆")
}
/** 回复事务会不会把这条暂存直接写成记忆：锁定、人工保护、带疑点和已失效的旧记忆都先交给人确认。 */
internal fun memoryStageWritesDirectly(op:String,locked:Boolean,manual:Boolean,doubt:String,life:MemoryLife?)=
    op in setOf("add","update")&&!locked&&!manual&&doubt.isBlank()&&(life==null||life==MemoryLife.ACTIVE)
internal fun memoryStagePlan(op:String,locked:Boolean,manual:Boolean,doubt:String,life:MemoryLife?):MemoryStagePlan=when{
    memoryStageWritesDirectly(op,locked,manual,doubt,life)->MemoryStagePlan.WRITE
    op in setOf("add","update")||locked||manual||doubt.isNotBlank()->MemoryStagePlan.PENDING
    op=="retract"->MemoryStagePlan.RETRACT
    else->MemoryStagePlan.UPDATE
}

/** 回复事务真的把这批写入写下去，才算表情、语音这些动作可以接着发；交给人确认的写入不算。 */
internal fun successfulStickerSideEffect(name:String,output:Map<String,Any>):Boolean =
    output["success"]==true && (name=="agent_memory_update" && output["pending_confirmation"]!=true ||
        name==AppointmentTool.NAME && "appointments" !in output)

/** The memory-write tool schema; the recall hint is only useful when a recall tool is actually offered. */
internal fun memoryWriteToolDefinition(includeRecallHint:Boolean=true):Map<String,Any> {
    fun field(type:String,description:String)=mapOf("type" to type,"description" to description)
    val base="依据可见的用户原话写记忆，随回复提交，保留人工保护。先对照已有记忆和 M 编号，相同就跳过，有变化用原编号 update，新增事实用 add。"
    val hint=if(includeRecallHint)"拿不准是否记过，先查记忆。" else ""
    val tail="把要记住的用户原话逐字填进 quote（当前句或前面可见的用户原话均可），系统会自动匹配来源并按该句发送时间与时区计算相对日期。"
    return mapOf("type" to "function","function" to mapOf("name" to "agent_memory_update","description" to base+hint+tail,
        "parameters" to mapOf("type" to "object","properties" to mapOf(
            "op" to mapOf("type" to "string","enum" to listOf("add","update","cancel","complete","retract")),
            "target" to field("string","已有记忆或待确认的M编号；add不填"),"content" to field("string","仅概括所引用户事实"),
            "quote" to field("string","逐字引用要记住的用户原话（当前句或前面可见的用户原话），默认当前整句；日期事实须含完整时间词，不绑定无关日期"),
            "category" to mapOf("type" to "string","enum" to MemoryCategory.entries.filter{it.modern}.map{it.name},
                "description" to "STATE_FACT：现状事实与日常习惯；PREFERENCE_BOUNDARY：偏好与边界；EXPERIENCE_MEMORY：经历与回忆；COMMITMENT_OPEN：约定与未竟事项"),
            "about" to mapOf("type" to "string","enum" to MemoryAbout.entries.map{it.name}),
            "importance" to mapOf("type" to "string","enum" to MemoryImportance.entries.map{it.name}),"gist" to field("string","40字内的大意，不带数字、地名和原句细节"),"trace" to field("string","8字内印象"),
            "evidence" to mapOf("type" to "array","items" to mapOf("type" to "string","description" to "通常不填，系统按 quote 自动定位可见用户原话；仅兼容显式 S 编号"),"maxItems" to 1),
            "time_text" to field("string","有时间词时逐字引用所选用户原话；不确定可留空，不猜日期"),"date_type" to mapOf("type" to "string","enum" to listOf("day","habit","birthday"),"description" to "生日不猜年份；habit仅用于无具体日期的习惯"),
            "tags" to mapOf("type" to "array","items" to mapOf("type" to "string")),"doubt" to field("string","仍拿不准时填写理由，不能伪装成已确定事实")),"required" to listOf("op"))))
}

/** Adapts our optional recall tools and FusedMemoryWriter to Lianxu's source/version transactions. */
internal class MemoryTools(private val repo:ProcessingRepository,private val turn:ChatTurn,private val input:String,
    private val initial:ProcessingRepository.References,private val allowWrite:Boolean=true,private val memoryVectors:MemoryVectorIndex?=null,private val queryCache:QueryEmbeddingCache?=null,private val relationEnabled:Boolean=false,private val recordTool:(suspend(String)->Map<String,Any>)?=null,private val recordNeedsExperience:Boolean=false,private val contactChanged:(suspend()->Unit)?=null,private val contactTime:Long=0,private val contactZone:java.time.ZoneId=java.time.ZoneId.systemDefault(),private val contactScheduling:Boolean=true,private val contactPolicyVersion:Long?=null,private val voiceEligibility:()->VoiceEligibility={VoiceEligibility(reason=VoiceReason.SERVICE_NOT_READY)},private val stickerOffer:StickerCandidates?=null,private val researchTargets:()->List<ResearchTarget> = { emptyList() },private val research:(suspend (String,ResearchTarget,ResearchReadPlan?)->ResearchInlineResult)?=null,
    private val startRecallRevokeEpoch:Long=repo.recallRevokeEpoch(),private val startWriteRevokeEpoch:Long=repo.writeRevokeEpoch(),private val voiceDirector:()->VoiceDirectorConfig={VoiceDirectorConfig()},private val hopShown:suspend()->Boolean={false},private val active:()->Boolean) {
    private var contactAttempts=0
    private var recordAttempts=0
    /** Staged memory capsules whose candidates a later control in the same turn discards. */
    val relationSeen=mutableSetOf<Long>()
    private val relationQueries=mutableSetOf<String>()
    private var relationCalls=0
    private val recallAt=initial.at
    private val recalled=linkedMapOf<String,RecallSource>()
    private val deliveredMemories=mutableSetOf<String>()
    private val clarities=mutableMapOf<String,Double>()
    private val recallContent=RecallContentCapture(repo,turn.friendId)
    private fun remembered(db:SQLiteDatabase,m:StoredMemory):String {
        val clarity=clarities.getOrPut(m.id){MemoryForgetting.state(db,m,recallAt).clarity(recallAt)}
        return MemoryForgetting.text(m,clarity){repo.describe(m)}
    }
    private suspend fun searchRelation(args:JSONObject):Map<String,Any> {
        if(!relationQueries.add(canonicalJson(args)))return mapOf("success" to true,"status" to "duplicate_query","query_duplicate" to true,
            "note" to "这条查询本轮已经查过，没有重复查；可以换个说法或时间范围再看看。")
        if(relationCalls>=RelationshipRecall.LIMIT){Diagnostics.event("relation.recall.quota",mapOf("count" to relationCalls));return mapOf("status" to "quota_exhausted")}
        relationCalls++
        return try{repo.read{db->
            val repository=CompanionRepository(repo.store);val view=repository.relationship(db,turn.friendId)
            val now=AppServices.companionClock();val terms=recallSearchTerms(args.optString("query"));val kind=args.optString("kind","全部")
            val min=args.optLong("days_ago_min",0).coerceAtLeast(0);val max=args.optLong("days_ago_max",RelationshipRecall.SEARCH_DAYS).coerceAtLeast(min)

            val content=RelationshipRecall.resolver(repo,db,turn.friendId,now)
            val events=mutableListOf<Map<String,Any>>()
            for(row in view.inputs.sortedByDescending{it.at}){

                if(!RelationshipRecall.matches(row,view.state,kind))continue
                if((now-row.at)/RelationshipProjector.DAY !in min..max||!repository.refCurrent(db,row.source)||!CompanionRepository.aiAllowed(db,turn.friendId,row.source.turnId))continue
                val text=db.rawQuery("SELECT body FROM messages WHERE friend_id=? AND id=?",arrayOf(turn.friendId,row.source.turnId.toString())).use{if(it.moveToFirst())it.getString(0)else ""}
                if(terms.isNotEmpty()&&terms.none{it in text.lowercase()})continue
                val rememberedContent=content(row.source);if(rememberedContent.isBlank())continue
                val event=RelationshipRecall.event(row,view.state,rememberedContent)
                if(gson.toJson(events+listOf(event)).length>RelationshipRecall.SEARCH_CHARS)break
                events.add(event)
                if(events.size>=args.optInt("limit",RelationshipRecall.SEARCH_LIMIT).coerceIn(1,RelationshipRecall.SEARCH_LIMIT))break
            }
            mapOf("status" to "ok","events" to events,"note" to "只列仍记着的事；没列出的不要假装记得")
        }}catch(e:kotlinx.coroutines.CancellationException){throw e}catch(e:Exception){Diagnostics.event("relation.recall.failed",mapOf("code" to e.javaClass.simpleName));mapOf("status" to "error")}
    }
    internal var completedReads:Int=0;private set
    private data class Target(val id:String,val version:Int,val candidate:String?=null)
    private val stagedMemories=mutableMapOf<String,String>()
    private var nextAlias=1
    private val targets=linkedMapOf<String,Target>()
    private val gson=Gson()
    private var writeEvidence=emptyMap<String,MemoryEvidence>()
    private var writeSourceAllowed=true
    private var writeRevoked=false
    private fun validWriteEvidence(db:SQLiteDatabase):List<MemoryEvidence> {
        rejectUnless(CompanionRepository.aiAllowed(db,turn.friendId,turn.userMessageId),"SOURCE_CHANGED")
        val current=db.rawQuery("SELECT t.source_revision,t.source_zone,m.created,m.body FROM chat_turns t JOIN messages m ON m.id=t.user_message_id LEFT JOIN message_state s ON s.message_id=m.id WHERE t.id=? AND t.friend_id=? AND t.user_message_id=? AND m.mine=1 AND COALESCE(s.deleted,0)=0",arrayOf(turn.id,turn.friendId,turn.userMessageId.toString())).use{c->
            rejectUnless(c.moveToFirst()&&c.getString(3)==input,"SOURCE_CHANGED")
            MemoryEvidence(SourceRef(turn.friendId,turn.userMessageId,c.getLong(0)),"user",input,input,c.getLong(2),c.getString(1))
        }
        return (listOf(current)+repo.recentSources(db,turn.friendId).map{s->MemoryEvidence(s.source,"user",s.user.text,s.user.text,s.user.created,s.zone)}).distinctBy{it.source}
    }
    private val stageKey="memory-tools:${turn.id}:${turn.attempt}"
    private val usageKey="memory-recall-usage:${turn.id}"
    private fun pref(key:String)=repo.store.readableDatabase.rawQuery("SELECT value FROM preferences WHERE key=?",arrayOf(key)).use{if(it.moveToFirst())it.getString(0) else null}
    private fun savePref(key:String,value:String){repo.store.writableDatabase.insertWithOnConflict("preferences",null,ContentValues().apply{put("key",key);put("value",value)},SQLiteDatabase.CONFLICT_REPLACE)}
    private val rulesState=repo.memoryRules(repo.store.readableDatabase)
    private val rules=rulesState.first
    private fun liveRules()=repo.memoryRules(repo.store.readableDatabase).first
    // Tool switches are checked live (off is immediate, on never expands an already-started turn).
    // The revoke epoch survives off→on so work begun before the close cannot be revived.
    private fun recallCurrent()=active()&&rules.proactiveRecall&&liveRules().proactiveRecall&&repo.recallRevokeEpoch()==startRecallRevokeEpoch
    private fun writeCurrent()=active()&&rules.immediateWrite&&liveRules().immediateWrite&&allowWrite&&repo.writeRevokeEpoch()==startWriteRevokeEpoch
    private fun authorized(write:Boolean=false):Boolean = if(write) writeCurrent() else recallCurrent()
    private fun rulesCoreDigest(value:MemoryRules)=stableDigest(gson.toJson(value.copy(proactiveRecall=false,immediateWrite=false)))
    private val budget=CompanionRecallBudget({CompanionRecallSettings(rules.recallRounds,rules.recallTokens,rules.recallPerCall)}, {pref(usageKey)}, {savePref(usageKey,it)},adaptive=true)
    private val reader=object:AgentRecallReader {
        override suspend fun isAvailable(sessionId:String)=sessionId==turn.friendId&&authorized()
        override suspend fun searchRecall(sessionId:String,terms:List<String>,limit:Int):List<AgentRecallCandidate>{
            val scores=memoryVectors?.scores(sessionId,terms.firstOrNull().orEmpty(),queryCache).orEmpty()
            return (repo.read{db->
            repo.usableMemories(db,sessionId).filter{m->terms.any{it in (m.text+" "+m.tags.joinToString(" ")+" "+m.eventDate.orEmpty()).lowercase()}||(scores["${m.id}@${m.version}"]?:0.0)>=AdaptiveContext.MIN_RELEVANCE}
                .map{m->val body=remembered(db,m);AgentRecallCandidate(m.id,"companion_memory",if(clarities.getValue(m.id)>60)m.category.label else "",body,if(clarities.getValue(m.id)>60)m.tags else emptyList(),sessionId,startMessageId=if(clarities.getValue(m.id)>60)m.evidence.firstOrNull()?.source?.turnId?.toString()else null,startedAt=if(clarities.getValue(m.id)>60)m.eventDate else null,current=true,vectorScore=(scores["${m.id}@${m.version}"]?:0.0).toFloat(),displayVersion=m.version,displayMode=if(clarities.getValue(m.id)>60)"full"else if(clarities.getValue(m.id)>=20)"gist"else"trace")}
                .filter{it.content.isNotBlank()}
                .sortedWith(compareByDescending<AgentRecallCandidate>{recallScore(it,terms)}.thenBy{it.id}).take(limit)
        }+CompanionRepository(repo.store).recall(sessionId,terms,limit)).sortedWith(compareByDescending<AgentRecallCandidate>{recallScore(it,terms)}.thenBy{it.id}).take(limit)
        }
        override suspend fun searchHistory(sessionId:String,terms:List<String>,limit:Int)=repo.read{db->recallReadSnapshot(db){
            val versions=db.rawQuery("SELECT m.id,COALESCE(s.revision,1) FROM messages m LEFT JOIN message_state s ON s.message_id=m.id WHERE m.friend_id=?",arrayOf(sessionId)).use{c->buildMap{while(c.moveToNext())put(c.getLong(0),c.getInt(1))}}
            repo.sources(db,sessionId).flatMap{it.messages}
                .filter{m->terms.any{it in m.searchText.lowercase()}}.sortedWith(compareByDescending<Message>{m->terms.sumOf{if(it in m.searchText.lowercase())it.length.coerceAtMost(8) else 0}}.thenByDescending{it.created})
                .take(limit).map{m->history(m).copy(displayVersion=versions[m.id])}
        }}
        override suspend fun readHistory(sessionId:String,anchorMessageId:String,before:Int,after:Int):List<AgentHistoryMessage>{
            val rows=repo.sources(sessionId).flatMap{it.messages};val index=rows.indexOfFirst{it.id.toString()==anchorMessageId}
            if(index<0)return emptyList();return rows.subList((index-before).coerceAtLeast(0),(index+after+1).coerceAtMost(rows.size)).map(::history)
        }
    }
    private fun history(m:Message)=AgentHistoryMessage(m.id.toString(),if(m.mine)"user" else "assistant",m.searchText,Instant.ofEpochMilli(m.created).toString())
    private val recall=AgentRecallToolHandler(turn.friendId,reader,true)
    private fun register(id:String,version:Int,candidate:String?=null):String {
        targets.entries.firstOrNull{it.value==Target(id,version,candidate)}?.let{return it.key}
        return "M${nextAlias++}".also{targets[it]=Target(id,version,candidate)}
    }
    /** Legacy receipts may still carry recoveredWrites; new turns rely on the explicit parameter-error marker. */
    internal fun recoveredWrites():Map<String,String> = emptyMap()
    private fun writeDefinition(includeRecallHint:Boolean=true):Map<String,Any> = memoryWriteToolDefinition(includeRecallHint)
    suspend fun run(config:ModelConfig,key:String,request:TextChatRequest,client:TextChatClient,onResponseStart:(suspend()->Unit)?=null,onEvent:(suspend(TextStreamEvent)->Unit)?=null,onToolActivity:(suspend(ChatToolActivity)->Unit)?=null):TextChatResult = runLoop(config,key,request,client,onResponseStart,onEvent,onToolActivity)
    /** A rejected structured candidate cannot leave writes for the next candidate to commit. */
    suspend fun discardCandidate()=repo.tx{db->db.delete("preferences","key=?",arrayOf(stageKey));Unit}
    var orderedReply: OrderedChatReply.Parsed? = null
        private set
    var spokenReply: RequestedVoiceReply? = null
        private set

    var selectedSticker:StickerSnapshot?=null
        private set
    var stickerFallbackAllowed:Boolean=false
        private set
    private val stickerGuide=stickerOffer?.guide

    private fun definitions(target:VoiceTarget?=voiceEligibility().target,sources:List<ResearchTarget> = researchTargets()):List<Map<String,Any>> {
        val live=liveRules()
        val director=voiceDirector()
        return listOfNotNull(SendSticker.definition(target != null, director).takeIf { stickerOffer!=null && selectedSticker==null },ResearchRuntime.definition(sources).takeIf{research!=null && researchCalls<RESEARCH_CALL_LIMIT})+(if(target!=null)listOf(OrderedChatReply.definition(director, withStickers = stickerOffer != null && selectedSticker == null))else emptyList())+(if(contactScheduling&&contactChanged!=null)listOf(AppointmentTool.definition)else emptyList())+(if(recordTool!=null)listOf(CompanionRecord.definition(turn.userMessageId,recordNeedsExperience))else emptyList())+(if(recallCurrent())buildAgentRecallToolDefinitions(true) else emptyList())+(if(writeCurrent()&&writeSourceAllowed)listOf(writeDefinition()) else emptyList())
    }
    internal fun reservedTokens():Int {
        val offered=definitions()+(if(relationEnabled)listOf(RelationshipRecall.definition)else emptyList())
        return if(offered.isEmpty()) 0 else estimatedToolReserve(gson.toJson(offered),rules.proactiveRecall&&liveRules().proactiveRecall,stickerGuide)
    }
    /** Read-only planning, before any model/tool execution. Same messages and cost as the first send. */
    internal suspend fun initialCapacityFailure(config:ModelConfig,request:TextChatRequest):ChatFailure? {
        if(noTools())return null
        val initialMessages=initialMessages(request)
        if(noTools())return null
        val offered=definitions()+(if(relationEnabled)listOf(RelationshipRecall.definition)else emptyList())
        val outgoing=CompanionPrompt.forSend(request.copy(messages=initialMessages),offered)
        return if(requestCost(outgoing,offered)>=config.contextTokens)ChatFailure.CONTEXT_CAPACITY else null
    }
    internal var writeLead:MemoryWriteLead?=null
        private set
    internal var sameHopLead:MemoryWriteLead?=null
        private set
    var researchUsed=false
        private set
    /** 这一轮已经真的查过几次；查满上限就不再提供这个工具。 */
    private var researchCalls=0
    /** 这一轮真实查到的结果：回复提交时挂到那条回话上，没有回话就随收尾一并收掉。 */
    internal val researchJournal=ResearchInlineJournal()
    /** 同轮联网结果只走工具消息,不再保留系统背景便签。 */
    private fun noTools(eligibility:VoiceEligibility=voiceEligibility()):Boolean {
        val live=liveRules()
        return (research==null || researchCalls>=RESEARCH_CALL_LIMIT || researchTargets().isEmpty())&&stickerOffer==null&&eligibility.target==null&&contactChanged==null&&recordTool==null&&!relationEnabled&&!recallCurrent()&&!(writeCurrent()&&writeSourceAllowed)
    }
    private fun messageMaps(messages:List<WireMessage>)=messages.map{m->buildMap<String,Any>{
        put("role",m.role);put("content",m.content)
        if(m.name.isNotEmpty())put("name",m.name)
        if(m.toolCallId.isNotEmpty())put("tool_call_id",m.toolCallId)
        if(m.toolCalls.isNotEmpty())put("tool_calls",m.toolCalls.map{mapOf("id" to it.id,"type" to "function","function" to mapOf("name" to it.name,"arguments" to it.arguments))})
        if(m.sourceMessageId.isNotEmpty())put(CompanionRecallBudget.SOURCE_META,mapOf("id" to m.sourceMessageId,"revision" to stableDigest(m.content.substring(m.sourcePrefix.coerceIn(0,m.content.length))),"prefix" to m.sourcePrefix))
        if(m.memoryIds.isNotEmpty())put("_companion_memory_ids",m.memoryIds)
    }}
    private fun requestCost(request:TextChatRequest,offered:List<Map<String,Any>>)=
        estimateLocalMessagesTokens(messageMaps(request.messages).map(::cleanRecallMessage))+request.messages.sumOf{it.continuation?.tokenCost?:0}+ConservativeTokens.tokens(gson.toJson(offered))+request.outputLimit
    private suspend fun initialMessages(request:TextChatRequest,references:ProcessingRepository.References=initial):List<WireMessage> {
        val write=if(writeCurrent()) writeGuide(request,references) else null
        return initialToolMessages(request,turn.userMessageId,stickerGuide,write)
    }

    private suspend fun writeGuide(request:TextChatRequest,references:ProcessingRepository.References):WireMessage? {
        if(!writeCurrent())return null
        repo.read{db->
            writeSourceAllowed=CompanionRepository.aiAllowed(db,turn.friendId,turn.userMessageId)
            if (!writeSourceAllowed) return@read
            val evidence=validWriteEvidence(db)
            writeEvidence=ImmediateMemoryEvidence.aliases(evidence.first(),evidence.drop(1),request.messages)
            val visible=if(rules.adaptiveContext) request.messages.flatMap{it.memoryIds}.toSet() else references.valid.map{it.memoryId}.toSet()
            references.valid.map{it.memoryId}.filter{it.isNotBlank()&&it in visible}.distinct().forEach{id->repo.memory(db,turn.friendId,id)?.let{register(it.id,it.version)}}
            repo.candidates(db,turn.friendId).filter{it.valid&&references.pending.any{p->p.startsWith("候选 ${it.id}（")}}.forEach{c->register(c.targetId?:c.proposed.id,c.targetVersion?:0,c.id)}
        }
        if (!writeSourceAllowed) return null
        val mapping=targets.entries.joinToString("\n"){(ref,t)->"$ref -> ${t.candidate?:t.id}@${t.version}"}
        if(targets.isEmpty()) return null
        val guide="[已有记忆编号]\n$mapping"
        return guardedGuide(guide,setOf("agent_memory_update"))
    }
    private suspend fun runLoop(config:ModelConfig,key:String,request:TextChatRequest,client:TextChatClient,onResponseStart:(suspend()->Unit)?,onEvent:(suspend(TextStreamEvent)->Unit)?,onToolActivity:(suspend(ChatToolActivity)->Unit)?):TextChatResult {
        writeLead=null
        sameHopLead=null
        deliveredMemories.clear();deliveredMemories.addAll(request.messages.flatMap{it.memoryIds})
        fun trace(target:VoiceTarget?)=VoiceTrace(turn.id,turn.attempt,target?.provider ?: VoiceVendor.UNKNOWN)
        var requestNumber = 0L
        suspend fun send(value:TextChatRequest, eligibility: VoiceEligibility, fallback: Boolean = false): TextChatResult =
            withContext(Diagnostics.linkedContext(mapOf("turn" to turn.id, "attempt" to turn.attempt, "request_role" to "ordinary_chat", "request_number" to ++requestNumber))) {
            val target = eligibility.target
            val voice = trace(target)
            val provided = value.tools.any { toolNameOf(it) == OrderedChatReply.TOOL_NAME }
            onResponseStart?.invoke()
            voice.offer(provided, eligibility.reason, fallback)
            val wire=value.copy(allowUnknownToolResults=true)
            val result=if(onEvent==null)client.complete(config,key,wire)else client.streamEvents(config,key,wire,onEvent)
            voiceRejection(result,value)?.let { reason ->
                trace(target).rejected(target,reason)
            }
            voice.response(provided, result)
            result
        }
        suspend fun withoutTools(eligibility: VoiceEligibility):TextChatResult {
            if(!active())return TextChatResult.Failure(ChatFailure.SOURCE_CHANGED)
            val result=send(CompanionPrompt.forSend(request,emptyList()), eligibility)
            return if(result is TextChatResult.Success&&result.toolCalls.isNotEmpty())TextChatResult.Failure(ChatFailure.TOOLS_UNAVAILABLE) else result
        }
        voiceEligibility().let { if(noTools(it))return withoutTools(it) }
        val messages=initialMessages(request).toMutableList()
        voiceEligibility().let { if(noTools(it))return withoutTools(it) }
        val progress=RecallProgress()
        val failedRecords=mutableSetOf<Int>()
        // The old 8-step loop allowed 7 tool batches before a no-tool answer. Keep that
        // write boundary independently; reads have no program-defined round/deadline/quota.
        var writeBatches=0;var step=0L;var displayReasoning=""
        var parallelStickerRetries=0
        var deferredSticker:StickerSnapshot?=null
        var deferredFollowMinutes:Int?=null
        fun visibleProse(text:String)=FollowupTail.parse(ChatDisplayDecoder().append(text)).first.isNotBlank()
        fun parseSticker(result:TextChatResult.Success,call:ChatToolCall,offeredVoice:VoiceTarget?):SendSticker.Selection? {
            val offer=stickerOffer?:return null
            return SendSticker.parse(call.arguments,offer,allowVoice=offeredVoice!=null,
                keepContentIfMissing=result.toolCalls.all {
                    it.name==SendSticker.NAME||it.name==OrderedChatReply.TOOL_NAME||it.name==ResearchRuntime.TOOL
                }
            ){ Stickers.resolve(repo.store,turn,it) }
        }
        /** Validate shape/segments without resolving or pinning anything. */
        fun peekSticker(result:TextChatResult.Success,call:ChatToolCall,offeredVoice:VoiceTarget?):SendSticker.Selection? {
            val offer=stickerOffer?:return null
            return SendSticker.parse(call.arguments,offer,allowVoice=offeredVoice!=null,
                keepContentIfMissing=result.toolCalls.all {
                    it.name==SendSticker.NAME||it.name==OrderedChatReply.TOOL_NAME||it.name==ResearchRuntime.TOOL
                }
            ){ StickerSnapshot(it.hash,it.label,it.origin) }
        }
        // 同一轮里已经真正执行过的查资料问题：模型重复再问同一句时直接按 already_checked 回，不再重查。
        val seenResearch=mutableSetOf<String>()
        fun finishSticker(result:TextChatResult.Success,call:ChatToolCall,offeredVoice:VoiceTarget?,preparsed:SendSticker.Selection?=null):TextChatResult.Success? {
            val selection = preparsed ?: parseSticker(result,call,offeredVoice) ?: return null
            val opening=orderedReply
            val rawCombined=if(opening!=null) opening.parts+selection.parts else selection.parts
            val currentVoice=voiceEligibility().target
            val voiceTarget=spokenReply?.target?.takeIf{it==currentVoice} ?: offeredVoice?.takeIf { it==currentVoice }
            val keepVoice=rawCombined.any{it.voice}&&voiceTarget!=null
            val combined=if(rawCombined.any{it.voice}&&!keepVoice)rawCombined.map{ if(it.voice)it.copy(voice=false,audioOrigin=null) else it } else rawCombined
            val body=OrderedChatReply.body(combined)
            if(body.length>16_000)return null
            if (keepVoice && voiceTarget != null) {
                spokenReply = RequestedVoiceReply(body, voiceTarget)
            } else if(rawCombined.any{it.voice}) spokenReply=null
            selectedSticker=selection.snapshot
            orderedReply=OrderedChatReply.Parsed(combined,selection.followMinutes ?: opening?.followMinutes)
            return if (selection.snapshot != null) result.copy(toolCalls=emptyList(),displayReasoning=displayReasoning)
            else result.copy(text=body,toolCalls=emptyList(),continuation=null,
                displayReasoning=displayReasoning)
        }
        fun finishSpeech(result: TextChatResult.Success, call: ChatToolCall, target: VoiceTarget?, attachDeferredSticker:Boolean=true):TextChatResult {
            val opening=orderedReply
            var parsedNext:OrderedChatReply.Parsed?=null
            var voiceNext:RequestedVoiceReply?=null
            val outcome=finishVoiceTool(result.copy(toolCalls = listOf(call)), displayReasoning, target,
                { voiceEligibility().target }, trace(target), onReply={ parsedNext=it }) { voiceNext=it }
            if(outcome !is TextChatResult.Success)return outcome
            val nextRaw=parsedNext ?: return outcome
            val voiceActive=voiceNext!=null
            // Withdrawn or changed voice permission falls back to ordinary text bubbles, never an error turn.
            val next=if(voiceActive) nextRaw else nextRaw.copy(parts=nextRaw.parts.map{ if(it.voice)it.copy(voice=false,audioOrigin=null) else it })
            val tailSticker=if(attachDeferredSticker) deferredSticker?.let{listOf(ReplyPart("",false,sticker=true))}.orEmpty() else emptyList()
            if(opening!=null || tailSticker.isNotEmpty()){
                val combinedRaw=opening?.parts.orEmpty()+next.parts+tailSticker
                val combined=if(voiceActive) combinedRaw else combinedRaw.map{ if(it.voice)it.copy(voice=false,audioOrigin=null) else it }
                val body=OrderedChatReply.body(combined)
                if(body.length<=16_000 && OrderedChatReply.decode(body,OrderedChatReply.encode(combined))!=null){
                    val deferredMinutes=if(attachDeferredSticker) deferredFollowMinutes else null
                    orderedReply=OrderedChatReply.Parsed(combined,next.followMinutes ?: deferredMinutes ?: opening?.followMinutes)
                    if(tailSticker.isNotEmpty())selectedSticker=deferredSticker
                    val activeVoice=if(voiceActive) voiceNext?.target ?: spokenReply?.target else null
                    if(activeVoice!=null)spokenReply=RequestedVoiceReply(body,activeVoice) else if(!voiceActive||combinedRaw.any{it.voice})spokenReply=null
                    return outcome.copy(text=body)
                }
                if(attachDeferredSticker && deferredSticker!=null)return TextChatResult.Failure(ChatFailure.REPLY_TEXT_INVALID)
            }
            orderedReply=next
            if(voiceNext!=null)spokenReply=voiceNext else if(!voiceActive)spokenReply=null
            return outcome
        }
        suspend fun executeResearch(call:ChatToolCall,sources:List<ResearchTarget>,offeredNames:Set<String>,before:String,consumeBefore:()->Unit):TextChatResult.Failure? {
            currentCoroutineContext().ensureActive()
            if(!active())return TextChatResult.Failure(ChatFailure.SOURCE_CHANGED)
            fun appendError(code:String,note:String){
                messages+=WireMessage("tool",gson.toJson(mapOf("success" to false,"error" to code,"note" to note)),toolCallId=call.id,name=call.name)
                Diagnostics.event("tool.result",mapOf("character" to turn.friendId,"turn" to turn.id,"call_id" to call.id,"name" to call.name,"status" to code))
            }
            if(ResearchRuntime.TOOL !in offeredNames){appendError("tool_unavailable","本轮没有提供这个工具，未执行。");return null}
            val lookup=research
            if(lookup==null){appendError("tool_unavailable","本轮没有提供这个工具，未执行。");return null}
            if(researchCalls>=RESEARCH_CALL_LIMIT){appendError("quota_exceeded","本轮查询次数已达上限，未执行这次查询。");return null}
            val currentTargets=researchTargets()
            val invocation=ResearchRuntime.invocation(call.arguments,sources,currentTargets)
            if(invocation==null){
                val declared=runCatching{JSONObject(call.arguments).optString("source")}.getOrNull()
                if(!declared.isNullOrBlank()&&currentTargets.none{it.id==declared})
                    appendError("tool_unavailable","这个资料来源已关闭或已变更，本次未执行。")
                else appendError("invalid_arguments","这次查询的参数无效，未执行。")
                return null
            }
            val activity=ChatToolJournal.start(call,turn.attempt,before)
            consumeBefore()
            onToolActivity?.invoke(activity)
            val dedupeKey=invocation.target.id+"|"+invocation.question.trim().lowercase()+"|"+(invocation.plan?.toString().orEmpty())
            if(!seenResearch.add(dedupeKey)) {
                val dupOutput=mapOf("success" to true,"status" to "already_checked","note" to "这一问本轮已经查过，沿用刚才的结果，不再重查。")
                onToolActivity?.invoke(ChatToolJournal.result(activity, dupOutput))
                messages += WireMessage("tool", gson.toJson(dupOutput), toolCallId = call.id, name = call.name)
                Diagnostics.event("tool.result", mapOf("character" to turn.friendId, "turn" to turn.id,
                    "call_id" to call.id, "name" to call.name, "status" to "already_checked"))
                currentCoroutineContext().ensureActive()
                if (!active())return TextChatResult.Failure(ChatFailure.SOURCE_CHANGED)
                return null
            }
            researchCalls++
            researchUsed = true
            Diagnostics.event("tool.call", mapOf("character" to turn.friendId, "turn" to turn.id, "step" to step,
                "call_id" to call.id, "name" to call.name, "arguments" to Diagnostics.raw(call.arguments)))
            val outcome = try {
                lookup(invocation.question, invocation.target, invocation.plan)
            } catch (cancel: kotlinx.coroutines.CancellationException) {
                throw cancel
            } catch (_: Exception) {
                ResearchInlineResult("", invocation.target.id, "", invocation.question, input, "offline")
            }
            researchJournal.add(outcome)
            val output = outcome.output()
            onToolActivity?.invoke(ChatToolJournal.result(activity, output))
            messages += WireMessage("tool", gson.toJson(output), toolCallId = call.id, name = call.name)
            Diagnostics.event("tool.result", mapOf("character" to turn.friendId, "turn" to turn.id,
                "call_id" to call.id, "name" to call.name, "status" to outcome.status))
            currentCoroutineContext().ensureActive()
            if (!active())return TextChatResult.Failure(ChatFailure.SOURCE_CHANGED)
            return null
        }
        var voiceWasOffered=false
        while(true){
            kotlinx.coroutines.yield()
            currentCoroutineContext().ensureActive();if(!active())return TextChatResult.Failure(ChatFailure.SOURCE_CHANGED)
            val actor="${turn.id}:${turn.attempt}:$step"
            // A write revoked mid-turn drops what was staged before this hop; off→on must not revive it.
            if(!writeCurrent()&&pref(stageKey)!=null){repo.tx{db->discardStaged(db)};writeRevoked=true}
            // Aliases registered by this hop's own recall calls stay invisible until the next request.
            val stepTargets=targets.toMap()
            val eligibility=voiceEligibility()
            val offeredVoice=eligibility.target
            if(offeredVoice!=null)voiceWasOffered=true
            val sources=researchTargets()
            val definitions=definitions(offeredVoice,sources)+(if(relationEnabled)listOf(RelationshipRecall.definition)else emptyList())
            val stepDefinitions=definitions.filterNot{
                val name=toolNameOf(it)
                (contactAttempts>=3&&name==AppointmentTool.NAME)||(recordAttempts>=3&&name==CompanionRecord.NAME)||
                    (relationCalls>RelationshipRecall.LIMIT&&name==RelationshipRecall.NAME)||(writeBatches>=7&&name=="agent_memory_update")||
                    (progress.stopped!=null&&name in CompanionRecallBudget.readNames)||
                    ((deferredSticker!=null||selectedSticker!=null)&&name==SendSticker.NAME)||
                    (parallelStickerRetries>=PARALLEL_STICKER_RETRY_LIMIT&&name==SendSticker.NAME)
            }
            val preparedMessages=CompanionPrompt.forSend(request.copy(messages=messages.toList()),stepDefinitions).messages
            val maps=messageMaps(preparedMessages)
            val continuationCost=preparedMessages.sumOf{it.continuation?.tokenCost?:0}
            if(continuationCost>=config.contextTokens-request.outputLimit)return TextChatResult.Failure(ChatFailure.CONTEXT_CAPACITY)
            val prepared=try{budget.prepare(actor,maps,stepDefinitions,config.contextTokens-continuationCost,request.outputLimit)}catch(_:RecallContextCapacity){return TextChatResult.Failure(ChatFailure.CONTEXT_CAPACITY)}
            val preparedTools=prepared.tools
            val offered=if(preparedTools.any{toolNameOf(it)=="agent_memory_update"}&&preparedTools.none{toolNameOf(it) in ChatToolActivity.RECALL_TOOLS})
                preparedTools.map{tool->if(toolNameOf(tool)=="agent_memory_update")writeDefinition(includeRecallHint=false) else tool}
            else preparedTools
            val outgoing=CompanionPrompt.forSend(request.copy(messages=messages.toList()),offered)
            val availableWriteEvidence=writeEvidence.filter{(alias,proof)->ImmediateMemoryEvidence.visible(proof,outgoing.messages,alias=="S1")}
            if(requestCost(outgoing,offered)>config.contextTokens)return TextChatResult.Failure(ChatFailure.CONTEXT_CAPACITY)
            // One batch span per model request so its reasoning, tool calls and reply can be tied
            // back to the same turn even when the tool loop runs several requests.
            val result=Diagnostics.span("model.batch",mapOf("turn" to turn.id,"attempt" to turn.attempt,"step" to step,"offered_tools" to offered.map(::toolNameOf))){send(outgoing,eligibility)}
            if(result is TextChatResult.Success&&result.displayReasoning.isNotEmpty())displayReasoning+=result.displayReasoning
            currentCoroutineContext().ensureActive();if(!active())return TextChatResult.Failure(ChatFailure.SOURCE_CHANGED)
            if(step==0L&&offered.isNotEmpty()&&result is TextChatResult.Failure&&result.reason==ChatFailure.UNSUPPORTED_TOOLS){
                if(!active())return TextChatResult.Failure(ChatFailure.SOURCE_CHANGED)
                val fallback=send(CompanionPrompt.forSend(request,emptyList()),eligibility,fallback=true)
                if(fallback is TextChatResult.Success&&fallback.toolCalls.isNotEmpty())return TextChatResult.Failure(ChatFailure.TOOLS_UNAVAILABLE)
                return if(fallback is TextChatResult.Success)fallback.copy(displayReasoning=displayReasoning+fallback.displayReasoning)else fallback
            }
            if(result is TextChatResult.Failure && result.emptyNormalCompletion && deferredSticker!=null){
                val opening=orderedReply
                val merged=opening?.parts.orEmpty()+ReplyPart("",false,sticker=true)
                val body=OrderedChatReply.body(merged)
                if(body.length>16_000 || OrderedChatReply.decode(body,OrderedChatReply.encode(merged))==null)return TextChatResult.Failure(ChatFailure.REPLY_TEXT_INVALID)
                orderedReply=OrderedChatReply.Parsed(merged,deferredFollowMinutes ?: opening?.followMinutes)
                selectedSticker=deferredSticker
                return TextChatResult.Success("",displayReasoning=displayReasoning)
            }
            if(result !is TextChatResult.Success)return result
            var hopDeferredCallId:String?=null
            // Thinking is kept across tool rounds: the saved display must match what the user watched.
            if(result.toolCalls.isEmpty()){
                stickerFallbackAllowed=deferredSticker==null && offered.any{toolNameOf(it)==SendSticker.NAME} && parallelStickerRetries==0
                val opening=orderedReply
                if(opening==null && deferredSticker==null)return result.copy(displayReasoning=displayReasoning)
                val decoded=ChatDisplayDecoder().append(result.text)
                val (cleanAnswer,answerMinutes)=FollowupTail.read(decoded)
                val minutes=answerMinutes ?: deferredFollowMinutes ?: opening?.followMinutes
                val answerParts=if(cleanAnswer.isNotBlank())ChatBubbleSegments.split(cleanAnswer).map{ReplyPart(it,false)} else emptyList()
                val merged=opening?.parts.orEmpty()+answerParts+listOfNotNull(deferredSticker?.let{ReplyPart("",false,sticker=true)})
                val mergedBody=OrderedChatReply.body(merged)
                if(mergedBody.length>16_000 || OrderedChatReply.decode(mergedBody,OrderedChatReply.encode(merged))==null)return TextChatResult.Failure(ChatFailure.REPLY_TEXT_INVALID)
                orderedReply=OrderedChatReply.Parsed(merged,minutes)
                if(deferredSticker!=null)selectedSticker=deferredSticker
                spokenReply=spokenReply?.let{RequestedVoiceReply(mergedBody,it.target)}
                return result.copy(text=mergedBody,toolCalls=emptyList(),displayReasoning=displayReasoning)
            }
            val singleSticker=result.toolCalls.singleOrNull()?.takeIf{it.name==SendSticker.NAME}
            if(singleSticker!=null && parallelStickerRetries<PARALLEL_STICKER_RETRY_LIMIT) {
                val offeredHere=offered.any{toolNameOf(it)==SendSticker.NAME}
                val selection=if(offeredHere)parseSticker(result,singleSticker,offeredVoice) else null
                val pureSticker=selection!=null && selection.snapshot!=null && selection.parts.isNotEmpty() &&
                    selection.parts.all{it.sticker} && !selection.stickerOnly
                if(offeredHere && selection!=null && pureSticker && !visibleProse(result.text) && deferredSticker==null){
                    hopDeferredCallId=singleSticker.id
                    deferredSticker=selection.snapshot
                    deferredFollowMinutes=selection.followMinutes
                    selectedSticker=selection.snapshot
                }else{
                    if(offeredHere && selection!=null)finishSticker(result,singleSticker,offeredVoice,selection)?.let{return it}
                    if(result.text.isNotBlank())return result.copy(toolCalls=emptyList(),displayReasoning=displayReasoning)
                    val plain=withoutTools(eligibility)
                    return if(plain is TextChatResult.Success) plain.copy(displayReasoning=displayReasoning+plain.displayReasoning) else plain
                }
            }
            val offeredNames=offered.map(::toolNameOf).toSet()
            if(result.toolCalls.size>8) return TextChatResult.Failure(ChatFailure.TOOLS_UNAVAILABLE)
            val singleUnoffered=result.toolCalls.size==1 && result.toolCalls[0].name !in offeredNames
            // 查资料的非提供/超额/坏参数按调用编号单独回错；其余单调用未提供保持原有整轮拒绝。
            if(singleUnoffered && result.toolCalls[0].name!=ResearchRuntime.TOOL) {
                val only=result.toolCalls[0]
                if(only.name==OrderedChatReply.TOOL_NAME && voiceWasOffered){
                    val parsed=OrderedChatReply.parse(only.arguments)
                    if(parsed!=null){
                        val plain=parsed.parts.map{ if(it.voice)it.copy(voice=false,audioOrigin=null) else it }
                        val opening=orderedReply
                        val combined=if(opening!=null)opening.parts+plain else plain
                        orderedReply=OrderedChatReply.Parsed(combined,parsed.followMinutes ?: opening?.followMinutes)
                        spokenReply=null
                        trace(offeredVoice).rejected(offeredVoice,VoiceReason.NOT_OFFERED)
                        return result.copy(text=OrderedChatReply.body(combined),toolCalls=emptyList(),continuation=null,displayReasoning=displayReasoning)
                    }
                }
                if(only.name==OrderedChatReply.TOOL_NAME) trace(offeredVoice).rejected(offeredVoice,VoiceReason.NOT_OFFERED)
                return TextChatResult.Failure(ChatFailure.TOOLS_UNAVAILABLE)
            }
            val hasResearch=result.toolCalls.any{it.name==ResearchRuntime.TOOL}
            val stickers=result.toolCalls.filter{it.name==SendSticker.NAME}
            // 一批当场记录可附一条语音回复。每条依据都成立后才发，否则先把原因交还模型。
            // 含查资料时不走终答早退，必须把查询结果交回模型组织最终回复。
            val withWrite = if (!hasResearch && result.toolCalls.size > 1 && result.toolCalls.all {
                    it.name == "agent_memory_update" || it.name == OrderedChatReply.TOOL_NAME
                } && OrderedChatReply.TOOL_NAME in offeredNames)
                result.toolCalls.singleOrNull { it.name == OrderedChatReply.TOOL_NAME }
                    ?.takeIf { OrderedChatReply.parse(it.arguments) != null }
            else null
            val uniqueSticker=stickers.singleOrNull()
            if(!hasResearch && hopDeferredCallId==null && deferredSticker==null && uniqueSticker!=null &&
                SendSticker.NAME in offeredNames && result.toolCalls.none{it.name==OrderedChatReply.TOOL_NAME} && !visibleProse(result.text)){
                val probe=peekSticker(result,uniqueSticker,offeredVoice)
                if(probe!=null && probe.snapshot!=null && probe.parts.isNotEmpty() &&
                    probe.parts.all{it.sticker} && !probe.stickerOnly){
                    val selection=parseSticker(result,uniqueSticker,offeredVoice)
                    if(selection!=null && selection.snapshot!=null && selection.parts.isNotEmpty() &&
                        selection.parts.all{it.sticker} && !selection.stickerOnly){
                        hopDeferredCallId=uniqueSticker.id
                        deferredSticker=selection.snapshot
                        deferredFollowMinutes=selection.followMinutes
                        selectedSticker=selection.snapshot
                    }
                }
            }
            if (!hasResearch && withWrite == null && result.toolCalls.any { it.name == OrderedChatReply.TOOL_NAME }) {
                val group = SendSticker.presentation(result.toolCalls, SendSticker.NAME in offeredNames, OrderedChatReply.TOOL_NAME in offeredNames)
                if (group?.name == SendSticker.NAME && parallelStickerRetries < PARALLEL_STICKER_RETRY_LIMIT)
                    finishSticker(result, group, offeredVoice)?.let { return it }
                if (group?.name == OrderedChatReply.TOOL_NAME) return finishSpeech(result, group, offeredVoice)
                trace(offeredVoice).rejected(offeredVoice, VoiceReason.INVALID_CALL)
                return TextChatResult.Failure(ChatFailure.REPLY_TEXT_INVALID)
            }
            var canFinish = !hasResearch && hopDeferredCallId==null &&
                ((stickers.size == 1 && SendSticker.NAME in offeredNames) || withWrite != null)
            val hopDecoded=ChatDisplayDecoder().append(result.text)
            val hopTail=FollowupTail.read(hopDecoded)
            val hopProse=hopTail.first
            val hopTailMarked=hopTail.second!=null
            var beforeTool=hopProse
            val hopActivities=mutableListOf<ChatToolActivity>()
            var hopLeadActivityId:String?=null
            var silentSideEffect=result.toolCalls.isNotEmpty()&&result.toolCalls.all{it.name=="agent_memory_update"||it.name==AppointmentTool.NAME}
            // Display metadata only: even two responses at the same thinking offset stay separate.
            val recallDisplayGroup=java.util.UUID.randomUUID().toString()
            if(result.toolCalls.any{it.name=="agent_memory_update"})writeBatches++
            // A successful record is accounting, not dialogue. Keeping its payload in the next request
            // can push an otherwise-fitting reply past the local budget and fail the whole turn, so the
            // exchange is folded into a short note. A rejected record keeps the normal tool result so
            // the model can read the error code and try once more.
            val recordOnly=result.toolCalls.size==1&&result.toolCalls[0].name==CompanionRecord.NAME
            // 含查资料时先只对表达子集（表情/语音）验证并执行一次搜前表达，其余调用交给原序循环逐个处理。
            var expressionAcceptedIds:Set<String> = emptySet()
            if(hasResearch){
                val expressions=result.toolCalls.filter{it.name==SendSticker.NAME||it.name==OrderedChatReply.TOOL_NAME}
                if(expressions.isNotEmpty()){
                    val presentation=SendSticker.presentation(expressions,SendSticker.NAME in offeredNames,OrderedChatReply.TOOL_NAME in offeredNames)
                    when(presentation?.name){
                        SendSticker.NAME->if(SendSticker.NAME in offeredNames){
                            if(finishSticker(result.copy(toolCalls=expressions),presentation,offeredVoice)!=null)expressionAcceptedIds=expressions.map{it.id}.toSet()
                        }
                        OrderedChatReply.TOOL_NAME->if(OrderedChatReply.TOOL_NAME in offeredNames){
                            if(finishSpeech(result.copy(toolCalls=listOf(presentation)),presentation,offeredVoice,attachDeferredSticker=false) is TextChatResult.Success)expressionAcceptedIds=expressions.map{it.id}.toSet()
                        }
                    }
                }
            }
            messages+=WireMessage("assistant",result.text,result.toolCalls,continuation=result.continuation)
            for(call in result.toolCalls){
                currentCoroutineContext().ensureActive()
                if(!active())return TextChatResult.Failure(ChatFailure.SOURCE_CHANGED)
                if(hasResearch&&(call.name==SendSticker.NAME||call.name==OrderedChatReply.TOOL_NAME)){
                    val offeredHere=call.name in offeredNames
                    val accepted=offeredHere&&call.id in expressionAcceptedIds
                    val output=if(accepted) mapOf("success" to true,"status" to "accepted")
                        else mapOf("success" to false,"status" to "not_sent",
                            "error" to if(offeredHere) "invalid_arguments" else "tool_unavailable",
                            "note" to if(offeredHere) "这次表达没有发出，请检查参数后重试。" else "本轮没有提供这个工具，未执行。")
                    messages+=WireMessage("tool",gson.toJson(output),toolCallId=call.id,name=call.name)
                    continue
                }
                if (call == withWrite) {
                    val output = mapOf("success" to false, "error" to "voice_deferred", "note" to "请结合记忆处理结果重新组织这次回复。")
                    messages+=WireMessage("tool",gson.toJson(output),toolCallId=call.id,name=call.name)
                    continue
                }
                if(call.name==ResearchRuntime.TOOL){
                    val failure=executeResearch(call,sources,offeredNames,beforeTool){beforeTool=""}
                    if(failure!=null)return failure
                    continue
                }
                if(call.name==SendSticker.NAME){
                    if(call.id==hopDeferredCallId){
                        val output=mapOf("success" to true,"status" to "sticker_ready","note" to "表情已备好，将接在你接下来的回复末尾一起发出；请直接写出你想对对方说的话。")
                        messages+=WireMessage("tool",gson.toJson(output),toolCallId=call.id,name=call.name)
                        continue
                    }
                    if(SendSticker.NAME !in offeredNames){
                        val output=mapOf("success" to false,"error" to "tool_unavailable","note" to "本轮没有提供这个工具，未执行。")
                        messages+=WireMessage("tool",gson.toJson(output),toolCallId=call.id,name=call.name)
                        Diagnostics.event("tool.result",mapOf("character" to turn.friendId,"turn" to turn.id,"call_id" to call.id,"name" to call.name,"status" to "tool_unavailable"))
                        continue
                    }
                    val note=if(parallelStickerRetries+1>=PARALLEL_STICKER_RETRY_LIMIT)
                        "本轮不能再发表情，请继续处理其他工具结果或用文字回复。"
                    else "本次没有发表情。请先处理其他工具结果，最终回复时可用有效参数单独调用 send_sticker。"
                    val output=mapOf("success" to false,"error" to "sticker_not_sent","note" to note)
                    messages+=WireMessage("tool",gson.toJson(output),toolCallId=call.id,name=call.name)
                    continue
                }
                if(call.name !in offeredNames){
                    silentSideEffect=false
                    val output=mapOf("success" to false,"error" to "tool_unavailable","note" to "本轮没有提供这个工具，未执行。")
                    messages+=WireMessage("tool",gson.toJson(output),toolCallId=call.id,name=call.name)
                    Diagnostics.event("tool.result",mapOf("character" to turn.friendId,"turn" to turn.id,"call_id" to call.id,"name" to call.name,"status" to "tool_unavailable"))
                    continue
                }
                // Memory writes show the same human receipt as every other tool; nothing is hidden.
                val activity=ChatToolJournal.start(call,turn.attempt,beforeTool,recallDisplayGroup)
                if(beforeTool.isNotBlank() && hopLeadActivityId==null)hopLeadActivityId=activity.id
                beforeTool=""
                onToolActivity?.invoke(activity)
                Diagnostics.event("tool.call",mapOf("character" to turn.friendId,"turn" to turn.id,"step" to step,"call_id" to call.id,"name" to call.name,"arguments" to Diagnostics.raw(call.arguments)))
                if(!active())return TextChatResult.Failure(ChatFailure.SOURCE_CHANGED)
                var rawRecallRows:List<Map<String,Any>>?=null
                var rawRecallOrigins:List<RecallContentOrigin> = emptyList()
                val rawOutput=try {
                    if(call.name==AppointmentTool.NAME)contactAttempts++
                    val args=JSONObject(call.arguments)
                    if(call.name==AppointmentTool.NAME){
                        if(!contactScheduling || contactChanged==null)throw RoleContractViolation("SCHEDULING_DISABLED")
                        AppointmentTool.run(repo,turn,args,contactTime,{stagedMemories[it]?:stepTargets[it]?.takeIf{t->t.candidate==null}?.id},stagedMemories.values,policyVersion=contactPolicyVersion,active=active).also{contactChanged.invoke()}
                    } else if(call.name==CompanionRecord.NAME){recordAttempts++;recordTool!!.invoke(call.arguments)} else if(call.name==RelationshipRecall.NAME){budget.read(actor){searchRelation(args).also{if(it["status"]=="quota_exhausted")relationCalls++}}}
                    else if(call.name=="agent_memory_update")stage(call,args,availableWriteEvidence,stepTargets)
                    else {rejectUnless(authorized(),"TOOLS_DISABLED");
                        if(!progress.begin(call.name+":"+canonicalJson(args)))progress.blockedResult()
                        else budget.read(actor){
                        val converted=gson.fromJson(call.arguments,Map::class.java).entries.filter{it.value!=null}.associate{it.key.toString() to it.value!!}
                        val name=if(call.name=="agent_memory_read")"agent_recall_search" else call.name
                        val raw=recall.execute(name,converted)
                        if(!recallCurrent())mapOf("success" to false,"error" to "TOOLS_DISABLED","note" to "记忆回查已在本轮撤回，本次结果不使用。")
                        else {
                        completedReads++
                        @Suppress("UNCHECKED_CAST")
                        if(call.name in ChatToolActivity.RECALL_TOOLS){rawRecallRows=raw["results"] as? List<Map<String,Any>>;rawRecallOrigins=recall.displayOrigins}
                        @Suppress("UNCHECKED_CAST")
                        val rows=(raw["results"] as? List<Map<String,Any>>)?.map{row->
                            val id=row["id"] as? String
                            val m=id?.takeIf { offered.any { tool -> toolNameOf(tool)=="agent_memory_update" } }?.let{repo.read{db->repo.memory(db,turn.friendId,it)}}
                            if(m!=null)row+("memory_ref" to register(m.id,m.version)) else row
                        }
                        if(rows==null)raw else raw+("results" to rows)
                        }
                    }}
                }catch(e:kotlinx.coroutines.CancellationException){throw e}catch(_:RecallContextCapacity){if(call.name==RelationshipRecall.NAME)mapOf("status" to "context_full")else return TextChatResult.Failure(ChatFailure.CONTEXT_CAPACITY)}catch(e:Exception){ToolArgumentDiagnosis.writeFailure(call.name,call.arguments,input,stepTargets.keys,mapOf("success" to false,"error" to ((e as? ProcessingRejected)?.code?:"invalid_arguments")),e,availableWriteEvidence,turn.userMessageId)}
                currentCoroutineContext().ensureActive()
                val output=ToolArgumentDiagnosis.retryExhausted(call.name,if(call.name==AppointmentTool.NAME)contactAttempts else recordAttempts,rawOutput)
                canFinish = canFinish && successfulStickerSideEffect(call.name,output)
                silentSideEffect = silentSideEffect && successfulStickerSideEffect(call.name,output)
                // A failed add/update with explicit field problems is an internal retry, never the final receipt.
                val paramErrorWrite=isMemoryParameterErrorWrite(call.name,call.arguments,activity.retracts,output)
                val resultActivity=ChatToolJournal.result(if(paramErrorWrite)activity.copy(operation=ChatToolActivity.PARAM_ERROR_WRITE) else activity,output)
                val shown=if(call.name in ChatToolActivity.RECALL_TOOLS&&resultActivity.state=="success"){
                    val refs=try{recallContent.capture(rawRecallRows,output,rawRecallOrigins)}
                    catch(e:kotlinx.coroutines.CancellationException){throw e}catch(_:Exception){null}
                    resultActivity.copy(recallRefs=refs)
                }else resultActivity
                hopActivities+=shown
                onToolActivity?.invoke(shown)
                if(call.name in CompanionRecallBudget.readNames){progress.accept(output);progress.stopped?.let{Diagnostics.event("recall.stopped",mapOf("reason" to it,"turn" to turn.id,"step" to step))}}
                currentCoroutineContext().ensureActive();if(!active())return TextChatResult.Failure(ChatFailure.SOURCE_CHANGED)
                applyRecordOutcome(call.name,output,messages,failedRecords)
                if(recordOnly&&output["success"]==true){
                    messages.removeAt(messages.lastIndex)          // the assistant tool_calls payload
                    if(result.text.isNotBlank())messages+=WireMessage("assistant",result.text,continuation=result.continuation)
                    messages+=WireMessage("system",CompanionRecord.receiptNote(output))
                }else messages+=WireMessage("tool",gson.toJson(output),toolCallId=call.id,name=call.name)
                @Suppress("UNCHECKED_CAST")
                val returned=((output["results"]?:output["messages"]) as? List<Map<String,Any>>).orEmpty()
                if(call.name==RelationshipRecall.NAME){
                    @Suppress("UNCHECKED_CAST")
                    val events=(output["events"] as? List<Map<String,Any>>).orEmpty()
                    val ids=events.mapNotNull{(it["消息"] as? Number)?.toLong()}.toSet()
                    relationSeen.addAll(ids)
                    if(ids.isNotEmpty())repo.tx{db->
                        if(active())ReplyAccountingQueue.rememberReads(db,turn.id,CompanionRepository(repo.store).relationshipInputs(db,turn.friendId).filter{it.source.turnId in ids}.map{it.source})
                    }
                }
                if(call.name in setOf("agent_recall_search","agent_memory_read"))returned.mapNotNull{it["id"]?.toString()}.forEach{recalled[it]=RecallSource.TOOL_HIT}
                if(call.name in setOf("agent_history_search","agent_history_read")){
                    val ids=returned.mapNotNull{(it["message_id"]?:it["id"])?.toString()?.toLongOrNull()}.toSet()
                    repo.read{db->val sources=repo.sources(db,turn.friendId).filter{it.user.id in ids||it.assistant?.id in ids}.map{it.source}.toSet()
                        repo.usableMemories(db,turn.friendId).filter{m->m.evidence.any{it.source in sources}}.forEach{recalled[it.id]=RecallSource.HISTORY_HIT}}
                }
                Diagnostics.event("tool.result",mapOf("character" to turn.friendId,"turn" to turn.id,"call_id" to call.id,"name" to call.name,"output" to Diagnostics.rawJson(output)))
            }
            if (canFinish) {
                if (withWrite != null) {
                    val finished=finishSpeech(result,withWrite,offeredVoice)
                    if(finished is TextChatResult.Success&&hopProse.isNotBlank()&&hopLeadActivityId!=null)
                        sameHopLead=MemoryWriteLead(hopProse.take(16000),hopLeadActivityId)
                    return finished
                }
                val finished=finishSticker(result,stickers.single(),offeredVoice)
                if(finished!=null&&hopProse.isNotBlank()&&hopLeadActivityId!=null)
                    sameHopLead=MemoryWriteLead(hopProse.take(16000),hopLeadActivityId)
                if(finished!=null)return finished
            }
            // Pure silent side effects (staged memory writes / scheduled appointments) can close the
            // reply in this same hop when its prose has already been shown or carries a followup tail.
            // Otherwise the not-yet-shown prose stays as a tool draft for the next final reply.
            if(silentSideEffect&&hopProse.isNotBlank()&&(hopTailMarked||hopShown())){
                if(hopLeadActivityId!=null)sameHopLead=MemoryWriteLead(hopProse.take(16000),hopLeadActivityId)
                return result.copy(toolCalls=emptyList(),displayReasoning=displayReasoning)
            }
            val expressionOnly=result.toolCalls.isNotEmpty()&&result.toolCalls.all{it.name==SendSticker.NAME||it.name==OrderedChatReply.TOOL_NAME}
            if(silentSideEffect&&hopProse.isNotBlank()&&hopLeadActivityId!=null)writeLead=MemoryWriteLead(hopProse.take(16000),hopLeadActivityId)
            else if(!expressionOnly)writeLead=null
            if(!hasResearch && stickers.isNotEmpty() && hopDeferredCallId==null && SendSticker.NAME in offeredNames)parallelStickerRetries++
            step++
        }
    }
    private suspend fun stage(call:ChatToolCall,args:JSONObject,available:Map<String,MemoryEvidence>,stepTargets:Map<String,Target>):Map<String,Any> = repo.tx{db->
        // A forget request remains visible for this reply, but is not a new memory source.
        rejectUnless(writeCurrent(),"TOOLS_DISABLED")
        rejectUnless(pending(db)&&CompanionRepository.aiAllowed(db,turn.friendId,turn.userMessageId),"SOURCE_CHANGED")
        val proof=ImmediateMemoryEvidence.select(args,available)
        rejectUnless(proof in validWriteEvidence(db),"SOURCE_CHANGED")
        val op=args.getString("op");rejectUnless(op in setOf("add","update","cancel","complete","retract"))
        val target=if(op=="add"){rejectUnless(args.optString("target").isEmpty());null}else stepTargets[args.getString("target")]?:throw ProcessingRejected("UNKNOWN_TARGET")
        val old=target?.let{repo.memory(db,turn.friendId,it.id)}
        if(target!=null&&target.candidate==null)rejectUnless(old!=null&&old.version==target.version&&old.valid,"SOURCE_CHANGED")
        val proposed=target?.candidate?.let{id->repo.candidates(db,turn.friendId).firstOrNull{it.id==id&&it.valid}?:throw ProcessingRejected("SOURCE_CHANGED")}
        val base=ImmediateMemoryEvidence.base(old,proposed?.proposed)
        fun text(key:String)=if(args.isNull(key))"" else args.optString(key)
        val content=text("content").ifBlank{base?.text.orEmpty()};rejectUnless(content.isNotBlank()&&content.length<=4000)
        val category=text("category").ifBlank{base?.category?.name.orEmpty()};rejectUnless(MemoryCategory.valueOf(category).modern)
        val about=text("about").ifBlank{base?.about?.name.orEmpty()};MemoryAbout.valueOf(about)
        val evidence=ImmediateMemoryEvidence.quote(proof,args)
        val dateArgs=ImmediateMemoryEvidence.withDateType(args,base?.dateType)
        ImmediateMemoryEvidence.dates(dateArgs,evidence)
        rejectUnless(dateArgs.optString("date_type","day") in setOf("day","habit","birthday"))
        val data=ImmediateMemoryEvidence.stamp(evidence,dateArgs).put("content_supplied",text("content").isNotBlank()).put("category_supplied",text("category").isNotBlank()).put("about_supplied",text("about").isNotBlank()).put("content",content).put("category",category).put("about",about).put("target_id",target?.id?:JSONObject.NULL).put("target_version",target?.version?:0).put("candidate",target?.candidate?:JSONObject.NULL)
        val digest=stableDigest(canonicalJson(data));data.put("digest",digest)
        val stages=JSONArray(pref(stageKey)?:"[]");rejectUnless(stages.length()<16,"TOOL_LIMIT")
        val doubt=text("doubt")
        val plan=memoryStagePlan(op,old?.locked==true,old?.manual==true,doubt,old?.life)
        val result=mutableMapOf<String,Any>("success" to true,"status" to "staged_until_reply_commit","operation" to digest,"note" to plan.note)
        if(plan==MemoryStagePlan.PENDING)result["pending_confirmation"]=true
        if(plan==MemoryStagePlan.WRITE){
            val id=old?.id?:proposed?.proposed?.id?:stagedId(digest)
            val ref=stepTargets.entries.firstOrNull{it.value.id==id && it.value.candidate==null}?.key
                ?:stagedMemories.entries.firstOrNull{it.value==id}?.key?:"M${nextAlias++}"
            stagedMemories[ref]=id
            if(old==null)data.put("staged_id",id)
            result["memory_id"]=ref
            result["note"]="最终回复保存时写入；同轮设提醒可直接传此 memory_id"
        }
        if((0 until stages.length()).none{stages.getJSONObject(it).getString("digest")==digest}){stages.put(data);savePref(stageKey,stages.toString())}
        result
    }
    private fun stagedId(digest:String)="tool-"+stableDigest(turn.id+digest).take(40)
    private fun pending(db:SQLiteDatabase)=db.rawQuery("SELECT 1 FROM chat_turns t JOIN messages m ON m.id=t.user_message_id WHERE t.id=? AND t.friend_id=? AND t.attempt=? AND t.state='PENDING' AND m.body=?",arrayOf(turn.id,turn.friendId,turn.attempt.toString(),input)).use{it.moveToFirst()}
    /** Invoked inside ChatLedger's final reply transaction, after its ownership/context/config guards. */
    fun receivedEffects():ReceivedMemoryEffects {
        val hits=recalled.toMutableMap()
        initial.valid.filter{it.memoryId in deliveredMemories&&!it.mandatory&&(it.label.startsWith("关键词记忆")||it.label.startsWith("关联记忆"))}.forEach{hits.putIfAbsent(it.memoryId,RecallSource.CUE_HIT)}
        return ReceivedMemoryEffects(hits,recallAt,rulesCoreDigest(rules))
    }
    fun commit(db:SQLiteDatabase)=commit(db,receivedEffects())
    /** Returns true when the normal memory commit path ran; false when a withdrawn write switch dropped staged writes only. */
    fun commit(db:SQLiteDatabase,effects:ReceivedMemoryEffects,recoveredWrites:Map<String,String> = emptyMap()):Boolean {
        effects.recalls.forEach{(id,source)->MemoryForgetting.recalled(db,turn.friendId,id,effects.at,source)}
        // 这一轮真的查过资料：结果挂到刚写下的这条回话上，一条消息一份回执。
        // 放在最前面，是因为后面的记忆暂存可能一条都没有、也可能半路退出，回执不能跟着丢。
        researchJournal.commit(db,turn)
        Diagnostics.event("tool.commit.staged",mapOf("character" to turn.friendId,"turn" to turn.id,"attempt" to turn.attempt))
        val raw=pref(stageKey)
        if(raw==null)return !writeRevoked
        val liveRulesState=repo.memoryRules(db)
        val live=liveRulesState.first
        val legacyStamp=stableDigest(gson.toJson(liveRulesState))
        rejectUnless(effects.rulesStamp==rulesCoreDigest(live)||effects.rulesStamp==legacyStamp,"SOURCE_CHANGED")
        if(!live.immediateWrite||!allowWrite||repo.writeRevokeEpoch()!=startWriteRevokeEpoch){
            // Withdrawn "write memory" permission (even if re-enabled later this turn) drops only this
            // turn's staged writes and appointment links; the reply and research receipts survive.
            discardStaged(db)
            writeRevoked=true
            return false
        }
        val stages=JSONArray(raw)
        val source=repo.sources(db,turn.friendId,turn.userMessageId-1,turn.userMessageId).firstOrNull{it.requestId==turn.id}?:throw ProcessingRejected("SOURCE_CHANGED")
        rejectUnless(source.user.text==input,"SOURCE_CHANGED")
        val written=mutableMapOf<String,Int>()
        /** stage digest -> the stored row it really produced, so its receipt can read that row later. */
        val linked=mutableMapOf<String,String>()
        val resolved=mutableMapOf<String,ProcessingRepository.Candidate>()
        /** 这次回复里真正撤掉的暂存：它们按“已撤回”结算，既不算新写入，也不再指向旧记录。 */
        val retracted=mutableSetOf<String>()
        val committedWritten=mutableListOf<String>()
        val validSources=validWriteEvidence(db)
        for(i in 0 until stages.length()){
            val op=stages.getJSONObject(i);val evidence=ImmediateMemoryEvidence.revalidate(op,validSources);val target=if(op.isNull("target_id"))null else op.getString("target_id");var old=target?.let{repo.memory(db,turn.friendId,it)}
            val candidate=if(op.isNull("candidate"))null else (resolved[op.getString("candidate")]?:repo.candidates(db,turn.friendId).firstOrNull{it.id==op.getString("candidate")&&it.valid})?:throw ProcessingRejected("SOURCE_CHANGED")
            if(target!=null&&old!=null)rejectUnless(old.version==(written[target]?:op.getInt("target_version")),"SOURCE_CHANGED")
            if(target!=null&&old==null)rejectUnless(candidate!=null&&candidate.targetId==null,"SOURCE_CHANGED")
            val base=ImmediateMemoryEvidence.base(old,candidate?.proposed,candidate?.id in resolved)
            val kind=op.getString("op")
            val hasTime=op.has("time_text")&&!op.isNull("time_text");val hasDateType=op.has("date_type")&&!op.isNull("date_type")
            val expression=if(!hasTime&&!hasDateType)base?.dateExpression else if(hasTime&&(!hasDateType||op.optString("date_type")!="habit"))op.optString("time_text").takeIf{it.isNotBlank()} else null
            val dateType=if(hasDateType)op.getString("date_type") else base?.dateType
            val content=if(!op.optBoolean("content_supplied")&&base!=null)base.text else op.getString("content")
            val dates=if(!hasTime&&!hasDateType)base?.eventDate to base?.annualMonthDay else ImmediateMemoryEvidence.dates(op,evidence)
            val eventDate=dates.first
            val category=if(!op.optBoolean("category_supplied")&&base!=null)base.category else MemoryCategory.valueOf(op.getString("category"))
            val about=if(!op.optBoolean("about_supplied")&&base!=null)base.about else MemoryAbout.valueOf(op.getString("about"))
            val id=old?.id?:candidate?.proposed?.id?:stagedId(op.getString("digest"))
            val tags=op.optJSONArray("tags")?.let{a->MemoryFacets.tags((0 until a.length()).map{a.getString(it)})}?:old?.tags?:emptyList()
            var value=StoredMemory(id,turn.friendId,category,content,when(kind){"cancel"->MemoryLife.CANCELLED;"complete"->MemoryLife.COMPLETED;"retract"->MemoryLife.RETRACTED;else->old?.life?:MemoryLife.ACTIVE},old?.core?:false,old?.locked?:false,false,(old?.version?:0)+1,true,expression,eventDate,MemoryEvidenceRules.merge(base?.evidence.orEmpty(),listOf(evidence)),about,tags,old?.dueExpression,old?.dueDate,old?.expiresAt,dateType,dates.second)
            value=MemoryForgetting.metadata(value,op,old)
            if(kind=="add"&&old==null&&candidate==null){
                old=repo.memories(db,turn.friendId).firstOrNull{it.valid&&MemoryEvidenceRules.sameFact(it,value)&&MemoryEvidenceRules.overlaps(it.evidence,listOf(evidence))}
                old?.let{value=value.copy(id=it.id,version=it.version+1,evidence=MemoryEvidenceRules.merge(it.evidence,listOf(evidence)))}
            }
            val digest=op.getString("digest")
            val doubt=if(op.isNull("doubt"))"" else op.optString("doubt")
            val protected=old?.locked==true||old?.manual==true||doubt.isNotBlank()
            // 已失效或非进行中的旧记忆不再直接改写，先交给人确认；暂存时的说明与此一致。
            val keepsProtection=protected||(kind in setOf("add","update")&&!memoryStageWritesDirectly(kind,old?.locked==true,old?.manual==true,doubt,old?.life))
            if(kind!="retract"&&candidate==null&&doubt.isBlank()&&old!=null&&MemoryEvidenceRules.repeated(old,value,listOf(evidence))){
                written[old.id]=old.version;linked[digest]=old.id
            }else if(keepsProtection){
                repo.candidate(db,turn.friendId,target,value,"本轮澄清建议，人工或锁定内容保持保护；$doubt","tool-candidate-"+stableDigest(turn.id+digest).take(40))
            }else{
                if(kind=="retract"){
                    // 真正撤回只删除记忆行，原聊天保留；同批指向这一行的回执一并改成已撤回。
                    if(old!=null){
                        repo.deleteMemory(db,old)
                        committedWritten.removeAll{it==old.id}
                        linked.filterValues{it==old.id}.keys.toList().forEach{linked.remove(it);retracted.add(it)}
                    }
                    retracted.add(digest)
                }else{
                    repo.saveMemory(db,value);written[value.id]=value.version;linked[digest]=value.id
                    committedWritten+=value.id
                }
                if(candidate!=null){db.update("memory_candidates",ContentValues().apply{put("resolved",1)},"id=? AND friend_id=?",arrayOf(candidate.id,turn.friendId));resolved[candidate.id]=candidate}
            }
            val provisional=op.optString("staged_id")
            if(provisional.isNotEmpty() && linked[digest]!=provisional){
                db.execSQL("UPDATE companion_opportunities SET memory_id=? WHERE role=? AND memory_id=?",arrayOf(linked[digest],turn.friendId,provisional))
            }
        }
        db.delete("preferences","key=?",arrayOf(stageKey))
        // The receipt may only offer the row this transaction really wrote.
        ChatToolJournal.linkMemory(db,turn.id,turn.attempt,linked,retracted,recoveredWrites)
        if(committedWritten.isNotEmpty())MemoryReferenceHistory.appendWritten(db,turn.friendId,turn.userMessageId,committedWritten)
        return true
    }
    /** Same cleanup as ChatLedger.discardStaged: unlink staged memory ids from pending appointments and drop stages. */
    private fun discardStaged(db:SQLiteDatabase){
        val raw=pref(stageKey)?:return
        val stages=JSONArray(raw)
        for(i in 0 until stages.length()){
            val staged=stages.getJSONObject(i).optString("staged_id")
            if(staged.isNotEmpty())db.execSQL("""UPDATE companion_opportunities SET memory_id=NULL
                WHERE role=(SELECT friend_id FROM chat_turns WHERE id=?) AND memory_id=?
                AND NOT EXISTS(SELECT 1 FROM memory_current WHERE friend_id=role AND id=?)""",arrayOf(turn.id,staged,staged))
        }
        db.delete("preferences","key=?",arrayOf(stageKey))
    }
}

internal fun voiceRejection(result: TextChatResult, request: TextChatRequest): VoiceReason? {
    val sawVoice = when (result) {
        is TextChatResult.Failure -> result.rejectedVoiceCall
        is TextChatResult.Success -> result.toolCalls.any { it.name == OrderedChatReply.TOOL_NAME }
    }
    if (!sawVoice) return null
    if (request.tools.none { toolNameOf(it) == OrderedChatReply.TOOL_NAME }) return VoiceReason.NOT_OFFERED
    if (result !is TextChatResult.Failure) return null
    return when (result.reason) {
        ChatFailure.TOOLS_UNAVAILABLE, ChatFailure.FORMAT, ChatFailure.REPLY_TEXT_INVALID -> VoiceReason.INVALID_CALL
        else -> VoiceReason.INCOMPLETE_RESPONSE
    }
}

internal fun finishVoiceTool(result:TextChatResult.Success,displayReasoning:String,offeredVoice:VoiceTarget?,
    voiceTarget:(()->VoiceTarget?)?,trace:VoiceTrace,onReply:(OrderedChatReply.Parsed)->Unit={},accept:(RequestedVoiceReply)->Unit):TextChatResult {
    val speech=result.toolCalls.singleOrNull()?.takeIf{it.name==OrderedChatReply.TOOL_NAME}
    val reply=speech?.let { OrderedChatReply.parse(it.arguments) }
    if(reply==null) {
        trace.rejected(offeredVoice,VoiceReason.INVALID_CALL)
        return TextChatResult.Failure(ChatFailure.REPLY_TEXT_INVALID)
    }
    val sentence=OrderedChatReply.body(reply.parts)
    onReply(reply)
    if(offeredVoice!=null && voiceTarget?.invoke()==offeredVoice) {
        accept(RequestedVoiceReply(sentence,offeredVoice))
        trace.record(VoiceStage.TOOL,VoiceStatus.ACCEPTED)
    } else {
        trace.rejected(offeredVoice,VoiceReason.TARGET_CHANGED)
        ChatVoiceDiagnostics.outcome(trace,VoiceStatus.TEXT_FALLBACK,VoiceReason.TARGET_CHANGED)
    }
    return result.copy(text=sentence,toolCalls=emptyList(),continuation=null,displayReasoning=displayReasoning)
}
