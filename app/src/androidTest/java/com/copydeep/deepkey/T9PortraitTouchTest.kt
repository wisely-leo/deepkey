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
import com.copydeep.deepkey.packs.zht9.T9CrossPopupSelection
import com.copydeep.deepkey.packs.zht9.ZhT9Event
import com.copydeep.deepkey.core.model.T9Page
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Verifies portrait Chinese 9-key (T9) layout, page transitions, persistent
 * top pinyin bar, candidate panel expansion below the pinyin bar, and Canvas
 * rendering on the target Android device.
 */
@RunWith(AndroidJUnit4::class)
class T9PortraitTouchTest {

    private lateinit var context: Context
    private lateinit var view: KeyboardView
    private var width = 0

    private val t9Tokens = mutableListOf<Char>()
    private val chars = mutableListOf<String>()
    private val selectedCandidates = mutableListOf<Int>()
    private val selectedPinyins = mutableListOf<Int>()
    private val punctEvents = mutableListOf<String>()
    private val cursorMoves = mutableListOf<Int>()
    private var cycleCount = 0
    private var languageSwitchCount = 0
    private var spaceCount = 0
    private var returnCount = 0
    private lateinit var punctCycler: T9PunctuationCycler
    private val mainHandler = Handler(Looper.getMainLooper())
    private var punctTimeout: Runnable? = null

    @Before
    fun setUp() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        width = context.resources.displayMetrics.widthPixels
        t9Tokens.clear()
        chars.clear()
        selectedCandidates.clear()
        selectedPinyins.clear()
        punctEvents.clear()
        cursorMoves.clear()
        cycleCount = 0
        languageSwitchCount = 0
        spaceCount = 0
        returnCount = 0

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
                        PackKeyEvent.Space -> {
                            punctCycler.confirm()
                            spaceCount++
                        }
                        PackKeyEvent.Return -> {
                            punctCycler.confirm()
                            returnCount++
                        }
                        is PackKeyEvent.MoveCursor -> cursorMoves += event.direction
                        is PackKeyEvent.CandidateSelected -> selectedCandidates += event.index
                        is PackKeyEvent.Custom -> when (val payload = event.payload) {
                            is ZhT9Event.Token -> {
                                punctCycler.confirm()
                                t9Tokens += payload.token
                            }
                            is ZhT9Event.PinyinSelected -> {
                                selectedPinyins += payload.index
                                // Simulate refreshed candidates arriving from Rime.
                                view.setChineseCandidates(listOf("米糕", "蜜柑", "米", "迷", "密", "蜜", "觅", "秘"))
                                view.setT9PinyinOptions(listOf("mi", "ni", "m", "n", "o"), payload.index)
                            }
                            ZhT9Event.PinyinCycle -> cycleCount++
                            is ZhT9Event.PunctuationTap -> {
                                val set = T9PunctSet.forKeyId(payload.keyId) ?: return false
                                punctCycler.tap(set)
                            }
                            is ZhT9Event.PunctuationCandidateSelected -> {
                                punctCycler.selectCandidate(payload.text)
                            }
                            ZhT9Event.PunctuationConfirm -> punctCycler.confirm()
                            is ZhT9Event.PunctuationPanelExpandedChanged -> {
                                punctCycler.setPanelExpanded(payload.expanded)
                            }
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
            measureAndLayout()
        }
    }

    @Test
    fun portraitT9LettersInputComposingPinyinBarAndExpandedPanel() {
        assertTrue(onMain { view.isPortraitT9Grid })
        assertEquals(T9Page.LETTERS, onMain { view.t9Page })
        val t9Height = onMain { view.measuredHeight }
        assertTrue("T9 height should exceed QWERTY height", t9Height > onMain { view.metrics.totalHeightPx })

        // Tap MNO (6), GHI (4), 选拼音, ,。?! (starts punctuation cycle)
        tapKeyById("t9:letter:6")
        tapKeyById("t9:letter:4")
        tapKeyById("t9:select_pinyin")
        tapKeyById("t9:punct_zh")
        assertEquals(listOf('6', '4'), t9Tokens)
        assertEquals(1, cycleCount)
        assertEquals(listOf("set:，"), punctEvents)
        assertEquals("t9:punct_zh", onMain { view.t9ActivePunctKeyIdForTest() })
        onMain { punctCycler.confirm() }

        // Enter composing state: ^^ -> 分隔, 空格 -> 选定, 换行 -> 确认.
        onMain {
            view.setChineseComposing(true)
            view.setChineseCandidates(listOf("你好", "米高", "尼好", "你敢", "米糕", "你搞", "你干", "你高"))
            view.setT9PinyinOptions(listOf("mi", "ni", "m", "n", "o"), -1)
        }
        assertEquals("确认", onMain { view.returnLabelForTest() })
        tapKeyById("t9:delimiter")
        assertEquals(listOf('6', '4', '\''), t9Tokens)

        // Tap first pinyin option ("mi") in the persistent top pinyin bar.
        val pinyinBarY = onMain { view.t9Metrics!!.pinyinBarHeightPx / 2f }
        tapAt(onMain { view.t9Metrics!!.pinyinBarLeftInsetPx + 20f }, pinyinBarY)
        assertEquals(listOf(0), selectedPinyins)

        // Expand candidate panel by tapping the chevron below the pinyin bar.
        val chevronX = onMain {
            view.metrics.contentLeftPx + view.metrics.contentWidthPx - view.metrics.strip.expandWidthPx / 2f
        }
        val chevronY = onMain { view.candidateStripTopPx + view.candidateStripHeightPx / 2f }
        tapAt(chevronX, chevronY)
        assertTrue("candidate panel should expand", onMain { view.isChinesePanelExpanded() })

        // Tapping top pinyin bar while expanded keeps the panel expanded and updates selection.
        tapAt(onMain { view.t9Metrics!!.pinyinBarLeftInsetPx + 20f }, pinyinBarY)
        assertEquals(listOf(0, 0), selectedPinyins)
        assertTrue("panel stays expanded after pinyin tap", onMain { view.isChinesePanelExpanded() })

        // Expanded T9 grid cells use the 5-row height (keyAreaHeight / 5) rather than QWERTY's 53pt.
        val gridCellRect = onMain { view.chinesePanelCellRectForTest(6) }
        assertNotNull(gridCellRect)
        assertEquals(
            onMain { view.t9Metrics!!.expandedPanelRowHeightPx },
            gridCellRect!!.height(),
            1.0f,
        )

        // Render into a real Canvas to guarantee zero draw crashes.
        drawFrame()
    }

    @Test
    fun portraitT9PageTransitionsNumbersMoreAndSymbolsReuse() {
        val gridHeight = onMain { view.measuredHeight }

        // Letters -> Numbers
        tapKeyById("t9:switch_numbers")
        assertEquals(T9Page.NUMBERS, onMain { view.t9Page })
        assertTrue(onMain { view.showsChinesePredictions() })
        tapKeyById("t9:num:5")
        assertEquals(listOf("5"), chars)
        assertEquals("digits stay on numbers page", T9Page.NUMBERS, onMain { view.t9Page })
        drawFrame()

        // Numbers -> Numbers More -> Numbers
        tapKeyById("t9:more")
        assertEquals(T9Page.NUMBERS_MORE, onMain { view.t9Page })
        tapKeyById("t9:more:0:¥")
        tapKeyById("t9:more:1:℃")
        assertEquals(listOf("5", "¥", "℃"), chars)
        // Snapshot/restore preserves t9Page across same-field restartInput without desyncing plane.
        val moreSnapshot = onMain { view.snapshotUiState() }
        onMain {
            view.onEditorInfo(EditorInfo())
            view.restoreUiState(moreSnapshot)
        }
        assertEquals(T9Page.NUMBERS_MORE, onMain { view.t9Page })
        drawFrame()
        tapKeyById("t9:more")
        assertEquals(T9Page.NUMBERS, onMain { view.t9Page })

        // Numbers -> Symbols Primary (keeps constant 378pt T9 height with 32pt top placeholder, returns via 拼音)
        tapKeyById("t9:switch_symbols")
        onMain { measureAndLayout() }
        assertEquals(T9Page.SYMBOLS_PRIMARY, onMain { view.t9Page })
        assertTrue(onMain { view.isPortraitT9 })
        assertFalse(onMain { view.isPortraitT9Grid })
        assertFalse(onMain { view.showsChinesePredictions() })
        assertEquals(
            "symbols page preserves constant 378pt T9 height",
            gridHeight,
            onMain { view.measuredHeight },
        )
        val returnKey = onMain { findKeyById("switch_alpha") }
        assertNotNull(returnKey)
        assertEquals("拼音", returnKey!!.key.label)
        drawFrame()

        // Symbols Primary -> Symbols Secondary -> Symbols Primary -> Letters
        tapKeyById("switch_symbols")
        assertEquals(T9Page.SYMBOLS_SECONDARY, onMain { view.t9Page })
        assertEquals(gridHeight, onMain { view.measuredHeight })
        drawFrame()
        tapKeyById("switch_numbers")
        assertEquals(T9Page.SYMBOLS_PRIMARY, onMain { view.t9Page })
        tapKeyById("switch_alpha")
        onMain { measureAndLayout() }
        assertEquals(T9Page.LETTERS, onMain { view.t9Page })
        assertEquals(gridHeight, onMain { view.measuredHeight })
    }

    @Test
    fun portraitT9PressAndSlideAndChordOn123AndSymbolsSwitchKeys() {
        val gridHeight = onMain { view.measuredHeight }
        val key123 = onMain { findKeyById("t9:switch_numbers")!!.rect }
        val keySym = onMain { findKeyById("t9:switch_symbols")!!.rect }

        // 1. Hold 123 -> opens NUMBERS immediately -> slide to '5' -> release commits "5" & returns to LETTERS.
        val t0 = SystemClock.uptimeMillis()
        onMain {
            dispatchMotion(t0, t0, MotionEvent.ACTION_DOWN, key123.centerX(), key123.centerY())
            assertEquals(T9Page.NUMBERS, view.t9Page)
            val digit5 = findKeyById("t9:num:5")!!.rect
            dispatchMotion(t0, t0 + 20L, MotionEvent.ACTION_MOVE, digit5.centerX(), digit5.centerY())
            assertTrue(view.planeSwitch.isSliding)
            assertNull("T9 numbers slide must not open QWERTY callout", view.popupController.calloutKey)
            dispatchMotion(t0, t0 + 40L, MotionEvent.ACTION_UP, digit5.centerX(), digit5.centerY())
        }
        assertEquals(T9Page.LETTERS, onMain { view.t9Page })
        assertEquals(listOf("5"), chars)

        // 2. Hold 123 -> slide to .,: -> release commits "." directly (no waiting state) & returns to LETTERS.
        val t1 = SystemClock.uptimeMillis()
        onMain {
            dispatchMotion(t1, t1, MotionEvent.ACTION_DOWN, key123.centerX(), key123.centerY())
            assertEquals(T9Page.NUMBERS, view.t9Page)
            val punctNum = findKeyById("t9:punct_num")!!.rect
            dispatchMotion(t1, t1 + 20L, MotionEvent.ACTION_MOVE, punctNum.centerX(), punctNum.centerY())
            dispatchMotion(t1, t1 + 40L, MotionEvent.ACTION_UP, punctNum.centerX(), punctNum.centerY())
        }
        assertEquals(T9Page.LETTERS, onMain { view.t9Page })
        assertNull("slide onto .,: must not enter punctuation wait state", onMain { view.t9ActivePunctKeyIdForTest() })
        assertEquals(listOf("5", "."), chars)

        // 3. Hold 123 -> slide to excluded 更多 -> release emits nothing & returns to LETTERS.
        val t2 = SystemClock.uptimeMillis()
        onMain {
            dispatchMotion(t2, t2, MotionEvent.ACTION_DOWN, key123.centerX(), key123.centerY())
            val more = findKeyById("t9:more")!!.rect
            dispatchMotion(t2, t2 + 20L, MotionEvent.ACTION_MOVE, more.centerX(), more.centerY())
            dispatchMotion(t2, t2 + 40L, MotionEvent.ACTION_UP, more.centerX(), more.centerY())
        }
        assertEquals(T9Page.LETTERS, onMain { view.t9Page })
        assertEquals(listOf("5", "."), chars)

        // 4. Hold #@¥ -> opens SYMBOLS_PRIMARY with zero height jump -> slide to '@' -> commits "@" & returns to LETTERS.
        val t3 = SystemClock.uptimeMillis()
        onMain {
            dispatchMotion(t3, t3, MotionEvent.ACTION_DOWN, keySym.centerX(), keySym.centerY())
            assertEquals(T9Page.SYMBOLS_PRIMARY, view.t9Page)
            assertEquals(gridHeight, view.measuredHeight)
            val atKey = findKeyByChar("@")!!
            dispatchMotion(t3, t3 + 20L, MotionEvent.ACTION_MOVE, atKey.rect.centerX(), atKey.rect.centerY())
            assertTrue(view.planeSwitch.isSliding)
            assertEquals(atKey.key.id, view.popupController.calloutKey?.key?.id)
            dispatchMotion(t3, t3 + 40L, MotionEvent.ACTION_UP, atKey.rect.centerX(), atKey.rect.centerY())
        }
        assertEquals(T9Page.LETTERS, onMain { view.t9Page })
        assertEquals(listOf("5", ".", "@"), chars)

        // 5. Two-finger chord: hold 123 with finger 0, tap '7' with finger 1, lift finger 0 -> commits "7" & returns to LETTERS.
        val t4 = SystemClock.uptimeMillis()
        onMain {
            val p0 = MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_FINGER }
            val p1 = MotionEvent.PointerProperties().apply { id = 1; toolType = MotionEvent.TOOL_TYPE_FINGER }
            val c0 = MotionEvent.PointerCoords().apply { x = key123.centerX(); y = key123.centerY(); pressure = 1f; size = 1f }
            val e0 = MotionEvent.obtain(t4, t4, MotionEvent.ACTION_DOWN, 1, arrayOf(p0), arrayOf(c0), 0, 0, 1f, 1f, 0, 0, 0, 0)
            view.onTouchEvent(e0)
            e0.recycle()
            assertEquals(T9Page.NUMBERS, view.t9Page)

            val digit7 = findKeyById("t9:num:7")!!.rect
            val symOnNumbers = findKeyById("t9:switch_symbols")!!.rect
            val moreOnNumbers = findKeyById("t9:more")!!.rect
            val globeOnNumbers = findKeyById("language")!!.rect
            val cSym = MotionEvent.PointerCoords().apply { x = symOnNumbers.centerX(); y = symOnNumbers.centerY(); pressure = 1f; size = 1f }
            val cMore = MotionEvent.PointerCoords().apply { x = moreOnNumbers.centerX(); y = moreOnNumbers.centerY(); pressure = 1f; size = 1f }
            val cGlobe = MotionEvent.PointerCoords().apply { x = globeOnNumbers.centerX(); y = globeOnNumbers.centerY(); pressure = 1f; size = 1f }
            val c1 = MotionEvent.PointerCoords().apply { x = digit7.centerX(); y = digit7.centerY(); pressure = 1f; size = 1f }
            val eSymDown = MotionEvent.obtain(t4, t4 + 5L, MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), 2, arrayOf(p0, p1), arrayOf(c0, cSym), 0, 0, 1f, 1f, 0, 0, 0, 0)
            val eSymUp = MotionEvent.obtain(t4, t4 + 8L, MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), 2, arrayOf(p0, p1), arrayOf(c0, cSym), 0, 0, 1f, 1f, 0, 0, 0, 0)
            val eMoreDown = MotionEvent.obtain(t4, t4 + 10L, MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), 2, arrayOf(p0, p1), arrayOf(c0, cMore), 0, 0, 1f, 1f, 0, 0, 0, 0)
            val eMoreUp = MotionEvent.obtain(t4, t4 + 13L, MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), 2, arrayOf(p0, p1), arrayOf(c0, cMore), 0, 0, 1f, 1f, 0, 0, 0, 0)
            val eGlobeDown = MotionEvent.obtain(t4, t4 + 14L, MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), 2, arrayOf(p0, p1), arrayOf(c0, cGlobe), 0, 0, 1f, 1f, 0, 0, 0, 0)
            val eGlobeUp = MotionEvent.obtain(t4, t4 + 15L, MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), 2, arrayOf(p0, p1), arrayOf(c0, cGlobe), 0, 0, 1f, 1f, 0, 0, 0, 0)
            val e1 = MotionEvent.obtain(t4, t4 + 16L, MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), 2, arrayOf(p0, p1), arrayOf(c0, c1), 0, 0, 1f, 1f, 0, 0, 0, 0)
            val e2 = MotionEvent.obtain(t4, t4 + 22L, MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), 2, arrayOf(p0, p1), arrayOf(c0, c1), 0, 0, 1f, 1f, 0, 0, 0, 0)
            val e3 = MotionEvent.obtain(t4, t4 + 30L, MotionEvent.ACTION_UP, 1, arrayOf(p0), arrayOf(c0), 0, 0, 1f, 1f, 0, 0, 0, 0)
            try {
                // While holding 123, second-finger taps on #@¥, 更多, and Globe are ignored and stay on NUMBERS.
                view.onTouchEvent(eSymDown)
                view.onTouchEvent(eSymUp)
                assertEquals("second-finger #@¥ must be ignored during 123 hold", T9Page.NUMBERS, view.t9Page)
                view.onTouchEvent(eMoreDown)
                view.onTouchEvent(eMoreUp)
                assertEquals("second-finger 更多 must be ignored during 123 hold", T9Page.NUMBERS, view.t9Page)
                view.onTouchEvent(eGlobeDown)
                view.onTouchEvent(eGlobeUp)
                assertEquals("second-finger Globe must be ignored during 123 hold", 0, languageSwitchCount)
                assertFalse("Globe menu must not open during 123 hold", view.isLanguageMenuActiveForTest())
                // Primary hold stays intact so tapping '7' and lifting 123 returns to LETTERS.
                view.onTouchEvent(e1)
                view.onTouchEvent(e2)
                view.onTouchEvent(e3)
            } finally {
                eSymDown.recycle()
                eSymUp.recycle()
                eMoreDown.recycle()
                eMoreUp.recycle()
                eGlobeDown.recycle()
                eGlobeUp.recycle()
                e1.recycle()
                e2.recycle()
                e3.recycle()
            }
        }
        assertEquals(T9Page.LETTERS, onMain { view.t9Page })
        assertEquals(listOf("5", ".", "@", "7"), chars)

        // 6. From NUMBERS, hold 拼音 -> opens LETTERS -> slide to ABC -> commits '2' & returns to NUMBERS;
        // hold 拼音 -> slide to ,。?! -> commits "，" directly & returns to NUMBERS.
        tapKeyById("t9:switch_numbers")
        assertEquals(T9Page.NUMBERS, onMain { view.t9Page })
        val keyAlpha = onMain { findKeyById("t9:switch_alpha")!!.rect }
        val t5 = SystemClock.uptimeMillis()
        onMain {
            dispatchMotion(t5, t5, MotionEvent.ACTION_DOWN, keyAlpha.centerX(), keyAlpha.centerY())
            assertEquals(T9Page.LETTERS, view.t9Page)
            val abc = findKeyById("t9:letter:2")!!.rect
            dispatchMotion(t5, t5 + 20L, MotionEvent.ACTION_MOVE, abc.centerX(), abc.centerY())
            assertTrue(view.planeSwitch.isSliding)
            dispatchMotion(t5, t5 + 40L, MotionEvent.ACTION_UP, abc.centerX(), abc.centerY())
        }
        assertEquals(T9Page.NUMBERS, onMain { view.t9Page })
        assertEquals(listOf('2'), t9Tokens)

        val t6 = SystemClock.uptimeMillis()
        onMain {
            dispatchMotion(t6, t6, MotionEvent.ACTION_DOWN, keyAlpha.centerX(), keyAlpha.centerY())
            assertEquals(T9Page.LETTERS, view.t9Page)
            val punctZh = findKeyById("t9:punct_zh")!!.rect
            dispatchMotion(t6, t6 + 20L, MotionEvent.ACTION_MOVE, punctZh.centerX(), punctZh.centerY())
            dispatchMotion(t6, t6 + 40L, MotionEvent.ACTION_UP, punctZh.centerX(), punctZh.centerY())
        }
        assertEquals(T9Page.NUMBERS, onMain { view.t9Page })
        assertNull(onMain { view.t9ActivePunctKeyIdForTest() })
        assertEquals(listOf("5", ".", "@", "7", "，"), chars)

        // 7. Single-finger slide pause 400ms on 拼音 -> ,。?! opens cross popup -> pick '！' -> returns to NUMBERS.
        val t7 = SystemClock.uptimeMillis()
        val punctZh = onMain {
            dispatchMotion(t7, t7, MotionEvent.ACTION_DOWN, keyAlpha.centerX(), keyAlpha.centerY())
            assertEquals(T9Page.LETTERS, view.t9Page)
            findKeyById("t9:punct_zh")!!.rect.also { r ->
                dispatchMotion(t7, t7 + 20L, MotionEvent.ACTION_MOVE, r.centerX(), r.centerY())
            }
        }
        SystemClock.sleep(460L)
        assertTrue("slide pause 400ms on ,。?! must open cross popup", onMain { view.isT9CrossPopupActiveForTest() })
        onMain {
            dispatchMotion(t7, t7 + 480L, MotionEvent.ACTION_MOVE, punctZh.centerX(), punctZh.bottom + punctZh.height() * 0.5f)
            assertEquals(T9CrossPopupSelection.DOWN, view.t9CrossPopupSelectedForTest())
            dispatchMotion(t7, t7 + 495L, MotionEvent.ACTION_UP, punctZh.centerX(), punctZh.bottom + punctZh.height() * 0.5f)
        }
        assertFalse(onMain { view.isT9CrossPopupActiveForTest() })
        assertEquals(T9Page.NUMBERS, onMain { view.t9Page })
        assertEquals(listOf("5", ".", "@", "7", "，", "！"), chars)

        // 8. Two-finger chord + 400ms cross popup: hold 123 (from LETTERS) + hold .,: 400ms -> stays open -> pick ':' -> lift 123 returns to LETTERS.
        tapKeyById("t9:switch_alpha")
        assertEquals(T9Page.LETTERS, onMain { view.t9Page })
        val t8 = SystemClock.uptimeMillis()
        val p0 = MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_FINGER }
        val p1 = MotionEvent.PointerProperties().apply { id = 1; toolType = MotionEvent.TOOL_TYPE_FINGER }
        val c0 = MotionEvent.PointerCoords().apply { x = key123.centerX(); y = key123.centerY(); pressure = 1f; size = 1f }
        val punctNumRect = onMain {
            val eDown = MotionEvent.obtain(t8, t8, MotionEvent.ACTION_DOWN, 1, arrayOf(p0), arrayOf(c0), 0, 0, 1f, 1f, 0, 0, 0, 0)
            view.onTouchEvent(eDown)
            eDown.recycle()
            assertEquals(T9Page.NUMBERS, view.t9Page)
            findKeyById("t9:punct_num")!!.rect.also { r ->
                val c1 = MotionEvent.PointerCoords().apply { x = r.centerX(); y = r.centerY(); pressure = 1f; size = 1f }
                val e1 = MotionEvent.obtain(t8, t8 + 10L, MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), 2, arrayOf(p0, p1), arrayOf(c0, c1), 0, 0, 1f, 1f, 0, 0, 0, 0)
                view.onTouchEvent(e1)
                e1.recycle()
            }
        }
        SystemClock.sleep(460L)
        assertTrue("chord long-press on .,: must keep cross popup open", onMain { view.isT9CrossPopupActiveForTest() })
        assertEquals("chord cross popup must not snap back to LETTERS prematurely", T9Page.NUMBERS, onMain { view.t9Page })
        onMain {
            val cRight = MotionEvent.PointerCoords().apply {
                x = punctNumRect.right + punctNumRect.width() * 0.5f
                y = punctNumRect.centerY()
                pressure = 1f
                size = 1f
            }
            val eMove = MotionEvent.obtain(t8, t8 + 475L, MotionEvent.ACTION_MOVE, 2, arrayOf(p0, p1), arrayOf(c0, cRight), 0, 0, 1f, 1f, 0, 0, 0, 0)
            val eUp1 = MotionEvent.obtain(t8, t8 + 485L, MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), 2, arrayOf(p0, p1), arrayOf(c0, cRight), 0, 0, 1f, 1f, 0, 0, 0, 0)
            val eUp0 = MotionEvent.obtain(t8, t8 + 495L, MotionEvent.ACTION_UP, 1, arrayOf(p0), arrayOf(c0), 0, 0, 1f, 1f, 0, 0, 0, 0)
            try {
                view.onTouchEvent(eMove)
                assertEquals(T9CrossPopupSelection.RIGHT, view.t9CrossPopupSelectedForTest())
                view.onTouchEvent(eUp1)
                assertFalse(view.isT9CrossPopupActiveForTest())
                view.onTouchEvent(eUp0)
            } finally {
                eMove.recycle()
                eUp1.recycle()
                eUp0.recycle()
            }
        }
        assertEquals(T9Page.LETTERS, onMain { view.t9Page })
        assertEquals(listOf("5", ".", "@", "7", "，", "！", ":"), chars)

        // 9. Chord candidate strip & pinyin bar work while holding 拼音 from NUMBERS, while ∨ expand stays disabled.
        tapKeyById("t9:switch_numbers")
        assertEquals(T9Page.NUMBERS, onMain { view.t9Page })
        val alphaOnNum = onMain { findKeyById("t9:switch_alpha")!!.rect }
        val t9 = SystemClock.uptimeMillis()
        val cAlpha = MotionEvent.PointerCoords().apply { x = alphaOnNum.centerX(); y = alphaOnNum.centerY(); pressure = 1f; size = 1f }
        onMain {
            view.setChineseComposing(true)
            view.setChineseCandidates(listOf("你好", "米高", "尼好", "你敢", "米糕", "你搞", "你干", "你高"))
            view.setT9PinyinOptions(listOf("mi", "ni", "m", "n", "o"), -1)
            val eDown = MotionEvent.obtain(t9, t9, MotionEvent.ACTION_DOWN, 1, arrayOf(p0), arrayOf(cAlpha), 0, 0, 1f, 1f, 0, 0, 0, 0)
            view.onTouchEvent(eDown)
            eDown.recycle()
            assertEquals(T9Page.LETTERS, view.t9Page)
            assertEquals(PlaneSwitchController.Mode.PENDING, view.planeSwitch.mode)

            // 9a. Tapping ∨ expand arrow while holding 拼音 is disabled and does not expand panel or promote chord.
            val chevronX = view.metrics.contentLeftPx + view.metrics.contentWidthPx - view.metrics.strip.expandWidthPx / 2f
            val stripY = view.candidateStripTopPx + view.candidateStripHeightPx / 2f
            val cChevron = MotionEvent.PointerCoords().apply { x = chevronX; y = stripY; pressure = 1f; size = 1f }
            val eChevDown = MotionEvent.obtain(t9, t9 + 10L, MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), 2, arrayOf(p0, p1), arrayOf(cAlpha, cChevron), 0, 0, 1f, 1f, 0, 0, 0, 0)
            val eChevUp = MotionEvent.obtain(t9, t9 + 15L, MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), 2, arrayOf(p0, p1), arrayOf(cAlpha, cChevron), 0, 0, 1f, 1f, 0, 0, 0, 0)
            view.onTouchEvent(eChevDown)
            view.onTouchEvent(eChevUp)
            eChevDown.recycle()
            eChevUp.recycle()
            assertFalse("chevron expand must be disabled during plane switch", view.isChinesePanelExpanded())
            assertEquals(PlaneSwitchController.Mode.PENDING, view.planeSwitch.mode)

            // 9b. Tapping a candidate in the strip succeeds and promotes PENDING -> CHORD.
            val cCand = MotionEvent.PointerCoords().apply { x = view.metrics.strip.leftInsetPx + 24f; y = stripY; pressure = 1f; size = 1f }
            val eCandDown = MotionEvent.obtain(t9, t9 + 20L, MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), 2, arrayOf(p0, p1), arrayOf(cAlpha, cCand), 0, 0, 1f, 1f, 0, 0, 0, 0)
            val eCandUp = MotionEvent.obtain(t9, t9 + 25L, MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), 2, arrayOf(p0, p1), arrayOf(cAlpha, cCand), 0, 0, 1f, 1f, 0, 0, 0, 0)
            val eAlphaUp = MotionEvent.obtain(t9, t9 + 35L, MotionEvent.ACTION_UP, 1, arrayOf(p0), arrayOf(cAlpha), 0, 0, 1f, 1f, 0, 0, 0, 0)
            try {
                view.onTouchEvent(eCandDown)
                assertEquals(PlaneSwitchController.Mode.CHORD, view.planeSwitch.mode)
                view.onTouchEvent(eCandUp)
                view.onTouchEvent(eAlphaUp)
            } finally {
                eCandDown.recycle()
                eCandUp.recycle()
                eAlphaUp.recycle()
            }
        }
        assertEquals(listOf(0), selectedCandidates)
        assertEquals("lifting 拼音 after chord candidate tap returns to NUMBERS", T9Page.NUMBERS, onMain { view.t9Page })
    }

    @Test
    fun pinyinBarTouchDoesNotStarveConcurrentKeyMove() {
        onMain {
            view.setChineseComposing(true)
            view.setChineseCandidates(listOf("你好", "米高"))
            view.setT9PinyinOptions(listOf("mi", "ni", "m", "n"), -1)
        }
        val barX = onMain { view.t9Metrics!!.pinyinBarLeftInsetPx + 20f }
        val barY = onMain { view.t9Metrics!!.pinyinBarHeightPx / 2f }
        val mnoRect = onMain { findKeyById("t9:letter:6")!!.rect }
        val wxyzRect = onMain { findKeyById("t9:letter:9")!!.rect }

        val now = SystemClock.uptimeMillis()
        onMain {
            val p0 = MotionEvent.PointerProperties().apply {
                id = 0
                toolType = MotionEvent.TOOL_TYPE_FINGER
            }
            val p1 = MotionEvent.PointerProperties().apply {
                id = 1
                toolType = MotionEvent.TOOL_TYPE_FINGER
            }
            val c0 = MotionEvent.PointerCoords().apply { x = barX; y = barY; pressure = 1f; size = 1f }
            val c1Start = MotionEvent.PointerCoords().apply {
                x = mnoRect.centerX()
                y = mnoRect.centerY()
                pressure = 1f
                size = 1f
            }
            // Slide DOWN (invalid direction for 3-letter MNO) into WXYZ -> LEFT_WITHOUT_FLICK.
            val c1MovedOff = MotionEvent.PointerCoords().apply {
                x = wxyzRect.centerX()
                y = wxyzRect.centerY()
                pressure = 1f
                size = 1f
            }

            // Finger 0 holds the top pinyin bar; Finger 1 presses MNO, slides off to GHI, and lifts.
            val e0 = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, 1, arrayOf(p0), arrayOf(c0), 0, 0, 1f, 1f, 0, 0, 0, 0)
            val e1 = MotionEvent.obtain(
                now,
                now + 10L,
                MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                2,
                arrayOf(p0, p1),
                arrayOf(c0, c1Start),
                0,
                0,
                1f,
                1f,
                0,
                0,
                0,
                0,
            )
            val e2 = MotionEvent.obtain(now, now + 20L, MotionEvent.ACTION_MOVE, 2, arrayOf(p0, p1), arrayOf(c0, c1MovedOff), 0, 0, 1f, 1f, 0, 0, 0, 0)
            val e3 = MotionEvent.obtain(
                now,
                now + 30L,
                MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                2,
                arrayOf(p0, p1),
                arrayOf(c0, c1MovedOff),
                0,
                0,
                1f,
                1f,
                0,
                0,
                0,
                0,
            )
            val e4 = MotionEvent.obtain(now, now + 40L, MotionEvent.ACTION_UP, 1, arrayOf(p0), arrayOf(c0), 0, 0, 1f, 1f, 0, 0, 0, 0)
            try {
                view.onTouchEvent(e0)
                view.onTouchEvent(e1)
                view.onTouchEvent(e2)
                view.onTouchEvent(e3)
                view.onTouchEvent(e4)
            } finally {
                e0.recycle()
                e1.recycle()
                e2.recycle()
                e3.recycle()
                e4.recycle()
            }
        }
        // Moving Finger 1 off MNO must have been processed (cancelling MNO instead of committing '6'),
        // while Finger 0 lifting cleanly selects pinyin option 0.
        assertTrue("sliding off MNO while holding pinyin bar must cancel MNO", t9Tokens.isEmpty())
        assertEquals(listOf(0), selectedPinyins)
    }

    @Test
    fun t9DigitLockOnFlickBubbleCrossPopupPunctCyclingAndTrackpad() {
        // 1. Digit lock-on: press '5' on Numbers page, drag far off screen, release -> commits "5".
        tapKeyById("t9:switch_numbers")
        val digit5 = onMain { findKeyById("t9:num:5")!!.rect }
        val t0 = SystemClock.uptimeMillis()
        onMain {
            dispatchMotion(t0, t0, MotionEvent.ACTION_DOWN, digit5.centerX(), digit5.centerY())
            dispatchMotion(t0, t0 + 15L, MotionEvent.ACTION_MOVE, 5f, 5f)
            assertTrue("digit key stays highlighted off-key", view.isT9KeyHighlightedForTest("t9:num:5"))
            dispatchMotion(t0, t0 + 30L, MotionEvent.ACTION_UP, 5f, 5f)
        }
        assertEquals(listOf("5"), chars)

        // 2. Letters page 4-state flick: ABC -> invalid DOWN (unhighlighted) -> return inside (restores
        // gray pressed highlight) -> slide LEFT (blank gray + 'A' bubble) -> drawFrame -> lift commits 'a'.
        tapKeyById("t9:switch_alpha")
        val abc = onMain { findKeyById("t9:letter:2")!!.rect }
        val t1 = SystemClock.uptimeMillis()
        onMain {
            dispatchMotion(t1, t1, MotionEvent.ACTION_DOWN, abc.centerX(), abc.centerY())
            dispatchMotion(t1, t1 + 15L, MotionEvent.ACTION_MOVE, abc.centerX(), abc.bottom + 40f)
            assertFalse(view.isT9KeyHighlightedForTest("t9:letter:2"))
            dispatchMotion(t1, t1 + 30L, MotionEvent.ACTION_MOVE, abc.centerX(), abc.centerY())
            assertTrue("returning inside key restores pressed highlight", view.isT9KeyHighlightedForTest("t9:letter:2"))
            dispatchMotion(t1, t1 + 45L, MotionEvent.ACTION_MOVE, abc.left - 40f, abc.centerY())
            assertEquals("A", view.t9FlickBubbleOptionForTest()?.displayLabel)
        }
        drawFrame()
        onMain {
            dispatchMotion(t1, t1 + 60L, MotionEvent.ACTION_UP, abc.left - 40f, abc.centerY())
        }
        assertEquals(listOf('a'), t9Tokens)

        // 2b. Dragging near edge inside ABC does not flick; crossing edge activates 'A'; returning
        // anywhere inside ABC (even near the edge) immediately restores pressed gray highlight, lift commits '2'.
        val t1b = SystemClock.uptimeMillis()
        onMain {
            dispatchMotion(t1b, t1b, MotionEvent.ACTION_DOWN, abc.centerX(), abc.centerY())
            dispatchMotion(t1b, t1b + 10L, MotionEvent.ACTION_MOVE, abc.left + 4f, abc.centerY())
            assertNull("staying inside ABC bounds must not open flick bubble", view.t9FlickBubbleOptionForTest())
            dispatchMotion(t1b, t1b + 20L, MotionEvent.ACTION_MOVE, abc.left - 20f, abc.centerY())
            assertEquals("A", view.t9FlickBubbleOptionForTest()?.displayLabel)
            dispatchMotion(t1b, t1b + 30L, MotionEvent.ACTION_MOVE, abc.left + 4f, abc.centerY())
            assertNull("entering ABC edge immediately dismisses flick bubble", view.t9FlickBubbleOptionForTest())
            assertTrue("returning inside key after flick shows pressed highlight", view.isT9KeyHighlightedForTest("t9:letter:2"))
            dispatchMotion(t1b, t1b + 45L, MotionEvent.ACTION_UP, abc.left + 4f, abc.centerY())
        }
        assertEquals(listOf('a', '2'), t9Tokens)

        // 2c. 3-letter ABC: flick LEFT -> move to invalid DOWN (unhighlighted) -> return inside ABC
        // restores gray pressed highlight and lifting commits '2'.
        val t1c = SystemClock.uptimeMillis()
        onMain {
            dispatchMotion(t1c, t1c, MotionEvent.ACTION_DOWN, abc.centerX(), abc.centerY())
            dispatchMotion(t1c, t1c + 15L, MotionEvent.ACTION_MOVE, abc.left - 20f, abc.centerY())
            assertEquals("A", view.t9FlickBubbleOptionForTest()?.displayLabel)
            dispatchMotion(t1c, t1c + 30L, MotionEvent.ACTION_MOVE, abc.centerX(), abc.bottom + 30f)
            assertFalse("invalid down hides highlight", view.isT9KeyHighlightedForTest("t9:letter:2"))
            dispatchMotion(t1c, t1c + 45L, MotionEvent.ACTION_MOVE, abc.centerX(), abc.centerY())
            assertTrue("returning inside ABC after flick -> down restores highlight", view.isT9KeyHighlightedForTest("t9:letter:2"))
            dispatchMotion(t1c, t1c + 60L, MotionEvent.ACTION_UP, abc.centerX(), abc.centerY())
        }
        assertEquals(listOf('a', '2', '2'), t9Tokens)

        // 3. 400ms Cross popup on PQRS: opens on CENTER, dragging >= 1.8*keyHeight clears to NONE
        // (keeping popup visible), dragging back onto UP arm re-selects and commits 'q'.
        val pqrs = onMain { findKeyById("t9:letter:7")!!.rect }
        val t2 = SystemClock.uptimeMillis()
        onMain {
            dispatchMotion(t2, t2, MotionEvent.ACTION_DOWN, pqrs.centerX(), pqrs.centerY())
        }
        SystemClock.sleep(460L)
        assertTrue("cross popup should open after 400ms", onMain { view.isT9CrossPopupActiveForTest() })
        assertEquals("center selected initially", T9CrossPopupSelection.CENTER, onMain { view.t9CrossPopupSelectedForTest() })
        drawFrame()
        onMain {
            // Drag far away (> 1.8 key heights above PQRS) -> NONE, popup stays active.
            dispatchMotion(t2, t2 + 470L, MotionEvent.ACTION_MOVE, pqrs.centerX(), 2f)
            assertTrue(view.isT9CrossPopupActiveForTest())
            assertEquals(T9CrossPopupSelection.NONE, view.t9CrossPopupSelectedForTest())
        }
        drawFrame()
        onMain {
            // Drag back into UP arm ('Q') -> UP re-selected, lift commits 'q'.
            dispatchMotion(t2, t2 + 480L, MotionEvent.ACTION_MOVE, pqrs.centerX(), pqrs.top - pqrs.height() * 0.5f)
            assertEquals(T9CrossPopupSelection.UP, view.t9CrossPopupSelectedForTest())
            dispatchMotion(t2, t2 + 490L, MotionEvent.ACTION_UP, pqrs.centerX(), pqrs.top - pqrs.height() * 0.5f)
        }
        assertFalse(onMain { view.isT9CrossPopupActiveForTest() })
        assertEquals(listOf('a', '2', '2', 'q'), t9Tokens)

        // 3b. Cross popup dragged away into NONE and released emits nothing.
        val t2c = SystemClock.uptimeMillis()
        onMain {
            dispatchMotion(t2c, t2c, MotionEvent.ACTION_DOWN, abc.centerX(), abc.centerY())
        }
        SystemClock.sleep(460L)
        assertTrue(onMain { view.isT9CrossPopupActiveForTest() })
        onMain {
            val cancelOffset = abc.height() * 2.0f
            dispatchMotion(t2c, t2c + 470L, MotionEvent.ACTION_MOVE, abc.centerX(), abc.centerY() + cancelOffset)
            assertEquals(T9CrossPopupSelection.NONE, view.t9CrossPopupSelectedForTest())
            dispatchMotion(t2c, t2c + 485L, MotionEvent.ACTION_UP, abc.centerX(), abc.centerY() + cancelOffset)
        }
        assertFalse(onMain { view.isT9CrossPopupActiveForTest() })
        assertEquals(listOf('a', '2', '2', 'q'), t9Tokens)

        // 4. Punctuation cycling: tap ,。?! twice -> cycles ，-> 。 -> tap expansion strip replaces.
        punctEvents.clear()
        tapKeyById("t9:punct_zh")
        tapKeyById("t9:punct_zh")
        assertEquals(listOf("set:，", "set:。"), punctEvents)
        assertEquals("t9:punct_zh", onMain { view.t9ActivePunctKeyIdForTest() })
        drawFrame()
        // Tap first candidate ("。") in the punctuation expansion strip.
        val stripY = onMain { view.candidateStripTopPx + view.candidateStripHeightPx / 2f }
        tapAt(onMain { view.metrics.strip.leftInsetPx + 24f }, stripY)
        assertNull(onMain { view.t9ActivePunctKeyIdForTest() })
        assertEquals("commit:。", punctEvents.last())

        // 4b. Long-press ,。?! and release on center -> directly commits full-width ， without entering waiting state.
        val punctZh = onMain { findKeyById("t9:punct_zh")!!.rect }
        val charsBefore = chars.size
        val t2b = SystemClock.uptimeMillis()
        onMain {
            dispatchMotion(t2b, t2b, MotionEvent.ACTION_DOWN, punctZh.centerX(), punctZh.centerY())
        }
        SystemClock.sleep(460L)
        assertTrue("punct cross popup should open after 400ms", onMain { view.isT9CrossPopupActiveForTest() })
        onMain {
            dispatchMotion(t2b, t2b + 470L, MotionEvent.ACTION_UP, punctZh.centerX(), punctZh.centerY())
        }
        assertFalse(onMain { view.isT9CrossPopupActiveForTest() })
        assertNull("long-press punct release must not enter waiting state", onMain { view.t9ActivePunctKeyIdForTest() })
        assertFalse("long-press punct key restores unhighlighted immediately", onMain { view.isT9KeyHighlightedForTest("t9:punct_zh") })
        assertEquals("，", chars.last())
        assertEquals(charsBefore + 1, chars.size)

        // 5. Portrait Space Trackpad on Letters page: hold Space 450ms -> drag -> moves cursor & fades.
        val space = onMain { findKeyById("space")!!.rect }
        val t3 = SystemClock.uptimeMillis()
        onMain {
            dispatchMotion(t3, t3, MotionEvent.ACTION_DOWN, space.centerX(), space.centerY())
        }
        SystemClock.sleep(460L)
        assertTrue("space trackpad should activate after 400ms", onMain { view.isTrackpadActive })
        onMain {
            dispatchMotion(t3, t3 + 470L, MotionEvent.ACTION_MOVE, space.centerX() + 180f, space.centerY())
        }
        drawFrame()
        onMain {
            dispatchMotion(t3, t3 + 490L, MotionEvent.ACTION_UP, space.centerX() + 180f, space.centerY())
        }
        assertFalse(onMain { view.isTrackpadActive })
        assertTrue("dragging trackpad should emit cursor steps", cursorMoves.isNotEmpty())
    }

    @Test
    fun t9NumberAndSymbolPagesSwitchAndReturnToLettersCleanly() {
        // Numeric/datetime fields are HARD-routed to EN_QWERTY by InputModeManager;
        // inside T9 text fields, 123 / #@¥ / 拼音 switch cleanly across T9 pages and Chinese symbols.
        tapKeyById("t9:switch_numbers")
        assertEquals(T9Page.NUMBERS, onMain { view.t9Page })

        tapKeyById("t9:switch_symbols")
        assertEquals(T9Page.SYMBOLS_PRIMARY, onMain { view.t9Page })
        val fullWidthColon = onMain { findKeyByChar("：") }
        assertNotNull("T9 symbol page must provide full-width '：'", fullWidthColon)

        val returnKey = onMain { findKeyById("switch_alpha") }
        assertNotNull(returnKey)
        assertEquals("拼音", returnKey!!.key.label)

        // `：` stays on SYMBOLS_PRIMARY; tapping bottom-left `拼音` returns to LETTERS.
        tapAt(fullWidthColon!!.rect.centerX(), fullWidthColon.rect.centerY())
        assertEquals(listOf("："), chars)
        assertEquals(T9Page.SYMBOLS_PRIMARY, onMain { view.t9Page })

        tapAt(returnKey.rect.centerX(), returnKey.rect.centerY())
        assertEquals(T9Page.LETTERS, onMain { view.t9Page })

        tapKeyById("t9:switch_numbers")
        assertEquals(T9Page.NUMBERS, onMain { view.t9Page })
        tapKeyById("t9:switch_alpha")
        assertEquals(T9Page.LETTERS, onMain { view.t9Page })
    }

    private fun dispatchMotion(downTime: Long, eventTime: Long, action: Int, x: Float, y: Float) {
        val ev = MotionEvent.obtain(downTime, eventTime, action, x, y, 0)
        try {
            view.onTouchEvent(ev)
        } finally {
            ev.recycle()
        }
    }

    private fun tapKeyById(id: String) {
        val rect = onMain {
            val hit = findKeyById(id)
            assertNotNull("missing key $id on page ${view.t9Page}", hit)
            hit!!.rect
        }
        tapAt(rect.centerX(), rect.centerY())
    }

    private fun findKeyById(id: String) = findKeyMatching { it.key.id == id }

    private fun findKeyByChar(ch: String) = findKeyMatching { it.key.chars.firstOrNull() == ch }

    private fun findKeyMatching(predicate: (com.copydeep.deepkey.keyboard.KeyRect) -> Boolean): com.copydeep.deepkey.keyboard.KeyRect? {
        val t9 = view.t9Metrics
        val m = view.metrics
        val top = if (view.isPortraitT9 && t9 != null) t9.keyAreaTopPx else m.keyAreaTopPx
        val bottom = if (view.isPortraitT9 && t9 != null) t9.bottomAreaTopPx else m.bottomAreaTopPx
        var y = top + 12f
        while (y < bottom) {
            var x = 12f
            while (x < width) {
                val k = view.findKeyForTest(x, y)
                if (k != null && predicate(k)) return k
                x += 40f
            }
            y += 40f
        }
        return null
    }

    private fun tapAt(x: Float, y: Float) {
        val now = SystemClock.uptimeMillis()
        onMain {
            val down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x, y, 0)
            val up = MotionEvent.obtain(now, now + 20L, MotionEvent.ACTION_UP, x, y, 0)
            try {
                view.onTouchEvent(down)
                view.onTouchEvent(up)
            } finally {
                down.recycle()
                up.recycle()
            }
        }
    }

    private fun drawFrame() {
        onMain {
            measureAndLayout()
            val bmp = Bitmap.createBitmap(view.width.coerceAtLeast(1), view.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
            try {
                view.draw(Canvas(bmp))
            } finally {
                bmp.recycle()
            }
        }
    }

    private fun measureAndLayout() {
        val wSpec = View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY)
        val hSpec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        view.measure(wSpec, hSpec)
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)
    }

    private fun <T> onMain(block: () -> T): T {
        var result: T? = null
        var error: Throwable? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            try {
                result = block()
            } catch (t: Throwable) {
                error = t
            }
        }
        error?.let { throw it }
        @Suppress("UNCHECKED_CAST")
        return result as T
    }
}
