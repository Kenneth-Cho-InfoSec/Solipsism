package com.arcturus.browser.vault

import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

data class BookmarkSnapshot(
    val url: String,
    val title: String,
    val folder: String,
)

data class UserScriptSnapshot(
    val source: String,
    val enabled: Boolean,
)

data class ProfileSnapshot(
    val exportedAtEpochMs: Long,
    val bookmarks: List<BookmarkSnapshot>,
    val spacesJson: String,
    val siteShieldsJson: String,
    val customFilters: List<String>,
    val userScripts: List<UserScriptSnapshot>,
    val audioPreset: String,
    val audioEffectsEnabled: Boolean,
    val audioCustomEqEnabled: Boolean,
    val audioEqBands: List<Int>,
    val themePresetJson: String,
)

data class ProfileSnapshotSections(
    val bookmarks: Boolean = true,
    val spaces: Boolean = true,
    val siteShields: Boolean = true,
    val customFilters: Boolean = true,
    val userScripts: Boolean = true,
    val audio: Boolean = true,
    val theme: Boolean = true,
)

/**
 * Encrypts and serializes full local browser profile snapshots using PBKDF2-HMAC-SHA256
 * and AES-256-GCM with pure-Kotlin hex encoding so it runs identically on Android and JVM tests.
 */
object ProfileSnapshotCodec {

    private const val FORMAT = "arcturus-snapshot-v1"
    private const val PBKDF2_ALGORITHM = "PBKDF2WithHmacSHA256"
    private const val PBKDF2_ITERATIONS = 120_000
    private const val KEY_BITS = 256
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val GCM_TAG_BITS = 128
    private const val MIN_PASSPHRASE_LENGTH = 4

    fun encrypt(snapshot: ProfileSnapshot, passphrase: CharArray): ByteArray {
        require(passphrase.size >= MIN_PASSPHRASE_LENGTH) {
            "Passphrase must be at least $MIN_PASSPHRASE_LENGTH characters"
        }
        val random = SecureRandom()
        val salt = ByteArray(SALT_BYTES).also(random::nextBytes)
        val iv = ByteArray(IV_BYTES).also(random::nextBytes)
        val key = deriveKey(passphrase, salt)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        val plaintext = toJson(snapshot).toByteArray(Charsets.UTF_8)
        val ciphertext = cipher.doFinal(plaintext)

        val envelope = JSONObject()
            .put("format", FORMAT)
            .put("iterations", PBKDF2_ITERATIONS)
            .put("salt", toHex(salt))
            .put("iv", toHex(iv))
            .put("ciphertext", toHex(ciphertext))
        return envelope.toString().toByteArray(Charsets.UTF_8)
    }

    fun decrypt(bytes: ByteArray, passphrase: CharArray): ProfileSnapshot {
        require(passphrase.size >= MIN_PASSPHRASE_LENGTH) {
            "Passphrase must be at least $MIN_PASSPHRASE_LENGTH characters"
        }
        val envelope = JSONObject(bytes.toString(Charsets.UTF_8))
        require(envelope.optString("format") == FORMAT) { "Unsupported snapshot format" }
        val iterations = envelope.optInt("iterations", PBKDF2_ITERATIONS).coerceAtLeast(10_000)
        val salt = fromHex(envelope.getString("salt"))
        val iv = fromHex(envelope.getString("iv"))
        val ciphertext = fromHex(envelope.getString("ciphertext"))
        val key = deriveKey(passphrase, salt, iterations)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        val plaintext = cipher.doFinal(ciphertext)
        return fromJson(plaintext.toString(Charsets.UTF_8))
    }

    fun toJson(snapshot: ProfileSnapshot): String {
        val bookmarksArray = JSONArray()
        snapshot.bookmarks.forEach { b ->
            bookmarksArray.put(
                JSONObject()
                    .put("url", b.url)
                    .put("title", b.title)
                    .put("folder", b.folder),
            )
        }
        val filtersArray = JSONArray().apply { snapshot.customFilters.forEach(::put) }
        val scriptsArray = JSONArray()
        snapshot.userScripts.forEach { s ->
            scriptsArray.put(
                JSONObject()
                    .put("source", s.source)
                    .put("enabled", s.enabled),
            )
        }
        val bandsArray = JSONArray().apply { snapshot.audioEqBands.forEach(::put) }
        return JSONObject()
            .put("exportedAtEpochMs", snapshot.exportedAtEpochMs)
            .put("bookmarks", bookmarksArray)
            .put("spacesJson", snapshot.spacesJson)
            .put("siteShieldsJson", snapshot.siteShieldsJson)
            .put("customFilters", filtersArray)
            .put("userScripts", scriptsArray)
            .put("audioPreset", snapshot.audioPreset)
            .put("audioEffectsEnabled", snapshot.audioEffectsEnabled)
            .put("audioCustomEqEnabled", snapshot.audioCustomEqEnabled)
            .put("audioEqBands", bandsArray)
            .put("themePresetJson", snapshot.themePresetJson)
            .toString()
    }

    fun fromJson(json: String): ProfileSnapshot {
        val root = JSONObject(json)
        val bookmarksArr = root.optJSONArray("bookmarks") ?: JSONArray()
        val bookmarks = buildList {
            for (i in 0 until bookmarksArr.length()) {
                val obj = bookmarksArr.optJSONObject(i) ?: continue
                val url = obj.optString("url")
                if (url.isBlank()) continue
                add(
                    BookmarkSnapshot(
                        url = url,
                        title = obj.optString("title"),
                        folder = obj.optString("folder"),
                    ),
                )
            }
        }
        val filtersArr = root.optJSONArray("customFilters") ?: JSONArray()
        val customFilters = buildList {
            for (i in 0 until filtersArr.length()) {
                val line = filtersArr.optString(i)
                if (line.isNotBlank()) add(line)
            }
        }
        val scriptsArr = root.optJSONArray("userScripts") ?: JSONArray()
        val userScripts = buildList {
            for (i in 0 until scriptsArr.length()) {
                val obj = scriptsArr.optJSONObject(i) ?: continue
                val source = obj.optString("source")
                if (source.isBlank()) continue
                add(UserScriptSnapshot(source = source, enabled = obj.optBoolean("enabled", true)))
            }
        }
        val bandsArr = root.optJSONArray("audioEqBands") ?: JSONArray()
        val bands = buildList {
            for (i in 0 until bandsArr.length()) {
                add(bandsArr.optInt(i, 0))
            }
        }
        return ProfileSnapshot(
            exportedAtEpochMs = root.optLong("exportedAtEpochMs", 0L),
            bookmarks = bookmarks,
            spacesJson = root.optString("spacesJson", "[]"),
            siteShieldsJson = root.optString("siteShieldsJson", "{}"),
            customFilters = customFilters,
            userScripts = userScripts,
            audioPreset = root.optString("audioPreset", "FLAT"),
            audioEffectsEnabled = root.optBoolean("audioEffectsEnabled", false),
            audioCustomEqEnabled = root.optBoolean("audioCustomEqEnabled", false),
            audioEqBands = bands,
            themePresetJson = root.optString("themePresetJson", ""),
        )
    }

    private fun deriveKey(
        passphrase: CharArray,
        salt: ByteArray,
        iterations: Int = PBKDF2_ITERATIONS,
    ): SecretKeySpec {
        val factory = SecretKeyFactory.getInstance(PBKDF2_ALGORITHM)
        val spec = PBEKeySpec(passphrase, salt, iterations, KEY_BITS)
        val encoded = factory.generateSecret(spec).encoded
        return SecretKeySpec(encoded, "AES")
    }

    private fun toHex(bytes: ByteArray): String = buildString(bytes.size * 2) {
        bytes.forEach { b ->
            val v = b.toInt() and 0xFF
            append(HEX_CHARS[v ushr 4])
            append(HEX_CHARS[v and 0x0F])
        }
    }

    private fun fromHex(hex: String): ByteArray {
        require(hex.length % 2 == 0) { "Invalid hex length" }
        val out = ByteArray(hex.length / 2)
        for (i in out.indices) {
            val hi = Character.digit(hex[i * 2], 16)
            val lo = Character.digit(hex[i * 2 + 1], 16)
            require(hi >= 0 && lo >= 0) { "Invalid hex character" }
            out[i] = ((hi shl 4) or lo).toByte()
        }
        return out
    }

    private const val HEX_CHARS = "0123456789abcdef"
}
