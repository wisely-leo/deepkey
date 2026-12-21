package com.copydeep.deepkey

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.RectF
import android.os.SystemClock
import android.text.InputType
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.copydeep.deepkey.ime.EditorContext
import com.copydeep.deepkey.ime.InputSession
import com.copydeep.deepkey.ime.SuggestionCoordinator
import com.copydeep.deepkey.ime.chinese.PendingChineseEngine
import com.copydeep.deepkey.core.model.PinyinTapHint
import com.copydeep.deepkey.ime.prediction.AssetLexicon
import com.copydeep.deepkey.ime.prediction.EnglishPredictor
import com.copydeep.deepkey.packs.enqwerty.EnAccentRows
import com.copydeep.deepkey.packs.enqwerty.EnQwertyPack
import com.copydeep.deepkey.core.model.FullPageId
import com.copydeep.deepkey.core.model.KeyboardPackId
import com.copydeep.deepkey.core.model.KeySpec
import com.copydeep.deepkey.core.model.KeyType
import com.copydeep.deepkey.core.spi.GlobalImeEvent
import com.copydeep.deepkey.core.spi.PackKeyEvent
import com.copydeep.deepkey.keyboard.KeyboardMetrics
import com.copydeep.deepkey.keyboard.KeyboardView
import com.copydeep.deepkey.keyboard.candidate.StripMode
import com.copydeep.deepkey.keyboard.style.KeyboardEnvironment
import com.copydeep.deepkey.core.model.Plane
import com.copydeep.deepkey.core.model.ShiftState
import com.copydeep.deepkey.keyboard.popup.LanguageMenuGeometry
import com.copydeep.deepkey.keyboard.style.KeyboardSettings
import com.copydeep.deepkey.keyboard.theme.KeyboardTheme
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
    private val committedHints = mutableListOf<PinyinTapHint?>()
    private val accentCommitted = mutableListOf<String>()
    private var spaceCount = 0
    private var deleteCount = 0
    private var deleteRepeatEndCount = 0
    private var returnCount = 0
    private val cursorMoves = mutableListOf<Int>()
    private var trackpadEnds = 0
    private val suggestionClicks = mutableListOf<Int>()
    private val candidateClicks = mutableListOf<Int>()
    private val chinesePredictionSelections = mutableListOf<String>()
    private var planeChanges = 0
    private var shiftChanges = 0
    private var languageSwitches = 0
    private var emojiSelections = 0
    private var clipboardSelections = 0
    private var hideSelections = 0
    private var kaomojiOpened = 0
    private val kaomojiSelections = mutableListOf<String>()
    private val events = mutableListOf<MotionEvent>()

    private val listener = object : KeyboardView.Listener {
        override fun onPackEvent(event: PackKeyEvent): Boolean {
            when (event) {
                is PackKeyEvent.CharTap -> {
                    committedHints += event.tapHint
                    committed += event.text
                }
                is PackKeyEvent.AccentSelected -> accentCommitted += event.text
                is PackKeyEvent.Delete -> {
                    deleteCount++
                    return true
                }
                PackKeyEvent.DeleteRepeatEnded -> deleteRepeatEndCount++
                PackKeyEvent.Space -> spaceCount++
                PackKeyEvent.Return -> returnCount++
                PackKeyEvent.KaomojiOpen -> {
                    kaomojiOpened++
                    view.setKaomojiCandidates(listOf("(^_^)", "(T_T)"))
                }
                is PackKeyEvent.KaomojiSelected -> kaomojiSelections += event.text
                is PackKeyEvent.MoveCursor -> cursorMoves += event.direction
                PackKeyEvent.TrackpadEnded -> trackpadEnds++
                is PackKeyEvent.SuggestionSelected -> suggestionClicks += event.index
                is PackKeyEvent.CandidateSelected -> candidateClicks += event.index
                is PackKeyEvent.PredictionSelected -> chinesePredictionSelections += event.text
                is PackKeyEvent.PageChanged -> planeChanges++
                is PackKeyEvent.ShiftChanged -> shiftChanges++
                PackKeyEvent.KaomojiClosed,
                PackKeyEvent.SyllableBreak,
                is PackKeyEvent.Custom,
                -> return false
            }
            return true
        }

        override fun onGlobalEvent(event: GlobalImeEvent) {
            when (event) {
                GlobalImeEvent.SwitchNextKeyboard -> languageSwitches++
                is GlobalImeEvent.OpenFullPage -> when (event.pageId) {
                    FullPageId.EMOJI -> emojiSelections++
                    FullPageId.CLIPBOARD -> clipboardSelections++
                }
                GlobalImeEvent.HideKeyboard -> hideSelections++
                else -> Unit
            }
        }
    }

    @Before
    fun setUp() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        val width = context.resources.displayMetrics.widthPixels
        metrics = KeyboardMetrics.compute(width, context.resources.displayMetrics.density)
        onMain {
            val keyboard = createTestKeyboardView(context)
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
    fun landscapeOuterBlankWingsNeverSnapToEdgeKeys() {
        val landscapeEnv = KeyboardEnvironment.synthetic(
            windowWidthPx = 2800,
            density = 3.5f,
            displayWidthPx = 2800,
            displayHeightPx = 1272,
            landscape = true,
        )
        onMain {
            view.setEnvironmentOverrideForTest(landscapeEnv)
            view.measure(
                View.MeasureSpec.makeMeasureSpec(landscapeEnv.windowWidthPx, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
            )
            view.layout(0, 0, landscapeEnv.windowWidthPx, view.measuredHeight)
        }
        val lm = onMain { view.metrics }
        val midY = lm.keyAreaTopPx + lm.keyHeightPx * 0.5f
        val contentRight = lm.contentLeftPx + lm.contentWidthPx
        assertTrue("landscape should have left blank wing", lm.contentLeftPx > 20f)
        assertTrue(
            "left blank wing must not resolve to a key",
            onMain { view.findKeyForTest(lm.contentLeftPx - 2f, midY) } == null,
        )
        assertTrue(
            "far left edge must not resolve to a key",
            onMain { view.findKeyForTest(10f, midY) } == null,
        )
        assertTrue(
            "right blank wing must not resolve to a key",
            onMain { view.findKeyForTest(contentRight + 2f, midY) } == null,
        )
        assertTrue(
            "far right edge must not resolve to a key",
            onMain { view.findKeyForTest(lm.widthPx - 10f, midY) } == null,
        )
        assertTrue(
            "top padding in landscape must not resolve to a key",
            onMain { view.findKeyForTest(lm.contentLeftPx + 40f, lm.keyAreaTopPx - 1f) } == null,
        )
        assertTrue(
            "interior edge of leftmost key must resolve",
            onMain { view.findKeyForTest(lm.contentLeftPx + 1f, midY) } != null,
        )
        assertTrue(
            "interior edge of rightmost key must resolve",
            onMain { view.findKeyForTest(contentRight - 1f, midY) } != null,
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

    @Test
    fun deleteRepeatIsExclusiveModalBlockingCandidateAndKeyTapsUntilRelease() {
        onMain {
            view.setSuggestionBarVisible(true)
            view.measure(
                View.MeasureSpec.makeMeasureSpec(metrics.widthPx, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
            )
            view.layout(0, 0, view.measuredWidth, view.measuredHeight)
            view.setSuggestions(listOf("the", "hello", "world"))
        }
        val barMetrics = onMain { view.metrics }
        val keys = testPackRows(Plane.LETTERS, KeyboardPackId.EN_QWERTY).flatten()
        fun barKeyCenter(id: String): Point {
            val spec = keys.first { it.id == id }
            return Point(
                x = (spec.xRef + spec.widthRef / 2f) * barMetrics.scaleX,
                y = barMetrics.keyAreaTopPx + (spec.row + 0.5f) * barMetrics.rowPitchPx,
            )
        }
        val delete = barKeyCenter("delete")
        val letter = barKeyCenter("letter:a")
        val stripCenter = Point(barMetrics.widthPx / 2f, barMetrics.suggestionBarHeightPx / 2f)

        // Before startDelayMs, isDeleteRepeating stays false.
        send(0, delete, MotionEvent.ACTION_DOWN)
        assertFalse(onMain { view.isDeleteRepeating })

        // Wait past startDelayMs (500ms) so hold-repeat activates.
        SystemClock.sleep(620)
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
        assertTrue("delete repeat should be active after startDelayMs", onMain { view.isDeleteRepeating })

        // Second finger tapping candidate strip or letter key is blocked while repeating.
        sendMulti(
            action = MotionEvent.ACTION_POINTER_DOWN,
            actionIndex = 1,
            pointers = listOf(0 to delete, 1 to stripCenter),
        )
        sendMulti(
            action = MotionEvent.ACTION_POINTER_UP,
            actionIndex = 1,
            pointers = listOf(0 to delete, 1 to stripCenter),
        )
        sendMulti(
            action = MotionEvent.ACTION_POINTER_DOWN,
            actionIndex = 1,
            pointers = listOf(0 to delete, 1 to letter),
        )
        sendMulti(
            action = MotionEvent.ACTION_POINTER_UP,
            actionIndex = 1,
            pointers = listOf(0 to delete, 1 to letter),
        )
        assertTrue("candidate tap must be blocked during delete repeat", suggestionClicks.isEmpty())
        assertTrue("letter tap must be blocked during delete repeat", committed.isEmpty())

        // Releasing Delete ends modal repeat and fires onDeleteRepeatEnded once.
        val endsBefore = deleteRepeatEndCount
        send(0, delete, MotionEvent.ACTION_UP)
        assertFalse(onMain { view.isDeleteRepeating })
        assertEquals(endsBefore + 1, deleteRepeatEndCount)

        // Candidate strip and letter keys work again immediately after release.
        send(0, stripCenter, MotionEvent.ACTION_DOWN)
        send(0, stripCenter, MotionEvent.ACTION_UP)
        assertEquals(listOf(1), suggestionClicks)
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
    fun quickTypeSlideUpdatesSelectionHighlightAndAdjacentDividersOnly() {
        for (theme in listOf(KeyboardTheme.Light, KeyboardTheme.Dark)) {
            suggestionClicks.clear()
            onMain {
                view.theme = theme
                view.setPack(KeyboardPackId.EN_QWERTY)
                view.setSuggestionBarVisible(true)
                view.measure(
                    View.MeasureSpec.makeMeasureSpec(metrics.widthPx, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
                )
                view.layout(0, 0, metrics.widthPx, view.measuredHeight)
                view.setSuggestions(listOf("Hi", "Hit", "High"))
            }
            val bar = onMain { view.metrics }
            val cellWidth = bar.contentWidthPx / 3f
            val pillTop = bar.strip.quickTypeHighlightTopInsetPx
            val pillBottom = bar.suggestionBarHeightPx - bar.strip.quickTypeHighlightBottomInsetPx
            val contentMidY = ((pillTop + pillBottom) / 2f).toInt()
            val sampleInsetY = (pillTop + 4f).toInt()
            val div1X = (bar.contentLeftPx + cellWidth).toInt()
            val div2X = (bar.contentLeftPx + 2f * cellWidth).toInt()
            val col0 = Point(bar.contentLeftPx + cellWidth * 0.5f, contentMidY.toFloat())
            val col1 = Point(bar.contentLeftPx + cellWidth * 1.5f, contentMidY.toFloat())
            val col2 = Point(bar.contentLeftPx + cellWidth * 2.5f, contentMidY.toFloat())
            val col0FillX = (bar.contentLeftPx + cellWidth * 0.25f).toInt()
            val col1FillX = (bar.contentLeftPx + cellWidth * 1.25f).toInt()
            val col2FillX = (bar.contentLeftPx + cellWidth * 2.25f).toInt()

            // Press left column -> pill on col 0, divider 1 hidden, divider 2 visible.
            send(0, col0, MotionEvent.ACTION_DOWN)
            val bmp0 = renderViewBitmap()
            try {
                assertEquals(theme.suggestionPressed, bmp0.getPixel(col0FillX, sampleInsetY))
                assertEquals(theme.background, bmp0.getPixel(col0FillX, 1))
                assertFalse(
                    "divider 1 should be hidden while col 0 is pressed",
                    hasColorInXBand(bmp0, div1X, contentMidY, theme.suggestionDivider),
                )
                assertEquals(theme.suggestionDivider, bmp0.getPixel(div2X, contentMidY))
            } finally {
                bmp0.recycle()
            }

            // Slide to middle column -> pill on col 1, both dividers hidden.
            send(0, col1, MotionEvent.ACTION_MOVE)
            val bmp1 = renderViewBitmap()
            try {
                assertEquals(theme.background, bmp1.getPixel(col0FillX, sampleInsetY))
                assertEquals(theme.suggestionPressed, bmp1.getPixel(col1FillX, sampleInsetY))
                assertFalse(
                    "divider 1 should be hidden while col 1 is pressed",
                    hasColorInXBand(bmp1, div1X, contentMidY, theme.suggestionDivider),
                )
                assertFalse(
                    "divider 2 should be hidden while col 1 is pressed",
                    hasColorInXBand(bmp1, div2X, contentMidY, theme.suggestionDivider),
                )
            } finally {
                bmp1.recycle()
            }

            // Slide to right column -> pill on col 2, divider 1 restored, divider 2 hidden.
            send(0, col2, MotionEvent.ACTION_MOVE)
            val bmp2 = renderViewBitmap()
            try {
                assertEquals(theme.suggestionPressed, bmp2.getPixel(col2FillX, sampleInsetY))
                assertEquals(theme.suggestionDivider, bmp2.getPixel(div1X, contentMidY))
                assertFalse(
                    "divider 2 should be hidden while col 2 is pressed",
                    hasColorInXBand(bmp2, div2X, contentMidY, theme.suggestionDivider),
                )
            } finally {
                bmp2.recycle()
            }

            // Release on right column -> commits suggestion 2.
            send(0, col2, MotionEvent.ACTION_UP)
            assertEquals(listOf(2), suggestionClicks)
        }
    }

    @Test
    fun quickTypeTapStartsCrossfadeOnOtherChangedSlotsAndCompletes() {
        val originalListener = listener
        onMain {
            view.listener = object : KeyboardView.Listener by originalListener {
                override fun onPackEvent(event: PackKeyEvent): Boolean {
                    if (event is PackKeyEvent.SuggestionSelected) {
                        suggestionClicks += event.index
                        view.setSuggestions(listOf("first", "only", "most"))
                        return true
                    }
                    return originalListener.onPackEvent(event)
                }
            }
            view.setPack(KeyboardPackId.EN_QWERTY)
            view.setSuggestionBarVisible(true)
            view.measure(
                View.MeasureSpec.makeMeasureSpec(metrics.widthPx, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
            )
            view.layout(0, 0, metrics.widthPx, view.measuredHeight)
            view.setSuggestions(listOf("I", "The", "I'm"))
        }
        val bar = onMain { view.metrics }
        val mid = Point(bar.contentLeftPx + bar.contentWidthPx * 0.5f, bar.suggestionBarHeightPx * 0.5f)
        send(0, mid, MotionEvent.ACTION_DOWN)
        send(0, mid, MotionEvent.ACTION_UP)

        assertEquals(listOf(1), suggestionClicks)
        assertTrue("picking suggestion should start crossfade", onMain { view.isQuickTypeFadeActiveForTest() })
        assertEquals(1, onMain { view.quickTypeFade.snappedSlot })

        val deadline = SystemClock.uptimeMillis() + 800L
        while (SystemClock.uptimeMillis() < deadline && onMain { view.isQuickTypeFadeActiveForTest() }) {
            SystemClock.sleep(16L)
        }
        assertFalse("crossfade should complete cleanly", onMain { view.isQuickTypeFadeActiveForTest() })
        assertTrue(onMain { view.quickTypeFade.previousSuggestions.isEmpty() })
    }

    @Test
    fun chineseStripAndExpandedPanelOverscrollAndSpringBack() {
        // Short candidate list (maxScroll == 0): strip still rubber-bands and springs back to 0.
        val shortBar = showChineseCandidates(listOf("你好", "泥好", "拟好"))
        val stripY = shortBar.suggestionBarHeightPx * 0.5f
        val x0 = shortBar.contentLeftPx + shortBar.contentWidthPx * 0.2f
        val x1 = shortBar.contentLeftPx + shortBar.contentWidthPx * 0.65f
        send(0, Point(x0, stripY), MotionEvent.ACTION_DOWN)
        send(0, Point(x1, stripY), MotionEvent.ACTION_MOVE)
        val stripOverscroll = onMain { view.chineseStripScrollForTest() }
        assertTrue("short Chinese strip should rubber-band below 0: $stripOverscroll", stripOverscroll < -10f)
        send(0, Point(x1, stripY), MotionEvent.ACTION_UP)
        var deadline = SystemClock.uptimeMillis() + 800L
        while (SystemClock.uptimeMillis() < deadline &&
            kotlin.math.abs(onMain { view.chineseStripScrollForTest() }) > 1f
        ) {
            SystemClock.sleep(16L)
        }
        assertEquals(0f, onMain { view.chineseStripScrollForTest() }, 1f)

        // Expanded panel: dragging down at top rubber-bands below 0 and springs back to 0.
        val labels = List(14) { "词$it" }
        val panelBar = showChineseCandidates(labels)
        val chevron = Point(
            panelBar.contentLeftPx + panelBar.contentWidthPx - panelBar.strip.expandWidthPx / 2f,
            panelBar.suggestionBarHeightPx / 2f,
        )
        send(0, chevron, MotionEvent.ACTION_DOWN)
        send(0, chevron, MotionEvent.ACTION_UP)
        val header = onMain { view.chinesePanelHeaderHeightForTest() }
        val px = panelBar.contentLeftPx + panelBar.contentWidthPx * 0.4f
        val py0 = header + 40f
        val py1 = header + 240f
        send(0, Point(px, py0), MotionEvent.ACTION_DOWN)
        send(0, Point(px, py1), MotionEvent.ACTION_MOVE)
        val panelOverscroll = onMain { view.chinesePanelScrollForTest() }
        assertTrue("expanded panel should rubber-band below 0: $panelOverscroll", panelOverscroll < -10f)
        send(0, Point(px, py1), MotionEvent.ACTION_UP)
        deadline = SystemClock.uptimeMillis() + 800L
        while (SystemClock.uptimeMillis() < deadline &&
            kotlin.math.abs(onMain { view.chinesePanelScrollForTest() }) > 1f
        ) {
            SystemClock.sleep(16L)
        }
        assertEquals(0f, onMain { view.chinesePanelScrollForTest() }, 1f)
    }

    @Test
    fun chineseCandidatePressKeepsPrimaryUnchangedAndMatchesOtherCells() {
        for (theme in listOf(KeyboardTheme.Light, KeyboardTheme.Dark)) {
            candidateClicks.clear()
            onMain { view.theme = theme }
            val bar = showChineseCandidates(listOf("你好", "泥好", "拟好", "逆好", "尼好", "腻好", "妮好"))
            val cell0 = chineseCellRect(0, bar.suggestionBarHeightPx)
            val cell1 = chineseCellRect(1, bar.suggestionBarHeightPx)
            val sampleY = (bar.strip.selectedInsetPx + 4f).toInt()
            val sample0X = (cell0.left + cell0.width() * 0.25f).toInt()
            val sample1X = (cell1.left + cell1.width() * 0.25f).toInt()

            val idleBmp = renderViewBitmap()
            val primaryColor = try {
                idleBmp.getPixel(sample0X, sampleY)
            } finally {
                idleBmp.recycle()
            }
            assertTrue("primary candidate must stand out from bar background", primaryColor != theme.background)

            // Pressing the auto-selected first candidate must not change its color.
            send(0, Point(cell0.centerX(), cell0.centerY()), MotionEvent.ACTION_DOWN)
            val press0Bmp = renderViewBitmap()
            try {
                assertEquals(primaryColor, press0Bmp.getPixel(sample0X, sampleY))
            } finally {
                press0Bmp.recycle()
            }
            send(0, Point(cell0.centerX(), cell0.centerY()), MotionEvent.ACTION_UP)

            // Pressing another candidate draws the exact same highlight while keeping index 0.
            send(0, Point(cell1.centerX(), cell1.centerY()), MotionEvent.ACTION_DOWN)
            val press1Bmp = renderViewBitmap()
            try {
                assertEquals(primaryColor, press1Bmp.getPixel(sample0X, sampleY))
                assertEquals(primaryColor, press1Bmp.getPixel(sample1X, sampleY))
            } finally {
                press1Bmp.recycle()
            }
            send(0, Point(cell1.centerX(), cell1.centerY()), MotionEvent.ACTION_UP)

            // Expanded panel: row 0 primary stays unchanged on press and matches row 0 other cell.
            val chevron = Point(
                bar.contentLeftPx + bar.contentWidthPx - bar.strip.expandWidthPx / 2f,
                bar.suggestionBarHeightPx / 2f,
            )
            send(0, chevron, MotionEvent.ACTION_DOWN)
            send(0, chevron, MotionEvent.ACTION_UP)
            val panelCell0 = onMain { view.chinesePanelCellRectForTest(0)!! }
            val panelCell1 = onMain { view.chinesePanelCellRectForTest(1)!! }
            val panelSampleY = (panelCell0.top + bar.strip.selectedInsetPx + 4f).toInt()
            val p0X = (panelCell0.left + panelCell0.width() * 0.25f).toInt()
            val p1X = (panelCell1.left + panelCell1.width() * 0.25f).toInt()

            val panelIdleBmp = renderViewBitmap()
            val panelPrimaryColor = try {
                panelIdleBmp.getPixel(p0X, panelSampleY)
            } finally {
                panelIdleBmp.recycle()
            }
            assertTrue("panel primary must stand out from panelBackground", panelPrimaryColor != theme.panelBackground)

            // Pressing the expanded panel's row-0 primary candidate keeps its color unchanged.
            send(0, Point(panelCell0.centerX(), panelCell0.centerY()), MotionEvent.ACTION_DOWN)
            val panelPress0Bmp = renderViewBitmap()
            try {
                assertEquals(panelPrimaryColor, panelPress0Bmp.getPixel(p0X, panelSampleY))
            } finally {
                panelPress0Bmp.recycle()
            }
            // Dragging off onto the bottom area cancels without collapsing the panel.
            send(0, Point(panelCell0.centerX(), bar.totalHeightPx - 1f), MotionEvent.ACTION_MOVE)
            send(0, Point(panelCell0.centerX(), bar.totalHeightPx - 1f), MotionEvent.ACTION_UP)

            send(0, Point(panelCell1.centerX(), panelCell1.centerY()), MotionEvent.ACTION_DOWN)
            val panelPress1Bmp = renderViewBitmap()
            try {
                assertEquals(panelPrimaryColor, panelPress1Bmp.getPixel(p0X, panelSampleY))
                assertEquals(panelPrimaryColor, panelPress1Bmp.getPixel(p1X, panelSampleY))
            } finally {
                panelPress1Bmp.recycle()
            }
            send(0, Point(panelCell1.centerX(), panelCell1.centerY()), MotionEvent.ACTION_UP)
        }
    }

    private fun renderViewBitmap(): Bitmap = onMain {
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        bitmap
    }

    private fun hasColorInXBand(
        bitmap: Bitmap,
        centerX: Int,
        y: Int,
        color: Int,
        halfRadius: Int = 2,
    ): Boolean {
        val start = (centerX - halfRadius).coerceAtLeast(0)
        val end = (centerX + halfRadius).coerceAtMost(bitmap.width - 1)
        for (x in start..end) {
            if (bitmap.getPixel(x, y) == color) return true
        }
        return false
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
    fun holdingNumberSwitchIgnoresSecondFingerSymbolsTapAndKeepsPrimaryHoldIntact() {
        val switch = keyCenter("switch_numbers")
        val symbols = pointOf(keyOfType(KeyType.SWITCH_SYMBOLS, Plane.NUMBERS))
        val digit1 = pointOf(keyOf("1", Plane.NUMBERS))

        // Finger 0 holds 123 -> opens NUMBERS.
        send(0, switch, MotionEvent.ACTION_DOWN)
        assertEquals(Plane.NUMBERS, onMain { view.plane })

        // Finger 1 taps #+= while Finger 0 holds 123 -> ignored; plane stays NUMBERS.
        send(0, switch, MotionEvent.ACTION_POINTER_DOWN, pointer1 = symbols)
        send(0, switch, MotionEvent.ACTION_POINTER_UP, pointer1 = symbols)
        assertEquals("second-finger #+= must be ignored while holding 123", Plane.NUMBERS, onMain { view.plane })

        // Finger 1 taps '1' as a chord, then Finger 0 lifts -> commits "1" and returns to LETTERS.
        send(0, switch, MotionEvent.ACTION_POINTER_DOWN, pointer1 = digit1)
        send(0, switch, MotionEvent.ACTION_POINTER_UP, pointer1 = digit1)
        send(0, switch, MotionEvent.ACTION_UP)

        assertEquals(listOf("1"), committed)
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

        val firstOption = EnAccentRows.forBase("u")!!.left.first()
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

        val firstOption = EnAccentRows.forBase("0")!!.left.first()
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

        val firstOption = EnAccentRows.forBase("0")!!.left.first()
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

        val firstOption = EnAccentRows.forBase("E")!!.left.first()
        send(0, Point(0f, e.y), MotionEvent.ACTION_MOVE)
        send(0, Point(0f, e.y), MotionEvent.ACTION_UP)

        assertEquals(listOf(firstOption), accentCommitted)
        assertTrue("Shift slide also committed a key: $committed", committed.isEmpty())
        assertEquals(ShiftState.OFF, onMain { view.shiftState })
    }

    @Test
    fun accentSelectionReportsTheAccentListener() {
        val e = keyCenter("letter:e")
        val firstOption = EnAccentRows.forBase("e")!!.left.first()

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
        val firstOption = EnAccentRows.forBase("e")!!.left.first()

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
        val firstOption = EnAccentRows.forBase("E")!!.left.first()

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
        val eKey = testPackRows(Plane.LETTERS, KeyboardPackId.EN_QWERTY)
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
        assertEquals(1, trackpadEnds)
    }

    @Test
    fun spaceTrackpadFreezesAutoCapsUntilReleaseAndNeverHighlightsShift() {
        val space = keyCenter("space")
        val shift = keyCenter("shift")

        onMain {
            view.setAutoCaps(false)
            assertEquals(ShiftState.OFF, view.shiftState)
        }

        // Activate trackpad, drag directly over Shift, and simulate AutoCaps
        // triggering mid-drag when the cursor sweeps past offset 0.
        send(0, space, MotionEvent.ACTION_DOWN)
        waitForLongPress()
        send(0, shift, MotionEvent.ACTION_MOVE)
        onMain {
            assertTrue(view.isTrackpadActive)
            view.setAutoCaps(true)
            assertEquals(
                "AutoCaps must stay frozen while trackpad is active",
                ShiftState.OFF,
                view.shiftState,
            )
            assertEquals(0, trackpadEnds)
        }

        // Lifting ends the trackpad and notifies the service to re-sync AutoCaps.
        send(0, shift, MotionEvent.ACTION_UP)
        onMain {
            assertFalse(view.isTrackpadActive)
            assertEquals(1, trackpadEnds)
            view.setAutoCaps(true)
            assertEquals(ShiftState.SHIFT, view.shiftState)
        }

        // A plain Space tap never triggers onTrackpadEnded.
        send(0, space, MotionEvent.ACTION_DOWN)
        send(0, space, MotionEvent.ACTION_UP)
        assertEquals(1, spaceCount)
        assertEquals(1, trackpadEnds)
    }

    @Test
    fun spaceTrackpadFadesQuickTypeTextWhileKeepingDividers() {
        for (theme in listOf(KeyboardTheme.Light, KeyboardTheme.Dark)) {
            onMain {
                view.theme = theme
                view.setPack(KeyboardPackId.EN_QWERTY)
                view.setSuggestionBarVisible(true)
                view.measure(
                    View.MeasureSpec.makeMeasureSpec(metrics.widthPx, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
                )
                view.layout(0, 0, metrics.widthPx, view.measuredHeight)
                view.setSuggestions(listOf("Hello", "World", "Today"))
            }
            val bar = onMain { view.metrics }
            val cellWidth = bar.contentWidthPx / 3f
            val pillTop = bar.strip.quickTypeHighlightTopInsetPx
            val pillBottom = bar.suggestionBarHeightPx - bar.strip.quickTypeHighlightBottomInsetPx
            val contentMidY = ((pillTop + pillBottom) / 2f).toInt()
            val div1X = (bar.contentLeftPx + cellWidth).toInt()
            val div2X = (bar.contentLeftPx + 2f * cellWidth).toInt()
            val barHeightInt = bar.suggestionBarHeightPx.toInt()
            val spaceKey = testPackRows(Plane.LETTERS, KeyboardPackId.EN_QWERTY)
                .flatten()
                .first { it.id == "space" }
            val space = Point(
                x = bar.contentLeftPx + (spaceKey.xRef + spaceKey.widthRef / 2f) * bar.scaleX,
                y = bar.keyAreaTopPx + (spaceKey.row + 0.5f) * bar.rowPitchPx,
            )

            // Before trackpad: every QuickType slot draws ink and both dividers exist.
            val beforeBmp = renderViewBitmap()
            try {
                for (col in 0..2) {
                    assertTrue(
                        "col $col text missing before trackpad",
                        hasNonBackgroundInRect(
                            beforeBmp,
                            (bar.contentLeftPx + col * cellWidth + 6f).toInt(),
                            4,
                            (bar.contentLeftPx + (col + 1) * cellWidth - 6f).toInt(),
                            barHeightInt - 4,
                            theme.background,
                        ),
                    )
                }
                assertTrue(hasColorInXBand(beforeBmp, div1X, contentMidY, theme.suggestionDivider))
                assertTrue(hasColorInXBand(beforeBmp, div2X, contentMidY, theme.suggestionDivider))
            } finally {
                beforeBmp.recycle()
            }

            // Activate trackpad and let the 140ms fade complete.
            send(0, space, MotionEvent.ACTION_DOWN)
            waitForLongPress()
            waitForTrackpadFade(target = 1f)

            val activeBmp = renderViewBitmap()
            try {
                for (col in 0..2) {
                    assertFalse(
                        "col $col text should fade out while trackpad is active",
                        hasNonBackgroundInRect(
                            activeBmp,
                            (bar.contentLeftPx + col * cellWidth + 6f).toInt(),
                            4,
                            (bar.contentLeftPx + (col + 1) * cellWidth - 6f).toInt(),
                            barHeightInt - 4,
                            theme.background,
                        ),
                    )
                }
                assertTrue(
                    "divider 1 must remain visible while trackpad is active",
                    hasColorInXBand(activeBmp, div1X, contentMidY, theme.suggestionDivider),
                )
                assertTrue(
                    "divider 2 must remain visible while trackpad is active",
                    hasColorInXBand(activeBmp, div2X, contentMidY, theme.suggestionDivider),
                )
            } finally {
                activeBmp.recycle()
            }

            // Release trackpad and let the 140ms fade restore the labels.
            send(0, space, MotionEvent.ACTION_UP)
            waitForTrackpadFade(target = 0f)

            val afterBmp = renderViewBitmap()
            try {
                for (col in 0..2) {
                    assertTrue(
                        "col $col text should fade back in after trackpad ends",
                        hasNonBackgroundInRect(
                            afterBmp,
                            (bar.contentLeftPx + col * cellWidth + 6f).toInt(),
                            4,
                            (bar.contentLeftPx + (col + 1) * cellWidth - 6f).toInt(),
                            barHeightInt - 4,
                            theme.background,
                        ),
                    )
                }
            } finally {
                afterBmp.recycle()
            }
        }
    }

    @Test
    fun spaceTrackpadFadesChineseStripAndDefersSuggestionRefresh() {
        onMain {
            view.theme = KeyboardTheme.Dark
            view.setPack(KeyboardPackId.ZH_QWERTY)
            view.setSuggestionBarVisible(true)
            view.measure(
                View.MeasureSpec.makeMeasureSpec(metrics.widthPx, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
            )
            view.layout(0, 0, metrics.widthPx, view.measuredHeight)
            view.setChineseCandidates(listOf("你好", "泥嚎", "拟好"))
        }
        val bar = onMain { view.metrics }
        val barHeightInt = bar.suggestionBarHeightPx.toInt()
        val spaceKey = testPackRows(Plane.LETTERS, KeyboardPackId.ZH_QWERTY)
            .flatten()
            .first { it.id == "space" }
        val space = Point(
            x = bar.contentLeftPx + (spaceKey.xRef + spaceKey.widthRef / 2f) * bar.scaleX,
            y = bar.keyAreaTopPx + (spaceKey.row + 0.5f) * bar.rowPitchPx,
        )

        val beforeBmp = renderViewBitmap()
        try {
            assertTrue(
                "Chinese candidate strip should draw text/highlight/chevron before trackpad",
                hasNonBackgroundInRect(
                    beforeBmp,
                    bar.contentLeftPx.toInt(),
                    2,
                    (bar.contentLeftPx + bar.contentWidthPx).toInt() - 1,
                    barHeightInt - 2,
                    KeyboardTheme.Dark.background,
                ),
            )
        } finally {
            beforeBmp.recycle()
        }

        // Activate trackpad: candidate text, primary pill, and chevron must all fade completely.
        send(0, space, MotionEvent.ACTION_DOWN)
        waitForLongPress()
        waitForTrackpadFade(target = 1f)

        val activeBmp = renderViewBitmap()
        try {
            assertFalse(
                "Chinese candidate strip must be completely clear once trackpad fade completes",
                hasNonBackgroundInRect(
                    activeBmp,
                    bar.contentLeftPx.toInt(),
                    2,
                    (bar.contentLeftPx + bar.contentWidthPx).toInt() - 1,
                    barHeightInt - 2,
                    KeyboardTheme.Dark.background,
                ),
            )
        } finally {
            activeBmp.recycle()
        }

        // Verify SuggestionCoordinator performs zero getTextBeforeCursor IPCs while trackpad is active.
        var beforeCalls = 0
        var fakeTextBefore = "hel"
        val fakeIc = object : BaseInputConnection(view, false) {
            override fun getTextBeforeCursor(n: Int, flags: Int): CharSequence {
                beforeCalls++
                return fakeTextBefore
            }
        }
        val info = EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT }
        val session = InputSession(
            EnglishPredictor(AssetLexicon.load(context)),
            PendingChineseEngine(),
        ).apply { updateEditorPolicy(info) }
        val coordinator = SuggestionCoordinator(
            viewProvider = { view },
            sessionProvider = { session },
            editorContextProvider = { EditorContext.from(info) },
            capabilitiesProvider = { EnQwertyPack.capabilities },
            connectionProvider = { fakeIc },
        )

        onMain {
            assertTrue(view.isTrackpadActive)
            coordinator.refresh()
            assertEquals(
                "SuggestionCoordinator must skip context reads while trackpad is active",
                0,
                beforeCalls,
            )
        }

        // Releasing trackpad restores the strip and allows refresh to recompute at the final cursor.
        send(0, space, MotionEvent.ACTION_UP)
        waitForTrackpadFade(target = 0f)
        onMain {
            view.setPack(KeyboardPackId.EN_QWERTY)
            fakeTextBefore = "wor"
            coordinator.refresh()
            assertTrue(
                "SuggestionCoordinator should recompute once trackpad ends",
                beforeCalls > 0,
            )
        }
        session.close()
    }

    private fun waitForTrackpadFade(target: Float) {
        val deadline = SystemClock.uptimeMillis() + 600L
        while (SystemClock.uptimeMillis() < deadline) {
            if (onMain { view.trackpadFadeProgressForTest() == target }) return
            SystemClock.sleep(16)
        }
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
        assertEquals(target, onMain { view.trackpadFadeProgressForTest() }, 0.001f)
    }

    private fun hasNonBackgroundInRect(
        bitmap: Bitmap,
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
        backgroundColor: Int,
    ): Boolean {
        val x0 = left.coerceIn(0, bitmap.width - 1)
        val x1 = right.coerceIn(0, bitmap.width - 1)
        val y0 = top.coerceIn(0, bitmap.height - 1)
        val y1 = bottom.coerceIn(0, bitmap.height - 1)
        for (y in y0..y1) {
            for (x in x0..x1) {
                if (bitmap.getPixel(x, y) != backgroundColor) return true
            }
        }
        return false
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
            view.setPack(KeyboardPackId.ZH_QWERTY)
            view.setChineseComposing(true)
        }
        val space = keyCenter("space", Plane.LETTERS, KeyboardPackId.ZH_QWERTY)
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
            view.setPack(KeyboardPackId.ZH_QWERTY)
            view.setChineseComposing(true)
            view.setReturnKey("搜索", active = true)
        }
        assertEquals("确认", onMain { view.returnLabelForTest() })
        assertFalse("确认 must keep the normal colour", onMain { view.returnActiveForTest() })

        onMain { view.setChineseComposing(false) }
        assertEquals("搜索", onMain { view.returnLabelForTest() })
        assertTrue(onMain { view.returnActiveForTest() })
    }

    @Test
    fun chineseInputStatePersistsAcrossPlanesAndStaysOnPageAfterSelectOrConfirm() {
        onMain {
            view.setPack(KeyboardPackId.ZH_QWERTY)
            view.setChineseComposing(true)
            view.setReturnKey("搜索", active = true)
        }
        val spacePos = keyCenter("space", Plane.LETTERS, KeyboardPackId.ZH_QWERTY)
        assertEquals("选定", onMain { view.findKeyForTest(spacePos.x, spacePos.y)?.key?.label })
        assertEquals("确认", onMain { view.returnLabelForTest() })
        assertFalse(onMain { view.returnActiveForTest() })

        // Switching to numbers while composing keeps Space=选定 and Return=确认.
        val numbers = keyCenter("switch_numbers", Plane.LETTERS, KeyboardPackId.ZH_QWERTY)
        send(0, numbers, MotionEvent.ACTION_DOWN)
        send(0, numbers, MotionEvent.ACTION_UP)
        assertEquals(Plane.NUMBERS, onMain { view.plane })
        assertEquals("选定", onMain { view.findKeyForTest(spacePos.x, spacePos.y)?.key?.label })
        assertEquals("确认", onMain { view.returnLabelForTest() })
        assertFalse(onMain { view.returnActiveForTest() })

        // Switching to symbols while composing also keeps Space=选定 and Return=确认.
        val symbols = keyCenter("switch_symbols", Plane.NUMBERS, KeyboardPackId.ZH_QWERTY)
        send(0, symbols, MotionEvent.ACTION_DOWN)
        send(0, symbols, MotionEvent.ACTION_UP)
        assertEquals(Plane.SYMBOLS, onMain { view.plane })
        assertEquals("选定", onMain { view.findKeyForTest(spacePos.x, spacePos.y)?.key?.label })
        assertEquals("确认", onMain { view.returnLabelForTest() })
        assertFalse(onMain { view.returnActiveForTest() })

        // Tapping 选定 (Space) on symbols page while composing stays on symbols page.
        val spacesBefore = spaceCount
        send(0, spacePos, MotionEvent.ACTION_DOWN)
        send(0, spacePos, MotionEvent.ACTION_UP)
        assertEquals(spacesBefore + 1, spaceCount)
        assertEquals(Plane.SYMBOLS, onMain { view.plane })

        // Ending composing restores 空格 and blue 搜索 while remaining on symbols page.
        onMain { view.setChineseComposing(false) }
        assertEquals("空格", onMain { view.findKeyForTest(spacePos.x, spacePos.y)?.key?.label })
        assertEquals("搜索", onMain { view.returnLabelForTest() })
        assertTrue(onMain { view.returnActiveForTest() })

        // Idle Space tap on Chinese symbols page still returns to letters.
        send(0, spacePos, MotionEvent.ACTION_DOWN)
        send(0, spacePos, MotionEvent.ACTION_UP)
        assertEquals(Plane.LETTERS, onMain { view.plane })
    }

    @Test
    fun chineseNumberPlaneCommitsTheIdeographicComma() {
        onMain { view.setPack(KeyboardPackId.ZH_QWERTY) }

        val numbers = keyCenter("switch_numbers", Plane.LETTERS, KeyboardPackId.ZH_QWERTY)
        send(0, numbers, MotionEvent.ACTION_DOWN)
        send(0, numbers, MotionEvent.ACTION_UP)

        val comma = testPackRows(Plane.NUMBERS, KeyboardPackId.ZH_QWERTY)
            .flatten()
            .first { it.chars.firstOrNull() == "、" }
        val commaPoint = pointOf(comma)
        send(0, commaPoint, MotionEvent.ACTION_DOWN)
        send(0, commaPoint, MotionEvent.ACTION_UP)

        assertEquals(listOf("、"), committed)
    }

    @Test
    fun chineseJumpKeyReturnsToTheLettersPage() {
        onMain { view.setPack(KeyboardPackId.ZH_QWERTY) }

        val numbers = keyCenter("switch_numbers", Plane.LETTERS, KeyboardPackId.ZH_QWERTY)
        send(0, numbers, MotionEvent.ACTION_DOWN)
        send(0, numbers, MotionEvent.ACTION_UP)

        val point = pointOf(keyOf("、", Plane.NUMBERS, KeyboardPackId.ZH_QWERTY))
        send(0, point, MotionEvent.ACTION_DOWN)
        send(0, point, MotionEvent.ACTION_UP)

        assertEquals(listOf("、"), committed)
        assertEquals(Plane.LETTERS, onMain { view.plane })
    }

    @Test
    fun chineseNonJumpKeyKeepsTheNumberPlane() {
        onMain { view.setPack(KeyboardPackId.ZH_QWERTY) }

        val numbers = keyCenter("switch_numbers", Plane.LETTERS, KeyboardPackId.ZH_QWERTY)
        send(0, numbers, MotionEvent.ACTION_DOWN)
        send(0, numbers, MotionEvent.ACTION_UP)

        val point = pointOf(keyOf("：", Plane.NUMBERS, KeyboardPackId.ZH_QWERTY))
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
        onMain { view.setPack(KeyboardPackId.ZH_QWERTY) }

        val numbers = keyCenter("switch_numbers", Plane.LETTERS, KeyboardPackId.ZH_QWERTY)
        val symbols = keyCenter("switch_symbols", Plane.NUMBERS, KeyboardPackId.ZH_QWERTY)
        send(0, numbers, MotionEvent.ACTION_DOWN)
        send(0, numbers, MotionEvent.ACTION_UP)
        send(0, symbols, MotionEvent.ACTION_DOWN)
        send(0, symbols, MotionEvent.ACTION_UP)

        val apostrophe = pointOf(keyOf("'", Plane.SYMBOLS, KeyboardPackId.ZH_QWERTY))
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
        onMain { view.setPack(KeyboardPackId.ZH_QWERTY) }

        val numbers = keyCenter("switch_numbers", Plane.LETTERS, KeyboardPackId.ZH_QWERTY)
        send(0, numbers, MotionEvent.ACTION_DOWN)
        send(0, numbers, MotionEvent.ACTION_UP)

        val colon = pointOf(keyOf("：", Plane.NUMBERS, KeyboardPackId.ZH_QWERTY))
        send(0, colon, MotionEvent.ACTION_DOWN)
        waitForLongPress()
        assertTrue("colon accent menu did not open", accentActive())
        send(0, colon, MotionEvent.ACTION_UP)
        assertEquals(Plane.NUMBERS, onMain { view.plane })

        val quote = pointOf(keyOf("“", Plane.NUMBERS, KeyboardPackId.ZH_QWERTY))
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

        onMain { view.setPack(KeyboardPackId.ZH_QWERTY) }
        val zhNumbers = keyCenter("switch_numbers", Plane.LETTERS, KeyboardPackId.ZH_QWERTY)
        send(0, zhNumbers, MotionEvent.ACTION_DOWN)
        send(0, zhNumbers, MotionEvent.ACTION_UP)
        val zhNumSpace = pointOf(keyOfType(KeyType.SPACE, Plane.NUMBERS, KeyboardPackId.ZH_QWERTY))
        send(0, zhNumSpace, MotionEvent.ACTION_DOWN)
        send(0, zhNumSpace, MotionEvent.ACTION_UP)
        assertEquals(2, spaceCount)
        assertEquals(Plane.LETTERS, onMain { view.plane })

        send(0, zhNumbers, MotionEvent.ACTION_DOWN)
        send(0, zhNumbers, MotionEvent.ACTION_UP)
        val zhSymbols = keyCenter("switch_symbols", Plane.NUMBERS, KeyboardPackId.ZH_QWERTY)
        send(0, zhSymbols, MotionEvent.ACTION_DOWN)
        send(0, zhSymbols, MotionEvent.ACTION_UP)
        val zhSymSpace = pointOf(keyOfType(KeyType.SPACE, Plane.SYMBOLS, KeyboardPackId.ZH_QWERTY))
        send(0, zhSymSpace, MotionEvent.ACTION_DOWN)
        send(0, zhSymSpace, MotionEvent.ACTION_UP)
        assertEquals(3, spaceCount)
        assertEquals(Plane.LETTERS, onMain { view.plane })
    }

    @Test
    fun kaomojiKeyOpensTheStripAndSelectionCommits() {
        onMain { view.setPack(KeyboardPackId.ZH_QWERTY) }

        val numbers = keyCenter("switch_numbers", Plane.LETTERS, KeyboardPackId.ZH_QWERTY)
        send(0, numbers, MotionEvent.ACTION_DOWN)
        send(0, numbers, MotionEvent.ACTION_UP)

        val symbols = keyCenter("switch_symbols", Plane.NUMBERS, KeyboardPackId.ZH_QWERTY)
        send(0, symbols, MotionEvent.ACTION_DOWN)
        send(0, symbols, MotionEvent.ACTION_UP)

        val kaomoji = testPackRows(Plane.SYMBOLS, KeyboardPackId.ZH_QWERTY)
            .flatten()
            .first { it.id == "kaomoji" }
        val point = pointOf(kaomoji)
        send(0, point, MotionEvent.ACTION_DOWN)
        assertEquals(null, onMain { view.popupController.calloutKey })
        send(0, point, MotionEvent.ACTION_UP)
        assertEquals(null, onMain { view.popupController.calloutKey })

        assertEquals(1, kaomojiOpened)
        assertEquals(Plane.LETTERS, onMain { view.plane })
        assertEquals(StripMode.KAOMOJI, onMain { view.stripMode })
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

    @Test
    fun chinesePredictionsHaveNoDefaultSelectionAndCommitFromStripAndPanel() {
        onMain {
            view.setPack(KeyboardPackId.ZH_QWERTY)
            view.setSuggestionBarVisible(true)
            view.setChinesePredictions(listOf("我", "你", "那", "在", "嗯", "现在", "哈哈", "好的"))
        }
        onMain {
            val width = view.width
            view.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
            )
            view.layout(0, 0, width, view.measuredHeight)
            metrics = view.metrics
        }

        // Prediction strip has NO default selected highlight (unlike composing candidates).
        assertEquals(StripMode.CHINESE_PREDICTION, onMain { view.stripMode })
        assertEquals(-1, onMain { view.candidates.selectedChineseCandidate })

        // Tap first item in the collapsed strip -> commits via onChinesePredictionSelected.
        val barHeight = onMain { view.metrics.suggestionBarHeightPx }
        val firstCell = onMain {
            val bounds = view.chineseCellRectForTest(0, barHeight)!!
            Point(bounds.centerX(), barHeight / 2f)
        }
        send(0, firstCell, MotionEvent.ACTION_DOWN)
        send(0, firstCell, MotionEvent.ACTION_UP)
        assertEquals(listOf("我"), chinesePredictionSelections)
        assertTrue("prediction tap must not fire composing onCandidate", candidateClicks.isEmpty())

        // Expand panel -> still NO default selected highlight; tapping an item commits and collapses.
        val chevron = onMain {
            Point(
                view.metrics.widthPx - view.metrics.strip.expandWidthPx / 2f,
                barHeight / 2f,
            )
        }
        send(0, chevron, MotionEvent.ACTION_DOWN)
        send(0, chevron, MotionEvent.ACTION_UP)
        assertTrue(onMain { view.isChinesePanelExpanded() })
        assertEquals(-1, onMain { view.candidates.selectedChineseCandidate })

        val panelCell = onMain {
            val bounds = view.chinesePanelCellRectForTest(1)!!
            Point(bounds.centerX(), bounds.centerY())
        }
        send(0, panelCell, MotionEvent.ACTION_DOWN)
        send(0, panelCell, MotionEvent.ACTION_UP)
        assertFalse(onMain { view.isChinesePanelExpanded() })
        assertEquals(listOf("我", "你"), chinesePredictionSelections)

        // Switching to numbers plane notifies listener so predictions can clear cleanly.
        val beforePlaneChanges = planeChanges
        val numbers = keyCenter("switch_numbers", Plane.LETTERS, KeyboardPackId.ZH_QWERTY)
        send(0, numbers, MotionEvent.ACTION_DOWN)
        send(0, numbers, MotionEvent.ACTION_UP)
        assertEquals(Plane.NUMBERS, onMain { view.plane })
        assertEquals(beforePlaneChanges + 1, planeChanges)
    }

    @Test
    fun thirdSimultaneousPointerIsIgnoredWithoutBreakingFirstTwo() {
        val a = pointOf(keyOf("a", Plane.LETTERS))
        val s = pointOf(keyOf("s", Plane.LETTERS))
        val d = pointOf(keyOf("d", Plane.LETTERS))

        // Pointer 0 presses 'a', pointer 1 presses 's'.
        sendMulti(listOf(0 to a), MotionEvent.ACTION_DOWN, actionIndex = 0)
        sendMulti(listOf(0 to a, 1 to s), MotionEvent.ACTION_POINTER_DOWN, actionIndex = 1)
        // Pointer 2 presses 'd' -> ignored by the 2-active-pointer cap.
        sendMulti(listOf(0 to a, 1 to s, 2 to d), MotionEvent.ACTION_POINTER_DOWN, actionIndex = 2)

        // Pointer 0 lifts while raw pointerCount is still 3 -> 'a' still commits.
        sendMulti(listOf(0 to a, 1 to s, 2 to d), MotionEvent.ACTION_POINTER_UP, actionIndex = 0)
        // Pointer 2 lifts -> ignored, 'd' must NOT commit.
        sendMulti(listOf(1 to s, 2 to d), MotionEvent.ACTION_POINTER_UP, actionIndex = 1)
        // Pointer 1 lifts -> 's' commits cleanly.
        sendMulti(listOf(1 to s), MotionEvent.ACTION_UP, actionIndex = 0)

        assertEquals(listOf("a", "s"), committed)
    }

    @Test
    fun chineseQwertyTapHintsCaptureEdgeBiasAndRespectSettingAndMode() {
        onMain { view.setPack(KeyboardPackId.ZH_QWERTY) }

        val sCenter = pointOf(keyOf("s", Plane.LETTERS, KeyboardPackId.ZH_QWERTY))
        val aCenter = pointOf(keyOf("a", Plane.LETTERS, KeyboardPackId.ZH_QWERTY))
        val sRect = onMain { view.findKeyForTest(sCenter.x, sCenter.y)!!.rect }
        val aRect = onMain { view.findKeyForTest(aCenter.x, aCenter.y)!!.rect }

        // 1. Left edge of 's' leans clearly toward 'a' (>= 0.50f weak threshold).
        val sLeftEdge = Point(sRect.left + sRect.width() * 0.08f, sRect.centerY())
        send(0, sLeftEdge, MotionEvent.ACTION_DOWN)
        send(0, sLeftEdge, MotionEvent.ACTION_UP)
        assertEquals("s", committed.last())
        val leftHint = committedHints.last()
        assertEquals('s', leftHint?.primaryChar)
        assertEquals('a', leftHint?.secondaryChar)
        assertTrue("expected strong edge bias >= 0.50f, got $leftHint", (leftHint?.edgeBias ?: 0f) >= 0.50f)

        // 2. Dead center of 's' stays near-zero bias.
        send(0, sCenter, MotionEvent.ACTION_DOWN)
        send(0, sCenter, MotionEvent.ACTION_UP)
        val centerHint = committedHints.last()
        assertEquals('s', centerHint?.primaryChar)
        assertTrue("expected low center bias < 0.25f, got $centerHint", (centerHint?.edgeBias ?: 1f) < 0.25f)

        // 3. Outer left bezel of 'a' must not produce false strong bias toward any neighbor.
        val aOuterLeft = Point(aRect.left + aRect.width() * 0.08f, aRect.centerY())
        send(0, aOuterLeft, MotionEvent.ACTION_DOWN)
        send(0, aOuterLeft, MotionEvent.ACTION_UP)
        val bezelHint = committedHints.last()
        assertEquals('a', bezelHint?.primaryChar)
        assertTrue("expected outer bezel bias < 0.50f, got $bezelHint", (bezelHint?.edgeBias ?: 1f) < 0.50f)

        // 4. Disabling pinyinCorrectionEnabled bypasses tapHint computation cleanly (returns null).
        onMain { view.setSettings(KeyboardSettings.Default.copy(pinyinCorrectionEnabled = false)) }
        send(0, sLeftEdge, MotionEvent.ACTION_DOWN)
        send(0, sLeftEdge, MotionEvent.ACTION_UP)
        assertEquals(null, committedHints.last())

        // 5. Re-enabling in English mode still bypasses Chinese tapHint computation (returns null).
        onMain {
            view.setSettings(KeyboardSettings.Default.copy(pinyinCorrectionEnabled = true))
            view.setPack(KeyboardPackId.EN_QWERTY)
        }
        send(0, sLeftEdge, MotionEvent.ACTION_DOWN)
        send(0, sLeftEdge, MotionEvent.ACTION_UP)
        assertEquals(null, committedHints.last())
    }

    @Test
    fun secondFingerOnGlobeIsIgnoredWhileFirstHoldsGlobe() {
        val globe = pointOf(keyOfType(KeyType.LANGUAGE, Plane.LETTERS))
        send(0, globe, MotionEvent.ACTION_DOWN)
        send(0, globe, MotionEvent.ACTION_POINTER_DOWN, pointer1 = globe, pointer1Id = 1)
        send(0, globe, MotionEvent.ACTION_POINTER_UP, pointer1 = globe, pointer1Id = 1, pointerActionIndex = 1)
        assertEquals(0, languageSwitches)

        send(0, globe, MotionEvent.ACTION_UP)
        assertEquals(1, languageSwitches)
    }

    private fun waitForLongPress() {
        SystemClock.sleep(500)
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
    }

    private data class Point(val x: Float, val y: Float)

    private fun keyCenter(
        id: String,
        plane: Plane = Plane.LETTERS,
        packId: KeyboardPackId = KeyboardPackId.EN_QWERTY,
    ): Point {
        val key = testPackRows(plane, packId)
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
        packId: KeyboardPackId = KeyboardPackId.EN_QWERTY,
    ): KeySpec =
        testPackRows(plane, packId)
            .flatten()
            .first { it.chars.firstOrNull() == char }

    private fun keyOfType(
        type: KeyType,
        plane: Plane,
        packId: KeyboardPackId = KeyboardPackId.EN_QWERTY,
    ): KeySpec =
        testPackRows(plane, packId)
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

    private fun sendMulti(
        pointers: List<Pair<Int, Point>>,
        action: Int,
        actionIndex: Int,
        eventTime: Long = SystemClock.uptimeMillis(),
    ) {
        val event = MotionEvent.obtain(
            events.firstOrNull()?.downTime ?: eventTime,
            eventTime,
            action or (actionIndex shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),
            pointers.size,
            pointers.map { (id, _) ->
                MotionEvent.PointerProperties().apply {
                    this.id = id
                    toolType = MotionEvent.TOOL_TYPE_FINGER
                }
            }.toTypedArray(),
            pointers.map { (_, p) ->
                MotionEvent.PointerCoords().apply {
                    x = p.x
                    y = p.y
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
