package app.lianxu.independent

import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class ReceivedChatColdProcessTest {
    private val app get()=InstrumentationRegistry.getInstrumentation().targetContext
    @Test fun textReceiptSurvivesProcessDeath() = recover(false)
    @Test fun mixedStickerReceiptSurvivesProcessDeath() = recover(true)

    private fun recover(withSticker:Boolean):Unit=runBlocking {
        val name="receipt-cold-${System.nanoTime()}.db"
        try {
            seedAndStopFixture(app,if(withSticker) "sticker-receipt" else "receipt",name)
            Store(app,name).use{store->
                assertNotEquals(store.preference("proof-pid",""),android.os.Process.myPid().toString())
                val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
                val vault=ModelVault(app,name,store);val repo=ProcessingRepository(store)
                var attempts=0
                val client=object:TextChatClient {
                    override suspend fun complete(config:ModelConfig,key:String,request:TextChatRequest):TextChatResult { attempts++;error("unexpected network") }
                }
                try{
                    val runner=ConversationRunner(scope,store,vault,client,repo,MemoryEngine(scope,repo,ModelAccess(vault),client,{}),{},{},displayReplies=true)
                    val ledger=ChatLedger(store);ledger.recoverInterrupted()
                    CompanionRepository(store).checkContinuity(CompanionRuntime.owner)
                    withContext(Dispatchers.Main.immediate){
                        runner.restoreReceived()
                        if(!withSticker) {
                            withTimeout(12000){while(runner.previews["a"]?.bubbles?.size!=2){
                                val turn=ledger.all().single();assertEquals("local recovery: "+turn.failure,TurnState.PENDING,turn.state);delay(20)
                            }}
                            val view=requireNotNull(runner.previews["a"])
                            assertEquals(0,view.visible);runner.acknowledge("a",view.turnId,view.attempt,2)
                        }
                        withTimeout(12000){while("a" in runner.sending)delay(20)}
                    }
                    assertEquals(TurnState.COMPLETED,ledger.all().single().state)
                    assertEquals(listOf("第一段\n\n第二段"),store.messages().filter{!it.mine}.map{it.text})
                    if(withSticker) {
                        val message=store.messages().single{!it.mine}
                        assertEquals("挥手",message.sticker?.label)
                        assertTrue(Stickers.file(store,requireNotNull(message.sticker).hash).isFile)
                        val layout=ledger.all().single().replyLayout
                        assertEquals(1,OrderedChatReply.decode(message.text,layout)?.indexOfFirst { it.sticker })
                        assertTrue(ledger.claimReceived().isEmpty())
                    }
                    assertEquals(0,attempts)
                }finally{
                    scope.cancel()
                    vault.list().forEach { vault.delete(it.id) }
                    Stickers.directory(store).deleteRecursively()
                }
            }
        } finally { app.deleteDatabase(name) }
    }
}
