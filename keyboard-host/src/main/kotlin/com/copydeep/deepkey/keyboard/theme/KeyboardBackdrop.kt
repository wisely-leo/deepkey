package com.copydeep.deepkey.keyboard.theme

import android.view.View

/**
 * Policy layer for the ColorOS backdrop blur behind the keyboard canvas.
 *
 * [KeyboardView.onDraw] fills the whole view with an opaque `theme.background`, which would
 * cover the blur drawable installed on the view background. Callers therefore paint
 * [scrim] instead of the raw theme color while a backdrop is active.
 */
object KeyboardBackdrop {

    /** 40dp; ~120px at 3x, in the same range ColorOS uses for its own IME surfaces. */
    private const val RADIUS_DP = 40f

    /** Scrim opacity over the blur, 0..255. Lower = more wallpaper shows through. */
    const val SCRIM_ALPHA = 0xB4

    private const val TINT_LIGHT = 0x33FFFFFF
    private const val TINT_DARK = 0x33000000

    /** True when the ROM exposes the ColorOS private blur API. */
    fun isSupported(): Boolean = ColorOSBlur.isSupported()

    /**
     * Installs or refreshes the blur for [view]. Safe to call from onAttachedToWindow, a
     * theme change, a configuration change and window visibility changes.
     *
     * @return true when the blur backdrop is active and [scrim] should be used.
     */
    fun sync(view: View, theme: KeyboardTheme): Boolean {
        if (!ColorOSBlur.isSupported()) return false
        val radiusPx = (RADIUS_DP * view.resources.displayMetrics.density)
            .toInt()
            .coerceAtLeast(1)
        val tint = if (theme.isDark) TINT_DARK else TINT_LIGHT
        return ColorOSBlur.attachOrUpdate(view, radiusPx, tint)
    }
    fun release(view: View) = ColorOSBlur.detach(view)

    /** True while the blur backdrop is installed; drives the scrim in the draw path. */
    fun isActive(view: View): Boolean = ColorOSBlur.isActive(view)


    /** Blends [color] down to [SCRIM_ALPHA] so the blur underneath stays visible. */
    fun scrim(color: Int): Int = withAlpha(color, SCRIM_ALPHA)

    /** Replaces the alpha channel of an opaque ARGB color; 255 keeps [color] as-is. */
    fun withAlpha(color: Int, alpha: Int): Int {
        val clamped = alpha.coerceIn(0, 255)
        if (clamped >= 255) return color
        return (color and 0x00FFFFFF) or (clamped shl 24)
    }
}
