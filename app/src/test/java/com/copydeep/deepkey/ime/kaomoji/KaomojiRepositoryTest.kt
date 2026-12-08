package com.copydeep.deepkey.ime.kaomoji

import org.junit.Assert.assertEquals
import org.junit.Test

class KaomojiRepositoryTest {

    @Test
    fun parsesTheFirstColumnAndDropsBlankAndDuplicateRows() {
        val lines = sequenceOf(
            "(^_^)\tkaomoji",
            "",
            "  T_T  ",
            "(^_^)\tduplicate",
            "orz\tsingle_line_symbol",
        )

        assertEquals(
            listOf("(^_^)", "T_T", "orz"),
            KaomojiRepository.parse(lines),
        )
    }
}
