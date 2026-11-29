package com.arcturus.browser.screenshot

import android.graphics.Bitmap
import android.graphics.Canvas
import android.webkit.WebView
import kotlin.math.min

/**
 * Pixelation redaction and full-page WebView capture helpers for Screenshot Studio.
 */
object ScreenshotRedactor {

    fun pixelateRegion(
        pixels: IntArray,
        width: Int,
        height: Int,
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
        blockSize: Int = 18,
    ) {
        if (width <= 0 || height <= 0 || pixels.size < width * height) return
        val bs = blockSize.coerceAtLeast(2)
        val cLeft = left.coerceIn(0, width)
        val cTop = top.coerceIn(0, height)
        val cRight = right.coerceIn(0, width)
        val cBottom = bottom.coerceIn(0, height)
        if (cRight <= cLeft || cBottom <= cTop) return

        var y = cTop
        while (y < cBottom) {
            val yEnd = min(y + bs, cBottom)
            var x = cLeft
            while (x < cRight) {
                val xEnd = min(x + bs, cRight)
                var sumA = 0L
                var sumR = 0L
                var sumG = 0L
                var sumB = 0L
                var count = 0L
                for (py in y until yEnd) {
                    val rowOffset = py * width
                    for (px in x until xEnd) {
                        val c = pixels[rowOffset + px]
                        sumA += (c ushr 24) and 0xFF
                        sumR += (c ushr 16) and 0xFF
                        sumG += (c ushr 8) and 0xFF
                        sumB += c and 0xFF
                        count++
                    }
                }
                if (count > 0) {
                    val avg = ((sumA / count).toInt() shl 24) or
                        ((sumR / count).toInt() shl 16) or
                        ((sumG / count).toInt() shl 8) or
                        (sumB / count).toInt()
                    for (py in y until yEnd) {
                        val rowOffset = py * width
                        for (px in x until xEnd) {
                            pixels[rowOffset + px] = avg
                        }
                    }
                }
                x = xEnd
            }
            y = yEnd
        }
    }

    fun redactBitmap(
        source: Bitmap,
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
        blockSize: Int = 18,
    ): Bitmap {
        val mutable = source.copy(Bitmap.Config.ARGB_8888, true)
        val w = mutable.width
        val h = mutable.height
        val pixels = IntArray(w * h)
        mutable.getPixels(pixels, 0, w, 0, 0, w, h)
        pixelateRegion(pixels, w, h, left, top, right, bottom, blockSize)
        mutable.setPixels(pixels, 0, w, 0, 0, w, h)
        return mutable
    }

    fun captureFullPageWebView(webView: WebView, maxHeightPx: Int = 4096): Bitmap? {
        val width = webView.width
        if (width <= 0) return null
        val contentHeightPx = (webView.contentHeight * webView.resources.displayMetrics.density).toInt()
            .coerceAtLeast(webView.height)
            .coerceAtMost(maxHeightPx)
        if (contentHeightPx <= 0) return null
        val bitmap = Bitmap.createBitmap(width, contentHeightPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        webView.draw(canvas)
        return bitmap
    }
}
