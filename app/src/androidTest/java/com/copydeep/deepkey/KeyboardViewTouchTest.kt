package com.copydeep.deepkey

import android.content.Context
import android.graphics.RectF
import android.os.SystemClock
import android.text.InputType
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.copydeep.deepkey.keyboard.AccentRows
import com.copydeep.deepkey.keyboard.InputMode
import com.copydeep.deepkey.keyboard.KeySpec
import com.copydeep.deepkey.keyboard.KeyType
import com.copydeep.deepkey.keyboard.KeyboardLayout
import com.copydeep.deepkey.keyboard.KeyboardMetrics
import com.copydeep.deepkey.keyboard.KeyboardView
import com.copydeep.deepkey.keyboard.LanguageMenuGeometry
import com.copydeep.deepkey.keyboard.Plane
import com.copydeep.deepkey.keyboard.gesture.ShiftState
import com.copydeep.deepkey.keyboard.style.KeyboardSettings
import com.copydeep.deepkey.keyboard.tuning.KeyboardTuning
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Touch-state regressions for [KeyboardView]. These drive MotionEvents directly
 * because the multi-finger ownership rules cannot be exercised through
 * `adb shell input` (it injects single-pointer gestures only).
 */
@RunWith(AndroidJUnit4::class)
class KeyboardViewTouchTest {

    private lateinit var context: Context
    private lateinit var view: KeyboardView
    private lateinit var metrics: KeyboardMetrics

    private val committed = mutableListOf<String>()
    private val accentCommitted = mutableListOf<String>()
    private var spaceCount = 0
    private var deleteCount = 0
    private var returnCount = 0
    private val cursorMoves = mutableListOf<Int>()
    private val suggestionClicks = mutableListOf<Int>()
    private val candidateClicks = mutableListOf<Int>()
    private var shiftChanges = 0
    private var languageSwitches = 0
    private var emojiSelections = 0
    private var clipboardSelections = 0
    private var hideSelections = 0
    private var kaomojiOpened = 0
    private val kaomojiSelections = mutableListOf<String>()
    private val events = mutableListOf<MotionEvent>()

    private val listener = object : KeyboardView.Listener {
        override fun onChar(text: String) {
            committed += text
        }

        override fun onAccentChar(text: String) {
            accentCommitted += text
        }

        override fun onDelete(): Boolean {
            deleteCount++
            return true
        }

        override fun onSpace() {
            spaceCount++
        }

        override fun onReturn() {
            returnCount++
        }

        override fun onLanguageSwitch() {
            languageSwitches++
        }
        override fun onEmojiMenuSelected() {
            emojiSelections++
        }
        override fun onClipboardMenuSelected() {
            clipboardSelections++
        }
        override fun onHideKeyboardMenuSelected() {
            hideSelections++
        }

        override fun onKaomoji() {
            kaomojiOpened++
            view.setKaomojiCandidates(listOf("(^_^)", "(T_T)"))
        }

        override fun onKaomojiSelected(text: String) {
            kaomojiSelections += text
        }
        override fun onMoveCursor(direction: Int) {
            cursorMoves += direction
        }

        override fun onSuggestion(index: Int) {
            suggestionClicks += index
        }

        override fun onCandidate(index: Int) {
            candidateClicks += index
        }

        override fun onShiftStateChanged() {
            shiftChanges++
        }
    }

    @Before
    fun setUp() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        val width = context.resources.displayMetrics.widthPixels
        metrics = KeyboardMetrics.compute(width, context.resources.displayMetrics.density)
        onMain {
            val keyboard = KeyboardView(context)
            keyboard.listener = this.listener
            keyboard.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
            )
            keyboard.layout(0, 0, width, keyboard.measuredHeight)
            view = keyboard
        }
    }

    @Test
    fun tapInHorizontalGapSelectsNearestKey() {
        // Slightly inside the gap between q (ends at 41.8pt) and w (starts at 47.8pt).
        val gap = Point(43.8f * metrics.scaleX, rowCenterY(0))
        send(0, gap, MotionEvent.ACTION_DOWN)
        send(0, gap, MotionEvent.ACTION_UP)

        assertEquals(listOf("q"), committed)
    }

    @Test
    fun tapInRowGapSelectsNearestRow() {
        // 2pt above the second row, horizontally over the 'a' key.
        val gap = Point(44.8f * metrics.scaleX, rowTopY(1) - 2f * metrics.scaleY)
        send(0, gap, MotionEvent.ACTION_DOWN)
        send(0, gap, MotionEvent.ACTION_UP)

        assertEquals(listOf("a"), committed)
    }

    @Test
    fun everyPointInKeyAreaResolvesToAKey() {
        val bottom = metrics.keyAreaTopPx + metrics.keyAreaHeightPx
        val step = 40f
        var y = metrics.keyAreaTopPx
        while (y <= bottom) {
            var x = 0f
            while (x <= metrics.widthPx) {
                val hit = onMain { view.findKeyForTest(x, y) }
                assertTrue("dead zone at ($x, $y)", hit != null)
                x += step
            }
            y += step
        }
        // Top padding is not part of the key grid.
        assertTrue(
            "top padding must not resolve to a key",
            onMain { view.findKeyForTest(20f, metrics.keyAreaTopPx - 1f) } == null,
        )
        // The bottom accessory area is not part of the key grid.
        assertTrue(
            "accessory area must not resolve to a key",
            onMain { view.findKeyForTest(20f, bottom + 10f) } == null,
        )
    }

    @Test
    fun slideToAnotherKeyCommitsTheKeyUnderTheFinger() {
        val a = keyCenter("letter:a")
        val s = keyCenter("letter:s")

        send(0, a, MotionEvent.ACTION_DOWN)
        send(0, s, MotionEvent.ACTION_MOVE)
        send(0, s, MotionEvent.ACTION_UP)

        assertEquals(listOf("s"), committed)
    }

    @Test
    fun slideIntoGapCommitsNearestKey() {
        val a = keyCenter("letter:a")
        // Slightly inside the gap between s (ends at 107.5pt) and d (starts at 113.5pt).
        val gap = Point(109.5f * metrics.scaleX, rowCenterY(1))

        send(0, a, MotionEvent.ACTION_DOWN)
        send(0, gap, MotionEvent.ACTION_MOVE)
        send(0, gap, MotionEvent.ACTION_UP)

        assertEquals(listOf("s"), committed)
    }

    @Test
    fun rapidTapAfterLongPressDeletesOneCharacterPerTap() {
        val delete = keyCenter("delete")

        send(0, delete, MotionEvent.ACTION_DOWN)
        SystemClock.sleep(700)
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
        send(0, delete, MotionEvent.ACTION_UP)

        val afterLongPress = deleteCount
        assertTrue("long press did not repeat", afterLongPress > 1)

        send(0, delete, MotionEvent.ACTION_DOWN)
        send(0, delete, MotionEvent.ACTION_UP)
        assertEquals(afterLongPress + 1, deleteCount)

        // The second tap is still down when the first tap's 500ms starter would
        // fire; a leaked starter used to begin repeating in the middle of it.
        SystemClock.sleep(200)
        send(0, delete, MotionEvent.ACTION_DOWN)
        SystemClock.sleep(450)
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
        send(0, delete, MotionEvent.ACTION_UP)
        SystemClock.sleep(100)
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()

        assertEquals(
            "a quick tap must delete exactly one character",
            afterLongPress + 2,
            deleteCount,
        )
    }

    @Test
    fun tapDeletesOnPressDownOnly() {
        val delete = keyCenter("delete")

        send(0, delete, MotionEvent.ACTION_DOWN)
        assertEquals("the press should delete one character", 1, deleteCount)
        send(0, delete, MotionEvent.ACTION_UP)
        assertEquals("releasing must not delete again", 1, deleteCount)
    }

    @Test
    fun repeatRateResetsForEachLongPress() {
        val delete = keyCenter("delete")

        val first = pressAndHold(delete, 2200)
        val second = pressAndHold(delete, 2200)

        // A 2.2s hold deletes about 43 characters with the slow/fast cadence.
        // Real-device Handler scheduling can drift by a few ticks, so assert
        // the slow-phase range and a loose cross-press delta instead of exact
        // counts; the precise cadence is covered by DeleteRepeatControllerTest.
        assertTrue("first long press count out of range: $first", first in 35..50)
        assertTrue("second long press count out of range: $second", second in 35..50)
        assertTrue(
            "second long press drifted too far ($first vs $second)",
            kotlin.math.abs(first - second) <= 5,
        )
    }

    private fun pressAndHold(point: Point, durationMs: Long): Int {
        val before = deleteCount
        send(0, point, MotionEvent.ACTION_DOWN)
        SystemClock.sleep(durationMs)
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
        send(0, point, MotionEvent.ACTION_UP)
        return deleteCount - before
    }

    @Test
    fun tapLetterCommitsChar() {
        val q = keyCenter("letter:q")
        send(0, q, MotionEvent.ACTION_DOWN)
        send(0, q, MotionEvent.ACTION_UP)

        assertEquals(
            "tap did not hit a key (width=${metrics.widthPx}, y=${q.y})",
            listOf("q"),
            committed,
        )
    }

    @Test
    fun suggestionBarTapCallsListenerWithoutTyping() {
        onMain {
            view.setSuggestionBarVisible(true)
            view.measure(
                View.MeasureSpec.makeMeasureSpec(metrics.widthPx, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
            )
            view.layout(0, 0, metrics.widthPx, view.measuredHeight)
            view.setSuggestions(listOf("I", "The", "I'm"))
        }
        val barMetrics = onMain {
            KeyboardMetrics.compute(metrics.widthPx, metrics.density, true)
        }
        val cell = Point(barMetrics.widthPx * 0.5f, barMetrics.suggestionBarHeightPx / 2f)

        send(0, cell, MotionEvent.ACTION_DOWN)
        send(0, cell, MotionEvent.ACTION_UP)

        assertEquals(listOf(1), suggestionClicks)
        assertTrue("suggestion tap typed text: $committed", committed.isEmpty())
    }

    @Test
    fun chineseCandidateTapCallsCandidateListener() {
        val bar = showChineseCandidates(listOf("你好", "你", "呢"))
        val cell = chineseCellRect(0, bar.suggestionBarHeightPx)
        val point = Point(cell.centerX(), cell.centerY())

        send(0, point, MotionEvent.ACTION_DOWN)
        send(0, point, MotionEvent.ACTION_UP)

        assertEquals(listOf(0), candidateClicks)
        assertTrue("candidate tap used the QuickType callback", suggestionClicks.isEmpty())
        assertTrue("candidate tap typed text: $committed", committed.isEmpty())
    }

    @Test
    fun chineseCandidateStripScrollsAndSelectsTheVisibleCell() {
        val labels = listOf(
            "你好", "你们", "我们", "他们", "什么", "为什么",
            "对不起", "没关系", "中国", "学习", "朋友", "世界",
        )
        val bar = showChineseCandidates(labels)
        val y = bar.suggestionBarHeightPx / 2f
        val first = chineseCellRect(0, bar.suggestionBarHeightPx)

        send(0, Point(first.centerX(), y), MotionEvent.ACTION_DOWN)
        send(0, Point(first.centerX() - 400f, y), MotionEvent.ACTION_MOVE)
        send(0, Point(first.centerX() - 400f, y), MotionEvent.ACTION_UP)
        assertTrue("scrolling produced a candidate click", candidateClicks.isEmpty())

        val target = (0 until labels.size).firstOrNull {
            chineseCellRect(it, bar.suggestionBarHeightPx).centerX() in
                0f..chineseViewportWidth()
        }
        assertTrue("no candidate cell is visible after scrolling", target != null)
        val cell = chineseCellRect(target!!, bar.suggestionBarHeightPx)
        send(0, Point(cell.centerX(), cell.centerY()), MotionEvent.ACTION_DOWN)
        send(0, Point(cell.centerX(), cell.centerY()), MotionEvent.ACTION_UP)

        assertEquals(listOf(target), candidateClicks)
    }

    @Test
    fun chineseChevronExpandsAndCollapses() {
        val bar = showChineseCandidates(
            listOf("你", "好", "吗", "呢", "吧", "啊", "嗯", "哦"),
        )
        val x = metrics.widthPx -
            metrics.strip.expandWidthPx / 2f
        val collapsedY = bar.suggestionBarHeightPx / 2f

        send(0, Point(x, collapsedY), MotionEvent.ACTION_DOWN)
        send(0, Point(x, collapsedY), MotionEvent.ACTION_UP)

        assertTrue(onMain { view.isChinesePanelExpanded() })
        assertTrue("chevron produced a candidate click", candidateClicks.isEmpty())

        val expandedY = bar.suggestionBarHeightPx / 2f
        send(0, Point(x, expandedY), MotionEvent.ACTION_DOWN)
        send(0, Point(x, expandedY), MotionEvent.ACTION_UP)

        SystemClock.sleep(250)
        waitForPanelCollapse()
        assertFalse(onMain { view.isChinesePanelExpanded() })
        assertTrue("collapse produced a candidate click", candidateClicks.isEmpty())
    }

    @Test
    fun chineseChevronDragDownExpandsPanel() {
        val bar = showChineseCandidates(
            listOf("你", "好", "吗", "呢", "吧", "啊", "嗯", "哦"),
        )
        val x = metrics.widthPx -
            metrics.strip.expandWidthPx / 2f
        val y = bar.suggestionBarHeightPx / 2f

        send(0, Point(x, y), MotionEvent.ACTION_DOWN)
        send(0, Point(x, y + metrics.density * 20f), MotionEvent.ACTION_MOVE)
        send(0, Point(x, y + metrics.density * 20f), MotionEvent.ACTION_UP)

        assertTrue(onMain { view.isChinesePanelExpanded() })
        assertTrue("chevron drag produced a candidate click", candidateClicks.isEmpty())
    }

    @Test
    fun chineseExpandedPanelTapCommitsTheCellAndCollapses() {
        val labels = (0 until 20).map { "候$it" }
        val bar = showChineseCandidates(labels)
        expandChinesePanel(bar)

        val index = 8
        val point = panelCellCenter(index)

        send(0, point, MotionEvent.ACTION_DOWN)
        send(0, point, MotionEvent.ACTION_UP)

        assertEquals(listOf(index), candidateClicks)
        assertFalse(onMain { view.isChinesePanelExpanded() })
        assertTrue("panel tap typed text: $committed", committed.isEmpty())
    }

    @Test
    fun chineseExpandedPanelScrollDoesNotSelect() {
        val bar = showChineseCandidates((0 until 40).map { "候$it" })
        expandChinesePanel(bar)

        val headerBefore = onMain { view.chinesePanelCellRectForTest(0) }
        val rowHeight = bar.panel.rowHeightPx
        val point = panelCellCenter(8)
        send(0, point, MotionEvent.ACTION_DOWN)
        send(0, Point(point.x, point.y - rowHeight * 1.5f), MotionEvent.ACTION_MOVE)
        send(0, Point(point.x, point.y - rowHeight * 1.5f), MotionEvent.ACTION_UP)

        assertTrue("scrolling selected a candidate", candidateClicks.isEmpty())
        assertTrue(onMain { view.isChinesePanelExpanded() })
        val headerAfter = onMain { view.chinesePanelCellRectForTest(0) }
        assertTrue("header moved while the grid scrolled", headerBefore != null)
        assertEquals(headerBefore!!.top, headerAfter!!.top, 0.5f)
        assertEquals(headerBefore.left, headerAfter.left, 0.5f)
    }

    @Test
    fun chineseExpandedPanelHeaderTapCommitsFirstCandidate() {
        val bar = showChineseCandidates((0 until 20).map { "候$it" })
        expandChinesePanel(bar)

        val point = panelCellCenter(0)
        send(0, point, MotionEvent.ACTION_DOWN)
        send(0, point, MotionEvent.ACTION_UP)

        assertEquals(listOf(0), candidateClicks)
        assertFalse(onMain { view.isChinesePanelExpanded() })
    }

    @Test
    fun chineseExpandedPanelHorizontalDragDoesNotSelect() {
        val bar = showChineseCandidates((0 until 40).map { "候$it" })
        expandChinesePanel(bar)

        val point = panelCellCenter(8)
        send(0, point, MotionEvent.ACTION_DOWN)
        send(0, Point(point.x - 200f, point.y), MotionEvent.ACTION_MOVE)
        send(0, Point(point.x - 200f, point.y), MotionEvent.ACTION_UP)

        assertTrue("horizontal drag selected a candidate", candidateClicks.isEmpty())
        assertTrue(onMain { view.isChinesePanelExpanded() })
    }

    @Test
    fun chineseExpandedPanelHeaderKeepsStripHeight() {
        val bar = showChineseCandidates(listOf("你", "好", "吗", "呢", "吧", "啊"))
        expandChinesePanel(bar)

        val header = onMain { view.chinesePanelHeaderHeightForTest() }
        assertEquals(bar.suggestionBarHeightPx, header, 0.5f)
        val first = onMain { view.chinesePanelCellRectForTest(0) }
        assertTrue("header cell not laid out", first != null)
        assertEquals("header cell differs from the strip", header, first!!.height(), 0.5f)
    }

    @Test
    fun longCandidateUsesMorePanelWidth() {
        val bar = showChineseCandidates(
            listOf("欢迎光临你好呀", "欢迎", "幻影", "换", "还", "环"),
        )
        expandChinesePanel(bar)

        val long = onMain { view.chinesePanelCellRectForTest(0) }
        val short = onMain { view.chinesePanelCellRectForTest(1) }
        assertTrue("missing panel cells", long != null && short != null)
        assertTrue(
            "long candidate did not take extra width: ${long!!.width()} vs ${short!!.width()}",
            long.width() > short.width() * 1.5f,
        )
        assertTrue(
            "long candidate was squeezed into the header",
            long.width() <= chineseViewportWidth(),
        )
    }

    @Test
    fun chineseExpandedPanelFlingContinuesAfterRelease() {
        val bar = showChineseCandidates((0 until 200).map { "候$it" })
        expandChinesePanel(bar)

        val start = panelCellCenter(20)
        val x = start.x
        val startY = start.y
        val t0 = SystemClock.uptimeMillis()
        send(0, Point(x, startY), MotionEvent.ACTION_DOWN, eventTime = t0)
        repeat(4) { i ->
            send(
                0,
                Point(x, startY - 60f * (i + 1)),
                MotionEvent.ACTION_MOVE,
                eventTime = t0 + 16L * (i + 1),
            )
        }
        val before = onMain { view.chinesePanelScrollForTest() }
        send(
            0,
            Point(x, startY - 240f),
            MotionEvent.ACTION_UP,
            eventTime = t0 + 80L,
        )

        SystemClock.sleep(150)
        val after = onMain { view.chinesePanelScrollForTest() }
        assertTrue("panel did not fling: $before -> $after", after > before + 10f)
        assertTrue("fling selected a candidate", candidateClicks.isEmpty())
        assertTrue(onMain { view.isChinesePanelExpanded() })
        onMain { view.cancelTouch() }
    }

    @Test
    fun chineseCandidateStripFlingContinuesAfterRelease() {
        val bar = showChineseCandidates((0 until 200).map { "候$it" })
        val y = bar.suggestionBarHeightPx / 2f
        val first = chineseCellRect(0, bar.suggestionBarHeightPx)
        val t0 = SystemClock.uptimeMillis()
        send(0, Point(first.centerX(), y), MotionEvent.ACTION_DOWN, eventTime = t0)
        repeat(4) { i ->
            send(
                0,
                Point(first.centerX() - 60f * (i + 1), y),
                MotionEvent.ACTION_MOVE,
                eventTime = t0 + 16L * (i + 1),
            )
        }
        val before = onMain { view.chineseStripScrollForTest() }
        send(
            0,
            Point(first.centerX() - 240f, y),
            MotionEvent.ACTION_UP,
            eventTime = t0 + 80L,
        )

        SystemClock.sleep(150)
        val after = onMain { view.chineseStripScrollForTest() }
        assertTrue("strip did not fling: $before -> $after", after > before + 10f)
        assertTrue("fling selected a candidate", candidateClicks.isEmpty())
        onMain { view.cancelTouch() }
    }

    @Test
    fun slowChineseStripDragDoesNotFling() {
        val bar = showChineseCandidates((0 until 200).map { "候$it" })
        val y = bar.suggestionBarHeightPx / 2f
        val first = chineseCellRect(0, bar.suggestionBarHeightPx)
        val t0 = SystemClock.uptimeMillis()
        send(0, Point(first.centerX(), y), MotionEvent.ACTION_DOWN, eventTime = t0)
        repeat(4) { i ->
            send(
                0,
                Point(first.centerX() - 10f * (i + 1), y),
                MotionEvent.ACTION_MOVE,
                eventTime = t0 + 150L * (i + 1),
            )
        }
        val before = onMain { view.chineseStripScrollForTest() }
        send(
            0,
            Point(first.centerX() - 40f, y),
            MotionEvent.ACTION_UP,
            eventTime = t0 + 750L,
        )

        SystemClock.sleep(150)
        val after = onMain { view.chineseStripScrollForTest() }
        assertEquals(before, after, 1f)
        assertTrue(onMain { !view.isChinesePanelExpanded() })
    }

    @Test
    fun newTouchStopsChinesePanelFling() {
        val bar = showChineseCandidates((0 until 400).map { "候$it" })
        expandChinesePanel(bar)

        val rowHeight = bar.panel.rowHeightPx
        val x = chineseViewportWidth() / 2f
        val startY = rowHeight * 3.5f
        val t0 = SystemClock.uptimeMillis()
        send(0, Point(x, startY), MotionEvent.ACTION_DOWN, eventTime = t0)
        repeat(4) { i ->
            send(
                0,
                Point(x, startY - 60f * (i + 1)),
                MotionEvent.ACTION_MOVE,
                eventTime = t0 + 16L * (i + 1),
            )
        }
        send(
            0,
            Point(x, startY - 240f),
            MotionEvent.ACTION_UP,
            eventTime = t0 + 80L,
        )

        SystemClock.sleep(80)
        send(0, Point(x, startY - 240f), MotionEvent.ACTION_DOWN)
        val atDown = onMain { view.chinesePanelScrollForTest() }
        SystemClock.sleep(120)
        val held = onMain { view.chinesePanelScrollForTest() }
        assertEquals(atDown, held, 1f)
        onMain { view.cancelTouch() }
    }

    private fun expandChinesePanel(bar: KeyboardMetrics) {
        val x = metrics.widthPx -
            metrics.strip.expandWidthPx / 2f
        val y = bar.suggestionBarHeightPx / 2f
        send(0, Point(x, y), MotionEvent.ACTION_DOWN)
        send(0, Point(x, y), MotionEvent.ACTION_UP)
        assertTrue(onMain { view.isChinesePanelExpanded() })
    }

    private fun chineseViewportWidth(): Float =
        metrics.widthPx - metrics.strip.expandWidthPx

    private fun showChineseCandidates(labels: List<String>): KeyboardMetrics {
        onMain {
            view.setSuggestionBarVisible(true)
            view.measure(
                View.MeasureSpec.makeMeasureSpec(metrics.widthPx, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
            )
            view.layout(0, 0, metrics.widthPx, view.measuredHeight)
            view.setChineseCandidates(labels)
        }
        return KeyboardMetrics.compute(metrics.widthPx, metrics.density, true)
    }

    private fun chineseCellRect(index: Int, barHeight: Float): RectF =
        onMain { view.chineseCellRectForTest(index, barHeight)!! }

    private fun panelCellCenter(index: Int): Point {
        val rect = onMain { view.chinesePanelCellRectForTest(index) }
        assertTrue("panel cell $index is not laid out", rect != null)
        return Point(rect!!.centerX(), rect.centerY())
    }

    private fun waitForPanelCollapse() {
        val deadline = SystemClock.uptimeMillis() + 1500L
        while (onMain { view.isChinesePanelExpanded() } &&
            SystemClock.uptimeMillis() < deadline
        ) {
            SystemClock.sleep(20)
        }
    }

    @Test
    fun shiftTapCapitalizesOnlyOneLetter() {
        val shift = keyCenter("shift")
        val a = keyCenter("letter:a")
        val b = keyCenter("letter:b")

        send(0, shift, MotionEvent.ACTION_DOWN)
        send(0, shift, MotionEvent.ACTION_UP)
        send(0, a, MotionEvent.ACTION_DOWN)
        send(0, a, MotionEvent.ACTION_UP)
        send(0, b, MotionEvent.ACTION_DOWN)
        send(0, b, MotionEvent.ACTION_UP)

        assertEquals(listOf("A", "b"), committed)
    }

    @Test
    fun shiftToggleNotifiesTheListener() {
        val shift = keyCenter("shift")

        send(0, shift, MotionEvent.ACTION_DOWN)
        send(0, shift, MotionEvent.ACTION_UP)
        assertTrue("shift change was not reported", shiftChanges >= 1)
        assertEquals(ShiftState.SHIFT, onMain { view.shiftState })

        SystemClock.sleep(400)
        send(0, shift, MotionEvent.ACTION_DOWN)
        send(0, shift, MotionEvent.ACTION_UP)
        assertTrue("shift-off change was not reported", shiftChanges >= 2)
    }

    @Test
    fun doubleTapShiftFromAutoShiftLocksCaps() {
        onMain { view.setAutoCaps(true) }
        val shift = keyCenter("shift")

        send(0, shift, MotionEvent.ACTION_DOWN)
        send(0, shift, MotionEvent.ACTION_UP)
        SystemClock.sleep(80)
        send(0, shift, MotionEvent.ACTION_DOWN)
        send(0, shift, MotionEvent.ACTION_UP)

        assertEquals(
            "double-tapping from auto Shift should cancel Shift, then lock Caps",
            ShiftState.CAPS,
            onMain { view.shiftState },
        )
    }

    @Test
    fun heldShiftCapitalizesLetterTypedByAnotherFinger() {
        val shift = keyCenter("shift")
        val a = keyCenter("letter:a")
        val b = keyCenter("letter:b")

        send(0, shift, MotionEvent.ACTION_DOWN)
        send(0, shift, MotionEvent.ACTION_POINTER_DOWN, pointer1 = a)
        send(0, shift, MotionEvent.ACTION_POINTER_UP, pointer1 = a)
        send(0, shift, MotionEvent.ACTION_UP)
        send(0, b, MotionEvent.ACTION_DOWN)
        send(0, b, MotionEvent.ACTION_UP)

        assertEquals("chord should not leave Shift active", listOf("A", "b"), committed)
    }

    @Test
    fun draggingShiftToALetterTypesUppercase() {
        val shift = keyCenter("shift")
        val a = keyCenter("letter:a")

        send(0, shift, MotionEvent.ACTION_DOWN)
        send(0, a, MotionEvent.ACTION_MOVE)
        send(0, a, MotionEvent.ACTION_UP)

        assertEquals(listOf("A"), committed)
        assertEquals(ShiftState.OFF, onMain { view.shiftState })
    }

    @Test
    fun draggingShiftAcrossLettersCommitsTheLastOne() {
        val shift = keyCenter("shift")
        val a = keyCenter("letter:a")
        val b = keyCenter("letter:b")

        send(0, shift, MotionEvent.ACTION_DOWN)
        send(0, a, MotionEvent.ACTION_MOVE)
        send(0, b, MotionEvent.ACTION_MOVE)
        send(0, b, MotionEvent.ACTION_UP)

        assertEquals(listOf("B"), committed)
    }

    @Test
    fun holdingNumberSwitchSelectsNumberAndReturnsToLetters() {
        val switch = keyCenter("switch_numbers")
        val one = pointOf(keyOf("1", Plane.NUMBERS))

        send(0, switch, MotionEvent.ACTION_DOWN)
        send(0, one, MotionEvent.ACTION_MOVE)
        send(0, one, MotionEvent.ACTION_UP)

        assertEquals(listOf("1"), committed)
        assertEquals(Plane.LETTERS, onMain { view.plane })
    }

    @Test
    fun tappingNumberSwitchKeepsTheNumberPlane() {
        val switch = keyCenter("switch_numbers")

        send(0, switch, MotionEvent.ACTION_DOWN)
        send(0, switch, MotionEvent.ACTION_UP)

        assertTrue("switch tap typed text: $committed", committed.isEmpty())
        assertEquals(Plane.NUMBERS, onMain { view.plane })
    }

    @Test
    fun numericFieldStartsOnTheNumberPlaneAndTextStaysOnLetters() {
        onMain {
            view.onEditorInfo(
                EditorInfo().apply { inputType = InputType.TYPE_CLASS_NUMBER },
            )
        }
        assertEquals(Plane.NUMBERS, onMain { view.plane })

        onMain {
            view.onEditorInfo(
                EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT },
            )
        }
        assertEquals(Plane.LETTERS, onMain { view.plane })
    }

    @Test
    fun temporaryNumberSwitchAllowsSpace() {
        val switch = keyCenter("switch_numbers")
        val space = pointOf(keyOfType(KeyType.SPACE, Plane.NUMBERS))

        send(0, switch, MotionEvent.ACTION_DOWN)
        send(0, space, MotionEvent.ACTION_MOVE)
        send(0, space, MotionEvent.ACTION_UP)

        assertEquals(1, spaceCount)
        assertTrue(committed.isEmpty())
        assertEquals(Plane.LETTERS, onMain { view.plane })
    }

    @Test
    fun temporaryNumberSwitchIgnoresReturn() {
        val switch = keyCenter("switch_numbers")
        val returnKey = pointOf(keyOfType(KeyType.RETURN, Plane.NUMBERS))

        send(0, switch, MotionEvent.ACTION_DOWN)
        send(0, returnKey, MotionEvent.ACTION_MOVE)
        send(0, returnKey, MotionEvent.ACTION_UP)

        assertEquals(0, returnCount)
        assertEquals(Plane.LETTERS, onMain { view.plane })
    }

    @Test
    fun temporaryNumberSwitchIgnoresDelete() {
        val switch = keyCenter("switch_numbers")
        val delete = pointOf(keyOfType(KeyType.DELETE, Plane.NUMBERS))

        send(0, switch, MotionEvent.ACTION_DOWN)
        send(0, delete, MotionEvent.ACTION_MOVE)
        send(0, delete, MotionEvent.ACTION_UP)

        assertEquals(0, deleteCount)
        assertEquals(Plane.LETTERS, onMain { view.plane })
    }

    @Test
    fun temporaryNumberSwitchIgnoresLanguage() {
        val switch = keyCenter("switch_numbers")
        val language = pointOf(keyOfType(KeyType.LANGUAGE, Plane.NUMBERS))

        send(0, switch, MotionEvent.ACTION_DOWN)
        send(0, language, MotionEvent.ACTION_MOVE)
        send(0, language, MotionEvent.ACTION_UP)

        assertEquals(0, languageSwitches)
        assertEquals(Plane.LETTERS, onMain { view.plane })
    }

    @Test
    fun temporaryNumberSwitchIgnoresSymbolsSwitch() {
        val switch = keyCenter("switch_numbers")
        val symbols = pointOf(keyOfType(KeyType.SWITCH_SYMBOLS, Plane.NUMBERS))

        send(0, switch, MotionEvent.ACTION_DOWN)
        send(0, symbols, MotionEvent.ACTION_MOVE)
        send(0, symbols, MotionEvent.ACTION_UP)

        assertEquals(Plane.LETTERS, onMain { view.plane })
    }

    @Test
    fun draggingShiftToSpaceInsertsSpace() {
        val shift = keyCenter("shift")
        val space = keyCenter("space")

        send(0, shift, MotionEvent.ACTION_DOWN)
        send(0, space, MotionEvent.ACTION_MOVE)
        assertEquals(
            "Shift must stay active until the finger is released",
            ShiftState.SHIFT,
            onMain { view.shiftState },
        )
        send(0, space, MotionEvent.ACTION_UP)

        assertEquals(1, spaceCount)
        assertTrue(committed.isEmpty())
        assertEquals(ShiftState.OFF, onMain { view.shiftState })
    }

    @Test
    fun draggingShiftToLanguageDoesNothing() {
        val shift = keyCenter("shift")
        val language = keyCenter("language")

        send(0, shift, MotionEvent.ACTION_DOWN)
        send(0, language, MotionEvent.ACTION_MOVE)
        send(0, language, MotionEvent.ACTION_UP)

        assertEquals(0, languageSwitches)
        assertEquals(ShiftState.OFF, onMain { view.shiftState })
    }

    @Test
    fun shiftSlideThroughALetterToDeleteDoesNotDelete() {
        val shift = keyCenter("shift")
        val a = keyCenter("letter:a")
        val delete = keyCenter("delete")

        send(0, shift, MotionEvent.ACTION_DOWN)
        send(0, a, MotionEvent.ACTION_MOVE)
        send(0, delete, MotionEvent.ACTION_MOVE)
        assertEquals(
            "Shift must stay active until the finger is released",
            ShiftState.SHIFT,
            onMain { view.shiftState },
        )
        send(0, delete, MotionEvent.ACTION_UP)

        assertEquals(0, deleteCount)
        assertTrue("Shift slide blacklist committed: $committed", committed.isEmpty())
        assertEquals(ShiftState.OFF, onMain { view.shiftState })
    }

    @Test
    fun shiftSlideThroughALetterToSpaceInsertsSpace() {
        val shift = keyCenter("shift")
        val a = keyCenter("letter:a")
        val space = keyCenter("space")

        send(0, shift, MotionEvent.ACTION_DOWN)
        send(0, a, MotionEvent.ACTION_MOVE)
        send(0, space, MotionEvent.ACTION_MOVE)
        assertEquals(
            "Shift must stay active until the finger is released",
            ShiftState.SHIFT,
            onMain { view.shiftState },
        )
        send(0, space, MotionEvent.ACTION_UP)

        assertEquals(1, spaceCount)
        assertTrue("Shift slide committed a letter: $committed", committed.isEmpty())
        assertTrue("trackpad started from Shift slide", cursorMoves.isEmpty())
        assertEquals(ShiftState.OFF, onMain { view.shiftState })
    }

    @Test
    fun slidingToAnotherKeyOpensAccentMenuAndCommitsTheSelection() {
        val y = keyCenter("letter:y")
        val u = keyCenter("letter:u")

        send(0, y, MotionEvent.ACTION_DOWN)
        send(0, u, MotionEvent.ACTION_MOVE)
        waitForLongPress()
        assertTrue("accent menu did not open after sliding to another key", accentActive())

        val firstOption = AccentRows.forBase("u")!!.left.first()
        send(0, Point(0f, u.y), MotionEvent.ACTION_MOVE)
        send(0, Point(0f, u.y), MotionEvent.ACTION_UP)

        assertEquals(listOf(firstOption), accentCommitted)
        assertTrue("plain slide accent also committed a key: $committed", committed.isEmpty())
    }

    @Test
    fun slidingToAnotherNumberKeyOpensAccentMenuAndCommitsTheSelection() {
        val switch = keyCenter("switch_numbers")
        send(0, switch, MotionEvent.ACTION_DOWN)
        send(0, switch, MotionEvent.ACTION_UP)

        val one = pointOf(keyOf("1", Plane.NUMBERS))
        val zero = pointOf(keyOf("0", Plane.NUMBERS))
        send(0, one, MotionEvent.ACTION_DOWN)
        send(0, zero, MotionEvent.ACTION_MOVE)
        waitForLongPress()
        assertTrue("accent menu did not open after sliding on the numbers plane", accentActive())

        val firstOption = AccentRows.forBase("0")!!.left.first()
        send(0, Point(0f, zero.y), MotionEvent.ACTION_MOVE)
        send(0, Point(0f, zero.y), MotionEvent.ACTION_UP)

        assertEquals(listOf(firstOption), accentCommitted)
        assertTrue("number slide accent also committed a key: $committed", committed.isEmpty())
        assertEquals(Plane.NUMBERS, onMain { view.plane })
    }

    @Test
    fun planeSwitchSlideOpensAccentMenuAndCommitsTheSelection() {
        val switch = keyCenter("switch_numbers")
        val zero = pointOf(keyOf("0", Plane.NUMBERS))

        send(0, switch, MotionEvent.ACTION_DOWN)
        send(0, zero, MotionEvent.ACTION_MOVE)
        waitForLongPress()
        assertTrue("accent menu did not open during the plane switch", accentActive())

        val firstOption = AccentRows.forBase("0")!!.left.first()
        send(0, Point(0f, zero.y), MotionEvent.ACTION_MOVE)
        send(0, Point(0f, zero.y), MotionEvent.ACTION_UP)

        assertEquals(listOf(firstOption), accentCommitted)
        assertTrue("plane switch also committed a key: $committed", committed.isEmpty())
        assertEquals(Plane.LETTERS, onMain { view.plane })
    }

    @Test
    fun shiftSlideOpensAccentMenuAndCommitsTheSelection() {
        val shift = keyCenter("shift")
        val e = keyCenter("letter:e")

        send(0, shift, MotionEvent.ACTION_DOWN)
        send(0, e, MotionEvent.ACTION_MOVE)
        waitForLongPress()
        assertTrue("accent menu did not open during the Shift slide", accentActive())

        val firstOption = AccentRows.forBase("E")!!.left.first()
        send(0, Point(0f, e.y), MotionEvent.ACTION_MOVE)
        send(0, Point(0f, e.y), MotionEvent.ACTION_UP)

        assertEquals(listOf(firstOption), accentCommitted)
        assertTrue("Shift slide also committed a key: $committed", committed.isEmpty())
        assertEquals(ShiftState.OFF, onMain { view.shiftState })
    }

    @Test
    fun accentSelectionReportsTheAccentListener() {
        val e = keyCenter("letter:e")
        val firstOption = AccentRows.forBase("e")!!.left.first()

        send(0, e, MotionEvent.ACTION_DOWN)
        waitForLongPress()
        assertTrue(accentActive())
        send(0, Point(0f, e.y), MotionEvent.ACTION_MOVE)
        send(0, Point(0f, e.y), MotionEvent.ACTION_UP)

        assertEquals(listOf(firstOption), accentCommitted)
        assertTrue("plain key listener received the accent: $committed", committed.isEmpty())
    }

    @Test
    fun draggingDownCancelsOpenAccentMenu() {
        val y = keyCenter("letter:y")
        send(0, y, MotionEvent.ACTION_DOWN)
        waitForLongPress()
        assertTrue("accent menu did not open", accentActive())

        val below = y.copy(y = y.y + 440f)
        send(0, below, MotionEvent.ACTION_MOVE)
        assertFalse("accent menu should be dismissed", accentActive())

        send(0, below, MotionEvent.ACTION_UP)
        assertTrue("cancelled gesture committed: $committed", committed.isEmpty())
    }

    private fun accentActive(): Boolean = view.isAccentMenuActiveForTest()

    @Test
    fun secondFingerDoesNotStealActiveAccentBar() {
        val y = keyCenter("letter:y")
        val q = keyCenter("letter:q")

        send(0, y, MotionEvent.ACTION_DOWN)
        waitForLongPress()
        send(0, y, MotionEvent.ACTION_POINTER_DOWN, pointer1 = q)
        send(0, y, MotionEvent.ACTION_POINTER_UP, pointer1 = q)
        send(0, y, MotionEvent.ACTION_UP)

        assertEquals("accent commit was disturbed by a second finger", listOf("y"), accentCommitted)
        assertTrue("accent also reached the plain key listener: $committed", committed.isEmpty())
    }

    @Test
    fun earlierFingerSlideAndReleaseDoesNotDismissActiveAccentMenu() {
        val a = keyCenter("letter:a")
        val e = keyCenter("letter:e")
        val q = keyCenter("letter:q")
        val space = keyCenter("space")
        val firstOption = AccentRows.forBase("e")!!.left.first()

        send(0, a, MotionEvent.ACTION_DOWN)
        send(0, a, MotionEvent.ACTION_POINTER_DOWN, pointer1 = e)
        waitForLongPress()
        assertTrue("accent menu did not open for second finger", accentActive())

        // Earlier finger slides across a character key and a non-character key.
        send(0, q, MotionEvent.ACTION_MOVE, pointer1 = e)
        assertTrue("earlier finger sliding to another char dismissed accent menu", accentActive())
        send(0, space, MotionEvent.ACTION_MOVE, pointer1 = e)
        assertTrue("earlier finger sliding to space dismissed accent menu", accentActive())

        // Earlier finger lifts while the accent menu is still open.
        send(0, space, MotionEvent.ACTION_POINTER_UP, pointer1 = e, pointerActionIndex = 0)
        assertTrue("earlier finger release dismissed accent menu", accentActive())
        assertEquals(0, spaceCount)
        assertTrue("earlier finger committed text: $committed", committed.isEmpty())

        // Accent finger selects and commits cleanly.
        send(1, Point(0f, e.y), MotionEvent.ACTION_MOVE)
        send(1, Point(0f, e.y), MotionEvent.ACTION_UP)

        assertEquals(listOf(firstOption), accentCommitted)
        assertTrue("accent also reached plain key listener: $committed", committed.isEmpty())
        assertEquals(0, spaceCount)
    }

    @Test
    fun shiftChordSlideAndReleaseDoesNotDismissActiveAccentMenu() {
        val shift = keyCenter("shift")
        val z = keyCenter("letter:z")
        val e = keyCenter("letter:e")
        val firstOption = AccentRows.forBase("E")!!.left.first()

        send(0, shift, MotionEvent.ACTION_DOWN)
        send(0, shift, MotionEvent.ACTION_POINTER_DOWN, pointer1 = e)
        waitForLongPress()
        assertTrue("Shift-chord accent menu did not open", accentActive())

        // Shift finger drifts off Shift onto a letter key, then lifts early.
        send(0, z, MotionEvent.ACTION_MOVE, pointer1 = e)
        assertTrue("drifting Shift finger dismissed accent menu", accentActive())
        send(0, z, MotionEvent.ACTION_POINTER_UP, pointer1 = e, pointerActionIndex = 0)
        assertTrue("releasing Shift finger dismissed accent menu", accentActive())
        assertEquals(ShiftState.OFF, onMain { view.shiftState })

        send(1, Point(0f, e.y), MotionEvent.ACTION_MOVE)
        send(1, Point(0f, e.y), MotionEvent.ACTION_UP)

        assertEquals(listOf(firstOption), accentCommitted)
        assertTrue("Shift-chord accent committed plain text: $committed", committed.isEmpty())
    }

    @Test
    fun earlierFingerLeavingKeyDoesNotCancelPendingAccentTimer() {
        val a = keyCenter("letter:a")
        val e = keyCenter("letter:e")
        val space = keyCenter("space")

        send(0, a, MotionEvent.ACTION_DOWN)
        send(0, a, MotionEvent.ACTION_POINTER_DOWN, pointer1 = e)
        // Before the 400ms timer fires, finger 0 slides onto a non-char key.
        send(0, space, MotionEvent.ACTION_MOVE, pointer1 = e)
        waitForLongPress()

        assertTrue("unrelated finger cancelled pending accent timer", accentActive())

        send(0, space, MotionEvent.ACTION_POINTER_UP, pointer1 = e, pointerActionIndex = 0)
        send(1, e, MotionEvent.ACTION_UP)

        assertEquals(listOf("e"), accentCommitted)
        assertEquals(0, spaceCount)
        assertTrue(committed.isEmpty())
    }

    @Test
    fun competingLanguageLongPressDoesNotStealActiveAccentMenu() {
        val e = keyCenter("letter:e")
        val language = keyCenter("language")

        send(0, e, MotionEvent.ACTION_DOWN)
        SystemClock.sleep(150)
        // Finger 1 presses Globe before finger 0's accent menu opens.
        send(0, e, MotionEvent.ACTION_POINTER_DOWN, pointer1 = language)
        // Wait for finger 0's accent menu to open, then past finger 1's 400ms.
        SystemClock.sleep(320)
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
        assertTrue("accent menu did not open first", accentActive())

        SystemClock.sleep(300)
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
        assertTrue("language timer stole active accent menu", accentActive())

        send(0, e, MotionEvent.ACTION_POINTER_UP, pointer1 = language)
        send(0, e, MotionEvent.ACTION_UP)

        assertEquals(listOf("e"), accentCommitted)
        assertEquals(0, languageSwitches)
        assertEquals(0, hideSelections)
        assertEquals(0, emojiSelections)
        assertEquals(0, clipboardSelections)
    }

    @Test
    fun secondFingerOnSuggestionBarDoesNotStealActiveAccentMenu() {
        onMain {
            view.setSuggestionBarVisible(true)
            view.measure(
                View.MeasureSpec.makeMeasureSpec(metrics.widthPx, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
            )
            view.layout(0, 0, metrics.widthPx, view.measuredHeight)
            view.setSuggestions(listOf("the", "and", "for"))
        }
        val barMetrics = onMain { view.metrics }
        val eKey = KeyboardLayout.rows(Plane.LETTERS, InputMode.ENGLISH)
            .flatten()
            .first { it.id == "letter:e" }
        val e = Point(
            x = (eKey.xRef + eKey.widthRef / 2f) * barMetrics.scaleX,
            y = barMetrics.keyAreaTopPx + (eKey.row + 0.5f) * barMetrics.rowPitchPx,
        )
        val stripPoint = Point(barMetrics.widthPx / 2f, barMetrics.suggestionBarHeightPx / 2f)

        send(0, e, MotionEvent.ACTION_DOWN)
        waitForLongPress()
        assertTrue("accent menu did not open", accentActive())

        send(0, e, MotionEvent.ACTION_POINTER_DOWN, pointer1 = stripPoint)
        send(0, e, MotionEvent.ACTION_POINTER_UP, pointer1 = stripPoint)
        assertTrue("candidate strip tap dismissed accent menu", accentActive())

        send(0, e, MotionEvent.ACTION_UP)
        assertEquals(listOf("e"), accentCommitted)
        assertTrue("suggestion click leaked during accent menu: $suggestionClicks", suggestionClicks.isEmpty())
    }

    @Test
    fun spaceTrackpadMovesCursorWithoutCommittingSpace() {
        val space = keyCenter("space")

        send(0, space, MotionEvent.ACTION_DOWN)
        waitForLongPress()
        send(0, space.copy(x = space.x - 300f), MotionEvent.ACTION_MOVE)
        send(0, space, MotionEvent.ACTION_UP)

        assertTrue("trackpad did not emit cursor moves", cursorMoves.isNotEmpty())
        assertTrue("unexpected move directions: $cursorMoves", cursorMoves.all { it < 0 })
        assertEquals("trackpad released as a space", 0, spaceCount)
        assertTrue("trackpad committed text: $committed", committed.isEmpty())
    }

    @Test
    fun spaceTrackpadUsesBuiltInStepDistance() {
        val space = keyCenter("space")
        val stepPx = metrics.appearance.visualPtPx * KeyboardTuning.Default.gestures.portraitTrackpadStepPt
        val dragPx = 8f * stepPx + 0.5f

        send(0, space, MotionEvent.ACTION_DOWN)
        waitForLongPress()
        send(0, space.copy(x = space.x - dragPx), MotionEvent.ACTION_MOVE)
        send(0, space, MotionEvent.ACTION_UP)

        assertEquals("8 built-in trackpad steps should move 8 chars", 8, cursorMoves.size)
    }

    @Test
    fun slidingFromCharToSpaceCommitsSpaceWithoutStartingTrackpad() {
        val v = keyCenter("letter:v")
        val space = keyCenter("space")

        send(0, v, MotionEvent.ACTION_DOWN)
        send(0, space, MotionEvent.ACTION_MOVE)
        waitForLongPress()
        send(0, space.copy(x = space.x - 40f), MotionEvent.ACTION_MOVE)
        send(0, space, MotionEvent.ACTION_MOVE)
        send(0, space, MotionEvent.ACTION_UP)

        assertTrue("sliding from a char into Space must never start trackpad: $cursorMoves", cursorMoves.isEmpty())
        assertEquals(1, spaceCount)
        assertTrue("unexpected text committed: $committed", committed.isEmpty())
    }

    @Test
    fun slidingFromIsolatedActionKeysToSpaceDoesNotStartTrackpadOrCommitSpace() {
        val space = keyCenter("space")
        val delete = keyCenter("delete")
        val ret = keyCenter("return")
        val language = keyCenter("language")

        // Delete -> Space: deletes once on down, stops repeat on leave, never triggers Space or trackpad.
        send(0, delete, MotionEvent.ACTION_DOWN)
        send(0, space, MotionEvent.ACTION_MOVE)
        waitForLongPress()
        send(0, space.copy(x = space.x - 160f), MotionEvent.ACTION_MOVE)
        send(0, space, MotionEvent.ACTION_UP)
        assertEquals(1, deleteCount)
        assertEquals(0, spaceCount)
        assertTrue("Delete -> Space must not start trackpad", cursorMoves.isEmpty())

        // Return -> Space: cancels Return, never triggers Space or trackpad.
        send(0, ret, MotionEvent.ACTION_DOWN)
        send(0, space, MotionEvent.ACTION_MOVE)
        waitForLongPress()
        send(0, space.copy(x = space.x - 160f), MotionEvent.ACTION_MOVE)
        send(0, space, MotionEvent.ACTION_UP)
        assertEquals(0, returnCount)
        assertEquals(0, spaceCount)
        assertTrue("Return -> Space must not start trackpad", cursorMoves.isEmpty())

        // Globe -> Space (before menu delay): cancels Globe, never triggers Space or trackpad.
        send(0, language, MotionEvent.ACTION_DOWN)
        send(0, space, MotionEvent.ACTION_MOVE)
        waitForLongPress()
        send(0, space.copy(x = space.x - 160f), MotionEvent.ACTION_MOVE)
        send(0, space, MotionEvent.ACTION_UP)
        assertEquals(0, languageSwitches)
        assertEquals(0, spaceCount)
        assertTrue("Globe -> Space must not start trackpad", cursorMoves.isEmpty())
    }

    @Test
    fun directSpaceTrackpadAllowsSmallMoveBeforeActivationAndSurvivesOffKeyDrag() {
        val space = keyCenter("space")
        val slightMove = space.copy(x = space.x + 15f, y = space.y - 4f)
        val aboveKeysY = (metrics.keyAreaTopPx - 30f).coerceAtLeast(0f)
        val belowKeysY = metrics.keyAreaTopPx + metrics.keyAreaHeightPx + 40f

        send(0, space, MotionEvent.ACTION_DOWN)
        send(0, slightMove, MotionEvent.ACTION_MOVE)
        waitForLongPress()

        // Drag above the key area (into strip) and below the key area (into bottom accessory)
        // while moving horizontally: trackpad must remain uninterrupted.
        send(0, Point(slightMove.x - 240f, aboveKeysY), MotionEvent.ACTION_MOVE)
        val leftSteps = cursorMoves.count { it == -1 }
        assertTrue("trackpad should move left while dragging above keys", leftSteps > 0)

        send(0, Point(slightMove.x + 120f, belowKeysY), MotionEvent.ACTION_MOVE)
        val rightSteps = cursorMoves.count { it == 1 }
        assertTrue("trackpad should move right while dragging below keys", rightSteps > 0)

        send(0, Point(slightMove.x + 120f, belowKeysY), MotionEvent.ACTION_UP)
        assertEquals(0, spaceCount)
        assertTrue("trackpad committed text: $committed", committed.isEmpty())
    }

    @Test
    fun slidingOffSpaceAndReturningNeverReArmsTrackpad() {
        val space = keyCenter("space")
        val b = keyCenter("letter:b")

        send(0, space, MotionEvent.ACTION_DOWN)
        send(0, b, MotionEvent.ACTION_MOVE)
        send(0, space, MotionEvent.ACTION_MOVE)
        waitForLongPress()
        send(0, space.copy(x = space.x - 40f), MotionEvent.ACTION_MOVE)
        send(0, space, MotionEvent.ACTION_MOVE)
        send(0, space, MotionEvent.ACTION_UP)

        assertTrue("returning to Space after leaving must not re-arm trackpad", cursorMoves.isEmpty())
        assertEquals(1, spaceCount)
        assertTrue(committed.isEmpty())
    }

    @Test
    fun slidingFromCharIntoModifiersAndActionsNeverTriggersThemAndRecoversOnChar() {
        val a = keyCenter("letter:a")
        val s = keyCenter("letter:s")
        val targets = listOf(
            keyCenter("shift"),
            keyCenter("delete"),
            keyCenter("return"),
            keyCenter("language"),
            keyCenter("switch_numbers"),
        )

        for (ignored in targets) {
            send(0, a, MotionEvent.ACTION_DOWN)
            send(0, ignored, MotionEvent.ACTION_MOVE)
            send(0, ignored, MotionEvent.ACTION_UP)
        }

        assertTrue("sliding into ignored keys committed text: $committed", committed.isEmpty())
        assertEquals(ShiftState.OFF, onMain { view.shiftState })
        assertEquals(0, deleteCount)
        assertEquals(0, returnCount)
        assertEquals(0, languageSwitches)
        assertEquals(Plane.LETTERS, onMain { view.plane })

        // Passing over Shift and returning to a letter still commits that letter without enabling Shift.
        val shift = keyCenter("shift")
        send(0, a, MotionEvent.ACTION_DOWN)
        send(0, shift, MotionEvent.ACTION_MOVE)
        assertEquals(ShiftState.OFF, onMain { view.shiftState })
        send(0, s, MotionEvent.ACTION_MOVE)
        send(0, s, MotionEvent.ACTION_UP)

        assertEquals(listOf("s"), committed)
        assertEquals(ShiftState.OFF, onMain { view.shiftState })
    }

    @Test
    fun isolatedActionKeysCancelPermanentlyWhenSlidingOffAndBack() {
        val m = keyCenter("letter:m")
        val ret = keyCenter("return")
        val language = keyCenter("language")
        val delete = keyCenter("delete")

        send(0, ret, MotionEvent.ACTION_DOWN)
        send(0, m, MotionEvent.ACTION_MOVE)
        send(0, ret, MotionEvent.ACTION_MOVE)
        send(0, ret, MotionEvent.ACTION_UP)
        assertEquals(0, returnCount)
        assertTrue(committed.isEmpty())

        send(0, language, MotionEvent.ACTION_DOWN)
        send(0, m, MotionEvent.ACTION_MOVE)
        send(0, language, MotionEvent.ACTION_MOVE)
        send(0, language, MotionEvent.ACTION_UP)
        assertEquals(0, languageSwitches)
        assertTrue(committed.isEmpty())

        send(0, delete, MotionEvent.ACTION_DOWN)
        send(0, m, MotionEvent.ACTION_MOVE)
        send(0, delete, MotionEvent.ACTION_MOVE)
        waitForLongPress()
        send(0, delete, MotionEvent.ACTION_UP)
        assertEquals(1, deleteCount)
        assertTrue(committed.isEmpty())
    }

    @Test
    fun languageKeyCallsListenerWithoutTyping() {
        val language = keyCenter("language")
        send(0, language, MotionEvent.ACTION_DOWN)
        send(0, language, MotionEvent.ACTION_UP)

        assertEquals(1, languageSwitches)
        assertTrue("language key typed text: $committed", committed.isEmpty())
    }

    @Test
    fun languageLongPressDefaultsToHide() {
        val language = keyCenter("language")
        send(0, language, MotionEvent.ACTION_DOWN)
        SystemClock.sleep(450)
        send(0, language, MotionEvent.ACTION_UP)

        assertEquals(1, hideSelections)
        assertEquals(0, emojiSelections)
        assertEquals(0, clipboardSelections)
        assertEquals(0, languageSwitches)
    }

    @Test
    fun languageLongPressSlideUpSelectsEmoji() {
        val language = keyCenter("language")
        val key = onMain { view.findKeyForTest(language.x, language.y)!! }
        val placement = LanguageMenuGeometry.compute(key.rect, metrics)
        val middleRow = Point(
            language.x,
            placement.top + placement.rowHeight * 1.5f,
        )

        send(0, language, MotionEvent.ACTION_DOWN)
        SystemClock.sleep(450)
        send(0, middleRow, MotionEvent.ACTION_MOVE)
        send(0, middleRow, MotionEvent.ACTION_UP)

        assertEquals(1, emojiSelections)
        assertEquals(0, clipboardSelections)
        assertEquals(0, hideSelections)
        assertEquals(0, languageSwitches)
    }

    @Test
    fun languageLongPressSlideUpSelectsClipboard() {
        val language = keyCenter("language")
        val key = onMain { view.findKeyForTest(language.x, language.y)!! }
        val placement = LanguageMenuGeometry.compute(key.rect, metrics)
        val topRow = Point(
            language.x,
            placement.top + placement.rowHeight / 2f,
        )

        send(0, language, MotionEvent.ACTION_DOWN)
        SystemClock.sleep(450)
        send(0, topRow, MotionEvent.ACTION_MOVE)
        send(0, topRow, MotionEvent.ACTION_UP)

        assertEquals(1, clipboardSelections)
        assertEquals(0, emojiSelections)
        assertEquals(0, hideSelections)
        assertEquals(0, languageSwitches)
    }

    @Test
    fun languageLongPressDraggingRightCancelsWithoutAction() {
        val language = keyCenter("language")
        send(0, language, MotionEvent.ACTION_DOWN)
        SystemClock.sleep(450)
        assertTrue("language menu did not open", onMain { view.isLanguageMenuActiveForTest() })

        val cancelledPoint = language.copy(x = language.x + 240f * metrics.density)
        send(0, cancelledPoint, MotionEvent.ACTION_MOVE)
        assertFalse("language menu should dismiss after dragging right", onMain { view.isLanguageMenuActiveForTest() })

        val space = keyCenter("space")
        send(0, space, MotionEvent.ACTION_MOVE)
        send(0, space, MotionEvent.ACTION_UP)

        assertEquals(0, hideSelections)
        assertEquals(0, emojiSelections)
        assertEquals(0, clipboardSelections)
        assertEquals(0, languageSwitches)
        assertEquals(0, spaceCount)
        assertTrue("cancelled globe menu committed: $committed", committed.isEmpty())
    }

    @Test
    fun languageLongPressSmallRightShiftStillSelectsMenu() {
        val language = keyCenter("language")
        send(0, language, MotionEvent.ACTION_DOWN)
        SystemClock.sleep(450)
        assertTrue("language menu did not open", onMain { view.isLanguageMenuActiveForTest() })

        val slightRight = language.copy(x = language.x + 80f * metrics.density)
        send(0, slightRight, MotionEvent.ACTION_MOVE)
        assertTrue("slight rightward movement should keep menu open", onMain { view.isLanguageMenuActiveForTest() })

        send(0, slightRight, MotionEvent.ACTION_UP)
        assertEquals(1, hideSelections)
        assertEquals(0, emojiSelections)
        assertEquals(0, clipboardSelections)
        assertEquals(0, languageSwitches)
    }

    @Test
    fun chineseComposingChangesSpaceLabelToSelect() {
        onMain {
            view.setInputMode(InputMode.CHINESE_PINYIN)
            view.setChineseComposing(true)
        }
        val space = keyCenter("space", Plane.LETTERS, InputMode.CHINESE_PINYIN)
        assertEquals(
            "选定",
            onMain { view.findKeyForTest(space.x, space.y)?.key?.label },
        )

        onMain { view.setChineseComposing(false) }
        assertEquals(
            "空格",
            onMain { view.findKeyForTest(space.x, space.y)?.key?.label },
        )
    }

    @Test
    fun chineseInputStateOverridesActionKeyWithConfirm() {
        onMain {
            view.setInputMode(InputMode.CHINESE_PINYIN)
            view.setChineseComposing(true)
            view.setReturnKey("搜索", active = true, action = true)
        }
        assertEquals("确认", onMain { view.returnLabelForTest() })
        assertFalse("确认 must keep the normal colour", onMain { view.returnActiveForTest() })
        assertFalse("确认 must not be treated as the field action", onMain { view.returnActionForTest() })

        onMain { view.setChineseComposing(false) }
        assertEquals("搜索", onMain { view.returnLabelForTest() })
        assertTrue(onMain { view.returnActiveForTest() })
        assertTrue(onMain { view.returnActionForTest() })
    }

    @Test
    fun chineseInputStateOnlyAppliesToTheLettersPage() {
        onMain {
            view.setInputMode(InputMode.CHINESE_PINYIN)
            view.setChineseComposing(true)
            view.setReturnKey("搜索", active = true, action = true)
        }
        val lettersSpace = keyCenter("space", Plane.LETTERS, InputMode.CHINESE_PINYIN)
        assertEquals("确认", onMain { view.returnLabelForTest() })

        val numbers = keyCenter("switch_numbers", Plane.LETTERS, InputMode.CHINESE_PINYIN)
        send(0, numbers, MotionEvent.ACTION_DOWN)
        send(0, numbers, MotionEvent.ACTION_UP)

        assertEquals(
            "空格",
            onMain {
                view.findKeyForTest(lettersSpace.x, lettersSpace.y)?.key?.label
            },
        )
        assertEquals("搜索", onMain { view.returnLabelForTest() })
        assertTrue(onMain { view.returnActiveForTest() })

        val alpha = keyCenter("switch_alpha", Plane.NUMBERS, InputMode.CHINESE_PINYIN)
        send(0, alpha, MotionEvent.ACTION_DOWN)
        send(0, alpha, MotionEvent.ACTION_UP)

        assertEquals(
            "选定",
            onMain {
                view.findKeyForTest(lettersSpace.x, lettersSpace.y)?.key?.label
            },
        )
        assertEquals("确认", onMain { view.returnLabelForTest() })
        assertFalse(onMain { view.returnActiveForTest() })
    }

    @Test
    fun chineseNumberPlaneCommitsTheIdeographicComma() {
        onMain { view.setInputMode(InputMode.CHINESE_PINYIN) }

        val numbers = keyCenter("switch_numbers", Plane.LETTERS, InputMode.CHINESE_PINYIN)
        send(0, numbers, MotionEvent.ACTION_DOWN)
        send(0, numbers, MotionEvent.ACTION_UP)

        val comma = KeyboardLayout.rows(Plane.NUMBERS, InputMode.CHINESE_PINYIN)
            .flatten()
            .first { it.chars.firstOrNull() == "、" }
        val commaPoint = pointOf(comma)
        send(0, commaPoint, MotionEvent.ACTION_DOWN)
        send(0, commaPoint, MotionEvent.ACTION_UP)

        assertEquals(listOf("、"), committed)
    }

    @Test
    fun chineseJumpKeyReturnsToTheLettersPage() {
        onMain { view.setInputMode(InputMode.CHINESE_PINYIN) }

        val numbers = keyCenter("switch_numbers", Plane.LETTERS, InputMode.CHINESE_PINYIN)
        send(0, numbers, MotionEvent.ACTION_DOWN)
        send(0, numbers, MotionEvent.ACTION_UP)

        val point = pointOf(keyOf("、", Plane.NUMBERS, InputMode.CHINESE_PINYIN))
        send(0, point, MotionEvent.ACTION_DOWN)
        send(0, point, MotionEvent.ACTION_UP)

        assertEquals(listOf("、"), committed)
        assertEquals(Plane.LETTERS, onMain { view.plane })
    }

    @Test
    fun chineseNonJumpKeyKeepsTheNumberPlane() {
        onMain { view.setInputMode(InputMode.CHINESE_PINYIN) }

        val numbers = keyCenter("switch_numbers", Plane.LETTERS, InputMode.CHINESE_PINYIN)
        send(0, numbers, MotionEvent.ACTION_DOWN)
        send(0, numbers, MotionEvent.ACTION_UP)

        val point = pointOf(keyOf("：", Plane.NUMBERS, InputMode.CHINESE_PINYIN))
        send(0, point, MotionEvent.ACTION_DOWN)
        send(0, point, MotionEvent.ACTION_UP)

        assertEquals(listOf("："), committed)
        assertEquals(Plane.NUMBERS, onMain { view.plane })
    }

    @Test
    fun englishApostropheJumpReturnsToTheLettersPage() {
        val numbers = keyCenter("switch_numbers")
        send(0, numbers, MotionEvent.ACTION_DOWN)
        send(0, numbers, MotionEvent.ACTION_UP)

        val point = pointOf(keyOf("'", Plane.NUMBERS))
        send(0, point, MotionEvent.ACTION_DOWN)
        send(0, point, MotionEvent.ACTION_UP)

        assertEquals(listOf("'"), committed)
        assertEquals(Plane.LETTERS, onMain { view.plane })
    }

    @Test
    fun chineseApostropheAndAccentReturnToTheLettersPage() {
        onMain { view.setInputMode(InputMode.CHINESE_PINYIN) }

        val numbers = keyCenter("switch_numbers", Plane.LETTERS, InputMode.CHINESE_PINYIN)
        val symbols = keyCenter("switch_symbols", Plane.NUMBERS, InputMode.CHINESE_PINYIN)
        send(0, numbers, MotionEvent.ACTION_DOWN)
        send(0, numbers, MotionEvent.ACTION_UP)
        send(0, symbols, MotionEvent.ACTION_DOWN)
        send(0, symbols, MotionEvent.ACTION_UP)

        val apostrophe = pointOf(keyOf("'", Plane.SYMBOLS, InputMode.CHINESE_PINYIN))
        send(0, apostrophe, MotionEvent.ACTION_DOWN)
        send(0, apostrophe, MotionEvent.ACTION_UP)
        assertEquals(listOf("'"), committed)
        assertEquals(Plane.LETTERS, onMain { view.plane })

        send(0, numbers, MotionEvent.ACTION_DOWN)
        send(0, numbers, MotionEvent.ACTION_UP)
        send(0, symbols, MotionEvent.ACTION_DOWN)
        send(0, symbols, MotionEvent.ACTION_UP)
        send(0, apostrophe, MotionEvent.ACTION_DOWN)
        waitForLongPress()
        assertTrue("apostrophe accent menu did not open", accentActive())
        send(0, Point(0f, apostrophe.y), MotionEvent.ACTION_MOVE)
        send(0, Point(0f, apostrophe.y), MotionEvent.ACTION_UP)
        assertEquals(listOf("`"), accentCommitted)
        assertEquals(Plane.LETTERS, onMain { view.plane })
    }

    @Test
    fun longPressAccentOnJumpKeyReturnsAndNonJumpKeyStays() {
        onMain { view.setInputMode(InputMode.CHINESE_PINYIN) }

        val numbers = keyCenter("switch_numbers", Plane.LETTERS, InputMode.CHINESE_PINYIN)
        send(0, numbers, MotionEvent.ACTION_DOWN)
        send(0, numbers, MotionEvent.ACTION_UP)

        val colon = pointOf(keyOf("：", Plane.NUMBERS, InputMode.CHINESE_PINYIN))
        send(0, colon, MotionEvent.ACTION_DOWN)
        waitForLongPress()
        assertTrue("colon accent menu did not open", accentActive())
        send(0, colon, MotionEvent.ACTION_UP)
        assertEquals(Plane.NUMBERS, onMain { view.plane })

        val quote = pointOf(keyOf("“", Plane.NUMBERS, InputMode.CHINESE_PINYIN))
        send(0, quote, MotionEvent.ACTION_DOWN)
        waitForLongPress()
        assertTrue("quote accent menu did not open", accentActive())
        send(0, Point(0f, quote.y), MotionEvent.ACTION_MOVE)
        send(0, Point(0f, quote.y), MotionEvent.ACTION_UP)
        assertEquals(Plane.LETTERS, onMain { view.plane })
    }

    @Test
    fun chineseSpaceReturnsToLettersOnNumbersAndSymbolsButEnglishStays() {
        val enNumbers = keyCenter("switch_numbers")
        send(0, enNumbers, MotionEvent.ACTION_DOWN)
        send(0, enNumbers, MotionEvent.ACTION_UP)
        val enSpace = pointOf(keyOfType(KeyType.SPACE, Plane.NUMBERS))
        send(0, enSpace, MotionEvent.ACTION_DOWN)
        send(0, enSpace, MotionEvent.ACTION_UP)
        assertEquals(1, spaceCount)
        assertEquals(Plane.NUMBERS, onMain { view.plane })

        onMain { view.setInputMode(InputMode.CHINESE_PINYIN) }
        val zhNumbers = keyCenter("switch_numbers", Plane.LETTERS, InputMode.CHINESE_PINYIN)
        send(0, zhNumbers, MotionEvent.ACTION_DOWN)
        send(0, zhNumbers, MotionEvent.ACTION_UP)
        val zhNumSpace = pointOf(keyOfType(KeyType.SPACE, Plane.NUMBERS, InputMode.CHINESE_PINYIN))
        send(0, zhNumSpace, MotionEvent.ACTION_DOWN)
        send(0, zhNumSpace, MotionEvent.ACTION_UP)
        assertEquals(2, spaceCount)
        assertEquals(Plane.LETTERS, onMain { view.plane })

        send(0, zhNumbers, MotionEvent.ACTION_DOWN)
        send(0, zhNumbers, MotionEvent.ACTION_UP)
        val zhSymbols = keyCenter("switch_symbols", Plane.NUMBERS, InputMode.CHINESE_PINYIN)
        send(0, zhSymbols, MotionEvent.ACTION_DOWN)
        send(0, zhSymbols, MotionEvent.ACTION_UP)
        val zhSymSpace = pointOf(keyOfType(KeyType.SPACE, Plane.SYMBOLS, InputMode.CHINESE_PINYIN))
        send(0, zhSymSpace, MotionEvent.ACTION_DOWN)
        send(0, zhSymSpace, MotionEvent.ACTION_UP)
        assertEquals(3, spaceCount)
        assertEquals(Plane.LETTERS, onMain { view.plane })
    }

    @Test
    fun kaomojiKeyOpensTheStripAndSelectionCommits() {
        onMain { view.setInputMode(InputMode.CHINESE_PINYIN) }

        val numbers = keyCenter("switch_numbers", Plane.LETTERS, InputMode.CHINESE_PINYIN)
        send(0, numbers, MotionEvent.ACTION_DOWN)
        send(0, numbers, MotionEvent.ACTION_UP)

        val symbols = keyCenter("switch_symbols", Plane.NUMBERS, InputMode.CHINESE_PINYIN)
        send(0, symbols, MotionEvent.ACTION_DOWN)
        send(0, symbols, MotionEvent.ACTION_UP)

        val kaomoji = KeyboardLayout.rows(Plane.SYMBOLS, InputMode.CHINESE_PINYIN)
            .flatten()
            .first { it.id == "kaomoji" }
        val point = pointOf(kaomoji)
        send(0, point, MotionEvent.ACTION_DOWN)
        assertEquals("kaomoji", onMain { view.popupController.calloutKey?.key?.id })
        send(0, point, MotionEvent.ACTION_UP)
        assertEquals(null, onMain { view.popupController.calloutKey })

        assertEquals(1, kaomojiOpened)
        assertEquals(Plane.LETTERS, onMain { view.plane })
        assertEquals(KeyboardView.StripMode.KAOMOJI, onMain { view.stripMode })
        assertEquals(listOf("(^_^)", "(T_T)"), onMain { view.suggestions })

        val barHeight = onMain { view.metrics.suggestionBarHeightPx }
        val chevron = onMain {
            Point(
                view.metrics.widthPx - view.metrics.strip.expandWidthPx / 2f,
                barHeight / 2f,
            )
        }
        send(0, chevron, MotionEvent.ACTION_DOWN)
        send(0, chevron, MotionEvent.ACTION_UP)
        assertTrue(onMain { view.isChinesePanelExpanded() })

        send(0, chevron, MotionEvent.ACTION_DOWN)
        send(0, chevron, MotionEvent.ACTION_UP)
        SystemClock.sleep(250)
        waitForPanelCollapse()
        assertFalse(onMain { view.isChinesePanelExpanded() })

        val cellCenter = onMain {
            val bounds = view.chineseCellRectForTest(0, barHeight)!!
            Point(bounds.centerX(), barHeight / 2f)
        }
        send(0, cellCenter, MotionEvent.ACTION_DOWN)
        send(0, cellCenter, MotionEvent.ACTION_UP)

        assertEquals(listOf("(^_^)"), kaomojiSelections)
    }

    private fun waitForLongPress() {
        SystemClock.sleep(500)
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
    }

    private data class Point(val x: Float, val y: Float)

    private fun keyCenter(
        id: String,
        plane: Plane = Plane.LETTERS,
        mode: InputMode = InputMode.ENGLISH,
    ): Point {
        val key = KeyboardLayout.rows(plane, mode)
            .flatten()
            .first { it.id == id }
        return pointOf(key)
    }

    private fun pointOf(key: KeySpec): Point = Point(
        x = (key.xRef + key.widthRef / 2f) * metrics.scaleX,
        y = metrics.keyAreaTopPx + (key.row + 0.5f) * metrics.rowPitchPx,
    )

    private fun keyOf(
        char: String,
        plane: Plane,
        mode: InputMode = InputMode.ENGLISH,
    ): KeySpec =
        KeyboardLayout.rows(plane, mode)
            .flatten()
            .first { it.chars.firstOrNull() == char }

    private fun keyOfType(
        type: KeyType,
        plane: Plane,
        mode: InputMode = InputMode.ENGLISH,
    ): KeySpec =
        KeyboardLayout.rows(plane, mode)
            .flatten()
            .first { it.type == type }

    private fun rowTopY(row: Int): Float =
        metrics.keyAreaTopPx + row * metrics.rowPitchPx

    private fun rowCenterY(row: Int): Float =
        rowTopY(row) + metrics.keyHeightPx / 2f

    private fun send(
        pointer0Id: Int,
        pointer0: Point?,
        action: Int,
        pointer1: Point? = null,
        pointer1Id: Int = 1,
        eventTime: Long = SystemClock.uptimeMillis(),
        pointerActionIndex: Int? = null,
    ) {
        val ids = mutableListOf(pointer0Id)
        val points = mutableListOf<Point>()
        if (pointer0 != null) points += pointer0
        if (pointer1 != null) {
            ids += pointer1Id
            points += pointer1
        }
        val actionIndex = pointerActionIndex ?: if (action == MotionEvent.ACTION_POINTER_DOWN ||
            action == MotionEvent.ACTION_POINTER_UP
        ) {
            1
        } else {
            0
        }
        val event = MotionEvent.obtain(
            events.firstOrNull()?.downTime ?: eventTime,
            eventTime,
            action or (actionIndex shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),
            ids.size,
            ids.map {
                MotionEvent.PointerProperties().apply {
                    id = it
                    toolType = MotionEvent.TOOL_TYPE_FINGER
                }
            }.toTypedArray(),
            points.map {
                MotionEvent.PointerCoords().apply {
                    x = it.x
                    y = it.y
                    pressure = 1f
                    size = 1f
                }
            }.toTypedArray(),
            0,
            0,
            1f,
            1f,
            0,
            0,
            InputDevice.SOURCE_TOUCHSCREEN,
            0,
        )
        events += event
        onMain { view.onTouchEvent(event) }
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            events.forEach { it.recycle() }
            events.clear()
        }
    }

    private fun <T> onMain(block: () -> T): T {
        var result: Any? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync { result = block() }
        @Suppress("UNCHECKED_CAST")
        return result as T
    }
}
