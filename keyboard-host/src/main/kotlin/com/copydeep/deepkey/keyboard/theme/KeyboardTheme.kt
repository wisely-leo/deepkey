package com.copydeep.deepkey.keyboard.theme

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import kotlin.math.roundToInt

data class KeyboardTheme(
    val isDark: Boolean,
    // Base surfaces
    val background: Int,
    /** Expanded Chinese candidate panel surface (lifted slightly in dark mode). */
    val panelBackground: Int,
    /** Full-page picker surface (Emoji & Clipboard); matches [background] for a seamless switch. */
    val emojiBackground: Int,
    // Key caps & elevated floating surfaces (popups fuse seamlessly with key caps)
    val key: Int,
    val keyPressed: Int,
    val modifier: Int,
    val modifierPressed: Int,
    val activeShift: Int,
    val activeShiftIcon: Int = 0xFF000000.toInt(),
    /** Key cap opacity blended over [background] while space trackpad is active. */
    val trackpadKeyAlpha: Float,
    // Foreground text, icons & dividers
    val text: Int,
    val emojiIcon: Int,
    /** Muted secondary/disabled foreground color (empty states, disabled buttons/menu items). */
    val disabledText: Int = 0xFF8E8E93.toInt(),
    val suggestionDivider: Int,
    val panelDivider: Int,
    // Candidate bar & generic press highlights
    /** Pressed English QuickType suggestion pill (brighter than [background] in both themes). */
    val suggestionPressed: Int,
    /**
     * Chinese/Kaomoji candidate selection & press pill. Dark mode uses iOS
     * `secondarySystemFill` (`rgba(118,118,128,32%)`), resolving to `#434346`
     * over [background] (`#2B2B2B`) and `#4B4B4E` over [panelBackground] (`#363636`).
     */
    val candidateSelected: Int,
    /** Translucent press overlay shared by emoji tiles, floating menus, and the expand chevron. */
    val pressOverlay: Int,
    /** Selected circular backdrop for full-page bottom-bar tabs (emoji categories & clipboard tabs). */
    val fullPageTabSelected: Int,
    // Elevation shadows
    val shadow: Int,
    /** Wide soft ambient drop shadow behind floating popups (callouts, accent bars, floating menus). */
    val popupAmbientShadow: Int = 0x24000000,
    /** Tight contact rim shadow around floating popups (separates white surfaces on white pages). */
    val popupContactShadow: Int,
    /** Crisp 1pt shadow strip directly underneath an anchored popup's key cell. */
    val popupKeyShadow: Int,
    // Semantic accents
    val accentSelected: Int = DEFAULT_ACCENT,
    val returnActive: Int,
    val returnActivePressed: Int,
    /** Foreground text on saturated blue accent surfaces ([accentSelected], [returnActive]). */
    val onAccent: Int = 0xFFFFFFFF.toInt(),
    /** iOS destructive action red (delete menu item, inline delete confirmation, target ring). */
    val destructive: Int,
    // Landscape T9 split-pane candidate & vertical pinyin panel
    val t9LandscapeFirstCandidate: Int,
    val t9LandscapePinyinSelected: Int,
    val t9LandscapePinyinUnselected: Int,
    val t9LandscapeVerticalDivider: Int,
    val t9LandscapeHorizontalDivider: Int,
) {
    /** Blends [currentColor] toward the faded trackpad cap color derived from [baseColor]. */
    fun trackpadSurfaceColor(currentColor: Int, baseColor: Int, fade: Float): Int {
        val f = if (fade.isFinite()) fade.coerceIn(0f, 1f) else 0f
        if (f <= 0f) return currentColor
        val target = blendRgb(background, baseColor, trackpadKeyAlpha)
        return blendRgb(currentColor, target, f)
    }

    companion object {
        /** Opacity factor applied to non-active keys while a T9 cross popup is open. */
        const val T9_DIMMED_KEY_ALPHA = 0.50f

        /** iOS 系统蓝：候选选中色与预览光标的兜底色（主题缺省 accentSelected）。 */
        const val DEFAULT_ACCENT: Int = 0xFF007AFF.toInt()

        /** Linearly interpolates RGB channels between [from] and [to] at full opacity. */
        fun blendRgb(from: Int, to: Int, fraction: Float): Int {
            val f = if (fraction.isFinite()) fraction.coerceIn(0f, 1f) else 0f
            val r = (Color.red(from) + (Color.red(to) - Color.red(from)) * f).roundToInt()
            val g = (Color.green(from) + (Color.green(to) - Color.green(from)) * f).roundToInt()
            val b = (Color.blue(from) + (Color.blue(to) - Color.blue(from)) * f).roundToInt()
            return Color.rgb(r, g, b)
        }

        fun from(context: Context): KeyboardTheme {
            val night = (context.resources.configuration.uiMode and
                Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
            return if (night) Dark else Light
        }

        /** Measured from iPhone 16 Pro Max, iOS 18.7.8, light mode. */
        val Light = KeyboardTheme(
            isDark = false,
            background = 0xFFD0D3D9.toInt(),
            panelBackground = 0xFFD0D3D9.toInt(),
            emojiBackground = 0xFFD0D3D9.toInt(),
            key = 0xFFFFFFFF.toInt(),
            keyPressed = 0xFFAAB0BB.toInt(),
            modifier = 0xFFAAB0BB.toInt(),
            modifierPressed = 0xFFFFFFFF.toInt(),
            activeShift = 0xFFFFFFFF.toInt(),
            activeShiftIcon = 0xFF000000.toInt(),
            trackpadKeyAlpha = 0.50f,
            text = 0xFF000000.toInt(),
            emojiIcon = 0xFF51555B.toInt(),
            disabledText = 0xFF8E8E93.toInt(),
            suggestionDivider = 0xFFBBBEC3.toInt(),
            panelDivider = 0xFF8C8C8C.toInt(),
            suggestionPressed = 0xFFEBEDF0.toInt(),
            candidateSelected = 0xFFF7F8FA.toInt(),
            pressOverlay = 0x14000000,
            fullPageTabSelected = 0xFFD5D8DF.toInt(),
            shadow = 0xFF87898D.toInt(),
            popupAmbientShadow = 0x24000000,
            popupContactShadow = 0x48000000,
            popupKeyShadow = 0xFF787A7D.toInt(),
            accentSelected = DEFAULT_ACCENT,
            returnActive = 0xFF3478F7.toInt(),
            returnActivePressed = 0xFF2C65D0.toInt(),
            onAccent = 0xFFFFFFFF.toInt(),
            destructive = 0xFFFF3B30.toInt(),
            t9LandscapeFirstCandidate = 0xFFE1E3E8.toInt(),
            t9LandscapePinyinSelected = DEFAULT_ACCENT,
            t9LandscapePinyinUnselected = 0xFF707A8C.toInt(),
            t9LandscapeVerticalDivider = 0xFF8C8C8C.toInt(),
            t9LandscapeHorizontalDivider = 0xFF8C8C8C.toInt(),
        )

        /** Measured from iPhone 16 Pro Max, iOS 18.7.8, dark mode. */
        val Dark = KeyboardTheme(
            isDark = true,
            background = 0xFF2B2B2B.toInt(),
            panelBackground = 0xFF363636.toInt(),
            emojiBackground = 0xFF2B2B2B.toInt(),
            key = 0xFF6B6B6B.toInt(),
            keyPressed = 0xFF464646.toInt(),
            modifier = 0xFF464646.toInt(),
            modifierPressed = 0xFF646567.toInt(),
            activeShift = 0xFFD4D4D4.toInt(),
            activeShiftIcon = 0xFF000000.toInt(),
            trackpadKeyAlpha = 0.60f,
            text = 0xFFFFFFFF.toInt(),
            emojiIcon = 0xFFFFFFFF.toInt(),
            disabledText = 0xFF8E8E93.toInt(),
            suggestionDivider = 0xFF404040.toInt(),
            panelDivider = 0xFF101010.toInt(),
            suggestionPressed = 0xFF737373.toInt(),
            candidateSelected = 0x52767680,
            pressOverlay = 0x1AFFFFFF,
            fullPageTabSelected = 0xFF454545.toInt(),
            shadow = 0xFF1A1A1A.toInt(),
            popupAmbientShadow = 0x24000000,
            popupContactShadow = 0x2E000000,
            popupKeyShadow = 0xFF181818.toInt(),
            accentSelected = DEFAULT_ACCENT,
            returnActive = 0xFF0A84FF.toInt(),
            returnActivePressed = 0xFF0A6FDB.toInt(),
            onAccent = 0xFFFFFFFF.toInt(),
            destructive = 0xFFFF453A.toInt(),
            t9LandscapeFirstCandidate = 0xFF3C3C41.toInt(),
            t9LandscapePinyinSelected = 0xFFFFFFFF.toInt(),
            t9LandscapePinyinUnselected = 0xFFC3C3C3.toInt(),
            t9LandscapeVerticalDivider = 0xFF202020.toInt(),
            t9LandscapeHorizontalDivider = 0xFF121213.toInt(),
        )
    }
}
