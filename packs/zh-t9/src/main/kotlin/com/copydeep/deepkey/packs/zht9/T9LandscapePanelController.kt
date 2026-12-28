package com.copydeep.deepkey.packs.zht9

import android.graphics.RectF
import android.os.Handler
import android.view.MotionEvent
import android.view.View
import com.copydeep.deepkey.keyboard.KeyboardMetrics
import com.copydeep.deepkey.keyboard.candidate.ChinesePanelLayout
import com.copydeep.deepkey.keyboard.candidate.StripMode
import com.copydeep.deepkey.keyboard.core.FlingScroller
import com.copydeep.deepkey.keyboard.core.ScrollableStripTouchHelper
import com.copydeep.deepkey.keyboard.gesture.GesturePolicy
import com.copydeep.deepkey.keyboard.gesture.PlaneSwitchController
import com.copydeep.deepkey.keyboard.theme.KeyboardPaints
import com.copydeep.deepkey.keyboard.tuning.KeyboardTuning
import kotlin.math.max

/**
 * Owns layout caching, vertical fling scrolling, and touch hit-testing for the
 * landscape Chinese T9 middle-left rounded panel (4-row candidate grid + 4-row
 * vertical pinyin column).
 *
 * Reuses [ChinesePanelLayout] (`stickyHeader = false`) for flexible candidate
 * wrapping/truncation and [ScrollableStripTouchHelper] for unified vertical
 * drag/fling/cancel physics in both columns.
 */
internal class T9LandscapePanelController(
    view: View,
    handler: Handler,
    tuning: KeyboardTuning,
    private val paints: KeyboardPaints,
    private val invalidate: () -> Unit,
    private val onRequestMoreCandidates: () -> Unit = {},
) {

    private enum class Zone { CANDIDATES, PINYIN }

    private val candidateCol = ScrollableStripTouchHelper(
        view = view,
        handler = handler,
        axis = FlingScroller.Axis.VERTICAL,
        tuning = tuning,
        onScrollChanged = {
            maybeRequestMoreCandidates()
            invalidate()
        },
    )
    private val pinyinCol = ScrollableStripTouchHelper(
        view = view,
        handler = handler,
        axis = FlingScroller.Axis.VERTICAL,
        tuning = tuning,
        onScrollChanged = { invalidate() },
    )

    val candidateScrollPx: Float get() = candidateCol.scrollPx
    val pinyinScrollPx: Float get() = pinyinCol.scrollPx
    val pressedCandidateIndex: Int get() = candidateCol.pressedIndex
    val pressedPinyinIndex: Int get() = pinyinCol.pressedIndex

    private var cachedLayout: ChinesePanelLayout? = null
    val cachedCandidateLayout: ChinesePanelLayout? get() = cachedLayout
    private var cachedCandidates: List<String> = emptyList()
    private var cachedStripMode: StripMode = StripMode.CHINESE
    private var cachedPanel: T9LandscapePanelMetrics? = null
    private var lastPinyinMaxScrollPx: Float = 0f

    private var activeZone: Zone? = null

    val activePointerId: Int
        get() = when (activeZone) {
            Zone.CANDIDATES -> candidateCol.pointerId
            Zone.PINYIN -> pinyinCol.pointerId
            null -> -1
        }

    fun onCandidatesChanged(preserveScroll: Boolean = false) {
        cachedLayout = null
        if (preserveScroll) return
        candidateCol.resetFling()
        candidateCol.setScrollPx(0f)
        candidateCol.resetTouch()
        if (activeZone == Zone.CANDIDATES) {
            activeZone = null
        }
    }

    private fun maybeRequestMoreCandidates() {
        if (cachedStripMode != StripMode.CHINESE || cachedCandidates.isEmpty()) return
        val layout = cachedLayout ?: return
        val panel = cachedPanel ?: return
        val max = layout.maxScrollPx
        if (max <= 0f) return
        if (candidateCol.scrollPx >= max - panel.heightPx * 0.75f) {
            onRequestMoreCandidates()
        }
    }

    fun onPinyinOptionsChanged(
        optionsChanged: Boolean,
        selectedIndex: Int,
        optionCount: Int,
        panel: T9LandscapePanelMetrics?,
    ) {
        if (panel != null) {
            lastPinyinMaxScrollPx = maxPinyinScrollPx(optionCount, panel.rowHeightPx, panel.heightPx)
        }
        if (optionsChanged) {
            pinyinCol.resetFling()
            pinyinCol.setScrollPx(0f)
            pinyinCol.resetTouch()
            if (activeZone == Zone.PINYIN) {
                activeZone = null
            }
        }
        if (panel != null && selectedIndex in 0 until optionCount) {
            // Stop any active inertia fling so it cannot overwrite the auto-scroll
            // back off-screen on the next animation frame, without recycling a live tracker.
            pinyinCol.stopFling()
            pinyinCol.setScrollPx(
                scrollPinyinToEnsureVisible(
                    index = selectedIndex,
                    optionCount = optionCount,
                    rowHeightPx = panel.rowHeightPx,
                    viewportHeightPx = panel.heightPx,
                    currentScrollPx = pinyinCol.scrollPx,
                ),
            )
        }
    }

    fun onMetricsChanged(panel: T9LandscapePanelMetrics?, pinyinOptionCount: Int = 0) {
        candidateCol.resetFling()
        pinyinCol.resetFling()
        cachedLayout = null
        lastPinyinMaxScrollPx = if (panel != null) {
            maxPinyinScrollPx(pinyinOptionCount, panel.rowHeightPx, panel.heightPx)
        } else {
            0f
        }
        candidateCol.setScrollPx(0f)
        pinyinCol.clampScroll(lastPinyinMaxScrollPx)
    }

    fun cancel() {
        candidateCol.resetFling()
        pinyinCol.resetFling()
        val maxCand = cachedLayout?.maxScrollPx ?: 0f
        val scrollClamped = candidateCol.clampScroll(maxCand) ||
            pinyinCol.clampScroll(lastPinyinMaxScrollPx)
        val dirty = scrollClamped ||
            candidateCol.pressedIndex != -1 ||
            pinyinCol.pressedIndex != -1 ||
            activePointerId != -1
        candidateCol.resetTouch()
        pinyinCol.resetTouch()
        activeZone = null
        if (dirty) invalidate()
    }

    fun resetForEditor() {
        cancel()
        candidateCol.setScrollPx(0f)
        pinyinCol.setScrollPx(0f)
        lastPinyinMaxScrollPx = 0f
        cachedLayout = null
    }

    fun onDetached() {
        candidateCol.resetFling()
        pinyinCol.resetFling()
        candidateCol.clampScroll(cachedLayout?.maxScrollPx ?: 0f)
        pinyinCol.clampScroll(lastPinyinMaxScrollPx)
        candidateCol.resetTouch()
        pinyinCol.resetTouch()
        activeZone = null
    }

    fun candidateLayoutFor(
        panel: T9LandscapePanelMetrics,
        metrics: KeyboardMetrics,
        stripMode: StripMode,
        candidates: List<String>,
    ): ChinesePanelLayout? {
        if (candidates.isEmpty()) {
            cachedLayout = null
            return null
        }
        val existing = cachedLayout
        if (existing != null &&
            cachedStripMode == stripMode &&
            (cachedPanel === panel || cachedPanel == panel) &&
            (cachedCandidates === candidates || cachedCandidates == candidates)
        ) {
            return existing
        }
        paints.text.typeface = paints.typefaceCandidate
        paints.text.textSize = panel.candidateFontSizePx
        val columns = if (stripMode == StripMode.KAOMOJI) {
            T9Metrics.LANDSCAPE_PANEL_KAOMOJI_COLUMNS
        } else {
            T9Metrics.LANDSCAPE_PANEL_CANDIDATE_COLUMNS
        }
        val panelSpec = metrics.panel.copy(
            rowHeightPx = panel.rowHeightPx,
            columns = columns,
            leftInsetPx = 0f,
            contentInsetPx = 0f,
            itemGapPx = 0f,
            cellPaddingPx = panel.candidateCellPaddingPx,
            textInsetPx = panel.candidateTextInsetPx,
            dividerWidthPx = panel.dividerWidthPx,
        )
        return ChinesePanelLayout(
            labels = candidates,
            panel = panelSpec,
            gridLeftPx = panel.leftPx,
            gridWidthPx = panel.candidateWidthPx,
            headerHeightPx = panel.rowHeightPx,
            rowHeightPx = panel.rowHeightPx,
            viewportHeightPx = panel.heightPx,
            measurer = paints.textMeasurer,
            stickyHeader = false,
        ).also {
            cachedLayout = it
            cachedPanel = panel
            cachedStripMode = stripMode
            cachedCandidates = candidates
        }
    }

    fun onDown(
        event: MotionEvent,
        panel: T9LandscapePanelMetrics,
        metrics: KeyboardMetrics,
        stripMode: StripMode,
        candidates: List<String>,
        pinyinOptions: List<String>,
        planeSwitchMode: PlaneSwitchController.Mode?,
        onChordInteraction: () -> Unit,
    ): Boolean {
        val idx = event.actionIndex
        val x = event.getX(idx)
        val y = event.getY(idx)
        if (x < panel.leftPx || x > panel.rightPx || y < panel.topPx || y > panel.bottomPx) {
            return false
        }
        val pointerId = event.getPointerId(idx)
        val inPinyin = x >= panel.pinyinLeftPx
        if (inPinyin) {
            if (!GesturePolicy.allowsAuxiliaryBar(planeSwitchMode)) return true
            if (activePointerId >= 0) return true
            pinyinCol.stopFling()
            if (pinyinOptions.isEmpty()) return true
            val hit = pinyinIndexAt(y, panel, pinyinOptions.size, pinyinCol.scrollPx)
            activeZone = Zone.PINYIN
            pinyinCol.beginPress(event, pointerId, x, y, hit)
            onChordInteraction()
            invalidate()
            return true
        } else {
            if (!GesturePolicy.allowsCandidateStrip(planeSwitchMode)) return true
            if (activePointerId >= 0) return true
            candidateCol.stopFling()
            if (candidates.isEmpty()) return true
            val layout = candidateLayoutFor(panel, metrics, stripMode, candidates) ?: return true
            val hit = layout.indexAt(x, y - panel.topPx, candidateCol.scrollPx)
            activeZone = Zone.CANDIDATES
            candidateCol.beginPress(event, pointerId, x, y, hit)
            onChordInteraction()
            invalidate()
            return true
        }
    }

    fun onMove(
        event: MotionEvent,
        panel: T9LandscapePanelMetrics,
        metrics: KeyboardMetrics,
        stripMode: StripMode,
        candidates: List<String>,
        pinyinOptions: List<String>,
        moveSlopPx: Float,
    ) {
        val zone = activeZone ?: return
        val pointerId = activePointerId
        if (pointerId < 0) return
        val idx = event.findPointerIndex(pointerId)
        if (idx < 0) return
        val x = event.getX(idx)
        val y = event.getY(idx)
        val dirty = when (zone) {
            Zone.CANDIDATES -> {
                val layout = if (candidateCol.isScrolling) {
                    cachedLayout ?: candidateLayoutFor(panel, metrics, stripMode, candidates)
                } else {
                    candidateLayoutFor(panel, metrics, stripMode, candidates)
                }
                // Only gate pre-scroll cancellation on the horizontal cross-axis;
                // including the vertical scroll axis would cancel drags starting
                // near the top/bottom rows before traveling moveSlopPx.
                val inBounds = x >= panel.leftPx && x < panel.pinyinLeftPx
                candidateCol.onMove(
                    event = event,
                    x = x,
                    y = y,
                    moveSlopPx = moveSlopPx,
                    maxScrollPx = { layout?.maxScrollPx ?: 0f },
                    viewportSpanPx = { panel.heightPx },
                    inBounds = inBounds,
                    cancelOnLeaveBounds = true,
                    hitAt = { layout?.indexAt(x, y - panel.topPx, candidateCol.scrollPx) ?: -1 },
                )
            }

            Zone.PINYIN -> {
                val inBounds = x in panel.pinyinLeftPx..panel.rightPx
                pinyinCol.onMove(
                    event = event,
                    x = x,
                    y = y,
                    moveSlopPx = moveSlopPx,
                    maxScrollPx = { maxPinyinScrollPx(pinyinOptions.size, panel.rowHeightPx, panel.heightPx) },
                    viewportSpanPx = { panel.heightPx },
                    inBounds = inBounds,
                    cancelOnLeaveBounds = true,
                    hitAt = { pinyinIndexAt(y, panel, pinyinOptions.size, pinyinCol.scrollPx) },
                )
            }
        }
        if (dirty) {
            if (zone == Zone.CANDIDATES && candidateCol.isScrolling) {
                maybeRequestMoreCandidates()
            }
            invalidate()
        }
    }

    fun onUp(
        event: MotionEvent,
        panel: T9LandscapePanelMetrics?,
        pinyinCount: Int,
        onCandidateSelected: (Int) -> Unit,
        onPinyinSelected: (Int) -> Unit,
    ): Boolean {
        val zone = activeZone ?: return false
        val currentId = activePointerId
        if (currentId < 0) return false
        val pointerId = event.getPointerId(event.actionIndex)
        if (pointerId != currentId) return false
        when (zone) {
            Zone.CANDIDATES -> handleColumnUp(
                col = candidateCol,
                event = event,
                pointerId = pointerId,
                panel = panel,
                maxScroll = cachedLayout?.maxScrollPx ?: 0f,
                validHit = { it >= 0 },
                onSelected = onCandidateSelected,
            )

            Zone.PINYIN -> {
                val maxScroll = if (panel != null) {
                    maxPinyinScrollPx(pinyinCount, panel.rowHeightPx, panel.heightPx).also {
                        lastPinyinMaxScrollPx = it
                    }
                } else {
                    0f
                }
                handleColumnUp(
                    col = pinyinCol,
                    event = event,
                    pointerId = pointerId,
                    panel = panel,
                    maxScroll = maxScroll,
                    validHit = { it in 0 until pinyinCount },
                    onSelected = onPinyinSelected,
                )
            }
        }
        return true
    }

    private inline fun handleColumnUp(
        col: ScrollableStripTouchHelper,
        event: MotionEvent,
        pointerId: Int,
        panel: T9LandscapePanelMetrics?,
        maxScroll: Float,
        validHit: (Int) -> Boolean,
        onSelected: (Int) -> Unit,
    ) {
        val release = col.finishPress(event, pointerId)
        activeZone = null
        invalidate()
        if (validHit(release.tappedIndex)) {
            col.springBackIfOverscrolled(maxScroll)
            onSelected(release.tappedIndex)
        } else if (release.wasScrolled && panel != null) {
            col.endDrag(
                velocityPxPerSec = release.velocityPxPerSec,
                maxScrollPx = maxScroll,
                viewportSpanPx = panel.heightPx,
            )
        } else {
            col.springBackIfOverscrolled(maxScroll)
        }
    }

    fun candidateCellRectForTest(
        index: Int,
        panel: T9LandscapePanelMetrics,
        metrics: KeyboardMetrics,
        stripMode: StripMode,
        candidates: List<String>,
    ): RectF? {
        val layout = candidateLayoutFor(panel, metrics, stripMode, candidates) ?: return null
        val cell = layout.cells.getOrNull(index) ?: return null
        val bounds = layout.cellBounds(cell, candidateScrollPx)
        return RectF(
            bounds.left,
            panel.topPx + bounds.top,
            bounds.right,
            panel.topPx + bounds.bottom,
        )
    }

    fun pinyinCellRectForTest(index: Int, panel: T9LandscapePanelMetrics, optionCount: Int): RectF? {
        if (index !in 0 until optionCount || panel.rowHeightPx <= 0f) return null
        val top = panel.topPx + index * panel.rowHeightPx - pinyinScrollPx
        return RectF(panel.pinyinLeftPx, top, panel.rightPx, top + panel.rowHeightPx)
    }

    companion object {
        fun maxPinyinScrollPx(optionCount: Int, rowHeightPx: Float, viewportHeightPx: Float): Float =
            max(0f, optionCount * rowHeightPx - viewportHeightPx)

        fun pinyinIndexAt(
            y: Float,
            panel: T9LandscapePanelMetrics,
            optionCount: Int,
            scrollPx: Float,
        ): Int {
            if (optionCount <= 0 || panel.rowHeightPx <= 0f) return -1
            if (y < panel.topPx || y >= panel.bottomPx) return -1
            val localY = y - panel.topPx + scrollPx
            if (localY < 0f) return -1
            val index = (localY / panel.rowHeightPx).toInt()
            return if (index in 0 until optionCount) index else -1
        }

        fun scrollPinyinToEnsureVisible(
            index: Int,
            optionCount: Int,
            rowHeightPx: Float,
            viewportHeightPx: Float,
            currentScrollPx: Float,
        ): Float {
            if (index !in 0 until optionCount || rowHeightPx <= 0f) return 0f
            val maxScroll = maxPinyinScrollPx(optionCount, rowHeightPx, viewportHeightPx)
            if (maxScroll <= 0f) return 0f
            val top = index * rowHeightPx
            val bottom = top + rowHeightPx
            return when {
                top < currentScrollPx -> top
                bottom > currentScrollPx + viewportHeightPx -> bottom - viewportHeightPx
                else -> currentScrollPx
            }.coerceIn(0f, maxScroll)
        }
    }
}
