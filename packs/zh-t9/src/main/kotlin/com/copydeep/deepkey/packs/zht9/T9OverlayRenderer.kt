package com.copydeep.deepkey.packs.zht9

import com.copydeep.deepkey.keyboard.KeyboardMetrics
import com.copydeep.deepkey.keyboard.overlay.OverlayRenderer
import com.copydeep.deepkey.keyboard.overlay.SharedOverlayHost
import com.copydeep.deepkey.keyboard.theme.KeyboardPaints
import com.copydeep.deepkey.keyboard.theme.KeyboardTheme
import com.copydeep.deepkey.keyboard.tuning.KeyboardTuning
import kotlin.math.max
import kotlin.math.min

/**
 * Plugs [T9PopupPainter] (cross/inverted-T long-press popup and 4-way flick
 * pointed bubble) into the host's [SharedOverlayHost] so T9 overlays reuse the
 * single pre-sized transparent window and shared elevation stack with zero
 * coupling inside `:keyboard-host`'s `popup/` package.
 */
internal class T9OverlayRenderer(
    private val overlayHost: SharedOverlayHost,
    private val paints: KeyboardPaints,
    private val tuning: KeyboardTuning,
) {
    private var painter: T9PopupPainter? = null
    private var activeRenderer: OverlayRenderer? = null

    private var crossState: T9CrossPopupState? = null
    private var flickState: T9FlickBubbleState? = null
    private var t9Metrics: T9Metrics? = null
    private var metrics: KeyboardMetrics? = null
    private var theme: KeyboardTheme = KeyboardTheme.Light

    private val onPreempted: () -> Unit = {
        crossState = null
        flickState = null
        activeRenderer = null
    }

    private val crossRenderer = OverlayRenderer { canvas, frame, _ ->
        val state = crossState ?: return@OverlayRenderer
        val t9 = t9Metrics ?: return@OverlayRenderer
        val currentMetrics = metrics ?: return@OverlayRenderer
        val activePainter = painter ?: return@OverlayRenderer
        canvas.translate(-frame.windowLeft.toFloat(), -frame.windowTop.toFloat())
        activePainter.drawCrossPopup(canvas, state, t9, currentMetrics, theme)
    }

    private val flickRenderer = OverlayRenderer { canvas, frame, _ ->
        val state = flickState ?: return@OverlayRenderer
        val t9 = t9Metrics ?: return@OverlayRenderer
        val currentMetrics = metrics ?: return@OverlayRenderer
        val activePainter = painter ?: return@OverlayRenderer
        canvas.translate(-frame.windowLeft.toFloat(), -frame.windowTop.toFloat())
        activePainter.drawFlickBubble(canvas, state, t9, currentMetrics, theme)
    }

    fun showCrossPopup(
        state: T9CrossPopupState,
        metrics: KeyboardMetrics,
        t9Metrics: T9Metrics,
        theme: KeyboardTheme,
    ) {
        this.crossState = state
        this.flickState = null
        this.t9Metrics = t9Metrics
        this.metrics = metrics
        this.theme = theme
        showWithT9Bounds(metrics, t9Metrics, crossRenderer)
    }

    fun showFlickBubble(
        state: T9FlickBubbleState,
        metrics: KeyboardMetrics,
        t9Metrics: T9Metrics,
        theme: KeyboardTheme,
    ) {
        this.crossState = null
        this.flickState = state
        this.t9Metrics = t9Metrics
        this.metrics = metrics
        this.theme = theme
        showWithT9Bounds(metrics, t9Metrics, flickRenderer)
    }

    fun dismiss() {
        crossState = null
        flickState = null
        activeRenderer = null
        overlayHost.dismiss(owner = this)
    }

    private fun showWithT9Bounds(
        metrics: KeyboardMetrics,
        t9Metrics: T9Metrics,
        renderer: OverlayRenderer,
    ) {
        if (painter == null) {
            painter = T9PopupPainter(paints, tuning, overlayHost.sharedShadows)
        }
        val pad = metrics.appearance.elevation.shadowPaddingPx
        val verticalOverhang = T9PopupPainter.maxVerticalOverhangPx(t9Metrics)
        val contentLeft = min(0f, t9Metrics.keyContentLeftPx - t9Metrics.colPitchPx)
        val contentRight = max(
            overlayHost.hostWidthPx.toFloat(),
            t9Metrics.keyContentRightPx + t9Metrics.colPitchPx,
        )
        val contentTop = t9Metrics.keyAreaTopPx - verticalOverhang
        // Exclude the background-only navigation-bar strip from the base window
        // height while preserving bottom overhang headroom for downward flicks.
        val bodyBottomPx = (t9Metrics.totalHeightPx - t9Metrics.bottomExtensionPx).coerceAtLeast(0)
        val contentBottom = max(
            bodyBottomPx.toFloat(),
            t9Metrics.bottomAreaTopPx + verticalOverhang,
        )
        if (overlayHost.fitsCurrentWindow(
                owner = this,
                left = contentLeft,
                top = contentTop,
                right = contentRight,
                bottom = contentBottom,
                paddingPx = pad,
            )
        ) {
            if (activeRenderer === renderer) {
                overlayHost.invalidate(owner = this)
            } else if (overlayHost.repaintInPlace(owner = this, renderer = renderer, onPreempted = onPreempted)) {
                activeRenderer = renderer
            }
            return
        }
        if (overlayHost.show(
                owner = this,
                contentLeft = contentLeft,
                contentTop = contentTop,
                contentRight = contentRight,
                contentBottom = contentBottom,
                paddingPx = pad,
                renderer = renderer,
                onPreempted = onPreempted,
            )
        ) {
            activeRenderer = renderer
        } else {
            activeRenderer = null
        }
    }
}
