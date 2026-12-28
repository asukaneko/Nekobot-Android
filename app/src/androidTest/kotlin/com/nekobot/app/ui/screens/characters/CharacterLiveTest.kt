package com.nekobot.app.ui.screens.characters

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.core.content.FileProvider
import com.nekobot.app.ServiceContainer
import com.nekobot.app.ui.screens.chat.LiveCue
import com.nekobot.app.ui.screens.chat.LivePreview
import com.nekobot.app.ui.screens.chat.NovelActor
import java.io.File
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class CharacterLiveTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun cardSurvivesDiscardAndSessionOverrides() = runBlocking {
        val prefs = ServiceContainer.prefs
        val store = prefs.novelLiveModels
        val context = compose.activity
        val id = UUID.randomUUID().toString()
        val cardKey = prefs.characterLiveKey(id)
        val sessionKey = prefs.novel.key(id, "portrait")
        val zip = File(context.cacheDir, "$id.zip")
        // 仅测试文件和绑定生命周期，不将占位数据交给渲染器。
        ZipOutputStream(zip.outputStream()).use { out ->
            fun entry(path: String, data: String) {
                out.putNextEntry(ZipEntry(path))
                out.write(data.toByteArray())
                out.closeEntry()
            }
            entry("demo.model3.json", """{"FileReferences":{"Moc":"demo.moc3","Textures":["demo.png"]}}""")
            entry("demo.moc3", "MOC3".padEnd(100))
            entry("demo.png", "demo")
        }
        val uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", zip)
        val original = store.import(uri)
        try {
            val selection = LivePreview(original)
            selection.select(LiveCue.JOY)
            selection.choose(true, -2)
            val first = selection.performance
            selection.replay()
            assertNotEquals(first.trigger, selection.performance.trigger)
            assertEquals(-2, selection.performance.expression)
            assertEquals(-1, store.mapping(original.id, "JOY", "face"))
            val draft = CharacterLiveDraft(null, this) { fail() }
            draft.select(original)
            assertNull(store.id(cardKey))
            draft.commit(id)
            draft.dispose()
            val edit = CharacterLiveDraft(id, this) { fail() }
            assertEquals("demo", edit.name)
            edit.select(store.import(uri))
            edit.dispose()
            assertEquals(original.id, store.id(cardKey))
            val actor = NovelActor(sessionKey, store.id(cardKey), context)
            actor.load()
            assertEquals(original.id, actor.model?.id)
            actor.rendered(actor.model!!, true)
            actor.toggleLive(false)
            assertNull(actor.model)
            assertEquals(original.id, store.id(cardKey))
            actor.toggleLive(true)
            actor.rendered(actor.model!!, true)
            actor.load(uri)
            actor.rendered(actor.model!!, true)
            assertNotEquals(original.id, actor.model?.id)
            assertEquals(actor.model?.id, store.id(sessionKey))
            val custom = actor.model!!
            actor.toggleLive(false)
            assertNull(actor.model)
            assertEquals(custom.id, store.id(sessionKey))
            val reopened = NovelActor(sessionKey, original.id, context)
            reopened.load()
            assertFalse(reopened.enabled)
            assertNull(reopened.model)
            reopened.toggleLive(true)
            assertEquals(custom.id, reopened.model?.id)
            reopened.rendered(reopened.model!!, true)
            reopened.remove()
            assertEquals(original.id, reopened.model?.id)
            reopened.dispose()
            assertTrue(original.moc.exists())
            actor.dispose()
            val remove = CharacterLiveDraft(id, this) { fail() }
            remove.select(null)
            remove.commit(id)
            assertNull(store.id(cardKey))
        } finally {
            zip.delete()
            store.bind(sessionKey, null)?.let { store.remove(it) }
            store.bind(cardKey, null)?.let { store.remove(it) }
        }
    }
}
