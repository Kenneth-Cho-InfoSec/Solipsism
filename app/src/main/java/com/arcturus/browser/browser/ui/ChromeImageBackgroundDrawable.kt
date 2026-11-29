package com.arcturus.browser.browser.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import androidx.annotation.ColorInt
import kotlin.math.max

data class CenterCropTransform(
    val scale: Float,
    val dx: Float,
    val dy: Float,
)

fun computeCenterCropTransform(
    srcWidth: Int,
    srcHeight: Int,
    dstWidth: Int,
    dstHeight: Int,
): CenterCropTransform {
    if (srcWidth <= 0 || srcHeight <= 0 || dstWidth <= 0 || dstHeight <= 0) {
        return CenterCropTransform(1f, 0f, 0f)
    }
    val scale = max(dstWidth.toFloat() / srcWidth.toFloat(), dstHeight.toFloat() / srcHeight.toFloat())
    val dx = (dstWidth - srcWidth * scale) * 0.5f
    val dy = (dstHeight - srcHeight * scale) * 0.5f
    return CenterCropTransform(scale, dx, dy)
}

/**
 * Rounded background drawable that renders a center-cropped bitmap at configurable opacity
 * over a solid theme base fill, with an optional crisp accent/hairline border.
 */
class ChromeImageBackgroundDrawable(
    private val bitmap: Bitmap,
    @ColorInt private val baseFillColor: Int,
    @ColorInt private val strokeColor: Int?,
    private val cornerRadiusPx: Float,
    imageOpacityPercent: Int,
    private val strokeWidthPx: Int = 2,
) : Drawable() {

    private val clampedOpacity = imageOpacityPercent.coerceIn(0, 100)
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = baseFillColor
    }
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
        alpha = (clampedOpacity * 255) / 100
    }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = strokeColor ?: 0
        strokeWidth = strokeWidthPx.coerceAtLeast(1).toFloat()
    }
    private val clipPath = Path()
    private val rectF = RectF()
    private val drawMatrix = Matrix()

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.isEmpty) return
        val radius = cornerRadiusPx.coerceAtLeast(0f)
        rectF.set(b)

        canvas.drawRoundRect(rectF, radius, radius, fillPaint)

        if (!bitmap.isRecycled && clampedOpacity > 0) {
            clipPath.reset()
            clipPath.addRoundRect(rectF, radius, radius, Path.Direction.CW)
            val saveCount = canvas.save()
            canvas.clipPath(clipPath)
            val transform = computeCenterCropTransform(
                srcWidth = bitmap.width,
                srcHeight = bitmap.height,
                dstWidth = b.width(),
                dstHeight = b.height(),
            )
            drawMatrix.reset()
            drawMatrix.setScale(transform.scale, transform.scale)
            drawMatrix.postTranslate(b.left + transform.dx, b.top + transform.dy)
            canvas.drawBitmap(bitmap, drawMatrix, bitmapPaint)
            canvas.restoreToCount(saveCount)
        }

        if (strokeColor != null && strokeWidthPx > 0) {
            val inset = strokePaint.strokeWidth * 0.5f
            rectF.inset(inset, inset)
            canvas.drawRoundRect(rectF, (radius - inset).coerceAtLeast(0f), (radius - inset).coerceAtLeast(0f), strokePaint)
        }
    }

    override fun setAlpha(alpha: Int) {
        fillPaint.alpha = alpha
        bitmapPaint.alpha = (clampedOpacity * alpha) / 100
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        bitmapPaint.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
