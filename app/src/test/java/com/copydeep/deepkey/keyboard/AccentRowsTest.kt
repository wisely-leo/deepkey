package com.copydeep.deepkey.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AccentRowsTest {

    private val lowercaseKeys = "wertyuioasdghklzcn"

    @Test
    fun everyRowHasAtLeastOneCandidate() {
        AccentRows.all.forEach { (base, row) ->
            assertTrue(
                "$base has no candidates",
                row.left.isNotEmpty() || row.right.isNotEmpty(),
            )
        }
    }

    @Test
    fun candidatesAreUniqueAndDoNotRepeatTheBase() {
        AccentRows.all.forEach { (base, row) ->
            val all = row.left + row.right
            assertEquals("duplicate candidate for $base", all.size, all.toSet().size)
            assertFalse(
                "$base repeats the base character",
                all.any { it == base },
            )
        }
    }

    @Test
    fun lowercaseAndUppercaseRowsHaveTheSameCellCount() {
        lowercaseKeys.forEach { lowerChar ->
            val lower = lowerChar.toString()
            val upper = lower.uppercase()
            val lowerRow = AccentRows.forBase(lower)
            val upperRow = AccentRows.forBase(upper)
            assertNotNull("missing lowercase row $lower", lowerRow)
            assertNotNull("missing uppercase row $upper", upperRow)
            assertEquals(
                "cell count differs for $lower/$upper",
                lowerRow!!.size,
                upperRow!!.size,
            )
        }
    }

    @Test
    fun measuredBasePositionsAreKept() {
        // The original character sits at left.size. These positions come from
        // the iOS reference screenshots and must not drift silently.
        assertEquals(0, AccentRows.forBase("a")!!.left.size)
        assertEquals(0, AccentRows.forBase("c")!!.left.size)
        assertEquals(3, AccentRows.forBase("y")!!.left.size)
        assertEquals(2, AccentRows.forBase("e")!!.left.size)
        assertEquals(7, AccentRows.forBase("i")!!.left.size)
        assertEquals(8, AccentRows.forBase("u")!!.left.size)
        assertEquals(10, AccentRows.forBase("o")!!.left.size)
        assertEquals(1, AccentRows.forBase("k")!!.left.size)
        assertEquals(3, AccentRows.forBase("l")!!.left.size)
        assertEquals(4, AccentRows.forBase("n")!!.left.size)
    }

    @Test
    fun measuredPunctuationRowsAreKept() {
        assertEquals(listOf("°"), AccentRows.forBase("0")!!.left)
        assertEquals(listOf("–", "—", "•"), AccentRows.forBase("-")!!.right)
        assertEquals(listOf("\\"), AccentRows.forBase("/")!!.right)
        assertEquals(
            listOf("¢", "₽", "₩", "¥", "£", "€"),
            AccentRows.forBase("$")!!.left,
        )
        assertEquals(listOf("§"), AccentRows.forBase("&")!!.right)
        assertEquals(
            listOf("«", "»", "„", "“", "”"),
            AccentRows.forBase("\"")!!.left,
        )
        assertEquals(listOf("…"), AccentRows.forBase(".")!!.right)
        assertEquals(listOf("¿"), AccentRows.forBase("?")!!.right)
        assertEquals(listOf("¡"), AccentRows.forBase("!")!!.right)
        assertEquals(listOf("`", "‘", "’"), AccentRows.forBase("'")!!.left)
        assertEquals(listOf("‰"), AccentRows.forBase("%")!!.right)
        assertEquals(listOf("≈", "≠"), AccentRows.forBase("=")!!.left)
    }
}
