package com.arcturus.browser.ssl

import com.arcturus.browser.R
import com.arcturus.browser.utils.DrawableUtils
import android.content.Context
import android.graphics.drawable.Drawable
import androidx.core.graphics.drawable.toDrawable

/**
 * Creates the proper [Drawable] to represent the [SslState].
 */
fun Context.createSslDrawableForState(sslState: SslState): Drawable? = when (sslState) {
    is SslState.None -> null
    is SslState.Valid -> R.drawable.ic_secured
    is SslState.Invalid -> R.drawable.ic_unsecured
}?.let { DrawableUtils.createImageInsetInRoundedSquare(this, it).toDrawable(resources) }
