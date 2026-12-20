package app.lianxu.independent

import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId

internal object AppointmentTool {
    const val NAME="contact_appointment"
    private fun field(vararg options:String)=mapOf("type" to "string","enum" to options.toList())
    val definition=mapOf("type" to "function","function" to mapOf("name" to NAME,
        "description" to "remind 自然提醒，可每日重复。若同时要记住并提醒，先写记忆，收到 M 编号后用它作 memory_id 建 remind；改已有约定先 list，再按 R 编号 update。say 单次必发原话，repeat 必须为 none，不可绑定记忆。"+ContactTime.GUIDE,
        "parameters" to mapOf("type" to "object","additionalProperties" to false,"required" to listOf("action"),
            "properties" to mapOf("action" to field("set","list","update","cancel"),"mode" to field("say","remind"),"repeat" to field("none","daily"),
                "when" to mapOf("type" to "string"),"content" to mapOf("type" to "string"),"id" to mapOf("type" to "string","pattern" to "^R[1-9][0-9]*$"),"memory_id" to mapOf("type" to "string","description" to "本轮可见的 M 编号")))))
    private fun invalid(detail:String):Nothing = throw ProcessingRejected("INVALID_APPOINTMENT",detail)

    internal fun validateMode(mode:String,repeat:String,bound:Boolean){
        if(mode !in setOf("say","remind"))invalid("mode 请填 remind 或 say")
        if(repeat !in setOf("none","daily"))invalid("repeat 请填 none 或 daily")
        if(mode=="say" && repeat=="daily")invalid("每日重复必须把 mode 设为 remind，say 只用于单次原话必发")
        if(mode=="say" && bound)invalid("say 必发定约不支持绑定 memory_id，需要关联记忆请把 mode 设为 remind")
    }

    internal fun resolveMemory(alias:String,resolve:(String)->String?)=
        resolve(alias)?:invalid("memory_id 无效，请使用本轮提供的 M 编号")

    internal fun parseTime(raw:String,time:Long):Long = try {
        ContactTime.parse(raw,time)
    }catch(e:RuntimeException){
        invalid(if(e.message=="CONTACT_TIME_IN_PAST") "when 不能早于当前时间" else "when 格式无效，请填写明确的未来时间，如 10分钟后")
    }

    suspend fun run(repo:ProcessingRepository,turn:ChatTurn,args:JSONObject,time:Long,resolve:(String)->String?,stagedIds:Collection<String> = emptySet(),policyVersion:Long?=null,active:()->Boolean):Map<String,Any> =repo.tx{db->
        check(active())
        val role=turn.friendId
        if(policyVersion==null)check(db.rawQuery("SELECT 1 FROM companion_state WHERE role=? AND policy='enabled'",arrayOf(role)).use{it.moveToFirst()})
        else check(db.rawQuery("SELECT 1 FROM companion_state WHERE role=? AND policy='enabled' AND policy_version=?",arrayOf(role,policyVersion.toString())).use{it.moveToFirst()})
        val action=args.optString("action")
        val pending="role=? AND state IN ('queued','running','failed') AND r_number IS NOT NULL"
        if(action=="list"){
            val rows=db.rawQuery("SELECT r_number,kind,not_before,reason,repeats FROM companion_opportunities WHERE $pending ORDER BY not_before",arrayOf(role)).use{c->buildList{while(c.moveToNext())add(mapOf("id" to "R"+c.getInt(0),"mode" to c.getString(1),"when" to ContactTime.clock(c.getLong(2)),"content" to c.getString(3),"repeat" to if(c.getInt(4)==1)"daily" else "none"))}}
            return@tx mapOf("success" to true,"appointments" to rows)
        }
        if(action !in setOf("set","update","cancel"))invalid("action 请填 set、list、update 或 cancel")
        fun optional(key:String)=if(args.isNull(key)) null else args.optString(key).takeIf{it.isNotBlank()}
        val key=stableDigest(turn.id+"|"+args.keys().asSequence().sorted().joinToString("|"){k->"$k="+(if(args.isNull(k)) "null" else JSONObject.quote(args.optString(k)))})
        val prior=db.rawQuery("SELECT r_number FROM companion_opportunities WHERE role=? AND request_key=?",arrayOf(role,key)).use{if(it.moveToFirst())it.getInt(0) else null}
        if(prior!=null){
            // A retried turn can stage the same memory again after failure cleared its provisional binding.
            optional("memory_id")?.let{resolve(it.trim())}?.takeIf{it in stagedIds}?.let{id->
                db.execSQL("UPDATE companion_opportunities SET memory_id=? WHERE role=? AND request_key=? AND kind='remind' AND state='queued' AND memory_id IS NULL",arrayOf(id,role,key))
            }
            return@tx mapOf("success" to true,"id" to "R$prior")
        }
        val number=if(action=="set")ContactSchedule.allocate(db,role) else {
            val id=args.optString("id")
            if(!id.matches(Regex("R[1-9][0-9]*")))invalid("update 或 cancel 需要有效的预约编号，如 R1")
            id.drop(1).toIntOrNull()?:invalid("预约编号超出范围")
        }
        var kind="remind";var body="";var due=0L;var repeat=false;var memory:String?=null
        if(action!="set"){
            db.rawQuery("SELECT kind,reason,not_before,repeats,memory_id FROM companion_opportunities WHERE $pending AND r_number=?",arrayOf(role,number.toString())).use{c->
                if(!c.moveToFirst())invalid("没有这条待发预约，请先 list 核对 R 编号")
                kind=c.getString(0);body=c.getString(1);due=c.getLong(2);repeat=c.getInt(3)!=0;memory=c.getString(4)
            }
            db.execSQL("UPDATE companion_opportunities SET state='cancelled',owner='' WHERE $pending AND r_number=?",arrayOf<Any>(role,number))
        }
        if(action=="cancel"){
            val id=ContactSchedule.add(db,role,kind,due,body,number,key=key)
            db.execSQL("UPDATE companion_opportunities SET state='cancelled' WHERE id=?",arrayOf(id))
        }else{
            kind=optional("mode")?:kind;optional("content")?.let{body=it}
            optional("when")?.let{due=parseTime(it,time)}
            val frequency=optional("repeat")?:if(repeat)"daily" else "none"
            val alias=optional("memory_id")?.trim()
            validateMode(kind,frequency,if(args.has("memory_id"))alias!=null else memory!=null)
            if(due<time || due==0L)invalid("when 不能为空或早于当前时间")
            if(body.isBlank() || body.length>2000)invalid("content 不能为空，且最多 2000 字")
            if(args.has("memory_id"))memory=alias?.let{resolveMemory(it,resolve)}
            memory?.let{id->
                val m=repo.memory(db,role,id)
                if(if(m==null) id !in stagedIds else !m.valid || m.life!=MemoryLife.ACTIVE)
                    invalid("memory_id 必须指向当前角色的有效进行中记忆")
            }
            val local=Instant.ofEpochMilli(due).atZone(ZoneId.systemDefault())
            ContactSchedule.add(db,role,kind,due,body,number,frequency=="daily",memory,key,local.hour*60+local.minute)
        }
        mapOf("success" to true,"id" to "R$number")
    }
}
