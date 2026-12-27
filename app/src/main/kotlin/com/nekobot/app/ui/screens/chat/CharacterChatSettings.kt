package com.nekobot.app.ui.screens.chat

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.nekobot.app.data.model.Session
import com.nekobot.app.data.model.UpdateSessionRequest

internal fun Session.hasCharacterChatSettings(): Boolean =
    !id.isNullOrBlank() && readOnly != true && companionMode != true && (
        sessionMode.equals("character", true) ||
            (sessionMode.equals("agent", true) && inheritCharacter == true) ||
            (sessionMode.isNullOrBlank() && !characterId.isNullOrBlank())
        )

internal fun Session.canConfigureDelay(local: Boolean): Boolean =
    local && hasCharacterChatSettings() && !sessionMode.isNullOrBlank()

private fun JsonElement?.field(key: String): String? =
    this?.takeIf { it.isJsonObject }?.asJsonObject?.get(key)?.takeIf { it.isJsonPrimitive }?.asString

// 只覆盖编辑的字段，保留服务端下发的语速等扩展配置，避免修改当前会话的原始 JSON。
private fun JsonElement?.editableConfig(): JsonObject =
    this?.takeIf { it.isJsonObject }?.asJsonObject?.deepCopy() ?: JsonObject()

internal val Session.ttsOn get() = ttsConfig.field("enabled").toBoolean()
internal val Session.voiceModelId get() = ttsConfig.field("model_id").orEmpty()
internal val Session.voiceName get() = ttsConfig.field("voice").orEmpty()
internal val Session.proactiveOn get() = proactiveChat.field("enabled").toBoolean()
internal val Session.proactiveMinutes get() =
    proactiveChat.field("interval_minutes")?.toIntOrNull()?.takeIf { it > 0 } ?: 60

internal fun Session.ttsSettings(
    enabled: Boolean = ttsOn,
    modelId: String = voiceModelId,
    voice: String = voiceName
) = ttsConfig.editableConfig().apply {
    addProperty("enabled", enabled)
    addProperty("model_id", modelId)
    addProperty("voice", voice)
}

internal fun Session.proactiveSettings(
    enabled: Boolean = proactiveOn,
    minutes: Int = proactiveMinutes
) = proactiveChat.editableConfig().apply {
    addProperty("enabled", enabled)
    addProperty("interval_minutes", minutes)
}

internal fun plotModeUpdate(enabled: Boolean) = UpdateSessionRequest(
    plotMode = enabled,
    plotRealTimeSync = if (enabled) null else false
)
