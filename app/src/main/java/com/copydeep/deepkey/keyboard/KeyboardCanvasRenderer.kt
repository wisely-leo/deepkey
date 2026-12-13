package com.copydeep.deepkey.keyboard

import android.graphics.Canvas
import android.graphics.RectF
import com.copydeep.deepkey.keyboard.candidate.CandidateStripPainter
import com.copydeep.deepkey.keyboard.candidate.ChinesePanelPainter
import com.copydeep.deepkey.keyboard.clipboard.ClipboardPageLayout
import com.copydeep.deepkey.keyboard.clipboard.ClipboardPagePainter
import com.copydeep.deepkey.keyboard.clipboard.ClipboardRenderState
import com.copydeep.deepkey.keyboard.emoji.EmojiPagePainter
import com.copydeep.deepkey.keyboard.t9.T9LandscapePanelPainter
import com.copydeep.deepkey.keyboard.t9.T9Page
import com.copydeep.deepkey.keyboard.t9.T9PinyinBarPainter
import com.copydeep.deepkey.keyboard.theme.ComposingCaretBubblePainter
import com.copydeep.deepkey.keyboard.theme.DeleteHoldBubblePainter
import com.copydeep.deepkey.keyboard.theme.KeyboardBackdrop
import com.copydeep.deepkey.keyboard.theme.KeyPainter
import com.copydeep.deepkey.keyboard.theme.KeyRenderState
import com.copydeep.deepkey.keyboard.theme.KeyboardPaints
import com.copydeep.deepkey.keyboard.theme.KeyboardTheme

/**
 * Owns shared [KeyboardPaints] and orchestrates canvas rendering for full-page
 * pickers, T9 portrait/landscape panels, candidate strip/panel, and keys.
 */
internal class KeyboardCanvasRenderer(
    private val view: KeyboardView,
) {
    val paints = KeyboardPaints()
    private val keyPainter = KeyPainter(paints, view.tuning)
    private val isKeyPressedCallback: (KeyRect) -> Boolean = { view.isKeyPressed(it) }
    private val keyRenderState = KeyRenderState(isPressed = isKeyPressedCallback)
    private val stripPainter = CandidateStripPainter(paints)
    private val panelPainter = ChinesePanelPainter(paints, stripPainter)
    private val t9PinyinBarPainter = T9PinyinBarPainter(paints)
    private val t9LandscapePanelPainter = T9LandscapePanelPainter(paints)
    private val emojiPainter = EmojiPagePainter(paints)
    private val clipboardPainter = ClipboardPagePainter(paints)
    private val clipboardRenderState = ClipboardRenderState()
    private val deleteHoldPainter = DeleteHoldBubblePainter()
    private val deleteHoldAnchorRect = RectF()
    private val composingCaretPainter = ComposingCaretBubblePainter()
    private val composingCaretAnchorRect = RectF()

    fun clipboardViewerMaxScrollPx(text: String, layout: ClipboardPageLayout): Float =
        clipboardPainter.viewerMaxScrollPx(text, view.metrics.emojiPage, layout)

    fun draw(canvas: Canvas) {
        when (view.activePage) {
            KeyboardPage.EMOJI -> {
                drawEmojiPage(canvas)
                return
            }
            KeyboardPage.CLIPBOARD -> {
                drawClipboardPage(canvas)
                return
            }
            null -> Unit
        }

        val theme = view.theme
        val metrics = view.metrics
        canvas.drawColor(
            if (view.backdropActive()) {
                KeyboardBackdrop.scrim(theme.background)
            } else {
                theme.background
            },
        )

        val stripTop = view.candidateStripTopPx
        val stripHeight = view.candidateStripHeightPx
        val stripContentAlpha = 1f - view.trackpadFadeProgress.coerceIn(0f, 1f)
        if (view.isPortraitT9 && view.suggestionBarVisible) {
            drawPortraitT9PinyinBar(canvas, metrics, theme, stripContentAlpha)
        }

        if (view.candidates.chinesePanelExpanded &&
            view.candidateLayouts.isPanelStrip(view.suggestionBarVisible, view.stripMode) &&
            view.suggestions.isNotEmpty()
        ) {
            drawExpandedCandidatePanel(canvas, metrics, theme, stripTop, stripHeight)
        } else {
            if (view.suggestionBarVisible && stripHeight > 0f) {
                drawCandidateStrip(canvas, metrics, theme, stripTop, stripHeight, stripContentAlpha)
            }
            val t9Cross = if (view.isT9Grid) view.t9Gesture.crossPopupState else null
            val t9Flick = if (view.isT9Grid && t9Cross == null) view.t9Gesture.flickBubbleState else null
            if (view.isLandscapeT9Grid) {
                drawLandscapeT9Panel(canvas, metrics, theme)
            }
            keyRenderState.apply {
                shiftState = view.shiftState
                plane = view.plane
                returnLabel = view.strip.returnLabel
                returnActive = view.strip.returnActive
                returnAction = view.strip.returnAction
                trackpadContentFade = view.trackpadFadeProgress
                calloutKey = view.popupController.calloutKey
                accentKey = view.popupController.accentKey
                accentActive = view.popupController.accentActive
                isT9Grid = view.isT9Grid
                t9MoreActive = view.t9Page == T9Page.NUMBERS_MORE
                t9Metrics = view.t9Metrics
                t9DimOtherKeys = t9Cross != null
                t9CrossPopupKeyId = t9Cross?.keyId
                t9BlankKeyId = t9Flick?.keyId
                t9ActivePunctKeyId = view.strip.t9ActivePunctKeyId
            }
            keyPainter.drawKeys(
                canvas = canvas,
                keys = view.geometry.keyRects,
                metrics = metrics,
                theme = theme,
                state = keyRenderState,
            )
            // The hold bubble and the pinyin chip float above the key caps,
            // so they are painted after the keys rather than inside the key
            // painter.
            drawDeleteHoldBubble(canvas, metrics, theme)
            drawComposingCaretBubble(canvas, metrics, theme)
        }
    }

    private fun drawDeleteHoldBubble(
        canvas: Canvas,
        metrics: KeyboardMetrics,
        theme: KeyboardTheme,
    ) {
        if (!view.deleteHold.isBubbleVisible) return
        if (!view.deleteHold.writeAnchor(deleteHoldAnchorRect)) return
        deleteHoldPainter.draw(
            canvas = canvas,
            metrics = metrics,
            theme = theme,
            anchor = deleteHoldAnchorRect,
            action = view.deleteHold.action,
        )
    }

    private fun drawComposingCaretBubble(
        canvas: Canvas,
        metrics: KeyboardMetrics,
        theme: KeyboardTheme,
    ) {
        val text = view.composingCaretText ?: return
        val spaceRect = view.geometry.keyRects
            .firstOrNull { it.key.type == KeyType.SPACE }
            ?.rect
            ?: return
        composingCaretAnchorRect.set(spaceRect)
        composingCaretPainter.draw(
            canvas = canvas,
            metrics = metrics,
            theme = theme,
            anchor = composingCaretAnchorRect,
            text = text,
            caretIndex = view.composingCaretSplit,
        )
    }

    private fun drawEmojiPage(canvas: Canvas) {
        if (view.emojiPageLayout == null) view.geometry.rebuildEmojiLayout()
        val layout = view.emojiPageLayout ?: return
        val chinese = view.inputMode.isChinese
        emojiPainter.draw(
            canvas = canvas,
            metrics = view.metrics.emojiPage,
            theme = view.theme,
            layout = layout,
            scrollPx = view.emojiPage.scrollPx,
            activeCategory = view.emojiPage.activeCategory(),
            pressedHit = view.emojiPage.pressedHit,
            emptyHistoryLabel = view.emojiPage.emptyHistoryLabel(chinese),
            returnPressed = view.emojiPage.isReturnPressed,
            deletePressed = view.emojiPage.isDeletePressed,
            backgroundAlpha = view.backdropBackgroundAlpha(),
        )
    }

    private fun drawClipboardPage(canvas: Canvas) {
        if (view.clipboardPageLayout == null) view.geometry.rebuildClipboardLayout()
        val layout = view.clipboardPageLayout ?: return
        view.clipboardPage.fillRenderState(
            state = clipboardRenderState,
            layout = layout,
            chinese = view.inputMode.isChinese,
        )
        clipboardPainter.draw(
            canvas = canvas,
            keyboardMetrics = view.metrics,
            theme = view.theme,
            layout = layout,
            state = clipboardRenderState,
            backgroundAlpha = view.backdropBackgroundAlpha(),
        )
    }

    private fun drawPortraitT9PinyinBar(
        canvas: Canvas,
        metrics: KeyboardMetrics,
        theme: KeyboardTheme,
        stripContentAlpha: Float,
    ) {
        val t9 = view.t9Metrics ?: return
        val isGrid = view.isPortraitT9Grid
        val pinyinLayout = if (isGrid && view.t9PinyinBar.options.isNotEmpty()) {
            view.t9PinyinBar.layoutFor(t9)
        } else {
            null
        }
        t9PinyinBarPainter.draw(
            canvas = canvas,
            t9Metrics = t9,
            metrics = metrics,
            theme = theme,
            layout = pinyinLayout,
            selectedIndex = if (isGrid) view.t9PinyinBar.selectedIndex else -1,
            pressedIndex = if (isGrid) view.t9PinyinBar.pressedIndex else -1,
            scrollPx = if (isGrid) view.t9PinyinBar.scrollPx else 0f,
            contentAlpha = stripContentAlpha,
        )
    }

    private fun drawExpandedCandidatePanel(
        canvas: Canvas,
        metrics: KeyboardMetrics,
        theme: KeyboardTheme,
        stripTop: Float,
        stripHeight: Float,
    ) {
        val panelHeight = (view.candidatePanelBottomPx - stripTop).coerceAtLeast(0f)
        if (view.candidateLayouts.panelLayout == null) {
            view.candidateLayouts.rebuildPanel(
                metrics = metrics,
                suggestionBarVisible = view.suggestionBarVisible,
                stripMode = view.stripMode,
                suggestions = view.suggestions,
                headerHeightPx = stripHeight,
                rowHeightPx = view.candidatePanelRowHeightPx,
                panelHeightPx = panelHeight,
            )
        }
        val layout = view.candidateLayouts.panelLayout ?: return
        canvas.save()
        if (stripTop > 0f) canvas.translate(0f, stripTop)
        panelPainter.draw(
            canvas = canvas,
            metrics = metrics,
            theme = theme,
            layout = layout,
            selectedIndex = view.candidates.selectedChineseCandidate,
            pressedIndex = view.candidates.chinesePanelPressedIndex,
            scrollPx = view.candidates.chinesePanelScrollPx,
            progress = view.candidates.chinesePanelProgress,
            closing = view.candidates.chinesePanelClosing,
            chevronPressed = view.candidates.chinesePanelChevronPressed,
            panelHeightPx = panelHeight,
            headerHeightPx = stripHeight,
            rowHeightPx = view.candidatePanelRowHeightPx,
            backgroundAlpha = view.backdropBackgroundAlpha(),
        )
        canvas.restore()
    }

    private fun drawCandidateStrip(
        canvas: Canvas,
        metrics: KeyboardMetrics,
        theme: KeyboardTheme,
        stripTop: Float,
        stripHeight: Float,
        stripContentAlpha: Float,
    ) {
        canvas.save()
        if (stripTop > 0f) canvas.translate(0f, stripTop)
        // A Chinese candidate strip or the kaomoji list: both use
        // the same scrollable strip and expandable panel layout.
        // A parked clipboard snippet owns the strip: it is drawn alone and
        // centered, and no normal candidate is shown while it is up.
        if (view.hasClipboardPeek) {
            val chip = view.candidateLayouts.clipboardChipBounds(
                metrics = metrics,
                stripMode = view.stripMode,
                suggestions = view.suggestions,
                scrollPx = view.candidates.stripScrollPx,
                barHeight = stripHeight,
            )
            if (chip != null) {
                stripPainter.drawClipboardPeek(
                    canvas = canvas,
                    metrics = metrics,
                    theme = theme,
                    barHeight = stripHeight,
                    label = view.suggestions.firstOrNull().orEmpty(),
                    left = chip.left,
                    width = chip.width,
                    chinese = view.stripMode.isScrollable,
                    pressed = view.candidates.pressedSuggestion == 0,
                    contentAlpha = stripContentAlpha,
                )
            }
        } else if (view.stripMode.isScrollable) {
            stripPainter.drawChineseStrip(
                canvas = canvas,
                metrics = metrics,
                theme = theme,
                barHeight = stripHeight,
                layout = view.candidateLayouts.stripLayout(metrics, view.stripMode, view.suggestions),
                suggestions = view.suggestions,
                selectedIndex = view.candidates.selectedChineseCandidate,
                pressedIndex = view.candidates.pressedSuggestion,
                scrollPx = view.candidates.stripScrollPx,
                chevronPressed = view.candidates.chineseExpandPressed,
                contentAlpha = stripContentAlpha,
            )
        } else {
            stripPainter.drawQuickType(
                canvas = canvas,
                metrics = metrics,
                theme = theme,
                barHeight = stripHeight,
                suggestions = view.suggestions,
                pressedIndex = view.candidates.pressedSuggestion,
                previousSuggestions = view.quickTypeFade.previousSuggestions,
                previousStartAlphas = view.quickTypeFade.previousStartAlphas,
                fadeSnappedSlot = view.quickTypeFade.snappedSlot,
                fadeProgress = view.quickTypeFade.progress,
                contentAlpha = stripContentAlpha,
            )
        }
        canvas.restore()
    }

    private fun drawLandscapeT9Panel(
        canvas: Canvas,
        metrics: KeyboardMetrics,
        theme: KeyboardTheme,
    ) {
        val panel = view.t9Metrics?.landscapePanel ?: return
        val panelCandidates = if (view.suggestionBarVisible) view.suggestions else emptyList()
        val panelPinyin = if (view.suggestionBarVisible) view.t9PinyinBar.options else emptyList()
        val layout = view.t9LandscapePanel.candidateLayoutFor(
            panel = panel,
            metrics = metrics,
            stripMode = view.stripMode,
            candidates = panelCandidates,
        )
        val selectedCandidate = if (view.stripMode == KeyboardView.StripMode.CHINESE && panelCandidates.isNotEmpty()) {
            view.candidates.selectedChineseCandidate.coerceAtLeast(0)
        } else {
            -1
        }
        t9LandscapePanelPainter.draw(
            canvas = canvas,
            panel = panel,
            metrics = metrics,
            theme = theme,
            candidateLayout = layout,
            selectedCandidateIndex = selectedCandidate,
            pressedCandidateIndex = view.t9LandscapePanel.pressedCandidateIndex,
            candidateScrollPx = view.t9LandscapePanel.candidateScrollPx,
            pinyinOptions = panelPinyin,
            selectedPinyinIndex = if (view.suggestionBarVisible) view.t9PinyinBar.selectedIndex else -1,
            pressedPinyinIndex = view.t9LandscapePanel.pressedPinyinIndex,
            pinyinScrollPx = view.t9LandscapePanel.pinyinScrollPx,
            trackpadFade = view.trackpadFadeProgress,
        )
    }
}
