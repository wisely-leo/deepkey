package com.copydeep.deepkey.keyboard.layout

import org.junit.Assert.assertEquals
import org.junit.Test

class PanelSelectionGeometryTest {

    @Test
    fun firstRowKeepsTheCollapsedHighlightHeight() {
        // Portrait: 53pt bar and 8pt strip inset at the ratio scale.
        val inset = PanelSelectionGeometry.verticalInsetPx(
            row = 0,
            cellHeightPx = 153.218f,
            barHeightPx = 153.218f,
            stripInsetPx = 23.127f,
            panelInsetPx = 16.45f,
        )

        assertEquals(23.127f, inset, 0.001f)
        assertEquals(106.964f, 153.218f - 2f * inset, 0.01f)
    }

    @Test
    fun landscapeFirstRowUsesTheStripInset() {
        // 37.7dp bar and 5.8dp strip inset on the target.
        val inset = PanelSelectionGeometry.verticalInsetPx(
            row = 0,
            cellHeightPx = 131.95f,
            barHeightPx = 131.95f,
            stripInsetPx = 20.30f,
            panelInsetPx = 16.45f,
        )

        assertEquals(20.30f, inset, 0.001f)
        assertEquals(91.35f, 131.95f - 2f * inset, 0.01f)
    }

    @Test
    fun laterRowsKeepThePanelInset() {
        assertEquals(
            16.45f,
            PanelSelectionGeometry.verticalInsetPx(
                row = 1,
                cellHeightPx = 131.95f,
                barHeightPx = 131.95f,
                stripInsetPx = 20.30f,
                panelInsetPx = 16.45f,
            ),
            0.001f,
        )
    }

    @Test
    fun shortFirstRowClampsInsteadOfOverflowing() {
        assertEquals(
            0f,
            PanelSelectionGeometry.verticalInsetPx(
                row = 0,
                cellHeightPx = 50f,
                barHeightPx = 131.95f,
                stripInsetPx = 20.30f,
                panelInsetPx = 16.45f,
            ),
            0.001f,
        )
    }
}
