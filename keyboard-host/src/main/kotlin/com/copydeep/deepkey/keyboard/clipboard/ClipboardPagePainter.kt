package com.copydeep.deepkey.keyboard.clipboard

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.copydeep.deepkey.core.model.ClipboardTab
import com.copydeep.deepkey.keyboard.KeyboardMetrics
import com.copydeep.deepkey.keyboard.core.FullPageMetrics
import com.copydeep.deepkey.keyboard.core.FullPageBottomBar
import com.copydeep.deepkey.keyboard.style.ClipboardPageSpec
import com.copydeep.deepkey.keyboard.theme.KeyCapMetrics
import com.copydeep.deepkey.keyboard.theme.KeyIcons
import com.copydeep.deepkey.keyboard.theme.KeyboardBackdrop
import com.copydeep.deepkey.keyboard.theme.KeyboardPaints
import com.copydeep.deepkey.keyboard.theme.KeyboardText
import com.copydeep.deepkey.keyboard.theme.KeyboardTheme
import kotlin.math.max
import kotlin.math.min

/** Dynamic state needed to paint one clipboard page frame (mutated in place by KeyboardView). */
internal class ClipboardRenderState(
    var activeTab: ClipboardTab = ClipboardTab.RECENT,
    var dragOffsetPx: Float = 0f,
    var gridScrollFavoritesPx: Float = 0f,
    var gridScrollRecentPx: Float = 0f,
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
internal class ClipboardPagePainter(private val paints: KeyboardPaints) {

    private val card = RectF()
    private val clip = RectF()
    private val viewerTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private var cachedViewerText: String? = null
    private var cachedViewerWidth = -1
    private var cachedViewerTextSize = -1f
    private var cachedViewerLineSpacing = -1f
    private var cachedViewerLayout: StaticLayout? = null

    private var cachedPreviewLayout: ClipboardPageLayout? = null
    private var cachedPreviewTextSize = -1f
    private val recentPreviews = arrayOfNulls<String>(ClipboardPageLayout.MAX_ENTRIES)
    private val favoritePreviews = arrayOfNulls<String>(ClipboardPageLayout.MAX_FAVORITES)

    /** Releases cached plaintext previews and full-text viewer layouts on delete/clear/close. */
    fun clearCaches() {
        cachedViewerText = null
        cachedViewerWidth = -1
        cachedViewerTextSize = -1f
        cachedViewerLineSpacing = -1f
        cachedViewerLayout = null
        cachedPreviewLayout = null
        cachedPreviewTextSize = -1f
        recentPreviews.fill(null)
        favoritePreviews.fill(null)
    }

    fun draw(
        canvas: Canvas,
        keyboardMetrics: KeyboardMetrics,
        theme: KeyboardTheme,
        layout: ClipboardPageLayout,
        state: ClipboardRenderState,
        backgroundAlpha: Int = 255,
    ) {
        val metrics = keyboardMetrics.fullPage
        val cap = keyboardMetrics.appearance.cap
        canvas.drawColor(KeyboardBackdrop.withAlpha(theme.emojiBackground, backgroundAlpha))
        val spec = layout.spec

        val viewingText = state.viewingText
        if (viewingText != null) {
            drawViewer(canvas, metrics, cap, theme, layout, spec, viewingText, state.viewerScrollPx)
            FullPageBottomBar.drawReturnIcon(canvas, paints, metrics, theme, pressed = state.returnPressed)
            KeyIcons.drawSendUp(
                canvas = canvas,
                centerX = metrics.rightControlCenterXPx,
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
        val pageWidth = metrics.gridWidthPx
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
                scrollPx = if (tab == ClipboardTab.FAVORITES) {
                    state.gridScrollFavoritesPx
                } else {
                    state.gridScrollRecentPx
                },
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
        drawGridScrollbar(
            canvas = canvas,
            metrics = metrics,
            theme = theme,
            layout = layout,
            spec = spec,
            tab = activeTab,
            scrollPx = if (activeTab == ClipboardTab.FAVORITES) {
                state.gridScrollFavoritesPx
            } else {
                state.gridScrollRecentPx
            },
        )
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
            centerX = metrics.rightControlCenterXPx,
            centerY = metrics.controlCenterYPx,
            widthPx = metrics.trashIconWidthPx,
            heightPx = metrics.trashIconHeightPx,
            strokePx = metrics.trashIconStrokePx,
            pressed = clearEnabled && state.clearPressed,
            color = if (clearEnabled) theme.emojiIcon else theme.disabledText,
            alpha = 255,
            path = paints.iconPath,
            paint = paints.icon,
        )
    }

    private fun drawConfirmBar(
        canvas: Canvas,
        metrics: FullPageMetrics,
        layout: ClipboardPageLayout,
        theme: KeyboardTheme,
        prompt: String,
        cancelLabel: String,
        confirmLabel: String,
        pressedButton: Int,
    ) {
        val spec = layout.spec
        val cy = metrics.controlCenterYPx
        val barLeft = layout.confirmBarLeftPx
        val barRight = layout.confirmBarRightPx
        val barWidth = max(1f, barRight - barLeft)
        val baseSize = metrics.labelFontSizePx
        val maxSideW = barWidth * spec.maxConfirmSideRatio

        paints.text.typeface = paints.typefaceFunction
        var sideSize = baseSize
        if (cancelLabel.isNotEmpty()) {
            sideSize = min(
                sideSize,
                KeyboardText.fitTextSize(paints.text, cancelLabel, baseSize, maxSideW, spec.minConfirmFitScale),
            )
        }
        if (confirmLabel.isNotEmpty()) {
            sideSize = min(
                sideSize,
                KeyboardText.fitTextSize(paints.text, confirmLabel, baseSize, maxSideW, spec.minConfirmFitScale),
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
            val gap = spec.confirmGapPt * metrics.scale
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
                spec.minConfirmFitScale,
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

    /** Precomputes ellipsized single-line card previews outside `onDraw()`. */
    fun preparePreviewCache(metrics: FullPageMetrics, layout: ClipboardPageLayout) {
        val textSizePx = metrics.labelFontSizePx
        if (cachedPreviewLayout === layout && cachedPreviewTextSize == textSizePx) return
        cachedPreviewLayout = layout
        cachedPreviewTextSize = textSizePx
        recentPreviews.fill(null)
        favoritePreviews.fill(null)

        val spec = layout.spec
        val cardW = layout.cardWidthPx
        val padding = spec.cardTextPaddingPt * metrics.scale
        val starReserve = spec.starReservePt * metrics.scale
        paints.text.typeface = paints.typefaceCandidate
        paints.text.textSize = textSizePx

        val recentAvailable = cardW - padding * 2f
        if (recentAvailable > 0f) {
            val count = min(layout.recentItems.size, recentPreviews.size)
            for (i in 0 until count) {
                val text = layout.displayText(ClipboardTab.RECENT, i)
                recentPreviews[i] = if (text.isEmpty()) "" else KeyboardText.ellipsize(paints.text, text, recentAvailable)
            }
        }
        val favAvailable = cardW - padding * 2f - starReserve
        if (favAvailable > 0f) {
            val count = min(layout.favoriteItems.size, favoritePreviews.size)
            for (i in 0 until count) {
                val text = layout.displayText(ClipboardTab.FAVORITES, i)
                favoritePreviews[i] = if (text.isEmpty()) "" else KeyboardText.ellipsize(paints.text, text, favAvailable)
            }
        }
    }

    /** Exact vertical scroll range for [text] inside the full-text viewer card; prepares viewer layout outside `onDraw()`. */
    fun viewerMaxScrollPx(
        text: String,
        metrics: FullPageMetrics,
        layout: ClipboardPageLayout,
    ): Float {
        val spec = layout.spec
        val padX = spec.viewerPaddingXPt * metrics.scale
        val padY = spec.viewerPaddingYPt * metrics.scale
        val innerW = viewerInnerWidthPx(layout, padX)
        val innerH = viewerInnerHeightPx(layout, padY)
        val textLayout = prepareViewerLayout(text, innerW, metrics.labelFontSizePx, spec.viewerLineSpacingMultiplier)
        return max(0f, textLayout.height - innerH)
    }

    private fun viewerInnerWidthPx(layout: ClipboardPageLayout, padX: Float): Int =
        max(1, ((layout.cardsRightPx - layout.cardsLeftPx) - padX * 2f).toInt())

    private fun viewerInnerHeightPx(layout: ClipboardPageLayout, padY: Float): Float =
        max(0f, (layout.cardsBottomPx - layout.cardsTopPx) - padY * 2f)

    private fun drawGridPage(
        canvas: Canvas,
        metrics: FullPageMetrics,
        cap: KeyCapMetrics,
        theme: KeyboardTheme,
        layout: ClipboardPageLayout,
        spec: ClipboardPageSpec,
        tab: ClipboardTab,
        offsetX: Float,
        scrollPx: Float,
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
                color = theme.disabledText,
            )
            return
        }
        val isFavorites = tab == ClipboardTab.FAVORITES
        val shadowAlpha = Color.alpha(theme.shadow)
        val cardW = layout.cardWidthPx
        val cardH = layout.cardHeightPx
        val firstVisible = layout.firstVisibleItem(tab, scrollPx)
        val visibleEnd = layout.visibleEndIndex(tab, scrollPx)
        for (index in firstVisible until visibleEnd) {
            val left = layout.cardLeft(index) + offsetX
            val top = layout.cardTop(index, scrollPx)
            card.set(left, top, left + cardW, top + cardH)
            val highlightDelete = deleteHighlightAll || index == deleteHighlightIndex
            if (highlightDelete) {
                paints.icon.style = Paint.Style.STROKE
                paints.icon.strokeWidth = max(1f, spec.deleteRingStrokePt * metrics.scale)
                paints.icon.color = theme.destructive
                paints.icon.alpha = spec.deleteRingAlpha
            }
            paints.drawSquircleCap(
                canvas = canvas,
                rect = card,
                cap = cap,
                fillColor = if (index == pressedIndex) theme.keyPressed else theme.key,
                shadowColor = theme.shadow,
                shadowAlpha = shadowAlpha,
                strokePaint = if (highlightDelete) paints.icon else null,
            )
            if (highlightDelete) {
                paints.icon.alpha = 255
            }
            drawEntryText(canvas, tab, index, layout, card, metrics, spec, theme, isFavorites)
            if (isFavorites) drawFavoriteStar(canvas, card, metrics, spec, theme)
        }
    }

    /** Subtle vertical scroll thumb shown while the active tab holds more than one 2x3 page. */
    private fun drawGridScrollbar(
        canvas: Canvas,
        metrics: FullPageMetrics,
        theme: KeyboardTheme,
        layout: ClipboardPageLayout,
        spec: ClipboardPageSpec,
        tab: ClipboardTab,
        scrollPx: Float,
    ) {
        val maxScroll = layout.maxScrollPx(tab)
        val viewportH = metrics.gridHeightPx
        val contentH = layout.contentHeightPx(tab)
        if (maxScroll <= 0f || viewportH <= 0f || contentH <= 0f) return
        val barW = max(2f, spec.viewerScrollbarWidthPt * metrics.scale)
        val barMargin = max(3f, spec.viewerScrollbarMarginPt * metrics.scale)
        val trackTop = metrics.gridTopPx
        val thumbH = max(
            spec.viewerScrollbarMinThumbPt * metrics.scale,
            viewportH * (viewportH / contentH),
        )
        val thumbTravel = max(0f, viewportH - thumbH)
        val clamped = layout.clampScroll(tab, scrollPx)
        val thumbTop = trackTop + thumbTravel * (clamped / maxScroll)
        paints.fill.color = theme.disabledText
        paints.fill.alpha = spec.viewerScrollbarAlpha
        paints.fill.style = Paint.Style.FILL
        paints.iconRect.set(
            metrics.gridLeftPx + metrics.gridWidthPx - barMargin - barW,
            thumbTop,
            metrics.gridLeftPx + metrics.gridWidthPx - barMargin,
            min(trackTop + viewportH, thumbTop + thumbH),
        )
        canvas.drawRoundRect(paints.iconRect, barW / 2f, barW / 2f, paints.fill)
        paints.fill.alpha = 255
    }

    private fun drawViewer(
        canvas: Canvas,
        metrics: FullPageMetrics,
        cap: KeyCapMetrics,
        theme: KeyboardTheme,
        layout: ClipboardPageLayout,
        spec: ClipboardPageSpec,
        text: String,
        scrollPx: Float,
    ) {
        card.set(layout.cardsLeftPx, layout.cardsTopPx, layout.cardsRightPx, layout.cardsBottomPx)
        paints.drawSquircleCap(
            canvas = canvas,
            rect = card,
            cap = cap,
            fillColor = theme.key,
            shadowColor = theme.shadow,
            shadowAlpha = Color.alpha(theme.shadow),
        )

        val padX = spec.viewerPaddingXPt * metrics.scale
        val padY = spec.viewerPaddingYPt * metrics.scale
        val innerW = viewerInnerWidthPx(layout, padX)
        val innerH = viewerInnerHeightPx(layout, padY)
        val textLayout = cachedViewerLayout?.takeIf {
            cachedViewerText == text &&
                cachedViewerWidth == innerW &&
                cachedViewerTextSize == metrics.labelFontSizePx &&
                cachedViewerLineSpacing == spec.viewerLineSpacingMultiplier
        } ?: return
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
        canvas.translate(card.left + padX, card.top + padY - scrollPx)
        textLayout.draw(canvas)
        canvas.restore()

        if (maxScroll > 0f && innerH > 0f && textLayout.height > 0) {
            val barW = max(2f, spec.viewerScrollbarWidthPt * metrics.scale)
            val barMargin = max(3f, spec.viewerScrollbarMarginPt * metrics.scale)
            val trackTop = card.top + padY
            val trackH = innerH
            val thumbH = max(spec.viewerScrollbarMinThumbPt * metrics.scale, trackH * (innerH / textLayout.height))
            val thumbTravel = max(0f, trackH - thumbH)
            val thumbTop = trackTop + thumbTravel * (clampedScroll / maxScroll)
            paints.fill.color = theme.disabledText
            paints.fill.alpha = spec.viewerScrollbarAlpha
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

    private fun prepareViewerLayout(
        text: String,
        widthPx: Int,
        textSizePx: Float,
        lineSpacingMultiplier: Float,
    ): StaticLayout {
        val existing = cachedViewerLayout
        if (existing != null &&
            cachedViewerText == text &&
            cachedViewerWidth == widthPx &&
            cachedViewerTextSize == textSizePx &&
            cachedViewerLineSpacing == lineSpacingMultiplier
        ) {
            return existing
        }
        viewerTextPaint.typeface = paints.typefaceCandidate
        viewerTextPaint.textSize = textSizePx
        val built = StaticLayout.Builder
            .obtain(text, 0, text.length, viewerTextPaint, widthPx)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(0f, lineSpacingMultiplier)
            .setIncludePad(false)
            .build()
        cachedViewerText = text
        cachedViewerWidth = widthPx
        cachedViewerTextSize = textSizePx
        cachedViewerLineSpacing = lineSpacingMultiplier
        cachedViewerLayout = built
        return built
    }

    private fun drawEntryText(
        canvas: Canvas,
        tab: ClipboardTab,
        index: Int,
        layout: ClipboardPageLayout,
        bounds: RectF,
        metrics: FullPageMetrics,
        spec: ClipboardPageSpec,
        theme: KeyboardTheme,
        hasStarBadge: Boolean,
    ) {
        val text = layout.displayText(tab, index)
        if (text.isEmpty()) return
        val padding = spec.cardTextPaddingPt * metrics.scale
        val badgeReserve = if (hasStarBadge) spec.starReservePt * metrics.scale else 0f
        val available = bounds.width() - padding * 2f - badgeReserve
        if (available <= 0f) return

        paints.text.typeface = paints.typefaceCandidate
        paints.text.textSize = metrics.labelFontSizePx
        paints.text.color = theme.text
        paints.text.alpha = 255

        val cache = if (hasStarBadge) favoritePreviews else recentPreviews
        val shown = if (index in cache.indices &&
            cachedPreviewLayout === layout &&
            cachedPreviewTextSize == metrics.labelFontSizePx
        ) {
            cache[index] ?: text
        } else {
            text
        }
        if (shown.isEmpty()) return

        val fm = paints.fontMetrics
        paints.text.getFontMetrics(fm)
        val baseline = bounds.centerY() - (fm.ascent + fm.descent) / 2f
        paints.text.textAlign = Paint.Align.LEFT
        canvas.save()
        canvas.clipRect(
            bounds.left + padding,
            bounds.top,
            bounds.right - padding - badgeReserve,
            bounds.bottom,
        )
        canvas.drawText(shown, bounds.left + padding, baseline, paints.text)
        canvas.restore()
        paints.text.textAlign = Paint.Align.CENTER
    }

    private fun drawFavoriteStar(
        canvas: Canvas,
        bounds: RectF,
        metrics: FullPageMetrics,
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
            alpha = spec.favoriteStarAlpha,
            path = paints.iconPath,
            paint = paints.icon,
        )
    }

    private fun drawTabs(
        canvas: Canvas,
        metrics: FullPageMetrics,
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
}
