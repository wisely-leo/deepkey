package com.copydeep.deepkey.keyboard.gesture

import android.os.SystemClock
import android.util.SparseArray
import android.util.SparseBooleanArray
import android.util.SparseLongArray
import android.view.MotionEvent
import com.copydeep.deepkey.core.model.KeyType
import com.copydeep.deepkey.keyboard.KeyRect
import com.copydeep.deepkey.keyboard.core.FeedbackPolicy

/**
 * Multi-pointer key gesture coordinator.
 *
 * Tracks which pointer holds which key and the character each pointer will
 * commit, routing events to Shift, temporary plane-switch, delete-repeat,
 * space-trackpad, language-menu, and popup callbacks via [KeyGestureHost].
 */
internal class KeyGestureCoordinator<P : Any>(
    private val host: KeyGestureHost<P>,
    private val clock: () -> Long = SystemClock::uptimeMillis,
) {

    private val pressed = SparseArray<KeyRect>()
    private val pressedDownAt = SparseLongArray()
    private val pendingText = SparseArray<String>()
    /** Pointers that originated on a slide-capable key (CHAR, KAOMOJI, or SPACE). */
    private val slideCapablePointers = SparseBooleanArray()
    private val lingeringPressed = HashMap<String, Runnable>()

    /** Handles the key part of ACTION_DOWN / ACTION_POINTER_DOWN. */
    fun onPointerDown(event: MotionEvent, index: Int) {
        if (host.hasExclusiveModalGesture() || host.shift.isSliding) return
        host.clearQuickTypeFadeArm()
        val pointerId = event.getPointerId(index)
        val x = event.getX(index)
        val y = event.getY(index)
        val key = host.findKey(x, y) ?: return

        if (host.planeSwitch.isActive &&
            pointerId != host.planeSwitch.activePointerId &&
            GesturePolicy.isPlaneSwitchChordBlocked(key.key.type)
        ) {
            // While a temporary plane switch is held (PENDING/CHORD), secondary
            // page/sub-page switch keys are ignored so the primary hold stays intact.
            return
        }
        val switchTarget = host.switchTargetFor(key.key.type)
        if (switchTarget != null) {
            host.shift.onNonShiftKeyAction()
            host.cancelCompetingGestures(
                except = ModalGesture.PLANE_SWITCH,
                keepPointerId = pointerId,
            )
            host.feedback(FeedbackPolicy.eventForKey(key.key))
            host.planeSwitch.begin(
                pointerId = pointerId,
                targetPage = switchTarget,
                x = x,
                y = y,
                originLeftPx = key.rect.left,
                originTopPx = key.rect.top,
                originRightPx = key.rect.right,
                originBottomPx = key.rect.bottom,
            )
            return
        }
        // Disabled page-switch keys (when a pack returns null from resolvePageSwitch)
        // must stay completely inert with no press highlight or feedback.
        if (key.key.type == KeyType.SWITCH_ALPHA ||
            key.key.type == KeyType.SWITCH_NUMBERS ||
            key.key.type == KeyType.SWITCH_SYMBOLS
        ) {
            return
        }
        // A second finger on Shift, Delete, Space, or Globe while one already owns it is ignored.
        if (key.key.type == KeyType.SHIFT && (host.shift.isHeld || host.shift.isSliding)) return
        if (key.key.type == KeyType.DELETE && (host.deleteRepeat.isActive || isKeyTypePressed(KeyType.DELETE))) return
        if (key.key.type == KeyType.SPACE && (host.trackpad.activePointerId >= 0 || isKeyTypePressed(KeyType.SPACE))) return
        if (key.key.type == KeyType.LANGUAGE && host.languageMenuActivePointerId >= 0) return

        if (host.planeSwitch.isActive && pointerId != host.planeSwitch.activePointerId) {
            host.planeSwitch.onChordInteraction()
        }
        if (key.key.type != KeyType.SHIFT) {
            host.shift.onNonShiftKeyAction()
            if (host.shift.isHeld) {
                host.shift.onChordKeyDown()
            }
        }
        pressed.put(pointerId, key)
        pressedDownAt.put(pointerId, clock())
        if (!host.isGridLockedMode && GesturePolicy.isPlainSlideTarget(key.key.type)) {
            slideCapablePointers.put(pointerId, true)
        } else {
            slideCapablePointers.delete(pointerId)
        }
        cancelLingeringPress(key.key.id)
        host.feedback(FeedbackPolicy.eventForKey(key.key))
        if (key.key.type == KeyType.LANGUAGE) {
            host.startLanguageMenu(pointerId, key, x, y)
        }
        if (key.key.type == KeyType.SHIFT) {
            host.shift.onShiftDown(pointerId, x, y)
            host.armSyllableBreakHint(key.rect)
        }
        if (!host.isGridLockedMode) {
            if (key.key.type == KeyType.CHAR) {
                pressCharKey(pointerId, key, x, notifyChord = true)
            }
        } else if (key.key.type == KeyType.CHAR) {
            pendingText.put(pointerId, host.labelOf(key.key))
        }
        when (key.key.type) {
            KeyType.DELETE -> {
                host.beginDeleteHold(pointerId, key.rect, y)
                host.deleteRepeat.start(pointerId)
            }
            KeyType.SPACE -> {
                // Give the listener a chance to fetch the editor's cursor
                // anchor while the long-press timer is still running.
                host.onTrackpadPending()
                host.onSpacePressed()
                host.trackpad.start(pointerId, x, y)
            }
            else -> Unit
        }
        host.invalidate()
    }

    /** Handles every key pointer during ACTION_MOVE. */
    fun onMove(event: MotionEvent) {
        for (i in 0 until event.pointerCount) {
            val pointerId = event.getPointerId(i)
            val x = event.getX(i)
            val y = event.getY(i)
            // A held delete owns its pointer: sliding up or down picks the
            // bubble action instead of dragging to another key.
            if (pointerId == host.deleteHold.activePointerId && host.moveDeleteHold(y)) {
                continue
            }
            // An open accent menu owns the gesture: move its highlight or
            // cancel the press, and ignore other pointers so a finger held
            // before the menu opened cannot slide into keys and dismiss it.
            if (host.isAccentActiveFor(pointerId)) {
                val cancelled = handleAccentMove(pointerId, x, y)
                if (cancelled) {
                    if (pointerId == host.planeSwitch.activePointerId) {
                        // A cancelled plane-switch press leaves no output and
                        // returns to the plane the user started from.
                        host.planeSwitch.cancel(revert = true)
                    } else if (pointerId == host.shift.slidePointerId) {
                        cancelShiftSlide(pointerId)
                    }
                }
                continue
            }
            if (host.isAccentActive) continue
            val menuWasActive = host.isLanguageMenuActive
            if (host.moveLanguageMenu(pointerId, x, y)) {
                if (menuWasActive && !host.isLanguageMenuActive) {
                    // Dragging far enough right cancelled the open globe menu;
                    // drop the press so lifting or sliding further has no action.
                    removePointer(pointerId)
                    host.invalidate()
                }
                continue
            }
            if (host.isLanguageMenuActive) continue
            // Once active, the spacebar trackpad owns the keyboard regardless
            // of where the finger travels (including outside the key area), and
            // other pointers must not interfere.
            if (host.trackpad.isActive) {
                if (pointerId == host.trackpad.activePointerId) {
                    host.trackpad.move(x, y)
                }
                continue
            }
            if (host.deleteRepeat.isRepeating && pointerId != host.deleteRepeat.activePointerId) {
                continue
            }
            if (pointerId == host.planeSwitch.activePointerId) {
                host.planeSwitch.update(pointerId, x, y)
                continue
            }
            if (pointerId == host.shift.slidePointerId) {
                handleShiftSlideMove(pointerId, x, y)
                continue
            }

            val key = pressed.get(pointerId)
            val target = host.findKey(x, y)
            if (key == null) {
                if (slideCapablePointers.get(pointerId)) {
                    handlePlainSlideTarget(pointerId, target, x, y)
                }
                continue
            }

            if (key.key.type == KeyType.SPACE &&
                pointerId == host.trackpad.activePointerId
            ) {
                // Before long-press activates, allow small movement inside
                // Space (matched by key.id to survive rebuild()). Sliding off
                // Space cancels the pending trackpad and falls through to a
                // regular slide; returning to Space will not re-arm trackpad.
                if (target != null && target.key.id == key.key.id) {
                    pressed.put(pointerId, target)
                    host.trackpad.move(x, y)
                    continue
                }
            }

            if (target != null && target.key.id == key.key.id) {
                // Keep the latest KeyRect instance in case rebuild() ran mid-press.
                pressed.put(pointerId, target)
                host.updatePendingAccentX(pointerId, x)
                continue
            }
            switchPressedKey(pointerId, key, target, x, y)
        }
    }

    /** Handles the key part of ACTION_UP / ACTION_POINTER_UP. */
    fun onPointerUp(event: MotionEvent, index: Int) {
        val pointerId = event.getPointerId(index)

        if (host.upLanguageMenu(pointerId)) {
            removePointer(pointerId)
            host.invalidate()
            return
        }
        if (host.isLanguageMenuActive) {
            // Another finger lifted while the globe menu owns the gesture.
            cleanupSecondaryPointer(pointerId, releaseShiftHold = false)
            return
        }
        if (host.isAccentActive && !host.isAccentActiveFor(pointerId)) {
            // Another finger lifted while an accent menu owns the gesture.
            // If it was the chord plane-switch finger, drop the hold without
            // reverting the plane so the open accent menu stays undisturbed.
            if (pointerId == host.planeSwitch.activePointerId) {
                removePointer(pointerId)
                host.planeSwitch.cancel(revert = false)
                host.invalidate()
            } else {
                // Release a held Shift chord cleanly, without disturbing the accent menu.
                cleanupSecondaryPointer(pointerId, releaseShiftHold = true)
            }
            return
        }
        if (host.isGridCrossPopupActive && !host.isGridCrossPopupActiveFor(pointerId)) {
            // Another finger lifted while a grid cross popup owns the keyboard.
            // If it was the chord plane-switch finger, drop the hold without
            // switching pages so the open cross popup stays undisturbed.
            if (pointerId == host.planeSwitch.activePointerId) {
                host.planeSwitch.cancel(revert = false)
            } else {
                cleanupSecondaryPointer(pointerId, releaseShiftHold = false)
            }
            return
        }
        if (host.trackpad.isActive && pointerId != host.trackpad.activePointerId) {
            // Another finger lifted while the spacebar trackpad owns the gesture.
            cleanupSecondaryPointer(pointerId, releaseShiftHold = false)
            return
        }
        if (host.deleteRepeat.isRepeating && pointerId != host.deleteRepeat.activePointerId) {
            // Another finger lifted while delete-repeat owns the gesture.
            cleanupSecondaryPointer(pointerId, releaseShiftHold = false)
            return
        }

        if (pointerId == host.planeSwitch.activePointerId) {
            if (host.commitAccentIfActive(pointerId)) {
                // The accent replaced the slide target; finish the temporary
                // plane switch without also committing the key underneath.
                host.planeSwitch.cancel(revert = true)
            } else {
                host.planeSwitch.commit(pointerId)
            }
            return
        }
        if (pointerId == host.shift.slidePointerId) {
            if (host.isAccentActiveFor(pointerId)) {
                removePointer(pointerId)
                // Clear temporary slide state before committing so synchronous
                // setAutoCaps() updates (e.g. CAP_CHARACTERS) are not suppressed.
                host.shift.clearSlide()
                host.commitAccentIfActive(pointerId)
                host.invalidate()
                return
            }
            val slideKey = pressed.get(pointerId)
            val slidePending = pendingText.get(pointerId)
            if (slideKey != null) {
                removePointer(pointerId)
                if (host.ownsCallout(pointerId)) {
                    host.releaseCallout(pointerId)
                }
                if (slideKey.key.type == KeyType.SPACE) {
                    // Space performs its own action; end the temporary Shift
                    // state first so auto-caps can re-evaluate.
                    host.shift.restoreAfterSlide()
                    host.performKey(slideKey, null)
                } else {
                    host.shift.clearSlide()
                    host.performKey(slideKey, slidePending)
                }
            } else {
                // Released on a blacklisted key: no output; restore the Shift
                // state from before the hold.
                cancelShiftSlide(pointerId)
            }
            host.invalidate()
            return
        }

        val key = pressed.get(pointerId)
        val downAt = pressedDownAt.get(pointerId, 0L)
        val pending = pendingText.get(pointerId)
        removePointer(pointerId)

        if (host.commitAccentIfActive(pointerId)) {
            return
        }

        if (pointerId == host.shift.holdPointerId) {
            host.disarmSyllableBreakHint()
            host.shift.onShiftUp()
            if (host.ownsCallout(pointerId)) {
                host.dismissCallout()
            }
            host.invalidate()
            return
        }

        if (pointerId == host.deleteHold.activePointerId ||
            pointerId == host.deleteRepeat.activePointerId
        ) {
            // The character was deleted on press; releasing only stops the
            // repeat, it never deletes again. A held bubble may turn the
            // release into "clear text" or "restore deleted".
            val holdAction = host.deleteHold.finish()
            host.deleteRepeat.cancel()
            if (key != null) retainPressHighlightIfNeeded(key, downAt)
            if (host.ownsCallout(pointerId)) {
                host.dismissCallout()
            }
            host.applyDeleteHoldAction(holdAction)
        } else if (pointerId == host.trackpad.activePointerId) {
            val wasTrackpad = host.trackpad.isActive
            host.trackpad.cancel()
            if (host.ownsCallout(pointerId)) {
                host.dismissCallout()
            }
            if (wasTrackpad) {
                host.onTrackpadEnded()
            } else if (key != null) {
                host.performKey(key, pending)
            }
        } else if (key != null && !host.trackpad.isActive) {
            // Only the finger that opened a callout may release it; other
            // fingers lifting must not clear an unrelated popup.
            if (host.ownsCallout(pointerId)) {
                host.releaseCallout(pointerId)
            }
            if (key.key.type == KeyType.RETURN) {
                retainPressHighlightIfNeeded(key, downAt)
            }
            val tapHint = if (key.key.type == KeyType.CHAR) {
                host.findLetterTapHint(event.getX(index), event.getY(index), key)
            } else {
                null
            }
            host.performKey(key, pending, tapHint)
        }
        host.invalidate()
    }

    /** Stops any held chord pointers from sliding onto keys of the newly switched plane. */
    fun lockSlideOnPlaneSwitch() {
        slideCapablePointers.clear()
    }

    private fun isKeyTypePressed(type: KeyType, excludePointerId: Int = -1): Boolean {
        for (i in 0 until pressed.size()) {
            if (pressed.keyAt(i) != excludePointerId && pressed.valueAt(i).key.type == type) {
                return true
            }
        }
        return false
    }

    fun clear() {
        host.cancelDeleteGestures()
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
            host.removeCallbacks(runnable)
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
        val kept1DownAtIndex = if (keepPointerId >= 0) pressedDownAt.indexOfKey(keepPointerId) else -1
        val kept1DownAt = if (kept1DownAtIndex >= 0) pressedDownAt.valueAt(kept1DownAtIndex) else 0L
        val kept1Text = if (keepPointerId >= 0) pendingText.get(keepPointerId) else null
        val kept1Slide = keepPointerId >= 0 && slideCapablePointers.get(keepPointerId)

        val keepSecond = secondKeepPointerId >= 0 && secondKeepPointerId != keepPointerId
        val kept2Key = if (keepSecond) pressed.get(secondKeepPointerId) else null
        val kept2DownAtIndex = if (keepSecond) pressedDownAt.indexOfKey(secondKeepPointerId) else -1
        val kept2DownAt = if (kept2DownAtIndex >= 0) pressedDownAt.valueAt(kept2DownAtIndex) else 0L
        val kept2Text = if (keepSecond) pendingText.get(secondKeepPointerId) else null
        val kept2Slide = keepSecond && slideCapablePointers.get(secondKeepPointerId)

        pressed.clear()
        pressedDownAt.clear()
        pendingText.clear()
        slideCapablePointers.clear()
        if (kept1Key != null) pressed.put(keepPointerId, kept1Key)
        if (kept1DownAtIndex >= 0) pressedDownAt.put(keepPointerId, kept1DownAt)
        if (kept1Text != null) pendingText.put(keepPointerId, kept1Text)
        if (kept1Slide) slideCapablePointers.put(keepPointerId, true)
        if (kept2Key != null) pressed.put(secondKeepPointerId, kept2Key)
        if (kept2DownAtIndex >= 0) pressedDownAt.put(secondKeepPointerId, kept2DownAt)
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
    fun forEachActivePointer(action: (Int) -> Boolean): Boolean {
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
        pressedDownAt.delete(pointerId)
        pendingText.remove(pointerId)
    }

    private fun removePointer(pointerId: Int) {
        clearPointerSelection(pointerId)
        slideCapablePointers.delete(pointerId)
    }

    private fun cancelLingeringPress(keyId: String) {
        lingeringPressed.remove(keyId)?.let(host::removeCallbacks)
    }

    private fun retainPressHighlightIfNeeded(key: KeyRect, downAtMs: Long) {
        val minMs = host.keyPressMinHighlightMs
        if (minMs <= 0L || downAtMs <= 0L) return
        val elapsed = (clock() - downAtMs).coerceAtLeast(0L)
        val remaining = minMs - elapsed
        if (remaining <= 0L) return
        val keyId = key.key.id
        cancelLingeringPress(keyId)
        val clear = Runnable {
            lingeringPressed.remove(keyId)
            host.invalidate()
        }
        lingeringPressed[keyId] = clear
        host.postDelayed(clear, remaining)
    }

    private fun switchPressedKey(
        pointerId: Int,
        from: KeyRect,
        to: KeyRect?,
        x: Float,
        y: Float,
    ) {
        if (from.key.type == KeyType.SHIFT) {
            host.disarmSyllableBreakHint()
            if (!host.shift.canBeginSlide(pointerId, x, y, host.moveSlopPx)) {
                return
            }
            if (host.shift.beginSlide(pointerId)) {
                removePointer(pointerId)
                handleShiftSlideMove(pointerId, x, y, to)
            }
            return
        }
        if (host.isGridLockedMode || GesturePolicy.isIsolatedActionKey(from.key.type)) {
            if (pointerId == host.deleteRepeat.activePointerId) host.cancelDeleteGestures()
            if (pointerId == host.languageMenuActivePointerId) host.cancelLanguageMenu()
            if (pointerId == host.trackpad.activePointerId) host.trackpad.cancel()
            removePointer(pointerId)
            host.invalidate()
            return
        }
        if (!slideCapablePointers.get(pointerId)) {
            if (pointerId == host.trackpad.activePointerId) host.trackpad.cancel()
            return
        }
        handlePlainSlideTarget(pointerId, to, x, y)
    }

    private fun handlePlainSlideTarget(
        pointerId: Int,
        target: KeyRect?,
        x: Float,
        y: Float,
    ) {
        if (pointerId == host.trackpad.activePointerId) {
            host.trackpad.cancel()
        }
        val type = target?.key?.type
        val spaceOwnedByOther = type == KeyType.SPACE && (
            (host.trackpad.activePointerId >= 0 && host.trackpad.activePointerId != pointerId) ||
                isKeyTypePressed(KeyType.SPACE, excludePointerId = pointerId)
            )
        if (target == null || type == null || !GesturePolicy.isPlainSlideTarget(type) || spaceOwnedByOther) {
            val hadSelection = pressed.get(pointerId) != null ||
                pendingText.get(pointerId) != null ||
                host.hasPreviewFor(pointerId)
            clearPointerSelection(pointerId)
            host.clearPreview(pointerId)
            if (hadSelection) host.invalidate()
            return
        }

        pendingText.remove(pointerId)
        if (type != KeyType.CHAR) {
            host.clearPreview(pointerId)
        }
        pressed.put(pointerId, target)
        pressedDownAt.put(pointerId, clock())
        cancelLingeringPress(target.key.id)
        when (type) {
            KeyType.CHAR -> pressCharKey(pointerId, target, x, notifyChord = true)
            KeyType.KAOMOJI,
            KeyType.SPACE,
            -> Unit
            else -> Unit
        }
        host.invalidate()
    }

    private fun pressCharKey(
        pointerId: Int,
        key: KeyRect,
        x: Float,
        notifyChord: Boolean,
    ) {
        pendingText.put(pointerId, host.labelOf(key.key))
        if (notifyChord) host.shift.onChordKeyDown()
        host.previewCharKey(pointerId, key, x)
    }

    private fun cancelShiftSlide(pointerId: Int) {
        removePointer(pointerId)
        if (host.ownsCallout(pointerId)) {
            host.dismissCallout()
        }
        host.shift.restoreAfterSlide()
        host.invalidate()
    }

    private fun handleAccentMove(pointerId: Int, x: Float, y: Float): Boolean {
        if (host.isAccentCancelled(x, y)) {
            removePointer(pointerId)
            host.dismissPopup()
            host.invalidate()
            return true
        }
        host.onAccentHorizontalMove(
            x = x,
            slopPx = host.moveSlopPx,
        )
        return false
    }

    private fun cleanupSecondaryPointer(pointerId: Int, releaseShiftHold: Boolean) {
        removePointer(pointerId)
        if (pointerId == host.shift.holdPointerId) {
            host.disarmSyllableBreakHint()
            if (releaseShiftHold) host.shift.onShiftUp() else host.shift.cancelHold()
        } else if (pointerId == host.shift.slidePointerId) {
            host.shift.restoreAfterSlide()
        }
        if (pointerId == host.planeSwitch.activePointerId) host.planeSwitch.cancel(revert = true)
        if (pointerId == host.deleteRepeat.activePointerId) host.cancelDeleteGestures()
        if (pointerId == host.trackpad.activePointerId) host.trackpad.cancel()
        host.invalidate()
    }

    private fun handleShiftSlideMove(
        pointerId: Int,
        x: Float,
        y: Float,
        target: KeyRect? = host.findKey(x, y),
    ) {
        val current = pressed.get(pointerId)
        val type = target?.key?.type
        val spaceOwnedByOther = type == KeyType.SPACE && (
            (host.trackpad.activePointerId >= 0 && host.trackpad.activePointerId != pointerId) ||
                isKeyTypePressed(KeyType.SPACE, excludePointerId = pointerId)
            )
        if (target != null && type != null && GesturePolicy.isShiftSlideTarget(type) && !spaceOwnedByOther) {
            if (current?.key?.id != target.key.id) {
                pressed.put(pointerId, target)
                if (type == KeyType.CHAR) {
                    pressCharKey(pointerId, target, x, notifyChord = false)
                } else {
                    pendingText.remove(pointerId)
                    host.clearPreview(pointerId)
                }
                host.invalidate()
            } else {
                pressed.put(pointerId, target)
                host.updatePendingAccentX(pointerId, x)
            }
            return
        }
        if (current != null ||
            pendingText.get(pointerId) != null ||
            host.hasPreviewFor(pointerId)
        ) {
            removePointer(pointerId)
            host.clearPreview(pointerId)
            host.invalidate()
        }
    }
}
