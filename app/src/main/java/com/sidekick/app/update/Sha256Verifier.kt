package com.sidekick.app.update

import java.io.File
import java.io.InputStream
import java.security.MessageDigest

/**
 * Parses standard .sha256 files (`<64-hex>  filename.apk` or plain `<64-hex>`)
 * and verifies downloaded APKs against the expected SHA-256 digest.
 */
object Sha256Verifier {

    private val hexRegex = Regex("^[0-9a-fA-F]{64}$")

    fun parseExpectedHash(sha256FileContent: String): String? {
        val firstToken = sha256FileContent
            .lineSequence()
            .map { it.trim() }
            .firstOrNull { it.isNotEmpty() && !it.startsWith("#") }
            ?.split(Regex("\\s+"))
            ?.firstOrNull()
            ?: return null

        return if (hexRegex.matches(firstToken)) firstToken.lowercase() else null
    }

    fun computeSha256(file: File): String {
        return file.inputStream().use { computeSha256(it) }
    }

    fun computeSha256(input: InputStream): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(8 * 1024)
        var read = input.read(buffer)
        while (read >= 0) {
            if (read > 0) {
                digest.update(buffer, 0, read)
            }
            read = input.read(buffer)
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun verify(file: File, expectedHashContent: String): Boolean {
        val expected = parseExpectedHash(expectedHashContent) ?: return false
        val actual = computeSha256(file)
        return actual.equals(expected, ignoreCase = true)
    }
}
