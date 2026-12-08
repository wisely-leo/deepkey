package com.copydeep.deepkey.keyboard

import android.content.Context
import android.graphics.Canvas
import android.view.View
import com.copydeep.deepkey.keyboard.appearance.FloatingMenuPainter
import com.copydeep.deepkey.keyboard.clipboard.ClipboardPageLayout
import com.copydeep.deepkey.keyboard.layout.CellBounds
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
            areaLeftPx: Float = metrics.emojiPage.gridLeftPx +
                ClipboardPageLayout.defaultCardInsetXPx(metrics.emojiPage),
            areaRightPx: Float = metrics.emojiPage.gridLeftPx + metrics.emojiPage.gridWidthPx -
                ClipboardPageLayout.defaultCardInsetXPx(metrics.emojiPage),
        ): ClipboardMenuPlacement {
            val count = max(1, itemCount)
            val menu = metrics.appearance.clipboardMenu
            val emoji = metrics.emojiPage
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
            val maxTop = max(0f, emoji.totalHeightPx - height)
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

private class ClipboardMenuView(context: Context) : View(context) {
    private val painter = FloatingMenuPainter()
    private val labelAt: (Int) -> String = { items[it].label }
    private val enabledAt: (Int) -> Boolean = { items[it].enabled }
    private val destructiveAt: (Int) -> Boolean = { items[it].destructive }
    private var placement: ClipboardMenuPlacement? = null
    private var frame: OverlayWindowFrame? = null
    private var theme: KeyboardTheme = KeyboardTheme.Light
    private var metrics: KeyboardMetrics? = null
    private var items: List<ClipboardMenuItem> = emptyList()
    private var selected = -1

    fun configure(
        placement: ClipboardMenuPlacement,
        frame: OverlayWindowFrame,
        theme: KeyboardTheme,
        metrics: KeyboardMetrics,
        items: List<ClipboardMenuItem>,
        selected: Int,
    ) {
        this.placement = placement
        this.frame = frame
        this.theme = theme
        this.metrics = metrics
        this.items = items
        this.selected = selected
        requestLayout()
        invalidate()
    }

    fun updateSelection(selected: Int) {
        if (this.selected == selected) return
        this.selected = selected
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val current = frame
        setMeasuredDimension(current?.windowWidth ?: 0, current?.windowHeight ?: 0)
    }

    override fun onDraw(canvas: Canvas) {
        val currentPlacement = placement ?: return
        val currentFrame = frame ?: return
        val currentMetrics = metrics ?: return
        canvas.save()
        canvas.translate(currentFrame.drawOffsetX, currentFrame.drawOffsetY)
        painter.draw(
            canvas = canvas,
            width = currentPlacement.width,
            height = currentPlacement.height,
            axis = FloatingMenuPainter.Axis.HORIZONTAL,
            count = items.size,
            selected = selected,
            theme = theme,
            appearance = currentMetrics.appearance,
            fontSizePx = currentMetrics.appearance.clipboardMenu.fontSizePx,
            dividerInsetPx = currentPlacement.height * 0.22f,
            labelAt = labelAt,
            enabledAt = enabledAt,
            destructiveAt = destructiveAt,
        )
        canvas.restore()
    }
}

/**
 * Non-touchable [OverlayPopupWindow] wrapper for the horizontal clipboard card
 * context menu; [ClipboardPageController] owns all touch routing and selection.
 */
internal class ClipboardMenuPopup(host: View) {

    private val contentView = ClipboardMenuView(host.context)
    private val overlay = OverlayPopupWindow(host, contentView, TAG)
    private var placement: ClipboardMenuPlacement? = null

    val isShowing: Boolean get() = placement != null && overlay.isShowing

    fun show(
        cardBounds: CellBounds,
        row: Int,
        metrics: KeyboardMetrics,
        theme: KeyboardTheme,
        items: List<ClipboardMenuItem>,
        areaLeftPx: Float = metrics.emojiPage.gridLeftPx +
            ClipboardPageLayout.defaultCardInsetXPx(metrics.emojiPage),
        areaRightPx: Float = metrics.emojiPage.gridLeftPx + metrics.emojiPage.gridWidthPx -
            ClipboardPageLayout.defaultCardInsetXPx(metrics.emojiPage),
    ): ClipboardMenuPlacement {
        val resolved = ClipboardMenuPlacement.compute(
            cardBounds = cardBounds,
            row = row,
            metrics = metrics,
            itemCount = items.size,
            areaLeftPx = areaLeftPx,
            areaRightPx = areaRightPx,
        )
        placement = resolved
        val frame = OverlayPopupWindow.computeFrame(
            contentLeft = resolved.left,
            contentTop = resolved.top,
            contentWidth = resolved.width,
            contentHeight = resolved.height,
            paddingPx = metrics.appearance.elevation.shadowPaddingPx,
        )
        contentView.configure(
            placement = resolved,
            frame = frame,
            theme = theme,
            metrics = metrics,
            items = items,
            selected = -1,
        )
        overlay.show(frame)
        return resolved
    }

    fun updateSelection(selected: Int) {
        contentView.updateSelection(selected)
    }

    fun indexAt(x: Float, y: Float): Int = placement?.indexAt(x, y) ?: -1

    fun contains(x: Float, y: Float): Boolean = placement?.contains(x, y) == true

    fun dismiss() {
        placement = null
        overlay.dismiss()
    }

    private companion object {
        const val TAG = "ClipboardMenuPopup"
    }
}
