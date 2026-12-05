package app.lianxu.independent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DuplicateModelNameTest {
    @Test fun mirrorIsRejectedBeforeVaultAccess() {
        val result = runCatching {
            duplicateSavedConfig("host-test", { error("unexpected list") },
                { error("unexpected secret read") }, { _, _ -> error("unexpected write") })
        }
        assertTrue(result.exceptionOrNull() is DuplicateInput)
    }

    @Test fun localDuplicateUsesPersistedFieldsAndFreshId() {
        val saved = ModelConfig("local", "已保存", "custom", "https://example.test/v1", "test")
        val draft = saved.copy(name = "未保存", modelId = "draft")
        val writes = mutableMapOf<String, Pair<ModelConfig, String>>()
        val copy = duplicateSavedConfig(draft.id, { listOf(saved) }, { id ->
            assertEquals(saved.id, id)
            "fixture"
        }, { config, key -> writes[config.id] = config to key })
        assertTrue(copy.id != saved.id)
        assertEquals(saved.copy(id = copy.id, name = "已保存 · 副本"), copy)
        assertEquals(mapOf(copy.id to (copy to "fixture")), writes)
    }

    @Test fun firstCopyKeepsTheOriginalName() {
        assertEquals("聊天 · 副本", duplicateModelName("聊天", listOf("聊天")))
    }

    @Test fun copiesUseTheFirstAvailableNumber() {
        val names = mutableListOf("聊天", "聊天 · 副本")
        assertEquals("聊天 · 副本 2", duplicateModelName("聊天", names))
        names.add("聊天 · 副本 2")
        assertEquals("聊天 · 副本 3", duplicateModelName("聊天", names))
    }

    @Test fun copyingACopyUsesTheSameRoot() {
        val names = listOf("聊天 · 副本", "聊天 · 副本 2")
        for (source in names) assertEquals("聊天 · 副本 3", duplicateModelName(source, names))
    }

    @Test fun longNamesKeepTheEntireDistinctSuffix() {
        for (root in listOf("叙".repeat(60), "a".repeat(60), "🌟".repeat(30))) {
            val names = mutableListOf(root)
            for (i in 1..12) {
                val copy = duplicateModelName(root, names)
                val suffix = if (i == 1) " · 副本" else " · 副本 $i"
                assertTrue(copy.length <= 60 && copy.endsWith(suffix) && copy !in names)
                assertTrue(root.startsWith(copy.removeSuffix(suffix)))
                names.add(copy)
            }
        }
    }
}
