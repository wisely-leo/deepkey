package com.copydeep.deepkey.keyboard.clipboard

import com.copydeep.deepkey.ime.clipboard.ClipboardTab
import com.copydeep.deepkey.keyboard.ClipboardMenuPlacement
import com.copydeep.deepkey.keyboard.KeyboardMetrics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipboardPageLayoutTest {

    private fun keyboardMetrics(landscape: Boolean) = KeyboardMetrics.compute(
        widthPx = if (landscape) 2800 else 1272,
        density = 3.5f,
        suggestionBarVisible = true,
        landscape = landscape,
    )

    private fun metrics(landscape: Boolean) = keyboardMetrics(landscape).emojiPage

    @Test
    fun bothOrientationsUseTwoColumnsOfThreeRowsAcrossBothTabs() {
        for (landscape in listOf(false, true)) {
            val metrics = metrics(landscape)
            val layout = ClipboardPageLayout(
                recentEntries = (0 until 8).map { "recent $it" },
                favoriteEntries = (0 until 8).map { "fav $it" },
                metrics = metrics,
            )
            assertEquals(2, layout.columns)
            assertEquals(6, layout.recentItems.size)
            assertEquals(6, layout.favoriteItems.size)
            assertEquals(metrics.gridWidthPx / 2f, layout.cellWidthPx, 0.01f)
            assertEquals(metrics.gridHeightPx / 3f, layout.cellHeightPx, 0.01f)

            for (tab in ClipboardTab.entries) {
                val centers = (0 until 6).map { layout.cellBounds(tab, it)!! }
                for (index in 0 until 6) {
                    assertEquals(
                        index,
                        layout.indexAt(tab, centers[index].centerX, centers[index].centerY),
                    )
                }
                assertNull(layout.cellBounds(tab, 6))
                assertEquals(-1, layout.indexAt(tab, metrics.gridLeftPx - 1f, centers[0].top))
            }
        }
    }

    @Test
    fun emptySlotsAfterTheLastEntryAreNotHittable() {
        val metrics = metrics(landscape = false)
        val layout = ClipboardPageLayout(
            recentEntries = listOf("only one", "only two"),
            favoriteEntries = listOf("fav one"),
            metrics = metrics,
        )
        val probeX = metrics.gridLeftPx + layout.cellWidthPx * 0.5f
        val probeY = metrics.gridTopPx + layout.cellHeightPx * 1.5f
        assertEquals(-1, layout.indexAt(ClipboardTab.RECENT, probeX, probeY))
        assertEquals(-1, layout.indexAt(ClipboardTab.FAVORITES, probeX, probeY))
    }

    @Test
    fun bottomTabHitTestingDistinguishesFavoritesAndRecent() {
        val metrics = metrics(landscape = false)
        val layout = ClipboardPageLayout(
            recentEntries = listOf("r1"),
            favoriteEntries = listOf("f1"),
            metrics = metrics,
        )
        val favX = layout.tabCenterX(0)
        val recentX = layout.tabCenterX(1)
        assertTrue(favX < recentX)
        assertEquals(0, layout.tabIndexAt(favX, metrics.controlCenterYPx))
        assertEquals(1, layout.tabIndexAt(recentX, metrics.controlCenterYPx))
        assertEquals(0, layout.tabIndexForX(favX - 40f))
        assertEquals(1, layout.tabIndexForX(recentX + 40f))
        assertEquals(-1, layout.tabIndexAt(metrics.returnCenterXPx, metrics.controlCenterYPx))
        assertEquals(-1, layout.tabIndexAt(metrics.deleteCenterXPx, metrics.controlCenterYPx))
        assertEquals(-1, layout.tabIndexAt(favX, metrics.gridTopPx))
    }

    @Test
    fun contextMenuOpensBelowRowZeroAndAboveLaterRowsInsideGridBounds() {
        for (landscape in listOf(false, true)) {
            val km = keyboardMetrics(landscape)
            val layout = ClipboardPageLayout(
                recentEntries = (0 until 6).map { "item $it" },
                metrics = km.emojiPage,
            )
            val row0 = layout.cellBounds(ClipboardTab.RECENT, 0)!!
            val menu0 = ClipboardMenuPlacement.compute(
                cardBounds = row0,
                row = 0,
                metrics = km,
                itemCount = 3,
                areaLeftPx = layout.cardsLeftPx,
                areaRightPx = layout.cardsRightPx,
            )
            assertTrue("row-0 menu should appear below the card", menu0.top >= row0.bottom)
            assertTrue("3-item menu should sit cleanly centered inside its card", menu0.left > row0.left)
            assertTrue(menu0.left + menu0.width < row0.right)
            assertEquals(row0.centerX, menu0.left + menu0.width / 2f, 0.01f)

            val row2 = layout.cellBounds(ClipboardTab.RECENT, 5)!!
            val menu2 = ClipboardMenuPlacement.compute(
                cardBounds = row2,
                row = 2,
                metrics = km,
                itemCount = 4,
                areaLeftPx = layout.cardsLeftPx,
                areaRightPx = layout.cardsRightPx,
            )
            assertTrue("row-2 menu should appear above the card", menu2.top + menu2.height <= row2.top)
            assertTrue(menu2.left >= layout.cardsLeftPx - 0.01f)
            assertTrue(menu2.left + menu2.width <= layout.cardsRightPx + 0.01f)
            if (!landscape) {
                // Portrait 4-item Favorites menu clamps flush to the outer card border.
                assertEquals(layout.cardsRightPx, menu2.left + menu2.width, 0.01f)
                val leftMenu4 = ClipboardMenuPlacement.compute(
                    cardBounds = row0,
                    row = 0,
                    metrics = km,
                    itemCount = 4,
                    areaLeftPx = layout.cardsLeftPx,
                    areaRightPx = layout.cardsRightPx,
                )
                assertEquals(layout.cardsLeftPx, leftMenu4.left, 0.01f)
            }
            assertEquals(0, menu2.indexAt(menu2.left + menu2.itemWidth * 0.5f, menu2.top + menu2.height * 0.5f))
            assertEquals(3, menu2.indexAt(menu2.left + menu2.itemWidth * 3.5f, menu2.top + menu2.height * 0.5f))
            assertEquals(-1, menu2.indexAt(menu2.left - 5f, menu2.top + menu2.height * 0.5f))
        }
    }

    @Test
    fun hasItemsTracksEachTabIndependently() {
        val metrics = metrics(landscape = false)
        val layout = ClipboardPageLayout(
            recentEntries = listOf("r1"),
            favoriteEntries = emptyList(),
            metrics = metrics,
        )
        assertTrue(layout.hasItems(ClipboardTab.RECENT))
        assertFalse(layout.hasItems(ClipboardTab.FAVORITES))
    }

    @Test
    fun displayTruncationDoesNotSplitSurrogatePairs() {
        val metrics = metrics(landscape = false)
        val straddling = "a".repeat(255) + "😀" + "tail"
        val layout = ClipboardPageLayout(
            recentEntries = listOf(straddling),
            metrics = metrics,
        )
        val display = layout.displayText(ClipboardTab.RECENT, 0)
        assertEquals(255, display.length)
        assertFalse(Character.isHighSurrogate(display.last()))
    }

    @Test
    fun boundedSingleLinePreviewHandlesHugeClipsAndWhitespace() {
        val metrics = metrics(landscape = false)
        val leadingSpaces = " \n\t ".repeat(500) + "hello   \n\t  world  "
        val huge = "word ".repeat(13_000) // 65,000 chars
        val layout = ClipboardPageLayout(
            recentEntries = listOf(leadingSpaces, huge),
            metrics = metrics,
        )
        assertEquals("hello world", layout.displayText(ClipboardTab.RECENT, 0))
        val hugePreview = layout.displayText(ClipboardTab.RECENT, 1)
        assertTrue(hugePreview.startsWith("word word "))
        assertTrue(hugePreview.length <= 256)
    }

    @Test
    fun confirmBarButtonsAlignWithLeftAndRightBottomControls() {
        for (landscape in listOf(false, true)) {
            val metrics = metrics(landscape)
            val layout = ClipboardPageLayout(
                recentEntries = listOf("a", "b"),
                metrics = metrics,
            )
            assertEquals(
                ClipboardPageLayout.CONFIRM_BUTTON_CANCEL,
                layout.confirmBarButtonAt(metrics.returnCenterXPx, metrics.controlCenterYPx),
            )
            assertEquals(
                ClipboardPageLayout.CONFIRM_BUTTON_CONFIRM,
                layout.confirmBarButtonAt(metrics.deleteCenterXPx, metrics.controlCenterYPx),
            )
            // Visual edges align pixel-for-pixel with the outer 2x3 card edges.
            val leftCard = layout.cellBounds(ClipboardTab.RECENT, 0)!!
            val rightCard = layout.cellBounds(ClipboardTab.RECENT, 1)!!
            assertEquals(leftCard.left, layout.confirmBarLeftPx, 0.01f)
            assertEquals(rightCard.right, layout.confirmBarRightPx, 0.01f)
            assertEquals(
                ClipboardPageLayout.CONFIRM_BUTTON_CANCEL,
                layout.confirmBarButtonAt(layout.confirmBarLeftPx + 4f, metrics.controlCenterYPx),
            )
            assertEquals(
                ClipboardPageLayout.CONFIRM_BUTTON_CONFIRM,
                layout.confirmBarButtonAt(layout.confirmBarRightPx - 4f, metrics.controlCenterYPx),
            )
            assertEquals(
                -1,
                layout.confirmBarButtonAt(
                    (layout.confirmBarLeftPx + layout.confirmBarRightPx) / 2f,
                    metrics.controlCenterYPx,
                ),
            )
            assertEquals(-1, layout.confirmBarButtonAt(metrics.returnCenterXPx, metrics.gridTopPx + 10f))
            assertEquals(1, layout.indexOfItem(ClipboardTab.RECENT, "b"))
            assertEquals(-1, layout.indexOfItem(ClipboardTab.FAVORITES, "b"))
        }
        // Ultra-narrow split-screen keeps left/right hit zones separated around center.
        val narrow = KeyboardMetrics.compute(
            widthPx = 640,
            density = 3.5f,
            suggestionBarVisible = true,
            landscape = false,
        ).emojiPage
        val narrowLayout = ClipboardPageLayout(recentEntries = listOf("a", "b"), metrics = narrow)
        val narrowCenter = (narrowLayout.confirmBarLeftPx + narrowLayout.confirmBarRightPx) / 2f
        assertEquals(-1, narrowLayout.confirmBarButtonAt(narrowCenter, narrow.controlCenterYPx))
        assertEquals(
            ClipboardPageLayout.CONFIRM_BUTTON_CANCEL,
            narrowLayout.confirmBarButtonAt(narrowLayout.confirmBarLeftPx + 2f, narrow.controlCenterYPx),
        )
        assertEquals(
            ClipboardPageLayout.CONFIRM_BUTTON_CONFIRM,
            narrowLayout.confirmBarButtonAt(narrowLayout.confirmBarRightPx - 2f, narrow.controlCenterYPx),
        )
    }

    @Test
    fun customMaxEntriesCapsBothRecentAndFavorites() {
        val metrics = metrics(landscape = false)
        val layout = ClipboardPageLayout(
            recentEntries = (0 until 6).map { "r$it" },
            favoriteEntries = (0 until 6).map { "f$it" },
            metrics = metrics,
            maxEntries = 4,
        )
        assertEquals(4, layout.recentItems.size)
        assertEquals(4, layout.favoriteItems.size)
        assertNull(layout.cellBounds(ClipboardTab.FAVORITES, 4))
    }
}
