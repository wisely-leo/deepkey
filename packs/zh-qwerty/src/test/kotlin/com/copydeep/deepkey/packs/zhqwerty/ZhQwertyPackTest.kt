package com.copydeep.deepkey.packs.zhqwerty

import com.copydeep.deepkey.core.model.KeyPageId
import com.copydeep.deepkey.core.model.KeyType
import com.copydeep.deepkey.core.model.KeyboardPackId
import com.copydeep.deepkey.core.model.Plane
import com.copydeep.deepkey.core.spi.KeyboardFieldConfig
import com.copydeep.deepkey.core.spi.PageSwitchRequest
import com.copydeep.deepkey.core.tuning.KeyboardStrings
import com.copydeep.deepkey.keyboard.KeyboardMetrics
import com.copydeep.deepkey.keyboard.pack.HostPageBuildContext
import com.copydeep.deepkey.keyboard.style.KeyboardEnvironment
import com.copydeep.deepkey.keyboard.style.KeyboardLayoutMode
import com.copydeep.deepkey.keyboard.style.KeyboardOrientation
import com.copydeep.deepkey.keyboard.style.KeyboardSettings
import com.copydeep.deepkey.keyboard.style.KeyboardStyles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ZhQwertyPackTest {

    @Test
    fun capabilitiesPageTransitionsAndJumpRulesMatchContract() {
        assertEquals(KeyboardPackId.ZH_QWERTY, ZhQwertyPack.id)
        assertFalse(ZhQwertyPack.capabilities.isAsciiSafe)
        assertTrue(ZhQwertyPack.capabilities.usesComposingEngine)
        assertFalse(ZhQwertyPack.capabilities.usesT9Grid)
        assertTrue(ZhQwertyPack.allowsTapHint(KeyPageId.LETTERS))
        assertFalse(ZhQwertyPack.allowsTapHint(KeyPageId.NUMBERS))

        assertEquals(KeyPageId.NUMBERS, ZhQwertyPack.resolveInitialPage(KeyboardFieldConfig(initialPlane = Plane.NUMBERS)))
        assertEquals(KeyPageId.SYMBOLS, ZhQwertyPack.resolvePageSwitch(KeyPageId.NUMBERS, PageSwitchRequest.ToSymbols))

        assertTrue(ZhQwertyPack.shouldCharJumpBack(KeyPageId.NUMBERS, "。", chineseInputAllowed = true))
        assertFalse(ZhQwertyPack.shouldCharJumpBack(KeyPageId.NUMBERS, "1", chineseInputAllowed = true))
        assertTrue(ZhQwertyPack.shouldSpaceJumpBack(KeyPageId.NUMBERS, composing = false, chineseInputAllowed = true))
        assertFalse(ZhQwertyPack.shouldSpaceJumpBack(KeyPageId.NUMBERS, composing = true, chineseInputAllowed = true))

        assertEquals(KeyboardStrings.SPACE_HINT_ZH_CN, ZhQwertyPack.spaceHintLabel(KeyPageId.LETTERS))
        assertNull(ZhQwertyPack.spaceHintLabel(KeyPageId.NUMBERS))
        assertNull(ZhQwertyPack.spaceHintLabel(KeyPageId.SYMBOLS))
        assertNull(ZhQwertyPack.spaceHintSpanKeyId(KeyPageId.LETTERS))
    }

    @Test
    fun composingOverridesSpaceLabelToSelectAndSymbolsIncludesKaomoji() {
        val env = KeyboardEnvironment(
            windowWidthPx = 1080,
            displayWidthPx = 1080,
            displayHeightPx = 2400,
            density = 3.0f,
            windowLeftPx = 0f,
            orientation = KeyboardOrientation.PORTRAIT,
            isButtonNavigation = false,
        )
        val metrics = KeyboardMetrics.compute(env, suggestionBarVisible = true)
        val idleKeys = ZhQwertyPack.buildKeyRects(
            pageId = KeyPageId.LETTERS,
            context = HostPageBuildContext(env, metrics, composing = false, chineseInputAllowed = true, suggestionBarVisible = true),
            extension = null,
        )
        val composingKeys = ZhQwertyPack.buildKeyRects(
            pageId = KeyPageId.LETTERS,
            context = HostPageBuildContext(env, metrics, composing = true, chineseInputAllowed = true, suggestionBarVisible = true),
            extension = null,
        )
        assertEquals(KeyboardStrings.SPACE_ZH, idleKeys.first { it.key.type == KeyType.SPACE }.key.label)
        assertEquals(KeyboardStrings.SELECT_ZH, composingKeys.first { it.key.type == KeyType.SPACE }.key.label)

        val symbols = ZhQwertyPack.rows(KeyPageId.SYMBOLS, KeyboardStyles.forLandscape(false).layout)
        assertTrue(symbols.flatten().any { it.type == KeyType.KAOMOJI })
    }

    @Test
    fun fullscreenLayoutSwapsTheGridGlobeForEmojiOnEveryPage() {
        val env = KeyboardEnvironment(
            windowWidthPx = 1080,
            displayWidthPx = 1080,
            displayHeightPx = 2400,
            density = 3.0f,
            windowLeftPx = 0f,
            orientation = KeyboardOrientation.PORTRAIT,
            isButtonNavigation = false,
            settings = KeyboardSettings(
                keyboardLayoutMode = KeyboardLayoutMode.FULLSCREEN,
            ),
        )
        val metrics = KeyboardMetrics.compute(env, suggestionBarVisible = true)
        for (pageId in listOf(KeyPageId.LETTERS, KeyPageId.NUMBERS, KeyPageId.SYMBOLS)) {
            val keys = ZhQwertyPack.buildKeyRects(
                pageId = pageId,
                context = HostPageBuildContext(env, metrics, composing = false, chineseInputAllowed = true, suggestionBarVisible = true),
                extension = null,
            )
            assertTrue(pageId.value, keys.any { it.key.type == KeyType.EMOJI })
            assertFalse(pageId.value, keys.any { it.key.type == KeyType.LANGUAGE })
        }
        val standardEnv = KeyboardEnvironment(
            windowWidthPx = 1080,
            displayWidthPx = 1080,
            displayHeightPx = 2400,
            density = 3.0f,
            windowLeftPx = 0f,
            orientation = KeyboardOrientation.PORTRAIT,
            isButtonNavigation = false,
        )
        val standardMetrics = KeyboardMetrics.compute(standardEnv, suggestionBarVisible = true)
        val standardNumbers = ZhQwertyPack.buildKeyRects(
            pageId = KeyPageId.NUMBERS,
            context = HostPageBuildContext(standardEnv, standardMetrics, composing = false, chineseInputAllowed = true, suggestionBarVisible = true),
            extension = null,
        )
        assertTrue(standardNumbers.any { it.key.type == KeyType.LANGUAGE })
        assertFalse(standardNumbers.any { it.key.type == KeyType.EMOJI })
    }
}
