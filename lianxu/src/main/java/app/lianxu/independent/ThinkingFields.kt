package app.lianxu.independent

import java.net.URI
import java.util.Locale
import org.json.JSONObject
import app.lianxu.independent.ThinkingMode.*

/** Keys are persisted in ModelConfig and backups. */
internal enum class ThinkingMode(val key: String, val label: String, val hint: String) {
    DEFAULT("default", "跟随模型默认", "不额外指定强度"),
    OFF("off", "关闭思考", "尽量让它直接答，不先想一大段"),
    ON("on", "允许思考", "允许先想再答，具体是否深度思考由模型决定"),
    LOW("low", "低", "少量思考，更快，也更省"),
    MEDIUM("medium", "中", "均衡思考，兼顾速度与深度"),
    HIGH("high", "高", "认真思考，兼顾速度和深度"),
    MAX("max", "Max", "尽量多想，通常最慢也最贵")
}

internal object ThinkingFields {
    private val protected = setOf("model", "messages", "stream", "tools", "tool_choice", "max_tokens", "max_completion_tokens", "response_format")
    private val anthropicProtected = protected + "system"
    private val responsesProtected = protected + setOf("system", "instructions", "input", "max_output_tokens", "store", "conversation", "previous_response_id", "reasoning_effort", "enable_thinking", "thinking", "output_config", "include")

    private fun anthropicBudget(mode: ThinkingMode): Int? = when (mode) {
        LOW -> 1024
        MEDIUM -> 4096
        HIGH -> 8192
        MAX -> 16384
        else -> null
    }

    /** The encoding is specific to one wire: Chat Completions fields, Anthropic Messages fields or Responses fields. */
    private enum class Encoding {
        NONE, EFFORT, ROUTER, THINKING, ADAPTIVE, ENABLE, THINKING_AND_EFFORT, ENABLE_AND_EFFORT, THINKING_OFF_OR_EFFORT,
        ANTHROPIC_ADAPTIVE, ANTHROPIC_BUDGET, RESPONSES_EFFORT;

        val anthropic get() = this == ANTHROPIC_ADAPTIVE || this == ANTHROPIC_BUDGET
        val responses get() = this == RESPONSES_EFFORT

        fun fields(mode: ThinkingMode, maxTokens: Int = Int.MAX_VALUE): Map<String, Any> {
            // Responses 模型即使强度跟随默认，也要请求可读的思考摘要，否则聊天里完全看不到思考。
            if (mode == DEFAULT && this != RESPONSES_EFFORT) return emptyMap()
            val type = if (mode == OFF) "disabled" else if (this == ADAPTIVE) "adaptive" else "enabled"
            val effort = if (mode == OFF) "none" else mode.key
            fun thinking() = JSONObject().put("type", type)
            return when (this) {
                NONE -> emptyMap()
                EFFORT -> mapOf("reasoning_effort" to effort)
                RESPONSES_EFFORT -> mapOf("reasoning" to JSONObject().put("summary", "auto").apply {
                    if (mode != DEFAULT) put("effort", effort)
                })
                ROUTER -> mapOf("reasoning" to JSONObject().put("effort", effort))
                THINKING, ADAPTIVE -> mapOf("thinking" to thinking())
                ENABLE -> mapOf("enable_thinking" to (mode != OFF))
                THINKING_AND_EFFORT -> if (mode == OFF) mapOf("thinking" to thinking())
                    else mapOf("thinking" to thinking(), "reasoning_effort" to effort)
                ENABLE_AND_EFFORT -> if (mode == OFF) mapOf("enable_thinking" to false)
                    else mapOf("enable_thinking" to true, "reasoning_effort" to effort)
                THINKING_OFF_OR_EFFORT -> if (mode == OFF) mapOf("thinking" to thinking())
                    else mapOf("reasoning_effort" to effort)
                ANTHROPIC_ADAPTIVE -> when (mode) {
                    OFF -> mapOf("thinking" to JSONObject().put("type", "disabled"))
                    ON -> mapOf("thinking" to JSONObject().put("type", "adaptive"))
                    else -> mapOf("thinking" to JSONObject().put("type", "adaptive"),
                        "output_config" to JSONObject().put("effort", mode.key))
                }
                ANTHROPIC_BUDGET -> if (mode == OFF) mapOf("thinking" to JSONObject().put("type", "disabled"))
                    else anthropicBudget(mode)?.takeIf { it in 1024 until maxTokens }
                        ?.let { mapOf("thinking" to JSONObject().put("type", "enabled").put("budget_tokens", it)) } ?: emptyMap()
            }
        }
    }

    private class Rule(
        val model: (String) -> Boolean,
        val encoding: Encoding,
        val modes: List<ThinkingMode>,
        val textContinuation: Boolean = false,
        val streamingOnly: Boolean = false
    )

    private fun ids(vararg names: String): (String) -> Boolean {
        val exact = names.map { it.lowercase(Locale.ROOT) }.toSet()
        return { it in exact }
    }

    private fun modelPattern(pattern: String): (String) -> Boolean = Regex(pattern)::matches

    private fun dated(vararg names: String): (String) -> Boolean =
        modelPattern(names.joinToString("|", "(?:", """)(?:-\d{4}-\d{2}-\d{2})?""") { Regex.escape(it) })

    private fun rule(model: (String) -> Boolean, encoding: Encoding, vararg modes: ThinkingMode,
        textContinuation: Boolean = false, streamingOnly: Boolean = false) =
        Rule(model, encoding, listOf(DEFAULT) + modes, textContinuation, streamingOnly)

    /** Boundary-aware series prefix matcher: a prefix ending in a separator extends; otherwise the next char must be a separator. */
    private fun series(vararg prefixes: String): (String) -> Boolean {
        val clean = prefixes.map { it.lowercase(Locale.ROOT) }
        val separators = "-._:/@"
        return { raw ->
            clean.any { prefix ->
                raw == prefix || (raw.startsWith(prefix) && (prefix.last() in separators || raw[prefix.length] in separators))
            }
        }
    }

    private val effortWire = mapOf(OFF to "none", LOW to "low", MEDIUM to "medium", HIGH to "high", MAX to "max")

    /**
     * Directory effort values only control a Go route when explicitly listed. Missing field falls back to
     * series rules; an explicit non-adjustable entry keeps only DEFAULT. OFF compares with its wire value "none".
     */
    private fun catalogRule(config: ModelConfig): Rule? {
        if (config.providerId != "opencode-go" || !ProviderRequestMetadata.verifiedGoBase(config.baseUrl)) return null
        val efforts = config.catalogEntry?.efforts ?: return null
        val encoding = when (ChatWireProtocol.of(config)) {
            ChatWireProtocol.ANTHROPIC_MESSAGES -> Encoding.ANTHROPIC_ADAPTIVE
            ChatWireProtocol.OPENAI_RESPONSES -> Encoding.RESPONSES_EFFORT
            ChatWireProtocol.OPENAI_CHAT -> Encoding.EFFORT
        }
        val modes = listOf(OFF, LOW, MEDIUM, HIGH, MAX).filter { mode ->
            val wire = effortWire[mode] ?: return@filter false
            wire in efforts
        }
        if (modes.isEmpty()) return Rule({ false }, Encoding.NONE, listOf(DEFAULT))
        return Rule({ false }, encoding, listOf(DEFAULT) + modes)
    }

    private val nonChatVariant = Regex("""(?:^|[./:-])(?:image|tts|embedding|audio|transcribe|realtime|instruct)(?=$|[./:-])""")
    private val routerExcluded = Regex("""openai/(?:o1-(?:mini|preview)(?:-.*)?|gpt-[56].*-(?:chat(?:-latest)?|decision))""")

    private val claudeAdaptiveNoOff = modelPattern("""claude-(?:opus|sonnet)-5-5(?:-\d{8})?""")
    private val claudeAdaptive = modelPattern("""claude-(?:opus|sonnet|haiku)-(?:4-[6-9]|[5-9](?:-\d+)?)(?:-\d{8})?""")
    private val claudeBudget = modelPattern("""claude-(?:3-7-sonnet|sonnet-4(?:-[05])?|opus-4(?:-[015])?|haiku-4-5)(?:-latest|-\d{8})?""")

    // The order places narrower documented exceptions before the model families.
    private val rules = buildMap {
        put("deepseek", listOf(
            rule(series("deepseek-flash","deepseek-v4-pro","deepseek-v4-flash","deepseek-v4.1-flash"),
                Encoding.THINKING_AND_EFFORT, OFF, LOW, HIGH, MAX, textContinuation = true)
        ))
        // Public Go catalog: these entries declare api.chat-completions. Iceman uses reasoning_details.
        put("opencode-go", listOf(
            rule(ids("deepseek-v4.1-flash", "glm-5.3", "glm-5.3-flash", "glm-5.4", "kimi-k3.1-pro"),
                Encoding.EFFORT, LOW, HIGH, MAX, textContinuation = true),
            rule(ids("deepseek-v4-pro"), Encoding.EFFORT, HIGH, MAX, textContinuation = true),
            rule(ids("minimax-m4", "minimax-m3.1-flash", "beam-contributor"),
                Encoding.EFFORT, LOW, MEDIUM, HIGH, MAX, textContinuation = true),
            rule(ids("hy4", "hy4-flash"), Encoding.EFFORT, OFF, HIGH, textContinuation = true),
            rule(ids("mimo-v2.6-pro", "mimo-v2.6-flash", "kimi-k3", "step-5", "longcat-2.5"),
                Encoding.NONE, textContinuation = true),
            rule(ids("iceman-contributor-free"), Encoding.NONE),
            rule(ids("muse-spark-1.2-contributor", "muse-spark-1.3-contributor"),
                Encoding.RESPONSES_EFFORT, LOW, MEDIUM, HIGH),
            rule(series("muse-ember-"), Encoding.RESPONSES_EFFORT, LOW, MEDIUM, HIGH, MAX),
            rule(ids("subq-savant-1.4-free"), Encoding.RESPONSES_EFFORT, LOW, HIGH, MAX),
            rule(ids("grok-4.7"), Encoding.RESPONSES_EFFORT, LOW, MEDIUM, HIGH),
            rule(claudeAdaptiveNoOff, Encoding.ANTHROPIC_ADAPTIVE, ON, LOW, MEDIUM, HIGH, MAX),
            rule(claudeAdaptive, Encoding.ANTHROPIC_ADAPTIVE, OFF, ON, LOW, MEDIUM, HIGH, MAX)
        ))
        put("anthropic", listOf(
            rule(claudeAdaptiveNoOff, Encoding.ANTHROPIC_ADAPTIVE, ON, LOW, MEDIUM, HIGH, MAX),
            rule(claudeAdaptive, Encoding.ANTHROPIC_ADAPTIVE, OFF, ON, LOW, MEDIUM, HIGH, MAX),
            rule(claudeBudget, Encoding.ANTHROPIC_BUDGET, OFF, LOW, MEDIUM, HIGH, MAX)
        ))
        put("opendesign-go", listOf(
            rule(series("mimo-v2.6-","kimi-k2.7-code"), Encoding.NONE),
            rule(series("gemini-4-"), Encoding.EFFORT, LOW, MEDIUM, HIGH),
            rule(series("minimax-m4","minimax-m3.1-flash","gpt-6-luna","gpt-5.6-luna",
                "claude-haiku-5.5","claude-sonnet-5.5","claude-opus-5.5","muse-ember-1.1"),
                Encoding.EFFORT, LOW, MEDIUM, HIGH, MAX),
            rule(series("deepseek-v4.1-flash","deepseek-v4-pro","deepseek-v4-flash","glm-5.4","glm-5.3"),
                Encoding.EFFORT, LOW, HIGH, MAX)
        ))
        put("openai", listOf(
            rule(series("gpt-4o","gpt-4.1"), Encoding.NONE),
            rule(series("gpt-5.5","gpt-5.6-luna","gpt-5.6-terra","gpt-6-luna"), Encoding.EFFORT, OFF, LOW, MEDIUM, HIGH, MAX),
            rule(series("gpt-5.6","gpt-6-astra","gpt-6.1-sol","gpt-6.2-astra","gpt-6.2-sol"), Encoding.EFFORT, LOW, MEDIUM, HIGH, MAX),
            rule(series("o1","o3","o4","gpt-5"), Encoding.EFFORT, LOW, MEDIUM, HIGH)
        ))
        put("openrouter", listOf(
            rule({ routerExcluded.matches(it) }, Encoding.NONE),
            rule(series("openrouter/auto","openrouter/free"), Encoding.NONE),
            rule(series("google/gemini-2.5","google/gemini-3","google/gemini-4"), Encoding.ROUTER, LOW, MEDIUM, HIGH),
            rule(series("openai/o1","openai/o3","openai/o4","openai/gpt-5","openai/gpt-6",
                "anthropic/claude-3.7","anthropic/claude-4","anthropic/claude-opus-4","anthropic/claude-sonnet-4",
                "anthropic/claude-haiku-4","anthropic/claude-opus-5","anthropic/claude-sonnet-5","anthropic/claude-haiku-5",
                "deepseek/deepseek-r1","deepseek/deepseek-v4","z-ai/glm-5","moonshotai/kimi-k3",
                "minimax/minimax-m4","minimax/minimax-m3.1","x-ai/grok-4"), Encoding.ROUTER, LOW, MEDIUM, HIGH, MAX)
        ))
        put("gemini", listOf(
            rule(modelPattern("""gemini-2\.5-(?:pro|flash|flash-lite)(?:-(?:preview(?:-\d{2}-\d{2})?|\d{3}))?"""),
                Encoding.EFFORT, OFF, LOW, MEDIUM, HIGH),
            rule(modelPattern("""gemini-(?:3-flash|3\.1-flash-lite|3\.5-flash(?:-lite)?|4-(?:hydrogen|neon|argon|carbon))(?:-(?:preview(?:-\d{2}-\d{2})?|\d{3}))?"""),
                Encoding.EFFORT, LOW, MEDIUM, HIGH)
        ))
        put("mimo", listOf(rule(series("mimo-v2.6"), Encoding.THINKING, OFF, ON, textContinuation = true)))
        put("zhipu-cn", listOf(
            rule(series("glm-4.7","glm-4.5v"), Encoding.NONE),
            rule(series("glm-5.4","glm-5.3"), Encoding.THINKING_AND_EFFORT, LOW, HIGH, MAX),
            rule(series("glm-5.2"), Encoding.THINKING_AND_EFFORT, OFF, HIGH, MAX),
            rule(series("glm-5.1","glm-5"), Encoding.THINKING, OFF, ON),
            rule(series("glm-4.6","glm-4.5"), Encoding.THINKING, OFF, ON)
        ))
        val moonshot = listOf(
            rule(series("kimi-k2.7-code"), Encoding.NONE),
            rule(series("kimi-k3"), Encoding.EFFORT, LOW, HIGH, MAX, textContinuation = true),
            rule(series("kimi-k2.6","kimi-k2.5"), Encoding.THINKING, OFF, ON)
        )
        put("moonshot", moonshot)
        put("moonshot-cn", moonshot)
        val miniMax = listOf(
            rule(series("minimax-m4","minimax-m3.1-flash"), Encoding.EFFORT, LOW, MEDIUM, HIGH, MAX, textContinuation = true),
            rule(series("minimax-m3"), Encoding.ADAPTIVE, OFF, ON)
        )
        put("minimax-cn", miniMax)
        put("minimax-intl", miniMax)
        val stepfun = listOf(
            rule(series("step-5-preview"), Encoding.EFFORT, LOW, MEDIUM, HIGH),
            rule(series("step-5"), Encoding.EFFORT, LOW, MEDIUM, HIGH, MAX),
            rule(series("step-3.7-flash"), Encoding.EFFORT, LOW, MEDIUM, HIGH),
            rule(series("step-3.5-flash"), Encoding.EFFORT, LOW, HIGH)
        )
        put("stepfun-cn", stepfun)
        put("stepfun-intl", stepfun)
        put("ark-cn", listOf(
            rule(series("glm-5-2"), Encoding.EFFORT, OFF, HIGH, MAX),
            rule(series("glm-5-4","glm-5-3","kimi-k3"), Encoding.EFFORT, LOW, HIGH, MAX),
            rule(series("deepseek-v4"), Encoding.EFFORT, OFF, LOW, HIGH, MAX),
            rule(series("doubao-seed"), Encoding.EFFORT, OFF, LOW, MEDIUM, HIGH)
        ))
        put("bailian-cn", listOf(
            rule(dated("qwen4-max", "qwen4-35b-a3b"), Encoding.EFFORT, OFF, LOW, HIGH, MAX),
            rule(modelPattern("""qwen(?:3\.8-(?:max|flash|27b|omni-flash)|3\.6-flash)(?:-\d{4}|-\d{4}-\d{2}-\d{2})?"""),
                Encoding.EFFORT, OFF, LOW, MEDIUM, HIGH),
            rule(ids("qwen3.8-2.4t-a95b"), Encoding.EFFORT, LOW, MEDIUM, HIGH),
            rule(ids("deepseek-v4.1-flash", "deepseek-v4.1-flash-1017", "deepseek-v4-flash-0731", "deepseek-v4-pro-0813"),
                Encoding.ENABLE_AND_EFFORT, OFF, LOW, HIGH, MAX),
            rule(ids("deepseek-v4-pro", "glm-5.2", "glm-5.2-fast-preview", "glm-5.1", "glm-5"),
                Encoding.ENABLE_AND_EFFORT, OFF, HIGH, MAX),
            rule(ids("glm-5.3", "zhipu/glm-5.4", "zhipu/glm-5.3", "zhipu/glm-5.3-flash", "zhipu/glm-5.3-flashx"),
                Encoding.EFFORT, LOW, HIGH, MAX),
            rule(ids("kimi-k3.1-pro"), Encoding.ENABLE_AND_EFFORT, OFF, LOW, MEDIUM, HIGH, MAX),
            rule(ids("kimi-k3"), Encoding.ENABLE_AND_EFFORT, OFF, LOW, HIGH, MAX),
            rule(modelPattern("""kimi/kimi-k3(?:[.-][a-z0-9.-]+)?"""), Encoding.NONE),
            rule(ids("minimax/minimax-m4", "minimax/minimax-m3.1-flash"), Encoding.EFFORT, LOW, MEDIUM, HIGH, MAX),
            rule(ids("minimax/minimax-m3"), Encoding.ADAPTIVE, OFF, ON),
            rule(ids("qwen3.7-max-preview", "qwen3.7-max-2026-05-17", "kimi-k2.7-code",
                "kimi/kimi-k2.7-code", "kimi/kimi-k2.7-code-highspeed"), Encoding.NONE),
            rule(ids("qwen3.5-122b-a10b", "qwen3.5-27b"), Encoding.ENABLE, OFF, ON, streamingOnly = true),
            rule(modelPattern(
                """qwen3\.7-max(?:-20\d{2}-\d\d-\d\d)?|""" +
                """qwen(?:3\.7-(?:plus|flash)|3\.6-plus|3\.5-(?:plus|flash)|-plus|-flash)(?:-\d{4}-\d{2}-\d{2}|-latest)?|""" +
                """qwen3\.6-35b-a3b|qwen3\.5-(?:397b-a17b|35b-a3b)|(?:kimi/)?kimi-k2\.[56]"""
            ), Encoding.ENABLE, OFF, ON)
        ))
        put("silicon-cn", listOf(
            rule(ids("pro/deepseek-ai/deepseek-v4", "deepseek-ai/deepseek-v4-flash", "pro/zai-org/glm-5.2"),
                Encoding.ENABLE_AND_EFFORT, OFF, HIGH, MAX),
            rule(modelPattern(
                """(?:pro/)?deepseek-ai/deepseek-v3\.(?:1(?:-[a-z0-9.-]+)?|2)|""" +
                """qwen/qwen3-[a-z0-9][a-z0-9.-]*|(?:pro/)?zai-org/glm-4\.6|zai-org/glm-4\.5(?:-air)?"""
            ), Encoding.ENABLE, OFF, ON)
        ))
        val tokenHub = listOf(
            rule(series("deepseek-v4-pro","deepseek-v4-flash"), Encoding.THINKING_OFF_OR_EFFORT, OFF, LOW, HIGH, MAX),
            rule(series("hy4"), Encoding.THINKING, OFF, ON),
            rule(series("hy3"), Encoding.THINKING_OFF_OR_EFFORT, OFF, LOW, HIGH),
            rule(series("glm-5.3","glm-5.4","kimi-k3"), Encoding.EFFORT, LOW, HIGH, MAX)
        )
        put("tokenhub-cn", tokenHub)
        put("tokenhub-intl", tokenHub)
        put("qianfan", listOf(
            rule(ids("ernie-light-dt-1.0"), Encoding.THINKING_AND_EFFORT, OFF, LOW, HIGH, MAX),
            rule(ids("ernie-5.5-flash-preview"), Encoding.THINKING_AND_EFFORT, OFF, LOW, MEDIUM, HIGH),
            rule(ids("deepseek-v4-pro", "deepseek-v4-pro-0813", "deepseek-v4.1-flash", "deepseek-v4.1-flash-1017"),
                Encoding.THINKING_AND_EFFORT, OFF, HIGH, MAX),
            rule(ids("glm-5.2", "glm-5.1", "glm-5"), Encoding.THINKING, OFF, ON),
            rule(ids("glm-5.3", "glm-5.3-flash"), Encoding.NONE),
            rule(modelPattern("""qwen3-[a-z0-9][a-z0-9.-]*"""), Encoding.ENABLE, OFF, ON)
        ))
    }

    private val bailianWorkspace = Regex("""[a-z0-9-]+\.cn-beijing\.maas\.aliyuncs\.com""")

    private fun officialBase(config: ModelConfig, providerId: String): Boolean {
        if (providerId == "opencode-go") return ProviderRequestMetadata.verifiedGoBase(config.baseUrl)
        val expected = URI(ProviderPresets.get(providerId).base)
        val actual = runCatching { URI(config.baseUrl.trim()) }.getOrNull() ?: return false
        val host = actual.host?.lowercase(Locale.ROOT) ?: return false
        if (!actual.scheme.equals("https", true) || actual.port !in setOf(-1, 443) ||
            actual.rawUserInfo != null || actual.rawQuery != null || actual.rawFragment != null) return false
        val path = actual.rawPath.orEmpty().trimEnd('/')
        if ((providerId == "deepseek" || providerId == "anthropic") && host == expected.host) return path.isEmpty() || path == "/v1"
        return path == expected.rawPath && (host == expected.host ||
            providerId == "bailian-cn" && bailianWorkspace.matches(host))
    }

    private fun findRule(config: ModelConfig): Rule? {
        val model = config.modelId.trim().lowercase(Locale.ROOT)
        if (nonChatVariant.containsMatchIn(model)) return null
        catalogRule(config)?.let { return it }
        val providerRules = rules[config.providerId] ?: return null
        if (!officialBase(config, config.providerId)) return null
        return providerRules.firstOrNull { it.model(model) }
    }

    fun supportsTextContinuation(config: ModelConfig) = findRule(config)?.textContinuation == true

    fun mode(raw: String) = ThinkingMode.entries.firstOrNull { it.key == raw } ?: DEFAULT

    fun options(config: ModelConfig): List<ThinkingMode> = findRule(config)?.modes ?: listOf(DEFAULT)

    private fun effectiveMode(stored: ThinkingMode, available: List<ThinkingMode>) = when {
        stored in available -> stored
        stored == ON && HIGH in available -> HIGH
        else -> DEFAULT
    }

    fun effectiveMode(config: ModelConfig): ThinkingMode = effectiveMode(mode(config.thinkingMode), options(config))

    fun apply(body: JSONObject, config: ModelConfig) {
        val protocol = ChatWireProtocol.of(config)
        val anthropic = protocol == ChatWireProtocol.ANTHROPIC_MESSAGES
        val responses = protocol == ChatWireProtocol.OPENAI_RESPONSES
        if (!config.embedding && config.thinkingCustom.isNotBlank()) {
            if (customError(config.thinkingCustom, anthropic, responses) != null) return
            val extra = JSONObject(config.thinkingCustom.trim())
            val maxTokens = body.optInt("max_tokens", body.optInt("max_output_tokens", Int.MAX_VALUE))
            extra.keys().forEach { key ->
                val value = extra.get(key)
                if (anthropic && key == "thinking" && value is JSONObject && value.optString("type") == "enabled") {
                    val budget = value.opt("budget_tokens") as? Number
                    if (budget != null && budget.toLong() >= maxTokens.toLong()) return@forEach
                }
                body.put(key, value)
            }
            return
        }
        val rule = findRule(config) ?: return
        if (rule.streamingOnly && !body.optBoolean("stream")) return
        if (rule.encoding.anthropic != anthropic) return
        if (rule.encoding.responses != responses) return
        val selected = effectiveMode(mode(config.thinkingMode), rule.modes)
        val limit = if (responses) body.optInt("max_output_tokens", Int.MAX_VALUE) else body.optInt("max_tokens", Int.MAX_VALUE)
        rule.encoding.fields(selected, limit).forEach { (key, value) -> body.put(key, value) }
    }

    /** Dynamic send-time conflict hint for a saved config whose route or protocol changed after it was saved. */
    fun runtimeConflict(config: ModelConfig): String? {
        if (config.embedding || config.thinkingCustom.isBlank()) return null
        val protocol = ChatWireProtocol.of(config)
        return customError(
            config.thinkingCustom,
            protocol == ChatWireProtocol.ANTHROPIC_MESSAGES,
            protocol == ChatWireProtocol.OPENAI_RESPONSES
        )?.let { "推理参数与当前接口冲突：$it" }
    }

    fun customError(raw: String, anthropic: Boolean = false, responses: Boolean = false): String? =
        customErrorFor(raw, anthropic, responses, legacyInclude = false)

    /** Persistence-only compatibility: 2.0.0 Responses configs could legally save `include`. */
    fun persistedCustomError(raw: String, anthropic: Boolean = false, responses: Boolean = false): String? =
        customErrorFor(raw, anthropic, responses, legacyInclude = responses)

    private fun customErrorFor(raw: String, anthropic: Boolean, responses: Boolean, legacyInclude: Boolean): String? {
        if (raw.isBlank()) return null
        val value = raw.trim()
        if (!value.startsWith("{")) return "请填一段花括号包起来的设置，例如 {\"reasoning_effort\":\"high\"}"
        val obj = runCatching { JSONObject(value) }.getOrNull() ?: return "这段写法有问题，检查一下括号、引号和逗号。"
        if (obj.length() == 0) return "这段是空的，填上内容或者留空都可以。"
        val reserved = when {
            responses -> if (legacyInclude) responsesProtected - "include" else responsesProtected
            anthropic -> anthropicProtected
            else -> protected
        }
        val blocked = obj.keys().asSequence().filter { it in reserved }.toList()
        if (blocked.isNotEmpty()) return "这里不能写 ${blocked.joinToString("、")}，这些程序自己会填。"
        return null
    }

    fun describe(config: ModelConfig): String {
        if (!config.embedding && config.thinkingCustom.isNotBlank()) {
            val protocol = ChatWireProtocol.of(config)
            return if (customError(config.thinkingCustom, protocol == ChatWireProtocol.ANTHROPIC_MESSAGES,
                    protocol == ChatWireProtocol.OPENAI_RESPONSES) != null)
                "当前自定义推理参数有误，请修正或清空。"
            else "已启用自定义推理参数，将按下方自定义字段发送。"
        }
        val rule = findRule(config)
        val stored = mode(config.thinkingMode)
        val selected = effectiveMode(stored, rule?.modes.orEmpty())
        val explanation = when {
            rule == null -> "此模型或地址的推理参数尚未适配，请求里不写思考参数，使用服务默认。"
            rule.encoding == Encoding.NONE -> "该模型在此接口未提供推理强度调节，请求里不写思考参数，使用服务默认。"
            selected == DEFAULT -> {
                // 跟随默认强度也可能仍然发送字段（例如 Responses 只请求摘要），文案必须如实说明。
                val written = rule.encoding.fields(selected, config.outputTokens)
                if (written.isEmpty()) "请求里不写思考参数，使用服务默认。" else {
                    val fields = written.entries.joinToString("、") { (key, value) ->
                        "$key=${if (value is JSONObject) value.toString().replace("\"", "") else value}"
                    }
                    if (rule.streamingOnly) "思考强度跟随模型默认，仅在流式请求中发送 $fields 请求思考摘要。"
                    else "思考强度跟随模型默认，会发送 $fields 请求思考摘要。"
                }
            }
            else -> {
                val written = rule.encoding.fields(selected, config.outputTokens)
                if (written.isEmpty()) "输出上限太小，放不下思考预算，请求里不写思考参数，使用服务默认。" else {
                    val fields = written.entries.joinToString("、") { (key, value) ->
                        "$key=${if (value is JSONObject) value.toString().replace("\"", "") else value}"
                    }
                    val scope = if (rule.streamingOnly) "仅在流式请求中发送" else "会发送"
                    "$scope $fields" + if (selected == OFF) "，尽量直接作答。" else "。"
                }
            }
        }
        return if (stored != DEFAULT && selected == DEFAULT) "原档位不适用于当前模型或地址。$explanation" else explanation
    }
}
