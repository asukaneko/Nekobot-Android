package app.lianxu.independent

import org.junit.Assert.*
import org.junit.Test

class StickerCandidatesTest {
    private fun entry(i:Int,label:String)=StickerEntry("e$i","h$i",StickerInfo("image/png",10,10,1),label,"manual",1)
    @Test fun ranksMatchesAcrossFiveHundredWithoutOfferingTheLibrary() {
        val items=(1..512).map { entry(it,"画面编号$it") } + entry(513,"拥抱、安慰") + entry(514,"  ")
        val start=System.nanoTime()
        repeat(10) {
            val offer=StickerCandidates.select(items,"来个拥抱吧","",emptyList(),emptyList())!!
            assertEquals("h513",offer.entries.values.first().hash)
            assertEquals(3,offer.entries.size)
        }
        println("512+2 张，10 次本机筛选耗时 ${(System.nanoTime()-start)/1_000_000} ms")
        val broad=StickerCandidates.select(items,"画面编号","",emptyList(),emptyList())!!
        assertEquals(8,broad.entries.size)
    }
    @Test fun recentStickerDoesNotBlockTheToolAndFallbackSkipsInvalidFiles() {
        val library=listOf(entry(1,"抱抱"),entry(2,"安慰"),entry(3,"晚安"),entry(4,"笑脸"))
        for(text in listOf("抱抱","散步","发个表情","别发表情")) {
            val offer=StickerCandidates.select(library,text,"",emptyList(),listOf("h2")){it.id!="e1"}!!
            assertEquals(2,offer.entries.size)
            assertFalse(offer.entries.values.any{it.id=="e1"})
        }
    }
}
