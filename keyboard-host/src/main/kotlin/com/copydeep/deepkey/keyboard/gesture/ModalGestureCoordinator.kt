package com.copydeep.deepkey.keyboard.gesture

/**
 * Exclusive and competing modal gesture states arbitrated across the keyboard
 * host so multi-touch never leaves Shift, plane-switch, delete-repeat, or
 * popups stranded.
 */
enum class ModalGesture {
    LANGUAGE_MENU,
    ACCENT,
    TRACKPAD,
    PLANE_SWITCH,
    CANDIDATE_PANEL,
    GRID_CROSS_POPUP,
    DELETE_REPEAT,
}

/**
 * Unified multi-pointer cap deduplicator and 7-state modal gesture mutual
 * exclusion coordinator shared by the keyboard host.
 */
internal class ModalGestureCoordinator(
    private val host: Host,
) {
    interface Host {
        val isLanguageMenuActive: Boolean
        val isAccentActive: Boolean
        val isTrackpadActive: Boolean
        val isGridCrossPopupActive: Boolean
        val isDeleteRepeating: Boolean
        val shiftSlidePointerId: Int
        val shiftHoldPointerId: Int

        /**
         * Invokes [track] for every active pointer ID across all controllers
         * (may emit duplicates across controllers; [ModalGestureCoordinator]
         * deduplicates them). Stops early as soon as [track] returns `true`.
         */
        fun forEachActivePointer(track: (Int) -> Boolean): Boolean

        fun cancelAuxiliaryPanels()
        fun cancelCandidateTouch()
        fun cancelLanguageMenu()
        fun dismissPopup()
        fun cancelDeleteRepeat()
        fun cancelTrackpad()
        fun clearLingeringKeyPresses()
        fun clearGridGesturesAndOverlay()
        fun clearOtherGridPointers(keepPointerId: Int)
        fun cancelPlaneSwitch(revert: Boolean)
        fun cancelShiftHold()
        fun cancelShiftSlide()
        fun clearOtherKeyPointers(keepPointerId: Int, secondKeepPointerId: Int = -1)
    }

    /** True while any exclusive modal gesture currently owns touch input. */
    fun hasExclusiveModalGesture(): Boolean =
        host.isLanguageMenuActive ||
            host.isAccentActive ||
            host.isTrackpadActive ||
            host.isGridCrossPopupActive ||
            host.isDeleteRepeating

    /**
     * True when any touch/gesture controller still tracks at least one active
     * pointer ID (`>= 0`). On a fresh `ACTION_DOWN` this indicates a previous
     * gesture lost its `ACTION_UP`/`ACTION_CANCEL` (e.g. OS edge-back swipe
     * while `planeSwitch.isSliding` or while a hold timer was still arming).
     */
    fun hasAnyActivePointer(): Boolean = host.forEachActivePointer { it >= 0 }

    /**
     * Returns true once at least [limit] distinct active pointers are owned by
     * keyboard controllers. Used only to reject incoming `ACTION_POINTER_DOWN`
     * touches so 3rd+ accidental fingers never disturb 1- or 2-finger input.
     */
    fun hasReachedMaxActivePointers(limit: Int = GesturePolicy.MAX_ACTIVE_POINTERS): Boolean {
        if (limit <= 0) return true
        if (limit <= 2) {
            var first = -1
            var count = 0
            return host.forEachActivePointer { pointerId ->
                if (pointerId < 0) return@forEachActivePointer false
                if (count == 0) {
                    first = pointerId
                    count = 1
                    count >= limit
                } else if (pointerId == first) {
                    false
                } else {
                    count++
                    count >= limit
                }
            }
        }
        val seen = IntArray(limit)
        var count = 0
        return host.forEachActivePointer { pointerId ->
            if (pointerId < 0) return@forEachActivePointer false
            for (i in 0 until count) {
                if (seen[i] == pointerId) return@forEachActivePointer false
            }
            seen[count++] = pointerId
            count >= limit
        }
    }

    /**
     * Cancels every competing touch/gesture controller when [except] takes
     * ownership of the keyboard, preserving [keepPointerId] (and Shift chord
     * hold when opening an accent menu).
     */
    fun cancelCompetingGestures(
        except: ModalGesture,
        keepPointerId: Int = -1,
    ) {
        host.cancelAuxiliaryPanels()
        if (except != ModalGesture.CANDIDATE_PANEL) host.cancelCandidateTouch()
        if (except != ModalGesture.LANGUAGE_MENU) host.cancelLanguageMenu()
        if (except != ModalGesture.ACCENT && except != ModalGesture.GRID_CROSS_POPUP) {
            host.dismissPopup()
        }
        if (except != ModalGesture.DELETE_REPEAT) {
            host.cancelDeleteRepeat()
        }
        if (except != ModalGesture.TRACKPAD) {
            host.cancelTrackpad()
        } else {
            host.clearLingeringKeyPresses()
        }
        if (except != ModalGesture.GRID_CROSS_POPUP) {
            host.clearGridGesturesAndOverlay()
        } else {
            host.clearOtherGridPointers(keepPointerId)
        }
        if (except != ModalGesture.PLANE_SWITCH &&
            except != ModalGesture.ACCENT &&
            except != ModalGesture.GRID_CROSS_POPUP
        ) {
            host.cancelPlaneSwitch(revert = true)
        }
        if (except != ModalGesture.ACCENT) {
            host.cancelShiftHold()
            host.cancelShiftSlide()
            host.clearOtherKeyPointers(keepPointerId)
        } else {
            if (host.shiftSlidePointerId != keepPointerId) {
                host.cancelShiftSlide()
            }
            host.clearOtherKeyPointers(
                keepPointerId = keepPointerId,
                secondKeepPointerId = host.shiftHoldPointerId,
            )
        }
    }
}
