package app.lianxu.independent

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.Parcel
import android.os.RemoteException
import java.io.File
import java.util.UUID
import android.view.View
import android.view.ViewGroup
import android.webkit.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import okhttp3.Call
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resumeWithException
import kotlin.coroutines.resume

internal data class BrowserRenderedPage(val title: String, val url: String, val text: String, val images: List<PageImage> = emptyList())

internal interface BrowserPageRenderer {
    suspend fun render(activity: Activity, url: String, isCurrent: () -> Boolean, onOpened: () -> Unit, onGone: () -> Unit): BrowserRenderedPage
    fun destroy()
}

internal data class BrowserGateResponse(
    val statusCode: Int,
    val reason: String,
    val mimeType: String,
    val encoding: String?,
    val headers: Map<String, String>,
    val bytes: ByteArray
)

/** Read-only network gate for controlled WebView: public HTTPS GET only, no cookies, bounded requests/bytes. */
internal class BrowserNetworkGate(
    private val wire: PublicWebTransport,
    private val isCurrent: () -> Boolean,
    private val maxRequests: Int = 40,
    private val maxBytes: Long = 4L * 1024 * 1024
) {
    private val requestCount = AtomicInteger(0)
    private var remainingBytes = maxBytes
    private val calls = ConcurrentHashMap.newKeySet<Call>()
    @Volatile private var closed = false

    fun close() {
        closed = true
        calls.forEach(Call::cancel)
    }

    @Synchronized
    private fun readBody(response: okhttp3.Response): ByteArray {
        val body = response.body ?: throw IOException("网页没有返回内容。")
        val size = body.contentLength()
        if (size > remainingBytes) throw IOException("网页超过本次读取范围。")
        val source = body.byteStream()
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (!closed && isCurrent()) {
            val count = source.read(buffer, 0, minOf(buffer.size.toLong(), remainingBytes + 1).toInt())
            if (count < 0) return output.toByteArray()
            if (count > remainingBytes) {
                remainingBytes = 0
                throw IOException("网页超过本次读取范围。")
            }
            remainingBytes -= count
            output.write(buffer, 0, count)
        }
        throw IOException("网页已关闭")
    }
    @Volatile var finalMainUrl: String? = null
        private set
    @Volatile var mainFrameFailure: String? = null
        private set

    fun intercept(method: String, rawUrl: String, isMainFrame: Boolean, origin: String? = null): BrowserGateResponse {
        if (closed || !isCurrent()) return blocked(499, "Closed")
        if (!method.equals("GET", ignoreCase = true)) return blocked(403, "Blocked")
        val initial = try {
            PublicWeb.url(rawUrl)
        } catch (_: IOException) {
            if (isMainFrame) mainFrameFailure = "仅支持公开 HTTPS 网页地址。"
            return blocked(403, "Blocked")
        }
        if (!isMainFrame && isSkippedMedia(initial.encodedPath)) {
            return BrowserGateResponse(204, "No Content", "text/plain", "UTF-8", emptyMap(), byteArrayOf())
        }
        return try {
            fetchWithRedirects(initial, isMainFrame, origin)
        } catch (e: IOException) {
            if (isMainFrame) mainFrameFailure = e.message?.takeIf { it.isNotBlank() } ?: "暂时无法加载这个网页。"
            blocked(502, "Fetch Failed")
        }
    }

    private fun fetchWithRedirects(start: HttpUrl, isMainFrame: Boolean, origin: String?): BrowserGateResponse {
        var current = start
        repeat(5) { hop ->
            if (closed || !isCurrent()) return blocked(499, "Closed")
            if (requestCount.incrementAndGet() > maxRequests || synchronized(this) { remainingBytes <= 0 }) {
                if (isMainFrame) mainFrameFailure = "网页超过本次读取范围。"
                return blocked(403, "Budget Exceeded")
            }
            val request = Request.Builder()
                .url(current)
                .get()
                .header("Accept", if (isMainFrame) "text/html,application/xhtml+xml;q=0.9,*/*;q=0.8" else "*/*")
                .apply { if (origin != null) header("Origin", origin) }
                .build()
            val call = wire.client.newCall(request)
            calls.add(call)
            try {
                if (closed || !isCurrent()) return blocked(499, "Closed")
                call.execute().use { response ->
                    if (response.code in setOf(301, 302, 303, 307, 308)) {
                        if (hop >= 4) {
                            if (isMainFrame) mainFrameFailure = "网页跳转次数过多。"
                            return blocked(403, "Too Many Redirects")
                        }
                        val target = response.header("Location")?.let(current::resolve)?.let {
                            try { PublicWeb.url(it.toString()) } catch (_: IOException) { null }
                        }
                        if (target == null) {
                            if (isMainFrame) mainFrameFailure = "网页跳转目标无效。"
                            return blocked(403, "Invalid Redirect")
                        }
                        // WebResourceResponse cannot deliver a redirect with its new origin to Chromium.
                        if (!isMainFrame && (current.host != target.host || current.port != target.port))
                            return blocked(403, "Cross-Origin Redirect")
                        current = target
                        return@use
                    }
                    if (isMainFrame && response.code in setOf(401, 402, 403, 429)) {
                        mainFrameFailure = "网页限制匿名读取，未取得正文。"
                        return blocked(response.code, "Restricted")
                    }
                    if (!response.isSuccessful) {
                        if (isMainFrame) mainFrameFailure = "网页返回 HTTP ${response.code}，未取得正文。"
                        return blocked(if (response.code in 300..399) 502 else response.code, "Fetch Failed")
                    }
                    val payload = response.body ?: throw IOException("网页没有返回内容。")
                    val mediaType = payload.contentType()
                    val mime = mediaType?.let { "${it.type}/${it.subtype}" }
                        ?: if (isMainFrame) "text/html" else guessMime(current.encodedPath)
                    if (isMainFrame && mime !in htmlTypes) {
                        mainFrameFailure = "网页未返回 HTML 正文。"
                        return blocked(415, "Unsupported Media Type")
                    }
                    if (!isMainFrame && (mime.startsWith("image/") || mime.startsWith("audio/") ||
                            mime.startsWith("video/") || mime.startsWith("font/") || mime == "application/octet-stream"))
                        return blocked(204, "No Content")
                    val body = readBody(response)
                    if (isMainFrame) finalMainUrl = current.toString()
                    val charset = mediaType?.charset()?.name()
                    val headers = buildHeaders(response.headers, mime)
                    return BrowserGateResponse(response.code, "OK", mime, charset, headers, body)
                }
            } finally { calls.remove(call) }
        }
        return blocked(403, "Too Many Redirects")
    }

    private fun buildHeaders(raw: okhttp3.Headers, mime: String): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        for (i in 0 until raw.size) {
            val name = raw.name(i)
            val lower = name.lowercase()
            if (lower in strippedHeaders) continue
            out[name] = raw.value(i)
        }
        if (mime in htmlTypes) {
            val policies = raw.values("Content-Security-Policy") + SANDBOX_CSP
            out["Content-Security-Policy"] = policies.joinToString(", ")
        }
        return out
    }

    companion object {
        private val htmlTypes = setOf("text/html", "application/xhtml+xml")
        private val strippedHeaders = setOf(
            "set-cookie", "content-security-policy", "content-encoding", "content-length", "transfer-encoding"
        )
        internal const val SANDBOX_CSP =
            "connect-src https:; form-action 'none'; object-src 'none'; media-src 'none'; frame-src 'none'; worker-src 'none'; base-uri 'self'"
        private val skippedExt = setOf(
            "png", "jpg", "jpeg", "gif", "webp", "ico", "bmp", "avif", "svg",
            "woff", "woff2", "ttf", "otf", "eot",
            "mp4", "webm", "m3u8", "ts", "mp3", "wav", "ogg", "m4a", "avi", "mov",
            "pdf", "zip", "gz", "tar", "apk", "exe", "dmg"
        )
        private val wall = Regex(
            "登录后(?:才能|可)(?:查看|阅读)|请先完成验证|付费后(?:查看|阅读)|订阅后(?:查看|阅读)|verify you are human|sign in to (?:continue|read)|subscribe to (?:continue|read)",
            RegexOption.IGNORE_CASE
        )

        fun wallText(text: String) = wall.containsMatchIn(text)

        internal fun isSkippedMedia(encodedPath: String): Boolean {
            val file = encodedPath.substringAfterLast('/')
            val dot = file.lastIndexOf('.')
            if (dot < 0 || dot == file.lastIndex) return false
            return file.substring(dot + 1).lowercase() in skippedExt
        }

        private fun guessMime(path: String): String = when (path.substringAfterLast('.', "").lowercase()) {
            "js", "mjs" -> "application/javascript"
            "css" -> "text/css"
            "json" -> "application/json"
            "html", "htm" -> "text/html"
            else -> "text/plain"
        }

        fun blocked(code: Int = 403, reason: String = "Blocked") =
            BrowserGateResponse(code, reason, "text/plain", "UTF-8", emptyMap(), byteArrayOf())
    }
}


/**
 * Runs the WebView inside the module's own ":lianxu_web" process through a bound service.
 * The calling process supplies the bounded read-only network gate; the child process only
 * receives already-authorized responses. A missing or crashed child degrades to an error
 * so the caller can fall back to static HTTP extraction, never to a main-process WebView.
 */
internal class SystemBrowserPageRenderer(private val wire: PublicWebTransport = PublicWebTransport()) : BrowserPageRenderer {
    private val token = UUID.randomUUID().toString()
    private val result = CompletableDeferred<BrowserRenderedPage>()
    private val connected = CompletableDeferred<Messenger>()
    private val clientMessenger = Messenger(Handler(Looper.getMainLooper()) { message -> dispatch(message); true })
    private var context: Context? = null
    private var connection: ServiceConnection? = null
    private var service: Messenger? = null
    private var gate: BrowserNetworkGate? = null
    private var ipcDir: File? = null
    @Volatile private var closed = false
    private var onOpened: (() -> Unit)? = null
    private var onGone: (() -> Unit)? = null

    override suspend fun render(
        activity: Activity,
        url: String,
        isCurrent: () -> Boolean,
        onOpened: () -> Unit,
        onGone: () -> Unit
    ): BrowserRenderedPage {
        val validated = try {
            PublicWeb.url(url).toString()
        } catch (e: IOException) {
            throw BrowserReadUnavailable(e.message ?: "仅支持公开 HTTPS 网页地址。")
        }
        if (closed || !isCurrent()) throw BrowserPageClosed()
        val ctx = activity.applicationContext
        context = ctx
        this.onOpened = onOpened
        this.onGone = onGone
        val transportGate = BrowserNetworkGate(wire, isCurrent = { !closed && isCurrent() })
        gate = transportGate
        val dir = File(ctx.cacheDir, "lianxu-browser-ipc/$token").apply { mkdirs() }
        ipcDir = dir
        val conn = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                if (bound()) return
                if (binder == null) {
                    connected.completeExceptionally(BrowserReadUnavailable("动态网页渲染服务不可用"))
                } else connected.complete(Messenger(binder))
            }
            override fun onServiceDisconnected(name: ComponentName?) {
                if (!closed) result.completeExceptionally(BrowserRendererLost())
            }
            override fun onBindingDied(name: ComponentName?) {
                if (!closed) result.completeExceptionally(BrowserRendererLost())
            }
            override fun onNullBinding(name: ComponentName?) {
                connected.completeExceptionally(BrowserReadUnavailable("动态网页渲染服务不可用"))
            }
        }
        connection = conn
        val bound = try {
            ctx.bindService(Intent(ctx, BrowserRenderService::class.java), conn, Context.BIND_AUTO_CREATE)
        } catch (_: Exception) { false }
        if (!bound) { cleanup(); throw BrowserReadUnavailable("无法启动动态网页渲染服务") }
        val messenger = try {
            withTimeoutOrNull(4_000L) { connected.await() }
        } catch (e: kotlinx.coroutines.CancellationException) {
            cleanup(); throw e
        } catch (e: Exception) {
            cleanup(); throw e
        }
        if (messenger == null) { cleanup(); throw BrowserReadUnavailable("动态网页渲染服务未响应") }
        if (closed || !isCurrent()) { cleanup(); throw BrowserPageClosed() }
        service = messenger
        val data = Bundle().apply {
            putString(BrowserRenderIpc.KEY_TOKEN, token)
            putString(BrowserRenderIpc.KEY_URL, validated)
            putBinder(BrowserRenderIpc.KEY_FETCH, BrowserFetchBinder(transportGate, dir))
        }
        val start = Message.obtain(null, BrowserRenderIpc.MSG_START).apply {
            this.data = data
            replyTo = clientMessenger
        }
        try {
            messenger.send(start)
        } catch (_: RemoteException) {
            cleanup(); throw BrowserReadUnavailable("动态网页渲染服务不可用")
        }
        return try {
            withTimeoutOrNull(20_000L) { result.await() } ?: throw BrowserRendererLost()
        } catch (e: Throwable) {
            cleanup()
            throw e
        }
    }

    private fun bound() = closed

    private fun dispatch(message: Message) {
        if (closed) return
        when (message.what) {
            BrowserRenderIpc.MSG_OPENED -> onOpened?.invoke()
            BrowserRenderIpc.MSG_GONE -> onGone?.invoke()
            BrowserRenderIpc.MSG_DONE -> {
                val d = message.data
                val images = runCatching {
                    ResearchImages.browser(JSONArray(d.getString(BrowserRenderIpc.KEY_IMAGES).orEmpty()))
                }.getOrDefault(emptyList())
                result.complete(BrowserRenderedPage(
                    d.getString(BrowserRenderIpc.KEY_TITLE).orEmpty(),
                    d.getString(BrowserRenderIpc.KEY_FINAL).orEmpty(),
                    d.getString(BrowserRenderIpc.KEY_TEXT).orEmpty(),
                    images
                ))
            }
            BrowserRenderIpc.MSG_ERROR -> {
                val d = message.data
                val kind = d.getString(BrowserRenderIpc.KEY_KIND)
                val detail = d.getString(BrowserRenderIpc.KEY_MESSAGE).orEmpty()
                result.completeExceptionally(when (kind) {
                    BrowserRenderIpc.KIND_LOST -> BrowserRendererLost()
                    BrowserRenderIpc.KIND_CLOSED -> BrowserPageClosed()
                    else -> BrowserReadUnavailable(detail.ifBlank { "未能读取动态网页正文。" })
                })
            }
        }
    }

    private fun cleanup() {
        connection?.let { conn -> try { context?.unbindService(conn) } catch (_: Exception) {} }
        connection = null
        ipcDir?.deleteRecursively()
        ipcDir = null
    }

    override fun destroy() {
        if (closed && connection == null) return
        closed = true
        gate?.close()
        gate = null
        try {
            service?.send(Message.obtain(null, BrowserRenderIpc.MSG_DESTROY).apply {
                data = Bundle().apply { putString(BrowserRenderIpc.KEY_TOKEN, token) }
            })
        } catch (_: Exception) {}
        service = null
        cleanup()
        if (!result.isCompleted) result.completeExceptionally(BrowserPageClosed())
        onOpened = null
        onGone = null
    }

    private class BrowserFetchBinder(
        private val gate: BrowserNetworkGate,
        private val directory: File
    ) : android.os.Binder() {
        private val sequence = AtomicInteger(0)
        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            if (code != BrowserRenderIpc.FETCH_TRANSACTION) return super.onTransact(code, data, reply, flags)
            val out = reply ?: return false
            data.enforceInterface(BrowserRenderIpc.FETCH_DESCRIPTOR)
            val method = data.readString().orEmpty()
            val url = data.readString().orEmpty()
            val isMain = data.readInt() != 0
            val origin = data.readString()
            val response = try {
                gate.intercept(method, url, isMain, origin)
            } catch (_: Exception) {
                BrowserNetworkGate.blocked(502, "Fetch Failed")
            }
            out.writeNoException()
            out.writeInt(response.statusCode)
            out.writeString(response.reason)
            out.writeString(response.mimeType)
            out.writeString(response.encoding)
            out.writeInt(response.headers.size)
            response.headers.forEach { (key, value) -> out.writeString(key); out.writeString(value) }
            out.writeString(gate.finalMainUrl)
            out.writeString(gate.mainFrameFailure)
            val bytes = response.bytes
            if (bytes.size <= INLINE_LIMIT || !directory.isDirectory) {
                out.writeInt(1)
                out.writeByteArray(bytes)
            } else {
                val target = File(directory, "r-${sequence.incrementAndGet()}.bin")
                try {
                    target.writeBytes(bytes)
                    out.writeInt(2)
                    out.writeString(target.absolutePath)
                } catch (_: Exception) {
                    out.writeInt(1)
                    out.writeByteArray(bytes)
                }
            }
            return true
        }

        companion object {
            private const val INLINE_LIMIT = 96 * 1024
        }
    }
}
