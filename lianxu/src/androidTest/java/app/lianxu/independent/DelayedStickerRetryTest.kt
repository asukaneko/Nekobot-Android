package app.lianxu.independent

import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

class DelayedStickerRetryTest {
    @Test fun retryIncludesUnlabelledStickerBeforeLastText() = runBlocking {
        val app=InstrumentationRegistry.getInstrumentation().targetContext
        val dbName="delay-retry-"+System.nanoTime()+".db"
        val store=Store(app,dbName)
        val vault=ModelVault(app,dbName,store)
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.Default)
        try {
            val role=Friend("role","角色","测试")
            store.add(listOf(role),false)
            store.savePreference(ReplyDelay.KEY,"30")
            val bytes=StickerFixtures.png("🐱","",0xfff6debd.toInt())
            assertTrue(Stickers.add(store,bytes.inputStream()))
            val entry=Stickers.list(store.readableDatabase).single()

            val config=ModelConfig("fixture","测试","custom","https://example.invalid/v1","fixture",64000,1024)
            vault.save(config,"synthetic-key-only")
            vault.setPurpose(ModelPurpose.CHAT,config.id)
            val requests=CopyOnWriteArrayList<TextChatRequest>()
            val client=object:TextChatClient {
                override suspend fun complete(config:ModelConfig,key:String,request:TextChatRequest):TextChatResult {
                    requests+=request
                    return if(requests.size==1) TextChatResult.Failure(ChatFailure.NETWORK) else TextChatResult.Success("收到了")
                }
            }
            val repo=ProcessingRepository(store)
            val runner=ConversationRunner(scope,store,vault,client,repo,MemoryEngine(scope,repo,ModelAccess(vault),client,{}),{},{})
            val ledger=ChatLedger(store)
            suspend fun awaitIdle()=withTimeout(15000){while(withContext(Dispatchers.Main){role.id in runner.sending})delay(10)}
            withContext(Dispatchers.Main){runner.composerChanged(role.id,true);runner.sendSticker(role.id,StickerSnapshot(entry.hash,entry.label,entry.origin))}
            val first=withTimeout(15000){while(ledger.all().isEmpty())delay(10);ledger.all().single()}
            withContext(Dispatchers.Main){runner.send(role.id,"再看这句"){};runner.leaveChat(role.id)}
            awaitIdle()
            val failed=ledger.all().last()
            assertEquals(failed.failureDetail,ChatFailure.NETWORK,failed.failure)
            assertEquals(1,requests.size)
            withContext(Dispatchers.Main){assertTrue(runner.retry(failed))}
            awaitIdle()
            assertEquals(2,requests.size)
            for(request in requests){
                val message=request.messages.single{it.sourceMessageId==first.userMessageId.toString()}
                assertEquals("应附带延迟窗口内那张表情图",1,message.images.size)
                assertArrayEquals(bytes,message.images.single().bytes)
                assertFalse(message.content.contains("画面内容未知"))
            }
            assertEquals(TurnState.COMPLETED,ledger.all().last().state)
            assertEquals("",store.preference(ReplyDelay.BATCH_PREFIX+failed.id,""))
        } finally {
            scope.cancel()
            vault.list().forEach{vault.delete(it.id)}
            Stickers.directory(store).deleteRecursively()
            store.close()
            app.deleteDatabase(dbName)
        }
    }
}
