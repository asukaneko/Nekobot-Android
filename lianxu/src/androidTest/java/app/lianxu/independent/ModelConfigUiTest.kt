package app.lianxu.independent

import androidx.compose.ui.unit.dp
import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.view.inputmethod.InputMethodManager
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import org.junit.*
import org.junit.Assert.*
import java.io.File
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger

/** Only synthetic local state and injected responses. This suite never opens a network socket. */
class ModelConfigUiTest {
    @get:Rule(order=0) val isolated=MockChatFixture()
    @get:Rule(order=1) val ui=createAndroidComposeRule<LianxuActivity>()
    private val context get()=InstrumentationRegistry.getInstrumentation().targetContext
    private val namespace="ui-test-${System.nanoTime()}"
    private val client=ScriptedDirectory()
    private val chat=ScriptedChat()
    private lateinit var state:ModelConfigState
    private val a=ModelConfig("ui-a","日常陪伴","deepseek","https://api.deepseek.com","synthetic-chat-model")
    private val b=ModelConfig("ui-b","灵感小站","silicon-cn","https://api.siliconflow.cn/v1","synthetic-model-b")
    private val vault get()=ModelVault(context,namespace)

    private class ScriptedDirectory:ModelDirectoryClient {
        val calls=AtomicInteger(0)
        val replies=ConcurrentLinkedQueue<CompletableDeferred<ConfigResult>>()
        fun reply(result:ConfigResult)=CompletableDeferred(result).also {replies.add(it)}
        fun pending()=CompletableDeferred<ConfigResult>().also {replies.add(it)}
        override suspend fun request(config:ModelConfig,key:String,fetchModels:Boolean):ConfigResult {
            assertEquals("synthetic-key-only",key);calls.incrementAndGet()
            // Intentionally ignore cancellation to exercise a late, stale callback.
            val response=checkNotNull(replies.poll()){"No synthetic response queued"}
            return withContext(NonCancellable){response.await()}
        }
    }
    private class ScriptedChat:TextChatClient {
        val streamed=AtomicInteger(0)
        override suspend fun streamEvents(config:ModelConfig,key:String,request:TextChatRequest,onEvent:suspend(TextStreamEvent)->Unit):TextChatResult {
            streamed.incrementAndGet()
            return super.streamEvents(config,key,request,onEvent)
        }
        var expectedKey="synthetic-key-only"
        val calls=AtomicInteger(0)
        val replies=ConcurrentLinkedQueue<CompletableDeferred<TextChatResult>>()
        fun reply(result:TextChatResult)=CompletableDeferred(result).also {replies.add(it)}
        fun pending()=CompletableDeferred<TextChatResult>().also {replies.add(it)}
        override suspend fun complete(config:ModelConfig,key:String,request:TextChatRequest):TextChatResult {
            assertEquals(expectedKey,key);calls.incrementAndGet()
            // 连接测试须跟随配置的输出额度。
            assertEquals(config.outputTokens,request.outputLimit);assertTrue(request.messages.any{it.role=="user"&&it.content.contains("OK-")})
            val response=checkNotNull(replies.poll()){"No synthetic chat response queued"}
            return withContext(NonCancellable){response.await()}
        }
    }
    @Before fun setup() {
        vault.save(a,"synthetic-key-only");vault.save(b,"synthetic-key-only")
        ui.activityRule.scenario.onActivity {activity->
            state=ViewModelProvider(activity,object:ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST") override fun <T:ViewModel> create(modelClass:Class<T>):T =
                    ModelConfigState(activity.application as Application,client,namespace) as T
            })[ModelConfigState::class.java]
            state.testClient=chat
        }
        ui.waitUntil(10000){state.configs.size==2}
        ui.waitUntil(15000){ui.onAllNodesWithTag("tab-2").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("tab-2").performClick();ui.onNodeWithTag("settings-models").performClick()
    }
    @After fun cleanup(){ui.runOnIdle{state.clearResult()};vault.list().forEach {vault.delete(it.id)}
        Store(context,AppServices.databaseName).use{it.writableDatabase.delete("preferences","key LIKE ?",arrayOf("${ModelStatusStore.PREFIX}${vault.statusNamespace}:%"))}}
    private fun overview(){if(ui.onAllNodesWithTag("config-overview").fetchSemanticsNodes().isEmpty())back();ui.waitUntil(10000){ui.onAllNodesWithTag("config-overview").fetchSemanticsNodes().isNotEmpty()}}
    // 四 tab 之后概览行按设计只留「名字 / 状态 / 胶囊」，上次测试与最近调用不再单独占行，
    // 所以这里核对状态层算出来的那句话，而不是去读一个已经不存在的文本节点。
    private fun shownTest(id:String):String=ModelStatusText.test(state.tests[id],state.configs.first{it.id==id})
    private fun hideKeyboard(){ui.activityRule.scenario.onActivity {activity->
        (activity.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(activity.window.decorView.windowToken,0)
        activity.window.decorView.clearFocus()
    };ui.waitForIdle()}
    private fun shot(name:String){hideKeyboard();android.os.SystemClock.sleep(350)
        val dir=File(context.filesDir,"evidence-unified-ui/models").apply{mkdirs()}
        val bitmap=InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
        File(dir,"$name.png").outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)}
    }
    private fun edit(id:String="ui-a"){ui.onNodeWithTag("config-overview").performScrollToNode(hasTestTag("config-edit-$id"));ui.onNodeWithTag("config-edit-$id").performClick()}
    @Test fun settingsPurposesPersistsReviewSelectionAndReturnsHome(){
        ui.onNodeWithTag("config-open-purposes").assertDoesNotExist()
        back()
        val opener=ui.onNodeWithTag("settings-purposes")
        opener.performScrollTo().performClick()
        opener.assertDoesNotExist()
        ui.onNodeWithTag("purpose-select-aux-vision").assertDoesNotExist()
        ui.onNodeWithTag("purpose-select-memory").performScrollTo().assertTextContains("沿用聊天模型")
        val review=ui.onNodeWithTag("purpose-select-review")
        review.performScrollTo().assertTextContains("沿用聊天模型").performClick()
        ui.onNodeWithTag("purpose-option-review-${b.id}").performClick()
        ui.waitUntil(10000){!state.busy && state.purposes[ModelPurpose.REVIEW]==b.id}
        back()
        ui.onNodeWithTag("settings-home").assertIsDisplayed()
        opener.performScrollTo().performClick()
        review.performScrollTo().assertTextContains(b.modelId,substring=true)
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
        opener.assertIsDisplayed()
        assertEquals(b.id,vault.purposeId(ModelPurpose.REVIEW))
        assertEquals(0,client.calls.get())
    }
    @Test fun inlineChatSelectionPersistsWithoutProbing() {
        fun assertSelected(current: ModelConfig, other: ModelConfig) {
            ui.onNodeWithTag("config-current-chat-${current.id}").assertHasNoClickAction()
            ui.onNodeWithTag("config-use-chat-${current.id}").assertDoesNotExist()
            ui.onNodeWithTag("config-current-chat-${other.id}").assertDoesNotExist()
            ui.onNodeWithTag("config-use-chat-${other.id}").assertHasClickAction().assertTextContains("使用").assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
            ui.onAllNodesWithText("• 使用中").assertCountEquals(1)
            assertEquals(current.id, vault.purposeId(ModelPurpose.CHAT))
        }
        fun select(config: ModelConfig) {
            val tag = "config-use-chat-${config.id}"
            ui.onNodeWithTag("config-overview").performScrollToNode(hasTestTag(tag))
            ui.onNodeWithTag(tag).performClick()
            ui.waitUntil(10000) { state.defaultId == config.id && !state.busy }
        }
        val otherPurposes = ModelPurpose.entries.filter { it != ModelPurpose.CHAT }
        val previous = otherPurposes.associateWith(vault::purposeId)
        assertTrue(vault.defaultId().isEmpty())
        ui.onAllNodesWithText("• 使用中").assertCountEquals(0)
        select(a)
        assertSelected(a, b)
        select(b)
        assertSelected(b, a)
        assertEquals(0, client.calls.get())
        assertEquals(0, chat.calls.get())
        edit(a.id)
        ui.onNodeWithTag("config-default-${a.id}").performScrollTo().assertIsEnabled()
        back()
        back()
        ui.onNodeWithTag("settings-models").performClick()
        overview()
        assertSelected(b, a)
        assertEquals(previous, otherPurposes.associateWith(vault::purposeId))
    }

    @Test fun savedKeyIsMaskedAndEyeToggles(){
        edit()
        ui.waitUntil(10000){ui.onNodeWithTag("config-key").fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.InputText].text=="synthetic-key-only"}
        ui.onNodeWithTag("config-key").assert(SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsProperties.Password))
        captureUpgradeScreen("model-editor")
        ui.onNodeWithTag("config-key-reveal").assertContentDescriptionEquals("显示密钥").performClick()
        ui.onNodeWithTag("config-key").assert(SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.EditableText,androidx.compose.ui.text.AnnotatedString("synthetic-key-only")))
        ui.onNodeWithTag("config-key-reveal").assertContentDescriptionEquals("隐藏密钥").performClick()
        ui.onNodeWithTag("config-key").assert(SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsProperties.Password))
    }
    private fun back(){hideKeyboard();ui.onNodeWithTag("config-back").performClick()}
    private fun waitSaved(count:Int){ui.waitUntil(10000){runCatching{vault.list().size==count}.getOrDefault(false)};ui.waitUntil(10000){!state.saving}}

    @Test fun knownModelSuggestionsOnlyChangeSavedConfigAfterExplicitApplyAndSave(){
        val c=ModelConfig("budget-known","合成预算","mimo","https://api.xiaomimimo.com/v1","mimo-v2.6-pro",65536,3333)
        vault.save(c,"synthetic-key-only");ui.runOnIdle{state.refresh()};ui.waitUntil(10000){state.configs.any{it.id==c.id}}
        edit(c.id);ui.onNodeWithTag("config-advanced").performScrollTo().performClick()
        ui.onNodeWithTag("config-context").performScrollTo().assertTextContains("65536",substring=true)
        ui.onNodeWithTag("config-output").performScrollTo().assertTextContains("3333",substring=true)
        ui.onNodeWithTag("config-memory-output").performScrollTo().assertTextContains("3333",substring=true)
        ui.onNodeWithTag("config-budget-apply").performScrollTo().performClick()
        ui.onNodeWithTag("config-output").performScrollTo().assertTextContains("65536",substring=true)
        ui.onNodeWithTag("config-memory-output").performScrollTo().assertTextContains("32768",substring=true)
        assertEquals(c,vault.list().single{it.id==c.id});back()
        assertEquals(c,vault.list().single{it.id==c.id})
        edit(c.id);ui.onNodeWithTag("config-advanced").performScrollTo().performClick()
        ui.onNodeWithTag("config-budget-apply").performScrollTo().performClick();ui.onNodeWithTag("config-save").performClick();waitSaved(3)
        val saved=vault.list().single{it.id==c.id}
        assertEquals(1000000,saved.contextTokens);assertEquals(65536,saved.outputTokens);assertEquals(32768,saved.memoryOutputTokens);assertEquals(0,client.calls.get())
    }
    @Test fun newModelDefaultsRespectManualBudgetsAndNextNewDraftStartsClean(){
        ui.onNodeWithTag("config-add-chat").performScrollTo().performClick();ui.onNodeWithTag("provider-search").performTextInput("mimo");ui.onNodeWithTag("provider-mimo").performClick()
        ui.onNodeWithTag("config-model").performScrollTo().performTextInput("mimo-v2.6-pro");hideKeyboard()
        ui.onNodeWithTag("config-advanced").performScrollTo().performClick()
        ui.onNodeWithTag("config-context").performScrollTo().assertTextContains("1000000",substring=true)
        ui.onNodeWithTag("config-output").performScrollTo().performTextReplacement("7777");hideKeyboard()
        ui.onNodeWithTag("config-model").performScrollTo().performTextReplacement("unknown-manual-model");hideKeyboard()
        ui.onNodeWithTag("config-output").performScrollTo().assertTextContains("7777",substring=true)
        ui.onNodeWithTag("config-budget-unknown").performScrollTo().assertExists();ui.onNodeWithTag("config-budget-apply").assertDoesNotExist()
        back();ui.onNodeWithTag("config-add-chat").performScrollTo().performClick();ui.onNodeWithTag("provider-search").performTextInput("mimo");ui.onNodeWithTag("provider-mimo").performClick()
        ui.onNodeWithTag("config-advanced").performScrollTo().performClick()
        ui.onNodeWithTag("config-context").performScrollTo().assertTextContains("1048576",substring=true)
        ui.onNodeWithTag("config-output").performScrollTo().assertTextContains("65536",substring=true)
        assertEquals(2,vault.list().size);assertEquals(0,client.calls.get())
    }
    @Test fun layeredCrudValidationKeyboardAndRecreation(){
        ui.onNodeWithTag("config-overview").performScrollToNode(hasTestTag("config-edit-ui-a"))
        assertEquals("未测试",shownTest("ui-a"))
        shot("01-overview-real-app")
        ui.onNodeWithTag("config-add-chat").performScrollTo().performClick();shot("02-providers-real-app")
        ui.onNodeWithTag("provider-search").performTextInput("xiaomi")
        ui.onNodeWithTag("provider-mimo").assertIsDisplayed()
        ui.onNodeWithTag("provider-deepseek").assertDoesNotExist()
        ui.onNodeWithTag("provider-search").performTextReplacement("DeepSeek")
        ui.onNodeWithTag("provider-deepseek").performClick()
        val originalEpoch=AppMutationGate.epoch()
        ui.onNodeWithTag("config-save").performClick()
        ui.onNodeWithTag("config-status").assertTextContains("API Key",substring=true)
        assertEquals(originalEpoch,AppMutationGate.epoch())
        ui.onNodeWithTag("config-name").performTextReplacement("旅行随记")
        ui.onNodeWithTag("config-key").performTextReplacement("synthetic-key-only")
        ui.onNodeWithTag("config-model").performScrollTo().performTextInput("synthetic-new-model")
        // IME must leave the focused field and the fixed header save action visible.
        ui.onNodeWithTag("config-model").assertIsDisplayed();ui.onNodeWithTag("config-save").assertIsDisplayed();ui.onNodeWithContentDescription("保存配置").assertHasClickAction()
        hideKeyboard();ui.onNodeWithTag("config-advanced").performScrollTo().performClick()
        ui.onNodeWithTag("config-url").performScrollTo().performTextReplacement("http://example.invalid/v1")
        hideKeyboard();ui.onNodeWithTag("config-save").performClick()
        ui.onNodeWithTag("config-status").performScrollTo().assertTextContains("HTTPS",substring=true)
        ui.onNodeWithTag("config-url").performScrollTo().performTextReplacement("https://example.invalid/v1")
        hideKeyboard();ui.onNodeWithTag("config-advanced").performScrollTo().performClick()
        ui.onNodeWithTag("config-key").performScrollTo().performTextReplacement("synthetic-key-only");hideKeyboard()
        ui.onNodeWithTag("config-name").performScrollTo();shot("03-editor-masked-real-app")
        ui.onNodeWithTag("config-save").performTouchInput{doubleClick()}
        waitSaved(3);assertEquals(0,client.calls.get())
        val saved=vault.list().single{it.name=="旅行随记"}
        ui.onNodeWithTag("config-overview").performScrollToNode(hasTestTag("config-edit-${saved.id}"))
        assertEquals("未测试",shownTest(saved.id))
        edit(saved.id)
        ui.onNodeWithTag("config-default-${saved.id}").performScrollTo().performClick()
        ui.waitUntil(10000){vault.defaultId()==saved.id&&!state.saving}
        ui.onNodeWithTag("config-name").performScrollTo().performTextReplacement("旅行随记·编辑")
        hideKeyboard();ui.onNodeWithTag("config-save").performClick();waitSaved(3)
        assertEquals("旅行随记·编辑",vault.list().single{it.id==saved.id}.name)
        ui.activityRule.scenario.recreate()
        ui.waitUntil(10000){ui.onAllNodesWithTag("config-overview").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("config-overview").performScrollToNode(hasText("旅行随记·编辑"));ui.onNodeWithText("旅行随记·编辑").assertExists()
        assertEquals("synthetic-key-only",vault.secret(saved.id));assertEquals(saved.id,vault.defaultId())
        edit(saved.id);ui.onNodeWithTag("config-delete-${saved.id}").performScrollTo().performClick()
        ui.onNodeWithText("取消").performClick();assertTrue(vault.hasKey(saved.id))
        ui.onNodeWithTag("config-delete-${saved.id}").performClick();ui.onNodeWithText("确认删除").performClick()
        waitSaved(2);assertFalse(vault.hasKey(saved.id));assertEquals(0,client.calls.get())
    }

    @Test fun activeProbeRetryModelFetchAndLeavingIgnoreLateResults(){
        edit();chat.reply(TextChatResult.Failure(ChatFailure.UNAUTHORIZED,401))
        ui.onNodeWithTag("config-test").performScrollTo().performClick()
        ui.waitUntil(10000){state.probe.phase==ProbePhase.FAILED}
        ui.onNodeWithTag("config-probe-inline").assertTextContains("401",substring=true)
        assertEquals(1,chat.streamed.get())
        assertFalse(state.probe.text.contains("synthetic-key"));shot("04-readable-failure-real-app")
        chat.reply(TextChatResult.Success("OK-4f2a"))
        ui.onNodeWithTag("config-test").performClick()
        ui.waitUntil(10000){state.probe.phase==ProbePhase.REACHABLE}
        ui.onNodeWithTag("config-probe-inline").assertTextContains("模型已回话",substring=true)
        ui.onNodeWithText("● 已连通").assertExists()
        ui.onNodeWithTag("config-probe-inline").assertTextContains("ms",substring=true).performScrollTo()
        ui.onNodeWithTag("config-test-note").performScrollTo().assertIsDisplayed()
        shot("polish-connected")
        client.reply(ConfigResult.Success(listOf("synthetic-selected-model")))
        ui.onNodeWithTag("config-fetch").performScrollTo().performClick()
        ui.waitUntil(10000){state.models.isNotEmpty()}
        ui.onNodeWithText("synthetic-selected-model").performScrollTo().performClick()
        ui.onNodeWithTag("config-model").assertTextContains("synthetic-selected-model",substring=true)
        ui.onNodeWithTag("config-probe-inline").assertTextEquals("未测试")
        val late=chat.pending();val before=chat.calls.get()
        ui.onNodeWithTag("config-test").performScrollTo().performTouchInput{doubleClick()}
        ui.waitUntil(10000){chat.calls.get()==before+1}
        ui.onNodeWithTag("config-test").assertIsNotEnabled();back()
        edit("ui-b");chat.reply(TextChatResult.Success("OK-77be"))
        ui.onNodeWithTag("config-test").performScrollTo().performClick()
        ui.waitUntil(10000){state.probe.phase==ProbePhase.REACHABLE}
        late.complete(TextChatResult.Failure(ChatFailure.NETWORK))
        ui.waitForIdle();assertEquals(ProbePhase.REACHABLE,state.probe.phase);assertFalse(state.testing)
        // 2026-11-02 (小星): the overview no longer says "可达"; it names the last test time, the tested model and the result.
        back();ui.waitUntil(10000){state.tests.containsKey("ui-b")}
        assertTrue(shownTest("ui-b").contains("上次测试"));assertTrue(shownTest("ui-b").contains("synthetic-model-b"))
        assertTrue(shownTest("ui-b").contains("成功"))
        assertEquals("synthetic-chat-model",vault.list().single{it.id==a.id}.modelId)
    }

    @Test fun overviewShowsLastTestAndResetsToUntestedWhenModelOrKeyChanges(){
        fun light()=ui.onNodeWithTag("chat-connection-light",useUnmergedTree=true)
        light().assertDoesNotExist()
        edit("ui-b")
        ui.onNodeWithTag("reply-mode-stream").performScrollTo().assertIsSelected()
        ui.onNodeWithTag("reply-mode-complete").performClick()
        ui.onNodeWithTag("config-save").performClick()
        ui.waitUntil(10000){!vault.list().single{it.id=="ui-b"}.streamReplies && !state.saving}
        edit("ui-b");ui.onNodeWithTag("reply-mode-complete").performScrollTo().assertIsSelected()
        shot("reply-mode-editor")
        chat.reply(TextChatResult.Failure(ChatFailure.UNAUTHORIZED,401))
        ui.onNodeWithTag("config-test").performScrollTo().performClick();ui.waitUntil(10000){state.probe.phase==ProbePhase.FAILED}
        assertEquals(0,chat.streamed.get())
        back();ui.waitUntil(10000){state.tests.containsKey("ui-b")}
        light().assertDoesNotExist()
        assertTrue(shownTest("ui-b").contains("synthetic-model-b · 失败："));assertTrue(shownTest("ui-b").contains("401"))
        edit("ui-b");chat.reply(TextChatResult.Success("OK-11a0"))
        ui.onNodeWithTag("config-test").performScrollTo().performClick();ui.waitUntil(10000){state.probe.phase==ProbePhase.REACHABLE}
        back();assertTrue(shownTest("ui-b").contains("上次测试："));assertTrue(shownTest("ui-b").contains("synthetic-model-b · 成功"));shot("05-overview-last-test")
        light().assertExists()
        assertEquals("未测试",shownTest("ui-a"))
        edit("ui-b");ui.onNodeWithTag("config-model").performScrollTo().performTextReplacement("synthetic-model-c");hideKeyboard()
        ui.onNodeWithTag("config-save").performClick();ui.waitUntil(10000){vault.list().single{it.id=="ui-b"}.modelId=="synthetic-model-c"&&!state.saving}
        overview();light().assertDoesNotExist();assertEquals("未测试",shownTest("ui-b"));shot("06-overview-reset-after-model-change")
        edit("ui-b");chat.reply(TextChatResult.Success("OK-22c1"))
        ui.onNodeWithTag("config-test").performScrollTo().performClick();ui.waitUntil(10000){state.probe.phase==ProbePhase.REACHABLE}
        back();assertTrue(shownTest("ui-b").contains("synthetic-model-c · 成功"))
        edit("ui-b");ui.onNodeWithTag("config-key").performScrollTo().performTextReplacement("synthetic-key-rotated");hideKeyboard()
        ui.onNodeWithTag("config-save").performClick();ui.waitUntil(10000){vault.secret("ui-b")=="synthetic-key-rotated"&&!state.saving}
        overview();light().assertDoesNotExist();assertEquals("未测试",shownTest("ui-b"))
        chat.expectedKey="synthetic-key-rotated"
        edit("ui-b");chat.reply(TextChatResult.Success("OK-33d2"))
        ui.onNodeWithTag("config-test").performScrollTo().performClick()
        ui.waitUntil(10000){state.probe.phase==ProbePhase.REACHABLE}
        back();light().assertExists();edit("ui-b")
        ui.onNodeWithTag("config-advanced").performScrollTo().performClick()
        ui.onNodeWithTag("config-url").performScrollTo().performTextReplacement("https://other.example.invalid/v1")
        ui.onNodeWithTag("config-key").performScrollTo().performTextReplacement("synthetic-key-rotated")
        hideKeyboard();ui.onNodeWithTag("config-save").performClick()
        ui.waitUntil(10000){vault.list().single{it.id=="ui-b"}.baseUrl.contains("other.example") && !state.saving}
        overview();light().assertDoesNotExist()
        assertEquals(4,chat.calls.get())
    }
    @Test fun overviewShowsTheLatestRealCallResult(){
        kotlinx.coroutines.runBlocking{
            val status=ModelStatusStore(Store(context,AppServices.databaseName),vault.statusNamespace)
            repeat(3){status.recordCall("ui-a","总结",false,MemoryRepairFeedback.reason("SUMMARY_TIMEOUT"))}
            status.recordCall("ui-b","聊天",true,"")
        }
        ui.runOnIdle{state.refresh()};ui.waitUntil(10000){state.calls.size==2}
        ui.runOnIdle{state.refresh()};ui.waitUntil(10000){state.calls.size==2}
        assertEquals("最近 3 次总结失败：超时",ModelStatusText.calls(state.calls["ui-a"]))
        assertTrue(ModelStatusText.calls(state.calls["ui-b"]).contains("最近一次真实调用结果：聊天成功"))
        shot("07-overview-recent-calls")
        assertEquals(0,client.calls.get())
    }
    @Test fun addEmbeddingFetchSelectAndBackgroundKeepsUnsavedDraftUntilSave(){
        val beforePurposes=vault.backup(false).second
        var embeddingCalls=0
        state.embeddingClient=object:MemoryEmbeddingClient{override suspend fun embed(credential:ModelCredential,texts:List<String>,timeout:Int):List<DoubleArray>{assertEquals(listOf("向量连接测试"),texts);assertEquals("BAAI/bge-m3",credential.config.modelId);embeddingCalls++;return listOf(doubleArrayOf(1.0,0.0,0.0,0.0))}}
        ui.onNodeWithTag("config-tab-embedding").performClick()
        ui.onNodeWithTag("config-add-embedding").performScrollTo().performClick()
        ui.onNodeWithTag("provider-silicon-cn").performClick()
        ui.onNodeWithTag("config-name").performTextReplacement("合成向量草稿")
        ui.onNodeWithTag("config-key").performTextReplacement("synthetic-key-only");hideKeyboard()
        client.reply(ConfigResult.Success(listOf("BAAI/bge-m3","synthetic-chat")))
        ui.onNodeWithTag("config-fetch").performScrollTo().performClick()
        ui.waitUntil(10000){state.models.size==2}
        ui.onNodeWithText("synthetic-chat").assertDoesNotExist()
        ui.onNodeWithTag("model-search").performScrollTo().performTextInput("bge");hideKeyboard()
        // The model list scrolls inside the editor's outer scroll area. Bring both into view.
        ui.onNodeWithTag("model-options").performScrollTo()
        ui.onNodeWithText("BAAI/bge-m3").performScrollTo().assertIsDisplayed().performClick()
        ui.onNodeWithTag("config-model").performScrollTo().assertTextContains("BAAI/bge-m3",substring=true)
        ui.onNodeWithTag("config-advanced").performScrollTo().performClick()
        ui.onNodeWithTag("config-url").performScrollTo().assertTextContains("https://api.siliconflow.cn/v1",substring=true)
        ui.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED)
        ui.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
        ui.onNodeWithTag("config-key").performScrollTo().assert(SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.InputText,androidx.compose.ui.text.AnnotatedString("synthetic-key-only")))
        ui.onNodeWithTag("config-name").assertTextContains("合成向量草稿",substring=true)
        ui.onNodeWithTag("config-model").assertTextContains("BAAI/bge-m3",substring=true)
        ui.onNodeWithTag("config-url").performScrollTo().assertTextContains("https://api.siliconflow.cn/v1",substring=true)
        shot("08-embedding-draft-after-background")
        assertEquals(2,vault.list().size)
        ui.onNodeWithTag("config-test").performScrollTo().performClick()
        ui.waitUntil(10000){state.probe.phase==ProbePhase.REACHABLE}
        ui.onNodeWithTag("config-probe-inline").assertTextContains("4 维",substring=true)
        assertEquals(1,embeddingCalls)
        ui.onNodeWithTag("config-save").performClick();waitSaved(3)
        val saved=vault.list().single{it.name=="合成向量草稿"}
        assertEquals("BAAI/bge-m3",saved.modelId)
        assertEquals(beforePurposes[ModelPurpose.CHAT],vault.purposeId(ModelPurpose.CHAT))
        assertEquals(beforePurposes[ModelPurpose.MEMORY],vault.purposeId(ModelPurpose.MEMORY))
        assertEquals(saved.id,vault.purposeId(ModelPurpose.EMBEDDING))
        assertEquals(1,client.calls.get())
    }
    @Test fun backgroundCancelsActiveProbeAndLateFailureCannotRestoreIt(){
        edit();val late=chat.pending()
        ui.onNodeWithTag("config-test").performScrollTo().performClick()
        ui.waitUntil(10000){chat.calls.get()==1}
        ui.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED)
        ui.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
        late.complete(TextChatResult.Failure(ChatFailure.NETWORK))
        ui.waitForIdle();assertEquals(ProbePhase.UNTESTED,state.probe.phase);assertFalse(state.testing)
        assertEquals(0,state.connections.size)
    }
    @Test fun fetchKeepsCurrentModelSearchAndSelectionOnlyChangesDraftUntilSave(){
        edit();client.reply(ConfigResult.Success(listOf(a.modelId,"synthetic-fast","synthetic-pro")))
        ui.onNodeWithTag("config-fetch").performScrollTo().performClick()
        ui.waitUntil(10000){state.models.size==3}
        ui.onNodeWithTag("config-model").assertTextContains(a.modelId,substring=true)
        assertEquals(a.modelId,vault.list().single{it.id==a.id}.modelId)
        ui.onNodeWithTag("model-search").performScrollTo().performTextInput("missing")
        hideKeyboard();ui.onNodeWithTag("model-options-empty").assertExists();assertEquals(1,client.calls.get())
        ui.onNodeWithTag("model-search").performTextReplacement("fast");hideKeyboard()
        shot("06-model-list-current-unchanged-real-app")
        ui.onNodeWithTag("model-options").performScrollToNode(hasText("synthetic-fast"))
        ui.onNodeWithText("synthetic-fast").performClick()
        ui.onNodeWithTag("config-model").performScrollTo().assertTextContains("synthetic-fast",substring=true)
        assertEquals(a.modelId,vault.list().single{it.id==a.id}.modelId)
        ui.onNodeWithTag("config-save").performClick();waitSaved(2)
        assertEquals("synthetic-fast",vault.list().single{it.id==a.id}.modelId);assertEquals(1,client.calls.get())
    }
    @Test fun repeatedFetchClicksCancelAndLateSuccessDoNotReplaceDraft(){
        edit();val late=client.pending()
        ui.onNodeWithTag("config-fetch").performScrollTo().performTouchInput{doubleClick()}
        ui.waitUntil(10000){client.calls.get()==1};assertTrue(state.fetching)
        ui.onNodeWithTag("config-fetch").assertIsNotEnabled();ui.onNodeWithTag("config-save").assertIsNotEnabled()
        shot("07-model-list-loading-real-app")
        ui.onNodeWithTag("config-fetch-cancel").performClick();assertFalse(state.fetching)
        late.complete(ConfigResult.Success(listOf("stale-model")))
        ui.waitForIdle();ui.onNodeWithTag("model-options").assertDoesNotExist()
        ui.onNodeWithTag("config-model").assertTextContains(a.modelId,substring=true)
        assertEquals(a.modelId,vault.list().single{it.id==a.id}.modelId)
        client.reply(ConfigResult.Failure(ConfigError.FORBIDDEN,403))
        ui.onNodeWithTag("config-fetch").performClick();ui.waitUntil(10000){state.statusError}
        ui.onNodeWithTag("config-status").performScrollTo().assertTextContains("403",substring=true)
        shot("08-model-list-error-real-app")
        client.reply(ConfigResult.Success());ui.onNodeWithTag("config-fetch").performScrollTo().performClick()
        ui.waitUntil(10000){!state.testing&&state.status.contains("目录为空")}
        ui.onNodeWithTag("config-model").assertTextContains(a.modelId,substring=true)
    }
    @Test fun addressOrProviderChangeInvalidatesFetchAndCannotReuseSavedKey(){
        edit();val late=client.pending()
        ui.onNodeWithTag("config-key").performTextReplacement("synthetic-key-only");hideKeyboard()
        ui.onNodeWithTag("config-fetch").performScrollTo().performClick();ui.waitUntil(10000){client.calls.get()==1}
        ui.onNodeWithTag("config-advanced").performScrollTo().performClick()
        ui.onNodeWithTag("config-url").performScrollTo().performTextReplacement("https://changed.invalid/v1")
        hideKeyboard();assertFalse(state.testing)
        ui.onNodeWithTag("config-key").performScrollTo().assert(SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.EditableText,androidx.compose.ui.text.AnnotatedString("")))
        late.complete(ConfigResult.Success(listOf("stale-endpoint-model")));ui.waitForIdle()
        ui.onNodeWithTag("config-fetch").performScrollTo().performClick()
        ui.waitUntil(10000){!state.testing&&state.statusError};assertEquals(1,client.calls.get())
        ui.onNodeWithTag("config-status").performScrollTo().assertTextContains("重新输入",substring=true)
        ui.onNodeWithTag("provider-picker").performScrollTo().performClick()
        ui.onNodeWithTag("provider-search").performTextReplacement("mimo");ui.onNodeWithTag("provider-mimo").performClick()
        ui.onNodeWithTag("config-key").performTextReplacement("synthetic-key-only");hideKeyboard()
        val oldProvider=client.pending();ui.onNodeWithTag("config-fetch").performScrollTo().performClick()
        ui.waitUntil(10000){client.calls.get()==2}
        ui.onNodeWithTag("provider-picker").performScrollTo().performClick()
        ui.onNodeWithTag("provider-search").performTextReplacement("minimax-intl");ui.onNodeWithTag("provider-minimax-intl").performClick()
        oldProvider.complete(ConfigResult.Success(listOf("stale-provider-model")));ui.waitForIdle()
        ui.onNodeWithTag("model-options").assertDoesNotExist();assertFalse(state.testing)
        ui.onNodeWithTag("config-model").assert(SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.EditableText,androidx.compose.ui.text.AnnotatedString("")))
        ui.onNodeWithTag("config-fetch").performScrollTo().performClick();ui.waitUntil(10000){!state.testing&&state.statusError}
        assertEquals(2,client.calls.get());assertEquals(a,vault.list().single{it.id==a.id})
    }
}
