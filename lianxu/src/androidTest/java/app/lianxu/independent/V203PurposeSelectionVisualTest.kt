package app.lianxu.independent

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelStore
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.*
import org.junit.Assert.*
import java.io.File

/** Approved v2.0.3 PurposeSelection layout: wide configuration name and model ID remain readable, with real device screenshots. */
class V203PurposeSelectionVisualTest {
    @get:Rule val ui=createAndroidComposeRule<ComponentActivity>()
    private val context get()=InstrumentationRegistry.getInstrumentation().targetContext
    private val namespace="v203-purpose-${System.nanoTime()}"
    private val store=ViewModelStore()
    private val dark=mutableStateOf(false)
    private lateinit var state:ModelConfigState
    private val chat=ModelConfig("wide-chat","日常聊天","deepseek","https://api.deepseek.com","deepseek-v4.1-flash")
    private val embedding=ModelConfig("wide-embed","OpenCode Go · 向量","opencode-go","https://opencode.ai/inference/go/openai/v1","qwen3-embedding-8b",64000,2048,embedding=true)
    private val evidence get()=File(context.getExternalFilesDir(null),"evidence-v203").apply{mkdirs()}

    @Before fun setup(){
        val vault=ModelVault(context,namespace)
        vault.save(chat,"synthetic-only");vault.save(embedding,"synthetic-only")
        vault.setPurpose(ModelPurpose.CHAT,chat.id);vault.setPurpose(ModelPurpose.EMBEDDING,embedding.id)
        ui.runOnIdle{
            state=ModelConfigState(ui.activity.application,object:ModelDirectoryClient{
                override suspend fun request(config:ModelConfig,key:String,fetchModels:Boolean):ConfigResult=error("no network")
            },namespace)
            store.put("state",state)
        }
        ui.runOnIdle{state.refresh()}
        ui.waitUntil(10000){state.configs.size==2&&state.purposes[ModelPurpose.CHAT]==chat.id&&state.purposes[ModelPurpose.EMBEDDING]==embedding.id&&!state.busy}
    }

    @After fun cleanup(){
        ui.runOnIdle{store.clear()}
        ModelVault(context,namespace).list().forEach{ModelVault(context,namespace).delete(it.id)}
        runCatching{context.getSharedPreferences(ModelCatalogStore.prefsName(namespace),android.content.Context.MODE_PRIVATE).edit().clear().commit()}
        ModelCatalogCache.resetForTest()
    }

    private fun render(scale:Float=1f,widthDp:Int=411){
        ui.setContent{LianxuTheme(dark.value){
            val density=LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density,scale)){
                Box(Modifier.fillMaxSize().background(ChatBackground)){
                    Column(Modifier.width(widthDp.dp).fillMaxHeight().testTag("purpose-visual").verticalScroll(rememberScrollState()).padding(16.dp)){PurposeSelection(state)}
                }
            }
        }}
        ui.waitForIdle()
    }

    private fun shot(name:String){
        ui.waitForIdle();android.os.SystemClock.sleep(250)
        val bitmap=InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
        File(evidence,name).outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)}
        bitmap.recycle()
    }

    private fun layoutOf(text:String):TextLayoutResult{
        val layouts=mutableListOf<TextLayoutResult>()
        ui.onNodeWithText(text,useUnmergedTree=true).performSemanticsAction(SemanticsActions.GetTextLayoutResult){assertTrue(it(layouts))}
        return layouts.single()
    }

    @Test fun wideNameAndModelIdRenderCleanlyInLightAndDark(){
        render()
        ui.onNodeWithTag("purpose-select-embedding").assertIsDisplayed()
            .assertTextContains("OpenCode Go · 向量",substring=true)
            .assertTextContains("qwen3-embedding-8b",substring=true)
        ui.onNodeWithTag("purpose-dot-embedding",useUnmergedTree=true).assertExists()
        val name=layoutOf("OpenCode Go · 向量");assertFalse(name.isLineEllipsized(0));assertFalse(name.didOverflowHeight)
        val model=layoutOf("qwen3-embedding-8b");assertFalse(model.isLineEllipsized(0));assertFalse(model.didOverflowHeight)
        val detail=layoutOf("帮助更准确地翻找旧记忆，不配也能正常用");assertFalse(detail.didOverflowHeight)
        shot("purpose_selection_light.png")
        ui.runOnIdle{dark.value=true};ui.waitForIdle()
        ui.onNodeWithTag("purpose-select-embedding").assertIsDisplayed()
        ui.onNodeWithTag("purpose-dot-embedding",useUnmergedTree=true).assertExists()
        assertFalse(layoutOf("qwen3-embedding-8b").isLineEllipsized(0))
        shot("purpose_selection_dark.png")
    }

    @Test fun narrowDoubleFontKeepsDotAndModelIdVisible(){
        ui.runOnIdle{dark.value=true}
        render(scale=2f,widthDp=360)
        val row=ui.onNodeWithTag("purpose-select-embedding").fetchSemanticsNode().boundsInRoot
        val dot=ui.onNodeWithTag("purpose-dot-embedding",useUnmergedTree=true).fetchSemanticsNode().boundsInRoot
        assertTrue("green dot must remain inside the row: $dot / $row",dot.left>=row.left-0.5f&&dot.right<=row.right+0.5f&&dot.top>=row.top-0.5f&&dot.bottom<=row.bottom+0.5f)
        assertTrue(dot.width>0f&&dot.height>0f)
        ui.onNodeWithText("帮助更准确地翻找旧记忆，不配也能正常用",useUnmergedTree=true).assertExists()
        ui.onNodeWithText("qwen3-embedding-8b",useUnmergedTree=true).assertExists()
    }
}
