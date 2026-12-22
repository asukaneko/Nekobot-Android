package app.lianxu.independent

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

fun interface HostModelBridge {
    suspend fun listLocalModels(): List<HostModelSnapshot>
}

// Keep credentials out of generated toString output.
class HostModelSnapshot(
    val hostId: String, val name: String, val baseUrl: String, val model: String,
    val apiKey: String, val purpose: String, val active: Boolean,
    val contextTokens: Int?, val outputTokens: Int?, val supportsStream: Boolean = true
) {
    internal fun config(): ModelConfig {
        // Host mirrors only ever speak the host's verified OpenAI Chat/Embedding paths. Never map
        // them onto presets that would select Anthropic/Responses, OpenCode Go session routes or
        // a different auth header; anything else stays a plain custom OpenAI-compatible config.
        val endpoint = baseUrl.trim().trimEnd('/')
        val provider = ProviderPresets.all.firstOrNull { preset ->
            preset.id !in setOf("custom", "opencode-go", "anthropic", "custom-anthropic", "custom-responses") &&
                preset.authHeader == "Authorization" && preset.base.isNotBlank() &&
                preset.base.trim().trimEnd('/') == endpoint
        }?.id ?: "custom"
        val limits = ModelTokenPolicy.capability(provider, endpoint, model)
        val defaults = ModelTokenPolicy.defaults(provider, endpoint, model)
        val context = (contextTokens?.takeIf { it > 0 } ?: defaults.context).coerceIn(4096, limits?.context ?: 2000000)
        val output = (outputTokens?.takeIf { it > 0 } ?: minOf(defaults.chat, context / 4))
            .coerceIn(1, minOf(context - 1, limits?.maxOutput ?: ModelTokenPolicy.MAX_OUTPUT))
        return ModelConfig("host-" + stableDigest(hostId).take(24), name, provider, endpoint, model, context, output,
            streamReplies = supportsStream, embedding = purpose == ModelPurpose.EMBEDDING.key)
    }
}

internal fun String.isHostModel() = startsWith("host-")
internal const val FOLLOW_PREFIX = "host-model-follow:"

internal fun followedModel(purpose: ModelPurpose, models: List<HostModelSnapshot>, current: String, follow: Boolean): String {
    if (!follow || purpose !in listOf(ModelPurpose.CHAT, ModelPurpose.EMBEDDING)) return current
    val eligible = models.filter { it.purpose == purpose.key }
    val preferred = eligible.firstOrNull { it.active } ?: eligible.firstOrNull { purpose == ModelPurpose.CHAT }
    return preferred?.config()?.id ?: current.takeUnless { it.isHostModel() }.orEmpty()
}

internal class HostModelChanges(models: List<HostModelSnapshot>, existing: List<ModelConfig>, readKey: (String) -> String) {
    val writes = mutableMapOf<ModelConfig, String>()
    val purposes = mutableMapOf<String, String>()
    val removed: Set<String>

    init {
        val mirrors = existing.filter { it.id.isHostModel() }.associateBy { it.id }
        for (model in models) {
            val config = model.config()
            val old = mirrors[config.id]
            if (ModelKeyDraft.needsWrite(old, config, old?.let { readKey(it.id) }.orEmpty(), model.apiKey)) {
                writes[config] = model.apiKey
            }
            purposes[config.id] = model.purpose
        }
        removed = mirrors.keys - purposes.keys
    }
}

internal object HostModelSync {
    private val mutex = Mutex()

    suspend fun refresh(store: Store, vault: ModelVault, bridge: HostModelBridge = LianxuModule.hostModels) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val models = bridge.listLocalModels()
            AppMutationGate.read {
                val followedPurposes = listOf(ModelPurpose.CHAT, ModelPurpose.EMBEDDING)
                // Local role editing does not require a model. Never update mirrors or rewrite a damaged selection file.
                val selected = try { followedPurposes.associateWith(vault::purposeId) }
                catch (_: ModelVault.InvalidSelections) { return@read models.associate { it.config().id to it.purpose } }
                val changes = HostModelChanges(models, vault.list(), vault::secret)
                changes.writes.forEach { (config, key) -> vault.save(config, key) }
                for (purpose in followedPurposes) {
                    val follow = store.readableDatabase.rawQuery("SELECT value FROM preferences WHERE key=?",
                            arrayOf(FOLLOW_PREFIX + purpose.key)).use { !it.moveToFirst() || it.getString(0) == "1" }
                    val current = selected.getValue(purpose)
                    val next = followedModel(purpose, models, current, follow)
                    if (next != current) vault.setPurpose(purpose, next)
                }
                changes.removed.forEach(vault::delete)
                changes.purposes.toMap()
            }
        }
    }

    fun select(store: Store, vault: ModelVault, purpose: ModelPurpose, id: String) = AppMutationGate.read {
        val db = store.writableDatabase
        db.beginTransaction()
        try {
            db.execSQL("INSERT OR REPLACE INTO preferences(key,value) VALUES(?, '0')",
                arrayOf(FOLLOW_PREFIX + purpose.key))
            vault.setPurpose(purpose, id)
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }
}
