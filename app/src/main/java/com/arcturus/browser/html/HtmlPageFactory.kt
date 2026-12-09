package com.arcturus.browser.html

import android.app.Application
import io.reactivex.rxjava3.core.Single
import java.io.File

/** The single home for generated HTML pages (history/downloads/bookmarks). */
fun generatedHtmlFile(application: Application, filename: String): File {
    val generatedHtml = File(application.filesDir, "generated-html")
    generatedHtml.mkdirs()
    return File(generatedHtml, filename)
}

/**
 * A factory that builds an HTML page.
 */
interface HtmlPageFactory {

    /**
     * Build the HTML page and emit the URL.
     */
    fun buildPage(): Single<String>

}
