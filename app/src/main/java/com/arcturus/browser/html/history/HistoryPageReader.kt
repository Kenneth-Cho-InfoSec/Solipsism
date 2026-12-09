package com.arcturus.browser.html.history

import com.anthonycr.mezzanine.FileStream

/**
 * The store for the history view HTML.
 */
@FileStream("src/main/html/history.html")
interface HistoryPageReader {

    fun provideHtml(): String

}
