package com.copydeep.deepkey.keyboard.core

import com.copydeep.deepkey.core.model.KeySpec
import com.copydeep.deepkey.core.model.KeyType
import com.copydeep.deepkey.keyboard.style.FeedbackSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FeedbackPolicyTest {

    private class RecordingSoundPlayer : KeySoundPlayer {
        var prepareCount = 0
        var releaseCount = 0
        val played = mutableListOf<KeySound>()

        override fun prepare() {
            prepareCount++
        }

        override fun play(sound: KeySound) {
            played += sound
        }

        override fun release() {
            releaseCount++
        }
    }

    @Test
    fun eventForKeyMatchesIos18ThreeVoicePalette() {
        for (type in KeyType.entries) {
            val event = FeedbackPolicy.eventForKey(type)
            when (type) {
                KeyType.CHAR,
                KeyType.KAOMOJI,
                KeyType.T9_LETTER,
                KeyType.T9_PUNCT_CYCLE,
                -> {
                    assertEquals(FeedbackEvent.KEY_STANDARD, event)
                    assertEquals(KeySound.STANDARD, event.sound)
                    assertEquals(HapticStyle.KEY_TAP, event.haptic)
                }

                KeyType.DELETE -> {
                    assertEquals(FeedbackEvent.KEY_DELETE, event)
                    assertEquals(KeySound.DELETE, event.sound)
                    assertEquals(HapticStyle.KEY_TAP, event.haptic)
                }

                KeyType.SHIFT,
                KeyType.SPACE,
                KeyType.RETURN,
                KeyType.SWITCH_NUMBERS,
                KeyType.SWITCH_SYMBOLS,
                KeyType.SWITCH_ALPHA,
                KeyType.LANGUAGE,
                KeyType.EMOJI,
                KeyType.HIDE_KEYBOARD,
                KeyType.T9_PINYIN_SELECT,
                KeyType.T9_DELIMITER,
                KeyType.T9_MORE,
                -> {
                    assertEquals(FeedbackEvent.KEY_MODIFIER, event)
                    assertEquals(KeySound.MODIFIER, event.sound)
                    assertEquals(HapticStyle.KEY_TAP, event.haptic)
                }
            }
        }
    }

    @Test
    fun silentEventsNeverCarrySound() {
        assertNull(FeedbackEvent.HAPTIC_TAP.sound)
        assertEquals(HapticStyle.KEY_TAP, FeedbackEvent.HAPTIC_TAP.haptic)

        assertNull(FeedbackEvent.SELECTION_TICK.sound)
        assertEquals(HapticStyle.SELECTION_TICK, FeedbackEvent.SELECTION_TICK.haptic)

        assertNull(FeedbackEvent.LONG_PRESS_OPEN.sound)
        assertEquals(HapticStyle.KEY_TAP, FeedbackEvent.LONG_PRESS_OPEN.haptic)
    }

    @Test
    fun defaultSettingsVibrateWithoutPreparingOrPlayingSound() {
        val haptics = mutableListOf<HapticStyle>()
        val player = RecordingSoundPlayer()
        val dispatcher = FeedbackDispatcher(
            performHaptic = { haptics += it },
            soundPlayer = player,
        )

        assertFalse(dispatcher.settings.keySoundEnabled)
        assertTrue(dispatcher.settings.hapticFeedbackEnabled)

        dispatcher.attach(ringerAllowsSound = true)
        assertEquals(0, player.prepareCount)

        dispatcher.trigger(FeedbackEvent.KEY_STANDARD)
        dispatcher.trigger(FeedbackEvent.KEY_MODIFIER)
        dispatcher.trigger(FeedbackEvent.KEY_DELETE)
        dispatcher.trigger(FeedbackEvent.HAPTIC_TAP)
        dispatcher.trigger(FeedbackEvent.SELECTION_TICK)
        dispatcher.trigger(FeedbackEvent.LONG_PRESS_OPEN)

        assertEquals(
            listOf(
                HapticStyle.KEY_TAP,
                HapticStyle.KEY_TAP,
                HapticStyle.KEY_TAP,
                HapticStyle.KEY_TAP,
                HapticStyle.SELECTION_TICK,
                HapticStyle.KEY_TAP,
            ),
            haptics,
        )
        assertEquals(emptyList<KeySound>(), player.played)
        assertEquals(0, player.prepareCount)
    }

    @Test
    fun enablingSoundPreparesAndPlaysOnlySoundedKeyEvents() {
        val haptics = mutableListOf<HapticStyle>()
        val player = RecordingSoundPlayer()
        val dispatcher = FeedbackDispatcher(
            performHaptic = { haptics += it },
            soundPlayer = player,
        )

        dispatcher.attach(ringerAllowsSound = true)
        dispatcher.updateSettings(
            FeedbackSettings(keySoundEnabled = true, hapticFeedbackEnabled = true),
        )
        assertEquals(1, player.prepareCount)
        assertEquals(0, player.releaseCount)

        dispatcher.trigger(FeedbackEvent.KEY_STANDARD)
        dispatcher.trigger(FeedbackEvent.KEY_MODIFIER)
        dispatcher.trigger(FeedbackEvent.KEY_DELETE)
        // Silent events (emoji/clipboard pages, drag ticks, long-press open) never play sound.
        dispatcher.trigger(FeedbackEvent.HAPTIC_TAP)
        dispatcher.trigger(FeedbackEvent.SELECTION_TICK)
        dispatcher.trigger(FeedbackEvent.LONG_PRESS_OPEN)

        assertEquals(
            listOf(KeySound.STANDARD, KeySound.MODIFIER, KeySound.DELETE),
            player.played,
        )
        assertEquals(6, haptics.size)

        // Turning sound back off releases the player immediately.
        dispatcher.updateSettings(
            FeedbackSettings(keySoundEnabled = false, hapticFeedbackEnabled = true),
        )
        assertEquals(1, player.releaseCount)
        dispatcher.trigger(FeedbackEvent.KEY_STANDARD)
        assertEquals(3, player.played.size)
    }

    @Test
    fun disablingHapticsSilencesAllVibrationWhilePreservingSound() {
        val haptics = mutableListOf<HapticStyle>()
        val player = RecordingSoundPlayer()
        val dispatcher = FeedbackDispatcher(
            performHaptic = { haptics += it },
            soundPlayer = player,
            initialSettings = FeedbackSettings(
                keySoundEnabled = true,
                hapticFeedbackEnabled = false,
            ),
        )
        dispatcher.attach(ringerAllowsSound = true)

        for (event in FeedbackEvent.entries) {
            dispatcher.trigger(event)
        }

        assertEquals(emptyList<HapticStyle>(), haptics)
        assertEquals(
            listOf(
                KeySound.STANDARD,
                KeySound.MODIFIER,
                KeySound.DELETE,
                KeySound.STANDARD,
            ),
            player.played,
        )
    }

    @Test
    fun ringerSilentSuppressesSoundWithoutAffectingHaptics() {
        val haptics = mutableListOf<HapticStyle>()
        val player = RecordingSoundPlayer()
        val dispatcher = FeedbackDispatcher(
            performHaptic = { haptics += it },
            soundPlayer = player,
            initialSettings = FeedbackSettings(
                keySoundEnabled = true,
                hapticFeedbackEnabled = true,
            ),
        )

        dispatcher.attach(ringerAllowsSound = false)
        dispatcher.trigger(FeedbackEvent.KEY_STANDARD)
        assertEquals(listOf(HapticStyle.KEY_TAP), haptics)
        assertEquals(emptyList<KeySound>(), player.played)

        dispatcher.setRingerAllowsSound(true)
        dispatcher.trigger(FeedbackEvent.KEY_DELETE)
        assertEquals(listOf(HapticStyle.KEY_TAP, HapticStyle.KEY_TAP), haptics)
        assertEquals(listOf(KeySound.DELETE), player.played)
    }

    @Test
    fun detachReleasesSoundAndAttachOnlyPreparesWhenEnabled() {
        val player = RecordingSoundPlayer()
        val dispatcher = FeedbackDispatcher(
            performHaptic = {},
            soundPlayer = player,
            initialSettings = FeedbackSettings(
                keySoundEnabled = true,
                hapticFeedbackEnabled = true,
            ),
        )

        // Updating settings before attach does not eagerly allocate audio resources.
        assertEquals(0, player.prepareCount)

        dispatcher.attach(ringerAllowsSound = true)
        assertEquals(1, player.prepareCount)

        dispatcher.detach()
        assertEquals(1, player.releaseCount)

        // Detaching a second time is a safe no-op.
        dispatcher.detach()
        assertEquals(1, player.releaseCount)

        // Re-attaching with sound disabled does not prepare.
        dispatcher.updateSettings(FeedbackSettings(keySoundEnabled = false, hapticFeedbackEnabled = true))
        dispatcher.attach(ringerAllowsSound = true)
        assertEquals(1, player.prepareCount)
    }
    @Test
    fun fullscreenBareIconKeysStayHapticOnly() {
        val globe = KeySpec(
            id = "fullscreen:language",
            type = KeyType.LANGUAGE,
            xRef = 0f,
            widthRef = 0f,
            row = 4,
            bareIcon = true,
        )
        val dismiss = globe.copy(id = "fullscreen:hide_keyboard", type = KeyType.HIDE_KEYBOARD)
        for (key in listOf(globe, dismiss)) {
            val event = FeedbackPolicy.eventForKey(key)
            assertEquals(FeedbackEvent.HAPTIC_TAP, event)
            assertNull(event.sound)
        }
        assertEquals(FeedbackEvent.KEY_MODIFIER, FeedbackPolicy.eventForKey(globe.copy(bareIcon = false)))
    }
}
