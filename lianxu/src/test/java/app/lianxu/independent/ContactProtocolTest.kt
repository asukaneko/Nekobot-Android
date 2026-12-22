package app.lianxu.independent

import com.google.gson.Gson
import java.time.Instant
import java.time.ZoneId
import java.util.TimeZone
import org.junit.Assert.*
import org.junit.Test

class ContactProtocolTest {
    @Test fun everyBoundaryIncludingCrlfYieldsOnlyDialogue(){
        val body="第一条。\n\n第二条 [链接](地址)"
        for(sep in listOf("\n","\r\n")){
            val wire=body+sep+"[[lx-followup:25]]"
            for(i in 0..wire.length){
                val tail=FollowupTail()
                val first=tail.append(wire.take(i))
                assertTrue(body.startsWith(first))
                assertEquals(body,first+tail.append(wire.drop(i))+tail.finish())
                assertEquals(25,tail.minutes)
            }
        }
    }
    @Test fun literalAndControlLinesSplitIntoSingleCharacters(){
        val tail=FollowupTail()
        val body="第一句。\n\n第二句。"
        val wire=body+"\r\n[[lx-followup:30]]\r\n"
        assertEquals(body,wire.map{tail.append(it.toString())}.joinToString("")+tail.finish())
        assertEquals(30,tail.minutes)
    }
    @Test fun whitespaceInTailWorksAcrossSingleCharacterChunks(){
        for(tag in listOf("[[lx-followup: 25]]","[[lx-followup:25]] ","[[lx-followup: 25 ]]  ")){
            val tail=FollowupTail()
            assertEquals("你好",("你好\n"+tag).map{tail.append(it.toString())}.joinToString("")+tail.finish())
            assertEquals(25,tail.minutes)
        }
    }
    @Test fun markdownAndOrdinaryBracketsRemainLiteral(){
        for(body in listOf("[链接](abc)","只说 [[甲]] 就好","\u0060\u0060\u0060\n[[lx-followup:25]]\n\u0060\u0060\u0060","还在等 [","~~~txt\n[[lx-followup:5]]\n~~~")){
            assertEquals(body to 0,FollowupTail.parse(body))
        }
    }
    @Test fun malformedDuplicateAndEmptyDoNotSchedule(){
        for(tag in listOf("[[lx-followup:4]]","[[lx-followup:181]]","[[lx-followup=25]]","[[lx-followup 25]]","[[lx-followup:x]]","[[lx-followup:25","[[lx-","[[lx-followup:25]]\n[[lx-followup:25]]")){
            assertEquals("你好" to 0,FollowupTail.parse("你好\n"+tag))
        }
        assertEquals("" to 0,FollowupTail.parse("[[lx-followup:25]]"))
        assertEquals("你好\n继续" to 0,FollowupTail.parse("你好\n[[lx-followup:25]]\n继续"))
    }
    @Test fun inlineTextAndTrailingDialogueSurviveEveryChunkBoundary(){
        val long="还有件事".repeat(40)
        for((wire,body,minutes) in listOf(
            Triple("[lx-followup:30]","[lx-followup:30]",0),
            Triple("早点睡 [[lx-followup:30]]","早点睡",30),
            Triple("之前\n[[lx-followup:0]] 还有一件事","之前\n 还有一件事",0),
            Triple("[[lx-followup:30]]"+" ".repeat(50)+long," ".repeat(50)+long,0),
            Triple("[[lx-followup:30","",0),Triple("[[lx-followup:30]]","",0)
        )){
            for(i in 0..wire.length){
                val tail=FollowupTail()
                assertEquals(body,tail.append(wire.take(i))+tail.append(wire.drop(i))+tail.finish())
            }
            assertEquals(body to minutes,FollowupTail.parse(wire))
        }
    }
    @Test fun inlineTrailingTagConsumesAdjacentWhitespaceAtEverySplitAndChunkSize(){
        val cases=listOf(
            Triple("晚安[[lx-followup:30]]","晚安",30),
            Triple("晚安 [[lx-followup:30]]","晚安",30),
            Triple("晚安\t[[lx-followup:5]]  ","晚安",5),
            Triple("晚安[[lx-followup:0]]","晚安",0),
            Triple("晚安[[lx-followup:4]]","晚安",0),
            Triple("晚安[[lx-followup:181]]","晚安",0),
            Triple("晚安[[lx-followup:180]]","晚安",180),
            Triple("晚安[[lx-followup:30]]\r\n \t","晚安",30)
        )
        for((wire,body,tagMinutes) in cases){
            assertEquals(body to tagMinutes,FollowupTail.parse(wire))
            for(i in 0..wire.length){
                val tail=FollowupTail()
                val first=tail.append(wire.take(i))
                assertEquals(body,first+tail.append(wire.drop(i))+tail.finish())
                assertEquals(tagMinutes,tail.minutes)
            }
            val chars=FollowupTail()
            assertEquals(body,wire.map{chars.append(it.toString())}.joinToString("")+chars.finish())
            assertEquals(tagMinutes,chars.minutes)
        }
        assertEquals("" to null,FollowupTail.read("   [[lx-followup:30]]"))
        assertEquals("" to 0,FollowupTail.parse("   [[lx-followup:30]]"))
    }
    @Test fun inlineMalformedNonDigitAndFencedTagsRemainLiteral(){
        for(wire in listOf(
            "晚安[[lx-followup:x]]","晚安[[lx-followup:]]","晚安[[lx-followup:1234]]",
            "晚安[[lx-followup:30]","晚安[[lx-followup:30]x","晚安[[lx-followup=30]]",
            "晚安[[lx-followup:30]]+后面","\u0060\u0060\u0060\n晚安[[lx-followup:30]]\n\u0060\u0060\u0060",
            "~~~txt\n晚安[[lx-followup:30]]\n~~~"
        )){
            assertEquals(wire to 0,FollowupTail.parse(wire))
            assertEquals(wire to null,FollowupTail.read(wire))
            for(i in 0..wire.length){
                val tail=FollowupTail()
                assertEquals(wire,tail.append(wire.take(i))+tail.append(wire.drop(i))+tail.finish())
            }
        }
    }
    @Test fun inlineTagFollowedByAnotherLineReplaysOriginalIncludingCrlf(){
        for(sep in listOf("\n","\r\n")){
            val wire="晚安[[lx-followup:30]]"+sep+"还有一句"
            assertEquals(wire to 0,FollowupTail.parse(wire))
            assertEquals(wire to null,FollowupTail.read(wire))
            for(i in 0..wire.length){
                val tail=FollowupTail()
                assertEquals(wire,tail.append(wire.take(i))+tail.append(wire.drop(i))+tail.finish())
                assertEquals(0,tail.minutes)
            }
            val blank="晚安[[lx-followup:30]]"+sep+sep+"还有一句"
            assertEquals(blank to 0,FollowupTail.parse(blank))
            for(i in 0..blank.length){
                val tail=FollowupTail()
                assertEquals(blank,tail.append(blank.take(i))+tail.append(blank.drop(i))+tail.finish())
            }
        }
    }
    @Test fun duplicateInlineTagReplaysEarlierLiteralAndConsumesFinalTrailingTag(){
        assertEquals("晚安[[lx-followup:30]]" to 45,FollowupTail.parse("晚安[[lx-followup:30]][[lx-followup:45]]"))
        assertEquals("晚安[[lx-followup:30]] " to 45,FollowupTail.parse("晚安[[lx-followup:30]] [[lx-followup:45]]"))
        val wire="晚安[[lx-followup:30]][[lx-followup:45]]"
        for(i in 35..wire.length){
            val tail=FollowupTail()
            assertEquals("晚安[[lx-followup:30]]",tail.append(wire.take(i))+tail.append(wire.drop(i))+tail.finish())
            assertEquals(45,tail.minutes)
        }
    }
    @Test fun inlineTrailingTagBeforeControlLineStaysLiteralAndKeepsFinalZeroMinutes(){
        val wire="晚安[[lx-followup:30]]\n[[lx-followup:0]]"
        assertEquals("晚安[[lx-followup:30]]" to 0,FollowupTail.parse(wire))
        val crlf="晚安[[lx-followup:30]]\r\n[[lx-followup:0]]"
        assertEquals("晚安[[lx-followup:30]]" to 0,FollowupTail.parse(crlf))
        val tail=FollowupTail()
        assertEquals("晚安[[lx-followup:30]]",tail.append(wire)+tail.finish())
        assertEquals(0,tail.minutes)
    }
    @Test fun toolSchemaIsIdenticalAcrossZonesAndOffersOnlyAppointmentActions(){
        val original=TimeZone.getDefault()
        try{
            fun schema(zone:String):String {TimeZone.setDefault(TimeZone.getTimeZone(zone));return Gson().toJson(AppointmentTool.definition)}
            val a=schema("Asia/Shanghai");assertEquals(a,schema("UTC"))
            for(key in listOf("set","list","update","cancel","memory_id","remind","say","daily"))assertTrue(key in a)
            assertFalse("evidence" in a);assertFalse("Asia/Shanghai" in a)
        }finally{TimeZone.setDefault(original)}
    }
    @Test fun dailyOccurrenceUsesLocalCivilDayAcrossDaylightSaving(){
        val zone=ZoneId.of("America/New_York")
        val at=Instant.parse("2026-03-07T14:00:00Z").toEpochMilli()
        assertEquals(Instant.parse("2026-03-08T13:00:00Z").toEpochMilli(),ContactSchedule.nextOccurrence(540,at,zone))
    }
    /** 追问说明只讲机制：纯文字用末行标记，工具那一轮靠自己的 followup_minutes 字段。 */
    @Test fun followupInstructionCoversTextRepliesAndLeavesTheFieldToTheToolSchema(){
        val instruction=FollowupTail.INSTRUCTION
        for(token in listOf("[[lx-followup:N]]","followup_minutes","情绪、性格和两人语境","自动取消","空间","赌气","睡觉","标记会自动剥离，用户不可见")) {
            assertTrue("instruction should mention $token",token in instruction)
        }
        // 表情、语音有没有开是每一轮才定的：说明里不点名具体工具，缺哪个都不会说错。
        for(tool in listOf("send_sticker","send_short_voice")){
            assertFalse("instruction must not name $tool",tool in instruction)
        }
    }
    /** 没工具、只有表情、表情加语音三种情形都落回同一份追问分钟，后续合组失败也不丢。 */
    @Test fun followupMinutesSurviveEveryToolSetAndAFailedMerge(){
        assertEquals("晚安" to 30,FollowupTail.parse("晚安\n[[lx-followup:30]]"))
        fun carries(schema:Map<String,Any>):Boolean{
            val parameters=(schema["function"] as Map<*,*>)["parameters"] as Map<*,*>
            val properties=parameters["properties"] as Map<String,Any>
            return FollowupTail.TOOL_PARAM_NAME in properties
        }
        assertTrue("只有表情的目录也要能填追问",carries(SendSticker.definition(false)))
        assertTrue("表情与语音同开时同样能填",carries(SendSticker.definition(true)))
        assertTrue("语音整组的工具同样能填",carries(OrderedChatReply.definition))
        assertEquals(45,FollowupTail.parseToolMinutes(45))
        assertEquals(45,FollowupTail.parseToolMinutes(45.0))
        val sticker=ChatToolCall("a",SendSticker.NAME,
            """{"segments":[{"type":"text","text":"晚安"}],"followup_minutes":45}""")
        val voice=ChatToolCall("b",OrderedChatReply.TOOL_NAME,"""{"segments":[{"type":"voice","text":"早点睡"}]}""")
        // 模型把整组拆成多次调用：合回一组后追问分钟仍在，且只保留一次。
        val merged=SendSticker.presentation(listOf(sticker,voice),stickers=true,voice=true)
        assertNotNull("同一轮的表情与语音应当合回一组",merged)
        val group=Gson().fromJson(merged!!.arguments,Map::class.java)
        assertEquals(45,(group[FollowupTail.TOOL_PARAM_NAME] as Number).toInt())
        assertEquals(2,(group["segments"] as List<*>).size)
        // 两次都填了同一字段就合不了组：这轮退回纯文字末行那条路，追问照旧生效。
        val doubled=voice.copy(arguments="""{"segments":[{"type":"voice","text":"早点睡"}],"followup_minutes":45}""")
        assertNull("同一个字段填两次不合组",SendSticker.presentation(listOf(sticker,doubled),stickers=true,voice=true))
        assertEquals("早点睡" to 45,FollowupTail.parse("早点睡\n[[lx-followup:45]]"))
    }
}
