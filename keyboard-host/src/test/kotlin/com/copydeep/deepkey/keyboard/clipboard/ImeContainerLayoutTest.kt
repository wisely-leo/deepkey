package com.copydeep.deepkey.keyboard.clipboard

import android.view.View.MeasureSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ImeContainerLayoutTest {

    @Test
    fun unspecifiedAndGenerousAtMostPreserveFullHeaderAndKeyboard() {
        val unspecified = ImeContainerLayout.resolveHeight(
            desiredHeaderPx = 120,
            keyboardHeightPx = 800,
            heightMode = MeasureSpec.UNSPECIFIED,
            heightSpecSize = 0,
        )
        assertEquals(ImeContainerLayout.ResolvedHeight(920, 120, 800), unspecified)

        val generous = ImeContainerLayout.resolveHeight(
            desiredHeaderPx = 120,
            keyboardHeightPx = 800,
            heightMode = MeasureSpec.AT_MOST,
            heightSpecSize = 1500,
        )
        assertEquals(ImeContainerLayout.ResolvedHeight(920, 120, 800), generous)
    }

    @Test
    fun constrainedHeightShrinksHeaderBeforeKeyboardAndNeverProducesNegativeKeyboardHeight() {
        // Slightly tight window shrinks optional header band while keeping full keyboard height.
        val tightHeader = ImeContainerLayout.resolveHeight(
            desiredHeaderPx = 120,
            keyboardHeightPx = 800,
            heightMode = MeasureSpec.AT_MOST,
            heightSpecSize = 850,
        )
        assertEquals(ImeContainerLayout.ResolvedHeight(850, 50, 800), tightHeader)

        // Extremely tight window (< headerHeightPx) drops header to 0 and keeps keyboard height >= 0.
        val tiny = ImeContainerLayout.resolveHeight(
            desiredHeaderPx = 120,
            keyboardHeightPx = 800,
            heightMode = MeasureSpec.EXACTLY,
            heightSpecSize = 80,
        )
        assertEquals(ImeContainerLayout.ResolvedHeight(80, 0, 80), tiny)
        assertTrue(tiny.headerHeightPx <= tiny.totalHeightPx)
        assertTrue(tiny.keyboardHeightPx >= 0)
    }
}
