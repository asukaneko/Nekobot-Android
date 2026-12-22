package app.lianxu.independent

import android.content.Context
import android.view.KeyEvent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** Real Compose navigation on Android 15: repeated opens and both top-bar/system back paths. */
class V202NavigationReturnUiTest {
    @get:Rule(order = 0) val fixture = MockChatFixture()
    @get:Rule(order = 1) val ui = createAndroidComposeRule<LianxuActivity>()
    private val inst get() = InstrumentationRegistry.getInstrumentation()
    private val context get() = inst.targetContext
    private lateinit var vm: AppState

    private fun waitTag(tag: String, timeout: Long = 10_000) =
        ui.waitUntil(timeout) { runCatching { ui.onNodeWithTag(tag).assertExists() }.isSuccess }

    private fun openChat(role: String) {
        ui.runOnIdle { vm = ViewModelProvider(ui.activity)[AppState::class.java] }
        ui.waitUntil(20_000) { vm.ready }
        ui.runOnIdle { vm.open("chat", role) }
        waitTag("chat-role-detail", 20_000)
    }

    private fun doubleTapRoleName(role: String) {
        waitTag("chat-role-detail")
        ui.onNodeWithTag("chat-role-detail").performTouchInput { doubleClick(delayMillis = 40) }
        ui.waitUntil(8_000) { vm.page == "detail" }
        // Repeat the same-page open to catch return-state self-overwrite even if the second tap lands late.
        ui.runOnIdle { vm.open("detail", role) }
        ui.waitForIdle()
        assertEquals("detail", vm.page)
    }

    private fun enableDirectorAndGuidance() {
        waitTag("voice-director-toggle")
        if (runCatching { ui.onNodeWithTag("voice-director-guidance-row").assertExists() }.isFailure) {
            ui.onNodeWithTag("voice-director-toggle").performScrollTo().performClick()
        }
        waitTag("voice-director-guidance-row")
        ui.onNodeWithTag("voice-director-guidance-row").performScrollTo().performClick()
        waitTag("voice-director-guidance-auto")
        ui.onNodeWithTag("voice-director-guidance-auto").assertExists()
    }

    private fun openVoiceViaQuickTools() {
        waitTag("chat-tools")
        ui.onNodeWithTag("chat-tools").performClick()
        waitTag("chat-tools-panel")
        waitTag("quick-role-voice")
        ui.onNodeWithTag("quick-role-voice").performClick()
        waitTag("quick-setup-voice")
        ui.onNodeWithTag("quick-setup-voice").performScrollTo().performClick()
        ui.waitUntil(8_000) { vm.page == "role-voice" }
        waitTag("voice-director-toggle")
    }

    private fun pressSystemBack() {
        inst.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        ui.waitForIdle()
    }

    private fun withCleanVoicePrefs(block: () -> Unit) {
        val prefs = context.getSharedPreferences("breezeblue-roles", Context.MODE_PRIVATE)
        val previous = prefs.all.toMap()
        prefs.edit().clear().commit()
        try {
            block()
        } finally {
            val edit = prefs.edit().clear()
            for ((key, value) in previous) {
                when (value) {
                    is Boolean -> edit.putBoolean(key, value)
                    is String -> edit.putString(key, value)
                    is Long -> edit.putLong(key, value)
                    is Float -> edit.putFloat(key, value)
                    is Int -> edit.putInt(key, value)
                    is Set<*> -> @Suppress("UNCHECKED_CAST") edit.putStringSet(key, value as Set<String>)
                }
            }
            edit.commit()
        }
    }

    @Test fun detailAndVoiceRepeatedOpensReturnToChatByTopBarAndSystemBack() = withCleanVoicePrefs {
        val role = "seed-lin"
        openChat(role)
        doubleTapRoleName(role)
        ui.onNodeWithTag("role-voice-open").performScrollTo().performClick()
        ui.waitUntil(8_000) { vm.page == "role-voice" }
        enableDirectorAndGuidance()
        ui.onNodeWithTag("back").performClick()
        ui.waitUntil(8_000) { vm.page == "detail" }
        assertEquals("detail", vm.page)
        ui.onNodeWithTag("back").performClick()
        ui.waitUntil(8_000) { vm.page == "chat" }
        assertEquals(role, vm.activeId)
        waitTag("chat-role-detail")

        doubleTapRoleName(role)
        ui.onNodeWithTag("role-voice-open").performScrollTo().performClick()
        ui.waitUntil(8_000) { vm.page == "role-voice" }
        enableDirectorAndGuidance()
        ui.onNodeWithTag("back").performClick()
        ui.waitUntil(8_000) { vm.page == "detail" }
        pressSystemBack()
        ui.waitUntil(8_000) { vm.page == "chat" }
        assertEquals(role, vm.activeId)
        waitTag("chat-role-detail")
    }

    @Test fun quickToolsDirectVoiceSettingsReturnToChatByTopBarAndSystemBack() = withCleanVoicePrefs {
        val role = "seed-lin"
        openChat(role)
        openVoiceViaQuickTools()
        assertNull(vm.voiceGuideNotice)
        enableDirectorAndGuidance()
        ui.onNodeWithTag("back").performClick()
        ui.waitUntil(8_000) { vm.page == "chat" }
        assertEquals(role, vm.activeId)
        waitTag("chat-tools")

        openVoiceViaQuickTools()
        assertNull(vm.voiceGuideNotice)
        enableDirectorAndGuidance()
        pressSystemBack()
        ui.waitUntil(8_000) { vm.page == "chat" }
        assertEquals(role, vm.activeId)
    }
}
