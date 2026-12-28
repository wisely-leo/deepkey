package com.copydeep.deepkey.keyboard.clipboard

import com.copydeep.deepkey.keyboard.KeyboardMetrics
import com.copydeep.deepkey.keyboard.overlay.OverlayRenderer
import com.copydeep.deepkey.keyboard.overlay.SharedOverlayHost
import com.copydeep.deepkey.keyboard.popup.FloatingMenuPainter
import com.copydeep.deepkey.keyboard.theme.CellBounds
import com.copydeep.deepkey.keyboard.theme.KeyboardTheme
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/** Actions offered inside the horizontal long-press menu on a clipboard card. */
enum class ClipboardMenuAction {
    VIEW,
    FAVORITE,
    MOVE_PREV,
    MOVE_NEXT,
    DELETE,
}

/** One button cell inside the horizontal clipboard context menu. */
data class ClipboardMenuItem(
    val action: ClipboardMenuAction,
    val label: String,
    val enabled: Boolean = true,
    val destructive: Boolean = false,
)

/** Resolved keyboard-view coordinates of the horizontal clipboard context menu. */
data class ClipboardMenuPlacement(
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float,
    val itemWidth: Float,
    val itemCount: Int,
) {
    fun contains(x: Float, y: Float): Boolean =
        x >= left && x <= left + width && y >= top && y <= top + height

    fun indexAt(x: Float, y: Float): Int {
        if (itemCount <= 0 || itemWidth <= 0f || !contains(x, y)) return -1
        return floor((x - left) / itemWidth).toInt().coerceIn(0, itemCount - 1)
    }

    companion object {
        /**
         * Places the menu below row-0 cards and above row-1/2 cards so it never
         * obscures the host editor above the keyboard or the long-pressed card.
         * Horizontal clamping aligns directly with the outer 2x3 card borders
         * ([areaLeftPx]..[areaRightPx]).
         */
        fun compute(
            cardBounds: CellBounds,
            row: Int,
            metrics: KeyboardMetrics,
            itemCount: Int,
            areaLeftPx: Float = metrics.fullPage.gridLeftPx +
                ClipboardPageLayout.defaultCardInsetXPx(metrics.fullPage),
            areaRightPx: Float = metrics.fullPage.gridLeftPx + metrics.fullPage.gridWidthPx -
                ClipboardPageLayout.defaultCardInsetXPx(metrics.fullPage),
        ): ClipboardMenuPlacement {
            val count = max(1, itemCount)
            val menu = metrics.appearance.clipboardMenu
            val emoji = metrics.fullPage
            val desiredItemW = menu.itemWidthPx
            val height = menu.heightPx
            val gap = menu.gapPx

            val maxWidth = max(1f, areaRightPx - areaLeftPx)
            val width = min(count * desiredItemW, maxWidth)
            val itemWidth = width / count

            val left = (cardBounds.centerX - width / 2f)
                .coerceIn(areaLeftPx, max(areaLeftPx, areaRightPx - width))
            val rawTop = if (row == 0) {
                cardBounds.bottom + gap
            } else {
                cardBounds.top - gap - height
            }
            // Keep the context menu above the background-only navigation-bar strip.
            val bodyHeightPx = (emoji.totalHeightPx - emoji.bottomExtensionPx).coerceAtLeast(0)
            val maxTop = max(0f, bodyHeightPx - height)
            val top = rawTop.coerceIn(0f, maxTop)
            return ClipboardMenuPlacement(
                left = left,
                top = top,
                width = width,
                height = height,
                itemWidth = itemWidth,
                itemCount = count,
            )
        }
    }
}

/**
 * Horizontal clipboard card context menu rendered inside the host's
 * [SharedOverlayHost] (zero extra `PopupWindow` or `View`);
 * [ClipboardPageController] owns all touch routing and selection.
 */
internal class ClipboardMenuPopup(
    private val overlayHost: SharedOverlayHost,
) {
    private val painter = FloatingMenuPainter()
    private val labelAt: (Int) -> String = { items[it].label }
    private val enabledAt: (Int) -> Boolean = { items[it].enabled }
    private val destructiveAt: (Int) -> Boolean = { items[it].destructive }

    private var placement: ClipboardMenuPlacement? = null
    private var theme: KeyboardTheme = KeyboardTheme.Light
    private var metrics: KeyboardMetrics? = null
    private var items: List<ClipboardMenuItem> = emptyList()
    private var selected = -1

    private val renderer = OverlayRenderer { canvas, frame, sharedShadows ->
        val currentPlacement = placement ?: return@OverlayRenderer
        val currentMetrics = metrics ?: return@OverlayRenderer
        canvas.save()
        canvas.translate(frame.drawOffsetX, frame.drawOffsetY)
        painter.draw(
            canvas = canvas,
            width = currentPlacement.width,
            height = currentPlacement.height,
            axis = FloatingMenuPainter.Axis.HORIZONTAL,
            count = items.size,
            selected = selected,
            theme = theme,
            appearance = currentMetrics.appearance,
            shadows = sharedShadows,
            fontSizePx = currentMetrics.appearance.clipboardMenu.fontSizePx,
            dividerInsetPx = currentPlacement.height * currentMetrics.appearance.clipboardMenu.dividerInsetRatio,
            labelAt = labelAt,
            enabledAt = enabledAt,
            destructiveAt = destructiveAt,
        )
        canvas.restore()
    }

    val isShowing: Boolean
        get() = overlayHost.isShowing && overlayHost.activeOwner === this

    fun show(
        cardBounds: CellBounds,
        row: Int,
        metrics: KeyboardMetrics,
        theme: KeyboardTheme,
        items: List<ClipboardMenuItem>,
        areaLeftPx: Float = metrics.fullPage.gridLeftPx +
            ClipboardPageLayout.defaultCardInsetXPx(metrics.fullPage),
        areaRightPx: Float = metrics.fullPage.gridLeftPx + metrics.fullPage.gridWidthPx -
            ClipboardPageLayout.defaultCardInsetXPx(metrics.fullPage),
        onPreempted: (() -> Unit)? = null,
    ): Boolean {
        val resolved = ClipboardMenuPlacement.compute(
            cardBounds = cardBounds,
            row = row,
            metrics = metrics,
            itemCount = items.size,
            areaLeftPx = areaLeftPx,
            areaRightPx = areaRightPx,
        )
        placement = resolved
        this.metrics = metrics
        this.theme = theme
        this.items = items
        this.selected = -1
        val shown = overlayHost.show(
            owner = this,
            contentLeft = resolved.left,
            contentTop = resolved.top,
            contentRight = resolved.left + resolved.width,
            contentBottom = resolved.top + resolved.height,
            paddingPx = metrics.appearance.elevation.shadowPaddingPx,
            renderer = renderer,
            onPreempted = {
                clearStateWithoutDismissingWindow()
                onPreempted?.invoke()
            },
        )
        if (overlayHost.isHostAttached && !shown) {
            clearStateWithoutDismissingWindow()
            return false
        }
        return true
    }

    fun updateSelection(selected: Int) {
        if (this.selected == selected) return
        this.selected = selected
        overlayHost.invalidate(this)
    }

    fun indexAt(x: Float, y: Float): Int = placement?.indexAt(x, y) ?: -1

    fun contains(x: Float, y: Float): Boolean = placement?.contains(x, y) == true

    fun clearStateWithoutDismissingWindow() {
        placement = null
    }

    fun dismiss() {
        clearStateWithoutDismissingWindow()
        overlayHost.dismiss(this)
    }
}
