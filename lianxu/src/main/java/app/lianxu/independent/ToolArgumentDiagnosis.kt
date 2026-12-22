package app.lianxu.independent

import com.google.gson.JsonElement
import com.google.gson.JsonParser

/** Read-only explanations, invoked exclusively after the original validator rejects. */
internal object ToolArgumentDiagnosis {
    fun retryExhausted(name:String,attempts:Int,result:Map<String,Any>):Map<String,Any> {
        if(attempts<3||result["success"]!=false)return result
        val notice=when(name){
            CompanionRecord.NAME -> "本轮 companion_record 已失败 3 次，下一步不再提供这个工具；不要再调用它，直接按人设自然回话。"
            AppointmentTool.NAME -> "本轮 contact_appointment 已尝试 3 次，不要再调用，按实际结果自然回复。"
            else -> return result
        }
        val detail=result["detail"] as? String
        return result+("detail" to if(detail.isNullOrEmpty())notice else "$detail\n$notice")
    }

    data class Problem(val field:String,val expected:String,val actual:String)
    fun actual(v:JsonElement?):String = when {
        v==null -> "缺失"
        v.isJsonNull -> "空值 null"
        v.isJsonObject -> "对象"
        v.isJsonArray -> "数组 ${v.toString().take(60)}"
        v.asJsonPrimitive.isString -> "字符串 ${v.toString().take(60)}"
        v.asJsonPrimitive.isBoolean -> "布尔值 $v"
        else -> "数字 ${v.toString().take(60)}"
    }
    fun failure(base:Map<String,Any>,error:Exception,diagnose:()->List<Problem>):Map<String,Any> = try {
        val all=diagnose();val shown=all.take(12)
        base+mapOf("problems" to shown.map{mapOf("field" to it.field,"expected" to it.expected,"actual" to it.actual)},
            "detail" to if(all.isEmpty())"这次调用报告失败，还不能确认已经完成；没有查明具体哪个字段出了问题（${error.javaClass.simpleName}），不要猜原因。" else
                "这次调用没有通过检查。参数有 ${all.size} 处不对："+shown.joinToString("；"){"${it.field}：${it.actual}，应${it.expected}"}+(if(all.size>12)"；另有 ${all.size-12} 处" else ""))
    }catch(_:Exception){base}

    fun diagnoseRecord(raw:String,input:String,needsExperience:Boolean):List<Problem> {
        val root=runCatching{JsonParser.parseString(raw)}.getOrNull()
        if(root?.isJsonObject!=true)return listOf(Problem("$","为 JSON 对象",actual(root)))
        if(!needsExperience)return emptyList()
        val value=root.asJsonObject.get("experience")
        if(value?.isJsonObject!=true)return listOf(Problem("experience","必填对象",actual(value)))
        val j=value.asJsonObject;val out=mutableListOf<Problem>()
        fun check(key:String,expected:String,ok:Boolean){if(!ok)out+=Problem("experience.$key",expected,actual(j.get(key)))}
        // JointExperience.parse: explicit required key set, including fixed control fields.
        val required=setOf("quote","memory","emotion","valence","relationship","control","targets","reconsider","claimKind","controlIntent","requestQuote")
        required.filterNot(j::has).forEach{check(it,when(it){"control"->"必填，固定为字符串 \"none\"";"targets"->"必填，固定为空数组 []";"reconsider"->"必填，固定为空值 null";else->"必填"},false)}
        // CompanionContracts.experience.text: supplied text must be a string (no coercion).
        for(key in required-setOf("valence","targets","reconsider"))if(j.has(key))check(key,"为字符串",j[key].isJsonPrimitive&&j[key].asJsonPrimitive.isString)
        fun str(key:String)=j[key]?.takeIf{it.isJsonPrimitive&&it.asJsonPrimitive.isString}?.asString
        // JointExperience.parse fixed fields; CompanionContracts target conversion is not used here.
        if(j.has("control")&&str("control")!=null)check("control","固定为字符串 \"none\"",str("control")=="none")
        if(j.has("targets"))check("targets","固定为空数组 []",j["targets"].isJsonArray&&j["targets"].asJsonArray.isEmpty)
        if(j.has("reconsider"))check("reconsider","固定为空值 null",j["reconsider"].isJsonNull)
        // CompanionContracts.experience enum checks, including its empty-string defaults.
        val enums=mapOf("emotion" to setOf("","unknown","calm","happy","sad","anxious","angry"),"relationship" to setOf("","none","appreciation","boundary"),"claimKind" to setOf("reported_event","plan","hypothesis","fiction","quoted_report","interaction","none"),"controlIntent" to setOf("none","forget","stop_reminding","correct","uncertain"))
        enums.forEach{(key,allowed)->str(key)?.let{check(key,"为允许值 ${allowed.joinToString()}",it in allowed||key in setOf("claimKind","controlIntent")&&it.isBlank())}}
        // CompanionContracts.long and valence checks: exact number, range, unknown emotion requires zero.
        val n=runCatching{j["valence"].takeIf{it.isJsonPrimitive&&it.asJsonPrimitive.isNumber}?.asBigDecimal?.longValueExact()}.getOrNull()
        if(j.has("valence"))check("valence","为整数 -1、0、1；未知情绪时为 0",n in -1L..1L&&(str("emotion") !in setOf("unknown","")||n==0L))
        // CompanionContracts.experience memory length and current quotation evidence.
        str("memory")?.let{check("memory","长度不超过 1200 字",it.length<=1200)}
        if(str("memory")?.isNotEmpty()==true||str("emotion") !in setOf(null,"","unknown")||str("relationship") !in setOf(null,"","none"))str("quote")?.let{check("quote","为当前原话中的非空引用",it.isNotBlank()&&it in input)}
        // JointExperience.parse requires current request evidence when controlIntent is non-none.
        if(str("controlIntent") !in setOf(null,"","none"))str("requestQuote")?.let{check("requestQuote","为当前原话中的非空直接要求",it.isNotBlank()&&it in input)}
        // RoleUnderstandingContract lenient parts and both relation contracts swallow issues: do not report them.
        return out
    }
    fun writeFailure(name:String,raw:String,input:String,knownTargets:Set<String>,base:Map<String,Any>,error:Exception,memoryEvidence:Map<String,MemoryEvidence>?=null,contactSource:Long?=null):Map<String,Any> {
        if(name==AppointmentTool.NAME && error is ProcessingRejected && error.detail.isNotBlank())return base+("detail" to error.detail)
        if(name !in setOf("agent_memory_update",CompanionRecord.NAME))return base
        // MemoryTools.stage state guards are not argument errors; never diagnose them as fields.
        if(base["error"] in setOf("SOURCE_CHANGED","TOOL_LIMIT","TOOLS_DISABLED","STALE"))return base+mapOf("detail" to "当前状态不允许这次操作，无需修改参数重试。")
        if(error is ProcessingRejected&&error.code=="DATE_EVIDENCE"&&error.detail.isNotBlank())return base+mapOf("detail" to "这次调用没有通过检查。${error.detail}")
        if(base["error"] !in setOf("invalid_arguments","FORMAT","EVIDENCE","USER_EVIDENCE","DATE_EVIDENCE","UNKNOWN_TARGET"))return base
        return failure(base,error){when(name){CompanionRecord.NAME->diagnoseRecord(raw,input,false);else->diagnoseMemoryUpdate(org.json.JSONObject(raw),input,knownTargets,memoryEvidence)}}
    }
    fun diagnoseMemoryUpdate(args:org.json.JSONObject,input:String,knownTargets:Set<String>,memoryEvidence:Map<String,MemoryEvidence>?=null):List<Problem> {
        val out=mutableListOf<Problem>()
        val json=JsonParser.parseString(args.toString()).asJsonObject
        fun check(key:String,expected:String,ok:Boolean){if(!ok)out+=Problem(key,expected,actual(json[key]))}
        val available=memoryEvidence?:mapOf("S1" to MemoryEvidence(SourceRef("diagnosis",1,1),"user",input,input,0,"UTC"))
        val proof=runCatching{ImmediateMemoryEvidence.select(args,available)}.getOrNull()
        check("evidence","可省略不填（系统按 quote 自动定位可见用户原话）；若显式填写，只能是包含一个有效 S 编号的数组",proof!=null)
        // MemoryTools.stage op getString and FORMAT enum; org.json string coercion stays authoritative.
        val op=runCatching{args.getString("op")}.getOrNull()
        check("op","为 add、update、cancel、complete 或 retract",op in setOf("add","update","cancel","complete","retract"))
        // MemoryTools.stage target: add requires empty; other operations resolve the registered reference.
        if(op=="add")check("target","新增时为空",args.optString("target").isEmpty())
        else if(op in setOf("update","cancel","complete","retract"))check("target","为已返回的有效目标编号",runCatching{args.getString("target") in knownTargets}.getOrDefault(false))
        // MemoryTools.stage content/category/about fall back to stored base on non-add operations.
        // Missing update fields are not provable errors without that base; only check supplied values.
        val content=if(args.isNull("content"))"" else args.optString("content")
        if(op=="add"||content.isNotBlank())check("content","为非空内容，最多 4000 字",content.isNotBlank()&&content.length<=4000)
        val fact=proof?.let{runCatching{ImmediateMemoryEvidence.quote(it,args)}.getOrNull()}
        if(proof!=null&&fact==null)check("quote","逐字引用本次可见用户原话中的非空片段；content可以概括，quote不能改写、跨条拼接或来自助手话语",false)
        val category=if(args.isNull("category"))"" else args.optString("category")
        if(op=="add"||category.isNotBlank())check("category","为有效现代分类："+MemoryCategory.entries.filter{it.modern}.joinToString{it.name},runCatching{MemoryCategory.valueOf(category).modern}.getOrDefault(false))
        val about=if(args.isNull("about"))"" else args.optString("about")
        if(op=="add"||about.isNotBlank())check("about","为 USER、CHARACTER 或 BOTH",runCatching{MemoryAbout.valueOf(about)}.isSuccess)
        // Diagnose the same selected source/date policy as staging, never recommend dropping dates.
        fact?.let{ImmediateMemoryEvidence.dateProblem(args,it)?.let{(field,expected)->check(field,expected,false)}}
        check("date_type","为 day、habit 或 birthday",(if(args.isNull("date_type"))"day" else args.optString("date_type","day")) in setOf("day","habit","birthday"))
        return out
    }
}
