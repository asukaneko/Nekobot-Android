package app.lianxu.independent

import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** Top-slot host behavior on device: shared clearance, research priority, inline companion steps and role isolation. */
class Batch2TopSlotUiTest {
    @get:Rule(order=0) val mock=MockChatFixture()
    @get:Rule(order=1) val ui=createAndroidComposeRule<LianxuActivity>()
    private lateinit var vm:AppState
    private val role="seed-lin"
    private val now=1_800_000_000_000L

    @Before fun ready(){
        ui.activityRule.scenario.onActivity{vm=ViewModelProvider(it)[AppState::class.java]}
        ui.waitUntil(30000){vm.ready}
    }

    private fun clearTool(id:String,title:String,state:String="success",tool:String="agent_memory_update",refs:List<RecallContentRef>?=null,memoryId:String?=if(tool=="agent_memory_update")"m-$id" else null)=
        ChatToolActivity(id,1,title,state,tool=tool,memoryId=memoryId,recallRefs=refs)

    @Test fun topSlotClearanceFollowsCollapsedHeightNotExpandedCardAndResetsAfterExit(){
        val toolsState=mutableStateOf(listOf(
            clearTool("w1","记下新约定","staged"),
            clearTool("r1","翻找聊天记录","running","agent_history_search")
        ))
        val keyState=mutableStateOf<String?>("turn-1:1")
        val clearance=mutableStateOf(0.dp)
        val history=mutableListOf<Dp>()
        ui.activityRule.scenario.onActivity{activity->
            activity.setContent{
                LianxuTheme(false){
                    Box(Modifier.fillMaxSize().background(ChatBackground)){
                        ResearchOverlayHost(null,role,emptyList(),vm,Modifier.align(Alignment.TopCenter).padding(top=12.dp),
                            toolActivities=toolsState.value,toolKey=keyState.value,toolTurnId="turn-1",
                            onClearance={clearance.value=it;history+=it})
                    }
                }
            }
        }
        ui.waitUntil(5000){ui.onAllNodesWithTag("top-slot-capsule").fetchSemanticsNodes().isNotEmpty()}
        ui.waitUntil(5000){clearance.value>0.dp}
        val collapsed=clearance.value
        ui.onNodeWithText("正在翻找回忆…").assertIsDisplayed()
        ui.onNodeWithTag("top-slot-capsule").performClick()
        ui.waitUntil(5000){ui.onAllNodesWithTag("top-slot-card").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("top-slot-step-w1").assertExists()
        ui.onNodeWithTag("top-slot-step-r1").assertExists()
        ui.onNodeWithText("待提交").assertExists();ui.onNodeWithText("进行中").assertExists()
        ui.onNodeWithTag("top-slot-title").assertTextEquals("正在翻找回忆…")
        assertEquals("展开卡片不应改变裁切占位",collapsed,clearance.value)
        ui.onNodeWithTag("top-slot-collapse").performClick()
        ui.waitUntil(5000){ui.onAllNodesWithTag("top-slot-capsule").fetchSemanticsNodes().isNotEmpty()}
        assertEquals(collapsed,clearance.value)

        // During the exit fade the old clearance remains; after disposal it returns to zero.
        ui.mainClock.autoAdvance=false
        try{
            ui.runOnIdle{keyState.value=null;toolsState.value=emptyList()}
            ui.mainClock.advanceTimeBy(100)
            ui.mainClock.advanceTimeByFrame()
            assertTrue("淡出期间仍应保留占位",clearance.value>0.dp)
            ui.mainClock.advanceTimeBy(400)
            ui.mainClock.advanceTimeByFrame()
            ui.waitUntil(5000){clearance.value==0.dp}
            assertTrue("退场后顶部占位归零",ui.onAllNodesWithTag("top-slot-capsule").fetchSemanticsNodes().isEmpty())
        }finally{ui.mainClock.autoAdvance=true}
        assertTrue("应经历过旧的占位高度",history.any{it.value>=collapsed.value})
    }

    @Test fun researchTakesPriorityOverToolSlotAndOnlyInlineResearchShowsCompanionSteps(){
        val steps=mutableStateOf(listOf(clearTool("write-1","记下新约定","running")))
        val turnId=mutableStateOf<String?>("turn-1")
        val activeTask=mutableStateOf<ResearchTask?>(null)
        val activeRole=mutableStateOf(role)
        val clearance=mutableStateOf(0.dp)
        val rows=mutableStateOf<List<ResearchTask>>(emptyList())
        ui.activityRule.scenario.onActivity{activity->
            activity.setContent{
                LianxuTheme(false){
                    Box(Modifier.fillMaxSize().background(ChatBackground)){
                        ResearchOverlayHost(activeTask.value,activeRole.value,rows.value,vm,Modifier.align(Alignment.TopCenter).padding(top=12.dp),
                            toolActivities=steps.value,toolKey=turnId.value?.let{"$it:1"},toolTurnId=turnId.value,
                            onClearance={clearance.value=it})
                    }
                }
            }
        }
        val progress=ResearchProgress().start(ResearchAction(ResearchStage.SEARCH,"合成资料查询",0,now,"example.invalid")).encode()
        fun task(id:String,turn:String,inline:Boolean,state:String="working",stepsCount:Int=1,attempt:Int=1)=
            ResearchTask(id,role,turn,1,1,attempt,"search","合成查询","stamp",state,stepsCount,false,"[]","",0,now,progress=progress,inline=inline)
        val inline=task("research-inline","turn-1",true)
        ui.runOnIdle{rows.value=listOf(inline);activeTask.value=inline}
        ui.waitUntil(5000){ui.onAllNodesWithTag("research-capsule").fetchSemanticsNodes().isNotEmpty()}
        assertTrue("研究优先时不再叠第二枚工具胶囊",ui.onAllNodesWithTag("top-slot-capsule").fetchSemanticsNodes().isEmpty())
        ui.onNodeWithTag("research-capsule").performClick()
        ui.waitUntil(5000){ui.onAllNodesWithTag("top-slot-step-write-1").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("top-slot-step-write-1").assertExists()

        // Independent research for another turn/task must not mix chat-turn tool steps into its card.
        val independent=task("research-independent","turn-other",false)
        ui.runOnIdle{rows.value=listOf(independent);activeTask.value=independent}
        ui.waitUntil(5000){ui.onAllNodesWithTag("research-capsule").fetchSemanticsNodes().isNotEmpty()}
        if(ui.onAllNodesWithTag("research-collapse").fetchSemanticsNodes().isEmpty())ui.onNodeWithTag("research-capsule").performClick()
        ui.waitUntil(5000){ui.onAllNodesWithTag("research-collapse").fetchSemanticsNodes().isNotEmpty()}
        assertTrue("独立研究卡片不混入聊天工具步骤",ui.onAllNodesWithTag("top-slot-step-write-1").fetchSemanticsNodes().isEmpty())

        // Switching role drops the card; the new role has no active chat turn, so its shared clearance resets too.
        ui.runOnIdle{activeRole.value="seed-an";rows.value=emptyList();steps.value=emptyList();turnId.value=null}
        ui.waitUntil(5000){ui.onAllNodesWithTag("research-capsule").fetchSemanticsNodes().isEmpty()}
        ui.waitForIdle()
        ui.waitUntil(5000){clearance.value==0.dp}
    }

    @Test fun failedResearchStaysOpenUntilClosedThenRetryEntryExistsAndCapsuleLeaves(){
        val failed=ResearchTask("research-failed",role,"turn-f",1,1,1,"search","合成失败查询","stamp","failed",1,false,"[]","合成失败",0,now,progress="")
        val activeTask=mutableStateOf<ResearchTask?>(failed);val rows=mutableStateOf(listOf(failed))
        val clearance=mutableStateOf(0.dp)
        ui.activityRule.scenario.onActivity{activity->
            activity.setContent{
                LianxuTheme(false){
                    Box(Modifier.fillMaxSize().background(ChatBackground)){
                        ResearchOverlayHost(activeTask.value,role,rows.value,vm,Modifier.align(Alignment.TopCenter).padding(top=12.dp),onClearance={clearance.value=it})
                    }
                }
            }
        }
        ui.waitUntil(5000){ui.onAllNodesWithTag("research-capsule").fetchSemanticsNodes().isNotEmpty()}
        ui.waitUntil(5000){clearance.value>0.dp}
        ui.onNodeWithTag("research-capsule").performClick()
        ui.waitUntil(5000){ui.onAllNodesWithTag("research-close").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("research-retry-card").assertExists()
        ui.onNodeWithTag("research-close").performClick()
        ui.waitUntil(5000){ui.onAllNodesWithTag("research-capsule").fetchSemanticsNodes().isEmpty()}
        ui.waitUntil(5000){clearance.value==0.dp}
        assertTrue("关闭失败卡后不应残留顶部占位",ui.onAllNodesWithTag("research-close").fetchSemanticsNodes().isEmpty())
    }
}
