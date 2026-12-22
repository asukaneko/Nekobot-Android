package app.lianxu.independent

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.min

/**
 * Minimal, sanitized capability snapshot for one model directory entry.
 * Only fields the app explicitly consumes are kept; raw responses, endpoints and keys are never stored.
 */
data class ModelDirectoryEntry(
    val id: String,
    val apis: Set<String> = emptySet(),
    val recommendedApi: String? = null,
    /** null = field missing (fall back to series rules); empty = explicitly not adjustable. */
    val efforts: Set<String>? = null,
    val context: Int? = null,
    val output: Int? = null,
    val type: String = ""
) {
    fun isEmbeddingOnly(): Boolean =
        type.equals("embedding", true) || (apis.isNotEmpty() && apis.all { it == "embeddings" })

    /** Validated positive directory limits for draft suggestions only; never used as a hard vault check. */
    fun suggestedLimits(): Pair<Int, Int>? {
        val c = context ?: return null
        val o = output ?: return null
        return if (c > 0 && o > 0 && o < c) c to o else null
    }
}

internal data class ModelCatalogSnapshot(val version: Long = 0L, val entries: List<ModelDirectoryEntry> = emptyList()) {
    fun find(id: String): ModelDirectoryEntry? = entries.firstOrNull { it.id == id }
}

/** Compact, sanitized persistence for one ModelVault namespace. No raw payload, URL or credential is stored. */
internal class ModelCatalogStore(private val context: Context, private val namespace: String) {
    private val prefs get() = context.applicationContext.getSharedPreferences(prefsName(namespace), Context.MODE_PRIVATE)

    fun load(): ModelCatalogSnapshot {
        val raw = runCatching { prefs.getString(KEY, null) }.getOrNull() ?: return ModelCatalogSnapshot()
        return ModelCatalogCodec.decode(raw) ?: ModelCatalogSnapshot()
    }

    fun save(entries: List<ModelDirectoryEntry>): ModelCatalogSnapshot {
        val previous = load()
        val clean = entries.mapNotNull { it.clean() }.distinctBy { it.id }.take(MAX_ENTRIES)
        if (clean.isEmpty()) throw IllegalArgumentException("empty model catalog")
        val next = ModelCatalogSnapshot(previous.version + 1L, clean)
        val encoded = ModelCatalogCodec.encode(next)
        prefs.edit(commit = true) { putString(KEY, encoded) }
        return next
    }

    private fun ModelDirectoryEntry.clean(): ModelDirectoryEntry? {
        if (!ModelDirectoryCodec.id.matches(id)) return null
        val apis = apis.filter { ModelDirectoryCodec.name.matches(it) }.toSet()
        val recommended = recommendedApi?.lowercase()?.takeIf { ModelDirectoryCodec.name.matches(it) }
        val levels = efforts?.map { it.lowercase() }?.filter { ModelDirectoryCodec.name.matches(it) }?.take(32)?.toSet()
        val type = type.lowercase().takeIf { ModelDirectoryCodec.type.matches(it) } ?: ""
        return ModelDirectoryEntry(
            id,
            apis,
            recommended,
            levels,
            context?.takeIf { it > 0 },
            output?.takeIf { it > 0 },
            type
        )
    }

    internal companion object {
        const val KEY = "snapshot-v1"
        const val MAX_ENTRIES = 500
        fun prefsName(namespace: String) = "lianxu-model-catalog-$namespace"
    }
}

internal object ModelDirectoryCodec {
    val id = Regex("[A-Za-z0-9][A-Za-z0-9._:/@+-]{0,199}")
    val name = Regex("[a-z0-9._-]{1,64}")
    val type = Regex("[a-z0-9_-]{1,32}")
    val effort = Regex("[a-z0-9_-]{1,24}")
}

internal object ModelCatalogCodec {
    private const val FORMAT = 1

    fun encode(snapshot: ModelCatalogSnapshot): String = JSONObject()
        .put("v", FORMAT)
        .put("version", snapshot.version)
        .put("models", JSONArray().apply {
            snapshot.entries.forEach { entry ->
                put(JSONObject().apply {
                    put("id", entry.id)
                    if (entry.recommendedApi != null) put("recommended_api", entry.recommendedApi)
                    if (entry.apis.isNotEmpty()) put("api", JSONArray(entry.apis.toList()))
                    entry.efforts?.let { levels -> put("efforts", JSONArray(levels.toList())) }
                    entry.context?.let { put("context", it) }
                    entry.output?.let { put("output", it) }
                    if (entry.type.isNotEmpty()) put("type", entry.type)
                })
            }
        }).toString()

    fun decode(raw: String): ModelCatalogSnapshot? = runCatching {
        val root = JSONObject(raw)
        require(root.optInt("v", -1) == FORMAT)
        val version = root.optLong("version", -1L)
        require(version >= 0L)
        val models = root.optJSONArray("models") ?: return@runCatching null
        require(models.length() <= ModelCatalogStore.MAX_ENTRIES)
        val entries = mutableListOf<ModelDirectoryEntry>()
        for (i in 0 until models.length()) {
            val obj = models.optJSONObject(i) ?: return@runCatching null
            val allowed = setOf("id", "recommended_api", "api", "efforts", "context", "output", "type")
            require(obj.keys().asSequence().all { it in allowed })
            val id = obj.optString("id", "")
            require(ModelDirectoryCodec.id.matches(id))
            val recommended = obj.opt("recommended_api")?.takeUnless { it == JSONObject.NULL }?.let {
                require(it is String && ModelDirectoryCodec.name.matches(it.lowercase()))
                it.lowercase()
            }
            val apis = obj.optJSONArray("api")?.let { arr ->
                val set = mutableSetOf<String>()
                for (j in 0 until arr.length()) {
                    val item = arr.opt(j)
                    require(item is String && ModelDirectoryCodec.name.matches(item.lowercase()))
                    set += item.lowercase()
                }
                set
            } ?: emptySet()
            val efforts = if (obj.has("efforts") && !obj.isNull("efforts")) {
                val arr = obj.optJSONArray("efforts") ?: error("bad efforts")
                val set = mutableSetOf<String>()
                for (j in 0 until arr.length()) {
                    val item = arr.opt(j)
                    require(item is String && ModelDirectoryCodec.name.matches(item.lowercase()))
                    set += item.lowercase()
                }
                set
            } else null
            fun positive(key: String): Int? {
                if (!obj.has(key) || obj.isNull(key)) return null
                val value = obj.opt(key) as? Number ?: error("bad $key")
                val long = value.toLong()
                require(long > 0 && long <= Int.MAX_VALUE && value.toDouble() == long.toDouble())
                return long.toInt()
            }
            val type = obj.opt("type")?.takeUnless { it == JSONObject.NULL }?.let {
                require(it is String && ModelDirectoryCodec.type.matches(it.lowercase()))
                it.lowercase()
            } ?: ""
            entries += ModelDirectoryEntry(id, apis, recommended, efforts, positive("context"), positive("output"), type)
        }
        ModelCatalogSnapshot(version, entries.distinctBy { it.id })
    }.getOrNull()
}

/** Namespace-scoped in-process snapshot pointer; UI observes versions, in-flight ModelConfig copies stay immutable. */
internal object ModelCatalogCache {
    private val snapshots = mutableMapOf<String, ModelCatalogSnapshot>()
    private val versions = mutableStateOfVersionMap()
    private val revision = MutableStateFlow(0L)

    @Synchronized
    fun get(namespace: String): ModelCatalogSnapshot? = snapshots[namespace]

    @Synchronized
    fun publish(namespace: String, snapshot: ModelCatalogSnapshot) {
        snapshots[namespace] = snapshot
        versions[namespace] = snapshot.version
        revision.value = revision.value + 1L
    }

    @Synchronized
    fun version(namespace: String): Long = versions[namespace] ?: 0L

    @Synchronized
    fun revision(): Long = revision.value

    @Synchronized
    internal fun resetForTest() {
        snapshots.clear()
        versions.clear()
        revision.value = 0L
    }

    // Compose snapshot state map so screens reading a catalog version recompose when it changes.
    private fun mutableStateOfVersionMap() = androidx.compose.runtime.mutableStateMapOf<String, Long>()
}

internal fun ModelDirectoryEntry.suggestedDefaults(): ModelTokenDefaults? {
    val (context, output) = suggestedLimits() ?: return null
    return ModelTokenDefaults(minOf(ModelTokenPolicy.DEFAULT_CONTEXT, context), min(ModelTokenPolicy.DEFAULT_CHAT, output), min(ModelTokenPolicy.DEFAULT_MEMORY, output))
}

/** Parse only whitelist fields from one raw directory object; malformed fields are ignored, never copied raw. */
internal fun parseModelDirectoryEntry(obj: JSONObject): ModelDirectoryEntry? {
    val id = obj.optString("id", "")
    if (!ModelDirectoryCodec.id.matches(id)) return null
    val apis = ModelDirectoryParser.apis(obj)
    val recommended = (obj.opt("recommended_api") as? String)?.trim()?.lowercase()?.takeIf {
        ModelDirectoryCodec.name.matches(it)
    }
    fun positive(key: String): Int? {
        val raw = obj.opt(key) ?: return null
        if (raw !is Number) return null
        val d = raw.toDouble()
        if (!d.isFinite() || d < 1.0 || d > Int.MAX_VALUE.toDouble() || d != Math.floor(d)) return null
        return raw.toInt()
    }
    val limit = obj.optJSONObject("limit")
    val context = limit?.let { l -> l.opt("context")?.let { raw ->
        if (raw !is Number) null else {
            val d = raw.toDouble()
            if (!d.isFinite() || d < 1.0 || d > Int.MAX_VALUE.toDouble() || d != Math.floor(d)) null else raw.toInt()
        }
    } }
    val output = limit?.let { l -> l.opt("output")?.let { raw ->
        if (raw !is Number) null else {
            val d = raw.toDouble()
            if (!d.isFinite() || d < 1.0 || d > Int.MAX_VALUE.toDouble() || d != Math.floor(d)) null else raw.toInt()
        }
    } }
    val type = (obj.opt("type") as? String)?.trim()?.lowercase()?.takeIf { ModelDirectoryCodec.type.matches(it) } ?: ""
    val efforts = parseModelEfforts(obj)
    return ModelDirectoryEntry(id, apis, recommended, efforts, context, output, type)
}

private fun parseModelEfforts(obj: JSONObject): Set<String>? {
    val capabilities = obj.optJSONObject("capabilities") ?: return null
    if (!capabilities.has("reasoning") || capabilities.isNull("reasoning")) return null
    val reasoningValue = capabilities.opt("reasoning")
    if (reasoningValue is Boolean) return if (reasoningValue) null else emptySet()
    val reasoning = reasoningValue as? JSONObject ?: return emptySet()
    if (!reasoning.has("effort") || reasoning.isNull("effort")) return null
    val raw = reasoning.opt("effort")
    fun sanitize(values: Sequence<Any?>): Set<String> = values.mapNotNull { item ->
        (item as? String)?.trim()?.lowercase()?.takeIf { ModelDirectoryCodec.effort.matches(it) }
    }.take(32).toSet()
    return when (raw) {
        is JSONArray -> sanitize((0 until raw.length()).asSequence().map { raw.opt(it) })
        is String -> sanitize(sequenceOf(raw))
        is JSONObject -> {
            val supported = raw.optJSONArray("supported") ?: raw.optJSONArray("levels") ?: raw.optJSONArray("values")
            if (supported != null) sanitize((0 until supported.length()).asSequence().map { supported.opt(it) })
            else sanitize(raw.keys().asSequence().filter { key ->
                val v = raw.opt(key)
                v == true || v is JSONObject || v is JSONArray
            })
        }
        is Boolean -> if (raw) null else emptySet()
        else -> emptySet()
    }
}
