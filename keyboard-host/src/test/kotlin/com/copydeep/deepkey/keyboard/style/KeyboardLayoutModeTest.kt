package com.copydeep.deepkey.keyboard.style

import com.copydeep.deepkey.keyboard.KeyboardMetrics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyboardLayoutModeTest {
    private val fullscreenSettings = KeyboardSettings(
        keyboardLayoutMode = KeyboardLayoutMode.FULLSCREEN,
    )

    @Test
    fun fullscreenLayoutReservesABottomStripWithoutMovingKeys() {
        val standard = KeyboardMetrics.compute(
            KeyboardEnvironment.synthetic(
                windowWidthPx = 1080,
                density = 3f,
                isButtonNavigation = true,
            ),
            suggestionBarVisible = true,
        )
        val fullscreen = KeyboardMetrics.compute(
            KeyboardEnvironment.synthetic(
                windowWidthPx = 1080,
                density = 3f,
                isButtonNavigation = true,
                settings = fullscreenSettings,
            ),
            suggestionBarVisible = true,
        )
        assertTrue(
            "fullscreen layout must keep room for the bottom accessory icons",
            fullscreen.bottomAreaHeightPx >=
                KeyboardReference.FULLSCREEN_BOTTOM_STRIP_MIN_PT *
                fullscreen.appearance.visualPtPx - 0.5f,
        )
        assertTrue(fullscreen.bottomAreaHeightPx > standard.bottomAreaHeightPx)
        assertEquals(standard.keyAreaTopPx, fullscreen.keyAreaTopPx, 0.01f)
        assertEquals(standard.keyAreaHeightPx, fullscreen.keyAreaHeightPx, 0.01f)
        assertEquals(standard.keyHeightPx, fullscreen.keyHeightPx, 0.01f)
        assertTrue(fullscreen.totalHeightPx > standard.totalHeightPx)
    }

    @Test
    fun landscapeFullscreenLayoutAlsoReservesTheBottomStrip() {
        val standard = KeyboardMetrics.compute(
            KeyboardEnvironment.synthetic(
                windowWidthPx = 2800,
                density = 3.5f,
                landscape = true,
            ),
            suggestionBarVisible = true,
        )
        val fullscreen = KeyboardMetrics.compute(
            KeyboardEnvironment.synthetic(
                windowWidthPx = 2800,
                density = 3.5f,
                landscape = true,
                settings = fullscreenSettings,
            ),
            suggestionBarVisible = true,
        )
        assertTrue(fullscreen.bottomAreaHeightPx > standard.bottomAreaHeightPx)
        assertTrue(
            fullscreen.totalHeightPx <=
                (fullscreen.environment.displayHeightPx *
                    AdaptivePolicy.MAX_LANDSCAPE_KEYBOARD_HEIGHT_RATIO).toInt() + 1,
        )
    }

    @Test
    fun layoutModeCountsAsAnAppearanceChange() {
        val standard = KeyboardSettings.Default
        assertFalse(standard.hasSameAppearance(fullscreenSettings))
        assertFalse(standard.hasCustomizedAppearance(isButtonNavigation = false))
        assertTrue(fullscreenSettings.hasCustomizedAppearance(isButtonNavigation = false))
        assertTrue(fullscreenSettings.hasSameAppearance(fullscreenSettings.copy()))
    }

    @Test
    fun standardLayoutKeepsTheExistingDefaultBottomArea() {
        val standard = KeyboardMetrics.compute(
            KeyboardEnvironment.synthetic(
                windowWidthPx = 1080,
                density = 3f,
                isButtonNavigation = true,
            ),
            suggestionBarVisible = true,
        )
        assertEquals(
            AdaptivePolicy.BUTTON_NAV_PORTRAIT_BOTTOM_AREA_PT * standard.appearance.visualPtPx,
            standard.bottomAreaHeightPx,
            0.5f,
        )
    }
}