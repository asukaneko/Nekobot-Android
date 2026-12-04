package app.lianxu.independent

import org.junit.Assert.*
import org.junit.Test

class ReplyTextPreviewTest {
    @Test fun ordinaryBracesAndEnvelopesAgreeAtEverySplit() {
        for ((raw, expected) in listOf("{抱抱}" to "{抱抱}", "  {1, 2}" to "  {1, 2}", "{  抱抱}" to "{  抱抱}",
            """ {"nested":{"reply":"hidden"},"reply":"ok"}""" to "ok", """{"bad":""" to "", "{}" to "")) {
            for (split in 0..raw.length) {
                val decoder = ChatDisplayDecoder()
                assertEquals(expected, decoder.append(raw.take(split)) + decoder.append(raw.drop(split)))
            }
        }
        val decoder = ChatDisplayDecoder()
        assertEquals("", decoder.append("{"))
        assertEquals("", decoder.append("  "))
        assertEquals("{  抱抱}", decoder.append("抱抱}"))
    }

    @Test fun onlyTheTopLevelReplyBecomesVisible(){
        val parser=ReplyTextPreview()
        assertEquals("",parser.append("{\"appraisal\":{\"reply\":\"内部字段\"},\"reason\":\"不是 \\\"reply\\\"\",\"reply\":\""))
        assertEquals("你好",parser.append("你好"))
        assertEquals("。",parser.append("。\",\"learning\":null}"))
    }
    @Test fun splitEscapesAndSurrogatePairsKeepTheirText(){
        val parser=ReplyTextPreview()
        assertEquals("",parser.append("{\"reply\":\"\\u4f"))
        assertEquals("你\n",parser.append("60\\n\\uD83D"))
        assertEquals("😀\"好\"",parser.append("\\uDE00\\\"好\\\"\"}"))
    }
    @Test fun arbitraryChunkBoundariesDoNotRepeatOrLeakMetadata(){
        val parser=ReplyTextPreview()
        val raw="{\"choices\":[{\"action\":\"listen\"}],\"reply\":\"  慢慢说\\n我在听。  \",\"selected\":\"listen\"}"
        val visible=raw.map{parser.append(it.toString())}.joinToString("")
        assertEquals("  慢慢说\n我在听。  ",visible)
    }
}
