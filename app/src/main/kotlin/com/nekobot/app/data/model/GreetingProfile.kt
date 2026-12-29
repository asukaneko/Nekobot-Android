package com.nekobot.app.data.model

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject

data class GreetingProfile(
    val title: String = "",
    val scene: Map<String, String> = emptyMap(),
    val relationship: Map<String, Int> = emptyMap()
)

data class GreetingOption(
    val index: Int,
    val text: String,
    val profile: GreetingProfile
)

object GreetingProfileCodec {
    const val STATE_KEY: String = "greetingMeta"
    val RELATIONSHIP_KEYS: Set<String> = setOf(
        "affection", "trust", "familiarity", "dependency", "security", "jealousy"
    )

    fun options(
        firstMessage: String?,
        alternateGreetings: List<String>?,
        state: JsonObject?
    ): List<GreetingOption> {
        val texts = listOf(firstMessage.orEmpty()) + alternateGreetings.orEmpty()
        val items = state?.get(STATE_KEY)
            ?.takeIf { it.isJsonObject }?.asJsonObject
            ?.get("items")
            ?.takeIf { it.isJsonArray }?.asJsonArray
        return texts.mapIndexed { index, text ->
            val item = items?.takeIf { index < it.size() }?.get(index)
            GreetingOption(index = index, text = text, profile = parseProfile(item))
        }
    }

    fun options(preset: CharacterPreset): List<GreetingOption> =
        options(preset.firstMessage, preset.alternateGreetings, preset.state)

    fun mergeIntoState(state: JsonObject?, profiles: List<GreetingProfile>): JsonObject {
        val copy = state?.deepCopy() ?: JsonObject()
        val items = JsonArray()
        var hasAnyProfile = false
        profiles.forEach { profile ->
            val item = JsonObject()
            val title = profile.title.trim()
            if (title.isNotEmpty()) item.addProperty("title", title)

            val sceneObj = JsonObject()
            profile.scene.forEach { (key, value) ->
                if (value.isNotBlank()) sceneObj.addProperty(key, value)
            }
            if (sceneObj.size() > 0) item.add("scene", sceneObj)

            val relObj = JsonObject()
            profile.relationship.forEach { (key, value) ->
                if (key in RELATIONSHIP_KEYS) relObj.addProperty(key, value.coerceIn(0, 100))
            }
            if (relObj.size() > 0) item.add("relationship", relObj)

            if (item.size() > 0) hasAnyProfile = true
            items.add(item)
        }
        if (!hasAnyProfile) {
            copy.remove(STATE_KEY)
            return copy
        }
        val meta = JsonObject()
        meta.addProperty("version", 1)
        meta.add("items", items)
        copy.add(STATE_KEY, meta)
        return copy
    }

    fun findOptionByText(options: List<GreetingOption>, text: String): GreetingOption? {
        if (text.isBlank()) return null
        return options.firstOrNull { it.text.isNotBlank() && it.text == text }
            ?: options.firstOrNull { it.text.isNotBlank() && it.text.trim() == text.trim() }
    }

    private fun parseProfile(element: JsonElement?): GreetingProfile {
        if (element == null || !element.isJsonObject) return GreetingProfile()
        val obj = element.asJsonObject
        val title = obj.get("title")
            ?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }
            ?.asString?.trim().orEmpty()

        val scene = obj.get("scene")
            ?.takeIf { it.isJsonObject }?.asJsonObject
            ?.entrySet()?.mapNotNull { (key, value) ->
                if (key.isBlank() || !value.isJsonPrimitive || !value.asJsonPrimitive.isString) {
                    null
                } else {
                    val v = value.asString
                    if (v.isNotBlank()) key to v else null
                }
            }?.toMap().orEmpty()

        val relationship = obj.get("relationship")
            ?.takeIf { it.isJsonObject }?.asJsonObject
            ?.entrySet()?.mapNotNull { (key, value) ->
                if (key !in RELATIONSHIP_KEYS || !value.isJsonPrimitive) {
                    null
                } else {
                    val intValue = runCatching { value.asInt }.getOrNull()
                    intValue?.let { key to it.coerceIn(0, 100) }
                }
            }?.toMap().orEmpty()

        return GreetingProfile(title = title, scene = scene, relationship = relationship)
    }
}
