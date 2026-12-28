package com.nekobot.app.ui.screens.chat

import android.graphics.Bitmap
import coil.size.Size
import coil.transform.Transformation
import kotlin.math.abs

/** 从角落估计纯色底，只擦除从画框边缘连通的相近像素，保留轮廓内的同色细节。 */
internal object NovelCutout : Transformation {
    override val cacheKey = "novel-cutout-v1"

    override suspend fun transform(input: Bitmap, size: Size): Bitmap {
        val w = input.width
        val h = input.height
        val pixels = IntArray(w * h)
        input.getPixels(pixels, 0, w, 0, 0, w, h)
        if (!clearNovelMatte(pixels, w, h)) return input
        return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
    }
}

internal fun clearNovelMatte(pixels: IntArray, width: Int, height: Int): Boolean {
    fun similar(a: Int, b: Int): Boolean =
        abs((a shr 16 and 255) - (b shr 16 and 255)) <= 32 &&
            abs((a shr 8 and 255) - (b shr 8 and 255)) <= 32 &&
            abs((a and 255) - (b and 255)) <= 32
    val corners = listOf(0, width - 1, pixels.size - width, pixels.lastIndex)
        .map { pixels[it] }.filter { it ushr 24 >= 240 }
    val matte = corners.firstOrNull { c -> corners.count { similar(it, c) } >= 3 } ?: return false
    val queue = IntArray(pixels.size)
    var head = 0
    var tail = 0
    fun visit(i: Int) {
        val pixel = pixels[i]
        if (pixel ushr 24 == 0 || !similar(pixel, matte)) return
        pixels[i] = 0
        queue[tail++] = i
    }
    for (x in 0 until width) {
        visit(x)
        visit(pixels.size - width + x)
    }
    for (y in 0 until height) {
        visit(y * width)
        visit(y * width + width - 1)
    }
    while (head < tail) {
        val i = queue[head++]
        if (i % width != 0) visit(i - 1)
        if (i % width != width - 1) visit(i + 1)
        if (i >= width) visit(i - width)
        if (i < pixels.size - width) visit(i + width)
    }
    return true
}
