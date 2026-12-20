package app.lianxu.independent

import org.junit.Assert.*
import org.junit.Test

class StickerCandidatesTest {
    private fun entry(i:Int,label:String)=StickerEntry("e$i","h$i",StickerInfo("image/png",10,10,1),label,"manual",1)
    @Test fun allEligibleEntriesKeepLibraryOrderWithoutALimit() {
        val items=(1..512).map { entry(it,"编号$it") }+listOf(entry(513,"抱着"),entry(514,"贴"),entry(515,"  "))
        val offer=requireNotNull(StickerCandidates.select(items){it.id!="e1"})
        assertEquals((1..513).map{"S$it"},offer.entries.keys.toList())
        assertEquals(items.drop(1).dropLast(1),offer.entries.values.toList())
        assertEquals("抱着",offer.entries.getValue("S512").label)
        assertEquals("贴",offer.entries.getValue("S513").label)
    }

    @Test fun noLabelledOriginalMeansNoOffer() {
        assertNull(StickerCandidates.select(emptyList()))
        assertNull(StickerCandidates.select(listOf(entry(1," "),entry(2,"贴"))){it.id!="e2"})
    }
}
