package com.copydeep.deepkey.keyboard

import android.content.Context
import android.content.res.Configuration

data class KeyboardTheme(
    val isDark: Boolean,
    val background: Int,
    val key: Int,
    val keyPressed: Int,
    val modifier: Int,
    val modifierPressed: Int,
    val activeShift: Int,
    val activeShiftIcon: Int,
    /** Key cap opacity blended over [background] while space trackpad is active. */
    val trackpadKeyAlpha: Float,
    val text: Int,
    val shadow: Int,
    val suggestionDivider: Int,
    val panelDivider: Int,
    val panelBackground: Int,
    val suggestionPressed: Int,
    val candidateSelected: Int,
    val popupBackground: Int,
    val calloutTop: Int,
    /** Wide soft ambient drop shadow behind floating popups (callouts, accent bars, globe menu). */
    val popupAmbientShadow: Int,
    /** Tight contact rim shadow around floating popups (separates white surfaces on white pages). */
    val popupContactShadow: Int,
    /** Crisp 1pt shadow strip directly underneath an anchored popup's key cell. */
    val popupKeyShadow: Int,
    val popupText: Int,
    val accentSelected: Int,
    val accentSelectedText: Int,
    val returnActive: Int,
    val returnActivePressed: Int,
    val returnActiveText: Int,
    val returnDisabledText: Int,
    /** Emoji page is lighter than the keyboard in light mode. */
    val emojiBackground: Int,
    val emojiPressed: Int,
    val emojiIcon: Int,
    /** Selected circular backdrop for full-page bottom-bar tabs (emoji categories & clipboard tabs). */
    val fullPageTabSelected: Int,
    /** iOS destructive action red (delete menu item, inline delete confirmation, target ring). */
    val destructive: Int,
) {
    companion object {
        fun from(context: Context): KeyboardTheme {
            val night = (context.resources.configuration.uiMode and
                Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
            return if (night) Dark else Light
        }

        /** Measured from iPhone 16 Pro Max, iOS 18.7.8, light mode. */
        val Light = KeyboardTheme(
            isDark = false,
            background = 0xFFD0D3D9.toInt(),
            key = 0xFFFFFFFF.toInt(),
            keyPressed = 0xFFAAB0BB.toInt(),
            modifier = 0xFFAAB0BB.toInt(),
            modifierPressed = 0xFFFFFFFF.toInt(),
            activeShift = 0xFFFFFFFF.toInt(),
            activeShiftIcon = 0xFF000000.toInt(),
            trackpadKeyAlpha = 0.50f,
            text = 0xFF000000.toInt(),
            shadow = 0xFF87898D.toInt(),
            suggestionDivider = 0xFFBBBEC3.toInt(),
            panelDivider = 0xFF8C8C8C.toInt(),
            panelBackground = 0xFFD0D3D9.toInt(),
            suggestionPressed = 0x14000000,
            candidateSelected = 0xFFF7F7F7.toInt(),
            popupBackground = 0xFFFFFFFF.toInt(),
            calloutTop = 0xFFFFFFFF.toInt(),
            popupAmbientShadow = 0x24000000,
            popupContactShadow = 0x48000000,
            popupKeyShadow = 0xFF787A7D.toInt(),
            popupText = 0xFF000000.toInt(),
            accentSelected = 0xFF007AFF.toInt(),
            accentSelectedText = 0xFFFFFFFF.toInt(),
            returnActive = 0xFF3478F7.toInt(),
            returnActivePressed = 0xFF2C65D0.toInt(),
            returnActiveText = 0xFFFFFFFF.toInt(),
            returnDisabledText = 0xFF8E8E93.toInt(),
            emojiBackground = 0xFFEAECEF.toInt(),
            emojiPressed = 0x14000000,
            emojiIcon = 0xFF51555B.toInt(),
            fullPageTabSelected = 0xFFD5D8DF.toInt(),
            destructive = 0xFFFF3B30.toInt(),
        )

        /** Measured from iPhone 16 Pro Max, iOS 18.7.8, dark mode. */
        val Dark = KeyboardTheme(
            isDark = true,
            background = 0xFF2B2B2B.toInt(),
            key = 0xFF6B6B6B.toInt(),
            keyPressed = 0xFF464646.toInt(),
            modifier = 0xFF464646.toInt(),
            modifierPressed = 0xFF646567.toInt(),
            activeShift = 0xFFD4D4D4.toInt(),
            activeShiftIcon = 0xFF000000.toInt(),
            trackpadKeyAlpha = 0.60f,
            text = 0xFFFFFFFF.toInt(),
            shadow = 0xFF1A1A1A.toInt(),
            suggestionDivider = 0xFF404040.toInt(),
            panelDivider = 0xFF101010.toInt(),
            panelBackground = 0xFF2B2B2B.toInt(),
            suggestionPressed = 0x1AFFFFFF,
            candidateSelected = 0xFF434343.toInt(),
            popupBackground = 0xFF6B6B6B.toInt(),
            calloutTop = 0xFF6B6B6B.toInt(),
            popupAmbientShadow = 0x24000000,
            popupContactShadow = 0x2E000000,
            popupKeyShadow = 0xFF181818.toInt(),
            popupText = 0xFFFFFFFF.toInt(),
            accentSelected = 0xFF007AFF.toInt(),
            accentSelectedText = 0xFFFFFFFF.toInt(),
            returnActive = 0xFF0A84FF.toInt(),
            returnActivePressed = 0xFF0A6FDB.toInt(),
            returnActiveText = 0xFFFFFFFF.toInt(),
            returnDisabledText = 0xFF8E8E93.toInt(),
            emojiBackground = 0xFF2B2B2B.toInt(),
            emojiPressed = 0x1AFFFFFF,
            emojiIcon = 0xFFFFFFFF.toInt(),
            fullPageTabSelected = 0xFF454545.toInt(),
            destructive = 0xFFFF453A.toInt(),
        )
    }
}
