package com.copydeep.deepkey.keyboard.clipboard

import android.graphics.Canvas
import android.graphics.RectF
import android.os.Handler
import android.view.MotionEvent
import android.view.View
import com.copydeep.deepkey.core.model.ClipboardTab
import com.copydeep.deepkey.core.model.FullPageId
import com.copydeep.deepkey.keyboard.FullscreenBottomStrip
import com.copydeep.deepkey.keyboard.KeyboardMetrics
import com.copydeep.deepkey.keyboard.core.FeedbackEvent
import com.copydeep.deepkey.keyboard.fullpage.KeyboardFullPage
import com.copydeep.deepkey.keyboard.overlay.SharedOverlayHost
import com.copydeep.deepkey.keyboard.theme.KeyIcons
import com.copydeep.deepkey.keyboard.theme.KeyboardBackdrop
import com.copydeep.deepkey.keyboard.theme.KeyboardPaints
import com.copydeep.deepkey.keyboard.theme.KeyboardTheme
import com.copydeep.deepkey.keyboard.tuning.KeyboardTuning

/**
 * Self-contained global Clipboard full-page plugin encapsulating recent/favorite
 * entries, layout cache, touch/modal controller, and canvas painter.
 */
class ClipboardFullPage(
    private val paints: KeyboardPaints,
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
    private val fullscreenStripProvider: () -> Boolean = { false },
    private val onSwitchKeyboard: () -> Unit = {},
    private val onHideKeyboard: () -> Unit = {},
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
    private enum class StripTarget { GLOBE, HIDE_KEYBOARD }
    private val stripRect = RectF()
    private var stripTarget: StripTarget? = null
    private var stripInside = false
    private var stripPointerId = -1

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
        if (changed) {
            painter.clearCaches()
        }
        if (isActive) {
            rebuildLayout(metricsProvider())
            if (changed) {
                controller.onEntriesChanged(recent, favorites)
            } else {
                invalidate()
            }
        } else {
            if (!changed && recent.isEmpty() && favorites.isEmpty()) {
                painter.clearCaches()
            }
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
        clearStripState()
        controller.cancel()
        painter.clearCaches()
        layout = null
    }

    override fun cancelTouch(notifyDeleteEnded: Boolean) {
        clearStripState()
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
        if (fullscreenStripProvider()) {
            drawFullscreenStrip(canvas, metrics, theme)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (handleStripTouch(event)) return true
        return controller.onTouchEvent(event)
    }

    /**
     * Fullscreen 26-key layout has no bottom system strip: draw the globe and
     * hide-keyboard buttons over the page's bottom safe area, matching
     * [com.copydeep.deepkey.keyboard.emoji.EmojiFullPage].
     */
    private fun drawFullscreenStrip(
        canvas: Canvas,
        metrics: KeyboardMetrics,
        theme: KeyboardTheme,
    ) {
        val geometry = FullscreenBottomStrip.geometry(metrics) ?: return
        val half = geometry.sizePx / 2f
        stripRect.set(
            geometry.leftCenterXPx - half,
            geometry.topPx,
            geometry.leftCenterXPx + half,
            geometry.topPx + geometry.sizePx,
        )
        val globePressed = stripTarget == StripTarget.GLOBE && stripInside
        KeyIcons.drawGlobe(
            canvas = canvas,
            rect = stripRect,
            alpha = if (globePressed) KeyIcons.PRESSED_ALPHA else 255,
            icons = metrics.appearance.icons,
            theme = theme,
            path = paints.iconPath,
            ovalRect = paints.iconRect,
            paint = paints.icon,
            sizeScale = KeyIcons.FULLSCREEN_GLOBE_SCALE,
        )
        stripRect.set(
            geometry.rightCenterXPx - half,
            geometry.topPx,
            geometry.rightCenterXPx + half,
            geometry.topPx + geometry.sizePx,
        )
        val hidePressed = stripTarget == StripTarget.HIDE_KEYBOARD && stripInside
        KeyIcons.drawHideKeyboard(
            canvas = canvas,
            rect = stripRect,
            alpha = if (hidePressed) KeyIcons.PRESSED_ALPHA else 255,
            icons = metrics.appearance.icons,
            theme = theme,
            path = paints.iconPath,
            ovalRect = paints.iconRect,
            paint = paints.icon,
            sizeScale = KeyIcons.FULLSCREEN_HIDE_KEYBOARD_SCALE,
        )
    }

    private fun handleStripTouch(event: MotionEvent): Boolean {
        if (stripTarget == null && !fullscreenStripProvider()) return false
        val geometry = FullscreenBottomStrip.geometry(metricsProvider()) ?: return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val target = when {
                    geometry.containsLeft(event.x, event.y) -> StripTarget.GLOBE
                    geometry.containsRight(event.x, event.y) -> StripTarget.HIDE_KEYBOARD
                    else -> null
                } ?: return false
                stripTarget = target
                stripInside = true
                stripPointerId = event.getPointerId(0)
                feedback(FeedbackEvent.HAPTIC_TAP)
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val target = stripTarget ?: return false
                val index = event.findPointerIndex(stripPointerId)
                if (index < 0) return true
                val inside = when (target) {
                    StripTarget.GLOBE -> geometry.containsLeft(event.getX(index), event.getY(index))
                    StripTarget.HIDE_KEYBOARD -> geometry.containsRight(event.getX(index), event.getY(index))
                }
                if (inside != stripInside) {
                    stripInside = inside
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                val target = stripTarget ?: return false
                if (event.getPointerId(event.actionIndex) != stripPointerId) return true
                val inside = stripInside
                clearStripState()
                invalidate()
                if (inside) performStripAction(target)
                return true
            }
            MotionEvent.ACTION_POINTER_UP -> {
                if (stripTarget == null) return false
                if (event.getPointerId(event.actionIndex) == stripPointerId) {
                    clearStripState()
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                if (stripTarget == null) return false
                clearStripState()
                invalidate()
                return true
            }
        }
        return stripTarget != null
    }

    private fun performStripAction(target: StripTarget) {
        when (target) {
            StripTarget.GLOBE -> onSwitchKeyboard()
            StripTarget.HIDE_KEYBOARD -> onHideKeyboard()
        }
    }

    private fun clearStripState() {
        stripTarget = null
        stripInside = false
        stripPointerId = -1
    }

    fun restoreTab(tab: ClipboardTab) = controller.resetForEntry(tab)
}
