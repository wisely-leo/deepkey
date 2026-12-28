package com.copydeep.deepkey.packs.zht9

import com.copydeep.deepkey.keyboard.KeyboardMetrics
import com.copydeep.deepkey.keyboard.candidate.ChinesePanelLayout
import com.copydeep.deepkey.keyboard.theme.TextMeasurer
import com.copydeep.deepkey.keyboard.style.KeyboardEnvironment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class T9LandscapePanelTest {

    private val fixedMeasurer = object : TextMeasurer {
        // Each CJK char ~ 60px, ASCII ~ 30px (approx PLQ110 landscape @ 3.5 density).
        override fun measure(text: String): Float = text.length * 58f
        override fun breakText(text: String, maxWidth: Float): Int =
            (maxWidth / 58f).toInt().coerceIn(0, text.length)
    }

    @Test
    fun nonStickyChinesePanelLayoutScrollsRowZeroUniformly() {
        val env = KeyboardEnvironment.synthetic(
            windowWidthPx = 2800,
            density = 3.5f,
            displayWidthPx = 2800,
            displayHeightPx = 1272,
            landscape = true,
        )
        val metrics = KeyboardMetrics.compute(env, suggestionBarVisible = false)
        val t9 = T9Metrics.computeLandscape(env, metrics)
        val panel = t9.landscapePanel!!
        val panelSpec = metrics.panel.copy(
            rowHeightPx = panel.rowHeightPx,
            columns = T9Metrics.LANDSCAPE_PANEL_CANDIDATE_COLUMNS,
            leftInsetPx = 0f,
            contentInsetPx = 0f,
            itemGapPx = 0f,
            cellPaddingPx = panel.candidateCellPaddingPx,
            textInsetPx = panel.candidateTextInsetPx,
        )
        // 25 single-char candidates -> 5 rows of 5 cells inside 241pt grid.
        val labels = (0 until 25).map { "字" }
        val layout = ChinesePanelLayout(
            labels = labels,
            panel = panelSpec,
            gridLeftPx = panel.leftPx,
            gridWidthPx = panel.candidateWidthPx,
            headerHeightPx = panel.rowHeightPx,
            rowHeightPx = panel.rowHeightPx,
            viewportHeightPx = panel.heightPx,
            measurer = fixedMeasurer,
            stickyHeader = false,
        )

        assertTrue(layout.headerCells.isEmpty())
        assertEquals(5, layout.rowCount)
        assertEquals(5, layout.gridRows)
        assertEquals(5, layout.rowCells(0).size)
        assertEquals(panel.rowHeightPx, layout.maxScrollPx, 0.5f)

        // At scroll 0, row 0 sits at y = 0 and index 0 is hit-tested cleanly.
        assertEquals(0f, layout.cellTop(layout.cells[0], scrollPx = 0f), 0.01f)
        assertEquals(0, layout.indexAt(panel.leftPx + 20f, 20f, scrollPx = 0f))

        // Scrolling by 1 full row moves row 0 off-screen and puts row 1 (index 5) at top.
        assertEquals(-panel.rowHeightPx, layout.cellTop(layout.cells[0], scrollPx = panel.rowHeightPx), 0.01f)
        assertEquals(5, layout.indexAt(panel.leftPx + 20f, 20f, scrollPx = panel.rowHeightPx))
    }

    @Test
    fun verticalPinyinColumnHitTestAndAutoScrollKeepSelectionVisible() {
        val env = KeyboardEnvironment.synthetic(
            windowWidthPx = 2800,
            density = 3.5f,
            displayWidthPx = 2800,
            displayHeightPx = 1272,
            landscape = true,
        )
        val metrics = KeyboardMetrics.compute(env, suggestionBarVisible = false)
        val panel = T9Metrics.computeLandscape(env, metrics).landscapePanel!!
        val rowH = panel.rowHeightPx

        // 7 options -> 3 rows scrollable below the 4 visible rows.
        assertEquals(3f * rowH, T9LandscapePanelController.maxPinyinScrollPx(7, rowH, panel.heightPx), 0.5f)
        assertEquals(0, T9LandscapePanelController.pinyinIndexAt(panel.topPx + rowH * 0.5f, panel, 7, 0f))
        assertEquals(3, T9LandscapePanelController.pinyinIndexAt(panel.topPx + rowH * 3.5f, panel, 7, 0f))

        // Cycling to index 5 scrolls down so index 5 sits at the bottom visible slot.
        val scrolled = T9LandscapePanelController.scrollPinyinToEnsureVisible(
            index = 5,
            optionCount = 7,
            rowHeightPx = rowH,
            viewportHeightPx = panel.heightPx,
            currentScrollPx = 0f,
        )
        assertEquals(2f * rowH, scrolled, 0.5f)
        assertEquals(5, T9LandscapePanelController.pinyinIndexAt(panel.topPx + rowH * 3.5f, panel, 7, scrolled))

        // Wrapping back to index 0 scrolls back to top.
        val wrapped = T9LandscapePanelController.scrollPinyinToEnsureVisible(
            index = 0,
            optionCount = 7,
            rowHeightPx = rowH,
            viewportHeightPx = panel.heightPx,
            currentScrollPx = scrolled,
        )
        assertEquals(0f, wrapped, 0.01f)

        // Points above topPx or at/below bottomPx must never hit off-screen rows.
        assertEquals(-1, T9LandscapePanelController.pinyinIndexAt(panel.topPx - 1f, panel, 7, scrolled))
        assertEquals(-1, T9LandscapePanelController.pinyinIndexAt(panel.bottomPx, panel, 7, 0f))
        assertEquals(-1, T9LandscapePanelController.pinyinIndexAt(panel.bottomPx + rowH * 0.5f, panel, 7, 0f))
    }
}
