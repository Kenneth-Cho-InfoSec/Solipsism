package com.arcturus.browser.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DownloadInspectorTest {

    @Test
    fun `computeSha256 matches known digest`() {
        val temp = File.createTempFile("arcturus-hash", ".txt")
        try {
            temp.writeText("arcturus")
            val expected = java.security.MessageDigest.getInstance("SHA-256")
                .digest("arcturus".toByteArray())
                .joinToString("") { "%02x".format(it) }
            assertEquals(expected, DownloadInspector.computeSha256(temp))
        } finally {
            temp.delete()
        }
    }

    @Test
    fun `analyzeMetadata flags dangerous double extension and http`() {
        val flags = DownloadInspector.analyzeMetadata(
            fileName = "invoice.pdf.apk",
            url = "http://example.com/invoice.pdf.apk",
            mimeType = "application/pdf",
            sizeBytes = 1024L,
        )
        assertTrue(flags.any { it.contains(".apk") })
        assertTrue(flags.any { it.contains("Double file extension") })
        assertTrue(flags.any { it.contains("unencrypted HTTP") })
    }
}
