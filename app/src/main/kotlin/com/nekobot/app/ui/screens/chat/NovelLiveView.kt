package com.nekobot.app.ui.screens.chat

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.webkit.*
import android.widget.Toast
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.nekobot.app.R
import com.nekobot.app.data.local.NovelLiveModel
import kotlinx.coroutines.delay
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.util.zip.ZipException

internal fun liveImportError(error: Exception): Int = when (error) {
    is ZipException, is EOFException -> R.string.live_actor_zip_error
    is SecurityException, is IOException -> R.string.live_actor_read_error
    else -> R.string.live_actor_error
}

private fun renderError(reason: String): Int = when (reason) {
    "runtime" -> R.string.live_actor_runtime_error
    "gpu" -> R.string.live_actor_gpu_error
    "texture" -> R.string.live_actor_texture_error
    "MOC3", "model" -> R.string.live_actor_moc_error
    "asset" -> R.string.live_actor_read_error
    else -> R.string.live_actor_render_error
}

private const val ORIGIN = "https://appassets.androidplatform.net/"

// 在解码之前按 GPU 上限采样，避免 WebView 同时持有多张原尺寸贴图。原文件保留不变。
internal fun actorTexture(file: File, limit: Int): WebResourceResponse {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, options)
    val size = maxOf(options.outWidth, options.outHeight)
    require(size > 0 && limit in 1..4096)
    val mime: String
    val stream = if (size <= limit) {
        mime = options.outMimeType ?: "image/png"
        file.inputStream()
    } else {
        options.inJustDecodeBounds = false
        options.inSampleSize = 1
        // 转码还需要临时的压缩缓冲区，采样后的长边不超过 2048。
        val target = minOf(limit, 2048)
        while (size.toLong() > target.toLong() * options.inSampleSize) options.inSampleSize *= 2
        val bitmap = requireNotNull(BitmapFactory.decodeFile(file.path, options))
        mime = "image/png"
        try {
            val output = ByteArrayOutputStream()
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output))
            output.toByteArray().inputStream()
        } finally {
            bitmap.recycle()
        }
    }
    return WebResourceResponse(mime, null, 200, "OK", mapOf("Cache-Control" to "no-store"), stream)
}

private open class ActorResources(private val context: Context, private val model: NovelLiveModel) : WebViewClient() {
    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true

    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse {
        val path = request.url.toString().removePrefix(ORIGIN)
        val index = path.substringAfter('/').substringBefore('/').toIntOrNull() ?: -1
        return runCatching {
            val type = path.substringBefore('/')
            if (type == "texture") {
                return actorTexture(model.textures[index], path.substringAfterLast('/').toInt())
            }
            val mime = when (type) {
                "index.html" -> "text/html"
                "purismcore.js", "draw.js", "actor.js" -> "application/javascript"
                "moc" -> "application/octet-stream"
                else -> "application/json"
            }
            val stream = when (type) {
                "index.html", "purismcore.js", "draw.js", "actor.js" -> context.assets.open("novel/$type")
                "config" -> JsonObject().apply {
                    addProperty("textures", model.textures.size)
                    val lowRam = context.getSystemService(ActivityManager::class.java)?.isLowRamDevice == true
                    addProperty("textureLimit", if (lowRam) 2048 else 4096)
                    add("idles", JsonArray().apply { model.idles.forEach { add(it) } })
                    add("lips", JsonArray().apply { model.lips.forEach { add(it) } })
                    add("eyes", JsonArray().apply { model.eyes.forEach { add(it) } })
                }.toString().byteInputStream()
                "moc" -> model.moc.inputStream()
                "expression" -> model.expressions[index].file.inputStream()
                "motion" -> model.motions[index].file.inputStream()
                else -> error("Unknown asset")
            }
            WebResourceResponse(mime, "UTF-8", 200, "OK", mapOf("Cache-Control" to "no-store"), stream)
        }.getOrElse {
            WebResourceResponse("text/plain", "UTF-8", 404, "Missing", emptyMap(), null)
        }
    }
}

internal data class LivePerformance(
    val cue: LiveCue = LiveCue.NEUTRAL,
    val expression: Int = -1,
    val motion: Int = -1,
    val trigger: String = "",
    val action: LiveCue = cue,
    val holdMs: Int = 0,
    val preview: Boolean = false,
    val pinned: Boolean = false,
    val listening: Boolean = false
)

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun NovelLiveView(
    model: NovelLiveModel, modifier: Modifier, performance: LivePerformance,
    mouth: () -> Float, onResult: (String?) -> Unit
) {
    val resumed = LocalLifecycleOwner.current.lifecycle.currentStateAsState().value == Lifecycle.State.RESUMED
    val report by rememberUpdatedState(onResult)
    val currentMouth by rememberUpdatedState(mouth)
    var web by remember { mutableStateOf<WebView?>(null) }
    var ready by remember { mutableStateOf(false) }
    val context = LocalContext.current
    var failure by remember { mutableStateOf<Int?>(null) }
    AndroidView(
        modifier = modifier,
        factory = { context ->
            WebView(context).apply {
                setBackgroundColor(Color.TRANSPARENT)
                isFocusable = false
                importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                settings.apply {
                    javaScriptEnabled = true
                    allowFileAccess = false
                    allowContentAccess = false
                    blockNetworkLoads = true
                    cacheMode = WebSettings.LOAD_NO_CACHE
                }
                webViewClient = object : ActorResources(context, model) {
                    override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                        failure = R.string.live_actor_process_error
                        return true
                    }
                }
                webChromeClient = object : WebChromeClient() {
                    override fun onReceivedTitle(view: WebView, title: String?) {
                        when {
                            title == "ready" -> ready = true
                            title?.startsWith("failed-") == true -> failure = renderError(title.removePrefix("failed-"))
                            title?.startsWith("clip-") == true ->
                                Toast.makeText(context, R.string.live_actor_clip_error, Toast.LENGTH_SHORT).show()
                        }
                    }
                }
                web = this
                loadUrl(ORIGIN + "index.html")
            }
        },
        onRelease = {
            web = null
            it.webChromeClient = null
            it.destroy()
        }
    )
    LaunchedEffect(ready, failure, resumed) {
        val message = failure
        when {
            message != null -> {
                val version = runCatching { WebView.getCurrentWebViewPackage()?.versionName }.getOrNull()
                val reason = context.getString(message)
                report(if (version.isNullOrBlank()) reason else "$reason · WebView $version")
            }
            ready -> report(null)
            resumed -> {
                delay(25000)
                failure = R.string.live_actor_timeout
            }
        }
    }
    LaunchedEffect(web, resumed, ready, failure) {
        val view = web ?: return@LaunchedEffect
        if (failure != null) return@LaunchedEffect
        if (!resumed) {
            if (ready) view.evaluateJavascript("actor.pause(true)", null)
            view.onPause()
            return@LaunchedEffect
        }
        view.onResume()
        if (!ready) return@LaunchedEffect
        view.evaluateJavascript("actor.pause(false)", null)
        var previous = Float.NaN
        while (true) {
            val value = currentMouth()
            if (value != previous) view.evaluateJavascript("actor.mouth($value)", null)
            previous = value
            delay(33)
        }
    }
    LaunchedEffect(ready, performance, failure) {
        if (ready && failure == null) {
            val (cue, expression, motion, _, action, hold, preview, pinned, listening) = performance
            web?.evaluateJavascript(
                "actor.perform('${cue.name}',$expression,$motion,'${action.name}',$hold,$preview,$pinned,$listening)", null
            )
        }
    }
}
