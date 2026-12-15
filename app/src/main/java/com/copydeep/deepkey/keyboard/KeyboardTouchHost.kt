package com.copydeep.deepkey.keyboard

import android.util.SparseArray
import android.view.MotionEvent
import com.copydeep.deepkey.keyboard.core.FeedbackEvent
import com.copydeep.deepkey.keyboard.core.FeedbackPolicy
import com.copydeep.deepkey.keyboard.gesture.DeleteRepeatController
import com.copydeep.deepkey.keyboard.gesture.GesturePolicy
import com.copydeep.deepkey.keyboard.gesture.PlaneSwitchController
import com.copydeep.deepkey.keyboard.gesture.ShiftController
import com.copydeep.deepkey.keyboard.gesture.ShiftState
import com.copydeep.deepkey.keyboard.gesture.SpaceTrackpadController
import com.copydeep.deepkey.keyboard.t9.T9FlickOption
import com.copydeep.deepkey.keyboard.t9.T9FlickSpec
import com.copydeep.deepkey.keyboard.t9.T9GestureController
import com.copydeep.deepkey.keyboard.t9.T9Metrics
import com.copydeep.deepkey.keyboard.t9.T9Page
import com.copydeep.deepkey.keyboard.t9.T9Rect
import com.copydeep.deepkey.keyboard.tuning.ResolvedCancelThresholds

/**
 * Owns touch dispatch, modal gesture arbitration, key action execution,
 * plane/T9 page switching, and all five internal controller `*Host` adapters
 * for [KeyboardView].
 */
internal class KeyboardTouchHost(
    private val view: KeyboardView,
) {
    private val t9LongPressRunnables = SparseArray<Runnable>()

    fun createShiftHost(): ShiftController.Host = ShiftHost()

    fun createPlaneSwitchHost(): PlaneSwitchController.Host<KeyboardView.SwitchPage> = PlaneSwitchHost()

    fun createSpaceTrackpadHost(): SpaceTrackpadController.Host = SpaceTrackpadHost()

    fun createT9GestureHost(): T9GestureController.Host = T9GestureHost()

    fun createDeleteRepeatHost(
        feedbackEvent: FeedbackEvent = FeedbackEvent.KEY_DELETE,
    ): DeleteRepeatController.Host =
        object : DeleteRepeatController.Host {
            override fun postDelayed(runnable: Runnable, delayMs: Long) {
                view.handler.postDelayed(runnable, delayMs)
            }

            override fun removeCallbacks(runnable: Runnable) {
                view.handler.removeCallbacks(runnable)
            }

            override fun onDelete(isRepeat: Boolean): Boolean =
                view.listener?.onDelete(isRepeat) == true

            override fun onDeleteRepeatStarted(pointerId: Int) {
                cancelCompetingGestures(
                    except = KeyboardView.ModalGesture.DELETE_REPEAT,
                    keepPointerId = pointerId,
                )
                // The hold bubble rides the upstream repeat-start signal.
                view.revealDeleteHold()
            }

            override fun onDeleteRepeatEnded() {
                view.listener?.onDeleteRepeatEnded()
            }

            override fun feedback() {
                view.feedback(feedbackEvent)
            }

            override fun invalidate() {
                view.invalidate()
            }
        }

    fun hasExclusiveModalGesture(): Boolean =
        view.languageMenu.isActive ||
            view.popupController.accentActive ||
            view.trackpad.isActive ||
            view.t9Gesture.isCrossPopupActive ||
            view.deleteRepeat.isRepeating

    /**
     * Returns true once at least [GesturePolicy.MAX_ACTIVE_POINTERS] distinct
     * pointers are already owned by keyboard controllers. Used only to reject
     * incoming `ACTION_POINTER_DOWN` touches so 3rd+ accidental fingers never
     * interfere with active 1- or 2-finger gestures (while `MOVE`/`UP` events
     * for already-tracked pointers always proceed regardless of raw pointerCount).
     */
    private fun hasReachedMaxActivePointers(): Boolean {
        var first = -1
        var count = 0
        val limit = GesturePolicy.MAX_ACTIVE_POINTERS
        fun track(pointerId: Int): Boolean {
            if (pointerId < 0) return false
            if (count == 0) {
                first = pointerId
                count = 1
                return count >= limit
            }
            if (pointerId == first) return false
            count++
            return count >= limit
        }
        if (track(view.planeSwitch.activePointerId)) return true
        if (track(view.shift.holdPointerId)) return true
        if (track(view.shift.slidePointerId)) return true
        if (track(view.deleteRepeat.activePointerId)) return true
        if (track(view.trackpad.activePointerId)) return true
        if (track(view.languageMenu.activePointerId)) return true
        if (track(view.t9PinyinBar.activePointerId)) return true
        if (track(view.t9LandscapePanel.activePointerId)) return true
        if (view.candidates.forEachActivePointer(::track)) return true
        if (view.t9Gesture.forEachActivePointer(::track)) return true
        if (view.gesture.forEachActivePointer(::track)) return true
        return false
    }

    /**
     * Cancels every competing touch/gesture controller when a modal gesture
     * takes ownership of the keyboard, preventing stuck Shift/planeSwitch
     * states or background delete-repeat loops under multi-touch.
     */
    fun cancelCompetingGestures(
        except: KeyboardView.ModalGesture,
        keepPointerId: Int = -1,
    ) {
        view.t9PinyinBar.cancel()
        view.t9LandscapePanel.cancel()
        if (except != KeyboardView.ModalGesture.CANDIDATE_PANEL) view.candidates.cancelTouch()
        if (except != KeyboardView.ModalGesture.LANGUAGE_MENU) view.languageMenu.cancel()
        if (except != KeyboardView.ModalGesture.ACCENT &&
            except != KeyboardView.ModalGesture.T9_CROSS_POPUP
        ) {
            view.popupController.dismiss()
        }
        if (except != KeyboardView.ModalGesture.DELETE_REPEAT) {
            view.cancelDeleteGestures()
        }
        if (except != KeyboardView.ModalGesture.TRACKPAD) {
            view.trackpad.cancel()
        } else {
            view.gesture.clearLingeringPresses()
        }
        if (except != KeyboardView.ModalGesture.T9_CROSS_POPUP) {
            view.t9Gesture.clear()
            view.popupController.dismissT9Overlay()
        } else {
            view.t9Gesture.clearOtherPointers(keepPointerId)
        }
        if (except != KeyboardView.ModalGesture.PLANE_SWITCH &&
            except != KeyboardView.ModalGesture.ACCENT &&
            except != KeyboardView.ModalGesture.T9_CROSS_POPUP
        ) {
            view.planeSwitch.cancel(revert = true)
        }
        if (except != KeyboardView.ModalGesture.ACCENT) {
            view.shift.cancelHold()
            view.shift.cancelSlide()
            view.gesture.clearOtherPointers(keepPointerId)
        } else {
            if (view.shift.slidePointerId != keepPointerId) {
                view.shift.cancelSlide()
            }
            view.gesture.clearOtherPointers(
                keepPointerId = keepPointerId,
                secondKeepPointerId = view.shift.holdPointerId,
            )
        }
    }

    fun resetInteractiveState(
        resetCandidateEditor: Boolean,
        revertPlane: Boolean,
        resetTrackpadFade: Boolean,
        detaching: Boolean = false,
    ) {
        view.disarmSyllableBreakHint()
        when {
            detaching -> {
                view.quickTypeFade.reset()
                view.candidates.onDetached()
                view.t9LandscapePanel.onDetached()
            }
            resetCandidateEditor -> {
                view.quickTypeFade.reset()
                view.candidates.resetForEditor()
                view.t9LandscapePanel.resetForEditor()
            }
            else -> {
                view.quickTypeFade.clearArm()
                view.candidates.cancelTouch()
                view.t9LandscapePanel.cancel()
            }
        }
        view.languageMenu.cancel()
        view.t9PinyinBar.cancel()
        view.emojiPage.cancel()
        view.clipboardPage.cancel()
        view.t9Gesture.clear()
        view.gesture.clear()
        view.planeSwitch.cancel(revert = revertPlane)
        view.shift.cancelSlide()
        view.shift.cancelHold()
        view.deleteRepeat.cancel(notifyEnded = false)
        view.trackpad.cancel()
        if (resetTrackpadFade) view.resetTrackpadFade()
        view.popupController.dismiss()
    }

    fun syncT9PopupOverlay() {
        val t9 = view.t9Metrics
        if (!view.isT9Grid || t9 == null) {
            view.popupController.dismissT9Overlay()
            return
        }
        val cross = view.t9Gesture.crossPopupState
        val flick = if (cross == null) view.t9Gesture.flickBubbleState else null
        when {
            cross != null -> view.popupController.showT9CrossPopup(cross, view.metrics, t9, view.theme)
            flick != null -> view.popupController.showT9FlickBubble(flick, view.metrics, t9, view.theme)
            else -> view.popupController.dismissT9Overlay()
        }
    }

    fun isPointerOnKeyForAccent(pointerId: Int, key: KeyRect): Boolean {
        if (view.gesture.isPressedBy(pointerId, key)) return true
        if (pointerId == view.planeSwitch.activePointerId) {
            return view.geometry.keyRects.getOrNull(view.planeSwitch.targetKeyIndex)?.key?.id == key.key.id
        }
        return false
    }

    fun isKeyPressed(item: KeyRect): Boolean {
        if (view.isT9Grid && view.t9Gesture.isKeyHighlighted(item.key.id)) {
            return true
        }
        if (item === view.geometry.keyRects.getOrNull(view.planeSwitch.targetKeyIndex) &&
            (
                item.key.type == KeyType.CHAR ||
                    item.key.type == KeyType.T9_LETTER ||
                    item.key.type == KeyType.T9_PUNCT_CYCLE ||
                    item.key.type == KeyType.SPACE ||
                    item.key.type == KeyType.KAOMOJI
                )
        ) {
            return true
        }
        return view.gesture.isPressed(item)
    }

    fun commitAccentText(text: String, baseKey: String = "") {
        val shouldReturn = shouldCharReturnToLetters(baseKey)
        view.listener?.onAccentChar(text)
        if (shouldReturn) returnToLetters()
        view.shift.onCharCommitted()
    }

    fun commitAccentIfActive(pointerId: Int): Boolean {
        if (!view.popupController.isAccentActiveFor(pointerId)) return false
        val baseKey = view.popupController.accentKey?.let { view.labelOf(it.key) } ?: ""
        val text = view.popupController.accentCommitText(baseKey)
        view.popupController.dismiss()
        if (text.isNotEmpty()) commitAccentText(text, baseKey)
        view.invalidate()
        return true
    }

    fun onTouchEvent(event: MotionEvent): Boolean {
        when (view.activePage) {
            KeyboardPage.EMOJI -> {
                if (event.actionMasked == MotionEvent.ACTION_UP) view.performClick()
                return view.emojiPage.onTouchEvent(event)
            }
            KeyboardPage.CLIPBOARD -> {
                if (event.actionMasked == MotionEvent.ACTION_UP) view.performClick()
                return view.clipboardPage.onTouchEvent(event)
            }
            null -> Unit
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN,
            MotionEvent.ACTION_POINTER_DOWN,
            -> {
                // While a modal gesture owns the keyboard, other fingers must
                // not press keys, touch the candidate strip, or replace popups.
                if (hasExclusiveModalGesture()) {
                    return true
                }
                if (event.actionMasked == MotionEvent.ACTION_POINTER_DOWN &&
                    hasReachedMaxActivePointers()
                ) {
                    return true
                }
                if (view.isLandscapeT9Grid) {
                    val panel = view.t9Metrics?.landscapePanel
                    val downPointerId = event.getPointerId(event.actionIndex)
                    if (panel != null && view.t9LandscapePanel.onDown(
                            event = event,
                            panel = panel,
                            metrics = view.metrics,
                            stripMode = view.stripMode,
                            candidates = if (view.suggestionBarVisible) view.suggestions else emptyList(),
                            pinyinOptions = if (view.suggestionBarVisible) view.t9PinyinBar.options else emptyList(),
                            planeSwitchMode = view.planeSwitch.mode,
                            onChordInteraction = {
                                if (view.planeSwitch.isActive && downPointerId != view.planeSwitch.activePointerId) {
                                    view.planeSwitch.onChordInteraction()
                                }
                            },
                        )
                    ) {
                        return true
                    }
                }
                if (view.isPortraitT9Grid &&
                    view.suggestionBarVisible &&
                    GesturePolicy.allowsPinyinBar(view.planeSwitch.mode)
                ) {
                    val t9 = view.t9Metrics
                    val downPointerId = event.getPointerId(event.actionIndex)
                    if (t9 != null && view.t9PinyinBar.onDown(event, t9)) {
                        if (view.t9PinyinBar.options.isNotEmpty() &&
                            view.planeSwitch.isActive &&
                            downPointerId != view.planeSwitch.activePointerId
                        ) {
                            view.planeSwitch.onChordInteraction()
                        }
                        return true
                    }
                }
                if (view.candidates.onTouchEvent(event)) return true
                if (view.planeSwitch.isSliding) return true
                if (view.isT9Grid && handleT9PointerDown(event, event.actionIndex)) {
                    return true
                }
                view.gesture.onPointerDown(event, event.actionIndex)
            }

            MotionEvent.ACTION_MOVE -> {
                if (view.isLandscapeT9Grid && !hasExclusiveModalGesture()) {
                    view.t9Metrics?.landscapePanel?.let { panel ->
                        view.t9LandscapePanel.onMove(
                            event = event,
                            panel = panel,
                            metrics = view.metrics,
                            stripMode = view.stripMode,
                            candidates = if (view.suggestionBarVisible) view.suggestions else emptyList(),
                            pinyinOptions = if (view.suggestionBarVisible) view.t9PinyinBar.options else emptyList(),
                            moveSlopPx = view.moveSlopPx,
                        )
                    }
                }
                if (view.isPortraitT9Grid && view.suggestionBarVisible && !hasExclusiveModalGesture()) {
                    view.t9Metrics?.let { view.t9PinyinBar.onMove(event, it, view.moveSlopPx) }
                }
                if (view.candidates.chinesePanelExpanded) {
                    view.candidates.onTouchEvent(event)
                } else {
                    for (i in 0 until event.pointerCount) {
                        val pid = event.getPointerId(i)
                        val px = event.getX(i)
                        val py = event.getY(i)
                        if (view.t9Gesture.ownsPointer(pid)) {
                            view.t9Gesture.onPointerMove(pid, px, py)
                        } else {
                            view.t9Gesture.updateSlideCrossPopupPosition(pid, px, py)
                        }
                    }
                    // Collapsed strip touch tracks its own pointer without
                    // starving concurrent key gestures on other fingers.
                    view.candidates.onTouchEvent(event)
                    if (!view.t9Gesture.isCrossPopupActive) {
                        view.gesture.onMove(event)
                    }
                }
            }

            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_POINTER_UP,
            -> {
                if (event.actionMasked == MotionEvent.ACTION_UP) view.performClick()
                if (view.t9LandscapePanel.onUp(
                        event = event,
                        panel = view.t9Metrics?.landscapePanel,
                        pinyinCount = if (view.suggestionBarVisible) view.t9PinyinBar.options.size else 0,
                        onCandidateSelected = view.strip::dispatchT9LandscapeCandidate,
                        onPinyinSelected = { index -> view.listener?.onChinesePinyinSelected(index) },
                    )
                ) {
                    return true
                }
                if (view.t9PinyinBar.onUp(event) { index ->
                        if (view.candidates.chinesePanelExpanded) {
                            view.strip.preserveExpandedPanelOnNextUpdate = true
                        }
                        try {
                            view.listener?.onChinesePinyinSelected(index)
                        } finally {
                            view.strip.preserveExpandedPanelOnNextUpdate = false
                        }
                    }
                ) {
                    return true
                }
                if (view.candidates.onTouchEvent(event)) return true
                val upPointerId = event.getPointerId(event.actionIndex)
                val wasSlideCrossPopup = view.t9Gesture.isCrossPopupActiveFor(upPointerId) &&
                    upPointerId == view.planeSwitch.activePointerId
                if (view.t9Gesture.onPointerUp(upPointerId)) {
                    if (wasSlideCrossPopup) {
                        // The slide-opened cross popup replaced the slide target;
                        // end the temporary page switch and return without double-committing.
                        view.planeSwitch.cancel(revert = true)
                    }
                    return true
                }
                view.gesture.onPointerUp(event, event.actionIndex)
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                val wasTrackpad = view.trackpad.isActive
                val wasDeleteRepeating = view.isDeleteRepeating
                view.cancelTouch()
                if (wasTrackpad) view.onTrackpadEnded()
                if (wasDeleteRepeating) view.listener?.onDeleteRepeatEnded()
            }
        }
        return true
    }

    fun performKey(item: KeyRect, pendingChar: String? = null) {
        val key = item.key
        when (key.type) {
            KeyType.CHAR -> {
                val text = pendingChar ?: view.labelOf(key)
                val shouldReturn = shouldCharReturnToLetters(text)
                view.listener?.onChar(text)
                if (shouldReturn) returnToLetters()
                // One-shot shift; the service may re-enable it for a new sentence.
                view.shift.onCharCommitted()
            }
            KeyType.T9_LETTER -> {
                val digit = key.chars.firstOrNull()?.firstOrNull()
                if (digit != null) view.listener?.onT9Token(digit)
            }
            KeyType.T9_PUNCT_CYCLE -> {
                view.listener?.onT9PunctuationTap(key.id)
            }
            KeyType.T9_PINYIN_SELECT -> view.listener?.onChinesePinyinCycle()
            KeyType.T9_DELIMITER -> view.listener?.onT9Token('\'')
            KeyType.T9_MORE -> switchT9Page(
                if (view.t9Page == T9Page.NUMBERS_MORE) T9Page.NUMBERS else T9Page.NUMBERS_MORE,
            )
            KeyType.SHIFT -> Unit // handled by ShiftController
            KeyType.DELETE -> view.listener?.onDelete(isRepeat = false)
            KeyType.SPACE -> {
                val shouldReturn = shouldSpaceReturnToLetters()
                view.listener?.onSpace()
                if (shouldReturn) returnToLetters()
            }
            KeyType.RETURN -> view.listener?.onReturn()
            KeyType.SWITCH_NUMBERS,
            KeyType.SWITCH_SYMBOLS,
            KeyType.SWITCH_ALPHA,
            -> when (val target = switchTargetFor(key.type)) {
                is KeyboardView.SwitchPage.T9 -> switchT9Page(target.page)
                is KeyboardView.SwitchPage.Qwerty -> switchPlane(target.plane)
                null -> Unit
            }
            KeyType.LANGUAGE -> view.listener?.onLanguageSwitch()
            KeyType.KAOMOJI -> {
                view.listener?.onKaomoji()
                if (!view.inputMode.isT9 || view.t9Page != T9Page.LETTERS) {
                    returnToLetters()
                }
            }
        }
        view.invalidate()
    }

    fun switchPlane(target: Plane, exitKaomoji: Boolean = true) {
        if (exitKaomoji) view.exitKaomoji()
        val changed = view.plane != target
        view.gesture.clearLingeringPresses()
        view.popupController.dismissPendingCallout()
        view.setPlaneInternal(target)
        view.strip.applyReturnState()
        view.geometry.rebuildKeys()
        if (changed && !view.isFullPageActive) {
            view.listener?.onPlaneChanged()
        }
    }

    fun switchT9Page(target: T9Page, exitKaomoji: Boolean = true) {
        if (exitKaomoji) view.exitKaomoji()
        val changed = view.t9Page != target
        if (changed && view.strip.t9PunctuationStripActive) {
            view.listener?.onT9PunctuationConfirm()
        }
        val leavingGrid = view.isT9Grid && !target.isGridPage
        view.t9Gesture.clear()
        view.popupController.dismissT9Overlay()
        view.gesture.clearLingeringPresses()
        view.popupController.dismissPendingCallout()
        view.t9PinyinBar.cancel()
        view.t9LandscapePanel.cancel()
        view.setT9PageInternal(target)
        view.strip.applyReturnState()
        if (leavingGrid) {
            view.candidates.collapsePanel()
        }
        // All 5 T9 pages share a constant vertical frame in both portrait (378pt)
        // and landscape (bar-off height), so switching pages never resizes.
        view.geometry.rebuildKeys()
        if (changed && !view.isFullPageActive) {
            view.listener?.onPlaneChanged()
        }
    }

    fun planeForSwitch(type: KeyType): Plane? = when (type) {
        KeyType.SWITCH_NUMBERS -> Plane.NUMBERS
        KeyType.SWITCH_SYMBOLS -> Plane.SYMBOLS
        KeyType.SWITCH_ALPHA -> Plane.LETTERS
        else -> null
    }

    fun switchTargetFor(type: KeyType): KeyboardView.SwitchPage? = if (view.inputMode.isT9) {
        when (type) {
            KeyType.SWITCH_NUMBERS -> KeyboardView.SwitchPage.T9(
                if (view.t9Page == T9Page.SYMBOLS_SECONDARY) T9Page.SYMBOLS_PRIMARY else T9Page.NUMBERS,
            )
            KeyType.SWITCH_SYMBOLS -> KeyboardView.SwitchPage.T9(
                if (view.t9Page == T9Page.SYMBOLS_PRIMARY) T9Page.SYMBOLS_SECONDARY else T9Page.SYMBOLS_PRIMARY,
            )
            KeyType.SWITCH_ALPHA -> when {
                view.chineseInputAllowed -> KeyboardView.SwitchPage.T9(T9Page.LETTERS)
                view.t9Page.isSymbolPage -> KeyboardView.SwitchPage.T9(T9Page.NUMBERS)
                else -> null
            }
            else -> null
        }
    } else {
        planeForSwitch(type)?.let(KeyboardView.SwitchPage::Qwerty)
    }

    private val effectiveJumpMode: InputMode
        get() = if (view.inputMode.isT9 && !view.chineseInputAllowed) {
            InputMode.ENGLISH
        } else {
            view.inputMode
        }

    private fun shouldCharReturnToLetters(baseKey: String): Boolean =
        isOnSymbolOrNumberPage() && PlaneJumpRules.charReturnsToLetters(effectiveJumpMode, baseKey)

    private fun shouldSpaceReturnToLetters(): Boolean =
        !view.isChineseInputState() &&
            isOnSymbolOrNumberPage() &&
            PlaneJumpRules.spaceReturnsToLetters(effectiveJumpMode)

    private fun isOnSymbolOrNumberPage(): Boolean =
        if (view.inputMode.isT9) view.t9Page.isSymbolPage else view.plane != Plane.LETTERS

    private fun returnToLetters() {
        view.planeSwitch.cancel(revert = false)
        if (view.inputMode.isT9) {
            val target = if (view.chineseInputAllowed) T9Page.LETTERS else T9Page.NUMBERS
            switchT9Page(target, exitKaomoji = false)
        } else {
            switchPlane(Plane.LETTERS, exitKaomoji = false)
        }
    }

    private fun handleT9PointerDown(event: MotionEvent, index: Int): Boolean {
        val x = event.getX(index)
        val y = event.getY(index)
        val item = view.findKey(x, y) ?: return false
        val key = item.key
        val tapCommit = when (key.type) {
            KeyType.CHAR -> view.labelOf(key)
            KeyType.T9_LETTER -> key.chars.firstOrNull().orEmpty()
            KeyType.T9_PUNCT_CYCLE -> key.chars.firstOrNull().orEmpty()
            else -> ""
        }
        val pointerId = event.getPointerId(index)
        val bounds = T9Rect(item.rect.left, item.rect.top, item.rect.right, item.rect.bottom)
        val hitBounds = view.t9Metrics?.hitBoundsFor(bounds) ?: bounds
        val claimed = view.t9Gesture.onPointerDown(
            pointerId = pointerId,
            keyId = key.id,
            keyType = key.type,
            keyLabel = key.label,
            tapCommitText = tapCommit,
            bounds = bounds,
            x = x,
            y = y,
            hitBounds = hitBounds,
        )
        if (claimed && view.planeSwitch.isActive && pointerId != view.planeSwitch.activePointerId) {
            view.planeSwitch.onChordInteraction()
        }
        return claimed
    }

    private inner class ShiftHost : ShiftController.Host {
        override fun onStateChanged(state: ShiftState) {
            view.invalidate()
            view.listener?.onShiftStateChanged()
        }

        override fun invalidate() {
            syncT9PopupOverlay()
            view.invalidate()
        }

        override fun onSyllableBreak() {
            view.listener?.onSyllableBreak()
        }
    }

    private inner class PlaneSwitchHost : PlaneSwitchController.Host<KeyboardView.SwitchPage> {
        override val moveSlopPx: Float
            get() = view.moveSlopPx

        override val currentPage: KeyboardView.SwitchPage
            get() = if (view.inputMode.isT9) {
                KeyboardView.SwitchPage.T9(view.t9Page)
            } else {
                KeyboardView.SwitchPage.Qwerty(view.plane)
            }

        override fun keyIndexAt(x: Float, y: Float): Int {
            val key = view.findKey(x, y) ?: return -1
            return view.geometry.keyRects.indexOfFirst { it === key }
        }

        override fun keyTypeAt(index: Int): KeyType =
            view.geometry.keyRects.getOrNull(index)?.key?.type ?: KeyType.SHIFT

        override fun dismissPopup() {
            view.popupController.dismiss()
        }

        override fun setPage(page: KeyboardView.SwitchPage) {
            when (page) {
                is KeyboardView.SwitchPage.T9 -> switchT9Page(page.page)
                is KeyboardView.SwitchPage.Qwerty -> switchPlane(page.plane)
            }
        }

        override fun previewCharKey(pointerId: Int, keyIndex: Int, x: Float, y: Float) {
            val item = view.geometry.keyRects.getOrNull(keyIndex) ?: return
            if (view.isT9Grid) {
                val key = item.key
                if (T9FlickSpec.isFlickableKey(key.type, key.id)) {
                    val tapCommit = key.chars.firstOrNull().orEmpty()
                    view.t9Gesture.scheduleSlideCrossPopup(
                        pointerId = pointerId,
                        keyId = key.id,
                        keyType = key.type,
                        keyLabel = key.label,
                        tapCommitText = tapCommit,
                        bounds = T9Rect(item.rect.left, item.rect.top, item.rect.right, item.rect.bottom),
                        x = x,
                        y = y,
                    )
                } else {
                    view.t9Gesture.cancelSlideCrossPopup(pointerId)
                }
                return
            }
            if (item.key.type == KeyType.KAOMOJI) {
                view.popupController.clearPreview(pointerId)
                return
            }
            view.previewCharKey(pointerId, item, x, y)
        }

        override fun clearPreview(pointerId: Int) {
            view.t9Gesture.cancelSlideCrossPopup(pointerId)
            view.popupController.clearPreview(pointerId)
        }

        override fun performKey(keyIndex: Int) {
            val item = view.geometry.keyRects.getOrNull(keyIndex) ?: return
            // Sliding onto .,: via temporary 123-hold commits "." directly without
            // entering tap-cycling wait state before returning to the letters page.
            if (item.key.type == KeyType.T9_PUNCT_CYCLE) {
                val primary = item.key.chars.firstOrNull().orEmpty()
                if (primary.isNotEmpty()) view.listener?.onChar(primary)
                return
            }
            this@KeyboardTouchHost.performKey(item)
        }

        override fun invalidate() {
            syncT9PopupOverlay()
            view.invalidate()
        }
    }

    private inner class SpaceTrackpadHost : SpaceTrackpadController.Host {
        override val stepPx: Float
            get() {
                val stepPt = if (view.geometry.environment.isLandscape) {
                    view.tuning.gestures.landscapeTrackpadStepPt
                } else {
                    view.tuning.gestures.portraitTrackpadStepPt
                }
                return view.metrics.appearance.visualPtPx * stepPt
            }

        override fun postDelayed(runnable: Runnable, delayMs: Long) {
            view.handler.postDelayed(runnable, delayMs)
        }

        override fun removeCallbacks(runnable: Runnable) {
            view.handler.removeCallbacks(runnable)
        }

        override fun setActive(active: Boolean) {
            if (active) {
                if (view.strip.t9PunctuationStripActive) {
                    view.listener?.onT9PunctuationConfirm()
                }
                cancelCompetingGestures(
                    except = KeyboardView.ModalGesture.TRACKPAD,
                    keepPointerId = view.trackpad.activePointerId,
                )
            }
            view.animateTrackpadFade(if (active) 1f else 0f)
            if (active) {
                view.listener?.onTrackpadStarted()
            } else {
                view.listener?.onTrackpadStopped()
            }
        }

        override fun moveCursor(direction: Int) {
            view.listener?.onMoveCursor(direction)
        }

        override fun drag(x: Float, y: Float): Boolean =
            view.listener?.onTrackpadDrag(x, y) == true

        override fun feedback() {
            view.feedback(FeedbackEvent.LONG_PRESS_OPEN)
        }

        override fun invalidate() {
            syncT9PopupOverlay()
            view.invalidate()
        }
    }

    private inner class T9GestureHost : T9GestureController.Host {
        override val moveSlopPx: Float
            get() = view.moveSlopPx

        override val colPitchPx: Float
            get() = view.t9Metrics?.colPitchPx ?: (view.metrics.scaleX * T9Metrics.COL_PITCH_PT)

        override val rowPitchPx: Float
            get() = view.t9Metrics?.rowPitchPx ?: view.metrics.rowPitchPx

        override val contentLeftPx: Float
            get() = view.t9Metrics?.keyContentLeftPx ?: view.metrics.contentLeftPx

        override val contentRightPx: Float
            get() = view.t9Metrics?.keyContentRightPx
                ?: (view.metrics.contentLeftPx + view.metrics.contentWidthPx)

        override fun crossPopupCancelThresholds(keyBounds: T9Rect): ResolvedCancelThresholds =
            view.tuning.gestures.t9CrossPopupCancel.resolve(
                landscape = view.geometry.environment.isLandscape,
                keyWidthPx = keyBounds.width,
                keyHeightPx = keyBounds.height,
                visualPtPx = view.metrics.appearance.visualPtPx,
                contentWidthPx = view.metrics.contentWidthPx,
            )

        override fun canOpenCrossPopup(): Boolean =
            view.isT9Grid && !hasExclusiveModalGesture() && !view.candidates.chinesePanelExpanded

        override fun isSlideCrossPopupStillTargeted(pointerId: Int, keyId: String): Boolean =
            view.planeSwitch.isActive &&
                view.planeSwitch.activePointerId == pointerId &&
                view.geometry.keyRects.getOrNull(view.planeSwitch.targetKeyIndex)?.key?.id == keyId

        override fun scheduleLongPress(pointerId: Int, delayMs: Long, action: () -> Unit) {
            cancelLongPress(pointerId)
            val runnable = Runnable {
                t9LongPressRunnables.remove(pointerId)
                action()
            }
            t9LongPressRunnables.put(pointerId, runnable)
            view.handler.postDelayed(runnable, delayMs)
        }

        override fun cancelLongPress(pointerId: Int) {
            t9LongPressRunnables.get(pointerId)?.let { runnable ->
                view.handler.removeCallbacks(runnable)
                t9LongPressRunnables.remove(pointerId)
            }
        }

        override fun onCrossPopupOpened(pointerId: Int) {
            if (view.strip.t9PunctuationStripActive) {
                view.listener?.onT9PunctuationConfirm()
            }
            cancelCompetingGestures(
                except = KeyboardView.ModalGesture.T9_CROSS_POPUP,
                keepPointerId = pointerId,
            )
        }

        override fun onPressFeedback(type: KeyType) {
            view.feedback(FeedbackPolicy.eventForKey(type))
        }

        override fun onLongPressOpenFeedback() {
            view.feedback(FeedbackEvent.LONG_PRESS_OPEN)
        }

        override fun onSelectionTickFeedback() {
            view.feedback(FeedbackEvent.SELECTION_TICK)
        }

        override fun onCommitTap(keyId: String, type: KeyType, commitText: String) {
            when (type) {
                KeyType.CHAR -> if (commitText.isNotEmpty()) view.listener?.onChar(commitText)
                KeyType.T9_LETTER -> commitText.firstOrNull()?.let { view.listener?.onT9Token(it) }
                KeyType.T9_PUNCT_CYCLE -> view.listener?.onT9PunctuationTap(keyId)
                else -> Unit
            }
        }

        override fun onCommitFlickOption(option: T9FlickOption) {
            if (option.isLetterToken) {
                option.commitText.firstOrNull()?.let { view.listener?.onT9Token(it) }
            } else if (option.commitText.isNotEmpty()) {
                view.listener?.onChar(option.commitText)
            }
        }

        override fun invalidate() {
            syncT9PopupOverlay()
            view.invalidate()
        }
    }
}
