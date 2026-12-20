package app.lianxu.independent

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.graphics.luminance
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.view.KeyEvent
import android.view.inputmethod.InputMethodManager
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

/** Uses a dedicated synthetic database/vault; never touches the installed user's preferences. */
class SettingsHierarchyTest {
    @get:Rule(order=0) val fixture=MockChatFixture()
    @get:Rule(order=1) val ui=createAndroidComposeRule<LianxuActivity>()
    private val context get()=InstrumentationRegistry.getInstrumentation().targetContext
    private val namespace="directory-test-${System.nanoTime()}"
    private val vault get()=ModelVault(context,namespace)
    private val a=ModelConfig("directory-a","常用合成服务","deepseek","https://api.deepseek.com","synthetic-daily-model")
    private val b=ModelConfig("directory-b","备用合成服务","silicon-cn","https://api.siliconflow.cn/v1","synthetic-backup-model")
    private lateinit var models:ModelConfigState
    private lateinit var app:AppState
    private var originalCompact:String?=null
    private val calls=AtomicInteger()
    @Before fun setup(){
        val store=Store(context,fixture.database);originalCompact=runBlocking{store.preference("compact","__absent__")};store.close()
        vault.save(a,"synthetic-key-only");vault.save(b,"synthetic-key-only");vault.setDefault(a.id)
        ui.activityRule.scenario.onActivity {activity->
            models=ViewModelProvider(activity,object:ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST") override fun <T:ViewModel> create(modelClass:Class<T>):T = ModelConfigState(activity.application,object:ModelDirectoryClient {
                    override suspend fun request(config:ModelConfig,key:String,fetchModels:Boolean):ConfigResult {calls.incrementAndGet();error("Unexpected network request in settings navigation")}
                },namespace) as T
            })[ModelConfigState::class.java]
            app=ViewModelProvider(activity)[AppState::class.java]
        }
        ui.waitUntil(15000){models.configs.size==2&&app.ready}
        ui.onNodeWithTag("tab-2").performClick();ui.onNodeWithTag("settings-home").assertIsDisplayed()
    }
    @After fun cleanup(){
        ui.runOnIdle{if(::models.isInitialized)models.clearResult()}
        ui.activityRule.scenario.onActivity{it.requestedOrientation=ActivityInfo.SCREEN_ORIENTATION_PORTRAIT}
        if(::app.isInitialized)ui.waitUntil(10000){!app.busy}
        originalCompact?.let{original->
            val store=Store(context,fixture.database)
            if(original=="__absent__")store.writableDatabase.delete("preferences","key=?",arrayOf("compact"))
            else runBlocking{store.setPreference("compact",original)}
            store.close()
        }
        vault.list().forEach{vault.delete(it.id)};assertEquals(0,calls.get())
    }
    private fun hideKeyboard(){ui.activityRule.scenario.onActivity{activity->(activity.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(activity.window.decorView.windowToken,0);activity.window.decorView.clearFocus()};ui.waitForIdle()}
    private fun systemBack(){InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);ui.waitForIdle()}
    private fun shot208(name:String){hideKeyboard();android.os.SystemClock.sleep(350)
        val dir=File(context.getExternalFilesDir(null),"evidence-research-208").apply{mkdirs()}
        val image=InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
        try{File(dir,name).outputStream().use{assertTrue(image.compress(Bitmap.CompressFormat.PNG,100,it))}}
        finally{image.recycle()}
    }
    private fun shot(name:String){hideKeyboard();android.os.SystemClock.sleep(350)
        val dir=File(context.getExternalFilesDir(null),"evidence-unified-ui/settings").apply{mkdirs()}
        val image=InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
        val file=File(dir,"$name.png")
        try{
            file.outputStream().use{assertTrue(image.compress(Bitmap.CompressFormat.PNG,100,it))}
            if(name in setOf("01-settings-home","02-settings-purposes","03-models-chat-list","04-role-detail")){
                InstrumentationRegistry.getArguments().getString("additionalTestOutputDir")?.let{file.copyTo(File(it,file.name),overwrite=true)}
            }
        }finally{image.recycle()}
    }
    @Test fun navigationRowsStillOpenFromTheirRightEdgeAndReturn(){
        fun right(tag:String){ui.onNodeWithTag(tag).performScrollTo().assertHasClickAction().performTouchInput{click(androidx.compose.ui.geometry.Offset(width-4f,height*.5f))}}
        fun back(){InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);ui.waitForIdle()}
        shot("01-settings-home")
        right("settings-models");ui.onNodeWithTag("config-overview").assertIsDisplayed();shot("03-models-chat-list")
        right("config-edit-${b.id}");ui.onNodeWithTag("config-editor").assertIsDisplayed();back()
        back();right("settings-purposes");shot("02-settings-purposes");right("purpose-select-chat")
        ui.onNodeWithTag("purpose-clear-chat").assertIsDisplayed();back();shot("arrows-model-purposes");back()
        right("settings-memory-rules");ui.onNodeWithTag("memory-rules-page").assertIsDisplayed()
        right("rules-review-open");ui.onNodeWithTag("rules-review-sheet").assertIsDisplayed();back();shot("arrows-memory-rules");back()
        ui.onNodeWithTag("settings-home").assertIsDisplayed()
        ui.onNodeWithTag("tab-1").performClick();ui.onNodeWithTag("friend-row-seed-lin").performClick()
        right("role-inner-world-open")
        ui.waitUntil(5000){ui.onAllNodesWithTag("inner-tab-0").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("inner-tab-0").assertIsSelected()
        ui.onNodeWithTag("inner-tab-1").assertExists()
        ui.onAllNodesWithTag("inner-tab-2").assertCountEquals(0)
        back()
        right("role-memory-open")
        ui.waitUntil(5000){ui.onAllNodesWithTag("memory-browser").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("memory-browser").assertIsDisplayed();back()
        shot("04-role-detail");back();ui.onNodeWithTag("tab-2").performClick()
        right("settings-role-archive");shot("arrows-backup");right("backup-role-entry")
        ui.onNodeWithTag("archive-export").assertIsDisplayed();back()
        ui.waitUntil(5000){ui.activity.hasWindowFocus() && ui.onAllNodesWithTag("archive-export").fetchSemanticsNodes().isEmpty()}
        back()
        ui.waitUntil(5000){ui.onAllNodesWithTag("settings-home").fetchSemanticsNodes().isNotEmpty()}
        right("settings-info");ui.onNodeWithTag("settings-info-page").assertIsDisplayed();back()
        ui.onNodeWithTag("settings-home").assertIsDisplayed()
        assertEquals(a.id,vault.defaultId())
    }
    @Test fun darkDirectoryBadgesContrastWithTheirGlaze(){
        ui.activityRule.scenario.onActivity { activity->
            activity.setContent {
                LianxuTheme(dark=true) {
                    Box(Modifier.safeDrawingPadding()) { SettingsDirectory(app,models) }
                }
            }
        }
        for(icon in listOf("model","purposes","memory","tools",)){
            val node=ui.onNodeWithTag("badge-$icon",useUnmergedTree=true)
            node.performScrollTo()
            val pixels=node.captureToImage().toPixelMap()
            val ground=pixels[pixels.width/2,3].luminance()
            val brightest=(0 until pixels.width).maxOf{x->(0 until pixels.height).maxOf{y->pixels[x,y].luminance()}}
            assertTrue("$icon (${pixels.width}x${pixels.height}, ground=$ground, brightest=$brightest)",
                ground<.15f && (brightest+.05f)/(ground+.05f)>3f)
        }
    }
    @Test fun directoryHomeAndSecondaryRowsWithRealRotation(){
        ui.onNodeWithTag("settings-model-summary",useUnmergedTree=true).assertTextEquals(a.name)
        ui.onNodeWithTag("config-name").assertDoesNotExist();ui.onNodeWithTag("compact-switch").assertDoesNotExist()
        ui.onNodeWithText("紧凑列表").assertDoesNotExist();shot("01-settings-home-real-app")
        ui.onNodeWithTag("settings-display").assertDoesNotExist();ui.onNodeWithTag("settings-display-page").assertDoesNotExist()
        ui.onNodeWithText("显示与列表").assertDoesNotExist()
        ui.onNodeWithTag("compact-switch").assertDoesNotExist()
        ui.onNodeWithText("紧凑列表").assertDoesNotExist()
        val preserved=Store(context,fixture.database).let{store->try{runBlocking{store.preference("compact","__absent__")}}finally{store.close()}}
        assertEquals(originalCompact,preserved)
        ui.activityRule.scenario.onActivity{it.requestedOrientation=ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE}
        ui.waitUntil(15000){ui.activity.resources.configuration.orientation==Configuration.ORIENTATION_LANDSCAPE}
        ui.onNodeWithTag("settings-home").assertIsDisplayed();ui.onNodeWithTag("settings-display").assertDoesNotExist();ui.onNodeWithTag("compact-switch").assertDoesNotExist()
        ui.activityRule.scenario.onActivity{it.requestedOrientation=ActivityInfo.SCREEN_ORIENTATION_PORTRAIT}
        ui.waitUntil(15000){ui.activity.resources.configuration.orientation==Configuration.ORIENTATION_PORTRAIT}
        shot("03-settings-after-rotation-real-app")
        ui.onNodeWithTag("settings-info").performScrollTo().performClick();ui.onNodeWithTag("settings-info-page").assertIsDisplayed()
        ui.onNodeWithTag("settings-version").assertTextEquals(InstalledBuild.read(context).versionLabel)
        ui.onNodeWithTag("compact-switch").assertDoesNotExist();shot("04-data-version-secondary-real-app")
        ui.onNodeWithTag("settings-back").performClick();ui.onNodeWithTag("settings-home").assertIsDisplayed()
        listOf(0,3,1,2).forEach{i->ui.onNodeWithTag("tab-$i").performClick();ui.onNodeWithTag("tab-$i").assertIsSelected()}
        ui.onNodeWithTag("settings-home").assertIsDisplayed()
    }
    @Test fun compactOptionRemovedWithoutDeletingLegacyPreference(){
        Store(context,fixture.database).let{store->try{runBlocking{store.setPreference("compact","true")}}finally{store.close()}}
        ui.onNodeWithTag("settings-display").assertDoesNotExist()
        ui.onNodeWithTag("settings-info").performScrollTo().performClick()
        ui.onNodeWithTag("settings-info-page").assertIsDisplayed()
        ui.onNodeWithTag("compact-switch").assertDoesNotExist();ui.onNodeWithText("紧凑列表").assertDoesNotExist()
        ui.activityRule.scenario.onActivity{it.requestedOrientation=ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE}
        ui.waitUntil(15000){ui.activity.resources.configuration.orientation==Configuration.ORIENTATION_LANDSCAPE}
        ui.onNodeWithTag("settings-info-page").assertIsDisplayed();ui.onNodeWithTag("compact-switch").assertDoesNotExist()
        ui.activityRule.scenario.onActivity{it.requestedOrientation=ActivityInfo.SCREEN_ORIENTATION_PORTRAIT}
        ui.waitUntil(15000){ui.activity.resources.configuration.orientation==Configuration.ORIENTATION_PORTRAIT}
        shot("03-about-after-rotation-real-app")
        val preserved=Store(context,fixture.database).let{store->try{runBlocking{store.preference("compact","__absent__")}}finally{store.close()}}
        assertEquals("true",preserved)
        ui.onNodeWithContentDescription("返回设置").performClick();ui.onNodeWithTag("settings-home").assertIsDisplayed()
        shot("01-settings-home-real-app")
    }
    @Test fun modelDirectoryDefaultSummaryAndEditCancel(){
        ui.onNodeWithTag("settings-models").performTouchInput{doubleClick()}
        ui.onNodeWithTag("config-overview").assertIsDisplayed();ui.onNodeWithTag("config-editor").assertDoesNotExist()
        shot("02-model-secondary-real-app")
        ui.onNodeWithTag("config-edit-${b.id}").performClick()
        ui.onNodeWithTag("config-more").performClick()
        ui.waitUntil(5000){ui.onAllNodesWithTag("config-more-sheet").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("config-default-${b.id}").assertIsDisplayed().performClick()
        ui.waitUntil(10000){models.defaultId==b.id&&!models.saving}
        ui.onNodeWithTag("config-back").performClick();ui.onNodeWithTag("config-back").performClick()
        ui.onNodeWithTag("settings-model-summary",useUnmergedTree=true).assertTextEquals(b.name)
        ui.onNodeWithTag("settings-models").performClick();ui.onNodeWithTag("config-edit-${b.id}").performClick()
        ui.onNodeWithTag("config-name").performTextReplacement("未保存合成草稿")
        hideKeyboard();ui.onNodeWithTag("config-back").performClick();ui.onNodeWithTag("config-back").performClick()
        assertEquals(b.name,vault.list().single{it.id==b.id}.name)
        ui.onNodeWithTag("settings-model-summary",useUnmergedTree=true).assertTextEquals(b.name)
        ui.activityRule.scenario.recreate();ui.onNodeWithTag("settings-home").assertIsDisplayed()
        ui.onNodeWithTag("settings-model-summary",useUnmergedTree=true).assertTextEquals(b.name)
    }
    @Test fun repeatedDirectoryClickAndSystemBackReturnOnce(){
        ui.onNodeWithTag("settings-models").performTouchInput{doubleClick()}
        ui.onNodeWithTag("config-overview").assertIsDisplayed()
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        ui.waitForIdle();ui.onNodeWithTag("settings-home").assertIsDisplayed()
        ui.onNodeWithTag("settings-info").performScrollTo().performTouchInput{doubleClick()}
        ui.onNodeWithTag("settings-info-page").assertIsDisplayed()
        ui.onNodeWithTag("settings-back").performClick();ui.onNodeWithTag("settings-home").assertIsDisplayed()
    }
    @Test fun removingEmptyDisplayPageKeepsOtherSettingsDestinations(){
        ui.onNodeWithTag("settings-display").assertDoesNotExist()
        ui.onNodeWithTag("settings-memory-rules").performClick()
        ui.onNodeWithTag("memory-rules-page").assertIsDisplayed()
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        ui.onNodeWithTag("settings-home").assertIsDisplayed()
        ui.onNodeWithTag("settings-role-archive").performScrollTo().performClick()
        ui.onNodeWithTag("role-archive-page").assertIsDisplayed()
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        ui.onNodeWithTag("settings-home").assertIsDisplayed()
        ui.onNodeWithTag("settings-models").performScrollTo().assertIsDisplayed()
        ui.onNodeWithTag("settings-display").assertDoesNotExist()
    }

    @Test fun settingsMemoryHubEntryRoleDirectoryAndFullReturnChains(){
        val repo=app.processing
        val memoryId=runBlocking {
            val ledger=ChatLedger(repo.store)
            val turn=ledger.begin("seed-lin","明天下午三点有个面试，有点紧张","synthetic")
            check(ledger.finish(turn.id,turn.attempt,"别怕，你准备了那么久。"))
            val source=repo.sources("seed-lin").last()
            val evidence=MemoryEvidence(source.source,"user",source.user.text,source.user.text,source.user.created,source.zone)
            repo.tx { db->
                repo.saveMemory(db,StoredMemory("hub-jump","seed-lin",MemoryCategory.STATE_FACT,"设置入口跳聊校验记忆",manual=false,evidence=listOf(evidence),about=MemoryAbout.USER))
                repo.saveMemory(db,StoredMemory("hub-a","seed-lin",MemoryCategory.PREFERENCE_BOUNDARY,"喜欢清晨散步",manual=true,about=MemoryAbout.USER))
                repo.saveMemory(db,StoredMemory("hub-b","seed-lin",MemoryCategory.EXPERIENCE_MEMORY,"周末一起看展",manual=true,about=MemoryAbout.BOTH))
            }
            app.refreshProcessing()
            "hub-jump"
        }
        ui.onNodeWithTag("settings-home").assertIsDisplayed()
        ui.onNodeWithTag("settings-memory-hub").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("2 位角色").assertExists()
        shot208("01-settings-home.png")
        ui.onNodeWithTag("settings-memory-hub").performClick()
        ui.waitUntil(10000){ui.onAllNodesWithTag("settings-memory-hub-page").fetchSemanticsNodes().isNotEmpty()}
        ui.waitUntil(10000){
            ui.onAllNodesWithTag("settings-memory-role-seed-lin").fetchSemanticsNodes().isNotEmpty() &&
                ui.onAllNodesWithTag("settings-memory-role-seed-an").fetchSemanticsNodes().isNotEmpty()
        }
        ui.waitUntil(15000){ui.onAllNodesWithText("3 条记忆",substring=true).fetchSemanticsNodes().isNotEmpty()}
        ui.waitUntil(15000){app.vectorBackfillStates.value["seed-lin"]!=null}
        val vectorState=app.vectorBackfillStates.value.getValue("seed-lin")
        val vectorText=when{
            vectorState.running->"向量补建中"
            !vectorState.configured->"未配置向量"
            vectorState.indexable>0&&vectorState.indexed>=vectorState.indexable->"向量已全部建档"
            vectorState.indexable>0->"向量 ${vectorCount(vectorState.indexed)} / ${vectorCount(vectorState.indexable)}"
            else->"暂无可建档向量"
        }
        ui.waitUntil(15000){ui.onAllNodesWithText(vectorText,substring=true).fetchSemanticsNodes().isNotEmpty()}
        ui.waitUntil(15000){ui.onAllNodesWithText("还没有记下什么",substring=true).fetchSemanticsNodes().isNotEmpty()}
        shot208("02-settings-memory-roles.png")

        // 记忆详情 -> 跳回聊天 -> 返回 -> 返回角色选择页
        ui.onNodeWithTag("settings-memory-role-seed-lin").performClick()
        ui.waitUntil(10000){ui.onAllNodesWithTag("memory-hub-header").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("memory-hub-tab-list").assertIsSelected()
        ui.waitUntil(10000){ui.onAllNodesWithTag("memory-$memoryId").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("memory-$memoryId").performClick()
        ui.waitUntil(10000){ui.onAllNodesWithTag("memory-jump-chat").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("memory-jump-chat").performScrollTo().performClick()
        ui.waitUntil(15000){app.page=="chat"&&app.activeId=="seed-lin"}
        ui.waitUntil(10000){ui.onAllNodesWithTag("message-input").fetchSemanticsNodes().isNotEmpty()}
        systemBack()
        ui.waitUntil(15000){app.page=="processing-role"&&app.activeId=="seed-lin"}
        ui.waitUntil(10000){ui.onAllNodesWithTag("memory-hub-header").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("back").performClick()
        ui.waitUntil(10000){app.page=="settings-memory-hub"&&app.activeId==""}
        ui.waitUntil(10000){ui.onAllNodesWithTag("settings-memory-hub-page").fetchSemanticsNodes().isNotEmpty()}

        // 管理 -> 总结规则 -> 返回管理 -> 返回根页 -> 返回角色选择页
        ui.onNodeWithTag("settings-memory-role-seed-lin").performClick()
        ui.waitUntil(10000){ui.onAllNodesWithTag("memory-hub-header").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("memory-maintenance").performClick()
        ui.waitUntil(10000){ui.onAllNodesWithTag("memory-manage").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("memory-rules-open").performScrollTo().performClick()
        ui.waitUntil(10000){ui.onAllNodesWithTag("memory-rules-page").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("back").performClick()
        ui.waitUntil(10000){ui.onAllNodesWithTag("memory-manage").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("memory-manage").assertIsDisplayed()
        ui.onNodeWithTag("back").performClick()
        ui.waitUntil(10000){ui.onAllNodesWithTag("memory-timeline").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("memory-hub-tab-list").assertIsSelected()
        ui.onNodeWithTag("back").performClick()
        ui.waitUntil(10000){app.page=="settings-memory-hub"&&app.activeId==""}
        ui.waitUntil(10000){ui.onAllNodesWithTag("settings-memory-hub-page").fetchSemanticsNodes().isNotEmpty()}

        // 向量 -> 去配置向量模型 -> 返回向量 -> 返回角色选择页 -> 返回设置页
        ui.onNodeWithTag("settings-memory-role-seed-lin").performClick()
        ui.waitUntil(10000){ui.onAllNodesWithTag("memory-hub-header").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("memory-hub-tab-vectors").performClick()
        ui.waitUntil(10000){ui.onAllNodesWithTag("memory-vector-page").fetchSemanticsNodes().isNotEmpty()}
        ui.waitUntil(10000){ui.onAllNodesWithTag("vector-goto-config").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("vector-goto-config").performScrollTo().performClick()
        ui.waitUntil(15000){app.page=="models"}
        ui.waitUntil(15000){ui.onAllNodesWithTag("config-tab-embedding").fetchSemanticsNodes().isNotEmpty()}
        systemBack()
        ui.waitUntil(15000){app.page=="processing-role"&&app.activeId=="seed-lin"}
        ui.waitUntil(15000){ui.onAllNodesWithTag("memory-vector-page").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("back").performClick()
        ui.waitUntil(10000){app.page=="settings-memory-hub"&&app.activeId==""}
        ui.waitUntil(10000){ui.onAllNodesWithTag("settings-memory-hub-page").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("settings-back").performClick()
        ui.waitUntil(10000){app.page=="home"}
        ui.waitUntil(10000){ui.onAllNodesWithTag("settings-home").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("settings-home").assertIsDisplayed()
        assertEquals(2,app.tab)
    }

    @Test fun settingsMemoryHubEmptyRoleDirectoryAndReturn(){
        runBlocking { app.friends.toList().forEach { friend->app.deleteRole(app.previewRoleDeletion(friend.id),true) } }
        ui.waitUntil(15000){app.friends.isEmpty()}
        ui.waitUntil(10000){ui.onAllNodesWithTag("first-encounter").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("first-encounter").performClick()
        ui.waitUntil(15000){runCatching{ui.onNodeWithTag("first-encounter-enter-home").assertIsEnabled();true}.getOrDefault(false)}
        ui.onNodeWithTag("first-encounter-enter-home").performClick()
        ui.runOnIdle { app.tab=2 }
        ui.waitUntil(10000){ui.onAllNodesWithTag("settings-home").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("settings-memory-hub").performScrollTo().assertIsDisplayed()
        ui.waitUntil(10000){ui.onAllNodesWithText("暂无角色").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithText("暂无角色").assertExists()
        ui.onNodeWithTag("settings-memory-hub").performClick()
        ui.waitUntil(10000){ui.onAllNodesWithTag("settings-memory-hub-page").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("settings-memory-hub-empty").assertIsDisplayed()
        ui.onNodeWithTag("settings-memory-hub-create").assertIsDisplayed()
        ui.onNodeWithTag("settings-back").performClick()
        ui.waitUntil(10000){app.page=="home"}
        ui.waitUntil(10000){ui.onAllNodesWithTag("settings-home").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("settings-home").assertIsDisplayed()
        assertEquals(2,app.tab)
    }
}
