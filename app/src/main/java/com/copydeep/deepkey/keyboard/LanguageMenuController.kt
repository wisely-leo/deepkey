package com.copydeep.deepkey.keyboard

import com.copydeep.deepkey.keyboard.tuning.KeyboardTuning
import kotlin.math.abs

/**
 * Long-press state for the globe key. A press held for the standard long-press
 * delay opens a three-row menu (Clipboard, Emoji, Hide) with Hide selected by
 * default; the finger can slide between rows before lifting.
 */
internal class LanguageMenuController(
    private val view: KeyboardView,
    private val tuning: KeyboardTuning,
    private val isKeyStillPressed: (pointerId: Int, key: KeyRect) -> Boolean,
    private val canOpen: () -> Boolean,
    private val onOpened: (pointerId: Int) -> Unit,
) {

    companion object {
        const val CLIPBOARD = 0
        const val EMOJI = 1
        const val HIDE = 2
        /** Nine-key / full-keyboard switch, added below Hide. */
        const val NINE_KEY = 3
    }

    private var popup: LanguageMenuPopup? = null

    private var pointerId = -1
    private var key: KeyRect? = null
    private var downX = 0f
    private var downY = 0f
    private var cancelThresholdPx = 0f
    private val longPressTimer = DelayedTimer(view.handler)

    var isActive = false
        private set

    private var selected = HIDE

    fun start(pointerId: Int, key: KeyRect, x: Float, y: Float) {
        cancel()
        this.pointerId = pointerId
        this.key = key
        downX = x
        downY = y
        longPressTimer.schedule(tuning.gestures.longPressMs) {
            val currentKey = this.key ?: return@schedule
            if (!isKeyStillPressed(pointerId, currentKey)) return@schedule
            if (!canOpen()) return@schedule
            onOpened(pointerId)
            isActive = true
            selected = HIDE
            cancelThresholdPx = tuning.gestures.languageMenuCancel.resolvePx(
                visualPtPx = view.metrics.appearance.visualPtPx,
                contentWidthPx = view.metrics.contentWidthPx,
                landscape = view.metrics.isLandscape,
            )
            val nineKeyLabel = when {
                view.inputMode.isChinese -> if (view.isNineKeyActive) "全键盘" else "9键"
                else -> if (view.isNineKeyActive) "QWERTY" else "9-key"
            }
            val labels = if (view.inputMode.isChinese) {
                listOf("剪切板", "表情", "收起", nineKeyLabel)
            } else {
                listOf("Clipboard", "Emoji", "Hide", nineKeyLabel)
            }
            val menuPopup = popup ?: LanguageMenuPopup(view).also { popup = it }
            menuPopup.show(
                currentKey.rect,
                view.metrics,
                view.theme,
                labels,
                selected,
            )
            view.feedback(FeedbackEvent.LONG_PRESS_OPEN)
        }
    }

    /**
     * Returns true while the menu owns the pointer. Before the menu appears,
     * moving beyond `moveSlopPt` cancels the pending long press and leaves the
     * normal key-slide behaviour alone.
     */
    fun move(pointerId: Int, x: Float, y: Float): Boolean {
        if (pointerId != this.pointerId) return false
        if (!isActive) {
            val slop = view.moveSlopPx
            if (abs(x - downX) >= slop || abs(y - downY) >= slop) {
                longPressTimer.cancel()
            }
            return false
        }
        if (tuning.gestures.languageMenuCancel.isTriggered(
                originX = downX,
                originY = downY,
                x = x,
                y = y,
                thresholdPx = cancelThresholdPx,
            )
        ) {
            cancel()
            return true
        }
        val index = popup?.indexAt(y) ?: -1
        if (index in CLIPBOARD..NINE_KEY) {
            if (index != selected) {
                selected = index
                popup?.updateSelection(index)
                view.feedback(FeedbackEvent.SELECTION_TICK)
            }
        }
        return true
    }

    /** Returns true when the release was consumed by the menu. */
    fun up(pointerId: Int): Boolean {
        if (pointerId != this.pointerId) return false
        val wasActive = isActive
        val choice = selected
        cancel()
        if (!wasActive) return false
        when (choice) {
            CLIPBOARD -> view.listener?.onClipboardMenuSelected()
            EMOJI -> view.listener?.onEmojiMenuSelected()
            HIDE -> view.listener?.onHideKeyboardMenuSelected()
            NINE_KEY -> view.listener?.onNineKeyToggle()
        }
        return true
    }

    fun cancel() {
        longPressTimer.cancel()
        popup?.dismiss()
        pointerId = -1
        key = null
        isActive = false
        selected = HIDE
        cancelThresholdPx = 0f
    }
}
