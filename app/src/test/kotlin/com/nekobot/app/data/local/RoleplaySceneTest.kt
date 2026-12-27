package com.nekobot.app.data.local

import com.nekobot.app.data.local.ai.CharacterState
import com.nekobot.app.data.local.ai.SceneTurn
import com.nekobot.app.data.model.RoleplayScene
import org.junit.Assert.*
import org.junit.Test

class RoleplaySceneTest {
    private val start = RoleplayScene(
        values = mapOf("location" to "甲区", "weather" to "晴", "道具" to "纸片"),
        custom = listOf("道具"), locked = setOf("location"), hidden = setOf("道具")
    )

    @Test fun updatesOnlyUseKnownUnlockedFields() {
        val next = start.advance(mapOf(
            "location" to "乙区", "weather" to "雨", "people" to listOf("甲"),
            "道具" to "-", "time" to "  第二天\n清晨 ", "life_sim_last_run" to "bad"
        ), "平静")
        assertEquals(mapOf("location" to "甲区", "weather" to "雨", "time" to "第二天 清晨", "mood" to "平静"), next.values)
        assertEquals(next, next.advance(mapOf("weather" to "  "), "平静"))
        assertEquals(64, start.advance(mapOf("outfit" to "a".repeat(90)), "").values["outfit"]?.length)
    }

    @Test fun variantsAndSettingsSurviveRoundTrip() {
        val stored = SceneCodec.encode(start, null, true)
        val settings = SceneCodec.settings(stored)
        assertEquals(start, settings)
        val frames = SceneCodec.put(SceneCodec.put(null, 0, start), 1, start.advance(mapOf("weather" to "雨"), "专注"))
        assertEquals(start, SceneCodec.frame(frames, 0, settings))
        assertEquals("雨", SceneCodec.frame(frames, 1, settings).values["weather"])
        assertEquals(start, SceneCodec.frame("broken", 1, settings))
        assertEquals(RoleplayScene(), SceneCodec.settings(null))
        val fixed = start.copy(values = start.values + ("location" to "乙区"))
        val updated = SceneCodec.settings(SceneCodec.encode(fixed, stored, false))
        assertEquals("乙区", SceneCodec.frame(frames, 1, updated).values["location"])
    }

    @Test fun newVariantCanInheritCurrentSceneFrameWithoutOverwritingExistingFrames() {
        val settings = SceneCodec.settings(SceneCodec.encode(start, null, true))
        val frames = SceneCodec.put(
            SceneCodec.put(null, 0, start),
            1,
            start.advance(mapOf("weather" to "雨"), "专注")
        )

        val inherited = SceneCodec.inheritFrame(frames, 1, 2)
        assertNotNull(inherited)
        assertEquals("雨", SceneCodec.frame(inherited!!, 2, settings).values["weather"])
        assertEquals(frames, SceneCodec.inheritFrame(frames, 1, 0))
        // 旧版本定向重抽可能留下当前候选缺帧的数据：读取与再次重抽都回退到最近快照。
        assertEquals("雨", SceneCodec.frame(frames, 2, settings).values["weather"])
        val recovered = SceneCodec.inheritFrame(frames, 9, 2)
        assertNotNull(recovered)
        assertEquals("雨", SceneCodec.frame(recovered!!, 2, settings).values["weather"])
        assertNull(SceneCodec.inheritFrame(null, 1, 2))
        assertEquals("broken", SceneCodec.inheritFrame("broken", 1, 2))
    }

    @Test fun runtimeProjectionPreservesPrivateStateAndHiddenFacts() {
        val state = CharacterState(scene = mapOf("current_location" to "乙区", "energy_factor" to 1))
        val projected = SceneTurn(start).project(state)
        assertEquals("甲区", projected.scene["location"])
        assertEquals("纸片", projected.scene["道具"])
        assertEquals(1, projected.scene["energy_factor"])
        assertFalse("current_location" in projected.scene)
        assertEquals("乙区", state.scene["current_location"])
        assertFalse("location" in state.scene)
    }
}
