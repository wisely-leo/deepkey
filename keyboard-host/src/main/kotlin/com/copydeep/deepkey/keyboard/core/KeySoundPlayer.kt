package com.copydeep.deepkey.keyboard.core

import android.content.Context
import android.media.AudioManager

/**
 * System-backed [KeySoundPlayer] delegating to Android's built-in three-voice
 * [AudioManager] key-press effects so clicks match the host ROM with zero
 * bundled audio assets and zero audio focus disruption.
 */
class SystemKeySoundPlayer(
    private val audioManager: AudioManager?,
) : KeySoundPlayer {

    override fun play(sound: KeySound) {
        val effect = when (sound) {
            KeySound.STANDARD -> AudioManager.FX_KEYPRESS_STANDARD
            KeySound.MODIFIER -> AudioManager.FX_KEYPRESS_SPACEBAR
            KeySound.DELETE -> AudioManager.FX_KEYPRESS_DELETE
        }
        // The two-arg overload with -1f uses the system stream volume while
        // letting the IME's own sound toggle work even when global touch
        // sounds are turned off in Android settings.
        audioManager?.playSoundEffect(effect, DEFAULT_VOLUME)
    }

    private companion object {
        const val DEFAULT_VOLUME = -1.0f
    }
}

/** Factory creating the keyboard's active [KeySoundPlayer] backend. */
typealias KeySoundPlayerFactory = (context: Context, audioManager: AudioManager?) -> KeySoundPlayer

/**
 * Single factory point selecting the keyboard's active [KeySoundPlayer].
 * Accepts [Context] so custom asset-backed (e.g. SoundPool) implementations
 * can be swapped in without changing view/host wiring.
 */
object KeySoundPlayers {

    fun createDefault(context: Context, audioManager: AudioManager?): KeySoundPlayer =
        SynthKeySoundPlayer(context, SystemKeySoundPlayer(audioManager))
}
