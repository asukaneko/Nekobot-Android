package app.lianxu.independent

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.app.Application
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.Parcel
import android.os.Process
import android.os.RemoteException
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest
import android.webkit.ServiceWorkerClient
import android.webkit.ServiceWorkerController
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.annotation.Keep
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import kotlin.coroutines.resume

/** Wire protocol between the app process and the isolated WebView process. */
internal object BrowserRenderIpc {
    const val MSG_START = 1
    const val MSG_OPENED = 2
    const val MSG_GONE = 3
    const val MSG_DONE = 4
    const val MSG_ERROR = 5
    const val MSG_DESTROY = 6

    const val FETCH_TRANSACTION = 0x51
    const val FETCH_DESCRIPTOR = "app.lianxu.independent.BrowserFetch"

    const val KEY_TOKEN = "token"
    const val KEY_URL = "url"
    const val KEY_FETCH = "fetch"
    const val KEY_TITLE = "title"
    const val KEY_FINAL = "final"
    const val KEY_TEXT = "text"
    const val KEY_IMAGES = "images"
    const val KEY_KIND = "kind"
    const val KEY_MESSAGE = "message"

    const val KIND_LOST = "lost"
    const val KIND_CLOSED = "closed"
    const val KIND_UNAVAILABLE = "unavailable"
}

/**
 * Bound service living only in the ":lianxu_web" process. It creates WebViews after setting
 * a private data directory suffix and disables cookies / ServiceWorkers only inside this
 * process, leaving the host app's CookieManager and ServiceWorkerController untouched.
 */
@Keep
class BrowserRenderService : Service() {
    private val sessions = mutableMapOf<String, BrowserSession>()
    private var prepared = false
    private val messenger = Messenger(Handler(Looper.getMainLooper()) { message -> handle(message); true })

    override fun onBind(intent: Intent?): IBinder = messenger.binder
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_NOT_STICKY

    override fun onCreate() {
        super.onCreate()
        if (BrowserWebProcess.isIsolated(this)) prepared = BrowserWebProcess.prepare(this)
    }

    private fun handle(message: Message) {
        val data = message.data
        when (message.what) {
            BrowserRenderIpc.MSG_START -> {
                val token = data.getString(BrowserRenderIpc.KEY_TOKEN) ?: return
                val url = data.getString(BrowserRenderIpc.KEY_URL) ?: return
                val client = message.replyTo ?: return
                val fetch = data.getBinder(BrowserRenderIpc.KEY_FETCH) ?: return
                sessions.remove(token)?.destroy()
                if (!prepared) {
                    sendError(client, BrowserRenderIpc.KIND_UNAVAILABLE, "当前环境无法启动隔离网页渲染。")
                    return
                }
                val session = BrowserSession(token, url, client, fetch, this) { sessions.remove(token) }
                sessions[token] = session
                session.start()
            }
            BrowserRenderIpc.MSG_DESTROY -> {
                data.getString(BrowserRenderIpc.KEY_TOKEN)?.let { token -> sessions.remove(token)?.destroy() }
            }
        }
    }

    override fun onDestroy() {
        sessions.values.toList().forEach { it.destroy() }
        sessions.clear()
        super.onDestroy()
    }

    private fun sendError(client: Messenger, kind: String, message: String) {
        val bundle = Bundle().apply {
            putString(BrowserRenderIpc.KEY_KIND, kind)
            putString(BrowserRenderIpc.KEY_MESSAGE, message)
        }
        runCatching { client.send(Message.obtain(null, BrowserRenderIpc.MSG_ERROR).apply { data = bundle }) }
    }
}

internal object BrowserWebProcess {
    private var prepared = false

    private fun processName(context: Context): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            Application.getProcessName()?.takeIf { it.isNotEmpty() }?.let { return it }
        }
        // API 26-27 has no Application.getProcessName(); cmdline is reliable for our own process.
        runCatching {
            val bytes = File("/proc/self/cmdline").readBytes()
            val end = bytes.indexOf(0.toByte()).let { if (it < 0) bytes.size else it }
            String(bytes, 0, end, Charsets.UTF_8).takeIf { it.isNotEmpty() }?.let { return it }
        }
        val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        return manager?.runningAppProcesses?.firstOrNull { it.pid == Process.myPid() }?.processName.orEmpty()
    }

    fun isIsolated(context: Context): Boolean = processName(context) == context.packageName + ":lianxu_web"

    @Synchronized
    fun prepare(context: Context): Boolean {
        if (!isIsolated(context)) return false
        if (prepared) return true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                WebView.setDataDirectorySuffix("lianxu_research")
            } catch (_: RuntimeException) {
                // Already configured in this process (or the provider rejected a second suffix).
            }
        }
        try {
            CookieManager.getInstance().setAcceptCookie(false)
            ServiceWorkerController.getInstance().apply {
                serviceWorkerWebSettings.apply {
                    blockNetworkLoads = true
                    allowContentAccess = false
                    allowFileAccess = false
                }
                setServiceWorkerClient(object : ServiceWorkerClient() {
                    override fun shouldInterceptRequest(request: WebResourceRequest) = blockedResponse()
                })
            }
        } catch (_: RuntimeException) {
            return false
        }
        prepared = true
        return true
    }

    fun blockedResponse() =
        WebResourceResponse("text/plain", "UTF-8", 403, "Blocked", emptyMap(), ByteArrayInputStream(byteArrayOf()))
}

private class BrowserSession(
    private val token: String,
    private val url: String,
    private val client: Messenger,
    private val fetch: IBinder,
    private val service: Context,
    private val finished: () -> Unit
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val loaded = CompletableDeferred<Unit>()
    private var web: WebView? = null
    private var job: Job? = null
    private var closed = false
    @Volatile private var landed: String? = null
    @Volatile private var pageFailure: String? = null

    fun start() {
        job = scope.launch {
            try {
                val validated = PublicWeb.url(url).toString()
                val view = WebView(service)
                web = view
                configure(view)
                val metrics = service.resources.displayMetrics
                val width = metrics.widthPixels.coerceAtLeast(320)
                val height = metrics.heightPixels.coerceAtLeast(480)
                view.measure(
                    View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY)
                )
                view.layout(0, 0, width, height)
                view.resumeTimers()
                send(BrowserRenderIpc.MSG_OPENED) {}
                view.loadUrl(validated)
                if (withTimeoutOrNull(10_000L) { loaded.await() } == null) throw BrowserRendererLost()
                pageFailure?.let { throw BrowserReadUnavailable(it) }
                val page = readPage(view, landed ?: validated)
                if (closed) throw BrowserPageClosed()
                send(BrowserRenderIpc.MSG_DONE) { bundle ->
                    bundle.putString(BrowserRenderIpc.KEY_TITLE, page.title)
                    bundle.putString(BrowserRenderIpc.KEY_FINAL, page.url)
                    bundle.putString(BrowserRenderIpc.KEY_TEXT, page.text)
                    bundle.putString(BrowserRenderIpc.KEY_IMAGES, JSONArray().apply {
                        page.images.forEach { image ->
                            put(JSONObject().put("url", image.url).put("alt", image.alt).put("context", image.context))
                        }
                    }.toString())
                }
            } catch (e: CancellationException) {
                // Destroyed by the caller or the service; no result is expected any more.
            } catch (e: BrowserPageClosed) {
                sendError(BrowserRenderIpc.KIND_CLOSED, e.message.orEmpty())
            } catch (e: BrowserRendererLost) {
                sendError(BrowserRenderIpc.KIND_LOST, e.message.orEmpty())
            } catch (e: BrowserReadUnavailable) {
                sendError(BrowserRenderIpc.KIND_UNAVAILABLE, e.message.orEmpty())
            } catch (e: Exception) {
                sendError(BrowserRenderIpc.KIND_UNAVAILABLE, "未能读取动态网页正文。")
            }
        }
    }

    private fun send(what: Int, fill: (Bundle) -> Unit) {
        if (closed) return
        val bundle = Bundle().also(fill)
        try {
            client.send(Message.obtain(null, what).apply { data = bundle })
        } catch (_: RemoteException) {
        }
    }

    private fun sendError(kind: String, message: String) {
        if (closed) return
        val bundle = Bundle().apply {
            putString(BrowserRenderIpc.KEY_KIND, kind)
            putString(BrowserRenderIpc.KEY_MESSAGE, message)
        }
        try {
            client.send(Message.obtain(null, BrowserRenderIpc.MSG_ERROR).apply { data = bundle })
        } catch (_: RemoteException) {
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configure(view: WebView) {
        view.setBackgroundColor(Color.TRANSPARENT)
        view.isFocusable = false
        view.isClickable = false
        view.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        view.settings.apply {
            javaScriptEnabled = true
            blockNetworkLoads = true
            domStorageEnabled = false
            databaseEnabled = false
            allowFileAccess = false
            allowContentAccess = false
            allowFileAccessFromFileURLs = false
            allowUniversalAccessFromFileURLs = false
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            setGeolocationEnabled(false)
            loadsImagesAutomatically = false
            cacheMode = WebSettings.LOAD_NO_CACHE
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        }
        view.setDownloadListener { _, _, _, _, _ -> }
        view.webChromeClient = object : WebChromeClient() {
            override fun onPermissionRequest(request: PermissionRequest) = request.deny()
            override fun onGeolocationPermissionsShowPrompt(origin: String, callback: GeolocationPermissions.Callback) =
                callback.invoke(origin, false, false)
        }
        view.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
            @Deprecated("Android legacy callback")
            override fun shouldOverrideUrlLoading(view: WebView, url: String) = true
            override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: android.net.http.SslError) {
                handler.cancel()
            }
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                if (closed) return BrowserWebProcess.blockedResponse()
                val isMain = request.isForMainFrame
                val response = fetch(request, isMain)
                if (isMain && pageFailure != null) loaded.completeExceptionally(BrowserReadUnavailable(pageFailure!!))
                return response
            }
            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (request.isForMainFrame && !loaded.isCompleted) {
                    val message = pageFailure ?: "暂时无法加载这个网页，未取得正文。"
                    pageFailure = message
                    loaded.completeExceptionally(BrowserReadUnavailable(message))
                }
            }
            override fun onPageFinished(view: WebView, url: String) {
                if (!loaded.isCompleted) {
                    val failure = pageFailure
                    if (failure != null) loaded.completeExceptionally(BrowserReadUnavailable(failure))
                    else loaded.complete(Unit)
                }
            }
            override fun onRenderProcessGone(view: WebView, detail: android.webkit.RenderProcessGoneDetail): Boolean {
                if (!closed) {
                    pageFailure = "网页渲染已中断。"
                    loaded.completeExceptionally(BrowserRendererLost())
                    send(BrowserRenderIpc.MSG_GONE) {}
                    sendError(BrowserRenderIpc.KIND_LOST, "网页渲染已中断。")
                }
                web = null
                runCatching { view.destroy() }
                return true
            }
        }
    }

    private fun fetch(request: WebResourceRequest, isMain: Boolean): WebResourceResponse? {
        val requestData = Parcel.obtain()
        val reply = Parcel.obtain()
        try {
            requestData.writeInterfaceToken(BrowserRenderIpc.FETCH_DESCRIPTOR)
            requestData.writeString(request.method.orEmpty())
            requestData.writeString(request.url.toString())
            requestData.writeInt(if (isMain) 1 else 0)
            requestData.writeString(request.requestHeaders.entries.firstOrNull { it.key.equals("Origin", true) }?.value)
            if (!fetch.transact(BrowserRenderIpc.FETCH_TRANSACTION, requestData, reply, 0)) {
                throw IOException("渲染进程无法访问网络门禁")
            }
            reply.readException()
            val status = reply.readInt()
            val reason = reply.readString().orEmpty()
            val mime = reply.readString().orEmpty()
            val encoding = reply.readString()
            val count = reply.readInt()
            val headers = LinkedHashMap<String, String>()
            repeat(count.coerceIn(0, 256)) {
                val key = reply.readString().orEmpty()
                val value = reply.readString().orEmpty()
                headers[key] = value
            }
            val finalUrl = reply.readString()
            val failure = reply.readString()
            val payloadKind = reply.readInt()
            val stream: InputStream = if (payloadKind == 1) {
                ByteArrayInputStream(reply.createByteArray() ?: ByteArray(0))
            } else {
                val path = reply.readString().orEmpty()
                val file = File(path)
                if (path.isNotEmpty() && file.isFile) {
                    try {
                        val input = FileInputStream(file)
                        file.delete()
                        input
                    } catch (_: Exception) {
                        ByteArrayInputStream(byteArrayOf())
                    }
                } else ByteArrayInputStream(byteArrayOf())
            }
            if (isMain) {
                if (!finalUrl.isNullOrBlank()) landed = finalUrl
                if (!failure.isNullOrBlank()) {
                    pageFailure = failure
                    loaded.completeExceptionally(BrowserReadUnavailable(failure))
                } else if (status !in 200..299) {
                    val message = "网页返回 HTTP $status，未取得正文。"
                    pageFailure = message
                    loaded.completeExceptionally(BrowserReadUnavailable(message))
                }
            }
            return WebResourceResponse(mime.ifBlank { "text/plain" }, encoding, status, reason.ifBlank { "OK" }, headers, stream)
        } catch (e: Exception) {
            if (isMain) {
                val message = "暂时无法加载这个网页，未取得正文。"
                pageFailure = message
                loaded.completeExceptionally(BrowserReadUnavailable(message))
            }
            return BrowserWebProcess.blockedResponse()
        } finally {
            requestData.recycle()
            reply.recycle()
        }
    }

    private suspend fun readPage(view: WebView, finalUrl: String): BrowserRenderedPage {
        var previous = ""
        var stableHits = 0
        var bestTitle = ""
        var bestText = ""
        var bestImages = emptyList<PageImage>()
        repeat(24) {
            if (closed) throw BrowserPageClosed()
            val raw = evaluate(view, extractVisibleText)
            val json = try {
                JSONTokener(raw).nextValue() as? JSONObject
            } catch (_: Exception) {
                null
            }
            val text = json?.optString("text").orEmpty().trim()
            val title = json?.optString("title").orEmpty().trim()
            val images = ResearchImages.browser(json?.optJSONArray("images"))
            val wallDom = json?.optBoolean("wall", false) == true
            if (wallDom && text.length < 160) {
                throw BrowserReadUnavailable("网页要求登录、验证或订阅，未读取正文。")
            }
            if (text.isNotEmpty()) {
                if (BrowserNetworkGate.wallText(text) && text.length < 240) {
                    throw BrowserReadUnavailable("网页要求登录、验证或订阅，未读取正文。")
                }
                if (text != previous) {
                    bestText = text
                    bestTitle = title
                    bestImages = images
                }
                if (text == previous) {
                    stableHits++
                    if (stableHits >= 2) {
                        return BrowserRenderedPage(bestTitle.ifBlank { finalUrl }, finalUrl, bestText, bestImages)
                    }
                } else {
                    previous = text
                    stableHits = 0
                }
            }
            delay(250)
        }
        if (bestText.isNotEmpty()) return BrowserRenderedPage(bestTitle.ifBlank { finalUrl }, finalUrl, bestText, bestImages)
        throw BrowserReadUnavailable("未在这个页面读到可核对的动态正文。")
    }

    private suspend fun evaluate(view: WebView, expression: String): String = suspendCancellableCoroutine { continuation ->
        view.evaluateJavascript(expression) { value -> if (continuation.isActive) continuation.resume(value ?: "null") }
    }

    fun destroy() {
        if (closed) return
        closed = true
        job?.cancel()
        scope.cancel()
        val view = web
        web = null
        if (view != null) {
            val action: () -> Unit = {
                runCatching { view.pauseTimers() }
                runCatching { view.stopLoading() }
                runCatching { view.destroy() }
                Unit
            }
            if (Looper.myLooper() == Looper.getMainLooper()) action() else Handler(Looper.getMainLooper()).post(action)
        }
        finished()
    }

    companion object {
        // Kept identical to the controlled renderer's visibility walk.

        private const val extractVisibleText = """
            (function(){
              document.querySelectorAll('details').forEach(e => { e.open = true; });
              const wall = !!document.querySelector('input[type="password"],iframe[src*="captcha"],[data-sitekey],[class*="paywall"]');
              const skipTags = new Set(['SCRIPT','STYLE','NOSCRIPT','TEMPLATE','SVG','CANVAS','IFRAME','OBJECT','EMBED']);
              const chromeTags = new Set(['NAV','HEADER','FOOTER','ASIDE']);
              function isVisible(el) {
                for (let n = el; n && n.nodeType === 1; n = n.parentElement) {
                  if (n.hidden || n.getAttribute('aria-hidden') === 'true') return false;
                  const st = getComputedStyle(n);
                  if (st.display === 'none' || st.visibility === 'hidden' || st.visibility === 'collapse' || st.opacity === '0' || st.contentVisibility === 'hidden') return false;
                }
                const box = el.getBoundingClientRect();
                return box.width > 0 && box.height > 0;
              }
              function collect(root, ignoreChrome) {
                if (!root) return '';
                const parts = [];
                let total = 0;
                const walker = document.createTreeWalker(root, NodeFilter.SHOW_TEXT);
                let node;
                while ((node = walker.nextNode()) && total < 12000) {
                  const value = (node.nodeValue || '').replace(/\s+/g, ' ').trim();
                  if (!value) continue;
                  const parent = node.parentElement;
                  if (!parent) continue;
                  let bad = false;
                  for (let cur = parent; cur && cur !== root.parentElement; cur = cur.parentElement) {
                    if (skipTags.has(cur.tagName) || (ignoreChrome && chromeTags.has(cur.tagName))) { bad = true; break; }
                  }
                  if (bad || !isVisible(parent)) continue;
                  if (parts.length === 0 || parts[parts.length - 1] !== value) {
                    const chunk = value.slice(0, 12000 - total);
                    parts.push(chunk);
                    total += chunk.length + 1;
                  }
                }
                return parts.join('\n').trim();
              }
              const main = document.querySelector('main, [role="main"]');
              let text = main ? collect(main, true) : Array.from(document.querySelectorAll('article'))
                .filter(e => !e.parentElement.closest('article')).map(e => collect(e, true)).filter(Boolean).join('\n').slice(0,12000);
              if (text.length < 40) {
                const bodyText = collect(document.body, true);
                if (bodyText.length > text.length) text = bodyText;
              }
              const imgs = [];
              const scope = main || document.body;
              if (scope) {
                for (const img of Array.from(scope.querySelectorAll('img'))) {
                  if (imgs.length >= 8) break;
                  const src = img.currentSrc || img.src || '';
                  if (!src || src.indexOf('data:') === 0) continue;
                  const box = img.getBoundingClientRect();
                  if (box.width < 80 || box.height < 60) continue;
                  const figure = img.closest('figure');
                  const cap = figure && figure.querySelector('figcaption') ? figure.querySelector('figcaption').textContent
                    : (img.parentElement ? img.parentElement.textContent : '');
                  imgs.push({ url: src, alt: (img.alt || '').slice(0, 240),
                    context: (cap || '').replace(/\s+/g, ' ').trim().slice(0, 240) });
                }
              }

              return { title: (document.title || '').slice(0, 160), text: text, wall: wall, images: imgs };
            })()
        """
    }
}
