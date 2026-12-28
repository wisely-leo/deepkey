package com.copydeep.deepkey.packs.zht9

import com.copydeep.deepkey.core.model.KeyType
import com.copydeep.deepkey.keyboard.tuning.GestureTuning
import com.copydeep.deepkey.keyboard.tuning.ResolvedCancelThresholds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class T9GestureControllerTest {

    private lateinit var host: FakeHost
    private lateinit var controller: T9GestureController

    // 440pt reference grid scaled 1:1 (col 2 = ABC: x=179..261, row 0 = y=83..133).
    private val abcBounds = T9Rect(179f, 83f, 261f, 133f)
    // col 1 = PQRS: x=91..173, row 2 = y=194.34..244.34.
    private val pqrsBounds = T9Rect(91f, 194.34f, 173f, 244.34f)
    // col 1 = ,。?!: x=91..173, row 0 = y=83..133.
    private val punctZhBounds = T9Rect(91f, 83f, 173f, 133f)
    // col 1 = .,: on numbers row 3: x=91..173, y=250..300.
    private val punctNumBounds = T9Rect(91f, 250f, 173f, 300f)
    // col 2 = digit '5': x=179..261, row 1 = y=138.67..188.67.
    private val digit5Bounds = T9Rect(179f, 138.67f, 261f, 188.67f)

    @Before
    fun setUp() {
        host = FakeHost()
        controller = T9GestureController(host, longPressMs = 400L)
    }

    @Test
    fun digitAndMoreKeysLockOnPressAndCommitEvenWhenReleasedOffScreen() {
        assertTrue(
            controller.onPointerDown(
                pointerId = 0,
                keyId = "t9:num:5",
                keyType = KeyType.CHAR,
                keyLabel = "5",
                tapCommitText = "5",
                bounds = digit5Bounds,
                x = digit5Bounds.centerX,
                y = digit5Bounds.centerY,
            ),
        )
        assertTrue(controller.isKeyHighlighted("t9:num:5"))
        // Drag far away to top-left corner and outside the keyboard.
        controller.onPointerMove(0, 10f, 10f)
        assertTrue("digit key stays highlighted anywhere on screen", controller.isKeyHighlighted("t9:num:5"))
        assertNull("digit key never shows flick bubble", controller.flickBubbleState)
        assertFalse("digit key never arms cross popup", host.hasPendingTimer(0))

        controller.onPointerMove(0, 999f, 999f)
        assertTrue(controller.isKeyHighlighted("t9:num:5"))
        assertTrue(controller.onPointerUp(0))
        assertEquals(listOf("TAP:t9:num:5:5"), host.events)
        assertFalse(controller.isKeyHighlighted("t9:num:5"))
    }

    @Test
    fun functionKeysAreNotClaimedByT9GestureController() {
        assertFalse(
            controller.onPointerDown(
                pointerId = 0,
                keyId = "t9:select_pinyin",
                keyType = KeyType.T9_PINYIN_SELECT,
                keyLabel = "选拼音",
                tapCommitText = "",
                bounds = T9Rect(91f, 250f, 173f, 300f),
                x = 130f,
                y = 275f,
            ),
        )
        assertFalse(
            controller.onPointerDown(
                pointerId = 1,
                keyId = "space",
                keyType = KeyType.SPACE,
                keyLabel = "空格",
                tapCommitText = "",
                bounds = T9Rect(179f, 250f, 349f, 300f),
                x = 260f,
                y = 275f,
            ),
        )
    }

    @Test
    fun threeLetterKeyInvalidDirectionCancelsOffKeyAndAlwaysRestoresPressedOnReturn() {
        assertTrue(pressAbc(0))
        assertTrue(controller.isKeyHighlighted("t9:letter:2"))
        assertTrue(host.hasPendingTimer(0))

        // Slide down directly (invalid for 3-letter ABC) -> OUTSIDE_CANCELLED, normal unpressed cap.
        controller.onPointerMove(0, abcBounds.centerX, abcBounds.bottom + 20f)
        assertFalse("leaving to invalid direction clears highlight", controller.isKeyHighlighted("t9:letter:2"))
        assertNull(controller.flickBubbleState)
        assertFalse("long-press timer cancelled on leave", host.hasPendingTimer(0))

        // Slide back inside ABC -> restores gray pressed highlight without re-arming long-press.
        controller.onPointerMove(0, abcBounds.centerX, abcBounds.centerY)
        assertTrue("returning inside key always restores pressed highlight", controller.isKeyHighlighted("t9:letter:2"))
        assertNull(controller.blankKeyId)
        assertFalse(host.hasPendingTimer(0))

        // Slide into valid LEFT zone -> enters FLICKING(LEFT) with blank pressed gray + 'A' bubble!
        controller.onPointerMove(0, abcBounds.left - 20f, abcBounds.centerY)
        assertTrue(controller.isKeyHighlighted("t9:letter:2"))
        assertEquals("t9:letter:2", controller.blankKeyId)
        val bubble = controller.flickBubbleState
        assertNotNull(bubble)
        assertEquals(T9FlickDirection.LEFT, bubble!!.direction)
        assertEquals("A", bubble.option.displayLabel)
        assertEquals("a", bubble.option.commitText)

        // Slide back to invalid DOWN zone -> bubble disappears & key returns to unpressed.
        controller.onPointerMove(0, abcBounds.centerX, abcBounds.bottom + 25f)
        assertFalse(controller.isKeyHighlighted("t9:letter:2"))
        assertNull(controller.flickBubbleState)

        // Lifting in OUTSIDE_CANCELLED cancels input completely.
        assertTrue(controller.onPointerUp(0))
        assertTrue("cancelled press emits nothing", host.events.isEmpty())
    }

    @Test
    fun returningToKeyAfterFlickRestoresPressedKeyImmediatelyUponEnteringKeyBounds() {
        assertTrue(pressAbc(0))
        // Dragging inside the key near its edge does not activate the flick bubble.
        controller.onPointerMove(0, abcBounds.left + 2f, abcBounds.centerY)
        assertNull("staying inside key bounds must not open flick bubble", controller.flickBubbleState)
        assertTrue(controller.isKeyHighlighted("t9:letter:2"))

        // Crossing outside the left edge activates the flick bubble ('A').
        controller.onPointerMove(0, abcBounds.left - 2f, abcBounds.centerY)
        assertEquals(T9FlickDirection.LEFT, controller.flickBubbleState?.direction)
        assertEquals("t9:letter:2", controller.blankKeyId)

        // Sliding back just inside the key edge (far from center) immediately dismisses the
        // bubble and restores the normal pressed highlight (not blank, not unpressed).
        controller.onPointerMove(0, abcBounds.left + 2f, abcBounds.centerY)
        assertNull("flick bubble should hide immediately inside key bounds", controller.flickBubbleState)
        assertNull("returning inside key restores normal key label", controller.blankKeyId)
        assertTrue("returning inside key after flick keeps pressed highlight", controller.isKeyHighlighted("t9:letter:2"))
        assertFalse("long-press timer stays disarmed after flick", host.hasPendingTimer(0))

        // Lifting while back inside ABC commits normal tap ('2').
        assertTrue(controller.onPointerUp(0))
        assertEquals(listOf("TAP:t9:letter:2:2"), host.events)
    }

    @Test
    fun threeLetterKeyFlickThenInvalidDownThenReturnRestoresPressedHighlight() {
        assertTrue(pressAbc(0))
        // Flick to a valid direction first (LEFT -> 'A').
        controller.onPointerMove(0, abcBounds.left - 20f, abcBounds.centerY)
        assertEquals(T9FlickDirection.LEFT, controller.flickBubbleState?.direction)

        // Move into invalid DOWN sector -> bubble hides and key returns to normal unpressed cap.
        controller.onPointerMove(0, abcBounds.centerX, abcBounds.bottom + 20f)
        assertNull(controller.flickBubbleState)
        assertFalse(controller.isKeyHighlighted("t9:letter:2"))

        // Return inside ABC -> because a flick already happened, restores gray pressed highlight.
        controller.onPointerMove(0, abcBounds.centerX, abcBounds.centerY)
        assertNull(controller.flickBubbleState)
        assertNull(controller.blankKeyId)
        assertTrue("returning inside ABC after flick -> down must restore pressed highlight", controller.isKeyHighlighted("t9:letter:2"))
        assertFalse("long-press timer stays disarmed", host.hasPendingTimer(0))

        // Lifting inside ABC commits normal tap ('2').
        assertTrue(controller.onPointerUp(0))
        assertEquals(listOf("TAP:t9:letter:2:2"), host.events)
    }

    @Test
    fun threeLetterKeyRequiresCrossingEdgeForFlickAndSupportsReFlick() {
        // Dragging right while still inside ABC stays in pressed state; crossing right edge flicks 'c'.
        assertTrue(pressAbc(0))
        controller.onPointerMove(0, abcBounds.right - 2f, abcBounds.centerY)
        assertNull("staying inside right edge must not flick", controller.flickBubbleState)
        controller.onPointerMove(0, abcBounds.right + 2f, abcBounds.centerY)
        assertEquals(T9FlickDirection.RIGHT, controller.flickBubbleState?.direction)
        assertEquals("C", controller.flickBubbleState?.option?.displayLabel)
        assertTrue(controller.onPointerUp(0))
        assertEquals(listOf("FLICK:letter:c"), host.events)

        // Leave invalid down -> drag around to UP -> release commits 'b'.
        host.events.clear()
        assertTrue(pressAbc(1))
        controller.onPointerMove(1, abcBounds.centerX, abcBounds.bottom + 15f)
        assertFalse(controller.isKeyHighlighted("t9:letter:2"))
        controller.onPointerMove(1, abcBounds.centerX, abcBounds.top - 15f)
        assertEquals(T9FlickDirection.UP, controller.flickBubbleState?.direction)
        assertTrue(controller.onPointerUp(1))
        assertEquals(listOf("FLICK:letter:b"), host.events)
    }

    @Test
    fun fourWayKeysAndPunctKeysSupportAllDirections() {
        // PQRS flick down -> 's'
        assertTrue(
            controller.onPointerDown(
                0, "t9:letter:7", KeyType.T9_LETTER, "PQRS", "7",
                pqrsBounds, pqrsBounds.centerX, pqrsBounds.centerY,
            ),
        )
        controller.onPointerMove(0, pqrsBounds.centerX, pqrsBounds.bottom + 20f)
        assertEquals(T9FlickDirection.DOWN, controller.flickBubbleState?.direction)
        assertEquals("S", controller.flickBubbleState?.option?.displayLabel)
        assertTrue(controller.onPointerUp(0))
        assertEquals(listOf("FLICK:letter:s"), host.events)

        // ,。?! flick down -> '！'
        host.events.clear()
        assertTrue(
            controller.onPointerDown(
                1, "t9:punct_zh", KeyType.T9_PUNCT_CYCLE, ",。?!", "，",
                punctZhBounds, punctZhBounds.centerX, punctZhBounds.centerY,
            ),
        )
        controller.onPointerMove(1, punctZhBounds.centerX, punctZhBounds.bottom + 20f)
        assertEquals("！", controller.flickBubbleState?.option?.displayLabel)
        assertTrue(controller.onPointerUp(1))
        assertEquals(listOf("FLICK:punct:！"), host.events)

        // .,: has 3 directions only (down is invalid -> LEFT_WITHOUT_FLICK).
        host.events.clear()
        assertTrue(
            controller.onPointerDown(
                2, "t9:punct_num", KeyType.T9_PUNCT_CYCLE, ".,:", ".",
                punctNumBounds, punctNumBounds.centerX, punctNumBounds.centerY,
            ),
        )
        controller.onPointerMove(2, punctNumBounds.centerX, punctNumBounds.bottom + 20f)
        assertNull(controller.flickBubbleState)
        assertFalse(controller.isKeyHighlighted("t9:punct_num"))
        controller.onPointerMove(2, punctNumBounds.right + 20f, punctNumBounds.centerY)
        assertEquals(":", controller.flickBubbleState?.option?.displayLabel)
        assertTrue(controller.onPointerUp(2))
        assertEquals(listOf("FLICK:punct::"), host.events)
    }

    @Test
    fun crossPopupOpensAt400msClearsSelectionBeyondCancelDistanceAndRecoversOnReturn() {
        assertTrue(
            controller.onPointerDown(
                0, "t9:letter:7", KeyType.T9_LETTER, "PQRS", "7",
                pqrsBounds, pqrsBounds.centerX, pqrsBounds.centerY,
            ),
        )
        host.fireTimer(0)
        assertTrue(controller.isCrossPopupActive)
        val state = controller.crossPopupState!!
        assertEquals("center selected initially", T9CrossPopupSelection.CENTER, state.selection)
        assertEquals(1, host.crossPopupOpenedCount)
        assertEquals(1, host.longPressFeedbackCount)

        // Slide into UP cell ('Q') and RIGHT cell ('R').
        controller.onPointerMove(0, pqrsBounds.centerX, pqrsBounds.top - 25f)
        assertEquals(T9CrossPopupSelection.UP, controller.crossPopupState?.selection)
        controller.onPointerMove(0, pqrsBounds.right + 40f, pqrsBounds.centerY)
        assertEquals(T9CrossPopupSelection.RIGHT, controller.crossPopupState?.selection)

        // Slide past top arm by >= 0.65 * keyHeight (32.5pt past up.top) -> NONE, popup stays visible.
        val upTop = controller.crossPopupState!!.cells.up.top
        controller.onPointerMove(0, pqrsBounds.centerX, upTop - 40f)
        assertTrue("popup remains open when selection cleared", controller.isCrossPopupActive)
        assertEquals(T9CrossPopupSelection.NONE, controller.crossPopupState?.selection)

        // Slide back to center -> CENTER re-selected; releasing emits normal tap ('7').
        controller.onPointerMove(0, pqrsBounds.centerX, pqrsBounds.centerY)
        assertEquals(T9CrossPopupSelection.CENTER, controller.crossPopupState?.selection)
        assertTrue(controller.onPointerUp(0))
        assertFalse(controller.isCrossPopupActive)
        assertEquals(listOf("TAP:t9:letter:7:7"), host.events)
    }

    @Test
    fun invertedTPopupAnchorsHorizontalToKeyWidthAndVerticalToKeyHeight() {
        assertTrue(pressAbc(0))
        host.fireTimer(0)
        assertTrue(controller.isCrossPopupActive)
        val cells = controller.crossPopupState!!.cells
        assertNull(cells.down)

        // Anywhere inside LEFT arm ('A') selects LEFT; small overflow (< 0.45 * 82 = 36.9pt) still snaps to LEFT.
        controller.onPointerMove(0, cells.left.left - 20f, abcBounds.centerY)
        assertEquals(T9CrossPopupSelection.LEFT, controller.crossPopupState?.selection)

        // Dragging >= 0.45 * keyWidth (36.9pt) past LEFT arm's outer edge clears selection to NONE.
        controller.onPointerMove(0, cells.left.left - 40f, abcBounds.centerY)
        assertEquals(T9CrossPopupSelection.NONE, controller.crossPopupState?.selection)

        // On 3-arm inverted-T (no down arm), small downward overflow (< 0.65 * 50 = 32.5pt) stays CENTER.
        controller.onPointerMove(0, abcBounds.centerX, abcBounds.bottom + 20f)
        assertEquals(T9CrossPopupSelection.CENTER, controller.crossPopupState?.selection)

        // Moving >= 0.65 * keyHeight (32.5pt) below center bottom clears selection to NONE.
        controller.onPointerMove(0, abcBounds.centerX, abcBounds.bottom + 38f)
        assertTrue(controller.isCrossPopupActive)
        assertEquals(T9CrossPopupSelection.NONE, controller.crossPopupState?.selection)

        // Lifting while selection is NONE cancels input cleanly.
        assertTrue(controller.onPointerUp(0))
        assertFalse(controller.isCrossPopupActive)
        assertTrue("releasing in NONE selection must emit nothing", host.events.isEmpty())
    }

    @Test
    fun crossPopupCenterReleaseOnPunctKeysCommitsDirectlyWithoutEnteringCycle() {
        // Letters page ,。?! long-press + release on center -> direct full-width ， (no tap-cycle).
        assertTrue(
            controller.onPointerDown(
                0, "t9:punct_zh", KeyType.T9_PUNCT_CYCLE, ",。?!", "，",
                punctZhBounds, punctZhBounds.centerX, punctZhBounds.centerY,
            ),
        )
        host.fireTimer(0)
        assertTrue(controller.isCrossPopupActive)
        assertEquals(T9CrossPopupSelection.CENTER, controller.crossPopupState?.selection)
        assertTrue(controller.onPointerUp(0))
        assertFalse(controller.isCrossPopupActive)
        assertEquals(listOf("FLICK:punct:，"), host.events)

        // Numbers page .,: long-press + release on center -> direct half-width . (no tap-cycle).
        host.events.clear()
        assertTrue(
            controller.onPointerDown(
                1, "t9:punct_num", KeyType.T9_PUNCT_CYCLE, ".,:", ".",
                punctNumBounds, punctNumBounds.centerX, punctNumBounds.centerY,
            ),
        )
        host.fireTimer(1)
        assertTrue(controller.isCrossPopupActive)
        assertTrue(controller.onPointerUp(1))
        assertEquals(listOf("FLICK:punct:."), host.events)
    }

    @Test
    fun slideCrossPopupOpensAt400msCommitsSelectedArmAndSupportsCancelBeforeOpen() {
        // Schedule then cancel before 400ms -> timer removed, never opens.
        controller.scheduleSlideCrossPopup(
            pointerId = 0,
            keyId = "t9:letter:2",
            keyType = KeyType.T9_LETTER,
            keyLabel = "ABC",
            tapCommitText = "2",
            bounds = abcBounds,
            x = abcBounds.left + 5f,
            y = abcBounds.centerY,
        )
        assertTrue(host.hasPendingTimer(0))
        assertFalse("pointer not claimed before 400ms", controller.ownsPointer(0))
        controller.cancelSlideCrossPopup(0)
        assertFalse(host.hasPendingTimer(0))

        // Schedule, update resting position to center, fire 400ms -> opens cross popup, select RIGHT ('C').
        controller.scheduleSlideCrossPopup(
            pointerId = 1,
            keyId = "t9:letter:2",
            keyType = KeyType.T9_LETTER,
            keyLabel = "ABC",
            tapCommitText = "2",
            bounds = abcBounds,
            x = abcBounds.left + 5f,
            y = abcBounds.centerY,
        )
        controller.updateSlideCrossPopupPosition(1, abcBounds.centerX, abcBounds.centerY)
        host.fireTimer(1)
        assertTrue(controller.isCrossPopupActiveFor(1))
        assertEquals(T9CrossPopupSelection.CENTER, controller.crossPopupState?.selection)

        controller.onPointerMove(1, abcBounds.right + 30f, abcBounds.centerY)
        assertEquals(T9CrossPopupSelection.RIGHT, controller.crossPopupState?.selection)
        assertTrue(controller.onPointerUp(1))
        assertFalse(controller.isCrossPopupActive)
        assertEquals(listOf("FLICK:letter:c"), host.events)
    }

    @Test
    fun secondPointerCannotStartSecondFlickWhileFirstFlickBubbleIsActive() {
        val defBounds = T9Rect(left = 266f, top = 8f, right = 348f, bottom = 58f)
        assertTrue(pressAbc(pointerId = 0))
        assertTrue(
            controller.onPointerDown(
                pointerId = 1,
                keyId = "t9:letter:3",
                keyType = KeyType.T9_LETTER,
                keyLabel = "DEF",
                tapCommitText = "3",
                bounds = defBounds,
                x = defBounds.centerX,
                y = defBounds.centerY,
            ),
        )

        // Pointer 0 flicks UP -> claims the single flick bubble slot ("b").
        controller.onPointerMove(0, abcBounds.centerX, abcBounds.top - 25f)
        assertEquals("t9:letter:2", controller.flickBubbleState?.keyId)
        assertEquals("b", controller.flickBubbleState?.option?.commitText)

        // Pointer 1 slides UP outside DEF while pointer 0 owns the flick slot ->
        // stays OutsideCancelled rather than opening a hidden second flick.
        controller.onPointerMove(1, defBounds.centerX, defBounds.top - 25f)
        assertEquals("t9:letter:2", controller.flickBubbleState?.keyId)
        assertEquals("b", controller.flickBubbleState?.option?.commitText)
        assertFalse(controller.isKeyHighlighted("t9:letter:3"))

        // Lifting pointer 1 in OutsideCancelled cancels cleanly without silent commit.
        assertTrue(controller.onPointerUp(1))
        assertTrue(host.events.isEmpty())

        // Lifting pointer 0 commits its visible flick character.
        assertTrue(controller.onPointerUp(0))
        assertEquals(listOf("FLICK:letter:b"), host.events)
    }

    private fun pressAbc(pointerId: Int): Boolean = controller.onPointerDown(
        pointerId = pointerId,
        keyId = "t9:letter:2",
        keyType = KeyType.T9_LETTER,
        keyLabel = "ABC",
        tapCommitText = "2",
        bounds = abcBounds,
        x = abcBounds.centerX,
        y = abcBounds.centerY,
    )

    @Test
    fun gapPressWithMicroJitterInsideHitBoundsStaysPressedAndFlicksOnlyPastHitBounds() {
        // ABC visual bounds: x=179..261, y=83..133; half-gap hitBounds extends 3pt left/right and 2.835pt down.
        val hitBounds = T9Rect(176f, 83f, 264f, 135.835f)
        // Finger lands in the left inter-key gap (x=177, outside visual bounds 179, inside hitBounds 176).
        assertTrue(
            controller.onPointerDown(
                pointerId = 0,
                keyId = "t9:letter:2",
                keyType = KeyType.T9_LETTER,
                keyLabel = "ABC",
                tapCommitText = "2",
                bounds = abcBounds,
                x = 177f,
                y = abcBounds.centerY,
                hitBounds = hitBounds,
            ),
        )
        assertTrue(controller.isKeyHighlighted("t9:letter:2"))
        assertTrue(host.hasPendingTimer(0))

        // Normal touch jitter inside the gap (still within hitBounds) must NOT trigger a flick or cancel.
        controller.onPointerMove(0, 176.5f, abcBounds.centerY + 1f)
        assertNull("jitter inside hitBounds must not open flick bubble", controller.flickBubbleState)
        assertTrue("jitter inside hitBounds keeps pressed highlight", controller.isKeyHighlighted("t9:letter:2"))
        assertTrue("small jitter inside hitBounds keeps long-press armed", host.hasPendingTimer(0))

        // Crossing past hitBounds.left triggers LEFT flick, anchored to visual abcBounds.
        controller.onPointerMove(0, 175f, abcBounds.centerY)
        val bubble = controller.flickBubbleState
        assertNotNull(bubble)
        assertEquals(T9FlickDirection.LEFT, bubble!!.direction)
        assertEquals(abcBounds, bubble.keyBounds)

        // Sliding back into the gap (inside hitBounds) dismisses the flick bubble and commits normal tap on up.
        controller.onPointerMove(0, 177f, abcBounds.centerY)
        assertNull(controller.flickBubbleState)
        assertTrue(controller.isKeyHighlighted("t9:letter:2"))
        assertTrue(controller.onPointerUp(0))
        assertEquals(listOf("TAP:t9:letter:2:2"), host.events)
    }

    @Test
    fun crossPopupCellsShiftInwardForEdgeColumnKeysWithoutCollapsingSideArms() {
        val dirs = T9FlickSpec.directionsFor(KeyType.T9_LETTER, "t9:letter:2")!!
        // First-column key flush against contentLeftPx=0.
        val firstCol = T9CrossPopupCells.compute(
            keyBounds = T9Rect(0f, 100f, 80f, 150f),
            directions = dirs,
            colPitchPx = 86f,
            rowPitchPx = 56f,
            contentLeftPx = 0f,
            contentRightPx = 440f,
        )
        assertEquals(0f, firstCol.left.left, 0.01f)
        assertEquals(86f, firstCol.left.width, 0.01f)
        assertEquals(80f, firstCol.center.width, 0.01f)
        assertEquals(86f, firstCol.right.width, 0.01f)
        assertTrue(firstCol.right.right <= 440f)

        // Last-column key flush against contentRightPx=440.
        val lastCol = T9CrossPopupCells.compute(
            keyBounds = T9Rect(360f, 100f, 440f, 150f),
            directions = dirs,
            colPitchPx = 86f,
            rowPitchPx = 56f,
            contentLeftPx = 0f,
            contentRightPx = 440f,
        )
        assertEquals(440f, lastCol.right.right, 0.01f)
        assertEquals(86f, lastCol.right.width, 0.01f)
        assertEquals(80f, lastCol.center.width, 0.01f)
        assertEquals(86f, lastCol.left.width, 0.01f)
        assertTrue(lastCol.left.left >= 0f)
    }

    @Test
    fun shiftedEdgeColumnCrossPopupIgnoresSubSlopJitterBeforeSelectingSideArm() {
        val host = FakeHost()
        val controller = T9GestureController(host)
        // Edge-column key flush against contentLeftPx (3f) shifts cross popup right so cells.left covers the key.
        val edgeBounds = T9Rect(3f, 100f, 83f, 150f)

        assertTrue(
            controller.onPointerDown(
                pointerId = 0,
                keyId = "t9:letter:2",
                keyType = KeyType.T9_LETTER,
                keyLabel = "ABC",
                tapCommitText = "2",
                bounds = edgeBounds,
                x = 43f,
                y = 125f,
            ),
        )
        host.fireTimer(0)
        assertEquals(T9CrossPopupSelection.CENTER, controller.crossPopupState?.selection)

        // Sub-slop capacitive jitter (< 9.5f) over the shifted left arm keeps CENTER with zero tick.
        controller.onPointerMove(0, 45f, 126f)
        assertEquals(T9CrossPopupSelection.CENTER, controller.crossPopupState?.selection)
        assertEquals(0, host.selectionTickCount)
        assertTrue(controller.onPointerUp(0))
        assertEquals(listOf("TAP:t9:letter:2:2"), host.events)

        // Intentional drag >= moveSlopPx unlocks tracking and selects the cell under the finger.
        host.events.clear()
        assertTrue(
            controller.onPointerDown(
                pointerId = 1,
                keyId = "t9:letter:2",
                keyType = KeyType.T9_LETTER,
                keyLabel = "ABC",
                tapCommitText = "2",
                bounds = edgeBounds,
                x = 43f,
                y = 125f,
            ),
        )
        host.fireTimer(1)
        controller.onPointerMove(1, 30f, 125f) // 13px >= moveSlopPx inside shifted left arm [3, 91]
        assertEquals(T9CrossPopupSelection.LEFT, controller.crossPopupState?.selection)
        assertEquals(1, host.selectionTickCount)
        assertTrue(controller.onPointerUp(1))
        assertEquals(listOf("FLICK:letter:a"), host.events)
    }

    private class FakeHost : T9GestureController.Host {
        override val moveSlopPx: Float = 9.5f
        override val colPitchPx: Float = 88f
        override val rowPitchPx: Float = 55.67f
        override val contentLeftPx: Float = 3f
        override val contentRightPx: Float = 437f
        private val cancelSpec = GestureTuning().t9CrossPopupCancel

        override fun crossPopupCancelThresholds(keyBounds: T9Rect): ResolvedCancelThresholds =
            cancelSpec.resolve(
                landscape = false,
                keyWidthPx = keyBounds.width,
                keyHeightPx = keyBounds.height,
                visualPtPx = 1f,
                contentWidthPx = 440f,
            )

        val events = mutableListOf<String>()
        var crossPopupOpenedCount = 0
        var longPressFeedbackCount = 0
        var selectionTickCount = 0
        private val timers = HashMap<Int, () -> Unit>()

        fun hasPendingTimer(pointerId: Int): Boolean = pointerId in timers

        fun fireTimer(pointerId: Int) {
            val action = timers.remove(pointerId) ?: error("No timer for pointer $pointerId")
            action()
        }

        override fun canOpenCrossPopup(): Boolean = true

        override fun scheduleLongPress(pointerId: Int, delayMs: Long, action: () -> Unit) {
            timers[pointerId] = action
        }

        override fun cancelLongPress(pointerId: Int) {
            timers.remove(pointerId)
        }

        override fun onCrossPopupOpened(pointerId: Int) {
            crossPopupOpenedCount++
        }

        override fun onPressFeedback(type: KeyType) = Unit

        override fun onLongPressOpenFeedback() {
            longPressFeedbackCount++
        }

        override fun onSelectionTickFeedback() {
            selectionTickCount++
        }

        override fun onCommitTap(keyId: String, type: KeyType, commitText: String) {
            events += "TAP:$keyId:$commitText"
        }

        override fun onCommitFlickOption(option: T9FlickOption) {
            val kind = if (option.isLetterToken) "letter" else "punct"
            events += "FLICK:$kind:${option.commitText}"
        }

        override fun invalidate() = Unit
    }
}
