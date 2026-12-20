package app.lianxu.independent

import android.graphics.Bitmap
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * 角色名片：只给用户自己看。存储与老角色保护、备份闭环走隔离库实测；
 * Compose 交互走真实资料页与编辑页，截图留档。
 */
class RoleCardAndroidTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val fakeCard = "{\"identity\":\"合成身份 · 20岁\",\"tags\":[\"温柔\",\"爱笑\",\"耐心\"],\"summary\":\"合成简介第一句。合成简介第二句。\"}"
    @get:Rule(order = 0) val fixture = MockChatFixture(clientFactory = {
        object : TextChatClient {
            override suspend fun complete(config: ModelConfig, key: String, request: TextChatRequest): TextChatResult {
                assertTrue(request.messages.none { it.content.contains("聊天记录") })
                return TextChatResult.Success(fakeCard)
            }
        }
    })
    @get:Rule(order = 1) val ui = createAndroidComposeRule<LianxuActivity>()

    private data class Iso(val name: String, val store: Store, val vault: ModelVault) {
        val backup = BackupRepository(store, vault)
    }
    private val isolated = mutableListOf<Iso>()
    private fun iso(): Iso {
        val name = "role-card-${System.nanoTime()}"
        val store = Store(context, "$name.db")
        return Iso(name, store, ModelVault(context, name, store)).also { isolated.add(it) }
    }
    private fun closeIsolated() {
        isolated.forEach { iso ->
            runCatching { iso.vault.list().forEach { cfg -> iso.vault.delete(cfg.id) } }
            runCatching { iso.store.close() }
            context.deleteDatabase("${iso.name}.db")
            File(context.noBackupFilesDir, iso.name).deleteRecursively()
        }
        isolated.clear()
    }

    private fun pack(e: BackupRepository.Export) =
        BackupArchive.read(ByteArrayOutputStream().also { BackupArchive.write(e.root, e.files, it) }.toByteArray().inputStream())

    private fun shot(name: String) {
        val bitmap = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
        val dir = File(context.getExternalFilesDir(null), "role-card-shots").apply { mkdirs() }
        try {
            File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        } finally {
            bitmap.recycle()
        }
    }

    @Test fun legacyRoleKeepsOriginalPromptAfterCardSave() = runBlocking {
        val f = iso()
        try {
            runBlocking {
                f.store.add(listOf(Friend("legacy", "合成旧角色", "旧版角色设定原文")), false)
                f.store.saveRoleCard("legacy", RoleCard("名片专属身份", listOf("名片专属标签"), "名片专属简介"))
            }
            val prompts = runBlocking { RolePromptStore.decode(f.store.preference(RolePromptStore.key("legacy"), "")) }
            assertEquals("旧版角色设定原文", prompts.characterDefinition)
            val friend = runBlocking { f.store.friends() }.single { it.id == "legacy" }
            assertEquals("名片专属简介", friend.bio)
            assertEquals(RoleCard("名片专属身份", listOf("名片专属标签"), "名片专属简介"), runBlocking { f.store.roleCards() }["legacy"])
            val persona = UserPersona("我", "你", "测试介绍")
            val profile = CompanionPrompt.profile(friend, prompts, persona)
            assertTrue(profile.contains("旧版角色设定原文"))
            listOf("名片专属身份", "名片专属标签", "名片专属简介").forEach { assertFalse(profile.contains(it)) }
        } finally {
            closeIsolated()
        }
    }

    @Test fun legacyBioAndPromptMigrationKeepsProfileAndSurvivesRoleAndFullBackups() = runBlocking {
        val f = iso()
        val g = iso()
        try {
            runBlocking {
                val bio = "旧版设定：{{char}} 住在旧城区。"
                val prompt = "自写要求：先称呼{{user}}。"
                f.store.add(listOf(Friend("legacy2", "合成旧角色二", bio, prompt)), false)
                val persona = UserPersona("我", "你", "测试介绍")
                val before = CompanionPrompt.profile(f.store.friends().single { it.id == "legacy2" }, RolePrompts(), persona)
                val card = RoleCard("名片身份", listOf("标签一"), "名片简介")
                f.store.saveRoleCard("legacy2", card)
                val prompts = RolePromptStore.decode(f.store.preference(RolePromptStore.key("legacy2"), ""))
                assertTrue(prompts.characterDefinition.contains(bio))
                assertTrue(prompts.characterDefinition.contains(prompt))
                assertTrue(prompts.characterDefinition.contains("{{char}}"))
                assertTrue(prompts.characterDefinition.contains("{{user}}"))
                val afterFriend = f.store.friends().single { it.id == "legacy2" }
                assertEquals(card.summary, afterFriend.bio)
                assertEquals(before, CompanionPrompt.profile(afterFriend, prompts, persona))
                assertEquals(card, f.store.roleCards()["legacy2"])

                val all = pack(f.backup.export())
                val single = pack(f.backup.export("legacy2"))
                val newId = f.backup.commit(f.backup.preview(single, "ADD"), true).single()
                val copied = f.store.friends().single { it.id == newId }
                val copiedPrompts = RolePromptStore.decode(f.store.preference(RolePromptStore.key(newId), ""))
                assertEquals(prompts.characterDefinition, copiedPrompts.characterDefinition)
                assertEquals(card, f.store.roleCards()[newId])
                assertEquals(before, CompanionPrompt.profile(copied, copiedPrompts, persona))

                g.store.add(listOf(Friend("old", "旧库占位", "占位简介")), false)
                g.backup.commit(g.backup.preview(all, "REPLACE"), true)
                val restored = g.store.friends().single { it.name == "合成旧角色二" }
                val restoredPrompts = RolePromptStore.decode(g.store.preference(RolePromptStore.key(restored.id), ""))
                assertEquals(prompts.characterDefinition, restoredPrompts.characterDefinition)
                assertEquals(card, g.store.roleCards()[restored.id])
                assertEquals(before, CompanionPrompt.profile(restored, restoredPrompts, persona))
            }
        } finally {
            closeIsolated()
        }
    }

    @Test fun legacyMigrationOverflowStoresOnlyCardAndKeepsOldBioAndPrompt() = runBlocking {
        val f = iso()
        try {
            runBlocking {
                val bio = "旧简介".repeat(1500)
                val prompt = "旧要求".repeat(1500)
                f.store.add(listOf(Friend("overflow", "合成溢出角色", bio, prompt)), false)
                val card = RoleCard("溢出名片", listOf("标签"), "新简历")
                f.store.saveRoleCard("overflow", card)
                val friend = f.store.friends().single { it.id == "overflow" }
                assertEquals(bio, friend.bio)
                assertEquals(prompt, friend.prompt)
                val prompts = RolePromptStore.decode(f.store.preference(RolePromptStore.key("overflow"), ""))
                assertEquals("", prompts.characterDefinition)
                assertEquals(card, f.store.roleCards()["overflow"])
            }
        } finally {
            closeIsolated()
        }
    }

    @Test fun backupRoundTripKeepsRoleCardAndDeleteClearsIt() = runBlocking {
        val f = iso()
        try {
            runBlocking {
                f.store.add(listOf(Friend("bk", "合成备份角色", "备份用旧 bio")), false)
                f.store.saveRoleCard("bk", RoleCard("备份身份", listOf("备份标签"), "备份简介第一句。备份简介第二句。"))
            }
            val exported = f.backup.export("bk")
            val pack = exported.use { e ->
                BackupArchive.read(ByteArrayOutputStream().also { BackupArchive.write(e.root, e.files, it) }.toByteArray().inputStream())
            }
            val newId = runBlocking { f.backup.commit(f.backup.preview(pack, "ADD"), true) }.single()
            val kept = runBlocking { f.store.roleCards() }[newId]
            assertEquals(RoleCard("备份身份", listOf("备份标签"), "备份简介第一句。备份简介第二句。"), kept)
            assertEquals("备份简介第一句。备份简介第二句。", runBlocking { f.store.friends() }.single { it.id == newId }.bio)
            runBlocking {
                val plan = f.backup.previewRoleDeletion(newId)
                f.backup.deleteRole(plan, true)
            }
            assertFalse(runBlocking { f.store.roleCards() }.containsKey(newId))
        } finally {
            closeIsolated()
        }
    }

    @Test fun detailToEditorSummarizeEditAndSave() {
        val store = Store(context, fixture.database)
        try {
            runBlocking { store.add(listOf(Friend("card-ui", "合成名片角色", "等整理的旧版角色设定原文")), false) }
        } finally {
            store.close()
        }
        lateinit var vm: AppState
        ui.activityRule.scenario.onActivity { vm = ViewModelProvider(it)[AppState::class.java] }
        ui.waitUntil(15000) { vm.ready }
        ui.runOnIdle { vm.foreground() }
        ui.waitUntil(15000) { vm.friends.any { it.id == "card-ui" } }
        ui.runOnIdle { vm.open("detail", "card-ui") }
        ui.onNodeWithTag("role-card-organize").performScrollTo().assertExists()
        ui.onNodeWithTag("role-card-edit").assertExists()
        ui.onNodeWithText("还没整理名片，不发给 AI、只给自己看").assertExists()
        shot("role-card-detail-before")
        ui.onNodeWithTag("role-card-organize").performClick()
        ui.waitUntil(15000) { ui.onAllNodesWithTag("role-card-summary").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("名片只用来在角色主页和列表里展示给你自己看", substring = true).assertExists()
        ui.onNodeWithTag("role-card-summarize").performClick()
        ui.waitUntil(15000) { ui.onAllNodesWithText("已按设定填入草稿", substring = true).fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithTag("role-card-identity").assertTextContains("合成身份", substring = true)
        ui.onNodeWithTag("role-card-summary").assertTextContains("合成简介第一句", substring = true)
        shot("role-card-editor")
        // 手动增删标签并微调简介，草稿不受总结覆盖。
        ui.onNodeWithTag("role-card-tag-remove-0").performClick()
        ui.onNodeWithText("+ 添加").performClick()
        ui.onNodeWithTag("role-card-tag-input").performTextInput("耐心细致")
        ui.onNodeWithText("确定").performClick()
        ui.onNodeWithTag("role-card-summary").performClick()
        ui.onNodeWithTag("role-card-summary").performTextReplacement("微调后的简介第一句。微调后的简介第二句。")
        ui.onNodeWithTag("role-card-save").performClick()
        ui.waitUntil(15000) { ui.onAllNodesWithTag("role-card-edit").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithTag("role-bio").assertTextContains("微调后的简介第一句", substring = true)
        ui.onNodeWithTag("role-card-tags").assertExists()
        ui.onNodeWithText("整理成名片").assertDoesNotExist()
        shot("role-card-detail-after")
        // 原有入口仍正常：编辑角色设定页可进可退。
        ui.onNodeWithTag("role-prompts-open").performScrollTo().performClick()
        ui.onNodeWithTag("role-definition").assertExists()
        ui.onNodeWithTag("back").performClick()
        ui.onNodeWithTag("role-card-edit").assertExists()
    }
}
