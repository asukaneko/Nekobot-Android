package com.nekobot.app.ui.screens.chat

import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.nekobot.app.data.model.Session
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.nekobot.app.R
import com.nekobot.app.data.model.Message
import com.nekobot.app.ui.theme.NekobotTheme
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class VisualNovelTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private fun line(id: String, text: String) = NovelLine(id, "Demo", null, Message(id, "assistant", text))
    private val lines = mutableStateOf(listOf(line("a", "First"), line("b", "Second<||>Last")))
    private val sent = mutableListOf<Pair<String, String?>>()
    private var exited = false
    private var continued = false

    private val session = mutableStateOf(Session(id = "demo", plotMode = true))
    private fun start(prepareLive: (suspend () -> NovelLiveTurn)? = null) {
        compose.setContent {
            NekobotTheme {
                VisualNovel(
                    lines = lines.value, title = "Demo", scene = "海岸  ·  18:40", background = null,
                    session = session.value, sessionKey = "demo",
                    onPrepareLive = prepareLive,
                    onSettings = { change ->
                        session.value = session.value.copy(plotMode = change.plotMode ?: session.value.plotMode,
                            ttsConfig = change.ttsConfig ?: session.value.ttsConfig)
                    },
                    choices = listOf(PlotChoice("choice", "留下来看流星", ""),
                        PlotChoice("two", "一起去灯塔", ""), PlotChoice("three", "沿着海岸散步", "")),
                    choicesLoading = false,
                    canReply = true, busy = false, waiting = false, hasOlder = false, loadingOlder = false,
                    loadOlder = {}, onExit = { exited = true }, onStop = {},
                    onContinue = { continued = true }, onSend = { text, id -> sent.add(text to id); true }
                )
            }
        }
    }

    private fun byText(res: Int) = compose.onNodeWithText(compose.activity.getString(res))
    private fun icon(res: Int) = compose.onNodeWithContentDescription(compose.activity.getString(res))

    private fun grantMic() {
        val instrumentation = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation()
        instrumentation.uiAutomation.grantRuntimePermission(
            instrumentation.targetContext.packageName, android.Manifest.permission.RECORD_AUDIO
        )
    }

    @Test fun liveCallStaysOnStageAndReturnsToDialogue() {
        grantMic()
        lines.value = listOf(line("opening", "Opening"))
        start { NovelLiveTurn { _, _ -> kotlinx.coroutines.Job() } }
        icon(R.string.live_start).performClick()
        byText(R.string.live_listening).assertIsDisplayed()
        compose.onNode(hasSetTextAction()).assertDoesNotExist()
        icon(R.string.live_hang_up).performClick()
        compose.onNodeWithText("Opening").assertIsDisplayed()
        icon(R.string.live_start).assertIsDisplayed()
        compose.runOnIdle { assertTrue(sent.isEmpty()); assertFalse(exited) }
    }

    @Test fun liveAudioDrivesTheActorThenReturnsToListening() {
        grantMic()
        val scope = kotlinx.coroutines.MainScope()
        val call = NovelLiveCall(compose.activity, scope)
        lateinit var callbacks: LiveRealtimeTurnCallbacks
        val request = kotlinx.coroutines.Job()
        val voice = ByteArray(NovelVoiceGate.FRAME_BYTES) { 16 }
        try {
            compose.runOnIdle {
                scope.launch { call.connect { NovelLiveTurn { _, events -> callbacks = events; request } } }
            }
            compose.waitUntil(5000) { call.phase == LiveConversationPhase.Listening }
            compose.runOnIdle {
                repeat(3) { call.acceptFrame(voice) }
                callbacks.onUserTranscript("Demo", true)
                assertTrue(call.fromUser)
                assertEquals(0f, call.mouthOpening())
                call.finishSpeaking()
                callbacks.onAssistantTranscript("（微笑）「继续。」", true)
                callbacks.onAudioDelta(ByteArray(96000) { 10 })
                callbacks.onCompleted()
                assertTrue(call.speaking)
                assertFalse(call.fromUser)
            }
            // 在同一帧读取表情、字幕和口型。等待界面空闲可能会错过短音频的后半段。
            compose.waitUntil(5000) {
                compose.runOnUiThread {
                    if (call.beat.face == LiveCue.JOY && call.subtitle == "（微笑") {
                        assertEquals(0f, call.mouthOpening())
                        true
                    } else false
                }
            }
            compose.waitUntil(5000) {
                compose.runOnUiThread { call.subtitle.contains("继续") && call.mouthOpening() > 0f }
            }
            compose.waitUntil(5000) { call.phase == LiveConversationPhase.Listening }
            compose.runOnIdle {
                assertEquals("（微笑）「继续。」", call.subtitle)
                assertEquals(0f, call.mouthOpening())
                assertTrue(request.isCancelled)
            }
        } finally {
            compose.runOnIdle {
                call.release()
                scope.cancel()
            }
        }
    }

    @Test fun longDialogueCanBeReadAcrossPages() {
        val opening = "海风吹过石阶，远处的灯塔亮了起来。\n「再等一会儿吧。听说今晚，能在这里看见流星。」"
        lines.value = listOf(line("long", opening + "<||>" + "Sample text. ".repeat(120)))
        start()
        compose.mainClock.advanceTimeBy(5000)
        compose.waitForIdle()
        compose.onNodeWithText(opening).assertIsDisplayed()
        icon(R.string.novel_next).performClick()
        compose.onNodeWithText("Sample", substring = true).assertIsDisplayed()
        icon(R.string.novel_previous).performClick()
        compose.onNodeWithText(opening).assertIsDisplayed()
    }

    @Test fun pagesChoiceAndExit() {
        start()
        compose.onNodeWithText("Second").assertIsDisplayed()
        compose.mainClock.advanceTimeBy(1600)
        icon(R.string.novel_next).performClick()
        compose.onNodeWithText("Last").assertIsDisplayed()
        compose.onNodeWithText("留下来看流星").performClick()
        icon(R.string.novel_exit).performClick()
        compose.runOnIdle {
            assertEquals(listOf("留下来看流星" to "choice"), sent)
            assertTrue(exited)
        }
    }

    @Test fun historyStaysOnTheSelectedMessageWhenMoreArrive() {
        start()
        icon(R.string.novel_history).performClick()
        compose.onNode(hasText(compose.activity.getString(R.string.novel_newest)) and !hasClickAction())
            .assertIsDisplayed()
        byText(R.string.novel_older).assertIsDisplayed()
        compose.onNodeWithText("First").performClick()
        compose.runOnIdle { lines.value = listOf(line("old", "Earlier")) + lines.value + line("c", "Later") }
        compose.onNodeWithText("First").assertIsDisplayed()
        byText(R.string.novel_latest).performClick()
        compose.onNodeWithText("Later").assertIsDisplayed()
        icon(R.string.novel_hide).performClick()
        compose.onNodeWithText("Later").assertDoesNotExist()
        compose.onNode(isDialog()).performTouchInput { click(center) }
        compose.onNodeWithText("Later").assertIsDisplayed()
    }

    @Test fun continuationOpensAtTheBeginningOfTheNewPassage() {
        lines.value = listOf(line("id", "Opening"))
        start()
        icon(R.string.rp_continue_writing).performClick()
        compose.runOnIdle {
            assertTrue(continued)
            assertTrue(sent.isEmpty())
            lines.value = listOf(line("id", "Opening\n\n---\n\nNew passage<||>Final passage"))
        }
        compose.onNodeWithText("New passage").assertIsDisplayed()
    }

    @Test fun typingSubmitsOnlyThePlayersOwnText() {
        lines.value = listOf(line("id", "Opening"))
        start()
        compose.onNode(hasSetTextAction()).performTextReplacement("Custom")
        icon(R.string.chat_send).performClick()
        compose.runOnIdle { assertEquals(listOf("Custom" to null), sent) }
    }

    @Test fun automaticPagingStopsWithoutSending() {
        start()
        byText(R.string.novel_auto).performClick()
        compose.mainClock.advanceTimeBy(6500)
        compose.onNodeWithText("Last").assertIsDisplayed()
        compose.runOnIdle { assertTrue(sent.isEmpty()); assertFalse(continued) }
    }

    @Test fun replayFollowsAudioAcrossPagesWithAutoOff() {
        // 本地三秒静音，走真实解码和播放时钟，避免依赖网络合成。
        val file = java.io.File.createTempFile("dialogue", ".wav", compose.activity.cacheDir)
        val pcmSize = 3 * 16000 * 2
        val wav = java.nio.ByteBuffer.allocate(44 + pcmSize).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        wav.put("RIFF".toByteArray()).putInt(36 + pcmSize).put("WAVEfmt ".toByteArray())
        wav.putInt(16).putShort(1).putShort(1).putInt(16000).putInt(32000).putShort(2).putShort(16)
        wav.put("data".toByteArray()).putInt(pcmSize)
        file.writeBytes(wav.array())
        try {
            session.value = session.value.copy(ttsConfig = session.value.ttsSettings(enabled = true))
            val text = "First<||>Middle<||>Final"
            lines.value = listOf(NovelLine("clip", "Demo", null,
                Message("clip", "assistant", text, audioUrl = file.toURI().toString())))
            start()
            compose.mainClock.advanceTimeBy(2000)
            icon(R.string.novel_next).performClick()
            compose.onNodeWithText("Middle").assertIsDisplayed()
            icon(R.string.novel_voice).performClick()
            fun awaitPage(page: String) {
                compose.waitUntil(8000) { compose.onAllNodesWithText(page).fetchSemanticsNodes().isNotEmpty() }
            }
            awaitPage("First")
            awaitPage("Middle")
            awaitPage("Final")
            compose.waitUntil(5000) {
                compose.onAllNodesWithContentDescription(compose.activity.getString(R.string.novel_voice))
                    .fetchSemanticsNodes().isNotEmpty()
            }
            compose.mainClock.advanceTimeBy(6000)
            compose.onNodeWithText("Final").assertIsDisplayed()
            byText(R.string.novel_auto).assertIsDisplayed()
            compose.runOnIdle { assertTrue(sent.isEmpty()); assertFalse(continued) }
        } finally {
            file.delete()
        }
    }

    @Test fun onlyLeftSwipeOpensReader() {
        var count = 0
        compose.setContent {
            Box(Modifier.fillMaxSize().testTag("chat").novelSwipe(true, "open") { count++ }) {
                LazyColumn(Modifier.fillMaxSize()) {
                    items(2) { Box(Modifier.fillParentMaxSize().clickable { count += 10 }) }
                }
            }
        }
        val chat = compose.onNodeWithTag("chat")
        chat.performTouchInput { swipeUp() }
        compose.runOnIdle { assertEquals(0, count) }
        chat.performTouchInput { swipeRight() }
        compose.runOnIdle { assertEquals(0, count) }
        chat.performTouchInput { swipeLeft() }
        compose.runOnIdle { assertEquals(1, count) }
    }

    @Test fun settingsChangePlotAndSpeechWithoutSending() {
        lines.value = listOf(line("id", "海风吹过石阶，远处的灯塔亮了起来。"))
        start()
        compose.mainClock.advanceTimeBy(2500)
        compose.onNodeWithText("沿着海岸散步").assertIsDisplayed()
        icon(R.string.chat_voice_input).assertIsDisplayed()
        icon(R.string.novel_settings).performClick()
        byText(R.string.novel_portrait).performClick()
        byText(R.string.novel_static_portrait).assertIsSelected()
        byText(R.string.novel_live_model).performClick().assertIsSelected()
        byText(R.string.live_actor_import).assertIsDisplayed()
        byText(R.string.novel_cutout).assertDoesNotExist()
        byText(R.string.novel_static_portrait).performClick().assertIsSelected()
        byText(R.string.novel_cutout).assertIsDisplayed()
        byText(R.string.novel_opacity).performScrollTo().assertIsDisplayed()
        byText(R.string.novel_sound).performClick()
        compose.onAllNodes(isToggleable())[0].performClick()
        compose.onAllNodes(isToggleable())[1].performClick()
        icon(R.string.common_done).performClick()
        compose.onNodeWithText("留下来看流星").assertDoesNotExist()
        icon(R.string.novel_voice).assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(false, session.value.plotMode)
            assertTrue(session.value.ttsOn)
            assertTrue(sent.isEmpty())
        }
    }

    @Test fun differentSpeakersRememberSeparateLayers() {
        val prefs = com.nekobot.app.ServiceContainer.prefs.novel
        val a = prefs.key("demo", "a")
        val b = prefs.key("demo", "b")
        val original = prefs.read(a)
        val other = prefs.read(b)
        try {
            val changed = original.copy(scale = 1.4f, opacity = 0.6f, x = -.4f, y = .2f, cutout = true)
            prefs.save(a, changed)
            val liveKey = prefs.key(java.util.UUID.randomUUID().toString(), "live")
            val live = prefs.readLive(liveKey, changed)
            assertFalse(live.cutout)
            assertEquals(changed.scale, live.scale)
            prefs.save(liveKey, live.copy(scale = 2f))
            assertEquals(2f, prefs.readLive(liveKey, changed).scale)
            assertEquals(changed, prefs.read(a))
            assertEquals(other, prefs.read(b))
        } finally {
            prefs.save(a, original)
        }
    }

    @Test fun replacingImagePreservesOriginalAndResetRemovesCopy() {
        val context = compose.activity
        val prefs = com.nekobot.app.ServiceContainer.prefs.novel
        val file = java.io.File.createTempFile("demo", ".jpg", context.cacheDir)
        val key = prefs.key("demo", file.name)
        val initial = prefs.read(key)
        try {
            context.resources.openRawResource(R.drawable.novel_coast).use { input ->
                file.outputStream().use { input.copyTo(it) }
            }
            val uri = androidx.core.content.FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file)
            val layer = kotlinx.coroutines.runBlocking { prefs.replace(key, initial, uri) }
            assertEquals(layer, prefs.read(key))
            val copy = java.io.File(java.net.URI(requireNotNull(layer?.image)))
            assertTrue(copy.length() > 0)
            assertEquals(file.length(), copy.length())
            file.writeText("invalid")
            assertNull(kotlinx.coroutines.runBlocking { prefs.replace(key, initial, uri) })
            assertEquals(layer, prefs.read(key))
            prefs.save(key, initial)
            assertFalse(copy.exists())
            assertTrue(file.exists())
        } finally {
            prefs.save(key, initial)
            file.delete()
        }
    }
}
