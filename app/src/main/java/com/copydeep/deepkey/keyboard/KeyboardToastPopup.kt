package com.copydeep.deepkey.keyboard

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.os.Handler
import android.view.View
import android.view.animation.DecelerateInterpolator
import com.copydeep.deepkey.keyboard.appearance.FloatingSurfaceShadows
import kotlin.math.max
import kotlin.math.min

private class KeyboardToastView(context: Context) : View(context) {

    private val shadows = FloatingSurfaceShadows()
    private val pillFill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = SystemTypefaces.medium
    }
    private val pillPath = Path()
    private val textBounds = Rect()
    private val fontMetrics = Paint.FontMetrics()

    private var message: String = ""
    private var pillWidth = 0f
    private var pillHeight = 0f
    private var frame: OverlayWindowFrame? = null
    private var theme: KeyboardTheme = KeyboardTheme.Light
    private var metrics: KeyboardMetrics? = null
    private var fittedTextSizePx = 0f

    fun measureTextWidth(text: String, fontSizePx: Float): Float {
        textPaint.textSize = fontSizePx
        return textPaint.measureText(text)
    }

    fun configure(
        message: String,
        pillWidth: Float,
        pillHeight: Float,
        horizontalPaddingPx: Float,
        baseFontSizePx: Float,
        frame: OverlayWindowFrame,
        theme: KeyboardTheme,
        metrics: KeyboardMetrics,
    ) {
        this.message = message
        this.pillWidth = pillWidth
        this.pillHeight = pillHeight
        this.frame = frame
        this.theme = theme
        this.metrics = metrics
        val maxTextWidth = max(1f, pillWidth - 2f * horizontalPaddingPx)
        textPaint.textSize = baseFontSizePx
        fittedTextSizePx = KeyboardText.fitTextSize(
            paint = textPaint,
            text = message,
            baseSizePx = baseFontSizePx,
            maxWidthPx = maxTextWidth,
            minScale = MIN_TEXT_FIT_SCALE,
        )
        requestLayout()
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val current = frame
        setMeasuredDimension(current?.windowWidth ?: 0, current?.windowHeight ?: 0)
    }

    override fun onDraw(canvas: Canvas) {
        val currentFrame = frame ?: return
        val currentMetrics = metrics ?: return
        if (pillWidth <= 0f || pillHeight <= 0f || message.isEmpty()) return

        shadows.ensure(theme, currentMetrics.appearance.elevation)

        canvas.save()
        canvas.translate(currentFrame.drawOffsetX, currentFrame.drawOffsetY)

        val radius = pillHeight / 2f
        pillPath.reset()
        pillPath.addRoundRect(0f, 0f, pillWidth, pillHeight, radius, radius, Path.Direction.CW)
        shadows.drawCardElevation(canvas, pillPath)

        pillFill.color = theme.popupBackground
        canvas.drawPath(pillPath, pillFill)

        textPaint.color = theme.popupText
        textPaint.textSize = fittedTextSizePx
        textPaint.getFontMetrics(fontMetrics)
        val baselineOffset = -(fontMetrics.ascent + fontMetrics.descent) / 2f
        val drawX = KeyboardText.inkCenteredX(textPaint, message, pillWidth / 2f, textBounds)
        canvas.drawText(message, drawX, pillHeight / 2f + baselineOffset, textPaint)

        canvas.restore()
    }

    private companion object {
        const val MIN_TEXT_FIT_SCALE = 0.72f
    }
}

/**
 * Lightweight, permission-free iOS-styled floating capsule toast attached to
 * [KeyboardView] via [OverlayPopupWindow]. Replaces system [android.widget.Toast]
 * inside the IME window, where Android 13+ suppresses toasts whenever the user
 * has not granted `POST_NOTIFICATIONS`.
 */
internal class KeyboardToastPopup(
    private val host: View,
    handler: Handler,
) {
    private val contentView = KeyboardToastView(host.context)
    private val overlay = OverlayPopupWindow(host, contentView, TAG)
    private val dismissTimer = DelayedTimer(handler)
    private val interpolator = DecelerateInterpolator()
    private var generation = 0

    fun show(
        message: String,
        metrics: KeyboardMetrics,
        theme: KeyboardTheme,
    ) {
        if (message.isBlank() || host.width <= 0) return

        val pt = metrics.appearance.visualPtPx
        val height = HEIGHT_PT * pt
        val horizontalPad = HORIZONTAL_PAD_PT * pt
        val sideMargin = SIDE_MARGIN_PT * pt
        val topGap = TOP_GAP_PT * pt
        val fontSize = FONT_SIZE_PT * pt

        val maxWidth = max(height, min(metrics.contentWidthPx, host.width.toFloat()) - 2f * sideMargin)
        val textWidth = contentView.measureTextWidth(message, fontSize)
        val width = (textWidth + 2f * horizontalPad).coerceIn(MIN_WIDTH_PT * pt, maxWidth)

        val centerX = metrics.contentLeftPx + metrics.contentWidthPx / 2f
        val maxLeft = max(sideMargin, host.width - width - sideMargin)
        val left = (centerX - width / 2f).coerceIn(sideMargin, maxLeft)
        val top = -height - topGap

        val frame = OverlayPopupWindow.computeFrame(
            contentLeft = left,
            contentTop = top,
            contentWidth = width,
            contentHeight = height,
            paddingPx = metrics.appearance.elevation.shadowPaddingPx,
        )

        val token = ++generation
        dismissTimer.cancel()
        contentView.animate().cancel()
        val wasShowing = overlay.isShowing

        contentView.configure(
            message = message,
            pillWidth = width,
            pillHeight = height,
            horizontalPaddingPx = horizontalPad,
            baseFontSizePx = fontSize,
            frame = frame,
            theme = theme,
            metrics = metrics,
        )
        if (!overlay.canReuse(frame)) {
            overlay.show(frame)
        }
        if (!overlay.isShowing) return

        if (!wasShowing) {
            contentView.alpha = 0f
        }
        contentView.animate()
            .alpha(1f)
            .setDuration(if (wasShowing) REPLACE_FADE_MS else FADE_IN_MS)
            .setInterpolator(interpolator)
            .withEndAction(null)
            .start()

        dismissTimer.schedule(HOLD_DURATION_MS) {
            if (token != generation || !overlay.isShowing) return@schedule
            contentView.animate()
                .alpha(0f)
                .setDuration(FADE_OUT_MS)
                .setInterpolator(interpolator)
                .withEndAction {
                    if (token == generation) {
                        overlay.dismiss()
                        contentView.alpha = 1f
                    }
                }
                .start()
        }
    }

    fun dismiss() {
        generation++
        dismissTimer.cancel()
        contentView.animate().cancel()
        overlay.dismiss()
        contentView.alpha = 1f
    }

    private companion object {
        const val TAG = "KeyboardToastPopup"
        const val HEIGHT_PT = 36f
        const val MIN_WIDTH_PT = 88f
        const val HORIZONTAL_PAD_PT = 18f
        const val SIDE_MARGIN_PT = 16f
        const val TOP_GAP_PT = 12f
        const val FONT_SIZE_PT = 14.5f
        const val FADE_IN_MS = 140L
        const val REPLACE_FADE_MS = 80L
        const val HOLD_DURATION_MS = 1450L
        const val FADE_OUT_MS = 220L
    }
}
