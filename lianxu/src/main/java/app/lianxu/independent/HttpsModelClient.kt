package app.lianxu.independent

import kotlinx.coroutines.*
import org.json.JSONObject
import java.net.SocketTimeoutException
import java.net.URL
import java.net.URLEncoder
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLException

fun interface HttpsConnectionFactory { fun open(url:URL):HttpsURLConnection }
class HttpsModelClient(
    private val factory:HttpsConnectionFactory=HttpsConnectionFactory {it.openConnection() as HttpsURLConnection},
    private val timeoutMillis:Int=10000
):ModelDirectoryClient {
    override suspend fun request(config:ModelConfig,key:String,fetchModels:Boolean):ConfigResult = withContext(Dispatchers.IO) {
        Diagnostics.registerSecret(key)
        if(ConfigRules.urlError(config.baseUrl)!=null || key.isBlank() || key.any {it.isWhitespace() || it.code<32}) return@withContext ConfigResult.Failure(ConfigError.INVALID)
        val provider=ProviderPresets.get(config.providerId)
        val url=ModelDirectoryRules.url(config,provider,fetchModels) ?: return@withContext ConfigResult.Failure(ConfigError.UNSUPPORTED)
        if(ConfigRules.urlError(url)!=null) return@withContext ConfigResult.Failure(ConfigError.INVALID)
        if(provider.id=="opencode-go"&&fetchModels&&url!=ModelDirectoryRules.GO_CATALOG_URL) return@withContext ConfigResult.Failure(ConfigError.INVALID)
        Diagnostics.event("model.http.request",mapOf("endpoint" to url,"provider" to config.providerId,"fetch_models" to fetchModels,"timeout_ms" to timeoutMillis),secrets=listOf(key))
        val path=if(fetchModels) null else provider.testPath
        val connection=AtomicReference<HttpsURLConnection?>(null)
        val requestDiagnostics=Diagnostics.requestState();val ownerJob=currentCoroutineContext()[Job]
        var cancellationWatcher:Job?=null
        val deadline=System.nanoTime()+timeoutMillis*3L*1_000_000L
        fun fetchPage(pageUrl:String):Pair<ConfigResult.Failure?,JSONObject?> {
            ensureActive()
            requestDiagnostics?.phase("open_connection_object",mapOf("method" to "GET"))
            val opened=factory.open(URL(pageUrl))
            connection.set(opened)
            try {
                opened.instanceFollowRedirects=false
                opened.connectTimeout=timeoutMillis; opened.readTimeout=timeoutMillis;opened.requestMethod="GET"
                opened.setRequestProperty(provider.authHeader,if(provider.authHeader=="Authorization") "Bearer $key" else key)
                if(provider.authHeader=="x-api-key") opened.setRequestProperty("anthropic-version",AnthropicWire.VERSION)
                opened.setRequestProperty("Accept","application/json")
                requestDiagnostics?.phase("await_response_headers")
                val status=opened.responseCode
                requestDiagnostics?.phase("read_response_body",mapOf("http_status" to status))
                Diagnostics.event("model.http.status",mapOf("status" to status),secrets=listOf(key))
                if(status !in 200..299){DiagnosticHttp.errorBody(opened,deadline,key);return ConfigResult.Failure(when(status) {401->ConfigError.UNAUTHORIZED;403->ConfigError.FORBIDDEN;429->ConfigError.RATE_LIMIT;in 300..399->ConfigError.REDIRECT;else->ConfigError.HTTP},status) to null}
                // Bound untrusted directory responses; never show raw server errors or exception text.
                val bytes=(requestDiagnostics?.count(opened.inputStream)?:opened.inputStream).use {input ->
                    val output=ByteArrayOutputStream();val buffer=ByteArray(8192)
                    while(output.size()<=1024*1024) {
                        ensureActive()
                        val remaining=((deadline-System.nanoTime())/1_000_000L).toInt()
                        if(remaining<=0)throw SocketTimeoutException()
                        opened.readTimeout=minOf(timeoutMillis,remaining)
                        val count=input.read(buffer,0,minOf(buffer.size,1024*1024+1-output.size()));if(count<0)break;output.write(buffer,0,count)
                    }
                    output.toByteArray()
                }
                if(bytes.size>1024*1024) return ConfigResult.Failure(ConfigError.FORMAT) to null
                val body=JSONObject(String(bytes,Charsets.UTF_8))
                Diagnostics.event("model.http.response",mapOf("response_bytes" to bytes.size,"response" to Diagnostics.raw(body.toString())),secrets=listOf(key))
                return null to body
            } finally {
                connection.compareAndSet(opened,null)
                try{opened.disconnect()}catch(e:Exception){requestDiagnostics?.failure("model.http.disconnect_failed",e)}
            }
        }
        try {
            cancellationWatcher=launch(start=CoroutineStart.UNDISPATCHED){
                try{awaitCancellation()}finally{
                    if(ownerJob?.isCancelled==true){requestDiagnostics?.stop("cancellation_unknown");requestDiagnostics?.stage("model.http.abort_requested")}
                    try{connection.getAndSet(null)?.disconnect()}catch(e:Exception){requestDiagnostics?.failure("model.http.disconnect_failed",e)}
                }
            }
            val (firstFailure, firstBody) = fetchPage(url)
            if(firstFailure!=null) return@withContext firstFailure
            val body=requireNotNull(firstBody)
            if(!fetchModels) {
                if((path=="key" && body.optJSONObject("data")==null) || (path!="key" && body.optJSONArray("data")==null)) ConfigResult.Failure(ConfigError.FORMAT) else ConfigResult.Success()
            } else {
                val entries=mutableListOf<ModelDirectoryEntry>()
                var currentBody=body
                val seenCursors=mutableSetOf<String>()
                var page=1
                while(true) {
                    val data=currentBody.optJSONArray("data") ?: return@withContext ConfigResult.Failure(ConfigError.FORMAT)
                    for(i in 0 until data.length()) data.optJSONObject(i)?.let{obj->parseModelDirectoryEntry(obj)?.let(entries::add)}
                    val nextCursor=if(provider.authHeader=="x-api-key" && currentBody.optBoolean("has_more",false) && page<5 && entries.size<500)
                        currentBody.optString("last_id").trim().takeIf{it.isNotEmpty() && seenCursors.add(it)}
                    else null
                    if(nextCursor==null) break
                    val sep=if('?' in url) '&' else '?'
                    val (nextFailure, nextBody)=fetchPage("$url${sep}after_id=${URLEncoder.encode(nextCursor,"UTF-8")}")
                    if(nextFailure!=null) return@withContext nextFailure
                    currentBody=requireNotNull(nextBody)
                    page++
                }
                val scope=when{!provider.openAiChatModelsOnly->null;config.embedding->setOf("embeddings");else->setOf("chat-completions","messages","responses")}
                val directory=entries.mapNotNull{entry->if(key.isNotEmpty()&&entry.id.contains(key))null else entry.copy(
                    recommendedApi=entry.recommendedApi?.takeIf{key.isEmpty()||!it.contains(key)},
                    apis=entry.apis.filter{key.isEmpty()||!it.contains(key)}.toSet(),
                    efforts=entry.efforts?.filter{key.isEmpty()||!it.contains(key)}?.toSet(),
                    type=entry.type.takeIf{key.isEmpty()||!it.contains(key)}?:""
                )}.distinctBy{it.id}.take(ModelCatalogStore.MAX_ENTRIES)
                ConfigResult.Success(ModelDirectoryParser.ids(directory,scope).filter{!it.contains(key)},directory)
            }
        } catch(e:CancellationException) {requestDiagnostics?.cancel(e);throw e}
        catch(e:SocketTimeoutException) {val diagnostic=requestDiagnostics?.timeout(System.nanoTime()>=deadline);requestDiagnostics?.failure("model.http.timeout",e,diagnostic);ensureActive();ConfigResult.Failure(ConfigError.TIMEOUT)}
        catch(e:SSLException) {requestDiagnostics?.failure("model.http.tls_failed",e);ensureActive();ConfigResult.Failure(ConfigError.TLS)}
        catch(e:org.json.JSONException) {requestDiagnostics?.failure("model.http.format_failed",e);ensureActive();ConfigResult.Failure(ConfigError.FORMAT)}
        catch(e:Exception) {requestDiagnostics?.failure("model.http.failed",e);ensureActive();ConfigResult.Failure(ConfigError.NETWORK)}
        finally {cancellationWatcher?.cancel();requestDiagnostics?.transferEnd(null);try{connection.getAndSet(null)?.disconnect()}catch(e:Exception){requestDiagnostics?.failure("model.http.disconnect_failed",e)}}
    }
}

/** Absolute catalog URL for presets whose model directory lives on a different path than the chat base. */
internal object ModelDirectoryRules {
    const val GO_CATALOG_URL="https://opencode.ai/inference/go/v1/models"
    /** The directory endpoint is checked against its own fixed official address, not the chat path verifier. */
    fun verifiedGoCatalogUrl(value:String):Boolean=runCatching{
        val u=java.net.URI(value)
        u.scheme.equals("https",true)&&u.host.equals("opencode.ai",true)&&(u.port==-1||u.port==443)&&
            u.rawUserInfo==null&&u.rawQuery==null&&u.rawFragment==null&&u.rawPath=="/inference/go/v1/models"&&value==GO_CATALOG_URL
    }.getOrDefault(false)
    fun url(config:ModelConfig,preset:ProviderPreset,fetchModels:Boolean):String? {
        if(preset.id=="opencode-go"){
            if(!fetchModels||config.providerId!="opencode-go"||!ProviderRequestMetadata.verifiedGoBase(config.baseUrl))return null
            return GO_CATALOG_URL.takeIf(::verifiedGoCatalogUrl)
        }
        if(fetchModels&&preset.modelsUrl!=null){
            // An edited chat base may use credentials scoped to a different service or tenant.
            if(config.baseUrl.trimEnd('/')!=preset.base.trimEnd('/'))return null
            return preset.modelsUrl
        }
        if(preset.id=="openrouter"&&fetchModels&&config.embedding)return config.baseUrl.trimEnd('/')+"/embeddings/models"
        val path=if(fetchModels)preset.modelsPath else preset.testPath
        if(preset.authHeader=="x-api-key"&&path!=null)return AnthropicWire.modelsUrl(config.baseUrl)
        if(config.providerId=="custom-responses"&&path!=null)return ResponsesWire.modelsUrl(config.baseUrl)
        return path?.let{config.baseUrl.trimEnd('/')+"/"+it}
    }
}
internal object ModelDirectoryParser {
    private val idPattern=Regex("[A-Za-z0-9][A-Za-z0-9._:/@+-]{0,199}")
    /** The API kinds an entry declares under its `api` object, such as chat-completions, messages or embeddings. */
    fun apis(obj:JSONObject):Set<String> = obj.optJSONObject("api")?.let{api->api.keys().asSequence().filter{api.optJSONObject(it)!=null&&ModelDirectoryCodec.name.matches(it.lowercase())}.map{it.lowercase()}.toSet()}?:emptySet()
    /** Keeps only sanitized, de-duplicated IDs; a non-null [apis] keeps only entries that declare one of them. */
    fun ids(entries:List<ModelDirectoryEntry>,apis:Set<String>?):List<String> =
        entries.filter{apis==null||it.apis.any{api->api in apis}}.mapNotNull{it.id.takeIf{id->idPattern.matches(id)}}.distinct().take(500)
}
