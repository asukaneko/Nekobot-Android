package com.nekobot.app.ui.screens.chat

import android.annotation.SuppressLint
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import java.util.concurrent.atomic.AtomicBoolean
import org.junit.Rule
import org.junit.Test

class NovelCanvasTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @SuppressLint("SetJavaScriptEnabled")
    @Test fun canvasCoversWebViewEvenWhenDocumentHasNoIntrinsicHeight() {
        // 即使模型加载成功，弹窗内的百分比高度仍可能为零。直接检查可见画布的布局。
        val html = compose.activity.assets.open("novel/index.html").bufferedReader().use {
            it.readText().substringBefore("<script")
        }
        val renderer = compose.activity.assets.open("novel/draw.js").bufferedReader().use { it.readText() }
        val visible = AtomicBoolean()
        compose.setContent {
            Dialog(onDismissRequest = {}) {
                AndroidView(modifier = Modifier.fillMaxSize(), factory = { context ->
                    WebView(context).apply {
                        settings.javaScriptEnabled = true
                        settings.blockNetworkLoads = true
                        webViewClient = object : WebViewClient() {
                            override fun onPageFinished(view: WebView, url: String) {
                                view.evaluateJavascript(renderer + "\n" + """
                                    (() => {
                                        const rect = document.querySelector("canvas").getBoundingClientRect();
                                        return innerHeight > 0 && rect.height >= innerHeight - 1 &&
                                            innerWidth > 0 && rect.width >= innerWidth - 1;
                                    })()
                                """.trimIndent()) { visible.set(it == "true") }
                            }
                        }
                        loadDataWithBaseURL(null, html, "text/html", "UTF-8", null)
                    }
                }, onRelease = { it.destroy() })
            }
        }
        compose.waitUntil(15000) { visible.get() }
    }
}
