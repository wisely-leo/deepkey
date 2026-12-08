package com.copydeep.deepkey.keyboard.layout

import com.copydeep.deepkey.keyboard.style.StripMetrics
import kotlin.math.max

/**
 * Variable-width, horizontally scrolling Chinese candidate strip.
 *
 * Pure layout: it owns no paint or view state. Callers construct one whenever
 * the labels, text size, metrics or viewport change, then use the cached cell
 * widths for drawing and hit-testing.
 */
class ChineseStripLayout(
    labels: List<String>,
    private val strip: StripMetrics,
    private val contentLeftPx: Float,
    private val viewportWidthPx: Float,
    measurer: TextMeasurer,
) {
    private val widths = FloatArray(labels.size) {
        measurer.measure(labels[it]) + 2f * strip.cellPaddingPx
    }

    private val gap = strip.gapPx
    private val leftInset = strip.leftInsetPx

    /** Prefix sums of `(width + gap)` so [cellLeft] and [scrollForCandidate] are O(1). */
    private val offsets = FloatArray(labels.size + 1).also { table ->
        var acc = 0f
        for (i in widths.indices) {
            table[i] = acc
            acc += widths[i] + gap
        }
        table[widths.size] = acc
    }

    /** Total scrollable content width, including both strip insets. */
    val contentWidthPx: Float = if (widths.isEmpty()) {
        0f
    } else {
        leftInset + leftInset + offsets[widths.size] - gap
    }

    val maxScrollPx: Float = max(0f, contentWidthPx - viewportWidthPx)

    fun cellWidth(index: Int): Float = widths[index]

    fun cellLeft(index: Int, scrollPx: Float): Float =
        contentLeftPx + leftInset + offsets[index] - scrollPx

    fun cellBounds(index: Int, scrollPx: Float, heightPx: Float): CellBounds {
        val left = cellLeft(index, scrollPx)
        return CellBounds(left, 0f, left + widths[index], heightPx)
    }

    /** Candidate under [x], or -1 outside the scrolling viewport. */
    fun indexAt(x: Float, scrollPx: Float): Int {
        if (widths.isEmpty()) return -1
        val contentRight = contentLeftPx + viewportWidthPx
        if (x < contentLeftPx || x > contentRight) return -1
        val baseLeft = contentLeftPx + leftInset - scrollPx
        for (i in widths.indices) {
            val left = baseLeft + offsets[i]
            if (x < left) return -1
            if (x <= left + widths[i]) return i
        }
        return -1
    }

    /** Scroll offset that puts candidate [index] at the viewport's left inset. */
    fun scrollForCandidate(index: Int): Float {
        if (index <= 0) return 0f
        return offsets[index.coerceAtMost(widths.size)]
    }
}
