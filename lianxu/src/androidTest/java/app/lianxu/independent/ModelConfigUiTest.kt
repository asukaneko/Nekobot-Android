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
        runCatching{context.getSharedPreferences(ModelCatalogStore.prefsName(namespace),Context.MODE_PRIVATE).edit().clear().commit()}
        ModelCatalogCache.resetForTest()
        Store(context,AppServices.databaseName).use{it.writableDatabase.delete("preferences","key LIKE ?",arrayOf("${ModelStatusStore.PREFIX}${vault.statusNamespace}:%"))}}
    private fun overview(){if(ui.onAllNodesWithTag("config-overview").fetchSemanticsNodes().isEmpty())back();ui.waitUntil(10000){ui.onAllNodesWithTag("config-overview").fetchSemanticsNodes().isNotEmpty()}}
    // 上次测试与最近调用没有单独占行，直接核对状态层的文案。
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
    private fun screen(name:String){hideKeyboard();android.os.SystemClock.sleep(350);ui.waitForIdle()
        val bitmap=InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
        try{
            val dir=File(context.getExternalFilesDir(null),"research-211-evidence").apply{mkdirs()}
            File(dir,"$name.png").outputStream().use{assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG,100,it))}
        }finally{bitmap.recycle()}
    }
    private fun edit(id:String="ui-a"){ui.onNodeWithTag("config-overview").performScrollToNode(hasTestTag("config-edit-$id"));ui.onNodeWithTag("config-edit-$id").performClick()}
    private fun editThinkingConfig(provider: String, model: String, savedMode: String = "default") {
        val config = ModelConfig("thinking-fixture", "合成推理设置", provider, ProviderPresets.get(provider).base.ifEmpty { "https://example.invalid/v1" },
            model, contextTokens = 128000, outputTokens = 8192, thinkingMode = savedMode)
        vault.save(config, "synthetic-key-only")
        ui.runOnIdle { state.refresh() }
        ui.waitUntil(10000) { state.configs.any { it.id == config.id } }
        edit(config.id)
    }

    private fun thinkingShot(name: String) {
        if (InstrumentationRegistry.getArguments().getString("thinkingShots") == "true") shot(name)
    }

    @Test fun openDesignMiMoShowsStaticExplanationAndLegacySelection() {
        editThinkingConfig("opendesign-go", "mimo-v2.6-pro", "on")
        ui.onNodeWithTag("thinking-picker").performScrollTo().assertHasNoClickAction()
        // 单档位模型不渲染分段滑轨或下拉箭头，直接摊开两栏与协议模板，不再藏进自定义开关。
        ui.onNodeWithTag("thinking-default").assertDoesNotExist()
        ui.onNodeWithTag("thinking-off").assertDoesNotExist()
        ui.onNodeWithTag("thinking-on").assertDoesNotExist()
        ui.onNodeWithTag("thinking-picker-arrow", useUnmergedTree = true).assertDoesNotExist()
        ui.onNodeWithTag("thinking-custom-toggle").assertDoesNotExist()
        ui.onNodeWithTag("thinking-field").assertExists()
        ui.onNodeWithTag("thinking-value").assertExists()
        ui.onNodeWithTag("thinking-tpl-effort").assertExists()
        ui.onNodeWithTag("thinking-tpl-enable").assertExists()
        ui.onNodeWithTag("thinking-tpl-thinking").assertExists()
        ui.onNodeWithTag("thinking-note").assertDoesNotExist()
        ui.onNodeWithTag("thinking-info").performScrollTo().assertHasClickAction().performClick()
        ui.onNodeWithTag("thinking-note").performScrollTo().assertTextContains("原档位不适用", substring = true)
        ui.onNodeWithTag("thinking-note").assertTextContains("未提供推理强度调节", substring = true)
        ui.onNodeWithTag("config-save").performClick()
        ui.waitUntil(10000) { state.configs.any { it.id == "thinking-fixture" && it.thinkingMode == "default" } && !state.saving }
        edit("thinking-fixture")
        ui.onNodeWithTag("thinking-field").assertExists()
        ui.onNodeWithTag("thinking-note").assertDoesNotExist()
        ui.onNodeWithTag("thinking-info").performScrollTo().performClick()
        ui.onNodeWithTag("thinking-note").performScrollTo().assertTextEquals(
            "该模型在此接口未提供推理强度调节，请求里不写思考参数，使用服务默认。")
        thinkingShot("opendesign-mimo-default")
        assertEquals(0, client.calls.get() + chat.calls.get())
    }

    @Test fun openDesignMiniMaxHasMediumAndResetsOnlyForARealModelChange() {
        editThinkingConfig("opendesign-go", "minimax-m4", "high")
        val picker = ui.onNodeWithTag("thinking-picker")
        picker.performScrollTo()
        ui.onNodeWithTag("thinking-default").assertTextEquals("默认")
        ui.onNodeWithTag("thinking-low").assertTextEquals("低")
        ui.onNodeWithTag("thinking-medium").assertTextEquals("中").assertIsDisplayed()
        ui.onNodeWithTag("thinking-high").assertTextEquals("高").assertIsSelected()
        ui.onNodeWithTag("thinking-max").assertTextEquals("Max")
        ui.onNodeWithTag("thinking-off").assertDoesNotExist()
        ui.onNodeWithTag("thinking-picker-arrow", useUnmergedTree = true).assertDoesNotExist()
        thinkingShot("opendesign-minimax-rail")
        ui.onNodeWithTag("thinking-medium").performClick()
        ui.onNodeWithTag("thinking-medium").assertIsSelected()
        ui.onNodeWithTag("thinking-info").performClick()
        ui.onNodeWithTag("thinking-note").performScrollTo().assertTextEquals("会发送 reasoning_effort=medium。")
        thinkingShot("opendesign-minimax-medium")
        ui.onNodeWithTag("config-name").performScrollTo()
        val titleBounds = ui.onNodeWithTag("config-name").fetchSemanticsNode().boundsInRoot
        val providerBounds = ui.onNodeWithTag("provider-picker").fetchSemanticsNode().boundsInRoot
        assertTrue("配置名称应置顶在服务商行上方", titleBounds.bottom <= providerBounds.top + 1f)
        ui.onNodeWithTag("provider-picker").assertTextContains("OpenDesign Go · OpenAI Chat Completions", substring = true)
        ui.onNodeWithText("更换 ›").assertExists()
        screen("02-model-editor-top")
        screen("04-model-editor-hero-top")
        val model = ui.onNodeWithTag("config-model")
        model.performScrollTo().performTextReplacement("minimax-m4 ")
        hideKeyboard()
        picker.performScrollTo()
        ui.onNodeWithTag("thinking-medium").assertIsSelected()
        ui.onNodeWithTag("config-url").performScrollTo().performTextReplacement("https://amr-link.open-design.ai/v1/")
        hideKeyboard()
        picker.performScrollTo()
        ui.onNodeWithTag("thinking-medium").assertIsSelected()
        model.performScrollTo().performTextReplacement("glm-5.4")
        hideKeyboard()
        picker.performScrollTo()
        ui.onNodeWithTag("thinking-default").assertIsSelected()
        ui.onNodeWithTag("thinking-medium").assertDoesNotExist()
        assertEquals(0, client.calls.get() + chat.calls.get())
    }

    @Test fun directMiMoHasOnlyItsTwoSwitchOptions() {
        editThinkingConfig("mimo", "mimo-v2.6-pro", "off")
        ui.onNodeWithTag("thinking-picker").performScrollTo()
        ui.onNodeWithTag("thinking-default").assertTextEquals("默认")
        ui.onNodeWithTag("thinking-off").assertTextEquals("关闭").assertIsSelected()
        ui.onNodeWithTag("thinking-on").assertTextEquals("开启").assertIsDisplayed()
        ui.onNodeWithTag("thinking-low").assertDoesNotExist()
        ui.onNodeWithTag("thinking-medium").assertDoesNotExist()
        ui.onNodeWithTag("thinking-high").assertDoesNotExist()
        thinkingShot("mimo-direct-rail")
        ui.onNodeWithTag("thinking-on").performClick()
        ui.onNodeWithTag("thinking-on").assertIsSelected()
        ui.onNodeWithTag("thinking-info").performClick()
        ui.onNodeWithTag("thinking-note").performScrollTo().assertTextEquals("会发送 thinking={type:enabled}。")
        thinkingShot("mimo-direct-on")
        assertEquals(0, client.calls.get() + chat.calls.get())
    }

    @Test fun settingsPurposesPersistsReviewSelectionAndReturnsHome(){
        ui.onNodeWithTag("config-open-purposes").assertDoesNotExist()
        back()
        val opener=ui.onNodeWithTag("settings-purposes")
        opener.performScrollTo().performClick()
        opener.assertDoesNotExist()
        ui.onNodeWithTag("purpose-select-aux-vision").assertDoesNotExist()
        ui.onNodeWithTag("purpose-select-chat").performScrollTo().performClick()
        ui.onNodeWithTag("purpose-option-chat-${a.id}").performClick()
        val memory=ui.onNodeWithTag("purpose-select-memory")
        ui.waitUntil(10000){!state.busy && state.purposes[ModelPurpose.CHAT]==a.id}
        memory.performScrollTo().assertTextContains("↳ 沿用聊天").performClick()
        ui.onNodeWithTag("purpose-option-memory-${a.id}").performClick()
        ui.waitUntil(10000){!state.busy && state.purposes[ModelPurpose.MEMORY]==a.id}
        val review=ui.onNodeWithTag("purpose-select-review")
        review.performScrollTo().assertTextContains("↳ 沿用记忆").assertTextContains(a.modelId).performClick()
        ui.onNodeWithTag("purpose-clear-review").assertTextContains("默认沿用记忆模型（未配时沿用聊天）")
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
    @Test fun chatListShowsReadOnlyPurposesAndEditorSavesWithoutProbing() {
        fun role(config:ModelConfig)=ui.onNodeWithTag("config-roles-${config.id}",useUnmergedTree=true)
        ui.onNodeWithTag("config-tab-chat").assertTextEquals("聊天")
        ui.onAllNodesWithText("使用").assertCountEquals(0)
        ui.onAllNodesWithText("• 使用中").assertCountEquals(0)
        role(a).assertDoesNotExist()
        role(b).assertDoesNotExist()

        val oldConfig=b.copy(memoryOutputTokens=b.memoryOutputLimit(),stickerTextOnly=true)
        vault.save(oldConfig,"synthetic-key-only")
        vault.setPurpose(ModelPurpose.CHAT,a.id)
        vault.setPurpose(ModelPurpose.MEMORY,b.id)
        vault.setPurpose(ModelPurpose.AUX_VISION,b.id)
        ui.runOnIdle{state.refresh()}
        ui.waitUntil(10000){!state.busy && state.purposes[ModelPurpose.MEMORY]==b.id && oldConfig in state.configs}
        role(a).assertTextEquals("聊天").assertHasNoClickAction()
        role(b).assertTextEquals("记忆").assertHasNoClickAction()

        vault.setPurpose(ModelPurpose.REVIEW,a.id)
        vault.setPurpose(ModelPurpose.RESEARCH,a.id)
        Store(context,AppServices.databaseName).use{ChatImages.setEnabled(it.writableDatabase,true)}
        ui.runOnIdle{state.refresh()}
        ui.waitUntil(10000){!state.busy && state.auxiliaryVision && state.purposes[ModelPurpose.RESEARCH]==a.id}
        role(a).assertTextEquals("聊天等3项")
        role(b).assertTextEquals("记忆 · 看图").assertHasNoClickAction()

        ui.onNodeWithTag("config-edit-${b.id}").assertHasClickAction().assertHeightIsAtLeast(48.dp).performClick()
        ui.onNodeWithTag("config-editor").assertIsDisplayed()
        ui.onNodeWithText("纯文字模型 · 表情只传标签").assertDoesNotExist()
        ui.onNodeWithText("图片与表情识图由「工具包 · 图片理解」统一开关接管。").assertDoesNotExist()
        assertTrue(vault.list().single{it.id==b.id}.stickerTextOnly)
        ui.onNodeWithTag("config-save").performClick()
        ui.waitUntil(10000){!state.busy && ui.onAllNodesWithTag("config-overview").fetchSemanticsNodes().isNotEmpty()}
        role(b).assertTextEquals("记忆 · 看图")
        assertEquals(oldConfig.copy(stickerTextOnly=false),vault.list().single{it.id==b.id})
        assertEquals(a.id,vault.purposeId(ModelPurpose.CHAT))
        assertEquals(b.id,vault.purposeId(ModelPurpose.MEMORY))
        assertEquals(0, client.calls.get())
        assertEquals(0, chat.calls.get())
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
        ui.onNodeWithTag("config-context").performScrollTo().assertTextContains("64K",substring=true)
        ui.onNodeWithTag("config-output").performScrollTo().assertTextContains("3333",substring=true)
        ui.onNodeWithTag("config-memory-output").performScrollTo().assertTextContains("3333",substring=true)
        ui.onNodeWithTag("config-budget-known").performScrollTo().assertTextEquals("推荐 256K / 65536")
        screen("v214-budget-recommendation")
        ui.onNodeWithTag("config-budget-apply").performScrollTo().assertTextEquals("一键填入").performClick()
        ui.onNodeWithTag("config-context").performScrollTo().assertTextContains("256K",substring=true)
        ui.onNodeWithTag("config-output").performScrollTo().assertTextContains("65536",substring=true)
        ui.onNodeWithTag("config-memory-output").performScrollTo().assertTextContains("32768",substring=true)
        assertEquals(c,vault.list().single{it.id==c.id});back()
        assertEquals(c,vault.list().single{it.id==c.id})
        edit(c.id);ui.onNodeWithTag("config-advanced").performScrollTo().performClick()
        ui.onNodeWithTag("config-budget-apply").performScrollTo().performClick();ui.onNodeWithTag("config-save").performClick();waitSaved(3)
        val saved=vault.list().single{it.id==c.id}
        assertEquals(262144,saved.contextTokens);assertEquals(65536,saved.outputTokens);assertEquals(32768,saved.memoryOutputTokens);assertEquals(0,client.calls.get())
    }
    @Test fun newModelDefaultsRespectManualBudgetsAndNextNewDraftStartsClean(){
        ui.onNodeWithTag("config-add-chat").performScrollTo().performClick();ui.onNodeWithTag("provider-search").performTextInput("mimo");ui.onNodeWithTag("provider-mimo").performClick()
        ui.onNodeWithTag("config-model").performScrollTo().performTextInput("mimo-v2.6-pro");hideKeyboard()
        ui.onNodeWithTag("config-advanced").performScrollTo().performClick()
        ui.onNodeWithTag("config-context").performScrollTo().assertTextContains("256K",substring=true)
        ui.onNodeWithTag("config-output").performScrollTo().performTextReplacement("7777");hideKeyboard()
        ui.onNodeWithTag("config-model").performScrollTo().performTextReplacement("unknown-manual-model");hideKeyboard()
        ui.onNodeWithTag("config-output").performScrollTo().assertTextContains("7777",substring=true)
        ui.onNodeWithTag("config-budget-unknown").assertDoesNotExist();ui.onNodeWithTag("config-budget-apply").assertDoesNotExist()
        back();ui.onNodeWithTag("config-add-chat").performScrollTo().performClick();ui.onNodeWithTag("provider-search").performTextInput("mimo");ui.onNodeWithTag("provider-mimo").performClick()
        ui.onNodeWithTag("config-advanced").performScrollTo().performClick()
        ui.onNodeWithTag("config-context").performScrollTo().assertTextContains("256K",substring=true)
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
        hideKeyboard()
        ui.onNodeWithTag("config-url").performScrollTo().performTextReplacement("http://example.invalid/v1")
        hideKeyboard();ui.onNodeWithTag("config-save").performClick()
        ui.onNodeWithTag("config-status").performScrollTo().assertTextContains("HTTPS",substring=true)
        ui.onNodeWithTag("config-url").performScrollTo().performTextReplacement("https://example.invalid/v1")
        hideKeyboard()
        ui.onNodeWithTag("config-key").performScrollTo().performTextReplacement("synthetic-key-only");hideKeyboard()
        ui.onNodeWithTag("config-name").performScrollTo();shot("03-editor-masked-real-app")
        ui.onNodeWithTag("config-save").performTouchInput{doubleClick()}
        waitSaved(3);assertEquals(0,client.calls.get())
        val saved=vault.list().single{it.name=="旅行随记"}
        ui.onNodeWithTag("config-overview").performScrollToNode(hasTestTag("config-edit-${saved.id}"))
        assertEquals("未测试",shownTest(saved.id))
        edit(saved.id)
        ui.onNodeWithTag("config-more").performClick()
        ui.waitUntil(5000){ui.onAllNodesWithTag("config-more-sheet").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("config-default-${saved.id}").assertIsDisplayed().performClick()
        ui.waitUntil(10000){vault.defaultId()==saved.id&&!state.saving}
        ui.onNodeWithTag("config-name").performScrollTo().performTextReplacement("旅行随记·编辑")
        hideKeyboard();ui.onNodeWithTag("config-save").performClick();waitSaved(3)
        assertEquals("旅行随记·编辑",vault.list().single{it.id==saved.id}.name)
        ui.activityRule.scenario.recreate()
        ui.waitUntil(10000){ui.onAllNodesWithTag("config-overview").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("config-overview").performScrollToNode(hasText("旅行随记·编辑"));ui.onNodeWithText("旅行随记·编辑").assertExists()
        assertEquals("synthetic-key-only",vault.secret(saved.id));assertEquals(saved.id,vault.defaultId())
        edit(saved.id)
        ui.onNodeWithTag("config-more").performClick()
        ui.waitUntil(5000){ui.onAllNodesWithTag("config-more-sheet").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("config-delete-${saved.id}").assertIsDisplayed().performClick()
        ui.onNodeWithText("取消").performClick();assertTrue(vault.hasKey(saved.id))
        ui.onNodeWithTag("config-more").performClick()
        ui.waitUntil(5000){ui.onAllNodesWithTag("config-more-sheet").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("config-delete-${saved.id}").assertIsDisplayed().performClick();ui.onNodeWithText("确认删除").performClick()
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
        ui.onNodeWithText("模型已回话", substring = true).assertDoesNotExist()
        ui.onNodeWithText("已连通").assertDoesNotExist()
        ui.onNodeWithTag("config-probe-inline").assertTextContains("ms",substring=true).performScrollTo()
        ui.onNodeWithTag("config-test-note").assertDoesNotExist()
        shot("polish-connected")
        client.reply(ConfigResult.Success(listOf("synthetic-selected-model")))
        ui.onNodeWithTag("config-fetch").performScrollTo().performClick()
        ui.waitUntil(10000){state.models.isNotEmpty()}
        ui.onNodeWithText("synthetic-selected-model").performScrollTo().performClick()
        ui.onNodeWithTag("config-model").assertTextContains("synthetic-selected-model",substring=true)
        ui.onNodeWithTag("config-probe-inline").assertTextEquals("尚未测试")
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

    @Test fun incompleteCustomFieldCanOpenJsonAndFinishWithoutLosingItsName() {
        editThinkingConfig("custom", "fixture")
        ui.onNodeWithTag("thinking-custom-toggle").assertDoesNotExist()
        ui.onNodeWithTag("thinking-field").performScrollTo().performTextReplacement("thinking")
        hideKeyboard()
        ui.onNodeWithTag("thinking-switch-format").performScrollTo().assertIsEnabled().performClick()
        val json = ui.onNodeWithTag("config-thinking-custom")
        json.assertTextContains("""{"thinking":}""")
        ui.onNodeWithTag("config-save").assertIsNotEnabled()
        json.performScrollTo().performTextReplacement("""{"thinking":{"budget_tokens":8192}}""")
        hideKeyboard()
        ui.onNodeWithTag("config-save").assertIsEnabled().performClick()
        ui.waitUntil(10000) {
            vault.list().single { it.id == "thinking-fixture" }.thinkingCustom ==
                """{"thinking":{"budget_tokens":8192}}""" && !state.saving
        }
    }

    @Test fun nestedCustomValueOpensAsObjectAndReservedFieldsStayBlocked() {
        editThinkingConfig("custom", "fixture")
        ui.onNodeWithTag("thinking-field").performScrollTo().performTextReplacement("reasoning")
        ui.onNodeWithTag("thinking-value").performScrollTo().performTextReplacement("""{"effort":"high"}""")
        hideKeyboard()
        ui.onNodeWithTag("thinking-switch-format").performScrollTo().assertIsEnabled().performClick()
        val json = ui.onNodeWithTag("config-thinking-custom")
        json.assertTextContains("""{"reasoning":{"effort":"high"}}""")
        ui.onNodeWithTag("config-save").assertIsEnabled()
        json.performScrollTo().performTextReplacement("""{"messages":[]}""")
        ui.onNodeWithTag("config-save").assertIsNotEnabled()
    }

    @Test fun customFieldSavesBooleanAndReopensWithoutChangingType() {
        editThinkingConfig("custom", "fixture")
        val name = ui.onNodeWithTag("thinking-field")
        val value = ui.onNodeWithTag("thinking-value")
        name.performScrollTo().performTextReplacement("enable_thinking")
        value.performScrollTo().performTextReplacement("true")
        hideKeyboard()
        ui.onNodeWithTag("thinking-switch-format").performScrollTo().performClick()
        ui.onNodeWithTag("config-thinking-custom").assertTextContains("""{"enable_thinking":true}""")
        ui.onNodeWithTag("config-save").performClick()
        ui.waitUntil(10000) {
            vault.list().single { it.id == "thinking-fixture" }.thinkingCustom == """{"enable_thinking":true}""" && !state.saving
        }
        edit("thinking-fixture")
        name.performScrollTo().assertTextContains("enable_thinking")
        value.assertTextContains("true")
    }

    @Test fun customThinkingInlineTemplatesFillPairPersistAndClear() {
        editThinkingConfig("custom", "fixture")
        ui.onNodeWithTag("thinking-picker").performScrollTo()
        ui.onNodeWithTag("thinking-custom-toggle").assertDoesNotExist()
        ui.onNodeWithTag("thinking-custom-clear").assertDoesNotExist()
        val field = ui.onNodeWithTag("thinking-field")
        val value = ui.onNodeWithTag("thinking-value")
        ui.onNodeWithTag("thinking-tpl-effort").performScrollTo().assertIsDisplayed().performClick()
        field.assertTextContains("reasoning_effort")
        value.assertTextContains("high")
        ui.onNodeWithTag("config-thinking-custom").assertDoesNotExist()
        ui.onNodeWithTag("thinking-tpl-enable").performScrollTo().performClick()
        field.assertTextContains("enable_thinking")
        value.assertTextContains("true")
        ui.onNodeWithTag("config-thinking-custom").assertDoesNotExist()
        ui.onNodeWithTag("thinking-tpl-thinking").performScrollTo().performClick()
        field.assertTextContains("thinking.type")
        value.assertTextContains("enabled")
        ui.onNodeWithTag("config-thinking-custom").assertDoesNotExist()
        ui.onNodeWithTag("thinking-custom-clear").assertExists()
        screen("05-model-editor-custom-thinking")
        ui.onNodeWithTag("config-save").performClick()
        ui.waitUntil(10000) {
            vault.list().single { it.id == "thinking-fixture" }.thinkingCustom == """{"thinking":{"type":"enabled"}}""" && !state.saving
        }
        edit("thinking-fixture")
        ui.onNodeWithTag("thinking-field").performScrollTo().assertTextContains("thinking.type")
        ui.onNodeWithTag("thinking-value").assertTextContains("enabled")
        ui.onNodeWithTag("config-thinking-custom").assertDoesNotExist()
        ui.onNodeWithTag("thinking-custom-clear").performScrollTo().performClick()
        ui.onNodeWithTag("thinking-field").assert(
            SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.EditableText,
                androidx.compose.ui.text.AnnotatedString("")),
        )
        ui.onNodeWithTag("thinking-custom-clear").assertDoesNotExist()
        ui.onNodeWithTag("config-save").performClick()
        ui.waitUntil(10000) { vault.list().single { it.id == "thinking-fixture" }.thinkingCustom.isEmpty() && !state.saving }
    }

    @Test fun shorthandCapacityAndCustomFieldsRoundTrip() {
        edit("ui-b")
        ui.onNodeWithTag("config-advanced").performScrollTo().performClick()
        val context = ui.onNodeWithTag("config-context")
        context.performScrollTo().performTextReplacement("256k")
        hideKeyboard()
        ui.onNodeWithTag("config-advanced").assertTextContains("256K", substring=true)
        context.performScrollTo().performTextReplacement("512K")
        hideKeyboard()
        ui.onNodeWithTag("config-memory-output").performScrollTo()
        screen("03-model-editor-advanced")
        ui.onNodeWithTag("config-save").performClick()
        ui.waitUntil(10000) { vault.list().single { it.id == "ui-b" }.contextTokens == 524288 && !state.saving }
        edit("ui-b")
        ui.onNodeWithTag("config-advanced").performScrollTo().performClick()
        context.performScrollTo().assertTextContains("512K")
        context.performScrollTo().performTextReplacement("1M")
        hideKeyboard()
        ui.onNodeWithTag("config-save").performClick()
        ui.waitUntil(10000) { vault.list().single { it.id == "ui-b" }.contextTokens == 1048576 && !state.saving }
        edit("ui-b")
        ui.onNodeWithTag("config-advanced").performScrollTo().performClick()
        context.performScrollTo().assertTextContains("1M")
    }

    @Test fun thinkingInfoExpandsInPlaceAndCustomPairUsesOneSoftBar(){
        editThinkingConfig("custom", "fixture")
        ui.onNodeWithTag("thinking-picker").performScrollTo()
        ui.onNodeWithTag("thinking-note").assertDoesNotExist()
        ui.onNodeWithTag("thinking-info").assertHasClickAction().performClick()
        ui.onNodeWithTag("thinking-note").performScrollTo().assertTextEquals(
            "此模型或地址的推理参数尚未适配，请求里不写思考参数，使用服务默认。")
        screen("v214-thinking-info-expanded")
        ui.onNodeWithTag("thinking-info").performClick()
        ui.onNodeWithTag("thinking-note").assertDoesNotExist()
        val field=ui.onNodeWithTag("thinking-field").performScrollTo()
        val value=ui.onNodeWithTag("thinking-value")
        field.assertContentDescriptionEquals("字段名")
        value.assertContentDescriptionEquals("值")
        ui.onNodeWithText("留空按默认").assertExists()
        ui.onNodeWithText("如 high").assertExists()
        ui.onNodeWithTag("thinking-pair").assertExists()
        ui.onNodeWithTag("thinking-pair-divider").assertExists()
        val left=field.fetchSemanticsNode().boundsInRoot
        val right=value.fetchSemanticsNode().boundsInRoot
        assertTrue("two fields must sit on one horizontal row",kotlin.math.abs(left.top-right.top)<24f)
        assertTrue("field column should be wider than value column",left.width>right.width)
        ui.onNodeWithTag("thinking-tpl-effort").performScrollTo().performClick()
        ui.onNodeWithTag("thinking-note").assertDoesNotExist()
        ui.onNodeWithTag("thinking-custom-clear").performScrollTo().performClick()
        ui.onNodeWithTag("thinking-field").assertExists()
        ui.onNodeWithText("留空按默认").assertExists()
        ui.onNodeWithText("如 high").assertExists()
        screen("v214-thinking-soft-bar")
    }

    @Test fun overviewShowsLastTestAndResetsToUntestedWhenModelOrKeyChanges(){
        fun light()=ui.onNodeWithTag("chat-connection-light",useUnmergedTree=true)
        light().assertDoesNotExist()
        edit("ui-b")
        ui.onNodeWithTag("reply-mode-stream").performScrollTo().assertIsSelected()
        ui.onNodeWithTag("reply-mode-info").performClick()
        ui.onNodeWithTag("reply-mode-help").assertIsDisplayed()
        ui.onNodeWithTag("reply-mode-stream").assertIsSelected()
        ui.onNodeWithTag("reply-mode-info").performClick()
        ui.onNodeWithTag("reply-mode-help").assertDoesNotExist()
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
        ui.onNodeWithText("无需填写 4096",substring=true).assertDoesNotExist()
        ui.onNodeWithText("用于记忆语义检索",substring=true).assertDoesNotExist()
        ui.onNodeWithText("文本向量兼容性未核实",substring=true).assertDoesNotExist()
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
        ui.onNodeWithTag("config-advanced").assertDoesNotExist()
        ui.onNodeWithText("服务默认",substring=true).assertDoesNotExist()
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
        ui.onNodeWithTag("config-probe-inline").assertTextContains("4 维",substring=true).assertTextContains("已连通",substring=true)
        ui.onAllNodesWithTag("config-probe-inline").assertCountEquals(1)
        assertEquals(1,embeddingCalls)
        ui.onNodeWithTag("config-save").performClick();waitSaved(3)
        val saved=vault.list().single{it.name=="合成向量草稿"}
        assertEquals("BAAI/bge-m3",saved.modelId)
        assertTrue(saved.embedding)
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
    @Test fun customSnippetRevalidatesWhenModelChangesProtocol(){
        val config=ModelConfig("thinking-fixture","合成推理设置","opencode-go",ProviderPresets.get("opencode-go").base,
            "glm-5.3",128000,8192,thinkingCustom="""{"include":["reasoning.encrypted_content"],"top_k":4}""")
        vault.save(config,"synthetic-key-only")
        ui.runOnIdle{state.refresh()}
        ui.waitUntil(10000){state.configs.any{it.id==config.id}}
        edit(config.id)
        ui.waitUntil(10000){ui.onAllNodesWithTag("config-thinking-custom").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("config-save").assertIsEnabled()
        // Switching to a Responses model makes include a protected field; switch back clears the conflict.
        ui.onNodeWithTag("config-model").performScrollTo().performTextReplacement("muse-spark-1.3-contributor")
        hideKeyboard()
        ui.onNodeWithTag("config-save").assertIsNotEnabled()
        ui.onNodeWithTag("config-thinking-custom-note").performScrollTo().assertTextContains("include",substring=true)
        ui.onNodeWithTag("config-model").performScrollTo().performTextReplacement("glm-5.3")
        hideKeyboard()
        ui.onNodeWithTag("config-save").assertIsEnabled()
        ui.onNodeWithTag("config-thinking-custom-note").assertDoesNotExist()
    }
    @Test fun goCatalogPublishesAtomicallySurvivesOfflineFailureCancelAndRefresh(){
        val go=ModelConfig("go-dir","合成 Go 目录","opencode-go","https://opencode.ai/inference/go/openai/v1","future-model",128000,8192)
        vault.save(go,"synthetic-key-only")
        ui.runOnIdle{state.refresh()}
        ui.waitUntil(10000){state.configs.any{it.id==go.id}}
        val entry1=ModelDirectoryEntry("future-model",setOf("chat-completions"),efforts=setOf("low","high"),context=200000,output=16384)
        val entry2=entry1.copy(efforts=setOf("low","high","max"))
        fun fetchSuccess(entry:ModelDirectoryEntry){
            client.reply(ConfigResult.Success(listOf(entry.id),listOf(entry)))
            ui.runOnIdle{state.request(go,"synthetic-key-only",true)}
        }
        fetchSuccess(entry1)
        ui.waitUntil(10000){!state.fetching && !state.testing && vault.catalogEntry(go)?.efforts==setOf("low","high")}
        val version1=ModelCatalogCache.version(namespace)
        val boundOld=state.bindCatalog(go)
        assertEquals(setOf("low","high"),boundOld.catalogEntry?.efforts)
        assertEquals("synthetic-key-only",vault.secret("ui-a"))
        // Failed and empty directory replies keep the persisted snapshot untouched.
        client.reply(ConfigResult.Failure(ConfigError.NETWORK))
        ui.runOnIdle{state.request(go,"synthetic-key-only",true)}
        ui.waitUntil(10000){!state.fetching && state.statusError}
        assertEquals(version1,ModelCatalogCache.version(namespace))
        client.reply(ConfigResult.Success())
        ui.runOnIdle{state.request(go,"synthetic-key-only",true)}
        ui.waitUntil(10000){!state.fetching && !state.testing && state.status.contains("目录为空")}
        assertEquals(version1,ModelCatalogCache.version(namespace))
        // Mid-refresh cancel: late response cannot replace the snapshot, and the old bound config stays immutable.
        val pending=client.pending()
        ui.runOnIdle{state.request(go,"synthetic-key-only",true)}
        ui.waitUntil(10000){state.fetching}
        assertEquals(setOf("low","high"),state.bindCatalog(go).catalogEntry?.efforts)
        ui.runOnIdle{state.cancelFetch()}
        pending.complete(ConfigResult.Success(listOf("late-model"),listOf(entry2.copy(id="late-model"))))
        ui.waitForIdle()
        assertEquals(version1,ModelCatalogCache.version(namespace))
        assertEquals(setOf("low","high"),vault.catalogEntry(go)?.efforts)
        // A later real refresh rebinds future drafts/copies only; existing request instances keep their snapshot.
        fetchSuccess(entry2)
        ui.waitUntil(10000){!state.fetching && !state.testing && ModelCatalogCache.version(namespace)>version1}
        assertEquals(setOf("low","high","max"),state.bindCatalog(go).catalogEntry?.efforts)
        assertEquals(setOf("low","high"),boundOld.catalogEntry?.efforts)
        assertEquals("synthetic-key-only",vault.secret("ui-a"))
        // Stored compactly, sanitized, and readable cold without network.
        val raw=requireNotNull(context.getSharedPreferences(ModelCatalogStore.prefsName(namespace),Context.MODE_PRIVATE).getString(ModelCatalogStore.KEY,null))
        assertTrue(raw.contains("future-model"));assertFalse(raw.contains("openai"));assertFalse(raw.contains("https://"));assertFalse(raw.contains("synthetic"))
        ModelCatalogCache.resetForTest()
        assertNull(ModelCatalogCache.get(namespace))
        assertEquals(setOf("low","high","max"),vault.catalogEntry(go)?.efforts)
        assertTrue(ModelCatalogStore(context,namespace).load().version>0)
        // Unverified/spoofed bases never bind or read persisted capabilities.
        val spoof=go.copy(baseUrl="https://opencode.ai.evil/inference/go/openai/v1").withCatalog(entry2)
        assertNull(spoof.catalogEntry)
        assertNull(state.catalogEntry("opencode-go","https://opencode.ai.evil/inference/go/openai/v1","future-model"))
    }
    @Test fun urlAndProviderChangeInvalidateInFlightFetchAndProviderClearsKey(){
        edit()
        ui.waitUntil(10000){ui.onNodeWithTag("config-key").fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.InputText].text=="synthetic-key-only"}
        val late=client.pending()
        ui.onNodeWithTag("config-fetch").performScrollTo().performClick();ui.waitUntil(10000){client.calls.get()==1}
        ui.onNodeWithTag("config-url").performScrollTo().performTextReplacement("https://changed.invalid/v1")
        hideKeyboard();assertFalse(state.testing)
        // 仅改地址不再清空密钥，也不再要求重新输入。
        ui.onNodeWithTag("config-key").performScrollTo().assert(SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.InputText,androidx.compose.ui.text.AnnotatedString("synthetic-key-only")))
        ui.onNodeWithTag("config-key-reentry").assertDoesNotExist()
        late.complete(ConfigResult.Success(listOf("stale-endpoint-model")));ui.waitForIdle()
        ui.onNodeWithTag("model-options").assertDoesNotExist()
        client.reply(ConfigResult.Success(listOf("fresh-endpoint-model")))
        ui.onNodeWithTag("config-fetch").performScrollTo().performClick()
        ui.waitUntil(10000){state.models.any{it=="fresh-endpoint-model"}&&!state.testing};assertEquals(2,client.calls.get())
        ui.onNodeWithTag("provider-picker").performScrollTo().performClick()
        ui.waitUntil(10000){ui.onAllNodesWithTag("provider-search").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("provider-search").performTextReplacement("mimo");ui.onNodeWithTag("provider-mimo").performClick()
        ui.waitUntil(10000){ui.onAllNodesWithTag("config-key").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("config-key-reentry").performScrollTo().assertIsDisplayed()
        ui.onNodeWithTag("config-key").performScrollTo().assert(SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.InputText,androidx.compose.ui.text.AnnotatedString("")))
        ui.onNodeWithTag("config-key").performTextReplacement("synthetic-key-only");hideKeyboard()
        val oldProvider=client.pending();ui.onNodeWithTag("config-fetch").performScrollTo().performClick()
        ui.waitUntil(10000){client.calls.get()==3}
        ui.onNodeWithTag("provider-picker").performScrollTo().performClick()
        ui.waitUntil(10000){ui.onAllNodesWithTag("provider-search").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("provider-search").performTextReplacement("minimax-intl");ui.onNodeWithTag("provider-minimax-intl").performClick()
        ui.waitUntil(10000){ui.onAllNodesWithTag("config-key").fetchSemanticsNodes().isNotEmpty()}
        oldProvider.complete(ConfigResult.Success(listOf("stale-provider-model")));ui.waitForIdle()
        ui.onNodeWithTag("model-options").assertDoesNotExist();assertFalse(state.testing)
        ui.onNodeWithTag("config-model").assert(SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.EditableText,androidx.compose.ui.text.AnnotatedString("")))
        ui.onNodeWithTag("config-fetch").performScrollTo().performClick();ui.waitUntil(10000){!state.testing&&state.statusError}
        ui.onNodeWithTag("config-status").performScrollTo().assertTextContains("重新输入",substring=true)
        assertEquals(3,client.calls.get());assertEquals(2,vault.list().size);assertEquals(a,vault.list().single{it.id==a.id})
    }

    @Test fun urlEditKeepsKeyAllowsFetchTestAndSaveAndResetsOldProbe(){
        edit()
        ui.waitUntil(10000){ui.onNodeWithTag("config-key").fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.InputText].text=="synthetic-key-only"}
        chat.reply(TextChatResult.Success("OK-url0"))
        ui.onNodeWithTag("config-test").performScrollTo().performClick()
        ui.waitUntil(10000){state.probe.phase==ProbePhase.REACHABLE}
        ui.onNodeWithTag("config-url").performScrollTo().performTextReplacement("https://changed-url.example/v1")
        hideKeyboard()
        // 旧探针状态清零，但已存密钥保留且不再出现更换地址提示。
        assertEquals(ProbePhase.UNTESTED,state.probe.phase)
        ui.onNodeWithTag("config-probe-inline").performScrollTo().assertTextEquals("尚未测试")
        ui.onNodeWithTag("config-key").performScrollTo().assert(SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.InputText,androidx.compose.ui.text.AnnotatedString("synthetic-key-only")))
        ui.onNodeWithTag("config-key-reentry").assertDoesNotExist()
        client.reply(ConfigResult.Success(listOf("changed-model-a")))
        ui.onNodeWithTag("config-fetch").performScrollTo().performClick()
        ui.waitUntil(10000){state.models.contains("changed-model-a")&&!state.testing}
        assertEquals(1,client.calls.get())
        chat.reply(TextChatResult.Success("OK-url1"))
        ui.onNodeWithTag("config-test").performScrollTo().performClick()
        ui.waitUntil(10000){state.probe.phase==ProbePhase.REACHABLE}
        assertEquals(2,chat.calls.get())
        ui.onNodeWithTag("config-save").performClick()
        ui.waitUntil(10000){vault.list().single{it.id==a.id}.baseUrl=="https://changed-url.example/v1"&&!state.saving}
        assertEquals("synthetic-key-only",vault.secret(a.id))
        assertEquals("https://changed-url.example/v1",vault.list().single{it.id==a.id}.baseUrl)
    }

    @Test fun providerSwitchAtoBtoADoesNotReviveSavedKey(){
        edit()
        ui.waitUntil(10000){ui.onNodeWithTag("config-key").fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.InputText].text=="synthetic-key-only"}
        fun switchProvider(query:String,tag:String){
            ui.onNodeWithTag("provider-picker").performScrollTo().performClick()
            ui.waitUntil(10000){ui.onAllNodesWithTag("provider-search").fetchSemanticsNodes().isNotEmpty()}
            ui.onNodeWithTag("provider-search").performTextReplacement(query)
            ui.onNodeWithTag(tag).performClick()
            ui.waitUntil(10000){ui.onAllNodesWithTag("config-key").fetchSemanticsNodes().isNotEmpty()}
        }
        switchProvider("mimo","provider-mimo")
        ui.onNodeWithTag("config-key-reentry").assertExists()
        ui.onNodeWithTag("config-key").performScrollTo().assert(SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.InputText,androidx.compose.ui.text.AnnotatedString("")))
        switchProvider("DeepSeek","provider-deepseek")
        ui.onNodeWithTag("provider-picker").performScrollTo().assertTextContains("DeepSeek",substring=true)
        // 切回原服务商后本轮会话的切商锁仍生效：旧密钥不复活。
        ui.onNodeWithTag("config-key-reentry").performScrollTo().assertIsDisplayed()
        ui.onNodeWithTag("config-key").performScrollTo().assert(SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.InputText,androidx.compose.ui.text.AnnotatedString("")))
        ui.onNodeWithTag("config-fetch").performScrollTo().performClick()
        ui.waitUntil(10000){!state.testing&&state.statusError}
        assertEquals(0,client.calls.get())
        ui.onNodeWithTag("config-status").performScrollTo().assertTextContains("重新输入",substring=true)
        ui.onNodeWithTag("config-save").performClick()
        ui.waitUntil(10000){!state.saving&&state.status.contains("API Key")}
        assertEquals(a,vault.list().single{it.id==a.id})
        assertEquals("synthetic-key-only",vault.secret(a.id))
    }
}
