package app.lianxu.independent

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import org.junit.Assert.*
import org.junit.Test

class V204TextFieldAndSemanticOrderTest {
    @Test fun emojiInsertsAtCursorOrReplacesSelectionAndClosesComposition(){
        val inserted=insertChatEmoji(TextFieldValue("你好",selection=TextRange(1)),"😊")
        assertEquals("你😊好",inserted.text)
        assertEquals(TextRange(3),inserted.selection)
        assertNull(inserted.composition)
        val replaced=insertChatEmoji(TextFieldValue("你好",selection=TextRange(0,2)),"❤️‍🔥")
        assertEquals("❤️‍🔥",replaced.text)
        assertEquals(TextRange("❤️‍🔥".length),replaced.selection)
        val composing=TextFieldValue("ni",selection=TextRange(2),composition=TextRange(0,2))
        val afterInsert=insertChatEmoji(composing,"🫶🏻")
        assertEquals("ni🫶🏻",afterInsert.text)
        assertNull(afterInsert.composition)
        assertEquals(TextRange(2+"🫶🏻".length),afterInsert.selection)
        val closed=backspaceChatCluster(TextFieldValue("你",selection=TextRange(1),composition=TextRange(0,1)))
        assertEquals("",closed.text);assertNull(closed.composition);assertEquals(TextRange(0),closed.selection)
    }
    @Test fun wholeEmojiIsRejectedAtMaxCharsWithoutSplittingSurrogates(){
        val full="a".repeat(ChatComposerRules.MAX_CHARS-1)
        val before=TextFieldValue(full,selection=TextRange(full.length))
        val rejected=insertChatEmoji(before,"😊")
        assertEquals(full,rejected.text);assertEquals(ChatComposerRules.MAX_CHARS-1,rejected.text.length)
        val fits="a".repeat(ChatComposerRules.MAX_CHARS-2)
        val accepted=insertChatEmoji(TextFieldValue(fits,selection=TextRange(fits.length)),"😊")
        assertEquals(ChatComposerRules.MAX_CHARS,accepted.text.length)
        assertTrue(accepted.text.endsWith("😊"))
    }
    @Test fun backspaceDeletesWholeComplexGraphemeClusters(){
        for(cluster in listOf("❤️‍🔥","🫶🏻","👨‍👩‍👧","😊","👍🏽")){
            val field=TextFieldValue("好"+cluster,selection=TextRange(1+cluster.length))
            val after=backspaceChatCluster(field)
            assertEquals("cluster $cluster must be removed whole",field.text, "好"+cluster)
            assertEquals("好",after.text)
            assertEquals(TextRange(1),after.selection)
            val multi=TextFieldValue(cluster+cluster,selection=TextRange(cluster.length*2))
            assertEquals(cluster,backspaceChatCluster(multi).text)
        }
        val empty=backspaceChatCluster(TextFieldValue("",selection=TextRange(0)))
        assertEquals("",empty.text)
    }
    @Test fun normalizePreservesCursorAndClampsSelections(){
        val normalized=normalizeChatField(TextFieldValue("abc",selection=TextRange(2,9),composition=TextRange(1,7)))
        assertEquals("abc",normalized.text)
        assertEquals(TextRange(2,3),normalized.selection)
        assertEquals(TextRange(1,3),normalized.composition)
        val over=normalizeChatField(TextFieldValue("x".repeat(ChatComposerRules.MAX_CHARS+5),selection=TextRange(5000)))
        assertEquals(ChatComposerRules.MAX_CHARS,over.text.length)
        assertEquals(TextRange(ChatComposerRules.MAX_CHARS),over.selection)
    }
    @Test fun semanticSearchFiltersTabBeforeSortingThresholdAndTopThirty(){
        val memories=(0 until 40).map{i->StoredMemory("m${i.toString().padStart(2,'0')}","a",MemoryCategory.STATE_FACT,"t$i",core=i in setOf(2,12,32),manual=true,about=MemoryAbout.USER,createdAt=i.toLong())}
        val scores=memories.associate{m->"${m.id}@${m.version}" to (1.0-m.id.substring(1).toDouble()/100.0)}
        val top=semanticSearchResults(memories,0,scores,minScore=0.35,limit=30)
        assertEquals(30,top.size)
        assertEquals("m00",top.first().first.id)
        assertTrue(top.zipWithNext().all{(a,b)->a.second>=b.second})
        assertTrue(semanticSearchResults(memories,0,mapOf("m00@1" to 0.9,"m01@1" to 0.34),minScore=0.35,limit=30).map{it.first.id}==listOf("m00"))
        val core=semanticSearchResults(memories,1,scores,minScore=0.35,limit=30)
        assertEquals(listOf("m02","m12","m32"),core.map{it.first.id})
        assertTrue(semanticSearchResults(memories,0,mapOf("m00@1" to 0.2),minScore=0.35,limit=30).isEmpty())
        assertEquals(listOf("m39","m38"),semanticSearchResults(memories,0,mapOf("m39@1" to 0.8,"m38@1" to 0.7,"m00@2" to 0.9),minScore=0.35,limit=30).map{it.first.id})
    }
    @Test fun semanticSearchSameScoreUsesDisplayTimeThenId(){
        val evA=MemoryEvidence(SourceRef("a",1,1),"user","q-a","q-a",100L,"UTC")
        val evB=MemoryEvidence(SourceRef("a",1,2),"user","q-b","q-b",300L,"UTC")
        val backfilledNew=StoredMemory("new-created-old-source","a",MemoryCategory.STATE_FACT,"backfilled",manual=false,evidence=listOf(evA),about=MemoryAbout.USER,createdAt=900L)
        val recentSource=StoredMemory("recent-source","a",MemoryCategory.STATE_FACT,"recent",manual=false,evidence=listOf(evB),about=MemoryAbout.USER,createdAt=10L)
        val tie=StoredMemory("tie-id","a",MemoryCategory.STATE_FACT,"tie",manual=false,evidence=listOf(evB.copy(sourceAt=200L)),about=MemoryAbout.USER,createdAt=20L)
        val scores=mapOf("${backfilledNew.id}@1" to 0.8,"${recentSource.id}@1" to 0.8,"${tie.id}@1" to 0.8)
        assertEquals(listOf("recent-source","tie-id","new-created-old-source"),
            semanticSearchResults(listOf(backfilledNew,recentSource,tie),0,scores,minScore=0.35,limit=30).map{it.first.id})
    }
}
