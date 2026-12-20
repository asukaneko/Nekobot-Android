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
    @Test fun inlineTrailingFollowupTagsAreStrippedPerSegmentAndToolParameterWins(){
        val incoming=listOf(voice("去洗澡吧[[lx-followup:60]]"),text("下一句 [[lx-followup:5]]"))
        val visible=listOf(voice("去洗澡吧"),text("下一句"))
        val parsed=requireNotNull(OrderedChatReply.parse(arguments(incoming)))
        assertEquals(visible,parsed.parts)
        assertEquals(5,parsed.followMinutes)
        val overridden=arguments(listOf(voice("去洗澡吧[[lx-followup:60]]"))).dropLast(1)+""","followup_minutes":0}"""
        assertEquals(0,requireNotNull(OrderedChatReply.parse(overridden)).followMinutes)
    }

    @Test fun voiceGuidanceDescriptionsArePositiveAndIndependent(){
        assertEquals("type=voice 且填写了 tone 时一并填写 1.0–3.0 的一位小数，控制声音对 tone 的贴合强度；数值越高，越紧贴 tone 演绎。参考：1.0 平稳讲述，2.0 明显情绪起伏，2.5–3.0 强烈戏感。",VOICE_GUIDANCE_BOTH_DESCRIPTION)
        assertEquals("type=voice 时一并填写 1.0–3.0 的一位小数，控制声音对导演词的贴合强度；数值越高，越紧贴导演词演绎。参考：1.0 平稳讲述，2.0 明显情绪起伏，2.5–3.0 强烈戏感。",VOICE_GUIDANCE_CUSTOM_DESCRIPTION)
        assertFalse(VOICE_GUIDANCE_BOTH_DESCRIPTION==VOICE_GUIDANCE_CUSTOM_DESCRIPTION)
        for(text in listOf(VOICE_GUIDANCE_BOTH_DESCRIPTION,VOICE_GUIDANCE_CUSTOM_DESCRIPTION)){
            assertTrue("tone" in text||"导演词" in text);assertTrue("1.0 平稳讲述" in text&&"2.0 明显情绪起伏" in text&&"2.5–3.0 强烈戏感" in text)
            assertFalse("可选" in text);assertFalse("不填" in text||"不能" in text||"请勿" in text)
        }
    }

    @Test fun voiceToolDescriptionGuidesNaturalPunctuationPositively() {
        val description=JSONObject(com.google.gson.Gson().toJson(OrderedChatReply.definition))
            .getJSONObject("function").getString("description")
        val exact="语音段只写角色能直接说出口的原话，贴合角色口吻，自然口语化，按语气用句号、问号、叹号或省略号停顿收尾；文字段按平时聊天习惯写。"
        assertTrue("语音工具说明应精确包含定稿正向引导", exact in description)
        assertFalse("旧的负面表述应已移除", "别念书面语、括弧动作或标点" in description)
    }

    @Test fun stickerGuidanceOnlyAppearsWithStickerOfferAndOccupiesExactSlot() {
        val gson=com.google.gson.Gson()
        fun desc(def:Map<String,Any>)=JSONObject(gson.toJson(def)).getJSONObject("function").getString("description")
        val base=desc(OrderedChatReply.definition)
        assertEquals("default definition must stay byte-identical",gson.toJson(OrderedChatReply.definition),gson.toJson(OrderedChatReply.definition(VoiceDirectorConfig(),withStickers = false)))
        val stickerLine="本轮若一并发表情包，改用 send_sticker 一次提交整组文字、表情和语音。"
        val withSticker=desc(OrderedChatReply.definition(VoiceDirectorConfig(),withStickers = true))
        assertTrue(stickerLine in withSticker)
        assertEquals("new sentence only slots in before the followup tail",base,withSticker.replace(stickerLine,""))
        assertTrue(withSticker.endsWith("不写类型标签。$stickerLine"+"开启短时追问时可一并填 followup_minutes。"))
        assertFalse("positive guidance has no negative examples","不要" in withSticker||"不能" in withSticker||"别" in withSticker)
        // Director schema still follows the same tier rules; only the description gains the positive line.
        val autoSticker=OrderedChatReply.definition(VoiceDirectorConfig(true,"",null),withStickers = true)
        val autoBase=OrderedChatReply.definition(VoiceDirectorConfig(true,"",null),withStickers = false)
        assertEquals(desc(autoBase),desc(autoSticker).replace(stickerLine,""))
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

    @Test fun directorSchemaFollowsTierAndManualSliderValueNeverChangesDefinition(){
        val gson=com.google.gson.Gson()
        fun fn(def:Map<String,Any>)=JSONObject(gson.toJson(def)).getJSONObject("function")
        fun segmentProps(def:Map<String,Any>):JSONObject=fn(def).getJSONObject("parameters").getJSONObject("properties")
            .getJSONObject("segments").getJSONObject("items").getJSONObject("properties")
        fun required(def:Map<String,Any>):List<String>{
            val arr=fn(def).getJSONObject("parameters").getJSONObject("properties")
                .getJSONObject("segments").getJSONObject("items").getJSONArray("required")
            return (0 until arr.length()).map{arr.getString(it)}
        }
        val original=OrderedChatReply.definition
        val originalDesc=fn(original).getString("description")
        val disabled=segmentProps(original)
        assertEquals(setOf("type","text"),disabled.keys().asSequence().toSet())
        assertEquals(listOf("type","text"),required(original))

        val bothAuto=OrderedChatReply.definition(VoiceDirectorConfig(true,"",null))
        val autoProps=segmentProps(bothAuto)
        assertEquals(setOf("type","text","tone","guidance"),autoProps.keys().asSequence().toSet())
        assertEquals(listOf("type","text"),required(bothAuto))
        assertEquals("string",autoProps.getJSONObject("tone").getString("type"))
        assertEquals(VOICE_TONE_DESCRIPTION,autoProps.getJSONObject("tone").getString("description"))
        assertEquals("number",autoProps.getJSONObject("guidance").getString("type"))
        assertEquals(VOICE_GUIDANCE_BOTH_DESCRIPTION,autoProps.getJSONObject("guidance").getString("description"))
        assertEquals(originalDesc,fn(bothAuto).getString("description"))

        val customToneOnly=OrderedChatReply.definition(VoiceDirectorConfig(true,"温柔一些",null))
        assertEquals(setOf("type","text","guidance"),segmentProps(customToneOnly).keys().asSequence().toSet())
        assertEquals(VOICE_GUIDANCE_CUSTOM_DESCRIPTION,segmentProps(customToneOnly).getJSONObject("guidance").getString("description"))
        assertEquals(originalDesc,fn(customToneOnly).getString("description"))

        val manualA=OrderedChatReply.definition(VoiceDirectorConfig(true,"",2.0f))
        val manualB=OrderedChatReply.definition(VoiceDirectorConfig(true,"",2.9f))
        assertEquals(setOf("type","text","tone"),segmentProps(manualA).keys().asSequence().toSet())
        assertEquals("manual slider value must not change schema",gson.toJson(manualA),gson.toJson(manualB))

        val bothFixed=OrderedChatReply.definition(VoiceDirectorConfig(true,"温柔",2.4f))
        assertEquals(gson.toJson(original),gson.toJson(bothFixed))

        val stickerOriginal=SendSticker.definition(true)
        assertEquals(setOf("type","text","id"),segmentProps(stickerOriginal).keys().asSequence().toSet())
        val stickerAuto=SendSticker.definition(true,VoiceDirectorConfig(true,"",null))
        assertEquals(setOf("type","text","id","tone","guidance"),segmentProps(stickerAuto).keys().asSequence().toSet())
        assertEquals(fn(original).getString("description").let{it.isNotBlank()},true)
        assertEquals(fn(stickerOriginal).getString("description"),fn(stickerAuto).getString("description"))
        val stickerNoVoice=SendSticker.definition(false,VoiceDirectorConfig(true,"",null))
        assertEquals(setOf("type","text","id"),segmentProps(stickerNoVoice).keys().asSequence().toSet())
    }

    @Test fun directorModifiersParseFragileAndNeverEnterLayoutOrAudioKey(){
        val raw="""{"segments":[
            {"type":"text","text":"文字","tone":"误填在文字上","guidance":2.5},
            {"type":"voice","text":"第一句","tone":"  轻一点\n再慢些  ","guidance":2.25},
            {"type":"voice","text":"第二句","tone":42,"guidance":"2.0"}
        ]}"""
        val parsed=requireNotNull(OrderedChatReply.parse(raw))
        assertNull(parsed.parts[0].voiceTone);assertNull(parsed.parts[0].voiceGuidance)
        assertEquals("轻一点 再慢些",parsed.parts[1].voiceTone)
        assertEquals(2.3,parsed.parts[1].voiceGuidance!!,0.0001)
        assertNull(parsed.parts[2].voiceTone);assertNull(parsed.parts[2].voiceGuidance)

        val longTone="声".repeat(305)
        val long=requireNotNull(OrderedChatReply.parse("""{"segments":[{"type":"voice","text":"长句","tone":"$longTone","guidance":9}]}""")).parts.single()
        assertEquals(300,long.voiceTone!!.codePointCount(0,long.voiceTone!!.length))
        assertEquals(3.0,long.voiceGuidance!!,0.0001)

        val control=requireNotNull(OrderedChatReply.parse("""{"segments":[{"type":"voice","text":"保留语音","tone":"\t带控制符","guidance":null}]}""")).parts.single()
        assertEquals("保留语音",control.text);assertNull(control.voiceTone);assertNull(control.voiceGuidance)

        val badToneJson=JSONObject().put("segments",JSONArray().put(JSONObject().put("type","voice").put("text","保留").put("tone","\uD800"))).toString()
        val badTone=requireNotNull(OrderedChatReply.parse(badToneJson)).parts.single()
        assertEquals("保留",badTone.text);assertNull(badTone.voiceTone)

        // None of the transient modifiers enter layout, backup-facing encoded JSON or audio keys.
        val body=OrderedChatReply.body(parsed.parts)
        val layout=OrderedChatReply.encode(parsed.parts)
        assertFalse(layout.contains("voiceTone"));assertFalse(layout.contains("voiceGuidance"));assertFalse(layout.contains("轻一点"))
        assertEquals(parsed.parts.map{it.copy(voiceTone=null,voiceGuidance=null)},OrderedChatReply.decode(body,layout))
        val turn=ChatTurn("t","r",1,2,TurnState.COMPLETED,1,"m",null)
        assertEquals(OrderedChatReply.audioKey(turn,body,1,ReplyPart("第一句",true)),OrderedChatReply.audioKey(turn,body,1,parsed.parts[1]))
        assertNull(OrderedChatReply.parse("""{"segments":[{"type":"voice","text":"未知键","extra":1}]}"""))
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
