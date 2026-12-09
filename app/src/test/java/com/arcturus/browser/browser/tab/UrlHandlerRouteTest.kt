package com.arcturus.browser.browser.tab

import com.arcturus.browser.browser.tab.UrlHandler.Companion.ArcturusRoute
import org.assertj.core.api.Assertions.assertThat
import org.junit.Test

class UrlHandlerRouteTest {

    @Test
    fun `history routes`() {
        assertThat(UrlHandler.routeFor("arcturus://remove-history/https%3A%2F%2Fexample.com"))
            .isEqualTo(ArcturusRoute.REMOVE_HISTORY_ENTRY)
        assertThat(UrlHandler.routeFor("arcturus://clear-history")).isEqualTo(ArcturusRoute.CLEAR_HISTORY)
        assertThat(UrlHandler.routeFor("arcturus://decoy-mode")).isEqualTo(ArcturusRoute.HISTORY_DECOY_MODE)
    }

    @Test
    fun `downloads routes`() {
        assertThat(UrlHandler.routeFor("arcturus://clear-download-history")).isEqualTo(ArcturusRoute.CLEAR_DOWNLOADS)
        assertThat(UrlHandler.routeFor("arcturus://download-decoy-mode"))
            .isEqualTo(ArcturusRoute.DOWNLOADS_DECOY_MODE)
        assertThat(UrlHandler.routeFor("arcturus://decoy-download/3")).isEqualTo(ArcturusRoute.DECOY_DOWNLOAD)
    }

    @Test
    fun `non-arcturus urls have no route`() {
        assertThat(UrlHandler.routeFor("https://example.com")).isEqualTo(ArcturusRoute.NONE)
        assertThat(UrlHandler.routeFor("arcturus://clear-history/extra")).isEqualTo(ArcturusRoute.NONE)
        assertThat(UrlHandler.routeFor("")).isEqualTo(ArcturusRoute.NONE)
    }
}
