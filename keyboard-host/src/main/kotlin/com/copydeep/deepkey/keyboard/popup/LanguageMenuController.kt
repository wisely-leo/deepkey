package com.copydeep.deepkey.keyboard.popup

import android.os.Handler
import com.copydeep.deepkey.core.tuning.KeyboardStrings
import com.copydeep.deepkey.keyboard.KeyRect
import com.copydeep.deepkey.keyboard.KeyboardMetrics
import com.copydeep.deepkey.keyboard.core.DelayedTimer
import com.copydeep.deepkey.keyboard.core.FeedbackEvent
import com.copydeep.deepkey.keyboard.overlay.SharedOverlayHost
import com.copydeep.deepkey.keyboard.theme.KeyboardTheme
import com.copydeep.deepkey.keyboard.tuning.KeyboardTuning
import com.copydeep.deepkey.keyboard.tuning.ResolvedCancelThresholds

/**
 * Long-press state for the globe key. A press held for the standard long-press
 * delay opens a three-row menu (Clipboard, Emoji, Hide) with Hide selected by
 * default; the finger can slide between rows before lifting.
 */
internal class LanguageMenuController(
    private val host: Host,
    private val tuning: KeyboardTuning,
    private val isKeyStillPressed: (pointerId: Int, key: KeyRect) -> Boolean,
    private val canOpen: () -> Boolean,
    private val onOpened: (pointerId: Int) -> Unit,
) {
    interface Host {
        val overlayHost: SharedOverlayHost
        val handler: Handler
        val metrics: KeyboardMetrics
        val theme: KeyboardTheme
        val moveSlopPx: Float
        val chromeLanguageTag: String

        /**
         * True when the fullscreen 26-key layout is active. Its bottom strip
         * already exposes dedicated Emoji and Hide keys, so the globe menu
         * keeps only the Clipboard row.
         */
        val usesFullscreenBottomStrip: Boolean

        fun resolveCurrentKey(keyId: String): KeyRect?
        fun feedback(event: FeedbackEvent)
        fun onClipboardMenuSelected()
        fun onEmojiMenuSelected()
        fun onHideKeyboardMenuSelected()
    }

    companion object {
        const val CLIPBOARD = 0
        const val EMOJI = 1
        const val HIDE = 2
        private val ALL_OPTIONS = intArrayOf(CLIPBOARD, EMOJI, HIDE)
        private val FULLSCREEN_OPTIONS = intArrayOf(CLIPBOARD)
    }

    private var popup: LanguageMenuPopup? = null

    private var pointerId = -1
    val activePointerId: Int
        get() = pointerId
    private var key: KeyRect? = null
    private var downX = 0f
    private var downY = 0f
    private var cancelThresholds = ResolvedCancelThresholds()
    private val longPressTimer = DelayedTimer(host.handler)

    var isActive = false
        private set

    private var selected = HIDE
    private var menuOptions: IntArray = ALL_OPTIONS

    fun start(pointerId: Int, key: KeyRect, x: Float, y: Float) {
        cancel()
        this.pointerId = pointerId
        this.key = key
        downX = x
        downY = y
        longPressTimer.schedule(tuning.gestures.longPressMs) {
            val pendingKey = this.key
            val currentKey = pendingKey?.let { host.resolveCurrentKey(it.key.id) }
            if (currentKey == null ||
                !isKeyStillPressed(pointerId, currentKey) ||
                !canOpen()
            ) {
                cancel()
                return@schedule
            }
            val liveMetrics = host.metrics
            val options = if (host.usesFullscreenBottomStrip) FULLSCREEN_OPTIONS else ALL_OPTIONS
            val allLabels = KeyboardStrings.locale(host.chromeLanguageTag).globeMenu
            val labels = options.map { allLabels[it] }
            val defaultSelected = options.lastIndex
            val menuPopup = popup ?: LanguageMenuPopup(host.overlayHost).also { popup = it }
            val shown = menuPopup.show(
                keyRect = currentKey.rect,
                metrics = liveMetrics,
                theme = host.theme,
                labels = labels,
                selected = defaultSelected,
                onPreempted = ::clearStateWithoutDismissingWindow,
            )
            if (!shown) {
                cancel()
                return@schedule
            }
            this.key = currentKey
            menuOptions = options
            isActive = true
            selected = defaultSelected
            cancelThresholds = tuning.gestures.languageMenuCancel.resolve(
                landscape = liveMetrics.isLandscape,
                keyWidthPx = currentKey.rect.width(),
                keyHeightPx = currentKey.rect.height(),
                visualPtPx = liveMetrics.appearance.visualPtPx,
                contentWidthPx = liveMetrics.contentWidthPx,
            )
            onOpened(pointerId)
            host.feedback(FeedbackEvent.LONG_PRESS_OPEN)
        }
    }

    fun move(pointerId: Int, x: Float, y: Float): Boolean {
        if (pointerId != this.pointerId) return false
        if (!isActive) {
            val slop = host.moveSlopPx
            val dx = x - downX
            val dy = y - downY
            if (dx * dx + dy * dy >= slop * slop) {
                longPressTimer.cancel()
            }
            return false
        }
        val menuRight = popup?.menuRightPx ?: Float.POSITIVE_INFINITY
        if (cancelThresholds.isExceeded(overflowRight = x - menuRight)) {
            cancel()
            return true
        }
        val index = popup?.indexAt(y) ?: -1
        if (index in menuOptions.indices) {
            if (index != selected) {
                selected = index
                popup?.updateSelection(index)
                host.feedback(FeedbackEvent.SELECTION_TICK)
            }
        }
        return true
    }

    /** Returns true when the release was consumed by the menu. */
    fun up(pointerId: Int): Boolean {
        if (pointerId != this.pointerId) return false
        val wasActive = isActive
        val choice = menuOptions.getOrNull(selected)
        cancel()
        if (!wasActive) return false
        when (choice) {
            CLIPBOARD -> host.onClipboardMenuSelected()
            EMOJI -> host.onEmojiMenuSelected()
            HIDE -> host.onHideKeyboardMenuSelected()
        }
        return true
    }

    fun cancel() {
        longPressTimer.cancel()
        popup?.dismiss()
        resetSessionFields()
    }

    private fun clearStateWithoutDismissingWindow() {
        longPressTimer.cancel()
        popup?.clearStateWithoutDismissingWindow()
        resetSessionFields()
    }

    private fun resetSessionFields() {
        pointerId = -1
        key = null
        isActive = false
        selected = HIDE
        menuOptions = ALL_OPTIONS
        cancelThresholds = ResolvedCancelThresholds()
    }
}
