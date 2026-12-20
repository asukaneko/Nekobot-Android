package app.lianxu.independent

import com.google.gson.Gson
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.util.UUID

internal data class InnerResult(val records:Map<Long,JsonObject?>,val events:List<InnerEvent>)
internal object ReviewBatchModel {
    const val HEADING="[段后回味 v2]"
    suspend fun run(client:TextChatClient,config:ModelConfig,key:String,batch:ReplyAccountingQueue.Batch,items:List<ReplyAccountingQueue.Item>,
                    thoughts:List<InnerEvent>,learning:List<RoleLearningState>,profile:String,now:Long,active:()->Boolean):InnerResult {
        val guide="""$HEADING $profile
            仅从用户本段原话提取明确依据，已发回复只是背景。假设、转述和玩笑须保留原来的语境，不能把它们写成已发生的事。纯寒暄或无事发生的普通闲聊直接输出 "events":[]，不必硬凑。输出完整 JSON：
            {"records":[{"source":1,"record":null}],"events":[]}。records 按输入顺序每轮一项。
            有学习时该轮填 {"source":1,"record":{"learning":{"id":"","kind":"habit","scope":"...","content":"...","phase":"propose","quote":"本轮逐字原话","basis":"observe"}}}。learning 为单个对象。
            events 每段最多一条 atmosphere、两次 thought、一条 moment。每项给 kind、op、line 和 evidence 数组，每份依据如 {"source":1,"quote":"用户逐字原话"}。
            atmosphere 用 set，line 为35字内第一人称当时的心境；沉默不证明想念。
            moment 用 set。thought 的 topic 选 spark/care/promise/knot；create 新建，promote/update/settle 必须用 target 填所给的挂念编号，不能猜；update/settle 沿用原 topic。promote 只将 spark 升为 care/promise/knot，默认 care。只在有新原话支持时改动或了却。
            kind 选 viewpoint/interest/habit，phase 选 propose/revise/pause，basis 选 observe/confirm/change/direct。新项用 propose，id 留空。已有项的印证或改口用 revise，沿用所给 id 和 kind；印证（confirm）保留原 scope，改口用 change。直接叮嘱才用 direct。quote 必须是本轮逐字原话，不要用历史解释作为证据。
        """.trimIndent()
        val remainingSlots=(0..3).filterNot{it in batch.usedSlots.orEmpty()}
        val data=Gson().toJson(items.mapIndexed{i,it->mapOf("source" to i+1,"用户原话" to it.input,"已实际说过的正文" to it.spoken)})
        val fixed=listOf(WireMessage("system",guide+"\n本子批可用名额：余温 ${remainingSlots.count{it==0}}，念头 ${remainingSlots.count{it in 1..2}}，点滴 ${remainingSlots.count{it==3}}。"),WireMessage("user",data))
        val spare=AdaptiveContext.inputLimit(config.contextTokens,config.outputTokens)-fixed.sumOf{ConservativeTokens.tokens(it.content)+8}
        if(spare<0)throw CompanionModelFailure(ChatFailure.CONTEXT_CAPACITY)
        val targets=thoughts.take(12)
        val notes=Gson().toJson(mapOf("可更新的挂念" to targets.mapIndexed{i,t->mapOf("id" to i+1,"topic" to t.topic,"内容" to t.line)},"可修订的学习" to learning.takeLast(16).map{mapOf("id" to it.id,"内容" to it.content,"scope" to it.scope,"kind" to it.kind)}))
        val include=ConservativeTokens.tokens(notes)+8<=spare
        val messages=if(include)listOf(fixed.first(),WireMessage("system",notes),fixed.last())else fixed
        return StructuredModelCall(client).generate("reply_batch_review",config,key,messages,active=active){raw->
            parse(raw,batch,items,if(include)targets else emptyList(),now,if(include)learning.takeLast(16).map{it.id}.toSet() else emptySet())
        }
    }
    private fun verifiedQuote(raw:String,input:String):String {
        val quote=raw.trim().trim('「','」','“','”','"')
        require(quote.isNotBlank() && quote in input)
        return quote
    }
    private fun learningCandidates(row:JsonObject):Sequence<JsonElement> {
        val record=row["record"]?.takeIf{it.isJsonObject}?.asJsonObject
        val flat=record?.takeIf{it.has("kind") || it.has("phase") || it.has("content")}
        return sequenceOf(record?.get("learning"),row["learning"],flat)
            .filterNotNull().filterNot{it.isJsonNull}
            .flatMap{if(it.isJsonArray)it.asJsonArray.asSequence()else sequenceOf(it)}
    }

    private fun parseLearning(row:JsonObject,item:ReplyAccountingQueue.Item,allowedLearning:Set<String>):JsonObject? {
        var found=false
        val learning=learningCandidates(row).firstNotNullOfOrNull { value ->
            found=true
            runCatching {
                val candidate=value.asJsonObject
                fun text(key:String,limit:Int=1200,allowEmpty:Boolean=false):String {
                    val field=requireNotNull(candidate[key])
                    require(field.isJsonPrimitive && field.asJsonPrimitive.isString)
                    return field.asString.also{require(it.length<=limit && (allowEmpty || it.isNotBlank()))}
                }
                require(text("kind") in setOf("viewpoint","interest","habit"))
                val phase=text("phase")
                require(phase in setOf("propose","revise","pause"))
                val id=text("id",160,allowEmpty=true)
                require(phase=="propose" || id in allowedLearning)
                text("scope")
                text("content")
                val quote=verifiedQuote(text("quote"),item.input)
                require(text("basis") in setOf("observe","confirm","change","direct"))
                candidate.deepCopy().apply{
                    addProperty("quote",quote)
                    add("evidence",Gson().toJsonTree(listOf(mapOf("layer" to "fact","source" to item.source.turnId))))
                }
            }.getOrNull()
        }
        if(found && learning==null)Diagnostics.event("review.field.ignored",mapOf("field" to "learning"))
        return learning
    }

    private fun unwrapJsonFence(raw:String):String {
        val text=raw.trim()
        if(!text.startsWith("```") || !text.endsWith("```"))return raw
        val newline=text.indexOf('\n')
        if(newline<0)return raw
        val header=text.substring(0,newline).trim()
        if(header!="```" && !header.equals("```json",ignoreCase=true))return raw
        val body=text.substring(newline+1,text.length-3).trim()
        return body.ifBlank{raw}
    }

    fun parse(raw:String,batch:ReplyAccountingQueue.Batch,items:List<ReplyAccountingQueue.Item>,targets:List<InnerEvent>,now:Long,allowedLearning:Set<String> = emptySet()):InnerResult {
        val obj=JsonParser.parseString(unwrapJsonFence(raw)).asJsonObject
        val rows=obj.getAsJsonArray("records")
        require(rows.size()==items.size)
        val records=items.mapIndexed{i,item->
            val row=rows[i].asJsonObject
            require(row["source"].asBigDecimal.intValueExact()==i+1 && (row.has("record") || row.has("learning")))
            val learning=parseLearning(row,item,allowedLearning)
            item.source.turnId to learning?.let{JsonObject().apply{add("learning",it)}}
        }.toMap()
        val used=batch.usedSlots.orEmpty().toMutableSet()
        val events=mutableListOf<InnerEvent>()
        for(v in obj["events"]?.takeIf{it.isJsonArray}?.asJsonArray?.asList().orEmpty()){
            val e=runCatching{
                val j=v.asJsonObject
                val kind=j["kind"].asString;val op=j["op"].asString;val rawLine=j["line"].asString.trim()
                val slots=when(kind){"atmosphere"->0..0;"thought"->1..2;"moment"->3..3;else->error("kind")}
                val slot=slots.first{it !in used}
                val length=rawLine.codePointCount(0,rawLine.length)
                require(length in 1..(if(kind=="atmosphere")80 else 160))
                val line=if(kind=="atmosphere" && length>35)rawLine.substring(0,rawLine.offsetByCodePoints(0,34))+"…" else rawLine
                val suppliedTone=j["tone"]?.takeUnless{it.isJsonNull}
                require(kind=="atmosphere" || suppliedTone==null)
                val tone=suppliedTone?.takeIf{it.isJsonPrimitive && it.asJsonPrimitive.isString}
                    ?.asString?.uppercase()?.takeIf{it in InnerEvents.tones}
                val prior=if(op in setOf("promote","update","settle")) targets[j["target"].asBigDecimal.intValueExact()-1] else null
                require(prior==null || events.none{it.previous==prior.id})
                fun suppliedTopic()=j["topic"]?.takeUnless{it.isJsonNull}?.asString
                val topic=if(kind=="thought")when(op){
                    "create"->suppliedTopic().also{require(it in setOf("spark","care","promise","knot"))}
                    "update","settle"->requireNotNull(prior).topic
                    "promote"->{
                        require(prior?.topic=="spark")
                        val requested=suppliedTopic()
                        if(requested==null || requested=="spark")"care"
                        else requested.also{require(it in setOf("care","promise","knot"))}
                    }
                    else->error("thought operation")
                }else{
                    require(op=="set" && suppliedTopic()==null)
                    null
                }
                val cited=j.getAsJsonArray("evidence").map{proof->
                    val p=proof.asJsonObject;val item=items[p["source"].asBigDecimal.intValueExact()-1]
                    verifiedQuote(p["quote"].asString,item.input)
                    item
                }.distinctBy{it.source}
                require(cited.isNotEmpty())
                val at=cited.maxOf{it.at}
                require(prior==null || prior.at<=at)
                InnerEvent(UUID.randomUUID().toString(),batch.segment,slot,kind,topic,op,prior?.let{it.root?:it.id},prior?.id,"model",tone,line,
                    maxOf(at,prior?.let{it.at+1}?:at),now,cited.map{InnerEvidence(it.source,RelationshipBackup.hash(it.input))})
            }.onFailure{Diagnostics.event("review.field.ignored",mapOf("field" to "inner_event"))}.getOrNull()?:continue
            used+=e.slot;events+=e
        }
        return InnerResult(records,events)
    }
}
