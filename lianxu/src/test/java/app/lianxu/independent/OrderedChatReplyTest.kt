package app.lianxu.independent

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class OrderedChatReplyTest {
    @Test fun receiptFromPublicReleaseRequiresUnchangedEffectiveSettings() {
        val config = ModelConfig("c","配置","custom","https://example.invalid/v1","m",16000,2048)
        val old = stableDigest("ModelConfig(id=c, name=配置, providerId=custom, baseUrl=https://example.invalid/v1, modelId=m, contextTokens=16000, outputTokens=2048, memoryOutputTokens=0)")
        assertTrue(config.matchesReceivedStamp(old))
        assertFalse(config.copy(thinkingMode="off").matchesReceivedStamp(old))
        assertFalse(config.copy(thinkingCustom="{}").matchesReceivedStamp(old))
        assertFalse(config.copy(streamReplies=false).matchesReceivedStamp(old))
        assertFalse(config.copy(modelId="other").matchesReceivedStamp(old))
    }
    @Test fun receiptFromBeforeExplicitVectorClassificationStillMatches() {
        val config = ModelConfig("c","配置","custom","https://example.invalid/v1","m",16000,2048,
            thinkingMode = "off", streamReplies = false, stickerTextOnly = true)
        val old = stableDigest("ModelConfig(id=c, name=配置, providerId=custom, baseUrl=https://example.invalid/v1, modelId=m, contextTokens=16000, outputTokens=2048, memoryOutputTokens=0, thinkingMode=off, thinkingCustom=, streamReplies=false, stickerTextOnly=true)")
        assertTrue(config.matchesReceivedStamp(old))
        assertFalse(config.copy(stickerTextOnly = false).matchesReceivedStamp(old))
        assertFalse(config.copy(embedding = true).matchesReceivedStamp(old))
    }
    private fun text(s:String)=ReplyPart(s,false)
    private fun voice(s:String)=ReplyPart(s,true)
    private fun arguments(parts:List<ReplyPart>)=JSONObject().put("segments",JSONArray().apply {
        parts.forEach { put(JSONObject().put("type",if(it.voice)"voice" else "text").put("text",it.text)) }
    }).toString()

    @Test fun protocolTailNeverEntersSpokenTextOrMixedReplyLayout() {
        val incoming=listOf(voice("你好\n[[lx-followup:25]]"),text("下一句\n[[lx-followup:5]]"))
        val visible=listOf(voice("你好"),text("下一句"))
        val parsed=requireNotNull(OrderedChatReply.parse(arguments(incoming)))
        val parts=parsed.parts
        assertEquals(5,parsed.followMinutes)
        assertEquals(visible,parts)
        assertEquals(visible,OrderedChatReply.decode(OrderedChatReply.body(parts),OrderedChatReply.encode(parts)))
    }
    @Test fun followupMinutesToolParameterOverridesSegmentTailFallsBackAndRejectsUnknownKeys() {
        val tagged=listOf(voice("去洗澡吧\n[[lx-followup:60]]"))
        val plain=listOf(voice("去洗澡吧"))
        fun withFollow(parts:List<ReplyPart>,rawFollow:String):String {
            val base=arguments(parts)
            return base.dropLast(1)+""","followup_minutes":$rawFollow}"""
        }
        assertEquals(25,requireNotNull(OrderedChatReply.parse(withFollow(plain,"25"))).followMinutes)
        assertEquals(30,requireNotNull(OrderedChatReply.parse(withFollow(plain,"\"30\""))).followMinutes)
        assertEquals(0,requireNotNull(OrderedChatReply.parse(withFollow(tagged,"0"))).followMinutes)
        assertEquals(0,requireNotNull(OrderedChatReply.parse(withFollow(tagged,"\"0\""))).followMinutes)
        for(outOfRange in listOf("4","181","-3","\"200\"")) {
            assertEquals(0,requireNotNull(OrderedChatReply.parse(withFollow(tagged,outOfRange))).followMinutes)
        }
        for(ignored in listOf("null","\"abc\"","25.5","true")) {
            assertEquals(60,requireNotNull(OrderedChatReply.parse(withFollow(tagged,ignored))).followMinutes)
            assertNull(OrderedChatReply.parse(withFollow(plain,ignored))!!.followMinutes)
        }
        assertEquals(60,requireNotNull(OrderedChatReply.parse(arguments(tagged))).followMinutes)
        assertNull(requireNotNull(OrderedChatReply.parse(arguments(plain))).followMinutes)
        assertEquals(OrderedChatReply.Parsed(listOf(voice("原句")),20),
            OrderedChatReply.parse("""{"text":"原句","followup_minutes":20}"""))
        for(bad in listOf(
            """{"segments":[{"type":"voice","text":"原句"}],"extra":1}""",
            """{"segments":[{"type":"voice","text":"原句"}],"followup_minutes":25,"extra":1}""",
            """{"text":"原句","extra":1}""",
            """{"followup_minutes":25}"""
        )) {
            assertNull(OrderedChatReply.parse(bad))
        }
        val gson=com.google.gson.Gson()
        assertEquals(gson.toJson(OrderedChatReply.definition),gson.toJson(OrderedChatReply.definition))
        val params=JSONObject(gson.toJson(OrderedChatReply.definition)).getJSONObject("function").getJSONObject("parameters")
        assertEquals(false,params.getBoolean("additionalProperties"))
        assertEquals(listOf("segments"),(0 until params.getJSONArray("required").length()).map{params.getJSONArray("required").getString(it)})
        val fm=params.getJSONObject("properties").getJSONObject("followup_minutes")
        assertEquals("integer",fm.getString("type"))
        assertEquals(0,fm.getInt("minimum"))
        assertEquals(180,fm.getInt("maximum"))
    }
    @Test fun exactOrderAndOriginalsSurviveStorage() {
        val cases=listOf(listOf(text("一句")),listOf(voice("一句")),listOf(text("甲"),text("乙")),
            listOf(voice("重复"),voice("重复")),listOf(text("一\n\n仍在同一段"),voice("二"),text("三"),voice("四"),voice("五")))
        for(parts in cases){
            assertEquals(OrderedChatReply.Parsed(parts,null),OrderedChatReply.parse(arguments(parts)))
            val body=OrderedChatReply.body(parts)
            val layout=OrderedChatReply.encode(parts)
            assertEquals(parts,OrderedChatReply.decode(body,layout))
            assertNull(OrderedChatReply.decode(body+"改动",layout))
            val delivery=ReplyDelivery()
            assertEquals(parts,delivery.finishOrdered(parts))
            assertEquals(parts.map{it.text},delivery.bubbles)
            val restored=ReplyDelivery().also{it.restore("");it.restoreFinal(delivery.bubbles)}
            restored.acknowledge(parts.size)
            assertEquals(body,restored.spoken)
        }
    }
    @Test fun legacyAndMalformedInputs() {
        assertEquals(OrderedChatReply.Parsed(listOf(voice("原句")),null),OrderedChatReply.parse("""{"text":"原句"}"""))
        for(raw in listOf("{}", """{"segments":[]}""","""{"segments":[{"type":"html","text":"a"}]}""",
            """{"segments":[{"type":"voice","text":42}]}""",arguments(listOf(voice("长".repeat(301)))),
            """{"text":"重复","segments":[{"type":"text","text":"重复"}]}""")){
            assertNull(OrderedChatReply.parse(raw))
        }
    }
    @Test fun toolBodyIsSoleReplyAndAcknowledgedContentIsNeverDuplicated() {
        val parts=listOf(text("好的"),voice("下班啦"))
        val call=ChatToolCall("reply","send_short_voice",arguments(parts))
        val target=VoiceTarget("owner","voice",1)
        val result=finishVoiceTool(TextChatResult.Success("重复的正文",listOf(call)),"",target,{target},
            VoiceTrace("unit",1),onReply={assertEquals(parts,it.parts)}) { assertEquals(target,it.target) }
        assertEquals("好的\n\n下班啦",(result as TextChatResult.Success).text)
        val delivery=ReplyDelivery()
        delivery.update("好的\n\n尚未发表");delivery.acknowledge(1)
        assertEquals(parts,delivery.finishOrdered(parts))
        delivery.acknowledge(2)
        assertEquals(result.text,delivery.spoken)
        val fromPreviousRound=ReplyDelivery()
        fromPreviousRound.update("好的\n\n草稿");fromPreviousRound.acknowledge(1)
        fromPreviousRound.nextResponse()
        assertEquals(parts,fromPreviousRound.finishOrdered(parts))
        fromPreviousRound.acknowledge(2)
        assertEquals(result.text,fromPreviousRound.spoken)
        val conflicted=ReplyDelivery()
        conflicted.update("已经发表\n\n待定");conflicted.acknowledge(1)
        val kept = listOf(text("已经发表")) + parts
        assertEquals(kept,conflicted.finishOrdered(parts))
        assertEquals(kept.map { it.text },conflicted.bubbles)
        assertEquals(1,conflicted.visible)
        assertEquals("已经发表",conflicted.stop())
    }
    @Test fun repeatedTextHasIndependentAudioAndPlainReplyStillSplitsNormally(){
        val turn=ChatTurn("t","r",1,2,TurnState.COMPLETED,1,"m",null)
        assertNotEquals(OrderedChatReply.audioKey(turn,"原句\n\n原句",0),OrderedChatReply.audioKey(turn,"原句\n\n原句",1))
        assertNull(OrderedChatReply.decode("旧文字",null))
        val segments=(1..12).map(Int::toString)
        val raw=segments.joinToString("\n\n")
        val delivery=ReplyDelivery().also{it.update(raw,final=true)}
        assertEquals(ChatBubbleSegments.forMessage(raw,false),delivery.bubbles)
        assertEquals(segments,delivery.bubbles)
    }

    @Test fun spokenLineBreaksFoldToOneSpaceButTextKeepsThemAndDecodeStaysExact() {
        assertEquals(OrderedChatReply.Parsed(listOf(voice("第一句 第二句")),null),
            OrderedChatReply.parse("""{"segments":[{"type":"voice","text":"第一句\n第二句"}]}"""))
        assertEquals(OrderedChatReply.Parsed(listOf(voice("甲 乙")),null),
            OrderedChatReply.parse("""{"segments":[{"type":"voice","text":"甲\r\n\r\n  乙"}]}"""))
        assertEquals(OrderedChatReply.Parsed(listOf(text("甲\n乙"),voice("丙 丁")),null),
            OrderedChatReply.parse("""{"segments":[{"type":"text","text":"甲\n乙"},{"type":"voice","text":"丙\n丁"}]}"""))
        assertEquals(OrderedChatReply.Parsed(listOf(voice("甲 乙")),45),
            OrderedChatReply.parse("""{"segments":[{"type":"voice","text":"甲\n乙\n[[lx-followup:45]]"}]}"""))
        val folded=requireNotNull(OrderedChatReply.parse("""{"segments":[{"type":"voice","text":"甲\n乙"}]}""")).parts
        assertEquals(listOf(voice("甲 乙")),folded)
        assertEquals(folded,OrderedChatReply.decode(OrderedChatReply.body(folded),OrderedChatReply.encode(folded)))
    }

    @Test fun spokenFoldStillRejectsOtherControlsBlankAndOverLongText() {
        for(raw in listOf(
            """{"segments":[{"type":"voice","text":"甲\t乙"}]}""",
            """{"segments":[{"type":"voice","text":"甲\u0000乙"}]}""",
            """{"segments":[{"type":"voice","text":"\n"}]}""",
            """{"segments":[{"type":"voice","text":"${"长".repeat(150)}\n${"长".repeat(151)}"}]}"""
        )) assertNull("spoken contract must still hold: $raw",OrderedChatReply.parse(raw))
        assertEquals(OrderedChatReply.Parsed(listOf(voice("${"长".repeat(149)} ${"长".repeat(150)}")),null),
            OrderedChatReply.parse("""{"segments":[{"type":"voice","text":"${"长".repeat(149)}\n${"长".repeat(150)}"}]}"""))
    }
}
