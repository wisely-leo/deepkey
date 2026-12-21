package com.copydeep.deepkey.keyboard.style

/**
 * Every geometry and type value measured from the iOS 18 reference keyboard.
 *
 * This is the only place measured reference numbers live. Device-dependent
 * policy (clamps, breakpoints, content widths) belongs in [AdaptivePolicy];
 * Android pixels are produced by [KeyboardMetrics].
 *
 * Reference device: iPhone 16 Pro Max, 440 x 956 pt @3x, iOS 18.7.8.
 * Landscape uses the measured 715 pt content block of the same device.
 */
object KeyboardReference {

    // Shared portrait reference.
    const val WIDTH_PT = 440f
    const val TOP_PADDING_PT = 8f
    const val SUGGESTION_BAR_HEIGHT_PT = 53f
    const val SUGGESTION_FONT_SIZE_PT = 17f
    /** QuickType divider ink height inside the 53pt portrait bar. */
    const val SUGGESTION_DIVIDER_HEIGHT_PT = 25f
    const val KEY_AREA_HEIGHT_PT = 213f
    const val BOTTOM_AREA_HEIGHT_PT = 80f
    const val KEY_HEIGHT_PT = 45f
    const val ROW_PITCH_PT = 56f
    const val FONT_SIZE_PT = 25f
    const val SPECIAL_FONT_SIZE_PT = 16f
    /**
     * Portrait Chinese candidate size in reference points (scaled by scaleY so
     * its ratio to the 53pt candidate bar stays constant across every DPI,
     * matching 57.336px on the 1272px reference phone).
     */
    const val CHINESE_CANDIDATE_FONT_SIZE_PT = 17f * (3.5f / 3f)

    // Landscape reference: 956 x 440 pt, measured content block 715 pt wide.
    const val LANDSCAPE_CONTENT_WIDTH_PT = 715f
    const val LANDSCAPE_FONT_SIZE_PT = 22.5f
    const val LANDSCAPE_SPECIAL_FONT_SIZE_PT = 15.5f
    /**
     * Landscape candidate font sizes expressed at the 612.8dp reference
     * content width; scaled proportionally with the landscape vertical scale
     * so DPI changes never skew their ratio to the candidate bar.
     */
    const val LANDSCAPE_SUGGESTION_FONT_SIZE_DP = 14.5f
    const val LANDSCAPE_CHINESE_CANDIDATE_FONT_SIZE_DP = 17f

    /**
     * Landscape vertical values at the 612.8 dp reference content block;
     * scaled proportionally with the content block and capped by
     * [AdaptivePolicy.MAX_LANDSCAPE_KEYBOARD_HEIGHT_RATIO].
     */
    const val LANDSCAPE_KEY_HEIGHT_DP = 28f
    const val LANDSCAPE_ROW_PITCH_DP = 34.3f
    const val LANDSCAPE_TOP_PADDING_DP = 4f
    const val LANDSCAPE_SUGGESTION_BAR_HEIGHT_DP = 37.7f
    /**
     * iOS fullscreen 26-key layout bottom accessory strip (globe + dismiss
     * icon): the keyboard reserves at least this blank band so the bare icons
     * stay comfortably tappable, matching the measured iOS fullscreen frame.
     */
    const val FULLSCREEN_BOTTOM_STRIP_MIN_PT = 56f
    /** Touch target size in reference pt of each bare bottom-strip icon. */
    const val FULLSCREEN_ICON_SIZE_PT = 44f
    /** Distance from the content block edge to each icon's horizontal center. */
    const val FULLSCREEN_ICON_CENTER_INSET_PT = 44f
}
