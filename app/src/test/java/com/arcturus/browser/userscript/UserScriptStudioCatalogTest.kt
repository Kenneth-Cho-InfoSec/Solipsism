package com.arcturus.browser.userscript

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UserScriptStudioCatalogTest {

    @Test
    fun `all built-in studio templates parse cleanly and are unprivileged`() {
        assertEquals(5, UserScriptStudioCatalog.TEMPLATES.size)
        UserScriptStudioCatalog.TEMPLATES.forEach { template ->
            val metadata = UserScriptMetadataParser.parse(template.source)
            assertNotNull("Template ${template.id} failed to parse", metadata)
            assertTrue("Template ${template.id} must be unprivileged", metadata!!.isUnprivileged)
            assertTrue("Template ${template.id} must have @match", metadata.matches.isNotEmpty())
        }
    }

    @Test
    fun `buildPromotedScript and buildCssModScript match target host`() {
        val jsMod = UserScriptStudioCatalog.buildPromotedScript("My Mod", "example.com", "console.log('hi');")
        val jsMeta = UserScriptMetadataParser.parse(jsMod)!!
        assertTrue(UserScriptUrlMatcher.matches(jsMeta, "https://example.com/page"))

        val cssMod = UserScriptStudioCatalog.buildCssModScript("Hide Banner", "example.com", ".banner", "display:none;")
        val cssMeta = UserScriptMetadataParser.parse(cssMod)!!
        assertTrue(UserScriptUrlMatcher.matches(cssMeta, "https://example.com/"))
    }
}
