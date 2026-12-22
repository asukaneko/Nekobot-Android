package app.lianxu.independent

import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.ByteArrayOutputStream

@SdkSuppress(minSdkVersion = 29)
class BrowserRestoreLifecycleTest {
    @get:Rule(order = 0) val fixture = MockChatFixture()
    @get:Rule(order = 1) val host = ActivityScenarioRule(LianxuActivity::class.java)

    @Test fun roleOverwriteClosesOnlyItsPagesAndFullRestoreRevokesTheWholeSession(): Unit = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = Store(context, fixture.database)
        val registry = ToolRegistry(store)
        val originalFactory = OnDemandBrowser.rendererFactory
        Stage4HttpsFixture().use { site ->
            try {
                OnDemandBrowser.rendererFactory = { SystemBrowserPageRenderer(site.wire) }
                registry.setSwitch("browser", true)
                registry.setBrowserMaxPages(2)
                val first = "restore-browser-a"
                val other = "restore-browser-b"
                store.add(listOf(Friend(first, "小禾", "喜欢读书"), Friend(other, "小秋", "喜欢旅行")), false)
                val session = OnDemandBrowser.generation
                for (role in listOf(first, other)) {
                    OnDemandBrowser.read("restore-"+role, role, site.url, session, 2, false) { true }
                }
                assertEquals(2, OnDemandBrowser.openPages.value)
                val roles = RoleArchiveRepository(store)
                val packedRole = ByteArrayOutputStream().use { out ->
                    RoleArchive.write(roles.export(first, true), out)
                    RoleArchive.read(out.toByteArray().inputStream())
                }
                roles.commit(roles.preview(packedRole, first), true)
                withContext(Dispatchers.Main) { assertEquals(1, OnDemandBrowser.openPages.value) }
                assertEquals(session, OnDemandBrowser.generation)

                val backup = BackupRepository(store, ModelVault(context, fixture.namespace, store))
                backup.export(null).use { data ->
                    val bytes = ByteArrayOutputStream().use { out ->
                        BackupArchive.write(data.root, data.files, out)
                        out.toByteArray()
                    }
                    BackupArchive.read(bytes.inputStream()).use { archive ->
                        backup.commit(backup.preview(archive, "REPLACE"), true)
                    }
                }
                withContext(Dispatchers.Main) { assertEquals(0, OnDemandBrowser.openPages.value) }
                assertTrue(OnDemandBrowser.generation > session)
                assertTrue(registry.snapshot().browser)
                val late = runCatching { OnDemandBrowser.read("old", other, site.url, session, 2, true) { true } }
                assertTrue(late.exceptionOrNull() is BrowserPageClosed)
            } finally {
                OnDemandBrowser.closeAll()
                OnDemandBrowser.rendererFactory = originalFactory
                registry.setBrowserMaxPages(1)
                store.close()
            }
        }
    }
}
