package com.copydeep.deepkey.ime

import android.text.InputType
import android.view.inputmethod.EditorInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReturnKeyTest {

    private fun resolve(
        action: Int = EditorInfo.IME_ACTION_UNSPECIFIED,
        chinese: Boolean = false,
        inputType: Int = InputType.TYPE_CLASS_TEXT,
        extraFlags: Int = 0,
        actionLabel: CharSequence? = null,
        actionId: Int = EditorInfo.IME_ACTION_UNSPECIFIED,
    ): ReturnKey.State = ReturnKey.resolve(
        imeOptions = action or extraFlags,
        inputType = inputType,
        actionLabel = actionLabel,
        actionId = actionId,
        chinese = chinese,
    )

    @Test
    fun nullEditorInfoFallsBackToPlainReturnAndEnterKey() {
        val en = ReturnKey.resolve(editorInfo = null, chinese = false)
        assertEquals("return", en.label)
        assertFalse(en.active)
        assertFalse(en.action)
        assertEquals(ReturnKey.Behavior.SendEnterKey, en.behavior)

        val zh = ReturnKey.resolve(editorInfo = null, chinese = true)
        assertEquals("换行", zh.label)
        assertFalse(zh.active)
        assertFalse(zh.action)
        assertEquals(ReturnKey.Behavior.SendEnterKey, zh.behavior)
    }

    @Test
    fun singleLineNoneAndUnspecifiedUsePlainReturnWithEnterKey() {
        for (action in listOf(EditorInfo.IME_ACTION_NONE, EditorInfo.IME_ACTION_UNSPECIFIED)) {
            val en = resolve(action = action, chinese = false)
            assertEquals("return", en.label)
            assertFalse(en.action)
            assertFalse(en.active)
            assertEquals(ReturnKey.Behavior.SendEnterKey, en.behavior)

            val zh = resolve(action = action, chinese = true)
            assertEquals("换行", zh.label)
            assertFalse(zh.action)
            assertFalse(zh.active)
            assertEquals(ReturnKey.Behavior.SendEnterKey, zh.behavior)
        }
    }

    @Test
    fun standardActionsMapToLocalizedIosLabelsAndPerformAction() {
        val cases = listOf(
            Triple(EditorInfo.IME_ACTION_GO, "go", "前往"),
            Triple(EditorInfo.IME_ACTION_SEARCH, "search", "搜索"),
            Triple(EditorInfo.IME_ACTION_SEND, "send", "发送"),
            Triple(EditorInfo.IME_ACTION_NEXT, "next", "下一项"),
            Triple(EditorInfo.IME_ACTION_DONE, "done", "完成"),
            Triple(EditorInfo.IME_ACTION_PREVIOUS, "previous", "上一项"),
        )
        for ((action, enLabel, zhLabel) in cases) {
            val en = resolve(action = action, chinese = false)
            assertEquals(enLabel, en.label)
            assertTrue("en action=$action", en.action)
            assertTrue("en action=$action", en.active)
            assertEquals(ReturnKey.Behavior.PerformAction(action), en.behavior)

            val zh = resolve(action = action, chinese = true)
            assertEquals(zhLabel, zh.label)
            assertTrue("zh action=$action", zh.action)
            assertTrue("zh action=$action", zh.active)
            assertEquals(ReturnKey.Behavior.PerformAction(action), zh.behavior)
        }
    }

    @Test
    fun multilineWithoutNoEnterActionHonoursDeclaredAction() {
        // Real translation-app EditorInfo captured via dumpsys:
        // inputType=0x20001 (TYPE_CLASS_TEXT | TYPE_TEXT_FLAG_MULTI_LINE),
        // imeOptions=0x10000006 (IME_FLAG_NO_EXTRACT_UI | IME_ACTION_DONE).
        val translationZh = ReturnKey.resolve(
            imeOptions = 0x10000006,
            inputType = 0x20001,
            chinese = true,
        )
        assertEquals("完成", translationZh.label)
        assertTrue(translationZh.active)
        assertTrue(translationZh.action)
        assertEquals(ReturnKey.Behavior.PerformAction(EditorInfo.IME_ACTION_DONE), translationZh.behavior)

        val multiline = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        for (action in listOf(
            EditorInfo.IME_ACTION_GO,
            EditorInfo.IME_ACTION_SEARCH,
            EditorInfo.IME_ACTION_SEND,
            EditorInfo.IME_ACTION_NEXT,
            EditorInfo.IME_ACTION_DONE,
            EditorInfo.IME_ACTION_PREVIOUS,
        )) {
            val s = resolve(action = action, inputType = multiline)
            assertTrue("multiline action=$action must stay active", s.active)
            assertTrue("multiline action=$action must stay action", s.action)
            assertEquals(ReturnKey.Behavior.PerformAction(action), s.behavior)
        }
    }

    @Test
    fun standardMultilineWithNoEnterActionCommitsNewline() {
        // Real standard multiline EditText captured via dumpsys:
        // inputType=0x24001 (TYPE_CLASS_TEXT | CAP_SENTENCES | MULTI_LINE),
        // imeOptions=0x50000006 (NO_ENTER_ACTION | NO_EXTRACT_UI | ACTION_DONE).
        val en = ReturnKey.resolve(
            imeOptions = 0x50000006,
            inputType = 0x24001,
            chinese = false,
        )
        assertEquals("return", en.label)
        assertFalse(en.active)
        assertFalse(en.action)
        assertEquals(ReturnKey.Behavior.CommitNewline, en.behavior)

        val zh = ReturnKey.resolve(
            imeOptions = 0x50000006,
            inputType = 0x24001,
            chinese = true,
        )
        assertEquals("换行", zh.label)
        assertFalse(zh.active)
        assertFalse(zh.action)
        assertEquals(ReturnKey.Behavior.CommitNewline, zh.behavior)
    }

    @Test
    fun multilineWithNoneOrUnspecifiedCommitsNewline() {
        val multiline = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        for (action in listOf(EditorInfo.IME_ACTION_NONE, EditorInfo.IME_ACTION_UNSPECIFIED)) {
            val s = resolve(action = action, inputType = multiline, chinese = true)
            assertEquals("换行", s.label)
            assertFalse(s.active)
            assertFalse(s.action)
            assertEquals(ReturnKey.Behavior.CommitNewline, s.behavior)
        }
    }

    @Test
    fun singleLineWithNoEnterActionSendsEnterKey() {
        val s = resolve(
            action = EditorInfo.IME_ACTION_SEARCH,
            extraFlags = EditorInfo.IME_FLAG_NO_ENTER_ACTION,
            inputType = InputType.TYPE_CLASS_TEXT,
        )
        assertEquals("return", s.label)
        assertFalse(s.active)
        assertFalse(s.action)
        assertEquals(ReturnKey.Behavior.SendEnterKey, s.behavior)
    }

    @Test
    fun typeNullSendsEnterKeyByDefaultButRespectsExplicitAction() {
        val terminal = resolve(
            action = EditorInfo.IME_ACTION_UNSPECIFIED,
            inputType = InputType.TYPE_NULL,
        )
        assertEquals("return", terminal.label)
        assertFalse(terminal.active)
        assertFalse(terminal.action)
        assertEquals(ReturnKey.Behavior.SendEnterKey, terminal.behavior)

        val customSearchView = resolve(
            action = EditorInfo.IME_ACTION_SEARCH,
            inputType = InputType.TYPE_NULL,
            chinese = true,
        )
        assertEquals("搜索", customSearchView.label)
        assertTrue(customSearchView.active)
        assertTrue(customSearchView.action)
        assertEquals(
            ReturnKey.Behavior.PerformAction(EditorInfo.IME_ACTION_SEARCH),
            customSearchView.behavior,
        )
    }

    @Test
    fun nonTextInputClassesUseStandardActionsAndSendEnterWhenPlain() {
        val nonTextClasses = listOf(
            InputType.TYPE_CLASS_NUMBER,
            InputType.TYPE_CLASS_PHONE,
            InputType.TYPE_CLASS_DATETIME,
            // Stray MULTI_LINE bit on a non-text class must not be treated as multiline text.
            InputType.TYPE_CLASS_NUMBER or InputType.TYPE_TEXT_FLAG_MULTI_LINE,
        )
        for (inputType in nonTextClasses) {
            assertFalse(ReturnKey.isMultilineText(inputType))

            val done = resolve(action = EditorInfo.IME_ACTION_DONE, inputType = inputType, chinese = true)
            assertEquals("完成", done.label)
            assertTrue(done.active)
            assertEquals(ReturnKey.Behavior.PerformAction(EditorInfo.IME_ACTION_DONE), done.behavior)

            val plain = resolve(action = EditorInfo.IME_ACTION_NONE, inputType = inputType)
            assertEquals("return", plain.label)
            assertFalse(plain.active)
            assertEquals(ReturnKey.Behavior.SendEnterKey, plain.behavior)
        }
    }

    @Test
    fun imeMultiLineFlagAloneIsNotEditorMultiline() {
        val imeMultiLine = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_IME_MULTI_LINE
        assertFalse(ReturnKey.isMultilineText(imeMultiLine))

        val search = resolve(action = EditorInfo.IME_ACTION_SEARCH, inputType = imeMultiLine)
        assertEquals("search", search.label)
        assertTrue(search.active)
        assertEquals(ReturnKey.Behavior.PerformAction(EditorInfo.IME_ACTION_SEARCH), search.behavior)

        val plain = resolve(action = EditorInfo.IME_ACTION_NONE, inputType = imeMultiLine)
        assertEquals(ReturnKey.Behavior.SendEnterKey, plain.behavior)
    }

    @Test
    fun customActionLabelAndIdTakePrecedenceOverImeMaskAction() {
        val customId = 100
        val multiline = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE

        val s = resolve(
            action = EditorInfo.IME_ACTION_DONE,
            inputType = multiline,
            actionLabel = "翻译",
            actionId = customId,
            chinese = true,
        )
        assertEquals("翻译", s.label)
        assertTrue(s.active)
        assertTrue(s.action)
        assertEquals(ReturnKey.Behavior.PerformAction(customId), s.behavior)

        val withUnspecifiedMask = resolve(
            action = EditorInfo.IME_ACTION_UNSPECIFIED,
            actionLabel = "Translate",
            actionId = EditorInfo.IME_ACTION_SEARCH,
        )
        assertEquals("Translate", withUnspecifiedMask.label)
        assertTrue(withUnspecifiedMask.active)
        assertEquals(
            ReturnKey.Behavior.PerformAction(EditorInfo.IME_ACTION_SEARCH),
            withUnspecifiedMask.behavior,
        )
    }

    @Test
    fun customActionLabelIsSanitizedAndIgnoredWhenBlankOrZeroIdOrSuppressed() {
        val messy = resolve(
            actionLabel = "  翻译\n\t搜索  ",
            actionId = 42,
        )
        assertEquals("翻译 搜索", messy.label)
        assertTrue(messy.active)
        assertEquals(ReturnKey.Behavior.PerformAction(42), messy.behavior)

        val blankLabel = resolve(
            action = EditorInfo.IME_ACTION_SEARCH,
            actionLabel = "  \n\t ",
            actionId = 42,
            chinese = true,
        )
        assertEquals("搜索", blankLabel.label)
        assertEquals(ReturnKey.Behavior.PerformAction(EditorInfo.IME_ACTION_SEARCH), blankLabel.behavior)

        val zeroId = resolve(
            action = EditorInfo.IME_ACTION_GO,
            actionLabel = "翻译",
            actionId = EditorInfo.IME_ACTION_UNSPECIFIED,
            chinese = true,
        )
        assertEquals("前往", zeroId.label)
        assertEquals(ReturnKey.Behavior.PerformAction(EditorInfo.IME_ACTION_GO), zeroId.behavior)

        val zeroIdNoMask = resolve(
            action = EditorInfo.IME_ACTION_UNSPECIFIED,
            actionLabel = "翻译",
            actionId = EditorInfo.IME_ACTION_UNSPECIFIED,
            chinese = true,
        )
        assertEquals("换行", zeroIdNoMask.label)
        assertFalse(zeroIdNoMask.active)
        assertEquals(ReturnKey.Behavior.SendEnterKey, zeroIdNoMask.behavior)

        val suppressedMultiline = resolve(
            extraFlags = EditorInfo.IME_FLAG_NO_ENTER_ACTION,
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE,
            actionLabel = "翻译",
            actionId = 42,
            chinese = true,
        )
        assertEquals("换行", suppressedMultiline.label)
        assertFalse(suppressedMultiline.active)
        assertFalse(suppressedMultiline.action)
        assertEquals(ReturnKey.Behavior.CommitNewline, suppressedMultiline.behavior)
    }

    @Test
    fun unknownActionCodesFallbackToUnstyledPlainReturn() {
        val multiline = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        for (unknown in listOf(8, 42, EditorInfo.IME_MASK_ACTION)) {
            val single = resolve(action = unknown, inputType = InputType.TYPE_CLASS_TEXT, chinese = true)
            assertEquals("换行", single.label)
            assertFalse("unknown=$unknown must not highlight", single.active)
            assertFalse("unknown=$unknown must not mark action", single.action)
            assertEquals(ReturnKey.Behavior.SendEnterKey, single.behavior)

            val multi = resolve(action = unknown, inputType = multiline, chinese = false)
            assertEquals("return", multi.label)
            assertFalse(multi.active)
            assertFalse(multi.action)
            assertEquals(ReturnKey.Behavior.CommitNewline, multi.behavior)
        }
    }

    @Test
    fun unrelatedImeFlagsDoNotSuppressAction() {
        val allBenignFlags = EditorInfo.IME_FLAG_NO_EXTRACT_UI or
            EditorInfo.IME_FLAG_NO_FULLSCREEN or
            EditorInfo.IME_FLAG_NO_ACCESSORY_ACTION or
            EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING or
            EditorInfo.IME_FLAG_FORCE_ASCII or
            EditorInfo.IME_FLAG_NAVIGATE_NEXT or
            EditorInfo.IME_FLAG_NAVIGATE_PREVIOUS

        val s = resolve(
            action = EditorInfo.IME_ACTION_SEARCH,
            extraFlags = allBenignFlags,
            chinese = true,
        )
        assertEquals("搜索", s.label)
        assertTrue(s.active)
        assertTrue(s.action)
        assertEquals(ReturnKey.Behavior.PerformAction(EditorInfo.IME_ACTION_SEARCH), s.behavior)
    }
}
