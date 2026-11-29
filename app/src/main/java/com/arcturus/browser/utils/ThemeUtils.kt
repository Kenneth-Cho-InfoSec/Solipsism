package com.arcturus.browser.utils

import android.content.Context
import android.content.res.TypedArray
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import androidx.annotation.AttrRes
import androidx.annotation.ColorInt
import androidx.annotation.DrawableRes
import androidx.core.content.ContextCompat
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.toBitmap
import com.arcturus.browser.R

object ThemeUtils {

    /**
     * Gets the primary color of the current theme.
     */
    @JvmStatic
    @ColorInt
    fun getPrimaryColor(context: Context): Int = getColor(context, R.attr.colorPrimary)

    /**
     * Gets the primary dark color of the current theme.
     */
    @JvmStatic
    @ColorInt
    fun getPrimaryColorDark(context: Context): Int = getColor(context, R.attr.colorPrimaryDark)

    /**
     * Gets the accent color of the current theme.
     */
    @JvmStatic
    @ColorInt
    fun getAccentColor(context: Context): Int = getColor(context, R.attr.colorAccent)

    /**
     * Gets the color of the status bar as set in styles for the current theme.
     */
    @JvmStatic
    @ColorInt
    fun getStatusBarColor(context: Context): Int = getColor(context, R.attr.colorPrimaryDark)

    /**
     * Gets the color attribute from the current theme.
     */
    @JvmStatic
    @ColorInt
    fun getColor(context: Context, @AttrRes resource: Int): Int {
        val a: TypedArray = context.obtainStyledAttributes(intArrayOf(resource))
        return try {
            a.getColor(0, 0)
        } finally {
            a.recycle()
        }
    }

    @JvmStatic
    fun getBitmapFromVectorDrawable(context: Context, drawableId: Int): Bitmap =
        checkNotNull(ContextCompat.getDrawable(context, drawableId)).toBitmap()

    /**
     * Gets the icon with an applied color filter for the correct theme.
     */
    @JvmStatic
    fun createThemedBitmap(context: Context, @DrawableRes res: Int, dark: Boolean): Bitmap {
        val color = ContextCompat.getColor(
            context,
            if (dark) R.color.icon_dark_theme else R.color.icon_light_theme
        )
        return createThemedBitmap(context, res, color)
    }

    @JvmStatic
    fun createThemedBitmap(context: Context, @DrawableRes res: Int, @ColorInt color: Int): Bitmap {
        val sourceBitmap = getBitmapFromVectorDrawable(context, res)
        val resultBitmap = createBitmap(
            sourceBitmap.width,
            sourceBitmap.height,
            Bitmap.Config.ARGB_8888
        )
        val paint = Paint().apply {
            colorFilter = PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN)
        }
        val canvas = Canvas(resultBitmap)
        canvas.drawBitmap(sourceBitmap, 0f, 0f, paint)
        sourceBitmap.recycle()
        return resultBitmap
    }

    /**
     * Gets the edit text text color for the current theme.
     */
    @JvmStatic
    @ColorInt
    fun getTextColor(context: Context): Int = getColor(context, android.R.attr.editTextColor)
}
