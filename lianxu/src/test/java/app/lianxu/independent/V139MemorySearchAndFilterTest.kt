package app.lianxu.independent

import java.time.Instant
import org.junit.Assert.*
import org.junit.Test

class V139MemorySearchAndFilterTest {
    private fun memory(
        id:String,text:String,core:Boolean=false,manual:Boolean=false,valid:Boolean=true,
        category:MemoryCategory=MemoryCategory.STATE_FACT,tags:List<String> = emptyList(),
        evidence:List<MemoryEvidence> = emptyList(),createdAt:Long=0L
    )=StoredMemory(id,"a",category,text,core=core,manual=manual,valid=valid,
        tags=tags,evidence=evidence,about=MemoryAbout.USER,createdAt=createdAt)

    private fun quote(s:String)=MemoryEvidence(SourceRef("a",1,1),"user",s,s,1000L,"UTC")

    @Test fun fourFiltersSplitAllCoreHersAndMine(){
        val evidence=quote("她记下的原话")
        val core=memory("core","核心习惯早起",core=true,manual=true,createdAt=10)
        val hers=memory("hers","从聊天记下的事",manual=false,evidence=listOf(evidence),createdAt=20)
        val legacyHers=memory("legacy","旧版非手写记忆",manual=false,createdAt=30)
        val mine=memory("mine","我亲手写的便签",manual=true,createdAt=40)
        val all=listOf(mine,hers,core,legacyHers)
        // 列表按 memoryDisplayTime() 严格倒序：hers 的展示时间来自原话 sourceAt=1000，优先于手写 createdAt。
        assertEquals(listOf("hers","mine","legacy","core"),filterMemories(all,0,"").map{it.id})
        assertEquals(listOf("core"),filterMemories(all,1,"").map{it.id})
        assertEquals(listOf("hers","legacy"),filterMemories(all,2,"").map{it.id})
        assertEquals(listOf("mine","core"),filterMemories(all,3,"").map{it.id})
        assertTrue(hers.memoryGroupHers());assertTrue(legacyHers.memoryGroupHers())
        assertFalse(mine.memoryGroupHers());assertFalse(core.memoryGroupHers())
    }

    @Test fun singleAndMultiTermSearchMatchesAllFieldsCaseInsensitivelyAndAndsTerms(){
        val ts=Instant.parse("2026-11-13T10:00:00Z").toEpochMilli()
        val textMatch=memory("text","喜欢 Coffee 的早晨",createdAt=5)
        val categoryMatch=memory("category","无关正文",manual=true,category=MemoryCategory.PREFERENCE_BOUNDARY,createdAt=4)
        val tagMatch=memory("tag","无关正文",manual=true,tags=listOf("晨间","咖啡"),createdAt=3)
        val quoteMatch=memory("quote","无关正文",manual=false,evidence=listOf(quote("原话里的蓝莓吐司")),createdAt=2)
        val dateMatch=memory("date","无关正文",manual=true,createdAt=ts)
        val all=listOf(textMatch,categoryMatch,tagMatch,quoteMatch,dateMatch)

        assertEquals(listOf("text"),filterMemories(all,0,"coffee").map{it.id})
        assertEquals(listOf("text"),filterMemories(all,0,"COFFEE 早晨").map{it.id})
        assertEquals(listOf("category"),filterMemories(all,0,"边界").map{it.id})
        assertEquals(listOf("tag"),filterMemories(all,0,"晨间 咖啡").map{it.id})
        assertEquals(listOf("quote"),filterMemories(all,0,"蓝莓 吐司").map{it.id})
        val date=memoryUiDate(ts)
        assertEquals(listOf("date"),filterMemories(all,0,date).map{it.id})
        assertTrue(filterMemories(all,0,"coffee 夜晚").isEmpty())
        assertTrue(filterMemories(all,0,"完全不存在").isEmpty())
        assertEquals(listOf("tag"),filterMemories(all,3,"咖啡").map{it.id})
        assertTrue(filterMemories(all,1,"咖啡").isEmpty())
        assertEquals(listOf("tag"),filterMemories(all,3,"晨间 咖啡").map{it.id})
    }

    @Test fun searchDatesCoverBothCreatedAtAndEvidenceSourceAt(){
        val sourceAt=Instant.parse("2026-10-05T03:04:00Z").toEpochMilli()
        val createdAt=Instant.parse("2026-11-13T10:00:00Z").toEpochMilli()
        val evidence=quote("很久以前的原话").copy(sourceAt=sourceAt)
        val memory=memory("dated","日期与卡片不一致",manual=false,evidence=listOf(evidence),createdAt=createdAt)
        val sourceDate=memoryUiDate(sourceAt)
        val createdDate=memoryUiDate(createdAt)
        assertNotEquals(sourceDate,createdDate)
        assertEquals(listOf("dated"),filterMemories(listOf(memory),0,sourceDate).map{it.id})
        assertEquals(listOf("dated"),filterMemories(listOf(memory),0,createdDate).map{it.id})
    }

    @Test fun emptyQueryKeepsFilteredListSortedByCreatedAtDescending(){
        val items=listOf(memory("old","旧",createdAt=1),memory("new","新",createdAt=3),memory("mid","中",createdAt=2))
        assertEquals(listOf("new","mid","old"),filterMemories(items,0,"   ").map{it.id})
        assertEquals(listOf("new","mid","old"),filterMemories(items,0,"").map{it.id})
    }

    @Test fun filterMemoriesOrdersStrictlyByDisplayTimeAndTieBreaksStably(){
        // 补记旧聊：createdAt 最新，但首条原话 sourceAt 最旧，必须按展示时间排在最后。
        val backfilled=memory("backfilled", "补记的旧聊天", manual=false,
            evidence=listOf(quote("很久以前的话").copy(sourceAt=100L)), createdAt=900L)
        val plainNew=memory("plain-new", "新近手写", manual=true, createdAt=700L)
        val tieA=memory("tie-a", "同展示时间A", manual=false,
            evidence=listOf(quote("A").copy(sourceAt=800L)), createdAt=300L)
        val tieB=memory("tie-b", "同展示时间B", manual=false,
            evidence=listOf(quote("B").copy(sourceAt=800L)), createdAt=300L)
        val chatLowCreated=memory("chat-low-created", "原话时间新但记录早", manual=false,
            evidence=listOf(quote("C").copy(sourceAt=800L)), createdAt=10L)
        val items=listOf(backfilled,plainNew,chatLowCreated,tieB,tieA)
        assertEquals(100L,backfilled.memoryDisplayTime())
        assertEquals(700L,plainNew.memoryDisplayTime())
        assertEquals(800L,tieA.memoryDisplayTime())
        // 800 组内 createdAt 倒序，同 createdAt 时按 id 升序稳定收尾；然后是 700，最后是补记旧聊 100。
        assertEquals(listOf("tie-a","tie-b","chat-low-created","plain-new","backfilled"),filterMemories(items,0,"").map{it.id})
        assertEquals(listOf("tie-a","tie-b","chat-low-created","plain-new","backfilled"),filterMemories(items,0,"   ").map{it.id})
    }

    @Test fun highlightRangesHandleEmptyTermsCaseInsensitivitySpecialCharactersAndMerging(){
        assertEquals(emptyList<IntRange>(),memoryHighlightRanges("abc",emptyList()))
        assertEquals(emptyList<IntRange>(),memoryHighlightRanges("abc",listOf("","  ")))
        assertEquals(emptyList<IntRange>(),memoryHighlightRanges("",listOf("a")))
        assertEquals(listOf(0..4),memoryHighlightRanges("Hello",listOf("hELLo")))
        assertEquals(listOf(0..2,8..10),memoryHighlightRanges("Cat dog cat",listOf("cat")))
        assertEquals(listOf(0..3),memoryHighlightRanges("aaaa",listOf("aa")))
        assertEquals(listOf(0..3),memoryHighlightRanges("abcdef",listOf("abc","bcd")))
        val special="x .*+?() y"
        assertEquals(listOf(2..7),memoryHighlightRanges(special,listOf(".*+?()")))
        assertEquals(emptyList<IntRange>(),memoryHighlightRanges("plain text",listOf(".*+?()")))
        assertEquals(listOf(3..4,6..7),memoryHighlightRanges("ab CD cd",listOf("cd")))
        assertTrue(memoryHighlightRanges("plain",listOf("(unclosed","[bad","\\")).isEmpty())
    }
}
