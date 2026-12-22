package app.lianxu.independent

import android.database.sqlite.SQLiteDatabase
import com.google.gson.Gson

internal data class RoleReplayRow(val source:SourceRef,val proposal:ExperienceProposal,val committed:Boolean,val replyId:Long?,val reply:String?,val readAt:Long?,val requestedAt:Long?,val input:String,val at:Long,val zone:String?=null)
internal class RoleReplay(val entries:List<RoleEntry>,val actions:List<RoleActualAction>){
    private var usedActions:List<RoleActualAction>?=null
    private var usedControls:Map<String,LearningControl>?=null
    private var learning=emptyList<RoleLearningState>()
    fun learningFor(actual:List<RoleActualAction>,controls:Map<String,LearningControl>):List<RoleLearningState>{
        if(usedActions!=actual || usedControls!=controls){
            learning=RoleLearningProjector.project(entries,actual,controls)
            usedActions=actual;usedControls=controls
        }
        return learning
    }
}

/** Scoped to a single send. Check the actual projection inputs, including edits and read receipts. */
internal class RoleReplayCache {
    private val proposals=mutableMapOf<SourceRef,Pair<String,ExperienceProposal>>()
    fun proposal(gson:Gson,ref:SourceRef,raw:String):ExperienceProposal {
        val prior=proposals[ref]
        if(prior!=null && prior.first==raw)return prior.second
        return gson.fromJson(raw,ExperienceProposal::class.java).also{proposals[ref]=raw to it}
    }
    private var savedRole:String?=null
    private var savedRows:List<RoleReplayRow>?=null
    private var savedActions:List<RoleActualAction>?=null
    private var savedKnown:Map<Long,SourceRef>?=null
    private var saved:RoleReplay?=null
    fun resolve(role:String,rows:List<RoleReplayRow>,raw:List<RoleActualAction>,known:Map<Long,SourceRef>):RoleReplay {
        if(savedRole==role && savedRows==rows && savedActions==raw && savedKnown==known) return requireNotNull(saved)
        return replayRoleHistory(role,rows,raw,known).also {
            savedRole=role;savedRows=rows;savedActions=raw;savedKnown=known;saved=it
        }
    }
}

/** Rows arrive in increasing user-message order. Each stored flow needs only its declared evidence. */
internal fun replayRoleHistory(role:String,rows:List<RoleReplayRow>,raw:List<RoleActualAction>,known:Map<Long,SourceRef>):RoleReplay {
    val bySource=rows.associateBy{it.source}
    val byReply=raw.associateBy{it.replyId}
    val accepted=linkedMapOf<SourceRef,RoleEntry>()
    val learningOrigins=mutableMapOf<String,Long>()
    fun allowed(a:RoleActualAction):Boolean {
        if(bySource[a.source]?.proposal?.understanding!=null && a.source !in accepted)return false
        // A saved proactive reply can explicitly cite learning established by another turn.
        // Withdrawing that origin invalidates this influence even if the opportunity source survives.
        return !a.situation.startsWith("proactive_") || a.usedLearningIds.all { id ->
            learningOrigins[id]?.let{it<a.replyId}==true
        }
    }
    val learning=RoleLearningProjector.Accumulator(emptyMap()){id->byReply[id]?.takeIf(::allowed)}
    for(row in rows) {
        val flow=row.proposal.understanding?:continue
        val valid=runCatching {
            val considered=(flow.consideredLearningIds+flow.usedLearningIds+listOfNotNull(flow.learning?.id)).distinct().mapNotNull(learning.states::get)
            val priorEntries=(flow.dependencies.map{it.source}+considered.map{it.source}).distinct().mapNotNull(accepted::get)
            val priorActions=(flow.dependencies.mapNotNull{it.messageId}+flow.feedback.map{it.actionMessage}).distinct()
                .mapNotNull(byReply::get).filter{it.replyId<row.source.turnId && allowed(it)}
            val context=RoleContext(role,row.source,known,priorEntries,priorActions,considered,emptyList())
            RoleUnderstandingContract.validateAccepted(flow,context,row.input,stored=true)
        }.isSuccess
        if(valid){
            val entry=RoleEntry(row.source,flow,byReply[row.replyId],row.proposal.claimKind,row.at,row.zone)
            accepted[row.source]=entry
            learning.append(entry)
            flow.learning?.takeIf{it.phase=="propose"}?.let{learningOrigins.putIfAbsent(it.id,row.source.turnId)}
        }
    }
    return RoleReplay(accepted.values.toList(),raw.filter(::allowed))
}

internal suspend fun CompanionRepository.roleContext(role:String,current:SourceRef,cache:RoleReplayCache?=null,learningOnly:Boolean=false):RoleContext=ProcessingRepository(store).read{db->roleContext(db,role,current,cache,innerReview=learningOnly)}
internal fun CompanionRepository.roleContext(db:SQLiteDatabase,role:String,current:SourceRef=SourceRef(role,0,0),cache:RoleReplayCache?=null,relationView:RelationshipView?=null,innerReview:Boolean=false):RoleContext {
    val revisions=mutableMapOf<Long,SourceRef>()
    val completed=mutableMapOf<Long,SourceRef>()
    db.rawQuery("""SELECT t.user_message_id,t.source_revision,t.state FROM chat_turns t
        LEFT JOIN message_state m ON m.message_id=t.user_message_id
        LEFT JOIN companion_blocks b ON b.role=t.friend_id AND b.source_id=t.user_message_id
        WHERE t.friend_id=? AND COALESCE(m.deleted,0)=0 AND b.source_id IS NULL""",arrayOf(role)).use{c->
        while(c.moveToNext()){
            val ref=SourceRef(role,c.getLong(0),c.getLong(1))
            revisions[ref.turnId]=ref
            if(c.getString(2)=="COMPLETED")completed[ref.turnId]=ref
        }
    }
    val blocked=db.rawQuery("SELECT source_id FROM companion_blocks WHERE role=?",arrayOf(role)).use{c->buildSet{while(c.moveToNext())add(c.getLong(0))}}
    val rows=db.rawQuery("SELECT s.source_id,s.revision,s.proposal,s.committed,t.assistant_message_id,m.body,r.read_at,r.requested_at,u.body,u.created,t.source_zone FROM companion_sources s JOIN chat_turns t ON t.friend_id=s.role AND t.user_message_id=s.source_id AND t.source_revision=s.revision JOIN messages u ON u.id=t.user_message_id AND u.friend_id=s.role LEFT JOIN messages m ON m.id=t.assistant_message_id LEFT JOIN companion_receipts r ON r.message_id=t.assistant_message_id WHERE s.role=? ORDER BY s.source_id",arrayOf(role)).use{c->buildList{
        while(c.moveToNext()){
            val ref=SourceRef(role,c.getLong(0),c.getLong(1));if(revisions[ref.turnId]!=ref)continue
            val raw=c.getString(2)
            val p=runCatching{cache?.proposal(gson,ref,raw)?:gson.fromJson(raw,ExperienceProposal::class.java)}.getOrNull()?:continue
            add(RoleReplayRow(ref,p,c.getInt(3)==1,if(c.isNull(4))null else c.getLong(4),if(c.isNull(5))null else c.getString(5),if(c.isNull(6))null else c.getLong(6),if(c.isNull(7))null else c.getLong(7),c.getString(8),c.getLong(9),c.getString(10)))
        }
    }}
    val historyKnown=completed.apply { rows.forEach{put(it.source.turnId,it.source)} }
    val currentValid=current.turnId>0 && revisions[current.turnId]==current
    val known=if(currentValid && historyKnown[current.turnId]!=current) historyKnown+(current.turnId to current) else historyKnown
    val rawActions=rows.mapNotNull{row->
        if(!row.committed||row.replyId==null||row.reply==null||row.replyId in blocked)null else {
            val flow=row.proposal.understanding
            RoleActualAction(row.source,runCatching{flow?.selectedChoice()?.action}.getOrNull()?:"legacy_reply",flow?.appraisal?.situation?:"unknown",row.replyId,row.reply,
                flow?.usedLearningIds.orEmpty(),flow?.consideredLearningIds.orEmpty(),flow?.goal?.origin?:"unknown",row.readAt,row.requestedAt)
        }
    }.toMutableList()
    db.rawQuery("SELECT o.source_id,o.revision,m.id,m.body,r.read_at,r.requested_at,s.proposal,a.considered,a.used,o.kind,COALESCE(ms.revision,1) FROM companion_receipts r JOIN companion_opportunities o ON o.id=r.opportunity_id AND o.role=r.role JOIN messages m ON m.id=r.message_id AND m.friend_id=r.role LEFT JOIN message_state ms ON ms.message_id=m.id LEFT JOIN companion_sources s ON s.role=o.role AND s.source_id=o.source_id AND s.revision=o.revision LEFT JOIN companion_action_learning a ON a.message_id=r.message_id AND a.role=r.role WHERE r.role=? AND COALESCE(ms.deleted,0)=0",arrayOf(role)).use{c->while(c.moveToNext()){
        val id=c.getLong(2)
        val standalone=c.isNull(0)
        val ref=if(standalone)SourceRef(role,id,c.getLong(10))else SourceRef(role,c.getLong(0),c.getLong(1))
        val kind=if(standalone)c.getString(9).let{if(it=="history")"daily" else it} else if(c.isNull(6))"legacy_contact"else runCatching{gson.fromJson(c.getString(6),ExperienceProposal::class.java).understanding?.future?.kind}.getOrNull()?:"legacy_contact"
        val share=kind in setOf("interest_share","shared_continuation")
        val (considered,used)=ProactiveLearningUse.decode(if(c.isNull(7))null else c.getString(7),if(c.isNull(8))null else c.getString(8))
        val origin=when(kind){"interest_share"->"role_interest";"shared_continuation"->"shared_goal";"follow_up","actual_result"->"current_request";else->"unknown"}
        if((standalone||revisions[ref.turnId]==ref)&&id !in blocked)rawActions+=RoleActualAction(ref,if(share)"share"else"contact","proactive_$kind",id,c.getString(3),used,considered,origin,if(c.isNull(4))null else c.getLong(4),if(c.isNull(5))null else c.getLong(5))
    }}
    val replayKnown=if(current.turnId>(rows.lastOrNull()?.source?.turnId?:0))historyKnown else known
    val replay=cache?.resolve(role,rows,rawActions,replayKnown)?:replayRoleHistory(role,rows,rawActions,replayKnown)
    val entries=replay.entries
    val facts=rows.filter{it.proposal.memory.isNotBlank()}.map{CompanionExperience(it.source,it.proposal.memory,it.proposal.quote)}
    val actions=if(current.turnId==0L)replay.actions else replay.actions.filter{it.replyId<current.turnId}
    if(innerReview){
        val controls=LearningControls.read(db,role);val at=clock()
        return RoleContext(role,current,known,entries,actions,LearningControls.apply(replay.learningFor(actions,controls),controls,at),facts,learningControls=controls,projectionAt=at)
    }
    val view=relationView?:relationship(db,role)
    val relation=view.state
    val relationRows=view.inputs.filter{current.turnId==0L||it.source.turnId<current.turnId}
    val controls=LearningControls.read(db,role);val at=clock()
    return RoleContext(role,current,known,entries,actions,LearningControls.apply(replay.learningFor(actions,controls),controls,at),facts,relationRows,relation.promises,RelationshipRecall.recent(relationRows,relation,clock(),RelationshipRecall.resolver(ProcessingRepository(store),db,role,clock())),relation,controls,at)
}

/** Model-facing history omits inactive learning while the local evidence ledger stays complete. */
internal fun RoleContext.visibleLearning():RoleContext {
    val hidden=learning.filter{it.state=="faded" || it.evidenceDays!=null && !it.eligible || learningControls[it.id]?.paused==true}.mapTo(mutableSetOf()){it.id}
    learningControls.filterValues{it.deleted}.keys.let(hidden::addAll)
    if(hidden.isEmpty())return this
    fun RoleActualAction.visible()=copy(usedLearningIds=usedLearningIds-hidden,consideredLearningIds=consideredLearningIds-hidden)
    return copy(learning=learning.filterNot{it.id in hidden},actions=actions.map{it.visible()},entries=entries.map{entry->
        val flow=entry.flow
        entry.copy(action=entry.action?.visible(),flow=flow.copy(learning=flow.learning?.takeUnless{it.id in hidden},
            usedLearningIds=flow.usedLearningIds-hidden,consideredLearningIds=flow.consideredLearningIds-hidden))
    })
}

internal fun RoleContext.prompt(now:Long=System.currentTimeMillis(),zone:java.time.ZoneId=java.time.ZoneId.systemDefault()):String=buildString{
    val refs=mutableListOf<String>()
    append("[相处中留下的看法、习惯与主动交流]\n")
    learning.filter{it.eligible}.forEachIndexed{i,item->val label="看法和习惯${i+1}"
        append("$label（${when(item.kind){"interest"->"兴趣";"habit"->"习惯";"viewpoint"->"看法";else->"其他学习"}}）：${item.content}；${item.familiarity}，适用于${item.scope}；${when(item.state){"candidate"->"只是刚形成的想法";"developing"->"还在尝试，可以修正";"active"->"目前已经确定";else->"还不确定能否沿用"}}；${item.reason}。当前明确请求优先，不需要对方批准才能形成看法。\n")
        refs+="$label：变化 ${item.id}，版本 ${item.version}；${ExperiencePresentation.reference(item.source)}"
    }
    val ordinary=entries.mapNotNull{it.action?.replyId}.toSet()
    actions.filter{it.replyId !in ordinary&&it.situation.startsWith("proactive_")}.forEachIndexed{i,a->val label="主动交流${i+1}"
        append("$label（${when(a.situation){"proactive_interest_share"->"分享兴趣";"proactive_shared_continuation"->"接着共同的话题";"proactive_follow_up"->"回访";"proactive_actual_result"->"了解实际结果";else->"主动联系"}}）：你确实主动说过「${a.reply}」。\n")
        refs+="$label：回复 ${a.replyId}；${ExperiencePresentation.reference(a.source)}"+if(a.usedLearningIds.isEmpty())""else"；当时使用的变化 ${a.usedLearningIds.joinToString()}"
    }
    append("这些是相处中自然长出的看法与习惯，供你聊天参考；稳定身份与核心原则不变，可以有你自己的判断和脾气。")
    if(refs.isNotEmpty())append("\n${ExperiencePresentation.REFS}\n").append(refs.joinToString("\n"))
}
