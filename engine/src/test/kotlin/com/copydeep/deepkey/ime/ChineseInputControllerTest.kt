package com.copydeep.deepkey.ime

import com.copydeep.deepkey.core.spi.EditorGateway
import com.copydeep.deepkey.core.spi.MainScheduler
import com.copydeep.deepkey.ime.ChineseInputController.InputAction
import com.copydeep.deepkey.ime.chinese.FakeChineseEngine
import com.copydeep.deepkey.ime.chinese.PendingChineseEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChineseInputControllerTest {

    private class FakeEditorGateway : EditorGateway {
        val committed = StringBuilder()
        var composing: String = ""
        var finishCalls = 0

        override fun textBeforeCursor(maxChars: Int): CharSequence =
            (committed.toString() + composing).takeLast(maxChars)

        override fun commit(text: String) {
            composing = ""
            committed.append(text)
        }

        override fun batchEdit(block: () -> Unit) = block()

        override fun setComposingText(text: String) {
            composing = text
        }

        var failReplace = false

        override fun replaceWithComposing(text: String, existingText: String) {
            if (composing.isEmpty() && committed.endsWith(existingText)) {
                committed.setLength(committed.length - existingText.length)
            }
            composing = text
        }

        override fun tryReplaceWithComposing(text: String, existingText: String): Boolean {
            if (failReplace) return false
            replaceWithComposing(text, existingText)
            return true
        }

        override fun clearComposing() {
            composing = ""
        }

        override fun finishComposing() {
            committed.append(composing)
            composing = ""
            finishCalls++
        }

        override fun space() {
            commit(" ")
        }
    }

    private class FakeScheduler : MainScheduler {
        val scheduled = mutableListOf<Runnable>()
        override fun post(runnable: Runnable) {
            scheduled += runnable
        }
        override fun postDelayed(runnable: Runnable, delayMs: Long) {
            scheduled += runnable
        }
        override fun removeCallbacks(runnable: Runnable) {
            scheduled.remove(runnable)
        }
    }

    @Test
    fun controllerComposesSelectsPrefixAndRestoresAcrossRotation() {
        val editor = FakeEditorGateway()
        val scheduler = FakeScheduler()
        val engine = FakeChineseEngine()
        val session = InputSession(chinese = engine)
        val learned = mutableListOf<Pair<String, String?>>()
        var clearedCandidates = 0
        val fieldKey = EditorFieldKey("com.app", 1, 1, null)

        val controller = ChineseInputController(
            editor = editor,
            onClearCandidates = { clearedCandidates++ },
            sessionProvider = { session },
            scheduler = scheduler,
            settleMs = 1500L,
            isChineseMode = { true },
            canCompose = { true },
            onWordCommitted = { word, ctx -> learned += word to ctx?.toString() },
        )
        controller.onStartInputView(fieldKey)

        // Lowercase pinyin composes; uppercase commits literal pinyin first and returns false.
        assertTrue(controller.inputChar("n"))
        assertTrue(controller.inputChar("i"))
        assertTrue(controller.isComposing)
        assertEquals("ni", editor.composing)

        // Rotation preserves composing and re-marks text on the same field.
        controller.onConfigurationChanged()
        controller.onFinishInputView() // ignored during rotation
        assertEquals(0, clearedCandidates)
        editor.finishComposing() // simulate framework committing text on view recreation
        assertEquals("ni", editor.committed.toString())

        controller.onStartInputView(fieldKey, restarting = true)
        assertEquals("ni", editor.composing)
        assertTrue(controller.isComposing)

        // Candidate selection commits Chinese and notifies learning tracker.
        assertTrue(controller.selectCandidate(0))
        assertFalse(controller.isComposing)
        assertEquals("你", editor.committed.toString())
        assertEquals(listOf("你" to ""), learned)

        // Normal finish clears candidates.
        controller.reset()
        controller.onFinishInputView()
        assertEquals(1, clearedCandidates)
    }

    @Test
    fun lowercaseAsciiLettersComposePinyin() {
        for (ch in 'a'..'z') {
            assertEquals(
                "lowercase '$ch' should compose pinyin",
                InputAction.PINYIN_LETTER,
                ChineseInputController.classifyInput(ch.toString()),
            )
        }
    }

    @Test
    fun uppercaseAsciiLettersCommitAsLiteralCharacters() {
        for (ch in 'A'..'Z') {
            assertEquals(
                "uppercase '$ch' should commit directly",
                InputAction.UPPERCASE_LITERAL,
                ChineseInputController.classifyInput(ch.toString()),
            )
        }
    }

    @Test
    fun digitsPunctuationAndMultiCharStringsAreNonLetters() {
        for (sample in listOf("", "0", "9", "，", "。", "?", "AB", "ni", "Ā", "ü")) {
            assertEquals(
                "sample '$sample' should classify as non-letter",
                InputAction.NON_LETTER,
                ChineseInputController.classifyInput(sample),
            )
        }
    }

    @Test
    fun extractContextBeforeCommitStripsTrailingComposingForPrefixSelections() {
        assertEquals(
            "今天",
            ChineseInputController.extractContextBeforeCommit(
                after = "今天你hao",
                committed = "你",
                trailingComposing = "hao",
            )?.toString(),
        )
        assertEquals(
            "",
            ChineseInputController.extractContextBeforeCommit(
                after = "你hao",
                committed = "你",
                trailingComposing = "hao",
            )?.toString(),
        )
        assertEquals(
            "今天",
            ChineseInputController.extractContextBeforeCommit(
                after = "今天你好",
                committed = "你好",
            )?.toString(),
        )
    }

    @Test
    fun editorFieldKeyDistinguishesImeOptionsAndFieldName() {
        val a = EditorFieldKey("com.app", 1, 0, null, imeOptions = 2, fieldName = "user")
        val b = EditorFieldKey("com.app", 1, 0, null, imeOptions = 6, fieldName = "user")
        val c = EditorFieldKey("com.app", 1, 0, null, imeOptions = 2, fieldName = "email")
        assertNotEquals(a, b)
        assertNotEquals(a, c)
    }

    @Test
    fun restoreMatchesProvisionalT9EditorTextWhenRestoredStateExpandsToFullPinyin() {
        val editor = FakeEditorGateway()
        val scheduler = FakeScheduler()
        var currentState: com.copydeep.deepkey.core.model.ComposingState? = null
        val t9Engine = object : com.copydeep.deepkey.core.model.ChineseEngine {
            override val schema = com.copydeep.deepkey.core.model.ChineseSchema.T9
            override val composing get() = currentState
            override fun literalText(): String? = currentState?.text
            override fun input(letter: Char) = input(letter, null)
            override fun input(
                letter: Char,
                tapHint: com.copydeep.deepkey.core.model.PinyinTapHint?,
            ): com.copydeep.deepkey.core.model.ComposingState {
                // Simulate provisional/pending echo displaying "64426" before full Rime resolves.
                val raw = (currentState?.rawBuffer.orEmpty()) + letter
                val next = com.copydeep.deepkey.core.model.ComposingState(
                    text = raw,
                    candidates = emptyList(),
                    rawBuffer = raw,
                )
                currentState = next
                return next
            }
            override fun backspace() = null
            override fun select(index: Int) = null
            override fun commit(): String? = null
            override fun restore(buffer: String, lockedPinyin: String?): com.copydeep.deepkey.core.model.ComposingState {
                // After rotation, Rime resolves the raw T9 digits into full spaced pinyin.
                val restored = com.copydeep.deepkey.core.model.ComposingState(
                    text = "ni hao",
                    candidates = listOf("你好"),
                    rawBuffer = buffer,
                    lockedPinyin = lockedPinyin,
                )
                currentState = restored
                return restored
            }
            override fun reset() {
                currentState = null
            }
        }
        val session = InputSession(chinese = t9Engine)
        val fieldKey = EditorFieldKey("com.app", 1, 1, null)
        val controller = ChineseInputController(
            editor = editor,
            onClearCandidates = {},
            sessionProvider = { session },
            scheduler = scheduler,
            settleMs = 1500L,
            isChineseMode = { true },
            canCompose = { true },
        )
        controller.onStartInputView(fieldKey)
        for (digit in "64426") {
            assertTrue(controller.inputT9Token(digit))
        }
        assertEquals("64426", editor.composing)

        // Rotation that runs onFinishInputView before onStartInputView commits "64426" to editor
        // and resets the engine session while keeping pendingComposition ("64426").
        controller.onFinishInputView()
        assertEquals("64426", editor.committed.toString())
        assertFalse(controller.isComposing)

        controller.onStartInputView(fieldKey, restarting = true)
        assertTrue("composition should be restored instead of dropped", controller.isComposing)
        assertEquals("ni hao", editor.composing)
        assertEquals("provisional digits must be replaced without duplication", "", editor.committed.toString())
    }

    @Test
    fun aManualSyllableBreakKeepsTheAutomaticDisplay() {
        val editor = FakeEditorGateway()
        val scheduler = FakeScheduler()
        val session = InputSession(chinese = PendingChineseEngine())
        val fieldKey = EditorFieldKey("com.app", 1, 1, null)
        val controller = ChineseInputController(
            editor = editor,
            onClearCandidates = {},
            sessionProvider = { session },
            scheduler = scheduler,
            settleMs = 1500L,
            isChineseMode = { true },
            canCompose = { true },
        )
        controller.onStartInputView(fieldKey)
        for (ch in "nihaoma") assertTrue(controller.inputChar(ch.toString()))
        assertEquals("ni'hao'ma", editor.composing)

        // The long-press gesture appends a manual separator; the automatic
        // syllables before it must stay instead of collapsing to `nihaoma'`.
        assertTrue(controller.toggleSyllableBreak())
        assertEquals("ni'hao'ma'", editor.composing)

        // Pressing again removes the manual separator and the display returns
        // to the purely automatic reading.
        assertTrue(controller.toggleSyllableBreak())
        assertEquals("ni'hao'ma", editor.composing)
    }

    @Test
    fun activityRecreationRotationCallingOnFinishInputPreservesChineseComposition() {
        val editor = FakeEditorGateway()
        val scheduler = FakeScheduler()
        val engine = FakeChineseEngine()
        val session = InputSession(chinese = engine)
        val fieldKey = EditorFieldKey("com.app", 1, 1, null)
        val controller = ChineseInputController(
            editor = editor,
            onClearCandidates = {},
            sessionProvider = { session },
            scheduler = scheduler,
            settleMs = 1500L,
            isChineseMode = { true },
            canCompose = { true },
        )

        controller.onStartInputView(fieldKey)
        assertTrue(controller.inputChar("n"))
        assertTrue(controller.inputChar("i"))
        assertEquals("ni", editor.composing)

        // Standard Activity recreation order on rotation:
        // onConfigurationChanged -> onFinishInputView -> onFinishInput -> onStartInputView.
        controller.onConfigurationChanged()
        controller.onFinishInputView()
        controller.onFinishInput()
        editor.finishComposing()
        assertEquals("ni", editor.committed.toString())

        controller.onStartInputView(fieldKey, restarting = false)
        assertTrue("composition must survive onFinishInput during rotation", controller.isComposing)
        assertEquals("ni", editor.composing)
        assertEquals("", editor.committed.toString())

        // Non-rotation onFinishInput clears the active Rime session cleanly.
        controller.reset()
        assertTrue(controller.inputChar("n"))
        assertTrue(controller.isComposing)
        controller.onFinishInput()
        assertFalse("non-rotation onFinishInput must reset active composing session", controller.isComposing)
    }

    @Test
    fun rotationRestoreResetsChineseSessionWhenReplaceWithComposingFails() {
        val editor = FakeEditorGateway()
        val scheduler = FakeScheduler()
        val engine = FakeChineseEngine()
        val session = InputSession(chinese = engine)
        val fieldKey = EditorFieldKey("com.app", 1, 1, null)
        val controller = ChineseInputController(
            editor = editor,
            onClearCandidates = {},
            sessionProvider = { session },
            scheduler = scheduler,
            settleMs = 1500L,
            isChineseMode = { true },
            canCompose = { true },
        )

        controller.onStartInputView(fieldKey)
        assertTrue(controller.inputChar("n"))
        assertTrue(controller.inputChar("i"))
        controller.onConfigurationChanged()
        controller.onFinishInputView()
        editor.finishComposing()

        editor.failReplace = true
        controller.onStartInputView(fieldKey, restarting = false)
        assertFalse("failed replaceWithComposing must reset composing instead of risking duplicate text", controller.isComposing)
        assertEquals("", editor.composing)
    }
}
