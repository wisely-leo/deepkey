package com.copydeep.deepkey.keyboard.layout

/**
 * Minimal text measurement used by the pure layout calculators. Production
 * passes `Paint::measureText`; JVM tests use fixed widths.
 */
fun interface TextMeasurer {
    fun measure(text: String): Float

    /** Number of characters that fit in [maxWidth]; used to pre-truncate labels. */
    fun breakText(text: String, maxWidth: Float): Int = text.length
}

/** Axis-aligned bounds independent of Android's RectF. */
data class CellBounds(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    val width: Float get() = right - left

    val height: Float get() = bottom - top

    val centerX: Float get() = (left + right) / 2f

    val centerY: Float get() = (top + bottom) / 2f
}
