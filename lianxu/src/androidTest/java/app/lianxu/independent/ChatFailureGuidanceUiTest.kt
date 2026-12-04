package app.lianxu.independent

import android.os.SystemClock
import androidx.activity.compose.setContent
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.atomic.AtomicReference

/** Verifies auto-shown plain-language failure guidance dialogs and their settings/model shortcuts on device. */
class ChatFailureGuidanceUiTest {
    private val nextFailure=AtomicReference<TextChatResult.Failure>(
        TextChatResult.Failure(
            ChatFailure.CONNECTION_INTERRUPTED,
            detail="阶段：请求已发出，等待服务商响应时连接中断（请求期间应用切到过后台）\nSocketException: Software caused connection abort",
            meta=ChatFailureMeta(route="chat",stage="await_response_headers",sawBackground=true)
        )
    )
    private val client=object:TextChatClient {
        override suspend fun complete(config:ModelConfig,key:String,request:TextChatRequest):TextChatResult {
            syntheticCompanionStage(request)?.let{return it}
            return nextFailure.get()
        }
    }
    @get:Rule(order=0) val fixture=MockChatFixture({client})
    @get:Rule(order=1) val auxiliaryFixture=object:org.junit.rules.TestWatcher(){
        override fun starting(description:org.junit.runner.Description){
            if(description.methodName!="truncatedFailureAutoShowsGuidanceAndReturnsToChatFromModelConfig")return
            ModelVault(instrumentation.targetContext,fixture.namespace).apply{
                save(ModelConfig("vision-aux","合成辅助看图","custom","https://example.invalid/v1","vision-model",128000,3072),"synthetic-key-only")
                setPurpose(ModelPurpose.AUX_VISION,"vision-aux")
            }
        }
    }
    @get:Rule(order=2) val ui=createAndroidComposeRule<LianxuActivity>()
    private val instrumentation get()=InstrumentationRegistry.getInstrumentation()
    private val automation get()=instrumentation.uiAutomation
    private fun vm():AppState {
        lateinit var app:AppState
        ui.activityRule.scenario.onActivity{app=ViewModelProvider(it)[AppState::class.java]}
        return app
    }

    @Test fun connectionInterruptedAutoShowsGuidanceAndOpensAppSettings() {
        ui.waitUntil(15000){vm().ready}
        val dark=mutableStateOf(false)
        val app=vm()
        ui.activityRule.scenario.onActivity { activity -> activity.setContent { LianxuTheme(dark.value) { activity.Lianxu(app,activity::finish) } } }
        ui.runOnIdle{app.open("chat","seed-lin")}
        ui.onNodeWithTag("message-input").performTextInput("测试后台断连引导")
        ui.onNodeWithTag("send-message").performClick()

        ui.waitUntil(15000){ui.onAllNodesWithTag("turn-failure-action").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithText("等待回复时连接中断").assertIsDisplayed()
        ui.onNodeWithTag("turn-failure-guidance-steps").assertIsDisplayed()
        ui.onNodeWithTag("turn-failure-detail-toggle").performScrollTo().performClick()
        ui.onNodeWithTag("turn-failure-detail").performScrollTo().assertIsDisplayed()
        ui.onNodeWithTag("turn-failure-copy").assertIsDisplayed()
        ui.captureSheet("02-chat-failure-light")
        ui.runOnIdle { dark.value=true }
        ui.captureSheet("02-chat-failure-dark")
        ui.onNodeWithTag("turn-failure-copy").performClick().assertTextContains("✓ 已复制")

        ui.onNodeWithTag("turn-failure-action").performClick()
        val deadline=SystemClock.elapsedRealtime()+10000
        while(SystemClock.elapsedRealtime()<deadline){
            if(automation.rootInActiveWindow?.packageName=="com.android.settings")break
            SystemClock.sleep(100)
        }
        assertEquals("com.android.settings",automation.rootInActiveWindow?.packageName)
        automation.executeShellCommand("input keyevent KEYCODE_BACK").close()
        ui.waitUntil(10000){ui.activity.hasWindowFocus()}
        // Returning from settings should not pop up the same failed attempt again automatically.
        ui.onAllNodesWithTag("turn-failure-action").assertCountEquals(0)
        val failed=vm().turns.last()
        ui.onNodeWithTag("turn-failure-${failed.id}").performClick()
        ui.onNodeWithTag("turn-failure-action").assertIsDisplayed()
        ui.onNodeWithTag("turn-failure-dismiss").performClick()
        ui.onAllNodesWithTag("turn-failure-action").assertCountEquals(0)
    }

    @Test fun truncatedFailureAutoShowsGuidanceAndReturnsToChatFromModelConfig() {
        nextFailure.set(
            TextChatResult.Failure(
                ChatFailure.TRUNCATED,
                detail="模型返回 finish_reason=length，达到了当前配置的输出上限（3072 token），回复被截断。",
                meta=ChatFailureMeta(route="aux_vision",stage="read_response_body",modelConfigId="vision-aux",modelId="vision-model",outputTokens=3072,streamReplies=false,detailSource="local")
            )
        )
        ui.waitUntil(15000){vm().ready}
        ui.runOnIdle{vm().open("chat","seed-lin")}
        ui.onNodeWithTag("message-input").performTextInput("测试辅助看图截断引导")
        ui.onNodeWithTag("send-message").performClick()

        ui.waitUntil(15000){ui.onAllNodesWithTag("turn-failure-action").fetchSemanticsNodes().isNotEmpty()}
        val failed=vm().turns.last()
        ui.onNodeWithText("辅助看图达到输出上限").assertIsDisplayed()
        ui.onNodeWithText("去调大模型配置").assertIsDisplayed().performClick()
        ui.waitUntil(10000){vm().page=="models" && ui.onAllNodesWithTag("config-name").fetchSemanticsNodes().isNotEmpty()}
        // 1) Directly opened the failing auxiliary vision model editor; a single Back returns straight to chat with Retry visible.
        ui.onNodeWithTag("config-name").assertTextContains("合成辅助看图")
        ui.onNodeWithTag("config-back").performClick()
        ui.waitUntil(10000){vm().page=="chat" && vm().activeId=="seed-lin"}
        assertEquals("chat",vm().page)
        assertEquals("seed-lin",vm().activeId)
        ui.onNodeWithTag("retry-turn-${failed.id}").assertIsDisplayed()

        // 2) Re-open the failure dialog, jump to the editor, and tap Save -> returns straight to chat with Retry visible.
        ui.onNodeWithTag("turn-failure-${failed.id}").performClick()
        ui.waitUntil(10000){ui.onAllNodesWithTag("turn-failure-action").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("turn-failure-action").performClick()
        ui.waitUntil(10000){vm().page=="models" && ui.onAllNodesWithTag("config-save").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("config-save").performClick()
        ui.waitUntil(10000){vm().page=="chat" && vm().activeId=="seed-lin"}
        ui.onNodeWithTag("retry-turn-${failed.id}").assertIsDisplayed()

        // 3) Legacy auxiliary failure stored in DB without structured meta (only text stage label) must still target AUX_VISION, not main chat model.
        nextFailure.set(
            TextChatResult.Failure(
                ChatFailure.TRUNCATED,
                detail="阶段：辅助看图（模型：vision-model，输出上限：3072 token，非流式）\n模型返回 finish_reason=length"
            )
        )
        ui.onNodeWithTag("message-input").performTextInput("测试旧辅助失败记录兼容")
        ui.onNodeWithTag("send-message").performClick()
        ui.waitUntil(15000){ui.onAllNodesWithTag("turn-failure-dismiss").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("turn-failure-dismiss").performClick()
        val legacyFailed=vm().turns.last()
        Store(instrumentation.targetContext,fixture.database).use{s->
            s.writableDatabase.delete("preferences","key=?",arrayOf(ChatLedger.errorMetaKey(legacyFailed.id)))
        }
        kotlinx.coroutines.runBlocking{vm().refreshChat()}
        ui.waitUntil(10000){vm().turns.last{it.id==legacyFailed.id}.failureMeta==null}
        ui.onNodeWithTag("turn-failure-${legacyFailed.id}").performClick()
        ui.waitUntil(10000){ui.onAllNodesWithTag("turn-failure-action").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithText("去调大模型配置").assertIsDisplayed().performClick()
        ui.waitUntil(10000){vm().page=="models" && ui.onAllNodesWithTag("config-name").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("config-name").assertTextContains("合成辅助看图")
        ui.onNodeWithTag("config-back").performClick()
        ui.waitUntil(10000){vm().page=="chat" && vm().activeId=="seed-lin"}
        ui.onNodeWithTag("retry-turn-${legacyFailed.id}").assertIsDisplayed()
    }

    @Test fun notificationSettingsIntentTargetsAppVsChannelCorrectly() {
        val pkg=instrumentation.targetContext.packageName
        val appIntents=notificationSettingsIntents(pkg,null)
        assertEquals(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS,appIntents.first().action)
        assertEquals(pkg,appIntents.first().getStringExtra(android.provider.Settings.EXTRA_APP_PACKAGE))
        val channelIntents=notificationSettingsIntents(pkg,ChatRequestService.CHANNEL_ID)
        assertEquals(android.provider.Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS,channelIntents.first().action)
        assertEquals(ChatRequestService.CHANNEL_ID,channelIntents.first().getStringExtra(android.provider.Settings.EXTRA_CHANNEL_ID))
    }
}
