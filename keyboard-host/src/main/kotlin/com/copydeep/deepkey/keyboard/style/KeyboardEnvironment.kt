package com.copydeep.deepkey.keyboard.style

import android.annotation.SuppressLint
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
     * where the keyboard keeps a compact net gap above the bar and appends a
     * background-only strip behind it ([navigationBarBottomInsetPx]).
     */
    val isButtonNavigation: Boolean = false,
    /**
     * Height of the system navigation bar / gesture strip along the bottom
     * edge, in pixels, when the IME window draws edge-to-edge behind it.
     * Zero when the window still ends above the system bar.
     *
     * Consumed via [AdaptivePolicy.navigationBarExtensionPx] and
     * [AdaptivePolicy.resolvedBottomAreaHeightPx]:
     * - 3-button / 2-button navigation appends it as a background-only strip
     *   below the regular keyboard.
     * - Gesture navigation absorbs it into the regular bottom blank area
     *   (`max(bottom, inset)`), avoiding double-counting.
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
            isButtonNavigation: Boolean = isButtonNavigation(context),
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
                isButtonNavigation = isButtonNavigation,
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

        private const val RES_ID_UNINITIALIZED = -1

        @Volatile
        private var cachedNavBarInteractionModeResId: Int = RES_ID_UNINITIALIZED

        /**
         * Android 10+ exposes navigation mode via `Settings.Secure.navigation_mode`
         * (0 = 3-button, 1 = 2-button, 2 = gesture). Short-circuits immediately
         * when standard values are present so hot paths avoid extra IPCs and
         * framework resource lookups. When an OEM omits or uses proprietary
         * values (e.g. Huawei/Honor 101/105), falls back to known OEM gesture
         * settings before `config_navBarInteractionMode`. Android 9 (API 28)
         * predates edge-to-edge gesture navigation and defaults to button nav.
         */
        fun isButtonNavigation(context: Context): Boolean {
            val secureMode = readSecureInt(context, "navigation_mode")
            if (secureMode in 0..2) {
                return resolveButtonNavigation(
                    sdkInt = Build.VERSION.SDK_INT,
                    secureMode = secureMode,
                    resourceMode = -1,
                )
            }
            val oemGesture = isOemGestureNavigationEnabled(context)
            val resourceMode = if (oemGesture) -1 else readNavBarInteractionModeResource(context)
            return resolveButtonNavigation(
                sdkInt = Build.VERSION.SDK_INT,
                secureMode = secureMode,
                resourceMode = resourceMode,
                oemGestureEnabled = oemGesture,
            )
        }

        internal fun resolveButtonNavigation(
            sdkInt: Int,
            secureMode: Int,
            resourceMode: Int,
            oemGestureEnabled: Boolean = false,
        ): Boolean {
            if (secureMode == 0 || secureMode == 1) return true
            if (secureMode == 2) return false
            if (oemGestureEnabled) return false
            if (resourceMode == 0 || resourceMode == 1) return true
            if (resourceMode == 2) return false
            return sdkInt < Build.VERSION_CODES.Q
        }

        private fun readSecureInt(context: Context, key: String): Int =
            runCatching { Settings.Secure.getInt(context.contentResolver, key, -1) }
                .getOrDefault(-1)

        private fun readGlobalInt(context: Context, key: String): Int =
            runCatching { Settings.Global.getInt(context.contentResolver, key, -1) }
                .getOrDefault(-1)

        /**
         * Fallback for OEM ROMs whose `navigation_mode` is absent or proprietary
         * while `config_navBarInteractionMode` stays statically at 0:
         * - Huawei / Honor (EMUI / MagicOS): `secure_gesture_navigation == 1` or `navigationbar_is_min == 1`
         * - Xiaomi (MIUI / HyperOS): `force_fsg_nav_bar == 1`
         * - Vivo / Samsung: `navigation_gesture_on > 0`
         */
        private fun isOemGestureNavigationEnabled(context: Context): Boolean =
            readSecureInt(context, "secure_gesture_navigation") == 1 ||
                readGlobalInt(context, "navigationbar_is_min") == 1 ||
                readGlobalInt(context, "force_fsg_nav_bar") == 1 ||
                readSecureInt(context, "navigation_gesture_on") > 0

        @SuppressLint("DiscouragedApi")
        private fun readNavBarInteractionModeResource(context: Context): Int = runCatching {
            var resId = cachedNavBarInteractionModeResId
            if (resId == RES_ID_UNINITIALIZED) {
                resId = context.resources.getIdentifier(
                    "config_navBarInteractionMode",
                    "integer",
                    "android",
                )
                cachedNavBarInteractionModeResId = resId
            }
            if (resId != 0) context.resources.getInteger(resId) else -1
        }.getOrDefault(-1)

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
