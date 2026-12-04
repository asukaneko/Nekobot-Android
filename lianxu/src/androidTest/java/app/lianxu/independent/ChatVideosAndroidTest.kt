package app.lianxu.independent

import android.media.MediaMetadataRetriever
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import java.io.*

/** Owned generated H264/AAC only. No real account, provider, formal database or device. */
class ChatVideosAndroidTest {
    private val instrument get()=InstrumentationRegistry.getInstrumentation()
    private val context get()=instrument.targetContext
    private lateinit var store:Store;private lateinit var vault:ModelVault;private lateinit var ledger:ChatLedger;private lateinit var name:String
    @Before fun setup():Unit=runBlocking{name="video-${System.nanoTime()}.db";store=Store(context,name);ledger=ChatLedger(store);store.add(listOf(Friend("r","合成视频角色","合成资料")),false);vault=ModelVault(context,"video-${System.nanoTime()}",store)}
    @After fun cleanup(){vault.list().forEach{vault.delete(it.id)};store.close();context.deleteDatabase(name)}
    private fun asset()=instrument.context.assets.open("synthetic-video-with-audio.mp4")
    private fun video()=ChatVideos.prepare(asset(),context.cacheDir)
    private suspend fun begin(p:PendingChatImage):Pair<ChatTurn,ChatImageRef>{val t=ledger.begin("r","合成视频问题","chat",image=p);return t to requireNotNull(ChatImages.ref(store.readableDatabase,t.userMessageId))}
    /** A valid MP4 free box adds exact streaming padding without allocating a 70 MB byte array. */
    @Test fun scrollingReusesDecodedVideoThumbnailBeforeOpeningTheOriginal():Unit=runBlocking{
        video().use{p->
            val (_,ref)=begin(p);val db=store.readableDatabase;var opens=0
            fun load()=ChatVideos.cachedThumbnail(db.path,ref){opens++;ChatVideos.thumbnail(ChatImages.source(db,ref))}
            val first=load();repeat(5){assertSame(first,load())};assertEquals(1,opens)
            ChatVideos.clearThumbnails();assertNotSame(first,load());assertEquals(1,opens)
            ImageDisk.clearReadCache();assertNotSame(first,load());assertEquals(2,opens)
        }
    }
    @Test fun longVideoRetriesNearbyTimesThenSyncWithoutDiscardingOtherFrames() {
        val times = VideoPolicy.frameTimes(180_000).toList()
        val attempts = mutableListOf<Pair<Long, Int>>()
        val read = times.mapNotNull { at ->
            ChatVideos.readAround(at, 180_000) { time, option ->
                attempts += time to option
                when (at) {
                    times.first() -> time.takeIf { it == 250L }
                    times[1] -> null
                    times.last() -> time.takeIf { option == MediaMetadataRetriever.OPTION_CLOSEST_SYNC }
                    else -> time
                }
            }
        }
        assertEquals(23, read.size)
        assertEquals(250L, read.first())
        assertEquals(179_999L, read.last())
        assertEquals(0L to MediaMetadataRetriever.OPTION_CLOSEST, attempts.first())
        assertEquals(179_999L to MediaMetadataRetriever.OPTION_CLOSEST_SYNC, attempts.last())
        assertTrue(attempts.all { it.first in 0 until 180_000L })
    }
}
