package app.lianxu.independent

import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.time.*

class KeepsakeUiTest {
    @get:Rule(order=0) val fixture=MockChatFixture()
    @get:Rule(order=1) val ui=createAndroidComposeRule<LianxuActivity>()
    private fun capturePage(name:String) {
        ui.waitForIdle()
        val screen=ui.onRoot().captureToImage().asAndroidBitmap()
        val dir=ui.activity.getExternalFilesDir("v75-final-screenshots")
        java.io.File(dir,"$name.png").outputStream().use { check(screen.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)) }
    }
    @Test fun openShelfFlipPhotoAndTurnMemories(){
        val vm=ViewModelProvider(ui.activity)[AppState::class.java]
        ui.waitUntil(15000){vm.ready}
        val day=LocalDate.now().minusDays(17)
        val zone=ZoneId.systemDefault()
        val id="seed-lin"
        runBlocking {
            vm.processing.tx{db->
                db.execSQL("UPDATE friends SET name=? WHERE id=?",arrayOf<Any>("晚星",id))
                db.execSQL("UPDATE friends SET name=? WHERE id=?",arrayOf<Any>("时安","seed-an"))
                db.execSQL("INSERT OR REPLACE INTO message_state(message_id,revision,deleted) SELECT id,1,1 FROM messages")
                repeat(22){n->
                    val at=day.plusDays((n%15).toLong()).atTime(22,n).atZone(zone).toInstant().toEpochMilli()
                    db.execSQL("INSERT INTO messages(friend_id,body,mine,created) VALUES(?,?,?,?)",arrayOf<Any>(id,"今天一起读完了那本诗集。",n%2,at))
                }
                db.execSQL("INSERT INTO message_state(message_id,revision,deleted) SELECT MAX(id),1,1 FROM messages")
                listOf("记得初次见面时，窗边有一束光。","约好下雨天一起去看展。","一起读完了桌上的那本诗集。","新开的书店在河边。","傍晚去散步，分吃了一块桂花糕。").forEachIndexed{n,text->
                    val m=StoredMemory("album-$n",id,MemoryCategory.EXPERIENCE_MEMORY,text,core=n==0,about=MemoryAbout.BOTH,createdAt=day.plusDays(n.toLong()).atStartOfDay(zone).toInstant().toEpochMilli())
                    db.execSQL("INSERT INTO memory_current(id,friend_id,json,version,valid) VALUES(?,?,?,1,?)",arrayOf<Any>(m.id,id,m.json().toString(),if(n==4)0 else 1))
                }
            }
            vm.refreshProcessing()
        }
        ui.runOnIdle{vm.savePersona(UserPersona("小星","",""))}
        ui.waitUntil(10000){vm.persona.name=="小星"&&!vm.busy}
        fun asset(n:String)=ui.activity.assets.open("default-avatars/$n.webp").use{it.readBytes()}
        ui.runOnIdle{vm.setUserAvatarBytes(asset("boy_06"))}
        ui.waitUntil(10000){vm.userAvatar!=null&&!vm.busy}
        ui.runOnIdle{vm.setRoleAvatar(id,"image/webp",asset("girl_07"))}
        ui.waitUntil(10000){vm.roleAvatars[id]!=null&&!vm.busy}
        ui.onNodeWithTag("tab-1").performClick()
        ui.onNodeWithTag("contacts-create").assertIsDisplayed()
        capturePage("contacts-new-pill")
        ui.onNodeWithTag("tab-3").performClick()
        ui.onNodeWithTag("profile-keepsake").performScrollTo().assertIsDisplayed()
        capturePage("profile-keepsake-entry")
        runBlocking { vm.processing.tx { db ->
            db.execSQL("INSERT INTO memory_current(id,friend_id,json,version,valid) VALUES(?,?,?,1,1)",
                arrayOf("damaged-note",id,"{"))
        } }
        ui.onNodeWithTag("profile-keepsake").performClick()
        val tag="keepsake-book-$id"
        ui.waitUntil(10000){ui.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithText("21 条消息 · 4 条记忆",useUnmergedTree=true).assertExists()
        ui.onNodeWithText("未启封 ›",useUnmergedTree=true).assertExists()
        capturePage("keepsake-shelf")
        ui.onNodeWithTag(tag).performClick()
        ui.onNodeWithText("相伴 18 天",useUnmergedTree=true).assertIsDisplayed()
        capturePage("keepsake-book-front")
        ui.onNodeWithTag("keepsake-polaroid").performClick()
        ui.onNodeWithText("点我翻回正面 ↻",useUnmergedTree=true).assertIsDisplayed()
        ui.onAllNodesWithText("小星 & 晚星",useUnmergedTree=true).assertCountEquals(2)
        capturePage("keepsake-book-back")
        ui.onNodeWithTag("keepsake-shuffle").performScrollTo().performClick()
        ui.onNodeWithText("约好下雨天一起去看展。").performScrollTo().assertIsDisplayed()
        ui.activityRule.scenario.onActivity{it.onBackPressedDispatcher.onBackPressed()}
        ui.onNodeWithTag(tag).assertIsDisplayed()
        ui.onNodeWithTag("keepsake-book-seed-an").performClick()
        ui.onNodeWithText("NEW · 空白时光票").assertIsDisplayed()
        ui.onNodeWithTag("back").performClick()
        ui.onNodeWithTag("back").performClick()
        ui.onNodeWithTag("profile-keepsake").assertExists()
    }
}
