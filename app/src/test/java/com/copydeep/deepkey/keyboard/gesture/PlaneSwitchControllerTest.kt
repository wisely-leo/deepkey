package com.copydeep.deepkey.keyboard.gesture

import com.copydeep.deepkey.keyboard.KeyType
import com.copydeep.deepkey.keyboard.Plane
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaneSwitchControllerTest {

    private class FakeHost : PlaneSwitchController.Host {
        override val moveSlopPx = 10f
        var activePlane = Plane.LETTERS
        override val currentPlane: Plane get() = activePlane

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

        val planeKeyIds = mutableListOf<String?>()
        override fun setPlane(plane: Plane, keyId: String?) {
            activePlane = plane
            planeKeyIds += keyId
            planeHistory += plane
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
        val host = object : PlaneSwitchController.Host {
            override val moveSlopPx = 10f
            var activePlane = Plane.NUMBERS
            override val currentPlane: Plane get() = activePlane
            val planeHistory = mutableListOf<Plane>()

            override fun keyIndexAt(x: Float, y: Float): Int = 0
            override fun keyTypeAt(index: Int): KeyType = KeyType.CHAR
            override fun dismissPopup() = Unit
            override fun setPlane(plane: Plane, keyId: String?) {
                activePlane = plane
                planeHistory += plane
            }
            override fun previewCharKey(pointerId: Int, keyIndex: Int, x: Float, y: Float) = Unit
            override fun clearPreview(pointerId: Int) = Unit
            override fun performKey(keyIndex: Int) {
                // Simulates an auto-returning key jumping straight to LETTERS.
                setPlane(Plane.LETTERS)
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
    fun chordKeyPressLocksHoldAndReturnsToStartPlaneOnRelease() {
        val host = FakeHost()
        val controller = controller(host)

        controller.begin(1, Plane.NUMBERS, 10f, 10f)
        assertFalse(controller.isSliding)

        // Second finger presses a chord key on NUMBERS.
        controller.onChordKeyDown()
        // Minor drift on the held switch finger must not start a single-finger slide.
        controller.update(1, 30f, 10f)
        assertFalse(controller.isSliding)
        assertTrue(host.previews.isEmpty())

        // Releasing the switch finger after a chord returns to LETTERS.
        controller.commit(1)
        assertFalse(controller.isActive)
        assertEquals(Plane.LETTERS, host.activePlane)
        assertEquals(listOf(Plane.NUMBERS, Plane.LETTERS), host.planeHistory)
    }

    @Test
    fun autoReturningChordInvalidatesHeldSwitchSoLateReleaseIsNoOp() {
        val host = FakeHost()
        val controller = controller(host)

        controller.begin(1, Plane.NUMBERS, 10f, 10f)
        controller.onChordKeyDown()

        // Simulates an auto-returning key jumping back to LETTERS and cancelling the hold.
        controller.cancel(revert = false)
        host.setPlane(Plane.LETTERS)
        assertFalse(controller.isActive)

        // Lifting the still-resting left finger later does nothing.
        controller.commit(1)
        assertEquals(Plane.LETTERS, host.activePlane)
        assertEquals(listOf(Plane.NUMBERS, Plane.LETTERS), host.planeHistory)
    }

    /**
     * `更多` switches plane on touch-down, so the key id has to travel with the
     * plane change; without it the plain symbol page opens instead.
     */
    @Test
    fun theSwitchKeyIdTravelsWithThePlaneChange() {
        val host = FakeHost()
        val controller = controller(host)
        controller.begin(1, Plane.SYMBOLS, 10f, 10f, "more_symbols")
        assertEquals(listOf<String?>("more_symbols"), host.planeKeyIds)
        controller.cancel(revert = true)
        // Cancelling back to the old plane must not leave `更多` flagged.
        assertEquals(listOf<String?>("more_symbols", null), host.planeKeyIds)
    }

    @Test
    fun aPlainSwitchKeyCarriesNoKeyId() {
        val host = FakeHost()
        val controller = controller(host)
        controller.begin(1, Plane.NUMBERS, 10f, 10f)
        assertEquals(listOf<String?>(null), host.planeKeyIds)
    }
}
