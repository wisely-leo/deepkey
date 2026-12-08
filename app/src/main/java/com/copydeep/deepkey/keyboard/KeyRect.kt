package com.copydeep.deepkey.keyboard

import android.graphics.RectF

/** A laid-out key: its data plus its pixel rectangle in the keyboard view. */
data class KeyRect(
    val key: KeySpec,
    val rect: RectF,
)
