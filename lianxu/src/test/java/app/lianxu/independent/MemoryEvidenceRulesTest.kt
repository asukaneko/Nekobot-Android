package app.lianxu.independent

import org.junit.Assert.*
import org.junit.Test

class MemoryEvidenceRulesTest {
    @org.junit.Test fun quotedDatesRespectAdjacentDigitsAndCanMatchLaterOccurrences(){
        org.junit.Assert.assertFalse(containsDateExpression("11月2日做检查","1月2日"))
        org.junit.Assert.assertFalse(containsDateExpression("1月20日","1月2"))
        org.junit.Assert.assertTrue(containsDateExpression("11月2日改到1月2日","1月2日"))
        org.junit.Assert.assertTrue(containsDateExpression("明天去做检查","明天"))
    }
    private fun proof(turn:Long=1,side:String="user",quote:String="coffee",snapshot:String="coffee and tea")=MemoryEvidence(SourceRef("a",turn,1),side,quote,snapshot,100,"UTC")
    private fun fact(text:String="No coffee",e:List<MemoryEvidence> = listOf(proof()))=StoredMemory("one","a",MemoryCategory.PREFERENCE_BOUNDARY,text,evidence=e,about=MemoryAbout.USER)
    @Test fun retryDedupUsesSourceMessageVersionAndContentHash(){
        val old=fact();val retried=old.copy(id="retry-id",version=1)
        assertEquals(MemoryEvidenceRules.dedupKeys(old),MemoryEvidenceRules.dedupKeys(retried))
        assertTrue(MemoryEvidenceRules.sameSourceContent(old,retried,retried.evidence))
        // Same text from an edited source version or with different content is not a duplicate.
        val edited=listOf(MemoryEvidence(SourceRef("a",1,2),"user","coffee","coffee and tea",100,"UTC"))
        assertFalse(MemoryEvidenceRules.sameSourceContent(old,retried.copy(evidence=edited),edited))
        assertFalse(MemoryEvidenceRules.sameSourceContent(old,fact("No tea"),listOf(proof())))
        assertNotEquals(MemoryEvidenceRules.contentHash(old),MemoryEvidenceRules.contentHash(fact("No tea")))
        assertEquals(MemoryEvidenceRules.contentHash(old),MemoryEvidenceRules.contentHash(fact("  No   coffee ")))
    }
    @Test fun sameSourceAndFactCannotBeStrengthenedByAnotherIdCoreOrTopic(){
        val old=fact();val repeated=old.copy(id="another",version=2,core=true,tags=listOf("new topic"))
        assertTrue(MemoryEvidenceRules.repeated(old,repeated,listOf(proof(quote="tea"))))
        assertFalse(old.core);assertEquals(1,old.version)
    }
    @Test fun twoFactsInOneMessageRemainDifferent(){assertFalse(MemoryEvidenceRules.sameFact(fact("No coffee"),fact("Likes tea")))}
    @Test fun differentWordingsAndNegationAreNotGuessedEquivalent(){
        assertFalse(MemoryEvidenceRules.sameFact(fact("Likes coffee"),fact("Dislikes coffee")))
        assertFalse(MemoryEvidenceRules.sameFact(fact("No coffee"),fact("Stopped drinking coffee")))
        assertTrue(MemoryEvidenceRules.sameFact(fact(" No  coffee\n"),fact()))
    }
    @Test fun differentSubjectsRolesAndDatesDoNotCollapse(){
        val a=fact();for(b in listOf(a.copy(friendId="b"),a.copy(about=MemoryAbout.CHARACTER),a.copy(category=MemoryCategory.STATE_FACT),a.copy(eventDate="2026-10-27"),a.copy(dueDate="2026-10-28")))assertFalse(MemoryEvidenceRules.sameFact(a,b))
    }
    @Test fun lifecycleChangeIsNotMistakenForAReplay(){assertFalse(MemoryEvidenceRules.repeated(fact(),fact().copy(life=MemoryLife.COMPLETED),listOf(proof())))}
    @Test fun repeatedQuotedSpansAreOneSourceAndKeepTheWholeOriginal(){
        val merged=MemoryEvidenceRules.merge(listOf(proof()),listOf(proof(quote="tea"),proof()))
        assertEquals(1,merged.size);assertEquals("coffee and tea",merged.single().quote)
        assertEquals(merged,MemoryEvidenceRules.merge(merged,listOf(proof())))
    }
    @Test fun independentSourcesCanSupportTheSameFact(){
        val old=fact();assertFalse(MemoryEvidenceRules.repeated(old,old,listOf(proof(2))))
        assertEquals(2,MemoryEvidenceRules.merge(old.evidence,listOf(proof(2))).size)
    }
    @Test fun messageSidesAndSourceRevisionsAreDistinct(){
        assertEquals(3,MemoryEvidenceRules.merge(listOf(proof()),listOf(proof(side="assistant"),proof().copy(source=SourceRef("a",1,2)))).size)
    }
    @Test fun noSourceNeverCountsAsAnAutomaticReplay(){assertFalse(MemoryEvidenceRules.repeated(fact(e=emptyList()),fact(),emptyList()))}
    @Test fun conflictingSnapshotsFailInsteadOfInventingEvidence(){
        val result=runCatching{MemoryEvidenceRules.merge(listOf(proof()),listOf(proof(snapshot="changed")))}
        assertEquals("SOURCE_CHANGED",(result.exceptionOrNull() as ProcessingRejected).code)
    }
    @Test fun contextAcceptsOwnWritesButNotLateExternalChanges(){
        assertTrue(MemoryEvidenceRules.contextCurrent(1,null,1));assertTrue(MemoryEvidenceRules.contextCurrent(1,2,2))
        assertTrue(MemoryEvidenceRules.contextCurrent(3,2,3));assertFalse(MemoryEvidenceRules.contextCurrent(1,2,3))
        assertFalse(MemoryEvidenceRules.contextCurrent(1,null,null));assertFalse(MemoryEvidenceRules.contextCurrent(3,2,2))
    }
    @Test fun validationOnlyResultsCannotShiftModelMemoryNumbers(){
        val selected=mapOf("middle-shown" to 1,"z-shown" to 2)
        val work=MemoryWork("batch","a",emptyList(),1,"character","config",selected,resultVersions=mapOf("a-hidden" to 7))
        val sent=MemoryNumberedReferences(emptyList(),selected.keys);val decoded=MemoryNumberedReferences(emptyList(),work.existingVersions.keys)
        assertEquals("M1",decoded.memoryRef("middle-shown"));assertEquals("M2",decoded.memoryRef("z-shown"))
        selected.keys.forEach{assertEquals(sent.memoryRef(it),decoded.memoryRef(it))};assertFalse("a-hidden" in work.existingVersions)
    }
    @Test fun datesUseBoundariesAtTheQuotedOccurrenceInTheOriginal(){
        assertFalse(containsDateExpression("1月2日做检查","1月2日","1月2日放假，11月2日做检查"))
        assertFalse(containsDateExpression("计划1月2","1月2","计划1月20日"))
        assertTrue(containsDateExpression("1月2日做检查","1月2日","11月2日做检查，改成1月2日做检查"))
    }
    @Test fun inlineTimeOfDayPhrasesUseSharedSourcePositionBoundaries(){
        val source="明天白天把书还你"
        for(expression in listOf("明天","明天白天","明天白天把书还你"))
            assertTrue(expression,containsDateExpression(source,expression,source))
        assertFalse(containsDateExpression("大前天白天去医院","前天白天"))
        assertFalse(containsDateExpression("前天白天","前天白天","大前天白天去医院"))
        assertFalse(containsDateExpression("11月2日白天做检查","1月2日白天"))
        assertFalse(containsDateExpression("1月2日白天","1月2日白天","11月2日白天做检查"))
        assertFalse(containsDateExpression("2025年1月2日白天","1月2日白天"))
        assertFalse(containsDateExpression("1月2日白天","1月2日白天","2025年1月2日白天"))
    }
}
