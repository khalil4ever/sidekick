package com.sidekick.app.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Sha256VerifierTest {

    @Test
    fun parsesStandardSha256SumFormat() {
        val hash = "a".repeat(64)
        assertEquals(hash, Sha256Verifier.parseExpectedHash("$hash  sidekick.apk\n"))
        assertEquals(hash, Sha256Verifier.parseExpectedHash("  $hash  "))
        assertNull(Sha256Verifier.parseExpectedHash("short_invalid_hash"))
    }

    @Test
    fun verifiesMatchingAndRejectsMismatchedFiles() {
        val tempFile = File.createTempFile("sidekick_test_", ".apk")
        try {
            tempFile.writeText("sidekick-apk-payload")
            val actual = Sha256Verifier.computeSha256(tempFile)
            assertTrue(Sha256Verifier.verify(tempFile, "$actual  sidekick.apk"))
            assertFalse(Sha256Verifier.verify(tempFile, "${"0".repeat(64)}  sidekick.apk"))
        } finally {
            tempFile.delete()
        }
    }
}
