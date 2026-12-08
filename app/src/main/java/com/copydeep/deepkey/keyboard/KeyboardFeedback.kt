package com.copydeep.deepkey.keyboard

import android.database.ContentObserver
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.View

/**
 * Key-press feedback. The system sound toggle is cached and refreshed by a
 * ContentObserver instead of being queried for every key press.
 */
class KeyboardFeedback(
    private val view: View,
    private val audioManager: AudioManager?,
) {

    private val resolver = view.context.contentResolver
    private var soundEnabled = readSoundEnabled()
    private var observing = false

    private val soundObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            soundEnabled = readSoundEnabled()
        }
    }

    /** Registers the setting observer; safe to call on every window attach. */
    fun attach() {
        if (observing) return
        soundEnabled = readSoundEnabled()
        observing = runCatching {
            resolver.registerContentObserver(
                Settings.System.getUriFor(Settings.System.SOUND_EFFECTS_ENABLED),
                false,
                soundObserver,
            )
            true
        }.getOrDefault(false)
    }

    /** Unregisters the setting observer when the keyboard view leaves its window. */
    fun detach() {
        if (!observing) return
        observing = false
        runCatching { resolver.unregisterContentObserver(soundObserver) }
    }

    fun vibrate() {
        view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
    }

    fun tap() {
        vibrate()
        if (soundEnabled) {
            audioManager?.playSoundEffect(AudioManager.FX_KEYPRESS_STANDARD)
        }
    }

    private fun readSoundEnabled(): Boolean = runCatching {
        Settings.System.getInt(
            resolver,
            Settings.System.SOUND_EFFECTS_ENABLED,
            1,
        ) == 1
    }.getOrDefault(true)
}
