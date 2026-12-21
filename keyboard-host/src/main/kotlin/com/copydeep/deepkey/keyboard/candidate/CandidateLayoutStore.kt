package com.copydeep.deepkey.keyboard.candidate

import android.graphics.RectF
import com.copydeep.deepkey.keyboard.KeyboardMetrics
import com.copydeep.deepkey.keyboard.theme.CellBounds
import com.copydeep.deepkey.keyboard.theme.KeyboardPaints
import kotlin.math.max

/**
 * Caches the collapsed Chinese/kaomoji strip layout and expanded candidate
 * panel layout, and owns all candidate-bar / panel hit-testing. Shared by
 * rendering and [CandidateTouchController].
 */
internal class CandidateLayoutStore(private val paints: KeyboardPaints) {

    var panelLayout: ChinesePanelLayout? = null
        private set

    private var stripLayout: ChineseStripLayout? = null
    val cachedStripLayout: ChineseStripLayout?
        get() = stripLayout
    private var cachedStripMetrics: KeyboardMetrics? = null
    private var cachedStripMode: StripMode? = null
    private var cachedStripSuggestions: List<String>? = null

    fun invalidate() {
        stripLayout = null
        cachedStripMetrics = null
        cachedStripMode = null
        cachedStripSuggestions = null
        panelLayout = null
    }

    fun clearPanel() {
        panelLayout = null
    }

    fun isPanelStrip(
        suggestionBarVisible: Boolean,
        stripMode: StripMode,
    ): Boolean = suggestionBarVisible && stripMode.isScrollable

    fun stripViewportWidth(metrics: KeyboardMetrics): Float =
        max(0f, metrics.contentWidthPx - metrics.strip.expandWidthPx)

    fun panelHeaderHeightPx(metrics: KeyboardMetrics): Float =
        metrics.suggestionBarHeightPx

    fun panelRowHeightPx(metrics: KeyboardMetrics): Float =
        metrics.panel.rowHeightPx

    fun stripLayout(
        metrics: KeyboardMetrics,
        stripMode: StripMode,
        suggestions: List<String>,
    ): ChineseStripLayout {
        val existing = stripLayout
        if (existing != null &&
            cachedStripMetrics == metrics &&
            cachedStripMode == stripMode &&
            cachedStripSuggestions == suggestions
        ) {
            return existing
        }
        prepareStripPaint(metrics, stripMode)
        return ChineseStripLayout(
            labels = suggestions,
            strip = metrics.strip,
            contentLeftPx = metrics.contentLeftPx,
            viewportWidthPx = stripViewportWidth(metrics),
            measurer = paints.textMeasurer,
        ).also {
            stripLayout = it
            cachedStripMetrics = metrics
            cachedStripMode = stripMode
            cachedStripSuggestions = suggestions
        }
    }

    fun rebuildPanel(
        metrics: KeyboardMetrics,
        suggestionBarVisible: Boolean,
        stripMode: StripMode,
        suggestions: List<String>,
        headerHeightPx: Float = panelHeaderHeightPx(metrics),
        rowHeightPx: Float = panelRowHeightPx(metrics),
        panelHeightPx: Float = metrics.bottomAreaTopPx,
    ) {
        panelLayout = null
        if (!isPanelStrip(suggestionBarVisible, stripMode) || suggestions.isEmpty()) return
        prepareStripPaint(metrics, stripMode)
        // Kaomoji are longer than Chinese words; fewer columns keep most of
        // them readable. Extremely long entries still cap at the row width and
        // are ellipsized, while selection commits the full original text.
        val panelMetrics = if (stripMode == StripMode.KAOMOJI) {
            metrics.panel.copy(columns = metrics.panel.kaomojiColumns)
        } else {
            metrics.panel
        }
        val gridLeft = metrics.contentLeftPx + metrics.panel.leftInsetPx
        val gridWidth = max(0f, stripViewportWidth(metrics) - metrics.panel.leftInsetPx)
        panelLayout = ChinesePanelLayout(
            labels = suggestions,
            panel = panelMetrics,
            gridLeftPx = gridLeft + panelMetrics.contentInsetPx,
            gridWidthPx = gridWidth,
            headerHeightPx = headerHeightPx,
            rowHeightPx = rowHeightPx,
            viewportHeightPx = max(0f, panelHeightPx - headerHeightPx),
            measurer = paints.textMeasurer,
        )
    }

    fun maxStripScroll(
        metrics: KeyboardMetrics,
        stripMode: StripMode,
        suggestions: List<String>,
    ): Float = stripLayout(metrics, stripMode, suggestions).maxScrollPx

    fun maxPanelScroll(): Float = panelLayout?.maxScrollPx ?: 0f

    fun stripIndexAt(
        x: Float,
        scrollPx: Float,
        metrics: KeyboardMetrics,
        suggestionBarVisible: Boolean,
        stripMode: StripMode,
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

    /**
     * Bounds of the clipboard chip while it owns the strip. A snippet that
     * fits the viewport is centered; a longer one is laid out left-aligned at
     * the strip inset and scrolls exactly like a normal candidate cell, so
     * the two cases join seamlessly at the width where the chip just fills
     * the bar.
     */
    fun clipboardChipBounds(
        metrics: KeyboardMetrics,
        stripMode: StripMode,
        suggestions: List<String>,
        scrollPx: Float,
        barHeight: Float,
    ): CellBounds? {
        if (suggestions.isEmpty()) return null
        val viewport = stripViewportWidth(metrics)
        if (viewport <= 0f) return null
        val layout = stripLayout(metrics, stripMode, suggestions)
        val width = layout.cellWidth(0)
        val left = if (layout.maxScrollPx <= 0f) {
            metrics.contentLeftPx + (viewport - width) / 2f
        } else {
            layout.cellLeft(0, scrollPx)
        }
        return CellBounds(left, 0f, left + width, barHeight)
    }
    /** Hit-test for the lone clipboard chip; only [x] matters. */
    fun clipboardChipIndexAt(
        x: Float,
        metrics: KeyboardMetrics,
        stripMode: StripMode,
        suggestions: List<String>,
        scrollPx: Float,
    ): Int {
        val bounds = clipboardChipBounds(metrics, stripMode, suggestions, scrollPx, 0f) ?: return -1
        val viewRight = metrics.contentLeftPx + stripViewportWidth(metrics)
        if (x < metrics.contentLeftPx || x > viewRight) return -1
        return if (x >= bounds.left && x <= bounds.right) 0 else -1
    }
    fun panelIndexAt(
        x: Float,
        y: Float,
        scrollPx: Float,
        suggestionBarVisible: Boolean,
        stripMode: StripMode,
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
        stripMode: StripMode,
        suggestions: List<String>,
        barHeightPx: Float = if (expanded) panelHeaderHeightPx(metrics) else metrics.suggestionBarHeightPx,
    ): Boolean {
        if (!isPanelStrip(suggestionBarVisible, stripMode) || suggestions.isEmpty()) return false
        val contentRight = metrics.contentLeftPx + stripViewportWidth(metrics)
        if (x < contentRight) return false
        return y >= 0f && y <= barHeightPx
    }

    fun stripCellRect(
        index: Int,
        barHeight: Float,
        scrollPx: Float,
        metrics: KeyboardMetrics,
        stripMode: StripMode,
        suggestions: List<String>,
    ): RectF? {
        if (index !in suggestions.indices) return null
        val bounds = stripLayout(metrics, stripMode, suggestions)
            .cellBounds(index, scrollPx, barHeight)
        return RectF(bounds.left, bounds.top, bounds.right, bounds.bottom)
    }

    fun panelCellRect(index: Int, scrollPx: Float): RectF? {
        val layout = panelLayout ?: return null
        val cell = layout.cells.getOrNull(index) ?: return null
        val bounds = layout.cellBounds(cell, scrollPx)
        return RectF(bounds.left, bounds.top, bounds.right, bounds.bottom)
    }

    private fun prepareStripPaint(
        metrics: KeyboardMetrics,
        stripMode: StripMode,
    ) {
        paints.text.typeface = paints.typefaceCandidate
        paints.text.textSize = if (stripMode.isScrollable) {
            metrics.chineseCandidateFontSizePx
        } else {
            metrics.suggestionFontSizePx
        }
    }
}
