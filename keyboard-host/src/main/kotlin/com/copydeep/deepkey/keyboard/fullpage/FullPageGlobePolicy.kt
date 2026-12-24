package com.copydeep.deepkey.keyboard.fullpage

/**
 * Globe behaviour while a full page (Emoji / Clipboard) covers the keyboard.
 *
 * A full page is a picker layered over the active language keyboard, not a
 * language keyboard of its own. The fullscreen26-key layout draws its own bare
 * globe in the bottom strip, and that globe returns to the language keyboard
 * that was in use instead of cycling to the next enabled pack. Every other
 * layout keeps the globe key's pack-cycling behaviour, so this only applies to
 * the fullscreen26-key layout.
 */
object FullPageGlobePolicy {
    enum class Action {
        /** Close the full page and show the active language keyboard again. */
        RETURN_TO_LANGUAGE_KEYBOARD,

        /** Cycle to the next enabled keyboard pack. */
        SWITCH_NEXT_PACK,
    }

    fun action(fullscreen26Strip: Boolean): Action =
        if (fullscreen26Strip) {
            Action.RETURN_TO_LANGUAGE_KEYBOARD
        } else {
            Action.SWITCH_NEXT_PACK
        }
}
