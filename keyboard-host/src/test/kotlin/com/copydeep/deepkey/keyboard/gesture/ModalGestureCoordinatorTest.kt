package com.copydeep.deepkey.keyboard.gesture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ModalGestureCoordinatorTest {

    private class FakeModalHost : ModalGestureCoordinator.Host {
        override var isLanguageMenuActive = false
        override var isAccentActive = false
        override var isTrackpadActive = false
        override var isGridCrossPopupActive = false
        override var isDeleteRepeating = false
        override var shiftSlidePointerId = -1
        override var shiftHoldPointerId = -1

        var activePointers: List<Int> = emptyList()
        val cancelled = mutableListOf<String>()

        override fun forEachActivePointer(track: (Int) -> Boolean): Boolean {
            for (pid in activePointers) {
                if (track(pid)) return true
            }
            return false
        }

        override fun cancelAuxiliaryPanels() { cancelled += "aux" }
        override fun cancelCandidateTouch() { cancelled += "candidate" }
        override fun cancelLanguageMenu() { cancelled += "languageMenu" }
        override fun dismissPopup() { cancelled += "popup" }
        override fun cancelDeleteRepeat() { cancelled += "deleteRepeat" }
        override fun cancelTrackpad() { cancelled += "trackpad" }
        override fun clearLingeringKeyPresses() { cancelled += "lingering" }
        override fun clearGridGesturesAndOverlay() { cancelled += "gridClear" }
        override fun clearOtherGridPointers(keepPointerId: Int) { cancelled += "gridKeep:$keepPointerId" }
        override fun cancelPlaneSwitch(revert: Boolean) { cancelled += "planeSwitch:$revert" }
        override fun cancelShiftHold() { cancelled += "shiftHold" }
        override fun cancelShiftSlide() { cancelled += "shiftSlide" }
        override fun clearOtherKeyPointers(keepPointerId: Int, secondKeepPointerId: Int) {
            cancelled += "keysKeep:$keepPointerId,$secondKeepPointerId"
        }
    }

    @Test
    fun hasExclusiveModalGestureReflectsAllFiveExclusiveStates() {
        val host = FakeModalHost()
        val coordinator = ModalGestureCoordinator(host)
        assertFalse(coordinator.hasExclusiveModalGesture())

        host.isLanguageMenuActive = true
        assertTrue(coordinator.hasExclusiveModalGesture())
        host.isLanguageMenuActive = false

        host.isAccentActive = true
        assertTrue(coordinator.hasExclusiveModalGesture())
        host.isAccentActive = false

        host.isTrackpadActive = true
        assertTrue(coordinator.hasExclusiveModalGesture())
        host.isTrackpadActive = false

        host.isGridCrossPopupActive = true
        assertTrue(coordinator.hasExclusiveModalGesture())
        host.isGridCrossPopupActive = false

        host.isDeleteRepeating = true
        assertTrue(coordinator.hasExclusiveModalGesture())
    }

    @Test
    fun hasReachedMaxActivePointersDeduplicatesRepeatedPointerIds() {
        val host = FakeModalHost()
        val coordinator = ModalGestureCoordinator(host)

        host.activePointers = listOf(-1, 3, 3, -1)
        assertFalse(coordinator.hasReachedMaxActivePointers(limit = 2))

        host.activePointers = listOf(3, 3, 7)
        assertTrue(coordinator.hasReachedMaxActivePointers(limit = 2))

        host.activePointers = listOf(1, 2, 2)
        assertFalse(coordinator.hasReachedMaxActivePointers(limit = 3))

        host.activePointers = listOf(1, 2, 1, 9)
        assertTrue(coordinator.hasReachedMaxActivePointers(limit = 3))
    }

    @Test
    fun hasAnyActivePointerDetectsStrandedPointersOnFreshDown() {
        val host = FakeModalHost()
        val coordinator = ModalGestureCoordinator(host)

        host.activePointers = emptyList()
        assertFalse(coordinator.hasAnyActivePointer())

        host.activePointers = listOf(-1, -1)
        assertFalse(coordinator.hasAnyActivePointer())

        host.activePointers = listOf(-1, 0)
        assertTrue(coordinator.hasAnyActivePointer())

        host.activePointers = listOf(4)
        assertTrue(coordinator.hasAnyActivePointer())
    }

    @Test
    fun cancelCompetingGesturesPreservesAccentOwnerAndShiftChordHold() {
        val host = FakeModalHost().apply {
            shiftHoldPointerId = 1
            shiftSlidePointerId = 2
        }
        val coordinator = ModalGestureCoordinator(host)

        coordinator.cancelCompetingGestures(except = ModalGesture.ACCENT, keepPointerId = 5)

        assertTrue("aux" in host.cancelled)
        assertTrue("candidate" in host.cancelled)
        assertTrue("languageMenu" in host.cancelled)
        assertFalse("popup" in host.cancelled)
        assertFalse("planeSwitch:true" in host.cancelled)
        assertFalse("shiftHold" in host.cancelled)
        assertTrue("shiftSlide" in host.cancelled)
        assertTrue("keysKeep:5,1" in host.cancelled)
    }

    @Test
    fun cancelCompetingGesturesPreservesGridCrossPopupOwnerAndPlaneSwitch() {
        val host = FakeModalHost()
        val coordinator = ModalGestureCoordinator(host)

        coordinator.cancelCompetingGestures(except = ModalGesture.GRID_CROSS_POPUP, keepPointerId = 4)

        assertFalse("popup" in host.cancelled)
        assertFalse("gridClear" in host.cancelled)
        assertTrue("gridKeep:4" in host.cancelled)
        assertFalse("planeSwitch:true" in host.cancelled)
        assertTrue("keysKeep:4,-1" in host.cancelled)
    }

    @Test
    fun cancelCompetingGesturesForTrackpadClearsLingeringPressesInsteadOfTrackpad() {
        val host = FakeModalHost()
        val coordinator = ModalGestureCoordinator(host)

        coordinator.cancelCompetingGestures(except = ModalGesture.TRACKPAD, keepPointerId = 2)

        assertFalse("trackpad" in host.cancelled)
        assertTrue("lingering" in host.cancelled)
        assertTrue("planeSwitch:true" in host.cancelled)
        assertEquals(true, "keysKeep:2,-1" in host.cancelled)
    }
}
