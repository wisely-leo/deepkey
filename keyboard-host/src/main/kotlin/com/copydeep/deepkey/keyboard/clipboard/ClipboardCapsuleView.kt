package com.copydeep.deepkey.keyboard.clipboard

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import com.copydeep.deepkey.keyboard.KeyboardMetrics
import com.copydeep.deepkey.keyboard.core.FeedbackEvent
import com.copydeep.deepkey.keyboard.theme.FloatingSurfaceShadows
import com.copydeep.deepkey.keyboard.theme.KeyIcons
import com.copydeep.deepkey.keyboard.theme.KeyboardText
import com.copydeep.deepkey.keyboard.theme.KeyboardTheme
import com.copydeep.deepkey.keyboard.theme.SystemTypefaces
import com.copydeep.deepkey.keyboard.tuning.KeyboardTuning
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * Transparent header-band overlay that draws the floating quick-paste capsule
 * above [com.copydeep.deepkey.keyboard.KeyboardView].
 *
 * Only touches inside the visible pill are consumed; all surrounding pixels
 * remain transparent and pass through via `TOUCHABLE_INSETS_REGION` in
 * `DeepKeyService.onComputeInsets`.
 */
class ClipboardCapsuleView @JvmOverloads constructor(
    context: Context,
    private val tuning: KeyboardTuning = KeyboardTuning.Default,
) : View(context) {

    var onPaste: ((String) -> Unit)? = null
    var onDismiss: (() -> Unit)? = null
    var onFeedback: ((FeedbackEvent) -> Unit)? = null
    var onTouchableBoundsChanged: (() -> Unit)? = null

    private val shadows = FloatingSurfaceShadows()
    private val pressFill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.LEFT
        typeface = SystemTypefaces.medium
    }

    private val pillPath = Path()
    private val pillRect = RectF()
    private val iconRect = RectF()
    private val pressRect = RectF()
    private val fontMetrics = Paint.FontMetrics()
    private val interpolator = DecelerateInterpolator()

    private var rawText: String = ""
    private var previewText: String = ""
    private var displayText: String = ""
    private var metrics: KeyboardMetrics? = null
    private var theme: KeyboardTheme = KeyboardTheme.Light
    private var headerHeightPx: Int = HEADER_HEIGHT_UNSET
    private var lastComputedWidth: Int = -1
    private var textBaselineOffset: Float = 0f

    private var capsuleActive = false
    private var renderingVisible = false
    private var fadeGeneration = 0

    private var iconCenterX = 0f
    private var iconSizePx = 0f
    private var iconStrokePx = 0f
    private var textStartX = 0f
    private var dividerX = 0f
    private var dividerInsetY = 0f
    private var dividerStrokePx = 0f
    private var closeCenterX = 0f
    private var closeHalfSpanPx = 0f
    private var closeStrokePx = 0f

    private var pointerId = -1
    private var downZone = ZONE_NONE
    private var pressedZone = ZONE_NONE

    val isCapsuleActive: Boolean get() = capsuleActive

    fun desiredHeaderHeightPx(metrics: KeyboardMetrics): Int {
        val toast = metrics.appearance.toast
        val shadowPad = metrics.appearance.elevation.shadowPaddingPx
        return ceil(toast.heightPx + toast.topGapPx + shadowPad).toInt()
    }

    fun desiredBottomOverlapPx(metrics: KeyboardMetrics): Int =
        ceil(metrics.appearance.elevation.shadowPaddingPx).toInt()

    fun show(
        text: String,
        metrics: KeyboardMetrics,
        theme: KeyboardTheme,
        animate: Boolean = true,
    ) {
        if (text.isBlank()) return
        if (capsuleActive &&
            rawText == text &&
            this.metrics == metrics &&
            this.theme == theme &&
            lastComputedWidth == width &&
            !pillRect.isEmpty
        ) {
            return
        }
        val wasActive = capsuleActive
        fadeGeneration++
        animate().cancel()
        rawText = text
        previewText = ClipboardPageLayout.formatSingleLine(text)
        this.metrics = metrics
        this.theme = theme
        capsuleActive = true
        renderingVisible = true
        resetTouch()
        recomputeGeometry()
        onTouchableBoundsChanged?.invoke()
        if (animate && !wasActive) {
            alpha = 0f
            animate()
                .alpha(1f)
                .setDuration(tuning.animation.clipboardCapsuleFadeInMs)
                .setInterpolator(interpolator)
                .withEndAction(null)
                .start()
        } else {
            alpha = 1f
        }
        invalidate()
    }

    fun updateLayout(
        metrics: KeyboardMetrics,
        theme: KeyboardTheme,
        headerHeightPx: Int = this.headerHeightPx,
    ) {
        val geometrySame = this.metrics == metrics &&
            this.headerHeightPx == headerHeightPx &&
            lastComputedWidth == width
        val themeSame = this.theme == theme
        if (geometrySame && themeSame) return

        this.metrics = metrics
        this.theme = theme
        this.headerHeightPx = headerHeightPx
        if (!renderingVisible) return

        if (!geometrySame) {
            val prevLeft = pillRect.left
            val prevTop = pillRect.top
            val prevRight = pillRect.right
            val prevBottom = pillRect.bottom
            recomputeGeometry()
            if (capsuleActive &&
                (pillRect.left != prevLeft ||
                    pillRect.top != prevTop ||
                    pillRect.right != prevRight ||
                    pillRect.bottom != prevBottom)
            ) {
                onTouchableBoundsChanged?.invoke()
            }
        }
        invalidate()
    }

    fun hide(animate: Boolean = false) {
        val wasActive = capsuleActive
        val wasVisible = renderingVisible
        if (!wasActive && !wasVisible) return
        val token = ++fadeGeneration
        animate().cancel()
        capsuleActive = false
        resetTouch()
        if (wasActive) {
            onTouchableBoundsChanged?.invoke()
        }
        if (animate && wasVisible && alpha > 0f) {
            animate()
                .alpha(0f)
                .setDuration(tuning.animation.clipboardCapsuleFadeOutMs)
                .setInterpolator(interpolator)
                .withEndAction {
                    if (token == fadeGeneration) {
                        clearContent()
                        alpha = 1f
                        invalidate()
                    }
                }
                .start()
        } else {
            clearContent()
            alpha = 1f
            invalidate()
        }
    }

    /**
     * Populates [out] with the touchable pill bounds in this view's local
     * coordinates when the capsule is actively shown, excluding soft shadow
     * padding so touches beside the pill pass straight through to the app.
     */
    fun pillBoundsInView(out: Rect): Boolean {
        if (!capsuleActive || pillRect.isEmpty) return false
        out.set(
            floor(pillRect.left).toInt(),
            floor(pillRect.top).toInt(),
            ceil(pillRect.right).toInt(),
            ceil(pillRect.bottom).toInt(),
        )
        return !out.isEmpty
    }

    /**
     * Top Y (in this view's local coordinates) of the visual band reserved for
     * the active capsule when lifting the underlying app via `onComputeInsets`.
     * Mirrors the bottom `topGap` above the pill so the capsule stays vertically
     * centered between the keyboard top edge and the lifted app input bar.
     */
    fun liftedBandTopInView(): Int {
        val currentMetrics = metrics ?: return 0
        if (!capsuleActive || pillRect.isEmpty) return headerHeightPx.coerceAtLeast(0)
        val topGap = currentMetrics.appearance.toast.topGapPx
        return floor(pillRect.top - topGap).toInt().coerceAtLeast(0)
    }

    override fun onDetachedFromWindow() {
        fadeGeneration++
        animate().cancel()
        resetTouch()
        if (!capsuleActive) {
            clearContent()
        }
        alpha = 1f
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (renderingVisible) {
            recomputeGeometry()
            if (capsuleActive) {
                onTouchableBoundsChanged?.invoke()
            }
            invalidate()
        }
    }

    override fun onDraw(canvas: Canvas) {
        if (!renderingVisible || pillRect.isEmpty) return
        val currentMetrics = metrics ?: return
        shadows.ensure(theme, currentMetrics.appearance.elevation)
        // drawCardElevation paints ambient shadow + contact shadow with opaque theme.key fill.
        shadows.drawCardElevation(canvas, pillPath)

        if (pressedZone != ZONE_NONE) {
            if (pressedZone == ZONE_PASTE) {
                pressRect.set(pillRect.left, pillRect.top, dividerX, pillRect.bottom)
            } else {
                pressRect.set(dividerX, pillRect.top, pillRect.right, pillRect.bottom)
            }
            if (pressRect.width() > 0f && pressRect.height() > 0f) {
                val save = canvas.save()
                canvas.clipPath(pillPath)
                pressFill.color = theme.pressOverlay
                canvas.drawRect(pressRect, pressFill)
                canvas.restoreToCount(save)
            }
        }

        val cy = pillRect.centerY()

        // Left clipboard icon.
        KeyIcons.drawClipboard(
            canvas = canvas,
            centerX = iconCenterX,
            centerY = cy,
            sizePx = iconSizePx,
            strokePx = iconStrokePx,
            color = theme.emojiIcon,
            alpha = 230,
            rect = iconRect,
            paint = iconPaint,
        )

        // Single-line ellipsized clipboard preview.
        if (displayText.isNotEmpty() && dividerX > textStartX) {
            val textSave = canvas.save()
            canvas.clipRect(textStartX, pillRect.top, dividerX, pillRect.bottom)
            textPaint.color = theme.text
            canvas.drawText(displayText, textStartX, cy + textBaselineOffset, textPaint)
            canvas.restoreToCount(textSave)
        }

        // Hairline separator between paste body and close button.
        if (dividerX > pillRect.left && dividerX < pillRect.right) {
            dividerPaint.color = theme.suggestionDivider
            dividerPaint.strokeWidth = dividerStrokePx
            canvas.drawLine(
                dividerX,
                pillRect.top + dividerInsetY,
                dividerX,
                pillRect.bottom - dividerInsetY,
                dividerPaint,
            )
        }

        // Right close (`x`) vector icon.
        iconPaint.color = theme.emojiIcon
        iconPaint.alpha = if (pressedZone == ZONE_DISMISS) 255 else 210
        iconPaint.style = Paint.Style.STROKE
        iconPaint.strokeWidth = closeStrokePx
        canvas.drawLine(
            closeCenterX - closeHalfSpanPx,
            cy - closeHalfSpanPx,
            closeCenterX + closeHalfSpanPx,
            cy + closeHalfSpanPx,
            iconPaint,
        )
        canvas.drawLine(
            closeCenterX + closeHalfSpanPx,
            cy - closeHalfSpanPx,
            closeCenterX - closeHalfSpanPx,
            cy + closeHalfSpanPx,
            iconPaint,
        )
        iconPaint.alpha = 255
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!capsuleActive || pillRect.isEmpty) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val hadPressed = pressedZone != ZONE_NONE
                if (pointerId >= 0) {
                    resetTouch()
                }
                val idx = event.actionIndex
                val zone = zoneAt(event.getX(idx), event.getY(idx))
                if (zone == ZONE_NONE) {
                    if (hadPressed) invalidate()
                    return false
                }
                pointerId = event.getPointerId(idx)
                downZone = zone
                pressedZone = zone
                onFeedback?.invoke(FeedbackEvent.HAPTIC_TAP)
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (pointerId < 0 || downZone == ZONE_NONE) return false
                val idx = event.findPointerIndex(pointerId)
                if (idx < 0) return true
                val zone = zoneAt(event.getX(idx), event.getY(idx))
                if (pressedZone != ZONE_NONE && zone != downZone) {
                    pressedZone = ZONE_NONE
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_POINTER_UP,
            -> {
                if (pointerId < 0) return false
                if (event.getPointerId(event.actionIndex) != pointerId) return true
                val idx = event.findPointerIndex(pointerId)
                val x = if (idx >= 0) event.getX(idx) else -1f
                val y = if (idx >= 0) event.getY(idx) else -1f
                val committedZone = if (pressedZone == downZone && zoneAt(x, y) == downZone) {
                    downZone
                } else {
                    ZONE_NONE
                }
                val textToPaste = rawText
                resetTouch()
                invalidate()
                when (committedZone) {
                    ZONE_PASTE -> {
                        performClick()
                        if (textToPaste.isNotEmpty()) onPaste?.invoke(textToPaste)
                    }
                    ZONE_DISMISS -> {
                        performClick()
                        onDismiss?.invoke()
                    }
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                if (pointerId < 0) return false
                resetTouch()
                invalidate()
                return true
            }
        }
        return pointerId >= 0
    }

    private fun zoneAt(x: Float, y: Float): Int {
        if (!pillRect.contains(x, y)) return ZONE_NONE
        return if (x >= dividerX) ZONE_DISMISS else ZONE_PASTE
    }

    private fun recomputeGeometry() {
        val currentMetrics = metrics
        if (currentMetrics == null || width <= 0 || previewText.isEmpty()) {
            lastComputedWidth = width
            pillRect.setEmpty()
            displayText = ""
            return
        }
        lastComputedWidth = width
        val toast = currentMetrics.appearance.toast
        val capsule = currentMetrics.appearance.clipboardCapsule
        val pillHeight = toast.heightPx
        val topGap = toast.topGapPx
        val effectiveHeader = if (headerHeightPx >= 0) {
            headerHeightPx.toFloat()
        } else {
            desiredHeaderHeightPx(currentMetrics).toFloat()
        }
        if (effectiveHeader < pillHeight + topGap) {
            pillRect.setEmpty()
            pillPath.reset()
            displayText = ""
            return
        }
        val pillBottom = effectiveHeader - topGap
        val pillTop = pillBottom - pillHeight

        val leftPad = capsule.leftPadPx
        iconSizePx = capsule.iconSizePx
        iconStrokePx = max(1f, capsule.iconStrokePx)
        val iconTextGap = capsule.iconTextGapPx
        val textDividerGap = capsule.textDividerGapPx
        dividerStrokePx = max(1f, capsule.dividerStrokePx)
        dividerInsetY = pillHeight * capsule.dividerInsetRatio
        val closeWidth = capsule.closeWidthPx
        closeHalfSpanPx = capsule.closeIconSizePx * 0.5f
        closeStrokePx = max(1f, capsule.closeStrokePx)

        val chromeWidth = leftPad + iconSizePx + iconTextGap + textDividerGap + closeWidth
        val sideMargin = toast.sideMarginPx
        val hostWidth = width.toFloat()
        val effectiveMinWidth = min(capsule.minWidthPx, hostWidth)
        val contentBound = min(currentMetrics.contentWidthPx, hostWidth)
        val maxPillWidth = min(
            hostWidth,
            max(
                effectiveMinWidth,
                min(contentBound - 2f * sideMargin, currentMetrics.contentWidthPx * capsule.maxContentWidthRatio),
            ),
        )
        val maxTextWidth = max(1f, maxPillWidth - chromeWidth)

        textPaint.textSize = toast.fontSizePx
        textPaint.getFontMetrics(fontMetrics)
        textBaselineOffset = -(fontMetrics.ascent + fontMetrics.descent) * 0.5f
        displayText = KeyboardText.ellipsize(textPaint, previewText, maxTextWidth)
        val textWidth = textPaint.measureText(displayText)
        val pillWidth = (chromeWidth + textWidth).coerceIn(effectiveMinWidth, maxPillWidth)

        val safeSideMargin = min(sideMargin, max(0f, (hostWidth - pillWidth) * 0.5f))
        val centerX = currentMetrics.contentLeftPx + currentMetrics.contentWidthPx * 0.5f
        val maxLeft = max(safeSideMargin, hostWidth - pillWidth - safeSideMargin)
        val pillLeft = (centerX - pillWidth * 0.5f).coerceIn(safeSideMargin, maxLeft)

        pillRect.set(pillLeft, pillTop, pillLeft + pillWidth, pillBottom)
        val radius = pillRect.height() / 2f
        pillPath.reset()
        pillPath.addRoundRect(pillRect, radius, radius, Path.Direction.CW)
        val effectiveCloseWidth = min(closeWidth, pillWidth)
        iconCenterX = pillLeft + leftPad + iconSizePx * 0.5f
        textStartX = pillLeft + leftPad + iconSizePx + iconTextGap
        dividerX = (pillRect.right - effectiveCloseWidth).coerceIn(pillRect.left, pillRect.right)
        closeCenterX = (dividerX + effectiveCloseWidth * 0.5f - capsule.closeOpticalNudgePx)
            .coerceIn(dividerX, pillRect.right)
    }

    private fun clearContent() {
        renderingVisible = false
        lastComputedWidth = -1
        rawText = ""
        previewText = ""
        displayText = ""
        pillRect.setEmpty()
        pillPath.reset()
    }

    private fun resetTouch() {
        pointerId = -1
        downZone = ZONE_NONE
        pressedZone = ZONE_NONE
    }

    internal companion object {
        const val HEADER_HEIGHT_UNSET = -1
        private const val ZONE_NONE = 0
        private const val ZONE_PASTE = 1
        private const val ZONE_DISMISS = 2
    }
}
