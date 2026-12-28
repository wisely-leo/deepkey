package com.copydeep.deepkey.keyboard.gesture

import com.copydeep.deepkey.core.model.KeyPageId
import com.copydeep.deepkey.core.model.KeyType
import com.copydeep.deepkey.core.model.Plane
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaneSwitchControllerTest {

    private class FakeHost : PlaneSwitchController.Host<Plane> {
        override val moveSlopPx = 10f
        var activePlane = Plane.LETTERS
        override val currentPage: Plane get() = activePlane

        val planeHistory = mutableListOf<Plane>()
        val previews = mutableListOf<Triple<Int, Int, Pair<Float, Float>>>()
        val previewClears = mutableListOf<Int>()
        val performed = mutableListOf<Int>()
        var popupDismissals = 0
        var invalidations = 0

        private val types = listOf(
            KeyType.CHAR,
            KeyType.DELETE,
            KeyType.SWITCH_ALPHA,
            KeyType.SPACE,
            KeyType.KAOMOJI,
        )

        override fun keyIndexAt(x: Float, y: Float): Int = when {
            y < 0f || y > 100f -> -1
            x < 0f || x > 250f -> -1
            x < 50f -> 0
            x < 100f -> 1
            x < 150f -> 2
            x < 200f -> 3
            else -> 4
        }

        override fun keyTypeAt(index: Int): KeyType = types[index]

        override fun dismissPopup() {
            popupDismissals++
        }

        override fun setPage(page: Plane) {
            activePlane = page
            planeHistory += page
        }

        override fun previewCharKey(pointerId: Int, keyIndex: Int, x: Float, y: Float) {
            previews += Triple(pointerId, keyIndex, x to y)
        }

        override fun clearPreview(pointerId: Int) {
            previewClears += pointerId
        }

        override fun performKey(keyIndex: Int) {
            performed += keyIndex
        }

        override fun invalidate() {
            invalidations++
        }
    }

    private fun controller(host: FakeHost) = PlaneSwitchController(host)

    @Test
    fun beginShowsTheTargetPlaneAndTapKeepsIt() {
        val host = FakeHost()
        val controller = controller(host)

        controller.begin(1, Plane.NUMBERS, 10f, 10f)

        assertTrue(controller.isActive)
        assertEquals(1, controller.activePointerId)
        assertEquals(1, host.popupDismissals)
        assertEquals(Plane.NUMBERS, host.activePlane)

        controller.commit(1)

        assertFalse(controller.isActive)
        assertEquals("a tap must stay on the new plane", Plane.NUMBERS, host.activePlane)
        assertTrue(host.performed.isEmpty())
        assertEquals(listOf(Plane.NUMBERS), host.planeHistory)
    }

    @Test
    fun slidingToACharacterPerformsItAndReturnsToTheStartPlane() {
        val host = FakeHost()
        val controller = controller(host)

        controller.begin(1, Plane.NUMBERS, 10f, 10f)
        controller.update(1, 20f, 10f)

        assertEquals(listOf(Triple(1, 0, 20f to 10f)), host.previews)
        assertEquals(0, controller.targetKeyIndex)

        controller.commit(1)

        assertEquals(listOf(0), host.performed)
        assertEquals(Plane.LETTERS, host.activePlane)
        assertEquals(listOf(Plane.NUMBERS, Plane.LETTERS), host.planeHistory)
    }

    @Test
    fun slidingToACharacterPreviewsAtCurrentCoordinates() {
        val host = FakeHost()
        val controller = controller(host)

        controller.begin(1, Plane.NUMBERS, 10f, 10f)
        controller.update(1, 20f, 12f)

        assertEquals(
            listOf(Triple(1, 0, 20f to 12f)),
            host.previews,
        )
    }

    @Test
    fun slidingToAnExcludedKeyProducesNothingAndReturns() {
        val host = FakeHost()
        val controller = controller(host)

        controller.begin(1, Plane.NUMBERS, 10f, 10f)
        controller.update(1, 70f, 10f)

        assertEquals(-1, controller.targetKeyIndex)
        assertTrue(host.previews.isEmpty())

        controller.commit(1)

        assertTrue(host.performed.isEmpty())
        assertEquals(Plane.LETTERS, host.activePlane)
    }

    @Test
    fun slidingToAnotherSwitchKeyStaysOnTheNewPlane() {
        val host = FakeHost()
        val controller = controller(host)

        controller.begin(1, Plane.NUMBERS, 10f, 10f)
        controller.update(1, 120f, 10f)
        controller.commit(1)

        assertEquals(listOf(2), host.performed)
        assertEquals(Plane.NUMBERS, host.activePlane)
        assertEquals(listOf(Plane.NUMBERS), host.planeHistory)
    }

    @Test
    fun slidingOutsideTheKeysReturnsToTheStartPlane() {
        val host = FakeHost()
        val controller = controller(host)

        controller.begin(1, Plane.NUMBERS, 10f, 10f)
        controller.update(1, 260f, 10f)
        controller.commit(1)

        assertTrue(host.performed.isEmpty())
        assertEquals(Plane.LETTERS, host.activePlane)
    }

    @Test
    fun movingBackInsideTheSlopClearsTheTargetAndDoesNotCommit() {
        val host = FakeHost()
        val controller = controller(host)

        controller.begin(1, Plane.NUMBERS, 10f, 10f)
        controller.update(1, 20f, 10f)
        assertTrue(host.previews.isNotEmpty())

        controller.update(1, 15f, 10f)
        assertEquals(-1, controller.targetKeyIndex)
        assertEquals(listOf(1), host.previewClears)

        controller.commit(1)

        assertTrue(host.performed.isEmpty())
        assertEquals(Plane.NUMBERS, host.activePlane)
    }

    @Test
    fun calloutOpensForCharactersButNotForModifierKeys() {
        val host = FakeHost()
        val controller = controller(host)

        controller.begin(1, Plane.NUMBERS, 10f, 10f)
        controller.update(1, 20f, 10f)
        assertEquals(1, host.previews.size)

        controller.update(1, 120f, 10f)
        assertEquals(1, host.previews.size)
        assertEquals(listOf(1), host.previewClears)
    }

    @Test
    fun cancelRestoresTheStartPlaneOnlyWhenRequested() {
        val host = FakeHost()
        val controller = controller(host)

        controller.begin(1, Plane.NUMBERS, 10f, 10f)
        controller.cancel(revert = false)
        assertEquals(Plane.NUMBERS, host.activePlane)

        controller.begin(2, Plane.SYMBOLS, 10f, 10f)
        controller.cancel(revert = true)
        assertEquals(Plane.NUMBERS, host.activePlane)
    }

    @Test
    fun slidingToKaomojiDoesNotRevertToStartPlane() {
        val host = FakeHost()
        host.activePlane = Plane.NUMBERS
        val controller = controller(host)

        controller.begin(1, Plane.SYMBOLS, 10f, 10f)
        controller.update(1, 220f, 10f)
        assertEquals(listOf(Triple(1, 4, 220f to 10f)), host.previews)
        controller.commit(1)

        assertEquals(listOf(4), host.performed)
        assertEquals(listOf(Plane.SYMBOLS), host.planeHistory)
    }

    @Test
    fun slidingToAutoReturningCharDoesNotOverwritePlane() {
        val host = object : PlaneSwitchController.Host<Plane> {
            override val moveSlopPx = 10f
            var activePlane = Plane.NUMBERS
            override val currentPage: Plane get() = activePlane
            val planeHistory = mutableListOf<Plane>()

            override fun keyIndexAt(x: Float, y: Float): Int = 0
            override fun keyTypeAt(index: Int): KeyType = KeyType.CHAR
            override fun dismissPopup() = Unit
            override fun setPage(page: Plane) {
                activePlane = page
                planeHistory += page
            }
            override fun previewCharKey(pointerId: Int, keyIndex: Int, x: Float, y: Float) = Unit
            override fun clearPreview(pointerId: Int) = Unit
            override fun performKey(keyIndex: Int) {
                // Simulates an auto-returning key jumping straight to LETTERS.
                setPage(Plane.LETTERS)
            }
            override fun invalidate() = Unit
        }
        val controller = PlaneSwitchController(host)

        controller.begin(1, Plane.SYMBOLS, 10f, 10f)
        controller.update(1, 30f, 10f)
        controller.commit(1)

        assertEquals(Plane.LETTERS, host.activePlane)
        assertEquals(listOf(Plane.SYMBOLS, Plane.LETTERS), host.planeHistory)
    }

    @Test
    fun chordInteractionLocksHoldAndReturnsToStartPlaneOnRelease() {
        val host = FakeHost()
        val controller = controller(host)

        assertEquals(null, controller.mode)
        controller.begin(1, Plane.NUMBERS, 10f, 10f)
        assertEquals(PlaneSwitchController.Mode.PENDING, controller.mode)
        assertFalse(controller.isSliding)
        assertFalse(controller.isChordActive)

        // Second finger interacts with the temporary page (key / candidate strip / pinyin bar).
        controller.onChordInteraction()
        assertEquals(PlaneSwitchController.Mode.CHORD, controller.mode)
        assertTrue(controller.isChordActive)
        // Minor drift on the held switch finger must not start a single-finger slide.
        controller.update(1, 30f, 10f)
        assertEquals(PlaneSwitchController.Mode.CHORD, controller.mode)
        assertFalse(controller.isSliding)
        assertTrue(host.previews.isEmpty())

        // Releasing the switch finger after a chord returns to LETTERS.
        controller.commit(1)
        assertFalse(controller.isActive)
        assertEquals(null, controller.mode)
        assertEquals(Plane.LETTERS, host.activePlane)
        assertEquals(listOf(Plane.NUMBERS, Plane.LETTERS), host.planeHistory)
    }

    @Test
    fun slideModeDoesNotDowngradeToChordAndRecoversToPendingInsideSlop() {
        val host = FakeHost()
        val controller = controller(host)

        controller.begin(1, Plane.NUMBERS, 10f, 10f)
        controller.update(1, 25f, 10f)
        assertEquals(PlaneSwitchController.Mode.SLIDE, controller.mode)

        // Defensive: stray chord notification during SLIDE keeps SLIDE intact.
        controller.onChordInteraction()
        assertEquals(PlaneSwitchController.Mode.SLIDE, controller.mode)

        // Moving back within slop returns to PENDING.
        controller.update(1, 12f, 10f)
        assertEquals(PlaneSwitchController.Mode.PENDING, controller.mode)
    }

    @Test
    fun autoReturningChordInvalidatesHeldSwitchSoLateReleaseIsNoOp() {
        val host = FakeHost()
        val controller = controller(host)

        controller.begin(1, Plane.NUMBERS, 10f, 10f)
        controller.onChordInteraction()

        // Simulates an auto-returning key jumping back to LETTERS and cancelling the hold.
        controller.cancel(revert = false)
        host.setPage(Plane.LETTERS)
        assertFalse(controller.isActive)

        // Lifting the still-resting left finger later does nothing.
        controller.commit(1)
        assertEquals(Plane.LETTERS, host.activePlane)
        assertEquals(listOf(Plane.NUMBERS, Plane.LETTERS), host.planeHistory)
    }

    @Test
    fun keyPageIdTokensDistinguishNumbersMoreAndSymbolsPrimaryAndExcludeT9More() {
        val pageHistory = mutableListOf<KeyPageId>()
        val performed = mutableListOf<Int>()
        val types = listOf(KeyType.CHAR, KeyType.T9_MORE, KeyType.T9_PUNCT_CYCLE)
        val host = object : PlaneSwitchController.Host<KeyPageId> {
            override val moveSlopPx = 10f
            var active = KeyPageId.LETTERS
            override val currentPage: KeyPageId get() = active
            override fun keyIndexAt(x: Float, y: Float): Int = when {
                x < 50f -> 0
                x < 100f -> 1
                else -> 2
            }
            override fun keyTypeAt(index: Int): KeyType = types[index]
            override fun dismissPopup() = Unit
            override fun setPage(page: KeyPageId) {
                active = page
                pageHistory += page
            }
            override fun previewCharKey(pointerId: Int, keyIndex: Int, x: Float, y: Float) = Unit
            override fun clearPreview(pointerId: Int) = Unit
            override fun performKey(keyIndex: Int) {
                performed += keyIndex
            }
            override fun invalidate() = Unit
        }
        val controller = PlaneSwitchController(host)

        // Hold 123 (LETTERS -> NUMBERS) -> slide to excluded T9_MORE -> returns to LETTERS without firing.
        controller.begin(1, KeyPageId.NUMBERS, 10f, 10f)
        controller.update(1, 70f, 10f)
        assertEquals(-1, controller.targetKeyIndex)
        controller.commit(1)
        assertTrue(performed.isEmpty())
        assertEquals(KeyPageId.LETTERS, host.active)

        // Hold 123 -> slide to .,: (T9_PUNCT_CYCLE) -> commits and returns to LETTERS.
        controller.begin(2, KeyPageId.NUMBERS, 10f, 10f)
        controller.update(2, 120f, 10f)
        assertEquals(2, controller.targetKeyIndex)
        controller.commit(2)
        assertEquals(listOf(2), performed)
        assertEquals(KeyPageId.LETTERS, host.active)

        // From NUMBERS_MORE, hold #@¥ -> SYMBOLS_PRIMARY -> slide to char -> returns to NUMBERS_MORE.
        host.active = KeyPageId.NUMBERS_MORE
        pageHistory.clear()
        performed.clear()
        controller.begin(3, KeyPageId.SYMBOLS_PRIMARY, 10f, 10f)
        controller.update(3, 30f, 10f)
        controller.commit(3)
        assertEquals(listOf(0), performed)
        assertEquals(listOf(KeyPageId.SYMBOLS_PRIMARY, KeyPageId.NUMBERS_MORE), pageHistory)
    }

    @Test
    fun slidingWithinSameTargetKeyUpdatesPendingAccentX() {
        val accentUpdates = mutableListOf<Pair<Int, Float>>()
        val host = object : PlaneSwitchController.Host<Plane> {
            override val moveSlopPx = 10f
            var activePlane = Plane.LETTERS
            override val currentPage: Plane get() = activePlane
            override fun keyIndexAt(x: Float, y: Float): Int = 0
            override fun keyTypeAt(index: Int): KeyType = KeyType.CHAR
            override fun dismissPopup() = Unit
            override fun setPage(page: Plane) {
                activePlane = page
            }
            override fun previewCharKey(pointerId: Int, keyIndex: Int, x: Float, y: Float) = Unit
            override fun clearPreview(pointerId: Int) = Unit
            override fun updatePendingAccentX(pointerId: Int, x: Float) {
                accentUpdates += pointerId to x
            }
            override fun performKey(keyIndex: Int) = Unit
            override fun invalidate() = Unit
        }
        val controller = PlaneSwitchController(host)

        controller.begin(4, Plane.NUMBERS, 10f, 10f)
        controller.update(4, 30f, 10f) // enters target 0
        controller.update(4, 36f, 10f) // stays on target 0
        controller.update(4, 42f, 10f) // stays on target 0

        assertEquals(listOf(4 to 36f, 4 to 42f), accentUpdates)
    }

    @Test
    fun wideOriginSwitchKeyPreventsBounceBackWhileAllowingSlideToOverlappingChar() {
        val pageHistory = mutableListOf<KeyPageId>()
        val performed = mutableListOf<Int>()
        // Layout on target page: [0..50) is T9_MORE (excluded switch key), [50..100) is CHAR ('/').
        val types = listOf(KeyType.T9_MORE, KeyType.CHAR)
        val host = object : PlaneSwitchController.Host<KeyPageId> {
            override val moveSlopPx = 10f
            var active = KeyPageId.NUMBERS
            override val currentPage: KeyPageId get() = active
            override fun keyIndexAt(x: Float, y: Float): Int = if (x < 50f) 0 else 1
            override fun keyTypeAt(index: Int): KeyType = types[index]
            override fun dismissPopup() = Unit
            override fun setPage(page: KeyPageId) {
                active = page
                pageHistory += page
            }
            override fun previewCharKey(pointerId: Int, keyIndex: Int, x: Float, y: Float) = Unit
            override fun clearPreview(pointerId: Int) = Unit
            override fun performKey(keyIndex: Int) {
                performed += keyIndex
            }
            override fun invalidate() = Unit
        }
        val controller = PlaneSwitchController(host)

        // Wide origin key [0..100]: jitter > 10px staying on T9_MORE (switch key) remains PENDING -> stays on NUMBERS_MORE.
        controller.begin(
            pointerId = 1,
            targetPage = KeyPageId.NUMBERS_MORE,
            x = 15f,
            y = 20f,
            originLeftPx = 0f,
            originTopPx = 0f,
            originRightPx = 100f,
            originBottomPx = 50f,
        )
        controller.update(1, 35f, 20f)
        assertEquals(PlaneSwitchController.Mode.PENDING, controller.mode)
        controller.commit(1)
        assertEquals(KeyPageId.NUMBERS_MORE, host.active)
        assertTrue(performed.isEmpty())

        // Sliding past slop inside the wide origin bounds onto overlapping CHAR ('/') still enters SLIDE and commits.
        host.active = KeyPageId.LETTERS
        pageHistory.clear()
        controller.begin(
            pointerId = 2,
            targetPage = KeyPageId.SYMBOLS_PRIMARY,
            x = 20f,
            y = 20f,
            originLeftPx = 0f,
            originTopPx = 0f,
            originRightPx = 100f,
            originBottomPx = 50f,
        )
        controller.update(2, 65f, 20f)
        assertEquals(PlaneSwitchController.Mode.SLIDE, controller.mode)
        assertEquals(1, controller.targetKeyIndex)
        controller.commit(2)
        assertEquals(listOf(1), performed)
        assertEquals(KeyPageId.LETTERS, host.active)
    }
}
