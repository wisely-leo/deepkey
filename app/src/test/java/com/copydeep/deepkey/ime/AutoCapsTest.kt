package com.copydeep.deepkey.ime

import android.text.InputType
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoCapsTest {

    private val sentences =
        InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
    private val words =
        InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
    private val characters =
        InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
    private val plain = InputType.TYPE_CLASS_TEXT

    private fun capsSentences(text: String?) = AutoCaps.shouldCapitalize(sentences, text)

    @Test
    fun emptyFieldStartsASentence() {
        assertTrue(capsSentences(""))
        assertTrue(capsSentences("   "))
        assertTrue(capsSentences("\n"))
    }

    @Test
    fun midSentenceIsLowercase() {
        assertFalse(capsSentences("Hello"))
        assertFalse(capsSentences("Hello "))
        assertFalse(capsSentences("Hello wor"))
    }

    @Test
    fun afterSentenceTerminatorIsUppercase() {
        assertTrue(capsSentences("Hello."))
        assertTrue(capsSentences("Hello. "))
        assertTrue(capsSentences("Hello! "))
        assertTrue(capsSentences("Hello?"))
        assertTrue(capsSentences("Hello.\n"))
    }

    @Test
    fun afterNewlineIsUppercase() {
        assertTrue(capsSentences("Hello\n"))
        assertTrue(capsSentences("Hello\r\n"))
    }

    @Test
    fun closingQuoteAfterTerminatorIsUppercase() {
        assertTrue(capsSentences("\"Hi.\" "))
        assertFalse(capsSentences("\"Hi\" "))
    }

    @Test
    fun wordModeCapitalizesAfterWhitespace() {
        assertTrue(AutoCaps.shouldCapitalize(words, ""))
        assertTrue(AutoCaps.shouldCapitalize(words, "Hello "))
        assertFalse(AutoCaps.shouldCapitalize(words, "Hello"))
    }

    @Test
    fun characterModeAlwaysCapitalizes() {
        assertTrue(AutoCaps.shouldCapitalize(characters, "Hello"))
    }

    @Test
    fun noFlagDoesNotCapitalize() {
        assertFalse(AutoCaps.shouldCapitalize(plain, ""))
        assertFalse(AutoCaps.shouldCapitalize(plain, "Hello. "))
    }

    @Test
    fun missingTextDoesNotCapitalize() {
        assertFalse(capsSentences(null))
    }

    @Test
    fun numericFlagsSharingTextCapBitsDoNotCapitalize() {
        val signedNumber = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_SIGNED
        val decimalNumber = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        assertFalse(AutoCaps.shouldCapitalize(signedNumber, ""))
        assertFalse(AutoCaps.shouldCapitalize(signedNumber, "123"))
        assertFalse(AutoCaps.shouldCapitalize(decimalNumber, ""))
        assertFalse(AutoCaps.shouldCapitalize(decimalNumber, "12 "))
    }
}
