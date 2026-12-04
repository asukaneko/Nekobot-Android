package app.lianxu.independent

import android.graphics.Bitmap
import androidx.activity.compose.setContent
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Rule
import org.junit.Test
import java.io.File

class ChatUnreadUiTest {
    @get:Rule(order=0) val mock = MockChatFixture()
    @get:Rule(order=1) val ui = createAndroidComposeRule<LianxuActivity>()

    private fun shot(name:String) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val bitmap = ui.onRoot().captureToImage().asAndroidBitmap()
        try {
            File(context.getExternalFilesDir("unread-screenshots"),"$name.png").outputStream().use {
                check(bitmap.compress(Bitmap.CompressFormat.PNG,100,it))
            }
        } finally { bitmap.recycle() }
    }

    private fun verify(dark:Boolean) {
        val mode = if(dark) "dark" else "light"
        lateinit var vm:AppState
        ui.activityRule.scenario.onActivity {
            vm = ViewModelProvider(it)[AppState::class.java]
            it.setContent { LianxuTheme(dark) { it.Lianxu(vm, it::finish) } }
        }
        ui.waitUntil(30000) { ui.onAllNodesWithTag("friend-row-seed-lin").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithTag("tab-unread-0",true).assertDoesNotExist()
        runBlocking {
            vm.processing.tx { db ->
                db.execSQL("INSERT INTO messages(friend_id,body,mine,created) VALUES(?,?,0,?)",arrayOf<Any>("seed-lin","刚看到窗边的晚霞，想和你分享。",System.currentTimeMillis()))
            }
            withContext(Dispatchers.Main) { vm.refreshChat() }
        }
        ui.onNodeWithTag("unread-badge-seed-lin",true).assertIsDisplayed().assertContentDescriptionEquals("1条未读消息").onChild().assertTextEquals("1")
        ui.onNodeWithTag("tab-unread-0",true).assertIsDisplayed().assertContentDescriptionEquals("1条未读消息").onChild().assertTextEquals("1")
        shot("home-$mode")
        ui.onNodeWithTag("tab-1").performClick()
        ui.onNodeWithTag("unread-badge-seed-lin",true).assertDoesNotExist()
        ui.onNodeWithTag("tab-0").performClick()
        ui.onNodeWithTag("friend-row-seed-lin").performClick()
        ui.onNodeWithText("刚看到窗边的晚霞，想和你分享。").assertIsDisplayed()
        ui.onNodeWithTag("message-input").performTextInput("看见了")

        ui.waitForIdle()
        shot("chat-$mode")
        ui.runOnIdle { vm.open("home") }
        ui.onNodeWithTag("tab-unread-0",true).assertDoesNotExist()
    }

    @Test fun light() = verify(false)
    @Test fun dark() = verify(true)
}
