package com.copydeep.deepkey.keyboard.style

import com.copydeep.deepkey.ime.KeyboardSettingsStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackpadDragModeTest {

    @Test
    fun defaultKeyboardSettingsDisableTrackpadDrag() {
        assertEquals(TrackpadDragMode.NONE, KeyboardSettings().trackpadDragMode)
        assertEquals(TrackpadDragMode.NONE, KeyboardSettings.DEFAULT_TRACKPAD_DRAG_MODE)
    }

    @Test
    fun onlyNoneLeavesDraggingToTheStepController() {
        assertFalse(TrackpadDragMode.NONE.isActive)
        assertTrue(TrackpadDragMode.DIRECT.isActive)
        assertTrue(TrackpadDragMode.PREVIEW.isActive)
    }

    @Test
    fun storedNameParsesAndUnknownFallsBackToDefault() {
        assertEquals(TrackpadDragMode.PREVIEW, KeyboardSettingsStore.parseTrackpadDragMode("PREVIEW"))
        assertEquals(TrackpadDragMode.DIRECT, KeyboardSettingsStore.parseTrackpadDragMode("DIRECT"))
        assertEquals(TrackpadDragMode.NONE, KeyboardSettingsStore.parseTrackpadDragMode("garbage"))
    }
}
