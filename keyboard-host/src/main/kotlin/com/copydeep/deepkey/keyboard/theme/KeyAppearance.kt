package com.copydeep.deepkey.keyboard.theme

/**
 * Single source of truth for keyboard visual appearance: key caps, bottom
 * shadows, modifier vector icons, tap callouts, long-press accent bars,
 * candidate selection highlights, floating menus (globe + clipboard context),
 * and floating capsule toasts.
 *
 * Every linear measurement is expressed in iOS 18 reference points (`pt`,
 * measured on iPhone 16 Pro Max 440 x 956 pt @3x, landscape content block
 * 715 pt @3x). Resolving against a single per-orientation `visualPtPx` keeps
 * portrait and landscape visually consistent and eliminates mixed-unit drift:
 *  - Portrait: `visualPtPx = VerticalMetrics.visualPtPx` (DPI-immune base key height / 45pt,
 *    decoupled from user key-height scaling; 1272 / 440 = 2.891 px/pt on OnePlus Ace 6).
 *  - Landscape: `visualPtPx = iosPtToPx * heightCapFactor` (2144.8 / 715 = 3.000 px/pt).
 */
data class KeyCapSpec(
    /** Continuous squircle corner transition length along each straight edge (19 px @3x). */
    val cornerExtentPt: Float = 6.33f,
    /** Symmetric cubic-Bezier handle factor fitted to iOS 18 continuous corners (RMSE 0.097 px). */
    val cornerControl: Float = 0.27f,
    /** Hard bottom shadow drop beneath every key cap (3 px @3x). */
    val shadowOffsetPt: Float = 1.0f,
    /** Horizontal inset padding when shrinking overflowing function-key labels. */
    val labelInsetPt: Float,
)

data class KeyCapMetrics(
    val cornerExtentPx: Float,
    val cornerControl: Float,
    val shadowOffsetPx: Float,
    val labelInsetPx: Float,
)

/**
 * Shared borderless layered elevation specification for all floating keyboard
 * surfaces (tap callouts, long-press accent bars, and the globe menu card).
 */
data class FloatingElevationSpec(
    /** Wide soft ambient drop shadow (Gaussian tail ~22-24 px @3x). */
    val ambientShadowRadiusPt: Float = 7.5f,
    val ambientShadowDyPt: Float = 3.5f,
    /** Tight contact rim shadow (crisp separation even on pure white backgrounds). */
    val contactShadowRadiusPt: Float = 1.0f,
    val contactShadowDyPt: Float = 0.5f,
    /** Extra PopupWindow padding around floating bounds so the wide ambient shadow is never clipped. */
    val shadowPaddingPt: Float = 14.0f,
)

data class FloatingElevationMetrics(
    val ambientShadowRadiusPx: Float,
    val ambientShadowDyPx: Float,
    val contactShadowRadiusPx: Float,
    val contactShadowDyPx: Float,
    val shadowPaddingPx: Float,
)

data class CalloutSpec(
    /** Per-side horizontal overhang for centered callouts (total bubble width = keyWidth + 2 * overhang). */
    val overhangPt: Float = 13.0f,
    /** Height of the callout above keyTop (portrait 62pt + 45pt = 107pt; landscape 75pt + 32pt = 107pt). */
    val aboveKeyPt: Float,
    /** Bubble top continuous corner transition length (32 px @3x). */
    val topCornerExtentPt: Float = 10.67f,
    /** Bubble top symmetric cubic-Bezier handle factor (RMSE 0.20 px). */
    val topCornerControl: Float = 0.40f,
    /** Centered callout S-curve neck vertical span above keyTop (60 px @3x). */
    val centerNeckHeightPt: Float = 20.0f,
    val centerNeckControlTop: Float = 0.55f,
    val centerNeckControlBottom: Float = 0.40f,
    /** Edge callout inner ~45-degree bevel slope (dx / dy) & fillet geometry. */
    val edgeBevelSlope: Float = 1.05f,
    /** Upper bevel vertex offset relative to keyTop (negative = above keyTop). */
    val edgeTopVertexOffsetPt: Float = -14.8f,
    val edgeTopFilletPt: Float = 3.33f,
    val edgeBottomFilletPt: Float = 6.0f,
    /** Flatten outer bubble edge when clamped against the key content edge (true in both orientations). */
    val flatEdge: Boolean = true,
    /** Landscape constrains the tap callout inside the centered content block. */
    val constrainToContent: Boolean = false,
    /** Optical vertical center of the callout glyph from bubble top, as a fraction of [aboveKeyPt]. */
    val glyphCenterRatio: Float = 0.48f,
    /** Base callout glyph size in reference points before user keyFontScale. */
    val fontSizePt: Float,
)

data class CalloutMetrics(
    val overhangPx: Float,
    val aboveKeyPx: Float,
    val topCornerExtentPx: Float,
    val topCornerControl: Float,
    val centerNeckHeightPx: Float,
    val centerNeckControlTop: Float,
    val centerNeckControlBottom: Float,
    val edgeBevelSlope: Float,
    val edgeTopVertexOffsetPx: Float,
    val edgeTopFilletPx: Float,
    val edgeBottomFilletPx: Float,
    val flatEdge: Boolean,
    val constrainToContent: Boolean,
    val glyphCenterRatio: Float,
    val fontSizePx: Float,
) {
    /** Total bubble width for a key of [keyWidthPx] pixels: keyWidth + 2 * overhang. */
    fun bubbleWidthFor(keyWidthPx: Float): Float = keyWidthPx + 2f * overhangPx
}

data class KeyIconSpec(
    val shiftHeightPt: Float,
    val shiftStrokePt: Float,
    val deleteHeightPt: Float,
    val deleteStrokePt: Float,
    val globeDiameterPt: Float,
    val globeStrokePt: Float,
) {
    companion object {
        /** Measured iOS 18 SF Symbol outer aspect ratios (width / height). */
        const val SHIFT_ASPECT_RATIO = 1.167f
        const val DELETE_ASPECT_RATIO = 1.204f
    }
}

data class KeyIconMetrics(
    val shiftWidthPx: Float,
    val shiftHeightPx: Float,
    val shiftStrokePx: Float,
    val deleteWidthPx: Float,
    val deleteHeightPx: Float,
    val deleteStrokePx: Float,
    val globeDiameterPx: Float,
    val globeStrokePx: Float,
)

data class AccentBarSpec(
    /** Floating candidate panel height (portrait 56pt; landscape 52pt). */
    val bodyHeightPt: Float,
    /** Vertical gap between panel bottom and keyTop (portrait 6pt -> 62pt; landscape 14pt -> 66pt). */
    val taperHeightPt: Float,
    /** Outer horizontal overhang beyond the anchor key edge (matches CalloutSpec 13pt). */
    val overhangPt: Float = 13.0f,
    /** Panel outer continuous squircle corner extent (matches CalloutSpec 10.67pt). */
    val cornerExtentPt: Float = 10.67f,
    /** Panel outer continuous squircle handle factor (matches CalloutSpec 0.40). */
    val cornerControl: Float = 0.40f,
    /** Selected blue highlight pill height (portrait 42pt; landscape 34.7pt). */
    val highlightHeightPt: Float,
    /** Vertical inset from panel top to highlight pill top (portrait 7.0pt; landscape 9.3pt). */
    val highlightTopInsetPt: Float,
    /** Selected blue pill continuous squircle corner extent (measured 4.30pt, RMSE 0.047px). */
    val highlightCornerExtentPt: Float = 4.30f,
    /** Selected blue pill continuous squircle handle factor (measured 0.47). */
    val highlightCornerControl: Float = 0.47f,
    /** Inter-cell horizontal gap in normal mode (N < compactThreshold). */
    val normalCellGapPt: Float,
    /** Candidate count at or above which iOS 18 switches to compact cells (11). */
    val compactThreshold: Int = 11,
    /** Highlight pill width in compact mode (portrait 24.0pt; landscape 38.7pt). */
    val compactPillWidthPt: Float,
    /** Center-to-center cell pitch in compact mode (portrait 30.0pt; landscape 44.0pt). */
    val compactCellPitchPt: Float,
    /** Outer 13pt S-curve shoulder start offset from barBottom (negative = above barBottom). */
    val outerShoulderTopOffsetPt: Float = -8.75f,
    /** Outer 13pt S-curve shoulder end offset from barBottom (positive = below barBottom). */
    val outerShoulderBottomOffsetPt: Float = 12.25f,
    val outerShoulderControlTop: Float = 0.55f,
    val outerShoulderControlBottom: Float = 0.47f,
    /** Inner concave fillet horizontal reach along barBottom (measured 12.75pt). */
    val innerFilletDxPt: Float = 12.75f,
    /** Inner concave fillet vertical drop below barBottom into key edge (measured 11.0pt). */
    val innerFilletDyPt: Float = 11.0f,
    val innerFilletControlHoriz: Float = 0.64f,
    val innerFilletControlVert: Float = 0.66f,
    /** Candidate glyph base size in reference points before user keyFontScale (22.0pt). */
    val fontSizePt: Float = 22.0f,
    /** DeepKey width badge (`半`/`全`) font size and top-right inset inside the key cell. */
    val badgeFontSizePt: Float = 10.0f,
    val badgeInsetXPt: Float = 5.0f,
    val badgeInsetYPt: Float = 4.0f,
)

data class AccentBarMetrics(
    val bodyHeightPx: Float,
    val taperHeightPx: Float,
    val overhangPx: Float,
    val cornerExtentPx: Float,
    val cornerControl: Float,
    val highlightHeightPx: Float,
    val highlightTopInsetPx: Float,
    val highlightCornerExtentPx: Float,
    val highlightCornerControl: Float,
    val normalCellGapPx: Float,
    val compactThreshold: Int,
    val compactPillWidthPx: Float,
    val compactCellPitchPx: Float,
    val outerShoulderTopOffsetPx: Float,
    val outerShoulderBottomOffsetPx: Float,
    val outerShoulderControlTop: Float,
    val outerShoulderControlBottom: Float,
    val innerFilletDxPx: Float,
    val innerFilletDyPx: Float,
    val innerFilletControlHoriz: Float,
    val innerFilletControlVert: Float,
    val fontSizePx: Float,
    val badgeFontSizePx: Float,
    val badgeInsetXPx: Float,
    val badgeInsetYPx: Float,
) {
    /** Total accent-bar height above keyTop (`bodyHeightPx + taperHeightPx`). */
    val aboveKeyPx: Float get() = bodyHeightPx + taperHeightPx
}

data class CandidateHighlightSpec(
    /** Continuous squircle corner transition length for Chinese candidate selection blocks (5.80pt, RMSE 0.06px). */
    val cornerExtentPt: Float = 5.80f,
    /** Continuous squircle cubic-Bezier handle factor (measured 0.40 across portrait, landscape, and expanded panel). */
    val cornerControl: Float = 0.40f,
)

data class CandidateHighlightMetrics(
    val cornerExtentPx: Float,
    val cornerControl: Float,
)

/**
 * Shared floating card shell metrics used by [FloatingMenuPainter] for both
 * the vertical globe menu and the horizontal clipboard context menu.
 */
data class FloatingMenuCardSpec(
    val selectionInsetPt: Float,
    val dividerWidthPt: Float = 0.33f,
    /** Card outer continuous squircle corner (matches Callout & AccentBar 10.67pt / 0.40). */
    val cardCornerExtentPt: Float = 10.67f,
    val cardCornerControl: Float = 0.40f,
    /** Concentric inner row/cell highlight continuous squircle (matches KeyCap 6.33pt / 0.27). */
    val selectionCornerExtentPt: Float = 6.33f,
    val selectionCornerControl: Float = 0.27f,
)

data class FloatingMenuCardMetrics(
    val selectionInsetPx: Float,
    val dividerWidthPx: Float,
    val cardCornerExtentPx: Float,
    val cardCornerControl: Float,
    val selectionCornerExtentPx: Float,
    val selectionCornerControl: Float,
)

data class LanguageMenuAppearanceSpec(
    val widthPt: Float,
    val rowHeightPt: Float,
    val gapPt: Float,
    val dividerInsetPt: Float,
    val fontSizePt: Float,
)

data class LanguageMenuAppearanceMetrics(
    val widthPx: Float,
    val rowHeightPx: Float,
    val gapPx: Float,
    val dividerInsetPx: Float,
    val fontSizePx: Float,
    val card: FloatingMenuCardMetrics,
) {
    val cardCornerExtentPx: Float get() = card.cardCornerExtentPx
    val selectionCornerExtentPx: Float get() = card.selectionCornerExtentPx
}

data class ClipboardMenuAppearanceSpec(
    val itemWidthPt: Float,
    val heightPt: Float,
    val gapPt: Float = 6.0f,
    val fontSizePt: Float = 15.5f,
    /** Vertical inset of cell dividers as a fraction of menu height. */
    val dividerInsetRatio: Float = 0.22f,
)

data class ClipboardMenuAppearanceMetrics(
    val itemWidthPx: Float,
    val heightPx: Float,
    val gapPx: Float,
    val fontSizePx: Float,
    val dividerInsetRatio: Float,
)

/** Capsule toast dimensions in iOS reference points (resolved via `visualPtPx`). */
data class ToastAppearanceSpec(
    val heightPt: Float = 36f,
    val minWidthPt: Float = 88f,
    val horizontalPadPt: Float = 18f,
    val sideMarginPt: Float = 16f,
    val topGapPt: Float = 12f,
    val fontSizePt: Float = 14.5f,
    val minTextFitScale: Float = 0.72f,
)

data class ToastAppearanceMetrics(
    val heightPx: Float,
    val minWidthPx: Float,
    val horizontalPadPx: Float,
    val sideMarginPx: Float,
    val topGapPx: Float,
    val fontSizePx: Float,
    val minTextFitScale: Float,
)

/** Floating quick-paste clipboard capsule dimensions in iOS reference points (resolved via `visualPtPx`). */
data class ClipboardCapsuleAppearanceSpec(
    val minWidthPt: Float = 108f,
    val maxContentWidthRatio: Float = 0.82f,
    val leftPadPt: Float = 13f,
    val iconSizePt: Float = 15f,
    val iconStrokePt: Float = 1.45f,
    val iconTextGapPt: Float = 7f,
    val textDividerGapPt: Float = 10f,
    val dividerStrokePt: Float = 0.33f,
    val dividerInsetRatio: Float = 0.25f,
    val closeWidthPt: Float = 34f,
    val closeIconSizePt: Float = 9.5f,
    val closeStrokePt: Float = 1.6f,
    val closeOpticalNudgePt: Float = 1.0f,
)

data class ClipboardCapsuleAppearanceMetrics(
    val minWidthPx: Float,
    val maxContentWidthRatio: Float,
    val leftPadPx: Float,
    val iconSizePx: Float,
    val iconStrokePx: Float,
    val iconTextGapPx: Float,
    val textDividerGapPx: Float,
    val dividerStrokePx: Float,
    val dividerInsetRatio: Float,
    val closeWidthPx: Float,
    val closeIconSizePx: Float,
    val closeStrokePx: Float,
    val closeOpticalNudgePx: Float,
)

data class KeyAppearanceSpec(
    val cap: KeyCapSpec,
    val elevation: FloatingElevationSpec = FloatingElevationSpec(),
    val callout: CalloutSpec,
    val accentBar: AccentBarSpec,
    val candidateHighlight: CandidateHighlightSpec = CandidateHighlightSpec(),
    val floatingMenu: FloatingMenuCardSpec,
    val languageMenu: LanguageMenuAppearanceSpec,
    val clipboardMenu: ClipboardMenuAppearanceSpec,
    val toast: ToastAppearanceSpec = ToastAppearanceSpec(),
    val clipboardCapsule: ClipboardCapsuleAppearanceSpec = ClipboardCapsuleAppearanceSpec(),
    val icons: KeyIconSpec,
) {
    fun resolve(visualPtPx: Float, keyFontScale: Float = 1f): KeyAppearanceMetrics {
        val pt = if (visualPtPx.isFinite() && visualPtPx > 0f) visualPtPx else 1f
        val fontScale = if (keyFontScale.isFinite() && keyFontScale > 0f) keyFontScale else 1f
        val shiftH = icons.shiftHeightPt * pt
        val deleteH = icons.deleteHeightPt * pt
        val floatingMenuMetrics = FloatingMenuCardMetrics(
            selectionInsetPx = floatingMenu.selectionInsetPt * pt,
            dividerWidthPx = floatingMenu.dividerWidthPt * pt,
            cardCornerExtentPx = floatingMenu.cardCornerExtentPt * pt,
            cardCornerControl = floatingMenu.cardCornerControl,
            selectionCornerExtentPx = floatingMenu.selectionCornerExtentPt * pt,
            selectionCornerControl = floatingMenu.selectionCornerControl,
        )
        return KeyAppearanceMetrics(
            visualPtPx = pt,
            cap = KeyCapMetrics(
                cornerExtentPx = cap.cornerExtentPt * pt,
                cornerControl = cap.cornerControl,
                shadowOffsetPx = cap.shadowOffsetPt * pt,
                labelInsetPx = cap.labelInsetPt * pt,
            ),
            elevation = FloatingElevationMetrics(
                ambientShadowRadiusPx = elevation.ambientShadowRadiusPt * pt,
                ambientShadowDyPx = elevation.ambientShadowDyPt * pt,
                contactShadowRadiusPx = elevation.contactShadowRadiusPt * pt,
                contactShadowDyPx = elevation.contactShadowDyPt * pt,
                shadowPaddingPx = elevation.shadowPaddingPt * pt,
            ),
            callout = CalloutMetrics(
                overhangPx = callout.overhangPt * pt,
                aboveKeyPx = callout.aboveKeyPt * pt,
                topCornerExtentPx = callout.topCornerExtentPt * pt,
                topCornerControl = callout.topCornerControl,
                centerNeckHeightPx = callout.centerNeckHeightPt * pt,
                centerNeckControlTop = callout.centerNeckControlTop,
                centerNeckControlBottom = callout.centerNeckControlBottom,
                edgeBevelSlope = callout.edgeBevelSlope,
                edgeTopVertexOffsetPx = callout.edgeTopVertexOffsetPt * pt,
                edgeTopFilletPx = callout.edgeTopFilletPt * pt,
                edgeBottomFilletPx = callout.edgeBottomFilletPt * pt,
                flatEdge = callout.flatEdge,
                constrainToContent = callout.constrainToContent,
                glyphCenterRatio = callout.glyphCenterRatio,
                fontSizePx = callout.fontSizePt * pt * fontScale,
            ),
            accentBar = AccentBarMetrics(
                bodyHeightPx = accentBar.bodyHeightPt * pt,
                taperHeightPx = accentBar.taperHeightPt * pt,
                overhangPx = accentBar.overhangPt * pt,
                cornerExtentPx = accentBar.cornerExtentPt * pt,
                cornerControl = accentBar.cornerControl,
                highlightHeightPx = accentBar.highlightHeightPt * pt,
                highlightTopInsetPx = accentBar.highlightTopInsetPt * pt,
                highlightCornerExtentPx = accentBar.highlightCornerExtentPt * pt,
                highlightCornerControl = accentBar.highlightCornerControl,
                normalCellGapPx = accentBar.normalCellGapPt * pt,
                compactThreshold = accentBar.compactThreshold,
                compactPillWidthPx = accentBar.compactPillWidthPt * pt,
                compactCellPitchPx = accentBar.compactCellPitchPt * pt,
                outerShoulderTopOffsetPx = accentBar.outerShoulderTopOffsetPt * pt,
                outerShoulderBottomOffsetPx = accentBar.outerShoulderBottomOffsetPt * pt,
                outerShoulderControlTop = accentBar.outerShoulderControlTop,
                outerShoulderControlBottom = accentBar.outerShoulderControlBottom,
                innerFilletDxPx = accentBar.innerFilletDxPt * pt,
                innerFilletDyPx = accentBar.innerFilletDyPt * pt,
                innerFilletControlHoriz = accentBar.innerFilletControlHoriz,
                innerFilletControlVert = accentBar.innerFilletControlVert,
                fontSizePx = accentBar.fontSizePt * pt * fontScale,
                badgeFontSizePx = accentBar.badgeFontSizePt * pt,
                badgeInsetXPx = accentBar.badgeInsetXPt * pt,
                badgeInsetYPx = accentBar.badgeInsetYPt * pt,
            ),
            candidateHighlight = CandidateHighlightMetrics(
                cornerExtentPx = candidateHighlight.cornerExtentPt * pt,
                cornerControl = candidateHighlight.cornerControl,
            ),
            floatingMenu = floatingMenuMetrics,
            languageMenu = LanguageMenuAppearanceMetrics(
                widthPx = languageMenu.widthPt * pt,
                rowHeightPx = languageMenu.rowHeightPt * pt,
                gapPx = languageMenu.gapPt * pt,
                dividerInsetPx = languageMenu.dividerInsetPt * pt,
                fontSizePx = languageMenu.fontSizePt * pt * fontScale,
                card = floatingMenuMetrics,
            ),
            clipboardMenu = ClipboardMenuAppearanceMetrics(
                itemWidthPx = clipboardMenu.itemWidthPt * pt,
                heightPx = clipboardMenu.heightPt * pt,
                gapPx = clipboardMenu.gapPt * pt,
                fontSizePx = clipboardMenu.fontSizePt * pt * fontScale,
                dividerInsetRatio = clipboardMenu.dividerInsetRatio,
            ),
            toast = ToastAppearanceMetrics(
                heightPx = toast.heightPt * pt,
                minWidthPx = toast.minWidthPt * pt,
                horizontalPadPx = toast.horizontalPadPt * pt,
                sideMarginPx = toast.sideMarginPt * pt,
                topGapPx = toast.topGapPt * pt,
                fontSizePx = toast.fontSizePt * pt,
                minTextFitScale = toast.minTextFitScale,
            ),
            clipboardCapsule = ClipboardCapsuleAppearanceMetrics(
                minWidthPx = clipboardCapsule.minWidthPt * pt,
                maxContentWidthRatio = clipboardCapsule.maxContentWidthRatio,
                leftPadPx = clipboardCapsule.leftPadPt * pt,
                iconSizePx = clipboardCapsule.iconSizePt * pt,
                iconStrokePx = clipboardCapsule.iconStrokePt * pt,
                iconTextGapPx = clipboardCapsule.iconTextGapPt * pt,
                textDividerGapPx = clipboardCapsule.textDividerGapPt * pt,
                dividerStrokePx = clipboardCapsule.dividerStrokePt * pt,
                dividerInsetRatio = clipboardCapsule.dividerInsetRatio,
                closeWidthPx = clipboardCapsule.closeWidthPt * pt,
                closeIconSizePx = clipboardCapsule.closeIconSizePt * pt,
                closeStrokePx = clipboardCapsule.closeStrokePt * pt,
                closeOpticalNudgePx = clipboardCapsule.closeOpticalNudgePt * pt,
            ),
            icons = KeyIconMetrics(
                shiftWidthPx = shiftH * KeyIconSpec.SHIFT_ASPECT_RATIO,
                shiftHeightPx = shiftH,
                shiftStrokePx = icons.shiftStrokePt * pt,
                deleteWidthPx = deleteH * KeyIconSpec.DELETE_ASPECT_RATIO,
                deleteHeightPx = deleteH,
                deleteStrokePx = icons.deleteStrokePt * pt,
                globeDiameterPx = icons.globeDiameterPt * pt,
                globeStrokePx = icons.globeStrokePt * pt,
            ),
        )
    }

    companion object {
        val Portrait = KeyAppearanceSpec(
            cap = KeyCapSpec(labelInsetPt = 3.0f),
            callout = CalloutSpec(
                aboveKeyPt = 62.0f,
                constrainToContent = false,
                fontSizePt = 37.5f,
            ),
            accentBar = AccentBarSpec(
                bodyHeightPt = 56.0f,
                taperHeightPt = 6.0f,
                highlightHeightPt = 42.0f,
                highlightTopInsetPt = 7.0f,
                normalCellGapPt = 6.0f,
                compactPillWidthPt = 24.0f,
                compactCellPitchPt = 30.0f,
            ),
            floatingMenu = FloatingMenuCardSpec(selectionInsetPt = 4.84f),
            languageMenu = LanguageMenuAppearanceSpec(
                widthPt = 169.5f,
                rowHeightPt = 53.27f,
                gapPt = 7.26f,
                dividerInsetPt = 14.53f,
                fontSizePt = 19.37f,
            ),
            clipboardMenu = ClipboardMenuAppearanceSpec(
                itemWidthPt = 62.0f,
                heightPt = 44.0f,
            ),
            icons = KeyIconSpec(
                shiftHeightPt = 18.0f,
                shiftStrokePt = 1.65f,
                deleteHeightPt = 18.0f,
                deleteStrokePt = 1.60f,
                globeDiameterPt = 19.5f,
                globeStrokePt = 1.30f,
            ),
        )

        val Landscape = KeyAppearanceSpec(
            cap = KeyCapSpec(labelInsetPt = 2.5f),
            callout = CalloutSpec(
                aboveKeyPt = 75.0f,
                constrainToContent = true,
                fontSizePt = 44.0f,
            ),
            accentBar = AccentBarSpec(
                bodyHeightPt = 52.0f,
                taperHeightPt = 14.0f,
                highlightHeightPt = 34.7f,
                highlightTopInsetPt = 9.3f,
                normalCellGapPt = 5.5f,
                compactPillWidthPt = 38.7f,
                compactCellPitchPt = 44.0f,
            ),
            floatingMenu = FloatingMenuCardSpec(selectionInsetPt = 4.667f),
            languageMenu = LanguageMenuAppearanceSpec(
                widthPt = 154.0f,
                rowHeightPt = 44.333f,
                gapPt = 7.0f,
                dividerInsetPt = 14.0f,
                fontSizePt = 18.667f,
            ),
            clipboardMenu = ClipboardMenuAppearanceSpec(
                itemWidthPt = 74.0f,
                heightPt = 40.0f,
            ),
            icons = KeyIconSpec(
                shiftHeightPt = 17.3f,
                shiftStrokePt = 1.50f,
                deleteHeightPt = 17.3f,
                deleteStrokePt = 1.50f,
                globeDiameterPt = 17.5f,
                globeStrokePt = 1.20f,
            ),
        )
    }
}

data class KeyAppearanceMetrics(
    val visualPtPx: Float,
    val cap: KeyCapMetrics,
    val elevation: FloatingElevationMetrics,
    val callout: CalloutMetrics,
    val accentBar: AccentBarMetrics,
    val candidateHighlight: CandidateHighlightMetrics,
    val floatingMenu: FloatingMenuCardMetrics,
    val languageMenu: LanguageMenuAppearanceMetrics,
    val clipboardMenu: ClipboardMenuAppearanceMetrics,
    val toast: ToastAppearanceMetrics,
    val clipboardCapsule: ClipboardCapsuleAppearanceMetrics,
    val icons: KeyIconMetrics,
)
