package com.copydeep.deepkey.keyboard.style

import org.junit.Assert.assertEquals
import org.junit.Test

class AdaptivePolicyBottomInsetTest {

    @Test
    fun gestureNavigationAbsorbsTheInsetIntoTheBottomBlankArea() {
        assertEquals(0, AdaptivePolicy.navigationBarExtensionPx(154, isButtonNavigation = false))
        assertEquals(
            "a blank area taller than the inset is kept",
            231f,
            AdaptivePolicy.resolvedBottomAreaHeightPx(231f, 154, isButtonNavigation = false),
            0.001f,
        )
        assertEquals(
            "a user-shrunk blank area is backstopped by the inset",
            154f,
            AdaptivePolicy.resolvedBottomAreaHeightPx(30f, 154, isButtonNavigation = false),
            0.001f,
        )
        assertEquals(
            0f,
            AdaptivePolicy.resolvedBottomAreaHeightPx(-8f, -4, isButtonNavigation = false),
            0.001f,
        )
    }

    @Test
    fun buttonNavigationAppendsTheStripBelowTheBlankArea() {
        assertEquals(154, AdaptivePolicy.navigationBarExtensionPx(154, isButtonNavigation = true))
        assertEquals(0, AdaptivePolicy.navigationBarExtensionPx(-8, isButtonNavigation = true))
        assertEquals(
            "the compact bottom blank area stays the net gap above the bar",
            30f,
            AdaptivePolicy.resolvedBottomAreaHeightPx(30f, 154, isButtonNavigation = true),
            0.001f,
        )
    }
}
