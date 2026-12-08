package com.copydeep.deepkey

import android.content.Context
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.copydeep.deepkey.ime.emoji.EmojiCategory
import com.copydeep.deepkey.ime.emoji.EmojiData
import com.copydeep.deepkey.ime.emoji.EmojiSection
import com.copydeep.deepkey.keyboard.KeyboardView
import com.copydeep.deepkey.keyboard.tuning.AnimationTuning
import com.copydeep.deepkey.keyboard.tuning.KeyboardTuning
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Touch behaviour of the continuous-scroll full-page emoji picker. */
@RunWith(AndroidJUnit4::class)
class EmojiPageTouchTest {

    private lateinit var context: Context
    private lateinit var view: KeyboardView
    private val committed = mutableListOf<String>()
    private var closed = 0

    private val listener = object : KeyboardView.Listener {
        override fun onChar(text: String) {
            committed += text
        }

        override fun onDelete(): Boolean = true

        override fun onSpace() = Unit

        override fun onReturn() = Unit

        override fun onEmoji(text: String) {
            committed += text
        }

        override fun onEmojiPageClosed() {
            closed++
        }

        override fun onLanguageSwitch() = Unit

        override fun onMoveCursor(direction: Int) = Unit

        override fun onSuggestion(index: Int) = Unit

        override fun onCandidate(index: Int) = Unit

        override fun onShiftStateChanged() = Unit
    }

    private fun sampleEmojiData(): EmojiData = EmojiData(
        listOf(
            EmojiSection(EmojiCategory.SMILEYS_PEOPLE, (0 until 60).map { "s$it" }),
            EmojiSection(EmojiCategory.ANIMALS_NATURE, (0 until 50).map { "a$it" }),
            EmojiSection(EmojiCategory.FOOD_DRINK, (0 until 50).map { "f$it" }),
            EmojiSection(EmojiCategory.ACTIVITIES, (0 until 50).map { "ac$it" }),
            EmojiSection(EmojiCategory.TRAVEL_PLACES, (0 until 50).map { "t$it" }),
            EmojiSection(EmojiCategory.OBJECTS, (0 until 50).map { "o$it" }),
            EmojiSection(EmojiCategory.SYMBOLS, (0 until 50).map { "sy$it" }),
            EmojiSection(EmojiCategory.FLAGS, (0 until 50).map { "fl$it" }),
        ),
    )

    @Before
    fun setUp() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        val width = context.resources.displayMetrics.widthPixels
        onMain {
            val tuning = KeyboardTuning(
                animation = AnimationTuning(emojiPageSettleMs = 0L),
            )
            val keyboard = KeyboardView(context, tuning = tuning)
            keyboard.listener = listener
            keyboard.setEmojiData(sampleEmojiData())
            keyboard.setEmojiHistory(listOf("h0", "h1"))
            keyboard.onEditorInfo(EditorInfo().apply {
                inputType = EditorInfo.TYPE_CLASS_TEXT
            })
            keyboard.showEmojiPage()
            keyboard.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
            )
            keyboard.layout(0, 0, width, keyboard.measuredHeight)
            view = keyboard
        }
    }

    @Test
    fun emojiPageUsesItsOwnHeight() {
        assertEquals(
            onMain { view.metrics.emojiPage.totalHeightPx },
            onMain { view.measuredHeight },
        )
    }

    @Test
    fun tappingAnEmojiCommitsIt() {
        val (x, y) = onMain {
            val layout = view.emojiPageLayout!!
            val smileys = layout.sectionFor(EmojiCategory.SMILEYS_PEOPLE)!!
            val scroll = view.emojiPage.scrollPx
            layout.cellCenterX(smileys, 0, scroll) to layout.cellCenterY(0)
        }
        tap(x, y)
        assertEquals(listOf("s0"), committed)
        assertTrue(onMain { view.isEmojiPageActive })
    }

    @Test
    fun draggingLeftScrollsContinuouslyForward() {
        val startScroll = onMain { view.emojiPage.scrollPx }
        val y = onMain { view.emojiPageLayout!!.cellCenterY(1) }
        val width = onMain { view.width.toFloat() }
        val x0 = width * 0.8f
        val x1 = width * 0.3f
        send(0, x0, y, MotionEvent.ACTION_DOWN)
        send(0, x0 - 150f, y, MotionEvent.ACTION_MOVE)
        send(0, x1, y, MotionEvent.ACTION_MOVE)
        send(0, x1, y, MotionEvent.ACTION_UP)
        assertTrue(onMain { view.emojiPage.scrollPx > startScroll })
    }

    @Test
    fun tappingCategoryIconJumpsDirectlyToCategory() {
        val (x, y) = onMain {
            val metrics = view.metrics.emojiPage
            val count = EmojiCategory.entries.size
            val foodIndex = EmojiCategory.entries.indexOf(EmojiCategory.FOOD_DRINK)
            metrics.categoryCenterX(foodIndex, count) to metrics.controlCenterYPx
        }
        tap(x, y)
        assertEquals(EmojiCategory.FOOD_DRINK, onMain { view.emojiPage.activeCategory() })
        val expectedScroll = onMain {
            view.emojiPageLayout!!.scrollForCategory(EmojiCategory.FOOD_DRINK)
        }
        assertEquals(expectedScroll, onMain { view.emojiPage.scrollPx }, 0.5f)
    }

    @Test
    fun scrubbingCategoryBarSwitchesCategoriesAndStillCommitsNextTap() {
        val (startX, endX, y) = onMain {
            val metrics = view.metrics.emojiPage
            val count = EmojiCategory.entries.size
            val animalsIndex = EmojiCategory.entries.indexOf(EmojiCategory.ANIMALS_NATURE)
            val flagsIndex = EmojiCategory.entries.indexOf(EmojiCategory.FLAGS)
            Triple(
                metrics.categoryCenterX(animalsIndex, count),
                metrics.categoryCenterX(flagsIndex, count),
                metrics.controlCenterYPx,
            )
        }
        send(0, startX, y, MotionEvent.ACTION_DOWN)
        send(0, endX, y, MotionEvent.ACTION_MOVE)
        send(0, endX, y, MotionEvent.ACTION_UP)
        assertEquals(EmojiCategory.FLAGS, onMain { view.emojiPage.activeCategory() })

        val (cellX, cellY) = onMain {
            val layout = view.emojiPageLayout!!
            val flags = layout.sectionFor(EmojiCategory.FLAGS)!!
            layout.cellCenterX(flags, 0, view.emojiPage.scrollPx) to layout.cellCenterY(0)
        }
        tap(cellX, cellY)
        assertEquals(listOf("fl0"), committed)
    }

    @Test
    fun clockIconOpensHistoryAndDefersReorderWhileViewingHistory() {
        val (clockX, clockY) = onMain {
            val metrics = view.metrics.emojiPage
            metrics.categoryCenterX(0, EmojiCategory.entries.size) to metrics.controlCenterYPx
        }
        tap(clockX, clockY)
        assertEquals(EmojiCategory.HISTORY, onMain { view.emojiPage.activeCategory() })
        assertEquals(0f, onMain { view.emojiPage.scrollPx }, 0.01f)

        // Updating history order while inside History keeps the visible order stable.
        onMain { view.setEmojiHistory(listOf("h1", "h0")) }
        assertEquals(
            listOf("h0", "h1"),
            onMain { view.emojiPageLayout!!.sectionFor(EmojiCategory.HISTORY)!!.emoji },
        )

        // Leaving History applies the deferred order.
        val (smileysX, smileysY) = onMain {
            val metrics = view.metrics.emojiPage
            metrics.categoryCenterX(1, EmojiCategory.entries.size) to metrics.controlCenterYPx
        }
        tap(smileysX, smileysY)
        assertEquals(
            listOf("h1", "h0"),
            onMain { view.emojiPageLayout!!.sectionFor(EmojiCategory.HISTORY)!!.emoji },
        )
    }

    @Test
    fun returnIconClosesThePage() {
        val metrics = onMain { view.metrics.emojiPage }
        tap(metrics.returnCenterXPx, metrics.controlCenterYPx)
        assertEquals(1, closed)
        assertFalse(onMain { view.isEmojiPageActive })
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
