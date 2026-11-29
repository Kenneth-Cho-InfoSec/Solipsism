package com.arcturus.browser.search.engine

import com.arcturus.browser.R

/**
 * The Ask search engine.
 */
class AskSearch : BaseSearchEngine(
    "file:///android_asset/ask.png",
    "https://www.ask.com/web?qsrc=0&o=0&l=dir&qo=ArcturusBrowser&q=",
    R.string.search_engine_ask
)
