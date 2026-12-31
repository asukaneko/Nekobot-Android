package com.nekobot.app.data.model

import com.google.gson.JsonParser

/** 角色卡只解析简单的双花括号占位符，不执行表达式，也不递归展开填写内容。 */
class CardMacros(
    private val character: String,
    val values: Map<String, String>,
    val persona: String? = null
) {
    fun render(text: String): String {
        if ("{{" !in text) return text
        return token.replace(text) { match ->
            when (val key = match.groupValues[1].lowercase()) {
                "char" -> character
                "persona" -> persona
                else -> values[key]
            }?.takeIf { it.isNotBlank() } ?: match.value
        }
    }

    companion object {
        fun forSession(name: String?, values: Map<String, String>, persona: String?): CardMacros {
            val simple = CardMacros(name.orEmpty(), values)
            if (persona.isNullOrBlank()) return simple
            return CardMacros(name.orEmpty(), values, simple.render(persona))
        }

        private val token = Regex("""(?<!\{)\{\{\s*([\p{L}_][\p{L}\p{N}_.-]{0,63})\s*\}\}(?!\})""")
        // 酒馆的自动字段与指令不是用户人设。
        private val builtin = setOf(
            "char", "persona", "description", "personality", "scenario", "mesexamples", "mesexamplesraw",
            "system", "systemprompt", "charprompt", "charjailbreak", "charversion", "charinstruction",
            "group", "groupnotmuted", "charifnotgroup", "notchar", "original", "input", "model",
            "time", "date", "weekday", "isodate", "isotime", "idle_duration", "lastmessage", "lastmessageid",
            "lastusermessage", "lastcharmessage", "firstincludedmessageid", "firstdisplayedmessageid",
            "lastswipeid", "currentswipeid", "maxprompt", "maxcontext", "random", "pick", "roll",
            "newline", "trim", "space", "noop", "reverse", "getvar", "setvar", "getglobalvar", "setglobalvar"
        )

        fun fields(card: CharacterPreset): List<String> {
            val texts = listOfNotNull(card.description, card.basicInfo, card.personality, card.scenario,
                card.systemPrompt, card.responseFormat, card.exampleDialogues, card.firstMessage, card.greeting) +
                card.rules.orEmpty() + card.alternateGreetings.orEmpty()
            return texts.asSequence().flatMap { token.findAll(it) }
                .map { it.groupValues[1].lowercase() }.filterNot { it in builtin }.distinct()
                .sortedBy { it != "user" }.toList()
        }

        fun decode(json: String?): Map<String, String> {
            if (json.isNullOrBlank()) return emptyMap()
            return runCatching {
                JsonParser.parseString(json).asJsonObject.entrySet().mapNotNull { (key, item) ->
                    if (key in builtin || !item.isJsonPrimitive || !item.asJsonPrimitive.isString) null
                    else item.asString.trim().takeIf { it.isNotEmpty() }?.let { key to it }
                }.toMap()
            }.getOrDefault(emptyMap())
        }
    }
}
