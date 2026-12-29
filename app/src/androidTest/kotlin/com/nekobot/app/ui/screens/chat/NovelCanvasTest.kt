package com.nekobot.app.ui.screens.chat

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class NovelCanvasTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun textureFitsDeviceLimitWithoutReplacingTheOriginal() {
        val file = File.createTempFile("atlas", ".png", compose.activity.cacheDir)
        try {
            val source = Bitmap.createBitmap(128, 64, Bitmap.Config.ARGB_8888)
            source.eraseColor(Color.argb(128, 255, 0, 0))
            file.outputStream().use { source.compress(Bitmap.CompressFormat.PNG, 100, it) }
            source.recycle()
            val original = file.readBytes()
            val reduced = actorTexture(file, 32)
            assertEquals("image/png", reduced.mimeType)
            val bitmap = reduced.data.use { requireNotNull(BitmapFactory.decodeStream(it)) }
            assertEquals(32, bitmap.width)
            assertEquals(16, bitmap.height)
            assertEquals(128, Color.alpha(bitmap.getPixel(0, 0)))
            bitmap.recycle()
            assertArrayEquals(original, actorTexture(file, 128).data.use { it.readBytes() })
            assertArrayEquals(original, file.readBytes())
        } finally {
            file.delete()
        }
    }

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
