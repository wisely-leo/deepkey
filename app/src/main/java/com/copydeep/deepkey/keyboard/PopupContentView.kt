package com.copydeep.deepkey.keyboard

import android.content.Context
import android.graphics.Canvas
import android.view.View
import com.copydeep.deepkey.keyboard.appearance.AccentBarPainter
import com.copydeep.deepkey.keyboard.appearance.CalloutPainter
import com.copydeep.deepkey.keyboard.tuning.KeyboardTuning

internal class PopupContentView(
    context: Context,
    tuning: KeyboardTuning,
) : View(context) {
    private enum class Mode { CALLOUT, ACCENTS }

    private val calloutPainter = CalloutPainter(tuning)
    private val accentBarPainter = AccentBarPainter(tuning)

    private var mode = Mode.CALLOUT
    private var widthPx = 0f
    private var aboveKey = 0f
    private var keyHeight = 0f
    private var keyLeft = 0f
    private var keyRight = 0f
    private var measuredWindowWidth = 0
    private var measuredWindowHeight = 0
    private var drawOffsetX = 0f
    private var drawOffsetY = 0f
    private var shapeOffsetX = 0f
    private var shapeOffsetY = 0f
    private var label = ""
    private var accents: List<String> = emptyList()
    private var selected = 0
    private var showWidthBadge = false
    private var flatLeft = false
    private var flatRight = false
    private var geometry: AccentGeometry? = null
    private var theme = KeyboardTheme.Light
    private var metrics: KeyboardMetrics? = null

    fun configureCallout(
        width: Float,
        aboveKey: Float,
        keyHeight: Float,
        keyLeft: Float,
        keyRight: Float,
        label: String,
        theme: KeyboardTheme,
        metrics: KeyboardMetrics,
        frame: OverlayWindowFrame,
        shapeOffsetX: Float,
        shapeOffsetY: Float,
        flatLeft: Boolean = false,
        flatRight: Boolean = false,
        keepCanvas: Boolean = false,
    ) {
        mode = Mode.CALLOUT
        widthPx = width
        if (!keepCanvas) {
            measuredWindowWidth = frame.windowWidth
            measuredWindowHeight = frame.windowHeight
            drawOffsetX = frame.drawOffsetX
            drawOffsetY = frame.drawOffsetY
        }
        this.shapeOffsetX = shapeOffsetX
        this.shapeOffsetY = shapeOffsetY
        this.flatLeft = flatLeft
        this.flatRight = flatRight
        this.aboveKey = aboveKey
        this.keyHeight = keyHeight
        this.keyLeft = keyLeft
        this.keyRight = keyRight
        this.label = label
        this.theme = theme
        this.metrics = metrics
        if (!keepCanvas) requestLayout()
        invalidate()
    }

    fun configureAccents(
        geometry: AccentGeometry,
        accents: List<String>,
        selected: Int,
        theme: KeyboardTheme,
        metrics: KeyboardMetrics,
        showWidthBadge: Boolean,
        frame: OverlayWindowFrame? = null,
        shapeOffsetX: Float = 0f,
        shapeOffsetY: Float = 0f,
        keepCanvas: Boolean = false,
    ) {
        mode = Mode.ACCENTS
        this.geometry = geometry
        if (!keepCanvas && frame != null) {
            measuredWindowWidth = frame.windowWidth
            measuredWindowHeight = frame.windowHeight
            drawOffsetX = frame.drawOffsetX
            drawOffsetY = frame.drawOffsetY
        }
        this.shapeOffsetX = shapeOffsetX
        this.shapeOffsetY = shapeOffsetY
        this.accents = accents
        this.selected = selected
        this.showWidthBadge = showWidthBadge
        this.theme = theme
        this.metrics = metrics
        if (!keepCanvas) requestLayout()
        invalidate()
    }

    fun updateSelection(selected: Int) {
        this.selected = selected
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(measuredWindowWidth, measuredWindowHeight)
    }

    override fun onDraw(canvas: Canvas) {
        val metrics = metrics ?: return
        canvas.save()
        canvas.translate(drawOffsetX + shapeOffsetX, drawOffsetY + shapeOffsetY)
        when (mode) {
            Mode.CALLOUT -> calloutPainter.draw(
                canvas = canvas,
                width = widthPx,
                aboveKey = aboveKey,
                keyHeight = keyHeight,
                keyLeft = keyLeft,
                keyRight = keyRight,
                flatLeft = flatLeft,
                flatRight = flatRight,
                label = label,
                theme = theme,
                appearance = metrics.appearance,
            )
            Mode.ACCENTS -> {
                val g = geometry ?: return
                accentBarPainter.draw(
                    canvas = canvas,
                    geometry = g,
                    accents = accents,
                    selected = selected,
                    showWidthBadge = showWidthBadge,
                    theme = theme,
                    appearance = metrics.appearance,
                )
            }
        }
        canvas.restore()
    }
}
