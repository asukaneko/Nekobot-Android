package app.lianxu.independent

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File

/** Approved v2.0.3 "已更新旧记忆" capsule on the memory receipt sheet, with real device light/dark screenshots. */
class V203ReceiptUpdatedVisualTest {
    @get:Rule val ui=createComposeRule()
    private val context get()=InstrumentationRegistry.getInstrumentation().targetContext
    private val evidence get()=File(context.getExternalFilesDir(null),"evidence-v203").apply{mkdirs()}
    private val dark=mutableStateOf(false)

    private fun shot(name:String){
        ui.waitForIdle();android.os.SystemClock.sleep(250)
        val bitmap=InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
        File(evidence,name).outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)}
        bitmap.recycle()
    }

    @Test fun updatedCapsuleAndCleanBodyRenderInLightAndDark(){
        ui.setContent{LianxuTheme(dark.value){Box(Modifier.fillMaxSize().background(ChatBackground)){
            val details=MemoryPillDetails.Available(listOf(
                BatchMemoryDetail("updated-1",2,"这是更新后的纯净正文，不再带句尾标记。",true),
                BatchMemoryDetail("plain-2",1,"这是未更新的原始正文。",false)
            ))
            val batch=MemoryPill("batch","role",1,2,1)
            val load:suspend(String)->MemoryPillDetails=remember{{details}}
            ReplyReceiptSheet(rememberReplyReceipt(emptyList(),null,listOf(batch)),{emptyList()},{null},load){}
        }}}
        ui.onNodeWithText("已更新旧记忆").assertIsDisplayed()
        ui.onNodeWithTag("batch-memory-updated-updated-1").assertIsDisplayed()
        ui.onNodeWithText("这是更新后的纯净正文，不再带句尾标记。").assertIsDisplayed()
        ui.onNodeWithText("这是未更新的原始正文。").assertIsDisplayed()
        assertEquals(0,ui.onAllNodesWithText("（已更新）",substring=true).fetchSemanticsNodes().size)
        shot("receipt_updated_light.png")
        ui.runOnIdle{dark.value=true};ui.waitForIdle()
        ui.onNodeWithText("已更新旧记忆").assertIsDisplayed()
        ui.onNodeWithText("这是更新后的纯净正文，不再带句尾标记。").assertIsDisplayed()
        assertEquals(0,ui.onAllNodesWithText("（已更新）",substring=true).fetchSemanticsNodes().size)
        shot("receipt_updated_dark.png")
    }
}
