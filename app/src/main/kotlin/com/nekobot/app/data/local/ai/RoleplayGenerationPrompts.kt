package com.nekobot.app.data.local.ai

/**
 * 酒馆式定向重抽 / 续写的纯提示词与文本拼装工具（纯 JVM，便于单测）。
 *
 * - 定向重抽：上下文截到目标回复之前，把目标旧回复作为上一条 assistant 内容附上，
 *   再追加一条 user 导演指令要求按用户要求重写；结果作为新候选写回原气泡（swipes）。
 * - 续写：上下文包含目标回复当前正文，再追加一条 user 续写指令，让模型只输出新增部分；
 *   结果拼在原正文末尾，中间用 Markdown 分割线 `---` 分隔并存在同一气泡内。
 */
object RoleplayGenerationPrompts {
    const val CONTINUATION_SEPARATOR = "\n\n---\n\n"

    fun continuationPreviewSeed(original: String): String =
        if (original.isBlank()) "" else original.trimEnd() + CONTINUATION_SEPARATOR

    fun joinContinuation(original: String, continuation: String): String {
        val addition = continuation.trim()
        if (addition.isEmpty()) return original
        val base = original.trimEnd()
        return if (base.isEmpty()) addition else base + CONTINUATION_SEPARATOR + addition
    }

    fun buildDirectedRerollTail(
        historyBefore: List<Pair<String, String>>,
        previousReply: String,
        instruction: String
    ): List<Map<String, String>> {
        val trimmedInstruction = instruction.trim()
        val normalized = normalizeTurns(historyBefore)
        return if (normalized.lastOrNull()?.first == "user") {
            turnsToMaps(
                normalized + listOf(
                    "assistant" to previousReply,
                    "user" to buildString {
                        append("【重写指令】上面最后一条助手回复是需要重写的旧稿。请结合之前的对话上下文与角色设定，重新写一版回复。")
                        append("\n本次必须遵循的要求：\n").append(trimmedInstruction)
                        append("\n\n保持人设、世界观与剧情连贯；只输出重写后的回复正文，不要解释、前言、OOC 说明或复述要求。")
                    }
                )
            )
        } else {
            val draftBlock = if (previousReply.isNotBlank()) {
                "\n\n上一版内容供参考（不要照抄）：\n$previousReply"
            } else ""
            turnsToMaps(
                normalized + listOf(
                    "user" to buildString {
                        append("【重写指令】请根据角色设定重新生成一段符合当前情境的角色内容，本次必须遵循的要求：\n")
                            .append(trimmedInstruction)
                            .append(draftBlock)
                            .append("\n\n只输出新的正文，不要解释、前言或 OOC 说明。")
                    }
                )
            )
        }
    }

    fun buildContinueTail(
        historyBefore: List<Pair<String, String>>,
        currentReply: String
    ): List<Map<String, String>> {
        val normalized = normalizeTurns(historyBefore)
        val withCurrent = if (currentReply.isNotBlank()) {
            normalized + listOf("assistant" to currentReply)
        } else normalized
        val directive = buildString {
            append("【续写指令】请紧接上面最后一条角色回复的末尾，自然、连贯地继续往下写。")
            append("保持原有角色视角、文风与剧情节奏；直接输出紧接着新增的正文，不要重复已经写过的句子，不要总结全文，不要解释，不要使用 <||> 分隔符。")
        }
        return turnsToMaps(normalizeTurns(withCurrent + listOf("user" to directive)))
    }

    /** 过滤非对话角色、合并相邻同角色消息，保证角色交替干净。 */
    fun normalizeTurns(turns: List<Pair<String, String>>): List<Pair<String, String>> {
        val out = mutableListOf<Pair<String, String>>()
        for ((rawRole, content) in turns) {
            val role = when (rawRole.lowercase()) {
                "user", "human" -> "user"
                "assistant", "ai" -> "assistant"
                else -> continue
            }
            if (content.isBlank()) continue
            val last = out.lastOrNull()
            if (last != null && last.first == role) {
                out[out.lastIndex] = role to (last.second + "\n\n" + content)
            } else {
                out.add(role to content)
            }
        }
        return out
    }

    /** 替换酒馆常用的 {{user}} / {{char}} 宏（大小写与花括号内空格宽容处理）。 */
    fun applyMacros(text: String, userName: String, charName: String): String {
        if (!text.contains("{{")) return text
        return text
            // 闭合花括号必须转义：Android 的 ICU 正则不接受未配对的字面量 `}}`。
            .replace(Regex("\\{\\{\\s*char\\s*\\}\\}", RegexOption.IGNORE_CASE), charName)
            .replace(Regex("\\{\\{\\s*user\\s*\\}\\}", RegexOption.IGNORE_CASE), userName)
    }

    fun applyDepthInjections(
        history: List<Map<String, Any>>,
        injections: List<Pair<String, Int>>
    ): List<Map<String, Any>> {
        if (injections.isEmpty() || history.isEmpty()) return history
        val byIndex = sortedMapOf<Int, MutableList<String>>()
        injections.forEachIndexed { order, (content, depth) ->
            if (content.isBlank()) return@forEachIndexed
            val index = (history.size - depth).coerceIn(0, history.size)
            byIndex.getOrPut(index) { mutableListOf() }.add(content)
        }
        if (byIndex.isEmpty()) return history
        val result = ArrayList<Map<String, Any>>(history.size + injections.size)
        for (index in 0..history.size) {
            byIndex[index]?.let { blocks ->
                result.add(mapOf("role" to "system", "content" to blocks.joinToString("\n\n")))
            }
            if (index < history.size) result.add(history[index])
        }
        return result
    }

    private fun turnsToMaps(turns: List<Pair<String, String>>): List<Map<String, String>> =
        turns.map { (role, content) -> mapOf("role" to role, "content" to content) }
}
