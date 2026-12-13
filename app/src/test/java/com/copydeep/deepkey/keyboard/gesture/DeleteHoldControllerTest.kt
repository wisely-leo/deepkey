package com.copydeep.deepkey.keyboard.gesture

import com.copydeep.deepkey.keyboard.gesture.DeleteHoldController.Action
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeleteHoldControllerTest {

    private val threshold = 50f

    private fun held(): DeleteHoldController {
        val controller = DeleteHoldController()
        controller.begin(
            pointerId = 0,
            left = 100f,
            top = 500f,
            right = 160f,
            bottom = 560f,
            downAtY = 600f,
        )
        assertTrue(controller.reveal())
        return controller
    }

    @Test
    fun aTapNeverPicksAnAction() {
        val controller = DeleteHoldController()
        controller.begin(0, 100f, 500f, 160f, 560f, 600f)
        assertTrue(controller.isActive)
        assertFalse(controller.isBubbleVisible)
        // Sliding before the long press is recognised must not fire anything.
        assertFalse(controller.update(400f, threshold))
        assertEquals(Action.NONE, controller.finish())
        assertFalse(controller.isActive)
    }

    @Test
    fun theBubbleOpensOnlyOncePerPress() {
        val controller = DeleteHoldController()
        controller.begin(0, 100f, 500f, 160f, 560f, 600f)
        assertTrue(controller.reveal())
        assertFalse(controller.reveal())
        assertTrue(controller.isBubbleVisible)
    }

    @Test
    fun theHighlightFollowsTheFinger() {
        val controller = held()
        assertTrue(controller.update(540f, threshold))
        assertEquals(Action.CLEAR_ALL, controller.action)
        assertTrue(controller.update(660f, threshold))
        assertEquals(Action.UNDO_DELETE, controller.action)
        assertTrue(controller.update(640f, threshold))
        assertEquals(Action.NONE, controller.action)
    }

    @Test
    fun releasingOnARowReturnsThatAction() {
        assertEquals(Action.CLEAR_ALL, held().apply { update(500f, threshold) }.finish())
        assertEquals(Action.UNDO_DELETE, held().apply { update(700f, threshold) }.finish())
        assertEquals(Action.NONE, held().finish())
    }

    @Test
    fun aSmallSlideKeepsTheNeutralRow() {
        val controller = held()
        assertFalse(controller.update(560f, threshold))
        assertEquals(Action.NONE, controller.action)
        assertTrue(controller.update(550f, threshold))
        assertEquals(Action.CLEAR_ALL, controller.action)
    }

    @Test
    fun cancelDropsTheHold() {
        val controller = held()
        controller.update(400f, threshold)
        controller.cancel()
        assertFalse(controller.isActive)
        assertFalse(controller.isBubbleVisible)
        assertEquals(Action.NONE, controller.finish())
    }

    @Test
    fun aNewPressReplacesThePointer() {
        val controller = DeleteHoldController()
        controller.begin(0, 100f, 500f, 160f, 560f, 600f)
        controller.begin(3, 200f, 500f, 260f, 560f, 600f)
        assertEquals(3, controller.activePointerId)
    }
}
