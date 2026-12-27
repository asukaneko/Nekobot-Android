package com.nekobot.app.data.local.card

import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.nekobot.app.data.model.CharacterPreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.zip.CRC32

class TavernCardCodecTest {
    private val gson = Gson()

    private fun samplePreset() = CharacterPreset(
        id = "preset-1",
        name = "DemoCharacter",
        description = "A synthetic card description with {{char}} and {{user}}.",
        avatar = "https://example.com/avatar.png",
        portrait = "https://example.com/portrait.png",
        tags = listOf("fantasy", "demo"),
        basicInfo = "身高 170cm",
        personality = "冷静、克制",
        scenario = "雨夜的车站",
        firstMessage = "你好，{{user}}。",
        alternateGreetings = listOf("备用开场 1", "备用开场 2"),
        exampleDialogues = "<START>\n{{user}}: 嗨\n{{char}}: 嗯",
        responseFormat = "台词与动作分段",
        rules = listOf("不要替玩家说话", "保持简洁"),
        state = JsonParser.parseString("""{"affection":66,"mood":"平静"}""").asJsonObject,
        systemPrompt = "请扮演 DemoCharacter",
        greeting = "旧问候"
    )

    @Test
    fun v2AndV3JsonHaveOfficialSpecEnvelopeAndFields() {
        val preset = samplePreset()
        val v2 = JsonParser.parseString(TavernCardMapper.toV2Json(preset)).asJsonObject
        assertEquals("chara_card_v2", v2.get("spec").asString)
        assertEquals("2.0", v2.get("spec_version").asString)
        val d2 = v2.getAsJsonObject("data")
        assertEquals("DemoCharacter", d2.get("name").asString)
        assertEquals("你好，{{user}}。", d2.get("first_mes").asString)
        assertEquals(preset.exampleDialogues, d2.get("mes_example").asString)
        assertEquals("冷静、克制", d2.get("personality").asString)
        assertEquals("请扮演 DemoCharacter", d2.get("system_prompt").asString)
        assertEquals(2, d2.getAsJsonArray("alternate_greetings").size())
        assertEquals(2, d2.getAsJsonArray("tags").size())
        assertTrue(d2.get("post_history_instructions").asString.contains("不要替玩家说话"))
        val neko2 = d2.getAsJsonObject("extensions").getAsJsonObject("nekobot")
        assertEquals("身高 170cm", neko2.get("basicInfo").asString)

        val v3 = JsonParser.parseString(TavernCardMapper.toV3Json(preset)).asJsonObject
        assertEquals("chara_card_v3", v3.get("spec").asString)
        assertEquals("3.0", v3.get("spec_version").asString)
        assertTrue(v3.getAsJsonObject("data").has("first_mes"))

        // 外部酒馆软件或本 App 再导入时：解包 data 后 CharacterPreset 核心字段可读
        val flat = unwrapData(v2.toString())
        val parsed = gson.fromJson(flat, CharacterPreset::class.java)
        assertEquals("DemoCharacter", parsed.name)
        assertEquals("你好，{{user}}。", parsed.firstMessage)
        assertEquals(preset.exampleDialogues, parsed.exampleDialogues)
        val restored = TavernCardMapper.mergeNekobotExtensions(parsed, flat)
        assertEquals("身高 170cm", restored.basicInfo)
        assertEquals("台词与动作分段", restored.responseFormat)
        assertEquals(preset.rules, restored.rules)
        assertEquals(66, restored.state!!.get("affection").asInt)
    }

    @Test
    fun firstMesFallsBackToLegacyGreetingWhenFirstMessageBlank() {
        val p = samplePreset().copy(firstMessage = "", greeting = "来自 greeting 的开场")
        val v2 = JsonParser.parseString(TavernCardMapper.toV2Json(p)).asJsonObject
        assertEquals("来自 greeting 的开场", v2.getAsJsonObject("data").get("first_mes").asString)
    }

    @Test
    fun pngEmbedReplacesOldChunksWritesValidCrcAndRoundTrips() {
        val original = buildMinimalPngWithLegacyChara()
        val preset = samplePreset()
        val v2 = TavernCardMapper.toV2Json(preset, pretty = false)
        val v3 = TavernCardMapper.toV3Json(preset, pretty = false)

        val embedded = TavernPngCodec.embedCharacter(original, v2, v3)
        assertTrue(TavernPngCodec.isPng(embedded))
        assertValidPngChunks(embedded)

        val charaTexts = textChunks(embedded, "chara")
        val ccv3Texts = textChunks(embedded, "ccv3")
        assertEquals("应替换旧的 chara 而不是重复追加", 1, charaTexts.size)
        assertEquals(1, ccv3Texts.size)

        // extractCharacterJson 优先 ccv3
        val extractedV3 = TavernPngCodec.extractCharacterJson(embedded)
        assertNotNull(extractedV3)
        val rootV3 = JsonParser.parseString(extractedV3!!).asJsonObject
        assertEquals("chara_card_v3", rootV3.get("spec").asString)
        assertEquals("DemoCharacter", rootV3.getAsJsonObject("data").get("name").asString)

        // chara chunk 自身也是合法 V2 JSON base64
        val rawV2 = String(Base64.getDecoder().decode(charaTexts.first()), Charsets.UTF_8)
        assertEquals("chara_card_v2", JsonParser.parseString(rawV2).asJsonObject.get("spec").asString)

        assertNull(TavernPngCodec.extractCharacterJson(byteArrayOf(1, 2, 3)))
        assertFalse(TavernPngCodec.isPng(byteArrayOf(0x89.toByte(), 0x50)))
    }

    @Test
    fun filenameSanitizesIllegalCharactersAndUsesExpectedSuffix() {
        val f = CharacterExportFormat.TAVERN_V2_JSON
        assertEquals("Demo_Card_v2.json", f.suggestedFileName(" Demo/Card "))
        assertEquals("character_v3.json", CharacterExportFormat.TAVERN_V3_JSON.suggestedFileName("  "))
        assertEquals("name.png", CharacterExportFormat.TAVERN_PNG.suggestedFileName("name"))
        assertEquals("name_nekobot.json", CharacterExportFormat.NEKOBOT_JSON.suggestedFileName("name"))
    }

    private fun unwrapData(json: String): String {
        val root = JsonParser.parseString(json).asJsonObject
        return root.getAsJsonObject("data").toString()
    }

    private fun textChunks(png: ByteArray, keyword: String): List<String> {
        val out = mutableListOf<String>()
        var offset = 8
        while (offset + 12 <= png.size) {
            val len = readIntBE(png, offset)
            val type = String(png, offset + 4, 4, Charsets.US_ASCII)
            if (type == "IEND") break
            if (type == "tEXt") {
                val start = offset + 8
                val nul = (0 until len).firstOrNull { png[start + it].toInt() == 0 } ?: -1
                if (nul >= 0) {
                    val k = String(png, start, nul, Charsets.US_ASCII)
                    if (k == keyword) {
                        out.add(String(png, start + nul + 1, len - nul - 1, Charsets.US_ASCII))
                    }
                }
            }
            offset += 12 + len
        }
        return out
    }

    private fun assertValidPngChunks(png: ByteArray) {
        var offset = 8
        var sawIend = false
        while (offset < png.size) {
            val len = readIntBE(png, offset)
            val type = String(png, offset + 4, 4, Charsets.US_ASCII)
            val crcExpected = readIntBE(png, offset + 8 + len).toLong() and 0xFFFFFFFFL
            val crc = CRC32().apply {
                update(png, offset + 4, 4 + len)
            }.value and 0xFFFFFFFFL
            assertEquals("CRC mismatch in $type", crcExpected, crc)
            offset += 12 + len
            if (type == "IEND") {
                sawIend = true
                assertEquals("IEND must be the last chunk", png.size, offset)
            }
        }
        assertTrue(sawIend)
    }

    private fun buildMinimalPngWithLegacyChara(): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))
        val ihdr = ByteArray(13).apply {
            // 1x1 8-bit RGB
            this[0] = 0; this[1] = 0; this[2] = 0; this[3] = 1
            this[4] = 0; this[5] = 0; this[6] = 0; this[7] = 1
            this[8] = 8; this[9] = 2
        }
        out.write(makeChunk("IHDR", ihdr))
        out.write(makeChunk("IDAT", byteArrayOf(1, 2, 3, 4)))
        val oldJson = Base64.getEncoder().encodeToString("{\"name\":\"Old\"}".toByteArray(Charsets.UTF_8))
        val oldData = "chara".toByteArray(Charsets.US_ASCII) + byteArrayOf(0) + oldJson.toByteArray(Charsets.US_ASCII)
        out.write(makeChunk("tEXt", oldData))
        out.write(makeChunk("IEND", ByteArray(0)))
        return out.toByteArray()
    }

    private fun makeChunk(type: String, data: ByteArray): ByteArray {
        val typeBytes = type.toByteArray(Charsets.US_ASCII)
        val out = ByteArray(12 + data.size)
        writeIntBE(out, 0, data.size)
        System.arraycopy(typeBytes, 0, out, 4, 4)
        System.arraycopy(data, 0, out, 8, data.size)
        val crc = CRC32().apply { update(out, 4, 4 + data.size) }.value.toInt()
        writeIntBE(out, 8 + data.size, crc)
        return out
    }

    private fun readIntBE(bytes: ByteArray, offset: Int): Int =
        ((bytes[offset].toInt() and 0xFF) shl 24) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 8) or
            (bytes[offset + 3].toInt() and 0xFF)

    private fun writeIntBE(target: ByteArray, offset: Int, value: Int) {
        target[offset] = ((value ushr 24) and 0xFF).toByte()
        target[offset + 1] = ((value ushr 16) and 0xFF).toByte()
        target[offset + 2] = ((value ushr 8) and 0xFF).toByte()
        target[offset + 3] = (value and 0xFF).toByte()
    }
}
