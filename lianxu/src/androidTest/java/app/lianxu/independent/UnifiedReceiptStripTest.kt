package app.lianxu.independent

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class UnifiedReceiptStripTest {
    @get:Rule val ui=createComposeRule()

    @Test fun memoriesAndWebShareOneChipAndSheetWithoutMovingTheFollowingMessage() {
        val sources=listOf(ResearchEvidence("河边书店 · 营业时间","https://example.invalid/a","周六到九点。"),
            ResearchEvidence("活动公告","https://notice.invalid/b","周日书友会照常开放。"))
        val task=ResearchTask("r","role","turn",1,1,1,"public","几点开门","stamp","done",3,false,
            JSONArray(sources.map{it.json()}).toString(),"九点",2,1)
        val read=ChatToolActivity("read",1,"回想","success",tool="agent_memory_read",
            recallRefs=listOf(RecallContentRef("memory","old",1,"full","digest",0,1)))
        val write=ChatToolActivity("write",1,"记忆","success",tool="agent_memory_update",memoryId="new")
        ui.setContent { LianxuTheme {
            val receipt=rememberReplyReceipt(listOf(read,write),task,emptyList())
            var open by remember{mutableStateOf(false)}
            Column {
                ReceiptChip(receipt,"reply-receipt-2"){open=true}
                Text("下一条消息",Modifier.testTag("next"))
            }
            if(open) ReplyReceiptSheet(receipt,{listOf(RecallContentPart.Deleted)},{null},{MemoryPillDetails.Unavailable}) { open=false }
        }}
        val chip=ui.onNodeWithText("回忆 · 记下 · 来源（4）")
        chip.assertIsDisplayed()
        val before=ui.onNodeWithTag("next").getUnclippedBoundsInRoot()
        chip.performClick()
        // 三类都有时顶部显示页签，默认先看成功写入；其余内容只在切换后渲染。
        ui.onNodeWithTag("receipt-tab-write").assertIsDisplayed()
        ui.onNodeWithTag("receipt-tab-recall").assertIsDisplayed()
        ui.onNodeWithTag("receipt-tab-source").assertIsDisplayed()
        ui.onNodeWithText("刚记下的事（1）").assertIsDisplayed()
        ui.onNodeWithText("想起的回忆（1）").assertDoesNotExist()
        ui.onNodeWithText("参考来源（2）").assertDoesNotExist()
        ui.onNodeWithTag("receipt-tab-recall").performClick()
        ui.onNodeWithText("想起的回忆（1）").assertIsDisplayed()
        ui.onNodeWithText("内容已删除").assertIsDisplayed()
        ui.onNodeWithText("刚记下的事（1）").assertDoesNotExist()
        ui.onNodeWithTag("receipt-tab-source").performClick()
        ui.onNodeWithText("参考来源（2）").assertIsDisplayed()
        ui.onNodeWithText("example.invalid ↗").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("notice.invalid ↗").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("内容已删除").assertDoesNotExist()
        ui.onNodeWithText("几点开门",substring=true).assertDoesNotExist()
        ui.onNodeWithTag("receipt-close").performClick()
        ui.onNodeWithTag("receipt-sheet").assertDoesNotExist()
        assertEquals(before,ui.onNodeWithTag("next").getUnclippedBoundsInRoot())
    }

    @Test fun zeroBatchBeforePositiveIsSkippedWithoutCallingItsLoader(){
        val loaded=mutableListOf<String>()
        val empty=MemoryPill("00-empty","role",1,0,1)
        val filled=MemoryPill("zz-filled","role",1,5,2)
        ui.setContent { LianxuTheme {
            var open by remember{mutableStateOf(false)}
            val receipt=rememberReplyReceipt(emptyList(),null,listOf(empty,filled))
            Column {
                ReceiptChip(receipt,"batch-receipt"){open=true}
            }
            if(open) ReplyReceiptSheet(receipt,{emptyList()},{null},{id->
                loaded+=id
                if(id=="zz-filled")MemoryPillDetails.Available(listOf(BatchMemoryDetail("m1",1,"刚保存的五条之一",false)))
                else MemoryPillDetails.Unavailable
            }){open=false}
        }}
        ui.onNodeWithText("已整理 5 条记忆").assertIsDisplayed().performClick()
        ui.waitUntil(5000){loaded.isNotEmpty()}
        assertEquals(listOf("zz-filled"),loaded)
        ui.onNodeWithText("刚保存的五条之一").assertIsDisplayed()
        ui.onNodeWithText("详情不可用").assertDoesNotExist()
        ui.onNodeWithText("记忆已整理").assertDoesNotExist()
    }

    @Test fun multiplePositiveBatchesLoadInCreatedThenIdOrder(){
        val loaded=mutableListOf<String>()
        val late=MemoryPill("zz-late","role",1,2,20)
        val first=MemoryPill("b-first","role",1,1,10)
        val second=MemoryPill("a-second","role",1,3,10)
        val empty=MemoryPill("00-empty","role",1,0,1)
        ui.setContent { LianxuTheme {
            var open by remember{mutableStateOf(false)}
            val receipt=rememberReplyReceipt(emptyList(),null,listOf(late,second,empty,first))
            Column { ReceiptChip(receipt,"batch-receipt-multi"){open=true} }
            if(open) ReplyReceiptSheet(receipt,{emptyList()},{null},{id->
                loaded+=id
                MemoryPillDetails.Available(listOf(BatchMemoryDetail("m-$id",1,"来自 $id 的记忆",false)))
            }){open=false}
        }}
        ui.onNodeWithText("记下了 6 件事").assertIsDisplayed().performClick()
        ui.waitUntil(5000){loaded.toSet()==setOf("a-second","b-first","zz-late")&&
            ui.onAllNodesWithText("来自 zz-late 的记忆").fetchSemanticsNodes().isNotEmpty()}
        assertEquals(setOf("a-second","b-first","zz-late"),loaded.toSet())
        val tops=listOf("a-second","b-first","zz-late").map{id->
            ui.onNodeWithText("来自 $id 的记忆").fetchSemanticsNode().boundsInRoot.top
        }
        assertTrue("正数批应按 created 再 batchId 升序展示：$tops",tops[0]<tops[1]&&tops[1]<tops[2])
        ui.onNodeWithText("详情不可用").assertDoesNotExist()
    }

    @Test fun longRecallFoldsAfterThreeLinesAtLargeFontScaleAndExpands(){
        val long="周六上午十点到晚上九点，周日上午十一点到晚上八点。\n节假日如有调整会提前在门口贴公告。\n二楼有阅读区，靠窗位置比较安静。\n雨天入口可能只开一侧，请留意现场指示。\n需要核对库存时可以直接致电店里。"
        val read=ChatToolActivity("read",1,"回想","success",tool="agent_memory_read",
            recallRefs=listOf(RecallContentRef("memory","old",1,"full","digest",0,1)))
        ui.setContent { LianxuTheme {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density,2f)){
                var open by remember{mutableStateOf(false)}
                val receipt=ReplyReceipt(listOf(read),emptyList(),emptyList(),emptyList())
                Column { ReceiptChip(receipt,"fold-chip"){open=true} }
                if(open)ReplyReceiptSheet(receipt,{listOf(RecallContentPart.Text(long))},{null},{MemoryPillDetails.Unavailable},ownerId="reply-fold"){open=false}
            }
        }}
        ui.onNodeWithText("想起了 1 段回忆").assertIsDisplayed().performClick()
        ui.waitUntil(5000){ui.onAllNodesWithTag("recall-text-0").fetchSemanticsNodes().isNotEmpty()}
        // Only one group exists: tabs stay hidden and the sheet renders the recalled text directly.
        ui.onNodeWithTag("receipt-tab-recall").assertDoesNotExist()
        ui.onNodeWithTag("recall-toggle-0").assertExists().assertTextEquals("展开全文")
        val collapsed=ui.onNodeWithTag("recall-text-0").fetchSemanticsNode().size.height
        ui.onNodeWithTag("recall-toggle-0").performScrollTo().performClick()
        ui.onNodeWithTag("recall-toggle-0").assertTextEquals("收起")
        val expanded=ui.onNodeWithTag("recall-text-0").fetchSemanticsNode().size.height
        assertTrue("展开后应显示超过三行的全文：$collapsed -> $expanded",expanded>collapsed)
        ui.onNodeWithTag("recall-toggle-0").performClick()
        ui.onNodeWithTag("recall-toggle-0").assertTextEquals("展开全文")
        assertEquals(collapsed,ui.onNodeWithTag("recall-text-0").fetchSemanticsNode().size.height)
    }

    @Test fun sheetTabSelectionResetsPerReplyOwner(){
        val read=ChatToolActivity("read",1,"回想","success",tool="agent_memory_read",
            recallRefs=listOf(RecallContentRef("memory","old",1,"full","digest",0,1)))
        val write=ChatToolActivity("write",1,"记忆","success",tool="agent_memory_update",memoryId="new")
        val source=ResearchEvidence("合成来源","https://example.invalid/a","合成摘录")
        val receipt=ReplyReceipt(listOf(read),listOf(write),emptyList(),listOf(source))
        val owner=mutableStateOf<Any?>("reply-a")
        ui.setContent { LianxuTheme {
            Column {
                ReceiptChip(receipt,"owner-chip"){ }
                ReplyReceiptSheet(receipt,{listOf(RecallContentPart.Text("合成回忆正文"))},{null},{MemoryPillDetails.Unavailable},ownerId=owner.value){ }
            }
        }}
        // a writes-only tab remains if switch to recall in reply A
        ui.onNodeWithTag("receipt-tab-recall").performClick()
        ui.onNodeWithText("想起的回忆（1）").assertIsDisplayed()
        ui.onNodeWithText("合成回忆正文").assertIsDisplayed()
        ui.runOnIdle{owner.value="reply-b"}
        // switching reply restores default WRITE priority and drops the old tab's content
        ui.onNodeWithText("刚记下的事（1）").assertIsDisplayed()
        ui.onNodeWithText("合成回忆正文").assertDoesNotExist()
        ui.onNodeWithText("想起的回忆（1）").assertDoesNotExist()
    }

    @Test fun recoveredWriteFailureIsHiddenFromDisplayedReceipt() {
        val failed=ChatToolActivity("bad",1,"正在记住","failed",detail="操作未完成，角色会根据结果继续回应",
            kind=ChatToolActivity.WRITE,tool="agent_memory_update",operation="retry:digest-a")
        val landed=ChatToolActivity("good",1,"正在记住","success",detail="",
            kind=ChatToolActivity.WRITE,tool="agent_memory_update",operation="digest-a",memoryId="memory-1")
        ui.setContent { LianxuTheme {
            val receipt=rememberReplyReceipt(listOf(failed,landed),null,emptyList())
            Column { ReceiptChip(receipt,"recovered-write-chip"){} }
        }}
        ui.onNodeWithText("记下了 1 件事").assertIsDisplayed()
        ui.onNodeWithText("没记住").assertDoesNotExist()
    }

    @Test fun unrecoveredWriteFailureStillShowsNotRemembered() {
        val failed=ChatToolActivity("bad",1,"正在记住","failed",detail="操作未完成，角色会根据结果继续回应",
            kind=ChatToolActivity.WRITE,tool="agent_memory_update",operation="retry:digest-a")
        val landed=ChatToolActivity("good",1,"正在记住","success",detail="",
            kind=ChatToolActivity.WRITE,tool="agent_memory_update",operation="digest-b",memoryId="memory-1")
        ui.setContent { LianxuTheme {
            var open by remember{mutableStateOf(false)}
            val receipt=rememberReplyReceipt(listOf(failed,landed),null,emptyList())
            Column { ReceiptChip(receipt,"unrecovered-write-chip"){open=true} }
            if(open) ReplyReceiptSheet(receipt,{emptyList()},{null},{MemoryPillDetails.Unavailable}){open=false}
        }}
        ui.onNodeWithText("记下了 1 件事").assertDoesNotExist()
        ui.onNodeWithTag("unrecovered-write-chip").performClick()
        ui.onNodeWithText("没记住").assertIsDisplayed()
        ui.onNodeWithText("操作未完成，角色会根据结果继续回应").assertIsDisplayed()
    }

    @Test fun parameterErrorWriteIsHiddenWhileUnconfirmedAndRetractFailuresRemain() {
        val param=ChatToolActivity("param",1,"正在记住","failed",detail="操作未完成，角色会根据结果继续回应",
            kind=ChatToolActivity.WRITE,tool="agent_memory_update",operation=ChatToolActivity.PARAM_ERROR_WRITE)
        val pending=ChatToolActivity("pending",1,"正在记住","failed",detail="这条还在待确认，没有写成记忆",
            kind=ChatToolActivity.WRITE,tool="agent_memory_update",operation="digest-pending")
        val retract=ChatToolActivity("retract",1,"正在撤掉这条","failed",detail="操作未完成，角色会根据结果继续回应",
            kind=ChatToolActivity.WRITE,tool="agent_memory_update",retracts=true)
        ui.setContent { LianxuTheme {
            var open by remember{mutableStateOf(false)}
            val parsed=rememberReplyReceipt(listOf(param),null,emptyList())
            val mixed=rememberReplyReceipt(listOf(param,retract,pending),null,emptyList())
            Column {
                ReceiptChip(parsed,"pure-param-error-chip"){}
                ReceiptChip(mixed,"mixed-retract-pending-chip"){open=true}
            }
            if(open) ReplyReceiptSheet(mixed,{emptyList()},{null},{MemoryPillDetails.Unavailable}){open=false}
        }}
        ui.onNodeWithTag("pure-param-error-chip").assertDoesNotExist()
        ui.onNodeWithText("记下了 1 件事").assertDoesNotExist()
        ui.onNodeWithText("记忆记录").assertIsDisplayed()
        ui.onNodeWithTag("mixed-retract-pending-chip").performClick()
        ui.onNodeWithTag("receipt-sheet").assertExists()
        ui.onNodeWithText("这条还在待确认，没有写成记忆").assertExists()
        ui.onNodeWithText("没撤掉").assertExists()
        ui.onNodeWithTag("receipt-close").performClick()
    }

    @Test fun damagedPositiveBatchStillShowsUnavailableDetail(){
        val loaded=mutableListOf<String>()
        val filled=MemoryPill("zz-damaged","role",1,2,2)
        ui.setContent { LianxuTheme {
            var open by remember{mutableStateOf(false)}
            val receipt=rememberReplyReceipt(emptyList(),null,listOf(filled))
            Column { ReceiptChip(receipt,"batch-receipt-damaged"){open=true} }
            if(open) ReplyReceiptSheet(receipt,{emptyList()},{null},{id->
                loaded+=id
                MemoryPillDetails.Unavailable
            }){open=false}
        }}
        ui.onNodeWithText("已整理 2 条记忆").assertIsDisplayed().performClick()
        ui.waitUntil(5000){loaded==listOf("zz-damaged")}
        ui.onNodeWithText("详情不可用").assertIsDisplayed()
    }
}
