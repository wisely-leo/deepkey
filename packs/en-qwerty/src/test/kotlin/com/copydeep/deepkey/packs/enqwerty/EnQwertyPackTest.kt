package com.copydeep.deepkey.packs.enqwerty

import com.copydeep.deepkey.core.model.KeyPageId
import com.copydeep.deepkey.core.model.KeyboardPackId
import com.copydeep.deepkey.core.model.Plane
import com.copydeep.deepkey.core.spi.KeyboardFieldConfig
import com.copydeep.deepkey.core.spi.PageSwitchRequest
import com.copydeep.deepkey.core.tuning.KeyboardStrings
import com.copydeep.deepkey.keyboard.style.KeyboardStyles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EnQwertyPackTest {

    @Test
    fun descriptorAndPageTransitionsMatchContract() {
        assertEquals(KeyboardPackId.EN_QWERTY, EnQwertyPack.id)
        assertTrue(EnQwertyPack.capabilities.isAsciiSafe)
        assertTrue(EnQwertyPack.capabilities.supportsAutoCaps)
        assertFalse(EnQwertyPack.capabilities.usesComposingEngine)
        assertEquals(setOf(KeyPageId.LETTERS, KeyPageId.NUMBERS, KeyPageId.SYMBOLS), EnQwertyPack.pages)

        assertEquals(KeyPageId.LETTERS, EnQwertyPack.resolveInitialPage(KeyboardFieldConfig()))
        assertEquals(
            KeyPageId.NUMBERS,
            EnQwertyPack.resolveInitialPage(KeyboardFieldConfig(initialPlane = Plane.NUMBERS)),
        )
        assertEquals(KeyPageId.NUMBERS, EnQwertyPack.resolvePageSwitch(KeyPageId.LETTERS, PageSwitchRequest.ToNumbers))
        assertEquals(KeyPageId.SYMBOLS, EnQwertyPack.resolvePageSwitch(KeyPageId.NUMBERS, PageSwitchRequest.ToSymbols))
        assertEquals(KeyPageId.LETTERS, EnQwertyPack.resolvePageSwitch(KeyPageId.SYMBOLS, PageSwitchRequest.ToLetters))
        assertNull(EnQwertyPack.resolvePageSwitch(KeyPageId.NUMBERS, PageSwitchRequest.ToggleMore))

        assertEquals(KeyboardStrings.SPACE_HINT_EN_US, EnQwertyPack.spaceHintLabel(KeyPageId.LETTERS))
        assertNull(EnQwertyPack.spaceHintLabel(KeyPageId.NUMBERS))
        assertNull(EnQwertyPack.spaceHintLabel(KeyPageId.SYMBOLS))
        assertNull(EnQwertyPack.spaceHintSpanKeyId(KeyPageId.LETTERS))
    }

    @Test
    fun jumpBackAndRowsMatchStandardEnglishLayout() {
        assertTrue(EnQwertyPack.shouldCharJumpBack(KeyPageId.NUMBERS, "'", chineseInputAllowed = true))
        assertFalse(EnQwertyPack.shouldCharJumpBack(KeyPageId.LETTERS, "'", chineseInputAllowed = true))
        assertFalse(EnQwertyPack.shouldCharJumpBack(KeyPageId.NUMBERS, ".", chineseInputAllowed = true))
        assertFalse(EnQwertyPack.shouldSpaceJumpBack(KeyPageId.NUMBERS, composing = false, chineseInputAllowed = true))

        val spec = KeyboardStyles.forLandscape(false).layout
        val letters = EnQwertyPack.rows(KeyPageId.LETTERS, spec)
        val numbers = EnQwertyPack.rows(KeyPageId.NUMBERS, spec)
        val symbols = EnQwertyPack.rows(KeyPageId.SYMBOLS, spec)
        assertEquals(10, letters[0].size)
        assertEquals(7, numbers[2].size) // #+= + 5 middle keys + delete
        assertEquals(7, symbols[2].size) // 123 + 5 middle keys + delete
    }

    @Test
    fun fullscreenLayoutSwapsTheBottomLanguageKeyForEmojiOnEveryPage() {
        val spec = KeyboardStyles.forLandscape(false).layout
        for (pageId in listOf(KeyPageId.LETTERS, KeyPageId.NUMBERS, KeyPageId.SYMBOLS)) {
            val standard = EnQwertyPack.rows(pageId, spec)
            val fullscreen = EnQwertyPack.rows(pageId, spec, fullscreenLayout = true)
            assertTrue(standard.last().any { it.type == com.copydeep.deepkey.core.model.KeyType.LANGUAGE })
            assertFalse(standard.last().any { it.type == com.copydeep.deepkey.core.model.KeyType.EMOJI })
            val fullscreenBottom = fullscreen.last()
            assertTrue(fullscreenBottom.any { it.type == com.copydeep.deepkey.core.model.KeyType.EMOJI })
            assertFalse(fullscreenBottom.any { it.type == com.copydeep.deepkey.core.model.KeyType.LANGUAGE })
        }
    }
}
