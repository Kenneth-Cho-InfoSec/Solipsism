package com.arcturus.browser.posttab

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.arcturus.browser.R

/** Actions available in the Peek Sheet header, in their default Windows-style order. */
enum class PeekAction(
    val id: String,
    @DrawableRes val iconRes: Int,
    @StringRes val labelRes: Int,
) {
    MINIMIZE("minimize", R.drawable.ic_peek_minimize, R.string.peek_minimize),
    MAXIMIZE("maximize", R.drawable.ic_peek_maximize, R.string.peek_maximize),
    CLOSE("close", R.drawable.ic_peek_close, R.string.peek_close),
}

/** Serialises and restores the user's preferred Peek Sheet button order. */
object PeekButtonOrder {
    val default: List<PeekAction> = listOf(
        PeekAction.MINIMIZE,
        PeekAction.MAXIMIZE,
        PeekAction.CLOSE,
    )

    fun normalize(actions: List<PeekAction>): List<PeekAction> {
        val unique = actions.distinct()
        return unique + default.filterNot(unique::contains)
    }

    fun parse(raw: String?): List<PeekAction> = normalize(
        raw.orEmpty()
            .split(',')
            .mapNotNull { token -> PeekAction.entries.firstOrNull { it.id == token.trim() } }
    )

    fun encode(actions: List<PeekAction>): String =
        normalize(actions).joinToString(",") { it.id }
}
