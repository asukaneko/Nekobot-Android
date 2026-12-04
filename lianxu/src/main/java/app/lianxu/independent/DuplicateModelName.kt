package app.lianxu.independent

import java.util.UUID

private val copySuffix = Regex(""" · 副本(?: [0-9]+)?$""")

internal fun duplicateModelName(sourceName: String, existingNames: Collection<String>): String {
    val root = copySuffix.replace(sourceName, "")
    val used = existingNames.toHashSet()
    var number = 1
    while (true) {
        val suffix = if (number == 1) " · 副本" else " · 副本 $number"
        val prefix = root.take(60 - suffix.length).dropLastWhile { it.isHighSurrogate() }
        val candidate = prefix + suffix
        if (candidate !in used) return candidate
        number++
    }
}

internal class DuplicateInput(val reason: String) : Exception(reason)

internal fun duplicateSavedConfig(
    sourceId: String,
    listConfigs: () -> List<ModelConfig>,
    readSecret: (String) -> String,
    save: (ModelConfig, String) -> Unit
): ModelConfig {
    // A cold vault list decrypts complete records. Reject mirror IDs before loading it.
    if (sourceId.isHostModel()) throw DuplicateInput("宿主模型由 NekoBot 管理，无法复制。")
    val rows = listConfigs()
    val saved = rows.firstOrNull { it.id == sourceId }
        ?: throw DuplicateInput("原配置已删除，请返回列表。")
    if (saved.id.isHostModel()) throw DuplicateInput("宿主模型由 NekoBot 管理，无法复制。")
    val secret = readSecret(saved.id)
    if (secret.isBlank()) throw DuplicateInput("请先为原配置保存密钥。")
    val duplicate = saved.copy(
        id = UUID.randomUUID().toString(),
        name = duplicateModelName(saved.name, rows.map { it.name })
    )
    ConfigRules.validate(duplicate, secret)?.let { throw DuplicateInput(it) }
    save(duplicate, secret)
    return duplicate
}
