package app.lianxu.independent

import android.app.Activity
import android.content.ClipData
import android.content.ClipDescription
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.compose.setContent
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.core.app.ActivityOptionsCompat
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class StickerPickerUiTest {
    @get:Rule(order=0) val fixture = MockChatFixture()
    @get:Rule(order=1) val ui = createAndroidComposeRule<LianxuActivity>()

    private val selectedFiles = mutableListOf<java.io.File>()
    @org.junit.After fun deleteSelections() { selectedFiles.forEach { it.delete() } }

    @Test fun multiSelectImportsBothFormatsReportsBadFileAndAllowsOrganizedRemoval() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val bytes = StickerFixtures.png("猫","收到",0xffeac48c.toInt())
        val selection = listOf(bytes, StickerFixtures.stillGif, bytes, byteArrayOf(1,2,3)).map { data ->
            val file = java.io.File.createTempFile("sticker-picker-", ".data", inst.targetContext.cacheDir)
            selectedFiles.add(file)
            file.writeBytes(data)
            Uri.fromFile(file)
        }
        val owner = object : ActivityResultRegistryOwner {
            override val activityResultRegistry = object : ActivityResultRegistry() {
                override fun <I,O> onLaunch(requestCode:Int, contract:ActivityResultContract<I,O>, input:I, options:ActivityOptionsCompat?) {
                    assertTrue(contract is ActivityResultContracts.OpenMultipleDocuments)
                    val request = contract.createIntent(inst.targetContext,input)
                    assertEquals(Intent.ACTION_OPEN_DOCUMENT,request.action)
                    assertTrue(request.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE,false))
                    val clips = ClipData(ClipDescription("表情",arrayOf("image/*")),ClipData.Item(selection.first()))
                    selection.drop(1).forEach { clips.addItem(ClipData.Item(it)) }
                    Handler(Looper.getMainLooper()).post {
                        dispatchResult(requestCode,Activity.RESULT_OK,Intent().apply { clipData=clips })
                    }
                }
            }
        }
        lateinit var vm:AppState
        ui.activityRule.scenario.onActivity { vm=ViewModelProvider(it)[AppState::class.java] }
        ui.waitUntil(20000) { vm.ready }
        ui.runOnIdle {
            vm.open("toolbox-stickers")
            ui.activity.setContent { CompositionLocalProvider(LocalActivityResultRegistryOwner provides owner) { LianxuTheme() { ui.activity.Lianxu(vm,ui.activity::finish) } } }
        }
        ui.onNodeWithTag("sticker-import").performClick()
        ui.waitUntil(10000) { ui.onAllNodesWithText("已添加 2 张，重复 1 张，失败 1 张",substring=true).fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("2 张未补标签").assertIsDisplayed()
        val store=vm.processing.store
        val entries=Stickers.list(store.readableDatabase)
        assertEquals(setOf("image/png","image/gif"),entries.map { it.info.mime }.toSet())
        ui.runOnIdle { vm.open("chat","seed-lin") }
        ui.onNodeWithTag("chat-stickers").performClick()
        ui.onNodeWithTag("sticker-"+entries.first().id).performTouchInput { longClick() }
        ui.onNodeWithText("未补标签").assertIsDisplayed()
        inst.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
        ui.onNodeWithTag("sticker-manage").performClick()
        ui.onNodeWithText("整理").performClick()
        entries.forEach { ui.onNodeWithTag("sticker-"+it.id).performClick() }
        // A queued accessibility click may have been obtained before the dialog opened.
        val staleToggle=requireNotNull(ui.onNodeWithTag("sticker-"+entries.first().id)
            .fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsActions.OnClick].action)
        ui.onNodeWithText("删除").performClick()
        ui.runOnIdle { staleToggle() }
        ui.onNodeWithText("移出所选的 ${entries.size} 张表情？").assertExists()
        captureUpgradeScreen("sticker-confirm")
        ui.onNodeWithText("先留着").performClick()
        ui.onNodeWithText("删除").performClick()
        ui.onNodeWithText("移出收藏").assertIsDisplayed()
        ui.waitUntil(5000){!ui.activity.hasWindowFocus()}
        inst.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
        ui.waitUntil(5000){ui.onAllNodesWithText("移出收藏").fetchSemanticsNodes().isEmpty() && ui.activity.hasWindowFocus()}
        ui.onNodeWithText("完成").assertIsDisplayed()
        ui.onNodeWithText("删除").performClick()
        ui.onNodeWithText("移出所选的 ${entries.size} 张表情？").assertExists()
        val db=store.writableDatabase
        db.beginTransactionNonExclusive()
        try {
            val staleConfirm=requireNotNull(ui.onNodeWithText("移出收藏").fetchSemanticsNode()
                .config[androidx.compose.ui.semantics.SemanticsActions.OnClick].action)
            // Deliver both queued clicks in the same UI turn, while the node is still attached.
            ui.runOnIdle { staleConfirm();staleConfirm() }
            for(label in listOf("删除","移到最前","完成"))ui.onNodeWithText(label).assertIsNotEnabled()
            ui.onNodeWithText("移出收藏").assertDoesNotExist()
        } finally {db.endTransaction()}
        ui.waitUntil(10000) { Stickers.list(store.readableDatabase).isEmpty() && ui.onAllNodesWithText("一键补全").fetchSemanticsNodes().isEmpty() }
        ui.onNodeWithText("一键补全").assertDoesNotExist()
    }
}
