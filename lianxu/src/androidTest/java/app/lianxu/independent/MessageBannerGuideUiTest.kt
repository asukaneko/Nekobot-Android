package app.lianxu.independent

import android.app.Notification
import android.app.NotificationManager
import android.graphics.Bitmap
import androidx.activity.compose.setContent
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.*
import org.junit.Assert.*
import java.io.File

class MessageBannerGuideUiTest {
    @get:Rule(order=0) val mock=MockChatFixture()
    @get:Rule(order=1) val ui=createAndroidComposeRule<LianxuActivity>()
    private val inst=InstrumentationRegistry.getInstrumentation()
    private val context=inst.targetContext
    private val manager=context.getSystemService(NotificationManager::class.java)

    @Before fun enableTestNotifications() {
        inst.uiAutomation.grantRuntimePermission(context.packageName, android.Manifest.permission.POST_NOTIFICATIONS)
    }

    private fun toolbox(dark:Boolean, permissionContext:android.content.Context?=null) {
        ui.activityRule.scenario.onActivity { activity ->
            val vm=ViewModelProvider(activity)[AppState::class.java]
            vm.open("toolbox-contact")
            activity.setContent {
                androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalContext provides (permissionContext ?: activity)) {
                    LianxuTheme(dark) { activity.Lianxu(vm,activity::finish) }
                }
            }
        }
        ui.waitUntil(15000) { ui.onAllNodesWithTag("toolbox-banner-settings").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithTag("toolbox-banner-settings").performScrollTo()
    }

    private fun shot(name:String) {
        ui.waitForIdle()
        inst.uiAutomation.waitForIdle(250,4000)
        val image=if(name=="toolbox-contact-light") ui.onRoot().captureToImage().asAndroidBitmap() else inst.uiAutomation.takeScreenshot()
        val file=File(context.getExternalFilesDir("v75-screenshots"),"$name.png")
        file.outputStream().use { assertTrue(image.compress(Bitmap.CompressFormat.PNG,100,it)) }
        image.recycle()
    }

    private fun openSheet() {
        ui.onNodeWithTag("toolbox-banner-settings").performClick()
        ui.onNodeWithTag("banner-guide-primary").assertIsDisplayed()
    }

    @Test fun lightEntriesAndLiveNotification() {
        toolbox(false)
        openSheet()
        shot("banner-guide-light")
        try {
            ui.onNodeWithTag("banner-guide-test").assertIsEnabled().performClick()
            ui.waitUntil(5000) { manager.activeNotifications.any { it.tag==MessageNotifications.TEST_TAG && it.id==MessageNotifications.TEST_ID } }
            val n=manager.activeNotifications.single { it.tag==MessageNotifications.TEST_TAG }.notification
            assertEquals(CompanionNotifications.CHANNEL,n.channelId)
            assertEquals(NotificationManager.IMPORTANCE_HIGH,manager.getNotificationChannel(n.channelId).importance)
            assertEquals(MessageNotifications.TEST_TITLE,n.extras.getCharSequence(Notification.EXTRA_TITLE))
            assertEquals(MessageNotifications.TEST_BODY,n.extras.getCharSequence(Notification.EXTRA_TEXT))
            assertEquals(Notification.CATEGORY_MESSAGE,n.category)
            assertEquals(Notification.VISIBILITY_PRIVATE,n.visibility)
            assertNotNull(n.getLargeIcon())
            ui.onNodeWithText("已发出测试横幅",substring=true).assertIsDisplayed()
        } finally { manager.cancel(MessageNotifications.TEST_TAG,MessageNotifications.TEST_ID) }
        ui.onNodeWithTag("banner-guide-close").performClick()
        ui.onNodeWithTag("toolbox-banner-settings").assertIsDisplayed()
        shot("toolbox-contact-light")
        ui.onNodeWithTag("toolbox-contact-seed-lin").performScrollTo().performClick()
        ui.onNodeWithTag("companion-notification").assertDoesNotExist()
        ui.onNodeWithTag("contact-banner-settings").assertDoesNotExist()
        ui.onNodeWithTag("contact-battery-settings").performScrollTo().performClick()
        ui.onNodeWithTag("companion-background-hint").assertIsDisplayed()
        shot("battery-guide-light")
        ui.onNodeWithTag("companion-background-close").performClick()
        ui.onNodeWithTag("companion-background-hint").assertDoesNotExist()
    }

    @Test fun darkGuideAndSettingsDestinations() {
        toolbox(true)
        openSheet()
        shot("banner-guide-dark")
        for ((tag,action) in listOf("banner-guide-primary" to android.provider.Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS,
            "banner-guide-app-settings" to android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)) {
            ui.onNodeWithTag(tag).performClick()
            ui.waitUntil(10000) { shell("dumpsys activity activities").contains("act=$action") && inst.uiAutomation.rootInActiveWindow?.packageName=="com.android.settings" }
            if(tag=="banner-guide-primary") ui.waitUntil(5000) {
                inst.uiAutomation.rootInActiveWindow?.findAccessibilityNodeInfosByText("角色新消息")?.isNotEmpty()==true
            }
            shell("input keyevent KEYCODE_BACK")
            ui.waitUntil(10000) { inst.uiAutomation.rootInActiveWindow?.packageName==context.packageName }
        }
        ui.onNodeWithTag("banner-guide-close").performClick()
    }

    private fun shell(cmd:String)=android.os.ParcelFileDescriptor.AutoCloseInputStream(inst.uiAutomation.executeShellCommand(cmd))
        .bufferedReader().use { it.readText() }

    @Test fun firstPermissionGrantOpensGuide() {
        val permission = android.Manifest.permission.POST_NOTIFICATIONS
        val prefs = context.getSharedPreferences("lianxu-notification-permissions", android.content.Context.MODE_PRIVATE)
        val previous = prefs.contains("asked") to prefs.getBoolean("asked", false)
        var requests = 0
        val registry = object : androidx.activity.result.ActivityResultRegistry() {
            override fun <I, O> onLaunch(requestCode: Int, contract: androidx.activity.result.contract.ActivityResultContract<I, O>,
                                         input: I, options: androidx.core.app.ActivityOptionsCompat?) {
                assertEquals(permission, input)
                requests++
                dispatchResult(requestCode, true)
            }
        }
        val owner = object : androidx.activity.result.ActivityResultRegistryOwner {
            override val activityResultRegistry = registry
        }
        try {
            prefs.edit().remove("asked").commit()
            ui.activityRule.scenario.onActivity { activity ->
                val permissionContext = object : android.content.ContextWrapper(activity) {
                    override fun checkSelfPermission(name: String): Int =
                        if (name == permission && requests == 0) android.content.pm.PackageManager.PERMISSION_DENIED
                        else super.checkSelfPermission(name)
                }
                activity.setContent {
                    androidx.compose.runtime.CompositionLocalProvider(
                        androidx.compose.ui.platform.LocalContext provides permissionContext,
                        androidx.activity.compose.LocalActivityResultRegistryOwner provides owner
                    ) { LianxuTheme(false) { androidx.compose.foundation.layout.Column { MessageBannerEntry(true) } } }
                }
            }
            ui.onNodeWithTag("companion-notification").performClick()
            ui.onNodeWithTag("banner-guide-test").assertIsEnabled()
            assertEquals(1, requests)
            assertTrue(prefs.getBoolean("asked", false))
        } finally {
            val edit = prefs.edit()
            if (previous.first) edit.putBoolean("asked", previous.second) else edit.remove("asked")
            edit.commit()
        }
    }

    @Test fun enablingFromSystemSettingsOpensOnce() {
        val granted = java.util.concurrent.atomic.AtomicBoolean(false)
        val permissionContext = object : android.content.ContextWrapper(ui.activity) {
            override fun checkSelfPermission(name: String) =
                if (name == android.Manifest.permission.POST_NOTIFICATIONS && !granted.get()) android.content.pm.PackageManager.PERMISSION_DENIED
                else super.checkSelfPermission(name)
        }
        val prefs=context.getSharedPreferences("lianxu-notification-permissions",android.content.Context.MODE_PRIVATE)
        val asked=prefs.getBoolean("asked",false)
        try {
            prefs.edit().putBoolean("asked",true).commit()
            toolbox(false, permissionContext)
            openSheet()
            ui.onNodeWithTag("banner-guide-test").assertIsNotEnabled()
            ui.onNodeWithTag("banner-guide-close").performClick()
            ui.onNodeWithTag("companion-notification").performScrollTo().performClick()
            ui.waitUntil(10000) { inst.uiAutomation.rootInActiveWindow?.packageName=="com.android.settings" }
            granted.set(true)
            shell("input keyevent KEYCODE_BACK")
            ui.waitUntil(10000) { ui.onAllNodesWithTag("banner-guide-close").fetchSemanticsNodes().isNotEmpty() }
            ui.onNodeWithTag("banner-guide-test").assertIsEnabled()
            ui.onNodeWithTag("banner-guide-close").performClick()
            ui.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED)
            ui.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
            ui.onNodeWithTag("banner-guide-sheet").assertDoesNotExist()
        } finally {
            prefs.edit().putBoolean("asked",asked).commit()
        }
    }
}
