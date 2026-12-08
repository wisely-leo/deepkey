package com.copydeep.deepkey.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChineseAccentRowsTest {

    @Test
    fun everyRowHasAnAnchorInsideTheRow() {
        ChineseAccentRows.all.forEach { (base, row) ->
            assertTrue("$base has no anchor", row.anchor.isNotEmpty())
            val rowItems = row.left + row.anchor + row.right
            assertEquals("$base size", rowItems.size, row.size)
            assertEquals("$base anchor list", rowItems[row.left.size], row.anchor)
        }
    }

    @Test
    fun lowercaseAndUppercaseToneRowsMatch() {
        assertEquals(4, ChineseAccentRows.forBase("u")!!.size)
        assertEquals(5, ChineseAccentRows.forBase("v")!!.size)

        val e = ChineseAccentRows.forBase("e")!!
        assertEquals("ē", e.anchor)
        assertEquals(emptyList<String>(), e.left)
        assertEquals(listOf("é", "ě", "è"), e.right)

        val u = ChineseAccentRows.forBase("u")!!
        assertEquals("ù", u.anchor)
        assertEquals(listOf("ū", "ú", "ǔ"), u.left)

        val v = ChineseAccentRows.forBase("v")!!
        assertEquals("ü", v.anchor)
        assertEquals(listOf("ǖ", "ǘ", "ǚ", "ǜ"), v.right)

        assertEquals("Ē", ChineseAccentRows.forBase("E")!!.anchor)
        assertEquals("Ù", ChineseAccentRows.forBase("U")!!.anchor)
        assertEquals("Ü", ChineseAccentRows.forBase("V")!!.anchor)
    }

    @Test
    fun numberRowsKeepTheirMeasuredAnchors() {
        val four = ChineseAccentRows.forBase("4")!!
        assertEquals("4", four.anchor)
        assertEquals(listOf("⒋", "④", "肆"), four.left)
        assertEquals("㈣", four.right.last())

        val closeParen = ChineseAccentRows.forBase("）")!!
        assertEquals(listOf(")"), closeParen.left)
        assertEquals("）", closeParen.anchor)

        val yen = ChineseAccentRows.forBase("¥")!!
        assertEquals(6, yen.left.size)
        assertEquals("¥", yen.anchor)
        assertEquals(listOf("￥"), yen.right)

        assertEquals("“", ChineseAccentRows.forBase("“")!!.anchor)
        assertEquals("。", ChineseAccentRows.forBase("。")!!.anchor)
    }

    @Test
    fun plainKeysHaveNoLongPressRows() {
        assertNull(ChineseAccentRows.forBase("、"))
        assertNull(ChineseAccentRows.forBase("—"))
        assertNull(ChineseAccentRows.forBase("$"))
    }

    @Test
    fun symbolRowsKeepTheirAnchors() {
        assertEquals("【", ChineseAccentRows.forBase("【")!!.anchor)
        assertEquals(listOf("|"), ChineseAccentRows.forBase("｜")!!.right)
        assertEquals("'", ChineseAccentRows.forBase("'")!!.anchor)
        assertEquals(
            listOf("`", "‘", "’", "＇"),
            ChineseAccentRows.forBase("'")!!.left,
        )
        assertNull(ChineseAccentRows.forBase("‘"))
    }

    @Test
    fun widthBadgeIsOnlyUsedByPunctuationRows() {
        assertTrue(ChineseAccentRows.forBase("？")!!.showWidthBadge)
        assertTrue(ChineseAccentRows.forBase("'")!!.showWidthBadge)
        assertFalse(ChineseAccentRows.forBase("e")!!.showWidthBadge)
        assertFalse(ChineseAccentRows.forBase("4")!!.showWidthBadge)
        assertFalse(ChineseAccentRows.forBase("…")!!.showWidthBadge)
        assertFalse(ChineseAccentRows.forBase("·")!!.showWidthBadge)
    }

    @Test
    fun englishRowsStillResolveTheirAnchorFromTheBase() {
        assertEquals("e", AccentRows.forBase("e")!!.anchor)
        assertEquals("A", AccentRows.forBase("A")!!.anchor)
        assertFalse(AccentRows.forBase("e")!!.showWidthBadge)
    }
}
