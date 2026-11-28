package com.sidekick.app.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SemanticVersionTest {

    @Test
    fun comparesNumericVersionsCorrectly() {
        assertTrue(SemanticVersion.isNewer("v1.10.0", "1.9.0"))
        assertTrue(SemanticVersion.isNewer("1.10.0", "v1.9.0"))
        assertTrue(SemanticVersion.isNewer("v2.0.0", "1.99.99"))
        assertTrue(SemanticVersion.isNewer("v1.0.1", "1.0.0"))
        assertFalse(SemanticVersion.isNewer("v1.0.0", "1.0.0"))
        assertFalse(SemanticVersion.isNewer("v1.9.0", "1.10.0"))
    }

    @Test
    fun parsesTwoPartAndPrereleaseTags() {
        assertEquals(SemanticVersion(1, 2, 0), SemanticVersion.parse("v1.2"))
        assertEquals(SemanticVersion(1, 3, 4), SemanticVersion.parse("V1.3.4-rc1"))
        assertNull(SemanticVersion.parse("not-a-version"))
    }

    @Test
    fun normalizesGitHubRepoSlugs() {
        assertEquals("khalil4ever/sidekick", GitHubReleaseClient.normalizeRepoSlug("khalil4ever/sidekick"))
        assertEquals(
            "khalil4ever/sidekick",
            GitHubReleaseClient.normalizeRepoSlug("https://github.com/khalil4ever/sidekick.git")
        )
        assertNull(GitHubReleaseClient.normalizeRepoSlug("invalid-slug"))
    }
}
