package com.copydeep.deepkey.keyboard.theme

import com.copydeep.deepkey.core.text.GraphemeText

/**
 * Minimal text measurement used by the pure layout calculators. Production
 * passes `Paint::measureText`; JVM tests use fixed widths.
 */
fun interface TextMeasurer {
    fun measure(text: String): Float

    /** Number of characters that fit in [maxWidth]; used to pre-truncate labels. */
    fun breakText(text: String, maxWidth: Float): Int = text.length

    /** Optical X offset (`measuredWidth / 2 - inkBounds.exactCenterX`) for zero-JNI frame draws. */
    fun inkCenterOffsetX(text: String, measuredWidth: Float): Float = 0f
}

/**
 * Shared grapheme-safe single-line ellipsis truncation used by both pure-JVM
 * layout calculators ([com.copydeep.deepkey.keyboard.candidate.ChinesePanelLayout])
 * and Android [KeyboardText.ellipsize].
 */
internal inline fun ellipsizeText(
    text: String,
    maxWidth: Float,
    measuredWidth: Float,
    trimEnd: Boolean,
    measure: (String) -> Float,
    breakText: (String, Float) -> Int,
): String {
    if (text.isEmpty()) return ""
    if (maxWidth <= 0f) return if (trimEnd) "" else text
    if (measuredWidth <= maxWidth) return text
    val ellipsis = "…"
    val available = maxWidth - measure(ellipsis)
    if (available <= 0f) return ellipsis
    var end = breakText(text, available)
    if (end <= 0) return ellipsis
    // Do not split a grapheme cluster (surrogate pair, ZWJ emoji, flag, etc.).
    end = GraphemeText.floorClusterBoundary(text, end)
    if (end <= 0) return ellipsis
    val prefix = text.substring(0, end)
    return (if (trimEnd) prefix.trimEnd() else prefix) + ellipsis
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
