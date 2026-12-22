package app.lianxu.independent

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant

class InnerEventsTest {
    private val item=ReplyAccountingQueue.Item(ChatTurn("t","a",12,13,TurnState.COMPLETED,1,"cfg",null),
        SourceRef("a",12,1),"明天要去复诊","好",1000,"COMPLETED")
    private val batch=ReplyAccountingQueue.Batch("old",emptyList())
    private val proof="""[{"source":1,"quote":"去复诊"}]"""
    private val care="""{"kind":"thought","op":"create","topic":"care","line":"想知道复诊结果","evidence":$proof}"""
    private fun learning(content:String="留心复诊",phase:String="propose",id:String="",quote:String="去复诊",basis:String="observe")=
        """{"id":"$id","kind":"habit","scope":"复诊","content":"$content","phase":"$phase","quote":"$quote","basis":"$basis"}"""
    private fun parseLearning(row:String,allowed:Set<String> = emptySet())=
        ReviewBatchModel.parse("""{"records":[{"source":1,$row}],"events":[]}""",batch,listOf(item),emptyList(),1001,allowed)
            .records.getValue(item.source.turnId)?.getAsJsonObject("learning")

    private fun raw(vararg events:String)="""{"records":[{"source":1,"record":null}],"events":[${events.joinToString()}]}"""
    private fun parse(vararg events:String)=ReviewBatchModel.parse(raw(*events),batch,listOf(item),emptyList(),1001).events
    @Test fun providerCannotForgeHashOrUseAssistantQuoteAndSplitSlotsStaySpent(){
        val rows=parse(care,care.replace("去复诊","好"),care,care)
        assertEquals(listOf(1,2),rows.map{it.slot})
        assertEquals(RelationshipBackup.hash(item.input),rows.first().evidence.single().hash)
        val remaining=batch.copy(id="child",segmentId=batch.segment,usedSlots=setOf(1))
        val event=ReviewBatchModel.parse(raw(care,care),remaining,listOf(item),emptyList(),2000).events.single()
        assertEquals("old",event.segment);assertEquals(2,event.slot)
    }
    @Test fun unicodeBoundaryAndReadTimeExpiry(){
        fun atmosphere(line:String,tone:String="")="""{"kind":"atmosphere",$tone"op":"set","line":"$line","evidence":$proof}"""
        val exact="🙂".repeat(35)
        val event=parse(atmosphere(exact)).single()
        assertEquals(exact,event.line);assertNull(event.tone)
        for(length in listOf(36,80)){
            assertEquals("🙂".repeat(34)+"…",parse(atmosphere("🙂".repeat(length))).single().line)
        }
        assertTrue(parse(atmosphere("🙂".repeat(81))).isEmpty())
        for(tone in listOf("null","\"未知\"","{}")){
            assertNull(parse(atmosphere("放心了","\"tone\":$tone,")).single().tone)
        }
        assertEquals("CALM",parse(atmosphere("放心了","\"tone\":\"calm\",")).single().tone)
        val spark=parse(care.replace("care","spark")).single()
        fun at(age:Long,purpose:InnerPurpose)=InnerEvents.project(listOf(event,spark),purpose,1000+age)
        assertNotNull(at(InnerEvents.DAY-1,InnerPurpose.CHAT).atmosphere)
        assertNull(at(InnerEvents.DAY,InnerPurpose.CHAT).atmosphere)
        assertTrue(at(0,InnerPurpose.WAKE).thoughts.isEmpty())
        assertTrue(at(2*InnerEvents.DAY,InnerPurpose.NOW).thoughts.isEmpty())
    }
    @Test fun reviewOffersTheTargetTopicAndAcceptsASettlementWithoutRepeatingIt()=runBlocking{
        val root=parse(care.replace("care","promise")).single()
        val client=object:TextChatClient{
            override suspend fun complete(config:ModelConfig,key:String,request:TextChatRequest):TextChatResult{
                val notes=request.messages.single{it.content.contains("可更新的挂念")}
                val target=com.google.gson.JsonParser.parseString(notes.content).asJsonObject
                    .getAsJsonArray("可更新的挂念").single().asJsonObject
                assertEquals(1,target["id"].asInt)
                assertEquals(root.topic,target["topic"].asString)
                assertEquals(root.line,target["内容"].asString)
                return TextChatResult.Success(raw("""{"kind":"thought","op":"settle","line":"放下了","target":1,"evidence":$proof}"""))
            }
        }
        val config=ModelConfig("fake","fake","custom","https://example.invalid","fake",4096,512)
        val event=ReviewBatchModel.run(client,config,"",batch,listOf(item),listOf(root),emptyList(),"",1001){true}.events.single()
        assertEquals(root.id,event.previous);assertEquals("promise",event.topic)
    }
    @Test fun allowedThoughtTargetsSupplyTheTopicForUpdatesAndSettlements(){
        val root=parse(care.replace("care","promise")).single()
        fun change(op:String,topic:String="",prior:InnerEvent=root,target:Int=1):List<InnerEvent>{
            val edit="""{"kind":"thought","op":"$op",$topic"target":$target,"line":"记着这件事","evidence":$proof}"""
            return ReviewBatchModel.parse(raw(edit),batch,listOf(item),listOf(prior),1001).events
        }
        for(op in listOf("update","settle")){
            for(topic in listOf("","\"topic\":\"care\",")){
                val event=change(op,topic).single()
                assertEquals("promise",event.topic);assertEquals(root.id,event.previous)
            }
            assertTrue(change(op,target=2).isEmpty())
        }
        val spark=root.copy(topic="spark")
        for(topic in listOf("","\"topic\":\"spark\","))assertEquals("care",change("promote",topic,spark).single().topic)
        assertEquals("knot",change("promote","\"topic\":\"knot\",",spark).single().topic)
        assertTrue(change("promote",prior=root).isEmpty())
        assertTrue(change("promote","\"topic\":\"other\",",spark).isEmpty())
    }
    @Test fun wrappedQuotesStillRequireAnExactUserSubstring(){
        fun response(quote:String)=ReviewBatchModel.parse(raw(care.replace("去复诊",quote)).replace("\"record\":null",
            """ "record":{"learning":${learning(quote=quote)}}"""),batch,listOf(item),emptyList(),1001)
        for(quote in listOf(" 「去复诊」 ","“去复诊”")){
            val result=response(quote)
            assertEquals(item.source,result.events.single().evidence.single().ref)
            assertEquals("去复诊",result.records.getValue(item.source.turnId)!!.getAsJsonObject("learning").get("quote").asString)
        }
        for(quote in listOf("「去看医生」","「」")){
            val result=response(quote)
            assertTrue(result.events.isEmpty());assertNull(result.records.getValue(item.source.turnId))
        }
    }
    @Test fun learningAcceptsObjectOrArrayInTheTwoEnvelopePositions(){
        val valid=learning()
        val invalid=learning(quote="去看医生")
        for(row in listOf(
            """"record":{"learning":$valid}""",
            """"record":{"learning":[$invalid,$valid]}""",
            """"record":null,"learning":[$invalid,$valid]""",
            """"learning":$valid""",
        )){
            val result=requireNotNull(parseLearning(row))
            assertEquals("留心复诊",result["content"].asString)
            val evidence=result.getAsJsonArray("evidence").single().asJsonObject
            assertEquals(item.source.turnId,evidence["source"].asLong)
            assertEquals("fact",evidence["layer"].asString)
        }
    }

    @Test fun flatLearningIsAcceptedAndTheFirstValidCandidateWins(){
        val flat=learning(content="平铺")
        assertEquals("平铺",parseLearning(""""record":$flat""")?.get("content")?.asString)
        val nested=learning(content="嵌套")
        val fallback=learning(content="根层")
        val invalid=learning(content="",quote="去复诊")
        val row=""""record":{"learning":[$invalid,$nested,$flat]},"learning":$fallback"""
        assertEquals("嵌套",parseLearning(row)?.get("content")?.asString)
        assertEquals("根层",parseLearning(row.replace(nested,invalid).replace(flat,invalid))?.get("content")?.asString)
    }

    @Test fun invalidLearningNeverProducesARecordAndUpdatesRequireAKnownId(){
        val allowed=setOf("known")
        val invalid=listOf(
            learning(phase="update",id="known"),
            learning(phase="revise",id="unknown"),
            learning(quote="去看医生"),
            learning(basis="guess"),
            learning().replace("\"habit\"","\"unknown\""),
            learning(content=" "),
            "17",
            "null",
        )
        for(candidate in invalid)assertNull(parseLearning(""""record":{"learning":$candidate}""",allowed))
        assertNull(parseLearning(""""record":{"learning":[${invalid.joinToString()}]},"learning":[]""",allowed))
        val valid=learning(phase="revise",id="known",basis="change")
        assertEquals("known",parseLearning(""""record":null,"learning":$valid""",allowed)?.get("id")?.asString)
    }

    @Test fun childWithdrawalAndRootCorrectionReplay(){
        val root=parse(care).single()
        val closed=root.copy(id="closed",op="settle",root=root.id,previous=root.id,at=2000)
        val correction=closed.copy(id="corrected",actor="user",op="correct",previous=root.id,at=3000,line="",evidence=emptyList())
        fun view(vararg events:InnerEvent)=InnerEvents.project(events.toList(),InnerPurpose.NOW,4000)
        assertEquals(listOf(closed),view(closed,root).traces)
        assertEquals(listOf(root),view(root).thoughts)
        assertTrue(view(closed).traces.isEmpty())
        assertTrue(view(closed,correction,root).let{it.current+it.traces}.isEmpty())
    }
    @Test fun optionalMaterialLandsInDynamicZoneBeforeHistoryWithIdenticalSystemAndTools()=runBlocking{
        val root=parse(care).single()
        val base=PromptBuild.Ready(TextChatRequest(listOf(WireMessage("system","persona"),WireMessage("user","earlier"),WireMessage("assistant","answer"),WireMessage("user","today"))),20,false)
        val candidates=listOf(root to "dynamic",root.copy(id="other") to "unaffordable")
        val (result,ids)=CompanionPrompt.withInnerReferences(base,candidates){it.messages.size<=5}
        assertEquals(listOf(root.id),ids)
        val cfg=ModelConfig("fake","fake","custom","https://example.invalid","fake",4096,512)
        val old=ImageWire.body(cfg,base.request,false);val new=ImageWire.body(cfg,result.request,false)
        val a=old.getJSONArray("messages");val b=new.getJSONArray("messages")
        assertEquals(a.getJSONObject(0).toString(),b.getJSONObject(0).toString())
        assertEquals("dynamic",b.getJSONObject(1).getString("content"));assertEquals("earlier",b.getJSONObject(2).getString("content"))
        assertEquals("answer",b.getJSONObject(3).getString("content"));assertEquals("today",b.getJSONObject(4).getString("content"))
        assertEquals(old.opt("tools"),new.opt("tools"))
        assertEquals(base,CompanionPrompt.withInnerReferences(base,candidates){false}.first)
    }
    @Test fun evidenceDaysUseOriginalZoneAndCorrectionsResetWithoutResettingHeat(){
        val acc=RoleLearningProjector.Accumulator(emptyMap()){null}
        fun write(id:Long,date:String,zone:String?,phase:String,basis:String?):RoleLearningState{
            val ref=SourceRef("a",id,1)
            val learn=RoleLearning("l","interest","读书","一起看书",phase,listOf(RoleEvidence(ref)),lightRevision=phase=="revise",basis=basis)
            val flow=RoleUnderstanding(appraisal=null,feelings=emptyList(),goal=null,choices=emptyList(),selected="",judgment=null,
                feedback=emptyList(),learning=learn,usedLearningIds=emptyList(),consideredLearningIds=emptyList(),future=null,dependencies=learn.evidence)
            acc.append(RoleEntry(ref,flow,null,at=Instant.parse(date).toEpochMilli(),zone=zone))
            return acc.states.getValue("l")
        }
        val legacy=write(1,"2026-11-29T00:00:00Z","UTC","propose","observe")
        assertEquals("旧记录",legacy.evidenceLabel);assertFalse(legacy.eligible)
        assertTrue(write(2,"2026-11-30T00:00:00Z","UTC","revise","confirm").evidenceDays!!.isEmpty())
        assertEquals("Etc/UTC",ChatLedger.capturedZone(java.time.ZoneId.of("UTC")))
        acc.states.clear()
        assertFalse(write(1,"2026-12-01T15:00:00Z","Asia/Shanghai","propose","observe").eligible)
        val same=write(2,"2026-12-01T15:30:00Z","Asia/Shanghai","revise","confirm")
        assertEquals(1,same.evidenceDays!!.size);assertFalse(same.eligible)
        assertTrue(write(3,"2026-12-01T16:01:00Z","Asia/Shanghai","revise","confirm").eligible)
        assertFalse(write(4,"2026-12-02T16:01:00Z","Asia/Shanghai","revise","change").eligible)
        assertTrue(write(5,"2026-12-02T16:02:00Z","Asia/Shanghai","revise","direct").eligible)
        assertFalse(write(6,"2026-12-02T16:03:00Z","Asia/Shanghai","pause","direct").eligible)
    }
}
