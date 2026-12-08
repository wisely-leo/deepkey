package com.copydeep.deepkey.keyboard.layout

/**
 * Three equal QuickType cells with hairlines at the cell boundaries.
 */
object QuickTypeStripLayout {

    fun cellWidth(contentWidthPx: Float): Float = contentWidthPx / 3f

    fun cellLeft(index: Int, contentLeftPx: Float, cellWidthPx: Float): Float =
        contentLeftPx + index * cellWidthPx

    /** Cell under [x], or -1 outside the three columns. */
    fun indexAt(x: Float, contentLeftPx: Float, contentWidthPx: Float): Int {
        val cellWidth = cellWidth(contentWidthPx)
        if (cellWidth <= 0f) return -1
        val relative = x - contentLeftPx
        if (relative < 0f || relative > contentWidthPx) return -1
        val index = (relative / cellWidth).toInt()
        return if (index in 0..2) index else -1
    }
}
