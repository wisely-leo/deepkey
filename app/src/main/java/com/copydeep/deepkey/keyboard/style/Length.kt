package com.copydeep.deepkey.keyboard.style

/**
 * A DPI-immune value in one explicit reference unit. Each style stores raw
 * reference values; [com.copydeep.deepkey.keyboard.KeyboardMetrics] resolves
 * them to pixels once per size change.
 *
 *  - [RefX] / [RefY]: portrait 440-wide reference units, scaled by horizontal
 *    content scale and vertical key scale respectively.
 *  - [IosPt]: iOS reference points mapped across the active content block.
 *  - [BarHeight]: a fraction of the suggestion/candidate bar height.
 */
sealed interface Length {
    data class RefX(val value: Float) : Length
    data class RefY(val value: Float) : Length
    data class IosPt(val value: Float) : Length
    data class BarHeight(val factor: Float) : Length
}

data class LengthScale(
    val scaleX: Float,
    val scaleY: Float,
    val iosPtToPx: Float,
    val barHeightPx: Float,
)

fun Length.resolve(scale: LengthScale): Float = when (this) {
    is Length.RefX -> value * scale.scaleX
    is Length.RefY -> value * scale.scaleY
    is Length.IosPt -> value * scale.iosPtToPx
    is Length.BarHeight -> factor * scale.barHeightPx
}
