package com.copydeep.deepkey.keyboard
import com.copydeep.deepkey.keyboard.style.KeyboardReference
import kotlin.math.min
/**
 * Shared geometry for the two bare icons (globe and dismiss-keyboard) drawn in
 * the bottom band of the fullscreen 26-key layout. Both the regular key host
 * and the full-page pickers (which cover the whole keyboard surface) use this
 * so the icons stay aligned and consistently tappable across pages.
 */
internal object FullscreenBottomStrip {
    data class Geometry(
        val sizePx: Float,
        val topPx: Float,
        val leftCenterXPx: Float,
        val rightCenterXPx: Float,
    ) {
        fun containsLeft(x: Float, y: Float): Boolean = contains(leftCenterXPx, x, y)
        fun containsRight(x: Float, y: Float): Boolean = contains(rightCenterXPx, x, y)
        private fun contains(centerX: Float, x: Float, y: Float): Boolean =
            x >= centerX - sizePx / 2f &&
                x <= centerX + sizePx / 2f &&
                y >= topPx &&
                y <= topPx + sizePx
    }
    fun geometry(metrics: KeyboardMetrics): Geometry? {
        val areaHeight = metrics.bottomAreaHeightPx
        if (areaHeight <= 0f) return null
        val visual = metrics.appearance.visualPtPx
        if (visual <= 0f) return null
        val size = min(KeyboardReference.FULLSCREEN_ICON_SIZE_PT * visual, areaHeight)
        if (size <= 0f) return null
        val top = metrics.bottomAreaTopPx + (areaHeight - size) / 2f
        val referenceWidth = metrics.layout.referenceWidth
        val leftCenterX = metrics.contentLeftPx +
            KeyboardReference.FULLSCREEN_ICON_CENTER_INSET_PT * metrics.scaleX
        val rightCenterX = metrics.contentLeftPx +
            (referenceWidth - KeyboardReference.FULLSCREEN_ICON_CENTER_INSET_PT) * metrics.scaleX
        return Geometry(
            sizePx = size,
            topPx = top,
            leftCenterXPx = leftCenterX,
            rightCenterXPx = rightCenterX,
        )
    }
}
