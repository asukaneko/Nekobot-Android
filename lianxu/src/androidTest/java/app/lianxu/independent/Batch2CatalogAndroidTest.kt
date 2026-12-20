package app.lianxu.independent

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

/** Device-side (Android 15) checks for directory-driven routing, dual-purpose vectors and custom protocol conflicts. */
class Batch2CatalogAndroidTest {
    private val goBase="https://opencode.ai/inference/go/openai/v1"
    private fun config(id:String="cfg",provider:String="opencode-go",base:String=goBase,model:String="future-model",embedding:Boolean=false,custom:String="")=
        ModelConfig(id,"合成目录","$provider","$base",model,128000,8192,thinkingCustom=custom,embedding=embedding)

    @Test fun dualPurposeVectorAndTypedEmbeddingFollowTheEntryPoint(){
        val multiEntry=ModelDirectoryEntry("multi-purpose",setOf("chat-completions","embeddings"),efforts=setOf("low","high"))
        val chat=config(model="multi-purpose").withCatalog(multiEntry)
        val vector=config(model="multi-purpose",embedding=true).withCatalog(multiEntry)
        val embeddingOnly=config(model="future-embed").withCatalog(ModelDirectoryEntry("future-embed",setOf("embeddings")))
        val typed=config(model="typed-embed").withCatalog(ModelDirectoryEntry("typed-embed",setOf("chat-completions"),type="embedding"))
        assertEquals(ProviderModelKind.UNKNOWN,ProviderCatalog.modelKind(chat))
        assertFalse(ProviderCatalog.isEmbedding(chat))
        // A multi-purpose model stays usable on both entry points; embedding=true keeps the vector editor choice.
        assertEquals(ProviderModelKind.UNKNOWN,ProviderCatalog.modelKind(vector))
        assertTrue(ProviderCatalog.isEmbedding(vector))
        assertTrue(ProviderCatalog.isEmbedding(embeddingOnly))
        assertTrue(ProviderCatalog.isEmbedding(typed))
        val all=listOf(chat,vector,embeddingOnly,typed)
        assertTrue(chat in ProviderCatalog.configurations(all,ModelPurpose.CHAT,""))
        assertTrue(vector in ProviderCatalog.configurations(all,ModelPurpose.EMBEDDING,""))
        assertTrue(vector !in ProviderCatalog.configurations(all,ModelPurpose.CHAT,""))
        assertTrue(embeddingOnly in ProviderCatalog.configurations(all,ModelPurpose.EMBEDDING,""))
        assertTrue(embeddingOnly !in ProviderCatalog.configurations(all,ModelPurpose.CHAT,""))
        assertTrue(typed in ProviderCatalog.configurations(all,ModelPurpose.EMBEDDING,""))
        assertTrue(typed !in ProviderCatalog.configurations(all,ModelPurpose.CHAT,""))
    }

    @Test fun spoofedGoBaseNeverBindsCatalogAndStaleCustomConflictFailsBeforeNetwork()=runBlocking{
        val spoofBase="https://opencode.ai.evil/inference/go/openai/v1"
        val spoofed=config(model="unknown-model").copy(baseUrl=spoofBase).withCatalog(ModelDirectoryEntry("unknown-model",setOf("messages"),recommendedApi="messages"))
        assertNull(spoofed.catalogEntry)
        assertEquals(ChatWireProtocol.OPENAI_CHAT,ChatWireProtocol.of(spoofed))
        assertNull(ModelDirectoryRules.url(spoofed,ProviderPresets.get("opencode-go"),true))
        assertEquals(ModelDirectoryRules.GO_CATALOG_URL,ModelDirectoryRules.url(config(),ProviderPresets.get("opencode-go"),true))

        // A saved custom snippet was valid while the model routed to Chat; the refreshed directory routes to Messages.
        val customConfig=config(model="unknown-model",custom="""{"system":"hijack","top_k":4}""").withCatalog(ModelDirectoryEntry("unknown-model",setOf("messages"),recommendedApi="messages",efforts=setOf("none","high")))
        assertEquals(ChatWireProtocol.ANTHROPIC_MESSAGES,ChatWireProtocol.of(customConfig))
        assertNotNull(ThinkingFields.runtimeConflict(customConfig))
        assertTrue("saved metadata validity uses static protocol rules",validModelMetadata(config(model="unknown-model",custom="""{"system":"hijack","top_k":4}""")))
        var opens=0
        val client=HttpsTextChatClient(HttpsConnectionFactory{opens++;error("unexpected connection")})
        val request=TextChatRequest(listOf(WireMessage("user","合成请求")),outputLimit=1024)
        val failure=client.complete(customConfig,"synthetic-key",request) as TextChatResult.Failure
        assertEquals(ChatFailure.INVALID_CONFIG,failure.reason)
        assertEquals(0,opens)

        // Catalog mapping only offers explicitly listed efforts; Responses OFF uses its wire value "none".
        val entryEfforts=ModelDirectoryEntry("future-r",setOf("responses"),recommendedApi="responses",efforts=setOf("none","high"))
        val effortConfig=config(model="future-r").withCatalog(entryEfforts)
        assertEquals(listOf(ThinkingMode.DEFAULT,ThinkingMode.OFF,ThinkingMode.HIGH),ThinkingFields.options(effortConfig))
        val offConfig=effortConfig.copy(thinkingMode=ThinkingMode.OFF.key).withCatalog(entryEfforts)
        val offBody=ChatWire.body(offConfig,request,false)
        assertEquals("none",offBody.getJSONObject("reasoning").getString("effort"))
        val emptyEffort=config(model="future-r").withCatalog(ModelDirectoryEntry("future-r",setOf("responses"),recommendedApi="responses",efforts=emptySet()))
        assertEquals(listOf(ThinkingMode.DEFAULT),ThinkingFields.options(emptyEffort))
    }
}
