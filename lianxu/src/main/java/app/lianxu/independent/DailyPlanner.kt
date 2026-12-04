package app.lianxu.independent

import android.database.sqlite.SQLiteDatabase
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

internal data class PlanWake(val role:String,val version:Long,val due:Long,val lastUser:Long,val retries:Int)

internal class DailyPlanner(private val core:CompanionRepository){
    private val repo=ProcessingRepository(core.store)
    private val zone get()=ZoneId.systemDefault()

    suspend fun wakes()=wakes(false)
    private suspend fun wakes(manual:Boolean)=repo.read{db->
        if(!manual && !DailyPlanSettings.read(db).enabled)return@read emptyList<PlanWake>()
        val now=core.clock()
        val quiet=QuietHours.read(db)
        db.rawQuery("""SELECT role,policy_version,plan_due,plan_user,plan_retry,
            COALESCE((SELECT MAX(t.user_message_id) FROM chat_turns t LEFT JOIN message_state ms ON ms.message_id=t.user_message_id
                WHERE t.friend_id=s.role AND t.state='COMPLETED' AND COALESCE(ms.deleted,0)=0),0),
            EXISTS(SELECT 1 FROM companion_opportunities o WHERE o.role=s.role AND o.state IN ('queued','running') AND o.not_before>=?),s.plan_ran_at,s.plan_error
            FROM companion_state s WHERE policy='enabled'""",arrayOf(now.toString())).use{c->buildList{
            while(c.moveToNext()){
                val role=c.getString(0)
                val latest=c.getLong(5)
                val pace=ContactPace.read(db,role,now)
                if(!manual && pace.streak>=3)continue
                val newConversation=latest>c.getLong(3) && c.getInt(6)==0 && c.getInt(4)==0 && c.getString(8).isEmpty()
                val due=DailyAgenda.nextDue(c.getLong(2),newConversation,pace.lastUser,c.getLong(7))
                val target=maxOf(now,due)
                add(PlanWake(role,c.getLong(1),if(quiet.contains(target,zone))quiet.nextMorning(target,zone) else due,latest,c.getInt(4)))
            }
        }}
    }
    suspend fun run(role:String,access:ModelAccess,client:TextChatClient,forceNow:Boolean=false):Int{
        val at=core.clock()
        fun unavailable():Int { if(forceNow)error("当前角色正在聊天或联系设置已变化，请稍后重试");return 0 }
        val wake=wakes(forceNow).firstOrNull{it.role==role && (forceNow || it.due<=at)}?:return unavailable()
        if(CompanionRuntime.busy(role)||core.inputPending(role))return unavailable()
        val snapshot=core.snapshot(role,"作息 上班 休息 约定")
        if(snapshot.policy!="enabled"||snapshot.policyVersion!=wake.version)return unavailable()
        val quiet=repo.read{QuietHours.read(it)}
        val plan=repo.read{DailyPlanSettings.read(it)}
        if(!forceNow && (!plan.enabled || quiet.contains(at,zone)))return 0
        val morning=plan.nextPlanAt(at,quiet,zone)
        try{
            val credential=access.reviewCredential() ?: if(forceNow)error("请先配置可用的模型，再重新规划") else throw CompanionModelFailure(ChatFailure.MISSING_CONFIG)
            val history=ProactiveMaterial.recent(core.contactHistory(role)).joinToString("\n"){ContactTime.clock(it.created,zone)+" "+(if(it.mine)"对方" else "你")+"："+it.text.take(400)}
            val queued=core.queued()
            val booked=repo.read{db->queued.filter{it.role==role && it.policyVersion==wake.version && (it.id.startsWith("daily:manual:") || !it.id.startsWith("daily:") && core.refCurrent(db,SourceRef(role,it.source,it.revision)) && CompanionRepository.aiAllowed(db,role,it.source))}.joinToString("\n"){ContactTime.clock(it.notBefore,zone)+" "+it.reason.take(160)}}
            val memories=repo.read{db->repo.usableMemories(db,role).takeLast(12).joinToString("\n"){it.text.take(240)}}
            val facts=core.contactPace(role,at).facts(at,plan.maxPerDay)+"\n"+core.contactFacts(role,at)
            val time=ProactiveMaterial.currentTime(Instant.ofEpochMilli(at),zone)
            val hours=if(quiet.enabled)"%02d:%02d–%02d:%02d".format(quiet.start/60,quiet.start%60,quiet.end/60,quiet.end%60) else "关闭"
            val instruction=if(plan.maxPerDay==0)"按你的性格自然安排未来 24 小时想起对方的时间，可留白也可多安排几个时刻" else "未来24小时每天最多安排 ${plan.maxPerDay} 次主动联系，可以留白"
            val maxPoints=if(plan.maxPerDay==0)10 else maxOf(plan.maxPerDay,5)
            val prompt="$instruction。避开免打扰和已有约定。${ContactTime.GUIDE}。只返回 JSON 如 {\"points\":[{\"when\":\"今天 15:35\",\"reason\":\"想问问上午那件事\"}]}。现在：$time，免打扰：$hours。"
            fun active()=access.reviewCurrent(credential.stamp)&&!CompanionRuntime.busy(role)&&core.current(core.store.readableDatabase,snapshot)
            if(!active())return unavailable()
            val material=listOf(snapshot.roleProfile,snapshot.proactivePrompt,memories,history,facts,"已有预约：$booked").joinToString("\n")
            val points=StructuredModelCall(client).generate("daily_contact_plan",credential.config,credential.key,listOf(WireMessage("system",prompt),WireMessage("user",material)),active=::active){DailyAgenda.parse(it,at,quiet,zone,maxPoints)}
            return repo.tx{db->
                if(!active() || core.inputPendingIn(db,role) || QuietHours.read(db)!=quiet || DailyPlanSettings.read(db)!=plan)return@tx unavailable()
                val future=points.filter{it.at>core.clock()}
                if(forceNow && points.isNotEmpty() && future.isEmpty())error("新规划的时间已过，已保留原计划，请再试一次。")
                if(forceNow)db.execSQL("UPDATE companion_opportunities SET state='cancelled' WHERE role=? AND state='queued' AND id LIKE 'daily:%' AND id NOT LIKE 'daily:manual:%'",arrayOf(role))
                for(point in future){
                    db.execSQL("INSERT INTO companion_opportunities(id,role,source_id,revision,epoch,policy_version,not_before,expires_at,reason,state) VALUES(?,?,NULL,0,?,?,?,?,?,'queued')",arrayOf<Any>("daily:"+UUID.randomUUID(),role,snapshot.epoch,wake.version,point.at,at+RelationshipProjector.DAY,point.reason))
                }
                update(db,wake,morning,0,at)
                future.size
            }
        }catch(e:kotlinx.coroutines.CancellationException){throw e}
        catch(e:Exception){
            if(forceNow)throw e
            val retry=if(ContactFailures.transient(e))ContactFailures.retryDelay(wake.retries) else null
            repo.tx{db->if(core.current(db,snapshot)){
                update(db,wake,retry?.let{at+it}?:morning,if(retry!=null)wake.retries+1 else 0)
                if(retry==null)db.execSQL("UPDATE companion_state SET plan_error=?,plan_failed_at=? WHERE role=?",arrayOf<Any>(ContactFailures.classify(e).name,at,role))
            }}
            Diagnostics.event("daily.plan.failure",mapOf("kind" to ContactFailures.classify(e).name))
            return 0
        }
    }
    private fun update(db:SQLiteDatabase,wake:PlanWake,due:Long,retries:Int,ranAt:Long?=null){
        db.execSQL("UPDATE companion_state SET plan_error='',plan_failed_at=0,plan_due=?,plan_retry=?,plan_user=?,plan_ran_at=COALESCE(?,plan_ran_at) WHERE role=? AND policy='enabled' AND policy_version=?",arrayOf<Any?>(due,retries,wake.lastUser,ranAt,wake.role,wake.version))
    }
}
