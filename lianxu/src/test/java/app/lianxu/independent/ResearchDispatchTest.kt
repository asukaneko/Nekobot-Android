package app.lianxu.independent

import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ResearchDispatchTest {
    private val search=ResearchTarget("search","网页搜索","搜索配置 A")
    private val read=ResearchTarget("read","读网页","正文配置")
    private val plugin=ResearchTarget("books.search_public","书目","插件配置")
    private val sent=mutableListOf<Pair<String,ResearchTarget>>()

    @Test fun onlyFreeTextToolsAcceptAHelpersSecondQuestion() {
        val bili = ExternalTool("bilibili","哔哩哔哩","","connected",emptyList())
        val mcp = ExternalTool("remote","外部工具","","connected",emptyList())
        val directive = "追查： 演示具体讲了什么？"
        val info = bili.target("bilibili_get_video_info","v1")
        val subtitles = bili.target("bilibili_get_video_subtitles","v1")
        val fixed = listOf(info, subtitles, bili.target("bilibili_get_popular","v1"),
            mcp.target("read_public_page","v1"), mcp.target("read_webpage","v1"))
        for (target in fixed) assertNull(target.id, target.followUpQuestion(directive))
        val searchable = listOf(search, bili.target("bilibili_search_videos","v1"), mcp.target("search_docs","v1"))
        for (target in searchable) {
            assertEquals("演示具体讲了什么？",target.followUpQuestion(directive))
            assertNull(target.followUpQuestion("追查："+"长".repeat(481)))
        }
        assertTrue(info.label.contains("不检查字幕"))
        assertTrue(subtitles.label.contains("要求确认有无字幕时选此项"))
        assertTrue(subtitles.label.contains("question 只填 BV 号或视频链接"))
    }

    private fun call(question:String,source:ResearchTarget?=null):ChatToolCall {
        val args=JSONObject().put("question",question)
        if(source!=null)args.put("source",source.id)
        return ChatToolCall("call-"+question.hashCode(),ResearchRuntime.TOOL,args.toString())
    }
    private suspend fun dispatch(calls:List<ChatToolCall>,offered:List<ResearchTarget>,current:List<ResearchTarget> = offered) =
        dispatchResearch(calls,offered,{ current }) { query,target -> sent.add(query to target) }

    @Test fun parallelSearchKeywordsSubmitOnceAndExactRepeatsDoNotDuplicateTerms()=runBlocking {
        val first=call("  IANA example domains  ",search)
        val second=call("RFC 2606 and RFC 6761",search)
        assertTrue(dispatch(listOf(first,second,first.copy(id="repeat")),listOf(search,read)))
        assertEquals(listOf("IANA example domains RFC 2606 and RFC 6761" to search),sent)
    }

    @Test fun implicitSingleSourceAndRepeatedIdenticalReadsOrPluginQueriesRemainUsable()=runBlocking {
        val url="https://example.org/one"
        assertTrue(dispatch(listOf(call(url)),listOf(read)))
        assertTrue(dispatch(listOf(call(url,read),call(url)),listOf(read)))
        assertTrue(dispatch(listOf(call("书目",plugin),call("书目",plugin)),listOf(plugin,search)))
        assertEquals(listOf(url to read,url to read,"书目" to plugin),sent)
    }

    @Test fun ambiguousMixedOrStaleBatchesDispatchNothing()=runBlocking {
        val offered=listOf(search,read,plugin)
        val term=call("乙",search)
        for(calls in listOf(
            listOf(call("未选")),
            listOf(term,call("甲",plugin)),
            listOf(call("https://example.org/a",read),call("https://example.org/b",read)),
            listOf(call("甲",plugin),call("乙",plugin)),
            listOf(term,term.copy(name="agent_memory_update")),
            listOf(term,term.copy(arguments="{")),
            listOf(term,term.copy(arguments="""{"source":"search","question":42}""")),
            listOf(term,call("  ",search)),
            listOf(term,call("甲",ResearchTarget("other","未提供","1"))),
            List(9){ term }
        )) assertFalse(dispatch(calls,offered))
        assertFalse(dispatch(listOf(term),offered,listOf(read,plugin)))
        assertFalse(dispatch(listOf(term),offered,listOf(search.copy(revision="搜索配置 B"))))
        assertTrue(sent.isEmpty())
    }

    @Test fun combinedQueryPreservesEveryTermOrRejectsTheEntireBatchAtTheLengthLimit()=runBlocking {
        val left="甲".repeat(239)
        val right="乙".repeat(240)
        assertTrue(dispatch(listOf(call(left),call(right)),listOf(search)))
        assertFalse(dispatch(listOf(call(left+"甲"),call(right)),listOf(search)))
        assertFalse(dispatch(listOf(call("长".repeat(481))),listOf(search)))
        assertEquals(listOf((left+" "+right) to search),sent)
    }
}
