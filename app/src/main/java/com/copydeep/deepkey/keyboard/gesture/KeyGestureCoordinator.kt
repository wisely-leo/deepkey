package com.copydeep.deepkey.keyboard.gesture

import android.os.SystemClock
import android.util.SparseArray
import android.util.SparseBooleanArray
import android.view.MotionEvent
import com.copydeep.deepkey.keyboard.KeyRect
import com.copydeep.deepkey.keyboard.KeyType
import com.copydeep.deepkey.keyboard.KeyboardView
import com.copydeep.deepkey.keyboard.candidate.CandidateTouchController
import com.copydeep.deepkey.keyboard.core.FeedbackPolicy

/**
 * Multi-pointer key gesture coordinator.
 *
 * Tracks which pointer holds which key and the character each pointer will
 * commit, routing events to the view's Shift, temporary plane-switch,
 * delete-repeat, space-trackpad, language-menu and popup controllers.
 * Candidate-strip and expanded-panel touch handling lives in
 * [CandidateTouchController].
 */
class KeyGestureCoordinator(
    private val view: KeyboardView,
    private val clock: () -> Long = SystemClock::uptimeMillis,
) {

    private val pressed = SparseArray<KeyRect>()
    private val pressedDownAt = SparseArray<Long>()
    private val pendingText = SparseArray<String>()
    /** Pointers that originated on a slide-capable key (CHAR, KAOMOJI, or SPACE). */
    private val slideCapablePointers = SparseBooleanArray()
    private val lingeringPressed = HashMap<String, Runnable>()

    /** Handles the key part of ACTION_DOWN / ACTION_POINTER_DOWN. */
    fun onPointerDown(event: MotionEvent, index: Int) {
        if (view.hasExclusiveModalGesture()) return
        view.quickTypeFade.clearArm()
        val pointerId = event.getPointerId(index)
        val x = event.getX(index)
        val y = event.getY(index)
        val key = view.findKey(x, y) ?: return

        if (view.planeSwitch.isActive &&
            pointerId != view.planeSwitch.activePointerId &&
            GesturePolicy.isPlaneSwitchChordBlocked(key.key.type)
        ) {
            // While a temporary plane switch is held (PENDING/CHORD), secondary
            // page/sub-page switch keys are ignored so the primary hold stays intact.
            return
        }
        val switchTarget = view.switchTargetFor(key.key.type)
        if (switchTarget != null) {
            view.cancelCompetingGestures(
                except = KeyboardView.ModalGesture.PLANE_SWITCH,
                keepPointerId = pointerId,
            )
            view.feedback(FeedbackPolicy.eventForKey(key.key.type))
            view.planeSwitch.begin(pointerId, switchTarget, x, y)
            return
        }
        // A second finger on Shift, Delete, Space, or Globe while one already owns it is ignored.
        if (key.key.type == KeyType.SHIFT && view.shift.isHeld) return
        if (key.key.type == KeyType.DELETE && view.deleteRepeat.isActive) return
        if (key.key.type == KeyType.SPACE && view.trackpad.activePointerId >= 0) return
        if (key.key.type == KeyType.LANGUAGE && view.languageMenu.activePointerId >= 0) return

        if (view.planeSwitch.isActive && pointerId != view.planeSwitch.activePointerId) {
            view.planeSwitch.onChordInteraction()
        }
        pressed.put(pointerId, key)
        pressedDownAt.put(pointerId, clock())
        if (!view.isT9Grid && GesturePolicy.isPlainSlideTarget(key.key.type)) {
            slideCapablePointers.put(pointerId, true)
        } else {
            slideCapablePointers.delete(pointerId)
        }
        cancelLingeringPress(key.key.id)
        view.feedback(FeedbackPolicy.eventForKey(key.key.type))
        if (key.key.type == KeyType.LANGUAGE) {
            view.languageMenu.start(pointerId, key, x, y)
        }
        if (key.key.type == KeyType.SHIFT) {
            view.shift.onShiftDown(pointerId)
            view.armSyllableBreakHint(key.rect)
        }
        if (!view.isT9Grid) {
            if (key.key.type == KeyType.CHAR) {
                pressCharKey(pointerId, key, x, y, notifyChord = true)
            }
        } else if (key.key.type == KeyType.CHAR) {
            pendingText.put(pointerId, view.labelOf(key.key))
        }
        when (key.key.type) {
            KeyType.DELETE -> {
                view.beginDeleteHold(pointerId, key.rect, y)
                view.deleteRepeat.start(pointerId)
            }
            KeyType.SPACE -> {
                // Give the listener a chance to fetch the editor's cursor
                // anchor while the long-press timer is still running.
                view.listener?.onTrackpadPending()
                view.trackpad.start(pointerId, x, y)
            }
            else -> Unit
        }
        view.invalidate()
    }

    /** Handles every key pointer during ACTION_MOVE. */
    fun onMove(event: MotionEvent) {
        for (i in 0 until event.pointerCount) {
            val pointerId = event.getPointerId(i)
            val x = event.getX(i)
            val y = event.getY(i)
            // A held delete owns its pointer: sliding up or down picks the
            // bubble action instead of dragging to another key.
            if (pointerId == view.deleteHold.activePointerId && view.moveDeleteHold(y)) {
                continue
            }
            // An open accent menu owns the gesture: move its highlight or
            // cancel the press, and ignore other pointers so a finger held
            // before the menu opened cannot slide into keys and dismiss it.
            if (view.popupController.isAccentActiveFor(pointerId)) {
                val cancelled = handleAccentMove(pointerId, x, y)
                if (cancelled) {
                    if (pointerId == view.planeSwitch.activePointerId) {
                        // A cancelled plane-switch press leaves no output and
                        // returns to the plane the user started from.
                        view.planeSwitch.cancel(revert = true)
                    } else if (pointerId == view.shift.slidePointerId) {
                        cancelShiftSlide(pointerId)
                    }
                }
                continue
            }
            if (view.popupController.accentActive) continue
            val menuWasActive = view.languageMenu.isActive
            if (view.languageMenu.move(pointerId, x, y)) {
                if (menuWasActive && !view.languageMenu.isActive) {
                    // Dragging far enough right cancelled the open globe menu;
                    // drop the press so lifting or sliding further has no action.
                    removePointer(pointerId)
                    view.invalidate()
                }
                continue
            }
            if (view.languageMenu.isActive) continue
            // Once active, the spacebar trackpad owns the keyboard regardless
            // of where the finger travels (including outside the key area), and
            // other pointers must not interfere.
            if (view.trackpad.isActive) {
                if (pointerId == view.trackpad.activePointerId) {
                    view.trackpad.move(x, y)
                }
                continue
            }
            if (view.deleteRepeat.isRepeating && pointerId != view.deleteRepeat.activePointerId) {
                continue
            }
            if (pointerId == view.planeSwitch.activePointerId) {
                view.planeSwitch.update(pointerId, x, y)
                continue
            }
            if (pointerId == view.shift.slidePointerId) {
                handleShiftSlideMove(pointerId, x, y)
                continue
            }

            val key = pressed.get(pointerId)
            val target = view.findKey(x, y)
            if (key == null) {
                if (slideCapablePointers.get(pointerId)) {
                    handlePlainSlideTarget(pointerId, target, x, y)
                }
                continue
            }

            if (key.key.type == KeyType.SPACE &&
                pointerId == view.trackpad.activePointerId
            ) {
                // Before long-press activates, allow small movement inside
                // Space (matched by key.id to survive rebuild()). Sliding off
                // Space cancels the pending trackpad and falls through to a
                // regular slide; returning to Space will not re-arm trackpad.
                if (target != null && target.key.id == key.key.id) {
                    pressed.put(pointerId, target)
                    view.trackpad.move(x, y)
                    continue
                }
            }

            if (target != null && target.key.id == key.key.id) {
                // Keep the latest KeyRect instance in case rebuild() ran mid-press.
                pressed.put(pointerId, target)
                continue
            }
            switchPressedKey(pointerId, key, target, x, y)
        }
    }

    /** Handles the key part of ACTION_UP / ACTION_POINTER_UP. */
    fun onPointerUp(event: MotionEvent, index: Int) {
        val pointerId = event.getPointerId(index)

        if (view.languageMenu.up(pointerId)) {
            removePointer(pointerId)
            view.invalidate()
            return
        }
        if (view.languageMenu.isActive) {
            // Another finger lifted while the globe menu owns the gesture.
            cleanupSecondaryPointer(pointerId, releaseShiftHold = false)
            return
        }
        if (view.popupController.accentActive &&
            !view.popupController.isAccentActiveFor(pointerId)
        ) {
            // Another finger lifted while an accent menu owns the gesture.
            // If it was the chord plane-switch finger, drop the hold without
            // reverting the plane so the open accent menu stays undisturbed.
            if (pointerId == view.planeSwitch.activePointerId) {
                removePointer(pointerId)
                view.planeSwitch.cancel(revert = false)
                view.invalidate()
            } else {
                // Release a held Shift chord cleanly, without disturbing the accent menu.
                cleanupSecondaryPointer(pointerId, releaseShiftHold = true)
            }
            return
        }
        if (view.t9Gesture.isCrossPopupActive &&
            !view.t9Gesture.isCrossPopupActiveFor(pointerId)
        ) {
            // Another finger lifted while a T9 cross popup owns the keyboard.
            // If it was the chord plane-switch finger, drop the hold without
            // switching pages so the open cross popup stays undisturbed.
            if (pointerId == view.planeSwitch.activePointerId) {
                view.planeSwitch.cancel(revert = false)
            } else {
                cleanupSecondaryPointer(pointerId, releaseShiftHold = false)
            }
            return
        }
        if (view.trackpad.isActive && pointerId != view.trackpad.activePointerId) {
            // Another finger lifted while the spacebar trackpad owns the gesture.
            cleanupSecondaryPointer(pointerId, releaseShiftHold = false)
            return
        }
        if (view.deleteRepeat.isRepeating && pointerId != view.deleteRepeat.activePointerId) {
            // Another finger lifted while delete-repeat owns the gesture.
            cleanupSecondaryPointer(pointerId, releaseShiftHold = false)
            return
        }

        if (pointerId == view.planeSwitch.activePointerId) {
            if (view.commitAccentIfActive(pointerId)) {
                // The accent replaced the slide target; finish the temporary
                // plane switch without also committing the key underneath.
                view.planeSwitch.cancel(revert = true)
            } else {
                view.planeSwitch.commit(pointerId)
            }
            return
        }
        if (pointerId == view.shift.slidePointerId) {
            if (view.popupController.isAccentActiveFor(pointerId)) {
                removePointer(pointerId)
                // Clear temporary slide state before committing so synchronous
                // setAutoCaps() updates (e.g. CAP_CHARACTERS) are not suppressed.
                view.shift.clearSlide()
                view.commitAccentIfActive(pointerId)
                view.invalidate()
                return
            }
            val slideKey = pressed.get(pointerId)
            val slidePending = pendingText.get(pointerId)
            if (slideKey != null) {
                removePointer(pointerId)
                if (view.popupController.ownsCallout(pointerId)) {
                    view.popupController.releaseCallout(pointerId)
                }
                if (slideKey.key.type == KeyType.SPACE) {
                    // Space performs its own action; end the temporary Shift
                    // state first so auto-caps can re-evaluate.
                    view.shift.restoreAfterSlide()
                    view.performKey(slideKey, null)
                } else {
                    view.shift.clearSlide()
                    view.performKey(slideKey, slidePending)
                }
            } else {
                // Released on a blacklisted key: no output; restore the Shift
                // state from before the hold.
                cancelShiftSlide(pointerId)
            }
            view.invalidate()
            return
        }

        val key = pressed.get(pointerId)
        val downAt = pressedDownAt.get(pointerId) ?: 0L
        val pending = pendingText.get(pointerId)
        removePointer(pointerId)

        if (view.commitAccentIfActive(pointerId)) {
            return
        }

        if (pointerId == view.shift.holdPointerId) {
            view.disarmSyllableBreakHint()
            view.shift.onShiftUp()
            if (view.popupController.ownsCallout(pointerId)) {
                view.popupController.dismissCallout()
            }
            view.invalidate()
            return
        }

        if (pointerId == view.deleteHold.activePointerId ||
            pointerId == view.deleteRepeat.activePointerId
        ) {
            // The character was deleted on press; releasing only stops the
            // repeat, it never deletes again. A held bubble may turn the
            // release into "clear text" or "restore deleted".
            val holdAction = view.deleteHold.finish()
            view.deleteRepeat.cancel()
            if (key != null) retainPressHighlightIfNeeded(key, downAt)
            if (view.popupController.ownsCallout(pointerId)) {
                view.popupController.dismissCallout()
            }
            view.applyDeleteHoldAction(holdAction)
        } else if (pointerId == view.trackpad.activePointerId) {
            val wasTrackpad = view.trackpad.isActive
            view.trackpad.cancel()
            if (view.popupController.ownsCallout(pointerId)) {
                view.popupController.dismissCallout()
            }
            if (wasTrackpad) {
                view.onTrackpadEnded()
            } else if (key != null) {
                view.performKey(key, pending)
            }
        } else if (key != null && !view.trackpad.isActive) {
            // Only the finger that opened a callout may release it; other
            // fingers lifting must not clear an unrelated popup.
            if (view.popupController.ownsCallout(pointerId)) {
                view.popupController.releaseCallout(pointerId)
            }
            if (key.key.type == KeyType.RETURN) {
                retainPressHighlightIfNeeded(key, downAt)
            }
            view.performKey(key, pending)
        }
        view.invalidate()
    }

    fun clear() {
        view.cancelDeleteGestures()
        clearLingeringPresses()
        pressed.clear()
        pressedDownAt.clear()
        pendingText.clear()
        slideCapablePointers.clear()
    }

    /** Clears any short post-release pressed-color timers (e.g. on plane switch). */
    fun clearLingeringPresses() {
        if (lingeringPressed.isEmpty()) return
        for (runnable in lingeringPressed.values) {
            view.handler.removeCallbacks(runnable)
        }
        lingeringPressed.clear()
    }

    /** Drops every tracked pointer except [keepPointerId] and [secondKeepPointerId] (-1 drops all). */
    fun clearOtherPointers(keepPointerId: Int, secondKeepPointerId: Int = -1) {
        clearLingeringPresses()
        if (keepPointerId < 0 && secondKeepPointerId < 0) {
            pressed.clear()
            pressedDownAt.clear()
            pendingText.clear()
            slideCapablePointers.clear()
            return
        }
        val kept1Key = if (keepPointerId >= 0) pressed.get(keepPointerId) else null
        val kept1DownAt = if (keepPointerId >= 0) pressedDownAt.get(keepPointerId) else null
        val kept1Text = if (keepPointerId >= 0) pendingText.get(keepPointerId) else null
        val kept1Slide = keepPointerId >= 0 && slideCapablePointers.get(keepPointerId)

        val keepSecond = secondKeepPointerId >= 0 && secondKeepPointerId != keepPointerId
        val kept2Key = if (keepSecond) pressed.get(secondKeepPointerId) else null
        val kept2DownAt = if (keepSecond) pressedDownAt.get(secondKeepPointerId) else null
        val kept2Text = if (keepSecond) pendingText.get(secondKeepPointerId) else null
        val kept2Slide = keepSecond && slideCapablePointers.get(secondKeepPointerId)

        pressed.clear()
        pressedDownAt.clear()
        pendingText.clear()
        slideCapablePointers.clear()
        if (kept1Key != null) pressed.put(keepPointerId, kept1Key)
        if (kept1DownAt != null) pressedDownAt.put(keepPointerId, kept1DownAt)
        if (kept1Text != null) pendingText.put(keepPointerId, kept1Text)
        if (kept1Slide) slideCapablePointers.put(keepPointerId, true)
        if (kept2Key != null) pressed.put(secondKeepPointerId, kept2Key)
        if (kept2DownAt != null) pressedDownAt.put(secondKeepPointerId, kept2DownAt)
        if (kept2Text != null) pendingText.put(secondKeepPointerId, kept2Text)
        if (kept2Slide) slideCapablePointers.put(secondKeepPointerId, true)
    }

    fun isPressed(item: KeyRect): Boolean {
        val id = item.key.id
        if (id in lingeringPressed) return true
        for (i in 0 until pressed.size()) {
            if (pressed.valueAt(i).key.id == id) return true
        }
        return false
    }

    fun isPressedBy(pointerId: Int, item: KeyRect): Boolean =
        pressed.get(pointerId)?.key?.id == item.key.id

    /** Invokes [action] for each active pointer ID tracked by this coordinator; returns true if [action] short-circuited. */
    internal fun forEachActivePointer(action: (Int) -> Boolean): Boolean {
        for (i in 0 until pressed.size()) {
            if (action(pressed.keyAt(i))) return true
        }
        for (i in 0 until slideCapablePointers.size()) {
            if (slideCapablePointers.valueAt(i) && action(slideCapablePointers.keyAt(i))) return true
        }
        return false
    }

    private fun clearPointerSelection(pointerId: Int) {
        pressed.remove(pointerId)
        pressedDownAt.remove(pointerId)
        pendingText.remove(pointerId)
    }

    private fun removePointer(pointerId: Int) {
        clearPointerSelection(pointerId)
        slideCapablePointers.delete(pointerId)
    }

    private fun cancelLingeringPress(keyId: String) {
        lingeringPressed.remove(keyId)?.let(view.handler::removeCallbacks)
    }

    private fun retainPressHighlightIfNeeded(key: KeyRect, downAtMs: Long) {
        val minMs = view.tuning.animation.keyPressMinHighlightMs
        if (minMs <= 0L || downAtMs <= 0L) return
        val elapsed = (clock() - downAtMs).coerceAtLeast(0L)
        val remaining = minMs - elapsed
        if (remaining <= 0L) return
        val keyId = key.key.id
        cancelLingeringPress(keyId)
        val clear = Runnable {
            lingeringPressed.remove(keyId)
            view.invalidate()
        }
        lingeringPressed[keyId] = clear
        view.handler.postDelayed(clear, remaining)
    }

    /**
     * Routes a pointer leaving [from] onto [to] according to [GesturePolicy]:
     * - Leaving Shift enters temporary Shift slide.
     * - Leaving an isolated action key (Delete, Return, Globe) permanently
     *   cancels that touch so it neither fires nor spills into neighbouring keys.
     * - Leaving a slide-capable key (CHAR, KAOMOJI, SPACE) updates the plain
     *   slide target, allowing only CHAR/KAOMOJI/SPACE and never starting the
     *   spacebar trackpad or activating modifier/action keys.
     */
    private fun switchPressedKey(
        pointerId: Int,
        from: KeyRect,
        to: KeyRect?,
        x: Float,
        y: Float,
    ) {
        if (from.key.type == KeyType.SHIFT) {
            // Leaving Shift starts a temporary uppercase slide. Keep the Shift
            // state until release and let the Shift-slide handler process the
            // entered key identically to subsequent moves.
            view.disarmSyllableBreakHint()
            view.shift.beginSlide(pointerId)
            removePointer(pointerId)
            handleShiftSlideMove(pointerId, x, y, to)
            return
        }
        if (view.isT9Grid || GesturePolicy.isIsolatedActionKey(from.key.type)) {
            if (pointerId == view.deleteRepeat.activePointerId) view.cancelDeleteGestures()
            if (pointerId == view.languageMenu.activePointerId) view.languageMenu.cancel()
            if (pointerId == view.trackpad.activePointerId) view.trackpad.cancel()
            removePointer(pointerId)
            view.invalidate()
            return
        }
        handlePlainSlideTarget(pointerId, to, x, y)
    }

    /**
     * Updates a plain slide (originating on CHAR, KAOMOJI, or SPACE). Ignored
     * modifier/action keys and off-key areas clear the current selection while
     * keeping the pointer alive so sliding back to a valid key still works.
     */
    private fun handlePlainSlideTarget(
        pointerId: Int,
        target: KeyRect?,
        x: Float,
        y: Float,
    ) {
        if (pointerId == view.trackpad.activePointerId) {
            view.trackpad.cancel()
        }
        val type = target?.key?.type
        val spaceOwnedByOther = type == KeyType.SPACE &&
            view.trackpad.activePointerId >= 0 &&
            view.trackpad.activePointerId != pointerId
        if (target == null || type == null || !GesturePolicy.isPlainSlideTarget(type) || spaceOwnedByOther) {
            val hadSelection = pressed.get(pointerId) != null ||
                pendingText.get(pointerId) != null ||
                view.popupController.hasPreviewFor(pointerId)
            clearPointerSelection(pointerId)
            view.popupController.clearPreview(pointerId)
            if (hadSelection) view.invalidate()
            return
        }

        pendingText.remove(pointerId)
        if (type != KeyType.CHAR) {
            view.popupController.clearPreview(pointerId)
        }
        pressed.put(pointerId, target)
        pressedDownAt.put(pointerId, clock())
        cancelLingeringPress(target.key.id)
        when (type) {
            KeyType.CHAR -> pressCharKey(pointerId, target, x, y, notifyChord = true)
            KeyType.KAOMOJI,
            KeyType.SPACE,
            -> Unit // Kaomoji and Space show cap press feedback without a callout bubble.
            else -> Unit
        }
        view.invalidate()
    }

    private fun pressCharKey(
        pointerId: Int,
        key: KeyRect,
        x: Float,
        y: Float,
        notifyChord: Boolean,
    ) {
        pendingText.put(pointerId, view.labelOf(key.key))
        if (notifyChord) view.shift.onChordKeyDown()
        view.previewCharKey(pointerId, key, x, y)
    }

    private fun cancelShiftSlide(pointerId: Int) {
        removePointer(pointerId)
        if (view.popupController.ownsCallout(pointerId)) {
            view.popupController.dismissCallout()
        }
        view.shift.restoreAfterSlide()
        view.invalidate()
    }

    /**
     * Handles a pointer that currently owns an accent menu. Returns true when
     * dragging far enough below the key cancelled the press.
     */
    private fun handleAccentMove(pointerId: Int, x: Float, y: Float): Boolean {
        if (view.popupController.isAccentCancelled(x, y)) {
            removePointer(pointerId)
            view.popupController.dismiss()
            view.invalidate()
            return true
        }
        view.popupController.onAccentHorizontalMove(
            x = x,
            slopPx = view.moveSlopPx,
        )
        return false
    }

    private fun cleanupSecondaryPointer(pointerId: Int, releaseShiftHold: Boolean) {
        removePointer(pointerId)
        if (pointerId == view.shift.holdPointerId) {
            view.disarmSyllableBreakHint()
            if (releaseShiftHold) view.shift.onShiftUp() else view.shift.cancelHold()
        } else if (pointerId == view.shift.slidePointerId) {
            view.shift.restoreAfterSlide()
        }
        if (pointerId == view.planeSwitch.activePointerId) view.planeSwitch.cancel(revert = true)
        if (pointerId == view.deleteRepeat.activePointerId) view.cancelDeleteGestures()
        if (pointerId == view.trackpad.activePointerId) view.trackpad.cancel()
        view.invalidate()
    }

    private fun handleShiftSlideMove(
        pointerId: Int,
        x: Float,
        y: Float,
        target: KeyRect? = view.findKey(x, y),
    ) {
        val current = pressed.get(pointerId)
        val type = target?.key?.type
        if (target != null && type != null && GesturePolicy.isShiftSlideTarget(type)) {
            if (current?.key?.id != target.key.id) {
                pressed.put(pointerId, target)
                if (type == KeyType.CHAR) {
                    pressCharKey(pointerId, target, x, y, notifyChord = false)
                } else {
                    pendingText.remove(pointerId)
                    view.popupController.clearPreview(pointerId)
                }
                view.invalidate()
            } else {
                // Keep the latest KeyRect instance in case rebuild() ran mid-slide.
                pressed.put(pointerId, target)
            }
            return
        }
        // Other blacklisted/non-character keys are not activated while moving;
        // the gesture stays alive so returning to a letter or space still works.
        if (current != null ||
            pendingText.get(pointerId) != null ||
            view.popupController.hasPreviewFor(pointerId)
        ) {
            removePointer(pointerId)
            view.popupController.clearPreview(pointerId)
            view.invalidate()
        }
    }
}
