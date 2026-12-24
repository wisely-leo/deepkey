package com.copydeep.deepkey.keyboard.fullpage

import org.junit.Assert.assertEquals
import org.junit.Test

class FullPageGlobePolicyTest {
    @Test
    fun fullscreen26GlobeReturnsToTheLanguageKeyboard() {
        assertEquals(
            FullPageGlobePolicy.Action.RETURN_TO_LANGUAGE_KEYBOARD,
            FullPageGlobePolicy.action(fullscreen26Strip = true),
        )
    }

    @Test
    fun otherLayoutsKeepCyclingPacks() {
        assertEquals(
            FullPageGlobePolicy.Action.SWITCH_NEXT_PACK,
            FullPageGlobePolicy.action(fullscreen26Strip = false),
        )
    }
}