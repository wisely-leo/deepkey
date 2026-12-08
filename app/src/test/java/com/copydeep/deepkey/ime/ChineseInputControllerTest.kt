package com.copydeep.deepkey.ime

import com.copydeep.deepkey.ime.ChineseInputController.InputAction
import org.junit.Assert.assertEquals
import org.junit.Test

class ChineseInputControllerTest {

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
}
