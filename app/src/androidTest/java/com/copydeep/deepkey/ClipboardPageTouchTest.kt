package com.copydeep.deepkey

import android.content.Context
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.copydeep.deepkey.core.model.ClipboardTab
import com.copydeep.deepkey.core.model.FullPageId
import com.copydeep.deepkey.core.spi.GlobalImeEvent
import com.copydeep.deepkey.core.spi.PackKeyEvent
import com.copydeep.deepkey.keyboard.KeyboardView
import com.copydeep.deepkey.keyboard.clipboard.ClipboardPageLayout
import com.copydeep.deepkey.keyboard.tuning.AnimationTuning
import com.copydeep.deepkey.keyboard.tuning.GestureTuning
import com.copydeep.deepkey.keyboard.tuning.KeyboardTuning
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Touch behaviour of the two-page clipboard picker, context menu, and viewer. */
@RunWith(AndroidJUnit4::class)
class ClipboardPageTouchTest {

    private lateinit var context: Context
    private lateinit var view: KeyboardView
    private var width = 0
    private var recent = emptyList<String>()
    private var favorites = emptyList<String>()
    private val pasted = mutableListOf<String>()
    private val favorited = mutableListOf<String>()
    private val deleted = mutableListOf<Pair<ClipboardTab, String>>()
    private val moved = mutableListOf<Pair<String, Int>>()
    private val clearedTabs = mutableListOf<ClipboardTab>()
    private var closed = 0

    private val listener = object : KeyboardView.Listener {
        override fun onPackEvent(event: PackKeyEvent): Boolean = event is PackKeyEvent.Delete

        override fun onGlobalEvent(event: GlobalImeEvent) {
            when (event) {
                is GlobalImeEvent.ClipboardEntrySelected -> pasted += event.text
                is GlobalImeEvent.ClipboardFavorite -> {
                    favorited += event.text
                    if (event.text !in favorites && favorites.size < 6) {
                        favorites = favorites + event.text
                        view.setClipboardEntries(recent, favorites)
                    }
                }
                is GlobalImeEvent.ClipboardDelete -> {
                    deleted += event.tab to event.text
                    when (event.tab) {
                        ClipboardTab.RECENT -> recent = recent.filterNot { it == event.text }
                        ClipboardTab.FAVORITES -> favorites = favorites.filterNot { it == event.text }
                    }
                    view.setClipboardEntries(recent, favorites)
                }
                is GlobalImeEvent.ClipboardMoveFavorite -> {
                    moved += event.text to event.delta
                    val idx = favorites.indexOf(event.text)
                    val target = idx + event.delta
                    if (idx >= 0 && target in favorites.indices) {
                        val copy = favorites.toMutableList()
                        val item = copy[idx]
                        copy[idx] = copy[target]
                        copy[target] = item
                        favorites = copy
                        view.setClipboardEntries(recent, favorites)
                    }
                }
                is GlobalImeEvent.ClipboardClear -> {
                    clearedTabs += event.tab
                    when (event.tab) {
                        ClipboardTab.RECENT -> recent = emptyList()
                        ClipboardTab.FAVORITES -> favorites = emptyList()
                    }
                    view.setClipboardEntries(recent, favorites)
                }
                is GlobalImeEvent.CloseFullPage -> {
                    if (event.pageId == FullPageId.CLIPBOARD) closed++
                }
                else -> Unit
            }
        }
    }

    @Before
    fun setUp() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        width = context.resources.displayMetrics.widthPixels
        recent = listOf("first copied text", "second copied text", "third")
        favorites = listOf("fav one", "fav two")
        onMain {
            view = createView(
                KeyboardTuning(animation = AnimationTuning(clipboardPageSettleMs = 0L)),
            )
        }
    }

    private fun createView(tuning: KeyboardTuning): KeyboardView {
        val keyboard = createTestKeyboardView(context, tuning = tuning)
        keyboard.listener = listener
        keyboard.onEditorInfo(EditorInfo().apply {
            inputType = EditorInfo.TYPE_CLASS_TEXT
        })
        keyboard.setClipboardEntries(recent, favorites)
        keyboard.showClipboardPage()
        keyboard.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        keyboard.layout(0, 0, width, keyboard.measuredHeight)
        return keyboard
    }

    @Test
    fun opensOnRecentTabAndUsesFullPageHeight() {
        assertEquals(ClipboardTab.RECENT, onMain { view.clipboardPage.activeTab })
        assertEquals(
            onMain { view.metrics.fullPage.totalHeightPx },
            onMain { view.measuredHeight },
        )
    }

    @Test
    fun tappingARecordInsertsItsFullTextAndKeepsPageOpen() {
        tapCell(ClipboardTab.RECENT, 0)
        tapCell(ClipboardTab.RECENT, 2)
        assertEquals(listOf("first copied text", "third"), pasted)
        assertTrue(onMain { view.isClipboardPageActive })
    }

    @Test
    fun verticalDragScrollsLongRecentHistoryAndTapPastesScrolledEntry() {
        recent = (0 until ClipboardPageLayout.MAX_ENTRIES).map { "recent $it" }
        onMain {
            view = createView(
                KeyboardTuning(animation = AnimationTuning(clipboardPageSettleMs = 0L)),
            )
        }
        val layout = onMain { view.clipboardPageLayout!! }
        val metrics = onMain { view.metrics.fullPage }
        val x = metrics.gridLeftPx + metrics.gridWidthPx * 0.5f
        val startY = metrics.gridTopPx + metrics.gridHeightPx * 0.85f
        val endY = startY - layout.cellHeightPx * 4f
        send(0, x, startY, MotionEvent.ACTION_DOWN)
        send(0, x, startY - layout.cellHeightPx * 1.5f, MotionEvent.ACTION_MOVE)
        send(0, x, endY, MotionEvent.ACTION_MOVE)
        val draggedScroll = onMain { view.clipboardPage.gridScrollPxForTest() }
        assertTrue("vertical drag should scroll the long history: $draggedScroll", draggedScroll > layout.cellHeightPx * 2f)
        SystemClock.sleep(150L)
        send(0, x, endY, MotionEvent.ACTION_MOVE)
        send(0, x, endY, MotionEvent.ACTION_UP)

        val finalScroll = onMain { view.clipboardPage.gridScrollPxForTest() }
        assertTrue("scroll offset should remain inside the history: $finalScroll", finalScroll > 0f)
        assertTrue(finalScroll <= layout.maxScrollPx(ClipboardTab.RECENT) + 0.01f)
        val probeX = metrics.gridLeftPx + layout.cellWidthPx * 0.5f
        val probeY = metrics.gridTopPx + layout.cellHeightPx * 0.5f
        val expectedIndex = layout.indexAt(ClipboardTab.RECENT, probeX, probeY, finalScroll)
        assertTrue("top-left visible slot should hit a scrolled entry", expectedIndex >= 6)
        tap(probeX, probeY)
        assertEquals(listOf("recent $expectedIndex"), pasted)
    }

    @Test
    fun tabIconsSupportScrubbingAndTrashRequiresConfirmation() {
        val (favTabX, recentTabX, tabY) = onMain {
            val layout = view.clipboardPageLayout!!
            Triple(layout.tabCenterX(0), layout.tabCenterX(1), view.metrics.fullPage.controlCenterYPx)
        }
        // Scrub from Recent tab to Favorites tab in one drag gesture.
        send(0, recentTabX, tabY, MotionEvent.ACTION_DOWN)
        send(0, favTabX, tabY, MotionEvent.ACTION_MOVE)
        assertEquals(ClipboardTab.FAVORITES, onMain { view.clipboardPage.activeTab })
        send(0, favTabX, tabY, MotionEvent.ACTION_UP)

        tapCell(ClipboardTab.FAVORITES, 0)
        assertEquals(listOf("fav one"), pasted)

        // Tapping Trash opens inline bottom-bar confirmation; tapping a card
        // outside Cancel/Confirm neither pastes nor dismisses confirmation.
        val metrics = onMain { view.metrics.fullPage }
        tap(metrics.deleteCenterXPx, metrics.controlCenterYPx)
        assertTrue(clearedTabs.isEmpty())
        val pastedBeforeOutsideTap = pasted.size
        tapCell(ClipboardTab.FAVORITES, 0)
        assertEquals(pastedBeforeOutsideTap, pasted.size)
        assertTrue(clearedTabs.isEmpty())
        // Only tapping Cancel dismisses confirmation while keeping all items.
        tap(metrics.returnCenterXPx, metrics.controlCenterYPx)
        assertTrue(clearedTabs.isEmpty())
        assertEquals(2, onMain { view.clipboardPageLayout!!.favoriteItems.size })

        // Confirming clears only Favorites, keeping Recent untouched.
        tap(metrics.deleteCenterXPx, metrics.controlCenterYPx)
        tap(metrics.deleteCenterXPx, metrics.controlCenterYPx)
        assertEquals(listOf(ClipboardTab.FAVORITES), clearedTabs)
        assertTrue(onMain { view.clipboardPageLayout!!.favoriteItems.isEmpty() })
        assertEquals(3, onMain { view.clipboardPageLayout!!.recentItems.size })

        // Switch back to Recent and confirm clearing Recent.
        tap(recentTabX, tabY)
        assertEquals(ClipboardTab.RECENT, onMain { view.clipboardPage.activeTab })
        tap(metrics.deleteCenterXPx, metrics.controlCenterYPx)
        tap(metrics.deleteCenterXPx, metrics.controlCenterYPx)
        assertEquals(listOf(ClipboardTab.FAVORITES, ClipboardTab.RECENT), clearedTabs)
        assertTrue(onMain { view.clipboardPageLayout!!.recentItems.isEmpty() })
    }

    @Test
    fun longPressLatchesMenuOpenWithNoDefaultSelectionAndOutsideTapDismisses() {
        onMain {
            view = createView(
                KeyboardTuning(
                    gestures = GestureTuning(longPressMs = 0L),
                    animation = AnimationTuning(clipboardPageSettleMs = 0L),
                ),
            )
        }
        val bounds = onMain { view.clipboardPageLayout!!.cellBounds(ClipboardTab.RECENT, 0)!! }
        send(0, bounds.centerX, bounds.centerY, MotionEvent.ACTION_DOWN)
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
        assertTrue(onMain { view.clipboardPage.menuOpenForTest() })

        // Lifting in place keeps the menu open without triggering any action.
        send(0, bounds.centerX, bounds.centerY, MotionEvent.ACTION_UP)
        assertTrue(onMain { view.clipboardPage.menuOpenForTest() })
        assertTrue(pasted.isEmpty())
        assertTrue(deleted.isEmpty())

        // Tapping outside dismisses the menu cleanly without pasting.
        tap(bounds.centerX, bounds.centerY)
        assertFalse(onMain { view.clipboardPage.menuOpenForTest() })
        assertTrue(pasted.isEmpty())
    }

    @Test
    fun recentMenuCanOpenViewerAndReturnToGrid() {
        onMain {
            view = createView(
                KeyboardTuning(
                    gestures = GestureTuning(longPressMs = 0L),
                    animation = AnimationTuning(clipboardPageSettleMs = 0L),
                ),
            )
        }
        val bounds = onMain { view.clipboardPageLayout!!.cellBounds(ClipboardTab.RECENT, 0)!! }
        send(0, bounds.centerX, bounds.centerY, MotionEvent.ACTION_DOWN)
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
        send(0, bounds.centerX, bounds.centerY, MotionEvent.ACTION_UP)

        // Item 0 in Recent menu is "View" (below row-0 card).
        val (viewX, viewY) = onMain {
            val placement = com.copydeep.deepkey.keyboard.clipboard.ClipboardMenuPlacement.compute(
                cardBounds = bounds,
                row = 0,
                metrics = view.metrics,
                itemCount = 3,
            )
            (placement.left + placement.itemWidth * 0.5f) to (placement.top + placement.height * 0.5f)
        }
        tap(viewX, viewY)
        assertEquals("first copied text", onMain { view.clipboardPage.viewingTextForTest() })

        // Return icon closes the viewer back to the clipboard grid (not the letters page).
        val metrics = onMain { view.metrics.fullPage }
        tap(metrics.returnCenterXPx, metrics.controlCenterYPx)
        assertNull(onMain { view.clipboardPage.viewingTextForTest() })
        assertTrue(onMain { view.isClipboardPageActive })
        assertEquals(0, closed)

        // Second Return closes the clipboard page itself.
        tap(metrics.returnCenterXPx, metrics.controlCenterYPx)
        assertEquals(1, closed)
        assertFalse(onMain { view.isClipboardPageActive })
    }

    @Test
    fun viewerPasteButtonCommitsFullTextAndStaysInViewer() {
        onMain {
            view = createView(
                KeyboardTuning(
                    gestures = GestureTuning(longPressMs = 0L),
                    animation = AnimationTuning(clipboardPageSettleMs = 0L),
                ),
            )
        }
        val bounds = onMain { view.clipboardPageLayout!!.cellBounds(ClipboardTab.RECENT, 0)!! }
        send(0, bounds.centerX, bounds.centerY, MotionEvent.ACTION_DOWN)
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
        send(0, bounds.centerX, bounds.centerY, MotionEvent.ACTION_UP)

        val (viewX, viewY) = onMain {
            val placement = com.copydeep.deepkey.keyboard.clipboard.ClipboardMenuPlacement.compute(
                cardBounds = bounds,
                row = 0,
                metrics = view.metrics,
                itemCount = 3,
            )
            (placement.left + placement.itemWidth * 0.5f) to (placement.top + placement.height * 0.5f)
        }
        tap(viewX, viewY)
        assertEquals("first copied text", onMain { view.clipboardPage.viewingTextForTest() })

        val metrics = onMain { view.metrics.fullPage }
        tap(metrics.deleteCenterXPx, metrics.controlCenterYPx)
        assertEquals(listOf("first copied text"), pasted)
        assertEquals("first copied text", onMain { view.clipboardPage.viewingTextForTest() })
        assertTrue(onMain { view.isClipboardPageActive })
    }

    @Test
    fun viewerOverscrollsShortClipAndSpringsBackToZero() {
        onMain {
            view = createView(
                KeyboardTuning(
                    gestures = GestureTuning(longPressMs = 0L),
                    animation = AnimationTuning(clipboardPageSettleMs = 0L),
                ),
            )
        }
        val bounds = onMain { view.clipboardPageLayout!!.cellBounds(ClipboardTab.RECENT, 0)!! }
        send(0, bounds.centerX, bounds.centerY, MotionEvent.ACTION_DOWN)
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
        send(0, bounds.centerX, bounds.centerY, MotionEvent.ACTION_UP)

        val (viewX, viewY) = onMain {
            val placement = com.copydeep.deepkey.keyboard.clipboard.ClipboardMenuPlacement.compute(
                cardBounds = bounds,
                row = 0,
                metrics = view.metrics,
                itemCount = 3,
            )
            (placement.left + placement.itemWidth * 0.5f) to (placement.top + placement.height * 0.5f)
        }
        tap(viewX, viewY)
        assertEquals("first copied text", onMain { view.clipboardPage.viewingTextForTest() })

        val card = onMain { view.clipboardPageLayout!!.viewerCardBounds() }
        val cx = (card.left + card.right) / 2f
        val y0 = card.top + (card.bottom - card.top) * 0.25f
        val y1 = card.top + (card.bottom - card.top) * 0.75f
        send(0, cx, y0, MotionEvent.ACTION_DOWN)
        send(0, cx, y1, MotionEvent.ACTION_MOVE)
        val stretched = onMain { view.clipboardPage.viewerScrollPxForTest() }
        assertTrue("short viewer clip should rubber-band below 0: $stretched", stretched < -5f)

        send(0, cx, y1, MotionEvent.ACTION_UP)
        val deadline = SystemClock.uptimeMillis() + 800L
        while (SystemClock.uptimeMillis() < deadline &&
            kotlin.math.abs(onMain { view.clipboardPage.viewerScrollPxForTest() }) > 1f
        ) {
            SystemClock.sleep(16L)
        }
        assertEquals(0f, onMain { view.clipboardPage.viewerScrollPxForTest() }, 1f)
    }

    @Test
    fun singleItemDeleteRequiresConfirmationAfterMenuTap() {
        onMain {
            view = createView(
                KeyboardTuning(
                    gestures = GestureTuning(longPressMs = 0L),
                    animation = AnimationTuning(clipboardPageSettleMs = 0L),
                ),
            )
        }
        val bounds = onMain { view.clipboardPageLayout!!.cellBounds(ClipboardTab.RECENT, 0)!! }
        send(0, bounds.centerX, bounds.centerY, MotionEvent.ACTION_DOWN)
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
        send(0, bounds.centerX, bounds.centerY, MotionEvent.ACTION_UP)

        // Item 2 in Recent menu is "Delete".
        val (delX, delY) = onMain {
            val placement = com.copydeep.deepkey.keyboard.clipboard.ClipboardMenuPlacement.compute(
                cardBounds = bounds,
                row = 0,
                metrics = view.metrics,
                itemCount = 3,
            )
            (placement.left + placement.itemWidth * 2.5f) to (placement.top + placement.height * 0.5f)
        }
        tap(delX, delY)
        assertTrue(deleted.isEmpty())
        val metrics = onMain { view.metrics.fullPage }
        tap(metrics.deleteCenterXPx, metrics.controlCenterYPx)
        assertEquals(listOf(ClipboardTab.RECENT to "first copied text"), deleted)
        assertEquals(2, onMain { view.clipboardPageLayout!!.recentItems.size })
    }

    @Test
    fun slidingOffBottomBarButtonPermanentlyCancelsPress() {
        val metrics = onMain { view.metrics.fullPage }
        val returnX = metrics.returnCenterXPx
        val returnY = metrics.controlCenterYPx
        // Press Return, slide away, then slide back onto Return and release:
        // permanent slide-off cancellation must not close the clipboard page.
        send(0, returnX, returnY, MotionEvent.ACTION_DOWN)
        send(0, metrics.windowWidthPx * 0.5f, metrics.gridTopPx + 40f, MotionEvent.ACTION_MOVE)
        send(0, returnX, returnY, MotionEvent.ACTION_MOVE)
        send(0, returnX, returnY, MotionEvent.ACTION_UP)
        assertEquals(0, closed)
        assertTrue(onMain { view.isClipboardPageActive })
    }

    private fun tapCell(tab: ClipboardTab, index: Int) {
        val bounds = onMain { view.clipboardPageLayout!!.cellBounds(tab, index)!! }
        tap(bounds.centerX, bounds.centerY)
    }

    private fun tap(x: Float, y: Float) {
        send(0, x, y, MotionEvent.ACTION_DOWN)
        send(0, x, y, MotionEvent.ACTION_UP)
    }

    private fun send(pointerId: Int, x: Float, y: Float, action: Int) {
        val event = MotionEvent.obtain(
            SystemClock.uptimeMillis(),
            SystemClock.uptimeMillis(),
            action,
            1,
            arrayOf(
                MotionEvent.PointerProperties().apply {
                    id = pointerId
                    toolType = MotionEvent.TOOL_TYPE_FINGER
                },
            ),
            arrayOf(
                MotionEvent.PointerCoords().apply {
                    this.x = x
                    this.y = y
                    pressure = 1f
                    size = 1f
                },
            ),
            0,
            0,
            1f,
            1f,
            0,
            0,
            InputDevice.SOURCE_TOUCHSCREEN,
            0,
        )
        onMain { view.onTouchEvent(event) }
        event.recycle()
    }

    private fun <T> onMain(block: () -> T): T {
        var result: Any? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync { result = block() }
        @Suppress("UNCHECKED_CAST")
        return result as T
    }
}
