package app.lianxu.independent

import android.content.Context
import android.graphics.Bitmap
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.*
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.cert.Certificate
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.HttpsURLConnection
import org.junit.*
import org.junit.Assert.*

class ChatBubbleReadAloudUiTest {
    @get:Rule(order=0) val fixture=MockChatFixture()
    @get:Rule(order=1) val ui=createAndroidComposeRule<LianxuActivity>()
    private fun tag(name:String)=ui.onNodeWithTag(name,true)
    private val inst get()=InstrumentationRegistry.getInstrumentation()
    private val app get()=inst.targetContext
    private val role="seed-lin"

    @Test fun lightGuidesAndCachedSpeech() = exercise(false)
    @Test fun darkGuidesAndCachedSpeech() = exercise(true)

    private fun exercise(dark:Boolean) {
        check(app.packageName=="app.lianxu.independent.test")
        val segment="晚饭记得趁热吃。"
        val account=BreezeVoiceAccount(app)
        val prefs=app.getSharedPreferences("breezeblue-roles",Context.MODE_PRIVATE)
        val snapshot=prefs.all.toMap()
        val key="synthetic-read-${System.nanoTime()}"
        val owner=stableDigest(key)
        val vault=ModelVault(app,"breezeblue-speech")
        val previous=AppServices.voiceConnections
        val calls=AtomicInteger()
        val audio=inst.context.assets.open("voice/modulated-tone.mp3").use { it.readBytes() }
        try {
            prefs.edit().clear().commit()
            AppServices.voiceConnections=HttpsConnectionFactory { url ->
                check(url.path.contains("/text-to-speech/"))
                calls.incrementAndGet()
                object:HttpsURLConnection(url) {
                    override fun connect() {}
                    override fun disconnect() {}
                    override fun usingProxy()=false
                    override fun getCipherSuite()="fixture"
                    override fun getLocalCertificates():Array<Certificate>?=null
                    override fun getServerCertificates():Array<Certificate> = emptyArray()
                    override fun getOutputStream()=ByteArrayOutputStream()
                    override fun getResponseCode()=200
                    override fun getContentType()="audio/mpeg"
                    override fun getInputStream()=audio.inputStream()
                }
            }
            lateinit var vm:AppState
            ui.runOnUiThread { vm=ViewModelProvider(ui.activity)[AppState::class.java] }
            ui.waitUntil(15000){vm.ready}
            val turn=runBlocking { Store(app,fixture.database).use { store ->
                val ledger=ChatLedger(store)
                val started=ledger.begin(role,"我到家了。","local")
                check(ledger.finish(started.id,1,"开饭啦。\n\n"+segment))
                ledger.all().single { it.id==started.id }
            } }
            runBlocking(Dispatchers.Main) { vm.refreshChat() }
            ui.runOnUiThread {
                vm.open("chat",role)
                ui.activity.setContent {
                    CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density,1.3f)) {
                        Box(Modifier.width(320.dp).fillMaxHeight().testTag("speech-viewport")) { LianxuTheme(dark){ ui.activity.Lianxu(vm, ui.activity::finish) } }
                    }
                }
            }
            fun shot(stage:String) {
                val dir=File(app.getExternalFilesDir(null),"read-aloud").apply { mkdirs() }
                val bitmap=tag("speech-viewport").captureToImage().asAndroidBitmap()
                try {
                    File(dir,"$stage-${if(dark)"dark" else "light"}-320dp-1.3x.png").outputStream().use {
                        assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG,100,it))
                    }
                } finally { bitmap.recycle() }
            }
            val bubble=tag("bubble-${turn.assistantMessageId}-1")
            fun hold() { bubble.performScrollTo().performTouchInput { longClick() } }
            fun speak() { hold();tag("chat-menu-speak").performClick() }
            tag("bubble-${turn.userMessageId}-0").performScrollTo().performTouchInput { longClick() }
            tag("chat-menu-quote").assertExists()
            tag("chat-menu-speak").assertDoesNotExist()
            tag("chat-menu-dismiss").performClick()
            hold()
            for(id in listOf("copy","quote","speak")) tag("chat-menu-$id").assertIsDisplayed()
            shot("menu")
            tag("chat-menu-speak").performClick()
            tag("config-tab-voice").assertIsSelected()
            tag("voice-guide-banner").assertIsDisplayed()
            shot("guide")
            tag("config-back").performClick()
            bubble.assertExists()
            assertEquals(ManualSpeechStatus.NeedVoiceService,account.manualSpeechStatus(role))
            vault.save(ModelConfig("tts-$owner","合成测试","custom","https://example.invalid","local"),key)
            prefs.edit().putString("account",owner).putBoolean("ready",true).putString("voices","[]").commit()
            assertEquals(ManualSpeechStatus.NeedVoiceService,account.manualSpeechStatus(role))
            prefs.edit().putString("voices","""[{"id":"v","name":"本地样音"}]""").commit()
            assertEquals(ManualSpeechStatus.NeedRoleVoice,account.manualSpeechStatus(role))
            speak()
            tag("role-voice-guide-banner").assertIsDisplayed()
            tag("voice-choose").performScrollTo().performClick()
            ui.onNodeWithText("本地样音").performClick()
            tag("back").performClick()
            assertFalse(account.enabled(role))
            assertEquals(0,calls.get())
            fun playing() = ui.waitUntil(10000){ui.onAllNodesWithText("正在朗读",substring=true).fetchSemanticsNodes().isNotEmpty()}
            speak()
            playing()
            tag("chat-speak-pill").performScrollTo().assertIsDisplayed()
            shot("playing")
            hold()
            ui.onNodeWithTag("chat-menu-speak").assertTextContains("停止").performClick()
            tag("chat-speak-pill").assertDoesNotExist()
            speak()
            playing()
            tag("chat-speak-pill").performClick()
            speak()
            playing()
            ui.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED)
            ui.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
            tag("chat-speak-pill").assertDoesNotExist()
            assertEquals(1,calls.get())
            prefs.edit().putString("blocked:$owner:$role","v").commit()
            assertEquals(ManualSpeechStatus.NeedRoleVoice,account.manualSpeechStatus(role))
            prefs.edit().remove("blocked:$owner:$role").putString("voices","""[{"id":"other","name":"其他"}]""").commit()
            assertEquals(ManualSpeechStatus.NeedRoleVoice,account.manualSpeechStatus(role))
        } finally {
            AppServices.voiceConnections=previous
            vault.delete("tts-$owner")
            val edit=prefs.edit().clear()
            snapshot.forEach { (k,v)->when(v){is String->edit.putString(k,v);is Boolean->edit.putBoolean(k,v);is Long->edit.putLong(k,v);is Int->edit.putInt(k,v)} }
            edit.commit()
        }
    }
}
