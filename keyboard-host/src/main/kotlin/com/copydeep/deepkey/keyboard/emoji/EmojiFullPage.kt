package com.copydeep.deepkey.keyboard.emoji

import android.graphics.Canvas
import android.graphics.RectF
import android.os.Handler
import android.view.MotionEvent
import android.view.View
import com.copydeep.deepkey.core.model.EmojiCategory
import com.copydeep.deepkey.core.model.EmojiData
import com.copydeep.deepkey.core.model.EmojiSection
import com.copydeep.deepkey.core.model.FullPageId
import com.copydeep.deepkey.keyboard.FullscreenBottomStrip
import com.copydeep.deepkey.keyboard.KeyboardMetrics
import com.copydeep.deepkey.keyboard.core.FeedbackEvent
import com.copydeep.deepkey.keyboard.fullpage.KeyboardFullPage
import com.copydeep.deepkey.keyboard.gesture.DeleteRepeatController
import com.copydeep.deepkey.keyboard.theme.KeyIcons
import com.copydeep.deepkey.keyboard.theme.KeyboardBackdrop
import com.copydeep.deepkey.keyboard.theme.KeyboardPaints
import com.copydeep.deepkey.keyboard.theme.KeyboardTheme
import com.copydeep.deepkey.keyboard.tuning.KeyboardTuning

/**
 * Self-contained global Emoji full-page plugin encapsulating its catalog/history
 * data, layout cache, touch/scroll controller, and canvas painter.
 */
class EmojiFullPage(
    private val paints: KeyboardPaints,
    private val hostView: View,
    private val handler: Handler,
    private val tuning: KeyboardTuning,
    private val metricsProvider: () -> KeyboardMetrics,
    private val moveSlopPxProvider: () -> Float,
    private val createDeleteRepeatHost: (FeedbackEvent) -> DeleteRepeatController.Host,
    private val feedback: (FeedbackEvent) -> Unit,
    private val invalidate: () -> Unit,
    private val onEmojiSelected: (String) -> Unit,
    private val onCloseRequested: () -> Unit,
    private val fullscreenStripProvider: () -> Boolean = { false },
    private val onSwitchKeyboard: () -> Unit = {},
    private val onHideKeyboard: () -> Unit = {},
) : KeyboardFullPage {

    override val id: FullPageId = FullPageId.EMOJI

    private val painter = EmojiPagePainter(paints)

    var sections: List<EmojiSection> = emptyList()
        private set
    var history: List<String> = emptyList()
        private set
    private var historyDirty = false

    var layout: EmojiPageLayout? = null
        private set
    private enum class StripTarget { GLOBE, HIDE_KEYBOARD }
    private val stripRect = RectF()
    private var stripTarget: StripTarget? = null
    private var stripInside = false
    private var stripPointerId = -1

    val controller: EmojiPageController = EmojiPageController(
        object : EmojiPageController.Host {
            override val hostView: View get() = this@EmojiFullPage.hostView
            override val handler: Handler get() = this@EmojiFullPage.handler
            override val tuning: KeyboardTuning get() = this@EmojiFullPage.tuning
            override val metrics: KeyboardMetrics get() = metricsProvider()
            override val moveSlopPx: Float get() = moveSlopPxProvider()
            override val layout: EmojiPageLayout? get() = this@EmojiFullPage.layout

            override fun createDeleteRepeatHost(feedbackEvent: FeedbackEvent): DeleteRepeatController.Host =
                this@EmojiFullPage.createDeleteRepeatHost(feedbackEvent)

            override fun feedback(event: FeedbackEvent) = this@EmojiFullPage.feedback(event)
            override fun invalidate() = this@EmojiFullPage.invalidate()
            override fun onActiveCategoryUpdated(category: EmojiCategory) =
                this@EmojiFullPage.onActiveCategoryUpdated(category)
            override fun onEmojiSelected(emoji: String) = this@EmojiFullPage.onEmojiSelected(emoji)
            override fun onCloseRequested() = this@EmojiFullPage.onCloseRequested()
        },
    )

    fun setData(data: EmojiData, isActive: Boolean) {
        val anchor = if (isActive) controller.currentAnchor() else null
        sections = data.sections
        if (isActive) {
            rebuildLayout(metricsProvider())
            controller.onLayoutChanged(anchor ?: (EmojiCategory.SMILEYS_PEOPLE to 0))
            invalidate()
        } else {
            layout = null
        }
    }

    fun setHistory(items: List<String>, isActive: Boolean) {
        history = items
        if (isActive) {
            val currentLayout = layout
            val historyCurrentlyPopulated =
                currentLayout?.sectionFor(EmojiCategory.HISTORY)?.emoji?.isNotEmpty() == true
            if (items.isNotEmpty() && controller.isViewingHistory() && historyCurrentlyPopulated) {
                historyDirty = true
                return
            }
            historyDirty = false
            rebuildLayout(metricsProvider())
            // HISTORY section width is invariant to history.size; preserve exact pixel scroll.
            invalidate()
        } else {
            historyDirty = false
            layout = null
        }
    }

    private fun onActiveCategoryUpdated(category: EmojiCategory) {
        if (!historyDirty || category == EmojiCategory.HISTORY) return
        historyDirty = false
        rebuildLayout(metricsProvider())
    }

    private fun rebuildLayout(metrics: KeyboardMetrics) {
        val built = EmojiPageLayout(sections, metrics.fullPage, history)
        layout = built
        painter.prepareLayout(metrics.fullPage, built)
    }

    override fun ensureLayout(metrics: KeyboardMetrics) {
        if (layout == null) {
            rebuildLayout(metrics)
        }
    }

    override fun onMetricsChanged(metrics: KeyboardMetrics) {
        val anchor = controller.currentAnchor()
        rebuildLayout(metrics)
        controller.onLayoutChanged(anchor)
    }

    override fun clearLayout() {
        layout = null
    }

    override fun onEnter(metrics: KeyboardMetrics) {
        historyDirty = false
        rebuildLayout(metrics)
        controller.resetForEntry()
    }

    override fun onExit(detaching: Boolean) {
        clearStripState()
        controller.cancel(notifyDeleteEnded = false)
        if (detaching) {
            painter.clearCaches()
        }
        layout = null
    }

    override fun cancelTouch(notifyDeleteEnded: Boolean) {
        clearStripState()
        controller.cancel(notifyDeleteEnded = notifyDeleteEnded)
    }

    override fun draw(
        canvas: Canvas,
        metrics: KeyboardMetrics,
        theme: KeyboardTheme,
        languageTag: String,
    ) {
        val currentLayout = layout ?: return
        painter.draw(
            canvas = canvas,
            metrics = metrics.fullPage,
            theme = theme,
            layout = currentLayout,
            scrollPx = controller.scrollPx,
            activeCategory = controller.activeCategory(),
            pressedHit = controller.pressedHit,
            emptyHistoryLabel = controller.emptyHistoryLabel(languageTag),
            returnPressed = controller.isReturnPressed,
            deletePressed = controller.isDeletePressed,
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

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (handleStripTouch(event)) return true
        return controller.onTouchEvent(event)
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

    fun snapshot(): EmojiPageController.EmojiPageSnapshot = controller.snapshot()

    fun restore(snapshot: EmojiPageController.EmojiPageSnapshot) = controller.restore(snapshot)
}
