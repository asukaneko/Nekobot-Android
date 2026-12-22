package app.lianxu.independent

import androidx.compose.ui.graphics.luminance
import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.*
import androidx.activity.compose.setContent
import androidx.activity.result.*
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.core.app.ActivityOptionsCompat
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.ConcurrentLinkedQueue

class BackupUiTest {
    private val instrument get()=InstrumentationRegistry.getInstrumentation()
    private lateinit var vm:AppState;private lateinit var vault:ModelVault
    private val saves=mutableListOf<Uri>();private var openUri:Uri?=null;private val calls=AtomicInteger()
    private val pickerResults=ConcurrentLinkedQueue<()->Unit>()
    @get:Rule(order=0) val fixture=MockChatFixture({object:TextChatClient {
        override suspend fun complete(config:ModelConfig,key:String,request:TextChatRequest):TextChatResult {
            calls.incrementAndGet()
            return TextChatResult.Failure(ChatFailure.NETWORK)
        }
    }})
    @get:Rule(order=1) val ui=createAndroidComposeRule<LianxuActivity>()
    @After fun removeFiles() { saves.forEach { it.path?.let { path -> File(path).delete() } } }
    private fun config(endpoint:String="https://example.invalid/v1")=ModelConfig("service","合成服务","custom",endpoint,"synthetic",32000,1024)
    private fun show(dark:Boolean=false,big:Boolean=false,small:Boolean=false,navigation:Boolean=false){
        ui.activityRule.scenario.onActivity { vm=ViewModelProvider(it)[AppState::class.java] }
        ui.waitUntil(30000){vm.ready}
        ui.runOnIdle { vm.setDiagnosticDetailed(false) }
        vault=ModelVault(instrument.targetContext,fixture.namespace,vm.processing.store)
        vault.save(config(),"synthetic-ui-key-only")
        vault.setPurpose(ModelPurpose.CHAT,"service")
        runBlocking{vm.processing.store.setPreference("nickname","原昵称");RoleAssets(vm.processing).put("seed-lin",RoleAssets.Asset("avatar.png","avatar","image/png",byteArrayOf(1,2,3)))}
        val owner=object:ActivityResultRegistryOwner{override val activityResultRegistry=object:ActivityResultRegistry(){override fun <I,O> onLaunch(requestCode:Int,contract:ActivityResultContract<I,O>,input:I,options:ActivityOptionsCompat?){
            val uri=if(input is String)Uri.fromFile(File.createTempFile("backup-ui-", ".zip",instrument.targetContext.cacheDir)).also{saves+=it}else openUri
            // A real user returns from the system picker after the export coroutine has finished.
            // Keep the synthetic result pending until the test reaches that same boundary.
            pickerResults.add{dispatchResult(requestCode,if(uri==null)Activity.RESULT_CANCELED else Activity.RESULT_OK,Intent().setData(uri))}
        }}}
        ui.activityRule.scenario.onActivity { activity -> activity.setContent{val density=LocalDensity.current;CompositionLocalProvider(LocalActivityResultRegistryOwner provides owner,LocalDensity provides Density(density.density,if(big)1.6f else 1f)){LianxuTheme(dark){androidx.compose.material3.Surface(androidx.compose.ui.Modifier.widthIn(max=if(small)320.dp else androidx.compose.ui.unit.Dp.Infinity).fillMaxSize().testTag("backup-test-container"),color=Chrome){androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.safeDrawingPadding()){if(navigation)activity.Lianxu(vm,activity::finish) else RoleArchiveScreen(vm)}}}}} }
    }
    private fun returnFromPicker(){ui.waitUntil(30000){pickerResults.isNotEmpty()&&ui.onAllNodesWithTag("backup-progress").fetchSemanticsNodes().isEmpty()};ui.runOnIdle{requireNotNull(pickerResults.poll()).invoke()}}
    private fun waitSaved(previous:Int){returnFromPicker();try{ui.waitUntil(30000){saves.size>previous&&ui.onAllNodesWithText("已保存。备份和详细日志可能含私密资料，请妥善保管。").fetchSemanticsNodes().isNotEmpty()}}catch(t:Throwable){println("synthetic_namespace=${fixture.namespace} saves=${saves.size} previous=$previous");println(ui.onRoot().printToString());shot("failed-save");throw t}}
    private fun openFile(mode:String){
        openUri=saves.last()
        ui.onNodeWithTag("archive-open").performScrollTo().performClick()
        returnFromPicker()
        ui.waitUntil(30000){ui.onAllNodesWithTag("archive-mode-add").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag(if(mode=="ADD") "archive-mode-add" else "archive-mode-replace").performClick()
    }
    private fun previewRange(){
        ui.onNodeWithTag("archive-preview").performScrollTo().performClick()
        ui.waitUntil(30000){ui.onAllNodesWithTag("archive-impact").fetchSemanticsNodes().isNotEmpty()}
    }
    private fun open(mode:String){openFile(mode);previewRange()}
    private fun exportAll(keys:Boolean){val n=saves.size;ui.onNodeWithTag("backup-export-all").performScrollTo().performClick();ui.onNodeWithText("是否包含 API 密钥？").assertExists();assertEquals(n,saves.size);ui.onNodeWithTag(if(keys)"backup-with-keys"else"backup-without-keys").performClick();if(keys){ui.onNodeWithTag("backup-password").performTextInput("synthetic-test-password");ui.onNodeWithTag("backup-password-again").performTextInput("synthetic-test-password");ui.onNodeWithTag("backup-password-ok").performClick()};waitSaved(n)}
    private fun shot(label:String){ui.mainClock.advanceTimeBy(600);ui.waitForIdle();instrument.waitForIdleSync();SystemClock.sleep(350);val b=if(label=="replace-confirm"||label=="role-picker-in-page"||label=="backup-help-sheet")instrument.uiAutomation.takeScreenshot()else ui.onNodeWithTag("backup-test-container").captureToImage().asAndroidBitmap();File(instrument.targetContext.filesDir,"backup-ui-$label.png").outputStream().use{b.compress(Bitmap.CompressFormat.PNG,100,it)};b.recycle()}
    private fun sheetShot(label:String) {
        ui.mainClock.advanceTimeBy(600)
        ui.waitForIdle()
        instrument.uiAutomation.waitForIdle(300,4000)
        val image=instrument.uiAutomation.takeScreenshot()
        try {
            File(instrument.targetContext.getExternalFilesDir("v75-backup-screenshots"),"$label.png").outputStream().use {
                assertTrue(image.compress(Bitmap.CompressFormat.PNG,100,it))
            }
        } finally { image.recycle() }
    }

    @Test fun previewActionColorsRemainReadableInBothThemes() {
        val ratios=mutableListOf<Float>()
        ui.setContent {
            for(night in listOf(false,true)) LianxuTheme(night) {
                val scheme=androidx.compose.material3.MaterialTheme.colorScheme
                val colors=listOf(ConfigSuccess to Paper,scheme.errorContainer to scheme.onErrorContainer)
                androidx.compose.runtime.SideEffect {
                    colors.forEach { (background,foreground)->
                        val a=background.luminance();val b=foreground.luminance()
                        ratios+=(maxOf(a,b)+.05f)/(minOf(a,b)+.05f)
                    }
                }
            }
        }
        ui.runOnIdle {
            assertTrue(ratios.size>=4)
            assertTrue("备份按钮字色对比度 $ratios",ratios.all{it>=4.5f})
        }
    }

    @Test fun previewShowsRoleCountsAndSeparateActions() {
        val night=instrument.targetContext.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        show(dark=night)
        ui.onNodeWithTag("backup-role-entry").performClick()
        ui.onNodeWithTag("archive-export-seed-lin").performScrollTo().performClick()
        ui.onNodeWithTag("archive-export").performClick()
        waitSaved(0)
        openFile("ADD")
        val preview=ui.onNodeWithTag("archive-preview")
        val confirm=ui.onNodeWithTag("archive-import")
        confirm.assertDoesNotExist()
        preview.performScrollTo().assertIsDisplayed().assertIsEnabled().assertTextEquals("查看导入范围")
        sheetShot("import-step1-preview-only")
        previewRange()
        preview.assertDoesNotExist()
        confirm.performScrollTo().assertIsDisplayed().assertIsEnabled().assertTextEquals("确认新增角色")
        ui.onAllNodesWithText("新增角色").onFirst().assertExists()
        ui.onAllNodesWithText("条 · 记忆",substring=true).onFirst().assertExists()
        ui.onNodeWithTag("role-archive-page").performTouchInput { swipeUp() }
        confirm.assertIsDisplayed()
        sheetShot("import-step2-confirm-only")

        ui.onNodeWithTag("backup-choose-mode").performScrollTo().performClick()
        ui.onNodeWithTag("archive-mode-replace").performClick()
        confirm.assertDoesNotExist()
        preview.performScrollTo().assertIsDisplayed().assertIsNotEnabled()
        ui.onNodeWithTag("archive-target-seed-lin").performScrollTo().performClick()
        previewRange()
        preview.assertDoesNotExist()
        confirm.performScrollTo().assertIsEnabled().assertTextEquals("确认覆盖导入")
        ui.onNodeWithTag("archive-target-seed-an").performScrollTo().performClick()
        confirm.assertDoesNotExist()
        preview.performScrollTo().assertIsDisplayed().assertIsEnabled()
    }

    @Test fun lightSheetsPreserveSelectionsAndCancelSafely() = verifySheets(false)
    @Test fun darkConfirmationsKeepPrivacyAndOverwriteDistinct() = verifySheets(true)

    private fun verifySheets(dark:Boolean) {
        show(dark=dark)
        val mode=if(dark) "dark" else "light"
        val before=vm.friends
        if(!dark) {
            ui.onNodeWithTag("backup-role-entry").performClick()
            ui.onNodeWithTag("archive-export-seed-lin").performClick().assertIsSelected()
            sheetShot("01-role-picker-light")
            ui.onNodeWithText("取消").performClick()
            ui.onNodeWithTag("backup-export-all").performClick()
            sheetShot("02-keys-choice-light")
            ui.onNodeWithTag("backup-with-keys").performClick()
            sheetShot("03-password-light")
            ui.onNodeWithTag("backup-password-ok").performClick()
            ui.onNodeWithText("密码至少 ${BackupKeySeal.MIN_PASSWORD} 位").assertIsDisplayed()
            ui.onNodeWithTag("backup-password-visibility").performClick().assertContentDescriptionEquals("隐藏密码")
            ui.onNodeWithTag("backup-password").performTextInput("test-only")
            ui.onNodeWithTag("backup-password-ok").assertIsDisplayed()
            ui.onNodeWithText("取消").performClick()
            assertTrue(saves.isEmpty())
        }
        exportAll(false)
        openUri=saves.last()
        ui.onNodeWithTag("archive-open").performScrollTo().performClick()
        returnFromPicker()
        ui.waitUntil(15000){ui.onAllNodesWithTag("archive-mode-replace").fetchSemanticsNodes().isNotEmpty()}
        if(!dark) sheetShot("04-import-mode-light")
        ui.onNodeWithTag("archive-mode-replace").performClick()
        ui.onNodeWithTag("archive-preview").performScrollTo().performClick()
        ui.waitUntil(15000){ui.onAllNodesWithTag("archive-impact").fetchSemanticsNodes().isNotEmpty()}
        val impact=ui.onNodeWithTag("archive-impact").fetchSemanticsNode().config[SemanticsProperties.Text].single().text
        if (!dark) {
            ui.onNodeWithTag("archive-import").performScrollTo().assertIsDisplayed()
            ui.captureSheet("01-backup-import-card-light")
        }
        ui.onNodeWithTag("archive-import").performScrollTo().performClick()
        ui.onNode(hasText(impact) and !hasTestTag("archive-impact")).assertIsDisplayed()
        sheetShot("05-confirm-overwrite-$mode")
        ui.onNodeWithContentDescription("关闭").performClick()
        assertEquals(before,vm.friends)
        ui.onNodeWithTag("backup-tab-diagnostics").performClick()
        ui.onNodeWithTag("backup-detailed").performScrollTo().performClick()
        ui.onNodeWithTag("backup-export-diagnostics").performScrollTo().performClick()
        ui.onNodeWithTag("confirm-detailed-export").assertIsDisplayed()
        sheetShot("06-diagnostic-export-$mode")
        ui.onNodeWithText("取消").performClick()
        assertEquals(1,saves.size)
    }

    @Test fun leavingChatReplacingRoleAndReturningDropsSavedDraftAndQuote(){
        show(navigation=true)
        val role="seed-lin"
        val oldSlot=vm.chatSlot(role)
        val turn=runBlocking {
            val ledger=ChatLedger(vm.processing.store)
            val t=ledger.begin(role,"合成引用原话","service")
            assertTrue(ledger.finish(t.id,t.attempt,"可以引用这一句"))
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main){vm.refreshChat()}
            ledger.all().single{it.id==t.id}
        }
        fun enterChat(){ui.runOnIdle{vm.open("chat",role)};ui.waitUntil(20000){ui.onAllNodesWithTag("message-input").fetchSemanticsNodes().isNotEmpty()}}
        enterChat()
        val bubble="bubble-${turn.assistantMessageId}-0"
        ui.waitUntil(20000){ui.onAllNodesWithTag(bubble,true).fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag(bubble,useUnmergedTree=true).performScrollTo().performTouchInput{longClick()}
        ui.onNodeWithTag("chat-menu-quote").performClick()
        ui.onNodeWithTag("message-input").performTextInput("覆盖前的草稿")
        ui.onNodeWithTag("chat-composer-quote").assertExists()
        ui.runOnIdle{vm.back()}
        ui.waitUntil(20000){ui.onAllNodesWithTag("message-input").fetchSemanticsNodes().isEmpty()}
        ui.runOnIdle{vm.open("role-archive")}
        ui.onNodeWithTag("backup-role-entry").performScrollTo().performClick()
        ui.onNodeWithTag("archive-export-seed-lin").performScrollTo().performClick()
        ui.onNodeWithTag("archive-export").performClick()
        waitSaved(0)
        openUri=saves.last()
        ui.onNodeWithTag("archive-open").performScrollTo().performClick()
        returnFromPicker()
        ui.waitUntil(20000){ui.onAllNodesWithTag("archive-mode-replace").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("archive-mode-replace").performClick()
        ui.onNodeWithTag("archive-target-$role").performScrollTo().performClick()
        ui.onNodeWithTag("archive-preview").performScrollTo().performClick()
        ui.waitUntil(20000){ui.onAllNodesWithTag("archive-import").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("archive-import").performScrollTo().performClick()
        ui.onNodeWithTag("archive-confirm-overwrite").performClick()
        ui.waitUntil(30000){vm.chatSlot(role)!=oldSlot}
        enterChat()
        assertEquals("",ui.onNodeWithTag("message-input").fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
        ui.onNodeWithTag("chat-composer-quote").assertDoesNotExist()
        assertEquals(0,calls.get())
    }

    @Test fun replacingOrDeletingRoleReleasesOnlyItsDraftAndAttachment(){
        show()
        val role="seed-lin"
        val other=ChatDraftState("保留的草稿")
        vm.chatDrafts["other"]=other
        val pack=runBlocking{vm.exportBackup(role,false).use{export->
            val out=java.io.ByteArrayOutputStream()
            BackupArchive.write(export.root,export.files,out)
            BackupArchive.read(out.toByteArray().inputStream())
        }}
        pack.use{
            for(replace in listOf(true,false)){
                val file=File.createTempFile("draft",".mp4",instrument.targetContext.cacheDir)
                file.writeBytes(byteArrayOf(1,2,3))
                val draft=ChatDraftState("原草稿").apply{
                    quote.value=ChatReplyQuote(1,true,"引用")
                    image.value=PendingChatImage("video/mp4",file,1,1)
                }
                vm.chatDrafts[role]=draft;vm.imagePickerRole=role
                runBlocking{
                    if(replace)vm.importBackup(vm.backup.preview(pack,"REPLACE",role),true,ChatAttemptLease())
                    else vm.deleteRole(vm.previewRoleDeletion(role),true)
                }
                assertFalse(file.exists());assertNull(vm.chatDrafts[role]);assertNull(vm.imagePickerRole)
                assertNull(draft.quote.value);assertNull(draft.image.value);assertEquals("",draft.text.value)
                assertSame(other,vm.chatDrafts["other"])
            }
        }
    }
}
