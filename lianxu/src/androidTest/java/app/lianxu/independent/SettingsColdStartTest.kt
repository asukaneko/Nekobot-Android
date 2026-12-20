package app.lianxu.independent

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import java.io.ByteArrayOutputStream
import java.io.File
import org.junit.Rule
import org.junit.Test

class SettingsColdStartTest {
    @get:Rule(order=0) val fixture = MockChatFixture()
    @get:Rule(order=1) val ui = createEmptyComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val vault get() = ModelVault(context, fixture.namespace)

    private fun openSettings() {
        ui.waitUntil(15000) { ui.onAllNodesWithTag("tab-2").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithTag("tab-2").performClick()
    }

    private fun expectSummary(value: String) {
        val summary = hasTestTag("settings-model-summary") and hasText(value)
        ui.waitUntil(10000) { ui.onAllNodes(summary, useUnmergedTree=true).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun firstSettingsVisitShowsUnselectedConfig() {
        vault.setDefault("")
        ActivityScenario.launch(LianxuActivity::class.java).use {
            openSettings()
            expectSummary("未选择")
        }
    }

    @Test fun firstSettingsVisitShowsSelectedName() {
        ActivityScenario.launch(LianxuActivity::class.java).use {
            openSettings()
            expectSummary("合成测试服务")
            vault.setDefault("")
            expectSummary("未选择")
            ui.onNodeWithTag("tab-0").performClick()
            ui.waitUntil(5000) { ui.onAllNodesWithTag("settings-home").fetchSemanticsNodes().isEmpty() }
            vault.delete("fixture")
            openSettings()
            expectSummary("未配置")
        }
    }

    @Test fun returningToSettingsReadsRestoredGeneration() {
        Store(context, fixture.database).use { store ->
            val target = ModelVault(context, fixture.namespace, store)
            val backup = BackupRepository(store, target)
            val bytes = runBlocking { backup.export().use { export ->
                ByteArrayOutputStream().also { BackupArchive.write(export.root, export.files, it) }.toByteArray()
            } }
            target.delete("fixture")
            try {
                ActivityScenario.launch(LianxuActivity::class.java).use {
                    openSettings()
                    expectSummary("未配置")
                    ui.onNodeWithTag("tab-0").performClick()
                    ui.waitUntil(5000) { ui.onAllNodesWithTag("settings-home").fetchSemanticsNodes().isEmpty() }
                    runBlocking { BackupArchive.read(bytes.inputStream()).use { pack ->
                        backup.commit(backup.preview(pack, "REPLACE"), confirmed=true)
                    } }
                    openSettings()
                    expectSummary("合成测试服务")
                }
            } finally {
                target.delete("fixture")
            }
        }
    }

    @Test fun unreadableRecordShowsReadError() {
        val record = File(context.noBackupFilesDir, "${fixture.namespace}/broken.enc")
        record.writeBytes(byteArrayOf(0))
        try {
            ActivityScenario.launch(LianxuActivity::class.java).use {
                openSettings()
                expectSummary("请查看")
            }
        } finally {
            record.delete()
        }
    }
}
