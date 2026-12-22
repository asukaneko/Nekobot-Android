package app.lianxu.independent

import android.app.Activity
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.webkit.WebView
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicLong

// Serialize an epoch change with the final research receipt transaction, after it acquired its DB writer.
internal object BrowserDeliveryGate
internal class BrowserPageClosed : CancellationException("网页已关闭")
internal class BrowserReadUnavailable(message: String) : IOException(message)
internal class BrowserRendererLost : IOException("网页渲染已中断")

internal interface OnDemandBrowserEngine {
    val openPages: StateFlow<Int>
    val generation: Long
    fun closeAll()
    fun closeRole(roleId: String)
    fun cancelTask(taskId: String)
    fun setLimit(maxPages: Int)
    suspend fun read(taskId: String, roleId: String, url: String, generation: Long, maxPages: Int,
                     autoRepair: Boolean, isCurrent: () -> Boolean): ResearchEvidence
}

/** Android 8 and 9 retain the static reader, even when a newer provider is installed. */
internal fun browserVersionSupported(sdk: Int, providerVersion: String?): Boolean =
    sdk >= Build.VERSION_CODES.Q && (providerVersion?.substringBefore('.')?.toIntOrNull() ?: 0) >= 110

internal open class ControlledSystemWebViewEngine(
    internal var rendererFactory: () -> BrowserPageRenderer = { SystemBrowserPageRenderer() },
    private val supported: (Context) -> Boolean = {
        browserVersionSupported(Build.VERSION.SDK_INT, runCatching { WebView.getCurrentWebViewPackage()?.versionName }.getOrNull())
    },
    private val renderTimeoutMillis: Long = 22_000L
) : OnDemandBrowserEngine {
    private class Operation(val task: String, val role: String, val epoch: Long) {
        val closed = CompletableDeferred<Unit>()
    }
    private class Page(val owner: Operation, val renderer: BrowserPageRenderer) {
        val lost = CompletableDeferred<Unit>()
        var opened = false
        var idle = false
        var expiry: Runnable? = null
    }

    private val lock = Any()
    private val queue = Mutex()
    private val epochs = AtomicLong(0)
    private val pending = mutableSetOf<Operation>()
    // Insert order is last use: an idle page is never reused for another research request.
    private val pages = LinkedHashSet<Page>()
    private val count = MutableStateFlow(0)
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private var host = WeakReference<Activity>(null)
    private var limit = 1
    private var configuredLimit: Int? = null
    override val generation get() = epochs.get()
    override val openPages = count.asStateFlow()

    fun available(context: Context) = supported(context)

    fun attach(activity: Activity) {
        if (host.get() != null && host.get() !== activity) closeAll()
        host = WeakReference(activity)
    }

    fun detach(activity: Activity) {
        if (host.get() === activity) {
            host.clear()
            closeAll()
        }
    }

    private fun onMain(action: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) action() else main.post { action() }
    }

    private fun dispose(page: Page) {
        if (!synchronized(lock) { pages.remove(page) }) return
        page.expiry?.let(main::removeCallbacks)
        try { page.renderer.destroy() } finally { updateCount() }
    }

    private fun updateCount() { count.value = synchronized(lock) { pages.count { it.opened } } }

    private fun closeMatching(all: Boolean = false, matches: (Operation) -> Boolean) {
        val (requests, victims) = synchronized(lock) {
            if (all) synchronized(BrowserDeliveryGate) { epochs.incrementAndGet() }
            pending.filter(matches) to pages.filter { matches(it.owner) }
        }
        requests.forEach { it.closed.complete(Unit) }
        onMain { victims.forEach(::dispose) }
    }

    override fun closeAll() = closeMatching(all = true) { true }
    override fun closeRole(roleId: String) = closeMatching { it.role == roleId }
    override fun cancelTask(taskId: String) = closeMatching { it.task == taskId }

    override fun setLimit(maxPages: Int) {
        require(maxPages in 1..3)
        synchronized(lock) { configuredLimit = maxPages; limit = maxPages }
        onMain { trimFor(0) }
    }

    private fun trimFor(incoming: Int) {
        while (true) {
            val victim = synchronized(lock) {
                if (pages.size + incoming <= limit) null else pages.firstOrNull { it.idle }
            } ?: return
            dispose(victim)
        }
    }

    override suspend fun read(taskId: String, roleId: String, url: String, generation: Long, maxPages: Int,
                              autoRepair: Boolean, isCurrent: () -> Boolean): ResearchEvidence {
        require(maxPages in 1..3)
        val op = Operation(taskId, roleId, generation)
        synchronized(lock) {
            if (this.generation != generation) throw BrowserPageClosed()
            pending += op
            limit = configuredLimit ?: maxPages
        }
        fun valid() = this.generation == generation && !op.closed.isCompleted && isCurrent()
        try {
            return supervisorScope {
                val work = async(Dispatchers.Main.immediate) {
                    queue.withLock {
                        val activity = host.get()?.takeUnless { it.isFinishing || it.isDestroyed }
                            ?: throw BrowserReadUnavailable("读取动态网页需要恋叙在前台")
                        if (!available(activity)) throw BrowserReadUnavailable("当前系统网页内核较旧或不可用，只能读取静态正文")
                        val attempts = if (autoRepair) 2 else 1
                        repeat(attempts) {
                            if (!valid()) throw BrowserPageClosed()
                            trimFor(1)
                            val page = synchronized(lock) {
                                if (op.closed.isCompleted || this@ControlledSystemWebViewEngine.generation != generation)
                                    throw BrowserPageClosed()
                                Page(op, rendererFactory()).also { pages += it }
                            }
                            try {
                                val result = withTimeoutOrNull<BrowserRenderedPage>(renderTimeoutMillis) {
                                    supervisorScope {
                                        val rendered = async {
                                            page.renderer.render(activity, url, ::valid, {
                                                if (!valid()) throw BrowserPageClosed()
                                                page.opened = true
                                                updateCount()
                                            }) {
                                                page.lost.complete(Unit)
                                                onMain { if (page.idle) dispose(page) }
                                            }
                                        }
                                        try {
                                            select<BrowserRenderedPage> {
                                                page.lost.onAwait { throw BrowserRendererLost() }
                                                rendered.onAwait { it }
                                            }
                                        } finally { rendered.cancel() }
                                    }
                                } ?: throw BrowserRendererLost()
                                if (page.lost.isCompleted) throw BrowserRendererLost()
                                if (!valid()) throw BrowserPageClosed()
                                val evidence = ResearchEvidence(
                                    result.title.take(160), result.url,
                                    ("浏览器读正文："+result.text).take(1200),
                                    body = ResearchArticle.normalize(result.text).take(ResearchArticle.MAX_TEXT),
                                    layer = "浏览器读正文",
                                    images = result.images,
                                )
                                page.idle = true
                                page.expiry = Runnable { dispose(page) }.also { main.postDelayed(it, 90_000L) }
                                return@withLock evidence
                            } catch (_: BrowserRendererLost) {
                                if (!valid()) throw BrowserPageClosed()
                                if (host.get() !== activity) throw BrowserPageClosed()
                            } finally {
                                if (!page.idle) dispose(page)
                            }
                        }
                        throw BrowserReadUnavailable("网页没有完成渲染，未读到动态正文")
                    }
                }
                try {
                    select {
                        op.closed.onAwait { throw BrowserPageClosed() }
                        work.onAwait { it }
                    }
                } finally { work.cancel() }
            }
        } finally { synchronized(lock) { pending.remove(op) } }
    }
}

internal object OnDemandBrowser : ControlledSystemWebViewEngine()
