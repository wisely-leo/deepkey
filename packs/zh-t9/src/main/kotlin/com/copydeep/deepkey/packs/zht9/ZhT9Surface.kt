package com.copydeep.deepkey.packs.zht9

import android.graphics.Canvas
import android.graphics.RectF
import android.util.SparseArray
import android.view.MotionEvent
import com.copydeep.deepkey.core.model.KeyPageId
import com.copydeep.deepkey.core.model.KeySpec
import com.copydeep.deepkey.core.model.KeyType
import com.copydeep.deepkey.core.spi.PackSurfaceState
import com.copydeep.deepkey.keyboard.KeyRect
import com.copydeep.deepkey.keyboard.KeyboardMetrics
import com.copydeep.deepkey.keyboard.candidate.StripMode
import com.copydeep.deepkey.keyboard.core.FeedbackEvent
import com.copydeep.deepkey.keyboard.core.FeedbackPolicy
import com.copydeep.deepkey.keyboard.gesture.GesturePolicy
import com.copydeep.deepkey.keyboard.gesture.ModalGesture
import com.copydeep.deepkey.keyboard.pack.HostFrameOverride
import com.copydeep.deepkey.keyboard.pack.PackSurfaceExtension
import com.copydeep.deepkey.keyboard.pack.PackSurfaceHost
import com.copydeep.deepkey.keyboard.render.KeyRenderState
import com.copydeep.deepkey.keyboard.style.KeyboardEnvironment
import com.copydeep.deepkey.keyboard.theme.KeyboardTheme
import com.copydeep.deepkey.keyboard.tuning.ResolvedCancelThresholds

/**
 * Stateful canvas, auxiliary panel, gesture, and overlay extension owned by
 * [ZhT9Pack] and mounted into `:keyboard-host` via [PackSurfaceExtension].
 */
class ZhT9Surface(
    private val host: PackSurfaceHost,
) : PackSurfaceExtension {

    var t9Metrics: T9Metrics? = null
        private set

    private var cachedFrameOverride: HostFrameOverride? = null
    private var cachedMetricsEnv: KeyboardEnvironment? = null
    private var cachedHostMetrics: KeyboardMetrics? = null
    private var cachedMetricsBarVisible: Boolean = false

    var activePunctKeyId: String? = null
        private set

    private val longPressRunnables = SparseArray<Runnable>()
    private val pinyinBar = T9PinyinBarController(
        view = host.hostView,
        handler = host.handler,
        tuning = host.tuning,
        paints = host.paints,
        invalidate = host::invalidate,
    )
    private val pinyinBarPainter = T9PinyinBarPainter(host.paints)
    private val landscapePanel = T9LandscapePanelController(
        view = host.hostView,
        handler = host.handler,
        tuning = host.tuning,
        paints = host.paints,
        invalidate = host::invalidate,
        onRequestMoreCandidates = host::requestMoreCandidates,
    )
    private val landscapePanelPainter = T9LandscapePanelPainter(host.paints)
    private val overlay = T9OverlayRenderer(host.overlayHost, host.paints, host.tuning)
    private val gesture = T9GestureController(
        host = GestureHost(),
        longPressMs = host.tuning.gestures.longPressMs,
    )

    private val onLandscapeCandidateSelected: (Int) -> Unit = { index ->
        host.dispatchStripCandidate(index)
    }
    private val onLandscapePinyinSelected: (Int) -> Unit = { index ->
        host.emitPackCustomEvent(ZhT9Event.PinyinSelected(index))
    }
    private val onPortraitPinyinSelected: (Int) -> Unit = { index ->
        if (host.isChinesePanelExpanded) {
            host.preserveExpandedPanelOnNextUpdate()
        }
        host.emitPackCustomEvent(ZhT9Event.PinyinSelected(index))
    }

    val isPortrait: Boolean
        get() = !host.isFullPageActive && !host.environment.isLandscape

    private val isLandscape: Boolean
        get() = !host.isFullPageActive && host.environment.isLandscape

    override val isGridPageActive: Boolean
        get() = !host.isFullPageActive && T9PageIds.isGridPage(host.currentPageId)

    val isPortraitGrid: Boolean
        get() = isPortrait && T9PageIds.isGridPage(host.currentPageId)

    val isLandscapeGrid: Boolean
        get() = isLandscape && T9PageIds.isGridPage(host.currentPageId)

    override val frameOverride: HostFrameOverride?
        get() = if (host.isFullPageActive) null else cachedFrameOverride

    override val isCrossPopupActive: Boolean
        get() = gesture.isCrossPopupActive

    override fun isCrossPopupActiveFor(pointerId: Int): Boolean =
        gesture.isCrossPopupActiveFor(pointerId)

    internal fun ensureMetrics(
        environment: KeyboardEnvironment,
        metrics: KeyboardMetrics,
        suggestionBarVisible: Boolean,
    ): T9Metrics {
        val existing = t9Metrics
        if (existing != null &&
            cachedMetricsEnv == environment &&
            cachedMetricsBarVisible == suggestionBarVisible &&
            (!environment.isLandscape || cachedHostMetrics == metrics)
        ) {
            return existing
        }
        return updateT9Metrics(environment, metrics, suggestionBarVisible)
    }

    private fun updateT9Metrics(
        environment: KeyboardEnvironment,
        metrics: KeyboardMetrics,
        suggestionBarVisible: Boolean,
    ): T9Metrics {
        val t9 = if (environment.isLandscape) {
            T9Metrics.computeLandscape(environment, metrics)
        } else {
            T9Metrics.computePortrait(environment, suggestionBarVisible)
        }
        t9Metrics = t9
        cachedMetricsEnv = environment
        cachedHostMetrics = metrics
        cachedMetricsBarVisible = suggestionBarVisible
        cachedFrameOverride = if (t9.isLandscape) {
            HostFrameOverride(
                totalHeightPx = metrics.totalHeightPx,
                candidateStripTopPx = 0f,
                candidateStripHeightPx = 0f,
                candidatePanelRowHeightPx = metrics.panel.rowHeightPx,
                candidatePanelBottomPx = metrics.bottomAreaTopPx,
                keyContentLeftPx = t9.contentLeftPx,
                keyContentWidthPx = t9.contentWidthPx,
                keyAreaTopPx = t9.keyAreaTopPx,
                keyAreaBottomPx = t9.bottomAreaTopPx,
            )
        } else {
            HostFrameOverride(
                totalHeightPx = t9.totalHeightPx,
                candidateStripTopPx = t9.candidateBarTopPx,
                candidateStripHeightPx = t9.candidateBarHeightPx,
                candidatePanelRowHeightPx = t9.expandedPanelRowHeightPx,
                candidatePanelBottomPx = t9.bottomAreaTopPx,
                keyContentLeftPx = t9.contentLeftPx,
                keyContentWidthPx = t9.contentWidthPx,
                keyAreaTopPx = t9.keyAreaTopPx,
                keyAreaBottomPx = t9.bottomAreaTopPx,
            )
        }
        return t9
    }

    override fun onMetricsChanged(
        environment: KeyboardEnvironment,
        metrics: KeyboardMetrics,
        suggestionBarVisible: Boolean,
        orientationChanged: Boolean,
    ) {
        val previous = t9Metrics
        val t9 = updateT9Metrics(environment, metrics, suggestionBarVisible)
        if (previous != null && previous != t9) {
            gesture.clear()
            overlay.dismiss()
        }
        if (orientationChanged) {
            landscapePanel.resetForEditor()
        }
        if (!environment.isLandscape) {
            pinyinBar.onMetricsChanged(
                t9,
                resetScroll = orientationChanged && T9PageIds.isGridPage(host.currentPageId),
            )
        } else {
            landscapePanel.onMetricsChanged(
                panel = t9.landscapePanel,
                pinyinOptionCount = pinyinBar.options.size,
            )
            if (orientationChanged &&
                T9PageIds.isGridPage(host.currentPageId) &&
                pinyinBar.selectedIndex in pinyinBar.options.indices
            ) {
                landscapePanel.onPinyinOptionsChanged(
                    optionsChanged = false,
                    selectedIndex = pinyinBar.selectedIndex,
                    optionCount = pinyinBar.options.size,
                    panel = t9.landscapePanel,
                )
            }
        }
        syncAuxiliaryLayouts()
    }

    override fun onPageChanged(
        pageId: KeyPageId,
        leavingGrid: Boolean,
        preserveGridPointers: Boolean,
    ) {
        if (!preserveGridPointers || leavingGrid) {
            gesture.clear()
            overlay.dismiss()
        }
        pinyinBar.cancel()
        landscapePanel.cancel()
        syncAuxiliaryLayouts()
    }

    override fun onStripItemsChanged() {
        onStripItemsChanged(preserveScroll = false)
    }

    override fun onStripItemsChanged(preserveScroll: Boolean) {
        landscapePanel.onCandidatesChanged(preserveScroll = preserveScroll)
        syncAuxiliaryLayouts()
    }

    override fun onSuggestionBarVisibilityChanged(visible: Boolean) {
        if (!visible) {
            pinyinBar.cancel()
            if (isLandscape) landscapePanel.cancel()
        }
        if (isLandscape) {
            landscapePanel.onCandidatesChanged()
            syncAuxiliaryLayouts()
        }
    }

    override fun onDeactivated() {
        onEditorReset()
        onCancelTouch(detaching = false)
    }

    override fun onEditorReset() {
        activePunctKeyId = null
        pinyinBar.setOptions(emptyList(), -1, null)
        landscapePanel.resetForEditor()
        landscapePanel.onCandidatesChanged()
        landscapePanelPainter.clearPinyinCache()
    }

    override fun onCancelTouch(detaching: Boolean) {
        if (detaching) {
            landscapePanel.onDetached()
            pinyinBar.onDetached()
        } else {
            landscapePanel.cancel()
            pinyinBar.cancel()
        }
        gesture.clear()
        overlay.dismiss()
    }

    override fun onDetached() {
        landscapePanel.onDetached()
        pinyinBar.onDetached()
        gesture.clear()
        overlay.dismiss()
    }

    override fun cancelAuxiliaryPanels() {
        pinyinBar.cancel()
        landscapePanel.cancel()
    }

    override fun clearGridGesturesAndOverlay() {
        gesture.clear()
        overlay.dismiss()
    }

    override fun clearOtherGridPointers(keepPointerId: Int) {
        gesture.clearOtherPointers(keepPointerId)
    }

    override fun syncOverlay() {
        val t9 = t9Metrics
        if (!isGridPageActive || t9 == null) {
            overlay.dismiss()
            return
        }
        val cross = gesture.crossPopupState
        val flick = if (cross == null) gesture.flickBubbleState else null
        when {
            cross != null -> overlay.showCrossPopup(cross, host.metrics, t9, host.theme)
            flick != null -> overlay.showFlickBubble(flick, host.metrics, t9, host.theme)
            else -> overlay.dismiss()
        }
    }

    override fun syncAuxiliaryLayouts() {
        if (!isLandscapeGrid) return
        val panel = t9Metrics?.landscapePanel ?: return
        val panelCandidates = if (host.suggestionBarVisible) host.suggestions else emptyList()
        val panelPinyin = if (host.suggestionBarVisible) pinyinBar.options else emptyList()
        landscapePanel.candidateLayoutFor(
            panel = panel,
            metrics = host.metrics,
            stripMode = host.stripMode,
            candidates = panelCandidates,
        )
        landscapePanelPainter.preparePinyinCache(panel, panelPinyin)
    }

    override fun isFlickableKey(key: KeySpec): Boolean =
        T9FlickSpec.isFlickableKey(key.type, key.id)

    override fun scheduleSlideCrossPopup(
        pointerId: Int,
        item: KeyRect,
        tapCommitText: String,
        x: Float,
        y: Float,
    ) {
        val key = item.key
        gesture.scheduleSlideCrossPopup(
            pointerId = pointerId,
            keyId = key.id,
            keyType = key.type,
            keyLabel = key.label,
            tapCommitText = tapCommitText,
            bounds = T9Rect(item.rect.left, item.rect.top, item.rect.right, item.rect.bottom),
            x = x,
            y = y,
        )
    }

    override fun cancelSlideCrossPopup(pointerId: Int) {
        gesture.cancelSlideCrossPopup(pointerId)
    }

    override fun forEachActivePointer(track: (Int) -> Boolean): Boolean {
        if (track(pinyinBar.activePointerId)) return true
        if (track(landscapePanel.activePointerId)) return true
        return gesture.forEachActivePointer(track)
    }

    override fun isKeyHighlighted(keyId: String): Boolean =
        isGridPageActive && gesture.isKeyHighlighted(keyId)

    override fun excludesKeyHitTest(x: Float, y: Float): Boolean {
        if (!isLandscapeGrid) return false
        val panel = t9Metrics?.landscapePanel ?: return false
        return x >= panel.leftPx && x <= panel.rightPx && y >= panel.topPx && y <= panel.bottomPx
    }

    override fun onAuxiliaryPointerDown(event: MotionEvent): Boolean {
        val downPointerId = event.getPointerId(event.actionIndex)
        if (isLandscapeGrid) {
            val panel = t9Metrics?.landscapePanel
            if (panel != null && landscapePanel.onDown(
                    event = event,
                    panel = panel,
                    metrics = host.metrics,
                    stripMode = host.stripMode,
                    candidates = if (host.suggestionBarVisible) host.suggestions else emptyList(),
                    pinyinOptions = if (host.suggestionBarVisible) pinyinBar.options else emptyList(),
                    planeSwitchMode = host.planeSwitchMode,
                    onChordInteraction = {
                        if (host.isPlaneSwitchActive && downPointerId != host.planeSwitchActivePointerId) {
                            host.onPlaneSwitchChordInteraction()
                        }
                    },
                )
            ) {
                return true
            }
        }
        if (isPortraitGrid &&
            host.suggestionBarVisible &&
            GesturePolicy.allowsAuxiliaryBar(host.planeSwitchMode)
        ) {
            val t9 = t9Metrics
            if (t9 != null && pinyinBar.onDown(event, t9)) {
                if (pinyinBar.options.isNotEmpty() &&
                    host.isPlaneSwitchActive &&
                    downPointerId != host.planeSwitchActivePointerId
                ) {
                    host.onPlaneSwitchChordInteraction()
                }
                return true
            }
        }
        return false
    }

    override fun onAuxiliaryPointerMove(event: MotionEvent) {
        if (host.hasExclusiveModalGesture()) return
        if (isLandscapeGrid) {
            t9Metrics?.landscapePanel?.let { panel ->
                landscapePanel.onMove(
                    event = event,
                    panel = panel,
                    metrics = host.metrics,
                    stripMode = host.stripMode,
                    candidates = if (host.suggestionBarVisible) host.suggestions else emptyList(),
                    pinyinOptions = if (host.suggestionBarVisible) pinyinBar.options else emptyList(),
                    moveSlopPx = host.moveSlopPx,
                )
            }
        }
        if (isPortraitGrid && host.suggestionBarVisible) {
            t9Metrics?.let { pinyinBar.onMove(event, it, host.moveSlopPx) }
        }
    }

    override fun onAuxiliaryPointerUp(event: MotionEvent): Boolean {
        if (landscapePanel.onUp(
                event = event,
                panel = t9Metrics?.landscapePanel,
                pinyinCount = if (host.suggestionBarVisible) pinyinBar.options.size else 0,
                onCandidateSelected = onLandscapeCandidateSelected,
                onPinyinSelected = onLandscapePinyinSelected,
            )
        ) {
            return true
        }
        return pinyinBar.onUp(event, onPortraitPinyinSelected)
    }

    override fun onGridPointerDown(
        event: MotionEvent,
        index: Int,
        item: KeyRect,
        labelOf: (KeySpec) -> String,
    ): Boolean {
        if (!isGridPageActive) return false
        val key = item.key
        val tapCommit = when (key.type) {
            KeyType.CHAR -> labelOf(key)
            KeyType.T9_LETTER -> key.chars.firstOrNull().orEmpty()
            KeyType.T9_PUNCT_CYCLE -> key.chars.firstOrNull().orEmpty()
            else -> ""
        }
        val pointerId = event.getPointerId(index)
        val bounds = T9Rect(item.rect.left, item.rect.top, item.rect.right, item.rect.bottom)
        val hitBounds = t9Metrics?.hitBoundsFor(bounds) ?: bounds
        val claimed = gesture.onPointerDown(
            pointerId = pointerId,
            keyId = key.id,
            keyType = key.type,
            keyLabel = key.label,
            tapCommitText = tapCommit,
            bounds = bounds,
            x = event.getX(index),
            y = event.getY(index),
            hitBounds = hitBounds,
        )
        if (claimed && host.isPlaneSwitchActive && pointerId != host.planeSwitchActivePointerId) {
            host.onPlaneSwitchChordInteraction()
        }
        return claimed
    }

    override fun onGridPointerMove(pointerId: Int, x: Float, y: Float): Boolean {
        if (gesture.ownsPointer(pointerId)) {
            gesture.onPointerMove(pointerId, x, y)
            return true
        }
        gesture.updateSlideCrossPopupPosition(pointerId, x, y)
        return false
    }

    override fun onGridPointerUp(pointerId: Int): Boolean =
        gesture.onPointerUp(pointerId)

    override fun drawAboveStrip(
        canvas: Canvas,
        metrics: KeyboardMetrics,
        theme: KeyboardTheme,
        contentAlpha: Float,
    ) {
        if (!isPortrait || !host.suggestionBarVisible) return
        val t9 = t9Metrics ?: return
        val isGrid = isPortraitGrid
        val pinyinLayout = if (isGrid && pinyinBar.options.isNotEmpty()) {
            pinyinBar.cachedLayout
        } else {
            null
        }
        pinyinBarPainter.draw(
            canvas = canvas,
            t9Metrics = t9,
            metrics = metrics,
            theme = theme,
            layout = pinyinLayout,
            selectedIndex = if (isGrid) pinyinBar.selectedIndex else -1,
            pressedIndex = if (isGrid) pinyinBar.pressedIndex else -1,
            scrollPx = if (isGrid) pinyinBar.scrollPx else 0f,
            contentAlpha = contentAlpha,
        )
    }

    override fun drawBehindKeys(
        canvas: Canvas,
        metrics: KeyboardMetrics,
        theme: KeyboardTheme,
    ) {
        if (!isLandscapeGrid) return
        val panel = t9Metrics?.landscapePanel ?: return
        val panelCandidates = if (host.suggestionBarVisible) host.suggestions else emptyList()
        val panelPinyin = if (host.suggestionBarVisible) pinyinBar.options else emptyList()
        val layout = if (panelCandidates.isNotEmpty()) {
            landscapePanel.cachedCandidateLayout
        } else {
            null
        }
        val selectedCandidate = if (host.stripMode == StripMode.CHINESE && panelCandidates.isNotEmpty()) {
            host.selectedChineseCandidate.coerceAtLeast(0)
        } else {
            -1
        }
        landscapePanelPainter.draw(
            canvas = canvas,
            panel = panel,
            metrics = metrics,
            theme = theme,
            candidateLayout = layout,
            selectedCandidateIndex = selectedCandidate,
            pressedCandidateIndex = landscapePanel.pressedCandidateIndex,
            candidateScrollPx = landscapePanel.candidateScrollPx,
            pinyinOptions = panelPinyin,
            selectedPinyinIndex = if (host.suggestionBarVisible) pinyinBar.selectedIndex else -1,
            pressedPinyinIndex = landscapePanel.pressedPinyinIndex,
            pinyinScrollPx = landscapePanel.pinyinScrollPx,
            trackpadFade = host.trackpadFadeProgress,
        )
    }

    override fun configureKeyRenderState(state: KeyRenderState) {
        val isGrid = isGridPageActive
        val cross = if (isGrid) gesture.crossPopupState else null
        val flick = if (isGrid && cross == null) gesture.flickBubbleState else null
        val activeT9 = if (isGrid) t9Metrics else null
        state.highlightCharKeysOnPress = isGrid
        state.toggledMoreActive = host.currentPageId == KeyPageId.NUMBERS_MORE
        state.charFontSizeOverridePx = activeT9?.digitFontSizePx ?: 0f
        state.groupLetterFontSizeOverridePx = activeT9?.letterFontSizePx ?: 0f
        state.functionFontSizeOverridePx = activeT9?.functionFontSizePx ?: 0f
        state.groupLetterSpacingEm = if (isGrid) T9Metrics.LETTER_SPACING_EM else 0f
        state.dimInactiveKeys = cross != null
        state.focusedOverlayKeyId = cross?.keyId
        state.blankKeyId = flick?.keyId
        state.activeCycleKeyId = activePunctKeyId
    }

    override fun onStateUpdate(payload: PackSurfaceState): Boolean = when (payload) {
        is ZhT9SurfaceState.PinyinOptions -> {
            if (!host.isFullPageActive) {
                val optionsChanged = pinyinBar.options != payload.options
                pinyinBar.setOptions(
                    payload.options,
                    payload.selectedIndex,
                    if (isPortrait) t9Metrics else null,
                )
                landscapePanel.onPinyinOptionsChanged(
                    optionsChanged = optionsChanged,
                    selectedIndex = payload.selectedIndex,
                    optionCount = payload.options.size,
                    panel = t9Metrics?.landscapePanel,
                )
                if (isLandscapeGrid) {
                    t9Metrics?.landscapePanel?.let { panel ->
                        landscapePanelPainter.preparePinyinCache(
                            panel,
                            if (host.suggestionBarVisible) payload.options else emptyList(),
                        )
                    }
                }
            }
            true
        }
        is ZhT9SurfaceState.ActivePunctuationKey -> {
            activePunctKeyId = payload.keyId
            host.invalidate()
            true
        }
        else -> false
    }

    override fun onSpecialKeyTap(key: KeySpec): Boolean = when (key.type) {
        KeyType.T9_LETTER -> {
            key.chars.firstOrNull()?.firstOrNull()?.let { host.emitPackCustomEvent(ZhT9Event.Token(it)) }
            true
        }
        KeyType.T9_PUNCT_CYCLE -> {
            host.emitPackCustomEvent(ZhT9Event.PunctuationTap(key.id))
            true
        }
        KeyType.T9_PINYIN_SELECT -> {
            host.emitPackCustomEvent(ZhT9Event.PinyinCycle)
            true
        }
        KeyType.T9_DELIMITER -> {
            host.emitPackCustomEvent(ZhT9Event.Token('\''))
            true
        }
        else -> false
    }

    override fun onSlidePerformKey(item: KeyRect): Boolean {
        if (item.key.type != KeyType.T9_PUNCT_CYCLE) return false
        // Sliding onto a punctuation-cycle key via temporary 123-hold commits
        // the primary symbol directly without entering tap-cycling wait state.
        val primary = item.key.chars.firstOrNull().orEmpty()
        if (primary.isNotEmpty()) host.emitChar(primary)
        return true
    }

    override fun onConfirmTransientInput() {
        if (activePunctKeyId != null) {
            host.emitPackCustomEvent(ZhT9Event.PunctuationConfirm)
        }
    }

    override fun onCandidatePanelExpandedChanged(expanded: Boolean) {
        if (activePunctKeyId != null) {
            host.emitPackCustomEvent(ZhT9Event.PunctuationPanelExpandedChanged(expanded))
        }
    }

    override fun onPackStripCandidateSelected(text: String): Boolean {
        host.emitPackCustomEvent(ZhT9Event.PunctuationCandidateSelected(text))
        return true
    }

    // --- Test inspection helpers ---

    val crossPopupSelectedForTest: T9CrossPopupSelection?
        get() = gesture.crossPopupState?.selection

    val flickBubbleOptionForTest: T9FlickOption?
        get() = gesture.flickBubbleState?.option

    val landscapeCandidateScrollPxForTest: Float
        get() = landscapePanel.candidateScrollPx

    val landscapePinyinScrollPxForTest: Float
        get() = landscapePanel.pinyinScrollPx

    fun isKeyHighlightedForTest(keyId: String): Boolean =
        gesture.isKeyHighlighted(keyId) || activePunctKeyId == keyId

    fun landscapeCandidateRectForTest(index: Int): RectF? {
        val panel = t9Metrics?.landscapePanel ?: return null
        if (!isLandscapeGrid || !host.suggestionBarVisible) return null
        return landscapePanel.candidateCellRectForTest(
            index = index,
            panel = panel,
            metrics = host.metrics,
            stripMode = host.stripMode,
            candidates = host.suggestions,
        )
    }

    fun landscapePinyinRectForTest(index: Int): RectF? {
        val panel = t9Metrics?.landscapePanel ?: return null
        if (!isLandscapeGrid || !host.suggestionBarVisible) return null
        return landscapePanel.pinyinCellRectForTest(index, panel, pinyinBar.options.size)
    }

    private inner class GestureHost : T9GestureController.Host {
        override val moveSlopPx: Float
            get() = host.moveSlopPx

        override val colPitchPx: Float
            get() = t9Metrics?.colPitchPx ?: (host.metrics.scaleX * T9Metrics.COL_PITCH_PT)

        override val rowPitchPx: Float
            get() = t9Metrics?.rowPitchPx ?: host.metrics.rowPitchPx

        override val contentLeftPx: Float
            get() = t9Metrics?.keyContentLeftPx ?: host.metrics.contentLeftPx

        override val contentRightPx: Float
            get() = t9Metrics?.keyContentRightPx
                ?: (host.metrics.contentLeftPx + host.metrics.contentWidthPx)

        override fun crossPopupCancelThresholds(keyBounds: T9Rect): ResolvedCancelThresholds =
            host.tuning.gestures.t9CrossPopupCancel.resolve(
                landscape = host.environment.isLandscape,
                keyWidthPx = keyBounds.width,
                keyHeightPx = keyBounds.height,
                visualPtPx = host.metrics.appearance.visualPtPx,
                contentWidthPx = host.metrics.contentWidthPx,
            )

        override fun canOpenCrossPopup(): Boolean =
            isGridPageActive && !host.hasExclusiveModalGesture() && !host.isChinesePanelExpanded

        override fun isSlideCrossPopupStillTargeted(pointerId: Int, keyId: String): Boolean =
            host.isPlaneSwitchActive &&
                host.planeSwitchActivePointerId == pointerId &&
                host.planeSwitchTargetKeyId == keyId

        override fun scheduleLongPress(pointerId: Int, delayMs: Long, action: () -> Unit) {
            cancelLongPress(pointerId)
            val runnable = Runnable {
                longPressRunnables.remove(pointerId)
                action()
            }
            longPressRunnables.put(pointerId, runnable)
            host.handler.postDelayed(runnable, delayMs)
        }

        override fun cancelLongPress(pointerId: Int) {
            longPressRunnables.get(pointerId)?.let { runnable ->
                host.handler.removeCallbacks(runnable)
                longPressRunnables.remove(pointerId)
            }
        }

        override fun onCrossPopupOpened(pointerId: Int) {
            if (activePunctKeyId != null) {
                host.emitPackCustomEvent(ZhT9Event.PunctuationConfirm)
            }
            host.cancelCompetingGestures(
                except = ModalGesture.GRID_CROSS_POPUP,
                keepPointerId = pointerId,
            )
        }

        override fun onPressFeedback(type: KeyType) {
            host.feedback(FeedbackPolicy.eventForKey(type))
        }

        override fun onLongPressOpenFeedback() {
            host.feedback(FeedbackEvent.LONG_PRESS_OPEN)
        }

        override fun onSelectionTickFeedback() {
            host.feedback(FeedbackEvent.SELECTION_TICK)
        }

        override fun onCommitTap(keyId: String, type: KeyType, commitText: String) {
            when (type) {
                KeyType.CHAR -> if (commitText.isNotEmpty()) host.emitChar(commitText)
                KeyType.T9_LETTER -> commitText.firstOrNull()?.let {
                    host.emitPackCustomEvent(ZhT9Event.Token(it))
                }
                KeyType.T9_PUNCT_CYCLE -> host.emitPackCustomEvent(ZhT9Event.PunctuationTap(keyId))
                else -> Unit
            }
        }

        override fun onCommitFlickOption(option: T9FlickOption) {
            if (option.isLetterToken) {
                option.commitText.firstOrNull()?.let {
                    host.emitPackCustomEvent(ZhT9Event.Token(it))
                }
            } else if (option.commitText.isNotEmpty()) {
                host.emitChar(option.commitText)
            }
        }

        override fun invalidate() {
            syncOverlay()
            host.invalidate()
        }
    }
}
