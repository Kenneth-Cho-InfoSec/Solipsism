package com.arcturus.browser.adblock

import org.assertj.core.api.Assertions.assertThat
import org.junit.Test

class UBlockOriginFilterListTest {

    @Test
    fun `domain rules block matching host and subdomains`() {
        val filterList = UBlockOriginFilterList.parse(sequenceOf("||doubleclick.net^"))

        assertThat(filterList.shouldBlock("https://doubleclick.net/ad.js")).isTrue()
        assertThat(filterList.shouldBlock("https://secure.doubleclick.net/ad.js")).isTrue()
        assertThat(filterList.shouldBlock("https://example.com/ad.js")).isFalse()
    }

    @Test
    fun `exception rules override block rules`() {
        val filterList = UBlockOriginFilterList.parse(
            sequenceOf(
                "||example.com^",
                "@@||allowed.example.com^"
            )
        )

        assertThat(filterList.shouldBlock("https://example.com/ads/script.js")).isTrue()
        assertThat(filterList.shouldBlock("https://allowed.example.com/ads/script.js")).isFalse()
    }

    @Test
    fun `wildcard rules block matching request paths`() {
        val filterList = UBlockOriginFilterList.parse(sequenceOf("*://*/tracking/*"))

        assertThat(filterList.shouldBlock("https://example.com/tracking/pixel.gif")).isTrue()
        assertThat(filterList.shouldBlock("https://example.com/assets/pixel.gif")).isFalse()
    }

    @Test
    fun `wildcard rules with query strings compile and match`() {
        val filterList = UBlockOriginFilterList.parse(sequenceOf("?zoneId=*&sponsor"))

        assertThat(filterList.shouldBlock("https://example.com/ad?zoneId=123&sponsor=true")).isTrue()
        assertThat(filterList.shouldBlock("https://example.com/page")).isFalse()
    }

    @Test
    fun `youtube rules block ad-tagged googlevideo requests only on youtube pages`() {
        val pageUrl = "https://m.youtube.com/watch?v=test"
        val adRequest = "https://rr1---sn.googlevideo.com/videoplayback?id=1&oad=1&ctier=A"
        val videoRequest = "https://rr1---sn.googlevideo.com/videoplayback?id=1&mime=video/mp4"

        assertThat(UBlockOriginYoutubeRules.shouldBlock(pageUrl, adRequest)).isTrue()
        assertThat(UBlockOriginYoutubeRules.shouldBlock(pageUrl, videoRequest)).isFalse()
        assertThat(UBlockOriginYoutubeRules.shouldBlock("https://example.com", adRequest)).isFalse()
    }

    @Test
    fun `match-all exception rules are ignored`() {
        val filterList = UBlockOriginFilterList.parse(
            sequenceOf(
                "||ads.example.com^",
                "@@*\$ghide,domain=example.com",
                "@@*\$media,domain=example.org"
            )
        )

        assertThat(filterList.shouldBlock("https://ads.example.com/banner.js")).isTrue()
        assertThat(filterList.shouldBlock("https://example.com/banner.js")).isFalse()
    }

    @Test
    fun `youtube rules block youtube ad telemetry and pagead requests`() {
        val pageUrl = "https://www.youtube.com/watch?v=test"

        assertThat(
            UBlockOriginYoutubeRules.shouldBlock(
                pageUrl,
                "https://www.youtube.com/api/stats/ads?ver=2"
            )
        ).isTrue()
        assertThat(
            UBlockOriginYoutubeRules.shouldBlock(
                pageUrl,
                "https://youtubei.googleapis.com/youtubei/v1/player/ad_break?key=test"
            )
        ).isTrue()
    }

    @Test
    fun `domain-scoped path rules do not block google search globally`() {
        val filterList = UBlockOriginFilterList.parse(
            sequenceOf(
                "||google.com/adsense/domains/caf.js\$script,domain=jestrudo.pl",
                "||googleapis.com/discovery/\$xhr,domain=extremereportbot.com"
            )
        )

        assertThat(filterList.shouldBlock("https://www.google.com/", "https://www.google.com/")).isFalse()
        assertThat(filterList.shouldBlock("https://www.google.com/search?q=arcturus", "https://www.google.com/")).isFalse()
        assertThat(filterList.shouldBlock("https://google.com/adsense/domains/caf.js", "https://www.google.com/")).isFalse()
        assertThat(filterList.shouldBlock("https://fonts.googleapis.com/css2?family=Roboto", "https://www.google.com/")).isFalse()
        assertThat(filterList.shouldBlock("https://google.com/adsense/domains/caf.js", "https://jestrudo.pl/")).isTrue()
    }

    @Test
    fun `bundled ublock filter asset does not block google domains`() {
        val assetFile = java.io.File("src/main/assets/ublock_origin_filters.txt")
            .takeIf { it.isFile }
            ?: java.io.File("app/src/main/assets/ublock_origin_filters.txt")
        if (!assetFile.isFile) return
        val filterList = assetFile.bufferedReader().useLines { UBlockOriginFilterList.parse(it) }

        assertThat(filterList.shouldBlock("https://www.google.com/", "https://www.google.com/")).isFalse()
        assertThat(filterList.shouldBlock("https://www.google.com/search?q=test", "https://www.google.com/")).isFalse()
        assertThat(filterList.shouldBlock("https://mail.google.com/", "https://mail.google.com/")).isFalse()
        assertThat(filterList.shouldBlock("https://www.gstatic.com/og/_/js/k=og.qtm.en_US.js", "https://www.google.com/")).isFalse()
        assertThat(filterList.shouldBlock("https://fonts.googleapis.com/css2?family=Roboto", "https://www.google.com/")).isFalse()
        assertThat(filterList.shouldBlock("https://doubleclick.net/ad.js", "https://example.com/")).isTrue()
    }
}
