package com.nekobot.app.data.local

import com.nekobot.app.data.local.db.LocalCharacterMemoryEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VariantStateBundleTest {
    private fun memory(
        id: String,
        content: String,
        conversationId: String = "session-demo",
        tagsEdited: Boolean = false,
        version: Int = 1
    ) = LocalCharacterMemoryEntity(
        id = id,
        characterId = "char-demo",
        targetId = "local-user",
        type = "long",
        category = "important_event",
        title = "标题-$id",
        summary = "摘要",
        content = content,
        importance = 6,
        emotionImpact = "{\"valence\":0.2}",
        sourceTurnId = null,
        createdAt = "2026-01-01 10:00:00",
        expiresAt = null,
        memoryPath = "characters/char-demo/events/$conversationId.md",
        version = version,
        updatedAt = "2026-01-01 10:00:00",
        conversationId = conversationId,
        tagsJson = "[\"demo\"]",
        tagsEdited = tagsEdited,
        sourceSessionId = conversationId,
        sourceStartMessageId = "u-1",
        sourceEndMessageId = "a-1"
    )

    @Test
    fun bundleJsonRoundTripPreservesStateAndMemoryFields() {
        val before = memory("m1", "旧正文", tagsEdited = true, version = 3)
        val after = memory("m1", "新正文", tagsEdited = true, version = 4)
        val created = memory("m2", "新建记忆")
        val bundle = VariantStateBundle(
            preCharacterStateJson = "{\"mood\":\"平静\"}",
            preRelationshipStateJson = "{\"affection\":50}",
            postCharacterStateJson = "{\"mood\":\"开心\"}",
            postRelationshipStateJson = "{\"affection\":62}",
            plotNodeId = "node-1",
            modelUsageJson = "{\"model\":\"demo-model\"}",
            memoryChanges = listOf(
                VariantMemoryChange("m1", before, after),
                VariantMemoryChange("m2", null, created)
            )
        )

        val restored = VariantStateBundle.fromJsonOrNull(bundle.toJson())
        assertNotNull(restored)
        assertEquals(bundle, restored)
        assertNull(VariantStateBundle.fromJsonOrNull(null))
        assertNull(VariantStateBundle.fromJsonOrNull("not-json"))
    }

    @Test
    fun diffMemoriesOnlyIncludesCreatedModifiedAndDeletedRows() {
        val unchanged = memory("same", "不变")
        val modifiedOld = memory("mod", "修改前")
        val modifiedNew = modifiedOld.copy(content = "修改后", version = 2)
        val deleted = memory("del", "被删")
        val inserted = memory("new", "新增")

        val diff = VariantStateBundle.diffMemories(
            pre = listOf(unchanged, modifiedOld, deleted).associateBy { it.id },
            post = listOf(unchanged, modifiedNew, inserted).associateBy { it.id }
        )
        assertEquals(listOf("del", "mod", "new"), diff.map { it.id })
        assertEquals("被删", diff[0].before?.content)
        assertNull(diff[0].after)
        assertEquals("修改前", diff[1].before?.content)
        assertEquals("修改后", diff[1].after?.content)
        assertNull(diff[2].before)
        assertEquals("新增", diff[2].after?.content)
    }

    @Test
    fun resolveMemorySwitchRestoresSelectedCandidateMemoryAndDropsOtherCandidateInserts() {
        // 候选 0 新建 m_new 并把 m_mod 从 v0 改为 v0-after；候选 1 把 m_mod 改为 v1-after 且没碰 m_new。
        val baseline = memory("m_mod", "基线内容")
        val v0After = baseline.copy(content = "候选0内容", version = 2)
        val v1After = baseline.copy(content = "候选1内容", version = 2)
        val v0Created = memory("m_new", "仅候选0产生")
        val changes0 = listOf(
            VariantMemoryChange("m_mod", baseline, v0After),
            VariantMemoryChange("m_new", null, v0Created)
        )
        val changes1 = listOf(VariantMemoryChange("m_mod", baseline, v1After))

        // 切到候选 0：恢复 v0 内容 + m_new 存在
        val forZero = VariantStateBundle.resolveMemorySwitch(listOf(0 to changes0, 1 to changes1), 0)
        assertEquals(setOf(v0After, v0Created).map { it.id }.toSet(), forZero.first.map { it.id }.toSet())
        assertTrue(forZero.second.isEmpty())

        // 切到候选 1：m_mod 变为候选1内容，m_new 不在候选1中且基线无此行 -> 删除
        val forOne = VariantStateBundle.resolveMemorySwitch(listOf(0 to changes0, 1 to changes1), 1)
        assertEquals(listOf(v1After), forOne.first)
        assertEquals(listOf("m_new"), forOne.second)

        // 若候选 2 完全没碰这两条记忆：m_mod 回退最早基线，m_new 删除
        val forTwo = VariantStateBundle.resolveMemorySwitch(listOf(0 to changes0, 1 to changes1, 2 to emptyList()), 2)
        assertEquals(listOf(baseline), forTwo.first)
        assertEquals(listOf("m_new"), forTwo.second)
    }

    @Test
    fun resolveMemorySwitchRestoresRowDeletedByOneCandidateWhenAnotherKeptIt() {
        val original = memory("keep_me", "保留原文")
        val delByZero = listOf(VariantMemoryChange("keep_me", original, null))
        val (upsertsForOne, deletesForOne) = VariantStateBundle.resolveMemorySwitch(
            listOf(0 to delByZero, 1 to emptyList()), 1
        )
        assertEquals(listOf(original), upsertsForOne)
        assertTrue(deletesForOne.isEmpty())

        val (upsertsForZero, deletesForZero) = VariantStateBundle.resolveMemorySwitch(
            listOf(0 to delByZero, 1 to emptyList()), 0
        )
        assertTrue(upsertsForZero.isEmpty())
        assertEquals(listOf("keep_me"), deletesForZero)
    }

    @Test
    fun remapMemoryIdsRewritesCopiedIdsAndLeavesSharedIdsUntouched() {
        val sessionRow = memory("local-row", "会话记忆", conversationId = "old-session")
        val sharedRow = memory("global-row", "全局共享人设").copy(category = "user_persona")
        val bundle = VariantStateBundle(
            memoryChanges = listOf(
                VariantMemoryChange("local-row", null, sessionRow),
                VariantMemoryChange("global-row", sharedRow, sharedRow)
            )
        )
        val remapped = VariantStateBundle.remapMemoryIds(
            bundle,
            mapOf("local-row" to "fork-row")
        ) { e ->
            e.copy(conversationId = "new-session", sourceSessionId = "new-session")
        }
        assertEquals("fork-row", remapped.memoryChanges[0].id)
        assertEquals("fork-row", remapped.memoryChanges[0].after?.id)
        assertEquals("new-session", remapped.memoryChanges[0].after?.conversationId)
        assertEquals("global-row", remapped.memoryChanges[1].id)
        assertEquals("global-row", remapped.memoryChanges[1].after?.id)
    }
}
