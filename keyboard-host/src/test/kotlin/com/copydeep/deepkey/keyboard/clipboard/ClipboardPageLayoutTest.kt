package com.copydeep.deepkey.keyboard.clipboard

import com.copydeep.deepkey.core.model.ClipboardTab
import com.copydeep.deepkey.keyboard.KeyboardMetrics
import com.copydeep.deepkey.keyboard.style.KeyboardEnvironment
import com.copydeep.deepkey.keyboard.theme.CellBounds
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

    private fun metrics(landscape: Boolean) = keyboardMetrics(landscape).fullPage

    @Test
    fun bothOrientationsUseFixedTwoColumnsOfThreeVisibleRowsAcrossBothTabs() {
        for (landscape in listOf(false, true)) {
            val metrics = metrics(landscape)
            val layout = ClipboardPageLayout(
                recentEntries = (0 until 8).map { "recent $it" },
                favoriteEntries = (0 until 8).map { "fav $it" },
                metrics = metrics,
            )
            assertEquals(2, layout.columns)
            assertEquals(8, layout.recentItems.size)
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
                // Flush outer edges hit the outermost cards; outside anchor bounds returns -1.
                assertEquals(0, layout.indexAt(tab, metrics.anchorLeftPx, centers[0].centerY))
                assertEquals(1, layout.indexAt(tab, metrics.anchorRightPx, centers[1].centerY))
                assertEquals(-1, layout.indexAt(tab, metrics.anchorLeftPx - 1f, centers[0].top))
                assertEquals(-1, layout.indexAt(tab, metrics.anchorRightPx + 1f, centers[1].top))
            }
            // Favorites stay a single page; excess favorites are capped at six.
            assertNull(layout.cellBounds(ClipboardTab.FAVORITES, 6))
            // Recent row 3 sits below the viewport at scroll 0 and stays unreachable until scrolled.
            val offscreen = layout.cellBounds(ClipboardTab.RECENT, 6)!!
            assertTrue(offscreen.top >= metrics.gridTopPx + metrics.gridHeightPx)
            assertEquals(
                -1,
                layout.indexAt(ClipboardTab.RECENT, offscreen.centerX, offscreen.centerY),
            )
        }
    }

    @Test
    fun hundredRecentEntriesScrollIntoViewWhileFavoritesNeverScroll() {
        for (landscape in listOf(false, true)) {
            val metrics = metrics(landscape)
            val layout = ClipboardPageLayout(
                recentEntries = (0 until ClipboardPageLayout.MAX_ENTRIES).map { "recent $it" },
                favoriteEntries = (0 until 8).map { "fav $it" },
                metrics = metrics,
            )
            assertEquals(100, layout.recentItems.size)
            assertEquals(50, layout.rowCount(ClipboardTab.RECENT))
            val maxScroll = layout.maxScrollPx(ClipboardTab.RECENT)
            assertEquals((50 - ClipboardPageLayout.VISIBLE_ROWS) * layout.cellHeightPx, maxScroll, 0.01f)
            assertEquals(0f, layout.maxScrollPx(ClipboardTab.FAVORITES), 0.01f)
            assertEquals(0f, layout.clampScroll(ClipboardTab.RECENT, -80f), 0.01f)
            assertEquals(maxScroll, layout.clampScroll(ClipboardTab.RECENT, maxScroll + 80f), 0.01f)

            assertEquals(0, layout.firstVisibleRow(0f))
            assertEquals(0, layout.firstVisibleItem(ClipboardTab.RECENT, 0f))
            assertEquals(6, layout.visibleEndIndex(ClipboardTab.RECENT, 0f))

            // At the bottom, the final row (indices 98/99) is visible and hittable.
            assertEquals(47, layout.firstVisibleRow(maxScroll))
            assertEquals(94, layout.firstVisibleItem(ClipboardTab.RECENT, maxScroll))
            assertEquals(100, layout.visibleEndIndex(ClipboardTab.RECENT, maxScroll))
            val last = layout.cellBounds(ClipboardTab.RECENT, 99, maxScroll)!!
            assertTrue(last.top >= metrics.gridTopPx - 0.01f)
            assertTrue(last.bottom <= metrics.gridTopPx + metrics.gridHeightPx + 0.01f)
            assertEquals(99, layout.indexAt(ClipboardTab.RECENT, last.centerX, last.centerY, maxScroll))
            // The top-row card from scroll 0 is far above the viewport and no longer hittable.
            val scrolledFirst = layout.cellBounds(ClipboardTab.RECENT, 0, maxScroll)!!
            assertEquals(
                -1,
                layout.indexAt(ClipboardTab.RECENT, scrolledFirst.centerX, scrolledFirst.centerY, maxScroll),
            )

            // A mid-list scroll maps visible card centers to their own content indices.
            val midScroll = layout.cellHeightPx * 25.5f
            assertEquals(25, layout.firstVisibleRow(midScroll))
            assertEquals(50, layout.firstVisibleItem(ClipboardTab.RECENT, midScroll))
            assertEquals(58, layout.visibleEndIndex(ClipboardTab.RECENT, midScroll))
            val first = layout.cellBounds(ClipboardTab.RECENT, 50, midScroll)!!
            val yInsideRow = metrics.gridTopPx + layout.cellHeightPx * 0.25f
            assertEquals(50, layout.indexAt(ClipboardTab.RECENT, first.centerX, yInsideRow, midScroll))
            assertEquals(51, layout.indexAt(ClipboardTab.RECENT, layout.cardsRightPx, yInsideRow, midScroll))
            assertEquals(52, layout.indexAt(ClipboardTab.RECENT, first.centerX, yInsideRow + layout.cellHeightPx, midScroll))
        }
    }

    @Test
    fun partialLastRowLeavesTrailingSlotUnhittableWhenScrolled() {
        val metrics = metrics(landscape = false)
        val layout = ClipboardPageLayout(
            recentEntries = (0 until 7).map { "r$it" },
            metrics = metrics,
        )
        assertEquals(4, layout.rowCount(ClipboardTab.RECENT))
        val maxScroll = layout.maxScrollPx(ClipboardTab.RECENT)
        assertEquals(layout.cellHeightPx, maxScroll, 0.01f)
        val lastCard = layout.cellBounds(ClipboardTab.RECENT, 6, maxScroll)!!
        assertEquals(6, layout.indexAt(ClipboardTab.RECENT, lastCard.centerX, lastCard.centerY, maxScroll))
        val trailingSlotX = metrics.gridLeftPx + layout.cellWidthPx * 1.5f
        assertEquals(-1, layout.indexAt(ClipboardTab.RECENT, trailingSlotX, lastCard.centerY, maxScroll))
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
                metrics = km.fullPage,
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
            // Outer edges flush to anchorLeftPx / anchorRightPx; outside anchor returns -1.
            assertEquals(
                ClipboardPageLayout.CONFIRM_BUTTON_CANCEL,
                layout.confirmBarButtonAt(metrics.anchorLeftPx, metrics.controlCenterYPx),
            )
            assertEquals(
                ClipboardPageLayout.CONFIRM_BUTTON_CONFIRM,
                layout.confirmBarButtonAt(metrics.anchorRightPx, metrics.controlCenterYPx),
            )
            assertEquals(-1, layout.confirmBarButtonAt(metrics.anchorLeftPx - 1f, metrics.controlCenterYPx))
            assertEquals(-1, layout.confirmBarButtonAt(metrics.anchorRightPx + 1f, metrics.controlCenterYPx))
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
        ).fullPage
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

    @Test
    fun formatSingleLineNeverReturnsBlankForPathologicalLongGraphemeCluster() {
        val monster = "a" + "\u0301".repeat(300)
        val formatted = ClipboardPageLayout.formatSingleLine(monster)
        assertTrue("preview must remain non-empty", formatted.isNotEmpty())
        assertTrue(formatted.length <= 256)
    }

    @Test
    fun contextMenuClampsAboveButtonNavigationBarExtensionStrip() {
        val env = KeyboardEnvironment.synthetic(
            windowWidthPx = 1272,
            density = 3.5f,
            displayHeightPx = 2800,
            isButtonNavigation = true,
            navigationBarBottomInsetPx = 180,
        )
        val km = KeyboardMetrics.compute(env, suggestionBarVisible = true)
        val bodyBottom = (km.fullPage.totalHeightPx - km.fullPage.bottomExtensionPx).toFloat()
        val syntheticBottomCard = CellBounds(
            left = 40f,
            top = bodyBottom - 40f,
            right = 560f,
            bottom = bodyBottom,
        )
        val menu = ClipboardMenuPlacement.compute(
            cardBounds = syntheticBottomCard,
            row = 0,
            metrics = km,
            itemCount = 3,
        )
        assertTrue(
            "context menu bottom ${menu.top + menu.height} must stay above nav-bar strip $bodyBottom",
            menu.top + menu.height <= bodyBottom + 0.01f,
        )
    }
}
