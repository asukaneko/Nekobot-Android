package app.lianxu.independent

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.*
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.Collections

/** Check locally encoded model requests with synthetic images and isolated role data. */
class ChatImagesAndroidTest {
    private val context get()=InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var name:String;private lateinit var store:Store;private lateinit var repo:ProcessingRepository
    private lateinit var vault:ModelVault;private lateinit var ledger:ChatLedger;private lateinit var scope:CoroutineScope
    @Before fun setup()=runBlocking{
        name="chat-images-${System.nanoTime()}.db";store=Store(context,name);repo=ProcessingRepository(store);ledger=ChatLedger(store)
        store.add(listOf(Friend("a","合成图片角色","合成测试角色"),Friend("b","另一角色","隔离合成角色")),false)
        vault=ModelVault(context,"chat-images-${System.nanoTime()}",store);scope=CoroutineScope(SupervisorJob()+Dispatchers.Main)
    }
    @After fun cleanup(){runBlocking{withTimeout(15000){scope.coroutineContext.job.cancelAndJoin()}};vault.list().forEach{vault.delete(it.id)};store.close();context.deleteDatabase(name)}
    private fun pixels(format:Bitmap.CompressFormat=Bitmap.CompressFormat.PNG,width:Int=320,height:Int=280):ByteArray{
        val b=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);val c=Canvas(b);c.drawColor(Color.rgb(221,232,205));val p=Paint(Paint.ANTI_ALIAS_FLAG)
        p.color=Color.YELLOW;c.drawCircle(width*.45f,height*.5f,width*.19f,p);p.color=Color.rgb(80,60,20);c.drawCircle(width*.45f,height*.5f,width*.08f,p)
        p.color=Color.BLUE;c.drawPath(Path().apply{moveTo(width*.82f,12f);lineTo(width-12f,12f);lineTo(width-12f,height*.18f);close()},p)
        p.color=Color.BLACK;p.textSize=height*.12f;c.drawText("7",width*.8f,height*.3f,p)
        return ByteArrayOutputStream().also{b.compress(format,90,it);b.recycle()}.toByteArray()
    }
    private fun image()=ChatImages.prepare(pixels().inputStream())
    /** 默认高清轻压缩后的线上字节哈希，用于验证发送副本与本地原件分离。 */
    private fun hdHash(source:ImageSource,mime:String="image/png",messageId:Long=1)=WholeImageDelivery.prepare(context,listOf(ChatImageRef("a",messageId,"synthetic",mime,source.hash(),1,1)),{source},{ }).use{it.images.values.single().source.hash()}
    private fun config(id:String,base:String)=ModelConfig(id,"合成$id","custom",base,id,128000,2048)
    private fun configure(base:String,aux:Boolean=false){
        vault.save(config("chat",base),"synthetic-key-only");vault.setPurpose(ModelPurpose.CHAT,"chat")
        if(aux){vault.save(config("vision",base),"synthetic-key-only");vault.setPurpose(ModelPurpose.AUX_VISION,"vision")}
        ChatImages.setEnabled(store.writableDatabase,aux)
    }
    private suspend fun request(t:ChatTurn):TextChatRequest{
        val c=ledger.context(t.id)
        return (CompanionPrompt.build(c.friend,RolePromptStore.decode(c.rawPrompts),c.recent,c.input,inputImage=c.image,currentMessageId=t.userMessageId,capacity=128000) as PromptBuild.Ready).request
    }
    private fun decodedHashes(body:String):List<String>{
        val messages=JSONObject(body).getJSONArray("messages")
        return buildList{for(i in 0 until messages.length()){
            val content=messages.getJSONObject(i).optJSONArray("content")?:continue
            for(j in 0 until content.length()){val block=content.getJSONObject(j);if(block.optString("type")=="image_url")add(RoleArchive.hash(Base64.getDecoder().decode(block.getJSONObject("image_url").getString("url").substringAfter(','))))}
        }}
    }
    @Test fun auxiliaryRouteReusesHistoricalObservationAndChatNeverGetsPixels():Unit=runBlocking{
        val bodies=Collections.synchronizedList(mutableListOf<String>());val chosen=image()
        val base = "https://example.invalid/v1"
        val client = object : TextChatClient {
            override suspend fun complete(config: ModelConfig, key: String, request: TextChatRequest): TextChatResult {
                val out = ByteArrayOutputStream()
                ImageWire.write(ImageWire.body(config, request, false), request, out)
                val raw = out.toString("UTF-8")
                bodies += raw
                val detailed = if (config.id == "vision") raw.contains("符号和数字") && decodedHashes(raw) == listOf(chosen.hash)
                    else raw.contains("蓝色三角形和数字7")
                return TextChatResult.Success(if (detailed) "右上角有蓝色三角形和数字7" else "一朵黄色的花")
            }
        }
        configure(base,true)
        val first=ledger.begin("a","先说主体","chat",image=chosen)
        val route=ChatImageRoute(store,vault,client,first,config("chat",base),AppMutationGate.epoch()){true}
        val firstResult=route.complete(config("chat",base),"synthetic-key-only",request(first)) as TextChatResult.Success
        assertFalse(firstResult.text.contains("三角形"));assertTrue(ledger.finishWithMemory(first.id,1,firstResult.text,onCompleted={route.commit(it)}))
        val second=ledger.begin("a","哎","chat")
        val next=ChatImageRoute(store,vault,client,second,config("chat",base),AppMutationGate.epoch()){true}
        val result=next.complete(config("chat",base),"synthetic-key-only",request(second)) as TextChatResult.Success
        assertEquals("一朵黄色的花",result.text);assertTrue(ledger.finishWithMemory(second.id,1,result.text,onCompleted={next.commit(it)}))
        val vision=bodies.filter{JSONObject(it).getString("model")=="vision"};val chat=bodies.filter{JSONObject(it).getString("model")=="chat"}
        assertEquals(1,vision.size);assertEquals(2,chat.size);assertTrue(vision.all{decodedHashes(it)==listOf(chosen.hash)});assertTrue(chat.all{decodedHashes(it).isEmpty()&&!it.contains("data:image")})
        val rows=JSONObject(chat.last()).getJSONArray("messages")
        val content=(0 until rows.length()).map{rows.getJSONObject(it).getString("content")}
        assertTrue(content[content.indexOf("先说主体")+1].contains("辅助模型图片观察"))
        assertFalse(content.drop(content.indexOf("哎")+1).any{"辅助模型图片观察" in it})
        assertTrue(content.last().startsWith("[当前时间]"))
        val sources=repo.sources("a");assertEquals(listOf(1,0),sources.map{it.imageObservations.size});assertEquals("先说主体",sources[0].user.text)
        assertEquals("image",MemoryNumberedReferences(sources,emptyList()).sourceRows().getJSONObject(2).getString("side"))
        println("IMAGE_ROUTE_AUX visionHashes=${vision.map{decodedHashes(it)}} chatImages=${chat.map{decodedHashes(it).size}} second=${result.text}")
    }
    @Test fun historicalImageFromDirectChatIsObservedOnlyOnceAfterSwitch():Unit=runBlocking{
        val chosen=ChatImages.prepare(pixels(width=307,height=251).inputStream())
        val first=ledger.begin("a","以前发的图","chat",image=chosen)
        assertTrue(ledger.finish(first.id,1,"看见了"))
        val calls=mutableListOf<String>()
        val client=object:TextChatClient{
            override suspend fun complete(config:ModelConfig,key:String,request:TextChatRequest):TextChatResult {
                calls+=config.id
                if(config.id=="chat"){
                    val source=request.messages.indexOfFirst{it.sourceMessageId==first.userMessageId.toString()}
                    assertTrue(request.messages[source+1].content.endsWith("旧图的观察"))
                    assertTrue(request.messages.last().turnContext)
                }
                return TextChatResult.Success(if(config.id=="vision")"旧图的观察" else "好")
            }
        }
        configure("https://example.invalid",true)
        for(input in listOf("第一次续聊","再次续聊")){
            if(input=="再次续聊"){
                // In this isolated fixture neither copy can supply bytes on the cache-hit turn.
                val db=store.writableDatabase
                val ref=requireNotNull(ChatImages.ref(db,first.userMessageId))
                val extracted=requireNotNull(ChatImages.source(db,ref).file)
                assertTrue(extracted.delete())
                val emptyAsset=android.content.ContentValues().apply{put("data",byteArrayOf())}
                assertEquals(1,db.update("role_assets",emptyAsset,"friend_id=? AND path=?",arrayOf("a",ref.path)))
            }
            val turn=ledger.begin("a",input,"chat")
            val chat=config("chat","https://example.invalid")
            val route=ChatImageRoute(store,vault,client,turn,chat,AppMutationGate.dataEpoch()){true}
            val reply=route.complete(chat,"synthetic",request(turn)) as TextChatResult.Success
            assertTrue(ledger.finishWithMemory(turn.id,1,reply.text,onCompleted={route.commit(it)}))
        }
        assertEquals(listOf("vision","chat","chat"),calls)
        assertEquals(listOf(0,1,0),repo.sources("a").map{it.imageObservations.size})
    }
}
