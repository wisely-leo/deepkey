package com.copydeep.deepkey

import android.content.Context
import android.view.View
import android.view.inputmethod.EditorInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.copydeep.deepkey.ime.clipboard.ClipboardTab
import com.copydeep.deepkey.ime.emoji.EmojiCategory
import com.copydeep.deepkey.keyboard.EmojiPageController
import com.copydeep.deepkey.keyboard.KeyboardPage
import com.copydeep.deepkey.keyboard.KeyboardUiState
import com.copydeep.deepkey.keyboard.KeyboardView
import com.copydeep.deepkey.keyboard.Plane
import com.copydeep.deepkey.keyboard.gesture.ShiftState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Snapshot/restore of the navigation state used across a rotation. */
@RunWith(AndroidJUnit4::class)
class KeyboardUiStateTest {

    private lateinit var context: Context
    private lateinit var view: KeyboardView
    private var width = 0

    @Before
    fun setUp() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        width = context.resources.displayMetrics.widthPixels
        onMain {
            view = KeyboardView(context)
            view.onEditorInfo(editorInfo())
            measure()
        }
    }

    @Test
    fun restoresTheNumbersPlane() {
        val state = onMain {
            view.restoreUiState(KeyboardUiState(Plane.NUMBERS))
            view.snapshotUiState()
        }
        assertEquals(Plane.NUMBERS, state.plane)

        onMain { view.onEditorInfo(editorInfo()) }
        assertEquals(Plane.LETTERS, onMain { view.plane })

        onMain { view.restoreUiState(state) }
        assertEquals(Plane.NUMBERS, onMain { view.plane })
    }

    @Test
    fun restoresTheEmojiPagePosition() {
        val expectedScroll = onMain {
            view.setEmojiData((0 until 200).map { "e$it" })
            view.setEmojiHistory(listOf("h1", "h2"))
            view.showEmojiPage()
            view.emojiPage.restore(
                EmojiPageController.EmojiPageSnapshot(
                    category = EmojiCategory.SMILEYS_PEOPLE,
                    firstIndex = 40,
                ),
            )
            view.emojiPage.scrollPxForTest()
        }
        val state = onMain { view.snapshotUiState() }
        assertEquals(KeyboardPage.EMOJI, state.page)
        assertEquals(EmojiCategory.SMILEYS_PEOPLE, state.emojiCategory)

        onMain {
            view.onEditorInfo(editorInfo())
            view.restoreUiState(state)
        }
        assertTrue(onMain { view.isEmojiPageActive })
        assertEquals(expectedScroll, onMain { view.emojiPage.scrollPxForTest() }, 1f)
    }

    @Test
    fun restoresTheEmojiHistoryPage() {
        onMain {
            view.setEmojiData((0 until 10).map { "e$it" })
            view.setEmojiHistory(listOf("h1", "h2"))
            view.showEmojiPage()
            view.emojiPage.restore(
                EmojiPageController.EmojiPageSnapshot(
                    category = EmojiCategory.HISTORY,
                    firstIndex = 0,
                ),
            )
        }
        val state = onMain { view.snapshotUiState() }
        assertEquals(EmojiCategory.HISTORY, state.emojiCategory)

        onMain {
            view.onEditorInfo(editorInfo())
            view.restoreUiState(state)
        }
        assertEquals(
            EmojiCategory.HISTORY,
            onMain { view.emojiPage.activeCategoryForTest() },
        )
        assertEquals(0f, onMain { view.emojiPage.scrollPxForTest() }, 0.01f)
    }

    @Test
    fun restoresTheClipboardPageWithActiveTabAndFavorites() {
        val recent = listOf("one", "two")
        val favorites = listOf("fav one")
        onMain {
            view.setClipboardEntries(recent, favorites)
            view.showClipboardPage()
            view.clipboardPage.selectTab(ClipboardTab.FAVORITES)
        }
        val state = onMain { view.snapshotUiState() }
        assertEquals(KeyboardPage.CLIPBOARD, state.page)
        assertEquals(ClipboardTab.FAVORITES, state.clipboardTab)

        onMain {
            view.onEditorInfo(editorInfo())
            view.setClipboardEntries(recent, favorites)
            view.restoreUiState(state)
        }
        assertTrue(onMain { view.isClipboardPageActive })
        assertEquals(ClipboardTab.FAVORITES, onMain { view.clipboardPage.activeTabForTest() })
        assertEquals(favorites, onMain { view.clipboardPageLayout!!.favoriteItems })
    }

    @Test
    fun restoresShiftAndKaomojiStrip() {
        val kaomoji = listOf("^_^", "T_T")
        onMain {
            view.restoreShift(ShiftState.CAPS, false)
            view.setKaomojiCandidates(kaomoji)
        }
        val state = onMain { view.snapshotUiState() }
        assertEquals(ShiftState.CAPS, state.shiftState)
        assertTrue(state.kaomojiActive)

        onMain {
            view.onEditorInfo(editorInfo())
            view.restoreUiState(state)
            view.restoreShift(state.shiftState, state.shiftManual)
            view.setKaomojiCandidates(kaomoji)
        }
        assertEquals(ShiftState.CAPS, onMain { view.shiftState })
        assertTrue(onMain { view.isKaomojiActive })
    }

    private fun editorInfo() = EditorInfo().apply {
        inputType = EditorInfo.TYPE_CLASS_TEXT
    }

    private fun measure() {
        view.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        view.layout(0, 0, width, view.measuredHeight)
    }

    private fun <T> onMain(block: () -> T): T {
        var result: Any? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync { result = block() }
        @Suppress("UNCHECKED_CAST")
        return result as T
    }
}
