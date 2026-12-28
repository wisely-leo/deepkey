package com.copydeep.deepkey.keyboard

import android.graphics.RectF
import android.os.Handler
import android.view.MotionEvent
import android.view.View
import com.copydeep.deepkey.core.model.FullPageId
import com.copydeep.deepkey.core.model.KeyPageId
import com.copydeep.deepkey.core.model.KeySpec
import com.copydeep.deepkey.core.model.KeyType
import com.copydeep.deepkey.core.model.PinyinTapHint
import com.copydeep.deepkey.core.model.ShiftState
import com.copydeep.deepkey.core.spi.GlobalImeEvent
import com.copydeep.deepkey.core.spi.PackKeyEvent
import com.copydeep.deepkey.core.spi.PageSwitchRequest
import com.copydeep.deepkey.keyboard.candidate.CandidateHost
import com.copydeep.deepkey.keyboard.candidate.CandidateLayoutStore
import com.copydeep.deepkey.keyboard.candidate.StripMode
import com.copydeep.deepkey.keyboard.core.FeedbackEvent
import com.copydeep.deepkey.keyboard.gesture.DeleteHoldController
import com.copydeep.deepkey.keyboard.gesture.DeleteRepeatController
import com.copydeep.deepkey.keyboard.gesture.KeyGestureHost
import com.copydeep.deepkey.keyboard.gesture.ModalGesture
import com.copydeep.deepkey.keyboard.gesture.ModalGestureCoordinator
import com.copydeep.deepkey.keyboard.gesture.PlaneSwitchController
import com.copydeep.deepkey.keyboard.gesture.ShiftController
import com.copydeep.deepkey.keyboard.gesture.SpaceTrackpadController
import com.copydeep.deepkey.keyboard.overlay.SharedOverlayHost
import com.copydeep.deepkey.keyboard.popup.LanguageMenuController
import com.copydeep.deepkey.keyboard.theme.KeyboardTheme
import com.copydeep.deepkey.keyboard.tuning.KeyboardTuning

/**
 * Owns touch dispatch, modal gesture arbitration, key action execution,
 * pack-agnostic page switching, and all internal controller `*Host` adapters
 * for [KeyboardView].
 */
internal class KeyboardTouchHost(
    private val view: KeyboardView,
) {
    private val modalCoordinator = ModalGestureCoordinator(ModalHost())

    fun createKeyGestureHost(): KeyGestureHost<KeyPageId> = KeyGestureHostAdapter()

    fun createCandidateHost(): CandidateHost = CandidateHostAdapter()

    fun createLanguageMenuHost(): LanguageMenuController.Host = LanguageMenuHostAdapter()

    fun createShiftHost(): ShiftController.Host = ShiftHost()

    fun createPlaneSwitchHost(): PlaneSwitchController.Host<KeyPageId> = PlaneSwitchHost()

    fun createSpaceTrackpadHost(): SpaceTrackpadController.Host = SpaceTrackpadHost()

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
                view.listener?.onPackEvent(PackKeyEvent.Delete(isRepeat)) == true

            override fun onDeleteRepeatStarted(pointerId: Int) {
                cancelCompetingGestures(
                    except = ModalGesture.DELETE_REPEAT,
                    keepPointerId = pointerId,
                )
                // The hold bubble rides the repeat-start signal.
                view.revealDeleteHold()
            }

            override fun onDeleteRepeatEnded() {
                view.listener?.onPackEvent(PackKeyEvent.DeleteRepeatEnded)
            }

            override fun feedback() {
                view.feedback(feedbackEvent)
            }

            override fun invalidate() {
                view.invalidate()
            }
        }

    fun hasExclusiveModalGesture(): Boolean = modalCoordinator.hasExclusiveModalGesture()

    private fun hasReachedMaxActivePointers(): Boolean = modalCoordinator.hasReachedMaxActivePointers()

    fun cancelCompetingGestures(
        except: ModalGesture,
        keepPointerId: Int = -1,
    ) = modalCoordinator.cancelCompetingGestures(except, keepPointerId)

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
                view.detachAllPackExtensions()
            }
            resetCandidateEditor -> {
                view.quickTypeFade.reset()
                view.candidates.resetForEditor()
                view.activePackExtension?.onCancelTouch(detaching = false)
            }
            else -> {
                view.quickTypeFade.clearArm()
                view.candidates.cancelTouch()
                view.activePackExtension?.onCancelTouch(detaching = false)
            }
        }
        view.languageMenu.cancel()
        if (detaching) {
            view.fullPageHost.onDetached()
        } else {
            view.fullPageHost.cancelAllTouches(detaching = false)
        }
        view.gesture.clear()
        view.planeSwitch.cancel(revert = revertPlane)
        view.shift.cancelSlide()
        view.shift.cancelHold()
        view.deleteRepeat.cancel(notifyEnded = false)
        view.trackpad.cancel(notifyDeactivated = !resetTrackpadFade)
        if (resetTrackpadFade) view.resetTrackpadFade()
        view.popupController.dismiss()
        view.overlayHost.dismiss()
    }

    fun syncPackOverlay() {
        view.activeRenderFacet?.syncOverlay()
    }

    fun isPointerOnKeyForAccent(pointerId: Int, key: KeyRect): Boolean {
        if (view.gesture.isPressedBy(pointerId, key)) return true
        if (pointerId == view.planeSwitch.activePointerId) {
            return view.geometry.keyRects.getOrNull(view.planeSwitch.targetKeyIndex)?.key?.id == key.key.id
        }
        return false
    }

    fun isKeyPressed(item: KeyRect): Boolean {
        if (view.activeRenderFacet?.isKeyHighlighted(item.key.id) == true) {
            return true
        }
        if (item === view.geometry.keyRects.getOrNull(view.planeSwitch.targetKeyIndex) &&
            !item.key.type.isModifierCap &&
            !item.key.type.isPlaneSwitchSlideExcluded
        ) {
            return true
        }
        return view.gesture.isPressed(item)
    }

    fun commitAccentText(text: String, baseKey: String = "") {
        val shouldReturn = shouldCharReturnToLetters(baseKey)
        view.shift.consumeOneShotBeforeCommit()
        view.listener?.onPackEvent(PackKeyEvent.AccentSelected(text))
        if (shouldReturn) returnToLetters()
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
        if (view.fullPageHost.dispatchTouchEvent(event, view.metrics, view::performClick)) {
            return true
        }
        val auxFacet = view.activeAuxiliaryFacet
        val gridFacet = view.activeGridGestureFacet
        val layoutFacet = view.activeLayoutFacet
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN,
            MotionEvent.ACTION_POINTER_DOWN,
            -> {
                if (event.actionMasked == MotionEvent.ACTION_DOWN &&
                    (hasExclusiveModalGesture() || modalCoordinator.hasAnyActivePointer() || view.planeSwitch.isActive)
                ) {
                    val wasTrackpad = view.trackpad.isActive
                    val wasDeleteRepeating = view.isDeleteRepeating
                    resetInteractiveState(
                        resetCandidateEditor = false,
                        revertPlane = true,
                        resetTrackpadFade = true,
                    )
                    if (wasTrackpad) view.onTrackpadEnded()
                    if (wasDeleteRepeating) view.listener?.onPackEvent(PackKeyEvent.DeleteRepeatEnded)
                }
                if (hasExclusiveModalGesture()) {
                    return true
                }
                if (event.actionMasked == MotionEvent.ACTION_POINTER_DOWN &&
                    hasReachedMaxActivePointers()
                ) {
                    return true
                }
                if (auxFacet != null && auxFacet.onAuxiliaryPointerDown(event)) {
                    return true
                }
                if (view.candidates.onTouchEvent(event)) return true
                if (view.planeSwitch.isSliding) return true
                if (layoutFacet?.isGridPageActive == true && gridFacet != null) {
                    val idx = event.actionIndex
                    val item = view.findKey(event.getX(idx), event.getY(idx))
                    if (item != null && gridFacet.onGridPointerDown(event, idx, item, view::labelOf)) {
                        return true
                    }
                }
                view.gesture.onPointerDown(event, event.actionIndex)
            }

            MotionEvent.ACTION_MOVE -> {
                auxFacet?.onAuxiliaryPointerMove(event)
                if (view.candidates.chinesePanelExpanded) {
                    view.candidates.onTouchEvent(event)
                } else {
                    if (gridFacet != null) {
                        for (i in 0 until event.pointerCount) {
                            gridFacet.onGridPointerMove(
                                pointerId = event.getPointerId(i),
                                x = event.getX(i),
                                y = event.getY(i),
                            )
                        }
                    }
                    view.candidates.onTouchEvent(event)
                    if (gridFacet?.isCrossPopupActive != true) {
                        view.gesture.onMove(event)
                    }
                }
            }

            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_POINTER_UP,
            -> {
                if (event.actionMasked == MotionEvent.ACTION_UP) view.performClick()
                if (auxFacet != null && auxFacet.onAuxiliaryPointerUp(event)) {
                    return true
                }
                if (view.candidates.onTouchEvent(event)) return true
                val upPointerId = event.getPointerId(event.actionIndex)
                val wasSlideCrossPopup = gridFacet?.isCrossPopupActiveFor(upPointerId) == true &&
                    upPointerId == view.planeSwitch.activePointerId
                if (gridFacet != null && gridFacet.onGridPointerUp(upPointerId)) {
                    if (wasSlideCrossPopup) {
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
                if (wasDeleteRepeating) view.listener?.onPackEvent(PackKeyEvent.DeleteRepeatEnded)
            }
        }
        return true
    }

    fun performKey(
        item: KeyRect,
        pendingChar: String? = null,
        tapHint: PinyinTapHint? = null,
    ) {
        val key = item.key
        when (key.type) {
            KeyType.CHAR -> {
                val text = pendingChar ?: view.labelOf(key)
                val shouldReturn = shouldCharReturnToLetters(text)
                view.shift.consumeOneShotBeforeCommit()
                view.listener?.onPackEvent(PackKeyEvent.CharTap(text, tapHint))
                if (shouldReturn) returnToLetters()
            }
            KeyType.T9_LETTER,
            KeyType.T9_PUNCT_CYCLE,
            KeyType.T9_PINYIN_SELECT,
            KeyType.T9_DELIMITER,
            -> {
                view.activePackExtension?.onSpecialKeyTap(key)
            }
            KeyType.T9_MORE -> Unit // handled on press by PlaneSwitchController
            KeyType.SHIFT -> Unit // handled by ShiftController
            KeyType.DELETE -> Unit // handled on press by DeleteRepeatController
            KeyType.SPACE -> {
                view.clearSpaceHint()
                val shouldReturn = shouldSpaceReturnToLetters()
                view.listener?.onPackEvent(PackKeyEvent.Space)
                if (shouldReturn) returnToLetters()
            }
            KeyType.RETURN -> view.listener?.onPackEvent(PackKeyEvent.Return)
            KeyType.SWITCH_NUMBERS,
            KeyType.SWITCH_SYMBOLS,
            KeyType.SWITCH_ALPHA,
            -> switchTargetFor(key.type)?.let { switchPage(it) }
            KeyType.LANGUAGE -> view.listener?.onGlobalEvent(GlobalImeEvent.SwitchNextKeyboard)
            KeyType.EMOJI -> view.listener?.onGlobalEvent(
                GlobalImeEvent.OpenFullPage(FullPageId.EMOJI),
            )
            KeyType.HIDE_KEYBOARD -> view.listener?.onGlobalEvent(GlobalImeEvent.HideKeyboard)
            KeyType.KAOMOJI -> {
                if (view.activePack.isSymbolOrNumberPage(view.pageId)) {
                    returnToLetters()
                }
                view.listener?.onPackEvent(PackKeyEvent.KaomojiOpen)
            }
        }
        view.invalidate()
    }

    fun switchPage(
        target: KeyPageId,
        exitKaomoji: Boolean = true,
        preserveGridPointers: Boolean = false,
    ) {
        if (exitKaomoji) view.exitKaomoji()
        val changed = view.pageId != target
        if (changed) view.clearSpaceHint()
        if (changed && view.strip.packPunctuationStripActive) {
            view.activePackExtension?.onConfirmTransientInput()
        }
        val wasGrid = view.geometry.isGridActive
        view.setPageIdInternal(target)
        val leavingGrid = wasGrid && !view.geometry.isGridActive
        view.activePackExtension?.onPageChanged(
            pageId = target,
            leavingGrid = leavingGrid,
            preserveGridPointers = preserveGridPointers,
        )
        view.gesture.clearLingeringPresses()
        if (changed) view.gesture.lockSlideOnPlaneSwitch()
        view.popupController.dismissPendingCallout()
        view.strip.applyReturnState()
        if (leavingGrid) {
            view.candidates.collapsePanel()
        }
        view.geometry.rebuildKeys()
        if (changed && !view.isFullPageActive) {
            view.listener?.onPackEvent(PackKeyEvent.PageChanged(view.pageId))
        }
    }

    fun switchTargetFor(type: KeyType): KeyPageId? {
        val request = when (type) {
            KeyType.SWITCH_NUMBERS -> PageSwitchRequest.ToNumbers
            KeyType.SWITCH_SYMBOLS -> PageSwitchRequest.ToSymbols
            KeyType.SWITCH_ALPHA -> PageSwitchRequest.ToLetters
            KeyType.T9_MORE -> PageSwitchRequest.ToggleMore
            else -> return null
        }
        return view.activePack.resolvePageSwitch(view.pageId, request, view.chineseInputAllowed)
    }

    private fun shouldCharReturnToLetters(baseKey: String): Boolean =
        view.activePack.shouldCharJumpBack(view.pageId, baseKey, view.chineseInputAllowed)

    private fun shouldSpaceReturnToLetters(): Boolean =
        view.activePack.shouldSpaceJumpBack(
            pageId = view.pageId,
            composing = view.isChineseInputState(),
            chineseInputAllowed = view.chineseInputAllowed,
        )

    private fun returnToLetters() {
        view.planeSwitch.cancel(revert = false)
        switchPage(
            target = view.activePack.returnPageId(view.chineseInputAllowed),
            exitKaomoji = false,
        )
    }

    private inner class ShiftHost : ShiftController.Host {
        override fun onStateChanged(state: ShiftState) {
            view.invalidate()
            view.listener?.onPackEvent(PackKeyEvent.ShiftChanged(state))
        }

        override fun invalidate() {
            syncPackOverlay()
            view.invalidate()
        }

        override fun onSyllableBreak() {
            view.listener?.onPackEvent(PackKeyEvent.SyllableBreak)
        }
    }

    private inner class PlaneSwitchHost : PlaneSwitchController.Host<KeyPageId> {
        override val moveSlopPx: Float
            get() = view.moveSlopPx

        override val currentPage: KeyPageId
            get() = view.pageId

        override fun keyIndexAt(x: Float, y: Float): Int {
            val key = view.findKey(x, y) ?: return -1
            return view.geometry.keyRects.indexOfFirst { it === key }
        }

        override fun keyTypeAt(index: Int): KeyType =
            view.geometry.keyRects.getOrNull(index)?.key?.type ?: KeyType.SHIFT

        override fun dismissPopup() {
            view.popupController.dismiss()
        }

        override fun setPage(page: KeyPageId) {
            switchPage(
                target = page,
                // Returning from a CHORD while the typing finger is still held on a
                // grid key lets that finger finish committing cleanly on lift.
                preserveGridPointers = !view.planeSwitch.isActive,
            )
        }

        override fun previewCharKey(pointerId: Int, keyIndex: Int, x: Float, y: Float) {
            val item = view.geometry.keyRects.getOrNull(keyIndex) ?: return
            val layoutFacet = view.activeLayoutFacet
            val gridFacet = view.activeGridGestureFacet
            if (layoutFacet?.isGridPageActive == true && gridFacet != null) {
                val key = item.key
                if (gridFacet.isFlickableKey(key)) {
                    val tapCommit = key.chars.firstOrNull().orEmpty()
                    gridFacet.scheduleSlideCrossPopup(pointerId, item, tapCommit, x, y)
                } else {
                    gridFacet.cancelSlideCrossPopup(pointerId)
                }
                return
            }
            if (item.key.type == KeyType.KAOMOJI) {
                view.popupController.clearPreview(pointerId)
                return
            }
            view.previewCharKey(pointerId, item, x)
        }

        override fun clearPreview(pointerId: Int) {
            view.activeGridGestureFacet?.cancelSlideCrossPopup(pointerId)
            view.popupController.clearPreview(pointerId)
        }

        override fun updatePendingAccentX(pointerId: Int, x: Float) {
            view.popupController.updatePendingAccentX(pointerId, x)
        }

        override fun performKey(keyIndex: Int) {
            val item = view.geometry.keyRects.getOrNull(keyIndex) ?: return
            if (view.activePackExtension?.onSlidePerformKey(item) == true) return
            this@KeyboardTouchHost.performKey(item)
        }

        override fun invalidate() {
            syncPackOverlay()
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
                if (view.strip.packPunctuationStripActive) {
                    view.activePackExtension?.onConfirmTransientInput()
                }
                cancelCompetingGestures(
                    except = ModalGesture.TRACKPAD,
                    keepPointerId = view.trackpad.activePointerId,
                )
            }
            view.animateTrackpadFade(if (active) 1f else 0f)
            if (active) {
                view.listener?.onGlobalEvent(GlobalImeEvent.TrackpadStarted)
            } else {
                view.listener?.onGlobalEvent(GlobalImeEvent.TrackpadStopped)
            }
        }

        override fun moveCursor(direction: Int): Boolean =
            view.listener?.onPackEvent(PackKeyEvent.MoveCursor(direction)) == true

        override fun drag(x: Float, y: Float): Boolean {
            if (!view.geometry.settings.trackpadDragMode.isActive) return false
            if (!view.trackpadCursorEnabled) return false
            view.listener?.onGlobalEvent(GlobalImeEvent.TrackpadDrag(x, y))
            return true
        }
        override fun feedback() {
            view.feedback(FeedbackEvent.LONG_PRESS_OPEN)
        }

        override fun invalidate() {
            syncPackOverlay()
            view.invalidate()
        }
    }

    private inner class ModalHost : ModalGestureCoordinator.Host {
        override val isLanguageMenuActive: Boolean get() = view.languageMenu.isActive
        override val isAccentActive: Boolean get() = view.popupController.accentActive
        override val isTrackpadActive: Boolean get() = view.trackpad.isActive
        override val isGridCrossPopupActive: Boolean
            get() = view.activeGridGestureFacet?.isCrossPopupActive == true
        override val isDeleteRepeating: Boolean get() = view.deleteRepeat.isRepeating
        override val shiftSlidePointerId: Int get() = view.shift.slidePointerId
        override val shiftHoldPointerId: Int get() = view.shift.holdPointerId

        override fun forEachActivePointer(track: (Int) -> Boolean): Boolean {
            if (track(view.planeSwitch.activePointerId)) return true
            if (track(view.shift.holdPointerId)) return true
            if (track(view.shift.slidePointerId)) return true
            if (track(view.deleteRepeat.activePointerId)) return true
            if (track(view.trackpad.activePointerId)) return true
            if (track(view.languageMenu.activePointerId)) return true
            if (view.activePackExtension?.forEachActivePointer(track) == true) return true
            if (view.candidates.forEachActivePointer(track)) return true
            if (view.gesture.forEachActivePointer(track)) return true
            return false
        }

        override fun cancelAuxiliaryPanels() {
            view.activeAuxiliaryFacet?.cancelAuxiliaryPanels()
        }

        override fun cancelCandidateTouch() = view.candidates.cancelTouch()
        override fun cancelLanguageMenu() = view.languageMenu.cancel()
        override fun dismissPopup() = view.popupController.dismiss()
        override fun cancelDeleteRepeat() = view.cancelDeleteGestures()
        override fun cancelTrackpad() = view.trackpad.cancel()
        override fun clearLingeringKeyPresses() = view.gesture.clearLingeringPresses()

        override fun clearGridGesturesAndOverlay() {
            view.activeGridGestureFacet?.clearGridGesturesAndOverlay()
        }

        override fun clearOtherGridPointers(keepPointerId: Int) {
            view.activeGridGestureFacet?.clearOtherGridPointers(keepPointerId)
        }

        override fun cancelPlaneSwitch(revert: Boolean) = view.planeSwitch.cancel(revert = revert)
        override fun cancelShiftHold() = view.shift.cancelHold()
        override fun cancelShiftSlide() = view.shift.cancelSlide()
        override fun clearOtherKeyPointers(keepPointerId: Int, secondKeepPointerId: Int) =
            view.gesture.clearOtherPointers(keepPointerId, secondKeepPointerId)
    }

    private inner class KeyGestureHostAdapter : KeyGestureHost<KeyPageId> {
        override val shift: ShiftController get() = view.shift
        override val planeSwitch: PlaneSwitchController<KeyPageId> get() = view.planeSwitch
        override val deleteRepeat: DeleteRepeatController get() = view.deleteRepeat
        override val trackpad: SpaceTrackpadController get() = view.trackpad
        override val moveSlopPx: Float get() = view.moveSlopPx
        override val keyPressMinHighlightMs: Long get() = view.tuning.animation.keyPressMinHighlightMs
        override val isGridLockedMode: Boolean get() = view.geometry.isGridActive
        override val isLanguageMenuActive: Boolean get() = view.languageMenu.isActive
        override val languageMenuActivePointerId: Int get() = view.languageMenu.activePointerId
        override val isAccentActive: Boolean get() = view.popupController.accentActive
        override val isGridCrossPopupActive: Boolean
            get() = view.activeGridGestureFacet?.isCrossPopupActive == true

        override fun postDelayed(runnable: Runnable, delayMs: Long) {
            view.handler.postDelayed(runnable, delayMs)
        }

        override fun removeCallbacks(runnable: Runnable) {
            view.handler.removeCallbacks(runnable)
        }

        override fun hasExclusiveModalGesture(): Boolean = this@KeyboardTouchHost.hasExclusiveModalGesture()

        override fun cancelCompetingGestures(except: ModalGesture, keepPointerId: Int) =
            this@KeyboardTouchHost.cancelCompetingGestures(except, keepPointerId)

        override fun clearQuickTypeFadeArm() = view.quickTypeFade.clearArm()
        override fun onSpacePressed() {
            view.clearSpaceHint()
        }
        override fun findKey(x: Float, y: Float): KeyRect? = view.findKey(x, y)
        override fun findLetterTapHint(x: Float, y: Float, primary: KeyRect): PinyinTapHint? =
            view.findLetterTapHint(x, y, primary)
        override fun labelOf(key: KeySpec): String = view.labelOf(key)
        override fun switchTargetFor(type: KeyType): KeyPageId? =
            this@KeyboardTouchHost.switchTargetFor(type)
        override fun feedback(event: FeedbackEvent) = view.feedback(event)
        override fun invalidate() = view.invalidate()

        override fun startLanguageMenu(pointerId: Int, key: KeyRect, x: Float, y: Float) =
            view.languageMenu.start(pointerId, key, x, y)
        override fun moveLanguageMenu(pointerId: Int, x: Float, y: Float): Boolean =
            view.languageMenu.move(pointerId, x, y)
        override fun upLanguageMenu(pointerId: Int): Boolean =
            view.languageMenu.up(pointerId)
        override fun cancelLanguageMenu() = view.languageMenu.cancel()

        override fun isAccentActiveFor(pointerId: Int): Boolean =
            view.popupController.isAccentActiveFor(pointerId)
        override fun isAccentCancelled(x: Float, y: Float): Boolean =
            view.popupController.isAccentCancelled(x, y)
        override fun onAccentHorizontalMove(x: Float, slopPx: Float) =
            view.popupController.onAccentHorizontalMove(x = x, slopPx = slopPx)
        override fun updatePendingAccentX(pointerId: Int, x: Float) =
            view.popupController.updatePendingAccentX(pointerId, x)
        override fun dismissPopup() = view.popupController.dismiss()
        override fun previewCharKey(pointerId: Int, key: KeyRect, pressX: Float) =
            view.previewCharKey(pointerId, key, pressX)
        override fun ownsCallout(pointerId: Int): Boolean = view.popupController.ownsCallout(pointerId)
        override fun hasPreviewFor(pointerId: Int): Boolean = view.popupController.hasPreviewFor(pointerId)
        override fun clearPreview(pointerId: Int) = view.popupController.clearPreview(pointerId)
        override fun releaseCallout(pointerId: Int) = view.popupController.releaseCallout(pointerId)
        override fun dismissCallout() = view.popupController.dismissCallout()
        override fun commitAccentIfActive(pointerId: Int): Boolean =
            this@KeyboardTouchHost.commitAccentIfActive(pointerId)

        override fun isGridCrossPopupActiveFor(pointerId: Int): Boolean =
            view.activeGridGestureFacet?.isCrossPopupActiveFor(pointerId) == true

        override fun performKey(item: KeyRect, pendingChar: String?, tapHint: PinyinTapHint?) =
            this@KeyboardTouchHost.performKey(item, pendingChar, tapHint)

        override fun onTrackpadEnded() = view.onTrackpadEnded()
        override fun onTrackpadPending() {
            view.listener?.onGlobalEvent(GlobalImeEvent.TrackpadPending)
        }
        override fun armSyllableBreakHint(keyRect: RectF) =
            view.armSyllableBreakHint(keyRect)
        override fun disarmSyllableBreakHint() = view.disarmSyllableBreakHint()
        override fun beginDeleteHold(pointerId: Int, anchor: RectF, downY: Float) =
            view.beginDeleteHold(pointerId, anchor, downY)
        override fun moveDeleteHold(y: Float): Boolean = view.moveDeleteHold(y)
        override fun applyDeleteHoldAction(action: DeleteHoldController.Action) =
            view.applyDeleteHoldAction(action)
        override fun cancelDeleteGestures() = view.cancelDeleteGestures()
        override val deleteHold: DeleteHoldController get() = view.deleteHold
    }
    private inner class CandidateHostAdapter : CandidateHost {
        override val hostView: View get() = view
        override val handler: Handler get() = view.handler
        override val tuning: KeyboardTuning get() = view.tuning
        override val candidateLayouts: CandidateLayoutStore get() = view.candidateLayouts
        override val metrics: KeyboardMetrics get() = view.metrics
        override val viewWidthPx: Int get() = view.width
        override val moveSlopPx: Float get() = view.moveSlopPx
        override val suggestionBarVisible: Boolean get() = view.suggestionBarVisible
        override val stripMode: StripMode get() = view.stripMode
        override val suggestions: List<String> get() = view.suggestions
        override val candidateStripTopPx: Float get() = view.candidateStripTopPx
        override val candidateStripHeightPx: Float get() = view.candidateStripHeightPx
        override val candidatePanelRowHeightPx: Float get() = view.candidatePanelRowHeightPx
        override val candidatePanelBottomPx: Float get() = view.candidatePanelBottomPx
        override val planeSwitchMode: PlaneSwitchController.Mode? get() = view.planeSwitch.mode

        override fun hasExclusiveModalGesture(): Boolean = this@KeyboardTouchHost.hasExclusiveModalGesture()

        override fun isPlaneSwitchChordEligible(pointerId: Int): Boolean =
            view.planeSwitch.isActive && pointerId != view.planeSwitch.activePointerId

        override fun onPlaneSwitchChordInteraction() = view.planeSwitch.onChordInteraction()

        override fun cancelCompetingGesturesForCandidatePanel() =
            this@KeyboardTouchHost.cancelCompetingGestures(ModalGesture.CANDIDATE_PANEL)

        override fun clearQuickTypeFadeArm() = view.quickTypeFade.clearArm()
        override fun onCandidatePanelExpandedChanged(expanded: Boolean) =
            view.onCandidatePanelExpandedChanged(expanded)

        override fun requestMoreCandidates() = view.strip.requestCandidateExpansion()

        override fun dispatchStripItemSelected(mode: StripMode, index: Int, text: String) =
            view.dispatchStripItemSelected(mode, index, text)

        override val hasClipboardPeek: Boolean get() = view.hasClipboardPeek
        override fun onClipboardPeekSelected() {
            view.feedback(FeedbackEvent.CANDIDATE_COMMIT)
            view.listener?.onGlobalEvent(GlobalImeEvent.ClipboardPeekSelected)
        }
        override fun invalidate() = view.invalidate()
    }

    private inner class LanguageMenuHostAdapter : LanguageMenuController.Host {
        override val overlayHost: SharedOverlayHost get() = view.overlayHost
        override val handler: Handler get() = view.handler
        override val metrics: KeyboardMetrics get() = view.metrics
        override val theme: KeyboardTheme get() = view.theme
        override val moveSlopPx: Float get() = view.moveSlopPx
        override val chromeLanguageTag: String get() = view.chromeLanguageTag
        override val usesFullscreenBottomStrip: Boolean
            get() = view.geometry.showsFullscreen26BottomStrip()
        override fun resolveCurrentKey(keyId: String): KeyRect? =
            view.geometry.keyRects.firstOrNull { it.key.id == keyId }

        override fun feedback(event: FeedbackEvent) = view.feedback(event)
        override fun onClipboardMenuSelected() {
            view.listener?.onGlobalEvent(GlobalImeEvent.OpenFullPage(FullPageId.CLIPBOARD))
        }
        override fun onEmojiMenuSelected() {
            view.listener?.onGlobalEvent(GlobalImeEvent.OpenFullPage(FullPageId.EMOJI))
        }
        override fun onHideKeyboardMenuSelected() {
            view.listener?.onGlobalEvent(GlobalImeEvent.HideKeyboard)
        }
    }
}
