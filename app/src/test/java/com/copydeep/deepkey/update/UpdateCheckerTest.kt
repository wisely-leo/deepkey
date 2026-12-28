package com.copydeep.deepkey.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCheckerTest {
    @Test
    fun parseVersionReadsPrefixedAndSuffixedTags() {
        assertEquals(listOf(1, 4, 1), UpdateChecker.parseVersion("v1.4.1"))
        assertEquals(listOf(1, 4, 0, 1), UpdateChecker.parseVersion("1.4.0.1"))
        assertEquals(listOf(1, 2, 5, 2), UpdateChecker.parseVersion("release-1.2.5.2-fork"))
        assertNull(UpdateChecker.parseVersion("nightly"))
    }

    @Test
    fun isNewerComparesComponentsNumerically() {
        assertTrue(UpdateChecker.isNewer(listOf(1, 4, 1), listOf(1, 4, 0, 1)))
        assertTrue(UpdateChecker.isNewer(listOf(1, 10, 0), listOf(1, 9, 9)))
        assertFalse(UpdateChecker.isNewer(listOf(1, 4, 0, 1), listOf(1, 4, 0, 1)))
        assertFalse(UpdateChecker.isNewer(listOf(1, 4, 0), listOf(1, 4, 0, 1)))
        assertFalse(UpdateChecker.isNewer(listOf(1, 4), listOf(1, 4, 0, 1)))
    }

    @Test
    fun findReleaseForVersionMatchesNormalizedVersion() {
        val releases = listOf(
            UpdateChecker.Release("1.5.0", listOf(1, 5, 0), "new", "https://example/1.5.0"),
            UpdateChecker.Release("1.4.1.7", listOf(1, 4, 1, 7), "old", "https://example/1.4.1.7"),
        )
        assertEquals(
            "1.5.0",
            UpdateChecker.findReleaseForVersion(releases, "v1.5.0")?.versionLabel,
        )
        assertEquals(
            "1.5.0",
            UpdateChecker.findReleaseForVersion(releases, "1.5.0.0")?.versionLabel,
        )
        assertEquals(
            "1.4.1.7",
            UpdateChecker.findReleaseForVersion(releases, "release-1.4.1.7-fork")?.versionLabel,
        )
    }

    @Test
    fun findReleaseForVersionRejectsMissingOrUnparseableVersions() {
        val releases = listOf(
            UpdateChecker.Release("1.5.0", listOf(1, 5, 0), "new", "https://example/1.5.0"),
        )
        assertNull(UpdateChecker.findReleaseForVersion(releases, "1.4.1"))
        assertNull(UpdateChecker.findReleaseForVersion(releases, "nightly"))
        assertNull(UpdateChecker.findReleaseForVersion(emptyList(), "1.5.0"))
    }
}
