package app.lianxu.independent

import android.content.Context

/** 语音目录独立于测试数据库。仅在空白实例登记合成账号，结束时一并清理。 */
internal class SyntheticBreezeAccount(
    private val app: Context,
    keys: List<String>,
    private val roles: List<String> = emptyList()
) {
    private val prefs = app.getSharedPreferences("breezeblue-roles", Context.MODE_PRIVATE)
    private val owners = keys.map { stableDigest(it) }.toSet()

    init {
        check(prefs.getString("account", "").isNullOrEmpty() && !prefs.getBoolean("ready", false)) {
            "语音测试需要没有已连接账号的独立模拟器"
        }
    }

    fun close() {
        val account = BreezeVoiceAccount(app)
        roles.forEach(account::clearRole)
        if (account.accountId() in owners) {
            check(prefs.edit().remove("account").remove("voices").remove("catalog").remove("ready").commit())
        }
        val speech = ModelVault(app, "breezeblue-speech")
        owners.forEach { speech.delete("tts-$it") }
    }
}
