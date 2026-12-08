package com.copydeep.deepkey.keyboard.style

/**
 * Single source of truth for clipboard-page card spacing, padding, favorite
 * star badge, bottom tab spacing, and full-text viewer insets (expressed in
 * emoji-page reference points, matching `EmojiPageMetrics.scale`). Card
 * squircle corners and 1pt bottom shadow are inherited directly from
 * `KeyAppearanceMetrics.cap` so clipboard cards stay locked to main-keyboard
 * key caps across every screen size and height-cap state.
 */
data class ClipboardPageSpec(
    /** Card horizontal inset inside each grid cell. */
    val cardInsetXPt: Float = 4f,
    /** Card vertical inset inside each grid cell. */
    val cardInsetYPt: Float = 3f,
    /** Maximum card horizontal inset as a fraction of cell width. */
    val maxCardInsetXRatio: Float = 0.08f,
    /** Maximum card vertical inset as a fraction of cell height. */
    val maxCardInsetYRatio: Float = 0.12f,
    /** Horizontal text padding inside each clipboard card. */
    val cardTextPaddingPt: Float = 12f,
    /** Right-side width reserved for the top-right star badge on favorite cards. */
    val starReservePt: Float = 22f,
    /** Star badge center inset from card top-right corner. */
    val starInsetPt: Float = 12f,
    /** Star badge outer size. */
    val starSizePt: Float = 10.5f,
    /** Star badge stroke width. */
    val starStrokePt: Float = 1.1f,
    /** Center-to-center spacing between bottom tab icons (Favorites / Recent). */
    val tabPitchPt: Float = 54f,
    /** Horizontal hit radius around each bottom tab icon. */
    val tabHitRadiusPt: Float = 24f,
    /** Inner padding of the full-text viewer card. */
    val viewerPaddingXPt: Float = 14f,
    val viewerPaddingYPt: Float = 12f,
    /** Horizontal touch zone width extending inward from each card-aligned confirm-bar edge. */
    val confirmHitWidthPt: Float = 92f,
    /** Cap for each confirm-bar touch zone as a fraction of the card-aligned bar width. */
    val maxConfirmHitRatio: Float = 0.34f,
    /** Minimum horizontal breathing gap between confirm-bar side buttons and the center prompt. */
    val confirmGapPt: Float = 10f,
) {
    companion object {
        val Default = ClipboardPageSpec()
    }
}
