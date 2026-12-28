package com.copydeep.deepkey

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.SystemClock
import android.text.InputType
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.widget.EditText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.copydeep.deepkey.ime.DefaultKeyboardPacks
import com.copydeep.deepkey.ime.EditorContext
import com.copydeep.deepkey.ime.InputController
import com.copydeep.deepkey.ime.ReturnKey
import com.copydeep.deepkey.ime.SuggestionCoordinator
import com.copydeep.deepkey.core.model.KeyboardPackId
import com.copydeep.deepkey.core.model.KeyType
import com.copydeep.deepkey.core.spi.PackKeyEvent
import com.copydeep.deepkey.keyboard.KeyboardView
import com.copydeep.deepkey.core.model.Plane
import com.copydeep.deepkey.core.model.T9Page
import com.copydeep.deepkey.keyboard.theme.KeyboardTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Exhaustive Android end-to-end tests for every Return key morphology:
 * - All 6 standard IME actions (GO/SEARCH/SEND/NEXT/DONE/PREVIOUS) in EN & ZH
 * - Real EditText + InputConnection dispatch (performEditorAction, commitText("\n"), KEYCODE_ENTER)
 * - Multiline standard EditText vs translation-style multiline EditText (NO_ENTER_ACTION cleared)
 * - Single-line non-action EditText & TYPE_NULL OnKeyListener / BaseInputConnection KEYCODE_ENTER
 * - Custom actionLabel + actionId (normal & overflowing narrow-width ellipsize)
 * - Light & Dark cap pixel verification (blue active, blue pressed, gray modifier, gray pressed)
 * - Plane switching, Chinese composing 确认 override, and Emoji/Clipboard full-page recovery
 */
@RunWith(AndroidJUnit4::class)
class ReturnKeyIntegrationTest {

    private lateinit var context: Context
    private lateinit var view: KeyboardView
    private var editorInfo: EditorInfo? = null
    private var activePackId: KeyboardPackId = KeyboardPackId.EN_QWERTY
    private lateinit var coordinator: SuggestionCoordinator
    private var returnTapCount = 0

    @Before
    fun setUp() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        returnTapCount = 0
        onMain {
            view = createTestKeyboardView(context)
            view.listener = object : KeyboardView.Listener {
                override fun onPackEvent(event: PackKeyEvent): Boolean {
                    if (event == PackKeyEvent.Return) {
                        returnTapCount++
                        return true
                    }
                    return false
                }
            }
            layoutView(widthPx = 1080)
            coordinator = SuggestionCoordinator(
                viewProvider = { view },
                sessionProvider = { null },
                editorContextProvider = { editorInfo?.let(EditorContext::from) },
                capabilitiesProvider = {
                    DefaultKeyboardPacks.coreRegistry.descriptorOf(activePackId)!!.capabilities
                },
                connectionProvider = { null },
            )
        }
    }

    @Test
    fun allSixStandardActionsDispatchToRealEditTextAndRenderBlueCapInLightAndDark() {
        val actions = listOf(
            Triple(EditorInfo.IME_ACTION_GO, "go", "前往"),
            Triple(EditorInfo.IME_ACTION_SEARCH, "search", "搜索"),
            Triple(EditorInfo.IME_ACTION_SEND, "send", "发送"),
            Triple(EditorInfo.IME_ACTION_NEXT, "next", "下一项"),
            Triple(EditorInfo.IME_ACTION_DONE, "done", "完成"),
            Triple(EditorInfo.IME_ACTION_PREVIOUS, "previous", "上一项"),
        )
        val themes = listOf(KeyboardTheme.Light, KeyboardTheme.Dark)

        onMain {
            for ((action, enLabel, zhLabel) in actions) {
                val edit = EditText(context).apply {
                    inputType = InputType.TYPE_CLASS_TEXT
                    imeOptions = action
                }
                val info = EditorInfo()
                val ic = edit.onCreateInputConnection(info)
                assertNotNull("action=$action", ic)

                var receivedActionId = -1
                edit.setOnEditorActionListener { _, actionId, _ ->
                    receivedActionId = actionId
                    true
                }

                val resolved = ReturnKey.resolve(info, languageTag = "en")
                assertEquals(enLabel, resolved.label)
                assertTrue(resolved.active)
                assertEquals(ReturnKey.Behavior.PerformAction(action), resolved.behavior)

                dispatchToRealConnection(resolved.behavior, ic!!)
                assertEquals("EditText must receive exact action=$action", action, receivedActionId)

                for (theme in themes) {
                    view.theme = theme
                    for ((packId, expectedLabel) in listOf(
                        KeyboardPackId.EN_QWERTY to enLabel,
                        KeyboardPackId.ZH_QWERTY to zhLabel,
                    )) {
                        activePackId = packId
                        view.setPack(packId)
                        editorInfo = info
                        view.onEditorInfo(info)
                        coordinator.refresh()

                        assertEquals(expectedLabel, view.returnLabelForTest())
                        assertTrue(view.returnActiveForTest())
                        assertEquals(
                            "Blue cap expected for action=$action theme=${theme.isDark} pack=$packId",
                            theme.returnActive,
                            sampleReturnCapColor(),
                        )
                    }
                }
            }
        }
    }

    @Test
    fun plainReturnDispatchesNewlineForMultilineAndEnterKeyForSingleLineAndTypeNull() {
        onMain {
            // 1. Standard multiline EditText: inserts "\n" and NEVER fires OnKeyListener(KEYCODE_ENTER).
            val standardMultiline = EditText(context).apply {
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
                imeOptions = EditorInfo.IME_ACTION_DONE
                setText("hello")
                setSelection(5)
            }
            val multilineInfo = EditorInfo()
            val multilineIc = standardMultiline.onCreateInputConnection(multilineInfo)
            assertNotNull(multilineIc)

            var multilineEditorActionCount = 0
            var multilineEnterKeyCount = 0
            standardMultiline.setOnEditorActionListener { _, _, _ ->
                multilineEditorActionCount++
                true
            }
            standardMultiline.setOnKeyListener { _, keyCode, _ ->
                if (keyCode == KeyEvent.KEYCODE_ENTER) multilineEnterKeyCount++
                false
            }

            val multilineState = ReturnKey.resolve(multilineInfo, languageTag = "zh")
            assertEquals("换行", multilineState.label)
            assertFalse(multilineState.active)
            assertEquals(ReturnKey.Behavior.CommitNewline, multilineState.behavior)

            dispatchToRealConnection(multilineState.behavior, multilineIc!!)
            assertEquals("hello\n", standardMultiline.text.toString())
            assertEquals(0, multilineEditorActionCount)
            assertEquals(0, multilineEnterKeyCount)

            // Verify gray modifier cap color in both themes.
            for (theme in listOf(KeyboardTheme.Light, KeyboardTheme.Dark)) {
                view.theme = theme
                activePackId = KeyboardPackId.ZH_QWERTY
                view.setPack(activePackId)
                editorInfo = multilineInfo
                view.onEditorInfo(multilineInfo)
                coordinator.refresh()
                assertEquals("换行", view.returnLabelForTest())
                assertEquals(theme.modifier, sampleReturnCapColor())
            }

            // 2. Single-line non-action EditText (IME_ACTION_NONE and IME_FLAG_NO_ENTER_ACTION):
            // dispatches KEYCODE_ENTER so OnKeyListener receives DOWN + UP.
            for (imeOpts in listOf(
                EditorInfo.IME_ACTION_NONE,
                EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_ENTER_ACTION,
            )) {
                val singleLine = EditText(context).apply {
                    inputType = InputType.TYPE_CLASS_TEXT
                    imeOptions = imeOpts
                }
                val info = EditorInfo()
                val ic = singleLine.onCreateInputConnection(info)
                assertNotNull(ic)

                val enterActions = mutableListOf<Int>()
                singleLine.setOnKeyListener { _, keyCode, event ->
                    if (keyCode == KeyEvent.KEYCODE_ENTER) {
                        enterActions += event.action
                        true
                    } else {
                        false
                    }
                }

                val state = ReturnKey.resolve(info, languageTag = "en")
                assertEquals("return", state.label)
                assertFalse(state.active)
                assertEquals(ReturnKey.Behavior.SendEnterKey, state.behavior)

                var sendEnterDispatched = false
                InputController.dispatchReturn(
                    behavior = state.behavior,
                    performAction = { throw AssertionError("unexpected performAction($it)") },
                    commitNewline = { throw AssertionError("unexpected commitNewline") },
                    sendEnterKey = {
                        sendEnterDispatched = true
                        // Detached EditText has no ViewRootImpl for IMM.dispatchKeyEventFromInputMethod,
                        // so deliver the synthesized ENTER pair directly to the EditText like ViewRootImpl does.
                        singleLine.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
                        singleLine.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
                    },
                )
                assertTrue(sendEnterDispatched)
                assertEquals(
                    "Single-line plain return must send KEYCODE_ENTER DOWN+UP for imeOpts=$imeOpts",
                    listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP),
                    enterActions,
                )
            }

            // 3. TYPE_NULL custom view (terminal / game): receives virtual KEYCODE_ENTER DOWN + UP
            // through InputController.performReturn (with VIRTUAL_KEYBOARD + SOFT_KEYBOARD flags).
            val rawEvents = mutableListOf<KeyEvent>()
            val dummyView = View(context)
            val rawIc = object : BaseInputConnection(dummyView, false) {
                override fun sendKeyEvent(event: KeyEvent): Boolean {
                    rawEvents += event
                    return true
                }
            }
            val nullInfo = EditorInfo().apply {
                inputType = InputType.TYPE_NULL
                imeOptions = EditorInfo.IME_NULL
            }
            val nullState = ReturnKey.resolve(nullInfo, languageTag = "en")
            assertEquals("return", nullState.label)
            assertFalse(nullState.active)
            assertEquals(ReturnKey.Behavior.SendEnterKey, nullState.behavior)
            InputController(connectionProvider = { rawIc }).performReturn(nullInfo)
            assertEquals(
                listOf(
                    KeyEvent.KEYCODE_ENTER to KeyEvent.ACTION_DOWN,
                    KeyEvent.KEYCODE_ENTER to KeyEvent.ACTION_UP,
                ),
                rawEvents.map { it.keyCode to it.action },
            )
            for (event in rawEvents) {
                assertTrue(
                    "ENTER must carry FLAG_SOFT_KEYBOARD",
                    event.flags and KeyEvent.FLAG_SOFT_KEYBOARD != 0,
                )
                assertTrue(
                    "ENTER must carry FLAG_KEEP_TOUCH_MODE",
                    event.flags and KeyEvent.FLAG_KEEP_TOUCH_MODE != 0,
                )
            }
        }
    }

    @Test
    fun translationMultilineAndCustomActionLabelsDispatchAndRenderCleanlyAcrossWidths() {
        onMain {
            // Translation-style multiline EditText variants (clearing IME_FLAG_NO_ENTER_ACTION).
            for ((action, zhLabel, enLabel) in listOf(
                Triple(EditorInfo.IME_ACTION_DONE, "完成", "done"),
                Triple(EditorInfo.IME_ACTION_SEARCH, "搜索", "search"),
                Triple(EditorInfo.IME_ACTION_SEND, "发送", "send"),
            )) {
                val translationEdit = object : EditText(context) {
                    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection? {
                        val conn = super.onCreateInputConnection(outAttrs)
                        outAttrs.imeOptions = outAttrs.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION.inv()
                        return conn
                    }
                }.apply {
                    inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
                    imeOptions = action or EditorInfo.IME_FLAG_NO_EXTRACT_UI
                    setText("apple")
                    setSelection(5)
                }
                val info = EditorInfo()
                val ic = translationEdit.onCreateInputConnection(info)
                assertNotNull(ic)

                var received = -1
                translationEdit.setOnEditorActionListener { _, actionId, _ ->
                    received = actionId
                    true
                }

                val zhState = ReturnKey.resolve(info, languageTag = "zh")
                assertEquals(zhLabel, zhState.label)
                assertTrue(zhState.active)
                assertEquals(ReturnKey.Behavior.PerformAction(action), zhState.behavior)
                assertEquals(enLabel, ReturnKey.resolve(info, languageTag = "en").label)

                dispatchToRealConnection(zhState.behavior, ic!!)
                assertEquals(action, received)
                assertEquals("apple", translationEdit.text.toString())
            }

            // Custom actionLabel + actionId EditText.
            val customActionId = 100
            val customEdit = EditText(context).apply {
                inputType = InputType.TYPE_CLASS_TEXT
                setImeActionLabel("翻译", customActionId)
            }
            val customInfo = EditorInfo()
            val customIc = customEdit.onCreateInputConnection(customInfo)
            assertNotNull(customIc)

            var receivedCustomId = -1
            customEdit.setOnEditorActionListener { _, actionId, _ ->
                receivedCustomId = actionId
                true
            }
            val customState = ReturnKey.resolve(customInfo, languageTag = "zh")
            assertEquals("翻译", customState.label)
            assertTrue(customState.active)
            assertEquals(ReturnKey.Behavior.PerformAction(customActionId), customState.behavior)
            dispatchToRealConnection(customState.behavior, customIc!!)
            assertEquals(customActionId, receivedCustomId)

            // Overly long custom actionLabel on standard (1080px) and narrow split-screen (640px)
            // must stay blue and render cleanly via shrink + ellipsize without throwing.
            val longCustomInfo = EditorInfo().apply {
                inputType = InputType.TYPE_CLASS_TEXT
                imeOptions = EditorInfo.IME_ACTION_UNSPECIFIED
                actionLabel = "ExtremelyLongCustomActionLabelForTesting"
                actionId = 99
            }
            for (widthPx in listOf(1080, 640)) {
                layoutView(widthPx)
                for (theme in listOf(KeyboardTheme.Light, KeyboardTheme.Dark)) {
                    view.theme = theme
                    editorInfo = longCustomInfo
                    view.onEditorInfo(longCustomInfo)
                    coordinator.refresh()
                    assertEquals("ExtremelyLongCustomActionLabelForTesting", view.returnLabelForTest())
                    assertTrue(view.returnActiveForTest())
                    assertEquals(theme.returnActive, sampleReturnCapColor())
                }
            }
        }
    }

    @Test
    fun returnStateSurvivesPlanesChineseComposingFullPagesAndPressedHighlight() {
        onMain {
            view.theme = KeyboardTheme.Light
            activePackId = KeyboardPackId.ZH_QWERTY
            view.setPack(activePackId)
            val searchInfo = EditorInfo().apply {
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
                imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            }
            editorInfo = searchInfo
            view.onEditorInfo(searchInfo)
            coordinator.refresh()

            // 1. Letters idle -> blue 搜索.
            assertEquals("搜索", view.returnLabelForTest())
            assertTrue(view.returnActiveForTest())
            assertEquals(KeyboardTheme.Light.returnActive, sampleReturnCapColor())

            // 2. Letters composing -> gray 确认.
            view.setChineseComposing(true)
            assertEquals("确认", view.returnLabelForTest())
            assertFalse(view.returnActiveForTest())
            assertEquals(KeyboardTheme.Light.modifier, sampleReturnCapColor())

            // 3. Switch to NUMBERS & SYMBOLS while composing -> iOS 18 keeps gray 确认 across planes.
            tapKey("switch_numbers", Plane.LETTERS, KeyboardPackId.ZH_QWERTY)
            assertEquals(Plane.NUMBERS, view.plane)
            assertEquals("确认", view.returnLabelForTest())
            assertFalse(view.returnActiveForTest())
            assertEquals(KeyboardTheme.Light.modifier, sampleReturnCapColor())

            tapKey("switch_symbols", Plane.NUMBERS, KeyboardPackId.ZH_QWERTY)
            assertEquals(Plane.SYMBOLS, view.plane)
            assertEquals("确认", view.returnLabelForTest())
            assertFalse(view.returnActiveForTest())
            assertEquals(KeyboardTheme.Light.modifier, sampleReturnCapColor())

            // 4. End composing on SYMBOLS -> restores blue 搜索 while staying on SYMBOLS.
            view.setChineseComposing(false)
            assertEquals(Plane.SYMBOLS, view.plane)
            assertEquals("搜索", view.returnLabelForTest())
            assertTrue(view.returnActiveForTest())
            assertEquals(KeyboardTheme.Light.returnActive, sampleReturnCapColor())

            // 5. Return to LETTERS -> stays blue 搜索.
            tapKey("switch_alpha", Plane.SYMBOLS, KeyboardPackId.ZH_QWERTY)
            assertEquals(Plane.LETTERS, view.plane)
            assertEquals("搜索", view.returnLabelForTest())
            assertTrue(view.returnActiveForTest())

            // 6. Full-page emoji & clipboard pickers: closing re-syncs Return key.
            view.showEmojiPage()
            coordinator.refresh()
            view.closeEmojiPage(notify = false)
            coordinator.refresh()
            assertEquals("搜索", view.returnLabelForTest())
            assertTrue(view.returnActiveForTest())

            view.showClipboardPage()
            editorInfo = EditorInfo().apply {
                inputType = InputType.TYPE_CLASS_TEXT
                imeOptions = EditorInfo.IME_ACTION_SEND
            }
            coordinator.refresh()
            view.closeClipboardPage(notify = false)
            coordinator.refresh()
            assertEquals("发送", view.returnLabelForTest())
            assertTrue(view.returnActiveForTest())
            assertEquals(KeyboardTheme.Light.returnActive, sampleReturnCapColor())

            // 7. Pressed-state visual highlight, 60ms linger, and tap dispatch on blue action key.
            val returnKey = returnKeyRect()
            val downTime = SystemClock.uptimeMillis()
            sendTouch(returnKey.centerX(), returnKey.centerY(), MotionEvent.ACTION_DOWN, downTime)
            assertEquals(KeyboardTheme.Light.returnActivePressed, sampleReturnCapColor())
            sendTouch(returnKey.centerX(), returnKey.centerY(), MotionEvent.ACTION_UP, downTime + 10)
            assertEquals(1, returnTapCount)
        }
        SystemClock.sleep(100)
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
        onMain {
            assertEquals(KeyboardTheme.Light.returnActive, sampleReturnCapColor())

            // 8. Pressed-state visual highlight on gray plain-newline key.
            editorInfo = EditorInfo().apply {
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
                imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_ENTER_ACTION
            }
            view.onEditorInfo(editorInfo!!)
            coordinator.refresh()
            assertEquals("换行", view.returnLabelForTest())
            assertEquals(KeyboardTheme.Light.modifier, sampleReturnCapColor())

            val returnKey = returnKeyRect()
            val downTime2 = SystemClock.uptimeMillis()
            sendTouch(returnKey.centerX(), returnKey.centerY(), MotionEvent.ACTION_DOWN, downTime2)
            assertEquals(KeyboardTheme.Light.modifierPressed, sampleReturnCapColor())
            sendTouch(returnKey.centerX(), returnKey.centerY(), MotionEvent.ACTION_UP, downTime2 + 10)
            assertEquals(2, returnTapCount)
        }
        SystemClock.sleep(100)
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
        onMain {
            assertEquals(KeyboardTheme.Light.modifier, sampleReturnCapColor())
        }
    }

    @Test
    fun t9ReturnKeyCoversStandardActionsComposingAcrossPagesNumericFieldsAndCustomLabels() {
        onMain {
            view.theme = KeyboardTheme.Light
            activePackId = KeyboardPackId.ZH_T9
            view.setPack(KeyboardPackId.ZH_T9)

            // 1. Standard action on T9 LETTERS: double-height narrow Return renders blue 搜索.
            val searchInfo = EditorInfo().apply {
                inputType = InputType.TYPE_CLASS_TEXT
                imeOptions = EditorInfo.IME_ACTION_SEARCH
            }
            editorInfo = searchInfo
            view.onEditorInfo(searchInfo)
            coordinator.refresh()
            assertEquals(T9Page.LETTERS, view.t9Page)
            assertEquals("搜索", view.returnLabelForTest())
            assertTrue(view.returnActiveForTest())
            assertEquals(KeyboardTheme.Light.returnActive, sampleActiveReturnCapColor())

            // 2. Composing on T9 keeps Return=确认 and Space=选定 across all 5 T9 pages.
            view.setChineseComposing(true)
            for (page in listOf(
                T9Page.LETTERS,
                T9Page.NUMBERS,
                T9Page.NUMBERS_MORE,
                T9Page.SYMBOLS_PRIMARY,
                T9Page.SYMBOLS_SECONDARY,
            )) {
                view.switchT9Page(page)
                assertEquals("page=$page return label", "确认", view.returnLabelForTest())
                assertFalse("page=$page return active", view.returnActiveForTest())
                assertEquals("page=$page space label", "选定", findKeyByType(KeyType.SPACE).key.label)
                assertEquals("page=$page gray cap", KeyboardTheme.Light.modifier, sampleActiveReturnCapColor())
            }

            // Ending composing on SYMBOLS_PRIMARY restores 空格 and blue 搜索 while staying on page.
            view.switchT9Page(T9Page.SYMBOLS_PRIMARY)
            view.setChineseComposing(false)
            assertEquals(T9Page.SYMBOLS_PRIMARY, view.t9Page)
            assertEquals("搜索", view.returnLabelForTest())
            assertTrue(view.returnActiveForTest())
            assertEquals("空格", findKeyByType(KeyType.SPACE).key.label)
            assertEquals(KeyboardTheme.Light.returnActive, sampleActiveReturnCapColor())

            // 3. T9Page.NUMBERS reflects field action (完成) and plain return (换行) cleanly.
            val textDone = EditorInfo().apply {
                inputType = InputType.TYPE_CLASS_TEXT
                imeOptions = EditorInfo.IME_ACTION_DONE
            }
            editorInfo = textDone
            view.onEditorInfo(textDone)
            view.switchT9Page(T9Page.NUMBERS)
            coordinator.refresh()
            assertEquals(T9Page.NUMBERS, view.t9Page)
            assertEquals("完成", view.returnLabelForTest())
            assertTrue(view.returnActiveForTest())
            assertEquals(KeyboardTheme.Light.returnActive, sampleActiveReturnCapColor())

            val textPlain = EditorInfo().apply {
                inputType = InputType.TYPE_CLASS_TEXT
                imeOptions = EditorInfo.IME_ACTION_NONE
            }
            editorInfo = textPlain
            view.onEditorInfo(textPlain)
            view.switchT9Page(T9Page.NUMBERS)
            coordinator.refresh()
            assertEquals(T9Page.NUMBERS, view.t9Page)
            assertEquals("换行", view.returnLabelForTest())
            assertFalse(view.returnActiveForTest())
            assertEquals(KeyboardTheme.Light.modifier, sampleActiveReturnCapColor())

            // 4. Long custom label + zero actionId with standard action on narrow T9 Return cap.
            val xmlCustomSearch = EditorInfo().apply {
                inputType = InputType.TYPE_CLASS_TEXT
                imeOptions = EditorInfo.IME_ACTION_SEARCH
                actionLabel = "立即搜索超长按钮文案"
                actionId = EditorInfo.IME_ACTION_UNSPECIFIED
            }
            editorInfo = xmlCustomSearch
            view.onEditorInfo(xmlCustomSearch)
            coordinator.refresh()
            assertEquals("立即搜索超长按钮文案", view.returnLabelForTest())
            assertTrue(view.returnActiveForTest())
            assertEquals(KeyboardTheme.Light.returnActive, sampleActiveReturnCapColor())

            // 5. IME_FLAG_NAVIGATE_NEXT with UNSPECIFIED action resolves to 下一项.
            val navNext = EditorInfo().apply {
                inputType = InputType.TYPE_CLASS_TEXT
                imeOptions = EditorInfo.IME_ACTION_UNSPECIFIED or EditorInfo.IME_FLAG_NAVIGATE_NEXT
            }
            editorInfo = navNext
            view.onEditorInfo(navNext)
            coordinator.refresh()
            assertEquals("下一项", view.returnLabelForTest())
            assertTrue(view.returnActiveForTest())
            assertEquals(KeyboardTheme.Light.returnActive, sampleActiveReturnCapColor())
        }
    }

    private fun findKeyByType(type: KeyType): com.copydeep.deepkey.keyboard.KeyRect =
        view.keyRectsForTest.first { it.key.type == type }

    private fun sampleActiveReturnCapColor(): Int {
        val rect = findKeyByType(KeyType.RETURN).rect
        val bitmap = Bitmap.createBitmap(
            view.measuredWidth.coerceAtLeast(1),
            view.measuredHeight.coerceAtLeast(1),
            Bitmap.Config.ARGB_8888,
        )
        try {
            view.draw(Canvas(bitmap))
            val sampleX = (rect.left + rect.width() * 0.5f).toInt().coerceIn(0, bitmap.width - 1)
            val sampleY = (rect.top + rect.height() * 0.14f).toInt().coerceIn(0, bitmap.height - 1)
            return bitmap.getPixel(sampleX, sampleY)
        } finally {
            bitmap.recycle()
        }
    }

    private fun layoutView(widthPx: Int) {
        val widthSpec = View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY)
        val heightSpec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        view.measure(widthSpec, heightSpec)
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)
    }

    private fun returnKeyRect(): android.graphics.RectF {
        val key = testPackRows(view.plane, activePackId)
            .flatten()
            .first { it.type == KeyType.RETURN }
        val m = view.metrics
        val cx = m.contentLeftPx + (key.xRef + key.widthRef / 2f) * m.scaleX
        val cy = m.keyAreaTopPx + (key.row + 0.5f) * m.rowPitchPx
        return view.findKeyForTest(cx, cy)!!.rect
    }

    /** Samples an interior cap pixel away from centered text ink and rounded corners. */
    private fun sampleReturnCapColor(): Int {
        val rect = returnKeyRect()
        val bitmap = Bitmap.createBitmap(
            view.measuredWidth.coerceAtLeast(1),
            view.measuredHeight.coerceAtLeast(1),
            Bitmap.Config.ARGB_8888,
        )
        try {
            view.draw(Canvas(bitmap))
            val sampleX = (rect.left + rect.width() * 0.5f).toInt().coerceIn(0, bitmap.width - 1)
            val sampleY = (rect.top + rect.height() * 0.14f).toInt().coerceIn(0, bitmap.height - 1)
            return bitmap.getPixel(sampleX, sampleY)
        } finally {
            bitmap.recycle()
        }
    }

    private fun tapKey(id: String, plane: Plane, packId: KeyboardPackId) {
        val key = testPackRows(plane, packId).flatten().first { it.id == id }
        val m = view.metrics
        val cx = m.contentLeftPx + (key.xRef + key.widthRef / 2f) * m.scaleX
        val cy = m.keyAreaTopPx + (key.row + 0.5f) * m.rowPitchPx
        val now = SystemClock.uptimeMillis()
        sendTouch(cx, cy, MotionEvent.ACTION_DOWN, now)
        sendTouch(cx, cy, MotionEvent.ACTION_UP, now + 20)
    }

    private fun sendTouch(x: Float, y: Float, action: Int, timeMs: Long) {
        val event = MotionEvent.obtain(timeMs, timeMs, action, x, y, 0).apply {
            source = InputDevice.SOURCE_TOUCHSCREEN
        }
        try {
            view.onTouchEvent(event)
        } finally {
            event.recycle()
        }
    }

    private fun dispatchToRealConnection(
        behavior: ReturnKey.Behavior,
        ic: InputConnection,
    ) {
        InputController.dispatchReturn(
            behavior = behavior,
            performAction = { actionId -> ic.performEditorAction(actionId) },
            commitNewline = { ic.commitText("\n", 1) },
            sendEnterKey = {
                ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
                ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
            },
        )
    }

    private fun <T> onMain(block: () -> T): T {
        var result: Any? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync { result = block() }
        @Suppress("UNCHECKED_CAST")
        return result as T
    }
}
