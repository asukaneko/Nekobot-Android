package app.lianxu.independent

import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.util.Log
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File

class SystemBarContrastUiTest {
    @get:Rule(order=0) val fixture=MockChatFixture()
    @get:Rule(order=1) val ui=createAndroidComposeRule<LianxuActivity>()

    @Test fun realActivityCandidateAndBackupMatchSystemBarIconsToTheirBackground(){
        lateinit var vm:AppState
        ui.activityRule.scenario.onActivity{vm=ViewModelProvider(it)[AppState::class.java]}
        ui.waitUntil(20000){vm.ready}
        runBlocking {
            val repo=vm.processing
            val role="seed-lin"
            val ledger=ChatLedger(repo.store)
            val turn=ledger.begin(role,"我现在常去河边的新书店。","fixture")
            check(ledger.finish(turn.id,turn.attempt,"下次一起去。"))
            val src=repo.sources(role).last()
            val original=StoredMemory("bookstore",role,MemoryCategory.STATE_FACT,"常去城北的旧书店",about=MemoryAbout.USER)
            val evidence=MemoryEvidence(src.source,"user",src.user.text,src.user.text,src.user.created,src.zone)
            val proposal=original.copy(text="现在更常去河边的新书店",evidence=listOf(evidence))
            repo.tx{db->
                repo.saveMemory(db,original)
                repo.candidate(db,role,original.id,proposal,"聊天里提到了新的地点","bar-test")
            }
            vm.refreshProcessing()
        }
        ui.runOnIdle{vm.open("processing-role","seed-lin")}
        ui.waitUntil(15000){ui.onAllNodesWithTag("memory-browser").fetchSemanticsNodes().isNotEmpty()}
        ui.waitUntil(15000){ui.onAllNodesWithTag("memory-review-shortcut").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("memory-review-shortcut").performClick()
        ui.onNodeWithText("1 / 1").assertIsDisplayed()
        ui.onNodeWithText("常去城北的旧书店").assertIsDisplayed()
        ui.onNodeWithText("现在更常去河边的新书店").assertIsDisplayed()
        ui.onNodeWithText("查看原话").assertIsDisplayed()
        verifyBars("candidate")
        ui.runOnIdle{vm.open("role-archive")}
        ui.onNodeWithTag("backup-page-help").assertIsDisplayed()
        verifyBars("backup")
        val inst=InstrumentationRegistry.getInstrumentation()
        val result=android.app.Instrumentation.ActivityResult(android.app.Activity.RESULT_OK,
            android.content.Intent().setData(android.net.Uri.parse("content://${archiveFixtureAuthority()}/linche")))
        val monitor=inst.addMonitor(android.content.IntentFilter(android.content.Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(android.content.Intent.CATEGORY_OPENABLE);addDataType("*/*")
        },result,true)
        try {
            ui.onNodeWithTag("archive-open").performScrollTo().performClick()
            ui.waitUntil(20000){ui.onAllNodesWithTag("archive-mode-add").fetchSemanticsNodes().isNotEmpty()}
            ui.onNodeWithTag("archive-mode-add").performClick()
            ui.onNodeWithTag("archive-preview").performScrollTo().performClick()
            ui.waitUntil(20000){ui.onAllNodesWithTag("archive-impact").fetchSemanticsNodes().isNotEmpty()}
            ui.onNodeWithTag("archive-import").performScrollTo().assertIsDisplayed()
            verifyBars("backup-preview")
        } finally {inst.removeMonitor(monitor)}
    }

    private fun verifyBars(page:String){
        val inst=InstrumentationRegistry.getInstrumentation()
        var dark=false
        var top=0
        var bottom=0
        ui.waitForIdle()
        ui.activityRule.scenario.onActivity{activity->
            dark=activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK==Configuration.UI_MODE_NIGHT_YES
            val window=activity.window
            val controller=WindowCompat.getInsetsController(window,window.decorView)
            assertEquals("状态栏图标",!dark,controller.isAppearanceLightStatusBars)
            assertEquals("导航栏图标",!dark,controller.isAppearanceLightNavigationBars)
            val insets=requireNotNull(ViewCompat.getRootWindowInsets(window.decorView))
            top=insets.getInsets(WindowInsetsCompat.Type.statusBars()).top
            bottom=insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
        }
        val image=requireNotNull(inst.uiAutomation.takeScreenshot())
        try {
            val theme=if(dark)"dark" else "light"
            val dir=File(inst.targetContext.getExternalFilesDir(null),"system-bars").apply{mkdirs()}
            File(dir,"$page-$theme.png").outputStream().use{check(image.compress(Bitmap.CompressFormat.PNG,100,it))}
            fun checkBand(label:String,from:Int,to:Int){
                assertTrue("系统栏可见",to>from)
                val colors=mutableMapOf<Int,Int>()
                for(y in from until to step 2)for(x in 0 until image.width step 2){
                    val color=image.getPixel(x,y) or Color.BLACK
                    colors[color]=(colors[color]?:0)+1
                }
                val bg=colors.maxBy{it.value}.key
                val ink=colors.filterValues{it>=8}.keys.maxBy{ColorUtils.calculateContrast(it,bg)}
                val contrast=ColorUtils.calculateContrast(ink,bg)
                Log.i("SystemBarQA","$page $theme $label bg=${Integer.toHexString(bg)} ink=${Integer.toHexString(ink)} contrast=$contrast")
                assertEquals("$label 背景亮度",dark,ColorUtils.calculateLuminance(bg)<0.3)
                assertTrue("$label 可见图标与底色对比度 $contrast",contrast>=3.0)
            }
            checkBand("status",0,top)
            checkBand("navigation",image.height-bottom,image.height)
        } finally {image.recycle()}
    }
}
