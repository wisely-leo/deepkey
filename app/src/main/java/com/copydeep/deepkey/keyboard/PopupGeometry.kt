package com.copydeep.deepkey.keyboard

import android.graphics.RectF
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * Pure geometry for the key callout and long-press accent bar. Kept separate
 * from PopupWindow and Canvas code so layout and edge rules can be reasoned
 * about and unit-tested without Android UI objects.
 */
object PopupGeometry {

    /** Placement of the key callout inside the key content edges. */
    data class CalloutPlacement(
        val left: Float,
        val flatLeft: Boolean,
        val flatRight: Boolean,
    )

    /**
     * Centers the callout over [keyCenterX], clamped to the key content edges.
     * When [flattenEdges] is enabled, a callout that had to move inward gets a
     * straight outer side.
     */
    fun placeCallout(
        keyCenterX: Float,
        bubbleWidth: Float,
        allowedLeft: Float,
        allowedRight: Float,
        flattenEdges: Boolean,
    ): CalloutPlacement {
        val desiredLeft = keyCenterX - bubbleWidth / 2f
        val maxLeft = max(allowedLeft, allowedRight - bubbleWidth)
        val left = desiredLeft.coerceIn(allowedLeft, maxLeft)
        return CalloutPlacement(
            left = left,
            flatLeft = flattenEdges && desiredLeft < allowedLeft,
            flatRight = flattenEdges && desiredLeft > maxLeft,
        )
    }

    /**
     * Computes iOS 18's two-tier long-press accent bar geometry:
     *  - Anchor cell stays centered directly over the key (`dCx == 0`).
     *  - Normal tier (`count < compactThreshold`): `pillWidth = keyWidth`,
     *    `cellPitch = keyWidth + normalCellGap`.
     *  - Compact tier (`count >= compactThreshold`): fixed `compactPillWidth`
     *    and `compactCellPitch` in both orientations (even with free space).
     *  - Outer bar overhang is always `keyWidth / 2 + overhang` (`13pt`) beyond
     *    the first/last cell centers, clamped to `[0, hostWidth]` with flat
     *    outer corners on any edge that touches the window boundary.
     *  - Ultra-narrow screen fallback: shrinks pitch/pill only if an actual
     *    candidate pill would overflow `[0, hostWidth]`.
     */
    fun computeAccentGeometry(
        keyRect: RectF,
        hostWidth: Int,
        count: Int,
        selected: Int,
        metrics: KeyboardMetrics,
    ): AccentGeometry = computeAccentGeometry(
        keyLeft = keyRect.left,
        keyRight = keyRect.right,
        keyHeight = keyRect.height(),
        hostWidth = hostWidth,
        count = count,
        selected = selected,
        metrics = metrics,
    )

    fun computeAccentGeometry(
        keyLeft: Float,
        keyRight: Float,
        keyHeight: Float,
        hostWidth: Int,
        count: Int,
        selected: Int,
        metrics: KeyboardMetrics,
    ): AccentGeometry {
        val accent = metrics.appearance.accentBar
        val safeCount = max(count, 1)
        val anchorIndex = selected.coerceIn(0, safeCount - 1)
        val leftCount = anchorIndex
        val rightCount = safeCount - 1 - anchorIndex
        val hostW = max(hostWidth.toFloat(), 1f)
        val keyCenter = (keyLeft + keyRight) / 2f
        val rawKeyWidth = max(0f, keyRight - keyLeft)
        val keyW = max(rawKeyWidth, 1f)

        val compact = safeCount >= accent.compactThreshold
        var pillWidth = if (compact) min(keyW, accent.compactPillWidthPx) else keyW
        var cellPitch = if (compact) {
            accent.compactCellPitchPx
        } else {
            keyW + accent.normalCellGapPx
        }

        // Safety fallback for narrow split-screen windows: shrink only when a
        // candidate pill itself would overflow [edgeMargin, hostW - edgeMargin].
        val edgeMargin = min(
            2f * metrics.appearance.visualPtPx,
            min(max(0f, keyLeft), max(0f, hostW - keyRight)),
        )
        val availLeft = max(1f, keyCenter - edgeMargin)
        val availRight = max(1f, hostW - edgeMargin - keyCenter)
        val reqLeft = leftCount * cellPitch + pillWidth / 2f
        val reqRight = rightCount * cellPitch + pillWidth / 2f
        if (reqLeft > availLeft || reqRight > availRight) {
            val scaleL = if (reqLeft > availLeft) availLeft / reqLeft else 1f
            val scaleR = if (reqRight > availRight) availRight / reqRight else 1f
            val shrink = min(scaleL, scaleR).coerceIn(0.25f, 1f)
            cellPitch *= shrink
            pillWidth = min(pillWidth * shrink, cellPitch * 0.92f)
        }
        cellPitch = max(cellPitch, 1f)
        pillWidth = max(pillWidth, 1f)

        val firstCellCenterX = keyCenter - leftCount * cellPitch
        val lastCellCenterX = keyCenter + rightCount * cellPitch
        val outerHalf = keyW / 2f + accent.overhangPx
        val rawBarLeft = firstCellCenterX - outerHalf
        val rawBarRight = lastCellCenterX + outerHalf
        val flatLeft = rawBarLeft < 0f
        val flatRight = rawBarRight > hostW
        val barLeft = rawBarLeft.coerceIn(0f, hostW)
        val barRight = rawBarRight.coerceIn(barLeft, hostW)
        val barWidth = max(1f, barRight - barLeft)

        val bodyHeight = accent.bodyHeightPx
        val taperHeight = accent.taperHeightPx
        return AccentGeometry(
            barLeft = barLeft,
            barWidth = barWidth,
            bodyHeight = bodyHeight,
            taperHeight = taperHeight,
            totalHeight = bodyHeight + taperHeight + keyHeight,
            cellPitch = cellPitch,
            pillWidth = pillWidth,
            firstCellCenterX = firstCellCenterX,
            keyCenterInBar = keyCenter - barLeft,
            keyWidth = rawKeyWidth,
            keyHeight = keyHeight,
            flatLeft = flatLeft,
            flatRight = flatRight,
        )
    }
}

data class AccentGeometry(
    val barLeft: Float,
    val barWidth: Float,
    val bodyHeight: Float,
    val taperHeight: Float,
    val totalHeight: Float,
    val cellPitch: Float,
    val pillWidth: Float,
    /** Center X of candidate 0 in host-view coordinates. */
    val firstCellCenterX: Float,
    val keyCenterInBar: Float,
    val keyWidth: Float,
    val keyHeight: Float,
    val flatLeft: Boolean,
    val flatRight: Boolean,
) {
    /** Center X of candidate [index] in bar-local coordinates. */
    fun cellCenterInBar(index: Int): Float = (firstCellCenterX - barLeft) + index * cellPitch

    /** Candidate index hit by touch X coordinate in host-view coordinates. */
    fun indexAt(x: Float, count: Int): Int {
        if (count <= 1 || cellPitch <= 0f) return 0
        return floor((x - (firstCellCenterX - cellPitch / 2f)) / cellPitch)
            .toInt()
            .coerceIn(0, count - 1)
    }
}

