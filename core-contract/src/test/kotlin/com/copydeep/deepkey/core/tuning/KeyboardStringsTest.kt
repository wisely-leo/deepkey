package com.copydeep.deepkey.core.tuning

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class KeyboardStringsTest {

    @Test
    fun resolvesBuiltInLocalesAndBcp47SubtagsWithEnglishFallback() {
        assertSame(KeyboardStrings.ENGLISH, KeyboardStrings.locale("en"))
        assertSame(KeyboardStrings.ENGLISH, KeyboardStrings.locale("en-US"))
        assertSame(KeyboardStrings.CHINESE, KeyboardStrings.locale("zh"))
        assertSame(KeyboardStrings.CHINESE, KeyboardStrings.locale("zh-CN"))
        assertSame(KeyboardStrings.CHINESE, KeyboardStrings.locale("ZH_Hans"))
        assertSame(KeyboardStrings.ENGLISH, KeyboardStrings.locale(""))
        assertSame(KeyboardStrings.ENGLISH, KeyboardStrings.locale("fr"))
    }

    @Test
    fun localeBundlesResolveSpaceReturnActionsAndTemplatesWithoutBranching() {
        assertEquals("space", KeyboardStrings.ENGLISH.spaceLabel(composing = false))
        assertEquals("空格", KeyboardStrings.CHINESE.spaceLabel(composing = false))
        assertEquals("选定", KeyboardStrings.CHINESE.spaceLabel(composing = true))
        assertEquals("确认", KeyboardStrings.CHINESE.composingConfirm)
        assertEquals("search", KeyboardStrings.ENGLISH.returnActionLabel(3))
        assertEquals("搜索", KeyboardStrings.CHINESE.returnActionLabel(3))
        assertNull(KeyboardStrings.ENGLISH.returnActionLabel(99))
        assertEquals(
            "Up to 6 items can be favorited",
            KeyboardStrings.ENGLISH.clipboardToastFavoritesFull(6),
        )
        assertEquals(
            "最多收藏 6 条",
            KeyboardStrings.CHINESE.clipboardToastFavoritesFull(6),
        )
    }

    @Test
    fun customPackCanRegisterAdditionalLanguageBundleAndSubtagVariant() {
        val german = KeyboardStrings.ENGLISH.copy(
            space = "Leerzeichen",
            returnDefault = "Eingabe",
            composingConfirm = "Bestätigen",
            returnActions = KeyboardStrings.ENGLISH.returnActions + (3 to "Suchen"),
            globeMenuClipboard = "Zwischenablage",
            globeMenuEmoji = "Emoji",
            globeMenuHide = "Ausblenden",
            clipboardToastFavoritesFullTemplate = "Maximal %d Favoriten",
        )
        try {
            KeyboardStrings.registerLocale("de", german)
            assertSame(german, KeyboardStrings.locale("de"))
            assertSame(german, KeyboardStrings.locale("de-DE"))
            assertEquals("Suchen", KeyboardStrings.locale("de-AT").returnActionLabel(3))
            assertEquals("Maximal 6 Favoriten", KeyboardStrings.locale("de").clipboardToastFavoritesFull(6))
            assertEquals(listOf("Zwischenablage", "Emoji", "Ausblenden"), german.globeMenu)
        } finally {
            KeyboardStrings.unregisterLocale("de")
        }
        assertSame(KeyboardStrings.ENGLISH, KeyboardStrings.locale("de"))
    }

    @Test
    fun normalizeTagUsesRootLocaleSoTurkishDefaultLocaleNeverBreaksLookup() {
        val original = java.util.Locale.getDefault()
        val italian = KeyboardStrings.ENGLISH.copy(space = "spazio")
        try {
            java.util.Locale.setDefault(java.util.Locale.forLanguageTag("tr-TR"))
            KeyboardStrings.registerLocale("IT", italian)
            assertSame(italian, KeyboardStrings.locale("it"))
            assertSame(italian, KeyboardStrings.locale("IT-IT"))
        } finally {
            KeyboardStrings.unregisterLocale("it")
            java.util.Locale.setDefault(original)
        }
    }
}
