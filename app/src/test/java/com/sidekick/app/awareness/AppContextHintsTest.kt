package com.sidekick.app.awareness

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppContextHintsTest {

    @Test
    fun whatsappAndMessengerHintDraftRepliesInTone() {
        val wa = AppContextHints.hintFor("com.whatsapp")
        val messenger = AppContextHints.hintFor("com.facebook.orca")
        assertNotNull(wa)
        assertNotNull(messenger)
        assertTrue(wa!!.hintText.contains("reply", ignoreCase = true))
        assertTrue(messenger!!.hintText.contains("reply", ignoreCase = true))
    }

    @Test
    fun facebookAndInstagramHintPostsCommentsSettings() {
        val fb = AppContextHints.hintFor("com.facebook.katana")
        val ig = AppContextHints.hintFor("com.instagram.android")
        assertNotNull(fb)
        assertNotNull(ig)
        assertTrue(fb!!.hintText.contains("posts", ignoreCase = true))
        assertTrue(ig!!.hintText.contains("comments", ignoreCase = true))
    }

    @Test
    fun formatsUnknownPackageCleanly() {
        val formatted = AppContextHints.formatForDetectPrompt("com.example.chess")
        assertEqualsSafe("Foreground app package: com.example.chess.", formatted)
    }

    private fun assertEqualsSafe(expected: String, actual: String?) {
        assertTrue("Expected <$expected> but was <$actual>", expected == actual)
    }
}
