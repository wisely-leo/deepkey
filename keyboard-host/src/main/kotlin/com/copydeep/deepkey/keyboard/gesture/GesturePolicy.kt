package com.copydeep.deepkey.keyboard.gesture

import com.copydeep.deepkey.core.model.KeyType

/**
 * Pure gesture policy: key-type roles, slide targets and blacklists.
 *
 * Timings, slop distances and trackpad steps live in
 * [com.copydeep.deepkey.keyboard.tuning.GestureTuning] so they can be
 * overridden in one place; this object only answers which keys participate.
 *
 * Keep this file free of Android classes so the rules can be unit-tested on the
 * JVM. Across all slide gestures, modifier and action keys (Shift, Delete,
 * Return, Globe, 123/#+=/ABC) can only be activated by pressing them directly,
 * never by sliding in from another key:
 *
 *  - A plain slide (originating on a character, kaomoji, or Space key) may only
 *    land on characters, kaomoji, or Space (and sliding onto Space never starts
 *    the trackpad).
 *  - Isolated action keys (Delete, Return, Globe) cancel their press as soon as
 *    the finger leaves the key, without spilling into neighbouring keys.
 *  - A temporary plane switch (`123`/`#+=`/`ABC`) may land on characters,
 *    kaomoji, space, or the target plane's return switch key, while excluding
 *    Delete, Return, Globe, and `#+=`.
 *  - A temporary Shift slide only produces characters and Space.
 */
object GesturePolicy {

    /**
     * Maximum number of simultaneously tracked touch pointers on the main
     * keyboard. Regular bar phones only need up to two concurrent fingers
     * (two-thumb rollover or modifier/plane-switch chord); ignoring a 3rd+
     * incoming pointer prevents palm/edge mis-touches and 3-way state races.
     */
    const val MAX_ACTIVE_POINTERS = 2

    fun isPlainSlideTarget(type: KeyType): Boolean = type.isPlainSlideTarget

    fun isIsolatedActionKey(type: KeyType): Boolean = type.isIsolatedAction

    fun isPlaneSwitchSlideExcluded(type: KeyType): Boolean = type.isPlaneSwitchSlideExcluded

    fun isPlaneSwitchChordBlocked(type: KeyType): Boolean = type.isPlaneSwitchChordBlocked

    /** Candidate strip taps/scrolls are allowed normally and during chord hold, never during slide. */
    fun allowsCandidateStrip(planeSwitchMode: PlaneSwitchController.Mode?): Boolean =
        planeSwitchMode != PlaneSwitchController.Mode.SLIDE

    /** Expanding the candidate panel over the key area is disabled while any temporary page switch is active. */
    fun allowsCandidatePanelExpand(planeSwitchMode: PlaneSwitchController.Mode?): Boolean =
        planeSwitchMode == null

    /** Pack-owned auxiliary bars (e.g. T9 pinyin bar) allow taps/scrolls normally and during chord hold, never during slide. */
    fun allowsAuxiliaryBar(planeSwitchMode: PlaneSwitchController.Mode?): Boolean =
        planeSwitchMode != PlaneSwitchController.Mode.SLIDE

    @Deprecated("Use allowsAuxiliaryBar.", ReplaceWith("allowsAuxiliaryBar(planeSwitchMode)"))
    fun allowsPinyinBar(planeSwitchMode: PlaneSwitchController.Mode?): Boolean =
        allowsAuxiliaryBar(planeSwitchMode)

    fun isShiftSlideTarget(type: KeyType): Boolean = type.isShiftSlideTarget
}
