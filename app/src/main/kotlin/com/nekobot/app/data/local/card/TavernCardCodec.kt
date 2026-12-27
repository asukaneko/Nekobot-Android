package com.nekobot.app.data.local.card

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.nekobot.app.data.model.CharacterPreset
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.zip.CRC32

/** 角色卡导出格式：Nekobot 私有 JSON，或酒馆 PNG / V2 / V3 JSON。 */
enum class CharacterExportFormat(val mimeType: String, val fileExtension: String) {
    NEKOBOT_JSON("application/json", "json"),
    TAVERN_PNG("image/png", "png"),
    TAVERN_V2_JSON("application/json", "json"),
    TAVERN_V3_JSON("application/json", "json");

    /** 建议文件名后缀（不含角色名），便于用户一眼区分格式。 */
    val fileSuffix: String
        get() = when (this) {
            NEKOBOT_JSON -> "_nekobot"
            TAVERN_PNG -> ""
            TAVERN_V2_JSON -> "_v2"
            TAVERN_V3_JSON -> "_v3"
        }

    fun suggestedFileName(characterName: String?): String {
        val source = characterName?.trim().orEmpty().ifBlank { "character" }
        // 逐字符过滤，避免依赖各平台对 POSIX 字符类（如 \p{Cntrl}）的正则支持差异。
        val safe = buildString {
            source.forEach { ch ->
                append(if (ch.isISOControl() || ch in "\\/:*?\"<>|") '_' else ch)
            }
        }
            .take(80)
            .ifBlank { "character" }
        return "$safe$fileSuffix.$fileExtension"
    }
}

/**
 * Nekobot 角色卡与 SillyTavern Character Card V2 / V3 之间的转换。
 *
 * 全部为纯 JVM 逻辑（不依赖 Android 类），方便单元测试验证导出/再导入闭环。
 * Nekobot 特有且酒馆标准字段放不下的内容写入 `data.extensions.nekobot`，
 * 酒馆侧会忽略未知扩展，Nekobot 自己再导入时则能完整还原。
 */
object TavernCardMapper {
    private val compactGson: Gson = GsonBuilder().disableHtmlEscaping().create()
    private val prettyGson: Gson = GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create()

    fun toNekobotJson(preset: CharacterPreset, pretty: Boolean = true): String =
        (if (pretty) prettyGson else compactGson).toJson(preset)

    fun toV2Json(preset: CharacterPreset, pretty: Boolean = true): String =
        (if (pretty) prettyGson else compactGson).toJson(buildEnvelope(preset, version = 2))

    fun toV3Json(preset: CharacterPreset, pretty: Boolean = true): String =
        (if (pretty) prettyGson else compactGson).toJson(buildEnvelope(preset, version = 3))

    private fun buildEnvelope(preset: CharacterPreset, version: Int): JsonObject = JsonObject().apply {
        addProperty("spec", if (version == 3) "chara_card_v3" else "chara_card_v2")
        addProperty("spec_version", if (version == 3) "3.0" else "2.0")
        add("data", buildData(preset, version))
    }

    private fun buildData(preset: CharacterPreset, version: Int): JsonObject = JsonObject().apply {
        addProperty("name", preset.name.orEmpty())
        addProperty("description", preset.description.orEmpty())
        addProperty("personality", preset.personality.orEmpty())
        addProperty("scenario", preset.scenario.orEmpty())
        addProperty("first_mes", preset.firstMessage?.takeIf { it.isNotBlank() } ?: preset.greeting.orEmpty())
        addProperty("mes_example", preset.exampleDialogues.orEmpty())
        addProperty("creator_notes", "")
        addProperty("system_prompt", preset.systemPrompt.orEmpty())
        val postHistory = buildList {
            preset.responseFormat?.takeIf { it.isNotBlank() }?.let(::add)
            preset.rules.orEmpty().filter { it.isNotBlank() }.takeIf { it.isNotEmpty() }
                ?.joinToString("\n")?.let(::add)
        }.joinToString("\n\n")
        addProperty("post_history_instructions", postHistory)
        add("alternate_greetings", compactGson.toJsonTree(preset.alternateGreetings.orEmpty()))
        add("tags", compactGson.toJsonTree(preset.tags.orEmpty()))
        addProperty("creator", "")
        addProperty("character_version", "1.0")
        if (version == 3) {
            add("group_only_greetings", compactGson.toJsonTree(emptyList<String>()))
        }

        val neko = JsonObject()
        preset.basicInfo?.takeIf { it.isNotBlank() }?.let { neko.addProperty("basicInfo", it) }
        preset.responseFormat?.takeIf { it.isNotBlank() }?.let { neko.addProperty("responseFormat", it) }
        if (!preset.rules.isNullOrEmpty()) neko.add("rules", compactGson.toJsonTree(preset.rules))
        if (preset.state != null) neko.add("state", preset.state)
        if (neko.size() > 0) {
            add("extensions", JsonObject().apply { add("nekobot", neko) })
        }
    }

    /**
     * 从解包后的 ST JSON（顶层即 data 字段）还原 CharacterPreset，
     * 若带有本工具写出的 `extensions.nekobot` 则补齐 Nekobot 特有字段。
     */
    fun mergeNekobotExtensions(preset: CharacterPreset, unpackedJson: String): CharacterPreset = runCatching {
        val root = JsonParser.parseString(unpackedJson).asJsonObject
        val neko = root.getAsJsonObject("extensions")?.getAsJsonObject("nekobot") ?: return preset
        preset.copy(
            basicInfo = neko.str("basicInfo") ?: preset.basicInfo,
            responseFormat = neko.str("responseFormat") ?: preset.responseFormat,
            rules = neko.get("rules")?.takeIf { it.isJsonArray }?.asJsonArray
                ?.mapNotNull { el -> el.takeIf { it.isJsonPrimitive }?.asString }
                ?: preset.rules,
            state = neko.getAsJsonObject("state") ?: preset.state
        )
    }.getOrDefault(preset)

    private fun JsonObject.str(key: String): String? =
        get(key)?.takeIf { it.isJsonPrimitive }?.asString
}

/**
 * 酒馆兼容 PNG 角色卡编解码（纯字节处理，无 Android 依赖）。
 *
 * - 写入：`ccv3` tEXt（V3 JSON base64）+ `chara` tEXt（V2 JSON base64），插在 IEND 之前；
 * - 读取：优先 `ccv3`，其次 `chara`，兼容 tEXt 与未压缩 iTXt，并跳过已有同关键字 chunk 避免重复。
 */
object TavernPngCodec {
    private val SIGNATURE = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A
    )
    private val TYPES_TO_REPLACE = setOf("chara", "ccv3")

    fun isPng(bytes: ByteArray): Boolean =
        bytes.size >= 8 && bytes.copyOfRange(0, 8).contentEquals(SIGNATURE)

    fun embedCharacter(pngBytes: ByteArray, v2Json: String, v3Json: String): ByteArray {
        require(isPng(pngBytes)) { "不是有效的 PNG 文件" }
        val chunks = readChunks(pngBytes)
        require(chunks.any { it.type == "IHDR" } && chunks.lastOrNull()?.type == "IEND") {
            "PNG 缺少 IHDR 或 IEND 块"
        }
        val out = ByteArrayOutputStream(pngBytes.size + 4096)
        out.write(SIGNATURE)
        for (chunk in chunks) {
            if (chunk.type == "IEND") {
                // ST 习惯 chara 放 V2、ccv3 放 V3，读取端优先读 ccv3
                out.write(buildTextChunk("chara", v2Json))
                out.write(buildTextChunk("ccv3", v3Json))
            }
            if (!isCharacterTextChunk(chunk)) {
                out.write(pngBytes, chunk.startOffset, chunk.totalLength)
            }
        }
        return out.toByteArray()
    }

    fun extractCharacterJson(pngBytes: ByteArray): String? {
        if (!isPng(pngBytes)) return null
        val chunks = runCatching { readChunks(pngBytes) }.getOrNull() ?: return null
        var foundV3: String? = null
        var foundV2: String? = null
        for (chunk in chunks) {
            when (chunk.type) {
                "tEXt" -> {
                    val nullIdx = chunk.data.indexOf(0.toByte())
                    if (nullIdx > 0) {
                        val keyword = String(chunk.data, 0, nullIdx, Charsets.US_ASCII)
                        val text = String(
                            chunk.data,
                            nullIdx + 1,
                            chunk.data.size - nullIdx - 1,
                            Charsets.ISO_8859_1
                        )
                        if (keyword == "ccv3") foundV3 = text
                        else if (keyword == "chara") foundV2 = text
                    }
                }
                "iTXt" -> parseItxtKeywordText(chunk.data)?.let { (keyword, text) ->
                    if (keyword == "ccv3") foundV3 = text
                    else if (keyword == "chara") foundV2 = text
                }
            }
        }
        val base64 = foundV3 ?: foundV2 ?: return null
        return runCatching {
            val clean = base64.filterNot { it.isWhitespace() }
            String(Base64.getDecoder().decode(clean), Charsets.UTF_8)
        }.getOrNull()
    }

    private fun parseItxtKeywordText(data: ByteArray): Pair<String, String>? {
        val nullIdx = data.indexOf(0.toByte())
        if (nullIdx <= 0 || nullIdx + 2 >= data.size) return null
        val keyword = String(data, 0, nullIdx, Charsets.US_ASCII)
        if (keyword !in TYPES_TO_REPLACE) return null
        // compressionFlag 必须为 0（未压缩）；compressionMethod 紧跟其后
        if (data[nullIdx + 1].toInt() != 0) return null
        var p = nullIdx + 3
        while (p < data.size && data[p].toInt() != 0) p++
        p++ // langTag 结束符
        while (p < data.size && data[p].toInt() != 0) p++
        p++ // translatedKeyword 结束符
        if (p > data.size) return null
        return keyword to String(data, p, data.size - p, Charsets.UTF_8)
    }

    private fun isCharacterTextChunk(chunk: PngChunk): Boolean {
        if (chunk.type != "tEXt" && chunk.type != "iTXt") return false
        val nullIdx = chunk.data.indexOf(0.toByte())
        if (nullIdx <= 0) return false
        val keyword = String(chunk.data, 0, nullIdx, Charsets.US_ASCII)
        return keyword in TYPES_TO_REPLACE
    }

    private class PngChunk(
        val type: String,
        val startOffset: Int,
        val totalLength: Int,
        val data: ByteArray
    )

    private fun readChunks(bytes: ByteArray): List<PngChunk> {
        val result = mutableListOf<PngChunk>()
        var offset = 8
        var sawIend = false
        while (offset + 12 <= bytes.size && !sawIend) {
            val lengthLong = ((bytes[offset].toLong() and 0xFF) shl 24) or
                ((bytes[offset + 1].toLong() and 0xFF) shl 16) or
                ((bytes[offset + 2].toLong() and 0xFF) shl 8) or
                (bytes[offset + 3].toLong() and 0xFF)
            if (lengthLong > Int.MAX_VALUE.toLong()) throw IllegalArgumentException("PNG chunk 长度非法")
            val length = lengthLong.toInt()
            val type = String(bytes, offset + 4, 4, Charsets.US_ASCII)
            val totalLengthLong = 12L + lengthLong
            if (offset.toLong() + totalLengthLong > bytes.size.toLong()) {
                throw IllegalArgumentException("PNG chunk 超出文件范围")
            }
            val dataStart = offset + 8
            val data = bytes.copyOfRange(dataStart, dataStart + length)
            result.add(PngChunk(type, offset, totalLengthLong.toInt(), data))
            offset += totalLengthLong.toInt()
            if (type == "IEND") sawIend = true
        }
        return result
    }

    private fun buildTextChunk(keyword: String, json: String): ByteArray {
        val base64 = Base64.getEncoder().encodeToString(json.toByteArray(Charsets.UTF_8))
        val keyBytes = keyword.toByteArray(Charsets.US_ASCII)
        val textBytes = base64.toByteArray(Charsets.US_ASCII)
        val data = ByteArray(keyBytes.size + 1 + textBytes.size)
        System.arraycopy(keyBytes, 0, data, 0, keyBytes.size)
        data[keyBytes.size] = 0
        System.arraycopy(textBytes, 0, data, keyBytes.size + 1, textBytes.size)
        return buildChunk("tEXt", data)
    }

    private fun buildChunk(type: String, data: ByteArray): ByteArray {
        val typeBytes = type.toByteArray(Charsets.US_ASCII)
        val crc = CRC32().apply {
            update(typeBytes, 0, typeBytes.size)
            update(data, 0, data.size)
        }.value
        val out = ByteArray(12 + data.size)
        writeIntBE(out, 0, data.size)
        System.arraycopy(typeBytes, 0, out, 4, 4)
        System.arraycopy(data, 0, out, 8, data.size)
        writeIntBE(out, 8 + data.size, crc.toInt())
        return out
    }

    private fun writeIntBE(target: ByteArray, offset: Int, value: Int) {
        target[offset] = ((value ushr 24) and 0xFF).toByte()
        target[offset + 1] = ((value ushr 16) and 0xFF).toByte()
        target[offset + 2] = ((value ushr 8) and 0xFF).toByte()
        target[offset + 3] = (value and 0xFF).toByte()
    }
}
