package com.copydeep.deepkey.keyboard.theme

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Unified iOS 18-style vector icon renderer for modifier keys (Shift, Delete,
 * Globe) and full-page picker chrome (return-back, trash, send-up, star, and
 * clipboard). All coordinates are normalized to each icon's measured outer ink
 * box and drawn into caller-owned reusable [Path]/[RectF]/[Paint] objects.
 */
object KeyIcons {

    private val STAR_COS = FloatArray(10) { i ->
        kotlin.math.cos(-Math.PI / 2.0 + i * Math.PI / 5.0).toFloat()
    }
    private val STAR_SIN = FloatArray(10) { i ->
        kotlin.math.sin(-Math.PI / 2.0 + i * Math.PI / 5.0).toFloat()
    }

    /** Pressed alpha used for full-page bottom-bar outline icons and labels. */
    const val PRESSED_ALPHA = 140
    /** Enlargement of the bare fullscreen-strip globe for optical balance. */
    const val FULLSCREEN_GLOBE_SCALE = 1.5f
    /** Enlargement of the bare fullscreen-strip dismiss-keyboard icon. */
    const val FULLSCREEN_HIDE_KEYBOARD_SCALE = 1.4f

    private fun pressedAlpha(alpha: Int, pressed: Boolean): Int =
        if (pressed) (alpha * PRESSED_ALPHA) / 255 else alpha

    /**
     * Draws the iOS 18 Shift icon (`shift`, `shift.fill`, `capslock.fill`).
     *
     * Inactive and active states share the exact same centerline path inset by
     * `stroke / 2`: inactive draws `STROKE` and active draws `FILL_AND_STROKE`,
     * guaranteeing identical outer dimensions and corner roundness without
     * shrinking when Shift turns on.
     */
    fun drawShift(
        canvas: Canvas,
        rect: RectF,
        active: Boolean,
        caps: Boolean,
        alpha: Int,
        icons: KeyIconMetrics,
        theme: KeyboardTheme,
        path: Path,
        paint: Paint,
    ) {
        val stroke = max(1f, icons.shiftStrokePx)
        val iw = max(1f, icons.shiftWidthPx - stroke)
        val ih = max(1f, icons.shiftHeightPx - stroke)
        val cx = rect.centerX()
        // When Caps Lock adds the bar underneath, nudge the arrow up slightly
        // so the combined silhouette stays vertically balanced inside the key.
        val cy = rect.centerY() - if (caps) stroke * 1.0f else 0f

        val hw = iw / 2f
        val top = cy - ih / 2f
        val bot = cy + ih / 2f
        val wingY = top + ih * 0.575f
        val stemHalf = iw * 0.23f

        // Smooth rounded tips & corners matching SF Symbol `shift`.
        val tipFillet = min(stroke * 0.55f, ih * 0.08f)
        val wingFillet = min(stroke * 0.55f, hw * 0.12f)
        val bottomFillet = min(stroke * 0.65f, stemHalf * 0.45f)

        val slopeDx = hw
        val slopeDy = wingY - top
        val slopeLen = max(1f, hypot(slopeDx, slopeDy))
        val sux = slopeDx / slopeLen
        val suy = slopeDy / slopeLen

        path.reset()
        // Top arrow tip (rounded).
        path.moveTo(cx - tipFillet * sux, top + tipFillet * suy)
        path.quadTo(cx, top, cx + tipFillet * sux, top + tipFillet * suy)
        // Right diagonal down to right wing tip (rounded).
        path.lineTo(cx + hw - wingFillet * sux, wingY - wingFillet * suy)
        path.quadTo(cx + hw, wingY, cx + hw - wingFillet, wingY)
        // Right shoulder -> stem right -> bottom-right corner (rounded).
        path.lineTo(cx + stemHalf, wingY)
        path.lineTo(cx + stemHalf, bot - bottomFillet)
        path.quadTo(cx + stemHalf, bot, cx + stemHalf - bottomFillet, bot)
        // Stem bottom -> bottom-left corner (rounded).
        path.lineTo(cx - stemHalf + bottomFillet, bot)
        path.quadTo(cx - stemHalf, bot, cx - stemHalf, bot - bottomFillet)
        // Stem left -> left shoulder -> left wing tip (rounded).
        path.lineTo(cx - stemHalf, wingY)
        path.lineTo(cx - hw + wingFillet, wingY)
        path.quadTo(cx - hw, wingY, cx - hw + wingFillet * sux, wingY - wingFillet * suy)
        path.close()

        paint.color = if (active) theme.activeShiftIcon else theme.text
        paint.alpha = alpha
        paint.strokeWidth = stroke
        paint.style = if (active) Paint.Style.FILL_AND_STROKE else Paint.Style.STROKE
        canvas.drawPath(path, paint)

        if (caps) {
            paint.style = Paint.Style.STROKE
            val barY = bot + stroke * 1.9f
            canvas.drawLine(cx - stemHalf, barY, cx + stemHalf, barY, paint)
        }
        paint.alpha = 255
    }

    /**
     * Draws the iOS 18 Delete icon (`delete.left` when idle, `delete.left.fill`
     * when pressed): rounded chevron silhouette with a centered 45-degree
     * square `x`. Both states share the exact same inset path (`STROKE` vs
     * `FILL_AND_STROKE`) so the outer dimensions never jump on press.
     */
    fun drawDelete(
        canvas: Canvas,
        rect: RectF,
        pressed: Boolean,
        capColor: Int,
        alpha: Int,
        icons: KeyIconMetrics,
        theme: KeyboardTheme,
        path: Path,
        paint: Paint,
    ) = drawDelete(
        canvas = canvas,
        centerX = rect.centerX(),
        centerY = rect.centerY(),
        widthPx = icons.deleteWidthPx,
        heightPx = icons.deleteHeightPx,
        strokePx = icons.deleteStrokePx,
        pressed = pressed,
        color = theme.text,
        punchColor = capColor,
        alpha = alpha,
        path = path,
        paint = paint,
    )

    /**
     * Explicit-size overload shared by the main keyboard and the emoji page so
     * every Delete icon uses the exact same rounded SF-Symbol silhouette.
     */
    fun drawDelete(
        canvas: Canvas,
        centerX: Float,
        centerY: Float,
        widthPx: Float,
        heightPx: Float,
        strokePx: Float,
        pressed: Boolean,
        color: Int,
        punchColor: Int,
        alpha: Int,
        path: Path,
        paint: Paint,
    ) {
        val stroke = max(1f, strokePx)
        val iw = max(1f, widthPx - stroke)
        val ih = max(1f, heightPx - stroke)
        val cx = centerX
        val cy = centerY

        val left = cx - iw / 2f
        val right = cx + iw / 2f
        val top = cy - ih / 2f
        val bot = cy + ih / 2f
        val shoulderX = left + iw * 0.34f

        val rightR = ih * 0.17f
        val shoulderFillet = ih * 0.12f
        val tipFillet = ih * 0.10f

        val diagDx = shoulderX - left
        val diagDy = cy - top
        val diagLen = max(1f, hypot(diagDx, diagDy))
        val dux = diagDx / diagLen
        val duy = diagDy / diagLen

        path.reset()
        // Left chevron tip (rounded).
        path.moveTo(left + tipFillet * dux, cy - tipFillet * duy)
        // Upper-left diagonal -> top shoulder (rounded).
        path.lineTo(shoulderX - shoulderFillet * dux, top + shoulderFillet * duy)
        path.quadTo(shoulderX, top, shoulderX + shoulderFillet, top)
        // Top edge -> top-right corner (rounded).
        path.lineTo(right - rightR, top)
        path.quadTo(right, top, right, top + rightR)
        // Right edge -> bottom-right corner (rounded).
        path.lineTo(right, bot - rightR)
        path.quadTo(right, bot, right - rightR, bot)
        // Bottom edge -> bottom shoulder (rounded).
        path.lineTo(shoulderX + shoulderFillet, bot)
        path.quadTo(shoulderX, bot, shoulderX - shoulderFillet * dux, bot - shoulderFillet * duy)
        // Lower-left diagonal -> left tip (rounded).
        path.lineTo(left + tipFillet * dux, cy + tipFillet * duy)
        path.quadTo(left, cy, left + tipFillet * dux, cy - tipFillet * duy)
        path.close()

        paint.color = color
        paint.alpha = alpha
        paint.strokeWidth = stroke
        paint.style = if (pressed) Paint.Style.FILL_AND_STROKE else Paint.Style.STROKE
        canvas.drawPath(path, paint)

        // Centered square 45-degree X inside the rectangular body (punched out
        // in punchColor when pressed, matching SF Symbol `delete.left.fill`).
        paint.style = Paint.Style.STROKE
        if (pressed) {
            paint.color = punchColor
            paint.alpha = alpha
        }
        val xCx = left + iw * 0.61f
        val xHalf = ih * 0.21f
        canvas.drawLine(xCx - xHalf, cy - xHalf, xCx + xHalf, cy + xHalf, paint)
        canvas.drawLine(xCx - xHalf, cy + xHalf, xCx + xHalf, cy - xHalf, paint)
        paint.alpha = 255
    }

    /**
     * Draws the symmetric return-back arrow icon used on the left side of the
     * full-page bottom bar: starts on the top-left moving right, curves
     * clockwise downward around a semicircle on the right, returns left along
     * the bottom, and terminates in a 45-degree left-pointing arrowhead.
     */
    fun drawReturnBack(
        canvas: Canvas,
        centerX: Float,
        centerY: Float,
        widthPx: Float,
        heightPx: Float,
        strokePx: Float,
        pressed: Boolean,
        color: Int,
        alpha: Int,
        path: Path,
        arcRect: RectF,
        paint: Paint,
    ) {
        val stroke = max(1f, strokePx)
        val iw = max(1f, widthPx - stroke)
        val ih = max(1f, heightPx - stroke)
        val left = centerX - iw / 2f
        val right = centerX + iw / 2f
        val top = centerY - ih / 2f
        val bot = centerY + ih / 2f

        val arrowHalf = min(ih * 0.21f, iw * 0.23f)
        val topLineY = top + ih * 0.04f
        val botLineY = bot - arrowHalf
        val turnRadius = max(1f, (botLineY - topLineY) / 2f)
        val topStartX = left + iw * 0.08f
        val turnCenterX = max(topStartX, right - turnRadius)

        path.reset()
        path.moveTo(topStartX, topLineY)
        path.lineTo(turnCenterX, topLineY)
        arcRect.set(
            turnCenterX - turnRadius,
            topLineY,
            turnCenterX + turnRadius,
            botLineY,
        )
        path.arcTo(arcRect, -90f, 180f, false)
        path.lineTo(left, botLineY)

        paint.color = color
        paint.alpha = pressedAlpha(alpha, pressed)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = stroke
        canvas.drawPath(path, paint)

        path.reset()
        path.moveTo(left + arrowHalf, botLineY - arrowHalf)
        path.lineTo(left, botLineY)
        path.lineTo(left + arrowHalf, botLineY + arrowHalf)
        canvas.drawPath(path, paint)
        paint.alpha = 255
    }

    /**
     * Draws an SF-Symbol-style outline trash can (`trash`) used as the right-side
     * clear action on the clipboard page, optically balanced against [drawReturnBack].
     */
    fun drawTrash(
        canvas: Canvas,
        centerX: Float,
        centerY: Float,
        widthPx: Float,
        heightPx: Float,
        strokePx: Float,
        pressed: Boolean = false,
        color: Int,
        alpha: Int,
        path: Path,
        paint: Paint,
    ) {
        val stroke = max(1f, strokePx)
        val iw = max(1f, widthPx - stroke)
        val ih = max(1f, heightPx - stroke)
        val left = centerX - iw / 2f
        val right = centerX + iw / 2f
        val top = centerY - ih / 2f
        val bot = centerY + ih / 2f

        val lidY = top + ih * 0.17f
        val handleHalfW = iw * 0.21f
        val handleR = min(handleHalfW * 0.55f, (lidY - top) * 0.65f)

        val bodyTopLeft = left + iw * 0.10f
        val bodyTopRight = right - iw * 0.10f
        val bodyBotLeft = left + iw * 0.16f
        val bodyBotRight = right - iw * 0.16f
        val cornerR = min(iw * 0.14f, (bot - lidY) * 0.22f)

        paint.color = color
        paint.alpha = pressedAlpha(alpha, pressed)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = stroke

        // Top lid bar.
        canvas.drawLine(left, lidY, right, lidY, paint)

        // Centered handle arch above the lid.
        path.reset()
        path.moveTo(centerX - handleHalfW, lidY)
        path.lineTo(centerX - handleHalfW, top + handleR)
        path.quadTo(centerX - handleHalfW, top, centerX - handleHalfW + handleR, top)
        path.lineTo(centerX + handleHalfW - handleR, top)
        path.quadTo(centerX + handleHalfW, top, centerX + handleHalfW, top + handleR)
        path.lineTo(centerX + handleHalfW, lidY)
        canvas.drawPath(path, paint)

        // Tapered rounded bin body.
        path.reset()
        path.moveTo(bodyTopLeft, lidY)
        path.lineTo(bodyBotLeft, bot - cornerR)
        path.quadTo(bodyBotLeft, bot, bodyBotLeft + cornerR, bot)
        path.lineTo(bodyBotRight - cornerR, bot)
        path.quadTo(bodyBotRight, bot, bodyBotRight, bot - cornerR)
        path.lineTo(bodyTopRight, lidY)
        canvas.drawPath(path, paint)

        // Two subtle interior vertical ribs.
        val ribTopY = lidY + (bot - lidY) * 0.22f
        val ribBotY = bot - (bot - lidY) * 0.20f
        val ribTopDx = iw * 0.15f
        val ribBotDx = iw * 0.135f
        canvas.drawLine(centerX - ribTopDx, ribTopY, centerX - ribBotDx, ribBotY, paint)
        canvas.drawLine(centerX + ribTopDx, ribTopY, centerX + ribBotDx, ribBotY, paint)
        paint.alpha = 255
    }

    /**
     * Draws a soft, rounded upward send/paste arrow (`arrow.up` rounded style)
     * for the bottom-right action of the clipboard full-text viewer.
     */
    fun drawSendUp(
        canvas: Canvas,
        centerX: Float,
        centerY: Float,
        widthPx: Float,
        heightPx: Float,
        strokePx: Float,
        pressed: Boolean,
        color: Int,
        alpha: Int,
        path: Path,
        paint: Paint,
    ) {
        val stroke = max(1f, strokePx)
        val iw = max(1f, widthPx - stroke)
        val ih = max(1f, heightPx - stroke)
        val top = centerY - ih / 2f
        val bot = centerY + ih / 2f
        val wingHalf = iw / 2f
        val wingDrop = min(wingHalf * 0.92f, ih * 0.46f)
        val wingY = top + wingDrop
        val apexLeadX = wingHalf * 0.24f
        val apexLeadY = wingDrop * 0.24f

        paint.color = color
        paint.alpha = pressedAlpha(alpha, pressed)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = stroke

        // Vertical stem meeting the rounded apex seamlessly.
        canvas.drawLine(centerX, top + apexLeadY * 0.45f, centerX, bot, paint)

        // Rounded upward chevron head.
        path.reset()
        path.moveTo(centerX - wingHalf, wingY)
        path.lineTo(centerX - apexLeadX, top + apexLeadY)
        path.quadTo(centerX, top, centerX + apexLeadX, top + apexLeadY)
        path.lineTo(centerX + wingHalf, wingY)
        canvas.drawPath(path, paint)
        paint.alpha = 255
    }

    /**
     * Draws an SF-Symbol-style 5-point star (`star` / `star.fill`) used for the
     * clipboard Favorites tab and the top-right badge on favorite cards.
     */
    fun drawStar(
        canvas: Canvas,
        centerX: Float,
        centerY: Float,
        sizePx: Float,
        strokePx: Float,
        filled: Boolean,
        color: Int,
        alpha: Int,
        path: Path,
        paint: Paint,
    ) {
        val stroke = max(1f, strokePx)
        val outerR = max(1f, (sizePx - stroke) * 0.50f)
        val innerR = outerR * 0.44f
        // Optical vertical nudge: a 5-point star sits slightly low without it.
        val cy = centerY + outerR * 0.05f

        path.reset()
        for (i in 0 until 10) {
            val r = if (i % 2 == 0) outerR else innerR
            val px = centerX + r * STAR_COS[i]
            val py = cy + r * STAR_SIN[i]
            if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        path.close()

        paint.color = color
        paint.alpha = alpha
        paint.strokeWidth = stroke
        paint.style = if (filled) Paint.Style.FILL_AND_STROKE else Paint.Style.STROKE
        canvas.drawPath(path, paint)
        paint.alpha = 255
    }

    /**
     * Draws an SF-Symbol-style clipboard icon (`list.clipboard`) used for the
     * clipboard Recent tab in the bottom bar.
     */
    fun drawClipboard(
        canvas: Canvas,
        centerX: Float,
        centerY: Float,
        sizePx: Float,
        strokePx: Float,
        color: Int,
        alpha: Int,
        rect: RectF,
        paint: Paint,
    ) {
        val stroke = max(1f, strokePx)
        val bodyW = max(2f, sizePx * 0.72f - stroke)
        val bodyH = max(2f, sizePx * 0.84f - stroke)
        val left = centerX - bodyW / 2f
        val top = centerY - bodyH / 2f + sizePx * 0.06f
        val right = left + bodyW
        val bottom = top + bodyH
        val cornerR = bodyW * 0.18f

        paint.color = color
        paint.alpha = alpha
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = stroke

        rect.set(left, top, right, bottom)
        canvas.drawRoundRect(rect, cornerR, cornerR, paint)

        val tabW = bodyW * 0.46f
        val tabH = sizePx * 0.19f
        rect.set(
            centerX - tabW / 2f,
            top - tabH * 0.48f,
            centerX + tabW / 2f,
            top + tabH * 0.52f,
        )
        canvas.drawRoundRect(rect, tabH * 0.32f, tabH * 0.32f, paint)

        val lineLeft = left + bodyW * 0.24f
        val lineRight = right - bodyW * 0.24f
        canvas.drawLine(lineLeft, top + bodyH * 0.44f, lineRight, top + bodyH * 0.44f, paint)
        canvas.drawLine(lineLeft, top + bodyH * 0.68f, lineRight, top + bodyH * 0.68f, paint)
        paint.alpha = 255
    }

    /**
     * Draws the iOS 18 Globe icon (`globe`): outer circle, center vertical
     * meridian, inner vertical ellipse, equator, and two curved latitude arcs
     * bowing slightly toward the equator at the center (matching SF Symbols).
     */
    fun drawGlobe(
        canvas: Canvas,
        rect: RectF,
        alpha: Int,
        icons: KeyIconMetrics,
        theme: KeyboardTheme,
        path: Path,
        ovalRect: RectF,
        paint: Paint,
        sizeScale: Float = 1f,
    ) {
        val stroke = max(1f, icons.globeStrokePx)
        val r = max(1f, (icons.globeDiameterPx * sizeScale - stroke) / 2f)
        val cx = rect.centerX()
        val cy = rect.centerY()

        paint.color = theme.text
        paint.alpha = alpha
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = stroke

        // Outer circle, vertical axis, inner meridian ellipse, and equator.
        canvas.drawCircle(cx, cy, r, paint)
        canvas.drawLine(cx, cy - r, cx, cy + r, paint)
        ovalRect.set(cx - r * 0.50f, cy - r, cx + r * 0.50f, cy + r)
        canvas.drawOval(ovalRect, paint)
        canvas.drawLine(cx - r, cy, cx + r, cy, paint)

        // Curved northern & southern latitude arcs meeting the circle at +/-0.55r
        // and dipping to +/-0.475r at the vertical meridian.
        val yEdge = r * 0.55f
        val xEdge = r * sqrt(1f - 0.55f * 0.55f)
        val yCtrl = r * 0.40f

        path.reset()
        path.moveTo(cx - xEdge, cy - yEdge)
        path.quadTo(cx, cy - yCtrl, cx + xEdge, cy - yEdge)
        path.moveTo(cx - xEdge, cy + yEdge)
        path.quadTo(cx, cy + yCtrl, cx + xEdge, cy + yEdge)
        canvas.drawPath(path, paint)
        paint.alpha = 255
    }
    /**
     * Draws the iOS-style emoji smiley icon: outlined circle, filled oval eyes
     * and a filled crescent smiling mouth.
     */
    fun drawEmoji(
        canvas: Canvas,
        rect: RectF,
        alpha: Int,
        icons: KeyIconMetrics,
        theme: KeyboardTheme,
        path: Path,
        ovalRect: RectF,
        paint: Paint,
        cutoutColor: Int = 0,
    ) {
        val previousStyle = paint.style
        val previousStrokeWidth = paint.strokeWidth
        val stroke = max(1f, icons.globeStrokePx)
        val r = max(1f, (icons.globeDiameterPx - stroke) / 2f)
        val cx = rect.centerX()
        val cy = rect.centerY()
        // Light theme follows the outline reference; dark theme follows its
        // solid-face reference, with eyes and mouth knocked back out in the
        // key's own fill colour so the glyph sits cleanly on any key cap.
        val filled = theme.isDark
        val featureColor = if (filled) {
            if (cutoutColor != 0) cutoutColor else theme.background
        } else {
            theme.text
        }
        paint.color = theme.text
        paint.alpha = alpha
        if (filled) {
            paint.style = Paint.Style.FILL
            canvas.drawCircle(cx, cy, r + stroke * 0.5f, paint)
        } else {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = stroke
            canvas.drawCircle(cx, cy, r, paint)
        }
        // Filled round eyes matching the reference smiley proportions.
        paint.style = Paint.Style.FILL
        paint.color = featureColor
        paint.alpha = if (filled) 255 else alpha
        val eyeRx = r * 0.125f
        val eyeRy = r * 0.125f
        val eyeY = cy - r * 0.35f
        val eyeOffsetX = r * (if (filled) 0.37f else 0.335f)
        ovalRect.set(cx - eyeOffsetX - eyeRx, eyeY - eyeRy, cx - eyeOffsetX + eyeRx, eyeY + eyeRy)
        canvas.drawOval(ovalRect, paint)
        ovalRect.set(cx + eyeOffsetX - eyeRx, eyeY - eyeRy, cx + eyeOffsetX + eyeRx, eyeY + eyeRy)
        canvas.drawOval(ovalRect, paint)
        // Filled open grin. Draw the mouth as two simple closed regions (upper
        // lip band and lower lip with side rims) instead of one even-odd path
        // with a hole: simple contours keep their anti-aliasing on GPU
        // canvases, and the rounded tooth strip reads cleanly at key size.
        val mouthHalfW = r * 0.70f
        val mouthTopY = cy + r * (if (filled) 0.06f else 0.095f)
        val mouthTopControlY = cy + r * (if (filled) 0.20f else 0.28f)
        val mouthBottomY = cy + r * (if (filled) 0.715f else 0.8025f)
        val mouthRy = mouthBottomY - mouthTopY
        val kappa = 0.5523f
        val teethHalfW = r * (if (filled) 0.50f else 0.47f)
        val teethTopY = cy + r * (if (filled) 0.14f else 0.28f)
        val teethTopControlY = cy + r * (if (filled) 0.30f else 0.38f)
        val teethBottomY = cy + r * (if (filled) 0.30f else 0.3675f)
        val teethBottomControlY = cy + r * (if (filled) 0.49f else 0.56f)
        val teethCapR = r * (if (filled) 0.07f else 0.055f)
        val teethCapKappa = kappa * teethCapR
        val teethMidY = (teethTopY + teethBottomY) * 0.5f
        val rightCapX = cx + teethHalfW + teethCapR
        val leftCapX = cx - teethHalfW - teethCapR
        // Upper lip: between the outer top curve and the tooth strip's top edge.
        path.reset()
        path.moveTo(cx - mouthHalfW, mouthTopY)
        path.quadTo(cx, mouthTopControlY, cx + mouthHalfW, mouthTopY)
        path.lineTo(cx + teethHalfW, teethTopY)
        path.quadTo(cx, teethTopControlY, cx - teethHalfW, teethTopY)
        path.close()
        canvas.drawPath(path, paint)
        // Lower lip plus the side rims wrapping around the tooth strip's
        // rounded ends.
        path.reset()
        path.moveTo(cx - mouthHalfW, mouthTopY)
        path.cubicTo(
            cx - mouthHalfW,
            mouthTopY + kappa * mouthRy,
            cx - kappa * mouthHalfW,
            mouthBottomY,
            cx,
            mouthBottomY,
        )
        path.cubicTo(
            cx + kappa * mouthHalfW,
            mouthBottomY,
            cx + mouthHalfW,
            mouthTopY + kappa * mouthRy,
            cx + mouthHalfW,
            mouthTopY,
        )
        path.lineTo(cx + teethHalfW, teethTopY)
        path.cubicTo(
            cx + teethHalfW + teethCapKappa,
            teethTopY,
            rightCapX,
            teethMidY - teethCapKappa,
            rightCapX,
            teethMidY,
        )
        path.cubicTo(
            rightCapX,
            teethMidY + teethCapKappa,
            cx + teethHalfW + teethCapKappa,
            teethBottomY,
            cx + teethHalfW,
            teethBottomY,
        )
        path.quadTo(cx, teethBottomControlY, cx - teethHalfW, teethBottomY)
        path.cubicTo(
            cx - teethHalfW - teethCapKappa,
            teethBottomY,
            leftCapX,
            teethMidY + teethCapKappa,
            leftCapX,
            teethMidY,
        )
        path.cubicTo(
            leftCapX,
            teethMidY - teethCapKappa,
            cx - teethHalfW - teethCapKappa,
            teethTopY,
            cx - teethHalfW,
            teethTopY,
        )
        path.close()
        canvas.drawPath(path, paint)
        paint.color = theme.text
        paint.alpha = 255
        paint.style = previousStyle
        paint.strokeWidth = previousStrokeWidth
    }
    /**
     * Draws the fullscreen layout's dismiss-keyboard icon: a rounded keyboard
     * outline (two rows of six keys, a bottom row with a wide space bar) with
     * a downward chevron underneath, matching the reference illustration.
     */
    fun drawHideKeyboard(
        canvas: Canvas,
        rect: RectF,
        alpha: Int,
        icons: KeyIconMetrics,
        theme: KeyboardTheme,
        path: Path,
        ovalRect: RectF,
        paint: Paint,
        sizeScale: Float = 1f,
    ) {
        val previousStyle = paint.style
        val previousStrokeWidth = paint.strokeWidth
        val stroke = max(1f, icons.globeStrokePx * 0.9f)
        val width = max(1f, icons.globeDiameterPx * 1.15f * sizeScale)
        val cx = rect.centerX()
        val cy = rect.centerY()
        val left = cx - width / 2f
        val top = cy - width * 0.425f
        val keyboardHeight = width * 0.61f
        val keyboardBottom = top + keyboardHeight
        paint.color = theme.text
        paint.alpha = alpha
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = stroke
        paint.strokeCap = Paint.Cap.BUTT
        paint.strokeJoin = Paint.Join.MITER
        // Rounded keyboard outline.
        ovalRect.set(left, top, left + width, keyboardBottom)
        val corner = width * 0.09f
        canvas.drawRoundRect(ovalRect, corner, corner, paint)
        // Keys: 6 + 6 in the first two rows, then key + space bar + key.
        paint.style = Paint.Style.FILL
        val innerLeft = left + width * 0.135f
        val innerWidth = width * 0.74f
        val keyWidth = width * 0.0714f
        val keyHeight = width * 0.0714f
        val gap = (innerWidth - 6f * keyWidth) / 5f
        val rowPitch = width * 0.132f
        val rowTop = top + width * 0.143f
        val keyRadius = keyWidth * 0.32f
        for (row in 0 until 2) {
            val ky = rowTop + row * rowPitch
            for (col in 0 until 6) {
                val kx = innerLeft + col * (keyWidth + gap)
                ovalRect.set(kx, ky, kx + keyWidth, ky + keyHeight)
                canvas.drawRoundRect(ovalRect, keyRadius, keyRadius, paint)
            }
        }
        val thirdY = rowTop + 2f * rowPitch
        ovalRect.set(innerLeft, thirdY, innerLeft + keyWidth, thirdY + keyHeight)
        canvas.drawRoundRect(ovalRect, keyRadius, keyRadius, paint)
        val rightKeyX = innerLeft + 5f * (keyWidth + gap)
        ovalRect.set(rightKeyX, thirdY, rightKeyX + keyWidth, thirdY + keyHeight)
        canvas.drawRoundRect(ovalRect, keyRadius, keyRadius, paint)
        val spaceX = innerLeft + keyWidth + gap
        val spaceWidth = 4f * keyWidth + 3f * gap
        ovalRect.set(spaceX, thirdY, spaceX + spaceWidth, thirdY + keyHeight)
        canvas.drawRoundRect(ovalRect, keyRadius, keyRadius, paint)
        // Downward chevron below the keyboard.
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = stroke
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND
        val chevronHalf = width * 0.24f
        val chevronTop = keyboardBottom + width * 0.14f
        val chevronTip = keyboardBottom + width * 0.215f
        path.reset()
        path.moveTo(cx - chevronHalf, chevronTop)
        path.lineTo(cx, chevronTip)
        path.lineTo(cx + chevronHalf, chevronTop)
        canvas.drawPath(path, paint)
        paint.strokeCap = Paint.Cap.BUTT
        paint.strokeJoin = Paint.Join.MITER
        paint.alpha = 255
        paint.style = previousStyle
        paint.strokeWidth = previousStrokeWidth
    }
}
