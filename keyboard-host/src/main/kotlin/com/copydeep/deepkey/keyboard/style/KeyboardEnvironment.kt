package com.copydeep.deepkey.keyboard.style

import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.provider.Settings
import android.view.WindowManager
import kotlin.math.max

/**
 * Immutable snapshot of the device and window facts that keyboard geometry
 * needs. One instance is created per measure/size/configuration change and is
 * the only source of display size, density, orientation and window position
 * for the keyboard; widgets and styles must not read DisplayMetrics directly.
 *
 * [windowWidthPx] is the measured IME view width. [displayWidthPx] and
 * [displayHeightPx] describe the physical display the window lives on (via
 * WindowMetrics on API 30+ so system bars and cutouts do not skew centering or
 * height caps).
 */
data class KeyboardEnvironment(
    val windowWidthPx: Int,
    val displayWidthPx: Int,
    val displayHeightPx: Int,
    val density: Float,
    val windowLeftPx: Float,
    val orientation: KeyboardOrientation,
    /**
     * True when the system uses traditional 3-button or 2-button navigation,
     * where Android already places the IME above the ~48dp navigation bar.
     */
    val isButtonNavigation: Boolean = false,
    /**
     * Height of the system navigation bar / gesture area along the bottom
     * edge, in pixels, when the keyboard window draws edge-to-edge behind it.
     * Zero when the window still ends above the system bar.
     *
     * How styles consume it depends on [isButtonNavigation]:
     * - 3-button / 2-button navigation appends it as a background-only strip
     *   below the regular keyboard (the compact bottom blank area stays the
     *   net gap above the bar).
     * - Gesture navigation absorbs it into its regular bottom blank area
     *   (`max(bottom, inset)`), so the gesture strip is not counted twice.
     *
     * See `AdaptivePolicy.navigationBarExtensionPx` and
     * `AdaptivePolicy.resolvedBottomAreaHeightPx`.
     */
    val navigationBarBottomInsetPx: Int = 0,
    /** User-adjustable language, bottom-spacing, and typography preferences. */
    val settings: KeyboardSettings = KeyboardSettings.Default,
) {
    val safeDensity: Float
        get() = sanitizeDensity(density)

    val isLandscape: Boolean
        get() = orientation == KeyboardOrientation.LANDSCAPE

    val portraitKeyHeightScale: Float?
        get() = settings.portraitKeyHeightScale

    val portraitBottomAreaPt: Float?
        get() = settings.portraitBottomAreaPt

    val landscapeBottomAreaPt: Float?
        get() = settings.landscapeBottomAreaPt

    companion object {

        /**
         * Reads the current configuration. [windowWidthPx] should be the
         * measured view width when available; otherwise the display width is
         * used as a safe initial value.
         */
        fun read(
            context: Context,
            windowWidthPx: Int = 0,
            windowLeftPx: Float = 0f,
            settings: KeyboardSettings = KeyboardSettings.Default,
            navigationBarBottomInsetPx: Int = 0,
        ): KeyboardEnvironment {
            val resources = context.resources
            val metrics = resources.displayMetrics
            val configuration = resources.configuration
            val (displayWidth, displayHeight) = readDisplaySize(context, metrics)
            val windowWidth = if (windowWidthPx > 0) windowWidthPx else displayWidth
            return KeyboardEnvironment(
                windowWidthPx = windowWidth,
                displayWidthPx = displayWidth,
                displayHeightPx = displayHeight,
                density = sanitizeDensity(metrics.density),
                windowLeftPx = windowLeftPx,
                orientation = orientationOf(configuration, displayWidth, displayHeight),
                isButtonNavigation = isButtonNavigation(context),
                navigationBarBottomInsetPx = navigationBarBottomInsetPx.coerceAtLeast(0),
                settings = settings,
            )
        }

        /**
         * Synthetic environment for unit tests and the legacy
         * [KeyboardMetrics.compute] overload.
         */
        fun synthetic(
            windowWidthPx: Int,
            density: Float,
            displayWidthPx: Int = windowWidthPx,
            displayHeightPx: Int = 0,
            windowLeftPx: Float = 0f,
            landscape: Boolean = false,
            isButtonNavigation: Boolean = false,
            settings: KeyboardSettings = KeyboardSettings.Default,
            navigationBarBottomInsetPx: Int = 0,
        ): KeyboardEnvironment {
            val width = max(windowWidthPx, 1)
            val displayWidth = max(displayWidthPx, width)
            val displayHeight = if (displayHeightPx > 0) {
                max(displayHeightPx, 1)
            } else if (landscape) {
                max(1, (displayWidth * 440f / 956f).toInt())
            } else {
                // Phone-shaped default so the portrait height cap behaves like
                // a real display in legacy unit tests.
                max(displayWidth + 1, (displayWidth * 19.5f / 9f).toInt())
            }
            return KeyboardEnvironment(
                windowWidthPx = width,
                displayWidthPx = displayWidth,
                displayHeightPx = displayHeight,
                density = sanitizeDensity(density),
                windowLeftPx = windowLeftPx,
                orientation = if (landscape) {
                    KeyboardOrientation.LANDSCAPE
                } else {
                    KeyboardOrientation.PORTRAIT
                },
                isButtonNavigation = isButtonNavigation,
                navigationBarBottomInsetPx = navigationBarBottomInsetPx.coerceAtLeast(0),
                settings = settings,
            )
        }

        internal fun readDisplaySize(
            context: Context,
            fallback: android.util.DisplayMetrics,
        ): Pair<Int, Int> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val bounds = runCatching {
                    context.getSystemService(WindowManager::class.java)
                        ?.maximumWindowMetrics
                        ?.bounds
                }.getOrNull()
                if (bounds != null && bounds.width() > 0 && bounds.height() > 0) {
                    return bounds.width() to bounds.height()
                }
            } else {
                // On API 28–29, DisplayMetrics excludes navigation bars and
                // cutouts while getLocationOnScreen() reports physical screen
                // coordinates; query real metrics so landscape centering matches.
                @Suppress("DEPRECATION")
                val real = runCatching {
                    android.util.DisplayMetrics().also { dm ->
                        context.getSystemService(WindowManager::class.java)
                            ?.defaultDisplay
                            ?.getRealMetrics(dm)
                    }
                }.getOrNull()
                if (real != null && real.widthPixels > 0 && real.heightPixels > 0) {
                    return real.widthPixels to real.heightPixels
                }
            }
            return max(fallback.widthPixels, 1) to max(fallback.heightPixels, 1)
        }

        /**
         * Android 10+ exposes navigation mode via Secure.navigation_mode
         * (0 = 3-button, 1 = 2-button, 2 = gesture) and the framework integer
         * resource `config_navBarInteractionMode`. Reading either works inside
         * an IME window even when the OEM places the IME above the nav bar.
         * Android 9 (API 28) predates edge-to-edge gesture navigation and
         * always uses a button/pill navigation bar beneath the IME.
         */
        fun isButtonNavigation(context: Context): Boolean =
            resolveButtonNavigation(
                sdkInt = Build.VERSION.SDK_INT,
                secureMode = runCatching {
                    Settings.Secure.getInt(context.contentResolver, "navigation_mode", -1)
                }.getOrDefault(-1),
                resourceMode = runCatching {
                    val resId = context.resources.getIdentifier(
                        "config_navBarInteractionMode",
                        "integer",
                        "android",
                    )
                    if (resId != 0) context.resources.getInteger(resId) else -1
                }.getOrDefault(-1),
            )

        internal fun resolveButtonNavigation(
            sdkInt: Int,
            secureMode: Int,
            resourceMode: Int,
        ): Boolean {
            if (secureMode == 0 || secureMode == 1) return true
            if (secureMode == 2) return false
            if (resourceMode == 0 || resourceMode == 1) return true
            if (resourceMode == 2) return false
            return sdkInt < Build.VERSION_CODES.Q
        }

        private fun sanitizeDensity(density: Float): Float =
            if (density.isFinite() && density > 0f) density else 1f

        private fun orientationOf(
            configuration: Configuration,
            displayWidthPx: Int,
            displayHeightPx: Int,
        ): KeyboardOrientation = when (configuration.orientation) {
            Configuration.ORIENTATION_LANDSCAPE -> KeyboardOrientation.LANDSCAPE
            Configuration.ORIENTATION_PORTRAIT -> KeyboardOrientation.PORTRAIT
            else -> if (displayWidthPx >= displayHeightPx) {
                KeyboardOrientation.LANDSCAPE
            } else {
                KeyboardOrientation.PORTRAIT
            }
        }
    }
}
