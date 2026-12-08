package com.copydeep.deepkey.keyboard.appearance

import android.graphics.Path
import android.graphics.RectF
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Pure, zero-allocation shape builders for iOS 18 continuous-corner key caps,
 * tap callout silhouettes, and long-press accent bars. Callers pass a reusable
 * [Path] that is reset in place.
 */
object KeyShapePaths {

    /**
     * Builds a rectangle with Apple-style continuous squircle corners using one
     * symmetric cubic Bezier per corner. Also reusable for future pills/cards.
     */
    fun buildSquircleRect(
        path: Path,
        rect: RectF,
        cornerExtent: Float,
        control: Float,
    ) {
        buildSquircleRect(
            path = path,
            left = rect.left,
            top = rect.top,
            right = rect.right,
            bottom = rect.bottom,
            cornerExtent = cornerExtent,
            control = control,
        )
    }

    fun buildSquircleRect(
        path: Path,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        cornerExtent: Float,
        control: Float,
    ) {
        val w = max(0f, right - left)
        val h = max(0f, bottom - top)
        val a = cornerExtent.coerceIn(0f, min(w / 2f, h / 2f))
        val c = a * control.coerceIn(0f, 1f)

        path.reset()
        path.moveTo(left + a, top)
        path.lineTo(right - a, top)
        path.cubicTo(right - c, top, right, top + c, right, top + a)
        path.lineTo(right, bottom - a)
        path.cubicTo(right, bottom - c, right - c, bottom, right - a, bottom)
        path.lineTo(left + a, bottom)
        path.cubicTo(left + c, bottom, left, bottom - c, left, bottom - a)
        path.lineTo(left, top + a)
        path.cubicTo(left, top + c, left + c, top, left + a, top)
        path.close()
    }

    /**
     * Builds a continuous tap-callout silhouette (bubble top + neck/bevel +
     * optional key cell) in local coordinates where `(0, 0)` is the callout's
     * top-left corner and `y = aboveKey` is the top edge of the key cap.
     *
     * When [bottomOverride] is non-null, the path terminates cleanly at that Y
     * coordinate with flat bottom corners — used by the wide ambient shadow
     * caster so its Gaussian tail decays to zero before reaching `keyBottom`.
     */
    fun buildCalloutPath(
        path: Path,
        width: Float,
        aboveKey: Float,
        keyHeight: Float,
        keyLeft: Float,
        keyRight: Float,
        flatLeft: Boolean,
        flatRight: Boolean,
        cap: KeyCapMetrics,
        callout: CalloutMetrics,
        bottomOverride: Float? = null,
    ) {
        val w = max(0f, width)
        val keyTop = max(0f, aboveKey)
        val fullKeyBottom = keyTop + max(0f, keyHeight)
        val useKeyCorners = bottomOverride == null
        val pathBottom = (bottomOverride ?: fullKeyBottom).coerceAtLeast(keyTop)

        val baseLeft = if (flatLeft) 0f else keyLeft.coerceIn(0f, w)
        val baseRight = if (flatRight) w else keyRight.coerceIn(baseLeft, w)
        val baseWidth = max(0f, baseRight - baseLeft)

        val ta = callout.topCornerExtentPx.coerceIn(0f, min(w / 2f, keyTop / 2f))
        val tc = ta * callout.topCornerControl
        val ba = if (useKeyCorners) {
            cap.cornerExtentPx.coerceIn(0f, min(baseWidth / 2f, max(0f, pathBottom - keyTop) / 2f))
        } else {
            0f
        }
        val bc = ba * cap.cornerControl
        val sideBottomLimit = pathBottom - ba

        path.reset()
        // Top edge + top-right continuous corner.
        path.moveTo(ta, 0f)
        path.lineTo(w - ta, 0f)
        path.cubicTo(w - tc, 0f, w, tc, w, ta)

        // Right side down to sideBottomLimit.
        when {
            flatRight -> {
                path.lineTo(w, sideBottomLimit)
            }
            flatLeft && w - baseRight > 1f -> {
                appendRightEdgeBevel(
                    path = path,
                    outerX = w,
                    innerX = baseRight,
                    minY = ta,
                    keyTop = keyTop,
                    maxY = sideBottomLimit,
                    callout = callout,
                )
            }
            else -> {
                val neckH = min(callout.centerNeckHeightPx, max(0f, keyTop - ta))
                val neckTop = keyTop - neckH
                path.lineTo(w, neckTop)
                path.cubicTo(
                    w,
                    neckTop + neckH * callout.centerNeckControlTop,
                    baseRight,
                    keyTop - neckH * callout.centerNeckControlBottom,
                    baseRight,
                    keyTop,
                )
                path.lineTo(baseRight, sideBottomLimit)
            }
        }

        // Key-cap bottom edge.
        if (useKeyCorners && ba > 0f) {
            path.cubicTo(
                baseRight,
                pathBottom - bc,
                baseRight - bc,
                pathBottom,
                baseRight - ba,
                pathBottom,
            )
            path.lineTo(baseLeft + ba, pathBottom)
            path.cubicTo(
                baseLeft + bc,
                pathBottom,
                baseLeft,
                pathBottom - bc,
                baseLeft,
                sideBottomLimit,
            )
        } else {
            path.lineTo(baseLeft, pathBottom)
        }

        // Left side back up to top-left corner.
        when {
            flatLeft -> {
                path.lineTo(0f, ta)
            }
            flatRight && baseLeft > 1f -> {
                appendLeftEdgeBevelUp(
                    path = path,
                    outerX = 0f,
                    innerX = baseLeft,
                    minY = ta,
                    keyTop = keyTop,
                    maxY = sideBottomLimit,
                    callout = callout,
                )
            }
            else -> {
                val neckH = min(callout.centerNeckHeightPx, max(0f, keyTop - ta))
                val neckTop = keyTop - neckH
                path.lineTo(baseLeft, keyTop)
                path.cubicTo(
                    baseLeft,
                    keyTop - neckH * callout.centerNeckControlBottom,
                    0f,
                    neckTop + neckH * callout.centerNeckControlTop,
                    0f,
                    neckTop,
                )
                path.lineTo(0f, ta)
            }
        }

        // Top-left continuous corner.
        path.cubicTo(0f, tc, tc, 0f, ta, 0f)
        path.close()
    }

    /**
     * Right inner ~45-degree diagonal bevel for a left-edge callout (e.g. `q`),
     * going downward from `outerX` to `innerX`. Extends partway into the key
     * cap so the bevel angle stays crisp instead of flattening out.
     */
    private fun appendRightEdgeBevel(
        path: Path,
        outerX: Float,
        innerX: Float,
        minY: Float,
        keyTop: Float,
        maxY: Float,
        callout: CalloutMetrics,
    ) {
        val overhang = max(0f, outerX - innerX)
        val rawTopV = keyTop + callout.edgeTopVertexOffsetPx
        val rawBotV = rawTopV + overhang / callout.edgeBevelSlope
        val yTopV = rawTopV.coerceIn(minY, maxY)
        val yBotV = rawBotV.coerceIn(yTopV, maxY)

        val dx = innerX - outerX // negative
        val dy = yBotV - yTopV
        val diagLen = hypot(dx, dy)
        if (diagLen <= 1e-3f) {
            path.lineTo(outerX, yTopV)
            path.lineTo(innerX, yBotV)
            path.lineTo(innerX, maxY)
            return
        }
        val ux = dx / diagLen
        val uy = dy / diagLen
        val dTop = min(callout.edgeTopFilletPx, min(diagLen * 0.45f, max(0f, yTopV - minY)))
        val dBot = min(callout.edgeBottomFilletPx, min(diagLen * 0.45f, max(0f, maxY - yBotV)))

        path.lineTo(outerX, yTopV - dTop)
        path.quadTo(outerX, yTopV, outerX + dTop * ux, yTopV + dTop * uy)
        path.lineTo(innerX - dBot * ux, yBotV - dBot * uy)
        path.quadTo(innerX, yBotV, innerX, yBotV + dBot)
        path.lineTo(innerX, maxY)
    }

    /**
     * Left inner ~45-degree diagonal bevel for a right-edge callout (e.g. `p`),
     * going upward from `innerX` to `outerX`. Exact horizontal mirror of
     * [appendRightEdgeBevel].
     */
    private fun appendLeftEdgeBevelUp(
        path: Path,
        outerX: Float,
        innerX: Float,
        minY: Float,
        keyTop: Float,
        maxY: Float,
        callout: CalloutMetrics,
    ) {
        val overhang = max(0f, innerX - outerX)
        val rawTopV = keyTop + callout.edgeTopVertexOffsetPx
        val rawBotV = rawTopV + overhang / callout.edgeBevelSlope
        val yTopV = rawTopV.coerceIn(minY, maxY)
        val yBotV = rawBotV.coerceIn(yTopV, maxY)

        val dx = innerX - outerX // positive (from outerX down-right to innerX)
        val dy = yBotV - yTopV
        val diagLen = hypot(dx, dy)
        if (diagLen <= 1e-3f) {
            path.lineTo(innerX, yBotV)
            path.lineTo(outerX, yTopV)
            path.lineTo(outerX, minY)
            return
        }
        val ux = dx / diagLen
        val uy = dy / diagLen
        val dTop = min(callout.edgeTopFilletPx, min(diagLen * 0.45f, max(0f, yTopV - minY)))
        val dBot = min(callout.edgeBottomFilletPx, min(diagLen * 0.45f, max(0f, maxY - yBotV)))

        path.lineTo(innerX, yBotV + dBot)
        path.quadTo(innerX, yBotV, innerX - dBot * ux, yBotV - dBot * uy)
        path.lineTo(outerX + dTop * ux, yTopV + dTop * uy)
        path.quadTo(outerX, yTopV, outerX, yTopV - dTop)
        path.lineTo(outerX, minY)
    }

    /**
     * Builds the continuous iOS 18 long-press accent bar silhouette (floating
     * panel + neck shoulder/concave fillet + key cell) in local coordinates
     * where `(0, 0)` is `(barLeft, barTop)` and `y = bodyHeight` is the bottom
     * edge of the candidate panel.
     *
     * When [bottomOverride] is non-null, the path terminates cleanly at that Y
     * coordinate with flat bottom corners — used by the wide ambient shadow
     * caster so its Gaussian blur decays before reaching `keyBottom`.
     */
    fun buildAccentBarPath(
        path: Path,
        width: Float,
        bodyHeight: Float,
        taperHeight: Float,
        keyHeight: Float,
        keyLeft: Float,
        keyRight: Float,
        flatLeft: Boolean,
        flatRight: Boolean,
        cap: KeyCapMetrics,
        accent: AccentBarMetrics,
        bottomOverride: Float? = null,
    ) {
        val w = max(0f, width)
        val bodyH = max(0f, bodyHeight)
        val keyTop = bodyH + max(0f, taperHeight)
        val fullKeyBottom = keyTop + max(0f, keyHeight)
        val useKeyCorners = bottomOverride == null
        val pathBottom = (bottomOverride ?: fullKeyBottom).coerceAtLeast(keyTop)

        val baseLeft = keyLeft.coerceIn(0f, w)
        val baseRight = keyRight.coerceIn(baseLeft, w)
        val baseWidth = max(0f, baseRight - baseLeft)

        val tlA = if (flatLeft) 0f else accent.cornerExtentPx.coerceIn(0f, min(w / 2f, bodyH / 2f))
        val trA = if (flatRight) 0f else accent.cornerExtentPx.coerceIn(0f, min(w / 2f, bodyH / 2f))
        val tlC = tlA * accent.cornerControl
        val trC = trA * accent.cornerControl

        val ba = if (useKeyCorners) {
            cap.cornerExtentPx.coerceIn(0f, min(baseWidth / 2f, max(0f, pathBottom - keyTop) / 2f))
        } else {
            0f
        }
        val bc = ba * cap.cornerControl
        val sideBottomLimit = pathBottom - ba

        path.reset()
        // Top edge + top-right continuous corner.
        path.moveTo(tlA, 0f)
        path.lineTo(w - trA, 0f)
        if (trA > 0f) {
            path.cubicTo(w - trC, 0f, w, trC, w, trA)
        }

        // Right side: wide extension (bottom corner + concave fillet) vs anchor-end S-shoulder.
        val rightOverhang = max(0f, w - baseRight)
        val brA = if (flatRight) {
            0f
        } else {
            accent.cornerExtentPx.coerceIn(0f, min(w / 2f, max(0f, bodyH - trA)))
        }
        val brC = brA * accent.cornerControl
        if (rightOverhang > brA + accent.innerFilletDxPx) {
            path.lineTo(w, bodyH - brA)
            if (brA > 0f) {
                path.cubicTo(w, bodyH - brC, w - brC, bodyH, w - brA, bodyH)
            }
            val fDx = min(accent.innerFilletDxPx, max(0f, (w - brA) - baseRight))
            val fDy = min(accent.innerFilletDyPx, max(0f, sideBottomLimit - bodyH))
            path.lineTo(baseRight + fDx, bodyH)
            path.cubicTo(
                baseRight + fDx * (1f - accent.innerFilletControlHoriz),
                bodyH,
                baseRight,
                bodyH + fDy * (1f - accent.innerFilletControlVert),
                baseRight,
                bodyH + fDy,
            )
            path.lineTo(baseRight, sideBottomLimit)
        } else if (rightOverhang <= 0.5f) {
            path.lineTo(baseRight, sideBottomLimit)
        } else {
            val fullTop = (bodyH + accent.outerShoulderTopOffsetPx).coerceIn(trA, bodyH)
            val yBot = (bodyH + accent.outerShoulderBottomOffsetPx)
                .coerceIn(fullTop, sideBottomLimit)
            val ratio = (rightOverhang / max(1f, accent.overhangPx)).coerceIn(0f, 1f)
            val yStart = if (flatRight && ratio < 0.99f) {
                (yBot - (yBot - fullTop) * (0.25f + 0.75f * ratio)).coerceIn(trA, yBot)
            } else {
                fullTop
            }
            val h = max(0f, yBot - yStart)
            path.lineTo(w, yStart)
            path.cubicTo(
                w,
                yStart + h * accent.outerShoulderControlTop,
                baseRight,
                yBot - h * accent.outerShoulderControlBottom,
                baseRight,
                yBot,
            )
            path.lineTo(baseRight, sideBottomLimit)
        }

        // Key-cap bottom edge.
        if (useKeyCorners && ba > 0f) {
            path.cubicTo(
                baseRight,
                pathBottom - bc,
                baseRight - bc,
                pathBottom,
                baseRight - ba,
                pathBottom,
            )
            path.lineTo(baseLeft + ba, pathBottom)
            path.cubicTo(
                baseLeft + bc,
                pathBottom,
                baseLeft,
                pathBottom - bc,
                baseLeft,
                sideBottomLimit,
            )
        } else {
            path.lineTo(baseLeft, pathBottom)
        }

        // Left side going upward (exact horizontal mirror of right side).
        val leftOverhang = max(0f, baseLeft)
        val blA = if (flatLeft) {
            0f
        } else {
            accent.cornerExtentPx.coerceIn(0f, min(w / 2f, max(0f, bodyH - tlA)))
        }
        val blC = blA * accent.cornerControl
        if (leftOverhang > blA + accent.innerFilletDxPx) {
            val fDx = min(accent.innerFilletDxPx, max(0f, baseLeft - blA))
            val fDy = min(accent.innerFilletDyPx, max(0f, sideBottomLimit - bodyH))
            path.lineTo(baseLeft, bodyH + fDy)
            path.cubicTo(
                baseLeft,
                bodyH + fDy * (1f - accent.innerFilletControlVert),
                baseLeft - fDx * (1f - accent.innerFilletControlHoriz),
                bodyH,
                baseLeft - fDx,
                bodyH,
            )
            path.lineTo(blA, bodyH)
            if (blA > 0f) {
                path.cubicTo(blC, bodyH, 0f, bodyH - blC, 0f, bodyH - blA)
            }
            path.lineTo(0f, tlA)
        } else if (leftOverhang <= 0.5f) {
            path.lineTo(0f, tlA)
        } else {
            val fullTop = (bodyH + accent.outerShoulderTopOffsetPx).coerceIn(tlA, bodyH)
            val yBot = (bodyH + accent.outerShoulderBottomOffsetPx)
                .coerceIn(fullTop, sideBottomLimit)
            val ratio = (leftOverhang / max(1f, accent.overhangPx)).coerceIn(0f, 1f)
            val yStart = if (flatLeft && ratio < 0.99f) {
                (yBot - (yBot - fullTop) * (0.25f + 0.75f * ratio)).coerceIn(tlA, yBot)
            } else {
                fullTop
            }
            val h = max(0f, yBot - yStart)
            path.lineTo(baseLeft, yBot)
            path.cubicTo(
                baseLeft,
                yBot - h * accent.outerShoulderControlBottom,
                0f,
                yStart + h * accent.outerShoulderControlTop,
                0f,
                yStart,
            )
            path.lineTo(0f, tlA)
        }

        // Top-left continuous corner.
        if (tlA > 0f) {
            path.cubicTo(0f, tlC, tlC, 0f, tlA, 0f)
        }
        path.close()
    }
}
