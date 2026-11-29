package com.arcturus.browser.adblock.util.hash

import java.io.InputStream
import java.security.MessageDigest
import java.util.Locale

/**
 * Compute and return the MD5 hash of the [InputStream].
 */
fun InputStream.computeMD5(): String = try {
    use { stream ->
        val buffer = ByteArray(1024)
        val md5Hash = MessageDigest.getInstance("MD5")
        var numRead: Int
        while (stream.read(buffer).also { numRead = it } != -1) {
            if (numRead > 0) {
                md5Hash.update(buffer, 0, numRead)
            }
        }
        md5Hash.digest().joinToString("") { "%02X".format(Locale.ROOT, it) }
    }
} catch (t: Throwable) {
    ""
}
