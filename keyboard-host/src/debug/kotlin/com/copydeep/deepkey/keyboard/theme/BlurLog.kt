package com.copydeep.deepkey.keyboard.theme

import android.util.Log

/**
 * Fork-only diagnostics for the keyboard backdrop blur.
 *
 * The debug variant writes to logcat; the release variant swaps in an empty
 * implementation ([keyboard-host/src/release]) so a release APK contains no
 * blur logging code at all.
 */
internal object BlurLog {
    fun i(tag: String, message: () -> String) {
        Log.i(tag, message())
    }

    fun w(tag: String, message: String, error: Throwable? = null) {
        if (error != null) Log.w(tag, message, error) else Log.w(tag, message)
    }
}
