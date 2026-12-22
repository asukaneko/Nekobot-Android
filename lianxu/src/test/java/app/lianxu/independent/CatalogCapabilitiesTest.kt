package app.lianxu.independent

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import app.lianxu.independent.ThinkingMode.*

/** Pure JVM coverage for directory capabilities, Go routing, effort mapping, draft budgets and custom overrides. */
class CatalogCapabilitiesTest {
    private val goBase="https://opencode.ai/inference/go/openai/v1"
    private fun go(model:String,mode:ThinkingMode=DEFAULT,custom:String="")=
        ModelConfig("go","合成","opencode-go",goBase,model,thinkingMode=mode.key,thinkingCustom=custom)
    private fun bound(model:String,mode:ThinkingMode=DEFAULT,entry:ModelDirectoryEntry,custom:String="")=
        go(model,mode,custom).withCatalog(entry)
    private fun body(c:ModelConfig)=ChatWire.body(c,TextChatRequest(listOf(WireMessage("user","hi")),outputLimit=1024),false)

    @Test fun parserKeepsOnlyWhitelistedCapabilityFields() {
        val raw=JSONObject("""{"id":"new-model","recommended_api":"messages","api":{"messages":{},"responses":{"supported":true},"embeddings":null,"bad key":{}},"capabilities":{"reasoning":{"effort":["low","high","bad value",5]}},"limit":{"context":200000,"output":16384},"type":"chat","raw":"https://secret.invalid","key":"synthetic-key","context_length":999999}""")
        val entry=requireNotNull(parseModelDirectoryEntry(raw))
        assertEquals("new-model",entry.id)
        assertEquals("messages",entry.recommendedApi)
        assertEquals(setOf("messages","responses"),entry.apis)
        assertEquals(setOf("low","high"),entry.efforts)
        assertEquals(200000,entry.context);assertEquals(16384,entry.output)
        assertEquals("chat",entry.type);assertFalse(entry.isEmbeddingOnly())
        val encoded=ModelCatalogCodec.encode(ModelCatalogSnapshot(3,listOf(entry)))
        assertFalse(encoded.contains("secret.invalid"));assertFalse(encoded.contains("synthetic-key"));assertFalse(encoded.contains("context_length"));assertFalse(encoded.contains("https://"))
        assertEquals(ModelCatalogSnapshot(3,listOf(entry)),ModelCatalogCodec.decode(encoded))
        assertNull(parseModelDirectoryEntry(JSONObject("""{"id":"bad model","api":{"messages":{}}}""")))
        val malformed=requireNotNull(parseModelDirectoryEntry(JSONObject("""{"id":"bad-fields","recommended_api":"bad value","capabilities":{"reasoning":{"effort":"bad value"}},"limit":{"context":"12","output":-1},"type":"bad value!"}""")))
        assertEquals(null,malformed.recommendedApi);assertEquals(setOf<String>(),malformed.efforts);assertNull(malformed.context);assertNull(malformed.output);assertEquals("",malformed.type)
    }

    @Test fun catalogEffortsControlOnlyExplicitlySupportedWireValues() {
        val chatEntry=ModelDirectoryEntry("future-1",setOf("chat-completions"),efforts=setOf("none","low","high"))
        val chat=bound("future-1",entry=chatEntry)
        assertEquals(listOf(DEFAULT,OFF,LOW,HIGH),ThinkingFields.options(chat))
        assertEquals("low",body(bound("future-1",LOW,chatEntry)).getString("reasoning_effort"))
        assertEquals("none",body(bound("future-1",OFF,chatEntry)).getString("reasoning_effort"))
        assertEquals(DEFAULT,ThinkingFields.effectiveMode(bound("future-1",MEDIUM,chatEntry)))
        assertTrue(body(bound("future-1",MEDIUM,chatEntry)).optString("reasoning_effort").isEmpty())
        // Series rule remains the fallback when the directory omits the effort field.
        val fallback=bound("glm-5.3",entry=ModelDirectoryEntry("glm-5.3",setOf("chat-completions")))
        assertEquals(listOf(DEFAULT,LOW,HIGH,MAX),ThinkingFields.options(fallback))
        // Explicitly non-adjustable keeps DEFAULT; "off" is not the wire value "none".
        val empty=bound("future-1",entry=chatEntry.copy(efforts=emptySet()))
        assertEquals(listOf(DEFAULT),ThinkingFields.options(empty))
        val off=bound("future-1",HIGH,chatEntry.copy(efforts=setOf("off")))
        assertEquals(listOf(DEFAULT),ThinkingFields.options(off));assertFalse(body(off).has("reasoning_effort"))

        val responsesEntry=ModelDirectoryEntry("future-r",setOf("responses"),recommendedApi="responses",efforts=setOf("none","low","high"))
        val responses=bound("future-r",HIGH,responsesEntry)
        assertEquals(ChatWireProtocol.OPENAI_RESPONSES,ChatWireProtocol.of(responses))
        val rb=body(responses).getJSONObject("reasoning")
        assertEquals("auto",rb.getString("summary"));assertEquals("high",rb.getString("effort"))
        assertFalse(body(bound("future-r",DEFAULT,responsesEntry)).getJSONObject("reasoning").has("effort"))
        assertEquals("none",body(bound("future-r",OFF,responsesEntry)).getJSONObject("reasoning").getString("effort"))

        val anthropicEntry=ModelDirectoryEntry("future-a",setOf("messages"),recommendedApi="messages",efforts=setOf("none","high"))
        val anthropic=bound("future-a",HIGH,anthropicEntry)
        assertEquals(ChatWireProtocol.ANTHROPIC_MESSAGES,ChatWireProtocol.of(anthropic))
        val ab=body(anthropic)
        assertEquals("adaptive",ab.getJSONObject("thinking").getString("type"));assertEquals("high",ab.getJSONObject("output_config").getString("effort"))
        assertEquals("disabled",body(bound("future-a",OFF,anthropicEntry)).getJSONObject("thinking").getString("type"))
        assertEquals(listOf(DEFAULT,OFF,HIGH),ThinkingFields.options(bound("future-a",DEFAULT,anthropicEntry)))
    }

    @Test fun goRoutingUsesValidRecommendedThenSingleThenSeriesThenChat() {
        fun route(entry:ModelDirectoryEntry?,model:String="new-model")=ChatWireProtocol.of(go(model).withCatalog(entry))
        assertEquals(ChatWireProtocol.OPENAI_RESPONSES,route(ModelDirectoryEntry("new-model",setOf("chat-completions","responses"),recommendedApi="responses")))
        // A recommended API outside the declared api set is ignored; the sole supported API wins.
        assertEquals(ChatWireProtocol.ANTHROPIC_MESSAGES,route(ModelDirectoryEntry("new-model",setOf("messages"),recommendedApi="responses")))
        assertEquals(ChatWireProtocol.OPENAI_CHAT,route(ModelDirectoryEntry("new-model",setOf("chat-completions"))))
        assertEquals(ChatWireProtocol.ANTHROPIC_MESSAGES,route(ModelDirectoryEntry("new-model",setOf("messages"))))
        assertEquals(ChatWireProtocol.OPENAI_RESPONSES,route(ModelDirectoryEntry("new-model",setOf("responses"))))
        // Multi-interface uses existing family priority, and otherwise the fixed chat→messages→responses order.
        assertEquals(ChatWireProtocol.ANTHROPIC_MESSAGES,route(ModelDirectoryEntry("claude-future",setOf("messages","chat-completions")),"claude-future"))
        assertEquals(ChatWireProtocol.OPENAI_RESPONSES,route(ModelDirectoryEntry("muse-spark-future",setOf("responses","messages")),"muse-spark-future"))
        assertEquals(ChatWireProtocol.OPENAI_CHAT,route(ModelDirectoryEntry("new-model",setOf("responses","messages","chat-completions"))))
        // Missing entry falls back to existing series rules; a brand-new unknown id stays on Chat.
        assertEquals(ChatWireProtocol.OPENAI_CHAT,route(null,"brand-new-model"))
        assertEquals(ChatWireProtocol.OPENAI_RESPONSES,route(null,"muse-ember-2.0"))
        val seriesMuse=go("muse-ember-2.0")
        assertEquals(ChatWireProtocol.OPENAI_RESPONSES,ChatWireProtocol.of(seriesMuse))
        assertEquals(listOf(DEFAULT,LOW,MEDIUM,HIGH,MAX),ThinkingFields.options(seriesMuse))
        // Capabilities only bind on a verified Go base.
        val unverified=go("new-model").copy(baseUrl="https://opencode.ai/other/v1")
        unverified.catalogEntry=ModelDirectoryEntry("new-model",setOf("messages"))
        assertEquals(ChatWireProtocol.OPENAI_CHAT,ChatWireProtocol.of(unverified))
    }

    @Test fun customSnippetOverridesAllListedPresetsAndKeepsReservedFieldsBlocked() {
        val custom=go("glm-5.3",HIGH,"""{"reasoning_effort":"low","top_k":4}""")
        assertNull(ThinkingFields.customError(custom.thinkingCustom))
        val goBody=body(custom)
        assertEquals("low",goBody.getString("reasoning_effort"));assertEquals(4,goBody.getInt("top_k"));assertFalse(goBody.has("thinking"))
        // Clearing the snippet immediately restores series/directory rules and preserves the dropdown value.
        val cleared=custom.copy(thinkingCustom="")
        assertEquals("high",body(cleared).getString("reasoning_effort"))
        val deep=ModelConfig("d","合成","deepseek","https://api.deepseek.com/v1","deepseek-flash",thinkingMode=HIGH.key,thinkingCustom="""{"reasoning_effort":"low"}""")
        val db=body(deep)
        assertEquals("low",db.getString("reasoning_effort"));assertFalse(db.has("thinking"))
        // Responses custom JSON is never silently augmented with summary:auto, and include is protected.
        val responses=go("muse-spark-1.3-contributor",custom="""{"reasoning":{"effort":"high"},"top_k":5}""")
        val rb=body(responses).getJSONObject("reasoning")
        assertEquals("high",rb.getString("effort"));assertFalse(rb.has("summary"));assertEquals(5,body(responses).getInt("top_k"))
        assertNotNull(ThinkingFields.customError("""{"include":["reasoning.encrypted_content"]}""",responses=true))
        // Blank custom JSON still gets the documented Responses summary rule.
        val blankResponses=responses.copy(thinkingCustom="",thinkingMode=MEDIUM.key)
        assertEquals("auto",body(blankResponses).getJSONObject("reasoning").getString("summary"))
        assertEquals("medium",body(blankResponses).getJSONObject("reasoning").getString("effort"))
        // Dynamic protocol conflict is reported at send time while static persistence validation stays separate.
        val dynamic=go("new-model",custom="""{"system":"hijack","top_k":5}""").withCatalog(ModelDirectoryEntry("new-model",setOf("messages")))
        assertTrue(ThinkingFields.runtimeConflict(dynamic)!!.contains("system"))
        assertNull(ThinkingFields.runtimeConflict(go("new-model",custom="""{"system":"hijack","top_k":5}""")))
    }

    @Test fun catalogLimitsOnlyFeedDraftBudgetsAndNeverHardValidationOrMigration() {
        val entry=ModelDirectoryEntry("limited",setOf("chat-completions"),context=200000,output=16384)
        val suggestion=ModelBudgetDraft().apply("opencode-go",goBase,"limited",entry)
        assertEquals("200000",suggestion.context);assertEquals("16384",suggestion.chat);assertEquals("16384",suggestion.memory)
        val wideEntry=entry.copy(context=1000000)
        assertEquals(262144,wideEntry.suggestedDefaults()!!.context)
        assertEquals("262144",ModelBudgetDraft().apply("opencode-go",goBase,"limited",wideEntry).context)
        val manual=ModelBudgetDraft().manual().copy(automatic=false)
        assertEquals(manual,manual.forModel("opencode-go",goBase,"limited",entry))
        for(bad in listOf(entry.copy(output=200000),entry.copy(output=300000),entry.copy(context=0),entry.copy(output=0))){
            assertNull(bad.suggestedLimits())
            val fallback=ModelBudgetDraft().apply("opencode-go",goBase,"limited",bad)
            assertEquals(ModelTokenPolicy.DEFAULT_CONTEXT.toString(),fallback.context)
            assertEquals(ModelTokenPolicy.DEFAULT_CHAT.toString(),fallback.chat)
        }
        val saved=ModelConfig("l","合成","opencode-go",goBase,"limited",1048576,65536,0,embedding=false).withCatalog(entry)
        assertNull(ModelTokenPolicy.error(saved))
        assertEquals(1048576,ModelTokenPolicy.capability(saved)?.context ?: 1048576)
        assertEquals(ModelTokenPolicy.DEFAULT_CONTEXT to ModelTokenPolicy.DEFAULT_CHAT,ModelTokenPolicy.liftLegacy(16384,2048,"opencode-go",goBase,"limited"))
        assertEquals(ModelTokenPolicy.defaults("opencode-go",goBase,"limited").context,ModelBudgetDraft().apply("opencode-go",goBase,"limited").context.toInt())
    }

    @Test fun catalogRecognizesNewVectorModelsWithoutBreakingEntryPurposeChoice() {
        val providerBase=goBase
        fun config(id:String,embedding:Boolean=false)=ModelConfig("v","合成","opencode-go",providerBase,id,embedding=embedding)
        val embeddingsOnly=ModelDirectoryEntry("future-embed",setOf("embeddings"))
        val typed=ModelDirectoryEntry("typed-embed",setOf("chat-completions"),type="embedding")
        val multi=ModelDirectoryEntry("multi-modal",setOf("chat-completions","embeddings"))
        val e1=config("future-embed").withCatalog(embeddingsOnly)
        val e2=config("typed-embed").withCatalog(typed)
        val e3=config("multi-modal",false).withCatalog(multi)
        val e3embed=config("multi-modal",true).withCatalog(multi)
        assertEquals(ProviderModelKind.TEXT_EMBEDDING,ProviderCatalog.modelKind(e1));assertTrue(ProviderCatalog.isEmbedding(e1))
        assertEquals(ProviderModelKind.TEXT_EMBEDDING,ProviderCatalog.modelKind(e2));assertTrue(ProviderCatalog.isEmbedding(e2))
        assertFalse(ProviderCatalog.isEmbedding(e3));assertTrue(ProviderCatalog.isEmbedding(e3embed))
        assertTrue(e1 in ProviderCatalog.configurations(listOf(e1,e3),ModelPurpose.EMBEDDING,""))
        assertTrue(e1 !in ProviderCatalog.configurations(listOf(e1,e3),ModelPurpose.CHAT,""))
        assertTrue(e3 in ProviderCatalog.configurations(listOf(e1,e3),ModelPurpose.CHAT,""))
        assertTrue(e3embed in ProviderCatalog.configurations(listOf(e3embed),ModelPurpose.EMBEDDING,""))
        assertTrue(e3embed !in ProviderCatalog.configurations(listOf(e3embed),ModelPurpose.CHAT,""))
        // Single-type embedding models are still recognized by the legacy helper for other presets.
        val legacy=ModelConfig("legacy","合成","silicon-cn",ProviderPresets.get("silicon-cn").base,"Qwen/Qwen3-Embedding-4B")
        assertEquals(ProviderModelKind.TEXT_EMBEDDING,ProviderCatalog.modelKind(legacy))
    }
}
