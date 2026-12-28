package com.copydeep.deepkey.keyboard.candidate

import com.copydeep.deepkey.keyboard.core.HorizontalStripHitTest
import com.copydeep.deepkey.keyboard.style.PanelMetrics
import com.copydeep.deepkey.keyboard.theme.CellBounds
import com.copydeep.deepkey.keyboard.theme.TextMeasurer
import com.copydeep.deepkey.keyboard.theme.ellipsizeText
import kotlin.math.max

/** One candidate cell in the expanded panel's flexible grid. */
data class PanelCell(
    val index: Int,
    val left: Float,
    val width: Float,
    /** 0 = fixed header row; 1..n = scrollable rows below it. */
    val row: Int,
)

/**
 * Flexible grid for Chinese candidate panels:
 * - Expanded candidate panel ([stickyHeader] = `true`): row 0 is the fixed
 *   header (height [headerHeightPx]); rows `1..n` scroll vertically under it.
 * - Landscape T9 inline candidate grid ([stickyHeader] = `false`): every row
 *   (`0..n`) shares [rowHeightPx] and scrolls uniformly together.
 *
 * Every cell is at least one column wide, and longer words take extra width
 * instead of being squeezed; following candidates wrap to the next row.
 */
class ChinesePanelLayout(
    labels: List<String>,
    private val panel: PanelMetrics,
    gridLeftPx: Float,
    gridWidthPx: Float,
    private val headerHeightPx: Float,
    private val rowHeightPx: Float,
    private val viewportHeightPx: Float,
    measurer: TextMeasurer,
    val stickyHeader: Boolean = true,
) {
    val cells: List<PanelCell>
    val headerCells: List<PanelCell>
    private val rows: List<List<PanelCell>>
    /** Total number of populated rows (including row 0). */
    val rowCount: Int
    /** Number of scrollable rows (excludes row 0 when [stickyHeader] is true). */
    val gridRows: Int
    val gridContentHeightPx: Float
    val maxScrollPx: Float

    /** Pre-truncated labels, advance widths, and optical X offsets so drawing does zero text measurement. */
    val displayTexts: List<String>
    val displayTextWidths: FloatArray
    val displayInkOffsets: FloatArray

    init {
        val contentInset = panel.contentInsetPx
        val left = gridLeftPx
        val rowWidth = max(0f, gridWidthPx - 2f * contentInset)
        val gap = panel.itemGapPx
        val columns = panel.columns
        val minCell = if (columns > 0) {
            max(0f, (rowWidth - (columns - 1) * gap) / columns)
        } else {
            0f
        }
        val padding = panel.cellPaddingPx

        if (columns <= 0 || rowWidth <= 0f || minCell <= 0f) {
            cells = emptyList()
            headerCells = emptyList()
            rows = emptyList()
            rowCount = 0
            gridRows = 0
            gridContentHeightPx = 0f
            maxScrollPx = 0f
            displayTexts = emptyList()
            displayTextWidths = FloatArray(0)
            displayInkOffsets = FloatArray(0)
        } else {
            val built = ArrayList<PanelCell>(labels.size)
            val grouped = ArrayList<ArrayList<PanelCell>>()
            val measuredWidths = FloatArray(labels.size)
            var row = 0
            var used = 0f
            for (index in labels.indices) {
                val rawWidth = measurer.measure(labels[index])
                measuredWidths[index] = rawWidth
                val intrinsic = rawWidth + padding
                val width = max(minCell, intrinsic).coerceAtMost(rowWidth)
                var next = if (used <= 0f) width else used + gap + width
                if (used > 0f && next > rowWidth + 0.5f) {
                    row += 1
                    used = 0f
                    next = width
                }
                val x = if (used <= 0f) 0f else used + gap
                val cell = PanelCell(index, left + x, width, row)
                built.add(cell)
                while (grouped.size <= row) grouped.add(ArrayList())
                grouped[row].add(cell)
                used = x + width
            }
            cells = built
            rows = grouped
            rowCount = grouped.size
            headerCells = if (stickyHeader) grouped.firstOrNull().orEmpty() else emptyList()
            gridRows = if (stickyHeader) row else grouped.size
            gridContentHeightPx = gridRows * rowHeightPx
            maxScrollPx = max(0f, gridContentHeightPx - viewportHeightPx)

            val texts = ArrayList<String>(built.size)
            val widths = FloatArray(built.size)
            val inkOffsets = FloatArray(built.size)
            for (cell in built) {
                val maxWidth = max(0f, cell.width - 2f * panel.textInsetPx)
                val label = labels[cell.index]
                val measured = measuredWidths[cell.index]
                val display = ellipsizeText(
                    text = label,
                    maxWidth = maxWidth,
                    measuredWidth = measured,
                    trimEnd = false,
                    measure = measurer::measure,
                    breakText = measurer::breakText,
                )
                val width = if (display === label) measured else measurer.measure(display)
                texts.add(display)
                widths[cell.index] = width
                inkOffsets[cell.index] = measurer.inkCenterOffsetX(display, width)
            }
            displayTexts = texts
            displayTextWidths = widths
            displayInkOffsets = inkOffsets
        }
    }

    /** Cells belonging to [row] (0..[rowCount]-1). */
    fun rowCells(row: Int): List<PanelCell> = rows.getOrNull(row).orEmpty()

    fun cellTop(cell: PanelCell, scrollPx: Float): Float = if (!stickyHeader) {
        cell.row * rowHeightPx - scrollPx
    } else if (cell.row == 0) {
        0f
    } else {
        headerHeightPx + (cell.row - 1) * rowHeightPx - scrollPx
    }

    fun cellHeight(cell: PanelCell): Float =
        if (stickyHeader && cell.row == 0) headerHeightPx else rowHeightPx

    fun cellBounds(cell: PanelCell, scrollPx: Float): CellBounds {
        val top = cellTop(cell, scrollPx)
        return CellBounds(cell.left, top, cell.left + cell.width, top + cellHeight(cell))
    }

    private val viewportLeftPx: Float = max(0f, gridLeftPx - panel.leftInsetPx - panel.contentInsetPx)
    private val viewportRightPx: Float = gridLeftPx - panel.contentInsetPx + gridWidthPx

    /** Candidate under ([x], [y]) with the current [scrollPx], or -1. */
    fun indexAt(x: Float, y: Float, scrollPx: Float): Int {
        if (cells.isEmpty() || rowHeightPx <= 0f) return -1

        val row: Int
        val localY: Float
        if (!stickyHeader) {
            if (y < 0f || y >= viewportHeightPx) return -1
            localY = y + scrollPx
            if (localY < 0f) return -1
            row = (localY / rowHeightPx).toInt()
            if (row >= rowCount) return -1
        } else if (y < 0f || y >= headerHeightPx + viewportHeightPx) {
            return -1
        } else if (y < headerHeightPx) {
            row = 0
            localY = y
        } else {
            val gridY = y - headerHeightPx + scrollPx
            row = 1 + (gridY / rowHeightPx).toInt()
            localY = gridY
            if (row > gridRows) return -1
        }
        if (localY < 0f) return -1
        val items = rowCells(row)
        val localIndex = HorizontalStripHitTest.indexAt(
            x = x,
            viewportLeft = viewportLeftPx,
            viewportRight = viewportRightPx,
            count = items.size,
            trailingBufferPx = panel.itemGapPx * 0.5f,
            itemLeft = { i -> items[i].left },
            itemRight = { i -> items[i].left + items[i].width },
        )
        return if (localIndex >= 0) items[localIndex].index else -1
    }
}
