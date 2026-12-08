package com.copydeep.deepkey.keyboard.layout

/**
 * Selection-background geometry for the expanded Chinese candidate panel.
 *
 * The first row's highlight must match the collapsed candidate row exactly:
 * same height and vertical gaps, only its width follows the panel cell. Later
 * grid rows keep the panel's own measured inset.
 */
object PanelSelectionGeometry {

    /**
     * Vertical inset (top and bottom) for the selection background of [row].
     *
     * Row 0 derives the target highlight height from the collapsed strip
     * (`barHeightPx - 2 * stripInsetPx`) and centers it inside the cell. If
     * the cell is shorter than that target, the inset collapses to zero rather
     * than overflowing the cell.
     */
    fun verticalInsetPx(
        row: Int,
        cellHeightPx: Float,
        barHeightPx: Float,
        stripInsetPx: Float,
        panelInsetPx: Float,
    ): Float {
        if (row != 0) return panelInsetPx
        val targetHeight = (barHeightPx - 2f * stripInsetPx)
            .coerceIn(0f, cellHeightPx)
        return (cellHeightPx - targetHeight) / 2f
    }
}
