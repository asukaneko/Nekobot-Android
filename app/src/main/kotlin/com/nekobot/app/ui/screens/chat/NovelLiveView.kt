package com.nekobot.app.ui.screens.chat

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.webkit.*
import android.widget.Toast
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.nekobot.app.R
import com.nekobot.app.data.local.NovelLiveModel
import kotlinx.coroutines.delay

private const val ORIGIN = "https://appassets.androidplatform.net/"

private open class ActorResources(private val context: Context, private val model: NovelLiveModel) : WebViewClient() {
    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true

    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse {
        val path = request.url.toString().removePrefix(ORIGIN)
        val index = path.substringAfter('/').toIntOrNull() ?: -1
        return runCatching {
            val type = path.substringBefore('/')
            val mime = when (type) {
                "index.html" -> "text/html"
                "purismcore.js", "draw.js", "actor.js" -> "application/javascript"
                "moc" -> "application/octet-stream"
                "texture" -> "image/" + model.textures[index].extension.lowercase().replace("jpg", "jpeg")
                else -> "application/json"
            }
            val stream = when (type) {
                "index.html", "purismcore.js", "draw.js", "actor.js" -> context.assets.open("novel/$type")
                "config" -> JsonObject().apply {
                    addProperty("textures", model.textures.size)
                    add("idles", JsonArray().apply { model.idles.forEach { add(it) } })
                    add("lips", JsonArray().apply { model.lips.forEach { add(it) } })
                    add("eyes", JsonArray().apply { model.eyes.forEach { add(it) } })
                }.toString().byteInputStream()
                "moc" -> model.moc.inputStream()
                "texture" -> model.textures[index].inputStream()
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
    mouth: () -> Float, onLoaded: (Boolean) -> Unit
) {
    val resumed = LocalLifecycleOwner.current.lifecycle.currentStateAsState().value == Lifecycle.State.RESUMED
    val report by rememberUpdatedState(onLoaded)
    val currentMouth by rememberUpdatedState(mouth)
    var web by remember { mutableStateOf<WebView?>(null) }
    var ready by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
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
                        failed = true
                        return true
                    }
                }
                webChromeClient = object : WebChromeClient() {
                    override fun onReceivedTitle(view: WebView, title: String?) {
                        when {
                            title == "ready" -> ready = true
                            title == "failed" -> failed = true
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
    LaunchedEffect(ready, failed, resumed) {
        when {
            failed -> report(false)
            ready -> report(true)
            resumed -> {
                delay(25000)
                report(false)
            }
        }
    }
    LaunchedEffect(web, resumed, ready, failed) {
        val view = web ?: return@LaunchedEffect
        if (failed) return@LaunchedEffect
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
    LaunchedEffect(ready, performance, failed) {
        if (ready && !failed) {
            val (cue, expression, motion, _, action, hold, preview, pinned, listening) = performance
            web?.evaluateJavascript(
                "actor.perform('${cue.name}',$expression,$motion,'${action.name}',$hold,$preview,$pinned,$listening)", null
            )
        }
    }
}
