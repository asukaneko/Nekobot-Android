package app.lianxu.independent

import androidx.core.content.edit

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URL
import java.net.URLEncoder


internal sealed interface ManualSpeechStatus {
    data object NeedVoiceService : ManualSpeechStatus
    data object NeedRoleVoice : ManualSpeechStatus
    data class Ready(val target: VoiceTarget) : ManualSpeechStatus
}

internal data class SavedVoice(val id: String, val name: String)
internal data class VoiceTarget(val account: String, val voice: String, val generation: Long, val catalog: Long = 0, val provider: VoiceVendor = VoiceVendor.OTHER)
internal data class VoiceEligibility(val target: VoiceTarget? = null, val reason: VoiceReason? = null)
internal fun roleVoiceEligibility(selected: String?, blocked: String?, voices: List<SavedVoice>, target: (String) -> VoiceTarget): VoiceEligibility = when {
    selected == null -> VoiceEligibility(reason = VoiceReason.NO_VOICE)
    selected == blocked -> VoiceEligibility(reason = VoiceReason.ROLE_VOICE_BLOCKED)
    voices.none { it.id == selected } -> VoiceEligibility(reason = VoiceReason.NO_VOICE)
    else -> VoiceEligibility(target(selected))
}

internal fun VoiceEligibility.manualStatus(hasVoices: () -> Boolean): ManualSpeechStatus = when {
    target != null -> ManualSpeechStatus.Ready(target)
    reason in listOf(VoiceReason.NO_VOICE, VoiceReason.ROLE_VOICE_BLOCKED) && hasVoices() -> ManualSpeechStatus.NeedRoleVoice
    else -> ManualSpeechStatus.NeedVoiceService
}

/** Immutable effective director settings for one role, read at schema/build and again at synthesis. */
internal data class VoiceDirectorConfig(
    val enabled: Boolean = false,
    val customTone: String = "",
    val manualGuidance: Float? = null,
)

internal data class VoiceDirection(val instructions: String? = null, val guidanceScale: Double? = null)

internal fun truncateCodePoints(value: String, max: Int): String {
    if (max <= 0) return ""
    val count = value.codePointCount(0, value.length)
    return if (count <= max) value else value.substring(0, value.offsetByCodePoints(0, max))
}

internal fun foldToneLines(raw: String): String =
    raw.replace("\r\n", " ").replace('\r', ' ').replace('\n', ' ').replace('\u2028', ' ').replace('\u2029', ' ')

/** Stored director tone: trim, fold line breaks into spaces, drop controls and cap at 300 code points. */
internal fun normalizeDirectorToneInput(raw: String): String =
    truncateCodePoints(foldToneLines(raw).filterNot { it.isISOControl() }.trim(), 300)

/** Model tone modifier: reject bad UTF-8/controls/blank; fold lines; truncate to 300 code points. */
internal fun sanitizeVoiceToneModifier(raw: Any?): String? {
    val text = raw as? String ?: return null
    if (!Charsets.UTF_8.newEncoder().canEncode(text)) return null
    val folded = foldToneLines(text)
    if (folded.any { it.isISOControl() }) return null
    if (folded.trim().isEmpty()) return null
    return normalizeDirectorToneInput(folded).takeIf { it.isNotEmpty() }
}

/** Round half-up to one decimal and clamp to 1.0..3.0; non-numbers/NaN/Infinity become null. */
internal fun sanitizeVoiceGuidanceModifier(raw: Any?): Double? {
    val number = raw as? Number ?: return null
    val value = number.toDouble()
    if (!value.isFinite()) return null
    val clamped = value.coerceIn(1.0, 3.0)
    return java.math.BigDecimal.valueOf(clamped).setScale(1, java.math.RoundingMode.HALF_UP).toDouble().coerceIn(1.0, 3.0)
}

internal fun sanitizeVoiceGuidanceScale(value: Double?): Double {
    val finite = value?.takeIf { it.isFinite() } ?: 2.0
    val clamped = finite.coerceIn(1.0, 3.0)
    return java.math.BigDecimal.valueOf(clamped).setScale(1, java.math.RoundingMode.HALF_UP).toDouble().coerceIn(1.0, 3.0)
}

internal fun clampDirectorGuidance(value: Float): Float {
    val finite = value.takeIf { it.isFinite() } ?: 2.0f
    val clamped = finite.coerceIn(1.0f, 3.0f)
    return (Math.round(clamped * 10.0) / 10.0).toFloat().coerceIn(1.0f, 3.0f)
}

/** Real-time override applied before every hot/cold synthesis call. */
internal fun resolveVoiceDirection(config: VoiceDirectorConfig, aiTone: String?, aiGuidance: Double?): VoiceDirection {
    if (!config.enabled) return VoiceDirection()
    val tone = sanitizeVoiceToneModifier(config.customTone.ifBlank { aiTone.orEmpty() }) ?: return VoiceDirection()
    val guidance = sanitizeVoiceGuidanceScale(config.manualGuidance?.toDouble() ?: aiGuidance ?: 2.0)
    return VoiceDirection(tone, guidance)
}

internal data class RequestedVoiceReply(
    val text: String,
    val target: VoiceTarget,
    val instructions: String? = null,
    val guidanceScale: Double? = null,
)

internal class BreezeVoiceAccount(context: Context) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("breezeblue-roles", Context.MODE_PRIVATE)
    private val vault get() = ModelVault(app, "breezeblue-speech")
    private val account get() = prefs.getString("account", "").orEmpty()
    companion object {
        private val updates = Mutex()
        private val stateLock = Any()
        @Volatile private var switching = false
    }

    fun clearRole(role:String)=synchronized(stateLock){
        prefs.edit {
            remove("allow:$role")
            remove("gen:$role")
            prefs.all.keys.filter { key ->
                ((key.startsWith("voice:") || key.startsWith("blocked:")) && key.split(':', limit = 3).getOrNull(2) == role) ||
                    (key.startsWith("director-") && key.endsWith(":$role"))
            }.forEach(::remove)
        }
    }
    fun directorEnabled(roleId:String):Boolean=prefs.getBoolean("director-enabled:$roleId",false)
    fun directorToneMode(roleId:String):String=if(prefs.getString("director-tone-mode:$roleId","auto")=="custom")"custom" else "auto"
    fun directorToneCustom(roleId:String):String=normalizeDirectorToneInput(prefs.getString("director-tone-custom:$roleId","").orEmpty())
    fun directorGuidanceMode(roleId:String):String=if(prefs.getString("director-guidance-mode:$roleId","auto")=="manual")"manual" else "auto"
    fun directorGuidanceManual(roleId:String):Float=clampDirectorGuidance(prefs.getFloat("director-guidance-manual:$roleId",2.0f))
    fun voiceDirector(roleId:String):VoiceDirectorConfig=VoiceDirectorConfig(
        enabled=directorEnabled(roleId),
        customTone=if(directorToneMode(roleId)=="custom") directorToneCustom(roleId) else "",
        manualGuidance=if(directorGuidanceMode(roleId)=="manual") directorGuidanceManual(roleId) else null,
    )
    fun directorConfig(roleId:String):VoiceDirectorConfig=voiceDirector(roleId)
    fun setDirectorEnabled(roleId:String,enabled:Boolean){prefs.edit().putBoolean("director-enabled:$roleId",enabled).apply()}
    fun setDirectorToneMode(roleId:String,mode:String){prefs.edit().putString("director-tone-mode:$roleId",if(mode=="custom")"custom" else "auto").apply()}
    fun setDirectorToneCustom(roleId:String,tone:String){
        val clean=normalizeDirectorToneInput(tone)
        val edit=prefs.edit().remove("director-tone-custom:$roleId")
        if(clean.isNotEmpty())edit.putString("director-tone-custom:$roleId",clean)
        edit.apply()
    }
    fun setDirectorGuidanceMode(roleId:String,mode:String){prefs.edit().putString("director-guidance-mode:$roleId",if(mode=="manual")"manual" else "auto").apply()}
    fun setDirectorGuidanceManual(roleId:String,value:Float){prefs.edit().putFloat("director-guidance-manual:$roleId",clampDirectorGuidance(value)).apply()}
    fun setDirectorGuidanceManual(roleId:String,value:Double)=setDirectorGuidanceManual(roleId,value.toFloat())
    fun enabled(role: String) = prefs.getBoolean("allow:$role", false)
    fun enable(role: String, on: Boolean) = synchronized(stateLock) {
        prefs.edit().putBoolean("allow:$role", on).putLong("gen:$role", System.nanoTime()).apply()
    }
    fun voices(): List<SavedVoice> {
        val rows = JSONArray(prefs.getString("voices", "[]"))
        return List(rows.length()) { rows.getJSONObject(it).let { row -> SavedVoice(row.getString("id"),row.getString("name")) } }
    }
    fun selected(role: String) = prefs.getString("voice:$account:$role", null)
    fun bind(role: String, choice: SavedVoice, expectedAccount: String) = synchronized(stateLock) {
        require(account.isNotEmpty() && expectedAccount == account && choice in voices())
        prefs.edit().putString("voice:$expectedAccount:$role",choice.id).remove("blocked:$expectedAccount:$role").putLong("gen:$role", System.nanoTime()).apply()
    }
    fun auditionLine() = prefs.getString("audition-line", null) ?: BreezeVoiceStudio.DEFAULT_LINE
    fun saveAuditionLine(line: String) {
        prefs.edit().putString("audition-line", line.trim().ifBlank { BreezeVoiceStudio.DEFAULT_LINE }).apply()
    }
    fun accountId() = account
    // Preference publication is the commit point. Screens observe it even when the refresh caller is cancelled.
    val catalogChanges = callbackFlow {
        val listener=android.content.SharedPreferences.OnSharedPreferenceChangeListener { _,key ->
            if(key=="catalog" || key=="ready") trySend(Triple(account,prefs.getLong("catalog",0),prefs.getBoolean("ready",false)))
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        trySend(Triple(account,prefs.getLong("catalog",0),prefs.getBoolean("ready",false)))
        awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }.distinctUntilChanged()
    fun target(role: String) = eligibility(role).target

    fun eligibility(role: String): VoiceEligibility = synchronized(stateLock) {
        if (!enabled(role)) return VoiceEligibility(reason = VoiceReason.ROLE_DISABLED)
        connectionEligibility(role)
    }
    fun manualSpeechStatus(role: String): ManualSpeechStatus = synchronized(stateLock) {
        connectionEligibility(role).manualStatus { voices().isNotEmpty() }
    }
    private fun connectionEligibility(role: String): VoiceEligibility {
        if (switching) return VoiceEligibility(reason = VoiceReason.SERVICE_NOT_READY)
        val owner = account
        if (owner.isEmpty()) return VoiceEligibility(reason = VoiceReason.MISSING_CREDENTIAL)
        val record = java.io.File(app.noBackupFilesDir, "breezeblue-speech/tts-$owner.enc")
        if (!record.isFile && !java.io.File(record.path + ".bak").isFile)
            return VoiceEligibility(reason = VoiceReason.MISSING_CREDENTIAL)
        if (!prefs.getBoolean("ready", false)) return VoiceEligibility(reason = VoiceReason.SERVICE_NOT_READY)
        return roleVoiceEligibility(selected(role), prefs.getString("blocked:$owner:$role", null), voices()) { voice ->
            VoiceTarget(owner, voice, prefs.getLong("gen:$role",0), prefs.getLong("catalog",0), VoiceVendor.BREEZEBLUE)
        }
    }
    private fun currentKey() = account.takeIf { it.isNotEmpty() }?.let { ModelVault.existingSecret(app.noBackupFilesDir,"breezeblue-speech","tts-$it") }
    internal fun keyFor(owner:String):String? = currentKey()?.takeIf { owner.isNotEmpty() && account==owner && stableDigest(it)==owner }
    suspend fun synthesize(role: String, reply: RequestedVoiceReply, moreVoiceParts:Boolean=false): ByteArray {
        return synthesizeChecked(role, reply, ensureTerminalPunctuation = true) { target(role) }
    }
    suspend fun synthesizeManual(role: String, text: String, target: VoiceTarget): ByteArray =
        synthesizeChecked(role, RequestedVoiceReply(text, target), ensureTerminalPunctuation = false) {
            (manualSpeechStatus(role) as? ManualSpeechStatus.Ready)?.target
        }

    private suspend fun synthesizeChecked(role: String, reply: RequestedVoiceReply, ensureTerminalPunctuation: Boolean, current: () -> VoiceTarget?): ByteArray {
        check(current() == reply.target)
        val provider = BreezeBlueSpeechProvider({
            currentKey()?.takeIf { current() == reply.target && stableDigest(it) == reply.target.account }
        }, AppServices.voiceConnections)
        return try { provider.synthesize(reply.text,reply.target.voice,reply.instructions,reply.guidanceScale,ensureTerminalPunctuation) }
        catch (e: BreezeBlueSpeechException) {
            if (e.code in listOf(401,403,404) || e.reason==BreezeBlueSpeechException.Reason.MISSING_CREDENTIAL)
                synchronized(stateLock) {
                    if (current()==reply.target) {
                        if(e.code==404) prefs.edit().putString("blocked:${reply.target.account}:$role",reply.target.voice).apply()
                        else prefs.edit().putBoolean("ready",false).apply()
                    }
                }
            throw e
        }
    }

    // Publish the new credential and catalog only after every requested page succeeds.
    suspend fun refresh(candidate: String? = null) = withContext(Dispatchers.IO) {
        updates.withLock {
            val key = candidate ?: currentKey() ?: error("请先配置 BreezeBlue")
            require(key.length in 1..8192 && key.all { it.code in 33..126 }) { "密钥格式无效" }
            val owner = stableDigest(key)
            val previous=account
            switching=candidate!=null && previous!=owner
            try {
                val models=JSONArray(readCatalog(key,"models"))
                require((0 until models.length()).any { models.getJSONObject(it).optString("model_id")=="breeze-tts-2" })
                val list = listPersonal(key)
                val json = JSONArray()
                list.forEach { json.put(JSONObject().put("id",it.id).put("name",it.name)) }
                currentCoroutineContext().ensureActive()
                if (candidate != null) vault.save(ModelConfig("tts-$owner","BreezeBlue","custom","https://api.breeze.blue","breeze-tts-2"),key)
                synchronized(stateLock) {
                    val edit=prefs.edit().putString("account",owner).putString("voices",json.toString())
                        .putLong("catalog",System.nanoTime()).putBoolean("ready",true)
                    prefs.all.keys.filter{it.startsWith("blocked:$owner:")}.forEach(edit::remove)
                    check(edit.commit())
                }
                if(previous.isNotEmpty() && previous!=owner) vault.delete("tts-$previous")
                list
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                if (e is CatalogFailure && e.status in setOf(401,403) && owner == account) prefs.edit().putBoolean("ready",false).apply()
                if(e is CatalogFailure && e.status==429)throw IOException("音色服务暂时限流，请稍后再试")
                throw IOException("无法更新 BreezeBlue 音色，请检查密钥、权限或网络")
            } finally { switching=false }
        }
    }
    private class CatalogFailure(val status:Int):IOException()
    private fun readCatalog(key:String,path:String):String {
        val c = AppServices.voiceConnections.open(URL("https://api.breeze.blue/v1/$path"))
        return try {
            c.instanceFollowRedirects=false; c.useCaches=false; c.connectTimeout=8000; c.readTimeout=15000
            c.setRequestProperty("xi-api-key",key)
            val status=c.responseCode
            if(status!=200)throw CatalogFailure(status)
            val bytes=java.io.ByteArrayOutputStream()
            c.inputStream.use { input ->
                val buf=ByteArray(8192)
                while(true){ val n=input.read(buf); if(n<0) break; require(bytes.size()+n<=2*1024*1024); bytes.write(buf,0,n) }
            }
            bytes.toString("UTF-8")
        } finally { c.disconnect() }
    }

    private fun listPersonal(key: String): List<SavedVoice> {
        val result = linkedMapOf<String,SavedVoice>()
        val seen = mutableSetOf<String>()
        var token = ""
        var page = 1
        do {
            require(page <= 200)
            val cursor = if (token.isEmpty()) "page=$page" else "next_page_token="+URLEncoder.encode(token,"UTF-8")
            val json = JSONObject(readCatalog(key,"voices?voice_type=personal&page_size=50&$cursor"))
            val rows=json.getJSONArray("voices")
            for (i in 0 until rows.length()) {
                val row=rows.getJSONObject(i);val id=row.getString("voice_id")
                require(id.isNotBlank());result[id]=SavedVoice(id,row.optString("name",id))
            }
            if(!json.getBoolean("has_more")) break
            token=if(json.isNull("next_page_token")) "" else json.getString("next_page_token")
            require(rows.length()>0 && (token.isEmpty() || seen.add(token)))
            page++
        } while(true)
        return result.values.toList()
    }
}
