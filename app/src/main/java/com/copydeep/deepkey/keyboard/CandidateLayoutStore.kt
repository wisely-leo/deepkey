package com.copydeep.deepkey.keyboard

import android.graphics.RectF
import com.copydeep.deepkey.keyboard.layout.ChinesePanelLayout
import com.copydeep.deepkey.keyboard.layout.ChineseStripLayout
import com.copydeep.deepkey.keyboard.layout.QuickTypeStripLayout
import com.copydeep.deepkey.keyboard.layout.TextMeasurer
import com.copydeep.deepkey.keyboard.render.KeyboardPaints
import kotlin.math.max

/**
 * Caches the collapsed Chinese/kaomoji strip layout and expanded candidate
 * panel layout, and owns all candidate-bar / panel hit-testing. Shared by
 * [KeyboardView] (drawing) and [CandidateTouchController] (touch/scrolling).
 */
internal class CandidateLayoutStore(private val paints: KeyboardPaints) {

    var panelLayout: ChinesePanelLayout? = null
        private set

    private var stripLayout: ChineseStripLayout? = null

    private val panelMeasurer = object : TextMeasurer {
        override fun measure(text: String): Float = paints.text.measureText(text)

        override fun breakText(text: String, maxWidth: Float): Int =
            paints.text.breakText(text, true, maxWidth, null)
    }

    fun invalidate() {
        stripLayout = null
        panelLayout = null
    }

    fun clearPanel() {
        panelLayout = null
    }

    fun isPanelStrip(
        suggestionBarVisible: Boolean,
        stripMode: KeyboardView.StripMode,
    ): Boolean = suggestionBarVisible &&
        (stripMode == KeyboardView.StripMode.CHINESE ||
            stripMode == KeyboardView.StripMode.KAOMOJI)

    fun stripViewportWidth(metrics: KeyboardMetrics): Float =
        max(0f, metrics.contentWidthPx - metrics.strip.expandWidthPx)

    fun panelHeaderHeightPx(metrics: KeyboardMetrics): Float =
        metrics.suggestionBarHeightPx

    fun panelRowHeightPx(metrics: KeyboardMetrics): Float =
        metrics.panel.rowHeightPx

    fun stripLayout(
        metrics: KeyboardMetrics,
        stripMode: KeyboardView.StripMode,
        suggestions: List<String>,
    ): ChineseStripLayout {
        stripLayout?.let { return it }
        prepareStripPaint(metrics, stripMode)
        return ChineseStripLayout(
            labels = suggestions,
            strip = metrics.strip,
            contentLeftPx = metrics.contentLeftPx,
            viewportWidthPx = stripViewportWidth(metrics),
            measurer = { paints.text.measureText(it) },
        ).also { stripLayout = it }
    }

    fun rebuildPanel(
        metrics: KeyboardMetrics,
        suggestionBarVisible: Boolean,
        stripMode: KeyboardView.StripMode,
        suggestions: List<String>,
    ) {
        panelLayout = null
        if (!isPanelStrip(suggestionBarVisible, stripMode) || suggestions.isEmpty()) return
        prepareStripPaint(metrics, stripMode)
        paints.text.textSize = metrics.chineseCandidateFontSizePx
        // Kaomoji are longer than Chinese words; fewer columns keep most of
        // them readable. Extremely long entries still cap at the row width and
        // are ellipsized, while selection commits the full original text.
        val panelMetrics = if (stripMode == KeyboardView.StripMode.KAOMOJI) {
            metrics.panel.copy(columns = if (metrics.isLandscape) 4 else 2)
        } else {
            metrics.panel
        }
        val gridLeft = metrics.contentLeftPx + metrics.panel.leftInsetPx
        val gridWidth = max(0f, stripViewportWidth(metrics) - metrics.panel.leftInsetPx)
        val headerHeight = panelHeaderHeightPx(metrics)
        panelLayout = ChinesePanelLayout(
            labels = suggestions,
            panel = panelMetrics,
            gridLeftPx = gridLeft + panelMetrics.contentInsetPx,
            gridWidthPx = gridWidth,
            headerHeightPx = headerHeight,
            rowHeightPx = panelRowHeightPx(metrics),
            viewportHeightPx = max(0f, metrics.bottomAreaTopPx - headerHeight),
            measurer = panelMeasurer,
        )
    }

    fun maxStripScroll(
        metrics: KeyboardMetrics,
        stripMode: KeyboardView.StripMode,
        suggestions: List<String>,
    ): Float = stripLayout(metrics, stripMode, suggestions).maxScrollPx

    fun maxPanelScroll(): Float = panelLayout?.maxScrollPx ?: 0f

    fun stripIndexAt(
        x: Float,
        scrollPx: Float,
        metrics: KeyboardMetrics,
        suggestionBarVisible: Boolean,
        stripMode: KeyboardView.StripMode,
        suggestions: List<String>,
    ): Int {
        if (!suggestionBarVisible || suggestions.isEmpty()) return -1
        return stripLayout(metrics, stripMode, suggestions).indexAt(x, scrollPx)
    }

    fun quickTypeIndexAt(
        x: Float,
        viewWidth: Int,
        metrics: KeyboardMetrics,
        suggestionBarVisible: Boolean,
    ): Int {
        if (viewWidth <= 0 || !suggestionBarVisible) return -1
        return QuickTypeStripLayout.indexAt(x, metrics.contentLeftPx, metrics.contentWidthPx)
    }

    fun panelIndexAt(
        x: Float,
        y: Float,
        scrollPx: Float,
        suggestionBarVisible: Boolean,
        stripMode: KeyboardView.StripMode,
        suggestions: List<String>,
    ): Int {
        if (!isPanelStrip(suggestionBarVisible, stripMode) || suggestions.isEmpty()) return -1
        val layout = panelLayout ?: return -1
        return layout.indexAt(x, y, scrollPx)
    }

    fun chevronHit(
        x: Float,
        y: Float,
        expanded: Boolean,
        metrics: KeyboardMetrics,
        suggestionBarVisible: Boolean,
        stripMode: KeyboardView.StripMode,
        suggestions: List<String>,
    ): Boolean {
        if (!isPanelStrip(suggestionBarVisible, stripMode) || suggestions.isEmpty()) return false
        val contentRight = metrics.contentLeftPx + stripViewportWidth(metrics)
        if (x < contentRight) return false
        val height = if (expanded) {
            panelHeaderHeightPx(metrics)
        } else {
            metrics.suggestionBarHeightPx
        }
        return y >= 0f && y <= height
    }

    fun stripCellRect(
        index: Int,
        barHeight: Float,
        scrollPx: Float,
        metrics: KeyboardMetrics,
        stripMode: KeyboardView.StripMode,
        suggestions: List<String>,
    ): RectF? {
        if (index !in suggestions.indices) return null
        val bounds = stripLayout(metrics, stripMode, suggestions)
            .cellBounds(index, scrollPx, barHeight)
        return RectF(bounds.left, bounds.top, bounds.right, bounds.bottom)
    }

    fun panelCellRect(index: Int, scrollPx: Float): RectF? {
        val layout = panelLayout ?: return null
        val cell = layout.cells.firstOrNull { it.index == index } ?: return null
        val bounds = layout.cellBounds(cell, scrollPx)
        return RectF(bounds.left, bounds.top, bounds.right, bounds.bottom)
    }

    private fun prepareStripPaint(
        metrics: KeyboardMetrics,
        stripMode: KeyboardView.StripMode,
    ) {
        paints.text.typeface = paints.typefaceCandidate
        paints.text.textSize = if (stripMode == KeyboardView.StripMode.CHINESE ||
            stripMode == KeyboardView.StripMode.KAOMOJI
        ) {
            metrics.chineseCandidateFontSizePx
        } else {
            metrics.suggestionFontSizePx
        }
    }
}
