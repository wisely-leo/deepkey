package com.copydeep.deepkey.keyboard.pack

import android.graphics.Canvas
import android.view.MotionEvent
import com.copydeep.deepkey.core.model.KeySpec
import com.copydeep.deepkey.keyboard.KeyRect
import com.copydeep.deepkey.keyboard.KeyboardMetrics
import com.copydeep.deepkey.keyboard.render.KeyRenderState
import com.copydeep.deepkey.keyboard.theme.KeyboardTheme

/**
 * Narrow layout & hit-testing capability facet for [PackSurfaceExtension],
 * consumed by `KeyboardGeometryStore` without coupling to render or gesture hooks.
 */
interface PackLayoutFacet {
    val frameOverride: HostFrameOverride? get() = null
    val isGridPageActive: Boolean get() = false
    fun excludesKeyHitTest(x: Float, y: Float): Boolean = false
}

/**
 * Narrow auxiliary-panel capability facet for [PackSurfaceExtension] (e.g.
 * portrait pinyin bar, landscape split candidate/pinyin pane, or pack-owned
 * punctuation strip).
 */
interface PackAuxiliaryPanelFacet {
    fun cancelAuxiliaryPanels() = Unit
    fun syncAuxiliaryLayouts() = Unit
    fun onAuxiliaryPointerDown(event: MotionEvent): Boolean = false
    fun onAuxiliaryPointerMove(event: MotionEvent) = Unit
    fun onAuxiliaryPointerUp(event: MotionEvent): Boolean = false
    fun onCandidatePanelExpandedChanged(expanded: Boolean) = Unit
    fun onPackStripCandidateSelected(text: String): Boolean = false
}

/**
 * Narrow grid-gesture & cross-popup capability facet for [PackSurfaceExtension].
 */
interface PackGridGestureFacet {
    val isCrossPopupActive: Boolean get() = false
    fun isCrossPopupActiveFor(pointerId: Int): Boolean = false
    fun clearGridGesturesAndOverlay() = Unit
    fun clearOtherGridPointers(keepPointerId: Int) = Unit
    fun isFlickableKey(key: KeySpec): Boolean = false
    fun scheduleSlideCrossPopup(pointerId: Int, item: KeyRect, tapCommitText: String, x: Float, y: Float) = Unit
    fun cancelSlideCrossPopup(pointerId: Int) = Unit
    fun onGridPointerDown(
        event: MotionEvent,
        index: Int,
        item: KeyRect,
        labelOf: (KeySpec) -> String,
    ): Boolean = false
    fun onGridPointerMove(pointerId: Int, x: Float, y: Float): Boolean = false
    fun onGridPointerUp(pointerId: Int): Boolean = false
}

/**
 * Narrow canvas & overlay rendering capability facet for [PackSurfaceExtension],
 * consumed by `KeyboardCanvasRenderer`.
 */
interface PackRenderFacet {
    fun isKeyHighlighted(keyId: String): Boolean = false
    fun syncOverlay() = Unit
    fun drawAboveStrip(canvas: Canvas, metrics: KeyboardMetrics, theme: KeyboardTheme, contentAlpha: Float) = Unit
    fun drawBehindKeys(canvas: Canvas, metrics: KeyboardMetrics, theme: KeyboardTheme) = Unit
    fun configureKeyRenderState(state: KeyRenderState) = Unit
}
