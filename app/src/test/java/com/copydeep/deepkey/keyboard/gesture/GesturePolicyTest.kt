package com.copydeep.deepkey.keyboard.gesture

import com.copydeep.deepkey.keyboard.KeyType
import com.copydeep.deepkey.keyboard.KeyboardMetrics
import com.copydeep.deepkey.keyboard.style.KeyboardEnvironment
import com.copydeep.deepkey.keyboard.tuning.AnimationTuning
import com.copydeep.deepkey.keyboard.tuning.DragCancelDirection
import com.copydeep.deepkey.keyboard.tuning.GestureTuning
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GesturePolicyTest {

    @Test
    fun plainSlideAllowsOnlyCharactersKaomojiAndSpace() {
        assertEquals(
            setOf(KeyType.CHAR, KeyType.KAOMOJI, KeyType.SPACE),
            GesturePolicy.plainSlideAllowed,
        )
        for (type in KeyType.entries) {
            assertEquals(
                "plain slide handling for $type",
                type in GesturePolicy.plainSlideAllowed,
                GesturePolicy.isPlainSlideTarget(type),
            )
        }
    }

    @Test
    fun isolatedActionKeysContainOnlyDeleteReturnAndLanguage() {
        assertEquals(
            setOf(KeyType.DELETE, KeyType.RETURN, KeyType.LANGUAGE),
            GesturePolicy.isolatedActionKeys,
        )
        for (type in KeyType.entries) {
            assertEquals(
                "isolated action handling for $type",
                type in GesturePolicy.isolatedActionKeys,
                GesturePolicy.isIsolatedActionKey(type),
            )
        }
    }

    @Test
    fun planeSwitchExcludesModifiersReturnGlobeAndTheOtherSymbolPage() {
        val excluded = setOf(
            KeyType.DELETE,
            KeyType.RETURN,
            KeyType.LANGUAGE,
            KeyType.SWITCH_SYMBOLS,
        )
        for (type in KeyType.entries) {
            assertEquals(
                "plane switch handling for $type",
                type in excluded,
                GesturePolicy.isPlaneSwitchExcluded(type),
            )
        }
    }

    @Test
    fun planeSwitchStillAllowsCharactersSpaceAndTheOtherPageKeys() {
        assertFalse(GesturePolicy.isPlaneSwitchExcluded(KeyType.CHAR))
        assertFalse(GesturePolicy.isPlaneSwitchExcluded(KeyType.SPACE))
        assertFalse(GesturePolicy.isPlaneSwitchExcluded(KeyType.SWITCH_NUMBERS))
        assertFalse(GesturePolicy.isPlaneSwitchExcluded(KeyType.SWITCH_ALPHA))
    }

    @Test
    fun shiftSlideOnlyProducesCharactersAndSpace() {
        assertEquals(
            setOf(KeyType.CHAR, KeyType.SPACE),
            GesturePolicy.shiftSlideAllowed,
        )
        assertTrue(GesturePolicy.isShiftSlideTarget(KeyType.CHAR))
        assertTrue(GesturePolicy.isShiftSlideTarget(KeyType.SPACE))
        for (type in KeyType.entries - GesturePolicy.shiftSlideAllowed) {
            assertFalse(
                "shift slide must ignore $type",
                GesturePolicy.isShiftSlideTarget(type),
            )
        }
    }

    @Test
    fun movementAndTimingThresholdsStayAtTheMeasuredValues() {
        val tuning = GestureTuning()
        assertEquals(9.5f, tuning.moveSlopPt, 0f)
        assertEquals(DragCancelDirection.DOWN, tuning.accentCancel.direction)
        assertEquals(68f, tuning.accentCancel.portraitPt, 0f)
        assertEquals(44f, tuning.accentCancel.landscapePt, 0f)
        assertEquals(null, tuning.accentCancel.maxContentWidthRatio)
        assertEquals(DragCancelDirection.RIGHT, tuning.languageMenuCancel.direction)
        assertEquals(145f, tuning.languageMenuCancel.portraitPt, 0f)
        assertEquals(150f, tuning.languageMenuCancel.landscapePt, 0f)
        assertEquals(0.55f, tuning.languageMenuCancel.maxContentWidthRatio ?: 0f, 0f)
        assertEquals(320L, tuning.shiftDoubleTapMs)
        assertEquals(400L, tuning.longPressMs)
        assertEquals(8.4f, tuning.portraitTrackpadStepPt, 0f)
        assertEquals(9.3f, tuning.landscapeTrackpadStepPt, 0f)
        assertEquals(0.35f, tuning.emojiOverscrollResistance, 0f)
        val animation = AnimationTuning()
        assertEquals(90L, animation.calloutMinDisplayMs)
        assertEquals(60L, animation.calloutHandoverMinMs)
        assertEquals(60L, animation.keyPressMinHighlightMs)
    }

    @Test
    fun popupDragCancelResolvesFromVisualPtAndStaysDpiImmune() {
        val tuning = GestureTuning()
        val portrait35 = KeyboardMetrics.compute(
            KeyboardEnvironment.synthetic(
                windowWidthPx = 1272,
                density = 3.5f,
                displayWidthPx = 1272,
                displayHeightPx = 2800,
                landscape = false,
            ),
        )
        val portrait30 = KeyboardMetrics.compute(
            KeyboardEnvironment.synthetic(
                windowWidthPx = 1272,
                density = 3.0f,
                displayWidthPx = 1272,
                displayHeightPx = 2800,
                landscape = false,
            ),
        )
        val landscape35 = KeyboardMetrics.compute(
            KeyboardEnvironment.synthetic(
                windowWidthPx = 2800,
                density = 3.5f,
                displayWidthPx = 2800,
                displayHeightPx = 1272,
                landscape = true,
            ),
        )
        val landscape40 = KeyboardMetrics.compute(
            KeyboardEnvironment.synthetic(
                windowWidthPx = 2800,
                density = 4.0f,
                displayWidthPx = 2800,
                displayHeightPx = 1272,
                landscape = true,
            ),
        )

        // Target phone portrait (~56.2dp accent, ~119.8dp globe) & landscape (~37.7dp accent, ~128.6dp globe).
        val pAccentPx = tuning.accentCancel.resolvePx(
            portrait35.appearance.visualPtPx,
            portrait35.contentWidthPx,
            landscape = false,
        )
        assertEquals(56.2f, pAccentPx / 3.5f, 0.15f)
        assertEquals(
            pAccentPx,
            tuning.accentCancel.resolvePx(
                portrait30.appearance.visualPtPx,
                portrait30.contentWidthPx,
                landscape = false,
            ),
            0.01f,
        )

        val lAccentPx = tuning.accentCancel.resolvePx(
            landscape35.appearance.visualPtPx,
            landscape35.contentWidthPx,
            landscape = true,
        )
        assertEquals(37.7f, lAccentPx / 3.5f, 0.15f)
        assertEquals(
            lAccentPx,
            tuning.accentCancel.resolvePx(
                landscape40.appearance.visualPtPx,
                landscape40.contentWidthPx,
                landscape = true,
            ),
            0.01f,
        )

        val pGlobePx = tuning.languageMenuCancel.resolvePx(
            portrait35.appearance.visualPtPx,
            portrait35.contentWidthPx,
            landscape = false,
        )
        assertEquals(119.8f, pGlobePx / 3.5f, 0.15f)
        assertEquals(
            pGlobePx,
            tuning.languageMenuCancel.resolvePx(
                portrait30.appearance.visualPtPx,
                portrait30.contentWidthPx,
                landscape = false,
            ),
            0.01f,
        )

        val lGlobePx = tuning.languageMenuCancel.resolvePx(
            landscape35.appearance.visualPtPx,
            landscape35.contentWidthPx,
            landscape = true,
        )
        assertEquals(128.6f, lGlobePx / 3.5f, 0.15f)
        assertEquals(
            lGlobePx,
            tuning.languageMenuCancel.resolvePx(
                landscape40.appearance.visualPtPx,
                landscape40.contentWidthPx,
                landscape = true,
            ),
            0.01f,
        )
    }

    @Test
    fun horizontalDragCancelCapsInsideUltraNarrowSplitScreen() {
        val tuning = GestureTuning()
        val narrow = KeyboardMetrics.compute(
            KeyboardEnvironment.synthetic(
                windowWidthPx = 360,
                density = 2f,
                displayWidthPx = 1080,
                displayHeightPx = 2400,
                landscape = false,
            ),
        )
        val narrowPx = tuning.languageMenuCancel.resolvePx(
            narrow.appearance.visualPtPx,
            narrow.contentWidthPx,
            landscape = false,
        )
        assertEquals(360f * 0.55f, narrowPx, 0.01f)
    }

    @Test
    fun popupDragCancelRespectsDirectionAndDegenerateThresholds() {
        val tuning = GestureTuning()
        assertFalse(tuning.accentCancel.isTriggered(100f, 100f, 100f, 149.9f, 50f))
        assertTrue(tuning.accentCancel.isTriggered(100f, 100f, 100f, 150f, 50f))
        assertFalse(tuning.accentCancel.isTriggered(100f, 100f, 300f, 100f, 50f))
        assertFalse(tuning.accentCancel.isTriggered(100f, 100f, 100f, 40f, 50f))

        assertFalse(tuning.languageMenuCancel.isTriggered(100f, 100f, 149.9f, 100f, 50f))
        assertTrue(tuning.languageMenuCancel.isTriggered(100f, 100f, 150f, 100f, 50f))
        assertFalse(tuning.languageMenuCancel.isTriggered(100f, 100f, 100f, 300f, 50f))
        assertFalse(tuning.languageMenuCancel.isTriggered(100f, 100f, 40f, 100f, 50f))

        assertFalse(tuning.accentCancel.isTriggered(100f, 100f, 100f, 200f, 0f))
        assertFalse(tuning.languageMenuCancel.isTriggered(100f, 100f, 200f, 100f, Float.NaN))
    }
}
