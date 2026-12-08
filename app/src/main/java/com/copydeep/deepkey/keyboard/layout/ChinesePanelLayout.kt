package com.copydeep.deepkey.keyboard.layout

import com.copydeep.deepkey.ime.GraphemeText
import com.copydeep.deepkey.keyboard.style.PanelMetrics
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
 * Flexible grid for the expanded Chinese candidate panel.
 *
 * Every cell is at least one column wide, and longer words take extra width
 * instead of being squeezed; following candidates wrap to the next row. Row 0
 * is the fixed header (same height as the collapsed strip); rows 1..n scroll
 * vertically under it.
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
) {
    val cells: List<PanelCell>
    val headerCells: List<PanelCell>
    private val rows: List<List<PanelCell>>
    val gridRows: Int
    val gridContentHeightPx: Float
    val maxScrollPx: Float

    /** Pre-truncated labels and their widths, so drawing does not measure text. */
    val displayTexts: List<String>
    val displayTextWidths: FloatArray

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
            gridRows = 0
            gridContentHeightPx = 0f
            maxScrollPx = 0f
            displayTexts = emptyList()
            displayTextWidths = FloatArray(0)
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
            headerCells = grouped.firstOrNull().orEmpty()
            gridRows = row
            gridContentHeightPx = gridRows * rowHeightPx
            maxScrollPx = max(0f, gridContentHeightPx - viewportHeightPx)

            val texts = ArrayList<String>(built.size)
            val widths = FloatArray(built.size)
            for (cell in built) {
                val maxWidth = max(0f, cell.width - 2f * panel.textInsetPx)
                val label = labels[cell.index]
                val measured = measuredWidths[cell.index]
                if (maxWidth <= 0f || measured <= maxWidth) {
                    texts.add(label)
                    widths[cell.index] = measured
                } else {
                    val ellipsis = "…"
                    val available = maxWidth - measurer.measure(ellipsis)
                    val display = if (available <= 0f) {
                        ellipsis
                    } else {
                        var end = measurer.breakText(label, available)
                        end = GraphemeText.floorClusterBoundary(label, end)
                        if (end <= 0) ellipsis else label.substring(0, end) + ellipsis
                    }
                    texts.add(display)
                    widths[cell.index] = measurer.measure(display)
                }
            }
            displayTexts = texts
            displayTextWidths = widths
        }
    }

    /** Cells belonging to [row] (0 = header, 1..[gridRows] = scrollable grid). */
    fun rowCells(row: Int): List<PanelCell> = rows.getOrNull(row).orEmpty()

    fun cellBounds(cell: PanelCell, scrollPx: Float): CellBounds {
        val top = if (cell.row == 0) {
            0f
        } else {
            headerHeightPx + (cell.row - 1) * rowHeightPx - scrollPx
        }
        val height = if (cell.row == 0) headerHeightPx else rowHeightPx
        return CellBounds(cell.left, top, cell.left + cell.width, top + height)
    }

    /** Candidate under ([x], [y]) with the current [scrollPx], or -1. */
    fun indexAt(x: Float, y: Float, scrollPx: Float): Int {
        if (cells.isEmpty() || rowHeightPx <= 0f) return -1

        val row: Int
        val localY: Float
        if (y < headerHeightPx) {
            row = 0
            localY = y
        } else {
            val gridY = y - headerHeightPx + scrollPx
            row = 1 + (gridY / rowHeightPx).toInt()
            localY = gridY
            if (row > gridRows) return -1
        }
        if (localY < 0f) return -1
        return rowCells(row).firstOrNull { cell ->
            x >= cell.left && x <= cell.left + cell.width
        }?.index ?: -1
    }
}
