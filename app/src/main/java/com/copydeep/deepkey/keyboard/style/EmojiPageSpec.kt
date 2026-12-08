package com.copydeep.deepkey.keyboard.style

/**
 * Full-page emoji/clipboard picker reference values in the orientation's own
 * point space (`440pt` portrait, `715pt` landscape content block).
 *
 * The search field from the iOS reference is intentionally omitted; the grid
 * begins near the top and matches the bar-visible regular keyboard height.
 * Both orientations share a symmetric bottom bar: return-back icon on the left,
 * nine category icons centered in the middle, and delete icon on the right.
 */
data class EmojiPageSpec(
    val referenceWidthPt: Float,
    /** Visible grid columns within the work area (vertical rows x columns). */
    val columns: Int,
    val rows: Int,
    val cellWidthPt: Float,
    val cellHeightPt: Float,
    val topPaddingPt: Float,
    /** Horizontal visual gap between adjacent emoji category sections. */
    val sectionGapPt: Float,
    val glyphSizePt: Float,
    val controlBarHeightPt: Float,
    /** Bottom accessory area below the control bar; 0 when landscape folds bottom space in. */
    val bottomAreaHeightPt: Float,
    /** Landscape: control-row center measured from the control bar top. */
    val controlCenterOffsetPt: Float,
    /** Symmetric inset from work-area left/right edges to Return / Delete centers. */
    val sideControlInsetPt: Float,
    /** Symmetric inset from work-area left/right edges to the 9-category bar bounds. */
    val categoryBarInsetPt: Float,
    val categoryIconSizePt: Float,
    val categoryIconStrokePt: Float,
    val categorySelectedRadiusPt: Float,
    /** Outer ink dimensions of the left return-back icon (matched to Delete). */
    val returnIconWidthPt: Float,
    val returnIconHeightPt: Float,
    val returnIconStrokePt: Float,
    /** Outer ink dimensions of the right Delete icon, matching KeyIcons.drawDelete. */
    val deleteWidthPt: Float,
    val deleteHeightPt: Float,
    val deleteStrokePt: Float,
    /** Outer ink dimensions of the clipboard page's right-side trash icon. */
    val trashIconWidthPt: Float = 17.6f,
    val trashIconHeightPt: Float = 19.0f,
    val trashIconStrokePt: Float = 1.60f,
    /** Rounded upward send/paste arrow in the clipboard viewer bottom bar (iOS pt). */
    val sendUpIconWidthPt: Float = 15.2f,
    val sendUpIconHeightPt: Float = 18.0f,
    val sendUpIconStrokePt: Float = 1.75f,
    /** Base text size for empty-state captions, clipboard cards, viewer, and confirm bar. */
    val labelFontPt: Float,
    val pressedRadiusRatio: Float,
    /** Horizontal touch hit half-widths for bottom controls in reference pt. */
    val returnHitRadiusPt: Float = 30f,
    val deleteHitRadiusPt: Float = 30f,
    val clearHitRadiusPt: Float = 34f,
)
