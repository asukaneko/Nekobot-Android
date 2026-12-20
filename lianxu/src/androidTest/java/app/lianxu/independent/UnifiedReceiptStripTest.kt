package app.lianxu.independent

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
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
        ui.onNodeWithText("想起的回忆（1）").assertIsDisplayed()
        ui.onNodeWithText("刚记下的事（1）").assertIsDisplayed()
        ui.onNodeWithText("内容已删除").assertIsDisplayed()
        ui.onNodeWithText("这条记忆已删除").assertIsDisplayed()
        ui.onNodeWithText("参考来源（2）").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("example.invalid ↗").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("notice.invalid ↗").performScrollTo().assertIsDisplayed()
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
