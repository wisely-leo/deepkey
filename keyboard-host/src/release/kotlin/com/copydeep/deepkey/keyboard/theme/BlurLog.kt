package com.copydeep.deepkey.keyboard.theme

/**
 * Release stub of the fork's blur diagnostics: every call inlines to nothing,
 * so release builds ship no blur logging code.
 */
internal object BlurLog {
    @Suppress("NOTHING_TO_INLINE", "UNUSED_PARAMETER")
    inline fun i(tag: String, message: () -> String) = Unit

    @Suppress("NOTHING_TO_INLINE", "UNUSED_PARAMETER")
    inline fun w(tag: String, message: String, error: Throwable? = null) = Unit
}
