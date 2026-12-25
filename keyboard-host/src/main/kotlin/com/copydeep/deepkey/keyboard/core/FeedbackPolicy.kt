package com.copydeep.deepkey.keyboard.core

import com.copydeep.deepkey.core.model.KeyFeedbackRole
import com.copydeep.deepkey.core.model.KeySpec
import com.copydeep.deepkey.core.model.KeyType
import com.copydeep.deepkey.keyboard.style.FeedbackSettings

/**
 * Three-voice iOS 18 key-click sound palette:
 * - [STANDARD]: crisp click for regular characters and kaomoji.
 * - [MODIFIER]: deeper click for Shift, Return, Space, Globe, and plane switches.
 * - [DELETE]: distinct click reserved exclusively for the Delete key.
 */
enum class KeySound {
    STANDARD,
    MODIFIER,
    DELETE,
}

/** Tactile intensity for keyboard feedback events. */
enum class HapticStyle {
    /** Standard key tap confirmation. */
    KEY_TAP,
    /** Lighter tick for continuous drag/scrub selection changes. */
    SELECTION_TICK,
}

/**
 * Semantic keyboard feedback events decoupled from concrete haptic constants
 * and audio backends. Every event carries its haptic style and optional sound
 * voice (null = haptic-only, never plays a key click).
 */
enum class FeedbackEvent(
    val haptic: HapticStyle,
    val sound: KeySound?,
) {
    /** Regular character or kaomoji key press on the main keyboard. */
    KEY_STANDARD(HapticStyle.KEY_TAP, KeySound.STANDARD),
    /** Modifier / action key press (Shift, Space, Return, Globe, 123/#+=/ABC). */
    KEY_MODIFIER(HapticStyle.KEY_TAP, KeySound.MODIFIER),
    /** Delete key press or repeat tick on the main keyboard. */
    KEY_DELETE(HapticStyle.KEY_TAP, KeySound.DELETE),
    /** Candidate / prediction commit from the strip or expanded panel. */
    CANDIDATE_COMMIT(HapticStyle.KEY_TAP, KeySound.STANDARD),
    /** Silent tap haptic (e.g. Emoji and Clipboard full pages). */
    HAPTIC_TAP(HapticStyle.KEY_TAP, null),
    /** Lighter silent tick when sliding across accent/menu/category options. */
    SELECTION_TICK(HapticStyle.SELECTION_TICK, null),
    /** Silent confirmation when a long-press modal or trackpad activates. */
    LONG_PRESS_OPEN(HapticStyle.KEY_TAP, null),
    /** Silent confirmation when a long-press on Shift broke the pinyin. */
    SYLLABLE_BREAK(HapticStyle.KEY_TAP, null),
}

/**
 * Pluggable key-sound backend so the keyboard can switch seamlessly between
 * temporary system sound effects and custom recorded SoundPool assets without
 * touching any gesture or view controller.
 */
interface KeySoundPlayer {
    /** Lazily prepares/preloads audio resources while attached and sound is enabled. */
    fun prepare() {}

    /** Plays one non-blocking key-click voice without requesting audio focus. */
    fun play(sound: KeySound)

    /** Releases audio resources on detach or when key sound is turned off. */
    fun release() {}
}

/**
 * Pure feedback routing rules (JVM-testable, no Android imports).
 */
object FeedbackPolicy {

    /**
     * Maps a main-keyboard [KeyType] to its iOS 18 semantic feedback event.
     * Single-finger slides from Shift/123/#+=/ABC never reach key-down
     * feedback, whereas a second finger tapping a key in a chord does.
     */
    fun eventForKey(type: KeyType): FeedbackEvent = when (type.feedbackRole) {
        KeyFeedbackRole.STANDARD -> FeedbackEvent.KEY_STANDARD
        KeyFeedbackRole.MODIFIER -> FeedbackEvent.KEY_MODIFIER
        KeyFeedbackRole.DELETE -> FeedbackEvent.KEY_DELETE
    }

    /**
     * Concrete-key variant: bare icon keys (the fullscreen layout's bottom
     * globe / dismiss icons) keep their tap haptic but never play a key sound.
     */
    fun eventForKey(key: KeySpec): FeedbackEvent =
        if (key.bareIcon) FeedbackEvent.HAPTIC_TAP else eventForKey(key.type)

    fun shouldVibrate(settings: FeedbackSettings): Boolean =
        settings.hapticFeedbackEnabled

    fun shouldPlaySound(
        event: FeedbackEvent,
        settings: FeedbackSettings,
        ringerAllowsSound: Boolean,
    ): Boolean = settings.keySoundEnabled && ringerAllowsSound && event.sound != null
}

/**
 * Pure-Kotlin feedback state machine coordinating haptic dispatch, sound
 * backend lifecycle (lazy prepare on attach+enable, release on disable/detach),
 * and ringer-mode gating.
 */
internal class FeedbackDispatcher(
    private val performHaptic: (HapticStyle) -> Unit,
    private val soundPlayer: KeySoundPlayer,
    initialSettings: FeedbackSettings = FeedbackSettings.Default,
) {

    var settings: FeedbackSettings = initialSettings
        private set

    private var attached = false
    private var ringerAllowsSound = true
    private var soundPrepared = false

    fun attach(ringerAllowsSound: Boolean) {
        attached = true
        this.ringerAllowsSound = ringerAllowsSound
        syncSoundLifecycle()
    }

    fun detach() {
        attached = false
        releaseSoundIfPrepared()
    }

    fun updateSettings(newSettings: FeedbackSettings) {
        if (settings == newSettings) return
        settings = newSettings
        syncSoundLifecycle()
    }

    fun setRingerAllowsSound(allowed: Boolean) {
        ringerAllowsSound = allowed
    }

    fun trigger(event: FeedbackEvent) {
        if (FeedbackPolicy.shouldVibrate(settings)) {
            performHaptic(event.haptic)
        }
        val sound = event.sound ?: return
        if (FeedbackPolicy.shouldPlaySound(event, settings, ringerAllowsSound)) {
            if (!soundPrepared) {
                soundPlayer.prepare()
                soundPrepared = true
            }
            soundPlayer.play(sound)
        }
    }

    private fun syncSoundLifecycle() {
        if (attached && settings.keySoundEnabled) {
            if (!soundPrepared) {
                soundPlayer.prepare()
                soundPrepared = true
            }
        } else {
            releaseSoundIfPrepared()
        }
    }

    private fun releaseSoundIfPrepared() {
        if (!soundPrepared) return
        soundPrepared = false
        soundPlayer.release()
    }
}
