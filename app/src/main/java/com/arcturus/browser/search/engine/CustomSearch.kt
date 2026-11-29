package com.arcturus.browser.search.engine

import com.arcturus.browser.R

/**
 * A custom search engine.
 */
class CustomSearch(queryUrl: String) : BaseSearchEngine(
    "file:///android_asset/arcturus.png",
    queryUrl,
    R.string.search_engine_custom
)
