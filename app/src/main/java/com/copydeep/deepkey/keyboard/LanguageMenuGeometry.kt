package com.copydeep.deepkey.keyboard

import android.graphics.RectF
import com.copydeep.deepkey.keyboard.appearance.LanguageMenuAppearanceMetrics
import com.copydeep.deepkey.keyboard.style.KeyboardStyles
import kotlin.math.max
import kotlin.math.min

/**
 * Geometry for the globe long-press menu. The menu sits above the language key
 * with equal rows (Clipboard, Emoji, Hide from top to bottom).
 */
data class LanguageMenuPlacement(
    val left: Float,
    val top: Float,
    val width: Float,
    val rowHeight: Float,
    val rowCount: Int = LanguageMenuGeometry.ROW_COUNT,
) {
    val totalHeight: Float get() = rowHeight * rowCount

    /** Row index 0..rowCount-1, or -1 outside the card. */
    fun indexAt(y: Float): Int {
        if (rowCount <= 0 || rowHeight <= 0f) return -1
        if (y < top || y > top + totalHeight) return -1
        return ((y - top) / rowHeight).toInt().coerceIn(0, rowCount - 1)
    }
}

object LanguageMenuGeometry {

    const val ROW_COUNT = 3

    fun compute(
        keyRect: RectF,
        metrics: KeyboardMetrics,
        rowCount: Int = ROW_COUNT,
    ): LanguageMenuPlacement = compute(
        keyCenterX = keyRect.centerX(),
        keyTop = keyRect.top,
        contentLeftPx = metrics.contentLeftPx,
        contentWidthPx = metrics.contentWidthPx,
        menu = metrics.appearance.languageMenu,
        rowCount = rowCount,
    )

    fun compute(
        keyCenterX: Float,
        keyTop: Float,
        contentLeftPx: Float,
        contentWidthPx: Float,
        menu: LanguageMenuAppearanceMetrics,
        rowCount: Int = ROW_COUNT,
    ): LanguageMenuPlacement {
        val width = min(menu.widthPx, max(0f, contentWidthPx))
        val rowHeight = menu.rowHeightPx
        val maxLeft = contentLeftPx + max(0f, contentWidthPx - width)
        val left = (keyCenterX - width / 2f).coerceIn(contentLeftPx, maxLeft)
        // Allow the popup (isClippingEnabled = false) to extend above the top
        // of the IME window so compact landscape bar-off layouts never overlap
        // the globe key.
        val top = keyTop - rowHeight * rowCount - menu.gapPx
        return LanguageMenuPlacement(left, top, width, rowHeight, rowCount)
    }

    /** Convenience overload for unit tests without a full [KeyboardMetrics]. */
    fun compute(
        keyCenterX: Float,
        keyTop: Float,
        contentLeftPx: Float,
        contentWidthPx: Float,
        landscape: Boolean,
        rowCount: Int = ROW_COUNT,
    ): LanguageMenuPlacement {
        val style = KeyboardStyles.forLandscape(landscape)
        val safeContentWidth = max(contentWidthPx, 1f)
        val scaleX = safeContentWidth / style.layout.referenceWidth
        val visualPtPx = style.visualPtPx(scaleX, scaleX, safeContentWidth)
        val menu = style.appearance.resolve(visualPtPx).languageMenu
        return compute(keyCenterX, keyTop, contentLeftPx, contentWidthPx, menu, rowCount)
    }
}
