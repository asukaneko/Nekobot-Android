package app.lianxu.independent

import org.junit.Assert.*
import org.junit.Test

class ChatBubbleSpeechTest {
    @Test fun shortTextPreservesWhitespace() {
        assertEquals(listOf(" 你好！ "),splitSpeechChunks(" 你好！ "))
        assertTrue(splitSpeechChunks("\n ").isEmpty())
    }
    @Test fun naturalBreaksPreferSentencesThenCommas() {
        assertEquals(listOf("甲乙。","丁，戊己"), splitSpeechChunks("甲乙。丁，戊己",5))
        assertEquals(listOf("甲\n","乙丙丁"), splitSpeechChunks("甲\n乙丙丁",4))
        assertEquals(listOf("甲，","乙丙丁"), splitSpeechChunks("甲，乙丙丁",4))
    }
    @Test fun longTextSplitsAtCodePointBoundaries() {
        for (text in listOf("字".repeat(832),"🌷字".repeat(583))) {
            val chunks=splitSpeechChunks(text)
            assertEquals(text,chunks.joinToString(""))
            assertTrue(chunks.all { it.codePointCount(0,it.length) in 1..300 && !it.last().isHighSurrogate() && !it.first().isLowSurrogate() })
        }
    }
    @Test fun manualEligibilityFollowsServiceAndCatalog() {
        fun status(reason:VoiceReason, voices:Boolean) = VoiceEligibility(reason=reason).manualStatus { voices }
        assertEquals(ManualSpeechStatus.NeedVoiceService,status(VoiceReason.MISSING_CREDENTIAL,true))
        assertEquals(ManualSpeechStatus.NeedVoiceService,status(VoiceReason.SERVICE_NOT_READY,true))
        assertEquals(ManualSpeechStatus.NeedVoiceService,status(VoiceReason.NO_VOICE,false))
        for(reason in listOf(VoiceReason.NO_VOICE, VoiceReason.ROLE_VOICE_BLOCKED))
            assertEquals(ManualSpeechStatus.NeedRoleVoice,status(reason,true))
        val target=VoiceTarget("account","voice",2,3,VoiceVendor.BREEZEBLUE)
        fun selection(selected:String?,blocked:String?,voices:List<SavedVoice>) =
            roleVoiceEligibility(selected,blocked,voices) { target.copy(voice=it) }.manualStatus { voices.isNotEmpty() }
        val catalog=listOf(SavedVoice("voice","音色"))
        assertEquals(ManualSpeechStatus.NeedVoiceService,selection("voice",null,emptyList()))
        assertEquals(ManualSpeechStatus.NeedRoleVoice,selection(null,null,catalog))
        assertEquals(ManualSpeechStatus.NeedRoleVoice,selection("voice","voice",catalog))
        assertEquals(ManualSpeechStatus.NeedRoleVoice,selection("deleted",null,catalog))
        assertEquals(ManualSpeechStatus.Ready(target),selection("voice",null,catalog))
    }
}
