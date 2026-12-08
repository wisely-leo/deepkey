package com.copydeep.deepkey

import android.content.Context
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.copydeep.deepkey.ime.clipboard.ClipboardTab
import com.copydeep.deepkey.keyboard.KeyboardView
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
        override fun onChar(text: String) = Unit

        override fun onDelete(): Boolean = true

        override fun onSpace() = Unit

        override fun onReturn() = Unit

        override fun onLanguageSwitch() = Unit

        override fun onMoveCursor(direction: Int) = Unit

        override fun onSuggestion(index: Int) = Unit

        override fun onCandidate(index: Int) = Unit

        override fun onShiftStateChanged() = Unit

        override fun onClipboardEntry(text: String) {
            pasted += text
        }

        override fun onClipboardFavorite(text: String) {
            favorited += text
            if (text !in favorites && favorites.size < 6) {
                favorites = favorites + text
                view.setClipboardEntries(recent, favorites)
            }
        }

        override fun onClipboardDelete(tab: ClipboardTab, text: String) {
            deleted += tab to text
            when (tab) {
                ClipboardTab.RECENT -> recent = recent.filterNot { it == text }
                ClipboardTab.FAVORITES -> favorites = favorites.filterNot { it == text }
            }
            view.setClipboardEntries(recent, favorites)
        }

        override fun onClipboardMoveFavorite(text: String, delta: Int) {
            moved += text to delta
            val idx = favorites.indexOf(text)
            val target = idx + delta
            if (idx >= 0 && target in favorites.indices) {
                val copy = favorites.toMutableList()
                val item = copy[idx]
                copy[idx] = copy[target]
                copy[target] = item
                favorites = copy
                view.setClipboardEntries(recent, favorites)
            }
        }

        override fun onClipboardClear(tab: ClipboardTab) {
            clearedTabs += tab
            when (tab) {
                ClipboardTab.RECENT -> recent = emptyList()
                ClipboardTab.FAVORITES -> favorites = emptyList()
            }
            view.setClipboardEntries(recent, favorites)
        }

        override fun onClipboardPageClosed() {
            closed++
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
                KeyboardTuning(animation = AnimationTuning(emojiPageSettleMs = 0L)),
            )
        }
    }

    private fun createView(tuning: KeyboardTuning): KeyboardView {
        val keyboard = KeyboardView(context, tuning = tuning)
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
            onMain { view.metrics.emojiPage.totalHeightPx },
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
    fun tabIconsSupportScrubbingAndTrashRequiresConfirmation() {
        val (favTabX, recentTabX, tabY) = onMain {
            val layout = view.clipboardPageLayout!!
            Triple(layout.tabCenterX(0), layout.tabCenterX(1), view.metrics.emojiPage.controlCenterYPx)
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
        val metrics = onMain { view.metrics.emojiPage }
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
                    animation = AnimationTuning(emojiPageSettleMs = 0L),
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
                    animation = AnimationTuning(emojiPageSettleMs = 0L),
                ),
            )
        }
        val bounds = onMain { view.clipboardPageLayout!!.cellBounds(ClipboardTab.RECENT, 0)!! }
        send(0, bounds.centerX, bounds.centerY, MotionEvent.ACTION_DOWN)
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
        send(0, bounds.centerX, bounds.centerY, MotionEvent.ACTION_UP)

        // Item 0 in Recent menu is "View" (below row-0 card).
        val (viewX, viewY) = onMain {
            val placement = com.copydeep.deepkey.keyboard.ClipboardMenuPlacement.compute(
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
        val metrics = onMain { view.metrics.emojiPage }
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
                    animation = AnimationTuning(emojiPageSettleMs = 0L),
                ),
            )
        }
        val bounds = onMain { view.clipboardPageLayout!!.cellBounds(ClipboardTab.RECENT, 0)!! }
        send(0, bounds.centerX, bounds.centerY, MotionEvent.ACTION_DOWN)
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
        send(0, bounds.centerX, bounds.centerY, MotionEvent.ACTION_UP)

        val (viewX, viewY) = onMain {
            val placement = com.copydeep.deepkey.keyboard.ClipboardMenuPlacement.compute(
                cardBounds = bounds,
                row = 0,
                metrics = view.metrics,
                itemCount = 3,
            )
            (placement.left + placement.itemWidth * 0.5f) to (placement.top + placement.height * 0.5f)
        }
        tap(viewX, viewY)
        assertEquals("first copied text", onMain { view.clipboardPage.viewingTextForTest() })

        val metrics = onMain { view.metrics.emojiPage }
        tap(metrics.deleteCenterXPx, metrics.controlCenterYPx)
        assertEquals(listOf("first copied text"), pasted)
        assertEquals("first copied text", onMain { view.clipboardPage.viewingTextForTest() })
        assertTrue(onMain { view.isClipboardPageActive })
    }

    @Test
    fun singleItemDeleteRequiresConfirmationAfterMenuTap() {
        onMain {
            view = createView(
                KeyboardTuning(
                    gestures = GestureTuning(longPressMs = 0L),
                    animation = AnimationTuning(emojiPageSettleMs = 0L),
                ),
            )
        }
        val bounds = onMain { view.clipboardPageLayout!!.cellBounds(ClipboardTab.RECENT, 0)!! }
        send(0, bounds.centerX, bounds.centerY, MotionEvent.ACTION_DOWN)
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
        send(0, bounds.centerX, bounds.centerY, MotionEvent.ACTION_UP)

        // Item 2 in Recent menu is "Delete".
        val (delX, delY) = onMain {
            val placement = com.copydeep.deepkey.keyboard.ClipboardMenuPlacement.compute(
                cardBounds = bounds,
                row = 0,
                metrics = view.metrics,
                itemCount = 3,
            )
            (placement.left + placement.itemWidth * 2.5f) to (placement.top + placement.height * 0.5f)
        }
        tap(delX, delY)
        assertTrue(deleted.isEmpty())
        val metrics = onMain { view.metrics.emojiPage }
        tap(metrics.deleteCenterXPx, metrics.controlCenterYPx)
        assertEquals(listOf(ClipboardTab.RECENT to "first copied text"), deleted)
        assertEquals(2, onMain { view.clipboardPageLayout!!.recentItems.size })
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
