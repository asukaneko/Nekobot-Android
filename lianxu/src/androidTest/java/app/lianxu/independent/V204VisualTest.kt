package app.lianxu.independent

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.activity.compose.setContent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Real Android 15 screenshots for the approved v2.0.4 visual changes. */
class V204VisualTest {
    @get:Rule(order=0) val fixture=MockChatFixture()
    @get:Rule(order=1) val ui=createAndroidComposeRule<LianxuActivity>()
    private val context get()=InstrumentationRegistry.getInstrumentation().targetContext
    private val role="seed-lin"
    private lateinit var vm:AppState
    private val evidence get()=File(context.getExternalFilesDir(null),"evidence-v204").apply{mkdirs()}

    private class Immediate(private val vector:DoubleArray=doubleArrayOf(1.0,0.0)):MemoryEmbeddingClient {
        val requests=CopyOnWriteArrayList<List<String>>()
        override suspend fun embed(credential:ModelCredential,texts:List<String>,timeout:Int):List<DoubleArray>{requests+=texts;return texts.map{vector.copyOf()}}
    }
    private fun app():AppState{
        lateinit var value:AppState
        ui.activityRule.scenario.onActivity{value=ViewModelProvider(it)[AppState::class.java]}
        vm=value;ui.waitUntil(20_000){vm.ready}
        return vm
    }
    private fun waitTag(tag:String,timeout:Long=10_000)=ui.waitUntil(timeout){runCatching{ui.onNodeWithTag(tag).assertExists();true}.getOrDefault(false)}
    private fun hideIme(){
        ui.runOnIdle{ui.activity.getSystemService(android.view.inputmethod.InputMethodManager::class.java)
            .hideSoftInputFromWindow(ui.activity.window.decorView.windowToken,0)}
        ui.waitForIdle()
    }
    private fun shot(name:String){
        hideIme();SystemClock.sleep(350)
        val bitmap=InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
        try{File(evidence,name).outputStream().use{check(bitmap.compress(Bitmap.CompressFormat.PNG,100,it))}}finally{bitmap.recycle()}
    }
    private fun render(dark:Boolean){
        ui.activityRule.scenario.onActivity{it.setContent{LianxuTheme(dark){Lianxu(vm)}}}
        ui.waitForIdle()
    }
    private fun configure(config:ModelConfig){
        val vault=ModelVault(context,fixture.namespace)
        vault.save(config,"synthetic-only");vault.setPurpose(ModelPurpose.EMBEDDING,config.id)
    }
    private fun seedAndCache(rows:List<StoredMemory>,vectors:Map<String,DoubleArray>,cacheIds:Set<String>?=null)=runBlocking{
        vm.processing.tx{db->rows.forEach{vm.processing.saveMemory(db,it)}}
        val credential=requireNotNull(vm.modelAccess.credential(ModelPurpose.EMBEDDING))
        val index=MemoryVectorIndex(vm.processing,vm.modelAccess)
        vm.processing.tx{db->rows.filter{it.id in (cacheIds?:rows.map{it.id}.toSet())}.forEach{m->MemoryVectorStore.put(db,role,m.id,credential.stamp,index.fingerprint(m),vectors.getValue(m.id))}}
        vm.refreshProcessing()
    }

    @Test fun expressionTrayEmojiAndStickerScreenshots(){
        val prefs=context.getSharedPreferences("chat-emoji-tray",android.content.Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        try{
            app();ui.runOnIdle{vm.open("chat",role)};waitTag("message-input")
            ui.onNodeWithTag("chat-stickers").performClick();waitTag("sticker-tray")
            shot("expression_stickers_light.png")
            ui.onNodeWithTag("tray-tab-emoji").performClick();waitTag("emoji-grid")
            shot("expression_emoji_light.png")
            render(true)
            if(ui.onAllNodesWithTag("emoji-grid").fetchSemanticsNodes().isEmpty()){
                ui.onNodeWithTag("chat-stickers").performClick();waitTag("emoji-grid")
            }
            ui.onNodeWithTag("tray-tab-emoji").assertIsSelected()
            shot("expression_emoji_dark.png")
        }finally{prefs.edit().clear().commit()}
    }

    @Test fun vectorManageEntryAndVectorPageScreenshots(){
        app()
        configure(ModelConfig("v204-shot-embed","合成向量","qianfan","https://qianfan.baidubce.com/v2","embedding-v1",64000,2048,embedding=true))
        val normal=(0 until 4).map{i->StoredMemory("shot-m$i",role,MemoryCategory.STATE_FACT,"值得留住的记忆 $i",manual=true,about=MemoryAbout.USER)}
        val oversized=StoredMemory("shot-long",role,MemoryCategory.STATE_FACT,"长".repeat(1100),manual=true,about=MemoryAbout.USER)
        seedAndCache(normal+oversized,normal.associate{it.id to doubleArrayOf(1.0,0.0)},normal.take(2).map{it.id}.toSet())
        ui.runOnIdle{vm.vectorEmbeddingClient=Immediate();vm.vectorNetworkMetered={false}}
        ui.runOnIdle{vm.openMaintenance(role)}
        waitTag("memory-manage")
        ui.waitUntil(8000){vm.vectorBackfillStates.value[role]?.let{it.configured&&it.indexed==2&&it.indexable==4&&it.oversized==1}==true}
        ui.onNodeWithText("2 / 4 ›").assertExists()
        shot("memory_manage_vector_entry_light.png")
        ui.onNodeWithTag("memory-vector-entry").performClick();waitTag("memory-vector-page")
        ui.onNodeWithText("2 / 4 条").assertExists()
        shot("vector_backfill_light.png")
        render(true)
        if(ui.onAllNodesWithTag("memory-browser").fetchSemanticsNodes().isNotEmpty()||ui.onAllNodesWithTag("memory-timeline").fetchSemanticsNodes().isNotEmpty()){
            waitTag("memory-maintenance");ui.onNodeWithTag("memory-maintenance").performClick()
        }
        waitTag("memory-manage")
        ui.waitUntil(8000){vm.vectorBackfillStates.value[role]?.let{it.configured&&it.indexed==2&&it.indexable==4}==true}
        ui.onNodeWithTag("memory-vector-entry").performClick();waitTag("memory-vector-page")
        shot("vector_backfill_dark.png")
    }

    @Test fun semanticSearchDetailEntryAndSimilarPageScreenshots(){
        app()
        configure(ModelConfig("v204-shot-sem","合成语义向量","custom","https://example.invalid/v1","mock-embed",64000,2048,embedding=true))
        val texts=listOf("想去海边看日落","海边日落真好看","周末去海边散步","黄昏的海风很舒服","喜欢看落日","想喝热乎乎的乌龙茶","雨夜适合听老歌","清晨去公园散步")
        val rows=texts.mapIndexed{i,t->StoredMemory("shot-s$i",role,MemoryCategory.EXPERIENCE_MEMORY,t,manual=true,about=MemoryAbout.USER,createdAt=1_800_000_000_000L+(if(i==0)100 else i))}
        val vectors=rows.mapIndexed{i,m->m.id to if(i==0)doubleArrayOf(1.0,0.0) else doubleArrayOf(cos(i*12*PI/180),sin(i*12*PI/180))}.toMap()
        val fake=Immediate();ui.runOnIdle{vm.vectorEmbeddingClient=fake;vm.vectorNetworkMetered={false}}
        seedAndCache(rows,vectors)
        ui.runOnIdle{vm.open("processing-role",role)}
        waitTag("memory-timeline")
        ui.waitUntil(8000){vm.vectorBackfillStates.value[role]?.let{it.configured&&it.indexed>=rows.size}==true}
        waitTag("memory-search-semantic-toggle")
        ui.onNodeWithTag("memory-search").performTextInput("想哭")
        waitTag("memory-semantic-try")
        ui.onNodeWithTag("memory-semantic-try").performClick()
        ui.waitUntil(8000){ui.onAllNodesWithTag("memory-score-shot-s0",useUnmergedTree=true).fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithText("按意思").assertExists()
        shot("memory_semantic_search_light.png")

        ui.onNodeWithTag("memory-search-clear").performClick()
        ui.waitUntil(5000){ui.onAllNodesWithTag("memory-shot-s0").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("memory-shot-s0").performClick()
        waitTag("memory-similar-entry")
        ui.onNodeWithTag("memory-similar-entry").performScrollTo()
        shot("memory_detail_similar_entry_light.png")
        ui.onNodeWithTag("memory-similar-entry").performClick()
        waitTag("memory-similar-page")
        shot("memory_similar_page_light.png")
        assertTrue("visual similar flow must stay offline",fake.requests.size==1)
    }
}
