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
}
