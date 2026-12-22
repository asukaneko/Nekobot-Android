package app.lianxu.independent

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import androidx.test.platform.app.InstrumentationRegistry

class StartupRetryUiTest {
    @get:Rule(order=0) val fixture=MockChatFixture()
    private fun generation(value:String) {
        Store(InstrumentationRegistry.getInstrumentation().targetContext,AppServices.databaseName).use{store->
            store.writableDatabase.execSQL("INSERT OR REPLACE INTO preferences VALUES(?,?)",arrayOf("model-vault-generation:"+AppServices.vaultNamespace,value))
        }
    }
    @get:Rule(order=1) val damage=object:ExternalResource(){override fun before(){generation("invalid")}}
    @get:Rule(order=2) val ui=createAndroidComposeRule<LianxuActivity>()
    @Test fun retryReadsRepairedStoreAndOpensHome(){
        ui.waitUntil(15000){ui.onAllNodesWithText("重试").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithText("本地数据读取失败，请重试。").assertIsDisplayed()
        ui.onNode(hasProgressBarRangeInfo(androidx.compose.ui.semantics.ProgressBarRangeInfo.Indeterminate)).assertDoesNotExist()
        generation("");ui.onNodeWithText("重试").performClick()
        ui.waitUntil(15000){ui.onAllNodesWithTag("friend-row-seed-lin").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithText("重试").assertDoesNotExist()
    }
}
