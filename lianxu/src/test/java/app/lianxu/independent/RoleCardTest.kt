package app.lianxu.independent

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** 角色名片：编解码、规范化、备份校验、总结协议，以及名片绝不进入提示词的隔离断言。 */
class RoleCardTest {
    private fun source() = RoleCardSource("阿梨", "温柔的园艺师，在小镇生活。", "说话简洁", "恋人", "喜欢雨天")
    private fun config() = ModelConfig("model", "资料", "custom", "https://example.invalid/v1", "fixture")

    @Test fun emptyAndNormalizedLimits() {
        assertTrue(RoleCard().isEmpty)
        assertTrue(RoleCard("", listOf("", "  "), "").normalized().isEmpty)
        val card = RoleCard(
            "  20岁\n专属恋人  ",
            listOf(" 温柔 ", "温柔", "  ", "短句\n换行", "a".repeat(20), "一", "二", "三"),
            "  两句简介。第二句。  ",
        ).normalized()
        assertEquals("20岁 专属恋人", card.identity)
        assertEquals(listOf("温柔", "短句 换行", "a".repeat(12), "一", "二"), card.tags)
        assertEquals("两句简介。第二句。", card.summary)
        assertEquals(60, RoleCard("x".repeat(80)).normalized().identity.length)
        assertEquals(500, RoleCard(summary = "y".repeat(600)).normalized().summary.length)
    }

    @Test fun storeRoundTripAndCorruptFallback() {
        val card = RoleCard("20岁 · 专属恋人", listOf("温柔", "爱笑"), "两句简介。")
        val decoded = RoleCardStore.decode(RoleCardStore.encode(card))
        assertEquals(card, decoded)
        val empty = JSONObject(RoleCardStore.encode(RoleCard()))
        assertEquals(setOf("identity", "tags", "summary"), empty.keys().asSequence().toSet())
        assertEquals(RoleCard(), RoleCardStore.decode(""))
        assertEquals(RoleCard(), RoleCardStore.decode("不是 JSON"))
        assertEquals(RoleCard(), RoleCardStore.decode("{\"identity\":1}"))
        assertEquals(RoleCardStore.key("abc"), "role-card:abc")
    }

    @Test fun legacyBioAdoptionKeepsOriginalDefinition() {
        val old = RolePrompts(expression = "简洁", characterDefinition = "原本人设")
        assertEquals(old, RoleCardStore.adoptLegacyBio("旧 bio", old))
        val adopted = RoleCardStore.adoptLegacyBio("旧 bio", RolePrompts(expression = "简洁"))
        assertEquals("旧 bio", adopted.characterDefinition)
        assertEquals("简洁", adopted.expression)
        assertEquals(RolePrompts(), RoleCardStore.adoptLegacyBio("", RolePrompts()))
    }

    @Test fun legacyBioAndPromptAdoptInDisplayOrderWithMacrosAndOverflowGuard() {
        val bio = "旧简介：{{char}} 住在旧城区。"
        val prompt = "自写要求：永远先叫{{user}}的名字。"
        val adopted = RoleCardStore.adoptLegacyBio(bio, RolePrompts(expression = "简洁"), prompt)
        assertEquals("$bio\n[角色自写要求]\n$prompt", adopted.characterDefinition)
        assertEquals("简洁", adopted.expression)
        assertEquals("", RoleCardStore.adoptLegacyBio("甲".repeat(5000), RolePrompts(), "乙".repeat(4000)).characterDefinition)
    }

    @Test fun backupValidationAcceptsAndRejects() {
        RoleCardStore.validateBackup(RoleCardStore.encode(RoleCard("身份", listOf("标签"), "简介")))
        listOf(
            "不是 JSON",
            "{\"identity\":\"x\"}",
            "{\"identity\":\"x\",\"tags\":[],\"summary\":\"\",\"extra\":1}",
            "{\"identity\":1,\"tags\":[],\"summary\":\"\"}",
            "{\"identity\":\"x\",\"tags\":[1],\"summary\":\"\"}",
            "{\"identity\":\"x\",\"tags\":[],\"summary\":1}",
            "{\"identity\":\"${"x".repeat(61)}\",\"tags\":[],\"summary\":\"\"}",
            "{\"identity\":\"x\",\"tags\":[\"${"y".repeat(13)}\"],\"summary\":\"\"}",
            "{\"identity\":\"x\",\"tags\":[\"a\",\"b\",\"c\",\"d\",\"e\",\"f\"],\"summary\":\"\"}",
            "{\"identity\":\"x\",\"tags\":[],\"summary\":\"${"z".repeat(501)}\"}",
        ).forEach { raw ->
            try {
                RoleCardStore.validateBackup(raw)
                fail("应拒收：$raw")
            } catch (_: IllegalArgumentException) {
            }
        }
    }

    @Test fun requestOnlyCarriesRoleFields() {
        val request = RoleCardProtocol.request(source(), config())
        val body = request.messages.joinToString("\n") { it.content }
        assertTrue(request.jsonObject)
        assertEquals(8192, request.outputLimit)
        assertEquals(120_000, request.timeoutMillis)
        listOf("阿梨", "温柔的园艺师", "说话简洁", "恋人", "喜欢雨天").forEach { assertTrue(body.contains(it)) }
        listOf("聊天记录", "记忆", "密钥", "名片专属").forEach { assertFalse(body.contains(it)) }
        assertTrue(RoleCardProtocol.request(source(), config().copy(outputTokens = 512)).outputLimit == 512)
    }

    @Test fun parseAcceptsPlainAndFencedJson() {
        val plain = "{\"identity\":\"20岁 · 恋人\",\"tags\":[\"温柔\",\"爱笑\"],\"summary\":\"两句简介。第二句。\"}"
        val card = RoleCardProtocol.parse(plain)
        assertEquals("20岁 · 恋人", card.identity)
        assertEquals(listOf("温柔", "爱笑"), card.tags)
        assertEquals("两句简介。第二句。", card.summary)
        val fenced = RoleCardProtocol.parse("```json\n$plain\n```")
        assertEquals(card, fenced)
        val bare = RoleCardProtocol.parse("```\n$plain\n```")
        assertEquals(card, bare)
    }

    @Test fun missingOrNullIdentityAndTagsStillParse() {
        val noIdentity = RoleCardProtocol.parse("{\"tags\":[\"温柔\"],\"summary\":\"两句简介。第二句。\"}")
        assertEquals("", noIdentity.identity)
        assertEquals(listOf("温柔"), noIdentity.tags)
        val nullIdentity = RoleCardProtocol.parse("{\"identity\":null,\"tags\":[\"温柔\"],\"summary\":\"两句简介。第二句。\"}")
        assertEquals("", nullIdentity.identity)
        val noTags = RoleCardProtocol.parse("{\"identity\":\"20岁\",\"summary\":\"两句简介。第二句。\"}")
        assertEquals("20岁", noTags.identity)
        assertTrue(noTags.tags.isEmpty())
        val nullTags = RoleCardProtocol.parse("{\"identity\":\"20岁\",\"tags\":null,\"summary\":\"两句简介。第二句。\"}")
        assertTrue(nullTags.tags.isEmpty())
        // 未知键仍然拒收，summary 缺失或空仍然拒收。
        listOf(
            "{\"identity\":\"x\",\"tags\":[],\"summary\":\"简介\",\"extra\":1}",
            "{\"identity\":\"x\",\"tags\":[]}",
            "{\"tags\":[],\"summary\":\"   \"}",
            "{\"summary\":null}",
        ).forEach { raw ->
            try {
                RoleCardProtocol.parse(raw)
                fail("应拒收：$raw")
            } catch (_: IllegalArgumentException) {
            }
        }
    }

    @Test fun parseRejectsEmptySummaryAndWrongTypes() {
        listOf(
            "{\"identity\":\"x\",\"tags\":[],\"summary\":\"   \"}",
            "{\"identity\":\"x\",\"tags\":[]}",
            "[1,2]",
            "{\"identity\":1,\"tags\":[],\"summary\":\"简介\"}",
            "{\"identity\":\"x\",\"tags\":[1],\"summary\":\"简介\"}",
            "{\"identity\":\"x\",\"tags\":[],\"summary\":1}",
            "{\"identity\":\"x\",\"tags\":[],\"summary\":\"含控制符\"}",
        ).forEach { raw ->
            try {
                RoleCardProtocol.parse(raw)
                fail("应拒收：$raw")
            } catch (_: IllegalArgumentException) {
            }
        }
    }

    @Test fun roleCardNeverLeaksIntoPrompt() {
        val persona = UserPersona("我", "你", "测试介绍")
        val friend = Friend("r1", "阿梨", "旧版 bio", "")
        val prompts = RolePrompts(
            characterDefinition = "原本人设：温柔的园艺师。",
            expression = "说话简洁。", initialRelationship = "恋人", extra = "喜欢雨天。",
        )
        val before = CompanionPrompt.profile(friend, prompts, persona)
        // 模拟名片落库后的状态：bio 换成简介、characterDefinition 已就位。
        val card = RoleCard("名片专属身份", listOf("名片专属标签"), "名片专属简介")
        val afterFriend = friend.copy(bio = card.summary)
        val after = CompanionPrompt.profile(afterFriend, RoleCardStore.adoptLegacyBio(friend.bio, prompts), persona)
        assertEquals(before, after)
        listOf("名片专属身份", "名片专属标签", "名片专属简介").forEach {
            assertFalse(before.contains(it)); assertFalse(after.contains(it))
        }
        // 老角色迁移同样不改变发给 AI 的原文。
        val legacy = CompanionPrompt.profile(friend, RolePrompts(), persona)
        val migrated = CompanionPrompt.profile(afterFriend, RoleCardStore.adoptLegacyBio(friend.bio, RolePrompts()), persona)
        assertEquals("旧版 bio", RoleCardStore.adoptLegacyBio(friend.bio, RolePrompts()).characterDefinition)
        assertTrue(migrated.contains("旧版 bio"))
        assertFalse(migrated.contains("名片专属"))
        assertTrue(legacy.contains("旧版 bio"))
    }
}
