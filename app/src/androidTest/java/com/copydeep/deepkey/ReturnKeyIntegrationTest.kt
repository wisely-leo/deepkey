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
import com.copydeep.deepkey.ime.InputController
import com.copydeep.deepkey.ime.ReturnKey
import com.copydeep.deepkey.ime.SuggestionCoordinator
import com.copydeep.deepkey.keyboard.InputMode
import com.copydeep.deepkey.keyboard.KeyType
import com.copydeep.deepkey.keyboard.KeyboardLayout
import com.copydeep.deepkey.keyboard.KeyboardTheme
import com.copydeep.deepkey.keyboard.KeyboardView
import com.copydeep.deepkey.keyboard.Plane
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
    private var inputMode: InputMode = InputMode.ENGLISH
    private lateinit var coordinator: SuggestionCoordinator
    private var returnTapCount = 0

    @Before
    fun setUp() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        returnTapCount = 0
        onMain {
            view = KeyboardView(context)
            view.listener = object : KeyboardView.Listener {
                override fun onChar(text: String) = Unit
                override fun onAccentChar(text: String) = Unit
                override fun onDelete(): Boolean = false
                override fun onSpace() = Unit
                override fun onReturn() {
                    returnTapCount++
                }
                override fun onLanguageSwitch() = Unit
                override fun onEmojiMenuSelected() = Unit
                override fun onClipboardMenuSelected() = Unit
                override fun onHideKeyboardMenuSelected() = Unit
                override fun onEmoji(text: String) = Unit
                override fun onEmojiPageClosed() = Unit
                override fun onClipboardEntry(text: String) = Unit
                override fun onClipboardClear(tab: com.copydeep.deepkey.ime.clipboard.ClipboardTab) = Unit
                override fun onClipboardDelete(tab: com.copydeep.deepkey.ime.clipboard.ClipboardTab, text: String) = Unit
                override fun onClipboardFavorite(text: String) = Unit
                override fun onClipboardMoveFavorite(text: String, delta: Int) = Unit
                override fun onClipboardPageClosed() = Unit
                override fun onKaomoji() = Unit
                override fun onKaomojiSelected(text: String) = Unit
                override fun onKaomojiClosed() = Unit
                override fun onMoveCursor(direction: Int) = Unit
                override fun onSuggestion(index: Int) = Unit
                override fun onCandidate(index: Int) = Unit
                override fun onShiftStateChanged() = Unit
            }
            layoutView(widthPx = 1080)
            coordinator = SuggestionCoordinator(
                viewProvider = { view },
                sessionProvider = { null },
                editorInfoProvider = { editorInfo },
                inputModeProvider = { inputMode },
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

                val resolved = ReturnKey.resolve(info, chinese = false)
                assertEquals(enLabel, resolved.label)
                assertTrue(resolved.active)
                assertTrue(resolved.action)
                assertEquals(ReturnKey.Behavior.PerformAction(action), resolved.behavior)

                dispatchToRealConnection(resolved.behavior, ic!!)
                assertEquals("EditText must receive exact action=$action", action, receivedActionId)

                for (theme in themes) {
                    view.theme = theme
                    for ((mode, expectedLabel) in listOf(
                        InputMode.ENGLISH to enLabel,
                        InputMode.CHINESE_PINYIN to zhLabel,
                    )) {
                        inputMode = mode
                        view.setInputMode(mode)
                        editorInfo = info
                        view.onEditorInfo(info)
                        coordinator.refresh(newInput = true)

                        assertEquals(expectedLabel, view.returnLabelForTest())
                        assertTrue(view.returnActiveForTest())
                        assertTrue(view.returnActionForTest())
                        assertEquals(
                            "Blue cap expected for action=$action theme=${theme.isDark} mode=$mode",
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

            val multilineState = ReturnKey.resolve(multilineInfo, chinese = true)
            assertEquals("换行", multilineState.label)
            assertFalse(multilineState.active)
            assertFalse(multilineState.action)
            assertEquals(ReturnKey.Behavior.CommitNewline, multilineState.behavior)

            dispatchToRealConnection(multilineState.behavior, multilineIc!!)
            assertEquals("hello\n", standardMultiline.text.toString())
            assertEquals(0, multilineEditorActionCount)
            assertEquals(0, multilineEnterKeyCount)

            // Verify gray modifier cap color in both themes.
            for (theme in listOf(KeyboardTheme.Light, KeyboardTheme.Dark)) {
                view.theme = theme
                inputMode = InputMode.CHINESE_PINYIN
                view.setInputMode(inputMode)
                editorInfo = multilineInfo
                view.onEditorInfo(multilineInfo)
                coordinator.refresh(newInput = true)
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

                val state = ReturnKey.resolve(info, chinese = false)
                assertEquals("return", state.label)
                assertFalse(state.active)
                assertFalse(state.action)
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

            // 3. TYPE_NULL custom view (terminal / game): receives KEYCODE_ENTER DOWN + UP.
            val rawKeys = mutableListOf<Pair<Int, Int>>()
            val dummyView = View(context)
            val rawIc = object : BaseInputConnection(dummyView, false) {
                override fun sendKeyEvent(event: KeyEvent): Boolean {
                    rawKeys += event.keyCode to event.action
                    return true
                }
            }
            val nullInfo = EditorInfo().apply {
                inputType = InputType.TYPE_NULL
                imeOptions = EditorInfo.IME_NULL
            }
            val nullState = ReturnKey.resolve(nullInfo, chinese = false)
            assertEquals("return", nullState.label)
            assertFalse(nullState.active)
            assertEquals(ReturnKey.Behavior.SendEnterKey, nullState.behavior)
            dispatchToRealConnection(nullState.behavior, rawIc)
            assertEquals(
                listOf(
                    KeyEvent.KEYCODE_ENTER to KeyEvent.ACTION_DOWN,
                    KeyEvent.KEYCODE_ENTER to KeyEvent.ACTION_UP,
                ),
                rawKeys,
            )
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

                val zhState = ReturnKey.resolve(info, chinese = true)
                assertEquals(zhLabel, zhState.label)
                assertTrue(zhState.active)
                assertEquals(ReturnKey.Behavior.PerformAction(action), zhState.behavior)
                assertEquals(enLabel, ReturnKey.resolve(info, chinese = false).label)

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
            val customState = ReturnKey.resolve(customInfo, chinese = true)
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
                    coordinator.refresh(newInput = true)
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
            inputMode = InputMode.CHINESE_PINYIN
            view.setInputMode(inputMode)
            val searchInfo = EditorInfo().apply {
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
                imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            }
            editorInfo = searchInfo
            view.onEditorInfo(searchInfo)
            coordinator.refresh(newInput = true)

            // 1. Letters idle -> blue 搜索.
            assertEquals("搜索", view.returnLabelForTest())
            assertTrue(view.returnActiveForTest())
            assertEquals(KeyboardTheme.Light.returnActive, sampleReturnCapColor())

            // 2. Letters composing -> gray 确认.
            view.setChineseComposing(true)
            assertEquals("确认", view.returnLabelForTest())
            assertFalse(view.returnActiveForTest())
            assertFalse(view.returnActionForTest())
            assertEquals(KeyboardTheme.Light.modifier, sampleReturnCapColor())

            // 3. Switch to NUMBERS & SYMBOLS while composing -> restores blue 搜索.
            tapKey("switch_numbers", Plane.LETTERS, InputMode.CHINESE_PINYIN)
            assertEquals(Plane.NUMBERS, view.plane)
            assertEquals("搜索", view.returnLabelForTest())
            assertTrue(view.returnActiveForTest())
            assertEquals(KeyboardTheme.Light.returnActive, sampleReturnCapColor())

            tapKey("switch_symbols", Plane.NUMBERS, InputMode.CHINESE_PINYIN)
            assertEquals(Plane.SYMBOLS, view.plane)
            assertEquals("搜索", view.returnLabelForTest())
            assertTrue(view.returnActiveForTest())
            assertEquals(KeyboardTheme.Light.returnActive, sampleReturnCapColor())

            // 4. Return to LETTERS while still composing -> back to gray 确认.
            tapKey("switch_alpha", Plane.SYMBOLS, InputMode.CHINESE_PINYIN)
            assertEquals(Plane.LETTERS, view.plane)
            assertEquals("确认", view.returnLabelForTest())
            assertFalse(view.returnActiveForTest())

            // 5. End composing -> back to blue 搜索.
            view.setChineseComposing(false)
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
            coordinator.refresh(newInput = true)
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

    private fun layoutView(widthPx: Int) {
        val widthSpec = View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY)
        val heightSpec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        view.measure(widthSpec, heightSpec)
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)
    }

    private fun returnKeyRect(): android.graphics.RectF {
        val key = KeyboardLayout.rows(view.plane, inputMode)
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

    private fun tapKey(id: String, plane: Plane, mode: InputMode) {
        val key = KeyboardLayout.rows(plane, mode).flatten().first { it.id == id }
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
