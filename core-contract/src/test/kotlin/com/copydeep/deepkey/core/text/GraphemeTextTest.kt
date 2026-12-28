package com.copydeep.deepkey.core.text

import org.junit.Assert.assertEquals
import org.junit.Test

class GraphemeTextTest {

    @Test
    fun firstClusterLengthKeepsWholeEmojiTogether() {
        assertEquals(0, GraphemeText.firstClusterLength(""))
        assertEquals(1, GraphemeText.firstClusterLength("a"))
        assertEquals(1, GraphemeText.firstClusterLength("abc"))
        assertEquals(2, GraphemeText.firstClusterLength("e\u0301x"))
        assertEquals(7, GraphemeText.firstClusterLength("👨🏻‍🎤abc"))
        assertEquals(11, GraphemeText.firstClusterLength("👨‍👩‍👧‍👦abc"))
        assertEquals(4, GraphemeText.firstClusterLength("🇨🇳abc"))
        assertEquals(3, GraphemeText.firstClusterLength("1️⃣abc"))
        assertEquals(4, GraphemeText.firstClusterLength("👍🏽👍🏽"))
        assertEquals(5, GraphemeText.firstClusterLength("👨‍💻x"))
        assertEquals(2, GraphemeText.firstClusterLength("\r\nabc"))
    }

    @Test
    fun lastClusterLengthKeepsWholeEmojiTogether() {
        assertEquals(0, GraphemeText.lastClusterLength(""))
        assertEquals(1, GraphemeText.lastClusterLength("a"))
        assertEquals(2, GraphemeText.lastClusterLength("é"))
        assertEquals(7, GraphemeText.lastClusterLength("👨🏻‍🎤"))
        assertEquals(11, GraphemeText.lastClusterLength("👨‍👩‍👧‍👦"))
        assertEquals(4, GraphemeText.lastClusterLength("🇨🇳"))
        assertEquals(3, GraphemeText.lastClusterLength("1️⃣"))
        assertEquals(4, GraphemeText.lastClusterLength("👍🏽"))
        assertEquals(5, GraphemeText.lastClusterLength("👨‍💻"))
        assertEquals(11, GraphemeText.lastClusterLength("abc👨‍👩‍👧‍👦"))
        assertEquals(4, GraphemeText.lastClusterLength("👍🏽👍🏽"))
    }

    @Test
    fun floorClusterBoundaryNeverSplitsEmojiOrCombiningClusters() {
        assertEquals(0, GraphemeText.floorClusterBoundary("abc", 0))
        assertEquals(3, GraphemeText.floorClusterBoundary("abc", 5))
        // "ab" (2) + "👨‍👩‍👧‍👦" (11)
        val family = "ab👨‍👩‍👧‍👦c"
        assertEquals(2, GraphemeText.floorClusterBoundary(family, 2))
        assertEquals(2, GraphemeText.floorClusterBoundary(family, 5))
        assertEquals(2, GraphemeText.floorClusterBoundary(family, 12))
        assertEquals(13, GraphemeText.floorClusterBoundary(family, 13))
        // Flag "🇨🇳" (4)
        assertEquals(1, GraphemeText.floorClusterBoundary("a🇨🇳", 3))
        assertEquals(5, GraphemeText.floorClusterBoundary("a🇨🇳", 5))
        // Combining accent "e\u0301" (2)
        assertEquals(0, GraphemeText.floorClusterBoundary("e\u0301x", 1))
        assertEquals(2, GraphemeText.floorClusterBoundary("e\u0301x", 2))
    }

    @Test
    fun clusterCountCountsUserPerceivedCharactersRatherThanUtf16CodeUnits() {
        assertEquals(0, GraphemeText.clusterCount(""))
        assertEquals(5, GraphemeText.clusterCount("hello"))
        assertEquals(2, GraphemeText.clusterCount("你好"))
        assertEquals(1, GraphemeText.clusterCount("😀"))
        assertEquals(1, GraphemeText.clusterCount("👨‍👩‍👧‍👦"))
        assertEquals(1, GraphemeText.clusterCount("🇨🇳"))
        assertEquals(5, GraphemeText.clusterCount("a😀中👨‍👩‍👧‍👦!"))
        // UAX #29 GB3: CRLF is a single grapheme cluster in both ASCII fast-path and slow-path.
        assertEquals(1, GraphemeText.clusterCount("\r\n"))
        assertEquals(3, GraphemeText.clusterCount("a\r\nb"))
        assertEquals(2, GraphemeText.clusterCount("\r\n\r\n"))
        assertEquals(3, GraphemeText.clusterCount("a\r\n中"))
        assertEquals(2, GraphemeText.clusterCount("\n\r"))
    }
}
