package com.copydeep.deepkey.keyboard.render

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.copydeep.deepkey.ime.clipboard.ClipboardTab
import com.copydeep.deepkey.keyboard.EmojiPageMetrics
import com.copydeep.deepkey.keyboard.KeyboardMetrics
import com.copydeep.deepkey.keyboard.KeyboardText
import com.copydeep.deepkey.keyboard.KeyboardTheme
import com.copydeep.deepkey.keyboard.appearance.KeyCapMetrics
import com.copydeep.deepkey.keyboard.appearance.KeyboardBackdrop
import com.copydeep.deepkey.keyboard.appearance.KeyIcons
import com.copydeep.deepkey.keyboard.appearance.KeyShapePaths
import com.copydeep.deepkey.keyboard.clipboard.ClipboardPageLayout
import com.copydeep.deepkey.keyboard.style.ClipboardPageSpec
import kotlin.math.max
import kotlin.math.min

/** Dynamic state needed to paint one clipboard page frame (mutated in place by KeyboardView). */
class ClipboardRenderState(
    var activeTab: ClipboardTab = ClipboardTab.RECENT,
    var dragOffsetPx: Float = 0f,
    var pressedIndex: Int = -1,
    var viewingText: String? = null,
    var viewerScrollPx: Float = 0f,
    var returnPressed: Boolean = false,
    var clearPressed: Boolean = false,
    var viewerPastePressed: Boolean = false,
    var emptyRecentLabel: String = "",
    var emptyFavoritesLabel: String = "",
    var confirmPrompt: String? = null,
    var confirmCancelLabel: String = "",
    var confirmActionLabel: String = "",
    var confirmPressedButton: Int = -1,
    var confirmTargetIndex: Int = -1,
    var confirmHighlightAll: Boolean = false,
)

/**
 * Canvas painter for the two-page full-page clipboard picker
 * ([ClipboardTab.FAVORITES] on the left, [ClipboardTab.RECENT] on the right)
 * plus the read-only full-text viewer card.
 */
class ClipboardPagePainter(private val paints: KeyboardPaints) {

    private val card = RectF()
    private val cardPath = Path()
    private val clip = RectF()
    private val viewerTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private var cachedViewerText: String? = null
    private var cachedViewerWidth = -1
    private var cachedViewerTextSize = -1f
    private var cachedViewerLayout: StaticLayout? = null

    fun draw(
        canvas: Canvas,
        keyboardMetrics: KeyboardMetrics,
        theme: KeyboardTheme,
        layout: ClipboardPageLayout,
        state: ClipboardRenderState,
        backgroundAlpha: Int = 255,
    ) {
        val metrics = keyboardMetrics.emojiPage
        val cap = keyboardMetrics.appearance.cap
        canvas.drawColor(KeyboardBackdrop.withAlpha(theme.emojiBackground, backgroundAlpha))
        val spec = layout.spec

        val viewingText = state.viewingText
        if (viewingText != null) {
            drawViewer(canvas, metrics, cap, theme, layout, spec, viewingText, state.viewerScrollPx)
            FullPageBottomBar.drawReturnIcon(canvas, paints, metrics, theme, pressed = state.returnPressed)
            KeyIcons.drawSendUp(
                canvas = canvas,
                centerX = metrics.deleteCenterXPx,
                centerY = metrics.controlCenterYPx,
                widthPx = metrics.sendUpIconWidthPx,
                heightPx = metrics.sendUpIconHeightPx,
                strokePx = metrics.sendUpIconStrokePx,
                pressed = state.viewerPastePressed,
                color = theme.emojiIcon,
                alpha = 255,
                path = paints.iconPath,
                paint = paints.icon,
            )
            return
        }

        clip.set(
            metrics.gridLeftPx,
            metrics.gridTopPx,
            metrics.gridLeftPx + metrics.gridWidthPx,
            metrics.gridTopPx + metrics.gridHeightPx,
        )
        val save = canvas.save()
        canvas.clipRect(clip)
        val activeTab = state.activeTab
        val activeIndex = layout.tabs.indexOf(activeTab).coerceAtLeast(0)
        val pageWidth = metrics.contentWidthPx
        for (pageIndex in layout.tabs.indices) {
            val offsetX = (pageIndex - activeIndex) * pageWidth + state.dragOffsetPx
            if (offsetX + metrics.gridLeftPx + metrics.gridWidthPx < clip.left ||
                offsetX + metrics.gridLeftPx > clip.right
            ) {
                continue
            }
            val tab = layout.tabs[pageIndex]
            val isActive = tab == activeTab
            drawGridPage(
                canvas = canvas,
                metrics = metrics,
                cap = cap,
                theme = theme,
                layout = layout,
                spec = spec,
                tab = tab,
                offsetX = offsetX,
                pressedIndex = if (isActive) state.pressedIndex else -1,
                deleteHighlightIndex = if (isActive) state.confirmTargetIndex else -1,
                deleteHighlightAll = isActive && state.confirmHighlightAll,
                emptyLabel = if (tab == ClipboardTab.FAVORITES) {
                    state.emptyFavoritesLabel
                } else {
                    state.emptyRecentLabel
                },
            )
        }
        canvas.restoreToCount(save)

        val confirmPrompt = state.confirmPrompt
        if (confirmPrompt != null) {
            drawConfirmBar(
                canvas = canvas,
                metrics = metrics,
                layout = layout,
                theme = theme,
                prompt = confirmPrompt,
                cancelLabel = state.confirmCancelLabel,
                confirmLabel = state.confirmActionLabel,
                pressedButton = state.confirmPressedButton,
            )
            return
        }

        FullPageBottomBar.drawReturnIcon(canvas, paints, metrics, theme, pressed = state.returnPressed)
        drawTabs(canvas, metrics, theme, layout, activeTab)
        val clearEnabled = layout.hasItems(activeTab)
        KeyIcons.drawTrash(
            canvas = canvas,
            centerX = metrics.deleteCenterXPx,
            centerY = metrics.controlCenterYPx,
            widthPx = metrics.trashIconWidthPx,
            heightPx = metrics.trashIconHeightPx,
            strokePx = metrics.trashIconStrokePx,
            pressed = clearEnabled && state.clearPressed,
            color = if (clearEnabled) theme.emojiIcon else theme.returnDisabledText,
            alpha = 255,
            path = paints.iconPath,
            paint = paints.icon,
        )
    }

    private fun drawConfirmBar(
        canvas: Canvas,
        metrics: EmojiPageMetrics,
        layout: ClipboardPageLayout,
        theme: KeyboardTheme,
        prompt: String,
        cancelLabel: String,
        confirmLabel: String,
        pressedButton: Int,
    ) {
        val cy = metrics.controlCenterYPx
        val barLeft = layout.confirmBarLeftPx
        val barRight = layout.confirmBarRightPx
        val barWidth = max(1f, barRight - barLeft)
        val baseSize = metrics.labelFontSizePx
        val maxSideW = barWidth * MAX_CONFIRM_SIDE_RATIO

        paints.text.typeface = paints.typefaceFunction
        var sideSize = baseSize
        if (cancelLabel.isNotEmpty()) {
            sideSize = min(
                sideSize,
                KeyboardText.fitTextSize(paints.text, cancelLabel, baseSize, maxSideW, MIN_CONFIRM_FIT_SCALE),
            )
        }
        if (confirmLabel.isNotEmpty()) {
            sideSize = min(
                sideSize,
                KeyboardText.fitTextSize(paints.text, confirmLabel, baseSize, maxSideW, MIN_CONFIRM_FIT_SCALE),
            )
        }

        val cancelW = if (cancelLabel.isNotEmpty()) {
            FullPageBottomBar.drawEdgeAlignedLabel(
                canvas = canvas,
                paints = paints,
                label = cancelLabel,
                edgeX = barLeft,
                centerY = cy,
                textSizePx = sideSize,
                color = theme.text,
                alignRight = false,
                pressed = pressedButton == ClipboardPageLayout.CONFIRM_BUTTON_CANCEL,
            )
        } else {
            0f
        }
        val confirmW = if (confirmLabel.isNotEmpty()) {
            FullPageBottomBar.drawEdgeAlignedLabel(
                canvas = canvas,
                paints = paints,
                label = confirmLabel,
                edgeX = barRight,
                centerY = cy,
                textSizePx = sideSize,
                color = theme.destructive,
                alignRight = true,
                pressed = pressedButton == ClipboardPageLayout.CONFIRM_BUTTON_CONFIRM,
            )
        } else {
            0f
        }
        if (prompt.isNotEmpty()) {
            val gap = layout.spec.confirmGapPt * metrics.scale
            val innerLeft = barLeft + cancelW + gap
            val innerRight = barRight - confirmW - gap
            val barCenterX = (barLeft + barRight) / 2f
            val symmetricW = 2f * min(barCenterX - innerLeft, innerRight - barCenterX)
            val totalInnerW = max(1f, innerRight - innerLeft)
            paints.text.typeface = paints.typefaceFunction
            paints.text.textSize = baseSize
            val promptNaturalW = paints.text.measureText(prompt)
            val useSymmetricCenter = promptNaturalW <= symmetricW || symmetricW >= totalInnerW * 0.85f
            val centerX = if (useSymmetricCenter) barCenterX else (innerLeft + innerRight) / 2f
            val availableW = max(1f, if (useSymmetricCenter) symmetricW else totalInnerW)
            val fitted = KeyboardText.fitTextSize(
                paints.text,
                prompt,
                baseSize,
                availableW,
                MIN_CONFIRM_FIT_SCALE,
            )
            FullPageBottomBar.drawControlLabel(
                canvas = canvas,
                paints = paints,
                label = prompt,
                centerX = centerX,
                centerY = cy,
                textSizePx = fitted,
                color = theme.emojiIcon,
            )
        }
    }

    /** Exact vertical scroll range for [text] inside the full-text viewer card. */
    fun viewerMaxScrollPx(
        text: String,
        metrics: EmojiPageMetrics,
        layout: ClipboardPageLayout,
    ): Float {
        val spec = layout.spec
        val bounds = layout.viewerCardBounds()
        val padX = spec.viewerPaddingXPt * metrics.scale
        val padY = spec.viewerPaddingYPt * metrics.scale
        val innerW = max(1, (bounds.width - padX * 2f).toInt())
        val innerH = max(0f, bounds.height - padY * 2f)
        val textLayout = ensureViewerLayout(text, innerW, metrics.labelFontSizePx)
        return max(0f, textLayout.height - innerH)
    }

    private fun drawGridPage(
        canvas: Canvas,
        metrics: EmojiPageMetrics,
        cap: KeyCapMetrics,
        theme: KeyboardTheme,
        layout: ClipboardPageLayout,
        spec: ClipboardPageSpec,
        tab: ClipboardTab,
        offsetX: Float,
        pressedIndex: Int,
        deleteHighlightIndex: Int,
        deleteHighlightAll: Boolean,
        emptyLabel: String,
    ) {
        val items = layout.itemsFor(tab)
        if (items.isEmpty()) {
            FullPageBottomBar.drawControlLabel(
                canvas = canvas,
                paints = paints,
                label = emptyLabel,
                centerX = offsetX + metrics.gridLeftPx + metrics.gridWidthPx / 2f,
                centerY = metrics.gridTopPx + metrics.gridHeightPx / 2f,
                textSizePx = metrics.labelFontSizePx,
                color = theme.returnDisabledText,
            )
            return
        }
        val isFavorites = tab == ClipboardTab.FAVORITES
        for (index in items.indices) {
            val bounds = layout.cellBounds(tab, index) ?: continue
            card.set(bounds.left + offsetX, bounds.top, bounds.right + offsetX, bounds.bottom)
            drawCardShell(canvas, card, cap, index == pressedIndex, theme)
            if (deleteHighlightAll || index == deleteHighlightIndex) {
                paints.icon.style = Paint.Style.STROKE
                paints.icon.strokeWidth = max(1f, DELETE_RING_STROKE_PT * metrics.scale)
                paints.icon.color = theme.destructive
                paints.icon.alpha = DELETE_RING_ALPHA
                canvas.drawPath(cardPath, paints.icon)
                paints.icon.alpha = 255
            }
            drawEntryText(canvas, layout.displayText(tab, index), card, metrics, spec, theme, isFavorites)
            if (isFavorites) drawFavoriteStar(canvas, card, metrics, spec, theme)
        }
    }

    private fun drawViewer(
        canvas: Canvas,
        metrics: EmojiPageMetrics,
        cap: KeyCapMetrics,
        theme: KeyboardTheme,
        layout: ClipboardPageLayout,
        spec: ClipboardPageSpec,
        text: String,
        scrollPx: Float,
    ) {
        val bounds = layout.viewerCardBounds()
        card.set(bounds.left, bounds.top, bounds.right, bounds.bottom)
        drawCardShell(canvas, card, cap, pressed = false, theme = theme)

        val padX = spec.viewerPaddingXPt * metrics.scale
        val padY = spec.viewerPaddingYPt * metrics.scale
        val innerW = max(1, (card.width() - padX * 2f).toInt())
        val innerH = max(1f, card.height() - padY * 2f)
        val textLayout = ensureViewerLayout(text, innerW, metrics.labelFontSizePx)
        viewerTextPaint.color = theme.text
        val maxScroll = max(0f, textLayout.height - innerH)
        val clampedScroll = scrollPx.coerceIn(0f, maxScroll)

        canvas.save()
        canvas.clipRect(
            card.left + padX,
            card.top + padY,
            card.right - padX,
            card.bottom - padY,
        )
        canvas.translate(card.left + padX, card.top + padY - clampedScroll)
        textLayout.draw(canvas)
        canvas.restore()

        if (maxScroll > 0f && textLayout.height > 0) {
            val barW = max(2f, 2.5f * metrics.scale)
            val barMargin = max(3f, 4f * metrics.scale)
            val trackTop = card.top + padY
            val trackH = innerH
            val thumbH = max(16f * metrics.scale, trackH * (innerH / textLayout.height))
            val thumbTravel = max(0f, trackH - thumbH)
            val thumbTop = trackTop + thumbTravel * (clampedScroll / maxScroll)
            paints.fill.color = theme.returnDisabledText
            paints.fill.alpha = 140
            paints.fill.style = Paint.Style.FILL
            paints.iconRect.set(
                card.right - barMargin - barW,
                thumbTop,
                card.right - barMargin,
                min(trackTop + trackH, thumbTop + thumbH),
            )
            canvas.drawRoundRect(paints.iconRect, barW / 2f, barW / 2f, paints.fill)
            paints.fill.alpha = 255
        }
    }

    private fun ensureViewerLayout(text: String, widthPx: Int, textSizePx: Float): StaticLayout {
        val existing = cachedViewerLayout
        if (existing != null &&
            cachedViewerText == text &&
            cachedViewerWidth == widthPx &&
            cachedViewerTextSize == textSizePx
        ) {
            return existing
        }
        viewerTextPaint.typeface = paints.typefaceCandidate
        viewerTextPaint.textSize = textSizePx
        val built = StaticLayout.Builder
            .obtain(text, 0, text.length, viewerTextPaint, widthPx)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(0f, 1.22f)
            .setIncludePad(false)
            .build()
        cachedViewerText = text
        cachedViewerWidth = widthPx
        cachedViewerTextSize = textSizePx
        cachedViewerLayout = built
        return built
    }

    private fun drawCardShell(
        canvas: Canvas,
        rect: RectF,
        cap: KeyCapMetrics,
        pressed: Boolean,
        theme: KeyboardTheme,
    ) {
        if (cap.shadowOffsetPx > 0f) {
            paints.shadowRect.set(rect)
            paints.shadowRect.offset(0f, cap.shadowOffsetPx)
            KeyShapePaths.buildSquircleRect(
                path = cardPath,
                rect = paints.shadowRect,
                cornerExtent = cap.cornerExtentPx,
                control = cap.cornerControl,
            )
            paints.shadow.color = theme.shadow
            paints.shadow.alpha = Color.alpha(theme.shadow)
            canvas.drawPath(cardPath, paints.shadow)
        }
        paints.fill.color = if (pressed) theme.keyPressed else theme.key
        paints.fill.style = Paint.Style.FILL
        KeyShapePaths.buildSquircleRect(
            path = cardPath,
            rect = rect,
            cornerExtent = cap.cornerExtentPx,
            control = cap.cornerControl,
        )
        canvas.drawPath(cardPath, paints.fill)
    }

    private fun drawEntryText(
        canvas: Canvas,
        text: String,
        bounds: RectF,
        metrics: EmojiPageMetrics,
        spec: ClipboardPageSpec,
        theme: KeyboardTheme,
        hasStarBadge: Boolean,
    ) {
        if (text.isEmpty()) return
        val padding = spec.cardTextPaddingPt * metrics.scale
        val badgeReserve = if (hasStarBadge) spec.starReservePt * metrics.scale else 0f
        val available = bounds.width() - padding * 2f - badgeReserve
        if (available <= 0f) return

        paints.text.typeface = paints.typefaceCandidate
        paints.text.textSize = metrics.labelFontSizePx
        paints.text.color = theme.text
        paints.text.alpha = 255
        val shown = KeyboardText.ellipsize(paints.text, text, available)
        if (shown.isEmpty()) return
        val width = paints.text.measureText(shown)
        val fm = paints.fontMetrics
        paints.text.getFontMetrics(fm)
        val baseline = bounds.centerY() - (fm.ascent + fm.descent) / 2f
        canvas.save()
        canvas.clipRect(
            bounds.left + padding,
            bounds.top,
            bounds.right - padding - badgeReserve,
            bounds.bottom,
        )
        canvas.drawText(shown, bounds.left + padding + width / 2f, baseline, paints.text)
        canvas.restore()
    }

    private fun drawFavoriteStar(
        canvas: Canvas,
        bounds: RectF,
        metrics: EmojiPageMetrics,
        spec: ClipboardPageSpec,
        theme: KeyboardTheme,
    ) {
        val scale = metrics.scale
        val inset = spec.starInsetPt * scale
        KeyIcons.drawStar(
            canvas = canvas,
            centerX = bounds.right - inset,
            centerY = bounds.top + inset,
            sizePx = spec.starSizePt * scale,
            strokePx = spec.starStrokePt * scale,
            filled = true,
            color = theme.emojiIcon,
            alpha = 210,
            path = paints.iconPath,
            paint = paints.icon,
        )
    }

    private fun drawTabs(
        canvas: Canvas,
        metrics: EmojiPageMetrics,
        theme: KeyboardTheme,
        layout: ClipboardPageLayout,
        activeTab: ClipboardTab,
    ) {
        val cy = metrics.controlCenterYPx
        for (index in layout.tabs.indices) {
            val tab = layout.tabs[index]
            val cx = layout.tabCenterX(index)
            val selected = tab == activeTab
            if (selected) {
                FullPageBottomBar.drawTabSelectionCircle(canvas, paints, metrics, theme, cx)
            }
            val color = if (selected) theme.text else theme.emojiIcon
            when (tab) {
                ClipboardTab.FAVORITES -> KeyIcons.drawStar(
                    canvas = canvas,
                    centerX = cx,
                    centerY = cy,
                    sizePx = metrics.categoryIconSizePx,
                    strokePx = metrics.categoryIconStrokePx,
                    filled = false,
                    color = color,
                    alpha = 255,
                    path = paints.iconPath,
                    paint = paints.icon,
                )
                ClipboardTab.RECENT -> KeyIcons.drawClipboard(
                    canvas = canvas,
                    centerX = cx,
                    centerY = cy,
                    sizePx = metrics.categoryIconSizePx,
                    strokePx = metrics.categoryIconStrokePx,
                    color = color,
                    alpha = 255,
                    rect = paints.iconRect,
                    paint = paints.icon,
                )
            }
        }
    }

    private companion object {
        const val DELETE_RING_STROKE_PT = 1.25f
        const val DELETE_RING_ALPHA = 185
        const val MAX_CONFIRM_SIDE_RATIO = 0.30f
        const val MIN_CONFIRM_FIT_SCALE = 0.70f
    }
}
