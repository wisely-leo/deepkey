package com.copydeep.deepkey.keyboard

import android.content.Context
import android.graphics.Canvas
import android.view.View
import com.copydeep.deepkey.keyboard.appearance.FloatingMenuPainter
import kotlin.math.max

/**
 * View container for the globe long-press menu (Clipboard, Emoji, Hide),
 * delegating all drawing to [FloatingMenuPainter].
 */
internal class LanguageMenuView(context: Context) : View(context) {

    private val painter = FloatingMenuPainter()
    private val labelAt: (Int) -> String = { labels[it] }

    private var placement = LanguageMenuPlacement(0f, 0f, 0f, 0f, 0)
    private var theme = KeyboardTheme.Light
    private var metrics: KeyboardMetrics? = null
    private var labels: List<String> = emptyList()
    private var selected = 0
    private var measuredWindowWidth = 0
    private var measuredWindowHeight = 0
    private var drawOffsetX = 0f
    private var drawOffsetY = 0f

    fun configure(
        placement: LanguageMenuPlacement,
        frame: OverlayWindowFrame,
        theme: KeyboardTheme,
        metrics: KeyboardMetrics,
        labels: List<String>,
        selected: Int,
    ) {
        this.placement = placement
        this.measuredWindowWidth = frame.windowWidth
        this.measuredWindowHeight = frame.windowHeight
        this.drawOffsetX = frame.drawOffsetX
        this.drawOffsetY = frame.drawOffsetY
        this.theme = theme
        this.metrics = metrics
        this.labels = labels
        this.selected = selected.coerceIn(0, max(0, labels.lastIndex))
        requestLayout()
        invalidate()
    }

    fun updateSelection(selected: Int) {
        val clamped = selected.coerceIn(0, max(0, labels.lastIndex))
        if (this.selected == clamped) return
        this.selected = clamped
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(measuredWindowWidth, measuredWindowHeight)
    }

    override fun onDraw(canvas: Canvas) {
        val metrics = metrics ?: return
        canvas.save()
        canvas.translate(drawOffsetX, drawOffsetY)
        painter.draw(
            canvas = canvas,
            width = placement.width,
            height = placement.totalHeight,
            axis = FloatingMenuPainter.Axis.VERTICAL,
            count = labels.size,
            selected = selected,
            theme = theme,
            appearance = metrics.appearance,
            fontSizePx = metrics.appearance.languageMenu.fontSizePx,
            dividerInsetPx = metrics.appearance.languageMenu.dividerInsetPx,
            labelAt = labelAt,
        )
        canvas.restore()
    }
}
