package com.copydeep.deepkey.keyboard.emoji

import com.copydeep.deepkey.ime.StoragePaths
import com.copydeep.deepkey.ime.emoji.EmojiCategory
import com.copydeep.deepkey.ime.emoji.EmojiSection
import com.copydeep.deepkey.keyboard.KeyboardMetrics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EmojiPageLayoutTest {

    private fun portraitMetrics() = KeyboardMetrics.compute(
        widthPx = 1272,
        density = 3.5f,
        suggestionBarVisible = true,
        landscape = false,
    ).emojiPage

    private fun landscapeMetrics() = KeyboardMetrics.compute(
        widthPx = 2800,
        density = 3.5f,
        suggestionBarVisible = true,
        landscape = true,
    ).emojiPage

    private fun sampleSections(): List<EmojiSection> = listOf(
        EmojiSection(EmojiCategory.SMILEYS_PEOPLE, (0 until 55).map { "s$it" }),
        EmojiSection(EmojiCategory.ANIMALS_NATURE, (0 until 20).map { "a$it" }),
        EmojiSection(EmojiCategory.FOOD_DRINK, (0 until 15).map { "f$it" }),
        EmojiSection(EmojiCategory.FLAGS, (0 until 45).map { "fl$it" }),
    )

    @Test
    fun columnMajorContinuousLayoutPlacesHistoryFirstAndDefaultsToSmileys() {
        val metrics = portraitMetrics()
        val layout = EmojiPageLayout(
            catalogSections = sampleSections(),
            metrics = metrics,
            history = listOf("h0", "h1", "h2"),
        )
        assertEquals(5, layout.rows)
        assertEquals(9, layout.categories.size)
        assertEquals(EmojiCategory.HISTORY, layout.sections.first().category)
        // History occupies a full viewport width so tapping clock never crowds Smileys.
        assertEquals(metrics.gridWidthPx, layout.sections.first().widthPx, 0.01f)

        val smileys = layout.sectionFor(EmojiCategory.SMILEYS_PEOPLE)!!
        assertEquals(11, smileys.columnCount) // ceil(55 / 5)
        assertEquals(metrics.gridWidthPx + metrics.sectionGapPx, smileys.startXPx, 0.01f)
        assertEquals(smileys.startXPx, layout.defaultScrollPx(), 0.01f)
        assertEquals(EmojiCategory.SMILEYS_PEOPLE, layout.activeCategory(layout.defaultScrollPx()))
        assertEquals(EmojiCategory.HISTORY, layout.activeCategory(0f))
    }

    @Test
    fun hitTestingIsRowMajorForHistoryAndColumnMajorForCatalog() {
        val metrics = portraitMetrics()
        val layout = EmojiPageLayout(
            catalogSections = sampleSections(),
            metrics = metrics,
            history = (0 until 10).map { "h$it" },
        )
        val history = layout.sectionFor(EmojiCategory.HISTORY)!!
        assertTrue(history.rowMajor)
        // Row 0 fills left-to-right across 8 columns (h0..h7); row 1 starts at h8, h9.
        val hit0 = layout.hitTest(0f, layout.cellCenterX(history, 0, 0f), layout.cellCenterY(0))
        assertEquals("h0", hit0?.emoji)
        val hit7 = layout.hitTest(0f, layout.cellCenterX(history, 7, 0f), layout.cellCenterY(0))
        assertEquals("h7", hit7?.emoji)
        val hit8 = layout.hitTest(0f, layout.cellCenterX(history, 0, 0f), layout.cellCenterY(1))
        assertEquals("h8", hit8?.emoji)
        val hit9 = layout.hitTest(0f, layout.cellCenterX(history, 1, 0f), layout.cellCenterY(1))
        assertEquals("h9", hit9?.emoji)
        // Empty cell at (col=2, row=1) returns null.
        assertNull(layout.hitTest(0f, layout.cellCenterX(history, 2, 0f), layout.cellCenterY(1)))

        // At Smileys default scroll, catalog remains column-major: col 0 is s0..s4, col 1 row 0 is s5.
        val smileys = layout.sectionFor(EmojiCategory.SMILEYS_PEOPLE)!!
        val scroll = layout.defaultScrollPx()
        val s0 = layout.hitTest(scroll, layout.cellCenterX(smileys, 0, scroll), layout.cellCenterY(0))
        assertEquals("s0", s0?.emoji)
        val s5 = layout.hitTest(scroll, layout.cellCenterX(smileys, 1, scroll), layout.cellCenterY(0))
        assertEquals("s5", s5?.emoji)

        // Gap between Smileys and Animals produces no hit.
        val gapScroll = smileys.endXPx - metrics.gridWidthPx / 2f
        val gapScreenX = metrics.gridLeftPx + (smileys.endXPx + metrics.sectionGapPx / 2f) - gapScroll
        assertNull(layout.hitTest(gapScroll, gapScreenX, layout.cellCenterY(0)))
    }

    @Test
    fun historyCapsAtOnePageAndFitsSingleViewportInBothOrientations() {
        val sixty = (0 until 60).map { "h$it" }
        val portrait = EmojiPageLayout(sampleSections(), portraitMetrics(), sixty)
        val landscape = EmojiPageLayout(sampleSections(), landscapeMetrics(), sixty)

        val pHistory = portrait.sectionFor(EmojiCategory.HISTORY)!!
        val lHistory = landscape.sectionFor(EmojiCategory.HISTORY)!!
        assertEquals(StoragePaths.EMOJI_HISTORY_MAX_ENTRIES, pHistory.emoji.size)
        assertEquals(StoragePaths.EMOJI_HISTORY_MAX_ENTRIES, lHistory.emoji.size)
        assertEquals(8, pHistory.columnCount)
        assertEquals(13, lHistory.columnCount)
        assertEquals(portrait.metrics.gridWidthPx, pHistory.widthPx, 0.01f)
        assertEquals(landscape.metrics.gridWidthPx, lHistory.widthPx, 0.01f)
    }

    @Test
    fun visibleAnchorPreservesCategoryAndItemAcrossOrientations() {
        val portrait = EmojiPageLayout(sampleSections(), portraitMetrics())
        val landscape = EmojiPageLayout(sampleSections(), landscapeMetrics())

        val animalsStart = portrait.scrollForCategory(EmojiCategory.ANIMALS_NATURE)
        assertTrue(animalsStart > 0f)
        val targetScroll = animalsStart + 2f * portrait.metrics.cellWidthPx
        val (category, firstIndex) = portrait.visibleAnchor(targetScroll)
        assertEquals(EmojiCategory.ANIMALS_NATURE, category)
        assertEquals(10, firstIndex) // 2 columns * 5 rows

        val restoredScroll = landscape.scrollForPosition(category, firstIndex)
        val (restoredCat, restoredIdx) = landscape.visibleAnchor(restoredScroll)
        assertEquals(EmojiCategory.ANIMALS_NATURE, restoredCat)
        // Column-aligned to landscape 4-row columns: index 10 sits in column 2 -> firstIndex 8.
        assertEquals(8, restoredIdx)
    }

    @Test
    fun categoryBarHitTestingMapsAllNineSlotsAccurately() {
        val metrics = portraitMetrics()
        val count = EmojiCategory.entries.size
        for (i in 0 until count) {
            val cx = metrics.categoryCenterX(i, count)
            assertEquals(i, metrics.categoryIndexAt(cx, metrics.controlCenterYPx, count))
            assertEquals(i, metrics.categoryIndexForX(cx, count))
        }
        assertEquals(-1, metrics.categoryIndexAt(metrics.returnCenterXPx, metrics.controlCenterYPx, count))
        assertEquals(-1, metrics.categoryIndexAt(metrics.deleteCenterXPx, metrics.controlCenterYPx, count))
        assertEquals(-1, metrics.categoryIndexAt(metrics.categoryCenterX(0, count), metrics.gridTopPx, count))
        assertNotNull(EmojiCategory.fromUnicodeGroup("Smileys & Emotion"))
        assertEquals(EmojiCategory.SMILEYS_PEOPLE, EmojiCategory.fromUnicodeGroup("People & Body"))
    }
}
