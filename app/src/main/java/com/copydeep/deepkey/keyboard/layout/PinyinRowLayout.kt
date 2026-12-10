package com.copydeep.deepkey.keyboard.layout

/**
 * Geometry for the nine-key pinyin reading row that sits on its own line above
 * the candidate strip.
 *
 * Pure layout: no paint, no view state, no scrolling. When the readings do not
 * fit, [visibleCount] simply stops at the viewport edge; the `选拼音` key keeps
 * cycling through the rest, so the row never has to scroll.
 */
class PinyinRowLayout(
    labels: List<String>,
    private val contentLeftPx: Float,
    private val viewportWidthPx: Float,
    cellPaddingPx: Float,
    gapPx: Float,
    measurer: TextMeasurer,
) {
    private val widths = FloatArray(labels.size) {
        measurer.measure(labels[it]) + 2f * cellPaddingPx
    }

    private val gap = gapPx

    /** Prefix sums of `(width + gap)` so [cellLeft] and [visibleCount] are O(1). */
    private val offsets = FloatArray(labels.size + 1).also { table ->
        var acc = 0f
        for (i in widths.indices) {
            table[i] = acc
            acc += widths[i] + gap
        }
        table[widths.size] = acc
    }

    val count: Int get() = widths.size

    /** Chips that start inside the viewport; the rest need the `选拼音` key. */
    val visibleCount: Int =
        widths.indices.count { cellLeft(it) < contentLeftPx + viewportWidthPx }

    /** Every chip plus the gaps between them, used to bound scrolling. */
    val contentWidthPx: Float
        get() = if (widths.isEmpty()) 0f else offsets[widths.size] - this.gap

    /** Furthest scroll that still keeps the last chip flush with the edge. */
    val maxScrollPx: Float get() = (contentWidthPx - viewportWidthPx).coerceAtLeast(0f)

    fun cellWidth(index: Int): Float = widths[index]

    fun cellLeft(index: Int): Float = contentLeftPx + offsets[index]

    /** Reading under [x], or -1 when the touch misses every chip at [scrollPx]. */
    fun indexAt(x: Float, scrollPx: Float = 0f): Int {
        if (widths.isEmpty()) return -1
        if (x < contentLeftPx || x > contentLeftPx + viewportWidthPx) return -1
        val contentX = x - contentLeftPx + scrollPx.coerceAtLeast(0f)
        for (i in widths.indices) {
            val left = offsets[i]
            if (contentX >= left && contentX < left + widths[i]) return i
        }
        return -1
    }

    /**
     * Scroll that shows [index] while moving as little as possible: a chip just
     * past the right edge only pulls the row far enough to be visible.
     */
    fun scrollToShow(index: Int, scrollPx: Float): Float {
        if (widths.isEmpty()) return 0f
        val target = index.coerceIn(0, widths.size - 1)
        val left = offsets[target]
        val right = left + widths[target]
        val max = maxScrollPx
        var next = scrollPx.coerceIn(0f, max)
        if (left < next) {
            next = left
        } else if (right > next + viewportWidthPx) {
            next = right - viewportWidthPx
        }
        return next.coerceIn(0f, max)
    }
}