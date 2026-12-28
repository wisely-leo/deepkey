package com.copydeep.deepkey

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.copydeep.deepkey.packs.zht9.T9PunctSet
import com.copydeep.deepkey.packs.zht9.T9PunctuationCycler
import com.copydeep.deepkey.core.model.KeyboardPackId
import com.copydeep.deepkey.core.spi.GlobalImeEvent
import com.copydeep.deepkey.core.spi.PackKeyEvent
import com.copydeep.deepkey.keyboard.KeyboardView
import com.copydeep.deepkey.keyboard.gesture.PlaneSwitchController
import com.copydeep.deepkey.keyboard.style.KeyboardEnvironment
import com.copydeep.deepkey.packs.zht9.T9CrossPopupSelection
import com.copydeep.deepkey.packs.zht9.T9FlickSpec
import com.copydeep.deepkey.packs.zht9.T9Metrics
import com.copydeep.deepkey.core.model.T9Page
import com.copydeep.deepkey.packs.zht9.T9Rect
import com.copydeep.deepkey.packs.zht9.ZhT9Event
import com.copydeep.deepkey.keyboard.theme.KeyboardTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Verifies landscape Chinese 9-key (T9) split-pane layout, constant 5-page
 * height, middle-left scrollable candidate grid & vertical pinyin column,
 * unified popup gestures, press-and-slide / chord hold, spacebar trackpad,
 * dark/light Canvas rendering, and portrait <-> landscape transitions on PLQ110.
 */
@RunWith(AndroidJUnit4::class)
class T9LandscapeTouchTest {

    private lateinit var context: Context
    private lateinit var view: KeyboardView

    private val landscapeEnv = KeyboardEnvironment.synthetic(
        windowWidthPx = 2800,
        density = 3.5f,
        displayWidthPx = 2800,
        displayHeightPx = 1272,
        landscape = true,
    )

    private val portraitEnv = KeyboardEnvironment.synthetic(
        windowWidthPx = 1272,
        density = 3.5f,
        displayWidthPx = 1272,
        displayHeightPx = 2800,
        landscape = false,
    )

    private val t9Tokens = mutableListOf<Char>()
    private val chars = mutableListOf<String>()
    private val selectedCandidates = mutableListOf<Int>()
    private val selectedPredictions = mutableListOf<String>()
    private val selectedKaomoji = mutableListOf<String>()
    private val selectedPinyins = mutableListOf<Int>()
    private val punctEvents = mutableListOf<String>()
    private val cursorMoves = mutableListOf<Int>()
    private var cycleCount = 0
    private var languageSwitchCount = 0
    private lateinit var punctCycler: T9PunctuationCycler
    private val mainHandler = Handler(Looper.getMainLooper())
    private var punctTimeout: Runnable? = null

    @Before
    fun setUp() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        t9Tokens.clear()
        chars.clear()
        selectedCandidates.clear()
        selectedPredictions.clear()
        selectedKaomoji.clear()
        selectedPinyins.clear()
        punctEvents.clear()
        cursorMoves.clear()
        cycleCount = 0
        languageSwitchCount = 0

        onMain {
            view = createTestKeyboardView(context)
            punctCycler = T9PunctuationCycler(
                host = object : T9PunctuationCycler.Host {
                    override fun scheduleTimeout(delayMs: Long, action: () -> Unit) {
                        cancelTimeout()
                        val r = Runnable {
                            punctTimeout = null
                            action()
                        }
                        punctTimeout = r
                        mainHandler.postDelayed(r, delayMs)
                    }
                    override fun cancelTimeout() {
                        punctTimeout?.let(mainHandler::removeCallbacks)
                        punctTimeout = null
                    }
                    override fun setComposingPunctuation(text: String) {
                        punctEvents += "set:$text"
                    }
                    override fun commitReplacement(text: String) {
                        punctEvents += "commit:$text"
                    }
                    override fun finishComposingPunctuation() {
                        punctEvents += "finish"
                    }
                    override fun clearComposingPunctuation() {
                        punctEvents += "clear"
                    }
                    override fun onStateChanged(activeKeyId: String?, stripCandidates: List<String>?) {
                        view.setT9PunctuationState(activeKeyId, stripCandidates)
                    }
                },
                timeoutMs = 850L,
            )
            view.listener = object : KeyboardView.Listener {
                override fun onPackEvent(event: PackKeyEvent): Boolean {
                    when (event) {
                        is PackKeyEvent.CharTap -> {
                            punctCycler.confirm()
                            chars += event.text
                        }
                        is PackKeyEvent.Delete -> return true
                        PackKeyEvent.Space,
                        PackKeyEvent.Return,
                        -> punctCycler.confirm()
                        is PackKeyEvent.MoveCursor -> cursorMoves += event.direction
                        is PackKeyEvent.CandidateSelected -> selectedCandidates += event.index
                        is PackKeyEvent.PredictionSelected -> selectedPredictions += event.text
                        PackKeyEvent.KaomojiOpen -> {
                            view.setKaomojiCandidates(listOf("^_^", "T_T", "(・∀・)", "QAQ", "o(≧v≦)o", "(╯°□°)╯"))
                        }
                        is PackKeyEvent.KaomojiSelected -> {
                            selectedKaomoji += event.text
                            view.exitKaomoji(notify = false)
                        }
                        is PackKeyEvent.Custom -> when (val payload = event.payload) {
                            is ZhT9Event.Token -> {
                                punctCycler.confirm()
                                t9Tokens += payload.token
                            }
                            is ZhT9Event.PinyinSelected -> selectedPinyins += payload.index
                            ZhT9Event.PinyinCycle -> cycleCount++
                            is ZhT9Event.PunctuationTap -> {
                                val set = T9PunctSet.forKeyId(payload.keyId) ?: return false
                                punctCycler.tap(set)
                            }
                            is ZhT9Event.PunctuationCandidateSelected -> {
                                punctCycler.selectCandidate(payload.text)
                            }
                            ZhT9Event.PunctuationConfirm -> punctCycler.confirm()
                            is ZhT9Event.PunctuationPanelExpandedChanged -> Unit
                        }
                        else -> return false
                    }
                    return true
                }

                override fun onGlobalEvent(event: GlobalImeEvent) {
                    if (event == GlobalImeEvent.SwitchNextKeyboard) {
                        languageSwitchCount++
                    }
                }
            }
            view.setPack(KeyboardPackId.ZH_T9)
            view.onEditorInfo(EditorInfo())
            view.setSuggestionBarVisible(true)
            view.setEnvironmentOverrideForTest(landscapeEnv)
            measureAndLayout(landscapeEnv.windowWidthPx)
        }
    }

    @Test
    fun allFiveLandscapeT9PagesShareConstantHeightAndRenderLightAndDark() {
        assertTrue(onMain { view.isLandscapeT9Grid })
        val lettersHeight = onMain { view.measuredHeight }
        assertEquals(0f, onMain { view.candidateStripHeightPx }, 0.01f)
        assertNotNull(onMain { view.t9Metrics?.landscapePanel })

        // Middle-left panel never snaps to neighboring keys in findKey().
        val panel = onMain { view.t9Metrics!!.landscapePanel!! }
        assertNull(onMain { view.findKeyForTest(panel.leftPx + panel.widthPx * 0.5f, panel.topPx + panel.heightPx * 0.5f) })

        for (page in T9Page.entries) {
            onMain {
                view.switchT9Page(page)
                measureAndLayout(landscapeEnv.windowWidthPx)
            }
            assertEquals("Page $page must keep constant landscape T9 height", lettersHeight, onMain { view.measuredHeight })
            onMain { view.theme = KeyboardTheme.Light }
            drawFrame()
            onMain { view.theme = KeyboardTheme.Dark }
            drawFrame()
        }
    }

    @Test
    fun middleLeftPanelCandidateSelectionVerticalScrollAndPinyinColumn() {
        val candidates = (0 until 32).map { "词$it" }
        val pinyins = listOf("mi", "ni", "m", "n", "o", "mi2", "ni2")
        onMain {
            view.setChineseComposing(true)
            view.setChineseCandidates(candidates)
            view.setT9PinyinOptions(pinyins, -1)
        }

        // Tap candidate 0 in row 0.
        val cand0 = onMain { view.t9LandscapeCandidateRectForTest(0) }
        assertNotNull(cand0)
        tapAt(cand0!!.centerX(), cand0.centerY())
        assertEquals(listOf(0), selectedCandidates)

        // Vertical drag inside candidate grid scrolls smoothly.
        val panel = onMain { view.t9Metrics!!.landscapePanel!! }
        val dragX = panel.leftPx + panel.candidateWidthPx * 0.5f
        drag(dragX, panel.bottomPx - 20f, dragX, panel.topPx + 20f)
        assertTrue("candidate grid should scroll vertically", onMain { view.t9LandscapeCandidateScrollForTest() > 20f })

        // Tap pinyin index 1 ("ni") in vertical pinyin column.
        val py1 = onMain { view.t9LandscapePinyinRectForTest(1) }
        assertNotNull(py1)
        tapAt(py1!!.centerX(), py1.centerY())
        assertEquals(listOf(1), selectedPinyins)

        // Cycling selection to index 5 (past 4 visible rows) auto-scrolls pinyin column.
        onMain { view.setT9PinyinOptions(pinyins, 5) }
        assertTrue("pinyin column should auto-scroll to index 5", onMain { view.t9LandscapePinyinScrollForTest() > 0f })
        drawFrame()
    }

    @Test
    fun landscapeIdlePredictionsKaomojiAndPunctuationCycleLiveInMiddleLeftPanel() {
        // Idle predictions on LETTERS and NUMBERS pages.
        onMain {
            view.setChineseComposing(false)
            view.setChinesePredictions(listOf("我", "你", "你好", "那", "现在"))
        }
        val predRect = onMain { view.t9LandscapeCandidateRectForTest(2) }
        assertNotNull(predRect)
        tapAt(predRect!!.centerX(), predRect.centerY())
        assertEquals(listOf("你好"), selectedPredictions)

        // Numbers page keeps predictions visible and tap-selectable.
        tapKeyById("t9:switch_numbers")
        assertEquals(T9Page.NUMBERS, onMain { view.t9Page })
        assertTrue(onMain { view.showsChinesePredictions() })
        tapKeyById("t9:num:8")
        assertEquals(listOf("8"), chars)

        // Numbers page .,: punctuation cycle populates left panel and replaces on tap.
        tapKeyById("t9:punct_num")
        assertEquals(listOf("set:."), punctEvents)
        val punctCand = onMain { view.t9LandscapeCandidateRectForTest(0) }
        assertNotNull(punctCand)
        tapAt(punctCand!!.centerX(), punctCand.centerY())
        assertEquals(listOf("set:.", "commit:,"), punctEvents)

        // Return to LETTERS and press ^_^ kaomoji -> must NOT show callout bubble; tap displays in left panel.
        tapKeyById("t9:switch_alpha")
        assertEquals(T9Page.LETTERS, onMain { view.t9Page })
        val kaoKey = keyRectById("kaomoji")
        val kaoDown = SystemClock.uptimeMillis()
        dispatchTouch(kaoDown, kaoDown, MotionEvent.ACTION_DOWN, kaoKey.centerX(), kaoKey.centerY())
        assertNull("kaomoji key must not open callout bubble in landscape T9", onMain { view.popupController.calloutKey })
        dispatchTouch(kaoDown, kaoDown + 35L, MotionEvent.ACTION_UP, kaoKey.centerX(), kaoKey.centerY())
        assertTrue(onMain { view.isKaomojiActive })
        val kao0 = onMain { view.t9LandscapeCandidateRectForTest(0) }
        assertNotNull(kao0)
        tapAt(kao0!!.centerX(), kao0.centerY())
        assertEquals(listOf("^_^"), selectedKaomoji)
        assertFalse(onMain { view.isKaomojiActive })
    }

    @Test
    fun landscapeFlickRowZeroUpAndCrossPopupWorkViaUnifiedOverlay() {
        // Row-0 ABC upward flick -> commits 'b' (bubble extends above y=0 via OverlayPopupWindow).
        val abc = keyRectById("t9:letter:2")
        val downTime = SystemClock.uptimeMillis()
        dispatchTouch(downTime, downTime, MotionEvent.ACTION_DOWN, abc.centerX(), abc.centerY())
        dispatchTouch(downTime, downTime + 40L, MotionEvent.ACTION_MOVE, abc.centerX(), abc.top - 40f)
        assertEquals("b", onMain { view.t9FlickBubbleOptionForTest()?.commitText })
        drawFrame()
        dispatchTouch(downTime, downTime + 80L, MotionEvent.ACTION_UP, abc.centerX(), abc.top - 40f)
        assertEquals(listOf('b'), t9Tokens)

        // Row-0 ,。?! long-press opens 4-arm cross popup and selects up arm ("。").
        val punct = keyRectById("t9:punct_zh")
        val lpDown = SystemClock.uptimeMillis()
        dispatchTouch(lpDown, lpDown, MotionEvent.ACTION_DOWN, punct.centerX(), punct.centerY())
        SystemClock.sleep(460L)
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
        assertTrue(onMain { view.isT9CrossPopupActiveForTest() })
        assertEquals(T9CrossPopupSelection.CENTER, onMain { view.t9CrossPopupSelectedForTest() })
        dispatchTouch(lpDown, lpDown + 480L, MotionEvent.ACTION_MOVE, punct.centerX(), punct.top - 40f)
        assertEquals(T9CrossPopupSelection.UP, onMain { view.t9CrossPopupSelectedForTest() })
        dispatchTouch(lpDown, lpDown + 510L, MotionEvent.ACTION_UP, punct.centerX(), punct.top - 40f)
        assertEquals(listOf("。"), chars)
    }

    @Test
    fun landscapePlaneSwitchSlideBlocksPanelAndChordAllowsPanel() {
        onMain {
            view.setChineseComposing(true)
            view.setChineseCandidates(listOf("你好", "米高", "尼好", "你敢"))
            view.setT9PinyinOptions(listOf("mi", "ni", "m", "n"), -1)
        }
        val numKey = keyRectById("t9:switch_numbers")
        val panel = onMain { view.t9Metrics!!.landscapePanel!! }
        val cand0 = onMain { view.t9LandscapeCandidateRectForTest(0)!! }

        // Hold 123 (PENDING) -> chord-tap candidate 0 in middle-left panel -> enters CHORD & reverts on lift.
        val t0 = SystemClock.uptimeMillis()
        dispatchTouch(t0, t0, MotionEvent.ACTION_DOWN, numKey.centerX(), numKey.centerY())
        assertEquals(T9Page.NUMBERS, onMain { view.t9Page })
        assertEquals(PlaneSwitchController.Mode.PENDING, onMain { view.planeSwitch.mode })

        dispatchMultiTouch(
            downTime = t0,
            eventTime = t0 + 30L,
            action = MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),
            p0x = numKey.centerX(),
            p0y = numKey.centerY(),
            p1x = cand0.centerX(),
            p1y = cand0.centerY(),
        )
        assertEquals(PlaneSwitchController.Mode.CHORD, onMain { view.planeSwitch.mode })
        dispatchMultiTouch(
            downTime = t0,
            eventTime = t0 + 60L,
            action = MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),
            p0x = numKey.centerX(),
            p0y = numKey.centerY(),
            p1x = cand0.centerX(),
            p1y = cand0.centerY(),
        )
        assertEquals(listOf(0), selectedCandidates)
        dispatchTouch(t0, t0 + 90L, MotionEvent.ACTION_UP, numKey.centerX(), numKey.centerY())
        assertEquals("lifting 123 after chord restores LETTERS", T9Page.LETTERS, onMain { view.t9Page })

        // Hold 123 and slide right into middle-left panel -> SLIDE mode blocks panel tap.
        val t1 = SystemClock.uptimeMillis()
        dispatchTouch(t1, t1, MotionEvent.ACTION_DOWN, numKey.centerX(), numKey.centerY())
        dispatchTouch(t1, t1 + 30L, MotionEvent.ACTION_MOVE, panel.leftPx + 40f, panel.topPx + 40f)
        assertEquals(PlaneSwitchController.Mode.SLIDE, onMain { view.planeSwitch.mode })
        dispatchTouch(t1, t1 + 60L, MotionEvent.ACTION_UP, panel.leftPx + 40f, panel.topPx + 40f)
        assertEquals("lifting inside panel during SLIDE must not select candidate", listOf(0), selectedCandidates)
        assertEquals(T9Page.LETTERS, onMain { view.t9Page })
    }

    @Test
    fun landscapeTrackpadFadesPanelAndPortraitToLandscapeRotationCollapsesExpandedPanel() {
        // Activate spacebar trackpad in landscape T9.
        val space = keyRectById("space")
        val t0 = SystemClock.uptimeMillis()
        dispatchTouch(t0, t0, MotionEvent.ACTION_DOWN, space.centerX(), space.centerY())
        SystemClock.sleep(460L)
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
        assertTrue(onMain { view.isTrackpadActive })
        dispatchTouch(t0, t0 + 480L, MotionEvent.ACTION_MOVE, space.centerX() + 120f, space.centerY())
        drawFrame()
        assertTrue("trackpad drag should emit cursor moves", cursorMoves.isNotEmpty())
        dispatchTouch(t0, t0 + 520L, MotionEvent.ACTION_UP, space.centerX() + 120f, space.centerY())
        assertFalse(onMain { view.isTrackpadActive })

        // Switch to portrait, expand candidate panel, then rotate to landscape -> panel collapses cleanly.
        onMain {
            view.setEnvironmentOverrideForTest(portraitEnv)
            measureAndLayout(portraitEnv.windowWidthPx)
            view.setChineseComposing(true)
            view.setChineseCandidates((0 until 20).map { "候$it" })
            view.setT9PinyinOptions(listOf("mi", "ni", "m", "n", "o"), 0)
        }
        val chevronX = onMain {
            view.metrics.contentLeftPx + view.metrics.contentWidthPx - view.metrics.strip.expandWidthPx / 2f
        }
        val chevronY = onMain { view.candidateStripTopPx + view.candidateStripHeightPx / 2f }
        tapAt(chevronX, chevronY)
        assertTrue(onMain { view.isChinesePanelExpanded() })

        onMain {
            view.setEnvironmentOverrideForTest(landscapeEnv)
            measureAndLayout(landscapeEnv.windowWidthPx)
        }
        assertFalse("expanded portrait panel must collapse on rotation to landscape", onMain { view.isChinesePanelExpanded() })
        assertTrue(onMain { view.isLandscapeT9Grid })
        drawFrame()
    }

    @Test
    fun t9GapTapWithMicroJitterCommitsTapAndEverySnappedFlickablePointLiesInHitBounds() {
        // 1. Landscape T9: outer blank wings never resolve to keys.
        val lt9 = onMain { view.t9Metrics!! }
        val lMidY = lt9.rowTopPx(0) + lt9.keyHeightPx * 0.5f
        assertTrue(lt9.contentLeftPx > 20f)
        assertNull(onMain { view.findKeyForTest(lt9.contentLeftPx - 2f, lMidY) })
        assertNull(onMain { view.findKeyForTest(lt9.contentLeftPx + lt9.contentWidthPx + 2f, lMidY) })
        assertNull(onMain { view.findKeyForTest(lt9.contentLeftPx + 40f, lt9.keyAreaTopPx - 1f) })

        // 2. Landscape T9: press in the 6pt gap between landscapePanel and ,。?! + micro-jitter -> tap, not flick.
        val panel = lt9.landscapePanel!!
        val punctRect = keyRectById("t9:punct_zh")
        val gapX = panel.rightPx + 1.5f
        val t0 = SystemClock.uptimeMillis()
        dispatchTouch(t0, t0, MotionEvent.ACTION_DOWN, gapX, punctRect.centerY())
        dispatchTouch(t0, t0 + 16L, MotionEvent.ACTION_MOVE, gapX + 1f, punctRect.centerY() + 1f)
        assertNull("jitter in panel-adjacent gap must not trigger flick bubble", onMain { view.t9FlickBubbleOptionForTest() })
        dispatchTouch(t0, t0 + 35L, MotionEvent.ACTION_UP, gapX + 1f, punctRect.centerY() + 1f)
        assertEquals(listOf("set:，"), punctEvents)

        // 3. Landscape T9: invariant sweep — every point snapped to a flickable key lies inside hitBounds.
        assertFindKeyImpliesHitBounds(lt9)

        // 4. Portrait T9: press in inter-key horizontal gap between ABC and DEF + micro-jitter -> commits '2', not flick.
        onMain {
            view.setEnvironmentOverrideForTest(portraitEnv)
            measureAndLayout(portraitEnv.windowWidthPx)
        }
        val pt9 = onMain { view.t9Metrics!! }
        val abc = keyRectById("t9:letter:2")
        val pGapX = abc.right + 1.5f // inside right half-gap belonging to ABC
        val t1 = SystemClock.uptimeMillis()
        dispatchTouch(t1, t1, MotionEvent.ACTION_DOWN, pGapX, abc.centerY())
        dispatchTouch(t1, t1 + 16L, MotionEvent.ACTION_MOVE, pGapX + 0.8f, abc.centerY() + 1f)
        assertNull("jitter inside portrait T9 gap must not trigger flick", onMain { view.t9FlickBubbleOptionForTest() })
        dispatchTouch(t1, t1 + 35L, MotionEvent.ACTION_UP, pGapX + 0.8f, abc.centerY() + 1f)
        assertEquals(listOf('2'), t9Tokens)

        // 5. Portrait T9: invariant sweep across entire key grid.
        assertFindKeyImpliesHitBounds(pt9)
    }

    private fun assertFindKeyImpliesHitBounds(t9: T9Metrics) {
        val contentRight = t9.contentLeftPx + t9.contentWidthPx
        val step = 12f
        var y = t9.keyAreaTopPx
        while (y <= t9.bottomAreaTopPx) {
            var x = t9.contentLeftPx
            while (x <= contentRight) {
                val hit = onMain { view.findKeyForTest(x, y) }
                if (hit != null && T9FlickSpec.isFlickableKey(hit.key.type, hit.key.id)) {
                    val visual = T9Rect(hit.rect.left, hit.rect.top, hit.rect.right, hit.rect.bottom)
                    val hitBounds = t9.hitBoundsFor(visual)
                    assertTrue(
                        "Point ($x, $y) snapped to ${hit.key.id} outside hitBounds=$hitBounds (visual=$visual)",
                        hitBounds.contains(x, y),
                    )
                }
                x += step
            }
            y += step
        }
    }

    private fun keyRectById(id: String) = onMain {
        val t9 = view.t9Metrics!!
        for (row in 0 until 4) {
            val y = t9.rowTopPx(row) + t9.keyHeightPx * 0.5f
            for (xStep in 0 until 28) {
                val x = t9.contentLeftPx + (xStep + 0.5f) * (t9.contentWidthPx / 28f)
                val hit = view.findKeyForTest(x, y)
                if (hit?.key?.id == id) return@onMain hit.rect
            }
        }
        error("Key not found: $id")
    }

    private fun tapKeyById(id: String) {
        val r = keyRectById(id)
        tapAt(r.centerX(), r.centerY())
    }

    private fun tapAt(x: Float, y: Float) {
        val now = SystemClock.uptimeMillis()
        dispatchTouch(now, now, MotionEvent.ACTION_DOWN, x, y)
        dispatchTouch(now, now + 35L, MotionEvent.ACTION_UP, x, y)
    }

    private fun drag(x0: Float, y0: Float, x1: Float, y1: Float) {
        val now = SystemClock.uptimeMillis()
        dispatchTouch(now, now, MotionEvent.ACTION_DOWN, x0, y0)
        for (step in 1..6) {
            val f = step / 6f
            dispatchTouch(now, now + step * 16L, MotionEvent.ACTION_MOVE, x0 + (x1 - x0) * f, y0 + (y1 - y0) * f)
        }
        dispatchTouch(now, now + 110L, MotionEvent.ACTION_UP, x1, y1)
    }

    private fun dispatchTouch(downTime: Long, eventTime: Long, action: Int, x: Float, y: Float) {
        onMain {
            val ev = MotionEvent.obtain(downTime, eventTime, action, x, y, 0)
            try {
                view.onTouchEvent(ev)
            } finally {
                ev.recycle()
            }
        }
    }

    private fun dispatchMultiTouch(
        downTime: Long,
        eventTime: Long,
        action: Int,
        p0x: Float,
        p0y: Float,
        p1x: Float,
        p1y: Float,
    ) {
        onMain {
            val props = arrayOf(
                MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_FINGER },
                MotionEvent.PointerProperties().apply { id = 1; toolType = MotionEvent.TOOL_TYPE_FINGER },
            )
            val coords = arrayOf(
                MotionEvent.PointerCoords().apply { x = p0x; y = p0y; pressure = 1f; size = 1f },
                MotionEvent.PointerCoords().apply { x = p1x; y = p1y; pressure = 1f; size = 1f },
            )
            val ev = MotionEvent.obtain(downTime, eventTime, action, 2, props, coords, 0, 0, 1f, 1f, 0, 0, 0, 0)
            try {
                view.onTouchEvent(ev)
            } finally {
                ev.recycle()
            }
        }
    }

    private fun measureAndLayout(widthPx: Int) {
        view.measure(
            View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        view.layout(0, 0, widthPx, view.measuredHeight)
    }

    private fun drawFrame() {
        onMain {
            val bmp = Bitmap.createBitmap(view.width.coerceAtLeast(1), view.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
            try {
                view.draw(Canvas(bmp))
            } finally {
                bmp.recycle()
            }
        }
    }

    private fun <T> onMain(block: () -> T): T {
        var result: Any? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync { result = block() }
        @Suppress("UNCHECKED_CAST")
        return result as T
    }
}
