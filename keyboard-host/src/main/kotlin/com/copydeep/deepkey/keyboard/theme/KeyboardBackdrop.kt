package com.copydeep.deepkey.keyboard.theme

import android.view.View
import com.copydeep.deepkey.keyboard.style.BlurBackend
import com.copydeep.deepkey.keyboard.style.KeyboardSettings
import com.copydeep.deepkey.keyboard.style.QuickPasteStyle

/**
 * Policy layer for the blur behind the keyboard canvas.
 *
 * Two system implementations can paint it:
 *
 *  - [ColorOSBlur]: the ColorOS private `ViewRootManager` drawable, scoped to
 *    the keyboard view itself (no header band involved);
 *  - [NativeWindowBlur]: AOSP `Window.setBackgroundBlurRadius`, which blurs
 *    the whole IME window. The floating capsule needs a transparent band
 *    above the keyboard, which this backend would paint over, so the capsule
 *    presentation is unavailable while it runs: [effectiveQuickPasteStyle]
 *    forces the candidate-strip chip and the container collapses the header
 *    band, leaving the window exactly the keyboard.
 *
 * Which one runs is the user's choice ([KeyboardSettings.blurBackend]); this
 * object only resolves it against what the device actually supports.
 *
 * [KeyboardView.onDraw] fills the whole view with an opaque `theme.background`,
 * which would cover the blur layer. Callers therefore paint [scrim] instead of
 * the raw theme color while a backdrop is active.
 */
object KeyboardBackdrop {

    /** 40dp; ~120px at 3x, in the same range ColorOS uses for its own IME surfaces. */
    private const val RADIUS_DP = 40f

    /** Scrim opacity over the blur, 0..255. Lower = more wallpaper shows through. */
    const val SCRIM_ALPHA = 0xB4

    private const val TINT_LIGHT = 0x33FFFFFF
    private const val TINT_DARK = 0x33000000

    /** Concrete blur implementation; [resolveBackend] never returns one that cannot run. */
    enum class Backend {
        COLOROS,
        NATIVE_WINDOW,
    }

    /** True when the ROM exposes the ColorOS private blur API. */
    fun isColorOSSupported(): Boolean = ColorOSBlur.isSupported()

    /** True when the AOSP cross-window blur API exists (Android 12+). */
    fun isNativeSupported(): Boolean = NativeWindowBlur.isSupported()

    /** True when at least one blur implementation is available on this device. */
    fun isSupported(): Boolean = isColorOSSupported() || isNativeSupported()

    /**
     * Resolves the implementation that will actually paint the blur for
     * [settings], or null when blur is off or the request cannot be honoured.
     *
     * [BlurBackend.AUTO] keeps ColorOS devices on their private API (the
     * historical behaviour) and falls back to the AOSP window blur elsewhere.
     */
    fun resolveBackend(settings: KeyboardSettings): Backend? = resolveBackend(
        settings = settings,
        colorOSSupported = isColorOSSupported(),
        nativeSupported = isNativeSupported(),
    )

    internal fun resolveBackend(
        settings: KeyboardSettings,
        colorOSSupported: Boolean,
        nativeSupported: Boolean,
    ): Backend? {
        if (!settings.backdropBlurEnabled) return null
        return when (settings.blurBackend) {
            BlurBackend.AUTO -> when {
                colorOSSupported -> Backend.COLOROS
                nativeSupported -> Backend.NATIVE_WINDOW
                else -> null
            }
            BlurBackend.COLOROS -> Backend.COLOROS.takeIf { colorOSSupported }
            BlurBackend.NATIVE_WINDOW -> Backend.NATIVE_WINDOW.takeIf { nativeSupported }
        }
    }

    /**
     * True when the resolved backend paints the whole IME window (AOSP window
     * blur). The floating quick-paste capsule needs a transparent header band
     * above the keyboard that such a blur would paint over, so the capsule
     * presentation is unavailable and [effectiveQuickPasteStyle] forces the
     * candidate-strip chip instead.
     */
    fun forcesCandidateStrip(settings: KeyboardSettings): Boolean =
        resolveBackend(settings) == Backend.NATIVE_WINDOW

    /**
     * Quick-paste presentation actually in force for [settings]: the candidate
     * strip whenever the native window blur runs, the user's choice otherwise.
     * The stored preference is never rewritten, so switching back to the
     * ColorOS blur restores a previously picked capsule.
     */
    fun effectiveQuickPasteStyle(settings: KeyboardSettings): QuickPasteStyle =
        effectiveQuickPasteStyle(
            settings = settings,
            colorOSSupported = isColorOSSupported(),
            nativeSupported = isNativeSupported(),
        )

    internal fun effectiveQuickPasteStyle(
        settings: KeyboardSettings,
        colorOSSupported: Boolean,
        nativeSupported: Boolean,
    ): QuickPasteStyle = if (
        resolveBackend(settings, colorOSSupported, nativeSupported) == Backend.NATIVE_WINDOW
    ) {
        QuickPasteStyle.CANDIDATE_STRIP
    } else {
        settings.quickPasteStyle
    }

    /**
     * Installs or refreshes the blur for [view]. Safe to call from
     * onAttachedToWindow, a theme change, a configuration change and window
     * visibility changes.
     *
     * @return true when a blur backdrop is active and [scrim] should be used.
     */
    fun sync(view: View, theme: KeyboardTheme, settings: KeyboardSettings): Boolean {
        val radiusPx = (RADIUS_DP * view.resources.displayMetrics.density)
            .toInt()
            .coerceAtLeast(1)
        return when (resolveBackend(settings)) {
            Backend.NATIVE_WINDOW -> {
                ColorOSBlur.detach(view)
                NativeWindowBlur.apply(view, radiusPx)
            }
            Backend.COLOROS -> {
                NativeWindowBlur.release(view)
                val tint = if (theme.isDark) TINT_DARK else TINT_LIGHT
                ColorOSBlur.attachOrUpdate(view, radiusPx, tint)
            }
            null -> {
                release(view)
                false
            }
        }
    }

    fun release(view: View) {
        ColorOSBlur.detach(view)
        NativeWindowBlur.release(view)
    }

    /** True while a blur backdrop (ColorOS or native) is installed; drives the scrim. */
    fun isActive(view: View): Boolean =
        ColorOSBlur.isActive(view) || NativeWindowBlur.isActive(view)

    /** Blends [color] down to [SCRIM_ALPHA] so the blur underneath stays visible. */
    fun scrim(color: Int): Int = withAlpha(color, SCRIM_ALPHA)

    /** Replaces the alpha channel of an opaque ARGB color; 255 keeps [color] as-is. */
    fun withAlpha(color: Int, alpha: Int): Int {
        val clamped = alpha.coerceIn(0, 255)
        if (clamped >= 255) return color
        return (color and 0x00FFFFFF) or (clamped shl 24)
    }
}