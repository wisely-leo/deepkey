package com.copydeep.deepkey.keyboard.style

/**
 * Device-dependent layout policy for conventional slab phones. Everything
 * here answers "how should the reference measurements adapt to this screen?";
 * the measurements themselves stay in [KeyboardReference].
 *
 * Keep this object free of Android classes so the rules can be unit tested.
 */
object AdaptivePolicy {

    /**
     * Compact portrait bottom margin (in reference pt) used automatically on
     * 3-button / 2-button navigation devices as the net gap above the system
     * navigation bar strip (~10dp on the reference phone).
     */
    const val BUTTON_NAV_PORTRAIT_BOTTOM_AREA_PT = 12f

    /** Upper bound of the user-adjustable portrait bottom blank area (in reference pt). */
    const val MAX_PORTRAIT_BOTTOM_AREA_PT = 96f

    /**
     * Automatic landscape bottom blank area in reference pt (14pt = 42px on the
     * reference phone, matching the 12 refDp baseline).
     */
    const val LANDSCAPE_AUTO_BOTTOM_AREA_PT = 14f

    /** Upper bound of the user-adjustable landscape bottom blank area (in reference pt). */
    const val MAX_LANDSCAPE_BOTTOM_AREA_PT = 44f

    /** Bounds of the user-adjustable portrait key height multiplier (90%..115%, default 100%). */
    const val MIN_PORTRAIT_KEY_HEIGHT_SCALE = 0.90f
    const val MAX_PORTRAIT_KEY_HEIGHT_SCALE = 1.15f
    const val DEFAULT_PORTRAIT_KEY_HEIGHT_SCALE = 1.00f

    /**
     * Resolves the user portrait key height multiplier, preserving exact `1.0f`
     * when [overrideScale] is null or non-finite and clamping to
     * `[MIN_PORTRAIT_KEY_HEIGHT_SCALE, MAX_PORTRAIT_KEY_HEIGHT_SCALE]`.
     */
    fun resolvePortraitKeyHeightScale(overrideScale: Float?): Float {
        val scale = overrideScale?.takeIf { it.isFinite() } ?: return DEFAULT_PORTRAIT_KEY_HEIGHT_SCALE
        return scale.coerceIn(MIN_PORTRAIT_KEY_HEIGHT_SCALE, MAX_PORTRAIT_KEY_HEIGHT_SCALE)
    }

    /**
     * Unified bottom-lift resolver shared by portrait and landscape.
     *
     * When [overridePt] is null, preserves [defaultBottomPx] verbatim so built-in
     * defaults stay pixel-exact; otherwise clamps [overridePt] to `[0, maxPt]`
     * and scales by [visualPtPx], keeping manual bottom spacing DPI-immune in
     * both orientations.
     */
    fun resolveBottomAreaPx(
        overridePt: Float?,
        defaultBottomPx: Float,
        visualPtPx: Float,
        maxPt: Float,
    ): Float {
        val pt = overridePt?.takeIf { it.isFinite() } ?: return defaultBottomPx
        val safePtPx = if (visualPtPx.isFinite() && visualPtPx > 0f) visualPtPx else 0f
        return pt.coerceIn(0f, maxPt) * safePtPx
    }

    /**
     * Background-only strip appended below the regular keyboard for the system
     * navigation bar when the IME window draws edge-to-edge.
     *
     * 3-button / 2-button navigation keeps its compact bottom blank area (12pt
     * portrait / 14pt landscape) as the net gap *above* the bar, so the bar
     * itself is added as a strip. Gesture navigation's bottom blank area was
     * measured on iOS including the home indicator, so it absorbs the inset
     * instead (see [resolvedBottomAreaHeightPx]).
     */
    fun navigationBarExtensionPx(insetPx: Int, isButtonNavigation: Boolean): Int =
        if (isButtonNavigation) insetPx.coerceAtLeast(0) else 0

    /**
     * Combines the resolved bottom blank area with the system navigation bar
     * inset reported by the edge-to-edge IME window.
     *
     * In 3-button / 2-button navigation the blank area is untouched and the
     * bar is added as [navigationBarExtensionPx]. In gesture navigation the
     * inset is absorbed into the blank area (`max(bottom, inset)`), backstopping
     * a user-shrunk blank area without stacking a second strip on top.
     */
    fun resolvedBottomAreaHeightPx(
        bottomAreaHeightPx: Float,
        insetPx: Int,
        isButtonNavigation: Boolean,
    ): Float {
        val bottom = if (bottomAreaHeightPx.isFinite()) {
            bottomAreaHeightPx.coerceAtLeast(0f)
        } else {
            0f
        }
        if (isButtonNavigation) return bottom
        return kotlin.math.max(bottom, insetPx.coerceAtLeast(0).toFloat())
    }

    /** Extra background above the first key row in landscape bar-off (iOS reference pt). */
    const val LANDSCAPE_TOP_ROW_GAP_PT = 2.33f

    /**
     * Landscape content width expressed as a multiple of the physical display
     * short edge (`displayHeightPx`), independent of system Display Size (DPI).
     *
     * At the reference landscape aspect (content 612.8 dp vs bar-on height
     * 180.6 dp, ratio 3.393), `1.686 * shortEdge` places total keyboard height
     * at 49.69% of display height (matching iOS 18's 49.77%) with zero aspect
     * distortion (`capFactor == 1.0`) across 18:9–21:9 phones and any DPI.
     * Short screens (e.g. 16:9) clamp width to [LANDSCAPE_MAX_CONTENT_WIDTH_RATIO].
     */
    const val LANDSCAPE_CONTENT_HEIGHT_RATIO = 1.686f
    const val LANDSCAPE_MAX_CONTENT_WIDTH_RATIO = 0.88f

    /** Target unclipped landscape content width for a display of [displayWidthPx] x [displayHeightPx]. */
    fun landscapeTargetContentWidthPx(displayWidthPx: Float, displayHeightPx: Float): Float {
        val idealWidth = displayHeightPx * LANDSCAPE_CONTENT_HEIGHT_RATIO
        val maxWidth = displayWidthPx * LANDSCAPE_MAX_CONTENT_WIDTH_RATIO
        return kotlin.math.min(idealWidth, maxWidth)
    }

    /**
     * Content width at which the landscape vertical measurements were taken
     * on the target phone: 2800 px x 0.766 / 3.5 = 612.8 dp. Landscape key
     * height, row pitch, candidate bar and bottom area scale with the content
     * block and are capped by [MAX_LANDSCAPE_KEYBOARD_HEIGHT_RATIO].
     */
    const val LANDSCAPE_REFERENCE_CONTENT_DP = 612.8f

    /**
     * Portrait key height is capped so the keyboard (including the candidate
     * bar) never takes more than this share of the display height. The target
     * phone uses 35.72%, so its geometry is unchanged; short or wide phones
     * stop growing past their usable proportion.
     */
    const val MAX_PORTRAIT_KEYBOARD_HEIGHT_RATIO = 0.38f

    /**
     * Landscape bar-visible keyboard height is capped at half the display
     * height so compact 16:9 phones or enlarged Display Size settings still
     * leave room for the app's input field. The target phone uses 49.69%.
     */
    const val MAX_LANDSCAPE_KEYBOARD_HEIGHT_RATIO = 0.50f

    /**
     * Solved portrait vertical geometry shared by [PortraitStyle] and
     * pack-specific portrait layouts (such as Chinese T9), keeping width-based
     * scaling, display-height capping, key-height scaling, and DPI-immune bottom
     * spacing governed by a single pure-JVM solver.
     */
    data class PortraitVerticalSolution(
        val contentWidthPx: Float,
        val scaleX: Float,
        val baseKeyHeightPx: Float,
        val keyHeightPx: Float,
        val visualPtPx: Float,
        val scaleY: Float,
        val capFactor: Float,
        val defaultBottomAreaPx: Float,
        val bottomAreaHeightPx: Float,
        val bottomExtensionPx: Int = 0,
    )

    /**
     * Largest portrait key height (in physical px) for [displayHeightPx] given
     * [totalRefHeightPt], [keyHeightPt], and [maxHeightRatio].
     */
    fun maxPortraitKeyHeightPx(
        displayHeightPx: Float,
        totalRefHeightPt: Float,
        keyHeightPt: Float,
        maxHeightRatio: Float,
    ): Float {
        val units = totalRefHeightPt / keyHeightPt
        return displayHeightPx * maxHeightRatio / units
    }

    /**
     * Largest portrait key height (in physical px) for [displayHeightPx].
     * Vertical units are expressed in key heights using the reference candidate
     * bar, key area and bottom accessory.
     */
    fun maxPortraitKeyHeightPx(displayHeightPx: Float): Float = maxPortraitKeyHeightPx(
        displayHeightPx = displayHeightPx,
        totalRefHeightPt = KeyboardReference.SUGGESTION_BAR_HEIGHT_PT +
            KeyboardReference.KEY_AREA_HEIGHT_PT +
            KeyboardReference.BOTTOM_AREA_HEIGHT_PT,
        keyHeightPt = KeyboardReference.KEY_HEIGHT_PT,
        maxHeightRatio = MAX_PORTRAIT_KEYBOARD_HEIGHT_RATIO,
    )

    /**
     * Unified DPI-immune portrait vertical solver shared by QWERTY and T9 packs.
     */
    fun solvePortraitVertical(
        environment: KeyboardEnvironment,
        referenceWidthPt: Float,
        keyHeightPt: Float,
        totalRefHeightPt: Float,
        maxHeightRatio: Float,
        defaultGestureBottomPt: Float,
    ): PortraitVerticalSolution {
        val contentWidthPx = kotlin.math.max(environment.windowWidthPx, 1).toFloat()
        val scaleX = contentWidthPx / referenceWidthPt
        val widthBasedKeyHeightPx = keyHeightPt * contentWidthPx / referenceWidthPt
        val maxKeyHeightPx = maxPortraitKeyHeightPx(
            displayHeightPx = kotlin.math.max(environment.displayHeightPx, 1).toFloat(),
            totalRefHeightPt = totalRefHeightPt,
            keyHeightPt = keyHeightPt,
            maxHeightRatio = maxHeightRatio,
        )
        val baseKeyHeightPx = kotlin.math.max(1f, kotlin.math.min(widthBasedKeyHeightPx, maxKeyHeightPx))
        val capFactor = if (widthBasedKeyHeightPx > 0f) {
            (baseKeyHeightPx / widthBasedKeyHeightPx).coerceIn(0f, 1f)
        } else {
            1f
        }
        val visualPtPx = baseKeyHeightPx / keyHeightPt
        val keyHeightMultiplier = resolvePortraitKeyHeightScale(environment.portraitKeyHeightScale)
        val keyHeightPx = baseKeyHeightPx * keyHeightMultiplier
        val scaleY = visualPtPx * keyHeightMultiplier
        val autoBottomPt = if (environment.isButtonNavigation) {
            BUTTON_NAV_PORTRAIT_BOTTOM_AREA_PT
        } else {
            defaultGestureBottomPt
        }
        val defaultBottomAreaPx = autoBottomPt * visualPtPx
        val userBottomAreaPx = resolveBottomAreaPx(
            overridePt = environment.portraitBottomAreaPt,
            defaultBottomPx = defaultBottomAreaPx,
            visualPtPx = visualPtPx,
            maxPt = MAX_PORTRAIT_BOTTOM_AREA_PT,
        )
        val insetPx = environment.navigationBarBottomInsetPx
        val bottomAreaHeightPx = resolvedBottomAreaHeightPx(
            bottomAreaHeightPx = userBottomAreaPx,
            insetPx = insetPx,
            isButtonNavigation = environment.isButtonNavigation,
        )
        val bottomExtensionPx = navigationBarExtensionPx(
            insetPx = insetPx,
            isButtonNavigation = environment.isButtonNavigation,
        )
        return PortraitVerticalSolution(
            contentWidthPx = contentWidthPx,
            scaleX = scaleX,
            baseKeyHeightPx = baseKeyHeightPx,
            keyHeightPx = keyHeightPx,
            visualPtPx = visualPtPx,
            scaleY = scaleY,
            capFactor = capFactor,
            defaultBottomAreaPx = defaultBottomAreaPx,
            bottomAreaHeightPx = bottomAreaHeightPx,
            bottomExtensionPx = bottomExtensionPx,
        )
    }
}
