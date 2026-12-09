package com.arcturus.browser.html.download

import com.anthonycr.mezzanine.FileStream

/**
 * The store for the downloads view HTML.
 */
@FileStream("src/main/html/downloads.html")
interface DownloadPageReader {

    fun provideHtml(): String

}
