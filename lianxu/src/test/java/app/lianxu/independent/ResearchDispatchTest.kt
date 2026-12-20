package app.lianxu.independent

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/**
 * 同轮查资料的每次调用各自校验、各自执行：模型可以在同一批里问几件事，
 * 也可以把同一篇再读一遍，程序不再合并成一次、也不再按批拒掉。
 */
class ResearchDispatchTest {
    private val search=ResearchTarget("search","网页搜索","搜索配置 A")
    private val read=ResearchTarget("read","读网页","正文配置")
    private val plugin=ResearchTarget("books.search_public","书目","插件配置")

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

    private fun call(question:String,source:ResearchTarget?=null,id:String="call"):ChatToolCall {
        val args=JSONObject().put("question",question)
        if(source!=null)args.put("source",source.id)
        return ChatToolCall(id+"-"+question.hashCode(),ResearchRuntime.TOOL,args.toString())
    }
    private fun accept(call:ChatToolCall,offered:List<ResearchTarget>,current:List<ResearchTarget> = offered)=
        ResearchRuntime.invocation(call.arguments,offered,current)

    @Test fun everyParallelSearchKeepsItsOwnQuestionInsteadOfBeingMerged() {
        val offered=listOf(search,read)
        val first=accept(call("  IANA example domains  ",search,"a"),offered)
        val second=accept(call("RFC 2606 and RFC 6761",search,"b"),offered)
        val repeat=accept(call("  IANA example domains  ",search,"c"),offered)
        assertEquals("IANA example domains",first?.question)
        assertEquals(search,first?.target)
        assertEquals("RFC 2606 and RFC 6761",second?.question)
        // 同一句再问一次也照旧执行：这是角色自己的选择，不替它去重。
        assertEquals(first,repeat)
        assertNull(first?.plan)
    }

    @Test fun implicitSingleSourceAndRepeatedReadsOrPluginQueriesAllStayUsable() {
        val url="https://example.org/one"
        assertEquals(read,accept(call(url),listOf(read))?.target)
        assertEquals(read,accept(call(url,read,"a"),listOf(read))?.target)
        assertEquals(plugin,accept(call("书目",plugin,"a"),listOf(plugin,search))?.target)
        assertEquals(plugin,accept(call("书目",plugin,"b"),listOf(plugin,search))?.target)
    }

    @Test fun unknownOrStaleSourcesAndMalformedArgumentsAreRejectedPerCall() {
        val offered=listOf(search,read,plugin)
        val term=call("乙",search)
        assertNull("两个来源里没写来源就不知道问谁",accept(call("未选"),offered))
        assertNull("来源不在这次提供范围里",accept(call("甲",ResearchTarget("other","未提供","1")),offered))
        assertNull("来源要写字符串",ChatToolCall("c",ResearchRuntime.TOOL,"""{"source":42,"question":"甲"}""")
            .let{ResearchRuntime.invocation(it.arguments,offered,offered)})
        assertNull("参数不是对象",ChatToolCall("c",ResearchRuntime.TOOL,"{").let{
            ResearchRuntime.invocation(it.arguments,offered,offered)})
        assertNull("问句必须是字符串",ChatToolCall("c",ResearchRuntime.TOOL,"""{"source":"search","question":42}""")
            .let{ResearchRuntime.invocation(it.arguments,offered,offered)})
        assertNull("空问句",accept(term.copy(arguments="""{"source":"search","question":"  "}"""),offered))
        assertNull("超过上限",accept(call("长".repeat(481),search),offered))
        assertNull("送出去以后来源没了",accept(term,offered,listOf(read,plugin)))
        assertNull("配置换了就不能再问",accept(term,offered,listOf(search.copy(revision="搜索配置 B"))))
        assertNull("读法参数越界整条作废",accept(ChatToolCall("c",ResearchRuntime.TOOL,
            """{"source":"search","question":"书店","mode":"page","page":999}"""),offered))
        assertNull("不认识的参数",accept(ChatToolCall("c",ResearchRuntime.TOOL,
            """{"source":"search","question":"书店","browse":"1"}"""),offered))
        // 同一批里别的调用作废，也不影响这一条自己成立。
        assertEquals("乙",accept(term,offered)?.question)
    }

    @Test fun longSingleQueryIsRejectedAtTheLimitWithoutTouchingOthers() {
        val offered=listOf(search)
        val left="甲".repeat(239)
        val right="乙".repeat(240)
        assertEquals(left,accept(call(left),offered)?.question)
        assertEquals(right,accept(call(right),offered)?.question)
        // 每条各管各的：把两条并起来超过上限也不再牵连另一条。
        assertEquals(left+"甲",accept(call(left+"甲"),offered)?.question)
        assertNull(accept(call("长".repeat(481)),offered))
    }

    @Test fun readingModeParametersTravelWithTheirOwnCall() {
        val offered=listOf(search,read)
        fun args(vararg pairs:Pair<String,String>)=ChatToolCall("c",ResearchRuntime.TOOL,
            JSONObject().apply{pairs.forEach{put(it.first,it.second)}}.toString())

        val page=accept(args("source" to "search","question" to "书店","mode" to "page","material" to "M1","page" to "2"),offered)
        assertEquals(ResearchReadMode.PAGE,page?.plan?.mode)
        assertEquals(1,page?.plan?.page)
        val locate=accept(args("source" to "search","question" to "书店","mode" to "locate","keywords" to "拍照 三脚架"),offered)
        assertEquals(listOf("拍照","三脚架"),locate?.plan?.keywords)
        assertNull("没指定读法就按自动读法",accept(args("source" to "search","question" to "书店"),offered)?.plan)

        assertNull("翻页没页码",accept(args("source" to "search","question" to "书店","mode" to "page"),offered))
        assertNull("材料编号非法",accept(args("source" to "search","question" to "书店","mode" to "page","page" to "2","material" to "X9"),offered))
        // 同一批里两种读法各自成立：它们本来就是两次不同的调用。
        val one=accept(args("source" to "search","question" to "甲","mode" to "page","page" to "1"),offered)
        val two=accept(args("source" to "search","question" to "乙","mode" to "locate","keywords" to "丙"),offered)
        assertEquals(ResearchReadMode.PAGE,one?.plan?.mode)
        assertEquals(ResearchReadMode.LOCATE,two?.plan?.mode)
    }

    /** 角色要求真实新查时，这个布尔沿同一条校验过的读法一起交给运行时。 */
    @Test fun freshFlagTravelsWithTheValidatedPlan() {
        val offered=listOf(search)
        val fresh=accept(ChatToolCall("c",ResearchRuntime.TOOL,"""{"source":"search","question":"海边退潮时间表","fresh":true}"""),offered)
        assertTrue(fresh?.plan?.fresh==true)
        assertNull("没填 fresh 就是自动",accept(ChatToolCall("c",ResearchRuntime.TOOL,
            """{"source":"search","question":"海边退潮时间表"}"""),offered)?.plan)
        // 类型不对就整条作废，不会被悄悄当成新查。
        assertNull(accept(ChatToolCall("c",ResearchRuntime.TOOL,
            """{"source":"search","question":"海边退潮时间表","fresh":"true"}"""),offered))
        assertNull(accept(ChatToolCall("c",ResearchRuntime.TOOL,
            """{"source":"search","question":"海边退潮时间表","fresh":"yes"}"""),offered))
    }
}
