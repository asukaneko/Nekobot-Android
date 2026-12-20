package app.lianxu.independent

import com.google.gson.JsonParser
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class MemoryWrittenReferenceTest {
    @Test fun oldHistoryWithoutWrittenIdsStaysCompatibleAndAppendKeepsRecalledIds(){
        assertEquals(emptyList<String>() to emptyList<String>(),parseReferenceHistory(null))
        val old="""{"format":1,"memoryIds":["recalled-old"]}"""
        assertEquals(emptyList<String>() to listOf("recalled-old"),parseReferenceHistory(old))
        val merged=appendWrittenReferenceHistory(old,listOf("new","older","new"))
        assertEquals(listOf("new","older") to listOf("recalled-old"),parseReferenceHistory(merged))
        val again=appendWrittenReferenceHistory(merged,listOf("latest","new"))
        assertEquals(listOf("latest","new","older") to listOf("recalled-old"),parseReferenceHistory(again))
    }

    @Test fun categorizedRetentionReturnsNewestUnretiredWritesAndRecallsFirst(){
        val rows=mapOf(
            1L to """{"format":1,"memoryIds":["r1"],"writtenIds":["w1"]}""",
            2L to """{"format":1,"memoryIds":["r2","r1"],"writtenIds":["w2"]}""",
            3L to """{"format":1,"memoryIds":["r3"],"writtenIds":["w3","w2"]}""",
        )
        val retained=categorizeRetained(setOf(1L,2L,3L)){rows[it]}
        assertEquals(listOf("w3","w2","w1"),retained.writtenIds)
        assertEquals(listOf("r3","r2","r1"),retained.recalledIds)
    }

    @Test fun fullRecallReservesOneSlotForNewestWrittenWithinFifteenAndFourThousandTokens(){
        val recalled=(1..15).map{PromptReference("recalled $it","记忆$it",memoryId="m$it",related=true,priority=0.5)}
        val (adjusted,slots)=planRetainedSlots(recalled,15,setOf("written-new"),emptySet())
        assertEquals(14,adjusted.size)
        assertEquals(1,slots)
        val refs=adjusted+PromptReference("written","最新写入",memoryId="written-new",related=true,priority=0.25)
        assertEquals(15,refs.size)
        assertEquals(15,AdaptiveContext.references("无关问题",refs,16000).size)
        val selected=AdaptiveContext.references("无关问题",refs,16000)
        assertTrue(selected.any{it.memoryId=="written-new"})
        assertTrue(selected.sumOf { ref -> AdaptiveContext.cost(ref) }<=AdaptiveContext.MAX_AUTO_REFERENCE_TOKENS)
        val custom=planRetainedSlots(recalled.take(3),3,setOf("written-new"),emptySet())
        assertEquals(2,custom.first.size);assertEquals(1,custom.second)
        val noWritten=planRetainedSlots(recalled.take(3),3,emptySet(),emptySet())
        assertEquals(3,noWritten.first.size);assertEquals(0,noWritten.second)
    }

    @Test fun backupRemapperMapsWrittenIdsAndReferenceKey(){
        val remap=BackupRemapper("old","new",mapOf("m1" to "n1","m2" to "n2"),mapOf(7L to 70L))
        assertEquals("memory-reference-v1:new:70",remap.preferenceKey("memory-reference-v1:old:7"))
        val mapped=remap.preferenceValue("""{"format":1,"memoryIds":["m1"],"writtenIds":["m2","m1"]}""")
        val json=JSONObject(mapped)
        assertEquals(listOf("n1"),(0 until json.getJSONArray("memoryIds").length()).map{json.getJSONArray("memoryIds").getString(it)})
        assertEquals(listOf("n2","n1"),(0 until json.getJSONArray("writtenIds").length()).map{json.getJSONArray("writtenIds").getString(it)})
        val generic=remap.json(JsonParser.parseString("""{"format":1,"memoryIds":["m1"],"writtenIds":["m2"]}""")).toString()
        assertTrue(generic.contains("n1")&&generic.contains("n2"))
    }

    @Test fun totalLimitCountsAssociatedSeatsWhenReservingOneWrittenSlot(){
        val associated=PromptReference("associated","关联记忆文本",memoryId="assoc",related=true,associated=true,priority=.08)
        val fourteen=(1..14).map{PromptReference("direct-$it","直接记忆$it",memoryId="d$it",related=true,priority=.5)}
        val (mixed,slots)=planRetainedSlots(fourteen+associated,15,setOf("w-new"),emptySet())
        assertEquals(14,mixed.size);assertEquals(1,slots)
        assertEquals(15,mixed.size+slots)
        val fifteen=(1..15).map{PromptReference("direct-$it","直接记忆$it",memoryId="d$it",related=true,priority=.5)}
        val (full,fullSlots)=planRetainedSlots(fifteen+associated,15,setOf("w-new"),emptySet())
        assertEquals(14,full.size);assertEquals(1,fullSlots)
        assertEquals(15,full.size+fullSlots)
        val (withoutWritten,zero)=planRetainedSlots(fifteen+associated,15,emptySet(),emptySet())
        assertEquals(0,zero)
        assertEquals(16,withoutWritten.size)
    }

    @Test fun newestRecentWrittenStaysInsideFifteenSlotWindowWithDirectAndAssociated(){
        val direct=(1..15).map{PromptReference("关键词记忆 $it","garden 事实 $it",memoryId="direct$it",related=true,priority=.8)}
        val associated=PromptReference("关联记忆","周六下午",memoryId="assoc1",related=true,associated=true,priority=.7)
        val written=PromptReference("近期原话引用的记忆 w1@1","garden 写入",memoryId="w1",related=true,priority=.25,recentWritten=true)
        val selected=AdaptiveContext.references("garden",direct+associated+written,16000)
        assertEquals(AdaptiveContext.MAX_AUTO_REFERENCES,selected.size)
        assertTrue(selected.any{it.memoryId=="w1"&&it.recentWritten})
        assertEquals(15,selected.map{it.memoryId}.toSet().size)
        assertTrue(selected.sumOf{AdaptiveContext.cost(it)}<=AdaptiveContext.MAX_AUTO_REFERENCE_TOKENS)
    }
}
