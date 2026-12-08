package com.copydeep.deepkey.keyboard.gesture

import com.copydeep.deepkey.keyboard.KeyType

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
 *  - A temporary plane switch may land on any key except modifiers, Return, the
 *    globe and the other symbol-page key.
 *  - A temporary Shift slide only produces characters and Space.
 */
object GesturePolicy {

    /**
     * Keys a plain slide (started on CHAR, KAOMOJI, or SPACE) may enter and
     * commit on release. Sliding onto SPACE commits a normal space without
     * activating the spacebar trackpad.
     */
    val plainSlideAllowed: Set<KeyType> = setOf(
        KeyType.CHAR,
        KeyType.KAOMOJI,
        KeyType.SPACE,
    )

    /**
     * Self-contained action keys whose press tracks only that key: sliding off
     * cancels the press permanently for that touch without spilling into
     * neighbouring keys, and sliding in from another key never activates them.
     */
    val isolatedActionKeys: Set<KeyType> = setOf(
        KeyType.DELETE,
        KeyType.RETURN,
        KeyType.LANGUAGE,
    )

    /** Keys that must not fire while sliding out of 123 / #+= / ABC. */
    val planeSwitchExcluded: Set<KeyType> = setOf(
        KeyType.DELETE,
        KeyType.RETURN,
        KeyType.LANGUAGE,
        // #+= belongs to the number page; holding 123 must not slide into it.
        KeyType.SWITCH_SYMBOLS,
    )

    /** Keys a temporary Shift slide may press while the finger moves. */
    val shiftSlideAllowed: Set<KeyType> = setOf(
        KeyType.CHAR,
        KeyType.SPACE,
    )

    fun isPlainSlideTarget(type: KeyType): Boolean = type in plainSlideAllowed

    fun isIsolatedActionKey(type: KeyType): Boolean = type in isolatedActionKeys

    fun isPlaneSwitchExcluded(type: KeyType): Boolean = type in planeSwitchExcluded

    fun isShiftSlideTarget(type: KeyType): Boolean = type in shiftSlideAllowed
}
