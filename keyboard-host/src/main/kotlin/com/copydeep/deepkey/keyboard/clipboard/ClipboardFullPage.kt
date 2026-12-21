package com.copydeep.deepkey.keyboard.clipboard

import android.graphics.Canvas
import android.os.Handler
import android.view.MotionEvent
import android.view.View
import com.copydeep.deepkey.core.model.ClipboardTab
import com.copydeep.deepkey.core.model.FullPageId
import com.copydeep.deepkey.keyboard.KeyboardMetrics
import com.copydeep.deepkey.keyboard.core.FeedbackEvent
import com.copydeep.deepkey.keyboard.fullpage.KeyboardFullPage
import com.copydeep.deepkey.keyboard.overlay.SharedOverlayHost
import com.copydeep.deepkey.keyboard.theme.KeyboardBackdrop
import com.copydeep.deepkey.keyboard.theme.KeyboardPaints
import com.copydeep.deepkey.keyboard.theme.KeyboardTheme
import com.copydeep.deepkey.keyboard.tuning.KeyboardTuning

/**
 * Self-contained global Clipboard full-page plugin encapsulating recent/favorite
 * entries, layout cache, touch/modal controller, and canvas painter.
 */
class ClipboardFullPage(
    paints: KeyboardPaints,
    private val hostView: View,
    private val overlayHost: SharedOverlayHost,
    private val handler: Handler,
    private val tuning: KeyboardTuning,
    private val metricsProvider: () -> KeyboardMetrics,
    private val themeProvider: () -> KeyboardTheme,
    private val moveSlopPxProvider: () -> Float,
    private val languageTagProvider: () -> String,
    private val feedback: (FeedbackEvent) -> Unit,
    private val invalidate: () -> Unit,
    private val onEntrySelected: (String) -> Unit,
    private val onClearTab: (ClipboardTab) -> Unit,
    private val onDeleteItem: (ClipboardTab, String) -> Unit,
    private val onFavoriteItem: (String) -> Unit,
    private val onMoveFavoriteItem: (String, Int) -> Unit,
    private val onCloseRequested: () -> Unit,
) : KeyboardFullPage {

    override val id: FullPageId = FullPageId.CLIPBOARD

    private val painter = ClipboardPagePainter(paints)
    private val renderState = ClipboardRenderState()

    var recentEntries: List<String> = emptyList()
        private set
    var favoriteEntries: List<String> = emptyList()
        private set

    var layout: ClipboardPageLayout? = null
        private set

    val controller: ClipboardPageController = ClipboardPageController(
        object : ClipboardPageController.Host {
            override val hostView: View get() = this@ClipboardFullPage.hostView
            override val overlayHost: SharedOverlayHost get() = this@ClipboardFullPage.overlayHost
            override val handler: Handler get() = this@ClipboardFullPage.handler
            override val tuning: KeyboardTuning get() = this@ClipboardFullPage.tuning
            override val metrics: KeyboardMetrics get() = metricsProvider()
            override val theme: KeyboardTheme get() = themeProvider()
            override val moveSlopPx: Float get() = moveSlopPxProvider()
            override val chromeLanguageTag: String get() = languageTagProvider()
            override val layout: ClipboardPageLayout? get() = this@ClipboardFullPage.layout

            override fun viewerMaxScrollPx(text: String, layout: ClipboardPageLayout): Float =
                painter.viewerMaxScrollPx(text, metricsProvider().fullPage, layout)

            override fun feedback(event: FeedbackEvent) = this@ClipboardFullPage.feedback(event)
            override fun invalidate() = this@ClipboardFullPage.invalidate()
            override fun onEntrySelected(text: String) = this@ClipboardFullPage.onEntrySelected(text)
            override fun onClearTab(tab: ClipboardTab) = this@ClipboardFullPage.onClearTab(tab)
            override fun onDeleteItem(tab: ClipboardTab, text: String) =
                this@ClipboardFullPage.onDeleteItem(tab, text)
            override fun onFavoriteItem(text: String) = this@ClipboardFullPage.onFavoriteItem(text)
            override fun onMoveFavoriteItem(text: String, delta: Int) =
                this@ClipboardFullPage.onMoveFavoriteItem(text, delta)
            override fun onCloseRequested() = this@ClipboardFullPage.onCloseRequested()
        },
    )

    fun setEntries(recent: List<String>, favorites: List<String>, isActive: Boolean) {
        val changed = recentEntries != recent || favoriteEntries != favorites
        recentEntries = recent
        favoriteEntries = favorites
        if (changed || (recent.isEmpty() && favorites.isEmpty())) {
            painter.clearCaches()
        }
        if (isActive) {
            rebuildLayout(metricsProvider())
            if (changed) controller.onEntriesChanged() else invalidate()
        } else {
            layout = null
        }
    }

    private fun rebuildLayout(metrics: KeyboardMetrics) {
        val built = ClipboardPageLayout(
            recentEntries = recentEntries,
            favoriteEntries = favoriteEntries,
            metrics = metrics.fullPage,
            columns = ClipboardPageLayout.DEFAULT_COLUMNS,
        )
        layout = built
        painter.preparePreviewCache(metrics.fullPage, built)
    }

    override fun ensureLayout(metrics: KeyboardMetrics) {
        if (layout == null) {
            rebuildLayout(metrics)
        }
    }

    override fun onMetricsChanged(metrics: KeyboardMetrics) {
        rebuildLayout(metrics)
        controller.onMetricsChanged()
    }

    override fun clearLayout() {
        layout = null
    }

    override fun onEnter(metrics: KeyboardMetrics) {
        rebuildLayout(metrics)
        controller.resetForEntry()
    }

    override fun onExit(detaching: Boolean) {
        controller.cancel()
        painter.clearCaches()
        layout = null
    }

    override fun cancelTouch(notifyDeleteEnded: Boolean) {
        controller.cancelTouch()
    }

    override fun draw(
        canvas: Canvas,
        metrics: KeyboardMetrics,
        theme: KeyboardTheme,
        languageTag: String,
    ) {
        val currentLayout = layout ?: return
        controller.fillRenderState(
            state = renderState,
            layout = currentLayout,
            languageTag = languageTag,
        )
        painter.draw(
            canvas = canvas,
            keyboardMetrics = metrics,
            theme = theme,
            layout = currentLayout,
            state = renderState,
            backgroundAlpha = if (KeyboardBackdrop.isActive(hostView)) {
                KeyboardBackdrop.SCRIM_ALPHA
            } else {
                255
            },
        )
    }

    override fun onTouchEvent(event: MotionEvent): Boolean = controller.onTouchEvent(event)

    fun restoreTab(tab: ClipboardTab) = controller.resetForEntry(tab)
}
