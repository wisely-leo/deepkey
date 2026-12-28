package com.copydeep.deepkey.keyboard.gesture

import com.copydeep.deepkey.core.model.KeyType
import com.copydeep.deepkey.keyboard.KeyboardMetrics
import com.copydeep.deepkey.keyboard.style.KeyboardEnvironment
import com.copydeep.deepkey.keyboard.tuning.AnimationTuning
import com.copydeep.deepkey.keyboard.tuning.CancelAnchorUnit
import com.copydeep.deepkey.keyboard.tuning.CancelThreshold
import com.copydeep.deepkey.keyboard.tuning.GestureTuning
import com.copydeep.deepkey.keyboard.tuning.ResolvedCancelThresholds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GesturePolicyTest {

    @Test
    fun plainSlideAllowsOnlyCharactersKaomojiAndSpace() {
        val allowed = setOf(KeyType.CHAR, KeyType.KAOMOJI, KeyType.SPACE)
        for (type in KeyType.entries) {
            assertEquals(
                "plain slide handling for $type",
                type in allowed,
                GesturePolicy.isPlainSlideTarget(type),
            )
        }
    }

    @Test
    fun isolatedActionKeysContainOnlyDeleteReturnAndLanguage() {
        val isolated = setOf(
            KeyType.DELETE,
            KeyType.RETURN,
            KeyType.LANGUAGE,
            KeyType.EMOJI,
            KeyType.HIDE_KEYBOARD,
        )
        for (type in KeyType.entries) {
            assertEquals(
                "isolated action handling for $type",
                type in isolated,
                GesturePolicy.isIsolatedActionKey(type),
            )
        }
    }

    @Test
    fun planeSwitchSlideExcludesModifiersReturnGlobeAndTheOtherSymbolPage() {
        val excluded = setOf(
            KeyType.SHIFT,
            KeyType.DELETE,
            KeyType.RETURN,
            KeyType.LANGUAGE,
            KeyType.EMOJI,
            KeyType.HIDE_KEYBOARD,
            KeyType.SWITCH_SYMBOLS,
            KeyType.T9_MORE,
            KeyType.T9_PINYIN_SELECT,
            KeyType.T9_DELIMITER,
        )
        for (type in KeyType.entries) {
            assertEquals(
                "plane switch slide handling for $type",
                type in excluded,
                GesturePolicy.isPlaneSwitchSlideExcluded(type),
            )
        }
    }

    @Test
    fun planeSwitchSlideStillAllowsCharactersSpaceAndTheOtherPageKeys() {
        assertFalse(GesturePolicy.isPlaneSwitchSlideExcluded(KeyType.CHAR))
        assertFalse(GesturePolicy.isPlaneSwitchSlideExcluded(KeyType.T9_LETTER))
        assertFalse(GesturePolicy.isPlaneSwitchSlideExcluded(KeyType.T9_PUNCT_CYCLE))
        assertFalse(GesturePolicy.isPlaneSwitchSlideExcluded(KeyType.SPACE))
        assertFalse(GesturePolicy.isPlaneSwitchSlideExcluded(KeyType.SWITCH_NUMBERS))
        assertFalse(GesturePolicy.isPlaneSwitchSlideExcluded(KeyType.SWITCH_ALPHA))
    }

    @Test
    fun planeSwitchChordBlocksNestedSwitchesAndGatesStripExpandAndPinyinBarByMode() {
        val chordBlocked = setOf(
            KeyType.SWITCH_NUMBERS,
            KeyType.SWITCH_SYMBOLS,
            KeyType.SWITCH_ALPHA,
            KeyType.T9_MORE,
            KeyType.LANGUAGE,
            KeyType.EMOJI,
            KeyType.HIDE_KEYBOARD,
        )
        for (type in KeyType.entries) {
            assertEquals(
                "plane switch chord blocking for $type",
                type in chordBlocked,
                GesturePolicy.isPlaneSwitchChordBlocked(type),
            )
        }

        // Candidate strip & pinyin bar: enabled normally and in PENDING/CHORD, blocked in SLIDE.
        assertTrue(GesturePolicy.allowsCandidateStrip(null))
        assertTrue(GesturePolicy.allowsCandidateStrip(PlaneSwitchController.Mode.PENDING))
        assertTrue(GesturePolicy.allowsCandidateStrip(PlaneSwitchController.Mode.CHORD))
        assertFalse(GesturePolicy.allowsCandidateStrip(PlaneSwitchController.Mode.SLIDE))

        assertTrue(GesturePolicy.allowsAuxiliaryBar(null))
        assertTrue(GesturePolicy.allowsAuxiliaryBar(PlaneSwitchController.Mode.PENDING))
        assertTrue(GesturePolicy.allowsAuxiliaryBar(PlaneSwitchController.Mode.CHORD))
        assertFalse(GesturePolicy.allowsAuxiliaryBar(PlaneSwitchController.Mode.SLIDE))

        // Candidate panel expand chevron: enabled normally, disabled in all temporary plane-switch modes.
        assertTrue(GesturePolicy.allowsCandidatePanelExpand(null))
        assertFalse(GesturePolicy.allowsCandidatePanelExpand(PlaneSwitchController.Mode.PENDING))
        assertFalse(GesturePolicy.allowsCandidatePanelExpand(PlaneSwitchController.Mode.SLIDE))
        assertFalse(GesturePolicy.allowsCandidatePanelExpand(PlaneSwitchController.Mode.CHORD))
    }

    @Test
    fun shiftSlideOnlyProducesCharactersAndSpace() {
        val allowed = setOf(KeyType.CHAR, KeyType.SPACE)
        assertTrue(GesturePolicy.isShiftSlideTarget(KeyType.CHAR))
        assertTrue(GesturePolicy.isShiftSlideTarget(KeyType.SPACE))
        for (type in KeyType.entries - allowed) {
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
        assertEquals(CancelThreshold(1.12f, CancelAnchorUnit.KEY_HEIGHT), tuning.accentCancel.portrait.down)
        assertEquals(CancelThreshold(0.95f, CancelAnchorUnit.KEY_HEIGHT), tuning.accentCancel.landscape.down)
        assertEquals(null, tuning.accentCancel.portrait.right)
        assertEquals(null, tuning.accentCancel.portrait.maxContentWidthRatio)

        assertEquals(CancelThreshold(50f, CancelAnchorUnit.VISUAL_PT), tuning.languageMenuCancel.portrait.right)
        assertEquals(CancelThreshold(70f, CancelAnchorUnit.VISUAL_PT), tuning.languageMenuCancel.landscape.right)
        assertEquals(0.25f, tuning.languageMenuCancel.portrait.maxContentWidthRatio ?: 0f, 0f)
        assertEquals(0.25f, tuning.languageMenuCancel.landscape.maxContentWidthRatio ?: 0f, 0f)

        assertEquals(CancelThreshold(0.45f, CancelAnchorUnit.KEY_WIDTH), tuning.t9CrossPopupCancel.portrait.left)
        assertEquals(CancelThreshold(0.45f, CancelAnchorUnit.KEY_WIDTH), tuning.t9CrossPopupCancel.portrait.right)
        assertEquals(CancelThreshold(0.65f, CancelAnchorUnit.KEY_HEIGHT), tuning.t9CrossPopupCancel.portrait.up)
        assertEquals(CancelThreshold(0.65f, CancelAnchorUnit.KEY_HEIGHT), tuning.t9CrossPopupCancel.portrait.down)
        assertEquals(CancelThreshold(0.45f, CancelAnchorUnit.KEY_WIDTH), tuning.t9CrossPopupCancel.landscape.left)
        assertEquals(CancelThreshold(0.80f, CancelAnchorUnit.KEY_HEIGHT), tuning.t9CrossPopupCancel.landscape.up)

        assertEquals(320L, tuning.shiftDoubleTapMs)
        assertEquals(400L, tuning.longPressMs)
        assertEquals(7.8f, tuning.portraitTrackpadStepPt, 0f)
        assertEquals(8.6f, tuning.landscapeTrackpadStepPt, 0f)
        assertEquals(0.35f, tuning.clipboardOverscrollResistance, 0f)
        assertEquals(0.55f, tuning.scrollOverscrollResistance, 0f)
        assertEquals(0.25f, tuning.scrollDragOverscrollFraction, 0f)
        assertEquals(0.14f, tuning.scrollFlingOverscrollFraction, 0f)
        val animation = AnimationTuning()
        assertEquals(180L, animation.quickTypeFadeMs)
        assertEquals(120L, animation.quickTypeTypingFadeMs)
        assertEquals(90L, animation.calloutMinDisplayMs)
        assertEquals(60L, animation.calloutHandoverMinMs)
        assertEquals(60L, animation.keyPressMinHighlightMs)
    }

    @Test
    fun popupDragCancelResolvesFromAnchorUnitsAndStaysDpiImmune() {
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

        // Accent bar: portrait 1.12 * keyHeight (~50.4pt past key.bottom < rowPitch 56pt),
        // landscape 0.95 * keyHeight (~31.0pt past key.bottom < rowPitch 40pt).
        val pAccent = tuning.accentCancel.resolve(
            landscape = false,
            keyWidthPx = 109f,
            keyHeightPx = portrait35.keyHeightPx,
            visualPtPx = portrait35.appearance.visualPtPx,
            contentWidthPx = portrait35.contentWidthPx,
        )
        assertEquals(portrait35.keyHeightPx * 1.12f, pAccent.downPx!!, 0.01f)
        assertTrue("portrait accent overflow fits comfortably inside rowPitch below Row 2", pAccent.downPx!! < portrait35.rowPitchPx)
        assertEquals(
            pAccent.downPx!!,
            tuning.accentCancel.resolve(
                landscape = false,
                keyWidthPx = 109f,
                keyHeightPx = portrait30.keyHeightPx,
                visualPtPx = portrait30.appearance.visualPtPx,
                contentWidthPx = portrait30.contentWidthPx,
            ).downPx!!,
            0.01f,
        )

        val lAccent = tuning.accentCancel.resolve(
            landscape = true,
            keyWidthPx = 200f,
            keyHeightPx = landscape35.keyHeightPx,
            visualPtPx = landscape35.appearance.visualPtPx,
            contentWidthPx = landscape35.contentWidthPx,
        )
        assertEquals(landscape35.keyHeightPx * 0.95f, lAccent.downPx!!, 0.01f)
        assertTrue("landscape accent overflow fits comfortably inside rowPitch below Row 2", lAccent.downPx!! < landscape35.rowPitchPx)
        assertEquals(
            lAccent.downPx!!,
            tuning.accentCancel.resolve(
                landscape = true,
                keyWidthPx = 200f,
                keyHeightPx = landscape40.keyHeightPx,
                visualPtPx = landscape40.appearance.visualPtPx,
                contentWidthPx = landscape40.contentWidthPx,
            ).downPx!!,
            0.01f,
        )

        // Globe menu: DPI-immune right overflow past menu.right.
        val pGlobe = tuning.languageMenuCancel.resolve(
            landscape = false,
            keyWidthPx = 140f,
            keyHeightPx = portrait35.keyHeightPx,
            visualPtPx = portrait35.appearance.visualPtPx,
            contentWidthPx = portrait35.contentWidthPx,
        )
        assertEquals(50f * portrait35.appearance.visualPtPx, pGlobe.rightPx!!, 0.01f)
        assertEquals(
            pGlobe.rightPx!!,
            tuning.languageMenuCancel.resolve(
                landscape = false,
                keyWidthPx = 140f,
                keyHeightPx = portrait30.keyHeightPx,
                visualPtPx = portrait30.appearance.visualPtPx,
                contentWidthPx = portrait30.contentWidthPx,
            ).rightPx!!,
            0.01f,
        )

        val lGlobe = tuning.languageMenuCancel.resolve(
            landscape = true,
            keyWidthPx = 200f,
            keyHeightPx = landscape35.keyHeightPx,
            visualPtPx = landscape35.appearance.visualPtPx,
            contentWidthPx = landscape35.contentWidthPx,
        )
        assertEquals(70f * landscape35.appearance.visualPtPx, lGlobe.rightPx!!, 0.01f)
        assertEquals(
            lGlobe.rightPx!!,
            tuning.languageMenuCancel.resolve(
                landscape = true,
                keyWidthPx = 200f,
                keyHeightPx = landscape40.keyHeightPx,
                visualPtPx = landscape40.appearance.visualPtPx,
                contentWidthPx = landscape40.contentWidthPx,
            ).rightPx!!,
            0.01f,
        )
    }

    @Test
    fun horizontalDragCancelCapsInsideUltraNarrowSplitScreen() {
        val tuning = GestureTuning()
        val narrow = KeyboardMetrics.compute(
            KeyboardEnvironment.synthetic(
                windowWidthPx = 280,
                density = 2f,
                displayWidthPx = 1080,
                displayHeightPx = 2400,
                landscape = false,
            ),
        )
        val narrowRight = tuning.languageMenuCancel.resolve(
            landscape = false,
            keyWidthPx = 60f,
            keyHeightPx = narrow.keyHeightPx,
            visualPtPx = narrow.appearance.visualPtPx,
            contentWidthPx = narrow.contentWidthPx,
        ).rightPx!!
        assertTrue(narrowRight <= 280f * 0.25f + 0.01f)
        // When visualPtPx * rightPt exceeds 25% of contentWidthPx, cap strictly at 25%.
        val cappedRight = tuning.languageMenuCancel.resolve(
            landscape = false,
            keyWidthPx = 60f,
            keyHeightPx = 68f,
            visualPtPx = 2f,
            contentWidthPx = 280f,
        ).rightPx!!
        assertEquals(280f * 0.25f, cappedRight, 0.01f)
    }

    @Test
    fun resolvedCancelThresholdsRespectDirectionEllipseAndDegenerateLimits() {
        val downOnly = ResolvedCancelThresholds(downPx = 50f)
        assertFalse(downOnly.isExceeded(overflowDown = 49.9f))
        assertTrue(downOnly.isExceeded(overflowDown = 50f))
        assertFalse(downOnly.isExceeded(overflowRight = 300f))
        assertFalse(downOnly.isExceeded(overflowUp = 300f))

        val rightOnly = ResolvedCancelThresholds(rightPx = 50f)
        assertFalse(rightOnly.isExceeded(overflowRight = 49.9f))
        assertTrue(rightOnly.isExceeded(overflowRight = 50f))
        assertFalse(rightOnly.isExceeded(overflowDown = 300f))

        // 2D ellipse: horizontal limit 40px, vertical limit 30px -> diagonal (30, 20) -> (0.75^2 + 0.67^2 = 1.007 >= 1).
        val fourWay = ResolvedCancelThresholds(leftPx = 40f, rightPx = 40f, upPx = 30f, downPx = 30f)
        assertFalse(fourWay.isExceeded(overflowRight = 25f, overflowDown = 15f))
        assertTrue(fourWay.isExceeded(overflowRight = 30f, overflowDown = 20f))

        assertFalse(ResolvedCancelThresholds(downPx = 0f).isExceeded(overflowDown = 200f))
        assertFalse(ResolvedCancelThresholds(rightPx = Float.NaN).isExceeded(overflowRight = 200f))
    }
}
