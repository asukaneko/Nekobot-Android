package com.nekobot.app.data.model

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GreetingProfileCodecTest {

    @Test
    fun `options 返回主开场白与备用开场白并对齐索引`() {
        val state = JsonObject().apply {
            add("greetingMeta", JsonObject().apply {
                addProperty("version", 1)
                add("items", JsonArray().apply {
                    add(JsonObject().apply { addProperty("title", "  示例标题甲  ") })
                    add(JsonObject().apply { addProperty("title", "示例标题乙") })
                })
            })
        }
        val result = GreetingProfileCodec.options("示例开场甲", listOf("示例开场乙", "示例开场丙"), state)
        assertEquals(3, result.size)
        assertEquals(listOf(0, 1, 2), result.map { it.index })
        assertEquals(listOf("示例开场甲", "示例开场乙", "示例开场丙"), result.map { it.text })
        assertEquals("示例标题甲", result[0].profile.title)
        assertEquals("示例标题乙", result[1].profile.title)
        assertEquals(GreetingProfile(), result[2].profile)
    }

    @Test
    fun `options 清理关系键并截断 0 到 100 且场景仅保留非空字符串`() {
        val state = JsonObject().apply {
            add("greetingMeta", JsonObject().apply {
                add("items", JsonArray().apply {
                    add(JsonObject().apply {
                        addProperty("title", 12345)
                        add("scene", JsonObject().apply {
                            addProperty("location", "示例咖啡馆")
                            addProperty("time", "   ")
                            addProperty("count", 5)
                            addProperty("weather", "晴")
                        })
                        add("relationship", JsonObject().apply {
                            addProperty("affection", 150)
                            addProperty("trust", -20)
                            addProperty("familiarity", "80")
                            addProperty("mood", 99)
                            addProperty("security", "not-a-number")
                        })
                    })
                })
            })
        }
        val profile = GreetingProfileCodec.options("demo greeting", null, state).single().profile
        assertEquals("", profile.title)
        assertEquals(mapOf("location" to "示例咖啡馆", "weather" to "晴"), profile.scene)
        assertEquals(mapOf("affection" to 100, "trust" to 0, "familiarity" to 80), profile.relationship)
    }

    @Test
    fun `mergeIntoState 保留原有键并可往返解析`() {
        val state = JsonObject().apply {
            addProperty("affection", 60)
            addProperty("mood", "示例心情")
        }
        val profiles = listOf(
            GreetingProfile(title = "主标题", scene = mapOf("location" to "示例广场"), relationship = mapOf("trust" to 70, "invalid" to 10)),
            GreetingProfile(),
            GreetingProfile(relationship = mapOf("security" to 120))
        )
        val merged = GreetingProfileCodec.mergeIntoState(state, profiles)
        assertEquals(60, merged.get("affection").asInt)
        assertEquals("示例心情", merged.get("mood").asString)
        assertFalse(state.has(GreetingProfileCodec.STATE_KEY))

        val meta = merged.getAsJsonObject(GreetingProfileCodec.STATE_KEY)
        assertEquals(1, meta.get("version").asInt)
        assertEquals(3, meta.getAsJsonArray("items").size())
        assertEquals(0, meta.getAsJsonArray("items")[1].asJsonObject.size())
        assertFalse(meta.getAsJsonArray("items")[0].asJsonObject.getAsJsonObject("relationship").has("invalid"))

        val options = GreetingProfileCodec.options("主开场", listOf("备选一", "备选二"), merged)
        assertEquals(profiles[0].copy(relationship = mapOf("trust" to 70)), options[0].profile)
        assertEquals(GreetingProfile(), options[1].profile)
        assertEquals(mapOf("security" to 100), options[2].profile.relationship)
    }

    @Test
    fun `全部默认配置时 mergeIntoState 移除 greetingMeta`() {
        val state = JsonObject().apply {
            addProperty("affection", 50)
            add("greetingMeta", JsonObject().apply { addProperty("version", 1) })
        }
        val merged = GreetingProfileCodec.mergeIntoState(state, listOf(GreetingProfile(), GreetingProfile()))
        assertFalse(merged.has(GreetingProfileCodec.STATE_KEY))
        assertEquals(50, merged.get("affection").asInt)
        assertTrue(state.has(GreetingProfileCodec.STATE_KEY))
    }

    @Test
    fun `findOptionByText 优先精确匹配并回退去空白匹配且跳过空文本`() {
        val options = listOf(
            GreetingOption(0, "  示例开场甲  ", GreetingProfile()),
            GreetingOption(1, "", GreetingProfile()),
            GreetingOption(2, "示例开场甲", GreetingProfile())
        )
        assertEquals(2, GreetingProfileCodec.findOptionByText(options, "示例开场甲")?.index)
        assertEquals(0, GreetingProfileCodec.findOptionByText(options, "  示例开场甲  ")?.index)
        val fallbackOptions = listOf(GreetingOption(0, "  示例开场乙  ", GreetingProfile()))
        assertEquals(0, GreetingProfileCodec.findOptionByText(fallbackOptions, "示例开场乙")?.index)
        assertNull(GreetingProfileCodec.findOptionByText(options, "   "))
        assertNull(GreetingProfileCodec.findOptionByText(options, "不存在的开场"))
        assertNotNull(GreetingProfileCodec.RELATIONSHIP_KEYS.contains("jealousy"))
    }
}
