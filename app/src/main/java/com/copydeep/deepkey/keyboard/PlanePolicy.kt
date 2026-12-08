package com.copydeep.deepkey.keyboard

import android.text.InputType

/**
 * Picks the plane the keyboard opens on for a field.
 *
 * Numeric, phone and date/time fields start on the numbers page; every other
 * field starts on the letters page. This is only the initial plane: the user
 * can still switch to letters or symbols manually.
 */
object PlanePolicy {

    fun initialPlane(inputType: Int): Plane = when (inputType and InputType.TYPE_MASK_CLASS) {
        InputType.TYPE_CLASS_NUMBER,
        InputType.TYPE_CLASS_PHONE,
        InputType.TYPE_CLASS_DATETIME,
        -> Plane.NUMBERS
        else -> Plane.LETTERS
    }
}
