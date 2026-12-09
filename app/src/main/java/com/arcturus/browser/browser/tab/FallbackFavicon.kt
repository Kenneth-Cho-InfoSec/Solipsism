package com.arcturus.browser.browser.tab

import com.arcturus.browser.R
import java.util.Random

/** Stable random no-favicon icon per tab id. */
object FallbackFavicon {
    val icons: IntArray = intArrayOf(
        R.drawable.ic_webpage,
        R.drawable.ic_favicon_globe_alt,
        R.drawable.ic_favicon_web_asset,
        R.drawable.ic_favicon_page,
        R.drawable.ic_favicon_article,
        R.drawable.ic_favicon_link,
    )

    fun forTab(tabId: Int): Int = forSeed(tabId.toString())

    fun forSeed(seed: String): Int {
        val index = Random(seed.hashCode().toLong()).nextInt(icons.size)
        return icons[index]
    }
}
