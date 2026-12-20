package app.lianxu.independent

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import com.google.gson.Gson
import org.json.JSONArray
import java.util.UUID

internal data class CompanionSnapshot(val role:String,val epoch:Long,val policyVersion:Long,val characterStamp:String,
    val sources:List<SourceRef>,val prompt:String,val policy:String,val overview:String="",val learning:List<RoleLearningState> = emptyList(),val references:List<PromptReference> = emptyList(),
    val persona:UserPersona=UserPersona(),val roleProfile:String="",val replyPrompt:String="",val hasExperiences:Boolean=false,
    /** Proactive contact: shared numeric state and evidence, no canned summary or template tone. */
    val proactivePrompt:String="",val contactMemories:Map<String,Int>?=null,val innerVersions:List<String>?=null,val wakeCare:String?=null,val wakeCareLine:String?=null)
internal data class CompanionOpportunity(val id:String,val role:String,val source:Long,val revision:Long,val epoch:Long,
    val policyVersion:Long,val notBefore:Long,val expiresAt:Long,val reason:String,val state:String,val attempt:Int,val kind:String="history",val number:Int?=null,val repeats:Boolean=false,val memoryId:String?=null,val localMinute:Int=0)
internal data class CompanionReceipt(val messageId:Long,val readAt:Long?,val requestedAt:Long?,val observedAt:Long?,val clickedAt:Long?,val delivery:String)


/** One phone-local authority. Network work must happen outside these transactions. */
internal class CompanionRepository(internal val store:Store,private val now:()->Long=System::currentTimeMillis) {
    internal fun clock()=now()
    private val repo=ProcessingRepository(store)
    internal val gson=Gson()
    companion object {
        /** Same transaction as the new user message: earlier proactive receipts end immediately. */
        fun markReadBefore(db:SQLiteDatabase,role:String,upToMessageId:Long,at:Long):Int=db.update("companion_receipts",
            ContentValues().apply{put("read_at",at)},"role=? AND read_at IS NULL AND message_id<?",
            arrayOf(role,upToMessageId.toString()))
        fun create(db:SQLiteDatabase){
            db.execSQL("CREATE TABLE IF NOT EXISTS companion_vectors(role TEXT NOT NULL,source_id INTEGER NOT NULL,revision INTEGER NOT NULL,config_stamp TEXT NOT NULL,fingerprint TEXT NOT NULL,dimension INTEGER NOT NULL,vector TEXT NOT NULL,PRIMARY KEY(role,source_id),FOREIGN KEY(role,source_id) REFERENCES messages(friend_id,id) ON DELETE CASCADE)")
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS messages_role_id ON messages(friend_id,id)")
            db.execSQL("CREATE TABLE IF NOT EXISTS companion_state(role TEXT PRIMARY KEY REFERENCES friends(id) ON DELETE CASCADE,epoch INTEGER NOT NULL DEFAULT 0,policy_version INTEGER NOT NULL DEFAULT 0,policy TEXT NOT NULL DEFAULT 'disabled',owner TEXT NOT NULL DEFAULT '')")
            db.execSQL("CREATE TABLE IF NOT EXISTS companion_sources(role TEXT NOT NULL REFERENCES friends(id) ON DELETE CASCADE,source_id INTEGER NOT NULL REFERENCES messages(id) ON DELETE CASCADE,revision INTEGER NOT NULL,created INTEGER NOT NULL,proposal TEXT NOT NULL,committed INTEGER NOT NULL DEFAULT 0,PRIMARY KEY(role,source_id,revision),FOREIGN KEY(role,source_id) REFERENCES messages(friend_id,id) ON DELETE CASCADE)")
            db.execSQL("CREATE TABLE IF NOT EXISTS companion_blocks(role TEXT NOT NULL REFERENCES friends(id) ON DELETE CASCADE,source_id INTEGER NOT NULL,PRIMARY KEY(role,source_id))")
            db.execSQL("CREATE TABLE IF NOT EXISTS companion_uses(role TEXT NOT NULL REFERENCES friends(id) ON DELETE CASCADE,turn_source INTEGER NOT NULL,source_id INTEGER NOT NULL,revision INTEGER NOT NULL,PRIMARY KEY(role,turn_source,source_id))")
            db.execSQL("CREATE TABLE IF NOT EXISTS companion_opportunities(id TEXT PRIMARY KEY,role TEXT NOT NULL REFERENCES friends(id) ON DELETE CASCADE,source_id INTEGER,revision INTEGER NOT NULL,epoch INTEGER NOT NULL,policy_version INTEGER NOT NULL,not_before INTEGER NOT NULL,expires_at INTEGER NOT NULL,reason TEXT NOT NULL,state TEXT NOT NULL,attempt INTEGER NOT NULL DEFAULT 0,owner TEXT NOT NULL DEFAULT '',FOREIGN KEY(role,source_id) REFERENCES messages(friend_id,id) ON DELETE CASCADE)")
            db.execSQL("CREATE TABLE IF NOT EXISTS companion_receipts(message_id INTEGER PRIMARY KEY REFERENCES messages(id) ON DELETE CASCADE,role TEXT NOT NULL REFERENCES friends(id) ON DELETE CASCADE,opportunity_id TEXT UNIQUE,delivery TEXT NOT NULL,claim_owner TEXT NOT NULL DEFAULT '',claimed_at INTEGER,requested_at INTEGER,observed_at INTEGER,clicked_at INTEGER,read_at INTEGER,FOREIGN KEY(role,message_id) REFERENCES messages(friend_id,id) ON DELETE CASCADE)")
            // v8: learning IDs that a formally saved proactive message considered/used (JSON string arrays).
            db.execSQL("CREATE TABLE IF NOT EXISTS companion_action_learning(message_id INTEGER PRIMARY KEY REFERENCES messages(id) ON DELETE CASCADE,role TEXT NOT NULL REFERENCES friends(id) ON DELETE CASCADE,considered TEXT NOT NULL,used TEXT NOT NULL,judgment TEXT NOT NULL DEFAULT '',FOREIGN KEY(role,message_id) REFERENCES messages(friend_id,id) ON DELETE CASCADE)")
        }
        /** Deny old raw dialogue and derivatives immediately, including legacy extraction. */
        fun aiAllowed(db:SQLiteDatabase,role:String,id:Long):Boolean {
            return !db.rawQuery("SELECT 1 FROM companion_blocks WHERE role=? AND source_id=?",arrayOf(role,id.toString())).use{it.moveToFirst()}
        }
        fun bump(db:SQLiteDatabase,role:String,keepAppointments:Boolean=false,sourceOnly:Boolean=false){
            db.execSQL("INSERT OR IGNORE INTO companion_state(role,owner) VALUES(?,?)",arrayOf<Any>(role,CompanionRuntime.owner))
            db.execSQL("UPDATE companion_state SET epoch=epoch+1 WHERE role=?",arrayOf<Any>(role))
            db.execSQL("UPDATE companion_opportunities SET state='queued',owner='',attempt=attempt+1 WHERE role=? AND state='running'",arrayOf<Any>(role))
            if(!keepAppointments){
                // Automatic thoughts can depend on the changed material. Promises have their own original source and revision.
                db.execSQL("""UPDATE companion_opportunities SET state='cancelled' WHERE role=? AND ((state IN ('queued','failed') AND ?=0 AND kind='wake') OR (state='queued' AND source_id IS NOT NULL AND NOT EXISTS(
                    SELECT 1 FROM chat_turns t LEFT JOIN message_state m ON m.message_id=t.user_message_id LEFT JOIN companion_blocks b ON b.role=t.friend_id AND b.source_id=t.user_message_id
                    WHERE t.friend_id=companion_opportunities.role AND t.user_message_id=companion_opportunities.source_id AND t.source_revision=companion_opportunities.revision AND COALESCE(m.deleted,0)=0 AND b.source_id IS NULL)))""",arrayOf<Any>(role,if(sourceOnly)1 else 0))
            }
        }
    }
    private fun state(db:SQLiteDatabase,role:String):Triple<Long,Long,String> {
        db.execSQL("INSERT OR IGNORE INTO companion_state(role,owner) VALUES(?,?)",arrayOf<Any>(role,CompanionRuntime.owner))
        return db.rawQuery("SELECT epoch,policy_version,policy FROM companion_state WHERE role=?",arrayOf(role)).use{it.moveToFirst();Triple(it.getLong(0),it.getLong(1),it.getString(2))}
    }
    internal fun refCurrent(db:SQLiteDatabase,r:SourceRef)=!db.rawQuery("SELECT 1 FROM companion_blocks WHERE role=? AND source_id=?",arrayOf(r.characterId,r.turnId.toString())).use{it.moveToFirst()}&&db.rawQuery("SELECT 1 FROM chat_turns t LEFT JOIN message_state ms ON ms.message_id=t.user_message_id WHERE t.friend_id=? AND t.user_message_id=? AND t.source_revision=? AND COALESCE(ms.deleted,0)=0",arrayOf(r.characterId,r.turnId.toString(),r.version.toString())).use{it.moveToFirst()}
    private fun sourceRefs(db:SQLiteDatabase,role:String):List<SourceRef> =
        db.rawQuery("""SELECT t.user_message_id,t.source_revision FROM chat_turns t
            LEFT JOIN message_state m ON m.message_id=t.user_message_id
            LEFT JOIN companion_blocks b ON b.role=t.friend_id AND b.source_id=t.user_message_id
            WHERE t.friend_id=? AND COALESCE(m.deleted,0)=0 AND b.source_id IS NULL AND
            (t.state='COMPLETED' OR EXISTS(SELECT 1 FROM companion_sources s
                WHERE s.role=t.friend_id AND s.source_id=t.user_message_id AND s.revision=t.source_revision))
            ORDER BY t.user_message_id""",arrayOf(role)).use{c->buildList{while(c.moveToNext())add(SourceRef(role,c.getLong(0),c.getLong(1)))}}
    private fun sourcesCurrent(db:SQLiteDatabase,s:CompanionSnapshot):Boolean {
        // Both freshly built and persisted snapshots retain user-message order; an accounting
        // batch may hold only a prefix. New sources outside that set do not invalidate it.
        val refs=s.sources
        if(refs.isEmpty())return true
        val expected=if((1 until refs.size).any{refs[it].turnId<refs[it-1].turnId})refs.sortedBy{it.turnId} else refs
        return db.rawQuery("""SELECT t.user_message_id,t.source_revision FROM chat_turns t
            LEFT JOIN message_state m ON m.message_id=t.user_message_id
            LEFT JOIN companion_blocks b ON b.role=t.friend_id AND b.source_id=t.user_message_id
            WHERE t.friend_id=? AND COALESCE(m.deleted,0)=0 AND b.source_id IS NULL
            ORDER BY t.user_message_id""",arrayOf(s.role)).use{c->
            var i=0
            while(i<expected.size && c.moveToNext()){
                val next=expected[i];val id=c.getLong(0)
                if(id<next.turnId)continue
                if(id!=next.turnId)return@use false
                val version=c.getLong(1)
                do{
                    val ref=expected[i++]
                    if(ref.characterId!=s.role || ref.version!=version)return@use false
                }while(i<expected.size && expected[i].turnId==id)
            }
            i==expected.size
        }
    }
    suspend fun sourceFor(turn:ChatTurn):SourceRef=repo.read{db->db.rawQuery("SELECT source_revision FROM chat_turns WHERE id=? AND friend_id=? AND user_message_id=? AND state='PENDING' AND attempt=?",arrayOf(turn.id,turn.friendId,turn.userMessageId.toString(),turn.attempt.toString())).use{check(it.moveToFirst());SourceRef(turn.friendId,turn.userMessageId,it.getLong(0))}}
    suspend fun beginInput(role:String)=repo.tx{db->
        state(db,role)
        db.execSQL("UPDATE companion_state SET epoch=epoch+1 WHERE role=?",arrayOf<Any>(role))
        // Input invalidates an execution snapshot, not the user's saved future reasons.
        opportunities(db,"role=? AND state='running'",arrayOf(role)).forEach{requeue(db,it)}
    }
    suspend fun policy(role:String)=repo.tx{state(it,role).third}
    suspend fun setPolicy(role:String,enabled:Boolean,owner:String)=repo.tx{db->
        check(db.rawQuery("SELECT 1 FROM friends WHERE id=?",arrayOf(role)).use{it.moveToFirst()}){"角色已不存在"}
        if(state(db,role).third==(if(enabled)"enabled" else "paused_by_user"))return@tx
        if(!enabled)db.execSQL("UPDATE companion_opportunities SET state='cancelled' WHERE role=? AND state IN ('queued','running','paused','failed')",arrayOf(role))
        db.execSQL("UPDATE companion_state SET policy=?,policy_version=policy_version+1,owner=? WHERE role=?",arrayOf<Any>(if(enabled)"enabled"else"paused_by_user",owner,role))
        if(enabled){
            db.execSQL("UPDATE companion_opportunities SET state='queued',policy_version=(SELECT policy_version FROM companion_state WHERE role=?) WHERE role=? AND state='paused' AND not_before>?",arrayOf<Any>(role,role,now()))
            opportunities(db,"role=? AND state='paused' AND repeats=1 AND not_before<=?",arrayOf(role,now().toString())).forEach{ContactSchedule.advance(db,it,now())}
            db.execSQL("UPDATE companion_opportunities SET state='expired' WHERE role=? AND state='paused' AND not_before<=?",arrayOf<Any>(role,now()))
            if(ContactPace.read(db,role,now()).lastUser>0)ContactSchedule.anchor(db,role,now())
        }else db.execSQL("UPDATE companion_state SET next_due=0 WHERE role=?",arrayOf(role))
    }
    /** The toolbox list must not create states merely by displaying roles. */
    internal suspend fun contactPolicies()=repo.read{db->db.rawQuery("SELECT f.id,COALESCE(c.policy,'disabled') FROM friends f LEFT JOIN companion_state c ON c.role=f.id",null).use{c->buildMap{while(c.moveToNext())put(c.getString(0),c.getString(1))}}}
    suspend fun checkContinuity(owner:String)=repo.tx{db->
        // Owner is process execution identity; permission/version survive normal recreation.
        // A local result survives process identity rollover only if it matched the role before rollover.
        db.execSQL("""UPDATE received_chat_replies SET companion_epoch=companion_epoch+1 WHERE EXISTS(
            SELECT 1 FROM chat_turns t JOIN companion_state s ON s.role=t.friend_id
            WHERE t.id=received_chat_replies.turn_id AND t.attempt=received_chat_replies.attempt
            AND t.state='PENDING' AND s.owner<>? AND s.epoch=received_chat_replies.companion_epoch)""",arrayOf<Any>(owner))
        db.execSQL("UPDATE companion_state SET epoch=epoch+1,owner=? WHERE owner<>?",arrayOf<Any>(owner,owner))
        opportunities(db,"state='running' AND owner<>?",arrayOf(owner)).forEach{requeue(db,it)}
        opportunities(db,"state='queued'",emptyArray()).forEach{settlePermission(db,it)}
        db.execSQL("UPDATE companion_receipts SET delivery='unknown' WHERE delivery='claimed' AND claim_owner<>?",arrayOf<Any>(owner))
    }
    suspend fun cached(turn:ChatTurn):ExperienceProposal?=repo.read{db->db.rawQuery("SELECT s.proposal FROM companion_sources s JOIN chat_turns t ON t.friend_id=s.role AND t.user_message_id=s.source_id AND t.source_revision=s.revision WHERE t.id=?",arrayOf(turn.id)).use{if(it.moveToFirst())gson.fromJson(it.getString(0),ExperienceProposal::class.java)else null}}
    suspend fun experiences(role:String)=repo.read{experiences(it,role)}
    internal fun experiences(db:SQLiteDatabase,role:String):List<CompanionExperience> = db.rawQuery("""SELECT s.source_id,s.revision,s.proposal
        FROM companion_sources s JOIN chat_turns t ON t.friend_id=s.role AND t.user_message_id=s.source_id AND t.source_revision=s.revision
        LEFT JOIN message_state ms ON ms.message_id=t.user_message_id LEFT JOIN companion_blocks b ON b.role=s.role AND b.source_id=s.source_id
        WHERE s.role=? AND COALESCE(ms.deleted,0)=0 AND b.source_id IS NULL ORDER BY s.source_id,s.revision""",arrayOf(role)).use{c->buildList{
        while(c.moveToNext()){val source=SourceRef(role,c.getLong(0),c.getLong(1));val p=gson.fromJson(c.getString(2),ExperienceProposal::class.java)
            if(p.memory.isNotBlank())add(CompanionExperience(source,p.memory,p.quote))}
    }}
    suspend fun snapshot(role:String,query:String="",semantic:Map<SourceRef,Double> = emptyMap(),tokenBudget:Int=Int.MAX_VALUE,cache:RoleReplayCache?=null):CompanionSnapshot=repo.tx{db->snapshot(db,role,query,semantic,tokenBudget,cache)}
    private fun snapshot(db:SQLiteDatabase,role:String,query:String="",semantic:Map<SourceRef,Double> = emptyMap(),tokenBudget:Int=Int.MAX_VALUE,cache:RoleReplayCache?=null):CompanionSnapshot {
        val s=state(db,role);val refs=sourceRefs(db,role);val currentRefs=refs.toHashSet()
        val rows=db.rawQuery("SELECT source_id,revision,created,proposal,committed FROM companion_sources WHERE role=? ORDER BY created",arrayOf(role)).use{c->buildList{while(c.moveToNext()){
            val ref=SourceRef(role,c.getLong(0),c.getLong(1))
            if(ref in currentRefs){
                val raw=c.getString(3)
                val proposal=cache?.proposal(gson,ref,raw)?:gson.fromJson(raw,ExperienceProposal::class.java)
                add(Triple(ref,c.getLong(2),proposal to (c.getInt(4)==1)))
            }
        }}}
        val latest=rows.lastOrNull{it.third.first.emotion!="unknown"}
        val support=rows.filter{it.third.second&&it.third.first.relationship=="appreciation"}
        val boundary=rows.count{it.third.second&&it.third.first.relationship=="boundary"}
        val facts=rows.filter{it.third.first.memory.isNotBlank()}
        val ranked=if(query.isBlank())facts.asReversed() else facts.map{it to maxOf(semantic[it.first]?:0.0,MemoryRecall.relevance(query,it.third.first.memory))}
            .filter{it.second>0}.sortedByDescending{it.second}.map{it.first}
        val materialNow=now()
        var remaining=tokenBudget.coerceAtLeast(0)
        val selected=ranked.take(repo.memoryRules(db).first.relatedCount).filter{r->val cost=ConservativeTokens.tokens(ExperiencePresentation.experience(r.first,r.second,r.third.first.memory,materialNow)+"\n");if(cost<=remaining){remaining-=cost;true}else false}
        val prompts=db.rawQuery("SELECT value FROM preferences WHERE key=?",arrayOf(RolePromptStore.key(role))).use{if(it.moveToFirst())RolePromptStore.decode(it.getString(0))else RolePrompts()}
        val template=RelationTemplate.named(prompts.relationTemplate)?:RelationTemplate.STEADY
        val changes=RelationStorage.read(db,role).changes
        val parameters=changes.lastOrNull{it.at<=materialNow}?.new?:changes.firstOrNull()?.old?:template.parameters
        val roleState=roleContext(db,role,cache=cache,innerReview=true)
        // The reply round uses this body without the tone line; the control lookup keeps the full body.
        // Reply and proactive contact share the same state/evidence, without a prescribed tone.
        val contactFacts=contactFacts(db,role,materialNow)
        val contactBoundary=if(s.third=="enabled")ExperiencePresentation.permission(s.third)+"；记下的时间只是再次考虑的机会，不保证提醒或送达。" else ""
        fun legacy(includeTone:Boolean,includeMessageState:Boolean=true)=buildString{

            if(includeTone)append(template.prompt(parameters)).append("\n")
            if(selected.isNotEmpty())append("[以前记下的经历，只在有关时参考；对方更正或要求忘掉时，以有效记录为准]\n")
            selected.forEach{(ref,created,p)->append(ExperiencePresentation.experience(ref,created,p.first.memory,materialNow)).append('\n')}
            if(latest!=null)append("${ExperiencePresentation.at(latest.second,materialNow)}，当时观察到对方看起来${ExperiencePresentation.emotion(latest.third.first.emotion)}；这是过去的观察，不能断言现在仍然如此。\n${ExperiencePresentation.REFS}\n这次心情观察：${ExperiencePresentation.reference(latest.first)}\n")
            append("用户表达记录：${support.size}条明确感谢；${boundary}条明确边界。这不是角色感受、亲密分或信任分；不能靠计数替代角色评价。未回复不扣信任，不能威胁或惩罚。\n")
            if(!repo.memoryRules(db).first.adaptiveContext)append(roleState.prompt(materialNow)).append('\n')
            append("$contactBoundary${ExperiencePresentation.READ_STATE_RULE}")
            if(includeMessageState)append('\n').append(contactFacts)
        }
        val legacyPrompt=legacy(true)
        val replyPrompt=legacy(false)
        val overview=buildString{
            append("已保存的新经历：${facts.size}条。\n")
            facts.lastOrNull()?.let{r->append("最近一条（来源消息${r.first.turnId}）：\n${r.third.first.memory}\n依据原句：${r.third.first.quote}\n")}
            latest?.let{r->val label=when(r.third.first.emotion){"calm"->"平静";"happy"->"开心";"sad"->"难过";"anxious"->"焦虑";"angry"->"生气";else->"未知"};append("最近情绪观察：$label，来源消息${r.first.turnId}。这是历史记录，不是此刻结论。\n")}
            append("关系线索：${support.size}条明确感谢，${boundary}条明确边界。未回复不扣信任。")
        }
        val adaptive=repo.memoryRules(db).first.adaptiveContext
        val viewBudget=minOf(tokenBudget.coerceAtLeast(0),4096)
        val stateView=if(adaptive)AdaptiveContext.roleView(roleState,query,viewBudget/2,semantic)else roleState
        val contextRefs=buildList{
            add(PromptReference(CompanionPrompt.TONE_LABEL,template.prompt(parameters),true))
            add(PromptReference("当前权限与交流边界","$contactBoundary${ExperiencePresentation.READ_STATE_RULE}未回复不扣信任，不能威胁或惩罚。",true))
            if(contactFacts.isNotBlank())add(PromptReference(ExperiencePresentation.MESSAGE_STATE_LABEL,contactFacts,true))
            add(PromptReference("本轮可用的角色状态","下面是过去的理解，以及仍有效的看法和习惯；没有提到的事不代表从未发生。\n"+stateView.prompt(materialNow),priority=1.1))
            facts.forEach{(ref,created,p)->add(PromptReference("${ExperiencePresentation.at(created,materialNow)}记下的经历",p.first.memory+"\n${ExperiencePresentation.REFS}\n这段经历：${ExperiencePresentation.reference(ref)}",mandatory=p.first.relationship=="boundary",memoryId="experience:${ref.turnId}@${ref.version}",related=true,sources=setOf(ref),priority=maxOf(semantic[ref]?:0.0,MemoryRecall.relevance(query,p.first.memory))))}
        }
        val prompt=if(adaptive)AdaptiveContext.references(query,contextRefs,viewBudget).joinToString("\n\n"){it.label+":\n"+it.text}else legacyPrompt
        // Same completed state as ordinary chat; the model interprets it alongside recent dialogue.
        val proactivePrompt=(if(adaptive)AdaptiveContext.references(query,proactiveReferences(contextRefs),viewBudget).joinToString("\n\n"){it.label+":\n"+it.text}
            else legacy(false,includeMessageState=false))
        val persona=store.persona(db)
        val profile=CompanionPrompt.profile(repo.friend(db,role),prompts,persona)
        return CompanionSnapshot(role,s.first,s.second,repo.characterStamp(db,role),refs,prompt,s.third,overview,roleState.learning,contextRefs,persona,profile,replyPrompt,selected.isNotEmpty(),proactivePrompt)
    }
    /** Front-stage chat stays valid across proactive-contact permission toggles; background contact keeps the full check. */
    internal fun chatCurrent(db:SQLiteDatabase,s:CompanionSnapshot):Boolean {
        val st=state(db,s.role)
        return st.first==s.epoch&&repo.characterStamp(db,s.role)==s.characterStamp&&store.persona(db)==s.persona&&sourcesCurrent(db,s)&&contactMemoriesCurrent(db,s) && (s.innerVersions.isNullOrEmpty() || InnerEvents.view(db,s.role,InnerPurpose.CHAT,now()).current.map{it.id}.containsAll(s.innerVersions))
    }
    internal fun current(db:SQLiteDatabase,s:CompanionSnapshot):Boolean {
        val st=state(db,s.role)
        return st.second==s.policyVersion&&chatCurrent(db,s)
    }
    private fun contactMemoriesCurrent(db:SQLiteDatabase,s:CompanionSnapshot):Boolean {
        val versions=s.contactMemories?:return true
        if(s.learning.isNotEmpty()){
            val available=roleContext(db,s.role,innerReview=true).learning.filter{it.eligible}.associateBy{it.id}
            if(s.learning.any{prior->available[prior.id]?.let{it.source==prior.source && it.version==prior.version}!=true})return false
        }
        if(versions.isEmpty())return true
        val rows=versions.keys.mapNotNull{repo.memory(db,s.role,it)}
        return repo.usableMemories(db,s.role,rows).filter{it.life==MemoryLife.ACTIVE && (it.expiresAt?:Long.MAX_VALUE)>now()}.associate{it.id to it.version}==versions
    }
    suspend fun current(s:CompanionSnapshot)=repo.tx{current(it,s)}
    /** C1 is keyed by the real source revision, independent of chat retries. */
    suspend fun accept(turn:ChatTurn,proposal:ExperienceProposal,expected:CompanionSnapshot,active:()->Boolean):Boolean=repo.tx{db->
        if(!active()||!chatCurrent(db,expected))return@tx false
        val revision=db.rawQuery("SELECT source_revision FROM chat_turns WHERE id=? AND state='PENDING' AND attempt=?",arrayOf(turn.id,turn.attempt.toString())).use{if(it.moveToFirst())it.getLong(0)else return@tx false}
        saveProposal(db,turn,revision,proposal,expected,false)
    }
    /** Runs now; a successful action survives reply failure and the later batch review. */
    /** Both paths use the same validation; post-reply accounting can never execute a control. */
    private fun saveProposal(db:SQLiteDatabase,turn:ChatTurn,revision:Long,proposal:ExperienceProposal,expected:CompanionSnapshot,accounting:Boolean):Boolean {
        val old=db.rawQuery("SELECT 1 FROM companion_sources WHERE role=? AND source_id=? AND revision=?",arrayOf(turn.friendId,turn.userMessageId.toString(),revision.toString())).use{it.moveToFirst()}
        if(!aiAllowed(db,turn.friendId,turn.userMessageId))return false
        val input=db.rawQuery("SELECT body FROM messages WHERE id=? AND friend_id=?",arrayOf(turn.userMessageId.toString(),turn.friendId)).use{check(it.moveToFirst());it.getString(0)}
        val recordIssues=proposal.recordIssues.orEmpty().toMutableList()
        val relationIssues=proposal.relationIssues.orEmpty().toMutableList()
        val source=SourceRef(turn.friendId,turn.userMessageId,revision)
        val flow=proposal.understanding?.let{RoleRecordSanitizer.sanitize(it,roleContext(db,turn.friendId,source,innerReview=accounting),input){field,code->
            recordIssues+=RelationIssue(field,code);Diagnostics.event("role.input.ignored",mapOf("field" to field,"code" to code))
        }}?.takeIf{it.hasRecords()}
        val relation=proposal.relationInput?.takeIf{row->
            (row.source==source&&RelationInputContract.validStored(row)).also{valid->if(!valid){
                relationIssues+=RelationIssue("关系输入","INVALID_STORED_INPUT")
                Diagnostics.event("relation.input.ignored",mapOf("field" to "关系输入","code" to "INVALID_STORED_INPUT"))
            }}
        }
        val proposal=proposal.copy(understanding=flow,reconsider=if(proposal.understanding!=null)flow?.future?.timing else proposal.reconsider,
            relationInput=relation?.copy(sourceHash=RelationshipBackup.hash(input)),parameterProposal=proposal.parameterProposal?.takeIf{it.source==source&&RelationParameterRules.activeProposal(it.values)},relationAttempted=proposal.relationAttempted||proposal.relationInput!=null,recordIssues=recordIssues.distinct(),relationIssues=relationIssues.distinct())
        val previous=if(old)db.rawQuery("SELECT proposal,committed FROM companion_sources WHERE role=? AND source_id=? AND revision=?",arrayOf(turn.friendId,turn.userMessageId.toString(),revision.toString())).use{it.moveToFirst();gson.fromJson(it.getString(0),ExperienceProposal::class.java) to it.getInt(1)}else null
        val controlFacts=previous?.first?.let{saved->saved.controlChecked&&saved.control in setOf("correct","stop_reminding")&&proposal.controlChecked&&proposal.control==saved.control&&proposal.targets==saved.targets&&proposal.controlQuote==saved.controlQuote&&proposal.requestQuote==saved.requestQuote}==true
        try {
            // A minimum delay is relative to the clock supplied to the model. Network latency
            // must not move that reference or silently extend either saved timestamp.
            CompanionContracts.experience(gson.toJson(proposal),input,proposal.timingReferenceAt?:now(),expected.sources.map{it.turnId}.toSet()+if(controlFacts)previous!!.first.targets else emptyList())
        }catch(e:IllegalArgumentException){
            Diagnostics.failure("companion.accept.contract_failed",e,mapOf("character" to turn.friendId,"turn" to turn.id))
            throw CompanionModelFailure(ChatFailure.STRUCTURED_FORMAT)
        }
        if(proposal.control!="none" && !controlFacts)return false
        if(previous!=null){
            if(accounting||previous.second==0&&(controlFacts||previous.first.understanding!=proposal.understanding||previous.first.appraisalProfileStamp!=proposal.appraisalProfileStamp||previous.first.relationInput!=proposal.relationInput||previous.first.relationAttempted!=proposal.relationAttempted||previous.first.relationIssues!=proposal.relationIssues||previous.first.recordIssues!=proposal.recordIssues||previous.first.parameterProposal!=proposal.parameterProposal)){
                check(accounting||controlFacts||previous.first.memory==proposal.memory&&previous.first.quote==proposal.quote)
                val history=(previous.first.understandingHistory.orEmpty()+listOfNotNull(previous.first.understanding)).distinctBy{it.revision}
                db.execSQL("UPDATE companion_sources SET proposal=? WHERE role=? AND source_id=? AND revision=?",arrayOf<Any>(gson.toJson(proposal.copy(understandingHistory=history)),turn.friendId,turn.userMessageId,revision))
            }
            return true
        }
        db.insertOrThrow("companion_sources",null,ContentValues().apply{put("role",turn.friendId);put("source_id",turn.userMessageId);put("revision",revision);put("created",now());put("proposal",gson.toJson(proposal))})
        return true
    }
    /** New inputs do not invalidate background work. Withdrawals, profile and permissions still do. */
    internal suspend fun reviewSnapshot(role:String)=repo.read{db->
        val state=state(db,role)
        val persona=store.persona(db)
        val profile=db.rawQuery("SELECT value FROM preferences WHERE key=?",arrayOf(RolePromptStore.key(role))).use{if(it.moveToFirst())RolePromptStore.decode(it.getString(0))else RolePrompts()}
        CompanionSnapshot(role,state.first,state.second,repo.characterStamp(db,role),emptyList(),"",state.third,persona=persona,
            roleProfile=CompanionPrompt.profile(repo.friend(db,role),profile,persona))
    }
    internal fun accountingCurrent(db:SQLiteDatabase,s:CompanionSnapshot):Boolean {
        val current=state(db,s.role)
        return current.second==s.policyVersion&&repo.characterStamp(db,s.role)==s.characterStamp&&store.persona(db)==s.persona&&sourcesCurrent(db,s)
    }
    internal suspend fun finishReviewBatch(batch:ReplyAccountingQueue.Batch,items:List<ReplyAccountingQueue.Item>,records:Map<Long,com.google.gson.JsonObject?>,s:CompanionSnapshot,reviewAt:Long,events:List<InnerEvent> = emptyList(),active:()->Boolean):Boolean=repo.tx{db->
        if(ReplyAccountingQueue.batch(db,s.role)!=batch||!active()||!accountingCurrent(db,s))return@tx false
        val targets=events.mapNotNull{it.previous}.toSet()
        if(targets.isNotEmpty() && !InnerEvents.view(db,s.role,InnerPurpose.NOW,now()).thoughts.map{it.id}.containsAll(targets))return@tx false
        val current=ReplyAccountingQueue.frozen(db,s.role,batch)
        if(current!=items)return@tx false
        check(records.keys==items.filter{ReplyAccountingQueue.valid(db,it)}.map{it.source.turnId}.toSet())
        for(item in items){
            if(ReplyAccountingQueue.valid(db,item)){
                val record=records[item.source.turnId]
                if(record!=null){
                    require(record.keySet()==setOf("learning"))
                    val cached=db.rawQuery("SELECT proposal FROM companion_sources WHERE role=? AND source_id=? AND revision=?",arrayOf(s.role,item.source.turnId.toString(),item.source.version.toString()))
                        .use{if(it.moveToFirst())gson.fromJson(it.getString(0),ExperienceProposal::class.java) else null}
                    val base=cached?:ExperienceProposal(claimKind="interaction")
                    val context=roleContext(db,s.role,item.source,innerReview=true).beforeCurrent()
                    val reviewed=RoleUnderstandingContract.parse(record.toString(),item.input,ExperienceProposal(),context,reviewAt,false,false,lenient=true,learningOnly=true)
                    reviewed.learning?.let{learning->
                        val old=base.understanding
                        val flow=if(old==null)reviewed.copy(revision=item.turn.attempt) else old.copy(learning=learning,
                            dependencies=(old.dependencies+reviewed.dependencies).distinct(),revision=item.turn.attempt)
                        check(saveProposal(db,item.turn,item.source.version,base.copy(understanding=flow),s,true))
                    }
                }
                // Immediate actions have already been applied. This transaction only publishes review state.
                db.execSQL("UPDATE companion_sources SET committed=1 WHERE role=? AND source_id=? AND revision=?",arrayOf<Any>(s.role,item.source.turnId,item.source.version))
                item.turn.assistantMessageId?.let{id->db.insertWithOnConflict("companion_receipts",null,ContentValues().apply{put("message_id",id);put("role",s.role);put("delivery","chat")},SQLiteDatabase.CONFLICT_IGNORE)}
            }
            ReplyAccountingQueue.done(db,item)
        }
        for(event in events)InnerEvents.insert(db,s.role,event)
        ReplyAccountingQueue.finish(db,s.role,batch,if(records.isNotEmpty())now() else null,events.map{it.slot}.toSet())
        true
    }

    /** Raw chat stays visible to its owner; proactive model input follows the same AI-use revocations. */
    private fun availableCares(db:SQLiteDatabase,role:String):List<InnerEvent>{
        val candidates=InnerEvents.view(db,role,InnerPurpose.WAKE,now()).thoughts
        if(candidates.isEmpty())return emptyList()
        val used=db.rawQuery("SELECT inner_care_event_id FROM companion_receipts WHERE role=? AND inner_care_event_id IS NOT NULL",arrayOf(role)).use{c->
            buildSet{while(c.moveToNext())add(c.getString(0))}
        }
        val appointments=opportunities(db,"role=? AND kind IN ('remind','say') AND state IN ('queued','running','paused')",arrayOf(role))
        val scheduledSources=appointments.map{it.source}.toMutableSet()
        db.rawQuery("""SELECT DISTINCT m.json FROM companion_opportunities o JOIN memory_current m
            ON m.friend_id=o.role AND m.id=o.memory_id WHERE o.role=? AND o.kind IN ('remind','say')
            AND o.state IN ('queued','running','paused')""",arrayOf(role)).use{c->
            while(c.moveToNext())StoredMemory.from(org.json.JSONObject(c.getString(0))).evidence.forEach{scheduledSources+=it.source.turnId}
        }
        return candidates.filter{care->care.id !in used && care.evidence.none{it.ref.turnId in scheduledSources} &&
            appointments.none{care.topic=="promise" && MemoryRecall.relevance(it.reason,care.line)>=0.35}}
    }
    internal suspend fun contactSnapshot(o:CompanionOpportunity,query:String,budget:Int)=repo.read{db->
        val role=o.role
        val policy=state(db,role)
        val persona=store.persona(db)
        val prompts=db.rawQuery("SELECT value FROM preferences WHERE key=?",arrayOf(RolePromptStore.key(role))).use{if(it.moveToFirst())RolePromptStore.decode(it.getString(0)) else RolePrompts()}
        val rows=db.rawQuery("SELECT json FROM memory_current WHERE friend_id=? AND valid=1 ORDER BY rowid DESC LIMIT 64",arrayOf(role)).use{c->
            buildList{while(c.moveToNext())add(StoredMemory.from(org.json.JSONObject(c.getString(0))))}
        }
        val bound=o.memoryId?.let{repo.memory(db,role,it)}
        val usable=repo.usableMemories(db,role,(listOfNotNull(bound)+rows).distinctBy{it.id})
        val ranked=MemoryRecall.select(role,query,usable,emptyList(),6).map{it.memory}
        var remaining=minOf(1600,budget.coerceAtLeast(0))
        val chosen=(usable.filter{it.id==o.memoryId}+ranked).distinctBy{it.id}.filter{
            val cost=ConservativeTokens.tokens(it.text)
            if(cost<=remaining){remaining-=cost;true}else false
        }
        val care=if(o.kind=="wake")availableCares(db,role).firstOrNull{ConservativeTokens.tokens(InnerEvents.material(it,now()))+8<=remaining} else null
        if(care!=null)remaining-=ConservativeTokens.tokens(InnerEvents.material(care,now()))+8
        fun learnedLine(item:RoleLearningState)="变化 ${item.id}（${item.evidenceLabel}，适用范围：${item.scope}）：${item.content}"
        val learning=if(o.kind=="wake" && remaining>0)roleContext(db,role,innerReview=true).learning
            .filter{it.eligible}.sortedByDescending{MemoryRecall.relevance(query,it.scope+" "+it.content)}
            .take(2).filter{item->
                val cost=ConservativeTokens.tokens(learnedLine(item))+8
                if(cost<=remaining){remaining-=cost;true}else false
            } else emptyList()
        CompanionSnapshot(role,policy.first,policy.second,repo.characterStamp(db,role),emptyList(),"",policy.third,learning=learning,
            persona=persona,roleProfile=CompanionPrompt.profile(repo.friend(db,role),prompts,persona),
            proactivePrompt=(chosen.map{it.text}+learning.map(::learnedLine)).joinToString("\n"),wakeCare=care?.id,wakeCareLine=care?.let{InnerEvents.material(it,now())},contactMemories=chosen.associate{it.id to it.version})
    }
    internal suspend fun recentContactRounds(role:String)=repo.read{db->
        db.rawQuery("""SELECT u.id,u.body,u.created,a.id,a.body,a.created FROM chat_turns t
            JOIN messages u ON u.id=t.user_message_id JOIN messages a ON a.id=t.assistant_message_id
            WHERE t.friend_id=? AND t.state IN ('COMPLETED','SUPERSEDED')
            AND NOT EXISTS(SELECT 1 FROM message_state s WHERE s.deleted=1 AND s.message_id IN(u.id,a.id))
            AND NOT EXISTS(SELECT 1 FROM companion_blocks b WHERE b.role=t.friend_id AND b.source_id IN(u.id,a.id))
            ORDER BY u.id DESC LIMIT 6""",arrayOf(role)).use{c->buildList {
                while(c.moveToNext()){
                    add(Message(c.getLong(3),role,c.getString(4),false,c.getLong(5)))
                    add(Message(c.getLong(0),role,c.getString(1),true,c.getLong(2)))
                }
            }.asReversed()}
    }
    internal suspend fun recentTopics(role:String)=repo.read{db->
        db.rawQuery("""SELECT substr(m.body,1,160) FROM companion_receipts r JOIN messages m ON m.id=r.message_id
            JOIN companion_opportunities o ON o.id=r.opportunity_id
            WHERE r.role=? AND NOT EXISTS(SELECT 1 FROM message_state s WHERE s.deleted=1 AND s.message_id IN(m.id,o.source_id))
            AND NOT EXISTS(SELECT 1 FROM companion_blocks b WHERE b.role=r.role AND b.source_id IN(m.id,o.source_id))
            AND (o.source_id IS NULL OR EXISTS(SELECT 1 FROM chat_turns t WHERE t.friend_id=r.role AND t.user_message_id=o.source_id AND t.source_revision=o.revision))
            ORDER BY m.id DESC LIMIT 3""",arrayOf(role)).use{c->buildList{while(c.moveToNext())add(c.getString(0))}.joinToString("\n")}
    }
    suspend fun contactHistory(role:String):List<Message> = repo.read { db -> contactHistory(db,role) }
    internal fun contactHistory(db:SQLiteDatabase,role:String,messageId:Long?=null):List<Message> {
        val target=if(messageId==null) "" else " AND m.id=?"
        val args=if(messageId==null) arrayOf(role) else arrayOf(role,messageId.toString())
        return db.rawQuery("SELECT m.id,m.friend_id,m.body,m.mine,m.created,COALESCE(t.user_message_id,m.id),r.opportunity_id,o.source_id,o.revision,o.kind FROM messages m LEFT JOIN chat_turns t ON t.friend_id=m.friend_id AND (t.user_message_id=m.id OR t.assistant_message_id=m.id) LEFT JOIN companion_receipts r ON r.message_id=m.id AND r.role=m.friend_id LEFT JOIN companion_opportunities o ON o.id=r.opportunity_id AND o.role=r.role LEFT JOIN message_state ms ON ms.message_id=m.id WHERE m.friend_id=?$target AND COALESCE(ms.deleted,0)=0 AND NOT EXISTS(SELECT 1 FROM message_state s WHERE s.deleted=1 AND s.message_id IN(t.user_message_id,t.assistant_message_id)) ORDER BY m.id",args).use{c->buildList{
            while(c.moveToNext()){
                val sourceAllowed=aiAllowed(db,role,c.getLong(5))&&aiAllowed(db,role,c.getLong(0))
                val contactAllowed=c.isNull(6)||!c.isNull(9)&&c.isNull(7)||!c.isNull(7)&&repo.sourceValid(db,SourceRef(role,c.getLong(7),c.getLong(8)))
                if(sourceAllowed&&contactAllowed)add(Message(c.getLong(0),c.getString(1),c.getString(2),c.getInt(3)==1,c.getLong(4)))
            }
        }}
    }
    suspend fun recall(role:String,terms:List<String>,limit:Int)=repo.read { db ->
        experiences(db,role)
            .map { entry -> entry to (terms.maxOfOrNull { MemoryRecall.relevance(it,entry.text) } ?: 0.0) }
            .filter { it.second > 0 }
            .sortedWith(compareByDescending<Pair<CompanionExperience,Double>> { it.second }.thenByDescending { it.first.source.turnId })
            .take(limit).map { (entry,_) ->
                val ref=entry.source
                AgentRecallCandidate("experience-${ref.turnId}-${ref.version}","episode","有来源的经历",entry.text,
                    sourceSessionId=role,startMessageId=ref.turnId.toString(),current=true)
            }
    }
    /** Called in ChatLedger's reply transaction (C2). */
    fun finishReply(db:SQLiteDatabase,turn:ChatTurn,s:CompanionSnapshot){
        check(chatCurrent(db,s))
        val id=db.rawQuery("SELECT assistant_message_id FROM chat_turns WHERE id=? AND state='COMPLETED'",arrayOf(turn.id)).use{check(it.moveToFirst());it.getLong(0)}
        db.insertWithOnConflict("companion_receipts",null,ContentValues().apply{put("message_id",id);put("role",turn.friendId);put("delivery","chat")},SQLiteDatabase.CONFLICT_IGNORE)
    }
    /** Kept for existing import/repository callers; the live reply uses finishReply. */
    fun finish(db:SQLiteDatabase,turn:ChatTurn,s:CompanionSnapshot,p:ExperienceProposal){
        check(current(db,s))
        val ids=db.rawQuery("SELECT assistant_message_id,source_revision FROM chat_turns WHERE id=? AND state='COMPLETED'",arrayOf(turn.id)).use{check(it.moveToFirst());it.getLong(0) to it.getLong(1)}
        commitAccounting(db,turn,ids.second)
        ReplyAccountingQueue.pending(db,turn.friendId).firstOrNull{it.turn.id==turn.id&&it.source.version==ids.second}?.let{ReplyAccountingQueue.done(db,it)}
        db.insertOrThrow("companion_receipts",null,ContentValues().apply{put("message_id",ids.first);put("role",turn.friendId);put("delivery","chat")})
    }
    private fun commitAccounting(db:SQLiteDatabase,turn:ChatTurn,revision:Long){
        db.execSQL("UPDATE companion_sources SET committed=1 WHERE role=? AND source_id=? AND revision=?",arrayOf<Any>(turn.friendId,turn.userMessageId,revision))
        relationship(db,turn.friendId)
    }
    private fun opportunities(db:SQLiteDatabase,where:String,args:Array<String>)=db.rawQuery("SELECT id,role,source_id,revision,epoch,policy_version,not_before,expires_at,reason,state,attempt,kind,r_number,repeats,memory_id,local_minute FROM companion_opportunities WHERE $where",args).use{c->buildList{while(c.moveToNext())add(CompanionOpportunity(c.getString(0),c.getString(1),c.getLong(2),c.getLong(3),c.getLong(4),c.getLong(5),c.getLong(6),c.getLong(7),c.getString(8),c.getString(9),c.getInt(10),c.getString(11),if(c.isNull(12))null else c.getInt(12),c.getInt(13)!=0,c.getString(14),c.getInt(15)))}}
    suspend fun queuedForRole(role:String)=repo.read{db-> opportunities(db,
        "role=? AND state='queued' AND policy_version=(SELECT policy_version FROM companion_state WHERE role=? AND policy='enabled') ORDER BY not_before,id",arrayOf(role,role))}
    suspend fun cancelOpportunity(role:String,id:String)=repo.tx{db->
        db.update("companion_opportunities",ContentValues().apply{put("state","cancelled")},"role=? AND (id=? OR r_number=(SELECT r_number FROM companion_opportunities WHERE role=? AND id=?)) AND state IN ('queued','running','failed')",arrayOf(role,id,role,id))>0
    }
    suspend fun queued()=repo.read{opportunities(it,"state='queued'",emptyArray())}
    /** Source validity is checked before model IO and again before sending; no contact quota. */
    private fun contactAllowed(db:SQLiteDatabase,o:CompanionOpportunity):ContactPermission {
        if(o.id.startsWith("relationship:"))return ContactPermission.Denied
        if(o.source!=0L && !aiAllowed(db,o.role,o.source))return ContactPermission.Denied
        return ContactPermission.Allowed
    }
    private fun stagedMemoryPending(db:SQLiteDatabase,role:String,id:String):Boolean {
        val sql="""SELECT p.value FROM chat_turns t JOIN preferences p ON p.key='memory-tools:'||t.id||':'||t.attempt
            WHERE t.friend_id=? AND t.state='PENDING'"""
        return db.rawQuery(sql,arrayOf(role)).use{cursor->
            while(cursor.moveToNext()){
                val stages=JSONArray(cursor.getString(0))
                if((0 until stages.length()).any{stages.getJSONObject(it).opt("staged_id")==id})return@use true
            }
            false
        }
    }
    private fun permission(db:SQLiteDatabase,o:CompanionOpportunity):ContactPermission {
        if(o.kind=="remind" && o.memoryId!=null){
            val m=repo.memory(db,o.role,o.memoryId)
            if(m==null){
                if(!stagedMemoryPending(db,o.role,o.memoryId))return ContactPermission.Denied
            }else if(!m.valid || m.life!=MemoryLife.ACTIVE)return ContactPermission.Denied
        }
        val s=state(db,o.role)
        if(s.third!="enabled"||s.second!=o.policyVersion||(o.source!=0L && !refCurrent(db,SourceRef(o.role,o.source,o.revision))))return ContactPermission.Denied
        return contactAllowed(db,o)
    }
    private fun permitted(db:SQLiteDatabase,o:CompanionOpportunity)=permission(db,o)==ContactPermission.Allowed
    /** Fence any old worker attempt when permission or source validity has changed. */
    private fun settlePermission(db:SQLiteDatabase,o:CompanionOpportunity):Boolean {
        val result=if(hasReceipt(db,o.id))ContactPermission.Denied else permission(db,o)
        if(result==ContactPermission.Allowed)return true
        db.execSQL("UPDATE companion_opportunities SET state='cancelled',attempt=attempt+1,owner='' WHERE id=?",arrayOf<Any>(o.id))
        return false
    }
    internal fun inputPendingIn(db:SQLiteDatabase,role:String)=pending(db,role)
    private fun pending(db:SQLiteDatabase,role:String)=db.rawQuery("SELECT 1 FROM chat_turns WHERE friend_id=? AND state='PENDING'",arrayOf(role)).use{it.moveToFirst()}
    suspend fun inputPending(role:String)=repo.read{pending(it,role)}
    private fun eligible(db:SQLiteDatabase,o:CompanionOpportunity)=permitted(db,o)&&!pending(db,o.role)
    private fun hasReceipt(db:SQLiteDatabase,id:String)=db.rawQuery("SELECT 1 FROM companion_receipts WHERE opportunity_id=?",arrayOf(id)).use{it.moveToFirst()}
    private fun requeue(db:SQLiteDatabase,o:CompanionOpportunity){
        if(!hasReceipt(db,o.id)&&!settlePermission(db,o))return
        val next=if(hasReceipt(db,o.id))"send" else "queued"
        // Fence the old attempt before another Worker can claim; saved timestamps stay intact.
        db.execSQL("UPDATE companion_opportunities SET state=?,attempt=attempt+1,owner='' WHERE id=? AND state='running'",arrayOf<Any>(next,o.id))
    }
    private fun deferNatural(db:SQLiteDatabase,o:CompanionOpportunity):Boolean {
        val at=now()
        val zone=java.time.ZoneId.systemDefault()
        if(o.repeats && java.time.Instant.ofEpochMilli(o.notBefore).atZone(zone).toLocalDate() <
                java.time.Instant.ofEpochMilli(at).atZone(zone).toLocalDate()){
            db.execSQL("UPDATE companion_opportunities SET state='expired',owner='' WHERE id=?",arrayOf(o.id))
            ContactSchedule.advance(db,o,at)
            return true
        }
        val pace=ContactPace.read(db,o.role,at)
        val quiet=QuietHours.read(db)
        val cap=ContactSchedule.setting(db,ContactSchedule.CAP,0)
        val due=when {
            o.kind=="history" || o.kind=="say" -> return false
            o.expiresAt>0 && at>=o.expiresAt || o.kind=="followup" && ContactSchedule.setting(db,ContactSchedule.FOLLOW,1)==0 || o.kind=="wake" && ContactSchedule.setting(db,ContactSchedule.WAKE,1)==0 -> 0L
            pace.streak>=3 -> if(o.kind=="remind") at+ContactSchedule.GRACE else 0L
            quiet.contains(at,zone) -> quiet.nextMorning(at,zone)
            cap>0 && pace.today>=cap -> java.time.Instant.ofEpochMilli(at).atZone(zone).toLocalDate().plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            o.kind=="wake" && at<pace.wakeAfter -> pace.wakeAfter
            o.kind=="wake" && db.rawQuery("""SELECT 1 FROM companion_opportunities WHERE role=? AND state IN ('queued','running')
                AND kind IN ('remind','followup','say') AND not_before<=? LIMIT 1""",arrayOf(o.role,(at+900_000).toString())).use{it.moveToFirst()} -> at+900_000
            else -> return false
        }
        if(due==0L)db.execSQL("UPDATE companion_opportunities SET state='silent',owner='' WHERE id=?",arrayOf(o.id))
        else db.execSQL("UPDATE companion_opportunities SET state='queued',owner='',not_before=?,attempt=attempt+1 WHERE id=?",arrayOf<Any>(due,o.id))
        return true
    }
    suspend fun reconcileWake()=repo.tx{db->
        if(ContactSchedule.setting(db,ContactSchedule.WAKE,1)==0)return@tx null
        var nearest:Long?=null
        db.rawQuery("SELECT role,next_due FROM companion_state WHERE policy='enabled' AND next_due>0",null).use{c->
            while(c.moveToNext()){
                val role=c.getString(0);val due=c.getLong(1)
                if(due>now())nearest=minOf(nearest?:due,due)
                else {
                    if(ContactPace.read(db,role,now()).streak<3)ContactSchedule.add(db,role,"wake",due,"日常近况")
                    db.execSQL("UPDATE companion_state SET next_due=0 WHERE role=?",arrayOf(role))
                }
            }
        }
        nearest
    }
    suspend fun deliverSay(id:String)=repo.tx{db->
        val o=opportunities(db,"id=? AND kind='say' AND state='queued'",arrayOf(id)).singleOrNull()?:return@tx null
        val at=now()
        if(at<o.notBefore || !settlePermission(db,o))return@tx null
        if(at-o.notBefore>ContactSchedule.GRACE){
            db.execSQL("UPDATE companion_opportunities SET state='expired' WHERE id=?",arrayOf(id))
            return@tx null
        }
        val msg=db.insertOrThrow("messages",null,ContentValues().apply{put("friend_id",o.role);put("body",o.reason);put("mine",0);put("created",at)})
        db.execSQL("INSERT INTO companion_receipts(message_id,role,opportunity_id,delivery) VALUES(?,?,?,'ready')",arrayOf<Any>(msg,o.role,id))
        db.execSQL("UPDATE companion_opportunities SET state='send' WHERE id=?",arrayOf(id))
        msg
    }
    suspend fun claim(id:String,owner:String):CompanionOpportunity?=repo.tx{db->
        val o=opportunities(db,"id=?",arrayOf(id)).firstOrNull()?:return@tx null
        if(o.kind=="say"||o.state!="queued"||o.notBefore>now())return@tx null
        if(!settlePermission(db,o))return@tx null
        if(deferNatural(db,o))return@tx null
        if(pending(db,o.role))return@tx null // Busy is temporary, not withdrawal of the reason.
        val epoch=state(db,o.role).first
        db.execSQL("UPDATE companion_opportunities SET state='running',epoch=?,attempt=attempt+1,owner=? WHERE id=? AND state='queued'",arrayOf<Any>(epoch,owner,id))
        o.copy(state="running",epoch=epoch,attempt=o.attempt+1)
    }
    suspend fun current(o:CompanionOpportunity,owner:String)=repo.tx{db->owned(db,o,owner)&&state(db,o.role).first==o.epoch&&eligible(db,o)}
    private fun owned(db:SQLiteDatabase,o:CompanionOpportunity,owner:String)=db.rawQuery("SELECT 1 FROM companion_opportunities WHERE id=? AND state='running' AND attempt=? AND owner=? AND epoch=?",arrayOf(o.id,o.attempt.toString(),owner,o.epoch.toString())).use{it.moveToFirst()}
    suspend fun conclude(o:CompanionOpportunity,owner:String,d:OpportunityDecision,s:CompanionSnapshot,executionCurrent:()->Boolean={true},decisionAt:Long=now(),modelCurrent:()->Boolean):Long?=repo.tx{db->
        if(!owned(db,o,owner))return@tx null
        if(!settlePermission(db,o))return@tx null
        if(s.wakeCare!=null && (o.kind!="wake" || availableCares(db,o.role).none{it.id==s.wakeCare})){
            db.execSQL("UPDATE companion_opportunities SET state='silent' WHERE id=?",arrayOf(o.id))
            ContactSchedule.advance(db,o,now())
            return@tx null
        }
        if(!modelCurrent()){db.execSQL("UPDATE companion_opportunities SET state='failed' WHERE id=?",arrayOf<Any>(o.id));return@tx null}
        if(!executionCurrent()||pending(db,o.role)||state(db,o.role).first!=o.epoch||s.role!=o.role||s.epoch!=o.epoch||!current(db,s)){
            requeue(db,o);return@tx null
        }
        if(deferNatural(db,o))return@tx null
        // Re-check learning IDs against the authoritative projection at commit time (current(db,s) already holds).
        val d=CompanionContracts.decisionForReply(gson.toJson(d),decisionAt,o.expiresAt,if(s.contactMemories==null)roleContext(db,o.role).learning else s.learning)
        if(d.action=="defer"){
            require(d.nextAt!=null&&d.nextAt>=decisionAt)
            db.execSQL("UPDATE companion_opportunities SET state='queued',not_before=?,reason=CASE WHEN r_number IS NULL THEN ? ELSE reason END WHERE id=?",arrayOf<Any>(d.nextAt,d.reason,o.id));return@tx null
        }
        db.execSQL("UPDATE companion_opportunities SET state=?,reason=CASE WHEN r_number IS NULL THEN ? ELSE reason END WHERE id=?",arrayOf<Any>(d.action,d.reason,o.id))
        ContactSchedule.advance(db,o,now())
        if(d.action!="send")return@tx null
        val message=db.insertOrThrow("messages",null,ContentValues().apply{put("friend_id",o.role);put("body",d.text);put("mine",0);put("created",now())})
        db.insertOrThrow("companion_receipts",null,ContentValues().apply{put("message_id",message);put("role",o.role);put("opportunity_id",o.id);put("inner_care_event_id",s.wakeCare);put("delivery","ready")})
        db.insertOrThrow("companion_action_learning",null,ContentValues().apply{put("message_id",message);put("role",o.role);put("considered",ProactiveLearningUse.encode(d.consideredLearningIds));put("used",ProactiveLearningUse.encode(d.usedLearningIds));put("judgment",d.judgmentKind)})
        if(o.kind=="followup" && d.nextAt!=null && d.nextAt-decisionAt in 300000L..10800000L && ContactSchedule.setting(db,ContactSchedule.FOLLOW,1)!=0){
            val count=db.rawQuery("""SELECT count(*) FROM companion_receipts r JOIN companion_opportunities o ON o.id=r.opportunity_id
                WHERE r.role=? AND o.kind='followup' AND r.message_id>COALESCE((SELECT MAX(id) FROM messages WHERE friend_id=? AND mine=1),0)""",arrayOf(o.role,o.role)).use{it.moveToFirst();it.getInt(0)}
            if(count<2 && ContactPace.read(db,o.role,now()).streak<3)ContactSchedule.add(db,o.role,"followup",d.nextAt,"接着上次的话聊聊")
        }
        message
    }
    suspend fun release(o:CompanionOpportunity,owner:String,recover:Boolean,failure:ContactFailureKind?=null,detail:String="",temporary:Boolean=false)=repo.tx{db->
        if(owned(db,o,owner)){
            if(recover)requeue(db,o)
            else if(settlePermission(db,o)){
                val retries=db.rawQuery("SELECT retry_count FROM companion_opportunities WHERE id=?",arrayOf(o.id)).use{it.moveToFirst();it.getInt(0)}
                val delay=if(temporary)ContactFailures.retryDelay(retries) else null
                if(delay!=null){db.execSQL("UPDATE companion_opportunities SET state='queued',owner='',retry_count=retry_count+1,not_before=? WHERE id=?",arrayOf<Any>(now()+delay,o.id));return@tx}
                db.execSQL("UPDATE companion_opportunities SET state=CASE WHEN repeats=1 THEN 'expired' ELSE 'failed' END,fail_kind=?,fail_at=? WHERE id=?",arrayOf<Any>((failure?:ContactFailureKind.OTHER).name,now(),o.id))
                ContactSchedule.advance(db,o,now())
                db.delete("preferences","key=?",arrayOf(ContactFailures.errorKey(o.id)))
                if(detail.isNotBlank())db.insertWithOnConflict("preferences",null,ContentValues().apply{put("key",ContactFailures.errorKey(o.id));put("value",detail)},SQLiteDatabase.CONFLICT_REPLACE)
            }
        }
    }
    suspend fun latestContactFailure(role:String):ContactFailure?=repo.read{db->
        val contact=db.rawQuery("SELECT o.fail_kind,o.fail_at,(SELECT value FROM preferences WHERE key='${ContactFailures.ERROR_PREFIX}'||o.id) FROM companion_opportunities o JOIN companion_state s ON s.role=o.role WHERE o.role=? AND o.policy_version=s.policy_version AND o.fail_kind IS NOT NULL AND NOT EXISTS(SELECT 1 FROM companion_receipts r JOIN messages m ON m.id=r.message_id WHERE r.role=o.role AND r.opportunity_id IS NOT NULL AND m.created>=o.fail_at) ORDER BY o.fail_at DESC LIMIT 1",arrayOf(role)).use{c->
            if(c.moveToFirst())ContactFailure(ContactFailureKind.valueOf(c.getString(0)),c.getLong(1),if(c.isNull(2))"" else c.getString(2))else null
        }
        contact
    }
    suspend fun retryable(role:String)=repo.tx{db->
        opportunities(db,"role=? AND state='failed'",arrayOf(role)).count{eligible(db,it)}
    }
    suspend fun retryFailed(role:String)=repo.tx{db->
        opportunities(db,"role=? AND state='failed'",arrayOf(role)).forEach{o->
            val next=now()+ContactRetry.FAILED_RETRY_DELAY_MS
            if(eligible(db,o))db.execSQL("UPDATE companion_opportunities SET state='queued',retry_count=0,not_before=? WHERE id=? AND state='failed'",arrayOf<Any>(next,o.id))
        }
    }
    /** Reuse the existing visibility receipt and message clock; do not invent a separate read/reply state. */
    internal fun contactFacts(db:SQLiteDatabase,role:String,at:Long)=db.rawQuery("SELECT r.message_id,r.read_at,m.created FROM companion_receipts r JOIN messages m ON m.id=r.message_id AND m.friend_id=r.role LEFT JOIN message_state s ON s.message_id=m.id WHERE r.role=? AND COALESCE(s.deleted,0)=0 ORDER BY r.message_id DESC LIMIT 20",arrayOf(role)).use{c->buildList{
        while(c.moveToNext())if(aiAllowed(db,role,c.getLong(0)))add(ExperiencePresentation.receipt(c.getLong(0),if(c.isNull(1))null else c.getLong(1),at,createdAt=c.getLong(2)))
    }.joinToString("\n")}
    suspend fun contactFacts(role:String,at:Long=clock())=repo.read{contactFacts(it,role,at)}
    suspend fun contactPaceDescription(role:String,at:Long)=repo.read{db->ContactPace.read(db,role,at).facts(at,ContactSchedule.setting(db,ContactSchedule.CAP,0))}
    suspend fun contactPace(role:String,at:Long)=repo.read{ContactPace.read(it,role,at)}
    suspend fun receipts(role:String?=null)=repo.read{db->db.rawQuery("SELECT message_id,read_at,requested_at,observed_at,clicked_at,delivery FROM companion_receipts"+(if(role!=null)" WHERE role=?"else""),role?.let{arrayOf(it)}).use{c->buildList{while(c.moveToNext())add(CompanionReceipt(c.getLong(0),if(c.isNull(1))null else c.getLong(1),if(c.isNull(2))null else c.getLong(2),if(c.isNull(3))null else c.getLong(3),if(c.isNull(4))null else c.getLong(4),c.getString(5)))}}}
    suspend fun notificationCurrent(id:Long)=repo.tx{db->notificationCurrent(db,id)}
    suspend fun publishIfCurrent(id:Long,publish:()->Boolean):Boolean=repo.tx{db->notificationCurrent(db,id)&&publish()}
    private fun notificationCurrent(db:SQLiteDatabase,id:Long):Boolean {
        val (key,care)=db.rawQuery("""SELECT r.opportunity_id,r.read_at,r.inner_care_event_id FROM companion_receipts r
            LEFT JOIN message_state s ON s.message_id=r.message_id WHERE r.message_id=? AND COALESCE(s.deleted,0)=0""",
            arrayOf(id.toString())).use{if(!it.moveToFirst()||!it.isNull(1)||it.isNull(0))return false;it.getString(0) to it.getString(2)}
        val o=opportunities(db,"id=?",arrayOf(key)).firstOrNull()?:return false
        return (care==null || InnerEvents.view(db,o.role,InnerPurpose.WAKE,now()).thoughts.any{it.id==care}) && o.state=="send" && permitted(db,o) && (o.kind=="say" || !pending(db,o.role)) && aiAllowed(db,o.role,id)
    }
    suspend fun markRead(role:String,id:Long,visible:()->Boolean={true})=repo.tx{db->if(visible())db.execSQL("UPDATE companion_receipts SET read_at=COALESCE(read_at,?) WHERE message_id=? AND role=?",arrayOf<Any>(now(),id,role))}
    suspend fun clicked(role:String,id:Long)=repo.tx{db->db.execSQL("UPDATE companion_receipts SET clicked_at=COALESCE(clicked_at,?) WHERE message_id=? AND role=?",arrayOf<Any>(now(),id,role))}
    /** C3 durable claim precedes the external API. A crash/exception is unknown, never auto-post again. */
    suspend fun claimNotification(id:Long):Boolean=repo.tx{db->notificationCurrent(db,id)&&db.update("companion_receipts",ContentValues().apply{put("delivery","claimed");put("claim_owner",CompanionRuntime.owner);put("claimed_at",now())},"message_id=? AND delivery='ready' AND read_at IS NULL",arrayOf(id.toString()))==1}
    suspend fun delivery(id:Long,value:String,observed:Boolean=false)=repo.tx{db->db.update("companion_receipts",ContentValues().apply{put("delivery",value);if(value=="requested")put("requested_at",now());if(observed)put("observed_at",now())},"message_id=? AND delivery='claimed'",arrayOf(id.toString()))}
}
internal const val RELATION_SUMMARY_LABEL="当前关系小结"
internal fun proactiveReferences(values:List<PromptReference>)=values.filterNot{it.label==RELATION_SUMMARY_LABEL||it.label==CompanionPrompt.TONE_LABEL||it.label==ExperiencePresentation.MESSAGE_STATE_LABEL}
